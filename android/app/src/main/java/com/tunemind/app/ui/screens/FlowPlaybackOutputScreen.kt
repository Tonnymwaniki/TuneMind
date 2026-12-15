package com.tunemind.app.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tunemind.app.domain.audio.AudioDeviceObserver
import com.tunemind.app.provider.MusicProviderRegistry
import com.tunemind.app.ui.HearingInsightsState
import com.tunemind.app.ui.components.CompactMusicPlayerGrid
import com.tunemind.app.ui.components.MusicPlayerUiHelper
import com.tunemind.app.ui.components.SoftGlassCard
import com.tunemind.app.ui.components.StudioDestinationRow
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
        SoftGlassCard(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onOpenRoadmap),
            contentPadding = PaddingValues(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        text = "Deep Spotify integration · In review",
                        color = theme.primaryAccent,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "We're applying for Spotify extended & business-tier API access for direct hands-free playback and one-tap playlist export. See what's coming next.",
                        color = theme.secondaryText,
                        fontSize = 12.sp,
                        lineHeight = 17.sp
                    )
                }
                Icon(
                    imageVector = Icons.Rounded.ChevronRight,
                    contentDescription = null,
                    tint = theme.textMuted,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}
