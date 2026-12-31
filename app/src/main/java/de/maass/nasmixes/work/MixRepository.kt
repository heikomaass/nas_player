package de.maass.nasmixes.work

import de.maass.nasmixes.data.db.PlaylistDao
import de.maass.nasmixes.data.db.PlaylistEntity
import de.maass.nasmixes.data.db.PlaylistKind
import de.maass.nasmixes.data.db.TrackDao
import de.maass.nasmixes.data.db.TrackEntity
import de.maass.nasmixes.data.settings.MixSettings
import de.maass.nasmixes.domain.MixPlan
import de.maass.nasmixes.domain.MixCandidate
import de.maass.nasmixes.domain.MixGenerator
import de.maass.nasmixes.domain.mixCoverPaths
import de.maass.nasmixes.domain.mixSubtitle
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class MixRepository @Inject constructor(
    private val trackDao: TrackDao,
    private val playlistDao: PlaylistDao,
) {
    private val day = 24 * 60 * 60_000L

    suspend fun plan(settings: MixSettings): MixPlan = MixPlan.of(
        stats = trackDao.genreStats().first().map { it.genre to it.totalDurationMs },
        selected = settings.selectedGenres,
        noOwnMix = settings.noOwnMix,
        mixCount = settings.mixCount,
        combinedMix = settings.combinedMix,
    )

    /** Creates a new generation of automatic mixes (status PENDING). Returns the new playlist ids. */
    suspend fun generateMixes(settings: MixSettings, generation: Long): List<Long> {
        val plan = plan(settings)
        val genres = plan.genres
        val counts = plan.ownMixes
        val usedThisRound = mutableSetOf<String>()
        val ids = mutableListOf<Long>()
        // Round by round (all first mixes, then all second ones …), so the home carousel starts varied.
        // Tracks already used this round are pushed back, so "Dance Mix 2" differs from "Dance Mix".
        val rounds = counts.values.maxOrNull() ?: 0
        for (round in 1..rounds) {
            for (g in genres) {
                if ((counts[g] ?: 0) < round) continue
                val name = if (round == 1) "$g Mix" else "$g Mix $round"
                createMix(listOf(g), name, PlaylistKind.GENRE, generation, false, usedThisRound)?.let(ids::add)
            }
        }
        if (plan.combined) {
            createMix(genres, "Dein Mix", PlaylistKind.COMBINED, generation, false, usedThisRound)?.let(ids::add)
        }
        return ids
    }

    suspend fun createCustomMix(genres: List<String>): Long? {
        val gen = playlistDao.maxGeneration() + 1
        val name = if (genres.size == 1) "${genres.first()} Mix" else genres.take(3).joinToString(" · ")
        return createMix(genres, name, PlaylistKind.CUSTOM, gen, pinned = true, usedThisRound = mutableSetOf())
    }

    private suspend fun createMix(
        genres: List<String>,
        name: String,
        kind: PlaylistKind,
        generation: Long,
        pinned: Boolean,
        usedThisRound: MutableSet<String>,
    ): Long? {
        val now = System.currentTimeMillis()
        val pool = trackDao.tracksForGenres(genres)
        if (pool.isEmpty()) return null
        val byPath = pool.associateBy { it.path }
        val candidates = pool.map { t ->
            val age = now - t.lastMixedAt
            val recent = when {
                t.lastMixedAt == 0L -> 0
                age < 2 * day -> 2
                age < 7 * day -> 1
                else -> 0
            }
            MixCandidate(t.path, t.artist, t.durationMs, recent + if (t.path in usedThisRound) 3 else 0)
        }
        // Several genres ("Dein Mix", multi-genre one-off mixes): genres take turns, otherwise the
        // biggest genre would fill almost the whole hour.
        val picked = if (genres.size >= 2) {
            val groups = genres.map { g -> trackDao.tracksForGenres(listOf(g)).mapTo(HashSet()) { it.path } }
            MixGenerator().generateBalanced(candidates, groups)
        } else {
            MixGenerator().generate(candidates)
        }.mapNotNull { byPath[it.id] }
        if (picked.isEmpty()) return null
        usedThisRound += picked.map { it.path }
        trackDao.markMixed(picked.map { it.path }, now)

        val id = playlistDao.insertWithTracks(
            PlaylistEntity(
                name = name,
                subtitle = mixSubtitle(picked),
                genres = genres.joinToString("|"),
                kind = kind,
                createdAt = now,
                generation = generation,
                pinned = pinned,
                totalDurationMs = picked.sumOf { it.durationMs },
                trackCount = picked.size,
                coverPaths = mixCoverPaths(picked),
            ),
            picked.map { it.path },
        )
        return id
    }

}
