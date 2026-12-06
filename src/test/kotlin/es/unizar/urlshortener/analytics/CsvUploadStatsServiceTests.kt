package es.unizar.urlshortener.analytics

import es.unizar.urlshortener.analytics.application.CsvUploadStats
import es.unizar.urlshortener.analytics.application.CsvUploadStatsService
import es.unizar.urlshortener.analytics.application.CsvUploadStatsStore
import es.unizar.urlshortener.links.CsvUploadCompletedEvent
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant
import java.util.UUID

class CsvUploadStatsServiceTests {
    private val store = InMemoryCsvUploadStatsStore()

    private val service =
        CsvUploadStatsService(
            store = store,
        )

    @Test
    fun `records CSV upload statistics`() {
        val event = validEvent()

        service.record(event)

        assertEquals(
            CsvUploadStats(
                uploadId = event.uploadId,
                total = 10,
                created = 7,
                rejected = 3,
                occurredAt = event.occurredAt,
            ),
            store.findByUploadId(event.uploadId),
        )
    }

    @Test
    fun `redelivering the same event does not create another record`() {
        val event = validEvent()

        service.record(event)
        service.record(event)

        assertEquals(1, store.records.size)
        assertEquals(event.uploadId, store.records.keys.single())
    }

    @Test
    fun `same upload ID with different counters is rejected`() {
        val original = validEvent()

        val conflicting =
            original.copy(
                created = 8,
                rejected = 2,
            )

        service.record(original)

        assertThrows(IllegalStateException::class.java) {
            service.record(conflicting)
        }

        assertEquals(1, store.records.size)
        assertEquals(7, store.records[original.uploadId]?.created)
    }

    @Test
    fun `rejects negative total`() {
        val event = validEvent().copy(total = -1)

        assertThrows(IllegalArgumentException::class.java) {
            service.record(event)
        }

        assertTrue(store.records.isEmpty())
    }

    @Test
    fun `rejects negative created count`() {
        val event = validEvent().copy(created = -1)

        assertThrows(IllegalArgumentException::class.java) {
            service.record(event)
        }

        assertTrue(store.records.isEmpty())
    }

    @Test
    fun `rejects negative rejected count`() {
        val event = validEvent().copy(rejected = -1)

        assertThrows(IllegalArgumentException::class.java) {
            service.record(event)
        }

        assertTrue(store.records.isEmpty())
    }

    @Test
    fun `rejects inconsistent counters`() {
        val event =
            validEvent().copy(
                total = 10,
                created = 7,
                rejected = 4,
            )

        assertThrows(IllegalArgumentException::class.java) {
            service.record(event)
        }

        assertTrue(store.records.isEmpty())
    }

    private fun validEvent() =
        CsvUploadCompletedEvent(
            uploadId = UUID.randomUUID(),
            total = 10,
            created = 7,
            rejected = 3,
            occurredAt = Instant.parse("2026-12-05T12:00:00Z"),
        )

    private class InMemoryCsvUploadStatsStore : CsvUploadStatsStore {
        val records = mutableMapOf<UUID, CsvUploadStats>()

        override fun findByUploadId(uploadId: UUID): CsvUploadStats? = records[uploadId]

        override fun insertIfAbsent(stats: CsvUploadStats): Boolean {
            if (records.containsKey(stats.uploadId)) {
                return false
            }

            records[stats.uploadId] = stats
            return true
        }
    }
}
