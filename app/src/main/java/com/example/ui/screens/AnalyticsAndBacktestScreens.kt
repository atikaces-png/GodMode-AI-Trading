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
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.market.MarketCatalog
import com.example.engine.BacktestEngine
import com.example.engine.CorrelationEngine
import com.example.engine.CorrelationMatrixSnapshot
import com.example.engine.CorrelationPreset
import com.example.model.BacktestDetailedResult
import com.example.model.BacktestParams
import com.example.model.BacktestRun
import com.example.model.InstrumentConfig
import com.example.model.MarketCategory
import com.example.model.MultiMarketBacktestReport
import com.example.model.PerformanceMetrics
import com.example.model.PerformanceRange
import com.example.model.Timeframe
import com.example.ui.components.CorrelationMatrixWidget
import com.example.ui.components.EquityCurveChart
import com.example.ui.components.StatusPill
import com.example.ui.components.fmtChartPrice
import com.example.ui.theme.AiCyanAccent
import com.example.ui.theme.AiCyanContainer
import com.example.ui.theme.SignalBuyEmerald
import com.example.ui.theme.SignalSellCrimson
import com.example.ui.theme.SignalWarnAmber
import com.example.ui.viewmodel.DataUiState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun BacktestingScreen(
    instruments: List<InstrumentConfig>,
    result: BacktestDetailedResult?,
    multiMarketReport: MultiMarketBacktestReport?,
    savedRuns: List<BacktestRun>,
    isRunning: Boolean,
    error: String?,
    onRunBacktest: (BacktestParams) -> Unit,
    onRunMultiMarketBacktest: (List<String>, BacktestParams) -> Unit
) {
    val availableInstruments = remember(instruments) {
        instruments.ifEmpty { MarketCatalog.defaultInstruments("default") }
    }

    var simulationMode by remember { mutableIntStateOf(0) } // 0 = Single Market, 1 = Multi-Market Basket
    var marketFilter by remember { mutableStateOf<MarketCategory?>(null) }
    var selectedSymbol by remember { mutableStateOf("BTC/USD") }
    var selectedCategory by remember { mutableStateOf(MarketCategory.CRYPTO) }
    var selectedBasket by remember {
        mutableStateOf(listOf("EUR/USD", "XAU/USD", "BTC/USD", "ETH/USD", "AAPL", "NVDA"))
    }
    var selectedTimeframe by remember { mutableStateOf(Timeframe.H1) }
    var selectedStrategy by remember { mutableStateOf(BacktestEngine.SUPPORTED_STRATEGIES.first()) }
    var initialCapital by remember { mutableDoubleStateOf(10_000.0) }
    var riskPerTradePct by remember { mutableDoubleStateOf(1.0) }
    var stopAtrMult by remember { mutableDoubleStateOf(1.5) }
    var takeProfitR by remember { mutableDoubleStateOf(2.0) }
    var inSamplePct by remember { mutableIntStateOf(70) }
    var feeBps by remember { mutableDoubleStateOf(6.0) }
    var slippageBps by remember { mutableDoubleStateOf(4.0) }
    var tradeFilter by remember { mutableStateOf("ALL") } // ALL, OOS, IS
    var inspectedResult by remember { mutableStateOf<BacktestDetailedResult?>(null) }

    LaunchedEffect(result) {
        if (result != null) {
            inspectedResult = result
        }
    }

    val displayedInstruments = remember(availableInstruments, marketFilter) {
        if (marketFilter == null) availableInstruments
        else availableInstruments.filter { it.marketCategory == marketFilter }
    }
    val activeResult = inspectedResult ?: result
    val dateFmt = remember { SimpleDateFormat("MM/dd HH:mm", Locale.US) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text("Backtesting Simulation Panel", style = MaterialTheme.typography.headlineMedium)
            Text(
                "Causal next-candle-open multi-market execution with SL-first verification. Simulated history does not guarantee future results.",
                style = MaterialTheme.typography.labelSmall,
                color = SignalWarnAmber
            )
        }

        // SIMULATION PARAMETERS CARD
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    // Mode Switcher
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = simulationMode == 0,
                            onClick = { simulationMode = 0 },
                            label = { Text("Single Market", style = MaterialTheme.typography.labelMedium) },
                            modifier = Modifier.testTag("backtest_mode_single")
                        )
                        FilterChip(
                            selected = simulationMode == 1,
                            onClick = { simulationMode = 1 },
                            label = { Text("Multi-Market Basket", style = MaterialTheme.typography.labelMedium) },
                            modifier = Modifier.testTag("backtest_mode_multi")
                        )
                    }

                    // Market Category Filter
                    Text("Market Category", style = MaterialTheme.typography.titleSmall)
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FilterChip(
                            selected = marketFilter == null,
                            onClick = { marketFilter = null },
                            label = { Text("All (${availableInstruments.size})", style = MaterialTheme.typography.labelSmall) }
                        )
                        MarketCategory.entries.forEach { cat ->
                            val cnt = availableInstruments.count { it.marketCategory == cat }
                            FilterChip(
                                selected = marketFilter == cat,
                                onClick = { marketFilter = cat },
                                label = { Text("${cat.label} ($cnt)", style = MaterialTheme.typography.labelSmall) }
                            )
                        }
                    }

                    if (simulationMode == 0) {
                        Text("Instrument", style = MaterialTheme.typography.titleSmall)
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            displayedInstruments.forEach { inst ->
                                FilterChip(
                                    selected = selectedSymbol == inst.symbol,
                                    onClick = {
                                        selectedSymbol = inst.symbol
                                        selectedCategory = inst.marketCategory
                                    },
                                    label = { Text(inst.symbol, style = MaterialTheme.typography.labelSmall) }
                                )
                            }
                        }
                    } else {
                        Text("Multi-Market Basket Presets", style = MaterialTheme.typography.titleSmall)
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf(
                                "Cross-Market Core" to listOf("EUR/USD", "XAU/USD", "BTC/USD", "ETH/USD", "AAPL", "NVDA"),
                                "Forex & Metals" to listOf("EUR/USD", "GBP/USD", "USD/JPY", "XAU/USD", "XAG/USD"),
                                "Crypto Majors" to listOf("BTC/USD", "ETH/USD", "SOL/USD", "BNB/USD", "XRP/USD"),
                                "Tech Equities" to listOf("AAPL", "NVDA", "MSFT", "TSLA", "META")
                            ).forEach { (presetName, syms) ->
                                FilterChip(
                                    selected = selectedBasket == syms,
                                    onClick = { selectedBasket = syms },
                                    label = { Text(presetName, style = MaterialTheme.typography.labelSmall) }
                                )
                            }
                        }
                        Text(
                            "Selected (${selectedBasket.size}/6 max): ${selectedBasket.joinToString(", ")}",
                            style = MaterialTheme.typography.labelSmall,
                            color = AiCyanAccent
                        )
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            displayedInstruments.forEach { inst ->
                                val inBasket = inst.symbol in selectedBasket
                                FilterChip(
                                    selected = inBasket,
                                    onClick = {
                                        selectedBasket = if (inBasket) {
                                            (selectedBasket - inst.symbol).ifEmpty { listOf(inst.symbol) }
                                        } else {
                                            (selectedBasket + inst.symbol).takeLast(6)
                                        }
                                    },
                                    label = { Text(inst.symbol, style = MaterialTheme.typography.labelSmall) }
                                )
                            }
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    Text("Timeframe & Strategy (${BacktestEngine.SUPPORTED_STRATEGIES.size} Engines)", style = MaterialTheme.typography.titleSmall)
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(Timeframe.M5, Timeframe.M15, Timeframe.M30, Timeframe.H1, Timeframe.H4, Timeframe.D1).forEach { tf ->
                            FilterChip(
                                selected = selectedTimeframe == tf,
                                onClick = { selectedTimeframe = tf },
                                label = { Text(tf.code, style = MaterialTheme.typography.labelSmall) }
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        BacktestEngine.SUPPORTED_STRATEGIES.forEach { st ->
                            FilterChip(
                                selected = selectedStrategy == st,
                                onClick = { selectedStrategy = st },
                                label = { Text(st, style = MaterialTheme.typography.labelSmall) }
                            )
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    Text("Starting Capital", style = MaterialTheme.typography.titleSmall)
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(5_000.0, 10_000.0, 25_000.0, 100_000.0).forEach { cap ->
                            FilterChip(
                                selected = initialCapital == cap,
                                onClick = { initialCapital = cap },
                                label = { Text("$${String.format(Locale.US, "%,.0f", cap)}", style = MaterialTheme.typography.labelSmall) }
                            )
                        }
                    }

                    Text(
                        "Risk / Trade: ${String.format(Locale.US, "%.2f", riskPerTradePct)}% | SL: ${String.format(Locale.US, "%.1f", stopAtrMult)}x ATR | TP: ${String.format(Locale.US, "%.1f", takeProfitR)}R",
                        style = MaterialTheme.typography.labelMedium
                    )
                    Slider(
                        value = riskPerTradePct.toFloat(),
                        onValueChange = { riskPerTradePct = ((it * 4f).roundToInt() / 4.0) },
                        valueRange = 0.25f..5.0f
                    )
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("SL ATR Mult: ${String.format(Locale.US, "%.1f", stopAtrMult)}x", style = MaterialTheme.typography.labelSmall)
                            Slider(
                                value = stopAtrMult.toFloat(),
                                onValueChange = { stopAtrMult = ((it * 2f).roundToInt() / 2.0) },
                                valueRange = 1.0f..3.0f
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text("TP Target: ${String.format(Locale.US, "%.1f", takeProfitR)}R", style = MaterialTheme.typography.labelSmall)
                            Slider(
                                value = takeProfitR.toFloat(),
                                onValueChange = { takeProfitR = ((it * 2f).roundToInt() / 2.0) },
                                valueRange = 1.0f..4.0f
                            )
                        }
                    }

                    Text("Walk-Forward Split: $inSamplePct% In-Sample / ${100 - inSamplePct}% Out-of-Sample", style = MaterialTheme.typography.labelMedium)
                    Slider(
                        value = inSamplePct.toFloat(),
                        onValueChange = { inSamplePct = it.roundToInt() },
                        valueRange = 50f..85f
                    )

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Fees: ${feeBps.roundToInt()} bps", style = MaterialTheme.typography.labelSmall)
                            Slider(
                                value = feeBps.toFloat(),
                                onValueChange = { feeBps = it.roundToInt().toDouble() },
                                valueRange = 0f..30f
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Slippage: ${slippageBps.roundToInt()} bps", style = MaterialTheme.typography.labelSmall)
                            Slider(
                                value = slippageBps.toFloat(),
                                onValueChange = { slippageBps = it.roundToInt().toDouble() },
                                valueRange = 0f..25f
                            )
                        }
                    }

                    val baseParams = BacktestParams(
                        symbol = selectedSymbol,
                        category = selectedCategory,
                        timeframe = selectedTimeframe,
                        strategyName = selectedStrategy,
                        initialCapital = initialCapital,
                        riskPerTradePct = riskPerTradePct,
                        inSampleSplitPct = inSamplePct,
                        feeBps = feeBps,
                        slippageBps = slippageBps,
                        stopAtrMult = stopAtrMult,
                        takeProfitR = takeProfitR
                    )

                    Button(
                        onClick = {
                            if (simulationMode == 0) {
                                onRunBacktest(baseParams)
                            } else {
                                onRunMultiMarketBacktest(selectedBasket, baseParams)
                            }
                        },
                        enabled = !isRunning,
                        colors = ButtonDefaults.buttonColors(containerColor = SignalBuyEmerald, contentColor = Color(0xFF002412)),
                        modifier = Modifier.fillMaxWidth().testTag("run_backtest_button")
                    ) {
                        if (isRunning) {
                            CircularProgressIndicator(Modifier.size(18.dp), color = Color(0xFF002412), strokeWidth = 2.dp)
                            Spacer(Modifier.width(8.dp))
                            Text(if (simulationMode == 1) "Simulating Multi-Market Basket..." else "Simulating...")
                        } else {
                            Icon(Icons.Default.PlayArrow, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                if (simulationMode == 1) "Run Multi-Market Simulation (${selectedBasket.size} Assets)"
                                else "Run Walk-Forward Simulation"
                            )
                        }
                    }
                }
            }
        }

        if (error != null) {
            item {
                Text(error, color = SignalSellCrimson, style = MaterialTheme.typography.bodyMedium)
            }
        }

        // MULTI-MARKET COMPARISON REPORT
        if (multiMarketReport != null && multiMarketReport.results.isNotEmpty()) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, AiCyanAccent.copy(alpha = 0.5f)),
                    modifier = Modifier.testTag("multi_market_report_card")
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            "Multi-Market Comparison • ${multiMarketReport.strategyName} (${multiMarketReport.timeframe.code})",
                            style = MaterialTheme.typography.titleMedium,
                            color = AiCyanAccent
                        )
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            StatCol("Total Trades", "${multiMarketReport.totalTrades}")
                            StatCol("Combined WR", fmtPct(multiMarketReport.combinedWinRatePct), SignalBuyEmerald)
                            StatCol("PF", String.format(Locale.US, "%.2f", multiMarketReport.combinedProfitFactor), AiCyanAccent)
                            StatCol(
                                "Avg Return",
                                String.format(Locale.US, "%+.1f%%", multiMarketReport.combinedReturnPct),
                                if (multiMarketReport.combinedReturnPct >= 0) SignalBuyEmerald else SignalSellCrimson
                            )
                        }
                        Text(
                            "Tap any asset row below to inspect its equity curve and simulated trade ledger:",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        multiMarketReport.results.forEach { res ->
                            val isSelected = activeResult?.params?.symbol == res.params.symbol
                            val retColor = if (res.netReturnPct >= 0.0) SignalBuyEmerald else SignalSellCrimson
                            Surface(
                                onClick = { inspectedResult = res },
                                color = if (isSelected) AiCyanContainer.copy(alpha = 0.35f) else Color.Transparent,
                                shape = MaterialTheme.shapes.small,
                                border = if (isSelected) BorderStroke(1.dp, AiCyanAccent.copy(alpha = 0.5f)) else null
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("${res.params.symbol} (${res.params.category.label})", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                                        Text(
                                            "${res.totalTrades}T • OOS WR ${fmtPct(res.outOfSampleWinRatePct)} • DD ${fmtPct(res.maxDrawdownPct)}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Column(horizontalAlignment = Alignment.End) {
                                        Text(String.format(Locale.US, "%+.1f%%", res.netReturnPct), style = MaterialTheme.typography.labelLarge, color = retColor, fontWeight = FontWeight.Bold)
                                        Text("PF ${String.format(Locale.US, "%.2f", res.outOfSampleProfitFactor)}", style = MaterialTheme.typography.labelSmall, color = AiCyanAccent)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // SINGLE-ASSET DETAILED SIMULATION REPORT
        if (activeResult != null) {
            item {
                val retColor = if (activeResult.netReturnPct >= 0.0) SignalBuyEmerald else SignalSellCrimson
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, AiCyanAccent.copy(alpha = 0.4f)),
                    modifier = Modifier.testTag("single_backtest_result_card")
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("${activeResult.params.symbol} • ${activeResult.params.strategyName} (${activeResult.params.timeframe.code})", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    "Source: ${activeResult.providerName} • ${activeResult.candlesAnalyzed} closed bars",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (activeResult.demoData) StatusPill("DEMO DATA", SignalWarnAmber, SignalWarnAmber.copy(alpha = 0.14f))
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("IS: ${activeResult.inSampleTrades}T (${fmtPct(activeResult.inSampleWinRatePct)} WR)", style = MaterialTheme.typography.labelMedium)
                            Text("OOS: ${activeResult.outOfSampleTrades}T (${fmtPct(activeResult.outOfSampleWinRatePct)} WR)", style = MaterialTheme.typography.labelMedium, color = AiCyanAccent)
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            StatCol("OOS PF", String.format(Locale.US, "%.2f", activeResult.outOfSampleProfitFactor), AiCyanAccent)
                            StatCol("Expectancy", String.format(Locale.US, "%+.2fR", activeResult.expectancyR))
                            StatCol("Max DD", fmtPct(activeResult.maxDrawdownPct), SignalSellCrimson)
                            StatCol("Net Return", String.format(Locale.US, "%+.1f%%", activeResult.netReturnPct), retColor)
                        }
                        Text(
                            "Ending Equity: $${String.format(Locale.US, "%,.0f", activeResult.finalEquity)} (from $${String.format(Locale.US, "%,.0f", activeResult.params.initialCapital)})",
                            style = MaterialTheme.typography.labelMedium,
                            color = retColor,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }

            item {
                EquityCurveChart(
                    values = activeResult.equityCurve,
                    lineColor = SignalBuyEmerald,
                    title = "${activeResult.params.symbol} EQUITY CURVE ($)"
                )
            }

            item {
                EquityCurveChart(
                    values = activeResult.drawdownCurve,
                    lineColor = SignalSellCrimson,
                    title = "${activeResult.params.symbol} DRAWDOWN CURVE (%)",
                    tagPrefix = "backtest_drawdown"
                )
            }

            if (activeResult.sensitivityGrid.isNotEmpty()) {
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Parameter Sensitivity (SL ATR × R:R)", style = MaterialTheme.typography.titleMedium)
                            activeResult.sensitivityGrid.forEach { cell ->
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("SL ${cell.stopAtrMult}x ATR | TP ${cell.takeProfitR}R", style = MaterialTheme.typography.labelMedium)
                                    Text(
                                        "${cell.totalTrades}T • ${fmtPct(cell.winRatePct)} • PF ${String.format(Locale.US, "%.2f", cell.profitFactor)}",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (cell.profitFactor >= 1.2) SignalBuyEmerald else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // SIMULATED TRADE LEDGER
            if (activeResult.trades.isNotEmpty()) {
                val filteredTrades = when (tradeFilter) {
                    "OOS" -> activeResult.trades.filter { it.outOfSample }
                    "IS" -> activeResult.trades.filter { !it.outOfSample }
                    else -> activeResult.trades
                }.reversed()

                item {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            "Simulated Trade Ledger (${activeResult.trades.size} executions)",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            FilterChip(
                                selected = tradeFilter == "ALL",
                                onClick = { tradeFilter = "ALL" },
                                label = { Text("All (${activeResult.trades.size})", style = MaterialTheme.typography.labelSmall) }
                            )
                            FilterChip(
                                selected = tradeFilter == "OOS",
                                onClick = { tradeFilter = "OOS" },
                                label = { Text("Out-of-Sample (${activeResult.outOfSampleTrades})", style = MaterialTheme.typography.labelSmall) }
                            )
                            FilterChip(
                                selected = tradeFilter == "IS",
                                onClick = { tradeFilter = "IS" },
                                label = { Text("In-Sample (${activeResult.inSampleTrades})", style = MaterialTheme.typography.labelSmall) }
                            )
                        }
                    }
                }

                items(filteredTrades.take(25), key = { "${it.symbol}_${it.tradeNumber}_${it.entryTimeMillis}" }) { tr ->
                    val pnlCol = if (tr.pnlDollars >= 0.0) SignalBuyEmerald else SignalSellCrimson
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                    ) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text("#${tr.tradeNumber} ${tr.direction}", style = MaterialTheme.typography.titleSmall, color = if (tr.direction == "BUY") SignalBuyEmerald else SignalSellCrimson, fontWeight = FontWeight.Bold)
                                    StatusPill(
                                        if (tr.outOfSample) "OOS" else "IS",
                                        if (tr.outOfSample) AiCyanAccent else MaterialTheme.colorScheme.onSurfaceVariant,
                                        if (tr.outOfSample) AiCyanContainer else MaterialTheme.colorScheme.surfaceVariant
                                    )
                                    StatusPill(tr.exitReason, pnlCol, pnlCol.copy(alpha = 0.14f))
                                }
                                Text(
                                    "${String.format(Locale.US, "%+.2fR", tr.outcomeR)} (${String.format(Locale.US, "%+,.0f", tr.pnlDollars)}$)",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = pnlCol,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Text(
                                "Entry ${fmtChartPrice(tr.entryPrice)} → Exit ${fmtChartPrice(tr.exitPrice)} • SL ${fmtChartPrice(tr.stopLoss)} • TP ${fmtChartPrice(tr.takeProfit)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                "${dateFmt.format(Date(tr.entryTimeMillis))} → ${dateFmt.format(Date(tr.exitTimeMillis))} • Equity $${String.format(Locale.US, "%,.0f", tr.equityAfter)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }

        if (savedRuns.isNotEmpty()) {
            item {
                Text("Saved Historical Backtests (${savedRuns.size})", style = MaterialTheme.typography.titleMedium)
            }
            items(savedRuns.take(8), key = { it.id.ifBlank { "${it.symbol}_${it.finalEquity}_${it.totalTrades}" } }) { run ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column {
                            Text("${run.symbol} • ${run.strategyName} (${run.timeframe})", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                            Text("OOS WR ${fmtPct(run.winRatePct)} • PF ${String.format(Locale.US, "%.2f", run.profitFactor)}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text("$${String.format(Locale.US, "%.0f", run.finalEquity)}", style = MaterialTheme.typography.titleMedium, color = SignalBuyEmerald)
                    }
                }
            }
        }
    }
}

@Composable
fun PerformanceAnalyticsScreen(
    selectedRange: PerformanceRange,
    onSelectRange: (PerformanceRange) -> Unit,
    metrics: PerformanceMetrics,
    savedBacktests: List<BacktestRun>,
    aiReviewState: DataUiState<String>?,
    onRunAiReview: () -> Unit,
    correlationSnapshot: CorrelationMatrixSnapshot = CorrelationEngine.computeMatrix(emptyMap()),
    correlationPreset: CorrelationPreset = CorrelationPreset.CROSS_ASSET,
    correlationLookback: Int = 60,
    isRefreshingCorrelation: Boolean = false,
    onSelectCorrelationPreset: (CorrelationPreset) -> Unit = {},
    onSelectCorrelationLookback: (Int) -> Unit = {},
    onRefreshCorrelation: () -> Unit = {}
) {
    var modeTab by remember { mutableIntStateOf(0) } // 0=Live Paper, 1=Out-of-Sample, 2=Historical Backtest, 3=Broker
    val modeLabels = listOf("Live Paper", "OOS Test", "Backtests", "Live Broker")

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text("Performance Analytics", style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                modeLabels.forEachIndexed { idx, label ->
                    FilterChip(
                        selected = modeTab == idx,
                        onClick = { modeTab = idx },
                        label = { Text(label, style = MaterialTheme.typography.labelSmall) }
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                PerformanceRange.entries.forEach { range ->
                    FilterChip(
                        selected = selectedRange == range,
                        onClick = { onSelectRange(range) },
                        label = { Text(range.label, style = MaterialTheme.typography.labelSmall) }
                    )
                }
            }
        }

        if (modeTab == 3) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, SignalWarnAmber.copy(alpha = 0.4f))
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text("Live Broker Execution Not Connected", style = MaterialTheme.typography.titleMedium, color = SignalWarnAmber)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Paper-trading mode is enforced by default to protect capital. Real-money broker execution requires explicit API integration and confirmation.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        } else if (modeTab == 2) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Historical Backtesting Summary (${savedBacktests.size} runs)", style = MaterialTheme.typography.titleMedium)
                        if (savedBacktests.isEmpty()) {
                            Text("No backtests run yet. Visit the Backtesting tab to simulate historical strategies.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        } else {
                            savedBacktests.forEach { bt ->
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("${bt.symbol} (${bt.strategyName})", style = MaterialTheme.typography.bodyMedium)
                                    Text("${fmtPct(bt.winRatePct)} WR • PF ${String.format(Locale.US, "%.2f", bt.profitFactor)}", style = MaterialTheme.typography.labelMedium, color = AiCyanAccent)
                                }
                            }
                        }
                    }
                }
            }
        } else {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            if (modeTab == 1) "Out-of-Sample Signal Verification" else "Live Paper Signal Statistics",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            StatCol("Total", "${metrics.totalSignals}")
                            StatCol("Wins", "${metrics.winningSignals}", SignalBuyEmerald)
                            StatCol("Losses", "${metrics.losingSignals}", SignalSellCrimson)
                            StatCol("Open", "${metrics.openSignals}", AiCyanAccent)
                            StatCol("Expired", "${metrics.expiredSignals}", SignalWarnAmber)
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            StatCol("Win Rate", fmtPct(metrics.winRatePct), SignalBuyEmerald)
                            StatCol("Profit Factor", String.format(Locale.US, "%.2f", metrics.profitFactor), AiCyanAccent)
                            StatCol("Avg R:R", String.format(Locale.US, "%.2fR", metrics.avgRiskReward))
                            StatCol("Max DD", fmtPct(metrics.maxDrawdownPct), SignalSellCrimson)
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            StatCol("Avg Profit", "+${fmtPct(metrics.avgProfitPct)}", SignalBuyEmerald)
                            StatCol("Avg Loss", fmtPct(metrics.avgLossPct), SignalSellCrimson)
                            StatCol("Expectancy", String.format(Locale.US, "%+.2f%%", metrics.expectancyPct), AiCyanAccent)
                        }
                    }
                }
            }

            item {
                EquityCurveChart(
                    values = metrics.equityCurve,
                    lineColor = SignalBuyEmerald,
                    title = "RESOLVED SIGNALS EQUITY CURVE"
                )
            }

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

            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, AiCyanAccent.copy(alpha = 0.35f))
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Gemini AI Performance Diagnostic", style = MaterialTheme.typography.titleMedium, color = AiCyanAccent)
                            Button(
                                onClick = onRunAiReview,
                                colors = ButtonDefaults.buttonColors(containerColor = AiCyanContainer, contentColor = AiCyanAccent)
                            ) {
                                Icon(Icons.Default.AutoAwesome, null, Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Review")
                            }
                        }
                        when (aiReviewState) {
                            is DataUiState.Loading -> Text("Analyzing performance stats...", style = MaterialTheme.typography.bodyMedium)
                            is DataUiState.Success -> Text(aiReviewState.data, style = MaterialTheme.typography.bodyMedium)
                            is DataUiState.Error -> Text(aiReviewState.message, style = MaterialTheme.typography.bodyMedium, color = SignalSellCrimson)
                            null -> Text("Tap Review for an AI calibration assessment based on resolved outcomes.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }

            if (metrics.byMarket.isNotEmpty()) {
                item {
                    BreakdownCard("P&L by Market", metrics.byMarket)
                }
            }
            if (metrics.byTimeframe.isNotEmpty()) {
                item {
                    BreakdownCard("P&L by Timeframe", metrics.byTimeframe)
                }
            }
            if (metrics.byInstrument.isNotEmpty()) {
                item {
                    BreakdownCard("P&L by Instrument", metrics.byInstrument)
                }
            }
        }
    }
}

@Composable
private fun StatCol(label: String, value: String, color: Color = MaterialTheme.colorScheme.onSurface) {
    Column {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.titleMedium, color = color, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun BreakdownCard(title: String, data: Map<String, Double>) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            data.forEach { (k, v) ->
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(k, style = MaterialTheme.typography.bodyMedium)
                    Text(
                        String.format(Locale.US, "%+.2f%%", v),
                        style = MaterialTheme.typography.labelMedium,
                        color = if (v >= 0) SignalBuyEmerald else SignalSellCrimson
                    )
                }
            }
        }
    }
}

private fun fmtPct(v: Double): String = String.format(Locale.US, "%.1f%%", v)
