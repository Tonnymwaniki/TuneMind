package com.tunemind.app.data.local

import com.tunemind.app.domain.voice.AgentChatMessage
import org.junit.Assert.assertEquals
import org.junit.Test

class ChatThreadRecordTest {
    @Test
    fun selectingReplyBranchRestoresOnlyItsAncestors() {
        val prompt = AgentChatMessage(id = "question", isUser = true, text = "Find a song")
        val first = AgentChatMessage(id = "first", isUser = false, text = "First answer", parentId = prompt.id)
        val second = AgentChatMessage(id = "second", isUser = false, text = "Regenerated answer", parentId = prompt.id)
        val followUp = AgentChatMessage(id = "follow-up", isUser = true, text = "Tell me its story", parentId = first.id)
        val thread = ChatThreadRecord("thread", "Find a song", 0, 0, listOf(prompt, first, second, followUp), second.id)

        assertEquals(listOf("question", "second"), thread.activePath().map { it.id })
        assertEquals(listOf("question", "first", "follow-up"), thread.activePath(followUp.id).map { it.id })
    }
}
