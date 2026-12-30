package de.maass.nasmixes.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "tracks")
data class TrackEntity(
    /** Path inside the share (backslash separated) – stable identity of a track. */
    @PrimaryKey val path: String,
    val size: Long,
    val lastModified: Long,
    val title: String,
    val artist: String,
    val album: String,
    val genreRaw: String?,
    val durationMs: Long,
    val coverPath: String?,
    /** Absolute path of the downloaded copy, null if not on the device. */
    val localPath: String? = null,
    val lastMixedAt: Long = 0,
)

@Entity(
    tableName = "track_genres",
    primaryKeys = ["path", "genre"],
    indices = [Index("genre")],
)
data class TrackGenreEntity(val path: String, val genre: String)

enum class PlaylistStatus { PENDING, DOWNLOADING, READY, FAILED }

/**
 * GENRE/COMBINED: auto mixes, replaced on every refresh (unless pinned).
 * CUSTOM: one-off mixes the user created. LIKES: one persistent playlist per month of likes.
 */
enum class PlaylistKind { GENRE, COMBINED, CUSTOM, LIKES }

@Entity(tableName = "playlists")
data class PlaylistEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val subtitle: String,
    /** Genres joined with '|'. */
    val genres: String,
    val kind: PlaylistKind,
    val createdAt: Long,
    val generation: Long,
    val pinned: Boolean = false,
    val status: PlaylistStatus = PlaylistStatus.PENDING,
    val totalDurationMs: Long = 0,
    val trackCount: Int = 0,
    /** Up to four cover image paths joined with '|', for the collage. */
    val coverPaths: String = "",
    val downloadedCount: Int = 0,
) {
    val genreList get() = genres.split('|').filter { it.isNotBlank() }
    val coverList get() = coverPaths.split('|').filter { it.isNotBlank() }
}

@Entity(
    tableName = "playlist_tracks",
    primaryKeys = ["playlistId", "position"],
    indices = [Index("trackPath")],
)
data class PlaylistTrackEntity(val playlistId: Long, val position: Int, val trackPath: String)

data class GenreStat(val genre: String, val trackCount: Int, val totalDurationMs: Long)
