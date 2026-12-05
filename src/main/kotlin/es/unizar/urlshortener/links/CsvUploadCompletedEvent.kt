package es.unizar.urlshortener.links

import java.time.Instant
import java.util.UUID

/**
 * Published once after a CSV upload has been processed.
 *
 * Contains aggregate counters only, never the uploaded file
 * or original URL values.
 */
data class CsvUploadCompletedEvent(
    val uploadId: UUID,
    val total: Int,
    val created: Int,
    val rejected: Int,
    val occurredAt: Instant,
)
