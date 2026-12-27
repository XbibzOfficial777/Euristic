package com.app.euristic.data

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest

/** Result of a MediaStore scan, with permission state the UI can act on. */
data class LocalLibraryResult(
    val songs: List<Song> = emptyList(),
    val permissionDenied: Boolean = false,
    val errorCode: String? = null,
)

/** Result of a SAF import; corrupt/unreadable files are counted, not fatal. */
data class SafImportResult(
    val songs: List<Song> = emptyList(),
    val skipped: Int = 0,
    val permissionDenied: Boolean = false,
    val errorCode: String? = null,
)

/** Pure local-file helpers. Unit-tested. */
object LocalFilePolicy {
    private val audioExtensions = setOf(
        "flac", "mp3", "m4a", "aac", "ogg", "opus", "wav", "aiff", "alac", "wma", "mid", "midi",
    )

    fun isAudioFile(name: String, mimeType: String?): Boolean {
        if (mimeType != null && mimeType.startsWith("audio/")) return true
        val ext = name.substringAfterLast('.', "").lowercase()
        return ext in audioExtensions
    }

    fun isFlac(name: String, mimeType: String?): Boolean =
        mimeType?.contains("flac") == true || name.lowercase().endsWith(".flac")

    /**
     * Ogg Opus candidate for the Concentus probe (audit #8). `.ogg` is
     * included because Opus-in-Ogg is often named that way; the probe
     * itself rejects Vorbis (no OpusHead), so this only gates the attempt.
     */
    fun isOpusCandidate(name: String, mimeType: String?): Boolean =
        mimeType?.contains("opus") == true ||
            name.lowercase().let { it.endsWith(".opus") || it.endsWith(".ogg") }

    /** "01 - Artist - Title.flac" -> "Title"; plain names pass through. */
    fun titleFromFileName(name: String): String {
        val base = name.substringBeforeLast('.').trim()
        val withoutTrack = base.replace(Regex("^\\d{1,3}[\\s._-]+"), "").trim()
        val parts = withoutTrack.split(" - ").map { it.trim() }.filter { it.isNotBlank() }
        return when {
            parts.size >= 2 -> parts.last()
            withoutTrack.isNotBlank() -> withoutTrack
            else -> base
        }
    }

    fun artistFromFileName(name: String): String {
        val base = name.substringBeforeLast('.').replace(Regex("^\\d{1,3}[\\s._-]+"), "").trim()
        val parts = base.split(" - ").map { it.trim() }.filter { it.isNotBlank() }
        return if (parts.size >= 2) parts.first() else ""
    }

    /** Stable id for a SAF document so re-imports dedupe. */
    fun safSongId(uriString: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(uriString.toByteArray())
        return "saf:" + digest.joinToString("") { "%02x".format(it) }.take(24)
    }
}

/**
 * On-device audio (including FLAC) from MediaStore, plus SAF file/folder
 * import for files MediaStore cannot see. Titles/artists are left blank when
 * unknown so the UI supplies localized fallbacks instead of hardcoded text.
 */
object LocalLibrary {

    fun hasAudioPermission(context: Context): Boolean {
        val permission = if (Build.VERSION.SDK_INT >= 33) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
        return ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
    }

    suspend fun load(context: Context): List<Song> = loadResult(context).songs

    suspend fun loadResult(context: Context): LocalLibraryResult = withContext(Dispatchers.IO) {
        if (!hasAudioPermission(context)) {
            return@withContext LocalLibraryResult(permissionDenied = true, errorCode = "permission_audio_denied")
        }
        val songs = mutableListOf<Song>()
        val collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        val projection = mutableListOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.ALBUM_ID,
            MediaStore.Audio.Media.MIME_TYPE,
            MediaStore.Audio.Media.SIZE,
            MediaStore.Audio.Media.DISPLAY_NAME,
        )
        if (Build.VERSION.SDK_INT >= 30) {
            projection += MediaStore.Audio.Media.IS_TRASHED
            projection += MediaStore.Audio.Media.IS_PENDING
        }
        val selection = "${MediaStore.Audio.Media.IS_MUSIC} != 0 OR " +
            "${MediaStore.Audio.Media.MIME_TYPE} LIKE 'audio/%'"
        try {
            context.contentResolver.query(
                collection,
                projection.toTypedArray(),
                selection,
                null,
                "${MediaStore.Audio.Media.TITLE} ASC",
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                val titleCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                val artistCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                val albumCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
                val durationCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
                val albumIdCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
                val sizeCol = cursor.getColumnIndex(MediaStore.Audio.Media.SIZE)
                val nameCol = cursor.getColumnIndex(MediaStore.Audio.Media.DISPLAY_NAME)
                val trashedCol = if (Build.VERSION.SDK_INT >= 30) {
                    cursor.getColumnIndex(MediaStore.Audio.Media.IS_TRASHED)
                } else {
                    -1
                }
                val pendingCol = if (Build.VERSION.SDK_INT >= 30) {
                    cursor.getColumnIndex(MediaStore.Audio.Media.IS_PENDING)
                } else {
                    -1
                }
                while (cursor.moveToNext()) {
                    if (trashedCol >= 0 && cursor.getInt(trashedCol) != 0) continue
                    if (pendingCol >= 0 && cursor.getInt(pendingCol) != 0) continue
                    val size = if (sizeCol >= 0) cursor.getLong(sizeCol) else -1L
                    if (size == 0L) continue // corrupt/empty placeholder row
                    val id = cursor.getLong(idCol)
                    val uri = ContentUris.withAppendedId(collection, id)
                    val albumId = cursor.getLong(albumIdCol)
                    val artwork = if (albumId > 0) {
                        ContentUris.withAppendedId(
                            "content://media/external/audio/albumart".toUri(),
                            albumId,
                        ).toString()
                    } else {
                        ""
                    }
                    val displayName = if (nameCol >= 0) cursor.getString(nameCol).orEmpty() else ""
                    val title = cursor.getString(titleCol).orEmpty().trim()
                        .ifBlank { LocalFilePolicy.titleFromFileName(displayName) }
                    val artist = cursor.getString(artistCol).orEmpty().trim()
                        .takeUnless { it.equals("<unknown>", ignoreCase = true) }
                        .orEmpty()
                        .ifBlank { LocalFilePolicy.artistFromFileName(displayName) }
                    songs += Song(
                        id = "local:$id",
                        title = title,
                        artist = artist,
                        album = cursor.getString(albumCol).orEmpty(),
                        durationMs = cursor.getLong(durationCol).coerceAtLeast(0),
                        artworkUrl = artwork,
                        source = SongSource.LOCAL,
                        localUri = uri.toString(),
                    )
                }
            }
            LocalLibraryResult(songs = songs.distinctBy { it.localUri })
        } catch (e: SecurityException) {
            LocalLibraryResult(permissionDenied = true, errorCode = "permission_audio_denied")
        } catch (e: Exception) {
            LocalLibraryResult(songs = songs, errorCode = "local_library_unavailable")
        }
    }

    // ------------------------------------------------------------------ SAF

    /**
     * Import SAF-picked files. Read permission is persisted so the songs keep
     * playing after process death; metadata comes from MediaMetadataRetriever
     * with filename fallbacks. Corrupt files are skipped and counted.
     */
    suspend fun importFiles(context: Context, uris: List<Uri>): SafImportResult =
        withContext(Dispatchers.IO) {
            val songs = mutableListOf<Song>()
            var skipped = 0
            var denied = false
            for (uri in uris) {
                persistReadPermission(context, uri)
                val song = runCatching { songFromUri(context, uri) }
                    .onFailure { if (it is SecurityException) denied = true }
                    .getOrNull()
                if (song != null) songs += song else skipped++
            }
            SafImportResult(
                songs = songs.distinctBy { it.id },
                skipped = skipped,
                permissionDenied = denied && songs.isEmpty(),
                errorCode = if (denied && songs.isEmpty()) "permission_saf_denied" else null,
            )
        }

    /**
     * Import a SAF-picked folder tree (recursive, bounded). The tree grant is
     * persisted; only audio documents are collected.
     */
    suspend fun importFolder(context: Context, treeUri: Uri, maxFiles: Int = 2000): SafImportResult =
        withContext(Dispatchers.IO) {
            persistReadPermission(context, treeUri)
            val documentUris = mutableListOf<Uri>()
            var denied = false
            try {
                val rootId = DocumentsContract.getTreeDocumentId(treeUri)
                collectDocuments(context, treeUri, rootId, documentUris, maxFiles, depth = 0)
            } catch (e: SecurityException) {
                denied = true
            } catch (e: Exception) {
                return@withContext SafImportResult(
                    permissionDenied = denied,
                    errorCode = "saf_folder_unavailable",
                )
            }
            if (denied && documentUris.isEmpty()) {
                return@withContext SafImportResult(
                    permissionDenied = true,
                    errorCode = "permission_saf_denied",
                )
            }
            val imported = importFiles(context, documentUris)
            imported.copy(skipped = imported.skipped)
        }

    private fun collectDocuments(
        context: Context,
        treeUri: Uri,
        parentDocumentId: String,
        out: MutableList<Uri>,
        maxFiles: Int,
        depth: Int,
    ) {
        if (out.size >= maxFiles || depth > 8) return
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocumentId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
        )
        context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
            while (cursor.moveToNext() && out.size < maxFiles) {
                val documentId = cursor.getString(0) ?: continue
                val name = cursor.getString(1).orEmpty()
                val mime = cursor.getString(2)
                if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                    collectDocuments(context, treeUri, documentId, out, maxFiles, depth + 1)
                } else if (LocalFilePolicy.isAudioFile(name, mime)) {
                    out += DocumentsContract.buildDocumentUriUsingTree(treeUri, documentId)
                }
            }
        }
    }

    private fun persistReadPermission(context: Context, uri: Uri) {
        val _ = runCatching {
            context.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION,
            )
        }
    }

    /** Build a [Song] from a content/file URI; null when unreadable/corrupt. */
    fun songFromUri(context: Context, uri: Uri): Song? {
        val displayName = queryDisplayName(context, uri)
        val mime = runCatching { context.contentResolver.getType(uri) }.getOrNull()
        if (!LocalFilePolicy.isAudioFile(displayName, mime) && mime != null) return null
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, uri)
            val duration = retriever
                .extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: 0L
            if (duration <= 0 && !LocalFilePolicy.isAudioFile(displayName, mime)) return null
            val title = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
                ?.trim()?.takeIf { it.isNotBlank() }
                ?: LocalFilePolicy.titleFromFileName(displayName)
            val artist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                ?.trim()?.takeIf { it.isNotBlank() }
                ?: retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST)
                    ?.trim()?.takeIf { it.isNotBlank() }
                ?: LocalFilePolicy.artistFromFileName(displayName)
            val album = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)
                ?.trim().orEmpty()
            return Song(
                id = LocalFilePolicy.safSongId(uri.toString()),
                title = title,
                artist = artist,
                album = album,
                durationMs = duration.coerceAtLeast(0),
                source = SongSource.LOCAL,
                localUri = uri.toString(),
            )
        } catch (e: SecurityException) {
            throw e
        } catch (e: Exception) {
            // Platform retriever rejected it. A local .opus the Concentus
            // probe can actually decode is still a real, playable song
            // (audit #8) — import it with filename metadata instead of
            // counting it corrupt. Anything else stays skipped.
            if (LocalFilePolicy.isOpusCandidate(displayName, mime)) {
                val probe = runCatching {
                    context.contentResolver.openInputStream(uri)?.use {
                        com.app.euristic.audio.OpusFallback.probeOggOpus(it)
                    }
                }.getOrNull()
                if (probe?.valid == true) {
                    return Song(
                        id = LocalFilePolicy.safSongId(uri.toString()),
                        title = LocalFilePolicy.titleFromFileName(displayName),
                        artist = LocalFilePolicy.artistFromFileName(displayName),
                        durationMs = 0L,
                        source = SongSource.LOCAL,
                        localUri = uri.toString(),
                    )
                }
            }
            return null
        } finally {
            val _ = runCatching { retriever.release() }
        }
    }

    private fun queryDisplayName(context: Context, uri: Uri): String {
        if (uri.scheme == "file") return File(uri.path.orEmpty()).name
        return runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0).orEmpty() else ""
            }.orEmpty()
        }.getOrDefault("")
    }

    fun queryFileSize(context: Context, uri: Uri): Long {
        if (uri.scheme == "file") {
            return File(uri.path.orEmpty()).takeIf { it.exists() }?.length() ?: -1L
        }
        return runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.SIZE),
                null,
                null,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getLong(0) else -1L
            } ?: -1L
        }.getOrDefault(-1L)
    }

    /**
     * Codec/sample-rate/bitrate/file-size for a local or downloaded song, via
     * MediaMetadataRetriever + MediaExtractor. Safe on corrupt files.
     */
    suspend fun audioInfo(context: Context, song: Song): SongAudioInfo = withContext(Dispatchers.IO) {
        val uriString = song.localUri.ifBlank { return@withContext SongAudioInfo() }
        val uri = uriString.toUri()
        var codec = ""
        var sampleRate = 0
        var bitrate = 0
        var durationMs = song.durationMs
        var mime = ""

        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, uri)
            bitrate = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)
                ?.toIntOrNull() ?: 0
            if (Build.VERSION.SDK_INT >= 31) {
                sampleRate = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_SAMPLERATE)
                    ?.toIntOrNull() ?: 0
            }
            val duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: 0L
            if (duration > 0) durationMs = duration
            mime = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_MIMETYPE).orEmpty()
        } catch (e: Exception) {
            // Corrupt/unreadable: fall through with whatever we have.
        } finally {
            val _ = runCatching { retriever.release() }
        }

        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(context, uri, null)
            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i)
                val trackMime = format.getString(MediaFormat.KEY_MIME).orEmpty()
                if (!trackMime.startsWith("audio/")) continue
                mime = trackMime
                if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                    sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                }
                if (bitrate <= 0 && format.containsKey(MediaFormat.KEY_BIT_RATE)) {
                    bitrate = format.getInteger(MediaFormat.KEY_BIT_RATE)
                }
                break
            }
        } catch (e: Exception) {
            // Extractor cannot parse some containers; retriever data still stands.
        } finally {
            val _ = runCatching { extractor.release() }
        }

        codec = StreamQuality.codecOf(mime).ifBlank {
            when {
                uriString.lowercase().endsWith(".flac") -> "flac"
                uriString.lowercase().endsWith(".mp3") -> "mp3"
                uriString.lowercase().endsWith(".m4a") -> "aac"
                uriString.lowercase().endsWith(".opus") -> "opus"
                uriString.lowercase().endsWith(".ogg") -> "vorbis"
                else -> ""
            }
        }
        // Concentus probe (audit #8): for Ogg/Opus candidates, actually
        // decode the first packets from a bounded prefix. This validates
        // the file (a .ogg that is really Opus reports codec opus, a
        // corrupt one reports probe-invalid) and fills sample rate /
        // channels the platform extractor may not expose. Runs on IO,
        // reads at most OpusFallback.MAX_PROBE_BYTES.
        var opusProbeValid = false
        var opusChannels = 0
        if (LocalFilePolicy.isOpusCandidate(uriString, mime) || codec == "opus") {
            val probe = runCatching {
                context.contentResolver.openInputStream(uri)?.use {
                    com.app.euristic.audio.OpusFallback.probeOggOpus(it)
                }
            }.getOrNull()
            if (probe != null && probe.valid) {
                opusProbeValid = true
                opusChannels = probe.channels
                codec = "opus"
                if (sampleRate <= 0) sampleRate = probe.sampleRate
            }
        }
        SongAudioInfo(
            codec = codec,
            mimeType = mime,
            bitrateBps = bitrate,
            sampleRateHz = sampleRate,
            qualityCode = StreamQuality.code(
                if (codec == "flac") "audio/flac" else mime,
                bitrate,
            ),
            qualityLabel = StreamQuality.localLabel(codec, bitrate, sampleRate),
            durationMs = durationMs,
            fileSizeBytes = queryFileSize(context, uri),
            opusProbeValid = opusProbeValid,
            opusChannels = opusChannels,
        )
    }
}
