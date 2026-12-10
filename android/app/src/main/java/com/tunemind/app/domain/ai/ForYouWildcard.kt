package com.tunemind.app.domain.ai

import android.content.Context
import com.tunemind.app.BuildConfig
import com.tunemind.app.billing.TuneMindBillingManager
import com.tunemind.app.data.auth.TuneMindAuthSessionManager
import com.tunemind.app.domain.network.BackendEndpointManager
import java.time.Instant
import java.util.TimeZone
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

enum class WildcardRegion(val code: String, val label: String) {
    GLOBAL("GLOBAL", "Global"),
    KENYA("KE", "Kenya"),
    NIGERIA("NG", "Nigeria"),
    SOUTH_AFRICA("ZA", "South Africa"),
    UK("GB", "UK"),
    US("US", "US");

    companion object {
        fun fromCode(raw: String?): WildcardRegion =
            entries.firstOrNull { it.code.equals(raw?.trim(), ignoreCase = true) } ?: GLOBAL
    }
}

data class WildcardTrack(val rank: Int, val title: String, val artist: String)

data class ForYouWildcard(
    val status: String,
    val nextReleaseAt: Instant,
    val region: WildcardRegion = WildcardRegion.GLOBAL,
    val year: Int? = null,
    val chart: String? = null,
    val sourceUrl: String? = null,
    val tracks: List<WildcardTrack> = emptyList()
)

object ForYouWildcardClient {
    private const val PREFS = "tunemind_for_you_wildcard_prefs"
    private const val KEY_REGION = "wildcard_region"
    private val client = OkHttpClient.Builder().callTimeout(12, TimeUnit.SECONDS).build()

    fun getSelectedRegion(context: Context): WildcardRegion {
        val code = context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_REGION, WildcardRegion.GLOBAL.code)
        return WildcardRegion.fromCode(code)
    }

    fun setSelectedRegion(context: Context, region: WildcardRegion) {
        context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_REGION, region.code)
            .apply()
    }

    suspend fun load(
        context: Context,
        reveal: Boolean,
        region: WildcardRegion = getSelectedRegion(context)
    ): ForYouWildcard? = withContext(Dispatchers.IO) {
        val billing = TuneMindBillingManager.getInstance(context)
        if (!billing.state.value.hasActivePremiumAccess) return@withContext null
        val token = TuneMindAuthSessionManager.getInstance(context).getAccessToken()
        if (token.isBlank()) return@withContext null
        val baseUrl = BackendEndpointManager.getActiveHttpBaseUrl(context).ifBlank { BuildConfig.TUNEMIND_BASE_URL }
            .trimEnd('/')
        if (baseUrl.isBlank()) return@withContext null
        val body = JSONObject()
            .put("timezone", TimeZone.getDefault().id)
            .put("reveal", reveal)
            .put("region", region.code)
        val request = Request.Builder().url("$baseUrl/api/v1/discovery/wildcard")
            .header("Authorization", "Bearer $token")
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .build()
        client.newCall(request).execute().use { response ->
            val json = JSONObject(response.body?.string().orEmpty())
            if (response.code == 402) json.optJSONObject("entitlement")?.let(billing::applyEntitlementJson)
            if (!response.isSuccessful) return@withContext null
            val tracks = json.optJSONArray("tracks")
            val first = tracks?.optJSONObject(0)
            ForYouWildcard(
                status = json.getString("status"),
                nextReleaseAt = Instant.parse(json.getString("nextReleaseAt")),
                region = WildcardRegion.fromCode(json.optString("region", region.code)),
                year = first?.optInt("year")?.takeIf { it > 0 },
                chart = first?.optString("chart")?.takeIf { it.isNotBlank() },
                sourceUrl = first?.optString("sourceUrl")?.takeIf { it.startsWith("https://") },
                tracks = List(tracks?.length() ?: 0) { index ->
                    val track = tracks!!.getJSONObject(index)
                    WildcardTrack(track.getInt("rank"), track.getString("title"), track.getString("artist"))
                }
            )
        }
    }
}
