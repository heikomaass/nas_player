package de.maass.nasmixes.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface TrackDao {
    @Query("SELECT path, size, lastModified FROM tracks")
    suspend fun fingerprints(): List<TrackFingerprint>

    @Upsert
    suspend fun upsert(track: TrackEntity)

    @Query("DELETE FROM track_genres WHERE path = :path")
    suspend fun clearGenres(path: String)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertGenres(genres: List<TrackGenreEntity>)

    @Transaction
    suspend fun upsertWithGenres(track: TrackEntity, genres: List<String>) {
        upsert(track)
        clearGenres(track.path)
        insertGenres(genres.map { TrackGenreEntity(track.path, it) })
    }

    /** Removes tracks that vanished from the share, unless a playlist still references them. */
    @Query(
        """DELETE FROM tracks WHERE path IN (:paths)
           AND path NOT IN (SELECT trackPath FROM playlist_tracks)"""
    )
    suspend fun deleteUnreferenced(paths: List<String>)

    @Query("DELETE FROM track_genres WHERE path NOT IN (SELECT path FROM tracks)")
    suspend fun deleteOrphanGenres()

    @Query(
        """SELECT g.genre AS genre, COUNT(*) AS trackCount, SUM(t.durationMs) AS totalDurationMs
           FROM track_genres g JOIN tracks t ON t.path = g.path
           GROUP BY g.genre ORDER BY trackCount DESC"""
    )
    fun genreStats(): Flow<List<GenreStat>>

    @Query(
        """SELECT DISTINCT t.* FROM tracks t JOIN track_genres g ON g.path = t.path
           WHERE g.genre IN (:genres)"""
    )
    suspend fun tracksForGenres(genres: List<String>): List<TrackEntity>

    @Query("SELECT COUNT(*) FROM tracks")
    fun count(): Flow<Int>

    @Query("SELECT * FROM tracks WHERE path = :path")
    suspend fun byPath(path: String): TrackEntity?

    @Query("UPDATE tracks SET localPath = :localPath WHERE path = :path")
    suspend fun setLocalPath(path: String, localPath: String?)

    @Query("UPDATE tracks SET lastMixedAt = :at WHERE path IN (:paths)")
    suspend fun markMixed(paths: List<String>, at: Long)

    @Query("SELECT * FROM tracks WHERE localPath IS NOT NULL AND path NOT IN (SELECT trackPath FROM playlist_tracks)")
    suspend fun downloadedButUnused(): List<TrackEntity>

    @Query("SELECT localPath FROM tracks WHERE localPath IS NOT NULL")
    suspend fun allLocalPaths(): List<String>
}

data class TrackFingerprint(val path: String, val size: Long, val lastModified: Long)

@Dao
interface PlaylistDao {
    @Query("SELECT * FROM playlists ORDER BY pinned DESC, kind, createdAt DESC")
    fun all(): Flow<List<PlaylistEntity>>

    @Query("SELECT * FROM playlists WHERE id = :id")
    fun byId(id: Long): Flow<PlaylistEntity?>

    @Query("SELECT * FROM playlists WHERE status != 'READY'")
    suspend fun notReady(): List<PlaylistEntity>

    @Query("SELECT * FROM playlists WHERE status = 'READY' AND pinned = 0 AND kind IN ('GENRE', 'COMBINED') AND generation < :generation")
    suspend fun replaceable(generation: Long): List<PlaylistEntity>

    @Query("SELECT COALESCE(MAX(generation), 0) FROM playlists")
    suspend fun maxGeneration(): Long

    @Insert
    suspend fun insert(p: PlaylistEntity): Long

    @Insert
    suspend fun insertTracks(tracks: List<PlaylistTrackEntity>)

    @Transaction
    suspend fun insertWithTracks(p: PlaylistEntity, trackPaths: List<String>): Long {
        val id = insert(p)
        insertTracks(trackPaths.mapIndexed { i, path -> PlaylistTrackEntity(id, i, path) })
        return id
    }

    @Query("UPDATE playlists SET status = :status, downloadedCount = :downloaded WHERE id = :id")
    suspend fun setStatus(id: Long, status: PlaylistStatus, downloaded: Int)

    @Query("UPDATE playlists SET pinned = :pinned WHERE id = :id")
    suspend fun setPinned(id: Long, pinned: Boolean)

    @Query("DELETE FROM playlist_tracks WHERE playlistId IN (:ids)")
    suspend fun deleteTracksOf(ids: List<Long>)

    @Query("DELETE FROM playlists WHERE id IN (:ids)")
    suspend fun deleteIds(ids: List<Long>)

    // ---- likes: a track is "liked" while it is in any LIKES playlist ----

    @Query(
        """SELECT DISTINCT pt.trackPath FROM playlist_tracks pt JOIN playlists p ON p.id = pt.playlistId
           WHERE p.kind = 'LIKES'"""
    )
    fun likedPaths(): Flow<List<String>>

    @Query(
        """SELECT DISTINCT pt.playlistId FROM playlist_tracks pt JOIN playlists p ON p.id = pt.playlistId
           WHERE p.kind = 'LIKES' AND pt.trackPath = :path"""
    )
    suspend fun likesPlaylistsContaining(path: String): List<Long>

    @Query("SELECT * FROM playlists WHERE kind = 'LIKES' AND createdAt >= :from AND createdAt < :until ORDER BY createdAt LIMIT 1")
    suspend fun likesPlaylistBetween(from: Long, until: Long): PlaylistEntity?

    @Query("SELECT COALESCE(MIN(position), 0) FROM playlist_tracks WHERE playlistId = :id")
    suspend fun minPosition(id: Long): Int

    @Query("DELETE FROM playlists WHERE kind = 'LIKES' AND id NOT IN (SELECT DISTINCT playlistId FROM playlist_tracks)")
    suspend fun deleteEmptyLikes()

    @Query("SELECT COUNT(*) FROM playlist_tracks WHERE playlistId = :id")
    suspend fun trackCountOf(id: Long): Int

    @Query("SELECT * FROM playlist_tracks WHERE playlistId = :id AND trackPath = :path")
    suspend fun entriesOf(id: Long, path: String): List<PlaylistTrackEntity>

    @Query("DELETE FROM playlist_tracks WHERE playlistId = :id AND trackPath = :path")
    suspend fun deleteEntries(id: Long, path: String)

    @Query(
        """UPDATE playlists SET trackCount = :count, totalDurationMs = :durationMs, coverPaths = :covers,
           subtitle = :subtitle, downloadedCount = :downloaded WHERE id = :id"""
    )
    suspend fun updateSummary(id: Long, count: Int, durationMs: Long, covers: String, subtitle: String, downloaded: Int)

    @Transaction
    suspend fun delete(ids: List<Long>) {
        if (ids.isEmpty()) return
        deleteTracksOf(ids); deleteIds(ids)
    }

    @Query(
        """SELECT t.* FROM playlist_tracks pt JOIN tracks t ON t.path = pt.trackPath
           WHERE pt.playlistId = :id ORDER BY pt.position"""
    )
    fun tracks(id: Long): Flow<List<TrackEntity>>

    @Query(
        """SELECT t.* FROM playlist_tracks pt JOIN tracks t ON t.path = pt.trackPath
           WHERE pt.playlistId = :id ORDER BY pt.position"""
    )
    suspend fun tracksOnce(id: Long): List<TrackEntity>

    /** Random downloaded tracks for the "Quick picks" shelf. */
    @Query(
        """SELECT * FROM tracks WHERE localPath IS NOT NULL
           AND path IN (SELECT pt.trackPath FROM playlist_tracks pt JOIN playlists p ON p.id = pt.playlistId WHERE p.status = 'READY')
           ORDER BY RANDOM() LIMIT :limit"""
    )
    suspend fun quickPicks(limit: Int): List<TrackEntity>
}
