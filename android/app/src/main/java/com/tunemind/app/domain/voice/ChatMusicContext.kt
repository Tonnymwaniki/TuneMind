package com.tunemind.app.domain.voice

import org.json.JSONArray
import org.json.JSONObject

data class ChatEraSnapshot(
    val year: Int,
    val region: String,
    val coverage: String,
    val charts: List<ChartRow>
) {
    data class ChartRow(val chart: String, val rank: Int, val title: String, val artist: String, val source: String)

    fun toJson() = JSONObject().put("year", year).put("region", region).put("coverage", coverage)
        .put("charts", JSONArray(charts.map { row ->
            JSONObject().put("chart", row.chart).put("rank", row.rank).put("title", row.title)
                .put("artist", row.artist).put("source_url", row.source)
        }))

    companion object {
        fun decode(items: JSONArray?): List<ChatEraSnapshot> = jsonObjects(items, 3).mapNotNull { item ->
            val year = item.optInt("year")
            if (year !in 1900..2100) return@mapNotNull null
            val charts = jsonObjects(item.optJSONArray("charts"), 24).mapNotNull { row ->
                val title = row.optString("title").takeIf { it.isNotBlank() } ?: return@mapNotNull null
                ChartRow(row.optString("chart"), row.optInt("rank"), title, row.optString("artist"), row.optString("source_url"))
            }
            ChatEraSnapshot(year, item.optString("region", "GLOBAL"), item.optString("coverage", "none"), charts)
        }
    }
}

data class ChatMusicMoment(val id: String, val title: String, val note: String, val date: String?) {
    fun toJson() = JSONObject().put("id", id).put("title", title).put("note", note).put("happened_on", date)

    companion object {
        fun decode(items: JSONArray?): List<ChatMusicMoment> = jsonObjects(items, 200).mapNotNull { item ->
            val id = item.optString("id").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            ChatMusicMoment(
                id, item.optString("title"), item.optString("note"),
                (item.opt("happened_on") as? String)?.takeIf { it.isNotBlank() }
            )
        }
    }
}

private fun jsonObjects(items: JSONArray?, limit: Int): List<JSONObject> =
    (0 until minOf(items?.length() ?: 0, limit)).mapNotNull { items?.optJSONObject(it) }
