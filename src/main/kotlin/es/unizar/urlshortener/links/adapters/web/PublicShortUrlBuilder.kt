package es.unizar.urlshortener.links.adapters.web

import org.springframework.stereotype.Component
import org.springframework.web.servlet.support.ServletUriComponentsBuilder
import java.net.URI

@Component
class PublicShortUrlBuilder {
    fun build(hash: String): URI =
        ServletUriComponentsBuilder
            .fromCurrentContextPath()
            .path("/{hash}")
            .buildAndExpand(hash)
            .toUri()
}
