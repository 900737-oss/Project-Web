package es.unizar.urlshortener.links

import com.google.zxing.BinaryBitmap
import com.google.zxing.WriterException
import com.google.zxing.client.j2se.BufferedImageLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import es.unizar.urlshortener.links.adapters.qr.ZxingQrRenderer
import es.unizar.urlshortener.links.application.QrEncodingException
import es.unizar.urlshortener.links.application.QrGenerationRejectedException
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor
import java.io.ByteArrayInputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutionException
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

    @Test
    fun `payload exceeding QR capacity returns encoding exception`() {
        val executor = createExecutor()

        try {
            val renderer = ZxingQrRenderer(executor)

            val oversizedContent = "X".repeat(10_000)

            val exception =
                assertThrows(ExecutionException::class.java) {
                    renderer
                        .render(oversizedContent)
                        .get(5, TimeUnit.SECONDS)
                }

            assertTrue(
                exception.cause is QrEncodingException,
                "ZXing failures must be wrapped as QrEncodingException",
            )

            assertTrue(
                exception.cause?.cause is WriterException,
                "The original ZXing WriterException must be preserved",
            )
        } finally {
            executor.shutdown()
        }
    }

    @Test
    fun `empty payload returns encoding exception`() {
        val executor = createExecutor()

        try {
            val renderer = ZxingQrRenderer(executor)

            val exception =
                assertThrows(ExecutionException::class.java) {
                    renderer
                        .render("")
                        .get(5, TimeUnit.SECONDS)
                }

            assertTrue(
                exception.cause is QrEncodingException,
            )

            assertTrue(
                exception.cause?.cause is IllegalArgumentException,
            )
        } finally {
            executor.shutdown()
        }
    }

    @Test
    fun `renderer rejects work when executor is saturated`() {
        val executor = createExecutor()
        val workerStarted = CountDownLatch(1)
        val releaseWorker = CountDownLatch(1)

        try {
            saturateExecutor(executor, workerStarted, releaseWorker)
            assertEquals(1, executor.threadPoolExecutor.queue.size)

            val renderer = ZxingQrRenderer(executor)
            assertThrows(QrGenerationRejectedException::class.java) {
                renderer.render("http://localhost:8080/ABC123")
            }
        } finally {
            releaseWorker.countDown()
            executor.shutdown()
        }
    }

    private fun saturateExecutor(
        executor: ThreadPoolTaskExecutor,
        workerStarted: CountDownLatch,
        releaseWorker: CountDownLatch,
    ) {
        executor.execute {
            workerStarted.countDown()
            check(releaseWorker.await(5, TimeUnit.SECONDS)) { "Test worker was not released" }
        }
        assertTrue(workerStarted.await(2, TimeUnit.SECONDS), "Executor worker did not start")
        executor.execute { /* Intentionally empty */ }
    }

    private fun createExecutor() =
        ThreadPoolTaskExecutor().apply {
            corePoolSize = 1
            maxPoolSize = 1
            setQueueCapacity(1)
            initialize()
        }
}
