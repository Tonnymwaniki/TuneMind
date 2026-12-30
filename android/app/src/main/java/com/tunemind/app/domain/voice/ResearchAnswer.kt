package com.tunemind.app.domain.voice

import com.tunemind.app.provider.RecordingLinks
import org.json.JSONObject

// Display-only. Never include this payload in stored conversations, model context or analytics.
data class ResearchAnswer(val text: String, val links: List<String>, val suggestions: List<String>) {
    companion object {
        fun parse(json: JSONObject?): ResearchAnswer? {
            json ?: return null
            val text = json.optString("text")
            val sources = json.optJSONArray("links") ?: return null
            val links = List(sources.length()) { sources.optString(it) }
            val html = json.optJSONArray("suggestions") ?: return null
            val suggestions = List(html.length()) { html.optString(it) }
            if (text.isBlank() || links.isEmpty() || links.any { RecordingLinks.safeHost(it) == null } ||
                suggestions.isEmpty() || suggestions.any { it.isBlank() || it.length > 120000 }) return null
            return ResearchAnswer(text, links, suggestions)
        }
    }
}
