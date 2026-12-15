package com.tunemind.app.ui.onboarding

import android.Manifest
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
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
import com.tunemind.app.ui.components.StudioAmbientBackground
import com.tunemind.app.ui.theme.LocalAdaptiveTheme
import com.tunemind.app.util.PermissionUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private enum class AuthSubScreen {
    WELCOME,
    LOG_IN,
    CREATE_ACCOUNT
}

// Neutral dark studio surface tokens layered cleanly over StudioAmbientBackground
private object StudioAuthTokens {
    val PrimaryButtonBg = Color(0xFFFAFAFA)
    val PrimaryButtonText = Color(0xFF0B0B0F)
    val SubtleFieldBorder = Color.White.copy(alpha = 0.14f)
    val FocusedFieldBorder = Color.White.copy(alpha = 0.72f)
    val Placeholder = Color.White.copy(alpha = 0.36f)
    val Divider = Color.White.copy(alpha = 0.12f)
    val ErrorTint = Color(0xFFF87171)
    val SuccessTint = Color(0xFF34D399)
}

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
        animationSpec = tween(durationMillis = 280),
        label = "onboarding_splash_reveal_alpha"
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
                .alpha(entranceAlpha),
            transitionSpec = {
                fadeIn(tween(200)) togetherWith fadeOut(tween(150))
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
                    AuthFlowContainer(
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
                        description = "Tap the Voice button inside TuneMind to play songs from your phone, open your preferred music app, or ask about your listening.",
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
                        description = "Lets TuneMind observe playback across Spotify, YouTube Music, Boomplay, Audiomack, and local players to build your listening history.",
                        primaryButtonText = "Allow music access",
                        helperNote = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            "If TuneMind is grayed out in Android Settings: open App Info → tap ⋮ (top right) → Allow restricted settings, then return here."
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
                        description = "Choose Unrestricted in Battery settings so cross-app music detection stays accurate even when your screen is off.",
                        primaryButtonText = "Allow background sync",
                        helperActionText = "Open App Battery Settings",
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
private fun AuthFlowContainer(
    session: TuneMindUserSession,
    authManager: TuneMindAuthSessionManager,
    onOpenLegal: (Int) -> Unit,
    onContinue: () -> Unit
) {
    val theme = LocalAdaptiveTheme.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val savedAccounts by authManager.savedAccountsFlow.collectAsState()
    val remoteAuthError by authManager.lastAuthErrorFlow.collectAsState()

    var subScreen by remember { mutableStateOf(AuthSubScreen.WELCOME) }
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

    var isNativeGoogleSigningIn by remember { mutableStateOf(false) }
    var awaitingGoogleOAuthCallback by remember { mutableStateOf(false) }
    var googleLaunchStartedAtMs by remember { mutableStateOf(0L) }

    BackHandler(enabled = subScreen != AuthSubScreen.WELCOME) {
        if (!isSubmitting) {
            authError = null
            authInfoNotice = null
            subScreen = AuthSubScreen.WELCOME
        }
    }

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

    val googleBusy = isNativeGoogleSigningIn || awaitingGoogleOAuthCallback

    fun startGoogleSignIn() {
        if (googleBusy || isSubmitting) return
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
    }

    fun submitEmailAuth(isSignUp: Boolean) {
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
        if (isSignUp && !ageConfirmed) {
            authError = "Please confirm you are at least 13 years old (16+ where required by law)."
            authInfoNotice = null
            return
        }
        if (isSignUp && !termsConsentChecked) {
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
                isSignUp = isSignUp
            )
            isSubmitting = false
            res.onSuccess {
                onContinue()
            }.onFailure { err ->
                val msg = err.message ?: "Could not complete request."
                if (msg.contains("Verification email sent", ignoreCase = true)) {
                    authInfoNotice = msg
                    subScreen = AuthSubScreen.LOG_IN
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

    AnimatedContent(
        targetState = subScreen,
        transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(140)) },
        label = "auth_subscreen_transition"
    ) { screen ->
        when (screen) {
            AuthSubScreen.WELCOME -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                        .navigationBarsPadding()
                        .padding(horizontal = 24.dp),
                    verticalArrangement = Arrangement.SpaceBetween,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    // Calm dark studio brand center
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Box(
                            modifier = Modifier
                                .size(68.dp)
                                .clip(RoundedCornerShape(18.dp))
                                .background(theme.cardSurface.copy(alpha = 0.85f))
                                .border(1.dp, StudioAuthTokens.SubtleFieldBorder, RoundedCornerShape(18.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            Image(
                                painter = painterResource(id = R.drawable.ic_tunemind_logo),
                                contentDescription = "TuneMind",
                                modifier = Modifier
                                    .size(54.dp)
                                    .clip(RoundedCornerShape(13.dp)),
                                contentScale = ContentScale.Fit
                            )
                        }

                        Spacer(modifier = Modifier.height(22.dp))

                        Text(
                            text = "TuneMind",
                            color = theme.primaryText,
                            fontSize = 30.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = (-0.4).sp
                        )

                        Spacer(modifier = Modifier.height(8.dp))

                        Text(
                            text = "Your personal listening memory across every music player.",
                            color = theme.secondaryText,
                            fontSize = 15.sp,
                            lineHeight = 22.sp,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(horizontal = 16.dp)
                        )
                    }

                    // Bottom thumb-zone auth actions
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 20.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        if (savedAccounts.isNotEmpty()) {
                            val primarySaved = savedAccounts.first()
                            val hasActiveSession = primarySaved.supabaseAccessToken.isNotBlank() ||
                                primarySaved.supabaseRefreshToken.isNotBlank()
                            val isSavedGoogle = primarySaved.provider.equals("GOOGLE", ignoreCase = true)
                            val initial = primarySaved.displayName
                                .trim()
                                .firstOrNull()
                                ?.uppercase()
                                ?: primarySaved.email.firstOrNull()?.uppercase()
                                ?: "T"

                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = theme.cardSurface.copy(alpha = 0.80f),
                                border = BorderStroke(1.dp, StudioAuthTokens.SubtleFieldBorder),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable(enabled = !isSwitchingSavedAccount && !googleBusy) {
                                        authError = null
                                        authInfoNotice = null
                                        if (!hasActiveSession) {
                                            // Account was explicitly logged out: seamlessly launch its matching sign-in flow.
                                            if (isSavedGoogle) {
                                                startGoogleSignIn()
                                            } else {
                                                emailInput = primarySaved.email
                                                subScreen = AuthSubScreen.LOG_IN
                                            }
                                            return@clickable
                                        }
                                        isSwitchingSavedAccount = true
                                        scope.launch {
                                            val result = authManager.switchToAccount(primarySaved)
                                            isSwitchingSavedAccount = false
                                            if (result.isSuccess) {
                                                onContinue()
                                            } else {
                                                val errMsg = result.exceptionOrNull()?.message.orEmpty()
                                                if (errMsg.contains("connection", ignoreCase = true)) {
                                                    authError = errMsg
                                                } else if (isSavedGoogle) {
                                                    startGoogleSignIn()
                                                } else {
                                                    emailInput = primarySaved.email
                                                    subScreen = AuthSubScreen.LOG_IN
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
                                            .background(theme.primaryAccent.copy(alpha = 0.20f)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = initial,
                                            color = theme.primaryText,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.SemiBold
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
                                            text = "${primarySaved.email} · ${if (isSavedGoogle) "Google" else "Email"}",
                                            color = theme.secondaryText,
                                            fontSize = 12.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    if (isSwitchingSavedAccount) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(18.dp),
                                            strokeWidth = 2.dp,
                                            color = theme.primaryText
                                        )
                                    } else {
                                        Icon(
                                            imageVector = Icons.Rounded.ChevronRight,
                                            contentDescription = null,
                                            tint = theme.secondaryText,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                            }
                        }

                        if (!authError.isNullOrBlank()) {
                            StudioStatusBanner(message = authError!!, isError = true)
                        }
                        if (!authInfoNotice.isNullOrBlank()) {
                            StudioStatusBanner(message = authInfoNotice!!, isError = false)
                        }

                        // Primary CTA: Create account
                        Button(
                            onClick = {
                                authError = null
                                authInfoNotice = null
                                subScreen = AuthSubScreen.CREATE_ACCOUNT
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = StudioAuthTokens.PrimaryButtonBg,
                                contentColor = StudioAuthTokens.PrimaryButtonText
                            )
                        ) {
                            Text(
                                text = "Create account",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }

                        // Secondary CTA: Continue with Google
                        StudioGoogleButton(
                            busy = googleBusy,
                            onClick = { startGoogleSignIn() }
                        )

                        if (awaitingGoogleOAuthCallback) {
                            TextButton(
                                onClick = {
                                    awaitingGoogleOAuthCallback = false
                                    authInfoNotice = "Google sign-in canceled. You can try again anytime."
                                }
                            ) {
                                Text(
                                    text = "Cancel browser sign-in",
                                    color = theme.secondaryText,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }

                        // Clean Log In switch
                        Row(
                            modifier = Modifier
                                .padding(top = 6.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .clickable {
                                    authError = null
                                    authInfoNotice = null
                                    subScreen = AuthSubScreen.LOG_IN
                                }
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Already have an account? ",
                                color = theme.secondaryText,
                                fontSize = 14.sp
                            )
                            Text(
                                text = "Log in",
                                color = theme.primaryText,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }

                        // Subtle legal links
                        Row(
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Terms of Use",
                                color = theme.secondaryText.copy(alpha = 0.72f),
                                fontSize = 12.sp,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable { onOpenLegal(1) }
                                    .padding(horizontal = 6.dp, vertical = 4.dp)
                            )
                            Text(
                                text = "·",
                                color = theme.secondaryText.copy(alpha = 0.45f),
                                fontSize = 12.sp
                            )
                            Text(
                                text = "Privacy Policy",
                                color = theme.secondaryText.copy(alpha = 0.72f),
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

            AuthSubScreen.LOG_IN,
            AuthSubScreen.CREATE_ACCOUNT -> {
                val isSignUp = screen == AuthSubScreen.CREATE_ACCOUNT
                StudioEmailAuthScreen(
                    isSignUp = isSignUp,
                    email = emailInput,
                    onEmailChange = {
                        emailInput = it
                        authError = null
                        authInfoNotice = null
                    },
                    name = nameInput,
                    onNameChange = { nameInput = it },
                    password = passwordInput,
                    onPasswordChange = {
                        passwordInput = it
                        authError = null
                        authInfoNotice = null
                    },
                    passwordVisible = passwordVisible,
                    onTogglePasswordVisible = { passwordVisible = !passwordVisible },
                    ageConfirmed = ageConfirmed,
                    onAgeConfirmedChange = { ageConfirmed = it },
                    termsConsentChecked = termsConsentChecked,
                    onTermsConsentChange = { termsConsentChecked = it },
                    isSubmitting = isSubmitting,
                    googleBusy = googleBusy,
                    errorText = authError,
                    infoText = authInfoNotice,
                    onBack = {
                        if (!isSubmitting) {
                            authError = null
                            authInfoNotice = null
                            subScreen = AuthSubScreen.WELCOME
                        }
                    },
                    onSubmit = { submitEmailAuth(isSignUp) },
                    onGoogleClick = { startGoogleSignIn() },
                    onForgotPassword = { submitForgotPassword() },
                    onOpenLegal = onOpenLegal,
                    onSwitchMode = {
                        if (!isSubmitting) {
                            authError = null
                            authInfoNotice = null
                            subScreen = if (isSignUp) AuthSubScreen.LOG_IN else AuthSubScreen.CREATE_ACCOUNT
                        }
                    }
                )
            }
        }
    }
}

@Composable
private fun StudioEmailAuthScreen(
    isSignUp: Boolean,
    email: String,
    onEmailChange: (String) -> Unit,
    name: String,
    onNameChange: (String) -> Unit,
    password: String,
    onPasswordChange: (String) -> Unit,
    passwordVisible: Boolean,
    onTogglePasswordVisible: () -> Unit,
    ageConfirmed: Boolean,
    onAgeConfirmedChange: (Boolean) -> Unit,
    termsConsentChecked: Boolean,
    onTermsConsentChange: (Boolean) -> Unit,
    isSubmitting: Boolean,
    googleBusy: Boolean,
    errorText: String?,
    infoText: String?,
    onBack: () -> Unit,
    onSubmit: () -> Unit,
    onGoogleClick: () -> Unit,
    onForgotPassword: () -> Unit,
    onOpenLegal: (Int) -> Unit,
    onSwitchMode: () -> Unit
) {
    val theme = LocalAdaptiveTheme.current
    val nameFocusRequester = remember { FocusRequester() }
    val passwordFocusRequester = remember { FocusRequester() }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedTextColor = theme.primaryText,
        unfocusedTextColor = theme.primaryText,
        focusedContainerColor = theme.cardSurface.copy(alpha = 0.85f),
        unfocusedContainerColor = theme.cardSurface.copy(alpha = 0.62f),
        focusedBorderColor = StudioAuthTokens.FocusedFieldBorder,
        unfocusedBorderColor = StudioAuthTokens.SubtleFieldBorder,
        cursorColor = theme.primaryText
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
    ) {
        // Simple native top bar with back arrow
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack, enabled = !isSubmitting) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Back",
                    tint = theme.primaryText
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp)
                .padding(top = 6.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            // Crisp left-aligned title & subtitle
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = if (isSignUp) "Create account" else "Log in",
                    color = theme.primaryText,
                    fontSize = 28.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.4).sp
                )
                Text(
                    text = if (isSignUp) {
                        "Sign up with your email to save your listening history and playlists."
                    } else {
                        "Welcome back. Enter your email and password to continue."
                    },
                    color = theme.secondaryText,
                    fontSize = 14.5.sp,
                    lineHeight = 21.sp
                )
            }

            // Email field
            StudioLabeledField(label = "Email") {
                OutlinedTextField(
                    value = email,
                    onValueChange = onEmailChange,
                    placeholder = { Text("you@example.com", color = StudioAuthTokens.Placeholder) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Email,
                        imeAction = ImeAction.Next
                    ),
                    keyboardActions = KeyboardActions(
                        onNext = {
                            if (isSignUp) nameFocusRequester.requestFocus()
                            else passwordFocusRequester.requestFocus()
                        }
                    ),
                    shape = RoundedCornerShape(10.dp),
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            if (isSignUp) {
                StudioLabeledField(label = "Name (optional)") {
                    OutlinedTextField(
                        value = name,
                        onValueChange = onNameChange,
                        placeholder = { Text("Your name", color = StudioAuthTokens.Placeholder) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                        keyboardActions = KeyboardActions(
                            onNext = { passwordFocusRequester.requestFocus() }
                        ),
                        shape = RoundedCornerShape(10.dp),
                        colors = fieldColors,
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(nameFocusRequester)
                    )
                }
            }

            // Password field
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                StudioLabeledField(label = "Password") {
                    OutlinedTextField(
                        value = password,
                        onValueChange = onPasswordChange,
                        placeholder = {
                            Text(
                                if (isSignUp) "At least 6 characters" else "Enter your password",
                                color = StudioAuthTokens.Placeholder
                            )
                        },
                        singleLine = true,
                        visualTransformation = if (passwordVisible) {
                            VisualTransformation.None
                        } else {
                            PasswordVisualTransformation()
                        },
                        trailingIcon = {
                            IconButton(onClick = onTogglePasswordVisible) {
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
                            onDone = { onSubmit() }
                        ),
                        shape = RoundedCornerShape(10.dp),
                        colors = fieldColors,
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(passwordFocusRequester)
                    )
                }

                if (!isSignUp) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        Text(
                            text = "Forgot password?",
                            color = theme.primaryText,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable(enabled = !isSubmitting) { onForgotPassword() }
                                .padding(horizontal = 4.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            // Clean consent checkboxes directly on studio canvas (no nested box)
            if (isSignUp) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    StudioCheckboxRow(
                        checked = ageConfirmed,
                        onCheckedChange = onAgeConfirmedChange,
                        text = "I confirm I am at least 13 years old (or 16+ where required by local law)."
                    )
                    StudioCheckboxRow(
                        checked = termsConsentChecked,
                        onCheckedChange = onTermsConsentChange,
                        text = "I agree to TuneMind's Terms of Use and Privacy Policy."
                    )
                    Row(
                        modifier = Modifier.padding(start = 42.dp, top = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        Text(
                            text = "Terms of Use",
                            color = theme.primaryText.copy(alpha = 0.88f),
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Medium,
                            textDecoration = TextDecoration.Underline,
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .clickable { onOpenLegal(1) }
                                .padding(vertical = 2.dp)
                        )
                        Text(
                            text = "Privacy Policy",
                            color = theme.primaryText.copy(alpha = 0.88f),
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Medium,
                            textDecoration = TextDecoration.Underline,
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .clickable { onOpenLegal(0) }
                                .padding(vertical = 2.dp)
                        )
                    }
                }
            }

            if (!infoText.isNullOrBlank()) {
                StudioStatusBanner(message = infoText, isError = false)
            }
            if (!errorText.isNullOrBlank()) {
                StudioStatusBanner(message = errorText, isError = true)
            }

            // Primary Submit Button
            Button(
                onClick = onSubmit,
                enabled = !isSubmitting && !googleBusy,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = StudioAuthTokens.PrimaryButtonBg,
                    contentColor = StudioAuthTokens.PrimaryButtonText,
                    disabledContainerColor = StudioAuthTokens.PrimaryButtonBg.copy(alpha = 0.45f),
                    disabledContentColor = StudioAuthTokens.PrimaryButtonText
                )
            ) {
                if (isSubmitting) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = StudioAuthTokens.PrimaryButtonText
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                }
                Text(
                    text = when {
                        isSubmitting -> "Please wait…"
                        isSignUp -> "Create account"
                        else -> "Log in"
                    },
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }

            // Subtle "or" divider + Google option
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                HorizontalDivider(modifier = Modifier.weight(1f), color = StudioAuthTokens.Divider)
                Text(
                    text = "or",
                    color = theme.secondaryText,
                    fontSize = 13.sp
                )
                HorizontalDivider(modifier = Modifier.weight(1f), color = StudioAuthTokens.Divider)
            }

            StudioGoogleButton(
                busy = googleBusy,
                enabled = !isSubmitting,
                onClick = onGoogleClick
            )

            // Bottom mode switch
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (isSignUp) "Already have an account? " else "Don't have an account? ",
                    color = theme.secondaryText,
                    fontSize = 14.sp
                )
                Text(
                    text = if (isSignUp) "Log in" else "Create account",
                    color = theme.primaryText,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable(enabled = !isSubmitting) { onSwitchMode() }
                        .padding(horizontal = 4.dp, vertical = 4.dp)
                )
            }
        }
    }
}

@Composable
private fun StudioLabeledField(
    label: String,
    content: @Composable () -> Unit
) {
    val theme = LocalAdaptiveTheme.current
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = label,
            color = theme.primaryText.copy(alpha = 0.90f),
            fontSize = 13.5.sp,
            fontWeight = FontWeight.Medium
        )
        content()
    }
}

@Composable
private fun StudioGoogleButton(
    busy: Boolean,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val theme = LocalAdaptiveTheme.current
    OutlinedButton(
        onClick = onClick,
        enabled = enabled && !busy,
        modifier = Modifier
            .fillMaxWidth()
            .height(52.dp),
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, StudioAuthTokens.SubtleFieldBorder),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = theme.cardSurface.copy(alpha = 0.72f),
            contentColor = theme.primaryText
        )
    ) {
        if (busy) {
            CircularProgressIndicator(
                modifier = Modifier.size(18.dp),
                strokeWidth = 2.dp,
                color = theme.primaryText
            )
        } else {
            Image(
                painter = painterResource(id = R.drawable.ic_google_logo),
                contentDescription = null,
                modifier = Modifier.size(20.dp)
            )
        }
        Spacer(modifier = Modifier.width(10.dp))
        Text(
            text = if (busy) "Signing in with Google…" else "Continue with Google",
            color = theme.primaryText,
            fontSize = 15.sp,
            fontWeight = FontWeight.Medium
        )
    }
}

@Composable
private fun StudioCheckboxRow(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    text: String
) {
    val theme = LocalAdaptiveTheme.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Checkbox(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = CheckboxDefaults.colors(
                checkedColor = StudioAuthTokens.PrimaryButtonBg,
                uncheckedColor = StudioAuthTokens.SubtleFieldBorder,
                checkmarkColor = StudioAuthTokens.PrimaryButtonText
            )
        )
        Spacer(modifier = Modifier.width(2.dp))
        Text(
            text = text,
            color = theme.secondaryText,
            fontSize = 13.sp,
            lineHeight = 18.sp,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun StudioStatusBanner(
    message: String,
    isError: Boolean
) {
    val tint = if (isError) StudioAuthTokens.ErrorTint else StudioAuthTokens.SuccessTint

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(tint.copy(alpha = 0.12f))
            .border(1.dp, tint.copy(alpha = 0.30f), RoundedCornerShape(10.dp))
            .padding(horizontal = 14.dp, vertical = 11.dp)
    ) {
        Text(
            text = message,
            color = tint,
            fontSize = 13.sp,
            lineHeight = 18.sp,
            fontWeight = FontWeight.Medium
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

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 24.dp, vertical = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        // Minimal step progress + top-right Skip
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
                    color = theme.secondaryText,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { onSkipClick() }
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
                                if (i <= stepIndex) theme.primaryAccent else StudioAuthTokens.Divider
                            )
                    )
                }
            }
        }

        // Clean centered permission explanation on studio backdrop
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .size(64.dp)
                    .clip(CircleShape)
                    .background(theme.cardSurface.copy(alpha = 0.85f))
                    .border(1.dp, StudioAuthTokens.SubtleFieldBorder, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = theme.primaryText,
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
                fontSize = 15.sp,
                textAlign = TextAlign.Center,
                lineHeight = 22.sp
            )
            if (!helperNote.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(18.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(theme.cardSurface.copy(alpha = 0.72f))
                        .border(1.dp, StudioAuthTokens.SubtleFieldBorder, RoundedCornerShape(10.dp))
                        .padding(horizontal = 14.dp, vertical = 12.dp)
                ) {
                    Text(
                        text = helperNote,
                        color = theme.secondaryText,
                        fontSize = 13.sp,
                        lineHeight = 19.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }

        // Bottom primary button + optional helper
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = onPrimaryClick,
                colors = ButtonDefaults.buttonColors(
                    containerColor = StudioAuthTokens.PrimaryButtonBg,
                    contentColor = StudioAuthTokens.PrimaryButtonText
                ),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
            ) {
                Text(
                    text = primaryButtonText,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }

            if (!helperActionText.isNullOrBlank() && onHelperActionClick != null) {
                TextButton(onClick = onHelperActionClick) {
                    Text(
                        text = helperActionText,
                        color = theme.primaryText.copy(alpha = 0.88f),
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            } else {
                Spacer(modifier = Modifier.height(8.dp))
            }
        }
    }
}
