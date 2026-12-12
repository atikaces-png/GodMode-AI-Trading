package com.example.engine

import com.example.model.BacktestDetailedResult
import com.example.model.BacktestParams
import com.example.model.Candle
import com.example.model.MultiMarketBacktestReport
import com.example.model.PerformanceMetrics
import com.example.model.PerformanceRange
import com.example.model.SensitivityCell
import com.example.model.SignalStatus
import com.example.model.SimulatedBacktestTrade
import com.example.model.StrategyStats
import com.example.model.Timeframe
import com.example.model.TradingSignal
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

object BacktestEngine {

    val SUPPORTED_STRATEGIES = listOf(
        "Trend Following",
        "Momentum",
        "Breakout",
        "Reversal",
        "Support/Resistance",
        "Price Action",
        "Volatility Adjusted",
        "Multi-Timeframe",
        "8-Strategy Ensemble"
    )

    /**
     * Runs a causal, look-ahead-free historical & walk-forward backtest on closed candles.
     */
    fun runBacktest(
        params: BacktestParams,
        rawCandles: List<Candle>,
        demoData: Boolean,
        providerName: String
    ): BacktestDetailedResult {
        val candles = rawCandles.filter { it.closed }
        if (candles.size < 60) {
            return BacktestDetailedResult(
                params = params,
                totalTrades = 0,
                inSampleTrades = 0,
                outOfSampleTrades = 0,
                inSampleWinRatePct = 0.0,
                outOfSampleWinRatePct = 0.0,
                inSampleProfitFactor = 0.0,
                outOfSampleProfitFactor = 0.0,
                maxDrawdownPct = 0.0,
                expectancyR = 0.0,
                finalEquity = params.initialCapital,
                equityCurve = listOf(params.initialCapital),
                drawdownCurve = listOf(0.0),
                sensitivityGrid = emptyList(),
                demoData = demoData,
                providerName = providerName,
                executedAtMillis = System.currentTimeMillis(),
                netReturnPct = 0.0,
                candlesAnalyzed = candles.size,
                trades = emptyList()
            )
        }

        val sim = simulateRun(
            symbol = params.symbol,
            candles = candles,
            strategyName = params.strategyName,
            initialCapital = params.initialCapital,
            riskPerTradePct = params.riskPerTradePct,
            feeBps = params.feeBps,
            slippageBps = params.slippageBps,
            stopAtrMult = params.stopAtrMult,
            takeProfitR = params.takeProfitR,
            inSampleSplitPct = params.inSampleSplitPct,
            recordTrades = true
        )

        // Parameter sensitivity analysis (3x3 grid around SL ATR mult & R:R target)
        val atrGrid = listOf(1.0, 1.5, 2.0)
        val rrGrid = listOf(1.5, 2.0, 3.0)
        val sensitivity = mutableListOf<SensitivityCell>()
        for (a in atrGrid) {
            for (r in rrGrid) {
                val cellSim = simulateRun(
                    symbol = params.symbol,
                    candles = candles,
                    strategyName = params.strategyName,
                    initialCapital = params.initialCapital,
                    riskPerTradePct = params.riskPerTradePct,
                    feeBps = params.feeBps,
                    slippageBps = params.slippageBps,
                    stopAtrMult = a,
                    takeProfitR = r,
                    inSampleSplitPct = params.inSampleSplitPct,
                    recordTrades = false
                )
                sensitivity += SensitivityCell(
                    stopAtrMult = a,
                    takeProfitR = r,
                    winRatePct = cellSim.totalWinRatePct,
                    profitFactor = cellSim.totalProfitFactor,
                    totalTrades = cellSim.totalTrades
                )
            }
        }

        val netRetPct = if (params.initialCapital > 0.0) {
            ((sim.finalEquity - params.initialCapital) / params.initialCapital) * 100.0
        } else 0.0

        return BacktestDetailedResult(
            params = params,
            totalTrades = sim.totalTrades,
            inSampleTrades = sim.inSampleTrades,
            outOfSampleTrades = sim.outOfSampleTrades,
            inSampleWinRatePct = sim.inSampleWinRatePct,
            outOfSampleWinRatePct = sim.outOfSampleWinRatePct,
            inSampleProfitFactor = sim.inSampleProfitFactor,
            outOfSampleProfitFactor = sim.outOfSampleProfitFactor,
            maxDrawdownPct = sim.maxDrawdownPct,
            expectancyR = sim.expectancyR,
            finalEquity = sim.finalEquity,
            equityCurve = sim.equityCurve,
            drawdownCurve = sim.drawdownCurve,
            sensitivityGrid = sensitivity,
            demoData = demoData,
            providerName = providerName,
            executedAtMillis = System.currentTimeMillis(),
            netReturnPct = netRetPct,
            candlesAnalyzed = candles.size,
            trades = sim.trades
        )
    }

    fun aggregateMultiMarketReport(
        strategyName: String,
        timeframe: Timeframe,
        results: List<BacktestDetailedResult>
    ): MultiMarketBacktestReport {
        val allTrades = results.flatMap { it.trades }
        val totalTrades = results.sumOf { it.totalTrades }
        val wins = allTrades.count { it.pnlDollars > 0.0 }
        val winRate = if (allTrades.isNotEmpty()) {
            (wins.toDouble() / allTrades.size) * 100.0
        } else if (results.isNotEmpty()) {
            results.map { it.outOfSampleWinRatePct }.average()
        } else 0.0

        val grossWin = allTrades.filter { it.pnlDollars > 0.0 }.sumOf { it.pnlDollars }
        val grossLoss = abs(allTrades.filter { it.pnlDollars < 0.0 }.sumOf { it.pnlDollars })
        val combinedPf = if (allTrades.isNotEmpty()) {
            if (grossLoss <= 1e-9) (if (grossWin > 0.0) 9.99 else 0.0) else min(9.99, grossWin / grossLoss)
        } else if (results.isNotEmpty()) {
            results.map { it.outOfSampleProfitFactor }.average()
        } else 0.0

        val combinedReturn = if (results.isNotEmpty()) results.map { it.netReturnPct }.average() else 0.0
        val worstDd = results.maxOfOrNull { it.maxDrawdownPct } ?: 0.0

        return MultiMarketBacktestReport(
            strategyName = strategyName,
            timeframe = timeframe,
            results = results,
            totalTrades = totalTrades,
            combinedWinRatePct = winRate,
            combinedProfitFactor = combinedPf,
            combinedReturnPct = combinedReturn,
            worstDrawdownPct = worstDd,
            executedAtMillis = System.currentTimeMillis()
        )
    }

    private data class SimOutput(
        val totalTrades: Int,
        val inSampleTrades: Int,
        val outOfSampleTrades: Int,
        val totalWinRatePct: Double,
        val totalProfitFactor: Double,
        val inSampleWinRatePct: Double,
        val outOfSampleWinRatePct: Double,
        val inSampleProfitFactor: Double,
        val outOfSampleProfitFactor: Double,
        val maxDrawdownPct: Double,
        val expectancyR: Double,
        val finalEquity: Double,
        val equityCurve: List<Double>,
        val drawdownCurve: List<Double>,
        val trades: List<SimulatedBacktestTrade>
    )

    private fun simulateRun(
        symbol: String,
        candles: List<Candle>,
        strategyName: String,
        initialCapital: Double,
        riskPerTradePct: Double,
        feeBps: Double,
        slippageBps: Double,
        stopAtrMult: Double,
        takeProfitR: Double,
        inSampleSplitPct: Int,
        recordTrades: Boolean
    ): SimOutput {
        val closes = candles.map { it.close }
        val ema9 = TechnicalIndicators.emaSeries(closes, 9)
        val ema21 = TechnicalIndicators.emaSeries(closes, 21)
        val ema50 = TechnicalIndicators.emaSeries(closes, 50)
        val ema100 = TechnicalIndicators.emaSeries(closes, 100)
        val rsi = TechnicalIndicators.rsiSeries(closes, 14)
        val atr = TechnicalIndicators.atrSeries(candles, 14)

        val splitIndex = ((candles.size - 1) * inSampleSplitPct / 100.0).toInt().coerceIn(40, candles.size - 10)
        val roundTripCostR = ((feeBps + slippageBps) * 2.0) / 10_000.0

        var equity = initialCapital
        var peakEquity = initialCapital
        var maxDdPct = 0.0
        val eqCurve = mutableListOf(initialCapital)
        val ddCurve = mutableListOf(0.0)

        val isTradeRs = mutableListOf<Double>()
        val oosTradeRs = mutableListOf<Double>()
        val tradeLedger = mutableListOf<SimulatedBacktestTrade>()

        var i = 52
        while (i < candles.size - 2) {
            val c = candles[i]
            val prev = candles[i - 1]
            val curAtr = max(atr[i], c.close * 0.002)

            val signalDir = evaluateStrategyBar(
                strategyName = strategyName,
                candles = candles,
                index = i,
                ema9 = ema9[i],
                ema21 = ema21[i],
                ema50 = ema50[i],
                ema100 = ema100[i],
                rsiCur = rsi[i],
                rsiPrev = rsi[i - 1],
                atrCur = curAtr,
                cur = c,
                prev = prev
            )

            if (signalDir == null) {
                i++
                continue
            }

            // Enter at next candle open (eliminates look-ahead bias!)
            val entryIdx = i + 1
            val entry = candles[entryIdx].open
            val stopDist = curAtr * stopAtrMult
            val sl = if (signalDir == "BUY") entry - stopDist else entry + stopDist
            val tp = if (signalDir == "BUY") entry + stopDist * takeProfitR else entry - stopDist * takeProfitR

            var exitBar = entryIdx
            var exitPrice = candles[entryIdx].close
            var exitReason = "TIMEOUT"
            var outcomeR = 0.0
            var resolved = false
            for (j in entryIdx until min(candles.size, entryIdx + 48)) {
                val bar = candles[j]
                val slHit = if (signalDir == "BUY") bar.low <= sl else bar.high >= sl
                val tpHit = if (signalDir == "BUY") bar.high >= tp else bar.low <= tp
                // Conservative intra-candle rule: SL checked before TP
                if (slHit) {
                    outcomeR = -1.0
                    exitBar = j
                    exitPrice = sl
                    exitReason = "SL_HIT"
                    resolved = true
                    break
                }
                if (tpHit) {
                    outcomeR = takeProfitR
                    exitBar = j
                    exitPrice = tp
                    exitReason = "TP_HIT"
                    resolved = true
                    break
                }
            }
            if (!resolved) {
                val lastIdx = min(candles.size - 1, entryIdx + 47)
                val lastBar = candles[lastIdx]
                val diff = if (signalDir == "BUY") lastBar.close - entry else entry - lastBar.close
                outcomeR = diff / stopDist
                exitBar = lastIdx
                exitPrice = lastBar.close
                exitReason = "TIMEOUT"
            }

            // Deduct fee & slippage scaled by stop distance fraction
            val stopPct = stopDist / max(entry, 1e-9)
            val costInR = if (stopPct > 0.0) roundTripCostR / stopPct else 0.02
            val netR = outcomeR - costInR

            val riskDollars = equity * (riskPerTradePct / 100.0)
            val pnlDollars = riskDollars * netR
            equity = max(0.0, equity + pnlDollars)
            peakEquity = max(peakEquity, equity)
            val dd = if (peakEquity > 0.0) ((peakEquity - equity) / peakEquity) * 100.0 else 0.0
            maxDdPct = max(maxDdPct, dd)

            eqCurve += equity
            ddCurve += dd

            val isOos = entryIdx >= splitIndex
            if (isOos) oosTradeRs += netR else isTradeRs += netR

            if (recordTrades) {
                tradeLedger += SimulatedBacktestTrade(
                    tradeNumber = tradeLedger.size + 1,
                    symbol = symbol,
                    direction = signalDir,
                    entryTimeMillis = candles[entryIdx].timestampMillis,
                    exitTimeMillis = candles[exitBar].timestampMillis,
                    entryPrice = entry,
                    stopLoss = sl,
                    takeProfit = tp,
                    exitPrice = exitPrice,
                    outcomeR = netR,
                    pnlDollars = pnlDollars,
                    equityAfter = equity,
                    exitReason = exitReason,
                    outOfSample = isOos
                )
            }
            i = exitBar + 1
        }

        val allRs = isTradeRs + oosTradeRs
        fun winRate(rs: List<Double>): Double =
            if (rs.isEmpty()) 0.0 else (rs.count { it > 0.0 }.toDouble() / rs.size) * 100.0
        fun profitFactor(rs: List<Double>): Double {
            val grossWin = rs.filter { it > 0.0 }.sum()
            val grossLoss = abs(rs.filter { it < 0.0 }.sum())
            return if (grossLoss <= 1e-9) (if (grossWin > 0.0) 9.99 else 0.0) else min(9.99, grossWin / grossLoss)
        }

        return SimOutput(
            totalTrades = allRs.size,
            inSampleTrades = isTradeRs.size,
            outOfSampleTrades = oosTradeRs.size,
            totalWinRatePct = winRate(allRs),
            totalProfitFactor = profitFactor(allRs),
            inSampleWinRatePct = winRate(isTradeRs),
            outOfSampleWinRatePct = winRate(oosTradeRs),
            inSampleProfitFactor = profitFactor(isTradeRs),
            outOfSampleProfitFactor = profitFactor(oosTradeRs),
            maxDrawdownPct = maxDdPct,
            expectancyR = if (allRs.isEmpty()) 0.0 else allRs.average(),
            finalEquity = equity,
            equityCurve = eqCurve,
            drawdownCurve = ddCurve,
            trades = tradeLedger
        )
    }

    private fun evaluateStrategyBar(
        strategyName: String,
        candles: List<Candle>,
        index: Int,
        ema9: Double,
        ema21: Double,
        ema50: Double,
        ema100: Double,
        rsiCur: Double,
        rsiPrev: Double,
        atrCur: Double,
        cur: Candle,
        prev: Candle
    ): String? {
        fun trendDir(): String? = when {
            ema21 > ema50 && cur.close > ema21 && rsiCur in 48.0..70.0 -> "BUY"
            ema21 < ema50 && cur.close < ema21 && rsiCur in 30.0..52.0 -> "SELL"
            else -> null
        }

        fun momentumDir(): String? = when {
            rsiCur > 55.0 && rsiPrev <= 55.0 && cur.close > ema50 -> "BUY"
            rsiCur < 45.0 && rsiPrev >= 45.0 && cur.close < ema50 -> "SELL"
            else -> null
        }

        fun breakoutDir(): String? {
            val hi20 = candles.subList(index - 20, index).maxOf { it.high }
            val lo20 = candles.subList(index - 20, index).minOf { it.low }
            return when {
                cur.close > hi20 -> "BUY"
                cur.close < lo20 -> "SELL"
                else -> null
            }
        }

        fun reversalDir(): String? = when {
            rsiCur < 32.0 && cur.close > cur.open && prev.close < prev.open -> "BUY"
            rsiCur > 68.0 && cur.close < cur.open && prev.close > prev.open -> "SELL"
            else -> null
        }

        fun supportResistanceDir(): String? {
            val window = candles.subList(index - 30, index)
            val sup = window.minOf { it.low }
            val res = window.maxOf { it.high }
            val distSup = abs(cur.low - sup)
            val distRes = abs(res - cur.high)
            return when {
                distSup <= atrCur * 0.65 && cur.close > cur.open && cur.close > ema21 * 0.995 -> "BUY"
                distRes <= atrCur * 0.65 && cur.close < cur.open && cur.close < ema21 * 1.005 -> "SELL"
                else -> null
            }
        }

        fun priceActionDir(): String? {
            val bullEngulf = prev.close < prev.open && cur.close > cur.open && cur.close > prev.open && cur.open <= prev.close
            val bearEngulf = prev.close > prev.open && cur.close < cur.open && cur.close < prev.open && cur.open >= prev.close
            val body = abs(cur.close - cur.open).coerceAtLeast(1e-9)
            val lowerWick = min(cur.open, cur.close) - cur.low
            val upperWick = cur.high - max(cur.open, cur.close)
            val bullHammer = lowerWick >= body * 2.0 && upperWick <= body * 0.8 && cur.close >= ema50 * 0.98
            val bearStar = upperWick >= body * 2.0 && lowerWick <= body * 0.8 && cur.close <= ema50 * 1.02
            return when {
                bullEngulf || bullHammer -> "BUY"
                bearEngulf || bearStar -> "SELL"
                else -> null
            }
        }

        fun volatilityAdjustedDir(): String? {
            val window = candles.subList(index - 20, index + 1).map { it.close }
            val (upper, _, lower) = TechnicalIndicators.bollingerBands(window, 20, 2.0)
            val avgVol = candles.subList(index - 20, index).map { it.volume }.average().coerceAtLeast(1.0)
            return when {
                cur.close > upper && cur.volume >= avgVol * 1.15 && ema9 > ema21 -> "BUY"
                cur.close < lower && cur.volume >= avgVol * 1.15 && ema9 < ema21 -> "SELL"
                else -> null
            }
        }

        fun multiTimeframeDir(): String? = when {
            ema21 > ema50 && ema50 > ema100 && rsiCur in 50.0..68.0 && cur.close > prev.high -> "BUY"
            ema21 < ema50 && ema50 < ema100 && rsiCur in 32.0..50.0 && cur.close < prev.low -> "SELL"
            else -> null
        }

        return when (strategyName) {
            "Trend Following" -> trendDir()
            "Momentum" -> momentumDir()
            "Breakout" -> breakoutDir()
            "Reversal" -> reversalDir()
            "Support/Resistance" -> supportResistanceDir()
            "Price Action" -> priceActionDir()
            "Volatility Adjusted" -> volatilityAdjustedDir()
            "Multi-Timeframe" -> multiTimeframeDir()
            "8-Strategy Ensemble" -> {
                val votes = listOfNotNull(
                    trendDir(),
                    momentumDir(),
                    breakoutDir(),
                    reversalDir(),
                    supportResistanceDir(),
                    priceActionDir(),
                    volatilityAdjustedDir(),
                    multiTimeframeDir()
                )
                val buys = votes.count { it == "BUY" }
                val sells = votes.count { it == "SELL" }
                when {
                    buys >= 3 && sells <= 1 -> "BUY"
                    sells >= 3 && buys <= 1 -> "SELL"
                    else -> null
                }
            }
            else -> multiTimeframeDir()
        }
    }
}

object PerformanceCalculator {

    fun calculate(
        signals: List<TradingSignal>,
        range: PerformanceRange,
        nowMillis: Long = System.currentTimeMillis()
    ): PerformanceMetrics {
        val cutoffMillis = range.days?.let { nowMillis - it.toLong() * 24L * 3600L * 1000L } ?: 0L
        val filtered = signals.filter { it.generatedAtMillis >= cutoffMillis }

        val openCount = filtered.count { it.signalStatus == SignalStatus.OPEN }
        val expiredCount = filtered.count { it.signalStatus == SignalStatus.EXPIRED }
        val resolvedTrades = filtered.filter {
            it.signalStatus == SignalStatus.TP1_HIT ||
                it.signalStatus == SignalStatus.TP2_HIT ||
                it.signalStatus == SignalStatus.TP3_HIT ||
                it.signalStatus == SignalStatus.STOP_LOSS_HIT
        }

        val wins = resolvedTrades.filter { it.realizedPnlPct > 0.0 }
        val losses = resolvedTrades.filter { it.realizedPnlPct <= 0.0 }
        val winRate = if (resolvedTrades.isEmpty()) 0.0 else (wins.size.toDouble() / resolvedTrades.size) * 100.0

        val grossProfit = wins.sumOf { it.realizedPnlPct }
        val grossLoss = abs(losses.sumOf { it.realizedPnlPct })
        val profitFactor = if (grossLoss <= 1e-9) (if (grossProfit > 0.0) 9.99 else 0.0) else min(9.99, grossProfit / grossLoss)

        val avgRR = if (resolvedTrades.isEmpty()) 0.0 else resolvedTrades.map { it.achievedRiskReward }.average()
        val avgWin = if (wins.isEmpty()) 0.0 else wins.map { it.realizedPnlPct }.average()
        val avgLoss = if (losses.isEmpty()) 0.0 else losses.map { it.realizedPnlPct }.average()
        val expectancy = if (resolvedTrades.isEmpty()) 0.0 else resolvedTrades.map { it.realizedPnlPct }.average()

        var equity = 100.0
        var peak = 100.0
        var maxDd = 0.0
        val eqCurve = mutableListOf(100.0)
        for (sig in resolvedTrades.sortedBy { it.generatedAtMillis }) {
            equity *= (1.0 + sig.realizedPnlPct / 100.0)
            peak = max(peak, equity)
            val dd = if (peak > 0.0) ((peak - equity) / peak) * 100.0 else 0.0
            maxDd = max(maxDd, dd)
            eqCurve += equity
        }

        val byMarket = resolvedTrades.groupBy { it.category }.mapValues { (_, list) ->
            list.sumOf { it.realizedPnlPct }
        }
        val byInstrument = resolvedTrades.groupBy { it.symbol }.mapValues { (_, list) ->
            list.sumOf { it.realizedPnlPct }
        }
        val byTimeframe = resolvedTrades.groupBy { it.timeframe }.mapValues { (_, list) ->
            list.sumOf { it.realizedPnlPct }
        }

        val stratMap = mutableMapOf<String, MutableList<TradingSignal>>()
        for (sig in resolvedTrades) {
            for (strat in sig.strategiesAgreed) {
                stratMap.getOrPut(strat) { mutableListOf() }.add(sig)
            }
        }
        val byStrategy = stratMap.map { (name, list) ->
            val w = list.count { it.realizedPnlPct > 0.0 }
            val l = list.size - w
            val gp = list.filter { it.realizedPnlPct > 0.0 }.sumOf { it.realizedPnlPct }
            val gl = abs(list.filter { it.realizedPnlPct <= 0.0 }.sumOf { it.realizedPnlPct })
            StrategyStats(
                strategyName = name,
                totalSignals = list.size,
                wins = w,
                losses = l,
                winRatePct = if (list.isEmpty()) 0.0 else (w.toDouble() / list.size) * 100.0,
                avgR = if (list.isEmpty()) 0.0 else list.map { it.achievedRiskReward }.average(),
                profitFactor = if (gl <= 1e-9) (if (gp > 0) 9.99 else 0.0) else min(9.99, gp / gl)
            )
        }.sortedByDescending { it.winRatePct }

        return PerformanceMetrics(
            totalSignals = filtered.size,
            winningSignals = wins.size,
            losingSignals = losses.size,
            openSignals = openCount,
            expiredSignals = expiredCount,
            winRatePct = winRate,
            profitFactor = profitFactor,
            avgRiskReward = avgRR,
            avgProfitPct = avgWin,
            avgLossPct = avgLoss,
            maxDrawdownPct = maxDd,
            expectancyPct = expectancy,
            byMarket = byMarket,
            byStrategy = byStrategy,
            byInstrument = byInstrument,
            byTimeframe = byTimeframe,
            equityCurve = eqCurve
        )
    }
}
