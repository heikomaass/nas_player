package de.maass.nasmixes.domain

/**
 * What the next refresh will create: how many own mixes each genre gets, and whether
 * "Dein Mix" (all genres together) is made.
 */
data class MixPlan(
    /** Genres used for automatic mixes, in display order. */
    val genres: List<String>,
    /** Own mixes per genre; 0 = only part of "Dein Mix". */
    val ownMixes: Map<String, Int>,
    val combined: Boolean,
) {
    companion object {
        /**
         * @param stats genre → total duration, biggest first (as GenreStat comes from the database)
         * @param selected the user's genre choice; empty = the [autoCount] biggest genres
         */
        fun of(
            stats: List<Pair<String, Long>>,
            selected: Set<String>,
            noOwnMix: Set<String>,
            mixCount: Int,
            combinedMix: Boolean,
            autoCount: Int = 4,
        ): MixPlan {
            val genres = if (selected.isNotEmpty()) selected.sorted()
            else stats.map { it.first }.filter { it != GenreNormalizer.UNKNOWN }.take(autoCount)
            val durations = stats.toMap()
            val own = genres.filter { it !in noOwnMix }
            val alloc = MixAllocation.allocate(own.associateWith { durations[it] ?: 0L }, mixCount)
            // Without any own mix, "Dein Mix" is made anyway – otherwise the refresh would create nothing.
            val combined = genres.isNotEmpty() && ((combinedMix && genres.size >= 2) || alloc.isEmpty())
            return MixPlan(genres, genres.associateWith { alloc[it] ?: 0 }, combined)
        }
    }
}
