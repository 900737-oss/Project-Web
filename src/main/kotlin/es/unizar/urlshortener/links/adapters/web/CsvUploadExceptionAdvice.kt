package es.unizar.urlshortener.links.adapters.web

import es.unizar.urlshortener.links.application.CsvFormatException
import jakarta.servlet.http.HttpServletRequest
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ProblemDetail
import org.springframework.http.ResponseEntity
import org.springframework.web.HttpMediaTypeNotSupportedException
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.RestControllerAdvice
import org.springframework.web.multipart.MaxUploadSizeExceededException
import org.springframework.web.multipart.MultipartException
import org.springframework.web.multipart.support.MissingServletRequestPartException
import java.net.URI

@RestControllerAdvice
class CsvUploadExceptionAdvice {
    @ExceptionHandler(
        CsvFormatException::class,
        InvalidCsvMultipartRequestException::class,
        MissingServletRequestPartException::class,
        MultipartException::class,
    )
    fun badRequest(
        exception: Exception,
        request: HttpServletRequest,
    ): ResponseEntity<ProblemDetail> {
        val detail =
            when (exception) {
                is MissingServletRequestPartException ->
                    "A multipart file part named 'file' is required."

                is MultipartException ->
                    "The multipart request could not be parsed."

                else ->
                    exception.message ?: "The CSV upload request is invalid."
            }

        return problem(
            status = HttpStatus.BAD_REQUEST,
            title = "Invalid CSV Upload",
            detail = detail,
            type = "csv-invalid-request",
            request = request,
        )
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException::class)
    fun unsupportedMediaType(request: HttpServletRequest): ResponseEntity<ProblemDetail> =
        problem(
            status = HttpStatus.UNSUPPORTED_MEDIA_TYPE,
            title = "Unsupported Media Type",
            detail = "The CSV endpoint requires multipart/form-data.",
            type = "csv-unsupported-media-type",
            request = request,
        )

    @ExceptionHandler(MaxUploadSizeExceededException::class)
    fun payloadTooLarge(request: HttpServletRequest): ResponseEntity<ProblemDetail> =
        problem(
            status = HttpStatus.PAYLOAD_TOO_LARGE,
            title = "Payload Too Large",
            detail = "The uploaded CSV file exceeds the configured multipart limit.",
            type = "csv-payload-too-large",
            request = request,
        )

    private fun problem(
        status: HttpStatus,
        title: String,
        detail: String,
        type: String,
        request: HttpServletRequest,
    ): ResponseEntity<ProblemDetail> {
        val body =
            ProblemDetail
                .forStatusAndDetail(status, detail)
                .apply {
                    this.type =
                        URI.create(
                            "https://api.urlshortener.unizar.es/problems/$type",
                        )
                    this.title = title
                    instance = URI.create(request.requestURI)
                }

        return ResponseEntity
            .status(status)
            .contentType(MediaType.APPLICATION_PROBLEM_JSON)
            .body(body)
    }
}
