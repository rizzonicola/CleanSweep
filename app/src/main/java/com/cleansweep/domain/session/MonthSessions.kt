package com.cleansweep.domain.session

import com.cleansweep.data.model.MediaItem
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId

enum class SessionMode { FOLDER, MONTH }
enum class MonthSort { NEWEST_FIRST, OLDEST_FIRST }
enum class MediaTypeFilter { ALL, IMAGES, VIDEOS }

data class MonthSession(
    val month: YearMonth,
    val items: List<MediaItem>,
    val reviewedCount: Int
) {
    val totalCount: Int get() = items.size
    val remainingCount: Int get() = (totalCount - reviewedCount).coerceAtLeast(0)
    val isComplete: Boolean get() = totalCount > 0 && remainingCount == 0
    /** Distinct folder paths to feed the existing swiper route. */
    val bucketIds: List<String> get() = items.mapNotNull { it.id.substringBeforeLast("/", "").ifBlank { null } }.distinct()
}

/** Ordered item ids of the month session currently handed to the swiper. */
object MonthSessionStore {
    data class Snapshot(val token: String, val orderedItemIds: List<String>)
    @Volatile var snapshot: Snapshot? = null
        private set
    val orderedItemIds: List<String> get() = snapshot?.orderedItemIds ?: emptyList()
    /** Returns a fresh token identifying this hand-off; a restored swiper
     *  whose saved token no longer matches must fail safe (process death). */
    fun set(items: List<MediaItem>): String {
        val token = java.util.UUID.randomUUID().toString()
        snapshot = Snapshot(token, items.map { it.id }.distinct())
        return token
    }
    fun clear() { snapshot = null }
}

object MonthSessions {
    fun group(
        items: List<MediaItem>,
        filter: MediaTypeFilter = MediaTypeFilter.ALL,
        sort: MonthSort = MonthSort.NEWEST_FIRST,
        reviewedIds: Set<String> = emptySet(),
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
            val millis = item.dateAdded.takeIf { it > 0 } ?: item.dateModified
            YearMonth.from(Instant.ofEpochMilli(millis.coerceAtLeast(0)).atZone(zone))
        }
        val sessions = byMonth.map { (month, monthItems) ->
            val ordered = monthItems.sortedWith(compareBy({ it.dateAdded }, { it.id }))
            MonthSession(month, ordered, ordered.count { it.id in reviewedIds })
        }
        return when (sort) {
            MonthSort.NEWEST_FIRST -> sessions.sortedByDescending { it.month }
            MonthSort.OLDEST_FIRST -> sessions.sortedBy { it.month }
        }
    }
}
