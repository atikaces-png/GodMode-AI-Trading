package com.example.engine

import com.example.model.EventRiskLevel
import com.example.model.MarketCategory
import com.example.model.MarketQuote
import com.example.model.NewsEventItem
import com.example.model.SignalEvaluation
import java.util.Locale
import kotlin.math.roundToInt

enum class SentimentZone(
    val label: String,
    val shortLabel: String,
    val rangeText: String
) {
    EXTREME_FEAR("Extreme Fear", "Ext. Fear", "0–19"),
    FEAR("Fear", "Fear", "20–39"),
    NEUTRAL("Neutral", "Neutral", "40–59"),
    GREED("Greed", "Greed", "60–79"),
    EXTREME_GREED("Extreme Greed", "Ext. Greed", "80–100");

    companion object {
        fun fromScore(score: Int): SentimentZone = when (score.coerceIn(0, 100)) {
            in 0..19 -> EXTREME_FEAR
            in 20..39 -> FEAR
            in 40..59 -> NEUTRAL
            in 60..79 -> GREED
            else -> EXTREME_GREED
        }
    }
}

data class SentimentFactor(
    val name: String,
    val score: Int,
    val detail: String
)

data class CategorySentiment(
    val category: MarketCategory,
    val score: Int,
    val zone: SentimentZone,
    val instrumentCount: Int,
    val bullishCount: Int,
    val bearishCount: Int,
    val avgChange24hPct: Double,
    val avgRsi14: Double,
    val avgVolatilityExpansion: Double,
    val driverSummary: String
)

data class GlobalSentimentSnapshot(
    val globalScore: Int,
    val zone: SentimentZone,
    val riskAppetiteRegime: String,
    val byCategory: Map<MarketCategory, CategorySentiment>,
    val factors: List<SentimentFactor>,
    val totalInstrumentsAnalyzed: Int,
    val hasLiveData: Boolean,
    val summaryHeadline: String,
    val updatedAtMillis: Long
)

object MarketSentimentEngine {

    fun compute(
        quotes: Map<String, MarketQuote>,
        evaluations: Map<String, SignalEvaluation>,
        newsItems: List<NewsEventItem>,
        nowMillis: Long = System.currentTimeMillis()
    ): GlobalSentimentSnapshot {
        val allSymbols = (quotes.keys + evaluations.keys).distinct()
        if (allSymbols.isEmpty()) {
            val emptyCats = MarketCategory.entries.associateWith { cat ->
                CategorySentiment(
                    category = cat,
                    score = 50,
                    zone = SentimentZone.NEUTRAL,
                    instrumentCount = 0,
                    bullishCount = 0,
                    bearishCount = 0,
                    avgChange24hPct = 0.0,
                    avgRsi14 = 50.0,
                    avgVolatilityExpansion = 1.0,
                    driverSummary = "Awaiting ${cat.label} scan"
                )
            }
            return GlobalSentimentSnapshot(
                globalScore = 50,
                zone = SentimentZone.NEUTRAL,
                riskAppetiteRegime = "AWAITING MARKET DATA",
                byCategory = emptyCats,
                factors = listOf(
                    SentimentFactor("Trend & Breadth", 50, "Run market scan to compute cross-asset trend"),
                    SentimentFactor("Momentum & RSI", 50, "Pending indicator readings"),
                    SentimentFactor("Volatility Regime", 50, "Pending ATR & Bollinger readings"),
                    SentimentFactor("Macro & Event Risk", computeMacroScore(newsItems, nowMillis).first, computeMacroScore(newsItems, nowMillis).second)
                ),
                totalInstrumentsAnalyzed = 0,
                hasLiveData = false,
                summaryHeadline = "Run a scan to stream real-time Forex, Crypto, and Stock sentiment.",
                updatedAtMillis = nowMillis
            )
        }

        val (macroScore, macroDetail) = computeMacroScore(newsItems, nowMillis)

        val categoryResults = MarketCategory.entries.associateWith { cat ->
            computeCategorySentiment(cat, quotes, evaluations, macroScore)
        }

        val activeCats = categoryResults.values.filter { it.instrumentCount > 0 }
        val totalAssets = activeCats.sumOf { it.instrumentCount }

        val weightedMarketScore = if (activeCats.isNotEmpty()) {
            // Equal-weighted cross-asset risk appetite across active asset classes (FX, Crypto, Stocks)
            activeCats.map { it.score }.average()
        } else 50.0

        // Blend cross-asset technical sentiment (85%) with macro/news risk sentiment (15%)
        val globalScore = (weightedMarketScore * 0.85 + macroScore * 0.15)
            .roundToInt()
            .coerceIn(0, 100)
        val zone = SentimentZone.fromScore(globalScore)

        val allEvals = evaluations.values.toList()
        val allQuotes = quotes.values.toList()

        val bullishTotal = allEvals.count { it.trendDirection.equals("BULLISH", ignoreCase = true) }
        val bearishTotal = allEvals.count { it.trendDirection.equals("BEARISH", ignoreCase = true) }
        val breadthRatio = if (allEvals.isNotEmpty()) {
            (bullishTotal - bearishTotal).toDouble() / allEvals.size.toDouble()
        } else {
            val posQ = allQuotes.count { it.change24hPct > 0.0 }
            val negQ = allQuotes.count { it.change24hPct < 0.0 }
            if (allQuotes.isNotEmpty()) (posQ - negQ).toDouble() / allQuotes.size.toDouble() else 0.0
        }
        val breadthScore = (50.0 + breadthRatio * 42.0).roundToInt().coerceIn(0, 100)

        val avgRsi = if (allEvals.isNotEmpty()) allEvals.map { it.indicatorSnapshot.rsi14 }.average() else 50.0
        val avgChg = if (allQuotes.isNotEmpty()) allQuotes.map { it.change24hPct }.average() else 0.0
        val momentumScore = ((avgRsi.coerceIn(20.0, 80.0) - 20.0) / 60.0 * 70.0 +
            (50.0 + avgChg.coerceIn(-8.0, 8.0) * 5.0) * 0.3).roundToInt().coerceIn(0, 100)

        val avgVolExp = if (allEvals.isNotEmpty()) {
            allEvals.map {
                maxOf(it.indicatorSnapshot.atrExpansionRatio, it.indicatorSnapshot.bbBandwidthExpansionRatio)
            }.average()
        } else 1.0
        // Calm/orderly volatility (~1.0x) supports Greed; sudden spike (>1.6x) drives Fear
        val volCalmScore = (82.0 - (avgVolExp - 1.0).coerceIn(-0.3, 2.0) * 38.0).roundToInt().coerceIn(5, 95)

        val factors = listOf(
            SentimentFactor(
                name = "Trend & Breadth",
                score = breadthScore,
                detail = "$bullishTotal bullish vs $bearishTotal bearish across ${allEvals.size.coerceAtLeast(allQuotes.size)} assets"
            ),
            SentimentFactor(
                name = "Momentum & RSI",
                score = momentumScore,
                detail = "Avg RSI(14) ${String.format(Locale.US, "%.1f", avgRsi)} • Avg 24h ${String.format(Locale.US, "%+.2f%%", avgChg)}"
            ),
            SentimentFactor(
                name = "Volatility Calm",
                score = volCalmScore,
                detail = "Avg ATR/BB expansion ${String.format(Locale.US, "%.2fx", avgVolExp)}"
            ),
            SentimentFactor(
                name = "Macro & News",
                score = macroScore,
                detail = macroDetail
            )
        )

        val regime = when {
            globalScore >= 72 -> "RISK-ON EXPANSION"
            globalScore >= 58 -> "MILD RISK-ON"
            globalScore in 42..57 -> "BALANCED ROTATION"
            globalScore >= 28 -> "DEFENSIVE CAUTION"
            else -> "RISK-OFF STRESS"
        }

        val fxScore = categoryResults[MarketCategory.FOREX]?.score ?: 50
        val crScore = categoryResults[MarketCategory.CRYPTO]?.score ?: 50
        val stScore = categoryResults[MarketCategory.STOCK]?.score ?: 50

        val headline = "${zone.label} ($globalScore/100): FX $fxScore • Crypto $crScore • Stocks $stScore"

        return GlobalSentimentSnapshot(
            globalScore = globalScore,
            zone = zone,
            riskAppetiteRegime = regime,
            byCategory = categoryResults,
            factors = factors,
            totalInstrumentsAnalyzed = totalAssets,
            hasLiveData = true,
            summaryHeadline = headline,
            updatedAtMillis = nowMillis
        )
    }

    private fun computeCategorySentiment(
        category: MarketCategory,
        quotes: Map<String, MarketQuote>,
        evaluations: Map<String, SignalEvaluation>,
        macroScore: Int
    ): CategorySentiment {
        val catQuotes = quotes.values.filter { it.category == category }
        val catEvals = evaluations.values.filter { it.category == category }
        val count = maxOf(catQuotes.size, catEvals.size)

        if (count == 0) {
            return CategorySentiment(
                category = category,
                score = 50,
                zone = SentimentZone.NEUTRAL,
                instrumentCount = 0,
                bullishCount = 0,
                bearishCount = 0,
                avgChange24hPct = 0.0,
                avgRsi14 = 50.0,
                avgVolatilityExpansion = 1.0,
                driverSummary = "No scanned ${category.label} instruments yet"
            )
        }

        val avgChg = if (catQuotes.isNotEmpty()) catQuotes.map { it.change24hPct }.average() else 0.0
        val avgRsi = if (catEvals.isNotEmpty()) catEvals.map { it.indicatorSnapshot.rsi14 }.average() else 50.0
        val avgVol = if (catEvals.isNotEmpty()) {
            catEvals.map { maxOf(it.indicatorSnapshot.atrExpansionRatio, it.indicatorSnapshot.bbBandwidthExpansionRatio) }.average()
        } else 1.0

        var bullish = 0
        var bearish = 0
        var riskOnAdjustedTrendScoreSum = 0.0

        if (catEvals.isNotEmpty()) {
            for (ev in catEvals) {
                val isBullTrend = ev.trendDirection.equals("BULLISH", ignoreCase = true)
                val isBearTrend = ev.trendDirection.equals("BEARISH", ignoreCase = true)
                if (isBullTrend) bullish++ else if (isBearTrend) bearish++

                // For Forex risk appetite: USD strength pairs (USD/CHF, USD/CAD, USD/JPY) and Gold (XAU/USD)
                // rising sharply reflect defensive/safe-haven demand rather than pure risk-on appetite.
                val isSafeHavenOrUsdBase = category == MarketCategory.FOREX &&
                    (ev.symbol.startsWith("USD/") || ev.symbol.startsWith("XAU/") || ev.symbol.startsWith("XAG/"))

                val rawDir = when {
                    isBullTrend -> 1.0
                    isBearTrend -> -1.0
                    else -> 0.0
                }
                val riskOnDir = if (isSafeHavenOrUsdBase) rawDir * -0.4 else rawDir
                val rsiComp = ((ev.indicatorSnapshot.rsi14.coerceIn(20.0, 80.0) - 50.0) / 30.0) *
                    (if (isSafeHavenOrUsdBase) 0.35 else 1.0)
                val quoteChg = quotes[ev.symbol]?.change24hPct ?: 0.0
                val chgNorm = when (category) {
                    MarketCategory.FOREX -> (quoteChg / 1.5).coerceIn(-1.0, 1.0)
                    MarketCategory.CRYPTO -> (quoteChg / 6.0).coerceIn(-1.0, 1.0)
                    MarketCategory.STOCK -> (quoteChg / 3.0).coerceIn(-1.0, 1.0)
                } * (if (isSafeHavenOrUsdBase) -0.35 else 1.0)

                val assetRiskScore = 50.0 + riskOnDir * 24.0 + rsiComp * 16.0 + chgNorm * 12.0
                riskOnAdjustedTrendScoreSum += assetRiskScore
            }
        } else {
            for (q in catQuotes) {
                if (q.change24hPct > 0.05) bullish++ else if (q.change24hPct < -0.05) bearish++
                val scale = when (category) {
                    MarketCategory.FOREX -> 1.5
                    MarketCategory.CRYPTO -> 6.0
                    MarketCategory.STOCK -> 3.0
                }
                val chgNorm = (q.change24hPct / scale).coerceIn(-1.0, 1.0)
                riskOnAdjustedTrendScoreSum += 50.0 + chgNorm * 35.0
            }
        }

        val techScore = riskOnAdjustedTrendScoreSum / count
        val volPenalty = ((avgVol - 1.15).coerceIn(0.0, 2.0)) * 12.0
        val blended = (techScore - volPenalty) * 0.90 + macroScore * 0.10
        val finalScore = blended.roundToInt().coerceIn(0, 100)
        val zone = SentimentZone.fromScore(finalScore)

        val summary = "$bullish bull / $bearish bear • Avg 24h ${String.format(Locale.US, "%+.2f%%", avgChg)} • RSI ${String.format(Locale.US, "%.1f", avgRsi)}"

        return CategorySentiment(
            category = category,
            score = finalScore,
            zone = zone,
            instrumentCount = count,
            bullishCount = bullish,
            bearishCount = bearish,
            avgChange24hPct = avgChg,
            avgRsi14 = avgRsi,
            avgVolatilityExpansion = avgVol,
            driverSummary = summary
        )
    }

    private fun computeMacroScore(
        newsItems: List<NewsEventItem>,
        nowMillis: Long
    ): Pair<Int, String> {
        if (newsItems.isEmpty()) return 50 to "No active macro calendar events"
        val relevant = newsItems.take(25)
        var bull = 0
        var bear = 0
        var highRiskNear = 0
        for (item in relevant) {
            when {
                item.impactBias.equals("BULLISH", ignoreCase = true) -> bull++
                item.impactBias.equals("BEARISH", ignoreCase = true) -> bear++
            }
            val nearWindow = kotlin.math.abs(item.publishedAtMillis - nowMillis) <= 4L * 3600L * 1000L
            if (item.riskLevel == EventRiskLevel.HIGH && nearWindow) {
                highRiskNear++
            }
        }
        val netBias = (bull - bear).toDouble() / relevant.size.coerceAtLeast(1)
        val eventCautionPenalty = minOf(18.0, highRiskNear * 5.0)
        val score = (52.0 + netBias * 32.0 - eventCautionPenalty).roundToInt().coerceIn(10, 90)
        val detail = "$bull bullish / $bear bearish macro • $highRiskNear high-risk window"
        return score to detail
    }
}
