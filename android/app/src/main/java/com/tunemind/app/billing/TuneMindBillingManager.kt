package com.tunemind.app.billing

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import com.android.billingclient.api.AcknowledgePurchaseParams
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.ConsumeParams
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.PurchasesUpdatedListener
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams
import com.tunemind.app.data.auth.TuneMindAuthSessionManager
import com.tunemind.app.domain.network.BackendEndpointManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.TimeUnit

enum class TuneMindTier {
    FREE,
    PRO,
    ULTRA
}

data class PlayPlanUiModel(
    val productId: String,
    val tier: TuneMindTier,
    val title: String,
    val billingPeriod: String, // "MONTHLY" | "YEARLY"
    val periodLabel: String,
    val formattedPrice: String,
    val usdDisplay: String,
    val kesDisplay: String,
    val badge: String,
    val subtext: String,
    val voiceAllowanceSummary: String,
    val researchAllowanceSummary: String,
    val forYouAllowanceSummary: String,
    val hasFreeTrialOffer: Boolean = false,
    val isPlayProductReady: Boolean = false
)

data class TopUpPackUiModel(
    val productId: String,
    val title: String,
    val subtitle: String,
    val badge: String,
    val formattedPrice: String,
    val usdDisplay: String,
    val kesDisplay: String,
    val voiceMinutes: Int,
    val researchRequests: Int,
    val deepResearchRequests: Int,
    val forYouRequests: Int,
    val expiryDays: Int = 90,
    val isPlayProductReady: Boolean = false
)

data class BillingUiState(
    val playPurchasesEnabled: Boolean = false,
    val premiumAiEnabled: Boolean = false,
    val aiOpenAccess: Boolean = com.tunemind.app.BuildConfig.DEBUG && com.tunemind.app.BuildConfig.TUNEMIND_USB_BACKEND,
    val tier: TuneMindTier = TuneMindTier.FREE,
    val paywallEnforced: Boolean = true,
    val entitlementConfirmed: Boolean = false,
    val hasProAccess: Boolean = false,
    val hasUltraAccess: Boolean = false,
    val isTrial: Boolean = false,
    val activePlanId: String? = null,
    val trialDaysRemaining: Int = 0,
    val dailyAgentLimit: Int = 0,
    val dailyAgentUsed: Int = 0,
    val dailyAgentRemaining: Int = 0,
    val monthlyAgentLimit: Int = 0,
    val monthlyAgentUsed: Int = 0,
    val dailyVoiceMinutesLimit: Int = 0,
    val dailyVoiceMinutesUsed: Int = 0,
    val monthlyVoiceMinutesLimit: Int = 0,
    val monthlyVoiceMinutesUsed: Int = 0,
    val maxContinuousVoiceMinutes: Int = 0,
    val monthlyDeepResearchLimit: Int = 0,
    val monthlyDeepResearchUsed: Int = 0,
    val dailyForYouRefreshLimit: Int = 0,
    val dailyForYouRefreshesUsed: Int = 0,
    val monthlyForYouLimit: Int = 0,
    val monthlyForYouUsed: Int = 0,
    val boostVoiceMinutesRemaining: Int = 0,
    val boostResearchRemaining: Int = 0,
    val boostDeepResearchRemaining: Int = 0,
    val boostForYouRemaining: Int = 0,
    val boostExpiresAtMs: Long = 0L,
    val freeForYouDailyPicks: Int = 0,
    val usdToKesRate: Double = 130.15,
    val premiumAccessUntilMs: Long = 0L,
    val autoRenewing: Boolean = false,
    val isLoading: Boolean = false,
    val isPlayBillingReady: Boolean = false,
    val statusMessage: String? = null,
    val plans: List<PlayPlanUiModel> = defaultFallbackPlans(),
    val topUpPacks: List<TopUpPackUiModel> = defaultFallbackTopUpPacks()
) {
    val hasActivePremiumAccess: Boolean
        get() = hasProAccess && tier != TuneMindTier.FREE &&
            premiumAccessUntilMs > System.currentTimeMillis()

    val hasConfirmedPaywall: Boolean
        get() = entitlementConfirmed && paywallEnforced

    val hasAiFeatureAccess: Boolean
        get() = aiOpenAccess || (entitlementConfirmed && premiumAiEnabled &&
            (hasActivePremiumAccess || (com.tunemind.app.BuildConfig.DEBUG && !paywallEnforced)))

    val hasAnyBoostBalance: Boolean
        get() = boostVoiceMinutesRemaining > 0 ||
            boostResearchRemaining > 0 ||
            boostDeepResearchRemaining > 0 ||
            boostForYouRemaining > 0

    val isNearDailyLimit: Boolean
        get() {
            if (!hasConfirmedPaywall || !hasActivePremiumAccess) return false
            val agentHot = dailyAgentLimit > 0 && dailyAgentUsed >= (dailyAgentLimit * 0.8f).toInt()
            val voiceHot = dailyVoiceMinutesLimit > 0 && dailyVoiceMinutesUsed >= (dailyVoiceMinutesLimit * 0.75f).toInt()
            return agentHot || voiceHot
        }
}

private fun isEastAfricaLocale(): Boolean {
    val country = Locale.getDefault().country.uppercase(Locale.US)
    return country in setOf("KE", "TZ", "UG", "RW", "BI")
}

fun defaultFallbackPlans(): List<PlayPlanUiModel> {
    val eastAfrica = isEastAfricaLocale()
    return listOf(
        PlayPlanUiModel(
            productId = TuneMindBillingManager.PRODUCT_PRO_ANNUAL,
            tier = TuneMindTier.PRO,
            title = "TuneMind Pro · Yearly",
            billingPeriod = "YEARLY",
            periodLabel = "per year",
            formattedPrice = if (eastAfrica) "KSh 6,506" else "$49.99",
            usdDisplay = "$49.99 USD/yr",
            kesDisplay = "KSh 6,506/yr",
            badge = "Save 17% · Most Popular",
            subtext = "Equal to $4.17 / KSh 542 per mo · Billed yearly",
            voiceAllowanceSummary = "45 min/mo Live Voice (8 min/day)",
            researchAllowanceSummary = "120 Std + 8 Deep Research/mo",
            forYouAllowanceSummary = "35 For You 15-song drops/mo",
            hasFreeTrialOffer = false
        ),
        PlayPlanUiModel(
            productId = TuneMindBillingManager.PRODUCT_PRO_MONTHLY,
            tier = TuneMindTier.PRO,
            title = "TuneMind Pro · Monthly",
            billingPeriod = "MONTHLY",
            periodLabel = "per month",
            formattedPrice = if (eastAfrica) "KSh 399" else "$4.99",
            usdDisplay = "$4.99 USD/mo",
            kesDisplay = "KSh 399/mo",
            badge = "Essential AI",
            subtext = "Full Voice, Research & For You · Cancel anytime",
            voiceAllowanceSummary = "25 min/mo Live Voice (5 min/day)",
            researchAllowanceSummary = "60 Std + 3 Deep Research/mo",
            forYouAllowanceSummary = "30 For You 15-song drops/mo",
            hasFreeTrialOffer = false
        ),
        PlayPlanUiModel(
            productId = TuneMindBillingManager.PRODUCT_ULTRA_ANNUAL,
            tier = TuneMindTier.ULTRA,
            title = "TuneMind Ultra · Yearly",
            billingPeriod = "YEARLY",
            periodLabel = "per year",
            formattedPrice = if (eastAfrica) "KSh 19,521" else "$149.99",
            usdDisplay = "$149.99 USD/yr",
            kesDisplay = "KSh 19,521/yr",
            badge = "Save 17% · Power AI",
            subtext = "3x higher AI allowances all year · Billed yearly",
            voiceAllowanceSummary = "140 min/mo Live Voice (20 min/day)",
            researchAllowanceSummary = "350 Std + 30 Deep Research/mo",
            forYouAllowanceSummary = "60 For You 15-song drops/mo",
            hasFreeTrialOffer = false
        ),
        PlayPlanUiModel(
            productId = TuneMindBillingManager.PRODUCT_ULTRA_MONTHLY,
            tier = TuneMindTier.ULTRA,
            title = "TuneMind Ultra · Monthly",
            billingPeriod = "MONTHLY",
            periodLabel = "per month",
            formattedPrice = if (eastAfrica) "KSh 1,299" else "$14.99",
            usdDisplay = "$14.99 USD/mo",
            kesDisplay = "KSh 1,299/mo",
            badge = "Maximum Capacity",
            subtext = "Heavy listeners & deep music explorers · Cancel anytime",
            voiceAllowanceSummary = "90 min/mo Live Voice (15 min/day)",
            researchAllowanceSummary = "200 Std + 15 Deep Research/mo",
            forYouAllowanceSummary = "60 For You 15-song drops/mo",
            hasFreeTrialOffer = false
        )
    )
}

fun defaultFallbackTopUpPacks(): List<TopUpPackUiModel> {
    val eastAfrica = isEastAfricaLocale()
    return listOf(
        TopUpPackUiModel(
            productId = TuneMindBillingManager.TOPUP_VOICE_25,
            title = "+25 Live Voice Minutes",
            subtitle = "Keep talking right after hitting a daily or monthly Voice limit.",
            badge = "Voice Boost",
            formattedPrice = if (eastAfrica) "KSh 259" else "$1.99",
            usdDisplay = "$1.99 USD",
            kesDisplay = "KSh 259 KES",
            voiceMinutes = 25,
            researchRequests = 0,
            deepResearchRequests = 0,
            forYouRequests = 0,
            expiryDays = 90
        ),
        TopUpPackUiModel(
            productId = TuneMindBillingManager.TOPUP_RESEARCH_PACK,
            title = "+40 Std & +5 Deep Research",
            subtitle = "Extra Music Research & Graph detective queries for marathon sessions.",
            badge = "Research Boost",
            formattedPrice = if (eastAfrica) "KSh 259" else "$1.99",
            usdDisplay = "$1.99 USD",
            kesDisplay = "KSh 259 KES",
            voiceMinutes = 0,
            researchRequests = 40,
            deepResearchRequests = 5,
            forYouRequests = 0,
            expiryDays = 90
        ),
        TopUpPackUiModel(
            productId = TuneMindBillingManager.TOPUP_AI_ALL_IN,
            title = "All-In AI Power Boost",
            subtitle = "+30 Voice min, +50 Std Research, +6 Deep Research & +15 For You drops.",
            badge = "Best Value Boost",
            formattedPrice = if (eastAfrica) "KSh 519" else "$3.99",
            usdDisplay = "$3.99 USD",
            kesDisplay = "KSh 519 KES",
            voiceMinutes = 30,
            researchRequests = 50,
            deepResearchRequests = 6,
            forYouRequests = 15,
            expiryDays = 90
        )
    )
}

/**
 * Google Play Billing v7 + Backend Entitlement & Top-Up Manager for TuneMind Pro & Ultra.
 *
 * - Supports zero-trial Pro & Ultra subscriptions (SUBS) and 90-day consumable Boost Packs (INAPP).
 * - Preserves Play Store local currency (`formattedPrice`) as primary CTA display while exposing
 *   dual USD & KSH equivalents for transparent Kenyan + global pricing clarity.
 */
class TuneMindBillingManager private constructor(context: Context) : PurchasesUpdatedListener {

    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    private fun userPrefs() =
        com.tunemind.app.data.auth.TuneMindAccountStorage.getUserPrefs(appContext, PREFS_NAME)

    private val _state = MutableStateFlow(loadCachedState())
    val state: StateFlow<BillingUiState> = _state.asStateFlow()

    fun reloadForActiveAccount() {
        _state.value = loadCachedState()
        scope.launch {
            refreshEntitlementFromBackend()
        }
    }

    @Volatile
    private var subsDetailsMap: Map<String, ProductDetails> = emptyMap()

    @Volatile
    private var inappDetailsMap: Map<String, ProductDetails> = emptyMap()

    @Volatile
    private var isConnecting = false

    private val billingClient: BillingClient by lazy {
        BillingClient.newBuilder(appContext)
            .setListener(this)
            .enablePendingPurchases(
                PendingPurchasesParams.newBuilder()
                    .enableOneTimeProducts()
                    .enablePrepaidPlans()
                    .build()
            )
            .enableAutoServiceReconnection()
            .build()
    }

    fun initialize() {
        ensurePlayConnection()
        scope.launch {
            refreshEntitlementFromBackend()
        }
    }

    fun clearStatusMessage() {
        _state.value = _state.value.copy(statusMessage = null)
    }

    private fun ensurePlayConnection(onConnected: (() -> Unit)? = null) {
        if (billingClient.isReady) {
            onConnected?.invoke()
            return
        }
        if (isConnecting) return
        isConnecting = true

        runCatching {
            billingClient.startConnection(object : BillingClientStateListener {
                override fun onBillingSetupFinished(result: BillingResult) {
                    isConnecting = false
                    val ready = result.responseCode == BillingClient.BillingResponseCode.OK
                    _state.value = _state.value.copy(isPlayBillingReady = ready)
                    if (ready) {
                        queryPlayProducts()
                        queryAndRestoreActivePurchases(silent = true)
                        onConnected?.invoke()
                    }
                }

                override fun onBillingServiceDisconnected() {
                    isConnecting = false
                    _state.value = _state.value.copy(isPlayBillingReady = false)
                }
            })
        }.onFailure {
            isConnecting = false
        }
    }

    private fun queryPlayProducts() {
        if (!billingClient.isReady) return

        // 1. Subscriptions (Pro & Ultra Monthly/Yearly)
        val subsProducts = listOf(
            PRODUCT_PRO_ANNUAL,
            PRODUCT_PRO_MONTHLY,
            PRODUCT_ULTRA_ANNUAL,
            PRODUCT_ULTRA_MONTHLY
        ).map { pid ->
            QueryProductDetailsParams.Product.newBuilder()
                .setProductId(pid)
                .setProductType(BillingClient.ProductType.SUBS)
                .build()
        }
        billingClient.queryProductDetailsAsync(
            QueryProductDetailsParams.newBuilder().setProductList(subsProducts).build()
        ) { billingResult, result ->
            val detailsList = result.productDetailsList
            if (billingResult.responseCode == BillingClient.BillingResponseCode.OK && detailsList.isNotEmpty()) {
                val map = detailsList.associateBy { it.productId }
                subsDetailsMap = map
                _state.value = _state.value.copy(plans = buildPlansFromPlayDetails(map))
            }
        }

        // 2. Consumable Boost Packs (INAPP)
        val inappProducts = listOf(
            TOPUP_VOICE_25,
            TOPUP_RESEARCH_PACK,
            TOPUP_AI_ALL_IN
        ).map { pid ->
            QueryProductDetailsParams.Product.newBuilder()
                .setProductId(pid)
                .setProductType(BillingClient.ProductType.INAPP)
                .build()
        }
        billingClient.queryProductDetailsAsync(
            QueryProductDetailsParams.newBuilder().setProductList(inappProducts).build()
        ) { billingResult, result ->
            val detailsList = result.productDetailsList
            if (billingResult.responseCode == BillingClient.BillingResponseCode.OK && detailsList.isNotEmpty()) {
                val map = detailsList.associateBy { it.productId }
                inappDetailsMap = map
                _state.value = _state.value.copy(topUpPacks = buildTopUpsFromPlayDetails(map))
            }
        }
    }

    private fun buildPlansFromPlayDetails(detailsMap: Map<String, ProductDetails>): List<PlayPlanUiModel> {
        return defaultFallbackPlans().map { fallback ->
            val pd = detailsMap[fallback.productId] ?: return@map fallback
            val chosenOffer = pd.subscriptionOfferDetails.orEmpty().firstOrNull()
            val phases = chosenOffer?.pricingPhases?.pricingPhaseList.orEmpty()
            val paidPhase = phases.lastOrNull { it.priceAmountMicros > 0L } ?: phases.lastOrNull()
            val livePrice = paidPhase?.formattedPrice?.takeIf { it.isNotBlank() } ?: fallback.formattedPrice
            val isYearly = fallback.billingPeriod == "YEARLY"

            fallback.copy(
                formattedPrice = livePrice,
                subtext = "Billed $livePrice${if (isYearly) "/yr" else "/mo"} · Instant full activation",
                hasFreeTrialOffer = false,
                isPlayProductReady = chosenOffer != null
            )
        }
    }

    private fun buildTopUpsFromPlayDetails(detailsMap: Map<String, ProductDetails>): List<TopUpPackUiModel> {
        return defaultFallbackTopUpPacks().map { fallback ->
            val pd = detailsMap[fallback.productId] ?: return@map fallback
            val oneTime = pd.oneTimePurchaseOfferDetails
            val livePrice = oneTime?.formattedPrice?.takeIf { it.isNotBlank() } ?: fallback.formattedPrice
            fallback.copy(
                formattedPrice = livePrice,
                isPlayProductReady = oneTime != null
            )
        }
    }

    fun launchSubscriptionPurchase(activity: Activity, productId: String) {
        if (!_state.value.playPurchasesEnabled) {
            showPurchasesUnavailable()
            return
        }
        if (!billingClient.isReady) {
            _state.value = _state.value.copy(
                statusMessage = "Connecting to Google Play Store... please try again in a moment."
            )
            ensurePlayConnection()
            return
        }

        val details = subsDetailsMap[productId]
        val offer = details?.subscriptionOfferDetails?.firstOrNull()
        if (details == null || offer == null) {
            _state.value = _state.value.copy(
                statusMessage = "This plan ($productId) is syncing with Google Play Console. Make sure it is active in Play Console."
            )
            queryPlayProducts()
            return
        }

        val productParams = BillingFlowParams.ProductDetailsParams.newBuilder()
            .setProductDetails(details)
            .setOfferToken(offer.offerToken)
            .build()

        val flowParams = BillingFlowParams.newBuilder()
            .setProductDetailsParamsList(listOf(productParams))
            .build()

        val result = billingClient.launchBillingFlow(activity, flowParams)
        if (result.responseCode != BillingClient.BillingResponseCode.OK) {
            _state.value = _state.value.copy(
                statusMessage = "Google Play checkout couldn't open (${result.debugMessage.ifBlank { "code ${result.responseCode}" }})."
            )
        }
    }

    fun launchTopUpPurchase(activity: Activity, packId: String) {
        if (!_state.value.playPurchasesEnabled) {
            showPurchasesUnavailable()
            return
        }
        if (!billingClient.isReady) {
            _state.value = _state.value.copy(
                statusMessage = "Connecting to Google Play Store... please try again in a moment."
            )
            ensurePlayConnection()
            return
        }

        val details = inappDetailsMap[packId]
        val oneTime = details?.oneTimePurchaseOfferDetails
        if (details == null || oneTime == null) {
            _state.value = _state.value.copy(
                statusMessage = "Boost pack ($packId) is syncing with Google Play Console."
            )
            queryPlayProducts()
            return
        }

        val productParams = BillingFlowParams.ProductDetailsParams.newBuilder()
            .setProductDetails(details)
            .build()

        val flowParams = BillingFlowParams.newBuilder()
            .setProductDetailsParamsList(listOf(productParams))
            .build()

        val result = billingClient.launchBillingFlow(activity, flowParams)
        if (result.responseCode != BillingClient.BillingResponseCode.OK) {
            _state.value = _state.value.copy(
                statusMessage = "Boost checkout couldn't open (${result.debugMessage.ifBlank { "code ${result.responseCode}" }})."
            )
        }
    }

    fun restorePurchases() {
        _state.value = _state.value.copy(isLoading = true, statusMessage = null)
        if (!billingClient.isReady) {
            ensurePlayConnection {
                queryAndRestoreActivePurchases(silent = false)
            }
            scope.launch {
                refreshEntitlementFromBackend()
                _state.value = _state.value.copy(isLoading = false)
            }
            return
        }
        queryAndRestoreActivePurchases(silent = false)
    }

    private fun queryAndRestoreActivePurchases(silent: Boolean) {
        if (!billingClient.isReady) return
        val params = QueryPurchasesParams.newBuilder()
            .setProductType(BillingClient.ProductType.SUBS)
            .build()

        billingClient.queryPurchasesAsync(params) { billingResult, purchasesList ->
            if (billingResult.responseCode != BillingClient.BillingResponseCode.OK) {
                if (!silent) {
                    _state.value = _state.value.copy(
                        isLoading = false,
                        statusMessage = "Could not query Google Play purchases right now."
                    )
                }
                return@queryPurchasesAsync
            }

            val purchased = purchasesList.filter { it.purchaseState == Purchase.PurchaseState.PURCHASED }
            if (purchased.isEmpty()) {
                scope.launch {
                    refreshEntitlementFromBackend()
                    if (!silent) {
                        val hasPro = _state.value.hasProAccess
                        _state.value = _state.value.copy(
                            isLoading = false,
                            statusMessage = if (hasPro) "Subscription restored." else "No active Google Play subscription found for this account."
                        )
                    }
                }
                return@queryPurchasesAsync
            }

            scope.launch {
                var restoredAny = false
                for (purchase in purchased) {
                    if (verifyAndHandlePurchase(purchase)) restoredAny = true
                }
                _state.value = _state.value.copy(
                    isLoading = false,
                    statusMessage = if (!silent) {
                        if (restoredAny) "Subscription restored successfully." else "Could not verify active Google Play subscription."
                    } else _state.value.statusMessage
                )
            }
        }
    }

    override fun onPurchasesUpdated(billingResult: BillingResult, purchases: MutableList<Purchase>?) {
        when (billingResult.responseCode) {
            BillingClient.BillingResponseCode.OK -> {
                val list = purchases.orEmpty()
                if (list.isEmpty()) return
                _state.value = _state.value.copy(isLoading = true, statusMessage = null)
                scope.launch {
                    var anySuccess = false
                    var lastProductId = ""
                    for (purchase in list) {
                        if (purchase.purchaseState == Purchase.PurchaseState.PURCHASED) {
                            lastProductId = purchase.products.firstOrNull().orEmpty()
                            if (verifyAndHandlePurchase(purchase)) {
                                anySuccess = true
                            }
                        } else if (purchase.purchaseState == Purchase.PurchaseState.PENDING) {
                            _state.value = _state.value.copy(
                                isLoading = false,
                                statusMessage = "Payment pending in Google Play. Access unlocks automatically once confirmed."
                            )
                        }
                    }
                    val successLabel = when {
                        !anySuccess -> _state.value.statusMessage
                        lastProductId.startsWith("tunemind_boost_") -> "Boost pack activated! Extra AI capacity added to your account."
                        lastProductId.startsWith("tunemind_ultra_") -> "TuneMind Ultra activated! Enjoy expanded Voice, Research & For You."
                        else -> "TuneMind Pro activated! Enjoy Voice, Research Chat & For You."
                    }
                    _state.value = _state.value.copy(
                        isLoading = false,
                        statusMessage = successLabel
                    )
                }
            }
            BillingClient.BillingResponseCode.USER_CANCELED -> {
                _state.value = _state.value.copy(
                    isLoading = false,
                    statusMessage = null
                )
            }
            else -> {
                _state.value = _state.value.copy(
                    isLoading = false,
                    statusMessage = "Purchase could not be completed (Google Play code ${billingResult.responseCode})."
                )
            }
        }
    }

    private suspend fun verifyAndHandlePurchase(purchase: Purchase): Boolean {
        val productId = purchase.products.firstOrNull() ?: return false
        val verifiedOnBackend = verifyPurchaseWithBackend(
            productId = productId,
            purchaseToken = purchase.purchaseToken,
            orderId = purchase.orderId
        )

        if (!verifiedOnBackend) return false

        val isTopUp = productId.startsWith("tunemind_boost_")
        if (isTopUp) {
            withContext(Dispatchers.Main) {
                runCatching {
                    val consumeParams = ConsumeParams.newBuilder()
                        .setPurchaseToken(purchase.purchaseToken)
                        .build()
                    billingClient.consumeAsync(consumeParams) { res, _ ->
                        if (res.responseCode != BillingClient.BillingResponseCode.OK) {
                            Log.w(TAG, "Consume notice: ${res.responseCode} ${res.debugMessage}")
                        }
                    }
                }
            }
        } else if (!purchase.isAcknowledged) {
            withContext(Dispatchers.Main) {
                runCatching {
                    val ackParams = AcknowledgePurchaseParams.newBuilder()
                        .setPurchaseToken(purchase.purchaseToken)
                        .build()
                    billingClient.acknowledgePurchase(ackParams) { ackRes ->
                        if (ackRes.responseCode != BillingClient.BillingResponseCode.OK) {
                            Log.w(TAG, "Acknowledge notice: ${ackRes.responseCode} ${ackRes.debugMessage}")
                        }
                    }
                }
            }
        }
        return true
    }

    private suspend fun verifyPurchaseWithBackend(
        productId: String,
        purchaseToken: String,
        orderId: String?
    ): Boolean = withContext(Dispatchers.IO) {
        try {
            val baseUrl = BackendEndpointManager.getActiveHttpBaseUrl(appContext).trimEnd('/')
            val authSession = TuneMindAuthSessionManager.getInstance(appContext).sessionFlow.value
            val bodyJson = JSONObject().apply {
                put("userId", authSession.userId)
                authSession.email?.let { put("userEmail", it) }
                put("productId", productId)
                put("purchaseToken", purchaseToken)
                put("packageName", appContext.packageName)
                if (!orderId.isNullOrBlank()) put("orderId", orderId)
            }
            val reqBuilder = Request.Builder()
                .url("$baseUrl/api/v1/billing/google-play/verify")
                .post(bodyJson.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))

            val accessToken = TuneMindAuthSessionManager.getInstance(appContext).getAccessToken()
            if (accessToken.isNotBlank()) {
                reqBuilder.header("Authorization", "Bearer $accessToken")
            }

            httpClient.newCall(reqBuilder.build()).execute().use { resp ->
                val text = resp.body?.string().orEmpty()
                if (!resp.isSuccessful || text.isBlank()) return@withContext false
                val root = JSONObject(text)
                val entJson = root.optJSONObject("entitlement")
                if (entJson != null) {
                    applyEntitlementJson(entJson)
                }
                root.optBoolean("verified", false)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Backend Play verification error: ${e.message}")
            false
        }
    }

    suspend fun refreshEntitlementFromBackend(): BillingUiState = withContext(Dispatchers.IO) {
        try {
            val baseUrl = BackendEndpointManager.getActiveHttpBaseUrl(appContext).trimEnd('/')
            val authMgr = TuneMindAuthSessionManager.getInstance(appContext)
            val authSession = authMgr.sessionFlow.value
            val reqBuilder = Request.Builder()
                .url("$baseUrl/api/v1/billing/entitlement?userId=${Uri.encode(authSession.userId)}")
                .get()

            val accessToken = authMgr.ensureFreshAccessToken()
            if (accessToken.isBlank() || authMgr.sessionFlow.value.userId != authSession.userId) return@withContext _state.value
            reqBuilder.header("Authorization", "Bearer $accessToken")

            httpClient.newCall(reqBuilder.build()).execute().use { resp ->
                Log.d(TAG, "Entitlement request returned HTTP ${resp.code}")
                val text = resp.body?.string().orEmpty()
                if (resp.isSuccessful && text.isNotBlank() && authMgr.sessionFlow.value.userId == authSession.userId) {
                    val root = JSONObject(text)
                    val entJson = root.optJSONObject("entitlement")
                    if (entJson != null) {
                        applyEntitlementJson(entJson)
                    }
                }
            }
        } catch (e: Exception) {
            Log.d(TAG, "Billing entitlement refresh skipped: ${e.message}")
        }
        _state.value
    }

    fun showPurchasesUnavailable() {
        _state.value = _state.value.copy(statusMessage = "Subscriptions are not yet available.")
    }

    fun applyEntitlementJson(entJson: JSONObject) {
        val tierStr = entJson.optString("tier", "FREE").uppercase(Locale.US)
        val tier = when (tierStr) {
            "ULTRA" -> TuneMindTier.ULTRA
            "PRO" -> TuneMindTier.PRO
            else -> TuneMindTier.FREE
        }
        val boostJson = entJson.optJSONObject("boostWallet")
        val next = _state.value.copy(
            tier = tier,
            playPurchasesEnabled = false,
            premiumAiEnabled = entJson.optBoolean("premiumAiEnabled", false),
            aiOpenAccess = entJson.optBoolean("aiOpenAccess",
                com.tunemind.app.BuildConfig.DEBUG && com.tunemind.app.BuildConfig.TUNEMIND_USB_BACKEND),
            paywallEnforced = entJson.optBoolean("paywallEnforced", true),
            entitlementConfirmed = true,
            hasProAccess = entJson.optBoolean("hasProAccess", false) &&
                entJson.optString("verificationMode") != "play_token_recorded_pending_service_account",
            hasUltraAccess = entJson.optBoolean("hasUltraAccess", tier == TuneMindTier.ULTRA),
            isTrial = false,
            activePlanId = entJson.optString("planId", "").takeIf { it.isNotBlank() && it != "null" },
            trialDaysRemaining = 0,
            dailyAgentLimit = entJson.optInt("dailyAgentLimit", 0),
            dailyAgentUsed = entJson.optInt("dailyAgentUsed", 0),
            dailyAgentRemaining = entJson.optInt("dailyAgentRemaining", 0),
            monthlyAgentLimit = entJson.optInt("monthlyAgentLimit", 0),
            monthlyAgentUsed = entJson.optInt("monthlyAgentUsed", 0),
            dailyVoiceMinutesLimit = entJson.optInt("dailyVoiceMinutesLimit", 0),
            dailyVoiceMinutesUsed = entJson.optInt("dailyVoiceMinutesUsed", 0),
            monthlyVoiceMinutesLimit = entJson.optInt("monthlyVoiceMinutesLimit", 0),
            monthlyVoiceMinutesUsed = entJson.optInt("monthlyVoiceMinutesUsed", 0),
            maxContinuousVoiceMinutes = entJson.optInt("maxContinuousVoiceMinutes", 0),
            monthlyDeepResearchLimit = entJson.optInt("monthlyDeepResearchLimit", 0),
            monthlyDeepResearchUsed = entJson.optInt("monthlyDeepResearchUsed", 0),
            dailyForYouRefreshLimit = entJson.optInt("dailyForYouRefreshLimit", 0),
            dailyForYouRefreshesUsed = entJson.optInt("dailyForYouRefreshesUsed", 0),
            monthlyForYouLimit = entJson.optInt("monthlyForYouLimit", 0),
            monthlyForYouUsed = entJson.optInt("monthlyForYouUsed", 0),
            boostVoiceMinutesRemaining = boostJson?.optInt("voiceMinutesRemaining", 0) ?: 0,
            boostResearchRemaining = boostJson?.optInt("researchRemaining", 0) ?: 0,
            boostDeepResearchRemaining = boostJson?.optInt("deepResearchRemaining", 0) ?: 0,
            boostForYouRemaining = boostJson?.optInt("forYouRemaining", 0) ?: 0,
            boostExpiresAtMs = boostJson?.optLong("expiresAtMs", 0L) ?: 0L,
            freeForYouDailyPicks = 0,
            usdToKesRate = entJson.optDouble("usdToKesRate", 130.15),
            premiumAccessUntilMs = if (tier == TuneMindTier.FREE) 0L else entJson.optLong("currentPeriodEndMs"),
            autoRenewing = entJson.optBoolean("autoRenewing", false)
        )
        _state.value = next
        saveCachedState(next)
    }

    fun openManageSubscriptionsInPlayStore(activityContext: Context) {
        val sku = _state.value.activePlanId ?: PRODUCT_PRO_ANNUAL
        val url = "https://play.google.com/store/account/subscriptions?sku=${Uri.encode(sku)}&package=${Uri.encode(appContext.packageName)}"
        runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            activityContext.startActivity(intent)
        }
    }

    private fun saveCachedState(s: BillingUiState) {
        runCatching {
            val obj = JSONObject().apply {
                put("tier", s.tier.name)
                put("paywallEnforced", s.paywallEnforced)
                put("hasProAccess", s.hasProAccess)
                put("hasUltraAccess", s.hasUltraAccess)
                put("planId", s.activePlanId ?: "")
                put("dailyAgentLimit", s.dailyAgentLimit)
                put("dailyAgentUsed", s.dailyAgentUsed)
                put("dailyAgentRemaining", s.dailyAgentRemaining)
                put("monthlyAgentLimit", s.monthlyAgentLimit)
                put("monthlyAgentUsed", s.monthlyAgentUsed)
                put("dailyVoiceMinutesLimit", s.dailyVoiceMinutesLimit)
                put("dailyVoiceMinutesUsed", s.dailyVoiceMinutesUsed)
                put("monthlyVoiceMinutesLimit", s.monthlyVoiceMinutesLimit)
                put("monthlyVoiceMinutesUsed", s.monthlyVoiceMinutesUsed)
                put("maxContinuousVoiceMinutes", s.maxContinuousVoiceMinutes)
                put("monthlyDeepResearchLimit", s.monthlyDeepResearchLimit)
                put("monthlyDeepResearchUsed", s.monthlyDeepResearchUsed)
                put("dailyForYouRefreshLimit", s.dailyForYouRefreshLimit)
                put("dailyForYouRefreshesUsed", s.dailyForYouRefreshesUsed)
                put("monthlyForYouLimit", s.monthlyForYouLimit)
                put("monthlyForYouUsed", s.monthlyForYouUsed)
                put("boostVoiceMinutesRemaining", s.boostVoiceMinutesRemaining)
                put("boostResearchRemaining", s.boostResearchRemaining)
                put("boostDeepResearchRemaining", s.boostDeepResearchRemaining)
                put("boostForYouRemaining", s.boostForYouRemaining)
                put("boostExpiresAtMs", s.boostExpiresAtMs)
                put("usdToKesRate", s.usdToKesRate)
                put("premiumAccessUntilMs", s.premiumAccessUntilMs)
                put("autoRenewing", s.autoRenewing)
            }
            userPrefs().edit().putString(KEY_CACHED_ENTITLEMENT, obj.toString()).apply()
        }
    }

    private fun loadCachedState(): BillingUiState {
        return runCatching {
            val raw = userPrefs().getString(KEY_CACHED_ENTITLEMENT, null) ?: return BillingUiState()
            val obj = JSONObject(raw)
            val tierStr = obj.optString("tier", "FREE")
            val tier = runCatching { TuneMindTier.valueOf(tierStr) }.getOrDefault(TuneMindTier.FREE)
            BillingUiState(
                tier = tier,
                paywallEnforced = obj.optBoolean("paywallEnforced", true),
                hasProAccess = obj.optBoolean("hasProAccess", tier != TuneMindTier.FREE),
                hasUltraAccess = obj.optBoolean("hasUltraAccess", tier == TuneMindTier.ULTRA),
                isTrial = false,
                activePlanId = obj.optString("planId", "").takeIf { it.isNotBlank() },
                dailyAgentLimit = obj.optInt("dailyAgentLimit", 0),
                dailyAgentUsed = obj.optInt("dailyAgentUsed", 0),
                dailyAgentRemaining = obj.optInt("dailyAgentRemaining", 0),
                monthlyAgentLimit = obj.optInt("monthlyAgentLimit", 0),
                monthlyAgentUsed = obj.optInt("monthlyAgentUsed", 0),
                dailyVoiceMinutesLimit = obj.optInt("dailyVoiceMinutesLimit", 0),
                dailyVoiceMinutesUsed = obj.optInt("dailyVoiceMinutesUsed", 0),
                monthlyVoiceMinutesLimit = obj.optInt("monthlyVoiceMinutesLimit", 0),
                monthlyVoiceMinutesUsed = obj.optInt("monthlyVoiceMinutesUsed", 0),
                maxContinuousVoiceMinutes = obj.optInt("maxContinuousVoiceMinutes", 0),
                monthlyDeepResearchLimit = obj.optInt("monthlyDeepResearchLimit", 0),
                monthlyDeepResearchUsed = obj.optInt("monthlyDeepResearchUsed", 0),
                dailyForYouRefreshLimit = obj.optInt("dailyForYouRefreshLimit", 0),
                dailyForYouRefreshesUsed = obj.optInt("dailyForYouRefreshesUsed", 0),
                monthlyForYouLimit = obj.optInt("monthlyForYouLimit", 0),
                monthlyForYouUsed = obj.optInt("monthlyForYouUsed", 0),
                boostVoiceMinutesRemaining = obj.optInt("boostVoiceMinutesRemaining", 0),
                boostResearchRemaining = obj.optInt("boostResearchRemaining", 0),
                boostDeepResearchRemaining = obj.optInt("boostDeepResearchRemaining", 0),
                boostForYouRemaining = obj.optInt("boostForYouRemaining", 0),
                boostExpiresAtMs = obj.optLong("boostExpiresAtMs", 0L),
                usdToKesRate = obj.optDouble("usdToKesRate", 130.15),
                premiumAccessUntilMs = obj.optLong("premiumAccessUntilMs"),
                autoRenewing = obj.optBoolean("autoRenewing", false)
            )
        }.getOrDefault(BillingUiState())
    }

    companion object {
        private const val TAG = "TuneMindBillingManager"
        private const val PREFS_NAME = "tunemind_billing_entitlement_v2"
        private const val KEY_CACHED_ENTITLEMENT = "entitlement_json"

        const val PRODUCT_PRO_MONTHLY = "tunemind_pro_monthly"
        const val PRODUCT_PRO_ANNUAL = "tunemind_pro_annual"
        const val PRODUCT_ULTRA_MONTHLY = "tunemind_ultra_monthly"
        const val PRODUCT_ULTRA_ANNUAL = "tunemind_ultra_annual"

        // Backward-compatible aliases
        const val PRODUCT_ANNUAL = PRODUCT_PRO_ANNUAL
        const val PRODUCT_MONTHLY = PRODUCT_PRO_MONTHLY

        // Consumable Boost / Top-Up Packs (INAPP)
        const val TOPUP_VOICE_25 = "tunemind_boost_voice_25"
        const val TOPUP_RESEARCH_PACK = "tunemind_boost_research_pack"
        const val TOPUP_AI_ALL_IN = "tunemind_boost_ai_all_in"

        @Volatile
        private var INSTANCE: TuneMindBillingManager? = null

        fun getInstance(context: Context): TuneMindBillingManager {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: TuneMindBillingManager(context.applicationContext).also { INSTANCE = it }
            }
        }
    }
}
