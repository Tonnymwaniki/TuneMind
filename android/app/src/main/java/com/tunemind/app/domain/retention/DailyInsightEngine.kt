package com.tunemind.app.domain.retention

import com.tunemind.app.domain.wrap.MusicalDNAEngine
import com.tunemind.app.domain.wrap.WrapPlayRecord
import com.tunemind.app.domain.wrap.WrapVaultTransitionRecord
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

data class DailyInsight(
    val templateId: String,
    val eyebrow: String,
    val headline: String,
    val body: String,
    val metricValue: String,
    val accentHex: String,
    val relevanceScore: Double,
    val actionTarget: String = "stats", // stats | vault | time_machine | wrap
)

/**
 * Deterministic Daily Music Intelligence Engine (15 templates, $0 LLM cost).
 *
 * Selects 1–3 relevant, evidence-backed insights per day while avoiding recently repeated templates
 * and never fabricating insights when insufficient listening data exists.
 */
object DailyInsightEngine {
    private val SONG_MILESTONES = listOf(10, 25, 50, 100, 250, 500)

    fun generateDailyInsights(
        allPlays: List<WrapPlayRecord>,
        recentVaultTransitions: List<WrapVaultTransitionRecord> = emptyList(),
        recentlyShownTemplateIds: Set<String> = emptySet(),
        nowMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault(),
        maxInsights: Int = 8,
    ): List<DailyInsight> {
        val valid = allPlays.distinctBy { it.playId }.filterNot { it.wasSkipped }.sortedBy { it.playedAtMs }
        if (valid.isEmpty()) return emptyList()

        val today = Instant.ofEpochMilli(nowMs).atZone(zoneId).toLocalDate()
        val yesterday = today.minusDays(1)
        val todayStartMs = today.atStartOfDay(zoneId).toInstant().toEpochMilli()
        val yesterdayStartMs = yesterday.atStartOfDay(zoneId).toInstant().toEpochMilli()

        val todayPlays = valid.filter { it.playedAtMs >= todayStartMs && it.playedAtMs <= nowMs }
        val yesterdayPlays = valid.filter { it.playedAtMs in yesterdayStartMs until todayStartMs }
        val priorPlays = valid.filter { it.playedAtMs < todayStartMs }

        val priorSongLastSeen = HashMap<String, Long>()
        val priorArtists = HashSet<String>()
        val allTimeSongCounts = HashMap<String, Int>()
        val priorDayMinutes = HashMap<LocalDate, Int>()

        for (p in valid) {
            allTimeSongCounts[p.canonicalSongKey] = (allTimeSongCounts[p.canonicalSongKey] ?: 0) + 1
        }
        for (p in priorPlays) {
            val prev = priorSongLastSeen[p.canonicalSongKey] ?: 0L
            if (p.playedAtMs > prev) priorSongLastSeen[p.canonicalSongKey] = p.playedAtMs
            val a = p.artist.trim().lowercase(Locale.ROOT)
            if (a.isNotBlank() && a != "unknown artist") priorArtists.add(a)
            val d = Instant.ofEpochMilli(p.playedAtMs).atZone(zoneId).toLocalDate()
            priorDayMinutes[d] = (priorDayMinutes[d] ?: 0) + (p.listenedMs / 60_000L).toInt()
        }

        val candidates = mutableListOf<DailyInsight>()
        val todayMinutes = (todayPlays.sumOf { it.listenedMs } / 60_000L).toInt()
        val yesterdayMinutes = (yesterdayPlays.sumOf { it.listenedMs } / 60_000L).toInt()

        // 1. Today's most listened-to song
        val topSongToday = todayPlays.groupBy { it.canonicalSongKey }.maxByOrNull { it.value.size }
        if (topSongToday != null && topSongToday.value.size >= 2) {
            val rep = topSongToday.value.last()
            candidates += DailyInsight(
                templateId = "daily_top_song",
                eyebrow = "TODAY'S REPLAY",
                headline = rep.title,
                body = "${rep.title} by ${rep.artist} leads your day with ${topSongToday.value.size} plays.",
                metricValue = "${topSongToday.value.size}x",
                accentHex = "#F59E0B",
                relevanceScore = 76.0 + topSongToday.value.size * 2.0,
            )
        }

        // 2. Today's favourite artist
        val topArtistToday = todayPlays
            .filter { it.artist.isNotBlank() && !it.artist.equals("Unknown Artist", ignoreCase = true) }
            .groupBy { it.artist.trim().lowercase(Locale.ROOT) }
            .maxByOrNull { it.value.size }
        if (topArtistToday != null && topArtistToday.value.size >= 3) {
            val name = topArtistToday.value.last().artist
            val mins = (topArtistToday.value.sumOf { it.listenedMs } / 60_000L).toInt()
            candidates += DailyInsight(
                templateId = "daily_top_artist",
                eyebrow = "TODAY'S ARTIST",
                headline = name,
                body = "$name accounts for ${topArtistToday.value.size} plays ($mins min) so far today.",
                metricValue = "${topArtistToday.value.size} plays",
                accentHex = "#FBBF24",
                relevanceScore = 72.0 + topArtistToday.value.size,
            )
        }

        // 3. Listening duration compared with yesterday
        if (todayMinutes >= 10 && yesterdayMinutes >= 10) {
            val pct = (((todayMinutes - yesterdayMinutes).toDouble() / yesterdayMinutes) * 100.0).roundToInt()
            if (abs(pct) >= 15) {
                val higher = pct > 0
                candidates += DailyInsight(
                    templateId = "daily_vs_yesterday",
                    eyebrow = "DAILY PACE",
                    headline = if (higher) "${abs(pct)}% more listening today" else "${abs(pct)}% quieter than yesterday",
                    body = "Your listening time today ($todayMinutes min) is ${abs(pct)}% ${if (higher) "higher" else "lower"} than yesterday ($yesterdayMinutes min).",
                    metricValue = "${if (higher) "+" else ""}$pct%",
                    accentHex = "#38BDF8",
                    relevanceScore = 74.0 + abs(pct).coerceAtMost(60) * 0.25,
                )
            }
        }

        // 4. Most active listening hour today
        if (todayPlays.size >= 4) {
            val byHour = todayPlays.groupingBy { Instant.ofEpochMilli(it.playedAtMs).atZone(zoneId).hour }.eachCount()
            val peak = byHour.maxByOrNull { it.value }
            if (peak != null && peak.value >= 3) {
                val h = peak.key
                val label = when {
                    h == 0 -> "12 AM"
                    h < 12 -> "$h AM"
                    h == 12 -> "12 PM"
                    else -> "${h - 12} PM"
                }
                candidates += DailyInsight(
                    templateId = "daily_peak_hour",
                    eyebrow = "PEAK HOUR TODAY",
                    headline = "$label was your sonic peak",
                    body = "You logged ${peak.value} plays during the $label hour today.",
                    metricValue = label,
                    accentHex = "#A78BFA",
                    relevanceScore = 64.0,
                )
            }
        }

        // 5. Newly discovered song today
        val newSongToday = todayPlays.firstOrNull { !priorSongLastSeen.containsKey(it.canonicalSongKey) }
        if (newSongToday != null && priorPlays.size >= 5) {
            candidates += DailyInsight(
                templateId = "daily_new_song",
                eyebrow = "NEW DISCOVERY",
                headline = newSongToday.title,
                body = "First time TuneMind observed ${newSongToday.title} by ${newSongToday.artist}.",
                metricValue = "NEW",
                accentHex = "#38BDF8",
                relevanceScore = 70.0,
            )
        }

        // 6. Newly discovered artist today
        val newArtistToday = todayPlays.firstOrNull {
            val a = it.artist.trim().lowercase(Locale.ROOT)
            a.isNotBlank() && a != "unknown artist" && a !in priorArtists
        }
        if (newArtistToday != null && priorArtists.size >= 3) {
            candidates += DailyInsight(
                templateId = "daily_new_artist",
                eyebrow = "NEW ARTIST",
                headline = newArtistToday.artist,
                body = "${newArtistToday.artist} entered your TuneMind archive today via ${newArtistToday.title}.",
                metricValue = "NEW",
                accentHex = "#38BDF8",
                relevanceScore = 71.0,
            )
        }

        // 7. Returning favourite (comeback after >= 21 days in TuneMind history)
        val comebackToday = todayPlays.mapNotNull { p ->
            val prev = priorSongLastSeen[p.canonicalSongKey] ?: return@mapNotNull null
            val days = ((p.playedAtMs - prev) / 86_400_000L).toInt()
            if (days >= 21) p to days else null
        }.maxByOrNull { it.second }
        if (comebackToday != null) {
            val (song, days) = comebackToday
            candidates += DailyInsight(
                templateId = "daily_returning_favourite",
                eyebrow = "WELCOME BACK",
                headline = song.title,
                body = "You returned to ${song.title} by ${song.artist} after $days days in your TuneMind history.",
                metricValue = "${days}d",
                accentHex = "#A78BFA",
                relevanceScore = 88.0 + (days / 20.0).coerceAtMost(12.0),
                actionTarget = "time_machine",
            )
        }

        // 8. Song approaching a listening milestone (1–2 plays away)
        val approaching = todayPlays.mapNotNull { p ->
            val count = allTimeSongCounts[p.canonicalSongKey] ?: 0
            val next = SONG_MILESTONES.firstOrNull { m -> m - count in 1..2 } ?: return@mapNotNull null
            Triple(p, count, next)
        }.firstOrNull()
        if (approaching != null) {
            val (song, count, next) = approaching
            val rem = next - count
            candidates += DailyInsight(
                templateId = "daily_song_milestone_near",
                eyebrow = "MILESTONE NEAR",
                headline = song.title,
                body = "$rem more play${if (rem == 1) "" else "s"} until ${song.title} reaches $next observed plays.",
                metricValue = "$count/$next",
                accentHex = "#F472B6",
                relevanceScore = 79.0,
            )
        }

        // 9 & 10. Vault Fresh / Resting transitions in last 24h
        val last24h = nowMs - 86_400_000L
        val recentFresh = recentVaultTransitions.filter { it.transitionedAtMs >= last24h && it.toState.equals("FRESH", ignoreCase = true) }
        if (recentFresh.isNotEmpty()) {
            candidates += DailyInsight(
                templateId = "daily_vault_fresh",
                eyebrow = "BACK IN FRESH",
                headline = if (recentFresh.size == 1) "${recentFresh.first().title} is Fresh again" else "${recentFresh.size} songs returned to Fresh",
                body = "${recentFresh.size} track${if (recentFresh.size == 1) " has" else "s have"} completed cooldown recovery and are ready to hit again.",
                metricValue = "+${recentFresh.size} Fresh",
                accentHex = "#34D399",
                relevanceScore = 85.0,
                actionTarget = "vault",
            )
        }
        val recentResting = recentVaultTransitions.filter { it.transitionedAtMs >= last24h && it.toState.equals("RESTING", ignoreCase = true) }
        if (recentResting.isNotEmpty()) {
            candidates += DailyInsight(
                templateId = "daily_vault_resting",
                eyebrow = "ENTERED RESTING",
                headline = recentResting.first().title,
                body = "${recentResting.size} heavily replayed track${if (recentResting.size == 1) "" else "s"} moved into Resting to preserve freshness.",
                metricValue = "${recentResting.size} Resting",
                accentHex = "#FB923C",
                relevanceScore = 77.0,
                actionTarget = "vault",
            )
        }

        // 11. Change in listening diversity (today vs 7-day baseline)
        if (todayPlays.size >= 6) {
            val todayEntropy = (MusicalDNAEngine.normalizedShannonEntropy(todayPlays.groupingBy { it.artist.lowercase() }.eachCount().values.toList()) * 100).roundToInt()
            val weekStart = today.minusDays(7).atStartOfDay(zoneId).toInstant().toEpochMilli()
            val weekPlays = priorPlays.filter { it.playedAtMs >= weekStart }
            if (weekPlays.size >= 10) {
                val weekEntropy = (MusicalDNAEngine.normalizedShannonEntropy(weekPlays.groupingBy { it.artist.lowercase() }.eachCount().values.toList()) * 100).roundToInt()
                val diff = todayEntropy - weekEntropy
                if (abs(diff) >= 15) {
                    candidates += DailyInsight(
                        templateId = "daily_diversity_shift",
                        eyebrow = "DIVERSITY SHIFT",
                        headline = if (diff > 0) "Wider taste today" else "Focused rotation today",
                        body = "Today's artist diversity ($todayEntropy/100) shifted ${if (diff > 0) "+$diff" else "$diff"} points vs your 7-day average.",
                        metricValue = "$todayEntropy/100",
                        accentHex = "#38BDF8",
                        relevanceScore = 66.0,
                    )
                }
            }
        }

        // 12. Significant artist listening surge today
        if (topArtistToday != null && topArtistToday.value.size >= 4) {
            val aKey = topArtistToday.key
            val prevCountYesterday = yesterdayPlays.count { it.artist.trim().lowercase(Locale.ROOT) == aKey }
            if (topArtistToday.value.size >= prevCountYesterday + 3) {
                val name = topArtistToday.value.last().artist
                candidates += DailyInsight(
                    templateId = "daily_artist_surge",
                    eyebrow = "ARTIST SURGE",
                    headline = "$name is climbing",
                    body = "You've played $name ${topArtistToday.value.size} times today vs $prevCountYesterday yesterday.",
                    metricValue = "+${topArtistToday.value.size - prevCountYesterday}",
                    accentHex = "#FBBF24",
                    relevanceScore = 73.0,
                )
            }
        }

        // 13. Current listening streak
        val activeDates = valid.map { Instant.ofEpochMilli(it.playedAtMs).atZone(zoneId).toLocalDate() }.toSet()
        var streak = 0
        var cursor = if (today in activeDates) today else yesterday
        while (cursor in activeDates) {
            streak++
            cursor = cursor.minusDays(1)
        }
        if (streak >= 3) {
            candidates += DailyInsight(
                templateId = "daily_streak",
                eyebrow = "LISTENING STREAK",
                headline = "$streak days in a row",
                body = "You've kept your music streak alive for $streak consecutive days.",
                metricValue = "${streak}d",
                accentHex = "#F59E0B",
                relevanceScore = 75.0 + streak.coerceAtMost(14),
            )
        }

        // 14. Personal daily listening record
        val bestPriorDayMins = priorDayMinutes.values.maxOrNull() ?: 0
        if (todayMinutes >= 20 && priorDayMinutes.size >= 3 && todayMinutes > bestPriorDayMins) {
            candidates += DailyInsight(
                templateId = "daily_personal_record",
                eyebrow = "PERSONAL RECORD",
                headline = "New daily listening high",
                body = "$todayMinutes minutes today passes your previous recorded high of $bestPriorDayMins minutes.",
                metricValue = "${todayMinutes}m",
                accentHex = "#F472B6",
                relevanceScore = 92.0,
            )
        }

        // 15. On This Day memory (prior month or year on same day-of-month)
        val onThisDay = priorPlays.filter { p ->
            val d = Instant.ofEpochMilli(p.playedAtMs).atZone(zoneId).toLocalDate()
            d.dayOfMonth == today.dayOfMonth && ChronoUnit.DAYS.between(d, today) >= 28
        }
        if (onThisDay.isNotEmpty()) {
            val topMem = onThisDay.groupBy { it.canonicalSongKey }.maxByOrNull { it.value.size }?.value?.first()
            if (topMem != null) {
                val memDate = Instant.ofEpochMilli(topMem.playedAtMs).atZone(zoneId).toLocalDate()
                candidates += DailyInsight(
                    templateId = "daily_on_this_day",
                    eyebrow = "ON THIS DAY",
                    headline = topMem.title,
                    body = "On $memDate, you were listening to ${topMem.title} by ${topMem.artist}.",
                    metricValue = "${memDate.month.name.take(3)} ${memDate.dayOfMonth}",
                    accentHex = "#C084FC",
                    relevanceScore = 81.0,
                    actionTarget = "time_machine",
                )
            }
        }

        return candidates
            .map { ins ->
                val penalty = if (ins.templateId in recentlyShownTemplateIds) 24.0 else 0.0
                ins.copy(relevanceScore = (ins.relevanceScore - penalty).coerceAtLeast(1.0))
            }
            .sortedByDescending { it.relevanceScore }
            .distinctBy { it.templateId }
            .take(maxInsights.coerceIn(1, 12))
    }
}
