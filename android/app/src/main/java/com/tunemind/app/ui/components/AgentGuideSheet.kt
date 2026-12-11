package com.tunemind.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tunemind.app.ui.theme.LocalAdaptiveTheme

private data class GuideCategory(
    val title: String,
    val subtitle: String,
    val icon: ImageVector,
    val prompts: List<String>
)

/**
 * Full-screen Voice & Chat Command Guide (replaces the old small purple bottom sheet).
 * Uses a cohesive monochrome + molten-amber layout with tappable live prompts.
 */
@Composable
fun AgentGuideSheet(
    onDismiss: () -> Unit,
    onRunPrompt: (String) -> Unit
) {
    val theme = LocalAdaptiveTheme.current
    val accent = theme.primaryAccent

    val categories = remember {
        listOf(
            GuideCategory(
                title = "Find & Research Songs",
                subtitle = "Identify half-remembered tracks, explore artists, or check chart history",
                icon = Icons.Rounded.GraphicEq,
                prompts = listOf(
                    "Find a song with lyrics about midnight rain",
                    "What are the top songs from 2008 in Kenya?",
                    "Tell me the story behind this artist",
                    "Play something fresh I haven't overplayed"
                )
            ),
            GuideCategory(
                title = "Fresh, Resting & For You",
                subtitle = "Check song freshness, rest overplayed tracks, or explore your daily drops",
                icon = Icons.Rounded.Shield,
                prompts = listOf(
                    "What's in my For You drops today?",
                    "Which songs are getting overplayed this week?",
                    "Move the current track to Resting",
                    "Play a rested song from my Vault"
                )
            ),
            GuideCategory(
                title = "Playlists & Listening Memory",
                subtitle = "Build TuneMind playlists and inspect your personal stats",
                icon = Icons.AutoMirrored.Rounded.QueueMusic,
                prompts = listOf(
                    "Create a late-night chill playlist from my top songs",
                    "Add this song to a new playlist",
                    "How are my listening stats this week?",
                    "How many times have I played this track?"
                )
            ),
            GuideCategory(
                title = "Playback, Volume & Safe Listening",
                subtitle = "Control your active player, volume, sleep timer, and hearing headroom",
                icon = Icons.Rounded.Hearing,
                prompts = listOf(
                    "Set media volume to 65 percent",
                    "Check my safe listening headroom right now",
                    "Set a 20-minute sleep timer",
                    "Pause the music"
                )
            )
        )
    }

    StudioFeaturePage(
        title = "Voice & Chat Guide",
        onBack = onDismiss
    ) {
        Text(
            text = "Tap any prompt below to try it immediately with TuneMind.",
            fontSize = 13.5.sp,
            color = theme.secondaryText,
            lineHeight = 19.sp
        )

        categories.forEachIndexed { idx, cat ->
            if (idx > 0) StudioHairlineDivider()

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(accent.copy(alpha = 0.14f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = cat.icon,
                            contentDescription = null,
                            tint = accent,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = cat.title,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            color = theme.primaryText
                        )
                        Text(
                            text = cat.subtitle,
                            fontSize = 12.5.sp,
                            color = theme.secondaryText
                        )
                    }
                }

                cat.prompts.forEach { prompt ->
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = Color.White.copy(alpha = 0.04f),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.10f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .clickable {
                                onRunPrompt(prompt)
                                onDismiss()
                            }
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "\"$prompt\"",
                                color = theme.primaryText,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Icon(
                                imageVector = Icons.Rounded.Mic,
                                contentDescription = "Run command",
                                tint = accent,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        Button(
            onClick = onDismiss,
            shape = RoundedCornerShape(24.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = accent,
                contentColor = Color(0xFF0D0D0D)
            ),
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
        ) {
            Text("Done", fontSize = 14.sp, fontWeight = FontWeight.Bold)
        }
    }
}
