package com.tunemind.app.ui.components

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class NetworkQualityTier {
    OFFLINE,
    CONSTRAINED, // 2G/3G, < 1.5 Mbps, or Android Data Saver enabled
    MODERATE,    // Metered 4G / LTE
    FAST         // Unmetered Wi-Fi / 5G / high-bandwidth
}

/**
 * Process-wide reactive network state & quality classifier so HTTP clients, image loaders,
 * background syncs, and inline screen states adapt smoothly from 2G/3G to 5G/Wi-Fi.
 */
object TuneMindNetworkState {
    private val _isOnline = MutableStateFlow(true)
    val isOnline: StateFlow<Boolean> = _isOnline.asStateFlow()

    private val _qualityTier = MutableStateFlow(NetworkQualityTier.FAST)
    val qualityTier: StateFlow<NetworkQualityTier> = _qualityTier.asStateFlow()

    fun update(online: Boolean, tier: NetworkQualityTier? = null) {
        if (_isOnline.value != online) {
            _isOnline.value = online
        }
        val resolvedTier = tier ?: if (!online) NetworkQualityTier.OFFLINE else _qualityTier.value.takeIf { it != NetworkQualityTier.OFFLINE } ?: NetworkQualityTier.MODERATE
        if (_qualityTier.value != resolvedTier) {
            _qualityTier.value = resolvedTier
        }
    }

    fun classifyCapabilities(
        context: Context,
        caps: NetworkCapabilities?
    ): NetworkQualityTier {
        if (caps == null) return NetworkQualityTier.OFFLINE
        val hasInternet = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        val isValidated = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        if (!hasInternet || !isValidated) return NetworkQualityTier.OFFLINE

        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val isDataSaver = runCatching {
            cm?.restrictBackgroundStatus == ConnectivityManager.RESTRICT_BACKGROUND_STATUS_ENABLED
        }.getOrDefault(false)
        if (isDataSaver) return NetworkQualityTier.CONSTRAINED

        val downKbps = caps.linkDownstreamBandwidthKbps
        val isUnmetered = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
        val isWifiOrEthernet = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)

        return when {
            downKbps in 1..1_500 -> NetworkQualityTier.CONSTRAINED
            isUnmetered && (isWifiOrEthernet || downKbps >= 10_000) -> NetworkQualityTier.FAST
            downKbps >= 15_000 -> NetworkQualityTier.FAST
            else -> NetworkQualityTier.MODERATE
        }
    }

    fun checkNow(context: Context): Boolean {
        val tier = runCatching {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return@runCatching NetworkQualityTier.MODERATE
            val network = cm.activeNetwork ?: return@runCatching NetworkQualityTier.OFFLINE
            val caps = cm.getNetworkCapabilities(network)
            classifyCapabilities(context, caps)
        }.getOrDefault(NetworkQualityTier.MODERATE)
        val online = tier != NetworkQualityTier.OFFLINE
        update(online, tier)
        return online
    }

    fun recommendedConnectTimeoutMs(): Int = when (_qualityTier.value) {
        NetworkQualityTier.OFFLINE -> 3_000
        NetworkQualityTier.CONSTRAINED -> 22_000
        NetworkQualityTier.MODERATE -> 15_000
        NetworkQualityTier.FAST -> 10_000
    }

    fun recommendedReadTimeoutMs(): Int = when (_qualityTier.value) {
        NetworkQualityTier.OFFLINE -> 4_000
        NetworkQualityTier.CONSTRAINED -> 45_000
        NetworkQualityTier.MODERATE -> 32_000
        NetworkQualityTier.FAST -> 24_000
    }

    fun shouldDeferHeavyBackgroundWork(): Boolean {
        return _qualityTier.value == NetworkQualityTier.OFFLINE ||
            _qualityTier.value == NetworkQualityTier.CONSTRAINED
    }
}

@Composable
fun rememberIsNetworkOnline(): Pair<Boolean, () -> Unit> {
    val context = LocalContext.current
    var isOnline by remember { mutableStateOf(TuneMindNetworkState.checkNow(context)) }
    val scope = rememberCoroutineScope()

    DisposableEffect(context) {
        val cm = runCatching {
            context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        }.getOrNull()

        if (cm == null) {
            onDispose { }
        } else {
            // A Wi-Fi/cellular handover can briefly have no validated route. Coalesce callbacks
            // and re-read the default network instead of trusting the previous network's state.
            val changes = kotlinx.coroutines.channels.Channel<Unit>(kotlinx.coroutines.channels.Channel.CONFLATED)
            val observer = scope.launch {
                changes.receiveAsFlow().collectLatest {
                    delay(650L)
                    isOnline = TuneMindNetworkState.checkNow(context)
                }
            }
            val callback = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) { changes.trySend(Unit) }
                override fun onLost(network: Network) { changes.trySend(Unit) }

                override fun onCapabilitiesChanged(
                    network: Network,
                    networkCapabilities: NetworkCapabilities
                ) {
                    changes.trySend(Unit)
                }
            }

            runCatching {
                cm.registerDefaultNetworkCallback(callback)
            }

            onDispose {
                runCatching { cm.unregisterNetworkCallback(callback) }
                changes.close()
                observer.cancel()
            }
        }
    }

    return Pair(isOnline) {
        isOnline = TuneMindNetworkState.checkNow(context)
    }
}

/**
 * Compact, non-blocking bottom status pill (Spotify / YouTube Music style).
 * - Offline: subtle dark-glass capsule stating local music & stats remain active, with a quick Retry tap.
 * - Reconnected: briefly flashes "Back online" in emerald for 2.2s, auto-syncs, then hides.
 */
@Composable
fun NetworkConnectivityBanner(
    modifier: Modifier = Modifier,
    onRetrySync: (() -> Unit)? = null
) {
    val (isOnline, refreshConnectivity) = rememberIsNetworkOnline()
    var wasOffline by remember { mutableStateOf(!isOnline) }
    var showBackOnlineToast by remember { mutableStateOf(false) }

    LaunchedEffect(isOnline) {
        if (!isOnline) {
            wasOffline = true
            showBackOnlineToast = false
        } else if (wasOffline) {
            wasOffline = false
            showBackOnlineToast = true
            onRetrySync?.invoke()
            delay(2200L)
            showBackOnlineToast = false
        }
    }

    val visible = !isOnline || showBackOnlineToast
    val accent by animateColorAsState(
        targetValue = if (isOnline) Color(0xFF10B981) else Color(0xFFF59E0B),
        animationSpec = tween(250),
        label = "net_pill_accent"
    )
    val surfaceBg by animateColorAsState(
        targetValue = if (isOnline) Color(0xFF0E211A) else Color(0xFF1A1511),
        animationSpec = tween(250),
        label = "net_pill_bg"
    )

    AnimatedVisibility(
        visible = visible,
        enter = slideInVertically(initialOffsetY = { it / 2 }) + fadeIn(tween(200)),
        exit = slideOutVertically(targetOffsetY = { it / 2 }) + fadeOut(tween(200)),
        modifier = modifier
    ) {
        Surface(
            shape = RoundedCornerShape(999.dp),
            color = surfaceBg.copy(alpha = 0.96f),
            border = BorderStroke(1.dp, accent.copy(alpha = 0.36f)),
            shadowElevation = 8.dp
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(accent.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (isOnline) Icons.Rounded.CloudDone else Icons.Rounded.WifiOff,
                        contentDescription = if (isOnline) "Back online" else "Offline",
                        tint = accent,
                        modifier = Modifier.size(13.dp)
                    )
                }

                Text(
                    text = if (isOnline) {
                        "Back online · Syncing"
                    } else {
                        "No connection · Offline mode"
                    },
                    color = Color(0xFFF8FAFC),
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                if (!isOnline) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(accent.copy(alpha = 0.16f))
                            .clickable {
                                refreshConnectivity()
                                onRetrySync?.invoke()
                            }
                            .padding(horizontal = 9.dp, vertical = 4.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = "Retry connection",
                                tint = accent,
                                modifier = Modifier.size(12.dp)
                            )
                            Text(
                                text = "Retry",
                                color = accent,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }
    }
}
