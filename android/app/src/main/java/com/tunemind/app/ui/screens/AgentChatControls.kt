package com.tunemind.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tunemind.app.ui.theme.LocalAdaptiveTheme

@Composable
internal fun ChatActionIcon(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    tint: Color = LocalAdaptiveTheme.current.secondaryText
) {
    IconButton(onClick = onClick, enabled = enabled, modifier = modifier.size(48.dp)) {
        Icon(icon, label, tint = if (enabled) tint else tint.copy(alpha = 0.45f), modifier = Modifier.size(19.dp))
    }
}

@Composable
internal fun ChatActionsMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    content: @Composable ColumnScope.() -> Unit
) {
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        containerColor = LocalAdaptiveTheme.current.elevatedSurface,
        content = content
    )
}

@Composable
internal fun ChatMenuItem(label: String, enabled: Boolean = true, onClick: () -> Unit) {
    val colors = LocalAdaptiveTheme.current
    DropdownMenuItem(
        text = { Text(label, color = if (enabled) colors.primaryText else colors.textMuted) },
        enabled = enabled,
        onClick = onClick
    )
}

@Composable
internal fun AgentChatComposer(
    draft: String,
    onDraftChange: (String) -> Unit,
    prompt: String,
    mode: String,
    onModeChange: ((String) -> Unit)?,
    onVoice: () -> Unit,
    busy: Boolean,
    onSend: () -> Unit,
    onStop: (() -> Unit)?
) {
    val colors = LocalAdaptiveTheme.current
    val modes = mapOf("auto" to "Auto", "lyrics" to "Lyrics · Song Detective", "find" to "Find", "explore" to "Explore", "time" to "Time", "personal" to "My life")
    var menuOpen by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(24.dp)
    val sendEnabled = !busy && draft.isNotBlank()
    Row(
        modifier = Modifier
            .padding(horizontal = 14.dp, vertical = 6.dp)
            .widthIn(max = 720.dp)
            .fillMaxWidth()
            .background(colors.elevatedSurface, shape)
            .border(1.dp, colors.border.copy(alpha = 0.48f), shape)
            .padding(4.dp),
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Box {
            ChatActionIcon(Icons.Rounded.Tune, "Chat options, ${modes[mode] ?: "Auto"}", { menuOpen = true }, enabled = !busy)
            ChatActionsMenu(menuOpen, { menuOpen = false }) {
                if (onModeChange != null) {
                    modes.forEach { (key, label) ->
                        ChatMenuItem(if (key == mode) "$label ✓" else label, enabled = !busy) {
                            menuOpen = false
                            onModeChange(key)
                        }
                    }
                }
                ChatMenuItem("Open Voice", enabled = !busy) {
                    menuOpen = false
                    onVoice()
                }
            }
        }
        BasicTextField(
            value = draft,
            onValueChange = onDraftChange,
            modifier = Modifier.weight(1f).semantics { contentDescription = "Message TuneMind" },
            textStyle = TextStyle(color = colors.primaryText, fontSize = 16.sp, lineHeight = 22.sp),
            cursorBrush = SolidColor(colors.primaryAccent),
            maxLines = 5,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Default),
            decorationBox = { field ->
                Box(Modifier.heightIn(min = 48.dp).padding(vertical = 13.dp), contentAlignment = Alignment.CenterStart) {
                    if (draft.isEmpty()) Text(prompt, color = colors.secondaryText, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    field()
                }
            }
        )
        val accent = colors.primaryAccent
        val showVoicePrimary = onStop == null && draft.isBlank()
        val active = onStop != null || sendEnabled || (showVoicePrimary && !busy)
        ChatActionIcon(
            icon = when {
                onStop != null -> Icons.Rounded.Stop
                showVoicePrimary -> Icons.Rounded.GraphicEq
                else -> Icons.Rounded.ArrowUpward
            },
            label = when {
                onStop != null -> "Stop response"
                showVoicePrimary -> "Start Voice Companion"
                else -> "Send message"
            },
            onClick = when {
                onStop != null -> onStop
                showVoicePrimary -> onVoice
                else -> onSend
            },
            enabled = active,
            tint = if (active) adaptiveOnAccentColor(accent) else colors.secondaryText,
            modifier = Modifier.background(if (active) accent else colors.cardSurface, CircleShape)
        )
    }
}
