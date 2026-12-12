package com.example.engine

import com.example.model.IndicatorSnapshot
import com.example.model.MarketCategory
import com.example.model.SignalEvaluation
import com.example.model.SignalStatus
import com.example.model.TradingSignal
import com.example.model.UserProfile
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs
import kotlin.math.max

object RiskEngine {

    data class PositionSizeResult(
        val riskAmountUsd: Double,
        val stopDistance: Double,
        val stopDistancePct: Double,
        val positionUnits: Double,
        val notionalValueUsd: Double,
        val rewardToRisk1: Double,
        val rewardToRisk2: Double,
        val rewardToRisk3: Double,
        val validRiskReward: Boolean
    )

    data class PipPositionSizeInput(
        val symbol: String,
        val category: MarketCategory,
        val accountBalanceUsd: Double,
        val riskPercent: Double,
        val fixedRiskUsd: Double = 0.0,
        val useFixedRiskUsd: Boolean = false,
        val entryPrice: Double,
        val stopLossPips: Double,
        val pipSize: Double,
        val direction: String = "BUY",
        val leverage: Double = 30.0,
        val tp1R: Double = 1.0,
        val tp2R: Double = 2.0,
        val tp3R: Double = 3.0,
        val quoteToUsdRate: Double = 0.0
    )

    data class PipTargetLevel(
        val label: String,
        val rewardToRisk: Double,
        val targetPrice: Double,
        val targetPips: Double,
        val potentialProfitUsd: Double,
        val accountReturnPct: Double
    )

    data class PipPositionSizeResult(
        val symbol: String,
        val category: MarketCategory,
        val direction: String,
        val isValid: Boolean,
        val accountBalanceUsd: Double,
        val effectiveRiskPercent: Double,
        val riskAmountUsd: Double,
        val entryPrice: Double,
        val stopLossPrice: Double,
        val stopLossPips: Double,
        val stopPriceDistance: Double,
        val stopDistancePct: Double,
        val pipSize: Double,
        val pipValuePerUnitUsd: Double,
        val pipValuePerContractUsd: Double,
        val lotContractSize: Double,
        val dollarPerPip: Double,
        val positionUnits: Double,
        val standardLots: Double,
        val miniLots: Double,
        val microLots: Double,
        val notionalValueUsd: Double,
        val leverage: Double,
        val requiredMarginUsd: Double,
        val marginUtilizationPct: Double,
        val effectiveLeverage: Double,
        val breakEvenWinRatePct: Double,
        val targets: List<PipTargetLevel>,
        val warnings: List<String>
    )

    data class RiskGateReport(
        val allowed: Boolean,
        val openPositionsCount: Int,
        val todayRealizedLossPct: Double,
        val usdCorrelatedCount: Int,
        val activeSessions: List<String>,
        val warnings: List<String>
    )

    data class VolatilityAlertEvent(
        val symbol: String,
        val atrExpansionRatio: Double,
        val bbExpansionRatio: Double,
        val atrTriggered: Boolean,
        val bbTriggered: Boolean,
        val summary: String
    )

    fun calculatePositionSize(
        accountEquity: Double,
        riskPerTradePct: Double,
        entryPrice: Double,
        stopLoss: Double,
        takeProfit1: Double = entryPrice,
        takeProfit2: Double = entryPrice,
        takeProfit3: Double = entryPrice
    ): PositionSizeResult {
        val riskAmount = max(0.0, accountEquity * (riskPerTradePct / 100.0))
        val stopDist = abs(entryPrice - stopLoss)
        val stopPct = if (entryPrice > 0.0) (stopDist / entryPrice) * 100.0 else 0.0
        val units = if (stopDist > 1e-9) riskAmount / stopDist else 0.0
        val notional = units * entryPrice

        val rr1 = if (stopDist > 1e-9) abs(takeProfit1 - entryPrice) / stopDist else 0.0
        val rr2 = if (stopDist > 1e-9) abs(takeProfit2 - entryPrice) / stopDist else 0.0
        val rr3 = if (stopDist > 1e-9) abs(takeProfit3 - entryPrice) / stopDist else 0.0

        return PositionSizeResult(
            riskAmountUsd = riskAmount,
            stopDistance = stopDist,
            stopDistancePct = stopPct,
            positionUnits = units,
            notionalValueUsd = notional,
            rewardToRisk1 = rr1,
            rewardToRisk2 = rr2,
            rewardToRisk3 = rr3,
            validRiskReward = rr2 >= 1.5
        )
    }

    fun resolveQuoteToUsdRate(
        symbol: String,
        category: MarketCategory,
        entryPrice: Double,
        explicitQuoteToUsdRate: Double = 0.0
    ): Double {
        if (explicitQuoteToUsdRate > 0.0) return explicitQuoteToUsdRate
        if (category != MarketCategory.FOREX) return 1.0
        val upper = symbol.uppercase(Locale.US)
        val parts = upper.split("/")
        if (parts.size != 2) return 1.0
        val base = parts[0]
        val quote = parts[1]
        return when {
            quote == "USD" -> 1.0
            base == "USD" && entryPrice > 0.0 -> 1.0 / entryPrice
            quote == "JPY" -> 1.0 / 150.0
            quote == "CHF" -> 1.0 / 0.88
            quote == "CAD" -> 1.0 / 1.38
            quote == "GBP" -> 1.27
            quote == "EUR" -> 1.08
            else -> 1.0
        }
    }

    fun lotContractSizeFor(symbol: String, category: MarketCategory): Double {
        val upper = symbol.uppercase(Locale.US)
        return when {
            upper.startsWith("XAU/") -> 100.0
            upper.startsWith("XAG/") -> 5_000.0
            category == MarketCategory.FOREX -> 100_000.0
            else -> 1.0
        }
    }

    fun calculatePipPositionSize(input: PipPositionSizeInput): PipPositionSizeResult {
        val balance = max(0.0, input.accountBalanceUsd)
        val riskAmount = if (input.useFixedRiskUsd) {
            max(0.0, input.fixedRiskUsd)
        } else {
            max(0.0, balance * (max(0.0, input.riskPercent) / 100.0))
        }
        val effectiveRiskPct = if (balance > 0.0) (riskAmount / balance) * 100.0 else 0.0
        val entry = max(0.0, input.entryPrice)
        val pips = max(0.0, input.stopLossPips)
        val pipSize = max(0.0, input.pipSize)
        val isBuy = !input.direction.equals("SELL", ignoreCase = true)
        val normalizedDirection = if (isBuy) "BUY" else "SELL"
        val leverage = max(1.0, input.leverage)

        val stopPriceDistance = pips * pipSize
        val stopLossPrice = if (entry > 0.0 && stopPriceDistance > 0.0) {
            if (isBuy) max(0.0, entry - stopPriceDistance) else entry + stopPriceDistance
        } else {
            0.0
        }
        val stopPct = if (entry > 0.0) (stopPriceDistance / entry) * 100.0 else 0.0

        val quoteToUsd = resolveQuoteToUsdRate(
            symbol = input.symbol,
            category = input.category,
            entryPrice = entry,
            explicitQuoteToUsdRate = input.quoteToUsdRate
        )
        val pipValuePerUnit = pipSize * quoteToUsd
        val contractSize = lotContractSizeFor(input.symbol, input.category)
        val pipValuePerContract = pipValuePerUnit * contractSize

        val valid = balance > 0.0 && entry > 0.0 && pips > 0.0 && pipSize > 0.0 && riskAmount > 0.0
        val units = if (valid && stopPriceDistance * quoteToUsd > 1e-12) {
            riskAmount / (pips * pipValuePerUnit)
        } else {
            0.0
        }
        val dollarPerPip = if (pips > 0.0) units * pipValuePerUnit else 0.0
        val standardLots = if (contractSize > 0.0) units / contractSize else 0.0
        val miniLots = if (input.category == MarketCategory.FOREX && contractSize >= 100_000.0) units / 10_000.0 else standardLots * 10.0
        val microLots = if (input.category == MarketCategory.FOREX && contractSize >= 100_000.0) units / 1_000.0 else standardLots * 100.0

        val notionalUsd = units * entry * quoteToUsd
        val requiredMargin = notionalUsd / leverage
        val marginUtilPct = if (balance > 0.0) (requiredMargin / balance) * 100.0 else 0.0
        val effectiveLev = if (balance > 0.0) notionalUsd / balance else 0.0

        val rrTargets = listOf(
            "TP1" to max(0.1, input.tp1R),
            "TP2" to max(0.1, input.tp2R),
            "TP3" to max(0.1, input.tp3R)
        ).map { (label, rMultiple) ->
            val targetPips = pips * rMultiple
            val targetDist = targetPips * pipSize
            val targetPrice = if (entry > 0.0 && targetDist > 0.0) {
                if (isBuy) entry + targetDist else max(0.0, entry - targetDist)
            } else {
                0.0
            }
            val profit = riskAmount * rMultiple
            val returnPct = if (balance > 0.0) (profit / balance) * 100.0 else 0.0
            PipTargetLevel(
                label = label,
                rewardToRisk = rMultiple,
                targetPrice = targetPrice,
                targetPips = targetPips,
                potentialProfitUsd = profit,
                accountReturnPct = returnPct
            )
        }

        val primaryR = max(0.1, input.tp2R)
        val breakEvenWinRate = 100.0 / (1.0 + primaryR)

        val warnings = buildList {
            if (!valid) add("Enter positive balance, entry price, stop-loss pips, and pip size.")
            if (effectiveRiskPct > 2.0) {
                add("Risk per trade (${String.format(Locale.US, "%.2f", effectiveRiskPct)}%) exceeds conservative 2.0% institutional cap.")
            }
            if (marginUtilPct > 100.0) {
                add("Required margin ($${String.format(Locale.US, "%.0f", requiredMargin)}) exceeds account balance at 1:${leverage.toInt()} leverage.")
            } else if (marginUtilPct > 70.0) {
                add("High margin utilization (${String.format(Locale.US, "%.1f", marginUtilPct)}%); tighten size or increase leverage.")
            }
            if (primaryR < 1.5) {
                add("Primary R:R (1:${String.format(Locale.US, "%.1f", primaryR)}) is below 1:1.5 minimum reward threshold.")
            }
            if (!isBuy && entry > 0.0 && stopPriceDistance >= entry) {
                add("Stop-loss distance exceeds 100% of entry price.")
            }
            if (isBuy && entry > 0.0 && stopPriceDistance >= entry) {
                add("Stop-loss pips exceed entry price (SL clamped to 0).")
            }
        }

        return PipPositionSizeResult(
            symbol = input.symbol,
            category = input.category,
            direction = normalizedDirection,
            isValid = valid,
            accountBalanceUsd = balance,
            effectiveRiskPercent = effectiveRiskPct,
            riskAmountUsd = riskAmount,
            entryPrice = entry,
            stopLossPrice = stopLossPrice,
            stopLossPips = pips,
            stopPriceDistance = stopPriceDistance,
            stopDistancePct = stopPct,
            pipSize = pipSize,
            pipValuePerUnitUsd = pipValuePerUnit,
            pipValuePerContractUsd = pipValuePerContract,
            lotContractSize = contractSize,
            dollarPerPip = dollarPerPip,
            positionUnits = units,
            standardLots = standardLots,
            miniLots = miniLots,
            microLots = microLots,
            notionalValueUsd = notionalUsd,
            leverage = leverage,
            requiredMarginUsd = requiredMargin,
            marginUtilizationPct = marginUtilPct,
            effectiveLeverage = effectiveLev,
            breakEvenWinRatePct = breakEvenWinRate,
            targets = rrTargets,
            warnings = warnings
        )
    }

    fun defaultReferencePrice(symbol: String, category: MarketCategory): Double = when (symbol.uppercase(Locale.US)) {
        "EUR/USD" -> 1.0850
        "GBP/USD" -> 1.2680
        "USD/JPY" -> 152.40
        "USD/CHF" -> 0.8840
        "AUD/USD" -> 0.6540
        "NZD/USD" -> 0.5980
        "USD/CAD" -> 1.3850
        "EUR/JPY" -> 165.35
        "GBP/JPY" -> 193.20
        "XAU/USD" -> 2650.00
        "XAG/USD" -> 31.250
        "BTC/USD" -> 96500.0
        "ETH/USD" -> 3350.0
        "BNB/USD" -> 645.0
        "SOL/USD" -> 215.0
        "XRP/USD" -> 2.4500
        "DOGE/USD" -> 0.38500
        "ADA/USD" -> 0.9800
        "AVAX/USD" -> 42.50
        "LINK/USD" -> 22.80
        "LTC/USD" -> 112.00
        "AAPL" -> 232.50
        "TSLA" -> 352.00
        "NVDA" -> 142.00
        "MSFT" -> 428.00
        "AMZN" -> 212.00
        "GOOGL" -> 178.00
        "META" -> 595.00
        "AMD" -> 141.00
        "NFLX" -> 890.00
        else -> when (category) {
            MarketCategory.FOREX -> 1.1000
            MarketCategory.CRYPTO -> 100.0
            MarketCategory.STOCK -> 150.0
        }
    }

    fun evaluatePortfolioRisk(
        profile: UserProfile,
        signals: List<TradingSignal>,
        hasHighImpactNews: Boolean,
        nowMillis: Long = System.currentTimeMillis()
    ): RiskGateReport {
        val openSignals = signals.filter {
            it.signalStatus == SignalStatus.OPEN ||
                it.signalStatus == SignalStatus.TP1_HIT ||
                it.signalStatus == SignalStatus.TP2_HIT
        }
        val dayAgo = nowMillis - 24L * 3600L * 1000L
        val todayLossPct = signals
            .filter { it.generatedAtMillis >= dayAgo && it.realizedPnlPct < 0.0 }
            .sumOf { abs(it.realizedPnlPct) }

        val usdCorrelated = openSignals.count {
            it.symbol.contains("USD") || it.marketCategory == MarketCategory.STOCK
        }
        val correlatedExposurePct = usdCorrelated * profile.riskPerTradePct

        val warnings = mutableListOf<String>()
        if (openSignals.size >= profile.maxOpenPositions) {
            warnings += "Max open positions limit reached (${openSignals.size}/${profile.maxOpenPositions})."
        }
        if (todayLossPct >= profile.maxDailyLossPct) {
            warnings += "Max daily loss circuit breaker triggered (${String.format("%.2f", todayLossPct)}% >= ${profile.maxDailyLossPct}%)."
        }
        if (correlatedExposurePct >= profile.maxCorrelatedExposurePct) {
            warnings += "Correlated USD/Equity exposure high (${String.format("%.1f", correlatedExposurePct)}%)."
        }
        if (hasHighImpactNews) {
            warnings += "High-impact economic event filter active."
        }

        val sessions = activeTradingSessions(nowMillis)
        return RiskGateReport(
            allowed = warnings.isEmpty(),
            openPositionsCount = openSignals.size,
            todayRealizedLossPct = todayLossPct,
            usdCorrelatedCount = usdCorrelated,
            activeSessions = sessions,
            warnings = warnings
        )
    }

    fun activeTradingSessions(nowMillis: Long = System.currentTimeMillis()): List<String> {
        val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            timeInMillis = nowMillis
        }
        val hourUtc = cal.get(Calendar.HOUR_OF_DAY)
        val sessions = mutableListOf<String>()
        if (hourUtc in 22..23 || hourUtc in 0..6) sessions += "Sydney"
        if (hourUtc in 0..8) sessions += "Tokyo"
        if (hourUtc in 7..15) sessions += "London"
        if (hourUtc in 12..20) sessions += "New York"
        sessions += "Crypto 24/7"
        return sessions
    }

    fun evaluateVolatilityThreshold(
        symbol: String,
        snapshot: IndicatorSnapshot,
        profile: UserProfile
    ): VolatilityAlertEvent? {
        val atrTrig = snapshot.atrExpansionRatio >= profile.atrExpansionThreshold
        val bbTrig = snapshot.bbBandwidthExpansionRatio >= profile.bbExpansionThreshold
        if (!atrTrig && !bbTrig) return null

        val parts = buildList {
            if (atrTrig) {
                add(
                    "ATR ${String.format(Locale.US, "%.2fx", snapshot.atrExpansionRatio)} " +
                        "(>= ${String.format(Locale.US, "%.2fx", profile.atrExpansionThreshold)})"
                )
            }
            if (bbTrig) {
                add(
                    "BB Width ${String.format(Locale.US, "%.2fx", snapshot.bbBandwidthExpansionRatio)} " +
                        "(>= ${String.format(Locale.US, "%.2fx", profile.bbExpansionThreshold)})"
                )
            }
        }
        return VolatilityAlertEvent(
            symbol = symbol,
            atrExpansionRatio = snapshot.atrExpansionRatio,
            bbExpansionRatio = snapshot.bbBandwidthExpansionRatio,
            atrTriggered = atrTrig,
            bbTriggered = bbTrig,
            summary = "$symbol volatility expansion: ${parts.joinToString(" • ")}"
        )
    }

    fun evaluatePortfolioVolatilityAlerts(
        evaluations: Map<String, SignalEvaluation>,
        profile: UserProfile
    ): List<VolatilityAlertEvent> = evaluations.values
        .mapNotNull { eval -> evaluateVolatilityThreshold(eval.symbol, eval.indicatorSnapshot, profile) }
        .sortedByDescending { max(it.atrExpansionRatio, it.bbExpansionRatio) }
}
