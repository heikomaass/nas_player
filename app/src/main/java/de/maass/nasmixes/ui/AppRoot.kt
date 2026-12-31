package de.maass.nasmixes.ui

import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import de.maass.nasmixes.ui.player.PlayerViewModel
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.activity.BackEventCompat
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Category
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import de.maass.nasmixes.playback.PlayerConnection
import de.maass.nasmixes.ui.genres.GenresScreen
import de.maass.nasmixes.ui.home.HomeScreen
import de.maass.nasmixes.ui.player.FullPlayer
import de.maass.nasmixes.ui.player.MiniPlayer
import de.maass.nasmixes.ui.playlist.PlaylistScreen
import de.maass.nasmixes.ui.settings.SettingsScreen
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlin.reflect.KClass

private data class Tab(val route: Any, val cls: KClass<*>, val label: String, val icon: ImageVector, val selectedIcon: ImageVector)

private val tabs = listOf(
    Tab(HomeRoute, HomeRoute::class, "Start", Icons.Outlined.Home, Icons.Rounded.Home),
    Tab(GenresRoute, GenresRoute::class, "Genres", Icons.Outlined.Category, Icons.Rounded.Category),
    Tab(SettingsRoute, SettingsRoute::class, "Einstellungen", Icons.Outlined.Settings, Icons.Rounded.Settings),
)

@Composable
fun AppRoot(player: PlayerConnection, openPlayerSignal: Int) {
    val nav = rememberNavController()
    val backStack by nav.currentBackStackEntryAsState()
    val playerState by player.state.collectAsStateWithLifecycle()
    var playerOpen by rememberSaveable { mutableStateOf(false) }
    var backProgress by remember { mutableFloatStateOf(0f) }
    val playerVm: PlayerViewModel = hiltViewModel()
    val likedPaths by playerVm.likedPaths.collectAsStateWithLifecycle()
    // Swipe-down-to-dismiss offset of the full player, in px.
    var dragOffset by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(playerOpen) { if (playerOpen) dragOffset = 0f }

    LaunchedEffect(openPlayerSignal) { if (openPlayerSignal > 0 && playerState.hasMedia) playerOpen = true }
    LaunchedEffect(playerState.hasMedia) { if (!playerState.hasMedia) playerOpen = false }

    fun navigateTab(route: Any) = nav.navigate(route) {
        popUpTo(nav.graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }

    Box(Modifier.fillMaxSize()) {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            bottomBar = {
                Column {
                    if (playerState.hasMedia) {
                        MiniPlayer(playerState, player, onOpen = { playerOpen = true })
                    }
                    NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest) {
                        tabs.forEach { tab ->
                            val selected = backStack?.destination?.hasRoute(tab.cls) == true
                            NavigationBarItem(
                                selected = selected,
                                // Tapping a tab that is already in the back stack (e.g. "Start" while a mix
                                // is open on top of it) returns to that tab instead of doing nothing.
                                onClick = { if (!nav.popBackStack(tab.route, inclusive = false)) navigateTab(tab.route) },
                                icon = { Icon(if (selected) tab.selectedIcon else tab.icon, null) },
                                label = { Text(tab.label) },
                            )
                        }
                    }
                }
            },
        ) { padding ->
            NavHost(nav, startDestination = HomeRoute, modifier = Modifier.fillMaxSize()) {
                composable<HomeRoute> {
                    HomeScreen(
                        contentPadding = padding,
                        onOpenPlaylist = { nav.navigate(PlaylistRoute(it)) },
                        onOpenSettings = { navigateTab(SettingsRoute) },
                    )
                }
                composable<GenresRoute> {
                    GenresScreen(padding, onMixCreated = { nav.navigate(PlaylistRoute(it)) })
                }
                composable<SettingsRoute> { SettingsScreen(padding, onBack = null) }
                composable<PlaylistRoute> { PlaylistScreen(padding, onBack = { nav.popBackStack() }) }
            }
        }

        // Full-screen player sheet. Predictive back shrinks it along with the gesture (Android 14+).
        // Composed only while the player is open: the back dispatcher asks the most recently added
        // callback first, so this must be (re)added on opening. Otherwise the NavHost, which
        // re-registers its own callback when navigating, would win and pop the screen *behind*
        // the player (e.g. the mix view) instead of closing the player.
        if (playerOpen) PredictiveBackHandler { events: Flow<BackEventCompat> ->
            try {
                events.collect { backProgress = it.progress }
                playerOpen = false
            } catch (e: CancellationException) {
                throw e
            } finally {
                backProgress = 0f
            }
        }
        AnimatedVisibility(
            visible = playerOpen && playerState.hasMedia,
            enter = slideInVertically(initialOffsetY = { it }) + fadeIn(),
            exit = slideOutVertically(targetOffsetY = { it }) + fadeOut(),
        ) {
            val p = backProgress
            var height by remember { mutableIntStateOf(1) }
            val currentId = playerState.currentId
            FullPlayer(
                playerState,
                player,
                onCollapse = { playerOpen = false },
                liked = currentId != null && currentId in likedPaths,
                onToggleLike = { currentId?.let(playerVm::toggleLike) },
                modifier = Modifier
                    .onSizeChanged { height = it.height }
                    .draggable(
                        orientation = Orientation.Vertical,
                        state = rememberDraggableState { delta ->
                            dragOffset = (dragOffset + delta).coerceAtLeast(0f)
                        },
                        onDragStopped = { velocity ->
                            if (dragOffset > height * 0.25f || velocity > 1500f) {
                                playerOpen = false
                            } else {
                                animate(dragOffset, 0f, animationSpec = spring(dampingRatio = Spring.DampingRatioLowBouncy)) { v, _ ->
                                    dragOffset = v
                                }
                            }
                        },
                    )
                    .graphicsLayer {
                        translationY = dragOffset
                        // round the top corners while it's being pulled down
                        val pull = (dragOffset / height).coerceIn(0f, 1f)
                        shape = RoundedCornerShape((pull * 160).coerceAtMost(28f).dp)
                        clip = pull > 0f
                    }
                    .graphicsLayer {
                        val scale = 1f - 0.1f * p
                        scaleX = scale; scaleY = scale
                        translationY = p * 120.dp.toPx()
                    }
                    .clip(RoundedCornerShape((p * 32).dp)),
            )
        }
    }
}
