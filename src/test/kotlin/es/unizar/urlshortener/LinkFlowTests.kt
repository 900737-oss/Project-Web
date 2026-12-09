package es.unizar.urlshortener

import com.jayway.jsonpath.JsonPath.read
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.http.MediaType.APPLICATION_FORM_URLENCODED
import org.springframework.http.MediaType.APPLICATION_PROBLEM_JSON
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.MvcResult
import org.springframework.test.web.servlet.ResultActions
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.content
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.header
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import java.util.concurrent.TimeUnit

@SpringBootTest
@AutoConfigureMockMvc
class LinkFlowTests {
    @Autowired
    lateinit var mockMvc: MockMvc

    @Test
    fun `create then redirect updates stats`() {
        val create =
            mockMvc
                .perform(
                    post("/api/link")
                        .contentType(APPLICATION_FORM_URLENCODED)
                        .param("url", "https://example.com/seed"),
                ).andExpect(status().isCreated)
                .andExpect(jsonPath("$.hash").isString)
                .andReturn()

        assertPublicUrlMatchesLocation(create)

        val hash = read<String>(create.response.contentAsString, "$.hash")

        mockMvc
            .perform(get("/$hash"))
            .andExpect(status().isTemporaryRedirect)
            .andExpect(header().string("Location", "https://example.com/seed"))

        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        var ok = false
        while (System.nanoTime() < deadline) {
            val result = mockMvc.perform(get("/api/stats/$hash")).andReturn()
            if (result.response.status == 200 && result.response.contentAsString.contains("\"totalClicks\":1")) {
                ok = true
                break
            }
            Thread.sleep(100)
        }
        assert(ok) { "link stats did not reach totalClicks=1 within timeout" }
    }

    @Test
    fun `invalid blank and missing urls return problem details`() {
        val path = "/api/link"
        listOf("not a url", "   ").forEach { url ->
            val request = post(path).contentType(APPLICATION_FORM_URLENCODED).param("url", url)
            assertProblem(mockMvc.perform(request), 400, path)
        }
        assertProblem(mockMvc.perform(post(path).contentType(APPLICATION_FORM_URLENCODED)), 400, path)
    }

    @Test
    fun `unknown hash is not found`() {
        listOf("/missing-hash", "/api/stats/missing-hash").forEach { path ->
            assertProblem(mockMvc.perform(get(path)), 404, path)
        }
    }

    private fun assertProblem(
        response: ResultActions,
        code: Int,
        path: String,
    ) {
        response
            .andExpect(status().`is`(code))
            .andExpect(content().contentTypeCompatibleWith(APPLICATION_PROBLEM_JSON))
            .andExpect(jsonPath("$.type").isString)
            .andExpect(jsonPath("$.title").isString)
            .andExpect(jsonPath("$.status").value(code))
            .andExpect(jsonPath("$.detail").isString)
            .andExpect(jsonPath("$.instance").value(path))
    }

    private fun assertPublicUrlMatchesLocation(create: MvcResult) {
        val location = create.response.getHeader("Location")

        assertEquals(
            location,
            read<String>(create.response.contentAsString, "$.url"),
        )
    }
}
