package es.unizar.urlshortener.links

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MvcResult

internal fun assertQrProblem(
    result: MvcResult,
    expectedStatus: Int,
    expectedTitle: String,
) {
    assertEquals(expectedStatus, result.response.status)
    assertProblemContentType(result.response.contentType)
    assertProblemBody(result.response.contentAsString, expectedStatus, expectedTitle)
}

private fun assertProblemContentType(rawContentType: String?) {
    val contentType =
        requireNotNull(rawContentType) {
            "Problem Detail response has no Content-Type"
        }

    assertEquals(
        MediaType.APPLICATION_PROBLEM_JSON_VALUE,
        contentType.substringBefore(';').trim(),
    )

    assertFalse(
        MediaType.IMAGE_PNG.isCompatibleWith(MediaType.parseMediaType(contentType)),
        "A Problem Detail response must not be image/png",
    )
}

private fun assertProblemBody(
    body: String,
    expectedStatus: Int,
    expectedTitle: String,
) {
    assertTrue(!jsonStringField(body, "type").isNullOrBlank(), "Missing Problem Detail field: type")
    assertEquals(expectedTitle, jsonStringField(body, "title"))
    assertTrue(!jsonStringField(body, "detail").isNullOrBlank(), "Missing Problem Detail field: detail")
    assertTrue(!jsonStringField(body, "instance").isNullOrBlank(), "Missing Problem Detail field: instance")

    val statusPattern = Regex("\"status\"\\s*:\\s*$expectedStatus(?:\\s*[,}])")
    assertTrue(
        statusPattern.containsMatchIn(body),
        "Problem Detail body does not contain status=$expectedStatus: $body",
    )
}

private fun jsonStringField(
    body: String,
    field: String,
): String? {
    val pattern = Regex("\"${Regex.escape(field)}\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"")
    return pattern.find(body)?.groupValues?.get(1)
}
