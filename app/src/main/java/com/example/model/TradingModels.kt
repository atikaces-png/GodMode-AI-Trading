package com.example.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.IgnoreExtraProperties

enum class MarketCategory(val label: String) {
    FOREX("Forex"),
    CRYPTO("Crypto"),
    STOCK("Stocks");

    companion object {
        fun fromRaw(raw: String?): MarketCategory =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: FOREX
    }
}

enum class SignalDirection(val label: String) {
    BUY("BUY"),
    SELL("SELL");

    companion object {
        fun fromRaw(raw: String?): SignalDirection =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: BUY
    }
}

enum class Timeframe(
    val code: String,
    val minutes: Long,
    val binanceInterval: String,
    val yahooInterval: String,
    val yahooRange: String,
    val twelveDataInterval: String
) {
    M5("5M", 5, "5m", "5m", "1d", "5min"),
    M15("15M", 15, "15m", "15m", "5d", "15min"),
    M30("30M", 30, "30m", "30m", "5d", "30min"),
    H1("1H", 60, "1h", "60m", "1mo", "1h"),
    H4("4H", 240, "4h", "60m", "3mo", "4h"),
    D1("1D", 1440, "1d", "1d", "1y", "1day"),
    W1("1W", 10080, "1w", "1wk", "2y", "1week");

    companion object {
        fun fromCode(code: String?): Timeframe =
            entries.firstOrNull { it.code.equals(code, ignoreCase = true) } ?: M30
    }
}

enum class SignalStatus(val label: String, val terminal: Boolean) {
    OPEN("OPEN", false),
    TP1_HIT("TP1 HIT", false),
    TP2_HIT("TP2 HIT", false),
    TP3_HIT("TP3 HIT", true),
    STOP_LOSS_HIT("STOP LOSS HIT", true),
    EXPIRED("EXPIRED", true),
    CANCELLED("CANCELLED", true);

    companion object {
        fun fromRaw(raw: String?): SignalStatus =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: OPEN
    }
}

enum class SignalQualityTier(val label: String) {
    EXCEPTIONAL("Exceptional (90-100)"),
    HIGH_QUALITY("High-Quality (80-89)"),
    MODERATE_QUALITY("Moderate-Quality (70-79)"),
    WATCHLIST_ONLY("Watchlist / WAIT (<70)");

    companion object {
        fun fromScore(score: Int, statisticallyValidated: Boolean): SignalQualityTier = when {
            score >= 90 && statisticallyValidated -> EXCEPTIONAL
            score >= 80 -> HIGH_QUALITY
            score >= 70 -> MODERATE_QUALITY
            else -> WATCHLIST_ONLY
        }
    }
}

enum class ScanType { SCHEDULED, MANUAL }
enum class ScanStatus { SUCCESS, PARTIAL, FAILED }
enum class NotificationType { NEW_SIGNAL, TP1, TP2, TP3, STOP_LOSS, EXPIRED, DAILY_REPORT, SCANNER_ERROR, VOLATILITY_ALERT, CUSTOM_RULE_ALERT }
enum class EventRiskLevel(val label: String) { LOW("Low Risk"), MEDIUM("Moderate Risk"), HIGH("High Event Risk") }
enum class PerformanceRange(val label: String, val days: Int?) {
    TODAY("Today", 1),
    DAYS_7("7D", 7),
    DAYS_30("30D", 30),
    DAYS_90("90D", 90),
    ALL_TIME("All Time", null)
}

data class Candle(
    val timestampMillis: Long,
    val open: Double,
    val high: Double,
    val low: Double,
    val close: Double,
    val volume: Double,
    val closed: Boolean = true
)

data class MarketQuote(
    val symbol: String,
    val assetName: String,
    val category: MarketCategory,
    val exchange: String,
    val price: Double,
    val change24hPct: Double,
    val high24h: Double,
    val low24h: Double,
    val volume24h: Double,
    val candles: List<Candle>,
    val providerName: String,
    val updatedAtMillis: Long,
    val delayed: Boolean,
    val demoData: Boolean,
    val stale: Boolean
)

data class IndicatorSnapshot(
    val rsi14: Double,
    val macdLine: Double,
    val macdSignal: Double,
    val macdHistogram: Double,
    val ema9: Double,
    val ema21: Double,
    val ema50: Double,
    val ema100: Double,
    val ema200: Double,
    val sma20: Double,
    val sma50: Double,
    val sma200: Double,
    val bollingerUpper: Double,
    val bollingerMiddle: Double,
    val bollingerLower: Double,
    val atr14: Double,
    val adx14: Double,
    val plusDi: Double,
    val minusDi: Double,
    val stochRsiK: Double,
    val stochRsiD: Double,
    val vwap: Double,
    val fib382: Double,
    val fib500: Double,
    val fib618: Double,
    val ichimokuTenkan: Double,
    val ichimokuKijun: Double,
    val ichimokuSpanA: Double,
    val ichimokuSpanB: Double,
    val nearestSupport: Double,
    val nearestResistance: Double,
    val volumeRatio: Double,
    val atrExpansionRatio: Double = 1.0,
    val bbBandwidthExpansionRatio: Double = 1.0,
    val priceActionPatterns: List<String>,
    val trendDirection: String,
    val marketCondition: String,
    val unfinishedCandle: Boolean
)

data class StrategyVote(
    val strategyName: String,
    val direction: String, // "BUY", "SELL", "NEUTRAL"
    val weightScore: Double,
    val rationale: String
)

data class SignalEvaluation(
    val symbol: String,
    val assetName: String,
    val category: MarketCategory,
    val timeframe: Timeframe,
    val verdict: String, // "BUY", "SELL", or "WAIT"
    val actionable: Boolean,
    val confidenceScore: Int,
    val technicalScore: Int,
    val qualityTier: SignalQualityTier,
    val entryPrice: Double,
    val entryZoneLow: Double,
    val entryZoneHigh: Double,
    val stopLoss: Double,
    val takeProfit1: Double,
    val takeProfit2: Double,
    val takeProfit3: Double,
    val riskRewardRatio: Double,
    val trendDirection: String,
    val marketCondition: String,
    val supportingIndicators: List<String>,
    val strategyVotes: List<StrategyVote>,
    val strategiesAgreed: List<String>,
    val strategiesConflicted: List<String>,
    val timeframeAlignment: Map<String, String>,
    val explanation: String,
    val unfinishedCandle: Boolean,
    val indicatorSnapshot: IndicatorSnapshot
)

data class NewsEventItem(
    val id: String,
    val headline: String,
    val source: String,
    val publishedAtMillis: Long,
    val relatedInstruments: List<String>,
    val impactBias: String, // "BULLISH", "BEARISH", "MIXED", "NEUTRAL"
    val riskLevel: EventRiskLevel,
    val verifiedSource: Boolean,
    val aiInterpretation: String,
    val country: String = "",
    val forecast: String = "",
    val previous: String = "",
    val actual: String = "",
    val sourceUrl: String = "",
    val feedFormat: String = ""
)

data class CurrencyMacroImpact(
    val currency: String,
    val highCount: Int,
    val mediumCount: Int,
    val lowCount: Int,
    val netBias: String, // "BULLISH", "BEARISH", "MIXED", "NEUTRAL"
    val surpriseEvents: Int,
    val topHeadline: String
)

data class FundamentalIntelligenceSnapshot(
    val selectedSymbol: String,
    val totalEvents: Int,
    val forexFactoryCount: Int,
    val highImpactCount: Int,
    val mediumImpactCount: Int,
    val activeRiskWindow: Boolean,
    val activeWindowSummary: String,
    val selectedSymbolBias: String,
    val selectedSymbolRiskNote: String,
    val currencyImpacts: List<CurrencyMacroImpact>,
    val feedFormatsDetected: List<String>,
    val lastParsedSource: String = "https://www.forexfactory.com/",
    val lastParsedAtMillis: Long = 0L
)

data class StrategyStats(
    val strategyName: String,
    val totalSignals: Int,
    val wins: Int,
    val losses: Int,
    val winRatePct: Double,
    val avgR: Double,
    val profitFactor: Double
)

data class PerformanceMetrics(
    val totalSignals: Int,
    val winningSignals: Int,
    val losingSignals: Int,
    val openSignals: Int,
    val expiredSignals: Int,
    val winRatePct: Double,
    val profitFactor: Double,
    val avgRiskReward: Double,
    val avgProfitPct: Double,
    val avgLossPct: Double,
    val maxDrawdownPct: Double,
    val expectancyPct: Double,
    val byMarket: Map<String, Double>,
    val byStrategy: List<StrategyStats>,
    val byInstrument: Map<String, Double>,
    val byTimeframe: Map<String, Double>,
    val equityCurve: List<Double>
)

data class BacktestParams(
    val symbol: String,
    val category: MarketCategory,
    val timeframe: Timeframe,
    val strategyName: String,
    val initialCapital: Double = 10_000.0,
    val riskPerTradePct: Double = 1.0,
    val inSampleSplitPct: Int = 70,
    val feeBps: Double = 6.0,
    val slippageBps: Double = 4.0,
    val stopAtrMult: Double = 1.5,
    val takeProfitR: Double = 2.0
)

data class SensitivityCell(
    val stopAtrMult: Double,
    val takeProfitR: Double,
    val winRatePct: Double,
    val profitFactor: Double,
    val totalTrades: Int
)

data class SimulatedBacktestTrade(
    val tradeNumber: Int,
    val symbol: String,
    val direction: String,
    val entryTimeMillis: Long,
    val exitTimeMillis: Long,
    val entryPrice: Double,
    val stopLoss: Double,
    val takeProfit: Double,
    val exitPrice: Double,
    val outcomeR: Double,
    val pnlDollars: Double,
    val equityAfter: Double,
    val exitReason: String, // "TP_HIT", "SL_HIT", "TIMEOUT"
    val outOfSample: Boolean
)

data class BacktestDetailedResult(
    val params: BacktestParams,
    val totalTrades: Int,
    val inSampleTrades: Int,
    val outOfSampleTrades: Int,
    val inSampleWinRatePct: Double,
    val outOfSampleWinRatePct: Double,
    val inSampleProfitFactor: Double,
    val outOfSampleProfitFactor: Double,
    val maxDrawdownPct: Double,
    val expectancyR: Double,
    val finalEquity: Double,
    val equityCurve: List<Double>,
    val drawdownCurve: List<Double>,
    val sensitivityGrid: List<SensitivityCell>,
    val demoData: Boolean,
    val providerName: String,
    val executedAtMillis: Long,
    val netReturnPct: Double = if (params.initialCapital > 0.0) ((finalEquity - params.initialCapital) / params.initialCapital) * 100.0 else 0.0,
    val candlesAnalyzed: Int = 0,
    val trades: List<SimulatedBacktestTrade> = emptyList()
)

data class MultiMarketBacktestReport(
    val strategyName: String,
    val timeframe: Timeframe,
    val results: List<BacktestDetailedResult>,
    val totalTrades: Int,
    val combinedWinRatePct: Double,
    val combinedProfitFactor: Double,
    val combinedReturnPct: Double,
    val worstDrawdownPct: Double,
    val executedAtMillis: Long
)

// ==================== FIRESTORE PERSISTENT ENTITIES ====================

@Keep
@IgnoreExtraProperties
data class UserProfile(
    @DocumentId val id: String = "",
    val userId: String = "",
    val displayName: String = "Quant Trader",
    val email: String = "",
    val paperTradingMode: Boolean = true,
    val darkTheme: Boolean = true,
    val accountEquity: Double = 25_000.0,
    val riskPerTradePct: Double = 1.0,
    val maxDailyLossPct: Double = 3.0,
    val maxOpenPositions: Long = 5L,
    val maxCorrelatedExposurePct: Double = 10.0,
    val scannerEnabled: Boolean = true,
    val scanIntervalMinutes: Long = 30L,
    val notifyNewSignal: Boolean = true,
    val notifyTpSl: Boolean = true,
    val notifyScannerError: Boolean = true,
    val notifyVolatilityAlert: Boolean = true,
    val atrExpansionThreshold: Double = 1.6,
    val bbExpansionThreshold: Double = 1.5,
    val minSignalConfidenceForPush: Long = 75L,
    val minSignalConfidenceForAudio: Long = 80L,
    val minSignalRrForAlert: Double = 1.5,
    val audioSignalAlertEnabled: Boolean = true,
    val audioVolatilityAlertEnabled: Boolean = true,
    val audioAlertTone: String = "SONAR_PING",
    val audioAlertVolumePct: Long = 85L,
    val alertForexEnabled: Boolean = true,
    val alertCryptoEnabled: Boolean = true,
    val alertStocksEnabled: Boolean = true,
    val emailDigestEnabled: Boolean = false,
    val telegramWebhook: String = "",
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
) {
    fun toCreateMap(uid: String): Map<String, Any> = mapOf(
        "userId" to uid,
        "displayName" to displayName.ifBlank { "Quant Trader" }.take(80),
        "email" to email.take(160),
        "paperTradingMode" to paperTradingMode,
        "darkTheme" to darkTheme,
        "accountEquity" to accountEquity.coerceIn(100.0, 100_000_000.0),
        "riskPerTradePct" to riskPerTradePct.coerceIn(0.1, 10.0),
        "maxDailyLossPct" to maxDailyLossPct.coerceIn(0.5, 25.0),
        "maxOpenPositions" to maxOpenPositions.coerceIn(1L, 50L),
        "maxCorrelatedExposurePct" to maxCorrelatedExposurePct.coerceIn(1.0, 100.0),
        "scannerEnabled" to scannerEnabled,
        "scanIntervalMinutes" to scanIntervalMinutes.coerceIn(5L, 1440L),
        "notifyNewSignal" to notifyNewSignal,
        "notifyTpSl" to notifyTpSl,
        "notifyScannerError" to notifyScannerError,
        "notifyVolatilityAlert" to notifyVolatilityAlert,
        "atrExpansionThreshold" to atrExpansionThreshold.coerceIn(1.1, 5.0),
        "bbExpansionThreshold" to bbExpansionThreshold.coerceIn(1.1, 5.0),
        "minSignalConfidenceForPush" to minSignalConfidenceForPush.coerceIn(50L, 98L),
        "minSignalConfidenceForAudio" to minSignalConfidenceForAudio.coerceIn(50L, 98L),
        "minSignalRrForAlert" to minSignalRrForAlert.coerceIn(1.0, 5.0),
        "audioSignalAlertEnabled" to audioSignalAlertEnabled,
        "audioVolatilityAlertEnabled" to audioVolatilityAlertEnabled,
        "audioAlertTone" to audioAlertTone.take(32),
        "audioAlertVolumePct" to audioAlertVolumePct.coerceIn(10L, 100L),
        "alertForexEnabled" to alertForexEnabled,
        "alertCryptoEnabled" to alertCryptoEnabled,
        "alertStocksEnabled" to alertStocksEnabled,
        "emailDigestEnabled" to emailDigestEnabled,
        "telegramWebhook" to telegramWebhook.take(300),
        "createdAt" to FieldValue.serverTimestamp(),
        "updatedAt" to FieldValue.serverTimestamp()
    )
}

@Keep
@IgnoreExtraProperties
data class InstrumentConfig(
    @DocumentId val id: String = "",
    val userId: String = "",
    val symbol: String = "",
    val name: String = "",
    val category: String = MarketCategory.FOREX.name,
    val exchange: String = "FX",
    val enabled: Boolean = true,
    val inWatchlist: Boolean = false,
    val pipSize: Double = 0.0001,
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
) {
    val marketCategory: MarketCategory get() = MarketCategory.fromRaw(category)

    fun toCreateMap(uid: String): Map<String, Any> = mapOf(
        "userId" to uid,
        "symbol" to symbol.take(24),
        "name" to name.take(80),
        "category" to category,
        "exchange" to exchange.take(40),
        "enabled" to enabled,
        "inWatchlist" to inWatchlist,
        "pipSize" to pipSize.coerceAtLeast(0.000001),
        "createdAt" to FieldValue.serverTimestamp(),
        "updatedAt" to FieldValue.serverTimestamp()
    )
}

@Keep
@IgnoreExtraProperties
data class TradingSignal(
    @DocumentId val id: String = "",
    val userId: String = "",
    val signalCode: String = "",
    val symbol: String = "",
    val assetName: String = "",
    val category: String = MarketCategory.FOREX.name,
    val direction: String = SignalDirection.BUY.name,
    val timeframe: String = Timeframe.M30.code,
    val entryPrice: Double = 0.0,
    val entryZoneLow: Double = 0.0,
    val entryZoneHigh: Double = 0.0,
    val stopLoss: Double = 0.0,
    val takeProfit1: Double = 0.0,
    val takeProfit2: Double = 0.0,
    val takeProfit3: Double = 0.0,
    val riskRewardRatio: Double = 2.0,
    val confidenceScore: Long = 0L,
    val technicalScore: Long = 0L,
    val qualityTier: String = SignalQualityTier.MODERATE_QUALITY.name,
    val trendDirection: String = "NEUTRAL",
    val marketCondition: String = "BALANCED",
    val supportingIndicators: List<String> = emptyList(),
    val strategiesAgreed: List<String> = emptyList(),
    val strategiesConflicted: List<String> = emptyList(),
    val explanation: String = "",
    val aiInterpretation: String = "",
    val unfinishedCandle: Boolean = false,
    val dataProvider: String = "",
    val demoData: Boolean = false,
    val status: String = SignalStatus.OPEN.name,
    val exitPrice: Double? = null,
    val realizedPnlPct: Double = 0.0,
    val achievedRiskReward: Double = 0.0,
    val mfePct: Double = 0.0,
    val maePct: Double = 0.0,
    val timeToTargetMinutes: Long? = null,
    val timeToStopMinutes: Long? = null,
    val validityMinutes: Long = 240L,
    val generatedAtMillis: Long = 0L,
    val resolvedAtMillis: Long? = null,
    val auditTrail: List<String> = emptyList(),
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
) {
    val signalStatus: SignalStatus get() = SignalStatus.fromRaw(status)
    val signalDirection: SignalDirection get() = SignalDirection.fromRaw(direction)
    val marketCategory: MarketCategory get() = MarketCategory.fromRaw(category)

    fun toCreateMap(uid: String): Map<String, Any> {
        val raw = mutableMapOf<String, Any?>(
            "userId" to uid,
            "signalCode" to signalCode.take(64),
            "symbol" to symbol.take(24),
            "assetName" to assetName.take(80),
            "category" to category,
            "direction" to direction,
            "timeframe" to timeframe.take(16),
            "entryPrice" to entryPrice,
            "entryZoneLow" to entryZoneLow,
            "entryZoneHigh" to entryZoneHigh,
            "stopLoss" to stopLoss,
            "takeProfit1" to takeProfit1,
            "takeProfit2" to takeProfit2,
            "takeProfit3" to takeProfit3,
            "riskRewardRatio" to riskRewardRatio,
            "confidenceScore" to confidenceScore.coerceIn(0L, 100L),
            "technicalScore" to technicalScore.coerceIn(0L, 100L),
            "qualityTier" to qualityTier.take(40),
            "trendDirection" to trendDirection.take(30),
            "marketCondition" to marketCondition.take(60),
            "supportingIndicators" to supportingIndicators.take(20),
            "strategiesAgreed" to strategiesAgreed.take(12),
            "strategiesConflicted" to strategiesConflicted.take(12),
            "explanation" to explanation.take(1000),
            "aiInterpretation" to aiInterpretation.take(2000),
            "unfinishedCandle" to unfinishedCandle,
            "dataProvider" to dataProvider.take(80),
            "demoData" to demoData,
            "status" to status,
            "exitPrice" to exitPrice,
            "realizedPnlPct" to realizedPnlPct,
            "achievedRiskReward" to achievedRiskReward,
            "mfePct" to mfePct,
            "maePct" to maePct,
            "timeToTargetMinutes" to timeToTargetMinutes,
            "timeToStopMinutes" to timeToStopMinutes,
            "validityMinutes" to validityMinutes.coerceIn(1L, 43200L),
            "generatedAtMillis" to generatedAtMillis,
            "resolvedAtMillis" to resolvedAtMillis,
            "auditTrail" to auditTrail.take(30),
            "createdAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp()
        )
        @Suppress("UNCHECKED_CAST")
        return raw.filterValues { it != null } as Map<String, Any>
    }
}

@Keep
@IgnoreExtraProperties
data class BacktestRun(
    @DocumentId val id: String = "",
    val userId: String = "",
    val symbol: String = "",
    val category: String = MarketCategory.CRYPTO.name,
    val timeframe: String = Timeframe.H1.code,
    val strategyName: String = "",
    val inSampleSplitPct: Long = 70L,
    val feeBps: Double = 6.0,
    val slippageBps: Double = 4.0,
    val totalTrades: Long = 0L,
    val winRatePct: Double = 0.0,
    val profitFactor: Double = 0.0,
    val maxDrawdownPct: Double = 0.0,
    val expectancyR: Double = 0.0,
    val finalEquity: Double = 10_000.0,
    val demoData: Boolean = false,
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
) {
    fun toCreateMap(uid: String): Map<String, Any> = mapOf(
        "userId" to uid,
        "symbol" to symbol.take(24),
        "category" to category.take(20),
        "timeframe" to timeframe.take(16),
        "strategyName" to strategyName.take(80),
        "inSampleSplitPct" to inSampleSplitPct.coerceIn(30L, 90L),
        "feeBps" to feeBps.coerceIn(0.0, 500.0),
        "slippageBps" to slippageBps.coerceIn(0.0, 500.0),
        "totalTrades" to totalTrades.coerceAtLeast(0L),
        "winRatePct" to winRatePct.coerceIn(0.0, 100.0),
        "profitFactor" to profitFactor.coerceAtLeast(0.0),
        "maxDrawdownPct" to maxDrawdownPct.coerceIn(0.0, 100.0),
        "expectancyR" to expectancyR,
        "finalEquity" to finalEquity.coerceAtLeast(0.0),
        "demoData" to demoData,
        "createdAt" to FieldValue.serverTimestamp(),
        "updatedAt" to FieldValue.serverTimestamp()
    )
}

@Keep
@IgnoreExtraProperties
data class ScanLog(
    @DocumentId val id: String = "",
    val userId: String = "",
    val scanType: String = ScanType.MANUAL.name,
    val status: String = ScanStatus.SUCCESS.name,
    val instrumentsScanned: Long = 0L,
    val signalsGenerated: Long = 0L,
    val outcomesUpdated: Long = 0L,
    val providerSummary: String = "",
    val errorMessage: String? = null,
    val durationMs: Long = 0L,
    val executedAtMillis: Long = 0L,
    val createdAt: Timestamp? = null
) {
    fun toCreateMap(uid: String): Map<String, Any> {
        val raw = mutableMapOf<String, Any?>(
            "userId" to uid,
            "scanType" to scanType,
            "status" to status,
            "instrumentsScanned" to instrumentsScanned.coerceAtLeast(0L),
            "signalsGenerated" to signalsGenerated.coerceAtLeast(0L),
            "outcomesUpdated" to outcomesUpdated.coerceAtLeast(0L),
            "providerSummary" to providerSummary.take(300),
            "errorMessage" to errorMessage?.take(500),
            "durationMs" to durationMs.coerceAtLeast(0L),
            "executedAtMillis" to executedAtMillis,
            "createdAt" to FieldValue.serverTimestamp()
        )
        @Suppress("UNCHECKED_CAST")
        return raw.filterValues { it != null } as Map<String, Any>
    }
}

@Keep
@IgnoreExtraProperties
data class AppNotification(
    @DocumentId val id: String = "",
    val userId: String = "",
    val title: String = "",
    val message: String = "",
    val type: String = NotificationType.NEW_SIGNAL.name,
    val symbol: String? = null,
    val signalId: String? = null,
    val readFlag: Boolean = false,
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
) {
    fun toCreateMap(uid: String): Map<String, Any> {
        val raw = mutableMapOf<String, Any?>(
            "userId" to uid,
            "title" to title.take(120),
            "message" to message.take(500),
            "type" to type,
            "symbol" to symbol?.take(24),
            "signalId" to signalId?.take(128),
            "readFlag" to readFlag,
            "createdAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp()
        )
        @Suppress("UNCHECKED_CAST")
        return raw.filterValues { it != null } as Map<String, Any>
    }
}

@Keep
@IgnoreExtraProperties
data class ProviderSetting(
    @DocumentId val id: String = "",
    val userId: String = "",
    val providerCode: String = "",
    val displayName: String = "",
    val enabled: Boolean = true,
    val hasApiKey: Boolean = false,
    val lastLatencyMs: Long = 0L,
    val lastStatus: String = "Ready",
    val rateLimitNote: String = "",
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
) {
    fun toCreateMap(uid: String): Map<String, Any> = mapOf(
        "userId" to uid,
        "providerCode" to providerCode.take(40),
        "displayName" to displayName.take(80),
        "enabled" to enabled,
        "hasApiKey" to hasApiKey,
        "lastLatencyMs" to lastLatencyMs.coerceAtLeast(0L),
        "lastStatus" to lastStatus.take(120),
        "rateLimitNote" to rateLimitNote.take(200),
        "createdAt" to FieldValue.serverTimestamp(),
        "updatedAt" to FieldValue.serverTimestamp()
    )
}

@Keep
@IgnoreExtraProperties
data class CustomScannerRule(
    @DocumentId val id: String = "",
    val userId: String = "",
    val name: String = "",
    val enabled: Boolean = true,
    val logicOperator: String = "ALL_AND", // "ALL_AND" or "ANY_OR"
    val marketScope: String = "ALL", // "ALL", "FOREX", "CRYPTO", "STOCK"
    val timeframe: String = Timeframe.M30.code,
    val blocks: List<String> = emptyList(), // Encoded as "<CONDITION_TYPE>:<THRESHOLD>"
    val pushAlert: Boolean = true,
    val audioAlert: Boolean = true,
    val triggerCount: Long = 0L,
    val lastTriggeredAtMillis: Long? = null,
    val lastTriggeredSymbol: String? = null,
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
) {
    fun toCreateMap(uid: String): Map<String, Any> {
        val raw = mutableMapOf<String, Any?>(
            "userId" to uid,
            "name" to name.trim().ifBlank { "Custom Scanner Rule" }.take(80),
            "enabled" to enabled,
            "logicOperator" to if (logicOperator == "ANY_OR") "ANY_OR" else "ALL_AND",
            "marketScope" to if (marketScope in listOf("ALL", "FOREX", "CRYPTO", "STOCK")) marketScope else "ALL",
            "timeframe" to timeframe.trim().ifBlank { Timeframe.M30.code }.take(16),
            "blocks" to blocks.filter { it.isNotBlank() }.take(8),
            "pushAlert" to pushAlert,
            "audioAlert" to audioAlert,
            "triggerCount" to triggerCount.coerceAtLeast(0L),
            "lastTriggeredAtMillis" to lastTriggeredAtMillis?.coerceAtLeast(0L),
            "lastTriggeredSymbol" to lastTriggeredSymbol?.take(24),
            "createdAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp()
        )
        @Suppress("UNCHECKED_CAST")
        return raw.filterValues { it != null } as Map<String, Any>
    }
}

enum class TradeOutcome(val label: String) {
    OPEN("OPEN"),
    WIN("WIN"),
    LOSS("LOSS"),
    BREAKEVEN("BREAKEVEN");

    companion object {
        fun fromRaw(raw: String?): TradeOutcome =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: OPEN
    }
}

enum class EmotionState(val label: String, val positiveMindset: Boolean) {
    DISCIPLINED("Disciplined", true),
    CALM("Calm & Patient", true),
    CONFIDENT("Confident", true),
    FOMO("FOMO Chase", false),
    REVENGE("Revenge Trading", false),
    ANXIOUS("Anxious", false),
    GREEDY("Greedy", false),
    HESITANT("Hesitant", false);

    companion object {
        fun fromRaw(raw: String?): EmotionState =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: DISCIPLINED
    }
}

enum class ScreenshotSource(val label: String) {
    NONE("No Screenshot"),
    AUTO_CHART("Auto Chart Capture"),
    PHOTO_PICKER("Uploaded Screenshot");

    companion object {
        fun fromRaw(raw: String?): ScreenshotSource =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: NONE
    }
}

@Keep
@IgnoreExtraProperties
data class TradeJournalEntry(
    @DocumentId val id: String = "",
    val userId: String = "",
    val signalId: String? = null,
    val symbol: String = "",
    val category: String = MarketCategory.CRYPTO.name,
    val direction: String = SignalDirection.BUY.name,
    val timeframe: String = Timeframe.M30.code,
    val entryPrice: Double = 0.0,
    val exitPrice: Double? = null,
    val stopLoss: Double = 0.0,
    val takeProfit: Double = 0.0,
    val outcome: String = TradeOutcome.OPEN.name,
    val realizedPnlPct: Double = 0.0,
    val achievedR: Double = 0.0,
    val mfePct: Double = 0.0,
    val maePct: Double = 0.0,
    val disciplineScore: Long = 80L,
    val emotionState: String = EmotionState.DISCIPLINED.name,
    val psychologyTags: List<String> = emptyList(),
    val notes: String = "",
    val screenshotBase64: String? = null,
    val screenshotSource: String = ScreenshotSource.NONE.name,
    val aiPostTradeCritique: String = "Tap 'AI Screenshot Review' to run Gemini post-trade execution analysis.",
    val aiSetupGrade: String = "PENDING",
    val autoCaptured: Boolean = false,
    val executedAtMillis: Long = System.currentTimeMillis(),
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
) {
    val tradeOutcome: TradeOutcome get() = TradeOutcome.fromRaw(outcome)
    val emotion: EmotionState get() = EmotionState.fromRaw(emotionState)
    val marketCategory: MarketCategory get() = MarketCategory.fromRaw(category)
    val screenshotKind: ScreenshotSource get() = ScreenshotSource.fromRaw(screenshotSource)

    fun toCreateMap(uid: String): Map<String, Any> {
        val validCategory = if (category in listOf("FOREX", "CRYPTO", "STOCK")) category else MarketCategory.CRYPTO.name
        val validDir = if (direction == SignalDirection.SELL.name) SignalDirection.SELL.name else SignalDirection.BUY.name
        val validOutcome = TradeOutcome.fromRaw(outcome).name
        val validEmotion = EmotionState.fromRaw(emotionState).name
        val validSource = ScreenshotSource.fromRaw(screenshotSource).name
        val validGrade = if (aiSetupGrade in listOf("PENDING", "A+", "A", "B", "C", "D")) aiSetupGrade else "PENDING"
        val raw = mutableMapOf<String, Any?>(
            "userId" to uid,
            "signalId" to signalId?.take(128)?.ifBlank { null },
            "symbol" to symbol.trim().ifBlank { "BTC/USD" }.take(24),
            "category" to validCategory,
            "direction" to validDir,
            "timeframe" to timeframe.trim().ifBlank { Timeframe.M30.code }.take(16),
            "entryPrice" to entryPrice.coerceAtLeast(0.00001),
            "exitPrice" to exitPrice?.takeIf { it > 0.0 },
            "stopLoss" to stopLoss.coerceAtLeast(0.00001),
            "takeProfit" to takeProfit.coerceAtLeast(0.00001),
            "outcome" to validOutcome,
            "realizedPnlPct" to realizedPnlPct,
            "achievedR" to achievedR,
            "mfePct" to mfePct,
            "maePct" to maePct,
            "disciplineScore" to disciplineScore.coerceIn(0L, 100L),
            "emotionState" to validEmotion,
            "psychologyTags" to psychologyTags.filter { it.isNotBlank() }.take(10),
            "notes" to notes.take(1500),
            "screenshotBase64" to screenshotBase64?.takeIf { it.isNotBlank() }?.take(350_000),
            "screenshotSource" to validSource,
            "aiPostTradeCritique" to aiPostTradeCritique.take(2500),
            "aiSetupGrade" to validGrade,
            "autoCaptured" to autoCaptured,
            "executedAtMillis" to executedAtMillis.coerceAtLeast(1L),
            "createdAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp()
        )
        @Suppress("UNCHECKED_CAST")
        return raw.filterValues { it != null } as Map<String, Any>
    }
}


