package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.example.data.market.MarketCatalog
import com.example.engine.ExecutionSnapshotGenerator
import com.example.engine.JournalAnalyticsReport
import com.example.engine.TradeJournalEngine
import com.example.model.EmotionState
import com.example.model.InstrumentConfig
import com.example.model.MarketCategory
import com.example.model.MarketQuote
import com.example.model.ScreenshotSource
import com.example.model.SignalDirection
import com.example.model.Timeframe
import com.example.model.TradeJournalEntry
import com.example.model.TradeOutcome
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

private enum class JournalFilter(val label: String) {
    ALL("All"),
    AUTO("Auto-Captured"),
    WINS("Wins"),
    LOSSES("Losses"),
    SCREENSHOTS("With Screenshot")
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TradeJournalScreen(
    entries: List<TradeJournalEntry>,
    analytics: JournalAnalyticsReport,
    instruments: List<InstrumentConfig>,
    quotes: Map<String, MarketQuote>,
    reviewingEntryId: String?,
    aiCohortReview: DataUiState<String>?,
    onSaveManualEntry: (TradeJournalEntry) -> Unit,
    onUpdatePsychology: (TradeJournalEntry, EmotionState, List<String>, String) -> Unit,
    onAttachScreenshotUri: (TradeJournalEntry, Uri) -> Unit,
    onAutoCaptureChart: (TradeJournalEntry) -> Unit,
    onRunAiEntryReview: (TradeJournalEntry) -> Unit,
    onRunAiCohortReview: () -> Unit,
    onDeleteEntry: (TradeJournalEntry) -> Unit
) {
    val context = LocalContext.current
    val availableInsts = remember(instruments) {
        instruments.ifEmpty { MarketCatalog.defaultInstruments("default") }
    }

    var filter by remember { mutableStateOf(JournalFilter.ALL) }
    var showComposer by remember { mutableStateOf(false) }

    // Manual composer state
    var compSymbol by remember { mutableStateOf("BTC/USD") }
    var compCategory by remember { mutableStateOf(MarketCategory.CRYPTO) }
    var compDirection by remember { mutableStateOf(SignalDirection.BUY) }
    var compTimeframe by remember { mutableStateOf(Timeframe.M30) }
    var compEntryStr by remember { mutableStateOf("95000.0") }
    var compExitStr by remember { mutableStateOf("97200.0") }
    var compSlStr by remember { mutableStateOf("94000.0") }
    var compTpStr by remember { mutableStateOf("97000.0") }
    var compOutcome by remember { mutableStateOf(TradeOutcome.WIN) }
    var compEmotion by remember { mutableStateOf(EmotionState.DISCIPLINED) }
    var compTags by remember { mutableStateOf(setOf("Plan Followed", "A+ Setup")) }
    var compNotes by remember { mutableStateOf("") }
    var compPickedScreenshotB64 by remember { mutableStateOf<String?>(null) }

    // Active entry awaiting Photo Picker attach or Psychology Edit modal
    var pendingPhotoTargetEntry by remember { mutableStateOf<TradeJournalEntry?>(null) }
    var editingPsychologyEntry by remember { mutableStateOf<TradeJournalEntry?>(null) }
    var zoomedScreenshotB64 by remember { mutableStateOf<String?>(null) }

    val composerPhotoPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            compPickedScreenshotB64 = ExecutionSnapshotGenerator.encodeUriToCompressedBase64(context, uri)
        }
    }

    val entryPhotoPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        val target = pendingPhotoTargetEntry
        if (uri != null && target != null) {
            onAttachScreenshotUri(target, uri)
        }
        pendingPhotoTargetEntry = null
    }

    val filteredEntries = remember(entries, filter) {
        when (filter) {
            JournalFilter.ALL -> entries
            JournalFilter.AUTO -> entries.filter { it.autoCaptured }
            JournalFilter.WINS -> entries.filter { it.tradeOutcome == TradeOutcome.WIN }
            JournalFilter.LOSSES -> entries.filter { it.tradeOutcome == TradeOutcome.LOSS }
            JournalFilter.SCREENSHOTS -> entries.filter { !it.screenshotBase64.isNullOrBlank() }
        }
    }

    val sdf = remember { SimpleDateFormat("MM/dd HH:mm", Locale.US) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("trade_journal_list"),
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
                        Icon(Icons.AutoMirrored.Filled.MenuBook, null, tint = AiCyanAccent, modifier = Modifier.size(22.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("AI Trade Journal", style = MaterialTheme.typography.headlineMedium)
                    }
                    Text(
                        "Auto execution screenshots, psychological tags & Gemini post-trade analytics",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Button(
                    onClick = {
                        val liveQ = quotes[compSymbol]
                        if (liveQ != null) {
                            compEntryStr = fmtChartPrice(liveQ.price)
                            compExitStr = fmtChartPrice(liveQ.price * 1.015)
                            compSlStr = fmtChartPrice(liveQ.price * 0.99)
                            compTpStr = fmtChartPrice(liveQ.price * 1.02)
                        }
                        showComposer = !showComposer
                    },
                    modifier = Modifier.testTag("toggle_journal_composer_button")
                ) {
                    Icon(if (showComposer) Icons.Default.Close else Icons.Default.Add, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(if (showComposer) "Close" else "Log Trade")
                }
            }
        }

        // Composer Card
        item {
            AnimatedVisibility(visible = showComposer) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, AiCyanAccent.copy(alpha = 0.55f)),
                    modifier = Modifier.testTag("journal_composer_card")
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Log Trade Execution & Psychology", style = MaterialTheme.typography.titleMedium, color = AiCyanAccent)

                        // Asset Selector
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            availableInsts.take(16).forEach { inst ->
                                FilterChip(
                                    selected = compSymbol == inst.symbol,
                                    onClick = {
                                        compSymbol = inst.symbol
                                        compCategory = inst.marketCategory
                                        quotes[inst.symbol]?.let { q ->
                                            compEntryStr = fmtChartPrice(q.price)
                                            compSlStr = fmtChartPrice(q.price * 0.99)
                                            compTpStr = fmtChartPrice(q.price * 1.02)
                                            compExitStr = fmtChartPrice(q.price * 1.015)
                                        }
                                    },
                                    label = { Text(inst.symbol, style = MaterialTheme.typography.labelSmall) }
                                )
                            }
                        }

                        // Direction & Outcome
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            SignalDirection.entries.forEach { dir ->
                                FilterChip(
                                    selected = compDirection == dir,
                                    onClick = { compDirection = dir },
                                    label = { Text(dir.label) }
                                )
                            }
                            TradeOutcome.entries.forEach { out ->
                                FilterChip(
                                    selected = compOutcome == out,
                                    onClick = { compOutcome = out },
                                    label = { Text(out.label) }
                                )
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = compEntryStr,
                                onValueChange = { compEntryStr = it },
                                label = { Text("Entry") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = compExitStr,
                                onValueChange = { compExitStr = it },
                                label = { Text("Exit") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = compSlStr,
                                onValueChange = { compSlStr = it },
                                label = { Text("Stop Loss") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = compTpStr,
                                onValueChange = { compTpStr = it },
                                label = { Text("Take Profit") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                        }

                        // Emotion State
                        Text("Psychological / Mindset State", style = MaterialTheme.typography.labelMedium, color = AiCyanAccent)
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            EmotionState.entries.forEach { em ->
                                FilterChip(
                                    selected = compEmotion == em,
                                    onClick = { compEmotion = em },
                                    label = { Text(em.label, style = MaterialTheme.typography.labelSmall) }
                                )
                            }
                        }

                        // Multi-select Psychological Tags
                        Text("Behavioral & Execution Tags", style = MaterialTheme.typography.labelMedium, color = AiCyanAccent)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            TradeJournalEngine.PSYCHOLOGY_TAG_CATALOG.forEach { def ->
                                val selected = def.tag in compTags
                                FilterChip(
                                    selected = selected,
                                    onClick = {
                                        compTags = if (selected) compTags - def.tag else (compTags + def.tag)
                                    },
                                    label = { Text(def.tag, style = MaterialTheme.typography.labelSmall) }
                                )
                            }
                        }

                        // Screenshot controls (Zero-permission Photo Picker + Auto Chart Capture)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = {
                                    val entryP = compEntryStr.toDoubleOrNull() ?: 100.0
                                    val exitP = compExitStr.toDoubleOrNull()
                                    val slP = compSlStr.toDoubleOrNull() ?: (entryP * 0.99)
                                    val tpP = compTpStr.toDoubleOrNull() ?: (entryP * 1.02)
                                    compPickedScreenshotB64 = ExecutionSnapshotGenerator.renderExecutionSnapshotBase64(
                                        symbol = compSymbol,
                                        direction = compDirection.name,
                                        timeframe = compTimeframe.code,
                                        entryPrice = entryP,
                                        exitPrice = exitP,
                                        stopLoss = slP,
                                        takeProfit = tpP,
                                        candles = quotes[compSymbol]?.candles.orEmpty(),
                                        outcomeLabel = compOutcome.label
                                    )
                                },
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Default.CameraAlt, null, Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Auto-Snap")
                            }
                            OutlinedButton(
                                onClick = {
                                    composerPhotoPicker.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                    )
                                },
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Default.AddPhotoAlternate, null, Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Upload Shot")
                            }
                        }

                        compPickedScreenshotB64?.let { b64 ->
                            val bmp = remember(b64) { ExecutionSnapshotGenerator.decodeBase64Bitmap(b64) }
                            if (bmp != null) {
                                Image(
                                    bitmap = bmp.asImageBitmap(),
                                    contentDescription = "Execution Screenshot Preview",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(140.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                )
                            }
                        }

                        OutlinedTextField(
                            value = compNotes,
                            onValueChange = { compNotes = it.take(1500) },
                            label = { Text("Execution & Reflection Notes") },
                            minLines = 2,
                            maxLines = 4,
                            modifier = Modifier.fillMaxWidth()
                        )

                        Button(
                            onClick = {
                                val entryP = (compEntryStr.toDoubleOrNull() ?: 100.0).coerceAtLeast(0.0001)
                                val slP = (compSlStr.toDoubleOrNull() ?: (entryP * 0.99)).coerceAtLeast(0.0001)
                                val tpP = (compTpStr.toDoubleOrNull() ?: (entryP * 1.02)).coerceAtLeast(0.0001)
                                val exitP = compExitStr.toDoubleOrNull()?.takeIf { it > 0.0 }
                                val riskDist = kotlin.math.abs(entryP - slP).coerceAtLeast(entryP * 0.0005)
                                val achievedR = if (exitP != null && compOutcome != TradeOutcome.OPEN) {
                                    val signedMove = if (compDirection == SignalDirection.BUY) exitP - entryP else entryP - exitP
                                    signedMove / riskDist
                                } else 0.0
                                val pnlPct = if (exitP != null && compOutcome != TradeOutcome.OPEN) {
                                    val signedMove = if (compDirection == SignalDirection.BUY) exitP - entryP else entryP - exitP
                                    (signedMove / entryP) * 100.0
                                } else 0.0
                                val tags = compTags.toList().take(10)
                                val hasShot = !compPickedScreenshotB64.isNullOrBlank()
                                val disc = TradeJournalEngine.computeDisciplineScore(
                                    outcome = compOutcome,
                                    emotion = compEmotion,
                                    tags = tags,
                                    hasScreenshot = hasShot,
                                    achievedR = achievedR
                                ).toLong()
                                onSaveManualEntry(
                                    TradeJournalEntry(
                                        symbol = compSymbol,
                                        category = compCategory.name,
                                        direction = compDirection.name,
                                        timeframe = compTimeframe.code,
                                        entryPrice = entryP,
                                        exitPrice = exitP,
                                        stopLoss = slP,
                                        takeProfit = tpP,
                                        outcome = compOutcome.name,
                                        realizedPnlPct = pnlPct,
                                        achievedR = achievedR,
                                        mfePct = maxOf(0.0, pnlPct),
                                        maePct = minOf(0.0, pnlPct),
                                        disciplineScore = disc,
                                        emotionState = compEmotion.name,
                                        psychologyTags = tags,
                                        notes = compNotes.trim(),
                                        screenshotBase64 = compPickedScreenshotB64,
                                        screenshotSource = if (hasShot) ScreenshotSource.PHOTO_PICKER.name else ScreenshotSource.NONE.name,
                                        autoCaptured = false,
                                        executedAtMillis = System.currentTimeMillis()
                                    )
                                )
                                compNotes = ""
                                compPickedScreenshotB64 = null
                                showComposer = false
                            },
                            modifier = Modifier.fillMaxWidth().testTag("save_journal_entry_button")
                        ) {
                            Icon(Icons.Default.Save, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Save Execution Entry")
                        }
                    }
                }
            }
        }

        // POST-TRADE PERFORMANCE & PSYCHOLOGY ANALYTICS CARD
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, AiCyanAccent.copy(alpha = 0.4f)),
                modifier = Modifier.testTag("journal_analytics_card")
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text("Post-Trade Performance & Psychology", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "${analytics.autoCapturedCount} auto-captured • ${analytics.manualCount} manual • ${String.format(Locale.US, "%.0f%%", analytics.screenshotCoveragePct)} w/ screenshots",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        StatusPill(
                            text = "DISC ${String.format(Locale.US, "%.0f", analytics.avgDisciplineScore)}/100",
                            fg = if (analytics.avgDisciplineScore >= 75) SignalBuyEmerald else SignalWarnAmber,
                            bg = (if (analytics.avgDisciplineScore >= 75) SignalBuyEmerald else SignalWarnAmber).copy(alpha = 0.14f)
                        )
                    }

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        JournalStatCell("Logged", "${analytics.totalEntries}")
                        JournalStatCell("Win Rate", String.format(Locale.US, "%.1f%%", analytics.winRatePct), SignalBuyEmerald)
                        JournalStatCell("Avg R", String.format(Locale.US, "%+.2fR", analytics.avgR), if (analytics.avgR >= 0) SignalBuyEmerald else SignalSellCrimson)
                        JournalStatCell("Expectancy", String.format(Locale.US, "%+.2fR", analytics.expectancyR), AiCyanAccent)
                    }

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        JournalStatCell("Calm/Disc WR", String.format(Locale.US, "%.0f%%", analytics.positiveMindsetWinRatePct), SignalBuyEmerald)
                        JournalStatCell("FOMO/Tilt WR", String.format(Locale.US, "%.0f%%", analytics.tiltedMindsetWinRatePct), SignalSellCrimson)
                        JournalStatCell("Profit Factor", String.format(Locale.US, "%.2f", analytics.profitFactor), AiCyanAccent)
                    }

                    analytics.bestMindset?.let { best ->
                        Text(
                            "Best Edge Mindset: ${best.label} (${String.format(Locale.US, "%.0f%%", best.winRatePct)} WR • ${String.format(Locale.US, "%+.2fR", best.avgR)} avg)",
                            style = MaterialTheme.typography.labelMedium,
                            color = SignalBuyEmerald
                        )
                    }
                    analytics.costliestMistakeTag?.let { leak ->
                        Text(
                            "Primary Leak Tag: ${leak.label} (${leak.tradesCount} trades • ${String.format(Locale.US, "%+.2fR", leak.avgR)} avg)",
                            style = MaterialTheme.typography.labelMedium,
                            color = SignalSellCrimson
                        )
                    }

                    if (analytics.equityRCurve.size >= 2) {
                        EquityCurveChart(
                            values = analytics.equityRCurve,
                            lineColor = if ((analytics.equityRCurve.lastOrNull() ?: 0.0) >= 0.0) SignalBuyEmerald else SignalSellCrimson,
                            title = "CUMULATIVE JOURNAL R-MULTIPLE CURVE"
                        )
                    }

                    if (analytics.byPsychologyTag.isNotEmpty()) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        Text("Tag Impact Breakdown", style = MaterialTheme.typography.titleSmall)
                        analytics.byPsychologyTag.take(5).forEach { metric ->
                            val barColor = if (metric.avgR >= 0.0) SignalBuyEmerald else SignalSellCrimson
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("${metric.label} (${metric.tradesCount})", style = MaterialTheme.typography.labelMedium)
                                    Text(
                                        "${String.format(Locale.US, "%.0f%%", metric.winRatePct)} WR • ${String.format(Locale.US, "%+.2fR", metric.avgR)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = barColor
                                    )
                                }
                                LinearProgressIndicator(
                                    progress = { (metric.winRatePct / 100.0).toFloat().coerceIn(0.05f, 1f) },
                                    color = barColor,
                                    trackColor = MaterialTheme.colorScheme.surfaceVariant,
                                    modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(4.dp))
                                )
                            }
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Psychology, null, tint = AiCyanAccent, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Gemini Behavioral Coach", style = MaterialTheme.typography.titleSmall, color = AiCyanAccent)
                        }
                        Button(
                            onClick = onRunAiCohortReview,
                            colors = ButtonDefaults.buttonColors(containerColor = AiCyanContainer, contentColor = AiCyanAccent),
                            modifier = Modifier.testTag("journal_ai_cohort_button")
                        ) {
                            Icon(Icons.Default.AutoAwesome, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("AI Audit")
                        }
                    }
                    when (aiCohortReview) {
                        is DataUiState.Loading -> Text("Gemini auditing journal mindset & tag expectancy...", style = MaterialTheme.typography.bodySmall)
                        is DataUiState.Success -> Text(aiCohortReview.data, style = MaterialTheme.typography.bodyMedium)
                        is DataUiState.Error -> Text(aiCohortReview.message, style = MaterialTheme.typography.bodySmall, color = SignalSellCrimson)
                        null -> Text(
                            "Tap AI Audit for a personalized behavioral breakdown across your execution screenshots, emotions, and outcomes.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        // Filter Chips
        item {
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                JournalFilter.entries.forEach { jf ->
                    FilterChip(
                        selected = filter == jf,
                        onClick = { filter = jf },
                        label = { Text(jf.label, style = MaterialTheme.typography.labelSmall) }
                    )
                }
            }
        }

        if (filteredEntries.isEmpty()) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Text(
                        "No trade journal entries match this filter yet. Resolved scanner trades are auto-recorded with execution screenshots, or tap Log Trade above.",
                        modifier = Modifier.padding(16.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            items(filteredEntries, key = { it.id.ifBlank { "${it.symbol}_${it.executedAtMillis}" } }) { entry ->
                val isWin = entry.tradeOutcome == TradeOutcome.WIN
                val isLoss = entry.tradeOutcome == TradeOutcome.LOSS
                val outcomeColor = when {
                    isWin -> SignalBuyEmerald
                    isLoss -> SignalSellCrimson
                    else -> AiCyanAccent
                }
                val shotBitmap = remember(entry.screenshotBase64) {
                    ExecutionSnapshotGenerator.decodeBase64Bitmap(entry.screenshotBase64)
                }
                val isReviewing = reviewingEntryId == entry.id

                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, outcomeColor.copy(alpha = 0.4f)),
                    modifier = Modifier.fillMaxWidth().testTag("journal_entry_card_${entry.symbol}")
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text("${entry.symbol} • ${entry.direction}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                    Text(entry.timeframe, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    if (entry.autoCaptured) {
                                        StatusPill("AUTO", AiCyanAccent, AiCyanContainer)
                                    }
                                }
                                Text(
                                    "${sdf.format(Date(entry.executedAtMillis))} • Discipline ${entry.disciplineScore}/100 • ${entry.emotion.label}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                if (entry.aiSetupGrade != "PENDING") {
                                    StatusPill(
                                        "GRADE ${entry.aiSetupGrade}",
                                        if (entry.aiSetupGrade.startsWith("A")) SignalBuyEmerald else SignalWarnAmber,
                                        AiCyanContainer
                                    )
                                }
                                StatusPill(
                                    "${entry.outcome} ${String.format(Locale.US, "%+.2fR", entry.achievedR)}",
                                    outcomeColor,
                                    outcomeColor.copy(alpha = 0.14f)
                                )
                            }
                        }

                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("In ${fmtChartPrice(entry.entryPrice)}", style = MaterialTheme.typography.labelSmall)
                            Text("Exit ${entry.exitPrice?.let { fmtChartPrice(it) } ?: "--"}", style = MaterialTheme.typography.labelSmall)
                            Text("SL ${fmtChartPrice(entry.stopLoss)}", style = MaterialTheme.typography.labelSmall, color = SignalSellCrimson)
                            Text("TP ${fmtChartPrice(entry.takeProfit)}", style = MaterialTheme.typography.labelSmall, color = SignalBuyEmerald)
                        }

                        // Execution Screenshot Preview
                        if (shotBitmap != null) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(150.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { zoomedScreenshotB64 = entry.screenshotBase64 }
                            ) {
                                Image(
                                    bitmap = shotBitmap.asImageBitmap(),
                                    contentDescription = "Trade execution screenshot for ${entry.symbol}",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.BottomEnd)
                                        .padding(6.dp)
                                        .background(Color.Black.copy(alpha = 0.65f), RoundedCornerShape(6.dp))
                                        .padding(horizontal = 8.dp, vertical = 3.dp)
                                ) {
                                    Text(
                                        "${entry.screenshotKind.label} • Tap to zoom",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = AiCyanAccent
                                    )
                                }
                            }
                        }

                        // Psychological Tags
                        if (entry.psychologyTags.isNotEmpty()) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                entry.psychologyTags.forEach { tag ->
                                    val isPositive = TradeJournalEngine.PSYCHOLOGY_TAG_CATALOG
                                        .firstOrNull { it.tag.equals(tag, ignoreCase = true) }?.positive ?: true
                                    val tagColor = if (isPositive) SignalBuyEmerald else SignalWarnAmber
                                    StatusPill(tag, tagColor, tagColor.copy(alpha = 0.14f))
                                }
                            }
                        }

                        if (entry.notes.isNotBlank()) {
                            Text(
                                entry.notes,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        // Gemini AI Critique Box
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, AiCyanAccent.copy(alpha = 0.25f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = entry.aiPostTradeCritique,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(10.dp)
                            )
                        }

                        // Action Row
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Button(
                                onClick = { onRunAiEntryReview(entry) },
                                enabled = !isReviewing,
                                colors = ButtonDefaults.buttonColors(containerColor = AiCyanContainer, contentColor = AiCyanAccent),
                                modifier = Modifier.testTag("ai_review_entry_button")
                            ) {
                                if (isReviewing) {
                                    CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp, color = AiCyanAccent)
                                    Spacer(Modifier.width(6.dp))
                                    Text("Reviewing...", style = MaterialTheme.typography.labelSmall)
                                } else {
                                    Icon(Icons.Default.AutoAwesome, null, Modifier.size(15.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("AI Screenshot Review", style = MaterialTheme.typography.labelSmall)
                                }
                            }
                            OutlinedButton(onClick = { onAutoCaptureChart(entry) }) {
                                Icon(Icons.Default.CameraAlt, null, Modifier.size(15.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Chart Snap", style = MaterialTheme.typography.labelSmall)
                            }
                            OutlinedButton(
                                onClick = {
                                    pendingPhotoTargetEntry = entry
                                    entryPhotoPicker.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                    )
                                }
                            ) {
                                Icon(Icons.Default.AddPhotoAlternate, null, Modifier.size(15.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Upload Shot", style = MaterialTheme.typography.labelSmall)
                            }
                            IconButton(onClick = { editingPsychologyEntry = entry }) {
                                Icon(Icons.Default.Edit, "Edit psychology tags", tint = AiCyanAccent)
                            }
                            IconButton(onClick = { onDeleteEntry(entry) }) {
                                Icon(Icons.Default.Delete, "Delete journal entry", tint = SignalSellCrimson)
                            }
                        }
                    }
                }
            }
        }
    }

    // Full-screen zoom modal for execution screenshot
    val zoomB64 = zoomedScreenshotB64
    if (zoomB64 != null) {
        val zoomBmp = remember(zoomB64) { ExecutionSnapshotGenerator.decodeBase64Bitmap(zoomB64) }
        if (zoomBmp != null) {
            Dialog(onDismissRequest = { zoomedScreenshotB64 = null }) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, AiCyanAccent)
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Image(
                            bitmap = zoomBmp.asImageBitmap(),
                            contentDescription = "Zoomed Execution Screenshot",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxWidth().height(260.dp)
                        )
                        TextButton(onClick = { zoomedScreenshotB64 = null }, modifier = Modifier.align(Alignment.End)) {
                            Text("Close")
                        }
                    }
                }
            }
        }
    }

    // Psychology Tag & Mindset Editor Dialog
    val editTarget = editingPsychologyEntry
    if (editTarget != null) {
        var modalEmotion by remember(editTarget.id) { mutableStateOf(editTarget.emotion) }
        var modalTags by remember(editTarget.id) { mutableStateOf(editTarget.psychologyTags.toSet()) }
        var modalNotes by remember(editTarget.id) { mutableStateOf(editTarget.notes) }
        var customTagText by remember { mutableStateOf("") }

        AlertDialog(
            onDismissRequest = { editingPsychologyEntry = null },
            title = { Text("Edit Mindset & Psychology (${editTarget.symbol})") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Emotion State", style = MaterialTheme.typography.labelMedium, color = AiCyanAccent)
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        EmotionState.entries.forEach { em ->
                            FilterChip(
                                selected = modalEmotion == em,
                                onClick = { modalEmotion = em },
                                label = { Text(em.label, style = MaterialTheme.typography.labelSmall) }
                            )
                        }
                    }
                    Text("Psychological Tags", style = MaterialTheme.typography.labelMedium, color = AiCyanAccent)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        TradeJournalEngine.PSYCHOLOGY_TAG_CATALOG.forEach { def ->
                            val sel = def.tag in modalTags
                            FilterChip(
                                selected = sel,
                                onClick = { modalTags = if (sel) modalTags - def.tag else modalTags + def.tag },
                                label = { Text(def.tag, style = MaterialTheme.typography.labelSmall) }
                            )
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedTextField(
                            value = customTagText,
                            onValueChange = { customTagText = it.take(28) },
                            label = { Text("Custom Tag") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedButton(
                            onClick = {
                                if (customTagText.isNotBlank()) {
                                    modalTags = modalTags + customTagText.trim()
                                    customTagText = ""
                                }
                            }
                        ) { Text("Add") }
                    }
                    OutlinedTextField(
                        value = modalNotes,
                        onValueChange = { modalNotes = it.take(1500) },
                        label = { Text("Post-Trade Reflection") },
                        minLines = 2,
                        maxLines = 4,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onUpdatePsychology(editTarget, modalEmotion, modalTags.toList(), modalNotes)
                        editingPsychologyEntry = null
                    }
                ) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { editingPsychologyEntry = null }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun JournalStatCell(label: String, value: String, color: Color = MaterialTheme.colorScheme.onSurface) {
    Column {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.titleMedium, color = color, fontWeight = FontWeight.Bold)
    }
}
