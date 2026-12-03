package es.unizar.urlshortener.analytics.application

import es.unizar.urlshortener.analytics.LinkStatsChangedEvent
import es.unizar.urlshortener.clicks.ClickLoggedEvent
import es.unizar.urlshortener.links.ShortUrlCreatedEvent
import es.unizar.urlshortener.links.ShortUrlUpdatedEvent
import io.github.oshai.kotlinlogging.KotlinLogging
import org.springframework.context.ApplicationEventPublisher
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Duration
import java.time.Instant

private val log = KotlinLogging.logger {}

@Service
class LinkStatsService(
    private val store: LinkStatsStore,
    private val events: ApplicationEventPublisher,
) : UpdateLinkStats,
    PruneProcessedClickEvents,
    GetLinkStats {
    @Transactional
    override fun onCreated(event: ShortUrlCreatedEvent) {
        store.insertIfAbsent(event.hash)
        events.publishEvent(LinkStatsChangedEvent(event.hash))
        log.info { "stats ready for ${event.hash}" }
    }

    @Transactional
    override fun onClick(event: ClickLoggedEvent) {
        val before = store.findByHash(event.hash)
        store.incrementClicks(event.hash, event.eventId)
        if (store.findByHash(event.hash) != before) events.publishEvent(LinkStatsChangedEvent(event.hash))
    }

    @Transactional
    override fun onUpdated(event: ShortUrlUpdatedEvent) {
        store.updateActive(event.hash, event.active)
        events.publishEvent(LinkStatsChangedEvent(event.hash))
        log.info { "stats active=${event.active} for ${event.hash}" }
    }

    @Transactional
    override fun pruneOlderThan(retention: Duration): Int =
        store.deleteProcessedClicksBefore(Instant.now().minus(retention)).also { removed ->
            log.info { "pruned $removed processed click ids older than $retention" }
        }

    @Transactional(readOnly = true)
    override fun findByHash(hash: String): LinkStats? = store.findByHash(hash)
}
