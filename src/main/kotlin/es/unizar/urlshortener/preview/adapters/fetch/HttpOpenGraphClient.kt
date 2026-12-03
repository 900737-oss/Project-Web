package es.unizar.urlshortener.preview.adapters.fetch

import es.unizar.urlshortener.preview.application.OpenGraphClient
import es.unizar.urlshortener.preview.application.OpenGraphFetchException
import es.unizar.urlshortener.preview.application.OpenGraphMetadata
import es.unizar.urlshortener.preview.application.OpenGraphParser
import io.github.resilience4j.circuitbreaker.CallNotPermittedException
import io.github.resilience4j.circuitbreaker.CircuitBreaker
import org.springframework.stereotype.Component
import java.io.IOException
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.net.http.HttpTimeoutException
import java.time.Duration
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

@Component
class HttpOpenGraphClient(
    private val parser: OpenGraphParser,
    private val circuitBreaker: CircuitBreaker,
) : OpenGraphClient {
    private val http =
        HttpClient
            .newBuilder()
            .followRedirects(HttpClient.Redirect.NORMAL)
            .connectTimeout(CONNECT_TIMEOUT)
            .build()

    override fun fetch(target: String): OpenGraphMetadata =
        try {
            circuitBreaker.executeCallable { download(target) }
        } catch (ex: CallNotPermittedException) {
            throw OpenGraphFetchException(target, ex)
        }

    private fun download(target: String): OpenGraphMetadata =
        try {
            requestMetadata(target)
        } catch (ex: OpenGraphFetchException) {
            throw ex
        } catch (ex: HttpTimeoutException) {
            throw OpenGraphFetchException(target, ex)
        } catch (ex: IOException) {
            throw OpenGraphFetchException(target, ex)
        } catch (ex: InterruptedException) {
            Thread.currentThread().interrupt()
            throw OpenGraphFetchException(target, ex)
        } catch (ex: IllegalArgumentException) {
            throw OpenGraphFetchException(target, ex)
        }

    private fun requestMetadata(target: String): OpenGraphMetadata {
        val request =
            HttpRequest
                .newBuilder(URI.create(target))
                .timeout(READ_TIMEOUT)
                .GET()
                .build()
        val pending = http.sendAsync(request) { LimitedBodySubscriber(target, MAX_BODY_BYTES) }
        val response = awaitCompleteBody(pending)
        if (response.statusCode() >= 400) throw OpenGraphFetchException(target)
        return parser.parse(response.body().toString(Charsets.UTF_8))
    }

    private fun awaitCompleteBody(pending: CompletableFuture<HttpResponse<ByteArray>>): HttpResponse<ByteArray> {
        try {
            // Unlike an InputStream handler, this future completes only after the entire body.
            return pending.get(READ_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS)
        } catch (ex: TimeoutException) {
            throw HttpTimeoutException("The complete download exceeded $READ_TIMEOUT").apply { initCause(ex) }
        } catch (ex: ExecutionException) {
            throw downloadFailure(ex)
        } finally {
            if (!pending.isDone) pending.cancel(true)
        }
    }

    private fun downloadFailure(ex: ExecutionException): Exception =
        when (val cause = ex.cause) {
            is OpenGraphFetchException -> cause
            is HttpTimeoutException -> cause
            else -> IOException("Download failed", ex)
        }

    private companion object {
        val CONNECT_TIMEOUT: Duration = Duration.ofSeconds(2)
        val READ_TIMEOUT: Duration = Duration.ofSeconds(2)
        const val MAX_BODY_BYTES: Int = 1_000_000
    }
}
