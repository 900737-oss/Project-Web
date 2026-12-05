package es.unizar.urlshortener.links

import es.unizar.urlshortener.links.adapters.csv.CommonsCsvWriter
import org.apache.commons.csv.CSVFormat
import org.apache.commons.csv.CSVParser
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.StringReader
import java.nio.charset.StandardCharsets.UTF_8

class CsvWriterTests {
    private val writer = CommonsCsvWriter()

    @Test
    fun `writes records that preserve commas newlines and escaped quotes`() {
        val headers = listOf("url", "name", "description", "shortUrl", "status")
        val rows =
            listOf(
                listOf(
                    "https://example.com",
                    "Doe, Jane",
                    "first line\r\nsecond line with \"quotes\"",
                    "http://localhost:8080/ABC123",
                    "CREATED",
                ),
            )

        val parsed = parseCsv(writer.write(headers, rows))

        assertEquals(2, parsed.size)
        assertEquals(headers, parsed.first())
        assertEquals(rows.single(), parsed.last())
    }

    @Test
    fun `writes a header-only CSV when there are no rows`() {
        val headers = listOf("url", "name", "shortUrl", "status")

        val parsed = parseCsv(writer.write(headers, emptyList()))

        assertEquals(1, parsed.size)
        assertEquals(headers, parsed.single())
    }

    @Test
    fun `writes records using RFC 4180 CRLF separators`() {
        val content =
            writer.write(
                headers = listOf("url", "shortUrl", "status"),
                rows =
                    listOf(
                        listOf(
                            "https://example.com",
                            "http://localhost:8080/ABC123",
                            "CREATED",
                        ),
                    ),
            )

        val csv = String(content, UTF_8)

        assertTrue(csv.contains("\r\n"))
        assertTrue(csv.endsWith("\r\n"))
    }

    private fun parseCsv(content: ByteArray): List<List<String>> =
        CSVParser
            .parse(StringReader(String(content, UTF_8)), CSVFormat.RFC4180)
            .use { parser -> parser.records.map { it.toList() } }
}
