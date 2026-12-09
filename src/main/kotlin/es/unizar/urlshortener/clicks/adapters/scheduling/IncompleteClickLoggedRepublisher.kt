package es.unizar.urlshortener.clicks.adapters.scheduling

import es.unizar.urlshortener.clicks.ClickIngestionRequestedEvent
import es.unizar.urlshortener.clicks.ClickLoggedEvent
import org.springframework.context.annotation.Profile
import org.springframework.modulith.events.IncompleteEventPublications
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

@Component
@Profile("broker")
class IncompleteClickLoggedRepublisher(
    private val incompletePublications: IncompleteEventPublications,
) {
    @Scheduled(fixedDelayString = "\${urlshortener.clicks.incomplete-publication-resubmit-delay-ms:5000}")
    fun resubmitIncompleteClicks() {
        incompletePublications.resubmitIncompletePublications { publication ->
            val event = publication.event
            event is ClickIngestionRequestedEvent || event is ClickLoggedEvent
        }
    }
}
