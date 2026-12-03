package es.unizar.urlshortener.links.adapters.web

import es.unizar.urlshortener.links.application.InvalidUrlException
import es.unizar.urlshortener.links.application.LinkGoneException
import es.unizar.urlshortener.links.application.LinkNotFoundException
import es.unizar.urlshortener.problemResponse
import jakarta.servlet.http.HttpServletRequest
import org.springframework.core.annotation.Order
import org.springframework.http.HttpStatus
import org.springframework.http.ProblemDetail
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.RestControllerAdvice

@Order(0)
@RestControllerAdvice(basePackageClasses = [LinkController::class])
class LinkHttpErrors {
    @ExceptionHandler(InvalidUrlException::class)
    fun invalidUrl(
        ex: InvalidUrlException,
        request: HttpServletRequest,
    ): ResponseEntity<ProblemDetail> = problemResponse(HttpStatus.BAD_REQUEST, ex.message ?: "Invalid URL", request.requestURI)

    @ExceptionHandler(LinkNotFoundException::class)
    fun notFound(
        ex: LinkNotFoundException,
        request: HttpServletRequest,
    ): ResponseEntity<ProblemDetail> = problemResponse(HttpStatus.NOT_FOUND, ex.message ?: "Not found", request.requestURI)

    @ExceptionHandler(LinkGoneException::class)
    fun gone(
        ex: LinkGoneException,
        request: HttpServletRequest,
    ): ResponseEntity<ProblemDetail> = problemResponse(HttpStatus.GONE, ex.message ?: "Link deactivated", request.requestURI)
}
