package de.maass.nasmixes.ui.playlist

import androidx.compose.material3.TextButton
import androidx.compose.material3.AlertDialog
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.saveable.rememberSaveable
import kotlinx.coroutines.launch
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.mutableStateOf
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenu
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.positionInRoot
import de.maass.nasmixes.ui.components.pullDownToDismiss
import de.maass.nasmixes.ui.components.pullDownToDismissContent
import de.maass.nasmixes.ui.components.rememberPullDownToDismissState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.maass.nasmixes.data.db.PlaylistKind
import de.maass.nasmixes.data.db.PlaylistStatus
import de.maass.nasmixes.data.db.TrackEntity
import de.maass.nasmixes.ui.components.Artwork
import de.maass.nasmixes.ui.components.MixCollage
import de.maass.nasmixes.ui.components.formatDuration
import de.maass.nasmixes.ui.components.formatMinutes
import de.maass.nasmixes.ui.components.rememberCoverColor

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun PlaylistScreen(
    contentPadding: PaddingValues,
    onBack: () -> Unit,
    vm: PlaylistViewModel = hiltViewModel(),
) {
    val playlist by vm.playlist.collectAsStateWithLifecycle()
    val tracks by vm.tracks.collectAsStateWithLifecycle()
    val player by vm.nowPlayingId.collectAsStateWithLifecycle()
    val liked by vm.likedPaths.collectAsStateWithLifecycle()
    var confirmDelete by remember { mutableStateOf(false) }
    // Leave once the playlist disappears (deleted here, or a likes month whose last like was removed).
    // Guarded so a delete that also calls onBack doesn't pop two screens.
    var left by remember { mutableStateOf(false) }
    val leave = { if (!left) { left = true; onBack() } }
    var seen by remember { mutableStateOf(false) }
    LaunchedEffect(playlist == null) {
        if (playlist != null) seen = true else if (seen) leave()
    }
    val p = playlist ?: return

    val accent by animateColorAsState(rememberCoverColor(p.coverList.firstOrNull()), label = "accent")
    val ready = p.status == PlaylistStatus.READY

    val listState = rememberLazyListState()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    // Removes a track, offers "Rückgängig"; the file is only freed once undo is no longer possible.
    fun remove(t: TrackEntity) {
        scope.launch {
            val rows = vm.removeTrack(t)
            if (rows.isEmpty()) return@launch // already removed (e.g. swipe callback fired twice)
            snackbar.currentSnackbarData?.dismiss()
            val result = snackbar.showSnackbar(
                message = if (p.kind == PlaylistKind.LIKES) "„${t.title}“ gefällt dir nicht mehr" else "„${t.title}“ aus dem Mix entfernt",
                actionLabel = "Rückgängig",
                withDismissAction = true,
                duration = SnackbarDuration.Long,
            )
            if (result == SnackbarResult.ActionPerformed) vm.undoRemove(t, rows) else vm.commitRemove()
        }
    }
    val pull = rememberPullDownToDismissState()
    var headerBottom by remember { mutableFloatStateOf(0f) } // in window coordinates
    var boxTop by remember { mutableFloatStateOf(0f) }

    // Outer box doesn't move: it watches for a downward pull that starts on the header (cover area)
    // while the list is at the top. The inner box follows the finger.
    Box(
        Modifier.fillMaxSize().onGloballyPositioned { boxTop = it.positionInRoot().y }.pullDownToDismiss(
            pull,
            startArea = { headerBottom - boxTop },
            canStart = { listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset == 0 },
            onDismiss = leave,
        )
    ) {
    Box(Modifier.fillMaxSize().pullDownToDismissContent(pull).background(MaterialTheme.colorScheme.background)) {
        Box(
            Modifier.fillMaxWidth().height(480.dp).background(
                Brush.verticalGradient(listOf(accent.copy(alpha = 0.85f), MaterialTheme.colorScheme.background))
            )
        )
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(bottom = contentPadding.calculateBottomPadding() + 16.dp),
        ) {
            item {
                Row(Modifier.statusBarsPadding().fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = leave) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Zurück") }
                    Spacer(Modifier.weight(1f))
                    // Like playlists are always kept – pinning makes no sense for them.
                    if (p.kind != PlaylistKind.LIKES) IconButton(onClick = vm::togglePin) {
                        Icon(
                            if (p.pinned) Icons.Rounded.PushPin else Icons.Outlined.PushPin,
                            if (p.pinned) "Nicht mehr anpinnen" else "Anpinnen (wird nicht ersetzt)",
                        )
                    }
                    if (p.kind == PlaylistKind.CUSTOM || p.kind == PlaylistKind.LIKES || p.pinned) {
                        IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Rounded.DeleteOutline, "Löschen") }
                    }
                }
            }
            item {
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = 24.dp)
                        .onGloballyPositioned { if (pull.offset == 0f) headerBottom = it.boundsInRoot().bottom },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    MixCollage(p.coverList, p.name, Modifier.width(240.dp), RoundedCornerShape(20.dp))
                    Spacer(Modifier.height(20.dp))
                    Text(p.name, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        p.subtitle, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        "${p.trackCount} Titel · ${formatMinutes(p.totalDurationMs)}" + if (p.pinned) " · angepinnt" else "",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(16.dp))
                    when (p.status) {
                        PlaylistStatus.READY -> Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Button(
                                onClick = { vm.play() },
                                colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color.Black),
                                contentPadding = ButtonDefaults.contentPaddingFor(ButtonDefaults.MediumContainerHeight),
                                modifier = Modifier.height(ButtonDefaults.MediumContainerHeight),
                            ) {
                                Icon(Icons.Rounded.PlayArrow, null)
                                Spacer(Modifier.width(8.dp))
                                Text("Abspielen")
                            }
                            FilledTonalButton(
                                onClick = { vm.play(shuffle = true) },
                                contentPadding = ButtonDefaults.contentPaddingFor(ButtonDefaults.MediumContainerHeight),
                                modifier = Modifier.height(ButtonDefaults.MediumContainerHeight),
                            ) {
                                Icon(Icons.Rounded.Shuffle, null)
                                Spacer(Modifier.width(8.dp))
                                Text("Zufällig")
                            }
                        }
                        PlaylistStatus.FAILED -> OutlinedButton(onClick = vm::retryDownload) { Text("Download erneut versuchen") }
                        else -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("Wird heruntergeladen … ${p.downloadedCount} / ${p.trackCount}", style = MaterialTheme.typography.labelLarge)
                            Spacer(Modifier.height(8.dp))
                            LinearWavyProgressIndicator(
                                progress = { if (p.trackCount == 0) 0f else p.downloadedCount.toFloat() / p.trackCount },
                                modifier = Modifier.width(220.dp),
                            )
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                }
            }
            itemsIndexed(tracks, key = { _, t -> t.path }) { i, t ->
                val dismissState = rememberSwipeToDismissBoxState()
                // The swipe state is saved per track key. When a removed track comes back via
                // "Rückgängig", it would still be "dismissed" and remove itself again – so reset it.
                var removed by rememberSaveable { mutableStateOf(false) }
                LaunchedEffect(Unit) {
                    if (removed) {
                        dismissState.snapTo(SwipeToDismissBoxValue.Settled)
                        removed = false
                    }
                }
                SwipeToDismissBox(
                    state = dismissState,
                    enableDismissFromStartToEnd = false,
                    onDismiss = { if (!removed) { removed = true; remove(t) } },
                    modifier = Modifier.animateItem(),
                    backgroundContent = {
                        val active = dismissState.targetValue == SwipeToDismissBoxValue.EndToStart
                        val bg by animateColorAsState(
                            if (active) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                            label = "swipeBg",
                        )
                        Box(
                            Modifier.fillMaxSize().background(bg).padding(horizontal = 24.dp),
                            contentAlignment = Alignment.CenterEnd,
                        ) {
                            Icon(
                                Icons.Rounded.DeleteOutline, "Aus Mix entfernen",
                                tint = if (active) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    },
                ) {
                    TrackRow(
                        t, isCurrent = player.currentId == t.path, playing = player.isPlaying,
                        enabled = ready && t.localPath != null,
                        liked = t.path in liked,
                        onToggleLike = { vm.toggleLike(t) },
                        removeLabel = if (p.kind == PlaylistKind.LIKES) "Gefällt mir nicht mehr" else "Aus Mix entfernen",
                        onRemove = { remove(t) },
                    ) { vm.play(i) }
                }
            }
        }
    }
    if (confirmDelete) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        icon = { Icon(Icons.Rounded.DeleteOutline, null) },
        title = { Text("„${p.name}“ löschen?") },
        text = {
            Text(
                if (p.kind == PlaylistKind.LIKES) "Die Likes dieses Monats werden entfernt. Das lässt sich nicht rückgängig machen."
                else "Der Mix wird von diesem Gerät entfernt."
            )
        },
        confirmButton = { TextButton(onClick = { confirmDelete = false; vm.delete(leave) }) { Text("Löschen") } },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Abbrechen") } },
    )
    SnackbarHost(
        snackbar,
        Modifier.align(Alignment.BottomCenter).padding(bottom = contentPadding.calculateBottomPadding()),
    )
    }
}

@Composable
private fun TrackRow(
    t: TrackEntity,
    isCurrent: Boolean,
    playing: Boolean,
    enabled: Boolean,
    liked: Boolean,
    onToggleLike: () -> Unit,
    removeLabel: String,
    onRemove: () -> Unit,
    onClick: () -> Unit,
) {
    val highlight = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
    var menu by remember { mutableStateOf(false) }
    Box {
    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
        DropdownMenuItem(
            text = { Text(if (liked) "Gefällt mir nicht mehr" else "Gefällt mir") },
            leadingIcon = { Icon(if (liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, null) },
            onClick = { menu = false; onToggleLike() },
        )
        // in a likes playlist "unlike" already removes the track, so don't offer it twice
        if (removeLabel != "Gefällt mir nicht mehr" || !liked) DropdownMenuItem(
            text = { Text(removeLabel) },
            leadingIcon = { Icon(Icons.Rounded.DeleteOutline, null) },
            onClick = { menu = false; onRemove() },
        )
    }
    Row(
        Modifier.fillMaxWidth()
            .background(MaterialTheme.colorScheme.background)
            .combinedClickable(
                onClick = { if (enabled) onClick() },
                onLongClick = { menu = true },
                onLongClickLabel = "Optionen",
            )
            .semantics {
                customActions = listOf(
                    CustomAccessibilityAction(if (liked) "Gefällt mir nicht mehr" else "Gefällt mir") { onToggleLike(); true },
                    CustomAccessibilityAction(removeLabel) { onRemove(); true },
                )
            }
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Artwork(t.coverPath, Modifier.size(52.dp), RoundedCornerShape(6.dp), seed = t.album)
            if (isCurrent) Box(
                Modifier.size(52.dp).clip(RoundedCornerShape(6.dp)).background(Color.Black.copy(alpha = 0.5f)),
                contentAlignment = Alignment.Center,
            ) { Icon(if (playing) Icons.Rounded.Equalizer else Icons.Rounded.PlayArrow, null, tint = Color.White) }
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                t.title, color = highlight, style = MaterialTheme.typography.bodyLarge,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
                fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
            )
            Text(
                listOf(t.artist, t.album).filter { it.isNotBlank() }.joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        if (liked) {
            Spacer(Modifier.width(8.dp))
            Icon(Icons.Rounded.Favorite, "Gefällt mir", Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
        }
        Spacer(Modifier.width(8.dp))
        Text(formatDuration(t.durationMs), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    }
}
