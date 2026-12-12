package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.automirrored.filled.TrendingDown
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.CandlestickChart
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.TrackChanges
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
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
import com.example.ai.AiStreamState
import com.example.model.MarketQuote
import com.example.model.SignalDirection
import com.example.model.SignalEvaluation
import com.example.model.SignalStatus
import com.example.model.TradingSignal
import com.example.ui.theme.AiCyanAccent
import com.example.ui.theme.AiCyanContainer
import com.example.ui.theme.SignalBuyContainer
import com.example.ui.theme.SignalBuyEmerald
import com.example.ui.theme.SignalSellContainer
import com.example.ui.theme.SignalSellCrimson
import com.example.ui.theme.SignalWarnAmber
import com.example.ui.theme.SignalWarnContainer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun TradingSignalCard(
    signal: TradingSignal,
    onViewAnalysis: () -> Unit,
    onViewChart: () -> Unit,
    onTrackResult: () -> Unit,
    onAddToWatchlist: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isBuy = signal.signalDirection == SignalDirection.BUY
    val accent = if (isBuy) SignalBuyEmerald else SignalSellCrimson
    val accentBg = if (isBuy) SignalBuyContainer else SignalSellContainer

    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("signal_card_${signal.symbol}"),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.4f))
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Surface(
                        color = accentBg,
                        shape = MaterialTheme.shapes.extraSmall
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = if (isBuy) Icons.AutoMirrored.Filled.TrendingUp else Icons.AutoMirrored.Filled.TrendingDown,
                                contentDescription = signal.direction,
                                tint = accent,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = "${signal.symbol} | ${signal.direction}",
                                style = MaterialTheme.typography.titleMedium,
                                color = accent
                            )
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = signal.timeframe,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (signal.demoData) {
                        Spacer(Modifier.width(6.dp))
                        StatusPill("DEMO", SignalWarnAmber, SignalWarnContainer)
                    }
                }
                val statusColor = when (signal.signalStatus) {
                    SignalStatus.TP1_HIT, SignalStatus.TP2_HIT, SignalStatus.TP3_HIT -> SignalBuyEmerald
                    SignalStatus.STOP_LOSS_HIT -> SignalSellCrimson
                    SignalStatus.EXPIRED, SignalStatus.CANCELLED -> SignalWarnAmber
                    SignalStatus.OPEN -> AiCyanAccent
                }
                StatusPill(
                    text = signal.signalStatus.label,
                    fg = statusColor,
                    bg = statusColor.copy(alpha = 0.14f)
                )
            }

            Spacer(Modifier.height(10.dp))

            // Price levels grid
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                PriceMetric("Entry", fmtChartPrice(signal.entryPrice), MaterialTheme.colorScheme.onSurface)
                PriceMetric("Stop Loss", fmtChartPrice(signal.stopLoss), SignalSellCrimson)
                PriceMetric("TP1 (1R)", fmtChartPrice(signal.takeProfit1), SignalBuyEmerald)
            }
            Spacer(Modifier.height(8.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                PriceMetric("TP2 (2R)", fmtChartPrice(signal.takeProfit2), SignalBuyEmerald)
                PriceMetric("TP3 (3R)", fmtChartPrice(signal.takeProfit3), SignalBuyEmerald)
                PriceMetric("Model Score", "${signal.confidenceScore}/100", AiCyanAccent)
            }

            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "R:R 1:1 / 1:2 / 1:3 • Trend: ${signal.trendDirection}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = signal.dataProvider,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (signal.unfinishedCandle) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "WARNING: Relies on unfinished live candle",
                    style = MaterialTheme.typography.labelSmall,
                    color = SignalWarnAmber
                )
            }

            Spacer(Modifier.height(8.dp))
            Text(
                text = signal.explanation,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(Modifier.height(10.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Spacer(Modifier.height(6.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                TextButton(
                    onClick = onViewAnalysis,
                    modifier = Modifier.testTag("view_analysis_button")
                ) {
                    Icon(Icons.Default.AutoAwesome, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Analysis", style = MaterialTheme.typography.labelLarge)
                }
                TextButton(
                    onClick = onViewChart,
                    modifier = Modifier.testTag("view_chart_button")
                ) {
                    Icon(Icons.Default.CandlestickChart, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Chart", style = MaterialTheme.typography.labelLarge)
                }
                TextButton(onClick = onTrackResult) {
                    Icon(Icons.Default.TrackChanges, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Track", style = MaterialTheme.typography.labelLarge)
                }
                IconButton(onClick = onAddToWatchlist) {
                    Icon(Icons.Default.BookmarkAdd, "Add to watchlist", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun PriceMetric(label: String, value: String, valueColor: Color) {
    Column {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.labelLarge, color = valueColor, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun StatusPill(text: String, fg: Color, bg: Color) {
    Box(
        modifier = Modifier
            .background(bg, MaterialTheme.shapes.extraSmall)
            .padding(horizontal = 8.dp, vertical = 3.dp)
    ) {
        Text(text = text, style = MaterialTheme.typography.labelSmall, color = fg, fontWeight = FontWeight.Bold)
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SignalAnalysisBottomSheet(
    signal: TradingSignal,
    quote: MarketQuote?,
    evaluation: SignalEvaluation?,
    aiStreamState: AiStreamState?,
    onRunAiDeepDive: () -> Unit,
    onAutoJournalSignal: (() -> Unit)? = null,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("${signal.symbol} • ${signal.direction}", style = MaterialTheme.typography.headlineMedium)
                    Text(
                        "ID: ${signal.signalCode} • ${signal.timeframe} • ${signal.qualityTier}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, "Close")
                }
            }

            Spacer(Modifier.height(10.dp))
            if (quote != null) {
                CandlestickTerminalChart(candles = quote.candles, evaluation = evaluation)
                Spacer(Modifier.height(10.dp))
            }

            Text("Supporting Indicators", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(6.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                signal.supportingIndicators.forEach { ind ->
                    AssistChip(onClick = {}, label = { Text(ind, style = MaterialTheme.typography.labelSmall) })
                }
            }

            Spacer(Modifier.height(12.dp))
            Text("Strategy Ensemble Consensus", style = MaterialTheme.typography.titleMedium)
            Text(
                "Agreed (${signal.strategiesAgreed.size}): ${signal.strategiesAgreed.joinToString(", ").ifBlank { "None" }}",
                style = MaterialTheme.typography.bodyMedium,
                color = SignalBuyEmerald
            )
            if (signal.strategiesConflicted.isNotEmpty()) {
                Text(
                    "Conflicted (${signal.strategiesConflicted.size}): ${signal.strategiesConflicted.joinToString(", ")}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = SignalWarnAmber
                )
            }

            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "Gemini AI Setup Analysis",
                    style = MaterialTheme.typography.titleMedium,
                    color = AiCyanAccent,
                    modifier = Modifier.weight(1f)
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (onAutoJournalSignal != null) {
                        OutlinedButton(
                            onClick = onAutoJournalSignal,
                            modifier = Modifier.testTag("sheet_auto_journal_button")
                        ) {
                            Icon(Icons.AutoMirrored.Filled.MenuBook, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Journal")
                        }
                    }
                    Button(
                        onClick = onRunAiDeepDive,
                        colors = ButtonDefaults.buttonColors(containerColor = AiCyanContainer, contentColor = AiCyanAccent)
                    ) {
                        Icon(Icons.Default.AutoAwesome, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Deep Dive")
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            val aiBody = when (aiStreamState) {
                is AiStreamState.Loading -> "Streaming Gemini institutional analysis..."
                is AiStreamState.Streaming -> aiStreamState.text
                is AiStreamState.Success -> aiStreamState.text
                is AiStreamState.Error -> "AI Error: ${aiStreamState.message}"
                null -> signal.aiInterpretation
            }
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                shape = MaterialTheme.shapes.small,
                border = BorderStroke(1.dp, AiCyanAccent.copy(alpha = 0.25f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = aiBody,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(12.dp)
                )
            }

            Spacer(Modifier.height(12.dp))
            Text("Immutable Audit Trail", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(4.dp))
            signal.auditTrail.forEach { entry ->
                Text("• $entry", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)
            Text(
                text = "Generated: ${sdf.format(Date(signal.generatedAtMillis))} | Validity: ${signal.validityMinutes}m",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp, bottom = 24.dp)
            )
        }
    }
}
