package es.unizar.urlshortener.links

import com.google.zxing.BinaryBitmap
import com.google.zxing.client.j2se.BufferedImageLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import es.unizar.urlshortener.links.adapters.qr.ZxingQrRenderer
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor
import java.io.ByteArrayInputStream
import java.util.concurrent.TimeUnit
import javax.imageio.ImageIO

class QrCodeRendererTests {
    @Test
    fun `generated PNG decodes to the original text`() {
        val executor = createExecutor()
        try {
            val renderer = ZxingQrRenderer(executor)
            val expected = "http://localhost:8080/ABC123"

            val png = renderer.render(expected).get(5, TimeUnit.SECONDS)

            val image = ImageIO.read(ByteArrayInputStream(png))
            val bitmap =
                BinaryBitmap(
                    HybridBinarizer(
                        BufferedImageLuminanceSource(image),
                    ),
                )

            val decoded = QRCodeReader().decode(bitmap).text

            assertEquals(256, image.width)
            assertEquals(256, image.height)
            assertEquals(expected, decoded)
        } finally {
            executor.shutdown()
        }
    }

    private fun createExecutor() =
        ThreadPoolTaskExecutor().apply {
            corePoolSize = 1
            maxPoolSize = 1
            setQueueCapacity(1)
            initialize()
        }
}
