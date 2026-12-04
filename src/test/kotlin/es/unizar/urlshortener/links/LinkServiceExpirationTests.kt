package es.unizar.urlshortener.links

import es.unizar.urlshortener.links.adapters.cache.InMemoryRedirectCache
import es.unizar.urlshortener.links.application.LinkGoneException
import es.unizar.urlshortener.links.application.LinkService
import es.unizar.urlshortener.links.application.ShortCodeSource
import es.unizar.urlshortener.links.application.ShortUrlStore
import es.unizar.urlshortener.links.application.UrlValidator
import es.unizar.urlshortener.links.domain.ShortUrl
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.springframework.context.ApplicationEventPublisher
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.Optional
import java.util.concurrent.atomic.AtomicReference

class LinkServiceExpirationTests {
    private val hash = "expiring-link"
    private val target = "https://example.com/expiration"
    private val expiration = Instant.parse("2026-12-04T12:00:00Z")

    private val clock = MutableClock(expiration.minusSeconds(1))
    private val store = mock(ShortUrlStore::class.java)
    private val cache = InMemoryRedirectCache()
    private val service =
        LinkService(
            store,
            cache,
            UrlValidator { true },
            ShortCodeSource { hash },
            ApplicationEventPublisher { },
            clock,
        )

    init {
        `when`(store.findByHash(hash)).thenReturn(
            Optional.of(ShortUrl(hash = hash, target = target, expiresAt = expiration)),
        )
    }

    @Test
    fun `expiring links redirect before expiration and bypass cache`() {
        assertEquals(target, service.redirect(hash).target)
        assertTrue(cache.findTarget(hash).isEmpty)
        verify(store, times(1)).findByHash(hash)
    }

    @Test
    fun `expiration is inclusive at and after expiration instant`() {
        clock.setInstant(expiration)
        assertThrows(LinkGoneException::class.java) { service.redirect(hash) }

        clock.setInstant(expiration.plusNanos(1))
        assertThrows(LinkGoneException::class.java) { service.redirect(hash) }

        assertTrue(cache.findTarget(hash).isEmpty)
        verify(store, times(2)).findByHash(hash)
    }

    private class MutableClock(
        private val current: AtomicReference<Instant>,
        private val zone: ZoneId = ZoneOffset.UTC,
    ) : Clock() {
        constructor(initial: Instant) : this(AtomicReference(initial))

        override fun instant(): Instant = current.get()

        override fun getZone(): ZoneId = zone

        override fun withZone(zone: ZoneId): Clock = MutableClock(current, zone)

        fun setInstant(instant: Instant) {
            current.set(instant)
        }
    }
}
