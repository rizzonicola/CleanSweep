/*
 * CleanSweep
 * Copyright (c) 2025 LoopOtto
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or any later version.
 */

package com.cleansweep.p0

import com.cleansweep.ui.screens.swiper.SwipeDirection
import com.cleansweep.ui.screens.swiper.SwipeMapping
import com.cleansweep.ui.screens.swiper.SwiperDecision
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/**
 * P0: one source of truth for what a swipe means. CleanSweep has no
 * Keep/Delete buttons (swipe only), so the Cleanify button-inversion bug
 * does not apply; the risk here is the invertSwipe boolean being
 * reinterpreted independently by the card overlay and the ViewModel
 * handlers, plus a stale default being read before preferences load.
 *
 * Seam: [SwipeMapping] (com.cleansweep.ui.screens.swiper), wired into
 * the card overlay colors and accessibility action labels in
 * SwiperScreen. SwiperViewModel.handleSwipeLeft/Right still interpret
 * the boolean directly (out of scope for this integration) and must
 * be routed through the same mapping to close the loop.
 */
class SwipeMappingTest {

    @Test
    fun `senza inversione sinistra cancella e destra conserva`() {
        assertEquals(
            SwiperDecision.DELETE,
            SwipeMapping.swipeAction(SwipeDirection.LEFT, invertSwipe = false)
        )
        assertEquals(
            SwiperDecision.KEEP,
            SwipeMapping.swipeAction(SwipeDirection.RIGHT, invertSwipe = false)
        )
    }

    @Test
    fun `con inversione sinistra conserva e destra cancella`() {
        assertEquals(
            SwiperDecision.KEEP,
            SwipeMapping.swipeAction(SwipeDirection.LEFT, invertSwipe = true)
        )
        assertEquals(
            SwiperDecision.DELETE,
            SwipeMapping.swipeAction(SwipeDirection.RIGHT, invertSwipe = true)
        )
    }

    @Test
    fun `i due lati decidono sempre opposti`() {
        for (invert in listOf(false, true)) {
            assertNotEquals(
                "invert=$invert",
                SwipeMapping.swipeAction(SwipeDirection.LEFT, invert),
                SwipeMapping.swipeAction(SwipeDirection.RIGHT, invert)
            )
        }
    }

    @Test
    fun `inversione scambia esattamente le azioni`() {
        for (direction in SwipeDirection.entries) {
            assertNotEquals(
                SwipeMapping.swipeAction(direction, invertSwipe = false),
                SwipeMapping.swipeAction(direction, invertSwipe = true)
            )
        }
    }
}

class SwipeDragMathTest {

    @Test
    fun `slow drag locks from cumulative movement not single events`() {
        val slop = 18f
        var cumulative = 0f
        var axis: com.cleansweep.ui.screens.swiper.SwipeDragAxis? = null
        // Six 4px events: each is below slop, together they are a drag.
        repeat(6) {
            cumulative += 4f
            axis = com.cleansweep.ui.screens.swiper.SwipeDragMath.axisFor(
                cumulativeX = cumulative,
                cumulativeY = 1f,
                touchSlop = slop,
                verticalEnabled = true
            ) ?: axis
        }
        assertEquals(
            com.cleansweep.ui.screens.swiper.SwipeDragAxis.HORIZONTAL,
            axis
        )
    }

    @Test
    fun `displacement is continuous one to one after lock`() {
        val math = com.cleansweep.ui.screens.swiper.SwipeDragMath
        // A diagonal drag can lock at 30px: displacement still starts at
        // zero there instead of jumping by 30 - touchSlop.
        var previous = math.displacement(30f, lockedSign = 1f, anchorDistance = 30f)
        assertEquals(0f, previous, 0.001f)
        for (cumulative in listOf(34f, 38f, 42f, 30f, 0f, -20f)) {
            val current = math.displacement(
                cumulative, lockedSign = 1f, anchorDistance = 30f
            )
            // No dead zone when reversing through the origin.
            assertEquals(cumulative - 30f, current, 0.001f)
            previous = current
        }
        assertEquals(-50f, previous, 0.001f)
    }

    @Test
    fun `vertical drag does not lock when swipe down is disabled`() {
        val math = com.cleansweep.ui.screens.swiper.SwipeDragMath
        assertEquals(
            null,
            math.axisFor(2f, 40f, touchSlop = 18f, verticalEnabled = false)
        )
        assertEquals(
            com.cleansweep.ui.screens.swiper.SwipeDragAxis.HORIZONTAL,
            math.axisFor(30f, 40f, touchSlop = 18f, verticalEnabled = false)
        )
        assertEquals(
            null,
            math.axisFor(19f, 100f, touchSlop = 18f, verticalEnabled = false)
        )
    }

    @Test
    fun `feedback progress and rotation ease without steps`() {
        val math = com.cleansweep.ui.screens.swiper.SwipeDragMath
        assertEquals(0f, math.smoothProgress(0f), 0.001f)
        assertEquals(0.5f, math.smoothProgress(0.5f), 0.001f)
        assertEquals(1f, math.smoothProgress(1f), 0.001f)
        assertEquals(0f, math.rotationDegrees(0f, thresholdPx = 240f), 0.001f)
        assertEquals(5f, math.rotationDegrees(240f, thresholdPx = 240f), 0.001f)
        assertEquals(-5f, math.rotationDegrees(-240f, thresholdPx = 240f), 0.001f)
        assertEquals(7f, math.rotationDegrees(600f, thresholdPx = 240f), 0.001f)
    }

    @Test
    fun `release outcome relative axis only and never pinch or cancel`() {
        val math = com.cleansweep.ui.screens.swiper.SwipeDragMath
        val axis = com.cleansweep.ui.screens.swiper.SwipeDragAxis.HORIZONTAL
        // Catching a springing-back card: small relative movement.
        assertEquals(
            com.cleansweep.ui.screens.swiper.SwipeDragMath.ReleaseOutcome.NONE,
            math.releaseOutcome(axis, 19f, 0f, 80f, 64f, false, false)
        )
        // Preserved cross-axis offset cannot fire swipe-down.
        assertEquals(
            com.cleansweep.ui.screens.swiper.SwipeDragMath.ReleaseOutcome.NONE,
            math.releaseOutcome(axis, 0f, 200f, 80f, 64f, false, false)
        )
        assertEquals(
            com.cleansweep.ui.screens.swiper.SwipeDragMath.ReleaseOutcome.RIGHT,
            math.releaseOutcome(axis, 81f, 0f, 80f, 64f, false, false)
        )
        // Pinch after drag and system cancel never decide.
        assertEquals(
            com.cleansweep.ui.screens.swiper.SwipeDragMath.ReleaseOutcome.NONE,
            math.releaseOutcome(axis, 200f, 0f, 80f, 64f, true, false)
        )
        assertEquals(
            com.cleansweep.ui.screens.swiper.SwipeDragMath.ReleaseOutcome.NONE,
            math.releaseOutcome(axis, 200f, 0f, 80f, 64f, false, true)
        )
        assertEquals(
            com.cleansweep.ui.screens.swiper.SwipeDragMath.ReleaseOutcome.DOWN,
            math.releaseOutcome(
                com.cleansweep.ui.screens.swiper.SwipeDragAxis.VERTICAL,
                200f, 65f, 80f, 64f, false, false
            )
        )
    }
}
