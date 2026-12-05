package es.unizar.urlshortener.links.adapters.qr

import com.google.zxing.BarcodeFormat
import com.google.zxing.MultiFormatWriter
import com.google.zxing.WriterException
import com.google.zxing.client.j2se.MatrixToImageWriter
import es.unizar.urlshortener.links.application.QrEncodingException
import es.unizar.urlshortener.links.application.QrGenerationRejectedException
import es.unizar.urlshortener.links.application.QrRenderer
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.core.task.TaskRejectedException
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor
import org.springframework.stereotype.Component
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.concurrent.CompletableFuture
import java.util.concurrent.RejectedExecutionException
import java.util.function.Supplier

@Component
class ZxingQrRenderer(
    @Qualifier("qrExecutor")
    private val executor: ThreadPoolTaskExecutor,
) : QrRenderer {
    override fun render(content: String): CompletableFuture<ByteArray> =
        try {
            CompletableFuture.supplyAsync(
                Supplier { encode(content) },
                executor,
            )
        } catch (ex: TaskRejectedException) {
            throw QrGenerationRejectedException(ex)
        } catch (ex: RejectedExecutionException) {
            throw QrGenerationRejectedException(ex)
        }

    private fun encode(content: String): ByteArray =
        runCatching {
            val matrix =
                MultiFormatWriter().encode(
                    content,
                    BarcodeFormat.QR_CODE,
                    QR_SIZE,
                    QR_SIZE,
                )

            ByteArrayOutputStream().use { output ->
                MatrixToImageWriter.writeToStream(matrix, "PNG", output)
                output.toByteArray()
            }
        }.getOrElse { ex ->
            when (ex) {
                is WriterException, is IOException, is IllegalArgumentException ->
                    throw QrEncodingException(ex)
                else -> throw ex
            }
        }

    private companion object {
        const val QR_SIZE = 256
    }
}
