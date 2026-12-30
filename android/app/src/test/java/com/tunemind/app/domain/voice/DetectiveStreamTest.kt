package com.tunemind.app.domain.voice

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test

class DetectiveStreamTest {
    private val request = Request.Builder().url("https://example.invalid/chat-stream").build()
    private fun client(events: String) = OkHttpClient.Builder().addInterceptor {
        Response.Builder().request(it.request()).protocol(Protocol.HTTP_1_1).code(200)
            .message("OK").body(events.trimIndent().toResponseBody()).build()
    }.build()

    @Test fun receivesProgressAndUsesOnlyFinalPayload() = runBlocking {
        val updates = mutableListOf<String>()
        val api = client("""
            {"type":"status","label":"Comparing"}
            {"type":"ping"}
            {"type":"text_delta","text":"partial"}
            {"type":"result","payload":{"reply_text":"completed"}}
        """)
        val answer = streamDetective(api, request, { updates.add(it) }) {
            DetectiveAnswer(it.getString("reply_text"), emptyList(), null, false, null)
        }
        assertEquals("completed", answer.message)
        assertEquals(listOf("Comparing"), updates)
    }

    @Test fun quotaAndPartialStreamsDoNotProduceMatches() = runBlocking {
        listOf("""{"type":"error","statusCode":429}""", """{"type":"ping"}""").forEach { events ->
            val error = runCatching {
                streamDetective(client(events), request, {}) { error("No result expected") }
            }.exceptionOrNull()
            assertTrue(error is DetectiveError)
        }
    }
}
