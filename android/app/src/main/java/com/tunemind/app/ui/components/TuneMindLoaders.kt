package com.tunemind.app.ui.components

import android.app.ActivityManager
import android.content.Context
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tunemind.app.ui.theme.LocalAdaptiveTheme

enum class DevicePerformanceTier {
    BUDGET,   // <= 3.8 GB RAM, low-RAM flag, or <= 4 CPU cores
    STANDARD, // 4–6.5 GB RAM
    FLAGSHIP  // > 6.5 GB RAM & 6+ cores
}

/**
 * Lightweight device capability detector cached once per process so TuneMind never allocates
 * during Compose frames while keeping budget / <4GB phones fast, cool, and lag-free.
 */
object TuneMindDevicePerf {
    @Volatile
    private var cachedTier: DevicePerformanceTier? = null

    fun getTier(context: Context): DevicePerformanceTier {
        cachedTier?.let { return it }
        val tier = runCatching {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
                ?: return@runCatching DevicePerformanceTier.STANDARD
            if (am.isLowRamDevice) return@runCatching DevicePerformanceTier.BUDGET
            val memInfo = ActivityManager.MemoryInfo()
            am.getMemoryInfo(memInfo)
            val cores = Runtime.getRuntime().availableProcessors()
            when {
                memInfo.totalMem in 1L..3_900_000_000L || cores <= 4 -> DevicePerformanceTier.BUDGET
                memInfo.totalMem in 1L..6_800_000_000L -> DevicePerformanceTier.STANDARD
                else -> DevicePerformanceTier.FLAGSHIP
            }
        }.getOrDefault(DevicePerformanceTier.STANDARD)
        cachedTier = tier
        return tier
    }

    fun isLowTierDevice(context: Context): Boolean {
        return getTier(context) == DevicePerformanceTier.BUDGET
    }

    fun isReducedMotionEnabled(context: Context): Boolean {
        return runCatching {
            android.provider.Settings.Global.getFloat(
                context.contentResolver,
                android.provider.Settings.Global.ANIMATOR_DURATION_SCALE,
                1f
            ) == 0f
        }.getOrDefault(false)
    }
}

@Composable
fun rememberIsLowTierDevice(): Boolean {
    val context = LocalContext.current
    return remember(context) { TuneMindDevicePerf.isLowTierDevice(context) }
}

/**
 * Branded TuneMind orbital acoustic loader replacing stock Material spinners across sheets,
 * cards, and buttons with minimal GPU overhead.
 */
@Composable
fun TuneMindStudioLoader(
    modifier: Modifier = Modifier,
    size: Dp = 20.dp,
    color: Color = LocalAdaptiveTheme.current.primaryAccent,
    secondaryColor: Color = LocalAdaptiveTheme.current.secondaryAccent,
    strokeWidth: Dp = 2.2.dp
) {
    val transition = rememberInfiniteTransition(label = "tm_studio_loader")
    val angle by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 900, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "tm_loader_angle"
    )
    val pulse by transition.animateFloat(
        initialValue = 0.45f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 700, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "tm_loader_pulse"
    )

    val sweepBrush = remember(color, secondaryColor) {
        Brush.sweepGradient(
            colors = listOf(
                Color.Transparent,
                secondaryColor.copy(alpha = 0.55f),
                color
            )
        )
    }

    Canvas(modifier = modifier.size(size)) {
        val strokePx = strokeWidth.toPx()
        drawCircle(
            color = color.copy(alpha = 0.16f),
            style = Stroke(width = strokePx)
        )
        rotate(degrees = angle) {
            drawArc(
                brush = sweepBrush,
                startAngle = 0f,
                sweepAngle = 250f,
                useCenter = false,
                style = Stroke(width = strokePx, cap = StrokeCap.Round)
            )
        }
        drawCircle(
            color = color.copy(alpha = 0.72f * pulse),
            radius = (this.size.minDimension * 0.14f).coerceAtLeast(1.5f)
        )
    }
}

/**
 * Smooth dark-glass shimmer skeleton list matching TuneMindTrackCard layout.
 * Shares a single animation driver across all skeleton rows so list loading is zero-jank.
 */
@Composable
fun TuneMindShimmerTrackSkeletonList(
    count: Int = 5,
    accentColor: Color = LocalAdaptiveTheme.current.primaryAccent,
    modifier: Modifier = Modifier
) {
    val isLowTier = rememberIsLowTierDevice()
    val shimmerOffset = if (isLowTier) {
        0.5f
    } else {
        val inf = rememberInfiniteTransition(label = "tm_track_shimmer")
        inf.animateFloat(
            initialValue = -0.4f,
            targetValue = 1.4f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1250, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "tm_shimmer_sweep"
        ).value
    }

    val barBrush = remember(shimmerOffset, accentColor) {
        Brush.linearGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.05f),
                accentColor.copy(alpha = 0.14f),
                Color.White.copy(alpha = 0.05f)
            ),
            start = Offset(shimmerOffset * 600f - 220f, 0f),
            end = Offset(shimmerOffset * 600f + 220f, 120f)
        )
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        repeat(count.coerceIn(1, 10)) { idx ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(barBrush)
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(if (idx % 2 == 0) 0.62f else 0.74f)
                            .height(13.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(barBrush)
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(if (idx % 2 == 0) 0.44f else 0.52f)
                            .height(10.dp)
                            .clip(RoundedCornerShape(5.dp))
                            .background(barBrush)
                    )
                }
                Box(
                    modifier = Modifier
                        .size(46.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(barBrush)
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(0.5.dp)
                    .background(Color.White.copy(alpha = 0.06f))
            )
        }
    }
}

/**
 * Compact dark-glass loading pill with the branded TuneMind orbital loader.
 * Preferred over bare stock CircularProgressIndicator across screens.
 */
@Composable
fun TuneMindInlineLoadingPill(
    label: String = "Loading…",
    modifier: Modifier = Modifier,
    accentColor: Color = LocalAdaptiveTheme.current.primaryAccent
) {
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = Color(0xFF161310).copy(alpha = 0.92f),
        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.24f)),
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            TuneMindStudioLoader(
                size = 16.dp,
                color = accentColor,
                strokeWidth = 2.dp
            )
            Text(
                text = label,
                color = Color(0xFFF3F4F6),
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Medium
            )
        }
    }
}

/**
 * Shimmering card placeholder for hero / insight / For You sections while fetching.
 */
@Composable
fun TuneMindShimmerCardSkeleton(
    height: Dp = 112.dp,
    accentColor: Color = LocalAdaptiveTheme.current.primaryAccent,
    modifier: Modifier = Modifier
) {
    val isLowTier = rememberIsLowTierDevice()
    val shimmerOffset = if (isLowTier) {
        0.5f
    } else {
        val inf = rememberInfiniteTransition(label = "tm_card_shimmer")
        inf.animateFloat(
            initialValue = -0.4f,
            targetValue = 1.4f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1300, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "tm_card_shimmer_sweep"
        ).value
    }

    val brush = remember(shimmerOffset, accentColor) {
        Brush.linearGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.04f),
                accentColor.copy(alpha = 0.12f),
                Color.White.copy(alpha = 0.04f)
            ),
            start = Offset(shimmerOffset * 680f - 240f, 0f),
            end = Offset(shimmerOffset * 680f + 240f, 160f)
        )
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(RoundedCornerShape(18.dp))
            .background(brush)
    )
}

/**
 * Calm, inline empty / offline / error state card matching TuneMind's dark molten-amber aesthetic.
 * Never exposes raw stack traces or loud full-screen red alerts.
 */
@Composable
fun TuneMindInlineStateCard(
    title: String,
    message: String,
    modifier: Modifier = Modifier,
    isOffline: Boolean = false,
    icon: ImageVector? = null,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null
) {
    val theme = LocalAdaptiveTheme.current
    val resolvedIcon = icon ?: if (isOffline) Icons.Rounded.CloudOff else Icons.Rounded.ErrorOutline
    val tint = if (isOffline) Color(0xFFF59E0B) else theme.primaryAccent

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = Color(0xFF171310).copy(alpha = 0.88f),
        border = BorderStroke(1.dp, tint.copy(alpha = 0.22f)),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(tint.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = resolvedIcon,
                    contentDescription = title,
                    tint = tint,
                    modifier = Modifier.size(20.dp)
                )
            }
            Text(
                text = title,
                color = Color(0xFFF8FAFC),
                fontSize = 14.5.sp,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center
            )
            Text(
                text = message,
                color = Color.White.copy(alpha = 0.68f),
                fontSize = 12.5.sp,
                lineHeight = 17.sp,
                textAlign = TextAlign.Center
            )
            if (!actionLabel.isNullOrBlank() && onAction != null) {
                Spacer(modifier = Modifier.height(2.dp))
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = tint.copy(alpha = 0.16f),
                    border = BorderStroke(1.dp, tint.copy(alpha = 0.34f)),
                    modifier = Modifier.clickable(onClick = onAction)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = null,
                            tint = tint,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = actionLabel,
                            color = tint,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}
