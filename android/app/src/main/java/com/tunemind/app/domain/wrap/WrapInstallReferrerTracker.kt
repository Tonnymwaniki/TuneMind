package com.tunemind.app.domain.wrap

import android.content.Context
import android.net.Uri
import android.util.Log
import com.android.installreferrer.api.InstallReferrerClient
import com.android.installreferrer.api.InstallReferrerStateListener
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Privacy-preserving Google Play Install Referrer attribution.
 *
 * Reads the Play Store install referrer string ONCE on first install to measure
 * organic TuneMind Wrap campaign attribution (e.g., utm_source=wrap&utm_campaign=tunemind_sundays)
 * without device fingerprinting or PII.
 */
object WrapInstallReferrerTracker {
    private const val TAG = "WrapReferrer"
    private const val PREFS = "tunemind_wrap_attribution"
    private const val KEY_CHECKED = "install_referrer_checked"
    private const val KEY_CAMPAIGN = "install_campaign_id"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun checkOnceAsync(context: Context) {
        val appCtx = context.applicationContext
        val prefs = appCtx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (prefs.getBoolean(KEY_CHECKED, false)) return

        runCatching {
            val client = InstallReferrerClient.newBuilder(appCtx).build()
            client.startConnection(object : InstallReferrerStateListener {
                override fun onInstallReferrerSetupFinished(responseCode: Int) {
                    runCatching {
                        if (responseCode == InstallReferrerClient.InstallReferrerResponse.OK) {
                            val raw = client.installReferrer?.installReferrer.orEmpty()
                            val parsed = Uri.parse("https://tunemind.co/?$raw")
                            val source = parsed.getQueryParameter("utm_source").orEmpty()
                            val campaign = parsed.getQueryParameter("utm_campaign").orEmpty()
                            val contentSlug = parsed.getQueryParameter("utm_content").orEmpty()
                            if (source.equals("wrap", ignoreCase = true) || campaign.contains("tunemind", ignoreCase = true)) {
                                prefs.edit().putString(KEY_CAMPAIGN, campaign.ifBlank { "tunemind_wrap" }).apply()
                                scope.launch {
                                    WrapPublicShareClient.trackGrowthEvent(
                                        context = appCtx,
                                        eventType = "attributable_install",
                                        shareSlug = contentSlug.takeIf { it.isNotBlank() },
                                        campaignId = campaign.ifBlank { "tunemind_wrap" },
                                    )
                                }
                            }
                            prefs.edit().putBoolean(KEY_CHECKED, true).apply()
                        } else if (responseCode == InstallReferrerClient.InstallReferrerResponse.FEATURE_NOT_SUPPORTED) {
                            prefs.edit().putBoolean(KEY_CHECKED, true).apply()
                        }
                    }.onFailure { err ->
                        Log.w(TAG, "InstallReferrer parse error: ${err.message}")
                    }
                    runCatching { client.endConnection() }
                }

                override fun onInstallReferrerServiceDisconnected() = Unit
            })
        }
    }
}
