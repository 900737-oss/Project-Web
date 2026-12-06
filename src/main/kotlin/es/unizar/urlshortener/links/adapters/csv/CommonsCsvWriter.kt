package es.unizar.urlshortener.links.adapters.csv

import es.unizar.urlshortener.links.application.CsvWriter
import org.apache.commons.csv.CSVFormat
import org.apache.commons.csv.CSVPrinter
import org.springframework.stereotype.Component
import java.io.StringWriter
import java.nio.charset.StandardCharsets.UTF_8

@Component
class CommonsCsvWriter : CsvWriter {
    override fun write(
        headers: List<String>,
        rows: List<List<String>>,
    ): ByteArray {
        val output = StringWriter()

        CSVPrinter(output, CSV_FORMAT).use { printer ->
            printer.printRecord(headers)

            rows.forEach { row ->
                printer.printRecord(row)
            }
        }

        return output.toString().toByteArray(UTF_8)
    }

    private companion object {
        val CSV_FORMAT: CSVFormat = CSVFormat.RFC4180
    }
}
