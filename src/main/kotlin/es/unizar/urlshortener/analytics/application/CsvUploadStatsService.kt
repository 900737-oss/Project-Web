package es.unizar.urlshortener.analytics.application

import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
class CsvUploadStatsService(
    private val store: CsvUploadStatsStore,
) : RecordCsvUploadStats {
    @Transactional
    override fun record(event: es.unizar.urlshortener.links.CsvUploadCompletedEvent) {
        validate(event)

        val stats =
            CsvUploadStats(
                uploadId = event.uploadId,
                total = event.total,
                created = event.created,
                rejected = event.rejected,
                occurredAt = event.occurredAt,
            )

        val inserted = store.insertIfAbsent(stats)

        if (!inserted) {
            val existing =
                store.findByUploadId(event.uploadId)
                    ?: error(
                        "CSV upload statistics disappeared after a duplicate insert.",
                    )

            check(existing == stats) {
                "Conflicting CSV upload statistics for uploadId ${event.uploadId}"
            }
        }
    }

    private fun validate(event: es.unizar.urlshortener.links.CsvUploadCompletedEvent) {
        require(event.total >= 0) {
            "CSV upload total cannot be negative."
        }

        require(event.created >= 0) {
            "CSV upload created count cannot be negative."
        }

        require(event.rejected >= 0) {
            "CSV upload rejected count cannot be negative."
        }

        require(event.total == event.created + event.rejected) {
            "CSV upload total must equal created plus rejected."
        }
    }
}
