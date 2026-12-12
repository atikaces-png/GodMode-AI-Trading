package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.FirstPage
import androidx.compose.material.icons.filled.LastPage
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material.icons.filled.ZoomOut
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.engine.ChartViewportMath
import com.example.engine.ChartViewportState
import com.example.engine.DetectedPattern
import com.example.engine.PatternFamily
import com.example.engine.TechnicalIndicators
import com.example.model.Candle
import com.example.model.SignalEvaluation
import com.example.ui.theme.AiCyanAccent
import com.example.ui.theme.SignalBuyEmerald
import com.example.ui.theme.SignalSellCrimson
import com.example.ui.theme.SignalWarnAmber
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

@Composable
fun CandlestickTerminalChart(
    candles: List<Candle>,
    evaluation: SignalEvaluation? = null,
    overlayPattern: DetectedPattern? = null,
    modifier: Modifier = Modifier
) {
    if (candles.isEmpty()) {
        Box(
            modifier = modifier
                .fillMaxWidth()
                .height(220.dp)
                .background(MaterialTheme.colorScheme.surfaceContainerLow, MaterialTheme.shapes.medium)
                .border(1.dp, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.medium),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "Awaiting OHLCV market candles",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        return
    }

    val fullEma21 = remember(candles) {
        TechnicalIndicators.emaSeries(candles.map { it.close }, 21)
    }
    val fullEma50 = remember(candles) {
        TechnicalIndicators.emaSeries(candles.map { it.close }, 50)
    }

    val seriesKey = remember(candles.firstOrNull()?.timestampMillis, evaluation?.symbol, evaluation?.timeframe) {
        "${candles.firstOrNull()?.timestampMillis ?: 0L}_${evaluation?.symbol.orEmpty()}_${evaluation?.timeframe?.code.orEmpty()}"
    }

    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val availableWidthDp = maxWidth.value
        val chartHeight = when {
            availableWidthDp >= 720f -> 300.dp
            availableWidthDp >= 500f -> 255.dp
            availableWidthDp >= 360f -> 225.dp
            else -> 195.dp
        }
        val defaultVisible = remember(availableWidthDp) {
            ChartViewportMath.responsiveDefaultVisible(availableWidthDp)
        }

        var viewport by remember(seriesKey) {
            mutableStateOf(
                ChartViewportMath.resetToLatest(
                    totalCount = candles.size,
                    defaultVisible = defaultVisible
                )
            )
        }
        var inspectedLocalIndex by remember(seriesKey) { mutableStateOf<Int?>(null) }

        LaunchedEffect(candles.size, defaultVisible) {
            viewport = ChartViewportMath.clamp(
                totalCount = candles.size,
                visibleCount = viewport.visibleCount.takeIf { it > 0 } ?: defaultVisible,
                rightOffset = viewport.rightOffset,
                defaultVisible = defaultVisible
            )
        }

        val visible = remember(candles, viewport.startIndex, viewport.endIndex) {
            candles.subList(viewport.startIndex, viewport.endIndex)
        }
        val ema21 = remember(fullEma21, viewport.startIndex, viewport.endIndex) {
            fullEma21.subList(viewport.startIndex, viewport.endIndex)
        }
        val ema50 = remember(fullEma50, viewport.startIndex, viewport.endIndex) {
            fullEma50.subList(viewport.startIndex, viewport.endIndex)
        }

        val activeCandle = inspectedLocalIndex?.let { idx -> visible.getOrNull(idx) } ?: visible.lastOrNull()
        val gridColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.32f)
        val axisTextColor = MaterialTheme.colorScheme.onSurfaceVariant
        val textMeasurer = rememberTextMeasurer()
        val density = LocalDensity.current
        val rightAxisWidthPx = with(density) { 58.dp.toPx() }
        val bottomAxisHeightPx = with(density) { 18.dp.toPx() }
        var plotWidthPx by remember { mutableFloatStateOf(1f) }
        var dragAccumulatorPx by remember { mutableFloatStateOf(0f) }

        val timeFormatter = remember(visible.firstOrNull()?.timestampMillis, visible.lastOrNull()?.timestampMillis) {
            val spanMs = if (visible.size >= 2) {
                abs(visible.last().timestampMillis - visible.first().timestampMillis)
            } else 0L
            if (spanMs > 4L * 86_400_000L) SimpleDateFormat("MM/dd", Locale.US)
            else SimpleDateFormat("HH:mm", Locale.US)
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceContainerLow, MaterialTheme.shapes.medium)
                .border(1.dp, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.medium)
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            // Top legend & SL/TP or Pattern summary
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (overlayPattern != null) {
                        "${overlayPattern.family.badge}: ${overlayPattern.name} (${overlayPattern.confidenceScore}%)"
                    } else {
                        "CANDLES • EMA21 • EMA50 • VOL"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = if (overlayPattern != null) {
                        if (overlayPattern.isBullish) SignalBuyEmerald else SignalSellCrimson
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
                if (evaluation != null && evaluation.actionable && overlayPattern == null) {
                    Text(
                        text = "SL ${fmtChartPrice(evaluation.stopLoss)} | TP2 ${fmtChartPrice(evaluation.takeProfit2)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (evaluation.verdict == "BUY") SignalBuyEmerald else SignalSellCrimson
                    )
                } else if (overlayPattern != null) {
                    Text(
                        text = "INV ${fmtChartPrice(overlayPattern.invalidationPrice)} | T1 ${fmtChartPrice(overlayPattern.targetPrice1)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = AiCyanAccent
                    )
                }
            }

            // Active / Inspected Candle OHLCV Strip
            if (activeCandle != null) {
                val candleBull = activeCandle.close >= activeCandle.open
                val candleColor = if (candleBull) SignalBuyEmerald else SignalSellCrimson
                val timeStr = SimpleDateFormat("MM/dd HH:mm", Locale.US).format(Date(activeCandle.timestampMillis))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    StatusPill(
                        text = if (inspectedLocalIndex != null) "INSPECT $timeStr" else "LATEST $timeStr",
                        fg = if (inspectedLocalIndex != null) AiCyanAccent else candleColor,
                        bg = (if (inspectedLocalIndex != null) AiCyanAccent else candleColor).copy(alpha = 0.14f)
                    )
                    Text(
                        text = "O ${fmtChartPrice(activeCandle.open)}  H ${fmtChartPrice(activeCandle.high)}  L ${fmtChartPrice(activeCandle.low)}  C ${fmtChartPrice(activeCandle.close)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = candleColor,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            // Interactive Canvas Area
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(chartHeight)
                    .testTag("candlestick_chart_canvas")
                    .pointerInput(candles.size, seriesKey, defaultVisible) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            var isMultiTouch = false
                            var horizontalDragLocked = false
                            var totalMoveX = 0f
                            var totalMoveY = 0f

                            while (true) {
                                val event = awaitPointerEvent()
                                val pressedCount = event.changes.count { it.pressed }
                                if (pressedCount == 0) {
                                    // Short tap without drag -> toggle/move crosshair
                                    if (!isMultiTouch && !horizontalDragLocked && abs(totalMoveX) < 12f && abs(totalMoveY) < 12f) {
                                        val plotW = max(1f, plotWidthPx)
                                        if (down.position.x in 0f..plotW && visible.isNotEmpty()) {
                                            val step = plotW / visible.size.coerceAtLeast(1)
                                            val tapped = (down.position.x / step).toInt().coerceIn(0, visible.lastIndex)
                                            inspectedLocalIndex = if (inspectedLocalIndex == tapped) null else tapped
                                        } else {
                                            inspectedLocalIndex = null
                                        }
                                    }
                                    break
                                }

                                if (pressedCount >= 2) {
                                    isMultiTouch = true
                                    inspectedLocalIndex = null
                                    val zoom = event.calculateZoom()
                                    val pan = event.calculatePan()
                                    if (abs(zoom - 1f) > 0.015f) {
                                        viewport = ChartViewportMath.zoomByScale(viewport, zoom)
                                    }
                                    if (abs(pan.x) > 1f) {
                                        dragAccumulatorPx += pan.x
                                        val pxPerBar = max(2f, plotWidthPx / viewport.visibleCount.coerceAtLeast(1))
                                        val bars = (dragAccumulatorPx / pxPerBar).toInt()
                                        if (bars != 0) {
                                            viewport = ChartViewportMath.panByBars(viewport, bars)
                                            dragAccumulatorPx -= bars * pxPerBar
                                        }
                                    }
                                    event.changes.forEach { if (it.positionChanged()) it.consume() }
                                } else if (!isMultiTouch) {
                                    val change = event.changes.firstOrNull() ?: break
                                    val delta = change.position - change.previousPosition
                                    totalMoveX += delta.x
                                    totalMoveY += delta.y

                                    if (!horizontalDragLocked && (abs(totalMoveX) > 10f || abs(totalMoveY) > 10f)) {
                                        if (abs(totalMoveX) > abs(totalMoveY) * 1.1f) {
                                            horizontalDragLocked = true
                                            inspectedLocalIndex = null
                                        } else {
                                            // Vertical scroll intent -> yield cleanly to parent LazyColumn
                                            break
                                        }
                                    }

                                    if (horizontalDragLocked && abs(delta.x) > 0.5f) {
                                        dragAccumulatorPx += delta.x
                                        val pxPerBar = max(2f, plotWidthPx / viewport.visibleCount.coerceAtLeast(1))
                                        val bars = (dragAccumulatorPx / pxPerBar).toInt()
                                        if (bars != 0) {
                                            viewport = ChartViewportMath.panByBars(viewport, bars)
                                            dragAccumulatorPx -= bars * pxPerBar
                                        }
                                        change.consume()
                                    }
                                }
                            }
                        }
                    }
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val plotW = max(20f, size.width - rightAxisWidthPx)
                    plotWidthPx = plotW
                    val plotH = max(20f, size.height - bottomAxisHeightPx)
                    val priceAreaH = plotH * 0.80f
                    val volAreaTop = plotH * 0.83f
                    val volAreaH = max(8f, plotH - volAreaTop)

                    var minP = visible.minOf { it.low }
                    var maxP = visible.maxOf { it.high }
                    if (evaluation != null && evaluation.actionable) {
                        minP = min(minP, min(evaluation.stopLoss, evaluation.takeProfit1))
                        maxP = max(maxP, max(evaluation.stopLoss, evaluation.takeProfit2))
                    }
                    val pad = max((maxP - minP) * 0.08, 1e-6)
                    val lo = minP - pad
                    val hi = maxP + pad
                    val range = max(hi - lo, 1e-9)

                    fun priceToY(p: Double): Float {
                        return (priceAreaH - ((p - lo) / range) * priceAreaH).toFloat()
                    }

                    val axisStyle = TextStyle(
                        color = axisTextColor,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Medium
                    )

                    // Horizontal grid + Y-axis labels
                    val gridSteps = 3
                    for (g in 0..gridSteps) {
                        val frac = g / gridSteps.toFloat()
                        val y = priceAreaH * frac
                        val priceAtLine = hi - frac * (hi - lo)
                        drawLine(
                            color = gridColor,
                            start = Offset(0f, y),
                            end = Offset(plotW, y),
                            strokeWidth = 1f
                        )
                        val label = fmtChartPrice(priceAtLine)
                        val measured = textMeasurer.measure(label, style = axisStyle)
                        val textY = (y - measured.size.height / 2f).coerceIn(0f, priceAreaH - measured.size.height)
                        drawText(
                            textLayoutResult = measured,
                            topLeft = Offset(plotW + 4.dp.toPx(), textY)
                        )
                    }

                    // Separator line above X axis
                    drawLine(
                        color = gridColor,
                        start = Offset(0f, plotH),
                        end = Offset(plotW, plotH),
                        strokeWidth = 1f
                    )

                    val stepX = plotW / visible.size.coerceAtLeast(1)
                    val bodyWidth = max(2.2f, min(22f, stepX * 0.62f))
                    val maxVol = max(1e-6, visible.maxOf { it.volume })

                    // Draw volume histogram & candles
                    visible.forEachIndexed { idx, c ->
                        val cx = idx * stepX + stepX / 2f
                        val bullish = c.close >= c.open
                        val color = if (bullish) SignalBuyEmerald else SignalSellCrimson

                        // Volume bar
                        val volFrac = (c.volume / maxVol).toFloat().coerceIn(0.05f, 1f)
                        val barH = volAreaH * volFrac
                        drawRect(
                            color = color.copy(alpha = 0.28f),
                            topLeft = Offset(cx - bodyWidth / 2f, plotH - barH),
                            size = Size(bodyWidth, barH)
                        )

                        // Wick
                        val wickTop = priceToY(c.high)
                        val wickBot = priceToY(c.low)
                        drawLine(
                            color = color,
                            start = Offset(cx, wickTop),
                            end = Offset(cx, wickBot),
                            strokeWidth = max(1.2f, min(2.2f, stepX * 0.16f))
                        )

                        // Candle body
                        val openY = priceToY(c.open)
                        val closeY = priceToY(c.close)
                        val top = min(openY, closeY)
                        val rectH = max(2f, abs(closeY - openY))
                        drawRect(
                            color = color.copy(alpha = if (c.closed) 0.95f else 0.5f),
                            topLeft = Offset(cx - bodyWidth / 2f, top),
                            size = Size(bodyWidth, rectH)
                        )
                    }

                    // EMA 21 & EMA 50 overlays
                    if (visible.size >= 2) {
                        val ema21Path = Path()
                        val ema50Path = Path()
                        visible.indices.forEach { idx ->
                            val x = idx * stepX + stepX / 2f
                            val y21 = priceToY(ema21[idx])
                            val y50 = priceToY(ema50[idx])
                            if (idx == 0) {
                                ema21Path.moveTo(x, y21)
                                ema50Path.moveTo(x, y50)
                            } else {
                                ema21Path.lineTo(x, y21)
                                ema50Path.lineTo(x, y50)
                            }
                        }
                        drawPath(ema21Path, color = AiCyanAccent, style = Stroke(width = 2.2f, cap = StrokeCap.Round))
                        drawPath(ema50Path, color = SignalWarnAmber, style = Stroke(width = 1.8f, cap = StrokeCap.Round))
                    }

                    // Signal levels overlay
                    if (evaluation != null && evaluation.actionable) {
                        val dash = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f)
                        val slY = priceToY(evaluation.stopLoss).coerceIn(0f, priceAreaH)
                        val tp1Y = priceToY(evaluation.takeProfit1).coerceIn(0f, priceAreaH)
                        val tp2Y = priceToY(evaluation.takeProfit2).coerceIn(0f, priceAreaH)
                        drawLine(SignalSellCrimson, Offset(0f, slY), Offset(plotW, slY), strokeWidth = 2f, pathEffect = dash)
                        drawLine(SignalBuyEmerald.copy(alpha = 0.7f), Offset(0f, tp1Y), Offset(plotW, tp1Y), strokeWidth = 1.6f, pathEffect = dash)
                        drawLine(SignalBuyEmerald, Offset(0f, tp2Y), Offset(plotW, tp2Y), strokeWidth = 2f, pathEffect = dash)
                    }

                    // AI Pattern Recognition geometric overlay (Harmonics XABCD, Elliott Waves, Breakouts)
                    if (overlayPattern != null) {
                        val patColor = if (overlayPattern.isBullish) SignalBuyEmerald else SignalSellCrimson
                        val accentLine = when (overlayPattern.family) {
                            PatternFamily.HARMONIC -> AiCyanAccent
                            PatternFamily.ELLIOTT_WAVE -> SignalWarnAmber
                            PatternFamily.BREAKOUT -> patColor
                        }

                        fun globalIdxToX(globalIdx: Int): Float? {
                            val local = globalIdx - viewport.startIndex
                            if (local < -4 || local > visible.size + 4) return null
                            return (local * stepX + stepX / 2f).coerceIn(0f, plotW)
                        }

                        // 1. Trendlines (for Breakout formations / necklines / channels)
                        overlayPattern.trendLines.forEach { seg ->
                            val sx = ((seg.startIndex - viewport.startIndex) * stepX + stepX / 2f)
                            val ex = ((seg.endIndex - viewport.startIndex) * stepX + stepX / 2f)
                            if (ex >= 0f && sx <= plotW) {
                                val sy = priceToY(seg.startPrice).coerceIn(0f, priceAreaH)
                                val ey = priceToY(seg.endPrice).coerceIn(0f, priceAreaH)
                                val tColor = if (seg.isResistance) SignalSellCrimson else SignalBuyEmerald
                                drawLine(
                                    color = tColor.copy(alpha = 0.9f),
                                    start = Offset(sx.coerceIn(0f, plotW), sy),
                                    end = Offset(ex.coerceIn(0f, plotW), ey),
                                    strokeWidth = 3f,
                                    cap = StrokeCap.Round
                                )
                            }
                        }

                        // 2. Pivot sequence geometry + Harmonic shaded wings
                        val mappedPts = overlayPattern.points.mapNotNull { pt ->
                            val x = globalIdxToX(pt.candleIndex) ?: return@mapNotNull null
                            val y = priceToY(pt.price).coerceIn(2f, priceAreaH - 2f)
                            Triple(pt, Offset(x, y), pt.label)
                        }

                        if (overlayPattern.family == PatternFamily.HARMONIC && mappedPts.size >= 3) {
                            val fillWing1 = Path().apply {
                                moveTo(mappedPts[0].second.x, mappedPts[0].second.y)
                                lineTo(mappedPts[1].second.x, mappedPts[1].second.y)
                                lineTo(mappedPts[2].second.x, mappedPts[2].second.y)
                                close()
                            }
                            drawPath(fillWing1, color = accentLine.copy(alpha = 0.14f))
                            if (mappedPts.size >= 5) {
                                val fillWing2 = Path().apply {
                                    moveTo(mappedPts[2].second.x, mappedPts[2].second.y)
                                    lineTo(mappedPts[3].second.x, mappedPts[3].second.y)
                                    lineTo(mappedPts[4].second.x, mappedPts[4].second.y)
                                    close()
                                }
                                drawPath(fillWing2, color = patColor.copy(alpha = 0.18f))
                            }
                        }

                        if (mappedPts.size >= 2 && overlayPattern.family != PatternFamily.BREAKOUT) {
                            val poly = Path().apply {
                                moveTo(mappedPts[0].second.x, mappedPts[0].second.y)
                                for (i in 1 until mappedPts.size) {
                                    lineTo(mappedPts[i].second.x, mappedPts[i].second.y)
                                }
                            }
                            drawPath(
                                path = poly,
                                color = accentLine,
                                style = Stroke(width = 3.2f, cap = StrokeCap.Round)
                            )
                        }

                        // 3. Target & Invalidation projection dashed lines
                        val patDash = PathEffect.dashPathEffect(floatArrayOf(8f, 6f), 0f)
                        val t1Y = priceToY(overlayPattern.targetPrice1).coerceIn(0f, priceAreaH)
                        val invY = priceToY(overlayPattern.invalidationPrice).coerceIn(0f, priceAreaH)
                        drawLine(patColor.copy(alpha = 0.8f), Offset(0f, t1Y), Offset(plotW, t1Y), strokeWidth = 1.8f, pathEffect = patDash)
                        drawLine(SignalSellCrimson.copy(alpha = 0.65f), Offset(0f, invY), Offset(plotW, invY), strokeWidth = 1.5f, pathEffect = patDash)

                        // 4. Pivot Labels (X, A, B, C, D / 0..5 / BO)
                        val badgeStyle = TextStyle(
                            color = Color(0xFF0A0E14),
                            fontSize = 8.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                        mappedPts.forEach { (pt, pos, lbl) ->
                            val bgDot = if (lbl == "D" || lbl == "D*" || lbl == "5" || lbl == "BO" || lbl == "BD") patColor else accentLine
                            drawCircle(color = bgDot, radius = 9.dp.toPx() * 0.65f, center = pos)
                            val measuredLbl = textMeasurer.measure(lbl, style = badgeStyle)
                            drawText(
                                textLayoutResult = measuredLbl,
                                topLeft = Offset(
                                    (pos.x - measuredLbl.size.width / 2f).coerceIn(0f, plotW - measuredLbl.size.width),
                                    (pos.y - measuredLbl.size.height / 2f).coerceIn(0f, priceAreaH - measuredLbl.size.height)
                                )
                            )
                        }
                    }

                    // Crosshair for tapped candle
                    val inspIdx = inspectedLocalIndex?.takeIf { it in visible.indices }
                    if (inspIdx != null) {
                        val inspCandle = visible[inspIdx]
                        val cx = inspIdx * stepX + stepX / 2f
                        val cy = priceToY(inspCandle.close).coerceIn(0f, priceAreaH)
                        val crossDash = PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f)
                        drawLine(
                            color = AiCyanAccent.copy(alpha = 0.75f),
                            start = Offset(cx, 0f),
                            end = Offset(cx, plotH),
                            strokeWidth = 1.4f,
                            pathEffect = crossDash
                        )
                        drawLine(
                            color = AiCyanAccent.copy(alpha = 0.75f),
                            start = Offset(0f, cy),
                            end = Offset(plotW, cy),
                            strokeWidth = 1.4f,
                            pathEffect = crossDash
                        )
                        drawCircle(color = AiCyanAccent, radius = 4.dp.toPx(), center = Offset(cx, cy))
                    }

                    // Bottom X-axis time ticks (3 ticks)
                    val tickIndices = listOf(0, visible.size / 2, visible.lastIndex).distinct().filter { it in visible.indices }
                    tickIndices.forEach { tIdx ->
                        val cx = tIdx * stepX + stepX / 2f
                        val lbl = timeFormatter.format(Date(visible[tIdx].timestampMillis))
                        val measured = textMeasurer.measure(lbl, style = axisStyle)
                        val tx = (cx - measured.size.width / 2f).coerceIn(0f, max(0f, plotW - measured.size.width))
                        drawText(
                            textLayoutResult = measured,
                            topLeft = Offset(tx, plotH + 3.dp.toPx())
                        )
                    }
                }
            }

            // Responsive Pan Back / Forward & Zoom Control Strip
            ChartNavigationBar(
                viewport = viewport,
                unitLabel = "bars",
                tagPrefix = "chart",
                onJumpStart = {
                    inspectedLocalIndex = null
                    viewport = ChartViewportMath.clamp(
                        totalCount = candles.size,
                        visibleCount = viewport.visibleCount,
                        rightOffset = candles.size,
                        defaultVisible = defaultVisible
                    )
                },
                onPanBack = {
                    inspectedLocalIndex = null
                    viewport = ChartViewportMath.stepBack(viewport)
                },
                onPanForward = {
                    inspectedLocalIndex = null
                    viewport = ChartViewportMath.stepForward(viewport)
                },
                onZoomOut = {
                    inspectedLocalIndex = null
                    viewport = ChartViewportMath.zoomOut(viewport)
                },
                onZoomIn = {
                    inspectedLocalIndex = null
                    viewport = ChartViewportMath.zoomIn(viewport)
                },
                onResetLatest = {
                    inspectedLocalIndex = null
                    viewport = ChartViewportMath.resetToLatest(
                        totalCount = candles.size,
                        defaultVisible = defaultVisible
                    )
                }
            )
        }
    }
}

@Composable
fun EquityCurveChart(
    values: List<Double>,
    lineColor: Color = SignalBuyEmerald,
    title: String = "EQUITY CURVE",
    tagPrefix: String = "equity_chart",
    modifier: Modifier = Modifier
) {
    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val availableWidthDp = maxWidth.value
        val chartHeight = when {
            availableWidthDp >= 720f -> 190.dp
            availableWidthDp >= 480f -> 155.dp
            else -> 135.dp
        }
        val defaultVisible = remember(values.size, availableWidthDp) {
            if (values.isEmpty()) 0
            else min(values.size, ChartViewportMath.responsiveDefaultVisible(availableWidthDp, minVisible = 8, maxVisibleCap = 300))
        }
        var viewport by remember(values.size, title) {
            mutableStateOf(
                ChartViewportMath.clamp(
                    totalCount = values.size,
                    visibleCount = values.size.coerceAtLeast(1),
                    rightOffset = 0,
                    minVisible = 6,
                    maxVisibleCap = max(60, values.size),
                    defaultVisible = values.size.coerceAtLeast(6)
                )
            )
        }

        LaunchedEffect(values.size) {
            if (values.isNotEmpty()) {
                viewport = ChartViewportMath.clamp(
                    totalCount = values.size,
                    visibleCount = values.size,
                    rightOffset = 0,
                    minVisible = 6,
                    maxVisibleCap = max(60, values.size),
                    defaultVisible = values.size.coerceAtLeast(6)
                )
            }
        }

        val visibleValues = remember(values, viewport.startIndex, viewport.endIndex) {
            if (values.isEmpty()) emptyList()
            else values.subList(viewport.startIndex, viewport.endIndex)
        }

        val textMeasurer = rememberTextMeasurer()
        val density = LocalDensity.current
        val rightAxisWidthPx = with(density) { 54.dp.toPx() }
        val axisTextColor = MaterialTheme.colorScheme.onSurfaceVariant
        val gridColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f)
        var plotWidthPx by remember { mutableFloatStateOf(1f) }
        var dragAccumulatorPx by remember { mutableFloatStateOf(0f) }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceContainerLow, MaterialTheme.shapes.medium)
                .border(1.dp, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.medium)
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(title, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (visibleValues.isNotEmpty()) {
                    Text(
                        text = String.format(Locale.US, "%.2f", visibleValues.last()),
                        style = MaterialTheme.typography.labelMedium,
                        color = lineColor,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
            if (visibleValues.size < 2) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(chartHeight),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        "Insufficient resolved points for curve",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(chartHeight)
                        .padding(top = 4.dp)
                        .pointerInput(values.size, title) {
                            awaitEachGesture {
                                awaitFirstDown(requireUnconsumed = false)
                                var isMultiTouch = false
                                var horizontalDragLocked = false
                                var totalMoveX = 0f
                                var totalMoveY = 0f

                                while (true) {
                                    val event = awaitPointerEvent()
                                    val pressedCount = event.changes.count { it.pressed }
                                    if (pressedCount == 0) break

                                    if (pressedCount >= 2) {
                                        isMultiTouch = true
                                        val zoom = event.calculateZoom()
                                        val pan = event.calculatePan()
                                        if (abs(zoom - 1f) > 0.015f) {
                                            viewport = ChartViewportMath.zoomByScale(viewport, zoom)
                                        }
                                        if (abs(pan.x) > 1f) {
                                            dragAccumulatorPx += pan.x
                                            val pxPerPt = max(2f, plotWidthPx / viewport.visibleCount.coerceAtLeast(1))
                                            val bars = (dragAccumulatorPx / pxPerPt).toInt()
                                            if (bars != 0) {
                                                viewport = ChartViewportMath.panByBars(viewport, bars)
                                                dragAccumulatorPx -= bars * pxPerPt
                                            }
                                        }
                                        event.changes.forEach { if (it.positionChanged()) it.consume() }
                                    } else if (!isMultiTouch) {
                                        val change = event.changes.firstOrNull() ?: break
                                        val delta = change.position - change.previousPosition
                                        totalMoveX += delta.x
                                        totalMoveY += delta.y

                                        if (!horizontalDragLocked && (abs(totalMoveX) > 10f || abs(totalMoveY) > 10f)) {
                                            if (abs(totalMoveX) > abs(totalMoveY) * 1.1f) {
                                                horizontalDragLocked = true
                                            } else {
                                                break
                                            }
                                        }

                                        if (horizontalDragLocked && abs(delta.x) > 0.5f) {
                                            dragAccumulatorPx += delta.x
                                            val pxPerPt = max(2f, plotWidthPx / viewport.visibleCount.coerceAtLeast(1))
                                            val bars = (dragAccumulatorPx / pxPerPt).toInt()
                                            if (bars != 0) {
                                                viewport = ChartViewportMath.panByBars(viewport, bars)
                                                dragAccumulatorPx -= bars * pxPerPt
                                            }
                                            change.consume()
                                        }
                                    }
                                }
                            }
                        }
                ) {
                    val plotW = max(20f, size.width - rightAxisWidthPx)
                    plotWidthPx = plotW
                    val minV = visibleValues.minOrNull() ?: 0.0
                    val maxV = visibleValues.maxOrNull() ?: 1.0
                    val range = max(maxV - minV, 1e-6)
                    val stepX = plotW / (visibleValues.size - 1).coerceAtLeast(1)

                    val axisStyle = TextStyle(
                        color = axisTextColor,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Medium
                    )

                    // Grid + Y labels
                    for (g in 0..2) {
                        val frac = g / 2f
                        val y = size.height * frac
                        val vAtLine = maxV - frac * (maxV - minV)
                        drawLine(gridColor, Offset(0f, y), Offset(plotW, y), strokeWidth = 1f)
                        val lbl = if (abs(vAtLine) >= 1000.0) String.format(Locale.US, "%.0f", vAtLine)
                        else String.format(Locale.US, "%.2f", vAtLine)
                        val measured = textMeasurer.measure(lbl, style = axisStyle)
                        val ty = (y - measured.size.height / 2f).coerceIn(0f, max(0f, size.height - measured.size.height))
                        drawText(measured, topLeft = Offset(plotW + 4.dp.toPx(), ty))
                    }

                    val linePath = Path()
                    val fillPath = Path()
                    visibleValues.forEachIndexed { idx, v ->
                        val x = idx * stepX
                        val y = (size.height - ((v - minV) / range) * size.height).toFloat()
                        if (idx == 0) {
                            linePath.moveTo(x, y)
                            fillPath.moveTo(x, size.height)
                            fillPath.lineTo(x, y)
                        } else {
                            linePath.lineTo(x, y)
                            fillPath.lineTo(x, y)
                        }
                    }
                    fillPath.lineTo(plotW, size.height)
                    fillPath.close()

                    drawPath(
                        path = fillPath,
                        brush = Brush.verticalGradient(
                            listOf(lineColor.copy(alpha = 0.28f), Color.Transparent)
                        )
                    )
                    drawPath(
                        path = linePath,
                        color = lineColor,
                        style = Stroke(width = 3f, cap = StrokeCap.Round)
                    )
                }

                if (values.size >= 8) {
                    ChartNavigationBar(
                        viewport = viewport,
                        unitLabel = "pts",
                        tagPrefix = tagPrefix,
                        onJumpStart = {
                            viewport = ChartViewportMath.clamp(
                                totalCount = values.size,
                                visibleCount = viewport.visibleCount,
                                rightOffset = values.size,
                                minVisible = 6,
                                maxVisibleCap = max(60, values.size),
                                defaultVisible = defaultVisible.coerceAtLeast(6)
                            )
                        },
                        onPanBack = { viewport = ChartViewportMath.stepBack(viewport) },
                        onPanForward = { viewport = ChartViewportMath.stepForward(viewport) },
                        onZoomOut = { viewport = ChartViewportMath.zoomOut(viewport) },
                        onZoomIn = { viewport = ChartViewportMath.zoomIn(viewport) },
                        onResetLatest = {
                            viewport = ChartViewportMath.clamp(
                                totalCount = values.size,
                                visibleCount = values.size,
                                rightOffset = 0,
                                minVisible = 6,
                                maxVisibleCap = max(60, values.size),
                                defaultVisible = values.size.coerceAtLeast(6)
                            )
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun ChartNavigationBar(
    viewport: ChartViewportState,
    unitLabel: String,
    tagPrefix: String,
    onJumpStart: () -> Unit,
    onPanBack: () -> Unit,
    onPanForward: () -> Unit,
    onZoomOut: () -> Unit,
    onZoomIn: () -> Unit,
    onResetLatest: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(8.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 6.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ChartControlIconButton(
                icon = Icons.Default.FirstPage,
                contentDescription = "Jump to oldest",
                enabled = viewport.canPanBack,
                tag = "${tagPrefix}_jump_oldest",
                onClick = onJumpStart
            )
            ChartControlIconButton(
                icon = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                contentDescription = "Move back",
                enabled = viewport.canPanBack,
                tag = "${tagPrefix}_pan_back",
                onClick = onPanBack
            )
            ChartControlIconButton(
                icon = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = "Move forward",
                enabled = viewport.canPanForward,
                tag = "${tagPrefix}_pan_forward",
                onClick = onPanForward
            )
            ChartControlIconButton(
                icon = Icons.Default.LastPage,
                contentDescription = "Jump to latest",
                enabled = viewport.canPanForward,
                tag = "${tagPrefix}_jump_latest",
                onClick = onResetLatest
            )

            Spacer(Modifier.width(4.dp))

            ChartControlIconButton(
                icon = Icons.Default.ZoomOut,
                contentDescription = "Zoom out",
                enabled = viewport.canZoomOut,
                tag = "${tagPrefix}_zoom_out",
                onClick = onZoomOut
            )
            ChartControlIconButton(
                icon = Icons.Default.ZoomIn,
                contentDescription = "Zoom in",
                enabled = viewport.canZoomIn,
                tag = "${tagPrefix}_zoom_in",
                onClick = onZoomIn
            )
            ChartControlIconButton(
                icon = Icons.Default.Refresh,
                contentDescription = "Reset chart view",
                enabled = !viewport.isPinnedToLatest || viewport.visibleCount != viewport.defaultVisible,
                tag = "${tagPrefix}_reset_latest",
                onClick = onResetLatest
            )

            Spacer(Modifier.width(4.dp))
            Text(
                text = "${viewport.startIndex + 1}-${viewport.endIndex}/${viewport.totalCount} $unitLabel • ${String.format(Locale.US, "%.1fx", viewport.zoomFactor)}",
                style = MaterialTheme.typography.labelSmall,
                color = if (viewport.isPinnedToLatest) MaterialTheme.colorScheme.onSurfaceVariant else AiCyanAccent
            )
        }
    }
}

@Composable
private fun ChartControlIconButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    enabled: Boolean,
    tag: String,
    onClick: () -> Unit
) {
    FilledTonalIconButton(
        onClick = onClick,
        enabled = enabled,
        colors = IconButtonDefaults.filledTonalIconButtonColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            contentColor = AiCyanAccent,
            disabledContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
        ),
        modifier = Modifier
            .size(48.dp)
            .testTag(tag)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            modifier = Modifier.size(18.dp)
        )
    }
}

fun fmtChartPrice(price: Double): String = when {
    price >= 1000.0 -> String.format(Locale.US, "%.2f", price)
    price >= 10.0 -> String.format(Locale.US, "%.3f", price)
    else -> String.format(Locale.US, "%.5f", price)
}
