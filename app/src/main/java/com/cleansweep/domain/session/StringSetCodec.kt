package com.cleansweep.domain.session

/**
 * Robust encoding for persisted path/id sets.
 *
 * The legacy format joined paths with commas, so any filename
 * containing a comma (e.g. "Signori, oggi vi mostro…" or
 * "…Schäfer,_1859b.jpg…") split into fragments on read and the item
 * lost its processed/favorite identity forever. The new format is
 * length-prefixed and round-trips commas, unicode, newlines and any
 * other filename character.
 *
 * Backward compatibility: values without the marker decode with the
 * legacy comma split (existing entries keep working; already-split
 * comma fragments cannot be reconstructed, but re-applying/re-adding
 * the item writes the full path in the new format). Every write uses
 * the new format, so stores migrate on first write.
 */
object StringSetCodec {
    private const val MARKER = "\u0001CS1;"
    private const val MAX_ENTRIES = 1_000_000

    fun encode(values: Set<String>): String {
        if (values.isEmpty()) return ""
        return buildString {
            append(MARKER)
            append(values.size).append(';')
            for (value in values) {
                append(value.length).append(':').append(value)
            }
        }
    }

    fun decode(encoded: String): Set<String> {
        if (encoded.isEmpty()) return emptySet()
        if (!encoded.startsWith(MARKER)) {
            // Legacy comma-joined format.
            return encoded.split(',')
                .filter { it.isNotBlank() }
                .toSet()
        }
        var pos = MARKER.length
        val countEnd = encoded.indexOf(';', pos)
        if (countEnd < 0) return emptySet()
        val count = encoded.substring(pos, countEnd).toIntOrNull()
            ?: return emptySet()
        if (count < 0 || count > MAX_ENTRIES) return emptySet()
        pos = countEnd + 1
        val result = LinkedHashSet<String>(count)
        repeat(count) {
            val colon = encoded.indexOf(':', pos)
            if (colon < 0) return emptySet()
            val length = encoded.substring(pos, colon).toIntOrNull()
                ?: return emptySet()
            pos = colon + 1
            if (length < 0 || length > encoded.length - pos) {
                return emptySet()
            }
            result += encoded.substring(pos, pos + length)
            pos += length
        }
        // Trailing garbage means corrupt: fail closed rather than
        // trusting a partial identity set.
        if (pos != encoded.length) return emptySet()
        return result
    }
}
