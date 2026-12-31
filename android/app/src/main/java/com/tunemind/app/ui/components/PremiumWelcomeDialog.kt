package com.tunemind.app.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tunemind.app.billing.BillingUiState
import com.tunemind.app.billing.TuneMindTier
import com.tunemind.app.ui.theme.LocalAdaptiveTheme

/**
 * Full-screen one-time welcome page shown the first time a newly activated
 * Pro or Ultra membership is detected on the user's account.
 */
@Composable
fun TuneMindPremiumWelcomeDialog(
    billingState: BillingUiState,
    onDismiss: () -> Unit,
    onTryVoice: () -> Unit,
    onTryChat: () -> Unit,
    onTryForYou: () -> Unit
) {
    val theme = LocalAdaptiveTheme.current
    val isTrialWelcome = billingState.hasActiveTrial && !billingState.hasPaidAccess
    val tierName = if (billingState.tier == TuneMindTier.ULTRA) "TuneMind Ultra" else "TuneMind Pro"
    val touchBlocker = remember { MutableInteractionSource() }
    val trialDays = billingState.trialDaysRemaining.coerceAtLeast(1)
    val trialVoiceDaily = billingState.dailyVoiceMinutesLimit.coerceAtLeast(3)
    val trialVoiceTotal = billingState.weeklyVoiceMinutesLimit.coerceAtLeast(12)
    val trialChatDaily = billingState.dailyAgentLimit.coerceAtLeast(10)
    val trialChatTotal = billingState.weeklyAgentLimit.coerceAtLeast(45)

    BackHandler(onBack = onDismiss)

    StudioAmbientBackground(
        modifier = Modifier
            .fillMaxSize()
            .background(theme.primaryBackground)
            .clickable(interactionSource = touchBlocker, indication = null) {}
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(20.dp)
            ) {
                Spacer(modifier = Modifier.height(24.dp))

                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .sereneGlassSurface(shape = CircleShape, accentTint = theme.primaryAccent, elevated = true),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (isTrialWelcome) Icons.Rounded.AutoAwesome else Icons.Rounded.CheckCircle,
                        contentDescription = null,
                        tint = theme.primaryAccent,
                        modifier = Modifier.size(26.dp)
                    )
                }

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (isTrialWelcome) {
                        Text(
                            text = "7-DAY FREE TRIAL · NO CARD NEEDED",
                            color = theme.primaryAccent,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.sp
                        )
                    }
                    Text(
                        text = if (isTrialWelcome) "Your 7-Day TuneMind AI Trial is Live" else "Welcome to $tierName",
                        color = theme.primaryText,
                        fontSize = 27.sp,
                        lineHeight = 33.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = if (isTrialWelcome) {
                            "Enjoy all 3 TuneMind AI features free for $trialDays ${if (trialDays == 1) "day" else "days"} — 17 daily For You songs, $trialVoiceDaily min/day AI Voice ($trialVoiceTotal min total), and $trialChatDaily/day Chat & Lyrics ($trialChatTotal total)."
                        } else {
                            "All three TuneMind AI features are now unlocked on this account (${billingState.monthlyVoiceMinutesLimit} Voice min · ${billingState.monthlyAgentLimit} Chat queries · 17 daily For You songs)."
                        },
                        color = theme.secondaryText,
                        fontSize = 14.5.sp,
                        lineHeight = 21.sp
                    )
                }

                Column(modifier = Modifier.fillMaxWidth()) {
                    StudioHairlineDivider()
                    WelcomeFeatureActionRow(
                        icon = Icons.Rounded.Explore,
                        title = "Explore 17 Daily For You Songs",
                        subtitle = "5 Familiar · 5 Balanced · 5 Explore + 2 World Wildcards curated fresh every day",
                        onClick = onTryForYou
                    )
                    StudioHairlineDivider()
                    WelcomeFeatureActionRow(
                        icon = Icons.Rounded.GraphicEq,
                        title = "Try Autonomous AI Voice",
                        subtitle = if (isTrialWelcome) "$trialVoiceDaily min/day ($trialVoiceTotal min across 7 days) — hands-free music companion"
                        else "Play local phone audio or open tracks in your preferred music player",
                        onClick = onTryVoice
                    )
                    StudioHairlineDivider()
                    WelcomeFeatureActionRow(
                        icon = Icons.Rounded.AutoAwesome,
                        title = "Open Music Research & Lyrics Singing",
                        subtitle = if (isTrialWelcome) "$trialChatDaily/day ($trialChatTotal across 7 days) — sing any song, Idol Pulse & deep research"
                        else "Synced live with Voice — sing lyrics, Song Cards, Idol Pulse & custom playlists",
                        onClick = onTryChat
                    )
                    StudioHairlineDivider()
                }
            }

            Button(
                onClick = onDismiss,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color(0xFFFAFAFA),
                    contentColor = Color(0xFF0B0B0F)
                )
            ) {
                Text(
                    text = if (isTrialWelcome) "Explore my 7-day free trial" else "Start exploring",
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 15.sp
                )
            }
        }
    }
}

@Composable
private fun WelcomeFeatureActionRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    val theme = LocalAdaptiveTheme.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 15.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(icon, contentDescription = null, tint = theme.primaryText, modifier = Modifier.size(20.dp))
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, color = theme.primaryText, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Text(subtitle, color = theme.secondaryText, fontSize = 13.sp, lineHeight = 18.sp)
        }
        Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = theme.secondaryText, modifier = Modifier.size(18.dp))
    }
}
