package es.unizar.urlshortener.links

import es.unizar.urlshortener.links.application.InvalidUrlException
import es.unizar.urlshortener.links.application.LinkService
import es.unizar.urlshortener.links.application.PublishRedirectClick
import es.unizar.urlshortener.links.application.RedirectCache
import es.unizar.urlshortener.links.application.ShortCodeSource
import es.unizar.urlshortener.links.application.ShortUrlStore
import es.unizar.urlshortener.links.application.UrlValidator
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.verifyNoInteractions
import org.springframework.context.ApplicationEventPublisher
import java.time.Clock

class LinkServiceValidationTests {
    @Test
    fun `blank input is rejected before allocating a code or writing data`() {
        val store = mock(ShortUrlStore::class.java)
        val cache = mock(RedirectCache::class.java)
        val validator = mock(UrlValidator::class.java)
        val codes = mock(ShortCodeSource::class.java)
        val events = mock(ApplicationEventPublisher::class.java)
        val redirectClicks = mock(PublishRedirectClick::class.java)
        val service =
            LinkService(
                store,
                cache,
                validator,
                codes,
                events,
                Clock.systemUTC(),
                redirectClicks,
            )

        val failure = assertThrows(InvalidUrlException::class.java) { service.create(" \t\n ") }

        assertEquals("[] is not a supported URL", failure.message)
        verifyNoInteractions(store, cache, validator, codes, events, redirectClicks)
    }
}
