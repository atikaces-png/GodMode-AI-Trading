package com.example.engine

import com.example.model.EmotionState
import com.example.model.ScreenshotSource
import com.example.model.SignalStatus
import com.example.model.TradeJournalEntry
import com.example.model.TradeOutcome
import com.example.model.TradingSignal
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

data class PsychologyTagDefinition(
    val tag: String,
    val positive: Boolean
)

data class PsychologyImpactMetric(
    val label: String,
    val isPositivePattern: Boolean,
    val tradesCount: Int,
    val winsCount: Int,
    val winRatePct: Double,
    val avgR: Double,
    val netPnlPct: Double
)

data class JournalAnalyticsReport(
    val totalEntries: Int,
    val resolvedEntries: Int,
    val wins: Int,
    val losses: Int,
    val breakevenCount: Int,
    val openCount: Int,
    val winRatePct: Double,
    val profitFactor: Double,
    val expectancyR: Double,
    val avgR: Double,
    val avgDisciplineScore: Double,
    val screenshotCoveragePct: Double,
    val autoCapturedCount: Int,
    val manualCount: Int,
    val positiveMindsetWinRatePct: Double,
    val tiltedMindsetWinRatePct: Double,
    val bestMindset: PsychologyImpactMetric?,
    val costliestMistakeTag: PsychologyImpactMetric?,
    val byEmotion: List<PsychologyImpactMetric>,
    val byPsychologyTag: List<PsychologyImpactMetric>,
    val equityRCurve: List<Double>,
    val disciplineTrend: List<Double>
)

object TradeJournalEngine {

    val PSYCHOLOGY_TAG_CATALOG: List<PsychologyTagDefinition> = listOf(
        PsychologyTagDefinition("Plan Followed", true),
        PsychologyTagDefinition("A+ Setup", true),
        PsychologyTagDefinition("Patience", true),
        PsychologyTagDefinition("Respected SL", true),
        PsychologyTagDefinition("Full Target Hold", true),
        PsychologyTagDefinition("Proper Sizing", true),
        PsychologyTagDefinition("FOMO Chase", false),
        PsychologyTagDefinition("Early Exit", false),
        PsychologyTagDefinition("Moved Stop Loss", false),
        PsychologyTagDefinition("Overtrading", false),
        PsychologyTagDefinition("Revenge Entry", false),
        PsychologyTagDefinition("Oversized", false)
    )

    fun inferOutcomeFromSignal(signal: TradingSignal): TradeOutcome = when (signal.signalStatus) {
        SignalStatus.TP1_HIT, SignalStatus.TP2_HIT, SignalStatus.TP3_HIT -> TradeOutcome.WIN
        SignalStatus.STOP_LOSS_HIT -> TradeOutcome.LOSS
        SignalStatus.EXPIRED, SignalStatus.CANCELLED -> when {
            signal.realizedPnlPct > 0.05 -> TradeOutcome.WIN
            signal.realizedPnlPct < -0.05 -> TradeOutcome.LOSS
            else -> TradeOutcome.BREAKEVEN
        }
        SignalStatus.OPEN -> TradeOutcome.OPEN
    }

    fun inferAutoPsychologyTags(signal: TradingSignal): List<String> {
        val tags = linkedSetOf<String>()
        when (signal.signalStatus) {
            SignalStatus.TP3_HIT -> {
                tags += "Plan Followed"
                tags += "Full Target Hold"
                if (signal.confidenceScore >= 85L) tags += "A+ Setup"
            }
            SignalStatus.TP2_HIT -> {
                tags += "Plan Followed"
                tags += "Proper Sizing"
                if (signal.confidenceScore >= 82L) tags += "A+ Setup"
            }
            SignalStatus.TP1_HIT -> {
                tags += "Plan Followed"
                tags += "Patience"
            }
            SignalStatus.STOP_LOSS_HIT -> {
                tags += "Respected SL"
                if (signal.strategiesConflicted.isNotEmpty()) tags += "Counter-Trend Risk"
            }
            SignalStatus.EXPIRED, SignalStatus.CANCELLED -> {
                tags += "Patience"
            }
            SignalStatus.OPEN -> {
                tags += "Plan Followed"
            }
        }
        if (signal.unfinishedCandle) {
            tags += "Unfinished Candle"
        }
        return tags.take(6)
    }

    fun computeDisciplineScore(
        outcome: TradeOutcome,
        emotion: EmotionState,
        tags: List<String>,
        hasScreenshot: Boolean,
        achievedR: Double
    ): Int {
        var score = 74
        if (emotion.positiveMindset) score += 10 else score -= 18
        tags.forEach { t ->
            val known = PSYCHOLOGY_TAG_CATALOG.firstOrNull { it.tag.equals(t, ignoreCase = true) }
            if (known != null) {
                score += if (known.positive) 5 else -9
            }
        }
        if (hasScreenshot) score += 4
        if (outcome == TradeOutcome.LOSS && "Respected SL" in tags && emotion.positiveMindset) {
            // Respecting stop loss calmly is good execution even on a losing trade
            score += 4
        }
        if (achievedR < -1.25) score -= 10
        return score.coerceIn(10, 100)
    }

    fun buildEntryFromSignal(
        userId: String,
        signal: TradingSignal,
        screenshotBase64: String? = null,
        emotionState: EmotionState = EmotionState.DISCIPLINED,
        extraTags: List<String> = emptyList(),
        customNotes: String? = null,
        autoCaptured: Boolean = true
    ): TradeJournalEntry {
        val outcome = inferOutcomeFromSignal(signal)
        val mergedTags = (inferAutoPsychologyTags(signal) + extraTags).distinct().take(10)
        val hasSnap = !screenshotBase64.isNullOrBlank()
        val discipline = computeDisciplineScore(
            outcome = outcome,
            emotion = emotionState,
            tags = mergedTags,
            hasScreenshot = hasSnap,
            achievedR = signal.achievedRiskReward
        )
        val defaultNote = buildString {
            append(signal.explanation)
            if (signal.strategiesAgreed.isNotEmpty()) {
                append(" Strategies: ${signal.strategiesAgreed.joinToString(", ")}.")
            }
        }.take(1400)

        return TradeJournalEntry(
            id = "jrn_${signal.signalCode.ifBlank { signal.id }}",
            userId = userId,
            signalId = signal.id.ifBlank { signal.signalCode },
            symbol = signal.symbol,
            category = signal.category,
            direction = signal.direction,
            timeframe = signal.timeframe,
            entryPrice = signal.entryPrice,
            exitPrice = signal.exitPrice,
            stopLoss = signal.stopLoss,
            takeProfit = signal.takeProfit2,
            outcome = outcome.name,
            realizedPnlPct = signal.realizedPnlPct,
            achievedR = signal.achievedRiskReward,
            mfePct = signal.mfePct,
            maePct = signal.maePct,
            disciplineScore = discipline.toLong(),
            emotionState = emotionState.name,
            psychologyTags = mergedTags,
            notes = customNotes?.takeIf { it.isNotBlank() }?.take(1500) ?: defaultNote,
            screenshotBase64 = screenshotBase64,
            screenshotSource = if (hasSnap) ScreenshotSource.AUTO_CHART.name else ScreenshotSource.NONE.name,
            aiPostTradeCritique = "Tap 'AI Screenshot Review' to run Gemini post-trade execution critique.",
            aiSetupGrade = "PENDING",
            autoCaptured = autoCaptured,
            executedAtMillis = signal.resolvedAtMillis ?: signal.generatedAtMillis.coerceAtLeast(System.currentTimeMillis())
        )
    }

    fun computeAnalytics(entries: List<TradeJournalEntry>): JournalAnalyticsReport {
        if (entries.isEmpty()) {
            return JournalAnalyticsReport(
                totalEntries = 0,
                resolvedEntries = 0,
                wins = 0,
                losses = 0,
                breakevenCount = 0,
                openCount = 0,
                winRatePct = 0.0,
                profitFactor = 0.0,
                expectancyR = 0.0,
                avgR = 0.0,
                avgDisciplineScore = 0.0,
                screenshotCoveragePct = 0.0,
                autoCapturedCount = 0,
                manualCount = 0,
                positiveMindsetWinRatePct = 0.0,
                tiltedMindsetWinRatePct = 0.0,
                bestMindset = null,
                costliestMistakeTag = null,
                byEmotion = emptyList(),
                byPsychologyTag = emptyList(),
                equityRCurve = listOf(0.0),
                disciplineTrend = emptyList()
            )
        }

        val resolved = entries.filter { it.tradeOutcome != TradeOutcome.OPEN }
        val wins = resolved.count { it.tradeOutcome == TradeOutcome.WIN }
        val losses = resolved.count { it.tradeOutcome == TradeOutcome.LOSS }
        val breakeven = resolved.count { it.tradeOutcome == TradeOutcome.BREAKEVEN }
        val openCount = entries.count { it.tradeOutcome == TradeOutcome.OPEN }

        val decidedCount = wins + losses
        val winRate = if (decidedCount > 0) (wins * 100.0) / decidedCount else 0.0
        val grossWinR = resolved.filter { it.achievedR > 0.0 }.sumOf { it.achievedR }
        val grossLossR = abs(resolved.filter { it.achievedR < 0.0 }.sumOf { it.achievedR })
        val profitFactor = when {
            grossLossR > 0.0001 -> grossWinR / grossLossR
            grossWinR > 0.0 -> 9.99
            else -> 0.0
        }
        val avgR = if (resolved.isNotEmpty()) resolved.map { it.achievedR }.average() else 0.0
        val avgWinR = if (wins > 0) resolved.filter { it.tradeOutcome == TradeOutcome.WIN }.map { it.achievedR }.average() else 0.0
        val avgLossMagR = if (losses > 0) abs(resolved.filter { it.tradeOutcome == TradeOutcome.LOSS }.map { it.achievedR }.average()) else 0.0
        val pWin = winRate / 100.0
        val expectancyR = (pWin * avgWinR) - ((1.0 - pWin) * avgLossMagR)

        val avgDiscipline = entries.map { it.disciplineScore.toDouble() }.average()
        val withShots = entries.count { !it.screenshotBase64.isNullOrBlank() || it.screenshotKind != ScreenshotSource.NONE }
        val shotCoverage = (withShots * 100.0) / entries.size
        val autoCount = entries.count { it.autoCaptured }
        val manualCount = entries.size - autoCount

        // Mindset comparison
        val posMindsetResolved = resolved.filter { it.emotion.positiveMindset && (it.tradeOutcome == TradeOutcome.WIN || it.tradeOutcome == TradeOutcome.LOSS) }
        val negMindsetResolved = resolved.filter { !it.emotion.positiveMindset && (it.tradeOutcome == TradeOutcome.WIN || it.tradeOutcome == TradeOutcome.LOSS) }
        val posWinRate = if (posMindsetResolved.isNotEmpty()) {
            posMindsetResolved.count { it.tradeOutcome == TradeOutcome.WIN } * 100.0 / posMindsetResolved.size
        } else 0.0
        val negWinRate = if (negMindsetResolved.isNotEmpty()) {
            negMindsetResolved.count { it.tradeOutcome == TradeOutcome.WIN } * 100.0 / negMindsetResolved.size
        } else 0.0

        val byEmotion = entries
            .groupBy { it.emotion }
            .map { (emotion, group) ->
                val resGroup = group.filter { it.tradeOutcome != TradeOutcome.OPEN }
                val gWins = resGroup.count { it.tradeOutcome == TradeOutcome.WIN }
                val gDecided = resGroup.count { it.tradeOutcome == TradeOutcome.WIN || it.tradeOutcome == TradeOutcome.LOSS }
                PsychologyImpactMetric(
                    label = emotion.label,
                    isPositivePattern = emotion.positiveMindset,
                    tradesCount = group.size,
                    winsCount = gWins,
                    winRatePct = if (gDecided > 0) gWins * 100.0 / gDecided else 0.0,
                    avgR = if (resGroup.isNotEmpty()) resGroup.map { it.achievedR }.average() else 0.0,
                    netPnlPct = resGroup.sumOf { it.realizedPnlPct }
                )
            }
            .sortedByDescending { it.avgR }

        val tagBuckets = linkedMapOf<String, MutableList<TradeJournalEntry>>()
        entries.forEach { entry ->
            entry.psychologyTags.distinct().forEach { tag ->
                tagBuckets.getOrPut(tag) { mutableListOf() }.add(entry)
            }
        }
        val byTag = tagBuckets.map { (tag, group) ->
            val resGroup = group.filter { it.tradeOutcome != TradeOutcome.OPEN }
            val gWins = resGroup.count { it.tradeOutcome == TradeOutcome.WIN }
            val gDecided = resGroup.count { it.tradeOutcome == TradeOutcome.WIN || it.tradeOutcome == TradeOutcome.LOSS }
            val catalogPositive = PSYCHOLOGY_TAG_CATALOG.firstOrNull { it.tag.equals(tag, ignoreCase = true) }?.positive
                ?: (resGroup.sumOf { it.achievedR } >= 0.0)
            PsychologyImpactMetric(
                label = tag,
                isPositivePattern = catalogPositive,
                tradesCount = group.size,
                winsCount = gWins,
                winRatePct = if (gDecided > 0) gWins * 100.0 / gDecided else 0.0,
                avgR = if (resGroup.isNotEmpty()) resGroup.map { it.achievedR }.average() else 0.0,
                netPnlPct = resGroup.sumOf { it.realizedPnlPct }
            )
        }.sortedByDescending { it.tradesCount }

        val bestMindset = byEmotion
            .filter { it.tradesCount >= 1 }
            .maxByOrNull { it.avgR * 10.0 + it.winRatePct * 0.1 }

        val costliestMistake = byTag
            .filter { !it.isPositivePattern || it.avgR < 0.0 }
            .minByOrNull { it.avgR }

        val chronological = entries.sortedBy { it.executedAtMillis }
        val equityR = mutableListOf(0.0)
        var cumR = 0.0
        chronological.filter { it.tradeOutcome != TradeOutcome.OPEN }.forEach { e ->
            cumR += e.achievedR
            equityR += cumR
        }
        val disciplineTrend = chronological.map { it.disciplineScore.toDouble() }

        return JournalAnalyticsReport(
            totalEntries = entries.size,
            resolvedEntries = resolved.size,
            wins = wins,
            losses = losses,
            breakevenCount = breakeven,
            openCount = openCount,
            winRatePct = winRate,
            profitFactor = min(99.9, max(0.0, profitFactor)),
            expectancyR = expectancyR,
            avgR = avgR,
            avgDisciplineScore = avgDiscipline,
            screenshotCoveragePct = shotCoverage,
            autoCapturedCount = autoCount,
            manualCount = manualCount,
            positiveMindsetWinRatePct = posWinRate,
            tiltedMindsetWinRatePct = negWinRate,
            bestMindset = bestMindset,
            costliestMistakeTag = costliestMistake,
            byEmotion = byEmotion,
            byPsychologyTag = byTag,
            equityRCurve = equityR,
            disciplineTrend = disciplineTrend
        )
    }
}
