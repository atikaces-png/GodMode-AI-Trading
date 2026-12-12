package com.example.scanner

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.R
import com.example.model.MarketCategory

object NotificationHelper {

    private const val CHANNEL_SIGNALS = "godmode_signals_channel"
    private const val CHANNEL_VOLATILITY = "godmode_volatility_channel"
    private const val CHANNEL_SCANNER = "godmode_scanner_channel"

    fun hasNotificationPermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val signalsChannel = NotificationChannel(
                CHANNEL_SIGNALS,
                "High-Probability Signals & TP/SL",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Push alerts for high-confidence BUY/SELL setups and TP/SL targets."
                enableVibration(true)
            }
            val volatilityChannel = NotificationChannel(
                CHANNEL_VOLATILITY,
                "Sudden Volatility Spike Alerts",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Urgent alerts when ATR or Bollinger Band width spikes across Forex, Crypto, or Stocks."
                enableVibration(true)
                vibrationPattern = longArrayOf(0L, 180L, 100L, 240L)
            }
            val scannerChannel = NotificationChannel(
                CHANNEL_SCANNER,
                "30-Minute Market Scanner",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Background market scan completion and diagnostic alerts."
            }
            manager.createNotificationChannel(signalsChannel)
            manager.createNotificationChannel(volatilityChannel)
            manager.createNotificationChannel(scannerChannel)
        }
    }

    fun postHighProbabilitySignalAlert(
        context: Context,
        title: String,
        body: String,
        category: MarketCategory
    ): Boolean = postNotificationInternal(
        context = context,
        channelId = CHANNEL_SIGNALS,
        title = "[${category.label.uppercase()}] $title",
        body = body,
        priority = NotificationCompat.PRIORITY_HIGH
    )

    fun postVolatilitySpikeAlert(
        context: Context,
        title: String,
        body: String,
        category: MarketCategory
    ): Boolean = postNotificationInternal(
        context = context,
        channelId = CHANNEL_VOLATILITY,
        title = "[${category.label.uppercase()} SPIKE] $title",
        body = body,
        priority = NotificationCompat.PRIORITY_MAX
    )

    fun postCustomRuleAlert(
        context: Context,
        title: String,
        body: String,
        category: MarketCategory
    ): Boolean = postNotificationInternal(
        context = context,
        channelId = CHANNEL_SIGNALS,
        title = "[${category.label.uppercase()} RULE] $title",
        body = body,
        priority = NotificationCompat.PRIORITY_HIGH
    )

    fun postTradeAlert(
        context: Context,
        title: String,
        body: String,
        isScannerStatus: Boolean = false
    ): Boolean = postNotificationInternal(
        context = context,
        channelId = if (isScannerStatus) CHANNEL_SCANNER else CHANNEL_SIGNALS,
        title = title,
        body = body,
        priority = if (isScannerStatus) NotificationCompat.PRIORITY_LOW else NotificationCompat.PRIORITY_HIGH
    )

    private fun postNotificationInternal(
        context: Context,
        channelId: String,
        title: String,
        body: String,
        priority: Int
    ): Boolean {
        ensureChannels(context)
        if (!hasNotificationPermission(context)) return false

        val notification = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(priority)
            .setAutoCancel(true)
            .build()

        return runCatching {
            NotificationManagerCompat.from(context)
                .notify((System.currentTimeMillis() % Int.MAX_VALUE).toInt(), notification)
            true
        }.getOrDefault(false)
    }
}
