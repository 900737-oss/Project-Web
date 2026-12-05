package es.unizar.urlshortener.links

import es.unizar.urlshortener.links.application.QrEncodingException
import es.unizar.urlshortener.links.application.QrRenderer
import org.junit.jupiter.api.Assertions.assertNotNull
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
import java.util.UUID
import java.util.concurrent.CompletableFuture

@TestConfiguration(proxyBeanMethods = false)
class QrEncodingFailureTestConfiguration {
    @Bean
    @Primary
    fun failingQrRenderer(): QrRenderer = FailingQrRenderer()
}

class FailingQrRenderer : QrRenderer {
    override fun render(content: String): CompletableFuture<ByteArray> =
        CompletableFuture.failedFuture(
            QrEncodingException(
                IllegalStateException("Simulated encoding failure"),
            ),
        )
}

@SpringBootTest
@AutoConfigureMockMvc
@Import(QrEncodingFailureTestConfiguration::class)
class QrCodeEncodingFailureTests {
    @Autowired
    private lateinit var mockMvc: MockMvc

    @Test
    fun `QR encoding failure returns 500 Problem Detail`() {
        val link = createLink()

        val initial =
            mockMvc
                .perform(
                    get("/api/link/${link.hash}/qr")
                        .accept(MediaType.IMAGE_PNG),
                ).andReturn()

        val completed = completeRequest(initial)

        assertQrProblem(
            result = completed,
            expectedStatus = 500,
            expectedTitle = "QR Generation Failed",
        )
    }

    private fun completeRequest(initial: MvcResult): MvcResult {
        if (!initial.request.isAsyncStarted) {
            return initial
        }

        assertNotNull(
            initial.getAsyncResult(2_000),
            "MVC async result was not completed within 2 seconds",
        )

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

        check(result.response.status == 201) {
            "Short URL creation failed: ${result.response.status}"
        }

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
