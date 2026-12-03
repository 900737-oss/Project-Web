package es.unizar.urlshortener.preview.adapters.web

import es.unizar.urlshortener.preview.PreviewChangedEvent
import es.unizar.urlshortener.preview.application.GetLinkPreview
import es.unizar.urlshortener.preview.application.LinkPreviewStatus
import es.unizar.urlshortener.preview.application.PreviewNotFoundException
import org.springframework.core.env.Environment
import org.springframework.dao.DataAccessException
import org.springframework.data.redis.core.StringRedisTemplate
import org.springframework.http.HttpStatus
import org.springframework.scheduling.annotation.Async
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import org.springframework.transaction.event.TransactionalEventListener
import org.springframework.web.server.ResponseStatusException
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

@Component
class PreviewStreams(
    private val previews: GetLinkPreview,
    private val redis: StringRedisTemplate,
    private val environment: Environment,
) {
    private val streams = ConcurrentHashMap<SseEmitter, String>()

    @Synchronized
    fun open(hash: String): SseEmitter {
        if (previews.findByHash(hash) == null) throw PreviewNotFoundException(hash)
        if (streams.size >= MAX_STREAMS) throw ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "Too many preview streams")
        val emitter = SseEmitter(60_000L)
        streams[emitter] = hash
        emitter.onCompletion { streams.remove(emitter) }
        emitter.onTimeout {
            streams.remove(emitter)
            emitter.complete()
        }
        emitter.onError { streams.remove(emitter) }
        sendSnapshot(emitter, hash)
        return emitter
    }

    @Async
    @TransactionalEventListener
    fun changed(event: PreviewChangedEvent) {
        if (environment.matchesProfiles("docker")) {
            try {
                redis.convertAndSend(CHANNEL, event.hash)
            } catch (_: DataAccessException) {
                push(event.hash)
            }
        } else {
            push(event.hash)
        }
    }

    @Synchronized
    fun push(hash: String) {
        streams.entries.filter { it.value == hash }.forEach { sendSnapshot(it.key, hash) }
    }

    @Scheduled(fixedDelay = 15_000)
    fun heartbeat() {
        streams.keys.forEach { emitter -> send(emitter) { emitter.send(SseEmitter.event().comment("keepalive")) } }
    }

    private fun sendSnapshot(
        emitter: SseEmitter,
        hash: String,
    ) {
        val preview = previews.findByHash(hash) ?: return
        send(emitter) {
            emitter.send(
                SseEmitter
                    .event()
                    .name("preview")
                    .id("$hash:${preview.status}")
                    .data(preview.toResponse()),
            )
            if (preview.status != LinkPreviewStatus.PENDING) {
                streams.remove(emitter)
                emitter.complete()
            }
        }
    }

    private fun send(
        emitter: SseEmitter,
        action: () -> Unit,
    ) {
        try {
            action()
        } catch (_: IOException) {
            streams.remove(emitter)
        } catch (_: IllegalStateException) {
            streams.remove(emitter)
        }
    }

    companion object {
        const val CHANNEL = "urlshortener:preview:changed"
        private const val MAX_STREAMS = 100
    }
}
