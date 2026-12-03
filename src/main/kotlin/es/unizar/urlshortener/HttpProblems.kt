package es.unizar.urlshortener

import org.jmolecules.architecture.hexagonal.PrimaryAdapter
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.HttpStatusCode
import org.springframework.http.MediaType
import org.springframework.http.ProblemDetail
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.RestControllerAdvice
import org.springframework.web.context.request.ServletWebRequest
import org.springframework.web.context.request.WebRequest
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler
import java.net.URI

/** HTTP infrastructure shared by adapters; it owns no module data or use cases. */
fun problemResponse(
    status: HttpStatusCode,
    detail: String,
    instance: String,
    headers: HttpHeaders = HttpHeaders(),
): ResponseEntity<ProblemDetail> {
    val problem = ProblemDetail.forStatusAndDetail(status, detail)
    problem.type = URI.create("urn:urlshortener:problem:http-${status.value()}")
    problem.title = HttpStatus.resolve(status.value())?.reasonPhrase ?: "HTTP Error"
    problem.instance = URI.create(instance)
    return ResponseEntity
        .status(status)
        .headers(headers)
        .contentType(MediaType.APPLICATION_PROBLEM_JSON)
        .body(problem)
}

@PrimaryAdapter
@RestControllerAdvice
class HttpProblems : ResponseEntityExceptionHandler() {
    override fun handleExceptionInternal(
        ex: Exception,
        body: Any?,
        headers: HttpHeaders,
        statusCode: HttpStatusCode,
        request: WebRequest,
    ): ResponseEntity<Any>? {
        val detail = (body as? ProblemDetail)?.detail ?: HttpStatus.resolve(statusCode.value())?.reasonPhrase ?: "Request failed"
        val response = problemResponse(statusCode, detail, (request as ServletWebRequest).request.requestURI, headers)
        return ResponseEntity.status(statusCode).headers(response.headers).body(response.body)
    }

    @ExceptionHandler(Exception::class)
    fun unexpected(
        ex: Exception,
        request: ServletWebRequest,
    ): ResponseEntity<ProblemDetail> {
        logger.error("Unhandled request failure", ex)
        return problemResponse(HttpStatus.INTERNAL_SERVER_ERROR, "An unexpected error occurred", request.request.requestURI)
    }
}
