package com.tunemind.app.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tunemind.app.billing.TuneMindBillingManager
import com.tunemind.app.billing.TuneMindTier
import com.tunemind.app.data.local.ChatThreadRecord
import com.tunemind.app.domain.voice.AgentVoiceManager
import com.tunemind.app.domain.voice.ArtistRadarStore
import com.tunemind.app.provider.MusicProviderRegistry
import com.tunemind.app.ui.components.StudioFeaturePage
import com.tunemind.app.ui.components.sereneGlassSurface
import com.tunemind.app.ui.theme.LocalAdaptiveTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Calendar

private data class ThreadDateGroup(
    val label: String,
    val threads: List<ChatThreadRecord>
)

private fun groupThreadsByDate(threads: List<ChatThreadRecord>): List<ThreadDateGroup> {
    if (threads.isEmpty()) return emptyList()
    val now = Calendar.getInstance()
    val startOfToday = (now.clone() as Calendar).apply {
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis
    val startOfYesterday = startOfToday - 86_400_000L
    val startOfWeek = startOfToday - 7L * 86_400_000L

    val today = mutableListOf<ChatThreadRecord>()
    val yesterday = mutableListOf<ChatThreadRecord>()
    val week = mutableListOf<ChatThreadRecord>()
    val older = mutableListOf<ChatThreadRecord>()

    threads.sortedByDescending { it.updatedAtMs }.forEach { thread ->
        when {
            thread.updatedAtMs >= startOfToday -> today.add(thread)
            thread.updatedAtMs >= startOfYesterday -> yesterday.add(thread)
            thread.updatedAtMs >= startOfWeek -> week.add(thread)
            else -> older.add(thread)
        }
    }
    return buildList {
        if (today.isNotEmpty()) add(ThreadDateGroup("Today", today))
        if (yesterday.isNotEmpty()) add(ThreadDateGroup("Yesterday", yesterday))
        if (week.isNotEmpty()) add(ThreadDateGroup("Previous 7 Days", week))
        if (older.isNotEmpty()) add(ThreadDateGroup("Earlier", older))
    }
}

@Composable
internal fun ChatStudioSidebarDrawer(
    savedThreads: List<ChatThreadRecord>,
    chatManager: AgentVoiceManager?,
    accountLabel: String?,
    activeThreadId: String,
    onStartNewChat: () -> Unit,
    onSelectThread: (String) -> Unit,
    onDeleteThread: (String) -> Unit,
    onOpenArtistRadar: () -> Unit,
    onOpenPlaybackOutput: () -> Unit = {},
    onOpenMusicTimeline: () -> Unit,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val colors = LocalAdaptiveTheme.current
    val primaryAccent = colors.primaryAccent
    val actionScope = rememberCoroutineScope()

    val legacy = chatManager?.importableChats?.collectAsState()?.value.orEmpty()
    val status = chatManager?.chatSyncStatus?.collectAsState()?.value.orEmpty()
    val settings = chatManager?.chatPreferences?.collectAsState()?.value
    val radarState by ArtistRadarStore.state.collectAsState()
    val billingState by remember(context) { TuneMindBillingManager.getInstance(context).state }.collectAsState()
    var search by remember { mutableStateOf("") }
    var connectorsExpanded by remember { mutableStateOf(false) }
    val defaultPlayerName = remember(context, connectorsExpanded) {
        val reg = MusicProviderRegistry.getInstance(context)
        val pref = reg.getProvider(reg.getPreferredProviderId())
        com.tunemind.app.ui.components.MusicPlayerUiHelper.shortDisplayName(pref)
    }
    var importing by remember(accountLabel) { mutableStateOf(false) }
    var selected by remember(accountLabel) { mutableStateOf(emptySet<String>()) }
    var deleting by remember { mutableStateOf<ChatThreadRecord?>(null) }
    var renaming by remember { mutableStateOf<ChatThreadRecord?>(null) }
    var titleDraft by remember { mutableStateOf("") }
    var privacyOpen by remember(accountLabel) { mutableStateOf(false) }
    var deleteConfirmation by remember(accountLabel) { mutableStateOf<String?>(null) }
    var exportContent by remember(accountLabel) { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        ArtistRadarStore.load(context)
    }

    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        val data = exportContent
        exportContent = null
        if (uri != null && data != null) actionScope.launch(Dispatchers.IO) {
            runCatching { context.contentResolver.openOutputStream(uri)?.use { it.write(data.toByteArray()) } }
                .onFailure {
                    withContext(Dispatchers.Main) {
                        android.widget.Toast.makeText(context, "Could not save the Chat export.", android.widget.Toast.LENGTH_SHORT).show()
                    }
                }
        }
    }

    val visibleThreads = remember(savedThreads, search) {
        val q = search.trim()
        if (q.isBlank()) savedThreads else savedThreads.filter { it.title.contains(q, ignoreCase = true) }
    }
    val groupedThreads = remember(visibleThreads) { groupThreadsByDate(visibleThreads) }

    if (privacyOpen && accountLabel != null && chatManager != null) {
        StudioFeaturePage("Chat settings & privacy", onBack = { privacyOpen = false }) {
            Text(
                text = "Your chats sync to $accountLabel. TuneMind sends conversation context to its AI provider to generate replies.",
                color = colors.secondaryText,
                fontSize = 13.sp
            )
            if (settings != null) {
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Show live tool telemetry", color = colors.primaryText, fontSize = 14.sp)
                    Switch(
                        checked = settings.showActivity,
                        onCheckedChange = { chatManager.updateChatPreferences(settings.copy(showActivity = it)) }
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Show model source summary", color = colors.primaryText, fontSize = 14.sp)
                    Switch(
                        checked = settings.showSummary,
                        onCheckedChange = { chatManager.updateChatPreferences(settings.copy(showSummary = it)) }
                    )
                }
            }
            if (legacy.isNotEmpty()) {
                TextButton(onClick = {
                    privacyOpen = false
                    selected = legacy.map { it.id }.toSet()
                    importing = true
                }) {
                    Text("Import ${legacy.size} local chat(s)", color = primaryAccent)
                }
            }
            Spacer(Modifier.height(8.dp))
            Button(onClick = {
                chatManager.exportChatHistory {
                    exportContent = it
                    export.launch("tunemind-chat-history.json")
                }
            }) { Text("Export chat history") }
            TextButton(onClick = { privacyOpen = false; deleteConfirmation = "" }) {
                Text("Delete all chat history", color = colors.error)
            }
        }
    }

    deleteConfirmation?.let { typed ->
        com.tunemind.app.ui.components.StudioActionPage(
            onDismissRequest = { deleteConfirmation = null },
            title = { Text("Delete all Chat conversations?") },
            text = {
                Column {
                    Text("This permanently deletes the conversations saved in $accountLabel. Type DELETE to confirm.")
                    OutlinedTextField(typed, { deleteConfirmation = it }, singleLine = true)
                }
            },
            confirmButton = {
                TextButton(enabled = typed == "DELETE", onClick = {
                    deleteConfirmation = null
                    chatManager?.clearAccountChatHistory()
                }) { Text("Delete history") }
            },
            dismissButton = { TextButton(onClick = { deleteConfirmation = null }) { Text("Cancel") } }
        )
    }

    if (importing && accountLabel != null) {
        StudioFeaturePage("Import chats", onBack = { importing = false }) {
            Text("Select conversations to import into $accountLabel.", color = colors.secondaryText)
            Button(enabled = selected.isNotEmpty(), onClick = {
                chatManager?.importChatHistory(selected)
                importing = false
            }) { Text("Import selected (${selected.size})") }
            Column {
                legacy.forEach { thread ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(thread.id in selected, onCheckedChange = { checked ->
                            selected = if (checked) selected + thread.id else selected - thread.id
                        })
                        Text(thread.title, color = colors.primaryText)
                    }
                }
            }
        }
    }

    deleting?.let { thread ->
        com.tunemind.app.ui.components.StudioActionPage(
            onDismissRequest = { deleting = null },
            title = { Text("Delete conversation?") },
            text = { Text(thread.title) },
            confirmButton = {
                TextButton(onClick = { onDeleteThread(thread.id); deleting = null }) {
                    Text("Delete", color = colors.error)
                }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } }
        )
    }

    renaming?.let { thread ->
        com.tunemind.app.ui.components.StudioActionPage(
            onDismissRequest = { renaming = null },
            title = { Text("Rename conversation") },
            text = { OutlinedTextField(titleDraft, { titleDraft = it.take(80) }, singleLine = true) },
            confirmButton = {
                TextButton(enabled = titleDraft.isNotBlank(), onClick = {
                    chatManager?.renameChatThread(thread.id, titleDraft)
                    renaming = null
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { renaming = null }) { Text("Cancel") } }
        )
    }

    ModalDrawerSheet(
        drawerContainerColor = colors.recessedBackground,
        drawerContentColor = colors.primaryText,
        modifier = Modifier
            .widthIn(max = 312.dp)
            .fillMaxHeight()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Top ChatGPT-style Search Pill + Compose button
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .sereneGlassSurface(shape = CircleShape, accentTint = primaryAccent, elevated = false, borderWidth = 0.75.dp)
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Rounded.Search, null, tint = colors.textMuted, modifier = Modifier.size(16.dp))
                    BasicTextField(
                        value = search,
                        onValueChange = { search = it.take(80) },
                        singleLine = true,
                        textStyle = TextStyle(color = colors.primaryText, fontSize = 13.5.sp),
                        cursorBrush = SolidColor(primaryAccent),
                        modifier = Modifier.weight(1f),
                        decorationBox = { inner ->
                            if (search.isEmpty()) {
                                Text("Search chats…", color = colors.textMuted, fontSize = 13.5.sp)
                            }
                            inner()
                        }
                    )
                }
                IconButton(
                    onClick = {
                        onStartNewChat()
                        onClose()
                    },
                    modifier = Modifier
                        .size(38.dp)
                        .sereneGlassSurface(shape = CircleShape, accentTint = primaryAccent, elevated = false, borderWidth = 0.75.dp)
                ) {
                    Icon(Icons.Rounded.Edit, "New chat", tint = primaryAccent, modifier = Modifier.size(18.dp))
                }
            }

            // Compact Studio Hub (ChatGPT-style clean hairline rows — NO boxy cards!)
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                SidebarHubRow(
                    icon = Icons.Rounded.NotificationsActive,
                    title = "Artist Radar",
                    badge = if (radarState.followedArtists.isNotEmpty()) "${radarState.followedArtists.size}" else null,
                    accent = primaryAccent,
                    onClick = {
                        onClose()
                        onOpenArtistRadar()
                    }
                )
                SidebarHubRow(
                    icon = Icons.Rounded.Hub,
                    title = "Music Connectors",
                    badge = defaultPlayerName,
                    trailingIcon = if (connectorsExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    accent = colors.success,
                    onClick = { connectorsExpanded = !connectorsExpanded }
                )
                AnimatedVisibility(visible = connectorsExpanded) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 34.dp, top = 4.dp, bottom = 8.dp, end = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ConnectorStatusRow(defaultPlayerName, "Default", colors.success)
                        Text(
                            text = "Change in Playback Output",
                            color = primaryAccent,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { onOpenPlaybackOutput() }
                                .padding(vertical = 2.dp)
                        )
                        Text(
                            text = "Music Connectors will keep upgrading with deeper controls as TuneMind partners with streaming platforms.",
                            color = colors.textMuted,
                            fontSize = 11.sp,
                            lineHeight = 15.5.sp
                        )
                    }
                }
                SidebarHubRow(
                    icon = Icons.Rounded.History,
                    title = "Music Timeline",
                    accent = colors.secondaryAccent,
                    onClick = {
                        onClose()
                        onOpenMusicTimeline()
                    }
                )
            }

            HorizontalDivider(color = colors.border.copy(alpha = 0.25f))

            if (status.isNotBlank()) {
                Text(status, color = colors.textMuted, fontSize = 11.sp, modifier = Modifier.padding(horizontal = 6.dp))
            }

            // Date-grouped ChatGPT-style conversation list
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                if (groupedThreads.isEmpty()) {
                    item {
                        Text(
                            text = if (search.isBlank()) "Your conversations will appear here." else "No chats matching \"$search\".",
                            color = colors.textMuted,
                            fontSize = 12.5.sp,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 14.dp)
                        )
                    }
                } else {
                    groupedThreads.forEach { group ->
                        item(key = "hdr_${group.label}") {
                            Text(
                                text = group.label,
                                color = colors.textMuted,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(start = 8.dp, top = 10.dp, bottom = 4.dp)
                            )
                        }
                        items(group.threads, key = { it.id }) { thread ->
                            val isActive = thread.id == activeThreadId
                            var itemMenuOpen by remember { mutableStateOf(false) }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(11.dp))
                                    .background(if (isActive) colors.cardSurface.copy(alpha = 0.92f) else Color.Transparent)
                                    .clickable {
                                        onSelectThread(thread.id)
                                        onClose()
                                    }
                                    .padding(start = 10.dp, end = 2.dp, top = 6.dp, bottom = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = thread.title.ifBlank { "Untitled chat" },
                                    color = if (isActive) colors.primaryText else colors.secondaryText,
                                    fontSize = 13.5.sp,
                                    fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Normal,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Box {
                                    IconButton(
                                        onClick = { itemMenuOpen = true },
                                        modifier = Modifier.size(30.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.MoreHoriz,
                                            contentDescription = "Thread actions",
                                            tint = colors.textMuted,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                    ChatActionsMenu(itemMenuOpen, { itemMenuOpen = false }) {
                                        ChatMenuItem("Rename") {
                                            itemMenuOpen = false
                                            titleDraft = thread.title
                                            renaming = thread
                                        }
                                        ChatMenuItem("Delete") {
                                            itemMenuOpen = false
                                            deleting = thread
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            HorizontalDivider(color = colors.border.copy(alpha = 0.25f))

            // Pinned Bottom Account & Settings Footer
            val displayAccount = accountLabel?.takeIf { it.isNotBlank() } ?: "TuneMind Listener"
            val initials = displayAccount.trim().take(1).uppercase()
            val tierLabel = when {
                !billingState.entitlementConfirmed -> "…"
                billingState.hasActiveTrial -> "TRIAL"
                billingState.hasReviewerAccess || (billingState.hasPaidAccess && billingState.tier == TuneMindTier.ULTRA) -> "ULTRA"
                billingState.hasPaidAccess -> "PRO"
                else -> "FREE"
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .clickable(enabled = accountLabel != null && chatManager != null) { privacyOpen = true }
                    .padding(horizontal = 6.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(primaryAccent.copy(alpha = 0.18f))
                        .border(1.dp, primaryAccent.copy(alpha = 0.45f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Text(initials, color = primaryAccent, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = displayAccount,
                        color = colors.primaryText,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = tierLabel,
                        color = primaryAccent,
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 0.8.sp
                    )
                }
                Icon(Icons.Rounded.Settings, "Chat settings", tint = colors.secondaryText, modifier = Modifier.size(18.dp))
            }
        }
    }
}

@Composable
private fun SidebarHubRow(
    icon: ImageVector,
    title: String,
    accent: Color,
    badge: String? = null,
    trailingIcon: ImageVector = Icons.Rounded.ChevronRight,
    onClick: () -> Unit
) {
    val colors = LocalAdaptiveTheme.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(11.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(icon, null, tint = accent, modifier = Modifier.size(18.dp))
        Text(
            text = title,
            color = colors.primaryText,
            fontSize = 13.5.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.weight(1f)
        )
        if (!badge.isNullOrBlank()) {
            Text(
                text = badge,
                color = accent,
                fontSize = 10.5.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.SemiBold
            )
        }
        Icon(trailingIcon, null, tint = colors.textMuted, modifier = Modifier.size(16.dp))
    }
}

@Composable
private fun ConnectorStatusRow(name: String, statusLabel: String, dotColor: Color) {
    val colors = LocalAdaptiveTheme.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(dotColor)
            )
            Text(name, color = colors.secondaryText, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text(statusLabel, color = colors.textMuted, fontSize = 10.5.sp, fontFamily = FontFamily.Monospace)
    }
}
