package com.app.euristic.qr

import com.google.zxing.BarcodeFormat
import com.google.zxing.MultiFormatWriter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class QrDecoderTest {
    @Test
    fun `decodes generated qr luminance fixture`() {
        val text = "euristic://listen?room=TEST01&song=fixture"
        val matrix = MultiFormatWriter().encode(text, BarcodeFormat.QR_CODE, 320, 320)
        val y = ByteArray(matrix.width * matrix.height)
        for (row in 0 until matrix.height) {
            for (col in 0 until matrix.width) {
                y[row * matrix.width + col] = if (matrix[col, row]) 0 else 255.toByte()
            }
        }
        assertEquals(text, QrDecoder.decodeLuminance(y, matrix.width, matrix.height))
    }

    @Test
    fun `blank luminance returns null`() {
        val y = ByteArray(100 * 100) { 255.toByte() }
        assertNull(QrDecoder.decodeLuminance(y, 100, 100))
    }
}
