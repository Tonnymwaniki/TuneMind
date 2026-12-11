package com.tunemind.app.ui.wrap

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import com.tunemind.app.domain.wrap.WrapCard
import com.tunemind.app.domain.wrap.WrapPrivacyRedactor
import com.tunemind.app.domain.wrap.WrapPublicShareClient
import com.tunemind.app.domain.wrap.WrapRepository
import com.tunemind.app.domain.wrap.WrapShareExporter
import com.tunemind.app.domain.wrap.WrapShareFormat
import com.tunemind.app.domain.wrap.WrapSharePrivacyConfig
import com.tunemind.app.domain.wrap.WrapShareTheme
import com.tunemind.app.ui.components.StudioFeaturePage
import com.tunemind.app.ui.components.StudioSectionHeader
import com.tunemind.app.ui.theme.LocalAdaptiveTheme
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WrapSharePreviewSheet(
    snapshot: LoadedWrapSnapshot,
    activeCard: WrapCard,
    onDismiss: () -> Unit,
    onPublicLinkUpdated: (slug: String?, revokeToken: String?) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val theme = LocalAdaptiveTheme.current

    var privacy by remember { mutableStateOf(WrapSharePrivacyConfig()) }
    var busy by remember { mutableStateOf(false) }
    var publicSlug by remember(snapshot.entity.publicSlug) { mutableStateOf(snapshot.entity.publicSlug) }
    var publicRevokeToken by remember(snapshot.entity.publicRevokeToken) { mutableStateOf(snapshot.entity.publicRevokeToken) }
    var statusText by remember { mutableStateOf<String?>(null) }

    val previewCard = remember(activeCard, privacy) {
        WrapPrivacyRedactor.redactCards(listOf(activeCard), privacy).firstOrNull()
    }
    val previewAccent = remember(privacy.theme, theme.primaryAccent) {
        runCatching { Color(android.graphics.Color.parseColor(privacy.theme.accentHex)) }.getOrDefault(theme.primaryAccent)
    }

    StudioFeaturePage("Share wrap", onDismiss) {
        Text("Choose what appears in your image or public link.", color = theme.secondaryText)
        // Live miniature preview of the redacted card
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .background(
                    Brush.verticalGradient(
                        listOf(
                            Color(android.graphics.Color.parseColor(privacy.theme.bgTopHex)),
                            Color(android.graphics.Color.parseColor(privacy.theme.bgBottomHex)),
                        )
                    )
                )
                .padding(18.dp),
        ) {
            if (previewCard == null) {
                Text(
                    text = "This card is hidden by your current privacy toggles.",
                    color = Color.White.copy(alpha = 0.7f),
                    fontSize = 13.sp,
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = previewCard.eyebrow,
                            color = previewAccent,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.2.sp,
                        )
                        Text(
                            text = "${privacy.format.aspectDesc} · ${snapshot.payload.period.dateRangeLabel}",
                            color = Color.White.copy(alpha = 0.6f),
                            fontSize = 11.sp,
                        )
                    }
                    if (privacy.showDisplayName && privacy.displayName.isNotBlank()) {
                        Text(
                            text = "${privacy.displayName.trim()}'s ${snapshot.payload.period.label}",
                            color = Color.White.copy(alpha = 0.72f),
                            fontSize = 12.sp,
                        )
                    }
                    Text(
                        text = previewCard.headline,
                        color = Color.White,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = previewCard.heroValue,
                            color = previewAccent,
                            fontSize = 30.sp,
                            fontWeight = FontWeight.ExtraBold,
                        )
                        if (previewCard.heroUnit.isNotBlank()) {
                            Text(
                                text = previewCard.heroUnit,
                                color = Color.White.copy(alpha = 0.8f),
                                fontSize = 14.sp,
                                modifier = Modifier.padding(bottom = 4.dp),
                            )
                        }
                    }
                    Text(
                        text = previewCard.narrative,
                        color = Color.White.copy(alpha = 0.82f),
                        fontSize = 13.sp,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "TUNEMIND · ${privacy.brandPhrase}",
                        color = previewAccent.copy(alpha = 0.85f),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }

        // Export aspect ratio selector (9:16, 1:1, 4:5)
        StudioSectionHeader("Export format")
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            WrapShareFormat.entries.forEach { fmt ->
                val selected = privacy.format == fmt
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (selected) theme.primaryAccent.copy(alpha = 0.22f) else theme.border,
                    border = BorderStroke(1.dp, if (selected) theme.primaryAccent else theme.border),
                    modifier = Modifier.clickable { privacy = privacy.copy(format = fmt) },
                ) {
                    Text(
                        text = "${fmt.label} (${fmt.aspectDesc})",
                        color = if (selected) theme.primaryAccent else theme.secondaryText,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    )
                }
            }
        }

        // Visual theme selector
        StudioSectionHeader("Visual theme")
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            WrapShareTheme.entries.forEach { th ->
                val selected = privacy.theme == th
                val thColor = Color(android.graphics.Color.parseColor(th.accentHex))
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (selected) thColor.copy(alpha = 0.22f) else theme.border,
                    border = BorderStroke(1.dp, if (selected) thColor else theme.border),
                    modifier = Modifier.clickable { privacy = privacy.copy(theme = th) },
                ) {
                    Text(
                        text = th.label,
                        color = if (selected) thColor else theme.secondaryText,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    )
                }
            }
        }

        // Privacy controls
        StudioSectionHeader("Privacy controls")
        PrivacyToggleRow("Hide listening duration", privacy.hideListeningDuration) {
            privacy = privacy.copy(hideListeningDuration = it)
        }
        PrivacyToggleRow("Hide music platform names", privacy.hidePlatformNames) {
            privacy = privacy.copy(hidePlatformNames = it)
        }
        PrivacyToggleRow("Hide listening times & clock hours", privacy.hideListeningTimes) {
            privacy = privacy.copy(hideListeningTimes = it)
        }
        PrivacyToggleRow("Show optional display name", privacy.showDisplayName) {
            privacy = privacy.copy(showDisplayName = it)
        }
        if (privacy.showDisplayName) {
            OutlinedTextField(
                value = privacy.displayName,
                onValueChange = { privacy = privacy.copy(displayName = it.take(36)) },
                label = { Text("Display name on card") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        // Primary Image & Video Status Export Actions
        val anthemLine = snapshot.payload.topSongTitle?.let { t ->
            val artistPart = snapshot.payload.topSongArtist?.takeIf { it.isNotBlank() }?.let { " — $it" }.orEmpty()
            "My #1 track: $t$artistPart 🎵\n"
        }.orEmpty()
        val caption = "${anthemLine}My ${snapshot.payload.period.label} on TuneMind — ${privacy.brandPhrase} https://tunemind.co"

        Button(
            enabled = !busy && previewCard != null,
            onClick = {
                val cardToShare = previewCard ?: return@Button
                scope.launch {
                    busy = true
                    statusText = "Rendering 15s MP4 Status with your #1 track…"
                    val result = com.tunemind.app.domain.wrap.WrapVideoStatusExporter.exportStatusVideoToCacheUri(
                        context = context,
                        card = cardToShare,
                        period = snapshot.payload.period,
                        dna = snapshot.payload.dna,
                        topSongTitle = snapshot.payload.topSongTitle,
                        topSongArtist = snapshot.payload.topSongArtist,
                        topSongPreviewUrl = snapshot.payload.topSongPreviewUrl,
                        config = privacy,
                    )
                    busy = false
                    if (result != null) {
                        statusText = if (result.includesAudio) "15s MP4 Status ready with sound!" else "15s MP4 Status ready!"
                        WrapPublicShareClient.trackGrowthEvent(context, "video_status_exported", snapshot.payload.period.type, cardToShare.category)
                        WrapShareExporter.shareVideoToWhatsApp(context, result.uri, caption)
                    } else {
                        statusText = "Could not render MP4 video — try WhatsApp PNG below."
                    }
                }
            },
            colors = ButtonDefaults.buttonColors(containerColor = theme.success, contentColor = theme.primaryBackground),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = if (busy) "Rendering 15s MP4…" else "WhatsApp Video Status (MP4 + #1 Song)",
                fontWeight = FontWeight.ExtraBold,
                fontSize = 13.5.sp,
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Button(
                enabled = !busy && previewCard != null,
                onClick = {
                    val cardToShare = previewCard ?: return@Button
                    scope.launch {
                        busy = true
                        val uri = WrapShareExporter.exportCardToCacheUri(context, cardToShare, snapshot.payload.period, snapshot.payload.dna, privacy)
                        busy = false
                        if (uri != null) {
                            WrapPublicShareClient.trackGrowthEvent(context, "image_export_completed", snapshot.payload.period.type, cardToShare.category)
                            WrapPublicShareClient.trackGrowthEvent(context, "sharesheet_opened", snapshot.payload.period.type, cardToShare.category)
                            WrapShareExporter.shareToWhatsApp(context, uri, caption)
                        }
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = theme.primaryAccent, contentColor = theme.primaryBackground),
                modifier = Modifier.weight(1f),
            ) {
                Text("WhatsApp", fontWeight = FontWeight.Bold, fontSize = 13.sp)
            }
            Button(
                enabled = !busy && previewCard != null,
                onClick = {
                    val cardToShare = previewCard ?: return@Button
                    scope.launch {
                        busy = true
                        val uri = WrapShareExporter.exportCardToCacheUri(context, cardToShare, snapshot.payload.period, snapshot.payload.dna, privacy)
                        busy = false
                        if (uri != null) {
                            WrapPublicShareClient.trackGrowthEvent(context, "image_export_completed", snapshot.payload.period.type, cardToShare.category)
                            WrapPublicShareClient.trackGrowthEvent(context, "sharesheet_opened", snapshot.payload.period.type, cardToShare.category)
                            WrapShareExporter.shareToInstagramStory(context, uri, caption)
                        }
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = theme.border, contentColor = theme.primaryText),
                modifier = Modifier.weight(1f),
            ) {
                Text("IG Story", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedButton(
                enabled = !busy && previewCard != null,
                onClick = {
                    val cardToShare = previewCard ?: return@OutlinedButton
                    scope.launch {
                        busy = true
                        val uri = WrapShareExporter.exportCardToCacheUri(context, cardToShare, snapshot.payload.period, snapshot.payload.dna, privacy)
                        busy = false
                        if (uri != null) {
                            WrapPublicShareClient.trackGrowthEvent(context, "sharesheet_opened", snapshot.payload.period.type, cardToShare.category)
                            WrapShareExporter.shareViaSystemSheet(context, uri, caption)
                        }
                    }
                },
                modifier = Modifier.weight(1f),
            ) {
                Text("All Apps", color = theme.primaryText, fontSize = 13.sp)
            }
            OutlinedButton(
                enabled = !busy && previewCard != null,
                onClick = {
                    val cardToShare = previewCard ?: return@OutlinedButton
                    scope.launch {
                        busy = true
                        val saved = WrapShareExporter.saveCardToGallery(context, cardToShare, snapshot.payload.period, snapshot.payload.dna, privacy)
                        busy = false
                        statusText = if (saved) "Saved PNG to Pictures/TuneMind" else "Could not save image"
                        Toast.makeText(context, statusText, Toast.LENGTH_SHORT).show()
                    }
                },
                modifier = Modifier.weight(1f),
            ) {
                Text("Save PNG", color = theme.primaryText, fontSize = 13.sp)
            }
        }

        // Optional Public Wrap Landing Page Link (opt-in, revocable)
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = theme.border,
            border = BorderStroke(1.dp, theme.border),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "Optional Public Wrap Link",
                    color = theme.primaryText,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "Publish only your redacted cards to a private unguessable link on tunemind.co. Revoke anytime.",
                    color = theme.secondaryText,
                    fontSize = 12.sp,
                )
                if (!publicSlug.isNullOrBlank()) {
                    val url = "https://tunemind.co/w/$publicSlug"
                    Text(text = url, color = theme.primaryAccent, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                cm.setPrimaryClip(ClipData.newPlainText("TuneMind Wrap Link", url))
                                Toast.makeText(context, "Public Wrap link copied", Toast.LENGTH_SHORT).show()
                            },
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("Copy Link", color = theme.primaryText, fontSize = 12.sp)
                        }
                        OutlinedButton(
                            enabled = !busy && !publicRevokeToken.isNullOrBlank(),
                            onClick = {
                                val sl = publicSlug ?: return@OutlinedButton
                                val tok = publicRevokeToken ?: return@OutlinedButton
                                scope.launch {
                                    busy = true
                                    val ok = WrapPublicShareClient.revokePublicWrap(context, sl, tok)
                                    if (ok) {
                                        WrapRepository(context).savePublicShareLink(snapshot.entity.snapshotId, null, null)
                                        publicSlug = null
                                        publicRevokeToken = null
                                        onPublicLinkUpdated(null, null)
                                        statusText = "Public link revoked and deleted."
                                    } else {
                                        statusText = "Could not revoke link right now."
                                    }
                                    busy = false
                                }
                            },
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("Revoke Link", color = theme.error, fontSize = 12.sp)
                        }
                    }
                } else {
                    OutlinedButton(
                        enabled = !busy,
                        onClick = {
                            scope.launch {
                                busy = true
                                val res = WrapPublicShareClient.publishSanitizedWrap(
                                    context = context,
                                    payload = snapshot.payload,
                                    selectedCards = snapshot.payload.cards,
                                    privacy = privacy,
                                    expiresInDays = 30,
                                )
                                busy = false
                                res.onSuccess { pub ->
                                    WrapRepository(context).savePublicShareLink(snapshot.entity.snapshotId, pub.slug, pub.revokeToken)
                                    publicSlug = pub.slug
                                    publicRevokeToken = pub.revokeToken
                                    onPublicLinkUpdated(pub.slug, pub.revokeToken)
                                    WrapPublicShareClient.trackGrowthEvent(context, "public_wrap_published", snapshot.payload.period.type, shareSlug = pub.slug)
                                    statusText = "Public Wrap link created (expires in 30 days)."
                                }.onFailure { err ->
                                    statusText = err.message ?: "Could not publish public link."
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(if (busy) "Publishing…" else "Create 30-Day Public Link", color = theme.primaryAccent, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }

        statusText?.let { msg ->
            Text(text = msg, color = theme.primaryAccent, fontSize = 12.sp)
        }
    }
}

@Composable
private fun PrivacyToggleRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val theme = LocalAdaptiveTheme.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text = label, color = theme.primaryText, fontSize = 13.sp)
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = theme.primaryBackground,
                checkedTrackColor = theme.primaryAccent,
            ),
        )
    }
}
