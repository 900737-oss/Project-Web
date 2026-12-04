package es.unizar.urlshortener.links

import com.google.zxing.BinaryBitmap
import com.google.zxing.client.j2se.BufferedImageLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import java.io.ByteArrayInputStream
import javax.imageio.ImageIO

internal fun decodeQr(png: ByteArray): String {
    require(png.isNotEmpty()) { "QR response is empty" }

    val image =
        requireNotNull(ImageIO.read(ByteArrayInputStream(png))) {
            "Response is not a valid image"
        }

    val bitmap =
        BinaryBitmap(
            HybridBinarizer(BufferedImageLuminanceSource(image)),
        )

    return QRCodeReader().decode(bitmap).text
}
