package com.tunemind.app.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tunemind.app.data.auth.TuneMindAuthSessionManager
import com.tunemind.app.domain.ai.ForYouWildcard
import com.tunemind.app.domain.ai.ForYouWildcardClient
import com.tunemind.app.domain.ai.WildcardRegion
import com.tunemind.app.domain.recommendation.AiRecommendationEntity
import com.tunemind.app.domain.retention.DiscoveryMode
import com.tunemind.app.domain.retention.DiscoveryPreferenceStore
import com.tunemind.app.ui.components.AnimatedEqualizerBars
import com.tunemind.app.ui.components.SoftGlassCard
import com.tunemind.app.ui.theme.LocalAdaptiveTheme
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

fun LazyListScope.forYouDiscoveryItems(
    recommendations: List<AiRecommendationEntity>,
    mode: DiscoveryMode,
    hasPremium: Boolean,
    accessPending: Boolean = false,
    premiumAiEnabled: Boolean,
    aiOpenAccess: Boolean = true,
    enabled: Boolean,
    loading: Boolean,
    syncError: String? = null,
    onEnable: (Boolean) -> Unit,
    onSync: () -> Unit,
    onUpgrade: () -> Unit,
    isPlaying: (AiRecommendationEntity) -> Boolean,
    onPlay: (AiRecommendationEntity) -> Unit,
    onSave: (AiRecommendationEntity, Boolean) -> Unit,
    onInspect: (AiRecommendationEntity) -> Unit,
    onExport: (List<AiRecommendationEntity>) -> Unit,
    onPlayWildcard: (String, String) -> Unit,
    isWildcardSaved: (String, String) -> Boolean = { _, _ -> false },
    onSaveWildcard: (title: String, artist: String, chart: String?, year: Int?, save: Boolean) -> Unit = { _, _, _, _, _ -> }
) {
    if (accessPending) {
        item("for_you_verifying") {
            val theme = LocalAdaptiveTheme.current
            Column(Modifier.fillMaxWidth().padding(vertical = 20.dp)) {
                Text("Checking For You access", color = theme.primaryText)
                Text("An internet connection is needed to verify your plan.", color = theme.secondaryText)
                TextButton(onClick = onUpgrade) { Text("Check again", color = theme.primaryAccent) }
            }
        }
        return
    }
    if (!hasPremium) {
        item("for_you_pro") {
            val theme = LocalAdaptiveTheme.current
            SoftGlassCard(
                modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                contentPadding = PaddingValues(18.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        if (aiOpenAccess) "Sign in to unlock For You"
                        else if (premiumAiEnabled) "Unlock For You & World Chart Wildcards"
                        else "For You is coming soon",
                        color = theme.primaryText,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        if (aiOpenAccess) "Sign in to get daily personalized song picks and regional World Chart Wildcards."
                        else "Get daily picks calibrated to Familiar, Balanced or Explore, plus 48-hour World Chart Wildcards across Global, Kenya, Nigeria, South Africa, UK & US — alongside Autonomous Voice AI and Music Research Chat.",
                        color = theme.secondaryText,
                        style = MaterialTheme.typography.bodyMedium,
                        lineHeight = 20.sp
                    )
                    Text(
                        "Included with TuneMind Pro and Ultra. See your local price in Google Play.",
                        color = theme.primaryAccent,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    TextButton(onClick = onUpgrade) {
                        Text(
                            if (aiOpenAccess) "Sign in"
                            else if (premiumAiEnabled) "See Pro & Ultra benefits"
                            else "Check premium access",
                            color = theme.primaryAccent,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
        return
    }
    if (!enabled) {
        item("for_you_enable") {
            val theme = LocalAdaptiveTheme.current
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Enable daily picks", Modifier.weight(1f), color = theme.primaryText)
                Switch(checked = false, onCheckedChange = onEnable)
            }
        }
    } else {
        item("for_you_modes") { DiscoveryModes(mode) }
        val picks = recommendations.filter { it.subTier == mode.name }.take(5)
        if (picks.isEmpty()) {
            item("for_you_empty") {
                val isOnline by com.tunemind.app.ui.components.TuneMindNetworkState.isOnline.collectAsState()
                if (loading) {
                    com.tunemind.app.ui.components.TuneMindShimmerTrackSkeletonList(
                        count = 5,
                        modifier = Modifier.padding(vertical = 6.dp).semantics {
                            contentDescription = "Loading today's picks"
                            liveRegion = LiveRegionMode.Polite
                        }
                    )
                } else if (!isOnline) {
                    com.tunemind.app.ui.components.TuneMindInlineStateCard(
                        title = "You're offline",
                        message = "Connect to the internet to sync your daily picks.",
                        isOffline = true,
                        actionLabel = "Try again",
                        onAction = onSync,
                        modifier = Modifier.padding(vertical = 8.dp)
                    )
                } else if (syncError != null) {
                    val friendlyMsg = remember(syncError, mode) {
                        val trimmed = syncError.trim()
                        val lower = trimmed.lowercase()
                        when {
                            trimmed.isBlank() || lower.contains("exception") || lower.contains("timeout") ||
                                lower.contains("failed to connect") || lower.contains("http 5") ||
                                lower.contains("unable to resolve") || lower.contains("json") ->
                                "TuneMind AI couldn't reach your ${mode.name.lowercase()} drop right now. Try again in a moment."
                            lower.contains("limit") || lower.contains("quota") || lower.contains("allowance") ->
                                trimmed
                            lower.contains("sign in") || lower.contains("unauthorized") || lower.contains("401") ->
                                "Sign in to your TuneMind account to sync your daily picks."
                            trimmed.length <= 140 -> trimmed
                            else -> "Couldn't refresh the ${mode.name.lowercase()} drop right now. Tap retry to try again."
                        }
                    }
                    com.tunemind.app.ui.components.TuneMindInlineStateCard(
                        title = "Couldn't load today's picks",
                        message = friendlyMsg,
                        isOffline = false,
                        actionLabel = "Retry",
                        onAction = onSync,
                        modifier = Modifier.padding(vertical = 8.dp)
                    )
                } else {
                    com.tunemind.app.ui.components.TuneMindInlineStateCard(
                        title = "No ${mode.name.lowercase()} picks yet",
                        message = "New picks are available to sync from midnight.",
                        isOffline = false,
                        actionLabel = "Sync picks",
                        onAction = onSync,
                        modifier = Modifier.padding(vertical = 8.dp)
                    )
                }
            }
        }
        items(picks, key = { "for_you_" + it.id }) { track ->
            ForYouTrackRow(track, isPlaying(track), { onPlay(track) }, { onSave(track, !track.isSaved) }, { onInspect(track) })
        }
        if (picks.isNotEmpty()) {
            item("for_you_drop_actions") {
                val theme = LocalAdaptiveTheme.current
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("New picks at midnight", Modifier.weight(1f), color = theme.secondaryText, fontSize = 12.sp)
                    TextButton(onClick = { onExport(picks) }) { Text("Export", color = theme.primaryAccent) }
                }
            }
        }
    }
    item("for_you_wildcard") {
        WildcardCard(
            onPlay = onPlayWildcard,
            isSaved = isWildcardSaved,
            onToggleSave = onSaveWildcard
        )
    }
}

@Composable
private fun DiscoveryModes(selected: DiscoveryMode) {
    val context = LocalContext.current
    val theme = LocalAdaptiveTheme.current
    Row(Modifier.fillMaxWidth()) {
        DiscoveryMode.entries.forEach { mode ->
            val active = mode == selected
            Column(
                modifier = Modifier.weight(1f).selectable(active, role = Role.Tab) {
                    DiscoveryPreferenceStore.setMode(context, mode)
                },
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    mode.label, Modifier.padding(vertical = 13.dp),
                    color = if (active) theme.primaryText else theme.secondaryText,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                    fontSize = 14.sp
                )
                Box(Modifier.fillMaxWidth().height(2.dp).background(if (active) theme.primaryAccent else theme.border))
            }
        }
    }
}

@Composable
private fun ForYouTrackRow(
    track: AiRecommendationEntity,
    playing: Boolean,
    onPlay: () -> Unit,
    onSave: () -> Unit,
    onInspect: () -> Unit
) {
    val theme = LocalAdaptiveTheme.current
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(
            onClick = onPlay,
            modifier = Modifier.size(44.dp).clip(CircleShape).background(theme.primaryAccent.copy(alpha = 0.12f))
        ) {
            if (playing) {
                AnimatedEqualizerBars(color = theme.primaryAccent, modifier = Modifier.size(20.dp))
            } else {
                Icon(Icons.Rounded.PlayArrow, "Play " + track.title, tint = theme.primaryAccent)
            }
        }
        Column(Modifier.weight(1f).clickable(onClick = onInspect).padding(horizontal = 12.dp, vertical = 6.dp)) {
            Text(track.title, color = theme.primaryText, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(track.artist, color = theme.secondaryText, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        IconButton(onClick = onSave) {
            Icon(
                if (track.isSaved) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                (if (track.isSaved) "Unsave " else "Save ") + track.title,
                tint = if (track.isSaved) theme.primaryAccent else theme.secondaryText
            )
        }
    }
    HorizontalDivider(color = theme.border.copy(alpha = 0.55f))
}

@Composable
private fun WildcardCard(
    onPlay: (String, String) -> Unit,
    isSaved: (String, String) -> Boolean = { _, _ -> false },
    onToggleSave: (title: String, artist: String, chart: String?, year: Int?, save: Boolean) -> Unit = { _, _, _, _, _ -> }
) {
    val context = LocalContext.current
    val theme = LocalAdaptiveTheme.current
    val uri = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    val owner by TuneMindAuthSessionManager.getInstance(context).sessionFlow.collectAsState()
    var selectedRegion by remember { mutableStateOf(ForYouWildcardClient.getSelectedRegion(context)) }
    var card by remember(owner.userId) { mutableStateOf<ForYouWildcard?>(null) }
    var busy by remember(owner.userId) { mutableStateOf(true) }
    var revealFailed by remember(owner.userId) { mutableStateOf(false) }

    suspend fun load(reveal: Boolean, region: WildcardRegion = selectedRegion) {
        busy = true
        revealFailed = false
        try {
            val result = ForYouWildcardClient.load(context, reveal, region)
            if (reveal && result?.status == "revealed" && card?.status != "revealed") com.tunemind.app.ProductAnalytics.track(context, com.tunemind.app.ProductAnalytics.Event.wildcard_revealed)
            if (result != null || !reveal) card = result else revealFailed = true
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            if (reveal) revealFailed = true else card = null
        } finally {
            busy = false
        }
    }

    LaunchedEffect(owner.userId) { load(false, selectedRegion) }
    LaunchedEffect(card?.nextReleaseAt) {
        val next = card?.nextReleaseAt ?: return@LaunchedEffect
        delay((next.toEpochMilli() - System.currentTimeMillis()).coerceAtLeast(1_000))
        load(false, selectedRegion)
    }
    SoftGlassCard(
        modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
        contentPadding = PaddingValues(16.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Rounded.AutoAwesome, null, tint = theme.secondaryAccent, modifier = Modifier.size(20.dp))
                Text("Wildcard", color = theme.primaryText, fontWeight = FontWeight.SemiBold, fontSize = 18.sp)
            }
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                WildcardRegion.entries.forEach { region ->
                    val active = region == selectedRegion
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(if (active) theme.secondaryAccent.copy(alpha = 0.22f) else theme.border.copy(alpha = 0.28f))
                            .clickable(enabled = !busy, role = Role.Tab) {
                                if (region != selectedRegion) {
                                    selectedRegion = region
                                    ForYouWildcardClient.setSelectedRegion(context, region)
                                    if (card?.status != "revealed") {
                                        scope.launch { load(false, region) }
                                    }
                                }
                            }
                            .padding(horizontal = 11.dp, vertical = 5.dp)
                    ) {
                        Text(
                            text = region.label,
                            color = if (active) theme.secondaryAccent else theme.secondaryText,
                            fontSize = 11.5.sp,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal
                        )
                    }
                }
            }
            if (card?.status == "revealed" && card?.region != selectedRegion) {
                Text(
                    "Next drop will pull from ${selectedRegion.label}",
                    color = theme.secondaryText,
                    fontSize = 11.sp
                )
            }
            AnimatedContent(
                targetState = card,
                transitionSpec = { (fadeIn() + slideInVertically { it / 6 }) togetherWith fadeOut() },
                label = "Wildcard reveal"
            ) { drop ->
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    when (drop?.status) {
                        "sealed" -> TextButton(enabled = !busy, onClick = { scope.launch { load(true) } }) {
                            val label = when {
                                busy -> "Opening…"
                                revealFailed -> "Try opening again"
                                else -> "Tap to reveal"
                            }
                            Text(label, color = theme.secondaryAccent)
                        }
                        "revealed" -> {
                            Text(drop.year.toString() + " · " + drop.chart, color = theme.secondaryText, fontSize = 13.sp)
                            drop.tracks.forEach { track ->
                                val saved = isSaved(track.title, track.artist)
                                Row(
                                    Modifier.fillMaxWidth().padding(vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    IconButton(
                                        onClick = { onPlay(track.title, track.artist) },
                                        modifier = Modifier.size(40.dp).clip(CircleShape).background(theme.secondaryAccent.copy(alpha = 0.14f))
                                    ) {
                                        Icon(Icons.Rounded.PlayArrow, "Play " + track.title, tint = theme.secondaryAccent)
                                    }
                                    Column(
                                        Modifier.weight(1f)
                                            .clickable(role = Role.Button) { onPlay(track.title, track.artist) }
                                            .padding(vertical = 4.dp)
                                    ) {
                                        Text(
                                            text = "#${track.rank} · ${track.title}",
                                            color = theme.primaryText,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = track.artist,
                                            color = theme.secondaryText,
                                            fontSize = 13.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    IconButton(onClick = { onToggleSave(track.title, track.artist, drop.chart, drop.year, !saved) }) {
                                        Icon(
                                            imageVector = if (saved) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                                            contentDescription = (if (saved) "Unsave " else "Save ") + track.title,
                                            tint = if (saved) theme.primaryAccent else theme.secondaryText
                                        )
                                    }
                                }
                            }
                            val next = DateTimeFormatter.ofPattern("EEE, MMM d")
                                .withZone(ZoneId.systemDefault()).format(drop.nextReleaseAt)
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text("Next $next at midnight", Modifier.weight(1f), color = theme.secondaryText, fontSize = 12.sp)
                                drop.sourceUrl?.let { source ->
                                    TextButton(onClick = { uri.openUri(source) }) { Text("Chart", color = theme.secondaryAccent) }
                                }
                            }
                        }
                        "unavailable" -> Text("No new pair yet", color = theme.secondaryText, fontSize = 13.sp)
                        else -> if (busy) {
                            Text("Loading…", color = theme.secondaryText, fontSize = 13.sp)
                        } else {
                            TextButton(onClick = { scope.launch { load(false) } }) {
                                Text("Try again", color = theme.secondaryAccent)
                            }
                        }
                    }
                }
            }
        }
    }
}
