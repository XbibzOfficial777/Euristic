package com.app.euristic.qr

import android.graphics.Bitmap
import androidx.camera.core.ImageProxy
import androidx.core.graphics.createBitmap
import androidx.core.graphics.set
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import io.github.crow_misia.libyuv.AbgrBuffer
import io.github.crow_misia.libyuv.FilterMode
import io.github.crow_misia.libyuv.I420Buffer
import io.github.crow_misia.libyuv.Nv21Buffer
import java.nio.ByteBuffer

/**
 * QR/barcode decoding: CameraX YUV_420_888 frames are repacked to NV21,
 * converted/scaled with libyuv (crow-misia) and decoded with ZXing.
 * A pure Y-plane path is the fallback when the native conversion fails, so
 * scanning still works on odd devices/emulators.
 */
object QrDecoder {
    private val hints = mapOf(
        DecodeHintType.POSSIBLE_FORMATS to listOf(
            BarcodeFormat.QR_CODE, BarcodeFormat.AZTEC, BarcodeFormat.DATA_MATRIX,
            BarcodeFormat.CODE_128, BarcodeFormat.CODE_39, BarcodeFormat.EAN_13,
            BarcodeFormat.EAN_8, BarcodeFormat.UPC_A, BarcodeFormat.UPC_E,
            BarcodeFormat.ITF, BarcodeFormat.PDF_417,
        ),
        DecodeHintType.TRY_HARDER to true,
    )

    /** Decode from a luminance (Y) plane. Pure JVM: unit/KVM fixture friendly. */
    fun decodeLuminance(y: ByteArray, width: Int, height: Int): String? {
        if (width <= 0 || height <= 0 || y.size < width * height) return null
        val source = PlanarYUVLuminanceSource(y, width, height, 0, 0, width, height, false)
        return decode(source)
    }

    /** Decode from a Bitmap (fixture / gallery / KVM test path). */
    fun decodeBitmap(bitmap: Bitmap): String? {
        val width = bitmap.width
        val height = bitmap.height
        if (width <= 0 || height <= 0) return null
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        return decode(RGBLuminanceSource(width, height, pixels))
    }

    /** Encode a QR bitmap for fixtures and Listen-Together room codes. */
    fun encodeQr(text: String, sizePx: Int = 512): Bitmap? = runCatching {
        val matrix = com.google.zxing.qrcode.QRCodeWriter()
            .encode(text, BarcodeFormat.QR_CODE, sizePx, sizePx)
        val bitmap = createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        for (x in 0 until sizePx) {
            for (y in 0 until sizePx) {
                bitmap[x, y] =
                    if (matrix[x, y]) android.graphics.Color.BLACK else android.graphics.Color.WHITE
            }
        }
        bitmap
    }.getOrNull()

    private fun decode(source: com.google.zxing.LuminanceSource): String? {
        val reader = MultiFormatReader()
        return try {
            reader.setHints(hints)
            reader.decode(BinaryBitmap(HybridBinarizer(source))).text
        } catch (_: Exception) {
            try {
                reader.decode(BinaryBitmap(HybridBinarizer(source.invert()))).text
            } catch (_: Exception) {
                null
            }
        } finally {
            reader.reset()
        }
    }

    /**
     * Analyze one CameraX frame. Rotation is handled by trying the frame as
     * delivered; ZXing is rotation-tolerant for QR and the preview is upright.
     */
    fun decodeImageProxy(image: ImageProxy): String? {
        val width = image.width
        val height = image.height
        if (width <= 0 || height <= 0 || image.planes.size < 3) return null
        val nv21 = packNv21(image) ?: return decodeLuminance(
            extractY(image), width, height,
        )
        // libyuv path: NV21 -> I420 (scale to <=1280 wide) -> ABGR bitmap,
        // then ZXing on the bitmap. Falls back to the Y plane on any failure.
        val viaLibyuv = runCatching {
            val scale = if (width > 1280) 1280f / width else 1f
            val targetW = (width * scale).toInt().coerceAtLeast(2) and 1.inv()
            val targetH = (height * scale).toInt().coerceAtLeast(2) and 1.inv()
            val nv21Buffer = Nv21Buffer.wrap(
                ByteBuffer.allocateDirect(nv21.size).apply { put(nv21); rewind() },
                width, height,
            )
            try {
                val i420 = I420Buffer.Factory.allocate(targetW, targetH)
                try {
                    if (targetW == width && targetH == height) {
                        nv21Buffer.convertTo(i420)
                    } else {
                        val full = I420Buffer.Factory.allocate(width, height)
                        try {
                            nv21Buffer.convertTo(full)
                            full.scale(i420, FilterMode.BILINEAR)
                        } finally {
                            full.close()
                        }
                    }
                    val abgr = AbgrBuffer.Factory.allocate(targetW, targetH)
                    try {
                        i420.convertTo(abgr)
                        decodeBitmap(abgr.asBitmap())
                    } finally {
                        abgr.close()
                    }
                } finally {
                    i420.close()
                }
            } finally {
                nv21Buffer.close()
            }
        }.getOrNull()
        return viaLibyuv ?: decodeLuminance(extractY(image), width, height)
    }

    /** Repack YUV_420_888 planes (any row/pixel stride) into tight NV21. */
    fun packNv21(image: ImageProxy): ByteArray? = runCatching {
        val width = image.width
        val height = image.height
        val out = ByteArray(width * height * 3 / 2)
        val yPlane = image.planes[0]
        copyPlane(yPlane.buffer, yPlane.rowStride, yPlane.pixelStride, width, height, out, 0)
        val uPlane = image.planes[1]
        val vPlane = image.planes[2]
        val chromaW = width / 2
        val chromaH = height / 2
        var offset = width * height
        val uBuffer = uPlane.buffer.duplicate()
        val vBuffer = vPlane.buffer.duplicate()
        for (row in 0 until chromaH) {
            for (col in 0 until chromaW) {
                val vIndex = row * vPlane.rowStride + col * vPlane.pixelStride
                val uIndex = row * uPlane.rowStride + col * uPlane.pixelStride
                out[offset++] = if (vIndex < vBuffer.capacity()) vBuffer.get(vIndex) else 128.toByte()
                out[offset++] = if (uIndex < uBuffer.capacity()) uBuffer.get(uIndex) else 128.toByte()
            }
        }
        out
    }.getOrNull()

    fun extractY(image: ImageProxy): ByteArray {
        val plane = image.planes[0]
        val out = ByteArray(image.width * image.height)
        copyPlane(plane.buffer, plane.rowStride, plane.pixelStride, image.width, image.height, out, 0)
        return out
    }

    private fun copyPlane(
        buffer: ByteBuffer,
        rowStride: Int,
        pixelStride: Int,
        width: Int,
        height: Int,
        out: ByteArray,
        outOffset: Int,
    ) {
        val src = buffer.duplicate()
        if (pixelStride == 1 && rowStride == width) {
            src.position(0)
            src.get(out, outOffset, minOf(out.size - outOffset, width * height))
            return
        }
        var offset = outOffset
        for (row in 0 until height) {
            var index = row * rowStride
            for (col in 0 until width) {
                out[offset++] = if (index < src.capacity()) src.get(index) else 0
                index += pixelStride
            }
        }
    }
}
