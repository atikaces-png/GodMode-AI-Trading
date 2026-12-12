package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.filled.GridOn
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Shield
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.engine.CorrelationAsset
import com.example.engine.CorrelationCell
import com.example.engine.CorrelationEngine
import com.example.engine.CorrelationMatrixSnapshot
import com.example.engine.CorrelationPreset
import com.example.engine.CorrelationRegime
import com.example.model.MarketCategory
import com.example.ui.theme.AiCyanAccent
import com.example.ui.theme.SignalBuyEmerald
import com.example.ui.theme.SignalSellCrimson
import com.example.ui.theme.SignalWarnAmber
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun CorrelationMatrixWidget(
    snapshot: CorrelationMatrixSnapshot,
    selectedPreset: CorrelationPreset,
    selectedLookback: Int,
    isRefreshing: Boolean,
    onSelectPreset: (CorrelationPreset) -> Unit,
    onSelectLookback: (Int) -> Unit,
    onRefreshBenchmarks: () -> Unit,
    modifier: Modifier = Modifier
) {
    var selectedCoord by remember(snapshot.preset, snapshot.assets.map { it.symbol }) {
        mutableStateOf(
            if (snapshot.assets.size >= 2) 0 to 1 else null
        )
    }

    LaunchedEffect(snapshot.assets.size) {
        if (snapshot.assets.size >= 2) {
            val cur = selectedCoord
            if (cur == null || cur.first >= snapshot.assets.size || cur.second >= snapshot.assets.size) {
                selectedCoord = 0 to 1
            }
        } else {
            selectedCoord = null
        }
    }

    val inspectedCell: CorrelationCell? = selectedCoord?.let { (r, c) ->
        snapshot.cellAt(r, c)
    }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("correlation_matrix_card"),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, AiCyanAccent.copy(alpha = 0.35f))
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
                        imageVector = Icons.Default.GridOn,
                        contentDescription = "Correlation Matrix",
                        tint = AiCyanAccent,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Column {
                        Text(
                            text = "Cross-Asset Correlation Matrix",
                            style = MaterialTheme.typography.titleLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = snapshot.statusNote,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val divColor = when {
                        snapshot.diversificationScore >= 65 -> SignalBuyEmerald
                        snapshot.diversificationScore >= 40 -> SignalWarnAmber
                        else -> SignalSellCrimson
                    }
                    StatusPill(
                        text = if (snapshot.hasLiveData) "DIV ${snapshot.diversificationScore}" else "NO DATA",
                        fg = divColor,
                        bg = divColor.copy(alpha = 0.14f)
                    )
                    IconButton(
                        onClick = onRefreshBenchmarks,
                        enabled = !isRefreshing,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("correlation_sync_button")
                    ) {
                        if (isRefreshing) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = AiCyanAccent
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = "Sync cross-asset benchmarks",
                                tint = AiCyanAccent
                            )
                        }
                    }
                }
            }

            // PRESET CHIPS & LOOKBACK WINDOW CHIPS
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    CorrelationPreset.entries.forEach { preset ->
                        FilterChip(
                            selected = selectedPreset == preset,
                            onClick = { onSelectPreset(preset) },
                            label = {
                                Text(
                                    text = preset.label,
                                    style = MaterialTheme.typography.labelMedium
                                )
                            },
                            modifier = Modifier.testTag("correlation_preset_${preset.name.lowercase()}")
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = selectedPreset.description,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.width(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(30, 60, 120).forEach { bars ->
                            FilterChip(
                                selected = selectedLookback == bars,
                                onClick = { onSelectLookback(bars) },
                                label = { Text("${bars}B", style = MaterialTheme.typography.labelSmall) },
                                modifier = Modifier.testTag("correlation_lookback_$bars")
                            )
                        }
                    }
                }
            }

            // EMPTY STATE OR HEATMAP MATRIX
            if (snapshot.assets.size < 2 || snapshot.matrix.isEmpty()) {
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
                        Icon(
                            imageVector = Icons.Default.GridOn,
                            contentDescription = null,
                            tint = AiCyanAccent,
                            modifier = Modifier.size(28.dp)
                        )
                        Text(
                            text = "Cross-Asset Data Needed",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = "Sync benchmark Forex pairs, Cryptos, and Stock indices to compute timestamp-aligned Pearson correlations.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                        Button(
                            onClick = onRefreshBenchmarks,
                            enabled = !isRefreshing,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = AiCyanAccent,
                                contentColor = Color(0xFF001F2A)
                            ),
                            modifier = Modifier.testTag("correlation_empty_sync_button")
                        ) {
                            Text(if (isRefreshing) "Syncing Markets..." else "Sync FX, Crypto & Indices")
                        }
                    }
                }
            } else {
                // HEATMAP GRID
                BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                    val count = snapshot.assets.size
                    val rowHeaderWidth = 72.dp
                    val gap = 3.dp
                    val availableForCells = maxWidth - rowHeaderWidth - gap * (count + 1)
                    val cellSize: Dp = (availableForCells / count).coerceAtLeast(48.dp)

                    val gridNeedsScroll = (rowHeaderWidth + cellSize * count + gap * (count + 1)) > maxWidth
                    val scrollMod = if (gridNeedsScroll) {
                        Modifier.horizontalScroll(rememberScrollState())
                    } else {
                        Modifier.fillMaxWidth()
                    }

                    Column(
                        modifier = scrollMod,
                        verticalArrangement = Arrangement.spacedBy(gap)
                    ) {
                        // Column Header Row
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(gap),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier.width(rowHeaderWidth),
                                contentAlignment = Alignment.CenterStart
                            ) {
                                Text(
                                    text = "ASSET",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                            snapshot.assets.forEachIndexed { colIdx, asset ->
                                val isColFocused = selectedCoord?.second == colIdx
                                AssetAxisLabel(
                                    asset = asset,
                                    width = cellSize,
                                    focused = isColFocused
                                )
                            }
                        }

                        // Data Rows
                        snapshot.matrix.forEachIndexed { rowIdx, rowCells ->
                            val rowAsset = snapshot.assets[rowIdx]
                            val isRowFocused = selectedCoord?.first == rowIdx
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(gap),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                AssetRowHeader(
                                    asset = rowAsset,
                                    width = rowHeaderWidth,
                                    height = cellSize,
                                    focused = isRowFocused
                                )
                                rowCells.forEachIndexed { colIdx, cell ->
                                    val isSelected = selectedCoord == (rowIdx to colIdx)
                                    HeatmapCellBox(
                                        cell = cell,
                                        size = cellSize,
                                        isSelected = isSelected,
                                        onClick = { selectedCoord = rowIdx to colIdx },
                                        modifier = Modifier.testTag("corr_cell_${rowIdx}_${colIdx}")
                                    )
                                }
                            }
                        }
                    }
                }

                // COLOR SCALE LEGEND (-1.0 to +1.0)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        "-1.0 Inverse",
                        style = MaterialTheme.typography.labelSmall,
                        color = SignalSellCrimson
                    )
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(6.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(
                                Brush.horizontalGradient(
                                    colors = listOf(
                                        SignalSellCrimson,
                                        MaterialTheme.colorScheme.surfaceVariant,
                                        SignalBuyEmerald
                                    )
                                )
                            )
                    )
                    Text(
                        "+1.0 Co-Move",
                        style = MaterialTheme.typography.labelSmall,
                        color = SignalBuyEmerald
                    )
                }

                // SELECTED PAIR INSPECTOR
                AnimatedVisibility(visible = inspectedCell != null) {
                    inspectedCell?.let { cell ->
                        val accent = correlationAccentColor(cell.correlation, cell.isDiagonal)
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.42f),
                            shape = MaterialTheme.shapes.medium,
                            border = BorderStroke(1.dp, accent.copy(alpha = 0.45f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("correlation_pair_inspector")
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
                                    Text(
                                        text = "${cell.rowSymbol}  ×  ${cell.colSymbol}",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold
                                    )
                                    StatusPill(
                                        text = cell.regime.label,
                                        fg = accent,
                                        bg = accent.copy(alpha = 0.14f)
                                    )
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    MetricChip(
                                        label = "Pearson r",
                                        value = CorrelationEngine.formatR(cell.correlation),
                                        color = accent
                                    )
                                    MetricChip(
                                        label = "R² Fit",
                                        value = cell.rSquared?.let { "${(it * 100).roundToInt()}%" } ?: "--",
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    MetricChip(
                                        label = "Beta (β)",
                                        value = cell.beta?.let { String.format(Locale.US, "%.2f", it) } ?: "--",
                                        color = AiCyanAccent
                                    )
                                    MetricChip(
                                        label = "Aligned",
                                        value = "${cell.sampleSize} bars",
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Text(
                                    text = pairGuidance(cell),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }

                // CROSS-ASSET HIGHLIGHTS STRIP
                if (snapshot.strongestPositive != null || snapshot.strongestInverse != null || snapshot.bestDiversifier != null) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        snapshot.strongestPositive?.let { h ->
                            HighlightTile(
                                title = "Strongest Link",
                                pair = "${h.symbolA} / ${h.symbolB}",
                                scoreText = CorrelationEngine.formatR(h.correlation),
                                accent = SignalBuyEmerald,
                                onClick = {
                                    val r = snapshot.assets.indexOfFirst { it.symbol == h.symbolA }
                                    val c = snapshot.assets.indexOfFirst { it.symbol == h.symbolB }
                                    if (r >= 0 && c >= 0) selectedCoord = r to c
                                }
                            )
                        }
                        snapshot.strongestInverse?.let { h ->
                            HighlightTile(
                                title = "Inverse Hedge",
                                pair = "${h.symbolA} / ${h.symbolB}",
                                scoreText = CorrelationEngine.formatR(h.correlation),
                                accent = SignalSellCrimson,
                                onClick = {
                                    val r = snapshot.assets.indexOfFirst { it.symbol == h.symbolA }
                                    val c = snapshot.assets.indexOfFirst { it.symbol == h.symbolB }
                                    if (r >= 0 && c >= 0) selectedCoord = r to c
                                }
                            )
                        }
                        snapshot.bestDiversifier?.let { h ->
                            HighlightTile(
                                title = "Top Diversifier",
                                pair = "${h.symbolA} / ${h.symbolB}",
                                scoreText = CorrelationEngine.formatR(h.correlation),
                                accent = AiCyanAccent,
                                onClick = {
                                    val r = snapshot.assets.indexOfFirst { it.symbol == h.symbolA }
                                    val c = snapshot.assets.indexOfFirst { it.symbol == h.symbolB }
                                    if (r >= 0 && c >= 0) selectedCoord = r to c
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AssetAxisLabel(
    asset: CorrelationAsset,
    width: Dp,
    focused: Boolean
) {
    val badgeColor = categoryColor(asset)
    Column(
        modifier = Modifier
            .width(width)
            .clip(RoundedCornerShape(6.dp))
            .background(
                if (focused) AiCyanAccent.copy(alpha = 0.14f) else Color.Transparent
            )
            .padding(vertical = 4.dp, horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = asset.shortLabel,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
            fontWeight = if (focused) FontWeight.Bold else FontWeight.SemiBold,
            color = if (focused) AiCyanAccent else MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = categoryTag(asset),
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
            color = badgeColor,
            fontWeight = FontWeight.Medium
        )
    }
}

@Composable
private fun AssetRowHeader(
    asset: CorrelationAsset,
    width: Dp,
    height: Dp,
    focused: Boolean
) {
    val badgeColor = categoryColor(asset)
    Column(
        modifier = Modifier
            .width(width)
            .height(height)
            .clip(RoundedCornerShape(6.dp))
            .background(
                if (focused) AiCyanAccent.copy(alpha = 0.14f)
                else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
            )
            .padding(horizontal = 6.dp),
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            text = asset.shortLabel,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = if (focused) AiCyanAccent else MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = categoryTag(asset),
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
            color = badgeColor
        )
    }
}

@Composable
private fun HeatmapCellBox(
    cell: CorrelationCell,
    size: Dp,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val surfaceNeutral = MaterialTheme.colorScheme.surfaceVariant
    val targetBg = when {
        cell.isDiagonal -> AiCyanAccent.copy(alpha = 0.22f)
        cell.correlation == null -> surfaceNeutral.copy(alpha = 0.55f)
        cell.correlation >= 0.0 -> lerp(
            surfaceNeutral,
            SignalBuyEmerald,
            (cell.correlation.toFloat().coerceIn(0f, 1f) * 0.85f).coerceAtLeast(0.08f)
        )
        else -> lerp(
            surfaceNeutral,
            SignalSellCrimson,
            (abs(cell.correlation).toFloat().coerceIn(0f, 1f) * 0.85f).coerceAtLeast(0.08f)
        )
    }
    val bgColor by animateColorAsState(
        targetValue = targetBg,
        animationSpec = spring(),
        label = "cell_bg"
    )
    val highContrast = cell.correlation != null && abs(cell.correlation) >= 0.45 && !cell.isDiagonal
    val textColor = when {
        cell.isDiagonal -> AiCyanAccent
        highContrast -> Color.White
        cell.correlation == null -> MaterialTheme.colorScheme.onSurfaceVariant
        else -> MaterialTheme.colorScheme.onSurface
    }

    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(8.dp))
            .background(bgColor)
            .border(
                width = if (isSelected) 2.dp else 0.5.dp,
                color = if (isSelected) Color.White else MaterialTheme.colorScheme.outline.copy(alpha = 0.4f),
                shape = RoundedCornerShape(8.dp)
            )
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = if (cell.isDiagonal) "1.00" else CorrelationEngine.formatR(cell.correlation),
            style = MaterialTheme.typography.labelMedium.copy(
                fontSize = 11.sp,
                fontWeight = if (cell.isDiagonal || highContrast) FontWeight.Bold else FontWeight.Medium
            ),
            color = textColor,
            maxLines = 1
        )
    }
}

@Composable
private fun MetricChip(label: String, value: String, color: Color) {
    Column {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = color
        )
    }
}

@Composable
private fun HighlightTile(
    title: String,
    pair: String,
    scoreText: String,
    accent: Color,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        color = accent.copy(alpha = 0.08f),
        shape = MaterialTheme.shapes.small,
        border = BorderStroke(1.dp, accent.copy(alpha = 0.35f)),
        modifier = Modifier.minimumInteractiveComponentSize()
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Shield, null, tint = accent, modifier = Modifier.size(12.dp))
                Spacer(Modifier.width(4.dp))
                Text(title, style = MaterialTheme.typography.labelSmall, color = accent, fontWeight = FontWeight.SemiBold)
            }
            Text(pair, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
            Text("r = $scoreText", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private fun categoryTag(asset: CorrelationAsset): String = when {
    asset.isIndex -> "INDEX"
    asset.category == MarketCategory.FOREX -> "FOREX"
    asset.category == MarketCategory.CRYPTO -> "CRYPTO"
    else -> "STOCK"
}

private fun categoryColor(asset: CorrelationAsset): Color = when {
    asset.isIndex -> AiCyanAccent
    asset.category == MarketCategory.FOREX -> SignalBuyEmerald
    asset.category == MarketCategory.CRYPTO -> SignalWarnAmber
    else -> AiCyanAccent
}

private fun correlationAccentColor(r: Double?, isDiagonal: Boolean): Color = when {
    isDiagonal -> AiCyanAccent
    r == null -> SignalWarnAmber
    r >= 0.35 -> SignalBuyEmerald
    r <= -0.35 -> SignalSellCrimson
    else -> AiCyanAccent
}

private fun pairGuidance(cell: CorrelationCell): String {
    if (cell.isDiagonal) return "Self-correlation identity (+1.00). Tap any off-diagonal cell to inspect cross-asset coupling."
    val r = cell.correlation ?: return "Insufficient overlapping timestamps between ${cell.rowSymbol} and ${cell.colSymbol} in this lookback window."
    return when (cell.regime) {
        CorrelationRegime.STRONG_POSITIVE ->
            "Strong positive coupling (${CorrelationEngine.formatR(r)}): longing or shorting both ${cell.rowSymbol} and ${cell.colSymbol} concentrates directional exposure."
        CorrelationRegime.MODERATE_POSITIVE ->
            "Moderate positive co-movement (${CorrelationEngine.formatR(r)}): shared macro risk driver; size combined positions conservatively."
        CorrelationRegime.UNCORRELATED ->
            "Near-zero linear coupling (${CorrelationEngine.formatR(r)}): independent return profiles provide strong multi-market diversification."
        CorrelationRegime.MODERATE_INVERSE ->
            "Moderate inverse relationship (${CorrelationEngine.formatR(r)}): partial natural offset against directional drawdowns."
        CorrelationRegime.STRONG_INVERSE ->
            "Strong inverse correlation (${CorrelationEngine.formatR(r)}): movements tend to mirror inversely, useful as a cross-asset hedge."
        CorrelationRegime.INSUFFICIENT_DATA ->
            "Insufficient overlapping candle history to establish reliable Pearson correlation."
    }
}
