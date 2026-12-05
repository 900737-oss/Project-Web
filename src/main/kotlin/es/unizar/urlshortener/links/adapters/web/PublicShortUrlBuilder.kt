
package es.unizar.urlshortener.links.adapters.web

import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Component
import org.springframework.web.util.UriComponentsBuilder
import java.net.URI

@Component
class PublicShortUrlBuilder(
    @Value("\${urlshortener.public-base-url}")
    publicBaseUrl: String,
) {
    private val baseUri: URI =
        URI.create(publicBaseUrl.trim().trimEnd('/')).also { uri ->
            require(
                uri.isAbsolute &&
                    (
                        uri.scheme.equals("http", ignoreCase = true) ||
                            uri.scheme.equals("https", ignoreCase = true)
                    ) &&
                    !uri.host.isNullOrBlank(),
            ) {
                "urlshortener.public-base-url must be an absolute HTTP(S) URL"
            }

            require(uri.rawQuery == null && uri.rawFragment == null) {
                "urlshortener.public-base-url must not contain a query or fragment"
            }
        }

    fun build(hash: String): URI =
        UriComponentsBuilder
            .fromUri(baseUri)
            .pathSegment(hash)
            .build()
            .toUri()
}
