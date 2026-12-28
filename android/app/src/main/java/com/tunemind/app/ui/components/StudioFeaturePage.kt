package com.tunemind.app.ui.components

import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.view.ViewGroup
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import com.tunemind.app.ui.theme.LocalAdaptiveTheme

// Some Android window managers inset a dialog above the gesture area or keyboard.
// Paint the parent too, including when one feature opens another full-screen window.
private val LocalCovers = staticCompositionLocalOf<MutableList<State<Color>>?> { null }

@Composable
internal fun StudioWindowHost(modifier: Modifier, content: @Composable BoxScope.() -> Unit) {
    val covers = remember { mutableStateListOf<State<Color>>() }
    CompositionLocalProvider(LocalCovers provides covers) {
        Box(modifier) {
            content()
            covers.lastOrNull()?.let { Box(Modifier.matchParentSize().background(it.value)) }
        }
    }
}

@Composable
internal fun hasStudioWindow() = LocalCovers.current?.isNotEmpty() == true

/**
 * True edge-to-edge full-screen feature window for Sunday Wrap, Listening Studio, and Listening Health.
 * Configures the Android dialog window to cover the entire physical screen with an opaque background
 * so underlying screens (such as Stats) never peek through at the bottom navigation bar.
 */
@Composable
fun StudioFeatureWindow(onBack: () -> Unit, content: @Composable BoxScope.() -> Unit) {
    val theme = LocalAdaptiveTheme.current
    val background = theme.primaryBackground.copy(alpha = 1f)
    val opaqueBgArgb = background.toArgb()
    val parent = LocalCovers.current
    val cover = rememberUpdatedState(background)
    DisposableEffect(parent) {
        parent?.add(cover)
        onDispose { parent?.remove(cover) }
    }
    Dialog(
        onDismissRequest = onBack,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnClickOutside = false,
            decorFitsSystemWindows = false
        )
    ) {
        val dialogWindow = (LocalView.current.parent as? DialogWindowProvider)?.window
        DisposableEffect(dialogWindow, opaqueBgArgb) {
            dialogWindow?.let { win ->
                win.decorView.setPadding(0, 0, 0, 0)
                win.setBackgroundDrawable(ColorDrawable(opaqueBgArgb))
                win.setDimAmount(0f)
                win.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
                win.clearFlags(WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS)
                win.addFlags(
                    WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS or
                        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                )
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    win.attributes = win.attributes.apply {
                        layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                    }
                }
                @Suppress("DEPRECATION")
                win.statusBarColor = android.graphics.Color.TRANSPARENT
                @Suppress("DEPRECATION")
                win.navigationBarColor = opaqueBgArgb
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    win.isNavigationBarContrastEnforced = false
                }
                WindowCompat.setDecorFitsSystemWindows(win, false)
                win.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            }
            onDispose { }
        }
        StudioAmbientBackground(Modifier.fillMaxSize().background(background)) {
            StudioWindowHost(Modifier.fillMaxSize(), content)
        }
    }
}

@Composable
fun StudioFeaturePage(
    title: String,
    onBack: () -> Unit,
    actions: (@Composable RowScope.() -> Unit)? = null,
    scroll: Boolean = true,
    content: @Composable ColumnScope.() -> Unit
) {
    StudioFeatureWindow(onBack) {
        StudioPageContent(title, onBack, actions, scroll, content)
    }
}

@Composable
fun StudioScreenPage(
    title: String,
    onBack: () -> Unit,
    actions: (@Composable RowScope.() -> Unit)? = null,
    scroll: Boolean = true,
    content: @Composable ColumnScope.() -> Unit
) {
    val theme = LocalAdaptiveTheme.current
    val touchBlocker = remember { MutableInteractionSource() }
    BackHandler(onBack = onBack)
    StudioAmbientBackground(
        modifier = Modifier
            .fillMaxSize()
            .background(theme.primaryBackground)
            .clickable(interactionSource = touchBlocker, indication = null) {}
    ) {
        StudioPageContent(title, onBack, actions, scroll, content)
    }
}

@Composable
private fun StudioPageContent(
    title: String,
    onBack: () -> Unit,
    actions: (@Composable RowScope.() -> Unit)?,
    scroll: Boolean,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).imePadding(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        StudioFeatureHeader(title, onBack, actions, Modifier.widthIn(max = 680.dp).fillMaxWidth())
        Column(
            modifier = Modifier.widthIn(max = 680.dp).fillMaxWidth().weight(1f)
                .then(if (scroll) Modifier.verticalScroll(rememberScrollState()) else Modifier)
                .padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            content = content
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StudioActionPage(
    onDismissRequest: () -> Unit,
    title: @Composable () -> Unit,
    text: @Composable () -> Unit,
    confirmButton: @Composable () -> Unit,
    dismissButton: @Composable () -> Unit = {}
) {
    val theme = LocalAdaptiveTheme.current
    StudioFeatureWindow(onDismissRequest) {
        Column(
            Modifier.align(Alignment.TopCenter).widthIn(max = 680.dp).fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing).imePadding()
        ) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onDismissRequest) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = theme.primaryText)
                }
                CompositionLocalProvider(LocalContentColor provides theme.primaryText) {
                    ProvideTextStyle(MaterialTheme.typography.titleLarge) { title() }
                }
            }
            HorizontalDivider(color = theme.border)
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp)) {
                CompositionLocalProvider(LocalContentColor provides theme.primaryText) { text() }
            }
            HorizontalDivider(color = theme.border)
            FlowRow(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.End
            ) {
                dismissButton()
                confirmButton()
            }
        }
    }
}

@Composable
fun StudioFeatureHeader(
    title: String,
    onBack: () -> Unit,
    actions: (@Composable RowScope.() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val theme = LocalAdaptiveTheme.current
    Column(modifier) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 4.dp, end = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = theme.primaryText)
            }
            Text(
                title, Modifier.weight(1f), color = theme.primaryText, style = MaterialTheme.typography.titleLarge,
                maxLines = 1, overflow = TextOverflow.Ellipsis
            )
            actions?.invoke(this)
        }
        HorizontalDivider(color = theme.border)
    }
}

@Composable
fun StudioDestinationRow(
    title: String,
    onClick: () -> Unit,
    subtitle: String? = null,
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null
) {
    val theme = LocalAdaptiveTheme.current
    ListItem(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        headlineContent = { Text(title) },
        supportingContent = subtitle?.let { { Text(it) } },
        leadingContent = icon?.let { { Icon(it, contentDescription = null, tint = theme.primaryAccent) } },
        trailingContent = {
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = theme.secondaryText)
        },
        colors = ListItemDefaults.colors(
            containerColor = Color.Transparent,
            headlineColor = theme.primaryText,
            supportingColor = theme.secondaryText
        )
    )
    HorizontalDivider(color = theme.border)
}
