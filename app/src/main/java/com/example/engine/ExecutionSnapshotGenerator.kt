package com.example.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Typeface
import android.net.Uri
import android.util.Base64
import com.example.model.Candle
import java.io.ByteArrayOutputStream
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

object ExecutionSnapshotGenerator {

    private const val SNAP_WIDTH = 640
    private const val SNAP_HEIGHT = 340
    private const val MAX_PICKER_WIDTH = 720
    private const val MAX_BASE64_LEN = 320_000

    /**
     * Renders an annotated institutional execution chart snapshot (candlesticks + Entry/SL/TP/Exit levels)
     * directly onto an Android Bitmap and returns compact JPEG Base64 suitable for Firestore sync and Gemini Vision.
     */
    fun renderExecutionSnapshotBase64(
        symbol: String,
        direction: String,
        timeframe: String,
        entryPrice: Double,
        exitPrice: Double?,
        stopLoss: Double,
        takeProfit: Double,
        candles: List<Candle>,
        outcomeLabel: String
    ): String? {
        return runCatching {
            val bitmap = Bitmap.createBitmap(SNAP_WIDTH, SNAP_HEIGHT, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)

            // Dark obsidian background
            canvas.drawColor(Color.parseColor("#0B1018"))

            val gridPaint = Paint().apply {
                color = Color.parseColor("#1D2636")
                strokeWidth = 1f
            }
            val padLeft = 24f
            val padRight = 130f
            val padTop = 52f
            val padBottom = 34f
            val chartW = SNAP_WIDTH - padLeft - padRight
            val chartH = SNAP_HEIGHT - padTop - padBottom

            // Subtle horizontal grid lines
            for (i in 0..4) {
                val y = padTop + chartH * (i / 4f)
                canvas.drawLine(padLeft, y, SNAP_WIDTH - padRight, y, gridPaint)
            }

            // Header bar
            val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#E6EDF3")
                textSize = 20f
                typeface = Typeface.DEFAULT_BOLD
            }
            val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#00E5FF")
                textSize = 14f
                typeface = Typeface.MONOSPACE
            }
            canvas.drawText("$symbol • $direction ($timeframe)", padLeft, 28f, titlePaint)
            canvas.drawText("STATUS: $outcomeLabel", SNAP_WIDTH - 210f, 28f, subPaint)

            val visibleCandles = candles.takeLast(55)
            val levelValues = buildList {
                if (entryPrice > 0.0) add(entryPrice)
                if (stopLoss > 0.0) add(stopLoss)
                if (takeProfit > 0.0) add(takeProfit)
                if (exitPrice != null && exitPrice > 0.0) add(exitPrice)
            }
            val rawMin = min(
                visibleCandles.minOfOrNull { it.low } ?: entryPrice,
                levelValues.minOrNull() ?: entryPrice
            )
            val rawMax = max(
                visibleCandles.maxOfOrNull { it.high } ?: entryPrice,
                levelValues.maxOrNull() ?: entryPrice
            )
            val span = (rawMax - rawMin).coerceAtLeast((entryPrice * 0.002).coerceAtLeast(0.0001))
            val minPrice = rawMin - span * 0.08
            val maxPrice = rawMax + span * 0.08
            val totalRange = (maxPrice - minPrice).coerceAtLeast(0.0001)

            fun priceToY(p: Double): Float {
                val frac = ((p - minPrice) / totalRange).toFloat().coerceIn(0f, 1f)
                return padTop + chartH * (1f - frac)
            }

            // Draw candlesticks if available
            if (visibleCandles.isNotEmpty()) {
                val stepW = chartW / visibleCandles.size.coerceAtLeast(1)
                val bodyW = (stepW * 0.62f).coerceIn(3f, 14f)
                val bullPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#00E676") }
                val bearPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#FF5252") }

                visibleCandles.forEachIndexed { idx, c ->
                    val cx = padLeft + idx * stepW + stepW * 0.5f
                    val p = if (c.close >= c.open) bullPaint else bearPaint
                    p.strokeWidth = 2f
                    canvas.drawLine(cx, priceToY(c.high), cx, priceToY(c.low), p)
                    val topY = min(priceToY(c.open), priceToY(c.close))
                    val botY = max(priceToY(c.open), priceToY(c.close)).coerceAtLeast(topY + 2f)
                    canvas.drawRect(cx - bodyW * 0.5f, topY, cx + bodyW * 0.5f, botY, p)
                }
            }

            // Overlay Entry / SL / TP / Exit lines
            fun drawLevelLine(price: Double, label: String, colorHex: String, dashed: Boolean) {
                if (price <= 0.0) return
                val y = priceToY(price)
                val col = Color.parseColor(colorHex)
                val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = col
                    strokeWidth = 2.2f
                    if (dashed) pathEffect = DashPathEffect(floatArrayOf(10f, 6f), 0f)
                }
                canvas.drawLine(padLeft, y, SNAP_WIDTH - padRight, y, linePaint)

                val tagPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = col
                    textSize = 13f
                    typeface = Typeface.MONOSPACE
                }
                val pTxt = if (price >= 100.0) String.format(Locale.US, "%.2f", price)
                else String.format(Locale.US, "%.4f", price)
                canvas.drawText("$label $pTxt", SNAP_WIDTH - padRight + 6f, y + 4f, tagPaint)
            }

            drawLevelLine(takeProfit, "TP", "#00E676", dashed = true)
            drawLevelLine(entryPrice, "IN", "#00E5FF", dashed = false)
            drawLevelLine(stopLoss, "SL", "#FF5252", dashed = true)
            if (exitPrice != null && exitPrice > 0.0) {
                drawLevelLine(exitPrice, "OUT", "#FFB300", dashed = false)
            }

            // Footer watermark
            val footPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#8B949E")
                textSize = 11f
            }
            canvas.drawText("GODMODE AI AUTO EXECUTION SNAPSHOT", padLeft, SNAP_HEIGHT - 10f, footPaint)

            compressBitmapToBase64(bitmap)
        }.getOrNull()
    }

    /**
     * Reads a screenshot selected via Android Photo Picker (zero storage permission required),
     * downscales cleanly, compresses as JPEG, and returns Base64 string.
     */
    fun encodeUriToCompressedBase64(context: Context, uri: Uri): String? {
        return runCatching {
            val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, boundsOpts)
            }
            val origW = boundsOpts.outWidth
            var sample = 1
            if (origW > MAX_PICKER_WIDTH) {
                while (origW / (sample * 2) >= MAX_PICKER_WIDTH) {
                    sample *= 2
                }
            }
            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
            val decoded = context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, decodeOpts)
            } ?: return null

            val scaled = if (decoded.width > MAX_PICKER_WIDTH) {
                val targetH = ((decoded.height.toFloat() / decoded.width) * MAX_PICKER_WIDTH).toInt().coerceAtLeast(120)
                Bitmap.createScaledBitmap(decoded, MAX_PICKER_WIDTH, targetH, true)
            } else {
                decoded
            }
            compressBitmapToBase64(scaled)
        }.getOrNull()
    }

    fun compressBitmapToBase64(bitmap: Bitmap): String? {
        var quality = 74
        while (quality >= 35) {
            val baos = ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.JPEG, quality, baos)
            val b64 = Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)
            if (b64.length <= MAX_BASE64_LEN) return b64
            quality -= 12
        }
        return null
    }

    fun decodeBase64Bitmap(base64: String?): Bitmap? {
        if (base64.isNullOrBlank()) return null
        return runCatching {
            val bytes = Base64.decode(base64, Base64.DEFAULT)
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        }.getOrNull()
    }

    /**
     * Renders a crisp annotated chart bitmap overlaid with a detected Harmonic, Elliott Wave,
     * or Breakout pattern so Gemini Vision can visually audit the price structure.
     */
    fun renderPatternBitmap(
        candles: List<Candle>,
        pattern: DetectedPattern
    ): Bitmap? {
        return runCatching {
            if (candles.isEmpty()) return null
            val bitmap = Bitmap.createBitmap(SNAP_WIDTH, SNAP_HEIGHT, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            canvas.drawColor(Color.parseColor("#0B1018"))

            val padLeft = 20f
            val padRight = 120f
            val padTop = 52f
            val padBottom = 30f
            val chartW = SNAP_WIDTH - padLeft - padRight
            val chartH = SNAP_HEIGHT - padTop - padBottom

            val minAnchor = pattern.points.minOfOrNull { it.candleIndex } ?: max(0, candles.size - 60)
            val startIdx = max(0, min(candles.size - 50, minAnchor - 4))
            val visible = candles.subList(startIdx, candles.size)
            if (visible.isEmpty()) return null

            val rawMin = min(visible.minOf { it.low }, min(pattern.invalidationPrice, pattern.targetPrice1))
            val rawMax = max(visible.maxOf { it.high }, max(pattern.invalidationPrice, pattern.targetPrice1))
            val span = (rawMax - rawMin).coerceAtLeast(pattern.currentPrice * 0.002)
            val lo = rawMin - span * 0.08
            val hi = rawMax + span * 0.08
            val range = (hi - lo).coerceAtLeast(1e-6)

            fun priceToY(p: Double): Float {
                val frac = ((p - lo) / range).toFloat().coerceIn(0f, 1f)
                return padTop + chartH * (1f - frac)
            }

            val gridPaint = Paint().apply { color = Color.parseColor("#1D2636"); strokeWidth = 1f }
            for (i in 0..3) {
                val y = padTop + chartH * (i / 3f)
                canvas.drawLine(padLeft, y, SNAP_WIDTH - padRight, y, gridPaint)
            }

            val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#E6EDF3")
                textSize = 18f
                typeface = Typeface.DEFAULT_BOLD
            }
            val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor(if (pattern.isBullish) "#00E676" else "#FF5252")
                textSize = 14f
                typeface = Typeface.MONOSPACE
            }
            canvas.drawText("${pattern.symbol} • ${pattern.name}", padLeft, 26f, titlePaint)
            canvas.drawText("${pattern.confidenceScore}% • ${pattern.stage.label}", SNAP_WIDTH - 210f, 26f, subPaint)

            val stepW = chartW / visible.size.coerceAtLeast(1)
            val bodyW = (stepW * 0.6f).coerceIn(2.5f, 12f)
            val bullPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#00E676") }
            val bearPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#FF5252") }
            visible.forEachIndexed { idx, c ->
                val cx = padLeft + idx * stepW + stepW * 0.5f
                val p = if (c.close >= c.open) bullPaint else bearPaint
                p.strokeWidth = 1.6f
                canvas.drawLine(cx, priceToY(c.high), cx, priceToY(c.low), p)
                val topY = min(priceToY(c.open), priceToY(c.close))
                val botY = max(priceToY(c.open), priceToY(c.close)).coerceAtLeast(topY + 2f)
                canvas.drawRect(cx - bodyW * 0.5f, topY, cx + bodyW * 0.5f, botY, p)
            }

            // Draw trendlines & pivot poly
            val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#00E5FF")
                strokeWidth = 3f
                style = Paint.Style.STROKE
            }
            pattern.trendLines.forEach { seg ->
                val sx = padLeft + (seg.startIndex - startIdx) * stepW + stepW * 0.5f
                val ex = padLeft + (seg.endIndex - startIdx) * stepW + stepW * 0.5f
                val tPaint = Paint(accentPaint).apply {
                    color = Color.parseColor(if (seg.isResistance) "#FF5252" else "#00E676")
                }
                canvas.drawLine(sx, priceToY(seg.startPrice), ex, priceToY(seg.endPrice), tPaint)
            }
            if (pattern.points.size >= 2 && pattern.family != PatternFamily.BREAKOUT) {
                val path = android.graphics.Path()
                pattern.points.forEachIndexed { i, pt ->
                    val px = padLeft + (pt.candleIndex - startIdx) * stepW + stepW * 0.5f
                    val py = priceToY(pt.price)
                    if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
                }
                canvas.drawPath(path, accentPaint)
            }

            // Pivot markers
            val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#FFB300") }
            val lblPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#FFFFFF")
                textSize = 13f
                typeface = Typeface.DEFAULT_BOLD
            }
            pattern.points.forEach { pt ->
                val px = padLeft + (pt.candleIndex - startIdx) * stepW + stepW * 0.5f
                val py = priceToY(pt.price)
                canvas.drawCircle(px, py, 6f, dotPaint)
                canvas.drawText(pt.label, px + 6f, py - 6f, lblPaint)
            }

            // Key Target & Invalidation labels
            val lvlPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                textSize = 12f
                typeface = Typeface.MONOSPACE
            }
            val t1y = priceToY(pattern.targetPrice1)
            lvlPaint.color = Color.parseColor("#00E676")
            canvas.drawLine(padLeft, t1y, SNAP_WIDTH - padRight, t1y, Paint(lvlPaint).apply { strokeWidth = 1.6f })
            canvas.drawText("T1", SNAP_WIDTH - padRight + 6f, t1y + 4f, lvlPaint)

            val invY = priceToY(pattern.invalidationPrice)
            lvlPaint.color = Color.parseColor("#FF5252")
            canvas.drawLine(padLeft, invY, SNAP_WIDTH - padRight, invY, Paint(lvlPaint).apply { strokeWidth = 1.6f })
            canvas.drawText("INV", SNAP_WIDTH - padRight + 6f, invY + 4f, lvlPaint)

            bitmap
        }.getOrNull()
    }
}
