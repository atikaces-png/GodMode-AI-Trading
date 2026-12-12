package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.model.InstrumentConfig
import com.example.model.MarketCategory
import com.example.model.MarketQuote
import com.example.model.SignalEvaluation
import com.example.model.SignalStatus
import com.example.model.Timeframe
import com.example.model.TradingSignal
import com.example.ui.components.StatusPill
import com.example.ui.components.TradingSignalCard
import com.example.ui.components.fmtChartPrice
import com.example.ui.theme.AiCyanAccent
import com.example.ui.theme.SignalBuyContainer
import com.example.ui.theme.SignalBuyEmerald
import com.example.ui.theme.SignalSellContainer
import com.example.ui.theme.SignalSellCrimson
import com.example.ui.theme.SignalWarnAmber
import com.example.ui.theme.SignalWarnContainer
import java.util.Locale

@Composable
fun LiveSignalsScreen(
    signals: List<TradingSignal>,
    onOpenSignalDetail: (TradingSignal) -> Unit,
    onViewChart: (String, Timeframe) -> Unit,
    onTrackResult: () -> Unit,
    onAddWatchlist: (String) -> Unit
) {
    var categoryFilter by remember { mutableStateOf<MarketCategory?>(null) }
    val active = signals.filter {
        (it.signalStatus == SignalStatus.OPEN || it.signalStatus == SignalStatus.TP1_HIT || it.signalStatus == SignalStatus.TP2_HIT) &&
            (categoryFilter == null || it.marketCategory == categoryFilter)
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().testTag("live_signals_list"),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = categoryFilter == null, onClick = { categoryFilter = null }, label = { Text("All (${signals.count { !it.signalStatus.terminal }})") })
                MarketCategory.entries.forEach { cat ->
                    FilterChip(
                        selected = categoryFilter == cat,
                        onClick = { categoryFilter = cat },
                        label = { Text(cat.label) }
                    )
                }
            }
        }
        if (active.isEmpty()) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text("WAIT / NO TRADE", style = MaterialTheme.typography.titleMedium, color = SignalWarnAmber)
                        Text(
                            "No active qualifying signals in this category. GODMODE AI never forces signals when conditions conflict.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        } else {
            items(active, key = { it.id.ifBlank { it.signalCode } }) { sig ->
                TradingSignalCard(
                    signal = sig,
                    onViewAnalysis = { onOpenSignalDetail(sig) },
                    onViewChart = { onViewChart(sig.symbol, Timeframe.fromCode(sig.timeframe)) },
                    onTrackResult = onTrackResult,
                    onAddToWatchlist = { onAddWatchlist(sig.symbol) }
                )
            }
        }
    }
}

@Composable
fun MarketCategoryScannerScreen(
    category: MarketCategory,
    instruments: List<InstrumentConfig>,
    quotes: Map<String, MarketQuote>,
    evaluations: Map<String, SignalEvaluation>,
    isScanning: Boolean,
    onScanNow: () -> Unit,
    onSelectSymbol: (String) -> Unit,
    onToggleEnabled: (InstrumentConfig) -> Unit,
    onToggleWatchlist: (InstrumentConfig) -> Unit,
    onAddCustomInstrument: (String, String, MarketCategory, String, Double) -> Unit
) {
    val list = instruments.filter { it.marketCategory == category }
    var showAddDialog by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("${category.label} Scanner", style = MaterialTheme.typography.headlineMedium)
                    Text("${list.count { it.enabled }}/${list.size} pairs enabled", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { showAddDialog = true }, modifier = Modifier.testTag("add_instrument_button")) {
                        Icon(Icons.Default.Add, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Add")
                    }
                    Button(onClick = onScanNow, enabled = !isScanning) {
                        Icon(Icons.Default.PlayArrow, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Scan")
                    }
                }
            }
        }

        items(list, key = { it.id.ifBlank { it.symbol } }) { inst ->
            InstrumentScannerRow(
                inst = inst,
                quote = quotes[inst.symbol],
                eval = evaluations[inst.symbol],
                onInspect = { onSelectSymbol(inst.symbol) },
                onToggleEnabled = { onToggleEnabled(inst) },
                onToggleWatchlist = { onToggleWatchlist(inst) }
            )
        }
    }

    if (showAddDialog) {
        AddInstrumentDialog(
            defaultCategory = category,
            onDismiss = { showAddDialog = false },
            onAdd = { sym, name, exch, pip ->
                onAddCustomInstrument(sym, name, category, exch, pip)
                showAddDialog = false
            }
        )
    }
}

@Composable
fun WatchlistScreen(
    instruments: List<InstrumentConfig>,
    quotes: Map<String, MarketQuote>,
    evaluations: Map<String, SignalEvaluation>,
    onSelectSymbol: (String) -> Unit,
    onToggleWatchlist: (InstrumentConfig) -> Unit
) {
    val starred = instruments.filter { it.inWatchlist }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Text("Multi-Market Watchlist (${starred.size})", style = MaterialTheme.typography.headlineMedium)
        }
        if (starred.isEmpty()) {
            item {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                    Text(
                        "No instruments starred yet. Tap the bookmark icon in any scanner or signal card.",
                        modifier = Modifier.padding(16.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            items(starred, key = { it.id.ifBlank { it.symbol } }) { inst ->
                InstrumentScannerRow(
                    inst = inst,
                    quote = quotes[inst.symbol],
                    eval = evaluations[inst.symbol],
                    onInspect = { onSelectSymbol(inst.symbol) },
                    onToggleEnabled = null,
                    onToggleWatchlist = { onToggleWatchlist(inst) }
                )
            }
        }
    }
}

@Composable
private fun InstrumentScannerRow(
    inst: InstrumentConfig,
    quote: MarketQuote?,
    eval: SignalEvaluation?,
    onInspect: () -> Unit,
    onToggleEnabled: (() -> Unit)?,
    onToggleWatchlist: () -> Unit
) {
    Card(
        onClick = onInspect,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(inst.symbol, style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.width(6.dp))
                        Text(inst.exchange, style = MaterialTheme.typography.labelSmall, color = AiCyanAccent)
                    }
                    Text(inst.name, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }

                if (quote != null) {
                    Column(horizontalAlignment = Alignment.End) {
                        Text(fmtChartPrice(quote.price), style = MaterialTheme.typography.titleMedium)
                        Text(
                            String.format(Locale.US, "%+.2f%%", quote.change24hPct),
                            style = MaterialTheme.typography.labelSmall,
                            color = if (quote.change24hPct >= 0) SignalBuyEmerald else SignalSellCrimson
                        )
                    }
                } else {
                    Text("Not scanned", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }

                IconButton(onClick = onToggleWatchlist) {
                    Icon(
                        imageVector = if (inst.inWatchlist) Icons.Default.Bookmark else Icons.Default.BookmarkBorder,
                        contentDescription = "Toggle Watchlist",
                        tint = if (inst.inWatchlist) SignalWarnAmber else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (onToggleEnabled != null) {
                    Switch(checked = inst.enabled, onCheckedChange = { onToggleEnabled() })
                }
            }

            if (eval != null) {
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val (fg, bg) = when (eval.verdict) {
                        "BUY" -> SignalBuyEmerald to SignalBuyContainer
                        "SELL" -> SignalSellCrimson to SignalSellContainer
                        else -> SignalWarnAmber to SignalWarnContainer
                    }
                    StatusPill("${eval.verdict} (${eval.confidenceScore}/100)", fg, bg)
                    Text(
                        "RSI ${String.format(Locale.US, "%.1f", eval.indicatorSnapshot.rsi14)} • ADX ${String.format(Locale.US, "%.1f", eval.indicatorSnapshot.adx14)} • ${eval.trendDirection}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun AddInstrumentDialog(
    defaultCategory: MarketCategory,
    onDismiss: () -> Unit,
    onAdd: (String, String, String, Double) -> Unit
) {
    var symbol by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var exchange by remember {
        mutableStateOf(
            when (defaultCategory) {
                MarketCategory.FOREX -> "FX"
                MarketCategory.CRYPTO -> "BINANCE"
                MarketCategory.STOCK -> "NASDAQ"
            }
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add ${defaultCategory.label} Instrument") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = symbol,
                    onValueChange = { symbol = it },
                    label = {
                        Text(
                            when (defaultCategory) {
                                MarketCategory.FOREX -> "Pair (e.g. EUR/GBP)"
                                MarketCategory.CRYPTO -> "Pair (e.g. UNI/USD)"
                                MarketCategory.STOCK -> "Ticker (e.g. SPY)"
                            }
                        )
                    },
                    singleLine = true
                )
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Asset Name") },
                    singleLine = true
                )
                OutlinedTextField(
                    value = exchange,
                    onValueChange = { exchange = it },
                    label = { Text("Exchange / Venue") },
                    singleLine = true
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val pip = if (defaultCategory == MarketCategory.FOREX) 0.0001 else 0.01
                    if (symbol.isNotBlank()) onAdd(symbol, name, exchange, pip)
                }
            ) { Text("Add Instrument") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
