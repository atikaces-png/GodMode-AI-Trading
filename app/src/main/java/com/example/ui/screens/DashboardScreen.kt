package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.market.ProviderSecretsStore
import com.example.engine.CorrelationEngine
import com.example.engine.CorrelationMatrixSnapshot
import com.example.engine.CorrelationPreset
import com.example.engine.GlobalSentimentSnapshot
import com.example.engine.MarketSentimentEngine
import com.example.engine.PatternRecognitionEngine
import com.example.engine.PatternScannerSnapshot
import com.example.engine.VolatilityHeatmapEngine
import com.example.engine.VolatilityHeatmapSnapshot
import com.example.model.MarketQuote
import com.example.model.PerformanceMetrics
import com.example.model.SignalEvaluation
import com.example.model.SignalStatus
import com.example.model.Timeframe
import com.example.model.TradingSignal
import com.example.ui.components.CandlestickTerminalChart
import com.example.ui.components.CorrelationMatrixWidget
import com.example.ui.components.EquityCurveChart
import com.example.ui.components.FearGreedGaugeCard
import com.example.ui.components.StatusPill
import com.example.ui.components.TradingSignalCard
import com.example.ui.components.VolatilityHeatmapWidget
import com.example.ui.components.fmtChartPrice
import com.example.ui.theme.AiCyanAccent
import com.example.ui.theme.SignalBuyEmerald
import com.example.ui.theme.SignalSellCrimson
import com.example.ui.theme.SignalWarnAmber
import com.example.ui.theme.SignalWarnContainer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun DashboardScreen(
    signals: List<TradingSignal>,
    quotes: Map<String, MarketQuote>,
    evaluations: Map<String, SignalEvaluation>,
    sentimentSnapshot: GlobalSentimentSnapshot = MarketSentimentEngine.compute(emptyMap(), emptyMap(), emptyList()),
    correlationSnapshot: CorrelationMatrixSnapshot = CorrelationEngine.computeMatrix(emptyMap()),
    correlationPreset: CorrelationPreset = CorrelationPreset.CROSS_ASSET,
    correlationLookback: Int = 60,
    isRefreshingCorrelation: Boolean = false,
    volatilityHeatmap: VolatilityHeatmapSnapshot = VolatilityHeatmapEngine.compute(emptyMap()),
    patternSnapshot: PatternScannerSnapshot = PatternRecognitionEngine.scanAllMarkets(emptyMap()),
    showPatternOverlay: Boolean = true,
    activeCustomRulesCount: Int = 0,
    journalEntryCount: Int = 0,
    selectedSymbol: String,
    selectedTimeframe: Timeframe,
    metrics: PerformanceMetrics,
    scannerPrefs: ProviderSecretsStore.LocalScannerPrefs,
    countdownLabel: String,
    isScanning: Boolean,
    scanError: String?,
    onScanNow: () -> Unit,
    onEnableDemoMode: () -> Unit,
    onSelectSymbol: (String, Timeframe) -> Unit,
    onTogglePatternOverlay: () -> Unit = {},
    onSelectCorrelationPreset: (CorrelationPreset) -> Unit = {},
    onSelectCorrelationLookback: (Int) -> Unit = {},
    onRefreshCorrelation: () -> Unit = {},
    onOpenSignalDetail: (TradingSignal) -> Unit,
    onAddWatchlist: (String) -> Unit,
    onNavigateToRoute: (String) -> Unit
) {
    val activeSignals = signals.filter {
        it.signalStatus == SignalStatus.OPEN ||
            it.signalStatus == SignalStatus.TP1_HIT ||
            it.signalStatus == SignalStatus.TP2_HIT
    }
    val dayAgo = System.currentTimeMillis() - 24L * 3600L * 1000L
    val signalsToday = signals.count { it.generatedAtMillis >= dayAgo }
    val selectedQuote = quotes[selectedSymbol]
    val selectedEval = evaluations[selectedSymbol]

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("dashboard_list"),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // DEMO MODE / ERROR BANNER
        if (scannerPrefs.demoModeEnabled || selectedQuote?.demoData == true) {
            item {
                Surface(
                    color = SignalWarnContainer,
                    shape = MaterialTheme.shapes.small,
                    border = BorderStroke(1.dp, SignalWarnAmber.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Default.Warning, null, tint = SignalWarnAmber, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                "DEMO MODE ACTIVE: Using clearly labeled sample historical series.",
                                style = MaterialTheme.typography.labelMedium,
                                color = SignalWarnAmber
                            )
                        }
                    }
                }
            }
        }

        if (scanError != null) {
            item {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text(scanError, style = MaterialTheme.typography.bodyMedium, color = SignalSellCrimson)
                        if (!scannerPrefs.demoModeEnabled) {
                            TextButton(onClick = onEnableDemoMode) {
                                Text("Switch to Labeled DEMO MODE Sample Feed", color = SignalWarnAmber)
                            }
                        }
                    }
                }
            }
        }

        // TOP KPI STRIP
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                KpiTile("Signals Today", "$signalsToday", AiCyanAccent)
                KpiTile("Active Signals", "${activeSignals.size}", SignalBuyEmerald)
                KpiTile(
                    "Win Rate (Resolved)",
                    if (metrics.winningSignals + metrics.losingSignals == 0) "--"
                    else String.format(Locale.US, "%.1f%%", metrics.winRatePct),
                    SignalBuyEmerald
                )
                KpiTile(
                    "Profit Factor",
                    if (metrics.winningSignals + metrics.losingSignals == 0) "--"
                    else String.format(Locale.US, "%.2f", metrics.profitFactor),
                    AiCyanAccent
                )
                KpiTile(
                    "Market Status",
                    if (scannerPrefs.demoModeEnabled) "DEMO" else "LIVE",
                    if (scannerPrefs.demoModeEnabled) SignalWarnAmber else SignalBuyEmerald
                )
            }
        }

        // SCANNER CONTROL BAR
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Schedule, null, tint = AiCyanAccent, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Next 30m Scan: $countdownLabel", style = MaterialTheme.typography.titleMedium)
                        }
                        val lastStr = if (scannerPrefs.lastScanMillis > 0L) {
                            SimpleDateFormat("HH:mm:ss", Locale.US).format(Date(scannerPrefs.lastScanMillis))
                        } else "Never"
                        Text(
                            "Last scan: $lastStr • ${scannerPrefs.lastScanStatus}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Button(
                        onClick = onScanNow,
                        enabled = !isScanning,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = SignalBuyEmerald,
                            contentColor = Color(0xFF002412)
                        ),
                        modifier = Modifier.testTag("scan_now_button")
                    ) {
                        if (isScanning) {
                            CircularProgressIndicator(Modifier.size(18.dp), color = Color(0xFF002412), strokeWidth = 2.dp)
                            Spacer(Modifier.width(6.dp))
                            Text("Scanning")
                        } else {
                            Icon(Icons.Default.PlayArrow, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("SCAN NOW")
                        }
                    }
                }
            }
        }

        // REAL-TIME CROSS-ASSET FEAR & GREED / MARKET SENTIMENT GAUGE
        item {
            FearGreedGaugeCard(snapshot = sentimentSnapshot)
        }

        // LIVE MARKET CHART + SYMBOL SELECTOR
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf("BTC/USD", "ETH/USD", "EUR/USD", "XAU/USD", "SP500", "NDX", "AAPL", "NVDA").forEach { sym ->
                        FilterChip(
                            selected = selectedSymbol == sym,
                            onClick = { onSelectSymbol(sym, selectedTimeframe) },
                            label = { Text(sym, style = MaterialTheme.typography.labelMedium) }
                        )
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Timeframe.entries.forEach { tf ->
                        FilterChip(
                            selected = selectedTimeframe == tf,
                            onClick = { onSelectSymbol(selectedSymbol, tf) },
                            label = { Text(tf.code, style = MaterialTheme.typography.labelSmall) }
                        )
                    }
                }
                if (selectedQuote != null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                "${selectedQuote.symbol}  ${fmtChartPrice(selectedQuote.price)}",
                                style = MaterialTheme.typography.headlineMedium
                            )
                            Text(
                                "Provider: ${selectedQuote.providerName}" + if (selectedQuote.delayed) " (Delayed)" else "",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        val chgColor = if (selectedQuote.change24hPct >= 0) SignalBuyEmerald else SignalSellCrimson
                        StatusPill(
                            text = String.format(Locale.US, "%+.2f%%", selectedQuote.change24hPct),
                            fg = chgColor,
                            bg = chgColor.copy(alpha = 0.14f)
                        )
                    }
                }
                val activeChartPattern = patternSnapshot.selectedSymbolPatterns.firstOrNull()
                if (activeChartPattern != null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        StatusPill(
                            text = "${activeChartPattern.family.badge}: ${activeChartPattern.name} (${activeChartPattern.confidenceScore}%)",
                            fg = if (activeChartPattern.isBullish) SignalBuyEmerald else SignalSellCrimson,
                            bg = (if (activeChartPattern.isBullish) SignalBuyEmerald else SignalSellCrimson).copy(alpha = 0.14f)
                        )
                        FilterChip(
                            selected = showPatternOverlay,
                            onClick = onTogglePatternOverlay,
                            label = {
                                Text(
                                    if (showPatternOverlay) "Overlay ON" else "Overlay OFF",
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                        )
                    }
                }
                CandlestickTerminalChart(
                    candles = selectedQuote?.candles.orEmpty(),
                    evaluation = selectedEval,
                    overlayPattern = if (showPatternOverlay) activeChartPattern else null
                )
            }
        }

        // CROSS-ASSET CORRELATION MATRIX HEATMAP (FX + CRYPTO + STOCK INDICES)
        item {
            CorrelationMatrixWidget(
                snapshot = correlationSnapshot,
                selectedPreset = correlationPreset,
                selectedLookback = correlationLookback,
                isRefreshing = isRefreshingCorrelation,
                onSelectPreset = onSelectCorrelationPreset,
                onSelectLookback = onSelectCorrelationLookback,
                onRefreshBenchmarks = onRefreshCorrelation
            )
        }

        // MULTI-MARKET INTRADAY VOLATILITY HEATMAP (ATR EXPANSION & SQUEEZE)
        item {
            VolatilityHeatmapWidget(
                snapshot = volatilityHeatmap,
                onSelectSymbol = { sym -> onSelectSymbol(sym, selectedTimeframe) },
                onTriggerScan = onScanNow
            )
        }

        // TOP OPPORTUNITIES / WAIT OVERVIEW
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Market Trend & Opportunities", style = MaterialTheme.typography.titleLarge)
                TextButton(onClick = { onNavigateToRoute("live_signals") }) {
                    Text("All Signals")
                }
            }
        }

        if (evaluations.isNotEmpty()) {
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    evaluations.values.take(8).forEach { ev ->
                        val color = when (ev.verdict) {
                            "BUY" -> SignalBuyEmerald
                            "SELL" -> SignalSellCrimson
                            else -> SignalWarnAmber
                        }
                        Card(
                            onClick = { onSelectSymbol(ev.symbol, ev.timeframe) },
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            border = BorderStroke(1.dp, color.copy(alpha = 0.35f))
                        ) {
                            Column(modifier = Modifier.padding(10.dp).width(140.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(ev.symbol, style = MaterialTheme.typography.titleMedium)
                                    Text(ev.verdict, style = MaterialTheme.typography.labelMedium, color = color, fontWeight = FontWeight.Bold)
                                }
                                Text(
                                    "Score: ${ev.confidenceScore}/100",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    ev.trendDirection,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = AiCyanAccent
                                )
                            }
                        }
                    }
                }
            }
        }

        // LATEST AI SIGNALS
        item {
            Text("Latest AI Signals", style = MaterialTheme.typography.titleLarge)
        }

        if (activeSignals.isEmpty()) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text("WAIT / NO TRADE", style = MaterialTheme.typography.titleMedium, color = SignalWarnAmber)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "No active setups currently pass multi-strategy consensus (>=70/100) without conflicts. Tap SCAN NOW or inspect individual scanners.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        } else {
            items(activeSignals.take(4), key = { it.id.ifBlank { it.signalCode } }) { sig ->
                TradingSignalCard(
                    signal = sig,
                    onViewAnalysis = { onOpenSignalDetail(sig) },
                    onViewChart = { onSelectSymbol(sig.symbol, Timeframe.fromCode(sig.timeframe)) },
                    onTrackResult = { onNavigateToRoute("signal_results") },
                    onAddToWatchlist = { onAddWatchlist(sig.symbol) }
                )
            }
        }

        item {
            Card(
                onClick = { onNavigateToRoute("notifications") },
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, AiCyanAccent.copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth().testTag("dashboard_rule_builder_shortcut")
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Visual Indicator Rule Builder", style = MaterialTheme.typography.titleMedium, color = AiCyanAccent)
                        Text(
                            "Combine RSI, MACD & Bollinger Bands into automated scanner alerts",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    StatusPill(
                        text = if (activeCustomRulesCount > 0) "$activeCustomRulesCount ACTIVE" else "BUILD",
                        fg = if (activeCustomRulesCount > 0) SignalBuyEmerald else AiCyanAccent,
                        bg = (if (activeCustomRulesCount > 0) SignalBuyEmerald else AiCyanAccent).copy(alpha = 0.14f)
                    )
                }
            }
        }

        item {
            Card(
                onClick = { onNavigateToRoute("trade_journal") },
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, SignalBuyEmerald.copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth().testTag("dashboard_trade_journal_shortcut")
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Automated AI Trade Journal", style = MaterialTheme.typography.titleMedium, color = SignalBuyEmerald)
                        Text(
                            "Execution screenshots, psychology tags & Gemini post-trade analytics",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    StatusPill(
                        text = if (journalEntryCount > 0) "$journalEntryCount LOGS" else "OPEN",
                        fg = SignalBuyEmerald,
                        bg = SignalBuyEmerald.copy(alpha = 0.14f)
                    )
                }
            }
        }

        item {
            Card(
                onClick = { onNavigateToRoute("pattern_recognition") },
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, SignalWarnAmber.copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth().testTag("dashboard_pattern_scanner_shortcut")
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("AI Pattern Recognition Scanner", style = MaterialTheme.typography.titleMedium, color = SignalWarnAmber)
                        Text(
                            "Harmonics (${patternSnapshot.harmonicCount}) • Elliott Waves (${patternSnapshot.elliottCount}) • Breakouts (${patternSnapshot.breakoutCount})",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    StatusPill(
                        text = if (patternSnapshot.patterns.isNotEmpty()) "${patternSnapshot.patterns.size} LIVE" else "SCAN",
                        fg = SignalWarnAmber,
                        bg = SignalWarnAmber.copy(alpha = 0.14f)
                    )
                }
            }
        }

        // BOTTOM SECTION: EQUITY CURVE & STRATEGY PERFORMANCE
        item {
            EquityCurveChart(
                values = metrics.equityCurve,
                lineColor = SignalBuyEmerald,
                title = "PAPER EQUITY INDEX (RESOLVED SIGNALS)"
            )
        }

        if (metrics.byStrategy.isNotEmpty()) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Strategy Ensemble Performance", style = MaterialTheme.typography.titleMedium)
                        metrics.byStrategy.take(5).forEach { st ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(st.strategyName, style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    "${String.format(Locale.US, "%.0f", st.winRatePct)}% WR • PF ${String.format(Locale.US, "%.2f", st.profitFactor)} (${st.totalSignals})",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (st.winRatePct >= 50) SignalBuyEmerald else SignalWarnAmber
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun KpiTile(label: String, value: String, accent: Color) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(4.dp))
            Text(value, style = MaterialTheme.typography.headlineMedium, color = accent, fontWeight = FontWeight.Bold)
        }
    }
}
