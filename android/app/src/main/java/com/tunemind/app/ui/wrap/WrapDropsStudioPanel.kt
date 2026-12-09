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
    var feedback by remember { mutableStateOf<String?>(null) }
    var showFullStory by remember { mutableStateOf(false) }
    var showShareSheet by remember { mutableStateOf(false) }

    suspend fun loadSelected(forceRegenerate: Boolean = false) {
        loading = true
        feedback = null
        val loaded = if (forceRegenerate && snapshot != null) {
            repo.getOrGenerateWrap(snapshot!!.payload.period, forceRegenerate = true)
        } else {
            repo.getOrGenerateBestAvailableWrap(selectedType)
                ?: if (selectedType == WrapPeriodType.SUNDAY) repo.generateFirstDayMiniWrapIfEligible() else null
        }
        snapshot = loaded
        loading = false
    }

    LaunchedEffect(selectedType) {
        loadSelected(forceRegenerate = false)
    }

    val cards = snapshot?.payload?.cards.orEmpty()
    val pagerState = rememberPagerState(initialPage = 0, pageCount = { cards.size.coerceAtLeast(1) })
    val activeCard = cards.getOrNull(pagerState.currentPage.coerceIn(0, (cards.size - 1).coerceAtLeast(0)))

    val amber = Color(0xFFF59E0B)
    val whatsAppGreen = Color(0xFF25D366)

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
                        color = Color.White,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "${snap.payload.period.dateRangeLabel} · ${snap.payload.cards.size} cards · Free",
                        color = Color.White.copy(alpha = 0.62f),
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
                        color = Color.White.copy(alpha = 0.08f),
                        modifier = Modifier.clickable { scope.launch { loadSelected(forceRegenerate = true) } },
                    ) {
                        Icon(
                            Icons.Rounded.Refresh,
                            contentDescription = "Refresh Wrap",
                            tint = Color.White.copy(alpha = 0.85f),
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
                        Text("Generating your ${selectedType.displayName}…", color = Color.White.copy(alpha = 0.7f), fontSize = 13.sp)
                    }
                }
            }
            snapshot == null || cards.isEmpty() -> {
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = Color.White.copy(alpha = 0.05f),
                    border = BorderStroke(1.dp, amber.copy(alpha = 0.25f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(22.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = amber, modifier = Modifier.size(30.dp))
                        Text(
                            text = "Your ${selectedType.displayName} is building",
                            color = Color.White,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = "Keep playing songs in Spotify, YouTube Music, Boomplay, or phone audio. Your Sunday, Monthly, and Yearly shareable cards unlock automatically as listening evidence grows.",
                            color = Color.White.copy(alpha = 0.68f),
                            fontSize = 13.sp,
                        )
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
                                .background(if (active) amber else Color.White.copy(alpha = 0.24f)),
                        )
                    }
                }

                // Viral Share Dock (WhatsApp + Customize/Privacy/Public Link + IG/All Apps + Save PNG)
                val currentCard = activeCard ?: cards.first()
                val currentSnap = snapshot!!
                val defaultPrivacy = remember { WrapSharePrivacyConfig() }
                val shareCaption = "My ${currentSnap.payload.period.label} on TuneMind — Your music. Your story. https://tunemind.co"

                Button(
                    onClick = {
                        if (isExporting) return@Button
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
                    enabled = !isExporting,
                    colors = ButtonDefaults.buttonColors(containerColor = whatsAppGreen),
                    shape = RoundedCornerShape(16.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Rounded.Share, contentDescription = null, tint = Color(0xFF041008), modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (isExporting) "Rendering 9:16 Card…" else "Share to WhatsApp / Status",
                        color = Color(0xFF041008),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.ExtraBold,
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
                        Text("Privacy & Link", color = Color(0xFFF8FAFC), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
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
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.22f)),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 11.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Rounded.Public, contentDescription = null, tint = Color(0xFF38BDF8), modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(5.dp))
                        Text("IG / X / All", color = Color(0xFFF8FAFC), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    }

                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = Color.White.copy(alpha = 0.08f),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.18f)),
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
                            Icon(Icons.Rounded.Download, contentDescription = "Save PNG", tint = Color(0xFFF8FAFC), modifier = Modifier.size(19.dp))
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
            initialPeriodType = selectedType,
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
    val accent = remember(card.accentHex) {
        runCatching { Color(android.graphics.Color.parseColor(card.accentHex)) }.getOrDefault(Color(0xFFF59E0B))
    }
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = Color(0xFF140F0A),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.42f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        listOf(
                            Color(0xFF1E140B),
                            Color(0xFF0D0906),
                        )
                    )
                )
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = card.eyebrow.uppercase(),
                    color = accent,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.4.sp,
                )
                Text(
                    text = dateRangeLabel,
                    color = Color.White.copy(alpha = 0.56f),
                    fontSize = 11.sp,
                )
            }

            Text(
                text = card.headline,
                color = Color.White,
                fontSize = 23.sp,
                lineHeight = 27.sp,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )

            if (card.visualType == WrapVisualType.DNA_RADIAL) {
                MusicalDnaFingerprintCanvas(dna = dna, accentColor = accent)
            } else {
                Row(
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = card.heroValue,
                        color = accent,
                        fontSize = 40.sp,
                        fontWeight = FontWeight.Black,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (card.heroUnit.isNotBlank()) {
                        Text(
                            text = card.heroUnit,
                            color = Color.White.copy(alpha = 0.78f),
                            fontSize = 14.sp,
                            modifier = Modifier.padding(bottom = 6.dp),
                        )
                    }
                }

                if (card.items.isNotEmpty() && card.visualType != WrapVisualType.CLOCK_24H) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        card.items.take(4).forEach { item ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(Color.White.copy(alpha = 0.055f))
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = item.label,
                                    color = Color.White,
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
                color = Color.White.copy(alpha = 0.84f),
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
