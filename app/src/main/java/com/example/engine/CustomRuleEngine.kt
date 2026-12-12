package com.example.engine

import com.example.model.CustomScannerRule
import com.example.model.IndicatorSnapshot
import com.example.model.MarketCategory
import com.example.model.MarketQuote
import com.example.model.SignalEvaluation
import java.util.Locale
import java.util.UUID

enum class RuleIndicatorFamily(val label: String, val badge: String) {
    RSI("RSI (14)", "RSI"),
    MACD("MACD (12,26,9)", "MACD"),
    BOLLINGER("Bollinger (20, 2.0)", "BB")
}

enum class RuleLogicOperator(val wireValue: String, val label: String, val shortLabel: String) {
    ALL_AND("ALL_AND", "ALL conditions match (AND)", "ALL (AND)"),
    ANY_OR("ANY_OR", "ANY condition matches (OR)", "ANY (OR)");

    companion object {
        fun fromWire(raw: String?): RuleLogicOperator =
            entries.firstOrNull { it.wireValue.equals(raw, ignoreCase = true) } ?: ALL_AND
    }
}

enum class RuleConditionType(
    val family: RuleIndicatorFamily,
    val title: String,
    val shortTitle: String,
    val defaultThreshold: Double,
    val minThreshold: Double,
    val maxThreshold: Double,
    val stepSize: Double,
    val unitSuffix: String,
    val usesThresholdSlider: Boolean
) {
    RSI_OVERSOLD(
        family = RuleIndicatorFamily.RSI,
        title = "RSI(14) Oversold (<= Threshold)",
        shortTitle = "RSI <= X",
        defaultThreshold = 30.0,
        minThreshold = 15.0,
        maxThreshold = 45.0,
        stepSize = 1.0,
        unitSuffix = "",
        usesThresholdSlider = true
    ),
    RSI_OVERBOUGHT(
        family = RuleIndicatorFamily.RSI,
        title = "RSI(14) Overbought (>= Threshold)",
        shortTitle = "RSI >= X",
        defaultThreshold = 70.0,
        minThreshold = 55.0,
        maxThreshold = 85.0,
        stepSize = 1.0,
        unitSuffix = "",
        usesThresholdSlider = true
    ),
    RSI_BULL_MOMENTUM(
        family = RuleIndicatorFamily.RSI,
        title = "RSI(14) Bullish Zone (>= Threshold)",
        shortTitle = "RSI Bull >=",
        defaultThreshold = 55.0,
        minThreshold = 48.0,
        maxThreshold = 70.0,
        stepSize = 1.0,
        unitSuffix = "",
        usesThresholdSlider = true
    ),
    MACD_BULL_CROSS(
        family = RuleIndicatorFamily.MACD,
        title = "MACD Bullish (Line > Signal & Hist > 0)",
        shortTitle = "MACD Bull",
        defaultThreshold = 0.0,
        minThreshold = 0.0,
        maxThreshold = 1.0,
        stepSize = 0.1,
        unitSuffix = "",
        usesThresholdSlider = false
    ),
    MACD_BEAR_CROSS(
        family = RuleIndicatorFamily.MACD,
        title = "MACD Bearish (Line < Signal & Hist < 0)",
        shortTitle = "MACD Bear",
        defaultThreshold = 0.0,
        minThreshold = 0.0,
        maxThreshold = 1.0,
        stepSize = 0.1,
        unitSuffix = "",
        usesThresholdSlider = false
    ),
    MACD_POSITIVE_HIST(
        family = RuleIndicatorFamily.MACD,
        title = "MACD Histogram >= Threshold",
        shortTitle = "MACD Hist >=",
        defaultThreshold = 0.0,
        minThreshold = -0.5,
        maxThreshold = 2.0,
        stepSize = 0.1,
        unitSuffix = "",
        usesThresholdSlider = true
    ),
    MACD_NEGATIVE_HIST(
        family = RuleIndicatorFamily.MACD,
        title = "MACD Histogram <= Threshold",
        shortTitle = "MACD Hist <=",
        defaultThreshold = 0.0,
        minThreshold = -2.0,
        maxThreshold = 0.5,
        stepSize = 0.1,
        unitSuffix = "",
        usesThresholdSlider = true
    ),
    BB_LOWER_TOUCH(
        family = RuleIndicatorFamily.BOLLINGER,
        title = "Price <= Lower Bollinger Band (+% tol)",
        shortTitle = "BB Lower",
        defaultThreshold = 0.25,
        minThreshold = 0.0,
        maxThreshold = 1.5,
        stepSize = 0.05,
        unitSuffix = "%",
        usesThresholdSlider = true
    ),
    BB_UPPER_TOUCH(
        family = RuleIndicatorFamily.BOLLINGER,
        title = "Price >= Upper Bollinger Band (-% tol)",
        shortTitle = "BB Upper",
        defaultThreshold = 0.25,
        minThreshold = 0.0,
        maxThreshold = 1.5,
        stepSize = 0.05,
        unitSuffix = "%",
        usesThresholdSlider = true
    ),
    BB_SQUEEZE(
        family = RuleIndicatorFamily.BOLLINGER,
        title = "BB Width Contraction (<= Ratio)",
        shortTitle = "BB Squeeze",
        defaultThreshold = 0.85,
        minThreshold = 0.40,
        maxThreshold = 1.00,
        stepSize = 0.05,
        unitSuffix = "x",
        usesThresholdSlider = true
    ),
    BB_EXPANSION(
        family = RuleIndicatorFamily.BOLLINGER,
        title = "BB Width Breakout (>= Ratio)",
        shortTitle = "BB Expand",
        defaultThreshold = 1.35,
        minThreshold = 1.10,
        maxThreshold = 3.00,
        stepSize = 0.05,
        unitSuffix = "x",
        usesThresholdSlider = true
    );

    fun formatConditionLabel(threshold: Double): String {
        val tStr = if (stepSize >= 1.0) {
            String.format(Locale.US, "%.0f", threshold)
        } else {
            String.format(Locale.US, "%.2f", threshold)
        }
        return when (this) {
            RSI_OVERSOLD -> "RSI(14) <= $tStr"
            RSI_OVERBOUGHT -> "RSI(14) >= $tStr"
            RSI_BULL_MOMENTUM -> "RSI(14) >= $tStr (Bull Zone)"
            MACD_BULL_CROSS -> "MACD Bullish > Signal"
            MACD_BEAR_CROSS -> "MACD Bearish < Signal"
            MACD_POSITIVE_HIST -> "MACD Histogram >= $tStr"
            MACD_NEGATIVE_HIST -> "MACD Histogram <= $tStr"
            BB_LOWER_TOUCH -> "Price <= Lower BB (+${tStr}%)"
            BB_UPPER_TOUCH -> "Price >= Upper BB (-${tStr}%)"
            BB_SQUEEZE -> "BB Squeeze <= ${tStr}x"
            BB_EXPANSION -> "BB Expansion >= ${tStr}x"
        }
    }
}

data class RuleBlock(
    val uid: String = UUID.randomUUID().toString(),
    val condition: RuleConditionType,
    val threshold: Double = condition.defaultThreshold
) {
    fun encode(): String = String.format(Locale.US, "%s:%.2f", condition.name, threshold)

    companion object {
        fun decode(raw: String, index: Int = 0): RuleBlock? {
            val parts = raw.split(":")
            val cond = RuleConditionType.entries.firstOrNull { it.name == parts.firstOrNull()?.trim() } ?: return null
            val parsedThreshold = parts.getOrNull(1)?.toDoubleOrNull() ?: cond.defaultThreshold
            return RuleBlock(
                uid = "blk_${index}_${cond.name}",
                condition = cond,
                threshold = parsedThreshold.coerceIn(cond.minThreshold, cond.maxThreshold)
            )
        }
    }
}

data class BlockEvaluationResult(
    val block: RuleBlock,
    val matched: Boolean,
    val readingText: String
)

data class CustomRuleMatch(
    val ruleId: String,
    val ruleName: String,
    val symbol: String,
    val category: MarketCategory,
    val price: Double,
    val summary: String,
    val blockResults: List<BlockEvaluationResult>
)

object CustomRuleEngine {

    val paletteByFamily: Map<RuleIndicatorFamily, List<RuleConditionType>> = mapOf(
        RuleIndicatorFamily.RSI to listOf(
            RuleConditionType.RSI_OVERSOLD,
            RuleConditionType.RSI_OVERBOUGHT,
            RuleConditionType.RSI_BULL_MOMENTUM
        ),
        RuleIndicatorFamily.MACD to listOf(
            RuleConditionType.MACD_BULL_CROSS,
            RuleConditionType.MACD_BEAR_CROSS,
            RuleConditionType.MACD_POSITIVE_HIST,
            RuleConditionType.MACD_NEGATIVE_HIST
        ),
        RuleIndicatorFamily.BOLLINGER to listOf(
            RuleConditionType.BB_LOWER_TOUCH,
            RuleConditionType.BB_UPPER_TOUCH,
            RuleConditionType.BB_SQUEEZE,
            RuleConditionType.BB_EXPANSION
        )
    )

    fun encodeBlocks(blocks: List<RuleBlock>): List<String> =
        blocks.take(8).map { it.encode() }

    fun decodeBlocks(rawBlocks: List<String>): List<RuleBlock> =
        rawBlocks.mapIndexedNotNull { idx, raw -> RuleBlock.decode(raw, idx) }

    fun reorderBlocks(blocks: List<RuleBlock>, fromIndex: Int, toIndex: Int): List<RuleBlock> {
        if (fromIndex !in blocks.indices || toIndex !in blocks.indices || fromIndex == toIndex) return blocks
        val mutable = blocks.toMutableList()
        val item = mutable.removeAt(fromIndex)
        mutable.add(toIndex, item)
        return mutable
    }

    fun evaluateBlock(
        block: RuleBlock,
        price: Double,
        snapshot: IndicatorSnapshot
    ): BlockEvaluationResult {
        val th = block.threshold.coerceIn(block.condition.minThreshold, block.condition.maxThreshold)
        return when (block.condition) {
            RuleConditionType.RSI_OVERSOLD -> {
                val matched = snapshot.rsi14 <= th
                BlockEvaluationResult(
                    block = block,
                    matched = matched,
                    readingText = "RSI ${String.format(Locale.US, "%.1f", snapshot.rsi14)}"
                )
            }
            RuleConditionType.RSI_OVERBOUGHT -> {
                val matched = snapshot.rsi14 >= th
                BlockEvaluationResult(
                    block = block,
                    matched = matched,
                    readingText = "RSI ${String.format(Locale.US, "%.1f", snapshot.rsi14)}"
                )
            }
            RuleConditionType.RSI_BULL_MOMENTUM -> {
                val matched = snapshot.rsi14 >= th
                BlockEvaluationResult(
                    block = block,
                    matched = matched,
                    readingText = "RSI ${String.format(Locale.US, "%.1f", snapshot.rsi14)}"
                )
            }
            RuleConditionType.MACD_BULL_CROSS -> {
                val matched = snapshot.macdLine > snapshot.macdSignal && snapshot.macdHistogram > 0.0
                BlockEvaluationResult(
                    block = block,
                    matched = matched,
                    readingText = "Hist ${String.format(Locale.US, "%+.4f", snapshot.macdHistogram)}"
                )
            }
            RuleConditionType.MACD_BEAR_CROSS -> {
                val matched = snapshot.macdLine < snapshot.macdSignal && snapshot.macdHistogram < 0.0
                BlockEvaluationResult(
                    block = block,
                    matched = matched,
                    readingText = "Hist ${String.format(Locale.US, "%+.4f", snapshot.macdHistogram)}"
                )
            }
            RuleConditionType.MACD_POSITIVE_HIST -> {
                val matched = snapshot.macdHistogram >= th
                BlockEvaluationResult(
                    block = block,
                    matched = matched,
                    readingText = "Hist ${String.format(Locale.US, "%+.4f", snapshot.macdHistogram)}"
                )
            }
            RuleConditionType.MACD_NEGATIVE_HIST -> {
                val matched = snapshot.macdHistogram <= th
                BlockEvaluationResult(
                    block = block,
                    matched = matched,
                    readingText = "Hist ${String.format(Locale.US, "%+.4f", snapshot.macdHistogram)}"
                )
            }
            RuleConditionType.BB_LOWER_TOUCH -> {
                val upperTolerancePrice = snapshot.bollingerLower * (1.0 + th / 100.0)
                val matched = snapshot.bollingerLower > 0.0 && price <= upperTolerancePrice
                val pctFromLower = if (snapshot.bollingerLower > 0.0) {
                    ((price - snapshot.bollingerLower) / snapshot.bollingerLower) * 100.0
                } else 0.0
                BlockEvaluationResult(
                    block = block,
                    matched = matched,
                    readingText = "BB Low ${String.format(Locale.US, "%+.2f%%", pctFromLower)}"
                )
            }
            RuleConditionType.BB_UPPER_TOUCH -> {
                val lowerTolerancePrice = snapshot.bollingerUpper * (1.0 - th / 100.0)
                val matched = snapshot.bollingerUpper > 0.0 && price >= lowerTolerancePrice
                val pctFromUpper = if (snapshot.bollingerUpper > 0.0) {
                    ((price - snapshot.bollingerUpper) / snapshot.bollingerUpper) * 100.0
                } else 0.0
                BlockEvaluationResult(
                    block = block,
                    matched = matched,
                    readingText = "BB Up ${String.format(Locale.US, "%+.2f%%", pctFromUpper)}"
                )
            }
            RuleConditionType.BB_SQUEEZE -> {
                val ratio = snapshot.bbBandwidthExpansionRatio
                val matched = ratio in 0.05..th
                BlockEvaluationResult(
                    block = block,
                    matched = matched,
                    readingText = "BB Width ${String.format(Locale.US, "%.2fx", ratio)}"
                )
            }
            RuleConditionType.BB_EXPANSION -> {
                val ratio = snapshot.bbBandwidthExpansionRatio
                val matched = ratio >= th
                BlockEvaluationResult(
                    block = block,
                    matched = matched,
                    readingText = "BB Width ${String.format(Locale.US, "%.2fx", ratio)}"
                )
            }
        }
    }

    fun evaluateBlocksForInstrument(
        ruleId: String,
        ruleName: String,
        blocks: List<RuleBlock>,
        logicOperator: RuleLogicOperator,
        marketScope: String,
        symbol: String,
        category: MarketCategory,
        price: Double,
        snapshot: IndicatorSnapshot
    ): CustomRuleMatch? {
        if (blocks.isEmpty()) return null
        if (marketScope != "ALL" && !category.name.equals(marketScope, ignoreCase = true)) {
            return null
        }
        val evals = blocks.map { evaluateBlock(it, price, snapshot) }
        val triggered = when (logicOperator) {
            RuleLogicOperator.ALL_AND -> evals.all { it.matched }
            RuleLogicOperator.ANY_OR -> evals.any { it.matched }
        }
        if (!triggered) return null

        val matchedSummary = evals
            .filter { it.matched }
            .joinToString(" • ") { "${it.block.condition.formatConditionLabel(it.block.threshold)} [${it.readingText}]" }
        return CustomRuleMatch(
            ruleId = ruleId,
            ruleName = ruleName,
            symbol = symbol,
            category = category,
            price = price,
            summary = matchedSummary,
            blockResults = evals
        )
    }

    fun evaluateStoredRule(
        rule: CustomScannerRule,
        symbol: String,
        category: MarketCategory,
        price: Double,
        snapshot: IndicatorSnapshot
    ): CustomRuleMatch? {
        if (!rule.enabled) return null
        val blocks = decodeBlocks(rule.blocks)
        return evaluateBlocksForInstrument(
            ruleId = rule.id,
            ruleName = rule.name,
            blocks = blocks,
            logicOperator = RuleLogicOperator.fromWire(rule.logicOperator),
            marketScope = rule.marketScope,
            symbol = symbol,
            category = category,
            price = price,
            snapshot = snapshot
        )
    }

    fun previewMatchesAcrossMarket(
        blocks: List<RuleBlock>,
        logicOperator: RuleLogicOperator,
        marketScope: String,
        quotes: Map<String, MarketQuote>,
        evaluations: Map<String, SignalEvaluation>
    ): List<CustomRuleMatch> {
        if (blocks.isEmpty()) return emptyList()
        return evaluations.values.mapNotNull { eval ->
            val livePrice = quotes[eval.symbol]?.price ?: eval.entryPrice
            evaluateBlocksForInstrument(
                ruleId = "preview",
                ruleName = "Draft Rule",
                blocks = blocks,
                logicOperator = logicOperator,
                marketScope = marketScope,
                symbol = eval.symbol,
                category = eval.category,
                price = livePrice,
                snapshot = eval.indicatorSnapshot
            )
        }.sortedBy { it.symbol }
    }
}
