package com.tunemind.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.progressSemantics
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.RocketLaunch
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tunemind.app.billing.BillingUiState
import com.tunemind.app.billing.TuneMindBillingManager
import com.tunemind.app.billing.TuneMindTier
import com.tunemind.app.ui.components.StudioDestinationRow
import com.tunemind.app.ui.components.StudioHairlineDivider
import com.tunemind.app.ui.components.StudioScreenPage
import com.tunemind.app.ui.components.StudioSectionHeader
import com.tunemind.app.ui.theme.LocalAdaptiveTheme
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

/**
 * Dedicated Subscription & Usage screen reachable from Profile and Settings.
 * Shows current plan status, live monthly AI usage bars, 1-tap Pro -> Ultra upgrade,
 * and clean Google Play management actions.
 */
@Composable
fun SubscriptionManagementScreen(
    billingState: BillingUiState,
    signedIn: Boolean,
    onBack: () -> Unit,
    onOpenPlans: () -> Unit,
    onUpgradeToUltra: () -> Unit,
    onPurchaseBoost: (String) -> Unit = {},
    onRestore: () -> Unit,
    onManageInPlay: () -> Unit,
    onRefreshAccess: suspend () -> BillingUiState,
    showUsageFirst: Boolean = false
) {
    val theme = LocalAdaptiveTheme.current
    val scope = rememberCoroutineScope()
    var refreshing by remember { mutableStateOf(false) }
    var feedback by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(signedIn) {
        if (signedIn) {
            onRefreshAccess()
        }
    }

    val isSubscribed = billingState.hasActivePremiumAccess
    val isPro = isSubscribed && billingState.tier == TuneMindTier.PRO
    val isUltra = isSubscribed && billingState.tier == TuneMindTier.ULTRA

    val reviewing = billingState.hasReviewerAccess
    val trial = billingState.hasActiveTrial
    val awaitingAccess = signedIn && !billingState.entitlementConfirmed
    val planTitle = when {
        awaitingAccess -> "Checking access"
        trial -> "7-day free trial"
        reviewing -> "Ultra · Reviewer access"
        isUltra -> "TuneMind Ultra"
        isPro -> "TuneMind Pro"
        else -> "TuneMind Free"
    }

    val formattedDate = remember(billingState.premiumAccessUntilMs) {
        if (billingState.premiumAccessUntilMs > 0L) {
            DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(billingState.premiumAccessUntilMs))
        } else null
    }

    val ultraPlan = remember(billingState.plans) {
        billingState.plans.firstOrNull { it.productId == TuneMindBillingManager.PRODUCT_ULTRA_MONTHLY }
    }

    StudioScreenPage(title = "Subscription & Usage", onBack = onBack) {
        if (showUsageFirst && isSubscribed) SubscriptionAiUsage(billingState, showDaily = true)
        // ── 1. CURRENT PLAN CARD ──
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(theme.cardSurface.copy(alpha = 0.72f))
                .border(
                    width = 1.dp,
                    color = if (isSubscribed) theme.primaryAccent.copy(alpha = 0.35f) else Color.White.copy(alpha = 0.10f),
                    shape = RoundedCornerShape(16.dp)
                )
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        text = "CURRENT PLAN",
                        color = theme.secondaryText,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 1.sp
                    )
                    Text(
                        text = planTitle,
                        color = theme.primaryText,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(
                            if (isSubscribed) theme.primaryAccent.copy(alpha = 0.16f)
                            else Color.White.copy(alpha = 0.08f)
                        )
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        if (isSubscribed) {
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint = theme.primaryAccent,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                        Text(
                            text = if (awaitingAccess) "Pending" else if (isSubscribed) "Active" else "Free",
                            color = if (isSubscribed) theme.primaryAccent else theme.secondaryText,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }

            val planSubtext = when {
                awaitingAccess -> "Connect to the internet to confirm your current plan."
                trial -> "Your free trial ends on $formattedDate. It won’t renew automatically."
                reviewing -> {
                    val ends = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
                        .format(Date(billingState.reviewer!!.expiresAtMs))
                    val paid = if (isPro && formattedDate != null) {
                        if (billingState.autoRenewing) " Your Google Play Pro plan renews on $formattedDate."
                        else " Your Google Play Pro plan ends on $formattedDate."
                    } else ""
                    "Complimentary access ends $ends. It won’t renew.$paid"
                }
                isSubscribed && formattedDate != null ->
                    if (billingState.autoRenewing) "Renews on $formattedDate via Google Play"
                    else "Active until $formattedDate"
                isSubscribed -> "All three TuneMind AI features are unlocked on this account."
                else -> "Listening history, Song Cards, Vault & Wraps are free forever. Upgrade to unlock TuneMind AI."
            }
            Text(
                text = planSubtext,
                color = theme.secondaryText,
                fontSize = 13.sp,
                lineHeight = 19.sp
            )

            if (!isSubscribed && !awaitingAccess) {
                Spacer(modifier = Modifier.height(2.dp))
                Button(
                    onClick = onOpenPlans,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFFFAFAFA),
                        contentColor = Color(0xFF0B0B0F)
                    )
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        modifier = Modifier.size(17.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "View Pro & Ultra plans",
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }

        if (!showUsageFirst && isSubscribed) SubscriptionAiUsage(billingState, showDaily = false)

        // ── 3. UPGRADE TO ULTRA / NEED MORE USAGE (FOR PRO USERS) ──
        if (isPro && !reviewing) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(theme.primaryAccent.copy(alpha = 0.09f))
                    .border(1.dp, theme.primaryAccent.copy(alpha = 0.35f), RoundedCornerShape(16.dp))
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.RocketLaunch,
                        contentDescription = null,
                        tint = theme.primaryAccent,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "Need more usage?",
                        color = theme.primaryText,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                Text(
                    text = "Upgrade to TuneMind Ultra for 75 Voice minutes (+45 min) and 300 Research Chat requests (+180) every month. Google Play applies prorated credit automatically.",
                    color = theme.secondaryText,
                    fontSize = 13.sp,
                    lineHeight = 19.sp
                )

                val ultraReady = billingState.playPurchasesEnabled &&
                    ultraPlan?.isPlayProductReady == true &&
                    !billingState.isLoading
                val upgradeLabel = if (ultraPlan?.isPlayProductReady == true) {
                    "Upgrade to Ultra · ${ultraPlan.formattedPrice}/mo"
                } else {
                    "Upgrade to TuneMind Ultra"
                }

                Button(
                    enabled = signedIn && ultraReady,
                    onClick = onUpgradeToUltra,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFFFAFAFA),
                        contentColor = Color(0xFF0B0B0F),
                        disabledContainerColor = Color.White.copy(alpha = 0.12f),
                        disabledContentColor = Color.White.copy(alpha = 0.45f)
                    )
                ) {
                    if (billingState.isLoading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(17.dp),
                            strokeWidth = 2.dp,
                            color = Color(0xFF0B0B0F)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                    }
                    Text(
                        text = upgradeLabel,
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        } else if (isUltra) {
            Text(
                text = "You're on TuneMind Ultra — our highest monthly AI allowance. Allowances reset automatically each billing cycle.",
                color = theme.secondaryText,
                fontSize = 13.sp,
                lineHeight = 19.sp
            )
        }

        // ── 3B. BUY MORE USAGE (GOOGLE PLAY ONE-TIME BOOST PACKS) ──
        val readyBoostPacks = remember(billingState.boostPacks) {
            billingState.boostPacks.filter { it.isPlayProductReady }
        }
        if (isSubscribed && !reviewing && billingState.playPurchasesEnabled && readyBoostPacks.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                StudioSectionHeader("Buy more usage")
                Text(
                    text = "One-time packs valid for 30 days. Used automatically whenever you hit a daily, weekly, or monthly cap.",
                    color = theme.secondaryText,
                    fontSize = 12.5.sp,
                    lineHeight = 18.sp
                )
                readyBoostPacks.forEach { pack ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(theme.cardSurface.copy(alpha = 0.58f))
                            .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(14.dp))
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(pack.title, color = theme.primaryText, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold)
                            Text(pack.subtitle, color = theme.secondaryText, fontSize = 12.sp, lineHeight = 16.sp)
                        }
                        Button(
                            enabled = signedIn && !billingState.isLoading,
                            onClick = { onPurchaseBoost(pack.productId) },
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color(0xFFFAFAFA),
                                contentColor = Color(0xFF0B0B0F)
                            )
                        ) {
                            Text(pack.formattedPrice, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }

        // Inline status/feedback banner
        val statusText = feedback ?: billingState.statusMessage
        if (!statusText.isNullOrBlank()) {
            Text(
                text = statusText,
                color = theme.primaryAccent,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium
            )
        }

        // ── 4. BILLING & ACCOUNT ACTIONS ──
        Column(modifier = Modifier.fillMaxWidth()) {
            StudioSectionHeader("Billing & account")
            Spacer(modifier = Modifier.height(6.dp))
            StudioHairlineDivider()

            StudioDestinationRow(
                title = "Compare plans",
                subtitle = "See Pro & Ultra allowances and switch plans",
                onClick = onOpenPlans
            )

            if (signedIn && (!reviewing || billingState.hasPaidAccess)) {
                if (billingState.hasPaidAccess) {
                    StudioHairlineDivider()
                    StudioDestinationRow(
                        title = "Manage in Google Play",
                        subtitle = "Payment method, renewal date, or cancellation",
                        onClick = onManageInPlay
                    )
                }
                StudioHairlineDivider()
                StudioDestinationRow(
                    title = "Restore purchases",
                    subtitle = "Sync an existing Google Play subscription to this account",
                    onClick = onRestore
                )
            }

            if (signedIn) {
                StudioHairlineDivider()
                StudioDestinationRow(
                    title = if (refreshing) "Refreshing status…" else "Refresh membership status",
                    subtitle = "Re-check your active plan and remaining allowance",
                    onClick = {
                        if (!refreshing) {
                            refreshing = true
                            feedback = null
                            scope.launch {
                                try {
                                    val updated = onRefreshAccess()
                                    feedback = when {
                                        !updated.entitlementConfirmed -> "Couldn’t verify access. Check your connection and try again."
                                        updated.hasActiveTrial -> "Your 7-day free trial is active."
                                        updated.hasReviewerAccess -> "Complimentary Ultra reviewer access is active."
                                        updated.hasPaidAccess ->
                                            "${if (updated.tier == TuneMindTier.ULTRA) "TuneMind Ultra" else "TuneMind Pro"} verified and up to date."
                                        else -> "Account synced — currently on TuneMind Free."
                                    }
                                } finally {
                                    refreshing = false
                                }
                            }
                        }
                    }
                )
            }
            StudioHairlineDivider()
        }

        Spacer(modifier = Modifier.height(12.dp))
    }
}

@Composable
private fun SubscriptionAiUsage(billingState: BillingUiState, showDaily: Boolean) {
    val theme = LocalAdaptiveTheme.current
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        StudioSectionHeader(if (showDaily) "AI usage today" else "AI usage")

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(theme.cardSurface.copy(alpha = 0.55f))
                .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(16.dp))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            val voice = selectAiUsageMeter(
                showDaily, billingState.dailyVoiceMinutesLimit, billingState.dailyVoiceMinutesUsed,
                billingState.monthlyVoiceMinutesLimit, billingState.monthlyVoiceMinutesUsed
            )
            val voiceDailyLimitSec = billingState.dailyVoiceMinutesLimit * 60
            val voiceDailyUsedSec = if (billingState.dailyVoiceSecondsUsed > 0) billingState.dailyVoiceSecondsUsed else billingState.dailyVoiceMinutesUsed * 60
            val voiceWeekLimitSec = billingState.weeklyVoiceMinutesLimit * 60
            val voiceWeekUsedSec = if (billingState.weeklyVoiceSecondsUsed > 0) billingState.weeklyVoiceSecondsUsed else billingState.weeklyVoiceMinutesUsed * 60
            val voiceMonthLimitSec = billingState.monthlyVoiceMinutesLimit * 60
            val voiceMonthUsedSec = if (billingState.monthlyVoiceSecondsUsed > 0) billingState.monthlyVoiceSecondsUsed else billingState.monthlyVoiceMinutesUsed * 60

            val voiceSecMeter = selectAiUsageMeter(
                showDaily, voiceDailyLimitSec, voiceDailyUsedSec,
                voiceMonthLimitSec, voiceMonthUsedSec
            )
            val voiceMonthLeftSec = (voiceMonthLimitSec - voiceMonthUsedSec).coerceAtLeast(0)
            val voiceDetail = when {
                voiceSecMeter.limit == 0 -> "Allowance unavailable"
                voiceSecMeter.daily -> "${formatVoiceDuration(voiceSecMeter.used)} of ${billingState.dailyVoiceMinutesLimit}m used today · ${formatVoiceDuration(voiceMonthLeftSec)} left this month"
                billingState.weeklyVoiceMinutesLimit in 1 until billingState.monthlyVoiceMinutesLimit -> {
                    val todayLeftSec = (voiceDailyLimitSec - voiceDailyUsedSec).coerceAtLeast(0)
                    val weekLeftSec = (voiceWeekLimitSec - voiceWeekUsedSec).coerceAtLeast(0)
                    "Today: ${formatVoiceDuration(todayLeftSec)}/${billingState.dailyVoiceMinutesLimit}m · Week: ${formatVoiceDuration(weekLeftSec)}/${billingState.weeklyVoiceMinutesLimit}m · Month: ${formatVoiceDuration(voiceMonthLeftSec)}/${billingState.monthlyVoiceMinutesLimit}m"
                }
                else -> "${formatVoiceDuration(voiceSecMeter.used)} of ${billingState.monthlyVoiceMinutesLimit}m used this month"
            }
            UsageMeterRow(
                label = "Autonomous Voice AI",
                remainingLabel = "${formatVoiceDuration(voiceSecMeter.remaining)} left" + if (voiceSecMeter.daily) " today" else "",
                detailLabel = voiceDetail,
                progress = voiceSecMeter.progress
            )

            StudioHairlineDivider()

            val chat = selectAiUsageMeter(
                showDaily, billingState.dailyAgentLimit, billingState.dailyAgentUsed,
                billingState.monthlyAgentLimit, billingState.monthlyAgentUsed
            )
            val chatMonthLeft = (billingState.monthlyAgentLimit - billingState.monthlyAgentUsed).coerceAtLeast(0)
            val chatDetail = when {
                chat.limit == 0 -> "Allowance unavailable"
                chat.daily -> "${chat.used} of ${chat.limit} requests used today · $chatMonthLeft requests left this month"
                billingState.weeklyAgentLimit in 1 until chat.limit -> {
                    val todayLeft = (billingState.dailyAgentLimit - billingState.dailyAgentUsed).coerceAtLeast(0)
                    val weekLeft = (billingState.weeklyAgentLimit - billingState.weeklyAgentUsed).coerceAtLeast(0)
                    "Today: $todayLeft/${billingState.dailyAgentLimit} · Week: $weekLeft/${billingState.weeklyAgentLimit} · Month: $chatMonthLeft/${chat.limit}"
                }
                else -> "${chat.used} of ${chat.limit} requests used this month"
            }
            UsageMeterRow(
                label = "Music Research Chat",
                remainingLabel = "${chat.remaining} left" + if (chat.daily) " today" else "",
                detailLabel = chatDetail,
                progress = chat.progress
            )

            StudioHairlineDivider()

            val forYouDailyLimit = billingState.dailyForYouRefreshLimit.coerceAtLeast(1)
            val forYouDailyUsed = billingState.dailyForYouRefreshesUsed.coerceIn(0, forYouDailyLimit)
            val forYouStatus = if (forYouDailyUsed < forYouDailyLimit) "Today's drop ready" else "Used today · resets tomorrow"

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "For You & Wildcards",
                        color = theme.primaryText,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "17 daily picks (5 Familiar · 5 Balanced · 5 Explore + 2 Wildcards)",
                        color = theme.secondaryText,
                        fontSize = 12.sp
                    )
                }
                Text(
                    text = forYouStatus,
                    color = theme.primaryAccent,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium
                )
            }

            if (billingState.hasAnyBoostBalance) {
                StudioHairlineDivider()
                Text(
                    text = "Bonus balance: ${billingState.boostVoiceMinutesRemaining} min Voice · ${billingState.boostResearchRemaining} Chat requests",
                    color = theme.primaryAccent,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        }
    }
}

internal data class AiUsageMeter(val daily: Boolean, val limit: Int, val used: Int) {
    val remaining: Int get() = limit - used
    val progress: Float get() = if (limit > 0) used.toFloat() / limit else 0f
}

internal fun selectAiUsageMeter(
    showDaily: Boolean,
    dailyLimit: Int,
    dailyUsed: Int,
    monthlyLimit: Int,
    monthlyUsed: Int
): AiUsageMeter {
    val daily = showDaily && dailyLimit > 0
    val limit = (if (daily) dailyLimit else monthlyLimit).coerceAtLeast(0)
    val used = (if (daily) dailyUsed else monthlyUsed).coerceIn(0, limit)
    return AiUsageMeter(daily, limit, used)
}

private fun formatVoiceDuration(totalSeconds: Int): String {
    val safe = totalSeconds.coerceAtLeast(0)
    val mins = safe / 60
    val secs = safe % 60
    return when {
        mins == 0 -> "${secs}s"
        secs == 0 -> "${mins}m"
        else -> "${mins}m ${secs}s"
    }
}

@Composable
private fun UsageMeterRow(
    label: String,
    remainingLabel: String,
    detailLabel: String,
    progress: Float
) {
    val theme = LocalAdaptiveTheme.current
    val clamped = progress.coerceIn(0f, 1f)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                modifier = Modifier.weight(1f).padding(end = 8.dp),
                color = theme.primaryText,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = remainingLabel,
                textAlign = TextAlign.End,
                color = theme.primaryAccent,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .progressSemantics(clamped)
                .height(6.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(Color.White.copy(alpha = 0.10f))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(clamped)
                    .height(6.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(theme.primaryAccent)
            )
        }
        Text(
            text = detailLabel,
            color = theme.secondaryText,
            fontSize = 12.sp
        )
    }
}
