package de.maass.nasmixes.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import de.maass.nasmixes.data.db.PlaylistDao
import de.maass.nasmixes.data.db.PlaylistEntity
import de.maass.nasmixes.data.db.PlaylistStatus
import de.maass.nasmixes.data.db.TrackEntity
import de.maass.nasmixes.data.settings.SettingsRepository
import de.maass.nasmixes.playback.PlayerConnection
import de.maass.nasmixes.work.SyncScheduler
import de.maass.nasmixes.work.SyncState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class HomeViewModel @Inject constructor(
    private val playlistDao: PlaylistDao,
    settings: SettingsRepository,
    private val scheduler: SyncScheduler,
    private val player: PlayerConnection,
) : ViewModel() {

    val playlists: StateFlow<List<PlaylistEntity>?> =
        playlistDao.all().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val configured: StateFlow<Boolean?> = settings.smb.map { it.isConfigured }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val sync: StateFlow<SyncState> = scheduler.state
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), SyncState())

    private val _quickPicks = MutableStateFlow<List<TrackEntity>>(emptyList())
    val quickPicks: StateFlow<List<TrackEntity>> = _quickPicks

    init {
        viewModelScope.launch {
            playlistDao.all()
                .map { list -> list.filter { it.status == PlaylistStatus.READY }.map { it.id } }
                .distinctUntilChanged()
                .collect { _quickPicks.value = playlistDao.quickPicks(16) }
        }
    }

    fun refreshNow() = scheduler.runNow()

    fun play(playlist: PlaylistEntity, shuffle: Boolean = false) = viewModelScope.launch {
        player.play(playlistDao.tracksOnce(playlist.id), 0, shuffle)
    }

    fun playQuickPick(index: Int) = player.play(_quickPicks.value, index)
}
