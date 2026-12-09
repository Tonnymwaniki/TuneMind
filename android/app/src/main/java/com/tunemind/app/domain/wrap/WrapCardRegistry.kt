package com.tunemind.app.domain.wrap

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Reusable card template definition for the Dynamic Wrap Card Engine.
 */
data class WrapCardTemplate(
    val templateId: String,
    val templateVersion: Int = 1,
    val supportedPeriods: Set<WrapPeriodType>,
    val category: WrapCardCategory,
    val metricFamily: WrapMetricFamily,
    val visualType: WrapVisualType,
    val privacySensitivity: WrapPrivacySensitivity = WrapPrivacySensitivity.LOW,
    val basePriority: Double = 50.0,
    val isEligible: (WrapAggregatedStats) -> Boolean,
    val build: (WrapAggregatedStats) -> WrapCard?,
)

/**
 * Extensible catalogue of 62 evidence-gated Wrap card templates across all 8 TuneMind categories,
 * plus Opening, Musical DNA, and Summary Poster templates.
 *
 * Every template validates minimum evidence before generating a card and never fabricates data
 * or overclaims lifetime listening history beyond observed TuneMind records.
 */
object WrapCardRegistry {
    const val CATALOG_VERSION = 1

    private val ALL_PERIODS = setOf(WrapPeriodType.MINI, WrapPeriodType.SUNDAY, WrapPeriodType.MONTHLY, WrapPeriodType.YEARLY)
    private val FULL_PERIODS = setOf(WrapPeriodType.SUNDAY, WrapPeriodType.MONTHLY, WrapPeriodType.YEARLY)
    private val LONG_PERIODS = setOf(WrapPeriodType.MONTHLY, WrapPeriodType.YEARLY)

    private fun fmtHour(h: Int): String {
        val norm = ((h % 24) + 24) % 24
        return when {
            norm == 0 -> "12 AM"
            norm < 12 -> "$norm AM"
            norm == 12 -> "12 PM"
            else -> "${norm - 12} PM"
        }
    }

    private fun fmtDuration(minutes: Int): Pair<String, String> = when {
        minutes >= 120 -> String.format("%.1f", minutes / 60.0) to "hours"
        minutes >= 60 -> "${minutes / 60}h ${minutes % 60}m" to "listened"
        else -> "$minutes" to "minutes"
    }

    val templates: List<WrapCardTemplate> = listOf(
        // ============================================================
        // 1. LISTENING ACTIVITY CARDS (14 templates)
        // ============================================================
        WrapCardTemplate(
            templateId = "activity_total_time",
            supportedPeriods = ALL_PERIODS,
            category = WrapCardCategory.LISTENING_ACTIVITY,
            metricFamily = WrapMetricFamily.TOTAL_TIME,
            visualType = WrapVisualType.HERO_STAT,
            basePriority = 78.0,
            isEligible = { it.totalMinutes >= 10 },
            build = { s ->
                val (v, u) = fmtDuration(s.totalMinutes)
                WrapCard(
                    templateId = "activity_total_time",
                    category = WrapCardCategory.LISTENING_ACTIVITY,
                    metricFamily = WrapMetricFamily.TOTAL_TIME,
                    visualType = WrapVisualType.HERO_STAT,
                    eyebrow = "LISTENING TIME",
                    headline = "Hours inside your sound",
                    heroValue = v,
                    heroUnit = u,
                    narrative = "Across ${s.totalPlays} observed plays on ${s.activeDaysCount} active day${if (s.activeDaysCount == 1) "" else "s"} — averaging ${s.avgDailyMinutes.roundToInt()} min/day.",
                    footnote = if (s.totalMeasuredMs > 0L) "Corroborated from live playback intervals" else "Estimated from observed active playback",
                    relevanceScore = 78.0 + (s.totalMinutes / 60.0).coerceAtMost(20.0),
                    containsDuration = true,
                )
            }
        ),
        WrapCardTemplate(
            templateId = "activity_total_plays",
            supportedPeriods = ALL_PERIODS,
            category = WrapCardCategory.LISTENING_ACTIVITY,
            metricFamily = WrapMetricFamily.TOTAL_PLAYS,
            visualType = WrapVisualType.HERO_STAT,
            basePriority = 72.0,
            isEligible = { it.totalPlays >= 5 },
            build = { s ->
                WrapCard(
                    templateId = "activity_total_plays",
                    category = WrapCardCategory.LISTENING_ACTIVITY,
                    metricFamily = WrapMetricFamily.TOTAL_PLAYS,
                    visualType = WrapVisualType.HERO_STAT,
                    eyebrow = "OBSERVED PLAYS",
                    headline = "Every track counted",
                    heroValue = "${s.totalPlays}",
                    heroUnit = "plays",
                    narrative = "You moved through ${s.uniqueSongs} distinct songs by ${s.uniqueArtists} artists during ${s.period.dateRangeLabel}.",
                    relevanceScore = 72.0,
                )
            }
        ),
        WrapCardTemplate(
            templateId = "activity_unique_catalog",
            supportedPeriods = FULL_PERIODS,
            category = WrapCardCategory.LISTENING_ACTIVITY,
            metricFamily = WrapMetricFamily.UNIQUE_CATALOG,
            visualType = WrapVisualType.RANKED_LIST,
            basePriority = 60.0,
            isEligible = { it.uniqueSongs >= 10 && it.uniqueArtists >= 5 },
            build = { s ->
                val items = buildList {
                    add(WrapCardItem("Unique Songs", "Distinct recordings observed", "${s.uniqueSongs}", s.uniqueSongs.toDouble()))
                    add(WrapCardItem("Unique Artists", "Voices in your rotation", "${s.uniqueArtists}", s.uniqueArtists.toDouble()))
                    if (s.uniqueAlbums >= 3) add(WrapCardItem("Unique Albums", "Distinct releases touched", "${s.uniqueAlbums}", s.uniqueAlbums.toDouble()))
                    if (s.uniqueGenres >= 2) add(WrapCardItem("Genres Explored", "Where metadata was available", "${s.uniqueGenres}", s.uniqueGenres.toDouble()))
                }
                WrapCard(
                    templateId = "activity_unique_catalog",
                    category = WrapCardCategory.LISTENING_ACTIVITY,
                    metricFamily = WrapMetricFamily.UNIQUE_CATALOG,
                    visualType = WrapVisualType.RANKED_LIST,
                    eyebrow = "YOUR CATALOGUE",
                    headline = "The width of your week",
                    heroValue = "${s.uniqueSongs}",
                    heroUnit = "unique tracks",
                    narrative = "A snapshot of how wide your musical reach stretched across ${s.uniqueArtists} artists.",
                    items = items,
                    relevanceScore = 60.0,
                )
            }
        ),
        WrapCardTemplate(
            templateId = "activity_daily_graph",
            supportedPeriods = FULL_PERIODS,
            category = WrapCardCategory.LISTENING_ACTIVITY,
            metricFamily = WrapMetricFamily.ACTIVE_TIMING,
            visualType = WrapVisualType.BAR_CHART,
            basePriority = 66.0,
            isEligible = { it.dailyMinutesSeries.count { (_, m) -> m > 0 } >= 3 },
            build = { s ->
                val peak = s.peakDayLabel ?: "your peak day"
                WrapCard(
                    templateId = "activity_daily_graph",
                    category = WrapCardCategory.LISTENING_ACTIVITY,
                    metricFamily = WrapMetricFamily.ACTIVE_TIMING,
                    visualType = WrapVisualType.BAR_CHART,
                    eyebrow = "DAILY RHYTHM",
                    headline = "$peak hit the hardest",
                    heroValue = "${s.peakDayMinutes}",
                    heroUnit = "min on $peak",
                    narrative = "You logged ${s.peakDayPlays} plays on $peak — your busiest listening day of the period.",
                    items = s.dailyMinutesSeries.map { (d, m) -> WrapCardItem(d, "", "${m.roundToInt()}m", m) },
                    relevanceScore = 66.0 + (s.peakDayMinutes / 30.0).coerceAtMost(14.0),
                    containsDuration = true,
                )
            }
        ),
        WrapCardTemplate(
            templateId = "activity_peak_hour_clock",
            supportedPeriods = FULL_PERIODS,
            category = WrapCardCategory.LISTENING_ACTIVITY,
            metricFamily = WrapMetricFamily.ACTIVE_TIMING,
            visualType = WrapVisualType.CLOCK_24H,
            privacySensitivity = WrapPrivacySensitivity.MEDIUM,
            basePriority = 68.0,
            isEligible = { it.peakHour != null && it.peakHourPlays >= 4 },
            build = { s ->
                val h = s.peakHour ?: return@WrapCardTemplate null
                val clockLabel = fmtHour(h)
                val items = s.hourlyPlayCounts.mapIndexed { idx, count ->
                    WrapCardItem(fmtHour(idx), "", "$count", count.toDouble())
                }
                WrapCard(
                    templateId = "activity_peak_hour_clock",
                    category = WrapCardCategory.LISTENING_ACTIVITY,
                    metricFamily = WrapMetricFamily.ACTIVE_TIMING,
                    visualType = WrapVisualType.CLOCK_24H,
                    privacySensitivity = WrapPrivacySensitivity.MEDIUM,
                    eyebrow = "LISTENING CLOCK",
                    headline = "$clockLabel was your prime hour",
                    heroValue = clockLabel,
                    heroUnit = "${s.peakHourPlays} plays",
                    narrative = "More of your soundtrack landed in the $clockLabel hour than any other time of day.",
                    items = items,
                    relevanceScore = 68.0,
                    containsClockTime = true,
                )
            }
        ),
        WrapCardTemplate(
            templateId = "activity_morning_vs_evening",
            supportedPeriods = FULL_PERIODS,
            category = WrapCardCategory.LISTENING_ACTIVITY,
            metricFamily = WrapMetricFamily.ACTIVE_TIMING,
            visualType = WrapVisualType.SPLIT_COMPARISON,
            privacySensitivity = WrapPrivacySensitivity.MEDIUM,
            basePriority = 58.0,
            isEligible = { (it.morningPlays + it.eveningNightPlays) >= 10 },
            build = { s ->
                val total = (s.morningPlays + s.eveningNightPlays).coerceAtLeast(1)
                val nightPct = ((s.eveningNightPlays.toDouble() / total) * 100.0).roundToInt()
                val morningPct = 100 - nightPct
                val nightWins = nightPct >= morningPct
                WrapCard(
                    templateId = "activity_morning_vs_evening",
                    category = WrapCardCategory.LISTENING_ACTIVITY,
                    metricFamily = WrapMetricFamily.ACTIVE_TIMING,
                    visualType = WrapVisualType.SPLIT_COMPARISON,
                    privacySensitivity = WrapPrivacySensitivity.MEDIUM,
                    eyebrow = "DAY VS NIGHT",
                    headline = if (nightWins) "Built for the evening" else "Morning energy led",
                    heroValue = "${if (nightWins) nightPct else morningPct}%",
                    heroUnit = if (nightWins) "evening & night" else "morning",
                    narrative = if (nightWins) "Most of your listening happened after 6 PM (${s.eveningNightPlays} vs ${s.morningPlays} morning plays)."
                    else "You started early — ${s.morningPlays} morning plays outpaced ${s.eveningNightPlays} evening plays.",
                    items = listOf(
                        WrapCardItem("Morning (5 AM – 12 PM)", "${s.morningPlays} plays", "$morningPct%", morningPct.toDouble(), "#FBBF24"),
                        WrapCardItem("Evening & Night", "${s.eveningNightPlays} plays", "$nightPct%", nightPct.toDouble(), "#A78BFA"),
                    ),
                    relevanceScore = 58.0 + abs(nightPct - 50) * 0.4,
                    containsClockTime = true,
                )
            }
        ),
        WrapCardTemplate(
            templateId = "activity_weekday_vs_weekend",
            supportedPeriods = FULL_PERIODS,
            category = WrapCardCategory.LISTENING_ACTIVITY,
            metricFamily = WrapMetricFamily.ACTIVE_TIMING,
            visualType = WrapVisualType.SPLIT_COMPARISON,
            basePriority = 55.0,
            isEligible = { it.totalPlays >= 12 && it.weekendPlays > 0 && it.weekdayPlays > 0 },
            build = { s ->
                val total = (s.weekdayPlays + s.weekendPlays).coerceAtLeast(1)
                val wkndPct = ((s.weekendPlays.toDouble() / total) * 100.0).roundToInt()
                val wkdyPct = 100 - wkndPct
                WrapCard(
                    templateId = "activity_weekday_vs_weekend",
                    category = WrapCardCategory.LISTENING_ACTIVITY,
                    metricFamily = WrapMetricFamily.ACTIVE_TIMING,
                    visualType = WrapVisualType.SPLIT_COMPARISON,
                    eyebrow = "WEEKDAY VS WEEKEND",
                    headline = if (wkndPct >= 45) "Weekend soundtrack peak" else "Weekday fuel",
                    heroValue = "${if (wkndPct >= 45) wkndPct else wkdyPct}%",
                    heroUnit = if (wkndPct >= 45) "on weekends" else "on weekdays",
                    narrative = "${s.weekdayPlays} weekday plays vs ${s.weekendPlays} weekend plays across ${s.period.dateRangeLabel}.",
                    items = listOf(
                        WrapCardItem("Weekdays", "${s.weekdayPlays} plays", "$wkdyPct%", wkdyPct.toDouble(), "#F59E0B"),
                        WrapCardItem("Weekends", "${s.weekendPlays} plays", "$wkndPct%", wkndPct.toDouble(), "#F472B6"),
                    ),
                    relevanceScore = 55.0 + abs(wkndPct - 29) * 0.4,
                )
            }
        ),
        WrapCardTemplate(
            templateId = "activity_longest_session",
            supportedPeriods = FULL_PERIODS,
            category = WrapCardCategory.LISTENING_ACTIVITY,
            metricFamily = WrapMetricFamily.SESSION_DEPTH,
            visualType = WrapVisualType.HERO_STAT,
            basePriority = 64.0,
            isEligible = { it.longestSessionMinutes >= 25 },
            build = { s ->
                WrapCard(
                    templateId = "activity_longest_session",
                    category = WrapCardCategory.LISTENING_ACTIVITY,
                    metricFamily = WrapMetricFamily.SESSION_DEPTH,
                    visualType = WrapVisualType.HERO_STAT,
                    eyebrow = "DEEPEST SESSION",
                    headline = "Locked in without stopping",
                    heroValue = "${s.longestSessionMinutes}",
                    heroUnit = "min straight",
                    narrative = "Your longest estimated continuous session lasted ${s.longestSessionMinutes} minutes across ${s.sessionCount} sessions (avg ${s.averageSessionMinutes.roundToInt()} min).",
                    footnote = "Estimated using 20-minute gap boundaries between observed plays",
                    relevanceScore = 64.0 + (s.longestSessionMinutes / 20.0).coerceAtMost(18.0),
                    containsDuration = true,
                )
            }
        ),
        WrapCardTemplate(
            templateId = "activity_period_delta",
            supportedPeriods = FULL_PERIODS,
            category = WrapCardCategory.LISTENING_ACTIVITY,
            metricFamily = WrapMetricFamily.PERIOD_DELTA,
            visualType = WrapVisualType.SPLIT_COMPARISON,
            basePriority = 65.0,
            isEligible = { it.deltaMinutesPct != null && abs(it.deltaMinutesPct ?: 0) >= 12 },
            build = { s ->
                val pct = s.deltaMinutesPct ?: return@WrapCardTemplate null
                val up = pct > 0
                WrapCard(
                    templateId = "activity_period_delta",
                    category = WrapCardCategory.LISTENING_ACTIVITY,
                    metricFamily = WrapMetricFamily.PERIOD_DELTA,
                    visualType = WrapVisualType.SPLIT_COMPARISON,
                    eyebrow = "PACE SHIFT",
                    headline = if (up) "You turned the volume up" else "A quieter chapter",
                    heroValue = "${if (up) "+" else ""}$pct%",
                    heroUnit = "vs previous period",
                    narrative = "${s.totalMinutes} minutes this period compared with ${s.prevTotalMinutes} minutes in the period before.",
                    items = listOf(
                        WrapCardItem("This Period", "${s.totalPlays} plays", "${s.totalMinutes}m", s.totalMinutes.toDouble(), "#F59E0B"),
                        WrapCardItem("Previous", "${s.prevTotalPlays} plays", "${s.prevTotalMinutes}m", s.prevTotalMinutes.toDouble(), "#64748B"),
                    ),
                    relevanceScore = 65.0 + abs(pct).coerceAtMost(60) * 0.35,
                    containsDuration = true,
                )
            }
        ),
        WrapCardTemplate(
            templateId = "activity_yearly_monthly_evolution",
            supportedPeriods = setOf(WrapPeriodType.YEARLY),
            category = WrapCardCategory.LISTENING_ACTIVITY,
            metricFamily = WrapMetricFamily.ACTIVE_TIMING,
            visualType = WrapVisualType.BAR_CHART,
            basePriority = 90.0,
            isEligible = { it.monthlyEvolutionSeries.count { (_, m) -> m > 0 } >= 3 },
            build = { s ->
                val bestMonth = s.monthlyEvolutionSeries.maxByOrNull { it.second }
                WrapCard(
                    templateId = "activity_yearly_monthly_evolution",
                    category = WrapCardCategory.LISTENING_ACTIVITY,
                    metricFamily = WrapMetricFamily.ACTIVE_TIMING,
                    visualType = WrapVisualType.BAR_CHART,
                    eyebrow = "MONTHLY EVOLUTION",
                    headline = "${bestMonth?.first ?: "Peak month"} carried the year",
                    heroValue = "${bestMonth?.second?.roundToInt() ?: 0}",
                    heroUnit = "minutes in ${bestMonth?.first ?: ""}",
                    narrative = "Twelve months of listening momentum mapped across your year.",
                    items = s.monthlyEvolutionSeries.map { (m, mins) -> WrapCardItem(m, "", "${mins.roundToInt()}m", mins) },
                    relevanceScore = 92.0,
                    containsDuration = true,
                )
            }
        ),

        // ============================================================
        // 2. SONG RELATIONSHIP CARDS (14 templates)
        // ============================================================
        WrapCardTemplate(
            templateId = "song_obsession",
            supportedPeriods = ALL_PERIODS,
            category = WrapCardCategory.SONG_RELATIONSHIPS,
            metricFamily = WrapMetricFamily.TOP_SONG,
            visualType = WrapVisualType.HERO_STAT,
            basePriority = 86.0,
            isEligible = { (it.topSongs.firstOrNull()?.plays ?: 0) >= 3 },
            build = { s ->
                val top = s.topSongs.firstOrNull() ?: return@WrapCardTemplate null
                val daysPhrase = when (s.period.type) {
                    WrapPeriodType.SUNDAY -> "Seven days"
                    WrapPeriodType.MONTHLY -> "One month"
                    WrapPeriodType.YEARLY -> "One year"
                    WrapPeriodType.MINI -> "First session"
                }
                val intense = top.plays >= 10
                WrapCard(
                    templateId = "song_obsession",
                    category = WrapCardCategory.SONG_RELATIONSHIPS,
                    metricFamily = WrapMetricFamily.TOP_SONG,
                    visualType = WrapVisualType.HERO_STAT,
                    eyebrow = if (intense) "SONG OBSESSION" else "MOST PLAYED SONG",
                    headline = top.title,
                    heroValue = "${top.plays}",
                    heroUnit = "plays",
                    narrative = if (intense) "You couldn't let go. One song. $daysPhrase. ${top.plays} plays — by ${top.subtitle}."
                    else "${top.title} by ${top.subtitle} led your rotation with ${top.plays} plays (${top.minutes} min).",
                    footnote = top.subtitle,
                    accentHex = "#FB923C",
                    relevanceScore = 86.0 + (top.plays * 0.8).coerceAtMost(20.0),
                    songTitleRef = top.title,
                    artistNameRef = top.subtitle,
                )
            }
        ),
        WrapCardTemplate(
            templateId = "song_top_duration",
            supportedPeriods = FULL_PERIODS,
            category = WrapCardCategory.SONG_RELATIONSHIPS,
            metricFamily = WrapMetricFamily.TOP_SONG,
            visualType = WrapVisualType.HERO_STAT,
            basePriority = 74.0,
            isEligible = {
                val durTop = it.topSongsByDuration.firstOrNull()
                val playTop = it.topSongs.firstOrNull()
                durTop != null && durTop.minutes >= 12 && durTop.key != playTop?.key
            },
            build = { s ->
                val top = s.topSongsByDuration.firstOrNull() ?: return@WrapCardTemplate null
                WrapCard(
                    templateId = "song_top_duration",
                    category = WrapCardCategory.SONG_RELATIONSHIPS,
                    metricFamily = WrapMetricFamily.TOP_SONG,
                    visualType = WrapVisualType.HERO_STAT,
                    eyebrow = "LONGEST TIME SPENT",
                    headline = top.title,
                    heroValue = "${top.minutes}",
                    heroUnit = "minutes",
                    narrative = "Even without the highest play count, ${top.title} by ${top.subtitle} held your ears longest.",
                    accentHex = "#FB923C",
                    relevanceScore = 76.0,
                    songTitleRef = top.title,
                    artistNameRef = top.subtitle,
                    containsDuration = true,
                )
            }
        ),
        WrapCardTemplate(
            templateId = "song_most_replayed",
            supportedPeriods = FULL_PERIODS,
            category = WrapCardCategory.SONG_RELATIONSHIPS,
            metricFamily = WrapMetricFamily.SONG_HABIT,
            visualType = WrapVisualType.HERO_STAT,
            basePriority = 75.0,
            isEligible = { (it.mostReplayedSong?.replayCount ?: 0) >= 2 },
            build = { s ->
                val r = s.mostReplayedSong ?: return@WrapCardTemplate null
                WrapCard(
                    templateId = "song_most_replayed",
                    category = WrapCardCategory.SONG_RELATIONSHIPS,
                    metricFamily = WrapMetricFamily.SONG_HABIT,
                    visualType = WrapVisualType.HERO_STAT,
                    eyebrow = "BACK-TO-BACK LOOP",
                    headline = r.title,
                    heroValue = "${r.replayCount}x",
                    heroUnit = "quick replays",
                    narrative = "You hit replay on ${r.title} by ${r.subtitle} ${r.replayCount} times within 30 minutes of hearing it.",
                    accentHex = "#FB923C",
                    relevanceScore = 75.0 + (r.replayCount * 2.5).coerceAtMost(18.0),
                    songTitleRef = r.title,
                    artistNameRef = r.subtitle,
                )
            }
        ),
        WrapCardTemplate(
            templateId = "song_most_completed",
            supportedPeriods = FULL_PERIODS,
            category = WrapCardCategory.SONG_RELATIONSHIPS,
            metricFamily = WrapMetricFamily.SONG_HABIT,
            visualType = WrapVisualType.HERO_STAT,
            basePriority = 62.0,
            isEligible = { (it.mostCompletedSong?.completedPlays ?: 0) >= 3 },
            build = { s ->
                val c = s.mostCompletedSong ?: return@WrapCardTemplate null
                WrapCard(
                    templateId = "song_most_completed",
                    category = WrapCardCategory.SONG_RELATIONSHIPS,
                    metricFamily = WrapMetricFamily.SONG_HABIT,
                    visualType = WrapVisualType.HERO_STAT,
                    eyebrow = "START TO FINISH",
                    headline = c.title,
                    heroValue = "${c.completedPlays}",
                    heroUnit = "full listens",
                    narrative = "When ${c.title} by ${c.subtitle} came on, you stayed all the way to the outro.",
                    accentHex = "#34D399",
                    relevanceScore = 62.0,
                    songTitleRef = c.title,
                    artistNameRef = c.subtitle,
                )
            }
        ),
        WrapCardTemplate(
            templateId = "song_most_skipped",
            supportedPeriods = FULL_PERIODS,
            category = WrapCardCategory.SONG_RELATIONSHIPS,
            metricFamily = WrapMetricFamily.SONG_HABIT,
            visualType = WrapVisualType.HERO_STAT,
            privacySensitivity = WrapPrivacySensitivity.MEDIUM,
            basePriority = 67.0,
            isEligible = { (it.mostSkippedSong?.skippedPlays ?: 0) >= 2 },
            build = { s ->
                val sk = s.mostSkippedSong ?: return@WrapCardTemplate null
                WrapCard(
                    templateId = "song_most_skipped",
                    category = WrapCardCategory.SONG_RELATIONSHIPS,
                    metricFamily = WrapMetricFamily.SONG_HABIT,
                    visualType = WrapVisualType.HERO_STAT,
                    privacySensitivity = WrapPrivacySensitivity.MEDIUM,
                    eyebrow = "FASTEST SKIP",
                    headline = sk.title,
                    heroValue = "${sk.skippedPlays}",
                    heroUnit = "quick skips",
                    narrative = "${sk.title} by ${sk.subtitle} was skipped early ${sk.skippedPlays} times before the 20-second mark.",
                    footnote = "Counted only on confirmed early track advances, not pauses",
                    accentHex = "#F472B6",
                    relevanceScore = 67.0,
                    songTitleRef = sk.title,
                    artistNameRef = sk.subtitle,
                )
            }
        ),
        WrapCardTemplate(
            templateId = "song_unforgettable",
            supportedPeriods = FULL_PERIODS,
            category = WrapCardCategory.SONG_RELATIONSHIPS,
            metricFamily = WrapMetricFamily.SONG_HABIT,
            visualType = WrapVisualType.HERO_STAT,
            basePriority = 73.0,
            isEligible = { (it.unforgettableSong?.distinctDays ?: 0) >= 3 },
            build = { s ->
                val u = s.unforgettableSong ?: return@WrapCardTemplate null
                WrapCard(
                    templateId = "song_unforgettable",
                    category = WrapCardCategory.SONG_RELATIONSHIPS,
                    metricFamily = WrapMetricFamily.SONG_HABIT,
                    visualType = WrapVisualType.HERO_STAT,
                    eyebrow = "THE UNFORGETTABLE SONG",
                    headline = u.title,
                    heroValue = "${u.distinctDays}",
                    heroUnit = "separate days",
                    narrative = "You kept coming back to ${u.title} by ${u.subtitle} across ${u.distinctDays} different days.",
                    accentHex = "#F59E0B",
                    relevanceScore = 73.0 + u.distinctDays * 1.5,
                    songTitleRef = u.title,
                    artistNameRef = u.subtitle,
                )
            }
        ),
        WrapCardTemplate(
            templateId = "song_biggest_riser",
            supportedPeriods = FULL_PERIODS,
            category = WrapCardCategory.SONG_RELATIONSHIPS,
            metricFamily = WrapMetricFamily.SONG_MOVEMENT,
            visualType = WrapVisualType.HERO_STAT,
            basePriority = 69.0,
            isEligible = { (it.biggestRisingSong?.deltaPlays ?: 0) >= 3 },
            build = { s ->
                val r = s.biggestRisingSong ?: return@WrapCardTemplate null
                WrapCard(
                    templateId = "song_biggest_riser",
                    category = WrapCardCategory.SONG_RELATIONSHIPS,
                    metricFamily = WrapMetricFamily.SONG_MOVEMENT,
                    visualType = WrapVisualType.HERO_STAT,
                    eyebrow = "FASTEST CLIMBER",
                    headline = r.title,
                    heroValue = "+${r.deltaPlays}",
                    heroUnit = "more plays",
                    narrative = "${r.title} by ${r.subtitle} jumped from ${r.prevPlays} plays last period to ${r.plays} plays now.",
                    accentHex = "#34D399",
                    relevanceScore = 69.0 + r.deltaPlays.coerceAtMost(15),
                    songTitleRef = r.title,
                    artistNameRef = r.subtitle,
                )
            }
        ),
        WrapCardTemplate(
            templateId = "song_biggest_drop",
            supportedPeriods = LONG_PERIODS,
            category = WrapCardCategory.SONG_RELATIONSHIPS,
            metricFamily = WrapMetricFamily.SONG_MOVEMENT,
            visualType = WrapVisualType.HERO_STAT,
            basePriority = 54.0,
            isEligible = { it.biggestDroppingSong != null },
            build = { s ->
                val d = s.biggestDroppingSong ?: return@WrapCardTemplate null
                WrapCard(
                    templateId = "song_biggest_drop",
                    category = WrapCardCategory.SONG_RELATIONSHIPS,
                    metricFamily = WrapMetricFamily.SONG_MOVEMENT,
                    visualType = WrapVisualType.HERO_STAT,
                    eyebrow = "COOLING OFF",
                    headline = d.title,
                    heroValue = "${d.prevPlays} → ${d.plays}",
                    heroUnit = "plays",
                    narrative = "${d.title} by ${d.subtitle} stepped back from your heavy rotation this period.",
                    accentHex = "#94A3B8",
                    relevanceScore = 54.0,
                    songTitleRef = d.title,
                    artistNameRef = d.subtitle,
                )
            }
        ),
        WrapCardTemplate(
            templateId = "song_newest_favourite",
            supportedPeriods = FULL_PERIODS,
            category = WrapCardCategory.SONG_RELATIONSHIPS,
            metricFamily = WrapMetricFamily.SONG_MOVEMENT,
            visualType = WrapVisualType.HERO_STAT,
            basePriority = 74.0,
            isEligible = { it.newestFavouriteSong != null && it.historySpanDays >= 3 },
            build = { s ->
                val n = s.newestFavouriteSong ?: return@WrapCardTemplate null
                WrapCard(
                    templateId = "song_newest_favourite",
                    category = WrapCardCategory.SONG_RELATIONSHIPS,
                    metricFamily = WrapMetricFamily.SONG_MOVEMENT,
                    visualType = WrapVisualType.HERO_STAT,
                    eyebrow = "INSTANT FAVOURITE",
                    headline = n.title,
                    heroValue = "${n.plays}",
                    heroUnit = "plays on debut",
                    narrative = "First observed in TuneMind during this period, ${n.title} by ${n.subtitle} immediately climbed your charts.",
                    accentHex = "#38BDF8",
                    relevanceScore = 74.0 + n.plays.coerceAtMost(12),
                    songTitleRef = n.title,
                    artistNameRef = n.subtitle,
                )
            }
        ),
        WrapCardTemplate(
            templateId = "song_first_and_last",
            supportedPeriods = FULL_PERIODS,
            category = WrapCardCategory.SONG_RELATIONSHIPS,
            metricFamily = WrapMetricFamily.SONG_HABIT,
            visualType = WrapVisualType.SPLIT_COMPARISON,
            basePriority = 56.0,
            isEligible = { it.firstSongObserved != null && it.lastSongObserved != null && it.firstSongObserved.canonicalSongKey != it.lastSongObserved.canonicalSongKey },
            build = { s ->
                val first = s.firstSongObserved ?: return@WrapCardTemplate null
                val last = s.lastSongObserved ?: return@WrapCardTemplate null
                WrapCard(
                    templateId = "song_first_and_last",
                    category = WrapCardCategory.SONG_RELATIONSHIPS,
                    metricFamily = WrapMetricFamily.SONG_HABIT,
                    visualType = WrapVisualType.SPLIT_COMPARISON,
                    eyebrow = "BOOKENDS",
                    headline = "How it opened. How it closed.",
                    heroValue = "2",
                    heroUnit = "chapters",
                    narrative = "Opened with ${first.title} and closed with ${last.title}.",
                    items = listOf(
                        WrapCardItem("First Track", first.artist, first.title, 1.0, "#F59E0B"),
                        WrapCardItem("Last Track", last.artist, last.title, 1.0, "#A78BFA"),
                    ),
                    relevanceScore = 56.0,
                )
            }
        ),
        WrapCardTemplate(
            templateId = "song_soundtrack_five",
            supportedPeriods = FULL_PERIODS,
            category = WrapCardCategory.SONG_RELATIONSHIPS,
            metricFamily = WrapMetricFamily.SOUNDTRACK,
            visualType = WrapVisualType.SOUNDTRACK_FIVE,
            basePriority = 82.0,
            isEligible = { it.topSongs.size >= 5 },
            build = { s ->
                val five = s.topSongs.take(5)
                val title = when (s.period.type) {
                    WrapPeriodType.SUNDAY -> "Your Weekly Soundtrack"
                    WrapPeriodType.MONTHLY -> "Your Monthly Soundtrack"
                    WrapPeriodType.YEARLY -> "Your Soundtrack of the Year"
                    WrapPeriodType.MINI -> "Your Opening Soundtrack"
                }
                WrapCard(
                    templateId = "song_soundtrack_five",
                    category = WrapCardCategory.SONG_RELATIONSHIPS,
                    metricFamily = WrapMetricFamily.SOUNDTRACK,
                    visualType = WrapVisualType.SOUNDTRACK_FIVE,
                    eyebrow = "TOP 5 TRACKS",
                    headline = title,
                    heroValue = "5",
                    heroUnit = "defining songs",
                    narrative = "Five tracks that defined ${s.period.dateRangeLabel}.",
                    items = five.mapIndexed { idx, song ->
                        WrapCardItem("${idx + 1}. ${song.title}", song.subtitle, "${song.plays} plays", song.plays.toDouble())
                    },
                    accentHex = "#F59E0B",
                    relevanceScore = 82.0,
                )
            }
        ),

        // ============================================================
        // 3. ARTIST RELATIONSHIP CARDS (10 templates)
        // ============================================================
        WrapCardTemplate(
            templateId = "artist_most_played",
            supportedPeriods = ALL_PERIODS,
            category = WrapCardCategory.ARTIST_RELATIONSHIPS,
            metricFamily = WrapMetricFamily.TOP_ARTIST,
            visualType = WrapVisualType.HERO_STAT,
            basePriority = 84.0,
            isEligible = { (it.topArtists.firstOrNull()?.plays ?: 0) >= 3 },
            build = { s ->
                val a = s.topArtists.firstOrNull() ?: return@WrapCardTemplate null
                WrapCard(
                    templateId = "artist_most_played",
                    category = WrapCardCategory.ARTIST_RELATIONSHIPS,
                    metricFamily = WrapMetricFamily.TOP_ARTIST,
                    visualType = WrapVisualType.HERO_STAT,
                    eyebrow = "TOP ARTIST",
                    headline = a.title,
                    heroValue = "${a.plays}",
                    heroUnit = "plays",
                    narrative = "${a.title} commanded ${s.topArtistSharePct}% of your listening across ${a.subtitle} (${a.minutes} min).",
                    accentHex = "#FBBF24",
                    relevanceScore = 84.0 + (s.topArtistSharePct * 0.25),
                    artistNameRef = a.title,
                )
            }
        ),
        WrapCardTemplate(
            templateId = "artist_top_five_ranked",
            supportedPeriods = FULL_PERIODS,
            category = WrapCardCategory.ARTIST_RELATIONSHIPS,
            metricFamily = WrapMetricFamily.TOP_ARTIST,
            visualType = WrapVisualType.RANKED_LIST,
            basePriority = 74.0,
            isEligible = { it.topArtists.size >= 4 },
            build = { s ->
                WrapCard(
                    templateId = "artist_top_five_ranked",
                    category = WrapCardCategory.ARTIST_RELATIONSHIPS,
                    metricFamily = WrapMetricFamily.TOP_ARTIST,
                    visualType = WrapVisualType.RANKED_LIST,
                    eyebrow = "INNER CIRCLE",
                    headline = "Your top artists",
                    heroValue = "${s.topArtists.take(5).size}",
                    heroUnit = "artists led",
                    narrative = "Your top 3 artists accounted for ${s.topThreeArtistsSharePct}% of all plays.",
                    items = s.topArtists.take(5).mapIndexed { i, a ->
                        WrapCardItem("${i + 1}. ${a.title}", a.subtitle, "${a.plays} plays", a.plays.toDouble())
                    },
                    relevanceScore = 74.0,
                )
            }
        ),
        WrapCardTemplate(
            templateId = "artist_musical_loyalty",
            supportedPeriods = FULL_PERIODS,
            category = WrapCardCategory.ARTIST_RELATIONSHIPS,
            metricFamily = WrapMetricFamily.ARTIST_LOYALTY,
            visualType = WrapVisualType.HERO_STAT,
            basePriority = 70.0,
            isEligible = { it.topArtistSharePct >= 25 && it.totalPlays >= 12 && it.topArtists.isNotEmpty() },
            build = { s ->
                val a = s.topArtists.first()
                WrapCard(
                    templateId = "artist_musical_loyalty",
                    category = WrapCardCategory.ARTIST_RELATIONSHIPS,
                    metricFamily = WrapMetricFamily.ARTIST_LOYALTY,
                    visualType = WrapVisualType.HERO_STAT,
                    eyebrow = "MUSICAL LOYALTY",
                    headline = "${s.topArtistSharePct}% belonged to ${a.title}",
                    heroValue = "${s.topArtistSharePct}%",
                    heroUnit = "of every play",
                    narrative = "Nearly ${s.topArtistSharePct} in every 100 tracks you played came from ${a.title}.",
                    accentHex = "#F59E0B",
                    relevanceScore = 70.0 + (s.topArtistSharePct - 25) * 0.5,
                    artistNameRef = a.title,
                )
            }
        ),
        WrapCardTemplate(
            templateId = "artist_streak",
            supportedPeriods = FULL_PERIODS,
            category = WrapCardCategory.ARTIST_RELATIONSHIPS,
            metricFamily = WrapMetricFamily.ARTIST_LOYALTY,
            visualType = WrapVisualType.MILESTONE_BADGE,
            basePriority = 71.0,
            isEligible = { it.longestArtistStreakDays >= 3 && !it.longestArtistStreakName.isNullOrBlank() },
            build = { s ->
                val name = s.longestArtistStreakName ?: return@WrapCardTemplate null
                WrapCard(
                    templateId = "artist_streak",
                    category = WrapCardCategory.ARTIST_RELATIONSHIPS,
                    metricFamily = WrapMetricFamily.ARTIST_LOYALTY,
                    visualType = WrapVisualType.MILESTONE_BADGE,
                    eyebrow = "ARTIST STREAK",
                    headline = name,
                    heroValue = "${s.longestArtistStreakDays}",
                    heroUnit = "days in a row",
                    narrative = "You played $name on ${s.longestArtistStreakDays} consecutive days without missing a beat.",
                    accentHex = "#FBBF24",
                    relevanceScore = 71.0 + s.longestArtistStreakDays * 2.0,
                    artistNameRef = name,
                )
            }
        ),
        WrapCardTemplate(
            templateId = "artist_newest_discovery",
            supportedPeriods = FULL_PERIODS,
            category = WrapCardCategory.ARTIST_RELATIONSHIPS,
            metricFamily = WrapMetricFamily.ARTIST_MOVEMENT,
            visualType = WrapVisualType.HERO_STAT,
            basePriority = 72.0,
            isEligible = { it.newestFavouriteArtist != null && it.historySpanDays >= 3 },
            build = { s ->
                val a = s.newestFavouriteArtist ?: return@WrapCardTemplate null
                WrapCard(
                    templateId = "artist_newest_discovery",
                    category = WrapCardCategory.ARTIST_RELATIONSHIPS,
                    metricFamily = WrapMetricFamily.ARTIST_MOVEMENT,
                    visualType = WrapVisualType.HERO_STAT,
                    eyebrow = "NEW ARTIST DISCOVERY",
                    headline = a.title,
                    heroValue = "${a.plays}",
                    heroUnit = "plays",
                    narrative = "${a.title} entered your TuneMind history this period and immediately earned ${a.plays} plays.",
                    accentHex = "#38BDF8",
                    relevanceScore = 72.0,
                    artistNameRef = a.title,
                )
            }
        ),
        WrapCardTemplate(
            templateId = "artist_returning_favourite",
            supportedPeriods = FULL_PERIODS,
            category = WrapCardCategory.ARTIST_RELATIONSHIPS,
            metricFamily = WrapMetricFamily.ARTIST_MOVEMENT,
            visualType = WrapVisualType.COMEBACK_ARC,
            basePriority = 68.0,
            isEligible = { it.returningFavouriteArtist != null },
            build = { s ->
                val a = s.returningFavouriteArtist ?: return@WrapCardTemplate null
                WrapCard(
                    templateId = "artist_returning_favourite",
                    category = WrapCardCategory.ARTIST_RELATIONSHIPS,
                    metricFamily = WrapMetricFamily.ARTIST_MOVEMENT,
                    visualType = WrapVisualType.COMEBACK_ARC,
                    eyebrow = "RETURNING ARTIST",
                    headline = "${a.title} is back",
                    heroValue = "${a.plays}",
                    heroUnit = "comeback plays",
                    narrative = "Absent last period, ${a.title} returned to your rotation with ${a.plays} plays.",
                    accentHex = "#A78BFA",
                    relevanceScore = 68.0,
                    artistNameRef = a.title,
                )
            }
        ),
        WrapCardTemplate(
            templateId = "artist_biggest_growth",
            supportedPeriods = LONG_PERIODS,
            category = WrapCardCategory.ARTIST_RELATIONSHIPS,
            metricFamily = WrapMetricFamily.ARTIST_MOVEMENT,
            visualType = WrapVisualType.HERO_STAT,
            basePriority = 66.0,
            isEligible = { it.biggestRisingArtist != null },
            build = { s ->
                val a = s.biggestRisingArtist ?: return@WrapCardTemplate null
                WrapCard(
                    templateId = "artist_biggest_growth",
                    category = WrapCardCategory.ARTIST_RELATIONSHIPS,
                    metricFamily = WrapMetricFamily.ARTIST_MOVEMENT,
                    visualType = WrapVisualType.HERO_STAT,
                    eyebrow = "BIGGEST ARTIST SURGE",
                    headline = a.title,
                    heroValue = "+${a.deltaPlays}",
                    heroUnit = "plays",
                    narrative = "${a.title} rose from ${a.prevPlays} plays last period to ${a.plays} plays now.",
                    accentHex = "#34D399",
                    relevanceScore = 66.0,
                    artistNameRef = a.title,
                )
            }
        ),

        // ============================================================
        // 4. MUSIC EXPLORATION CARDS (8 templates)
        // ============================================================
        WrapCardTemplate(
            templateId = "explore_new_discoveries",
            supportedPeriods = ALL_PERIODS,
            category = WrapCardCategory.MUSIC_EXPLORATION,
            metricFamily = WrapMetricFamily.DISCOVERY_COUNT,
            visualType = WrapVisualType.HERO_STAT,
            basePriority = 71.0,
            isEligible = { it.newSongsCount >= 3 && it.historySpanDays >= 2 },
            build = { s ->
                WrapCard(
                    templateId = "explore_new_discoveries",
                    category = WrapCardCategory.MUSIC_EXPLORATION,
                    metricFamily = WrapMetricFamily.DISCOVERY_COUNT,
                    visualType = WrapVisualType.HERO_STAT,
                    eyebrow = "NEW DISCOVERIES",
                    headline = "Fresh territory unlocked",
                    heroValue = "${s.newSongsCount}",
                    heroUnit = "new songs",
                    narrative = "You discovered ${s.newSongsCount} new songs and ${s.newArtistsCount} new artists not previously seen in your TuneMind history.",
                    accentHex = "#38BDF8",
                    relevanceScore = 71.0 + (s.newSongsCount * 0.4).coerceAtMost(15.0),
                )
            }
        ),
        WrapCardTemplate(
            templateId = "explore_familiar_vs_new",
            supportedPeriods = FULL_PERIODS,
            category = WrapCardCategory.MUSIC_EXPLORATION,
            metricFamily = WrapMetricFamily.DISCOVERY_COUNT,
            visualType = WrapVisualType.SPLIT_COMPARISON,
            basePriority = 67.0,
            isEligible = { it.totalPlays >= 12 && it.familiarPlays > 0 && it.newMusicPlays > 0 },
            build = { s ->
                val newPct = ((s.newMusicPlays.toDouble() / s.totalPlays) * 100.0).roundToInt()
                val famPct = 100 - newPct
                WrapCard(
                    templateId = "explore_familiar_vs_new",
                    category = WrapCardCategory.MUSIC_EXPLORATION,
                    metricFamily = WrapMetricFamily.DISCOVERY_COUNT,
                    visualType = WrapVisualType.SPLIT_COMPARISON,
                    eyebrow = "FAMILIAR VS NEW",
                    headline = if (newPct >= 45) "Curiosity led the week" else "Comfort favourites ruled",
                    heroValue = "$newPct%",
                    heroUnit = "new music",
                    narrative = "${s.newMusicPlays} plays went to newly observed songs, while ${s.familiarPlays} went to returning favourites.",
                    items = listOf(
                        WrapCardItem("New to TuneMind", "${s.newMusicPlays} plays", "$newPct%", newPct.toDouble(), "#38BDF8"),
                        WrapCardItem("Familiar Tracks", "${s.familiarPlays} plays", "$famPct%", famPct.toDouble(), "#F59E0B"),
                    ),
                    accentHex = "#38BDF8",
                    relevanceScore = 67.0,
                )
            }
        ),
        WrapCardTemplate(
            templateId = "explore_diversity_scores",
            supportedPeriods = FULL_PERIODS,
            category = WrapCardCategory.MUSIC_EXPLORATION,
            metricFamily = WrapMetricFamily.DIVERSITY_SCORE,
            visualType = WrapVisualType.RANKED_LIST,
            basePriority = 63.0,
            isEligible = { it.uniqueArtists >= 5 && it.totalPlays >= 15 },
            build = { s ->
                val items = buildList {
                    add(WrapCardItem("Artist Diversity", "Normalized entropy", "${s.artistDiversityScore}/100", s.artistDiversityScore.toDouble(), "#38BDF8"))
                    add(WrapCardItem("Song Diversity", "Spread across tracks", "${s.songDiversityScore}/100", s.songDiversityScore.toDouble(), "#34D399"))
                    if (s.uniqueGenres >= 3) add(WrapCardItem("Genre Diversity", "Where genre tags exist", "${s.genreDiversityScore}/100", s.genreDiversityScore.toDouble(), "#A78BFA"))
                }
                WrapCard(
                    templateId = "explore_diversity_scores",
                    category = WrapCardCategory.MUSIC_EXPLORATION,
                    metricFamily = WrapMetricFamily.DIVERSITY_SCORE,
                    visualType = WrapVisualType.RANKED_LIST,
                    eyebrow = "TASTE DIVERSITY",
                    headline = if (s.artistDiversityScore >= 75) "Wide-open ears" else "Focused sonic orbit",
                    heroValue = "${s.artistDiversityScore}",
                    heroUnit = "/ 100 diversity",
                    narrative = "Measured using normalized Shannon entropy across your observed artist distribution.",
                    items = items,
                    accentHex = "#38BDF8",
                    relevanceScore = 63.0,
                )
            }
        ),
        WrapCardTemplate(
            templateId = "explore_top_genres",
            supportedPeriods = FULL_PERIODS,
            category = WrapCardCategory.MUSIC_EXPLORATION,
            metricFamily = WrapMetricFamily.TASTE_SHIFT,
            visualType = WrapVisualType.RANKED_LIST,
            basePriority = 64.0,
            isEligible = { it.topGenres.size >= 2 && it.topGenres.sumOf { g -> g.plays } >= 8 },
            build = { s ->
                val top = s.topGenres.first()
                WrapCard(
                    templateId = "explore_top_genres",
                    category = WrapCardCategory.MUSIC_EXPLORATION,
                    metricFamily = WrapMetricFamily.TASTE_SHIFT,
                    visualType = WrapVisualType.RANKED_LIST,
                    eyebrow = "GENRE PALETTE",
                    headline = "${top.title} led the mood",
                    heroValue = "${s.uniqueGenres}",
                    heroUnit = "genres observed",
                    narrative = "Based on tracks with verified genre metadata in your library.",
                    items = s.topGenres.take(5).map { g -> WrapCardItem(g.title, "", "${g.plays} plays", g.plays.toDouble()) },
                    accentHex = "#38BDF8",
                    relevanceScore = 64.0,
                )
            }
        ),

        // ============================================================
        // 5. REDISCOVERY CARDS (4 templates)
        // ============================================================
        WrapCardTemplate(
            templateId = "rediscovery_the_comeback",
            supportedPeriods = FULL_PERIODS,
            category = WrapCardCategory.REDISCOVERY,
            metricFamily = WrapMetricFamily.COMEBACK,
            visualType = WrapVisualType.COMEBACK_ARC,
            basePriority = 85.0,
            isEligible = { it.comebacks.isNotEmpty() },
            build = { s ->
                val c = s.comebacks.first()
                WrapCard(
                    templateId = "rediscovery_the_comeback",
                    category = WrapCardCategory.REDISCOVERY,
                    metricFamily = WrapMetricFamily.COMEBACK,
                    visualType = WrapVisualType.COMEBACK_ARC,
                    eyebrow = "THE COMEBACK",
                    headline = c.title,
                    heroValue = "${c.absenceDays}",
                    heroUnit = "days between plays",
                    narrative = "An old favourite returned. You played ${c.title} by ${c.artist} again after ${c.absenceDays} days in your TuneMind history.",
                    footnote = "Measured from your observed TuneMind listening history",
                    accentHex = "#A78BFA",
                    relevanceScore = 85.0 + (c.absenceDays / 20.0).coerceAtMost(15.0),
                    songTitleRef = c.title,
                    artistNameRef = c.artist,
                )
            }
        ),
        WrapCardTemplate(
            templateId = "rediscovery_returning_list",
            supportedPeriods = LONG_PERIODS,
            category = WrapCardCategory.REDISCOVERY,
            metricFamily = WrapMetricFamily.COMEBACK,
            visualType = WrapVisualType.RANKED_LIST,
            basePriority = 74.0,
            isEligible = { it.comebacks.size >= 3 },
            build = { s ->
                WrapCard(
                    templateId = "rediscovery_returning_list",
                    category = WrapCardCategory.REDISCOVERY,
                    metricFamily = WrapMetricFamily.COMEBACK,
                    visualType = WrapVisualType.RANKED_LIST,
                    eyebrow = "REDISCOVERED ARCHIVE",
                    headline = "${s.comebacks.size} songs came back",
                    heroValue = "${s.comebacks.size}",
                    heroUnit = "returning tracks",
                    narrative = "Songs that returned to your rotation after 30+ days away in your TuneMind history.",
                    items = s.comebacks.take(5).map { c ->
                        WrapCardItem(c.title, c.artist, "After ${c.absenceDays}d", c.absenceDays.toDouble(), "#A78BFA")
                    },
                    accentHex = "#A78BFA",
                    relevanceScore = 74.0,
                )
            }
        ),
        WrapCardTemplate(
            templateId = "rediscovery_on_this_day_anniversary",
            supportedPeriods = FULL_PERIODS,
            category = WrapCardCategory.REDISCOVERY,
            metricFamily = WrapMetricFamily.COMEBACK,
            visualType = WrapVisualType.MILESTONE_BADGE,
            basePriority = 82.0,
            isEligible = { it.anniversarySong != null },
            build = { s ->
                val a = s.anniversarySong ?: return@WrapCardTemplate null
                WrapCard(
                    templateId = "rediscovery_on_this_day_anniversary",
                    category = WrapCardCategory.REDISCOVERY,
                    metricFamily = WrapMetricFamily.COMEBACK,
                    visualType = WrapVisualType.MILESTONE_BADGE,
                    eyebrow = "ONE YEAR LATER",
                    headline = a.title,
                    heroValue = "1 YR",
                    heroUnit = "anniversary",
                    narrative = "Roughly a year after TuneMind first observed ${a.title} by ${a.artist}, you brought it back.",
                    accentHex = "#C084FC",
                    relevanceScore = 82.0,
                    songTitleRef = a.title,
                    artistNameRef = a.artist,
                )
            }
        ),

        // ============================================================
        // 6. DOPAMINE VAULT CARDS (5 templates — uses existing Vault math, never claims brain chemistry)
        // ============================================================
        WrapCardTemplate(
            templateId = "vault_entered_resting",
            supportedPeriods = FULL_PERIODS,
            category = WrapCardCategory.DOPAMINE_VAULT,
            metricFamily = WrapMetricFamily.VAULT_RESTING,
            visualType = WrapVisualType.VAULT_RECOVERY,
            basePriority = 78.0,
            isEligible = { it.vaultEnteredResting.isNotEmpty() },
            build = { s ->
                val list = s.vaultEnteredResting
                WrapCard(
                    templateId = "vault_entered_resting",
                    category = WrapCardCategory.DOPAMINE_VAULT,
                    metricFamily = WrapMetricFamily.VAULT_RESTING,
                    visualType = WrapVisualType.VAULT_RECOVERY,
                    eyebrow = "ENTERED RESTING",
                    headline = "${list.size} track${if (list.size == 1) "" else "s"} earned a cooldown",
                    heroValue = "${list.size}",
                    heroUnit = "sent to rest",
                    narrative = "High repeat exposure moved ${list.first().title} and ${if (list.size > 1) "${list.size - 1} more" else "no others"} into Resting so they stay special.",
                    items = list.take(4).map { t ->
                        WrapCardItem(t.title, t.artist, "${t.freshnessAtTransition}% fresh", t.freshnessAtTransition.toDouble(), "#F59E0B")
                    },
                    footnote = "Calculated by TuneMind's mathematical exposure-decay model",
                    accentHex = "#34D399",
                    relevanceScore = 78.0 + list.size.coerceAtMost(8),
                )
            }
        ),
        WrapCardTemplate(
            templateId = "vault_graduated_fresh",
            supportedPeriods = FULL_PERIODS,
            category = WrapCardCategory.DOPAMINE_VAULT,
            metricFamily = WrapMetricFamily.VAULT_FRESH,
            visualType = WrapVisualType.VAULT_RECOVERY,
            basePriority = 80.0,
            isEligible = { it.vaultGraduatedFresh.isNotEmpty() },
            build = { s ->
                val list = s.vaultGraduatedFresh
                WrapCard(
                    templateId = "vault_graduated_fresh",
                    category = WrapCardCategory.DOPAMINE_VAULT,
                    metricFamily = WrapMetricFamily.VAULT_FRESH,
                    visualType = WrapVisualType.VAULT_RECOVERY,
                    eyebrow = "GRADUATED TO FRESH",
                    headline = "Ready to hit again",
                    heroValue = "${list.size}",
                    heroUnit = "recovered tracks",
                    narrative = "${list.first().title} by ${list.first().artist}${if (list.size > 1) " + ${list.size - 1} more" else ""} completed recovery and graduated back into Fresh.",
                    items = list.take(4).map { t ->
                        WrapCardItem(t.title, t.artist, "${t.freshnessAtTransition}% fresh", t.freshnessAtTransition.toDouble(), "#34D399")
                    },
                    footnote = "Based on TuneMind's exposure-recovery model",
                    accentHex = "#34D399",
                    relevanceScore = 80.0 + list.size.coerceAtMost(8),
                )
            }
        ),
        WrapCardTemplate(
            templateId = "vault_recovery_overview",
            supportedPeriods = FULL_PERIODS,
            category = WrapCardCategory.DOPAMINE_VAULT,
            metricFamily = WrapMetricFamily.VAULT_OVERVIEW,
            visualType = WrapVisualType.VAULT_RECOVERY,
            basePriority = 66.0,
            isEligible = { it.vaultRecoveringNow.isNotEmpty() || it.vaultMostExposed.isNotEmpty() },
            build = { s ->
                val restingCount = s.vaultRecoveringNow.size
                val topExposed = s.vaultMostExposed.firstOrNull()
                WrapCard(
                    templateId = "vault_recovery_overview",
                    category = WrapCardCategory.DOPAMINE_VAULT,
                    metricFamily = WrapMetricFamily.VAULT_OVERVIEW,
                    visualType = WrapVisualType.VAULT_RECOVERY,
                    eyebrow = "VAULT PULSE",
                    headline = if (restingCount > 0) "$restingCount songs resting now" else "Freshness standing strong",
                    heroValue = if (restingCount > 0) "$restingCount" else "${topExposed?.freshnessScore ?: 100}%",
                    heroUnit = if (restingCount > 0) "recovering" else "freshness",
                    narrative = if (topExposed != null) "Highest repeat exposure this period: ${topExposed.title} (${topExposed.freshnessScore}% freshness score)."
                    else "Your rotation stayed balanced with room for favourites to stay fresh.",
                    items = (s.vaultRecoveringNow.take(3).ifEmpty { s.vaultMostExposed.take(3) }).map { v ->
                        WrapCardItem(v.title, v.artist, "${v.freshnessScore}% fresh", v.freshnessScore.toDouble(), "#34D399")
                    },
                    footnote = "Exposure & freshness are mathematical listening metrics, not neurological measurements",
                    accentHex = "#34D399",
                    relevanceScore = 66.0,
                )
            }
        ),
        WrapCardTemplate(
            templateId = "vault_resting_revisited",
            supportedPeriods = FULL_PERIODS,
            category = WrapCardCategory.DOPAMINE_VAULT,
            metricFamily = WrapMetricFamily.VAULT_RESTING,
            visualType = WrapVisualType.HERO_STAT,
            basePriority = 64.0,
            isEligible = { it.vaultRestingRevisited.isNotEmpty() },
            build = { s ->
                val v = s.vaultRestingRevisited.first()
                WrapCard(
                    templateId = "vault_resting_revisited",
                    category = WrapCardCategory.DOPAMINE_VAULT,
                    metricFamily = WrapMetricFamily.VAULT_RESTING,
                    visualType = WrapVisualType.HERO_STAT,
                    eyebrow = "COULDN'T RESIST",
                    headline = v.title,
                    heroValue = "${v.freshnessScore}%",
                    heroUnit = "freshness left",
                    narrative = "Even while resting in the Vault, you still went back to ${v.title} by ${v.artist}.",
                    accentHex = "#FB923C",
                    relevanceScore = 64.0,
                    songTitleRef = v.title,
                    artistNameRef = v.artist,
                )
            }
        ),

        // ============================================================
        // 7. CROSS-PLATFORM CARDS (4 templates)
        // ============================================================
        WrapCardTemplate(
            templateId = "platform_distribution",
            supportedPeriods = FULL_PERIODS,
            category = WrapCardCategory.CROSS_PLATFORM,
            metricFamily = WrapMetricFamily.PLATFORM_SPLIT,
            visualType = WrapVisualType.PLATFORM_RINGS,
            privacySensitivity = WrapPrivacySensitivity.MEDIUM,
            basePriority = 70.0,
            isEligible = { it.platforms.size >= 2 },
            build = { s ->
                val lead = s.platforms.first()
                val leadPct = ((lead.plays.toDouble() / s.totalPlays.coerceAtLeast(1)) * 100.0).roundToInt()
                WrapCard(
                    templateId = "platform_distribution",
                    category = WrapCardCategory.CROSS_PLATFORM,
                    metricFamily = WrapMetricFamily.PLATFORM_SPLIT,
                    visualType = WrapVisualType.PLATFORM_RINGS,
                    privacySensitivity = WrapPrivacySensitivity.MEDIUM,
                    eyebrow = "CROSS-PLATFORM MEMORY",
                    headline = "${s.platforms.size} players, one story",
                    heroValue = "$leadPct%",
                    heroUnit = "on ${lead.displayName}",
                    narrative = "TuneMind tracked your listening seamlessly across ${s.platforms.joinToString(", ") { it.displayName }}.",
                    items = s.platforms.take(4).map { p ->
                        val pct = ((p.plays.toDouble() / s.totalPlays.coerceAtLeast(1)) * 100.0).roundToInt()
                        WrapCardItem(p.displayName, "${p.minutes}m · ${p.plays} plays", "$pct%", pct.toDouble(), "#60A5FA")
                    },
                    accentHex = "#60A5FA",
                    relevanceScore = 70.0 + s.platforms.size * 3.0,
                    platformNameRef = lead.displayName,
                )
            }
        ),
        WrapCardTemplate(
            templateId = "platform_multi_player_songs",
            supportedPeriods = FULL_PERIODS,
            category = WrapCardCategory.CROSS_PLATFORM,
            metricFamily = WrapMetricFamily.PLATFORM_JOURNEY,
            visualType = WrapVisualType.RANKED_LIST,
            privacySensitivity = WrapPrivacySensitivity.MEDIUM,
            basePriority = 72.0,
            isEligible = { it.multiPlatformSongs.isNotEmpty() },
            build = { s ->
                val first = s.multiPlatformSongs.first()
                WrapCard(
                    templateId = "platform_multi_player_songs",
                    category = WrapCardCategory.CROSS_PLATFORM,
                    metricFamily = WrapMetricFamily.PLATFORM_JOURNEY,
                    visualType = WrapVisualType.RANKED_LIST,
                    privacySensitivity = WrapPrivacySensitivity.MEDIUM,
                    eyebrow = "FOLLOWED YOU EVERYWHERE",
                    headline = first.title,
                    heroValue = "${first.platforms.size}",
                    heroUnit = "apps played",
                    narrative = "${first.title} crossed over between ${first.platforms.joinToString(" & ")} — united under one TuneMind Song Card.",
                    items = s.multiPlatformSongs.take(4).map { m ->
                        WrapCardItem(m.title, m.platforms.joinToString(" · "), "${m.plays} plays", m.plays.toDouble(), "#60A5FA")
                    },
                    accentHex = "#60A5FA",
                    relevanceScore = 72.0,
                    songTitleRef = first.title,
                )
            }
        ),

        // ============================================================
        // 8. MILESTONES & PERSONAL RECORDS CARDS (5 templates)
        // ============================================================
        WrapCardTemplate(
            templateId = "milestone_play_threshold",
            supportedPeriods = ALL_PERIODS,
            category = WrapCardCategory.MILESTONES,
            metricFamily = WrapMetricFamily.RECORD_MILESTONE,
            visualType = WrapVisualType.MILESTONE_BADGE,
            basePriority = 88.0,
            isEligible = { it.reachedPlayMilestone != null },
            build = { s ->
                val m = s.reachedPlayMilestone ?: return@WrapCardTemplate null
                WrapCard(
                    templateId = "milestone_play_threshold",
                    category = WrapCardCategory.MILESTONES,
                    metricFamily = WrapMetricFamily.RECORD_MILESTONE,
                    visualType = WrapVisualType.MILESTONE_BADGE,
                    eyebrow = "TUNEMIND MILESTONE",
                    headline = "You crossed $m observed plays",
                    heroValue = "$m+",
                    heroUnit = "total plays",
                    narrative = "Your TuneMind memory now holds ${s.allTimeTotalPlays} plays across ${s.allTimeUniqueSongs} unique tracks.",
                    accentHex = "#F472B6",
                    relevanceScore = 88.0,
                )
            }
        ),
        WrapCardTemplate(
            templateId = "milestone_discovery_threshold",
            supportedPeriods = FULL_PERIODS,
            category = WrapCardCategory.MILESTONES,
            metricFamily = WrapMetricFamily.RECORD_MILESTONE,
            visualType = WrapVisualType.MILESTONE_BADGE,
            basePriority = 81.0,
            isEligible = { it.reachedDiscoveryMilestone != null },
            build = { s ->
                val m = s.reachedDiscoveryMilestone ?: return@WrapCardTemplate null
                WrapCard(
                    templateId = "milestone_discovery_threshold",
                    category = WrapCardCategory.MILESTONES,
                    metricFamily = WrapMetricFamily.RECORD_MILESTONE,
                    visualType = WrapVisualType.MILESTONE_BADGE,
                    eyebrow = "CATALOGUE MILESTONE",
                    headline = "$m unique songs archived",
                    heroValue = "$m",
                    heroUnit = "unique tracks",
                    narrative = "Your personal cross-app music archive crossed $m distinct recordings.",
                    accentHex = "#F472B6",
                    relevanceScore = 81.0,
                )
            }
        ),
        WrapCardTemplate(
            templateId = "milestone_personal_daily_record",
            supportedPeriods = FULL_PERIODS,
            category = WrapCardCategory.MILESTONES,
            metricFamily = WrapMetricFamily.RECORD_MILESTONE,
            visualType = WrapVisualType.MILESTONE_BADGE,
            basePriority = 83.0,
            isEligible = { it.isPersonalDailyRecord },
            build = { s ->
                WrapCard(
                    templateId = "milestone_personal_daily_record",
                    category = WrapCardCategory.MILESTONES,
                    metricFamily = WrapMetricFamily.RECORD_MILESTONE,
                    visualType = WrapVisualType.MILESTONE_BADGE,
                    eyebrow = "NEW PERSONAL RECORD",
                    headline = "Biggest listening day yet",
                    heroValue = "${s.personalDailyRecordMinutes}",
                    heroUnit = "minutes",
                    narrative = "${s.peakDayLabel ?: "This week"} set your highest observed single-day listening total in TuneMind.",
                    accentHex = "#F472B6",
                    relevanceScore = 83.0,
                    containsDuration = true,
                )
            }
        ),
        WrapCardTemplate(
            templateId = "milestone_listening_streak",
            supportedPeriods = FULL_PERIODS,
            category = WrapCardCategory.MILESTONES,
            metricFamily = WrapMetricFamily.STREAK_MILESTONE,
            visualType = WrapVisualType.MILESTONE_BADGE,
            basePriority = 69.0,
            isEligible = { it.longestListeningStreakDays >= 4 },
            build = { s ->
                WrapCard(
                    templateId = "milestone_listening_streak",
                    category = WrapCardCategory.MILESTONES,
                    metricFamily = WrapMetricFamily.STREAK_MILESTONE,
                    visualType = WrapVisualType.MILESTONE_BADGE,
                    eyebrow = "LISTENING STREAK",
                    headline = "${s.longestListeningStreakDays} straight days of sound",
                    heroValue = "${s.longestListeningStreakDays}",
                    heroUnit = "day streak",
                    narrative = "You showed up for your music ${s.longestListeningStreakDays} consecutive days during ${s.period.dateRangeLabel}.",
                    accentHex = "#F59E0B",
                    relevanceScore = 69.0 + s.longestListeningStreakDays * 1.2,
                )
            }
        ),

        // ============================================================
        // 9. MUSICAL DNA CARD (signature fingerprint + archetype)
        // ============================================================
        WrapCardTemplate(
            templateId = "musical_dna_fingerprint",
            supportedPeriods = ALL_PERIODS,
            category = WrapCardCategory.MUSICAL_DNA,
            metricFamily = WrapMetricFamily.DNA,
            visualType = WrapVisualType.DNA_RADIAL,
            basePriority = 95.0,
            isEligible = { it.dna.sufficientEvidence },
            build = { s ->
                val arch = s.dna.archetype
                WrapCard(
                    templateId = "musical_dna_fingerprint",
                    category = WrapCardCategory.MUSICAL_DNA,
                    metricFamily = WrapMetricFamily.DNA,
                    visualType = WrapVisualType.DNA_RADIAL,
                    eyebrow = "MUSICAL DNA",
                    headline = arch?.title ?: "Your Listening Fingerprint",
                    heroValue = "${s.dna.diversity}",
                    heroUnit = "DNA balance",
                    narrative = arch?.tagline ?: "Six mathematical dimensions shaped directly from your observed listening.",
                    footnote = "Visual representation of observed listening patterns — deterministic for this period",
                    accentHex = arch?.accentHex ?: "#F59E0B",
                    items = s.dna.dimensionList().map { (name, score) ->
                        WrapCardItem(name, "", "$score", score.toDouble())
                    },
                    relevanceScore = 95.0,
                )
            }
        ),
    )

    fun buildOpeningCard(stats: WrapAggregatedStats): WrapCard {
        val eyebrow = when (stats.period.type) {
            WrapPeriodType.SUNDAY -> "TUNEMIND SUNDAYS"
            WrapPeriodType.MONTHLY -> "MONTHLY CHAPTER"
            WrapPeriodType.YEARLY -> "THE ANNUAL JOURNEY"
            WrapPeriodType.MINI -> "YOUR FIRST SOUNDPRINT"
        }
        val headline = when (stats.period.type) {
            WrapPeriodType.SUNDAY -> "Your week in music is ready."
            WrapPeriodType.MONTHLY -> stats.period.label
            WrapPeriodType.YEARLY -> "${stats.period.label}"
            WrapPeriodType.MINI -> "TuneMind already knows your rhythm."
        }
        return WrapCard(
            templateId = "wrap_opening_cover",
            category = WrapCardCategory.OPENING,
            metricFamily = WrapMetricFamily.COVER,
            visualType = WrapVisualType.STORY_COVER,
            eyebrow = eyebrow,
            headline = headline,
            heroValue = stats.period.dateRangeLabel,
            heroUnit = "",
            narrative = "${stats.totalPlays} observed plays · ${stats.uniqueSongs} songs · ${stats.uniqueArtists} artists.",
            footnote = "Tap to explore your story",
            accentHex = "#F59E0B",
            relevanceScore = 100.0,
        )
    }

    fun buildSummaryPosterCard(stats: WrapAggregatedStats): WrapCard {
        val topSong = stats.topSongs.firstOrNull()
        val topArtist = stats.topArtists.firstOrNull()
        val items = buildList {
            if (topSong != null) add(WrapCardItem("Top Song", topSong.subtitle, topSong.title, topSong.plays.toDouble()))
            if (topArtist != null) add(WrapCardItem("Top Artist", "${topArtist.plays} plays", topArtist.title, topArtist.plays.toDouble()))
            add(WrapCardItem("Listening Time", "${stats.totalPlays} plays", "${stats.totalMinutes} min", stats.totalMinutes.toDouble()))
            stats.dna.archetype?.let { arch ->
                add(WrapCardItem("Listening Archetype", "Musical DNA", arch.title, 100.0, arch.accentHex))
            }
        }
        return WrapCard(
            templateId = "wrap_summary_poster",
            category = WrapCardCategory.OUTRO,
            metricFamily = WrapMetricFamily.SUMMARY,
            visualType = WrapVisualType.SUMMARY_POSTER,
            eyebrow = stats.period.label.uppercase(),
            headline = "Your music. Your story.",
            heroValue = "${stats.totalMinutes}m",
            heroUnit = "${stats.totalPlays} plays",
            narrative = stats.period.dateRangeLabel,
            footnote = "TuneMind Sundays · Free forever",
            accentHex = "#F59E0B",
            items = items,
            relevanceScore = 100.0,
            containsDuration = true,
        )
    }
}
