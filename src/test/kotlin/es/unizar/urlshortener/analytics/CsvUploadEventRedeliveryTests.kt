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
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

@SpringBootTest
open class CsvUploadEventRedeliveryTests {
    @Autowired
    lateinit var publisher: CsvUploadCompletionEventPublisher

    @Autowired
    lateinit var jdbc: JdbcTemplate

    @Test
    fun `concurrent redelivery of the same event stores one batch record`() {
        val event =
            CsvUploadCompletedEvent(
                uploadId = UUID.randomUUID(),
                total = 100,
                created = 70,
                rejected = 30,
                occurredAt = Instant.parse("2026-12-05T12:00:00Z"),
            )

        try {
            publishConcurrently(event)
            awaitStats(event.uploadId)
            assertEquals(1, countRows(event.uploadId))
            assertStoredStats(event)
        } finally {
            deleteStats(event.uploadId)
        }
    }

    private fun publishConcurrently(event: CsvUploadCompletedEvent) {
        val pool = Executors.newFixedThreadPool(CONCURRENT_DELIVERIES)
        val start = CountDownLatch(1)

        try {
            val futures =
                (0 until CONCURRENT_DELIVERIES).map {
                    pool.submit {
                        check(start.await(TIMEOUT_SECONDS, TimeUnit.SECONDS))
                        publisher.publish(event)
                    }
                }
            start.countDown()
            futures.forEach { it.get(TIMEOUT_SECONDS, TimeUnit.SECONDS) }
        } finally {
            pool.shutdownNow()
        }
    }

    private fun assertStoredStats(event: CsvUploadCompletedEvent) {
        val stored =
            jdbc.queryForMap(
                "select total_rows, created_rows, rejected_rows from csv_upload_stats where upload_id = ?",
                event.uploadId,
            )

        assertEquals(event.total, (stored["total_rows"] as Number).toInt())
        assertEquals(event.created, (stored["created_rows"] as Number).toInt())
        assertEquals(event.rejected, (stored["rejected_rows"] as Number).toInt())
    }

    private fun awaitStats(uploadId: UUID) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15)

        while (System.nanoTime() < deadline) {
            if (countRows(uploadId) == 1) {
                return
            }

            Thread.sleep(50)
        }

        error("The CSV batch statistics were not consumed for $uploadId")
    }

    private fun countRows(uploadId: UUID): Int =
        jdbc.queryForObject(
            "select count(*) from csv_upload_stats where upload_id = ?",
            Int::class.java,
            uploadId,
        ) ?: 0

    private fun deleteStats(uploadId: UUID) {
        jdbc.update(
            "delete from csv_upload_stats where upload_id = ?",
            uploadId,
        )
    }

    private companion object {
        const val CONCURRENT_DELIVERIES = 16
        const val TIMEOUT_SECONDS = 20L
    }
}
