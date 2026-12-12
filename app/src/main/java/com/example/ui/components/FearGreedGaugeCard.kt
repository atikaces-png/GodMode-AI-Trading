package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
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
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.engine.GlobalSentimentSnapshot
import com.example.engine.SentimentZone
import com.example.model.MarketCategory
import com.example.ui.theme.AiCyanAccent
import com.example.ui.theme.SignalBuyEmerald
import com.example.ui.theme.SignalSellCrimson
import com.example.ui.theme.SignalWarnAmber
import java.util.Locale
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

private val FearOrangeAccent = Color(0xFFFF7043)

@Composable
fun FearGreedGaugeCard(
    snapshot: GlobalSentimentSnapshot,
    modifier: Modifier = Modifier
) {
    var selectedScope by remember { mutableStateOf<MarketCategory?>(null) } // null = Global Cross-Asset
    var showDrivers by remember { mutableStateOf(false) }

    val activeCat = selectedScope?.let { snapshot.byCategory[it] }
    val displayScore = activeCat?.score ?: snapshot.globalScore
    val displayZone = activeCat?.zone ?: snapshot.zone
    val zoneColor = sentimentColor(displayZone)

    val animatedScore by animateFloatAsState(
        targetValue = displayScore.toFloat(),
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 200f),
        label = "sentiment_needle"
    )

    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("fear_greed_gauge_card"),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, zoneColor.copy(alpha = 0.45f))
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Default.Speed, contentDescription = null, tint = zoneColor, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Column {
                        Text(
                            text = "Fear & Greed Sentiment",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = if (snapshot.hasLiveData) {
                                "${snapshot.riskAppetiteRegime} • ${snapshot.totalInstrumentsAnalyzed} assets"
                            } else {
                                "Awaiting live market scan"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                StatusPill(
                    text = displayZone.label.uppercase(Locale.US),
                    fg = zoneColor,
                    bg = zoneColor.copy(alpha = 0.14f)
                )
            }

            // Scope filter chips: Global, Forex, Crypto, Stocks
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                FilterChip(
                    selected = selectedScope == null,
                    onClick = { selectedScope = null },
                    label = { Text("Global (${snapshot.globalScore})", style = MaterialTheme.typography.labelSmall) },
                    modifier = Modifier.testTag("sentiment_tab_global")
                )
                MarketCategory.entries.forEach { cat ->
                    val cs = snapshot.byCategory[cat]
                    val sc = cs?.score ?: 50
                    FilterChip(
                        selected = selectedScope == cat,
                        onClick = { selectedScope = cat },
                        label = { Text("${cat.label} ($sc)", style = MaterialTheme.typography.labelSmall) },
                        modifier = Modifier.testTag("sentiment_tab_${cat.name.lowercase(Locale.US)}")
                    )
                }
            }

            // Semi-Circular Animated Gauge
            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                val gaugeWidth = min(maxWidth.value, 360f).dp
                val gaugeHeight = (gaugeWidth.value * 0.56f).dp
                val hubColor = MaterialTheme.colorScheme.onSurface
                val trackBg = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(gaugeHeight),
                    contentAlignment = Alignment.BottomCenter
                ) {
                    Canvas(
                        modifier = Modifier
                            .width(gaugeWidth)
                            .height(gaugeHeight)
                            .testTag("fear_greed_canvas")
                    ) {
                        val strokePx = min(size.width * 0.085f, 26.dp.toPx())
                        val radius = min(size.width / 2f - strokePx, size.height - strokePx * 0.9f)
                        val center = Offset(size.width / 2f, size.height - strokePx * 0.45f)
                        val arcTopLeft = Offset(center.x - radius, center.y - radius)
                        val arcSize = Size(radius * 2f, radius * 2f)

                        // Subtle background track
                        drawArc(
                            color = trackBg,
                            startAngle = 180f,
                            sweepAngle = 180f,
                            useCenter = false,
                            topLeft = arcTopLeft,
                            size = arcSize,
                            style = Stroke(width = strokePx, cap = StrokeCap.Round)
                        )

                        // 5 segmented zones along 180 deg semicircle
                        val segments = listOf(
                            Triple(180f, 34f, SignalSellCrimson),
                            Triple(216f, 34f, FearOrangeAccent),
                            Triple(252f, 36f, SignalWarnAmber),
                            Triple(290f, 34f, AiCyanAccent),
                            Triple(326f, 34f, SignalBuyEmerald)
                        )
                        segments.forEach { (startDeg, sweepDeg, segColor) ->
                            drawArc(
                                color = segColor.copy(alpha = 0.88f),
                                startAngle = startDeg,
                                sweepAngle = sweepDeg,
                                useCenter = false,
                                topLeft = arcTopLeft,
                                size = arcSize,
                                style = Stroke(width = strokePx * 0.85f, cap = StrokeCap.Butt)
                            )
                        }

                        // Tick marks (0, 25, 50, 75, 100)
                        for (t in 0..4) {
                            val tAngle = Math.toRadians(180.0 + t * 45.0)
                            val innerR = radius - strokePx * 0.82f
                            val outerR = radius - strokePx * 0.52f
                            drawLine(
                                color = hubColor.copy(alpha = 0.55f),
                                start = Offset(
                                    (center.x + innerR * cos(tAngle)).toFloat(),
                                    (center.y + innerR * sin(tAngle)).toFloat()
                                ),
                                end = Offset(
                                    (center.x + outerR * cos(tAngle)).toFloat(),
                                    (center.y + outerR * sin(tAngle)).toFloat()
                                ),
                                strokeWidth = 2.dp.toPx()
                            )
                        }

                        // Needle pointing to animatedScore (0..100)
                        val clamped = animatedScore.coerceIn(0f, 100f)
                        val needleAngleRad = Math.toRadians(180.0 + (clamped / 100.0) * 180.0)
                        val needleLength = radius - strokePx * 0.7f
                        val tip = Offset(
                            (center.x + needleLength * cos(needleAngleRad)).toFloat(),
                            (center.y + needleLength * sin(needleAngleRad)).toFloat()
                        )
                        drawLine(
                            color = zoneColor,
                            start = center,
                            end = tip,
                            strokeWidth = 4.dp.toPx(),
                            cap = StrokeCap.Round
                        )
                        drawCircle(
                            color = zoneColor.copy(alpha = 0.25f),
                            radius = 12.dp.toPx(),
                            center = center
                        )
                        drawCircle(
                            color = hubColor,
                            radius = 6.dp.toPx(),
                            center = center
                        )
                    }

                    // Score overlay positioned cleanly below hub/inside lower arc
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(bottom = 18.dp)
                    ) {
                        Text(
                            text = "${animatedScore.roundToInt()}",
                            style = MaterialTheme.typography.displaySmall,
                            color = zoneColor,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }
                }
            }

            // Scale labels (Extreme Fear <-> Neutral <-> Extreme Greed)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("0 • Extreme Fear", style = MaterialTheme.typography.labelSmall, color = SignalSellCrimson)
                Text("50 • Neutral", style = MaterialTheme.typography.labelSmall, color = SignalWarnAmber)
                Text("100 • Extreme Greed", style = MaterialTheme.typography.labelSmall, color = SignalBuyEmerald)
            }

            // Active Scope Summary Line
            Text(
                text = activeCat?.driverSummary ?: snapshot.summaryHeadline,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            // 3-Market Cross-Asset Strip (Forex, Crypto, Stocks)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                MarketCategory.entries.forEach { cat ->
                    val cs = snapshot.byCategory[cat]
                    val sc = cs?.score ?: 50
                    val catZone = cs?.zone ?: SentimentZone.NEUTRAL
                    val col = sentimentColor(catZone)
                    val isSelected = selectedScope == cat
                    Surface(
                        color = if (isSelected) col.copy(alpha = 0.14f) else MaterialTheme.colorScheme.surfaceContainerLow,
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, if (isSelected) col else MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier
                            .weight(1f)
                            .clickable { selectedScope = if (isSelected) null else cat }
                    ) {
                        Column(modifier = Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    cat.label,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    "$sc",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = col,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            LinearProgressIndicator(
                                progress = { (sc / 100f).coerceIn(0f, 1f) },
                                color = col,
                                trackColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(4.dp)
                            )
                            Text(
                                catZone.shortLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = col,
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            // Expandable Driver Breakdown
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "Sentiment Drivers (${snapshot.factors.size} pillars)",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                TextButton(
                    onClick = { showDrivers = !showDrivers },
                    modifier = Modifier.testTag("sentiment_toggle_factors")
                ) {
                    Text(if (showDrivers) "Hide" else "Breakdown")
                    Icon(
                        imageVector = if (showDrivers) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = if (showDrivers) "Collapse drivers" else "Expand drivers",
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            AnimatedVisibility(visible = showDrivers) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    snapshot.factors.forEach { factor ->
                        val fColor = sentimentColor(SentimentZone.fromScore(factor.score))
                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(factor.name, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                                Text("${factor.score}/100", style = MaterialTheme.typography.labelMedium, color = fColor, fontWeight = FontWeight.Bold)
                            }
                            LinearProgressIndicator(
                                progress = { (factor.score / 100f).coerceIn(0f, 1f) },
                                color = fColor,
                                trackColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(5.dp)
                            )
                            Text(factor.detail, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}

private fun sentimentColor(zone: SentimentZone): Color = when (zone) {
    SentimentZone.EXTREME_FEAR -> SignalSellCrimson
    SentimentZone.FEAR -> FearOrangeAccent
    SentimentZone.NEUTRAL -> SignalWarnAmber
    SentimentZone.GREED -> AiCyanAccent
    SentimentZone.EXTREME_GREED -> SignalBuyEmerald
}
