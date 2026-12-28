package com.tunemind.app.ui.feedback

import org.json.JSONObject
import java.io.IOException

internal const val DAY_MS = 86_400_000L
internal const val MESSAGE_LIMIT = 2000
internal val experiences = linkedMapOf("loving" to "Loving it", "okay" to "It’s okay", "problems" to "Having problems")
internal val topics = linkedMapOf("bug" to "Something isn’t working", "tracking" to "Music tracking problem",
    "confusing" to "Something is confusing", "idea" to "Feature suggestion", "love" to "Something I love", "other" to "Other")

internal data class Invitation(val nextAt: Long = 0, val submitted: Boolean = false) {
    fun eligible(now: Long, installed: Long, plays: Int, safe: Boolean): Boolean =
        safe && !submitted && now >= nextAt && now - installed >= 180_000 &&
            (plays > 0 || now - installed >= DAY_MS)
    fun seen(now: Long) = copy(nextAt = now + 7 * DAY_MS)
    fun dismissed(now: Long) = copy(nextAt = now + 30 * DAY_MS)
}

internal data class Reply(val id: String, val experience: String, val category: String,
    val message: String, val followUp: Boolean) {
    fun valid() = experience in experiences && category in topics && message.length <= MESSAGE_LIMIT && '\u0000' !in message
    fun payload(version: String): String = JSONObject().put("id",id).put("category",category)
        .put("experience",experience).put("message",message.trim()).put("app_version",version)
        .put("follow_up",followUp).toString()
}

internal enum class Receipt(val explanation: String) {
    STORED(""), INVALID("Check your selections and message."),
    SESSION("Your session expired. Sign in again to send feedback."),
    EMAIL("We couldn’t verify your email. Turn off follow-up or verify your account email."),
    LIMITED("You’ve sent several reports. Please try again in an hour."),
    OFFLINE("We couldn’t connect. Check your connection and retry."),
    UNCONFIRMED("We couldn’t confirm delivery. Please retry.")
}

internal suspend fun deliver(reply: Reply, version: String, token: suspend (Boolean) -> String,
    post: (String, String) -> Pair<Int, String>): Receipt {
    if (!reply.valid()) return Receipt.INVALID
    val payload = reply.payload(version)
    try {
        for (refresh in listOf(false, true)) {
            val bearer = token(refresh)
            if (bearer.isBlank()) return Receipt.SESSION
            val (status, body) = post(bearer, payload)
            if (status == 401 && !refresh) continue
            return when (status) {
                200 -> if (runCatching {
                    val json = JSONObject(body)
                    json.opt("persisted") == true && json.optString("id") == reply.id
                }.getOrDefault(false)) Receipt.STORED else Receipt.UNCONFIRMED
                400 -> Receipt.INVALID
                401, 403 -> Receipt.SESSION
                422 -> Receipt.EMAIL
                429 -> Receipt.LIMITED
                else -> Receipt.UNCONFIRMED
            }
        }
    } catch (cancel: kotlinx.coroutines.CancellationException) {
        throw cancel
    } catch (_: IOException) {
        return Receipt.OFFLINE
    } catch (_: Exception) {
        return Receipt.UNCONFIRMED
    }
    return Receipt.SESSION
}
