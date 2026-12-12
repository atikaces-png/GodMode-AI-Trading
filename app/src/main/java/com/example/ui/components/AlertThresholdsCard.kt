package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.engine.AudioAlertTone
import com.example.engine.RiskEngine
import com.example.model.UserProfile
import com.example.ui.theme.AiCyanAccent
import com.example.ui.theme.SignalBuyEmerald
import com.example.ui.theme.SignalWarnAmber
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun AlertThresholdsCard(
    profile: UserProfile,
    volatilityAlerts: List<RiskEngine.VolatilityAlertEvent>,
    onUpdateProfile: (Map<String, Any>) -> Unit,
    onPreviewTone: (AudioAlertTone, Int) -> Unit,
    onTestAlert: (Boolean) -> Unit
) {
    var forexEnabled by remember(profile.alertForexEnabled) { mutableStateOf(profile.alertForexEnabled) }
    var cryptoEnabled by remember(profile.alertCryptoEnabled) { mutableStateOf(profile.alertCryptoEnabled) }
    var stocksEnabled by remember(profile.alertStocksEnabled) { mutableStateOf(profile.alertStocksEnabled) }

    var pushConf by remember(profile.minSignalConfidenceForPush) {
        mutableIntStateOf(profile.minSignalConfidenceForPush.toInt().coerceIn(50, 98))
    }
    var audioConf by remember(profile.minSignalConfidenceForAudio) {
        mutableIntStateOf(profile.minSignalConfidenceForAudio.toInt().coerceIn(50, 98))
    }
    var minRr by remember(profile.minSignalRrForAlert) {
        mutableFloatStateOf(profile.minSignalRrForAlert.toFloat().coerceIn(1.0f, 5.0f))
    }

    var atrInput by remember(profile.atrExpansionThreshold) {
        mutableStateOf(String.format(Locale.US, "%.2f", profile.atrExpansionThreshold))
    }
    var bbInput by remember(profile.bbExpansionThreshold) {
        mutableStateOf(String.format(Locale.US, "%.2f", profile.bbExpansionThreshold))
    }

    var audioSignalEnabled by remember(profile.audioSignalAlertEnabled) {
        mutableStateOf(profile.audioSignalAlertEnabled)
    }
    var audioVolEnabled by remember(profile.audioVolatilityAlertEnabled) {
        mutableStateOf(profile.audioVolatilityAlertEnabled)
    }
    var selectedTone by remember(profile.audioAlertTone) {
        mutableStateOf(AudioAlertTone.fromCode(profile.audioAlertTone))
    }
    var volumePct by remember(profile.audioAlertVolumePct) {
        mutableIntStateOf(profile.audioAlertVolumePct.toInt().coerceIn(10, 100))
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, AiCyanAccent.copy(alpha = 0.45f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("custom_alert_thresholds_card")
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Default.Tune, contentDescription = null, tint = AiCyanAccent, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Column {
                        Text("Push & Audio Alert Thresholds", style = MaterialTheme.typography.titleMedium, color = AiCyanAccent)
                        Text(
                            "Tune signal probability, volatility spikes & sound cues across asset classes",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                StatusPill(
                    text = listOfNotNull(
                        "FX".takeIf { forexEnabled },
                        "CRYPTO".takeIf { cryptoEnabled },
                        "EQ".takeIf { stocksEnabled }
                    ).joinToString("/").ifBlank { "MUTED" },
                    fg = if (forexEnabled || cryptoEnabled || stocksEnabled) SignalBuyEmerald else SignalWarnAmber,
                    bg = (if (forexEnabled || cryptoEnabled || stocksEnabled) SignalBuyEmerald else SignalWarnAmber).copy(alpha = 0.14f)
                )
            }

            // 1. Market Coverage across Forex, Crypto, and Stocks
            Text("Monitored Markets (Forex • Crypto • Stocks)", style = MaterialTheme.typography.titleSmall)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = forexEnabled,
                    onClick = {
                        forexEnabled = !forexEnabled
                        onUpdateProfile(mapOf("alertForexEnabled" to forexEnabled))
                    },
                    label = { Text("Forex") },
                    modifier = Modifier.weight(1f).testTag("alert_market_forex")
                )
                FilterChip(
                    selected = cryptoEnabled,
                    onClick = {
                        cryptoEnabled = !cryptoEnabled
                        onUpdateProfile(mapOf("alertCryptoEnabled" to cryptoEnabled))
                    },
                    label = { Text("Crypto") },
                    modifier = Modifier.weight(1f).testTag("alert_market_crypto")
                )
                FilterChip(
                    selected = stocksEnabled,
                    onClick = {
                        stocksEnabled = !stocksEnabled
                        onUpdateProfile(mapOf("alertStocksEnabled" to stocksEnabled))
                    },
                    label = { Text("Stocks") },
                    modifier = Modifier.weight(1f).testTag("alert_market_stocks")
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            // 2. High-Probability Signal Push & Audio Thresholds
            Text("High-Probability Signal Triggers", style = MaterialTheme.typography.titleSmall)
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf(
                    "Standard (70 / 75)" to Triple(70, 75, 1.5f),
                    "High-Prob (80 / 85)" to Triple(80, 85, 1.8f),
                    "Sniper (86 / 90)" to Triple(86, 90, 2.0f)
                ).forEach { (label, cfg) ->
                    FilterChip(
                        selected = pushConf == cfg.first && audioConf == cfg.second,
                        onClick = {
                            pushConf = cfg.first
                            audioConf = cfg.second
                            minRr = cfg.third
                        },
                        label = { Text(label, style = MaterialTheme.typography.labelSmall) }
                    )
                }
            }

            Text(
                "Push Notification Min Score: $pushConf / 100",
                style = MaterialTheme.typography.labelMedium,
                color = AiCyanAccent
            )
            Slider(
                value = pushConf.toFloat(),
                onValueChange = { pushConf = it.roundToInt().coerceIn(50, 98) },
                valueRange = 50f..98f,
                modifier = Modifier.testTag("notif_push_confidence_slider")
            )

            Text(
                "Audio Alert Min Score: $audioConf / 100",
                style = MaterialTheme.typography.labelMedium,
                color = SignalBuyEmerald
            )
            Slider(
                value = audioConf.toFloat(),
                onValueChange = { audioConf = it.roundToInt().coerceIn(50, 98) },
                valueRange = 50f..98f,
                modifier = Modifier.testTag("notif_audio_confidence_slider")
            )

            Text(
                "Minimum Risk-to-Reward Filter: 1:${String.format(Locale.US, "%.2f", minRr)}",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Slider(
                value = minRr,
                onValueChange = { minRr = ((it * 4f).roundToInt() / 4f).coerceIn(1.0f, 5.0f) },
                valueRange = 1.0f..4.0f,
                modifier = Modifier.testTag("notif_min_rr_slider")
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            // 3. Sudden Volatility Spike Thresholds
            Text("Sudden Market Volatility Spike Triggers", style = MaterialTheme.typography.titleSmall)
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf(
                    "Sensitive (1.35x)" to 1.35,
                    "Balanced (1.60x)" to 1.60,
                    "Extreme (2.25x)" to 2.25
                ).forEach { (label, mult) ->
                    val curAtr = atrInput.toDoubleOrNull() ?: 1.6
                    FilterChip(
                        selected = abs(curAtr - mult) < 0.03,
                        onClick = {
                            atrInput = String.format(Locale.US, "%.2f", mult)
                            bbInput = String.format(Locale.US, "%.2f", (mult - 0.1).coerceAtLeast(1.1))
                        },
                        label = { Text(label, style = MaterialTheme.typography.labelSmall) }
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = atrInput,
                    onValueChange = { atrInput = it },
                    label = { Text("ATR Spike (x)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.weight(1f).testTag("notif_atr_threshold_input")
                )
                OutlinedTextField(
                    value = bbInput,
                    onValueChange = { bbInput = it },
                    label = { Text("BB Width Spike (x)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.weight(1f).testTag("notif_bb_threshold_input")
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            // 4. Audio Alert Synthesizer Profile
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = null, tint = AiCyanAccent, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Audio Chime & Volume Settings", style = MaterialTheme.typography.titleSmall)
            }

            AlertSwitchItem(
                label = "Play Audio Chime on High-Prob Signals",
                checked = audioSignalEnabled,
                tag = "switch_audio_signal_alerts",
                onCheckedChange = { audioSignalEnabled = it }
            )
            AlertSwitchItem(
                label = "Play Audio Pulse on Volatility Spikes",
                checked = audioVolEnabled,
                tag = "switch_audio_volatility_alerts",
                onCheckedChange = { audioVolEnabled = it }
            )

            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                AudioAlertTone.entries.forEach { tone ->
                    FilterChip(
                        selected = selectedTone == tone,
                        onClick = {
                            selectedTone = tone
                            onPreviewTone(tone, volumePct)
                        },
                        leadingIcon = {
                            Icon(Icons.Default.GraphicEq, contentDescription = null, modifier = Modifier.size(15.dp))
                        },
                        label = { Text(tone.label, style = MaterialTheme.typography.labelSmall) },
                        modifier = Modifier.testTag("audio_tone_${tone.code.lowercase(Locale.US)}")
                    )
                }
            }

            Text(
                "Alert Audio Volume: $volumePct%",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Slider(
                value = volumePct.toFloat(),
                onValueChange = { volumePct = it.roundToInt().coerceIn(10, 100) },
                valueRange = 10f..100f,
                modifier = Modifier.testTag("notif_audio_volume_slider")
            )

            Button(
                onClick = {
                    val atrVal = (atrInput.toDoubleOrNull() ?: profile.atrExpansionThreshold).coerceIn(1.1, 5.0)
                    val bbVal = (bbInput.toDoubleOrNull() ?: profile.bbExpansionThreshold).coerceIn(1.1, 5.0)
                    onUpdateProfile(
                        mapOf(
                            "atrExpansionThreshold" to atrVal,
                            "bbExpansionThreshold" to bbVal,
                            "minSignalConfidenceForPush" to pushConf.toLong().coerceIn(50L, 98L),
                            "minSignalConfidenceForAudio" to audioConf.toLong().coerceIn(50L, 98L),
                            "minSignalRrForAlert" to minRr.toDouble().coerceIn(1.0, 5.0),
                            "audioSignalAlertEnabled" to audioSignalEnabled,
                            "audioVolatilityAlertEnabled" to audioVolEnabled,
                            "audioAlertTone" to selectedTone.code,
                            "audioAlertVolumePct" to volumePct.toLong().coerceIn(10L, 100L),
                            "alertForexEnabled" to forexEnabled,
                            "alertCryptoEnabled" to cryptoEnabled,
                            "alertStocksEnabled" to stocksEnabled
                        )
                    )
                },
                modifier = Modifier.fillMaxWidth().testTag("notif_save_volatility_thresholds_button")
            ) {
                Text("Save Push & Audio Alert Thresholds")
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { onTestAlert(false) },
                    modifier = Modifier.weight(1f).testTag("test_signal_audio_button")
                ) {
                    Icon(Icons.Default.NotificationsActive, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Test Signal", style = MaterialTheme.typography.labelMedium)
                }
                OutlinedButton(
                    onClick = { onTestAlert(true) },
                    modifier = Modifier.weight(1f).testTag("test_volatility_audio_button")
                ) {
                    Icon(Icons.Default.GraphicEq, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Test Spike", style = MaterialTheme.typography.labelMedium)
                }
            }

            if (volatilityAlerts.isNotEmpty()) {
                Text("Active Volatility Expansions Detected:", style = MaterialTheme.typography.labelMedium, color = SignalWarnAmber, fontWeight = FontWeight.SemiBold)
                volatilityAlerts.forEach { v ->
                    Text("• ${v.summary}", style = MaterialTheme.typography.bodySmall, color = SignalWarnAmber)
                }
            }
        }
    }
}

@Composable
private fun AlertSwitchItem(
    label: String,
    checked: Boolean,
    tag: String,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onCheckedChange, modifier = Modifier.testTag(tag))
    }
}
