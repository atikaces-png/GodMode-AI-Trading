package com.example.data.market

import com.example.model.InstrumentConfig
import com.example.model.MarketCategory
import com.example.model.ProviderSetting

object MarketCatalog {

    fun defaultInstruments(userId: String): List<InstrumentConfig> = listOf(
        // A. Forex & Metals (11 required)
        instrument(userId, "EUR/USD", "Euro / US Dollar", MarketCategory.FOREX, "FX", 0.0001, true),
        instrument(userId, "GBP/USD", "British Pound / US Dollar", MarketCategory.FOREX, "FX", 0.0001, true),
        instrument(userId, "USD/JPY", "US Dollar / Japanese Yen", MarketCategory.FOREX, "FX", 0.01, false),
        instrument(userId, "USD/CHF", "US Dollar / Swiss Franc", MarketCategory.FOREX, "FX", 0.0001, false),
        instrument(userId, "AUD/USD", "Australian Dollar / US Dollar", MarketCategory.FOREX, "FX", 0.0001, false),
        instrument(userId, "NZD/USD", "New Zealand Dollar / US Dollar", MarketCategory.FOREX, "FX", 0.0001, false),
        instrument(userId, "USD/CAD", "US Dollar / Canadian Dollar", MarketCategory.FOREX, "FX", 0.0001, false),
        instrument(userId, "EUR/JPY", "Euro / Japanese Yen", MarketCategory.FOREX, "FX", 0.01, false),
        instrument(userId, "GBP/JPY", "British Pound / Japanese Yen", MarketCategory.FOREX, "FX", 0.01, false),
        instrument(userId, "XAU/USD", "Gold Spot / US Dollar", MarketCategory.FOREX, "COMMODITY", 0.01, true),
        instrument(userId, "XAG/USD", "Silver Spot / US Dollar", MarketCategory.FOREX, "COMMODITY", 0.001, false),

        // B. Cryptocurrency (10 required)
        instrument(userId, "BTC/USD", "Bitcoin / US Dollar", MarketCategory.CRYPTO, "BINANCE", 1.0, true),
        instrument(userId, "ETH/USD", "Ethereum / US Dollar", MarketCategory.CRYPTO, "BINANCE", 0.1, true),
        instrument(userId, "BNB/USD", "BNB / US Dollar", MarketCategory.CRYPTO, "BINANCE", 0.01, false),
        instrument(userId, "SOL/USD", "Solana / US Dollar", MarketCategory.CRYPTO, "BINANCE", 0.01, true),
        instrument(userId, "XRP/USD", "XRP / US Dollar", MarketCategory.CRYPTO, "BINANCE", 0.0001, false),
        instrument(userId, "DOGE/USD", "Dogecoin / US Dollar", MarketCategory.CRYPTO, "BINANCE", 0.00001, false),
        instrument(userId, "ADA/USD", "Cardano / US Dollar", MarketCategory.CRYPTO, "BINANCE", 0.0001, false),
        instrument(userId, "AVAX/USD", "Avalanche / US Dollar", MarketCategory.CRYPTO, "BINANCE", 0.01, false),
        instrument(userId, "LINK/USD", "Chainlink / US Dollar", MarketCategory.CRYPTO, "BINANCE", 0.001, false),
        instrument(userId, "LTC/USD", "Litecoin / US Dollar", MarketCategory.CRYPTO, "BINANCE", 0.01, false),

        // C. Stock Indices & Equities
        instrument(userId, "SP500", "S&P 500 Index", MarketCategory.STOCK, "INDEX", 0.01, true),
        instrument(userId, "NDX", "NASDAQ Composite", MarketCategory.STOCK, "INDEX", 0.01, true),
        instrument(userId, "DJI", "Dow Jones 30", MarketCategory.STOCK, "INDEX", 0.01, false),
        instrument(userId, "AAPL", "Apple Inc.", MarketCategory.STOCK, "NASDAQ", 0.01, true),
        instrument(userId, "TSLA", "Tesla Inc.", MarketCategory.STOCK, "NASDAQ", 0.01, false),
        instrument(userId, "NVDA", "NVIDIA Corporation", MarketCategory.STOCK, "NASDAQ", 0.01, true),
        instrument(userId, "MSFT", "Microsoft Corporation", MarketCategory.STOCK, "NASDAQ", 0.01, false),
        instrument(userId, "AMZN", "Amazon.com Inc.", MarketCategory.STOCK, "NASDAQ", 0.01, false),
        instrument(userId, "GOOGL", "Alphabet Inc.", MarketCategory.STOCK, "NASDAQ", 0.01, false),
        instrument(userId, "META", "Meta Platforms Inc.", MarketCategory.STOCK, "NASDAQ", 0.01, false),
        instrument(userId, "AMD", "Advanced Micro Devices", MarketCategory.STOCK, "NASDAQ", 0.01, false),
        instrument(userId, "NFLX", "Netflix Inc.", MarketCategory.STOCK, "NASDAQ", 0.01, false)
    )

    fun sanitizeInstrumentId(symbol: String): String =
        symbol.uppercase().replace("/", "_").replace(Regex("[^A-Z0-9_\\-]"), "_")

    private fun instrument(
        userId: String,
        symbol: String,
        name: String,
        category: MarketCategory,
        exchange: String,
        pipSize: Double,
        watchlist: Boolean
    ): InstrumentConfig = InstrumentConfig(
        id = sanitizeInstrumentId(symbol),
        userId = userId,
        symbol = symbol,
        name = name,
        category = category.name,
        exchange = exchange,
        enabled = true,
        inWatchlist = watchlist,
        pipSize = pipSize
    )

    fun defaultProviders(userId: String): List<ProviderSetting> = listOf(
        ProviderSetting(
            id = "BINANCE",
            userId = userId,
            providerCode = "BINANCE",
            displayName = "Binance Market Data (Keyless)",
            enabled = true,
            hasApiKey = false,
            lastLatencyMs = 0L,
            lastStatus = "Public REST active (Crypto spot & klines)",
            rateLimitNote = "1200 weight/min public REST; real-time crypto"
        ),
        ProviderSetting(
            id = "YAHOO_FINANCE",
            userId = userId,
            providerCode = "YAHOO_FINANCE",
            displayName = "Yahoo Finance Chart Feed (Keyless)",
            enabled = true,
            hasApiKey = false,
            lastLatencyMs = 0L,
            lastStatus = "Public chart feed (Stocks, FX, Metals)",
            rateLimitNote = "Delayed 15m equities; no API key required"
        ),
        ProviderSetting(
            id = "FRANKFURTER",
            userId = userId,
            providerCode = "FRANKFURTER",
            displayName = "Frankfurter ECB FX (Keyless)",
            enabled = true,
            hasApiKey = false,
            lastLatencyMs = 0L,
            lastStatus = "ECB daily reference FX fallback",
            rateLimitNote = "Daily ECB close rates; unlimited public access"
        ),
        ProviderSetting(
            id = "FOREX_FACTORY",
            userId = userId,
            providerCode = "FOREX_FACTORY",
            displayName = "ForexFactory Calendar (forexfactory.com)",
            enabled = true,
            hasApiKey = false,
            lastLatencyMs = 0L,
            lastStatus = "Macro High/Med/Low news impact feed active",
            rateLimitNote = "Weekly calendar impact events (USD/EUR/GBP/JPY/AUD)"
        ),
        ProviderSetting(
            id = "TWELVE_DATA",
            userId = userId,
            providerCode = "TWELVE_DATA",
            displayName = "Twelve Data (FX / Stocks / Crypto)",
            enabled = false,
            hasApiKey = false,
            lastLatencyMs = 0L,
            lastStatus = "API key not configured",
            rateLimitNote = "Free tier: 8 req/min, 800/day"
        ),
        ProviderSetting(
            id = "ALPHA_VANTAGE",
            userId = userId,
            providerCode = "ALPHA_VANTAGE",
            displayName = "Alpha Vantage (FX & Equities)",
            enabled = false,
            hasApiKey = false,
            lastLatencyMs = 0L,
            lastStatus = "API key not configured",
            rateLimitNote = "Free tier: 25 req/day"
        ),
        ProviderSetting(
            id = "FINNHUB",
            userId = userId,
            providerCode = "FINNHUB",
            displayName = "Finnhub (Equities & Market News)",
            enabled = false,
            hasApiKey = false,
            lastLatencyMs = 0L,
            lastStatus = "API key not configured",
            rateLimitNote = "Free tier: 60 req/min"
        ),
        ProviderSetting(
            id = "POLYGON",
            userId = userId,
            providerCode = "POLYGON",
            displayName = "Polygon.io (US Equities & FX)",
            enabled = false,
            hasApiKey = false,
            lastLatencyMs = 0L,
            lastStatus = "API key not configured",
            rateLimitNote = "Free tier: 5 req/min"
        )
    )
}
