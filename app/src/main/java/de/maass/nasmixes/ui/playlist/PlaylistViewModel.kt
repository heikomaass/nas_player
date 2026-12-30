package de.maass.nasmixes.ui.playlist

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import de.maass.nasmixes.data.db.PlaylistDao
import de.maass.nasmixes.data.db.PlaylistEntity
import de.maass.nasmixes.data.db.PlaylistTrackEntity
import de.maass.nasmixes.data.db.TrackEntity
import de.maass.nasmixes.playback.PlayerConnection
import de.maass.nasmixes.ui.PlaylistRoute
import de.maass.nasmixes.work.Downloader
import de.maass.nasmixes.work.LikesRepository
import de.maass.nasmixes.work.PlaylistEditor
import de.maass.nasmixes.work.SyncScheduler
import de.maass.nasmixes.work.SyncWorker
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class PlaylistViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val playlistDao: PlaylistDao,
    private val player: PlayerConnection,
    private val downloader: Downloader,
    private val scheduler: SyncScheduler,
    private val editor: PlaylistEditor,
    private val likes: LikesRepository,
) : ViewModel() {
    private val id = savedState.toRoute<PlaylistRoute>().id

    val playlist: StateFlow<PlaylistEntity?> =
        playlistDao.byId(id).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    val tracks: StateFlow<List<TrackEntity>> =
        playlistDao.tracks(id).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val nowPlayingId = player.state
    val likedPaths: StateFlow<Set<String>> =
        likes.likedPaths.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptySet())

    fun toggleLike(track: TrackEntity) = viewModelScope.launch { likes.toggle(track.path) }

    fun play(index: Int = 0, shuffle: Boolean = false) = player.play(tracks.value, index, shuffle, source = id)

    /** Removes [track] from this mix; returns a token for [undoRemove]. */
    suspend fun removeTrack(track: TrackEntity): List<PlaylistTrackEntity> {
        val rows = editor.removeTrack(id, track.path)
        player.removeFromQueue(id, track.path)
        return rows
    }

    fun undoRemove(track: TrackEntity, rows: List<PlaylistTrackEntity>) = viewModelScope.launch {
        editor.restore(rows)
        player.reinsertIntoQueue(id, track, playlistDao.tracksOnce(id))
    }

    /** Called once the undo chance is gone: frees the downloaded file if nothing else uses it. */
    fun commitRemove() = viewModelScope.launch { editor.cleanupFiles() }

    fun togglePin() = viewModelScope.launch {
        playlist.value?.let { playlistDao.setPinned(it.id, !it.pinned) }
    }

    fun retryDownload() = scheduler.runNow(SyncWorker.MODE_DOWNLOAD)

    fun delete(onDone: () -> Unit) = viewModelScope.launch {
        playlistDao.delete(listOf(id))
        downloader.cleanup()
        onDone()
    }
}
