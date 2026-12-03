package es.unizar.urlshortener.analytics.adapters.web

import es.unizar.urlshortener.problemResponse
import org.springframework.http.HttpMethod
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.server.ServerHttpRequest
import org.springframework.http.server.ServerHttpResponse
import org.springframework.stereotype.Component
import org.springframework.web.socket.WebSocketHandler
import org.springframework.web.socket.server.HandshakeInterceptor
import org.springframework.web.util.WebUtils
import tools.jackson.databind.ObjectMapper
import java.util.Base64

/** Preserve the HTTP error contract before an upgrade, including same-origin checks. */
@Component
class StatsHandshakeInterceptor(
    private val mapper: ObjectMapper,
) : HandshakeInterceptor {
    override fun beforeHandshake(
        request: ServerHttpRequest,
        response: ServerHttpResponse,
        wsHandler: WebSocketHandler,
        attributes: MutableMap<String, Any>,
    ): Boolean {
        val failure = rejection(request) ?: return true
        response.setStatusCode(failure.first)
        response.headers.contentType = MediaType.APPLICATION_PROBLEM_JSON
        if (failure.first == HttpStatus.METHOD_NOT_ALLOWED) response.headers.allow = setOf(HttpMethod.GET)
        if (failure.first == HttpStatus.UPGRADE_REQUIRED) response.headers.set("Sec-WebSocket-Version", "13")
        val body = problemResponse(failure.first, failure.second, request.uri.path).body
        mapper.writeValue(response.body, body)
        return false
    }

    private fun rejection(request: ServerHttpRequest): Pair<HttpStatus, String>? {
        val headers = request.headers
        return when {
            request.method != HttpMethod.GET -> HttpStatus.METHOD_NOT_ALLOWED to "WebSocket requires GET"
            !runCatching { WebUtils.isSameOrigin(request) }.getOrDefault(false) ->
                HttpStatus.FORBIDDEN to
                    "A same-origin connection is required"
            !headers.getFirst("Upgrade").equals("websocket", ignoreCase = true) ||
                headers.connection.none { it.equals("upgrade", ignoreCase = true) } ->
                HttpStatus.BAD_REQUEST to "WebSocket upgrade headers are required"
            headers.getFirst("Sec-WebSocket-Version") != "13" -> HttpStatus.UPGRADE_REQUIRED to "WebSocket version 13 is required"
            !validKey(headers.getFirst("Sec-WebSocket-Key")) -> HttpStatus.BAD_REQUEST to "A valid Sec-WebSocket-Key is required"
            else -> null
        }
    }

    private fun validKey(key: String?): Boolean =
        key != null && runCatching { Base64.getDecoder().decode(key).size == 16 }.getOrDefault(false)

    override fun afterHandshake(
        request: ServerHttpRequest,
        response: ServerHttpResponse,
        wsHandler: WebSocketHandler,
        exception: Exception?,
    ) = Unit
}
