package com.tunemind.app.ui.theme

import android.provider.Settings
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Semantic spacing tokens for consistent layout rhythm across TuneMind screens.
 */
@Immutable
object TuneMindSpacing {
    val xxs: Dp = 4.dp
    val xs: Dp = 8.dp
    val sm: Dp = 12.dp
    val md: Dp = 16.dp
    val lg: Dp = 20.dp
    val xl: Dp = 24.dp
    val xxl: Dp = 32.dp
}

/**
 * Concentric corner-radius tokens and helper to keep nested surfaces aligned:
 * innerRadius = (outerRadius - padding).coerceAtLeast(minRadius)
 */
@Immutable
object TuneMindRadii {
    val xs: Dp = 6.dp
    val sm: Dp = 10.dp
    val md: Dp = 16.dp
    val lg: Dp = 20.dp
    val xl: Dp = 24.dp
    val pill: Dp = 28.dp

    fun concentricInner(outerRadius: Dp, padding: Dp, minRadius: Dp = 6.dp): Dp =
        (outerRadius - padding).coerceAtLeast(minRadius)

    fun concentricInnerShape(outerRadius: Dp, padding: Dp, minRadius: Dp = 6.dp): RoundedCornerShape =
        RoundedCornerShape(concentricInner(outerRadius, padding, minRadius))
}

/**
 * Restrained border and surface elevation tokens.
 * Prefer tonal surface separation over borders on static containers.
 */
@Immutable
object TuneMindBorders {
    val hairline: Dp = 0.5.dp
    val subtle: Dp = 1.dp
    val focused: Dp = 1.5.dp
}

/**
 * Motion timing tokens. Always gate continuous/spring motion with [rememberReducedMotion].
 */
@Immutable
object TuneMindMotion {
    const val durationFastMs: Int = 150
    const val durationMediumMs: Int = 260
    const val durationSlowMs: Int = 420
}

/**
 * Returns true when either the system animator duration scale is 0 or the
 * user enabled reduced motion in TuneMind's adaptive theme preferences.
 */
@Composable
fun rememberReducedMotion(): Boolean {
    val context = LocalContext.current
    val themeReduced = LocalAdaptiveTheme.current.animationDurationMs == 0
    val systemScaleZero = remember(context) {
        try {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f
            ) == 0f
        } catch (_: Throwable) {
            false
        }
    }
    return themeReduced || systemScaleZero
}
