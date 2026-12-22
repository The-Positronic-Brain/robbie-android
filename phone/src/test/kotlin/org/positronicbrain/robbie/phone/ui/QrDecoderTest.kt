package org.positronicbrain.robbie.phone.ui

import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

private const val PAYLOAD =
    "robbie://pair?v=1&server=https%3A%2F%2Frobbie.example.com&code=A1B2C-D3E4F-G5H6J-K7M8N"

class QrDecoderTest {
    private val size = 400

    /** A camera frame: brightness rows with padding after each, the last one cut short. */
    private fun frame(inverted: Boolean = false): Pair<ByteArray, Int> {
        val matrix = QRCodeWriter().encode(PAYLOAD, BarcodeFormat.QR_CODE, size, size)
        val stride = size + 48
        val luma = ByteArray(stride * size)
        for (y in 0 until size) for (x in 0 until size) {
            luma[y * stride + x] = if (matrix[x, y] != inverted) 0 else -1
        }
        return luma to stride
    }

    @Test
    fun readsACodeFromAPaddedFrame() {
        val (luma, stride) = frame()
        assertEquals(PAYLOAD, decodeQr(luma, stride, size, size))
    }

    @Test
    fun readsALightOnDarkCode() {
        val (luma, stride) = frame(inverted = true)
        assertEquals(PAYLOAD, decodeQr(luma, stride, size, size))
    }

    @Test
    fun findsNothingInABlankFrame() {
        assertNull(decodeQr(ByteArray(size * size) { -1 }, size, size, size))
    }
}
