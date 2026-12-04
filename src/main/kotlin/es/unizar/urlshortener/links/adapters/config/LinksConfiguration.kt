package es.unizar.urlshortener.links.adapters.config

import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import java.time.Clock

@Configuration(proxyBeanMethods = false)
class LinksConfiguration {
    @Bean
    fun clock(): Clock = Clock.systemUTC()
}
