package com.cleansweep.domain.session

/**
 * Pure sequential navigation for an ordered swiper session.
 *
 * The user's current position is authoritative: after deciding or
 * skipping an item, forward progression moves to the immediately
 * following item even when that item was already decided. It never
 * jumps to the furthest previously reached position or to the next
 * undecided item in the middle of the list.
 *
 * Only at the physical end of the list does navigation wrap, and then
 * only to the first item that still needs a decision. Skipped and
 * decided items do not count as remaining, so traversing an already
 * decided tail terminates in review/completion instead of looping.
 */
object SwiperNavigation {

    /**
     * Index after [currentIndex], or the first remaining index when
     * wrapping from the end. Returns -1 when there is no next item and
     * no remaining work.
     */
    fun nextSequentialIndex(
        itemCount: Int,
        currentIndex: Int,
        isRemaining: (Int) -> Boolean
    ): Int {
        if (itemCount <= 0) return -1
        val nextIndex = currentIndex + 1
        if (nextIndex in 0 until itemCount) return nextIndex
        for (index in 0 until itemCount) {
            if (isRemaining(index)) return index
        }
        return -1
    }

    /**
     * Next matching index strictly after [currentIndex], wrapping to
     * earlier matches. Used by the explicit skipped-review pass, where
     * only skipped items are visited but their order still follows the
     * user's current position.
     */
    fun nextSequentialMatchingIndex(
        itemCount: Int,
        currentIndex: Int,
        isMatch: (Int) -> Boolean
    ): Int {
        if (itemCount <= 0) return -1
        for (index in (currentIndex + 1) until itemCount) {
            if (isMatch(index)) return index
        }
        for (index in 0 until minOf(currentIndex, itemCount)) {
            if (isMatch(index)) return index
        }
        return -1
    }

    /**
     * Replacement position after the item formerly at [removedIndex]
     * disappears from a list that now has [itemCount] items. The item
     * that slid into the removed slot is next, regardless of its
     * decision state; removing the last item wraps only to remaining
     * work.
     */
    fun replacementIndexAfterRemoval(
        itemCount: Int,
        removedIndex: Int,
        isRemaining: (Int) -> Boolean
    ): Int {
        if (itemCount <= 0) return -1
        if (removedIndex in 0 until itemCount) return removedIndex
        for (index in 0 until itemCount) {
            if (isRemaining(index)) return index
        }
        return -1
    }
}
