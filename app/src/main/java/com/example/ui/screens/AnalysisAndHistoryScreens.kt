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
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.ai.AiMarketBrief
import com.example.engine.FundamentalIntelligenceEngine
import com.example.model.EventRiskLevel
import com.example.model.FundamentalIntelligenceSnapshot
import com.example.model.NewsEventItem
import com.example.model.SignalEvaluation
import com.example.model.SignalStatus
import com.example.model.TradingSignal
import com.example.ui.components.StatusPill
import com.example.ui.components.fmtChartPrice
import com.example.ui.theme.AiCyanAccent
import com.example.ui.theme.AiCyanContainer
import com.example.ui.theme.SignalBuyContainer
import com.example.ui.theme.SignalBuyEmerald
import com.example.ui.theme.SignalSellContainer
import com.example.ui.theme.SignalSellCrimson
import com.example.ui.theme.SignalWarnAmber
import com.example.ui.theme.SignalWarnContainer
import com.example.engine.CorrelationEngine
import com.example.engine.CorrelationMatrixSnapshot
import com.example.engine.CorrelationPreset
import com.example.engine.GlobalSentimentSnapshot
import com.example.engine.MarketSentimentEngine
import com.example.ui.components.CorrelationMatrixWidget
import com.example.ui.components.FearGreedGaugeCard
import com.example.ui.viewmodel.DataUiState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AiMarketAnalysisScreen(
    selectedSymbol: String,
    evaluation: SignalEvaluation?,
    fundamentalSnapshot: FundamentalIntelligenceSnapshot,
    sentimentSnapshot: GlobalSentimentSnapshot = MarketSentimentEngine.compute(emptyMap(), emptyMap(), emptyList()),
    correlationSnapshot: CorrelationMatrixSnapshot = CorrelationEngine.computeMatrix(emptyMap()),
    correlationPreset: CorrelationPreset = CorrelationPreset.CROSS_ASSET,
    correlationLookback: Int = 60,
    isRefreshingCorrelation: Boolean = false,
    isParsingFeed: Boolean,
    feedParseStatus: String?,
    aiBriefState: DataUiState<AiMarketBrief>?,
    newsItems: List<NewsEventItem>,
    newsError: String?,
    onGenerateAiBrief: () -> Unit,
    onRefreshNews: () -> Unit,
    onFetchForexFactoryUrl: (String) -> Unit,
    onParseRawForexFactoryFeed: (String, String) -> Unit,
    onSelectCorrelationPreset: (CorrelationPreset) -> Unit = {},
    onSelectCorrelationLookback: (Int) -> Unit = {},
    onRefreshCorrelation: () -> Unit = {}
) {
    var newsFilter by remember { mutableStateOf("ALL") }
    var feedUrlInput by remember { mutableStateOf(FundamentalIntelligenceEngine.FOREX_FACTORY_HOME_URL) }
    var showRawFeedParser by remember { mutableStateOf(false) }
    var rawFeedInput by remember { mutableStateOf("") }
    val uriHandler = LocalUriHandler.current

    val filteredNews = remember(newsItems, newsFilter, selectedSymbol) {
        when (newsFilter) {
            "FOREX_FACTORY" -> newsItems.filter {
                it.source.contains("ForexFactory", ignoreCase = true) ||
                    it.sourceUrl.contains("forexfactory.com", ignoreCase = true)
            }
            "HIGH_IMPACT" -> newsItems.filter { it.riskLevel == EventRiskLevel.HIGH }
            "SELECTED_ASSET" -> newsItems.filter {
                it.relatedInstruments.contains(selectedSymbol) || it.relatedInstruments.contains("MACRO")
            }
            else -> newsItems
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            FearGreedGaugeCard(snapshot = sentimentSnapshot)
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

        // 1. FUNDAMENTAL INTELLIGENCE MODULE (FOREXFACTORY MACRO IMPACT ENGINE)
        item {
            val riskColor = if (fundamentalSnapshot.activeRiskWindow) SignalSellCrimson else SignalBuyEmerald
            val biasColor = when (fundamentalSnapshot.selectedSymbolBias) {
                "BULLISH" -> SignalBuyEmerald
                "BEARISH", "EVENT_CAUTION" -> SignalSellCrimson
                else -> SignalWarnAmber
            }
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, AiCyanAccent.copy(alpha = 0.45f)),
                modifier = Modifier.testTag("fundamental_intelligence_card")
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Default.Public, null, tint = AiCyanAccent, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(8.dp))
                            Column {
                                Text("Fundamental Intelligence", style = MaterialTheme.typography.titleLarge, color = AiCyanAccent)
                                Text(
                                    "ForexFactory Impact & Surprise Engine",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        OutlinedButton(
                            onClick = { uriHandler.openUri(FundamentalIntelligenceEngine.FOREX_FACTORY_HOME_URL) },
                            modifier = Modifier.testTag("open_forexfactory_button")
                        ) {
                            Icon(Icons.AutoMirrored.Filled.OpenInNew, "Open forexfactory.com", Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("forexfactory.com", style = MaterialTheme.typography.labelMedium)
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        StatusPill(
                            text = if (fundamentalSnapshot.activeRiskWindow) "HIGH EVENT RISK (±4H)" else "MACRO WINDOW CLEAR",
                            fg = riskColor,
                            bg = riskColor.copy(alpha = 0.14f)
                        )
                        StatusPill(
                            text = "$selectedSymbol: ${fundamentalSnapshot.selectedSymbolBias}",
                            fg = biasColor,
                            bg = biasColor.copy(alpha = 0.14f)
                        )
                    }

                    Text(
                        fundamentalSnapshot.activeWindowSummary,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (fundamentalSnapshot.activeRiskWindow) SignalSellCrimson else MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        fundamentalSnapshot.selectedSymbolRiskNote,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("FF Events: ${fundamentalSnapshot.forexFactoryCount}", style = MaterialTheme.typography.labelMedium)
                        Text("High: ${fundamentalSnapshot.highImpactCount}", style = MaterialTheme.typography.labelMedium, color = SignalSellCrimson)
                        Text("Med: ${fundamentalSnapshot.mediumImpactCount}", style = MaterialTheme.typography.labelMedium, color = SignalWarnAmber)
                    }

                    if (fundamentalSnapshot.feedFormatsDetected.isNotEmpty()) {
                        Text(
                            "Parsed Formats: ${fundamentalSnapshot.feedFormatsDetected.joinToString(", ")}",
                            style = MaterialTheme.typography.labelSmall,
                            color = AiCyanAccent
                        )
                    }

                    if (fundamentalSnapshot.currencyImpacts.isNotEmpty()) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        Text("Currency Macro Exposure", style = MaterialTheme.typography.titleSmall)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            fundamentalSnapshot.currencyImpacts.forEach { ci ->
                                val col = when (ci.netBias) {
                                    "BULLISH" -> SignalBuyEmerald
                                    "BEARISH" -> SignalSellCrimson
                                    "MIXED" -> SignalWarnAmber
                                    else -> AiCyanAccent
                                }
                                Surface(
                                    color = col.copy(alpha = 0.10f),
                                    shape = MaterialTheme.shapes.small,
                                    border = BorderStroke(1.dp, col.copy(alpha = 0.35f))
                                ) {
                                    Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
                                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                            Text(ci.currency, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                            Text(ci.netBias, style = MaterialTheme.typography.labelSmall, color = col, fontWeight = FontWeight.SemiBold)
                                        }
                                        Text(
                                            "High ${ci.highCount} • Med ${ci.mediumCount} • Surp ${ci.surpriseEvents}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // 2. DIRECT FOREXFACTORY.COM FEED PARSER CARD
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                modifier = Modifier.testTag("forexfactory_parser_card")
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Language, null, tint = AiCyanAccent, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Direct ForexFactory Feed Parser", style = MaterialTheme.typography.titleMedium)
                        }
                        TextButton(onClick = { showRawFeedParser = !showRawFeedParser }) {
                            Icon(Icons.Default.Code, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(if (showRawFeedParser) "Hide Raw" else "Paste Raw Feed")
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(
                            "Home" to FundamentalIntelligenceEngine.FOREX_FACTORY_HOME_URL,
                            "Calendar XML" to FundamentalIntelligenceEngine.FOREX_FACTORY_CALENDAR_XML_URL,
                            "RSS Feed" to FundamentalIntelligenceEngine.FOREX_FACTORY_RSS_URL,
                            "Calendar Page" to "https://www.forexfactory.com/calendar"
                        ).forEach { (label, presetUrl) ->
                            FilterChip(
                                selected = feedUrlInput == presetUrl,
                                onClick = { feedUrlInput = presetUrl },
                                label = { Text(label, style = MaterialTheme.typography.labelSmall) }
                            )
                        }
                    }

                    OutlinedTextField(
                        value = feedUrlInput,
                        onValueChange = { feedUrlInput = it },
                        label = { Text("ForexFactory Feed URL") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("forexfactory_url_input")
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Button(
                            onClick = { onFetchForexFactoryUrl(feedUrlInput) },
                            enabled = !isParsingFeed,
                            colors = ButtonDefaults.buttonColors(containerColor = AiCyanContainer, contentColor = AiCyanAccent),
                            modifier = Modifier.testTag("parse_forexfactory_url_button")
                        ) {
                            if (isParsingFeed) {
                                CircularProgressIndicator(Modifier.size(16.dp), color = AiCyanAccent, strokeWidth = 2.dp)
                                Spacer(Modifier.width(6.dp))
                                Text("Parsing...")
                            } else {
                                Text("Fetch & Parse Feed")
                            }
                        }
                        OutlinedButton(onClick = onRefreshNews) {
                            Icon(Icons.Default.Refresh, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Sync All")
                        }
                    }

                    AnimatedVisibility(visible = showRawFeedParser) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = rawFeedInput,
                                onValueChange = { rawFeedInput = it },
                                label = { Text("Paste XML (<weeklyevents>), RSS (<rss>), JSON, or HTML") },
                                minLines = 3,
                                maxLines = 6,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("forexfactory_raw_input")
                            )
                            OutlinedButton(
                                onClick = { onParseRawForexFactoryFeed(rawFeedInput, feedUrlInput) },
                                enabled = rawFeedInput.isNotBlank(),
                                modifier = Modifier.testTag("parse_forexfactory_raw_button")
                            ) {
                                Text("Parse Pasted ForexFactory Feed")
                            }
                        }
                    }

                    if (feedParseStatus != null) {
                        Text(
                            feedParseStatus,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (feedParseStatus.startsWith("Parsed")) SignalBuyEmerald else SignalWarnAmber
                        )
                    }
                }
            }
        }

        // 3. AI REGIME BRIEF
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, AiCyanAccent.copy(alpha = 0.4f))
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("AI Macro & Regime Brief", style = MaterialTheme.typography.titleLarge, color = AiCyanAccent)
                        Button(
                            onClick = onGenerateAiBrief,
                            colors = ButtonDefaults.buttonColors(containerColor = AiCyanContainer, contentColor = AiCyanAccent),
                            modifier = Modifier.testTag("generate_ai_brief_button")
                        ) {
                            Icon(Icons.Default.AutoAwesome, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Analyze")
                        }
                    }

                    when (aiBriefState) {
                        is DataUiState.Loading -> {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                CircularProgressIndicator(Modifier.size(18.dp), color = AiCyanAccent, strokeWidth = 2.dp)
                                Spacer(Modifier.width(8.dp))
                                Text("Gemini interpreting market & ForexFactory telemetry...", style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                        is DataUiState.Success -> {
                            val b = aiBriefState.data
                            StatusPill(b.dominantBias, AiCyanAccent, AiCyanContainer)
                            Text(b.regimeSummary, style = MaterialTheme.typography.bodyLarge)
                            Text("Key Risk Factors:", style = MaterialTheme.typography.titleMedium)
                            b.keyRiskFactors.forEach { rf ->
                                Text("• $rf", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Text("Posture: ${b.actionableGuidance}", style = MaterialTheme.typography.bodyMedium, color = SignalBuyEmerald)
                        }
                        is DataUiState.Error -> {
                            Text(aiBriefState.message, style = MaterialTheme.typography.bodyMedium, color = SignalSellCrimson)
                        }
                        null -> {
                            Text(
                                "Tap Analyze to synthesize live indicators and parsed ForexFactory macro events via Gemini AI.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }

        // 4. MULTI-TIMEFRAME & 8-STRATEGY MATRIX FOR SELECTED SYMBOL
        if (evaluation != null) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("$selectedSymbol • Multi-Timeframe Matrix", style = MaterialTheme.typography.titleMedium)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            evaluation.timeframeAlignment.forEach { (tf, dir) ->
                                val col = when (dir) {
                                    "BULLISH" -> SignalBuyEmerald
                                    "BEARISH" -> SignalSellCrimson
                                    else -> SignalWarnAmber
                                }
                                StatusPill("$tf: $dir", col, col.copy(alpha = 0.14f))
                            }
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        Text("8-Strategy Ensemble Votes", style = MaterialTheme.typography.titleMedium)
                        evaluation.strategyVotes.forEach { v ->
                            val col = when (v.direction) {
                                "BUY" -> SignalBuyEmerald
                                "SELL" -> SignalSellCrimson
                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(v.strategyName, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                    Text(v.rationale, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Text(v.direction, style = MaterialTheme.typography.labelMedium, color = col, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }

        // 5. PARSED NEWS & ECONOMIC IMPACT FEED
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Parsed Event & News Impact Feed", style = MaterialTheme.typography.titleLarge)
                        Text(
                            "Source: ${fundamentalSnapshot.lastParsedSource}",
                            style = MaterialTheme.typography.labelSmall,
                            color = AiCyanAccent,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(onClick = onRefreshNews) {
                        Icon(Icons.Default.Refresh, "Refresh news")
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterChip(
                        selected = newsFilter == "ALL",
                        onClick = { newsFilter = "ALL" },
                        label = { Text("All (${newsItems.size})", style = MaterialTheme.typography.labelMedium) }
                    )
                    FilterChip(
                        selected = newsFilter == "FOREX_FACTORY",
                        onClick = { newsFilter = "FOREX_FACTORY" },
                        label = { Text("ForexFactory (${fundamentalSnapshot.forexFactoryCount})", style = MaterialTheme.typography.labelMedium) }
                    )
                    FilterChip(
                        selected = newsFilter == "HIGH_IMPACT",
                        onClick = { newsFilter = "HIGH_IMPACT" },
                        label = { Text("High Impact (${fundamentalSnapshot.highImpactCount})", style = MaterialTheme.typography.labelMedium) }
                    )
                    FilterChip(
                        selected = newsFilter == "SELECTED_ASSET",
                        onClick = { newsFilter = "SELECTED_ASSET" },
                        label = { Text(selectedSymbol, style = MaterialTheme.typography.labelMedium) }
                    )
                }
            }
        }

        if (newsError != null) {
            item {
                Text(newsError, color = SignalSellCrimson, style = MaterialTheme.typography.bodyMedium)
            }
        }

        items(filteredNews, key = { it.id }) { news ->
            val riskColor = when (news.riskLevel) {
                EventRiskLevel.HIGH -> SignalSellCrimson
                EventRiskLevel.MEDIUM -> SignalWarnAmber
                EventRiskLevel.LOW -> SignalBuyEmerald
            }
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            StatusPill(news.riskLevel.label, riskColor, riskColor.copy(alpha = 0.14f))
                            if (news.country.isNotBlank()) {
                                StatusPill(news.country, AiCyanAccent, AiCyanContainer)
                            }
                            if (news.feedFormat.isNotBlank()) {
                                StatusPill(news.feedFormat, MaterialTheme.colorScheme.onSurfaceVariant, MaterialTheme.colorScheme.surfaceVariant)
                            }
                        }
                        val badgeText = if (news.verifiedSource) "VERIFIED: ${news.source}" else news.source
                        Text(badgeText, style = MaterialTheme.typography.labelSmall, color = AiCyanAccent)
                    }
                    Text(news.headline, style = MaterialTheme.typography.titleMedium)
                    if (news.actual.isNotBlank() || news.forecast.isNotBlank() || news.previous.isNotBlank()) {
                        val metricsText = buildList {
                            if (news.actual.isNotBlank()) add("Actual: ${news.actual}")
                            if (news.forecast.isNotBlank()) add("Forecast: ${news.forecast}")
                            if (news.previous.isNotBlank()) add("Prev: ${news.previous}")
                        }.joinToString(" • ")
                        Text(
                            metricsText,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (news.actual.isNotBlank()) SignalBuyEmerald else SignalWarnAmber
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            "Assets: ${news.relatedInstruments.joinToString(", ")}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "Impact: ${news.impactBias}",
                            style = MaterialTheme.typography.labelSmall,
                            color = when (news.impactBias) {
                                "BULLISH" -> SignalBuyEmerald
                                "BEARISH" -> SignalSellCrimson
                                else -> SignalWarnAmber
                            }
                        )
                    }
                    Text(
                        news.aiInterpretation,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (news.sourceUrl.isNotBlank()) {
                        TextButton(
                            onClick = { uriHandler.openUri(news.sourceUrl) },
                            contentPadding = PaddingValues(horizontal = 0.dp, vertical = 2.dp)
                        ) {
                            Icon(Icons.AutoMirrored.Filled.OpenInNew, null, Modifier.size(14.dp), tint = AiCyanAccent)
                            Spacer(Modifier.width(4.dp))
                            Text(news.sourceUrl, style = MaterialTheme.typography.labelSmall, color = AiCyanAccent, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SignalHistoryScreen(
    signals: List<TradingSignal>,
    onOpenSignalDetail: (TradingSignal) -> Unit
) {
    var query by remember { mutableStateOf("") }
    var statusFilter by remember { mutableStateOf<SignalStatus?>(null) }
    val filtered = signals.filter { sig ->
        val matchesQuery = query.isBlank() ||
            sig.symbol.contains(query, ignoreCase = true) ||
            sig.signalCode.contains(query, ignoreCase = true)
        val matchesStatus = statusFilter == null || sig.signalStatus == statusFilter
        matchesQuery && matchesStatus
    }
    val sdf = remember { SimpleDateFormat("MM/dd HH:mm", Locale.US) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Text("Immutable Signal History (${filtered.size})", style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                leadingIcon = { Icon(Icons.Default.Search, null) },
                placeholder = { Text("Search symbol or signal ID") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(selected = statusFilter == null, onClick = { statusFilter = null }, label = { Text("All") })
                FilterChip(selected = statusFilter == SignalStatus.OPEN, onClick = { statusFilter = SignalStatus.OPEN }, label = { Text("Open") })
                FilterChip(selected = statusFilter == SignalStatus.TP2_HIT, onClick = { statusFilter = SignalStatus.TP2_HIT }, label = { Text("TP2") })
                FilterChip(selected = statusFilter == SignalStatus.STOP_LOSS_HIT, onClick = { statusFilter = SignalStatus.STOP_LOSS_HIT }, label = { Text("SL") })
            }
        }

        items(filtered, key = { it.id.ifBlank { it.signalCode } }) { sig ->
            Card(
                onClick = { onOpenSignalDetail(sig) },
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("${sig.symbol} • ${sig.direction} (${sig.timeframe})", style = MaterialTheme.typography.titleMedium)
                        Text(sig.signalStatus.label, style = MaterialTheme.typography.labelMedium, color = AiCyanAccent)
                    }
                    Text(
                        "ID: ${sig.signalCode} • ${sdf.format(Date(sig.generatedAtMillis))}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        "Entry ${fmtChartPrice(sig.entryPrice)} | SL ${fmtChartPrice(sig.stopLoss)} | TP2 ${fmtChartPrice(sig.takeProfit2)} | Conf ${sig.confidenceScore}/100",
                        style = MaterialTheme.typography.labelMedium
                    )
                }
            }
        }
    }
}

@Composable
fun SignalResultsScreen(
    signals: List<TradingSignal>,
    isScanning: Boolean,
    onRefreshOutcomes: () -> Unit,
    onOpenSignalDetail: (TradingSignal) -> Unit,
    onAutoJournalSignal: (TradingSignal) -> Unit = {}
) {
    val resolvedOrTracking = signals.sortedByDescending { it.generatedAtMillis }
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
                    Text("Automatic Outcome Ledger", style = MaterialTheme.typography.headlineMedium)
                    Text("Conservative intra-candle SL-first verification", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                OutlinedButton(onClick = onRefreshOutcomes, enabled = !isScanning) {
                    Icon(Icons.Default.Refresh, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Verify")
                }
            }
        }

        items(resolvedOrTracking, key = { it.id.ifBlank { it.signalCode } }) { sig ->
            val pnlColor = when {
                sig.realizedPnlPct > 0 -> SignalBuyEmerald
                sig.realizedPnlPct < 0 -> SignalSellCrimson
                else -> MaterialTheme.colorScheme.onSurfaceVariant
            }
            Card(
                onClick = { onOpenSignalDetail(sig) },
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("${sig.symbol} | ${sig.direction}", style = MaterialTheme.typography.titleMedium)
                        StatusPill(
                            sig.signalStatus.label,
                            pnlColor,
                            pnlColor.copy(alpha = 0.14f)
                        )
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Entry: ${fmtChartPrice(sig.entryPrice)}", style = MaterialTheme.typography.labelMedium)
                        Text("Exit: ${sig.exitPrice?.let { fmtChartPrice(it) } ?: "--"}", style = MaterialTheme.typography.labelMedium)
                        Text(
                            "P&L: ${String.format(Locale.US, "%+.2f%%", sig.realizedPnlPct)}",
                            style = MaterialTheme.typography.labelMedium,
                            color = pnlColor,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("MFE: +${String.format(Locale.US, "%.2f", sig.mfePct)}%", style = MaterialTheme.typography.labelSmall, color = SignalBuyEmerald)
                        Text("MAE: ${String.format(Locale.US, "%.2f", sig.maePct)}%", style = MaterialTheme.typography.labelSmall, color = SignalSellCrimson)
                        Text("Achieved R: ${String.format(Locale.US, "%+.2fR", sig.achievedRiskReward)}", style = MaterialTheme.typography.labelSmall, color = AiCyanAccent)
                    }
                    val timing = sig.timeToTargetMinutes?.let { "Time to TP: ${it}m" }
                        ?: sig.timeToStopMinutes?.let { "Time to SL: ${it}m" }
                        ?: "Active tracking"
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(timing, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        TextButton(
                            onClick = { onAutoJournalSignal(sig) },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                        ) {
                            Text("Auto-Journal", style = MaterialTheme.typography.labelSmall, color = AiCyanAccent)
                        }
                    }
                }
            }
        }
    }
}
