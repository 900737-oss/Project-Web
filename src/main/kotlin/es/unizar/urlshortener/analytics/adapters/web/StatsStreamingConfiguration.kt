package es.unizar.urlshortener.analytics.adapters.web

import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.Profile
import org.springframework.data.redis.connection.MessageListener
import org.springframework.data.redis.connection.RedisConnectionFactory
import org.springframework.data.redis.listener.ChannelTopic
import org.springframework.data.redis.listener.RedisMessageListenerContainer
import org.springframework.web.socket.config.annotation.EnableWebSocket
import org.springframework.web.socket.config.annotation.WebSocketConfigurer
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry

@Configuration
@EnableWebSocket
class StatsStreamingConfiguration(
    private val handler: StatsWebSocketHandler,
    private val handshake: StatsHandshakeInterceptor,
) : WebSocketConfigurer {
    override fun registerWebSocketHandlers(registry: WebSocketHandlerRegistry) {
        // The interceptor enforces same-origin itself so rejected handshakes have Problem Details.
        registry.addHandler(handler, "/api/stats/live/socket").addInterceptors(handshake).setAllowedOrigins("*")
    }

    @Bean
    @Profile("docker")
    fun statsNotifications(factory: RedisConnectionFactory): RedisMessageListenerContainer =
        RedisMessageListenerContainer().apply {
            setConnectionFactory(factory)
            addMessageListener(
                MessageListener { message, _ -> handler.push(message.body.toString(Charsets.UTF_8)) },
                ChannelTopic(StatsWebSocketHandler.CHANNEL),
            )
        }
}
