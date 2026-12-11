package com.tunemind.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tunemind.app.ui.theme.LocalAdaptiveTheme

enum class TuneMindGuideSection(val label: String) {
    SETUP("Setup"),
    PLAYBACK("Music Apps"),
    VOICE("Voice & Chat"),
    VAULT_FRESH("Vault & For You"),
    LIBRARY_CARDS("Wraps & Memory"),
    HEARING_TRIAL("Plans & Safety")
}

private data class AppGuideTopic(
    val section: TuneMindGuideSection,
    val title: String,
    val summary: String,
    val bullets: List<String>,
    val icon: ImageVector,
    val samplePrompts: List<String> = emptyList()
)

/**
 * Full-screen editorial TuneMind Guide.
 * Uses StudioFeaturePage (true edge-to-edge full screen) with a calm monochrome + molten amber
 * hierarchy — zero cramped popups or multi-color card clutter.
 */
@Composable
fun TuneMindGuideSheet(
    initialSection: TuneMindGuideSection? = null,
    onDismiss: () -> Unit,
    onRunPrompt: (String) -> Unit,
    onOpenSettings: () -> Unit = {},
    onReplayWelcomeTour: (() -> Unit)? = null
) {
    val theme = LocalAdaptiveTheme.current
    val accent = theme.primaryAccent
    var selectedSection by remember(initialSection) {
        mutableStateOf(initialSection ?: TuneMindGuideSection.SETUP)
    }

    val topics = remember {
        listOf(
            AppGuideTopic(
                section = TuneMindGuideSection.SETUP,
                title = "Setup & Listening Health",
                summary = "Grant these permissions once so TuneMind captures every play reliably in the background.",
                bullets = listOf(
                    "Music Detection (Notification Access): Automatically observes what plays in Spotify, YouTube Music, Boomplay, Audiomack, Apple Music, and local phone audio.",
                    "Unrestricted Battery: Prevents Android (especially Xiaomi/Redmi, Samsung, Tecno, Infinix) from pausing background play tracking when your screen is off.",
                    "Microphone (Optional): Only activated when you tap the Voice orb or waveform button — never listens in the background.",
                    "Listening Health Centre: Open Settings -> Listening Health anytime to verify observer status, run a live playback test, or reconnect."
                ),
                icon = Icons.Rounded.Tune
            ),
            AppGuideTopic(
                section = TuneMindGuideSection.PLAYBACK,
                title = "Works Across Every Music App",
                summary = "TuneMind sits above your existing music players without forcing you to switch services.",
                bullets = listOf(
                    "Universal Song Cards: Every song you play across any app merges into one clean Song Card showing real play count, freshness, and listening history.",
                    "Universal Music Links: Share any song via a single TuneMind link — friends open it on whichever music platform they prefer, no account needed.",
                    "Built-In Phone Audio Player: Local audio files stored on your phone play directly inside TuneMind with real seek and duration controls.",
                    "Default Player Handoff: Pick your favorite streaming app in Settings (or enable Always Ask) to open full tracks cleanly."
                ),
                icon = Icons.Rounded.PlayArrow
            ),
            AppGuideTopic(
                section = TuneMindGuideSection.VOICE,
                title = "Live Voice & Music Research Chat",
                summary = "Talk music live or chat with Song Detective to track down any song, artist, or connection.",
                bullets = listOf(
                    "Live Voice Companion: Tap the orb on the TuneMind hub or the waveform button inside Chat to speak naturally about music, stats, or playlists.",
                    "Music Research & Song Detective: Describe half-remembered lyrics, a vibe, or an era — TuneMind searches its Music Graph and verified charts to identify exact tracks.",
                    "Playlist Builder: Ask Chat or Voice to build a TuneMind playlist from any mood, era, or set of songs and save it straight to your Library."
                ),
                icon = Icons.Rounded.GraphicEq,
                samplePrompts = listOf(
                    "Play something fresh I haven't heard lately",
                    "How many times have I played this song?",
                    "Build a late-night chill playlist from my history",
                    "Find that 2000s Kenyan classic with the guitar riff"
                )
            ),
            AppGuideTopic(
                section = TuneMindGuideSection.VAULT_FRESH,
                title = "Fresh, Resting Vault & For You",
                summary = "Protect your favorite songs from overplay fatigue and discover 15 tailored picks every midnight.",
                bullets = listOf(
                    "Fresh & Resting (100% Free): Freshness % tracks how heavily you've replayed a song. Overplayed tracks enter Resting on a cooldown timer so they feel fresh again later.",
                    "For You Midnight Drops (Pro & Ultra): Drops 15 unique, never-repeated picks at local midnight across Familiar (5), Balanced (5), and Explore (5).",
                    "48-Hour Wildcards (Pro & Ultra): Every two days at midnight, tap to reveal 2 chart-topping tracks from any year (1960–2025) globally or from your chosen country."
                ),
                icon = Icons.Rounded.Shield,
                samplePrompts = listOf(
                    "Which songs are getting overplayed this week?",
                    "Move this track to Resting",
                    "Play a rested song from my Vault"
                )
            ),
            AppGuideTopic(
                section = TuneMindGuideSection.LIBRARY_CARDS,
                title = "Wraps, Musical DNA & Time Machine",
                summary = "Your personal music intelligence — completely free, every day, every Sunday, every month, and every year.",
                bullets = listOf(
                    "TuneMind Sundays: Every Sunday at midnight, receive a dynamic story Wrap with your top track playing as the soundtrack and 15-second MP4 Video Status export.",
                    "Monthly & Yearly Wraps: Deeper full-screen stories generated at the real end of every calendar month and year.",
                    "Daily Updates & Time Machine: Swipe through live daily listening shifts on Overview, or revisit On This Day, Forgotten Favorites, and Comebacks.",
                    "Musical Compatibility: Create an explicit-consent invite code to mathematically compare your 30-day Musical DNA and shared artists with a friend."
                ),
                icon = Icons.Rounded.AutoAwesome,
                samplePrompts = listOf(
                    "How are my listening stats this week?",
                    "Show my TuneMind playlists"
                )
            ),
            AppGuideTopic(
                section = TuneMindGuideSection.HEARING_TRIAL,
                title = "Free Core, AI Plans & Safe Listening",
                summary = "Personal listening stats and Wraps are free forever. Paid plans fund live AI compute.",
                bullets = listOf(
                    "100% Free Forever: Listening tracking, Universal Song Cards, Fresh & Resting Vault, Sunday/Monthly/Yearly Wraps, Musical DNA, Time Machine, Compatibility, Universal Links, Widgets, and Listening Health.",
                    "TuneMind Pro & Ultra: Both unlock Autonomous Voice AI, Music Research Chat, and For You Midnight Drops + Wildcards. Pro ($4.99 / KSh 649) and Ultra ($14.99 / KSh 1,951) differ only by daily capacity — never intelligence quality.",
                    "90-Day Boost Top-Ups: If you hit a daily AI limit, optional one-time Boost packs add extra chats or voice minutes valid for 90 days.",
                    "Safe Listening Alerts: Estimates listening headroom across headphones and speakers and warns before extended high-volume sessions."
                ),
                icon = Icons.Rounded.VerifiedUser
            )
        )
    }

    val activeTopic = topics.firstOrNull { it.section == selectedSection } ?: topics.first()

    StudioFeaturePage(
        title = "TuneMind Guide",
        onBack = onDismiss
    ) {
        Text(
            text = "Everything TuneMind does — clearly organized, with zero guesswork.",
            color = theme.secondaryText,
            fontSize = 13.5.sp,
            lineHeight = 19.sp
        )

        // Clean single-accent section tabs
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            TuneMindGuideSection.entries.forEach { sec ->
                val active = sec == selectedSection
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = if (active) accent.copy(alpha = 0.18f) else Color.White.copy(alpha = 0.05f),
                    border = BorderStroke(1.dp, if (active) accent.copy(alpha = 0.65f) else Color.White.copy(alpha = 0.10f)),
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .clickable { selectedSection = sec }
                ) {
                    Text(
                        text = sec.label,
                        fontSize = 12.5.sp,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                        color = if (active) accent else theme.primaryText.copy(alpha = 0.78f),
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                    )
                }
            }
        }

        StudioHairlineDivider()

        // Active section detail (editorial open-canvas layout)
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(accent.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = activeTopic.icon,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = activeTopic.title,
                        fontSize = 19.sp,
                        fontWeight = FontWeight.Bold,
                        color = theme.primaryText
                    )
                    Text(
                        text = activeTopic.summary,
                        fontSize = 13.sp,
                        color = theme.secondaryText,
                        lineHeight = 18.sp
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                activeTopic.bullets.forEach { bullet ->
                    val colonIdx = bullet.indexOf(':')
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Box(
                            modifier = Modifier
                                .padding(top = 7.dp)
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(accent)
                        )
                        if (colonIdx > 0) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = bullet.substring(0, colonIdx),
                                    color = theme.primaryText,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = bullet.substring(colonIdx + 1).trim(),
                                    color = theme.secondaryText,
                                    fontSize = 13.sp,
                                    lineHeight = 19.sp
                                )
                            }
                        } else {
                            Text(
                                text = bullet,
                                color = theme.secondaryText,
                                fontSize = 13.sp,
                                lineHeight = 19.sp,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }

            if (activeTopic.samplePrompts.isNotEmpty()) {
                Spacer(modifier = Modifier.height(4.dp))
                StudioHairlineDivider()
                Text(
                    text = "TRY ASKING TUNEMIND",
                    color = accent,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.sp
                )
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    activeTopic.samplePrompts.forEach { prompt ->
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
                                    imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                                    contentDescription = "Try prompt",
                                    tint = accent,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))
        StudioHairlineDivider()

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedButton(
                onClick = {
                    onDismiss()
                    onOpenSettings()
                },
                shape = RoundedCornerShape(24.dp),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f)),
                modifier = Modifier.weight(1f).height(46.dp)
            ) {
                Text("Open Settings", color = theme.primaryText, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
            }
            Button(
                onClick = onDismiss,
                shape = RoundedCornerShape(24.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = accent,
                    contentColor = Color(0xFF0D0D0D)
                ),
                modifier = Modifier.weight(1f).height(46.dp)
            ) {
                Text("Done", fontSize = 13.5.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}
