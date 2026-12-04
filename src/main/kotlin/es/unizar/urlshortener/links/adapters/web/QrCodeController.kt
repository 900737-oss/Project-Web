package es.unizar.urlshortener.links.adapters.web

import es.unizar.urlshortener.links.application.GenerateQrCode
import es.unizar.urlshortener.links.application.LinkGoneException
import es.unizar.urlshortener.links.application.LinkNotFoundException
import es.unizar.urlshortener.links.application.QrEncodingException
import es.unizar.urlshortener.links.application.QrGenerationRejectedException
import jakarta.servlet.http.HttpServletRequest
import org.springframework.beans.factory.annotation.Value
import org.springframework.http.CacheControl
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ProblemDetail
import org.springframework.http.ResponseEntity
import org.springframework.web.HttpMediaTypeNotAcceptableException
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RestController
import java.net.URI
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionException
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

@RestController
class QrCodeController(
    private val generateQrCode: GenerateQrCode,
    private val publicShortUrlBuilder: PublicShortUrlBuilder,
    @Value("\${urlshortener.qr.timeout-ms:3000}")
    private val timeoutMillis: Long,
) {
    @GetMapping(
        path = ["/api/link/{hash}/qr"],
        produces = [MediaType.IMAGE_PNG_VALUE],
    )
    fun qr(
        @PathVariable hash: String,
        request: HttpServletRequest,
    ): CompletableFuture<ResponseEntity<ByteArray>> {
        assertPngAcceptable(request.getHeader(HttpHeaders.ACCEPT))

        val publicUrl = publicShortUrlBuilder.build(hash).toString()

        return generateQrCode
            .generate(hash, publicUrl)
            .orTimeout(timeoutMillis, TimeUnit.MILLISECONDS)
            .thenApply { png ->
                ResponseEntity
                    .ok()
                    .contentType(MediaType.IMAGE_PNG)
                    .cacheControl(CacheControl.noStore())
                    .varyBy(HttpHeaders.ACCEPT)
                    .body(png)
            }
    }

    @ExceptionHandler(LinkNotFoundException::class)
    fun notFound(
        ex: LinkNotFoundException,
        request: HttpServletRequest,
    ): ResponseEntity<ProblemDetail> =
        problem(
            HttpStatus.NOT_FOUND,
            "Link Not Found",
            ex.message ?: "The shortened URL does not exist",
            request,
        )

    @ExceptionHandler(LinkGoneException::class)
    fun gone(
        ex: LinkGoneException,
        request: HttpServletRequest,
    ): ResponseEntity<ProblemDetail> =
        problem(
            HttpStatus.GONE,
            "Link Gone",
            ex.message ?: "The shortened URL is no longer available",
            request,
        )

    @ExceptionHandler(QrGenerationRejectedException::class)
    fun rejected(request: HttpServletRequest): ResponseEntity<ProblemDetail> =
        problem(
            HttpStatus.SERVICE_UNAVAILABLE,
            "QR Generation Unavailable",
            "The QR generation capacity is exhausted",
            request,
        )

    @ExceptionHandler(
        CompletionException::class,
        ExecutionException::class,
        TimeoutException::class,
        QrEncodingException::class,
    )
    fun asynchronousFailure(
        exception: Exception,
        request: HttpServletRequest,
    ): ResponseEntity<ProblemDetail> {
        val cause = unwrapAsyncException(exception)

        return when (cause) {
            is TimeoutException ->
                qrProblemResponse(
                    status = HttpStatus.GATEWAY_TIMEOUT,
                    title = "QR Generation Timeout",
                    detail = "QR generation did not finish within the allowed time.",
                    request = request,
                )

            is QrEncodingException ->
                qrProblemResponse(
                    status = HttpStatus.INTERNAL_SERVER_ERROR,
                    title = "QR Generation Failed",
                    detail = "The QR code could not be generated.",
                    request = request,
                )

            else ->
                qrProblemResponse(
                    status = HttpStatus.INTERNAL_SERVER_ERROR,
                    title = "QR Generation Failed",
                    detail = "An unexpected error occurred while generating the QR code.",
                    request = request,
                )
        }
    }

    private fun qrProblemResponse(
        status: HttpStatus,
        title: String,
        detail: String,
        request: HttpServletRequest,
    ): ResponseEntity<ProblemDetail> {
        val problem =
            ProblemDetail.forStatusAndDetail(status, detail).apply {
                type = URI.create("about:blank")
                this.title = title
                instance = URI.create(request.requestURI)
            }

        return ResponseEntity
            .status(status)
            .contentType(MediaType.APPLICATION_PROBLEM_JSON)
            .body(problem)
    }

    private fun unwrapAsyncException(exception: Throwable): Throwable {
        var current = exception

        while (
            (current is CompletionException || current is ExecutionException) &&
            current.cause != null
        ) {
            current = requireNotNull(current.cause)
        }

        return current
    }

    private fun problem(
        status: HttpStatus,
        title: String,
        detail: String,
        request: HttpServletRequest,
    ): ResponseEntity<ProblemDetail> {
        val body = ProblemDetail.forStatusAndDetail(status, detail)
        body.type =
            URI.create(
                "https://api.urlshortener.unizar.es/problems/qr-${status.value()}",
            )
        body.title = title
        body.instance = URI.create(request.requestURI)

        return ResponseEntity
            .status(status)
            .contentType(MediaType.APPLICATION_PROBLEM_JSON)
            .body(body)
    }

    private fun rootCause(exception: Throwable): Throwable {
        var current = exception
        while (current.cause != null && current.cause !== current) {
            current = current.cause!!
        }
        return current
    }

    private fun assertPngAcceptable(acceptHeader: String?) {
        if (acceptHeader.isNullOrBlank()) return

        val matching =
            MediaType
                .parseMediaTypes(acceptHeader)
                .filter { it.isCompatibleWith(MediaType.IMAGE_PNG) }

        val bestSpecificity =
            matching.maxOfOrNull { specificity(it) }
                ?: throw HttpMediaTypeNotAcceptableException(listOf(MediaType.IMAGE_PNG))

        val quality =
            matching
                .filter { specificity(it) == bestSpecificity }
                .maxOf { it.qualityValue }

        if (quality <= 0.0) {
            throw HttpMediaTypeNotAcceptableException(listOf(MediaType.IMAGE_PNG))
        }
    }

    private fun specificity(mediaType: MediaType): Int =
        when {
            mediaType.isWildcardType -> 0
            mediaType.isWildcardSubtype -> 1
            else -> 2
        }
}
