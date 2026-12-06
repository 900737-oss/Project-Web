package es.unizar.urlshortener.links

import com.jayway.jsonpath.JsonPath.read
import org.apache.commons.csv.CSVFormat
import org.apache.commons.csv.CSVParser
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.mock.web.MockMultipartFile
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.MvcResult
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.header
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import java.io.StringReader
import java.net.URI
import java.nio.charset.StandardCharsets.UTF_8
import java.util.UUID

@SpringBootTest(
    properties = [
        "urlshortener.public-base-url=http://localhost:8080",
    ],
)
@AutoConfigureMockMvc
class CsvUploadHttpTests {
    @Autowired
    private lateinit var mockMvc: MockMvc

    @Autowired
    private lateinit var jdbc: JdbcTemplate

    @Test
    fun `valid multipart upload returns CSV with original columns and shortened URLs`() {
        val firstTarget = uniqueTarget("first")
        val secondTarget = uniqueTarget("second")
        val csv =
            "name,url,description\r\n" +
                "Google,$firstTarget,\"Search, engine\"\r\n" +
                "Example,$secondTarget,Example website\r\n"

        val result = upload(csv)

        assertCsvSuccess(result)

        val records = parseResponse(result)
        assertEquals(listOf("name", "url", "description", "shortUrl", "status"), records.first())
        assertEquals(3, records.size)
        assertShortenedRow(records[1], "Google", firstTarget, "Search, engine")
        assertShortenedRow(records[2], "Example", secondTarget, "Example website")
    }

    @Test
    fun `mixed rows return CREATED BLANK_URL and INVALID_URL without aborting`() {
        val firstTarget = uniqueTarget("valid-first")
        val lastTarget = uniqueTarget("valid-last")
        val csv =
            "name,url,description\r\n" +
                "first,$firstTarget,valid\r\n" +
                "blank,   ,empty\r\n" +
                "invalid,not-a-url,invalid\r\n" +
                "last,$lastTarget,valid\r\n"

        val result = upload(csv)

        assertCsvSuccess(result)

        val rows = parseResponse(result).drop(1)
        assertEquals(4, rows.size)
        assertEquals(listOf("CREATED", "BLANK_URL", "INVALID_URL", "CREATED"), rows.map { it[4] })
        assertEquals(listOf("first", "blank", "invalid", "last"), rows.map { it[0] })
        assertTrue(rows[0][3].isNotBlank())
        assertTrue(rows[1][3].isBlank())
        assertTrue(rows[2][3].isBlank())
        assertTrue(rows[3][3].isNotBlank())
    }

    @Test
    fun `RFC 4180 values survive the complete HTTP round trip`() {
        val target = uniqueTarget("rfc4180")

        val csv =
            "url,name,description\r\n" +
                "$target,\"Doe, Jane\",\"first line\r\n" +
                "second line with \"\"quotes\"\"\"\r\n"

        val result = upload(csv)

        assertCsvSuccess(result)

        val rows = parseResponse(result)

        assertEquals(2, rows.size)
        assertEquals(target, rows[1][0])
        assertEquals("Doe, Jane", rows[1][1])
        assertEquals(
            "first line\r\nsecond line with \"quotes\"",
            rows[1][2],
        )
        assertEquals("CREATED", rows[1][4])
    }

    @Test
    fun `header-only CSV returns expanded header without data rows`() {
        val result = upload("name,url\r\n")

        assertCsvSuccess(result)

        val records = parseResponse(result)

        assertEquals(
            listOf("name", "url", "shortUrl", "status"),
            records.single(),
        )
    }

    @Test
    fun `malformed late record returns 400 without creating any links`() {
        val target = uniqueTarget("must-not-be-created")
        val before = totalShortUrls()

        val csv =
            "url,name\r\n" +
                "$target,valid first record\r\n" +
                "https://example.org,\"unterminated"

        val result = upload(csv)

        assertProblem(
            result,
            expectedStatus = 400,
            expectedTitle = "Invalid CSV Upload",
        )

        assertEquals(
            before,
            totalShortUrls(),
            "A malformed late record must not leave earlier links persisted.",
        )
    }

    @Test
    fun `empty file returns 400 Problem Detail`() {
        val file =
            MockMultipartFile(
                "file",
                "empty.csv",
                "text/csv",
                byteArrayOf(),
            )

        val result =
            mockMvc
                .perform(
                    multipart("/api/link/csv")
                        .file(file)
                        .accept(CSV_MEDIA_TYPE),
                ).andReturn()

        assertProblem(
            result,
            expectedStatus = 400,
            expectedTitle = "Invalid CSV Upload",
        )
    }

    @Test
    fun `missing file returns 400 Problem Detail`() {
        val result =
            mockMvc
                .perform(
                    multipart("/api/link/csv")
                        .accept(CSV_MEDIA_TYPE),
                ).andReturn()

        assertProblem(
            result,
            expectedStatus = 400,
            expectedTitle = "Invalid CSV Upload",
        )
    }

    @Test
    fun `additional file part returns 400`() {
        val firstFile =
            MockMultipartFile(
                "file",
                "input.csv",
                "text/csv",
                "url\r\n".toByteArray(UTF_8),
            )

        val secondFile =
            MockMultipartFile(
                "other",
                "other.csv",
                "text/csv",
                "url\r\n".toByteArray(UTF_8),
            )

        val result =
            mockMvc
                .perform(
                    multipart("/api/link/csv")
                        .file(firstFile)
                        .file(secondFile)
                        .accept(CSV_MEDIA_TYPE),
                ).andReturn()

        assertProblem(
            result,
            expectedStatus = 400,
            expectedTitle = "Invalid CSV Upload",
        )
    }

    @Test
    fun `missing URL header returns 400 Problem Detail`() {
        val result =
            upload(
                "target,name\r\n" +
                    "https://example.com,Example\r\n",
            )

        assertProblem(
            result,
            expectedStatus = 400,
            expectedTitle = "Invalid CSV Upload",
        )
    }

    @Test
    fun `duplicate headers return 400 Problem Detail`() {
        val result =
            upload(
                "url,name,URL\r\n" +
                    "https://example.com,Example,other\r\n",
            )

        assertProblem(
            result,
            expectedStatus = 400,
            expectedTitle = "Invalid CSV Upload",
        )
    }

    @Test
    fun `input reserved columns return 400 Problem Detail`() {
        val result =
            upload(
                "url,name,shortUrl\r\n" +
                    "https://example.com,Example,existing\r\n",
            )

        assertProblem(
            result,
            expectedStatus = 400,
            expectedTitle = "Invalid CSV Upload",
        )
    }

    @Test
    fun `inconsistent record width returns 400 Problem Detail`() {
        val result =
            upload(
                "url,name,description\r\n" +
                    "https://example.com,Example\r\n",
            )

        assertProblem(
            result,
            expectedStatus = 400,
            expectedTitle = "Invalid CSV Upload",
        )
    }

    @Test
    fun `non multipart request returns 415 Problem Detail`() {
        val result =
            mockMvc
                .perform(
                    post("/api/link/csv")
                        .contentType(MediaType.APPLICATION_JSON)
                        .accept(CSV_MEDIA_TYPE)
                        .content("{}"),
                ).andReturn()

        assertProblem(
            result,
            expectedStatus = 415,
            expectedTitle = "Unsupported Media Type",
        )
    }

    @Test
    fun `incompatible Accept returns 406 Problem Detail without creating links`() {
        val target = uniqueTarget("not-created-on-406")
        val before = totalShortUrls()

        val file =
            MockMultipartFile(
                "file",
                "input.csv",
                "text/csv",
                "url\r\n$target\r\n".toByteArray(UTF_8),
            )

        val result =
            mockMvc
                .perform(
                    multipart("/api/link/csv")
                        .file(file)
                        .accept(MediaType.APPLICATION_JSON),
                ).andReturn()

        assertProblem(
            result,
            expectedStatus = 406,
            expectedTitle = "Not Acceptable",
        )

        assertEquals(
            before,
            totalShortUrls(),
            "An unacceptable response type must be rejected before creating links.",
        )
    }

    private fun upload(csv: String): MvcResult {
        val file =
            MockMultipartFile(
                "file",
                "input.csv",
                "text/csv",
                csv.toByteArray(UTF_8),
            )

        return mockMvc
            .perform(
                multipart("/api/link/csv")
                    .file(file)
                    .accept(CSV_MEDIA_TYPE),
            ).andReturn()
    }

    private fun parseResponse(result: MvcResult): List<List<String>> {
        val csv = result.response.getContentAsString(UTF_8)

        return CSVParser
            .parse(StringReader(csv), CSVFormat.RFC4180)
            .use { parser ->
                parser.records.map { record -> record.toList() }
            }
    }

    private fun assertCsvSuccess(result: MvcResult) {
        assertEquals(200, result.response.status)

        val contentType =
            MediaType.parseMediaType(
                requireNotNull(result.response.contentType),
            )

        assertEquals("text", contentType.type)
        assertEquals("csv", contentType.subtype)
        assertEquals(UTF_8, contentType.charset)
    }

    private fun assertProblem(
        result: MvcResult,
        expectedStatus: Int,
        expectedTitle: String,
    ) {
        assertEquals(expectedStatus, result.response.status)

        val contentType =
            MediaType.parseMediaType(
                requireNotNull(result.response.contentType),
            )

        assertTrue(contentType.isCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))

        val body = result.response.contentAsString

        assertEquals(expectedStatus, read<Number>(body, "$.status").toInt())
        assertEquals(expectedTitle, read<String>(body, "$.title"))
        assertTrue(read<String>(body, "$.type").isNotBlank())
        assertTrue(read<String>(body, "$.detail").isNotBlank())
        assertEquals("/api/link/csv", URI.create(read<String>(body, "$.instance")).path)
        assertFalse(body.contains("Exception"))
    }

    private fun assertRedirectsTo(
        shortUrl: URI,
        expectedTarget: String,
    ) {
        mockMvc
            .perform(
                get(shortUrl.path),
            ).andExpect(status().isTemporaryRedirect)
            .andExpect(
                header().string(
                    HttpHeaders.LOCATION,
                    expectedTarget,
                ),
            )
    }

    private fun totalShortUrls(): Int =
        jdbc.queryForObject(
            "select count(*) from short_url",
            Int::class.java,
        ) ?: 0

    private fun uniqueTarget(suffix: String): String = "https://example.com/$suffix-${UUID.randomUUID()}"

    private fun assertShortenedRow(
        row: List<String>,
        expectedName: String,
        expectedTarget: String,
        expectedDescription: String,
    ) {
        assertEquals(expectedName, row[0])
        assertEquals(expectedTarget, row[1])
        assertEquals(expectedDescription, row[2])
        assertEquals("CREATED", row[4])

        val shortUrl = URI.create(row[3])
        assertEquals("http", shortUrl.scheme)
        assertEquals("localhost:8080", shortUrl.rawAuthority)
        assertEquals("/${shortUrl.path.substringAfterLast("/")}", shortUrl.path)
        assertRedirectsTo(shortUrl, expectedTarget)
    }

    private companion object {
        val CSV_MEDIA_TYPE = MediaType.parseMediaType("text/csv")
    }
}
