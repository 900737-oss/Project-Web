
package es.unizar.urlshortener.links

import com.jayway.jsonpath.JsonPath.read
import es.unizar.urlshortener.links.adapters.qr.ZxingQrRenderer
import es.unizar.urlshortener.links.application.QrRenderer
import es.unizar.urlshortener.links.application.RedirectCache
import es.unizar.urlshortener.links.application.ShortUrlStore
import es.unizar.urlshortener.links.domain.ShortUrl
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assertions.fail
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.context.annotation.Primary
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.MvcResult
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.header
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import java.net.URI
import java.time.Instant
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

@SpringBootTest(
    properties = [
        "urlshortener.admin.token=test-admin-token",
        "urlshortener.public-base-url=http://localhost:8080",
    ],
)
@AutoConfigureMockMvc
@Import(QrCodeHttpTestConfiguration::class)
class QrCodeHttpTests {
    @Autowired
    private lateinit var mockMvc: MockMvc

    @Autowired
    private lateinit var rendererProbe: RecordingQrRenderer

    @Autowired
    private lateinit var redirectCache: RedirectCache

    @Autowired
    private lateinit var shortUrlStore: ShortUrlStore

    @BeforeEach
    fun resetRendererProbe() {
        rendererProbe.reset()
    }

    @Test
    fun `PNG decodes to the Location returned by creation`() {
        val link = createLink()

        assertEquals(
            "http://localhost:8080/${link.hash}",
            link.location,
        )

        val result = performQr(link.hash)

        assertQrSuccess(result, link.location)
        assertEquals(1, rendererProbe.invocationCount)
        assertEquals(link.location, rendererProbe.lastRenderedContent)
    }

    @Test
    fun `PNG and wildcard Accept headers are supported`() {
        val link = createLink()
        val acceptHeaders =
            listOf(
                MediaType.IMAGE_PNG_VALUE,
                "image/*",
                "*/*",
                null,
            )

        acceptHeaders.forEach { acceptHeader ->
            val result = performQr(link.hash, acceptHeader)
            assertQrSuccess(result, link.location)
        }

        assertEquals(4, rendererProbe.invocationCount)
    }

    @Test
    fun `redirect remains 307 even when PNG is accepted`() {
        val link = createLink()

        mockMvc
            .perform(
                get("/${link.hash}")
                    .accept(MediaType.IMAGE_PNG),
            ).andExpect(status().isTemporaryRedirect)
            .andExpect(header().string(HttpHeaders.LOCATION, link.target))

        assertEquals(0, rendererProbe.invocationCount)
    }

    @Test
    fun `unsupported media types return Problem Detail without rendering`() {
        val link = createLink()
        val unsupportedHeaders =
            listOf(
                "image/jpeg",
                "image/png;q=0",
                "image/png;q=0, */*;q=1",
            )

        unsupportedHeaders.forEach { acceptHeader ->
            val result = performQr(link.hash, acceptHeader)
            assertProblem(
                result,
                expectedStatus = 406,
                expectedTitle = "Not Acceptable",
            )
        }

        assertEquals(0, rendererProbe.invocationCount)
    }

    @Test
    fun `accepted PNG remains available in a list of media ranges`() {
        val link = createLink()
        val result =
            performQr(
                link.hash,
                "image/jpeg;q=1.0, image/png;q=0.5",
            )

        assertQrSuccess(result, link.location)
        assertEquals(1, rendererProbe.invocationCount)
    }

    @Test
    fun `more specific PNG media range is accepted`() {
        val link = createLink()

        val result =
            performQr(
                link.hash,
                "image/*;q=0, image/png;q=1",
            )

        assertQrSuccess(result, link.location)
        assertEquals(1, rendererProbe.invocationCount)
    }

    @Test
    fun `unknown hash returns Problem Detail without rendering`() {
        val hash = "missing-${UUID.randomUUID()}"

        val result = performQr(hash)

        assertProblem(result, expectedStatus = 404, expectedTitle = "Link Not Found")
        assertEquals(0, rendererProbe.invocationCount)
    }

    @Test
    fun `deactivated link returns gone after redirect cache was warmed`() {
        val link = createLink()

        mockMvc
            .perform(get("/${link.hash}"))
            .andExpect(status().isTemporaryRedirect)

        awaitClicks(link.hash, expectedClicks = 1)
        assertTrue(redirectCache.findTarget(link.hash).isPresent)

        mockMvc
            .perform(
                post("/api/link/${link.hash}/deactivate")
                    .header("X-Admin-Token", "test-admin-token"),
            ).andExpect(status().isNoContent)

        assertTrue(redirectCache.findTarget(link.hash).isEmpty)

        val result = performQr(link.hash)
        assertProblem(result, expectedStatus = 410, expectedTitle = "Link Gone")
        assertEquals(0, rendererProbe.invocationCount)
        awaitClicks(link.hash, expectedClicks = 1)
    }

    @Test
    fun `expired link returns gone without rendering`() {
        val hash = createExpiredLink()

        val result = performQr(hash)

        assertProblem(result, expectedStatus = 410, expectedTitle = "Link Gone")
        assertEquals(0, rendererProbe.invocationCount)
    }

    @Test
    fun `QR does not register clicks but a redirect does`() {
        val link = createLink()

        awaitClicks(link.hash, expectedClicks = 0)

        val qr = performQr(link.hash)
        assertQrResponse(qr)

        awaitClicks(link.hash, expectedClicks = 0)

        mockMvc
            .perform(get("/${link.hash}"))
            .andExpect(status().isTemporaryRedirect)

        awaitClicks(link.hash, expectedClicks = 1)
    }

    @Test
    fun `media negotiation errors outside QR use a generic Problem Detail`() {
        val result =
            mockMvc
                .perform(
                    post("/api/link")
                        .accept(MediaType.IMAGE_PNG)
                        .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .param("url", "https://example.com/${UUID.randomUUID()}"),
                ).andReturn()

        assertProblem(
            result,
            expectedStatus = 406,
            expectedTitle = "Not Acceptable",
        )

        assertEquals(
            "https://api.urlshortener.unizar.es/problems/not-acceptable",
            read<String>(result.response.contentAsString, "$.type"),
        )
        assertEquals(
            "/api/link",
            URI.create(read<String>(result.response.contentAsString, "$.instance")).path,
        )

        assertEquals(0, rendererProbe.invocationCount)
    }

    private fun createLink(): CreatedLink {
        val target = "https://example.com/${UUID.randomUUID()}"

        val result =
            mockMvc
                .perform(
                    post("/api/link")
                        .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .param("url", target),
                ).andExpect(status().isCreated)
                .andReturn()

        val hash = read<String>(result.response.contentAsString, "$.hash")
        val location =
            requireNotNull(
                result.response.getHeader(HttpHeaders.LOCATION),
            )

        assertEquals(
            location,
            read<String>(result.response.contentAsString, "$.url"),
        )

        return CreatedLink(hash, location, target)
    }

    private fun createExpiredLink(): String {
        val hash = UUID.randomUUID().toString().replace("-", "")

        shortUrlStore.insert(
            ShortUrl(
                hash = hash,
                target = "https://example.com/$hash",
                expiresAt = Instant.now().minusSeconds(60),
            ),
        )

        return hash
    }

    private fun performQr(
        hash: String,
        acceptHeader: String? = MediaType.IMAGE_PNG_VALUE,
    ): MvcResult {
        val request = get("/api/link/$hash/qr")

        if (acceptHeader != null) {
            request.header(HttpHeaders.ACCEPT, acceptHeader)
        }

        val initial = mockMvc.perform(request).andReturn()

        return if (initial.request.isAsyncStarted) {
            mockMvc.perform(asyncDispatch(initial)).andReturn()
        } else {
            initial
        }
    }

    private fun assertQrSuccess(
        result: MvcResult,
        expectedContent: String,
    ) {
        assertEquals(200, result.response.status)

        val contentType = requireNotNull(result.response.contentType)
        assertTrue(
            MediaType
                .parseMediaType(contentType)
                .isCompatibleWith(MediaType.IMAGE_PNG),
        )

        assertEquals(expectedContent, decodeQr(result.response.contentAsByteArray))

        val cacheControl = result.response.getHeader(HttpHeaders.CACHE_CONTROL)
        assertTrue(cacheControl.orEmpty().contains("no-store"))

        val vary = result.response.getHeader(HttpHeaders.VARY)
        assertTrue(
            vary.orEmpty().split(",").any { it.trim().equals(HttpHeaders.ACCEPT, ignoreCase = true) },
        )
    }

    private fun assertProblem(
        result: MvcResult,
        expectedStatus: Int,
        expectedTitle: String,
    ) {
        assertEquals(expectedStatus, result.response.status)

        val contentType = requireNotNull(result.response.contentType)
        assertTrue(
            MediaType
                .parseMediaType(contentType)
                .isCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON),
        )

        val body = result.response.contentAsString
        assertEquals(expectedStatus, read<Number>(body, "$.status").toInt())
        assertEquals(expectedTitle, read<String>(body, "$.title"))
        assertTrue(read<String>(body, "$.detail").isNotBlank())
        assertTrue(read<String>(body, "$.type").isNotBlank())
        assertTrue(
            read<String>(body, "$.instance").isNotBlank(),
            "Problem Detail instance must not be blank",
        )
        assertEquals(null, result.response.getHeader(HttpHeaders.LOCATION))
    }

    private fun assertQrResponse(result: MvcResult) {
        assertEquals(200, result.response.status)

        val contentType = requireNotNull(result.response.contentType)
        assertTrue(
            MediaType
                .parseMediaType(contentType)
                .isCompatibleWith(MediaType.IMAGE_PNG),
        )

        assertTrue(result.response.contentAsByteArray.isNotEmpty())
    }

    private fun awaitClicks(
        hash: String,
        expectedClicks: Long,
    ) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        var last = "no stats response"

        while (System.nanoTime() < deadline) {
            val result = mockMvc.perform(get("/api/stats/$hash")).andReturn()
            last = "${result.response.status} ${result.response.contentAsString}"

            if (result.response.status == 200) {
                val clicks =
                    read<Number>(
                        result.response.contentAsString,
                        "$.totalClicks",
                    ).toLong()

                if (clicks == expectedClicks) {
                    return
                }
            }

            Thread.sleep(100)
        }

        fail<Unit>(
            "Stats for $hash did not reach totalClicks=$expectedClicks; last=$last",
        )
    }

    private data class CreatedLink(
        val hash: String,
        val location: String,
        val target: String,
    )
}

@TestConfiguration
class QrCodeHttpTestConfiguration {
    @Bean
    @Primary
    fun recordingQrRenderer(delegate: ZxingQrRenderer): RecordingQrRenderer = RecordingQrRenderer(delegate)
}

class RecordingQrRenderer(
    private val delegate: ZxingQrRenderer,
) : QrRenderer {
    private val invocations = AtomicInteger()
    private val renderedContents = CopyOnWriteArrayList<String>()

    val invocationCount: Int
        get() = invocations.get()

    val lastRenderedContent: String?
        get() = renderedContents.lastOrNull()

    fun reset() {
        invocations.set(0)
        renderedContents.clear()
    }

    override fun render(content: String): CompletableFuture<ByteArray> {
        invocations.incrementAndGet()
        renderedContents.add(content)
        return delegate.render(content)
    }
}
