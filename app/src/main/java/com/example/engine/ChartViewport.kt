package com.example.engine

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class ChartViewportState(
    val totalCount: Int,
    val visibleCount: Int,
    val startIndex: Int,
    val endIndex: Int,
    val rightOffset: Int,
    val minVisible: Int,
    val maxVisible: Int,
    val defaultVisible: Int
) {
    val canPanBack: Boolean get() = startIndex > 0
    val canPanForward: Boolean get() = rightOffset > 0
    val canZoomIn: Boolean get() = visibleCount > minVisible && totalCount > minVisible
    val canZoomOut: Boolean get() = visibleCount < maxVisible
    val isPinnedToLatest: Boolean get() = rightOffset == 0
    val zoomFactor: Double
        get() = if (visibleCount > 0 && defaultVisible > 0) {
            defaultVisible.toDouble() / visibleCount.toDouble()
        } else {
            1.0
        }
}

object ChartViewportMath {

    fun responsiveDefaultVisible(
        availableWidthDp: Float,
        minVisible: Int = 12,
        maxVisibleCap: Int = 200
    ): Int {
        val target = when {
            availableWidthDp >= 720f -> 96
            availableWidthDp >= 480f -> 72
            availableWidthDp >= 360f -> 52
            else -> 38
        }
        return target.coerceIn(minVisible, maxVisibleCap)
    }

    fun clamp(
        totalCount: Int,
        visibleCount: Int,
        rightOffset: Int,
        minVisible: Int = 12,
        maxVisibleCap: Int = 200,
        defaultVisible: Int = 52
    ): ChartViewportState {
        if (totalCount <= 0) {
            return ChartViewportState(
                totalCount = 0,
                visibleCount = 0,
                startIndex = 0,
                endIndex = 0,
                rightOffset = 0,
                minVisible = minVisible,
                maxVisible = 0,
                defaultVisible = defaultVisible
            )
        }
        val effectiveMin = min(totalCount, max(4, minVisible))
        val effectiveMax = min(totalCount, max(effectiveMin, maxVisibleCap))
        val effectiveDefault = defaultVisible.coerceIn(effectiveMin, effectiveMax)
        val clampedVisible = visibleCount.coerceIn(effectiveMin, effectiveMax)
        val maxRightOffset = max(0, totalCount - clampedVisible)
        val clampedRight = rightOffset.coerceIn(0, maxRightOffset)
        val endIndex = (totalCount - clampedRight).coerceIn(clampedVisible, totalCount)
        val startIndex = (endIndex - clampedVisible).coerceAtLeast(0)

        return ChartViewportState(
            totalCount = totalCount,
            visibleCount = endIndex - startIndex,
            startIndex = startIndex,
            endIndex = endIndex,
            rightOffset = clampedRight,
            minVisible = effectiveMin,
            maxVisible = effectiveMax,
            defaultVisible = effectiveDefault
        )
    }

    fun stepBack(state: ChartViewportState, fraction: Double = 0.28): ChartViewportState {
        if (state.totalCount <= 0) return state
        val step = max(2, (state.visibleCount * fraction).roundToInt())
        return clamp(
            totalCount = state.totalCount,
            visibleCount = state.visibleCount,
            rightOffset = state.rightOffset + step,
            minVisible = state.minVisible,
            maxVisibleCap = state.maxVisible,
            defaultVisible = state.defaultVisible
        )
    }

    fun stepForward(state: ChartViewportState, fraction: Double = 0.28): ChartViewportState {
        if (state.totalCount <= 0) return state
        val step = max(2, (state.visibleCount * fraction).roundToInt())
        return clamp(
            totalCount = state.totalCount,
            visibleCount = state.visibleCount,
            rightOffset = state.rightOffset - step,
            minVisible = state.minVisible,
            maxVisibleCap = state.maxVisible,
            defaultVisible = state.defaultVisible
        )
    }

    fun panByBars(state: ChartViewportState, deltaRightOffsetBars: Int): ChartViewportState {
        if (state.totalCount <= 0 || deltaRightOffsetBars == 0) return state
        return clamp(
            totalCount = state.totalCount,
            visibleCount = state.visibleCount,
            rightOffset = state.rightOffset + deltaRightOffsetBars,
            minVisible = state.minVisible,
            maxVisibleCap = state.maxVisible,
            defaultVisible = state.defaultVisible
        )
    }

    fun zoomByScale(state: ChartViewportState, scaleFactor: Float): ChartViewportState {
        if (state.totalCount <= 0 || scaleFactor <= 0.05f) return state
        val rawTarget = (state.visibleCount / scaleFactor).roundToInt()
        val targetVisible = when {
            scaleFactor > 1.02f && rawTarget >= state.visibleCount -> state.visibleCount - 2
            scaleFactor < 0.98f && rawTarget <= state.visibleCount -> state.visibleCount + 2
            else -> rawTarget
        }.coerceIn(state.minVisible, state.maxVisible)

        val newRightOffset = if (state.isPinnedToLatest) {
            0
        } else {
            val center = (state.startIndex + state.endIndex) / 2
            val newEnd = center + targetVisible / 2
            state.totalCount - newEnd
        }

        return clamp(
            totalCount = state.totalCount,
            visibleCount = targetVisible,
            rightOffset = newRightOffset,
            minVisible = state.minVisible,
            maxVisibleCap = state.maxVisible,
            defaultVisible = state.defaultVisible
        )
    }

    fun zoomIn(state: ChartViewportState): ChartViewportState = zoomByScale(state, 1.35f)

    fun zoomOut(state: ChartViewportState): ChartViewportState = zoomByScale(state, 0.72f)

    fun resetToLatest(
        totalCount: Int,
        defaultVisible: Int,
        minVisible: Int = 12,
        maxVisibleCap: Int = 200
    ): ChartViewportState = clamp(
        totalCount = totalCount,
        visibleCount = defaultVisible,
        rightOffset = 0,
        minVisible = minVisible,
        maxVisibleCap = maxVisibleCap,
        defaultVisible = defaultVisible
    )
}
