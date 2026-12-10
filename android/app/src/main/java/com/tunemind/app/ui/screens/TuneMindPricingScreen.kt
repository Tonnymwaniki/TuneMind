package com.tunemind.app.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tunemind.app.billing.BillingUiState
import com.tunemind.app.billing.PlayPlanUiModel
import com.tunemind.app.billing.TopUpPackUiModel
import com.tunemind.app.billing.TuneMindBillingManager
import com.tunemind.app.billing.TuneMindTier
import com.tunemind.app.ui.components.TuneMindStudioLoader
import com.tunemind.app.ui.theme.DeepObsidianAmber
import com.tunemind.app.ui.theme.LocalAdaptiveTheme

/**
 * Full-screen studio-grade Pricing, Plans & On-Demand AI Boost experience.
 *
 * Design principles:
 * - Zero 7-day trials — instant direct billing via Google Play.
 * - Dual USD & KSh (KES) display with Play localized `formattedPrice` leading for checkout parity.
 * - Strictly 2 tiers (Pro & Ultra) differentiated by capacity, plus optional 90-day Boost Top-Ups
 *   when Pro or Ultra subscribers hit daily or monthly allowances.
 */
@Composable
fun TuneMindPricingScreen(
    billingState: BillingUiState,
    triggerReason: String? = null,
    initialFocusTopUps: Boolean = false,
    onDismiss: () -> Unit,
    onSelectPlanAndPurchase: (productId: String) -> Unit,
    onSelectTopUpAndPurchase: (packId: String) -> Unit,
    onRestorePurchases: () -> Unit,
    onManageSubscription: () -> Unit
) {
    val context = LocalContext.current
    val theme = LocalAdaptiveTheme.current
    val scrollState = rememberScrollState()

    val cyan = DeepObsidianAmber.PrimaryAccent
    val violet = DeepObsidianAmber.SecondaryAccent
    val emerald = DeepObsidianAmber.Success

    // 0 = Subscription Plans, 1 = Top-Up Boost Packs
    var selectedSectionTab by remember(initialFocusTopUps) {
        mutableIntStateOf(if (initialFocusTopUps) 1 else 0)
    }
    var isYearlyBilling by remember { mutableStateOf(true) }
    var selectedTier by remember(billingState.tier) {
        mutableStateOf(
            if (billingState.tier == TuneMindTier.PRO) TuneMindTier.ULTRA else TuneMindTier.PRO
        )
    }
    var selectedPackId by remember { mutableStateOf(TuneMindBillingManager.TOPUP_VOICE_25) }

    val cadenceKey = if (isYearlyBilling) "YEARLY" else "MONTHLY"
    val visiblePlans = remember(billingState.plans, cadenceKey) {
        billingState.plans.filter { it.billingPeriod == cadenceKey }
    }
    val chosenPlan: PlayPlanUiModel? = remember(visiblePlans, selectedTier) {
        visiblePlans.firstOrNull { it.tier == selectedTier } ?: visiblePlans.firstOrNull()
    }
    val chosenPack: TopUpPackUiModel? = remember(billingState.topUpPacks, selectedPackId) {
        billingState.topUpPacks.firstOrNull { it.productId == selectedPackId }
            ?: billingState.topUpPacks.firstOrNull()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        Color(0xFF0A0614),
                        DeepObsidianAmber.AppBackground,
                        Color(0xFF100820),
                        DeepObsidianAmber.AppBackground
                    )
                )
            )
    ) {
        // Subtle ambient studio glow at top
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(290.dp)
                .background(
                    Brush.radialGradient(
                        colors = listOf(
                            violet.copy(alpha = 0.24f),
                            cyan.copy(alpha = 0.10f),
                            Color.Transparent
                        ),
                        radius = 780f
                    )
                )
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            // Top Chrome Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.08f))
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Close pricing",
                        tint = Color(0xFFF8FAFC),
                        modifier = Modifier.size(19.dp)
                    )
                }

                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(
                            Brush.horizontalGradient(
                                listOf(cyan.copy(alpha = 0.16f), violet.copy(alpha = 0.20f))
                            )
                        )
                        .border(1.dp, cyan.copy(alpha = 0.30f), RoundedCornerShape(999.dp))
                        .padding(horizontal = 12.dp, vertical = 5.dp)
                ) {
                    Text(
                        text = if (selectedSectionTab == 0) "TUNEMIND INTELLIGENCE" else "AI BOOST TOP-UPS",
                        color = cyan,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.8.sp
                    )
                }

                TextButton(
                    onClick = onRestorePurchases,
                    enabled = !billingState.isLoading
                ) {
                    Text(
                        text = "Restore",
                        color = Color(0xFFE2E8F0),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            // Main Scrollable Body
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(scrollState)
                    .padding(horizontal = 20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // Hero Headline
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(56.dp)
                            .clip(CircleShape)
                            .background(
                                Brush.linearGradient(
                                    listOf(cyan.copy(alpha = 0.25f), violet.copy(alpha = 0.32f))
                                )
                            )
                            .border(1.5.dp, cyan.copy(alpha = 0.45f), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (selectedSectionTab == 0) Icons.Rounded.AutoAwesome else Icons.Rounded.Bolt,
                            contentDescription = null,
                            tint = cyan,
                            modifier = Modifier.size(26.dp)
                        )
                    }

                    Text(
                        text = if (selectedSectionTab == 0) {
                            "Intelligence Above\nEvery Music Player"
                        } else {
                            "Instant Capacity\nWhenever You Need More"
                        },
                        color = Color(0xFFF8FAFC),
                        fontSize = 26.sp,
                        lineHeight = 31.sp,
                        fontWeight = FontWeight.ExtraBold,
                        textAlign = TextAlign.Center
                    )

                    Text(
                        text = "Pro & Ultra unlock the same Gemini AI Voice, Research & For You — choose only how much capacity you need.",
                        color = Color(0xFFB8B2CC),
                        fontSize = 13.sp,
                        lineHeight = 18.sp,
                        textAlign = TextAlign.Center
                    )
                }

                // Trigger Reason Banner (when opened from Voice / Chat / For You / Limit reached)
                if (!triggerReason.isNullOrBlank()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(violet.copy(alpha = 0.16f))
                            .border(1.dp, violet.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
                            .padding(horizontal = 14.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Bolt,
                            contentDescription = null,
                            tint = cyan,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = triggerReason,
                            color = Color(0xFFF8FAFC),
                            fontSize = 12.5.sp,
                            lineHeight = 17.sp,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                // Primary Segmented Switch: Plans vs Boost Packs
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color(0xFF140D24))
                        .border(1.dp, Color(0xFF2E1E54), RoundedCornerShape(14.dp))
                        .padding(4.dp)
                ) {
                    PricingSectionPill(
                        label = "Pro & Ultra Plans",
                        selected = selectedSectionTab == 0,
                        accent = cyan,
                        modifier = Modifier.weight(1f),
                        onClick = { selectedSectionTab = 0 }
                    )
                    PricingSectionPill(
                        label = if (billingState.hasAnyBoostBalance) "Boost Packs (Active)" else "Boost Top-Ups",
                        selected = selectedSectionTab == 1,
                        accent = violet,
                        modifier = Modifier.weight(1f),
                        onClick = { selectedSectionTab = 1 }
                    )
                }

                AnimatedContent(
                    targetState = selectedSectionTab,
                    transitionSpec = { fadeIn() togetherWith fadeOut() },
                    label = "pricing_section_content"
                ) { tabIdx ->
                    if (tabIdx == 0) {
                        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                            // Cadence Switch + Dual Currency Pill
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(Color(0xFF140D24))
                                        .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(999.dp))
                                        .padding(3.dp)
                                ) {
                                    CadenceChip(
                                        text = "Monthly",
                                        selected = !isYearlyBilling,
                                        accent = cyan,
                                        onClick = { isYearlyBilling = false }
                                    )
                                    CadenceChip(
                                        text = "Yearly · Save 17%",
                                        selected = isYearlyBilling,
                                        accent = cyan,
                                        onClick = { isYearlyBilling = true }
                                    )
                                }

                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(Color.White.copy(alpha = 0.06f))
                                        .padding(horizontal = 8.dp, vertical = 5.dp)
                                ) {
                                    Text(
                                        text = "USD & KSh",
                                        color = Color(0xFFC4B5FD),
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }

                            // Tier Cards (Pro & Ultra)
                            visiblePlans.forEach { plan ->
                                val isCurrentActiveTier =
                                    billingState.hasActivePremiumAccess && billingState.tier == plan.tier
                                TierShowcaseCard(
                                    plan = plan,
                                    selected = selectedTier == plan.tier,
                                    isCurrentPlan = isCurrentActiveTier,
                                    primaryColor = if (plan.tier == TuneMindTier.ULTRA) violet else cyan,
                                    onClick = { selectedTier = plan.tier }
                                )
                            }

                            // Free Forever Reassurance Card
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(emerald.copy(alpha = 0.09f))
                                    .border(1.dp, emerald.copy(alpha = 0.30f), RoundedCornerShape(16.dp))
                                    .padding(14.dp)
                            ) {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Headphones,
                                            contentDescription = null,
                                            tint = emerald,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Text(
                                            text = "Everything Else Stays 100% Free Forever",
                                            color = Color(0xFFD1FAE5),
                                            fontSize = 13.5.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                    Text(
                                        text = "Background playback tracking across Spotify, YouTube Music & local audio • Sunday, Monthly & Yearly Wraps • Musical DNA • Dopamine Vault • Time Machine • Universal Music Links • Listening Health.",
                                        color = Color(0xFFA7F3D0).copy(alpha = 0.90f),
                                        fontSize = 11.5.sp,
                                        lineHeight = 16.5.sp
                                    )
                                }
                            }
                        }
                    } else {
                        // Top-Up Boost Packs View
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            // Usage & Wallet Meter
                            UsageAndBoostStatusCard(billingState = billingState, accent = cyan, violet = violet)

                            if (!billingState.hasActivePremiumAccess) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(DeepObsidianAmber.Warning.copy(alpha = 0.12f))
                                        .border(1.dp, DeepObsidianAmber.Warning.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
                                        .padding(12.dp)
                                ) {
                                    Text(
                                        text = "Boost Packs are extra capacity add-ons for TuneMind Pro & Ultra subscribers when they hit daily or monthly limits.",
                                        color = Color(0xFFFDE68A),
                                        fontSize = 12.sp,
                                        lineHeight = 17.sp
                                    )
                                }
                            }

                            billingState.topUpPacks.forEach { pack ->
                                BoostPackCard(
                                    pack = pack,
                                    selected = selectedPackId == pack.productId,
                                    accent = violet,
                                    cyan = cyan,
                                    onClick = { selectedPackId = pack.productId }
                                )
                            }

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(Color.White.copy(alpha = 0.04f))
                                    .padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.VerifiedUser,
                                    contentDescription = null,
                                    tint = cyan,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = "Boost credits stack automatically on top of your daily or monthly Pro/Ultra limit and remain valid for 90 days.",
                                    color = Color(0xFFC4B5FD),
                                    fontSize = 11.5.sp,
                                    lineHeight = 16.sp
                                )
                            }
                        }
                    }
                }

                if (!billingState.statusMessage.isNullOrBlank()) {
                    Text(
                        text = billingState.statusMessage,
                        color = Color(0xFFFDE68A),
                        fontSize = 12.sp,
                        lineHeight = 16.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                Spacer(modifier = Modifier.height(6.dp))
            }

            // Sticky Frosted Bottom Action Deck
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF0E081B).copy(alpha = 0.96f))
                    .border(
                        width = 1.dp,
                        color = Color.White.copy(alpha = 0.08f)
                    )
                    .padding(horizontal = 20.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (selectedSectionTab == 0) {
                    val targetPlan = chosenPlan
                    val alreadyOnThisExactTier =
                        billingState.hasActivePremiumAccess && billingState.tier == targetPlan?.tier

                    if (alreadyOnThisExactTier) {
                        Button(
                            onClick = onManageSubscription,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp),
                            shape = RoundedCornerShape(26.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = emerald,
                                contentColor = Color(0xFF041410)
                            )
                        ) {
                            Text(
                                text = "${if (billingState.hasUltraAccess) "TuneMind Ultra" else "TuneMind Pro"} Active · Manage in Play Store",
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    } else if (targetPlan != null) {
                        val actionPrefix = if (billingState.hasActivePremiumAccess) {
                            if (targetPlan.tier == TuneMindTier.ULTRA) "Upgrade to Ultra" else "Switch to Pro"
                        } else {
                            if (targetPlan.tier == TuneMindTier.ULTRA) "Get TuneMind Ultra" else "Get TuneMind Pro"
                        }
                        Button(
                            onClick = { onSelectPlanAndPurchase(targetPlan.productId) },
                            enabled = !billingState.isLoading,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp),
                            shape = RoundedCornerShape(26.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (targetPlan.tier == TuneMindTier.ULTRA) violet else cyan,
                                contentColor = if (targetPlan.tier == TuneMindTier.ULTRA) Color.White else Color(0xFF06101B)
                            )
                        ) {
                            if (billingState.isLoading) {
                                TuneMindStudioLoader(
                                    color = if (targetPlan.tier == TuneMindTier.ULTRA) Color.White else Color(0xFF06101B),
                                    secondaryColor = cyan,
                                    strokeWidth = 2.dp,
                                    size = 18.dp
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Connecting to Google Play...", fontSize = 14.sp, fontWeight = FontWeight.Bold)
                            } else {
                                Icon(Icons.Rounded.GraphicEq, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "$actionPrefix · ${targetPlan.formattedPrice}",
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.ExtraBold
                                )
                            }
                        }
                    }
                } else {
                    val pack = chosenPack
                    if (!billingState.hasActivePremiumAccess) {
                        Button(
                            onClick = { selectedSectionTab = 0 },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp),
                            shape = RoundedCornerShape(26.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = cyan,
                                contentColor = Color(0xFF06101B)
                            )
                        ) {
                            Text(
                                text = "Choose Pro or Ultra Plan First",
                                fontSize = 14.5.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                        }
                    } else if (pack != null) {
                        Button(
                            onClick = { onSelectTopUpAndPurchase(pack.productId) },
                            enabled = !billingState.isLoading,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp),
                            shape = RoundedCornerShape(26.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = violet,
                                contentColor = Color.White
                            )
                        ) {
                            Icon(Icons.Rounded.Bolt, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Buy ${pack.title} · ${pack.formattedPrice}",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.ExtraBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "No free trial · Cancel anytime in Google Play",
                        color = Color(0xFF8B93A7),
                        fontSize = 11.sp
                    )
                    Text(
                        text = "Manage Plan",
                        color = cyan,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.clickable {
                            val sku = billingState.activePlanId ?: TuneMindBillingManager.PRODUCT_PRO_ANNUAL
                            val url = "https://play.google.com/store/account/subscriptions?sku=${Uri.encode(sku)}&package=${Uri.encode(context.packageName)}"
                            runCatching {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                            }
                        }
                    )
                }

                Text(
                    text = "Charged in your Google Play local currency. Shown USD & KSh (1 USD ≈ ${String.format(java.util.Locale.US, "%.0f", billingState.usdToKesRate)} KSh) are approximate references.",
                    color = Color(0xFF8B93A7),
                    fontSize = 10.sp,
                    lineHeight = 14.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@Composable
private fun PricingSectionPill(
    label: String,
    selected: Boolean,
    accent: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) accent.copy(alpha = 0.20f) else Color.Transparent)
            .clickable { onClick() }
            .padding(vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = if (selected) accent else Color.White.copy(alpha = 0.65f),
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
        )
    }
}

@Composable
private fun CadenceChip(
    text: String,
    selected: Boolean,
    accent: Color,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(if (selected) accent else Color.Transparent)
            .clickable { onClick() }
            .padding(horizontal = 13.dp, vertical = 7.dp)
    ) {
        Text(
            text = text,
            color = if (selected) Color(0xFF06101B) else Color.White.copy(alpha = 0.72f),
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
        )
    }
}

@Composable
private fun TierShowcaseCard(
    plan: PlayPlanUiModel,
    selected: Boolean,
    isCurrentPlan: Boolean,
    primaryColor: Color,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(18.dp)
    val bgBrush = if (selected) {
        Brush.verticalGradient(
            listOf(primaryColor.copy(alpha = 0.16f), Color(0xFF140D24))
        )
    } else {
        Brush.verticalGradient(
            listOf(Color(0xFF140D24), Color(0xFF110A1E))
        )
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(bgBrush)
            .border(
                BorderStroke(
                    width = if (selected) 2.dp else 1.dp,
                    color = if (selected) primaryColor else Color.White.copy(alpha = 0.13f)
                ),
                shape = shape
            )
            .clickable { onClick() }
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = if (plan.tier == TuneMindTier.ULTRA) "TuneMind Ultra" else "TuneMind Pro",
                        color = Color(0xFFF8FAFC),
                        fontSize = 18.sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(
                                if (isCurrentPlan) DeepObsidianAmber.Success.copy(alpha = 0.22f)
                                else primaryColor.copy(alpha = 0.22f)
                            )
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    ) {
                        Text(
                            text = if (isCurrentPlan) "CURRENT PLAN" else plan.badge,
                            color = if (isCurrentPlan) DeepObsidianAmber.Success else primaryColor,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
                Text(
                    text = plan.subtext,
                    color = Color(0xFF94A3B8),
                    fontSize = 11.5.sp
                )
            }

            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = plan.formattedPrice,
                    color = if (selected) primaryColor else Color(0xFFF8FAFC),
                    fontSize = 20.sp,
                    fontWeight = FontWeight.ExtraBold
                )
                Text(
                    text = plan.periodLabel,
                    color = Color(0xFF8B93A7),
                    fontSize = 10.5.sp
                )
            }
        }

        // Explicit Dual USD & KSh Badge Row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(9.dp))
                .background(Color.Black.copy(alpha = 0.28f))
                .padding(horizontal = 10.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "USD: ${plan.usdDisplay}",
                color = Color(0xFFE2E8F0),
                fontSize = 11.5.sp,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = "•",
                color = primaryColor,
                fontSize = 12.sp
            )
            Text(
                text = "Kenya: ${plan.kesDisplay}",
                color = Color(0xFFE2E8F0),
                fontSize = 11.5.sp,
                fontWeight = FontWeight.SemiBold
            )
        }

        HorizontalDivider(color = Color.White.copy(alpha = 0.08f))

        AllowanceBulletRow(Icons.Rounded.Mic, plan.voiceAllowanceSummary, primaryColor)
        AllowanceBulletRow(Icons.Rounded.Psychology, plan.researchAllowanceSummary, primaryColor)
        AllowanceBulletRow(Icons.Rounded.AutoAwesome, plan.forYouAllowanceSummary, primaryColor)
    }
}

@Composable
private fun AllowanceBulletRow(icon: ImageVector, text: String, accent: Color) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = accent,
            modifier = Modifier.size(15.dp)
        )
        Text(
            text = text,
            color = Color(0xFFE2E8F0),
            fontSize = 12.5.sp,
            fontWeight = FontWeight.Medium
        )
    }
}

@Composable
private fun UsageAndBoostStatusCard(
    billingState: BillingUiState,
    accent: Color,
    violet: Color
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Color(0xFF140D24))
            .border(1.dp, Color(0xFF3A1F66), RoundedCornerShape(16.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Current AI Capacity",
                color = Color(0xFFF8FAFC),
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = billingState.tier.name,
                color = if (billingState.hasUltraAccess) violet else accent,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.ExtraBold
            )
        }

        if (billingState.dailyVoiceMinutesLimit > 0) {
            UsageBarRow(
                label = "Voice Today (${billingState.dailyVoiceMinutesUsed}/${billingState.dailyVoiceMinutesLimit} min)",
                progress = (billingState.dailyVoiceMinutesUsed.toFloat() / billingState.dailyVoiceMinutesLimit.coerceAtLeast(1)).coerceIn(0f, 1f),
                barColor = accent
            )
        }
        if (billingState.dailyAgentLimit > 0) {
            UsageBarRow(
                label = "Research Today (${billingState.dailyAgentUsed}/${billingState.dailyAgentLimit} queries)",
                progress = (billingState.dailyAgentUsed.toFloat() / billingState.dailyAgentLimit.coerceAtLeast(1)).coerceIn(0f, 1f),
                barColor = violet
            )
        }

        if (billingState.hasAnyBoostBalance) {
            HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
            Text(
                text = "Active Boost Wallet: +${billingState.boostVoiceMinutesRemaining} Voice min · +${billingState.boostResearchRemaining} Std Research · +${billingState.boostDeepResearchRemaining} Deep · +${billingState.boostForYouRemaining} For You",
                color = DeepObsidianAmber.Success,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.SemiBold,
                lineHeight = 16.sp
            )
        }
    }
}

@Composable
private fun UsageBarRow(label: String, progress: Float, barColor: Color) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(text = label, color = Color(0xFFC4B5FD), fontSize = 11.5.sp)
        LinearProgressIndicator(
            progress = { progress },
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(999.dp)),
            color = barColor,
            trackColor = Color.White.copy(alpha = 0.09f)
        )
    }
}

@Composable
private fun BoostPackCard(
    pack: TopUpPackUiModel,
    selected: Boolean,
    accent: Color,
    cyan: Color,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(16.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(
                if (selected) accent.copy(alpha = 0.16f) else Color(0xFF140D24)
            )
            .border(
                BorderStroke(
                    width = if (selected) 2.dp else 1.dp,
                    color = if (selected) accent else Color.White.copy(alpha = 0.12f)
                ),
                shape = shape
            )
            .clickable { onClick() }
            .padding(14.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = pack.title,
                    color = Color(0xFFF8FAFC),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold
                )
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(cyan.copy(alpha = 0.18f))
                        .padding(horizontal = 7.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = pack.badge,
                        color = cyan,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
            Text(
                text = pack.subtitle,
                color = Color(0xFF94A3B8),
                fontSize = 11.5.sp,
                lineHeight = 16.sp
            )
            Text(
                text = "${pack.usdDisplay} · ${pack.kesDisplay} · Valid ${pack.expiryDays} days",
                color = Color(0xFFC4B5FD),
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium
            )
        }

        Column(horizontalAlignment = Alignment.End, modifier = Modifier.padding(start = 10.dp)) {
            Text(
                text = pack.formattedPrice,
                color = if (selected) cyan else Color(0xFFF8FAFC),
                fontSize = 17.sp,
                fontWeight = FontWeight.ExtraBold
            )
            Text(
                text = "one-time",
                color = Color(0xFF8B93A7),
                fontSize = 10.sp
            )
        }
    }
}
