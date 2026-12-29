package com.cleansweep.domain.session

/** Where a month session was left when the app/process went away. */
enum class MonthResumeStage { SWIPER, REVIEW, COMPLETE }

/**
 * Durable cursor for one month + media-type scope. Pending decisions
 * and processed marks live in their existing stores; this state only
 * remembers where the user was, which items were skipped, which review
 * items were explicitly excluded, and whether the session was active
 * in the foreground when the app closed. [active] distinguishes
 * "closed while in this session" (auto-resume on launch) from
 * "intentionally went back to the month list" (resume only when the
 * month is opened again).
 *
 * Neighbour ids and [currentIndex] are reconciliation anchors for
 * library changes: if the current file disappeared, restore lands on
 * the next surviving neighbour instead of restarting the month.
 */
data class MonthResumeState(
    val monthKey: String,
    val filter: MediaTypeFilter,
    val stage: MonthResumeStage,
    val currentItemId: String? = null,
    val nextItemId: String? = null,
    val previousItemId: String? = null,
    val currentIndex: Int = 0,
    val skippedIds: Set<String> = emptySet(),
    val excludedIds: Set<String> = emptySet(),
    val reviewingSkipped: Boolean = false,
    val applyInProgress: Boolean = false,
    val active: Boolean = true,
    val updatedAtMillis: Long = 0L
) {
    val key: String get() = MonthResumeCodec.key(monthKey, filter)
}

/** Result of reconciling a saved cursor with the current month items. */
data class MonthResumeResolution(
    val index: Int,
    val stage: MonthResumeStage,
    val skippedIds: Set<String>,
    val excludedIds: Set<String>,
    val reviewingSkipped: Boolean,
    val skippedReviewVisitedIds: Set<String>
)

/**
 * Length-prefixed encoding for resume states, mirroring
 * [MonthPendingCodec]: paths may contain any separator, malformed
 * input decodes to null/partial instead of throwing, and an unreadable
 * tail is preserved verbatim on rewrites so one corrupt entry cannot
 * erase every month's cursor. Corrupt state is never restored or
 * applied (fail-closed); only a global reset removes the remainder.
 */
object MonthResumeCodec {
    private const val MAX_STATES = 10_000
    private const val MAX_IDS_PER_SET = 100_000
    private val MONTH_KEY_PATTERN = Regex("""\d{4}-(0[1-9]|1[0-2])""")

    fun key(monthKey: String, filter: MediaTypeFilter): String =
        monthKey + "|" + filter.name

    fun isValidMonthKey(monthKey: String): Boolean =
        monthKey == MonthPendingCodec.UNKNOWN_DATE_KEY ||
            MONTH_KEY_PATTERN.matches(monthKey)

    fun encode(state: MonthResumeState): String = buildString {
        append('1') // format version
        appendField(state.monthKey)
        appendField(state.filter.name)
        appendField(state.stage.name)
        appendField(state.currentItemId)
        appendField(state.nextItemId)
        appendField(state.previousItemId)
        appendField(state.currentIndex.toString())
        appendField(if (state.reviewingSkipped) "1" else "0")
        appendField(if (state.applyInProgress) "1" else "0")
        appendField(if (state.active) "1" else "0")
        appendField(state.updatedAtMillis.toString())
        append(state.skippedIds.size).append(';')
        for (id in state.skippedIds) appendField(id)
        append(state.excludedIds.size).append(';')
        for (id in state.excludedIds) appendField(id)
    }

    fun decode(encoded: String): MonthResumeState? {
        val reader = Reader(encoded)
        if (reader.readChar() != '1') return null
        val monthKey = reader.readField() ?: return null
        if (!isValidMonthKey(monthKey)) return null
        val filterName = reader.readField() ?: return null
        val filter = MediaTypeFilter.entries
            .firstOrNull { it.name == filterName } ?: return null
        val stageName = reader.readField() ?: return null
        val stage = MonthResumeStage.entries
            .firstOrNull { it.name == stageName } ?: return null
        val current = reader.readNullableField() ?: return null
        val next = reader.readNullableField() ?: return null
        val previous = reader.readNullableField() ?: return null
        if (listOf(current.value, next.value, previous.value)
                .any { it != null && it.isEmpty() }
        ) return null
        val currentIndex = reader.readField()?.toIntOrNull() ?: return null
        if (currentIndex < 0) return null
        val reviewing = when (reader.readField()) {
            "0" -> false
            "1" -> true
            else -> return null
        }
        val applyInProgress = when (reader.readField()) {
            "0" -> false
            "1" -> true
            else -> return null
        }
        val active = when (reader.readField()) {
            "0" -> false
            "1" -> true
            else -> return null
        }
        val updatedAt = reader.readField()?.toLongOrNull() ?: return null
        if (updatedAt < 0L) return null
        val skipped = readIdSet(reader) ?: return null
        val excluded = readIdSet(reader) ?: return null
        if (!reader.atEnd()) return null
        return MonthResumeState(
            monthKey = monthKey,
            filter = filter,
            stage = stage,
            currentItemId = current.value,
            nextItemId = next.value,
            previousItemId = previous.value,
            currentIndex = currentIndex,
            skippedIds = skipped,
            excludedIds = excluded,
            reviewingSkipped = reviewing,
            applyInProgress = applyInProgress,
            active = active,
            updatedAtMillis = updatedAt
        )
    }

    private fun readIdSet(reader: Reader): Set<String>? {
        val count = reader.readCount() ?: return null
        if (count > MAX_IDS_PER_SET) return null
        val ids = LinkedHashSet<String>(minOf(count, 1024))
        repeat(count) {
            val id = reader.readField() ?: return null
            if (id.isEmpty()) return null
            ids += id
        }
        return ids
    }

    fun encodeMap(
        states: Map<String, MonthResumeState>,
        opaqueRemainder: String = ""
    ): String = buildString {
        for ((key, state) in states) {
            appendField(key)
            appendField(encode(state))
        }
        append(opaqueRemainder)
    }

    data class DecodedMap(
        val states: Map<String, MonthResumeState>,
        val opaqueRemainder: String
    )

    fun decodeMapPartial(encoded: String): DecodedMap {
        if (encoded.isEmpty()) return DecodedMap(emptyMap(), "")
        val reader = Reader(encoded)
        val result = mutableMapOf<String, MonthResumeState>()
        fun partial(entryStart: Int): DecodedMap =
            DecodedMap(result.toMap(), encoded.substring(entryStart))
        var entries = 0
        while (!reader.atEnd()) {
            val entryStart = reader.position
            if (++entries > MAX_STATES) return partial(entryStart)
            val key = reader.readField()
            if (key.isNullOrEmpty()) return partial(entryStart)
            val state = reader.readField()?.let { decode(it) }
                ?: return partial(entryStart)
            // Key must agree with the state it indexes; a mismatch is
            // corrupt and must not restore a cursor into another month.
            if (state.key != key) return partial(entryStart)
            val existing = result[key]
            if (existing == null ||
                state.updatedAtMillis >= existing.updatedAtMillis
            ) {
                result[key] = state
            }
        }
        return DecodedMap(result.toMap(), "")
    }

    fun decodeMap(encoded: String): Map<String, MonthResumeState> =
        decodeMapPartial(encoded).states

    /**
     * Inserts/replaces one state, preserving other months + remainder.
     * Single-active invariant: a foreground (active) write deactivates
     * every other cursor that is not newer, so a stale month can
     * never auto-resume after the user moved on. A delayed active
     * write older than the current active session is stored inactive
     * instead of stealing auto-resume.
     */
    fun mergeIntoEncodedMap(
        existingEncoded: String,
        state: MonthResumeState
    ): String {
        val decoded = decodeMapPartial(existingEncoded)
        val current = decoded.states.toMutableMap()
        var toStore = state
        if (state.active) {
            val newerActiveExists = current.values.any {
                it.key != state.key && it.active &&
                    it.updatedAtMillis > state.updatedAtMillis
            }
            if (newerActiveExists) {
                toStore = state.copy(active = false)
            } else {
                for ((key, other) in current) {
                    if (key != state.key && other.active &&
                        other.updatedAtMillis <= state.updatedAtMillis
                    ) {
                        current[key] = other.copy(active = false)
                    }
                }
            }
        }
        current[toStore.key] = toStore
        return encodeMap(current, decoded.opaqueRemainder)
    }

    /** Deactivates every active cursor not newer than [beforeMillis]. */
    fun deactivateAllInEncodedMap(
        existingEncoded: String,
        beforeMillis: Long
    ): String {
        val decoded = decodeMapPartial(existingEncoded)
        var changed = false
        val current = decoded.states.mapValues { (_, state) ->
            if (state.active && state.updatedAtMillis <= beforeMillis) {
                changed = true
                state.copy(active = false)
            } else {
                state
            }
        }
        if (!changed) return existingEncoded
        return encodeMap(current, decoded.opaqueRemainder)
    }

    /**
     * Removes [itemIds] from skipped/excluded of every scope of
     * [monthKey] except [exceptKey]: applying/discarding in one
     * filter must not leave stale skip/exclusion state that
     * resurfaces when another filter of the month is opened.
     */
    fun scrubIdsFromEncodedMap(
        existingEncoded: String,
        monthKey: String,
        itemIds: Set<String>,
        exceptKey: String? = null
    ): String {
        if (existingEncoded.isEmpty() || itemIds.isEmpty()) {
            return existingEncoded
        }
        val decoded = decodeMapPartial(existingEncoded)
        var changed = false
        val current = decoded.states.mapValues { (key, state) ->
            if (state.monthKey != monthKey || key == exceptKey) {
                state
            } else {
                val skipped = state.skippedIds - itemIds
                val excluded = state.excludedIds - itemIds
                if (skipped.size == state.skippedIds.size &&
                    excluded.size == state.excludedIds.size
                ) {
                    state
                } else {
                    changed = true
                    state.copy(skippedIds = skipped, excludedIds = excluded)
                }
            }
        }
        if (!changed) return existingEncoded
        return encodeMap(current, decoded.opaqueRemainder)
    }

    /**
     * Removes resume state for [monthKey]: only [filter] when given,
     * otherwise every media-type scope of the month (redo/reset).
     * Other months and the opaque remainder survive.
     */
    fun clearFromEncodedMap(
        existingEncoded: String,
        monthKey: String,
        filter: MediaTypeFilter? = null
    ): String {
        if (existingEncoded.isEmpty()) return existingEncoded
        val decoded = decodeMapPartial(existingEncoded)
        val current = decoded.states.filterValues { state ->
            state.monthKey != monthKey ||
                (filter != null && state.filter != filter)
        }
        if (current.size == decoded.states.size) return existingEncoded
        return encodeMap(current, decoded.opaqueRemainder)
    }

    /** Marks the matching state inactive (intentional exit to home). */
    fun deactivateInEncodedMap(
        existingEncoded: String,
        monthKey: String,
        filter: MediaTypeFilter
    ): String {
        val decoded = decodeMapPartial(existingEncoded)
        val key = key(monthKey, filter)
        val state = decoded.states[key] ?: return existingEncoded
        if (!state.active) return existingEncoded
        val current = decoded.states.toMutableMap()
        current[key] = state.copy(active = false)
        return encodeMap(current, decoded.opaqueRemainder)
    }

    /** Most recently active session, if the app closed inside one. */
    fun activeState(
        states: Map<String, MonthResumeState>
    ): MonthResumeState? = states.values
        .filter { it.active }
        .maxWithOrNull(
            compareBy<MonthResumeState> { it.updatedAtMillis }
                .thenBy { it.key }
        )

    /**
     * Reconciles cursors after capture-date regrouping. A cursor
     * stays in its month while any anchor item still belongs there;
     * it moves only when every anchor regrouped to the same other
     * month. Skipped/excluded ids that regrouped elsewhere are split
     * into that month's cursor for the same filter, mirroring
     * pending-record reconciliation, instead of being lost or
     * dragging the whole cursor with them.
     */
    fun reconcileEncodedMap(
        existingEncoded: String,
        itemMonthKeys: Map<String, String>
    ): String {
        if (existingEncoded.isEmpty() || itemMonthKeys.isEmpty()) {
            return existingEncoded
        }
        val decoded = decodeMapPartial(existingEncoded)
        var changed = false
        val reconciled = mutableMapOf<String, MonthResumeState>()
        fun put(state: MonthResumeState) {
            val existing = reconciled[state.key]
            reconciled[state.key] = if (existing == null) {
                state
            } else {
                // Cursor fields from the newer state; skipped/excluded
                // always union so split ids survive either order.
                val newer = if (
                    state.updatedAtMillis >= existing.updatedAtMillis
                ) {
                    state
                } else {
                    existing
                }
                newer.copy(
                    skippedIds = existing.skippedIds + state.skippedIds,
                    excludedIds = existing.excludedIds + state.excludedIds
                )
            }
        }
        for (state in decoded.states.values) {
            val anchors = listOfNotNull(
                state.currentItemId, state.nextItemId, state.previousItemId
            )
            val anchorMonths = anchors.mapNotNull { itemMonthKeys[it] }
                .filter { isValidMonthKey(it) }
            val targetMonth = when {
                anchorMonths.isEmpty() -> state.monthKey
                state.monthKey in anchorMonths -> state.monthKey
                anchorMonths.distinct().size == 1 -> anchorMonths.first()
                else -> state.monthKey
            }
            if (targetMonth != state.monthKey) changed = true
            // Split skipped/excluded by their own regrouped month.
            val keptSkipped = mutableSetOf<String>()
            val keptExcluded = mutableSetOf<String>()
            val movedSkipped = mutableMapOf<String, MutableSet<String>>()
            val movedExcluded = mutableMapOf<String, MutableSet<String>>()
            for (id in state.skippedIds) {
                val month = itemMonthKeys[id]
                if (month != null && month != targetMonth &&
                    isValidMonthKey(month)
                ) {
                    movedSkipped.getOrPut(month) { mutableSetOf() } += id
                    changed = true
                } else {
                    keptSkipped += id
                }
            }
            for (id in state.excludedIds) {
                val month = itemMonthKeys[id]
                if (month != null && month != targetMonth &&
                    isValidMonthKey(month)
                ) {
                    movedExcluded.getOrPut(month) { mutableSetOf() } += id
                    changed = true
                } else {
                    keptExcluded += id
                }
            }
            put(
                state.copy(
                    monthKey = targetMonth,
                    skippedIds = keptSkipped,
                    excludedIds = keptExcluded
                )
            )
            for (month in movedSkipped.keys + movedExcluded.keys) {
                val splitKey = key(month, state.filter)
                val existingSplit = reconciled[splitKey]
                    ?: decoded.states[splitKey]
                put(
                    (existingSplit ?: MonthResumeState(
                        monthKey = month,
                        filter = state.filter,
                        stage = MonthResumeStage.SWIPER,
                        active = false,
                        updatedAtMillis = state.updatedAtMillis
                    )).copy(
                        skippedIds = (existingSplit?.skippedIds ?: emptySet()) +
                            (movedSkipped[month] ?: emptySet()),
                        excludedIds = (existingSplit?.excludedIds ?: emptySet()) +
                            (movedExcluded[month] ?: emptySet())
                    )
                )
            }
        }
        if (!changed) return existingEncoded
        return encodeMap(reconciled, decoded.opaqueRemainder)
    }

    /**
     * Reconciles [state] with the month as it exists now.
     * [decidedIds] includes pending + processed; [pendingIds] is the
     * not-yet-applied subset. Deleted/non-media items simply are not
     * in [itemIds], so they can never be resurrected as current,
     * skipped or excluded. New items make a saved COMPLETE session
     * resume at the first undecided item instead of claiming done.
     */
    fun resolve(
        state: MonthResumeState,
        itemIds: List<String>,
        decidedIds: Set<String>,
        pendingIds: Set<String>
    ): MonthResumeResolution {
        val itemIdSet = itemIds.toHashSet()
        val skipped = state.skippedIds.filterTo(LinkedHashSet()) {
            it in itemIdSet && it !in decidedIds
        }
        val excluded = state.excludedIds.filterTo(LinkedHashSet()) {
            it in itemIdSet && it !in decidedIds
        }
        val indexById = HashMap<String, Int>(itemIds.size)
        itemIds.forEachIndexed { index, id -> indexById.putIfAbsent(id, index) }

        fun firstUndecidedIndex(): Int =
            itemIds.indexOfFirst { it !in decidedIds && it !in skipped }

        fun anchorIndex(): Int {
            state.currentItemId?.let { indexById[it]?.let { index -> return index } }
            state.nextItemId?.let { indexById[it]?.let { index -> return index } }
            state.previousItemId?.let { indexById[it]?.let { index -> return index } }
            if (itemIds.isNotEmpty()) {
                // Current item vanished: the item now at the saved
                // index is its chronological successor.
                return state.currentIndex.coerceIn(0, itemIds.lastIndex)
            }
            return -1
        }

        val firstUndecided = firstUndecidedIndex()
        val stage = when {
            state.applyInProgress && pendingIds.isNotEmpty() ->
                MonthResumeStage.REVIEW
            state.stage == MonthResumeStage.REVIEW ->
                if (pendingIds.isEmpty()) {
                    if (firstUndecided >= 0) MonthResumeStage.SWIPER
                    else MonthResumeStage.COMPLETE
                } else {
                    MonthResumeStage.REVIEW
                }
            state.stage == MonthResumeStage.COMPLETE ->
                if (firstUndecided >= 0) MonthResumeStage.SWIPER
                else MonthResumeStage.COMPLETE
            else ->
                if (itemIds.isEmpty()) MonthResumeStage.COMPLETE
                else MonthResumeStage.SWIPER
        }
        val index = when {
            itemIds.isEmpty() -> -1
            stage == MonthResumeStage.COMPLETE &&
                state.stage == MonthResumeStage.COMPLETE -> anchorIndex()
            stage == MonthResumeStage.SWIPER &&
                state.stage == MonthResumeStage.COMPLETE &&
                firstUndecided >= 0 -> firstUndecided
            stage == MonthResumeStage.SWIPER &&
                state.stage == MonthResumeStage.REVIEW &&
                pendingIds.isEmpty() && firstUndecided >= 0 &&
                state.currentItemId !in itemIdSet -> firstUndecided
            else -> anchorIndex()
        }
        val currentId = itemIds.getOrNull(index)
        val reviewing = stage == MonthResumeStage.SWIPER &&
            state.reviewingSkipped &&
            currentId != null && currentId in skipped
        val visited = if (reviewing) {
            itemIds.take(index + 1).filterTo(LinkedHashSet()) { it in skipped }
        } else {
            emptySet()
        }
        return MonthResumeResolution(
            index = index,
            stage = stage,
            skippedIds = skipped,
            excludedIds = excluded,
            reviewingSkipped = reviewing,
            skippedReviewVisitedIds = visited
        )
    }

    private fun StringBuilder.appendField(value: String?) {
        if (value == null) {
            append("-1:")
        } else {
            append(value.length).append(':').append(value)
        }
    }

    private class NullableField(val value: String?)

    private class Reader(private val text: String) {
        private var pos = 0
        val position: Int get() = pos
        fun atEnd(): Boolean = pos >= text.length
        fun readChar(): Char? = if (pos < text.length) text[pos++] else null
        fun readField(): String? = readNullableField()?.value

        fun readNullableField(): NullableField? {
            val colon = text.indexOf(':', pos)
            if (colon < 0) return null
            val length = text.substring(pos, colon).toIntOrNull() ?: return null
            pos = colon + 1
            if (length == -1) return NullableField(null)
            if (length < 0 || length > text.length - pos) return null
            val value = text.substring(pos, pos + length)
            pos += length
            return NullableField(value)
        }

        fun readCount(): Int? {
            val semi = text.indexOf(';', pos)
            if (semi < 0) return null
            val count = text.substring(pos, semi).toIntOrNull() ?: return null
            if (count < 0) return null
            pos = semi + 1
            return count
        }
    }
}
