package com.app.euristic.share

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.Log
import com.app.euristic.data.InnerTube
import com.app.euristic.data.InnerTubeException
import com.app.euristic.data.Song
import com.app.euristic.data.SongSource
import com.app.euristic.util.Http
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.Request

/**
 * Pure rules for the temporary share-audio cache; unit-tested without
 * Android or network.
 */
object ShareAudioPolicy {

    /** Cache entries older than this are refetched (stream may be replaced). */
    const val CACHE_TTL_MS = 24L * 60 * 60 * 1000

    /** Keep at most this many fetched songs in the temporary cache. */
    const val MAX_CACHED_SONGS = 8

    /**
     * Modest target for a share clip: the nearest real format to 128 kbps
     * (AAC 140 / Opus 251 family from the VISIONOS-first resolver). A poster
     * clip does not need the hi-fi tier, and a smaller fetch is the whole
     * point of not forcing a manual download.
     */
    const val TARGET_BITRATE_BPS = 128_000

    fun cacheFileName(songId: String, itag: Int): String =
        songId.replace(Regex("[^A-Za-z0-9._-]"), "_") + "_" + itag + ".audio"

    fun cachePrefix(songId: String): String =
        songId.replace(Regex("[^A-Za-z0-9._-]"), "_") + "_"

    /** A promoted cache file is complete by construction; age is the gate. */
    fun isCacheUsable(lengthBytes: Long, ageMs: Long): Boolean =
        lengthBytes > 0L && ageMs in 0..CACHE_TTL_MS

    /** Download fraction, clamped; unknown total reports 0 until done. */
    fun progressFraction(downloadedBytes: Long, totalBytes: Long): Float =
        if (totalBytes > 0L) {
            (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
        } else {
            0f
        }

    /**
     * The requested segment [clipStartMs, clipStartMs + durationMs) must
     * start inside the song. Unknown stream duration (0) is not a refusal:
     * the muxer/validator downstream still checks the produced clip.
     */
    fun segmentFits(clipStartMs: Long, durationMs: Long, streamDurationMs: Long): Boolean =
        clipStartMs >= 0L && durationMs > 0L &&
            (streamDurationMs <= 0L || clipStartMs < streamDurationMs)

    /**
     * Map a resolver failure code to an honest export error. Anything that
     * smells like connectivity is [ShareExportError.AUDIO_NETWORK] (the UI
     * says check the connection and offers retry); a song the service will
     * not serve at all is [ShareExportError.AUDIO_UNAVAILABLE].
     */
    fun errorForResolverCode(code: String): ShareExportError = when (code) {
        "stream_age_restricted", "stream_unplayable", "stream_unavailable",
        "stream_no_direct_format",
        -> ShareExportError.AUDIO_UNAVAILABLE
        else -> ShareExportError.AUDIO_NETWORK
    }
}

/**
 * Automatic song-audio source for share/poster video exports.
 *
 * Root cause of the old "download the song first, or turn Volume off"
 * dead end: the export only looked for a local/downloaded file
 * ([ShareRender.resolveAudioSource]) and failed for every streaming song,
 * even though playback resolves the same song fine. This fetcher closes
 * that gap without a manual download:
 *
 * 1. A local/downloaded file is used as-is (no network).
 * 2. A fresh temporary cache entry from an earlier export is reused.
 * 3. Otherwise the stream is resolved through the proven VISIONOS-first
 *    [InnerTube.resolveStream] path (the same one playback/download use,
 *    persona user-agent included) and fetched into
 *    `cacheDir/share-audio` — clearable cache, never the downloads library,
 *    never registered as a downloaded song.
 *
 * The whole audio file is fetched, not a byte-range slice: Opus/WebM and
 * AAC/MP4 containers need their header/index for [android.media.MediaExtractor]
 * to seek to the "Mulai dari" position, and a spliced range is not a
 * parseable container. The segment itself (start + duration) is still
 * clipped exactly in the muxer. At the 128 kbps target a song is a few MB.
 *
 * Failures are honest: connectivity/resolve/HTTP problems throw
 * [ShareExportError.AUDIO_NETWORK] so the UI can say so and offer retry;
 * a song that cannot be served throws [ShareExportError.AUDIO_UNAVAILABLE].
 * One automatic retry with a freshly resolved URL covers a stream URL
 * that expired or 403s between probe and fetch.
 */
object ShareAudioFetcher {

    private const val TAG = "EuristicExport"

    suspend fun fetch(
        context: Context,
        innerTube: InnerTube,
        song: Song,
        clipStartMs: Long,
        durationMs: Long,
        onProgress: (Float) -> Unit = {},
    ): Uri = withContext(Dispatchers.IO) {
        ShareRender.resolveAudioSource(context, song)?.let { local ->
            onProgress(1f)
            return@withContext local
        }
        if (song.source != SongSource.YOUTUBE || song.id.isBlank()) {
            // Local/download entry whose file is gone: no stream to fetch.
            throw ShareExportException(ShareExportError.AUDIO_UNAVAILABLE)
        }
        val dir = File(context.cacheDir, "share-audio").apply { mkdirs() }
        cachedFile(dir, song.id)?.let { cached ->
            Log.i(TAG, "share audio cache hit bytes=${cached.length()}")
            onProgress(1f)
            return@withContext Uri.fromFile(cached)
        }

        var lastFailure: ShareExportException? = null
        for (attempt in 0..1) {
            currentCoroutineContext().ensureActive()
            try {
                val stream = try {
                    innerTube.resolveStream(
                        song.id, ShareAudioPolicy.TARGET_BITRATE_BPS,
                    )
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: InnerTubeException) {
                    throw ShareExportException(
                        ShareAudioPolicy.errorForResolverCode(failure.code), failure,
                    )
                } catch (failure: IOException) {
                    throw ShareExportException(ShareExportError.AUDIO_NETWORK, failure)
                }
                if (!ShareAudioPolicy.segmentFits(
                        clipStartMs, durationMs, stream.durationMs,
                    )
                ) {
                    throw ShareExportException(ShareExportError.AUDIO_UNAVAILABLE)
                }
                val target = File(
                    dir, ShareAudioPolicy.cacheFileName(song.id, stream.itag),
                )
                if (ShareAudioPolicy.isCacheUsable(
                        target.length(),
                        System.currentTimeMillis() - target.lastModified(),
                    ) && verifyAudio(target)
                ) {
                    onProgress(1f)
                    return@withContext Uri.fromFile(target)
                }
                download(stream, target, onProgress)
                prune(dir, keep = target)
                Log.i(
                    TAG,
                    "share audio fetched client=${stream.clientName} " +
                        "itag=${stream.itag} bytes=${target.length()}",
                )
                return@withContext Uri.fromFile(target)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: ShareExportException) {
                lastFailure = failure
                if (failure.error != ShareExportError.AUDIO_NETWORK || attempt == 1) {
                    throw failure
                }
                // Stale/403ing URL or a dropped connection: drop the cached
                // stream so the retry resolves a fresh one, then try once.
                Log.w(TAG, "share audio attempt $attempt failed, retrying fresh")
                InnerTube.invalidateStream(song.id)
                onProgress(0f)
            }
        }
        throw lastFailure ?: ShareExportException(ShareExportError.AUDIO_NETWORK)
    }

    private fun cachedFile(dir: File, songId: String): File? {
        val prefix = ShareAudioPolicy.cachePrefix(songId)
        val now = System.currentTimeMillis()
        return dir.listFiles()
            ?.filter { file ->
                file.isFile && file.name.startsWith(prefix) &&
                    file.name.endsWith(".audio") &&
                    ShareAudioPolicy.isCacheUsable(
                        file.length(), now - file.lastModified(),
                    )
            }
            ?.maxByOrNull { it.lastModified() }
            ?.takeIf { verifyAudio(it) }
    }

    private suspend fun download(
        stream: InnerTube.StreamInfo,
        target: File,
        onProgress: (Float) -> Unit,
    ) {
        val part = File(target.parentFile, target.name + ".part")
        part.delete()
        try {
            val request = Request.Builder()
                .url(stream.url)
                .header("User-Agent", stream.userAgent.ifBlank { Http.USER_AGENT })
                .build()
            Http.client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw ShareExportException(
                        ShareExportError.AUDIO_NETWORK,
                        IOException("share audio HTTP ${response.code}"),
                    )
                }
                val body = response.body ?: throw ShareExportException(
                    ShareExportError.AUDIO_NETWORK,
                    IOException("share audio empty body"),
                )
                val total = when {
                    stream.contentLength > 0L -> stream.contentLength
                    body.contentLength() > 0L -> body.contentLength()
                    else -> -1L
                }
                var downloaded = 0L
                var lastEmitMs = 0L
                body.byteStream().use { input ->
                    part.outputStream().buffered().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val read = input.read(buffer)
                            if (read <= 0) break
                            output.write(buffer, 0, read)
                            downloaded += read
                            val now = System.currentTimeMillis()
                            if (now - lastEmitMs >= 120L) {
                                lastEmitMs = now
                                onProgress(
                                    ShareAudioPolicy.progressFraction(downloaded, total),
                                )
                            }
                        }
                        output.flush()
                    }
                }
                if (downloaded <= 0L || (total > 0L && downloaded < total)) {
                    throw ShareExportException(
                        ShareExportError.AUDIO_NETWORK,
                        IOException("share audio incomplete $downloaded/$total"),
                    )
                }
            }
            if (!verifyAudio(part)) {
                throw ShareExportException(
                    ShareExportError.AUDIO_NETWORK,
                    IOException("share audio unreadable after fetch"),
                )
            }
            if (target.exists()) target.delete()
            if (!part.renameTo(target)) {
                part.copyTo(target, overwrite = true)
                part.delete()
            }
            onProgress(1f)
        } catch (cancelled: CancellationException) {
            part.delete()
            throw cancelled
        } catch (failure: ShareExportException) {
            part.delete()
            throw failure
        } catch (failure: IOException) {
            part.delete()
            throw ShareExportException(ShareExportError.AUDIO_NETWORK, failure)
        }
    }

    /** Same integrity gate as offline downloads: a real, timed audio file. */
    private fun verifyAudio(file: File): Boolean {
        if (!file.isFile || file.length() <= 0L) return false
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(file.absolutePath)
            val duration = retriever
                .extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: 0L
            duration > 0L
        } catch (_: Exception) {
            false
        } finally {
            try { retriever.release() } catch (_: Exception) { }
        }
    }

    /** Bound the temporary cache: newest entries win, stale ones go. */
    private fun prune(dir: File, keep: File) {
        val now = System.currentTimeMillis()
        val entries = dir.listFiles()
            ?.filter { it.isFile && it.name.endsWith(".audio") }
            ?.sortedByDescending { it.lastModified() }
            .orEmpty()
        entries.forEachIndexed { index, file ->
            val stale = !ShareAudioPolicy.isCacheUsable(
                file.length(), now - file.lastModified(),
            )
            if (file != keep && (stale || index >= ShareAudioPolicy.MAX_CACHED_SONGS)) {
                file.delete()
            }
        }
        dir.listFiles()
            ?.filter { it.isFile && it.name.endsWith(".part") }
            ?.forEach { it.delete() }
    }
}
