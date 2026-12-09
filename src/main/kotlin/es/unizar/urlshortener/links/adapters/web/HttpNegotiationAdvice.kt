package es.unizar.urlshortener.links.adapters.web

import jakarta.servlet.http.HttpServletRequest
import org.springframework.core.Ordered
import org.springframework.core.annotation.Order
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ProblemDetail
import org.springframework.http.ResponseEntity
import org.springframework.web.HttpMediaTypeNotAcceptableException
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.RestControllerAdvice
import java.net.URI

@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
class HttpNegotiationAdvice {
    @ExceptionHandler(HttpMediaTypeNotAcceptableException::class)
    fun notAcceptable(request: HttpServletRequest): ResponseEntity<ProblemDetail> {
        val status = HttpStatus.NOT_ACCEPTABLE

        val problem =
            ProblemDetail
                .forStatusAndDetail(
                    status,
                    "The requested response media type is not supported.",
                ).apply {
                    type =
                        URI.create(
                            "https://api.urlshortener.unizar.es/problems/not-acceptable",
                        )
                    title = "Not Acceptable"
                    instance = URI.create(request.requestURI)
                }

        return ResponseEntity
            .status(status)
            .contentType(MediaType.APPLICATION_PROBLEM_JSON)
            .body(problem)
    }
}
