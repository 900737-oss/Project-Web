
package es.unizar.urlshortener.links

import es.unizar.urlshortener.links.application.RedirectCache
import es.unizar.urlshortener.links.application.ShortUrlStore
import es.unizar.urlshortener.links.domain.ShortUrl
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import java.time.Instant
import java.util.UUID

@SpringBootTest
@AutoConfigureMockMvc
class QrCodeExpirationTests {
    @Autowired
    private lateinit var mockMvc: MockMvc

    @Autowired
    private lateinit var shortUrlStore: ShortUrlStore

    @Autowired
    private lateinit var redirectCache: RedirectCache

    @Test
    fun `expired link returns 410 for QR and redirect`() {
        val hash =
            insertLink(
                expiresAt = Instant.now().minusSeconds(60),
            )

        val qr = performQr(hash)

        assertProblemGone(qr.response.status, qr.response.contentType)

        mockMvc
            .perform(get("/$hash"))
            .andExpect(status().isGone)

        assertTrue(redirectCache.findTarget(hash).isEmpty)
    }

    @Test
    fun `future expiring link remains available and is not cached`() {
        val hash =
            insertLink(
                expiresAt = Instant.now().plusSeconds(3600),
            )

        val qr = performQr(hash)

        org.junit.jupiter.api.Assertions.assertEquals(
            200,
            qr.response.status,
        )
        org.junit.jupiter.api.Assertions.assertTrue(
            MediaType
                .parseMediaType(
                    requireNotNull(qr.response.contentType),
                ).isCompatibleWith(MediaType.IMAGE_PNG),
        )
        assertTrue(qr.response.contentAsByteArray.isNotEmpty())

        mockMvc
            .perform(get("/$hash"))
            .andExpect(status().isTemporaryRedirect)

        // Los enlaces con expiración nunca deben entrar en la caché.
        assertTrue(redirectCache.findTarget(hash).isEmpty)
    }

    private fun insertLink(expiresAt: Instant): String {
        val hash = UUID.randomUUID().toString().replace("-", "")

        shortUrlStore.insert(
            ShortUrl(
                hash = hash,
                target = "https://example.com/$hash",
                expiresAt = expiresAt,
            ),
        )

        redirectCache.evict(hash)
        return hash
    }

    private fun performQr(hash: String): org.springframework.test.web.servlet.MvcResult {
        val initial =
            mockMvc
                .perform(
                    get("/api/link/$hash/qr")
                        .accept(MediaType.IMAGE_PNG),
                ).andReturn()

        return if (initial.request.isAsyncStarted) {
            mockMvc.perform(asyncDispatch(initial)).andReturn()
        } else {
            initial
        }
    }

    private fun assertProblemGone(
        status: Int,
        contentType: String?,
    ) {
        org.junit.jupiter.api.Assertions
            .assertEquals(410, status)
        org.junit.jupiter.api.Assertions.assertTrue(
            MediaType
                .parseMediaType(requireNotNull(contentType))
                .isCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON),
        )
    }
}
