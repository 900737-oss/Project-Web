
package es.unizar.urlshortener.links

import es.unizar.urlshortener.links.application.RedirectCache
import es.unizar.urlshortener.links.application.ShortUrlStore
import es.unizar.urlshortener.links.domain.ShortUrl
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.context.annotation.Primary
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.MvcResult
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import java.time.Instant
import java.util.UUID

@SpringBootTest(
    properties = [
        "urlshortener.public-base-url=http://localhost:8080",
    ],
)
@AutoConfigureMockMvc
@Import(
    QrExpirationClockConfiguration::class,
    QrCodeHttpTestConfiguration::class,
)
class QrCodeExpirationTests {
    @Autowired
    private lateinit var mockMvc: MockMvc

    @Autowired
    private lateinit var shortUrlStore: ShortUrlStore

    @Autowired
    private lateinit var redirectCache: RedirectCache

    @Autowired
    private lateinit var clock: MutableClock

    @Autowired
    private lateinit var rendererProbe: RecordingQrRenderer

    private val expiration =
        Instant.parse("2026-12-04T12:00:00Z")

    @BeforeEach
    fun resetTestState() {
        clock.setInstant(expiration.minusNanos(1))
        rendererProbe.reset()
    }

    @Test
    fun `QR is available immediately before expiration and gone at and after expiration`() {
        val hash = insertLink()

        // Immediately before expiration: QR must be generated.
        clock.setInstant(expiration.minusNanos(1))

        val before = performQr(hash)

        assertEquals(200, before.response.status)

        assertEquals(
            "http://localhost:8080/$hash",
            decodeQr(before.response.contentAsByteArray),
        )

        assertEquals(1, rendererProbe.invocationCount)

        // Exactly at expiration: QR must return 410.
        clock.setInstant(expiration)

        val at = performQr(hash)

        assertProblemGone(at)

        assertEquals(
            1,
            rendererProbe.invocationCount,
            "Renderer must not run for an expired link",
        )

        // Immediately after expiration: QR must still return 410.
        clock.setInstant(expiration.plusNanos(1))

        val after = performQr(hash)

        assertProblemGone(after)

        assertEquals(
            1,
            rendererProbe.invocationCount,
            "Expired links must never reach the renderer",
        )
    }

    @Test
    fun `redirect follows the same expiration boundary and bypasses cache`() {
        val hash = insertLink()

        clock.setInstant(expiration.minusNanos(1))

        mockMvc
            .perform(get("/$hash"))
            .andExpect(status().isTemporaryRedirect)

        assertTrue(
            redirectCache.findTarget(hash).isEmpty,
            "Expiring links must not enter the redirect cache",
        )

        clock.setInstant(expiration)

        mockMvc
            .perform(get("/$hash"))
            .andExpect(status().isGone)

        assertTrue(
            redirectCache.findTarget(hash).isEmpty,
        )
    }

    private fun insertLink(): String {
        val hash = UUID.randomUUID().toString().replace("-", "")

        shortUrlStore.insert(
            ShortUrl(
                hash = hash,
                target = "https://example.com/$hash",
                expiresAt = expiration,
            ),
        )

        redirectCache.evict(hash)

        return hash
    }

    private fun performQr(hash: String): MvcResult {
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

    private fun assertProblemGone(result: MvcResult) {
        assertEquals(410, result.response.status)

        val contentType =
            requireNotNull(result.response.contentType)

        assertTrue(
            MediaType
                .parseMediaType(contentType)
                .isCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON),
            "Expected Problem Detail for expired link",
        )
    }
}

@TestConfiguration(proxyBeanMethods = false)
internal class QrExpirationClockConfiguration {
    @Bean
    @Primary
    fun qrExpirationClock(): MutableClock =
        MutableClock(
            Instant.parse("2026-12-04T12:00:00Z"),
        )
}
