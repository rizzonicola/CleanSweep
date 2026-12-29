package com.cleansweep.domain.session

import java.time.YearMonth

/** A not-yet-applied swiper decision, persisted per month. */
enum class MonthPendingAction { KEEP, DELETE, MOVE, SCREENSHOT, SCREENSHOT_DELETE }

/**
 * Pure record of one pending decision. [targetFolderPath] is only set for
 * MOVE; [screenshotTimestampMicros] only for SCREENSHOT / SCREENSHOT_DELETE;
 * [decidedAtMillis] preserves decision order across sessions.
 */
data class MonthPendingRecord(
    val itemId: String,
    val action: MonthPendingAction,
    val targetFolderPath: String? = null,
    val screenshotTimestampMicros: Long? = null,
    val decidedAtMillis: Long = 0L
)

/**
 * Length-prefixed encoding for pending records and for the whole
 * month -> records map. Paths may contain any separator (comma, pipe,
 * colon, newline, spaces, unicode): every variable field is written as
 * "<charCount>:<chars>" and read back by count, never by splitting.
 * Malformed input decodes to null / empty instead of throwing, so a
 * corrupt store can never resurrect or invent a decision. At map
 * level decoding is partial (S1): readable months before the first
 * malformed entry are kept and the unreadable tail is preserved
 * verbatim as an opaque remainder on every rewrite, so one corrupt
 * entry can never make the next save erase every month's pending.
 */
object MonthPendingCodec {

    fun monthKey(month: YearMonth): String =
        month.year.toString().padStart(4, '0') + "-" +
            month.monthValue.toString().padStart(2, '0')

    /** Stable pending key for the no-reliable-date bucket. Never a
     *  fake YearMonth, so it cannot collide with a real month. */
    const val UNKNOWN_DATE_KEY = "unknown-date"

    fun pendingKey(month: YearMonth?, isUnknownDate: Boolean): String? = when {
        isUnknownDate -> UNKNOWN_DATE_KEY
        month != null -> monthKey(month)
        else -> null
    }

    fun encode(record: MonthPendingRecord): String = buildString {
        append('1') // format version
        appendField(record.itemId)
        appendField(record.action.name)
        appendField(record.targetFolderPath)
        appendField(record.screenshotTimestampMicros?.toString())
        appendField(record.decidedAtMillis.toString())
    }

    fun decode(encoded: String): MonthPendingRecord? {
        val reader = Reader(encoded)
        if (reader.readChar() != '1') return null
        val itemId = reader.readField() ?: return null
        if (itemId.isEmpty()) return null
        val actionName = reader.readField() ?: return null
        val action = MonthPendingAction.entries.firstOrNull { it.name == actionName } ?: return null
        val target = reader.readNullableField() ?: return null
        val microsField = reader.readNullableField() ?: return null
        val decidedField = reader.readField() ?: return null
        if (!reader.atEnd()) return null
        val micros = microsField.value?.toLongOrNull()
        if (microsField.value != null && micros == null) return null
        val decidedAt = decidedField.toLongOrNull() ?: return null
        // Shape checks mirror what the swiper can produce: a MOVE without
        // a target or a target on a non-MOVE is corrupt, drop it. Same
        // for screenshot timestamps (required, non-negative, only on
        // screenshot actions) and a negative decision time: restoring
        // those would wedge the pending decision at apply time.
        if (action == MonthPendingAction.MOVE && target.value.isNullOrEmpty()) return null
        if (action != MonthPendingAction.MOVE && target.value != null) return null
        val isScreenshot = action == MonthPendingAction.SCREENSHOT ||
            action == MonthPendingAction.SCREENSHOT_DELETE
        if (isScreenshot && (micros == null || micros < 0L)) return null
        if (!isScreenshot && micros != null) return null
        if (decidedAt < 0L) return null
        return MonthPendingRecord(itemId, action, target.value, micros, decidedAt)
    }

    /**
     * Encodes the full monthKey -> encoded-records map as one string.
     * [opaqueRemainder] (the unreadable tail from [decodeMapPartial])
     * is appended verbatim after the readable months: re-parsing stops
     * at exactly the same malformed entry, so the remainder survives
     * every rewrite byte-for-byte instead of being silently dropped.
     */
    fun encodeMap(map: Map<String, Set<String>>, opaqueRemainder: String = ""): String =
        buildString {
            // No sorting (R5): this runs on every coalesced persist,
            // and sorting every record of every month bought only
            // deterministic output. Iteration order is already stable
            // in practice (decode preserves stored order, merges keep
            // month position, records are a LinkedHashSet in decision
            // order), and restore re-sorts by decidedAtMillis anyway.
            for ((key, records) in map) {
                if (records.isEmpty()) continue
                appendField(key)
                append(records.size).append(';')
                for (record in records) appendField(record)
            }
            append(opaqueRemainder)
        }

    /** Readable months plus the unreadable tail, if any (S1). */
    data class DecodedMap(
        val months: Map<String, Set<String>>,
        val opaqueRemainder: String
    )

    /**
     * Partial map decode (S1): entries are read until the first
     * malformed one; months read so far stay readable/restorable and
     * everything from the malformed entry on is returned as
     * [DecodedMap.opaqueRemainder] to be rewritten verbatim (see
     * [encodeMap]). The remainder is never restored or applied
     * (fail-closed) and only a global history reset removes it; in
     * exchange a corrupt tail can no longer erase every other
     * month's pending on the next save. Duplicate month keys merge
     * by union instead of last-wins, so no record is lost either.
     */
    fun decodeMapPartial(encoded: String): DecodedMap {
        if (encoded.isEmpty()) return DecodedMap(emptyMap(), "")
        val reader = Reader(encoded)
        val result = mutableMapOf<String, MutableSet<String>>()
        fun partial(entryStart: Int): DecodedMap = DecodedMap(
            result.mapValues { it.value.toSet() },
            encoded.substring(entryStart)
        )
        while (!reader.atEnd()) {
            val entryStart = reader.position
            val key = reader.readField()
            if (key.isNullOrEmpty()) return partial(entryStart)
            val count = reader.readCount() ?: return partial(entryStart)
            val records = mutableSetOf<String>()
            repeat(count) {
                records += reader.readField() ?: return partial(entryStart)
            }
            // An empty entry carries no data; dropping it loses nothing.
            if (records.isNotEmpty()) {
                result.getOrPut(key) { mutableSetOf() }.addAll(records)
            }
        }
        return DecodedMap(result.mapValues { it.value.toSet() }, "")
    }

    /** Readable months only; corrupt data invents no decision. */
    fun decodeMap(encoded: String): Map<String, Set<String>> =
        decodeMapPartial(encoded).months

    /**
     * One scoped month write against the stored string (S1): replaces
     * (or, with [scopeItemIds], merge-scopes) [monthKey]'s records
     * while preserving every other readable month AND the opaque
     * remainder. Returns the new stored string, empty only when
     * nothing at all remains.
     */
    fun mergeIntoEncodedMap(
        existingEncoded: String,
        monthKey: String,
        records: Set<String>,
        scopeItemIds: Set<String>? = null
    ): String {
        val decoded = decodeMapPartial(existingEncoded)
        val current = decoded.months.toMutableMap()
        if (scopeItemIds != null && records.isEmpty()) {
            // A scoped clear owns its items wherever an older grouping
            // keyed them. Removing stale copies under other month keys
            // prevents a reconcile/flush race from leaving a duplicate
            // that resurrects after apply/discard. Undecodable records
            // are preserved: they cannot be attributed to the scope.
            for (key in current.keys.toList()) {
                if (key == monthKey) continue
                val kept = current.getValue(key).filter { encoded ->
                    val itemId = decode(encoded)?.itemId
                    itemId == null || itemId !in scopeItemIds
                }.toSet()
                if (kept.isEmpty()) current.remove(key) else current[key] = kept
            }
        }
        val merged = if (scopeItemIds == null) {
            records
        } else {
            mergeScoped(current[monthKey] ?: emptySet(), scopeItemIds, records)
        }
        if (merged.isEmpty()) current.remove(monthKey) else current[monthKey] = merged
        return encodeMap(current, decoded.opaqueRemainder)
    }

    /**
     * Records that may be restored into a month session: only items still
     * in the month, at most one record per (item, action) — a SCREENSHOT
     * plus a KEEP/MOVE/DELETE for the same item both survive, as the
     * swiper can legitimately hold both. On duplicates (corrupt store or
     * a merge) the most recent record wins, e.g. the latest MOVE target.
     * Order is decision order.
     */
    fun filterToMonth(
        records: List<MonthPendingRecord>,
        monthItemIds: Set<String>
    ): List<MonthPendingRecord> =
        records
            .filter { it.itemId in monthItemIds }
            .groupBy { it.itemId to it.action }
            .values
            .map { duplicates -> duplicates.maxBy { it.decidedAtMillis } }
            .sortedBy { it.decidedAtMillis }

    /**
     * Scoped replacement of one month's saved records (R1): a session
     * filtered to images (or videos) only owns the decisions of the items
     * in [scopeItemIds]. Saved records for items outside the scope are
     * preserved untouched, so persisting / applying / discarding /
     * redoing a filtered session can never silently delete the other
     * type's pending decisions. [replacement] is authoritative for the
     * scope only: records outside the scope inside it are dropped.
     * Undecodable saved records are preserved as-is: they can never be
     * restored or applied (decode fails closed), and dropping data we
     * cannot attribute to the scope would be the destructive choice.
     */
    fun mergeScoped(
        existingEncoded: Set<String>,
        scopeItemIds: Set<String>,
        replacementEncoded: Set<String>
    ): Set<String> {
        val preserved = existingEncoded.filter { encoded ->
            val itemId = decode(encoded)?.itemId
            itemId == null || itemId !in scopeItemIds
        }
        val scopedReplacement = replacementEncoded.filter { encoded ->
            decode(encoded)?.itemId in scopeItemIds
        }
        return (preserved + scopedReplacement).toSet()
    }

    /**
     * Moves saved pending records to the month their item belongs to
     * under current grouping ([itemMonthKeys]: itemId -> monthKey).
     * Month grouping changed from DATE_ADDED to capture date, so a
     * decision saved under the old month would otherwise be orphaned:
     * home counts follow the item, but swiper restore reads only the
     * opened month's key. Records for items absent from the map (file
     * currently missing), undecodable records and the opaque corrupt
     * remainder are preserved verbatim; exact duplicates collapse.
     * Returns the stored string unchanged when nothing moves.
     */
    fun reconcileEncodedMap(
        existingEncoded: String,
        itemMonthKeys: Map<String, String>
    ): String {
        if (existingEncoded.isEmpty() || itemMonthKeys.isEmpty()) return existingEncoded
        val decoded = decodeMapPartial(existingEncoded)
        val reconciled = mutableMapOf<String, MutableSet<String>>()
        var moved = false
        for ((monthKey, records) in decoded.months) {
            for (encoded in records) {
                val itemId = decode(encoded)?.itemId
                val targetKey = itemId?.let { itemMonthKeys[it] } ?: monthKey
                if (targetKey != monthKey) moved = true
                reconciled.getOrPut(targetKey) { mutableSetOf() } += encoded
            }
        }
        if (!moved) return existingEncoded
        return encodeMap(
            reconciled.mapValues { it.value.toSet() },
            decoded.opaqueRemainder
        )
    }

    private fun StringBuilder.appendField(value: String?) {
        if (value == null) {
            append("-1:")
        } else {
            append(value.length).append(':').append(value)
        }
    }

    /** Wrapper so "field present but null" differs from "malformed". */
    private class NullableField(val value: String?)

    private class Reader(private val text: String) {
        private var pos = 0

        val position: Int get() = pos

        fun atEnd(): Boolean = pos >= text.length

        fun readChar(): Char? = if (pos < text.length) text[pos++] else null

        /** Reads "<len>:<chars>"; null on any malformation (incl. -1). */
        fun readField(): String? = readNullableField()?.value

        fun readNullableField(): NullableField? {
            val colon = text.indexOf(':', pos)
            if (colon < 0) return null
            val length = text.substring(pos, colon).toIntOrNull() ?: return null
            pos = colon + 1
            if (length == -1) return NullableField(null)
            // Compare without adding: pos + length overflows for a
            // corrupt length near Int.MAX_VALUE and would let the
            // substring below throw instead of decoding to null.
            if (length < 0 || length > text.length - pos) return null
            val value = text.substring(pos, pos + length)
            pos += length
            return NullableField(value)
        }

        /** Reads "<count>;" used by the map encoding. */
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
