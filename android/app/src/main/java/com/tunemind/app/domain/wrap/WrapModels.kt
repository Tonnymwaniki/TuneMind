package com.tunemind.app.domain.wrap

import org.json.JSONArray
import org.json.JSONObject

enum class WrapPeriodType(val wireValue: String, val displayName: String, val targetMinCards: Int, val targetMaxCards: Int) {
    MINI("mini", "First-Day Mini Wrap", 2, 4),
    SUNDAY("sunday", "Sunday Wrap", 6, 10),
    MONTHLY("monthly", "Monthly Wrap", 12, 18),
    YEARLY("yearly", "Yearly Wrap", 20, 30);

    companion object {
        fun fromWire(value: String?): WrapPeriodType =
            entries.firstOrNull { it.wireValue.equals(value, ignoreCase = true) } ?: SUNDAY
    }
}

enum class WrapCardCategory(val wireValue: String, val displayName: String, val defaultAccentHex: String) {
    OPENING("opening", "Opening", "#F59E0B"),
    LISTENING_ACTIVITY("listening_activity", "Listening Activity", "#F59E0B"),
    SONG_RELATIONSHIPS("song_relationships", "Song Relationships", "#FB923C"),
    ARTIST_RELATIONSHIPS("artist_relationships", "Artist Relationships", "#FBBF24"),
    MUSIC_EXPLORATION("music_exploration", "Music Exploration", "#38BDF8"),
    REDISCOVERY("rediscovery", "Rediscovery", "#A78BFA"),
    DOPAMINE_VAULT("dopamine_vault", "Dopamine Vault", "#34D399"),
    CROSS_PLATFORM("cross_platform", "Cross-Platform", "#60A5FA"),
    MILESTONES("milestones", "Milestones", "#F472B6"),
    MUSICAL_DNA("musical_dna", "Musical DNA", "#F59E0B"),
    OUTRO("outro", "Summary", "#F59E0B");

    companion object {
        fun fromWire(value: String?): WrapCardCategory =
            entries.firstOrNull { it.wireValue.equals(value, ignoreCase = true) } ?: LISTENING_ACTIVITY
    }
}

enum class WrapVisualType(val wireValue: String) {
    STORY_COVER("story_cover"),
    HERO_STAT("hero_stat"),
    BAR_CHART("bar_chart"),
    CLOCK_24H("clock_24h"),
    HEATMAP("heatmap"),
    SPLIT_COMPARISON("split_comparison"),
    RANKED_LIST("ranked_list"),
    SOUNDTRACK_FIVE("soundtrack_five"),
    DNA_RADIAL("dna_radial"),
    VAULT_RECOVERY("vault_recovery"),
    PLATFORM_RINGS("platform_rings"),
    MILESTONE_BADGE("milestone_badge"),
    COMEBACK_ARC("comeback_arc"),
    SUMMARY_POSTER("summary_poster");

    companion object {
        fun fromWire(value: String?): WrapVisualType =
            entries.firstOrNull { it.wireValue.equals(value, ignoreCase = true) } ?: HERO_STAT
    }
}

enum class WrapPrivacySensitivity(val wireValue: String) {
    LOW("low"),
    MEDIUM("medium"),
    HIGH("high");

    companion object {
        fun fromWire(value: String?): WrapPrivacySensitivity =
            entries.firstOrNull { it.wireValue.equals(value, ignoreCase = true) } ?: LOW
    }
}

enum class WrapMetricFamily {
    COVER,
    TOTAL_TIME,
    TOTAL_PLAYS,
    UNIQUE_CATALOG,
    ACTIVE_TIMING,
    SESSION_DEPTH,
    PERIOD_DELTA,
    TOP_SONG,
    SONG_HABIT,
    SONG_MOVEMENT,
    SOUNDTRACK,
    TOP_ARTIST,
    ARTIST_LOYALTY,
    ARTIST_MOVEMENT,
    DISCOVERY_COUNT,
    DIVERSITY_SCORE,
    TASTE_SHIFT,
    COMEBACK,
    VAULT_RESTING,
    VAULT_FRESH,
    VAULT_OVERVIEW,
    PLATFORM_SPLIT,
    PLATFORM_JOURNEY,
    RECORD_MILESTONE,
    STREAK_MILESTONE,
    DNA,
    SUMMARY
}

data class WrapPeriod(
    val type: WrapPeriodType,
    val periodKey: String,
    val label: String,
    val dateRangeLabel: String,
    val startMs: Long,
    val endMs: Long,
    val timezoneId: String,
    val previousPeriodKey: String? = null,
    val previousStartMs: Long? = null,
    val previousEndMs: Long? = null,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("type", type.wireValue)
        put("periodKey", periodKey)
        put("label", label)
        put("dateRangeLabel", dateRangeLabel)
        put("startMs", startMs)
        put("endMs", endMs)
        put("timezoneId", timezoneId)
        if (previousPeriodKey != null) put("previousPeriodKey", previousPeriodKey)
        if (previousStartMs != null) put("previousStartMs", previousStartMs)
        if (previousEndMs != null) put("previousEndMs", previousEndMs)
    }

    companion object {
        fun fromJson(obj: JSONObject): WrapPeriod = WrapPeriod(
            type = WrapPeriodType.fromWire(obj.optString("type")),
            periodKey = obj.optString("periodKey"),
            label = obj.optString("label"),
            dateRangeLabel = obj.optString("dateRangeLabel"),
            startMs = obj.optLong("startMs"),
            endMs = obj.optLong("endMs"),
            timezoneId = obj.optString("timezoneId", "UTC"),
            previousPeriodKey = obj.optString("previousPeriodKey").takeIf { it.isNotBlank() },
            previousStartMs = if (obj.has("previousStartMs")) obj.optLong("previousStartMs") else null,
            previousEndMs = if (obj.has("previousEndMs")) obj.optLong("previousEndMs") else null,
        )
    }
}

data class WrapCardItem(
    val label: String,
    val sublabel: String = "",
    val value: String = "",
    val numericValue: Double = 0.0,
    val accentHex: String? = null,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("label", label)
        put("sublabel", sublabel)
        put("value", value)
        put("numericValue", numericValue)
        if (accentHex != null) put("accentHex", accentHex)
    }

    companion object {
        fun fromJson(obj: JSONObject): WrapCardItem = WrapCardItem(
            label = obj.optString("label"),
            sublabel = obj.optString("sublabel"),
            value = obj.optString("value"),
            numericValue = obj.optDouble("numericValue", 0.0),
            accentHex = obj.optString("accentHex").takeIf { it.isNotBlank() },
        )
    }
}

data class WrapCard(
    val templateId: String,
    val templateVersion: Int = 1,
    val category: WrapCardCategory,
    val metricFamily: WrapMetricFamily,
    val visualType: WrapVisualType,
    val privacySensitivity: WrapPrivacySensitivity = WrapPrivacySensitivity.LOW,
    val eyebrow: String,
    val headline: String,
    val heroValue: String,
    val heroUnit: String = "",
    val narrative: String,
    val footnote: String = "",
    val accentHex: String = category.defaultAccentHex,
    val secondaryHex: String = "#1F1A14",
    val items: List<WrapCardItem> = emptyList(),
    val relevanceScore: Double = 50.0,
    val evidenceNote: String = "Observed locally on device",
    val accessibilityDescription: String = "$eyebrow. $headline. $heroValue $heroUnit. $narrative",
    val songTitleRef: String? = null,
    val artistNameRef: String? = null,
    val platformNameRef: String? = null,
    val containsDuration: Boolean = false,
    val containsClockTime: Boolean = false,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("templateId", templateId)
        put("templateVersion", templateVersion)
        put("category", category.wireValue)
        put("metricFamily", metricFamily.name)
        put("visualType", visualType.wireValue)
        put("privacySensitivity", privacySensitivity.wireValue)
        put("eyebrow", eyebrow)
        put("headline", headline)
        put("heroValue", heroValue)
        put("heroUnit", heroUnit)
        put("narrative", narrative)
        put("footnote", footnote)
        put("accentHex", accentHex)
        put("secondaryHex", secondaryHex)
        put("items", JSONArray().apply { items.forEach { put(it.toJson()) } })
        put("relevanceScore", relevanceScore)
        put("evidenceNote", evidenceNote)
        put("accessibilityDescription", accessibilityDescription)
        if (songTitleRef != null) put("songTitleRef", songTitleRef)
        if (artistNameRef != null) put("artistNameRef", artistNameRef)
        if (platformNameRef != null) put("platformNameRef", platformNameRef)
        put("containsDuration", containsDuration)
        put("containsClockTime", containsClockTime)
    }

    companion object {
        fun fromJson(obj: JSONObject): WrapCard {
            val itemsArr = obj.optJSONArray("items") ?: JSONArray()
            val parsedItems = buildList {
                for (i in 0 until itemsArr.length()) {
                    itemsArr.optJSONObject(i)?.let { add(WrapCardItem.fromJson(it)) }
                }
            }
            val familyName = obj.optString("metricFamily", WrapMetricFamily.TOTAL_PLAYS.name)
            val family = runCatching { WrapMetricFamily.valueOf(familyName) }.getOrDefault(WrapMetricFamily.TOTAL_PLAYS)
            return WrapCard(
                templateId = obj.optString("templateId"),
                templateVersion = obj.optInt("templateVersion", 1),
                category = WrapCardCategory.fromWire(obj.optString("category")),
                metricFamily = family,
                visualType = WrapVisualType.fromWire(obj.optString("visualType")),
                privacySensitivity = WrapPrivacySensitivity.fromWire(obj.optString("privacySensitivity")),
                eyebrow = obj.optString("eyebrow"),
                headline = obj.optString("headline"),
                heroValue = obj.optString("heroValue"),
                heroUnit = obj.optString("heroUnit"),
                narrative = obj.optString("narrative"),
                footnote = obj.optString("footnote"),
                accentHex = obj.optString("accentHex", "#F59E0B"),
                secondaryHex = obj.optString("secondaryHex", "#1F1A14"),
                items = parsedItems,
                relevanceScore = obj.optDouble("relevanceScore", 50.0),
                evidenceNote = obj.optString("evidenceNote"),
                accessibilityDescription = obj.optString("accessibilityDescription"),
                songTitleRef = obj.optString("songTitleRef").takeIf { it.isNotBlank() },
                artistNameRef = obj.optString("artistNameRef").takeIf { it.isNotBlank() },
                platformNameRef = obj.optString("platformNameRef").takeIf { it.isNotBlank() },
                containsDuration = obj.optBoolean("containsDuration", false),
                containsClockTime = obj.optBoolean("containsClockTime", false),
            )
        }
    }
}

enum class ListeningArchetype(
    val id: String,
    val title: String,
    val tagline: String,
    val accentHex: String,
) {
    THE_EXPLORER("the_explorer", "The Explorer", "Always chasing voices you haven't heard before.", "#38BDF8"),
    THE_LOYALIST("the_loyalist", "The Loyalist", "When an artist earns your ear, you stay close.", "#F59E0B"),
    THE_COLLECTOR("the_collector", "The Collector", "Wide taste, rich catalogue, zero echo chambers.", "#34D399"),
    THE_REPEATER("the_repeater", "The Repeater", "You find the track that hits and live inside it.", "#FB923C"),
    THE_MIDNIGHT_LISTENER("the_midnight_listener", "The Midnight Listener", "Your real soundtrack starts after dark.", "#A78BFA"),
    THE_REDISCOVERER("the_rediscoverer", "The Rediscoverer", "Old favourites never stay gone for long.", "#C084FC"),
    THE_MUSICAL_NOMAD("the_musical_nomad", "The Musical Nomad", "Your sound moves effortlessly across players and worlds.", "#60A5FA"),
    THE_WEEKEND_LISTENER("the_weekend_listener", "The Weekend Listener", "Friday night to Sunday evening is your sonic peak.", "#F472B6"),
    THE_DEEP_LISTENER("the_deep_listener", "The Deep Listener", "Long uninterrupted sessions, full tracks, real presence.", "#FBBF24");

    companion object {
        fun fromId(id: String?): ListeningArchetype? =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) }
    }
}

data class MusicalDnaProfile(
    val exploration: Int,
    val repetition: Int,
    val artistLoyalty: Int,
    val diversity: Int,
    val rediscovery: Int,
    val consistency: Int,
    val fingerprintSeed: String,
    val archetype: ListeningArchetype?,
    val sufficientEvidence: Boolean,
    val samplePlayCount: Int,
    val version: Int = 1,
) {
    fun dimensionList(): List<Pair<String, Int>> = listOf(
        "Exploration" to exploration,
        "Repetition" to repetition,
        "Artist Loyalty" to artistLoyalty,
        "Diversity" to diversity,
        "Rediscovery" to rediscovery,
        "Consistency" to consistency,
    )

    fun toJson(): JSONObject = JSONObject().apply {
        put("exploration", exploration)
        put("repetition", repetition)
        put("artistLoyalty", artistLoyalty)
        put("diversity", diversity)
        put("rediscovery", rediscovery)
        put("consistency", consistency)
        put("fingerprintSeed", fingerprintSeed)
        if (archetype != null) put("archetypeId", archetype.id)
        put("sufficientEvidence", sufficientEvidence)
        put("samplePlayCount", samplePlayCount)
        put("version", version)
    }

    companion object {
        fun fromJson(obj: JSONObject): MusicalDnaProfile = MusicalDnaProfile(
            exploration = obj.optInt("exploration", 0),
            repetition = obj.optInt("repetition", 0),
            artistLoyalty = obj.optInt("artistLoyalty", 0),
            diversity = obj.optInt("diversity", 0),
            rediscovery = obj.optInt("rediscovery", 0),
            consistency = obj.optInt("consistency", 0),
            fingerprintSeed = obj.optString("fingerprintSeed", "tunemind-dna-v1"),
            archetype = ListeningArchetype.fromId(obj.optString("archetypeId").takeIf { it.isNotBlank() }),
            sufficientEvidence = obj.optBoolean("sufficientEvidence", false),
            samplePlayCount = obj.optInt("samplePlayCount", 0),
            version = obj.optInt("version", 1),
        )
    }
}

data class WrapSnapshotPayload(
    val snapshotId: String,
    val templateVersion: Int = 1,
    val period: WrapPeriod,
    val cards: List<WrapCard>,
    val dna: MusicalDnaProfile,
    val generatedAtMs: Long,
    val totalPlays: Int,
    val totalMinutes: Int,
    val uniqueSongs: Int,
    val uniqueArtists: Int,
    val topSongTitle: String? = null,
    val topSongArtist: String? = null,
    val topSongPreviewUrl: String? = null,
    val brandPhrase: String = "Your music. Your story.",
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("snapshotId", snapshotId)
        put("templateVersion", templateVersion)
        put("period", period.toJson())
        put("cards", JSONArray().apply { cards.forEach { put(it.toJson()) } })
        put("dna", dna.toJson())
        put("generatedAtMs", generatedAtMs)
        put("totalPlays", totalPlays)
        put("totalMinutes", totalMinutes)
        put("uniqueSongs", uniqueSongs)
        put("uniqueArtists", uniqueArtists)
        if (!topSongTitle.isNullOrBlank()) put("topSongTitle", topSongTitle)
        if (!topSongArtist.isNullOrBlank()) put("topSongArtist", topSongArtist)
        if (!topSongPreviewUrl.isNullOrBlank()) put("topSongPreviewUrl", topSongPreviewUrl)
        put("brandPhrase", brandPhrase)
    }

    companion object {
        fun fromJson(raw: String): WrapSnapshotPayload? = runCatching {
            val obj = JSONObject(raw)
            val cardsArr = obj.optJSONArray("cards") ?: JSONArray()
            val parsedCards = buildList {
                for (i in 0 until cardsArr.length()) {
                    cardsArr.optJSONObject(i)?.let { add(WrapCard.fromJson(it)) }
                }
            }
            WrapSnapshotPayload(
                snapshotId = obj.optString("snapshotId"),
                templateVersion = obj.optInt("templateVersion", 1),
                period = WrapPeriod.fromJson(obj.getJSONObject("period")),
                cards = parsedCards,
                dna = MusicalDnaProfile.fromJson(obj.getJSONObject("dna")),
                generatedAtMs = obj.optLong("generatedAtMs"),
                totalPlays = obj.optInt("totalPlays"),
                totalMinutes = obj.optInt("totalMinutes"),
                uniqueSongs = obj.optInt("uniqueSongs"),
                uniqueArtists = obj.optInt("uniqueArtists"),
                topSongTitle = obj.optString("topSongTitle").takeIf { it.isNotBlank() },
                topSongArtist = obj.optString("topSongArtist").takeIf { it.isNotBlank() },
                topSongPreviewUrl = obj.optString("topSongPreviewUrl").takeIf { it.isNotBlank() },
                brandPhrase = obj.optString("brandPhrase", "Your music. Your story."),
            )
        }.getOrNull()
    }
}

enum class WrapShareFormat(val label: String, val widthPx: Int, val heightPx: Int, val aspectDesc: String) {
    STORY_9_16("Story / Status", 1080, 1920, "9:16"),
    SQUARE_1_1("Square Feed", 1080, 1080, "1:1"),
    PORTRAIT_4_5("Portrait Feed", 1080, 1350, "4:5"),
}

enum class WrapShareTheme(val label: String, val bgTopHex: String, val bgBottomHex: String, val accentHex: String) {
    MOLTEN_AMBER("Molten Amber", "#1A120A", "#090705", "#F59E0B"),
    MIDNIGHT_STUDIO("Midnight Studio", "#0F172A", "#05070E", "#38BDF8"),
    VELVET_VAULT("Velvet Vault", "#170F24", "#08060D", "#A78BFA"),
    EMERALD_FRESH("Emerald Fresh", "#0B1D17", "#050B09", "#34D399"),
}

data class WrapSharePrivacyConfig(
    val displayName: String = "",
    val showDisplayName: Boolean = false,
    val hideListeningDuration: Boolean = false,
    val hidePlatformNames: Boolean = false,
    val hideListeningTimes: Boolean = false,
    val hiddenSongs: Set<String> = emptySet(),
    val hiddenArtists: Set<String> = emptySet(),
    val format: WrapShareFormat = WrapShareFormat.STORY_9_16,
    val theme: WrapShareTheme = WrapShareTheme.MOLTEN_AMBER,
    val brandPhrase: String = "TuneMind Sundays · Your music. Your story.",
)
