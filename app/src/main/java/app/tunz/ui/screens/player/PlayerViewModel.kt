package app.tunz.ui.screens.player

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.tunz.data.db.DownloadEntity
import app.tunz.data.db.TrackEntity
import app.tunz.data.download.DownloadRepository
import app.tunz.data.library.TrackRepository
import app.tunz.player.SleepState
import app.tunz.ui.TrackActions
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class PlayerViewModel @Inject constructor(
    val actions: TrackActions,
    tracks: TrackRepository,
    downloads: DownloadRepository,
) : ViewModel() {
    val player = actions.player
    val state = player.state
    val progress = player.progress
    val sleep: StateFlow<SleepState> = player.sleepTimer.state

    /** Morceau de la bibliothèque correspondant au morceau en cours (s'il est téléchargé). */
    val localTrack: StateFlow<TrackEntity?> = state.map { it.current?.videoId }.distinctUntilChanged()
        .flatMapLatest { id -> if (id == null) flowOf(null) else tracks.observe(id) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val currentDownload: StateFlow<DownloadEntity?> = combine(state.map { it.current?.videoId }.distinctUntilChanged(), downloads.active) { id, map ->
        id?.let { map[it] }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    fun startSleep(minutes: Int) = player.sleepTimer.startMinutes(minutes)
    fun sleepEndOfTrack() = player.sleepTimer.startEndOfTrack()
    fun cancelSleep() = player.sleepTimer.cancel()
}
