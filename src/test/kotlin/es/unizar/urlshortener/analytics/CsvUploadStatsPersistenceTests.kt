package es.unizar.urlshortener.analytics

import es.unizar.urlshortener.analytics.application.CsvUploadStats
import es.unizar.urlshortener.analytics.application.CsvUploadStatsStore
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.jdbc.core.JdbcTemplate
import java.time.Instant
import java.util.UUID

@SpringBootTest
class CsvUploadStatsPersistenceTests {
    @Autowired
    lateinit var store: CsvUploadStatsStore

    @Autowired
    lateinit var jdbc: JdbcTemplate

    @Test
    fun `inserts and reads CSV upload statistics`() {
        val stats = sampleStats()

        try {
            assertTrue(store.insertIfAbsent(stats))

            assertEquals(
                stats,
                store.findByUploadId(stats.uploadId),
            )
        } finally {
            deleteStats(stats.uploadId)
        }
    }

    @Test
    fun `does not insert an existing upload ID twice`() {
        val stats = sampleStats()

        try {
            assertTrue(store.insertIfAbsent(stats))

            assertFalse(store.insertIfAbsent(stats))

            assertEquals(
                1,
                countRows(stats.uploadId),
            )
        } finally {
            deleteStats(stats.uploadId)
        }
    }

    @Test
    fun `returns null when upload statistics do not exist`() {
        val uploadId = UUID.randomUUID()

        assertNull(store.findByUploadId(uploadId))
    }

    private fun sampleStats() =
        CsvUploadStats(
            uploadId = UUID.randomUUID(),
            total = 100,
            created = 70,
            rejected = 30,
            occurredAt = Instant.parse("2026-12-05T12:00:00Z"),
        )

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
}
