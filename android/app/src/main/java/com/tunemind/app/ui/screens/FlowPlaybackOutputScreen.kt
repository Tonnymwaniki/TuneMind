package com.tunemind.app.ui.screens

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.tunemind.app.domain.audio.AudioDeviceObserver
import com.tunemind.app.provider.MusicProviderRegistry
import com.tunemind.app.ui.HearingInsightsState
import com.tunemind.app.ui.components.CompactMusicPlayerGrid
import com.tunemind.app.ui.components.MusicPlayerUiHelper
import com.tunemind.app.ui.components.StudioDestinationRow
import com.tunemind.app.ui.components.StudioHairlineDivider
import com.tunemind.app.ui.components.StudioScreenPage
import com.tunemind.app.ui.components.StudioSectionHeader
import com.tunemind.app.ui.theme.LocalAdaptiveTheme

enum class FlowOverviewDestination {
    TIME_MACHINE, PLAYBACK_OUTPUT
}

@Composable
fun FlowPlaybackOutputScreen(
    hearingInsights: HearingInsightsState,
    selectedTargetPlayer: String,
    onSelectTargetPlayer: (String) -> Unit,
    onOpenHearingHealth: () -> Unit,
    onOpenRoadmap: () -> Unit = {},
    onBack: () -> Unit
) {
    val theme = LocalAdaptiveTheme.current
    val context = LocalContext.current
    val registry = remember(context) { MusicProviderRegistry.getInstance(context) }
    val providers = remember(registry) {
        MusicPlayerUiHelper.filterMusicPlayers(context, registry.getInstalledProviders())
    }
    var preferredProviderId by remember(registry) { mutableStateOf(registry.getPreferredProviderId()) }
    val deviceName = AudioDeviceObserver.sanitizeOutputDeviceLabel(
        raw = hearingInsights.activeSnapshot?.productName ?: hearingInsights.activeAudioDevice?.deviceName,
        transducerCategory = hearingInsights.activeSnapshot?.transducerCategory
    )
    val estimate = hearingInsights.estimatedAverageDb.toInt().coerceIn(40, 108)
        .takeIf { hearingInsights.recentVolumeObs.isNotEmpty() }

    StudioScreenPage("Playback Output", onBack) {
        StudioSectionHeader("Current audio output")
        Text(deviceName, style = MaterialTheme.typography.headlineSmall, color = theme.primaryText)
        StudioDestinationRow(
            title = "Hearing health", subtitle = estimate?.let { "Estimated average · $it dB" },
            icon = Icons.Rounded.Headphones, onClick = onOpenHearingHealth
        )
        StudioSectionHeader("Preferred music player")
        Text("Choose the app TuneMind uses when you play a track.", color = theme.secondaryText)
        CompactMusicPlayerGrid(
            providers = providers,
            isProviderSelected = { provider ->
                preferredProviderId == provider.providerId ||
                    (provider.packageName != "*" && selectedTargetPlayer == provider.packageName)
            },
            onSelectProvider = { provider ->
                preferredProviderId = provider.providerId
                registry.setPreferredProviderId(provider.providerId)
                onSelectTargetPlayer(provider.packageName.takeIf { it != "*" } ?: provider.providerId)
            },
            context = context,
            modifier = Modifier.fillMaxWidth()
        )
        StudioHairlineDivider()
        StudioDestinationRow(
            title = "Deep Spotify integration · In review",
            subtitle = "Extended API access for direct hands-free playback & playlist export",
            onClick = onOpenRoadmap
        )
    }
}
