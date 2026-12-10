package com.tunemind.app.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.tunemind.app.billing.BillingUiState
import com.tunemind.app.ui.screens.TuneMindPricingScreen

/**
 * Full-screen Pricing, Tiers (Pro & Ultra) and Boost Top-Up modal wrapper.
 * Preserves existing call sites while elevating the paywall to an edge-to-edge full screen.
 */
@Composable
fun TuneMindProPaywallSheet(
    billingState: BillingUiState,
    triggerReason: String? = null,
    initialFocusTopUps: Boolean = false,
    onDismiss: () -> Unit,
    onSelectPlanAndPurchase: (productId: String) -> Unit,
    onSelectTopUpAndPurchase: (packId: String) -> Unit = {},
    onRestorePurchases: () -> Unit,
    onManageSubscription: () -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        TuneMindPricingScreen(
            billingState = billingState,
            triggerReason = triggerReason,
            initialFocusTopUps = initialFocusTopUps,
            onDismiss = onDismiss,
            onSelectPlanAndPurchase = onSelectPlanAndPurchase,
            onSelectTopUpAndPurchase = onSelectTopUpAndPurchase,
            onRestorePurchases = onRestorePurchases,
            onManageSubscription = onManageSubscription
        )
    }
}
