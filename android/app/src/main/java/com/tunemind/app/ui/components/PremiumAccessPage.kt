package com.tunemind.app.ui.components

import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import com.tunemind.app.billing.BillingUiState
import com.tunemind.app.ui.theme.LocalAdaptiveTheme
import kotlinx.coroutines.launch

@Composable
internal fun PremiumAccessPage(
    billingState: BillingUiState,
    signedIn: Boolean,
    reason: String?,
    onBack: () -> Unit,
    onCheckAccess: suspend () -> BillingUiState
) {
    val theme = LocalAdaptiveTheme.current
    val scope = rememberCoroutineScope()
    var checking by remember { mutableStateOf(false) }
    val headline = when {
        !signedIn -> "Sign in to check access"
        !billingState.entitlementConfirmed -> "Check your access"
        !billingState.premiumAiEnabled -> "Coming soon"
        billingState.hasAiFeatureAccess -> "Your account has access"
        else -> "Upgrade to Pro or Ultra"
    }

    StudioFeaturePage(title = "TuneMind Premium", onBack = onBack) {
        Text(headline, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            color = theme.primaryText, style = MaterialTheme.typography.headlineMedium)
        Text(
            "For You recommendations, Research Chat and Voice are included with TuneMind Pro and Ultra.",
            color = theme.secondaryText, style = MaterialTheme.typography.bodyLarge
        )
        if (billingState.hasAiFeatureAccess && !reason.isNullOrBlank()) {
            Text(reason, color = theme.secondaryText, style = MaterialTheme.typography.bodyMedium)
        }
        if (signedIn) {
            Button(
                enabled = !checking,
                onClick = {
                    checking = true
                    scope.launch {
                        try {
                            onCheckAccess()
                        } finally {
                            checking = false
                        }
                    }
                }
            ) {
                Text(if (checking) "Checking access…" else "Refresh access")
            }
        }
    }
}
