package com.app.euristic.share

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.core.graphics.createBitmap
import androidx.core.graphics.withClip
import androidx.core.graphics.withScale
import androidx.core.net.toUri
import com.app.euristic.data.Song
import com.app.euristic.data.formatDuration
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.min

/**
 * Local share rendering: song card / poster bitmaps and a short lyric video
 * (MediaCodec H.264 + MediaMuxer), all written under cacheDir/share so Cache
 * management accounts for them. Sharing goes through FileProvider only.
 */
object ShareRender {
    fun shareDir(context: Context): File = File(context.cacheDir, "share").apply { mkdirs() }

    fun uriFor(context: Context, file: File): Uri =
        FileProvider.getUriForFile(context, context.packageName + ".fileprovider", file)

    fun shareFileIntent(context: Context, file: File, mimeType: String, text: String): Intent =
        Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uriFor(context, file))
            putExtra(Intent.EXTRA_TEXT, text)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }

    fun shareTextIntent(text: String): Intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, text)
    }

    /**
     * Now-playing style card. [volumePercent] is drawn only when the
     * shareVolume setting is on (caller passes null otherwise).
     */
    fun renderSongCard(
        song: Song,
        artwork: Bitmap?,
        lyricsLine: String = "",
        volumePercent: Int? = null,
        width: Int = 1080,
        height: Int = 1350,
        seedColor: Int = android.graphics.Color.rgb(255, 109, 0),
    ): Bitmap {
        val bitmap = createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        drawBackdrop(canvas, width, height, seedColor)
        val margin = width * 0.08f
        val artSize = width - margin * 2
        val artRect = RectF(margin, margin, margin + artSize, margin + artSize)
        drawArtwork(canvas, artwork, artRect, width * 0.045f)
        var y = artRect.bottom + height * 0.055f
        val titlePaint = textPaint(width * 0.052f, bold = true)
        y = drawWrapped(canvas, song.title, margin, y, width - margin * 2, titlePaint, 2)
        val artistPaint = textPaint(width * 0.038f, alpha = 210)
        y = drawWrapped(canvas, song.artist, margin, y + height * 0.012f, width - margin * 2, artistPaint, 1)
        if (lyricsLine.isNotBlank()) {
            val lyricPaint = textPaint(width * 0.036f, alpha = 235)
            y = drawWrapped(
                canvas, lyricsLine, margin, y + height * 0.03f,
                width - margin * 2, lyricPaint, 3,
            )
        }
        val meta = buildString {
            append(formatDuration(song.durationMs))
            if (song.album.isNotBlank()) append(" · ").append(song.album)
            if (volumePercent != null) append(" · ").append(volumePercent).append('%')
        }
        canvas.drawText(meta, margin, height - height * 0.075f, textPaint(width * 0.032f, alpha = 190))
        drawWatermark(canvas, width, height)
        return bitmap
    }

    fun renderLyricsPoster(
        song: Song,
        lines: List<String>,
        artwork: Bitmap?,
        width: Int = 1080,
        height: Int = 1920,
        seedColor: Int = android.graphics.Color.rgb(255, 45, 0),
    ): Bitmap {
        val bitmap = createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        drawBackdrop(canvas, width, height, seedColor)
        val margin = width * 0.09f
        var y = height * 0.10f
        val artSize = width * 0.34f
        drawArtwork(canvas, artwork, RectF(margin, y, margin + artSize, y + artSize), width * 0.04f)
        val titlePaint = textPaint(width * 0.045f, bold = true)
        drawWrapped(canvas, song.title, margin + artSize + margin * 0.5f, y + width * 0.06f,
            width - margin * 2 - artSize, titlePaint, 2)
        val artistPaint = textPaint(width * 0.034f, alpha = 210)
        drawWrapped(canvas, song.artist, margin + artSize + margin * 0.5f, y + width * 0.20f,
            width - margin * 2 - artSize, artistPaint, 1)
        y += artSize + height * 0.07f
        val lyricPaint = textPaint(width * 0.052f, bold = true)
        for (line in lines.take(8)) {
            if (y > height * 0.88f) break
            y = drawWrapped(canvas, line, margin, y, width - margin * 2, lyricPaint, 2)
            y += height * 0.022f
        }
        drawWatermark(canvas, width, height)
        return bitmap
    }

    suspend fun saveBitmap(context: Context, bitmap: Bitmap, name: String): File =
        withContext(Dispatchers.IO) {
            val file = File(shareDir(context), name)
            file.outputStream().buffered().use { out ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
            file
        }

    /**
     * Short lyric video: artwork + highlighted lines over [durationMs],
     * H.264 in MP4 via MediaCodec/MediaMuxer. 720x1280 @ 24fps keeps the
     * render fast and the file small; no audio track (share targets add it).
     */
    suspend fun renderLyricVideo(
        context: Context,
        song: Song,
        artwork: Bitmap?,
        lines: List<String>,
        durationMs: Long = 12_000L,
        onProgress: (Float) -> Unit = {},
    ): Result<File> = withContext(Dispatchers.Default) {
        runCatching {
            val width = 720
            val height = 1280
            val fps = 24
            val frames = (durationMs / 1000f * fps).toInt().coerceIn(fps, fps * 30)
            val outFile = File(shareDir(context), "euristic_${song.id.hashCode()}.mp4")
            val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, 2_500_000)
                setInteger(MediaFormat.KEY_FRAME_RATE, fps)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2)
            }
            val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            val surface = codec.createInputSurface()
            codec.start()
            val muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            var trackIndex = -1
            var muxerStarted = false
            val bufferInfo = MediaCodec.BufferInfo()
            try {
                for (frame in 0 until frames) {
                    val progress = frame.toFloat() / frames
                    val canvas = surface.lockCanvas(null)
                    try {
                        drawVideoFrame(canvas, song, artwork, lines, progress, width, height)
                    } finally {
                        surface.unlockCanvasAndPost(canvas)
                    }
                    drainEncoder(codec, muxer, bufferInfo, endOfStream = false) { index ->
                        if (trackIndex < 0) {
                            trackIndex = index
                            muxerStarted = true
                        }
                    }
                    onProgress(progress)
                }
                codec.signalEndOfInputStream()
                drainEncoder(codec, muxer, bufferInfo, endOfStream = true) { index ->
                    if (trackIndex < 0) {
                        trackIndex = index
                        muxerStarted = true
                    }
                }
            } finally {
                val _ = runCatching { codec.stop() }
                codec.release()
                surface.release()
                if (muxerStarted) { val _ = runCatching { muxer.stop() } }
                muxer.release()
            }
            check(outFile.exists() && outFile.length() > 0) { "video render failed" }
            outFile
        }
    }

    private fun drainEncoder(
        codec: MediaCodec,
        muxer: MediaMuxer,
        info: MediaCodec.BufferInfo,
        endOfStream: Boolean,
        onTrack: (Int) -> Unit,
    ) {
        var track = -1
        while (true) {
            val index = codec.dequeueOutputBuffer(info, if (endOfStream) 10_000 else 0)
            when {
                index == MediaCodec.INFO_TRY_AGAIN_LATER -> if (endOfStream) continue else return
                index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    track = muxer.addTrack(codec.outputFormat)
                    muxer.start()
                    onTrack(track)
                }
                index >= 0 -> {
                    val buffer = codec.getOutputBuffer(index)
                    if (buffer != null && info.size > 0 && track >= 0) {
                        buffer.position(info.offset)
                        buffer.limit(info.offset + info.size)
                        muxer.writeSampleData(track, buffer, info)
                    }
                    val eos = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                    codec.releaseOutputBuffer(index, false)
                    if (eos) return
                }
                else -> return
            }
        }
    }

    private fun drawVideoFrame(
        canvas: Canvas,
        song: Song,
        artwork: Bitmap?,
        lines: List<String>,
        progress: Float,
        width: Int,
        height: Int,
    ) {
        drawBackdrop(canvas, width, height, android.graphics.Color.rgb(255, 45, 0))
        val margin = width * 0.09f
        val artSize = width - margin * 2
        val zoom = 1f + progress * 0.04f
        canvas.withScale(zoom, zoom, width / 2f, height * 0.32f) {
            drawArtwork(canvas, artwork, RectF(margin, height * 0.08f, margin + artSize, height * 0.08f + artSize), 36f)
        }
        var y = height * 0.08f + artSize + height * 0.06f
        y = drawWrapped(canvas, song.title, margin, y, width - margin * 2, textPaint(40f, bold = true), 2)
        y = drawWrapped(canvas, song.artist, margin, y + 10f, width - margin * 2, textPaint(30f, alpha = 210), 1)
        val active = if (lines.isEmpty()) -1 else min(lines.lastIndex, (progress * lines.size).toInt())
        var lyricY = y + height * 0.05f
        lines.forEachIndexed { index, line ->
            if (lyricY > height * 0.92f) return@forEachIndexed
            val paint = textPaint(36f, bold = index == active, alpha = if (index == active) 255 else 120)
            lyricY = drawWrapped(canvas, line, margin, lyricY, width - margin * 2, paint, 2) + 14f
        }
        drawWatermark(canvas, width, height)
    }

    internal fun drawBackdrop(canvas: Canvas, width: Int, height: Int, seedColor: Int) {
        val paint = Paint().apply {
            shader = LinearGradient(
                0f, 0f, width.toFloat(), height.toFloat(),
                intArrayOf(darken(seedColor, 0.25f), android.graphics.Color.rgb(11, 7, 5)),
                null, Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
    }

    internal fun drawArtwork(canvas: Canvas, artwork: Bitmap?, rect: RectF, radius: Float) {
        val clip = android.graphics.Path().apply {
            addRoundRect(rect, radius, radius, android.graphics.Path.Direction.CW)
        }
        canvas.withClip(clip) {
            if (artwork != null) {
                val src = centerCrop(artwork.width, artwork.height, rect.width() / rect.height())
                canvas.drawBitmap(artwork, src, rect, Paint(Paint.FILTER_BITMAP_FLAG))
            } else {
                val paint = Paint().apply {
                    shader = LinearGradient(
                        rect.left, rect.top, rect.right, rect.bottom,
                        intArrayOf(
                            android.graphics.Color.rgb(255, 45, 0),
                            android.graphics.Color.rgb(255, 196, 0),
                        ),
                        null, Shader.TileMode.CLAMP,
                    )
                }
                canvas.drawRect(rect, paint)
            }
        }
    }

    private fun centerCrop(srcW: Int, srcH: Int, targetRatio: Float): android.graphics.Rect {
        val srcRatio = srcW.toFloat() / srcH.coerceAtLeast(1)
        return if (srcRatio > targetRatio) {
            val w = (srcH * targetRatio).toInt()
            android.graphics.Rect((srcW - w) / 2, 0, (srcW + w) / 2, srcH)
        } else {
            val h = (srcW / targetRatio).toInt()
            android.graphics.Rect(0, (srcH - h) / 2, srcW, (srcH + h) / 2)
        }
    }

    internal fun textPaint(size: Float, bold: Boolean = false, alpha: Int = 255): Paint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            textSize = size
            this.alpha = alpha
            typeface = if (bold) {
                android.graphics.Typeface.create(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD)
            } else {
                android.graphics.Typeface.DEFAULT
            }
        }

    /** Word-wrap up to [maxLines]; returns the y below the last line. */
    internal fun drawWrapped(
        canvas: Canvas,
        text: String,
        x: Float,
        y: Float,
        maxWidth: Float,
        paint: Paint,
        maxLines: Int,
    ): Float {
        val words = text.split(Regex("\\s+")).filter { it.isNotBlank() }
        var line = ""
        var lines = 0
        var cursorY = y
        val lineHeight = paint.textSize * 1.25f
        for (word in words) {
            val candidate = if (line.isEmpty()) word else "$line $word"
            if (paint.measureText(candidate) > maxWidth && line.isNotEmpty()) {
                canvas.drawText(line, x, cursorY, paint)
                cursorY += lineHeight
                lines++
                if (lines >= maxLines) return cursorY
                line = word
            } else {
                line = candidate
            }
        }
        if (line.isNotEmpty() && lines < maxLines) {
            canvas.drawText(line, x, cursorY, paint)
            cursorY += lineHeight
        }
        return cursorY
    }

    internal fun drawWatermark(canvas: Canvas, width: Int, height: Int) {
        val paint = textPaint(width * 0.03f, bold = true, alpha = 220)
        val label = "Euristic"
        val x = width - paint.measureText(label) - width * 0.06f
        canvas.drawText(label, x, height - height * 0.035f, paint)
    }

    internal fun darken(color: Int, factor: Float): Int {
        val r = ((color shr 16) and 0xFF) * factor
        val g = ((color shr 8) and 0xFF) * factor
        val b = (color and 0xFF) * factor
        return android.graphics.Color.rgb(r.toInt(), g.toInt(), b.toInt())
    }
}

/** Listen-Together payload: no server, just a shareable sync snapshot. */
data class ListenPayload(
    val roomCode: String,
    val songId: String,
    val title: String,
    val artist: String,
    val positionMs: Long,
    val sentAtMs: Long,
    val isPlaying: Boolean,
) {
    fun encode(): String {
        fun enc(value: String) = java.net.URLEncoder.encode(value, "UTF-8")
        return "euristic://listen?room=${enc(roomCode)}&song=${enc(songId)}" +
            "&title=${enc(title)}&artist=${enc(artist)}&pos=$positionMs" +
            "&at=$sentAtMs&playing=${if (isPlaying) 1 else 0}"
    }

    /** Position the receiver should seek to, compensating for transit time. */
    fun compensatedPositionMs(nowMs: Long): Long =
        if (isPlaying) positionMs + (nowMs - sentAtMs).coerceAtLeast(0) else positionMs

    companion object {
        fun decode(text: String): ListenPayload? {
            val uri = runCatching { text.trim().toUri() }.getOrNull() ?: return null
            if (uri.scheme != "euristic" || uri.host != "listen") return null
            val songId = uri.getQueryParameter("song")?.takeIf { it.isNotBlank() } ?: return null
            return ListenPayload(
                roomCode = uri.getQueryParameter("room").orEmpty(),
                songId = songId,
                title = uri.getQueryParameter("title").orEmpty(),
                artist = uri.getQueryParameter("artist").orEmpty(),
                positionMs = uri.getQueryParameter("pos")?.toLongOrNull() ?: 0L,
                sentAtMs = uri.getQueryParameter("at")?.toLongOrNull() ?: 0L,
                isPlaying = uri.getQueryParameter("playing") == "1",
            )
        }

        fun newRoomCode(random: kotlin.random.Random = kotlin.random.Random.Default): String {
            val alphabet = "ABCDEFGHJKMNPQRSTUVWXYZ23456789"
            return (1..6).map { alphabet[random.nextInt(alphabet.length)] }.joinToString("")
        }
    }
}
