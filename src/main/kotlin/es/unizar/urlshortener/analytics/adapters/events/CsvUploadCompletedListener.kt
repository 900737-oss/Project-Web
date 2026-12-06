package es.unizar.urlshortener.analytics.adapters.events

import es.unizar.urlshortener.analytics.application.RecordCsvUploadStats
import es.unizar.urlshortener.links.CsvUploadCompletedEvent
import org.springframework.modulith.events.ApplicationModuleListener
import org.springframework.stereotype.Component

@Component
class CsvUploadCompletedListener(
    private val recordCsvUploadStats: RecordCsvUploadStats,
) {
    @ApplicationModuleListener
    fun onCompleted(event: CsvUploadCompletedEvent) {
        recordCsvUploadStats.record(event)
    }
}
