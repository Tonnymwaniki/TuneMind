package com.tunemind.app.ui.onboarding

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import com.tunemind.app.R
import com.tunemind.app.data.auth.NativeGoogleSignInOutcome
import com.tunemind.app.data.auth.TuneMindAuthSessionManager
import com.tunemind.app.data.auth.TuneMindUserSession
import com.tunemind.app.ui.components.SoftGlassCard
import com.tunemind.app.ui.components.StudioAmbientBackground
import com.tunemind.app.ui.components.StudioFeaturePage
import com.tunemind.app.ui.components.TuneMindSprings
import com.tunemind.app.ui.components.TuneMindStudioLoader
import com.tunemind.app.ui.components.tactilePressScale
import com.tunemind.app.ui.theme.LocalAdaptiveTheme
import com.tunemind.app.util.PermissionUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun OnboardingScreen(
    onComplete: () -> Unit,
    onOpenLegal: (Int) -> Unit = {},
    alwaysShowAuthFirst: Boolean = false,
    isSplashFinished: Boolean = true,
    viewModel: OnboardingViewModel = viewModel()
) {
    val currentStep by viewModel.currentStep.collectAsState()
    val context = LocalContext.current
    val authManager = remember { TuneMindAuthSessionManager.getInstance(context) }
    val session by authManager.sessionFlow.collectAsState()

    var micPermanentlyDenied by remember { mutableStateOf(false) }

    val coroutineScope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                coroutineScope.launch(Dispatchers.IO) {
                    authManager.refreshSessionState()
                    PermissionUtils.kickstartMediaObservation(context)
                }
                if (PermissionUtils.hasMicrophonePermission(context)) {
                    micPermanentlyDenied = false
                }
                viewModel.checkPermissions()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    LaunchedEffect(alwaysShowAuthFirst) {
        viewModel.configureLaunchGate(alwaysShowAuthFirst)
    }

    LaunchedEffect(currentStep, alwaysShowAuthFirst) {
        if (currentStep == OnboardingStep.COMPLETE && viewModel.hasPassedLaunchGate(alwaysShowAuthFirst)) {
            PermissionUtils.kickstartMediaObservation(context)
            onComplete()
        }
    }

    val entranceAlpha by animateFloatAsState(
        targetValue = if (isSplashFinished) 1f else 0f,
        animationSpec = tween(durationMillis = 360),
        label = "onboarding_splash_reveal_alpha"
    )
    val entranceScale by animateFloatAsState(
        targetValue = if (isSplashFinished) 1f else 0.98f,
        animationSpec = tween(durationMillis = 400),
        label = "onboarding_splash_reveal_scale"
    )

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
        onResult = { granted ->
            if (granted || PermissionUtils.hasMicrophonePermission(context)) {
                micPermanentlyDenied = false
            } else if (PermissionUtils.isRuntimePermissionPermanentlyDeniedAfterResult(
                    context = context,
                    permission = Manifest.permission.RECORD_AUDIO,
                    granted = false
                )
            ) {
                micPermanentlyDenied = true
            }
            viewModel.checkPermissions()
        }
    )

    val settingsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
        onResult = {
            if (PermissionUtils.hasMicrophonePermission(context)) {
                micPermanentlyDenied = false
            }
            PermissionUtils.kickstartMediaObservation(context)
            viewModel.checkPermissions()
        }
    )

    StudioAmbientBackground {
        AnimatedContent(
            targetState = currentStep,
            modifier = Modifier
                .fillMaxSize()
                .alpha(entranceAlpha)
                .scale(entranceScale),
            transitionSpec = {
                fadeIn(tween(240)) togetherWith fadeOut(tween(180))
            },
            label = "onboarding_step_transition"
        ) { step ->
            when (step) {
                OnboardingStep.WELCOME -> {
                    LaunchedEffect(Unit) {
                        viewModel.onSplashFinishedAutoRoute()
                    }
                }
                OnboardingStep.AUTH_LOGIN -> {
                    AuthLoginStep(
                        session = session,
                        authManager = authManager,
                        onOpenLegal = onOpenLegal,
                        onContinue = { viewModel.proceedFromAuthToPermissions() }
                    )
                }
                OnboardingStep.MICROPHONE -> {
                    PermissionSetupStep(
                        stepIndex = 1,
                        totalSteps = 3,
                        icon = Icons.Rounded.Mic,
                        title = "Allow microphone",
                        description = "Tap the Voice orb inside TuneMind to play songs from your phone, open your chosen music player, or ask about your listening history.",
                        primaryButtonText = if (micPermanentlyDenied) "Open App Settings" else "Allow microphone",
                        helperNote = if (micPermanentlyDenied) {
                            "Microphone access was previously turned off in Android. Open App Settings → Permissions → Microphone → Allow."
                        } else null,
                        onPrimaryClick = {
                            if (micPermanentlyDenied) {
                                runCatching {
                                    settingsLauncher.launch(PermissionUtils.getAppDetailsSettingsIntent(context))
                                }.onFailure {
                                    PermissionUtils.openAppDetailsSettings(context)
                                }
                            } else {
                                runCatching {
                                    micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                }.onFailure {
                                    PermissionUtils.openAppDetailsSettings(context)
                                }
                            }
                        },
                        onSkipClick = { viewModel.skipCurrentPermissionStep() }
                    )
                }
                OnboardingStep.NOTIFICATION -> {
                    PermissionSetupStep(
                        stepIndex = 2,
                        totalSteps = 3,
                        icon = Icons.Rounded.NotificationsActive,
                        title = "Enable music detection",
                        description = "Lets TuneMind observe playback across Spotify, YouTube Music, Boomplay, Audiomack, and local audio players so your history stays unified.",
                        primaryButtonText = "Allow music access",
                        helperNote = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            "If TuneMind is grayed out in Android Settings: open App Info → tap ⋮ (top right) → Allow restricted settings, then come back here."
                        } else null,
                        helperActionText = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            "Toggle grayed out? Open App Info"
                        } else null,
                        onHelperActionClick = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            {
                                runCatching {
                                    settingsLauncher.launch(PermissionUtils.getAppDetailsSettingsIntent(context))
                                }.onFailure {
                                    PermissionUtils.openAppDetailsSettings(context)
                                }
                            }
                        } else null,
                        onPrimaryClick = {
                            runCatching {
                                settingsLauncher.launch(PermissionUtils.getNotificationListenerIntent(context))
                            }.onFailure {
                                PermissionUtils.openNotificationListenerSettings(context)
                            }
                        },
                        onSkipClick = { viewModel.skipCurrentPermissionStep() }
                    )
                }
                OnboardingStep.BATTERY -> {
                    PermissionSetupStep(
                        stepIndex = 3,
                        totalSteps = 3,
                        icon = Icons.Rounded.BatteryChargingFull,
                        title = "Keep sync running",
                        description = "Choose Unrestricted in Battery settings so cross-app playback detection stays accurate even when your screen is off.",
                        primaryButtonText = "Allow background sync",
                        helperActionText = "Open App Battery Settings directly",
                        onHelperActionClick = {
                            runCatching {
                                settingsLauncher.launch(PermissionUtils.getAppDetailsSettingsIntent(context))
                            }.onFailure {
                                PermissionUtils.openAppDetailsSettings(context)
                            }
                        },
                        onPrimaryClick = {
                            runCatching {
                                settingsLauncher.launch(PermissionUtils.getBatteryOptimizationIntent(context))
                            }.onFailure {
                                PermissionUtils.openBatteryOptimizationSettings(context)
                            }
                        },
                        onSkipClick = { viewModel.skipCurrentPermissionStep() }
                    )
                }
                OnboardingStep.COMPLETE -> Unit
            }
        }
    }
}

@Composable
private fun AuthLoginStep(
    session: TuneMindUserSession,
    authManager: TuneMindAuthSessionManager,
    onOpenLegal: (Int) -> Unit = {},
    onContinue: () -> Unit
) {
    val theme = LocalAdaptiveTheme.current
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val savedAccounts by authManager.savedAccountsFlow.collectAsState()
    val remoteAuthError by authManager.lastAuthErrorFlow.collectAsState()

    var isSignUpMode by remember { mutableStateOf(false) }
    var ageConfirmed by remember { mutableStateOf(false) }
    var termsConsentChecked by remember { mutableStateOf(false) }
    var emailInput by remember { mutableStateOf("") }
    var passwordInput by remember { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }
    var nameInput by remember { mutableStateOf("") }
    var authError by remember { mutableStateOf<String?>(null) }
    var authInfoNotice by remember { mutableStateOf<String?>(null) }
    var isSubmitting by remember { mutableStateOf(false) }
    var isSwitchingSavedAccount by remember { mutableStateOf(false) }

    var showEmailSheet by remember { mutableStateOf(false) }
    var isNativeGoogleSigningIn by remember { mutableStateOf(false) }
    var awaitingGoogleOAuthCallback by remember { mutableStateOf(false) }
    var googleLaunchStartedAtMs by remember { mutableStateOf(0L) }

    LaunchedEffect(session.lastAuthCompletedAtMs, awaitingGoogleOAuthCallback) {
        if (awaitingGoogleOAuthCallback && session.lastAuthCompletedAtMs > googleLaunchStartedAtMs) {
            awaitingGoogleOAuthCallback = false
            onContinue()
        }
    }

    LaunchedEffect(remoteAuthError) {
        if (!remoteAuthError.isNullOrBlank()) {
            awaitingGoogleOAuthCallback = false
            authError = remoteAuthError
        }
    }

    // Clear the spinner if the user cancels the browser OAuth tab without redirecting back.
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME && awaitingGoogleOAuthCallback) {
                val launchTs = googleLaunchStartedAtMs
                scope.launch {
                    delay(1500L)
                    if (
                        awaitingGoogleOAuthCallback &&
                        authManager.sessionFlow.value.lastAuthCompletedAtMs <= launchTs &&
                        authManager.lastAuthErrorFlow.value.isNullOrBlank()
                    ) {
                        awaitingGoogleOAuthCallback = false
                        authInfoNotice = "Google sign-in didn't finish. You can try again or use email."
                    }
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    fun submitEmailAuth() {
        val cleanEmail = emailInput.trim()
        if (!cleanEmail.contains("@") || !cleanEmail.contains(".")) {
            authError = "Enter a valid email address."
            authInfoNotice = null
            return
        }
        if (passwordInput.length < 6) {
            authError = "Password must be at least 6 characters."
            authInfoNotice = null
            return
        }
        if (isSignUpMode && !ageConfirmed) {
            authError = "Please confirm you are at least 13 years old (16+ where required by law)."
            authInfoNotice = null
            return
        }
        if (isSignUpMode && !termsConsentChecked) {
            authError = "Please agree to the Terms of Use and Privacy Policy to create an account."
            authInfoNotice = null
            return
        }
        authError = null
        authInfoNotice = null
        isSubmitting = true
        focusManager.clearFocus()
        scope.launch {
            val res = authManager.signInOrSignUpWithEmail(
                email = cleanEmail,
                password = passwordInput,
                displayName = nameInput,
                isSignUp = isSignUpMode
            )
            isSubmitting = false
            res.onSuccess {
                showEmailSheet = false
                onContinue()
            }.onFailure { err ->
                val msg = err.message ?: "Could not sign in with email."
                if (msg.contains("Verification email sent", ignoreCase = true)) {
                    authInfoNotice = msg
                    isSignUpMode = false
                } else {
                    authError = msg
                }
            }
        }
    }

    fun submitForgotPassword() {
        val cleanEmail = emailInput.trim()
        if (!cleanEmail.contains("@") || !cleanEmail.contains(".")) {
            authError = "Enter your email address above first so we know where to send the reset link."
            authInfoNotice = null
            return
        }
        authError = null
        authInfoNotice = null
        isSubmitting = true
        scope.launch {
            val res = authManager.sendPasswordResetEmail(cleanEmail)
            isSubmitting = false
            res.onSuccess {
                authInfoNotice = "Password reset link sent to $cleanEmail. Check your inbox."
            }.onFailure { err ->
                authError = err.message ?: "Could not send password reset email."
            }
        }
    }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedTextColor = theme.primaryText,
        unfocusedTextColor = theme.primaryText,
        focusedContainerColor = theme.cardSurface,
        unfocusedContainerColor = theme.cardSurface.copy(alpha = 0.72f),
        focusedBorderColor = theme.primaryAccent,
        unfocusedBorderColor = theme.border,
        focusedLabelColor = theme.primaryAccent,
        unfocusedLabelColor = theme.secondaryText,
        cursorColor = theme.primaryAccent
    )

    Box(modifier = Modifier.fillMaxSize()) {
        // Subtle warm-amber atmospheric glow at the top, matching tunemind.co
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(340.dp)
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            theme.primaryAccent.copy(alpha = 0.11f),
                            Color.Transparent
                        )
                    )
                )
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp),
            verticalArrangement = Arrangement.SpaceBetween,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // ── TOP: Calm Brand Identity & Honest Value Proposition ──
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .size(72.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .background(theme.cardSurface)
                        .border(1.dp, theme.border, RoundedCornerShape(20.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.ic_tunemind_logo),
                        contentDescription = "TuneMind",
                        modifier = Modifier
                            .size(56.dp)
                            .clip(RoundedCornerShape(14.dp)),
                        contentScale = ContentScale.Fit
                    )
                }

                Spacer(modifier = Modifier.height(18.dp))

                Text(
                    text = "TUNEMIND",
                    color = theme.primaryAccent,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 2.6.sp
                )

                Spacer(modifier = Modifier.height(12.dp))

                Text(
                    text = "Music that understands you.",
                    color = theme.primaryText,
                    fontSize = 30.sp,
                    lineHeight = 36.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(12.dp))

                Text(
                    text = "Your listening memory across every player, paired with TuneMind AI.",
                    color = theme.secondaryText,
                    fontSize = 15.sp,
                    lineHeight = 22.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 12.dp)
                )

                Spacer(modifier = Modifier.height(28.dp))

                // Three quiet, honest value points (no fake dashboard cards)
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    horizontalAlignment = Alignment.Start,
                    modifier = Modifier.padding(horizontal = 8.dp)
                ) {
                    WelcomeValueLine("Unified history, stats & Song Cards across players")
                    WelcomeValueLine("Freshness, Resting Vault & personal Wraps")
                    WelcomeValueLine("Optional Voice AI, Research Chat & For You")
                }
            }

            // ── BOTTOM: Thumb-Zone Authentication Actions ──
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .animateContentSize(TuneMindSprings.snappy())
                    .padding(bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                if (savedAccounts.isNotEmpty()) {
                    val primarySaved = savedAccounts.first()
                    val initial = primarySaved.displayName
                        .trim()
                        .firstOrNull()
                        ?.uppercase()
                        ?: primarySaved.email.firstOrNull()?.uppercase()
                        ?: "T"

                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = theme.cardSurface,
                        border = BorderStroke(1.dp, theme.border),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .clickable(enabled = !isSwitchingSavedAccount) {
                                isSwitchingSavedAccount = true
                                scope.launch {
                                    val result = authManager.switchToAccount(primarySaved)
                                    isSwitchingSavedAccount = false
                                    if (result.isSuccess) {
                                        onContinue()
                                    } else {
                                        authError = result.exceptionOrNull()?.message
                                        if (primarySaved.provider == "EMAIL") {
                                            emailInput = primarySaved.email
                                            isSignUpMode = false
                                            showEmailSheet = true
                                        }
                                    }
                                }
                            }
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .background(theme.primaryAccent.copy(alpha = 0.16f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = initial,
                                    color = theme.primaryAccent,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Continue as ${primarySaved.displayName}",
                                    color = theme.primaryText,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${primarySaved.email} · ${if (primarySaved.provider == "GOOGLE") "Google" else "Email"}",
                                    color = theme.secondaryText,
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (isSwitchingSavedAccount) {
                                TuneMindStudioLoader(
                                    color = theme.primaryAccent,
                                    secondaryColor = theme.primaryText,
                                    strokeWidth = 2.dp,
                                    size = 18.dp
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.ChevronRight,
                                    contentDescription = null,
                                    tint = theme.textMuted,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }

                // Primary CTA: Continue with Google
                val googleBtnInteraction = remember { MutableInteractionSource() }
                val googleBusy = isNativeGoogleSigningIn || awaitingGoogleOAuthCallback
                Button(
                    onClick = {
                        if (googleBusy) return@Button
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        authError = null
                        authInfoNotice = null
                        authManager.clearLastAuthError()
                        if (authManager.isSupabaseConfigured()) {
                            scope.launch {
                                isNativeGoogleSigningIn = true
                                val outcome = authManager.signInWithNativeGoogleCredentialManager(context)
                                isNativeGoogleSigningIn = false
                                when (outcome) {
                                    is NativeGoogleSignInOutcome.Success -> onContinue()
                                    is NativeGoogleSignInOutcome.Cancelled -> Unit
                                    is NativeGoogleSignInOutcome.FallbackToBrowser -> {
                                        googleLaunchStartedAtMs = System.currentTimeMillis()
                                        val launched = authManager.launchGoogleLogin(context)
                                        if (launched) {
                                            awaitingGoogleOAuthCallback = true
                                        } else {
                                            authError = "Unable to open Google sign-in. Try again or use email."
                                        }
                                    }
                                    is NativeGoogleSignInOutcome.Failed -> {
                                        authError = outcome.message
                                    }
                                }
                            }
                        } else {
                            authError = "Google sign-in is unavailable. Use email to continue."
                        }
                    },
                    interactionSource = googleBtnInteraction,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                        .tactilePressScale(googleBtnInteraction),
                    shape = RoundedCornerShape(28.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = theme.primaryText,
                        contentColor = Color(0xFF140D0B)
                    )
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        if (googleBusy) {
                            TuneMindStudioLoader(
                                color = Color(0xFF140D0B),
                                secondaryColor = theme.primaryAccent,
                                strokeWidth = 2.dp,
                                size = 18.dp
                            )
                        } else {
                            Image(
                                painter = painterResource(id = R.drawable.ic_google_logo),
                                contentDescription = null,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(
                            text = if (googleBusy) "Signing in with Google…" else "Continue with Google",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                if (awaitingGoogleOAuthCallback) {
                    TextButton(
                        onClick = {
                            awaitingGoogleOAuthCallback = false
                            authInfoNotice = "Tap Continue with Google whenever you're ready to try again."
                        }
                    ) {
                        Text(
                            text = "Cancel browser sign-in",
                            color = theme.primaryAccent,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                // Secondary CTA: Log in with Email
                val emailBtnInteraction = remember { MutableInteractionSource() }
                OutlinedButton(
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        isSignUpMode = false
                        authError = null
                        authInfoNotice = null
                        showEmailSheet = true
                    },
                    interactionSource = emailBtnInteraction,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                        .tactilePressScale(emailBtnInteraction),
                    shape = RoundedCornerShape(28.dp),
                    border = BorderStroke(1.dp, theme.border),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = theme.cardSurface.copy(alpha = 0.72f),
                        contentColor = theme.primaryText
                    )
                ) {
                    Icon(
                        painter = painterResource(id = R.drawable.ic_mail),
                        contentDescription = null,
                        tint = theme.primaryText,
                        modifier = Modifier.size(19.dp)
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        text = "Log in with Email",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                if (!showEmailSheet && !authError.isNullOrBlank()) {
                    AuthStatusBanner(
                        message = authError!!,
                        tint = theme.error
                    )
                }

                if (!showEmailSheet && !authInfoNotice.isNullOrBlank()) {
                    AuthStatusBanner(
                        message = authInfoNotice!!,
                        tint = theme.success
                    )
                }

                // Clear Create Account trigger
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .clickable {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            isSignUpMode = true
                            authError = null
                            authInfoNotice = null
                            showEmailSheet = true
                        }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "New to TuneMind? ",
                        color = theme.secondaryText,
                        fontSize = 14.sp
                    )
                    Text(
                        text = "Create account",
                        color = theme.primaryAccent,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp
                    )
                }

                // Quiet legal footer
                Row(
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(top = 2.dp)
                ) {
                    Text(
                        text = "Terms of Use",
                        color = theme.textMuted,
                        fontSize = 12.sp,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable { onOpenLegal(1) }
                            .padding(horizontal = 6.dp, vertical = 4.dp)
                    )
                    Text(
                        text = "·",
                        color = theme.textMuted.copy(alpha = 0.6f),
                        fontSize = 12.sp
                    )
                    Text(
                        text = "Privacy Policy",
                        color = theme.textMuted,
                        fontSize = 12.sp,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable { onOpenLegal(0) }
                            .padding(horizontal = 6.dp, vertical = 4.dp)
                    )
                }
            }
        }
    }

    // ── FULL-SCREEN EMAIL LOGIN & CREATE ACCOUNT FLOW ──
    if (showEmailSheet) {
        val nameFocusRequester = remember { FocusRequester() }
        val passwordFocusRequester = remember { FocusRequester() }

        StudioFeaturePage(
            title = if (isSignUpMode) "Create account" else "Log in",
            onBack = { showEmailSheet = false },
            scroll = false
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .imePadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp)
                    .padding(top = 4.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // Clean segmented mode toggle (Log in | Create account)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(theme.cardSurface)
                        .border(1.dp, theme.border, RoundedCornerShape(14.dp))
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    AuthModeSegment(
                        label = "Log in",
                        selected = !isSignUpMode,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            if (!isSubmitting) {
                                isSignUpMode = false
                                authError = null
                                authInfoNotice = null
                            }
                        }
                    )
                    AuthModeSegment(
                        label = "Create account",
                        selected = isSignUpMode,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            if (!isSubmitting) {
                                isSignUpMode = true
                                authError = null
                                authInfoNotice = null
                            }
                        }
                    )
                }

                // Editorial left-aligned heading
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = if (isSignUpMode) "Create your account" else "Welcome back",
                        color = theme.primaryText,
                        fontSize = 26.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = if (isSignUpMode) {
                            "Keep your personal music memory, Song Cards, and playlists privately synced."
                        } else {
                            "Sign in with the email linked to your TuneMind account."
                        },
                        color = theme.secondaryText,
                        fontSize = 14.sp,
                        lineHeight = 20.sp
                    )
                }

                OutlinedTextField(
                    value = emailInput,
                    onValueChange = {
                        emailInput = it
                        authError = null
                        authInfoNotice = null
                    },
                    label = { Text("Email address") },
                    placeholder = { Text("you@example.com", color = theme.textMuted) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Email,
                        imeAction = ImeAction.Next
                    ),
                    keyboardActions = KeyboardActions(
                        onNext = {
                            if (isSignUpMode) nameFocusRequester.requestFocus()
                            else passwordFocusRequester.requestFocus()
                        }
                    ),
                    shape = RoundedCornerShape(14.dp),
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth()
                )

                AnimatedVisibility(
                    visible = isSignUpMode,
                    enter = expandVertically() + fadeIn(),
                    exit = shrinkVertically() + fadeOut()
                ) {
                    OutlinedTextField(
                        value = nameInput,
                        onValueChange = { nameInput = it },
                        label = { Text("Display name (optional)") },
                        placeholder = { Text("How TuneMind greets you", color = theme.textMuted) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                        keyboardActions = KeyboardActions(
                            onNext = { passwordFocusRequester.requestFocus() }
                        ),
                        shape = RoundedCornerShape(14.dp),
                        colors = fieldColors,
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(nameFocusRequester)
                    )
                }

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(
                        value = passwordInput,
                        onValueChange = {
                            passwordInput = it
                            authError = null
                            authInfoNotice = null
                        },
                        label = { Text(if (isSignUpMode) "Password" else "Password") },
                        placeholder = {
                            Text(
                                if (isSignUpMode) "At least 6 characters" else "Enter your password",
                                color = theme.textMuted
                            )
                        },
                        singleLine = true,
                        visualTransformation = if (passwordVisible) {
                            VisualTransformation.None
                        } else {
                            PasswordVisualTransformation()
                        },
                        trailingIcon = {
                            IconButton(onClick = { passwordVisible = !passwordVisible }) {
                                Icon(
                                    imageVector = if (passwordVisible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                    contentDescription = if (passwordVisible) "Hide password" else "Show password",
                                    tint = theme.secondaryText
                                )
                            }
                        },
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Password,
                            imeAction = ImeAction.Done
                        ),
                        keyboardActions = KeyboardActions(
                            onDone = { submitEmailAuth() }
                        ),
                        shape = RoundedCornerShape(14.dp),
                        colors = fieldColors,
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(passwordFocusRequester)
                    )

                    if (!isSignUpMode) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End
                        ) {
                            Text(
                                text = "Forgot password?",
                                color = theme.primaryAccent,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable(enabled = !isSubmitting) { submitForgotPassword() }
                                    .padding(horizontal = 6.dp, vertical = 4.dp)
                            )
                        }
                    }
                }

                if (isSignUpMode) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(theme.cardSurface)
                            .border(1.dp, theme.border, RoundedCornerShape(14.dp))
                            .padding(horizontal = 10.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        AuthConsentCheckboxRow(
                            checked = ageConfirmed,
                            onCheckedChange = { ageConfirmed = it },
                            text = "I confirm I am at least 13 years old (or 16+ where required by local law)."
                        )
                        AuthConsentCheckboxRow(
                            checked = termsConsentChecked,
                            onCheckedChange = { termsConsentChecked = it },
                            text = "I agree to TuneMind's Terms of Use and Privacy Policy."
                        )
                        Row(
                            modifier = Modifier.padding(start = 42.dp, top = 2.dp),
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Terms of Use",
                                color = theme.primaryAccent,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable { onOpenLegal(1) }
                                    .padding(horizontal = 4.dp, vertical = 2.dp)
                            )
                            Text(
                                text = "Privacy Policy",
                                color = theme.primaryAccent,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable { onOpenLegal(0) }
                                    .padding(horizontal = 4.dp, vertical = 2.dp)
                            )
                        }
                    }
                }

                if (!authInfoNotice.isNullOrBlank()) {
                    AuthStatusBanner(
                        message = authInfoNotice!!,
                        tint = theme.success
                    )
                }

                if (!authError.isNullOrBlank()) {
                    AuthStatusBanner(
                        message = authError!!,
                        tint = theme.error
                    )
                }

                Button(
                    onClick = { submitEmailAuth() },
                    enabled = !isSubmitting,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = theme.primaryText,
                        contentColor = Color(0xFF140D0B),
                        disabledContainerColor = theme.primaryText.copy(alpha = 0.45f),
                        disabledContentColor = Color(0xFF140D0B)
                    ),
                    shape = RoundedCornerShape(28.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                ) {
                    if (isSubmitting) {
                        TuneMindStudioLoader(
                            color = Color(0xFF140D0B),
                            secondaryColor = theme.primaryAccent,
                            strokeWidth = 2.dp,
                            size = 18.dp
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                    }
                    Text(
                        text = when {
                            isSubmitting -> "Please wait…"
                            isSignUpMode -> "Create account"
                            else -> "Log in"
                        },
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

@Composable
private fun WelcomeValueLine(text: String) {
    val theme = LocalAdaptiveTheme.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(theme.primaryAccent)
        )
        Text(
            text = text,
            color = theme.secondaryText,
            fontSize = 13.5.sp,
            lineHeight = 19.sp
        )
    }
}

@Composable
private fun AuthModeSegment(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val theme = LocalAdaptiveTheme.current
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) theme.elevatedSurface else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = if (selected) theme.primaryText else theme.secondaryText,
            fontSize = 13.5.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
        )
    }
}

@Composable
private fun AuthConsentCheckboxRow(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    text: String
) {
    val theme = LocalAdaptiveTheme.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 2.dp, horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Checkbox(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = CheckboxDefaults.colors(
                checkedColor = theme.primaryAccent,
                uncheckedColor = theme.textMuted,
                checkmarkColor = Color(0xFF140D0B)
            )
        )
        Text(
            text = text,
            color = theme.secondaryText,
            fontSize = 12.5.sp,
            lineHeight = 18.sp,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun AuthStatusBanner(
    message: String,
    tint: Color
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(tint.copy(alpha = 0.12f))
            .border(1.dp, tint.copy(alpha = 0.34f), RoundedCornerShape(12.dp))
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = message,
            color = tint,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            lineHeight = 18.sp
        )
    }
}

@Composable
private fun PermissionSetupStep(
    stepIndex: Int,
    totalSteps: Int,
    icon: ImageVector,
    title: String,
    description: String,
    primaryButtonText: String,
    helperNote: String? = null,
    helperActionText: String? = null,
    onHelperActionClick: (() -> Unit)? = null,
    onPrimaryClick: () -> Unit,
    onSkipClick: () -> Unit
) {
    val theme = LocalAdaptiveTheme.current
    val haptics = LocalHapticFeedback.current
    val primaryInteraction = remember { MutableInteractionSource() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 24.dp, vertical = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        // Minimal top progress bar + quiet top-right Skip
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
                    text = "Step $stepIndex of $totalSteps",
                    color = theme.secondaryText,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium
                )
                Text(
                    text = "Skip",
                    color = theme.textMuted,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSkipClick()
                        }
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                for (i in 1..totalSteps) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(3.5.dp)
                            .clip(CircleShape)
                            .background(
                                if (i <= stepIndex) theme.primaryAccent else theme.border
                            )
                    )
                }
            }
        }

        // Focused permission card using Deep Obsidian Amber tokens
        SoftGlassCard(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 24.dp, vertical = 30.dp)
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .size(64.dp)
                        .clip(CircleShape)
                        .background(theme.primaryAccent.copy(alpha = 0.14f))
                        .border(1.dp, theme.primaryAccent.copy(alpha = 0.34f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = theme.primaryAccent,
                        modifier = Modifier.size(28.dp)
                    )
                }
                Spacer(modifier = Modifier.height(22.dp))
                Text(
                    text = title,
                    color = theme.primaryText,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = description,
                    color = theme.secondaryText,
                    fontSize = 14.5.sp,
                    textAlign = TextAlign.Center,
                    lineHeight = 21.sp
                )
                if (!helperNote.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(16.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(theme.secondaryBackground.copy(alpha = 0.85f))
                            .border(1.dp, theme.border, RoundedCornerShape(12.dp))
                            .padding(horizontal = 12.dp, vertical = 10.dp)
                    ) {
                        Text(
                            text = helperNote,
                            color = theme.secondaryText,
                            fontSize = 12.5.sp,
                            lineHeight = 18.sp,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }

        // Bottom-pinned primary action + optional helper
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .animateContentSize(TuneMindSprings.snappy()),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Button(
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    onPrimaryClick()
                },
                interactionSource = primaryInteraction,
                colors = ButtonDefaults.buttonColors(
                    containerColor = theme.primaryText,
                    contentColor = Color(0xFF140D0B)
                ),
                shape = RoundedCornerShape(28.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .tactilePressScale(primaryInteraction)
            ) {
                Text(
                    text = primaryButtonText,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold
                )
            }

            if (!helperActionText.isNullOrBlank() && onHelperActionClick != null) {
                TextButton(onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onHelperActionClick()
                }) {
                    Text(
                        text = helperActionText,
                        color = theme.primaryAccent,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            } else {
                Spacer(modifier = Modifier.height(8.dp))
            }
        }
    }
}
