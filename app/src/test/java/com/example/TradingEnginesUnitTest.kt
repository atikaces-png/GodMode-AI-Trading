package com.example

import com.example.engine.AlertPolicyEngine
import com.example.engine.AudioAlertTone
import com.example.engine.BacktestEngine
import com.example.engine.ChartViewportMath
import com.example.engine.CorrelationEngine
import com.example.engine.CorrelationPreset
import com.example.engine.CorrelationRegime
import com.example.engine.CustomRuleEngine
import com.example.engine.FundamentalIntelligenceEngine
import com.example.engine.MarketSentimentEngine
import com.example.engine.OutcomeTracker
import com.example.engine.PatternFamily
import com.example.engine.PatternRecognitionEngine
import com.example.engine.PatternStage
import com.example.engine.PerformanceCalculator
import com.example.engine.RiskEngine
import com.example.engine.RuleBlock
import com.example.engine.RuleConditionType
import com.example.engine.RuleLogicOperator
import com.example.engine.SentimentZone
import com.example.engine.SignalEngine
import com.example.engine.TechnicalIndicators
import com.example.engine.TradeJournalEngine
import com.example.engine.VolatilityHeatmapEngine
import com.example.engine.VolatilityRegime
import com.example.model.CustomScannerRule
import com.example.model.EmotionState
import com.example.model.ScreenshotSource
import com.example.model.SignalEvaluation
import com.example.model.TradeJournalEntry
import com.example.model.TradeOutcome
import com.example.scanner.AudioAlertPlayer
import com.example.model.BacktestParams
import com.example.model.Candle
import com.example.model.EventRiskLevel
import com.example.model.MarketCategory
import com.example.model.MarketQuote
import com.example.model.NewsEventItem
import com.example.model.PerformanceRange
import com.example.model.SignalDirection
import com.example.model.SignalQualityTier
import com.example.model.SignalStatus
import com.example.model.Timeframe
import com.example.model.TradingSignal
import com.example.model.UserProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sin

class TradingEnginesUnitTest {

    private fun generateUptrendCandles(count: Int = 120, startPrice: Double = 100.0): List<Candle> {
        val baseTime = 1_700_000_000_000L
        return (0 until count).map { i ->
            val open = startPrice + i * 0.45 + sin(i * 0.35) * 0.2
            val close = open + 0.55
            val high = close + 0.35
            val low = open - 0.25
            Candle(
                timestampMillis = baseTime + i * 1_800_000L,
                open = open,
                high = high,
                low = low,
                close = close,
                volume = 1_000.0 + (i % 7) * 150.0 + if (i == count - 1) 1_500.0 else 0.0,
                closed = true
            )
        }
    }

    private fun generateChoppyCandles(count: Int = 120, center: Double = 100.0): List<Candle> {
        val baseTime = 1_700_000_000_000L
        return (0 until count).map { i ->
            val delta = if (i % 2 == 0) 0.6 else -0.6
            val open = center + (if (i % 2 == 0) -0.3 else 0.3)
            val close = open + delta
            Candle(
                timestampMillis = baseTime + i * 1_800_000L,
                open = open,
                high = maxOf(open, close) + 0.4,
                low = minOf(open, close) - 0.4,
                close = close,
                volume = 800.0,
                closed = true
            )
        }
    }

    @Test
    fun `confirmedCandles excludes unfinished trailing bar and flags it`() {
        val base = generateUptrendCandles(10)
        val withOpen = base + base.last().copy(
            timestampMillis = base.last().timestampMillis + 1_800_000L,
            closed = false
        )
        val (closed, unfinished) = TechnicalIndicators.confirmedCandles(withOpen)
        assertTrue(unfinished)
        assertEquals(10, closed.size)
        assertTrue(closed.all { it.closed })
    }

    @Test
    fun `technical indicators compute bounded values and detect engulfing`() {
        val uptrend = generateUptrendCandles(120)
        val snap = TechnicalIndicators.analyze(uptrend)

        assertTrue(snap.rsi14 in 50.0..100.0)
        assertTrue(snap.ema9 > snap.ema21)
        assertTrue(snap.ema21 > snap.ema50)
        assertTrue(snap.bollingerUpper > snap.bollingerMiddle)
        assertTrue(snap.bollingerMiddle > snap.bollingerLower)
        assertTrue(snap.atr14 > 0.0)
        assertEquals("BULLISH", snap.trendDirection)
        assertFalse(snap.unfinishedCandle)

        // Craft explicit Bullish Engulfing at end of series
        val base = generateChoppyCandles(20, 100.0).dropLast(2)
        val bearishPrev = Candle(1_700_050_000_000L, open = 100.8, high = 101.0, low = 99.9, close = 100.0, volume = 900.0, closed = true)
        val bullishEngulf = Candle(1_700_051_800_000L, open = 99.8, high = 101.5, low = 99.7, close = 101.3, volume = 1800.0, closed = true)
        val paSnap = TechnicalIndicators.analyze(base + bearishPrev + bullishEngulf)
        assertTrue(paSnap.priceActionPatterns.contains("Bullish Engulfing"))
    }

    @Test
    fun `signal engine outputs WAIT on conflict or event risk and respects calibration cap`() {
        val bullishPrimary = generateUptrendCandles(140, 100.0)
        val bullishH1 = generateUptrendCandles(140, 100.0)
        val bullishH4 = generateUptrendCandles(140, 100.0)

        val tfMap = mapOf(
            Timeframe.M30 to bullishPrimary,
            Timeframe.H1 to bullishH1,
            Timeframe.H4 to bullishH4
        )

        val eval = SignalEngine.evaluateInstrument(
            symbol = "BTC/USD",
            assetName = "Bitcoin",
            category = MarketCategory.CRYPTO,
            primaryTimeframe = Timeframe.M30,
            timeframeCandles = tfMap,
            historicalResolvedSignals = emptyList(),
            hasHighEventNewsRisk = false
        )
        assertNotNull(eval)
        // Without >= 5 OOS trades, score must be capped at <= 88 (never Exceptional 90-100)
        assertTrue(eval!!.confidenceScore <= 88)
        assertTrue(eval.qualityTier != SignalQualityTier.EXCEPTIONAL)
        if (eval.actionable) {
            assertEquals("BUY", eval.verdict)
            assertTrue(eval.stopLoss < eval.entryPrice)
            assertTrue(eval.takeProfit1 > eval.entryPrice)
            assertTrue(eval.takeProfit2 > eval.takeProfit1)
            assertTrue(eval.takeProfit3 > eval.takeProfit2)
        }

        // High-impact news blocks actionable signals
        val blockedByNews = SignalEngine.evaluateInstrument(
            symbol = "BTC/USD",
            assetName = "Bitcoin",
            category = MarketCategory.CRYPTO,
            primaryTimeframe = Timeframe.M30,
            timeframeCandles = tfMap,
            historicalResolvedSignals = emptyList(),
            hasHighEventNewsRisk = true
        )
        assertNotNull(blockedByNews)
        assertEquals("WAIT", blockedByNews!!.verdict)
        assertFalse(blockedByNews.actionable)

        // Choppy/conflicting candles must not force a signal
        val choppy = generateChoppyCandles(120, 100.0)
        val choppyEval = SignalEngine.evaluateInstrument(
            symbol = "EUR/USD",
            assetName = "Euro / US Dollar",
            category = MarketCategory.FOREX,
            primaryTimeframe = Timeframe.M30,
            timeframeCandles = mapOf(Timeframe.M30 to choppy),
            historicalResolvedSignals = emptyList()
        )
        assertNotNull(choppyEval)
        assertEquals("WAIT", choppyEval!!.verdict)
        assertFalse(choppyEval.actionable)
    }

    @Test
    fun `signal engine prevents duplicate active signals`() {
        val eval = SignalEngine.evaluateInstrument(
            symbol = "BTC/USD",
            assetName = "Bitcoin",
            category = MarketCategory.CRYPTO,
            primaryTimeframe = Timeframe.M30,
            timeframeCandles = mapOf(
                Timeframe.M30 to generateUptrendCandles(140),
                Timeframe.H1 to generateUptrendCandles(140),
                Timeframe.H4 to generateUptrendCandles(140)
            )
        )!!
        val existing = listOf(
            TradingSignal(
                id = "sig1",
                symbol = "BTC/USD",
                direction = eval.verdict,
                timeframe = Timeframe.M30.code,
                status = SignalStatus.OPEN.name,
                validityMinutes = 360L,
                generatedAtMillis = 1_700_000_000_000L
            )
        )
        assertTrue(SignalEngine.isDuplicateSignal(eval, existing, 1_700_001_000_000L))
    }

    @Test
    fun `outcome tracker enforces conservative SL priority and progressive TP3 resolution`() {
        val t0 = 1_700_000_000_000L
        val signal = TradingSignal(
            id = "sig_buy_1",
            symbol = "ETH/USD",
            direction = SignalDirection.BUY.name,
            entryPrice = 2000.0,
            stopLoss = 1950.0,
            takeProfit1 = 2050.0,
            takeProfit2 = 2100.0,
            takeProfit3 = 2150.0,
            validityMinutes = 240L,
            generatedAtMillis = t0,
            status = SignalStatus.OPEN.name
        )

        // Same candle touches BOTH SL (1945) and TP1 (2060) -> conservative rule must pick STOP_LOSS_HIT
        val ambiguousCandle = Candle(t0 + 1_800_000L, open = 2000.0, high = 2060.0, low = 1945.0, close = 2010.0, volume = 500.0, closed = true)
        val conservativeRes = OutcomeTracker.evaluateOutcome(signal, listOf(ambiguousCandle), t0 + 2_000_000L)
        assertEquals(SignalStatus.STOP_LOSS_HIT, conservativeRes.updatedStatus)
        assertEquals(-1.0, conservativeRes.achievedRiskReward, 0.001)

        // Progressive TP1 -> TP2 -> TP3 across clean subsequent candles
        val c1 = Candle(t0 + 1_800_000L, 2000.0, 2065.0, 1995.0, 2060.0, 500.0, true)
        val c2 = Candle(t0 + 3_600_000L, 2060.0, 2110.0, 2050.0, 2105.0, 600.0, true)
        val c3 = Candle(t0 + 5_400_000L, 2105.0, 2160.0, 2095.0, 2155.0, 700.0, true)
        val winRes = OutcomeTracker.evaluateOutcome(signal, listOf(c1, c2, c3), t0 + 6_000_000L)
        assertEquals(SignalStatus.TP3_HIT, winRes.updatedStatus)
        assertEquals(3.0, winRes.achievedRiskReward, 0.001)
        assertTrue(winRes.mfePct >= 8.0)
        assertEquals(3, winRes.appendedAuditEntries.size)

        // Expiration check
        val expRes = OutcomeTracker.evaluateOutcome(
            signal,
            listOf(Candle(t0 + 1_800_000L, 2000.0, 2010.0, 1990.0, 2005.0, 300.0, true)),
            t0 + 300L * 60_000L
        )
        assertEquals(SignalStatus.EXPIRED, expRes.updatedStatus)

        // Terminal lock check
        val terminalSig = signal.copy(status = SignalStatus.TP3_HIT.name)
        val noChange = OutcomeTracker.evaluateOutcome(terminalSig, listOf(ambiguousCandle), t0 + 9_000_000L)
        assertFalse(noChange.changed)
    }

    @Test
    fun `backtest engine runs walk-forward split and sensitivity grid`() {
        val candles = generateUptrendCandles(240, 100.0)
        val params = BacktestParams(
            symbol = "BTC/USD",
            category = MarketCategory.CRYPTO,
            timeframe = Timeframe.H1,
            strategyName = "Trend Following",
            initialCapital = 10_000.0,
            riskPerTradePct = 1.0,
            inSampleSplitPct = 70,
            feeBps = 6.0,
            slippageBps = 4.0
        )
        val result = BacktestEngine.runBacktest(params, candles, demoData = true, providerName = "DEMO")
        assertEquals(9, result.sensitivityGrid.size)
        assertTrue(result.equityCurve.isNotEmpty())
        assertTrue(result.drawdownCurve.size == result.equityCurve.size)
        assertTrue(result.totalTrades >= 0)
    }

    @Test
    fun `performance calculator and risk engine compute accurate metrics`() {
        val now = 1_700_000_000_000L
        val signals = listOf(
            TradingSignal(
                id = "1", symbol = "BTC/USD", category = "CRYPTO", timeframe = "30M",
                status = SignalStatus.TP2_HIT.name, realizedPnlPct = 4.0, achievedRiskReward = 2.0,
                strategiesAgreed = listOf("Trend Following", "Momentum"), generatedAtMillis = now - 3_600_000L
            ),
            TradingSignal(
                id = "2", symbol = "EUR/USD", category = "FOREX", timeframe = "30M",
                status = SignalStatus.STOP_LOSS_HIT.name, realizedPnlPct = -1.0, achievedRiskReward = -1.0,
                strategiesAgreed = listOf("Momentum"), generatedAtMillis = now - 1_800_000L
            )
        )

        val perf = PerformanceCalculator.calculate(signals, PerformanceRange.ALL_TIME, now)
        assertEquals(2, perf.totalSignals)
        assertEquals(1, perf.winningSignals)
        assertEquals(1, perf.losingSignals)
        assertEquals(50.0, perf.winRatePct, 0.01)
        assertEquals(4.0, perf.profitFactor, 0.01)

        val pos = RiskEngine.calculatePositionSize(
            accountEquity = 25_000.0,
            riskPerTradePct = 1.0,
            entryPrice = 1.0850,
            stopLoss = 1.0825,
            takeProfit1 = 1.0875,
            takeProfit2 = 1.0900,
            takeProfit3 = 1.0925
        )
        assertEquals(250.0, pos.riskAmountUsd, 0.01)
        assertEquals(100_000.0, pos.positionUnits, 1.0)
        assertTrue(pos.validRiskReward)

        val profile = UserProfile(userId = "u1", maxOpenPositions = 2, maxDailyLossPct = 0.5)
        val gate = RiskEngine.evaluatePortfolioRisk(profile, signals, hasHighImpactNews = false, nowMillis = now)
        assertFalse(gate.allowed)
        assertTrue(gate.warnings.any { it.contains("Max daily loss") })
    }

    @Test
    fun `volatility expansion detector triggers on sudden ATR and Bollinger Band spikes`() {
        val baseTime = 1_700_000_000_000L
        // 55 quiet candles with tiny range, followed by 5 explosive range expansion candles
        val quietAndSpike = (0 until 60).map { i ->
            val isSpike = i >= 57
            val range = if (isSpike) 6.5 else 0.4
            val close = if (isSpike) 100.0 + (i - 56) * 5.0 else 100.0 + (i % 2) * 0.2
            val open = close - (if (isSpike) 4.0 else 0.1)
            Candle(
                timestampMillis = baseTime + i * 1_800_000L,
                open = open,
                high = maxOf(open, close) + range * 0.5,
                low = minOf(open, close) - range * 0.5,
                close = close,
                volume = if (isSpike) 5000.0 else 500.0,
                closed = true
            )
        }

        val snap = TechnicalIndicators.analyze(quietAndSpike)
        assertTrue("Expected ATR expansion > 1.6x, got ${snap.atrExpansionRatio}", snap.atrExpansionRatio > 1.6)
        assertTrue("Expected BB width expansion > 1.5x, got ${snap.bbBandwidthExpansionRatio}", snap.bbBandwidthExpansionRatio > 1.5)

        val defaultProfile = UserProfile(userId = "u1", atrExpansionThreshold = 1.6, bbExpansionThreshold = 1.5)
        val alert = RiskEngine.evaluateVolatilityThreshold("BTC/USD", snap, defaultProfile)
        assertNotNull(alert)
        assertTrue(alert!!.atrTriggered)
        assertTrue(alert.bbTriggered)

        // Quiet baseline candles must NOT trigger default thresholds
        val quietOnly = generateChoppyCandles(60, 100.0)
        val quietSnap = TechnicalIndicators.analyze(quietOnly)
        assertEquals(null, RiskEngine.evaluateVolatilityThreshold("BTC/USD", quietSnap, defaultProfile))

        // Higher custom threshold above a moderate spike should not trigger
        val moderateStrictProfile = UserProfile(
            userId = "u1",
            atrExpansionThreshold = (snap.atrExpansionRatio + 0.5).coerceAtMost(20.0),
            bbExpansionThreshold = (snap.bbBandwidthExpansionRatio + 0.5).coerceAtMost(20.0)
        )
        assertEquals(null, RiskEngine.evaluateVolatilityThreshold("BTC/USD", snap, moderateStrictProfile))
    }

    @Test
    fun `fundamental intelligence engine parses ForexFactory XML RSS HTML and computes macro surprise`() {
        val now = 1_765_488_000_000L

        val xmlFeed = """
            <weeklyevents>
              <event>
                <title>Core CPI m/m</title>
                <country>USD</country>
                <date>12-11-2026</date>
                <time>8:30am</time>
                <impact>High</impact>
                <forecast>0.2%</forecast>
                <previous>0.2%</previous>
                <actual>0.4%</actual>
                <url>https://www.forexfactory.com/calendar?day=dec11.2026</url>
              </event>
              <event>
                <title>Unemployment Claims</title>
                <country>USD</country>
                <date>12-11-2026</date>
                <time>8:30am</time>
                <impact>Medium</impact>
                <forecast>220K</forecast>
                <previous>225K</previous>
                <actual>245K</actual>
              </event>
            </weeklyevents>
        """.trimIndent()

        val xmlEvents = FundamentalIntelligenceEngine.parseForexFactoryFeed(
            xmlFeed,
            FundamentalIntelligenceEngine.FOREX_FACTORY_CALENDAR_XML_URL,
            now
        )
        assertEquals(2, xmlEvents.size)
        val cpi = xmlEvents[0]
        assertEquals("XML Calendar", cpi.feedFormat)
        assertEquals("USD", cpi.country)
        assertEquals(EventRiskLevel.HIGH, cpi.riskLevel)
        assertEquals("0.4%", cpi.actual)
        // Hotter Core CPI -> BULLISH USD
        assertEquals("BULLISH", cpi.impactBias)
        // Inverse indicator: higher Unemployment Claims -> BEARISH USD
        assertEquals("BEARISH", xmlEvents[1].impactBias)

        // Translate USD bullish into EUR/USD (BEARISH) and USD/JPY (BULLISH)
        assertEquals("BEARISH", FundamentalIntelligenceEngine.translateCurrencyBiasToSymbol("EUR/USD", "USD", "BULLISH"))
        assertEquals("BULLISH", FundamentalIntelligenceEngine.translateCurrencyBiasToSymbol("USD/JPY", "USD", "BULLISH"))

        val rssFeed = """
            <rss version="2.0">
              <channel>
                <title>Forex Factory News</title>
                <item>
                  <title>ECB Lagarde hints at steady rates as Eurozone inflation cools</title>
                  <link>https://www.forexfactory.com/news/12345</link>
                  <pubDate>Fri, 11 Dec 2026 14:00:00 +0000</pubDate>
                  <description>Eurozone CPI slowed modestly.</description>
                </item>
              </channel>
            </rss>
        """.trimIndent()
        val rssEvents = FundamentalIntelligenceEngine.parseForexFactoryFeed(
            rssFeed,
            FundamentalIntelligenceEngine.FOREX_FACTORY_RSS_URL,
            now
        )
        assertEquals(1, rssEvents.size)
        assertEquals("RSS News", rssEvents[0].feedFormat)
        assertEquals("EUR", rssEvents[0].country)

        val htmlFeed = """
            <table>
              <tr class="calendar__row">
                <td class="calendar__currency">GBP</td>
                <td class="calendar__impact"><span class="icon--ff-impact-red">High</span></td>
                <td class="calendar__event"><span class="calendar__event-title">BOE Official Bank Rate</span></td>
                <td class="calendar__actual">4.75%</td>
                <td class="calendar__forecast">4.50%</td>
                <td class="calendar__previous">4.50%</td>
              </tr>
            </table>
        """.trimIndent()
        val htmlEvents = FundamentalIntelligenceEngine.parseForexFactoryFeed(
            htmlFeed,
            FundamentalIntelligenceEngine.FOREX_FACTORY_HOME_URL,
            now
        )
        assertEquals(1, htmlEvents.size)
        assertEquals("HTML Calendar", htmlEvents[0].feedFormat)
        assertEquals("GBP", htmlEvents[0].country)
        assertEquals("BULLISH", htmlEvents[0].impactBias)

        val liveHighEvent = cpi.copy(publishedAtMillis = now + 30 * 60_000L)
        val snapshot = FundamentalIntelligenceEngine.analyzeFundamentals(
            selectedSymbol = "EUR/USD",
            events = listOf(liveHighEvent) + rssEvents + htmlEvents,
            lastParsedSource = "https://www.forexfactory.com/",
            nowMillis = now
        )
        assertTrue(snapshot.activeRiskWindow)
        assertEquals("EVENT_CAUTION", snapshot.selectedSymbolBias)
        assertTrue(snapshot.currencyImpacts.any { it.currency == "USD" && it.highCount == 1 })
        assertTrue(snapshot.feedFormatsDetected.containsAll(listOf("XML Calendar", "RSS News", "HTML Calendar")))
    }

    @Test
    fun `backtest engine simulates all 9 strategies, records trade ledger, and aggregates multi-market report`() {
        val uptrend = generateUptrendCandles(240, 100.0)
        val choppy = generateChoppyCandles(240, 1.08)

        val multiResults = listOf(
            BacktestParams("EUR/USD", MarketCategory.FOREX, Timeframe.H1, "Trend Following") to choppy,
            BacktestParams("BTC/USD", MarketCategory.CRYPTO, Timeframe.H1, "Trend Following") to uptrend,
            BacktestParams("AAPL", MarketCategory.STOCK, Timeframe.H1, "Trend Following") to uptrend
        ).map { (params, candles) ->
            BacktestEngine.runBacktest(params, candles, demoData = true, providerName = "DEMO")
        }

        // Verify all 9 supported strategies execute cleanly and record exact trade ledger counts
        for (strategy in BacktestEngine.SUPPORTED_STRATEGIES) {
            val res = BacktestEngine.runBacktest(
                BacktestParams("BTC/USD", MarketCategory.CRYPTO, Timeframe.H1, strategy),
                uptrend,
                demoData = true,
                providerName = "DEMO"
            )
            assertEquals(res.totalTrades, res.trades.size)
            assertEquals(res.totalTrades, res.inSampleTrades + res.outOfSampleTrades)
            assertEquals(240, res.candlesAnalyzed)
        }

        val report = BacktestEngine.aggregateMultiMarketReport(
            strategyName = "Trend Following",
            timeframe = Timeframe.H1,
            results = multiResults
        )
        assertEquals(3, report.results.size)
        assertEquals(multiResults.sumOf { it.totalTrades }, report.totalTrades)
        assertTrue(report.combinedWinRatePct in 0.0..100.0)
        assertTrue(report.worstDrawdownPct >= 0.0)
    }

    @Test
    fun `pip position size calculator computes accurate lots, dollar per pip, margin, and R-R ladder`() {
        // 1. EUR/USD BUY: $10,000 balance, 1% risk ($100), 25 pips SL -> 0.40 Standard Lots (40,000 units), $4/pip
        val eurUsd = RiskEngine.calculatePipPositionSize(
            RiskEngine.PipPositionSizeInput(
                symbol = "EUR/USD",
                category = MarketCategory.FOREX,
                accountBalanceUsd = 10_000.0,
                riskPercent = 1.0,
                entryPrice = 1.0850,
                stopLossPips = 25.0,
                pipSize = 0.0001,
                direction = "BUY",
                leverage = 30.0,
                tp1R = 1.0,
                tp2R = 2.0,
                tp3R = 3.0
            )
        )
        assertTrue(eurUsd.isValid)
        assertEquals(100.0, eurUsd.riskAmountUsd, 0.01)
        assertEquals(1.0825, eurUsd.stopLossPrice, 0.00001)
        assertEquals(40_000.0, eurUsd.positionUnits, 1.0)
        assertEquals(0.40, eurUsd.standardLots, 0.001)
        assertEquals(4.0, eurUsd.miniLots, 0.01)
        assertEquals(40.0, eurUsd.microLots, 0.1)
        assertEquals(4.0, eurUsd.dollarPerPip, 0.01)
        assertEquals(10.0, eurUsd.pipValuePerContractUsd, 0.01)
        assertEquals(eurUsd.riskAmountUsd, eurUsd.dollarPerPip * eurUsd.stopLossPips, 0.01)
        assertEquals(1.0900, eurUsd.targets[1].targetPrice, 0.00001) // TP2 at 2R (+50 pips)
        assertEquals(200.0, eurUsd.targets[1].potentialProfitUsd, 0.01)
        assertEquals(33.33, eurUsd.breakEvenWinRatePct, 0.05)
        assertTrue(eurUsd.requiredMarginUsd > 1_400.0 && eurUsd.requiredMarginUsd < 1_500.0)

        // 2. USD/JPY SELL: $10,000 balance, fixed $150 risk, 50 pips SL at 150.00 -> notional USD == units
        val usdJpy = RiskEngine.calculatePipPositionSize(
            RiskEngine.PipPositionSizeInput(
                symbol = "USD/JPY",
                category = MarketCategory.FOREX,
                accountBalanceUsd = 10_000.0,
                riskPercent = 1.0,
                fixedRiskUsd = 150.0,
                useFixedRiskUsd = true,
                entryPrice = 150.00,
                stopLossPips = 50.0,
                pipSize = 0.01,
                direction = "SELL",
                leverage = 30.0
            )
        )
        assertTrue(usdJpy.isValid)
        assertEquals(150.0, usdJpy.riskAmountUsd, 0.01)
        assertEquals(150.50, usdJpy.stopLossPrice, 0.001)
        assertEquals(45_000.0, usdJpy.positionUnits, 1.0)
        assertEquals(0.45, usdJpy.standardLots, 0.001)
        assertEquals(3.0, usdJpy.dollarPerPip, 0.01)
        assertEquals(45_000.0, usdJpy.notionalValueUsd, 1.0)
        assertEquals(1_500.0, usdJpy.requiredMarginUsd, 1.0)
        assertEquals(149.00, usdJpy.targets[1].targetPrice, 0.001) // SELL TP2 = 150.00 - 100*0.01

        // 3. XAU/USD BUY: 100 oz standard contract, $25,000 balance, 2% risk ($500), 500 pips ($5.00 move) -> 100 oz (1.00 lot)
        val gold = RiskEngine.calculatePipPositionSize(
            RiskEngine.PipPositionSizeInput(
                symbol = "XAU/USD",
                category = MarketCategory.FOREX,
                accountBalanceUsd = 25_000.0,
                riskPercent = 2.0,
                entryPrice = 2650.00,
                stopLossPips = 500.0,
                pipSize = 0.01,
                direction = "BUY",
                leverage = 20.0
            )
        )
        assertEquals(500.0, gold.riskAmountUsd, 0.01)
        assertEquals(2645.00, gold.stopLossPrice, 0.001)
        assertEquals(100.0, gold.positionUnits, 0.01)
        assertEquals(1.0, gold.standardLots, 0.001)

        // 4. Stock AAPL BUY with insufficient margin warning when leverage = 1x and tight SL
        val stockTight = RiskEngine.calculatePipPositionSize(
            RiskEngine.PipPositionSizeInput(
                symbol = "AAPL",
                category = MarketCategory.STOCK,
                accountBalanceUsd = 5_000.0,
                riskPercent = 3.0,
                entryPrice = 200.0,
                stopLossPips = 100.0, // $1.00 stop
                pipSize = 0.01,
                direction = "BUY",
                leverage = 1.0,
                tp2R = 1.2
            )
        )
        assertEquals(150.0, stockTight.positionUnits, 0.01) // $150 risk / $1.00 stop
        assertEquals(30_000.0, stockTight.requiredMarginUsd, 1.0)
        assertTrue(stockTight.marginUtilizationPct > 100.0)
        assertTrue(stockTight.warnings.any { it.contains("Required margin") })
        assertTrue(stockTight.warnings.any { it.contains("exceeds conservative 2.0%") })
        assertTrue(stockTight.warnings.any { it.contains("minimum reward threshold") })
    }

    @Test
    fun `chart viewport math supports responsive widths, move back and forward, and zoom bounds`() {
        val compactDefault = ChartViewportMath.responsiveDefaultVisible(320f)
        val phoneDefault = ChartViewportMath.responsiveDefaultVisible(400f)
        val tabletDefault = ChartViewportMath.responsiveDefaultVisible(800f)
        assertTrue(compactDefault < phoneDefault)
        assertTrue(phoneDefault < tabletDefault)

        var vp = ChartViewportMath.resetToLatest(totalCount = 150, defaultVisible = 50)
        assertEquals(100, vp.startIndex)
        assertEquals(150, vp.endIndex)
        assertEquals(50, vp.visibleCount)
        assertTrue(vp.canPanBack)
        assertFalse(vp.canPanForward)
        assertTrue(vp.isPinnedToLatest)

        // Move back twice
        vp = ChartViewportMath.stepBack(vp)
        assertTrue(vp.rightOffset > 0)
        assertTrue(vp.endIndex < 150)
        assertTrue(vp.canPanForward)

        val afterBack = vp
        vp = ChartViewportMath.stepForward(vp)
        assertEquals(150, vp.endIndex)
        assertFalse(vp.canPanForward)
        assertTrue(afterBack.startIndex < vp.startIndex)

        // Pan all the way to oldest candle and ensure clamping at startIndex == 0
        vp = ChartViewportMath.panByBars(vp, deltaRightOffsetBars = 500)
        assertEquals(0, vp.startIndex)
        assertEquals(50, vp.endIndex)
        assertFalse(vp.canPanBack)
        assertTrue(vp.canPanForward)

        // Zoom in decreases visibleCount, zoom out increases visibleCount
        val beforeZoom = vp.visibleCount
        val zoomedIn = ChartViewportMath.zoomIn(vp)
        assertTrue(zoomedIn.visibleCount < beforeZoom)
        assertTrue(zoomedIn.zoomFactor > 1.0)

        val zoomedOut = ChartViewportMath.zoomOut(zoomedIn)
        assertTrue(zoomedOut.visibleCount > zoomedIn.visibleCount)

        // Reset restores latest view
        val reset = ChartViewportMath.resetToLatest(totalCount = 150, defaultVisible = 50)
        assertEquals(100, reset.startIndex)
        assertEquals(150, reset.endIndex)
        assertEquals(0, reset.rightOffset)
    }

    @Test
    fun `alert policy engine enforces signal confidence, R-R, volatility, and market filters with audio synthesis`() {
        val snap = TechnicalIndicators.analyze(generateUptrendCandles(100)).copy(
            atrExpansionRatio = 2.1,
            bbBandwidthExpansionRatio = 1.85
        )
        val eval = SignalEvaluation(
            symbol = "BTC/USD",
            assetName = "Bitcoin",
            category = MarketCategory.CRYPTO,
            timeframe = Timeframe.M30,
            verdict = "BUY",
            actionable = true,
            confidenceScore = 82,
            technicalScore = 84,
            qualityTier = SignalQualityTier.HIGH_QUALITY,
            entryPrice = 96000.0,
            entryZoneLow = 95900.0,
            entryZoneHigh = 96100.0,
            stopLoss = 95000.0,
            takeProfit1 = 97000.0,
            takeProfit2 = 98000.0,
            takeProfit3 = 99000.0,
            riskRewardRatio = 2.0,
            trendDirection = "BULLISH",
            marketCondition = "TRENDING",
            supportingIndicators = listOf("RSI", "EMA21"),
            strategyVotes = emptyList(),
            strategiesAgreed = listOf("Trend Following"),
            strategiesConflicted = emptyList(),
            timeframeAlignment = mapOf("30M" to "BULLISH"),
            explanation = "Bullish setup",
            unfinishedCandle = false,
            indicatorSnapshot = snap
        )

        // 1. Score 82 passes push=78 but misses audio=85 -> push=true, audio=false
        val profilePushOnly = UserProfile(
            userId = "u1",
            minSignalConfidenceForPush = 78L,
            minSignalConfidenceForAudio = 85L,
            minSignalRrForAlert = 1.5,
            alertCryptoEnabled = true,
            audioSignalAlertEnabled = true
        )
        val decPushOnly = AlertPolicyEngine.evaluateSignalAlert(eval, profilePushOnly)
        assertTrue(decPushOnly.shouldPushNotification)
        assertFalse(decPushOnly.shouldPlayAudio)

        // 2. Score 82 passes push=78 and audio=80 -> both push & audio fire
        val decBoth = AlertPolicyEngine.evaluateSignalAlert(
            eval,
            profilePushOnly.copy(minSignalConfidenceForAudio = 80L)
        )
        assertTrue(decBoth.shouldPushNotification)
        assertTrue(decBoth.shouldPlayAudio)

        // 3. Disabling Crypto mutes both signal and volatility alerts for BTC/USD while keeping Forex enabled
        val cryptoMuted = profilePushOnly.copy(alertCryptoEnabled = false, alertForexEnabled = true)
        val decMuted = AlertPolicyEngine.evaluateSignalAlert(eval, cryptoMuted)
        assertFalse(decMuted.marketEnabled)
        assertFalse(decMuted.shouldPushNotification)
        assertFalse(decMuted.shouldPlayAudio)

        val volMuted = AlertPolicyEngine.evaluateVolatilityAlert("BTC/USD", MarketCategory.CRYPTO, snap, cryptoMuted)
        assertFalse(volMuted.shouldPushNotification)
        assertFalse(volMuted.shouldPlayAudio)

        // 4. Forex volatility alert triggers push & audio when Forex enabled and ATR >= 1.6x
        val volForex = AlertPolicyEngine.evaluateVolatilityAlert("EUR/USD", MarketCategory.FOREX, snap, cryptoMuted)
        assertTrue(volForex.shouldPushNotification)
        assertTrue(volForex.shouldPlayAudio)
        assertNotNull(volForex.event)

        // 5. Minimum R:R gate blocks signals below custom R:R threshold
        val strictRr = profilePushOnly.copy(minSignalRrForAlert = 2.5)
        assertFalse(AlertPolicyEngine.evaluateSignalAlert(eval, strictRr).shouldPushNotification)

        // 6. Audio PCM synthesis produces non-silent waveform for every tone
        AudioAlertTone.entries.forEach { tone ->
            val pcm = AudioAlertPlayer.buildPcmSamples(tone, isVolatility = true, amplitude = 0.4)
            assertTrue(pcm.size > 4000)
            assertTrue(pcm.any { it != 0.toShort() })
        }
    }

    @Test
    fun `market sentiment engine computes cross-asset fear and greed gauge across forex crypto and stocks`() {
        val now = 1_765_488_000_000L

        // 1. Empty inputs produce neutral awaiting-data baseline
        val empty = MarketSentimentEngine.compute(emptyMap(), emptyMap(), emptyList(), now)
        assertFalse(empty.hasLiveData)
        assertEquals(50, empty.globalScore)
        assertEquals(SentimentZone.NEUTRAL, empty.zone)
        assertEquals(4, empty.factors.size)

        // 2. Bullish risk-on rally across EUR/USD, BTC/USD, and AAPL with calm volatility -> Greed / Extreme Greed
        val calmBullSnap = TechnicalIndicators.analyze(generateUptrendCandles(100)).copy(
            rsi14 = 72.0,
            atrExpansionRatio = 1.0,
            bbBandwidthExpansionRatio = 1.0,
            trendDirection = "BULLISH"
        )
        fun evalFor(sym: String, cat: MarketCategory, trend: String, snap: com.example.model.IndicatorSnapshot) =
            SignalEvaluation(
                symbol = sym,
                assetName = sym,
                category = cat,
                timeframe = Timeframe.M30,
                verdict = if (trend == "BULLISH") "BUY" else "SELL",
                actionable = true,
                confidenceScore = 82,
                technicalScore = 84,
                qualityTier = SignalQualityTier.HIGH_QUALITY,
                entryPrice = 100.0,
                entryZoneLow = 99.5,
                entryZoneHigh = 100.5,
                stopLoss = 95.0,
                takeProfit1 = 105.0,
                takeProfit2 = 110.0,
                takeProfit3 = 115.0,
                riskRewardRatio = 2.0,
                trendDirection = trend,
                marketCondition = "TRENDING",
                supportingIndicators = listOf("EMA21", "RSI"),
                strategyVotes = emptyList(),
                strategiesAgreed = listOf("Trend Following"),
                strategiesConflicted = emptyList(),
                timeframeAlignment = mapOf("30M" to trend),
                explanation = "Test eval",
                unfinishedCandle = false,
                indicatorSnapshot = snap
            )

        fun quoteFor(sym: String, cat: MarketCategory, price: Double, chg: Double) =
            MarketQuote(
                symbol = sym,
                assetName = sym,
                category = cat,
                exchange = cat.label,
                price = price,
                change24hPct = chg,
                high24h = price * 1.02,
                low24h = price * 0.98,
                volume24h = 5000.0,
                candles = emptyList(),
                providerName = "Test",
                updatedAtMillis = now,
                delayed = false,
                demoData = false,
                stale = false
            )

        val bullQuotes = mapOf(
            "EUR/USD" to quoteFor("EUR/USD", MarketCategory.FOREX, 1.1050, 1.8),
            "BTC/USD" to quoteFor("BTC/USD", MarketCategory.CRYPTO, 98500.0, 6.2),
            "AAPL" to quoteFor("AAPL", MarketCategory.STOCK, 232.0, 2.9)
        )
        val bullEvals = mapOf(
            "EUR/USD" to evalFor("EUR/USD", MarketCategory.FOREX, "BULLISH", calmBullSnap),
            "BTC/USD" to evalFor("BTC/USD", MarketCategory.CRYPTO, "BULLISH", calmBullSnap),
            "AAPL" to evalFor("AAPL", MarketCategory.STOCK, "BULLISH", calmBullSnap)
        )
        val bullNews = listOf(
            NewsEventItem(
                id = "n1",
                headline = "Strong payroll growth boosts risk appetite",
                source = "ForexFactory",
                publishedAtMillis = now - 7_200_000L,
                relatedInstruments = listOf("AAPL", "BTC/USD"),
                impactBias = "BULLISH",
                riskLevel = EventRiskLevel.LOW,
                verifiedSource = true,
                aiInterpretation = "Risk-on macro tone"
            )
        )

        val greedSnapshot = MarketSentimentEngine.compute(bullQuotes, bullEvals, bullNews, now)
        assertTrue(greedSnapshot.hasLiveData)
        assertEquals(3, greedSnapshot.totalInstrumentsAnalyzed)
        assertTrue("Expected Greed >= 65, got ${greedSnapshot.globalScore}", greedSnapshot.globalScore >= 65)
        assertTrue(
            greedSnapshot.zone == SentimentZone.GREED || greedSnapshot.zone == SentimentZone.EXTREME_GREED
        )
        assertTrue(greedSnapshot.byCategory[MarketCategory.FOREX]!!.score >= 60)
        assertTrue(greedSnapshot.byCategory[MarketCategory.CRYPTO]!!.score >= 65)
        assertTrue(greedSnapshot.byCategory[MarketCategory.STOCK]!!.score >= 65)

        // 3. Bearish selloff with volatility spike & active high-impact macro event -> Fear / Extreme Fear
        val panicBearSnap = calmBullSnap.copy(
            rsi14 = 24.0,
            atrExpansionRatio = 2.4,
            bbBandwidthExpansionRatio = 2.1,
            trendDirection = "BEARISH"
        )
        val bearQuotes = mapOf(
            "EUR/USD" to quoteFor("EUR/USD", MarketCategory.FOREX, 1.0450, -2.1),
            "BTC/USD" to quoteFor("BTC/USD", MarketCategory.CRYPTO, 78000.0, -7.5),
            "AAPL" to quoteFor("AAPL", MarketCategory.STOCK, 198.0, -3.8)
        )
        val bearEvals = mapOf(
            "EUR/USD" to evalFor("EUR/USD", MarketCategory.FOREX, "BEARISH", panicBearSnap),
            "BTC/USD" to evalFor("BTC/USD", MarketCategory.CRYPTO, "BEARISH", panicBearSnap),
            "AAPL" to evalFor("AAPL", MarketCategory.STOCK, "BEARISH", panicBearSnap)
        )
        val highRiskNews = listOf(
            NewsEventItem(
                id = "n2",
                headline = "FOMC Emergency Rate Decision",
                source = "ForexFactory",
                publishedAtMillis = now + 15 * 60_000L,
                relatedInstruments = listOf("MACRO"),
                impactBias = "BEARISH",
                riskLevel = EventRiskLevel.HIGH,
                verifiedSource = true,
                aiInterpretation = "High event volatility risk"
            )
        )

        val fearSnapshot = MarketSentimentEngine.compute(bearQuotes, bearEvals, highRiskNews, now)
        assertTrue(fearSnapshot.hasLiveData)
        assertTrue("Expected Fear <= 35, got ${fearSnapshot.globalScore}", fearSnapshot.globalScore <= 35)
        assertTrue(
            fearSnapshot.zone == SentimentZone.FEAR || fearSnapshot.zone == SentimentZone.EXTREME_FEAR
        )
        assertTrue(fearSnapshot.byCategory[MarketCategory.CRYPTO]!!.score <= 35)
        assertTrue(fearSnapshot.byCategory[MarketCategory.STOCK]!!.score <= 35)
    }

    @Test
    fun `correlation engine computes timestamp-aligned log-return matrix across forex crypto and stock indices`() {
        val now = 1_765_488_000_000L
        val step = 1_800_000L

        // 1. Empty quotes yields clean empty matrix
        val empty = CorrelationEngine.computeMatrix(emptyMap(), CorrelationPreset.CROSS_ASSET, 60, now)
        assertFalse(empty.hasLiveData)
        assertTrue(empty.matrix.isEmpty())

        // Helper to build candle series from period returns
        fun candlesFromReturns(startPrice: Double, returns: List<Double>, barStep: Long = step): List<Candle> {
            val out = ArrayList<Candle>(returns.size + 1)
            var p = startPrice
            val tStart = now - (returns.size + 1) * barStep
            out += Candle(tStart, p, p * 1.001, p * 0.999, p, 1000.0, true)
            returns.forEachIndexed { idx, ret ->
                val next = (p * kotlin.math.exp(ret)).coerceAtLeast(0.0001)
                out += Candle(
                    timestampMillis = tStart + (idx + 1) * barStep,
                    open = p,
                    high = maxOf(p, next) * 1.001,
                    low = minOf(p, next) * 0.999,
                    close = next,
                    volume = 1200.0,
                    closed = true
                )
                p = next
            }
            return out
        }

        // 2. Construct deterministic shared macro factor returns across 60 bars
        val n = 60
        val riskFactor = (0 until n).map { i -> 0.012 * sin(i * 0.55) + 0.006 * kotlin.math.cos(i * 0.23) }
        val inverseFactor = riskFactor.mapIndexed { i, r -> -r + 0.0008 * sin(i * 1.9) }
        val orthogonalFactor = (0 until n).map { i -> 0.009 * kotlin.math.cos(i * 1.73 + 0.7) }

        fun quoteWithCandles(sym: String, cat: MarketCategory, exchange: String, candles: List<Candle>) =
            MarketQuote(
                symbol = sym,
                assetName = sym,
                category = cat,
                exchange = exchange,
                price = candles.last().close,
                change24hPct = 1.0,
                high24h = candles.maxOf { it.high },
                low24h = candles.minOf { it.low },
                volume24h = 10_000.0,
                candles = candles,
                providerName = "Test",
                updatedAtMillis = now,
                delayed = false,
                demoData = false,
                stale = false
            )

        val quotes = mapOf(
            "EUR/USD" to quoteWithCandles("EUR/USD", MarketCategory.FOREX, "FX", candlesFromReturns(1.08, riskFactor)),
            "USD/JPY" to quoteWithCandles("USD/JPY", MarketCategory.FOREX, "FX", candlesFromReturns(150.0, inverseFactor)),
            "XAU/USD" to quoteWithCandles("XAU/USD", MarketCategory.FOREX, "COMMODITY", candlesFromReturns(2650.0, orthogonalFactor)),
            "BTC/USD" to quoteWithCandles("BTC/USD", MarketCategory.CRYPTO, "BINANCE", candlesFromReturns(95000.0, riskFactor.map { it * 1.8 })),
            "SP500" to quoteWithCandles("SP500", MarketCategory.STOCK, "INDEX", candlesFromReturns(6000.0, riskFactor.map { it * 0.7 })),
            "NDX" to quoteWithCandles("NDX", MarketCategory.STOCK, "INDEX", candlesFromReturns(19800.0, riskFactor.map { it * 0.9 }))
        )

        val matrixSnap = CorrelationEngine.computeMatrix(
            quotes = quotes,
            preset = CorrelationPreset.CROSS_ASSET,
            lookbackBars = 60,
            nowMillis = now
        )
        assertTrue(matrixSnap.hasLiveData)
        assertEquals(6, matrixSnap.assets.size)
        assertEquals(6, matrixSnap.matrix.size)

        val idxOf = matrixSnap.assets.mapIndexed { idx, a -> a.symbol to idx }.toMap()
        val btcIdx = idxOf.getValue("BTC/USD")
        val spxIdx = idxOf.getValue("SP500")
        val jpyIdx = idxOf.getValue("USD/JPY")
        val goldIdx = idxOf.getValue("XAU/USD")

        // Diagonal == 1.0
        assertEquals(1.0, matrixSnap.cellAt(btcIdx, btcIdx)!!.correlation!!, 0.0001)
        assertTrue(matrixSnap.cellAt(btcIdx, btcIdx)!!.isDiagonal)

        // BTC/USD vs SP500 strong positive correlation & symmetric
        val btcSpx = matrixSnap.cellAt(btcIdx, spxIdx)!!
        val spxBtc = matrixSnap.cellAt(spxIdx, btcIdx)!!
        assertEquals(btcSpx.correlation!!, spxBtc.correlation!!, 0.0001)
        assertTrue("Expected strong positive r > 0.90, got ${btcSpx.correlation}", btcSpx.correlation > 0.90)
        assertEquals(CorrelationRegime.STRONG_POSITIVE, btcSpx.regime)

        // USD/JPY vs SP500 strong inverse correlation
        val jpySpx = matrixSnap.cellAt(jpyIdx, spxIdx)!!
        assertTrue("Expected strong negative r < -0.90, got ${jpySpx.correlation}", jpySpx.correlation!! < -0.90)
        assertEquals(CorrelationRegime.STRONG_INVERSE, jpySpx.regime)

        // XAU/USD orthogonal factor -> uncorrelated
        val goldSpx = matrixSnap.cellAt(goldIdx, spxIdx)!!
        assertTrue(
            "Expected low correlation |r| < 0.35, got ${goldSpx.correlation}",
            kotlin.math.abs(goldSpx.correlation!!) < 0.35
        )
        assertEquals(CorrelationRegime.UNCORRELATED, goldSpx.regime)

        assertNotNull(matrixSnap.strongestPositive)
        assertNotNull(matrixSnap.strongestInverse)
        assertNotNull(matrixSnap.bestDiversifier)

        // 3. Cross-cadence test: daily FX candles aligned against hourly Stock Index candles over 30 days
        val dailyStep = 86_400_000L
        val hourlyStep = 3_600_000L
        val dailyRet = (0 until 30).map { i -> 0.01 * sin(i * 0.6) }
        val hourlyRet = (0 until 30 * 24).map { h ->
            val day = h / 24
            if (h % 24 == 23) dailyRet[day.coerceAtMost(29)] else 0.0
        }
        val dailyCandles = candlesFromReturns(1.08, dailyRet, dailyStep)
        val hourlyCandles = candlesFromReturns(6000.0, hourlyRet, hourlyStep)
        val crossCadence = CorrelationEngine.computePairCell("EUR/USD", dailyCandles, "SP500", hourlyCandles, 60)
        assertTrue("Expected >= 20 aligned days, got ${crossCadence.sampleSize}", crossCadence.sampleSize >= 20)
        assertTrue("Expected positive cross-cadence correlation, got ${crossCadence.correlation}", (crossCadence.correlation ?: 0.0) > 0.8)
    }

    @Test
    fun `volatility heatmap engine classifies intraday ATR expansion spikes and Bollinger squeezes across markets`() {
        val now = 1_765_488_000_000L
        val step = 1_800_000L

        // Empty input yields clean non-live state
        val empty = VolatilityHeatmapEngine.compute(emptyMap())
        assertFalse(empty.hasLiveData)
        assertTrue(empty.tiles.isEmpty())

        // 1. Spike asset (BTC/USD): 40 quiet bars then 4 explosive wide-range bars
        val spikeCandles = (0 until 45).map { i ->
            val isSpike = i >= 41
            val range = if (isSpike) 6000.0 else 300.0
            val close = 95000.0 + (if (isSpike) (i - 40) * 1800.0 else (i % 2) * 120.0)
            val open = close - (if (isSpike) 1500.0 else 50.0)
            Candle(
                timestampMillis = now - (45 - i) * step,
                open = open,
                high = maxOf(open, close) + range * 0.5,
                low = minOf(open, close) - range * 0.5,
                close = close,
                volume = if (isSpike) 8000.0 else 1000.0,
                closed = true
            )
        }

        // 2. Contracting / Coiled Squeeze asset (EUR/USD): 35 wider volatile bars followed by 20 ultra-tight compressed bars
        val squeezeCandles = (0 until 55).map { i ->
            val isSqueeze = i >= 35
            val range = if (isSqueeze) 0.0005 else 0.0080
            val close = if (isSqueeze) 1.0850 + (i % 2) * 0.0002 else 1.0850 + sin(i * 0.8) * 0.006
            val open = close - (if (isSqueeze) 0.0001 else 0.002)
            Candle(
                timestampMillis = now - (55 - i) * step,
                open = open,
                high = maxOf(open, close) + range * 0.5,
                low = minOf(open, close) - range * 0.5,
                close = close,
                volume = 900.0,
                closed = true
            )
        }

        // 3. Normal steady stock asset (AAPL)
        val normalCandles = generateUptrendCandles(50, 220.0)

        fun quoteFor(sym: String, cat: MarketCategory, candles: List<Candle>) =
            MarketQuote(
                symbol = sym,
                assetName = sym,
                category = cat,
                exchange = cat.label,
                price = candles.last().close,
                change24hPct = 0.5,
                high24h = candles.maxOf { it.high },
                low24h = candles.minOf { it.low },
                volume24h = 5000.0,
                candles = candles,
                providerName = "Test",
                updatedAtMillis = now,
                delayed = false,
                demoData = false,
                stale = false
            )

        val quotes = mapOf(
            "BTC/USD" to quoteFor("BTC/USD", MarketCategory.CRYPTO, spikeCandles),
            "EUR/USD" to quoteFor("EUR/USD", MarketCategory.FOREX, squeezeCandles),
            "AAPL" to quoteFor("AAPL", MarketCategory.STOCK, normalCandles)
        )
        val profile = UserProfile(userId = "u1", atrExpansionThreshold = 1.6, bbExpansionThreshold = 1.5)

        val snap = VolatilityHeatmapEngine.compute(quotes, emptyMap(), profile, now)
        assertTrue(snap.hasLiveData)
        assertEquals(3, snap.tiles.size)
        // Sorted descending by ATR expansion ratio -> BTC/USD first, EUR/USD last
        assertEquals("BTC/USD", snap.tiles.first().symbol)
        assertEquals("EUR/USD", snap.tiles.last().symbol)

        val btcTile = snap.tiles.first { it.symbol == "BTC/USD" }
        assertTrue("Expected BTC ATR expansion > 1.6x, got ${btcTile.atrExpansionRatio}", btcTile.atrExpansionRatio > 1.6)
        assertTrue(btcTile.isAlertSpike)
        assertEquals(VolatilityRegime.EXTREME_EXPANSION, btcTile.regime)
        assertTrue(btcTile.recentAtrSparkline.size == 12)

        val eurTile = snap.tiles.first { it.symbol == "EUR/USD" }
        assertTrue("Expected EUR contraction < 0.85x, got ${eurTile.atrExpansionRatio}", eurTile.atrExpansionRatio < 0.85)
        assertTrue(eurTile.isSqueeze)
        assertTrue(eurTile.regime.isContracting)

        assertEquals(1, snap.spikeCount)
        assertEquals(1, snap.squeezeCount)
        assertEquals("BTC/USD", snap.hottestAsset?.symbol)
        assertEquals("EUR/USD", snap.tightestSqueezeAsset?.symbol)
        assertEquals(1, snap.byCategory[MarketCategory.CRYPTO]?.spikeCount)
        assertEquals(1, snap.byCategory[MarketCategory.FOREX]?.squeezeCount)
    }

    @Test
    fun `custom rule engine encodes decodes reorders and evaluates RSI MACD and Bollinger combinations`() {
        val baseSnap = TechnicalIndicators.analyze(generateUptrendCandles(80)).copy(
            rsi14 = 27.5,
            macdLine = 0.014,
            macdSignal = 0.008,
            macdHistogram = 0.006,
            bollingerUpper = 108.0,
            bollingerMiddle = 104.0,
            bollingerLower = 100.0,
            bbBandwidthExpansionRatio = 1.62
        )

        val blocks = listOf(
            RuleBlock(uid = "b1", condition = RuleConditionType.RSI_OVERSOLD, threshold = 30.0),
            RuleBlock(uid = "b2", condition = RuleConditionType.MACD_BULL_CROSS, threshold = 0.0),
            RuleBlock(uid = "b3", condition = RuleConditionType.BB_LOWER_TOUCH, threshold = 0.50)
        )

        // 1. Encode -> decode round-trip & block reordering
        val encoded = CustomRuleEngine.encodeBlocks(blocks)
        assertEquals(listOf("RSI_OVERSOLD:30.00", "MACD_BULL_CROSS:0.00", "BB_LOWER_TOUCH:0.50"), encoded)
        val decoded = CustomRuleEngine.decodeBlocks(encoded)
        assertEquals(3, decoded.size)
        assertEquals(RuleConditionType.MACD_BULL_CROSS, decoded[1].condition)
        assertEquals(0.50, decoded[2].threshold, 0.001)

        val reordered = CustomRuleEngine.reorderBlocks(decoded, 0, 2)
        assertEquals(RuleConditionType.MACD_BULL_CROSS, reordered[0].condition)
        assertEquals(RuleConditionType.BB_LOWER_TOUCH, reordered[1].condition)
        assertEquals(RuleConditionType.RSI_OVERSOLD, reordered[2].condition)

        // 2. ALL_AND matches when RSI <= 30, MACD bullish, and price <= BB Lower + 0.5% (100.30 <= 100.50)
        val ruleAll = CustomScannerRule(
            id = "r1",
            name = "Reversal Confluence",
            enabled = true,
            logicOperator = RuleLogicOperator.ALL_AND.wireValue,
            marketScope = "CRYPTO",
            timeframe = "30M",
            blocks = encoded
        )
        val cryptoMatch = CustomRuleEngine.evaluateStoredRule(ruleAll, "BTC/USD", MarketCategory.CRYPTO, 100.30, baseSnap)
        assertNotNull(cryptoMatch)
        assertTrue(cryptoMatch!!.blockResults.all { it.matched })

        // Market scope exclusion: FOREX asset ignored when rule scope is CRYPTO
        assertEquals(null, CustomRuleEngine.evaluateStoredRule(ruleAll, "EUR/USD", MarketCategory.FOREX, 100.30, baseSnap))

        // Fails ALL_AND when price moves well above Lower BB (104.0), but triggers under ANY_OR
        assertEquals(null, CustomRuleEngine.evaluateStoredRule(ruleAll, "BTC/USD", MarketCategory.CRYPTO, 104.0, baseSnap))
        val ruleOr = ruleAll.copy(logicOperator = RuleLogicOperator.ANY_OR.wireValue, marketScope = "ALL")
        val orMatch = CustomRuleEngine.evaluateStoredRule(ruleOr, "EUR/USD", MarketCategory.FOREX, 104.0, baseSnap)
        assertNotNull(orMatch)
        assertEquals(2, orMatch!!.blockResults.count { it.matched })

        // Disabled rule must never trigger
        assertEquals(null, CustomRuleEngine.evaluateStoredRule(ruleOr.copy(enabled = false), "EUR/USD", MarketCategory.FOREX, 104.0, baseSnap))
    }

    @Test
    fun `trade journal engine infers psychology tags, scores discipline, and computes post-trade analytics`() {
        val now = 1_765_488_000_000L

        // Empty journal report safety
        val emptyReport = TradeJournalEngine.computeAnalytics(emptyList())
        assertEquals(0, emptyReport.totalEntries)
        assertEquals(listOf(0.0), emptyReport.equityRCurve)

        // 1. Auto-capture from TP3 win signal
        val tp3Signal = TradingSignal(
            id = "sig_tp3",
            signalCode = "GM-9001",
            symbol = "BTC/USD",
            category = MarketCategory.CRYPTO.name,
            direction = SignalDirection.BUY.name,
            timeframe = "30M",
            confidenceScore = 88L,
            entryPrice = 95000.0,
            exitPrice = 98000.0,
            stopLoss = 94000.0,
            takeProfit2 = 97000.0,
            status = SignalStatus.TP3_HIT.name,
            realizedPnlPct = 3.15,
            achievedRiskReward = 3.0,
            strategiesAgreed = listOf("Trend Following", "Momentum"),
            explanation = "Breakout confluence aligned across H1 and H4.",
            generatedAtMillis = now - 7_200_000L,
            resolvedAtMillis = now - 3_600_000L
        )
        assertEquals(TradeOutcome.WIN, TradeJournalEngine.inferOutcomeFromSignal(tp3Signal))
        val tp3Tags = TradeJournalEngine.inferAutoPsychologyTags(tp3Signal)
        assertTrue(tp3Tags.containsAll(listOf("Plan Followed", "Full Target Hold", "A+ Setup")))

        val autoWinEntry = TradeJournalEngine.buildEntryFromSignal(
            userId = "u1",
            signal = tp3Signal,
            screenshotBase64 = "ZmFrZV9qcGVnX2Jhc2U2NA=="
        )
        assertTrue(autoWinEntry.autoCaptured)
        assertEquals(ScreenshotSource.AUTO_CHART.name, autoWinEntry.screenshotSource)
        assertTrue(autoWinEntry.disciplineScore >= 90L)

        // 2. Auto-capture from Stop Loss hit signal respects SL calmly
        val slSignal = tp3Signal.copy(
            id = "sig_sl",
            signalCode = "GM-9002",
            symbol = "EUR/USD",
            category = MarketCategory.FOREX.name,
            status = SignalStatus.STOP_LOSS_HIT.name,
            exitPrice = 94000.0,
            realizedPnlPct = -1.0,
            achievedRiskReward = -1.0,
            strategiesConflicted = listOf("Mean Reversion"),
            resolvedAtMillis = now - 1_800_000L
        )
        val slTags = TradeJournalEngine.inferAutoPsychologyTags(slSignal)
        assertTrue(slTags.contains("Respected SL"))
        assertTrue(slTags.contains("Counter-Trend Risk"))

        // 3. Compare Discipline Score: Calm A+ Setup with screenshot vs FOMO Chase without screenshot
        val calmScore = TradeJournalEngine.computeDisciplineScore(
            outcome = TradeOutcome.WIN,
            emotion = EmotionState.DISCIPLINED,
            tags = listOf("Plan Followed", "A+ Setup"),
            hasScreenshot = true,
            achievedR = 2.0
        )
        val fomoScore = TradeJournalEngine.computeDisciplineScore(
            outcome = TradeOutcome.LOSS,
            emotion = EmotionState.FOMO,
            tags = listOf("FOMO Chase", "Oversized"),
            hasScreenshot = false,
            achievedR = -1.5
        )
        assertTrue("Calm score ($calmScore) should greatly exceed FOMO score ($fomoScore)", calmScore >= fomoScore + 45)

        // 4. Analytics aggregation across Disciplined wins + FOMO loss + Open trade
        val slCalmEntry = TradeJournalEngine.buildEntryFromSignal(
            userId = "u1",
            signal = slSignal,
            screenshotBase64 = "ZmFrZV9zbF9qcGVn"
        )
        val fomoLossManual = TradeJournalEntry(
            id = "jrn_manual_1",
            userId = "u1",
            symbol = "NVDA",
            category = MarketCategory.STOCK.name,
            direction = SignalDirection.BUY.name,
            timeframe = "15M",
            entryPrice = 140.0,
            exitPrice = 136.0,
            stopLoss = 137.0,
            takeProfit = 146.0,
            outcome = TradeOutcome.LOSS.name,
            realizedPnlPct = -2.85,
            achievedR = -1.33,
            disciplineScore = fomoScore.toLong(),
            emotionState = EmotionState.FOMO.name,
            psychologyTags = listOf("FOMO Chase", "Oversized"),
            screenshotSource = ScreenshotSource.NONE.name,
            autoCaptured = false,
            executedAtMillis = now - 900_000L
        )
        val openManual = fomoLossManual.copy(
            id = "jrn_open_1",
            symbol = "XAU/USD",
            outcome = TradeOutcome.OPEN.name,
            achievedR = 0.0,
            realizedPnlPct = 0.0,
            emotionState = EmotionState.CALM.name,
            psychologyTags = listOf("Patience"),
            executedAtMillis = now
        )

        val report = TradeJournalEngine.computeAnalytics(listOf(autoWinEntry, slCalmEntry, fomoLossManual, openManual))
        assertEquals(4, report.totalEntries)
        assertEquals(3, report.resolvedEntries)
        assertEquals(1, report.wins)
        assertEquals(2, report.losses)
        assertEquals(1, report.openCount)
        assertEquals(2, report.autoCapturedCount)
        assertEquals(2, report.manualCount)
        assertEquals(33.33, report.winRatePct, 0.1)
        assertEquals(50.0, report.screenshotCoveragePct, 0.1) // 2 with screenshots out of 4
        // Gross win R = 3.0, gross loss R = 1.0 + 1.33 = 2.33 -> PF ~= 1.287
        assertTrue(report.profitFactor > 1.25 && report.profitFactor < 1.35)
        // Positive mindset (1 win, 1 loss -> 50%) vs Tilted (0 win, 1 loss -> 0%)
        assertEquals(50.0, report.positiveMindsetWinRatePct, 0.1)
        assertEquals(0.0, report.tiltedMindsetWinRatePct, 0.1)
        assertEquals("Disciplined", report.bestMindset?.label)
        assertTrue(report.costliestMistakeTag?.label == "FOMO Chase" || report.costliestMistakeTag?.label == "Oversized")
        // Cumulative equity R curve: [0.0, +3.0, +2.0, +0.67]
        assertEquals(4, report.equityRCurve.size)
        assertEquals(3.0, report.equityRCurve[1], 0.01)
        assertEquals(2.0, report.equityRCurve[2], 0.01)
        assertEquals(0.67, report.equityRCurve[3], 0.02)
    }

    @Test
    fun `pattern recognition engine detects harmonic XABCD, Elliott 5-wave impulse, and chart breakouts in real time`() {
        val now = 1_765_488_000_000L
        val step = 1_800_000L

        fun buildSwingCandles(waypoints: List<Double>, barsPerLeg: Int = 5, lastVolumeMult: Double = 1.0): List<Candle> {
            val out = mutableListOf<Candle>()
            var idx = 0
            for (leg in 0 until waypoints.size - 1) {
                val startP = waypoints[leg]
                val endP = waypoints[leg + 1]
                val count = if (leg == waypoints.lastIndex - 1) barsPerLeg else barsPerLeg
                for (k in 0 until count) {
                    val f0 = k.toDouble() / count.toDouble()
                    val f1 = (k + 1).toDouble() / count.toDouble()
                    val open = startP + (endP - startP) * f0
                    val close = startP + (endP - startP) * f1
                    val wick = kotlin.math.abs(close - open) * 0.12
                    val high = maxOf(open, close) + wick
                    val low = minOf(open, close) - wick
                    val isFinal = leg == waypoints.lastIndex - 1 && k == count - 1
                    out += Candle(
                        timestampMillis = now + idx * step,
                        open = open,
                        high = high,
                        low = low,
                        close = close,
                        volume = 1000.0 * (if (isFinal) lastVolumeMult else 1.0),
                        closed = true
                    )
                    idx++
                }
            }
            return out
        }

        fun wrapQuote(sym: String, cat: MarketCategory, candles: List<Candle>) = MarketQuote(
            symbol = sym,
            assetName = sym,
            category = cat,
            exchange = cat.label,
            price = candles.last().close,
            change24hPct = 1.2,
            high24h = candles.maxOf { it.high },
            low24h = candles.minOf { it.low },
            volume24h = 25_000.0,
            candles = candles,
            providerName = "Test",
            updatedAtMillis = now,
            delayed = false,
            demoData = false,
            stale = false
        )

        // 1. Bullish Gartley XABCD:
        // X=100 -> A=120 -> B=107.64 (0.618 AB/XA) -> C=114.5 (0.555 BC/AB) -> D=104.28 (0.786 AD/XA) -> slight bounce to 106.0
        val gartleyCandles = buildSwingCandles(listOf(102.0, 100.0, 120.0, 107.64, 114.5, 104.28, 106.2), barsPerLeg = 5)
        val gartleyQuote = wrapQuote("BTC/USD", MarketCategory.CRYPTO, gartleyCandles)
        val gartleyPatterns = PatternRecognitionEngine.scanSingleMarket(gartleyQuote, Timeframe.M30, now)
        val harmonic = gartleyPatterns.firstOrNull { it.family == PatternFamily.HARMONIC }
        assertNotNull("Expected Harmonic pattern on Gartley series; found=$gartleyPatterns", harmonic)
        assertTrue(harmonic!!.name.contains("Gartley", ignoreCase = true))
        assertEquals(SignalDirection.BUY, harmonic.direction)
        assertEquals(listOf("X", "A", "B", "C", "D"), harmonic.points.map { it.label })
        assertTrue(harmonic.invalidationPrice < harmonic.keyLevelPrice)
        assertTrue(harmonic.targetPrice1 > harmonic.keyLevelPrice)

        // 2. Bullish Elliott 5-Wave Impulse:
        // 0=100 -> 1=110 (W1=10) -> 2=104 (W2=6, 0.60) -> 3=123 (W3=19, 1.9x W1) -> 4=115 (above W1=110!) -> 5=128 (W5=13)
        val elliottCandles = buildSwingCandles(listOf(102.0, 100.0, 110.0, 104.0, 123.0, 115.0, 128.0), barsPerLeg = 5)
        val elliottQuote = wrapQuote("AAPL", MarketCategory.STOCK, elliottCandles)
        val elliottPatterns = PatternRecognitionEngine.scanSingleMarket(elliottQuote, Timeframe.H1, now)
        val ew = elliottPatterns.firstOrNull { it.family == PatternFamily.ELLIOTT_WAVE }
        assertNotNull("Expected Elliott Wave pattern; found=$elliottPatterns", ew)
        assertTrue(ew!!.name.contains("Impulse", ignoreCase = true))
        assertEquals(listOf("0", "1", "2", "3", "4", "5"), ew.points.map { it.label })

        // 3. Ascending Triangle Breakout on Forex:
        // Lows rising: 1.0800 -> 1.0900 (R1) -> 1.0830 (S1) -> 1.0900 (R2) -> 1.0865 (S2) -> strong close breakout above 1.0900 (1.0935)
        val breakoutCandles = buildSwingCandles(
            listOf(1.0810, 1.0900, 1.0830, 1.0900, 1.0865, 1.0935),
            barsPerLeg = 5,
            lastVolumeMult = 2.4
        )
        val breakoutQuote = wrapQuote("EUR/USD", MarketCategory.FOREX, breakoutCandles)
        val breakoutPatterns = PatternRecognitionEngine.scanSingleMarket(breakoutQuote, Timeframe.M30, now)
        val bo = breakoutPatterns.firstOrNull { it.family == PatternFamily.BREAKOUT }
        assertNotNull("Expected Breakout pattern; found=$breakoutPatterns", bo)
        assertEquals(SignalDirection.BUY, bo!!.direction)
        assertEquals(PatternStage.CONFIRMED_BREAKOUT, bo.stage)
        assertTrue(bo.trendLines.isNotEmpty())
        assertTrue(bo.targetPrice1 > bo.keyLevelPrice)

        // 4. Multi-market snapshot aggregation
        val snapshot = PatternRecognitionEngine.scanAllMarkets(
            quotes = mapOf(
                "BTC/USD" to gartleyQuote,
                "AAPL" to elliottQuote,
                "EUR/USD" to breakoutQuote
            ),
            selectedSymbol = "BTC/USD",
            timeframe = Timeframe.M30,
            nowMillis = now
        )
        assertEquals(3, snapshot.totalScannedAssets)
        assertTrue(snapshot.harmonicCount >= 1)
        assertTrue(snapshot.elliottCount >= 1)
        assertTrue(snapshot.breakoutCount >= 1)
        assertTrue(snapshot.selectedSymbolPatterns.any { it.symbol == "BTC/USD" })
    }
}


