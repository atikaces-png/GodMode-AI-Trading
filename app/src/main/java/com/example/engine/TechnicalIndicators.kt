package com.example.engine

import com.example.model.Candle
import com.example.model.IndicatorSnapshot
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

object TechnicalIndicators {

    fun confirmedCandles(candles: List<Candle>): Pair<List<Candle>, Boolean> {
        if (candles.isEmpty()) return emptyList<Candle>() to false
        val lastUnfinished = !candles.last().closed
        val closedList = if (lastUnfinished && candles.size > 1) candles.dropLast(1) else candles
        return closedList to lastUnfinished
    }

    fun smaSeries(values: List<Double>, period: Int): List<Double> {
        if (values.isEmpty() || period <= 0) return emptyList()
        val out = MutableList(values.size) { Double.NaN }
        var sum = 0.0
        for (i in values.indices) {
            sum += values[i]
            if (i >= period) sum -= values[i - period]
            if (i >= period - 1) out[i] = sum / period
        }
        return out
    }

    fun smaLast(values: List<Double>, period: Int): Double {
        if (values.isEmpty()) return 0.0
        val slice = if (values.size >= period) values.takeLast(period) else values
        return slice.average()
    }

    fun emaSeries(values: List<Double>, period: Int): List<Double> {
        if (values.isEmpty() || period <= 0) return emptyList()
        val k = 2.0 / (period + 1.0)
        val out = MutableList(values.size) { values.first() }
        var prev = values.first()
        for (i in values.indices) {
            prev = if (i == 0) values[0] else values[i] * k + prev * (1.0 - k)
            out[i] = prev
        }
        return out
    }

    fun emaLast(values: List<Double>, period: Int): Double =
        emaSeries(values, period).lastOrNull() ?: 0.0

    fun rsiSeries(closes: List<Double>, period: Int = 14): List<Double> {
        if (closes.size < 2) return List(closes.size) { 50.0 }
        val out = MutableList(closes.size) { 50.0 }
        var avgGain = 0.0
        var avgLoss = 0.0
        val initLimit = min(period, closes.size - 1)
        for (i in 1..initLimit) {
            val delta = closes[i] - closes[i - 1]
            if (delta > 0) avgGain += delta else avgLoss += -delta
        }
        avgGain /= period.toDouble()
        avgLoss /= period.toDouble()

        for (i in 1 until closes.size) {
            if (i <= period) {
                if (i == period) {
                    val rs = if (avgLoss == 0.0) 100.0 else avgGain / avgLoss
                    out[i] = if (avgLoss == 0.0) 100.0 else 100.0 - (100.0 / (1.0 + rs))
                }
            } else {
                val delta = closes[i] - closes[i - 1]
                val gain = max(delta, 0.0)
                val loss = max(-delta, 0.0)
                avgGain = ((avgGain * (period - 1)) + gain) / period
                avgLoss = ((avgLoss * (period - 1)) + loss) / period
                out[i] = if (avgLoss == 0.0) 100.0 else 100.0 - (100.0 / (1.0 + avgGain / avgLoss))
            }
        }
        return out
    }

    data class MacdResult(val line: Double, val signal: Double, val histogram: Double)

    fun macd(closes: List<Double>, fast: Int = 12, slow: Int = 26, signalPeriod: Int = 9): MacdResult {
        if (closes.size < 2) return MacdResult(0.0, 0.0, 0.0)
        val emaFast = emaSeries(closes, fast)
        val emaSlow = emaSeries(closes, slow)
        val macdLineSeries = closes.indices.map { i -> emaFast[i] - emaSlow[i] }
        val signalSeries = emaSeries(macdLineSeries, signalPeriod)
        val line = macdLineSeries.last()
        val signal = signalSeries.last()
        return MacdResult(line, signal, line - signal)
    }

    data class BollingerResult(val upper: Double, val middle: Double, val lower: Double)

    fun bollingerBands(closes: List<Double>, period: Int = 20, stdDevMult: Double = 2.0): BollingerResult {
        if (closes.isEmpty()) return BollingerResult(0.0, 0.0, 0.0)
        val window = if (closes.size >= period) closes.takeLast(period) else closes
        val mean = window.average()
        val variance = window.sumOf { (it - mean) * (it - mean) } / window.size.coerceAtLeast(1)
        val stdDev = sqrt(variance)
        return BollingerResult(
            upper = mean + stdDevMult * stdDev,
            middle = mean,
            lower = mean - stdDevMult * stdDev
        )
    }

    fun bollingerBandwidthExpansionRatio(
        closes: List<Double>,
        period: Int = 20,
        stdDevMult: Double = 2.0,
        baselineLookback: Int = 20
    ): Double {
        if (closes.size < period + baselineLookback) return 1.0
        val widths = mutableListOf<Double>()
        for (endIdx in period - 1 until closes.size) {
            val window = closes.subList(endIdx - period + 1, endIdx + 1)
            val mean = window.average()
            if (mean <= 1e-9) continue
            val variance = window.sumOf { (it - mean) * (it - mean) } / window.size
            val stdDev = sqrt(variance)
            val widthPct = (2.0 * stdDevMult * stdDev) / mean
            widths += widthPct
        }
        if (widths.size < baselineLookback + 1) return 1.0
        val currentWidth = widths.last()
        val prior = widths.dropLast(1).takeLast(baselineLookback).filter { it > 1e-9 }
        if (prior.isEmpty()) return 1.0
        val baseline = prior.average()
        return if (baseline <= 1e-9) 1.0 else (currentWidth / baseline).coerceIn(0.1, 20.0)
    }

    fun atrSeries(candles: List<Candle>, period: Int = 14): List<Double> {
        if (candles.isEmpty()) return emptyList()
        val trs = candles.mapIndexed { idx, c ->
            if (idx == 0) c.high - c.low
            else {
                val prevClose = candles[idx - 1].close
                max(c.high - c.low, max(abs(c.high - prevClose), abs(c.low - prevClose)))
            }
        }
        val out = MutableList(candles.size) { trs.first() }
        var atr = trs.take(min(period, trs.size)).average()
        for (i in trs.indices) {
            atr = if (i < period) trs.take(i + 1).average() else ((atr * (period - 1)) + trs[i]) / period
            out[i] = atr
        }
        return out
    }

    fun atrExpansionRatio(candles: List<Candle>, period: Int = 14, baselineLookback: Int = 20): Double {
        val series = atrSeries(candles, period)
        if (series.size < baselineLookback + 2) return 1.0
        val current = series.last()
        val prior = series.dropLast(1).takeLast(baselineLookback).filter { it > 0.0 }
        if (prior.isEmpty()) return 1.0
        val baseline = prior.average()
        return if (baseline <= 1e-9) 1.0 else (current / baseline).coerceIn(0.1, 20.0)
    }

    data class AdxResult(val adx: Double, val plusDi: Double, val minusDi: Double)

    fun adx(candles: List<Candle>, period: Int = 14): AdxResult {
        if (candles.size < period + 2) return AdxResult(18.0, 20.0, 20.0)
        var smoothTr = 0.0
        var smoothPlusDm = 0.0
        var smoothMinusDm = 0.0
        val dxList = mutableListOf<Double>()
        var lastPlusDi = 20.0
        var lastMinusDi = 20.0

        for (i in 1 until candles.size) {
            val curr = candles[i]
            val prev = candles[i - 1]
            val tr = max(curr.high - curr.low, max(abs(curr.high - prev.close), abs(curr.low - prev.close)))
            val upMove = curr.high - prev.high
            val downMove = prev.low - curr.low
            val plusDm = if (upMove > downMove && upMove > 0) upMove else 0.0
            val minusDm = if (downMove > upMove && downMove > 0) downMove else 0.0

            if (i <= period) {
                smoothTr += tr
                smoothPlusDm += plusDm
                smoothMinusDm += minusDm
                if (i == period && smoothTr > 0.0) {
                    lastPlusDi = 100.0 * smoothPlusDm / smoothTr
                    lastMinusDi = 100.0 * smoothMinusDm / smoothTr
                    val sumDi = lastPlusDi + lastMinusDi
                    val dx = if (sumDi == 0.0) 0.0 else 100.0 * abs(lastPlusDi - lastMinusDi) / sumDi
                    dxList.add(dx)
                }
            } else {
                smoothTr = smoothTr - (smoothTr / period) + tr
                smoothPlusDm = smoothPlusDm - (smoothPlusDm / period) + plusDm
                smoothMinusDm = smoothMinusDm - (smoothMinusDm / period) + minusDm
                if (smoothTr > 0.0) {
                    lastPlusDi = 100.0 * smoothPlusDm / smoothTr
                    lastMinusDi = 100.0 * smoothMinusDm / smoothTr
                    val sumDi = lastPlusDi + lastMinusDi
                    val dx = if (sumDi == 0.0) 0.0 else 100.0 * abs(lastPlusDi - lastMinusDi) / sumDi
                    dxList.add(dx)
                }
            }
        }
        val adxValue = if (dxList.isEmpty()) 18.0 else dxList.takeLast(period).average()
        return AdxResult(adxValue, lastPlusDi, lastMinusDi)
    }

    data class StochRsiResult(val k: Double, val d: Double)

    fun stochRsi(closes: List<Double>, rsiPeriod: Int = 14, stochPeriod: Int = 14): StochRsiResult {
        if (closes.size < rsiPeriod + stochPeriod) return StochRsiResult(50.0, 50.0)
        val rsis = rsiSeries(closes, rsiPeriod)
        val rawK = MutableList(rsis.size) { 50.0 }
        for (i in stochPeriod until rsis.size) {
            val window = rsis.subList(i - stochPeriod + 1, i + 1)
            val minR = window.minOrNull() ?: 0.0
            val maxR = window.maxOrNull() ?: 100.0
            rawK[i] = if (maxR - minR <= 1e-9) 50.0 else ((rsis[i] - minR) / (maxR - minR)) * 100.0
        }
        val kSeries = smaSeries(rawK, 3)
        val dSeries = smaSeries(kSeries.map { if (it.isNaN()) 50.0 else it }, 3)
        val k = kSeries.lastOrNull()?.takeIf { !it.isNaN() } ?: 50.0
        val d = dSeries.lastOrNull()?.takeIf { !it.isNaN() } ?: 50.0
        return StochRsiResult(k, d)
    }

    fun vwap(candles: List<Candle>): Double {
        if (candles.isEmpty()) return 0.0
        val recent = candles.takeLast(min(48, candles.size))
        var pv = 0.0
        var vol = 0.0
        for (c in recent) {
            val typical = (c.high + c.low + c.close) / 3.0
            val v = if (c.volume > 0.0) c.volume else 1.0
            pv += typical * v
            vol += v
        }
        return if (vol <= 0.0) recent.last().close else pv / vol
    }

    data class FibLevels(val fib382: Double, val fib500: Double, val fib618: Double)

    fun fibonacciRetracement(candles: List<Candle>, lookback: Int = 50): FibLevels {
        val window = candles.takeLast(min(lookback, candles.size))
        if (window.isEmpty()) return FibLevels(0.0, 0.0, 0.0)
        val high = window.maxOf { it.high }
        val low = window.minOf { it.low }
        val diff = high - low
        val uptrend = window.last().close >= (high + low) / 2.0
        return if (uptrend) {
            FibLevels(
                fib382 = high - 0.382 * diff,
                fib500 = high - 0.5 * diff,
                fib618 = high - 0.618 * diff
            )
        } else {
            FibLevels(
                fib382 = low + 0.382 * diff,
                fib500 = low + 0.5 * diff,
                fib618 = low + 0.618 * diff
            )
        }
    }

    data class IchimokuResult(val tenkan: Double, val kijun: Double, val spanA: Double, val spanB: Double)

    fun ichimokuCloud(candles: List<Candle>): IchimokuResult {
        if (candles.isEmpty()) return IchimokuResult(0.0, 0.0, 0.0, 0.0)
        fun midpoint(n: Int): Double {
            val slice = candles.takeLast(min(n, candles.size))
            return (slice.maxOf { it.high } + slice.minOf { it.low }) / 2.0
        }
        val tenkan = midpoint(9)
        val kijun = midpoint(26)
        val spanA = (tenkan + kijun) / 2.0
        val spanB = midpoint(52)
        return IchimokuResult(tenkan, kijun, spanA, spanB)
    }

    fun supportAndResistance(candles: List<Candle>, lookback: Int = 60): Pair<Double, Double> {
        val window = candles.takeLast(min(lookback, candles.size))
        if (window.isEmpty()) return 0.0 to 0.0
        val currentPrice = window.last().close
        val swingLows = mutableListOf<Double>()
        val swingHighs = mutableListOf<Double>()
        for (i in 2 until window.size - 2) {
            val c = window[i]
            if (c.low < window[i - 1].low && c.low < window[i - 2].low &&
                c.low <= window[i + 1].low && c.low <= window[i + 2].low
            ) {
                swingLows.add(c.low)
            }
            if (c.high > window[i - 1].high && c.high > window[i - 2].high &&
                c.high >= window[i + 1].high && c.high >= window[i + 2].high
            ) {
                swingHighs.add(c.high)
            }
        }
        val support = swingLows.filter { it < currentPrice }.maxOrNull() ?: window.minOf { it.low }
        val resistance = swingHighs.filter { it > currentPrice }.minOrNull() ?: window.maxOf { it.high }
        return support to resistance
    }

    fun volumeRatio(candles: List<Candle>): Double {
        if (candles.size < 5) return 1.0
        val vols = candles.map { it.volume }.filter { it > 0.0 }
        if (vols.size < 5) return 1.0
        val avg = vols.dropLast(1).takeLast(20).average()
        return if (avg <= 0.0) 1.0 else vols.last() / avg
    }

    fun detectPriceAction(candles: List<Candle>, support: Double, resistance: Double): List<String> {
        if (candles.size < 6) return emptyList()
        val patterns = mutableListOf<String>()
        val prev = candles[candles.size - 2]
        val curr = candles.last()
        val body = abs(curr.close - curr.open)
        val range = max(curr.high - curr.low, 1e-9)
        val upperWick = curr.high - max(curr.open, curr.close)
        val lowerWick = min(curr.open, curr.close) - curr.low

        // Bullish / Bearish Engulfing
        if (prev.close < prev.open && curr.close > curr.open &&
            curr.open <= prev.close && curr.close >= prev.open && body > abs(prev.close - prev.open)
        ) {
            patterns.add("Bullish Engulfing")
        }
        if (prev.close > prev.open && curr.close < curr.open &&
            curr.open >= prev.close && curr.close <= prev.open && body > abs(prev.close - prev.open)
        ) {
            patterns.add("Bearish Engulfing")
        }

        // Pin Bars, Hammer & Shooting Star
        if (lowerWick > body * 2.1 && upperWick < body * 0.6 && range > 0.0) {
            patterns.add(if (curr.close >= curr.open) "Hammer / Bullish Pin Bar" else "Bullish Pin Bar")
        }
        if (upperWick > body * 2.1 && lowerWick < body * 0.6 && range > 0.0) {
            patterns.add(if (curr.close <= curr.open) "Shooting Star / Bearish Pin Bar" else "Bearish Pin Bar")
        }

        // Breakout & Breakdown / Retest Confirmation
        val recentSlice = candles.dropLast(1).takeLast(15)
        val priorHigh = recentSlice.maxOf { it.high }
        val priorLow = recentSlice.minOf { it.low }
        if (curr.close > priorHigh) patterns.add("Range Breakout")
        if (curr.close < priorLow) patterns.add("Range Breakdown")

        if (abs(curr.low - support) / max(support, 1e-9) < 0.003 && curr.close > curr.open) {
            patterns.add("Support Retest Confirmation")
        }
        if (abs(curr.high - resistance) / max(resistance, 1e-9) < 0.003 && curr.close < curr.open) {
            patterns.add("Resistance Rejection")
        }

        // Liquidity Sweep
        if (curr.low < priorLow && curr.close > priorLow) {
            patterns.add("Bullish Liquidity Sweep")
        }
        if (curr.high > priorHigh && curr.close < priorHigh) {
            patterns.add("Bearish Liquidity Sweep")
        }

        // Market Structure Shift (BOS / CHoCH proxy)
        val midClose = candles[candles.size - 4].close
        if (curr.close > priorHigh && prev.close > midClose) {
            patterns.add("Bullish Structure Shift")
        } else if (curr.close < priorLow && prev.close < midClose) {
            patterns.add("Bearish Structure Shift")
        }

        return patterns.distinct()
    }

    fun analyze(rawCandles: List<Candle>): IndicatorSnapshot {
        val (closedCandles, unfinished) = confirmedCandles(rawCandles)
        val candles = if (closedCandles.isEmpty()) rawCandles else closedCandles
        val closes = candles.map { it.close }

        val rsi = rsiSeries(closes, 14).lastOrNull() ?: 50.0
        val macdRes = macd(closes)
        val ema9 = emaLast(closes, 9)
        val ema21 = emaLast(closes, 21)
        val ema50 = emaLast(closes, 50)
        val ema100 = emaLast(closes, 100)
        val ema200 = emaLast(closes, 200)
        val sma20 = smaLast(closes, 20)
        val sma50 = smaLast(closes, 50)
        val sma200 = smaLast(closes, 200)
        val bb = bollingerBands(closes)
        val atr = atrSeries(candles, 14).lastOrNull() ?: 0.0
        val adxRes = adx(candles, 14)
        val stoch = stochRsi(closes)
        val vwapVal = vwap(candles)
        val fib = fibonacciRetracement(candles)
        val ichimoku = ichimokuCloud(candles)
        val (support, resistance) = supportAndResistance(candles)
        val volRatio = volumeRatio(candles)
        val atrExpansion = atrExpansionRatio(candles, 14, 20)
        val bbExpansion = bollingerBandwidthExpansionRatio(closes, 20, 2.0, 20)
        val paPatterns = detectPriceAction(candles, support, resistance)

        val lastClose = closes.lastOrNull() ?: 0.0
        val trendDir = when {
            ema9 > ema21 && ema21 > ema50 && lastClose > ema50 -> "BULLISH"
            ema9 < ema21 && ema21 < ema50 && lastClose < ema50 -> "BEARISH"
            else -> "NEUTRAL"
        }
        val volatilityTag = if (lastClose > 0 && atr / lastClose > 0.018) "HIGH_VOL" else "NORMAL_VOL"
        val trendStrengthTag = if (adxRes.adx >= 25.0) "TRENDING" else "RANGING"
        val marketCondition = "${trendStrengthTag}_${volatilityTag}"

        return IndicatorSnapshot(
            rsi14 = rsi,
            macdLine = macdRes.line,
            macdSignal = macdRes.signal,
            macdHistogram = macdRes.histogram,
            ema9 = ema9,
            ema21 = ema21,
            ema50 = ema50,
            ema100 = ema100,
            ema200 = ema200,
            sma20 = sma20,
            sma50 = sma50,
            sma200 = sma200,
            bollingerUpper = bb.upper,
            bollingerMiddle = bb.middle,
            bollingerLower = bb.lower,
            atr14 = atr,
            adx14 = adxRes.adx,
            plusDi = adxRes.plusDi,
            minusDi = adxRes.minusDi,
            stochRsiK = stoch.k,
            stochRsiD = stoch.d,
            vwap = vwapVal,
            fib382 = fib.fib382,
            fib500 = fib.fib500,
            fib618 = fib.fib618,
            ichimokuTenkan = ichimoku.tenkan,
            ichimokuKijun = ichimoku.kijun,
            ichimokuSpanA = ichimoku.spanA,
            ichimokuSpanB = ichimoku.spanB,
            nearestSupport = support,
            nearestResistance = resistance,
            volumeRatio = volRatio,
            atrExpansionRatio = atrExpansion,
            bbBandwidthExpansionRatio = bbExpansion,
            priceActionPatterns = paPatterns,
            trendDirection = trendDir,
            marketCondition = marketCondition,
            unfinishedCandle = unfinished
        )
    }
}
