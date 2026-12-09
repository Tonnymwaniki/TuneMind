package com.tunemind.app.domain.wrap

/**
 * Deterministic relevance & narrative-sequencing engine.
 *
 * - Evaluates every template in [WrapCardRegistry] against actual listening evidence.
 * - Penalizes templates recently shown in previous archived Wraps for variety.
 * - Deduplicates redundant metric families so no two cards say the exact same thing.
 * - Orders selected cards into a cinematic narrative arc:
 *   Opening -> Activity -> Song & Artist Highlights -> Exploration & Rediscovery ->
 *   Dopamine Vault & Cross-Platform -> Milestones -> Musical DNA -> Summary Poster.
 */
object WrapRelevanceEngine {
    private const val RECENT_REPEAT_PENALTY = 18.0
    private const val RECENT_2X_REPEAT_PENALTY = 30.0

    fun selectStoryCards(
        stats: WrapAggregatedStats,
        recentlyUsedTemplateIds: List<Set<String>> = emptyList(),
    ): List<WrapCard> {
        if (stats.totalPlays <= 0) return emptyList()

        val periodType = stats.period.type
        val minTotal = periodType.targetMinCards
        val maxTotal = periodType.targetMaxCards
        val bodyMax = (maxTotal - 2).coerceAtLeast(1) // reserve Opening + Summary Poster

        val candidates = WrapCardRegistry.templates
            .asSequence()
            .filter { periodType in it.supportedPeriods }
            .filter { it.isEligible(stats) }
            .mapNotNull { template ->
                val card = template.build(stats) ?: return@mapNotNull null
                val repeatCount = recentlyUsedTemplateIds.count { set -> template.templateId in set }
                val noveltyPenalty = when {
                    template.metricFamily == WrapMetricFamily.DNA -> 0.0 // DNA is signature
                    repeatCount >= 2 -> RECENT_2X_REPEAT_PENALTY
                    repeatCount == 1 -> RECENT_REPEAT_PENALTY
                    else -> 0.0
                }
                val adjustedScore = (card.relevanceScore - noveltyPenalty).coerceAtLeast(1.0)
                card.copy(relevanceScore = adjustedScore)
            }
            .sortedByDescending { it.relevanceScore }
            .toList()

        val selected = mutableListOf<WrapCard>()
        val usedFamilies = mutableMapOf<WrapMetricFamily, Int>()
        val usedCategories = mutableMapOf<WrapCardCategory, Int>()
        val maxPerCategory = when (periodType) {
            WrapPeriodType.MINI -> 1
            WrapPeriodType.SUNDAY -> 2
            WrapPeriodType.MONTHLY -> 3
            WrapPeriodType.YEARLY -> 5
        }
        val maxPerFamily = when (periodType) {
            WrapPeriodType.MINI -> 1
            WrapPeriodType.SUNDAY -> 1
            WrapPeriodType.MONTHLY -> 2
            WrapPeriodType.YEARLY -> 3
        }

        // Always include Musical DNA when eligible so it anchors the TuneMind identity
        candidates.firstOrNull { it.templateId == "musical_dna_fingerprint" }?.let { dnaCard ->
            selected.add(dnaCard)
            usedFamilies[dnaCard.metricFamily] = 1
            usedCategories[dnaCard.category] = 1
        }

        // First pass: respect strict family + category diversity caps
        for (card in candidates) {
            if (selected.size >= bodyMax) break
            if (selected.any { it.templateId == card.templateId }) continue
            val famCount = usedFamilies[card.metricFamily] ?: 0
            val catCount = usedCategories[card.category] ?: 0
            if (famCount >= maxPerFamily || catCount >= maxPerCategory) continue
            selected.add(card)
            usedFamilies[card.metricFamily] = famCount + 1
            usedCategories[card.category] = catCount + 1
        }

        // Second pass: if below target minimum, relax category cap while still avoiding duplicate templateIds
        if (selected.size + 2 < minTotal) {
            for (card in candidates) {
                if (selected.size + 2 >= minTotal || selected.size >= bodyMax) break
                if (selected.any { it.templateId == card.templateId }) continue
                selected.add(card)
            }
        }

        // Sort body cards into a coherent narrative arc
        val orderedBody = selected.sortedWith(
            compareBy<WrapCard> { narrativeStageOrder(it.category) }
                .thenByDescending { it.relevanceScore }
        )

        val story = buildList {
            add(WrapCardRegistry.buildOpeningCard(stats))
            addAll(orderedBody)
            if (periodType != WrapPeriodType.MINI || orderedBody.size >= 2) {
                add(WrapCardRegistry.buildSummaryPosterCard(stats))
            }
        }
        return story.take(maxTotal)
    }

    private fun narrativeStageOrder(category: WrapCardCategory): Int = when (category) {
        WrapCardCategory.OPENING -> 0
        WrapCardCategory.LISTENING_ACTIVITY -> 1
        WrapCardCategory.SONG_RELATIONSHIPS -> 2
        WrapCardCategory.ARTIST_RELATIONSHIPS -> 3
        WrapCardCategory.MUSIC_EXPLORATION -> 4
        WrapCardCategory.REDISCOVERY -> 5
        WrapCardCategory.DOPAMINE_VAULT -> 6
        WrapCardCategory.CROSS_PLATFORM -> 7
        WrapCardCategory.MILESTONES -> 8
        WrapCardCategory.MUSICAL_DNA -> 9
        WrapCardCategory.OUTRO -> 10
    }
}
