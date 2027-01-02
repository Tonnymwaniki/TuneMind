package com.tunemind.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tunemind.app.billing.BillingUiState
import com.tunemind.app.billing.PlayPlanUiModel
import com.tunemind.app.billing.TuneMindBillingManager
import com.tunemind.app.billing.TuneMindTier
import com.tunemind.app.ui.theme.LocalAdaptiveTheme
import kotlinx.coroutines.launch

/**
 * Clean, modern subscription paywall & plan picker modeled after top streaming/AI apps.
 * Features concise benefits, selectable Pro/Ultra tier cards, and a pinned bottom CTA dock.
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

    val isSubscribed = billingState.hasPaidAccess
    val isActiveTrial = billingState.hasActiveTrial && !isSubscribed
    val isUltra = isSubscribed && billingState.tier == TuneMindTier.ULTRA
    val isPro = isSubscribed && billingState.tier == TuneMindTier.PRO

    val defaultSelectedProductId = remember(isPro, billingState.plans) {
        when {
            isPro -> TuneMindBillingManager.PRODUCT_ULTRA_MONTHLY
            else -> billingState.plans.firstOrNull()?.productId ?: TuneMindBillingManager.PRODUCT_PRO_MONTHLY
        }
    }
    var selectedProductId by remember(defaultSelectedProductId) {
        mutableStateOf(defaultSelectedProductId)
    }

    LaunchedEffect(billingState.activePlanId, isPro) {
        if (isPro && selectedProductId == TuneMindBillingManager.PRODUCT_PRO_MONTHLY) {
            selectedProductId = TuneMindBillingManager.PRODUCT_ULTRA_MONTHLY
        }
    }

    val selectedPlan = billingState.plans.firstOrNull { it.productId == selectedProductId }
        ?: billingState.plans.firstOrNull()

    val isSelectedCurrentPlan = isSubscribed && selectedPlan?.productId == billingState.activePlanId

    val headline = when {
        !signedIn -> "Sign in to unlock TuneMind AI"
        !billingState.entitlementConfirmed -> "Checking your access"
        billingState.hasReviewerAccess -> "Complimentary Ultra access"
        isActiveTrial -> "7-Day Free Trial active"
        isUltra -> "You're on TuneMind Ultra"
        isPro -> "Upgrade for more AI usage"
        !billingState.premiumAiEnabled -> "TuneMind AI is opening soon"
        else -> "Upgrade to TuneMind AI"
    }

    val subtitle = when {
        !signedIn -> "Sign in to start your 7-day free trial — no card needed."
        !billingState.entitlementConfirmed -> "Connect to the internet to verify your current plan."
        billingState.hasReviewerAccess -> "Reviewer access expires automatically. Google Play subscriptions are separate."
        isActiveTrial -> "${billingState.trialDaysRemaining} ${if (billingState.trialDaysRemaining == 1) "day" else "days"} remaining · Subscribe anytime to keep 17 daily For You songs and unlock full monthly AI limits."
        isPro -> "Switch to Ultra anytime for 2.4× more monthly Voice minutes and Research Chat."
        isUltra -> "Your account has full access to our highest monthly AI allowance."
        else -> "Listening stats, Song Cards, Vault & Wraps stay free forever."
    }

    StudioScreenPage(
        title = if (isSubscribed) "Plans" else "TuneMind AI",
        onBack = onBack,
        actions = {
            if (signedIn) {
                IconButton(
                    enabled = !checking,
                    onClick = {
                        checking = true
                        refreshFeedback = null
                        scope.launch {
                            try {
                                val updated = onCheckAccess()
                                refreshFeedback = when {
                                    !updated.entitlementConfirmed -> "Couldn’t verify access. Check your connection and try again."
                                    updated.hasReviewerAccess -> "Complimentary Ultra reviewer access is active."
                                    updated.hasPaidAccess ->
                                        "${if (updated.tier == TuneMindTier.ULTRA) "TuneMind Ultra" else "TuneMind Pro"} is active."
                                    updated.hasActiveTrial ->
                                        "7-Day Free Trial active (${updated.trialDaysRemaining} ${if (updated.trialDaysRemaining == 1) "day" else "days"} left)."
                                    else -> "No active membership found yet."
                                }
                            } finally {
                                checking = false
                            }
                        }
                    }
                ) {
                    if (checking) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = theme.primaryAccent
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "Refresh subscription",
                            tint = theme.secondaryText,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        },
        scroll = false
    ) {
        // ── SCROLLABLE CONTENT ──
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            // 1. Hero Header
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val badgeText = when {
                    isUltra -> "ULTRA ACTIVE"
                    isPro -> "PRO ACTIVE"
                    isActiveTrial -> "FREE TRIAL · ${billingState.trialDaysRemaining}D LEFT"
                    else -> "TUNEMIND AI"
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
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
                        text = badgeText,
                        color = theme.primaryAccent,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.sp
                    )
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
                    fontSize = 14.sp,
                    lineHeight = 20.sp
                )

                if (!reason.isNullOrBlank() && !isSubscribed) {
                    Text(
                        text = reason,
                        color = theme.primaryAccent,
                        fontSize = 13.sp,
                        lineHeight = 18.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                }
            }

            // Active 7-Day No-Card Discovery Trial Allowance Card
            if (isActiveTrial) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .sereneGlassSurface(shape = RoundedCornerShape(16.dp), accentTint = theme.primaryAccent, elevated = true)
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "FREE TRIAL ALLOWANCE · NO CARD REQUIRED",
                        color = theme.primaryAccent,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.8.sp
                    )
                    Text(
                        text = "17 For You songs every day  ·  ${billingState.dailyVoiceMinutesUsed}/${billingState.dailyVoiceMinutesLimit} min Voice today  ·  ${billingState.dailyAgentUsed}/${billingState.dailyAgentLimit} Chat & Lyrics today",
                        color = theme.primaryText,
                        fontSize = 13.sp,
                        lineHeight = 18.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = "7-day totals: ${billingState.weeklyVoiceMinutesLimit} Voice min · ${billingState.weeklyAgentLimit} Chat & Lyrics · 119 curated For You songs.",
                        color = theme.secondaryText,
                        fontSize = 11.5.sp,
                        lineHeight = 16.sp
                    )
                }
            }

            // 2. Concise Feature Highlights (3 crisp rows, zero wall-of-text)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .sereneGlassSurface(shape = RoundedCornerShape(16.dp), accentTint = theme.primaryAccent, elevated = false)
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                CompactBenefitRow(
                    icon = Icons.Rounded.GraphicEq,
                    title = "Autonomous AI Voice",
                    subtitle = "Play local audio, launch your music player & ask about your library hands-free"
                )
                StudioHairlineDivider()
                CompactBenefitRow(
                    icon = Icons.Rounded.AutoAwesome,
                    title = "Music Research Chat",
                    subtitle = "Synced with Voice — find songs from lyrics, Song Cards & custom playlists"
                )
                StudioHairlineDivider()
                CompactBenefitRow(
                    icon = Icons.Rounded.Explore,
                    title = "For You & World Wildcards",
                    subtitle = "17 daily picks (5 Familiar · 5 Balanced · 5 Explore + 2 World Wildcards)"
                )
            }

            // 3. Selectable Plan Cards (Pro vs Ultra)
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "CHOOSE A PLAN",
                    color = theme.secondaryText,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 1.sp
                )

                billingState.plans.forEach { plan ->
                    val isCurrent = isSubscribed && billingState.activePlanId == plan.productId
                    val isSelected = selectedPlan?.productId == plan.productId
                    val isPlanUltra = plan.tier == TuneMindTier.ULTRA
                    val badge = when {
                        isCurrent -> "Current plan"
                        plan.hasFreeTrialOffer && !plan.trialOfferLabel.isNullOrBlank() -> plan.trialOfferLabel
                        isPlanUltra -> "2.4× more usage"
                        else -> "Popular"
                    }
                    SelectablePlanCard(
                        plan = plan,
                        badge = badge,
                        isSelected = isSelected,
                        isCurrent = isCurrent,
                        onClick = { selectedProductId = plan.productId }
                    )
                }
            }

            Spacer(modifier = Modifier.height(4.dp))
        }

        // ── STICKY BOTTOM CTA DOCK ──
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            StudioHairlineDivider()

            val needsPrice = signedIn && billingState.playPurchasesEnabled &&
                selectedPlan != null && !selectedPlan.isPlayProductReady && !isSelectedCurrentPlan
            val inlineMessage = when {
                needsPrice && !billingState.checkingPrices ->
                    "Google Play didn’t return a price. Check your Play Store account and connection."
                else -> refreshFeedback ?: billingState.statusMessage
            }
            if (!inlineMessage.isNullOrBlank()) {
                Text(
                    text = inlineMessage,
                    color = theme.primaryAccent,
                    fontSize = 12.5.sp,
                    lineHeight = 17.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            if (signedIn && selectedPlan != null) {
                val canPurchase = billingState.playPurchasesEnabled &&
                    selectedPlan.isPlayProductReady &&
                    !billingState.isLoading &&
                    !isSelectedCurrentPlan

                val ctaLabel = when {
                    needsPrice && billingState.checkingPrices -> "Checking Google Play prices…"
                    needsPrice -> "Retry Google Play prices"
                    isSelectedCurrentPlan -> "Current plan"
                    isPro && selectedPlan.tier == TuneMindTier.ULTRA ->
                        if (selectedPlan.isPlayProductReady) "Upgrade to Ultra · ${selectedPlan.formattedPrice}/mo"
                        else "Upgrade to TuneMind Ultra"
                    isUltra && selectedPlan.tier == TuneMindTier.PRO ->
                        "Switch to Pro next cycle"
                    selectedPlan.isPlayProductReady && selectedPlan.hasFreeTrialOffer ->
                        "Start ${selectedPlan.trialOfferLabel ?: "Free Trial"} · then ${selectedPlan.formattedPrice}/mo"
                    selectedPlan.isPlayProductReady ->
                        "Continue with ${selectedPlan.title.removePrefix("TuneMind ")} · ${selectedPlan.formattedPrice}/mo"
                    else -> "Subscribe to ${selectedPlan.title}"
                }

                Button(
                    enabled = canPurchase || (needsPrice && !checking && !billingState.checkingPrices && !billingState.isLoading),
                    onClick = {
                        if (needsPrice) {
                            refreshFeedback = null
                            scope.launch { onCheckAccess() }
                        } else if (canPurchase) onPurchase(selectedPlan.productId)
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFFFAFAFA),
                        contentColor = Color(0xFF0B0B0F),
                        disabledContainerColor = Color.White.copy(alpha = 0.12f),
                        disabledContentColor = Color.White.copy(alpha = 0.45f)
                    )
                ) {
                    if (billingState.isLoading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = Color(0xFF0B0B0F)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                    }
                    Text(
                        text = ctaLabel,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                val disclosure = when {
                    !billingState.playPurchasesEnabled ->
                        "Subscriptions are not yet open on this build."
                    isPro && selectedPlan.tier == TuneMindTier.ULTRA ->
                        "Upgrades immediately with prorated billing in Google Play. Cancel anytime."
                    isUltra && selectedPlan.tier == TuneMindTier.PRO ->
                        "Takes effect on your next renewal date in Google Play."
                    selectedPlan.hasFreeTrialOffer && selectedPlan.isPlayProductReady ->
                        "${selectedPlan.trialOfferLabel ?: "Free trial"} via Google Play, then ${selectedPlan.formattedPrice}/mo. Cancel anytime in Play Store."
                    else ->
                        "Renews monthly via Google Play. Cancel anytime in Play Store."
                }
                Text(
                    text = disclosure,
                    color = theme.secondaryText,
                    fontSize = 11.5.sp,
                    lineHeight = 16.sp,
                    textAlign = TextAlign.Center
                )
            }

            if (signedIn) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Restore purchases",
                        color = theme.secondaryText,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable(enabled = !billingState.isLoading) { onRestore() }
                            .padding(horizontal = 6.dp, vertical = 4.dp)
                    )
                    Text(
                        text = "·",
                        color = theme.secondaryText.copy(alpha = 0.5f),
                        fontSize = 12.5.sp
                    )
                    Text(
                        text = "Manage in Google Play",
                        color = theme.secondaryText,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable { onManage() }
                            .padding(horizontal = 6.dp, vertical = 4.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun CompactBenefitRow(
    icon: ImageVector,
    title: String,
    subtitle: String
) {
    val theme = LocalAdaptiveTheme.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Top
    ) {
        Box(
            modifier = Modifier
                .padding(top = 1.dp)
                .size(30.dp)
                .clip(CircleShape)
                .background(theme.primaryAccent.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = theme.primaryAccent,
                modifier = Modifier.size(16.dp)
            )
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                color = theme.primaryText,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = subtitle,
                color = theme.secondaryText,
                fontSize = 12.5.sp,
                lineHeight = 17.sp
            )
        }
    }
}

@Composable
private fun SelectablePlanCard(
    plan: PlayPlanUiModel,
    badge: String,
    isSelected: Boolean,
    isCurrent: Boolean,
    onClick: () -> Unit
) {
    val theme = LocalAdaptiveTheme.current
    val borderColor = when {
        isSelected -> theme.primaryAccent
        isCurrent -> theme.primaryAccent.copy(alpha = 0.35f)
        else -> Color.White.copy(alpha = 0.12f)
    }
    val containerColor = when {
        isSelected -> theme.primaryAccent.copy(alpha = 0.10f)
        else -> theme.cardSurface.copy(alpha = 0.58f)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(containerColor)
            .border(
                width = if (isSelected) 1.5.dp else 1.dp,
                color = borderColor,
                shape = RoundedCornerShape(16.dp)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f)
            ) {
                // Selection indicator
                Box(
                    modifier = Modifier
                        .size(20.dp)
                        .clip(CircleShape)
                        .background(if (isSelected) theme.primaryAccent else Color.Transparent)
                        .border(
                            width = 1.5.dp,
                            color = if (isSelected) theme.primaryAccent else Color.White.copy(alpha = 0.30f),
                            shape = CircleShape
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    if (isSelected) {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = null,
                            tint = Color(0xFF0B0B0F),
                            modifier = Modifier.size(13.dp)
                        )
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = plan.title,
                            color = theme.primaryText,
                            fontSize = 15.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(
                                    if (isCurrent || plan.tier == TuneMindTier.ULTRA)
                                        theme.primaryAccent.copy(alpha = 0.16f)
                                    else Color.White.copy(alpha = 0.08f)
                                )
                                .padding(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = badge,
                                color = if (isCurrent || plan.tier == TuneMindTier.ULTRA)
                                    theme.primaryAccent else theme.secondaryText,
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }

            // Right-aligned Price
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = if (plan.isPlayProductReady) plan.formattedPrice else "—",
                    color = theme.primaryText,
                    fontSize = 15.5.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = if (plan.isPlayProductReady) "per month" else "unavailable",
                    color = theme.secondaryText,
                    fontSize = 11.sp
                )
            }
        }

        // Concise Allowance Summary
        Text(
            text = "${plan.voiceAllowanceSummary.replace(" minutes/month", " min/mo")}  ·  " +
                "${plan.researchAllowanceSummary.replace(" requests/month", "/mo")}  ·  17 daily picks",
            color = theme.secondaryText,
            fontSize = 12.5.sp,
            lineHeight = 17.sp,
            modifier = Modifier.padding(start = 30.dp)
        )
    }
}
