package com.example.engine

import com.example.model.Candle
import com.example.model.SignalDirection
import com.example.model.SignalStatus
import com.example.model.TradingSignal
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

object OutcomeTracker {

    data class OutcomeResolution(
        val signalId: String,
        val updatedStatus: SignalStatus,
        val exitPrice: Double?,
        val realizedPnlPct: Double,
        val achievedRiskReward: Double,
        val mfePct: Double,
        val maePct: Double,
        val timeToTargetMinutes: Long?,
        val timeToStopMinutes: Long?,
        val resolvedAtMillis: Long?,
        val appendedAuditEntries: List<String>,
        val changed: Boolean
    )

    /**
     * Evaluates an open/partially-resolved signal against subsequent closed market candles.
     * Conservative intra-candle convention: if BOTH SL and a TP level are touched inside the same
     * candle, STOP_LOSS_HIT takes precedence unless finer-grained sub-candle data proves otherwise.
     */
    fun evaluateOutcome(
        signal: TradingSignal,
        subsequentCandles: List<Candle>,
        nowMillis: Long = System.currentTimeMillis()
    ): OutcomeResolution {
        val currentStatus = signal.signalStatus
        if (currentStatus.terminal || signal.entryPrice <= 0.0) {
            return OutcomeResolution(
                signalId = signal.id,
                updatedStatus = currentStatus,
                exitPrice = signal.exitPrice,
                realizedPnlPct = signal.realizedPnlPct,
                achievedRiskReward = signal.achievedRiskReward,
                mfePct = signal.mfePct,
                maePct = signal.maePct,
                timeToTargetMinutes = signal.timeToTargetMinutes,
                timeToStopMinutes = signal.timeToStopMinutes,
                resolvedAtMillis = signal.resolvedAtMillis,
                appendedAuditEntries = emptyList(),
                changed = false
            )
        }

        val relevant = subsequentCandles
            .filter { it.closed && it.timestampMillis >= signal.generatedAtMillis }
            .sortedBy { it.timestampMillis }

        var status = currentStatus
        var exitPrice = signal.exitPrice
        var pnlPct = signal.realizedPnlPct
        var achievedR = signal.achievedRiskReward
        var mfePct = signal.mfePct
        var maePct = signal.maePct
        var timeToTarget = signal.timeToTargetMinutes
        var timeToStop = signal.timeToStopMinutes
        var resolvedAt = signal.resolvedAtMillis
        val newAudit = mutableListOf<String>()

        val isBuy = signal.signalDirection == SignalDirection.BUY
        val riskDist = max(abs(signal.entryPrice - signal.stopLoss), signal.entryPrice * 0.0001)

        for (c in relevant) {
            if (status.terminal) break

            val favorableMovePct = if (isBuy) {
                ((c.high - signal.entryPrice) / signal.entryPrice) * 100.0
            } else {
                ((signal.entryPrice - c.low) / signal.entryPrice) * 100.0
            }
            val adverseMovePct = if (isBuy) {
                ((c.low - signal.entryPrice) / signal.entryPrice) * 100.0
            } else {
                ((signal.entryPrice - c.high) / signal.entryPrice) * 100.0
            }

            mfePct = max(mfePct, favorableMovePct)
            maePct = min(maePct, adverseMovePct)

            val slHit = if (isBuy) c.low <= signal.stopLoss else c.high >= signal.stopLoss
            val tp1Hit = if (isBuy) c.high >= signal.takeProfit1 else c.low <= signal.takeProfit1
            val tp2Hit = if (isBuy) c.high >= signal.takeProfit2 else c.low <= signal.takeProfit2
            val tp3Hit = if (isBuy) c.high >= signal.takeProfit3 else c.low <= signal.takeProfit3
            val elapsedMins = max(1L, (c.timestampMillis - signal.generatedAtMillis) / 60_000L)

            // Conservative tie-breaker: SL takes priority if touched in the same candle as an unreached TP
            if (slHit && status == SignalStatus.OPEN) {
                status = SignalStatus.STOP_LOSS_HIT
                exitPrice = signal.stopLoss
                pnlPct = -abs(signal.entryPrice - signal.stopLoss) / signal.entryPrice * 100.0
                achievedR = -1.0
                timeToStop = elapsedMins
                resolvedAt = c.timestampMillis
                newAudit += "${isoTime(c.timestampMillis)}: STOP_LOSS_HIT @ ${fmtPrice(signal.stopLoss)}"
                break
            }

            if (tp3Hit && status != SignalStatus.TP3_HIT) {
                status = SignalStatus.TP3_HIT
                exitPrice = signal.takeProfit3
                pnlPct = abs(signal.takeProfit3 - signal.entryPrice) / signal.entryPrice * 100.0
                achievedR = abs(signal.takeProfit3 - signal.entryPrice) / riskDist
                if (timeToTarget == null) timeToTarget = elapsedMins
                resolvedAt = c.timestampMillis
                newAudit += "${isoTime(c.timestampMillis)}: TP3_HIT @ ${fmtPrice(signal.takeProfit3)}"
                break
            }

            if (tp2Hit && (status == SignalStatus.OPEN || status == SignalStatus.TP1_HIT)) {
                status = SignalStatus.TP2_HIT
                exitPrice = signal.takeProfit2
                pnlPct = abs(signal.takeProfit2 - signal.entryPrice) / signal.entryPrice * 100.0
                achievedR = abs(signal.takeProfit2 - signal.entryPrice) / riskDist
                if (timeToTarget == null) timeToTarget = elapsedMins
                resolvedAt = c.timestampMillis
                newAudit += "${isoTime(c.timestampMillis)}: TP2_HIT @ ${fmtPrice(signal.takeProfit2)}"
            } else if (tp1Hit && status == SignalStatus.OPEN) {
                status = SignalStatus.TP1_HIT
                exitPrice = signal.takeProfit1
                pnlPct = abs(signal.takeProfit1 - signal.entryPrice) / signal.entryPrice * 100.0
                achievedR = abs(signal.takeProfit1 - signal.entryPrice) / riskDist
                if (timeToTarget == null) timeToTarget = elapsedMins
                resolvedAt = c.timestampMillis
                newAudit += "${isoTime(c.timestampMillis)}: TP1_HIT @ ${fmtPrice(signal.takeProfit1)}"
            }

            // If TP1/TP2 was hit earlier and later candle hits SL before TP3:
            if (slHit && (status == SignalStatus.TP1_HIT || status == SignalStatus.TP2_HIT)) {
                status = SignalStatus.STOP_LOSS_HIT
                exitPrice = signal.stopLoss
                pnlPct = -abs(signal.entryPrice - signal.stopLoss) / signal.entryPrice * 100.0
                achievedR = -1.0
                timeToStop = elapsedMins
                resolvedAt = c.timestampMillis
                newAudit += "${isoTime(c.timestampMillis)}: STOP_LOSS_HIT @ ${fmtPrice(signal.stopLoss)}"
                break
            }
        }

        // Check expiration if still OPEN
        val expiryMillis = signal.generatedAtMillis + signal.validityMinutes * 60_000L
        if (status == SignalStatus.OPEN && nowMillis >= expiryMillis) {
            status = SignalStatus.EXPIRED
            val lastClose = relevant.lastOrNull()?.close ?: signal.entryPrice
            exitPrice = lastClose
            pnlPct = if (isBuy) {
                ((lastClose - signal.entryPrice) / signal.entryPrice) * 100.0
            } else {
                ((signal.entryPrice - lastClose) / signal.entryPrice) * 100.0
            }
            achievedR = ((if (isBuy) lastClose - signal.entryPrice else signal.entryPrice - lastClose) / riskDist)
            resolvedAt = nowMillis
            newAudit += "${isoTime(nowMillis)}: EXPIRED @ ${fmtPrice(lastClose)}"
        }

        val changed = status != currentStatus ||
            abs(mfePct - signal.mfePct) > 0.01 ||
            abs(maePct - signal.maePct) > 0.01 ||
            newAudit.isNotEmpty()

        return OutcomeResolution(
            signalId = signal.id,
            updatedStatus = status,
            exitPrice = exitPrice,
            realizedPnlPct = pnlPct,
            achievedRiskReward = achievedR,
            mfePct = mfePct,
            maePct = maePct,
            timeToTargetMinutes = timeToTarget,
            timeToStopMinutes = timeToStop,
            resolvedAtMillis = resolvedAt,
            appendedAuditEntries = newAudit,
            changed = changed
        )
    }

    private fun isoTime(millis: Long): String {
        val sdf = SimpleDateFormat("MM-dd HH:mm", Locale.US)
        sdf.timeZone = TimeZone.getTimeZone("UTC")
        return sdf.format(Date(millis)) + "Z"
    }

    private fun fmtPrice(p: Double): String =
        if (p >= 100) String.format(Locale.US, "%.2f", p) else String.format(Locale.US, "%.5f", p)
}
