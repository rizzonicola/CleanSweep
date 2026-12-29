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
    val month: YearMonth,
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
    val bucketIds: List<String> = bucketIdsOf(items)
) {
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
        val items: List<MediaItem>,
        /** Media-type scope of [items], so completion/redo can declare
         *  it instead of claiming the whole month is done. */
        val filter: MediaTypeFilter = MediaTypeFilter.ALL
    )

    private val lock = Any()

    @Volatile var snapshot: Snapshot? = null
        private set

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
        set(session.items, session.month, session.filter, idempotent = true)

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
        idempotent: Boolean = false
    ): String = synchronized(lock) {
        val missing = _missingItemIds.value
        val distinctItems = items.distinctBy { it.id }
            .filterNot { it.id in missing }
        val current = snapshot
        val effectiveFilter = filter
            ?: if (current != null && current.month == month) current.filter
            else MediaTypeFilter.ALL
        if (idempotent && current != null &&
            current.month == month &&
            current.filter == effectiveFilter &&
            current.items.size == distinctItems.size &&
            current.items.indices.all { current.items[it].id == distinctItems[it].id }
        ) {
            return@synchronized current.token
        }
        val token = java.util.UUID.randomUUID().toString()
        snapshot = Snapshot(token, month, distinctItems, effectiveFilter)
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
    /** Chronological key of an item: dateAdded, falling back to dateModified. */
    fun effectiveMillis(item: MediaItem): Long =
        (item.dateAdded.takeIf { it > 0 } ?: item.dateModified).coerceAtLeast(0)

    fun group(
        items: List<MediaItem>,
        filter: MediaTypeFilter = MediaTypeFilter.ALL,
        sort: MonthSort = MonthSort.NEWEST_FIRST,
        reviewedIds: Set<String> = emptySet(),
        pendingIds: Set<String> = emptySet(),
        zone: ZoneId = ZoneId.systemDefault()
    ): List<MonthSession> {
        val filtered = items.filter {
            when (filter) {
                MediaTypeFilter.ALL -> true
                MediaTypeFilter.IMAGES -> !it.isVideo
                MediaTypeFilter.VIDEOS -> it.isVideo
            }
        }
        val byMonth = filtered.groupBy { item ->
            YearMonth.from(Instant.ofEpochMilli(effectiveMillis(item)).atZone(zone))
        }
        val sessions = byMonth.map { (month, monthItems) ->
            // Strict chronological order inside the month, id tie-break:
            // the swiper queue and its first page rely on this order.
            val ordered = monthItems.sortedWith(compareBy({ effectiveMillis(it) }, { it.id }))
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
        return when (sort) {
            MonthSort.NEWEST_FIRST -> sessions.sortedByDescending { it.month }
            MonthSort.OLDEST_FIRST -> sessions.sortedBy { it.month }
        }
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
                // Unfiltered items are the base items: reuse the
                // bucket list computed during grouping.
                bucketIds = if (filter == MediaTypeFilter.ALL) session.bucketIds
                else MonthSession.bucketIdsOf(items)
            )
        }
        return when (sort) {
            MonthSort.NEWEST_FIRST -> viewed
            MonthSort.OLDEST_FIRST -> viewed.asReversed()
        }
    }
}
