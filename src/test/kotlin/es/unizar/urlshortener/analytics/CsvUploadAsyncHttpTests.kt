package es.unizar.urlshortener.analytics

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Import
import org.springframework.http.MediaType
import org.springframework.mock.web.MockMultipartFile
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.MvcResult
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

@SpringBootTest
@AutoConfigureMockMvc
@Import(BlockingCsvUploadStatsConfiguration::class)
class CsvUploadAsyncHttpTests {
    @Autowired
    lateinit var mockMvc: MockMvc

    @Autowired
    lateinit var blockingRecorder: BlockingCsvUploadStatsRecorder

    @Test
    fun `CSV response completes while analytics consumer is blocked`() {
        val target = "https://example.com/${UUID.randomUUID()}"
        val executor = Executors.newSingleThreadExecutor()

        try {
            val responseFuture = executor.submit<MvcResult> { performCsvUpload("url,name\r\n$target,example\r\n") }
            val result = responseFuture.get(5, TimeUnit.SECONDS)

            assertEquals(200, result.response.status)
            assertTrue(blockingRecorder.started.await(5, TimeUnit.SECONDS), "Analytics consumer did not start.")
            assertEquals(
                1L,
                blockingRecorder.release.count,
                "The analytics consumer should still be blocked after HTTP completes.",
            )
        } finally {
            blockingRecorder.release.countDown()
            executor.shutdownNow()
        }
    }

    private fun performCsvUpload(csv: String): MvcResult {
        val file = MockMultipartFile("file", "input.csv", "text/csv", csv.toByteArray(Charsets.UTF_8))
        return mockMvc
            .perform(multipart("/api/link/csv").file(file).accept(MediaType.parseMediaType("text/csv")))
            .andReturn()
    }
}
