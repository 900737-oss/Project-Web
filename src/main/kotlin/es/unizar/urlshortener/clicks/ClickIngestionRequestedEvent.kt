package es.unizar.urlshortener.clicks

import org.springframework.modulith.events.Externalized
import java.time.Instant
import java.util.UUID

@Externalized(ClickLoggedEvent.TARGET)
data class ClickIngestionRequestedEvent(
    val hash: String,
    val occurredAt: Instant,
    val eventId: UUID = UUID.randomUUID(),
) {
    fun toClickLoggedEvent(): ClickLoggedEvent = ClickLoggedEvent(hash, occurredAt, eventId)
}
