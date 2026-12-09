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
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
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
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var privacy by remember { mutableStateOf(WrapSharePrivacyConfig()) }
    var busy by remember { mutableStateOf(false) }
    var publicSlug by remember(snapshot.entity.publicSlug) { mutableStateOf(snapshot.entity.publicSlug) }
    var publicRevokeToken by remember(snapshot.entity.publicRevokeToken) { mutableStateOf(snapshot.entity.publicRevokeToken) }
    var statusText by remember { mutableStateOf<String?>(null) }

    val previewCard = remember(activeCard, privacy) {
        WrapPrivacyRedactor.redactCards(listOf(activeCard), privacy).firstOrNull()
    }
    val accentColor = remember(privacy.theme) {
        runCatching { Color(android.graphics.Color.parseColor(privacy.theme.accentHex)) }.getOrDefault(Color(0xFFF59E0B))
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Color(0xFF120E0A),
        contentColor = Color.White,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                text = "Share Preview & Privacy",
                color = Color.White,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "Preview exactly what others will see. Raw listening logs and account details are never included.",
                color = Color.White.copy(alpha = 0.65f),
                fontSize = 12.sp,
            )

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
                                color = accentColor,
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
                                color = accentColor,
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
                            color = accentColor.copy(alpha = 0.85f),
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }

            // Export aspect ratio selector (9:16, 1:1, 4:5)
            Text("Export Format", color = Color.White.copy(alpha = 0.85f), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                WrapShareFormat.entries.forEach { fmt ->
                    val selected = privacy.format == fmt
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (selected) accentColor.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.06f),
                        border = BorderStroke(1.dp, if (selected) accentColor else Color.White.copy(alpha = 0.14f)),
                        modifier = Modifier.clickable { privacy = privacy.copy(format = fmt) },
                    ) {
                        Text(
                            text = "${fmt.label} (${fmt.aspectDesc})",
                            color = if (selected) accentColor else Color.White.copy(alpha = 0.8f),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        )
                    }
                }
            }

            // Visual theme selector
            Text("Visual Theme", color = Color.White.copy(alpha = 0.85f), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                WrapShareTheme.entries.forEach { th ->
                    val selected = privacy.theme == th
                    val thColor = Color(android.graphics.Color.parseColor(th.accentHex))
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (selected) thColor.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.06f),
                        border = BorderStroke(1.dp, if (selected) thColor else Color.White.copy(alpha = 0.14f)),
                        modifier = Modifier.clickable { privacy = privacy.copy(theme = th) },
                    ) {
                        Text(
                            text = th.label,
                            color = if (selected) thColor else Color.White.copy(alpha = 0.8f),
                            fontSize = 12.sp,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        )
                    }
                }
            }

            // Privacy controls
            Text("Privacy Controls", color = Color.White.copy(alpha = 0.85f), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            PrivacyToggleRow("Hide listening duration", privacy.hideListeningDuration, accentColor) {
                privacy = privacy.copy(hideListeningDuration = it)
            }
            PrivacyToggleRow("Hide music platform names", privacy.hidePlatformNames, accentColor) {
                privacy = privacy.copy(hidePlatformNames = it)
            }
            PrivacyToggleRow("Hide listening times & clock hours", privacy.hideListeningTimes, accentColor) {
                privacy = privacy.copy(hideListeningTimes = it)
            }
            PrivacyToggleRow("Show optional display name", privacy.showDisplayName, accentColor) {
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

            // Primary Image Export Actions
            val caption = "My ${snapshot.payload.period.label} on TuneMind — ${privacy.brandPhrase} https://tunemind.co"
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
                    colors = ButtonDefaults.buttonColors(containerColor = accentColor, contentColor = Color.Black),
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
                    colors = ButtonDefaults.buttonColors(containerColor = Color.White.copy(alpha = 0.14f), contentColor = Color.White),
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
                    Text("All Apps", color = Color.White, fontSize = 13.sp)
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
                    Text("Save PNG", color = Color.White, fontSize = 13.sp)
                }
            }

            // Optional Public Wrap Landing Page Link (opt-in, revocable)
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = Color.White.copy(alpha = 0.05f),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.12f)),
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "Optional Public Wrap Link",
                        color = Color.White,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "Publish only your redacted cards to a private unguessable link on tunemind.co. Revoke anytime.",
                        color = Color.White.copy(alpha = 0.65f),
                        fontSize = 12.sp,
                    )
                    if (!publicSlug.isNullOrBlank()) {
                        val url = "https://tunemind.co/w/$publicSlug"
                        Text(text = url, color = accentColor, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = {
                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    cm.setPrimaryClip(ClipData.newPlainText("TuneMind Wrap Link", url))
                                    Toast.makeText(context, "Public Wrap link copied", Toast.LENGTH_SHORT).show()
                                },
                                modifier = Modifier.weight(1f),
                            ) {
                                Text("Copy Link", color = Color.White, fontSize = 12.sp)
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
                                Text("Revoke Link", color = Color(0xFFF87171), fontSize = 12.sp)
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
                            Text(if (busy) "Publishing…" else "Create 30-Day Public Link", color = accentColor, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }

            statusText?.let { msg ->
                Text(text = msg, color = accentColor, fontSize = 12.sp)
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun PrivacyToggleRow(
    label: String,
    checked: Boolean,
    accentColor: Color,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text = label, color = Color.White.copy(alpha = 0.85f), fontSize = 13.sp)
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.Black,
                checkedTrackColor = accentColor,
            ),
        )
    }
}
