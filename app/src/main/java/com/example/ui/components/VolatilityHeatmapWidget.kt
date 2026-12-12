package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CandlestickChart
import androidx.compose.material.icons.filled.Compress
import androidx.compose.material.icons.filled.Whatshot
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.engine.AssetVolatilityTile
import com.example.engine.VolatilityHeatmapSnapshot
import com.example.engine.VolatilityRegime
import com.example.model.MarketCategory
import com.example.ui.theme.AiCyanAccent
import com.example.ui.theme.SignalBuyEmerald
import com.example.ui.theme.SignalSellCrimson
import com.example.ui.theme.SignalWarnAmber
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

private val ContractionCoolBlue = Color(0xFF2979FF)

private enum class VolatilityFilterMode(val label: String) {
    ALL("All"),
    EXPANDING("Expanding"),
    CONTRACTING("Squeeze / Quiet"),
    SPIKES("Alert Spikes")
}

private enum class VolatilitySortMode(val label: String) {
    ATR_EXPANSION("Sort: ATR Ratio"),
    SQUEEZE_FIRST("Sort: Squeeze"),
    PERCENTILE("Sort: Percentile")
}

@Composable
fun VolatilityHeatmapWidget(
    snapshot: VolatilityHeatmapSnapshot,
    onSelectSymbol: (String) -> Unit,
    onTriggerScan: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    var selectedCategory by remember { mutableStateOf<MarketCategory?>(null) }
    var filterMode by remember { mutableStateOf(VolatilityFilterMode.ALL) }
    var sortMode by remember { mutableStateOf(VolatilitySortMode.ATR_EXPANSION) }

    val visibleTiles = remember(snapshot.tiles, selectedCategory, filterMode, sortMode) {
        snapshot.tiles
            .filter { tile ->
                val matchesCat = selectedCategory == null || tile.category == selectedCategory
                val matchesRegime = when (filterMode) {
                    VolatilityFilterMode.ALL -> true
                    VolatilityFilterMode.EXPANDING -> tile.regime.isExpanding
                    VolatilityFilterMode.CONTRACTING -> tile.regime.isContracting || tile.isSqueeze
                    VolatilityFilterMode.SPIKES -> tile.isAlertSpike
                }
                matchesCat && matchesRegime
            }
            .let { list ->
                when (sortMode) {
                    VolatilitySortMode.ATR_EXPANSION -> list.sortedByDescending { it.atrExpansionRatio }
                    VolatilitySortMode.SQUEEZE_FIRST -> list.sortedBy { min(it.atrExpansionRatio, it.bbWidthExpansionRatio) }
                    VolatilitySortMode.PERCENTILE -> list.sortedByDescending { it.volatilityPercentile }
                }
            }
    }

    var selectedSymbol by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(visibleTiles) {
        if (visibleTiles.isNotEmpty() && visibleTiles.none { it.symbol == selectedSymbol }) {
            selectedSymbol = visibleTiles.first().symbol
        } else if (visibleTiles.isEmpty()) {
            selectedSymbol = null
        }
    }
    val inspectedTile = visibleTiles.firstOrNull { it.symbol == selectedSymbol }

    val headerAccent = when {
        snapshot.spikeCount > 0 -> SignalSellCrimson
        snapshot.expandingCount > snapshot.contractingCount -> SignalWarnAmber
        snapshot.squeezeCount > 0 -> ContractionCoolBlue
        else -> AiCyanAccent
    }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("volatility_heatmap_card"),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, headerAccent.copy(alpha = 0.4f))
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // HEADER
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
                        imageVector = Icons.Default.Whatshot,
                        contentDescription = "Intraday Volatility Heatmap",
                        tint = headerAccent,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Column {
                        Text(
                            text = "Multi-Market Volatility Heatmap",
                            style = MaterialTheme.typography.titleLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "ATR(14) & BB Expansion vs Compression • Alert ≥ ${String.format(Locale.US, "%.2fx", snapshot.atrAlertThreshold)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                val statusLabel = when {
                    !snapshot.hasLiveData -> "AWAITING"
                    snapshot.spikeCount > 0 -> "${snapshot.spikeCount} SPIKE"
                    snapshot.squeezeCount > 0 -> "${snapshot.squeezeCount} SQUEEZE"
                    else -> String.format(Locale.US, "AVG %.2fx", snapshot.avgAtrExpansion)
                }
                StatusPill(
                    text = statusLabel,
                    fg = headerAccent,
                    bg = headerAccent.copy(alpha = 0.14f)
                )
            }

            // 3-MARKET CATEGORY COMPARISON STRIP
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CategoryVolPill(
                    title = "All Markets",
                    avgRatio = snapshot.avgAtrExpansion,
                    count = snapshot.tiles.size,
                    badge = "${snapshot.expandingCount}↑ ${snapshot.contractingCount}↓",
                    selected = selectedCategory == null,
                    accent = AiCyanAccent,
                    onClick = { selectedCategory = null },
                    modifier = Modifier.testTag("vol_cat_all")
                )
                MarketCategory.entries.forEach { cat ->
                    val sum = snapshot.byCategory[cat]
                    val avg = sum?.avgAtrExpansion ?: 1.0
                    val catAccent = volatilityColorFor(avg, isSqueeze = (sum?.squeezeCount ?: 0) > 0 && avg < 0.85, threshold = snapshot.atrAlertThreshold)
                    CategoryVolPill(
                        title = cat.label,
                        avgRatio = avg,
                        count = sum?.instrumentCount ?: 0,
                        badge = "${sum?.expandingCount ?: 0}↑ ${sum?.squeezeCount ?: 0}SQ",
                        selected = selectedCategory == cat,
                        accent = catAccent,
                        onClick = { selectedCategory = if (selectedCategory == cat) null else cat },
                        modifier = Modifier.testTag("vol_cat_${cat.name.lowercase()}")
                    )
                }
            }

            // REGIME FILTER + SORT ROW
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                VolatilityFilterMode.entries.forEach { mode ->
                    FilterChip(
                        selected = filterMode == mode,
                        onClick = { filterMode = mode },
                        label = { Text(mode.label, style = MaterialTheme.typography.labelSmall) },
                        modifier = Modifier.testTag("vol_filter_${mode.name.lowercase()}")
                    )
                }
                FilterChip(
                    selected = true,
                    onClick = {
                        val all = VolatilitySortMode.entries
                        sortMode = all[(sortMode.ordinal + 1) % all.size]
                    },
                    label = { Text(sortMode.label, style = MaterialTheme.typography.labelSmall) },
                    modifier = Modifier.testTag("vol_sort_toggle")
                )
            }

            // EMPTY STATE OR TILE GRID
            if (!snapshot.hasLiveData) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                    shape = MaterialTheme.shapes.medium,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Default.Bolt, null, tint = AiCyanAccent, modifier = Modifier.size(28.dp))
                        Text("No Volatility Series Loaded", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Run a market scan to map intraday ATR expansion and Bollinger squeeze contraction across Forex, Crypto, and Stocks.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                        Button(
                            onClick = onTriggerScan,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = SignalBuyEmerald,
                                contentColor = Color(0xFF002412)
                            ),
                            modifier = Modifier.testTag("vol_empty_scan_button")
                        ) {
                            Text("Scan Markets")
                        }
                    }
                }
            } else if (visibleTiles.isEmpty()) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "No instruments match the ${filterMode.label} filter in ${selectedCategory?.label ?: "All Markets"}.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(14.dp)
                    )
                }
            } else {
                // RESPONSIVE MULTI-COLUMN HEATMAP GRID
                BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                    val columns = when {
                        maxWidth >= 760.dp -> 5
                        maxWidth >= 480.dp -> 4
                        else -> 3
                    }
                    val displayList = visibleTiles.take(15)
                    val rows = displayList.chunked(columns)

                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        rows.forEach { rowTiles ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                rowTiles.forEach { tile ->
                                    VolatilityHeatmapTile(
                                        tile = tile,
                                        atrThreshold = snapshot.atrAlertThreshold,
                                        isSelected = tile.symbol == selectedSymbol,
                                        onClick = { selectedSymbol = tile.symbol },
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("vol_tile_${tile.symbol}")
                                    )
                                }
                                repeat(columns - rowTiles.size) {
                                    Spacer(modifier = Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }

                // HEAT SCALE LEGEND
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("0.5x Squeeze", style = MaterialTheme.typography.labelSmall, color = ContractionCoolBlue)
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(6.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(
                                Brush.horizontalGradient(
                                    colors = listOf(
                                        ContractionCoolBlue,
                                        MaterialTheme.colorScheme.surfaceVariant,
                                        SignalWarnAmber,
                                        SignalSellCrimson
                                    )
                                )
                            )
                    )
                    Text("1.8x+ Spike", style = MaterialTheme.typography.labelSmall, color = SignalSellCrimson)
                }

                // SELECTED TILE INSPECTOR + SPARKLINE
                AnimatedVisibility(visible = inspectedTile != null) {
                    inspectedTile?.let { tile ->
                        VolatilityTileInspector(
                            tile = tile,
                            atrThreshold = snapshot.atrAlertThreshold,
                            onSelectSymbol = onSelectSymbol
                        )
                    }
                }

                // EXTREMES FOOTER (HOTTEST EXPANSION vs TIGHTEST SQUEEZE)
                if (snapshot.hottestAsset != null || snapshot.tightestSqueezeAsset != null) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        snapshot.hottestAsset?.let { hot ->
                            ExtremeSummaryChip(
                                title = "Peak Expansion",
                                symbol = hot.symbol,
                                metric = String.format(Locale.US, "%.2fx ATR", hot.atrExpansionRatio),
                                icon = Icons.Default.Whatshot,
                                accent = if (hot.isAlertSpike) SignalSellCrimson else SignalWarnAmber,
                                onClick = { selectedSymbol = hot.symbol },
                                modifier = Modifier.weight(1f)
                            )
                        }
                        snapshot.tightestSqueezeAsset?.let { sq ->
                            ExtremeSummaryChip(
                                title = "Tightest Squeeze",
                                symbol = sq.symbol,
                                metric = String.format(Locale.US, "%.2fx BB", sq.bbWidthExpansionRatio),
                                icon = Icons.Default.Compress,
                                accent = ContractionCoolBlue,
                                onClick = { selectedSymbol = sq.symbol },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CategoryVolPill(
    title: String,
    avgRatio: Double,
    count: Int,
    badge: String,
    selected: Boolean,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        modifier = modifier.minimumInteractiveComponentSize(),
        shape = MaterialTheme.shapes.small,
        color = if (selected) accent.copy(alpha = 0.16f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
        border = BorderStroke(
            width = if (selected) 1.5.dp else 1.dp,
            color = if (selected) accent else MaterialTheme.colorScheme.outlineVariant
        )
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = "$title ($count)",
                style = MaterialTheme.typography.labelSmall,
                color = if (selected) accent else MaterialTheme.colorScheme.onSurfaceVariant,
                fontWeight = FontWeight.SemiBold
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = if (count > 0) String.format(Locale.US, "%.2fx", avgRatio) else "--",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = accent
                )
                Text(
                    text = badge,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun VolatilityHeatmapTile(
    tile: AssetVolatilityTile,
    atrThreshold: Double,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val neutralSurface = MaterialTheme.colorScheme.surfaceVariant
    val heatAccent = volatilityColorFor(tile.atrExpansionRatio, tile.isSqueeze, atrThreshold)
    val intensity = when {
        tile.atrExpansionRatio >= 1.0 ->
            ((tile.atrExpansionRatio - 1.0) / max(0.8, atrThreshold - 0.85)).toFloat().coerceIn(0.15f, 0.90f)
        else ->
            ((1.0 - tile.atrExpansionRatio) / 0.45).toFloat().coerceIn(0.15f, 0.85f)
    }
    val targetBg = if (tile.regime == VolatilityRegime.NORMAL && !tile.isSqueeze) {
        neutralSurface.copy(alpha = 0.72f)
    } else {
        lerp(neutralSurface, heatAccent, intensity)
    }
    val bgColor by animateColorAsState(targetValue = targetBg, animationSpec = spring(), label = "vol_tile_bg")

    val strongFill = intensity >= 0.48f && tile.regime != VolatilityRegime.NORMAL
    val mainTextColor = if (strongFill) Color.White else MaterialTheme.colorScheme.onSurface
    val subTextColor = if (strongFill) Color.White.copy(alpha = 0.86f) else MaterialTheme.colorScheme.onSurfaceVariant

    Box(
        modifier = modifier
            .height(76.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(bgColor)
            .border(
                width = if (isSelected) 2.dp else 1.dp,
                color = when {
                    isSelected -> Color.White
                    tile.isAlertSpike -> SignalSellCrimson
                    tile.isSqueeze -> ContractionCoolBlue
                    else -> MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
                },
                shape = RoundedCornerShape(10.dp)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 7.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = tile.symbol,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = mainTextColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = when (tile.category) {
                        MarketCategory.FOREX -> "FX"
                        MarketCategory.CRYPTO -> "CR"
                        MarketCategory.STOCK -> "ST"
                    },
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                    color = subTextColor,
                    fontWeight = FontWeight.SemiBold
                )
            }

            Spacer(Modifier.height(2.dp))

            Text(
                text = String.format(Locale.US, "%.2fx", tile.atrExpansionRatio),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.ExtraBold,
                color = mainTextColor
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = tile.regime.shortLabel,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                    fontWeight = FontWeight.Bold,
                    color = if (strongFill) Color.White else heatAccent,
                    maxLines = 1
                )
                Text(
                    text = "P${tile.volatilityPercentile}",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                    color = subTextColor
                )
            }
        }
    }
}

@Composable
private fun VolatilityTileInspector(
    tile: AssetVolatilityTile,
    atrThreshold: Double,
    onSelectSymbol: (String) -> Unit
) {
    val accent = volatilityColorFor(tile.atrExpansionRatio, tile.isSqueeze, atrThreshold)
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.42f),
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, accent.copy(alpha = 0.5f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("volatility_tile_inspector")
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
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "${tile.symbol} • ${tile.assetName}",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${tile.category.label} • Intraday Range ${String.format(Locale.US, "%.2f%%", tile.intradayRangePct)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                StatusPill(
                    text = tile.regime.label,
                    fg = accent,
                    bg = accent.copy(alpha = 0.14f)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                VolMetricCol("ATR Ratio", String.format(Locale.US, "%.2fx", tile.atrExpansionRatio), accent)
                VolMetricCol("BB Width", String.format(Locale.US, "%.2fx", tile.bbWidthExpansionRatio), AiCyanAccent)
                VolMetricCol("ATR % Price", String.format(Locale.US, "%.2f%%", tile.atrPctOfPrice), MaterialTheme.colorScheme.onSurface)
                VolMetricCol("Vol Rank", "P${tile.volatilityPercentile}", MaterialTheme.colorScheme.onSurfaceVariant)
            }

            // 12-BAR ATR EXPANSION SPARKLINE
            if (tile.recentAtrSparkline.size >= 2) {
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "12-Bar Intraday ATR Trajectory (vs 1.0x Baseline)",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "Alert ${String.format(Locale.US, "%.2fx", atrThreshold)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = SignalSellCrimson
                        )
                    }
                    AtrTrajectorySparkline(
                        values = tile.recentAtrSparkline,
                        threshold = atrThreshold,
                        lineColor = accent,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = volatilityGuidance(tile, atrThreshold),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                OutlinedButton(
                    onClick = { onSelectSymbol(tile.symbol) },
                    modifier = Modifier.minimumInteractiveComponentSize()
                ) {
                    Icon(Icons.Default.CandlestickChart, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Chart", style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}

@Composable
private fun AtrTrajectorySparkline(
    values: List<Double>,
    threshold: Double,
    lineColor: Color,
    modifier: Modifier = Modifier
) {
    val baselineColor = MaterialTheme.colorScheme.outline
    Canvas(modifier = modifier) {
        val minVal = min(0.5, (values.minOrNull() ?: 0.6) * 0.9)
        val maxVal = max(threshold * 1.15, (values.maxOrNull() ?: 1.5) * 1.1)
        val span = (maxVal - minVal).coerceAtLeast(0.4)

        fun yFor(v: Double): Float {
            val norm = ((v - minVal) / span).toFloat().coerceIn(0f, 1f)
            return size.height - norm * (size.height - 6.dp.toPx()) - 3.dp.toPx()
        }

        // 1.0x baseline dashed line
        val baseY = yFor(1.0)
        drawLine(
            color = baselineColor.copy(alpha = 0.65f),
            start = Offset(0f, baseY),
            end = Offset(size.width, baseY),
            strokeWidth = 1.dp.toPx(),
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f)
        )

        // Alert threshold dashed line
        val threshY = yFor(threshold)
        drawLine(
            color = SignalSellCrimson.copy(alpha = 0.65f),
            start = Offset(0f, threshY),
            end = Offset(size.width, threshY),
            strokeWidth = 1.dp.toPx(),
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f), 0f)
        )

        val path = Path()
        val stepX = if (values.size > 1) size.width / (values.size - 1) else size.width
        values.forEachIndexed { idx, v ->
            val x = idx * stepX
            val y = yFor(v)
            if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(
            path = path,
            color = lineColor,
            style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        )

        // Highlight latest bar point
        val lastX = (values.size - 1) * stepX
        val lastY = yFor(values.last())
        drawCircle(color = lineColor, radius = 4.dp.toPx(), center = Offset(lastX, lastY))
    }
}

@Composable
private fun VolMetricCol(label: String, value: String, color: Color) {
    Column {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = color)
    }
}

@Composable
private fun ExtremeSummaryChip(
    title: String,
    symbol: String,
    metric: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        modifier = modifier.minimumInteractiveComponentSize(),
        shape = MaterialTheme.shapes.small,
        color = accent.copy(alpha = 0.08f),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.35f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(icon, null, tint = accent, modifier = Modifier.size(16.dp))
            Column {
                Text(title, style = MaterialTheme.typography.labelSmall, color = accent, fontWeight = FontWeight.SemiBold)
                Text("$symbol • $metric", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

private fun volatilityColorFor(atrRatio: Double, isSqueeze: Boolean, threshold: Double): Color = when {
    atrRatio >= maxOf(1.60, threshold) -> SignalSellCrimson
    atrRatio >= 1.20 -> SignalWarnAmber
    isSqueeze || atrRatio < 0.80 -> ContractionCoolBlue
    else -> SignalBuyEmerald
}

private fun volatilityGuidance(tile: AssetVolatilityTile, threshold: Double): String = when (tile.regime) {
    VolatilityRegime.EXTREME_EXPANSION ->
        "ATR expansion exceeds ${String.format(Locale.US, "%.2fx", threshold)} spike threshold — expect wide swings and widen stops."
    VolatilityRegime.MODERATE_EXPANSION ->
        "Intraday range is expanding above baseline — momentum breakouts carry follow-through potential."
    VolatilityRegime.DEEP_SQUEEZE ->
        "Tight ATR & Bollinger compression (P${tile.volatilityPercentile}) — coiled volatility often precedes a sharp breakout."
    VolatilityRegime.CONTRACTION ->
        "Volatility is contracting below 20-bar norms — favor range setups or wait for expansion confirmation."
    VolatilityRegime.NORMAL ->
        "Balanced intraday volatility near historical baseline — standard stop sizing applies."
}
