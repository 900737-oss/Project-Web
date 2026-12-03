package es.unizar.urlshortener

import com.sun.net.httpserver.HttpServer
import es.unizar.urlshortener.analytics.application.GetLinkStats
import es.unizar.urlshortener.clicks.ClickLoggedEvent
import es.unizar.urlshortener.links.application.CreateShortUrl
import es.unizar.urlshortener.links.application.RedirectShortUrl
import es.unizar.urlshortener.preview.application.FetchLinkPreview
import es.unizar.urlshortener.preview.application.GetLinkPreview
import org.awaitility.Awaitility.await
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.context.ApplicationEventPublisher
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.support.TransactionTemplate
import tools.jackson.databind.json.JsonMapper
import java.io.BufferedReader
import java.net.InetSocketAddress
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.net.http.WebSocket
import java.time.Duration
import java.time.Instant
import java.util.concurrent.CompletableFuture
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class RealtimeTransportTests {
    @LocalServerPort
    var port: Int = 0

    @Autowired lateinit var links: CreateShortUrl

    @Autowired lateinit var redirects: RedirectShortUrl

    @Autowired lateinit var fetch: FetchLinkPreview

    @Autowired lateinit var previews: GetLinkPreview

    @Autowired lateinit var stats: GetLinkStats

    @Autowired lateinit var events: ApplicationEventPublisher

    @Autowired lateinit var json: JsonMapper

    @Autowired lateinit var transactionManager: PlatformTransactionManager

    @Test
    fun `sse sends pending and pushes ready after the fetch without a second request`() {
        val page = page()
        try {
            val target = "http://127.0.0.1:${page.address.port}/"
            val hash = links.create(target).hash
            await().atMost(Duration.ofSeconds(5)).until { previews.findByHash(hash) != null }
            val response = openEvents(hash)
            assertEquals(200, response.statusCode())
            assertTrue(
                response
                    .headers()
                    .firstValue("Content-Type")
                    .orElse("")
                    .startsWith("text/event-stream"),
            )
            response.body().bufferedReader().use { reader ->
                assertEquals("PENDING", json.readTree(nextEvent(reader)).get("status").asText())
                fetch.fetch(hash, target)
                val ready = json.readTree(nextEvent(reader))
                assertEquals("READY", ready.get("status").asText())
                assertEquals("SSE story", ready.get("title").asText())
            }
        } finally {
            page.stop(0)
        }
    }

    private fun page(): HttpServer =
        HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/") { exchange ->
                val body = "<html><title>SSE story</title></html>".toByteArray()
                exchange.sendResponseHeaders(200, body.size.toLong())
                exchange.responseBody.use { it.write(body) }
            }
            start()
        }

    private fun openEvents(hash: String): HttpResponse<java.io.InputStream> =
        HttpClient.newHttpClient().send(
            HttpRequest.newBuilder(URI("http://localhost:$port/api/preview/$hash/events")).header("Accept", "text/event-stream").build(),
            HttpResponse.BodyHandlers.ofInputStream(),
        )

    private fun nextEvent(reader: BufferedReader): String =
        CompletableFuture
            .supplyAsync {
                generateSequence { reader.readLine() }.first { it.startsWith("data:") }.removePrefix("data:")
            }.get(5, TimeUnit.SECONDS)

    @Test
    fun `websocket commands and committed click updates travel in both directions`() {
        val hash = links.create("https://example.com/live").hash
        await().atMost(Duration.ofSeconds(5)).until { stats.findByHash(hash) != null }
        val messages = SocketMessages()
        val socket =
            HttpClient
                .newHttpClient()
                .newWebSocketBuilder()
                .buildAsync(URI("ws://localhost:$port/api/stats/live/socket"), messages)
                .get(5, TimeUnit.SECONDS)
        try {
            subscribe(socket, messages, hash)
            redirects.redirect(hash)
            assertEquals(1, json.readTree(messages.next()).get("totalClicks").asInt())
            assertDuplicateClick(messages, hash)
            unsubscribe(socket, messages, hash)
        } finally {
            socket.sendClose(WebSocket.NORMAL_CLOSURE, "test complete").join()
        }
    }

    private fun subscribe(
        socket: WebSocket,
        messages: SocketMessages,
        hash: String,
    ) {
        socket.sendText("not json", true).join()
        assertEquals(
            400,
            json
                .readTree(messages.next())
                .get("problem")
                .get("status")
                .asInt(),
        )
        socket.sendText("""{"action":"subscribe","hash":"$hash"}""", true).join()
        assertEquals(0, json.readTree(messages.next()).get("totalClicks").asInt())
    }

    private fun assertDuplicateClick(
        messages: SocketMessages,
        hash: String,
    ) {
        val duplicate = ClickLoggedEvent(hash, Instant.now())
        TransactionTemplate(transactionManager).executeWithoutResult {
            events.publishEvent(duplicate)
            events.publishEvent(duplicate)
        }
        await().atMost(Duration.ofSeconds(5)).until { stats.findByHash(hash)?.totalClicks == 2L }
        assertEquals(2, json.readTree(messages.next()).get("totalClicks").asInt())
    }

    private fun unsubscribe(
        socket: WebSocket,
        messages: SocketMessages,
        hash: String,
    ) {
        socket.sendText("""{"action":"unsubscribe","hash":"$hash"}""", true).join()
        assertEquals("unsubscribed", json.readTree(messages.next()).get("type").asText())
        redirects.redirect(hash)
        await().atMost(Duration.ofSeconds(5)).until { stats.findByHash(hash)?.totalClicks == 3L }
        assertNull(messages.queue.poll(300, TimeUnit.MILLISECONDS))
        socket.sendText("""{"action":"ping"}""", true).join()
        assertEquals("pong", json.readTree(messages.next()).get("type").asText())
    }

    private class SocketMessages : WebSocket.Listener {
        val queue = LinkedBlockingQueue<String>()
        private val fragments = StringBuilder()

        override fun onOpen(webSocket: WebSocket) {
            webSocket.request(1)
        }

        override fun onText(
            webSocket: WebSocket,
            data: CharSequence,
            last: Boolean,
        ): CompletableFuture<Void>? {
            fragments.append(data)
            if (last) {
                queue.add(fragments.toString())
                fragments.setLength(0)
            }
            webSocket.request(1)
            return null
        }

        fun next(): String = queue.poll(5, TimeUnit.SECONDS) ?: error("No WebSocket message arrived")
    }
}
