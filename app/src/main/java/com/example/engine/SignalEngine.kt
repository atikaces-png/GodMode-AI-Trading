package com.example.engine

import com.example.model.Candle
import com.example.model.IndicatorSnapshot
import com.example.model.MarketCategory
import com.example.model.SignalEvaluation
import com.example.model.SignalQualityTier
import com.example.model.SignalStatus
import com.example.model.StrategyVote
import com.example.model.Timeframe
import com.example.model.TradingSignal
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

object SignalEngine {

    /**
     * Evaluates a market instrument using multi-timeframe alignment and the 8-strategy ensemble.
     * Never forces a signal: returns verdict="WAIT" & actionable=false when strategies conflict or score < 70.
     */
    fun evaluateInstrument(
        symbol: String,
        assetName: String,
        category: MarketCategory,
        primaryTimeframe: Timeframe,
        timeframeCandles: Map<Timeframe, List<Candle>>,
        historicalResolvedSignals: List<TradingSignal> = emptyList(),
        hasHighEventNewsRisk: Boolean = false
    ): SignalEvaluation? {
        val primaryRaw = timeframeCandles[primaryTimeframe].orEmpty()
        if (primaryRaw.size < 30) return null

        val snap = TechnicalIndicators.analyze(primaryRaw)
        val closedPrimary = TechnicalIndicators.confirmedCandles(primaryRaw).first
        val entryPrice = closedPrimary.last().close
        if (entryPrice <= 0.0) return null

        // Multi-timeframe trend map (5M..1W)
        val mtfAlignment = mutableMapOf<String, String>()
        var htfBullScore = 0
        var htfBearScore = 0
        for (tf in Timeframe.entries) {
            val tfCandles = timeframeCandles[tf]
            if (tfCandles != null && tfCandles.size >= 20) {
                val tfSnap = TechnicalIndicators.analyze(tfCandles)
                mtfAlignment[tf.code] = tfSnap.trendDirection
                val weight = if (tf.minutes >= Timeframe.H4.minutes) 2 else 1
                if (tfSnap.trendDirection == "BULLISH") htfBullScore += weight
                else if (tfSnap.trendDirection == "BEARISH") htfBearScore += weight
            } else {
                mtfAlignment[tf.code] = "N/A"
            }
        }

        // Evaluate 8 independent strategies
        val votes = evaluateEnsemble(entryPrice, snap, htfBullScore, htfBearScore)
        val bullVotes = votes.filter { it.direction == "BUY" }
        val bearVotes = votes.filter { it.direction == "SELL" }

        val bullWeight = bullVotes.sumOf { it.weightScore }
        val bearWeight = bearVotes.sumOf { it.weightScore }
        val dominantDirection = when {
            bullWeight > bearWeight -> "BUY"
            bearWeight > bullWeight -> "SELL"
            else -> "WAIT"
        }

        val conflictDetected =
            (bullVotes.size >= 2 && bearVotes.size >= 2 && abs(bullWeight - bearWeight) < 22.0) ||
                dominantDirection == "WAIT"

        val dominantWeight = max(bullWeight, bearWeight)
        val opposingWeight = min(bullWeight, bearWeight)
        val netAgreementRatio = ((dominantWeight - opposingWeight) / 100.0).coerceIn(0.0, 1.0)
        val rawTechnicalScore = (52.0 + netAgreementRatio * 46.0).roundToInt().coerceIn(0, 100)

        // Calibrate confidence score using historical out-of-sample / resolved performance
        val resolvedSample = historicalResolvedSignals.filter {
            it.signalStatus != SignalStatus.OPEN && it.signalStatus != SignalStatus.CANCELLED
        }
        val calibratedConfidence = calibrateConfidence(
            technicalScore = rawTechnicalScore,
            resolvedSignals = resolvedSample,
            hasHighEventNewsRisk = hasHighEventNewsRisk
        )
        val statisticallyValidated = resolvedSample.size >= 15 &&
            (resolvedSample.count { it.realizedPnlPct > 0 }.toDouble() / resolvedSample.size) >= 0.52

        val qualityTier = SignalQualityTier.fromScore(calibratedConfidence, statisticallyValidated)
        val agreedCount = if (dominantDirection == "BUY") bullVotes.size else bearVotes.size
        val conflictedList = if (dominantDirection == "BUY") bearVotes.map { it.strategyName } else bullVotes.map { it.strategyName }
        val agreedList = if (dominantDirection == "BUY") bullVotes.map { it.strategyName } else bearVotes.map { it.strategyName }

        // Actionable only if no significant strategy conflict, >= 3 independent strategies agree,
        // confidence >= 70, and no blocking high-impact event news flag
        val actionable = !conflictDetected &&
            agreedCount >= 3 &&
            calibratedConfidence >= 70 &&
            !hasHighEventNewsRisk

        val finalVerdict = if (actionable) dominantDirection else "WAIT"

        val atrSafe = max(snap.atr14, entryPrice * 0.0025)
        val zoneHalf = atrSafe * 0.25
        val slDist = atrSafe * 1.5
        val stopLoss = if (dominantDirection == "SELL") {
            max(entryPrice + slDist, snap.nearestResistance + atrSafe * 0.25)
        } else {
            min(entryPrice - slDist, snap.nearestSupport - atrSafe * 0.25)
        }.let { candidate ->
            // Bound SL between 0.8x and 2.8x ATR so R:R stays disciplined
            val dist = abs(entryPrice - candidate).coerceIn(atrSafe * 0.9, atrSafe * 2.8)
            if (dominantDirection == "SELL") entryPrice + dist else entryPrice - dist
        }
        val riskDist = abs(entryPrice - stopLoss)
        val sign = if (dominantDirection == "SELL") -1.0 else 1.0
        val tp1 = entryPrice + sign * riskDist * 1.0
        val tp2 = entryPrice + sign * riskDist * 2.0
        val tp3 = entryPrice + sign * riskDist * 3.0

        val indicatorsSummary = buildSupportingIndicators(entryPrice, snap)
        val explanation = when {
            hasHighEventNewsRisk -> "WAIT: High-impact macro/news event risk detected. Capital preservation active."
            conflictDetected -> "WAIT: Strategy ensemble conflict (${bullVotes.size} BUY vs ${bearVotes.size} SELL)."
            !actionable -> "WAIT / Watchlist: Model score $calibratedConfidence/100 below 70 threshold or insufficient consensus ($agreedCount/8)."
            else -> "${agreedCount}/8 strategies aligned $finalVerdict on ${primaryTimeframe.code}. " +
                "HTF trend ${snap.trendDirection} (ADX ${fmt(snap.adx14)}), RSI ${fmt(snap.rsi14)}, " +
                "calibrated score $calibratedConfidence/100."
        }

        return SignalEvaluation(
            symbol = symbol,
            assetName = assetName,
            category = category,
            timeframe = primaryTimeframe,
            verdict = finalVerdict,
            actionable = actionable,
            confidenceScore = calibratedConfidence,
            technicalScore = rawTechnicalScore,
            qualityTier = qualityTier,
            entryPrice = entryPrice,
            entryZoneLow = entryPrice - zoneHalf,
            entryZoneHigh = entryPrice + zoneHalf,
            stopLoss = stopLoss,
            takeProfit1 = tp1,
            takeProfit2 = tp2,
            takeProfit3 = tp3,
            riskRewardRatio = 2.0,
            trendDirection = snap.trendDirection,
            marketCondition = snap.marketCondition,
            supportingIndicators = indicatorsSummary,
            strategyVotes = votes,
            strategiesAgreed = agreedList,
            strategiesConflicted = conflictedList,
            timeframeAlignment = mtfAlignment,
            explanation = explanation,
            unfinishedCandle = snap.unfinishedCandle,
            indicatorSnapshot = snap
        )
    }

    private fun evaluateEnsemble(
        price: Double,
        snap: IndicatorSnapshot,
        htfBullScore: Int,
        htfBearScore: Int
    ): List<StrategyVote> {
        val votes = mutableListOf<StrategyVote>()

        // 1. Trend-Following Strategy
        val trendBias = when {
            snap.ema9 > snap.ema21 && snap.ema21 > snap.ema50 && snap.ichimokuTenkan >= snap.ichimokuKijun && snap.adx14 >= 18.0 -> "BUY"
            snap.ema9 < snap.ema21 && snap.ema21 < snap.ema50 && snap.ichimokuTenkan <= snap.ichimokuKijun && snap.adx14 >= 18.0 -> "SELL"
            else -> "NEUTRAL"
        }
        votes += StrategyVote(
            "Trend Following",
            trendBias,
            if (trendBias == "NEUTRAL") 0.0 else 16.0,
            "EMA9/21/50 + Ichimoku + ADX(${fmt(snap.adx14)})"
        )

        // 2. Momentum Strategy
        val momBias = when {
            snap.macdHistogram > 0 && snap.rsi14 in 48.0..72.0 && snap.stochRsiK >= snap.stochRsiD -> "BUY"
            snap.macdHistogram < 0 && snap.rsi14 in 28.0..52.0 && snap.stochRsiK <= snap.stochRsiD -> "SELL"
            else -> "NEUTRAL"
        }
        votes += StrategyVote(
            "Momentum",
            momBias,
            if (momBias == "NEUTRAL") 0.0 else 14.0,
            "RSI(${fmt(snap.rsi14)}), MACD Hist, StochRSI(${fmt(snap.stochRsiK)})"
        )

        // 3. Breakout Strategy
        val hasBreakoutBull = "Range Breakout" in snap.priceActionPatterns || price > snap.bollingerUpper
        val hasBreakoutBear = "Range Breakdown" in snap.priceActionPatterns || price < snap.bollingerLower
        val breakoutBias = when {
            hasBreakoutBull && snap.volumeRatio >= 1.1 -> "BUY"
            hasBreakoutBear && snap.volumeRatio >= 1.1 -> "SELL"
            else -> "NEUTRAL"
        }
        votes += StrategyVote(
            "Breakout",
            breakoutBias,
            if (breakoutBias == "NEUTRAL") 0.0 else 12.0,
            "BB / Range Break + Vol ${fmt(snap.volumeRatio)}x"
        )

        // 4. Reversal Strategy
        val revBias = when {
            snap.rsi14 <= 34.0 && (snap.priceActionPatterns.any { "Bullish" in it || "Hammer" in it }) -> "BUY"
            snap.rsi14 >= 66.0 && (snap.priceActionPatterns.any { "Bearish" in it || "Shooting Star" in it }) -> "SELL"
            else -> "NEUTRAL"
        }
        votes += StrategyVote(
            "Reversal",
            revBias,
            if (revBias == "NEUTRAL") 0.0 else 11.0,
            "RSI Extremes + Candlestick Reversal"
        )

        // 5. Support / Resistance Strategy
        val distSup = abs(price - snap.nearestSupport) / max(snap.atr14, price * 0.001)
        val distRes = abs(snap.nearestResistance - price) / max(snap.atr14, price * 0.001)
        val srBias = when {
            distSup <= 1.1 && price >= snap.nearestSupport -> "BUY"
            distRes <= 1.1 && price <= snap.nearestResistance -> "SELL"
            else -> "NEUTRAL"
        }
        votes += StrategyVote(
            "Support/Resistance",
            srBias,
            if (srBias == "NEUTRAL") 0.0 else 11.0,
            "Proximity to Pivot S/R & Fib 0.618"
        )

        // 6. Price-Action Strategy
        val bullPa = snap.priceActionPatterns.count { "Bullish" in it || "Hammer" in it || "Support" in it }
        val bearPa = snap.priceActionPatterns.count { "Bearish" in it || "Shooting" in it || "Resistance" in it }
        val paBias = when {
            bullPa > bearPa -> "BUY"
            bearPa > bullPa -> "SELL"
            else -> "NEUTRAL"
        }
        votes += StrategyVote(
            "Price Action",
            paBias,
            if (paBias == "NEUTRAL") 0.0 else 12.0,
            snap.priceActionPatterns.take(2).joinToString(", ").ifBlank { "No clean candle pattern" }
        )

        // 7. Volatility-Adjusted (VWAP + Bollinger Mean/Flow)
        val volBias = when {
            price > snap.vwap && price < snap.bollingerUpper && snap.plusDi > snap.minusDi -> "BUY"
            price < snap.vwap && price > snap.bollingerLower && snap.minusDi > snap.plusDi -> "SELL"
            else -> "NEUTRAL"
        }
        votes += StrategyVote(
            "Volatility Adjusted",
            volBias,
            if (volBias == "NEUTRAL") 0.0 else 10.0,
            "VWAP + DI+/DI- + ATR(${fmt(snap.atr14)})"
        )

        // 8. Multi-Timeframe Confirmation Strategy
        val mtfBias = when {
            htfBullScore >= htfBearScore + 2 -> "BUY"
            htfBearScore >= htfBullScore + 2 -> "SELL"
            else -> "NEUTRAL"
        }
        votes += StrategyVote(
            "Multi-Timeframe",
            mtfBias,
            if (mtfBias == "NEUTRAL") 0.0 else 14.0,
            "HTF Score Bull=$htfBullScore vs Bear=$htfBearScore"
        )

        return votes
    }

    private fun calibrateConfidence(
        technicalScore: Int,
        resolvedSignals: List<TradingSignal>,
        hasHighEventNewsRisk: Boolean
    ): Int {
        var adjusted = technicalScore.toDouble()
        if (resolvedSignals.size >= 5) {
            val winRate = resolvedSignals.count { it.realizedPnlPct > 0.0 }.toDouble() / resolvedSignals.size
            // Shrink uncalibrated high scores when out-of-sample win rate lags; boost modestly only when verified
            val calibrationShift = (winRate - 0.52) * 20.0
            adjusted = (adjusted * 0.88) + calibrationShift + 4.0
        } else {
            // Without >= 5 resolved OOS trades, cap unvalidated raw score below 89 (never claim Exceptional 90-100)
            adjusted = min(adjusted, 88.0)
        }
        if (hasHighEventNewsRisk) {
            adjusted -= 18.0
        }
        return adjusted.roundToInt().coerceIn(0, 100)
    }

    private fun buildSupportingIndicators(price: Double, snap: IndicatorSnapshot): List<String> = buildList {
        add("RSI(14): ${fmt(snap.rsi14)}")
        add("MACD Hist: ${fmt(snap.macdHistogram)}")
        add("ADX(14): ${fmt(snap.adx14)}")
        add(if (price >= snap.ema21) "Above EMA21" else "Below EMA21")
        add(if (price >= snap.ema200) "Above EMA200" else "Below EMA200")
        add(if (price >= snap.vwap) "Above VWAP" else "Below VWAP")
        add("Vol: ${fmt(snap.volumeRatio)}x avg")
        snap.priceActionPatterns.take(2).forEach { add(it) }
    }

    fun isDuplicateSignal(
        candidate: SignalEvaluation,
        existingSignals: List<TradingSignal>,
        nowMillis: Long = System.currentTimeMillis()
    ): Boolean {
        return existingSignals.any { sig ->
            val stillActive = !sig.signalStatus.terminal
            val recentWindow = (nowMillis - sig.generatedAtMillis) < sig.validityMinutes * 60_000L
            (stillActive || recentWindow) &&
                sig.symbol.equals(candidate.symbol, ignoreCase = true) &&
                sig.direction == candidate.verdict &&
                sig.timeframe == candidate.timeframe.code
        }
    }

    private fun fmt(v: Double): String = String.format(Locale.US, "%.2f", v)
}
