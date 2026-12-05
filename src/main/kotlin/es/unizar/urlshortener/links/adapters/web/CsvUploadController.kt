package es.unizar.urlshortener.links.adapters.web

import es.unizar.urlshortener.links.application.CsvWriter
import es.unizar.urlshortener.links.application.UploadCsv
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestPart
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.multipart.MultipartFile
import org.springframework.web.multipart.MultipartHttpServletRequest
import java.nio.charset.StandardCharsets.UTF_8

@RestController
class CsvUploadController(
    private val uploadCsv: UploadCsv,
    private val csvWriter: CsvWriter,
    private val publicShortUrlBuilder: PublicShortUrlBuilder,
) {
    @PostMapping(
        path = ["/api/link/csv"],
        consumes = [MediaType.MULTIPART_FORM_DATA_VALUE],
        produces = [CSV_MEDIA_TYPE_VALUE],
    )
    fun upload(
        @RequestPart(FILE_PART_NAME) file: MultipartFile,
        request: MultipartHttpServletRequest,
    ): ResponseEntity<ByteArray> {
        validateFileParts(request)

        val result = uploadCsv.upload(file.bytes)

        val outputHeaders =
            result.headers +
                listOf(
                    SHORT_URL_COLUMN,
                    STATUS_COLUMN,
                )

        val outputRows =
            result.rows.map { row ->
                val shortUrl =
                    row.hash
                        ?.let { hash ->
                            publicShortUrlBuilder.build(hash).toString()
                        }.orEmpty()

                row.values +
                    listOf(
                        shortUrl,
                        row.status.name,
                    )
            }

        val csvContent = csvWriter.write(outputHeaders, outputRows)

        return ResponseEntity
            .ok()
            .contentType(CSV_MEDIA_TYPE)
            .body(csvContent)
    }

    private fun validateFileParts(request: MultipartHttpServletRequest) {
        val uploadedFiles = request.multiFileMap
        val totalFiles = uploadedFiles.values.sumOf { it.size }

        if (totalFiles != 1 || uploadedFiles[FILE_PART_NAME]?.size != 1) {
            throw InvalidCsvMultipartRequestException(
                "The request must contain exactly one file part named 'file'.",
            )
        }
    }

    private companion object {
        const val FILE_PART_NAME = "file"
        const val SHORT_URL_COLUMN = "shortUrl"
        const val STATUS_COLUMN = "status"
        const val CSV_MEDIA_TYPE_VALUE = "text/csv"

        val CSV_MEDIA_TYPE = MediaType("text", "csv", UTF_8)
    }
}

class InvalidCsvMultipartRequestException(
    message: String,
) : RuntimeException(message)
