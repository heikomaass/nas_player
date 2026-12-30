package de.maass.nasmixes.work

import androidx.room.withTransaction
import de.maass.nasmixes.data.db.AppDatabase
import de.maass.nasmixes.data.db.PlaylistDao
import de.maass.nasmixes.data.db.PlaylistTrackEntity
import de.maass.nasmixes.domain.mixCoverPaths
import de.maass.nasmixes.domain.mixSubtitle
import javax.inject.Inject
import javax.inject.Singleton

/** Removing (and restoring) single tracks of a mix, keeping its summary fields in sync. */
@Singleton
class PlaylistEditor @Inject constructor(
    private val db: AppDatabase,
    private val playlistDao: PlaylistDao,
    private val downloader: Downloader,
) {
    /** Returns the removed rows, so the removal can be undone with [restore]. */
    suspend fun removeTrack(playlistId: Long, trackPath: String): List<PlaylistTrackEntity> =
        db.withTransaction {
            val removed = playlistDao.entriesOf(playlistId, trackPath)
            playlistDao.deleteEntries(playlistId, trackPath)
            refreshSummary(playlistId)
            removed
        }

    /** Puts the rows back at their old positions (positions are left as gaps on removal). */
    suspend fun restore(rows: List<PlaylistTrackEntity>) {
        if (rows.isEmpty()) return
        db.withTransaction {
            playlistDao.insertTracks(rows)
            refreshSummary(rows.first().playlistId)
        }
    }

    /** Deletes downloaded files that no mix references anymore. */
    suspend fun cleanupFiles() {
        // a likes month whose last track was removed disappears
        playlistDao.deleteEmptyLikes()
        downloader.cleanup()
    }

    suspend fun refreshSummary(playlistId: Long) {
        val tracks = playlistDao.tracksOnce(playlistId)
        playlistDao.updateSummary(
            id = playlistId,
            count = tracks.size,
            durationMs = tracks.sumOf { it.durationMs },
            covers = mixCoverPaths(tracks),
            subtitle = mixSubtitle(tracks),
            downloaded = tracks.count { it.localPath != null },
        )
    }
}
