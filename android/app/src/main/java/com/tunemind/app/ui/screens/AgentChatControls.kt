package com.tunemind.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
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
    onOpenModeDrawer: (() -> Unit)? = null,
    onVoice: () -> Unit,
    busy: Boolean,
    onSend: () -> Unit,
    onStop: (() -> Unit)?
) {
    val colors = LocalAdaptiveTheme.current
    val studioMode = ChatStudioMode.fromKey(mode)
    val shape = RoundedCornerShape(26.dp)
    val sendEnabled = !busy && draft.isNotBlank()
    val accent = colors.primaryAccent
    val showVoicePrimary = onStop == null && draft.isBlank()
    val active = onStop != null || sendEnabled || (showVoicePrimary && !busy)

    Column(
        modifier = Modifier
            .padding(horizontal = 14.dp, vertical = 6.dp)
            .widthIn(max = 720.dp)
            .fillMaxWidth()
            .clip(shape)
            .background(colors.elevatedSurface.copy(alpha = 0.94f))
            .border(
                1.dp,
                if (studioMode != ChatStudioMode.AUTO) accent.copy(alpha = 0.48f) else colors.border.copy(alpha = 0.48f),
                shape
            )
            .padding(horizontal = 6.dp, vertical = 5.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        if (studioMode != ChatStudioMode.AUTO) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .padding(start = 8.dp, top = 3.dp)
                    .clip(CircleShape)
                    .background(accent.copy(alpha = 0.14f))
                    .border(0.75.dp, accent.copy(alpha = 0.42f), CircleShape)
                    .clickable(enabled = !busy && onModeChange != null) {
                        onModeChange?.invoke(ChatStudioMode.AUTO.key)
                    }
                    .padding(horizontal = 9.dp, vertical = 4.dp)
            ) {
                Icon(studioMode.icon, null, tint = accent, modifier = Modifier.size(13.dp))
                Text(
                    text = studioMode.label,
                    color = colors.primaryText,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Icon(Icons.Rounded.Close, "Reset to Auto", tint = colors.secondaryText, modifier = Modifier.size(13.dp))
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(colors.cardSurface.copy(alpha = 0.92f))
                    .border(0.75.dp, colors.border.copy(alpha = 0.42f), CircleShape)
                    .clickable(enabled = !busy && onOpenModeDrawer != null) {
                        onOpenModeDrawer?.invoke()
                    },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = "Open TuneMind modes and tools",
                    tint = if (!busy) accent else colors.secondaryText.copy(alpha = 0.45f),
                    modifier = Modifier.size(21.dp)
                )
            }

            BasicTextField(
                value = draft,
                onValueChange = onDraftChange,
                modifier = Modifier
                    .weight(1f)
                    .semantics { contentDescription = "Message TuneMind" },
                textStyle = TextStyle(color = colors.primaryText, fontSize = 15.5.sp, lineHeight = 22.sp),
                cursorBrush = SolidColor(accent),
                maxLines = 5,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Default),
                decorationBox = { field ->
                    Box(
                        Modifier
                            .heightIn(min = 44.dp)
                            .padding(horizontal = 6.dp, vertical = 11.dp),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        if (draft.isEmpty()) {
                            Text(
                                text = prompt,
                                color = colors.secondaryText,
                                fontSize = 15.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        field()
                    }
                }
            )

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
                modifier = Modifier
                    .size(44.dp)
                    .background(if (active) accent else colors.cardSurface, CircleShape)
            )
        }
    }
}
