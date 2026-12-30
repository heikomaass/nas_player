package de.maass.nasmixes.ui.genres

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import de.maass.nasmixes.data.db.GenreStat
import de.maass.nasmixes.data.db.TrackDao
import de.maass.nasmixes.data.settings.SettingsRepository
import de.maass.nasmixes.work.MixRepository
import de.maass.nasmixes.work.SyncScheduler
import de.maass.nasmixes.work.SyncWorker
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class GenresViewModel @Inject constructor(
    trackDao: TrackDao,
    private val settings: SettingsRepository,
    private val mixes: MixRepository,
    private val scheduler: SyncScheduler,
) : ViewModel() {

    val genres: StateFlow<List<GenreStat>?> =
        trackDao.genreStats().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val selected: StateFlow<Set<String>> = settings.mix.map { it.selectedGenres }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptySet())

    val syncRunning = scheduler.state.map { it.running }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    fun toggle(genre: String) = viewModelScope.launch {
        val s = selected.value
        settings.setSelectedGenres(if (genre in s) s - genre else s + genre)
    }

    fun clear() = viewModelScope.launch { settings.setSelectedGenres(emptySet()) }

    fun regenerateAll() = scheduler.runNow(SyncWorker.MODE_FULL)

    fun scanLibrary() = scheduler.runNow(SyncWorker.MODE_SCAN)

    /** One-off mix from the current selection; kept until deleted (pinned). */
    fun createCustomMix(onCreated: (Long) -> Unit) = viewModelScope.launch {
        val genres = selected.value.toList()
        if (genres.isEmpty()) return@launch
        val id = mixes.createCustomMix(genres) ?: return@launch
        scheduler.runNow(SyncWorker.MODE_DOWNLOAD)
        onCreated(id)
    }
}
