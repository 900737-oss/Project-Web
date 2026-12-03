package es.unizar.urlshortener.preview.adapters.web

import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.Profile
import org.springframework.data.redis.connection.MessageListener
import org.springframework.data.redis.connection.RedisConnectionFactory
import org.springframework.data.redis.listener.ChannelTopic
import org.springframework.data.redis.listener.RedisMessageListenerContainer

@Configuration
@Profile("docker")
class PreviewStreamingConfiguration {
    @Bean
    fun previewNotifications(
        factory: RedisConnectionFactory,
        streams: PreviewStreams,
    ): RedisMessageListenerContainer =
        RedisMessageListenerContainer().apply {
            setConnectionFactory(factory)
            addMessageListener(
                MessageListener { message, _ -> streams.push(message.body.toString(Charsets.UTF_8)) },
                ChannelTopic(PreviewStreams.CHANNEL),
            )
        }
}
