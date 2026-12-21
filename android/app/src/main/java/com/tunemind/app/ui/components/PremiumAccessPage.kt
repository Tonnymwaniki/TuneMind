package com.tunemind.app.ui.components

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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tunemind.app.billing.BillingUiState
import com.tunemind.app.billing.TuneMindTier
import com.tunemind.app.ui.theme.LocalAdaptiveTheme
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

/**
 * Full-screen, Play-Store-safe TuneMind Pro & Ultra screen.
 * Uses open-canvas editorial sections strictly governed by LocalAdaptiveTheme —
 * no dialog window bleed-through, no multi-color accents, and no stacked card clutter.
 */
@Composable
internal fun PremiumAccessPage(
    billingState: BillingUiState,
    signedIn: Boolean,
    reason: String?,
    onBack: () -> Unit,
    onCheckAccess: suspend () -> BillingUiState,
    onPurchase: (String) -> Unit,
    onRestore: () -> Unit,
    onManage: () -> Unit,
    onOpenRoadmap: () -> Unit = {}
) {
    val theme = LocalAdaptiveTheme.current
    val scope = rememberCoroutineScope()
    var checking by remember { mutableStateOf(false) }
    var refreshFeedback by remember { mutableStateOf<String?>(null) }

    val isSubscribed = billingState.hasActivePremiumAccess
    val tierLabel = when (billingState.tier) {
        TuneMindTier.ULTRA -> "TuneMind Ultra"
        TuneMindTier.PRO -> "TuneMind Pro"
        else -> "TuneMind Free"
    }

    val headline = when {
        !signedIn -> "Sign in to access TuneMind AI"
        isSubscribed -> "$tierLabel is active"
        billingState.hasAiFeatureAccess -> "Your account has AI access"
        !billingState.entitlementConfirmed -> "TuneMind AI plans"
        !billingState.premiumAiEnabled -> "TuneMind AI is opening soon"
        else -> "TuneMind Pro & Ultra"
    }

    val subtitle = when {
        isSubscribed -> "All three TuneMind AI features are active on this account."
        else -> "Lifetime stats, Song Cards, Fresh & Resting Vault, and Wraps stay free forever. Pro and Ultra unlock TuneMind AI."
    }

    StudioScreenPage(title = "TuneMind Premium", onBack = onBack) {
        // ── 1. EDITORIAL HEADER ──
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (isSubscribed) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = null,
                        tint = theme.primaryAccent,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "${tierLabel.uppercase()} ACTIVE",
                        color = theme.primaryAccent,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.8.sp
                    )
                }
            }

            Text(
                text = headline,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                color = theme.primaryText,
                fontSize = 26.sp,
                lineHeight = 32.sp,
                fontWeight = FontWeight.Bold
            )

            Text(
                text = subtitle,
                color = theme.secondaryText,
                fontSize = 14.5.sp,
                lineHeight = 21.sp
            )

            if (!reason.isNullOrBlank() && !isSubscribed) {
                Text(
                    text = reason,
                    color = theme.primaryAccent,
                    fontSize = 13.sp,
                    lineHeight = 19.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        }

        // ── 2. LIVE ALLOWANCES (SUBSCRIBED ONLY) ──
        if (isSubscribed) {
            val formattedExpiry = remember(billingState.premiumAccessUntilMs) {
                if (billingState.premiumAccessUntilMs > 0L) {
                    DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(billingState.premiumAccessUntilMs))
                } else null
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(theme.cardSurface.copy(alpha = 0.72f))
                    .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(14.dp))
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Your monthly allowance",
                        color = theme.primaryText,
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    if (formattedExpiry != null) {
                        Text(
                            text = "Until $formattedExpiry",
                            color = theme.secondaryText,
                            fontSize = 12.sp
                        )
                    }
                }
                val voiceMonthLeft = (billingState.monthlyVoiceMinutesLimit - billingState.monthlyVoiceMinutesUsed).coerceAtLeast(0)
                val chatMonthLeft = (billingState.monthlyAgentLimit - billingState.monthlyAgentUsed).coerceAtLeast(0)
                StudioHairlineDivider()
                AllowanceLine(
                    label = "Autonomous Voice AI",
                    detail = "$voiceMonthLeft of ${billingState.monthlyVoiceMinutesLimit} minutes left this month"
                )
                AllowanceLine(
                    label = "Music Research Chat",
                    detail = "$chatMonthLeft of ${billingState.monthlyAgentLimit} requests left this month"
                )
                AllowanceLine(
                    label = "For You & Wildcards",
                    detail = "One personalized drop per day, with up to 15 songs"
                )
            }
        }

        // ── 3. INCLUDED FEATURES (CLEAN OPEN-CANVAS ROWS) ──
        StudioSectionHeader("Included in Pro & Ultra")
        Column(modifier = Modifier.fillMaxWidth()) {
            StudioHairlineDivider()
            PremiumFeatureRow(
                icon = Icons.Rounded.GraphicEq,
                title = "Autonomous AI Voice",
                description = "Talk hands-free. Play local phone audio files and multi-song mixes natively inside TuneMind, launch tracks in your preferred music player, check live stats, Song Cards, Resting Vault, Wraps, and build playlists."
            )
            StudioHairlineDivider()
            PremiumFeatureRow(
                icon = Icons.Rounded.AutoAwesome,
                title = "Music Research Chat",
                description = "Synced live with Voice — every spoken answer continues in Chat with tappable Song and Playlist Cards. Find half-remembered songs from lyrics or vibes, explore samples, and build curated playlists."
            )
            StudioHairlineDivider()
            PremiumFeatureRow(
                icon = Icons.Rounded.Explore,
                title = "For You & World Chart Wildcards",
                description = "Daily personalized song drops calibrated to Familiar, Balanced, or Explore, plus 48-hour regional World Chart Wildcards across Global, Kenya, Nigeria, South Africa, UK, and US."
            )
            StudioHairlineDivider()
        }

        // ── 4. PLAN COMPARISON (CLEAN HAIRLINE BLOCKS) ──
        StudioSectionHeader("Monthly plans")
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            PlanRowBlock(
                name = "TuneMind Free",
                price = "Free",
                tag = if (!isSubscribed) "Current plan" else "Included",
                highlighted = false,
                summary = "Listening history, statistics, Song Cards, Wraps, Time Machine and the Vault"
            )
            billingState.plans.forEach { plan ->
                val current = isSubscribed && billingState.activePlanId == plan.productId
                PlanRowBlock(
                    name = plan.title,
                    price = if (plan.isPlayProductReady) plan.formattedPrice + " / month" else "Price unavailable",
                    tag = if (current) "Current plan" else "Monthly",
                    highlighted = current,
                    summary = plan.voiceAllowanceSummary + " · " + plan.researchAllowanceSummary +
                        " · Daily For You and World Wildcards"
                )
                if (signedIn && !current && billingState.billingSource != "payhero") {
                    Button(
                        enabled = billingState.playPurchasesEnabled && plan.isPlayProductReady && !billingState.isLoading,
                        onClick = { onPurchase(plan.productId) }
                    ) {
                        Text(if (isSubscribed) "Switch to " + plan.title else "Subscribe to " + plan.title)
                    }
                }
            }
        }

        // ── 5. PLAY-STORE-SAFE ACTIVATION & REFRESH ──
        if (signedIn) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                StudioSectionHeader(if (isSubscribed) "Account sync" else "How to activate")
                Text(
                    text = if (isSubscribed) {
                        "Your membership syncs automatically to this TuneMind account. Tap below if you recently renewed or upgraded."
                    } else {
                        "Choose a plan above. Google Play confirms your local price. Subscriptions renew monthly until cancelled."
                    },
                    color = theme.secondaryText,
                    fontSize = 13.5.sp,
                    lineHeight = 20.sp
                )
                billingState.statusMessage?.let { Text(it, color = theme.secondaryText) }
                if (billingState.billingSource == "payhero") {
                    Text("Your current membership stays active until the date shown above.", color = theme.secondaryText)
                } else {
                    TextButton(onClick = onRestore, enabled = !billingState.isLoading) { Text("Restore purchases") }
                    TextButton(onClick = onManage) { Text("Manage in Google Play") }
                }

                if (!refreshFeedback.isNullOrBlank()) {
                    Text(
                        text = refreshFeedback!!,
                        color = theme.primaryAccent,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium
                    )
                }

                Button(
                    enabled = !checking,
                    onClick = {
                        checking = true
                        refreshFeedback = null
                        scope.launch {
                            try {
                                val updated = onCheckAccess()
                                refreshFeedback = when {
                                    updated.hasActivePremiumAccess ->
                                        "${if (updated.tier == TuneMindTier.ULTRA) "TuneMind Ultra" else "TuneMind Pro"} verified and active."
                                    updated.hasAiFeatureAccess ->
                                        "AI access is active on your account."
                                    else ->
                                        "No active Pro or Ultra membership found for this account yet."
                                }
                            } finally {
                                checking = false
                            }
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFFFAFAFA),
                        contentColor = Color(0xFF0B0B0F)
                    )
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.size(8.dp))
                    Text(
                        text = if (checking) "Checking membership…" else "Refresh access",
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 14.5.sp
                    )
                }
            }
        }

        // ── 6. QUIET ROADMAP LINK (SEPARATE FROM TODAY'S PLANS) ──
        StudioHairlineDivider()
        StudioDestinationRow(
            title = "What's coming next",
            subtitle = "Upcoming roadmap (separate from today's plans)",
            onClick = onOpenRoadmap
        )

        Spacer(modifier = Modifier.height(12.dp))
    }
}

@Composable
private fun AllowanceLine(label: String, detail: String) {
    val theme = LocalAdaptiveTheme.current
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, color = theme.primaryText, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        Text(detail, color = theme.secondaryText, fontSize = 12.5.sp)
    }
}

@Composable
private fun PremiumFeatureRow(
    icon: ImageVector,
    title: String,
    description: String
) {
    val theme = LocalAdaptiveTheme.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Top
    ) {
        Box(
            modifier = Modifier
                .padding(top = 2.dp)
                .size(34.dp)
                .clip(CircleShape)
                .background(theme.cardSurface)
                .border(1.dp, Color.White.copy(alpha = 0.10f), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = null, tint = theme.primaryText, modifier = Modifier.size(18.dp))
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = title,
                color = theme.primaryText,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = description,
                color = theme.secondaryText,
                fontSize = 13.sp,
                lineHeight = 19.sp
            )
        }
    }
}

@Composable
private fun PlanRowBlock(
    name: String,
    price: String,
    tag: String,
    highlighted: Boolean,
    summary: String
) {
    val theme = LocalAdaptiveTheme.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(theme.cardSurface.copy(alpha = if (highlighted) 0.85f else 0.58f))
            .border(
                width = 1.dp,
                color = if (highlighted) theme.primaryAccent.copy(alpha = 0.42f) else Color.White.copy(alpha = 0.10f),
                shape = RoundedCornerShape(12.dp)
            )
            .padding(horizontal = 14.dp, vertical = 13.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(name, color = theme.primaryText, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                Text(
                    text = tag,
                    color = if (highlighted) theme.primaryAccent else theme.secondaryText,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Medium
                )
            }
            Text(price, color = theme.primaryText, fontWeight = FontWeight.Bold, fontSize = 14.sp)
        }
        Text(
            text = summary,
            color = theme.secondaryText,
            fontSize = 12.5.sp,
            lineHeight = 18.sp
        )
    }
}
