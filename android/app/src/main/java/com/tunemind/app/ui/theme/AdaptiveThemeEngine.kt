package com.tunemind.app.ui.theme

import androidx.compose.ui.graphics.Color
import java.util.Calendar

/**
 * Pure, testable Adaptive Theme Engine.
 * Combines Time of Day, Musical Mood, Musical Energy, and Personal Preferences
 * into one coherent AdaptiveThemeState that visibly transforms the app's atmosphere.
 */
object AdaptiveThemeEngine {

    fun resolveTimePeriod(hour: Int, minute: Int = 0): TimePeriod {
        val totalMinutes = hour * 60 + minute
        return when {
            totalMinutes in (6 * 60)..(11 * 60 + 59) -> TimePeriod.MORNING
            totalMinutes in (12 * 60)..(16 * 60 + 59) -> TimePeriod.AFTERNOON
            totalMinutes in (17 * 60)..(21 * 60 + 59) -> TimePeriod.EVENING
            else -> TimePeriod.NIGHT
        }
    }

    fun resolveCurrentTimePeriod(calendar: Calendar = Calendar.getInstance()): TimePeriod {
        val hour = calendar.get(Calendar.HOUR_OF_DAY)
        val minute = calendar.get(Calendar.MINUTE)
        return resolveTimePeriod(hour, minute)
    }

    /**
     * Infer musical mood from track title, artist, genre, or audio features.
     */
    fun resolveTrackMood(
        title: String?,
        artist: String?,
        genre: String? = null,
        energy: Float? = null,
        valence: Float? = null
    ): MusicalMood {
        if (energy != null && valence != null && energy in 0f..1f && valence in 0f..1f) {
            return when {
                energy > 0.7f -> if (valence > 0.6f) MusicalMood.ENERGETIC else MusicalMood.INTENSE
                energy <= 0.4f && valence > 0.5f -> MusicalMood.CALM
                energy <= 0.45f && valence <= 0.5f -> MusicalMood.REFLECTIVE
                valence > 0.7f -> MusicalMood.UPLIFTING
                else -> MusicalMood.UNKNOWN
            }
        }
        val combined = "${title ?: ""} ${artist ?: ""} ${genre ?: ""}".lowercase()

        return when {
            combined.contains("adventist") || combined.contains("gospel") || combined.contains("anaweza") ||
                combined.contains("praise") || combined.contains("worship") || combined.contains("choir") ||
                combined.contains("blessing") || combined.contains("uplift") || combined.contains("joy") ||
                combined.contains("hope") || combined.contains("malaika") || combined.contains("sauti sol") ->
                MusicalMood.UPLIFTING

            combined.contains("wizkid") || combined.contains("burna") || combined.contains("rema") ||
                combined.contains("afrobeats") || combined.contains("dance") || combined.contains("essence") ||
                combined.contains("kuna") || combined.contains("party") || combined.contains("vibe") ||
                combined.contains("last last") || combined.contains("energy") ->
                MusicalMood.ENERGETIC

            combined.contains("calm") || combined.contains("peace") || combined.contains("ambient") ||
                combined.contains("acoustic") || combined.contains("sleep") || combined.contains("lofi") ||
                combined.contains("chill") || combined.contains("tems") ->
                MusicalMood.CALM

            combined.contains("weeknd") || combined.contains("starboy") || combined.contains("midnight") ||
                combined.contains("reflect") || combined.contains("night") || combined.contains("soul") ||
                combined.contains("drake") ->
                MusicalMood.REFLECTIVE

            combined.contains("rock") || combined.contains("metal") || combined.contains("workout") ||
                combined.contains("rage") || combined.contains("heavy") || combined.contains("drill") ->
                MusicalMood.INTENSE

            energy != null && energy > 0.75f -> MusicalMood.ENERGETIC
            energy != null && energy < 0.42f -> MusicalMood.CALM
            else -> MusicalMood.UNKNOWN
        }
    }

    /**
     * Composes the final AdaptiveThemeState by combining:
     * 1. Fresh-visit rotating serene base palette (or fixed / circadian fallback), and
     * 2. Whole-environment serene song atmosphere blending (from album art or track mood/signature)
     *    that gently infuses backgrounds, ambient mist, glass cards, and elevated surfaces
     *    without ever turning the app loud or overly colorful.
     */
    fun composeTheme(
        preferences: ThemePreferences,
        calendar: Calendar = Calendar.getInstance(),
        trackTitle: String? = null,
        trackArtist: String? = null,
        trackEnergy: Float = 0.5f,
        trackMood: MusicalMood? = null,
        sessionPaletteId: String? = null,
        liveSongAccentHex: String? = null,
        isTrackActive: Boolean = false
    ): AdaptiveThemeState {
        val timePeriod = resolveCurrentTimePeriod(calendar)
        val basePalette = when (preferences.behavior) {
            ThemeBehavior.FIXED -> TuneMindPalettes.forId(preferences.fixedPaletteId)
            ThemeBehavior.TIME_BASED -> when (timePeriod) {
                TimePeriod.MORNING -> TuneMindPalettes.Morning
                TimePeriod.AFTERNOON -> TuneMindPalettes.Afternoon
                TimePeriod.EVENING -> TuneMindPalettes.Evening
                TimePeriod.NIGHT -> TuneMindPalettes.Night
            }
            ThemeBehavior.ADAPTIVE -> {
                if (!sessionPaletteId.isNullOrBlank()) {
                    TuneMindPalettes.forId(sessionPaletteId)
                } else {
                    when (timePeriod) {
                        TimePeriod.MORNING -> TuneMindPalettes.Morning
                        TimePeriod.AFTERNOON -> TuneMindPalettes.Afternoon
                        TimePeriod.EVENING -> TuneMindPalettes.Evening
                        TimePeriod.NIGHT -> TuneMindPalettes.Night
                    }
                }
            }
        }

        val allowSongShift = preferences.behavior == ThemeBehavior.ADAPTIVE && preferences.enableMoodAdaptation
        val hasSongContext = !trackTitle.isNullOrBlank() || !trackArtist.isNullOrBlank()

        val resolvedMood = if (allowSongShift && hasSongContext) {
            trackMood ?: resolveTrackMood(trackTitle, trackArtist, energy = trackEnergy)
        } else {
            MusicalMood.UNKNOWN
        }

        val moodProfile = TuneMindPalettes.MoodProfiles[resolvedMood]

        val parsedCustomAccent = preferences.customAccentHex
            ?.takeIf { it.isNotBlank() }
            ?.let { parseHexOrNull(it) }
            ?.let { clampSereneAccent(it) }

        val parsedLiveSongAccent = liveSongAccentHex
            ?.takeIf { it.isNotBlank() }
            ?.let { parseHexOrNull(it) }
            ?.let { clampSereneAccent(it) }

        // Even when album art is still loading or track keywords aren't in a preset list,
        // derive a deterministic serene studio palette hue from the song's identity so every
        // newly detected song gently transforms the room.
        val deterministicSongAccent = if (allowSongShift && isTrackActive && hasSongContext && parsedLiveSongAccent == null) {
            moodProfile?.moodAccent ?: deriveSereneTrackPalette(trackTitle, trackArtist).primaryAccent
        } else {
            null
        }

        val activeSongAccent = when {
            !allowSongShift -> null
            parsedLiveSongAccent != null -> parsedLiveSongAccent
            isTrackActive && deterministicSongAccent != null -> deterministicSongAccent
            moodProfile != null -> moodProfile.moodAccent
            else -> null
        }

        // Whole-environment serene infusion strength (gentle & atmospheric, never loud)
        val envInfusion = when {
            parsedCustomAccent != null -> 0.42f
            activeSongAccent != null && isTrackActive -> (preferences.visualIntensity.factor * 0.56f).coerceIn(0.32f, 0.58f)
            activeSongAccent != null -> (preferences.visualIntensity.factor * 0.34f).coerceIn(0.18f, 0.38f)
            else -> 0f
        }

        val atmosphereSeedAccent = parsedCustomAccent ?: activeSongAccent
        val primaryBackground = if (atmosphereSeedAccent != null && envInfusion > 0f) {
            val deepObsidianTarget = deriveDeepObsidianSurface(atmosphereSeedAccent, saturation = 0.30f, value = 0.085f)
            blendColors(basePalette.primaryBackground, deepObsidianTarget, envInfusion)
        } else {
            basePalette.primaryBackground
        }

        val secondaryBackground = if (atmosphereSeedAccent != null && envInfusion > 0f) {
            val midObsidianTarget = deriveDeepObsidianSurface(atmosphereSeedAccent, saturation = 0.32f, value = 0.120f)
            blendColors(basePalette.secondaryBackground, midObsidianTarget, envInfusion)
        } else {
            basePalette.secondaryBackground
        }

        val recessedBackground = if (atmosphereSeedAccent != null && envInfusion > 0f) {
            val recessedTarget = deriveDeepObsidianSurface(atmosphereSeedAccent, saturation = 0.26f, value = 0.052f)
            blendColors(basePalette.recessedBackground, recessedTarget, envInfusion)
        } else {
            basePalette.recessedBackground
        }

        val cardSurface = if (atmosphereSeedAccent != null && envInfusion > 0f) {
            val glassBaseTarget = deriveDeepObsidianSurface(atmosphereSeedAccent, saturation = 0.30f, value = 0.165f)
            blendColors(basePalette.cardSurface, glassBaseTarget, envInfusion)
        } else {
            basePalette.cardSurface
        }

        val elevatedSurface = if (atmosphereSeedAccent != null && envInfusion > 0f) {
            val elevatedTarget = deriveDeepObsidianSurface(atmosphereSeedAccent, saturation = 0.28f, value = 0.215f)
            blendColors(basePalette.elevatedSurface, elevatedTarget, envInfusion)
        } else {
            basePalette.elevatedSurface
        }

        val primaryAccent = when {
            parsedCustomAccent != null -> parsedCustomAccent
            activeSongAccent != null -> blendColors(
                basePalette.primaryAccent,
                activeSongAccent,
                if (isTrackActive) 0.78f else 0.48f
            )
            else -> basePalette.primaryAccent
        }

        val secondaryAccent = when {
            parsedCustomAccent != null -> blendColors(parsedCustomAccent, Color(0xFFE2E8F0), 0.34f)
            activeSongAccent != null -> blendColors(
                primaryAccent,
                moodProfile?.secondaryAccent ?: Color(0xFFE2E8F0),
                0.32f
            )
            else -> basePalette.secondaryAccent
        }

        val border = blendColors(basePalette.border, primaryAccent, 0.28f)
        val highlight = primaryAccent.copy(alpha = 0.16f)

        val energyBoost = if (preferences.enableEnergyAdaptation && isTrackActive) {
            ((trackEnergy - 0.5f) * 0.14f).coerceIn(-0.06f, 0.10f)
        } else 0f

        val gradientIntensity = ((moodProfile?.gradientIntensity ?: 0.38f) + energyBoost)
            .coerceIn(0.28f, 0.56f)

        val movement = when {
            isTrackActive && !trackTitle.isNullOrBlank() -> "Live Atmosphere"
            moodProfile != null -> moodProfile.visualMovement
            else -> basePalette.name
        }
        val animDuration = if (preferences.reducedMotion) 0 else 950
        val primaryText = if (preferences.highContrast) Color.White else basePalette.primaryText
        val secondaryText = if (preferences.highContrast) Color(0xFFE2E8F0) else basePalette.secondaryText

        return AdaptiveThemeState(
            timePeriod = timePeriod,
            activePalette = basePalette,
            musicMood = resolvedMood,
            musicEnergy = trackEnergy,
            primaryBackground = primaryBackground,
            secondaryBackground = secondaryBackground,
            cardSurface = cardSurface,
            elevatedSurface = elevatedSurface,
            primaryText = primaryText,
            secondaryText = secondaryText,
            primaryAccent = primaryAccent,
            secondaryAccent = secondaryAccent,
            highlight = highlight,
            border = border,
            visualMovement = movement,
            gradientIntensity = gradientIntensity,
            animationDurationMs = animDuration,
            adaptationEnabled = preferences.behavior != ThemeBehavior.FIXED,
            confidence = 1.0f,
            lastUpdated = System.currentTimeMillis(),
            recessedBackground = recessedBackground,
            surfaceHighlight = highlight,
            copperAccent = primaryAccent,
            accentLight = secondaryAccent,
            accentSoft = primaryAccent.copy(alpha = 0.14f),
            textMuted = secondaryText.copy(alpha = 0.72f),
            textDisabled = secondaryText.copy(alpha = 0.42f),
            success = Color(0xFF4CC39B),
            warning = Color(0xFFE5A454),
            error = Color(0xFFE06C88),
            info = Color(0xFF67B8E8)
        )
    }

    private fun parseHexOrNull(rawHex: String): Color? =
        runCatching { Color(android.graphics.Color.parseColor(rawHex.trim())) }.getOrNull()

    private fun clampSereneAccent(color: Color): Color {
        val hsv = FloatArray(3)
        android.graphics.Color.RGBToHSV(
            (color.red * 255f).toInt().coerceIn(0, 255),
            (color.green * 255f).toInt().coerceIn(0, 255),
            (color.blue * 255f).toInt().coerceIn(0, 255),
            hsv
        )
        hsv[1] = if (hsv[1] < 0.08f) 0.14f else hsv[1].coerceIn(0.26f, 0.48f)
        hsv[2] = hsv[2].coerceIn(0.70f, 0.84f)
        return Color(android.graphics.Color.HSVToColor(hsv))
    }

    private fun deriveDeepObsidianSurface(accent: Color, saturation: Float, value: Float): Color {
        val hsv = FloatArray(3)
        android.graphics.Color.RGBToHSV(
            (accent.red * 255f).toInt().coerceIn(0, 255),
            (accent.green * 255f).toInt().coerceIn(0, 255),
            (accent.blue * 255f).toInt().coerceIn(0, 255),
            hsv
        )
        hsv[1] = saturation.coerceIn(0.14f, 0.36f)
        hsv[2] = value.coerceIn(0.04f, 0.24f)
        return Color(android.graphics.Color.HSVToColor(hsv))
    }

    private fun deriveSereneTrackPalette(title: String?, artist: String?): PaletteColors {
        val key = "${title.orEmpty().trim().lowercase()}|${artist.orEmpty().trim().lowercase()}"
        val hash = key.hashCode().let { if (it == Int.MIN_VALUE) 0 else kotlin.math.abs(it) }
        return TuneMindPalettes.AllPalettes[hash % TuneMindPalettes.AllPalettes.size]
    }

    fun blendColors(color1: Color, color2: Color, ratio: Float): Color {
        val clamped = ratio.coerceIn(0.0f, 1.0f)
        val r = color1.red + (color2.red - color1.red) * clamped
        val g = color1.green + (color2.green - color1.green) * clamped
        val b = color1.blue + (color2.blue - color1.blue) * clamped
        val a = color1.alpha + (color2.alpha - color1.alpha) * clamped
        return Color(r, g, b, a)
    }
}
