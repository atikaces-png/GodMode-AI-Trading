package com.example.ui.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Security
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.data.market.ProviderSecretsStore
import com.example.engine.CustomRuleMatch
import com.example.engine.RiskEngine
import com.example.model.AppNotification
import com.example.model.CustomScannerRule
import com.example.model.MarketQuote
import com.example.model.NotificationType
import com.example.model.ProviderSetting
import com.example.model.ScanLog
import com.example.model.SignalEvaluation
import com.example.model.UserProfile
import com.example.ui.components.CustomRuleBuilderWidget
import com.example.ui.components.StatusPill
import com.example.ui.theme.AiCyanAccent
import com.example.ui.theme.SignalBuyEmerald
import com.example.ui.theme.SignalSellCrimson
import com.example.ui.theme.SignalWarnAmber
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun RiskManagementScreen(
    profile: UserProfile,
    riskReport: RiskEngine.RiskGateReport,
    volatilityAlerts: List<RiskEngine.VolatilityAlertEvent>,
    volatilityHeatmap: com.example.engine.VolatilityHeatmapSnapshot = com.example.engine.VolatilityHeatmapEngine.compute(emptyMap()),
    instruments: List<com.example.model.InstrumentConfig> = emptyList(),
    quotes: Map<String, com.example.model.MarketQuote> = emptyMap(),
    initialSymbol: String = "EUR/USD",
    onSelectSymbol: (String) -> Unit = {},
    onTriggerScan: () -> Unit = {},
    onUpdateProfile: (Map<String, Any>) -> Unit
) {
    var equityStr by remember(profile.accountEquity) { mutableStateOf(profile.accountEquity.toString()) }
    var riskPctStr by remember(profile.riskPerTradePct) { mutableStateOf(profile.riskPerTradePct.toString()) }
    var maxLossStr by remember(profile.maxDailyLossPct) { mutableStateOf(profile.maxDailyLossPct.toString()) }
    var maxPosStr by remember(profile.maxOpenPositions) { mutableStateOf(profile.maxOpenPositions.toString()) }
    var atrThreshold by remember(profile.atrExpansionThreshold) {
        mutableStateOf(profile.atrExpansionThreshold.toFloat().coerceIn(1.1f, 5.0f))
    }
    var bbThreshold by remember(profile.bbExpansionThreshold) {
        mutableStateOf(profile.bbExpansionThreshold.toFloat().coerceIn(1.1f, 5.0f))
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text("Risk Management Engine", style = MaterialTheme.typography.headlineMedium)
            Text(
                "Active Sessions: ${riskReport.activeSessions.joinToString(" • ")}",
                style = MaterialTheme.typography.labelSmall,
                color = AiCyanAccent
            )
        }

        // PORTFOLIO RISK GATE STATUS
        item {
            val gateColor = if (riskReport.allowed) SignalBuyEmerald else SignalSellCrimson
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, gateColor.copy(alpha = 0.45f))
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Portfolio Risk Gate", style = MaterialTheme.typography.titleMedium)
                        StatusPill(if (riskReport.allowed) "CLEARED" else "RESTRICTED", gateColor, gateColor.copy(alpha = 0.14f))
                    }
                    Text(
                        "Open Positions: ${riskReport.openPositionsCount}/${profile.maxOpenPositions} • Today Drawdown: ${String.format(Locale.US, "%.2f", riskReport.todayRealizedLossPct)}% • USD/Eq Corr: ${riskReport.usdCorrelatedCount}",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    riskReport.warnings.forEach { w ->
                        Text("• $w", style = MaterialTheme.typography.labelMedium, color = SignalWarnAmber)
                    }
                }
            }
        }

        // ADVANCED POSITION SIZE & R:R CALCULATOR
        item {
            com.example.ui.components.PositionSizeCalculatorCard(
                profile = profile,
                instruments = instruments,
                quotes = quotes,
                initialSymbol = initialSymbol
            )
        }

        // VOLATILITY EXPANSION THRESHOLDS (ATR & BOLLINGER BANDS)
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(
                    1.dp,
                    if (volatilityAlerts.isNotEmpty()) SignalWarnAmber.copy(alpha = 0.6f) else MaterialTheme.colorScheme.outline
                )
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Volatility Expansion Alerts", style = MaterialTheme.typography.titleMedium)
                        StatusPill(
                            if (volatilityAlerts.isEmpty()) "NORMAL" else "${volatilityAlerts.size} SPIKE",
                            if (volatilityAlerts.isEmpty()) SignalBuyEmerald else SignalWarnAmber,
                            (if (volatilityAlerts.isEmpty()) SignalBuyEmerald else SignalWarnAmber).copy(alpha = 0.14f)
                        )
                    }
                    SwitchRow("Alert on Sudden ATR / Bollinger Expansion", profile.notifyVolatilityAlert) {
                        onUpdateProfile(mapOf("notifyVolatilityAlert" to it))
                    }
                    Text(
                        "ATR(14) Expansion Threshold: ${String.format(Locale.US, "%.2fx", atrThreshold)} (vs 20-bar avg)",
                        style = MaterialTheme.typography.labelMedium,
                        color = AiCyanAccent
                    )
                    Slider(
                        value = atrThreshold,
                        onValueChange = { atrThreshold = (kotlin.math.round(it * 20f) / 20f).coerceIn(1.1f, 5.0f) },
                        valueRange = 1.1f..3.5f,
                        modifier = Modifier.testTag("risk_atr_threshold_slider")
                    )
                    Text(
                        "Bollinger Band Width Threshold: ${String.format(Locale.US, "%.2fx", bbThreshold)} (vs 20-bar avg)",
                        style = MaterialTheme.typography.labelMedium,
                        color = AiCyanAccent
                    )
                    Slider(
                        value = bbThreshold,
                        onValueChange = { bbThreshold = (kotlin.math.round(it * 20f) / 20f).coerceIn(1.1f, 5.0f) },
                        valueRange = 1.1f..3.5f,
                        modifier = Modifier.testTag("risk_bb_threshold_slider")
                    )
                    Button(
                        onClick = {
                            onUpdateProfile(
                                mapOf(
                                    "atrExpansionThreshold" to atrThreshold.toDouble().coerceIn(1.1, 5.0),
                                    "bbExpansionThreshold" to bbThreshold.toDouble().coerceIn(1.1, 5.0)
                                )
                            )
                        },
                        modifier = Modifier.fillMaxWidth().testTag("save_volatility_thresholds_button")
                    ) {
                        Text("Save Volatility Thresholds")
                    }
                    if (volatilityAlerts.isEmpty()) {
                        Text(
                            "No scanned instruments currently exceed your ATR or Bollinger Band expansion thresholds.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        volatilityAlerts.forEach { alert ->
                            Text(
                                "• ${alert.summary}",
                                style = MaterialTheme.typography.labelMedium,
                                color = SignalWarnAmber
                            )
                        }
                    }
                }
            }
        }

        // MULTI-MARKET INTRADAY VOLATILITY HEATMAP
        item {
            com.example.ui.components.VolatilityHeatmapWidget(
                snapshot = volatilityHeatmap,
                onSelectSymbol = onSelectSymbol,
                onTriggerScan = onTriggerScan
            )
        }

        // RISK PARAMETERS CONFIG
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Account Risk Rules", style = MaterialTheme.typography.titleMedium)
                    OutlinedTextField(
                        value = equityStr,
                        onValueChange = { equityStr = it },
                        label = { Text("Paper Account Equity (USD)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = riskPctStr,
                            onValueChange = { riskPctStr = it },
                            label = { Text("Risk/Trade (%)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = maxLossStr,
                            onValueChange = { maxLossStr = it },
                            label = { Text("Max Daily Loss (%)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.weight(1f)
                        )
                    }
                    OutlinedTextField(
                        value = maxPosStr,
                        onValueChange = { maxPosStr = it },
                        label = { Text("Max Open Positions") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Button(
                        onClick = {
                            onUpdateProfile(
                                mapOf(
                                    "accountEquity" to (equityStr.toDoubleOrNull() ?: 25000.0).coerceIn(100.0, 100_000_000.0),
                                    "riskPerTradePct" to (riskPctStr.toDoubleOrNull() ?: 1.0).coerceIn(0.1, 10.0),
                                    "maxDailyLossPct" to (maxLossStr.toDoubleOrNull() ?: 3.0).coerceIn(0.5, 25.0),
                                    "maxOpenPositions" to (maxPosStr.toLongOrNull() ?: 5L).coerceIn(1L, 50L)
                                )
                            )
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Save Risk Controls")
                    }
                }
            }
        }
    }
}

@Composable
fun NotificationsScreen(
    notifications: List<AppNotification>,
    profile: UserProfile,
    volatilityAlerts: List<RiskEngine.VolatilityAlertEvent>,
    customRules: List<CustomScannerRule> = emptyList(),
    quotes: Map<String, MarketQuote> = emptyMap(),
    evaluations: Map<String, SignalEvaluation> = emptyMap(),
    onMarkRead: (String) -> Unit,
    onUpdateProfile: (Map<String, Any>) -> Unit,
    onPreviewTone: (com.example.engine.AudioAlertTone, Int) -> Unit = { _, _ -> },
    onTestAlert: (Boolean) -> Unit = {},
    onSaveCustomRule: (CustomScannerRule) -> Unit = {},
    onToggleCustomRule: (CustomScannerRule, Boolean) -> Unit = { _, _ -> },
    onDeleteCustomRule: (CustomScannerRule) -> Unit = {},
    onTestCustomRuleMatches: (String, List<CustomRuleMatch>) -> Unit = { _, _ -> }
) {
    val notifPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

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
                Text("Alerts & Notifications (${notifications.count { !it.readFlag }})", style = MaterialTheme.typography.headlineMedium)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    OutlinedButton(onClick = { notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) }) {
                        Icon(Icons.Default.NotificationsActive, null)
                        Spacer(Modifier.width(4.dp))
                        Text("OS Alerts")
                    }
                }
            }
        }

        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SwitchRow("New Signal Alerts", profile.notifyNewSignal) {
                        onUpdateProfile(mapOf("notifyNewSignal" to it))
                    }
                    SwitchRow("TP1 / TP2 / TP3 & SL Alerts", profile.notifyTpSl) {
                        onUpdateProfile(mapOf("notifyTpSl" to it))
                    }
                    SwitchRow("ATR & Bollinger Expansion Alerts", profile.notifyVolatilityAlert) {
                        onUpdateProfile(mapOf("notifyVolatilityAlert" to it))
                    }
                    SwitchRow("Scanner Error & Health Alerts", profile.notifyScannerError) {
                        onUpdateProfile(mapOf("notifyScannerError" to it))
                    }
                }
            }
        }

        item {
            CustomRuleBuilderWidget(
                savedRules = customRules,
                quotes = quotes,
                evaluations = evaluations,
                onSaveRule = onSaveCustomRule,
                onToggleRuleEnabled = onToggleCustomRule,
                onDeleteRule = onDeleteCustomRule,
                onTestRuleMatches = onTestCustomRuleMatches
            )
        }

        item {
            com.example.ui.components.AlertThresholdsCard(
                profile = profile,
                volatilityAlerts = volatilityAlerts,
                onUpdateProfile = onUpdateProfile,
                onPreviewTone = onPreviewTone,
                onTestAlert = onTestAlert
            )
        }

        if (notifications.isEmpty()) {
            item {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                    Text("No alerts recorded yet. Run a market scan to monitor signals, volatility spikes, and TP/SL events.", modifier = Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        } else {
            items(notifications, key = { it.id.ifBlank { it.title + it.createdAt } }) { item ->
                val isVolAlert = item.type == NotificationType.VOLATILITY_ALERT.name
                val isCustomRule = item.type == NotificationType.CUSTOM_RULE_ALERT.name
                val borderColor = when {
                    item.readFlag -> MaterialTheme.colorScheme.outline
                    isVolAlert -> SignalWarnAmber.copy(alpha = 0.7f)
                    isCustomRule -> SignalBuyEmerald.copy(alpha = 0.7f)
                    else -> AiCyanAccent.copy(alpha = 0.5f)
                }
                Card(
                    onClick = { if (!item.readFlag && item.id.isNotBlank()) onMarkRead(item.id) },
                    colors = CardDefaults.cardColors(
                        containerColor = if (item.readFlag) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.surfaceVariant
                    ),
                    border = BorderStroke(1.dp, borderColor)
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                item.title,
                                style = MaterialTheme.typography.titleMedium,
                                color = when {
                                    isVolAlert && !item.readFlag -> SignalWarnAmber
                                    isCustomRule && !item.readFlag -> SignalBuyEmerald
                                    else -> MaterialTheme.colorScheme.onSurface
                                },
                                modifier = Modifier.weight(1f)
                            )
                            if (isVolAlert) {
                                StatusPill("VOLATILITY", SignalWarnAmber, SignalWarnAmber.copy(alpha = 0.14f))
                            } else if (isCustomRule) {
                                StatusPill("CUSTOM RULE", SignalBuyEmerald, SignalBuyEmerald.copy(alpha = 0.14f))
                            } else if (item.readFlag) {
                                Icon(Icons.Default.CheckCircle, "Read", tint = SignalBuyEmerald)
                            }
                        }
                        Text(item.message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
fun ApiIntegrationsScreen(
    providers: List<ProviderSetting>,
    scannerPrefs: ProviderSecretsStore.LocalScannerPrefs,
    onSaveApiKey: (String, String) -> Unit,
    onTestProvider: (String) -> Unit,
    onToggleDemoMode: (Boolean) -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Text("Market Data Providers & APIs", style = MaterialTheme.typography.headlineMedium)
            Text(
                "API keys are stored locally in DataStore Preferences and never exposed in Firestore or client logs.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, SignalWarnAmber.copy(alpha = 0.45f))
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("DEMO MODE (Labeled Sample Feed)", style = MaterialTheme.typography.titleMedium, color = SignalWarnAmber)
                        Text("Enable when offline or testing without live market APIs.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(checked = scannerPrefs.demoModeEnabled, onCheckedChange = onToggleDemoMode)
                }
            }
        }

        items(providers, key = { it.providerCode }) { p ->
            var keyInput by remember(p.providerCode) { mutableStateOf("") }
            val needsKey = p.providerCode in listOf("TWELVE_DATA", "ALPHA_VANTAGE", "FINNHUB", "POLYGON")
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(p.displayName, style = MaterialTheme.typography.titleMedium)
                            Text(p.rateLimitNote, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        StatusPill(
                            if (p.enabled) "ACTIVE" else "STANDBY",
                            if (p.enabled) SignalBuyEmerald else SignalWarnAmber,
                            (if (p.enabled) SignalBuyEmerald else SignalWarnAmber).copy(alpha = 0.14f)
                        )
                    }
                    Text("Status: ${p.lastStatus}", style = MaterialTheme.typography.labelMedium, color = AiCyanAccent)
                    if (needsKey) {
                        OutlinedTextField(
                            value = keyInput,
                            onValueChange = { keyInput = it },
                            label = { Text(if (p.hasApiKey) "Update API Key (Configured)" else "Enter API Key") },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (needsKey) {
                            Button(onClick = {
                                onSaveApiKey(p.providerCode, keyInput)
                                keyInput = ""
                            }) { Text("Save Key") }
                        }
                        OutlinedButton(onClick = { onTestProvider(p.providerCode) }) {
                            Text("Test Connection")
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun UserSettingsScreen(
    profile: UserProfile,
    scanLogs: List<ScanLog>,
    onUpdateProfile: (Map<String, Any>) -> Unit,
    onSignOut: () -> Unit
) {
    var telegramUrl by remember(profile.telegramWebhook) { mutableStateOf(profile.telegramWebhook) }
    val sdf = remember { SimpleDateFormat("MM/dd HH:mm:ss", Locale.US) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text("Terminal & User Settings", style = MaterialTheme.typography.headlineMedium)
            Text("${profile.displayName} • ${profile.email}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }

        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SwitchRow("Dark Obsidian Terminal Theme", profile.darkTheme) {
                        onUpdateProfile(mapOf("darkTheme" to it))
                    }
                    SwitchRow("Automatic 30-Minute Background Scanner", profile.scannerEnabled) {
                        onUpdateProfile(mapOf("scannerEnabled" to it))
                    }
                    SwitchRow("Paper Trading Mode (Safe Default)", profile.paperTradingMode) {
                        onUpdateProfile(mapOf("paperTradingMode" to it))
                    }
                    SwitchRow("Daily Email Performance Digest", profile.emailDigestEnabled) {
                        onUpdateProfile(mapOf("emailDigestEnabled" to it))
                    }
                    OutlinedTextField(
                        value = telegramUrl,
                        onValueChange = { telegramUrl = it },
                        label = { Text("Telegram Bot Webhook / Chat ID (Optional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Button(
                        onClick = { onUpdateProfile(mapOf("telegramWebhook" to telegramUrl.trim())) },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Save Alert Webhook") }
                }
            }
        }

        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Security, null, tint = AiCyanAccent)
                        Spacer(Modifier.width(6.dp))
                        Text("Recent 30-Min Scan Execution Logs", style = MaterialTheme.typography.titleMedium)
                    }
                    if (scanLogs.isEmpty()) {
                        Text("No scan logs recorded yet.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else {
                        scanLogs.take(8).forEach { log ->
                            Text(
                                "${sdf.format(Date(log.executedAtMillis))} • ${log.scanType} • ${log.status} (${log.instrumentsScanned} assets, +${log.signalsGenerated} sig, ${log.outcomesUpdated} upd)",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }

        item {
            Button(
                onClick = onSignOut,
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.errorContainer, contentColor = SignalSellCrimson),
                modifier = Modifier.fillMaxWidth().testTag("sign_out_button")
            ) {
                Icon(Icons.AutoMirrored.Filled.Logout, null)
                Spacer(Modifier.width(8.dp))
                Text("Sign Out")
            }
        }
    }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
