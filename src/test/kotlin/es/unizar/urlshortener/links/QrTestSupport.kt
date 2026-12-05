package es.unizar.urlshortener.links

import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.ReaderException
import com.google.zxing.client.j2se.BufferedImageLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import java.io.ByteArrayInputStream
import javax.imageio.ImageIO

internal fun decodeQr(png: ByteArray): String {
    require(png.isNotEmpty()) { "PNG is empty" }

    val image =
        requireNotNull(ImageIO.read(ByteArrayInputStream(png))) {
            "Response is not a valid image"
        }

    fun decode(hints: Map<DecodeHintType, Any>): String {
        val source = BufferedImageLuminanceSource(image)
        val bitmap = BinaryBitmap(HybridBinarizer(source))
        return QRCodeReader().decode(bitmap, hints).text
    }

    return try {
        decode(mapOf(DecodeHintType.PURE_BARCODE to true))
    } catch (firstFailure: ReaderException) {
        try {
            decode(mapOf(DecodeHintType.TRY_HARDER to true))
        } catch (secondFailure: ReaderException) {
            secondFailure.addSuppressed(firstFailure)
            throw secondFailure
        }
    }
}
