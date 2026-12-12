package com.example.engine

import com.example.model.Candle
import com.example.model.MarketCategory
import com.example.model.MarketQuote
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlin.math.sqrt

enum class CorrelationPreset(
    val label: String,
    val description: String
) {
    CROSS_ASSET("Cross-Asset", "Forex pairs, Cryptos & Stock indices"),
    FX_VS_INDICES("FX vs Indices", "Major currency pairs & Gold vs Stock indices"),
    CRYPTO_VS_INDICES("Crypto vs Indices", "Major cryptocurrencies vs Stock indices"),
    FOREX_MAJORS("Forex Matrix", "Major FX pairs & precious metals")
}

enum class CorrelationRegime(val label: String) {
    STRONG_POSITIVE("Strong Positive"),
    MODERATE_POSITIVE("Moderate Positive"),
    UNCORRELATED("Uncorrelated"),
    MODERATE_INVERSE("Moderate Inverse"),
    STRONG_INVERSE("Strong Inverse"),
    INSUFFICIENT_DATA("Low Overlap");

    companion object {
        fun fromR(r: Double?): CorrelationRegime = when {
            r == null -> INSUFFICIENT_DATA
            r >= 0.70 -> STRONG_POSITIVE
            r >= 0.35 -> MODERATE_POSITIVE
            r > -0.35 -> UNCORRELATED
            r > -0.70 -> MODERATE_INVERSE
            else -> STRONG_INVERSE
        }
    }
}

data class CorrelationAsset(
    val symbol: String,
    val shortLabel: String,
    val category: MarketCategory,
    val isIndex: Boolean,
    val candleCount: Int
)

data class CorrelationCell(
    val rowSymbol: String,
    val colSymbol: String,
    val correlation: Double?,
    val rSquared: Double?,
    val sampleSize: Int,
    val beta: Double?,
    val regime: CorrelationRegime,
    val isDiagonal: Boolean
)

data class CorrelationPairHighlight(
    val symbolA: String,
    val symbolB: String,
    val correlation: Double,
    val sampleSize: Int,
    val insight: String
)

data class CorrelationMatrixSnapshot(
    val preset: CorrelationPreset,
    val lookbackBars: Int,
    val assets: List<CorrelationAsset>,
    val matrix: List<List<CorrelationCell>>,
    val diversificationScore: Int,
    val avgAbsCorrelation: Double,
    val strongestPositive: CorrelationPairHighlight?,
    val strongestInverse: CorrelationPairHighlight?,
    val bestDiversifier: CorrelationPairHighlight?,
    val hasLiveData: Boolean,
    val statusNote: String,
    val updatedAtMillis: Long
) {
    fun cellAt(row: Int, col: Int): CorrelationCell? =
        matrix.getOrNull(row)?.getOrNull(col)
}

internal data class ReturnPoint(
    val timestampMillis: Long,
    val logReturn: Double
)

object CorrelationEngine {

    private const val MIN_OVERLAP_POINTS = 8
    private const val MAX_MATRIX_ASSETS = 7

    val CORE_BENCHMARK_SYMBOLS = listOf(
        "EUR/USD", "GBP/USD", "USD/JPY", "XAU/USD",
        "BTC/USD", "ETH/USD", "SOL/USD",
        "SP500", "NDX", "DJI", "AAPL", "NVDA"
    )

    fun computeMatrix(
        quotes: Map<String, MarketQuote>,
        preset: CorrelationPreset = CorrelationPreset.CROSS_ASSET,
        lookbackBars: Int = 60,
        nowMillis: Long = System.currentTimeMillis()
    ): CorrelationMatrixSnapshot {
        val selectedQuotes = selectPresetQuotes(quotes, preset)
        if (selectedQuotes.size < 2) {
            return CorrelationMatrixSnapshot(
                preset = preset,
                lookbackBars = lookbackBars,
                assets = selectedQuotes.map { toAsset(it) },
                matrix = emptyList(),
                diversificationScore = 50,
                avgAbsCorrelation = 0.0,
                strongestPositive = null,
                strongestInverse = null,
                bestDiversifier = null,
                hasLiveData = false,
                statusNote = "Need at least 2 scanned assets in ${preset.label} to compute correlation.",
                updatedAtMillis = nowMillis
            )
        }

        val assets = selectedQuotes.map { toAsset(it) }
        val confirmedBySymbol = selectedQuotes.associate { q ->
            val (closed, _) = TechnicalIndicators.confirmedCandles(q.candles)
            q.symbol to closed
        }

        val n = assets.size
        val grid = Array(n) { Array<CorrelationCell?>(n) { null } }
        val offDiagonalPairs = mutableListOf<Triple<CorrelationAsset, CorrelationAsset, CorrelationCell>>()

        for (i in 0 until n) {
            for (j in i until n) {
                val a = assets[i]
                val b = assets[j]
                if (i == j) {
                    val diag = CorrelationCell(
                        rowSymbol = a.symbol,
                        colSymbol = b.symbol,
                        correlation = 1.0,
                        rSquared = 1.0,
                        sampleSize = confirmedBySymbol[a.symbol]?.size?.minus(1)?.coerceAtLeast(0) ?: 0,
                        beta = 1.0,
                        regime = CorrelationRegime.STRONG_POSITIVE,
                        isDiagonal = true
                    )
                    grid[i][j] = diag
                } else {
                    val candlesA = confirmedBySymbol[a.symbol].orEmpty()
                    val candlesB = confirmedBySymbol[b.symbol].orEmpty()
                    val cellAB = computePairCell(a.symbol, candlesA, b.symbol, candlesB, lookbackBars)
                    val cellBA = cellAB.copy(
                        rowSymbol = b.symbol,
                        colSymbol = a.symbol,
                        beta = computePairBeta(candlesB, candlesA, lookbackBars)
                    )
                    grid[i][j] = cellAB
                    grid[j][i] = cellBA
                    if (cellAB.correlation != null) {
                        offDiagonalPairs += Triple(a, b, cellAB)
                    }
                }
            }
        }

        val matrix = grid.map { row -> row.map { it!! } }

        val validCorrs = offDiagonalPairs.mapNotNull { it.third.correlation }
        val avgAbs = if (validCorrs.isNotEmpty()) validCorrs.map { abs(it) }.average() else 0.0
        val divScore = ((1.0 - avgAbs) * 100.0).roundToInt().coerceIn(0, 100)

        val strongestPos = offDiagonalPairs
            .filter { (it.third.correlation ?: 0.0) > 0.0 }
            .maxByOrNull { it.third.correlation ?: Double.NEGATIVE_INFINITY }
            ?.let { (a, b, cell) ->
                val r = cell.correlation!!
                CorrelationPairHighlight(
                    symbolA = a.symbol,
                    symbolB = b.symbol,
                    correlation = r,
                    sampleSize = cell.sampleSize,
                    insight = if (r >= 0.7) "High directional overlap — avoid doubling risk on both."
                    else "Moderate co-movement across ${cell.sampleSize} aligned bars."
                )
            }

        val strongestNeg = offDiagonalPairs
            .filter { (it.third.correlation ?: 0.0) < 0.0 }
            .minByOrNull { it.third.correlation ?: Double.POSITIVE_INFINITY }
            ?.let { (a, b, cell) ->
                val r = cell.correlation!!
                CorrelationPairHighlight(
                    symbolA = a.symbol,
                    symbolB = b.symbol,
                    correlation = r,
                    sampleSize = cell.sampleSize,
                    insight = if (r <= -0.5) "Strong inverse hedge relationship (${cell.sampleSize} bars)."
                    else "Mild negative offset across ${cell.sampleSize} aligned bars."
                )
            }

        val bestDiv = offDiagonalPairs
            .minByOrNull { abs(it.third.correlation ?: 1.0) }
            ?.let { (a, b, cell) ->
                val r = cell.correlation!!
                CorrelationPairHighlight(
                    symbolA = a.symbol,
                    symbolB = b.symbol,
                    correlation = r,
                    sampleSize = cell.sampleSize,
                    insight = "Lowest cross-asset coupling (r = ${formatR(r)}), strong diversifier."
                )
            }

        val statusNote = if (validCorrs.isEmpty()) {
            "Insufficient overlapping candle timestamps across selected assets."
        } else {
            "Pearson log-return correlation ($lookbackBars-bar window) • Avg |r| ${String.format(Locale.US, "%.2f", avgAbs)}"
        }

        return CorrelationMatrixSnapshot(
            preset = preset,
            lookbackBars = lookbackBars,
            assets = assets,
            matrix = matrix,
            diversificationScore = divScore,
            avgAbsCorrelation = avgAbs,
            strongestPositive = strongestPos,
            strongestInverse = strongestNeg,
            bestDiversifier = bestDiv,
            hasLiveData = validCorrs.isNotEmpty(),
            statusNote = statusNote,
            updatedAtMillis = nowMillis
        )
    }

    internal fun computePairCell(
        symbolA: String,
        candlesA: List<Candle>,
        symbolB: String,
        candlesB: List<Candle>,
        lookbackBars: Int
    ): CorrelationCell {
        val (alignedX, alignedY) = alignReturnSeries(candlesA, candlesB, lookbackBars)
        if (alignedX.size < MIN_OVERLAP_POINTS) {
            return CorrelationCell(
                rowSymbol = symbolA,
                colSymbol = symbolB,
                correlation = null,
                rSquared = null,
                sampleSize = alignedX.size,
                beta = null,
                regime = CorrelationRegime.INSUFFICIENT_DATA,
                isDiagonal = false
            )
        }

        val stats = pearsonAndBeta(alignedX, alignedY)
        val r = stats?.first
        val beta = stats?.second
        return CorrelationCell(
            rowSymbol = symbolA,
            colSymbol = symbolB,
            correlation = r,
            rSquared = r?.let { it * it },
            sampleSize = alignedX.size,
            beta = beta,
            regime = CorrelationRegime.fromR(r),
            isDiagonal = false
        )
    }

    private fun computePairBeta(
        candlesTarget: List<Candle>,
        candlesBenchmark: List<Candle>,
        lookbackBars: Int
    ): Double? {
        val (x, y) = alignReturnSeries(candlesTarget, candlesBenchmark, lookbackBars)
        if (x.size < MIN_OVERLAP_POINTS) return null
        return pearsonAndBeta(x, y)?.second
    }

    private fun alignReturnSeries(
        candlesA: List<Candle>,
        candlesB: List<Candle>,
        lookbackBars: Int
    ): Pair<List<Double>, List<Double>> {
        if (candlesA.size < 10 || candlesB.size < 10) return emptyList<Double>() to emptyList()

        val stepA = medianStepMillis(candlesA)
        val stepB = medianStepMillis(candlesB)
        val coarseStep = maxOf(stepA, stepB)
        val fineStep = minOf(stepA, stepB)

        // If one feed is daily (>= 12h) and the other is intraday (<= 2h), downsample the intraday series to daily closes
        val normA = if (coarseStep >= 12L * 3_600_000L && fineStep <= 2L * 3_600_000L && stepA < coarseStep / 2) {
            downsampleToDaily(candlesA)
        } else candlesA

        val normB = if (coarseStep >= 12L * 3_600_000L && fineStep <= 2L * 3_600_000L && stepB < coarseStep / 2) {
            downsampleToDaily(candlesB)
        } else candlesB

        val retA = toLogReturns(normA)
        val retB = toLogReturns(normB)
        if (retA.isEmpty() || retB.isEmpty()) return emptyList<Double>() to emptyList()

        val effectiveStep = maxOf(medianStepMillis(normA), medianStepMillis(normB)).coerceAtLeast(60_000L)
        val toleranceMs = (effectiveStep * 0.65).toLong().coerceAtLeast(60_000L)

        // Two-pointer sorted alignment by timestamp within toleranceMs
        val matched = ArrayList<Pair<Double, Double>>(minOf(retA.size, retB.size))
        var i = 0
        var j = 0
        while (i < retA.size && j < retB.size) {
            val pa = retA[i]
            val pb = retB[j]
            val diff = pa.timestampMillis - pb.timestampMillis
            when {
                abs(diff) <= toleranceMs -> {
                    matched += pa.logReturn to pb.logReturn
                    i++
                    j++
                }
                diff < 0 -> i++
                else -> j++
            }
        }

        // If feeds have completely disjoint calendar windows (e.g. cached historical vs live demo snapshot)
        // fall back only if no overlap was found AND both series have identical interval cadence
        val finalPairs = if (matched.size < MIN_OVERLAP_POINTS && abs(stepA - stepB) <= effectiveStep * 0.25) {
            // Check whether timestamps actually overlap at all; only align trailing bars if timestamps are within 7 days of each other
            val endDiff = abs(normA.last().timestampMillis - normB.last().timestampMillis)
            if (endDiff <= 7L * 86_400_000L) {
                val k = minOf(retA.size, retB.size, lookbackBars)
                val tailA = retA.takeLast(k)
                val tailB = retB.takeLast(k)
                tailA.indices.map { idx -> tailA[idx].logReturn to tailB[idx].logReturn }
            } else {
                matched
            }
        } else {
            matched
        }

        val trimmed = finalPairs.takeLast(lookbackBars.coerceAtLeast(10))
        return trimmed.map { it.first } to trimmed.map { it.second }
    }

    private fun toLogReturns(candles: List<Candle>): List<ReturnPoint> {
        if (candles.size < 2) return emptyList()
        val sorted = candles.sortedBy { it.timestampMillis }
        val out = ArrayList<ReturnPoint>(sorted.size - 1)
        for (i in 1 until sorted.size) {
            val prev = sorted[i - 1].close
            val curr = sorted[i].close
            if (prev > 0.0 && curr > 0.0) {
                out += ReturnPoint(
                    timestampMillis = sorted[i].timestampMillis,
                    logReturn = ln(curr / prev)
                )
            }
        }
        return out
    }

    private fun downsampleToDaily(candles: List<Candle>): List<Candle> {
        val dayMs = 86_400_000L
        return candles
            .sortedBy { it.timestampMillis }
            .groupBy { it.timestampMillis / dayMs }
            .toSortedMap()
            .values
            .map { group ->
                Candle(
                    timestampMillis = (group.first().timestampMillis / dayMs) * dayMs,
                    open = group.first().open,
                    high = group.maxOf { it.high },
                    low = group.minOf { it.low },
                    close = group.last().close,
                    volume = group.sumOf { it.volume },
                    closed = group.last().closed
                )
            }
    }

    private fun medianStepMillis(candles: List<Candle>): Long {
        if (candles.size < 3) return 1_800_000L
        val diffs = candles.zipWithNext { a, b -> b.timestampMillis - a.timestampMillis }
            .filter { it > 0L }
            .sorted()
        return if (diffs.isEmpty()) 1_800_000L else diffs[diffs.size / 2]
    }

    internal fun pearsonAndBeta(x: List<Double>, y: List<Double>): Pair<Double, Double>? {
        val n = minOf(x.size, y.size)
        if (n < 2) return null
        val meanX = x.take(n).average()
        val meanY = y.take(n).average()
        var sumXY = 0.0
        var sumXX = 0.0
        var sumYY = 0.0
        for (i in 0 until n) {
            val dx = x[i] - meanX
            val dy = y[i] - meanY
            sumXY += dx * dy
            sumXX += dx * dx
            sumYY += dy * dy
        }
        if (sumXX <= 1e-18 || sumYY <= 1e-18) return null
        val r = (sumXY / sqrt(sumXX * sumYY)).coerceIn(-1.0, 1.0)
        val beta = sumXY / sumXX // covariance(x,y) / var(x) -> sensitivity of y per unit x, or for cell(A,B): A wrt B
        val betaTargetOnBenchmark = sumXY / sumYY
        return r to betaTargetOnBenchmark
    }

    private fun selectPresetQuotes(
        quotes: Map<String, MarketQuote>,
        preset: CorrelationPreset
    ): List<MarketQuote> {
        val valid = quotes.values.filter { it.candles.size >= 12 }
        if (valid.isEmpty()) return emptyList()

        val orderedPriority = when (preset) {
            CorrelationPreset.CROSS_ASSET -> listOf(
                "EUR/USD", "USD/JPY", "XAU/USD",
                "BTC/USD", "ETH/USD",
                "SP500", "NDX", "DJI", "AAPL", "NVDA"
            )
            CorrelationPreset.FX_VS_INDICES -> listOf(
                "EUR/USD", "GBP/USD", "USD/JPY", "XAU/USD",
                "SP500", "NDX", "DJI", "AAPL"
            )
            CorrelationPreset.CRYPTO_VS_INDICES -> listOf(
                "BTC/USD", "ETH/USD", "SOL/USD", "XRP/USD",
                "SP500", "NDX", "DJI", "NVDA"
            )
            CorrelationPreset.FOREX_MAJORS -> listOf(
                "EUR/USD", "GBP/USD", "USD/JPY", "USD/CHF",
                "AUD/USD", "USD/CAD", "XAU/USD", "XAG/USD"
            )
        }

        val bySymbol = valid.associateBy { it.symbol.uppercase() }
        val picked = LinkedHashMap<String, MarketQuote>()

        if (preset == CorrelationPreset.CROSS_ASSET) {
            // Ensure balanced representation across Forex, Crypto, and Stock Indices/Equities first
            val fx = valid.filter { it.category == MarketCategory.FOREX }
                .sortedBy { orderedPriority.indexOf(it.symbol.uppercase()).let { idx -> if (idx >= 0) idx else 999 } }
                .take(2)
            val crypto = valid.filter { it.category == MarketCategory.CRYPTO }
                .sortedBy { orderedPriority.indexOf(it.symbol.uppercase()).let { idx -> if (idx >= 0) idx else 999 } }
                .take(2)
            val stocks = valid.filter { it.category == MarketCategory.STOCK }
                .sortedWith(
                    compareByDescending<MarketQuote> { it.exchange.contains("INDEX", ignoreCase = true) || it.symbol in setOf("SP500", "NDX", "DJI") }
                        .thenBy { orderedPriority.indexOf(it.symbol.uppercase()).let { idx -> if (idx >= 0) idx else 999 } }
                )
                .take(3)
            (fx + crypto + stocks).forEach { picked[it.symbol] = it }
        }

        for (sym in orderedPriority) {
            if (picked.size >= MAX_MATRIX_ASSETS) break
            val match = bySymbol[sym.uppercase()]
            if (match != null) {
                picked[match.symbol] = match
            }
        }

        if (picked.size < MAX_MATRIX_ASSETS) {
            val categoryAllowed = when (preset) {
                CorrelationPreset.CROSS_ASSET -> setOf(MarketCategory.FOREX, MarketCategory.CRYPTO, MarketCategory.STOCK)
                CorrelationPreset.FX_VS_INDICES -> setOf(MarketCategory.FOREX, MarketCategory.STOCK)
                CorrelationPreset.CRYPTO_VS_INDICES -> setOf(MarketCategory.CRYPTO, MarketCategory.STOCK)
                CorrelationPreset.FOREX_MAJORS -> setOf(MarketCategory.FOREX)
            }
            for (q in valid) {
                if (picked.size >= MAX_MATRIX_ASSETS) break
                if (q.category in categoryAllowed && q.symbol !in picked) {
                    picked[q.symbol] = q
                }
            }
        }

        return picked.values.toList()
    }

    private fun toAsset(quote: MarketQuote): CorrelationAsset {
        val isIdx = quote.exchange.contains("INDEX", ignoreCase = true) ||
            quote.symbol.uppercase() in setOf("SP500", "NDX", "DJI", "SPX", "US500")
        val short = when (quote.symbol.uppercase()) {
            "EUR/USD" -> "EURUSD"
            "GBP/USD" -> "GBPUSD"
            "USD/JPY" -> "USDJPY"
            "USD/CHF" -> "USDCHF"
            "AUD/USD" -> "AUDUSD"
            "NZD/USD" -> "NZDUSD"
            "USD/CAD" -> "USDCAD"
            "EUR/JPY" -> "EURJPY"
            "GBP/JPY" -> "GBPJPY"
            "XAU/USD" -> "GOLD"
            "XAG/USD" -> "SILVER"
            "BTC/USD" -> "BTC"
            "ETH/USD" -> "ETH"
            "BNB/USD" -> "BNB"
            "SOL/USD" -> "SOL"
            "XRP/USD" -> "XRP"
            "DOGE/USD" -> "DOGE"
            "ADA/USD" -> "ADA"
            "AVAX/USD" -> "AVAX"
            "LINK/USD" -> "LINK"
            "LTC/USD" -> "LTC"
            else -> quote.symbol.take(6)
        }
        return CorrelationAsset(
            symbol = quote.symbol,
            shortLabel = short,
            category = quote.category,
            isIndex = isIdx,
            candleCount = quote.candles.size
        )
    }

    fun formatR(r: Double?): String =
        if (r == null) "--" else String.format(Locale.US, "%+.2f", r)
}
