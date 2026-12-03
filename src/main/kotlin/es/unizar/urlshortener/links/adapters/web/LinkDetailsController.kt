package es.unizar.urlshortener.links.adapters.web

import es.unizar.urlshortener.links.application.GetShortUrl
import org.springframework.http.CacheControl
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RestController
import java.security.MessageDigest

data class LinkDetailsResponse(
    val hash: String,
    val target: String,
    val active: Boolean,
)

/** Revalidation applies to metadata only; every redirect still records its own click. */
@RestController
class LinkDetailsController(
    private val getShortUrl: GetShortUrl,
) {
    @GetMapping("/api/link/{hash}")
    fun details(
        @PathVariable hash: String,
    ): ResponseEntity<LinkDetailsResponse> {
        val link = getShortUrl.find(hash)
        val body = LinkDetailsResponse(link.hash, link.target, link.active)
        val representation = "${link.hash}\n${link.target}\n${link.active}"
        val etag = MessageDigest.getInstance("SHA-256").digest(representation.toByteArray()).joinToString("") { "%02x".format(it) }
        return ResponseEntity
            .ok()
            .cacheControl(CacheControl.noCache())
            .eTag(etag)
            .body(body)
    }
}
