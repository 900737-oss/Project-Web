package es.unizar.urlshortener.delivery.adapters.scheduling

import es.unizar.urlshortener.clicks.ClickLoggedEvent
import es.unizar.urlshortener.links.LinkPreviewRequestedEvent
import es.unizar.urlshortener.links.ShortUrlUpdatedEvent
import org.springframework.context.annotation.Profile
import org.springframework.modulith.events.IncompleteEventPublications
import org.springframework.modulith.events.ResubmissionOptions
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import java.time.Duration

/** Shared transport infrastructure; retry only durable public integration events. */
@Component
@Profile("broker")
class IncompleteEventRepublisher(
    private val publications: IncompleteEventPublications,
) {
    @Scheduled(fixedDelayString = "\${urlshortener.clicks.incomplete-publication-resubmit-delay-ms:5000}")
    fun resubmit() {
        publications.resubmitIncompletePublications(
            ResubmissionOptions.defaults().withMinAge(Duration.ofSeconds(5)).withFilter { publication ->
                when (publication.event) {
                    is ClickLoggedEvent, is LinkPreviewRequestedEvent, is ShortUrlUpdatedEvent -> true
                    else -> false
                }
            },
        )
    }
}
