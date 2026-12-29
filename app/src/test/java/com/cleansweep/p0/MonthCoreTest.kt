package com.cleansweep.p0

import com.cleansweep.data.model.MediaItem
import com.cleansweep.data.repository.AppLocale
import com.cleansweep.domain.session.MediaTypeFilter
import com.cleansweep.domain.session.MonthPaging
import com.cleansweep.domain.session.MonthPendingAction
import com.cleansweep.domain.session.MonthPendingCodec
import com.cleansweep.domain.session.MonthPendingPersist
import com.cleansweep.domain.session.MonthPendingRecord
import com.cleansweep.domain.session.MonthRedo
import com.cleansweep.domain.session.MonthSession
import com.cleansweep.domain.session.MonthSessionStore
import com.cleansweep.domain.session.MonthSessions
import com.cleansweep.domain.session.MonthStatus
import com.cleansweep.domain.session.SessionMode
import com.cleansweep.ui.screens.session.SessionSetupUiState
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import kotlinx.coroutines.delay
import org.junit.Test
import sun.misc.Unsafe
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId

/**
 * Month-first core: default mode, month status from processed + pending,
 * redo scoping, paging/order, pending encode/decode with hostile paths.
 * Pure JVM only; MediaItem fakes use the same Unsafe seam as
 * MonthSessionsRedesignTest (uri=null, only id/date/isVideo are read).
 */
class MonthCoreTest {

    @After
    fun tearDown() {
        MonthSessionStore.clear()
        MonthSessionStore.clearMissingItems()
    }

    // ---- Home default ----

    @Test
    fun `home parte in modalita mese`() {
        assertEquals(SessionMode.MONTH, SessionSetupUiState().sessionMode)
    }

    @Test
    fun `locale francese presente con tag fr`() {
        assertEquals("fr", AppLocale.FRENCH.tag)
    }

    // ---- MonthStatus / decided / remaining ----

    @Test
    fun `mese non iniziato in corso completato`() {
        val items = items(4)
        val fresh = MonthSession(DEC_2026, items, reviewedCount = 0)
        assertEquals(MonthStatus.NOT_STARTED, fresh.status)
        assertEquals(0, fresh.decidedCount)
        assertEquals(4, fresh.remainingCount)
        assertFalse(fresh.status == MonthStatus.COMPLETE)

        val partial = MonthSession(DEC_2026, items, reviewedCount = 1, pendingCount = 1)
        assertEquals(MonthStatus.IN_PROGRESS, partial.status)
        assertEquals(2, partial.decidedCount)
        assertEquals(2, partial.remainingCount)

        val done = MonthSession(DEC_2026, items, reviewedCount = 4)
        assertEquals(MonthStatus.COMPLETE, done.status)
        assertTrue(done.status == MonthStatus.COMPLETE)
        assertEquals(0, done.remainingCount)
    }

    @Test
    fun `pending impediscono completato anche se tutto deciso`() {
        // Everything decided but not applied: still needs review.
        val awaitingReview = MonthSession(DEC_2026, items(3), reviewedCount = 1, pendingCount = 2)
        assertEquals(3, awaitingReview.decidedCount)
        assertEquals(0, awaitingReview.remainingCount)
        assertEquals(MonthStatus.IN_PROGRESS, awaitingReview.status)
        assertFalse(awaitingReview.status == MonthStatus.COMPLETE)
    }

    @Test
    fun `decided limitato al totale e mese vuoto non completato`() {
        val over = MonthSession(DEC_2026, items(2), reviewedCount = 2, pendingCount = 5)
        assertEquals(2, over.decidedCount)
        assertEquals(0, over.remainingCount)
        assertEquals(MonthStatus.IN_PROGRESS, over.status)

        val empty = MonthSession(DEC_2026, emptyList(), reviewedCount = 0)
        assertEquals(MonthStatus.NOT_STARTED, empty.status)
        assertFalse(empty.status == MonthStatus.COMPLETE)
    }

    @Test
    fun `group conta pending senza doppio conteggio con reviewed`() {
        val monthItems = items(4)
        val session = MonthSessions.group(
            monthItems,
            MediaTypeFilter.ALL,
            reviewedIds = setOf(monthItems[0].id, monthItems[1].id),
            // item 1 is both reviewed and pending (stale record): count once.
            // The foreign id belongs to no month item: never counted.
            pendingIds = setOf(monthItems[1].id, monthItems[2].id, "/altro/x.jpg"),
            zone = UTC
        ).single()
        assertEquals(2, session.reviewedCount)
        assertEquals(1, session.pendingCount)
        assertEquals(3, session.decidedCount)
        assertEquals(1, session.remainingCount)
        assertEquals(MonthStatus.IN_PROGRESS, session.status)
    }

    // ---- Redo scoping ----

    @Test
    fun `rifai mese dimentica solo id esistenti del mese`() {
        val monthIds = listOf("/dcim/a.jpg", "/dcim/b.jpg", "/dcim/c.jpg")
        val processed = setOf(
            "/dcim/a.jpg",          // in month, processed -> forget
            "/dcim/c.jpg",          // in month, processed -> forget
            "/altro/d.jpg",         // other month/folder -> keep
            "/dcim/cancellato.jpg"  // deleted, no longer in month -> keep mark, no resurrection
        )
        assertEquals(
            setOf("/dcim/a.jpg", "/dcim/c.jpg"),
            MonthRedo.forgetIds(monthIds, processed)
        )
        assertTrue(MonthRedo.forgetIds(monthIds, emptySet()).isEmpty())
        assertTrue(MonthRedo.forgetIds(emptyList(), processed).isEmpty())
    }

    // ---- Store hand-off ----

    @Test
    fun `store snapshot porta mese items e id ordinati deduplicati`() {
        val a = item("/dcim/a.jpg", "2026-12-01T12:00:00Z")
        val b = item("/dcim/b.jpg", "2026-12-02T12:00:00Z")
        val token = MonthSessionStore.set(MonthSession(DEC_2026, listOf(a, b, a), 0))
        val snapshot = MonthSessionStore.snapshot!!
        assertEquals(token, snapshot.token)
        assertEquals(DEC_2026, snapshot.month)
        assertEquals(listOf(a, b), snapshot.items)
        assertEquals(listOf("/dcim/a.jpg", "/dcim/b.jpg"), snapshot.items.map { it.id })

        MonthSessionStore.set(listOf(b), YearMonth.of(2026, 11))
        assertEquals(YearMonth.of(2026, 11), MonthSessionStore.snapshot!!.month)
        assertEquals(listOf("/dcim/b.jpg"), MonthSessionStore.snapshot!!.items.map { it.id })
    }

    // ---- Order + paging ----

    @Test
    fun `prima pagina contiene primo non revisionato in ordine stretto`() {
        // 200 items, first 150 decided: resume must start at index 150,
        // the chronologically first undecided, inside the first window.
        val monthItems = items(200)
        val decided = monthItems.take(150).map { it.id }.toSet()
        val first = MonthPaging.firstUndecidedIndex(monthItems, decided)
        assertEquals(150, first)
        val end = MonthPaging.initialEnd(monthItems.size, first)
        assertTrue(end > first)
        assertEquals(monthItems[150].id, monthItems.take(end)[first].id)
        // Window is a prefix: order inside is the strict month order.
        assertEquals(monthItems.take(end).map { it.id }, monthItems.subList(0, end).map { it.id })
    }

    @Test
    fun `mese nuovo prima finestra una pagina`() {
        val monthItems = items(1544)
        val first = MonthPaging.firstUndecidedIndex(monthItems, emptySet())
        assertEquals(0, first)
        assertEquals(MonthPaging.PAGE_SIZE, MonthPaging.initialEnd(monthItems.size, first))
        assertEquals(
            monthItems.take(MonthPaging.PAGE_SIZE).map { it.id },
            MonthPaging.page(monthItems, 0, MonthPaging.PAGE_SIZE).map { it.id }
        )
    }

    @Test
    fun `paginazione page confini e prefetch`() {
        val monthItems = items(200)
        assertEquals(60, MonthPaging.page(monthItems, 0, 60).size)
        assertEquals(monthItems[60].id, MonthPaging.page(monthItems, 60, 60).first().id)
        assertEquals(20, MonthPaging.page(monthItems, 180, 60).size)
        assertTrue(MonthPaging.page(monthItems, 200, 60).isEmpty())
        assertTrue(MonthPaging.page(monthItems, 0, 0).isEmpty())
        assertEquals(monthItems[0].id, MonthPaging.page(monthItems, -5, 60).first().id)

        // Focus far from the end: no growth. Within threshold: +1 page.
        assertEquals(60, MonthPaging.expandedEnd(200, 60, focusIndex = 10))
        assertEquals(120, MonthPaging.expandedEnd(200, 60, focusIndex = 45))
        // Jump far ahead: grows until focus has prefetch room, capped.
        assertEquals(200, MonthPaging.expandedEnd(200, 60, focusIndex = 199))
        assertEquals(200, MonthPaging.expandedEnd(200, 200, focusIndex = 199))
        assertEquals(0, MonthPaging.expandedEnd(0, 0, focusIndex = 0))
        assertEquals(-1, MonthPaging.firstUndecidedIndex(monthItems, monthItems.map { it.id }.toSet()))
    }

    @Test
    fun `ordine mese cronologico stretto con fallback dateModified`() {
        val late = item("/dcim/late.jpg", "2026-12-20T12:00:00Z")
        val earlyNoAdded = item("/dcim/early.jpg", "2026-12-02T12:00:00Z", dateAddedZero = true)
        val mid = item("/dcim/mid.jpg", "2026-12-10T12:00:00Z")
        val session = MonthSessions.group(listOf(late, mid, earlyNoAdded), zone = UTC).single()
        assertEquals(
            listOf("/dcim/early.jpg", "/dcim/mid.jpg", "/dcim/late.jpg"),
            session.items.map { it.id }
        )
    }

    // ---- Pending codec ----

    @Test
    fun `pending round trip con path ostili`() {
        val hostile = listOf(
            "/storage/emulated/0/DCIM/a,b|c:d.jpg",
            "/storage/emulated/0/WhatsApp/Media/ foto (1) \n newline.jpg",
            "/storage/emulated/0/Pictures/ünïcödé-📷.jpg",
            " /leading and trailing/space.jpg ",
            "/a/1:2:3;-1:fake-length.jpg"
        )
        for (path in hostile) {
            val record = MonthPendingRecord(
                itemId = path,
                action = MonthPendingAction.MOVE,
                targetFolderPath = "/dest,|:\n/ünïcödé",
                decidedAtMillis = 1_767_000_000_000L
            )
            assertEquals(record, MonthPendingCodec.decode(MonthPendingCodec.encode(record)))
        }
    }

    @Test
    fun `pending screenshot conserva timestamp micros e ordine`() {
        val shot = MonthPendingRecord(
            "/dcim/v.mp4", MonthPendingAction.SCREENSHOT_DELETE,
            screenshotTimestampMicros = 12_345_678L, decidedAtMillis = 42L
        )
        assertEquals(shot, MonthPendingCodec.decode(MonthPendingCodec.encode(shot)))
        val keep = MonthPendingRecord("/dcim/a.jpg", MonthPendingAction.KEEP, decidedAtMillis = 7L)
        assertEquals(keep, MonthPendingCodec.decode(MonthPendingCodec.encode(keep)))
    }

    @Test
    fun `pending decode rifiuta input corrotto`() {
        assertNull(MonthPendingCodec.decode(""))
        assertNull(MonthPendingCodec.decode("garbage"))
        assertNull(MonthPendingCodec.decode("2" + MonthPendingCodec.encode(
            MonthPendingRecord("/a.jpg", MonthPendingAction.KEEP)).drop(1)))
        val encoded = MonthPendingCodec.encode(
            MonthPendingRecord("/dcim/a.jpg", MonthPendingAction.DELETE, decidedAtMillis = 1L)
        )
        assertNull(MonthPendingCodec.decode(encoded.dropLast(3))) // truncated
        assertNull(MonthPendingCodec.decode(encoded + "extra")) // trailing junk
        assertNull(MonthPendingCodec.decode(encoded.replace("DELETE", "EXPLODE")))
        // MOVE without target is not a shape the swiper can produce.
        val moveNoTarget = MonthPendingCodec.encode(
            MonthPendingRecord("/dcim/a.jpg", MonthPendingAction.MOVE)
        )
        assertNull(MonthPendingCodec.decode(moveNoTarget))
    }

    @Test
    fun `pending map round trip mesi e record ostili`() {
        val dec = setOf(
            MonthPendingCodec.encode(MonthPendingRecord("/a,b|c.jpg", MonthPendingAction.KEEP, decidedAtMillis = 1L)),
            MonthPendingCodec.encode(MonthPendingRecord("/d\ne.jpg", MonthPendingAction.DELETE, decidedAtMillis = 2L))
        )
        val nov = setOf(
            MonthPendingCodec.encode(MonthPendingRecord("/x.jpg", MonthPendingAction.MOVE, "/dest|y", decidedAtMillis = 3L))
        )
        val map = mapOf("2026-12" to dec, "2026-11" to nov)
        assertEquals(map, MonthPendingCodec.decodeMap(MonthPendingCodec.encodeMap(map)))
        assertEquals(emptyMap<String, Set<String>>(), MonthPendingCodec.decodeMap(""))
        assertEquals(emptyMap<String, Set<String>>(), MonthPendingCodec.decodeMap("corrupt;;;"))
        assertEquals("2026-12", MonthPendingCodec.monthKey(DEC_2026))
        assertEquals("2027-01", MonthPendingCodec.monthKey(YearMonth.of(2027, 1)))
    }

    @Test
    fun `restore pending filtra id fuori mese e deduplica per azione`() {
        val records = listOf(
            MonthPendingRecord("/dcim/b.jpg", MonthPendingAction.KEEP, decidedAtMillis = 20L),
            MonthPendingRecord("/dcim/a.jpg", MonthPendingAction.SCREENSHOT, screenshotTimestampMicros = 5L, decidedAtMillis = 10L),
            // Same item, second action: legitimate (screenshot + keep).
            MonthPendingRecord("/dcim/a.jpg", MonthPendingAction.KEEP, decidedAtMillis = 11L),
            // Duplicate action for same item: the most recent wins (N9).
            MonthPendingRecord("/dcim/a.jpg", MonthPendingAction.KEEP, decidedAtMillis = 12L),
            // No longer in the month: dropped, never restored.
            MonthPendingRecord("/dcim/gone.jpg", MonthPendingAction.DELETE, decidedAtMillis = 13L)
        )
        val restored = MonthPendingCodec.filterToMonth(
            records, setOf("/dcim/a.jpg", "/dcim/b.jpg")
        )
        assertEquals(
            listOf(
                "/dcim/a.jpg" to MonthPendingAction.SCREENSHOT,
                "/dcim/a.jpg" to MonthPendingAction.KEEP,
                "/dcim/b.jpg" to MonthPendingAction.KEEP
            ),
            restored.map { it.itemId to it.action }
        )
        // The surviving KEEP is the newer duplicate (12), not the older (11).
        assertEquals(12L, restored[1].decidedAtMillis)
    }

    @Test
    fun `restore pending duplicati move tiene target piu recente`() {
        val records = listOf(
            MonthPendingRecord("/dcim/a.jpg", MonthPendingAction.MOVE, "/vecchia", decidedAtMillis = 10L),
            MonthPendingRecord("/dcim/a.jpg", MonthPendingAction.MOVE, "/nuova", decidedAtMillis = 30L),
            MonthPendingRecord("/dcim/a.jpg", MonthPendingAction.MOVE, "/media", decidedAtMillis = 20L)
        )
        val restored = MonthPendingCodec.filterToMonth(records, setOf("/dcim/a.jpg"))
        assertEquals(1, restored.size)
        assertEquals("/nuova", restored.single().targetFolderPath)
    }

    // ---- R1: scoped merge (filtro immagini/video) ----

    @Test
    fun `merge pending con scope preserva decisioni fuori scope`() {
        val videoPending = MonthPendingCodec.encode(
            MonthPendingRecord("/dcim/v.mp4", MonthPendingAction.DELETE, decidedAtMillis = 1L)
        )
        val imagePendingOld = MonthPendingCodec.encode(
            MonthPendingRecord("/dcim/a.jpg", MonthPendingAction.KEEP, decidedAtMillis = 2L)
        )
        val imagePendingNew = MonthPendingCodec.encode(
            MonthPendingRecord("/dcim/b.jpg", MonthPendingAction.DELETE, decidedAtMillis = 3L)
        )
        val existing = setOf(videoPending, imagePendingOld)
        val imageScope = setOf("/dcim/a.jpg", "/dcim/b.jpg")

        // Persist from an images-only session replaces only image
        // records: the video decision survives, the old image one goes.
        assertEquals(
            setOf(videoPending, imagePendingNew),
            MonthPendingCodec.mergeScoped(existing, imageScope, setOf(imagePendingNew))
        )
        // Scoped clear (apply/reset/redo of the filtered session):
        // only in-scope records are removed.
        assertEquals(
            setOf(videoPending),
            MonthPendingCodec.mergeScoped(existing, imageScope, emptySet())
        )
        // A replacement record outside the scope is dropped, never
        // written over the preserved one.
        assertEquals(
            setOf(videoPending, imagePendingNew),
            MonthPendingCodec.mergeScoped(
                existing, imageScope, setOf(imagePendingNew, videoPending)
            )
        )
        // Undecodable saved records are preserved (never restorable,
        // but not ours to delete) and empty scope preserves everything.
        val corrupt = "garbage-record"
        assertEquals(
            setOf(videoPending, corrupt),
            MonthPendingCodec.mergeScoped(setOf(videoPending, corrupt), imageScope, emptySet())
        )
        assertEquals(
            existing,
            MonthPendingCodec.mergeScoped(existing, emptySet(), emptySet())
        )
    }

    // ---- R2: codec overflow ----

    @Test
    fun `pending decode lunghezza enorme non va in overflow`() {
        // pos + 2147483647 would overflow Int and crash substring.
        assertNull(MonthPendingCodec.decode("12147483647:/dcim/a.jpg"))
        assertNull(MonthPendingCodec.decode("1" + "2147483647:x"))
        assertNull(MonthPendingCodec.decode("1" + "99999999999999999999:x"))
        // Same corruption inside the month map encoding.
        assertEquals(
            emptyMap<String, Set<String>>(),
            MonthPendingCodec.decodeMap("2147483647:2026-12")
        )
        assertEquals(
            emptyMap<String, Set<String>>(),
            MonthPendingCodec.decodeMap("7:2026-122147483647;")
        )
        assertEquals(
            emptyMap<String, Set<String>>(),
            MonthPendingCodec.decodeMap("7:2026-121;2147483647:x")
        )
    }

    // ---- R4: wrap-around prossimo non deciso ----

    @Test
    fun `prossimo non deciso fa wrap around prima di completare`() {
        val monthItems = items(10)
        // Jumped near the end and decided to the end: items 2 and 5
        // were never decided, so completion must wrap to index 2.
        val decided = monthItems.map { it.id }.toSet() -
            setOf(monthItems[2].id, monthItems[5].id)
        assertEquals(
            2,
            MonthPaging.nextUndecidedIndex(monthItems, decided, afterIndex = 9)
        )
        // Forward search still wins when an undecided item follows.
        assertEquals(
            5,
            MonthPaging.nextUndecidedIndex(monthItems, decided, afterIndex = 2)
        )
        // All decided: only then is it complete.
        assertEquals(
            -1,
            MonthPaging.nextUndecidedIndex(
                monthItems, monthItems.map { it.id }.toSet(), afterIndex = 9
            )
        )
        // Folder-style list, current at the end, one early undecided.
        assertEquals(
            0,
            MonthPaging.nextUndecidedIndex(
                monthItems, monthItems.drop(1).map { it.id }.toSet(), afterIndex = 9
            )
        )
        // Predicate form agrees with the set form.
        assertEquals(
            2,
            MonthPaging.nextUndecidedIndex(monthItems, afterIndex = 9) { it in decided }
        )
    }

    // ---- S1: mappa pending corrotta, decode parziale + residuo opaco ----

    @Test
    fun `mappa corrotta preserva mesi leggibili e residuo alla scrittura`() {
        val decRecord = MonthPendingCodec.encode(
            MonthPendingRecord("/dcim/a.jpg", MonthPendingAction.KEEP, decidedAtMillis = 1L)
        )
        val novRecord = MonthPendingCodec.encode(
            MonthPendingRecord("/dcim/b.jpg", MonthPendingAction.DELETE, decidedAtMillis = 2L)
        )
        // Valid December, then a truncated January entry (count says 2
        // records, only a fragment follows): the old all-or-nothing
        // decode returned empty and the next save erased December too.
        val corruptTail = "7:2027-012;" + "99:/dcim/troncato"
        val stored = MonthPendingCodec.encodeMap(mapOf("2026-12" to setOf(decRecord))) +
            corruptTail

        val partial = MonthPendingCodec.decodeMapPartial(stored)
        assertEquals(mapOf("2026-12" to setOf(decRecord)), partial.months)
        assertEquals(corruptTail, partial.opaqueRemainder)

        // Saving another month preserves December AND the opaque tail.
        val afterSave = MonthPendingCodec.mergeIntoEncodedMap(
            stored, "2026-11", setOf(novRecord)
        )
        val reparsed = MonthPendingCodec.decodeMapPartial(afterSave)
        assertEquals(
            mapOf("2026-12" to setOf(decRecord), "2026-11" to setOf(novRecord)),
            reparsed.months
        )
        assertEquals(corruptTail, reparsed.opaqueRemainder)

        // Even clearing every readable month keeps the remainder: only
        // a global reset (removing the whole value) may drop it.
        val afterClear = MonthPendingCodec.mergeIntoEncodedMap(
            afterSave, "2026-12", emptySet()
        )
        val afterClear2 = MonthPendingCodec.mergeIntoEncodedMap(
            afterClear, "2026-11", emptySet()
        )
        assertEquals(corruptTail, afterClear2)

        // Fully corrupt value: nothing readable, everything preserved.
        val garbage = MonthPendingCodec.mergeIntoEncodedMap(
            "corrupt;;;", "2026-11", setOf(novRecord)
        )
        val garbageParsed = MonthPendingCodec.decodeMapPartial(garbage)
        assertEquals(mapOf("2026-11" to setOf(novRecord)), garbageParsed.months)
        assertEquals("corrupt;;;", garbageParsed.opaqueRemainder)
    }

    @Test
    fun `pending salvati col vecchio grouping migrano al mese di scatto`() {
        val moved = MonthPendingCodec.encode(
            MonthPendingRecord("/dcim/a.jpg", MonthPendingAction.DELETE, decidedAtMillis = 1L)
        )
        val absent = MonthPendingCodec.encode(
            MonthPendingRecord("/dcim/gone.jpg", MonthPendingAction.KEEP, decidedAtMillis = 2L)
        )
        val corruptTail = "7:2027-012;99:/dcim/troncato"
        val stored = MonthPendingCodec.encodeMap(
            mapOf("2026-12" to setOf(moved, absent))
        ) + corruptTail

        val reconciled = MonthPendingCodec.reconcileEncodedMap(
            stored,
            mapOf("/dcim/a.jpg" to "2026-09")
        )
        val parsed = MonthPendingCodec.decodeMapPartial(reconciled)
        // a.jpg segue il suo mese di scatto; gone.jpg (assente dalla
        // libreria) e la coda corrotta restano preservati.
        assertEquals(
            mapOf(
                "2026-09" to setOf(moved),
                "2026-12" to setOf(absent)
            ),
            parsed.months
        )
        assertEquals(corruptTail, parsed.opaqueRemainder)

        // Nessuno spostamento: stringa identica, nessuna riscrittura.
        assertEquals(
            stored,
            MonthPendingCodec.reconcileEncodedMap(
                stored, mapOf("/dcim/a.jpg" to "2026-12")
            )
        )
    }

    @Test
    fun `clear scoped rimuove copie stale sotto altre chiavi mese`() {
        val stale = MonthPendingCodec.encode(
            MonthPendingRecord("/dcim/a.jpg", MonthPendingAction.DELETE, decidedAtMillis = 1L)
        )
        val other = MonthPendingCodec.encode(
            MonthPendingRecord("/dcim/b.jpg", MonthPendingAction.KEEP, decidedAtMillis = 2L)
        )
        val stored = MonthPendingCodec.encodeMap(
            mapOf(
                "2026-09" to setOf(stale),
                "2026-12" to setOf(stale, other)
            )
        )
        // Apply/discard from the capture month owns a.jpg wherever an
        // older grouping keyed it; b.jpg pending must survive.
        val cleared = MonthPendingCodec.mergeIntoEncodedMap(
            stored, "2026-09", emptySet(), scopeItemIds = setOf("/dcim/a.jpg")
        )
        assertEquals(
            mapOf("2026-12" to setOf(other)),
            MonthPendingCodec.decodeMap(cleared)
        )
    }

    @Test
    fun `chiavi mese duplicate nella mappa si uniscono senza perdere record`() {
        val first = MonthPendingCodec.encode(
            MonthPendingRecord("/dcim/a.jpg", MonthPendingAction.KEEP, decidedAtMillis = 1L)
        )
        val second = MonthPendingCodec.encode(
            MonthPendingRecord("/dcim/b.jpg", MonthPendingAction.DELETE, decidedAtMillis = 2L)
        )
        val stored = MonthPendingCodec.encodeMap(mapOf("2026-12" to setOf(first))) +
            MonthPendingCodec.encodeMap(mapOf("2026-12" to setOf(second)))
        assertEquals(
            mapOf("2026-12" to setOf(first, second)),
            MonthPendingCodec.decodeMap(stored)
        )
    }

    @Test
    fun `codec rifiuta shape screenshot e tempi impossibili`() {
        // Screenshot without timestamp / negative timestamp.
        assertNull(MonthPendingCodec.decode(MonthPendingCodec.encode(
            MonthPendingRecord("/v.mp4", MonthPendingAction.SCREENSHOT, decidedAtMillis = 1L)
        )))
        assertNull(MonthPendingCodec.decode(MonthPendingCodec.encode(
            MonthPendingRecord(
                "/v.mp4", MonthPendingAction.SCREENSHOT_DELETE,
                screenshotTimestampMicros = -1L, decidedAtMillis = 1L
            )
        )))
        // Timestamp on a non-screenshot action.
        assertNull(MonthPendingCodec.decode(MonthPendingCodec.encode(
            MonthPendingRecord(
                "/a.jpg", MonthPendingAction.KEEP,
                screenshotTimestampMicros = 5L, decidedAtMillis = 1L
            )
        )))
        // Negative decision time.
        assertNull(MonthPendingCodec.decode(MonthPendingCodec.encode(
            MonthPendingRecord("/a.jpg", MonthPendingAction.KEEP, decidedAtMillis = -1L)
        )))
        // Zero values are legitimate.
        val ok = MonthPendingRecord(
            "/v.mp4", MonthPendingAction.SCREENSHOT,
            screenshotTimestampMicros = 0L, decidedAtMillis = 0L
        )
        assertEquals(ok, MonthPendingCodec.decode(MonthPendingCodec.encode(ok)))
    }

    // ---- S2/S3: job e generazione per mese, flag fallimento ----

    @Test
    fun `generazione persist e per mese e reset globale invalida tutti`() {
        val tokenA = MonthPendingPersist.token("2099-01")
        val tokenB = MonthPendingPersist.token("2099-02")
        assertTrue(MonthPendingPersist.isCurrent(tokenA))
        assertTrue(MonthPendingPersist.isCurrent(tokenB))

        // Invalidating one month leaves the other month's flush valid.
        MonthPendingPersist.invalidate("2099-01")
        assertFalse(MonthPendingPersist.isCurrent(tokenA))
        assertTrue(MonthPendingPersist.isCurrent(tokenB))
        assertTrue(MonthPendingPersist.isCurrent(MonthPendingPersist.token("2099-01")))

        // Global reset invalidates every month.
        MonthPendingPersist.invalidateAll()
        assertFalse(MonthPendingPersist.isCurrent(tokenB))
    }

    @Test
    fun `job persist di un mese non cancella quello di un altro mese`() {
        val jobA = MonthPendingPersist.launch("2099-03") { delay(60_000) }
        val jobB = MonthPendingPersist.launch("2099-04") { delay(60_000) }
        try {
            // Coalescing a new write for A cancels only A's job.
            val jobA2 = MonthPendingPersist.launch("2099-03") { delay(60_000) }
            assertTrue(jobA.isCancelled)
            assertTrue(jobA2.isActive)
            assertTrue(jobB.isActive)

            // Invalidating A (redo/clear) still leaves B running.
            MonthPendingPersist.invalidate("2099-03")
            assertTrue(jobA2.isCancelled)
            assertTrue(jobB.isActive)
        } finally {
            MonthPendingPersist.invalidateAll()
        }
        assertTrue(jobB.isCancelled)
    }

    @Test
    fun `flag fallimento persist si azzera al successo`() {
        MonthPendingPersist.markPersistSucceeded()
        assertFalse(MonthPendingPersist.persistFailed.value)
        MonthPendingPersist.markPersistFailed()
        assertTrue(MonthPendingPersist.persistFailed.value)
        MonthPendingPersist.markPersistSucceeded()
        assertFalse(MonthPendingPersist.persistFailed.value)
    }

    @Test
    fun `flag fallimento persist e per mese RR3`() {
        try {
            MonthPendingPersist.markPersistSucceeded()
            // Month A fails; a successful write of month B must not
            // hide A's failure (the old global flag did exactly that).
            MonthPendingPersist.markPersistFailed("2099-01")
            MonthPendingPersist.markPersistSucceeded("2099-02")
            assertTrue(MonthPendingPersist.persistFailed.value)
            assertEquals(
                setOf("2099-01"),
                MonthPendingPersist.persistFailedMonths.value
            )
            assertTrue(MonthPendingPersist.isPersistFailed("2099-01"))
            assertFalse(MonthPendingPersist.isPersistFailed("2099-02"))
            // Home (no month context) still sees it.
            assertTrue(MonthPendingPersist.isPersistFailed(null))
            // Only A's own successful write clears A.
            MonthPendingPersist.markPersistSucceeded("2099-01")
            assertFalse(MonthPendingPersist.persistFailed.value)
            assertFalse(MonthPendingPersist.isPersistFailed(null))

            // A failed global reset is not cleared by one month's
            // write; it counts for every month until a reset succeeds.
            MonthPendingPersist.markPersistFailed()
            MonthPendingPersist.markPersistSucceeded("2099-01")
            assertTrue(MonthPendingPersist.isPersistFailed("2099-01"))
            assertTrue(MonthPendingPersist.isPersistFailed("2099-02"))
            MonthPendingPersist.markPersistSucceeded()
            assertFalse(MonthPendingPersist.persistFailed.value)
        } finally {
            MonthPendingPersist.markPersistSucceeded()
        }
    }

    @Test
    fun `epoch reset globale sale solo con invalidateAll RR1`() {
        val before = MonthPendingPersist.resetEpoch.value
        // Per-month invalidation (redo/clear) is not a global reset:
        // a live swiper must keep its session state.
        MonthPendingPersist.invalidate("2099-01")
        assertEquals(before, MonthPendingPersist.resetEpoch.value)
        MonthPendingPersist.invalidateAll()
        assertEquals(before + 1, MonthPendingPersist.resetEpoch.value)
    }

    // ---- RR2: missing registry ----

    @Test
    fun `validateMissing marca solo il gap e smarca chi esiste RR2`() {
        val existsCalls = mutableListOf<String>()
        val onDisk = setOf("/dcim/present.jpg", "/dcim/back.jpg")
        val validation = MonthSessionStore.validateMissing(
            candidateIds = listOf(
                "/dcim/ghost.jpg",       // gap, absent -> mark
                "/dcim/applied.jpg",     // applied away, absent -> never mark
                "/dcim/decided.jpg",     // decided, absent -> not gap, no mark
                "/dcim/present.jpg",     // exists -> present
                "/dcim/back.jpg",        // was missing, exists again -> unmark
                "/dcim/ghost.jpg"        // duplicate: checked once
            ),
            gapCandidateIds = setOf("/dcim/ghost.jpg"),
            exists = { id -> existsCalls += id; id in onDisk }
        )
        assertEquals(listOf("/dcim/ghost.jpg"), validation.missingIds)
        assertEquals(
            listOf("/dcim/present.jpg", "/dcim/back.jpg"),
            validation.presentIds
        )
        assertEquals(existsCalls.distinct(), existsCalls)
    }

    @Test
    fun `unmarkMissing fa ricomparire il file in hand-off RR2`() {
        val back = item("/dcim/back.jpg", "2026-12-01T12:00:00Z")
        val ghost = item("/dcim/ghost.jpg", "2026-12-02T12:00:00Z")
        MonthSessionStore.markMissing(listOf(back.id, ghost.id))
        MonthSessionStore.set(listOf(back, ghost), YearMonth.of(2026, 12))
        assertTrue(MonthSessionStore.snapshot!!.items.isEmpty())

        // SD remounted / file restored: rescan validation un-marks it
        // and the next hand-off includes it again in this process.
        MonthSessionStore.unmarkMissing(listOf(back.id))
        assertEquals(setOf(ghost.id), MonthSessionStore.missingItemIds.value)
        MonthSessionStore.set(listOf(back, ghost), YearMonth.of(2026, 12))
        assertEquals(
            listOf(back.id),
            MonthSessionStore.snapshot!!.items.map { it.id }
        )
    }

    // ---- helpers ----

    private fun items(count: Int): List<MediaItem> =
        (0 until count).map { i ->
            // One item per hour from 2026-12-01, zero-padded ids keep
            // chronological and lexicographic order aligned.
            val millis = Instant.parse("2026-12-01T00:00:00Z").toEpochMilli() + i * 3_600_000L
            item("/dcim/%04d.jpg".format(i), millis)
        }

    private fun item(id: String, isoInstant: String, dateAddedZero: Boolean = false): MediaItem =
        item(id, Instant.parse(isoInstant).toEpochMilli(), dateAddedZero)

    private fun item(id: String, millis: Long, dateAddedZero: Boolean = false): MediaItem {
        val media = UNSAFE.allocateInstance(MediaItem::class.java) as MediaItem
        setField(media, "id", id)
        setField(media, "uri", null)
        setField(media, "displayName", id.substringAfterLast("/"))
        setField(media, "mimeType", "image/jpeg")
        setField(media, "dateAdded", if (dateAddedZero) 0L else millis)
        setField(media, "dateModified", millis)
        setField(media, "size", 1_000L)
        setField(media, "bucketId", id.substringBeforeLast("/", ""))
        setField(media, "bucketName", "test")
        setField(media, "isVideo", false)
        setField(media, "width", 100)
        setField(media, "height", 100)
        return media
    }

    private fun setField(target: Any, name: String, value: Any?) {
        val field = target.javaClass.getDeclaredField(name)
        field.isAccessible = true
        field.set(target, value)
    }

    private companion object {
        val UTC: ZoneId = ZoneId.of("UTC")
        val DEC_2026: YearMonth = YearMonth.of(2026, 12)
        val UNSAFE: Unsafe = Unsafe::class.java.getDeclaredField("theUnsafe").run {
            isAccessible = true
            get(null) as Unsafe
        }
    }
}
