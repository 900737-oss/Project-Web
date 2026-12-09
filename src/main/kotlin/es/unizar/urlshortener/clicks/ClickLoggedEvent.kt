package es.unizar.urlshortener.clicks

import org.springframework.modulith.events.Externalized
import java.time.Instant
import java.util.UUID

/**
 * In-process click event. The AMQP mapping also lets the outbox replay publications from older releases.
 */
@Externalized(ClickLoggedEvent.TARGET)
data class ClickLoggedEvent(
    val hash: String,
    val occurredAt: Instant = Instant.now(),
    val eventId: UUID = UUID.randomUUID(),
) {
    companion object {
        const val EXCHANGE = "urlshortener.click-logged"
        const val ROUTING_KEY = "clicks.ClickLoggedEvent"
        const val TARGET = "$EXCHANGE::$ROUTING_KEY"
    }
}
