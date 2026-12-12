package com.example.scanner

import android.content.Context
import android.util.Log
import com.example.data.firebase.GodmodeRepository
import com.example.data.market.MarketCatalog
import com.example.data.market.MarketDataService
import com.example.data.market.ProviderSecretsStore
import com.example.engine.CustomRuleEngine
import com.example.engine.ExecutionSnapshotGenerator
import com.example.engine.OutcomeTracker
import com.example.engine.RiskEngine
import com.example.engine.SignalEngine
import com.example.engine.TradeJournalEngine
import com.example.model.Candle
import com.example.model.EventRiskLevel
import com.example.model.MarketQuote
import com.example.model.NotificationType
import com.example.model.ScanLog
import com.example.model.ScanStatus
import com.example.model.ScanType
import com.example.model.SignalEvaluation
import com.example.model.SignalStatus
import com.example.model.Timeframe
import com.example.model.TradingSignal
import kotlinx.coroutines.CancellationException
import java.util.Locale

data class MarketScanCycleReport(
    val quotes: Map<String, MarketQuote>,
    val evaluations: Map<String, SignalEvaluation>,
    val newSignalsCount: Int,
    val outcomesUpdatedCount: Int,
    val scannedCount: Int,
    val status: ScanStatus,
    val providerSummary: String,
    val errorMessage: String?
)

class MarketScannerRunner(
    private val context: Context,
    private val repository: GodmodeRepository,
    private val marketDataService: MarketDataService,
    private val secretsStore: ProviderSecretsStore
) {

    suspend fun runFullScan(
        userId: String,
        scanType: ScanType,
        primaryTimeframe: Timeframe = Timeframe.M30,
        scanIntervalMinutes: Long = 30L
    ): MarketScanCycleReport {
        val startMs = System.currentTimeMillis()
        val quotes = mutableMapOf<String, MarketQuote>()
        val evaluations = mutableMapOf<String, SignalEvaluation>()
        val providersUsed = linkedSetOf<String>()
        var newSignalsCount = 0
        var outcomesUpdated = 0
        var failures = 0

        val instruments = repository.getEnabledInstrumentsOnce(userId)
            .ifEmpty { MarketCatalog.defaultInstruments(userId) }
            .filter { it.enabled }

        val existingSignals = repository.getRecentSignalsOnce(userId)
        val userProfile = repository.getProfileOnce(userId) ?: com.example.model.UserProfile(userId = userId)
        val recentNotifications = repository.getRecentNotificationsOnce(userId)
        val customRules = repository.getEnabledCustomRulesOnce(userId)
        val resolvedHistory = existingSignals.filter {
            it.signalStatus != SignalStatus.OPEN && it.signalStatus != SignalStatus.CANCELLED
        }

        val newsList = marketDataService.fetchLiveNews().getOrElse { emptyList() }

        // 1. Fetch primary & higher timeframe candles and evaluate every enabled instrument
        for (inst in instruments) {
            try {
                val primaryRes = marketDataService.fetchCandlesAndQuote(inst, primaryTimeframe, 200)
                val primaryQuote = primaryRes.getOrNull()
                if (primaryQuote == null) {
                    failures++
                    continue
                }
                quotes[inst.symbol] = primaryQuote
                providersUsed += primaryQuote.providerName

                val tfMap = mutableMapOf<Timeframe, List<Candle>>(
                    primaryTimeframe to primaryQuote.candles
                )
                // Fetch 1H & 4H context for higher-timeframe confirmation (or derive if daily fallback)
                for (htf in listOf(Timeframe.H1, Timeframe.H4, Timeframe.D1)) {
                    if (htf == primaryTimeframe) continue
                    val htfCandles = marketDataService.fetchCandlesAndQuote(inst, htf, 120).getOrNull()?.candles
                    if (htfCandles != null && htfCandles.size >= 20) {
                        tfMap[htf] = htfCandles
                    }
                }

                val hasNewsRisk = newsList.any { news ->
                    val withinWindow = if (news.source == "ForexFactory") {
                        kotlin.math.abs(news.publishedAtMillis - startMs) <= 4L * 3600L * 1000L
                    } else true
                    news.riskLevel == EventRiskLevel.HIGH && withinWindow &&
                        (news.relatedInstruments.contains(inst.symbol) || news.relatedInstruments.contains("MACRO"))
                }

                val eval = SignalEngine.evaluateInstrument(
                    symbol = inst.symbol,
                    assetName = inst.name,
                    category = inst.marketCategory,
                    primaryTimeframe = primaryTimeframe,
                    timeframeCandles = tfMap,
                    historicalResolvedSignals = resolvedHistory,
                    hasHighEventNewsRisk = hasNewsRisk
                ) ?: continue

                evaluations[inst.symbol] = eval

                // Check customizable ATR / Bollinger Band volatility expansion alerts across enabled markets
                val volDecision = com.example.engine.AlertPolicyEngine.evaluateVolatilityAlert(
                    symbol = inst.symbol,
                    category = inst.marketCategory,
                    snapshot = eval.indicatorSnapshot,
                    profile = userProfile
                )
                val volEvent = volDecision.event
                if (volDecision.shouldNotifyInApp && volEvent != null) {
                    val recentlyAlerted = recentNotifications.any { n ->
                        n.type == NotificationType.VOLATILITY_ALERT.name &&
                            n.symbol.equals(inst.symbol, ignoreCase = true) &&
                            (startMs - (n.createdAt?.toDate()?.time ?: 0L)) < 60L * 60_000L
                    }
                    if (!recentlyAlerted) {
                        val title = "${inst.symbol} Volatility Spike Alert"
                        repository.addNotification(
                            userId = userId,
                            title = title,
                            message = volEvent.summary,
                            type = NotificationType.VOLATILITY_ALERT,
                            symbol = inst.symbol
                        )
                        if (volDecision.shouldPushNotification) {
                            NotificationHelper.postVolatilitySpikeAlert(
                                context = context,
                                title = title,
                                body = volEvent.summary,
                                category = inst.marketCategory
                            )
                        }
                        if (volDecision.shouldPlayAudio) {
                            AudioAlertPlayer.playAlert(userProfile, isVolatility = true)
                        }
                    }
                }

                // Evaluate user-built drag-and-drop Custom Indicator Scanner Rules
                for (rule in customRules) {
                    val ruleMatch = CustomRuleEngine.evaluateStoredRule(
                        rule = rule,
                        symbol = inst.symbol,
                        category = inst.marketCategory,
                        price = primaryQuote.price,
                        snapshot = eval.indicatorSnapshot
                    ) ?: continue

                    val sameSymbolCooldown = rule.lastTriggeredSymbol.equals(inst.symbol, ignoreCase = true) &&
                        rule.lastTriggeredAtMillis != null &&
                        (startMs - rule.lastTriggeredAtMillis) < 60L * 60_000L
                    val notifCooldown = recentNotifications.any { n ->
                        n.type == NotificationType.CUSTOM_RULE_ALERT.name &&
                            n.symbol.equals(inst.symbol, ignoreCase = true) &&
                            n.title.contains(rule.name, ignoreCase = true) &&
                            (startMs - (n.createdAt?.toDate()?.time ?: 0L)) < 60L * 60_000L
                    }
                    if (!sameSymbolCooldown && !notifCooldown) {
                        val ruleTitle = "${inst.symbol} • ${rule.name}"
                        repository.addNotification(
                            userId = userId,
                            title = ruleTitle,
                            message = ruleMatch.summary,
                            type = NotificationType.CUSTOM_RULE_ALERT,
                            symbol = inst.symbol
                        )
                        if (rule.pushAlert) {
                            NotificationHelper.postCustomRuleAlert(
                                context = context,
                                title = ruleTitle,
                                body = ruleMatch.summary,
                                category = inst.marketCategory
                            )
                        }
                        if (rule.audioAlert) {
                            AudioAlertPlayer.playAlert(userProfile, isVolatility = false)
                        }
                        repository.recordCustomRuleTrigger(userId, rule, inst.symbol, startMs)
                    }
                }

                // Generate actionable signal if qualified and not a duplicate
                if (eval.actionable && !SignalEngine.isDuplicateSignal(eval, existingSignals, startMs)) {
                    val sigCode = "GM_${inst.symbol.replace("/", "")}_${primaryTimeframe.code}_${startMs / 1000}"
                    val signal = TradingSignal(
                        id = sigCode,
                        userId = userId,
                        signalCode = sigCode,
                        symbol = eval.symbol,
                        assetName = eval.assetName,
                        category = eval.category.name,
                        direction = eval.verdict,
                        timeframe = eval.timeframe.code,
                        entryPrice = eval.entryPrice,
                        entryZoneLow = eval.entryZoneLow,
                        entryZoneHigh = eval.entryZoneHigh,
                        stopLoss = eval.stopLoss,
                        takeProfit1 = eval.takeProfit1,
                        takeProfit2 = eval.takeProfit2,
                        takeProfit3 = eval.takeProfit3,
                        riskRewardRatio = eval.riskRewardRatio,
                        confidenceScore = eval.confidenceScore.toLong(),
                        technicalScore = eval.technicalScore.toLong(),
                        qualityTier = eval.qualityTier.name,
                        trendDirection = eval.trendDirection,
                        marketCondition = eval.marketCondition,
                        supportingIndicators = eval.supportingIndicators,
                        strategiesAgreed = eval.strategiesAgreed,
                        strategiesConflicted = eval.strategiesConflicted,
                        explanation = eval.explanation,
                        aiInterpretation = "Awaiting on-demand Gemini interpretation or tap 'AI Deep Dive'.",
                        unfinishedCandle = eval.unfinishedCandle,
                        dataProvider = primaryQuote.providerName,
                        demoData = primaryQuote.demoData,
                        status = SignalStatus.OPEN.name,
                        validityMinutes = primaryTimeframe.minutes * 12L,
                        generatedAtMillis = startMs,
                        auditTrail = listOf("CREATED: OPEN @ ${fmtPrice(eval.entryPrice)} (${eval.confidenceScore}/100)")
                    )
                    repository.saveSignal(userId, signal).onSuccess { savedId ->
                        newSignalsCount++
                        val sigDecision = com.example.engine.AlertPolicyEngine.evaluateSignalAlert(eval, userProfile)
                        val alertTitle = "${signal.symbol} | ${signal.direction} (${signal.timeframe})"
                        val alertBody = "Entry ${fmtPrice(signal.entryPrice)} • SL ${fmtPrice(signal.stopLoss)} • TP2 ${fmtPrice(signal.takeProfit2)} • Score ${signal.confidenceScore}/100 (R:R ${String.format(Locale.US, "%.1f", signal.riskRewardRatio)})"
                        if (sigDecision.shouldNotifyInApp) {
                            repository.addNotification(
                                userId = userId,
                                title = alertTitle,
                                message = alertBody,
                                type = NotificationType.NEW_SIGNAL,
                                symbol = signal.symbol,
                                signalId = savedId
                            )
                        }
                        if (sigDecision.shouldPushNotification) {
                            NotificationHelper.postHighProbabilitySignalAlert(
                                context = context,
                                title = alertTitle,
                                body = alertBody,
                                category = eval.category
                            )
                        }
                        if (sigDecision.shouldPlayAudio) {
                            AudioAlertPlayer.playAlert(userProfile, isVolatility = false)
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("ScannerRunner", "Error scanning ${inst.symbol}: ${e.message}")
                failures++
            }
        }

        // 2. Automatically evaluate outcomes for all unresolved signals
        val unresolved = existingSignals.filter { !it.signalStatus.terminal }
        for (sig in unresolved) {
            try {
                val quote = quotes[sig.symbol] ?: run {
                    val inst = instruments.firstOrNull { it.symbol == sig.symbol }
                        ?: MarketCatalog.defaultInstruments(userId).firstOrNull { it.symbol == sig.symbol }
                    if (inst != null) {
                        marketDataService.fetchCandlesAndQuote(inst, Timeframe.fromCode(sig.timeframe), 180).getOrNull()
                    } else null
                } ?: continue

                val resolution = OutcomeTracker.evaluateOutcome(sig, quote.candles, System.currentTimeMillis())
                if (resolution.changed) {
                    repository.updateSignalOutcome(userId, sig, resolution).onSuccess {
                        outcomesUpdated++
                        val nType = when (resolution.updatedStatus) {
                            SignalStatus.TP1_HIT -> NotificationType.TP1
                            SignalStatus.TP2_HIT -> NotificationType.TP2
                            SignalStatus.TP3_HIT -> NotificationType.TP3
                            SignalStatus.STOP_LOSS_HIT -> NotificationType.STOP_LOSS
                            SignalStatus.EXPIRED -> NotificationType.EXPIRED
                            else -> null
                        }
                        if (nType != null && userProfile.notifyTpSl && com.example.engine.AlertPolicyEngine.isMarketEnabled(sig.marketCategory, userProfile)) {
                            val title = "${sig.symbol} ${resolution.updatedStatus.label}"
                            val msg = "Exit ${fmtPrice(resolution.exitPrice ?: sig.entryPrice)} | P&L ${String.format(Locale.US, "%+.2f", resolution.realizedPnlPct)}% | MFE ${String.format(Locale.US, "%.2f", resolution.mfePct)}%"
                            repository.addNotification(userId, title, msg, nType, sig.symbol, sig.id)
                            NotificationHelper.postTradeAlert(context, title, msg)
                        }

                        // Automatically record resolved trade into the AI Trade Journal with execution chart snapshot
                        val updatedSig = sig.copy(
                            status = resolution.updatedStatus.name,
                            exitPrice = resolution.exitPrice,
                            realizedPnlPct = resolution.realizedPnlPct,
                            achievedRiskReward = resolution.achievedRiskReward,
                            mfePct = resolution.mfePct,
                            maePct = resolution.maePct,
                            resolvedAtMillis = resolution.resolvedAtMillis
                        )
                        val snapB64 = ExecutionSnapshotGenerator.renderExecutionSnapshotBase64(
                            symbol = updatedSig.symbol,
                            direction = updatedSig.direction,
                            timeframe = updatedSig.timeframe,
                            entryPrice = updatedSig.entryPrice,
                            exitPrice = updatedSig.exitPrice,
                            stopLoss = updatedSig.stopLoss,
                            takeProfit = updatedSig.takeProfit2,
                            candles = quote.candles,
                            outcomeLabel = resolution.updatedStatus.label
                        )
                        val journalEntry = TradeJournalEngine.buildEntryFromSignal(
                            userId = userId,
                            signal = updatedSig,
                            screenshotBase64 = snapB64,
                            autoCaptured = true
                        )
                        repository.saveJournalEntry(userId, journalEntry)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("ScannerRunner", "Outcome tracking failed for ${sig.symbol}: ${e.message}")
            }
        }

        val endMs = System.currentTimeMillis()
        val status = when {
            quotes.isEmpty() && failures > 0 -> ScanStatus.FAILED
            failures > 0 -> ScanStatus.PARTIAL
            else -> ScanStatus.SUCCESS
        }
        val summary = if (providersUsed.isEmpty()) "No live feed reachable" else providersUsed.joinToString(" • ")
        val errMsg = if (status == ScanStatus.FAILED) "All market providers failed ($failures errors). Check internet or enable DEMO MODE." else null

        if (status == ScanStatus.FAILED) {
            repository.addNotification(
                userId = userId,
                title = "Scanner Alert: Data Feed Unavailable",
                message = errMsg ?: "Scan failed to reach market providers.",
                type = NotificationType.SCANNER_ERROR
            )
        }

        repository.logScanExecution(
            userId = userId,
            log = ScanLog(
                userId = userId,
                scanType = scanType.name,
                status = status.name,
                instrumentsScanned = quotes.size.toLong(),
                signalsGenerated = newSignalsCount.toLong(),
                outcomesUpdated = outcomesUpdated.toLong(),
                providerSummary = summary,
                errorMessage = errMsg,
                durationMs = (endMs - startMs).coerceAtLeast(1L),
                executedAtMillis = endMs
            )
        )

        val nextMillis = endMs + scanIntervalMinutes * 60_000L
        secretsStore.recordScanSchedule(endMs, nextMillis, "${status.name} ($newSignalsCount signals)")

        return MarketScanCycleReport(
            quotes = quotes,
            evaluations = evaluations,
            newSignalsCount = newSignalsCount,
            outcomesUpdatedCount = outcomesUpdated,
            scannedCount = quotes.size,
            status = status,
            providerSummary = summary,
            errorMessage = errMsg
        )
    }

    private fun fmtPrice(p: Double): String =
        if (p >= 100) String.format(Locale.US, "%.2f", p) else String.format(Locale.US, "%.5f", p)
}
