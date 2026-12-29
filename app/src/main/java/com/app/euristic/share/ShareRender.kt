package com.app.euristic.share

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import androidx.core.content.FileProvider
import androidx.core.graphics.createBitmap
import androidx.core.graphics.withClip
import androidx.core.graphics.withRotation
import androidx.core.graphics.withScale
import androidx.core.graphics.withTranslation
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.vector.PathParser
import androidx.core.net.toUri
import com.app.euristic.data.Song
import com.app.euristic.data.downloadFileName
import com.app.euristic.data.formatDuration
import com.app.euristic.lyrics.LyricLine
import com.app.euristic.lyrics.LyricWord
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import kotlin.math.abs
import kotlin.math.min

/** Editor aspect ratios (reference: Status 9:16, Postingan 4:5, Kotak 1:1, Mendatar 16:9). */
enum class ShareAspect(val imageWidth: Int, val imageHeight: Int, val videoWidth: Int, val videoHeight: Int) {
    STATUS_9_16(1080, 1920, 720, 1280),
    POST_4_5(1080, 1350, 864, 1080),
    SQUARE_1_1(1440, 1440, 960, 960),
    WIDE_16_9(1920, 1080, 1280, 720),
}

/** Editor styles (reference: Sorot, Kutipan, Selotip, Pemutar). */
enum class LyricShareStyle { HIGHLIGHT, QUOTE, TAPE, PLAYER }

/** Editor backdrops (reference: Kabut, Sampul, Bening, Warna). */
enum class ShareBackdrop { MIST, COVER, CLEAR, COLOR }

/**
 * Everything the lyric share editor controls, in one pure value so the
 * preview, the image export and the video export render identically and
 * unit tests can pin the clamping rules.
 */
data class LyricShareConfig(
    val aspect: ShareAspect = ShareAspect.STATUS_9_16,
    val style: LyricShareStyle = LyricShareStyle.HIGHLIGHT,
    val backdrop: ShareBackdrop = ShareBackdrop.MIST,
    /** Index (into the shared lines) of the highlighted line for stills. */
    val highlightIndex: Int = 0,
    /** Sweep the active line word by word (Isi kata). */
    val fillWords: Boolean = true,
    /** Include the song audio clip in a video export (Suara lagu toggle). */
    val volume: Boolean = true,
    /** Where in the song the video clip starts (Potongan). */
    val clipStartMs: Long = 0L,
    val durationMs: Long = 12_000L,
    val textScale: Float = 1f,
    val alignCenter: Boolean = false,
    val seedColor: Int = 0xFFFF2D00.toInt(),
    val textColor: Int = 0xFFFFFFFF.toInt(),
) {
    fun normalized(lineCount: Int): LyricShareConfig = copy(
        highlightIndex = if (lineCount <= 0) 0 else highlightIndex.coerceIn(0, lineCount - 1),
        clipStartMs = clipStartMs.coerceAtLeast(0L),
        durationMs = durationMs.coerceIn(MIN_DURATION_MS, MAX_DURATION_MS),
        textScale = textScale.coerceIn(0.8f, 1.4f),
    )

    companion object {
        const val MIN_DURATION_MS = 3_000L
        const val MAX_DURATION_MS = 900_000L // full song, not a 30s clip
    }
}

/** Typed export failures so the UI can say exactly what went wrong, in locale. */
enum class ShareExportError {
    NO_LINES,
    ENCODER_FAILED,
    AUDIO_UNAVAILABLE,
    /** Song audio could not be fetched over the network; retry can help. */
    AUDIO_NETWORK,
    AUDIO_UNSUPPORTED,
    MUXER_FAILED,
    GALLERY_FAILED,
    INVALID_OUTPUT,
    IMAGE_FAILED,
}

class ShareExportException(
    val error: ShareExportError,
    cause: Throwable? = null,
) : Exception(error.name, cause)

/** Pure video parameters derived from a config; pinned by unit tests. */
data class LyricVideoSpec(
    val width: Int,
    val height: Int,
    val fps: Int,
    val bitRate: Int,
    val durationMs: Long,
) {
    val frames: Int get() = ((durationMs * fps) / 1000L).toInt().coerceAtLeast(fps)

    /** Exact presentation timestamp of [frame]; never wall-clock. */
    fun framePtsUs(frame: Int): Long = frame * 1_000_000L / fps

    fun framePositionMs(frame: Int): Long = frame * 1000L / fps
}

/**
 * Local share rendering: song card / lyric card bitmaps and a lyric video
 * (MediaCodec H.264 + optional AAC song clip + MediaMuxer), written under
 * cacheDir/share so Cache management accounts for them. Sharing goes through
 * FileProvider; [saveToGallery] publishes to MediaStore on request.
 *
 * Video pipeline notes (the old export failed on device): frames are fed to
 * the encoder as YUV byte buffers with explicit presentation timestamps.
 * The previous Surface/Canvas path could not set timestamps, so frames were
 * stamped with render wall-clock time, and the muxer track index was reset
 * on every drain call, silently dropping almost every encoded sample. The
 * result was a corrupt/near-empty MP4. Output is now validated with
 * MediaExtractor (dimensions, duration, audio track) before success.
 */
object ShareRender {
    private const val TAG = "EuristicExport"

    /**
     * Diagnostics for export failures: stage, canvas, attempt and the
     * exception class/message only — never song titles, URIs or paths, so
     * a user-shared logcat cannot leak library data.
     */
    internal fun logExport(stage: String, spec: LyricVideoSpec? = null, failure: Throwable? = null) {
        val canvas = spec?.let { " ${it.width}x${it.height}@${it.fps} ${it.bitRate}bps" }.orEmpty()
        if (failure == null) {
            Log.i(TAG, "export $stage$canvas")
        } else {
            val cause = failure.cause ?: failure
            Log.w(
                TAG,
                "export $stage failed$canvas: ${cause.javaClass.simpleName}: ${cause.message}",
            )
        }
    }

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

    fun videoSpec(config: LyricShareConfig): LyricVideoSpec {
        val normalized = config.normalized(lineCount = Int.MAX_VALUE)
        val width = normalized.aspect.videoWidth
        val height = normalized.aspect.videoHeight
        // ~0.11 bits/pixel/frame at 24fps: clean text edges, small file.
        // Full-song exports: fewer fps keeps encode time/size sane while
        // lyric scroll + word sweep stay smooth (12fps scroll is fluid).
        val fps = when {
            normalized.durationMs > 90_000L -> 12
            normalized.durationMs > 45_000L -> 15
            else -> 24
        }
        val bitRate = (width * height * fps * 11 / 100).coerceIn(1_200_000, 6_000_000)
        return LyricVideoSpec(width, height, fps = fps, bitRate = bitRate, durationMs = normalized.durationMs)
    }

    /** Scrolling window of [count] lines keeping [active] visible (lyrics
     *  move up as the song plays instead of freezing on the first lines). */
    internal fun lyricWindow(lines: List<LyricLine>, active: Int, count: Int): IntRange {
        if (lines.isEmpty()) return IntRange.EMPTY
        val start = (active - count / 3).coerceIn(0, maxOf(0, lines.size - count))
        return start until minOf(lines.size, start + count)
    }

    /** Active line index for a clip position; plain/untimed lines spread evenly. */
    fun activeLineIndex(lines: List<LyricLine>, positionMs: Long): Int {
        if (lines.isEmpty()) return -1
        val timed = lines.any { it.endMs > it.startMs }
        if (!timed) return -1
        return lines.indexOfLast { it.startMs <= positionMs }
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
        seedColor: Int = Color.rgb(255, 109, 0),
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
        seedColor: Int = Color.rgb(255, 45, 0),
    ): Bitmap {
        val bitmap = createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        drawBackdrop(canvas, width, height, seedColor)
        val margin = width * 0.09f
        var y = height * 0.10f
        val artSize = width * 0.34f
        drawArtwork(canvas, artwork, RectF(margin, y, margin + artSize, y + artSize), width * 0.04f)
        val titlePaint = textPaint(width * 0.045f, bold = true)
        drawWrapped(
            canvas, song.title, margin + artSize + margin * 0.5f, y + width * 0.06f,
            width - margin * 2 - artSize, titlePaint, 2,
        )
        val artistPaint = textPaint(width * 0.034f, alpha = 210)
        drawWrapped(
            canvas, song.artist, margin + artSize + margin * 0.5f, y + width * 0.20f,
            width - margin * 2 - artSize, artistPaint, 1,
        )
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

    /** Editor still image at the aspect's image resolution. */
    fun renderLyricCard(
        song: Song,
        lines: List<LyricLine>,
        artwork: Bitmap?,
        config: LyricShareConfig,
    ): Bitmap {
        val normalized = config.normalized(lines.size)
        val width = normalized.aspect.imageWidth
        val height = normalized.aspect.imageHeight
        val bitmap = createBitmap(width, height, Bitmap.Config.ARGB_8888)
        drawLyricCard(
            Canvas(bitmap), width, height, song, artwork, lines, normalized,
            positionMs = null, opaque = false,
        )
        return bitmap
    }

    /**
     * One editor frame. [positionMs] null renders the still (highlight line
     * fully lit); a position renders the video frame at that song time with
     * the active line and word sweep following the timings. [opaque] forces
     * an opaque backdrop for video (MP4 has no alpha; Bening becomes dark).
     */
    fun drawLyricCard(
        canvas: Canvas,
        width: Int,
        height: Int,
        song: Song,
        artwork: Bitmap?,
        lines: List<LyricLine>,
        config: LyricShareConfig,
        positionMs: Long?,
        opaque: Boolean,
    ) {
        val normalized = config.normalized(lines.size)
        drawShareBackdrop(canvas, width, height, artwork, normalized, opaque)
        val active = when {
            lines.isEmpty() -> -1
            positionMs == null -> normalized.highlightIndex
            else -> activeLineIndex(lines, positionMs)
                .takeIf { it >= 0 } ?: normalized.highlightIndex
        }
        when (normalized.style) {
            LyricShareStyle.PLAYER -> drawPlayerStyle(
                canvas, width, height, song, artwork, lines, normalized, active, positionMs,
            )
            LyricShareStyle.TAPE -> drawTapeStyle(
                canvas, width, height, song, artwork, lines, normalized, active, positionMs,
            )
            LyricShareStyle.QUOTE -> drawQuoteStyle(
                canvas, width, height, song, artwork, lines, normalized, active, positionMs,
            )
            LyricShareStyle.HIGHLIGHT -> drawHighlightStyle(
                canvas, width, height, song, artwork, lines, normalized, active, positionMs,
            )
        }
        drawWatermark(canvas, width, height)
    }

    private fun drawShareBackdrop(
        canvas: Canvas,
        width: Int,
        height: Int,
        artwork: Bitmap?,
        config: LyricShareConfig,
        opaque: Boolean,
    ) {
        when (config.backdrop) {
            ShareBackdrop.CLEAR -> if (opaque) {
                canvas.drawColor(Color.rgb(13, 17, 20))
            }
            ShareBackdrop.COLOR -> drawBackdrop(canvas, width, height, config.seedColor)
            ShareBackdrop.COVER, ShareBackdrop.MIST -> {
                if (artwork != null) {
                    val src = centerCrop(artwork.width, artwork.height, width.toFloat() / height)
                    canvas.drawBitmap(
                        artwork, src, RectF(0f, 0f, width.toFloat(), height.toFloat()),
                        Paint(Paint.FILTER_BITMAP_FLAG),
                    )
                } else {
                    drawBackdrop(canvas, width, height, config.seedColor)
                }
                // Kabut is a heavy dark mist over the cover; Sampul keeps the
                // cover readable with a lighter scrim. Both keep white lyric
                // text legible on bright/red artwork.
                val topAlpha = if (config.backdrop == ShareBackdrop.MIST) 205 else 120
                val bottomAlpha = if (config.backdrop == ShareBackdrop.MIST) 235 else 190
                val scrim = Paint().apply {
                    shader = LinearGradient(
                        0f, 0f, 0f, height.toFloat(),
                        intArrayOf(
                            Color.argb(topAlpha, 8, 10, 12),
                            Color.argb(bottomAlpha, 5, 6, 8),
                        ),
                        null, Shader.TileMode.CLAMP,
                    )
                }
                canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), scrim)
            }
        }
    }

    private fun lyricPaint(
        width: Int,
        config: LyricShareConfig,
        serif: Boolean,
        alpha: Int,
    ): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = config.textColor
        this.alpha = alpha
        textSize = width * 0.058f * config.textScale
        typeface = if (serif) {
            Typeface.create(Typeface.SERIF, Typeface.BOLD)
        } else {
            Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
    }

    private fun drawHighlightStyle(
        canvas: Canvas,
        width: Int,
        height: Int,
        song: Song,
        artwork: Bitmap?,
        lines: List<LyricLine>,
        config: LyricShareConfig,
        active: Int,
        positionMs: Long?,
    ) {
        val margin = width * 0.09f
        val maxWidth = width - margin * 2
        var y = height * 0.16f
        lyricWindow(lines, active, 8).forEach { index -> val line = lines[index]
            if (y > height * 0.78f) return@forEach
            val distance = abs(index - active)
            val alpha = when {
                index == active -> 255
                distance == 1 -> 150
                distance == 2 -> 105
                else -> 72
            }
            val paint = lyricPaint(width, config, serif = true, alpha = alpha)
            y = if (index == active && positionMs != null && config.fillWords) {
                drawKaraokeLine(canvas, line, margin, y, maxWidth, paint, positionMs, config)
            } else {
                drawAligned(canvas, line.text, margin, y, maxWidth, paint, config.alignCenter, 3)
            }
            y += height * 0.026f
        }
        drawSongPill(canvas, width, height, song, artwork, config)
    }

    private fun drawQuoteStyle(
        canvas: Canvas,
        width: Int,
        height: Int,
        song: Song,
        artwork: Bitmap?,
        lines: List<LyricLine>,
        config: LyricShareConfig,
        active: Int,
        positionMs: Long?,
    ) {
        val margin = width * 0.10f
        val maxWidth = width - margin * 2
        val quotePaint = lyricPaint(width, config, serif = true, alpha = 160).apply {
            textSize = width * 0.16f
        }
        canvas.drawText("“", margin, height * 0.24f, quotePaint)
        var y = height * 0.34f
        lyricWindow(lines, active, 6).forEach { index -> val line = lines[index]
            if (y > height * 0.76f) return@forEach
            val paint = lyricPaint(
                width, config, serif = true,
                alpha = if (index == active) 255 else 140,
            ).apply { typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD_ITALIC) }
            y = if (index == active && positionMs != null && config.fillWords) {
                drawKaraokeLine(canvas, line, margin, y, maxWidth, paint, positionMs, config)
            } else {
                drawAligned(canvas, line.text, margin, y, maxWidth, paint, config.alignCenter, 3)
            }
            y += height * 0.024f
        }
        drawSongPill(canvas, width, height, song, artwork, config)
    }

    private fun drawTapeStyle(
        canvas: Canvas,
        width: Int,
        height: Int,
        song: Song,
        artwork: Bitmap?,
        lines: List<LyricLine>,
        config: LyricShareConfig,
        active: Int,
        positionMs: Long?,
    ) {
        val margin = width * 0.09f
        val maxWidth = width - margin * 2
        var y = height * 0.18f
        lyricWindow(lines, active, 7).forEach { index -> val line = lines[index]
            if (y > height * 0.78f) return@forEach
            val paint = lyricPaint(width, config, serif = false, alpha = 255).apply {
                color = Color.rgb(17, 19, 22)
                textSize = width * 0.05f * config.textScale
            }
            val rows = wrapRows(line.text, paint, maxWidth - width * 0.06f, 2)
            val lineHeight = paint.textSize * 1.3f
            val blockHeight = lineHeight * rows.size + width * 0.035f
            val blockWidth = min(
                maxWidth,
                (rows.maxOfOrNull { paint.measureText(it) } ?: 0f) + width * 0.07f,
            )
            val left = if (config.alignCenter) (width - blockWidth) / 2f else margin
            val angle = if (index % 2 == 0) -1.4f else 1.1f
            canvas.withRotation(angle, left + blockWidth / 2f, y + blockHeight / 2f) {
                val tape = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = if (index == active) {
                        Color.argb(245, 255, 255, 255)
                    } else {
                        Color.argb(170, 235, 238, 240)
                    }
                }
                drawRoundRect(
                    RectF(left, y, left + blockWidth, y + blockHeight),
                    width * 0.018f, width * 0.018f, tape,
                )
                if (index == active && positionMs != null) {
                    val fraction = line.progressAt(positionMs)
                    val progressPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = Color.rgb(255, 45, 0)
                        strokeWidth = width * 0.008f
                        strokeCap = Paint.Cap.ROUND
                    }
                    drawLine(
                        left + width * 0.035f, y + blockHeight - width * 0.012f,
                        left + width * 0.035f +
                            (blockWidth - width * 0.07f) * fraction,
                        y + blockHeight - width * 0.012f, progressPaint,
                    )
                }
                var rowY = y + width * 0.02f + paint.textSize
                rows.forEach { row ->
                    val rowX = if (config.alignCenter) {
                        left + (blockWidth - paint.measureText(row)) / 2f
                    } else {
                        left + width * 0.035f
                    }
                    drawText(row, rowX, rowY, paint)
                    rowY += lineHeight
                }
            }
            y += blockHeight + height * 0.022f
        }
        drawSongPill(canvas, width, height, song, artwork, config)
    }

    private fun drawPlayerStyle(
        canvas: Canvas,
        width: Int,
        height: Int,
        song: Song,
        artwork: Bitmap?,
        lines: List<LyricLine>,
        config: LyricShareConfig,
        active: Int,
        positionMs: Long?,
    ) {
        val margin = width * 0.09f
        val artSize = min(width - margin * 2, height * 0.42f)
        val artLeft = (width - artSize) / 2f
        drawArtwork(
            canvas, artwork,
            RectF(artLeft, height * 0.07f, artLeft + artSize, height * 0.07f + artSize),
            width * 0.045f,
        )
        var y = height * 0.07f + artSize + height * 0.055f
        val titlePaint = textPaint(width * 0.05f, bold = true).apply { color = config.textColor }
        y = drawAligned(canvas, song.title, margin, y, width - margin * 2, titlePaint, true, 1)
        val artistPaint = textPaint(width * 0.038f, alpha = 205).apply { color = config.textColor }
        y = drawAligned(
            canvas, song.artist, margin, y + height * 0.008f,
            width - margin * 2, artistPaint, true, 1,
        )
        y += height * 0.035f
        val visible = lines.indices
            .filter { abs(it - active) <= 1 }
            .ifEmpty { lines.indices.take(3) }
        visible.forEach { index ->
            if (y > height * 0.84f) return@forEach
            val paint = lyricPaint(
                width, config, serif = false,
                alpha = if (index == active) 255 else 130,
            ).apply { textSize = width * 0.044f * config.textScale }
            y = if (index == active && positionMs != null && config.fillWords) {
                drawKaraokeLine(
                    canvas, lines[index], margin, y, width - margin * 2, paint, positionMs,
                    config.copy(alignCenter = true),
                )
            } else {
                drawAligned(canvas, lines[index].text, margin, y, width - margin * 2, paint, true, 2)
            }
            y += height * 0.018f
        }
        // Progress + transport, drawn as shapes (no icon font in Canvas).
        val barY = height * 0.90f
        val barLeft = margin
        val barRight = width - margin
        val fraction = when {
            positionMs != null && config.durationMs > 0 ->
                ((positionMs - config.clipStartMs).toFloat() / config.durationMs).coerceIn(0f, 1f)
            lines.isNotEmpty() -> (active + 1).toFloat() / lines.size
            else -> 0f
        }
        val track = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(90, 255, 255, 255)
            strokeWidth = width * 0.008f
            strokeCap = Paint.Cap.ROUND
        }
        canvas.drawLine(barLeft, barY, barRight, barY, track)
        val fill = Paint(track).apply { color = config.textColor }
        canvas.drawLine(barLeft, barY, barLeft + (barRight - barLeft) * fraction, barY, fill)
        val cy = height * 0.955f
        val glyph = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = config.textColor }
        drawTransportGlyph(canvas, width * 0.36f, cy, width * 0.028f, -1, glyph)
        drawTransportGlyph(canvas, width * 0.50f, cy, width * 0.04f, 0, glyph)
        drawTransportGlyph(canvas, width * 0.64f, cy, width * 0.028f, 1, glyph)
        if (config.volume) {
            val volY = height * 0.985f
            canvas.drawLine(barLeft, volY, barRight, volY, track)
            canvas.drawLine(barLeft, volY, barLeft + (barRight - barLeft) * 0.7f, volY, fill)
        }
    }

    /** direction -1 previous, 0 play, 1 next. */
    private fun drawTransportGlyph(canvas: Canvas, cx: Float, cy: Float, size: Float, direction: Int, paint: Paint) {
        fun triangle(centerX: Float, pointingRight: Boolean) {
            val path = Path()
            if (pointingRight) {
                path.moveTo(centerX - size * 0.7f, cy - size)
                path.lineTo(centerX + size, cy)
                path.lineTo(centerX - size * 0.7f, cy + size)
            } else {
                path.moveTo(centerX + size * 0.7f, cy - size)
                path.lineTo(centerX - size, cy)
                path.lineTo(centerX + size * 0.7f, cy + size)
            }
            path.close()
            canvas.drawPath(path, paint)
        }
        when (direction) {
            0 -> triangle(cx, pointingRight = true)
            1 -> {
                triangle(cx - size * 0.5f, pointingRight = true)
                canvas.drawRect(cx + size * 0.9f, cy - size, cx + size * 1.25f, cy + size, paint)
            }
            else -> {
                triangle(cx + size * 0.5f, pointingRight = false)
                canvas.drawRect(cx - size * 1.25f, cy - size, cx - size * 0.9f, cy + size, paint)
            }
        }
    }

    /** Black song pill: round artwork, title/artist, equalizer bars. */
    private fun drawSongPill(
        canvas: Canvas,
        width: Int,
        height: Int,
        song: Song,
        artwork: Bitmap?,
        config: LyricShareConfig,
    ) {
        val pillHeight = height * 0.075f
        val margin = width * 0.09f
        val pill = RectF(margin, height * 0.86f, width - margin, height * 0.86f + pillHeight)
        val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(215, 10, 11, 13) }
        canvas.drawRoundRect(pill, pillHeight / 2f, pillHeight / 2f, bg)
        val artSize = pillHeight * 0.78f
        val artRect = RectF(
            pill.left + pillHeight * 0.11f, pill.centerY() - artSize / 2f,
            pill.left + pillHeight * 0.11f + artSize, pill.centerY() + artSize / 2f,
        )
        drawArtwork(canvas, artwork, artRect, artSize / 2f)
        val textX = artRect.right + width * 0.035f
        val textWidth = pill.right - textX - width * 0.12f
        val titlePaint = textPaint(width * 0.036f, bold = true)
        drawWrapped(canvas, song.title, textX, pill.centerY() - height * 0.004f, textWidth, titlePaint, 1)
        val artistPaint = textPaint(width * 0.03f, alpha = 200)
        drawWrapped(
            canvas, song.artist, textX, pill.centerY() + height * 0.026f,
            textWidth, artistPaint, 1,
        )
        val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = config.textColor
            strokeWidth = width * 0.009f
            strokeCap = Paint.Cap.ROUND
        }
        val eqX = pill.right - width * 0.085f
        listOf(0.35f, 0.8f, 0.55f).forEachIndexed { index, level ->
            val x = eqX + index * width * 0.022f
            val half = pillHeight * 0.22f * level
            canvas.drawLine(x, pill.centerY() - half, x, pill.centerY() + half, barPaint)
        }
    }

    /**
     * Active line with the karaoke sweep: dim words underneath, bright words
     * clipped to each word's sung fraction. Words wrap as units.
     */
    private fun drawKaraokeLine(
        canvas: Canvas,
        line: LyricLine,
        x: Float,
        y: Float,
        maxWidth: Float,
        paint: Paint,
        positionMs: Long,
        config: LyricShareConfig,
    ): Float {
        val words = line.providerWords().filter { !it.isBackground }
        if (words.isEmpty()) {
            return drawAligned(canvas, line.text, x, y, maxWidth, paint, config.alignCenter, 3)
        }
        val space = paint.measureText(" ")
        val rows = mutableListOf<MutableList<LyricWord>>()
        var row = mutableListOf<LyricWord>()
        var rowWidth = 0f
        for (word in words) {
            val wordWidth = paint.measureText(word.text)
            if (row.isNotEmpty() && rowWidth + space + wordWidth > maxWidth) {
                rows += row
                row = mutableListOf()
                rowWidth = 0f
            }
            if (row.isNotEmpty()) rowWidth += space
            row += word
            rowWidth += wordWidth
        }
        if (row.isNotEmpty()) rows += row
        val dimPaint = Paint(paint).apply { alpha = 110 }
        val brightPaint = Paint(paint).apply { alpha = 255 }
        var cursorY = y
        val lineHeight = paint.textSize * 1.28f
        rows.take(3).forEach { rowWords ->
            val totalWidth = rowWords.sumOf { paint.measureText(it.text).toDouble() }.toFloat() +
                space * (rowWords.size - 1).coerceAtLeast(0)
            var cursorX = if (config.alignCenter) x + (maxWidth - totalWidth) / 2f else x
            rowWords.forEach { word ->
                val wordWidth = paint.measureText(word.text)
                canvas.drawText(word.text, cursorX, cursorY, dimPaint)
                val fraction = word.fillFractionAt(positionMs)
                if (fraction > 0f) {
                    canvas.withClip(
                        RectF(
                            cursorX, cursorY - paint.textSize,
                            cursorX + wordWidth * fraction, cursorY + paint.textSize * 0.4f,
                        ),
                    ) {
                        drawText(word.text, cursorX, cursorY, brightPaint)
                    }
                }
                cursorX += wordWidth + space
            }
            cursorY += lineHeight
        }
        return cursorY
    }

    private fun wrapRows(text: String, paint: Paint, maxWidth: Float, maxRows: Int): List<String> {
        val rows = mutableListOf<String>()
        var line = ""
        for (word in text.split(Regex("\\s+")).filter { it.isNotBlank() }) {
            val candidate = if (line.isEmpty()) word else "$line $word"
            if (paint.measureText(candidate) > maxWidth && line.isNotEmpty()) {
                rows += line
                if (rows.size >= maxRows) return rows
                line = word
            } else {
                line = candidate
            }
        }
        if (line.isNotEmpty() && rows.size < maxRows) rows += line
        return rows.ifEmpty { listOf(text) }
    }

    private fun drawAligned(
        canvas: Canvas,
        text: String,
        x: Float,
        y: Float,
        maxWidth: Float,
        paint: Paint,
        center: Boolean,
        maxLines: Int,
    ): Float {
        if (!center) return drawWrapped(canvas, text, x, y, maxWidth, paint, maxLines)
        var cursorY = y
        val lineHeight = paint.textSize * 1.28f
        wrapRows(text, paint, maxWidth, maxLines).forEach { row ->
            canvas.drawText(row, x + (maxWidth - paint.measureText(row)) / 2f, cursorY, paint)
            cursorY += lineHeight
        }
        return cursorY
    }

    suspend fun saveBitmap(
        context: Context,
        bitmap: Bitmap,
        name: String,
        format: ExportPolicy.PosterImageFormat = ExportPolicy.PosterImageFormat.PNG,
    ): File =
        withContext(Dispatchers.IO) {
            val dir = shareDir(context)
            val file = File(dir, name)
            try {
                if (dir.freeSpace in 1 until bitmap.byteCount.toLong()) {
                    throw IOException("not enough free storage for image export")
                }
                file.outputStream().buffered().use { out ->
                    val compressFormat = when (format) {
                        ExportPolicy.PosterImageFormat.PNG -> Bitmap.CompressFormat.PNG
                        ExportPolicy.PosterImageFormat.JPEG -> Bitmap.CompressFormat.JPEG
                    }
                    if (!bitmap.compress(compressFormat, 92, out)) {
                        throw IOException("image compress returned false")
                    }
                }
                if (file.length() == 0L) throw IOException("image export is empty")
                file.setLastModified(System.currentTimeMillis())
                logExport("image saved ${bitmap.width}x${bitmap.height} ${file.length()}B")
                file
            } catch (cancelled: CancellationException) {
                file.delete()
                throw cancelled
            } catch (failure: Exception) {
                file.delete()
                logExport("image", failure = failure)
                throw ShareExportException(ShareExportError.IMAGE_FAILED, failure)
            }
        }

    /**
     * Lyric video export. With [LyricShareConfig.volume] on, the song clip
     * starting at [LyricShareConfig.clipStartMs] is muxed in (AAC copied,
     * other codecs transcoded to AAC). Callers pass [audioUri] from
     * [ShareAudioFetcher], which fetches a streaming song automatically
     * into a temporary cache — no manual download. Without it, only a
     * local/downloaded file is used and a streaming song fails with
     * [ShareExportError.AUDIO_UNAVAILABLE] instead of silently producing
     * a mute video. Success is only returned after the file validates: exact resolution, expected duration, and an
     * audio track when volume was on.
     */
    suspend fun renderLyricVideo(
        context: Context,
        song: Song,
        artwork: Bitmap?,
        lines: List<LyricLine>,
        config: LyricShareConfig,
        audioUri: Uri? = null,
        onProgress: (Float) -> Unit = {},
    ): Result<File> = withContext(Dispatchers.Default) {
        val normalized = config.normalized(lines.size)
        val spec = videoSpec(normalized)
        try {
            if (lines.isEmpty() || lines.all { it.text.isBlank() }) {
                throw ShareExportException(ShareExportError.NO_LINES)
            }
            val audioSource = if (normalized.volume) {
                resolveAudioSource(context, song, audioUri)
                    ?: throw ShareExportException(ShareExportError.AUDIO_UNAVAILABLE)
            } else {
                null
            }
            // Encoder/muxer/invalid failures retry down the ladder
            // (lower bitrate + baseline, then smaller canvas + NV12
            // byte buffers) instead of failing the whole export.
            val outFile = ExportPolicy.runWithFallback(
                spec,
                onFailure = { attempt, candidate, failure ->
                    logExport("lyric-video attempt $attempt", candidate, failure)
                },
            ) { attempt, candidate ->
                val stamp = System.currentTimeMillis()
                val tempVideo = File(shareDir(context), "euristic_lyrics_${stamp}_video.mp4")
                val candidateOut = File(shareDir(context), "euristic_lyrics_$stamp.mp4")
                try {
                    encodeVideoOnly(
                        tempVideo, candidate, attempt,
                        drawFrame = { canvas, width, height, positionMs ->
                            drawLyricCard(
                                canvas, width, height, song, artwork, lines, normalized,
                                positionMs = normalized.clipStartMs + positionMs,
                                opaque = true,
                            )
                        },
                    ) { fraction ->
                        onProgress(if (audioSource == null) fraction else fraction * 0.8f)
                    }
                    if (audioSource != null) {
                        remuxWithAudio(
                            context, tempVideo, candidateOut, audioSource,
                            normalized.clipStartMs, normalized.durationMs,
                        )
                        tempVideo.delete()
                        onProgress(1f)
                    } else if (!tempVideo.renameTo(candidateOut)) {
                        tempVideo.copyTo(candidateOut, overwrite = true)
                        tempVideo.delete()
                    }
                    validateExport(candidateOut, candidate, expectAudio = normalized.volume)
                    logExport(
                        "lyric-video saved attempt $attempt ${candidateOut.length()}B",
                        candidate,
                    )
                    candidateOut
                } catch (failure: Exception) {
                    tempVideo.delete()
                    candidateOut.delete()
                    throw failure
                }
            }
            Result.success(outFile)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: ShareExportException) {
            logExport("lyric-video", spec, failure)
            Result.failure(failure)
        } catch (failure: Exception) {
            logExport("lyric-video", spec, failure)
            Result.failure(ShareExportException(ShareExportError.ENCODER_FAILED, failure))
        }
    }

    /**
     * Animated poster video: [drawFrame] renders one frame at a clip
     * position (the poster editor passes its floating-card canvas), encoded
     * through the same fallback ladder + validation as lyric video.
     */
    suspend fun renderAnimatedVideo(
        context: Context,
        spec: LyricVideoSpec,
        filePrefix: String,
        drawFrame: (canvas: Canvas, width: Int, height: Int, positionMs: Long) -> Unit,
        audioUri: Uri? = null,
        clipStartMs: Long = 0L,
        onProgress: (Float) -> Unit = {},
    ): Result<File> = withContext(Dispatchers.Default) {
        try {
            val outFile = ExportPolicy.runWithFallback(
                spec,
                onFailure = { attempt, candidate, failure ->
                    logExport("animated-video attempt $attempt", candidate, failure)
                },
            ) { attempt, candidate ->
                val stamp = System.currentTimeMillis()
                val tempVideo = File(shareDir(context), "${filePrefix}_${stamp}_video.mp4")
                val candidateOut = File(shareDir(context), "${filePrefix}_$stamp.mp4")
                try {
                    encodeVideoOnly(tempVideo, candidate, attempt, drawFrame) { fraction ->
                        onProgress(if (audioUri == null) fraction else fraction * 0.8f)
                    }
                    if (audioUri != null) {
                        remuxWithAudio(
                            context, tempVideo, candidateOut, audioUri,
                            clipStartMs.coerceAtLeast(0L), candidate.durationMs,
                        )
                        tempVideo.delete()
                        onProgress(1f)
                    } else if (!tempVideo.renameTo(candidateOut)) {
                        tempVideo.copyTo(candidateOut, overwrite = true)
                        tempVideo.delete()
                    }
                    validateExport(
                        candidateOut, candidate, expectAudio = audioUri != null,
                    )
                    logExport(
                        "animated-video saved attempt $attempt ${candidateOut.length()}B",
                        candidate,
                    )
                    candidateOut
                } catch (failure: Exception) {
                    tempVideo.delete()
                    candidateOut.delete()
                    throw failure
                }
            }
            Result.success(outFile)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: ShareExportException) {
            logExport("animated-video", spec, failure)
            Result.failure(failure)
        } catch (failure: Exception) {
            logExport("animated-video", spec, failure)
            Result.failure(ShareExportException(ShareExportError.ENCODER_FAILED, failure))
        }
    }

    /** Compatibility entry: plain text lines, no audio, Status ratio. */
    suspend fun renderLyricVideo(
        context: Context,
        song: Song,
        artwork: Bitmap?,
        lines: List<String>,
        durationMs: Long = 12_000L,
        onProgress: (Float) -> Unit = {},
    ): Result<File> {
        val timed = synthesizeTimings(lines, 0L, durationMs)
        return renderLyricVideo(
            context, song, artwork, timed,
            LyricShareConfig(volume = false, durationMs = durationMs),
            audioUri = null, onProgress = onProgress,
        )
    }

    /** Spread untimed lines evenly over a clip so highlight/sweep still move. */
    fun synthesizeTimings(lines: List<String>, clipStartMs: Long, durationMs: Long): List<LyricLine> {
        val clean = lines.filter { it.isNotBlank() }
        if (clean.isEmpty()) return emptyList()
        val step = (durationMs / clean.size).coerceAtLeast(1L)
        return clean.mapIndexed { index, text ->
            val start = clipStartMs + step * index
            LyricLine(start, start + step, text)
        }
    }

    /**
     * Where the song audio can be read from locally: an explicit URI, the
     * local/downloaded file, or the offline download cache. Streaming songs
     * without a download return null here; [ShareAudioFetcher] is the path
     * that fetches them automatically for an export.
     */
    fun resolveAudioSource(context: Context, song: Song, explicit: Uri? = null): Uri? {
        if (explicit != null) return explicit
        if (song.localUri.isNotBlank()) return song.localUri.toUri()
        val downloaded = File(File(context.filesDir, "downloads"), downloadFileName(song.id))
        return if (downloaded.isFile && downloaded.length() > 0) Uri.fromFile(downloaded) else null
    }

    /** Publish an exported image/video to the gallery (Movies/Pictures/Euristic). */
    suspend fun saveToGallery(context: Context, file: File, video: Boolean): Result<Uri> =
        withContext(Dispatchers.IO) {
            try {
                if (!file.isFile || file.length() == 0L) {
                    throw ShareExportException(ShareExportError.GALLERY_FAILED)
                }
                val mime = when {
                    video -> "video/mp4"
                    file.name.endsWith(".jpg", ignoreCase = true) ||
                        file.name.endsWith(".jpeg", ignoreCase = true) -> "image/jpeg"
                    else -> "image/png"
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val collection = if (video) {
                        MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                    } else {
                        MediaStore.Images.Media.EXTERNAL_CONTENT_URI
                    }
                    val values = ContentValues().apply {
                        put(MediaStore.MediaColumns.DISPLAY_NAME, file.name)
                        put(MediaStore.MediaColumns.MIME_TYPE, mime)
                        put(
                            MediaStore.MediaColumns.RELATIVE_PATH,
                            (if (video) Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_PICTURES) +
                                "/Euristic",
                        )
                        put(MediaStore.MediaColumns.IS_PENDING, 1)
                        // Real dates: without these some galleries show
                        // 1 Jan 1970 for the exported poster/video.
                        val nowMs = System.currentTimeMillis()
                        put(MediaStore.MediaColumns.DATE_ADDED, nowMs / 1000)
                        put(MediaStore.MediaColumns.DATE_MODIFIED, nowMs / 1000)
                        if (video) {
                            put(MediaStore.Video.Media.DATE_TAKEN, nowMs)
                        } else {
                            put(MediaStore.Images.Media.DATE_TAKEN, nowMs)
                        }
                    }
                    val uri = context.contentResolver.insert(collection, values)
                        ?: throw ShareExportException(ShareExportError.GALLERY_FAILED)
                    try {
                        val out = context.contentResolver.openOutputStream(uri)
                            ?: throw ShareExportException(ShareExportError.GALLERY_FAILED)
                        val copied = out.use { sink ->
                            file.inputStream().use { it.copyTo(sink) }
                        }
                        if (copied != file.length()) {
                            throw IOException(
                                "gallery copy truncated: $copied of ${file.length()} bytes",
                            )
                        }
                        values.clear()
                        values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                        // An unchecked update can leave the row pending
                        // forever: the file exists but never shows in the
                        // gallery, which reads as "export does not work".
                        if (context.contentResolver.update(uri, values, null, null) <= 0) {
                            throw IOException("gallery pending flag was not cleared")
                        }
                    } catch (failure: Exception) {
                        context.contentResolver.delete(uri, null, null)
                        throw failure
                    }
                    Result.success(uri)
                } else {
                    @Suppress("DEPRECATION")
                    val dir = File(
                        Environment.getExternalStoragePublicDirectory(
                            if (video) Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_PICTURES,
                        ),
                        "Euristic",
                    )
                    if (!dir.exists() && !dir.mkdirs()) {
                        throw ShareExportException(ShareExportError.GALLERY_FAILED)
                    }
                    val target = File(dir, file.name)
                    file.copyTo(target, overwrite = true)
                    MediaScannerConnection.scanFile(
                        context, arrayOf(target.absolutePath), arrayOf(mime), null,
                    )
                    Result.success(Uri.fromFile(target))
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: ShareExportException) {
                logExport("gallery", failure = failure)
                Result.failure(failure)
            } catch (failure: Exception) {
                logExport("gallery", failure = failure)
                Result.failure(ShareExportException(ShareExportError.GALLERY_FAILED, failure))
            }
        }

    // ------------------------------------------------------------ video encode

    /** Muxer state that must survive across drain calls. */
    private class MuxerState {
        var trackIndex: Int = -1
        var started: Boolean = false
        var samplesWritten: Int = 0
    }

    /**
     * Encode [spec] frames from [drawFrame]. Attempt 0 uses the flexible
     * YUV Image input; attempt 1 adds an explicit AVC baseline profile
     * (some MediaTek encoders reject the default profile/level combo);
     * attempt 2 feeds NV12 semi-planar byte buffers, the input format
     * those encoders reliably accept when getInputImage misbehaves.
     */
    private suspend fun encodeVideoOnly(
        outFile: File,
        spec: LyricVideoSpec,
        attempt: Int,
        drawFrame: (canvas: Canvas, width: Int, height: Int, positionMs: Long) -> Unit,
        onProgress: (Float) -> Unit,
    ) {
        val semiPlanar = attempt >= 2
        val format = MediaFormat.createVideoFormat(
            MediaFormat.MIMETYPE_VIDEO_AVC, spec.width, spec.height,
        ).apply {
            setInteger(
                MediaFormat.KEY_COLOR_FORMAT,
                if (semiPlanar) {
                    21 // COLOR_FormatYUV420SemiPlanar (NV12), deprecated constant
                } else {
                    MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible
                },
            )
            setInteger(MediaFormat.KEY_BIT_RATE, spec.bitRate)
            setInteger(
                MediaFormat.KEY_BITRATE_MODE,
                MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_VBR,
            )
            setInteger(MediaFormat.KEY_FRAME_RATE, spec.fps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2)
            if (attempt >= 1) {
                setInteger(
                    MediaFormat.KEY_PROFILE,
                    MediaCodecInfo.CodecProfileLevel.AVCProfileBaseline,
                )
                setInteger(
                    MediaFormat.KEY_LEVEL,
                    MediaCodecInfo.CodecProfileLevel.AVCLevel4,
                )
            }
        }
        val codec = try {
            MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC).apply {
                configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                start()
            }
        } catch (failure: Exception) {
            throw ShareExportException(ShareExportError.ENCODER_FAILED, failure)
        }
        val muxer = try {
            MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        } catch (failure: Exception) {
            codec.release()
            throw ShareExportException(ShareExportError.MUXER_FAILED, failure)
        }
        val state = MuxerState()
        val bitmap = createBitmap(spec.width, spec.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val pixels = IntArray(spec.width * spec.height)
        val info = MediaCodec.BufferInfo()
        try {
            var frame = 0
            var eosSent = false
            var eosReceived = false
            val deadline = System.currentTimeMillis() + maxOf(180_000L, spec.durationMs * 4)
            while (!eosReceived) {
                currentCoroutineContext().ensureActive()
                if (System.currentTimeMillis() > deadline) {
                    throw ShareExportException(ShareExportError.ENCODER_FAILED)
                }
                if (frame < spec.frames) {
                    val inputIndex = codec.dequeueInputBuffer(10_000L)
                    if (inputIndex >= 0) {
                        drawFrame(
                            canvas, spec.width, spec.height,
                            spec.framePositionMs(frame),
                        )
                        bitmap.getPixels(pixels, 0, spec.width, 0, 0, spec.width, spec.height)
                        if (semiPlanar) {
                            val buffer = codec.getInputBuffer(inputIndex)
                                ?: throw ShareExportException(
                                    ShareExportError.ENCODER_FAILED,
                                )
                            buffer.clear()
                            val size = fillNv12(buffer, pixels, spec.width, spec.height)
                            codec.queueInputBuffer(
                                inputIndex, 0, size, spec.framePtsUs(frame), 0,
                            )
                        } else {
                            val image = codec.getInputImage(inputIndex)
                                ?: throw ShareExportException(
                                    ShareExportError.ENCODER_FAILED,
                                )
                            fillYuv420(image, pixels, spec.width, spec.height)
                            codec.queueInputBuffer(
                                inputIndex, 0, spec.width * spec.height * 3 / 2,
                                spec.framePtsUs(frame), 0,
                            )
                        }
                        frame++
                        onProgress(frame.toFloat() / spec.frames)
                    }
                } else if (!eosSent) {
                    val inputIndex = codec.dequeueInputBuffer(10_000L)
                    if (inputIndex >= 0) {
                        codec.queueInputBuffer(
                            inputIndex, 0, 0, spec.framePtsUs(spec.frames),
                            MediaCodec.BUFFER_FLAG_END_OF_STREAM,
                        )
                        eosSent = true
                    }
                }
                eosReceived = drainEncoder(codec, muxer, state, info)
            }
            if (!state.started || state.samplesWritten == 0) {
                throw ShareExportException(ShareExportError.MUXER_FAILED)
            }
        } finally {
            val _ = runCatching { codec.stop() }
            codec.release()
            if (state.started) {
                runCatching { muxer.stop() }.onFailure { failure ->
                    logExport("muxer stop", spec, failure)
                }
            }
            muxer.release()
            bitmap.recycle()
        }
    }

    /**
     * Drain available encoder output into the muxer. Returns true once the
     * end-of-stream sample has been consumed. Track index/start live in
     * [state] across calls — resetting them per call was the original bug
     * that dropped nearly every sample.
     */
    private fun drainEncoder(
        codec: MediaCodec,
        muxer: MediaMuxer,
        state: MuxerState,
        info: MediaCodec.BufferInfo,
    ): Boolean {
        while (true) {
            when (val index = codec.dequeueOutputBuffer(info, 10_000L)) {
                MediaCodec.INFO_TRY_AGAIN_LATER -> return false
                MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    if (state.started) {
                        // Some encoders re-announce the format; the track
                        // already exists, so keep muxing instead of
                        // failing the whole export.
                        logExport("encoder re-announced output format, keeping track")
                        continue
                    }
                    state.trackIndex = muxer.addTrack(codec.outputFormat)
                    muxer.start()
                    state.started = true
                }
                else -> {
                    if (index < 0) return false
                    val buffer = codec.getOutputBuffer(index)
                    val isConfig = info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0
                    if (buffer != null && info.size > 0 && !isConfig && state.started) {
                        buffer.position(info.offset)
                        buffer.limit(info.offset + info.size)
                        muxer.writeSampleData(state.trackIndex, buffer, info)
                        state.samplesWritten++
                    }
                    val eos = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                    codec.releaseOutputBuffer(index, false)
                    if (eos) return true
                }
            }
        }
    }

    /** BT.601 limited-range conversion, pure for unit tests. Returns [y, u, v]. */
    internal fun rgbToYuv(red: Int, green: Int, blue: Int): IntArray {
        val y = ((66 * red + 129 * green + 25 * blue + 128) shr 8) + 16
        val u = ((-38 * red - 74 * green + 112 * blue + 128) shr 8) + 128
        val v = ((112 * red - 94 * green - 18 * blue + 128) shr 8) + 128
        return intArrayOf(y.coerceIn(16, 235), u.coerceIn(16, 240), v.coerceIn(16, 240))
    }

    private fun fillYuv420(image: android.media.Image, pixels: IntArray, width: Int, height: Int) {
        val planes = image.planes
        val yPlane = planes[0]
        val uPlane = planes[1]
        val vPlane = planes[2]
        val yBuffer = yPlane.buffer
        val uBuffer = uPlane.buffer
        val vBuffer = vPlane.buffer
        // Encoders may hand back an Image whose valid area starts at a
        // crop offset inside padded planes; ignoring it shifts/garbles
        // every frame on those devices.
        val crop = image.cropRect
        for (row in 0 until height) {
            val yRowOffset = (crop.top + row) * yPlane.rowStride +
                crop.left * yPlane.pixelStride
            val uRowOffset = (crop.top / 2 + row / 2) * uPlane.rowStride +
                (crop.left / 2) * uPlane.pixelStride
            val vRowOffset = (crop.top / 2 + row / 2) * vPlane.rowStride +
                (crop.left / 2) * vPlane.pixelStride
            val pixelRow = row * width
            for (col in 0 until width) {
                val pixel = pixels[pixelRow + col]
                val red = (pixel shr 16) and 0xFF
                val green = (pixel shr 8) and 0xFF
                val blue = pixel and 0xFF
                val y = (((66 * red + 129 * green + 25 * blue + 128) shr 8) + 16)
                    .coerceIn(16, 235)
                val yIndex = yRowOffset + col * yPlane.pixelStride
                if (yIndex < yBuffer.capacity()) yBuffer.put(yIndex, y.toByte())
                if (row % 2 == 0 && col % 2 == 0) {
                    val u = (((-38 * red - 74 * green + 112 * blue + 128) shr 8) + 128)
                        .coerceIn(16, 240)
                    val v = (((112 * red - 94 * green - 18 * blue + 128) shr 8) + 128)
                        .coerceIn(16, 240)
                    val uIndex = uRowOffset + (col / 2) * uPlane.pixelStride
                    val vIndex = vRowOffset + (col / 2) * vPlane.pixelStride
                    if (uIndex < uBuffer.capacity()) uBuffer.put(uIndex, u.toByte())
                    if (vIndex < vBuffer.capacity()) vBuffer.put(vIndex, v.toByte())
                }
            }
        }
    }

    /** NV12 (Y plane + interleaved UV) into a codec input buffer. */
    private fun fillNv12(
        buffer: java.nio.ByteBuffer,
        pixels: IntArray,
        width: Int,
        height: Int,
    ): Int {
        val size = width * height * 3 / 2
        if (buffer.capacity() < size) {
            throw ShareExportException(ShareExportError.ENCODER_FAILED)
        }
        var yIndex = 0
        var uvIndex = width * height
        for (row in 0 until height) {
            val pixelRow = row * width
            for (col in 0 until width) {
                val pixel = pixels[pixelRow + col]
                val red = (pixel shr 16) and 0xFF
                val green = (pixel shr 8) and 0xFF
                val blue = pixel and 0xFF
                val y = (((66 * red + 129 * green + 25 * blue + 128) shr 8) + 16)
                    .coerceIn(16, 235)
                buffer.put(yIndex++, y.toByte())
                if (row % 2 == 0 && col % 2 == 0) {
                    val u = (((-38 * red - 74 * green + 112 * blue + 128) shr 8) + 128)
                        .coerceIn(16, 240)
                    val v = (((112 * red - 94 * green - 18 * blue + 128) shr 8) + 128)
                        .coerceIn(16, 240)
                    buffer.put(uvIndex++, u.toByte())
                    buffer.put(uvIndex++, v.toByte())
                }
            }
        }
        return size
    }

    /** Fail loudly unless the file really is the video we promised. */
    internal fun validateExport(file: File, spec: LyricVideoSpec, expectAudio: Boolean) {
        if (!file.isFile || file.length() == 0L) {
            throw ShareExportException(ShareExportError.INVALID_OUTPUT)
        }
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(file.absolutePath)
            var hasVideo = false
            var hasAudio = false
            var durationUs = 0L
            for (track in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(track)
                val mime = format.getString(MediaFormat.KEY_MIME).orEmpty()
                if (format.containsKey(MediaFormat.KEY_DURATION)) {
                    durationUs = maxOf(durationUs, format.getLong(MediaFormat.KEY_DURATION))
                }
                when {
                    mime.startsWith("video/") -> {
                        hasVideo = true
                        val width = format.getInteger(MediaFormat.KEY_WIDTH)
                        val height = format.getInteger(MediaFormat.KEY_HEIGHT)
                        val cropWidth = if (
                            format.containsKey("crop-right") &&
                            format.containsKey("crop-left")
                        ) {
                            format.getInteger("crop-right") -
                                format.getInteger("crop-left") + 1
                        } else {
                            null
                        }
                        val cropHeight = if (
                            format.containsKey("crop-bottom") &&
                            format.containsKey("crop-top")
                        ) {
                            format.getInteger("crop-bottom") -
                                format.getInteger("crop-top") + 1
                        } else {
                            null
                        }
                        if (!ExportPolicy.dimensionsAcceptable(
                                width, height, spec, cropWidth, cropHeight,
                            )
                        ) {
                            logExport(
                                "validate: track ${width}x$height crop " +
                                    "${cropWidth}x$cropHeight != spec",
                                spec,
                            )
                            throw ShareExportException(ShareExportError.INVALID_OUTPUT)
                        }
                    }
                    mime.startsWith("audio/") -> hasAudio = true
                }
            }
            if (durationUs == 0L) {
                val retriever = android.media.MediaMetadataRetriever()
                try {
                    retriever.setDataSource(file.absolutePath)
                    durationUs = (retriever.extractMetadata(
                        android.media.MediaMetadataRetriever.METADATA_KEY_DURATION,
                    )?.toLongOrNull() ?: 0L) * 1000L
                } finally {
                    retriever.release()
                }
            }
            val expectedUs = spec.durationMs * 1000L
            if (!hasVideo || (expectAudio && !hasAudio) ||
                durationUs < expectedUs - 750_000L || durationUs > expectedUs + 1_500_000L
            ) {
                throw ShareExportException(ShareExportError.INVALID_OUTPUT)
            }
        } catch (failure: ShareExportException) {
            throw failure
        } catch (failure: Exception) {
            throw ShareExportException(ShareExportError.INVALID_OUTPUT, failure)
        } finally {
            extractor.release()
        }
    }

    // ------------------------------------------------------------- audio clip

    private fun openExtractor(context: Context, uri: Uri): MediaExtractor =
        MediaExtractor().apply {
            try {
                setDataSource(context, uri, null)
            } catch (failure: Exception) {
                release()
                throw ShareExportException(ShareExportError.AUDIO_UNAVAILABLE, failure)
            }
        }

    private fun findTrack(extractor: MediaExtractor, prefix: String): Int {
        for (track in 0 until extractor.trackCount) {
            val mime = extractor.getTrackFormat(track).getString(MediaFormat.KEY_MIME).orEmpty()
            if (mime.startsWith(prefix)) return track
        }
        return -1
    }

    /**
     * Mux the encoded video together with the song clip. AAC sources are
     * copied sample-for-sample; anything else (MP3/Opus/FLAC downloads,
     * local files) is transcoded to AAC first. Samples from both tracks are
     * written interleaved by presentation time, rebased to the clip start.
     */
    private suspend fun remuxWithAudio(
        context: Context,
        videoFile: File,
        outFile: File,
        audioUri: Uri,
        clipStartMs: Long,
        durationMs: Long,
    ) {
        val probe = openExtractor(context, audioUri)
        val audioMime = try {
            val track = findTrack(probe, "audio/")
            if (track < 0) throw ShareExportException(ShareExportError.AUDIO_UNSUPPORTED)
            probe.getTrackFormat(track).getString(MediaFormat.KEY_MIME).orEmpty()
        } finally {
            probe.release()
        }
        var transcoded: File? = null
        try {
            val audioFileUri = if (audioMime == MediaFormat.MIMETYPE_AUDIO_AAC) {
                audioUri
            } else {
                val temp = File(
                    shareDir(context),
                    "euristic_lyrics_${System.currentTimeMillis()}_audio.m4a",
                )
                transcodeAudioClip(context, audioUri, temp, clipStartMs, durationMs)
                transcoded = temp
                Uri.fromFile(temp)
            }
            // Transcoded audio is already rebased to 0; copied AAC is not.
            val audioOffsetMs = if (transcoded != null) 0L else clipStartMs
            try {
                copyMux(
                    context, videoFile, outFile, audioFileUri, audioOffsetMs, durationMs,
                )
            } catch (failure: ShareExportException) {
                // Some AAC downloads cannot be copied into a muxer as-is
                // (missing csd, ADTS framing): transcode once instead of
                // failing the export.
                if (transcoded != null ||
                    failure.error != ShareExportError.MUXER_FAILED
                ) {
                    throw failure
                }
                logExport("aac copy failed, transcoding instead", failure = failure)
                outFile.delete()
                val temp = File(
                    shareDir(context),
                    "euristic_lyrics_${System.currentTimeMillis()}_audio.m4a",
                )
                transcodeAudioClip(context, audioUri, temp, clipStartMs, durationMs)
                transcoded = temp
                copyMux(context, videoFile, outFile, Uri.fromFile(temp), 0L, durationMs)
            }
        } finally {
            transcoded?.delete()
        }
    }

    /** One extractor track being copied, with one sample peeked ahead. */
    private class TrackReader(
        private val extractor: MediaExtractor,
        val format: MediaFormat,
        private val offsetUs: Long,
        private val endUs: Long,
    ) {
        private val buffer = java.nio.ByteBuffer.allocate(
            if (format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE).coerceIn(64 * 1024, 4 * 1024 * 1024)
            } else {
                1024 * 1024
            },
        )
        val info = MediaCodec.BufferInfo()
        var hasSample: Boolean = false
            private set
        var samplesWritten: Int = 0

        init {
            advance()
        }

        fun advance() {
            hasSample = false
            while (true) {
                val sampleTime = extractor.sampleTime
                if (sampleTime < 0 || sampleTime >= endUs) return
                buffer.clear()
                val size = extractor.readSampleData(buffer, 0)
                if (size < 0) return
                val ptsUs = sampleTime - offsetUs
                val sync = extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0
                extractor.advance()
                if (ptsUs < 0) continue // sync sample landed before the clip
                info.set(
                    0, size, ptsUs,
                    if (sync) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0,
                )
                hasSample = true
                return
            }
        }

        fun writeTo(muxer: MediaMuxer, trackIndex: Int) {
            buffer.position(0)
            buffer.limit(info.size)
            muxer.writeSampleData(trackIndex, buffer, info)
            samplesWritten++
        }
    }

    private fun copyMux(
        context: Context,
        videoFile: File,
        outFile: File,
        audioUri: Uri,
        audioOffsetMs: Long,
        durationMs: Long,
    ) {
        val videoExtractor = MediaExtractor()
        val audioExtractor = openExtractor(context, audioUri)
        var muxer: MediaMuxer? = null
        var muxerStarted = false
        try {
            videoExtractor.setDataSource(videoFile.absolutePath)
            val videoTrack = findTrack(videoExtractor, "video/")
            val audioTrack = findTrack(audioExtractor, "audio/")
            if (videoTrack < 0) throw ShareExportException(ShareExportError.MUXER_FAILED)
            if (audioTrack < 0) throw ShareExportException(ShareExportError.AUDIO_UNSUPPORTED)
            videoExtractor.selectTrack(videoTrack)
            audioExtractor.selectTrack(audioTrack)
            audioExtractor.seekTo(audioOffsetMs * 1000L, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            val videoReader = TrackReader(
                videoExtractor, videoExtractor.getTrackFormat(videoTrack),
                offsetUs = 0L, endUs = Long.MAX_VALUE,
            )
            val audioReader = TrackReader(
                audioExtractor, audioExtractor.getTrackFormat(audioTrack),
                offsetUs = audioOffsetMs * 1000L,
                endUs = (audioOffsetMs + durationMs) * 1000L,
            )
            muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val outVideo = muxer.addTrack(videoReader.format)
            val outAudio = muxer.addTrack(audioReader.format)
            muxer.start()
            muxerStarted = true
            while (videoReader.hasSample || audioReader.hasSample) {
                val takeVideo = when {
                    !audioReader.hasSample -> true
                    !videoReader.hasSample -> false
                    else -> videoReader.info.presentationTimeUs <=
                        audioReader.info.presentationTimeUs
                }
                if (takeVideo) {
                    videoReader.writeTo(muxer, outVideo)
                    videoReader.advance()
                } else {
                    audioReader.writeTo(muxer, outAudio)
                    audioReader.advance()
                }
            }
            if (videoReader.samplesWritten == 0) {
                throw ShareExportException(ShareExportError.MUXER_FAILED)
            }
            if (audioReader.samplesWritten == 0) {
                throw ShareExportException(ShareExportError.AUDIO_UNAVAILABLE)
            }
        } catch (failure: ShareExportException) {
            throw failure
        } catch (failure: Exception) {
            throw ShareExportException(ShareExportError.MUXER_FAILED, failure)
        } finally {
            if (muxerStarted) {
                val _ = runCatching { muxer?.stop() }
            }
            muxer?.release()
            videoExtractor.release()
            audioExtractor.release()
        }
    }

    /**
     * Decode [clipStartMs, clipStartMs + durationMs] of the source and
     * re-encode as AAC-LC in an .m4a, timestamps rebased to zero.
     */
    private suspend fun transcodeAudioClip(
        context: Context,
        audioUri: Uri,
        outFile: File,
        clipStartMs: Long,
        durationMs: Long,
    ) {
        val extractor = openExtractor(context, audioUri)
        var decoder: MediaCodec? = null
        var encoder: MediaCodec? = null
        var muxer: MediaMuxer? = null
        var muxerStarted = false
        try {
            val track = findTrack(extractor, "audio/")
            if (track < 0) throw ShareExportException(ShareExportError.AUDIO_UNSUPPORTED)
            val sourceFormat = extractor.getTrackFormat(track)
            val mime = sourceFormat.getString(MediaFormat.KEY_MIME)
                ?: throw ShareExportException(ShareExportError.AUDIO_UNSUPPORTED)
            extractor.selectTrack(track)
            extractor.seekTo(clipStartMs * 1000L, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            decoder = try {
                MediaCodec.createDecoderByType(mime).apply {
                    configure(sourceFormat, null, null, 0)
                    start()
                }
            } catch (failure: Exception) {
                throw ShareExportException(ShareExportError.AUDIO_UNSUPPORTED, failure)
            }
            val clipStartUs = clipStartMs * 1000L
            val clipEndUs = clipStartUs + durationMs * 1000L
            val info = MediaCodec.BufferInfo()
            var extractorDone = false
            var decoderDone = false
            var encoderDone = false
            var encoderEosQueued = false
            var encoderTrack = -1
            var samplesWritten = 0
            // Encoded samples produced before the muxer can start.
            val pending = ArrayDeque<Pair<java.nio.ByteBuffer, MediaCodec.BufferInfo>>()
            val deadline = System.currentTimeMillis() + maxOf(120_000L, durationMs * 2)
            while (!encoderDone) {
                currentCoroutineContext().ensureActive()
                if (System.currentTimeMillis() > deadline) {
                    throw ShareExportException(ShareExportError.AUDIO_UNSUPPORTED)
                }
                // Feed the decoder from the extractor.
                if (!extractorDone) {
                    val inputIndex = decoder.dequeueInputBuffer(10_000L)
                    if (inputIndex >= 0) {
                        val sampleTime = extractor.sampleTime
                        val input = decoder.getInputBuffer(inputIndex)
                        if (sampleTime < 0 || sampleTime >= clipEndUs || input == null) {
                            decoder.queueInputBuffer(
                                inputIndex, 0, 0, 0L,
                                MediaCodec.BUFFER_FLAG_END_OF_STREAM,
                            )
                            extractorDone = true
                        } else {
                            input.clear()
                            val size = extractor.readSampleData(input, 0).coerceAtLeast(0)
                            decoder.queueInputBuffer(inputIndex, 0, size, sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }
                // Move decoded PCM into the AAC encoder (created once the
                // decoder reports its real output rate/channels).
                if (!decoderDone) {
                    when (val outputIndex = decoder.dequeueOutputBuffer(info, 10_000L)) {
                        MediaCodec.INFO_TRY_AGAIN_LATER -> Unit
                        MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            if (encoder == null) {
                                val outFormat = decoder.outputFormat
                                val pcmEncoding = if (
                                    outFormat.containsKey(MediaFormat.KEY_PCM_ENCODING)
                                ) {
                                    outFormat.getInteger(MediaFormat.KEY_PCM_ENCODING)
                                } else {
                                    android.media.AudioFormat.ENCODING_PCM_16BIT
                                }
                                if (pcmEncoding != android.media.AudioFormat.ENCODING_PCM_16BIT) {
                                    throw ShareExportException(
                                        ShareExportError.AUDIO_UNSUPPORTED,
                                    )
                                }
                                val sampleRate = outFormat
                                    .getInteger(MediaFormat.KEY_SAMPLE_RATE)
                                    .coerceIn(8_000, 48_000)
                                val channels = outFormat
                                    .getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                                    .coerceIn(1, 2)
                                val encodeFormat = MediaFormat.createAudioFormat(
                                    MediaFormat.MIMETYPE_AUDIO_AAC, sampleRate, channels,
                                ).apply {
                                    setInteger(
                                        MediaFormat.KEY_AAC_PROFILE,
                                        MediaCodecInfo.CodecProfileLevel.AACObjectLC,
                                    )
                                    setInteger(MediaFormat.KEY_BIT_RATE, 128_000)
                                    setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 64 * 1024)
                                }
                                encoder = MediaCodec.createEncoderByType(
                                    MediaFormat.MIMETYPE_AUDIO_AAC,
                                ).apply {
                                    configure(
                                        encodeFormat, null, null,
                                        MediaCodec.CONFIGURE_FLAG_ENCODE,
                                    )
                                    start()
                                }
                                muxer = MediaMuxer(
                                    outFile.absolutePath,
                                    MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4,
                                )
                            }
                        }
                        else -> if (outputIndex >= 0) {
                            val pcm = decoder.getOutputBuffer(outputIndex)
                            val eos = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                            val activeEncoder = encoder
                            if (activeEncoder != null && pcm != null && info.size > 0) {
                                val ptsUs = info.presentationTimeUs - clipStartUs
                                if (ptsUs + 50_000L >= 0) {
                                    val encoderInput = activeEncoder.dequeueInputBuffer(100_000L)
                                    if (encoderInput >= 0) {
                                        val target = activeEncoder.getInputBuffer(encoderInput)
                                        if (target != null) {
                                            target.clear()
                                            pcm.position(info.offset)
                                            pcm.limit(info.offset + info.size)
                                            val chunk = min(info.size, target.capacity())
                                            pcm.limit(info.offset + chunk)
                                            target.put(pcm)
                                            activeEncoder.queueInputBuffer(
                                                encoderInput, 0, chunk,
                                                ptsUs.coerceAtLeast(0L), 0,
                                            )
                                        } else {
                                            activeEncoder.queueInputBuffer(
                                                encoderInput, 0, 0, 0L, 0,
                                            )
                                        }
                                    }
                                }
                            }
                            decoder.releaseOutputBuffer(outputIndex, false)
                            if (eos) decoderDone = true
                        }
                    }
                }
                if (decoderDone && !encoderEosQueued) {
                    val active = encoder
                        ?: throw ShareExportException(ShareExportError.AUDIO_UNSUPPORTED)
                    val encoderInput = active.dequeueInputBuffer(10_000L)
                    if (encoderInput >= 0) {
                        active.queueInputBuffer(
                            encoderInput, 0, 0, durationMs * 1000L,
                            MediaCodec.BUFFER_FLAG_END_OF_STREAM,
                        )
                        encoderEosQueued = true
                    }
                }
                // Drain the encoder into the muxer (buffering until it starts).
                val activeEncoder = encoder
                if (activeEncoder != null) {
                    when (val outputIndex = activeEncoder.dequeueOutputBuffer(info, 10_000L)) {
                        MediaCodec.INFO_TRY_AGAIN_LATER -> Unit
                        MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            val activeMuxer = muxer
                                ?: throw ShareExportException(ShareExportError.MUXER_FAILED)
                            encoderTrack = activeMuxer.addTrack(activeEncoder.outputFormat)
                            activeMuxer.start()
                            muxerStarted = true
                            while (pending.isNotEmpty()) {
                                val (buffer, pendingInfo) = pending.removeFirst()
                                activeMuxer.writeSampleData(encoderTrack, buffer, pendingInfo)
                                samplesWritten++
                            }
                        }
                        else -> if (outputIndex >= 0) {
                            val encoded = activeEncoder.getOutputBuffer(outputIndex)
                            val isConfig =
                                info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0
                            if (encoded != null && info.size > 0 && !isConfig) {
                                val copy = java.nio.ByteBuffer.allocate(info.size)
                                encoded.position(info.offset)
                                encoded.limit(info.offset + info.size)
                                copy.put(encoded)
                                copy.flip()
                                val copyInfo = MediaCodec.BufferInfo().apply {
                                    set(0, info.size, info.presentationTimeUs, info.flags)
                                }
                                val activeMuxer = muxer
                                if (muxerStarted && activeMuxer != null) {
                                    activeMuxer.writeSampleData(encoderTrack, copy, copyInfo)
                                    samplesWritten++
                                } else {
                                    pending.addLast(copy to copyInfo)
                                }
                            }
                            val eos = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                            activeEncoder.releaseOutputBuffer(outputIndex, false)
                            if (eos) encoderDone = true
                        }
                    }
                }
            }
            if (!muxerStarted || samplesWritten == 0) {
                throw ShareExportException(ShareExportError.AUDIO_UNAVAILABLE)
            }
        } catch (failure: ShareExportException) {
            throw failure
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            throw ShareExportException(ShareExportError.AUDIO_UNSUPPORTED, failure)
        } finally {
            val _ = runCatching { decoder?.stop() }
            decoder?.release()
            val _ = runCatching { encoder?.stop() }
            encoder?.release()
            if (muxerStarted) {
                val _ = runCatching { muxer?.stop() }
            }
            muxer?.release()
            extractor.release()
        }
    }

    internal fun drawBackdrop(canvas: Canvas, width: Int, height: Int, seedColor: Int) {
        val paint = Paint().apply {
            shader = LinearGradient(
                0f, 0f, width.toFloat(), height.toFloat(),
                intArrayOf(darken(seedColor, 0.25f), Color.rgb(11, 7, 5)),
                null, Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
    }

    internal fun drawArtwork(canvas: Canvas, artwork: Bitmap?, rect: RectF, radius: Float) {
        val clip = Path().apply {
            addRoundRect(rect, radius, radius, Path.Direction.CW)
        }
        canvas.withClip(clip) {
            if (artwork != null) {
                val src = centerCrop(artwork.width, artwork.height, rect.width() / rect.height())
                canvas.drawBitmap(artwork, src, rect, Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG or Paint.ANTI_ALIAS_FLAG))
            } else {
                val paint = Paint().apply {
                    shader = LinearGradient(
                        rect.left, rect.top, rect.right, rect.bottom,
                        intArrayOf(Color.rgb(255, 45, 0), Color.rgb(255, 196, 0)),
                        null, Shader.TileMode.CLAMP,
                    )
                }
                canvas.drawRect(rect, paint)
            }
        }
    }

    private fun centerCrop(srcW: Int, srcH: Int, targetRatio: Float): Rect {
        val srcRatio = srcW.toFloat() / srcH.coerceAtLeast(1)
        return if (srcRatio > targetRatio) {
            val w = (srcH * targetRatio).toInt().coerceAtLeast(1)
            Rect((srcW - w) / 2, 0, (srcW + w) / 2, srcH)
        } else {
            val h = (srcW / targetRatio).toInt().coerceAtLeast(1)
            Rect(0, (srcH - h) / 2, srcW, (srcH + h) / 2)
        }
    }

    internal fun textPaint(size: Float, bold: Boolean = false, alpha: Int = 255): Paint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = size
            this.alpha = alpha
            typeface = if (bold) {
                Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            } else {
                Typeface.DEFAULT
            }
        }

    /** Single-line text ellipsized to [maxWidth] (poster card titles). */
    internal fun ellipsize(text: String, paint: Paint, maxWidth: Float): String {
        if (paint.measureText(text) <= maxWidth) return text
        var end = text.length
        while (end > 1 && paint.measureText(text.substring(0, end) + "…") > maxWidth) end--
        return text.substring(0, end).trimEnd() + "…"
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

    // User-supplied Euristic logo (512 viewBox), same path data as
    // res/drawable/euristic_logo.xml: red arc, yellow arc, white
    // play+note (even-odd). Parsed once; poster frames only scale.
    private val logoPaths: List<Pair<Path, Int>> by lazy {
        listOf(
            "M 102.29 352.05 L 98.33 345.4 L 94.66 338.6 L 91.29 331.64 L 88.21 324.55 L 85.44 317.33 L 82.98 310 L 80.84 302.57 L 79.01 295.06 L 77.5 287.47 L 76.32 279.83 L 75.47 272.15 L 74.95 264.43 L 74.75 256.7 L 74.89 248.97 L 75.35 241.25 L 76.14 233.56 L 77.26 225.91 L 78.71 218.32 L 80.48 210.79 L 82.57 203.34 L 84.97 195.99 L 87.69 188.75 L 90.71 181.64 L 94.03 174.66 L 97.65 167.82 L 101.55 161.15 L 105.74 154.65 L 110.2 148.33 L 114.92 142.21 L 119.9 136.3 L 125.13 130.6 L 130.6 125.13 L 136.3 119.9 L 142.21 114.92 L 148.33 110.2 L 154.65 105.74 L 161.15 101.55 L 167.82 97.65 L 174.66 94.03 L 181.64 90.71 L 188.75 87.69 L 195.99 84.97 L 203.34 82.57 L 210.79 80.48 L 218.32 78.71 L 225.91 77.26 L 233.56 76.14 L 241.25 75.35 L 248.97 74.89 L 256.7 74.75 L 264.43 74.95 L 272.15 75.47 L 279.83 76.32 L 287.47 77.5 L 295.06 79.01 L 302.57 80.84 L 310 82.98 L 317.33 85.44 L 324.55 88.21 L 331.64 91.29 L 338.6 94.66 L 345.4 98.33 L 352.05 102.29 L 358.52 106.53 L 364.8 111.04 L 370.88 115.81 L 376.76 120.84 L 382.41 126.11 L 387.84 131.62 L 393.02 137.35 L 397.96 143.31 L 402.63 149.46 L 402.63 149.46 L 395.44 145.3 L 389.22 140.65 L 383.08 136.11 L 376.92 131.75 L 370.7 127.61 L 364.41 123.71 L 358.04 120.04 L 351.59 116.62 L 345.07 113.46 L 338.48 110.55 L 331.82 107.91 L 325.11 105.52 L 318.34 103.41 L 311.53 101.56 L 304.7 99.97 L 297.83 98.66 L 290.95 97.61 L 284.07 96.83 L 277.18 96.31 L 270.31 96.06 L 263.45 96.07 L 256.62 96.34 L 249.83 96.87 L 243.08 97.66 L 236.38 98.71 L 229.74 100 L 223.17 101.55 L 216.68 103.34 L 210.27 105.37 L 203.95 107.65 L 197.73 110.16 L 191.62 112.9 L 185.63 115.87 L 179.75 119.07 L 174 122.48 L 168.39 126.11 L 162.92 129.96 L 157.6 134.01 L 152.44 138.26 L 147.44 142.7 L 142.61 147.34 L 137.95 152.17 L 133.47 157.17 L 129.19 162.35 L 125.09 167.7 L 121.2 173.21 L 117.51 178.88 L 114.03 184.7 L 110.77 190.67 L 107.74 196.77 L 104.92 203 L 102.35 209.35 L 100 215.82 L 97.9 222.4 L 96.05 229.07 L 94.45 235.85 L 93.09 242.7 L 92 249.64 L 91.17 256.64 L 90.59 263.7 L 90.29 270.82 L 90.24 277.99 L 90.47 285.19 L 90.96 292.42 L 91.71 299.68 L 92.73 306.96 L 94 314.25 L 95.5 321.57 L 97.23 328.91 L 99.14 336.31 L 101.13 343.82 L 102.29 352.05 Z" to Color.rgb(0xDC, 0x35, 0x2E),
            "M 412.97 165.37 L 416.65 172.07 L 420.04 178.92 L 423.15 185.91 L 425.96 193.02 L 428.46 200.24 L 430.66 207.56 L 432.55 214.97 L 434.12 222.45 L 435.37 229.99 L 436.31 237.58 L 436.93 245.2 L 437.22 252.84 L 437.19 260.48 L 436.84 268.12 L 436.17 275.73 L 435.18 283.31 L 433.87 290.84 L 432.24 298.31 L 430.3 305.71 L 428.05 313.01 L 425.49 320.22 L 422.63 327.31 L 419.48 334.27 L 416.03 341.09 L 412.3 347.76 L 408.3 354.27 L 404.02 360.61 L 399.47 366.76 L 394.68 372.71 L 389.63 378.45 L 384.35 383.98 L 378.84 389.27 L 373.11 394.34 L 367.17 399.15 L 361.04 403.71 L 354.72 408.01 L 348.22 412.04 L 341.56 415.79 L 334.74 419.25 L 327.79 422.43 L 320.71 425.31 L 313.51 427.88 L 306.21 430.16 L 298.82 432.12 L 291.36 433.77 L 283.83 435.1 L 276.26 436.11 L 268.64 436.81 L 261.01 437.18 L 253.36 437.23 L 245.72 436.96 L 238.1 436.36 L 230.51 435.45 L 222.97 434.21 L 215.48 432.66 L 208.07 430.8 L 200.74 428.62 L 193.51 426.14 L 186.4 423.35 L 179.4 420.27 L 172.54 416.89 L 165.83 413.23 L 159.28 409.29 L 152.9 405.07 L 146.71 400.59 L 140.71 395.86 L 134.92 390.87 L 129.34 385.65 L 123.98 380.19 L 118.86 374.51 L 113.99 368.62 L 109.37 362.54 L 109.37 362.54 L 116.5 366.63 L 122.67 371.22 L 128.75 375.71 L 134.84 380.01 L 140.99 384.11 L 147.21 387.98 L 153.5 391.61 L 159.87 395.01 L 166.31 398.15 L 172.82 401.05 L 179.39 403.69 L 186.02 406.07 L 192.7 408.2 L 199.42 410.06 L 206.17 411.67 L 212.95 413.01 L 219.74 414.1 L 226.55 414.92 L 233.35 415.49 L 240.14 415.79 L 246.92 415.85 L 253.68 415.64 L 260.4 415.19 L 267.08 414.48 L 273.72 413.52 L 280.29 412.32 L 286.81 410.87 L 293.25 409.18 L 299.61 407.25 L 305.89 405.09 L 312.07 402.7 L 318.15 400.08 L 324.12 397.24 L 329.98 394.17 L 335.72 390.89 L 341.33 387.39 L 346.8 383.69 L 352.13 379.79 L 357.32 375.68 L 362.35 371.38 L 367.21 366.89 L 371.91 362.21 L 376.44 357.36 L 380.79 352.33 L 384.95 347.13 L 388.92 341.77 L 392.7 336.25 L 396.27 330.58 L 399.63 324.77 L 402.78 318.81 L 405.72 312.72 L 408.43 306.51 L 410.91 300.18 L 413.16 293.73 L 415.18 287.18 L 416.95 280.53 L 418.48 273.79 L 419.76 266.97 L 420.79 260.08 L 421.56 253.11 L 422.08 246.08 L 422.34 239.01 L 422.35 231.88 L 422.09 224.72 L 421.58 217.52 L 420.82 210.29 L 419.81 203.04 L 418.57 195.76 L 417.11 188.44 L 415.49 181.06 L 413.8 173.56 L 412.97 165.37 Z" to Color.rgb(0xF0, 0xB4, 0x29),
            "M 331.27 237.38 A 21.5 21.5 0 0 1 331.27 274.62 L 248.32 322.51 A 21.5 21.5 0 0 1 216.07 303.89 L 216.07 208.11 A 21.5 21.5 0 0 1 248.32 189.49 Z M 228.21 278.6 C 228.21 267.26 239.55 259.16 252.51 260.78 C 256.56 261.59 260.61 263.21 263.04 265.64 L 263.04 226.76 C 263.04 221.9 266.28 217.85 271.14 217.04 L 293.01 212.18 C 297.87 211.37 301.92 214.61 301.92 219.47 L 301.92 230.81 C 301.92 235.67 298.68 238.91 293.82 240.53 L 276 244.58 L 276 277.79 C 276 290.75 262.23 300.47 247.65 298.85 C 235.5 297.23 228.21 289.13 228.21 278.6 Z" to Color.rgb(0xF4, 0xF3, 0xEF),
        ).map { (data, color) ->
            PathParser().parsePathString(data).toPath().asAndroidPath() to color
        }
    }

    /**
     * Draw the Euristic logo in a [size] square at ([left], [top]).
     * The white play+note path is even-odd in the source SVG.
     */
    internal fun drawEuristicLogo(
        canvas: Canvas,
        left: Float,
        top: Float,
        size: Float,
        alpha: Int = 255,
    ) {
        if (size <= 0f) return
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        canvas.withTranslation(left, top) {
            withScale(size / 512f, size / 512f) {
                logoPaths.forEachIndexed { index, (path, color) ->
                    if (index == logoPaths.lastIndex) {
                        path.fillType = Path.FillType.EVEN_ODD
                    }
                    paint.color = color
                    paint.alpha = alpha.coerceIn(0, 255)
                    drawPath(path, paint)
                }
            }
        }
    }

    internal fun drawWatermark(canvas: Canvas, width: Int, height: Int) {
        val paint = textPaint(width * 0.03f, bold = true, alpha = 220)
        val label = "Euristic"
        val textWidth = paint.measureText(label)
        val logoSize = width * 0.052f
        val gap = width * 0.014f
        val right = width - width * 0.06f
        val baseline = height - height * 0.035f
        // Logo left of the name, vertically centred on the text.
        drawEuristicLogo(
            canvas,
            left = right - textWidth - gap - logoSize,
            top = baseline - logoSize * 0.82f,
            size = logoSize,
            alpha = 235,
        )
        canvas.drawText(label, right - textWidth, baseline, paint)
    }

    internal fun darken(color: Int, factor: Float): Int {
        val r = ((color shr 16) and 0xFF) * factor
        val g = ((color shr 8) and 0xFF) * factor
        val b = (color and 0xFF) * factor
        return Color.rgb(r.toInt(), g.toInt(), b.toInt())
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
