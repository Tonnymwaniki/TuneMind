package com.tunemind.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tunemind.app.billing.BillingUiState
import com.tunemind.app.ui.theme.DeepObsidianAmber

/**
 * Calm, dismissible in-app Upgrade / Boost Alert card styled to match TuneMind's Obsidian studio look.
 *
 * Shows two targeted states:
 * - Free user: gentle invitation to unlock Pro ($4.99 / KSh 649) or Ultra ($14.99 / KSh 1,951)
 * - Active Pro/Ultra user near daily cap: low-allowance Boost Top-Up alert ($1.99 / KSh 259)
 */
@Composable
fun TuneMindUpgradePromptBanner(
    billingState: BillingUiState,
    visible: Boolean,
    onOpenPricing: (focusTopUps: Boolean, reason: String) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val showQuotaWarning = billingState.hasActivePremiumAccess && billingState.isNearDailyLimit
    val showFreePromo = !billingState.hasActivePremiumAccess
    val shouldShow = visible && billingState.hasConfirmedPaywall && (showQuotaWarning || showFreePromo)

    val cyan = DeepObsidianAmber.PrimaryAccent
    val violet = DeepObsidianAmber.SecondaryAccent
    val accent = if (showQuotaWarning) DeepObsidianAmber.Warning else cyan

    AnimatedVisibility(
        visible = shouldShow,
        enter = fadeIn() + slideInVertically { -it / 2 },
        exit = fadeOut() + slideOutVertically { -it / 2 },
        modifier = modifier
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(
                    Brush.horizontalGradient(
                        listOf(
                            Color(0xFF1A0F2E),
                            Color(0xFF120B21)
                        )
                    )
                )
                .border(1.dp, accent.copy(alpha = 0.40f), RoundedCornerShape(16.dp))
                .clickable {
                    if (showQuotaWarning) {
                        onOpenPricing(
                            true,
                            "Running low on today's AI limit. Top up +25 Voice min or +40 Research ($1.99 / KSh 259)."
                        )
                    } else {
                        onOpenPricing(
                            false,
                            "Unlock Voice DJ, AI Research & 15 Daily For You Drops — Pro from $4.99 / KSh 649."
                        )
                    }
                }
                .padding(horizontal = 12.dp, vertical = 10.dp),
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
                Icon(
                    imageVector = if (showQuotaWarning) Icons.Rounded.Bolt else Icons.Rounded.AutoAwesome,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(18.dp)
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = if (showQuotaWarning) {
                        "Running Low on Today's AI Limit"
                    } else {
                        "Unlock Voice DJ & Daily For You"
                    },
                    color = Color(0xFFF8FAFC),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = if (showQuotaWarning) {
                        "Add +25 Voice min or Research Boost · $1.99 / KSh 259"
                    } else {
                        "Pro from $4.99 / KSh 649 · Ultra from $14.99 / KSh 1,951"
                    },
                    color = Color(0xFFC4B5FD),
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(
                        Brush.horizontalGradient(
                            if (showQuotaWarning) listOf(accent, Color(0xFFF59E0B))
                            else listOf(cyan, violet)
                        )
                    )
                    .padding(horizontal = 10.dp, vertical = 6.dp)
            ) {
                Text(
                    text = if (showQuotaWarning) "Boost" else "Plans",
                    color = if (showQuotaWarning) Color(0xFF1A1002) else Color(0xFF06101B),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.ExtraBold
                )
            }

            IconButton(
                onClick = onDismiss,
                modifier = Modifier.size(26.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Dismiss upgrade notice",
                    tint = Color.White.copy(alpha = 0.55f),
                    modifier = Modifier.size(15.dp)
                )
            }
        }
    }
}
