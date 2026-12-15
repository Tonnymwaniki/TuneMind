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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tunemind.app.billing.BillingUiState
import com.tunemind.app.ui.theme.LocalAdaptiveTheme

/**
 * Restrained, Adaptive-Theme-aligned in-app banner for Free users or active subscribers near daily limits.
 * No multi-color gradients or glowing pills — matches TuneMind's dark studio surface system.
 */
@Composable
fun TuneMindUpgradePromptBanner(
    billingState: BillingUiState,
    visible: Boolean,
    onOpenPricing: (focusTopUps: Boolean, reason: String) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val theme = LocalAdaptiveTheme.current
    val showQuotaWarning = billingState.hasActivePremiumAccess && billingState.isNearDailyLimit
    val showFreePromo = !billingState.hasActivePremiumAccess
    val shouldShow = visible && billingState.hasConfirmedPaywall && (showQuotaWarning || showFreePromo)

    AnimatedVisibility(
        visible = shouldShow,
        enter = fadeIn() + slideInVertically { -it / 2 },
        exit = fadeOut() + slideOutVertically { -it / 2 },
        modifier = modifier
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(theme.cardSurface.copy(alpha = 0.94f))
                .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(12.dp))
                .clickable {
                    if (showQuotaWarning) {
                        onOpenPricing(
                            true,
                            "Running low on today's AI allowance."
                        )
                    } else {
                        onOpenPricing(
                            false,
                            "Unlock Voice AI, Music Research Chat & Daily For You — Pro from KSh 249/mo."
                        )
                    }
                }
                .padding(horizontal = 14.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = if (showQuotaWarning) {
                        "Near today's AI limit"
                    } else {
                        "TuneMind AI · Pro & Ultra"
                    },
                    color = theme.primaryText,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = if (showQuotaWarning) {
                        "View your remaining monthly allowance"
                    } else {
                        "Voice AI, Research Chat & For You · from KSh 249/mo"
                    },
                    color = theme.secondaryText,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color(0xFFFAFAFA))
                    .padding(horizontal = 11.dp, vertical = 6.dp)
            ) {
                Text(
                    text = if (showQuotaWarning) "View" else "Plans",
                    color = Color(0xFF0B0B0F),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }

            IconButton(
                onClick = onDismiss,
                modifier = Modifier.size(26.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Dismiss",
                    tint = theme.secondaryText,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}
