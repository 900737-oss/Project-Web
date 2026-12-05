package es.unizar.urlshortener.links.application

import org.jmolecules.architecture.hexagonal.SecondaryPort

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
