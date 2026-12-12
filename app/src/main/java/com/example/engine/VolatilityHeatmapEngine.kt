package com.example.engine

import com.example.model.Candle
import com.example.model.MarketCategory
import com.example.model.MarketQuote
import com.example.model.SignalEvaluation
import com.example.model.UserProfile
import kotlin.math.roundToInt

enum class VolatilityRegime(val label: String, val shortLabel: String) {
    DEEP_SQUEEZE("Coiled Squeeze", "SQUEEZE"),
    CONTRACTION("Contracting", "QUIET"),
    NORMAL("Normal Regime", "NORMAL"),
    MODERATE_EXPANSION("Expanding", "EXPAND"),
    EXTREME_EXPANSION("Breakout Spike", "SPIKE");

    val isExpanding: Boolean
        get() = this == MODERATE_EXPANSION || this == EXTREME_EXPANSION

    val isContracting: Boolean
        get() = this == DEEP_SQUEEZE || this == CONTRACTION
}

data class AssetVolatilityTile(
    val symbol: String,
    val assetName: String,
    val category: MarketCategory,
    val price: Double,
    val atr14: Double,
    val atrPctOfPrice: Double,
    val atrExpansionRatio: Double,
    val bbWidthExpansionRatio: Double,
    val intradayRangePct: Double,
    val volatilityPercentile: Int,
    val isSqueeze: Boolean,
    val isAlertSpike: Boolean,
    val regime: VolatilityRegime,
    val recentAtrSparkline: List<Double>,
    val updatedAtMillis: Long
)

data class CategoryVolatilitySummary(
    val category: MarketCategory,
    val instrumentCount: Int,
    val avgAtrExpansion: Double,
    val expandingCount: Int,
    val contractingCount: Int,
    val squeezeCount: Int,
    val spikeCount: Int,
    val hottestSymbol: String?,
    val hottestRatio: Double
)

data class VolatilityHeatmapSnapshot(
    val tiles: List<AssetVolatilityTile>,
    val byCategory: Map<MarketCategory, CategoryVolatilitySummary>,
    val avgAtrExpansion: Double,
    val expandingCount: Int,
    val contractingCount: Int,
    val squeezeCount: Int,
    val spikeCount: Int,
    val atrAlertThreshold: Double,
    val bbAlertThreshold: Double,
    val hottestAsset: AssetVolatilityTile?,
    val tightestSqueezeAsset: AssetVolatilityTile?,
    val hasLiveData: Boolean,
    val updatedAtMillis: Long
)

object VolatilityHeatmapEngine {

    fun compute(
        quotes: Map<String, MarketQuote>,
        evaluations: Map<String, SignalEvaluation> = emptyMap(),
        profile: UserProfile = UserProfile(),
        nowMillis: Long = System.currentTimeMillis()
    ): VolatilityHeatmapSnapshot {
        val atrThreshold = profile.atrExpansionThreshold.coerceIn(1.05, 5.0)
        val bbThreshold = profile.bbExpansionThreshold.coerceIn(1.05, 5.0)

        val tiles = quotes.values
            .filter { it.candles.size >= 16 }
            .mapNotNull { quote ->
                buildTile(
                    quote = quote,
                    evaluation = evaluations[quote.symbol],
                    atrThreshold = atrThreshold,
                    bbThreshold = bbThreshold
                )
            }
            .sortedByDescending { it.atrExpansionRatio }

        val byCategory = MarketCategory.entries.associateWith { cat ->
            val catTiles = tiles.filter { it.category == cat }
            val hottest = catTiles.maxByOrNull { it.atrExpansionRatio }
            CategoryVolatilitySummary(
                category = cat,
                instrumentCount = catTiles.size,
                avgAtrExpansion = if (catTiles.isNotEmpty()) catTiles.map { it.atrExpansionRatio }.average() else 1.0,
                expandingCount = catTiles.count { it.regime.isExpanding },
                contractingCount = catTiles.count { it.regime.isContracting },
                squeezeCount = catTiles.count { it.isSqueeze },
                spikeCount = catTiles.count { it.isAlertSpike },
                hottestSymbol = hottest?.symbol,
                hottestRatio = hottest?.atrExpansionRatio ?: 1.0
            )
        }

        val avgAtr = if (tiles.isNotEmpty()) tiles.map { it.atrExpansionRatio }.average() else 1.0

        return VolatilityHeatmapSnapshot(
            tiles = tiles,
            byCategory = byCategory,
            avgAtrExpansion = avgAtr,
            expandingCount = tiles.count { it.regime.isExpanding },
            contractingCount = tiles.count { it.regime.isContracting },
            squeezeCount = tiles.count { it.isSqueeze },
            spikeCount = tiles.count { it.isAlertSpike },
            atrAlertThreshold = atrThreshold,
            bbAlertThreshold = bbThreshold,
            hottestAsset = tiles.maxByOrNull { it.atrExpansionRatio },
            tightestSqueezeAsset = tiles.minByOrNull { minOf(it.atrExpansionRatio, it.bbWidthExpansionRatio) },
            hasLiveData = tiles.isNotEmpty(),
            updatedAtMillis = nowMillis
        )
    }

    internal fun buildTile(
        quote: MarketQuote,
        evaluation: SignalEvaluation?,
        atrThreshold: Double,
        bbThreshold: Double
    ): AssetVolatilityTile? {
        val (closedCandles, _) = TechnicalIndicators.confirmedCandles(quote.candles)
        val candles = if (closedCandles.size >= 16) closedCandles else quote.candles
        if (candles.size < 16) return null

        val closes = candles.map { it.close }
        val atrSeries = TechnicalIndicators.atrSeries(candles, 14)
        if (atrSeries.isEmpty()) return null

        val currentAtr = evaluation?.indicatorSnapshot?.atr14?.takeIf { it > 0.0 } ?: atrSeries.last()
        val lastPrice = quote.price.takeIf { it > 0.0 } ?: candles.last().close
        val atrPct = if (lastPrice > 0.0) (currentAtr / lastPrice) * 100.0 else 0.0

        val atrExp = evaluation?.indicatorSnapshot?.atrExpansionRatio
            ?: TechnicalIndicators.atrExpansionRatio(candles, 14, 20)
        val bbExp = evaluation?.indicatorSnapshot?.bbBandwidthExpansionRatio
            ?: TechnicalIndicators.bollingerBandwidthExpansionRatio(closes, 20, 2.0, 20)

        val lastCandle = candles.last()
        val intradayRangePct = if (lastCandle.close > 0.0) {
            ((lastCandle.high - lastCandle.low) / lastCandle.close) * 100.0
        } else 0.0

        // Percentile rank of current ATR across trailing up-to-60 candles
        val windowAtr = atrSeries.takeLast(60)
        val currentWindowAtr = windowAtr.last()
        val belowOrEq = windowAtr.count { it <= currentWindowAtr }
        val percentile = ((belowOrEq.toDouble() / windowAtr.size.coerceAtLeast(1)) * 100.0)
            .roundToInt()
            .coerceIn(1, 100)

        // Trailing 12-bar normalized ATR expansion sparkline (relative to 20-bar rolling baseline)
        val baseline = atrSeries.dropLast(1).takeLast(20).filter { it > 0.0 }.ifEmpty { listOf(currentAtr) }.average()
        val sparkline = atrSeries.takeLast(12).map { value ->
            if (baseline > 1e-12) (value / baseline).coerceIn(0.2, 4.0) else 1.0
        }

        val isSqueeze = (atrExp <= 0.82 && bbExp <= 0.88) || bbExp <= 0.72
        val isAlertSpike = atrExp >= atrThreshold || bbExp >= bbThreshold

        val regime = when {
            atrExp >= maxOf(1.60, atrThreshold) || bbExp >= maxOf(1.60, bbThreshold) -> VolatilityRegime.EXTREME_EXPANSION
            atrExp >= 1.20 || bbExp >= 1.25 -> VolatilityRegime.MODERATE_EXPANSION
            isSqueeze || atrExp < 0.72 -> VolatilityRegime.DEEP_SQUEEZE
            atrExp <= 0.85 || bbExp <= 0.85 -> VolatilityRegime.CONTRACTION
            else -> VolatilityRegime.NORMAL
        }

        return AssetVolatilityTile(
            symbol = quote.symbol,
            assetName = quote.assetName,
            category = quote.category,
            price = lastPrice,
            atr14 = currentAtr,
            atrPctOfPrice = atrPct,
            atrExpansionRatio = atrExp,
            bbWidthExpansionRatio = bbExp,
            intradayRangePct = intradayRangePct,
            volatilityPercentile = percentile,
            isSqueeze = isSqueeze,
            isAlertSpike = isAlertSpike,
            regime = regime,
            recentAtrSparkline = sparkline,
            updatedAtMillis = quote.updatedAtMillis
        )
    }
}
