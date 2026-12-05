package es.unizar.urlshortener.links

import es.unizar.urlshortener.links.adapters.web.PublicShortUrlBuilder
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import java.net.URI

class PublicShortUrlBuilderTests {
    @Test
    fun `build uses configured public origin`() {
        val builder = PublicShortUrlBuilder("https://short.example")

        val result = builder.build("ABC123")

        assertEquals(
            URI.create("https://short.example/ABC123"),
            result,
        )
    }

    @Test
    fun `build supports a public base path and trailing slash`() {
        val builder = PublicShortUrlBuilder("https://short.example/short/")

        val result = builder.build("ABC123")

        assertEquals(
            URI.create("https://short.example/short/ABC123"),
            result,
        )
    }

    @Test
    fun `invalid public origin is rejected`() {
        assertThrows(IllegalArgumentException::class.java) {
            PublicShortUrlBuilder("not-a-valid-public-origin")
        }
    }

    @Test
    fun `public origin cannot contain a query`() {
        assertThrows(IllegalArgumentException::class.java) {
            PublicShortUrlBuilder("https://short.example?host=internal")
        }
    }
}
