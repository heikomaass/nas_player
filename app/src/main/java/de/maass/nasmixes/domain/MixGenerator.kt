package de.maass.nasmixes.domain

import kotlin.math.abs
import kotlin.math.ln
import kotlin.random.Random

data class MixCandidate(
    val id: String,
    val artist: String,
    val durationMs: Long,
    /** How often the track appeared in recent mixes – used to keep mixes fresh. */
    val recentUses: Int = 0,
)

/**
 * Builds a playlist of roughly [targetMs] (default: one hour) from a pool of candidates.
 *
 * - weighted random order (recently used tracks are less likely)
 * - at most [maxPerArtist] tracks per artist, never the same artist back-to-back
 * - result duration lands in [targetMs] ± [toleranceMs] whenever the pool allows it
 * - with groups (e.g. one per genre), the groups take turns, so each is represented about equally
 *   instead of the biggest group dominating
 */
class MixGenerator(
    private val random: Random = Random.Default,
    val targetMs: Long = 60 * 60_000L,
    val toleranceMs: Long = 3 * 60_000L,
    val maxPerArtist: Int = 2,
) {
    private val minTrackMs = 30_000L
    private val maxTrackMs = 15 * 60_000L

    fun generate(pool: List<MixCandidate>): List<MixCandidate> = generate(pool, groups = null)

    /** Like [generate], but the [groups] (each a list of ids of [pool]) take turns. */
    fun generateBalanced(pool: List<MixCandidate>, groups: List<Set<String>>): List<MixCandidate> =
        generate(pool, groups.filter { it.isNotEmpty() }.takeIf { it.size >= 2 })

    private fun generate(pool: List<MixCandidate>, groups: List<Set<String>>?): List<MixCandidate> {
        val usable = pool.filter { it.durationMs in minTrackMs..maxTrackMs }.distinctBy { it.id }
        if (usable.isEmpty()) return emptyList()

        val low = targetMs - toleranceMs
        val high = targetMs + toleranceMs

        if (usable.sumOf { it.durationMs } <= high) {
            return spreadArtists(weightedShuffle(usable))
        }

        val ordered = if (groups == null) weightedShuffle(usable) else interleave(usable, groups)
        var picked = greedy(ordered, maxPerArtist, low, high)
        if (picked.sumOf { it.durationMs } < low) {
            // Too few artists in the pool – relax the per-artist limit.
            picked = greedy(ordered, Int.MAX_VALUE, low, high)
        }
        picked = fitWindow(picked, ordered, low, high)
        return spreadArtists(picked)
    }

    /**
     * Shuffles each group on its own, then takes one track from each group in turn.
     * A track in several groups counts for the first one; tracks in no group come last.
     */
    private fun interleave(usable: List<MixCandidate>, groups: List<Set<String>>): List<MixCandidate> {
        val seen = mutableSetOf<String>()
        val queues = groups.map { ids -> ArrayDeque(weightedShuffle(usable.filter { it.id in ids && seen.add(it.id) })) }
            .filter { it.isNotEmpty() }
        val rest = weightedShuffle(usable.filter { it.id !in seen })
        val start = if (queues.isEmpty()) 0 else random.nextInt(queues.size) // no fixed first genre
        val result = mutableListOf<MixCandidate>()
        var i = start
        while (queues.any { it.isNotEmpty() }) {
            queues[i % queues.size].removeFirstOrNull()?.let(result::add)
            i++
        }
        return result + rest
    }

    /** Efraimidis–Spirakis weighted random permutation. */
    private fun weightedShuffle(items: List<MixCandidate>): List<MixCandidate> =
        items.map { c ->
            val weight = 1.0 / (1 + 2 * c.recentUses)
            val u = random.nextDouble().coerceIn(1e-12, 1.0)
            c to ln(u) / weight
        }.sortedByDescending { it.second }.map { it.first }

    private fun greedy(
        ordered: List<MixCandidate>,
        perArtist: Int,
        low: Long,
        high: Long,
    ): List<MixCandidate> {
        val picked = mutableListOf<MixCandidate>()
        val perArtistCount = mutableMapOf<String, Int>()
        var total = 0L
        for (c in ordered) {
            if (total >= low) break
            val a = artistKey(c)
            if ((perArtistCount[a] ?: 0) >= perArtist) continue
            if (total + c.durationMs > high) continue
            picked += c
            perArtistCount[a] = (perArtistCount[a] ?: 0) + 1
            total += c.durationMs
        }
        return picked
    }

    /**
     * If we are still outside the window, try to add one more track or swap a single track
     * for an unused one so that the total lands as close to [targetMs] as possible.
     */
    private fun fitWindow(
        picked: List<MixCandidate>,
        ordered: List<MixCandidate>,
        low: Long,
        high: Long,
    ): List<MixCandidate> {
        val total = picked.sumOf { it.durationMs }
        if (total in low..high) return picked
        val pickedIds = picked.map { it.id }.toSet()
        val unused = ordered.filter { it.id !in pickedIds }
        val counts = picked.groupingBy { artistKey(it) }.eachCount()

        fun allowed(add: MixCandidate, remove: MixCandidate?): Boolean {
            val a = artistKey(add)
            val current = (counts[a] ?: 0) - if (remove != null && artistKey(remove) == a) 1 else 0
            return current < maxPerArtist
        }

        // 1) add a single track
        unused.filter { total + it.durationMs in low..high && allowed(it, null) }
            .minByOrNull { abs(total + it.durationMs - targetMs) }
            ?.let { return picked + it }

        // 2) swap one track
        var best: Pair<Int, MixCandidate>? = null
        var bestDiff = Long.MAX_VALUE
        picked.forEachIndexed { i, out ->
            for (inc in unused) {
                val t = total - out.durationMs + inc.durationMs
                if (t !in low..high || !allowed(inc, out)) continue
                val diff = abs(t - targetMs)
                if (diff < bestDiff) {
                    bestDiff = diff; best = i to inc
                }
            }
        }
        best?.let { (i, inc) -> return picked.toMutableList().also { it[i] = inc } }
        return picked
    }

    /** Reorders so the same artist never plays twice in a row (when possible). */
    fun spreadArtists(tracks: List<MixCandidate>): List<MixCandidate> {
        val remaining = tracks.toMutableList()
        val result = mutableListOf<MixCandidate>()
        while (remaining.isNotEmpty()) {
            val last = result.lastOrNull()?.let(::artistKey)
            // prefer the artist with the most remaining tracks to avoid getting stuck at the end
            val counts = remaining.groupingBy { artistKey(it) }.eachCount()
            val next = remaining
                .filter { artistKey(it) != last }
                .maxByOrNull { counts[artistKey(it)] ?: 0 }
                ?: remaining.first()
            // keep the original (random) order among equal candidates
            val idx = remaining.indexOfFirst {
                artistKey(it) == artistKey(next) && artistKey(it) != last
            }.takeIf { it >= 0 } ?: remaining.indexOf(next)
            result += remaining.removeAt(idx)
        }
        return result
    }

    private fun artistKey(c: MixCandidate) = c.artist.trim().lowercase()
}
