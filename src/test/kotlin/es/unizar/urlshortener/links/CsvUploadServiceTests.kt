package es.unizar.urlshortener.links

import es.unizar.urlshortener.links.adapters.csv.CommonsCsvParser
import es.unizar.urlshortener.links.application.CreateShortUrl
import es.unizar.urlshortener.links.application.CreatedShortUrl
import es.unizar.urlshortener.links.application.CsvFormatException
import es.unizar.urlshortener.links.application.CsvRowStatus
import es.unizar.urlshortener.links.application.CsvUploadCompletionEventPublisher
import es.unizar.urlshortener.links.application.CsvUploadService
import es.unizar.urlshortener.links.application.InvalidUrlException
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.springframework.context.ApplicationEventPublisher
import java.nio.charset.StandardCharsets.UTF_8
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

class CsvUploadServiceTests {
    private val createShortUrl = RecordingCreateShortUrl()

    private val publishedEvents = mutableListOf<CsvUploadCompletedEvent>()

    private val eventPublisher =
        CsvUploadCompletionEventPublisher(
            ApplicationEventPublisher { event ->
                if (event is CsvUploadCompletedEvent) {
                    publishedEvents.add(event)
                }
            },
        )

    private val clock =
        Clock.fixed(
            Instant.parse("2026-12-05T12:00:00Z"),
            ZoneOffset.UTC,
        )

    private val service =
        CsvUploadService(
            parser = CommonsCsvParser(),
            createShortUrl = createShortUrl,
            completionEventPublisher = eventPublisher,
            clock = clock,
        )

    @Test
    fun `processes valid blank and invalid URLs preserving row order`() {
        val firstUrl = "https://example.com/first"
        val invalidUrl = "not-a-url"
        val lastUrl = "https://example.org/last"
        val csv =
            "name,url,description\r\n" +
                "first,$firstUrl,first description\r\n" +
                "blank,   ,blank description\r\n" +
                "invalid,$invalidUrl,invalid description\r\n" +
                "last,$lastUrl,last description\r\n"

        val result = service.upload(csv.toByteArray(UTF_8))

        assertEquals(
            listOf(CsvRowStatus.CREATED, CsvRowStatus.BLANK_URL, CsvRowStatus.INVALID_URL, CsvRowStatus.CREATED),
            result.rows.map { it.status },
        )
        assertEquals(listOf("first", "blank", "invalid", "last"), result.rows.map { it.values[0] })
        assertEquals(listOf("hash-1", null, null, "hash-2"), result.rows.map { it.hash })
        assertEquals(listOf(firstUrl, invalidUrl, lastUrl), createShortUrl.requestedUrls)
        assertEquals(listOf(4, 2, 2), listOf(result.total, result.created, result.rejected))
        assertEquals(listOf("name", "url", "description"), result.headers)
        assertNotNull(result.uploadId)

        val event = publishedEvents.single()
        assertEquals(result.uploadId, event.uploadId)
        assertEquals(listOf(4, 2, 2), listOf(event.total, event.created, event.rejected))
        assertEquals(clock.instant(), event.occurredAt)
    }

    @Test
    fun `uses the actual URL column position`() {
        val target = "https://example.com/test"

        val csv =
            "name,description,url\r\n" +
                "example,description,$target\r\n"

        val result = service.upload(csv.toByteArray(UTF_8))

        assertEquals(CsvRowStatus.CREATED, result.rows.single().status)
        assertEquals("hash-1", result.rows.single().hash)
        assertEquals(listOf(target), createShortUrl.requestedUrls)
    }

    @Test
    fun `continues processing after an invalid URL`() {
        val firstUrl = "https://example.com/first"
        val invalidUrl = "not-a-url"
        val lastUrl = "https://example.com/last"

        val csv =
            "url\r\n" +
                "$firstUrl\r\n" +
                "$invalidUrl\r\n" +
                "$lastUrl\r\n"

        val result = service.upload(csv.toByteArray(UTF_8))

        assertEquals(
            listOf(
                CsvRowStatus.CREATED,
                CsvRowStatus.INVALID_URL,
                CsvRowStatus.CREATED,
            ),
            result.rows.map { it.status },
        )

        assertEquals(2, result.created)
        assertEquals(1, result.rejected)

        assertEquals(
            listOf(firstUrl, invalidUrl, lastUrl),
            createShortUrl.requestedUrls,
        )
    }

    @Test
    fun `repeated URLs are processed as independent rows`() {
        val target = "https://example.com/repeated"

        val csv =
            "name,url\r\n" +
                "first,$target\r\n" +
                "second,$target\r\n"

        val result = service.upload(csv.toByteArray(UTF_8))

        assertEquals(2, result.rows.size)

        assertEquals(
            listOf(CsvRowStatus.CREATED, CsvRowStatus.CREATED),
            result.rows.map { it.status },
        )

        assertEquals(
            listOf("hash-1", "hash-2"),
            result.rows.map { it.hash },
        )

        assertEquals(
            listOf(target, target),
            createShortUrl.requestedUrls,
        )

        assertEquals(2, result.created)
        assertEquals(0, result.rejected)
    }

    @Test
    fun `header-only CSV returns zero counters`() {
        val csv = "name,url,description\r\n"

        val result = service.upload(csv.toByteArray(UTF_8))

        assertEquals(
            listOf("name", "url", "description"),
            result.headers,
        )

        assertTrue(result.rows.isEmpty())
        assertEquals(0, result.total)
        assertEquals(0, result.created)
        assertEquals(0, result.rejected)

        assertTrue(createShortUrl.requestedUrls.isEmpty())
        assertNotNull(result.uploadId)
        assertEquals(1, publishedEvents.size)

        val event = publishedEvents.single()

        assertEquals(result.uploadId, event.uploadId)
        assertEquals(0, event.total)
        assertEquals(0, event.created)
        assertEquals(0, event.rejected)
    }

    @Test
    fun `malformed late record creates no links`() {
        val firstUrl = "https://example.com/first"

        val csv =
            "url,name\r\n" +
                "$firstUrl,valid record\r\n" +
                "https://example.org/last,\"unfinished"

        assertThrows(CsvFormatException::class.java) {
            service.upload(csv.toByteArray(UTF_8))
        }

        assertTrue(
            createShortUrl.requestedUrls.isEmpty(),
            "No link should be created before the entire CSV is validated.",
        )
        assertTrue(publishedEvents.isEmpty())
    }

    @Test
    fun `preserves the original values including surrounding spaces`() {
        val originalUrl = " https://example.com/test "
        val originalName = " Example "

        val csv =
            "name,url\r\n" +
                "$originalName,$originalUrl\r\n"

        val result = service.upload(csv.toByteArray(UTF_8))

        assertEquals(
            originalName,
            result.rows.single().values[0],
        )

        assertEquals(
            originalUrl,
            result.rows.single().values[1],
        )

        assertEquals(
            listOf(originalUrl),
            createShortUrl.requestedUrls,
        )
    }

    @Test
    fun `unexpected creation failures are not reported as invalid URLs`() {
        val firstUrl = "https://example.com/first"
        val failingUrl = "https://example.com/failing"
        val lastUrl = "https://example.com/last"
        val creator = RecordingCreateShortUrl(failureUrl = failingUrl)
        val failingService = CsvUploadService(CommonsCsvParser(), creator, eventPublisher, clock)
        val csv = "url\r\n$firstUrl\r\n$failingUrl\r\n$lastUrl\r\n"

        assertThrows(IllegalStateException::class.java) {
            failingService.upload(csv.toByteArray(UTF_8))
        }

        assertEquals(listOf(firstUrl, failingUrl), creator.requestedUrls)
        assertTrue(publishedEvents.isEmpty())
    }

    @Test
    fun `each valid upload receives a different upload ID and event`() {
        val csv = "url,name\r\n"

        val first = service.upload(csv.toByteArray(UTF_8))
        val second = service.upload(csv.toByteArray(UTF_8))

        assertNotEquals(first.uploadId, second.uploadId)

        assertEquals(
            listOf(first.uploadId, second.uploadId),
            publishedEvents.map { it.uploadId },
        )

        assertEquals(2, publishedEvents.size)
    }

    private class RecordingCreateShortUrl(
        private val failureUrl: String? = null,
    ) : CreateShortUrl {
        val requestedUrls = mutableListOf<String>()

        private var generatedHashes = 0

        override fun create(url: String): CreatedShortUrl {
            requestedUrls.add(url)

            val trimmed = url.trim()

            if (failureUrl == trimmed) {
                throw IllegalStateException("Simulated infrastructure failure")
            }

            if (trimmed == INVALID_URL) {
                throw InvalidUrlException(trimmed)
            }

            generatedHashes++

            return CreatedShortUrl(
                hash = "hash-$generatedHashes",
                target = trimmed,
            )
        }

        private companion object {
            const val INVALID_URL = "not-a-url"
        }
    }
}
