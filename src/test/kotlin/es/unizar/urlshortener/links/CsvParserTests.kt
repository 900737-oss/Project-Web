package es.unizar.urlshortener.links

import es.unizar.urlshortener.links.adapters.csv.CommonsCsvParser
import es.unizar.urlshortener.links.application.CsvFormatException
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import java.nio.charset.StandardCharsets.UTF_8

class CsvParserTests {
    private val parser = CommonsCsvParser()

    @Test
    fun `parses quoted commas embedded newlines and escaped quotes`() {
        val csv =
            "url,name,note\r\n" +
                "https://example.com/1,\"Doe, Jane\",\"first line\r\n" +
                "second line with \"\"quotes\"\"\"\r\n"

        val result = parser.parse(csv.toByteArray(UTF_8))

        assertEquals(
            listOf("url", "name", "note"),
            result.headers,
        )

        assertEquals(1, result.rows.size)
        assertEquals(0, result.urlColumnIndex)

        assertEquals("Doe, Jane", result.rows.single()[1])
        assertEquals(
            "first line\r\nsecond line with \"quotes\"",
            result.rows.single()[2],
        )
    }

    @Test
    fun `finds URL column when it is not the first column`() {
        val csv =
            "name,description,url\r\n" +
                "Example,Description,https://example.com\r\n"

        val result = parser.parse(csv.toByteArray(UTF_8))

        assertEquals(2, result.urlColumnIndex)
        assertEquals(
            "https://example.com",
            result.rows.single()[result.urlColumnIndex],
        )
    }

    @Test
    fun `preserves original cell values without trimming`() {
        val csv =
            "url,name\r\n" +
                " https://example.com , Example \r\n"

        val result = parser.parse(csv.toByteArray(UTF_8))

        assertEquals(
            " https://example.com ",
            result.rows.single()[0],
        )
        assertEquals(
            " Example ",
            result.rows.single()[1],
        )
    }

    @Test
    fun `accepts a header-only CSV`() {
        val result =
            parser.parse(
                "url,name,description\r\n".toByteArray(UTF_8),
            )

        assertEquals(
            listOf("url", "name", "description"),
            result.headers,
        )
        assertEquals(emptyList<List<String>>(), result.rows)
    }

    @Test
    fun `rejects an empty file`() {
        assertThrows(CsvFormatException::class.java) {
            parser.parse(byteArrayOf())
        }
    }

    @Test
    fun `rejects a file without a URL header`() {
        assertThrows(CsvFormatException::class.java) {
            parser.parse(
                "target,name\r\nhttps://example.com,Example\r\n".toByteArray(UTF_8),
            )
        }
    }

    @Test
    fun `rejects duplicate headers ignoring case`() {
        assertThrows(CsvFormatException::class.java) {
            parser.parse(
                "url,name,URL\r\nhttps://example.com,Example,x\r\n".toByteArray(UTF_8),
            )
        }
    }

    @Test
    fun `rejects reserved output headers`() {
        assertThrows(CsvFormatException::class.java) {
            parser.parse(
                "url,name,shortUrl\r\nhttps://example.com,Example,x\r\n".toByteArray(UTF_8),
            )
        }

        assertThrows(CsvFormatException::class.java) {
            parser.parse(
                "url,name,status\r\nhttps://example.com,Example,x\r\n".toByteArray(UTF_8),
            )
        }
    }

    @Test
    fun `rejects a record with fewer fields than the header`() {
        assertThrows(CsvFormatException::class.java) {
            parser.parse(
                "url,name,description\r\nhttps://example.com,Example\r\n".toByteArray(UTF_8),
            )
        }
    }

    @Test
    fun `rejects a record with more fields than the header`() {
        assertThrows(CsvFormatException::class.java) {
            parser.parse(
                "url,name\r\nhttps://example.com,Example,extra\r\n".toByteArray(UTF_8),
            )
        }
    }

    @Test
    fun `rejects an unterminated quoted field in a late record`() {
        val csv =
            "url,name\r\n" +
                "https://example.com,valid\r\n" +
                "https://example.org,\"unfinished"

        assertThrows(CsvFormatException::class.java) {
            parser.parse(csv.toByteArray(UTF_8))
        }
    }

    @Test
    fun `rejects invalid UTF-8 input`() {
        val invalidContent =
            byteArrayOf(
                0x75,
                0x72,
                0x6c,
                0x2c,
                0xC3.toByte(),
                0x28,
            )

        assertThrows(CsvFormatException::class.java) {
            parser.parse(invalidContent)
        }
    }

    @Test
    fun `preserves non ASCII UTF-8 characters`() {
        val csv =
            "url,name\r\n" +
                "https://example.com,José García\r\n"

        val result = parser.parse(csv.toByteArray(UTF_8))

        assertEquals("José García", result.rows.single()[1])
    }
}
