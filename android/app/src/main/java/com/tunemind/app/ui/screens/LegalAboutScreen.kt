package com.tunemind.app.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Policy
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tunemind.app.BuildConfig
import com.tunemind.app.ui.components.MagicalSegmentedTabs
import com.tunemind.app.ui.components.MagicalTabItem
import com.tunemind.app.ui.components.StudioAmbientBackground
import com.tunemind.app.ui.components.StudioHairlineDivider
import com.tunemind.app.ui.theme.LocalAdaptiveTheme

@Composable
fun LegalAboutScreen(
    initialTab: Int = 0,
    onBack: () -> Unit,
    onOpenSupport: (() -> Unit)? = null
) {
    val theme = LocalAdaptiveTheme.current
    val accent = theme.primaryAccent
    var selectedTab by remember(initialTab) { mutableStateOf(initialTab.coerceIn(0, 2)) }

    StudioAmbientBackground {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                IconButton(onClick = onBack) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Back",
                        tint = theme.primaryText
                    )
                }
                Text(
                    text = "Privacy, Terms & About",
                    fontSize = 21.sp,
                    fontWeight = FontWeight.Bold,
                    color = theme.primaryText
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            MagicalSegmentedTabs(
                tabs = listOf(
                    MagicalTabItem("Privacy", accent),
                    MagicalTabItem("Terms", accent),
                    MagicalTabItem("About", accent)
                ),
                selectedIndex = selectedTab,
                onSelectTab = { selectedTab = it }
            )

            Spacer(modifier = Modifier.height(18.dp))

            when (selectedTab) {
                0 -> {
                    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(Icons.Rounded.Policy, contentDescription = null, tint = accent)
                            Column {
                                Text(
                                    text = "TuneMind Privacy Policy",
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = theme.primaryText
                                )
                                Text(
                                    text = "Updated December 2026 · tunemind.co/privacy",
                                    fontSize = 12.sp,
                                    color = theme.secondaryText
                                )
                            }
                        }
                        StudioHairlineDivider()
                        LegalParagraph(
                            title = "1. Data We Collect",
                            body = "TuneMind collects only what is needed to power your personal music intelligence: account email and display name (via Google Sign-In or email), observed song metadata and play counts, Fresh/Resting vault states, TuneMind playlists, and basic app diagnostics. TuneMind never sells your data."
                        )
                        LegalParagraph(
                            title = "2. Local-First Listening Observations",
                            body = "Your listening history, Sunday/Monthly/Yearly Wraps, Musical DNA, and Listening Health diagnostics are stored locally on your device first (Android Room) and synced securely to your account when signed in. Turning on Private Session pauses tracking immediately."
                        )
                        LegalParagraph(
                            title = "3. AI Processing (Pro & Ultra)",
                            body = "When you use For You AI Drops, Music Research Chat, or Live Voice, compact taste summaries and your prompts are processed via Google Gemini API to generate recommendations and answers. Raw listening logs are never shared publicly."
                        )
                        LegalParagraph(
                            title = "4. Universal Music Links & Musical Compatibility",
                            body = "Public Universal Music Links contain only song metadata and verified platform links — never your listening history or account identity. Musical Compatibility invites require explicit consent from both users, compare derived summaries only, and can be withdrawn or deleted at any time."
                        )
                        LegalParagraph(
                            title = "5. Device Permissions",
                            body = "• Music Detection (Notification Listener): Reads currently playing track metadata across installed music players (Spotify, YouTube Music, Boomplay, Audiomack, Apple Music, and local phone audio).\n• Microphone: Activated strictly while a Voice Companion session is open.\n• Local Audio Storage (Optional): Allows TuneMind's built-in player to find and play audio files saved on your phone."
                        )
                        LegalParagraph(
                            title = "6. Third-Party Services",
                            body = "TuneMind uses Supabase (authentication and encrypted cloud storage), Google Gemini API (AI reasoning and live voice), Google Play Billing v8 (subscriptions and Boost packs), Firebase Crashlytics & Analytics (stability), and public music catalog APIs (YouTube Data API, MusicBrainz/iTunes metadata)."
                        )
                        LegalParagraph(
                            title = "7. Your Controls & Permanent Deletion",
                            body = "You can reset local listening data in Settings or permanently delete your account and all cloud records from Profile -> Delete Account."
                        )
                    }
                }
                1 -> {
                    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(Icons.Rounded.VerifiedUser, contentDescription = null, tint = accent)
                            Column {
                                Text(
                                    text = "Terms of Service",
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = theme.primaryText
                                )
                                Text(
                                    text = "TuneMind Personal Music Intelligence",
                                    fontSize = 12.sp,
                                    color = theme.secondaryText
                                )
                            }
                        }
                        StudioHairlineDivider()
                        LegalParagraph(
                            title = "1. What Is Free Forever",
                            body = "TuneMind's core music intelligence — cross-app tracking, Universal Song Cards, Fresh & Resting Vault, Sunday/Monthly/Yearly Wraps, Musical DNA, Daily Updates, Time Machine, Musical Compatibility, Universal Music Links, Home-Screen Widgets, and Listening Health — is free for personal, non-commercial use."
                        )
                        LegalParagraph(
                            title = "2. Pro, Ultra & Boost Top-Ups",
                            body = "Optional paid subscriptions — TuneMind Pro ($4.99/mo or KSh 649) and TuneMind Ultra ($14.99/mo or KSh 1,951), billed via Google Play Billing with no free trial — unlock Autonomous Voice AI, Music Research Chat, and For You Midnight Drops + Wildcards. Optional one-time Boost Top-Up packs add extra AI capacity valid for 90 days. Manage or cancel subscriptions anytime in Google Play Subscriptions."
                        )
                        LegalParagraph(
                            title = "3. Third-Party Music Players & Copyright",
                            body = "TuneMind does not own streaming catalogs, host copyrighted streams, or bypass DRM. Playback handoff uses standard Android intents and authorized APIs; audio rights remain with your chosen music service."
                        )
                        LegalParagraph(
                            title = "4. Safe Listening & Musical DNA Disclaimer",
                            body = "Safe listening headroom estimates are informational heuristics derived from device volume levels, not medical advice. Musical DNA and Freshness % are mathematical models of observed listening behavior, not psychological or neurological diagnoses."
                        )
                        LegalParagraph(
                            title = "5. Account Termination",
                            body = "You may stop using TuneMind or permanently delete your account and associated cloud data at any time from Profile -> Delete Account."
                        )
                    }
                }
                else -> {
                    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(Icons.Rounded.Info, contentDescription = null, tint = accent)
                            Column {
                                Text(
                                    text = "TuneMind Android",
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = theme.primaryText
                                )
                                Text(
                                    text = "Version ${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})",
                                    fontSize = 12.sp,
                                    color = accent,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                        StudioHairlineDivider()
                        LegalParagraph(
                            title = "Official Developer Contact",
                            body = "TuneMind Labs · Support: support@tunemind.co · Legal: legal@tunemind.co · Web: https://tunemind.co"
                        )
                        LegalParagraph(
                            title = "SDKs & Open-Source Attributions",
                            body = "• Jetpack Compose, AndroidX Room, Credentials & Google ID, Security Crypto (Apache 2.0)\n• OkHttp, Retrofit, Gson & Coil Image Loading (Apache 2.0)\n• Lottie Android & Vosk Offline Engine (Apache 2.0)\n• Firebase Crashlytics & Analytics, Google Play Billing v8\n• Supabase Auth/Postgres/Storage & Google Gemini API"
                        )
                        if (onOpenSupport != null) {
                            Spacer(modifier = Modifier.height(4.dp))
                            StudioHairlineDivider()
                            Button(
                                onClick = onOpenSupport,
                                shape = RoundedCornerShape(28.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = accent,
                                    contentColor = Color(0xFF0D0D0D)
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                            ) {
                                Text("Open Help & Send Feedback", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(28.dp))
        }
    }
}

@Composable
private fun LegalParagraph(title: String, body: String) {
    val theme = LocalAdaptiveTheme.current
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = title,
            fontSize = 14.5.sp,
            fontWeight = FontWeight.SemiBold,
            color = theme.primaryText
        )
        Text(
            text = body,
            fontSize = 13.sp,
            color = theme.secondaryText,
            lineHeight = 19.sp
        )
    }
}
