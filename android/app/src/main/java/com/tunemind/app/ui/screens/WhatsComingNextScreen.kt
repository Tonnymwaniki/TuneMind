package com.tunemind.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BusinessCenter
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tunemind.app.ui.components.SoftGlassCard
import com.tunemind.app.ui.components.StudioFeaturePage
import com.tunemind.app.ui.theme.LocalAdaptiveTheme

private enum class RoadmapStatus(
    val label: String,
    val tint: Color
) {
    IN_REVIEW("IN REVIEW", Color(0xFFF5884F)),
    IN_PROGRESS("IN PROGRESS", Color(0xFF38BDF8)),
    UP_NEXT("UP NEXT", Color(0xFFA78BFA)),
    EXPLORING("EXPLORING", Color(0xFF10B981))
}

private data class RoadmapItem(
    val status: RoadmapStatus,
    val icon: ImageVector,
    val title: String,
    val summary: String,
    val highlights: List<String>
)

private val tuneMindRoadmapItems = listOf(
    RoadmapItem(
        status = RoadmapStatus.IN_REVIEW,
        icon = Icons.Rounded.LibraryMusic,
        title = "Deep Spotify Integration",
        summary = "We are applying for Spotify's extended and business-tier API access to bring tighter, direct Spotify support into TuneMind.",
        highlights = listOf(
            "Direct hands-free playback control without needing an extra tap",
            "Richer Spotify library & listening sync",
            "One-tap Spotify playlist export directly from Voice AI and Research Chat"
        )
    ),
    RoadmapItem(
        status = RoadmapStatus.IN_PROGRESS,
        icon = Icons.Rounded.GraphicEq,
        title = "Faster Voice AI & Accent Tuning",
        summary = "Continuing to sharpen our real-time Voice AI so every conversation feels effortless and instant.",
        highlights = listOf(
            "Faster response turn-taking right after tapping the orb",
            "Stronger African, Kenyan, and multilingual song & artist recognition",
            "Smoother hands-free multi-song DJ transitions"
        )
    ),
    RoadmapItem(
        status = RoadmapStatus.IN_PROGRESS,
        icon = Icons.Rounded.QueueMusic,
        title = "Multi-Player Playlist Sync",
        summary = "Expanding deeper player handoff beyond Spotify across the apps Android listeners use every day.",
        highlights = listOf(
            "Smoother track & playlist handoff for YouTube Music, Boomplay, Audiomack & Apple Music",
            "Smarter fallback when a song is available locally on your phone"
        )
    ),
    RoadmapItem(
        status = RoadmapStatus.UP_NEXT,
        icon = Icons.Rounded.Groups,
        title = "Social Music Circles & Shared Wraps",
        summary = "Bring your closest music friends into TuneMind without turning it into a noisy social feed.",
        highlights = listOf(
            "Compare Musical DNA fingerprints with friends",
            "Share live Weekly & Monthly Wraps and co-build mood playlists"
        )
    ),
    RoadmapItem(
        status = RoadmapStatus.UP_NEXT,
        icon = Icons.Rounded.FavoriteBorder,
        title = "Smarter Listening Health & Vault",
        summary = "More accurate fatigue protection and faster discovery inside your own music library.",
        highlights = listOf(
            "Adaptive Resting Vault rotation reminders when a song is fresh again",
            "Faster indexing and mood tagging for large local phone audio libraries"
        )
    ),
    RoadmapItem(
        status = RoadmapStatus.EXPLORING,
        icon = Icons.Rounded.BusinessCenter,
        title = "TuneMind for Creators & Business",
        summary = "A dedicated business tier we are designing for artists, DJs, curators, and music teams.",
        highlights = listOf(
            "Audience mood intelligence and catalog fatigue insights",
            "Curator playlist tooling and team workspace access"
        )
    )
)

@Composable
fun WhatsComingNextScreen(
    onBack: () -> Unit,
    onOpenFeedback: () -> Unit = {}
) {
    val theme = LocalAdaptiveTheme.current

    StudioFeaturePage(title = "What's coming next", onBack = onBack) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(theme.primaryAccent.copy(alpha = 0.14f))
                    .border(1.dp, theme.primaryAccent.copy(alpha = 0.36f), RoundedCornerShape(999.dp))
                    .padding(horizontal = 12.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.AutoAwesome,
                    contentDescription = null,
                    tint = theme.primaryAccent,
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    text = "TUNEMIND ROADMAP",
                    color = theme.primaryAccent,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.7.sp
                )
            }

            Text(
                text = "Building the future of personal music intelligence",
                color = theme.primaryText,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "Here is what we are actively building, applying for with partners, and exploring for upcoming releases.",
                color = theme.secondaryText,
                fontSize = 14.sp,
                lineHeight = 20.sp
            )
        }

        tuneMindRoadmapItems.forEach { item ->
            RoadmapItemCard(item = item)
        }

        SoftGlassCard(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(16.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Have a feature you want next?",
                    color = theme.primaryText,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Roadmap items are in active development or partner review and are separate from today's Free, Pro, and Ultra plan features. Tell us what matters most to you.",
                    color = theme.secondaryText,
                    fontSize = 12.5.sp,
                    lineHeight = 18.sp
                )
                Button(
                    onClick = onOpenFeedback,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(46.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = theme.primaryAccent,
                        contentColor = Color(0xFF140D0B)
                    )
                ) {
                    Text("Suggest a feature", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))
    }
}

@Composable
private fun RoadmapItemCard(item: RoadmapItem) {
    val theme = LocalAdaptiveTheme.current
    val tint = item.status.tint

    SoftGlassCard(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(15.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(tint.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = item.icon,
                        contentDescription = null,
                        tint = tint,
                        modifier = Modifier.size(18.dp)
                    )
                }

                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(tint.copy(alpha = 0.14f))
                        .border(0.8.dp, tint.copy(alpha = 0.38f), RoundedCornerShape(999.dp))
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = item.status.label,
                        color = tint,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.6.sp
                    )
                }
            }

            Text(
                text = item.title,
                color = theme.primaryText,
                fontSize = 15.5.sp,
                fontWeight = FontWeight.Bold
            )

            Text(
                text = item.summary,
                color = theme.secondaryText,
                fontSize = 13.sp,
                lineHeight = 19.sp
            )

            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                item.highlights.forEach { point ->
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Text("•", color = tint, fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
                        Text(
                            text = point,
                            color = theme.primaryText.copy(alpha = 0.86f),
                            fontSize = 12.5.sp,
                            lineHeight = 18.sp
                        )
                    }
                }
            }
        }
    }
}
