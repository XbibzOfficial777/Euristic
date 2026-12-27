package com.app.euristic.data

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.MediaMetadataRetriever
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.PowerManager
import android.os.storage.StorageManager
import androidx.core.content.ContextCompat
import com.app.euristic.R
import com.app.euristic.util.Http
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/** Stable download error codes for UI mapping. */
class DownloadException(val code: String) : Exception(code)

enum class DownloadState { QUEUED, DOWNLOADING, PAUSED, FAILED }

/**
 * One visible download task: queued / downloading / paused / failed.
 * Completed songs leave this list and live in the library downloads;
 * failed and paused tasks stay so the user can retry / resume / cancel.
 */
data class DownloadTask(
    val song: Song,
    val state: DownloadState,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = -1L,
    val bytesPerSecond: Long = 0L,
    val errorCode: String? = null,
    val queuedAtMs: Long = System.currentTimeMillis(),
) {
    val fraction: Float
        get() = DownloadResumePolicy.progressFraction(downloadedBytes, totalBytes)
    val percent: Int get() = (fraction * 100).toInt()
    val isActive: Boolean
        get() = state == DownloadState.QUEUED || state == DownloadState.DOWNLOADING
}

/** Pure resume decision logic. Unit-tested. */
object DownloadResumePolicy {
    enum class Action { APPEND, RESTART, COMPLETE, FAIL }

    fun rangeHeader(existingBytes: Long): String? =
        if (existingBytes > 0) "bytes=$existingBytes-" else null

    /** Parse `Content-Range: bytes <start>-<end>/<total|*>`. */
    fun parseContentRange(header: String?): Triple<Long, Long, Long>? {
        if (header.isNullOrBlank()) return null
        val match = Regex("""bytes\s+(\d+)-(\d+)/(\d+|\*)""").find(header.trim())
            ?: return null
        val start = match.groupValues[1].toLongOrNull() ?: return null
        val end = match.groupValues[2].toLongOrNull() ?: return null
        val total = match.groupValues[3].toLongOrNull() ?: -1L
        return Triple(start, end, total)
    }

    /**
     * Decide what to do with a response to a (possibly ranged) request.
     * [existingBytes] is the `.part` size already on disk.
     */
    fun decide(statusCode: Int, existingBytes: Long, contentRange: String?): Action = when {
        statusCode == 206 -> {
            val range = parseContentRange(contentRange)
            if (range != null && range.first == existingBytes) Action.APPEND else Action.RESTART
        }
        statusCode == 200 -> Action.RESTART // server ignored Range: start over cleanly
        statusCode == 416 -> if (existingBytes > 0) Action.COMPLETE else Action.FAIL
        else -> Action.FAIL
    }

    fun progressFraction(downloadedBytes: Long, totalBytes: Long): Float =
        if (totalBytes > 0) (downloadedBytes.toFloat() / totalBytes).coerceIn(0f, 1f) else 0f

    /** Exponentially smoothed transfer speed; pure, unit-tested. */
    fun smoothedSpeed(previousBps: Long, bytesDelta: Long, elapsedMs: Long): Long {
        if (elapsedMs <= 0 || bytesDelta < 0) return previousBps
        val instant = bytesDelta * 1000 / elapsedMs
        return if (previousBps <= 0) instant else (previousBps * 3 + instant) / 4
    }
}

/**
 * Pure playlist-batch planning (audit #14). Unit-tested.
 *
 * [eligible]: songs worth queueing — YouTube songs not already
 * downloaded, deduped by id (a playlist may list a song twice; queueing
 * it twice would double-download). Local files are already on the
 * device and download-source rows are by definition downloaded, so both
 * are skipped instead of being sent to the stream resolver.
 * [removable]: downloaded songs in the playlist, deduped — shown even
 * when only part of the playlist is downloaded.
 */
object PlaylistDownloadPolicy {
    fun eligible(songs: List<Song>, downloadedIds: Set<String>): List<Song> =
        songs.distinctBy { it.id }
            .filter { it.source == SongSource.YOUTUBE && it.id !in downloadedIds }

    fun removable(songs: List<Song>, downloadedIds: Set<String>): List<Song> =
        songs.distinctBy { it.id }.filter { it.id in downloadedIds }
}

/** File name for a downloaded song; shared with the playback resolver. */
fun downloadFileName(songId: String): String =
    songId.replace(Regex("[^A-Za-z0-9._-]"), "_") + ".audio"

/**
 * Offline downloads: resolved stream saved under files/downloads.
 *
 * Full task control: queue (bounded concurrency), per-song and cancel-all,
 * pause (`.part` kept, HTTP Range resume), retry after failure, live
 * percent / bytes / speed per task, and a progress notification with
 * pause-all / cancel-all actions (dynamically registered receiver, so it
 * works while the process lives; a manifest foreground service of type
 * dataSync is the foundation-layer hook for process-death-proof transfers).
 * Cancelling deletes the partial file; pausing/failing keeps it for resume.
 * Storage-full detection, Wi-Fi-only policy, wake lock and audio integrity
 * verification before promotion are kept from the original implementation.
 */
class DownloadManager(
    private val context: Context,
    private val innerTube: InnerTube,
    private val library: LibraryStore,
) {
    private val dir = File(context.filesDir, "downloads").apply { mkdirs() }
    private val _progress = MutableStateFlow<Map<String, Float>>(emptyMap())
    val progress: StateFlow<Map<String, Float>> = _progress.asStateFlow()

    private val _tasks = MutableStateFlow<Map<String, DownloadTask>>(emptyMap())
    /** All visible tasks (queued/downloading/paused/failed), by song id. */
    val tasks: StateFlow<Map<String, DownloadTask>> = _tasks.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val jobs = ConcurrentHashMap<String, Deferred<Song>>()
    private val requests = ConcurrentHashMap<String, Pair<Song, Int>>()
    private val pauseRequests = ConcurrentHashMap.newKeySet<String>()
    private val cancelRequests = ConcurrentHashMap.newKeySet<String>()
    private val gate = Semaphore(MAX_CONCURRENT)

    @Volatile
    private var receiverRegistered = false
    private val actionReceiver = object : BroadcastReceiver() {
        override fun onReceive(receiverContext: Context, intent: Intent) {
            when (intent.action) {
                ACTION_CANCEL_ALL -> cancelAll()
                ACTION_PAUSE_ALL -> pauseAll()
            }
        }
    }

    fun fileFor(song: Song): File = File(dir, downloadFileName(song.id))
    fun partFileFor(song: Song): File = File(dir, downloadFileName(song.id) + ".part")

    fun isDownloaded(song: Song): Boolean = fileFor(song).let { it.exists() && it.length() > 0 }

    fun isDownloading(songId: String): Boolean = jobs[songId]?.isActive == true

    /** Real on-disk size for the song-info sheet; -1 when not downloaded. */
    fun fileSizeBytes(song: Song): Long =
        fileFor(song).takeIf { it.exists() }?.length() ?: -1L

    /** Local copy of [song] when a completed download exists, else null. */
    fun downloadedSong(song: Song): Song? {
        val file = fileFor(song)
        if (!file.exists() || file.length() <= 0) return null
        return song.copy(source = SongSource.DOWNLOAD, localUri = file.toURI().toString())
    }

    fun sizeBytes(): Long = dir.walkTopDown().filter { it.isFile && !it.name.endsWith(".part") }
        .sumOf { it.length() }

    fun partialSizeBytes(): Long =
        dir.walkTopDown().filter { it.isFile && it.name.endsWith(".part") }
            .sumOf { it.length() }

    /** Remove stale `.part` files older than [maxAgeMs] (default 7 days). */
    fun cleanupStaleParts(maxAgeMs: Long = 7L * 24 * 60 * 60 * 1000): Int {
        val cutoff = System.currentTimeMillis() - maxAgeMs
        var removed = 0
        dir.listFiles()?.forEach { file ->
            if (file.name.endsWith(".part") && file.lastModified() < cutoff &&
                jobs.keys.none { downloadFileName(it) + ".part" == file.name } &&
                _tasks.value.values.none {
                    downloadFileName(it.song.id) + ".part" == file.name
                }
            ) {
                if (file.delete()) removed++
            }
        }
        return removed
    }

    suspend fun download(song: Song, targetBitrateBps: Int): Result<Song> {
        downloadedSong(song)?.let { existing ->
            library.addDownload(existing)
            removeTask(song.id)
            return Result.success(existing)
        }
        // Join an in-flight download of the same song instead of duplicating it.
        jobs[song.id]?.takeIf { it.isActive }?.let { running ->
            return runCatching { running.await() }
        }
        requests[song.id] = song to targetBitrateBps
        pauseRequests.remove(song.id)
        cancelRequests.remove(song.id)
        val partBytes = partFileFor(song).takeIf { it.exists() }?.length() ?: 0L
        updateTask(
            DownloadTask(
                song = song,
                state = DownloadState.QUEUED,
                downloadedBytes = partBytes,
                totalBytes = _tasks.value[song.id]?.totalBytes ?: -1L,
            ),
        )
        ensureReceiver()
        val deferred = scope.async { downloadInternal(song, targetBitrateBps) }
        jobs[song.id] = deferred
        return try {
            val result = deferred.await()
            removeTask(song.id)
            requests.remove(song.id)
            // A finished download is a natural enforcement point: trim
            // stream/artwork/share caches to the user's limits right away
            // instead of waiting for a Cache-screen visit. Throttled, so
            // a playlist batch does not walk the cache per song (#11/#14).
            scope.launch {
                val _ = runCatching { CacheManager.enforceAfterDownload(context) }
            }
            Result.success(result)
        } catch (e: CancellationException) {
            // Caller cancelled but the transfer itself is still running:
            // leave the task alone instead of deleting its partial file.
            if (song.id !in pauseRequests && song.id !in cancelRequests &&
                deferred.isActive
            ) {
                throw e
            }
            when {
                song.id in pauseRequests -> {
                    pauseRequests.remove(song.id)
                    val bytes = partFileFor(song).takeIf { it.exists() }?.length() ?: 0L
                    _tasks.value[song.id]?.let { task ->
                        updateTask(
                            task.copy(
                                state = DownloadState.PAUSED,
                                downloadedBytes = bytes,
                                bytesPerSecond = 0L,
                                errorCode = null,
                            ),
                        )
                    }
                    Result.failure(DownloadException("download_paused"))
                }
                else -> {
                    cancelRequests.remove(song.id)
                    // Cancel means clean: no partial file, no task left.
                    partFileFor(song).delete()
                    removeTask(song.id)
                    requests.remove(song.id)
                    Result.failure(DownloadException("download_cancelled"))
                }
            }
        } catch (e: Exception) {
            val code = (e as? DownloadException)?.code ?: "download_network"
            val bytes = partFileFor(song).takeIf { it.exists() }?.length() ?: 0L
            _tasks.value[song.id]?.let { task ->
                updateTask(
                    task.copy(
                        state = DownloadState.FAILED,
                        downloadedBytes = bytes,
                        bytesPerSecond = 0L,
                        errorCode = code,
                    ),
                )
            }
            Result.failure(e)
        } finally {
            jobs.remove(song.id, deferred)
            syncProgressAndNotification()
        }
    }

    /** Pause one download; the `.part` file stays for Range resume. */
    fun pause(songId: String) {
        val job = jobs[songId]
        if (job?.isActive == true) {
            pauseRequests += songId
            job.cancel()
        } else {
            _tasks.value[songId]?.let { task ->
                if (task.isActive) {
                    updateTask(task.copy(state = DownloadState.PAUSED, bytesPerSecond = 0L))
                }
            }
        }
    }

    fun pauseAll() {
        _tasks.value.values.filter { it.isActive }.forEach { pause(it.song.id) }
    }

    /** Resume a paused / retry a failed download with its stored request. */
    fun resume(songId: String) {
        val (song, bitrate) = requests[songId] ?: _tasks.value[songId]?.let {
            it.song to 0
        } ?: return
        scope.launchDownload(song, bitrate)
    }

    fun retry(songId: String) = resume(songId)

    fun resumeAll() {
        _tasks.value.values
            .filter { it.state == DownloadState.PAUSED || it.state == DownloadState.FAILED }
            .forEach { resume(it.song.id) }
    }

    /**
     * Cancel one download (queued, running, paused or failed) and delete
     * its partial file. A completed download is NOT removed here — that is
     * [delete], which the UI confirms separately.
     */
    fun cancel(songId: String) {
        val job = jobs[songId]
        if (job?.isActive == true) {
            cancelRequests += songId
            pauseRequests.remove(songId)
            job.cancel()
        } else {
            _tasks.value[songId]?.let { task -> partFileFor(task.song).delete() }
            removeTask(songId)
            requests.remove(songId)
            syncProgressAndNotification()
        }
    }

    fun cancelAll() {
        // Snapshot: cancelling mutates the task map from download() finally.
        _tasks.value.keys.toList().forEach { cancel(it) }
        jobs.keys.toList().forEach { songId ->
            if (songId !in _tasks.value) cancel(songId)
        }
    }

    private fun CoroutineScope.launchDownload(song: Song, targetBitrateBps: Int) {
        // Fire-and-forget wrapper for resume/retry; state lives in [tasks].
        launch { download(song, targetBitrateBps) }
    }

    private fun updateTask(task: DownloadTask) {
        _tasks.update { it + (task.song.id to task) }
        syncProgressAndNotification()
    }

    private fun removeTask(songId: String) {
        _tasks.update { it - songId }
        syncProgressAndNotification()
    }

    private fun syncProgressAndNotification() {
        _progress.value = _tasks.value.values
            .filter { it.isActive }
            .associate { it.song.id to it.fraction }
        updateNotification()
    }

    private suspend fun downloadInternal(song: Song, targetBitrateBps: Int): Song =
        gate.withPermit {
            checkNetworkPolicy()
            val target = fileFor(song)
            val part = partFileFor(song)
            val wakeLock = acquireWakeLock()
            try {
                _tasks.value[song.id]?.let { task ->
                    updateTask(task.copy(state = DownloadState.DOWNLOADING, errorCode = null))
                }
                var attempt = 0
                while (true) {
                    attempt++
                    try {
                        transferOnce(song, targetBitrateBps, target, part)
                        break
                    } catch (e: DownloadException) {
                        // A 416-complete or a corrupt part gets one clean retry.
                        if (e.code == "download_restart" && attempt < 2) {
                            part.delete()
                            continue
                        }
                        throw e
                    }
                }
                currentCoroutineContext().ensureActive()
                val downloaded = song.copy(
                    source = SongSource.DOWNLOAD,
                    localUri = target.toURI().toString(),
                )
                library.addDownload(downloaded)
                downloaded
            } finally {
                val _ = runCatching { if (wakeLock?.isHeld == true) wakeLock.release() }
            }
        }

    private suspend fun checkNetworkPolicy() {
        val settings = runCatching { SettingsStore(context).settings.first() }.getOrNull()
            ?: return
        if (!settings.downloadWifiOnly) return
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return
        val network = cm.activeNetwork ?: throw DownloadException("download_offline")
        val caps = cm.getNetworkCapabilities(network)
            ?: throw DownloadException("download_offline")
        // Wi-Fi-only is satisfied by any unmetered link (Wi-Fi or ethernet on
        // emulators/TVs); metered mobile data is what the setting guards.
        if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)) {
            throw DownloadException("download_wifi_only")
        }
    }

    private suspend fun transferOnce(song: Song, targetBitrateBps: Int, target: File, part: File) {
        val existing = if (part.exists()) part.length() else 0L
        // Fresh resolve every attempt: stream URLs expire, resume needs a new one.
        val stream = innerTube.resolveStream(song.id, targetBitrateBps)
        val requestBuilder = Request.Builder()
            .url(stream.url)
            .header("User-Agent", stream.userAgent.ifBlank { Http.USER_AGENT })
        DownloadResumePolicy.rangeHeader(existing)?.let { requestBuilder.header("Range", it) }

        Http.client.newCall(requestBuilder.build()).execute().use { response ->
            val action = DownloadResumePolicy.decide(
                response.code,
                existing,
                response.header("Content-Range"),
            )
            when (action) {
                DownloadResumePolicy.Action.FAIL ->
                    throw DownloadException("download_http_${response.code}")
                DownloadResumePolicy.Action.COMPLETE -> {
                    // Server says our .part already covers the whole file.
                    if (!verifyAudio(part)) throw DownloadException("download_restart")
                    promote(part, target)
                    return
                }
                DownloadResumePolicy.Action.APPEND, DownloadResumePolicy.Action.RESTART -> Unit
            }
            val body = response.body ?: throw DownloadException("download_empty_response")
            val append = action == DownloadResumePolicy.Action.APPEND
            val rangeTotal = DownloadResumePolicy
                .parseContentRange(response.header("Content-Range"))?.third ?: -1L
            val total = when {
                rangeTotal > 0 -> rangeTotal
                body.contentLength() > 0 -> body.contentLength() + if (append) existing else 0L
                else -> -1L
            }
            val remaining = if (total > 0) total - if (append) existing else 0L else -1L
            if (remaining > 0 && allocatableBytes() in 1 until remaining) {
                throw DownloadException("download_storage_full")
            }
            var downloaded = if (append) existing else 0L
            var lastEmitMs = System.currentTimeMillis()
            var lastEmitBytes = downloaded
            var speedBps = 0L
            emitTask(song, downloaded, total, speedBps)
            try {
                body.byteStream().use { input ->
                    FileOutputStream(part, append).use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val read = input.read(buffer)
                            if (read <= 0) break
                            output.write(buffer, 0, read)
                            downloaded += read
                            val now = System.currentTimeMillis()
                            if (now - lastEmitMs >= PROGRESS_THROTTLE_MS) {
                                speedBps = DownloadResumePolicy.smoothedSpeed(
                                    speedBps,
                                    downloaded - lastEmitBytes,
                                    (now - lastEmitMs).coerceAtLeast(1),
                                )
                                lastEmitMs = now
                                lastEmitBytes = downloaded
                                emitTask(song, downloaded, total, speedBps)
                            }
                        }
                        output.flush()
                    }
                }
            } catch (e: IOException) {
                if (isStorageFull(e)) throw DownloadException("download_storage_full")
                throw DownloadException("download_network")
            }
            currentCoroutineContext().ensureActive()
            if (total > 0 && part.length() < total) {
                // Truncated transfer: keep the .part so the next attempt resumes.
                throw DownloadException("download_incomplete")
            }
            if (!verifyAudio(part)) {
                throw DownloadException("download_restart")
            }
            promote(part, target)
            emitTask(song, target.length(), target.length(), 0L)
        }
    }

    private fun emitTask(song: Song, downloaded: Long, total: Long, speedBps: Long) {
        val current = _tasks.value[song.id] ?: return
        updateTask(
            current.copy(
                state = DownloadState.DOWNLOADING,
                downloadedBytes = downloaded,
                totalBytes = total,
                bytesPerSecond = speedBps,
            ),
        )
    }

    private fun isStorageFull(e: IOException): Boolean {
        val message = e.message.orEmpty().lowercase()
        return message.contains("no space") || message.contains("enospc") ||
            allocatableBytes() == 0L
    }

    /**
     * Free space for downloads: [File.getUsableSpace] plus what
     * [StorageManager.getAllocatableBytes] reports once clearable cached data
     * is counted (API 26, same as minSdk). Falls back to usableSpace alone.
     */
    private fun allocatableBytes(): Long {
        val usable = dir.usableSpace
        val allocatable = runCatching {
            val storage = context.getSystemService(StorageManager::class.java)
                ?: return@runCatching 0L
            storage.getAllocatableBytes(storage.getUuidForPath(dir))
        }.getOrDefault(0L)
        return maxOf(usable, allocatable)
    }

    /** A completed file must at least parse as audio with a duration. */
    private fun verifyAudio(file: File): Boolean {
        if (!file.exists() || file.length() <= 0) return false
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(file.absolutePath)
            val duration = retriever
                .extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: 0L
            duration > 0
        } catch (e: Exception) {
            false
        } finally {
            val _ = runCatching { retriever.release() }
        }
    }

    private fun promote(part: File, target: File) {
        if (part.absolutePath == target.absolutePath) return
        if (!part.renameTo(target)) {
            part.copyTo(target, overwrite = true)
            part.delete()
        }
    }

    private fun acquireWakeLock(): PowerManager.WakeLock? = runCatching {
        val pm = context.getSystemService(PowerManager::class.java) ?: return null
        pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "euristic:download").apply {
            setReferenceCounted(false)
            acquire(WAKE_LOCK_TIMEOUT_MS)
        }
    }.getOrNull()

    /** Delete a completed (or partial) download. UI confirms beforehand. */
    fun delete(song: Song) {
        cancel(song.id)
        fileFor(song).delete()
        partFileFor(song).delete()
        library.removeDownload(song.id)
        removeTask(song.id)
        requests.remove(song.id)
    }

    /**
     * Queue a whole playlist for download (audit #14). Eligibility is
     * [PlaylistDownloadPolicy]'s; transfers still pass through the
     * bounded-concurrency gate, and pause-all/cancel-all act on every
     * queued task. Returns how many songs were queued. When the batch
     * settles, cache limits are enforced once, forced (#11) — the
     * per-song post-download enforcement is throttled meanwhile.
     */
    fun downloadAll(songs: List<Song>, targetBitrateBps: Int): Int {
        val eligible = PlaylistDownloadPolicy.eligible(
            songs, library.downloads.value.mapTo(HashSet()) { it.id },
        ).filterNot { isDownloaded(it) }
        if (eligible.isEmpty()) return 0
        scope.launch {
            kotlinx.coroutines.coroutineScope {
                eligible.map { song ->
                    async { download(song, targetBitrateBps) }
                }.forEach { it.await() }
            }
            val _ = runCatching {
                CacheManager.enforceWithSavedLimits(context, force = true)
            }
        }
        return eligible.size
    }

    /**
     * Delete the downloads of [songs] (one playlist) in one batch: files
     * and partials removed, library index updated with a single save.
     * Returns how many downloaded songs were removed.
     */
    fun deleteSongs(songs: List<Song>): Int {
        val removable = PlaylistDownloadPolicy.removable(
            songs, library.downloads.value.mapTo(HashSet()) { it.id },
        )
        // Also catch files whose index row is gone (orphaned download).
        val targets = (removable + songs.filter { isDownloaded(it) })
            .distinctBy { it.id }
        targets.forEach { song ->
            cancel(song.id)
            fileFor(song).delete()
            partFileFor(song).delete()
            removeTask(song.id)
            requests.remove(song.id)
        }
        library.removeDownloads(targets.mapTo(HashSet()) { it.id })
        syncProgressAndNotification()
        return targets.size
    }

    /** Delete every download + partial. UI confirms beforehand. */
    fun deleteAll() {
        cancelAll()
        dir.listFiles()?.forEach { it.delete() }
        library.downloads.value.forEach { library.removeDownload(it.id) }
        _tasks.value = emptyMap()
        requests.clear()
        syncProgressAndNotification()
    }

    // --- Progress notification with pause-all / cancel-all actions ---

    private fun ensureReceiver() {
        if (receiverRegistered) return
        receiverRegistered = true
        val filter = IntentFilter().apply {
            addAction(ACTION_CANCEL_ALL)
            addAction(ACTION_PAUSE_ALL)
        }
        val _ = runCatching {
            ContextCompat.registerReceiver(
                context,
                actionReceiver,
                filter,
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
        }
    }

    private fun updateNotification() {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val active = _tasks.value.values.filter { it.isActive }
        if (active.isEmpty()) {
            manager.cancel(NOTIFICATION_ID)
            return
        }
        if (!manager.areNotificationsEnabled()) return
        ensureReceiver()
        val channel = NotificationChannel(
            CHANNEL_ID,
            context.getString(R.string.download_channel),
            NotificationManager.IMPORTANCE_LOW,
        )
        manager.createNotificationChannel(channel)
        val downloaded = active.sumOf { it.downloadedBytes }
        val total = active.sumOf { it.totalBytes.coerceAtLeast(0L) }
        val percent = if (total > 0) (downloaded * 100 / total).toInt() else 0
        val first = active.minByOrNull { it.queuedAtMs }
        val title = if (active.size == 1 && first != null) {
            context.getString(R.string.download_notif_title_one, first.song.title)
        } else {
            context.getString(R.string.download_notif_title_many, active.size)
        }
        val speed = active.sumOf { it.bytesPerSecond }
        val text = context.getString(
            R.string.download_notif_text,
            percent,
            formatBytes(downloaded),
            formatBytes(total),
            formatBytes(speed),
        )
        fun actionIntent(action: String, requestCode: Int): PendingIntent {
            val intent = Intent(action).setPackage(context.packageName)
            return PendingIntent.getBroadcast(
                context,
                requestCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }
        val notification = Notification.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setProgress(100, percent, total <= 0)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(
                Notification.Action.Builder(
                    null,
                    context.getString(R.string.download_pause_all),
                    actionIntent(ACTION_PAUSE_ALL, 1),
                ).build(),
            )
            .addAction(
                Notification.Action.Builder(
                    null,
                    context.getString(R.string.download_cancel_all),
                    actionIntent(ACTION_CANCEL_ALL, 2),
                ).build(),
            )
            .build()
        val _ = runCatching { manager.notify(NOTIFICATION_ID, notification) }
    }

    private companion object {
        const val MAX_CONCURRENT = 2
        const val PROGRESS_THROTTLE_MS = 200L
        const val WAKE_LOCK_TIMEOUT_MS = 30L * 60 * 1000
        const val CHANNEL_ID = "euristic_downloads"
        const val NOTIFICATION_ID = 4201
        const val ACTION_CANCEL_ALL = "com.app.euristic.download.CANCEL_ALL"
        const val ACTION_PAUSE_ALL = "com.app.euristic.download.PAUSE_ALL"
    }
}
