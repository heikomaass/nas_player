package de.maass.nasmixes.domain

/**
 * Decides how many automatic mixes each genre gets, so a genre with lots of music
 * gets more mixes than a small one.
 *
 * - every genre with music gets at least one mix (even if that exceeds [budget])
 * - the remaining mixes go, one by one, to the genre with the most music per mix so far
 *   (D'Hondt method, the same rule used to distribute parliament seats)
 * - a genre never gets more mixes than it has hours of music, so its mixes
 *   don't simply repeat the same tracks
 */
object MixAllocation {
    const val MIX_MS = 60 * 60_000L

    fun allocate(durationsMs: Map<String, Long>, budget: Int): Map<String, Int> {
        val usable = durationsMs.filterValues { it > 0 }
        if (usable.isEmpty()) return emptyMap()
        val cap = usable.mapValues { (_, d) -> maxOf(1, (d / MIX_MS).toInt()) }
        val count = usable.keys.associateWith { 1 }.toMutableMap()
        var left = budget - count.size
        while (left > 0) {
            val next = usable.keys
                .filter { count.getValue(it) < cap.getValue(it) }
                .maxWithOrNull(
                    compareBy<String> { usable.getValue(it).toDouble() / (count.getValue(it) + 1) }
                        .thenByDescending { it } // stable tie-break: alphabetical
                )
                ?: break
            count[next] = count.getValue(next) + 1
            left--
        }
        return count
    }
}
