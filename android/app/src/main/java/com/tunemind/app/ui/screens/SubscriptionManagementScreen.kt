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
    onRefreshAccess: suspend () -> BillingUiState
) {
    val theme = LocalAdaptiveTheme.current
    val scope = rememberCoroutineScope()
    var refreshing by remember { mutableStateOf(false) }
    var feedback by remember { mutableStateOf<String?>(null) }

    val isSubscribed = billingState.hasActivePremiumAccess
    val isPro = isSubscribed && billingState.tier == TuneMindTier.PRO
    val isUltra = isSubscribed && billingState.tier == TuneMindTier.ULTRA
    val isPayHeroLegacy = billingState.billingSource == "payhero"

    val planTitle = when {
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
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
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
                            text = if (isSubscribed) "Active" else "Free",
                            color = if (isSubscribed) theme.primaryAccent else theme.secondaryText,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }

            val planSubtext = when {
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

            if (!isSubscribed) {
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

        // ── 2. AI USAGE (DAILY · WEEKLY · MONTHLY) ──
        if (isSubscribed) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                StudioSectionHeader("AI usage")

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(theme.cardSurface.copy(alpha = 0.55f))
                        .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(16.dp))
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    val voiceMonthLimit = billingState.monthlyVoiceMinutesLimit.coerceAtLeast(1)
                    val voiceMonthUsed = billingState.monthlyVoiceMinutesUsed.coerceIn(0, voiceMonthLimit)
                    val voiceMonthLeft = (voiceMonthLimit - voiceMonthUsed).coerceAtLeast(0)
                    val voiceDayLeft = (billingState.dailyVoiceMinutesLimit - billingState.dailyVoiceMinutesUsed).coerceAtLeast(0)
                    val voiceWeekLeft = (billingState.weeklyVoiceMinutesLimit - billingState.weeklyVoiceMinutesUsed).coerceAtLeast(0)
                    val voicePacing = if (billingState.weeklyVoiceMinutesLimit > 0 && billingState.weeklyVoiceMinutesLimit < voiceMonthLimit) {
                        "Today: $voiceDayLeft/${billingState.dailyVoiceMinutesLimit} min · Week: $voiceWeekLeft/${billingState.weeklyVoiceMinutesLimit} min · Month: $voiceMonthLeft/$voiceMonthLimit min"
                    } else {
                        "$voiceMonthUsed of $voiceMonthLimit minutes used this month"
                    }

                    UsageMeterRow(
                        label = "Autonomous Voice AI",
                        remainingLabel = "$voiceMonthLeft min left",
                        detailLabel = voicePacing,
                        progress = voiceMonthUsed.toFloat() / voiceMonthLimit.toFloat()
                    )

                    StudioHairlineDivider()

                    val chatMonthLimit = billingState.monthlyAgentLimit.coerceAtLeast(1)
                    val chatMonthUsed = billingState.monthlyAgentUsed.coerceIn(0, chatMonthLimit)
                    val chatMonthLeft = (chatMonthLimit - chatMonthUsed).coerceAtLeast(0)
                    val chatDayLeft = (billingState.dailyAgentLimit - billingState.dailyAgentUsed).coerceAtLeast(0)
                    val chatWeekLeft = (billingState.weeklyAgentLimit - billingState.weeklyAgentUsed).coerceAtLeast(0)
                    val chatPacing = if (billingState.weeklyAgentLimit > 0 && billingState.weeklyAgentLimit < chatMonthLimit) {
                        "Today: $chatDayLeft/${billingState.dailyAgentLimit} · Week: $chatWeekLeft/${billingState.weeklyAgentLimit} · Month: $chatMonthLeft/$chatMonthLimit"
                    } else {
                        "$chatMonthUsed of $chatMonthLimit requests used this month"
                    }

                    UsageMeterRow(
                        label = "Music Research Chat",
                        remainingLabel = "$chatMonthLeft left",
                        detailLabel = chatPacing,
                        progress = chatMonthUsed.toFloat() / chatMonthLimit.toFloat()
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
                                text = "1 personalized drop per day (up to 15 songs)",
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

        // ── 3. UPGRADE TO ULTRA / NEED MORE USAGE (FOR PRO USERS) ──
        if (isPro && !isPayHeroLegacy) {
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
                    text = "Upgrade to TuneMind Ultra for 36 Voice minutes (+21 min) and 60 Research Chat requests (+35) every month. Google Play applies prorated credit automatically.",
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
        if (isSubscribed && !isPayHeroLegacy && billingState.playPurchasesEnabled && readyBoostPacks.isNotEmpty()) {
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

            if (signedIn && !isPayHeroLegacy) {
                StudioHairlineDivider()
                StudioDestinationRow(
                    title = "Manage in Google Play",
                    subtitle = "Payment method, renewal date, or cancellation",
                    onClick = onManageInPlay
                )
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
                                        updated.hasActivePremiumAccess ->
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
                color = theme.primaryText,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = remainingLabel,
                color = theme.primaryAccent,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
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
