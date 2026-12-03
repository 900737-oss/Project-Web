package es.unizar.urlshortener.analytics.adapters.web

import es.unizar.urlshortener.analytics.LinkStatsChangedEvent
import es.unizar.urlshortener.analytics.application.GetLinkStats
import es.unizar.urlshortener.analytics.application.LinkStats
import org.springframework.core.env.Environment
import org.springframework.dao.DataAccessException
import org.springframework.data.redis.core.StringRedisTemplate
import org.springframework.scheduling.annotation.Async
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import org.springframework.transaction.event.TransactionalEventListener
import org.springframework.web.socket.CloseStatus
import org.springframework.web.socket.PingMessage
import org.springframework.web.socket.TextMessage
import org.springframework.web.socket.WebSocketSession
import org.springframework.web.socket.handler.ConcurrentWebSocketSessionDecorator
import org.springframework.web.socket.handler.TextWebSocketHandler
import tools.jackson.databind.ObjectMapper
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

data class StatsCommand(
    val action: String = "",
    val hash: String = "",
)

/** Bidirectional commands and event-driven snapshots; no timer polls the database. */
@Component
class StatsWebSocketHandler(
    private val stats: GetLinkStats,
    private val mapper: ObjectMapper,
    private val redis: StringRedisTemplate,
    private val environment: Environment,
) : TextWebSocketHandler() {
    private val clients = ConcurrentHashMap<String, StatsSession>()

    @Synchronized
    override fun afterConnectionEstablished(session: WebSocketSession) {
        if (clients.size >= MAX_CLIENTS) {
            session.close(CloseStatus.SERVICE_OVERLOAD)
            return
        }
        session.textMessageSizeLimit = 2_048
        clients[session.id] = StatsSession(ConcurrentWebSocketSessionDecorator(session, 10_000, 65_536))
    }

    override fun handleTextMessage(
        session: WebSocketSession,
        message: TextMessage,
    ) {
        val client = clients[session.id] ?: return
        val command = runCatching { mapper.readValue(message.payload, StatsCommand::class.java) }.getOrNull()
        if (command == null) {
            sendError(client, 400, "Expected a JSON command")
            return
        }
        synchronized(client) { handleCommand(client, command) }
    }

    private fun handleCommand(
        client: StatsSession,
        command: StatsCommand,
    ) {
        when (command.action) {
            "subscribe" -> subscribe(client, command.hash)
            "unsubscribe" -> {
                client.hashes.remove(command.hash)
                client.last.remove(command.hash)
                send(client, mapOf("type" to "unsubscribed", "hash" to command.hash))
            }
            "snapshot" -> snapshot(client, command.hash)
            "ping" -> send(client, mapOf("type" to "pong"))
            else -> sendError(client, 400, "Supported actions: subscribe, unsubscribe, snapshot, ping")
        }
    }

    private fun subscribe(
        client: StatsSession,
        hash: String,
    ) {
        if (client.hashes.size >= MAX_SUBSCRIPTIONS && hash !in client.hashes) {
            sendError(client, 429, "Too many subscriptions")
        } else if (stats.findByHash(hash) == null) {
            sendError(client, 404, "No stats are stored for $hash")
        } else {
            client.hashes.add(hash)
            snapshot(client, hash)
        }
    }

    private fun snapshot(
        client: StatsSession,
        hash: String,
        changedOnly: Boolean = false,
    ) {
        val current = stats.findByHash(hash)
        if (current == null) {
            sendError(client, 404, "No stats are stored for $hash")
            return
        }
        if (changedOnly && client.last[hash] == current) return
        client.last[hash] = current
        send(client, mapOf("type" to "stats", "hash" to hash, "totalClicks" to current.totalClicks, "active" to current.active))
    }

    @Async
    @TransactionalEventListener
    fun changed(event: LinkStatsChangedEvent) {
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

    fun push(hash: String) {
        clients.values.forEach { client ->
            synchronized(client) {
                if (hash in client.hashes) snapshot(client, hash, changedOnly = true)
            }
        }
    }

    @Scheduled(fixedDelay = 20_000)
    fun heartbeat() {
        clients.values.forEach { client ->
            try {
                client.session.sendMessage(PingMessage())
            } catch (_: IOException) {
                clients.remove(client.session.id)
            }
        }
    }

    override fun afterConnectionClosed(
        session: WebSocketSession,
        status: CloseStatus,
    ) {
        clients.remove(session.id)
    }

    override fun handleTransportError(
        session: WebSocketSession,
        exception: Throwable,
    ) {
        clients.remove(session.id)
        if (session.isOpen) session.close(CloseStatus.SERVER_ERROR)
    }

    private fun sendError(
        client: StatsSession,
        status: Int,
        detail: String,
    ) {
        send(
            client,
            mapOf(
                "type" to "error",
                "problem" to
                    mapOf(
                        "type" to "urn:urlshortener:problem:http-$status",
                        "title" to "Stats command rejected",
                        "status" to status,
                        "detail" to detail,
                        "instance" to "/api/stats/live/socket",
                    ),
            ),
        )
    }

    private fun send(
        client: StatsSession,
        body: Any,
    ) {
        try {
            client.session.sendMessage(TextMessage(mapper.writeValueAsString(body)))
        } catch (_: IOException) {
            clients.remove(client.session.id)
        }
    }

    private class StatsSession(
        val session: WebSocketSession,
    ) {
        val hashes: MutableSet<String> = mutableSetOf()
        val last: MutableMap<String, LinkStats> = mutableMapOf()
    }

    companion object {
        const val CHANNEL = "urlshortener:stats:changed"
        private const val MAX_CLIENTS = 100
        private const val MAX_SUBSCRIPTIONS = 20
    }
}
