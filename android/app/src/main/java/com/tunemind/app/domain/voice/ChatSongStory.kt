package com.tunemind.app.domain.voice

import org.json.JSONArray
import org.json.JSONObject

data class ChatSongStory(
    val songId: String,
    val title: String,
    val year: Int?,
    val relations: List<Relation>
) {
    data class Relation(
        val subject: String,
        val kind: String,
        val target: String,
        val provenance: String,
        val sourceApi: String?,
        val sourceId: String? = null,
        val sourceUrl: String? = null
    )

    fun toJson(): JSONObject = JSONObject().apply {
        put("song", JSONObject().put("id", songId).put("title", title).put("year", year))
        put("relations", encodeRelations(relations))
    }

    companion object {
        fun fromJson(json: JSONObject?): ChatSongStory? {
            val song = json?.optJSONObject("song") ?: return null
            val songId = song.text("id") ?: return null
            val title = song.text("title") ?: return null
            val year = song.optInt("year").takeIf { it > 0 }
            return ChatSongStory(songId, title, year, decodeRelations(json.optJSONArray("relations")))
        }

        internal fun decodeRelations(edges: JSONArray?): List<Relation> = buildList {
            for (i in 0 until minOf(edges?.length() ?: 0, 18)) {
                val edge = edges?.optJSONObject(i) ?: continue
                val subject = edge.text("subject") ?: continue
                val kind = edge.text("relation") ?: continue
                val target = edge.text("object") ?: continue
                val provenance = edge.text("provenance") ?: continue
                add(Relation(subject, kind, target, provenance, edge.text("source_api"),
                    edge.text("source_id"), edge.text("source_url")))
            }
        }

        internal fun encodeRelations(relations: List<Relation>) = JSONArray().apply {
            relations.forEach { edge ->
                put(JSONObject()
                    .put("subject", edge.subject)
                    .put("relation", edge.kind)
                    .put("object", edge.target)
                    .put("provenance", edge.provenance)
                    .put("source_api", edge.sourceApi)
                    .put("source_id", edge.sourceId)
                    .put("source_url", edge.sourceUrl))
            }
        }

        private fun JSONObject.text(key: String): String? =
            (opt(key) as? String)?.trim()?.takeIf { it.isNotEmpty() }
    }
}

data class ChatConnections(val path: List<String>, val relations: List<ChatSongStory.Relation>) {
    fun toJson(): JSONObject = JSONObject()
        .put("path", JSONArray(path))
        .put("relations", ChatSongStory.encodeRelations(relations))

    companion object {
        fun fromJson(json: JSONObject?): ChatConnections? {
            json ?: return null
            val nodes = json.optJSONArray("path")
            val path = (0 until minOf(nodes?.length() ?: 0, 6)).mapNotNull { nodes?.opt(it) as? String }
            return ChatConnections(path, ChatSongStory.decodeRelations(json.optJSONArray("relations")))
                .takeIf { it.path.isNotEmpty() || it.relations.isNotEmpty() }
        }
    }
}
