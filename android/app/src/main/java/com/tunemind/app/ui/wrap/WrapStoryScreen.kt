package com.tunemind.app.ui.wrap

import android.provider.Settings
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tunemind.app.domain.wrap.LoadedWrapSnapshot
import com.tunemind.app.domain.wrap.MusicalDnaProfile
import com.tunemind.app.domain.wrap.WrapCard
import com.tunemind.app.domain.wrap.WrapPeriodType
import com.tunemind.app.domain.wrap.WrapPublicShareClient
import com.tunemind.app.domain.wrap.WrapRepository
import com.tunemind.app.domain.wrap.WrapVisualType
import com.tunemind.app.ui.components.StudioDestinationRow
import com.tunemind.app.ui.components.StudioFeatureWindow
import com.tunemind.app.ui.theme.LocalAdaptiveTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Fullscreen Interactive TuneMind Wrap Story Viewer.
 *
 * Features:
 * - Period tabs (Sunday, Monthly, Yearly, First-Day Mini) + Historical Archive selector
 * - Segmented story progress bar with tap left/right, Pause/Resume, Replay, and Regenerate
 * - Automatic resume progress persisted in Room (`wrap_snapshots`)
 * - Immediate per-card & full-Wrap sharing with privacy preview
 * - Reduced-motion friendly & 100% free-tier local-first
 */
@Composable
fun WrapStoryDialog(
    initialPeriodType: WrapPeriodType = WrapPeriodType.SUNDAY,
    initialSnapshotId: String? = null,
    onDismiss: () -> Unit,
) {
    StudioFeatureWindow(onDismiss) {
        WrapStoryScreen(
            initialPeriodType = initialPeriodType,
            initialSnapshotId = initialSnapshotId,
            onClose = onDismiss,
        )
    }
}

@Composable
fun WrapStoryScreen(
    initialPeriodType: WrapPeriodType = WrapPeriodType.SUNDAY,
    initialSnapshotId: String? = null,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val repo = remember(context) { WrapRepository(context) }

    val reducedMotion = remember(context) {
        runCatching {
            Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
        }.getOrDefault(false)
    }

    var selectedType by remember { mutableStateOf(initialPeriodType) }
    var loading by remember { mutableStateOf(true) }
    var snapshot by remember { mutableStateOf<LoadedWrapSnapshot?>(null) }
    var archiveList by remember { mutableStateOf<List<LoadedWrapSnapshot>>(emptyList()) }
    var showArchivePicker by remember { mutableStateOf(false) }
    var showShareSheet by remember { mutableStateOf(false) }

    var currentIndex by remember { mutableIntStateOf(0) }
    var isPaused by remember { mutableStateOf(reducedMotion) }
    var cardProgress by remember { mutableFloatStateOf(0f) }

    suspend fun loadWrap(type: WrapPeriodType, forceRegenerate: Boolean = false, explicitId: String? = null) {
        loading = true
        val loaded = if (explicitId != null) {
            repo.loadById(explicitId) ?: repo.getOrGenerateBestAvailableWrap(type)
        } else if (forceRegenerate && snapshot != null) {
            repo.getOrGenerateWrap(snapshot!!.payload.period, forceRegenerate = true)
        } else {
            repo.getOrGenerateBestAvailableWrap(type)
        }
        snapshot = loaded
        archiveList = repo.listArchivedWraps()
        if (loaded != null) {
            val savedIdx = loaded.entity.lastViewedCardIndex.coerceIn(0, (loaded.payload.cards.size - 1).coerceAtLeast(0))
            currentIndex = if (forceRegenerate) 0 else savedIdx
            cardProgress = 0f
            WrapPublicShareClient.trackGrowthEvent(context, "wrap_opened", loaded.payload.period.type)
        }
        loading = false
    }

    LaunchedEffect(selectedType, initialSnapshotId) {
        loadWrap(selectedType, explicitId = initialSnapshotId)
    }

    // Persist progress whenever the user advances cards
    LaunchedEffect(snapshot?.entity?.snapshotId, currentIndex) {
        val snap = snapshot ?: return@LaunchedEffect
        val isLast = currentIndex >= snap.payload.cards.lastIndex
        repo.saveViewProgress(snap.entity.snapshotId, currentIndex, completed = isLast)
        if (isLast) {
            WrapPublicShareClient.trackGrowthEvent(context, "wrap_completed", snap.payload.period.type)
        }
    }

    // Story auto-advance timer (pauses cleanly when Share Sheet or Archive is open, or user pauses)
    LaunchedEffect(snapshot?.entity?.snapshotId, currentIndex, isPaused, showShareSheet, showArchivePicker) {
        val snap = snapshot ?: return@LaunchedEffect
        if (isPaused || showShareSheet || showArchivePicker || snap.payload.cards.isEmpty()) return@LaunchedEffect
        val totalDurationMs = 7_000L
        val tickMs = 70L
        cardProgress = 0f
        var elapsed = 0L
        while (elapsed < totalDurationMs) {
            delay(tickMs)
            elapsed += tickMs
            cardProgress = (elapsed.toFloat() / totalDurationMs).coerceIn(0f, 1f)
        }
        if (currentIndex < snap.payload.cards.lastIndex) {
            currentIndex += 1
        } else {
            isPaused = true
        }
    }

    val cards = snapshot?.payload?.cards.orEmpty()
    val activeCard = cards.getOrNull(currentIndex)
    val theme = LocalAdaptiveTheme.current
    val accentColor = theme.primaryAccent

    Box(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Top segmented story progress indicators
            if (cards.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    cards.forEachIndexed { idx, _ ->
                        val prog = when {
                            idx < currentIndex -> 1f
                            idx == currentIndex -> if (isPaused) 1f else cardProgress
                            else -> 0f
                        }
                        LinearProgressIndicator(
                            progress = { prog },
                            modifier = Modifier
                                .weight(1f)
                                .height(3.dp)
                                .clip(RoundedCornerShape(2.dp)),
                            color = accentColor,
                            trackColor = theme.border,
                        )
                    }
                }
            }

            // Header bar: Period selector + Archive + Pause + Close
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    listOf(
                        WrapPeriodType.SUNDAY to "Sunday",
                        WrapPeriodType.MONTHLY to "Monthly",
                        WrapPeriodType.YEARLY to "Yearly",
                        WrapPeriodType.MINI to "Mini",
                    ).forEach { (type, lbl) ->
                        val active = selectedType == type
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = if (active) accentColor.copy(alpha = 0.22f) else theme.border,
                            border = BorderStroke(1.dp, if (active) accentColor else Color.Transparent),
                            modifier = Modifier.clickable {
                                if (selectedType != type) selectedType = type
                            },
                        ) {
                            Text(
                                text = lbl,
                                color = if (active) accentColor else theme.secondaryText,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                            )
                        }
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { showArchivePicker = !showArchivePicker }) {
                        Icon(Icons.Rounded.History, contentDescription = "Wrap Archive", tint = theme.primaryText)
                    }
                    IconButton(onClick = { isPaused = !isPaused }) {
                        Icon(
                            imageVector = if (isPaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                            contentDescription = if (isPaused) "Resume story" else "Pause story",
                            tint = theme.primaryText,
                        )
                    }
                    IconButton(onClick = onClose) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close Wrap", tint = theme.primaryText)
                    }
                }
            }

            // Main Interactive Story Stage
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .pointerInput(cards.size, currentIndex) {
                        detectTapGestures { offset ->
                            if (cards.isEmpty()) return@detectTapGestures
                            if (offset.x < size.width * 0.30f) {
                                if (currentIndex > 0) currentIndex -= 1
                            } else {
                                if (currentIndex < cards.lastIndex) currentIndex += 1
                            }
                            cardProgress = 0f
                        }
                    }
                    .padding(horizontal = 18.dp, vertical = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                when {
                    loading -> {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            CircularProgressIndicator(color = theme.primaryAccent)
                            Text("Crafting your Wrap story…", color = theme.secondaryText, fontSize = 14.sp)
                        }
                    }
                    showArchivePicker -> {
                        WrapArchiveList(
                            archives = archiveList,
                            accentColor = accentColor,
                            onSelect = { chosen ->
                                snapshot = chosen
                                selectedType = chosen.payload.period.type
                                currentIndex = 0
                                showArchivePicker = false
                            },
                            onClose = { showArchivePicker = false },
                        )
                    }
                    activeCard == null || snapshot == null -> {
                        Column(
                            modifier = Modifier.padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                text = "Not enough listening evidence yet",
                                color = theme.primaryText,
                                fontSize = 20.sp,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = "TuneMind never fabricates listening stats. Play a few songs in any music player on your phone and your ${selectedType.displayName} will unlock automatically — always free.",
                                color = theme.secondaryText,
                                fontSize = 14.sp,
                            )
                        }
                    }
                    else -> {
                        WrapStoryCardStage(
                            card = activeCard,
                            periodDateRange = snapshot!!.payload.period.dateRangeLabel,
                            dna = snapshot!!.payload.dna,
                            accentColor = accentColor,
                        )
                    }
                }
            }

            // Bottom Action Bar (Share Card, Replay, Regenerate — always accessible immediately)
            if (activeCard != null && snapshot != null && !showArchivePicker) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = accentColor,
                        modifier = Modifier
                            .weight(1f)
                            .clickable {
                                isPaused = true
                                showShareSheet = true
                                scope.launch {
                                    WrapPublicShareClient.trackGrowthEvent(
                                        context,
                                        "share_preview_opened",
                                        snapshot!!.payload.period.type,
                                        activeCard.category,
                                    )
                                }
                            },
                    ) {
                        Row(
                            modifier = Modifier.padding(vertical = 13.dp, horizontal = 16.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Rounded.Share, contentDescription = null, tint = theme.primaryBackground, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "Share Card",
                                color = theme.primaryBackground,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                            )
                        }
                    }

                    Surface(
                        shape = CircleShape,
                        color = theme.border,
                        modifier = Modifier.clickable {
                            currentIndex = 0
                            cardProgress = 0f
                            isPaused = false
                        },
                    ) {
                        Icon(
                            Icons.Rounded.Replay,
                            contentDescription = "Replay Wrap",
                            tint = theme.primaryText,
                            modifier = Modifier.padding(12.dp).size(20.dp),
                        )
                    }

                    Surface(
                        shape = CircleShape,
                        color = theme.border,
                        modifier = Modifier.clickable {
                            scope.launch { loadWrap(selectedType, forceRegenerate = true) }
                        },
                    ) {
                        Icon(
                            Icons.Rounded.Refresh,
                            contentDescription = "Regenerate Wrap",
                            tint = theme.primaryText,
                            modifier = Modifier.padding(12.dp).size(20.dp),
                        )
                    }
                }
            }
        }

        if (showShareSheet && snapshot != null && activeCard != null) {
            WrapSharePreviewSheet(
                snapshot = snapshot!!,
                activeCard = activeCard,
                onDismiss = { showShareSheet = false },
                onPublicLinkUpdated = { slug, tok ->
                    snapshot = snapshot?.let { s ->
                        s.copy(entity = s.entity.copy(publicSlug = slug, publicRevokeToken = tok))
                    }
                },
            )
        }
    }
}

@Composable
private fun WrapStoryCardStage(
    card: WrapCard,
    periodDateRange: String,
    dna: MusicalDnaProfile,
    accentColor: Color,
) {
    val theme = LocalAdaptiveTheme.current
    Surface(
        shape = RoundedCornerShape(28.dp),
        color = theme.cardSurface,
        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.35f)),
        modifier = Modifier
            .fillMaxSize()
            .semantics { contentDescription = card.accessibilityDescription },
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = card.eyebrow.uppercase(),
                        color = accentColor,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.5.sp,
                    )
                    Text(
                        text = periodDateRange,
                        color = theme.secondaryText,
                        fontSize = 11.sp,
                    )
                }

                Text(
                    text = card.headline,
                    color = theme.primaryText,
                    fontSize = 28.sp,
                    lineHeight = 33.sp,
                    fontWeight = FontWeight.ExtraBold,
                )
            }

            Spacer(Modifier.height(14.dp))

            // Dynamic visual body per card type
            when {
                card.visualType == WrapVisualType.DNA_RADIAL -> {
                    MusicalDnaFingerprintCanvas(dna = dna, accentColor = accentColor)
                }
                card.visualType == WrapVisualType.BAR_CHART && card.items.isNotEmpty() -> {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        HeroNumberBlock(card.heroValue, card.heroUnit, accentColor)
                        val maxV = card.items.maxOfOrNull { it.numericValue }?.coerceAtLeast(1.0) ?: 1.0
                        Row(
                            modifier = Modifier.fillMaxWidth().height(120.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.Bottom,
                        ) {
                            card.items.take(12).forEach { item ->
                                val frac = (item.numericValue / maxV).toFloat().coerceIn(0.08f, 1f)
                                Column(
                                    modifier = Modifier.weight(1f).fillMaxHeight(),
                                    verticalArrangement = Arrangement.Bottom,
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .fillMaxHeight(frac * 0.78f)
                                            .clip(RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp))
                                            .background(accentColor),
                                    )
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        text = item.label.take(3),
                                        color = theme.secondaryText,
                                        fontSize = 9.sp,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                    }
                }
                card.items.isNotEmpty() && card.visualType != WrapVisualType.CLOCK_24H -> {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        HeroNumberBlock(card.heroValue, card.heroUnit, accentColor)
                        card.items.take(5).forEach { item ->
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = theme.border,
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 11.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = item.label,
                                            color = theme.primaryText,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        if (item.sublabel.isNotBlank()) {
                                            Text(
                                                text = item.sublabel,
                                                color = theme.secondaryText,
                                                fontSize = 12.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                    if (item.value.isNotBlank()) {
                                        Text(
                                            text = item.value,
                                            color = accentColor,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.Bold,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                else -> {
                    HeroNumberBlock(card.heroValue, card.heroUnit, accentColor, large = true)
                }
            }

            Spacer(Modifier.height(14.dp))

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = card.narrative,
                    color = theme.primaryText,
                    fontSize = 16.sp,
                    lineHeight = 22.sp,
                )
                if (card.footnote.isNotBlank()) {
                    Text(
                        text = card.footnote,
                        color = theme.secondaryText,
                        fontSize = 11.sp,
                    )
                }
            }
        }
    }
}

@Composable
private fun HeroNumberBlock(value: String, unit: String, accentColor: Color, large: Boolean = false) {
    val theme = LocalAdaptiveTheme.current
    Column {
        Text(
            text = value,
            color = accentColor,
            fontSize = if (large) 56.sp else 38.sp,
            fontWeight = FontWeight.Black,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (unit.isNotBlank()) {
            Text(
                text = unit,
                color = theme.secondaryText,
                fontSize = if (large) 18.sp else 14.sp,
                fontWeight = FontWeight.Medium,
            )
        }
    }
}

@Composable
private fun WrapArchiveList(
    archives: List<LoadedWrapSnapshot>,
    accentColor: Color,
    onSelect: (LoadedWrapSnapshot) -> Unit,
    onClose: () -> Unit,
) {
    val theme = LocalAdaptiveTheme.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Wrap Archive", color = theme.primaryText, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Text(
                text = "Back to Story",
                color = accentColor,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clickable(onClick = onClose),
            )
        }
        if (archives.isEmpty()) {
            Text(
                text = "Completed Sunday, Monthly, and Yearly Wraps are archived here automatically.",
                color = theme.secondaryText,
                fontSize = 13.sp,
            )
        } else {
            archives.forEach { item ->
                StudioDestinationRow(
                    title = item.payload.period.label,
                    subtitle = "${item.payload.period.dateRangeLabel} · ${item.payload.totalPlays} plays · ${item.payload.totalMinutes} min",
                    onClick = { onSelect(item) }
                )
            }
        }
    }
}
