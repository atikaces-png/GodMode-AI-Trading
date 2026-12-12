package com.example.data.market

import android.util.Log
import com.example.engine.FundamentalIntelligenceEngine
import com.example.model.Candle
import com.example.model.EventRiskLevel
import com.example.model.InstrumentConfig
import com.example.model.MarketCategory
import com.example.model.MarketQuote
import com.example.model.NewsEventItem
import com.example.model.Timeframe
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

class MarketDataException(message: String) : Exception(message)

class MarketDataService(
    private val secretsStore: ProviderSecretsStore
) {
    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .writeTimeout(10, TimeUnit.SECONDS)
        .build()

    data class ProviderHealthResult(
        val providerCode: String,
        val ok: Boolean,
        val latencyMs: Long,
        val message: String
    )

    suspend fun fetchCandlesAndQuote(
        instrument: InstrumentConfig,
        timeframe: Timeframe,
        limit: Int = 220
    ): Result<MarketQuote> = withContext(Dispatchers.IO) {
        val demoMode = secretsStore.isDemoMode()
        if (demoMode) {
            return@withContext Result.success(buildLabeledDemoQuote(instrument, timeframe, limit))
        }

        try {
            val twelveKey = secretsStore.getApiKey("TWELVE_DATA")
            val polygonKey = secretsStore.getApiKey("POLYGON")

            val resultQuote = when (instrument.marketCategory) {
                MarketCategory.CRYPTO -> {
                    fetchBinanceCrypto(instrument, timeframe, limit)
                        ?: fetchTwelveData(instrument, timeframe, limit, twelveKey)
                        ?: fetchYahooChart(instrument, timeframe, limit)
                }
                MarketCategory.FOREX -> {
                    fetchTwelveData(instrument, timeframe, limit, twelveKey)
                        ?: fetchYahooChart(instrument, timeframe, limit)
                        ?: fetchFrankfurterDailyFallback(instrument)
                }
                MarketCategory.STOCK -> {
                    fetchPolygonStock(instrument, timeframe, limit, polygonKey)
                        ?: fetchTwelveData(instrument, timeframe, limit, twelveKey)
                        ?: fetchYahooChart(instrument, timeframe, limit)
                }
            }

            if (resultQuote != null && resultQuote.candles.isNotEmpty()) {
                Result.success(resultQuote)
            } else {
                Result.failure(
                    MarketDataException(
                        "Live market data unavailable for ${instrument.symbol} (${timeframe.code}). Enable DEMO MODE in Settings or check network/API keys."
                    )
                )
            }
        } catch (e: Exception) {
            Log.w("MarketData", "Fetch failed for ${instrument.symbol}: ${e.message}")
            Result.failure(
                MarketDataException("Failed to fetch ${instrument.symbol}: ${e.localizedMessage ?: "Network error"}")
            )
        }
    }

    suspend fun testProviderConnection(providerCode: String): ProviderHealthResult = withContext(Dispatchers.IO) {
        val start = System.currentTimeMillis()
        try {
            when (providerCode) {
                "BINANCE" -> {
                    val body = executeGet("https://api.binance.com/api/v3/ping")
                    val lat = System.currentTimeMillis() - start
                    if (body != null) ProviderHealthResult(providerCode, true, lat, "Connected (${lat}ms)")
                    else ProviderHealthResult(providerCode, false, lat, "Unreachable")
                }
                "YAHOO_FINANCE" -> {
                    val body = executeGet("https://query1.finance.yahoo.com/v8/finance/chart/AAPL?interval=1d&range=5d")
                    val lat = System.currentTimeMillis() - start
                    if (body != null) ProviderHealthResult(providerCode, true, lat, "Connected (${lat}ms)")
                    else ProviderHealthResult(providerCode, false, lat, "Unreachable")
                }
                "FRANKFURTER" -> {
                    val body = executeGet("https://api.frankfurter.app/latest?from=EUR&to=USD")
                    val lat = System.currentTimeMillis() - start
                    if (body != null) ProviderHealthResult(providerCode, true, lat, "Connected (${lat}ms)")
                    else ProviderHealthResult(providerCode, false, lat, "Unreachable")
                }
                "FOREX_FACTORY" -> {
                    val xmlDirect = executeGet(FundamentalIntelligenceEngine.FOREX_FACTORY_CALENDAR_XML_URL)
                    val jsonMirror = if (xmlDirect != null && xmlDirect.contains("<event>")) null
                    else executeGet(FundamentalIntelligenceEngine.FOREX_FACTORY_MIRROR_JSON_URL)
                    val lat = System.currentTimeMillis() - start
                    val ok = (xmlDirect != null && xmlDirect.contains("<event>")) ||
                        (jsonMirror != null && jsonMirror.trimStart().startsWith("["))
                    val detail = when {
                        xmlDirect != null && xmlDirect.contains("<event>") -> "Direct forexfactory.com XML (${lat}ms)"
                        ok -> "ForexFactory Feed Active (${lat}ms)"
                        else -> "Calendar feed unreachable"
                    }
                    ProviderHealthResult(providerCode, ok, lat, detail)
                }
                "TWELVE_DATA" -> {
                    val key = secretsStore.getApiKey("TWELVE_DATA")
                    if (key.isBlank()) return@withContext ProviderHealthResult(providerCode, false, 0, "Missing API key")
                    val body = executeGet("https://api.twelvedata.com/price?symbol=EUR/USD&apikey=$key")
                    val lat = System.currentTimeMillis() - start
                    val ok = body != null && !body.contains("\"status\":\"error\"")
                    ProviderHealthResult(providerCode, ok, lat, if (ok) "Authenticated (${lat}ms)" else "Invalid key or rate limit")
                }
                "ALPHA_VANTAGE" -> {
                    val key = secretsStore.getApiKey("ALPHA_VANTAGE")
                    if (key.isBlank()) return@withContext ProviderHealthResult(providerCode, false, 0, "Missing API key")
                    val body = executeGet("https://www.alphavantage.co/query?function=GLOBAL_QUOTE&symbol=AAPL&apikey=$key")
                    val lat = System.currentTimeMillis() - start
                    val ok = body != null && body.contains("Global Quote")
                    ProviderHealthResult(providerCode, ok, lat, if (ok) "Authenticated (${lat}ms)" else "Key or quota error")
                }
                "FINNHUB" -> {
                    val key = secretsStore.getApiKey("FINNHUB")
                    if (key.isBlank()) return@withContext ProviderHealthResult(providerCode, false, 0, "Missing API key")
                    val body = executeGet("https://finnhub.io/api/v1/quote?symbol=AAPL&token=$key")
                    val lat = System.currentTimeMillis() - start
                    val ok = body != null && body.contains("\"c\":")
                    ProviderHealthResult(providerCode, ok, lat, if (ok) "Authenticated (${lat}ms)" else "Key error")
                }
                "POLYGON" -> {
                    val key = secretsStore.getApiKey("POLYGON")
                    if (key.isBlank()) return@withContext ProviderHealthResult(providerCode, false, 0, "Missing API key")
                    val body = executeGet("https://api.polygon.io/v2/aggs/ticker/AAPL/prev?apiKey=$key")
                    val lat = System.currentTimeMillis() - start
                    val ok = body != null && body.contains("\"results\"")
                    ProviderHealthResult(providerCode, ok, lat, if (ok) "Authenticated (${lat}ms)" else "Key or quota error")
                }
                else -> ProviderHealthResult(providerCode, false, 0, "Unknown provider")
            }
        } catch (e: Exception) {
            ProviderHealthResult(providerCode, false, System.currentTimeMillis() - start, e.message ?: "Error")
        }
    }

    suspend fun fetchLiveNews(): Result<List<NewsEventItem>> = withContext(Dispatchers.IO) {
        val demoMode = secretsStore.isDemoMode()
        if (demoMode) {
            return@withContext Result.success(demoSampleNews())
        }
        try {
            val items = mutableListOf<NewsEventItem>()

            // 1. ForexFactory Economic Calendar (https://www.forexfactory.com/)
            items += fetchForexFactoryCalendar()

            val finnhubKey = secretsStore.getApiKey("FINNHUB")
            if (finnhubKey.isNotBlank()) {
                val fhBody = executeGet("https://finnhub.io/api/v1/news?category=general&token=$finnhubKey")
                if (fhBody != null) {
                    val arr = JSONArray(fhBody)
                    for (i in 0 until minOf(arr.length(), 10)) {
                        val obj = arr.getJSONObject(i)
                        val headline = obj.optString("headline")
                        if (headline.isNotBlank()) {
                            items += classifyHeadline(
                                id = "fh_${obj.optLong("id", i.toLong())}",
                                headline = headline,
                                source = obj.optString("source", "Finnhub"),
                                publishedMs = obj.optLong("datetime", 0L) * 1000L
                            )
                        }
                    }
                }
            }

            // Public CryptoCompare news feed (no key needed)
            val ccBody = executeGet("https://min-api.cryptocompare.com/data/v2/news/?lang=EN")
            if (ccBody != null) {
                val dataArr = JSONObject(ccBody).optJSONArray("Data") ?: JSONArray()
                for (i in 0 until minOf(dataArr.length(), 10)) {
                    val obj = dataArr.getJSONObject(i)
                    val title = obj.optString("title")
                    if (title.isNotBlank()) {
                        items += classifyHeadline(
                            id = "cc_${obj.optString("id", i.toString())}",
                            headline = title,
                            source = obj.optString("source_info").let {
                                runCatching { JSONObject(it).optString("name") }.getOrNull()
                            } ?: obj.optString("source", "CryptoCompare"),
                            publishedMs = obj.optLong("published_on", 0L) * 1000L
                        )
                    }
                }
            }

            if (items.isNotEmpty()) {
                Result.success(
                    items.sortedWith(
                        compareByDescending<NewsEventItem> { it.riskLevel.ordinal }
                            .thenByDescending { it.publishedAtMillis }
                    )
                )
            } else {
                Result.failure(MarketDataException("Unable to reach live financial news feeds."))
            }
        } catch (e: Exception) {
            Result.failure(MarketDataException("News feed error: ${e.localizedMessage}"))
        }
    }

    internal fun parseForexFactoryCalendarJson(jsonBody: String): List<NewsEventItem> =
        FundamentalIntelligenceEngine.parseForexFactoryFeed(
            rawPayload = jsonBody,
            sourceUrl = FundamentalIntelligenceEngine.FOREX_FACTORY_HOME_URL
        )

    fun parseDirectForexFactoryPayload(
        rawPayload: String,
        sourceUrl: String = FundamentalIntelligenceEngine.FOREX_FACTORY_HOME_URL
    ): Result<List<NewsEventItem>> {
        val parsed = FundamentalIntelligenceEngine.parseForexFactoryFeed(rawPayload, sourceUrl)
        return if (parsed.isNotEmpty()) {
            Result.success(
                parsed.sortedWith(
                    compareByDescending<NewsEventItem> { it.riskLevel.ordinal }
                        .thenBy { abs(it.publishedAtMillis - System.currentTimeMillis()) }
                )
            )
        } else {
            Result.failure(
                MarketDataException(
                    "No ForexFactory events recognized. Paste valid XML (<weeklyevents>), RSS (<rss>), JSON array, or calendar HTML."
                )
            )
        }
    }

    suspend fun fetchAndParseForexFactoryUrl(
        requestedUrl: String = FundamentalIntelligenceEngine.FOREX_FACTORY_HOME_URL
    ): Result<Pair<String, List<NewsEventItem>>> = withContext(Dispatchers.IO) {
        val normalized = requestedUrl.trim().ifBlank { FundamentalIntelligenceEngine.FOREX_FACTORY_HOME_URL }
        if (!FundamentalIntelligenceEngine.isAllowedForexFactoryUrl(normalized)) {
            return@withContext Result.failure(
                MarketDataException("Only https://www.forexfactory.com/ (or nfs.faireconomy.media) feeds are allowed.")
            )
        }
        val candidates = buildList {
            when (normalized.trimEnd('/')) {
                "https://www.forexfactory.com",
                "https://forexfactory.com",
                "https://www.forexfactory.com/calendar" -> {
                    add(FundamentalIntelligenceEngine.FOREX_FACTORY_CALENDAR_XML_URL)
                    add(FundamentalIntelligenceEngine.FOREX_FACTORY_RSS_URL)
                    add(normalized)
                    add(FundamentalIntelligenceEngine.FOREX_FACTORY_MIRROR_XML_URL)
                    add(FundamentalIntelligenceEngine.FOREX_FACTORY_MIRROR_JSON_URL)
                }
                "https://www.forexfactory.com/news" -> {
                    add(FundamentalIntelligenceEngine.FOREX_FACTORY_RSS_URL)
                    add(normalized)
                    add(FundamentalIntelligenceEngine.FOREX_FACTORY_MIRROR_JSON_URL)
                }
                else -> {
                    add(normalized)
                    if (normalized.contains("forexfactory.com", ignoreCase = true)) {
                        add(FundamentalIntelligenceEngine.FOREX_FACTORY_MIRROR_XML_URL)
                        add(FundamentalIntelligenceEngine.FOREX_FACTORY_MIRROR_JSON_URL)
                    }
                }
            }
        }.distinct()

        for (candidate in candidates) {
            val body = runCatching { executeGet(candidate) }.getOrNull() ?: continue
            val parsed = FundamentalIntelligenceEngine.parseForexFactoryFeed(body, candidate)
            if (parsed.isNotEmpty()) {
                val sorted = parsed.sortedWith(
                    compareByDescending<NewsEventItem> { it.riskLevel.ordinal }
                        .thenBy { abs(it.publishedAtMillis - System.currentTimeMillis()) }
                )
                return@withContext Result.success(candidate to sorted)
            }
        }
        Result.failure(
            MarketDataException("Unable to parse feed from $normalized (check network or paste XML/JSON/RSS feed directly).")
        )
    }

    private fun fetchForexFactoryCalendar(): List<NewsEventItem> {
        val collected = mutableListOf<NewsEventItem>()

        // Try direct https://www.forexfactory.com/ XML calendar first, then CDN mirror XML/JSON
        val calendarUrls = listOf(
            FundamentalIntelligenceEngine.FOREX_FACTORY_CALENDAR_XML_URL,
            FundamentalIntelligenceEngine.FOREX_FACTORY_MIRROR_JSON_URL,
            FundamentalIntelligenceEngine.FOREX_FACTORY_MIRROR_XML_URL
        )
        for (url in calendarUrls) {
            val body = runCatching { executeGet(url) }.getOrNull() ?: continue
            val parsed = FundamentalIntelligenceEngine.parseForexFactoryFeed(body, url)
            if (parsed.isNotEmpty()) {
                collected += parsed
                break
            }
        }

        // Also attempt https://www.forexfactory.com/rss for macro news headlines if reachable
        val rssBody = runCatching { executeGet(FundamentalIntelligenceEngine.FOREX_FACTORY_RSS_URL) }.getOrNull()
        if (rssBody != null) {
            collected += FundamentalIntelligenceEngine.parseForexFactoryFeed(
                rssBody,
                FundamentalIntelligenceEngine.FOREX_FACTORY_RSS_URL
            ).take(8)
        }

        return collected
            .distinctBy { it.headline + "_" + it.country }
            .sortedWith(
                compareByDescending<NewsEventItem> { it.riskLevel.ordinal }
                    .thenBy { abs(it.publishedAtMillis - System.currentTimeMillis()) }
            )
            .take(30)
    }

    private fun fetchBinanceCrypto(
        instrument: InstrumentConfig,
        timeframe: Timeframe,
        limit: Int
    ): MarketQuote? {
        val base = instrument.symbol.substringBefore("/").uppercase()
        val binanceSymbol = "${base}USDT"
        val url = "https://api.binance.com/api/v3/klines?symbol=$binanceSymbol&interval=${timeframe.binanceInterval}&limit=$limit"
        val body = executeGet(url) ?: return null
        val arr = runCatching { JSONArray(body) }.getOrNull() ?: return null
        if (arr.length() < 10) return null

        val now = System.currentTimeMillis()
        val candles = mutableListOf<Candle>()
        for (i in 0 until arr.length()) {
            val row = arr.getJSONArray(i)
            val openTime = row.getLong(0)
            val closeTime = row.getLong(6)
            candles += Candle(
                timestampMillis = openTime,
                open = row.getString(1).toDouble(),
                high = row.getString(2).toDouble(),
                low = row.getString(3).toDouble(),
                close = row.getString(4).toDouble(),
                volume = row.getString(5).toDouble(),
                closed = closeTime <= now
            )
        }
        val last = candles.last()
        val prev24h = candles.getOrElse((candles.size - 48).coerceAtLeast(0)) { candles.first() }
        val changePct = if (prev24h.close > 0) ((last.close - prev24h.close) / prev24h.close) * 100.0 else 0.0
        val recent24h = candles.takeLast(48)

        return MarketQuote(
            symbol = instrument.symbol,
            assetName = instrument.name,
            category = instrument.marketCategory,
            exchange = "BINANCE",
            price = last.close,
            change24hPct = changePct,
            high24h = recent24h.maxOf { it.high },
            low24h = recent24h.minOf { it.low },
            volume24h = recent24h.sumOf { it.volume },
            candles = candles,
            providerName = "Binance Spot REST",
            updatedAtMillis = now,
            delayed = false,
            demoData = false,
            stale = false
        )
    }

    private fun fetchTwelveData(
        instrument: InstrumentConfig,
        timeframe: Timeframe,
        limit: Int,
        apiKey: String
    ): MarketQuote? {
        if (apiKey.isBlank()) return null
        val tdSymbol = instrument.symbol
        val url = "https://api.twelvedata.com/time_series?symbol=$tdSymbol&interval=${timeframe.twelveDataInterval}&outputsize=$limit&apikey=$apiKey"
        val body = executeGet(url) ?: return null
        val json = runCatching { JSONObject(body) }.getOrNull() ?: return null
        val values = json.optJSONArray("values") ?: return null
        if (values.length() < 10) return null

        val candles = mutableListOf<Candle>()
        val sdf = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US).apply {
            timeZone = java.util.TimeZone.getTimeZone("UTC")
        }
        val sdfDate = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).apply {
            timeZone = java.util.TimeZone.getTimeZone("UTC")
        }

        for (i in values.length() - 1 downTo 0) {
            val row = values.getJSONObject(i)
            val dtStr = row.optString("datetime")
            val ts = runCatching {
                if (dtStr.length > 10) sdf.parse(dtStr)?.time else sdfDate.parse(dtStr)?.time
            }.getOrNull() ?: System.currentTimeMillis()
            candles += Candle(
                timestampMillis = ts,
                open = row.optString("open").toDoubleOrNull() ?: 0.0,
                high = row.optString("high").toDoubleOrNull() ?: 0.0,
                low = row.optString("low").toDoubleOrNull() ?: 0.0,
                close = row.optString("close").toDoubleOrNull() ?: 0.0,
                volume = row.optString("volume").toDoubleOrNull() ?: 100.0,
                closed = i > 0
            )
        }
        val last = candles.last()
        val prev = candles.getOrElse((candles.size - 24).coerceAtLeast(0)) { candles.first() }
        val chg = if (prev.close > 0) ((last.close - prev.close) / prev.close) * 100.0 else 0.0
        return MarketQuote(
            symbol = instrument.symbol,
            assetName = instrument.name,
            category = instrument.marketCategory,
            exchange = instrument.exchange,
            price = last.close,
            change24hPct = chg,
            high24h = candles.takeLast(24).maxOf { it.high },
            low24h = candles.takeLast(24).minOf { it.low },
            volume24h = candles.takeLast(24).sumOf { it.volume },
            candles = candles,
            providerName = "Twelve Data API",
            updatedAtMillis = System.currentTimeMillis(),
            delayed = false,
            demoData = false,
            stale = false
        )
    }

    private fun fetchPolygonStock(
        instrument: InstrumentConfig,
        timeframe: Timeframe,
        limit: Int,
        apiKey: String
    ): MarketQuote? {
        if (apiKey.isBlank() || instrument.marketCategory != MarketCategory.STOCK) return null
        val mult = when (timeframe) {
            Timeframe.M5 -> 5 to "minute"
            Timeframe.M15 -> 15 to "minute"
            Timeframe.M30 -> 30 to "minute"
            Timeframe.H1 -> 1 to "hour"
            Timeframe.H4 -> 4 to "hour"
            Timeframe.D1 -> 1 to "day"
            Timeframe.W1 -> 1 to "week"
        }
        val toDate = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())
        val fromDate = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US)
            .format(java.util.Date(System.currentTimeMillis() - 60L * 24 * 3600 * 1000))
        val url = "https://api.polygon.io/v2/aggs/ticker/${instrument.symbol}/range/${mult.first}/${mult.second}/$fromDate/$toDate?adjusted=true&sort=asc&limit=$limit&apiKey=$apiKey"
        val body = executeGet(url) ?: return null
        val results = runCatching { JSONObject(body).optJSONArray("results") }.getOrNull() ?: return null
        if (results.length() < 10) return null

        val candles = (0 until results.length()).map { i ->
            val r = results.getJSONObject(i)
            Candle(
                timestampMillis = r.getLong("t"),
                open = r.getDouble("o"),
                high = r.getDouble("h"),
                low = r.getDouble("l"),
                close = r.getDouble("c"),
                volume = r.optDouble("v", 100.0),
                closed = i < results.length() - 1
            )
        }
        val last = candles.last()
        val prev = candles.getOrElse((candles.size - 14).coerceAtLeast(0)) { candles.first() }
        val chg = if (prev.close > 0) ((last.close - prev.close) / prev.close) * 100.0 else 0.0
        return MarketQuote(
            symbol = instrument.symbol,
            assetName = instrument.name,
            category = MarketCategory.STOCK,
            exchange = instrument.exchange,
            price = last.close,
            change24hPct = chg,
            high24h = candles.takeLast(20).maxOf { it.high },
            low24h = candles.takeLast(20).minOf { it.low },
            volume24h = candles.takeLast(20).sumOf { it.volume },
            candles = candles,
            providerName = "Polygon.io",
            updatedAtMillis = System.currentTimeMillis(),
            delayed = true,
            demoData = false,
            stale = false
        )
    }

    private fun fetchYahooChart(
        instrument: InstrumentConfig,
        timeframe: Timeframe,
        limit: Int
    ): MarketQuote? {
        val yahooTicker = when (instrument.symbol.uppercase()) {
            "XAU/USD" -> "GC=F"
            "XAG/USD" -> "SI=F"
            "SP500", "US500", "SPX" -> "%5EGSPC"
            "NDX", "NAS100", "IXIC" -> "%5EIXIC"
            "DJI", "US30" -> "%5EDJI"
            else -> when (instrument.marketCategory) {
                MarketCategory.FOREX -> instrument.symbol.replace("/", "") + "=X"
                MarketCategory.CRYPTO -> instrument.symbol.replace("/USD", "-USD").replace("/", "-")
                MarketCategory.STOCK -> instrument.symbol.uppercase()
            }
        }
        val url = "https://query1.finance.yahoo.com/v8/finance/chart/$yahooTicker?interval=${timeframe.yahooInterval}&range=${timeframe.yahooRange}"
        val body = executeGet(url) ?: return null
        val root = runCatching { JSONObject(body) }.getOrNull() ?: return null
        val chart = root.optJSONObject("chart")?.optJSONArray("result")?.optJSONObject(0) ?: return null
        val timestamps = chart.optJSONArray("timestamp") ?: return null
        val quote = chart.optJSONObject("indicators")?.optJSONArray("quote")?.optJSONObject(0) ?: return null
        val opens = quote.optJSONArray("open") ?: return null
        val highs = quote.optJSONArray("high") ?: return null
        val lows = quote.optJSONArray("low") ?: return null
        val closes = quote.optJSONArray("close") ?: return null
        val vols = quote.optJSONArray("volume")

        val candles = mutableListOf<Candle>()
        for (i in 0 until timestamps.length()) {
            if (opens.isNull(i) || highs.isNull(i) || lows.isNull(i) || closes.isNull(i)) continue
            val o = opens.optDouble(i, Double.NaN)
            val h = highs.optDouble(i, Double.NaN)
            val l = lows.optDouble(i, Double.NaN)
            val c = closes.optDouble(i, Double.NaN)
            if (o.isNaN() || h.isNaN() || l.isNaN() || c.isNaN()) continue
            val v = if (vols != null && !vols.isNull(i)) vols.optDouble(i, 100.0) else 100.0
            candles += Candle(
                timestampMillis = timestamps.getLong(i) * 1000L,
                open = o,
                high = h,
                low = l,
                close = c,
                volume = v,
                closed = i < timestamps.length() - 1
            )
        }
        if (candles.size < 10) return null
        val trimmed = candles.takeLast(limit)
        val last = trimmed.last()
        val prev = trimmed.getOrElse((trimmed.size - 24).coerceAtLeast(0)) { trimmed.first() }
        val chg = if (prev.close > 0) ((last.close - prev.close) / prev.close) * 100.0 else 0.0
        val staleFlag = (System.currentTimeMillis() - last.timestampMillis) > 72L * 3600L * 1000L

        return MarketQuote(
            symbol = instrument.symbol,
            assetName = instrument.name,
            category = instrument.marketCategory,
            exchange = instrument.exchange,
            price = last.close,
            change24hPct = chg,
            high24h = trimmed.takeLast(24).maxOf { it.high },
            low24h = trimmed.takeLast(24).minOf { it.low },
            volume24h = trimmed.takeLast(24).sumOf { it.volume },
            candles = trimmed,
            providerName = "Yahoo Finance (Delayed)",
            updatedAtMillis = System.currentTimeMillis(),
            delayed = true,
            demoData = false,
            stale = staleFlag
        )
    }

    private fun fetchFrankfurterDailyFallback(instrument: InstrumentConfig): MarketQuote? {
        if (!instrument.symbol.contains("/") || instrument.symbol.startsWith("XA")) return null
        val parts = instrument.symbol.split("/")
        if (parts.size != 2) return null
        val base = parts[0]
        val quoteCcy = parts[1]
        val end = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())
        val start = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US)
            .format(java.util.Date(System.currentTimeMillis() - 120L * 24 * 3600 * 1000))
        val url = "https://api.frankfurter.app/$start..$end?from=$base&to=$quoteCcy"
        val body = executeGet(url) ?: return null
        val ratesObj = runCatching { JSONObject(body).optJSONObject("rates") }.getOrNull() ?: return null
        val keys = ratesObj.keys().asSequence().toList().sorted()
        if (keys.size < 10) return null

        val sdf = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US)
        val candles = mutableListOf<Candle>()
        var prevClose = 0.0
        for ((idx, dateKey) in keys.withIndex()) {
            val rate = ratesObj.getJSONObject(dateKey).optDouble(quoteCcy, 0.0)
            if (rate <= 0.0) continue
            val open = if (prevClose > 0.0) prevClose else rate
            val spread = rate * 0.0022
            candles += Candle(
                timestampMillis = sdf.parse(dateKey)?.time ?: System.currentTimeMillis(),
                open = open,
                high = maxOf(open, rate) + spread,
                low = minOf(open, rate) - spread,
                close = rate,
                volume = 1000.0,
                closed = idx < keys.size - 1
            )
            prevClose = rate
        }
        val last = candles.lastOrNull() ?: return null
        val prev = candles.getOrElse((candles.size - 2).coerceAtLeast(0)) { last }
        val chg = if (prev.close > 0) ((last.close - prev.close) / prev.close) * 100.0 else 0.0
        return MarketQuote(
            symbol = instrument.symbol,
            assetName = instrument.name,
            category = MarketCategory.FOREX,
            exchange = "ECB",
            price = last.close,
            change24hPct = chg,
            high24h = candles.takeLast(5).maxOf { it.high },
            low24h = candles.takeLast(5).minOf { it.low },
            volume24h = 0.0,
            candles = candles,
            providerName = "Frankfurter ECB Daily",
            updatedAtMillis = System.currentTimeMillis(),
            delayed = true,
            demoData = false,
            stale = false
        )
    }

    private fun executeGet(url: String): String? {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "Mozilla/5.0 (Linux; Android 15) GODMODE-AI-Terminal/1.0")
            .header("Accept", "application/json, application/xml, text/xml, application/rss+xml, text/html, */*;q=0.8")
            .build()
        return client.newCall(request).execute().use { resp ->
            if (resp.isSuccessful) resp.body?.string() else null
        }
    }

    private fun classifyHeadline(
        id: String,
        headline: String,
        source: String,
        publishedMs: Long
    ): NewsEventItem {
        val lower = headline.lowercase()
        val riskLevel = when {
            listOf("fomc", "fed", "ecb", "boe", "boj", "cpi", "inflation", "payroll", "nfp", "rate decision", "sec", "ban", "hack")
                .any { it in lower } -> EventRiskLevel.HIGH
            listOf("earnings", "gdp", "pmi", "etf", "guidance", "treasury", "oil", "tariff")
                .any { it in lower } -> EventRiskLevel.MEDIUM
            else -> EventRiskLevel.LOW
        }
        val bullWords = listOf("surge", "rally", "beats", "approval", "cut", "dovish", "growth", "record", "inflow", "breakout")
        val bearWords = listOf("drop", "plunge", "misses", "hawkish", "hike", "lawsuit", "crash", "selloff", "recession", "outflow")
        val bullHits = bullWords.count { it in lower }
        val bearHits = bearWords.count { it in lower }
        val bias = when {
            bullHits > bearHits -> "BULLISH"
            bearHits > bullHits -> "BEARISH"
            bullHits > 0 && bearHits > 0 -> "MIXED"
            else -> "NEUTRAL"
        }
        val related = mutableListOf<String>()
        if ("bitcoin" in lower || "btc" in lower) related += "BTC/USD"
        if ("ethereum" in lower || "eth" in lower) related += "ETH/USD"
        if ("solana" in lower || "sol" in lower) related += "SOL/USD"
        if ("dollar" in lower || "fed" in lower || "cpi" in lower) related += "EUR/USD"
        if ("gold" in lower) related += "XAU/USD"
        if ("apple" in lower) related += "AAPL"
        if ("nvidia" in lower) related += "NVDA"
        if ("tesla" in lower) related += "TSLA"
        if (related.isEmpty()) related += "MACRO"

        return NewsEventItem(
            id = id,
            headline = headline,
            source = source,
            publishedAtMillis = if (publishedMs > 0) publishedMs else System.currentTimeMillis(),
            relatedInstruments = related,
            impactBias = bias,
            riskLevel = riskLevel,
            verifiedSource = true,
            aiInterpretation = "Verified $source headline (${riskLevel.label}). Deterministic keyword bias: $bias."
        )
    }

    /**
     * Labeled DEMO MODE deterministic sample data used ONLY when user enables DEMO MODE
     * (never disguised as live prices).
     */
    fun buildLabeledDemoQuote(
        instrument: InstrumentConfig,
        timeframe: Timeframe,
        limit: Int = 220
    ): MarketQuote {
        val basePrice = when (instrument.symbol.uppercase()) {
            "EUR/USD" -> 1.0845
            "GBP/USD" -> 1.2680
            "USD/JPY" -> 152.40
            "USD/CHF" -> 0.8840
            "AUD/USD" -> 0.6540
            "NZD/USD" -> 0.5980
            "USD/CAD" -> 1.3890
            "EUR/JPY" -> 165.30
            "GBP/JPY" -> 193.20
            "XAU/USD" -> 2648.0
            "XAG/USD" -> 31.45
            "BTC/USD" -> 94500.0
            "ETH/USD" -> 3420.0
            "BNB/USD" -> 642.0
            "SOL/USD" -> 212.0
            "XRP/USD" -> 2.18
            "DOGE/USD" -> 0.382
            "ADA/USD" -> 0.945
            "AVAX/USD" -> 44.20
            "LINK/USD" -> 21.80
            "LTC/USD" -> 114.50
            "SP500" -> 6045.0
            "NDX" -> 19840.0
            "DJI" -> 44120.0
            "AAPL" -> 236.50
            "TSLA" -> 352.00
            "NVDA" -> 139.40
            "MSFT" -> 438.20
            "AMZN" -> 218.60
            "GOOGL" -> 184.50
            "META" -> 596.00
            "AMD" -> 141.20
            "NFLX" -> 885.00
            else -> 100.0
        }
        val seed = abs(instrument.symbol.hashCode() + timeframe.code.hashCode()) % 97
        val stepMs = timeframe.minutes * 60_000L
        val now = System.currentTimeMillis()
        val candles = mutableListOf<Candle>()
        var price = basePrice * 0.975
        val volScale = if (instrument.marketCategory == MarketCategory.CRYPTO) 0.0085 else 0.0032
        val driftBias = if (seed % 3 == 0) -0.00035 else 0.00055

        for (i in 0 until limit) {
            val phase = (i + seed) * 0.24
            val wave = sin(phase) * volScale + cos(phase * 0.43) * (volScale * 0.5)
            val open = price
            val delta = open * (driftBias + wave)
            val close = (open + delta).coerceAtLeast(basePrice * 0.5)
            val wick = open * volScale * (0.45 + ((i + seed) % 5) * 0.12)
            val high = maxOf(open, close) + wick
            val low = (minOf(open, close) - wick * 0.85).coerceAtLeast(basePrice * 0.4)
            candles += Candle(
                timestampMillis = now - (limit - i) * stepMs,
                open = open,
                high = high,
                low = low,
                close = close,
                volume = 1200.0 + ((i * 73 + seed) % 900).toDouble(),
                closed = i < limit - 1
            )
            price = close
        }

        val last = candles.last()
        val prev = candles.getOrElse((candles.size - 24).coerceAtLeast(0)) { candles.first() }
        val chg = ((last.close - prev.close) / prev.close) * 100.0
        return MarketQuote(
            symbol = instrument.symbol,
            assetName = instrument.name,
            category = instrument.marketCategory,
            exchange = "${instrument.exchange} (DEMO)",
            price = last.close,
            change24hPct = chg,
            high24h = candles.takeLast(24).maxOf { it.high },
            low24h = candles.takeLast(24).minOf { it.low },
            volume24h = candles.takeLast(24).sumOf { it.volume },
            candles = candles,
            providerName = "DEMO MODE (Sample Feed)",
            updatedAtMillis = now,
            delayed = true,
            demoData = true,
            stale = false
        )
    }

    private fun demoSampleNews(): List<NewsEventItem> {
        val now = System.currentTimeMillis()
        return listOf(
            NewsEventItem(
                id = "demo_news_1",
                headline = "[USD] DEMO SAMPLE: FOMC Rate Decision & Monetary Policy Statement",
                source = "ForexFactory Sample (DEMO MODE)",
                publishedAtMillis = now - 25 * 60_000L,
                relatedInstruments = listOf("EUR/USD", "GBP/USD", "XAU/USD"),
                impactBias = "MIXED",
                riskLevel = EventRiskLevel.HIGH,
                verifiedSource = false,
                aiInterpretation = "DEMO MODE sample ForexFactory calendar event. Disable DEMO MODE for live forexfactory.com impact feed.",
                country = "USD",
                forecast = "4.50%",
                previous = "4.50%",
                sourceUrl = "https://www.forexfactory.com/"
            ),
            NewsEventItem(
                id = "demo_news_2",
                headline = "DEMO SAMPLE: Institutional digital asset spot ETF inflows continue",
                source = "Sample Digital Feed (DEMO MODE)",
                publishedAtMillis = now - 70 * 60_000L,
                relatedInstruments = listOf("BTC/USD", "ETH/USD", "SOL/USD"),
                impactBias = "BULLISH",
                riskLevel = EventRiskLevel.MEDIUM,
                verifiedSource = false,
                aiInterpretation = "DEMO MODE sample headline. Live news requires network access."
            )
        )
    }
}
