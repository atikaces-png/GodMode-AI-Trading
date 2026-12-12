package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DragIndicator
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.example.engine.CustomRuleEngine
import com.example.engine.CustomRuleMatch
import com.example.engine.RuleBlock
import com.example.engine.RuleConditionType
import com.example.engine.RuleIndicatorFamily
import com.example.engine.RuleLogicOperator
import com.example.model.CustomScannerRule
import com.example.model.MarketQuote
import com.example.model.SignalEvaluation
import com.example.model.Timeframe
import com.example.ui.theme.AiCyanAccent
import com.example.ui.theme.SignalBuyEmerald
import com.example.ui.theme.SignalSellCrimson
import com.example.ui.theme.SignalWarnAmber
import java.util.Locale
import kotlin.math.round
import kotlin.math.roundToInt

private data class PaletteDragState(
    val condition: RuleConditionType,
    val pointerRootOffset: Offset
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CustomRuleBuilderWidget(
    savedRules: List<CustomScannerRule>,
    quotes: Map<String, MarketQuote>,
    evaluations: Map<String, SignalEvaluation>,
    onSaveRule: (CustomScannerRule) -> Unit,
    onToggleRuleEnabled: (CustomScannerRule, Boolean) -> Unit,
    onDeleteRule: (CustomScannerRule) -> Unit,
    onTestRuleMatches: (String, List<CustomRuleMatch>) -> Unit,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current

    var editingRuleId by remember { mutableStateOf("") }
    var ruleName by remember { mutableStateOf("RSI + MACD + BB Confluence") }
    var logicOp by remember { mutableStateOf(RuleLogicOperator.ALL_AND) }
    var marketScope by remember { mutableStateOf("ALL") }
    var timeframe by remember { mutableStateOf(Timeframe.M30.code) }
    var pushAlert by remember { mutableStateOf(true) }
    var audioAlert by remember { mutableStateOf(true) }
    var blocks by remember {
        mutableStateOf(
            listOf(
                RuleBlock(condition = RuleConditionType.RSI_OVERSOLD, threshold = 35.0),
                RuleBlock(condition = RuleConditionType.BB_LOWER_TOUCH, threshold = 0.50)
            )
        )
    }

    var selectedFamily by remember { mutableStateOf<RuleIndicatorFamily?>(null) }
    var rootCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var dropZoneBounds by remember { mutableStateOf<Rect?>(null) }
    val paletteChipCoords = remember { mutableStateMapOf<RuleConditionType, LayoutCoordinates>() }
    var activePaletteDrag by remember { mutableStateOf<PaletteDragState?>(null) }

    // Row drag-to-reorder state
    var draggingBlockUid by remember { mutableStateOf<String?>(null) }
    var draggingOffsetY by remember { mutableFloatStateOf(0f) }

    val isHoveringDropZone = remember(activePaletteDrag, dropZoneBounds) {
        val drag = activePaletteDrag
        val bounds = dropZoneBounds
        if (drag == null || bounds == null) false
        else bounds.inflate(24f).contains(drag.pointerRootOffset)
    }

    val liveMatches = remember(blocks, logicOp, marketScope, quotes, evaluations) {
        CustomRuleEngine.previewMatchesAcrossMarket(
            blocks = blocks,
            logicOperator = logicOp,
            marketScope = marketScope,
            quotes = quotes,
            evaluations = evaluations
        )
    }

    val addBlock: (RuleConditionType) -> Unit = { cond ->
        if (blocks.size < 8) {
            blocks = blocks + RuleBlock(condition = cond, threshold = cond.defaultThreshold)
        }
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, AiCyanAccent.copy(alpha = 0.45f)),
        modifier = modifier
            .fillMaxWidth()
            .testTag("custom_rule_builder_card")
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .onGloballyPositioned { rootCoords = it }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Tune, null, tint = AiCyanAccent, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                "Visual Rule Builder",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Text(
                            "Drag & drop (or tap) RSI, MACD & Bollinger blocks to automate 30-min alerts.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    StatusPill(
                        text = "${savedRules.count { it.enabled }} ACTIVE",
                        fg = SignalBuyEmerald,
                        bg = SignalBuyEmerald.copy(alpha = 0.14f)
                    )
                }

                // Quick Starter Combos
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterChip(
                        selected = false,
                        onClick = {
                            ruleName = "RSI Oversold + Lower BB Bounce"
                            logicOp = RuleLogicOperator.ALL_AND
                            blocks = listOf(
                                RuleBlock(condition = RuleConditionType.RSI_OVERSOLD, threshold = 32.0),
                                RuleBlock(condition = RuleConditionType.BB_LOWER_TOUCH, threshold = 0.35)
                            )
                        },
                        label = { Text("Preset: RSI + BB Bounce", style = MaterialTheme.typography.labelSmall) }
                    )
                    FilterChip(
                        selected = false,
                        onClick = {
                            ruleName = "MACD Bull + RSI Momentum"
                            logicOp = RuleLogicOperator.ALL_AND
                            blocks = listOf(
                                RuleBlock(condition = RuleConditionType.MACD_BULL_CROSS, threshold = 0.0),
                                RuleBlock(condition = RuleConditionType.RSI_BULL_MOMENTUM, threshold = 55.0)
                            )
                        },
                        label = { Text("Preset: MACD + RSI Bull", style = MaterialTheme.typography.labelSmall) }
                    )
                    FilterChip(
                        selected = false,
                        onClick = {
                            ruleName = "BB Squeeze + Breakout"
                            logicOp = RuleLogicOperator.ANY_OR
                            blocks = listOf(
                                RuleBlock(condition = RuleConditionType.BB_EXPANSION, threshold = 1.45),
                                RuleBlock(condition = RuleConditionType.BB_SQUEEZE, threshold = 0.80)
                            )
                        },
                        label = { Text("Preset: BB Squeeze/Break", style = MaterialTheme.typography.labelSmall) }
                    )
                }

                // Palette Family Filter
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterChip(
                        selected = selectedFamily == null,
                        onClick = { selectedFamily = null },
                        label = { Text("All Blocks") }
                    )
                    RuleIndicatorFamily.entries.forEach { family ->
                        FilterChip(
                            selected = selectedFamily == family,
                            onClick = { selectedFamily = family },
                            label = { Text(family.label) }
                        )
                    }
                }

                // Draggable Indicator Palette Tray
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        "INDICATOR BLOCK PALETTE (Hold & Drag to Pipeline, or Tap to Add)",
                        style = MaterialTheme.typography.labelSmall,
                        color = AiCyanAccent,
                        fontWeight = FontWeight.SemiBold
                    )
                    val visibleConditions = remember(selectedFamily) {
                        if (selectedFamily == null) {
                            RuleConditionType.entries
                        } else {
                            CustomRuleEngine.paletteByFamily[selectedFamily].orEmpty()
                        }
                    }
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        visibleConditions.forEach { cond ->
                            val familyColor = familyAccentColor(cond.family)
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = familyColor.copy(alpha = 0.14f),
                                border = BorderStroke(1.dp, familyColor.copy(alpha = 0.55f)),
                                modifier = Modifier
                                    .onGloballyPositioned { paletteChipCoords[cond] = it }
                                    .clickable {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        addBlock(cond)
                                    }
                                    .pointerInput(cond) {
                                        detectDragGesturesAfterLongPress(
                                            onDragStart = { localOffset ->
                                                val coords = paletteChipCoords[cond]
                                                if (coords != null && coords.isAttached) {
                                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                    val rootPos = coords.localToRoot(localOffset)
                                                    activePaletteDrag = PaletteDragState(cond, rootPos)
                                                }
                                            },
                                            onDrag = { change, dragAmount ->
                                                change.consume()
                                                activePaletteDrag?.let { current ->
                                                    activePaletteDrag = current.copy(
                                                        pointerRootOffset = current.pointerRootOffset + dragAmount
                                                    )
                                                }
                                            },
                                            onDragEnd = {
                                                val current = activePaletteDrag
                                                val bounds = dropZoneBounds
                                                if (current != null && bounds != null && bounds.inflate(24f).contains(current.pointerRootOffset)) {
                                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                    addBlock(current.condition)
                                                }
                                                activePaletteDrag = null
                                            },
                                            onDragCancel = {
                                                activePaletteDrag = null
                                            }
                                        )
                                    }
                                    .testTag("palette_block_${cond.name}")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        cond.family.badge,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = familyColor
                                    )
                                    Text(
                                        cond.shortTitle,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Icon(
                                        Icons.Default.Add,
                                        contentDescription = "Add ${cond.shortTitle}",
                                        tint = familyColor,
                                        modifier = Modifier.size(15.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                // Rule Name + Logic Operator + Scope + Timeframe
                OutlinedTextField(
                    value = ruleName,
                    onValueChange = { ruleName = it.take(80) },
                    label = { Text("Rule Alert Name") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("custom_rule_name_input")
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RuleLogicOperator.entries.forEach { op ->
                        FilterChip(
                            selected = logicOp == op,
                            onClick = { logicOp = op },
                            label = { Text(op.shortLabel) },
                            modifier = Modifier.testTag("logic_chip_${op.wireValue}")
                        )
                    }
                    listOf("ALL" to "All Markets", "FOREX" to "Forex", "CRYPTO" to "Crypto", "STOCK" to "Stocks").forEach { (code, label) ->
                        FilterChip(
                            selected = marketScope == code,
                            onClick = { marketScope = code },
                            label = { Text(label) }
                        )
                    }
                }

                // DROP ZONE & REORDERABLE ACTIVE PIPELINE
                val dropBorderColor by animateColorAsState(
                    targetValue = when {
                        isHoveringDropZone -> SignalBuyEmerald
                        activePaletteDrag != null -> AiCyanAccent
                        else -> MaterialTheme.colorScheme.outline
                    },
                    label = "dropZoneBorder"
                )
                val dropBgColor by animateColorAsState(
                    targetValue = when {
                        isHoveringDropZone -> SignalBuyEmerald.copy(alpha = 0.12f)
                        activePaletteDrag != null -> AiCyanAccent.copy(alpha = 0.06f)
                        else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
                    },
                    label = "dropZoneBg"
                )

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(dropBgColor)
                        .border(
                            width = if (isHoveringDropZone || activePaletteDrag != null) 2.dp else 1.dp,
                            color = dropBorderColor,
                            shape = RoundedCornerShape(12.dp)
                        )
                        .onGloballyPositioned { dropZoneBounds = it.boundsInRoot() }
                        .padding(12.dp)
                        .testTag("rule_pipeline_drop_zone"),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            when {
                                isHoveringDropZone -> "Release to Drop Indicator Block"
                                activePaletteDrag != null -> "Drop Indicator Block Here (${blocks.size}/8)"
                                else -> "Active Rule Pipeline (${blocks.size}/8 Blocks)"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = if (isHoveringDropZone) SignalBuyEmerald else AiCyanAccent,
                            fontWeight = FontWeight.SemiBold
                        )
                        if (blocks.isNotEmpty()) {
                            Text(
                                logicOp.shortLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    if (blocks.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 18.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                "Drag & drop RSI, MACD, or Bollinger blocks here to build an automated alert rule.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    } else {
                        blocks.forEachIndexed { idx, block ->
                            val familyColor = familyAccentColor(block.condition.family)
                            val isBeingReordered = draggingBlockUid == block.uid
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surface,
                                border = BorderStroke(
                                    width = if (isBeingReordered) 1.5.dp else 1.dp,
                                    color = if (isBeingReordered) AiCyanAccent else familyColor.copy(alpha = 0.45f)
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .zIndex(if (isBeingReordered) 4f else 0f)
                                    .graphicsLayer {
                                        translationY = if (isBeingReordered) draggingOffsetY else 0f
                                    }
                                    .testTag("active_rule_block_$idx")
                            ) {
                                Column(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        // Drag handle for instant vertical block reordering
                                        Box(
                                            contentAlignment = Alignment.Center,
                                            modifier = Modifier
                                                .size(48.dp)
                                                .pointerInput(block.uid, blocks.size) {
                                                    detectDragGestures(
                                                        onDragStart = {
                                                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                            draggingBlockUid = block.uid
                                                            draggingOffsetY = 0f
                                                        },
                                                        onDrag = { change, dragAmount ->
                                                            change.consume()
                                                            draggingOffsetY += dragAmount.y
                                                            val curIndex = blocks.indexOfFirst { it.uid == block.uid }
                                                            val swapThresholdPx = 76f
                                                            if (curIndex != -1) {
                                                                if (draggingOffsetY > swapThresholdPx && curIndex < blocks.lastIndex) {
                                                                    blocks = CustomRuleEngine.reorderBlocks(blocks, curIndex, curIndex + 1)
                                                                    draggingOffsetY -= swapThresholdPx
                                                                } else if (draggingOffsetY < -swapThresholdPx && curIndex > 0) {
                                                                    blocks = CustomRuleEngine.reorderBlocks(blocks, curIndex, curIndex - 1)
                                                                    draggingOffsetY += swapThresholdPx
                                                                }
                                                            }
                                                        },
                                                        onDragEnd = {
                                                            draggingBlockUid = null
                                                            draggingOffsetY = 0f
                                                        },
                                                        onDragCancel = {
                                                            draggingBlockUid = null
                                                            draggingOffsetY = 0f
                                                        }
                                                    )
                                                }
                                        ) {
                                            Icon(
                                                Icons.Default.DragIndicator,
                                                contentDescription = "Reorder block",
                                                tint = familyColor
                                            )
                                        }

                                        Column(modifier = Modifier.weight(1f)) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                StatusPill(
                                                    text = block.condition.family.badge,
                                                    fg = familyColor,
                                                    bg = familyColor.copy(alpha = 0.14f)
                                                )
                                                Text(
                                                    text = block.condition.formatConditionLabel(block.threshold),
                                                    style = MaterialTheme.typography.labelLarge,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            Text(
                                                text = block.condition.title,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }

                                        IconButton(
                                            onClick = {
                                                blocks = CustomRuleEngine.reorderBlocks(blocks, idx, idx - 1)
                                            },
                                            enabled = idx > 0
                                        ) {
                                            Icon(Icons.Default.ArrowUpward, "Move up", modifier = Modifier.size(18.dp))
                                        }
                                        IconButton(
                                            onClick = {
                                                blocks = CustomRuleEngine.reorderBlocks(blocks, idx, idx + 1)
                                            },
                                            enabled = idx < blocks.lastIndex
                                        ) {
                                            Icon(Icons.Default.ArrowDownward, "Move down", modifier = Modifier.size(18.dp))
                                        }
                                        IconButton(
                                            onClick = {
                                                blocks = blocks.filterNot { it.uid == block.uid }
                                            }
                                        ) {
                                            Icon(
                                                Icons.Default.Delete,
                                                contentDescription = "Remove block",
                                                tint = SignalSellCrimson,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }

                                    if (block.condition.usesThresholdSlider) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Text(
                                                "Threshold",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                            Slider(
                                                value = block.threshold.toFloat().coerceIn(
                                                    block.condition.minThreshold.toFloat(),
                                                    block.condition.maxThreshold.toFloat()
                                                ),
                                                onValueChange = { raw ->
                                                    val step = block.condition.stepSize
                                                    val stepped = (round(raw / step) * step)
                                                        .coerceIn(block.condition.minThreshold, block.condition.maxThreshold)
                                                    blocks = blocks.map { b ->
                                                        if (b.uid == block.uid) b.copy(threshold = stepped) else b
                                                    }
                                                },
                                                valueRange = block.condition.minThreshold.toFloat()..block.condition.maxThreshold.toFloat(),
                                                modifier = Modifier.weight(1f)
                                            )
                                            val formattedVal = if (block.condition.stepSize >= 1.0) {
                                                String.format(Locale.US, "%.0f%s", block.threshold, block.condition.unitSuffix)
                                            } else {
                                                String.format(Locale.US, "%.2f%s", block.threshold, block.condition.unitSuffix)
                                            }
                                            Text(
                                                formattedVal,
                                                style = MaterialTheme.typography.labelMedium,
                                                color = familyColor,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                    }
                                }
                            }

                            if (idx < blocks.lastIndex) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.Center
                                ) {
                                    StatusPill(
                                        text = if (logicOp == RuleLogicOperator.ALL_AND) "AND" else "OR",
                                        fg = AiCyanAccent,
                                        bg = AiCyanAccent.copy(alpha = 0.12f)
                                    )
                                }
                            }
                        }
                    }
                }

                // Alert Delivery Toggles + Live Preview
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Switch(checked = pushAlert, onCheckedChange = { pushAlert = it })
                        Spacer(Modifier.width(6.dp))
                        Text("Push", style = MaterialTheme.typography.labelMedium)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Switch(checked = audioAlert, onCheckedChange = { audioAlert = it })
                        Spacer(Modifier.width(6.dp))
                        Text("Audio", style = MaterialTheme.typography.labelMedium)
                    }
                    Text(
                        "Live Matches: ${liveMatches.size}",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = if (liveMatches.isNotEmpty()) SignalBuyEmerald else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                if (liveMatches.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        liveMatches.take(6).forEach { m ->
                            StatusPill(
                                text = "${m.symbol}: ${m.blockResults.firstOrNull { it.matched }?.readingText ?: "MATCH"}",
                                fg = SignalBuyEmerald,
                                bg = SignalBuyEmerald.copy(alpha = 0.14f)
                            )
                        }
                    }
                } else {
                    Text(
                        if (evaluations.isEmpty()) "Run a Market Scan to test this rule against live indicators."
                        else "0 scanned instruments currently match this combination.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { onTestRuleMatches(ruleName.ifBlank { "Draft Rule" }, liveMatches) },
                        enabled = blocks.isNotEmpty(),
                        modifier = Modifier.weight(1f).testTag("test_custom_rule_button")
                    ) {
                        Icon(Icons.Default.PlayArrow, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Test Now")
                    }
                    Button(
                        onClick = {
                            if (blocks.isNotEmpty()) {
                                onSaveRule(
                                    CustomScannerRule(
                                        id = editingRuleId,
                                        name = ruleName.trim().ifBlank { "Custom Indicator Rule" },
                                        enabled = true,
                                        logicOperator = logicOp.wireValue,
                                        marketScope = marketScope,
                                        timeframe = timeframe,
                                        blocks = CustomRuleEngine.encodeBlocks(blocks),
                                        pushAlert = pushAlert,
                                        audioAlert = audioAlert
                                    )
                                )
                                editingRuleId = ""
                            }
                        },
                        enabled = blocks.isNotEmpty(),
                        modifier = Modifier.weight(1f).testTag("save_custom_rule_button")
                    ) {
                        Icon(Icons.Default.Save, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (editingRuleId.isBlank()) "Save Rule" else "Update Rule")
                    }
                }

                // SAVED AUTOMATED RULES LIST
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Text(
                    "Saved Automated Scanner Rules (${savedRules.size})",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                if (savedRules.isEmpty()) {
                    Text(
                        "No custom rules saved yet. Build an RSI + MACD + Bollinger combination above and tap Save Rule.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    savedRules.forEach { rule ->
                        val decoded = remember(rule.blocks) { CustomRuleEngine.decodeBlocks(rule.blocks) }
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                            border = BorderStroke(
                                1.dp,
                                if (rule.enabled) SignalBuyEmerald.copy(alpha = 0.45f) else MaterialTheme.colorScheme.outline
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("saved_rule_${rule.id}")
                        ) {
                            Column(
                                modifier = Modifier.padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            rule.name,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            "${RuleLogicOperator.fromWire(rule.logicOperator).shortLabel} • Scope: ${rule.marketScope} • Triggered ${rule.triggerCount}x" +
                                                (rule.lastTriggeredSymbol?.let { " (Last: $it)" } ?: ""),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Switch(
                                        checked = rule.enabled,
                                        onCheckedChange = { onToggleRuleEnabled(rule, it) }
                                    )
                                }

                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    decoded.forEach { b ->
                                        val col = familyAccentColor(b.condition.family)
                                        StatusPill(
                                            text = b.condition.formatConditionLabel(b.threshold),
                                            fg = col,
                                            bg = col.copy(alpha = 0.14f)
                                        )
                                    }
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.End,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    IconButton(
                                        onClick = {
                                            editingRuleId = rule.id
                                            ruleName = rule.name
                                            logicOp = RuleLogicOperator.fromWire(rule.logicOperator)
                                            marketScope = rule.marketScope
                                            timeframe = rule.timeframe
                                            pushAlert = rule.pushAlert
                                            audioAlert = rule.audioAlert
                                            if (decoded.isNotEmpty()) blocks = decoded
                                        }
                                    ) {
                                        Icon(Icons.Default.Edit, "Edit rule", tint = AiCyanAccent, modifier = Modifier.size(18.dp))
                                    }
                                    IconButton(onClick = { onDeleteRule(rule) }) {
                                        Icon(Icons.Default.Delete, "Delete rule", tint = SignalSellCrimson, modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // FLOATING DRAG GHOST OVERLAY
            val drag = activePaletteDrag
            val root = rootCoords
            if (drag != null && root != null && root.isAttached) {
                val rootTopLeft = root.localToRoot(Offset.Zero)
                val relX = (drag.pointerRootOffset.x - rootTopLeft.x - 60f).roundToInt()
                val relY = (drag.pointerRootOffset.y - rootTopLeft.y - 36f).roundToInt()
                val col = familyAccentColor(drag.condition.family)
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surface,
                    shadowElevation = 10.dp,
                    border = BorderStroke(
                        2.dp,
                        if (isHoveringDropZone) SignalBuyEmerald else col
                    ),
                    modifier = Modifier
                        .offset { IntOffset(relX, relY) }
                        .zIndex(20f)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            if (isHoveringDropZone) Icons.Default.CheckCircle else Icons.Default.Bolt,
                            contentDescription = null,
                            tint = if (isHoveringDropZone) SignalBuyEmerald else col,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            drag.condition.shortTitle,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = if (isHoveringDropZone) SignalBuyEmerald else col
                        )
                    }
                }
            }
        }
    }
}

private fun familyAccentColor(family: RuleIndicatorFamily): Color = when (family) {
    RuleIndicatorFamily.RSI -> AiCyanAccent
    RuleIndicatorFamily.MACD -> SignalBuyEmerald
    RuleIndicatorFamily.BOLLINGER -> SignalWarnAmber
}
