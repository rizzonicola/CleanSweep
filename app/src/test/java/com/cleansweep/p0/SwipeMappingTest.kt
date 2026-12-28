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
