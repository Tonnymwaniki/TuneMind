package com.tunemind.app.ui.theme

import androidx.compose.ui.graphics.Color
import org.junit.Assert.*
import org.junit.Test
import java.util.Calendar

class AdaptiveThemeEngineTest {

    @Test
    fun testMorningPeriodResolution() {
        assertEquals(TimePeriod.MORNING, AdaptiveThemeEngine.resolveTimePeriod(6, 0))
        assertEquals(TimePeriod.MORNING, AdaptiveThemeEngine.resolveTimePeriod(8, 30))
        assertEquals(TimePeriod.MORNING, AdaptiveThemeEngine.resolveTimePeriod(11, 59))
    }

    @Test
    fun testAfternoonPeriodResolution() {
        assertEquals(TimePeriod.AFTERNOON, AdaptiveThemeEngine.resolveTimePeriod(12, 0))
        assertEquals(TimePeriod.AFTERNOON, AdaptiveThemeEngine.resolveTimePeriod(14, 15))
        assertEquals(TimePeriod.AFTERNOON, AdaptiveThemeEngine.resolveTimePeriod(16, 59))
    }

    @Test
    fun testEveningPeriodResolution() {
        assertEquals(TimePeriod.EVENING, AdaptiveThemeEngine.resolveTimePeriod(17, 0))
        assertEquals(TimePeriod.EVENING, AdaptiveThemeEngine.resolveTimePeriod(19, 45))
        assertEquals(TimePeriod.EVENING, AdaptiveThemeEngine.resolveTimePeriod(21, 59))
    }

    @Test
    fun testNightPeriodResolution() {
        assertEquals(TimePeriod.NIGHT, AdaptiveThemeEngine.resolveTimePeriod(22, 0))
        assertEquals(TimePeriod.NIGHT, AdaptiveThemeEngine.resolveTimePeriod(23, 59))
        assertEquals(TimePeriod.NIGHT, AdaptiveThemeEngine.resolveTimePeriod(0, 0))
        assertEquals(TimePeriod.NIGHT, AdaptiveThemeEngine.resolveTimePeriod(3, 30))
        assertEquals(TimePeriod.NIGHT, AdaptiveThemeEngine.resolveTimePeriod(5, 59))
    }

    @Test
    fun testTimeBasedAtmospheresExposeTheirBackgroundAndAccent() {
        val expected = listOf(
            Triple(8, Color(0xFF070D14), Color(0xFF38BDF8)),
            Triple(14, Color(0xFF07100D), Color(0xFF10B981)),
            Triple(19, Color(0xFF110B08), Color(0xFFF59E0B)),
            Triple(23, Color(0xFF0B0912), Color(0xFFA78BFA))
        )
        val preferences = ThemePreferences(behavior = ThemeBehavior.TIME_BASED)
        for ((hour, background, accent) in expected) {
            val calendar = Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, hour)
                set(Calendar.MINUTE, 0)
            }
            val state = AdaptiveThemeEngine.composeTheme(preferences, calendar)
            assertEquals(background, state.primaryBackground)
            assertEquals(accent, state.primaryAccent)
        }
    }

    @Test
    fun testMoodExtractionFromFeatures() {
        val energetic = AdaptiveThemeEngine.resolveTrackMood("Track", "Artist", energy = 0.85f, valence = 0.75f)
        assertEquals(MusicalMood.ENERGETIC, energetic)

        val calm = AdaptiveThemeEngine.resolveTrackMood("Track", "Artist", energy = 0.30f, valence = 0.60f)
        assertEquals(MusicalMood.CALM, calm)

        val reflective = AdaptiveThemeEngine.resolveTrackMood("Track", "Artist", energy = 0.35f, valence = 0.40f)
        assertEquals(MusicalMood.REFLECTIVE, reflective)

        val intense = AdaptiveThemeEngine.resolveTrackMood("Track", "Artist", energy = 0.90f, valence = 0.30f)
        assertEquals(MusicalMood.INTENSE, intense)
    }

    @Test
    fun testMoodExtractionSemanticFallbackWithoutFabrication() {
        val calm = AdaptiveThemeEngine.resolveTrackMood("Weightless (Ambient Sleep)", "Marconi Union")
        assertEquals(MusicalMood.CALM, calm)

        val energetic = AdaptiveThemeEngine.resolveTrackMood("Electronic Dance Workout", "Club Beats")
        assertEquals(MusicalMood.ENERGETIC, energetic)

        val unknown = AdaptiveThemeEngine.resolveTrackMood("Track 4", "Unknown Artist")
        assertEquals(MusicalMood.UNKNOWN, unknown)
    }

    @Test
    fun testFixedThemeOverridesTimeOfDay() {
        val calMorning = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 8)
            set(Calendar.MINUTE, 0)
        }
        val prefs = ThemePreferences(
            behavior = ThemeBehavior.FIXED,
            fixedPaletteId = "night"
        )
        val state = AdaptiveThemeEngine.composeTheme(prefs, calendar = calMorning)
        assertEquals(TuneMindPalettes.Night.id, state.activePalette.id)
    }

    @Test
    fun testAdaptiveThemeAppliesMorningAtEightAm() {
        val calMorning = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 8)
            set(Calendar.MINUTE, 0)
        }
        val prefs = ThemePreferences(behavior = ThemeBehavior.ADAPTIVE)
        val state = AdaptiveThemeEngine.composeTheme(prefs, calendar = calMorning)
        assertEquals(TimePeriod.MORNING, state.timePeriod)
        assertEquals(TuneMindPalettes.Morning.id, state.activePalette.id)
    }

    @Test
    fun testReducedMotionDisablesTransitionDuration() {
        val prefs = ThemePreferences(reducedMotion = true)
        val state = AdaptiveThemeEngine.composeTheme(prefs)
        assertEquals(0, state.animationDurationMs)
    }

    @Test
    fun testHighContrastIncreasesTextBrightness() {
        val prefs = ThemePreferences(highContrast = true)
        val state = AdaptiveThemeEngine.composeTheme(prefs)
        assertEquals(Color.White, state.primaryText)
        assertEquals(Color(0xFFE2E8F0), state.secondaryText)
    }
}
