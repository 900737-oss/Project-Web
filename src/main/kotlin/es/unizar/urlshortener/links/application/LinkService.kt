package es.unizar.urlshortener.links.application

import es.unizar.urlshortener.clicks.ClickLoggedEvent
import es.unizar.urlshortener.links.LinkPreviewRequestedEvent
import es.unizar.urlshortener.links.ShortUrlCreatedEvent
import es.unizar.urlshortener.links.ShortUrlUpdatedEvent
import es.unizar.urlshortener.links.domain.ShortUrl
import org.springframework.context.ApplicationEventPublisher
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock

@Service
class LinkService(
    private val store: ShortUrlStore,
    private val redirectCache: RedirectCache,
    private val validator: UrlValidator,
    private val codes: ShortCodeSource,
    private val events: ApplicationEventPublisher,
    private val clock: Clock,
) : CreateShortUrl,
    RedirectShortUrl,
    DeactivateShortUrl,
    GetQrSource {
    @Transactional
    override fun create(url: String): CreatedShortUrl {
        val trimmed = url.trim()
        require(trimmed.isNotEmpty()) { "url must not be blank" }
        if (!validator.isValid(trimmed)) {
            throw InvalidUrlException(trimmed)
        }
        val stored = store.insert(ShortUrl(hash = codes.next(), target = trimmed))
        events.publishEvent(ShortUrlCreatedEvent(hash = stored.hash, target = stored.target))
        events.publishEvent(LinkPreviewRequestedEvent(hash = stored.hash, target = stored.target))
        return CreatedShortUrl(hash = stored.hash, target = stored.target)
    }

    @Transactional
    override fun redirect(hash: String): Redirection {
        val target =
            redirectCache.findTarget(hash).orElseGet {
                val shortUrl =
                    store
                        .findByHash(hash)
                        .orElseThrow { LinkNotFoundException(hash) }

                ensureAvailable(shortUrl, hash)

                if (shortUrl.expiresAt == null) {
                    redirectCache.putTarget(hash, shortUrl.target)
                }

                shortUrl.target
            }
        events.publishEvent(ClickLoggedEvent(hash = hash, occurredAt = clock.instant()))
        return Redirection(target = target)
    }

    @Transactional
    override fun deactivate(hash: String) {
        when (store.deactivate(hash)) {
            DeactivationOutcome.DEACTIVATED ->
                events.publishEvent(ShortUrlUpdatedEvent(hash = hash, active = false))
            DeactivationOutcome.ALREADY_DEACTIVATED -> redirectCache.evict(hash)
            DeactivationOutcome.NOT_FOUND -> throw LinkNotFoundException(hash)
        }
    }

    @Transactional(readOnly = true)
    override fun find(hash: String): ShortUrl {
        val shortUrl =
            store
                .findByHashForQr(hash)
                .orElseThrow { LinkNotFoundException(hash) }

        ensureAvailable(shortUrl, hash)

        return shortUrl
    }

    private fun ensureAvailable(
        shortUrl: ShortUrl,
        hash: String,
    ) {
        if (!shortUrl.active) {
            throw LinkGoneException(hash)
        }

        val expiresAt = shortUrl.expiresAt

        if (expiresAt != null && !clock.instant().isBefore(expiresAt)) {
            throw LinkGoneException(hash, "has expired")
        }
    }
}
