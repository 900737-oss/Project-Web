package es.unizar.urlshortener.links.application

import org.jmolecules.architecture.hexagonal.PrimaryPort
import org.jmolecules.architecture.hexagonal.SecondaryPort
import java.util.UUID

/**
 * CSV document after validating its complete structure.
 *
 * The original header names and cell values are preserved.
 */
data class ParsedCsv(
    val headers: List<String>,
    val rows: List<List<String>>,
    val urlColumnIndex: Int,
)

/**
 * Reads and validates CSV input without exposing Apache Commons CSV
 * types to the application layer.
 */
@SecondaryPort
fun interface CsvParser {
    fun parse(content: ByteArray): ParsedCsv
}

/**
 * Serializes headers and records to a UTF-8 RFC 4180 CSV document.
 */
@SecondaryPort
fun interface CsvWriter {
    fun write(
        headers: List<String>,
        rows: List<List<String>>,
    ): ByteArray
}

/**
 * Indicates that the uploaded CSV is structurally invalid.
 *
 * This exception will later be mapped to HTTP 400 Problem Detail.
 */
class CsvFormatException(
    message: String,
    cause: Throwable? = null,
) : RuntimeException(message, cause)

/**
 * Result of processing an individual CSV row.
 */
enum class CsvRowStatus {
    CREATED,
    BLANK_URL,
    INVALID_URL,
}

/**
 * Original input values plus the outcome of URL shortening.
 *
 * hash is null when the row was not created.
 */
data class CsvUploadRowResult(
    val values: List<String>,
    val hash: String?,
    val status: CsvRowStatus,
)

/**
 * Complete application result for one CSV upload.
 */
data class CsvUploadResult(
    val uploadId: UUID,
    val headers: List<String>,
    val rows: List<CsvUploadRowResult>,
    val total: Int,
    val created: Int,
    val rejected: Int,
)

/**
 * Primary application port for CSV upload processing.
 */
@PrimaryPort
fun interface UploadCsv {
    fun upload(content: ByteArray): CsvUploadResult
}
