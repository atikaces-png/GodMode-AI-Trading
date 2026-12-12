package com.example.ai

import android.graphics.Bitmap
import android.util.Log
import com.example.engine.DetectedPattern
import com.example.engine.JournalAnalyticsReport
import com.example.engine.PatternScannerSnapshot
import com.example.model.FundamentalIntelligenceSnapshot
import com.example.model.MarketQuote
import com.example.model.NewsEventItem
import com.example.model.PerformanceMetrics
import com.example.model.SignalEvaluation
import com.example.model.TradeJournalEntry
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import java.util.Locale

private const val TAG = "GeminiTradingAdvisor"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_PHRASES = listOf(
    "unavailable", "overloaded", "high demand", "resource exhausted",
    "resource_exhausted", "quota", "rate limit", "too many requests", "deadline exceeded"
)

sealed interface AiStreamState {
    data object Loading : AiStreamState
    data class Streaming(val text: String) : AiStreamState
    data class Success(val text: String) : AiStreamState
    data class Error(val message: String) : AiStreamState
}

data class AiMarketBrief(
    val regimeSummary: String,
    val dominantBias: String,
    val keyRiskFactors: List<String>,
    val actionableGuidance: String
)

data class AiJournalEntryReview(
    val setupGrade: String,
    val critique: String
)

data class AiPatternAudit(
    val structuralVerdict: String,
    val confluenceScore: Int,
    val summary: String,
    val triggerAndInvalidation: String,
    val crossMarketContext: String
)

class GeminiTradingAdvisor {

    private val analystSystemInstruction = content {
        text(
            "You are an institutional quantitative trading analyst for GODMODE AI. " +
                "STRICT GUARDRAIL: Never invent market prices, indicator readings, win rates, or historical results. " +
                "Only interpret the exact deterministic numbers provided in the prompt. " +
                "Prioritize risk-adjusted capital preservation, acknowledge conflicting signals, and never promise guaranteed profits."
        )
    }

    private fun createTextModel(modelName: String, level: ThinkingLevel): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = modelName,
            systemInstruction = analystSystemInstruction,
            generationConfig = generationConfig {
                maxOutputTokens = 2048
                thinkingConfig = thinkingConfig {
                    thinkingLevel = level
                }
            }
        )

    private val primaryTextModel by lazy {
        createTextModel("gemini-4-hydrogen", ThinkingLevel.LOW)
    }

    private val fallbackTextModel by lazy {
        createTextModel("gemini-3.5-flash-lite", ThinkingLevel.MINIMAL)
    }

    private val marketBriefSchema = Schema.obj(
        properties = mapOf(
            "regimeSummary" to Schema.string("Concise 2-sentence macro and technical market regime overview based strictly on supplied quotes and headlines."),
            "dominantBias" to Schema.enumeration(listOf("RISK_ON_BULLISH", "RISK_OFF_BEARISH", "MIXED_RANGE", "HIGH_EVENT_CAUTION"), "Overall regime bias"),
            "keyRiskFactors" to Schema.array(Schema.string(), "2 to 4 concrete risk factors from indicators or verified news"),
            "actionableGuidance" to Schema.string("Disciplined trading posture and confirmation criteria without guaranteeing profits.")
        )
    )

    private fun createBriefModel(modelName: String, level: ThinkingLevel): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = modelName,
            systemInstruction = analystSystemInstruction,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = marketBriefSchema
                maxOutputTokens = 4096
                thinkingConfig = thinkingConfig {
                    thinkingLevel = level
                }
            }
        )

    private val primaryBriefModel by lazy {
        createBriefModel("gemini-4-hydrogen", ThinkingLevel.LOW)
    }

    private val fallbackBriefModel by lazy {
        createBriefModel("gemini-3.5-flash-lite", ThinkingLevel.MINIMAL)
    }

    private val journalReviewSchema = Schema.obj(
        properties = mapOf(
            "setupGrade" to Schema.enumeration(listOf("A+", "A", "B", "C", "D"), "Execution and discipline grade"),
            "critique" to Schema.string("Concise 3-part post-trade critique covering execution/screenshot structure, risk-reward adherence, and psychological discipline.")
        )
    )

    private fun createJournalReviewModel(modelName: String, level: ThinkingLevel): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = modelName,
            systemInstruction = analystSystemInstruction,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = journalReviewSchema
                maxOutputTokens = 4096
                thinkingConfig = thinkingConfig {
                    thinkingLevel = level
                }
            }
        )

    private val primaryJournalModel by lazy {
        createJournalReviewModel("gemini-4-hydrogen", ThinkingLevel.LOW)
    }

    private val fallbackJournalModel by lazy {
        createJournalReviewModel("gemini-3.5-flash-lite", ThinkingLevel.MINIMAL)
    }

    private val patternAuditSchema = Schema.obj(
        properties = mapOf(
            "structuralVerdict" to Schema.enumeration(
                listOf("HIGH_CONVICTION", "MODERATE_CONFIRMATION", "EARLY_SPECULATIVE", "CONFLICTED_WAIT"),
                "Validation verdict on the detected chart pattern"
            ),
            "confluenceScore" to Schema.integer("Adjusted AI structural conviction score from 40 to 98"),
            "summary" to Schema.string("2-sentence assessment of the harmonic Fibonacci ratios, Elliott wave structure, or breakout volume quality."),
            "triggerAndInvalidation" to Schema.string("Exact confirmation trigger level, invalidation level, and risk management note."),
            "crossMarketContext" to Schema.string("Brief note on how this setup aligns with the broader scanned market patterns.")
        )
    )

    private fun createPatternModel(modelName: String, level: ThinkingLevel): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = modelName,
            systemInstruction = analystSystemInstruction,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = patternAuditSchema
                maxOutputTokens = 4096
                thinkingConfig = thinkingConfig {
                    thinkingLevel = level
                }
            }
        )

    private val primaryPatternModel by lazy {
        createPatternModel("gemini-4-hydrogen", ThinkingLevel.LOW)
    }

    private val fallbackPatternModel by lazy {
        createPatternModel("gemini-3.5-flash-lite", ThinkingLevel.MINIMAL)
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) return true
        if (e is ServerException) {
            val msg = e.message.orEmpty().lowercase()
            if ("app check" in msg || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(msg)) return false
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(msg) ||
                TRANSIENT_PHRASES.any { it in msg }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        primary: GenerativeModel = primaryTextModel,
        fallback: GenerativeModel = fallbackTextModel,
        block: suspend (GenerativeModel) -> T
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primary) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out; failing over to gemini-3.5-flash-lite", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) throw e
            Log.w(TAG, "Primary model transient error; failing over", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallback) }
    }

    fun streamSignalInterpretation(evaluation: SignalEvaluation, quote: MarketQuote): Flow<AiStreamState> = flow {
        emit(AiStreamState.Loading)
        val snap = evaluation.indicatorSnapshot
        val prompt = buildString {
            appendLine("Analyze this deterministic trading setup. Use ONLY the provided data:")
            appendLine("Instrument: ${evaluation.symbol} (${evaluation.category.label}) | Provider: ${quote.providerName} | DemoData=${quote.demoData}")
            appendLine("Verdict: ${evaluation.verdict} | Timeframe: ${evaluation.timeframe.code} | Calibrated Confidence: ${evaluation.confidenceScore}/100")
            appendLine("Entry: ${fmt(evaluation.entryPrice)} | SL: ${fmt(evaluation.stopLoss)} | TP1: ${fmt(evaluation.takeProfit1)} | TP2: ${fmt(evaluation.takeProfit2)} | TP3: ${fmt(evaluation.takeProfit3)}")
            appendLine("Indicators: RSI(14)=${fmt(snap.rsi14)}, ADX(14)=${fmt(snap.adx14)}, MACD_Hist=${fmt(snap.macdHistogram)}, ATR(14)=${fmt(snap.atr14)}, VWAP=${fmt(snap.vwap)}, VolRatio=${fmt(snap.volumeRatio)}x")
            appendLine("Price Action: ${snap.priceActionPatterns.joinToString(", ").ifBlank { "None" }}")
            appendLine("MTF Alignment: ${evaluation.timeframeAlignment.entries.joinToString { "${it.key}:${it.value}" }}")
            appendLine("Strategies Agreed: ${evaluation.strategiesAgreed.joinToString(", ").ifBlank { "None" }}")
            appendLine("Strategies Conflicted: ${evaluation.strategiesConflicted.joinToString(", ").ifBlank { "None" }}")
            appendLine("Provide a concise 3-bullet institutional breakdown: (1) Structure & Multi-Timeframe Context, (2) Key Invalidation / Risk Triggers, (3) Execution Discipline.")
        }

        try {
            val buffer = StringBuilder()
            val fullText = runWithFallback { model ->
                buffer.clear()
                model.generateContentStream(prompt).collect { chunk ->
                    val delta = chunk.text
                    if (!delta.isNullOrEmpty()) {
                        buffer.append(delta)
                        emit(AiStreamState.Streaming(buffer.toString()))
                    }
                }
                buffer.toString()
            }
            if (fullText.isNotBlank()) {
                emit(AiStreamState.Success(fullText))
            } else {
                emit(AiStreamState.Error("Gemini returned an empty interpretation."))
            }
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Signal interpretation timed out", e)
            emit(AiStreamState.Error("AI analysis timed out. Please retry."))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Signal interpretation failed", e)
            emit(AiStreamState.Error(e.localizedMessage ?: "Firebase AI request failed."))
        }
    }

    suspend fun generateMarketBrief(
        quotes: List<MarketQuote>,
        news: List<NewsEventItem>,
        fundamentalSnapshot: FundamentalIntelligenceSnapshot? = null
    ): Result<AiMarketBrief> {
        val prompt = buildString {
            appendLine("Synthesize a structured market & fundamental intelligence brief from these deterministic snapshots and ForexFactory macro events:")
            if (fundamentalSnapshot != null) {
                appendLine("Fundamental Intelligence (${fundamentalSnapshot.lastParsedSource}):")
                appendLine("- Focus Symbol: ${fundamentalSnapshot.selectedSymbol} | Bias: ${fundamentalSnapshot.selectedSymbolBias} | Active ±4h High-Impact Risk: ${fundamentalSnapshot.activeRiskWindow}")
                appendLine("- Summary: ${fundamentalSnapshot.activeWindowSummary}")
                if (fundamentalSnapshot.currencyImpacts.isNotEmpty()) {
                    appendLine("- Currency Macro Exposure: " + fundamentalSnapshot.currencyImpacts.joinToString { "${it.currency}:${it.netBias}(H=${it.highCount},M=${it.mediumCount})" })
                }
            }
            appendLine("Quotes:")
            quotes.take(10).forEach { q ->
                appendLine("- ${q.symbol}: price=${fmt(q.price)}, chg24h=${fmt(q.change24hPct)}%, provider=${q.providerName}, demo=${q.demoData}")
            }
            appendLine("News & ForexFactory Calendar:")
            news.take(10).forEach { n ->
                val metrics = listOfNotNull(
                    n.country.takeIf { it.isNotBlank() },
                    n.actual.takeIf { it.isNotBlank() }?.let { "Actual=$it" },
                    n.forecast.takeIf { it.isNotBlank() }?.let { "Forecast=$it" },
                    n.previous.takeIf { it.isNotBlank() }?.let { "Prev=$it" }
                ).joinToString(", ")
                val metricStr = if (metrics.isNotBlank()) " ($metrics)" else ""
                appendLine("- [${n.source} | ${n.riskLevel.label} | ${n.impactBias}] ${n.headline}$metricStr")
            }
        }
        return try {
            val jsonStr = runWithFallback(primaryBriefModel, fallbackBriefModel) { model ->
                val sb = StringBuilder()
                model.generateContentStream(prompt).collect { chunk ->
                    sb.append(chunk.text.orEmpty())
                }
                sb.toString()
            }
            if (jsonStr.isBlank()) return Result.failure(IllegalStateException("Empty AI response"))
            val obj = JSONObject(jsonStr)
            val risksArr = obj.optJSONArray("keyRiskFactors")
            val risks = if (risksArr != null) {
                (0 until risksArr.length()).map { risksArr.getString(it) }
            } else emptyList()

            Result.success(
                AiMarketBrief(
                    regimeSummary = obj.optString("regimeSummary"),
                    dominantBias = obj.optString("dominantBias", "MIXED_RANGE"),
                    keyRiskFactors = risks,
                    actionableGuidance = obj.optString("actionableGuidance")
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Market brief failed", e)
            Result.failure(e)
        }
    }

    suspend fun generatePerformanceReview(metrics: PerformanceMetrics): Result<String> {
        val prompt = buildString {
            appendLine("Review these deterministic trading performance metrics without inventing any numbers:")
            appendLine("Total Signals=${metrics.totalSignals}, Wins=${metrics.winningSignals}, Losses=${metrics.losingSignals}, Open=${metrics.openSignals}, Expired=${metrics.expiredSignals}")
            appendLine("WinRate=${fmt(metrics.winRatePct)}%, ProfitFactor=${fmt(metrics.profitFactor)}, AvgR=${fmt(metrics.avgRiskReward)}, MaxDD=${fmt(metrics.maxDrawdownPct)}%, Expectancy=${fmt(metrics.expectancyPct)}%")
            appendLine("By Strategy: ${metrics.byStrategy.joinToString { "${it.strategyName}: ${fmt(it.winRatePct)}% WR / PF ${fmt(it.profitFactor)}" }}")
            appendLine("Identify underperforming areas, drawdown risk, and concrete calibration suggestions in 3 short sentences.")
        }
        return try {
            val text = runWithFallback { model ->
                val sb = StringBuilder()
                model.generateContentStream(prompt).collect { chunk ->
                    sb.append(chunk.text.orEmpty())
                }
                sb.toString()
            }
            if (text.isBlank()) Result.failure(IllegalStateException("Empty AI review")) else Result.success(text)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Performance review failed", e)
            Result.failure(e)
        }
    }

    suspend fun reviewJournalEntry(
        entry: TradeJournalEntry,
        screenshotBitmap: Bitmap? = null
    ): Result<AiJournalEntryReview> {
        val promptContent = content {
            if (screenshotBitmap != null) {
                image(screenshotBitmap)
            }
            text(
                buildString {
                    appendLine("Audit this executed trade journal entry without inventing prices or metrics:")
                    appendLine("Symbol: ${entry.symbol} (${entry.category}) | Direction: ${entry.direction} | Timeframe: ${entry.timeframe}")
                    appendLine("Entry=${fmt(entry.entryPrice)}, Exit=${entry.exitPrice?.let { fmt(it) } ?: "OPEN"}, SL=${fmt(entry.stopLoss)}, TP=${fmt(entry.takeProfit)}")
                    appendLine("Outcome: ${entry.outcome} | Realized P&L=${String.format(Locale.US, "%+.2f%%", entry.realizedPnlPct)} | Achieved R=${String.format(Locale.US, "%+.2fR", entry.achievedR)} | MFE=${String.format(Locale.US, "%.2f%%", entry.mfePct)} | MAE=${String.format(Locale.US, "%.2f%%", entry.maePct)}")
                    appendLine("Trader Mindset: ${entry.emotion.label} | Discipline Score: ${entry.disciplineScore}/100 | Psychology Tags: ${entry.psychologyTags.joinToString(", ").ifBlank { "None" }}")
                    appendLine("Trader Notes: ${entry.notes.ifBlank { "None" }}")
                    if (screenshotBitmap != null) {
                        appendLine("An execution chart screenshot is attached above. Reference the visual price structure alongside SL/TP placement.")
                    }
                    appendLine("Assign an honest execution grade (A+, A, B, C, or D) and a crisp, actionable 3-sentence critique covering technical execution, R:R management, and mindset control.")
                }
            )
        }
        return try {
            val jsonStr = runWithFallback(primaryJournalModel, fallbackJournalModel) { model ->
                val sb = StringBuilder()
                model.generateContentStream(promptContent).collect { chunk ->
                    sb.append(chunk.text.orEmpty())
                }
                sb.toString()
            }
            if (jsonStr.isBlank()) return Result.failure(IllegalStateException("Empty AI journal critique"))
            val obj = JSONObject(jsonStr)
            val grade = obj.optString("setupGrade", "B")
                .takeIf { it in listOf("A+", "A", "B", "C", "D") } ?: "B"
            val critique = obj.optString("critique").ifBlank {
                return Result.failure(IllegalStateException("Missing critique text in AI response"))
            }
            Result.success(AiJournalEntryReview(setupGrade = grade, critique = critique.take(2400)))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Journal entry AI review failed", e)
            Result.failure(e)
        }
    }

    suspend fun generateJournalCohortReview(
        report: JournalAnalyticsReport,
        recentEntries: List<TradeJournalEntry>
    ): Result<String> {
        val prompt = buildString {
            appendLine("Perform a deterministic behavioral & post-trade psychology audit from this trader's journal:")
            appendLine("Total Logged=${report.totalEntries} (Wins=${report.wins}, Losses=${report.losses}, Open=${report.openCount}) | WinRate=${String.format(Locale.US, "%.1f%%", report.winRatePct)} | ProfitFactor=${String.format(Locale.US, "%.2f", report.profitFactor)} | Expectancy=${String.format(Locale.US, "%+.2fR", report.expectancyR)} | AvgDiscipline=${String.format(Locale.US, "%.0f/100", report.avgDisciplineScore)}")
            appendLine("Positive Mindset WR=${String.format(Locale.US, "%.1f%%", report.positiveMindsetWinRatePct)} vs Tilted Mindset WR=${String.format(Locale.US, "%.1f%%", report.tiltedMindsetWinRatePct)}")
            if (report.byEmotion.isNotEmpty()) {
                appendLine("By Emotion: " + report.byEmotion.joinToString { "${it.label}: ${it.tradesCount}t, ${String.format(Locale.US, "%.0f%%", it.winRatePct)} WR, Avg ${String.format(Locale.US, "%+.2fR", it.avgR)}" })
            }
            if (report.byPsychologyTag.isNotEmpty()) {
                appendLine("By Psychology Tag: " + report.byPsychologyTag.take(8).joinToString { "${it.label}: ${it.tradesCount}t, Avg ${String.format(Locale.US, "%+.2fR", it.avgR)}" })
            }
            recentEntries.take(6).forEach { e ->
                appendLine("- ${e.symbol} ${e.direction} ${e.outcome} (${String.format(Locale.US, "%+.2fR", e.achievedR)}) | ${e.emotion.label} | Tags=${e.psychologyTags.joinToString(",")}")
            }
            appendLine("Give 3 focused recommendations: (1) Strongest behavioral edge to repeat, (2) Primary psychological leak costing expectancy, (3) Concrete pre-trade checklist rule for the next 10 trades.")
        }
        return try {
            val text = runWithFallback { model ->
                val sb = StringBuilder()
                model.generateContentStream(prompt).collect { chunk ->
                    sb.append(chunk.text.orEmpty())
                }
                sb.toString()
            }
            if (text.isBlank()) Result.failure(IllegalStateException("Empty AI behavioral audit")) else Result.success(text)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Journal cohort AI review failed", e)
            Result.failure(e)
        }
    }

    suspend fun analyzePatternStructure(
        pattern: DetectedPattern,
        snapshot: PatternScannerSnapshot,
        chartBitmap: Bitmap? = null
    ): Result<AiPatternAudit> {
        val promptContent = content {
            if (chartBitmap != null) {
                image(chartBitmap)
            }
            text(
                buildString {
                    appendLine("Audit this real-time algorithmically detected chart pattern using ONLY the exact telemetry below:")
                    appendLine("Symbol: ${pattern.symbol} (${pattern.category.label}) | Timeframe: ${pattern.timeframe.code}")
                    appendLine("Pattern Family: ${pattern.family.label} | Name: ${pattern.name} | Direction: ${pattern.direction.name} | Stage: ${pattern.stage.label}")
                    appendLine("Deterministic Score: ${pattern.confidenceScore}/100 | Ratios/Metrics: ${pattern.ratiosSummary}")
                    appendLine("Current Price=${fmt(pattern.currentPrice)} | Key Level=${fmt(pattern.keyLevelPrice)} | Invalidation=${fmt(pattern.invalidationPrice)} | Target1=${fmt(pattern.targetPrice1)} | Target2=${fmt(pattern.targetPrice2)}")
                    appendLine("Volume Ratio=${String.format(Locale.US, "%.2fx", pattern.volumeRatio)} | Est R:R=${String.format(Locale.US, "%.2f", pattern.riskRewardRatio)}")
                    appendLine("Pivots: " + pattern.points.joinToString(" -> ") { "${it.label}@${fmt(it.price)}" })
                    appendLine("Cross-Market Scan State: ${snapshot.patterns.size} patterns across ${snapshot.totalScannedAssets} assets (Bullish=${snapshot.bullishCount}, Bearish=${snapshot.bearishCount}, Harmonics=${snapshot.harmonicCount}, Elliott=${snapshot.elliottCount}, Breakouts=${snapshot.breakoutCount})")
                    if (chartBitmap != null) {
                        appendLine("The annotated candlestick chart with overlaid pattern geometry is attached above. Check symmetry, wick rejection/breakout follow-through, and trap risks.")
                    }
                    appendLine("Return structured validation verdict, adjusted conviction score (40-98), technical summary, exact trigger/invalidation plan, and cross-market context.")
                }
            )
        }
        return try {
            val jsonStr = runWithFallback(primaryPatternModel, fallbackPatternModel) { model ->
                val sb = StringBuilder()
                model.generateContentStream(promptContent).collect { chunk ->
                    sb.append(chunk.text.orEmpty())
                }
                sb.toString()
            }
            if (jsonStr.isBlank()) return Result.failure(IllegalStateException("Empty AI pattern audit"))
            val obj = JSONObject(jsonStr)
            Result.success(
                AiPatternAudit(
                    structuralVerdict = obj.optString("structuralVerdict", "MODERATE_CONFIRMATION"),
                    confluenceScore = obj.optInt("confluenceScore", pattern.confidenceScore).coerceIn(40, 98),
                    summary = obj.optString("summary").ifBlank { pattern.description },
                    triggerAndInvalidation = obj.optString("triggerAndInvalidation"),
                    crossMarketContext = obj.optString("crossMarketContext")
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Pattern AI structure audit failed", e)
            Result.failure(e)
        }
    }

    private fun fmt(v: Double): String = String.format(Locale.US, "%.4f", v)
}
