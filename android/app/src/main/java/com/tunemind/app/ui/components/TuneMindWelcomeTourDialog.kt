package com.tunemind.app.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tunemind.app.ui.theme.LocalAdaptiveTheme
import kotlinx.coroutines.launch

private data class WelcomeTourSlide(
    val title: String,
    val body: String,
    val note: String,
    val icon: ImageVector
)

/**
 * Full-screen Adaptive-Theme-aligned welcome walkthrough shown once after setup.
 * Strictly monochrome + single adaptive accent, zero nested cards or dialog bleed-through.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TuneMindWelcomeTourDialog(
    onFinish: () -> Unit,
    onOpenFullGuide: () -> Unit
) {
    val theme = LocalAdaptiveTheme.current
    val scope = rememberCoroutineScope()
    val touchBlocker = remember { MutableInteractionSource() }

    val slides = remember {
        listOf(
            WelcomeTourSlide(
                title = "Every player, one memory",
                body = "TuneMind observes playback across Spotify, YouTube Music, Boomplay, Audiomack, and local phone audio to build unified Song Cards and real play counts.",
                note = "Tap any song anywhere to view its Song Card and listening history.",
                icon = Icons.Rounded.LibraryMusic
            ),
            WelcomeTourSlide(
                title = "Protect your favorites from burnout",
                body = "Replaying a song too often lowers its Freshness %. TuneMind rests overplayed tracks in your Resting Vault until they feel fresh again.",
                note = "Freshness, Resting Vault, stats, and Wraps stay free forever.",
                icon = Icons.Rounded.Shield
            ),
            WelcomeTourSlide(
                title = "Talk or chat with TuneMind AI",
                body = "Use Autonomous Voice AI to play local phone audio natively inside TuneMind, open tracks in your preferred music player, or ask about your stats and playlists.",
                note = "Voice and Research Chat share live context so every conversation flows seamlessly.",
                icon = Icons.Rounded.GraphicEq
            ),
            WelcomeTourSlide(
                title = "Choose your preferred music player",
                body = "Keep listening in the player you already love. Set your default player in Playback Output so TuneMind always opens tracks where you expect.",
                note = "Open the full TuneMind Guide anytime from Settings.",
                icon = Icons.Rounded.AutoAwesome
            )
        )
    }

    val pagerState = rememberPagerState(pageCount = { slides.size })
    val isLast = pagerState.currentPage == slides.lastIndex

    BackHandler(onBack = onFinish)

    StudioAmbientBackground(
        modifier = Modifier
            .fillMaxSize()
            .background(theme.primaryBackground)
            .clickable(interactionSource = touchBlocker, indication = null) {}
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.SpaceBetween,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Top bar: step counter + quiet Skip + progress bars
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${pagerState.currentPage + 1} of ${slides.size}",
                        color = theme.secondaryText,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = "Skip",
                        color = theme.secondaryText,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(onClick = onFinish)
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    repeat(slides.size) { index ->
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(3.5.dp)
                                .clip(CircleShape)
                                .background(
                                    if (index <= pagerState.currentPage) theme.primaryAccent
                                    else Color.White.copy(alpha = 0.14f)
                                )
                        )
                    }
                }
            }

            // Full-height uncluttered pager
            HorizontalPager(
                state = pagerState,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) { page ->
                val slide = slides[page]
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(64.dp)
                            .clip(CircleShape)
                            .background(theme.cardSurface.copy(alpha = 0.85f))
                            .border(1.dp, Color.White.copy(alpha = 0.12f), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = slide.icon,
                            contentDescription = slide.title,
                            tint = theme.primaryText,
                            modifier = Modifier.size(28.dp)
                        )
                    }

                    Spacer(modifier = Modifier.height(24.dp))

                    Text(
                        text = slide.title,
                        fontSize = 24.sp,
                        lineHeight = 30.sp,
                        fontWeight = FontWeight.Bold,
                        color = theme.primaryText,
                        textAlign = TextAlign.Center
                    )

                    Spacer(modifier = Modifier.height(12.dp))

                    Text(
                        text = slide.body,
                        fontSize = 15.sp,
                        color = theme.secondaryText,
                        lineHeight = 22.sp,
                        textAlign = TextAlign.Center
                    )

                    Spacer(modifier = Modifier.height(18.dp))

                    Text(
                        text = slide.note,
                        fontSize = 13.sp,
                        color = theme.primaryAccent,
                        lineHeight = 19.sp,
                        fontWeight = FontWeight.Medium,
                        textAlign = TextAlign.Center
                    )
                }
            }

            // Bottom navigation buttons
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (pagerState.currentPage > 0) {
                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                pagerState.animateScrollToPage(pagerState.currentPage - 1)
                            }
                        },
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
                        modifier = Modifier.height(52.dp)
                    ) {
                        Text("Back", color = theme.primaryText, fontSize = 14.5.sp)
                    }
                } else {
                    TextButton(
                        onClick = {
                            onFinish()
                            onOpenFullGuide()
                        },
                        modifier = Modifier.height(52.dp)
                    ) {
                        Text("Full guide", color = theme.secondaryText, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    }
                }

                Button(
                    onClick = {
                        if (isLast) {
                            onFinish()
                        } else {
                            scope.launch {
                                pagerState.animateScrollToPage(pagerState.currentPage + 1)
                            }
                        }
                    },
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFFFAFAFA),
                        contentColor = Color(0xFF0B0B0F)
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .height(52.dp)
                ) {
                    Text(
                        text = if (isLast) "Start exploring" else "Next",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}
