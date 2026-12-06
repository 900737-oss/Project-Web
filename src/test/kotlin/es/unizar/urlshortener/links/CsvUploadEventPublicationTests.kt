package es.unizar.urlshortener.links

import es.unizar.urlshortener.links.application.CsvFormatException
import es.unizar.urlshortener.links.application.UploadCsv
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.modulith.test.PublishedEvents
import org.springframework.modulith.test.PublishedEventsExtension
import java.nio.charset.StandardCharsets.UTF_8
import java.util.UUID

@SpringBootTest
@ExtendWith(PublishedEventsExtension::class)
class CsvUploadEventPublicationTests {
    @Autowired
    lateinit var uploadCsv: UploadCsv

    @Test
    fun `successful upload publishes one completion event after processing all rows`(published: PublishedEvents) {
        val firstTarget = uniqueTarget("first")
        val secondTarget = uniqueTarget("second")
        val csv =
            "name,url\r\n" +
                "first,$firstTarget\r\n" +
                "blank,   \r\n" +
                "invalid,not-a-url\r\n" +
                "second,$secondTarget\r\n"

        val result = uploadCsv.upload(csv.toByteArray(UTF_8))

        val event =
            published
                .ofType(CsvUploadCompletedEvent::class.java)
                .filter { it.uploadId == result.uploadId }
                .single()

        assertEquals(4, event.total)
        assertEquals(2, event.created)
        assertEquals(2, event.rejected)

        val targets = setOf(firstTarget, secondTarget)
        assertEquals(2, published.ofType(ShortUrlCreatedEvent::class.java).count { it.target in targets })
        assertEquals(2, published.ofType(LinkPreviewRequestedEvent::class.java).count { it.target in targets })
    }

    @Test
    fun `header-only upload publishes one completion event with zero counters`(published: PublishedEvents) {
        val result = uploadCsv.upload("url,name\r\n".toByteArray(UTF_8))

        val events =
            published
                .ofType(CsvUploadCompletedEvent::class.java)
                .filter { it.uploadId == result.uploadId }
                .toList()

        assertEquals(1, events.size)

        val event = events.single()

        assertEquals(0, event.total)
        assertEquals(0, event.created)
        assertEquals(0, event.rejected)
    }

    @Test
    fun `malformed CSV does not publish a completion event`(published: PublishedEvents) {
        val csv =
            "url,name\r\n" +
                "${uniqueTarget("first")},valid\r\n" +
                "https://example.org,\"unfinished"

        assertThrows(CsvFormatException::class.java) {
            uploadCsv.upload(csv.toByteArray(UTF_8))
        }

        assertEquals(
            0,
            published
                .ofType(CsvUploadCompletedEvent::class.java)
                .toList()
                .size,
        )
    }

    @Test
    fun `different uploads publish different identifiers`(published: PublishedEvents) {
        val first = uploadCsv.upload("url\r\n".toByteArray(UTF_8))
        val second = uploadCsv.upload("url\r\n".toByteArray(UTF_8))

        assertNotEquals(first.uploadId, second.uploadId)

        val events =
            published
                .ofType(CsvUploadCompletedEvent::class.java)
                .filter {
                    it.uploadId == first.uploadId ||
                        it.uploadId == second.uploadId
                }.toList()

        assertEquals(2, events.size)

        assertEquals(
            setOf(first.uploadId, second.uploadId),
            events.map { it.uploadId }.toSet(),
        )
    }

    private fun uniqueTarget(suffix: String): String = "https://example.com/csv-event-$suffix-${UUID.randomUUID()}"
}
