package de.maass.nasmixes.work

import androidx.room.withTransaction
import de.maass.nasmixes.data.db.AppDatabase
import de.maass.nasmixes.data.db.PlaylistDao
import de.maass.nasmixes.data.db.PlaylistEntity
import de.maass.nasmixes.data.db.PlaylistKind
import de.maass.nasmixes.data.db.PlaylistStatus
import de.maass.nasmixes.data.db.PlaylistTrackEntity
import de.maass.nasmixes.data.db.TrackDao
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Likes live in one persistent playlist per calendar month ("Likes Dezember 2026").
 * A track counts as liked while it is in any of them; unliking removes it from all.
 * These playlists are never replaced by a refresh and keep their files on the device.
 */
@Singleton
class LikesRepository @Inject constructor(
    private val db: AppDatabase,
    private val playlistDao: PlaylistDao,
    private val trackDao: TrackDao,
    private val editor: PlaylistEditor,
) {
    val likedPaths: Flow<Set<String>> = playlistDao.likedPaths().map { it.toSet() }.distinctUntilChanged()

    suspend fun isLiked(path: String): Boolean = playlistDao.likesPlaylistsContaining(path).isNotEmpty()

    /** Likes or unlikes the track; returns the new state. */
    suspend fun toggle(path: String): Boolean = if (isLiked(path)) { unlike(path); false } else like(path)

    suspend fun like(path: String, now: Long = System.currentTimeMillis()): Boolean = db.withTransaction {
        if (trackDao.byPath(path) == null) return@withTransaction false
        if (isLiked(path)) return@withTransaction true
        val playlistId = monthPlaylist(now)
        // newest like on top: positions grow downwards
        val position = playlistDao.minPosition(playlistId) - 1
        playlistDao.insertTracks(listOf(PlaylistTrackEntity(playlistId, position, path)))
        editor.refreshSummary(playlistId)
        true
    }

    suspend fun unlike(path: String) = db.withTransaction {
        for (id in playlistDao.likesPlaylistsContaining(path)) {
            playlistDao.deleteEntries(id, path)
            // a month without likes is gone; otherwise keep its summary current
            if (playlistDao.trackCountOf(id) == 0) playlistDao.delete(listOf(id)) else editor.refreshSummary(id)
        }
    }

    private suspend fun monthPlaylist(now: Long): Long {
        val zone = ZoneId.systemDefault()
        val month = java.time.Instant.ofEpochMilli(now).atZone(zone).toLocalDate().withDayOfMonth(1)
        val from = month.atStartOfDay(zone).toInstant().toEpochMilli()
        val until = month.plusMonths(1).atStartOfDay(zone).toInstant().toEpochMilli()
        playlistDao.likesPlaylistBetween(from, until)?.let { return it.id }
        return playlistDao.insert(
            PlaylistEntity(
                name = "Likes ${monthName(month)}",
                subtitle = "",
                genres = "",
                kind = PlaylistKind.LIKES,
                createdAt = now,
                generation = 0,
                status = PlaylistStatus.READY,
            )
        )
    }

    private fun monthName(month: LocalDate): String =
        month.month.getDisplayName(TextStyle.FULL_STANDALONE, Locale.GERMAN) + " " + month.year
}
