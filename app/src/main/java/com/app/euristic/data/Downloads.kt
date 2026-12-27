package com.app.euristic.data

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.PowerManager
import android.os.storage.StorageManager
import com.app.euristic.util.Http
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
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

/** Pure resume decision logic. Unit-tested. */
object DownloadResumePolicy {
    enum class Action { APPEND, RESTART, COMPLETE, FAIL }

    fun rangeHeader(existingBytes: Long): String? =
        if (existingBytes > 0) "bytes=$existingBytes-" else null

    /** Parse `Content-Range: bytes <start>-<end>/<total|*>`. */
    fun parseContentRange(header: String?): Triple<Long, Long, Long>? {
        if (header.isNullOrBlank()) return null
        val match = Regex("""bytes\s+(\d+)-(\d+)/(\d+|\*)""").find(header.trim()) ?: return null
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
}

/** File name for a downloaded song; shared with the playback resolver. */
fun downloadFileName(songId: String): String =
    songId.replace(Regex("[^A-Za-z0-9._-]"), "_") + ".audio"

/**
 * Offline downloads: resolved stream saved under files/downloads.
 *
 * Robustness: `.part` resume with HTTP Range when the server supports it,
 * storage-full detection, per-song cancel (the `.part` is kept for resume),
 * bounded concurrency, throttled progress, a wake lock for the transfer, and
 * integrity verification before the file is promoted. Error codes are stable
 * strings for UI mapping. A true foreground service needs a manifest entry
 * (dataSync type + notification), which is owned by the foundation layer;
 * until then the wake lock + resume make long downloads survivable.
 */
class DownloadManager(
    private val context: Context,
    private val innerTube: InnerTube,
    private val library: LibraryStore,
) {
    private val dir = File(context.filesDir, "downloads").apply { mkdirs() }
    private val _progress = MutableStateFlow<Map<String, Float>>(emptyMap())
    val progress: StateFlow<Map<String, Float>> = _progress.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val jobs = ConcurrentHashMap<String, Deferred<Song>>()
    private val gate = Semaphore(MAX_CONCURRENT)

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

    fun partialSizeBytes(): Long = dir.walkTopDown().filter { it.isFile && it.name.endsWith(".part") }
        .sumOf { it.length() }

    /** Remove stale `.part` files older than [maxAgeMs] (default 7 days). */
    fun cleanupStaleParts(maxAgeMs: Long = 7L * 24 * 60 * 60 * 1000): Int {
        val cutoff = System.currentTimeMillis() - maxAgeMs
        var removed = 0
        dir.listFiles()?.forEach { file ->
            if (file.name.endsWith(".part") && file.lastModified() < cutoff &&
                jobs.keys.none { downloadFileName(it) + ".part" == file.name }
            ) {
                if (file.delete()) removed++
            }
        }
        return removed
    }

    suspend fun download(song: Song, maxBitrateBps: Int): Result<Song> {
        downloadedSong(song)?.let { existing ->
            library.addDownload(existing)
            return Result.success(existing)
        }
        // Join an in-flight download of the same song instead of duplicating it.
        jobs[song.id]?.takeIf { it.isActive }?.let { running ->
            return runCatching { running.await() }
        }
        val deferred = scope.async { downloadInternal(song, maxBitrateBps) }
        jobs[song.id] = deferred
        return try {
            Result.success(deferred.await())
        } catch (e: CancellationException) {
            Result.failure(DownloadException("download_cancelled"))
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            jobs.remove(song.id, deferred)
            _progress.update { it - song.id }
        }
    }

    /** Cancel an in-flight download; the `.part` file stays for later resume. */
    fun cancel(songId: String) {
        jobs[songId]?.cancel()
    }

    fun cancelAll() {
        jobs.values.forEach { it.cancel() }
    }

    private suspend fun downloadInternal(song: Song, maxBitrateBps: Int): Song = gate.withPermit {
        checkNetworkPolicy()
        val target = fileFor(song)
        val part = partFileFor(song)
        val wakeLock = acquireWakeLock()
        try {
            var attempt = 0
            while (true) {
                attempt++
                try {
                    transferOnce(song, maxBitrateBps, target, part)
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
            val downloaded = song.copy(
                source = SongSource.DOWNLOAD,
                localUri = target.toURI().toString(),
            )
            library.addDownload(downloaded)
            downloaded
        } finally {
            val _ = runCatching { if (wakeLock?.isHeld == true) wakeLock.release() }
            _progress.update { it - song.id }
        }
    }

    private suspend fun checkNetworkPolicy() {
        val settings = runCatching { SettingsStore(context).settings.first() }.getOrNull() ?: return
        if (!settings.downloadWifiOnly) return
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return
        val network = cm.activeNetwork ?: throw DownloadException("download_offline")
        val caps = cm.getNetworkCapabilities(network) ?: throw DownloadException("download_offline")
        // Wi-Fi-only is satisfied by any unmetered link (Wi-Fi or ethernet on
        // emulators/TVs); metered mobile data is what the setting guards.
        if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)) {
            throw DownloadException("download_wifi_only")
        }
    }

    private suspend fun transferOnce(song: Song, maxBitrateBps: Int, target: File, part: File) {
        val existing = if (part.exists()) part.length() else 0L
        // Fresh resolve every attempt: stream URLs expire, resume needs a new one.
        val stream = innerTube.resolveStream(song.id, maxBitrateBps)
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
                    promote(part, target)
                    return
                }
                DownloadResumePolicy.Action.APPEND, DownloadResumePolicy.Action.RESTART -> Unit
            }
            val body = response.body ?: throw DownloadException("download_empty_response")
            val append = action == DownloadResumePolicy.Action.APPEND
            val rangeTotal = DownloadResumePolicy.parseContentRange(response.header("Content-Range"))?.third ?: -1L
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
            var lastEmitMs = 0L
            var lastFraction = -1f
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
                            val fraction = DownloadResumePolicy.progressFraction(downloaded, total)
                            if (now - lastEmitMs >= PROGRESS_THROTTLE_MS ||
                                kotlin.math.abs(fraction - lastFraction) >= 0.01f
                            ) {
                                lastEmitMs = now
                                lastFraction = fraction
                                _progress.update { it + (song.id to fraction) }
                            }
                        }
                        output.flush()
                    }
                }
            } catch (e: IOException) {
                if (isStorageFull(e)) throw DownloadException("download_storage_full")
                throw DownloadException("download_network")
            }
            if (total > 0 && part.length() < total) {
                // Truncated transfer: keep the .part so the next attempt resumes.
                throw DownloadException("download_incomplete")
            }
            if (!verifyAudio(part)) {
                throw DownloadException("download_restart")
            }
            promote(part, target)
            _progress.update { it + (song.id to 1f) }
        }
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

    fun delete(song: Song) {
        cancel(song.id)
        fileFor(song).delete()
        partFileFor(song).delete()
        library.removeDownload(song.id)
    }

    fun deleteAll() {
        cancelAll()
        dir.listFiles()?.forEach { it.delete() }
        library.downloads.value.forEach { library.removeDownload(it.id) }
        _progress.value = emptyMap()
    }

    private companion object {
        const val MAX_CONCURRENT = 2
        const val PROGRESS_THROTTLE_MS = 200L
        const val WAKE_LOCK_TIMEOUT_MS = 30L * 60 * 1000
    }
}
