package app.tunz.ui.navigation

import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.QueueMusic
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import app.tunz.core.Messenger
import app.tunz.player.PlayerConnection
import app.tunz.ui.components.MiniPlayer
import app.tunz.ui.screens.downloads.DownloadsScreen
import app.tunz.ui.screens.library.LibraryScreen
import app.tunz.ui.screens.player.PlayerScreen
import app.tunz.ui.screens.playlists.PlaylistDetailScreen
import app.tunz.ui.screens.playlists.PlaylistsScreen
import app.tunz.ui.screens.queue.QueueScreen
import app.tunz.ui.screens.search.SearchScreen
import app.tunz.ui.screens.search.SearchViewModel
import app.tunz.ui.screens.search.YoutubePlaylistScreen
import app.tunz.ui.screens.settings.SettingsScreen
import kotlinx.coroutines.flow.Flow
import kotlin.reflect.KClass

private data class Tab(val route: Any, val routeClass: KClass<*>, val label: String, val icon: ImageVector)

private val tabs = listOf(
    Tab(SearchRoute, SearchRoute::class, "Recherche", Icons.Default.Search),
    Tab(LibraryRoute, LibraryRoute::class, "Bibliothèque", Icons.Default.LibraryMusic),
    Tab(PlaylistsRoute, PlaylistsRoute::class, "Playlists", Icons.Default.QueueMusic),
    Tab(DownloadsRoute, DownloadsRoute::class, "Téléchargements", Icons.Default.Download),
)

@Composable
fun TunzRoot(
    messenger: Messenger,
    player: PlayerConnection,
    incomingLinks: Flow<String>,
    openDownloads: Flow<Unit>,
    openUpdates: Flow<Unit>,
    activeDownloads: Int,
) {
    val nav = rememberNavController()
    val snackbar = remember { SnackbarHostState() }
    val playerState by player.state.collectAsStateWithLifecycle()
    val progress by player.progress.collectAsStateWithLifecycle()
    val backStack by nav.currentBackStackEntryAsState()
    val destination = backStack?.destination
    val fullScreen = destination?.hierarchy?.any { it.hasRoute(PlayerRoute::class) || it.hasRoute(QueueRoute::class) } == true

    // Le ViewModel de recherche vit au niveau de l'activité pour recevoir les liens partagés
    val searchViewModel: SearchViewModel = hiltViewModel()

    LaunchedEffect(Unit) {
        messenger.messages.collect { m ->
            val result = snackbar.showSnackbar(m.text, actionLabel = m.actionLabel, withDismissAction = m.actionLabel == null, duration = SnackbarDuration.Short)
            if (result == SnackbarResult.ActionPerformed) m.action?.invoke()
        }
    }
    LaunchedEffect(Unit) {
        incomingLinks.collect { text ->
            nav.navigate(SearchRoute) {
                popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                launchSingleTop = true
            }
            searchViewModel.handleIncoming(text)
        }
    }
    LaunchedEffect(Unit) {
        openDownloads.collect {
            nav.navigate(DownloadsRoute) {
                popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                launchSingleTop = true
            }
        }
    }

    LaunchedEffect(Unit) { openUpdates.collect { nav.navigate(UpdateRoute) { launchSingleTop = true } } }

    fun goTab(tab: Tab) = nav.navigate(tab.route) {
        popUpTo(nav.graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            if (!fullScreen) {
                Column {
                    MiniPlayer(
                        state = playerState,
                        progress = progress,
                        onOpen = { nav.navigate(PlayerRoute) { launchSingleTop = true } },
                        onTogglePlay = player::togglePlay,
                        onNext = player::next,
                        onPrevious = player::previous,
                    )
                    NavigationBar {
                        tabs.forEach { tab ->
                            val selected = destination?.hierarchy?.any { it.hasRoute(tab.routeClass) } == true
                            NavigationBarItem(
                                selected = selected,
                                onClick = { goTab(tab) },
                                icon = {
                                    if (tab.route == DownloadsRoute && activeDownloads > 0) {
                                        BadgedBox(badge = { Badge { Text("$activeDownloads") } }) { Icon(tab.icon, tab.label) }
                                    } else Icon(tab.icon, tab.label)
                                },
                                label = { Text(tab.label, maxLines = 1, softWrap = false, style = androidx.compose.material3.MaterialTheme.typography.labelSmall) },
                            )
                        }
                    }
                }
            }
        },
        // Chaque écran gère la barre d'état (TopAppBar) ; la barre de navigation gère le bas
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
    ) { padding ->
        NavHost(nav, startDestination = SearchRoute, modifier = Modifier.fillMaxSize().padding(padding)) {
            composable<SearchRoute> {
                SearchScreen(
                    viewModel = searchViewModel,
                    onOpenPlaylist = { nav.navigate(YoutubePlaylistRoute(it)) },
                    onOpenSettings = { nav.navigate(SettingsRoute) },
                    onOpenUpdates = { nav.navigate(UpdateRoute) },
                )
            }
            composable<LibraryRoute> { LibraryScreen(hiltViewModel(), onOpenSettings = { nav.navigate(SettingsRoute) }) }
            composable<PlaylistsRoute> {
                PlaylistsScreen(hiltViewModel(), onOpen = { nav.navigate(PlaylistDetailRoute(it)) }, onOpenSettings = { nav.navigate(SettingsRoute) })
            }
            composable<DownloadsRoute> { DownloadsScreen(hiltViewModel(), onOpenSettings = { nav.navigate(SettingsRoute) }) }
            composable<SettingsRoute> { SettingsScreen(hiltViewModel(), onBack = { nav.popBackStack() }, onOpenUpdates = { nav.navigate(UpdateRoute) }) }
            composable<UpdateRoute> { app.tunz.ui.screens.settings.UpdateScreen(hiltViewModel(), onBack = { nav.popBackStack() }) }
            composable<PlaylistDetailRoute> {
                PlaylistDetailScreen(hiltViewModel(), onBack = { nav.popBackStack() }, onAddTracks = { nav.navigate(AddTracksRoute(it)) })
            }
            composable<AddTracksRoute> { app.tunz.ui.screens.playlists.AddTracksScreen(hiltViewModel(), onBack = { nav.popBackStack() }) }
            composable<YoutubePlaylistRoute> { YoutubePlaylistScreen(hiltViewModel(), onBack = { nav.popBackStack() }) }
            composable<PlayerRoute>(
                enterTransition = { slideInVertically { it } },
                exitTransition = { slideOutVertically { it } },
                popExitTransition = { slideOutVertically { it } },
            ) {
                PlayerScreen(hiltViewModel(), onClose = { nav.popBackStack() }, onOpenQueue = { nav.navigate(QueueRoute) })
            }
            composable<QueueRoute> { QueueScreen(hiltViewModel(), onBack = { nav.popBackStack() }) }
        }
    }
}
