/*
 * CleanSweep
 * Copyright (c) 2025 LoopOtto
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or any later version.
 */

package com.cleansweep.p0

import com.cleansweep.data.model.MediaItem
import com.cleansweep.domain.session.MediaTypeFilter
import com.cleansweep.domain.session.MonthSessionStore
import com.cleansweep.domain.session.MonthPendingCodec
import com.cleansweep.domain.session.MonthSessions
import com.cleansweep.domain.session.MonthSort
import com.cleansweep.domain.session.MonthStatus
import com.cleansweep.ui.screens.session.monthSessionMatchesSearch
import com.cleansweep.ui.screens.session.monthYearFormatter
import com.cleansweep.ui.screens.session.normalizeForMonthSearch
import com.cleansweep.ui.screens.swiper.PendingChange
import com.cleansweep.ui.screens.swiper.SwiperAction
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import sun.misc.Unsafe
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId

/**
 * Redesign Sponge: sessioni per mese, token hand-off mese->swiper e gating
 * della cancellazione definitiva nella review.
 *
 * Seam e limiti onesti:
 * - [MonthSessions.group] e [MonthSessionStore] sono puri e testati diretti.
 * - [MediaItem] richiede android.net.Uri, non costruibile su JVM senza
 *   Robolectric (non dichiarato): i fake sono allocati con Unsafe e campi
 *   impostati via reflection, uri=null. group/store leggono solo id, date
 *   e isVideo, mai uri. Se MediaItem cambia campi, questo helper va aggiornato.
 * - Il gating permanente (permanentEligibleChanges/selectedDeleteChanges in
 *   SummarySheet.kt) e' logica pura ma private: testato via reflection sul
 *   file-class. Fragile a rinomina: se rompe, esporre il seam invece di
 *   cancellare il test, perche' protegge "originali screenshot sempre nel
 *   cestino anche in modalita' definitiva".
 */
class MonthSessionsRedesignTest {

    @After
    fun tearDown() {
        MonthSessionStore.clear()
        MonthSessionStore.clearMissingItems()
    }

    // ---- MonthSessions.group: ordinamento ----

    @Test
    fun `mesi ordinati dal piu recente e dal piu vecchio`() {
        val items = listOf(
            item("/dcim/a.jpg", "2026-10-05T12:00:00Z"),
            item("/dcim/b.jpg", "2026-12-01T12:00:00Z"),
            item("/dcim/c.jpg", "2026-11-20T12:00:00Z")
        )
        val newest = MonthSessions.group(items, sort = MonthSort.NEWEST_FIRST, zone = UTC)
        assertEquals(
            listOf(YearMonth.of(2026, 12), YearMonth.of(2026, 11), YearMonth.of(2026, 10)),
            newest.map { it.month }
        )
        val oldest = MonthSessions.group(items, sort = MonthSort.OLDEST_FIRST, zone = UTC)
        assertEquals(newest.map { it.month }.reversed(), oldest.map { it.month })
    }

    @Test
    fun `item dentro il mese in ordine cronologico con tie-break su id`() {
        val items = listOf(
            item("/dcim/z.jpg", "2026-12-10T12:00:00Z"),
            item("/dcim/b.jpg", "2026-12-01T12:00:00Z"),
            item("/dcim/a.jpg", "2026-12-01T12:00:00Z")
        )
        val session = MonthSessions.group(items, zone = UTC).single()
        assertEquals(listOf("/dcim/a.jpg", "/dcim/b.jpg", "/dcim/z.jpg"), session.items.map { it.id })
    }

    @Test
    fun `dateAdded zero ricade su dateModified e fuso decide il mese`() {
        // 2026-11-30 23:30 UTC = 2026-12-01 00:30 a Roma.
        val fallback = item("/dcim/x.jpg", "2026-11-30T23:30:00Z", dateAddedZero = true)
        assertEquals(
            YearMonth.of(2026, 11),
            MonthSessions.group(listOf(fallback), zone = UTC).single().month
        )
        assertEquals(
            YearMonth.of(2026, 12),
            MonthSessions.group(listOf(fallback), zone = ZoneId.of("Europe/Rome")).single().month
        )
    }

    @Test
    fun `data di scatto vince su modifica e aggiunta`() {
        // Originale scattato a settembre, modificato a novembre e
        // aggiunto/indiciato a dicembre: resta nel periodo di scatto,
        // cosi originale e copia modificata sono confrontabili.
        val edited = item(
            "/dcim/edited.jpg", "2026-12-10T12:00:00Z",
            dateTakenMillis = Instant.parse("2026-09-15T12:00:00Z").toEpochMilli(),
            dateModifiedMillis = Instant.parse("2026-11-20T12:00:00Z").toEpochMilli()
        )
        val session = MonthSessions.group(
            listOf(edited), zone = UTC,
            nowMillis = Instant.parse("2026-12-29T12:00:00Z").toEpochMilli()
        ).single()
        assertEquals(YearMonth.of(2026, 9), session.month)
    }

    @Test
    fun `fallback creazione modifica poi aggiunta`() {
        val now = Instant.parse("2026-12-29T12:00:00Z").toEpochMilli()
        // Screenshot/download senza DATE_TAKEN: vale la modifica.
        val screenshot = item(
            "/screenshots/a.png", "2026-12-10T12:00:00Z",
            dateModifiedMillis = Instant.parse("2026-10-03T12:00:00Z").toEpochMilli()
        )
        assertEquals(
            YearMonth.of(2026, 10),
            MonthSessions.group(listOf(screenshot), zone = UTC, nowMillis = now)
                .single().month
        )
        // DATE_TAKEN sentinella epoch e DATE_MODIFIED assurda: aggiunta.
        val download = item(
            "/download/b.jpg", "2026-11-05T12:00:00Z",
            dateTakenMillis = 1_000L,
            dateModifiedMillis = Long.MAX_VALUE
        )
        assertEquals(
            YearMonth.of(2026, 11),
            MonthSessions.group(listOf(download), zone = UTC, nowMillis = now)
                .single().month
        )
    }

    @Test
    fun `date taken assurde ricadono senza mesi nonsense`() {
        val now = Instant.parse("2026-12-29T12:00:00Z").toEpochMilli()
        for (absurd in listOf(-5L, 0L, 1_000L, Long.MAX_VALUE,
            Instant.parse("9999-01-01T00:00:00Z").toEpochMilli())) {
            val media = item(
                "/dcim/x.jpg", "2026-10-10T12:00:00Z",
                dateTakenMillis = absurd
            )
            assertEquals(
                "dateTaken=$absurd",
                YearMonth.of(2026, 10),
                MonthSessions.group(listOf(media), zone = UTC, nowMillis = now)
                    .single().month
            )
        }
    }

    @Test
    fun `date taken in secondi non raggruppa in gennaio 1970`() {
        val now = Instant.parse("2026-12-29T12:00:00Z").toEpochMilli()
        // Provider unit confusion: 2023-11-14 in seconds, read as
        // milliseconds it would be 1970-01-20 and win over fallback.
        val secondsLike = item(
            "/dcim/seconds.jpg", "2026-10-10T12:00:00Z",
            dateTakenMillis = 1_700_000_000L
        )
        assertEquals(
            YearMonth.of(2026, 10),
            MonthSessions.group(listOf(secondsLike), zone = UTC, nowMillis = now)
                .single().month
        )
        // Genuine pre-1970 capture (scanned film) stays valid.
        val scanned = item(
            "/dcim/scanned.jpg", "2026-10-10T12:00:00Z",
            dateTakenMillis = Instant.parse("1965-06-15T12:00:00Z").toEpochMilli()
        )
        assertEquals(
            YearMonth.of(1965, 6),
            MonthSessions.group(listOf(scanned), zone = UTC, nowMillis = now)
                .single().month
        )
    }

    @Test
    fun `originale prima della copia modificata a parita di scatto`() {
        val taken = Instant.parse("2026-09-15T12:00:00Z").toEpochMilli()
        // Id alfabetico inverso: deve vincere dateModified, non l'id.
        val original = item(
            "/dcim/z-original.jpg", "2026-09-15T12:00:00Z",
            dateTakenMillis = taken,
            dateModifiedMillis = Instant.parse("2026-09-15T12:01:00Z").toEpochMilli()
        )
        val edited = item(
            "/dcim/a-edited.jpg", "2026-11-20T12:00:00Z",
            dateTakenMillis = taken,
            dateModifiedMillis = Instant.parse("2026-11-20T12:00:00Z").toEpochMilli()
        )
        val session = MonthSessions.group(
            listOf(edited, original), zone = UTC,
            nowMillis = Instant.parse("2026-12-29T12:00:00Z").toEpochMilli()
        ).single()
        assertEquals(YearMonth.of(2026, 9), session.month)
        assertEquals(
            listOf("/dcim/z-original.jpg", "/dcim/a-edited.jpg"),
            session.items.map { it.id }
        )
    }

    @Test
    fun `senza data affidabile solo casi estremi e sempre ultimo`() {
        val now = Instant.parse("2026-12-29T12:00:00Z").toEpochMilli()
        val dated = item("/dcim/dec.jpg", "2026-12-10T12:00:00Z")
        // Screenshot senza EXIF ma con modifica sensata: resta nel mese.
        val screenshot = item(
            "/screenshots/shot.png", "2026-11-10T12:00:00Z",
            dateTakenMillis = 0L
        )
        val unknownB = item(
            "/dcim/b-unknown.jpg", "2026-12-10T12:00:00Z",
            dateTakenMillis = Long.MAX_VALUE,
            dateModifiedMillis = -1L,
            dateAddedMillis = 1_000L
        )
        val unknownA = item(
            "/dcim/a-unknown.jpg", "2026-12-10T12:00:00Z",
            dateTakenMillis = 0L,
            dateModifiedMillis = 0L,
            dateAddedMillis = 0L
        )
        val items = listOf(unknownB, dated, unknownA, screenshot)
        for (sort in MonthSort.entries) {
            val sessions = MonthSessions.group(
                items, sort = sort, zone = UTC, nowMillis = now,
                reviewedIds = setOf(unknownA.id),
                pendingIds = setOf(unknownB.id)
            )
            assertEquals(3, sessions.size)
            val unknown = sessions.last()
            assertTrue(unknown.isUnknownDate)
            assertNull(unknown.month)
            assertEquals(MonthPendingCodec.UNKNOWN_DATE_KEY, unknown.pendingKey)
            // Stable bucket order: best raw fallback first (b has a raw
            // added value, a has none), then id.
            assertEquals(
                listOf("/dcim/b-unknown.jpg", "/dcim/a-unknown.jpg"),
                unknown.items.map { it.id }
            )
            assertEquals(1, unknown.reviewedCount)
            assertEquals(1, unknown.pendingCount)
            assertEquals(2, unknown.decidedCount)
        }
        // Assente quando vuoto.
        assertTrue(
            MonthSessions.group(listOf(dated, screenshot), zone = UTC, nowMillis = now)
                .none { it.isUnknownDate }
        )
    }

    @Test
    fun `unknown ultimo anche in deriveView e filtro tipo`() {
        val now = Instant.parse("2026-12-29T12:00:00Z").toEpochMilli()
        val items = listOf(
            item("/dcim/dec.jpg", "2026-12-10T12:00:00Z"),
            item("/dcim/nov.jpg", "2026-11-10T12:00:00Z"),
            item(
                "/dcim/unknown.jpg", "2026-12-10T12:00:00Z",
                dateModifiedMillis = 0L, dateAddedMillis = 0L
            ),
            item(
                "/dcim/unknown.mp4", "2026-12-10T12:00:00Z", isVideo = true,
                dateModifiedMillis = 0L, dateAddedMillis = 0L
            )
        )
        val base = MonthSessions.group(items, zone = UTC, nowMillis = now)
        val oldestImages = MonthSessions.deriveView(
            base, MediaTypeFilter.IMAGES, MonthSort.OLDEST_FIRST,
            reviewedIds = emptySet(), pendingIds = setOf("/dcim/unknown.jpg")
        )
        assertEquals(
            listOf(YearMonth.of(2026, 11), YearMonth.of(2026, 12), null),
            oldestImages.map { it.month }
        )
        assertEquals(listOf("/dcim/unknown.jpg"), oldestImages.last().items.map { it.id })
        assertEquals(1, oldestImages.last().pendingCount)
        val videos = MonthSessions.deriveView(
            base, MediaTypeFilter.VIDEOS, MonthSort.NEWEST_FIRST,
            reviewedIds = emptySet(), pendingIds = emptySet()
        )
        assertEquals(1, videos.size)
        assertTrue(videos.single().isUnknownDate)
    }

    @Test
    fun `ricerca trova bucket senza data e non mesi reali`() {
        val now = Instant.parse("2026-12-29T12:00:00Z").toEpochMilli()
        val sessions = MonthSessions.group(
            listOf(
                item("/dcim/dec.jpg", "2026-12-10T12:00:00Z"),
                item(
                    "/dcim/unknown.jpg", "2026-12-10T12:00:00Z",
                    dateModifiedMillis = 0L, dateAddedMillis = 0L
                )
            ),
            zone = UTC, nowMillis = now
        )
        val formatter = monthYearFormatter(java.util.Locale.ITALIAN)
        for (query in listOf("senza data", "unknown", "sans date", "affidabile")) {
            val matches = sessions.filter {
                monthSessionMatchesSearch(
                    it, normalizeForMonthSearch(query), formatter,
                    "Senza data affidabile"
                )
            }
            assertEquals(query, 1, matches.size)
            assertTrue(matches.single().isUnknownDate)
        }
        val december = sessions.filter {
            monthSessionMatchesSearch(
                it, normalizeForMonthSearch("dicembre"), formatter,
                "Senza data affidabile"
            )
        }
        assertEquals(listOf(YearMonth.of(2026, 12)), december.map { it.month })
    }

    @Test
    fun `hand off unknown conserva flag e chiave pending distinta`() {
        val unknown = item(
            "/dcim/unknown.jpg", "2026-12-10T12:00:00Z",
            dateModifiedMillis = 0L, dateAddedMillis = 0L
        )
        val session = MonthSessions.group(
            listOf(unknown), zone = UTC,
            nowMillis = Instant.parse("2026-12-29T12:00:00Z").toEpochMilli()
        ).single()
        MonthSessionStore.set(session)
        val snapshot = MonthSessionStore.snapshot!!
        assertNull(snapshot.month)
        assertTrue(snapshot.isUnknownDate)
        assertEquals(
            MonthPendingCodec.UNKNOWN_DATE_KEY,
            MonthPendingCodec.pendingKey(snapshot.month, snapshot.isUnknownDate)
        )
    }

    // ---- MonthSessions.group: filtro ----

    @Test
    fun `filtro immagini video tutti`() {
        val items = listOf(
            item("/dcim/a.jpg", "2026-12-01T12:00:00Z"),
            item("/dcim/b.mp4", "2026-12-02T12:00:00Z", isVideo = true),
            item("/dcim/c.mp4", "2026-11-02T12:00:00Z", isVideo = true)
        )
        assertEquals(3, MonthSessions.group(items, MediaTypeFilter.ALL, zone = UTC).sumOf { it.totalCount })
        val images = MonthSessions.group(items, MediaTypeFilter.IMAGES, zone = UTC)
        assertEquals(listOf("/dcim/a.jpg"), images.flatMap { it.items }.map { it.id })
        val videos = MonthSessions.group(items, MediaTypeFilter.VIDEOS, zone = UTC)
        assertEquals(2, videos.size)
        assertTrue(videos.flatMap { it.items }.all { it.isVideo })
    }

    @Test
    fun `lista vuota nessuna sessione`() {
        assertTrue(MonthSessions.group(emptyList(), zone = UTC).isEmpty())
    }

    // ---- MonthSessions.group: progresso ----

    @Test
    fun `progresso rivisti rimanenti completato`() {
        val items = (1..4).map { item("/dcim/$it.jpg", "2026-12-0${it}T12:00:00Z") }
        val partial = MonthSessions.group(
            items, reviewedIds = setOf("/dcim/1.jpg", "/dcim/2.jpg", "/altro/9.jpg"), zone = UTC
        ).single()
        assertEquals(4, partial.totalCount)
        assertEquals(2, partial.reviewedCount)
        assertEquals(2, partial.remainingCount)
        assertFalse(partial.status == MonthStatus.COMPLETE)

        val done = MonthSessions.group(
            items, reviewedIds = items.map { it.id }.toSet(), zone = UTC
        ).single()
        assertEquals(0, done.remainingCount)
        assertTrue(done.status == MonthStatus.COMPLETE)
    }

    @Test
    fun `bucketIds cartelle genitore distinte`() {
        val items = listOf(
            item("/dcim/a.jpg", "2026-12-01T12:00:00Z"),
            item("/dcim/b.jpg", "2026-12-02T12:00:00Z"),
            item("/whatsapp/c.jpg", "2026-12-03T12:00:00Z")
        )
        assertEquals(
            listOf("/dcim", "/whatsapp"),
            MonthSessions.group(items, zone = UTC).single().bucketIds
        )
    }

    // ---- MonthSessionStore: token mese -> cartella / A -> B ----

    @Test
    fun `store set token e id ordinati deduplicati`() {
        val a = item("/dcim/a.jpg", "2026-12-01T12:00:00Z")
        val b = item("/dcim/b.jpg", "2026-12-02T12:00:00Z")
        val token = MonthSessionStore.set(listOf(a, b, a))
        assertEquals(token, MonthSessionStore.snapshot?.token)
        assertEquals(listOf("/dcim/a.jpg", "/dcim/b.jpg"), MonthSessionStore.snapshot!!.items.map { it.id })
    }

    @Test
    fun `clear per sessione cartella non eredita hand-off mese`() {
        MonthSessionStore.set(listOf(item("/dcim/a.jpg", "2026-12-01T12:00:00Z")))
        // startFolderSession() chiama clear(): la sessione cartella successiva
        // non deve essere filtrata agli id del mese.
        MonthSessionStore.clear()
        MonthSessionStore.clearMissingItems()
        assertNull(MonthSessionStore.snapshot)
        assertTrue((MonthSessionStore.snapshot?.items ?: emptyList()).isEmpty())
    }

    @Test
    fun `hand-off A poi B token cambia e id sostituiti`() {
        val tokenA = MonthSessionStore.set(listOf(item("/dcim/a.jpg", "2026-12-01T12:00:00Z")))
        val tokenB = MonthSessionStore.set(listOf(item("/dcim/b.jpg", "2026-11-01T12:00:00Z")))
        assertNotEquals(tokenA, tokenB)
        assertEquals(tokenB, MonthSessionStore.snapshot?.token)
        assertEquals(listOf("/dcim/b.jpg"), MonthSessionStore.snapshot!!.items.map { it.id })
        // Un swiper ripristinato con tokenA non corrisponde piu': fail-safe.
        assertNotEquals(tokenA, MonthSessionStore.snapshot?.token)
    }

    @Test
    fun `set stessi item nuovo token ogni hand-off`() {
        val items = listOf(item("/dcim/a.jpg", "2026-12-01T12:00:00Z"))
        assertNotEquals(MonthSessionStore.set(items), MonthSessionStore.set(items))
    }

    // ---- Gating permanentDelete (seam puro private, via reflection) ----

    @Test
    fun `solo delete semplici eleggibili a definitiva`() {
        val del = change("/dcim/del.jpg", SwiperAction::Delete)
        val keep = change("/dcim/keep.jpg") { SwiperAction.Keep(it) }
        val move = change("/dcim/move.jpg") { SwiperAction.Move(it, "/dest") }
        val eligible = permanentEligible(listOf(del, keep, move), listOf(del, keep, move))
        assertEquals(listOf("/dcim/del.jpg"), eligible.map { it.item.id })
    }

    @Test
    fun `originali screenshot mai definitivi anche con delete pendente`() {
        val shot = change("/dcim/shot.mp4") { SwiperAction.Screenshot(it) }
        val shotDel = change("/dcim/shotdel.mp4") { SwiperAction.ScreenshotAndDelete(it) }
        val plain = change("/dcim/plain.jpg", SwiperAction::Delete)
        // toDelete contiene anche le voci delete degli stessi item screenshot:
        // il gating deve escluderle comunque (sempre cestino).
        val toDelete = listOf(
            change("/dcim/shot.mp4", SwiperAction::Delete),
            change("/dcim/shotdel.mp4", SwiperAction::Delete),
            plain
        )
        val eligible = permanentEligible(listOf(shot, shotDel, plain), toDelete)
        assertEquals(listOf("/dcim/plain.jpg"), eligible.map { it.item.id })
    }

    @Test
    fun `eleggibili e selezionati deduplicati per id`() {
        val del = change("/dcim/del.jpg", SwiperAction::Delete)
        val dup = change("/dcim/del.jpg", SwiperAction::Delete)
        assertEquals(1, permanentEligible(listOf(del, dup), listOf(del, dup)).size)
        assertEquals(1, selectedDelete(listOf(del, dup)).size)
    }

    @Test
    fun `nessun delete eleggibile lista vuota definitiva impossibile`() {
        val shotDel = change("/dcim/shotdel.mp4") { SwiperAction.ScreenshotAndDelete(it) }
        assertTrue(permanentEligible(listOf(shotDel), listOf(shotDel)).isEmpty())
        assertTrue(permanentEligible(emptyList(), emptyList()).isEmpty())
    }

    // ---- helper ----

    private fun change(id: String, action: (MediaItem) -> SwiperAction): PendingChange {
        val media = item(id, "2026-12-01T12:00:00Z")
        return PendingChange(media, action(media))
    }

    @Suppress("UNCHECKED_CAST")
    private fun permanentEligible(
        pending: List<PendingChange>,
        toDelete: List<PendingChange>
    ): List<PendingChange> =
        summarySheetFn("permanentEligibleChanges", pending, toDelete) as List<PendingChange>

    @Suppress("UNCHECKED_CAST")
    private fun selectedDelete(toDelete: List<PendingChange>): List<PendingChange> =
        summarySheetFn("selectedDeleteChanges", toDelete) as List<PendingChange>

    private fun summarySheetFn(name: String, vararg args: Any): Any {
        val clazz = Class.forName("com.cleansweep.ui.screens.swiper.SummarySheetKt")
        val method = clazz.declaredMethods.single { it.name == name }
        method.isAccessible = true
        return method.invoke(null, *args)
    }


    // ---- Batch 2: token idempotente, scope, missing, deriveView ----

    @Test
    fun `doppio tap stesso mese non cambia token`() {
        val a = item("/dcim/a.jpg", "2026-12-01T12:00:00Z")
        val b = item("/dcim/b.jpg", "2026-12-02T12:00:00Z")
        val session = MonthSessions.group(listOf(a, b), zone = UTC).single()
        val token1 = MonthSessionStore.set(session)
        val token2 = MonthSessionStore.set(session)
        assertEquals(token1, token2)
        // Item diversi (mese cambiato sotto) = nuovo hand-off.
        val other = MonthSessions.group(listOf(a), zone = UTC).single()
        assertNotEquals(token1, MonthSessionStore.set(other))
    }

    @Test
    fun `redo token fresco e filtro ereditato`() {
        val a = item("/dcim/a.jpg", "2026-12-01T12:00:00Z")
        val session = MonthSessions.group(
            listOf(a), filter = MediaTypeFilter.IMAGES, zone = UTC
        ).single()
        assertEquals(MediaTypeFilter.IMAGES, session.filter)
        val token1 = MonthSessionStore.set(session)
        // Redo: set(items, month) senza filtro dichiarato.
        val token2 = MonthSessionStore.set(listOf(a), YearMonth.of(2026, 12))
        assertNotEquals(token1, token2)
        assertEquals(MediaTypeFilter.IMAGES, MonthSessionStore.snapshot!!.filter)
    }

    @Test
    fun `missing validati esclusi da hand-off e redo`() {
        val ghost = item("/dcim/ghost.jpg", "2026-12-01T12:00:00Z")
        val real = item("/dcim/real.jpg", "2026-12-02T12:00:00Z")
        MonthSessionStore.markMissing(listOf(ghost.id))
        MonthSessionStore.set(listOf(ghost, real), YearMonth.of(2026, 12))
        assertEquals(
            listOf(real.id),
            MonthSessionStore.snapshot!!.items.map { it.id }
        )
    }

    @Test
    fun `deriveView filtro sort e conteggi senza regroup`() {
        val imgDec = item("/dcim/a.jpg", "2026-12-01T12:00:00Z")
        val vidDec = item("/movies/b.mp4", "2026-12-02T12:00:00Z", isVideo = true)
        val vidNov = item("/movies/c.mp4", "2026-11-02T12:00:00Z", isVideo = true)
        val base = MonthSessions.group(listOf(imgDec, vidDec, vidNov), zone = UTC)
        assertEquals(listOf("/dcim", "/movies"), base.first().bucketIds)

        val images = MonthSessions.deriveView(
            base, MediaTypeFilter.IMAGES, MonthSort.NEWEST_FIRST,
            reviewedIds = setOf(imgDec.id), pendingIds = emptySet()
        )
        // Novembre ha solo video: sparisce dalla vista immagini.
        assertEquals(1, images.size)
        assertEquals(MediaTypeFilter.IMAGES, images.single().filter)
        assertEquals(listOf("/dcim"), images.single().bucketIds)
        assertEquals(MonthStatus.COMPLETE, images.single().status)

        val oldest = MonthSessions.deriveView(
            base, MediaTypeFilter.ALL, MonthSort.OLDEST_FIRST,
            reviewedIds = emptySet(), pendingIds = setOf(vidNov.id)
        )
        assertEquals(
            listOf(YearMonth.of(2026, 11), YearMonth.of(2026, 12)),
            oldest.map { it.month }
        )
        assertEquals(1, oldest.first().pendingCount)
        assertEquals(base.first().bucketIds, oldest.last().bucketIds)
    }

    @Test
    fun `ricerca mesi accent-insensitive`() {
        assertEquals("decembre 2026", normalizeForMonthSearch("Décembre 2026"))
        assertEquals("aout", normalizeForMonthSearch("août"))
        assertEquals("citta", normalizeForMonthSearch("Città"))
        assertEquals("oeuvre", normalizeForMonthSearch("œuvre"))
    }

    private fun item(
        id: String,
        isoInstant: String,
        isVideo: Boolean = false,
        dateAddedZero: Boolean = false,
        dateTakenMillis: Long = 0L,
        dateModifiedMillis: Long? = null,
        dateAddedMillis: Long? = null
    ): MediaItem {
        val millis = Instant.parse(isoInstant).toEpochMilli()
        val media = UNSAFE.allocateInstance(MediaItem::class.java) as MediaItem
        setField(media, "id", id)
        setField(media, "uri", null)
        setField(media, "displayName", id.substringAfterLast("/"))
        setField(media, "mimeType", if (isVideo) "video/mp4" else "image/jpeg")
        setField(
            media, "dateAdded",
            if (dateAddedZero) 0L else dateAddedMillis ?: millis
        )
        setField(media, "dateModified", dateModifiedMillis ?: millis)
        setField(media, "dateTaken", dateTakenMillis)
        setField(media, "size", 1_000L)
        setField(media, "bucketId", id.substringBeforeLast("/", ""))
        setField(media, "bucketName", "test")
        setField(media, "isVideo", isVideo)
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
        val UNSAFE: Unsafe = Unsafe::class.java.getDeclaredField("theUnsafe").run {
            isAccessible = true
            get(null) as Unsafe
        }
    }
}
