package es.unizar.urlshortener.links

import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Import
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.MvcResult
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import java.util.UUID
import java.util.concurrent.TimeUnit

@SpringBootTest(
    properties = ["urlshortener.qr.timeout-ms=150"],
)
@AutoConfigureMockMvc
@Import(QrAsyncTestConfiguration::class)
class QrCodeTimeoutTests {
    @Autowired
    private lateinit var mockMvc: MockMvc

    @Autowired
    private lateinit var renderer: BlockingQrRenderer

    @Test
    fun `QR generation timeout returns 504 Problem Detail`() {
        val link = createLink()
        renderer.arm(expectedWorkers = 1)

        try {
            val completed = performTimedOutQrRequest(link.hash)

            assertQrProblem(
                result = completed,
                expectedStatus = 504,
                expectedTitle = "QR Generation Timeout",
            )
        } finally {
            renderer.release()
        }
    }

    private fun performTimedOutQrRequest(hash: String): MvcResult {
        val initial =
            mockMvc
                .perform(
                    get("/api/link/$hash/qr")
                        .accept(MediaType.IMAGE_PNG),
                ).andReturn()

        assertTrue(initial.request.isAsyncStarted, "QR request should be asynchronous")
        assertTrue(renderer.awaitStarted(2, TimeUnit.SECONDS), "QR worker did not start")
        assertNotNull(initial.getAsyncResult(2_000), "MVC async result was not completed within 2 seconds")

        return mockMvc.perform(asyncDispatch(initial)).andReturn()
    }

    private data class CreatedLink(
        val hash: String,
        val location: String,
    )

    private fun createLink(): CreatedLink {
        val target = "https://example.com/${UUID.randomUUID()}"

        val result =
            mockMvc
                .perform(
                    post("/api/link")
                        .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .param("url", target),
                ).andReturn()

        assertTrue(
            result.response.status == 201,
            "Short URL creation failed: ${result.response.status}",
        )

        val location =
            requireNotNull(
                result.response.getHeader(HttpHeaders.LOCATION),
            ) {
                "Creation response did not contain Location"
            }

        val hash = location.substringAfterLast('/')

        require(hash.isNotBlank()) {
            "Could not extract hash from Location: $location"
        }

        return CreatedLink(hash, location)
    }
}
