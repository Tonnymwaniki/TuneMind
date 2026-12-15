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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.tunemind.app.billing.BillingUiState
import com.tunemind.app.billing.TuneMindTier
import com.tunemind.app.ui.theme.LocalAdaptiveTheme

/**
 * One-time welcome celebration shown inside TuneMind Android the first time a newly activated
 * Pro or Ultra subscription is detected on the user's account.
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
    val tierName = if (billingState.tier == TuneMindTier.ULTRA) "TuneMind Ultra" else "TuneMind Pro"

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .clip(RoundedCornerShape(24.dp))
                .background(theme.cardSurface)
                .border(1.dp, theme.primaryAccent.copy(alpha = 0.42f), RoundedCornerShape(24.dp))
                .padding(22.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(theme.primaryAccent.copy(alpha = 0.18f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Rounded.Verified, null, tint = theme.primaryAccent, modifier = Modifier.size(22.dp))
                }
                Column {
                    Text(
                        text = "MEMBERSHIP UNLOCKED",
                        color = theme.primaryAccent,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.8.sp
                    )
                    Text(
                        text = "Welcome to $tierName",
                        color = theme.primaryText,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            Text(
                text = "Your account now has full access to all three TuneMind AI features (${billingState.monthlyVoiceMinutesLimit} Voice min · ${billingState.monthlyAgentLimit} Chat queries · ${billingState.monthlyForYouLimit} For You drops/mo).",
                color = theme.secondaryText,
                fontSize = 13.5.sp,
                lineHeight = 20.sp
            )

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                WelcomeQuickActionRow(
                    icon = Icons.Rounded.GraphicEq,
                    accent = theme.primaryAccent,
                    title = "Try Autonomous AI Voice",
                    subtitle = "Play local phone audio inside TuneMind or launch tracks in your preferred music player",
                    onClick = onTryVoice
                )
                WelcomeQuickActionRow(
                    icon = Icons.Rounded.AutoAwesome,
                    accent = theme.secondaryAccent,
                    title = "Open Music Research Chat",
                    subtitle = "Synced live with Voice — lyrics detective, Song Cards, Vault & custom playlists",
                    onClick = onTryChat
                )
                WelcomeQuickActionRow(
                    icon = Icons.Rounded.Explore,
                    accent = theme.primaryAccent,
                    title = "Explore For You & Wildcard",
                    subtitle = "Daily calibrated drops & 48-hour regional World Chart Wildcards",
                    onClick = onTryForYou
                )
            }

            Spacer(modifier = Modifier.height(2.dp))
            Button(
                onClick = onDismiss,
                modifier = Modifier.fillMaxWidth().height(48.dp),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = theme.primaryAccent,
                    contentColor = Color(0xFF1A0D06)
                )
            ) {
                Text("Start exploring", fontWeight = FontWeight.Bold, fontSize = 15.sp)
            }
        }
    }
}

@Composable
private fun WelcomeQuickActionRow(
    icon: ImageVector,
    accent: Color,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    val theme = LocalAdaptiveTheme.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(theme.secondaryBackground.copy(alpha = 0.72f))
            .border(0.75.dp, theme.border.copy(alpha = 0.5f), RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 11.dp),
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
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, color = theme.primaryText, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
            Text(subtitle, color = theme.secondaryText, fontSize = 12.sp, lineHeight = 16.sp)
        }
        Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = theme.textMuted, modifier = Modifier.size(18.dp))
    }
}
