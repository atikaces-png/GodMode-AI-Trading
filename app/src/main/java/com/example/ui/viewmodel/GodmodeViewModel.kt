package com.example.ui.viewmodel

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.ai.AiMarketBrief
import com.example.ai.AiPatternAudit
import com.example.ai.AiStreamState
import com.example.ai.GeminiTradingAdvisor
import com.example.data.firebase.GodmodeRepository
import com.example.data.market.MarketCatalog
import com.example.data.market.MarketDataService
import com.example.data.market.ProviderSecretsStore
import com.example.engine.BacktestEngine
import com.example.engine.CorrelationEngine
import com.example.engine.CorrelationMatrixSnapshot
import com.example.engine.CorrelationPreset
import com.example.engine.CustomRuleMatch
import com.example.engine.DetectedPattern
import com.example.engine.ExecutionSnapshotGenerator
import com.example.engine.FundamentalIntelligenceEngine
import com.example.engine.GlobalSentimentSnapshot
import com.example.engine.JournalAnalyticsReport
import com.example.engine.MarketSentimentEngine
import com.example.engine.PatternRecognitionEngine
import com.example.engine.PatternScannerSnapshot
import com.example.engine.PerformanceCalculator
import com.example.engine.RiskEngine
import com.example.engine.SignalEngine
import com.example.engine.TradeJournalEngine
import com.example.engine.VolatilityHeatmapEngine
import com.example.engine.VolatilityHeatmapSnapshot
import com.example.model.AppNotification
import com.example.model.BacktestDetailedResult
import com.example.model.BacktestParams
import com.example.model.BacktestRun
import com.example.model.Candle
import com.example.model.CustomScannerRule
import com.example.model.EmotionState
import com.example.model.FundamentalIntelligenceSnapshot
import com.example.model.InstrumentConfig
import com.example.model.MarketCategory
import com.example.model.MarketQuote
import com.example.model.MultiMarketBacktestReport
import com.example.model.NewsEventItem
import com.example.model.PerformanceMetrics
import com.example.model.PerformanceRange
import com.example.model.ProviderSetting
import com.example.model.ScanLog
import com.example.model.ScanType
import com.example.model.ScreenshotSource
import com.example.model.SignalEvaluation
import com.example.model.Timeframe
import com.example.model.TradeJournalEntry
import com.example.model.TradingSignal
import com.example.model.UserProfile
import com.example.scanner.MarketScannerJobService
import com.example.scanner.MarketScannerRunner
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface DataUiState<out T> {
    data object Loading : DataUiState<Nothing>
    data class Success<T>(val data: T) : DataUiState<T>
    data class Error(val message: String) : DataUiState<Nothing>
}

class GodmodeViewModel(
    private val appContext: Context,
    private val currentUserId: String,
    private val currentUser: FirebaseUser,
    private val repository: GodmodeRepository,
    private val secretsStore: ProviderSecretsStore,
    private val marketDataService: MarketDataService,
    private val geminiAdvisor: GeminiTradingAdvisor
) : ViewModel() {

    private val scannerRunner = MarketScannerRunner(appContext, repository, marketDataService, secretsStore)

    val profileState: StateFlow<DataUiState<UserProfile?>> =
        wrapFirestoreFlow(repository.observeProfile(currentUserId), "profile", null)

    val instrumentsState: StateFlow<DataUiState<List<InstrumentConfig>>> =
        wrapFirestoreFlow(repository.observeInstruments(currentUserId), "instruments", emptyList())

    val signalsState: StateFlow<DataUiState<List<TradingSignal>>> =
        wrapFirestoreFlow(repository.observeSignals(currentUserId), "signals", emptyList())

    val backtestsState: StateFlow<DataUiState<List<BacktestRun>>> =
        wrapFirestoreFlow(repository.observeBacktests(currentUserId), "backtests", emptyList())

    val scanLogsState: StateFlow<DataUiState<List<ScanLog>>> =
        wrapFirestoreFlow(repository.observeScanLogs(currentUserId), "scan_logs", emptyList())

    val notificationsState: StateFlow<DataUiState<List<AppNotification>>> =
        wrapFirestoreFlow(repository.observeNotifications(currentUserId), "notifications", emptyList())

    val providersState: StateFlow<DataUiState<List<ProviderSetting>>> =
        wrapFirestoreFlow(repository.observeProviders(currentUserId), "providers", emptyList())

    val customRulesState: StateFlow<DataUiState<List<CustomScannerRule>>> =
        wrapFirestoreFlow(repository.observeCustomRules(currentUserId), "scanner_rules", emptyList())

    val journalEntriesState: StateFlow<DataUiState<List<TradeJournalEntry>>> =
        wrapFirestoreFlow(repository.observeTradeJournal(currentUserId), "trade_journal", emptyList())

    val journalAnalytics: StateFlow<JournalAnalyticsReport> =
        journalEntriesState.map { state ->
            val entries = (state as? DataUiState.Success)?.data.orEmpty()
            TradeJournalEngine.computeAnalytics(entries)
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = TradeJournalEngine.computeAnalytics(emptyList())
        )

    val localScannerPrefs: StateFlow<ProviderSecretsStore.LocalScannerPrefs> =
        secretsStore.scannerPrefsFlow.stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5000L),
            ProviderSecretsStore.LocalScannerPrefs()
        )

    private val _quotes = MutableStateFlow<Map<String, MarketQuote>>(emptyMap())
    val quotes: StateFlow<Map<String, MarketQuote>> = _quotes.asStateFlow()

    private val _evaluations = MutableStateFlow<Map<String, SignalEvaluation>>(emptyMap())
    val evaluations: StateFlow<Map<String, SignalEvaluation>> = _evaluations.asStateFlow()

    private val _selectedSymbol = MutableStateFlow("BTC/USD")
    val selectedSymbol: StateFlow<String> = _selectedSymbol.asStateFlow()

    private val _selectedTimeframe = MutableStateFlow(Timeframe.M30)
    val selectedTimeframe: StateFlow<Timeframe> = _selectedTimeframe.asStateFlow()

    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

    private val _scanBannerError = MutableStateFlow<String?>(null)
    val scanBannerError: StateFlow<String?> = _scanBannerError.asStateFlow()

    private val _newsItems = MutableStateFlow<List<NewsEventItem>>(emptyList())
    val newsItems: StateFlow<List<NewsEventItem>> = _newsItems.asStateFlow()

    private val _newsError = MutableStateFlow<String?>(null)
    val newsError: StateFlow<String?> = _newsError.asStateFlow()

    private val _lastParsedFeedSource = MutableStateFlow(FundamentalIntelligenceEngine.FOREX_FACTORY_HOME_URL)

    private val _isParsingFeed = MutableStateFlow(false)
    val isParsingFeed: StateFlow<Boolean> = _isParsingFeed.asStateFlow()

    private val _feedParseStatus = MutableStateFlow<String?>(null)
    val feedParseStatus: StateFlow<String?> = _feedParseStatus.asStateFlow()

    val fundamentalSnapshot: StateFlow<FundamentalIntelligenceSnapshot> =
        combine(_selectedSymbol, _newsItems, _lastParsedFeedSource) { sym, news, src ->
            FundamentalIntelligenceEngine.analyzeFundamentals(
                selectedSymbol = sym,
                events = news,
                lastParsedSource = src
            )
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = FundamentalIntelligenceEngine.analyzeFundamentals("BTC/USD", emptyList())
        )

    val sentimentSnapshot: StateFlow<GlobalSentimentSnapshot> =
        combine(_quotes, _evaluations, _newsItems) { q, e, news ->
            MarketSentimentEngine.compute(
                quotes = q,
                evaluations = e,
                newsItems = news
            )
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = MarketSentimentEngine.compute(emptyMap(), emptyMap(), emptyList())
        )

    private val _correlationPreset = MutableStateFlow(CorrelationPreset.CROSS_ASSET)
    val correlationPreset: StateFlow<CorrelationPreset> = _correlationPreset.asStateFlow()

    private val _correlationLookback = MutableStateFlow(60)
    val correlationLookback: StateFlow<Int> = _correlationLookback.asStateFlow()

    private val _isRefreshingCorrelation = MutableStateFlow(false)
    val isRefreshingCorrelation: StateFlow<Boolean> = _isRefreshingCorrelation.asStateFlow()

    val correlationMatrix: StateFlow<CorrelationMatrixSnapshot> =
        combine(_quotes, _correlationPreset, _correlationLookback) { q, preset, lookback ->
            CorrelationEngine.computeMatrix(
                quotes = q,
                preset = preset,
                lookbackBars = lookback
            )
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = CorrelationEngine.computeMatrix(emptyMap())
        )

    val volatilityHeatmap: StateFlow<VolatilityHeatmapSnapshot> =
        combine(_quotes, _evaluations, profileState) { q, e, profState ->
            val profile = (profState as? DataUiState.Success)?.data ?: UserProfile(userId = currentUserId)
            VolatilityHeatmapEngine.compute(
                quotes = q,
                evaluations = e,
                profile = profile
            )
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = VolatilityHeatmapEngine.compute(emptyMap())
        )

    val patternScannerSnapshot: StateFlow<PatternScannerSnapshot> =
        combine(_quotes, _evaluations, _selectedSymbol, _selectedTimeframe) { q, e, sym, tf ->
            PatternRecognitionEngine.scanAllMarkets(
                quotes = q,
                evaluations = e,
                selectedSymbol = sym,
                timeframe = tf
            )
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = PatternRecognitionEngine.scanAllMarkets(emptyMap())
        )

    private val _selectedPattern = MutableStateFlow<DetectedPattern?>(null)
    val selectedPattern: StateFlow<DetectedPattern?> = _selectedPattern.asStateFlow()

    private val _showDashboardPatternOverlay = MutableStateFlow(true)
    val showDashboardPatternOverlay: StateFlow<Boolean> = _showDashboardPatternOverlay.asStateFlow()

    private val _aiPatternAudit = MutableStateFlow<DataUiState<AiPatternAudit>?>(null)
    val aiPatternAudit: StateFlow<DataUiState<AiPatternAudit>?> = _aiPatternAudit.asStateFlow()

    private val _aiBriefState = MutableStateFlow<DataUiState<AiMarketBrief>?>(null)
    val aiBriefState: StateFlow<DataUiState<AiMarketBrief>?> = _aiBriefState.asStateFlow()

    private val _aiSignalStream = MutableStateFlow<AiStreamState?>(null)
    val aiSignalStream: StateFlow<AiStreamState?> = _aiSignalStream.asStateFlow()

    private val _aiPerformanceReview = MutableStateFlow<DataUiState<String>?>(null)
    val aiPerformanceReview: StateFlow<DataUiState<String>?> = _aiPerformanceReview.asStateFlow()

    private val _reviewingJournalEntryId = MutableStateFlow<String?>(null)
    val reviewingJournalEntryId: StateFlow<String?> = _reviewingJournalEntryId.asStateFlow()

    private val _aiJournalCohortReview = MutableStateFlow<DataUiState<String>?>(null)
    val aiJournalCohortReview: StateFlow<DataUiState<String>?> = _aiJournalCohortReview.asStateFlow()

    private val _backtestResult = MutableStateFlow<BacktestDetailedResult?>(null)
    val backtestResult: StateFlow<BacktestDetailedResult?> = _backtestResult.asStateFlow()

    private val _multiMarketBacktestReport = MutableStateFlow<MultiMarketBacktestReport?>(null)
    val multiMarketBacktestReport: StateFlow<MultiMarketBacktestReport?> = _multiMarketBacktestReport.asStateFlow()

    private val _isBacktesting = MutableStateFlow(false)
    val isBacktesting: StateFlow<Boolean> = _isBacktesting.asStateFlow()

    private val _backtestError = MutableStateFlow<String?>(null)
    val backtestError: StateFlow<String?> = _backtestError.asStateFlow()

    private val _countdownLabel = MutableStateFlow("30:00")
    val countdownLabel: StateFlow<String> = _countdownLabel.asStateFlow()

    private val _toastMessage = MutableStateFlow<String?>(null)
    val toastMessage: StateFlow<String?> = _toastMessage.asStateFlow()

    init {
        viewModelScope.launch {
            repository.ensureUserBootstrapped(currentUser)
            MarketScannerJobService.schedulePeriodicScan(appContext, 30L)
            refreshNews()
            runManualScan(ScanType.SCHEDULED)
        }
        startCountdownAndAutoScanner()
    }

    private fun startCountdownAndAutoScanner() {
        viewModelScope.launch {
            while (true) {
                val prefs = localScannerPrefs.value
                val next = prefs.nextScanMillis
                val now = System.currentTimeMillis()
                if (next <= 0L) {
                    _countdownLabel.value = "30:00"
                } else {
                    val remaining = (next - now).coerceAtLeast(0L)
                    val mins = (remaining / 60_000L)
                    val secs = (remaining % 60_000L) / 1000L
                    _countdownLabel.value = String.format("%02d:%02d", mins, secs)
                    if (remaining == 0L && !_isScanning.value) {
                        val profile = (profileState.value as? DataUiState.Success)?.data
                        if (profile?.scannerEnabled != false) {
                            runManualScan(ScanType.SCHEDULED)
                        }
                    }
                }
                delay(1000L)
            }
        }
    }

    fun clearToast() {
        _toastMessage.value = null
    }

    fun setCorrelationPreset(preset: CorrelationPreset) {
        _correlationPreset.value = preset
    }

    fun setCorrelationLookback(bars: Int) {
        _correlationLookback.value = bars
    }

    fun refreshCorrelationBenchmarks() {
        if (_isRefreshingCorrelation.value) return
        viewModelScope.launch {
            _isRefreshingCorrelation.value = true
            try {
                val allDefaults = MarketCatalog.defaultInstruments(currentUserId)
                val configured = (instrumentsState.value as? DataUiState.Success)?.data.orEmpty()
                val bySymbol = (allDefaults + configured).associateBy { it.symbol.uppercase() }
                val targets = CorrelationEngine.CORE_BENCHMARK_SYMBOLS.mapNotNull { sym ->
                    bySymbol[sym.uppercase()]
                }
                val tf = _selectedTimeframe.value
                val fetched = coroutineScope {
                    targets.map { inst ->
                        async {
                            inst.symbol to marketDataService.fetchCandlesAndQuote(inst, tf, 220).getOrNull()
                        }
                    }.awaitAll()
                }
                val merged = _quotes.value.toMutableMap()
                var addedCount = 0
                for ((sym, quote) in fetched) {
                    if (quote != null && quote.candles.size >= 12) {
                        merged[sym] = quote
                        addedCount++
                    }
                }
                if (addedCount > 0) {
                    _quotes.value = merged
                    _toastMessage.value = "Synced $addedCount cross-asset benchmarks for correlation matrix"
                } else {
                    _toastMessage.value = "Unable to sync live benchmark candles — enable Demo Mode or check network"
                }
            } finally {
                _isRefreshingCorrelation.value = false
            }
        }
    }

    fun selectInstrument(symbol: String, timeframe: Timeframe = _selectedTimeframe.value) {
        _selectedSymbol.value = symbol
        _selectedTimeframe.value = timeframe
        viewModelScope.launch {
            val inst = (instrumentsState.value as? DataUiState.Success)?.data?.firstOrNull { it.symbol == symbol }
                ?: MarketCatalog.defaultInstruments(currentUserId).firstOrNull { it.symbol == symbol }
                ?: return@launch

            val res = marketDataService.fetchCandlesAndQuote(inst, timeframe, 220)
            res.onSuccess { quote ->
                _quotes.value = _quotes.value + (symbol to quote)
                val eval = SignalEngine.evaluateInstrument(
                    symbol = inst.symbol,
                    assetName = inst.name,
                    category = inst.marketCategory,
                    primaryTimeframe = timeframe,
                    timeframeCandles = mapOf(timeframe to quote.candles),
                    historicalResolvedSignals = currentSignalsList()
                )
                if (eval != null) {
                    _evaluations.value = _evaluations.value + (symbol to eval)
                }
            }.onFailure { err ->
                _scanBannerError.value = err.message
            }
        }
    }

    fun runManualScan(scanType: ScanType = ScanType.MANUAL) {
        if (_isScanning.value) return
        viewModelScope.launch {
            _isScanning.value = true
            _scanBannerError.value = null
            try {
                val interval = (profileState.value as? DataUiState.Success)?.data?.scanIntervalMinutes ?: 30L
                val report = scannerRunner.runFullScan(
                    userId = currentUserId,
                    scanType = scanType,
                    primaryTimeframe = _selectedTimeframe.value,
                    scanIntervalMinutes = interval
                )
                if (report.quotes.isNotEmpty()) {
                    _quotes.value = _quotes.value + report.quotes
                }
                if (report.evaluations.isNotEmpty()) {
                    _evaluations.value = _evaluations.value + report.evaluations
                }
                if (report.errorMessage != null) {
                    _scanBannerError.value = report.errorMessage
                } else {
                    _toastMessage.value = "Scan complete: ${report.scannedCount} assets, ${report.newSignalsCount} new signals, ${report.outcomesUpdatedCount} outcomes updated."
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _scanBannerError.value = e.localizedMessage ?: "Scan error"
            } finally {
                _isScanning.value = false
            }
        }
    }

    fun refreshNews() {
        viewModelScope.launch {
            _newsError.value = null
            marketDataService.fetchLiveNews()
                .onSuccess {
                    _newsItems.value = it
                    _lastParsedFeedSource.value = FundamentalIntelligenceEngine.FOREX_FACTORY_HOME_URL
                }
                .onFailure { _newsError.value = it.message }
        }
    }

    fun fetchAndParseForexFactoryFeed(url: String) {
        if (_isParsingFeed.value) return
        viewModelScope.launch {
            _isParsingFeed.value = true
            _feedParseStatus.value = null
            marketDataService.fetchAndParseForexFactoryUrl(url)
                .onSuccess { (resolvedUrl, parsedEvents) ->
                    val nonFf = _newsItems.value.filterNot { it.source.equals("ForexFactory", ignoreCase = true) }
                    _newsItems.value = (parsedEvents + nonFf)
                        .distinctBy { it.id }
                        .sortedWith(
                            compareByDescending<NewsEventItem> { it.riskLevel.ordinal }
                                .thenByDescending { it.publishedAtMillis }
                        )
                    _lastParsedFeedSource.value = resolvedUrl
                    val formats = parsedEvents.mapNotNull { it.feedFormat.takeIf(String::isNotBlank) }.distinct().joinToString(", ")
                    _feedParseStatus.value = "Parsed ${parsedEvents.size} ForexFactory events ($formats) from $resolvedUrl"
                    _toastMessage.value = "Parsed ${parsedEvents.size} ForexFactory events"
                }
                .onFailure { err ->
                    _feedParseStatus.value = err.message ?: "Failed to parse ForexFactory feed"
                }
            _isParsingFeed.value = false
        }
    }

    fun parseRawForexFactoryFeed(
        rawPayload: String,
        sourceUrl: String = FundamentalIntelligenceEngine.FOREX_FACTORY_HOME_URL
    ) {
        marketDataService.parseDirectForexFactoryPayload(rawPayload, sourceUrl)
            .onSuccess { parsedEvents ->
                val nonFf = _newsItems.value.filterNot { it.source.equals("ForexFactory", ignoreCase = true) }
                _newsItems.value = (parsedEvents + nonFf)
                    .distinctBy { it.id }
                    .sortedWith(
                        compareByDescending<NewsEventItem> { it.riskLevel.ordinal }
                            .thenByDescending { it.publishedAtMillis }
                    )
                _lastParsedFeedSource.value = sourceUrl
                val formats = parsedEvents.mapNotNull { it.feedFormat.takeIf(String::isNotBlank) }.distinct().joinToString(", ")
                _feedParseStatus.value = "Parsed ${parsedEvents.size} ForexFactory events ($formats)"
                _toastMessage.value = "Parsed ${parsedEvents.size} ForexFactory events"
            }
            .onFailure { err ->
                _feedParseStatus.value = err.message ?: "Invalid ForexFactory feed payload"
            }
    }

    fun runAiMarketBrief() {
        viewModelScope.launch {
            _aiBriefState.value = DataUiState.Loading
            val quoteList = _quotes.value.values.toList()
            val news = _newsItems.value
            if (quoteList.isEmpty() && news.isEmpty()) {
                _aiBriefState.value = DataUiState.Error("Scan market data first so Gemini can analyze live metrics.")
                return@launch
            }
            geminiAdvisor.generateMarketBrief(quoteList, news, fundamentalSnapshot.value)
                .onSuccess { _aiBriefState.value = DataUiState.Success(it) }
                .onFailure { _aiBriefState.value = DataUiState.Error(it.localizedMessage ?: "AI market brief failed") }
        }
    }

    fun runAiSignalDeepDive(symbol: String, existingSignalId: String? = null) {
        viewModelScope.launch {
            val quote = _quotes.value[symbol]
            val eval = _evaluations.value[symbol]
            if (quote == null || eval == null) {
                _aiSignalStream.value = AiStreamState.Error("Market candles for $symbol not loaded yet. Tap Refresh/Scan first.")
                return@launch
            }
            geminiAdvisor.streamSignalInterpretation(eval, quote).collect { state ->
                _aiSignalStream.value = state
                if (state is AiStreamState.Success && !existingSignalId.isNullOrBlank()) {
                    repository.updateSignalAiInterpretation(currentUserId, existingSignalId, state.text)
                }
            }
        }
    }

    fun runAiPerformanceReview(range: PerformanceRange) {
        viewModelScope.launch {
            _aiPerformanceReview.value = DataUiState.Loading
            val metrics = computePerformance(range)
            if (metrics.totalSignals == 0) {
                _aiPerformanceReview.value = DataUiState.Error("No signals recorded yet for ${range.label}. Run a market scan first.")
                return@launch
            }
            geminiAdvisor.generatePerformanceReview(metrics)
                .onSuccess { _aiPerformanceReview.value = DataUiState.Success(it) }
                .onFailure { _aiPerformanceReview.value = DataUiState.Error(it.localizedMessage ?: "AI review failed") }
        }
    }

    fun runBacktest(params: BacktestParams) {
        if (_isBacktesting.value) return
        viewModelScope.launch {
            _isBacktesting.value = true
            _backtestError.value = null
            try {
                val allInsts = (instrumentsState.value as? DataUiState.Success)?.data.orEmpty() +
                    MarketCatalog.defaultInstruments(currentUserId)
                val inst = allInsts.firstOrNull { it.symbol == params.symbol }
                    ?: InstrumentConfig(symbol = params.symbol, name = params.symbol, category = params.category.name)

                val quoteRes = marketDataService.fetchCandlesAndQuote(inst, params.timeframe, 400)
                quoteRes.onSuccess { quote ->
                    val result = BacktestEngine.runBacktest(
                        params = params,
                        rawCandles = quote.candles,
                        demoData = quote.demoData,
                        providerName = quote.providerName
                    )
                    _backtestResult.value = result
                    repository.saveBacktestRun(
                        currentUserId,
                        BacktestRun(
                            userId = currentUserId,
                            symbol = params.symbol,
                            category = params.category.name,
                            timeframe = params.timeframe.code,
                            strategyName = params.strategyName,
                            inSampleSplitPct = params.inSampleSplitPct.toLong(),
                            feeBps = params.feeBps,
                            slippageBps = params.slippageBps,
                            totalTrades = result.totalTrades.toLong(),
                            winRatePct = result.outOfSampleWinRatePct,
                            profitFactor = result.outOfSampleProfitFactor,
                            maxDrawdownPct = result.maxDrawdownPct,
                            expectancyR = result.expectancyR,
                            finalEquity = result.finalEquity,
                            demoData = result.demoData
                        )
                    )
                    _toastMessage.value = "Backtest ready: ${result.totalTrades} trades on ${params.symbol}"
                }.onFailure { err ->
                    _backtestError.value = err.message ?: "Failed to load historical candles"
                }
            } finally {
                _isBacktesting.value = false
            }
        }
    }

    fun runMultiMarketBacktest(symbols: List<String>, baseParams: BacktestParams) {
        if (_isBacktesting.value || symbols.isEmpty()) return
        viewModelScope.launch {
            _isBacktesting.value = true
            _backtestError.value = null
            try {
                val allInsts = (instrumentsState.value as? DataUiState.Success)?.data.orEmpty() +
                    MarketCatalog.defaultInstruments(currentUserId)
                val targetInsts = symbols.distinct().take(6).map { sym ->
                    allInsts.firstOrNull { it.symbol == sym }
                        ?: InstrumentConfig(symbol = sym, name = sym, category = baseParams.category.name)
                }

                val results = coroutineScope {
                    targetInsts.map { inst ->
                        async {
                            val quote = marketDataService.fetchCandlesAndQuote(inst, baseParams.timeframe, 400).getOrNull()
                            if (quote != null && quote.candles.isNotEmpty()) {
                                val p = baseParams.copy(symbol = inst.symbol, category = inst.marketCategory)
                                BacktestEngine.runBacktest(
                                    params = p,
                                    rawCandles = quote.candles,
                                    demoData = quote.demoData,
                                    providerName = quote.providerName
                                )
                            } else null
                        }
                    }.awaitAll().filterNotNull()
                }

                if (results.isEmpty()) {
                    _backtestError.value = "Historical price data unavailable for selected markets. Enable DEMO MODE or verify network."
                } else {
                    val report = BacktestEngine.aggregateMultiMarketReport(
                        strategyName = baseParams.strategyName,
                        timeframe = baseParams.timeframe,
                        results = results
                    )
                    _multiMarketBacktestReport.value = report
                    _backtestResult.value = results.maxByOrNull { it.outOfSampleProfitFactor } ?: results.first()
                    results.forEach { res ->
                        repository.saveBacktestRun(
                            currentUserId,
                            BacktestRun(
                                userId = currentUserId,
                                symbol = res.params.symbol,
                                category = res.params.category.name,
                                timeframe = res.params.timeframe.code,
                                strategyName = res.params.strategyName,
                                inSampleSplitPct = res.params.inSampleSplitPct.toLong(),
                                feeBps = res.params.feeBps,
                                slippageBps = res.params.slippageBps,
                                totalTrades = res.totalTrades.toLong(),
                                winRatePct = res.outOfSampleWinRatePct,
                                profitFactor = res.outOfSampleProfitFactor,
                                maxDrawdownPct = res.maxDrawdownPct,
                                expectancyR = res.expectancyR,
                                finalEquity = res.finalEquity,
                                demoData = res.demoData
                            )
                        )
                    }
                    _toastMessage.value = "Multi-market simulation complete: ${results.size} assets, ${report.totalTrades} trades"
                }
            } finally {
                _isBacktesting.value = false
            }
        }
    }

    fun computePerformance(range: PerformanceRange): PerformanceMetrics =
        PerformanceCalculator.calculate(currentSignalsList(), range)

    fun evaluatePortfolioRisk(): RiskEngine.RiskGateReport {
        val now = System.currentTimeMillis()
        val hasHighNews = _newsItems.value.any { item ->
            val inWindow = if (item.source == "ForexFactory") {
                kotlin.math.abs(item.publishedAtMillis - now) <= 4L * 3600L * 1000L
            } else true
            item.riskLevel.name == "HIGH" && inWindow
        }
        return RiskEngine.evaluatePortfolioRisk(
            profile = (profileState.value as? DataUiState.Success)?.data ?: UserProfile(userId = currentUserId),
            signals = currentSignalsList(),
            hasHighImpactNews = hasHighNews,
            nowMillis = now
        )
    }

    fun evaluateVolatilityAlerts(): List<RiskEngine.VolatilityAlertEvent> {
        val profile = (profileState.value as? DataUiState.Success)?.data ?: UserProfile(userId = currentUserId)
        return com.example.engine.AlertPolicyEngine.activeFilteredVolatilityAlerts(_evaluations.value, profile)
    }

    fun previewAudioTone(tone: com.example.engine.AudioAlertTone, volumePct: Int) {
        com.example.scanner.AudioAlertPlayer.playTone(
            tone = tone,
            volumePct = volumePct,
            isVolatility = tone == com.example.engine.AudioAlertTone.URGENT_ALERT,
            bypassCooldown = true
        )
    }

    fun testAlertAudioAndPush(isVolatilityTest: Boolean) {
        val profile = (profileState.value as? DataUiState.Success)?.data ?: UserProfile(userId = currentUserId)
        com.example.scanner.AudioAlertPlayer.playAlert(
            profile = profile,
            isVolatility = isVolatilityTest,
            bypassCooldown = true
        )
        val pushed = if (isVolatilityTest) {
            com.example.scanner.NotificationHelper.postVolatilitySpikeAlert(
                context = appContext,
                title = "Test Volatility Spike Alert",
                body = "ATR >= ${String.format(java.util.Locale.US, "%.2fx", profile.atrExpansionThreshold)} • BB Width >= ${String.format(java.util.Locale.US, "%.2fx", profile.bbExpansionThreshold)}",
                category = MarketCategory.CRYPTO
            )
        } else {
            com.example.scanner.NotificationHelper.postHighProbabilitySignalAlert(
                context = appContext,
                title = "Test High-Prob BUY Alert",
                body = "Score >= ${profile.minSignalConfidenceForPush}/100 • Audio >= ${profile.minSignalConfidenceForAudio}/100 • Min R:R ${String.format(java.util.Locale.US, "%.1f", profile.minSignalRrForAlert)}",
                category = MarketCategory.FOREX
            )
        }
        _toastMessage.value = if (pushed) {
            if (isVolatilityTest) "Played volatility audio & sent test push alert"
            else "Played signal chime & sent test push alert"
        } else {
            "Audio played. Enable OS Alerts permission to display system push banners."
        }
    }

    fun addCustomInstrument(symbol: String, name: String, category: MarketCategory, exchange: String, pipSize: Double) {
        viewModelScope.launch {
            repository.addCustomInstrument(currentUserId, symbol, name, category, exchange, pipSize)
                .onSuccess { _toastMessage.value = "Added $symbol to ${category.label} scanner" }
                .onFailure { _toastMessage.value = it.localizedMessage }
        }
    }

    fun toggleInstrumentEnabled(inst: InstrumentConfig) {
        viewModelScope.launch {
            repository.updateInstrumentFlags(currentUserId, inst.id, enabled = !inst.enabled)
        }
    }

    fun toggleInstrumentWatchlist(inst: InstrumentConfig) {
        viewModelScope.launch {
            repository.updateInstrumentFlags(currentUserId, inst.id, inWatchlist = !inst.inWatchlist)
        }
    }

    fun addToWatchlistBySymbol(symbol: String) {
        val inst = (instrumentsState.value as? DataUiState.Success)?.data?.firstOrNull { it.symbol == symbol } ?: return
        if (!inst.inWatchlist) {
            viewModelScope.launch {
                repository.updateInstrumentFlags(currentUserId, inst.id, inWatchlist = true)
                    .onSuccess { _toastMessage.value = "$symbol added to Watchlist" }
            }
        } else {
            _toastMessage.value = "$symbol is already in Watchlist"
        }
    }

    fun updateProfile(updates: Map<String, Any>) {
        viewModelScope.launch {
            repository.updateProfileFields(currentUserId, updates)
                .onSuccess {
                    if (updates.containsKey("scannerEnabled") || updates.containsKey("scanIntervalMinutes")) {
                        val enabled = (updates["scannerEnabled"] as? Boolean) ?: true
                        val mins = (updates["scanIntervalMinutes"] as? Number)?.toLong() ?: 30L
                        if (enabled) MarketScannerJobService.schedulePeriodicScan(appContext, mins)
                        else MarketScannerJobService.cancelPeriodicScan(appContext)
                    }
                    _toastMessage.value = "Settings saved"
                }
                .onFailure { _toastMessage.value = it.localizedMessage }
        }
    }

    fun markNotificationRead(id: String) {
        viewModelScope.launch {
            repository.markNotificationRead(currentUserId, id)
        }
    }

    fun saveCustomRule(rule: CustomScannerRule) {
        viewModelScope.launch {
            repository.saveCustomRule(currentUserId, rule)
                .onSuccess {
                    _toastMessage.value = "Saved automated scanner rule \"${rule.name}\""
                }
                .onFailure {
                    _toastMessage.value = it.localizedMessage ?: "Failed to save rule"
                }
        }
    }

    fun toggleCustomRuleEnabled(rule: CustomScannerRule, enabled: Boolean) {
        viewModelScope.launch {
            repository.toggleCustomRuleEnabled(currentUserId, rule.id, enabled)
                .onFailure { _toastMessage.value = it.localizedMessage }
        }
    }

    fun deleteCustomRule(rule: CustomScannerRule) {
        viewModelScope.launch {
            repository.deleteCustomRule(currentUserId, rule.id)
                .onSuccess { _toastMessage.value = "Deleted rule \"${rule.name}\"" }
                .onFailure { _toastMessage.value = it.localizedMessage }
        }
    }

    fun testCustomRuleMatches(ruleName: String, matches: List<CustomRuleMatch>) {
        if (matches.isEmpty()) {
            _toastMessage.value = "\"$ruleName\": 0 scanned assets match right now."
            return
        }
        val profile = (profileState.value as? DataUiState.Success)?.data ?: UserProfile(userId = currentUserId)
        com.example.scanner.AudioAlertPlayer.playAlert(profile, isVolatility = false, bypassCooldown = true)
        val first = matches.first()
        com.example.scanner.NotificationHelper.postCustomRuleAlert(
            context = appContext,
            title = "${first.symbol} • $ruleName",
            body = first.summary,
            category = first.category
        )
        _toastMessage.value = "\"$ruleName\" matched ${matches.size} asset(s): ${matches.take(3).joinToString(", ") { it.symbol }}"
    }

    fun autoJournalSignal(signal: TradingSignal) {
        viewModelScope.launch {
            val quoteCandles = _quotes.value[signal.symbol]?.candles.orEmpty()
            val snapB64 = withContext(Dispatchers.Default) {
                ExecutionSnapshotGenerator.renderExecutionSnapshotBase64(
                    symbol = signal.symbol,
                    direction = signal.direction,
                    timeframe = signal.timeframe,
                    entryPrice = signal.entryPrice,
                    exitPrice = signal.exitPrice,
                    stopLoss = signal.stopLoss,
                    takeProfit = signal.takeProfit2,
                    candles = quoteCandles,
                    outcomeLabel = signal.signalStatus.label
                )
            }
            val entry = TradeJournalEngine.buildEntryFromSignal(
                userId = currentUserId,
                signal = signal,
                screenshotBase64 = snapB64,
                autoCaptured = true
            )
            repository.saveJournalEntry(currentUserId, entry)
                .onSuccess { _toastMessage.value = "Auto-journaled ${signal.symbol} with execution snapshot" }
                .onFailure { _toastMessage.value = it.localizedMessage ?: "Failed to save journal entry" }
        }
    }

    fun saveManualJournalEntry(entry: TradeJournalEntry, autoCaptureChartIfMissing: Boolean = true) {
        viewModelScope.launch {
            val finalEntry = if (autoCaptureChartIfMissing && entry.screenshotBase64.isNullOrBlank()) {
                val candles = _quotes.value[entry.symbol]?.candles.orEmpty()
                val snapB64 = withContext(Dispatchers.Default) {
                    ExecutionSnapshotGenerator.renderExecutionSnapshotBase64(
                        symbol = entry.symbol,
                        direction = entry.direction,
                        timeframe = entry.timeframe,
                        entryPrice = entry.entryPrice,
                        exitPrice = entry.exitPrice,
                        stopLoss = entry.stopLoss,
                        takeProfit = entry.takeProfit,
                        candles = candles,
                        outcomeLabel = entry.tradeOutcome.label
                    )
                }
                val newScore = TradeJournalEngine.computeDisciplineScore(
                    outcome = entry.tradeOutcome,
                    emotion = entry.emotion,
                    tags = entry.psychologyTags,
                    hasScreenshot = !snapB64.isNullOrBlank(),
                    achievedR = entry.achievedR
                ).toLong()
                entry.copy(
                    screenshotBase64 = snapB64,
                    screenshotSource = if (!snapB64.isNullOrBlank()) ScreenshotSource.AUTO_CHART.name else ScreenshotSource.NONE.name,
                    disciplineScore = newScore
                )
            } else entry

            repository.saveJournalEntry(currentUserId, finalEntry)
                .onSuccess { _toastMessage.value = "Saved trade journal entry for ${finalEntry.symbol}" }
                .onFailure { _toastMessage.value = it.localizedMessage ?: "Failed to save journal entry" }
        }
    }

    fun updateJournalPsychology(
        entry: TradeJournalEntry,
        emotion: EmotionState,
        tags: List<String>,
        notes: String
    ) {
        viewModelScope.launch {
            val cleanTags = tags.filter { it.isNotBlank() }.distinct().take(10)
            val newScore = TradeJournalEngine.computeDisciplineScore(
                outcome = entry.tradeOutcome,
                emotion = emotion,
                tags = cleanTags,
                hasScreenshot = !entry.screenshotBase64.isNullOrBlank(),
                achievedR = entry.achievedR
            ).toLong()
            repository.updateJournalEntryFields(
                userId = currentUserId,
                entryId = entry.id,
                updates = mapOf(
                    "emotionState" to emotion.name,
                    "psychologyTags" to cleanTags,
                    "notes" to notes.take(1500),
                    "disciplineScore" to newScore
                )
            ).onSuccess {
                _toastMessage.value = "Updated psychology tags & discipline score ($newScore/100)"
            }.onFailure {
                _toastMessage.value = it.localizedMessage
            }
        }
    }

    fun attachScreenshotFromUri(entry: TradeJournalEntry, uri: Uri) {
        viewModelScope.launch {
            val b64 = withContext(Dispatchers.IO) {
                ExecutionSnapshotGenerator.encodeUriToCompressedBase64(appContext, uri)
            }
            if (b64.isNullOrBlank()) {
                _toastMessage.value = "Could not process selected screenshot image"
                return@launch
            }
            val newScore = TradeJournalEngine.computeDisciplineScore(
                outcome = entry.tradeOutcome,
                emotion = entry.emotion,
                tags = entry.psychologyTags,
                hasScreenshot = true,
                achievedR = entry.achievedR
            ).toLong()
            repository.updateJournalEntryFields(
                userId = currentUserId,
                entryId = entry.id,
                updates = mapOf(
                    "screenshotBase64" to b64,
                    "screenshotSource" to ScreenshotSource.PHOTO_PICKER.name,
                    "disciplineScore" to newScore
                )
            ).onSuccess {
                _toastMessage.value = "Execution screenshot uploaded to journal"
            }.onFailure {
                _toastMessage.value = it.localizedMessage
            }
        }
    }

    fun autoCaptureChartForEntry(entry: TradeJournalEntry) {
        viewModelScope.launch {
            val candles = _quotes.value[entry.symbol]?.candles.orEmpty()
            val b64 = withContext(Dispatchers.Default) {
                ExecutionSnapshotGenerator.renderExecutionSnapshotBase64(
                    symbol = entry.symbol,
                    direction = entry.direction,
                    timeframe = entry.timeframe,
                    entryPrice = entry.entryPrice,
                    exitPrice = entry.exitPrice,
                    stopLoss = entry.stopLoss,
                    takeProfit = entry.takeProfit,
                    candles = candles,
                    outcomeLabel = entry.tradeOutcome.label
                )
            }
            if (b64.isNullOrBlank()) {
                _toastMessage.value = "Failed to generate chart snapshot"
                return@launch
            }
            val newScore = TradeJournalEngine.computeDisciplineScore(
                outcome = entry.tradeOutcome,
                emotion = entry.emotion,
                tags = entry.psychologyTags,
                hasScreenshot = true,
                achievedR = entry.achievedR
            ).toLong()
            repository.updateJournalEntryFields(
                userId = currentUserId,
                entryId = entry.id,
                updates = mapOf(
                    "screenshotBase64" to b64,
                    "screenshotSource" to ScreenshotSource.AUTO_CHART.name,
                    "disciplineScore" to newScore
                )
            ).onSuccess {
                _toastMessage.value = "Captured execution chart snapshot"
            }
        }
    }

    fun runAiJournalEntryReview(entry: TradeJournalEntry) {
        if (_reviewingJournalEntryId.value != null) return
        viewModelScope.launch {
            _reviewingJournalEntryId.value = entry.id
            try {
                val bitmap = withContext(Dispatchers.Default) {
                    ExecutionSnapshotGenerator.decodeBase64Bitmap(entry.screenshotBase64)
                }
                geminiAdvisor.reviewJournalEntry(entry, bitmap)
                    .onSuccess { review ->
                        repository.updateJournalEntryFields(
                            userId = currentUserId,
                            entryId = entry.id,
                            updates = mapOf(
                                "aiSetupGrade" to review.setupGrade,
                                "aiPostTradeCritique" to review.critique
                            )
                        )
                        _toastMessage.value = "Gemini graded ${entry.symbol}: ${review.setupGrade}"
                    }
                    .onFailure { err ->
                        _toastMessage.value = err.localizedMessage ?: "AI screenshot review failed"
                    }
            } finally {
                _reviewingJournalEntryId.value = null
            }
        }
    }

    fun runAiJournalCohortReview() {
        viewModelScope.launch {
            val entries = (journalEntriesState.value as? DataUiState.Success)?.data.orEmpty()
            if (entries.isEmpty()) {
                _aiJournalCohortReview.value = DataUiState.Error("Log or auto-capture at least 1 trade first.")
                return@launch
            }
            _aiJournalCohortReview.value = DataUiState.Loading
            val report = journalAnalytics.value
            geminiAdvisor.generateJournalCohortReview(report, entries)
                .onSuccess { _aiJournalCohortReview.value = DataUiState.Success(it) }
                .onFailure { _aiJournalCohortReview.value = DataUiState.Error(it.localizedMessage ?: "AI behavioral audit failed") }
        }
    }

    fun deleteJournalEntry(entry: TradeJournalEntry) {
        viewModelScope.launch {
            repository.deleteJournalEntry(currentUserId, entry.id)
                .onSuccess { _toastMessage.value = "Deleted ${entry.symbol} journal entry" }
                .onFailure { _toastMessage.value = it.localizedMessage }
        }
    }

    fun selectPattern(pattern: DetectedPattern?) {
        _selectedPattern.value = pattern
        _aiPatternAudit.value = null
    }

    fun toggleDashboardPatternOverlay() {
        _showDashboardPatternOverlay.value = !_showDashboardPatternOverlay.value
    }

    fun runAiPatternAudit(pattern: DetectedPattern) {
        _selectedPattern.value = pattern
        viewModelScope.launch {
            _aiPatternAudit.value = DataUiState.Loading
            val candles = _quotes.value[pattern.symbol]?.candles.orEmpty()
            val bmp = withContext(Dispatchers.Default) {
                ExecutionSnapshotGenerator.renderPatternBitmap(candles, pattern)
            }
            geminiAdvisor.analyzePatternStructure(
                pattern = pattern,
                snapshot = patternScannerSnapshot.value,
                chartBitmap = bmp
            ).onSuccess { audit ->
                _aiPatternAudit.value = DataUiState.Success(audit)
            }.onFailure { err ->
                _aiPatternAudit.value = DataUiState.Error(err.localizedMessage ?: "AI pattern verification failed")
            }
        }
    }

    fun saveProviderApiKey(providerCode: String, key: String) {
        viewModelScope.launch {
            secretsStore.saveApiKey(providerCode, key)
            val hasKey = key.isNotBlank()
            repository.updateProviderStatus(
                userId = currentUserId,
                providerCode = providerCode,
                enabled = hasKey,
                hasApiKey = hasKey,
                lastStatus = if (hasKey) "Key saved locally; tap Test" else "API key cleared"
            )
            _toastMessage.value = if (hasKey) "$providerCode key saved locally" else "$providerCode key cleared"
        }
    }

    fun testProvider(providerCode: String) {
        viewModelScope.launch {
            val res = marketDataService.testProviderConnection(providerCode)
            repository.updateProviderStatus(
                userId = currentUserId,
                providerCode = providerCode,
                enabled = res.ok,
                lastLatencyMs = res.latencyMs,
                lastStatus = res.message
            )
            _toastMessage.value = "$providerCode: ${res.message}"
        }
    }

    fun toggleDemoMode(enabled: Boolean) {
        viewModelScope.launch {
            secretsStore.setDemoMode(enabled)
            _toastMessage.value = if (enabled) "DEMO MODE enabled (labeled sample data)" else "Live Provider Mode enabled"
            runManualScan(ScanType.MANUAL)
        }
    }

    private fun currentSignalsList(): List<TradingSignal> =
        (signalsState.value as? DataUiState.Success)?.data ?: emptyList()

    private fun <T> wrapFirestoreFlow(
        source: Flow<T>,
        name: String,
        initialFallback: T
    ): StateFlow<DataUiState<T>> = source
        .map<T, DataUiState<T>> { DataUiState.Success(it) }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val root = firestoreError ?: error
            Log.w("GodmodeVM", "Error observing $name", root)
            emit(DataUiState.Error(root.message ?: "Failed to load $name"))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = DataUiState.Loading
        )
}
