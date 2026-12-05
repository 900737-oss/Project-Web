package es.unizar.urlshortener.links.application

import es.unizar.urlshortener.links.CsvUploadCompletedEvent
import org.springframework.stereotype.Service
import java.time.Clock
import java.util.UUID

/**
 * Processes CSV uploads using the existing short URL creation use case.
 *
 * CSV structure is validated before any link is created.
 * Each row is processed independently in its original order.
 */
@Service
class CsvUploadService(
    private val parser: CsvParser,
    private val createShortUrl: CreateShortUrl,
    private val completionEventPublisher: CsvUploadCompletionEventPublisher,
    private val clock: Clock,
) : UploadCsv {
    override fun upload(content: ByteArray): CsvUploadResult {
        val parsed = parser.parse(content)
        val rows = parsed.rows.map { processRow(it, parsed.urlColumnIndex) }
        val created = rows.count { it.status == CsvRowStatus.CREATED }

        val result =
            CsvUploadResult(
                uploadId = UUID.randomUUID(),
                headers = parsed.headers,
                rows = rows,
                total = rows.size,
                created = created,
                rejected = rows.size - created,
            )

        publishCompletion(result)
        return result
    }

    private fun publishCompletion(result: CsvUploadResult) {
        completionEventPublisher.publish(
            CsvUploadCompletedEvent(
                uploadId = result.uploadId,
                total = result.total,
                created = result.created,
                rejected = result.rejected,
                occurredAt = clock.instant(),
            ),
        )
    }

    private fun processRow(
        values: List<String>,
        urlColumnIndex: Int,
    ): CsvUploadRowResult {
        val url = values[urlColumnIndex]

        if (url.isBlank()) {
            return CsvUploadRowResult(
                values = values,
                hash = null,
                status = CsvRowStatus.BLANK_URL,
            )
        }

        return try {
            val created = createShortUrl.create(url)

            CsvUploadRowResult(
                values = values,
                hash = created.hash,
                status = CsvRowStatus.CREATED,
            )
        } catch (_: InvalidUrlException) {
            CsvUploadRowResult(
                values = values,
                hash = null,
                status = CsvRowStatus.INVALID_URL,
            )
        }
    }
}
