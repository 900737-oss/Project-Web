package es.unizar.urlshortener.links.adapters.config

import es.unizar.urlshortener.clicks.ClickIngestionRequestedEvent
import es.unizar.urlshortener.clicks.ClickLoggedEvent
import es.unizar.urlshortener.links.application.PublishRedirectClick
import org.springframework.context.ApplicationEventPublisher
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.Profile
import java.time.Clock

@Configuration(proxyBeanMethods = false)
class LinksConfiguration {
    @Bean
    fun clock(): Clock = Clock.systemUTC()

    @Bean
    @Profile("!broker")
    fun localRedirectClicks(events: ApplicationEventPublisher): PublishRedirectClick =
        PublishRedirectClick { hash, occurredAt -> events.publishEvent(ClickLoggedEvent(hash, occurredAt)) }

    @Bean
    @Profile("broker")
    fun brokerRedirectClicks(events: ApplicationEventPublisher): PublishRedirectClick =
        PublishRedirectClick { hash, occurredAt -> events.publishEvent(ClickIngestionRequestedEvent(hash, occurredAt)) }
}
