
package es.unizar.urlshortener.links

import com.google.zxing.BarcodeFormat
import com.google.zxing.MultiFormatWriter
import com.google.zxing.client.j2se.MatrixToImageWriter
import es.unizar.urlshortener.links.application.QrGenerationRejectedException
import es.unizar.urlshortener.links.application.QrRenderer
import java.io.ByteArrayOutputStream
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit

class BlockingQrRenderer(
    private val executor: Executor,
) : QrRenderer {
    @Volatile
    private var started = CountDownLatch(0)

    @Volatile
    private var release = CountDownLatch(0)

    val workerNames = CopyOnWriteArrayList<String>()

    fun arm(expectedWorkers: Int) {
        workerNames.clear()
        started = CountDownLatch(expectedWorkers)
        release = CountDownLatch(1)
    }

    fun awaitStarted(
        timeout: Long,
        unit: TimeUnit,
    ): Boolean = started.await(timeout, unit)

    fun release() {
        release.countDown()
    }

    override fun render(content: String): CompletableFuture<ByteArray> =
        try {
            CompletableFuture.supplyAsync(
                {
                    workerNames.add(Thread.currentThread().name)
                    started.countDown()

                    check(release.await(15, TimeUnit.SECONDS)) {
                        "Test barrier was not released"
                    }

                    createPng(content)
                },
                executor,
            )
        } catch (ex: RejectedExecutionException) {
            throw QrGenerationRejectedException(ex)
        }

    private fun createPng(content: String): ByteArray {
        val matrix =
            MultiFormatWriter().encode(
                content,
                BarcodeFormat.QR_CODE,
                256,
                256,
            )

        return ByteArrayOutputStream().use { output ->
            MatrixToImageWriter.writeToStream(matrix, "PNG", output)
            output.toByteArray()
        }
    }
}
