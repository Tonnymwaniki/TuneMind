package com.tunemind.app.domain.voice

import com.tunemind.app.domain.execution.PlaylistTrackInput
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.json.JSONObject
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal data class DetectiveAnswer(
    val message: String, val tracks: List<PlaylistTrackInput>, val nextClue: String?,
    val limited: Boolean, val research: ResearchAnswer?,
    val heardLyrics: String? = null, val detectedLanguage: String? = null,
    val followupQuestion: String? = null,
    val smartChips: List<String> = emptyList(),
    val matchedEngines: List<String> = emptyList(),
    val extractedClues: Map<String, String> = emptyMap(),
    val heardClueText: String? = null
)

internal class DetectiveError(val explanation: String) : IOException(explanation)

private fun failure(status: Int, code: String = "") = DetectiveError(when {
    status == 401 -> "Sign in again to search."
    status == 429 || code.contains("LIMIT") || code.contains("QUOTA") || code.contains("FAIR_USE") ->
        "You’ve reached a search limit. Try again later."
    status == 402 || status == 403 -> "Check your Research Chat access and try again."
    else -> "Couldn’t finish the search. Keep your clues and try again."
})

internal suspend fun streamDetective(
    client: OkHttpClient, request: Request, progress: (String) -> Unit,
    parse: (JSONObject) -> DetectiveAnswer
): DetectiveAnswer = suspendCancellableCoroutine { cont ->
    val call = client.newCall(request)
    cont.invokeOnCancellation { call.cancel() }
    call.enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) {
            if (cont.isActive) cont.resumeWithException(e)
        }

        override fun onResponse(call: Call, response: Response) {
            try {
                response.use {
                    if (!it.isSuccessful) throw failure(it.code)
                    val reader = it.body?.charStream()?.buffered() ?: throw failure(0)
                    while (cont.isActive) {
                        val line = reader.readLine() ?: throw failure(0)
                        if (line.isBlank()) continue
                        val event = JSONObject(line)
                        when (event.optString("type")) {
                            "status" -> progress(event.optString("label"))
                            "error" -> throw failure(event.optInt("statusCode"), event.optString("code"))
                            "result" -> {
                                cont.resume(parse(event.getJSONObject("payload")))
                                return
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                if (cont.isActive) cont.resumeWithException(e)
            }
        }
    })
}
