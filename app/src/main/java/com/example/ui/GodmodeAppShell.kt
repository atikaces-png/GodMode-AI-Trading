package com.example.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.automirrored.filled.ShowChart
import androidx.compose.material.icons.filled.Analytics
import androidx.compose.material.icons.filled.Api
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.CandlestickChart
import androidx.compose.material.icons.filled.CurrencyBitcoin
import androidx.compose.material.icons.filled.CurrencyExchange
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.TrackChanges
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationDrawerItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.credentials.CredentialManager
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.R
import com.example.ai.GeminiTradingAdvisor
import com.example.data.firebase.GodmodeRepository
import com.example.data.market.MarketDataService
import com.example.data.market.ProviderSecretsStore
import com.example.firebase.signOutUser
import com.example.model.MarketCategory
import com.example.model.PerformanceRange
import com.example.model.ScanType
import com.example.model.Timeframe
import com.example.model.TradingSignal
import com.example.model.UserProfile
import com.example.ui.components.SignalAnalysisBottomSheet
import com.example.ui.components.StatusPill
import com.example.ui.screens.AiMarketAnalysisScreen
import com.example.ui.screens.ApiIntegrationsScreen
import com.example.ui.screens.BacktestingScreen
import com.example.ui.screens.DashboardScreen
import com.example.ui.screens.LiveSignalsScreen
import com.example.ui.screens.MarketCategoryScannerScreen
import com.example.ui.screens.NotificationsScreen
import com.example.ui.screens.PatternRecognitionScreen
import com.example.ui.screens.PerformanceAnalyticsScreen
import com.example.ui.screens.RiskManagementScreen
import com.example.ui.screens.SignalHistoryScreen
import com.example.ui.screens.SignalResultsScreen
import com.example.ui.screens.TradeJournalScreen
import com.example.ui.screens.UserSettingsScreen
import com.example.ui.screens.WatchlistScreen
import com.example.ui.theme.AiCyanAccent
import com.example.ui.theme.GodmodeAiTheme
import com.example.ui.theme.SignalBuyEmerald
import com.example.ui.theme.SignalWarnAmber
import com.example.ui.viewmodel.DataUiState
import com.example.ui.viewmodel.GodmodeViewModel
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.launch

enum class TerminalPage(
    val route: String,
    val title: String,
    val shortLabel: String,
    val section: String,
    val icon: ImageVector
) {
    DASHBOARD("dashboard", "Dashboard", "Home", "CORE TERMINAL", Icons.Default.Dashboard),
    LIVE_SIGNALS("live_signals", "Live Signals", "Signals", "CORE TERMINAL", Icons.Default.CandlestickChart),
    AI_ANALYSIS("ai_analysis", "Fundamental & AI Intel", "Intel", "CORE TERMINAL", Icons.Default.AutoAwesome),
    FOREX_SCANNER("forex_scanner", "Forex Scanner", "Forex", "MARKET SCANNERS", Icons.Default.CurrencyExchange),
    CRYPTO_SCANNER("crypto_scanner", "Crypto Scanner", "Crypto", "MARKET SCANNERS", Icons.Default.CurrencyBitcoin),
    STOCK_SCANNER("stock_scanner", "Stock Scanner", "Stocks", "MARKET SCANNERS", Icons.AutoMirrored.Filled.ShowChart),
    WATCHLIST("watchlist", "Watchlist", "Watchlist", "MARKET SCANNERS", Icons.Default.Bookmark),
    SIGNAL_HISTORY("signal_history", "Signal History", "History", "INTELLIGENCE & LEDGER", Icons.Default.History),
    SIGNAL_RESULTS("signal_results", "Signal Results", "Results", "INTELLIGENCE & LEDGER", Icons.Default.TrackChanges),
    BACKTESTING("backtesting", "Backtesting", "Backtest", "INTELLIGENCE & LEDGER", Icons.Default.Science),
    PERFORMANCE("performance", "Performance Analytics", "Stats", "INTELLIGENCE & LEDGER", Icons.Default.Analytics),
    PATTERN_RECOGNITION("pattern_recognition", "AI Pattern Scanner", "Patterns", "INTELLIGENCE & LEDGER", Icons.Default.Hub),
    TRADE_JOURNAL("trade_journal", "AI Trade Journal", "Journal", "INTELLIGENCE & LEDGER", Icons.AutoMirrored.Filled.MenuBook),
    RISK("risk_management", "Risk Management", "Risk", "RISK & SYSTEM", Icons.Default.Shield),
    NOTIFICATIONS("notifications", "Notifications", "Alerts", "RISK & SYSTEM", Icons.Default.Notifications),
    API_INTEGRATIONS("api_integrations", "API Integrations", "APIs", "RISK & SYSTEM", Icons.Default.Api),
    SETTINGS("settings", "User Settings", "Settings", "RISK & SYSTEM", Icons.Default.Settings)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GodmodeTerminalRoot(
    user: FirebaseUser
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember { CredentialManager.create(context) }

    val viewModel: GodmodeViewModel = viewModel(
        key = user.uid,
        factory = viewModelFactory {
            initializer {
                val appCtx = context.applicationContext
                val db = FirebaseFirestore.getInstance(appCtx.getString(R.string.firestore_database_id))
                val repo = GodmodeRepository(db)
                val secrets = ProviderSecretsStore(appCtx)
                val marketData = MarketDataService(secrets)
                val advisor = GeminiTradingAdvisor()
                GodmodeViewModel(appCtx, user.uid, user, repo, secrets, marketData, advisor)
            }
        }
    )

    val profileState by viewModel.profileState.collectAsStateWithLifecycle()
    val instrumentsState by viewModel.instrumentsState.collectAsStateWithLifecycle()
    val signalsState by viewModel.signalsState.collectAsStateWithLifecycle()
    val backtestsState by viewModel.backtestsState.collectAsStateWithLifecycle()
    val scanLogsState by viewModel.scanLogsState.collectAsStateWithLifecycle()
    val notificationsState by viewModel.notificationsState.collectAsStateWithLifecycle()
    val providersState by viewModel.providersState.collectAsStateWithLifecycle()
    val customRulesState by viewModel.customRulesState.collectAsStateWithLifecycle()
    val journalEntriesState by viewModel.journalEntriesState.collectAsStateWithLifecycle()
    val journalAnalytics by viewModel.journalAnalytics.collectAsStateWithLifecycle()
    val reviewingJournalEntryId by viewModel.reviewingJournalEntryId.collectAsStateWithLifecycle()
    val aiJournalCohortReview by viewModel.aiJournalCohortReview.collectAsStateWithLifecycle()
    val scannerPrefs by viewModel.localScannerPrefs.collectAsStateWithLifecycle()

    val quotes by viewModel.quotes.collectAsStateWithLifecycle()
    val evaluations by viewModel.evaluations.collectAsStateWithLifecycle()
    val selectedSymbol by viewModel.selectedSymbol.collectAsStateWithLifecycle()
    val selectedTimeframe by viewModel.selectedTimeframe.collectAsStateWithLifecycle()
    val isScanning by viewModel.isScanning.collectAsStateWithLifecycle()
    val scanError by viewModel.scanBannerError.collectAsStateWithLifecycle()
    val newsItems by viewModel.newsItems.collectAsStateWithLifecycle()
    val newsError by viewModel.newsError.collectAsStateWithLifecycle()
    val fundamentalSnapshot by viewModel.fundamentalSnapshot.collectAsStateWithLifecycle()
    val sentimentSnapshot by viewModel.sentimentSnapshot.collectAsStateWithLifecycle()
    val correlationMatrix by viewModel.correlationMatrix.collectAsStateWithLifecycle()
    val correlationPreset by viewModel.correlationPreset.collectAsStateWithLifecycle()
    val correlationLookback by viewModel.correlationLookback.collectAsStateWithLifecycle()
    val isRefreshingCorrelation by viewModel.isRefreshingCorrelation.collectAsStateWithLifecycle()
    val volatilityHeatmap by viewModel.volatilityHeatmap.collectAsStateWithLifecycle()
    val patternSnapshot by viewModel.patternScannerSnapshot.collectAsStateWithLifecycle()
    val selectedPattern by viewModel.selectedPattern.collectAsStateWithLifecycle()
    val showDashboardPatternOverlay by viewModel.showDashboardPatternOverlay.collectAsStateWithLifecycle()
    val aiPatternAudit by viewModel.aiPatternAudit.collectAsStateWithLifecycle()
    val isParsingFeed by viewModel.isParsingFeed.collectAsStateWithLifecycle()
    val feedParseStatus by viewModel.feedParseStatus.collectAsStateWithLifecycle()
    val aiBriefState by viewModel.aiBriefState.collectAsStateWithLifecycle()
    val aiSignalStream by viewModel.aiSignalStream.collectAsStateWithLifecycle()
    val aiPerformanceReview by viewModel.aiPerformanceReview.collectAsStateWithLifecycle()
    val backtestResult by viewModel.backtestResult.collectAsStateWithLifecycle()
    val multiMarketBacktestReport by viewModel.multiMarketBacktestReport.collectAsStateWithLifecycle()
    val isBacktesting by viewModel.isBacktesting.collectAsStateWithLifecycle()
    val backtestError by viewModel.backtestError.collectAsStateWithLifecycle()
    val countdownLabel by viewModel.countdownLabel.collectAsStateWithLifecycle()
    val toastMessage by viewModel.toastMessage.collectAsStateWithLifecycle()

    val profile = (profileState as? DataUiState.Success)?.data ?: UserProfile(userId = user.uid)
    val instruments = (instrumentsState as? DataUiState.Success)?.data ?: emptyList()
    val signals = (signalsState as? DataUiState.Success)?.data ?: emptyList()
    val backtests = (backtestsState as? DataUiState.Success)?.data ?: emptyList()
    val scanLogs = (scanLogsState as? DataUiState.Success)?.data ?: emptyList()
    val notifications = (notificationsState as? DataUiState.Success)?.data ?: emptyList()
    val providers = (providersState as? DataUiState.Success)?.data ?: emptyList()
    val customRules = (customRulesState as? DataUiState.Success)?.data ?: emptyList()
    val journalEntries = (journalEntriesState as? DataUiState.Success)?.data ?: emptyList()

    var currentPage by remember { mutableStateOf(TerminalPage.DASHBOARD) }
    var selectedRange by remember { mutableStateOf(PerformanceRange.DAYS_30) }
    var inspectedSignal by remember { mutableStateOf<TradingSignal?>(null) }

    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(toastMessage) {
        if (toastMessage != null) {
            snackbarHostState.showSnackbar(toastMessage!!)
            viewModel.clearToast()
        }
    }

    if (currentPage != TerminalPage.DASHBOARD) {
        BackHandler { currentPage = TerminalPage.DASHBOARD }
    }

    val unreadNotifs = notifications.count { !it.readFlag }
    val primaryNavPages = listOf(
        TerminalPage.DASHBOARD,
        TerminalPage.LIVE_SIGNALS,
        TerminalPage.AI_ANALYSIS,
        TerminalPage.BACKTESTING,
        TerminalPage.PERFORMANCE
    )

    GodmodeAiTheme(darkTheme = profile.darkTheme) {
        ModalNavigationDrawer(
            drawerState = drawerState,
            drawerContent = {
                ModalDrawerSheet(
                    drawerContainerColor = MaterialTheme.colorScheme.surface
                ) {
                    Column(
                        modifier = Modifier
                            .verticalScroll(rememberScrollState())
                            .padding(vertical = 14.dp, horizontal = 10.dp)
                    ) {
                        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {
                            Text(
                                "GODMODE AI",
                                style = MaterialTheme.typography.headlineMedium,
                                color = SignalBuyEmerald
                            )
                            Text(
                                "Quantitative Multi-Market Terminal",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        HorizontalDivider(
                            color = MaterialTheme.colorScheme.outlineVariant,
                            modifier = Modifier.padding(vertical = 8.dp)
                        )
                        val sections = remember { TerminalPage.entries.groupBy { it.section } }
                        sections.forEach { (sectionTitle, pages) ->
                            Text(
                                text = sectionTitle,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    letterSpacing = 1.1.sp,
                                    fontWeight = FontWeight.SemiBold
                                ),
                                color = AiCyanAccent.copy(alpha = 0.85f),
                                modifier = Modifier.padding(start = 14.dp, top = 10.dp, bottom = 4.dp)
                            )
                            pages.forEach { page ->
                                val isSelected = currentPage == page
                                NavigationDrawerItem(
                                    label = {
                                        Text(
                                            text = page.title,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    },
                                    icon = { Icon(page.icon, contentDescription = page.title, modifier = Modifier.size(20.dp)) },
                                    selected = isSelected,
                                    onClick = {
                                        currentPage = page
                                        scope.launch { drawerState.close() }
                                    },
                                    colors = NavigationDrawerItemDefaults.colors(
                                        selectedContainerColor = SignalBuyEmerald.copy(alpha = 0.14f),
                                        selectedIconColor = SignalBuyEmerald,
                                        selectedTextColor = SignalBuyEmerald,
                                        unselectedContainerColor = Color.Transparent,
                                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                        unselectedTextColor = MaterialTheme.colorScheme.onSurface
                                    ),
                                    modifier = Modifier.testTag("drawer_${page.route}")
                                )
                            }
                        }
                    }
                }
            }
        ) {
            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val isWide = maxWidth >= 600.dp

                Scaffold(
                    contentWindowInsets = WindowInsets.safeDrawing,
                    snackbarHost = { SnackbarHost(snackbarHostState) },
                    topBar = {
                        TopAppBar(
                            colors = TopAppBarDefaults.topAppBarColors(
                                containerColor = MaterialTheme.colorScheme.background
                            ),
                            navigationIcon = {
                                IconButton(
                                    onClick = { scope.launch { drawerState.open() } },
                                    modifier = Modifier.testTag("open_drawer_button")
                                ) {
                                    Icon(Icons.Default.Menu, "All Terminal Modules")
                                }
                            },
                            title = {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = currentPage.title,
                                        style = MaterialTheme.typography.titleLarge,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    StatusPill(
                                        text = if (scannerPrefs.demoModeEnabled) "DEMO" else "PAPER",
                                        fg = if (scannerPrefs.demoModeEnabled) SignalWarnAmber else AiCyanAccent,
                                        bg = (if (scannerPrefs.demoModeEnabled) SignalWarnAmber else AiCyanAccent).copy(alpha = 0.14f)
                                    )
                                }
                            },
                            actions = {
                                IconButton(onClick = { currentPage = TerminalPage.NOTIFICATIONS }) {
                                    BadgedBox(
                                        badge = {
                                            if (unreadNotifs > 0) {
                                                Badge { Text("$unreadNotifs", style = MaterialTheme.typography.labelSmall) }
                                            }
                                        }
                                    ) {
                                        Icon(Icons.Default.Notifications, "Notifications")
                                    }
                                }
                            }
                        )
                    },
                    bottomBar = {
                        if (!isWide) {
                            NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                                primaryNavPages.forEach { page ->
                                    val isSelected = currentPage == page
                                    NavigationBarItem(
                                        selected = isSelected,
                                        onClick = { currentPage = page },
                                        icon = { Icon(page.icon, page.title, modifier = Modifier.size(20.dp)) },
                                        label = {
                                            Text(
                                                text = page.shortLabel,
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                                maxLines = 1,
                                                softWrap = false,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        },
                                        modifier = Modifier.testTag("nav_${page.route}")
                                    )
                                }
                            }
                        }
                    }
                ) { innerPadding ->
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                    ) {
                        if (isWide) {
                            NavigationRail(containerColor = MaterialTheme.colorScheme.surface) {
                                primaryNavPages.forEach { page ->
                                    val isSelected = currentPage == page
                                    NavigationRailItem(
                                        selected = isSelected,
                                        onClick = { currentPage = page },
                                        icon = { Icon(page.icon, page.title) },
                                        label = {
                                            Text(
                                                text = page.shortLabel,
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                                maxLines = 1,
                                                softWrap = false,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    )
                                }
                            }
                        }

                        Box(modifier = Modifier.weight(1f).fillMaxSize()) {
                            val metrics = remember(signals, selectedRange) {
                                viewModel.computePerformance(selectedRange)
                            }
                            when (currentPage) {
                                TerminalPage.DASHBOARD -> DashboardScreen(
                                    signals = signals,
                                    quotes = quotes,
                                    evaluations = evaluations,
                                    sentimentSnapshot = sentimentSnapshot,
                                    correlationSnapshot = correlationMatrix,
                                    correlationPreset = correlationPreset,
                                    correlationLookback = correlationLookback,
                                    isRefreshingCorrelation = isRefreshingCorrelation,
                                    volatilityHeatmap = volatilityHeatmap,
                                    patternSnapshot = patternSnapshot,
                                    showPatternOverlay = showDashboardPatternOverlay,
                                    activeCustomRulesCount = customRules.count { it.enabled },
                                    journalEntryCount = journalEntries.size,
                                    selectedSymbol = selectedSymbol,
                                    selectedTimeframe = selectedTimeframe,
                                    metrics = metrics,
                                    scannerPrefs = scannerPrefs,
                                    countdownLabel = countdownLabel,
                                    isScanning = isScanning,
                                    scanError = scanError,
                                    onScanNow = { viewModel.runManualScan(ScanType.MANUAL) },
                                    onEnableDemoMode = { viewModel.toggleDemoMode(true) },
                                    onSelectSymbol = { sym, tf -> viewModel.selectInstrument(sym, tf) },
                                    onTogglePatternOverlay = { viewModel.toggleDashboardPatternOverlay() },
                                    onSelectCorrelationPreset = { viewModel.setCorrelationPreset(it) },
                                    onSelectCorrelationLookback = { viewModel.setCorrelationLookback(it) },
                                    onRefreshCorrelation = { viewModel.refreshCorrelationBenchmarks() },
                                    onOpenSignalDetail = { inspectedSignal = it },
                                    onAddWatchlist = { viewModel.addToWatchlistBySymbol(it) },
                                    onNavigateToRoute = { r ->
                                        currentPage = TerminalPage.entries.firstOrNull { it.route == r } ?: TerminalPage.DASHBOARD
                                    }
                                )
                                TerminalPage.LIVE_SIGNALS -> LiveSignalsScreen(
                                    signals = signals,
                                    onOpenSignalDetail = { inspectedSignal = it },
                                    onViewChart = { sym, tf ->
                                        viewModel.selectInstrument(sym, tf)
                                        currentPage = TerminalPage.DASHBOARD
                                    },
                                    onTrackResult = { currentPage = TerminalPage.SIGNAL_RESULTS },
                                    onAddWatchlist = { viewModel.addToWatchlistBySymbol(it) }
                                )
                                TerminalPage.FOREX_SCANNER -> MarketCategoryScannerScreen(
                                    category = MarketCategory.FOREX,
                                    instruments = instruments,
                                    quotes = quotes,
                                    evaluations = evaluations,
                                    isScanning = isScanning,
                                    onScanNow = { viewModel.runManualScan(ScanType.MANUAL) },
                                    onSelectSymbol = {
                                        viewModel.selectInstrument(it, selectedTimeframe)
                                        currentPage = TerminalPage.DASHBOARD
                                    },
                                    onToggleEnabled = { viewModel.toggleInstrumentEnabled(it) },
                                    onToggleWatchlist = { viewModel.toggleInstrumentWatchlist(it) },
                                    onAddCustomInstrument = { s, n, c, e, p -> viewModel.addCustomInstrument(s, n, c, e, p) }
                                )
                                TerminalPage.CRYPTO_SCANNER -> MarketCategoryScannerScreen(
                                    category = MarketCategory.CRYPTO,
                                    instruments = instruments,
                                    quotes = quotes,
                                    evaluations = evaluations,
                                    isScanning = isScanning,
                                    onScanNow = { viewModel.runManualScan(ScanType.MANUAL) },
                                    onSelectSymbol = {
                                        viewModel.selectInstrument(it, selectedTimeframe)
                                        currentPage = TerminalPage.DASHBOARD
                                    },
                                    onToggleEnabled = { viewModel.toggleInstrumentEnabled(it) },
                                    onToggleWatchlist = { viewModel.toggleInstrumentWatchlist(it) },
                                    onAddCustomInstrument = { s, n, c, e, p -> viewModel.addCustomInstrument(s, n, c, e, p) }
                                )
                                TerminalPage.STOCK_SCANNER -> MarketCategoryScannerScreen(
                                    category = MarketCategory.STOCK,
                                    instruments = instruments,
                                    quotes = quotes,
                                    evaluations = evaluations,
                                    isScanning = isScanning,
                                    onScanNow = { viewModel.runManualScan(ScanType.MANUAL) },
                                    onSelectSymbol = {
                                        viewModel.selectInstrument(it, selectedTimeframe)
                                        currentPage = TerminalPage.DASHBOARD
                                    },
                                    onToggleEnabled = { viewModel.toggleInstrumentEnabled(it) },
                                    onToggleWatchlist = { viewModel.toggleInstrumentWatchlist(it) },
                                    onAddCustomInstrument = { s, n, c, e, p -> viewModel.addCustomInstrument(s, n, c, e, p) }
                                )
                                TerminalPage.AI_ANALYSIS -> AiMarketAnalysisScreen(
                                    selectedSymbol = selectedSymbol,
                                    evaluation = evaluations[selectedSymbol],
                                    fundamentalSnapshot = fundamentalSnapshot,
                                    sentimentSnapshot = sentimentSnapshot,
                                    correlationSnapshot = correlationMatrix,
                                    correlationPreset = correlationPreset,
                                    correlationLookback = correlationLookback,
                                    isRefreshingCorrelation = isRefreshingCorrelation,
                                    isParsingFeed = isParsingFeed,
                                    feedParseStatus = feedParseStatus,
                                    aiBriefState = aiBriefState,
                                    newsItems = newsItems,
                                    newsError = newsError,
                                    onGenerateAiBrief = { viewModel.runAiMarketBrief() },
                                    onRefreshNews = { viewModel.refreshNews() },
                                    onFetchForexFactoryUrl = { viewModel.fetchAndParseForexFactoryFeed(it) },
                                    onParseRawForexFactoryFeed = { raw, url -> viewModel.parseRawForexFactoryFeed(raw, url) },
                                    onSelectCorrelationPreset = { viewModel.setCorrelationPreset(it) },
                                    onSelectCorrelationLookback = { viewModel.setCorrelationLookback(it) },
                                    onRefreshCorrelation = { viewModel.refreshCorrelationBenchmarks() }
                                )
                                TerminalPage.SIGNAL_HISTORY -> SignalHistoryScreen(
                                    signals = signals,
                                    onOpenSignalDetail = { inspectedSignal = it }
                                )
                                TerminalPage.SIGNAL_RESULTS -> SignalResultsScreen(
                                    signals = signals,
                                    isScanning = isScanning,
                                    onRefreshOutcomes = { viewModel.runManualScan(ScanType.MANUAL) },
                                    onOpenSignalDetail = { inspectedSignal = it },
                                    onAutoJournalSignal = {
                                        viewModel.autoJournalSignal(it)
                                        currentPage = TerminalPage.TRADE_JOURNAL
                                    }
                                )
                                TerminalPage.BACKTESTING -> BacktestingScreen(
                                    instruments = instruments,
                                    result = backtestResult,
                                    multiMarketReport = multiMarketBacktestReport,
                                    savedRuns = backtests,
                                    isRunning = isBacktesting,
                                    error = backtestError,
                                    onRunBacktest = { viewModel.runBacktest(it) },
                                    onRunMultiMarketBacktest = { syms, base -> viewModel.runMultiMarketBacktest(syms, base) }
                                )
                                TerminalPage.PERFORMANCE -> PerformanceAnalyticsScreen(
                                    selectedRange = selectedRange,
                                    onSelectRange = { selectedRange = it },
                                    metrics = metrics,
                                    savedBacktests = backtests,
                                    aiReviewState = aiPerformanceReview,
                                    onRunAiReview = { viewModel.runAiPerformanceReview(selectedRange) },
                                    correlationSnapshot = correlationMatrix,
                                    correlationPreset = correlationPreset,
                                    correlationLookback = correlationLookback,
                                    isRefreshingCorrelation = isRefreshingCorrelation,
                                    onSelectCorrelationPreset = { viewModel.setCorrelationPreset(it) },
                                    onSelectCorrelationLookback = { viewModel.setCorrelationLookback(it) },
                                    onRefreshCorrelation = { viewModel.refreshCorrelationBenchmarks() }
                                )
                                TerminalPage.PATTERN_RECOGNITION -> PatternRecognitionScreen(
                                    snapshot = patternSnapshot,
                                    quotes = quotes,
                                    evaluations = evaluations,
                                    selectedPattern = selectedPattern,
                                    aiAuditState = aiPatternAudit,
                                    isScanning = isScanning,
                                    onSelectPattern = { viewModel.selectPattern(it) },
                                    onOpenOnDashboardChart = { pat ->
                                        viewModel.selectInstrument(pat.symbol, pat.timeframe)
                                        if (!showDashboardPatternOverlay) viewModel.toggleDashboardPatternOverlay()
                                        currentPage = TerminalPage.DASHBOARD
                                    },
                                    onRunAiPatternAudit = { pat -> viewModel.runAiPatternAudit(pat) },
                                    onRefreshScan = { viewModel.runManualScan(ScanType.MANUAL) }
                                )
                                TerminalPage.TRADE_JOURNAL -> TradeJournalScreen(
                                    entries = journalEntries,
                                    analytics = journalAnalytics,
                                    instruments = instruments,
                                    quotes = quotes,
                                    reviewingEntryId = reviewingJournalEntryId,
                                    aiCohortReview = aiJournalCohortReview,
                                    onSaveManualEntry = { viewModel.saveManualJournalEntry(it) },
                                    onUpdatePsychology = { entry, emo, tags, notes ->
                                        viewModel.updateJournalPsychology(entry, emo, tags, notes)
                                    },
                                    onAttachScreenshotUri = { entry, uri ->
                                        viewModel.attachScreenshotFromUri(entry, uri)
                                    },
                                    onAutoCaptureChart = { entry ->
                                        viewModel.autoCaptureChartForEntry(entry)
                                    },
                                    onRunAiEntryReview = { entry ->
                                        viewModel.runAiJournalEntryReview(entry)
                                    },
                                    onRunAiCohortReview = { viewModel.runAiJournalCohortReview() },
                                    onDeleteEntry = { entry -> viewModel.deleteJournalEntry(entry) }
                                )
                                TerminalPage.RISK -> RiskManagementScreen(
                                    profile = profile,
                                    riskReport = viewModel.evaluatePortfolioRisk(),
                                    volatilityAlerts = viewModel.evaluateVolatilityAlerts(),
                                    volatilityHeatmap = volatilityHeatmap,
                                    instruments = instruments,
                                    quotes = quotes,
                                    initialSymbol = selectedSymbol,
                                    onSelectSymbol = { sym ->
                                        viewModel.selectInstrument(sym, selectedTimeframe)
                                        currentPage = TerminalPage.DASHBOARD
                                    },
                                    onTriggerScan = { viewModel.runManualScan(ScanType.MANUAL) },
                                    onUpdateProfile = { viewModel.updateProfile(it) }
                                )
                                TerminalPage.WATCHLIST -> WatchlistScreen(
                                    instruments = instruments,
                                    quotes = quotes,
                                    evaluations = evaluations,
                                    onSelectSymbol = {
                                        viewModel.selectInstrument(it, selectedTimeframe)
                                        currentPage = TerminalPage.DASHBOARD
                                    },
                                    onToggleWatchlist = { viewModel.toggleInstrumentWatchlist(it) }
                                )
                                TerminalPage.NOTIFICATIONS -> NotificationsScreen(
                                    notifications = notifications,
                                    profile = profile,
                                    volatilityAlerts = viewModel.evaluateVolatilityAlerts(),
                                    customRules = customRules,
                                    quotes = quotes,
                                    evaluations = evaluations,
                                    onMarkRead = { viewModel.markNotificationRead(it) },
                                    onUpdateProfile = { viewModel.updateProfile(it) },
                                    onPreviewTone = { tone, vol -> viewModel.previewAudioTone(tone, vol) },
                                    onTestAlert = { isVol -> viewModel.testAlertAudioAndPush(isVol) },
                                    onSaveCustomRule = { viewModel.saveCustomRule(it) },
                                    onToggleCustomRule = { rule, en -> viewModel.toggleCustomRuleEnabled(rule, en) },
                                    onDeleteCustomRule = { viewModel.deleteCustomRule(it) },
                                    onTestCustomRuleMatches = { name, matches -> viewModel.testCustomRuleMatches(name, matches) }
                                )
                                TerminalPage.API_INTEGRATIONS -> ApiIntegrationsScreen(
                                    providers = providers,
                                    scannerPrefs = scannerPrefs,
                                    onSaveApiKey = { c, k -> viewModel.saveProviderApiKey(c, k) },
                                    onTestProvider = { viewModel.testProvider(it) },
                                    onToggleDemoMode = { viewModel.toggleDemoMode(it) }
                                )
                                TerminalPage.SETTINGS -> UserSettingsScreen(
                                    profile = profile,
                                    scanLogs = scanLogs,
                                    onUpdateProfile = { viewModel.updateProfile(it) },
                                    onSignOut = {
                                        signOutUser(credentialManager, scope)
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }

        val activeModalSignal = inspectedSignal
        if (activeModalSignal != null) {
            SignalAnalysisBottomSheet(
                signal = activeModalSignal,
                quote = quotes[activeModalSignal.symbol],
                evaluation = evaluations[activeModalSignal.symbol],
                aiStreamState = aiSignalStream,
                onRunAiDeepDive = {
                    viewModel.runAiSignalDeepDive(activeModalSignal.symbol, activeModalSignal.id)
                },
                onAutoJournalSignal = {
                    viewModel.autoJournalSignal(activeModalSignal)
                    inspectedSignal = null
                    currentPage = TerminalPage.TRADE_JOURNAL
                },
                onDismiss = { inspectedSignal = null }
            )
        }
    }
}
