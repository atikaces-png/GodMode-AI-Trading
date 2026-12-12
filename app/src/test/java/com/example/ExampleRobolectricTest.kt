package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.market.MarketCatalog
import com.example.model.MarketCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    @Test
    fun `app metadata strings and firebase config resources resolve`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appName = context.getString(R.string.app_name)
        val dbId = context.getString(R.string.firestore_database_id)
        val webClientId = context.getString(R.string.default_web_client_id)

        assertEquals("GODMODE AI", appName)
        assertTrue(dbId.isNotBlank())
        assertFalse(dbId.contains("placeholder", ignoreCase = true))
        assertTrue(webClientId.isNotBlank())
    }

    @Test
    fun `market catalog includes required forex crypto and stock instruments`() {
        val instruments = MarketCatalog.defaultInstruments("uid-test")
        val symbols = instruments.map { it.symbol }.toSet()

        // Forex & Metals
        assertTrue(symbols.containsAll(listOf("EUR/USD", "GBP/USD", "USD/JPY", "XAU/USD", "XAG/USD")))
        // Crypto
        assertTrue(symbols.containsAll(listOf("BTC/USD", "ETH/USD", "SOL/USD", "BNB/USD", "XRP/USD")))
        // Stocks
        assertTrue(symbols.containsAll(listOf("AAPL", "TSLA", "NVDA", "MSFT", "AMZN", "GOOGL", "META", "AMD", "NFLX")))

        assertTrue(instruments.count { it.marketCategory == MarketCategory.FOREX } >= 11)
        assertTrue(instruments.count { it.marketCategory == MarketCategory.CRYPTO } >= 10)
        assertTrue(instruments.count { it.marketCategory == MarketCategory.STOCK } >= 9)

        val providers = MarketCatalog.defaultProviders("uid-test")
        assertTrue(providers.any { it.providerCode == "BINANCE" && it.enabled })
        assertTrue(providers.any { it.providerCode == "YAHOO_FINANCE" && it.enabled })
        assertTrue(providers.any { it.providerCode == "FRANKFURTER" && it.enabled })
        assertTrue(providers.any { it.providerCode == "FOREX_FACTORY" && it.enabled })
    }

    @Test
    fun `forexfactory calendar parser maps high impact events and instruments`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val svc = com.example.data.market.MarketDataService(com.example.data.market.ProviderSecretsStore(context))
        val sampleJson = """
            [
              {
                "title": "CPI m/m",
                "country": "USD",
                "date": "2026-12-11T08:30:00-05:00",
                "impact": "High",
                "actual": "0.4%",
                "forecast": "0.3%",
                "previous": "0.2%"
              },
              {
                "title": "German ZEW Economic Sentiment",
                "country": "EUR",
                "date": "2026-12-11T05:00:00-05:00",
                "impact": "Medium",
                "forecast": "12.5",
                "previous": "7.4"
              }
            ]
        """.trimIndent()
        val parsed = svc.parseForexFactoryCalendarJson(sampleJson)
        assertEquals(2, parsed.size)
        val cpi = parsed[0]
        assertEquals("ForexFactory", cpi.source)
        assertEquals("https://www.forexfactory.com/", cpi.sourceUrl)
        assertEquals(com.example.model.EventRiskLevel.HIGH, cpi.riskLevel)
        assertEquals("USD", cpi.country)
        assertEquals("0.4%", cpi.actual)
        assertEquals("0.3%", cpi.forecast)
        assertEquals("BULLISH", cpi.impactBias)
        assertTrue(cpi.relatedInstruments.contains("EUR/USD"))
        assertEquals(com.example.model.EventRiskLevel.MEDIUM, parsed[1].riskLevel)
        assertTrue(svc.parseDirectForexFactoryPayload(sampleJson).isSuccess)
    }
}
