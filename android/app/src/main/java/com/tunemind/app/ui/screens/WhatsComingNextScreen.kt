package com.tunemind.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tunemind.app.ui.components.StudioHairlineDivider
import com.tunemind.app.ui.components.StudioScreenPage
import com.tunemind.app.ui.theme.LocalAdaptiveTheme

private data class RoadmapItem(
    val status: String,
    val activeTrack: Boolean,
    val title: String,
    val summary: String
)

private val tuneMindRoadmapItems = listOf(
    RoadmapItem(
        status = "In review",
        activeTrack = true,
        title = "Deep Spotify integration",
        summary = "Applying for Spotify extended and business-tier API access for direct hands-free playback control, richer library sync, and one-tap Spotify playlist export from Voice and Chat."
    ),
    RoadmapItem(
        status = "In progress",
        activeTrack = true,
        title = "Faster Voice AI & accent tuning",
        summary = "Lower turn latency, stronger African and Kenyan accent & multilingual recognition, and smoother hands-free multi-song DJ sessions."
    ),
    RoadmapItem(
        status = "In progress",
        activeTrack = true,
        title = "Multi-player playlist sync",
        summary = "Deeper track and playlist handoff across YouTube Music, Boomplay, Audiomack, and Apple Music on Android."
    ),
    RoadmapItem(
        status = "Up next",
        activeTrack = false,
        title = "Social Music Circles & shared Wraps",
        summary = "Compare Musical DNA fingerprints with friends, share live Listening Wraps, and co-build mood playlists together."
    ),
    RoadmapItem(
        status = "Up next",
        activeTrack = false,
        title = "Smarter Listening Health & Vault",
        summary = "Adaptive Resting Vault rotation alerts when a song is fresh again, plus faster indexing for large local phone audio libraries."
    ),
    RoadmapItem(
        status = "Exploring",
        activeTrack = false,
        title = "TuneMind for Creators & Business",
        summary = "A dedicated business tier for artists, DJs, curators, and music teams with audience mood intelligence and catalog rotation insights."
    )
)

/**
 * Full-screen open-canvas Roadmap page strictly aligned with LocalAdaptiveTheme.
 * Zero rainbow colors or stacked glass card clutter.
 */
@Composable
fun WhatsComingNextScreen(
    onBack: () -> Unit,
    onOpenFeedback: () -> Unit = {}
) {
    val theme = LocalAdaptiveTheme.current

    StudioScreenPage(title = "What's coming next", onBack = onBack) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = "Upcoming roadmap",
                color = theme.primaryText,
                fontSize = 26.sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "What we are actively building, applying for with partners, and exploring next.",
                color = theme.secondaryText,
                fontSize = 14.5.sp,
                lineHeight = 21.sp
            )
        }

        Column(modifier = Modifier.fillMaxWidth()) {
            StudioHairlineDivider()
            tuneMindRoadmapItems.forEach { item ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 15.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = item.title,
                            color = theme.primaryText,
                            fontSize = 15.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = item.status,
                            color = if (item.activeTrack) theme.primaryAccent else theme.secondaryText,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                    Text(
                        text = item.summary,
                        color = theme.secondaryText,
                        fontSize = 13.sp,
                        lineHeight = 19.sp
                    )
                }
                StudioHairlineDivider()
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                text = "Roadmap items are in active development or partner review and are separate from today's Free, Pro, and Ultra plan features.",
                color = theme.secondaryText,
                fontSize = 12.5.sp,
                lineHeight = 18.sp
            )
            Button(
                onClick = onOpenFeedback,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color(0xFFFAFAFA),
                    contentColor = Color(0xFF0B0B0F)
                )
            ) {
                Text("Suggest a feature", fontWeight = FontWeight.SemiBold, fontSize = 14.5.sp)
            }
        }

        Spacer(modifier = Modifier.height(12.dp))
    }
}
