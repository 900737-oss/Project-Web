package es.unizar.urlshortener.analytics

import es.unizar.urlshortener.links.CsvUploadCompletedEvent
import es.unizar.urlshortener.links.application.CsvUploadCompletionEventPublisher
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.jdbc.core.JdbcTemplate
import java.time.Instant
import java.util.UUID
import java.util.concurrent.TimeUnit

@SpringBootTest
class CsvUploadEventTests {
    @Autowired
    lateinit var publisher: CsvUploadCompletionEventPublisher

    @Autowired
    lateinit var jdbc: JdbcTemplate

    @Test
    fun `analytics consumes completion event and persists its counters`() {
        val event =
            CsvUploadCompletedEvent(
                uploadId = UUID.randomUUID(),
                total = 100,
                created = 70,
                rejected = 30,
                occurredAt = Instant.parse("2026-12-05T12:00:00Z"),
            )

        try {
            publisher.publish(event)

            awaitStats(event.uploadId)

            val row =
                jdbc.queryForMap(
                    """
                    select total_rows, created_rows, rejected_rows, occurred_at
                    from csv_upload_stats
                    where upload_id = ?
                    """.trimIndent(),
                    event.uploadId,
                )

            assertEquals(100, (row["total_rows"] as Number).toInt())
            assertEquals(70, (row["created_rows"] as Number).toInt())
            assertEquals(30, (row["rejected_rows"] as Number).toInt())
        } finally {
            deleteStats(event.uploadId)
        }
    }

    private fun awaitStats(uploadId: UUID) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)

        while (System.nanoTime() < deadline) {
            val count =
                jdbc.queryForObject(
                    "select count(*) from csv_upload_stats where upload_id = ?",
                    Int::class.java,
                    uploadId,
                ) ?: 0

            if (count == 1) {
                return
            }

            Thread.sleep(50)
        }

        error(
            "CSV upload statistics were not persisted asynchronously for $uploadId",
        )
    }

    private fun deleteStats(uploadId: UUID) {
        jdbc.update(
            "delete from csv_upload_stats where upload_id = ?",
            uploadId,
        )
    }
}
