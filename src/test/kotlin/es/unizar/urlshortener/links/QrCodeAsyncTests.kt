package es.unizar.urlshortener.links

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.context.annotation.Primary
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.MvcResult
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import java.util.UUID
import java.util.concurrent.TimeUnit

@TestConfiguration(proxyBeanMethods = false)
class QrAsyncTestConfiguration {
    @Bean
    @Primary
    fun blockingQrRenderer(
        @Qualifier("qrExecutor")
        executor: ThreadPoolTaskExecutor,
    ) = BlockingQrRenderer(executor)
}

@SpringBootTest(
    properties = ["urlshortener.qr.timeout-ms=10000"],
)
@AutoConfigureMockMvc
@Import(QrAsyncTestConfiguration::class)
class QrCodeAsyncTests {
    @Autowired
    private lateinit var mockMvc: MockMvc

    @Autowired
    private lateinit var renderer: BlockingQrRenderer

    @Autowired
    @Qualifier("qrExecutor")
    private lateinit var executor: ThreadPoolTaskExecutor

    @Test
    fun `QR generation runs asynchronously on qr worker`() {
        renderer.arm(expectedWorkers = 1)

        val link = createLink()
        val servletThread = Thread.currentThread().name

        try {
            val initial = initialQrRequest(link.hash)

            assertTrue(initial.request.isAsyncStarted)

            assertTrue(
                renderer.awaitStarted(2, TimeUnit.SECONDS),
                "QR worker did not start",
            )

            assertEquals(1, renderer.workerNames.size)

            val worker = renderer.workerNames.single()

            assertTrue(worker.startsWith("qr-"))
            assertNotEquals(servletThread, worker)

            renderer.release()

            val completed =
                mockMvc
                    .perform(asyncDispatch(initial))
                    .andReturn()

            assertEquals(200, completed.response.status)
            assertEquals(
                link.location,
                decodeQr(completed.response.contentAsByteArray),
            )
        } finally {
            renderer.release()
        }
    }

    @Test
    fun `full executor queue rejects with 503 and recovers`() {
        renderer.arm(expectedWorkers = 2)

        try {
            val accepted = saturateExecutorQueue()

            assertProblem(
                initialQrRequest(createLink().hash),
                expectedStatus = 503,
                expectedTitle = "QR Generation Unavailable",
            )

            renderer.release()
            assertAcceptedRequestsComplete(accepted)

            val recovered = performQr(createLink().hash)
            assertEquals(200, recovered.response.status)
            assertTrue(recovered.response.contentAsByteArray.isNotEmpty())
        } finally {
            renderer.release()
        }
    }

    private fun saturateExecutorQueue(): List<MvcResult> {
        val accepted = MutableList(2) { initialQrRequest(createLink().hash) }
        assertTrue(renderer.awaitStarted(2, TimeUnit.SECONDS), "QR workers did not start")

        repeat(32) {
            accepted += initialQrRequest(createLink().hash)
        }
        assertEquals(32, executor.threadPoolExecutor.queue.size)
        return accepted
    }

    private fun assertAcceptedRequestsComplete(accepted: List<MvcResult>) {
        accepted.forEach { initial ->
            assertTrue(initial.request.isAsyncStarted)
            val completed = mockMvc.perform(asyncDispatch(initial)).andReturn()
            assertEquals(200, completed.response.status)
            assertTrue(completed.response.contentAsByteArray.isNotEmpty())
        }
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

        assertEquals(201, result.response.status)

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

    private fun initialQrRequest(hash: String): MvcResult =
        mockMvc
            .perform(
                get("/api/link/$hash/qr")
                    .accept(MediaType.IMAGE_PNG),
            ).andReturn()

    private fun performQr(hash: String): MvcResult {
        val initial = initialQrRequest(hash)

        return if (initial.request.isAsyncStarted) {
            mockMvc.perform(asyncDispatch(initial)).andReturn()
        } else {
            initial
        }
    }

    private fun assertProblem(
        result: MvcResult,
        expectedStatus: Int,
        expectedTitle: String,
    ) {
        assertEquals(expectedStatus, result.response.status)

        assertTrue(
            result.response.contentType
                ?.contains("application/problem+json") == true,
            "Expected Problem Detail content type, got ${result.response.contentType}",
        )

        assertTrue(
            result.response.contentAsString.contains(expectedTitle),
            "Expected title '$expectedTitle', got: ${result.response.contentAsString}",
        )
    }
}
