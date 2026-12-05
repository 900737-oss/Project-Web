package es.unizar.urlshortener.links.application

import org.springframework.stereotype.Service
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
) : UploadCsv {
    override fun upload(content: ByteArray): CsvUploadResult {
        // Parse and validate the entire document before creating links.
        val parsed = parser.parse(content)

        val uploadId = UUID.randomUUID()

        val rows =
            parsed.rows.map { values ->
                processRow(
                    values = values,
                    urlColumnIndex = parsed.urlColumnIndex,
                )
            }

        val created = rows.count { it.status == CsvRowStatus.CREATED }

        return CsvUploadResult(
            uploadId = uploadId,
            headers = parsed.headers,
            rows = rows,
            total = rows.size,
            created = created,
            rejected = rows.size - created,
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
