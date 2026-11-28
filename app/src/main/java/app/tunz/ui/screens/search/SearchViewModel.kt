package app.tunz.ui.screens.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.tunz.core.ErrorMessages
import app.tunz.core.YoutubeLink
import app.tunz.core.YoutubeLinks
import app.tunz.data.db.DownloadEntity
import app.tunz.data.download.DownloadRepository
import app.tunz.data.library.TrackRepository
import app.tunz.data.youtube.SearchFilter
import app.tunz.data.youtube.SearchItem
import app.tunz.data.youtube.YoutubeRepository
import app.tunz.ui.TrackActions
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.schabi.newpipe.extractor.Page
import javax.inject.Inject

data class SearchUiState(
    val query: String = "",
    val submittedQuery: String = "",
    val filter: SearchFilter = SearchFilter.VIDEOS,
    val results: List<SearchItem> = emptyList(),
    val loading: Boolean = false,
    val loadingMore: Boolean = false,
    val error: String? = null,
    val suggestions: List<String> = emptyList(),
    val hasMore: Boolean = false,
)

@OptIn(FlowPreview::class)
@HiltViewModel
class SearchViewModel @Inject constructor(
    private val youtube: YoutubeRepository,
    tracks: TrackRepository,
    downloads: DownloadRepository,
    val actions: TrackActions,
    updates: app.tunz.data.update.AppUpdateChecker,
) : ViewModel() {
    /** Version disponible sur GitHub (bandeau en haut de la recherche), ou null. */
    val availableUpdate: StateFlow<String?> = updates.state
        .map { (it as? app.tunz.data.update.UpdateState.Available)?.release?.version }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)


    private val _state = MutableStateFlow(SearchUiState())
    val state: StateFlow<SearchUiState> = _state.asStateFlow()

    val history = youtube.history.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val downloadedIds = tracks.downloadedIds.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptySet())
    val downloads: StateFlow<Map<String, DownloadEntity>> = downloads.active.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    private val _openPlaylist = Channel<String>(Channel.BUFFERED)
    val openPlaylist = _openPlaylist.receiveAsFlow()

    private var nextPage: Page? = null
    private var searchJob: Job? = null
    private val queryFlow = MutableStateFlow("")

    init {
        viewModelScope.launch {
            queryFlow.debounce(250).distinctUntilChanged().collect { q ->
                val s = if (q.length >= 2 && YoutubeLinks.parse(q) == null) youtube.suggestions(q) else emptyList()
                _state.update { it.copy(suggestions = s) }
            }
        }
    }

    fun onQueryChange(q: String) {
        _state.update { it.copy(query = q) }
        queryFlow.value = q
    }

    fun setFilter(filter: SearchFilter) {
        if (filter == _state.value.filter) return
        _state.update { it.copy(filter = filter) }
        if (_state.value.submittedQuery.isNotBlank()) search(_state.value.submittedQuery)
    }

    /** Texte partagé depuis une autre app (lien YouTube) ou collé dans la barre. */
    fun handleIncoming(text: String) {
        onQueryChange(text)
        search(text)
    }

    fun search(raw: String = _state.value.query) {
        val q = raw.trim()
        if (q.isEmpty()) return
        searchJob?.cancel()
        _state.update { it.copy(query = q, submittedQuery = q, suggestions = emptyList(), error = null, loading = true, results = emptyList(), hasMore = false) }
        searchJob = viewModelScope.launch {
            try {
                when (val link = YoutubeLinks.parse(q)) {
                    is YoutubeLink.Video -> {
                        val video = youtube.video(link.id)
                        nextPage = null
                        _state.update { it.copy(loading = false, results = listOf(video)) }
                    }
                    is YoutubeLink.Playlist -> {
                        _state.update { it.copy(loading = false) }
                        _openPlaylist.send(link.id)
                    }
                    null -> {
                        youtube.addToHistory(q)
                        val page = youtube.search(q, _state.value.filter)
                        nextPage = page.nextPage
                        _state.update { it.copy(loading = false, results = page.items, hasMore = page.nextPage != null, error = if (page.items.isEmpty()) "Aucun résultat pour « $q »." else null) }
                    }
                }
            } catch (t: Throwable) {
                if (t is kotlinx.coroutines.CancellationException) throw t
                _state.update { it.copy(loading = false, error = ErrorMessages.from(t)) }
            }
        }
    }

    fun loadMore() {
        val s = _state.value
        val page = nextPage ?: return
        if (s.loadingMore || s.loading || s.submittedQuery.isBlank()) return
        _state.update { it.copy(loadingMore = true) }
        viewModelScope.launch {
            try {
                val more = youtube.searchMore(s.submittedQuery, s.filter, page)
                nextPage = more.nextPage
                _state.update { st ->
                    val keys = st.results.map { it.key }.toHashSet()
                    st.copy(loadingMore = false, results = st.results + more.items.filter { it.key !in keys }, hasMore = more.nextPage != null)
                }
            } catch (t: Throwable) {
                // L'erreur de pagination n'est pas bloquante : on arrête simplement de charger
                _state.update { it.copy(loadingMore = false, hasMore = false) }
            }
        }
    }

    fun clear() {
        searchJob?.cancel()
        nextPage = null
        _state.update { SearchUiState(filter = it.filter) }
        queryFlow.value = ""
    }

    fun removeHistory(q: String) = viewModelScope.launch { youtube.removeFromHistory(q) }
    fun clearHistory() = viewModelScope.launch { youtube.clearHistory() }

    fun videos(): List<SearchItem.Video> = _state.value.results.filterIsInstance<SearchItem.Video>()
}
