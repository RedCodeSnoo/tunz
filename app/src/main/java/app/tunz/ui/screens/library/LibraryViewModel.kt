package app.tunz.ui.screens.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.tunz.core.Messenger
import app.tunz.data.db.TrackEntity
import app.tunz.data.library.TrackRepository
import app.tunz.data.settings.LibrarySort
import app.tunz.data.settings.SettingsRepository
import app.tunz.ui.TrackActions
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.text.Normalizer
import javax.inject.Inject

enum class LibraryView(val label: String) {
    ALL("Tous"),
    ARTISTS("Artistes"),
    FAVORITES("Favoris"),
    MOST_PLAYED("Plus écoutés"),
    RECENT("Récents"),
}

data class ArtistGroup(val name: String, val count: Int, val artwork: String?)

data class LibraryStats(val count: Int = 0, val totalSec: Long = 0, val totalBytes: Long = 0)

data class LibraryUiState(
    val view: LibraryView = LibraryView.ALL,
    val filter: String = "",
    val artist: String? = null,
    val sort: LibrarySort = LibrarySort.DATE_ADDED,
    val tracks: List<TrackEntity> = emptyList(),
    val artists: List<ArtistGroup> = emptyList(),
    val stats: LibraryStats = LibraryStats(),
    val selection: Set<String> = emptySet(),
    val loaded: Boolean = false,
)

private data class Controls(val view: LibraryView, val filter: String, val artist: String?)

@HiltViewModel
class LibraryViewModel @Inject constructor(
    private val repo: TrackRepository,
    private val settings: SettingsRepository,
    private val messenger: Messenger,
    val actions: TrackActions,
) : ViewModel() {

    private val controls = MutableStateFlow(Controls(LibraryView.ALL, "", null))
    private val selection = MutableStateFlow<Set<String>>(emptySet())
    private val _rescanning = MutableStateFlow(false)
    val rescanning: StateFlow<Boolean> = _rescanning.asStateFlow()

    private fun source(view: LibraryView): Flow<List<TrackEntity>> = when (view) {
        LibraryView.FAVORITES -> repo.favorites
        LibraryView.MOST_PLAYED -> repo.mostPlayed
        LibraryView.RECENT -> repo.recent
        else -> repo.tracks
    }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val state: StateFlow<LibraryUiState> = combine(
        controls.flatMapLatest { c -> source(c.view).map { c to it } },
        repo.tracks,
        settings.settings.map { it.librarySort },
        selection,
    ) { (c, list), all, sort, sel ->
        val needle = normalize(c.filter)
        var shown = list
        if (c.artist != null) shown = shown.filter { it.artist.equals(c.artist, ignoreCase = true) }
        if (needle.isNotEmpty()) shown = shown.filter { normalize(it.title).contains(needle) || normalize(it.artist).contains(needle) }
        // Les vues « plus écoutés » et « récents » gardent leur ordre propre
        if (c.view == LibraryView.ALL || c.view == LibraryView.FAVORITES || c.view == LibraryView.ARTISTS) shown = sortTracks(shown, sort)
        val artists = if (c.view == LibraryView.ARTISTS && c.artist == null) {
            all.groupBy { it.artist.trim() }
                .map { (name, t) -> ArtistGroup(name, t.size, t.firstOrNull { it.artworkModel != null }?.artworkModel) }
                .filter { needle.isEmpty() || normalize(it.name).contains(needle) }
                .sortedBy { it.name.lowercase() }
        } else emptyList()
        LibraryUiState(
            view = c.view,
            filter = c.filter,
            artist = c.artist,
            sort = sort,
            tracks = shown,
            artists = artists,
            stats = LibraryStats(all.size, all.sumOf { it.durationSec }, all.sumOf { it.sizeBytes }),
            selection = sel.intersect(all.map { it.videoId }.toSet()),
            loaded = true,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), LibraryUiState())

    private fun sortTracks(list: List<TrackEntity>, sort: LibrarySort): List<TrackEntity> = when (sort) {
        LibrarySort.DATE_ADDED -> list.sortedByDescending { it.addedAt }
        LibrarySort.TITLE -> list.sortedBy { normalize(it.title) }
        LibrarySort.ARTIST -> list.sortedWith(compareBy<TrackEntity> { normalize(it.artist) }.thenBy { normalize(it.title) })
        LibrarySort.DURATION -> list.sortedBy { it.durationSec }
        LibrarySort.PLAY_COUNT -> list.sortedByDescending { it.playCount }
    }

    private fun normalize(s: String): String =
        Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "").trim()

    fun setView(v: LibraryView) = controls.update { it.copy(view = v, artist = null) }
    fun setFilter(f: String) = controls.update { it.copy(filter = f) }
    fun openArtist(name: String?) = controls.update { it.copy(artist = name, filter = "") }
    fun setSort(s: LibrarySort) = viewModelScope.launch { settings.setLibrarySort(s) }

    fun toggleSelect(id: String) = selection.update { if (id in it) it - id else it + id }
    fun selectAll() = selection.update { state.value.tracks.map { t -> t.videoId }.toSet() }
    fun clearSelection() = selection.update { emptySet() }

    fun selectedTracks(): List<TrackEntity> {
        val sel = state.value.selection
        return state.value.tracks.filter { it.videoId in sel }
    }

    fun deleteSelected() {
        val ids = state.value.selection.toList()
        actions.delete(ids) { clearSelection() }
    }

    fun rescan(onNeedPermission: () -> Unit) {
        if (_rescanning.value) return
        viewModelScope.launch {
            _rescanning.value = true
            try {
                val removed = repo.syncWithStorage()
                val added = repo.rescan()
                messenger.show(
                    buildString {
                        append(if (added == 0) "Aucun nouveau morceau trouvé" else "$added morceau(x) retrouvé(s)")
                        if (removed > 0) append(" · $removed retiré(s) (fichier absent)")
                    }
                )
            } catch (e: SecurityException) {
                onNeedPermission()
            } catch (t: Throwable) {
                messenger.error(t)
            } finally {
                _rescanning.value = false
            }
        }
    }
}
