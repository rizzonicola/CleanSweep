/*
 * CleanSweep
 * Copyright (c) 2025 LoopOtto
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or any later version.
 */

package com.cleansweep.ui.screens.swiper

/** Decisione semantica di uno swipe orizzontale, indipendente dal lato. */
enum class SwiperDecision { KEEP, DELETE }

/** Lato fisico dello swipe. */
enum class SwipeDirection { LEFT, RIGHT }

/**
 * Unica fonte di verita' per il significato di uno swipe.
 *
 * Senza inversione: sinistra = DELETE, destra = KEEP (comportamento
 * storico di CleanSweep). Con [invertSwipe] i due lati si scambiano.
 * Overlay, colori e azioni di accessibilita' devono derivare da qui,
 * mai reinterpretare il booleano in proprio: e' la classe di bug che in
 * Cleanify invertiva i pulsanti Keep/Delete rispetto all'icona mostrata.
 */
object SwipeMapping {

    fun swipeAction(direction: SwipeDirection, invertSwipe: Boolean): SwiperDecision =
        when (direction) {
            SwipeDirection.LEFT ->
                if (invertSwipe) SwiperDecision.KEEP else SwiperDecision.DELETE
            SwipeDirection.RIGHT ->
                if (invertSwipe) SwiperDecision.DELETE else SwiperDecision.KEEP
        }
}

/** Axis locked for one card drag once cumulative movement passes slop. */
enum class SwipeDragAxis { HORIZONTAL, VERTICAL }

/**
 * Pure drag mathematics for the swiper card.
 *
 * The important property is continuity for slow drags: axis selection and
 * displacement are based on cumulative movement from touch-down, never on
 * whether one individual pointer event happened to exceed touch slop.
 * Applying slop per event discards the small movements of a slow finger
 * and then adds only the first larger event, which feels step-like.
 */
object SwipeDragMath {

    /**
     * Axis to lock, or null while cumulative movement is still within
     * [touchSlop]. When vertical swipes are disabled, a clear horizontal
     * component can still lock on a diagonal drag; a nearly straight
     * vertical drag does not, so it cannot turn into an accidental
     * horizontal decision from a few pixels of sideways drift.
     */
    fun axisFor(
        cumulativeX: Float,
        cumulativeY: Float,
        touchSlop: Float,
        verticalEnabled: Boolean
    ): SwipeDragAxis? {
        val absX = kotlin.math.abs(cumulativeX)
        val absY = kotlin.math.abs(cumulativeY)
        if (maxOf(absX, absY) <= touchSlop) return null
        return when {
            absX >= absY -> SwipeDragAxis.HORIZONTAL
            verticalEnabled -> SwipeDragAxis.VERTICAL
            absX > touchSlop && absX >= absY * 0.5f ->
                SwipeDragAxis.HORIZONTAL
            else -> null
        }
    }

    /**
     * Card displacement for cumulative finger movement [cumulative] after
     * locking in [lockedSign] direction at [anchorDistance] from
     * touch-down. Anchoring at the lock point (rather than subtracting
     * only touch slop) means a diagonal drag that locks late still starts
     * from zero instead of jumping by the distance already travelled.
     * Afterwards every finger pixel moves the card one pixel, including
     * when reversing through the origin (no dead zone).
     */
    fun displacement(
        cumulative: Float,
        lockedSign: Float,
        anchorDistance: Float
    ): Float = cumulative - lockedSign * anchorDistance

    /** Physical release outcome of one card gesture. */
    enum class ReleaseOutcome { NONE, LEFT, RIGHT, DOWN }

    /**
     * Decision on release, from movement relative to touch-down on the
     * locked axis only. Relative (not absolute card offset) so catching
     * a springing-back card past threshold cannot decide with a tiny
     * movement, and a preserved cross-axis offset cannot fire the
     * other axis. Pinch-transformed and system-cancelled gestures
     * never decide.
     */
    fun releaseOutcome(
        axis: SwipeDragAxis?,
        deltaX: Float,
        deltaY: Float,
        thresholdPx: Float,
        downThresholdPx: Float,
        wasTransforming: Boolean,
        wasCancelled: Boolean
    ): ReleaseOutcome {
        if (wasTransforming || wasCancelled) return ReleaseOutcome.NONE
        return when (axis) {
            SwipeDragAxis.HORIZONTAL -> when {
                deltaX < -thresholdPx -> ReleaseOutcome.LEFT
                deltaX > thresholdPx -> ReleaseOutcome.RIGHT
                else -> ReleaseOutcome.NONE
            }
            SwipeDragAxis.VERTICAL ->
                if (deltaY > downThresholdPx) ReleaseOutcome.DOWN
                else ReleaseOutcome.NONE
            null -> ReleaseOutcome.NONE
        }
    }

    /** Smoothstep feedback progress: gentle start/end, monotonic. */
    fun smoothProgress(progress: Float): Float {
        val p = progress.coerceIn(0f, 1f)
        return p * p * (3f - 2f * p)
    }

    /**
     * Card rotation from horizontal offset, normalised by the decision
     * threshold instead of raw pixels so density/sensitivity do not make
     * the first pixels twist abruptly. Reaches 5 degrees at threshold and
     * eases toward 7 degrees well past it.
     */
    fun rotationDegrees(offsetX: Float, thresholdPx: Float): Float {
        if (thresholdPx <= 0f) return 0f
        val sign = if (offsetX < 0f) -1f else 1f
        val ratio = kotlin.math.abs(offsetX) / thresholdPx
        val degrees = if (ratio <= 1f) {
            5f * smoothProgress(ratio)
        } else {
            5f + 2f * smoothProgress((ratio - 1f) / 1.5f)
        }
        return sign * degrees
    }
}
