
package es.unizar.urlshortener.links

import es.unizar.urlshortener.links.application.RedirectCache
import es.unizar.urlshortener.links.application.ShortUrlStore
import es.unizar.urlshortener.links.domain.ShortUrl
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.get
import java.time.Instant
import java.util.UUID

@SpringBootTest
@AutoConfigureMockMvc
class LinkExpirationTests {
    @Autowired
    private lateinit var mockMvc: MockMvc

    @Autowired
    private lateinit var store: ShortUrlStore

    @Autowired
    private lateinit var redirectCache: RedirectCache

    @Test
    fun `expired link returns gone and is not cached`() {
        val hash = persistLink(Instant.now().minusSeconds(60))

        mockMvc.get("/$hash").andExpect {
            status { isGone() }
        }

        assertTrue(redirectCache.findTarget(hash).isEmpty)
    }

    @Test
    fun `future expiring link redirects without being cached`() {
        val hash = persistLink(Instant.now().plusSeconds(3600))

        mockMvc.get("/$hash").andExpect {
            status { isTemporaryRedirect() }
        }

        assertTrue(redirectCache.findTarget(hash).isEmpty)
    }

    @Test
    fun `link without expiration continues to redirect and can be cached`() {
        val hash = persistLink(null)

        mockMvc.get("/$hash").andExpect {
            status { isTemporaryRedirect() }
        }

        assertTrue(redirectCache.findTarget(hash).isPresent)
    }

    private fun persistLink(expiresAt: Instant?): String {
        val hash = UUID.randomUUID().toString().replace("-", "")

        store.insert(
            ShortUrl(
                hash = hash,
                target = "https://example.com/$hash",
                expiresAt = expiresAt,
            ),
        )

        redirectCache.evict(hash)

        return hash
    }
}
