package com.example.engine

import com.example.model.Candle
import com.example.model.MarketCategory
import com.example.model.MarketQuote
import com.example.model.SignalDirection
import com.example.model.SignalEvaluation
import com.example.model.Timeframe
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

enum class PatternFamily(val label: String, val badge: String) {
    HARMONIC("Harmonic XABCD", "HARMONIC"),
    ELLIOTT_WAVE("Elliott Wave", "ELLIOTT"),
    BREAKOUT("Chart Breakout", "BREAKOUT")
}

enum class PatternStage(val label: String) {
    CONFIRMED_BREAKOUT("Confirmed"),
    COMPLETED("Completed PRZ"),
    FORMING("Forming")
}

data class PatternPoint(
    val candleIndex: Int,
    val timestampMillis: Long,
    val price: Double,
    val label: String,
    val isHigh: Boolean
)

data class TrendLineSegment(
    val startIndex: Int,
    val startPrice: Double,
    val endIndex: Int,
    val endPrice: Double,
    val isResistance: Boolean
)

data class DetectedPattern(
    val id: String,
    val symbol: String,
    val assetName: String,
    val category: MarketCategory,
    val timeframe: Timeframe,
    val family: PatternFamily,
    val name: String,
    val direction: SignalDirection,
    val stage: PatternStage,
    val confidenceScore: Int,
    val points: List<PatternPoint>,
    val trendLines: List<TrendLineSegment> = emptyList(),
    val currentPrice: Double,
    val keyLevelPrice: Double,
    val invalidationPrice: Double,
    val targetPrice1: Double,
    val targetPrice2: Double,
    val ratiosSummary: String,
    val description: String,
    val volumeRatio: Double = 1.0,
    val detectedAtMillis: Long = System.currentTimeMillis()
) {
    val isBullish: Boolean get() = direction == SignalDirection.BUY

    val riskRewardRatio: Double
        get() {
            val risk = abs(currentPrice - invalidationPrice).coerceAtLeast(1e-9)
            val reward = abs(targetPrice1 - currentPrice)
            return (reward / risk).coerceIn(0.1, 20.0)
        }
}

data class PatternScannerSnapshot(
    val patterns: List<DetectedPattern>,
    val totalScannedAssets: Int,
    val harmonicCount: Int,
    val elliottCount: Int,
    val breakoutCount: Int,
    val bullishCount: Int,
    val bearishCount: Int,
    val selectedSymbolPatterns: List<DetectedPattern>,
    val updatedAtMillis: Long
)

object PatternRecognitionEngine {

    /**
     * Extracts alternating high/low ZigZag swing pivots using a combined ATR + percentage threshold
     * over confirmed closed candles (and current latest price).
     */
    fun extractSwingPivots(
        candles: List<Candle>,
        reversalAtrMult: Double = 1.35,
        minPctThreshold: Double = 0.0045
    ): List<PatternPoint> {
        if (candles.size < 12) return emptyList()
        val atrs = TechnicalIndicators.atrSeries(candles, 14)

        var trend = 0 // 1 = seeking high, -1 = seeking low
        var highIdx = 0
        var highPrice = candles[0].high
        var lowIdx = 0
        var lowPrice = candles[0].low

        val rawPivots = mutableListOf<PatternPoint>()

        for (i in 1 until candles.size) {
            val c = candles[i]
            val atr = atrs.getOrNull(i)?.takeIf { it > 0.0 } ?: (c.close * minPctThreshold)
            val threshold = max(atr * reversalAtrMult, c.close * minPctThreshold)

            if (trend == 0) {
                if (c.high > highPrice) {
                    highPrice = c.high
                    highIdx = i
                }
                if (c.low < lowPrice) {
                    lowPrice = c.low
                    lowIdx = i
                }
                if (highPrice - candles[0].low >= threshold && highIdx > lowIdx) {
                    rawPivots += PatternPoint(lowIdx, candles[lowIdx].timestampMillis, lowPrice, "P", false)
                    trend = 1
                    lowIdx = i
                    lowPrice = c.low
                } else if (candles[0].high - lowPrice >= threshold && lowIdx > highIdx) {
                    rawPivots += PatternPoint(highIdx, candles[highIdx].timestampMillis, highPrice, "P", true)
                    trend = -1
                    highIdx = i
                    highPrice = c.high
                }
            } else if (trend == 1) {
                if (c.high >= highPrice) {
                    highPrice = c.high
                    highIdx = i
                } else if (highPrice - c.low >= threshold) {
                    rawPivots += PatternPoint(highIdx, candles[highIdx].timestampMillis, highPrice, "P", true)
                    trend = -1
                    lowIdx = i
                    lowPrice = c.low
                }
            } else {
                if (c.low <= lowPrice) {
                    lowPrice = c.low
                    lowIdx = i
                } else if (c.high - lowPrice >= threshold) {
                    rawPivots += PatternPoint(lowIdx, candles[lowIdx].timestampMillis, lowPrice, "P", false)
                    trend = 1
                    highIdx = i
                    highPrice = c.high
                }
            }
        }

        // Append trailing current extreme if meaningfully distinct from last pivot
        val last = rawPivots.lastOrNull()
        val endIdx = candles.lastIndex
        val endCandle = candles[endIdx]
        if (last != null && endIdx > last.candleIndex) {
            if (trend == 1 && highIdx > last.candleIndex) {
                rawPivots += PatternPoint(highIdx, candles[highIdx].timestampMillis, highPrice, "P", true)
            } else if (trend == -1 && lowIdx > last.candleIndex) {
                rawPivots += PatternPoint(lowIdx, candles[lowIdx].timestampMillis, lowPrice, "P", false)
            } else if (endIdx - last.candleIndex >= 2) {
                val isHigher = endCandle.close >= last.price
                if (isHigher != last.isHigh) {
                    rawPivots += PatternPoint(
                        endIdx,
                        endCandle.timestampMillis,
                        if (isHigher) endCandle.high else endCandle.low,
                        "P",
                        isHigher
                    )
                }
            }
        }

        // Guarantee strict alternation
        val clean = mutableListOf<PatternPoint>()
        for (p in rawPivots) {
            val prev = clean.lastOrNull()
            if (prev == null) {
                clean += p
            } else if (prev.isHigh == p.isHigh) {
                val replace = if (p.isHigh) p.price > prev.price else p.price < prev.price
                if (replace) clean[clean.lastIndex] = p
            } else {
                clean += p
            }
        }
        return clean
    }

    /**
     * Scans a single MarketQuote across Harmonic XABCD patterns, Elliott Waves, and Chart Breakouts.
     */
    fun scanSingleMarket(
        quote: MarketQuote,
        timeframe: Timeframe = Timeframe.M30,
        nowMillis: Long = System.currentTimeMillis()
    ): List<DetectedPattern> {
        val (closedCandles, _) = TechnicalIndicators.confirmedCandles(quote.candles)
        val candles = if (closedCandles.size >= 16) closedCandles else quote.candles
        if (candles.size < 20) return emptyList()

        val volRatio = TechnicalIndicators.volumeRatio(candles)
        val minPct = when (quote.category) {
            MarketCategory.FOREX -> 0.0014
            MarketCategory.STOCK -> 0.0035
            MarketCategory.CRYPTO -> 0.0055
        }
        val tightPivots = extractSwingPivots(candles, reversalAtrMult = 1.15, minPctThreshold = minPct)
        val macroPivots = extractSwingPivots(candles, reversalAtrMult = 1.85, minPctThreshold = minPct * 1.4)

        val out = mutableListOf<DetectedPattern>()

        detectHarmonics(quote, timeframe, candles, tightPivots, volRatio, nowMillis).let { out += it }
        if (out.none { it.family == PatternFamily.HARMONIC } && macroPivots.size >= 5) {
            detectHarmonics(quote, timeframe, candles, macroPivots, volRatio, nowMillis).let { out += it }
        }

        val elliottCandidates = buildList {
            addAll(detectElliottWaves(quote, timeframe, candles, tightPivots, volRatio, nowMillis))
            addAll(detectElliottWaves(quote, timeframe, candles, macroPivots, volRatio, nowMillis))
        }.distinctBy { "${it.name}_${it.points.firstOrNull()?.candleIndex}_${it.points.lastOrNull()?.candleIndex}" }
            .sortedByDescending { it.confidenceScore }
            .take(2)
        out += elliottCandidates

        detectBreakoutPatterns(quote, timeframe, candles, tightPivots, volRatio, nowMillis).let { out += it }

        return out
            .sortedWith(
                compareByDescending<DetectedPattern> {
                    if (it.stage == PatternStage.CONFIRMED_BREAKOUT || it.stage == PatternStage.COMPLETED) 1 else 0
                }.thenByDescending { it.confidenceScore }
            )
    }

    fun scanAllMarkets(
        quotes: Map<String, MarketQuote>,
        evaluations: Map<String, SignalEvaluation> = emptyMap(),
        selectedSymbol: String = "",
        timeframe: Timeframe = Timeframe.M30,
        nowMillis: Long = System.currentTimeMillis()
    ): PatternScannerSnapshot {
        val allPatterns = mutableListOf<DetectedPattern>()
        quotes.values.forEach { quote ->
            val tf = evaluations[quote.symbol]?.timeframe ?: timeframe
            allPatterns += scanSingleMarket(quote, tf, nowMillis)
        }

        val sorted = allPatterns.sortedWith(
            compareByDescending<DetectedPattern> { it.points.lastOrNull()?.candleIndex ?: 0 }
                .thenByDescending { it.confidenceScore }
        )

        return PatternScannerSnapshot(
            patterns = sorted,
            totalScannedAssets = quotes.size,
            harmonicCount = sorted.count { it.family == PatternFamily.HARMONIC },
            elliottCount = sorted.count { it.family == PatternFamily.ELLIOTT_WAVE },
            breakoutCount = sorted.count { it.family == PatternFamily.BREAKOUT },
            bullishCount = sorted.count { it.direction == SignalDirection.BUY },
            bearishCount = sorted.count { it.direction == SignalDirection.SELL },
            selectedSymbolPatterns = sorted.filter { it.symbol == selectedSymbol },
            updatedAtMillis = nowMillis
        )
    }

    // ---------------------------------------------------------------------------------------------
    // 1. HARMONIC PATTERNS (Gartley, Bat, Butterfly, Crab, Cypher)
    // ---------------------------------------------------------------------------------------------

    private data class HarmonicSpec(
        val title: String,
        val abXaRange: ClosedFloatingPointRange<Double>,
        val abXaIdeal: Double,
        val bcAbRange: ClosedFloatingPointRange<Double>,
        val adXaRange: ClosedFloatingPointRange<Double>,
        val adXaIdeal: Double,
        val stopExtFromXa: Double
    )

    private val HARMONIC_SPECS = listOf(
        HarmonicSpec("Gartley", 0.54..0.70, 0.618, 0.35..0.90, 0.72..0.85, 0.786, 1.05),
        HarmonicSpec("Bat", 0.35..0.55, 0.441, 0.35..0.90, 0.83..0.94, 0.886, 1.06),
        HarmonicSpec("Butterfly", 0.71..0.85, 0.786, 0.35..0.92, 1.20..1.66, 1.272, 1.72),
        HarmonicSpec("Crab", 0.35..0.66, 0.50, 0.35..0.92, 1.52..1.72, 1.618, 1.82)
    )

    private fun detectHarmonics(
        quote: MarketQuote,
        timeframe: Timeframe,
        candles: List<Candle>,
        pivots: List<PatternPoint>,
        volRatio: Double,
        nowMillis: Long
    ): List<DetectedPattern> {
        if (pivots.size < 5) return emptyList()
        val found = mutableListOf<DetectedPattern>()
        val lastPrice = candles.last().close

        // Examine recent 5-point windows (and 4-point forming patterns where D is projected from C + current bar)
        val startWindow = max(0, pivots.size - 8)
        for (i in startWindow..pivots.size - 5) {
            val x = pivots[i]
            val a = pivots[i + 1]
            val b = pivots[i + 2]
            val c = pivots[i + 3]
            val d = pivots[i + 4]

            // Must be recent enough to be actionable
            if (candles.lastIndex - d.candleIndex > 28) continue

            val bullish = !x.isHigh && a.isHigh && !b.isHigh && c.isHigh && !d.isHigh
            val bearish = x.isHigh && !a.isHigh && b.isHigh && !c.isHigh && d.isHigh
            if (!bullish && !bearish) continue

            val xa = abs(a.price - x.price)
            val ab = abs(b.price - a.price)
            val bc = abs(c.price - b.price)
            val ad = abs(d.price - a.price)
            val cd = abs(d.price - c.price)
            if (xa < 1e-9 || ab < 1e-9 || bc < 1e-9) continue

            val abXa = ab / xa
            val bcAb = bc / ab
            val adXa = ad / xa
            val cdBc = cd / bc

            // Evaluate Gartley / Bat / Butterfly / Crab
            var bestSpec: HarmonicSpec? = null
            var bestError = Double.MAX_VALUE
            for (spec in HARMONIC_SPECS) {
                if (abXa in spec.abXaRange && bcAb in spec.bcAbRange && adXa in spec.adXaRange) {
                    val err = abs(abXa - spec.abXaIdeal) + abs(adXa - spec.adXaIdeal) * 1.4
                    if (err < bestError) {
                        bestError = err
                        bestSpec = spec
                    }
                }
            }

            // Also check Cypher (C extends 1.13..1.414 beyond A, D retraces 0.786 of XC)
            val xc = abs(c.price - x.price)
            val cdXc = if (xc > 1e-9) cd / xc else 0.0
            val xaExtToC = xc / xa
            val isCypher = bestSpec == null &&
                abXa in 0.35..0.66 &&
                ((bullish && c.price > a.price) || (bearish && c.price < a.price)) &&
                xaExtToC in 1.10..1.46 &&
                cdXc in 0.72..0.85

            val patternLabel = bestSpec?.title ?: if (isCypher) "Cypher" else null
            if (patternLabel == null) continue

            val accuracy = if (bestSpec != null) {
                (100.0 - bestError * 145.0).toInt().coerceIn(66, 97)
            } else {
                val cyErr = abs(cdXc - 0.786)
                (94.0 - cyErr * 130.0).toInt().coerceIn(66, 94)
            }

            val dir = if (bullish) SignalDirection.BUY else SignalDirection.SELL
            val przPrice = d.price
            val stopExt = bestSpec?.stopExtFromXa ?: 1.05
            val invalidation = if (bullish) a.price - xa * stopExt else a.price + xa * stopExt
            val tp1 = if (bullish) d.price + ad * 0.382 else d.price - ad * 0.382
            val tp2 = if (bullish) d.price + ad * 0.618 else d.price - ad * 0.618

            // Confirm current price has not already blown past invalidation
            val stillValid = if (bullish) lastPrice > invalidation else lastPrice < invalidation
            if (!stillValid) continue

            val recencyBars = candles.lastIndex - d.candleIndex
            val stage = if (recencyBars <= 5) PatternStage.COMPLETED else PatternStage.FORMING
            val conf = (accuracy + if (stage == PatternStage.COMPLETED) 3 else -4).coerceIn(62, 97)

            found += DetectedPattern(
                id = "pat_harm_${quote.symbol}_${patternLabel}_${d.candleIndex}",
                symbol = quote.symbol,
                assetName = quote.assetName,
                category = quote.category,
                timeframe = timeframe,
                family = PatternFamily.HARMONIC,
                name = "${if (bullish) "Bullish" else "Bearish"} $patternLabel",
                direction = dir,
                stage = stage,
                confidenceScore = conf,
                points = listOf(
                    x.copy(label = "X"),
                    a.copy(label = "A"),
                    b.copy(label = "B"),
                    c.copy(label = "C"),
                    d.copy(label = "D")
                ),
                currentPrice = lastPrice,
                keyLevelPrice = przPrice,
                invalidationPrice = invalidation,
                targetPrice1 = tp1,
                targetPrice2 = tp2,
                ratiosSummary = String.format(
                    Locale.US,
                    "AB/XA %.2f • BC/AB %.2f • AD/XA %.3f • CD/BC %.2f",
                    abXa, bcAb, adXa, cdBc
                ),
                description = "${if (bullish) "Bullish" else "Bearish"} $patternLabel XABCD reversal zone at ${fmtLevel(przPrice)}; targets 0.382–0.618 AD retracement.",
                volumeRatio = volRatio,
                detectedAtMillis = nowMillis
            )
        }

        // Check if trailing 4 pivots (X, A, B, C) are currently forming D in real time
        if (found.isEmpty() && pivots.size >= 4) {
            val x = pivots[pivots.size - 4]
            val a = pivots[pivots.size - 3]
            val b = pivots[pivots.size - 2]
            val c = pivots[pivots.size - 1]
            val curCandle = candles.last()
            if (candles.lastIndex - c.candleIndex in 1..20) {
                val bullish = !x.isHigh && a.isHigh && !b.isHigh && c.isHigh && curCandle.low < c.price
                val bearish = x.isHigh && !a.isHigh && b.isHigh && !c.isHigh && curCandle.high > c.price
                if (bullish || bearish) {
                    val xa = abs(a.price - x.price)
                    val ab = abs(b.price - a.price)
                    val bc = abs(c.price - b.price)
                    val dCandidate = if (bullish) curCandle.low else curCandle.high
                    val ad = abs(dCandidate - a.price)
                    if (xa > 1e-9 && ab > 1e-9 && bc > 1e-9) {
                        val abXa = ab / xa
                        val bcAb = bc / ab
                        val adXa = ad / xa
                        val spec = HARMONIC_SPECS.firstOrNull {
                            abXa in it.abXaRange && bcAb in it.bcAbRange && adXa in (it.adXaIdeal - 0.14)..(it.adXaIdeal + 0.14)
                        }
                        if (spec != null) {
                            val idealD = if (bullish) a.price - xa * spec.adXaIdeal else a.price + xa * spec.adXaIdeal
                            val inv = if (bullish) a.price - xa * spec.stopExtFromXa else a.price + xa * spec.stopExtFromXa
                            val tp1 = if (bullish) idealD + abs(idealD - a.price) * 0.382 else idealD - abs(idealD - a.price) * 0.382
                            val tp2 = if (bullish) idealD + abs(idealD - a.price) * 0.618 else idealD - abs(idealD - a.price) * 0.618
                            val dir = if (bullish) SignalDirection.BUY else SignalDirection.SELL
                            found += DetectedPattern(
                                id = "pat_harm_form_${quote.symbol}_${spec.title}_${c.candleIndex}",
                                symbol = quote.symbol,
                                assetName = quote.assetName,
                                category = quote.category,
                                timeframe = timeframe,
                                family = PatternFamily.HARMONIC,
                                name = "${if (bullish) "Bullish" else "Bearish"} ${spec.title} (PRZ)",
                                direction = dir,
                                stage = PatternStage.FORMING,
                                confidenceScore = 76,
                                points = listOf(
                                    x.copy(label = "X"),
                                    a.copy(label = "A"),
                                    b.copy(label = "B"),
                                    c.copy(label = "C"),
                                    PatternPoint(candles.lastIndex, curCandle.timestampMillis, dCandidate, "D*", !bullish)
                                ),
                                currentPrice = curCandle.close,
                                keyLevelPrice = idealD,
                                invalidationPrice = inv,
                                targetPrice1 = tp1,
                                targetPrice2 = tp2,
                                ratiosSummary = String.format(Locale.US, "AB/XA %.2f • Live AD/XA %.3f -> %.3f PRZ", abXa, adXa, spec.adXaIdeal),
                                description = "Forming ${spec.title} approaching ${spec.adXaIdeal} XA Potential Reversal Zone at ${fmtLevel(idealD)}.",
                                volumeRatio = volRatio,
                                detectedAtMillis = nowMillis
                            )
                        }
                    }
                }
            }
        }

        return found.sortedByDescending { it.confidenceScore }.take(2)
    }

    // ---------------------------------------------------------------------------------------------
    // 2. ELLIOTT WAVE ENGINE (5-Wave Impulse & A-B-C Corrective Zigzag)
    // ---------------------------------------------------------------------------------------------

    private fun detectElliottWaves(
        quote: MarketQuote,
        timeframe: Timeframe,
        candles: List<Candle>,
        pivots: List<PatternPoint>,
        volRatio: Double,
        nowMillis: Long
    ): List<DetectedPattern> {
        val found = mutableListOf<DetectedPattern>()
        val lastPrice = candles.last().close

        // A. 5-Wave Impulse (needs 6 alternating pivots: 0, 1, 2, 3, 4, 5)
        if (pivots.size >= 6) {
            val start = max(0, pivots.size - 9)
            for (i in start..pivots.size - 6) {
                val p0 = pivots[i]
                val p1 = pivots[i + 1]
                val p2 = pivots[i + 2]
                val p3 = pivots[i + 3]
                val p4 = pivots[i + 4]
                val p5 = pivots[i + 5]

                if (candles.lastIndex - p5.candleIndex > 26) continue

                val bull = !p0.isHigh && p1.isHigh && !p2.isHigh && p3.isHigh && !p4.isHigh && p5.isHigh
                val bear = p0.isHigh && !p1.isHigh && p2.isHigh && !p3.isHigh && p4.isHigh && !p5.isHigh
                if (!bull && !bear) continue

                val w1 = abs(p1.price - p0.price)
                val w2 = abs(p2.price - p1.price)
                val w3 = abs(p3.price - p2.price)
                val w4 = abs(p4.price - p3.price)
                val w5 = abs(p5.price - p4.price)
                if (w1 < 1e-9 || w3 < 1e-9 || w5 < 1e-9) continue

                // Cardinal Rule 1: Wave 2 never retraces >= 100% of Wave 1
                val rule1 = if (bull) p2.price > p0.price else p2.price < p0.price
                // Cardinal Rule 2: Wave 3 is never the shortest impulse wave
                val rule2 = w3 > min(w1, w5)
                // Cardinal Rule 3: Wave 4 does not overlap Wave 1 end
                val rule3 = if (bull) p4.price > p1.price * 0.997 else p4.price < p1.price * 1.003
                // Trend progression: Wave 3 clears Wave 1, Wave 5 clears Wave 3
                val prog = if (bull) p3.price > p1.price && p5.price >= p3.price * 0.99 else p3.price < p1.price && p5.price <= p3.price * 1.01

                if (rule1 && rule2 && rule3 && prog) {
                    val w2Ret = w2 / w1
                    val w3Ext = w3 / w1
                    val w4Ret = w4 / w3

                    var score = 72
                    if (w2Ret in 0.35..0.79) score += 7
                    if (w3Ext >= 1.50) score += 10 else if (w3Ext >= 1.20) score += 5
                    if (w4Ret in 0.22..0.52) score += 6

                    // After a complete 5-wave bullish impulse, anticipate ABC correction (or vice versa)
                    val netMove = abs(p5.price - p0.price)
                    val dir = if (bull) SignalDirection.SELL else SignalDirection.BUY
                    val inv = if (bull) p5.price + w5 * 0.382 else p5.price - w5 * 0.382
                    val tp1 = if (bull) p5.price - netMove * 0.236 else p5.price + netMove * 0.236
                    val tp2 = p4.price // Classic Elliott Wave 4 target zone

                    val recency = candles.lastIndex - p5.candleIndex
                    found += DetectedPattern(
                        id = "pat_ew5_${quote.symbol}_${p5.candleIndex}",
                        symbol = quote.symbol,
                        assetName = quote.assetName,
                        category = quote.category,
                        timeframe = timeframe,
                        family = PatternFamily.ELLIOTT_WAVE,
                        name = "${if (bull) "Bullish" else "Bearish"} Impulse (1-2-3-4-5)",
                        direction = dir,
                        stage = if (recency <= 6) PatternStage.COMPLETED else PatternStage.FORMING,
                        confidenceScore = score.coerceIn(70, 96),
                        points = listOf(
                            p0.copy(label = "0"),
                            p1.copy(label = "1"),
                            p2.copy(label = "2"),
                            p3.copy(label = "3"),
                            p4.copy(label = "4"),
                            p5.copy(label = "5")
                        ),
                        currentPrice = lastPrice,
                        keyLevelPrice = p5.price,
                        invalidationPrice = inv,
                        targetPrice1 = tp1,
                        targetPrice2 = tp2,
                        ratiosSummary = String.format(
                            Locale.US,
                            "W2 %.2f • W3 %.2fx W1 • W4 %.2f (Non-Overlap)",
                            w2Ret, w3Ext, w4Ret
                        ),
                        description = "Verified 5-wave ${if (bull) "bullish" else "bearish"} impulse exhausting Wave 5 at ${fmtLevel(p5.price)}; expect ABC corrective rotation toward W4 (${fmtLevel(p4.price)}).",
                        volumeRatio = volRatio,
                        detectedAtMillis = nowMillis
                    )
                }
            }
        }

        // B. Forming Wave 5 or Wave 3 continuation (5 pivots: 0, 1, 2, 3, 4) -> trade in impulse direction!
        if (found.isEmpty() && pivots.size >= 5) {
            val p0 = pivots[pivots.size - 5]
            val p1 = pivots[pivots.size - 4]
            val p2 = pivots[pivots.size - 3]
            val p3 = pivots[pivots.size - 2]
            val p4 = pivots[pivots.size - 1]
            if (candles.lastIndex - p4.candleIndex <= 16) {
                val bull = !p0.isHigh && p1.isHigh && !p2.isHigh && p3.isHigh && !p4.isHigh
                val bear = p0.isHigh && !p1.isHigh && p2.isHigh && !p3.isHigh && p4.isHigh
                if (bull || bear) {
                    val w1 = abs(p1.price - p0.price)
                    val w3 = abs(p3.price - p2.price)
                    val w4 = abs(p4.price - p3.price)
                    val rule1 = if (bull) p2.price > p0.price else p2.price < p0.price
                    val rule3 = if (bull) p4.price > p1.price * 0.997 else p4.price < p1.price * 1.003
                    val prog = if (bull) p3.price > p1.price else p3.price < p1.price
                    if (w1 > 1e-9 && w3 > w1 && rule1 && rule3 && prog) {
                        val w4Ret = w4 / w3
                        val dir = if (bull) SignalDirection.BUY else SignalDirection.SELL
                        val tp1 = if (bull) p4.price + w1 else p4.price - w1
                        val tp2 = if (bull) p4.price + (p3.price - p0.price) * 0.618 else p4.price - abs(p3.price - p0.price) * 0.618
                        found += DetectedPattern(
                            id = "pat_ew45_${quote.symbol}_${p4.candleIndex}",
                            symbol = quote.symbol,
                            assetName = quote.assetName,
                            category = quote.category,
                            timeframe = timeframe,
                            family = PatternFamily.ELLIOTT_WAVE,
                            name = "${if (bull) "Bullish" else "Bearish"} Wave 5 Setup",
                            direction = dir,
                            stage = PatternStage.FORMING,
                            confidenceScore = if (w4Ret in 0.25..0.50) 84 else 76,
                            points = listOf(
                                p0.copy(label = "0"),
                                p1.copy(label = "1"),
                                p2.copy(label = "2"),
                                p3.copy(label = "3"),
                                p4.copy(label = "4")
                            ),
                            currentPrice = lastPrice,
                            keyLevelPrice = p3.price,
                            invalidationPrice = p1.price,
                            targetPrice1 = tp1,
                            targetPrice2 = tp2,
                            ratiosSummary = String.format(Locale.US, "W3 %.2fx W1 • W4 Ret %.2f", w3 / w1, w4Ret),
                            description = "Wave 4 pullback held above Wave 1 (${fmtLevel(p1.price)}), targeting Wave 5 expansion to ${fmtLevel(tp1)}.",
                            volumeRatio = volRatio,
                            detectedAtMillis = nowMillis
                        )
                    }
                }
            }
        }

        // C. Corrective A-B-C Zigzag (needs 4 pivots: 0, A, B, C)
        if (pivots.size >= 4) {
            val p0 = pivots[pivots.size - 4]
            val pA = pivots[pivots.size - 3]
            val pB = pivots[pivots.size - 2]
            val pC = pivots[pivots.size - 1]
            if (candles.lastIndex - pC.candleIndex <= 18) {
                val bullCorrectiveComplete = p0.isHigh && !pA.isHigh && pB.isHigh && !pC.isHigh && pB.price < p0.price && pC.price < pA.price
                val bearCorrectiveComplete = !p0.isHigh && pA.isHigh && !pB.isHigh && pC.isHigh && pB.price > p0.price && pC.price > pA.price
                if (bullCorrectiveComplete || bearCorrectiveComplete) {
                    val ab = abs(pA.price - p0.price)
                    val bc = abs(pB.price - pA.price)
                    val cd = abs(pC.price - pB.price)
                    if (ab > 1e-9) {
                        val bRet = bc / ab
                        val cExt = cd / ab
                        if (bRet in 0.30..0.85 && cExt in 0.72..1.68) {
                            val dir = if (bullCorrectiveComplete) SignalDirection.BUY else SignalDirection.SELL
                            val inv = if (bullCorrectiveComplete) pC.price - ab * 0.382 else pC.price + ab * 0.382
                            val tp1 = pB.price
                            val tp2 = p0.price
                            val conf = (74 + if (cExt in 0.90..1.12 || cExt in 1.50..1.68) 12 else 4).coerceIn(70, 90)
                            found += DetectedPattern(
                                id = "pat_ew_abc_${quote.symbol}_${pC.candleIndex}",
                                symbol = quote.symbol,
                                assetName = quote.assetName,
                                category = quote.category,
                                timeframe = timeframe,
                                family = PatternFamily.ELLIOTT_WAVE,
                                name = "${if (bullCorrectiveComplete) "Bullish" else "Bearish"} A-B-C Zigzag Complete",
                                direction = dir,
                                stage = PatternStage.COMPLETED,
                                confidenceScore = conf,
                                points = listOf(
                                    p0.copy(label = "0"),
                                    pA.copy(label = "A"),
                                    pB.copy(label = "B"),
                                    pC.copy(label = "C")
                                ),
                                currentPrice = lastPrice,
                                keyLevelPrice = pC.price,
                                invalidationPrice = inv,
                                targetPrice1 = tp1,
                                targetPrice2 = tp2,
                                ratiosSummary = String.format(Locale.US, "B/A %.2f • C/A %.2fx", bRet, cExt),
                                description = "3-wave A-B-C corrective leg completed near ${fmtLevel(pC.price)} (${String.format(Locale.US, "%.2fx", cExt)} of A); trend resumption signal.",
                                volumeRatio = volRatio,
                                detectedAtMillis = nowMillis
                            )
                        }
                    }
                }
            }
        }

        return found.take(2)
    }

    // ---------------------------------------------------------------------------------------------
    // 3. CHART BREAKOUTS (Triangles, Double Top/Bottom Neckline, Squeeze & Channel Breakouts)
    // ---------------------------------------------------------------------------------------------

    private fun detectBreakoutPatterns(
        quote: MarketQuote,
        timeframe: Timeframe,
        candles: List<Candle>,
        pivots: List<PatternPoint>,
        volRatio: Double,
        nowMillis: Long
    ): List<DetectedPattern> {
        val found = mutableListOf<DetectedPattern>()
        val lastIdx = candles.lastIndex
        val curr = candles[lastIdx]
        val prev = candles[max(0, lastIdx - 1)]

        // A. Triangle / Wedge Convergence Breakout using recent swing highs and swing lows
        val recentWindowStart = max(0, lastIdx - 48)
        val recentHighs = pivots.filter { it.isHigh && it.candleIndex in recentWindowStart until lastIdx - 1 }.takeLast(4)
        val recentLows = pivots.filter { !it.isHigh && it.candleIndex in recentWindowStart until lastIdx - 1 }.takeLast(4)

        if (recentHighs.size >= 2 && recentLows.size >= 2) {
            val h1 = recentHighs[recentHighs.size - 2]
            val h2 = recentHighs.last()
            val l1 = recentLows[recentLows.size - 2]
            val l2 = recentLows.last()

            if (h2.candleIndex > h1.candleIndex && l2.candleIndex > l1.candleIndex) {
                val resSlope = (h2.price - h1.price) / (h2.candleIndex - h1.candleIndex).toDouble()
                val supSlope = (l2.price - l1.price) / (l2.candleIndex - l1.candleIndex).toDouble()

                val resAtNow = h2.price + resSlope * (lastIdx - h2.candleIndex)
                val supAtNow = l2.price + supSlope * (lastIdx - l2.candleIndex)
                val resAtPrev = h2.price + resSlope * (lastIdx - 1 - h2.candleIndex)
                val supAtPrev = l2.price + supSlope * (lastIdx - 1 - l2.candleIndex)

                val initialSpread = abs(h1.price - l1.price)
                val currentSpread = resAtNow - supAtNow
                val normSlopeFlat = max(curr.close * 0.0005, initialSpread * 0.004)
                val isConverging = currentSpread > 0.0 && currentSpread < initialSpread * 0.92 && resSlope <= normSlopeFlat && supSlope >= -normSlopeFlat

                val triangleLabel = when {
                    abs(resSlope) <= normSlopeFlat && supSlope > normSlopeFlat -> "Ascending Triangle"
                    abs(supSlope) <= normSlopeFlat && resSlope < -normSlopeFlat -> "Descending Triangle"
                    resSlope < -normSlopeFlat && supSlope > normSlopeFlat -> "Symmetrical Triangle"
                    else -> null
                }

                if (isConverging && triangleLabel != null) {
                    val bullBreak = curr.close > resAtNow && (prev.close <= resAtPrev || curr.low <= resAtNow * 1.005)
                    val bearBreak = curr.close < supAtNow && (prev.close >= supAtPrev || curr.high >= supAtNow * 0.995)

                    val height = max(initialSpread, currentSpread)
                    val resLine = TrendLineSegment(h1.candleIndex, h1.price, lastIdx, resAtNow, isResistance = true)
                    val supLine = TrendLineSegment(l1.candleIndex, l1.price, lastIdx, supAtNow, isResistance = false)

                    when {
                        bullBreak -> {
                            val score = (78 + if (volRatio >= 1.25) 11 else 3 + if (triangleLabel == "Ascending Triangle") 4 else 0).coerceIn(72, 96)
                            found += DetectedPattern(
                                id = "pat_bo_tri_bull_${quote.symbol}_$lastIdx",
                                symbol = quote.symbol,
                                assetName = quote.assetName,
                                category = quote.category,
                                timeframe = timeframe,
                                family = PatternFamily.BREAKOUT,
                                name = "$triangleLabel Breakout",
                                direction = SignalDirection.BUY,
                                stage = PatternStage.CONFIRMED_BREAKOUT,
                                confidenceScore = score,
                                points = listOf(
                                    h1.copy(label = "R1"),
                                    h2.copy(label = "R2"),
                                    l1.copy(label = "S1"),
                                    l2.copy(label = "S2"),
                                    PatternPoint(lastIdx, curr.timestampMillis, curr.close, "BO", true)
                                ),
                                trendLines = listOf(resLine, supLine),
                                currentPrice = curr.close,
                                keyLevelPrice = resAtNow,
                                invalidationPrice = supAtNow,
                                targetPrice1 = resAtNow + height * 0.618,
                                targetPrice2 = resAtNow + height,
                                ratiosSummary = String.format(Locale.US, "Spread Coiled %.0f%% • Vol %.2fx", (1.0 - currentSpread / initialSpread) * 100.0, volRatio),
                                description = "Price closed cleanly above converging upper trendline (${fmtLevel(resAtNow)}) on ${String.format(Locale.US, "%.2fx", volRatio)} volume.",
                                volumeRatio = volRatio,
                                detectedAtMillis = nowMillis
                            )
                        }
                        bearBreak -> {
                            val score = (78 + if (volRatio >= 1.25) 11 else 3 + if (triangleLabel == "Descending Triangle") 4 else 0).coerceIn(72, 96)
                            found += DetectedPattern(
                                id = "pat_bo_tri_bear_${quote.symbol}_$lastIdx",
                                symbol = quote.symbol,
                                assetName = quote.assetName,
                                category = quote.category,
                                timeframe = timeframe,
                                family = PatternFamily.BREAKOUT,
                                name = "$triangleLabel Breakdown",
                                direction = SignalDirection.SELL,
                                stage = PatternStage.CONFIRMED_BREAKOUT,
                                confidenceScore = score,
                                points = listOf(
                                    h1.copy(label = "R1"),
                                    h2.copy(label = "R2"),
                                    l1.copy(label = "S1"),
                                    l2.copy(label = "S2"),
                                    PatternPoint(lastIdx, curr.timestampMillis, curr.close, "BD", false)
                                ),
                                trendLines = listOf(resLine, supLine),
                                currentPrice = curr.close,
                                keyLevelPrice = supAtNow,
                                invalidationPrice = resAtNow,
                                targetPrice1 = supAtNow - height * 0.618,
                                targetPrice2 = supAtNow - height,
                                ratiosSummary = String.format(Locale.US, "Spread Coiled %.0f%% • Vol %.2fx", (1.0 - currentSpread / initialSpread) * 100.0, volRatio),
                                description = "Price broke below converging support trendline (${fmtLevel(supAtNow)}) on ${String.format(Locale.US, "%.2fx", volRatio)} volume.",
                                volumeRatio = volRatio,
                                detectedAtMillis = nowMillis
                            )
                        }
                        else -> {
                            // Forming tight apex squeeze alert
                            val dir = if (triangleLabel == "Descending Triangle") SignalDirection.SELL else SignalDirection.BUY
                            val key = if (dir == SignalDirection.BUY) resAtNow else supAtNow
                            val inv = if (dir == SignalDirection.BUY) supAtNow else resAtNow
                            found += DetectedPattern(
                                id = "pat_bo_coil_${quote.symbol}_$lastIdx",
                                symbol = quote.symbol,
                                assetName = quote.assetName,
                                category = quote.category,
                                timeframe = timeframe,
                                family = PatternFamily.BREAKOUT,
                                name = "$triangleLabel Apex Coil",
                                direction = dir,
                                stage = PatternStage.FORMING,
                                confidenceScore = 73,
                                points = listOf(h1.copy(label = "R1"), h2.copy(label = "R2"), l1.copy(label = "S1"), l2.copy(label = "S2")),
                                trendLines = listOf(resLine, supLine),
                                currentPrice = curr.close,
                                keyLevelPrice = key,
                                invalidationPrice = inv,
                                targetPrice1 = if (dir == SignalDirection.BUY) resAtNow + height * 0.618 else supAtNow - height * 0.618,
                                targetPrice2 = if (dir == SignalDirection.BUY) resAtNow + height else supAtNow - height,
                                ratiosSummary = String.format(Locale.US, "Coiled %.0f%% • Pending Break", (1.0 - currentSpread / initialSpread) * 100.0),
                                description = "Compression nearing $triangleLabel apex; monitor breakout trigger at ${fmtLevel(key)}.",
                                volumeRatio = volRatio,
                                detectedAtMillis = nowMillis
                            )
                        }
                    }
                }
            }
        }

        // B. Double Top / Double Bottom Neckline Breakout
        if (pivots.size >= 4) {
            val p1 = pivots[pivots.size - 3]
            val mid = pivots[pivots.size - 2]
            val p2 = pivots[pivots.size - 1]
            val diffPct = abs(p1.price - p2.price) / max(p1.price, 1e-9)
            if (diffPct <= 0.014 && lastIdx - p2.candleIndex <= 14) {
                if (p1.isHigh && !mid.isHigh && p2.isHigh && curr.close < mid.price) {
                    val height = max(p1.price, p2.price) - mid.price
                    found += DetectedPattern(
                        id = "pat_bo_dt_${quote.symbol}_$lastIdx",
                        symbol = quote.symbol,
                        assetName = quote.assetName,
                        category = quote.category,
                        timeframe = timeframe,
                        family = PatternFamily.BREAKOUT,
                        name = "Double Top Neckline Breakdown",
                        direction = SignalDirection.SELL,
                        stage = PatternStage.CONFIRMED_BREAKOUT,
                        confidenceScore = (80 + if (volRatio >= 1.2) 8 else 0).coerceAtMost(95),
                        points = listOf(
                            p1.copy(label = "T1"),
                            mid.copy(label = "NL"),
                            p2.copy(label = "T2"),
                            PatternPoint(lastIdx, curr.timestampMillis, curr.close, "BD", false)
                        ),
                        trendLines = listOf(
                            TrendLineSegment(mid.candleIndex, mid.price, lastIdx, mid.price, isResistance = false)
                        ),
                        currentPrice = curr.close,
                        keyLevelPrice = mid.price,
                        invalidationPrice = max(p1.price, p2.price),
                        targetPrice1 = mid.price - height * 0.618,
                        targetPrice2 = mid.price - height,
                        ratiosSummary = String.format(Locale.US, "Twin Peak Δ %.2f%% • Vol %.2fx", diffPct * 100.0, volRatio),
                        description = "Double Top confirmed as price broke neckline support at ${fmtLevel(mid.price)}.",
                        volumeRatio = volRatio,
                        detectedAtMillis = nowMillis
                    )
                } else if (!p1.isHigh && mid.isHigh && !p2.isHigh && curr.close > mid.price) {
                    val height = mid.price - min(p1.price, p2.price)
                    found += DetectedPattern(
                        id = "pat_bo_db_${quote.symbol}_$lastIdx",
                        symbol = quote.symbol,
                        assetName = quote.assetName,
                        category = quote.category,
                        timeframe = timeframe,
                        family = PatternFamily.BREAKOUT,
                        name = "Double Bottom Neckline Breakout",
                        direction = SignalDirection.BUY,
                        stage = PatternStage.CONFIRMED_BREAKOUT,
                        confidenceScore = (80 + if (volRatio >= 1.2) 8 else 0).coerceAtMost(95),
                        points = listOf(
                            p1.copy(label = "B1"),
                            mid.copy(label = "NL"),
                            p2.copy(label = "B2"),
                            PatternPoint(lastIdx, curr.timestampMillis, curr.close, "BO", true)
                        ),
                        trendLines = listOf(
                            TrendLineSegment(mid.candleIndex, mid.price, lastIdx, mid.price, isResistance = true)
                        ),
                        currentPrice = curr.close,
                        keyLevelPrice = mid.price,
                        invalidationPrice = min(p1.price, p2.price),
                        targetPrice1 = mid.price + height * 0.618,
                        targetPrice2 = mid.price + height,
                        ratiosSummary = String.format(Locale.US, "Twin Base Δ %.2f%% • Vol %.2fx", diffPct * 100.0, volRatio),
                        description = "Double Bottom confirmed as price cleared neckline resistance at ${fmtLevel(mid.price)}.",
                        volumeRatio = volRatio,
                        detectedAtMillis = nowMillis
                    )
                }
            }
        }

        // C. Structural Range / Channel Breakout on closing bar (fallback when no geometric triangle already found)
        if (found.isEmpty() && candles.size >= 22) {
            val lookbackStart = max(0, lastIdx - 20)
            val rangeSlice = candles.subList(lookbackStart, lastIdx)
            val rangeHigh = rangeSlice.maxOf { it.high }
            val rangeLow = rangeSlice.minOf { it.low }
            val boxHeight = max(rangeHigh - rangeLow, 1e-6)
            val closes = candles.map { it.close }
            val bbExp = TechnicalIndicators.bollingerBandwidthExpansionRatio(closes, 20, 2.0, 15)

            if (curr.close > rangeHigh) {
                found += DetectedPattern(
                    id = "pat_bo_rng_bull_${quote.symbol}_$lastIdx",
                    symbol = quote.symbol,
                    assetName = quote.assetName,
                    category = quote.category,
                    timeframe = timeframe,
                    family = PatternFamily.BREAKOUT,
                    name = if (bbExp >= 1.35) "Bollinger Squeeze Resistance Breakout" else "20-Bar Range Breakout",
                    direction = SignalDirection.BUY,
                    stage = PatternStage.CONFIRMED_BREAKOUT,
                    confidenceScore = (75 + if (volRatio >= 1.3) 10 else 2 + if (bbExp >= 1.35) 5 else 0).coerceAtMost(95),
                    points = listOf(
                        PatternPoint(lookbackStart, candles[lookbackStart].timestampMillis, rangeHigh, "RES", true),
                        PatternPoint(lastIdx, curr.timestampMillis, curr.close, "BO", true)
                    ),
                    trendLines = listOf(
                        TrendLineSegment(lookbackStart, rangeHigh, lastIdx, rangeHigh, isResistance = true),
                        TrendLineSegment(lookbackStart, rangeLow, lastIdx, rangeLow, isResistance = false)
                    ),
                    currentPrice = curr.close,
                    keyLevelPrice = rangeHigh,
                    invalidationPrice = rangeHigh - boxHeight * 0.45,
                    targetPrice1 = rangeHigh + boxHeight * 0.618,
                    targetPrice2 = rangeHigh + boxHeight,
                    ratiosSummary = String.format(Locale.US, "BB Exp %.2fx • Vol %.2fx", bbExp, volRatio),
                    description = "Upside breakout above 20-bar ceiling (${fmtLevel(rangeHigh)}) with measured move projection.",
                    volumeRatio = volRatio,
                    detectedAtMillis = nowMillis
                )
            } else if (curr.close < rangeLow) {
                found += DetectedPattern(
                    id = "pat_bo_rng_bear_${quote.symbol}_$lastIdx",
                    symbol = quote.symbol,
                    assetName = quote.assetName,
                    category = quote.category,
                    timeframe = timeframe,
                    family = PatternFamily.BREAKOUT,
                    name = if (bbExp >= 1.35) "Bollinger Squeeze Support Breakdown" else "20-Bar Range Breakdown",
                    direction = SignalDirection.SELL,
                    stage = PatternStage.CONFIRMED_BREAKOUT,
                    confidenceScore = (75 + if (volRatio >= 1.3) 10 else 2 + if (bbExp >= 1.35) 5 else 0).coerceAtMost(95),
                    points = listOf(
                        PatternPoint(lookbackStart, candles[lookbackStart].timestampMillis, rangeLow, "SUP", false),
                        PatternPoint(lastIdx, curr.timestampMillis, curr.close, "BD", false)
                    ),
                    trendLines = listOf(
                        TrendLineSegment(lookbackStart, rangeHigh, lastIdx, rangeHigh, isResistance = true),
                        TrendLineSegment(lookbackStart, rangeLow, lastIdx, rangeLow, isResistance = false)
                    ),
                    currentPrice = curr.close,
                    keyLevelPrice = rangeLow,
                    invalidationPrice = rangeLow + boxHeight * 0.45,
                    targetPrice1 = rangeLow - boxHeight * 0.618,
                    targetPrice2 = rangeLow - boxHeight,
                    ratiosSummary = String.format(Locale.US, "BB Exp %.2fx • Vol %.2fx", bbExp, volRatio),
                    description = "Downside breakdown beneath 20-bar floor (${fmtLevel(rangeLow)}) with measured move projection.",
                    volumeRatio = volRatio,
                    detectedAtMillis = nowMillis
                )
            }
        }

        return found.sortedByDescending { it.confidenceScore }.take(2)
    }

    private fun fmtLevel(price: Double): String = when {
        price >= 1000.0 -> String.format(Locale.US, "%.2f", price)
        price >= 10.0 -> String.format(Locale.US, "%.3f", price)
        else -> String.format(Locale.US, "%.5f", price)
    }
}
