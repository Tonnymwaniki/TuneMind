package com.tunemind.app.ui.onboarding

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tunemind.app.R
import com.tunemind.app.ui.theme.LocalAdaptiveTheme
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

// Illustrative only. Never read from or inserted into the listening database.
internal data class SampleTrack(val name: String, val spotify: Int, val phone: Int) {
    val total get() = spotify + phone
}
internal val sampleTracks = listOf(
    SampleTrack("Midnight Train", 7, 1),
    SampleTrack("City Lights", 5, 6),
    SampleTrack("Sunday Drive", 1, 8)
)


@Composable
internal fun ListeningStory(
    onFinish: () -> Unit,
    onSolved: () -> Unit,
    privacy: @Composable () -> Unit
) {
    val t = LocalAdaptiveTheme.current
    val pager = rememberPagerState { 3 }
    val scope = rememberCoroutineScope()
    val page = pager.currentPage
    var pick by rememberSaveable { mutableIntStateOf(-1) }
    val best = sampleTracks.maxBy { it.total }
    fun jump(index: Int) {
        if (!pager.isScrollInProgress) scope.launch { pager.animateScrollToPage(index) }
    }
    BackHandler(enabled = page > 0) { jump(page - 1) }
    Column(Modifier.fillMaxSize().systemBarsPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.widthIn(max = 560.dp).fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            if (page > 0) {
                IconButton(onClick = { jump(page - 1) }) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Previous slide", tint = t.primaryText)
                }
            } else {
                Image(painterResource(R.drawable.ic_tunemind_logo), null,
                    Modifier.size(34.dp).clip(RoundedCornerShape(11.dp)))
                Spacer(Modifier.width(10.dp))
            }
            Text("TuneMind", Modifier.weight(1f), color = t.primaryText,
                fontSize = 20.sp, fontWeight = FontWeight.Bold, letterSpacing = (-.6).sp)
            TextButton(onClick = onFinish) {
                Text(if (page == 2) "Sign in" else "Skip", color = t.secondaryText, fontSize = 15.sp)
            }
        }
        HorizontalPager(state = pager, modifier = Modifier.weight(1f).fillMaxWidth()) { index ->
            val offset = abs(pager.currentPage - index + pager.currentPageOffsetFraction).coerceIn(0f, 1f)
            BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                val height = maxHeight
                Column(Modifier.widthIn(max = 560.dp).fillMaxWidth().verticalScroll(rememberScrollState())
                    .heightIn(min = height).graphicsLayer { alpha = 1f - offset * .65f },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.SpaceEvenly) {
                    if (index == 1) {
                        SongChallenge(pick, best, onPick = {
                            if (pick == -1) onSolved()
                            pick = it
                        }, retry = { pick = -1 })
                    } else {
                        val intro = index == 0
                        EmberStage(!intro, Modifier.fillMaxWidth()
                            .height((height * .56f).coerceIn(164.dp, 440.dp)))
                        StoryCopy(
                            if (intro) "MEET  EMBER" else "RESTING  VAULT",
                            if (intro) "What’s your real\nnumber one?" else "Why do favourites\nturn into skips?",
                            if (intro) "Spotify knows what you play there. What about the songs on your phone? TuneMind brings both into one history."
                            else "Some songs just need a break. TuneMind spots heavy repeats and shows you when to try them again."
                        )
                    }
                }
            }
        }
        Column(Modifier.widthIn(max = 560.dp).fillMaxWidth().padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.padding(vertical = 16.dp).semantics { contentDescription = "Slide ${page + 1} of 3" },
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                repeat(3) { n ->
                    val width by animateFloatAsState(if (page == n) 30f else 7f, label = "step")
                    Box(Modifier.width(width.dp).height(7.dp).clip(CircleShape)
                        .background(if (page == n) t.primaryAccent else t.secondaryText.copy(alpha = .3f)))
                }
            }
            Button(onClick = {
                when {
                    page == 2 -> onFinish()
                    page == 1 && pick == -1 -> pick = -2
                    else -> jump(page + 1)
                }
            }, modifier = Modifier.fillMaxWidth().heightIn(min = 60.dp),
                colors = ButtonDefaults.buttonColors(containerColor = t.primaryAccent,
                    contentColor = if (t.primaryAccent.luminance() > .18f) Color.Black else Color.White),
                shape = RoundedCornerShape(20.dp)) {
                Text(when (page) {
                    0 -> "Try the puzzle"
                    1 -> if (pick == -1) "Reveal the answer" else "Continue"
                    else -> "Get started"
                }, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                Spacer(Modifier.width(10.dp))
                Icon(Icons.AutoMirrored.Rounded.ArrowForward, null, Modifier.size(20.dp))
            }
            if (page == 0) privacy()
            else Spacer(Modifier.height(24.dp))
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
internal fun EmberStage(resting: Boolean, modifier: Modifier) {
    val t = LocalAdaptiveTheme.current
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val r = size.minDimension * .47f
            drawCircle(Brush.radialGradient(listOf(t.primaryAccent.copy(alpha = .36f),
                t.primaryAccent.copy(alpha = .10f), Color.Transparent), center, r * 1.32f), r * 1.32f)
            repeat(3) {
                drawCircle(t.primaryAccent.copy(alpha = .18f - .04f * it),
                    r * (.86f + it * .14f), style = Stroke(1.dp.toPx()))
            }
            repeat(18) { n ->
                val angle = 2.4f * n
                val radius = r * (.85f + n % 4 * .09f)
                val p = center + Offset(cos(angle), sin(angle)) * radius
                val ink = t.accentLight.copy(alpha = .4f + (n % 4) * .12f)
                if (n % 4 == 0) {
                    val delta = 5.dp.toPx()
                    drawLine(ink, p - Offset(0f, delta), p + Offset(0f, delta), 1.5.dp.toPx(), StrokeCap.Round)
                    drawLine(ink, p - Offset(delta, 0f), p + Offset(delta, 0f), 1.5.dp.toPx(), StrokeCap.Round)
                } else drawCircle(ink, (1 + n % 2).dp.toPx(), p)
            }
        }
        Image(painterResource(if (resting) R.drawable.onboarding_rest else R.drawable.onboarding_ember),
            if (resting) "Ember asleep on a record" else "Ember holding a record",
            modifier = Modifier.fillMaxSize(if (resting) .87f else .80f))
    }
}

@Composable
private fun StoryCopy(label: String, headline: String, description: String) {
    val t = LocalAdaptiveTheme.current
    Column(Modifier.padding(horizontal = 26.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(label, fontWeight = FontWeight.Bold, color = t.primaryAccent, letterSpacing = 2.sp,
            fontSize = 12.sp, textAlign = TextAlign.Center)
        Text(headline, Modifier.semantics { heading() }, fontSize = 36.sp, lineHeight = 40.sp,
            letterSpacing = (-1.4).sp, fontWeight = FontWeight.ExtraBold,
            color = t.primaryText, textAlign = TextAlign.Center)
        Text(description, fontSize = 16.sp, lineHeight = 23.sp, color = t.secondaryText,
            textAlign = TextAlign.Center, modifier = Modifier.widthIn(max = 370.dp))
    }
}

@Composable
private fun SongChallenge(pick: Int, best: SampleTrack, onPick: (Int) -> Unit, retry: () -> Unit) {
    val t = LocalAdaptiveTheme.current
    val solved = pick != -1
    val correct = sampleTracks.getOrNull(pick) == best
    StoryCopy("SAMPLE PLAYS   /   TWO PLAYERS",
        if (solved) "${best.name} wins!" else "Which song\ndid you play most?",
        when {
            !solved -> "Add the plays from Spotify and your phone. Tap your best guess."
            correct -> "You got it! Five on Spotify and six on your phone make eleven plays."
            else -> "It didn’t lead on either player. Together, its five and six plays put it first."
        })
    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        sampleTracks.forEachIndexed { index, song ->
            val winner = solved && song == best
            val shape = RoundedCornerShape(22.dp)
            val ink = if (winner) t.primaryAccent else t.primaryText
            val accent = listOf(t.primaryAccent, t.accentLight, t.secondaryText)[index]
            Row(Modifier.fillMaxWidth().clip(shape)
                .background(Brush.horizontalGradient(listOf(
                    accent.copy(alpha = if (winner) .28f else .10f), t.cardSurface.copy(alpha = .45f))))
                .border(1.dp, if (winner) ink else t.primaryText.copy(alpha = .12f), shape)
                .then(if (solved) Modifier else Modifier.clickable(role = Role.Button) { onPick(index) })
                .padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                Canvas(Modifier.size(52.dp)) {
                    val r = size.minDimension / 2
                    drawCircle(Brush.linearGradient(listOf(Color.Black, accent.copy(alpha = .55f), Color.Black)), r)
                    repeat(5) { drawCircle(Color.White.copy(alpha = .17f), r * (.55f + it * .10f), style = Stroke(1f)) }
                    drawCircle(accent, r * .40f)
                    drawCircle(Color.Black, r * .09f)
                }
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(song.name, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = ink)
                    Spacer(Modifier.height(4.dp))
                    Text("${song.spotify} Spotify   +   ${song.phone} phone", color = t.secondaryText,
                        fontSize = 14.sp, lineHeight = 19.sp)
                }
                if (solved) Text(song.total.toString(), fontWeight = FontWeight.Bold, fontSize = 24.sp, color = ink)
                else Box(Modifier.size(22.dp).border(1.5.dp, t.secondaryText, CircleShape))
            }
        }
    }
    if (solved) TextButton(onClick = retry) { Text("Try again", color = t.accentLight) }
    else Text("This puzzle uses sample data only.",
        Modifier.padding(horizontal = 24.dp, vertical = 12.dp), fontSize = 13.sp,
        color = t.secondaryText, textAlign = TextAlign.Center)
}
