package com.example.data.market

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.godmodeDataStore by preferencesDataStore(name = "godmode_local_prefs")

class ProviderSecretsStore(private val context: Context) {

    private object Keys {
        val TWELVE_DATA_KEY = stringPreferencesKey("api_key_twelve_data")
        val ALPHA_VANTAGE_KEY = stringPreferencesKey("api_key_alpha_vantage")
        val FINNHUB_KEY = stringPreferencesKey("api_key_finnhub")
        val POLYGON_KEY = stringPreferencesKey("api_key_polygon")
        val DEMO_MODE = booleanPreferencesKey("demo_sample_mode")
        val LAST_SCAN_MILLIS = longPreferencesKey("last_scan_millis")
        val NEXT_SCAN_MILLIS = longPreferencesKey("next_scan_millis")
        val LAST_SCAN_STATUS = stringPreferencesKey("last_scan_status")
    }

    data class LocalScannerPrefs(
        val demoModeEnabled: Boolean = false,
        val lastScanMillis: Long = 0L,
        val nextScanMillis: Long = 0L,
        val lastScanStatus: String = "Awaiting first scan"
    )

    val scannerPrefsFlow: Flow<LocalScannerPrefs> = context.godmodeDataStore.data.map { prefs ->
        LocalScannerPrefs(
            demoModeEnabled = prefs[Keys.DEMO_MODE] ?: false,
            lastScanMillis = prefs[Keys.LAST_SCAN_MILLIS] ?: 0L,
            nextScanMillis = prefs[Keys.NEXT_SCAN_MILLIS] ?: 0L,
            lastScanStatus = prefs[Keys.LAST_SCAN_STATUS] ?: "Awaiting first scan"
        )
    }

    suspend fun getApiKey(providerCode: String): String {
        val prefs = context.godmodeDataStore.data.first()
        return when (providerCode) {
            "TWELVE_DATA" -> prefs[Keys.TWELVE_DATA_KEY].orEmpty()
            "ALPHA_VANTAGE" -> prefs[Keys.ALPHA_VANTAGE_KEY].orEmpty()
            "FINNHUB" -> prefs[Keys.FINNHUB_KEY].orEmpty()
            "POLYGON" -> prefs[Keys.POLYGON_KEY].orEmpty()
            else -> ""
        }
    }

    suspend fun saveApiKey(providerCode: String, apiKey: String) {
        val clean = apiKey.trim()
        context.godmodeDataStore.edit { prefs ->
            when (providerCode) {
                "TWELVE_DATA" -> prefs[Keys.TWELVE_DATA_KEY] = clean
                "ALPHA_VANTAGE" -> prefs[Keys.ALPHA_VANTAGE_KEY] = clean
                "FINNHUB" -> prefs[Keys.FINNHUB_KEY] = clean
                "POLYGON" -> prefs[Keys.POLYGON_KEY] = clean
            }
        }
    }

    suspend fun setDemoMode(enabled: Boolean) {
        context.godmodeDataStore.edit { prefs ->
            prefs[Keys.DEMO_MODE] = enabled
        }
    }

    suspend fun recordScanSchedule(lastMillis: Long, nextMillis: Long, status: String) {
        context.godmodeDataStore.edit { prefs ->
            prefs[Keys.LAST_SCAN_MILLIS] = lastMillis
            prefs[Keys.NEXT_SCAN_MILLIS] = nextMillis
            prefs[Keys.LAST_SCAN_STATUS] = status
        }
    }

    suspend fun isDemoMode(): Boolean {
        return context.godmodeDataStore.data.first()[Keys.DEMO_MODE] ?: false
    }
}
