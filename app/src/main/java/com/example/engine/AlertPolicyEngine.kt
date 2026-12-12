package com.example.engine

import com.example.model.IndicatorSnapshot
import com.example.model.MarketCategory
import com.example.model.SignalEvaluation
import com.example.model.UserProfile
import java.util.Locale

enum class AudioAlertTone(
    val code: String,
    val label: String,
    val description: String
) {
    SONAR_PING("SONAR_PING", "Sonar Ping", "Clean institutional two-tone ping"),
    CHIME_PULSE("CHIME_PULSE", "Chime Pulse", "Rising harmonic major triad"),
    TERMINAL_BELL("TERMINAL_BELL", "Terminal Bell", "Crisp trading desk bell resonance"),
    URGENT_ALERT("URGENT_ALERT", "Urgent Siren", "High-urgency double pulse for spikes");

    companion object {
        fun fromCode(raw: String?): AudioAlertTone =
            entries.firstOrNull { it.code.equals(raw, ignoreCase = true) } ?: SONAR_PING
    }
}

data class SignalAlertDecision(
    val marketEnabled: Boolean,
    val shouldNotifyInApp: Boolean,
    val shouldPushNotification: Boolean,
    val shouldPlayAudio: Boolean,
    val reason: String
)

data class VolatilityAlertDecision(
    val marketEnabled: Boolean,
    val event: RiskEngine.VolatilityAlertEvent?,
    val shouldNotifyInApp: Boolean,
    val shouldPushNotification: Boolean,
    val shouldPlayAudio: Boolean,
    val reason: String
)

object AlertPolicyEngine {

    fun isMarketEnabled(category: MarketCategory, profile: UserProfile): Boolean = when (category) {
        MarketCategory.FOREX -> profile.alertForexEnabled
        MarketCategory.CRYPTO -> profile.alertCryptoEnabled
        MarketCategory.STOCK -> profile.alertStocksEnabled
    }

    fun evaluateSignalAlert(
        evaluation: SignalEvaluation,
        profile: UserProfile
    ): SignalAlertDecision {
        if (!evaluation.actionable) {
            return SignalAlertDecision(
                marketEnabled = isMarketEnabled(evaluation.category, profile),
                shouldNotifyInApp = false,
                shouldPushNotification = false,
                shouldPlayAudio = false,
                reason = "Setup is WAIT / non-actionable"
            )
        }
        val marketEnabled = isMarketEnabled(evaluation.category, profile)
        if (!marketEnabled) {
            return SignalAlertDecision(
                marketEnabled = false,
                shouldNotifyInApp = false,
                shouldPushNotification = false,
                shouldPlayAudio = false,
                reason = "${evaluation.category.label} alerts disabled"
            )
        }
        if (!profile.notifyNewSignal) {
            return SignalAlertDecision(
                marketEnabled = true,
                shouldNotifyInApp = false,
                shouldPushNotification = false,
                shouldPlayAudio = false,
                reason = "Signal notifications disabled"
            )
        }

        val meetsRr = evaluation.riskRewardRatio >= profile.minSignalRrForAlert
        val meetsPushConf = evaluation.confidenceScore >= profile.minSignalConfidenceForPush
        val meetsAudioConf = evaluation.confidenceScore >= profile.minSignalConfidenceForAudio

        val pushAllowed = meetsRr && meetsPushConf
        val audioAllowed = profile.audioSignalAlertEnabled && meetsRr && meetsAudioConf

        val reason = when {
            !meetsRr -> "R:R ${String.format(Locale.US, "%.2f", evaluation.riskRewardRatio)} below min ${String.format(Locale.US, "%.2f", profile.minSignalRrForAlert)}"
            !meetsPushConf -> "Confidence ${evaluation.confidenceScore} below push threshold ${profile.minSignalConfidenceForPush}"
            audioAllowed -> "Qualified for push & audio alert"
            else -> "Qualified for push alert (audio threshold ${profile.minSignalConfidenceForAudio})"
        }

        return SignalAlertDecision(
            marketEnabled = true,
            shouldNotifyInApp = pushAllowed,
            shouldPushNotification = pushAllowed,
            shouldPlayAudio = audioAllowed,
            reason = reason
        )
    }

    fun evaluateVolatilityAlert(
        symbol: String,
        category: MarketCategory,
        snapshot: IndicatorSnapshot,
        profile: UserProfile
    ): VolatilityAlertDecision {
        val marketEnabled = isMarketEnabled(category, profile)
        if (!marketEnabled) {
            return VolatilityAlertDecision(
                marketEnabled = false,
                event = null,
                shouldNotifyInApp = false,
                shouldPushNotification = false,
                shouldPlayAudio = false,
                reason = "${category.label} volatility alerts disabled"
            )
        }
        val event = RiskEngine.evaluateVolatilityThreshold(symbol, snapshot, profile)
        if (event == null) {
            return VolatilityAlertDecision(
                marketEnabled = true,
                event = null,
                shouldNotifyInApp = false,
                shouldPushNotification = false,
                shouldPlayAudio = false,
                reason = "Within normal ATR & Bollinger thresholds"
            )
        }
        if (!profile.notifyVolatilityAlert) {
            return VolatilityAlertDecision(
                marketEnabled = true,
                event = event,
                shouldNotifyInApp = false,
                shouldPushNotification = false,
                shouldPlayAudio = false,
                reason = "Volatility push alerts disabled"
            )
        }
        return VolatilityAlertDecision(
            marketEnabled = true,
            event = event,
            shouldNotifyInApp = true,
            shouldPushNotification = true,
            shouldPlayAudio = profile.audioVolatilityAlertEnabled,
            reason = event.summary
        )
    }

    fun activeFilteredVolatilityAlerts(
        evaluations: Map<String, SignalEvaluation>,
        profile: UserProfile
    ): List<RiskEngine.VolatilityAlertEvent> = evaluations.values
        .filter { isMarketEnabled(it.category, profile) }
        .mapNotNull { RiskEngine.evaluateVolatilityThreshold(it.symbol, it.indicatorSnapshot, profile) }
        .sortedByDescending { maxOf(it.atrExpansionRatio, it.bbExpansionRatio) }
}
