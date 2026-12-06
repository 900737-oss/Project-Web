package es.unizar.urlshortener.links.application

import es.unizar.urlshortener.links.CsvUploadCompletedEvent
import org.springframework.context.ApplicationEventPublisher
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional

@Service
class CsvUploadCompletionEventPublisher(
    private val events: ApplicationEventPublisher,
) {
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    fun publish(event: CsvUploadCompletedEvent) {
        events.publishEvent(event)
    }
}
