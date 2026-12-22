package com.tunemind.app.ui.review

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.activity.ComponentActivity
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import com.google.android.play.core.review.ReviewManagerFactory
import java.util.concurrent.TimeUnit

internal class PlayStoreReview(private val activity: ComponentActivity) {
    private var reviewInProgress = false

    @Suppress("DEPRECATION")
    fun maybeLaunch(verifiedPlays: Int, canShow: () -> Boolean) {
        if (verifiedPlays < MIN_VERIFIED_PLAYS || reviewInProgress || !canShowNow(canShow)) return

        val prefs = activity.getSharedPreferences("tunemind_play_review", Context.MODE_PRIVATE)
        val firstInstallAt = try {
            activity.packageManager.getPackageInfo(activity.packageName, 0).firstInstallTime
        } catch (_: PackageManager.NameNotFoundException) {
            return
        }
        if (!isEligibleForPlayReview(
                now = System.currentTimeMillis(),
                firstInstallAt = firstInstallAt,
                verifiedPlays = verifiedPlays,
                lastLaunchAt = prefs.getLong(LAST_LAUNCH_AT, 0L)
            )
        ) return

        reviewInProgress = true
        val manager = ReviewManagerFactory.create(activity)
        manager.requestReviewFlow().addOnCompleteListener { request ->
            if (!request.isSuccessful || !canShowNow(canShow)) {
                reviewInProgress = false
                return@addOnCompleteListener
            }

            // Play does not report whether a dialog appeared or a rating was submitted.
            prefs.edit().putLong(LAST_LAUNCH_AT, System.currentTimeMillis()).apply()
            manager.launchReviewFlow(activity, request.result).addOnCompleteListener {
                reviewInProgress = false
            }
        }
    }

    private fun canShowNow(canShow: () -> Boolean): Boolean =
        activity.lifecycle.currentState == Lifecycle.State.RESUMED && activity.hasWindowFocus() && canShow()

    private companion object {
        const val LAST_LAUNCH_AT = "last_launch_at_ms"
    }
}

private const val MIN_VERIFIED_PLAYS = 20

internal fun isEligibleForPlayReview(
    now: Long,
    firstInstallAt: Long,
    verifiedPlays: Int,
    lastLaunchAt: Long
): Boolean = firstInstallAt > 0 &&
    now - firstInstallAt >= TimeUnit.DAYS.toMillis(7) &&
    verifiedPlays >= MIN_VERIFIED_PLAYS &&
    (lastLaunchAt == 0L || now - lastLaunchAt >= TimeUnit.DAYS.toMillis(90))

internal fun openPlayStoreListing(context: Context): Boolean {
    val url = "https://play.google.com/store/apps/details?id=${context.packageName}".toUri()
    val listing = Intent(Intent.ACTION_VIEW, url)
    try {
        context.startActivity(Intent(listing).setPackage("com.android.vending"))
    } catch (_: ActivityNotFoundException) {
        try {
            context.startActivity(listing)
        } catch (_: ActivityNotFoundException) {
            return false
        }
    }
    return true
}
