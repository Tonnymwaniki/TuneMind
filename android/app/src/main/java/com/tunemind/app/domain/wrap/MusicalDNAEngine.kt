package com.tunemind.app.domain.wrap

import java.security.MessageDigest
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Deterministic 6-dimension Musical DNA Engine.
 *
 * Musical DNA is a mathematical representation of observed listening behaviour —
 * never a scientific, genetic, or psychological diagnosis.
 */
object MusicalDNAEngine {
    const val ENGINE_VERSION = 1
    const val MIN_PLAYS_FOR_DNA = 10
    const val MIN_UNIQUE_SONGS_FOR_DNA = 3

    data class DnaInput(
        val periodKey: String,
        val totalPlays: Int,
        val uniqueSongs: Int,
        val uniqueArtists: Int,
        val newSongsCount: Int,
        val newArtistsCount: Int,
        val replayCount: Int,
        val topArtistPlays: Int,
        val topThreeArtistsPlays: Int,
        val artistPlayCounts: List<Int>,
        val comebackPlaysCount: Int,
        val vaultFreshRecoveriesCount: Int,
        val activeDaysCount: Int,
        val totalDaysInPeriod: Int,
        val dailyMinutes: List<Double>,
        val nightPlayShare: Double,
        val weekendPlayShare: Double,
        val platformCount: Int,
        val averageSessionMinutes: Double,
    )

    fun compute(input: DnaInput): MusicalDnaProfile {
        val sufficient = input.totalPlays >= MIN_PLAYS_FOR_DNA && input.uniqueSongs >= MIN_UNIQUE_SONGS_FOR_DNA
        if (input.totalPlays <= 0 || input.uniqueSongs <= 0) {
            return MusicalDnaProfile(
                exploration = 0,
                repetition = 0,
                artistLoyalty = 0,
                diversity = 0,
                rediscovery = 0,
                consistency = 0,
                fingerprintSeed = sha256Hex("tm-dna-v$ENGINE_VERSION|empty|${input.periodKey}").take(24),
                archetype = null,
                sufficientEvidence = false,
                samplePlayCount = input.totalPlays,
                version = ENGINE_VERSION,
            )
        }

        // 1. Exploration [0..100]: newly observed recordings & artists relative to distinct catalogue.
        val newSongRatio = (input.newSongsCount.toDouble() / input.uniqueSongs.coerceAtLeast(1)).coerceIn(0.0, 1.0)
        val newArtistRatio = if (input.uniqueArtists > 0) {
            (input.newArtistsCount.toDouble() / input.uniqueArtists).coerceIn(0.0, 1.0)
        } else newSongRatio
        val exploration = ((newSongRatio * 0.70 + newArtistRatio * 0.30) * 100.0).roundToInt().coerceIn(0, 100)

        // 2. Repetition [0..100]: repeated plays relative to total plays, blended with short-window replays.
        val repeatRatio = (1.0 - (input.uniqueSongs.toDouble() / input.totalPlays.coerceAtLeast(1))).coerceIn(0.0, 1.0)
        val shortReplayRate = (input.replayCount.toDouble() / (input.totalPlays * 0.35).coerceAtLeast(1.0)).coerceIn(0.0, 1.0)
        val repetition = ((repeatRatio * 0.72 + shortReplayRate * 0.28) * 100.0).roundToInt().coerceIn(0, 100)

        // 3. Artist Loyalty [0..100]: concentration of plays among top 1 and top 3 artists.
        val top1Share = (input.topArtistPlays.toDouble() / input.totalPlays).coerceIn(0.0, 1.0)
        val top3Share = (input.topThreeArtistsPlays.toDouble() / input.totalPlays).coerceIn(0.0, 1.0)
        val artistLoyalty = ((top1Share * 0.65 + top3Share * 0.35) * 100.0).roundToInt().coerceIn(0, 100)

        // 4. Diversity [0..100]: normalized Shannon entropy across observed artists.
        val diversity = (normalizedShannonEntropy(input.artistPlayCounts) * 100.0).roundToInt().coerceIn(0, 100)

        // 5. Rediscovery [0..100]: meaningful returns to songs after absence + Vault Fresh recoveries.
        val rediscoveryEvents = input.comebackPlaysCount + input.vaultFreshRecoveriesCount * 2
        val rediscovery = ((rediscoveryEvents.toDouble() / (input.totalPlays * 0.22).coerceAtLeast(2.0)) * 100.0)
            .roundToInt()
            .coerceIn(0, 100)

        // 6. Consistency [0..100]: share of eligible days active, moderated by daily volume variance.
        val dayRatio = (input.activeDaysCount.toDouble() / input.totalDaysInPeriod.coerceAtLeast(1)).coerceIn(0.0, 1.0)
        val cvPenalty = computeCoefficientOfVariation(input.dailyMinutes).coerceIn(0.0, 2.0) / 4.0 // 0.0..0.5
        val consistency = (dayRatio * (1.0 - cvPenalty) * 100.0).roundToInt().coerceIn(0, 100)

        val seedInput = "tm-dna-v$ENGINE_VERSION|${input.periodKey}|$exploration|$repetition|$artistLoyalty|$diversity|$rediscovery|$consistency"
        val fingerprintSeed = sha256Hex(seedInput).take(24)

        val archetype = if (sufficient) {
            classifyArchetype(
                exploration = exploration,
                repetition = repetition,
                artistLoyalty = artistLoyalty,
                diversity = diversity,
                rediscovery = rediscovery,
                consistency = consistency,
                input = input,
            )
        } else null

        return MusicalDnaProfile(
            exploration = exploration,
            repetition = repetition,
            artistLoyalty = artistLoyalty,
            diversity = diversity,
            rediscovery = rediscovery,
            consistency = consistency,
            fingerprintSeed = fingerprintSeed,
            archetype = archetype,
            sufficientEvidence = sufficient,
            samplePlayCount = input.totalPlays,
            version = ENGINE_VERSION,
        )
    }

    private fun classifyArchetype(
        exploration: Int,
        repetition: Int,
        artistLoyalty: Int,
        diversity: Int,
        rediscovery: Int,
        consistency: Int,
        input: DnaInput,
    ): ListeningArchetype {
        // Check distinctive behavioural signatures first, then fall back to dominant DNA dimension.
        if (input.nightPlayShare >= 0.42 && input.totalPlays >= 12) return ListeningArchetype.THE_MIDNIGHT_LISTENER
        if (input.weekendPlayShare >= 0.58 && input.totalDaysInPeriod >= 5) return ListeningArchetype.THE_WEEKEND_LISTENER
        if (input.platformCount >= 3 && diversity >= 55) return ListeningArchetype.THE_MUSICAL_NOMAD
        if (rediscovery >= 62 && input.comebackPlaysCount >= 3) return ListeningArchetype.THE_REDISCOVERER
        if (input.averageSessionMinutes >= 38.0 && consistency >= 60) return ListeningArchetype.THE_DEEP_LISTENER

        val scored = listOf(
            ListeningArchetype.THE_EXPLORER to exploration,
            ListeningArchetype.THE_REPEATER to repetition,
            ListeningArchetype.THE_LOYALIST to artistLoyalty,
            ListeningArchetype.THE_COLLECTOR to diversity,
            ListeningArchetype.THE_DEEP_LISTENER to consistency,
        )
        return scored.maxByOrNull { it.second }?.first ?: ListeningArchetype.THE_COLLECTOR
    }

    fun normalizedShannonEntropy(counts: List<Int>): Double {
        val positive = counts.filter { it > 0 }
        if (positive.size <= 1) return 0.0
        val total = positive.sum().toDouble()
        if (total <= 0.0) return 0.0
        var entropy = 0.0
        for (c in positive) {
            val p = c / total
            entropy -= p * ln(p)
        }
        val maxEntropy = ln(positive.size.toDouble())
        return if (maxEntropy > 0.0) (entropy / maxEntropy).coerceIn(0.0, 1.0) else 0.0
    }

    private fun computeCoefficientOfVariation(values: List<Double>): Double {
        val positive = values.filter { it > 0.0 }
        if (positive.size <= 1) return 0.0
        val mean = positive.average()
        if (mean <= 0.0) return 0.0
        val variance = positive.map { (it - mean) * (it - mean) }.average()
        return sqrt(variance) / mean
    }

    private fun sha256Hex(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }
}
