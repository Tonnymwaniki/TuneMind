package com.tunemind.app.ui.wrap

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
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
import com.tunemind.app.domain.wrap.WrapShareExporter
import com.tunemind.app.domain.wrap.WrapSharePrivacyConfig
import com.tunemind.app.domain.wrap.WrapVideoStatusExporter
import com.tunemind.app.domain.wrap.WrapVisualType
import com.tunemind.app.ui.components.MagicalSegmentedTabs
import com.tunemind.app.ui.components.MagicalTabItem
import com.tunemind.app.ui.theme.LocalAdaptiveTheme
import kotlinx.coroutines.launch

/**
 * Upgraded Viral Wrap & Shareable Cards Studio embedded directly inside NotificationsScreen
 * ("Share Drops" tab), covering Sunday, Monthly, and Yearly Wraps (plus First-Day Mini fallback).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun WrapDropsStudioPanel() {
    val context = LocalContext.current
    val theme = LocalAdaptiveTheme.current
    val scope = rememberCoroutineScope()
    val repo = remember(context) { WrapRepository(context) }

    // 0 = Sunday, 1 = Monthly, 2 = Yearly
    var selectedTabIndex by rememberSaveable { mutableIntStateOf(0) }
    val selectedType = when (selectedTabIndex) {
        1 -> WrapPeriodType.MONTHLY
        2 -> WrapPeriodType.YEARLY
        else -> WrapPeriodType.SUNDAY
    }

    var loading by remember { mutableStateOf(true) }
    var snapshot by remember { mutableStateOf<LoadedWrapSnapshot?>(null) }
    var isExporting by remember { mutableStateOf(false) }
    var isExportingVideo by remember { mutableStateOf(false) }
    var feedback by remember { mutableStateOf<String?>(null) }
    var showFullStory by remember { mutableStateOf(false) }
    var showShareSheet by remember { mutableStateOf(false) }

    suspend fun loadSelected(forceRegenerate: Boolean = false) {
        loading = true
        feedback = null
        val loaded = if (forceRegenerate && snapshot != null) {
            repo.getOrGenerateWrap(snapshot!!.payload.period, forceRegenerate = true)
        } else {
            // Strictly real calendar periods — Sunday drops on Sunday, Monthly at month-end, Yearly at year-end
            repo.getOrGenerateBestAvailableWrap(selectedType)
        }
        snapshot = loaded
        loading = false
    }

    LaunchedEffect(selectedType) {
        loadSelected(forceRegenerate = false)
    }

    val cards = snapshot?.payload?.cards.orEmpty()
    val pagerState = rememberPagerState(initialPage = 0, pageCount = { cards.size.coerceAtLeast(1) })
    LaunchedEffect(snapshot?.entity?.snapshotId) {
        if (pagerState.currentPage != 0) {
            runCatching { pagerState.scrollToPage(0) }
        }
    }
    val activeCard = cards.getOrNull(pagerState.currentPage.coerceIn(0, (cards.size - 1).coerceAtLeast(0)))

    val amber = theme.primaryAccent
    val whatsAppGreen = theme.success

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Sunday · Monthly · Yearly switcher right at the top
        MagicalSegmentedTabs(
            tabs = listOf(
                MagicalTabItem("Sunday", amber),
                MagicalTabItem("Monthly", theme.primaryAccent),
                MagicalTabItem("Yearly", theme.secondaryAccent),
            ),
            selectedIndex = selectedTabIndex,
            onSelectTab = { selectedTabIndex = it },
        )

        // Period summary + Play Full Story / Refresh row
        snapshot?.let { snap ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = snap.payload.period.label,
                        color = theme.primaryText,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "${snap.payload.period.dateRangeLabel}",
                        color = theme.secondaryText,
                        fontSize = 12.sp,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = amber.copy(alpha = 0.18f),
                        border = BorderStroke(1.dp, amber.copy(alpha = 0.55f)),
                        modifier = Modifier.clickable { showFullStory = true },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = amber, modifier = Modifier.size(15.dp))
                            Text("Full Story", color = amber, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    Surface(
                        shape = CircleShape,
                        color = theme.border,
                        modifier = Modifier.clickable { scope.launch { loadSelected(forceRegenerate = true) } },
                    ) {
                        Icon(
                            Icons.Rounded.Refresh,
                            contentDescription = "Refresh Wrap",
                            tint = theme.primaryText,
                            modifier = Modifier.padding(7.dp).size(16.dp),
                        )
                    }
                }
            }
        }

        when {
            loading -> {
                Box(
                    modifier = Modifier.fillMaxWidth().height(260.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        CircularProgressIndicator(color = amber)
                        Text("Generating your ${selectedType.displayName}…", color = theme.secondaryText, fontSize = 13.sp)
                    }
                }
            }
            snapshot == null || cards.isEmpty() -> {
                val nextDrop = remember(selectedType) {
                    com.tunemind.app.domain.wrap.WrapPeriodResolver.resolveNextDropCountdown(selectedType)
                }
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = theme.border,
                    border = BorderStroke(1.dp, amber.copy(alpha = 0.35f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(22.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = amber, modifier = Modifier.size(30.dp))
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = amber.copy(alpha = 0.16f),
                            border = BorderStroke(1.dp, amber.copy(alpha = 0.45f)),
                        ) {
                            Text(
                                text = "Drops ${nextDrop.releaseDateLabel} · ${nextDrop.countdownLabel}",
                                color = amber,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                            )
                        }
                        Text(
                            text = when (selectedType) {
                                WrapPeriodType.SUNDAY -> "Next TuneMind Sunday is Locked In"
                                WrapPeriodType.MONTHLY -> "Tracking ${nextDrop.periodBeingTrackedLabel}"
                                WrapPeriodType.YEARLY -> "Building ${nextDrop.periodBeingTrackedLabel}"
                                WrapPeriodType.MINI -> "Your First-Day Mini Wrap is building"
                            },
                            color = theme.primaryText,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = when (selectedType) {
                                WrapPeriodType.SUNDAY -> "Every listener unlocks Sunday Wrap together at 12:00 AM Sunday. Keep playing songs this week (${nextDrop.periodBeingTrackedLabel}) — your first Sunday drop will auto-unlock on Sunday!"
                                WrapPeriodType.MONTHLY -> "Monthly Wraps unlock automatically at 12:00 AM on the 1st of the new month after the full calendar month finishes."
                                WrapPeriodType.YEARLY -> "Yearly Wraps unlock automatically at 12:00 AM on January 1st after the full calendar year closes."
                                WrapPeriodType.MINI -> "Play a few songs in any music player to unlock your First-Day Mini Wrap."
                            },
                            color = theme.secondaryText,
                            fontSize = 13.sp,
                            lineHeight = 19.sp,
                        )
                        if (selectedType == WrapPeriodType.SUNDAY) {
                            OutlinedButton(
                                onClick = { showFullStory = true },
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(1.dp, amber.copy(alpha = 0.50f)),
                            ) {
                                Text(
                                    text = "Preview First-Day Mini Wrap",
                                    color = amber,
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                        }
                    }
                }
            }
            else -> {
                // Swipeable carousel of all dynamically generated Wrap cards
                HorizontalPager(
                    state = pagerState,
                    pageSpacing = 12.dp,
                    modifier = Modifier.fillMaxWidth(),
                ) { page ->
                    val card = cards[page]
                    WrapDropCarouselCard(
                        card = card,
                        dateRangeLabel = snapshot!!.payload.period.dateRangeLabel,
                        dna = snapshot!!.payload.dna,
                    )
                }

                // Compact indicator dots + counter
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    cards.indices.forEach { idx ->
                        val active = pagerState.currentPage == idx
                        Box(
                            modifier = Modifier
                                .padding(horizontal = 3.dp)
                                .height(6.dp)
                                .width(if (active) 20.dp else 6.dp)
                                .clip(CircleShape)
                                .background(if (active) amber else theme.border),
                        )
                    }
                }

                // Viral Share Dock (WhatsApp + Customize/Privacy/Public Link + IG/All Apps + Save PNG)
                val currentCard = activeCard ?: cards.first()
                val currentSnap = snapshot!!
                val defaultPrivacy = remember { WrapSharePrivacyConfig() }
                val anthemLine = currentSnap.payload.topSongTitle?.let { t ->
                    val artistPart = currentSnap.payload.topSongArtist?.takeIf { it.isNotBlank() }?.let { " — $it" }.orEmpty()
                    "My #1 track: $t$artistPart 🎵\n"
                }.orEmpty()
                val shareCaption = "${anthemLine}My ${currentSnap.payload.period.label} on TuneMind — Your music. Your story. https://tunemind.co"

                Button(
                    onClick = {
                        if (isExporting || isExportingVideo) return@Button
                        isExportingVideo = true
                        feedback = "Rendering 15s MP4 Status with your #1 track…"
                        scope.launch {
                            val result = WrapVideoStatusExporter.exportStatusVideoToCacheUri(
                                context = context,
                                card = currentCard,
                                period = currentSnap.payload.period,
                                dna = currentSnap.payload.dna,
                                topSongTitle = currentSnap.payload.topSongTitle,
                                topSongArtist = currentSnap.payload.topSongArtist,
                                topSongPreviewUrl = currentSnap.payload.topSongPreviewUrl,
                                config = defaultPrivacy,
                            )
                            isExportingVideo = false
                            if (result != null) {
                                feedback = if (result.includesAudio) {
                                    "15s MP4 Status ready with #1 track audio!"
                                } else {
                                    "15s MP4 Status ready (preview audio unavailable for this track)."
                                }
                                WrapPublicShareClient.trackGrowthEvent(context, "video_status_exported", currentSnap.payload.period.type, currentCard.category)
                                WrapShareExporter.shareVideoToWhatsApp(context, result.uri, shareCaption)
                            } else {
                                feedback = "Could not render MP4 video — try the PNG card below."
                            }
                        }
                    },
                    enabled = !isExporting && !isExportingVideo,
                    colors = ButtonDefaults.buttonColors(containerColor = whatsAppGreen),
                    shape = RoundedCornerShape(16.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Rounded.Movie, contentDescription = null, tint = theme.primaryBackground, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (isExportingVideo) "Rendering 15s MP4 with Sound…" else "Share Video Status (MP4 + #1 Song)",
                        color = theme.primaryBackground,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.ExtraBold,
                    )
                }

                OutlinedButton(
                    onClick = {
                        if (isExporting || isExportingVideo) return@OutlinedButton
                        isExporting = true
                        feedback = null
                        scope.launch {
                            val uri = WrapShareExporter.exportCardToCacheUri(
                                context = context,
                                card = currentCard,
                                period = currentSnap.payload.period,
                                dna = currentSnap.payload.dna,
                                config = defaultPrivacy,
                            )
                            isExporting = false
                            if (uri != null) {
                                WrapPublicShareClient.trackGrowthEvent(context, "image_export_completed", currentSnap.payload.period.type, currentCard.category)
                                WrapPublicShareClient.trackGrowthEvent(context, "sharesheet_opened", currentSnap.payload.period.type, currentCard.category)
                                WrapShareExporter.shareToWhatsApp(context, uri, shareCaption)
                            } else {
                                feedback = "Could not render card image — please try again."
                            }
                        }
                    },
                    enabled = !isExporting && !isExportingVideo,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, whatsAppGreen.copy(alpha = 0.55f)),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Rounded.Share, contentDescription = null, tint = whatsAppGreen, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (isExporting) "Rendering 9:16 PNG…" else "Share Image Card (PNG) to WhatsApp",
                        color = theme.primaryText,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedButton(
                        onClick = {
                            showShareSheet = true
                            scope.launch {
                                WrapPublicShareClient.trackGrowthEvent(context, "share_preview_opened", currentSnap.payload.period.type, currentCard.category)
                            }
                        },
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, amber.copy(alpha = 0.55f)),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 11.dp),
                        modifier = Modifier.weight(1.15f),
                    ) {
                        Icon(Icons.Rounded.Tune, contentDescription = null, tint = amber, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(5.dp))
                        Text("Privacy & Link", color = theme.primaryText, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    }

                    OutlinedButton(
                        onClick = {
                            if (isExporting) return@OutlinedButton
                            isExporting = true
                            feedback = null
                            scope.launch {
                                val uri = WrapShareExporter.exportCardToCacheUri(
                                    context = context,
                                    card = currentCard,
                                    period = currentSnap.payload.period,
                                    dna = currentSnap.payload.dna,
                                    config = defaultPrivacy,
                                )
                                isExporting = false
                                if (uri != null) {
                                    WrapPublicShareClient.trackGrowthEvent(context, "sharesheet_opened", currentSnap.payload.period.type, currentCard.category)
                                    WrapShareExporter.shareViaSystemSheet(context, uri, shareCaption)
                                } else {
                                    feedback = "Could not render card image."
                                }
                            }
                        },
                        enabled = !isExporting,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, theme.border),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 11.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Rounded.Public, contentDescription = null, tint = theme.secondaryAccent, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(5.dp))
                        Text("IG / X / All", color = theme.primaryText, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    }

                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = theme.border,
                        border = BorderStroke(1.dp, theme.border),
                        modifier = Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .clickable(enabled = !isExporting) {
                                isExporting = true
                                feedback = null
                                scope.launch {
                                    val ok = WrapShareExporter.saveCardToGallery(
                                        context = context,
                                        card = currentCard,
                                        period = currentSnap.payload.period,
                                        dna = currentSnap.payload.dna,
                                        config = defaultPrivacy,
                                    )
                                    isExporting = false
                                    feedback = if (ok) "Saved PNG to Pictures/TuneMind!" else "Unable to save image."
                                    Toast.makeText(context, feedback, Toast.LENGTH_SHORT).show()
                                }
                            },
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.Download, contentDescription = "Save PNG", tint = theme.primaryText, modifier = Modifier.size(19.dp))
                        }
                    }
                }

                if (!feedback.isNullOrBlank()) {
                    Text(text = feedback!!, color = amber, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }

    if (showFullStory) {
        WrapStoryDialog(
            initialPeriodType = if (snapshot == null && selectedType == WrapPeriodType.SUNDAY) WrapPeriodType.MINI else selectedType,
            initialSnapshotId = snapshot?.entity?.snapshotId,
            onDismiss = { showFullStory = false },
        )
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

@Composable
private fun WrapDropCarouselCard(
    card: WrapCard,
    dateRangeLabel: String,
    dna: MusicalDnaProfile,
) {
    val theme = LocalAdaptiveTheme.current
    val accent = remember(card.accentHex, theme.primaryAccent) {
        runCatching { Color(android.graphics.Color.parseColor(card.accentHex)) }.getOrDefault(theme.primaryAccent)
    }
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = theme.cardSurface,
        border = BorderStroke(1.dp, accent.copy(alpha = 0.42f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        listOf(
                            theme.elevatedSurface,
                            theme.secondaryBackground,
                        )
                    )
                )
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = card.eyebrow.uppercase(),
                    color = accent,
                    fontSize = 11.sp,
                    lineHeight = 14.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.2.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = dateRangeLabel,
                    color = theme.secondaryText,
                    fontSize = 11.sp,
                    lineHeight = 14.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Text(
                text = card.headline,
                color = theme.primaryText,
                fontSize = 22.sp,
                lineHeight = 28.sp,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )

            if (card.visualType == WrapVisualType.DNA_RADIAL) {
                MusicalDnaFingerprintCanvas(dna = dna, accentColor = accent)
            } else {
                val trimmedHero = card.heroValue.trim()
                val heroIsLong = card.visualType == WrapVisualType.STORY_COVER || trimmedHero.length >= 12
                val heroFontSize = if (heroIsLong) 26.sp else 38.sp
                val heroLineHeight = if (heroIsLong) 34.sp else 44.sp
                if (heroIsLong) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = trimmedHero,
                            color = accent,
                            fontSize = heroFontSize,
                            lineHeight = heroLineHeight,
                            fontWeight = FontWeight.Black,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (card.heroUnit.isNotBlank()) {
                            Text(
                                text = card.heroUnit,
                                color = theme.secondaryText,
                                fontSize = 13.sp,
                                lineHeight = 18.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                } else {
                    Row(
                        verticalAlignment = Alignment.Bottom,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = trimmedHero,
                            color = accent,
                            fontSize = heroFontSize,
                            lineHeight = heroLineHeight,
                            fontWeight = FontWeight.Black,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (card.heroUnit.isNotBlank()) {
                            Text(
                                text = card.heroUnit,
                                color = theme.secondaryText,
                                fontSize = 14.sp,
                                lineHeight = 18.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(bottom = 5.dp),
                            )
                        }
                    }
                }

                if (card.items.isNotEmpty() && card.visualType != WrapVisualType.CLOCK_24H) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        card.items.take(4).forEach { item ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(theme.border)
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = item.label,
                                    color = theme.primaryText,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                if (item.value.isNotBlank()) {
                                    Text(
                                        text = item.value,
                                        color = accent,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Text(
                text = card.narrative,
                color = theme.primaryText,
                fontSize = 14.sp,
                lineHeight = 20.sp,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )

            Text(
                text = "TUNEMIND · Your music. Your story.",
                color = accent.copy(alpha = 0.78f),
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.sp,
            )
        }
    }
}
