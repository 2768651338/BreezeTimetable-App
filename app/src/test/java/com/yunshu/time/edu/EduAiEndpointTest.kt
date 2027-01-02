package com.yunshu.time.edu

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class EduAiEndpointTest {
    @Test
    fun requiresHttpsAndRejectsEmbeddedCredentialsAndQuery() {
        assertThrows(IllegalArgumentException::class.java) { EduAiEndpointConfig.parseBaseUrl("http://api.example/v1") }
        assertThrows(IllegalArgumentException::class.java) {
            EduAiEndpointConfig.parseBaseUrl("https://user:secret@api.example/v1")
        }
        assertThrows(IllegalArgumentException::class.java) {
            EduAiEndpointConfig.parseBaseUrl("https://api.example/v1?token=secret")
        }
        assertThrows(IllegalArgumentException::class.java) {
            EduAiEndpointConfig.parseBaseUrl("https://api.example/v1#fragment")
        }
    }

    @Test
    fun completesOpenAiPathWithoutChangingConfiguredBasePath() {
        assertEquals(
            "https://api.example/custom/v1/chat/completions",
            EduAiEndpointConfig.completionUrl("https://api.example/custom/v1/").toString()
        )
        assertEquals(
            "https://api.example/custom/v1/chat/completions",
            EduAiEndpointConfig.completionUrl("https://api.example/custom/v1/chat/completions").toString()
        )
    }

    @Test
    fun parsesCompatibleResponseAndRefusesTruncatedOrInvalidPayload() {
        val response = """
            {"choices":[{"finish_reason":"stop","message":{"content":"{\"courses\":[{\"courseName\":\"高数\",\"dayIndex\":1,\"sections\":{\"start\":1,\"end\":2},\"weeks\":[{\"start\":1,\"end\":16}]}]}"}}]}
        """.trimIndent()
        val output = EduAiEndpointClient.decodeCompletion(response)
        assertTrue(output.contains("高数"))
        assertThrows(IllegalStateException::class.java) {
            EduAiEndpointClient.decodeCompletion("""{"choices":[{"finish_reason":"length","message":{"content":"{}"}}]}""")
        }
        assertThrows(IllegalStateException::class.java) {
            EduAiEndpointClient.decodeCompletion("""{"choices":[{"message":{"content":"upstream-secret-error"}}]}""")
        }
    }

    @Test
    fun configStringNeverPrintsApiKey() {
        val config = EduAiEndpointConfig("https://api.example/v1", "model", "sk-secret")
        assertTrue(config.toString().contains("[REDACTED]"))
        assertTrue(!config.toString().contains("sk-secret"))
    }
}
