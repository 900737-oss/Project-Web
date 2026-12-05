package es.unizar.urlshortener.links.adapters.csv

import es.unizar.urlshortener.links.application.CsvFormatException
import es.unizar.urlshortener.links.application.CsvParser
import es.unizar.urlshortener.links.application.ParsedCsv
import org.apache.commons.csv.CSVFormat
import org.apache.commons.csv.CSVParser
import org.apache.commons.csv.CSVRecord
import org.springframework.stereotype.Component
import java.io.IOException
import java.io.UncheckedIOException
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets.UTF_8
import java.util.Locale

@Component
class CommonsCsvParser : CsvParser {
    override fun parse(content: ByteArray): ParsedCsv {
        if (content.isEmpty()) {
            throw CsvFormatException("The CSV file must not be empty.")
        }

        val records = readRecords(decodeUtf8(content))
        val headers = records.first().toList()
        val urlColumnIndex = validateHeaders(headers)
        val rows = extractRows(records.drop(1), headers.size)

        return ParsedCsv(
            headers = headers,
            rows = rows,
            urlColumnIndex = urlColumnIndex,
        )
    }

    private fun readRecords(csvContent: String): List<CSVRecord> =
        try {
            CSVParser.parse(csvContent, CSV_FORMAT).use { parser ->
                parser.records.also {
                    if (it.isEmpty()) {
                        throw CsvFormatException("The CSV file must contain a header.")
                    }
                }
            }
        } catch (exception: UncheckedIOException) {
            throw CsvFormatException(INVALID_CSV_MESSAGE, exception.cause ?: exception)
        } catch (exception: IOException) {
            throw CsvFormatException(INVALID_CSV_MESSAGE, exception)
        }

    private fun extractRows(
        records: List<CSVRecord>,
        expectedColumns: Int,
    ): List<List<String>> =
        records.mapIndexed { index, record ->
            if (record.size() != expectedColumns) {
                throw CsvFormatException(
                    "CSV record ${index + 2} has ${record.size()} fields; expected $expectedColumns.",
                )
            }
            record.toList()
        }

    private fun decodeUtf8(content: ByteArray): String =
        try {
            UTF_8
                .newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(content))
                .toString()
        } catch (exception: CharacterCodingException) {
            throw CsvFormatException("The CSV file must use UTF-8 encoding.", exception)
        }

    private fun validateHeaders(headers: List<String>): Int {
        val errorMessage =
            when {
                headers.map { it.lowercase(Locale.ROOT) }.toSet().size != headers.size ->
                    "Duplicate CSV column names are not allowed."
                headers.indexOf(URL_COLUMN) == -1 ->
                    "The CSV file must contain a column named 'url'."
                headers.any { isReservedHeader(it) } ->
                    "The input CSV must not contain 'shortUrl' or 'status' columns."
                else -> null
            }

        if (errorMessage != null) {
            throw CsvFormatException(errorMessage)
        }

        return headers.indexOf(URL_COLUMN)
    }

    private fun isReservedHeader(header: String): Boolean =
        header.equals(SHORT_URL_COLUMN, ignoreCase = true) ||
            header.equals(STATUS_COLUMN, ignoreCase = true)

    private companion object {
        const val URL_COLUMN = "url"
        const val SHORT_URL_COLUMN = "shortUrl"
        const val STATUS_COLUMN = "status"
        const val INVALID_CSV_MESSAGE = "The uploaded file is not valid RFC 4180 CSV."

        val CSV_FORMAT: CSVFormat = CSVFormat.RFC4180
    }
}
