package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.TrendingDown
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.Calculate
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.market.MarketCatalog
import com.example.engine.RiskEngine
import com.example.model.InstrumentConfig
import com.example.model.MarketCategory
import com.example.model.MarketQuote
import com.example.model.UserProfile
import com.example.ui.theme.AiCyanAccent
import com.example.ui.theme.AiCyanContainer
import com.example.ui.theme.SignalBuyContainer
import com.example.ui.theme.SignalBuyEmerald
import com.example.ui.theme.SignalSellContainer
import com.example.ui.theme.SignalSellCrimson
import com.example.ui.theme.SignalWarnAmber
import java.util.Locale
import kotlin.math.abs

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PositionSizeCalculatorCard(
    profile: UserProfile,
    instruments: List<InstrumentConfig>,
    quotes: Map<String, MarketQuote>,
    initialSymbol: String = "EUR/USD"
) {
    val catalog = remember(instruments, profile.userId) {
        instruments.ifEmpty { MarketCatalog.defaultInstruments(profile.userId.ifBlank { "local" }) }
    }
    val initialInst = remember(catalog, initialSymbol) {
        catalog.firstOrNull { it.symbol.equals(initialSymbol, ignoreCase = true) }
            ?: catalog.first()
    }

    var selectedCategory by remember { mutableStateOf(initialInst.marketCategory) }
    var selectedSymbol by remember { mutableStateOf(initialInst.symbol) }
    var direction by remember { mutableStateOf("BUY") }
    var useFixedRiskUsd by remember { mutableStateOf(false) }

    var balanceStr by remember(profile.accountEquity) {
        mutableStateOf(formatCleanNumber(profile.accountEquity, 2))
    }
    var riskPctStr by remember(profile.riskPerTradePct) {
        mutableStateOf(formatCleanNumber(profile.riskPerTradePct, 2))
    }
    var fixedRiskUsdStr by remember(profile.accountEquity, profile.riskPerTradePct) {
        mutableStateOf(formatCleanNumber(profile.accountEquity * (profile.riskPerTradePct / 100.0), 2))
    }

    var pipSizeStr by remember { mutableStateOf(formatPipSize(initialInst.pipSize)) }
    var entryPriceStr by remember {
        val price = quotes[initialInst.symbol]?.price
            ?: RiskEngine.defaultReferencePrice(initialInst.symbol, initialInst.marketCategory)
        mutableStateOf(formatCalcPrice(price, initialInst.pipSize))
    }
    var stopLossPipsStr by remember {
        mutableStateOf(defaultStopLossPips(initialInst.symbol, initialInst.marketCategory))
    }
    var leverage by remember { mutableStateOf(if (initialInst.marketCategory == MarketCategory.FOREX) 30.0 else 5.0) }
    var tp1RStr by remember { mutableStateOf("1.0") }
    var tp2RStr by remember { mutableStateOf("2.0") }
    var tp3RStr by remember { mutableStateOf("3.0") }

    val activeInstrument = remember(catalog, selectedSymbol) {
        catalog.firstOrNull { it.symbol == selectedSymbol } ?: catalog.first()
    }
    val categoryInstruments = remember(catalog, selectedCategory) {
        catalog.filter { it.marketCategory == selectedCategory }
    }

    fun selectInstrumentForCalc(inst: InstrumentConfig) {
        selectedSymbol = inst.symbol
        selectedCategory = inst.marketCategory
        pipSizeStr = formatPipSize(inst.pipSize)
        val liveOrRef = quotes[inst.symbol]?.price
            ?: RiskEngine.defaultReferencePrice(inst.symbol, inst.marketCategory)
        entryPriceStr = formatCalcPrice(liveOrRef, inst.pipSize)
        stopLossPipsStr = defaultStopLossPips(inst.symbol, inst.marketCategory)
        leverage = when (inst.marketCategory) {
            MarketCategory.FOREX -> 30.0
            MarketCategory.CRYPTO -> 10.0
            MarketCategory.STOCK -> 5.0
        }
    }

    val liveQuote = quotes[selectedSymbol]
    val entryVal = entryPriceStr.toDoubleOrNull() ?: 0.0
    val pipSizeVal = pipSizeStr.toDoubleOrNull() ?: activeInstrument.pipSize
    val slPipsVal = stopLossPipsStr.toDoubleOrNull() ?: 0.0
    val balanceVal = balanceStr.toDoubleOrNull() ?: 0.0
    val riskPctVal = riskPctStr.toDoubleOrNull() ?: 0.0
    val fixedRiskVal = fixedRiskUsdStr.toDoubleOrNull() ?: 0.0

    // Resolve live USD/JPY or quote cross rate if present in quotes
    val crossQuoteToUsd = remember(selectedSymbol, selectedCategory, quotes, entryVal) {
        if (selectedCategory != MarketCategory.FOREX) 0.0
        else {
            val quoteCcy = selectedSymbol.substringAfter("/", "")
            when {
                quoteCcy == "USD" -> 1.0
                selectedSymbol.startsWith("USD/") && entryVal > 0.0 -> 1.0 / entryVal
                quoteCcy == "JPY" -> quotes["USD/JPY"]?.price?.takeIf { it > 0.0 }?.let { 1.0 / it } ?: 0.0
                quoteCcy == "CHF" -> quotes["USD/CHF"]?.price?.takeIf { it > 0.0 }?.let { 1.0 / it } ?: 0.0
                quoteCcy == "CAD" -> quotes["USD/CAD"]?.price?.takeIf { it > 0.0 }?.let { 1.0 / it } ?: 0.0
                else -> 0.0
            }
        }
    }

    val calcResult = remember(
        selectedSymbol,
        selectedCategory,
        balanceVal,
        riskPctVal,
        fixedRiskVal,
        useFixedRiskUsd,
        entryVal,
        slPipsVal,
        pipSizeVal,
        direction,
        leverage,
        tp1RStr,
        tp2RStr,
        tp3RStr,
        crossQuoteToUsd
    ) {
        RiskEngine.calculatePipPositionSize(
            RiskEngine.PipPositionSizeInput(
                symbol = selectedSymbol,
                category = selectedCategory,
                accountBalanceUsd = balanceVal,
                riskPercent = riskPctVal,
                fixedRiskUsd = fixedRiskVal,
                useFixedRiskUsd = useFixedRiskUsd,
                entryPrice = entryVal,
                stopLossPips = slPipsVal,
                pipSize = pipSizeVal,
                direction = direction,
                leverage = leverage,
                tp1R = tp1RStr.toDoubleOrNull() ?: 1.0,
                tp2R = tp2RStr.toDoubleOrNull() ?: 2.0,
                tp3R = tp3RStr.toDoubleOrNull() ?: 3.0,
                quoteToUsdRate = crossQuoteToUsd
            )
        )
    }

    val isBuy = direction == "BUY"
    val dirColor = if (isBuy) SignalBuyEmerald else SignalSellCrimson

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("position_size_calculator_card"),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, AiCyanAccent.copy(alpha = 0.4f))
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Default.Calculate,
                        contentDescription = null,
                        tint = AiCyanAccent,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Column {
                        Text(
                            "Position Size & R:R Calculator",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            "Account- & pip-based sizing across FX, Crypto & Equities",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                StatusPill(
                    text = "$selectedSymbol • $direction",
                    fg = dirColor,
                    bg = dirColor.copy(alpha = 0.14f)
                )
            }

            // Market category selector
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                MarketCategory.entries.forEach { cat ->
                    FilterChip(
                        selected = selectedCategory == cat,
                        onClick = {
                            selectedCategory = cat
                            val firstInCat = catalog.firstOrNull { it.marketCategory == cat }
                            if (firstInCat != null) selectInstrumentForCalc(firstInCat)
                        },
                        label = { Text(cat.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("calc_cat_${cat.name.lowercase(Locale.US)}")
                    )
                }
            }

            // Instrument selector strip
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                categoryInstruments.forEach { inst ->
                    val hasLive = quotes[inst.symbol] != null
                    FilterChip(
                        selected = selectedSymbol == inst.symbol,
                        onClick = { selectInstrumentForCalc(inst) },
                        label = {
                            Text(
                                text = if (hasLive) "${inst.symbol} •" else inst.symbol,
                                style = MaterialTheme.typography.labelMedium
                            )
                        },
                        modifier = Modifier.testTag("calc_sym_${inst.symbol}")
                    )
                }
            }

            // Direction + Live Price Sync Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilterChip(
                    selected = isBuy,
                    onClick = { direction = "BUY" },
                    leadingIcon = {
                        Icon(
                            Icons.AutoMirrored.Filled.TrendingUp,
                            contentDescription = "Buy",
                            modifier = Modifier.size(16.dp)
                        )
                    },
                    label = { Text("BUY") },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = SignalBuyContainer,
                        selectedLabelColor = SignalBuyEmerald,
                        selectedLeadingIconColor = SignalBuyEmerald
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("calc_dir_buy")
                )
                FilterChip(
                    selected = !isBuy,
                    onClick = { direction = "SELL" },
                    leadingIcon = {
                        Icon(
                            Icons.AutoMirrored.Filled.TrendingDown,
                            contentDescription = "Sell",
                            modifier = Modifier.size(16.dp)
                        )
                    },
                    label = { Text("SELL") },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = SignalSellContainer,
                        selectedLabelColor = SignalSellCrimson,
                        selectedLeadingIconColor = SignalSellCrimson
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("calc_dir_sell")
                )
                OutlinedButton(
                    onClick = {
                        val price = liveQuote?.price
                            ?: RiskEngine.defaultReferencePrice(selectedSymbol, selectedCategory)
                        entryPriceStr = formatCalcPrice(price, pipSizeVal)
                    },
                    modifier = Modifier.testTag("calc_sync_live_price")
                ) {
                    Icon(Icons.Default.Sync, contentDescription = "Sync price", modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(if (liveQuote != null) "Live" else "Ref", style = MaterialTheme.typography.labelMedium)
                }
            }

            // Account Balance + Quick Presets
            OutlinedTextField(
                value = balanceStr,
                onValueChange = { balanceStr = it },
                label = { Text("Account Balance (USD)") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("calc_account_balance")
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                val balancePresets = listOf(
                    "Profile" to profile.accountEquity,
                    "$5K" to 5_000.0,
                    "$10K" to 10_000.0,
                    "$25K" to 25_000.0,
                    "$100K" to 100_000.0
                )
                balancePresets.forEach { (label, amt) ->
                    FilterChip(
                        selected = abs((balanceStr.toDoubleOrNull() ?: 0.0) - amt) < 0.5,
                        onClick = { balanceStr = formatCleanNumber(amt, 2) },
                        label = { Text(label, style = MaterialTheme.typography.labelSmall) }
                    )
                }
            }

            // Risk Mode Toggle + Input
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = !useFixedRiskUsd,
                    onClick = { useFixedRiskUsd = false },
                    label = { Text("Risk % of Balance") },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("calc_risk_mode_pct")
                )
                FilterChip(
                    selected = useFixedRiskUsd,
                    onClick = { useFixedRiskUsd = true },
                    label = { Text("Fixed Risk ($)") },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("calc_risk_mode_usd")
                )
            }

            if (!useFixedRiskUsd) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = riskPctStr,
                        onValueChange = { riskPctStr = it },
                        label = { Text("Risk (%)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("calc_risk_pct")
                    )
                    Column(modifier = Modifier.weight(1.4f)) {
                        Text(
                            "Risk: ${String.format(Locale.US, "%.2f", calcResult.effectiveRiskPercent)}% = $${String.format(Locale.US, "%.2f", calcResult.riskAmountUsd)}",
                            style = MaterialTheme.typography.labelMedium,
                            color = AiCyanAccent
                        )
                        Slider(
                            value = (riskPctVal.toFloat()).coerceIn(0.25f, 5.0f),
                            onValueChange = {
                                val snapped = (kotlin.math.round(it * 4f) / 4f).coerceIn(0.25f, 5.0f)
                                riskPctStr = String.format(Locale.US, "%.2f", snapped)
                            },
                            valueRange = 0.25f..5.0f,
                            modifier = Modifier.testTag("calc_risk_slider")
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(0.5, 1.0, 1.5, 2.0, 3.0).forEach { pct ->
                        FilterChip(
                            selected = abs(riskPctVal - pct) < 0.01,
                            onClick = { riskPctStr = String.format(Locale.US, "%.2f", pct) },
                            label = { Text("${formatCleanNumber(pct, 1)}%", style = MaterialTheme.typography.labelSmall) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            } else {
                OutlinedTextField(
                    value = fixedRiskUsdStr,
                    onValueChange = { fixedRiskUsdStr = it },
                    label = { Text("Fixed Risk Amount (USD)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("calc_fixed_risk_usd")
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(50.0, 100.0, 250.0, 500.0, 1000.0).forEach { usd ->
                        FilterChip(
                            selected = abs(fixedRiskVal - usd) < 0.5,
                            onClick = { fixedRiskUsdStr = formatCleanNumber(usd, 0) },
                            label = { Text("$${usd.toInt()}", style = MaterialTheme.typography.labelSmall) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            // Stop-Loss Pips + Quick Presets
            OutlinedTextField(
                value = stopLossPipsStr,
                onValueChange = { stopLossPipsStr = it },
                label = {
                    val unitName = if (selectedCategory == MarketCategory.FOREX) "Pips" else "Ticks / Points"
                    Text("Stop-Loss Distance ($unitName)")
                },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("calc_sl_pips")
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                val pipPresets = when {
                    selectedSymbol.startsWith("XAU/") -> listOf(100, 250, 500, 1000, 1500)
                    selectedCategory == MarketCategory.FOREX -> listOf(10, 15, 25, 40, 60, 100)
                    selectedCategory == MarketCategory.CRYPTO -> listOf(50, 150, 300, 500, 1000)
                    else -> listOf(50, 100, 200, 500, 1000)
                }
                pipPresets.forEach { p ->
                    FilterChip(
                        selected = abs(slPipsVal - p.toDouble()) < 0.01,
                        onClick = { stopLossPipsStr = p.toString() },
                        label = { Text("$p", style = MaterialTheme.typography.labelSmall) },
                        modifier = Modifier.testTag("calc_sl_preset_$p")
                    )
                }
            }

            // Entry Price & Pip Size
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = entryPriceStr,
                    onValueChange = { entryPriceStr = it },
                    label = { Text("Entry Price") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier
                        .weight(1.3f)
                        .testTag("calc_entry_price")
                )
                OutlinedTextField(
                    value = pipSizeStr,
                    onValueChange = { pipSizeStr = it },
                    label = { Text("Pip / Tick Size") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("calc_pip_size")
                )
            }

            // Leverage Selector
            Text(
                "Account Leverage (1:${leverage.toInt()})",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf(1.0, 10.0, 30.0, 50.0, 100.0).forEach { lev ->
                    FilterChip(
                        selected = abs(leverage - lev) < 0.1,
                        onClick = { leverage = lev },
                        label = { Text("1:${lev.toInt()}", style = MaterialTheme.typography.labelSmall) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("calc_lev_${lev.toInt()}")
                    )
                }
            }

            // Target R:R Presets + Multi-Target Multipliers
            Text(
                "Take-Profit R:R Multipliers",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf(1.5, 2.0, 3.0, 4.0).forEach { r ->
                    val currentTp2 = tp2RStr.toDoubleOrNull() ?: 2.0
                    FilterChip(
                        selected = abs(currentTp2 - r) < 0.01,
                        onClick = {
                            tp1RStr = formatCleanNumber(r * 0.5, 2)
                            tp2RStr = formatCleanNumber(r, 2)
                            tp3RStr = formatCleanNumber(r * 1.5, 2)
                        },
                        label = { Text("1:${formatCleanNumber(r, 1)}", style = MaterialTheme.typography.labelSmall) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("calc_rr_preset_${formatCleanNumber(r, 1)}")
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = tp1RStr,
                    onValueChange = { tp1RStr = it },
                    label = { Text("TP1 (R)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("calc_tp1_r")
                )
                OutlinedTextField(
                    value = tp2RStr,
                    onValueChange = { tp2RStr = it },
                    label = { Text("TP2 (R)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("calc_tp2_r")
                )
                OutlinedTextField(
                    value = tp3RStr,
                    onValueChange = { tp3RStr = it },
                    label = { Text("TP3 (R)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("calc_tp3_r")
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            // OUTPUT SUMMARY HERO PANEL
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, AiCyanAccent.copy(alpha = 0.35f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("calc_result_summary")
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = when {
                                    selectedSymbol.startsWith("XAU/") || selectedSymbol.startsWith("XAG/") ->
                                        "RECOMMENDED SIZE (${selectedSymbol.substringBefore("/")})"
                                    selectedCategory == MarketCategory.FOREX -> "RECOMMENDED LOT SIZE"
                                    selectedCategory == MarketCategory.CRYPTO -> "RECOMMENDED COIN SIZE"
                                    else -> "RECOMMENDED SHARE SIZE"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = formatPrimarySize(calcResult),
                                style = MaterialTheme.typography.headlineMedium,
                                color = AiCyanAccent,
                                fontWeight = FontWeight.ExtraBold
                            )
                            if (selectedCategory == MarketCategory.FOREX) {
                                Text(
                                    text = if (calcResult.lotContractSize >= 100_000.0) {
                                        "${String.format(Locale.US, "%.2f", calcResult.miniLots)} Mini • " +
                                            "${String.format(Locale.US, "%.1f", calcResult.microLots)} Micro • " +
                                            "${String.format(Locale.US, "%,.0f", calcResult.positionUnits)} units"
                                    } else {
                                        "${String.format(Locale.US, "%.2f", calcResult.standardLots)} Std Contracts (${calcResult.lotContractSize.toInt()} oz/lot)"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            } else {
                                Text(
                                    text = "Notional Exposure: $${String.format(Locale.US, "%,.2f", calcResult.notionalValueUsd)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Surface(
                            color = AiCyanContainer,
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                horizontalAlignment = Alignment.End
                            ) {
                                Text("BE Win Rate", style = MaterialTheme.typography.labelSmall, color = AiCyanAccent)
                                Text(
                                    "${String.format(Locale.US, "%.1f", calcResult.breakEvenWinRatePct)}%",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = AiCyanAccent,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }

                    // 2x2 Key Metrics Grid
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        CalcKpiTile(
                            label = "Risk Amount",
                            value = "$${String.format(Locale.US, "%.2f", calcResult.riskAmountUsd)}",
                            sub = "${String.format(Locale.US, "%.2f", calcResult.effectiveRiskPercent)}% of equity",
                            valueColor = SignalSellCrimson,
                            modifier = Modifier.weight(1f)
                        )
                        CalcKpiTile(
                            label = "Pip Value",
                            value = "$${String.format(Locale.US, "%.2f", calcResult.dollarPerPip)}/pip",
                            sub = "1 Std: $${String.format(Locale.US, "%.2f", calcResult.pipValuePerContractUsd)}/pip",
                            valueColor = AiCyanAccent,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        CalcKpiTile(
                            label = "Stop-Loss Level",
                            value = formatCalcPrice(calcResult.stopLossPrice, calcResult.pipSize),
                            sub = "-${formatCleanNumber(calcResult.stopLossPips, 1)} pips (${String.format(Locale.US, "%.2f", calcResult.stopDistancePct)}%)",
                            valueColor = SignalSellCrimson,
                            modifier = Modifier.weight(1f)
                        )
                        val marginColor = when {
                            calcResult.marginUtilizationPct > 100.0 -> SignalSellCrimson
                            calcResult.marginUtilizationPct > 70.0 -> SignalWarnAmber
                            else -> SignalBuyEmerald
                        }
                        CalcKpiTile(
                            label = "Margin Required (1:${calcResult.leverage.toInt()})",
                            value = "$${String.format(Locale.US, "%,.2f", calcResult.requiredMarginUsd)}",
                            sub = "${String.format(Locale.US, "%.1f", calcResult.marginUtilizationPct)}% util • ${String.format(Locale.US, "%.1fx", calcResult.effectiveLeverage)} eff",
                            valueColor = marginColor,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            // VISUAL RISK-TO-REWARD LADDER
            val primaryTarget = calcResult.targets.getOrNull(1) ?: calcResult.targets.firstOrNull()
            if (primaryTarget != null && calcResult.isValid) {
                val totalR = 1.0 + primaryTarget.rewardToRisk
                val riskWeight = (1.0 / totalR).toFloat().coerceIn(0.1f, 0.9f)
                val rewardWeight = (primaryTarget.rewardToRisk / totalR).toFloat().coerceIn(0.1f, 0.9f)

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            "Risk-to-Reward Scale (1:${formatCleanNumber(primaryTarget.rewardToRisk, 2)})",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            "-$${String.format(Locale.US, "%.0f", calcResult.riskAmountUsd)} vs +$${String.format(Locale.US, "%.0f", primaryTarget.potentialProfitUsd)}",
                            style = MaterialTheme.typography.labelMedium,
                            color = SignalBuyEmerald
                        )
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(10.dp)
                            .clip(RoundedCornerShape(5.dp))
                    ) {
                        Box(
                            modifier = Modifier
                                .weight(riskWeight)
                                .height(10.dp)
                                .background(SignalSellCrimson)
                        )
                        Box(
                            modifier = Modifier
                                .weight(rewardWeight)
                                .height(10.dp)
                                .background(SignalBuyEmerald)
                        )
                    }
                }
            }

            // TARGET LADDER TABLE (SL, TP1, TP2, TP3)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    "Risk & Profit Target Ladder",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                LadderRow(
                    badge = "SL",
                    rrLabel = "-1.0R",
                    priceText = formatCalcPrice(calcResult.stopLossPrice, calcResult.pipSize),
                    pipsText = "-${formatCleanNumber(calcResult.stopLossPips, 1)} pips",
                    pnlText = "-$${String.format(Locale.US, "%.2f", calcResult.riskAmountUsd)}",
                    pctText = "-${String.format(Locale.US, "%.2f", calcResult.effectiveRiskPercent)}%",
                    accent = SignalSellCrimson
                )
                calcResult.targets.forEach { target ->
                    LadderRow(
                        badge = target.label,
                        rrLabel = "+${formatCleanNumber(target.rewardToRisk, 2)}R",
                        priceText = formatCalcPrice(target.targetPrice, calcResult.pipSize),
                        pipsText = "+${formatCleanNumber(target.targetPips, 1)} pips",
                        pnlText = "+$${String.format(Locale.US, "%.2f", target.potentialProfitUsd)}",
                        pctText = "+${String.format(Locale.US, "%.2f", target.accountReturnPct)}%",
                        accent = SignalBuyEmerald
                    )
                }
            }

            // WARNINGS
            if (calcResult.warnings.isNotEmpty()) {
                Surface(
                    color = SignalWarnAmber.copy(alpha = 0.12f),
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, SignalWarnAmber.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        calcResult.warnings.forEach { warning ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    Icons.Default.WarningAmber,
                                    contentDescription = null,
                                    tint = SignalWarnAmber,
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(warning, style = MaterialTheme.typography.labelSmall, color = SignalWarnAmber)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CalcKpiTile(
    label: String,
    value: String,
    sub: String,
    valueColor: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier
    ) {
        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.titleMedium, color = valueColor, fontWeight = FontWeight.Bold)
            Text(sub, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun LadderRow(
    badge: String,
    rrLabel: String,
    priceText: String,
    pipsText: String,
    pnlText: String,
    pctText: String,
    accent: Color
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.28f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1.1f)) {
                StatusPill(text = badge, fg = accent, bg = accent.copy(alpha = 0.14f))
                Spacer(Modifier.width(6.dp))
                Text(rrLabel, style = MaterialTheme.typography.labelMedium, color = accent, fontWeight = FontWeight.SemiBold)
            }
            Column(horizontalAlignment = Alignment.End, modifier = Modifier.weight(1f)) {
                Text(priceText, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                Text(pipsText, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Column(horizontalAlignment = Alignment.End, modifier = Modifier.weight(1f)) {
                Text(pnlText, style = MaterialTheme.typography.labelLarge, color = accent, fontWeight = FontWeight.Bold)
                Text(pctText, style = MaterialTheme.typography.labelSmall, color = accent)
            }
        }
    }
}

private fun defaultStopLossPips(symbol: String, category: MarketCategory): String = when {
    symbol.startsWith("XAU/") -> "500"
    symbol.startsWith("XAG/") -> "250"
    category == MarketCategory.FOREX -> "25"
    symbol.startsWith("BTC/") -> "500"
    category == MarketCategory.CRYPTO -> "150"
    else -> "200"
}

private fun formatPipSize(pipSize: Double): String = when {
    pipSize < 0.0001 -> String.format(Locale.US, "%.5f", pipSize)
    pipSize < 0.001 -> String.format(Locale.US, "%.4f", pipSize)
    pipSize < 0.01 -> String.format(Locale.US, "%.3f", pipSize)
    pipSize < 0.1 -> String.format(Locale.US, "%.2f", pipSize)
    else -> String.format(Locale.US, "%.2f", pipSize)
}

private fun formatCalcPrice(price: Double, pipSize: Double): String {
    if (price <= 0.0) return "0.00"
    val decimals = when {
        pipSize <= 0.00001 -> 5
        pipSize <= 0.0001 -> 4
        pipSize <= 0.001 -> 3
        pipSize <= 0.01 -> 2
        else -> 2
    }
    return String.format(Locale.US, "%.${decimals}f", price)
}

private fun formatCleanNumber(value: Double, decimals: Int): String {
    val raw = String.format(Locale.US, "%.${decimals}f", value)
    return if (raw.contains(".")) raw.trimEnd('0').trimEnd('.') else raw
}

private fun formatPrimarySize(result: RiskEngine.PipPositionSizeResult): String {
    return when {
        result.symbol.startsWith("XAU/") || result.symbol.startsWith("XAG/") ->
            "${String.format(Locale.US, "%.2f", result.positionUnits)} oz"
        result.category == MarketCategory.FOREX ->
            "${String.format(Locale.US, "%.2f", result.standardLots)} Lots"
        result.category == MarketCategory.CRYPTO ->
            if (result.positionUnits < 1.0) "${String.format(Locale.US, "%.4f", result.positionUnits)} ${result.symbol.substringBefore("/")}"
            else "${String.format(Locale.US, "%.2f", result.positionUnits)} ${result.symbol.substringBefore("/")}"
        else -> "${String.format(Locale.US, "%.2f", result.positionUnits)} Shares"
    }
}
