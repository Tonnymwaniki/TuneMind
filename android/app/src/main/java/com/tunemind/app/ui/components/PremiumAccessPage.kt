package com.tunemind.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
 * Play-Store-safe TuneMind Pro & Ultra showcase and account membership status screen.
 * Displays all 3 AI capabilities, Pro vs Ultra allowances, active usage when subscribed,
 * and plain-text activation instructions with instant entitlement refresh (no external checkout links).
 */
@Composable
internal fun PremiumAccessPage(
    billingState: BillingUiState,
    signedIn: Boolean,
    reason: String?,
    onBack: () -> Unit,
    onCheckAccess: suspend () -> BillingUiState,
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
        !billingState.entitlementConfirmed -> "Unlock TuneMind AI"
        !billingState.premiumAiEnabled -> "TuneMind AI is opening soon"
        else -> "Unlock TuneMind Pro & Ultra"
    }

    val subtitle = when {
        isSubscribed -> "All three TuneMind AI capabilities are unlocked on this account."
        else -> "Your lifetime listening stats, Song Cards, Fresh & Resting Vault, and Wraps stay free forever. Upgrade to unlock Voice AI, Research Chat, and For You."
    }

    StudioFeaturePage(title = "TuneMind Premium", onBack = onBack) {
        // ── 1. HERO STATUS HEADER ──
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (isSubscribed) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(theme.success.copy(alpha = 0.16f))
                        .border(1.dp, theme.success.copy(alpha = 0.42f), RoundedCornerShape(999.dp))
                        .padding(horizontal = 12.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(Icons.Rounded.CheckCircle, null, tint = theme.success, modifier = Modifier.size(15.dp))
                    Text(
                        text = "${tierLabel.uppercase()} ACTIVE",
                        color = theme.success,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.6.sp
                    )
                }
            }

            Text(
                text = headline,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                color = theme.primaryText,
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = subtitle,
                color = theme.secondaryText,
                style = MaterialTheme.typography.bodyMedium,
                lineHeight = 21.sp
            )
            if (!reason.isNullOrBlank()) {
                Text(
                    text = reason,
                    color = theme.primaryAccent,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        }

        // ── 2. LIVE ALLOWANCE SUMMARY (WHEN SUBSCRIBED) ──
        if (isSubscribed) {
            val validUntilText = remember(billingState.premiumAccessUntilMs) {
                if (billingState.premiumAccessUntilMs > 0L) {
                    DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(billingState.premiumAccessUntilMs))
                } else null
            }
            SoftGlassCard(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(16.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Your active plan",
                            color = theme.primaryText,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 15.sp
                        )
                        if (validUntilText != null) {
                            Text(
                                text = "Valid until $validUntilText",
                                color = theme.secondaryText,
                                fontSize = 12.sp
                            )
                        }
                    }
                    HorizontalDivider(color = theme.border.copy(alpha = 0.45f))
                    AllowanceSummaryRow(
                        label = "Autonomous Voice AI",
                        detail = "${billingState.monthlyVoiceMinutesUsed}/${billingState.monthlyVoiceMinutesLimit} min this month · ${billingState.dailyVoiceMinutesLimit} min/day"
                    )
                    AllowanceSummaryRow(
                        label = "Music Research Chat",
                        detail = "${billingState.monthlyAgentUsed}/${billingState.monthlyAgentLimit} queries this month · ${billingState.dailyAgentLimit}/day"
                    )
                    AllowanceSummaryRow(
                        label = "For You & Wildcards",
                        detail = "${billingState.monthlyForYouUsed}/${billingState.monthlyForYouLimit} drops this month"
                    )
                }
            }
        }

        // ── 3. FULL SHOWCASE OF ALL 3 PREMIUM AI FEATURES ──
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = "What you enjoy with TuneMind AI",
                color = theme.primaryText,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold
            )

            PremiumFeatureShowcaseCard(
                icon = Icons.Rounded.GraphicEq,
                accent = theme.primaryAccent,
                title = "Autonomous AI Voice",
                bullets = listOf(
                    "Talk naturally hands-free — plays your local phone audio files & multi-song mixes natively inside TuneMind without leaving the app.",
                    "Opens your chosen default music player (Spotify, YouTube Music, Boomplay, Audiomack & more) straight to any requested song or artist so you just tap play.",
                    "Live access to your top songs, Song Cards, Fresh & Resting Vault, streaks, Wraps, and creating or playing playlists on voice command."
                )
            )

            PremiumFeatureShowcaseCard(
                icon = Icons.Rounded.AutoAwesome,
                accent = theme.secondaryAccent,
                title = "Music Research Chat",
                bullets = listOf(
                    "Connected live with Voice — continue any voice conversation right in Chat with tappable Song & Playlist Cards.",
                    "Find half-remembered songs from lyrics or vibes, explore samples, credits & artist journeys, and inspect Song Cards & Vault recovery.",
                    "Build and save curated playlists tailored to any mood, genre, or era."
                )
            )

            PremiumFeatureShowcaseCard(
                icon = Icons.Rounded.Explore,
                accent = theme.primaryAccent,
                title = "For You & World Chart Wildcards",
                bullets = listOf(
                    "Daily personalized song picks calibrated to Familiar, Balanced, or Explore based on your real listening history.",
                    "48-hour World Chart Wildcards across Global, Kenya, Nigeria, South Africa, UK & US.",
                    "Save any pick or Wildcard track and open it directly in your preferred music player."
                )
            )
        }

        // ── 4. PRO VS ULTRA CAPACITY COMPARISON ──
        SoftGlassCard(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(16.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "Pro vs Ultra",
                    color = theme.primaryText,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Both tiers unlock all three AI features — only monthly capacity differs.",
                    color = theme.secondaryText,
                    fontSize = 13.sp
                )

                TierBreakdownBox(
                    name = "TuneMind Pro",
                    price = "KSh 249 / month",
                    highlighted = billingState.tier == TuneMindTier.PRO || !isSubscribed,
                    lines = listOf(
                        "20 Voice AI minutes / month (5 min/day)",
                        "45 Research Chat queries / month (5/day) + 2 Deep Research",
                        "30 Daily For You drops / month + World Chart Wildcards"
                    )
                )

                TierBreakdownBox(
                    name = "TuneMind Ultra",
                    price = "KSh 599 / month",
                    highlighted = billingState.tier == TuneMindTier.ULTRA,
                    lines = listOf(
                        "75 Voice AI minutes / month (15 min/day)",
                        "150 Research Chat queries / month (15/day) + 10 Deep Research",
                        "45 Daily For You drops / month + World Chart Wildcards"
                    )
                )
            }
        }

        // ── 5. PLAY-STORE-SAFE ACTIVATION & REFRESH ACCESS CARD ──
        SoftGlassCard(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(16.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = if (isSubscribed) "Account sync" else "How to activate on this account",
                    color = theme.primaryText,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold
                )
                if (!isSubscribed) {
                    Text(
                        text = "1. Visit tunemind.co in your browser and sign in with this same TuneMind account.\n" +
                            "2. Choose TuneMind Pro or Ultra and complete M-Pesa confirmation (renews manually — never auto-billed).\n" +
                            "3. Return here and tap Refresh access below to unlock all three AI features immediately.",
                        color = theme.secondaryText,
                        fontSize = 13.sp,
                        lineHeight = 20.sp
                    )
                } else {
                    Text(
                        text = "Your membership syncs automatically across sessions. Tap below anytime after renewing or upgrading at tunemind.co.",
                        color = theme.secondaryText,
                        fontSize = 13.sp,
                        lineHeight = 19.sp
                    )
                }

                if (!refreshFeedback.isNullOrBlank()) {
                    Text(
                        text = refreshFeedback!!,
                        color = if (billingState.hasActivePremiumAccess) theme.success else theme.primaryAccent,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium
                    )
                }

                if (signedIn) {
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
                                            "${if (updated.tier == TuneMindTier.ULTRA) "TuneMind Ultra" else "TuneMind Pro"} verified and unlocked!"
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
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = theme.primaryAccent,
                            contentColor = Color(0xFF1A0D06)
                        )
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.size(8.dp))
                        Text(
                            text = if (checking) "Checking membership…" else "Refresh access",
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.5.sp
                        )
                    }
                }
            }
        }

        // ── 6. ROADMAP LINK (SEPARATE FROM TODAY'S PLANS) ──
        SoftGlassCard(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onOpenRoadmap),
            contentPadding = PaddingValues(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        text = "What's coming next to TuneMind",
                        color = theme.primaryText,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Deep Spotify API integration, Voice upgrades, Creators & Business tier (separate from today's plans).",
                        color = theme.secondaryText,
                        fontSize = 12.sp,
                        lineHeight = 17.sp
                    )
                }
                Icon(
                    imageVector = Icons.Rounded.ChevronRight,
                    contentDescription = null,
                    tint = theme.textMuted,
                    modifier = Modifier.size(20.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))
    }
}

@Composable
private fun AllowanceSummaryRow(label: String, detail: String) {
    val theme = LocalAdaptiveTheme.current
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, color = theme.primaryText, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        Text(detail, color = theme.secondaryText, fontSize = 12.5.sp)
    }
}

@Composable
private fun PremiumFeatureShowcaseCard(
    icon: ImageVector,
    accent: Color,
    title: String,
    bullets: List<String>
) {
    val theme = LocalAdaptiveTheme.current
    SoftGlassCard(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(15.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(accent.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(18.dp))
                }
                Text(
                    text = title,
                    color = theme.primaryText,
                    fontSize = 15.5.sp,
                    fontWeight = FontWeight.Bold
                )
            }
            bullets.forEach { bullet ->
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Text("•", color = accent, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    Text(
                        text = bullet,
                        color = theme.secondaryText,
                        fontSize = 13.sp,
                        lineHeight = 19.sp
                    )
                }
            }
        }
    }
}

@Composable
private fun TierBreakdownBox(
    name: String,
    price: String,
    highlighted: Boolean,
    lines: List<String>
) {
    val theme = LocalAdaptiveTheme.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(
                if (highlighted) theme.primaryAccent.copy(alpha = 0.09f)
                else theme.cardSurface.copy(alpha = 0.55f)
            )
            .border(
                width = if (highlighted) 1.25.dp else 0.75.dp,
                color = if (highlighted) theme.primaryAccent.copy(alpha = 0.45f) else theme.border.copy(alpha = 0.45f),
                shape = RoundedCornerShape(14.dp)
            )
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(name, color = theme.primaryText, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            Text(price, color = theme.primaryAccent, fontWeight = FontWeight.Bold, fontSize = 14.sp)
        }
        lines.forEach { line ->
            Text(
                text = "✓  $line",
                color = theme.secondaryText,
                fontSize = 12.5.sp,
                lineHeight = 18.sp
            )
        }
    }
}
