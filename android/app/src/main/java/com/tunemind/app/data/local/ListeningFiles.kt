package com.tunemind.app.data.local

import android.util.JsonWriter
import com.tunemind.app.domain.memory.ListeningRange
import com.tunemind.app.domain.model.TrackIdentityResolver
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.json.JSONObject
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest

enum class ListeningFileFormat(val label: String, val mime: String, val extension: String) {
    JSON("JSON", "application/json", "json"),
    CSV("CSV", "text/csv", "csv"),
    JSONL("JSON Lines", "application/x-ndjson", "jsonl")
}

data class ListeningImportPreview(
    val batch: String,
    val rows: List<CrossAppPlayLogEntity>,
    val rejected: Int
)

object ListeningFiles {
    private const val format = "tunemind-listening-1"
    private const val maxBytes = 16 * 1024 * 1024
    private val headers = listOf("format", "id", "title", "artist", "album", "played_at_ms", "estimated_ms", "source", "was_skipped")

    suspend fun export(dao: ListeningHistoryDao, output: OutputStream, file: ListeningFileFormat, range: ListeningRange) {
        output.bufferedWriter(Charsets.UTF_8).use { writer ->
            val json = if (file == ListeningFileFormat.JSON) JsonWriter(writer) else null
            json?.beginObject()?.name("format")?.value(format)?.name("plays")?.beginArray()
            if (file == ListeningFileFormat.CSV) writer.appendLine(headers.joinToString(","))
            if (file == ListeningFileFormat.JSONL) writer.appendLine(JSONObject().put("format", format).toString())
            var beforeMs = range.endMs
            var beforeId = ""
            while (true) {
                currentCoroutineContext().ensureActive()
                val rows = dao.page(range.startMs, range.endMs, "", "", "", beforeMs, beforeId, 400)
                for (row in rows) {
                    val data = exportRow(row)
                    when (file) {
                        ListeningFileFormat.CSV -> writer.appendLine(headers.joinToString(",") { column ->
                            csvCell(data.opt(column)?.takeUnless { it == JSONObject.NULL }?.toString().orEmpty())
                        })
                        ListeningFileFormat.JSONL -> writer.appendLine(data.toString())
                        ListeningFileFormat.JSON -> {
                            json!!.beginObject()
                            for (column in headers) {
                                json.name(column)
                                when (val value = data.opt(column)) {
                                    is Number -> json.value(value)
                                    is Boolean -> json.value(value)
                                    is String -> json.value(value)
                                    else -> json.nullValue()
                                }
                            }
                            json.endObject()
                        }
                    }
                }
                val last = rows.lastOrNull() ?: break
                if (rows.size < 400) break
                beforeMs = last.playedAtMs
                beforeId = last.playLogId
            }
            json?.endArray()?.endObject()?.flush()
        }
    }

    fun preview(input: InputStream, nowMs: Long = System.currentTimeMillis()): ListeningImportPreview {
        val bytes = input.use { stream ->
            val result = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            while (true) {
                val length = stream.read(buffer)
                if (length < 0) break
                require(result.size() + length <= maxBytes) { "Choose a TuneMind export smaller than 16 MB." }
                result.write(buffer, 0, length)
            }
            result.toByteArray()
        }
        val text = bytes.toString(Charsets.UTF_8).removePrefix("\uFEFF").trimStart()
        val rows = if (text.startsWith("{")) readJson(text) else readCsv(text)
        val batch = MessageDigest.getInstance("SHA-256").digest(bytes).take(12).joinToString("") {
            (it.toInt() and 255).toString(16).padStart(2, '0')
        }
        val mapped = rows.mapNotNull { parseRow(it, batch, nowMs) }
        val accepted = mapped.distinctBy { it.playLogId }
        return ListeningImportPreview(batch, accepted, rows.size - accepted.size)
    }

    private fun readJson(text: String): List<JSONObject> {
        val first = runCatching { JSONObject(text) }.getOrNull()
        if (first?.has("plays") == true) {
            require(first.optString("format") == format) { "Choose a TuneMind listening export." }
            val rows = first.getJSONArray("plays")
            return List(rows.length()) { index -> rows.optJSONObject(index) ?: JSONObject() }
        }
        val lines = text.lineSequence().filter { it.isNotBlank() }.iterator()
        require(lines.hasNext() && JSONObject(lines.next()).optString("format") == format) {
            "Choose a TuneMind listening export."
        }
        return lines.asSequence().map { runCatching { JSONObject(it) }.getOrDefault(JSONObject()) }.toList()
    }

    private fun readCsv(text: String): List<JSONObject> {
        val rows = csvRows(text)
        require(rows.firstOrNull() == headers) { "Choose a TuneMind listening CSV export." }
        return rows.drop(1).map { row ->
            val json = JSONObject()
            if (row.size == headers.size) headers.forEachIndexed { i, column ->
                val value = row[i]
                json.put(column, if (value.startsWith("'") && value.drop(1).firstOrNull() in listOf('=', '+', '-', '@', '\t', '\r')) value.drop(1) else value)
            }
            json
        }
    }

    private fun csvRows(text: String): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        val row = mutableListOf<String>()
        val cell = StringBuilder()
        var quoted = false
        var index = 0
        fun finishCell() {
            row.add(cell.toString())
            cell.clear()
        }
        fun finishRow() {
            finishCell()
            if (row.any { it.isNotEmpty() }) rows.add(row.toList())
            row.clear()
        }
        while (index < text.length) {
            val char = text[index]
            when {
                char == '"' && quoted && text.getOrNull(index + 1) == '"' -> { cell.append('"'); index++ }
                char == '"' -> quoted = !quoted
                !quoted && char == ',' -> finishCell()
                !quoted && (char == '\r' || char == '\n') -> {
                    finishRow()
                    if (char == '\r' && text.getOrNull(index + 1) == '\n') index++
                }
                else -> cell.append(char)
            }
            index++
        }
        require(!quoted) { "The CSV contains an unfinished quoted field." }
        if (cell.isNotEmpty() || row.isNotEmpty()) finishRow()
        return rows
    }

    private fun parseRow(row: JSONObject, batch: String, nowMs: Long): CrossAppPlayLogEntity? {
        if (row.optString("format") != format) return null
        val title = row.optString("title").trim().takeIf { it.isNotBlank() && it.length <= 500 } ?: return null
        val artist = row.optString("artist").trim().take(500)
        if (com.tunemind.app.media.MediaAdvertisementFilter.matches(title, artist, row.optString("source"), row.optString("track_id"))) return null
        val album = row.optString("album").trim().take(500)
        val timestamp = row.optLong("played_at_ms").takeIf { it in 1..nowMs } ?: return null
        val id = row.optString("id").takeIf { it.length in 1..240 && it.none(Char::isISOControl) } ?: return null
        val identity = TrackIdentityResolver.resolveCanonicalIdentity(title = title, artist = artist, album = album)
        return CrossAppPlayLogEntity(
            playLogId = id,
            canonicalTrackKey = TrackIdentityResolver.buildNormalizedMatchKey(title, artist),
            trackId = identity.trackId,
            recordingId = identity.recordingId,
            title = title, artist = artist, album = album,
            sourcePackage = "tunemind.import",
            sourceAppName = "File import",
            playedAtMs = timestamp,
            listenedMs = row.optLong("estimated_ms", 0).coerceIn(0, 86_400_000),
            wasSkipped = row.optBoolean("was_skipped"),
            importBatchId = batch
        )
    }

    private fun exportRow(row: CrossAppPlayLogEntity): JSONObject = JSONObject()
        .put("format", format)
        .put("id", row.playLogId)
        .put("title", row.title)
        .put("artist", row.artist)
        .put("album", row.album)
        .put("played_at_ms", row.playedAtMs)
        .put("estimated_ms", row.measuredPlaybackMs ?: row.listenedMs.takeIf { it > 0 && !row.playLogId.startsWith("sp_recent_") } ?: JSONObject.NULL)
        .put("source", row.sourceAppName)
        .put("was_skipped", row.wasSkipped)

    private fun csvCell(value: String): String {
        val safe = if (value.firstOrNull() in listOf('=', '+', '-', '@', '\t', '\r')) "'$value" else value
        return "\"" + safe.replace("\"", "\"\"") + "\""
    }
}
