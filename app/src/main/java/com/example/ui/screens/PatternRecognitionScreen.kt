package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material.icons.automirrored.filled.ShowChart
import androidx.compose.material.icons.automirrored.filled.TrendingDown
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CandlestickChart
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Timeline
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.ai.AiPatternAudit
import com.example.engine.DetectedPattern
import com.example.engine.PatternFamily
import com.example.engine.PatternScannerSnapshot
import com.example.engine.PatternStage
import com.example.model.MarketCategory
import com.example.model.MarketQuote
import com.example.model.SignalEvaluation
import com.example.ui.components.CandlestickTerminalChart
import com.example.ui.components.StatusPill
import com.example.ui.components.fmtChartPrice
import com.example.ui.theme.AiCyanAccent
import com.example.ui.theme.AiCyanContainer
import com.example.ui.theme.SignalBuyEmerald
import com.example.ui.theme.SignalSellCrimson
import com.example.ui.theme.SignalWarnAmber
import com.example.ui.viewmodel.DataUiState
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PatternRecognitionScreen(
    snapshot: PatternScannerSnapshot,
    quotes: Map<String, MarketQuote>,
    evaluations: Map<String, SignalEvaluation>,
    selectedPattern: DetectedPattern?,
    aiAuditState: DataUiState<AiPatternAudit>?,
    isScanning: Boolean,
    onSelectPattern: (DetectedPattern) -> Unit,
    onOpenOnDashboardChart: (DetectedPattern) -> Unit,
    onRunAiPatternAudit: (DetectedPattern) -> Unit,
    onRefreshScan: () -> Unit
) {
    var familyFilter by remember { mutableStateOf<PatternFamily?>(null) }
    var categoryFilter by remember { mutableStateOf<MarketCategory?>(null) }
    var confirmedOnly by remember { mutableStateOf(false) }

    val filteredPatterns = remember(snapshot.patterns, familyFilter, categoryFilter, confirmedOnly) {
        snapshot.patterns.filter { p ->
            val famOk = familyFilter == null || p.family == familyFilter
            val catOk = categoryFilter == null || p.category == categoryFilter
            val stageOk = !confirmedOnly || p.stage != PatternStage.FORMING
            famOk && catOk && stageOk
        }
    }

    val activeFocusPattern = selectedPattern ?: filteredPatterns.firstOrNull() ?: snapshot.patterns.firstOrNull()
    val focusQuote = activeFocusPattern?.let { quotes[it.symbol] }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("pattern_recognition_list"),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Header
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.AutoMirrored.Filled.ShowChart, null, tint = AiCyanAccent, modifier = Modifier.size(22.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("AI Pattern Recognition", style = MaterialTheme.typography.headlineMedium)
                    }
                    Text(
                        "Real-time Harmonics (XABCD), Elliott Waves (1-5 / A-B-C) & Chart Breakouts",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                OutlinedButton(
                    onClick = onRefreshScan,
                    enabled = !isScanning,
                    modifier = Modifier.testTag("pattern_rescan_button")
                ) {
                    if (isScanning) {
                        CircularProgressIndicator(Modifier.size(16.dp), color = AiCyanAccent, strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Default.Refresh, null, Modifier.size(16.dp))
                    }
                    Spacer(Modifier.width(4.dp))
                    Text(if (isScanning) "Scanning" else "Rescan")
                }
            }
        }

        // KPI Summary Strip
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                PatternMetricTile("Total Patterns", "${snapshot.patterns.size}", AiCyanAccent)
                PatternMetricTile("Harmonics", "${snapshot.harmonicCount}", Color(0xFF80D8FF))
                PatternMetricTile("Elliott Waves", "${snapshot.elliottCount}", SignalWarnAmber)
                PatternMetricTile("Breakouts", "${snapshot.breakoutCount}", SignalBuyEmerald)
                PatternMetricTile("Bull / Bear", "${snapshot.bullishCount} / ${snapshot.bearishCount}", if (snapshot.bullishCount >= snapshot.bearishCount) SignalBuyEmerald else SignalSellCrimson)
                PatternMetricTile("Assets Scanned", "${snapshot.totalScannedAssets}", MaterialTheme.colorScheme.onSurface)
            }
        }

        // Interactive Pattern Geometry Chart Inspector
        if (activeFocusPattern != null && focusQuote != null && focusQuote.candles.isNotEmpty()) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(
                        1.dp,
                        (if (activeFocusPattern.isBullish) SignalBuyEmerald else SignalSellCrimson).copy(alpha = 0.45f)
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    "${activeFocusPattern.symbol} • ${activeFocusPattern.name}",
                                    style = MaterialTheme.typography.titleMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    activeFocusPattern.ratiosSummary,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = AiCyanAccent
                                )
                            }
                            StatusPill(
                                text = "${activeFocusPattern.confidenceScore}% ${activeFocusPattern.stage.label.uppercase(Locale.US)}",
                                fg = if (activeFocusPattern.isBullish) SignalBuyEmerald else SignalSellCrimson,
                                bg = (if (activeFocusPattern.isBullish) SignalBuyEmerald else SignalSellCrimson).copy(alpha = 0.14f)
                            )
                        }

                        CandlestickTerminalChart(
                            candles = focusQuote.candles,
                            evaluation = evaluations[activeFocusPattern.symbol],
                            overlayPattern = activeFocusPattern
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            PatternLevelReadout("Key Level", fmtChartPrice(activeFocusPattern.keyLevelPrice), AiCyanAccent)
                            PatternLevelReadout("Invalidation", fmtChartPrice(activeFocusPattern.invalidationPrice), SignalSellCrimson)
                            PatternLevelReadout("Target 1", fmtChartPrice(activeFocusPattern.targetPrice1), SignalBuyEmerald)
                            PatternLevelReadout("Target 2", fmtChartPrice(activeFocusPattern.targetPrice2), SignalBuyEmerald)
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = { onRunAiPatternAudit(activeFocusPattern) },
                                enabled = aiAuditState !is DataUiState.Loading,
                                colors = ButtonDefaults.buttonColors(containerColor = AiCyanContainer, contentColor = AiCyanAccent),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("run_ai_pattern_audit_button")
                            ) {
                                if (aiAuditState is DataUiState.Loading) {
                                    CircularProgressIndicator(Modifier.size(16.dp), color = AiCyanAccent, strokeWidth = 2.dp)
                                    Spacer(Modifier.width(6.dp))
                                    Text("Auditing...")
                                } else {
                                    Icon(Icons.Default.AutoAwesome, null, Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Gemini AI Verify")
                                }
                            }
                            OutlinedButton(
                                onClick = { onOpenOnDashboardChart(activeFocusPattern) },
                                modifier = Modifier.testTag("open_pattern_dashboard_button")
                            ) {
                                Icon(Icons.Default.CandlestickChart, null, Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Terminal Chart")
                            }
                        }

                        // Gemini Multimodal AI Pattern Validation Result
                        AnimatedVisibility(visible = aiAuditState != null && aiAuditState !is DataUiState.Loading) {
                            when (aiAuditState) {
                                is DataUiState.Success -> {
                                    val audit = aiAuditState.data
                                    val verdictColor = when (audit.structuralVerdict) {
                                        "HIGH_CONVICTION" -> SignalBuyEmerald
                                        "MODERATE_CONFIRMATION" -> AiCyanAccent
                                        "CONFLICTED_WAIT" -> SignalSellCrimson
                                        else -> SignalWarnAmber
                                    }
                                    Surface(
                                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                                        shape = MaterialTheme.shapes.small,
                                        border = BorderStroke(1.dp, verdictColor.copy(alpha = 0.45f)),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(12.dp),
                                            verticalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                StatusPill(
                                                    text = "${audit.structuralVerdict.replace('_', ' ')} • ${audit.confluenceScore}/100",
                                                    fg = verdictColor,
                                                    bg = verdictColor.copy(alpha = 0.14f)
                                                )
                                                Text(
                                                    "Gemini Multimodal Vision",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = AiCyanAccent
                                                )
                                            }
                                            Text(audit.summary, style = MaterialTheme.typography.bodyMedium)
                                            if (audit.triggerAndInvalidation.isNotBlank()) {
                                                Text(
                                                    "Execution Trigger: ${audit.triggerAndInvalidation}",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = AiCyanAccent
                                                )
                                            }
                                            if (audit.crossMarketContext.isNotBlank()) {
                                                Text(
                                                    "Cross-Market Context: ${audit.crossMarketContext}",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                    }
                                }
                                is DataUiState.Error -> {
                                    Surface(
                                        color = MaterialTheme.colorScheme.errorContainer,
                                        shape = MaterialTheme.shapes.small,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(
                                            text = aiAuditState.message,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = SignalSellCrimson,
                                            modifier = Modifier.padding(10.dp)
                                        )
                                    }
                                }
                                else -> Unit
                            }
                        }
                    }
                }
            }
        }

        // Filter Chips
        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterChip(
                        selected = familyFilter == null,
                        onClick = { familyFilter = null },
                        label = { Text("All Types (${snapshot.patterns.size})") }
                    )
                    PatternFamily.entries.forEach { fam ->
                        FilterChip(
                            selected = familyFilter == fam,
                            onClick = { familyFilter = if (familyFilter == fam) null else fam },
                            label = { Text(fam.label) }
                        )
                    }
                    FilterChip(
                        selected = confirmedOnly,
                        onClick = { confirmedOnly = !confirmedOnly },
                        label = { Text("Confirmed Only") }
                    )
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterChip(
                        selected = categoryFilter == null,
                        onClick = { categoryFilter = null },
                        label = { Text("All Markets") }
                    )
                    MarketCategory.entries.forEach { cat ->
                        FilterChip(
                            selected = categoryFilter == cat,
                            onClick = { categoryFilter = if (categoryFilter == cat) null else cat },
                            label = { Text(cat.label) }
                        )
                    }
                }
            }
        }

        if (filteredPatterns.isEmpty()) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(Icons.Default.Hub, null, tint = AiCyanAccent, modifier = Modifier.size(30.dp))
                        Text("No Active Patterns Match Filter", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Tap Rescan or switch filters to inspect live Harmonic, Elliott Wave, and Breakout formations across Forex, Crypto, and Stocks.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        } else {
            items(filteredPatterns, key = { it.id }) { pattern ->
                val isSelected = activeFocusPattern?.id == pattern.id
                val dirColor = if (pattern.isBullish) SignalBuyEmerald else SignalSellCrimson
                val famColor = when (pattern.family) {
                    PatternFamily.HARMONIC -> AiCyanAccent
                    PatternFamily.ELLIOTT_WAVE -> SignalWarnAmber
                    PatternFamily.BREAKOUT -> dirColor
                }
                Card(
                    onClick = { onSelectPattern(pattern) },
                    colors = CardDefaults.cardColors(
                        containerColor = if (isSelected) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surface
                    ),
                    border = BorderStroke(if (isSelected) 1.5.dp else 1.dp, if (isSelected) famColor else MaterialTheme.colorScheme.outline),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("pattern_card_${pattern.symbol}")
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                Icon(
                                    imageVector = if (pattern.isBullish) Icons.AutoMirrored.Filled.TrendingUp else Icons.AutoMirrored.Filled.TrendingDown,
                                    contentDescription = pattern.direction.name,
                                    tint = dirColor,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    "${pattern.symbol} • ${pattern.name}",
                                    style = MaterialTheme.typography.titleMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            StatusPill(
                                text = "${pattern.confidenceScore}%",
                                fg = dirColor,
                                bg = dirColor.copy(alpha = 0.14f)
                            )
                        }

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            StatusPill(pattern.family.badge, famColor, famColor.copy(alpha = 0.14f))
                            StatusPill(pattern.stage.label.uppercase(Locale.US), AiCyanAccent, AiCyanContainer)
                            StatusPill(pattern.category.label, MaterialTheme.colorScheme.onSurfaceVariant, MaterialTheme.colorScheme.surfaceContainerLow)
                            StatusPill(
                                String.format(Locale.US, "R:R 1:%.1f", pattern.riskRewardRatio),
                                SignalBuyEmerald,
                                SignalBuyEmerald.copy(alpha = 0.12f)
                            )
                        }

                        Text(
                            pattern.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        Text(
                            "Pivots: " + pattern.points.joinToString(" → ") { "${it.label}(${fmtChartPrice(it.price)})" },
                            style = MaterialTheme.typography.labelSmall,
                            color = AiCyanAccent
                        )

                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                pattern.ratiosSummary,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                TextButton(onClick = { onSelectPattern(pattern) }) {
                                    Icon(Icons.Default.Visibility, null, Modifier.size(15.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Inspect", style = MaterialTheme.typography.labelSmall)
                                }
                                TextButton(onClick = { onRunAiPatternAudit(pattern) }) {
                                    Icon(Icons.Default.Timeline, null, Modifier.size(15.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("AI Verify", style = MaterialTheme.typography.labelSmall, color = AiCyanAccent)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PatternMetricTile(label: String, value: String, color: Color) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = MaterialTheme.shapes.small,
        border = BorderStroke(1.dp, color.copy(alpha = 0.35f))
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.titleMedium, color = color, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun PatternLevelReadout(label: String, value: String, color: Color) {
    Column {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.labelMedium, color = color, fontWeight = FontWeight.SemiBold)
    }
}
