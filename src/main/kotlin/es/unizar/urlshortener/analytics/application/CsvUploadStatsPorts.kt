package es.unizar.urlshortener.analytics.application

import es.unizar.urlshortener.links.CsvUploadCompletedEvent
import org.jmolecules.architecture.hexagonal.PrimaryPort
import org.jmolecules.architecture.hexagonal.SecondaryPort
import java.time.Instant
import java.util.UUID

/**
 * Aggregate statistics of one CSV upload.
 *
 * One record is stored per uploadId.
 */
data class CsvUploadStats(
    val uploadId: UUID,
    val total: Int,
    val created: Int,
    val rejected: Int,
    val occurredAt: Instant,
)

/**
 * Persistence port for CSV upload statistics.
 */
@SecondaryPort
interface CsvUploadStatsStore {
    fun findByUploadId(uploadId: UUID): CsvUploadStats?

    /**
     * Inserts the statistics only if uploadId does not exist.
     *
     * @return true if inserted, false if the identifier already exists.
     */
    fun insertIfAbsent(stats: CsvUploadStats): Boolean
}

/**
 * Primary use case for recording CSV upload statistics.
 */
@PrimaryPort
fun interface RecordCsvUploadStats {
    fun record(event: CsvUploadCompletedEvent)
}
