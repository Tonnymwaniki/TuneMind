package com.tunemind.app.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

/**
 * Cohesive palette model representing the core surface, text, and accent tokens.
 */
@Immutable
data class PaletteColors(
    val id: String,
    val name: String,
    val description: String,
    val primaryBackground: Color,
    val secondaryBackground: Color,
    val cardSurface: Color,
    val elevatedSurface: Color,
    val primaryText: Color = Color(0xFFF8FAFC),
    val secondaryText: Color = Color(0xFF94A3B8),
    val primaryAccent: Color,
    val secondaryAccent: Color,
    val highlight: Color,
    val border: Color,
    val recessedBackground: Color = Color(0xFF040508),
    val copperAccent: Color = Color(0xFFE07A5F)
)

@Immutable
data class MoodProfile(
    val mood: MusicalMood,
    val moodAccent: Color,
    val secondaryAccent: Color,
    val backgroundTint: Color,
    val visualMovement: String,
    val gradientIntensity: Float,
    val animationSpeedFactor: Float
)

enum class MusicalMood(val label: String) {
    CALM("Calm Sanctuary"),
    ENERGETIC("Electric Groove"),
    REFLECTIVE("Midnight Reflective"),
    UPLIFTING("Golden Uplift"),
    INTENSE("High-Voltage Drive"),
    UNKNOWN("Circadian Flow")
}

object TuneMindPalettes {

    val Morning = PaletteColors(
        id = "morning",
        name = "Glacier",
        description = "Deep arctic obsidian canvas with serene mist-blue studio lighting.",
        primaryBackground = Color(0xFF070C12),
        secondaryBackground = Color(0xFF0B131D),
        cardSurface = Color(0xFF101A26),
        elevatedSurface = Color(0xFF162332),
        primaryText = Color(0xFFF8FAFC),
        secondaryText = Color(0xFF94A3B8),
        primaryAccent = Color(0xFF67B8E8),
        secondaryAccent = Color(0xFF93CDE9),
        highlight = Color(0xFF67B8E8).copy(alpha = 0.14f),
        border = Color(0xFF1F3042),
        recessedBackground = Color(0xFF04070B),
        copperAccent = Color(0xFF67B8E8)
    )

    val Afternoon = PaletteColors(
        id = "afternoon",
        name = "Emerald",
        description = "Deep forest obsidian canvas with calm sage-emerald studio lighting.",
        primaryBackground = Color(0xFF070E0C),
        secondaryBackground = Color(0xFF0B1613),
        cardSurface = Color(0xFF101F1A),
        elevatedSurface = Color(0xFF162923),
        primaryText = Color(0xFFF8FAFC),
        secondaryText = Color(0xFF94A3B8),
        primaryAccent = Color(0xFF4CC39B),
        secondaryAccent = Color(0xFF7FD7B8),
        highlight = Color(0xFF4CC39B).copy(alpha = 0.14f),
        border = Color(0xFF1E362D),
        recessedBackground = Color(0xFF040907),
        copperAccent = Color(0xFF4CC39B)
    )

    val Evening = PaletteColors(
        id = "evening",
        name = "Ember",
        description = "Smoked obsidian espresso canvas with serene warm amber studio lighting.",
        primaryBackground = Color(0xFF100B08),
        secondaryBackground = Color(0xFF17100C),
        cardSurface = Color(0xFF1F1611),
        elevatedSurface = Color(0xFF281D17),
        primaryText = Color(0xFFF8FAFC),
        secondaryText = Color(0xFFA8A29E),
        primaryAccent = Color(0xFFE5A454),
        secondaryAccent = Color(0xFFE8B97E),
        highlight = Color(0xFFE5A454).copy(alpha = 0.14f),
        border = Color(0xFF35261E),
        recessedBackground = Color(0xFF090604),
        copperAccent = Color(0xFFE5A454)
    )

    val Night = PaletteColors(
        id = "night",
        name = "Violet",
        description = "Deep midnight indigo canvas with soft lavender-violet studio lighting.",
        primaryBackground = Color(0xFF0B0912),
        secondaryBackground = Color(0xFF110E1B),
        cardSurface = Color(0xFF171324),
        elevatedSurface = Color(0xFF1F1A30),
        primaryText = Color(0xFFF8FAFC),
        secondaryText = Color(0xFFA1A1AA),
        primaryAccent = Color(0xFFA794E8),
        secondaryAccent = Color(0xFFC0B1F2),
        highlight = Color(0xFFA794E8).copy(alpha = 0.14f),
        border = Color(0xFF2B2342),
        recessedBackground = Color(0xFF06050A),
        copperAccent = Color(0xFFA794E8)
    )

    val MistTeal = PaletteColors(
        id = "mist_teal",
        name = "Mist Teal",
        description = "Abyssal charcoal-teal sanctuary with tranquil seafoam ambient mist.",
        primaryBackground = Color(0xFF060E0F),
        secondaryBackground = Color(0xFF0A1618),
        cardSurface = Color(0xFF0F2022),
        elevatedSurface = Color(0xFF152A2D),
        primaryText = Color(0xFFF8FAFC),
        secondaryText = Color(0xFF94A7AA),
        primaryAccent = Color(0xFF56C2C0),
        secondaryAccent = Color(0xFF88D7D5),
        highlight = Color(0xFF56C2C0).copy(alpha = 0.14f),
        border = Color(0xFF1D3639),
        recessedBackground = Color(0xFF04090A),
        copperAccent = Color(0xFF56C2C0)
    )

    val DuskRose = PaletteColors(
        id = "dusk_rose",
        name = "Dusk Rose",
        description = "Smoked plum-obsidian studio with muted rose-quartz serenity.",
        primaryBackground = Color(0xFF10090E),
        secondaryBackground = Color(0xFF170E15),
        cardSurface = Color(0xFF20141D),
        elevatedSurface = Color(0xFF2A1B26),
        primaryText = Color(0xFFF8FAFC),
        secondaryText = Color(0xFFA99DA6),
        primaryAccent = Color(0xFFD98FA4),
        secondaryAccent = Color(0xFFE7B2C1),
        highlight = Color(0xFFD98FA4).copy(alpha = 0.14f),
        border = Color(0xFF382433),
        recessedBackground = Color(0xFF090508),
        copperAccent = Color(0xFFD98FA4)
    )

    val MoonlitSlate = PaletteColors(
        id = "moonlit_slate",
        name = "Moonlit Slate",
        description = "Cool graphite obsidian canvas with quiet silver-periwinkle radiance.",
        primaryBackground = Color(0xFF090B10),
        secondaryBackground = Color(0xFF0F121A),
        cardSurface = Color(0xFF151924),
        elevatedSurface = Color(0xFF1C2230),
        primaryText = Color(0xFFF8FAFC),
        secondaryText = Color(0xFF9AA3B5),
        primaryAccent = Color(0xFF8FA6D6),
        secondaryAccent = Color(0xFFB3C3E6),
        highlight = Color(0xFF8FA6D6).copy(alpha = 0.14f),
        border = Color(0xFF273042),
        recessedBackground = Color(0xFF05070A),
        copperAccent = Color(0xFF8FA6D6)
    )

    val AllPalettes = listOf(Morning, MistTeal, Afternoon, Evening, DuskRose, Night, MoonlitSlate)

    fun forId(id: String): PaletteColors = when (id.lowercase()) {
        "morning", "glacier" -> Morning
        "mist_teal", "teal", "ocean" -> MistTeal
        "afternoon", "midday", "emerald" -> Afternoon
        "evening", "ember", "amber" -> Evening
        "dusk_rose", "rose", "dusk" -> DuskRose
        "night", "violet" -> Night
        "moonlit_slate", "slate", "moonlit" -> MoonlitSlate
        else -> Night
    }

    /**
     * Picks the next serene atmosphere for a fresh app visit without repeating the previous one.
     */
    fun nextVisitPalette(previousId: String?, seedMillis: Long = System.currentTimeMillis()): PaletteColors {
        val candidates = AllPalettes.filterNot { it.id.equals(previousId, ignoreCase = true) }
        if (candidates.isEmpty()) return Night
        val previousIdx = AllPalettes.indexOfFirst { it.id.equals(previousId, ignoreCase = true) }
        return if (previousIdx >= 0) {
            // Gently advance through curated serene moods on each visit
            AllPalettes[(previousIdx + 1) % AllPalettes.size]
        } else {
            val idx = ((seedMillis / 1000L) % candidates.size).toInt().let { if (it < 0) 0 else it }
            candidates[idx]
        }
    }

    val MoodProfiles: Map<MusicalMood, MoodProfile> = mapOf(
        MusicalMood.CALM to MoodProfile(
            mood = MusicalMood.CALM,
            moodAccent = Color(0xFF63B8CF),
            secondaryAccent = Color(0xFF8FD0E0),
            backgroundTint = Color(0xFF08141B),
            visualMovement = "Slow & Weightless",
            gradientIntensity = 0.36f,
            animationSpeedFactor = 0.85f
        ),
        MusicalMood.ENERGETIC to MoodProfile(
            mood = MusicalMood.ENERGETIC,
            moodAccent = Color(0xFF52BD98),
            secondaryAccent = Color(0xFFDAB066),
            backgroundTint = Color(0xFF081713),
            visualMovement = "Kinetic Groove",
            gradientIntensity = 0.44f,
            animationSpeedFactor = 1.15f
        ),
        MusicalMood.REFLECTIVE to MoodProfile(
            mood = MusicalMood.REFLECTIVE,
            moodAccent = Color(0xFFA08CE0),
            secondaryAccent = Color(0xFF899CE0),
            backgroundTint = Color(0xFF100B1D),
            visualMovement = "Nocturnal Depth",
            gradientIntensity = 0.40f,
            animationSpeedFactor = 0.90f
        ),
        MusicalMood.UPLIFTING to MoodProfile(
            mood = MusicalMood.UPLIFTING,
            moodAccent = Color(0xFFE0A458),
            secondaryAccent = Color(0xFF7EC2D4),
            backgroundTint = Color(0xFF161009),
            visualMovement = "Radiant Horizon",
            gradientIntensity = 0.42f,
            animationSpeedFactor = 1.05f
        ),
        MusicalMood.INTENSE to MoodProfile(
            mood = MusicalMood.INTENSE,
            moodAccent = Color(0xFFD67A8E),
            secondaryAccent = Color(0xFFDFA66A),
            backgroundTint = Color(0xFF180A10),
            visualMovement = "Deep Resonance",
            gradientIntensity = 0.46f,
            animationSpeedFactor = 1.15f
        )
    )
}
