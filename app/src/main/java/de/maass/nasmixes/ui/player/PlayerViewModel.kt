package de.maass.nasmixes.ui.player

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import de.maass.nasmixes.work.LikesRepository
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class PlayerViewModel @Inject constructor(private val likes: LikesRepository) : ViewModel() {
    val likedPaths: StateFlow<Set<String>> =
        likes.likedPaths.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptySet())

    fun toggleLike(path: String) = viewModelScope.launch { likes.toggle(path) }
}
