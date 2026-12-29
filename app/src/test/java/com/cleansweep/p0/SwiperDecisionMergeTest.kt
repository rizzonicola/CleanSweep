package com.cleansweep.p0

import com.cleansweep.domain.session.SwiperDecisionKind
import com.cleansweep.domain.session.SwiperDecisionMerge
import org.junit.Assert.assertEquals
import org.junit.Test

class SwiperDecisionMergeTest {
    @Test
    fun `opposite verdict replaces earlier primary decision`() {
        assertEquals(
            emptyList<SwiperDecisionKind>(),
            SwiperDecisionMerge.retainedExistingKinds(
                listOf(SwiperDecisionKind.DELETE),
                SwiperDecisionKind.KEEP
            )
        )
        assertEquals(
            emptyList<SwiperDecisionKind>(),
            SwiperDecisionMerge.retainedExistingKinds(
                listOf(SwiperDecisionKind.KEEP),
                SwiperDecisionKind.DELETE
            )
        )
    }

    @Test
    fun `plain screenshot survives a later keep or delete`() {
        assertEquals(
            listOf(SwiperDecisionKind.SCREENSHOT),
            SwiperDecisionMerge.retainedExistingKinds(
                listOf(SwiperDecisionKind.SCREENSHOT, SwiperDecisionKind.DELETE),
                SwiperDecisionKind.KEEP
            )
        )
    }

    @Test
    fun `keep or delete cancels screenshot and delete`() {
        assertEquals(
            emptyList<SwiperDecisionKind>(),
            SwiperDecisionMerge.retainedExistingKinds(
                listOf(SwiperDecisionKind.SCREENSHOT_DELETE),
                SwiperDecisionKind.KEEP
            )
        )
    }

    @Test
    fun `move preserves conversion decisions`() {
        assertEquals(
            listOf(
                SwiperDecisionKind.SCREENSHOT,
                SwiperDecisionKind.SCREENSHOT_DELETE
            ),
            SwiperDecisionMerge.retainedExistingKinds(
                listOf(
                    SwiperDecisionKind.KEEP,
                    SwiperDecisionKind.SCREENSHOT,
                    SwiperDecisionKind.SCREENSHOT_DELETE
                ),
                SwiperDecisionKind.MOVE
            )
        )
    }

    @Test
    fun `screenshot preserves primary verdict and replaces conversion`() {
        assertEquals(
            listOf(SwiperDecisionKind.DELETE),
            SwiperDecisionMerge.retainedExistingKinds(
                listOf(
                    SwiperDecisionKind.DELETE,
                    SwiperDecisionKind.SCREENSHOT_DELETE
                ),
                SwiperDecisionKind.SCREENSHOT
            )
        )
    }

    @Test
    fun `screenshot and delete preserves move for converted image`() {
        assertEquals(
            listOf(SwiperDecisionKind.MOVE),
            SwiperDecisionMerge.retainedExistingKinds(
                listOf(
                    SwiperDecisionKind.KEEP,
                    SwiperDecisionKind.MOVE,
                    SwiperDecisionKind.SCREENSHOT
                ),
                SwiperDecisionKind.SCREENSHOT_DELETE
            )
        )
    }
}
