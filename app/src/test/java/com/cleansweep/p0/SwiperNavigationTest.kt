package com.cleansweep.p0

import com.cleansweep.domain.session.SwiperNavigation
import org.junit.Assert.assertEquals
import org.junit.Test

class SwiperNavigationTest {

    @Test
    fun `going back from item 90 and deciding item 80 continues at 81`() {
        // Zero-based indices: item 90 is index 89, item 80 is index 79.
        // Items 81..90 are already decided; none may be skipped over.
        val remaining = (90 until 100).toSet()
        var current = 79
        val visited = mutableListOf<Int>()
        repeat(11) {
            current = SwiperNavigation.nextSequentialIndex(
                itemCount = 100,
                currentIndex = current
            ) { it in remaining }
            visited += current
        }
        // Items 81..91 in one-based terms, in strict order.
        assertEquals((80..90).toList(), visited)
    }

    @Test
    fun `already decided and skipped items are traversed sequentially`() {
        val remaining = setOf(9)
        assertEquals(
            5,
            SwiperNavigation.nextSequentialIndex(10, 4) { it in remaining }
        )
        assertEquals(
            6,
            SwiperNavigation.nextSequentialIndex(10, 5) { it in remaining }
        )
    }

    @Test
    fun `end wraps only to first remaining undecided item`() {
        val remaining = setOf(2, 5)
        assertEquals(
            2,
            SwiperNavigation.nextSequentialIndex(10, 9) { it in remaining }
        )
    }

    @Test
    fun `decided or skipped only tail terminates instead of looping`() {
        assertEquals(
            -1,
            SwiperNavigation.nextSequentialIndex(10, 9) { false }
        )
        assertEquals(
            -1,
            SwiperNavigation.nextSequentialIndex(1, 0) { false }
        )
        assertEquals(
            -1,
            SwiperNavigation.nextSequentialIndex(0, 0) { true }
        )
    }

    @Test
    fun `skipped review follows current position then wraps`() {
        val skipped = setOf(1, 4, 8)
        assertEquals(
            8,
            SwiperNavigation.nextSequentialMatchingIndex(10, 4) {
                it in skipped
            }
        )
        assertEquals(
            1,
            SwiperNavigation.nextSequentialMatchingIndex(10, 8) {
                it in skipped
            }
        )
        assertEquals(
            -1,
            SwiperNavigation.nextSequentialMatchingIndex(10, 8) { false }
        )
    }

    @Test
    fun `deleted current item is replaced by item sliding into its slot`() {
        // Even when the replacement is already decided (not remaining).
        assertEquals(
            4,
            SwiperNavigation.replacementIndexAfterRemoval(9, 4) { false }
        )
        // Deleting the last item wraps only to remaining work.
        assertEquals(
            2,
            SwiperNavigation.replacementIndexAfterRemoval(9, 9) { it == 2 }
        )
        assertEquals(
            -1,
            SwiperNavigation.replacementIndexAfterRemoval(9, 9) { false }
        )
    }
}
