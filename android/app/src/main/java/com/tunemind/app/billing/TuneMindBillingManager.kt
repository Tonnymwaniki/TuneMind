package com.tunemind.app.billing

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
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
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.async
import kotlinx.coroutines.Deferred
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
    val trialOfferLabel: String? = null,
    val isPlayProductReady: Boolean = false
)

data class PlayBoostPackUiModel(
    val productId: String,
    val title: String,
    val subtitle: String,
    val formattedPrice: String = "",
    val voiceMinutes: Int = 0,
    val researchRequests: Int = 0,
    val isPlayProductReady: Boolean = false
)

data class BillingUiState(
    val playPurchasesEnabled: Boolean = false,
    val premiumAiEnabled: Boolean = false,
    val aiOpenAccess: Boolean = com.tunemind.app.BuildConfig.DEBUG && com.tunemind.app.BuildConfig.TUNEMIND_USB_BACKEND,
    val tier: TuneMindTier = TuneMindTier.FREE,
    val paywallEnforced: Boolean = true,
    val entitlementConfirmed: Boolean = false,
    val entitlementOwner: String = "",
    val reviewer: ReviewerAccess? = null,
    val hasProAccess: Boolean = false,
    val hasUltraAccess: Boolean = false,
    val isTrial: Boolean = false,
    val activePlanId: String? = null,
    val billingSource: String = "none",
    val trialEndsAtMs: Long = 0L,
    val trialDaysRemaining: Int = 0,
    val dailyAgentLimit: Int = 0,
    val dailyAgentUsed: Int = 0,
    val dailyAgentRemaining: Int = 0,
    val weeklyAgentLimit: Int = 0,
    val weeklyAgentUsed: Int = 0,
    val monthlyAgentLimit: Int = 0,
    val monthlyAgentUsed: Int = 0,
    val dailyVoiceMinutesLimit: Int = 0,
    val dailyVoiceMinutesUsed: Int = 0,
    val dailyVoiceSecondsUsed: Int = 0,
    val weeklyVoiceMinutesLimit: Int = 0,
    val weeklyVoiceMinutesUsed: Int = 0,
    val weeklyVoiceSecondsUsed: Int = 0,
    val monthlyVoiceMinutesLimit: Int = 0,
    val monthlyVoiceMinutesUsed: Int = 0,
    val monthlyVoiceSecondsUsed: Int = 0,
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
    val checkingPrices: Boolean = false,
    val statusMessage: String? = null,
    val plans: List<PlayPlanUiModel> = defaultFallbackPlans(),
    val boostPacks: List<PlayBoostPackUiModel> = defaultFallbackBoostPacks(),
) {
    internal val hasAllPrices: Boolean
        get() = isPlayBillingReady && plans.isNotEmpty() && plans.all { it.isPlayProductReady }

    internal fun disconnectedFromPlay() = copy(
        isPlayBillingReady = false, plans = defaultFallbackPlans(), boostPacks = defaultFallbackBoostPacks()
    )

    val hasReviewerAccess: Boolean
        get() = entitlementConfirmed && reviewer?.activeFor(entitlementOwner) == true
    val hasActiveTrial: Boolean
        get() = entitlementConfirmed && isTrial && billingSource == "discovery_trial" &&
            trialDaysRemaining > 0 && trialEndsAtMs > System.currentTimeMillis()
    val hasActivePremiumAccess: Boolean
        get() = hasPaidAccess || hasReviewerAccess || hasActiveTrial
    val hasPaidAccess: Boolean
        get() = entitlementConfirmed && hasProAccess && tier != TuneMindTier.FREE &&
            billingSource == "google_play" &&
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
            if (!hasConfirmedPaywall || !hasActivePremiumAccess || hasAnyBoostBalance) return false
            val agentLeftToday = (dailyAgentLimit - dailyAgentUsed).coerceAtLeast(0)
            val voiceUsedTodaySec = if (dailyVoiceSecondsUsed > 0) dailyVoiceSecondsUsed else dailyVoiceMinutesUsed * 60
            val voiceLimitTodaySec = dailyVoiceMinutesLimit * 60
            val voiceLeftTodaySec = (voiceLimitTodaySec - voiceUsedTodaySec).coerceAtLeast(0)
            val agentHot = dailyAgentLimit >= 4 && dailyAgentUsed > 0 && agentLeftToday <= 1
            val voiceHot = voiceLimitTodaySec >= 180 && voiceUsedTodaySec > 0 && voiceLeftTodaySec <= 60
            return agentHot || voiceHot
        }
}

fun defaultFallbackBoostPacks(): List<PlayBoostPackUiModel> = listOf(
    PlayBoostPackUiModel(
        productId = TuneMindBillingManager.PRODUCT_BOOST_VOICE,
        title = "Voice Boost",
        subtitle = "+10 Voice minutes · valid 30 days",
        voiceMinutes = 10
    ),
    PlayBoostPackUiModel(
        productId = TuneMindBillingManager.PRODUCT_BOOST_CHAT,
        title = "Chat Boost",
        subtitle = "+25 Research Chat requests · valid 30 days",
        researchRequests = 25
    ),
    PlayBoostPackUiModel(
        productId = TuneMindBillingManager.PRODUCT_BOOST_AI,
        title = "AI Power Boost",
        subtitle = "+15 Voice min & +25 Research Chat · valid 30 days",
        voiceMinutes = 15,
        researchRequests = 25
    )
)

fun defaultFallbackPlans(): List<PlayPlanUiModel> = listOf(
    Triple(TuneMindBillingManager.PRODUCT_PRO_MONTHLY, TuneMindTier.PRO, 30 to 120),
    Triple(TuneMindBillingManager.PRODUCT_ULTRA_MONTHLY, TuneMindTier.ULTRA, 75 to 300)
).map { (product, tier, allowance) ->
    PlayPlanUiModel(
        productId = product, tier = tier,
        title = if (tier == TuneMindTier.PRO) "TuneMind Pro" else "TuneMind Ultra",
        billingPeriod = "MONTHLY", periodLabel = "per month",
        formattedPrice = "Price unavailable", usdDisplay = "", kesDisplay = "", badge = "",
        subtext = "Renews monthly through Google Play until cancelled",
        voiceAllowanceSummary = allowance.first.toString() + " Voice minutes/month",
        researchAllowanceSummary = allowance.second.toString() + " Research Chat requests/month",
        forYouAllowanceSummary = "17 daily picks (5 Familiar · 5 Balanced · 5 Explore + 2 Wildcards)"
    )
}

internal suspend fun refreshPlayPrices(fetch: () -> Unit, awaitComplete: suspend (Long) -> Boolean) {
    for (timeout in listOf(2500L, 5000L, 10000L)) {
        fetch()
        if (awaitComplete(timeout)) return
    }
}

/** Connects the monthly Play catalog to TuneMind's verified backend entitlements. */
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

    @Synchronized fun reloadForActiveAccount() {
        val owner = TuneMindAuthSessionManager.getInstance(appContext).sessionFlow.value.userId
        if (owner.isBlank() || owner != refreshOwner) {
            refreshSequence.incrementAndGet()
            inFlight = null
        }
        catalogGeneration.incrementAndGet()
        subsDetailsMap = emptyMap()
        inAppDetailsMap = emptyMap()
        activePurchases = emptyList()
        val cached = loadCachedState()
        _state.update { it.forAccountReload(owner, cached) }
        scope.launch {
            refreshEntitlementFromBackend()
            withContext(Dispatchers.Main) {
                if (billingClient.isReady) {
                    queryPlayProducts()
                    queryAndRestoreActivePurchases(silent = true)
                } else ensurePlayConnection()
            }
        }
    }

    @Volatile
    private var subsDetailsMap: Map<String, ProductDetails> = emptyMap()

    @Volatile
    private var inAppDetailsMap: Map<String, ProductDetails> = emptyMap()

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

    private val catalogGeneration = java.util.concurrent.atomic.AtomicLong()
    private val refreshRequests = MutableStateFlow(0L)

    // Called only while a subscription screen is resumed. Leaving it cancels the retries.
    suspend fun watchPlayPrices() {
        refreshRequests.collectLatest {
            try {
                _state.update { it.copy(checkingPrices = true) }
                refreshPlayPrices(
                    fetch = { if (billingClient.isReady) queryPlayProducts() else ensurePlayConnection() },
                    awaitComplete = { timeout ->
                        withTimeoutOrNull(timeout) { state.first { it.hasAllPrices } } != null
                    }
                )
            } finally {
                _state.update { it.copy(checkingPrices = false) }
            }
        }
    }

    suspend fun refreshSubscription(): BillingUiState {
        refreshRequests.update { it + 1 }
        return refreshEntitlementFromBackend()
    }

    fun initialize() {
        ensurePlayConnection()
        scope.launch {
            refreshEntitlementFromBackend()
        }
    }

    fun clearStatusMessage() {
        _state.update { it.copy(statusMessage = null) }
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
                    _state.update { it.copy(isPlayBillingReady = ready) }
                    if (!ready) Log.w(TAG, "Play setup code=${result.responseCode}")
                    if (ready) {
                        queryPlayProducts()
                        queryAndRestoreActivePurchases(silent = true)
                        onConnected?.invoke()
                    }
                }

                override fun onBillingServiceDisconnected() {
                    isConnecting = false
                    catalogGeneration.incrementAndGet()
                    subsDetailsMap = emptyMap()
                    inAppDetailsMap = emptyMap()
                    val previous = _state.value
                    _state.update { it.disconnectedFromPlay() }
                    if (!previous.checkingPrices && previous.isPlayBillingReady) refreshRequests.update { it + 1 }
                }
            })
        }.onFailure {
            isConnecting = false
        }
    }

    private fun queryPlayProducts() {
        if (!billingClient.isReady) return

        val generation = catalogGeneration.incrementAndGet()
        // Pro and Ultra monthly base plans
        val subsProducts = listOf(PRODUCT_PRO_MONTHLY, PRODUCT_ULTRA_MONTHLY).map { pid ->
            QueryProductDetailsParams.Product.newBuilder()
                .setProductId(pid)
                .setProductType(BillingClient.ProductType.SUBS)
                .build()
        }
        billingClient.queryProductDetailsAsync(
            QueryProductDetailsParams.newBuilder().setProductList(subsProducts).build()
        ) { billingResult, result ->
            if (generation != catalogGeneration.get() || !billingClient.isReady) return@queryProductDetailsAsync
            val ok = billingResult.responseCode == BillingClient.BillingResponseCode.OK
            val map = result.productDetailsList.associateBy { it.productId }
            if (ok) {
                subsDetailsMap = map
                val plans = buildPlansFromPlayDetails(map)
                _state.update { it.copy(isPlayBillingReady = true, plans = plans) }
            }
            if (!ok || !_state.value.hasAllPrices) {
                val missing = result.unfetchedProductList.map { it.statusCode }
                Log.w(TAG, "Play subscriptions code=${billingResult.responseCode} returned=${map.size} unfetched=$missing")
            }
        }

        // 2. One-Time Boost Packs (INAPP consumables)
        val boostProducts = listOf(PRODUCT_BOOST_VOICE, PRODUCT_BOOST_CHAT, PRODUCT_BOOST_AI).map { pid ->
            QueryProductDetailsParams.Product.newBuilder()
                .setProductId(pid)
                .setProductType(BillingClient.ProductType.INAPP)
                .build()
        }
        billingClient.queryProductDetailsAsync(
            QueryProductDetailsParams.newBuilder().setProductList(boostProducts).build()
        ) { billingResult, result ->
            if (generation != catalogGeneration.get() || !billingClient.isReady) return@queryProductDetailsAsync
            val detailsList = result.productDetailsList
            if (billingResult.responseCode == BillingClient.BillingResponseCode.OK && detailsList.isNotEmpty()) {
                val map = detailsList.associateBy { it.productId }
                inAppDetailsMap = map
                _state.update { it.copy(boostPacks = buildBoostPacksFromPlayDetails(map)) }
            }
        }
    }

    private fun buildBoostPacksFromPlayDetails(details: Map<String, ProductDetails>): List<PlayBoostPackUiModel> =
        defaultFallbackBoostPacks().map { pack ->
            val price = details[pack.productId]?.oneTimePurchaseOfferDetails?.formattedPrice
            pack.copy(formattedPrice = price ?: "", isPlayProductReady = !price.isNullOrBlank())
        }

    fun launchBoostPurchase(activity: Activity, productId: String) {
        if (!_state.value.playPurchasesEnabled) {
            showPurchasesUnavailable()
            return
        }
        val details = inAppDetailsMap[productId]
        if (!billingClient.isReady || details == null) {
            _state.update { it.copy(statusMessage = "Connecting to Google Play. Try again when pricing is available.") }
            if (billingClient.isReady) queryPlayProducts() else ensurePlayConnection()
            return
        }
        scope.launch {
            _state.update { it.copy(isLoading = true, statusMessage = null) }
            val auth = TuneMindAuthSessionManager.getInstance(appContext)
            val user = auth.sessionFlow.value.userId
            val accountId = preparePlayAccount()
            if (accountId == null || auth.sessionFlow.value.userId != user || activity.isFinishing || activity.isDestroyed) {
                _state.update { it.copy(isLoading = false, statusMessage = "Google Play could not start checkout. Refresh access and try again.") }
                return@launch
            }
            val params = BillingFlowParams.ProductDetailsParams.newBuilder()
                .setProductDetails(details)
                .build()
            val checkout = BillingFlowParams.newBuilder()
                .setObfuscatedAccountId(accountId)
                .setProductDetailsParamsList(listOf(params))
                .build()
            val result = withContext(Dispatchers.Main) { billingClient.launchBillingFlow(activity, checkout) }
            if (result.responseCode != BillingClient.BillingResponseCode.OK) {
                _state.update { it.copy(isLoading = false, statusMessage = "Google Play checkout could not open. Try again.") }
            }
        }
    }

    private fun ProductDetails.monthlyOffer(): ProductDetails.SubscriptionOfferDetails? {
        val basePlan = when (productId) {
            PRODUCT_PRO_MONTHLY -> "pro-monthly"
            PRODUCT_ULTRA_MONTHLY -> "ultra-monthly"
            else -> return null
        }
        val matchingOffers = subscriptionOfferDetails.orEmpty().filter { it.basePlanId == basePlan }
        // 1. Prefer an eligible Google Play Free Trial offer (0-price intro phase -> P1M recurring) when configured in Play Console
        val playTrialOffer = matchingOffers.firstOrNull { offer ->
            val phases = offer.pricingPhases.pricingPhaseList
            phases.size >= 2 &&
                phases.first().priceAmountMicros == 0L &&
                phases.last().let {
                    it.billingPeriod == "P1M" &&
                        it.recurrenceMode == ProductDetails.RecurrenceMode.INFINITE_RECURRING &&
                        it.priceAmountMicros > 0L
                }
        }
        if (playTrialOffer != null) return playTrialOffer

        // 2. Fallback to the standard monthly base plan
        return matchingOffers.firstOrNull { offer ->
            offer.offerId == null &&
                offer.pricingPhases.pricingPhaseList.singleOrNull()?.let {
                    it.billingPeriod == "P1M" &&
                        it.recurrenceMode == ProductDetails.RecurrenceMode.INFINITE_RECURRING &&
                        it.priceAmountMicros > 0
                } == true
        }
    }

    private fun formatPlayTrialPeriod(isoPeriod: String): String = when (isoPeriod.uppercase(Locale.US)) {
        "P7D", "P1W" -> "7 days free"
        "P14D", "P2W" -> "14 days free"
        "P3D" -> "3 days free"
        else -> "Free trial"
    }

    private fun buildPlansFromPlayDetails(details: Map<String, ProductDetails>): List<PlayPlanUiModel> =
        defaultFallbackPlans().map { plan ->
            val offer = details[plan.productId]?.monthlyOffer()
            val phases = offer?.pricingPhases?.pricingPhaseList.orEmpty()
            val recurringPhase = phases.lastOrNull { it.priceAmountMicros > 0L }
            val freePhase = phases.firstOrNull { it.priceAmountMicros == 0L }
            val hasTrial = freePhase != null && recurringPhase != null
            val trialLabel = if (hasTrial) formatPlayTrialPeriod(freePhase!!.billingPeriod) else null
            plan.copy(
                formattedPrice = recurringPhase?.formattedPrice ?: plan.formattedPrice,
                hasFreeTrialOffer = hasTrial,
                trialOfferLabel = trialLabel,
                isPlayProductReady = recurringPhase != null
            )
        }

    fun launchSubscriptionPurchase(activity: Activity, productId: String) {
        if (!_state.value.playPurchasesEnabled) {
            showPurchasesUnavailable()
            return
        }
        val details = subsDetailsMap[productId]
        val offer = details?.monthlyOffer()
        if (!billingClient.isReady || details == null || offer == null) {
            _state.update { it.copy(statusMessage = "Connecting to Google Play. Try again when pricing is available.") }
            if (billingClient.isReady) queryPlayProducts() else ensurePlayConnection()
            return
        }
        scope.launch {
            _state.update { it.copy(isLoading = true, statusMessage = null) }
            val auth = TuneMindAuthSessionManager.getInstance(appContext)
            val user = auth.sessionFlow.value.userId
            val accountId = preparePlayAccount()
            if (accountId == null || auth.sessionFlow.value.userId != user || activity.isFinishing || activity.isDestroyed) {
                _state.update { it.copy(isLoading = false, statusMessage = "Google Play could not start checkout. Refresh access and try again.") }
                return@launch
            }
            val current = _state.value.activePlanId
            val params = BillingFlowParams.ProductDetailsParams.newBuilder()
                .setProductDetails(details).setOfferToken(offer.offerToken)
            val flow = BillingFlowParams.newBuilder().setObfuscatedAccountId(accountId)
            if (_state.value.hasPaidAccess && current != null) {
                if (current == productId) {
                    _state.update { it.copy(isLoading = false) }
                    return@launch
                }
                val existing = activePurchases.firstOrNull {
                    current in it.products && it.accountIdentifiers?.obfuscatedAccountId == accountId
                }
                if (existing == null) {
                    _state.update { it.copy(isLoading = false, statusMessage = "Restore your purchase using the original Google Play account before switching plans.") }
                    return@launch
                }
                val mode = if (productId == PRODUCT_ULTRA_MONTHLY) {
                    BillingFlowParams.ProductDetailsParams.SubscriptionProductReplacementParams.ReplacementMode.CHARGE_PRORATED_PRICE
                } else {
                    BillingFlowParams.ProductDetailsParams.SubscriptionProductReplacementParams.ReplacementMode.DEFERRED
                }
                params.setSubscriptionProductReplacementParams(
                    BillingFlowParams.ProductDetailsParams.SubscriptionProductReplacementParams.newBuilder()
                        .setOldProductId(current).setReplacementMode(mode).build()
                )
                flow.setSubscriptionUpdateParams(
                    BillingFlowParams.SubscriptionUpdateParams.newBuilder().setOldPurchaseToken(existing.purchaseToken).build()
                )
            }
            val checkout = flow.setProductDetailsParamsList(listOf(params.build())).build()
            when (productId) {
                "tunemind_pro" -> com.tunemind.app.ProductAnalytics.track(activity, com.tunemind.app.ProductAnalytics.Event.pro_attempt)
                "tunemind_ultra" -> com.tunemind.app.ProductAnalytics.track(activity, com.tunemind.app.ProductAnalytics.Event.ultra_attempt)
            }
            val result = withContext(Dispatchers.Main) { billingClient.launchBillingFlow(activity, checkout) }
            if (result.responseCode != BillingClient.BillingResponseCode.OK) {
                com.tunemind.app.ProductAnalytics.track(activity, com.tunemind.app.ProductAnalytics.Event.checkout_failed)
                val message = if (result.responseCode == BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED)
                    "Google Play already has this purchase. Tap Restore purchases."
                else "Google Play checkout could not open. Try again."
                _state.update { it.copy(isLoading = false, statusMessage = message) }
            }
        }
    }

    private var activePurchases: List<Purchase> = emptyList()

    private suspend fun preparePlayAccount(): String? = withContext(Dispatchers.IO) {
        runCatching {
            val auth = TuneMindAuthSessionManager.getInstance(appContext)
            val token = auth.ensureFreshAccessToken()
            if (token.isBlank()) return@withContext null
            val base = BackendEndpointManager.getActiveHttpBaseUrl(appContext).trimEnd('/')
            val request = Request.Builder().url(base + "/api/v1/billing/google-play/account")
                .header("Authorization", "Bearer " + token)
                .post("{}".toRequestBody("application/json".toMediaType())).build()
            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) null else JSONObject(response.body?.string().orEmpty()).getString("accountId")
            }
        }.getOrNull()
    }

    fun restorePurchases() {
        _state.update { it.copy(isLoading = true, statusMessage = null) }
        if (!billingClient.isReady) {
            ensurePlayConnection {
                queryAndRestoreActivePurchases(silent = false)
            }
            scope.launch {
                refreshEntitlementFromBackend()
                _state.update { it.copy(isLoading = false) }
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
                    _state.update { current -> current.copy(
                        isLoading = false,
                        statusMessage = "Could not query Google Play purchases right now."
                    ) }
                }
                return@queryPurchasesAsync
            }

            val purchased = purchasesList.filter { it.purchaseState == Purchase.PurchaseState.PURCHASED }
            activePurchases = purchased
            if (purchased.isEmpty()) {
                scope.launch {
                    refreshEntitlementFromBackend()
                    if (!silent) {
                        _state.update { current ->
                            current.copy(isLoading = false, statusMessage = when {
                                current.hasPaidAccess -> "Your Google Play subscription is active."
                                current.hasActiveTrial -> "Your free trial is active."
                                current.hasReviewerAccess -> "Your reviewer access is active."
                                !current.entitlementConfirmed -> "Couldn’t verify access. Check your connection and retry."
                                else -> "No active Google Play subscription found for this account."
                            })
                        }
                    }
                }
                return@queryPurchasesAsync
            }

            scope.launch {
                var restoredAny = false
                for (purchase in purchased) {
                    if (verifyAndHandlePurchase(purchase)) restoredAny = true
                }
                _state.update { current -> current.copy(
                    isLoading = false,
                    statusMessage = if (!silent) {
                        if (restoredAny) "Subscription restored successfully." else "Could not verify active Google Play subscription."
                    } else current.statusMessage
                ) }
            }
        }
    }

    override fun onPurchasesUpdated(billingResult: BillingResult, purchases: MutableList<Purchase>?) {
        when (billingResult.responseCode) {
            BillingClient.BillingResponseCode.OK -> {
                val list = purchases.orEmpty()
                if (list.isEmpty()) return
                _state.update { it.copy(isLoading = true, statusMessage = null) }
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
                            _state.update { current -> current.copy(
                                isLoading = false,
                                statusMessage = "Payment pending in Google Play. Access unlocks automatically once confirmed."
                            ) }
                        }
                    }
                    val successLabel = when {
                        !anySuccess -> _state.value.statusMessage
                        lastProductId == PRODUCT_ULTRA_MONTHLY -> "TuneMind Ultra is active."
                        else -> "Google Play confirmed the purchase. Check your current plan below."
                    }
                    _state.update { current -> current.copy(
                        isLoading = false,
                        statusMessage = successLabel
                    ) }
                }
            }
            BillingClient.BillingResponseCode.USER_CANCELED -> {
                _state.update { current -> current.copy(
                    isLoading = false,
                    statusMessage = "Purchase cancelled."
                ) }
            }
            else -> {
                _state.update { current -> current.copy(
                    isLoading = false,
                    statusMessage = "Purchase could not be completed (Google Play code ${billingResult.responseCode})."
                ) }
            }
        }
    }

    private suspend fun verifyAndHandlePurchase(purchase: Purchase): Boolean {
        val productId = purchase.products.firstOrNull() ?: return false
        if (productId == PRODUCT_BOOST_VOICE || productId == PRODUCT_BOOST_CHAT || productId == PRODUCT_BOOST_AI) {
            val verified = verifyBoostWithBackend(productId, purchase.purchaseToken)
            if (verified) {
                val consumeParams = ConsumeParams.newBuilder()
                    .setPurchaseToken(purchase.purchaseToken)
                    .build()
                billingClient.consumeAsync(consumeParams) { _, _ -> }
            }
            return verified
        }
        val verifiedOnBackend = verifyPurchaseWithBackend(
            productId = productId,
            purchaseToken = purchase.purchaseToken,
            orderId = purchase.orderId
        )

        if (!verifiedOnBackend) return false

        return true
    }

    private suspend fun verifyBoostWithBackend(
        productId: String,
        purchaseToken: String
    ): Boolean = withContext(Dispatchers.IO) {
        try {
            val baseUrl = BackendEndpointManager.getActiveHttpBaseUrl(appContext).trimEnd('/')
            val authManager = TuneMindAuthSessionManager.getInstance(appContext)
            val authSession = authManager.sessionFlow.value
            val accessToken = authManager.ensureFreshAccessToken()
            if (accessToken.isBlank() || authManager.sessionFlow.value.userId != authSession.userId) return@withContext false
            val bodyJson = JSONObject().apply {
                put("productId", productId)
                put("purchaseToken", purchaseToken)
            }
            val req = Request.Builder()
                .url("$baseUrl/api/v1/billing/google-play/verify-boost")
                .header("Authorization", "Bearer $accessToken")
                .post(bodyJson.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()
            httpClient.newCall(req).execute().use { resp ->
                val text = resp.body?.string().orEmpty()
                if (!resp.isSuccessful || text.isBlank()) return@withContext false
                val root = JSONObject(text)
                if (root.optBoolean("verified")) root.optJSONObject("entitlement")?.let { applyPurchase(it) }
                root.optBoolean("verified", false)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Backend Play boost verification error: ${e.message}")
            false
        }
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

            val authManager = TuneMindAuthSessionManager.getInstance(appContext)
            val accessToken = authManager.ensureFreshAccessToken()
            if (authManager.sessionFlow.value.userId != authSession.userId) return@withContext false
            if (accessToken.isNotBlank()) {
                reqBuilder.header("Authorization", "Bearer $accessToken")
            }

            httpClient.newCall(reqBuilder.build()).execute().use { resp ->
                val text = resp.body?.string().orEmpty()
                if (!resp.isSuccessful || text.isBlank() || authManager.sessionFlow.value.userId != authSession.userId) {
                    if (authManager.sessionFlow.value.userId == authSession.userId) {
                        _state.update { it.copy(statusMessage = "Purchase verification is pending. Tap Restore purchases to retry.") }
                    }
                    return@withContext false
                }
                val root = JSONObject(text)
                val entJson = root.optJSONObject("entitlement")
                if (entJson != null && root.optBoolean("verified")) {
                    applyPurchase(entJson)
                }
                root.optBoolean("verified", false)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Backend Play verification error: ${e.message}")
            false
        }
    }

    private val refreshSequence = java.util.concurrent.atomic.AtomicLong()
    private var refreshOwner = ""
    private var inFlight: Deferred<BillingUiState>? = null

    // Play restore, foreground and the first tap can all ask at startup. Share only
    // concurrent requests for the same account. A newer purchase supersedes a GET.
    @Synchronized private fun refreshFor(account: String): Deferred<BillingUiState> {
        inFlight?.takeIf { it.isActive && refreshOwner == account }?.let { return it }
        refreshOwner = account
        val generation = refreshSequence.incrementAndGet()
        return scope.async { fetchEntitlement(account, generation) }.also { inFlight = it }
    }

    @Synchronized private fun applyPurchase(snapshot: JSONObject) {
        val account = TuneMindAuthSessionManager.getInstance(appContext).sessionFlow.value.userId
        if (!snapshot.isBillingSnapshotFor(account)) return
        refreshSequence.incrementAndGet()
        inFlight = null
        applyServerSnapshot(snapshot, fromBilling = false)
    }

    private fun computeHashedDeviceId(): String? {
        return runCatching {
            val raw = android.provider.Settings.Secure.getString(
                appContext.contentResolver,
                android.provider.Settings.Secure.ANDROID_ID
            )?.trim().orEmpty()
            if (raw.length < 4) return null
            val digest = java.security.MessageDigest.getInstance("SHA-256")
                .digest("tunemind:android:$raw".toByteArray(Charsets.UTF_8))
            digest.joinToString("") { "%02x".format(it) }
        }.getOrNull()
    }

    suspend fun refreshEntitlementFromBackend(): BillingUiState {
        val session = TuneMindAuthSessionManager.getInstance(appContext).sessionFlow.value
        if (!session.isSupabaseAuthenticated || session.userId.isBlank()) return BillingUiState()
        val current = refreshFor(session.userId).await()
        return if (current.entitlementOwner == session.userId) current else BillingUiState()
    }

    private suspend fun fetchEntitlement(account: String, generation: Long): BillingUiState = withContext(Dispatchers.IO) {
        var accepted = false
        try {
            val baseUrl = BackendEndpointManager.getActiveHttpBaseUrl(appContext).trimEnd('/')
            val authMgr = TuneMindAuthSessionManager.getInstance(appContext)
            val authSession = authMgr.sessionFlow.value
            if (authSession.userId != account || !authSession.isSupabaseAuthenticated) return@withContext BillingUiState()
            val reqBuilder = Request.Builder()
                .url("$baseUrl/api/v1/billing/entitlement?userId=${Uri.encode(authSession.userId)}")
                .get()

            val accessToken = authMgr.ensureFreshAccessToken()
            if (accessToken.isBlank() || authMgr.sessionFlow.value.userId != authSession.userId) return@withContext _state.value
            reqBuilder.header("Authorization", "Bearer $accessToken")
            computeHashedDeviceId()?.let { devHash ->
                reqBuilder.header("X-TuneMind-Device-Id", devHash)
            }

            httpClient.newCall(reqBuilder.build()).execute().use { resp ->
                Log.d(TAG, "Entitlement request returned HTTP ${resp.code}")
                val text = resp.body?.string().orEmpty()
                if (resp.isSuccessful && text.isNotBlank() && authMgr.sessionFlow.value.userId == authSession.userId) {
                    val root = JSONObject(text)
                    val entJson = root.optJSONObject("entitlement")
                    if (entJson != null && entJson.isBillingSnapshotFor(account)) {
                        synchronized(this@TuneMindBillingManager) {
                            if (generation == refreshSequence.get() && authMgr.sessionFlow.value.userId == account) {
                                applyServerSnapshot(entJson, fromBilling = true)
                                accepted = true
                            }
                        }
                    }
                }
            }
        } catch (e: Exception) {
            Log.d(TAG, "Billing entitlement refresh unavailable")
        } finally {
            if (!accepted && generation == refreshSequence.get()) {
                val state = _state.value
                if (state.entitlementOwner == account && state.reviewer != null && !state.hasReviewerAccess)
                    _state.compareAndSet(state, state.copy(reviewer = null))
            }
        }
        _state.value
    }

    fun showPurchasesUnavailable() {
        _state.update { it.copy(statusMessage = "Subscriptions are not yet available.") }
    }

    fun applyEntitlementJson(entJson: JSONObject) {
        val session = TuneMindAuthSessionManager.getInstance(appContext).sessionFlow.value
        if (!session.isSupabaseAuthenticated) return
        _state.update { it.withUsageFrom(entJson, session.userId) }
    }

    @Synchronized
    private fun applyServerSnapshot(entJson: JSONObject, fromBilling: Boolean) {
        val session = TuneMindAuthSessionManager.getInstance(appContext).sessionFlow.value
        if (!session.isSupabaseAuthenticated) return
        val owner = session.userId
        if (owner.isBlank() || entJson.optString("userId") != owner) return
        val review = ReviewerAccess.verified(entJson, owner)
        val verifiedPlay = entJson.optString("billingSource") == "google_play" &&
            entJson.optString("verificationMode") == "google_play_v2_verified" &&
            entJson.optLong("currentPeriodEndMs") > System.currentTimeMillis()
        val trialEnds = entJson.optLong("trialEndsAtMs", 0L)
        val verifiedTrial = !verifiedPlay &&
            entJson.optBoolean("isTrial", false) &&
            entJson.optString("billingSource") == "discovery_trial" &&
            entJson.optString("verificationMode") == "discovery_trial_verified" &&
            trialEnds > System.currentTimeMillis()
        val tierStr = entJson.optString("tier", "FREE").uppercase(Locale.US)
        val tier = if (!verifiedPlay) TuneMindTier.FREE else when (tierStr) {
            "ULTRA" -> TuneMindTier.ULTRA
            "PRO" -> TuneMindTier.PRO
            else -> TuneMindTier.FREE
        }
        val boostJson = entJson.optJSONObject("boostWallet")
        val next = _state.updateAndGet { current ->
            current.copy(
                entitlementOwner = owner,
                reviewer = if (fromBilling) review else current.reviewer?.takeIf {
                    it.activeFor(owner) && it.id == review?.id
                },
                tier = tier,
                playPurchasesEnabled = entJson.optBoolean("playPurchasesEnabled", false),
                billingSource = when {
                    verifiedPlay -> "google_play"
                    verifiedTrial -> "discovery_trial"
                    else -> "none"
                },
                premiumAiEnabled = entJson.optBoolean("premiumAiEnabled", false),
                aiOpenAccess = entJson.optBoolean("aiOpenAccess",
                    com.tunemind.app.BuildConfig.DEBUG && com.tunemind.app.BuildConfig.TUNEMIND_USB_BACKEND),
                paywallEnforced = entJson.optBoolean("paywallEnforced", true),
                entitlementConfirmed = true,
                hasProAccess = tier != TuneMindTier.FREE || verifiedTrial,
                hasUltraAccess = tier == TuneMindTier.ULTRA,
                isTrial = verifiedTrial,
                activePlanId = entJson.optString("planId", "").takeIf { it.isNotBlank() && it != "null" },
                trialEndsAtMs = if (verifiedTrial) trialEnds else 0L,
                trialDaysRemaining = if (verifiedTrial) entJson.optInt("trialDaysRemaining", 0).coerceAtLeast(1) else 0,
                dailyAgentLimit = entJson.optInt("dailyAgentLimit", 0),
                dailyAgentUsed = entJson.optInt("dailyAgentUsed", 0),
                dailyAgentRemaining = entJson.optInt("dailyAgentRemaining", 0),
                weeklyAgentLimit = entJson.optInt("weeklyAgentLimit", 0),
                weeklyAgentUsed = entJson.optInt("weeklyAgentUsed", 0),
                monthlyAgentLimit = entJson.optInt("monthlyAgentLimit", 0),
                monthlyAgentUsed = entJson.optInt("monthlyAgentUsed", 0),
                dailyVoiceMinutesLimit = entJson.optInt("dailyVoiceMinutesLimit", 0),
                dailyVoiceMinutesUsed = entJson.optInt("dailyVoiceMinutesUsed", 0),
                dailyVoiceSecondsUsed = entJson.optInt("dailyVoiceSecondsUsed", entJson.optInt("dailyVoiceMinutesUsed", 0) * 60),
                weeklyVoiceMinutesLimit = entJson.optInt("weeklyVoiceMinutesLimit", 0),
                weeklyVoiceMinutesUsed = entJson.optInt("weeklyVoiceMinutesUsed", 0),
                weeklyVoiceSecondsUsed = entJson.optInt("weeklyVoiceSecondsUsed", entJson.optInt("weeklyVoiceMinutesUsed", 0) * 60),
                monthlyVoiceMinutesLimit = entJson.optInt("monthlyVoiceMinutesLimit", 0),
                monthlyVoiceMinutesUsed = entJson.optInt("monthlyVoiceMinutesUsed", 0),
                monthlyVoiceSecondsUsed = entJson.optInt("monthlyVoiceSecondsUsed", entJson.optInt("monthlyVoiceMinutesUsed", 0) * 60),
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
                freeForYouDailyPicks = if (verifiedTrial) entJson.optInt("freeForYouDailyPicks", 17) else 0,
                usdToKesRate = entJson.optDouble("usdToKesRate", 130.15),
                premiumAccessUntilMs = when {
                    verifiedPlay -> entJson.optLong("currentPeriodEndMs")
                    verifiedTrial -> trialEnds
                    else -> 0L
                },
                autoRenewing = entJson.optBoolean("autoRenewing", false)
            )
        }
        // Do not persist complimentary access or its higher allowances.
        if (next.reviewer == null) saveCachedState(next)
        else userPrefs().edit().remove(KEY_CACHED_ENTITLEMENT).apply()
    }

    fun openManageSubscriptionsInPlayStore(activityContext: Context) {
        val sku = _state.value.activePlanId ?: PRODUCT_PRO_MONTHLY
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
                put("billingSource", s.billingSource)
                put("paywallEnforced", s.paywallEnforced)
                put("hasProAccess", s.hasProAccess)
                put("hasUltraAccess", s.hasUltraAccess)
                put("isTrial", s.isTrial)
                put("trialEndsAtMs", s.trialEndsAtMs)
                put("trialDaysRemaining", s.trialDaysRemaining)
                put("freeForYouDailyPicks", s.freeForYouDailyPicks)
                put("planId", s.activePlanId ?: "")
                put("dailyAgentLimit", s.dailyAgentLimit)
                put("dailyAgentUsed", s.dailyAgentUsed)
                put("dailyAgentRemaining", s.dailyAgentRemaining)
                put("weeklyAgentLimit", s.weeklyAgentLimit)
                put("weeklyAgentUsed", s.weeklyAgentUsed)
                put("monthlyAgentLimit", s.monthlyAgentLimit)
                put("monthlyAgentUsed", s.monthlyAgentUsed)
                put("dailyVoiceMinutesLimit", s.dailyVoiceMinutesLimit)
                put("dailyVoiceMinutesUsed", s.dailyVoiceMinutesUsed)
                put("dailyVoiceSecondsUsed", s.dailyVoiceSecondsUsed)
                put("weeklyVoiceMinutesLimit", s.weeklyVoiceMinutesLimit)
                put("weeklyVoiceMinutesUsed", s.weeklyVoiceMinutesUsed)
                put("weeklyVoiceSecondsUsed", s.weeklyVoiceSecondsUsed)
                put("monthlyVoiceMinutesLimit", s.monthlyVoiceMinutesLimit)
                put("monthlyVoiceMinutesUsed", s.monthlyVoiceMinutesUsed)
                put("monthlyVoiceSecondsUsed", s.monthlyVoiceSecondsUsed)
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
            val cachedSource = obj.optString("billingSource", "none")
            val cachedTrialEnds = obj.optLong("trialEndsAtMs", 0L)
            val cachedTrialActive = obj.optBoolean("isTrial", false) &&
                cachedSource == "discovery_trial" &&
                cachedTrialEnds > System.currentTimeMillis()
            if (tier != TuneMindTier.FREE && (cachedSource != "google_play" ||
                    obj.optLong("premiumAccessUntilMs") <= System.currentTimeMillis())) return BillingUiState()
            BillingUiState(
                billingSource = when {
                    tier != TuneMindTier.FREE -> "google_play"
                    cachedTrialActive -> "discovery_trial"
                    else -> "none"
                },
                tier = tier,
                paywallEnforced = obj.optBoolean("paywallEnforced", true),
                hasProAccess = tier != TuneMindTier.FREE || cachedTrialActive,
                hasUltraAccess = tier == TuneMindTier.ULTRA,
                isTrial = cachedTrialActive,
                trialEndsAtMs = if (cachedTrialActive) cachedTrialEnds else 0L,
                trialDaysRemaining = if (cachedTrialActive) obj.optInt("trialDaysRemaining", 1).coerceAtLeast(1) else 0,
                freeForYouDailyPicks = if (cachedTrialActive) obj.optInt("freeForYouDailyPicks", 17) else 0,
                activePlanId = obj.optString("planId", "").takeIf { it.isNotBlank() },
                dailyAgentLimit = obj.optInt("dailyAgentLimit", 0),
                dailyAgentUsed = obj.optInt("dailyAgentUsed", 0),
                dailyAgentRemaining = obj.optInt("dailyAgentRemaining", 0),
                weeklyAgentLimit = obj.optInt("weeklyAgentLimit", 0),
                weeklyAgentUsed = obj.optInt("weeklyAgentUsed", 0),
                monthlyAgentLimit = obj.optInt("monthlyAgentLimit", 0),
                monthlyAgentUsed = obj.optInt("monthlyAgentUsed", 0),
                dailyVoiceMinutesLimit = obj.optInt("dailyVoiceMinutesLimit", 0),
                dailyVoiceMinutesUsed = obj.optInt("dailyVoiceMinutesUsed", 0),
                dailyVoiceSecondsUsed = obj.optInt("dailyVoiceSecondsUsed", obj.optInt("dailyVoiceMinutesUsed", 0) * 60),
                weeklyVoiceMinutesLimit = obj.optInt("weeklyVoiceMinutesLimit", 0),
                weeklyVoiceMinutesUsed = obj.optInt("weeklyVoiceMinutesUsed", 0),
                weeklyVoiceSecondsUsed = obj.optInt("weeklyVoiceSecondsUsed", obj.optInt("weeklyVoiceMinutesUsed", 0) * 60),
                monthlyVoiceMinutesLimit = obj.optInt("monthlyVoiceMinutesLimit", 0),
                monthlyVoiceMinutesUsed = obj.optInt("monthlyVoiceMinutesUsed", 0),
                monthlyVoiceSecondsUsed = obj.optInt("monthlyVoiceSecondsUsed", obj.optInt("monthlyVoiceMinutesUsed", 0) * 60),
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

        const val PRODUCT_PRO_MONTHLY = "tunemind_pro"
        const val PRODUCT_ULTRA_MONTHLY = "tunemind_ultra"
        const val PRODUCT_BOOST_VOICE = "tunemind_boost_voice"
        const val PRODUCT_BOOST_CHAT = "tunemind_boost_chat"
        const val PRODUCT_BOOST_AI = "tunemind_boost_ai"

        @Volatile
        private var INSTANCE: TuneMindBillingManager? = null

        fun getInstance(context: Context): TuneMindBillingManager {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: TuneMindBillingManager(context.applicationContext).also { INSTANCE = it }
            }
        }
    }
}
