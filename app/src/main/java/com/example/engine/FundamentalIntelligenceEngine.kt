package com.example.engine

import com.example.model.CurrencyMacroImpact
import com.example.model.EventRiskLevel
import com.example.model.FundamentalIntelligenceSnapshot
import com.example.model.NewsEventItem
import org.json.JSONArray
import org.w3c.dom.Element
import org.xml.sax.InputSource
import java.io.StringReader
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.math.abs

object FundamentalIntelligenceEngine {

    const val FOREX_FACTORY_HOME_URL = "https://www.forexfactory.com/"
    const val FOREX_FACTORY_CALENDAR_XML_URL = "https://www.forexfactory.com/ffcal_week_this.xml"
    const val FOREX_FACTORY_RSS_URL = "https://www.forexfactory.com/rss"
    const val FOREX_FACTORY_MIRROR_XML_URL = "https://nfs.faireconomy.media/ff_calendar_thisweek.xml"
    const val FOREX_FACTORY_MIRROR_JSON_URL = "https://nfs.faireconomy.media/ff_calendar_thisweek.json"

    private val CURRENCY_PRIORITY = listOf("USD", "EUR", "GBP", "JPY", "CHF", "AUD", "NZD", "CAD")

    private val INVERSE_MACRO_KEYWORDS = listOf(
        "unemployment", "jobless", "claims", "deficit", "layoff"
    )

    private val ALLOWED_FF_HOSTS = setOf(
        "www.forexfactory.com",
        "forexfactory.com",
        "nfs.faireconomy.media"
    )

    fun isAllowedForexFactoryUrl(url: String): Boolean {
        val trimmed = url.trim()
        if (!trimmed.startsWith("https://", ignoreCase = true)) return false
        val host = trimmed.removePrefix("https://")
            .removePrefix("HTTPS://")
            .substringBefore("/")
            .substringBefore("?")
            .lowercase(Locale.US)
        return host in ALLOWED_FF_HOSTS
    }

    /**
     * Multi-format parser for https://www.forexfactory.com/ feeds:
     * 1. JSON calendar feed (ff_calendar_thisweek.json)
     * 2. Weekly Calendar XML (<weeklyevents><event>...)
     * 3. RSS / Atom news feed (<rss><channel><item>... / <feed><entry>...)
     * 4. ForexFactory Calendar HTML (calendar__row / calendar_row markup)
     */
    fun parseForexFactoryFeed(
        rawPayload: String,
        sourceUrl: String = FOREX_FACTORY_HOME_URL,
        nowMillis: Long = System.currentTimeMillis()
    ): List<NewsEventItem> {
        val trimmed = rawPayload.trim()
        if (trimmed.isEmpty()) return emptyList()

        // 1. JSON Calendar Feed
        if (trimmed.startsWith("[")) {
            val jsonEvents = parseForexFactoryJson(trimmed, sourceUrl, nowMillis)
            if (jsonEvents.isNotEmpty()) return jsonEvents
        }

        // 2. XML Calendar (<weeklyevents>) or RSS/Atom Feed
        if (trimmed.startsWith("<")) {
            val lowerHead = trimmed.take(600).lowercase(Locale.US)
            if ("<weeklyevents" in lowerHead || ("<event>" in lowerHead && "<impact>" in lowerHead)) {
                val xmlEvents = parseForexFactoryCalendarXml(trimmed, sourceUrl, nowMillis)
                if (xmlEvents.isNotEmpty()) return xmlEvents
            }
            if ("<rss" in lowerHead || "<channel" in lowerHead || "<feed" in lowerHead || "<item>" in lowerHead) {
                val rssEvents = parseForexFactoryRssXml(trimmed, sourceUrl, nowMillis)
                if (rssEvents.isNotEmpty()) return rssEvents
            }
        }

        // 3. HTML Calendar / News Fallback
        if ("calendar__row" in trimmed || "calendar_row" in trimmed || "<tr" in trimmed.lowercase(Locale.US)) {
            val htmlEvents = parseForexFactoryHtml(trimmed, sourceUrl, nowMillis)
            if (htmlEvents.isNotEmpty()) return htmlEvents
        }

        return emptyList()
    }

    internal fun parseForexFactoryJson(
        jsonBody: String,
        sourceUrl: String = FOREX_FACTORY_HOME_URL,
        nowMillis: Long = System.currentTimeMillis()
    ): List<NewsEventItem> {
        val arr = runCatching { JSONArray(jsonBody) }.getOrNull() ?: return emptyList()
        val out = mutableListOf<NewsEventItem>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val title = decodeHtmlEntities(obj.optString("title").trim())
            if (title.isBlank()) continue
            val country = obj.optString("country").trim().uppercase(Locale.US)
            val impactRaw = obj.optString("impact").trim()
            val forecast = obj.optString("forecast").trim()
            val previous = obj.optString("previous").trim()
            val actual = obj.optString("actual").trim()
            val dateStr = obj.optString("date").trim()
            val itemUrl = obj.optString("url").trim().ifBlank { sourceUrl }
            val eventMs = parseIsoTimestamp(dateStr) ?: nowMillis

            out += buildCalendarEventItem(
                idPrefix = "ff_json_$i",
                title = title,
                country = country,
                impactRaw = impactRaw,
                forecast = forecast,
                previous = previous,
                actual = actual,
                eventMs = eventMs,
                sourceUrl = itemUrl,
                feedFormat = "JSON Calendar"
            )
        }
        return out
    }

    internal fun parseForexFactoryCalendarXml(
        xmlBody: String,
        sourceUrl: String = FOREX_FACTORY_CALENDAR_XML_URL,
        nowMillis: Long = System.currentTimeMillis()
    ): List<NewsEventItem> {
        val doc = parseSafeXmlDocument(xmlBody) ?: return emptyList()
        val nodes = doc.getElementsByTagName("event")
        val out = mutableListOf<NewsEventItem>()
        for (i in 0 until nodes.length) {
            val el = nodes.item(i) as? Element ?: continue
            val title = decodeHtmlEntities(tagText(el, "title"))
            if (title.isBlank()) continue
            val country = tagText(el, "country").uppercase(Locale.US)
            val dateStr = tagText(el, "date")
            val timeStr = tagText(el, "time")
            val impactRaw = tagText(el, "impact")
            val forecast = tagText(el, "forecast")
            val previous = tagText(el, "previous")
            val actual = tagText(el, "actual")
            val itemUrl = tagText(el, "url").ifBlank { sourceUrl }
            val eventMs = parseXmlDateTime(dateStr, timeStr) ?: nowMillis

            out += buildCalendarEventItem(
                idPrefix = "ff_xml_$i",
                title = title,
                country = country,
                impactRaw = impactRaw,
                forecast = forecast,
                previous = previous,
                actual = actual,
                eventMs = eventMs,
                sourceUrl = itemUrl,
                feedFormat = "XML Calendar"
            )
        }
        return out
    }

    internal fun parseForexFactoryRssXml(
        rssBody: String,
        sourceUrl: String = FOREX_FACTORY_RSS_URL,
        nowMillis: Long = System.currentTimeMillis()
    ): List<NewsEventItem> {
        val doc = parseSafeXmlDocument(rssBody) ?: return emptyList()
        val items = doc.getElementsByTagName("item")
        val entries = if (items.length > 0) items else doc.getElementsByTagName("entry")
        val out = mutableListOf<NewsEventItem>()
        for (i in 0 until minOf(entries.length, 30)) {
            val el = entries.item(i) as? Element ?: continue
            val title = decodeHtmlEntities(tagText(el, "title"))
            if (title.isBlank()) continue
            val desc = stripHtmlTags(decodeHtmlEntities(tagText(el, "description").ifBlank { tagText(el, "summary") }))
            val link = tagText(el, "link").ifBlank { sourceUrl }
            val pubDate = tagText(el, "pubDate").ifBlank { tagText(el, "updated") }
            val publishedMs = parseRssDate(pubDate) ?: nowMillis

            val combined = "$title $desc".lowercase(Locale.US)
            val country = inferCountryFromText(combined)
            val riskLevel = inferHeadlineRisk(combined)
            val bias = inferHeadlineBias(combined)
            val related = mapRelatedInstruments(country, combined)

            out += NewsEventItem(
                id = "ff_rss_${title.hashCode()}_$i",
                headline = if (country.isNotBlank() && !title.startsWith("[")) "[$country] $title" else title,
                source = "ForexFactory",
                publishedAtMillis = publishedMs,
                relatedInstruments = related,
                impactBias = bias,
                riskLevel = riskLevel,
                verifiedSource = true,
                aiInterpretation = buildString {
                    append(desc.take(180).ifBlank { "ForexFactory RSS market intelligence headline" })
                    append(" — Source: forexfactory.com (RSS)")
                },
                country = country,
                sourceUrl = link,
                feedFormat = "RSS News"
            )
        }
        return out
    }

    internal fun parseForexFactoryHtml(
        htmlBody: String,
        sourceUrl: String = FOREX_FACTORY_HOME_URL,
        nowMillis: Long = System.currentTimeMillis()
    ): List<NewsEventItem> {
        val rowRegex = Regex("<tr[^>]*class=[\"'][^\"']*calendar_{1,2}row[^\"']*[\"'][^>]*>(.*?)</tr>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
        val out = mutableListOf<NewsEventItem>()
        val matches = rowRegex.findAll(htmlBody).take(40)
        var idx = 0
        for (m in matches) {
            val row = m.groupValues[1]
            val title = extractHtmlCellText(row, "calendar__event-title")
                .ifBlank { extractHtmlCellText(row, "calendar__event") }
            if (title.isBlank()) continue
            val country = extractHtmlCellText(row, "calendar__currency").uppercase(Locale.US)
            val impactCell = Regex("<td[^>]*class=\"[^\"]*calendar__impact[^\"]*\"[^>]*>(.*?)</td>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
                .find(row)?.groupValues?.get(1).orEmpty().lowercase(Locale.US)
            val impactRaw = when {
                "impact-red" in impactCell || "high" in impactCell -> "High"
                "impact-ora" in impactCell || "medium" in impactCell -> "Medium"
                else -> "Low"
            }
            val actual = extractHtmlCellText(row, "calendar__actual")
            val forecast = extractHtmlCellText(row, "calendar__forecast")
            val previous = extractHtmlCellText(row, "calendar__previous")

            out += buildCalendarEventItem(
                idPrefix = "ff_html_${idx++}",
                title = title,
                country = country,
                impactRaw = impactRaw,
                forecast = forecast,
                previous = previous,
                actual = actual,
                eventMs = nowMillis,
                sourceUrl = sourceUrl,
                feedFormat = "HTML Calendar"
            )
        }
        return out
    }

    private fun buildCalendarEventItem(
        idPrefix: String,
        title: String,
        country: String,
        impactRaw: String,
        forecast: String,
        previous: String,
        actual: String,
        eventMs: Long,
        sourceUrl: String,
        feedFormat: String
    ): NewsEventItem {
        val riskLevel = when {
            impactRaw.contains("high", ignoreCase = true) -> EventRiskLevel.HIGH
            impactRaw.contains("med", ignoreCase = true) -> EventRiskLevel.MEDIUM
            else -> EventRiskLevel.LOW
        }
        val related = mapRelatedInstruments(country, title.lowercase(Locale.US))
        val surpriseBias = computeCurrencySurpriseBias(title, actual, forecast, previous)
        val impactBias = when {
            surpriseBias != "NEUTRAL" -> surpriseBias
            riskLevel == EventRiskLevel.HIGH -> "MIXED"
            else -> "NEUTRAL"
        }

        val details = buildList {
            if (country.isNotBlank()) add(country)
            add("${impactRaw.ifBlank { "Low" }} Impact")
            if (actual.isNotBlank()) add("Actual: $actual")
            if (forecast.isNotBlank()) add("Forecast: $forecast")
            if (previous.isNotBlank()) add("Previous: $previous")
            if (surpriseBias == "BULLISH" || surpriseBias == "BEARISH") {
                add("${country.ifBlank { "Macro" }} Surprise: $surpriseBias")
            }
        }.joinToString(" • ")

        return NewsEventItem(
            id = "${idPrefix}_${country}_${title.hashCode()}",
            headline = if (country.isNotBlank()) "[$country] $title" else title,
            source = "ForexFactory",
            publishedAtMillis = eventMs,
            relatedInstruments = related,
            impactBias = impactBias,
            riskLevel = riskLevel,
            verifiedSource = true,
            aiInterpretation = "$details — Source: forexfactory.com ($feedFormat)",
            country = country,
            forecast = forecast,
            previous = previous,
            actual = actual,
            sourceUrl = sourceUrl.ifBlank { FOREX_FACTORY_HOME_URL },
            feedFormat = feedFormat
        )
    }

    /**
     * Computes deterministic macro surprise bias for the event's currency
     * from Actual vs Forecast (or Actual vs Previous when Forecast is blank).
     */
    fun computeCurrencySurpriseBias(
        title: String,
        actual: String,
        forecast: String,
        previous: String
    ): String {
        val actualVal = parseNumericMetric(actual) ?: return "NEUTRAL"
        val baselineVal = parseNumericMetric(forecast) ?: parseNumericMetric(previous) ?: return "NEUTRAL"
        val delta = actualVal - baselineVal
        if (abs(delta) < 1e-6) return "NEUTRAL"
        val lower = title.lowercase(Locale.US)
        val isInverse = INVERSE_MACRO_KEYWORDS.any { it in lower }
        val bullishCurrency = if (isInverse) delta < 0 else delta > 0
        return if (bullishCurrency) "BULLISH" else "BEARISH"
    }

    internal fun parseNumericMetric(raw: String): Double? {
        val cleaned = raw.trim()
        if (cleaned.isBlank()) return null
        val mult = when {
            cleaned.endsWith("T", ignoreCase = true) -> 1_000_000_000_000.0
            cleaned.endsWith("B", ignoreCase = true) -> 1_000_000_000.0
            cleaned.endsWith("M", ignoreCase = true) -> 1_000_000.0
            cleaned.endsWith("K", ignoreCase = true) -> 1_000.0
            else -> 1.0
        }
        val numStr = cleaned.replace(Regex("[^0-9.\\-]"), "")
        val base = numStr.toDoubleOrNull() ?: return null
        return base * mult
    }

    /**
     * Translates a currency macro bias (e.g. USD BULLISH) into an instrument bias
     * (e.g. EUR/USD BEARISH, USD/JPY BULLISH, XAU/USD BEARISH).
     */
    fun translateCurrencyBiasToSymbol(symbol: String, currency: String, currencyBias: String): String {
        if (currencyBias != "BULLISH" && currencyBias != "BEARISH") return currencyBias
        val cleanCcy = currency.uppercase(Locale.US)
        val upperSym = symbol.uppercase(Locale.US)
        if (upperSym.contains("/")) {
            val parts = upperSym.split("/")
            val base = parts.getOrNull(0).orEmpty()
            val quote = parts.getOrNull(1).orEmpty()
            return when {
                base == cleanCcy -> currencyBias
                quote == cleanCcy -> if (currencyBias == "BULLISH") "BEARISH" else "BULLISH"
                else -> "MIXED"
            }
        }
        // Equities / NASDAQ & NYSE: hawkish/hot USD data often creates discount-rate headwinds; softer USD supports risk assets
        if (cleanCcy == "USD") {
            return "MIXED"
        }
        return "NEUTRAL"
    }

    /**
     * Aggregates parsed ForexFactory + market news items into a structured Fundamental Intelligence Snapshot.
     */
    fun analyzeFundamentals(
        selectedSymbol: String,
        events: List<NewsEventItem>,
        lastParsedSource: String = FOREX_FACTORY_HOME_URL,
        nowMillis: Long = System.currentTimeMillis()
    ): FundamentalIntelligenceSnapshot {
        val ffEvents = events.filter {
            it.source.contains("ForexFactory", ignoreCase = true) ||
                it.sourceUrl.contains("forexfactory.com", ignoreCase = true)
        }
        val highCount = events.count { it.riskLevel == EventRiskLevel.HIGH }
        val medCount = events.count { it.riskLevel == EventRiskLevel.MEDIUM }

        val activeEvents = events.filter { ev ->
            val within4h = if (ev.source.contains("ForexFactory", ignoreCase = true)) {
                abs(ev.publishedAtMillis - nowMillis) <= 4L * 3600L * 1000L
            } else true
            ev.riskLevel == EventRiskLevel.HIGH && within4h &&
                (ev.relatedInstruments.contains(selectedSymbol) || ev.relatedInstruments.contains("MACRO"))
        }

        val activeRiskWindow = activeEvents.isNotEmpty()
        val nearestActive = activeEvents.minByOrNull { abs(it.publishedAtMillis - nowMillis) }
        val activeWindowSummary = if (nearestActive != null) {
            val deltaMin = ((nearestActive.publishedAtMillis - nowMillis) / 60_000L)
            val timing = when {
                abs(deltaMin) <= 15L -> "LIVE NOW"
                deltaMin > 0L -> "in ${formatMinutes(deltaMin)}"
                else -> "${formatMinutes(abs(deltaMin))} ago"
            }
            "${nearestActive.headline} ($timing)"
        } else {
            "No blocking High-Impact ForexFactory events within ±4h for $selectedSymbol"
        }

        val byCurrency = events.filter { it.country.isNotBlank() }.groupBy { it.country.uppercase(Locale.US) }
        val orderedCurrencies = (CURRENCY_PRIORITY + byCurrency.keys).distinct()
        val currencyImpacts = orderedCurrencies.mapNotNull { ccy ->
            val list = byCurrency[ccy] ?: return@mapNotNull null
            val bull = list.count { it.impactBias == "BULLISH" }
            val bear = list.count { it.impactBias == "BEARISH" }
            val netBias = when {
                bull > bear -> "BULLISH"
                bear > bull -> "BEARISH"
                bull > 0 && bear > 0 -> "MIXED"
                else -> "NEUTRAL"
            }
            val top = list.maxWithOrNull(
                compareBy<NewsEventItem> { it.riskLevel.ordinal }
                    .thenByDescending { it.actual.isNotBlank() }
            )?.headline.orEmpty()
            CurrencyMacroImpact(
                currency = ccy,
                highCount = list.count { it.riskLevel == EventRiskLevel.HIGH },
                mediumCount = list.count { it.riskLevel == EventRiskLevel.MEDIUM },
                lowCount = list.count { it.riskLevel == EventRiskLevel.LOW },
                netBias = netBias,
                surpriseEvents = list.count { it.actual.isNotBlank() && (it.impactBias == "BULLISH" || it.impactBias == "BEARISH") },
                topHeadline = top
            )
        }

        // Compute directional bias for selectedSymbol from related events
        val relatedEvents = events.filter {
            it.relatedInstruments.contains(selectedSymbol) || it.relatedInstruments.contains("MACRO")
        }
        var symBull = 0
        var symBear = 0
        for (ev in relatedEvents) {
            val translated = if (ev.country.isNotBlank() && ev.source.contains("ForexFactory", ignoreCase = true)) {
                translateCurrencyBiasToSymbol(selectedSymbol, ev.country, ev.impactBias)
            } else ev.impactBias
            when (translated) {
                "BULLISH" -> symBull++
                "BEARISH" -> symBear++
            }
        }
        val selectedSymbolBias = when {
            activeRiskWindow -> "EVENT_CAUTION"
            symBull > symBear -> "BULLISH"
            symBear > symBull -> "BEARISH"
            symBull > 0 && symBear > 0 -> "MIXED"
            else -> "NEUTRAL"
        }
        val selectedSymbolRiskNote = when {
            activeRiskWindow -> "Capital preservation active: High-impact macro release within ±4h window."
            relatedEvents.isEmpty() -> "No macro surprises affecting $selectedSymbol; technical structure governs setup."
            else -> "${relatedEvents.size} macro/news drivers tracked for $selectedSymbol (Bull=$symBull, Bear=$symBear)."
        }

        val formats = ffEvents.mapNotNull { it.feedFormat.takeIf(String::isNotBlank) }.distinct()

        return FundamentalIntelligenceSnapshot(
            selectedSymbol = selectedSymbol,
            totalEvents = events.size,
            forexFactoryCount = ffEvents.size,
            highImpactCount = highCount,
            mediumImpactCount = medCount,
            activeRiskWindow = activeRiskWindow,
            activeWindowSummary = activeWindowSummary,
            selectedSymbolBias = selectedSymbolBias,
            selectedSymbolRiskNote = selectedSymbolRiskNote,
            currencyImpacts = currencyImpacts,
            feedFormatsDetected = formats,
            lastParsedSource = lastParsedSource,
            lastParsedAtMillis = nowMillis
        )
    }

    private fun mapRelatedInstruments(country: String, lowerTitle: String): List<String> {
        val out = linkedSetOf<String>()
        when (country) {
            "USD" -> out += listOf("EUR/USD", "GBP/USD", "USD/JPY", "USD/CHF", "USD/CAD", "XAU/USD", "BTC/USD", "AAPL", "NVDA")
            "EUR" -> out += listOf("EUR/USD", "EUR/JPY")
            "GBP" -> out += listOf("GBP/USD", "GBP/JPY")
            "JPY" -> out += listOf("USD/JPY", "EUR/JPY", "GBP/JPY")
            "CHF" -> out += listOf("USD/CHF")
            "AUD" -> out += listOf("AUD/USD")
            "NZD" -> out += listOf("NZD/USD")
            "CAD" -> out += listOf("USD/CAD")
        }
        if ("gold" in lowerTitle || "xau" in lowerTitle) out += "XAU/USD"
        if ("bitcoin" in lowerTitle || "btc" in lowerTitle || "crypto" in lowerTitle) out += listOf("BTC/USD", "ETH/USD")
        if (out.isEmpty()) out += "MACRO"
        return out.toList()
    }

    private fun inferCountryFromText(lower: String): String = when {
        listOf("fed", "fomc", "us ", "u.s.", "usd", "powell", "nfp", "payroll", "nasdaq", "nyse").any { it in lower } -> "USD"
        listOf("ecb", "euro", "eur", "lagarde", "germany", "german", "eurozone").any { it in lower } -> "EUR"
        listOf("boe", "uk ", "u.k.", "gbp", "pound", "bailey", "britain").any { it in lower } -> "GBP"
        listOf("boj", "japan", "jpy", "yen", "ueda").any { it in lower } -> "JPY"
        listOf("snb", "swiss", "chf").any { it in lower } -> "CHF"
        listOf("rba", "australia", "aud").any { it in lower } -> "AUD"
        listOf("rbnz", "new zealand", "nzd").any { it in lower } -> "NZD"
        listOf("boc", "canada", "cad", "loonie").any { it in lower } -> "CAD"
        else -> ""
    }

    private fun inferHeadlineRisk(lower: String): EventRiskLevel = when {
        listOf("fomc", "fed", "ecb", "boe", "boj", "cpi", "inflation", "payroll", "nfp", "rate decision", "gdp").any { it in lower } -> EventRiskLevel.HIGH
        listOf("pmi", "retail", "employment", "treasury", "yield", "tariff", "oil", "speech").any { it in lower } -> EventRiskLevel.MEDIUM
        else -> EventRiskLevel.LOW
    }

    private fun inferHeadlineBias(lower: String): String {
        val bull = listOf("surge", "rally", "beats", "strong", "growth", "hawkish", "rises", "higher").count { it in lower }
        val bear = listOf("drop", "plunge", "misses", "weak", "dovish", "falls", "lower", "recession").count { it in lower }
        return when {
            bull > bear -> "BULLISH"
            bear > bull -> "BEARISH"
            bull > 0 && bear > 0 -> "MIXED"
            else -> "NEUTRAL"
        }
    }

    private fun parseSafeXmlDocument(xml: String) = runCatching {
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = false
            isExpandEntityReferences = false
            runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
            runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
            runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
            runCatching { setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false) }
        }
        factory.newDocumentBuilder().parse(InputSource(StringReader(xml)))
    }.getOrNull()

    private fun tagText(parent: Element, tagName: String): String {
        val list = parent.getElementsByTagName(tagName)
        if (list.length == 0) return ""
        return list.item(0)?.textContent?.trim().orEmpty()
    }

    private fun extractHtmlCellText(rowHtml: String, classMarker: String): String {
        val cellRegex = Regex("<td[^>]*class=\"[^\"]*$classMarker[^\"]*\"[^>]*>(.*?)</td>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
        val cell = cellRegex.find(rowHtml)?.groupValues?.get(1) ?: return ""
        return stripHtmlTags(decodeHtmlEntities(cell)).trim()
    }

    private fun stripHtmlTags(html: String): String =
        html.replace(Regex("<[^>]+>"), " ").replace(Regex("\\s+"), " ").trim()

    private fun decodeHtmlEntities(text: String): String = text
        .replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace("&nbsp;", " ")

    private fun parseIsoTimestamp(dateStr: String): Long? {
        if (dateStr.isBlank()) return null
        val patterns = listOf(
            "yyyy-MM-dd'T'HH:mm:ssXXX",
            "yyyy-MM-dd'T'HH:mm:ss'Z'",
            "yyyy-MM-dd HH:mm:ss"
        )
        for (p in patterns) {
            val parsed = runCatching {
                SimpleDateFormat(p, Locale.US).parse(dateStr)?.time
            }.getOrNull()
            if (parsed != null) return parsed
        }
        return null
    }

    private fun parseXmlDateTime(dateStr: String, timeStr: String): Long? {
        if (dateStr.isBlank()) return null
        val cleanTime = timeStr.trim()
        val estTz = TimeZone.getTimeZone("America/New_York")
        if (cleanTime.isNotBlank() && !cleanTime.equals("All Day", ignoreCase = true) && !cleanTime.equals("Tentative", ignoreCase = true)) {
            val formats = listOf("MM-dd-yyyy h:mma", "MM-dd-yyyy HH:mm", "yyyy-MM-dd h:mma", "yyyy-MM-dd HH:mm")
            for (fmt in formats) {
                val parsed = runCatching {
                    SimpleDateFormat(fmt, Locale.US).apply { timeZone = estTz }.parse("$dateStr $cleanTime")?.time
                }.getOrNull()
                if (parsed != null) return parsed
            }
        }
        return runCatching {
            SimpleDateFormat("MM-dd-yyyy", Locale.US).apply { timeZone = estTz }.parse(dateStr)?.time
        }.getOrNull() ?: parseIsoTimestamp(dateStr)
    }

    private fun parseRssDate(pubDate: String): Long? {
        if (pubDate.isBlank()) return null
        val formats = listOf(
            "EEE, dd MMM yyyy HH:mm:ss Z",
            "EEE, dd MMM yyyy HH:mm:ss zzz",
            "yyyy-MM-dd'T'HH:mm:ssXXX"
        )
        for (fmt in formats) {
            val parsed = runCatching {
                SimpleDateFormat(fmt, Locale.US).parse(pubDate)?.time
            }.getOrNull()
            if (parsed != null) return parsed
        }
        return null
    }

    private fun formatMinutes(totalMins: Long): String {
        val h = totalMins / 60L
        val m = totalMins % 60L
        return if (h > 0) "${h}h ${m}m" else "${m}m"
    }
}
