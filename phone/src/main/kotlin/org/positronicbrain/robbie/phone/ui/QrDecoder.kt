package org.positronicbrain.robbie.phone.ui

import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.ReaderException
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader

private val HINTS = mapOf(DecodeHintType.TRY_HARDER to true, DecodeHintType.CHARACTER_SET to "UTF-8")

/**
 * The text of the QR code in one camera frame, or null. [luma] is the frame's brightness plane,
 * whose rows are [rowStride] bytes long and may be padded past [width].
 */
internal fun decodeQr(luma: ByteArray, rowStride: Int, width: Int, height: Int): String? {
    val frame = PlanarYUVLuminanceSource(luma, rowStride, height, 0, 0, width, height, false)
    // A dark-mode screen may show the code light on dark.
    return listOf(frame, frame.invert()).firstNotNullOfOrNull { source ->
        try {
            QRCodeReader().decode(BinaryBitmap(HybridBinarizer(source)), HINTS).text
        } catch (_: ReaderException) {
            null
        }
    }
}
