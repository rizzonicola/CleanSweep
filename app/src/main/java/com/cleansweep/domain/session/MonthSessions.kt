package com.cleansweep.domain.session

import com.cleansweep.data.model.MediaItem
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId

enum class SessionMode { FOLDER, MONTH }
enum class MonthSort { NEWEST_FIRST, OLDEST_FIRST }
enum class MediaTypeFilter { ALL, IMAGES, VIDEOS }
enum class MonthStatus { NOT_STARTED, IN_PROGRESS, COMPLETE }

/**
 * One month of media plus its review progress.
 *
 * [reviewedCount] counts items whose decision was already applied and
 * remembered as processed; [pendingCount] counts items with a saved,
 * not-yet-applied decision for this month. A month is only COMPLETE when
 * everything was applied: pending decisions still need the review step,
 * so they keep the month IN_PROGRESS even when nothing is left to decide.
 */
data class MonthSession(
    /** Null only for the no-reliable-date bucket ([isUnknownDate]). */
    val month: YearMonth?,
    val items: List<MediaItem>,
    val reviewedCount: Int,
    val pendingCount: Int = 0,
    /** Media-type scope [items] was filtered to; anything but ALL means
     *  counts/status describe only that type, and the UI must say so. */
    val filter: MediaTypeFilter = MediaTypeFilter.ALL,
    /** Distinct folder paths to feed the existing swiper route.
     *  Precomputed by [MonthSessions.group]/[MonthSessions.deriveView]
     *  off the main thread; the default only serves direct construction
     *  (tests), so tapping a month never rescans its items. */
    val bucketIds: List<String> = bucketIdsOf(items),
    /** True only for items with no reliable capture/fallback date.
     *  This bucket is not a month and always sorts last. */
    val isUnknownDate: Boolean = false
) {
    init {
        require(isUnknownDate == (month == null)) {
            "Unknown-date bucket must have no month; dated sessions must have one"
        }
    }

    /** Cached: read as the month-list key on every recomposition. */
    val pendingKey: String =
        MonthPendingCodec.pendingKey(month, isUnknownDate)!!
    val totalCount: Int get() = items.size
    val decidedCount: Int get() = minOf(totalCount, reviewedCount + pendingCount).coerceAtLeast(0)
    val remainingCount: Int get() = (totalCount - decidedCount).coerceAtLeast(0)
    val status: MonthStatus
        get() = when {
            totalCount > 0 && reviewedCount >= totalCount && pendingCount == 0 -> MonthStatus.COMPLETE
            decidedCount > 0 -> MonthStatus.IN_PROGRESS
            else -> MonthStatus.NOT_STARTED
        }

    companion object {
        fun bucketIdsOf(items: List<MediaItem>): List<String> =
            items.mapNotNull { it.id.substringBeforeLast("/", "").ifBlank { null } }.distinct()
    }
}

/** Ordered items of the month session currently handed to the swiper. */
object MonthSessionStore {
    data class Snapshot(
        val token: String,
        val month: YearMonth?,
        val isUnknownDate: Boolean = false,
        val items: List<MediaItem>,
        /** Media-type scope of [items], so completion/redo can declare
         *  it instead of claiming the whole month is done. */
        val filter: MediaTypeFilter = MediaTypeFilter.ALL
    )

    private val lock = Any()

    @Volatile var snapshot: Snapshot? = null
        private set

    /**
     * Process-lifetime auto-resume guard: after a cold start home may
     * reopen the active month session once. Intentional exit, manual
     * session start, or a failed reconstruction consumes it, so the
     * user can never be trapped in an auto-resume loop. Process death
     * resets it naturally.
     */
    @Volatile var autoResumeConsumed: Boolean = false

    /**
     * Ids validated as missing on disk while MediaStore still returns
     * them ("ghost" rows for files deleted outside the app). While an
     * item is known missing it is removed from every month source:
     * home regroups exclude it, and [set] strips it from hand-offs,
     * so redo can never resurrect it and a month can actually
     * complete. Process-lifetime only, and reversible (RR2): every
     * rescan/completion validation re-checks the candidates and
     * [unmarkMissing]s the ones that exist again, so a remounted card
     * or a restored/copied file at the same path reappears within the
     * process instead of staying silently excluded until it dies.
     * Only items NOT applied away in the session are ever marked:
     * an item the user just deleted/moved is expected to be gone and
     * is already excluded via the session's removed set, and marking
     * it would ban a future file reusing its path.
     */
    private val _missingItemIds = MutableStateFlow<Set<String>>(emptySet())
    val missingItemIds: StateFlow<Set<String>> = _missingItemIds.asStateFlow()

    fun markMissing(ids: Collection<String>) {
        if (ids.isEmpty()) return
        _missingItemIds.update { it + ids }
    }

    /** Symmetric to [markMissing]: the file exists again (RR2). */
    fun unmarkMissing(ids: Collection<String>) {
        if (ids.isEmpty()) return
        _missingItemIds.update { it - ids.toSet() }
    }

    /** Test/process-reset seam. */
    fun clearMissingItems() {
        _missingItemIds.value = emptySet()
    }

    /** Outcome of one missing validation pass; see [validateMissing]. */
    data class MissingValidation(
        /** Gap candidates that do not exist: mark these missing. */
        val missingIds: List<String>,
        /** Candidates that exist again: un-mark these. */
        val presentIds: List<String>
    )

    /**
     * Pure partition for one validation pass (RR2). [candidateIds]
     * are the ids to re-check (hand-off and/or already-marked ids
     * still returned by a scan); [gapCandidateIds] is the subset that
     * may be newly marked missing — at completion that is only the
     * unexplained gap (not decided, not skipped, not applied away
     * in the session), at a rescan it is every candidate. Ids outside
     * the gap subset are never marked, so applied-away items cannot
     * ban a future file at their path, but every candidate that
     * exists again is reported present so it can be un-marked.
     * [exists] is called at most once per distinct candidate.
     */
    fun validateMissing(
        candidateIds: Collection<String>,
        gapCandidateIds: Set<String>,
        exists: (String) -> Boolean
    ): MissingValidation {
        val missing = mutableListOf<String>()
        val present = mutableListOf<String>()
        for (id in candidateIds.distinct()) {
            if (exists(id)) {
                present += id
            } else if (id in gapCandidateIds) {
                missing += id
            }
        }
        return MissingValidation(missing, present)
    }

    /**
     * Home hand-off. Idempotent for the same month + filter + items:
     * a double tap during the navigation transition must not churn
     * the token, or the already-initialised swiper would reset its
     * session on the next rotation/retry. Returns the (possibly
     * existing) token identifying this hand-off; a restored swiper
     * whose saved token no longer matches must fail safe (process
     * death).
     */
    fun set(session: MonthSession): String =
        set(
            session.items, session.month, session.filter,
            idempotent = true, isUnknownDate = session.isUnknownDate
        )

    /**
     * Direct hand-off (redo). Always a fresh token unless
     * [idempotent] is set: redoing a month whose items are unchanged
     * must still restart the session. A null [filter] inherits the
     * current snapshot's scope when the month matches, so redo keeps
     * declaring the filtered scope it started with.
     */
    fun set(
        items: List<MediaItem>,
        month: YearMonth? = null,
        filter: MediaTypeFilter? = null,
        idempotent: Boolean = false,
        isUnknownDate: Boolean = false
    ): String = synchronized(lock) {
        val missing = _missingItemIds.value
        val distinctItems = items.distinctBy { it.id }
            .filterNot { it.id in missing }
        val current = snapshot
        val effectiveFilter = filter
            ?: if (current != null && current.month == month &&
                current.isUnknownDate == isUnknownDate
            ) current.filter
            else MediaTypeFilter.ALL
        if (idempotent && current != null &&
            current.month == month &&
            current.isUnknownDate == isUnknownDate &&
            current.filter == effectiveFilter &&
            current.items.size == distinctItems.size &&
            current.items.indices.all { current.items[it].id == distinctItems[it].id }
        ) {
            return@synchronized current.token
        }
        val token = java.util.UUID.randomUUID().toString()
        snapshot = Snapshot(
            token, month, isUnknownDate, distinctItems, effectiveFilter
        )
        token
    }

    fun clear() {
        synchronized(lock) { snapshot = null }
    }
}

/**
 * Pure paging over a month's chronologically ordered items.
 *
 * The swiper exposes a prefix window of the month (so thumbnail strip and
 * indices stay stable) that starts by containing the first undecided item
 * and grows by [PAGE_SIZE] whenever the focus comes within
 * [PREFETCH_THRESHOLD] items of the window end. No IO happens here: the
 * items already came from the home month load.
 */
object MonthPaging {
    const val PAGE_SIZE = 60
    const val PREFETCH_THRESHOLD = 20

    /** The [size] items starting at [offset]; empty outside the list. */
    fun page(items: List<MediaItem>, offset: Int, size: Int): List<MediaItem> {
        if (size <= 0 || offset >= items.size) return emptyList()
        val from = offset.coerceAtLeast(0)
        return items.subList(from, minOf(items.size, from + size))
    }

    /** Index of the first item not in [decidedIds], or -1 when all decided. */
    fun firstUndecidedIndex(items: List<MediaItem>, decidedIds: Set<String>): Int =
        items.indexOfFirst { it.id !in decidedIds }

    /**
     * Index of the next undecided item after [afterIndex], wrapping
     * around to the start of the list before declaring completion (R4):
     * jumping near the end (thumbnail strip, revert, review-skipped)
     * must not report the month/folder complete while earlier items
     * were never decided. Returns -1 only when every item is decided.
     * Index scan, no list copy.
     */
    fun nextUndecidedIndex(
        items: List<MediaItem>,
        decidedIds: Set<String>,
        afterIndex: Int
    ): Int = nextUndecidedIndex(items, afterIndex) { it in decidedIds }

    /** Predicate form: callers with several decided sets avoid union copies. */
    fun nextUndecidedIndex(
        items: List<MediaItem>,
        afterIndex: Int,
        isDecided: (String) -> Boolean
    ): Int {
        for (index in (afterIndex + 1)..items.lastIndex) {
            if (!isDecided(items[index].id)) return index
        }
        for (index in 0..minOf(afterIndex, items.lastIndex)) {
            if (!isDecided(items[index].id)) return index
        }
        return -1
    }

    /**
     * End (exclusive) of the first exposed window: at least one page, and
     * always far enough to contain the first undecided item plus a page
     * of look-ahead, so resuming a nearly finished month still starts on
     * the correct item in strict chronological order.
     */
    fun initialEnd(totalCount: Int, firstUndecidedIndex: Int, pageSize: Int = PAGE_SIZE): Int {
        if (totalCount <= 0 || pageSize <= 0) return 0
        val focus = if (firstUndecidedIndex < 0) 0 else firstUndecidedIndex
        return minOf(totalCount, maxOf(pageSize, focus + pageSize))
    }

    /**
     * Window end after focusing [focusIndex]: grows by one page (repeatedly
     * if the focus jumped far) while the focus is within [prefetchThreshold]
     * of the end, never shrinks, never exceeds [totalCount].
     */
    fun expandedEnd(
        totalCount: Int,
        currentEnd: Int,
        focusIndex: Int,
        pageSize: Int = PAGE_SIZE,
        prefetchThreshold: Int = PREFETCH_THRESHOLD
    ): Int {
        if (totalCount <= 0 || pageSize <= 0) return 0
        var end = currentEnd.coerceIn(0, totalCount)
        if (end == 0) end = minOf(totalCount, pageSize)
        while (end < totalCount && focusIndex >= end - prefetchThreshold) {
            end = minOf(totalCount, end + pageSize)
        }
        return end
    }
}

/** Scoping for "redo this month": forget processed marks of this month only. */
object MonthRedo {
    /**
     * Processed ids to forget when redoing a month: exactly the ids that
     * both still exist in the month ([monthItemIds], from the current
     * hand-off) and are currently remembered as processed. Ids of other
     * months/folders and ids of deleted or moved-away items (no longer in
     * the month) are never included, so nothing is resurrected.
     */
    fun forgetIds(monthItemIds: Collection<String>, processedIds: Set<String>): Set<String> =
        monthItemIds.filter { it in processedIds }.toSet()
}

object MonthSessions {
    // File-date sentinels cluster at the epoch (0 or 1970-01-01 in
    // some timezone); anything in the first two days is "unknown".
    private const val MIN_VALID_MILLIS = 2L * 24 * 60 * 60 * 1000
    // DATE_TAKEN needs a wider guard: some providers/apps write it in
    // seconds, so a 2023 capture arrives as 1_700_000_000 and would
    // read as January 1970 in milliseconds. Positive capture values
    // before 1980 are therefore treated as unit confusion/sentinels
    // and fall back to modified/added. Genuine pre-1970 captures
    // (scanned film, negative epoch millis back to 1900) stay valid;
    // only the ambiguous 1970-1979 window is sacrificed.
    private const val MIN_CAPTURE_MILLIS = 315_532_800_000L // 1980-01-01Z
    private const val MIN_PRE_EPOCH_CAPTURE_MILLIS = -2_208_988_800_000L // 1900-01-01Z
    // Clock skew / timezone edits can put a real capture slightly in
    // the future; a year of grace separates that from corrupt EXIF
    // years (9999, overflowed values) that would create absurd months.
    private const val MAX_FUTURE_MILLIS = 366L * 24 * 60 * 60 * 1000

    /** Valid file date, or 0 sentinel. Primitive: no boxing in sorts. */
    private fun validMillis(candidate: Long, nowMillis: Long): Long =
        if (candidate > MIN_VALID_MILLIS &&
            candidate <= nowMillis + MAX_FUTURE_MILLIS
        ) candidate else 0L

    /** Valid capture date, or 0 sentinel (see MIN_CAPTURE_MILLIS). */
    private fun validCaptureMillis(candidate: Long, nowMillis: Long): Long =
        if (candidate <= nowMillis + MAX_FUTURE_MILLIS &&
            (candidate >= MIN_CAPTURE_MILLIS ||
                candidate in MIN_PRE_EPOCH_CAPTURE_MILLIS..-MIN_VALID_MILLIS)
        ) candidate else 0L

    /**
     * Creation/capture key of an item: DATE_TAKEN first (EXIF/video
     * metadata, so originals and edited copies share a period), then
     * DATE_MODIFIED, then DATE_ADDED for screenshots/downloads/files
     * without capture metadata. Absurd values (epoch sentinels, far
     * future, overflow) are skipped per-field instead of grouping the
     * item into a nonsense month. 0 only when every field is invalid.
     */
    fun effectiveMillis(
        item: MediaItem,
        nowMillis: Long = System.currentTimeMillis()
    ): Long {
        val capture = validCaptureMillis(item.dateTaken, nowMillis)
        if (capture != 0L) return capture
        val modified = validMillis(item.dateModified, nowMillis)
        if (modified != 0L) return modified
        return validMillis(item.dateAdded, nowMillis)
    }

    /**
     * Month order: creation date, then modification/addition time so an
     * original precedes its later edited copy when capture dates tie,
     * then id for a stable total order.
     */
    fun itemComparator(
        nowMillis: Long = System.currentTimeMillis()
    ): Comparator<MediaItem> = Comparator { a, b ->
        var result = effectiveMillis(a, nowMillis)
            .compareTo(effectiveMillis(b, nowMillis))
        if (result == 0) {
            result = tieMillis(a, nowMillis).compareTo(tieMillis(b, nowMillis))
        }
        if (result == 0) {
            val addedA = validMillis(a.dateAdded, nowMillis)
            val addedB = validMillis(b.dateAdded, nowMillis)
            result = (if (addedA == 0L) Long.MAX_VALUE else addedA)
                .compareTo(if (addedB == 0L) Long.MAX_VALUE else addedB)
        }
        if (result == 0) result = a.id.compareTo(b.id)
        result
    }

    // Original before edited copy on a capture tie. For the unknown
    // bucket every valid field is absent, so fall back to the best raw
    // value before the id tie-break: still a stable deterministic
    // order, never a fake date.
    private fun tieMillis(item: MediaItem, nowMillis: Long): Long {
        val modified = validMillis(item.dateModified, nowMillis)
        if (modified != 0L) return modified
        val added = validMillis(item.dateAdded, nowMillis)
        if (added != 0L) return added
        if (item.dateModified > 0L) return item.dateModified
        if (item.dateAdded > 0L) return item.dateAdded
        return Long.MAX_VALUE
    }

    /** Capture/fallback month, or null for the unknown-date bucket. */
    fun monthOf(
        item: MediaItem,
        zone: ZoneId = ZoneId.systemDefault(),
        nowMillis: Long = System.currentTimeMillis()
    ): YearMonth? {
        val effective = effectiveMillis(item, nowMillis)
        if (effective == 0L) return null
        return YearMonth.from(Instant.ofEpochMilli(effective).atZone(zone))
    }

    fun group(
        items: List<MediaItem>,
        filter: MediaTypeFilter = MediaTypeFilter.ALL,
        sort: MonthSort = MonthSort.NEWEST_FIRST,
        reviewedIds: Set<String> = emptySet(),
        pendingIds: Set<String> = emptySet(),
        zone: ZoneId = ZoneId.systemDefault(),
        nowMillis: Long = System.currentTimeMillis()
    ): List<MonthSession> {
        val filtered = items.filter {
            when (filter) {
                MediaTypeFilter.ALL -> true
                MediaTypeFilter.IMAGES -> !it.isVideo
                MediaTypeFilter.VIDEOS -> it.isVideo
            }
        }
        val unknownItems = mutableListOf<MediaItem>()
        val byMonth = mutableMapOf<YearMonth, MutableList<MediaItem>>()
        for (item in filtered) {
            val effective = effectiveMillis(item, nowMillis)
            if (effective == 0L) {
                unknownItems += item
            } else {
                val month = YearMonth.from(
                    Instant.ofEpochMilli(effective).atZone(zone)
                )
                byMonth.getOrPut(month) { mutableListOf() } += item
            }
        }
        val comparator = itemComparator(nowMillis)
        val datedSessions = byMonth.map { (month, monthItems) ->
            // Strict creation order inside the month: the swiper queue
            // and its first page rely on this order.
            val ordered = monthItems.sortedWith(comparator)
            val reviewed = ordered.count { it.id in reviewedIds }
            // Pending only counts items not already reviewed, so a stale
            // pending record for an applied item never double-counts.
            val pending = ordered.count { it.id in pendingIds && it.id !in reviewedIds }
            MonthSession(
                month = month,
                items = ordered,
                reviewedCount = reviewed,
                pendingCount = pending,
                filter = filter,
                bucketIds = MonthSession.bucketIdsOf(ordered)
            )
        }
        val sortedDated = when (sort) {
            MonthSort.NEWEST_FIRST -> datedSessions.sortedByDescending { it.month }
            MonthSort.OLDEST_FIRST -> datedSessions.sortedBy { it.month }
        }
        if (unknownItems.isEmpty()) return sortedDated
        // Extreme case only: no reliable capture or fallback date.
        // Always last, whichever way real months are sorted.
        val orderedUnknown = unknownItems.sortedWith(comparator)
        val reviewed = orderedUnknown.count { it.id in reviewedIds }
        val pending = orderedUnknown.count {
            it.id in pendingIds && it.id !in reviewedIds
        }
        return sortedDated + MonthSession(
            month = null,
            items = orderedUnknown,
            reviewedCount = reviewed,
            pendingCount = pending,
            filter = filter,
            bucketIds = MonthSession.bucketIdsOf(orderedUnknown),
            isUnknownDate = true
        )
    }

    /**
     * Cheap view over an already-grouped ALL/newest-first base list:
     * filter is one linear pass over items that are already in
     * chronological order, sort is a reversal, and reviewed/pending
     * counts are recounted from the given sets. No date conversion,
     * groupBy or sorting, so filter/sort toggles and progress-only
     * regroups never repay the full [group] cost. Months left empty
     * by the filter are dropped, matching [group].
     */
    fun deriveView(
        baseSessions: List<MonthSession>,
        filter: MediaTypeFilter,
        sort: MonthSort,
        reviewedIds: Set<String>,
        pendingIds: Set<String>
    ): List<MonthSession> {
        val viewed = baseSessions.mapNotNull { session ->
            val items = when (filter) {
                MediaTypeFilter.ALL -> session.items
                MediaTypeFilter.IMAGES -> session.items.filter { !it.isVideo }
                MediaTypeFilter.VIDEOS -> session.items.filter { it.isVideo }
            }
            if (items.isEmpty()) return@mapNotNull null
            val reviewed = items.count { it.id in reviewedIds }
            val pending = items.count { it.id in pendingIds && it.id !in reviewedIds }
            MonthSession(
                month = session.month,
                items = items,
                reviewedCount = reviewed,
                pendingCount = pending,
                filter = filter,
                isUnknownDate = session.isUnknownDate,
                // Unfiltered items are the base items: reuse the
                // bucket list computed during grouping.
                bucketIds = if (filter == MediaTypeFilter.ALL) session.bucketIds
                else MonthSession.bucketIdsOf(items)
            )
        }
        return when (sort) {
            MonthSort.NEWEST_FIRST -> viewed
            // Base is newest-first with unknown last; reversing the
            // whole list would put unknown first, so reverse dated
            // sessions only and keep the bucket at the very end.
            MonthSort.OLDEST_FIRST -> {
                val (dated, unknown) = viewed.partition { !it.isUnknownDate }
                dated.asReversed() + unknown
            }
        }
    }
}
