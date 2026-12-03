package es.unizar.urlshortener

import com.jayway.jsonpath.JsonPath.read
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.http.MediaType.APPLICATION_FORM_URLENCODED
import org.springframework.http.MediaType.APPLICATION_PROBLEM_JSON
import org.springframework.mock.web.MockServletContext
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.content
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

@SpringBootTest(properties = ["urlshortener.admin.token=test-admin-token"])
@AutoConfigureMockMvc
class HttpContractTests {
    @Autowired
    lateinit var mvc: MockMvc

    @Test
    fun `validation and framework rejections have complete problem bodies`() {
        problem(post("/api/link").contentType(APPLICATION_FORM_URLENCODED).param("url", "   "), 400)
        problem(post("/api/link").contentType(APPLICATION_FORM_URLENCODED).param("url", "broken"), 400)
        problem(post("/api/link").contentType(APPLICATION_FORM_URLENCODED), 400)
        problem(post("/api/link").contentType("application/json").content("{}"), 415)
        problem(post("/api/link").contentType(APPLICATION_FORM_URLENCODED).param("url", "https://example.com").accept("text/plain"), 406)
        problem(get("/missing-contract"), 404)
        problem(get("/api/stats/missing-contract"), 404)
        problem(get("/api/link/missing-contract"), 404)
        problem(get("/api/preview/missing-contract/events"), 404)
    }

    @Test
    fun `deactivation errors use the same contract`() {
        val hash = create()
        problem(post("/api/link/$hash/deactivate"), 401)
        problem(post("/api/link/$hash/deactivate").header("X-Admin-Token", "wrong"), 401)
        mvc.perform(post("/api/link/$hash/deactivate").header("X-Admin-Token", "test-admin-token")).andExpect(status().isNoContent)
        problem(get("/$hash"), 410)
    }

    @Test
    fun `websocket handshake rejections follow the HTTP problem contract`() {
        problem(get("/api/stats/live/socket"), 400)
        problem(get("/api/stats/live/socket").header("Origin", "https://different.example"), 403)
        val upgrade = get("/api/stats/live/socket").header("Upgrade", "websocket").header("Connection", "Upgrade")
        problem(upgrade, 426)
        val invalidKey =
            get("/api/stats/live/socket")
                .header("Upgrade", "websocket")
                .header("Connection", "Upgrade")
                .header("Sec-WebSocket-Version", "13")
                .header("Sec-WebSocket-Key", "bad-key")
        problem(invalidKey, 400)
    }

    @Test
    fun `metadata revalidates without recording clicks and changes etag on deactivation`() {
        val hash = create()
        val initial =
            mvc
                .perform(get("/api/link/$hash"))
                .andExpect(status().isOk)
                .andReturn()
                .response
        val etag = initial.getHeader("ETag")!!
        assertEquals("no-cache", initial.getHeader("Cache-Control"))
        val cached = mvc.perform(get("/api/link/$hash").header("If-None-Match", etag)).andExpect(status().isNotModified).andReturn()
        assertEquals("", cached.response.contentAsString)
        mvc.perform(get("/api/link/$hash").header("If-None-Match", "W/$etag")).andExpect(status().isNotModified)
        mvc.perform(post("/api/link/$hash/deactivate").header("X-Admin-Token", "test-admin-token")).andExpect(status().isNoContent)
        val changed =
            mvc
                .perform(get("/api/link/$hash").header("If-None-Match", etag))
                .andExpect(status().isOk)
                .andExpect(jsonPath("$.active").value(false))
                .andReturn()
                .response
        assertNotEquals(etag, changed.getHeader("ETag"))
        problem(get("/$hash"), 410)
    }

    private fun create(): String {
        val response =
            mvc
                .perform(post("/api/link").contentType(APPLICATION_FORM_URLENCODED).param("url", "https://example.com"))
                .andExpect(status().isCreated)
                .andReturn()
                .response
        return read(response.contentAsString, "$.hash")
    }

    private fun problem(
        request: MockHttpServletRequestBuilder,
        expected: Int,
    ) {
        val instance = request.buildRequest(MockServletContext()).requestURI
        mvc
            .perform(request)
            .andExpect(status().`is`(expected))
            .andExpect(content().contentTypeCompatibleWith(APPLICATION_PROBLEM_JSON))
            .andExpect(jsonPath("$.type").isNotEmpty)
            .andExpect(jsonPath("$.title").isNotEmpty)
            .andExpect(jsonPath("$.status").value(expected))
            .andExpect(jsonPath("$.detail").isNotEmpty)
            .andExpect(jsonPath("$.instance").value(instance))
    }
}
