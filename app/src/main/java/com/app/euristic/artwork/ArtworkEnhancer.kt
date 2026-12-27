package com.app.euristic.artwork

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.core.graphics.createBitmap
import androidx.core.graphics.scale
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import com.app.euristic.data.OnDemandAsset
import com.app.euristic.data.OnDemandAssets
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.FloatBuffer
import kotlin.math.max
import kotlin.math.min

enum class EnhanceMode { CUTOUT, UPSCALE_X4, CUTOUT_AND_UPSCALE }

sealed interface EnhanceResult {
    data class Success(val bitmap: Bitmap, val modelName: String) : EnhanceResult
    /** Honest fallback: original (or lightly sharpened) artwork + reason code. */
    data class Fallback(val bitmap: Bitmap, val reason: String) : EnhanceResult
}

/**
 * On-device artwork enhancement with ONNX Runtime. Models are opt-in
 * downloads (see OnDemandAssets), inference is gated to arm64/x86_64, and
 * Real-ESRGAN always runs tiled so a 720px cover never allocates a giant
 * activation tensor. Any failure returns the original artwork, never a crash.
 *
 * MODNet contract: input [1,3,H,W] RGB in [-1,1], sides multiple of 32,
 * output [1,1,H,W] alpha matte in [0,1].
 * Real-ESRGAN contract: input [1,3,H,W] RGB in [0,1], output [1,3,4H,4W].
 */
object ArtworkEnhancer {
    private const val TILE = 128
    private const val TILE_OVERLAP = 16

    fun modelFor(mode: EnhanceMode, preferQuality: Boolean): OnDemandAsset = when (mode) {
        EnhanceMode.CUTOUT, EnhanceMode.CUTOUT_AND_UPSCALE ->
            if (preferQuality) OnDemandAssets.modNetFp32 else OnDemandAssets.modNetQ8
        EnhanceMode.UPSCALE_X4 ->
            if (preferQuality) OnDemandAssets.realEsrganX4PlusFp16 else OnDemandAssets.realEsrganGeneral
    }

    suspend fun enhance(
        context: Context,
        source: Bitmap,
        mode: EnhanceMode,
        preferQuality: Boolean = false,
    ): EnhanceResult = withContext(Dispatchers.Default) {
        if (!OnDemandAssets.inferenceSupported()) {
            return@withContext EnhanceResult.Fallback(source, "unsupported_abi")
        }
        runCatching {
            var current = source
            var usedModel = ""
            if (mode == EnhanceMode.CUTOUT || mode == EnhanceMode.CUTOUT_AND_UPSCALE) {
                val asset = modelFor(EnhanceMode.CUTOUT, preferQuality)
                val file = OnDemandAssets.file(context, asset)
                if (!file.exists()) return@withContext EnhanceResult.Fallback(source, "model_missing")
                current = modNetCutout(file.absolutePath, current)
                usedModel = asset.name
            }
            if (mode == EnhanceMode.UPSCALE_X4 || mode == EnhanceMode.CUTOUT_AND_UPSCALE) {
                val asset = modelFor(EnhanceMode.UPSCALE_X4, preferQuality)
                val file = OnDemandAssets.file(context, asset)
                if (!file.exists()) {
                    return@withContext if (usedModel.isNotEmpty()) {
                        EnhanceResult.Success(current, usedModel)
                    } else {
                        EnhanceResult.Fallback(source, "model_missing")
                    }
                }
                val beforeUpscale = current
                current = realEsrganTiled(file.absolutePath, current)
                if (beforeUpscale !== source && beforeUpscale !== current) {
                    beforeUpscale.recycle()
                }
                usedModel = listOf(usedModel, asset.name).filter { it.isNotBlank() }.joinToString(" + ")
            }
            EnhanceResult.Success(current, usedModel)
        }.getOrElse { error ->
            EnhanceResult.Fallback(source, "inference_failed:${error.javaClass.simpleName}")
        }
    }

    private fun session(modelPath: String): Pair<OrtEnvironment, OrtSession> {
        val env = OrtEnvironment.getEnvironment()
        // SessionOptions owns native memory and is AutoCloseable: closing it
        // after createSession (the session copies what it needs) stops a
        // native leak on every enhance run. The session itself is closed by
        // callers with `use`, so no model stays resident between runs.
        val session = OrtSession.SessionOptions().use { options ->
            options.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
            options.setIntraOpNumThreads(
                Runtime.getRuntime().availableProcessors().coerceIn(2, 4),
            )
            env.createSession(modelPath, options)
        }
        return env to session
    }

    /** Run one inference on an already-open [session] (created once per
     *  enhance run by the caller and closed with `use` there). */
    private fun runModel(
        env: OrtEnvironment,
        session: OrtSession,
        input: FloatArray,
        shape: LongArray,
    ): Pair<FloatArray, LongArray> {
        val inputName = session.inputNames.firstOrNull() ?: error("model has no input")
        OnnxTensor.createTensor(env, FloatBuffer.wrap(input), shape).use { tensor ->
            session.run(mapOf(inputName to tensor)).use { result ->
                val output = result[0] as? OnnxTensor ?: error("model output is not a tensor")
                val buffer = output.floatBuffer
                val data = FloatArray(buffer.remaining())
                buffer.get(data)
                return data to output.info.shape
            }
        }
    }

    /** MODNet alpha matte applied to the original-resolution artwork. */
    internal fun modNetCutout(modelPath: String, source: Bitmap): Bitmap {
        val target = 512
        val scale = target.toFloat() / max(source.width, source.height).coerceAtLeast(1)
        val w = (roundTo32((source.width * scale).toInt())).coerceAtLeast(32)
        val h = (roundTo32((source.height * scale).toInt())).coerceAtLeast(32)
        val resized = source.scale(w, h, true)
        val input = FloatArray(3 * w * h)
        val pixels = IntArray(w * h)
        resized.getPixels(pixels, 0, w, 0, 0, w, h)
        for (i in pixels.indices) {
            val pixel = pixels[i]
            input[i] = (((pixel shr 16) and 0xFF) - 127.5f) / 127.5f
            input[w * h + i] = (((pixel shr 8) and 0xFF) - 127.5f) / 127.5f
            input[2 * w * h + i] = ((pixel and 0xFF) - 127.5f) / 127.5f
        }
        val (env, ortSession) = session(modelPath)
        val (alpha, _) = ortSession.use {
            runModel(env, it, input, longArrayOf(1, 3, h.toLong(), w.toLong()))
        }
        val matte = createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val mattePixels = IntArray(w * h)
        for (i in mattePixels.indices) {
            val a = (alpha.getOrElse(i) { 1f }.coerceIn(0f, 1f) * 255).toInt()
            mattePixels[i] = (a shl 24) or 0x00FFFFFF
        }
        matte.setPixels(mattePixels, 0, w, 0, 0, w, h)
        val matteFull = matte.scale(source.width, source.height, true)
        val out = createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawBitmap(source, 0f, 0f, null)
        val paint = Paint().apply {
            xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.DST_IN)
        }
        canvas.drawBitmap(matteFull, 0f, 0f, paint)
        // Intermediates are full-size bitmaps; recycle now instead of
        // leaving megabytes for the GC finalizer. Guards: scale() may
        // return the receiver itself when the size already matches.
        if (resized !== source) resized.recycle()
        if (matteFull !== matte) matteFull.recycle()
        matte.recycle()
        return out
    }

    private fun roundTo32(value: Int): Int = ((value + 16) / 32) * 32

    /** Real-ESRGAN x4 with mandatory tiling + overlap blending. */
    internal fun realEsrganTiled(modelPath: String, source: Bitmap): Bitmap {
        val outW = source.width * 4
        val outH = source.height * 4
        val out = createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val step = TILE - TILE_OVERLAP
        // One session for all tiles (was: a fresh optimized session per tile).
        val (env, ortSession) = session(modelPath)
        ortSession.use { ort ->
            var y = 0
            while (y < source.height) {
                var x = 0
                val tileH = min(TILE, source.height - y)
                while (x < source.width) {
                    val tileW = min(TILE, source.width - x)
                    val tile = Bitmap.createBitmap(source, x, y, tileW, tileH)
                    val upscaled = realEsrganTile(env, ort, tile)
                    // Crop the overlap margin (except at image edges) to hide seams.
                    val cropLeft = if (x == 0) 0 else TILE_OVERLAP / 2 * 4
                    val cropTop = if (y == 0) 0 else TILE_OVERLAP / 2 * 4
                    val drawW = min(upscaled.width - cropLeft, outW - (x * 4 + cropLeft))
                    val drawH = min(upscaled.height - cropTop, outH - (y * 4 + cropTop))
                    if (drawW > 0 && drawH > 0) {
                        val piece = Bitmap.createBitmap(upscaled, cropLeft, cropTop, drawW, drawH)
                        canvas.drawBitmap(piece, (x * 4 + cropLeft).toFloat(), (y * 4 + cropTop).toFloat(), null)
                        if (piece !== upscaled) piece.recycle()
                    }
                    // Per-tile bitmaps (512x512 upscaled) must not pile up
                    // across a whole image waiting for finalization.
                    upscaled.recycle()
                    if (tile !== source) tile.recycle()
                    if (x + tileW >= source.width) break
                    x += step
                }
                if (y + tileH >= source.height) break
                y += step
            }
        }
        return out
    }

    private fun realEsrganTile(env: OrtEnvironment, session: OrtSession, tile: Bitmap): Bitmap {
        val w = tile.width
        val h = tile.height
        val input = FloatArray(3 * w * h)
        val pixels = IntArray(w * h)
        tile.getPixels(pixels, 0, w, 0, 0, w, h)
        for (i in pixels.indices) {
            val pixel = pixels[i]
            input[i] = ((pixel shr 16) and 0xFF) / 255f
            input[w * h + i] = ((pixel shr 8) and 0xFF) / 255f
            input[2 * w * h + i] = (pixel and 0xFF) / 255f
        }
        val (data, shape) = runModel(env, session, input, longArrayOf(1, 3, h.toLong(), w.toLong()))
        val outH = if (shape.size == 4) shape[2].toInt() else h * 4
        val outW = if (shape.size == 4) shape[3].toInt() else w * 4
        val outPixels = IntArray(outW * outH)
        val plane = outW * outH
        for (i in outPixels.indices) {
            val r = (data.getOrElse(i) { 0f }.coerceIn(0f, 1f) * 255).toInt()
            val g = (data.getOrElse(plane + i) { 0f }.coerceIn(0f, 1f) * 255).toInt()
            val b = (data.getOrElse(2 * plane + i) { 0f }.coerceIn(0f, 1f) * 255).toInt()
            outPixels[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }
        return Bitmap.createBitmap(outPixels, outW, outH, Bitmap.Config.ARGB_8888)
    }

    /** Deterministic fixture artwork for KVM/UI tests without network/models. */
    fun fixtureBitmap(size: Int = 256): Bitmap {
        val bitmap = createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.color = android.graphics.Color.rgb(255, 45, 0)
        canvas.drawRect(0f, 0f, size.toFloat(), size.toFloat(), paint)
        paint.color = android.graphics.Color.rgb(255, 196, 0)
        canvas.drawCircle(size / 2f, size / 2f, size / 4f, paint)
        paint.color = android.graphics.Color.WHITE
        canvas.drawCircle(size / 2f, size / 2f, size / 10f, paint)
        return bitmap
    }
}
