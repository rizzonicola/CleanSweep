package com.cleansweep.p0

import com.cleansweep.domain.session.MediaTypeFilter
import com.cleansweep.domain.session.MonthResumeCodec
import com.cleansweep.domain.session.MonthResumeStage
import com.cleansweep.domain.session.MonthResumeState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MonthResumeTest {
    private val commaVideo =
        "/storage/emulated/0/Download/Signori, oggi vi mostro come si fa.mp4"
    private val commaImage =
        "/storage/emulated/0/Download/960px-Arthur_Schopenhauer_by_J_Schäfer,_1859b.jpg_utm_source=en.wikipedia.jpg"

    @Test
    fun `resume codec round trips comma paths skipped and excluded`() {
        val state = MonthResumeState(
            monthKey = "2021-08",
            filter = MediaTypeFilter.VIDEOS,
            stage = MonthResumeStage.REVIEW,
            currentItemId = commaVideo,
            nextItemId = commaImage,
            previousItemId = "/a/prev,one.jpg",
            currentIndex = 41,
            skippedIds = setOf(commaImage),
            excludedIds = setOf("/a/excluded,one.jpg"),
            reviewingSkipped = false,
            applyInProgress = true,
            active = true,
            updatedAtMillis = 1234L
        )
        val encoded = MonthResumeCodec.mergeIntoEncodedMap("", state)
        assertEquals(state, MonthResumeCodec.decodeMap(encoded)[state.key])
        assertEquals(state, MonthResumeCodec.activeState(
            MonthResumeCodec.decodeMap(encoded)
        ))
    }

    @Test
    fun `resume map preserves corrupt tail and other months`() {
        val august = MonthResumeState(
            monthKey = "2021-08",
            filter = MediaTypeFilter.ALL,
            stage = MonthResumeStage.SWIPER,
            currentItemId = commaVideo,
            updatedAtMillis = 1L
        )
        val corrupt = MonthResumeCodec.encodeMap(mapOf(august.key to august)) +
            "9:corrupt"
        val september = august.copy(
            monthKey = "2021-09",
            currentItemId = commaImage,
            updatedAtMillis = 2L
        )
        val merged = MonthResumeCodec.mergeIntoEncodedMap(corrupt, september)
        val decoded = MonthResumeCodec.decodeMapPartial(merged)
        assertEquals(setOf(august.key, september.key), decoded.states.keys)
        assertTrue(decoded.opaqueRemainder.isNotEmpty())
    }

    @Test
    fun `resolve restores exact decided cursor and review stage`() {
        val items = listOf("/a/1.jpg", commaImage, "/a/3.jpg")
        val state = MonthResumeState(
            monthKey = "2025-01",
            filter = MediaTypeFilter.IMAGES,
            stage = MonthResumeStage.REVIEW,
            currentItemId = commaImage,
            currentIndex = 1,
            excludedIds = setOf("/a/3.jpg")
        )
        val resolved = MonthResumeCodec.resolve(
            state,
            items,
            decidedIds = setOf(commaImage),
            pendingIds = setOf(commaImage)
        )
        assertEquals(1, resolved.index)
        assertEquals(MonthResumeStage.REVIEW, resolved.stage)
        assertEquals(setOf("/a/3.jpg"), resolved.excludedIds)
    }

    @Test
    fun `resolve uses neighbour when current deleted and filters ghosts`() {
        val items = listOf("/a/1.jpg", "/a/3.jpg", "/a/4.jpg")
        val state = MonthResumeState(
            monthKey = "unknown-date",
            filter = MediaTypeFilter.ALL,
            stage = MonthResumeStage.SWIPER,
            currentItemId = "/a/deleted,one.jpg",
            nextItemId = "/a/3.jpg",
            previousItemId = "/a/1.jpg",
            currentIndex = 1,
            skippedIds = setOf("/a/4.jpg", "/a/gone.jpg"),
            excludedIds = setOf("/a/gone2.jpg")
        )
        val resolved = MonthResumeCodec.resolve(
            state, items, decidedIds = setOf("/a/1.jpg"), pendingIds = emptySet()
        )
        assertEquals(1, resolved.index)
        assertEquals(setOf("/a/4.jpg"), resolved.skippedIds)
        assertEquals(emptySet<String>(), resolved.excludedIds)
    }

    @Test
    fun `resolve complete with new item resumes swiper`() {
        val state = MonthResumeState(
            monthKey = "2025-01",
            filter = MediaTypeFilter.ALL,
            stage = MonthResumeStage.COMPLETE,
            currentItemId = "/a/1.jpg",
            currentIndex = 0
        )
        val resolved = MonthResumeCodec.resolve(
            state,
            listOf("/a/1.jpg", "/a/new.jpg"),
            decidedIds = setOf("/a/1.jpg"),
            pendingIds = emptySet()
        )
        assertEquals(MonthResumeStage.SWIPER, resolved.stage)
        assertEquals(1, resolved.index)
    }

    @Test
    fun `resolve review without pending returns to swiper`() {
        val state = MonthResumeState(
            monthKey = "2025-01",
            filter = MediaTypeFilter.ALL,
            stage = MonthResumeStage.REVIEW,
            currentItemId = "/a/excluded.jpg",
            currentIndex = 0,
            excludedIds = setOf("/a/excluded.jpg")
        )
        val resolved = MonthResumeCodec.resolve(
            state,
            listOf("/a/excluded.jpg"),
            decidedIds = emptySet(),
            pendingIds = emptySet()
        )
        assertEquals(MonthResumeStage.SWIPER, resolved.stage)
        assertEquals(0, resolved.index)
    }

    @Test
    fun `clear and deactivate are scoped by filter`() {
        val all = MonthResumeState(
            monthKey = "2025-01", filter = MediaTypeFilter.ALL,
            stage = MonthResumeStage.SWIPER, updatedAtMillis = 1L
        )
        val images = all.copy(filter = MediaTypeFilter.IMAGES, updatedAtMillis = 2L)
        var encoded = MonthResumeCodec.mergeIntoEncodedMap("", all)
        encoded = MonthResumeCodec.mergeIntoEncodedMap(encoded, images)
        // Single-active invariant: writing IMAGES active deactivated
        // ALL; deactivating IMAGES leaves no active session.
        assertEquals(
            images,
            MonthResumeCodec.activeState(MonthResumeCodec.decodeMap(encoded))
        )
        val deactivated = MonthResumeCodec.deactivateInEncodedMap(
            encoded, "2025-01", MediaTypeFilter.IMAGES
        )
        assertNull(
            MonthResumeCodec.activeState(MonthResumeCodec.decodeMap(deactivated))
        )
        val cleared = MonthResumeCodec.clearFromEncodedMap(
            encoded, "2025-01", MediaTypeFilter.ALL
        )
        assertEquals(
            setOf(images.key),
            MonthResumeCodec.decodeMap(cleared).keys
        )
        assertNull(
            MonthResumeCodec.activeState(
                MonthResumeCodec.decodeMap(
                    MonthResumeCodec.clearFromEncodedMap(encoded, "2025-01")
                )
            )
        )
    }

    @Test
    fun `delayed older active write does not steal auto resume`() {
        val newer = MonthResumeState(
            monthKey = "2025-02", filter = MediaTypeFilter.ALL,
            stage = MonthResumeStage.SWIPER, updatedAtMillis = 10L
        )
        val older = MonthResumeState(
            monthKey = "2025-01", filter = MediaTypeFilter.ALL,
            stage = MonthResumeStage.SWIPER, updatedAtMillis = 5L
        )
        var encoded = MonthResumeCodec.mergeIntoEncodedMap("", newer)
        encoded = MonthResumeCodec.mergeIntoEncodedMap(encoded, older)
        assertEquals(
            newer,
            MonthResumeCodec.activeState(MonthResumeCodec.decodeMap(encoded))
        )
    }

    @Test
    fun `scrub removes stale skip and exclusion from other filters`() {
        val all = MonthResumeState(
            monthKey = "2025-01", filter = MediaTypeFilter.ALL,
            stage = MonthResumeStage.SWIPER,
            skippedIds = setOf("/a/1.jpg"), excludedIds = setOf("/a/2.jpg"),
            updatedAtMillis = 1L
        )
        val images = all.copy(filter = MediaTypeFilter.IMAGES, updatedAtMillis = 2L)
        var encoded = MonthResumeCodec.mergeIntoEncodedMap("", all)
        encoded = MonthResumeCodec.mergeIntoEncodedMap(encoded, images)
        val scrubbed = MonthResumeCodec.scrubIdsFromEncodedMap(
            encoded, "2025-01", setOf("/a/1.jpg", "/a/2.jpg"), images.key
        )
        val states = MonthResumeCodec.decodeMap(scrubbed)
        assertEquals(emptySet<String>(), states[all.key]?.skippedIds)
        assertEquals(emptySet<String>(), states[all.key]?.excludedIds)
        assertEquals(setOf("/a/1.jpg"), states[images.key]?.skippedIds)
    }

    @Test
    fun `reconcile keeps cursor when an anchor remains and splits skips`() {
        val state = MonthResumeState(
            monthKey = "2025-01",
            filter = MediaTypeFilter.ALL,
            stage = MonthResumeStage.SWIPER,
            currentItemId = "/a/moved.jpg",
            nextItemId = "/a/stays.jpg",
            skippedIds = setOf("/a/moved-skip.jpg", "/a/stays-skip.jpg"),
            updatedAtMillis = 5L
        )
        val encoded = MonthResumeCodec.mergeIntoEncodedMap("", state)
        val reconciled = MonthResumeCodec.reconcileEncodedMap(
            encoded,
            mapOf(
                "/a/moved.jpg" to "2024-12",
                "/a/stays.jpg" to "2025-01",
                "/a/moved-skip.jpg" to "2024-12",
                "/a/stays-skip.jpg" to "2025-01"
            )
        )
        val states = MonthResumeCodec.decodeMap(reconciled)
        assertEquals(
            setOf("/a/stays-skip.jpg"),
            states["2025-01|ALL"]?.skippedIds
        )
        assertEquals(
            setOf("/a/moved-skip.jpg"),
            states["2024-12|ALL"]?.skippedIds
        )
    }

    @Test
    fun `reconcile split survives preexisting target cursor`() {
        val source = MonthResumeState(
            monthKey = "2025-01", filter = MediaTypeFilter.ALL,
            stage = MonthResumeStage.SWIPER,
            currentItemId = "/a/stays.jpg", nextItemId = "/a/stays2.jpg",
            skippedIds = setOf("/a/moved-skip.jpg"),
            updatedAtMillis = 5L
        )
        val target = MonthResumeState(
            monthKey = "2024-12", filter = MediaTypeFilter.ALL,
            stage = MonthResumeStage.SWIPER,
            currentItemId = "/a/target.jpg",
            skippedIds = setOf("/a/target-skip.jpg"),
            updatedAtMillis = 6L
        )
        // Source first in the encoded map, then target: split must
        // not be overwritten when the target cursor is processed.
        var encoded = MonthResumeCodec.mergeIntoEncodedMap("", source)
        encoded = MonthResumeCodec.mergeIntoEncodedMap(
            encoded, target.copy(active = false)
        )
        val reconciled = MonthResumeCodec.reconcileEncodedMap(
            encoded,
            mapOf(
                "/a/stays.jpg" to "2025-01",
                "/a/stays2.jpg" to "2025-01",
                "/a/moved-skip.jpg" to "2024-12",
                "/a/target.jpg" to "2024-12",
                "/a/target-skip.jpg" to "2024-12"
            )
        )
        assertEquals(
            setOf("/a/target-skip.jpg", "/a/moved-skip.jpg"),
            MonthResumeCodec.decodeMap(reconciled)["2024-12|ALL"]?.skippedIds
        )
    }

    @Test
    fun `reconcile moves cursor to regrouped month`() {
        val state = MonthResumeState(
            monthKey = "2025-01",
            filter = MediaTypeFilter.ALL,
            stage = MonthResumeStage.SWIPER,
            currentItemId = commaImage,
            updatedAtMillis = 5L
        )
        val encoded = MonthResumeCodec.mergeIntoEncodedMap("", state)
        val reconciled = MonthResumeCodec.reconcileEncodedMap(
            encoded, mapOf(commaImage to "2024-12")
        )
        assertEquals(
            setOf("2024-12|ALL"),
            MonthResumeCodec.decodeMap(reconciled).keys
        )
    }
}
