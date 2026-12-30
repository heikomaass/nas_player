package de.maass.nasmixes.ui.player

import androidx.compose.ui.draw.alpha
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.Spring
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import de.maass.nasmixes.playback.PlayerConnection
import de.maass.nasmixes.playback.PlayerUiState
import de.maass.nasmixes.ui.components.Artwork
import de.maass.nasmixes.ui.components.formatDuration
import de.maass.nasmixes.ui.components.rememberCoverColor
import kotlinx.coroutines.delay

/** Polls the controller position while playing. */
@Composable
fun rememberPosition(connection: PlayerConnection, state: PlayerUiState): Long {
    var pos by remember { mutableLongStateOf(connection.positionMs()) }
    LaunchedEffect(state.isPlaying, state.currentId, state.positionJumps) {
        pos = connection.positionMs()
        while (state.isPlaying) {
            delay(250)
            pos = connection.positionMs()
        }
    }
    return pos
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun MiniPlayer(state: PlayerUiState, connection: PlayerConnection, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val position = rememberPosition(connection, state)
    val accent by animateColorAsState(
        rememberCoverColor(state.artworkUri?.path, MaterialTheme.colorScheme.surfaceContainerHigh), label = "mini",
    )
    // Swipe up on the mini player opens the full player (tap still works too).
    var lift by remember { mutableFloatStateOf(0f) } // px, <= 0
    val density = LocalDensity.current
    val openThreshold = with(density) { 32.dp.toPx() }
    val maxLift = with(density) { 96.dp.toPx() }
    Surface(
        modifier = modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp)
            .graphicsLayer { translationY = lift }
            .draggable(
                orientation = Orientation.Vertical,
                state = rememberDraggableState { delta -> lift = (lift + delta).coerceIn(-maxLift, 0f) },
                onDragStopped = { velocity ->
                    if (lift < -openThreshold || velocity < -1000f) {
                        onOpen()
                        lift = 0f
                    } else {
                        animate(lift, 0f, animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy)) { v, _ -> lift = v }
                    }
                },
            )
            .clip(RoundedCornerShape(14.dp)).clickable(onClick = onOpen),
        color = accent.copy(alpha = 0.9f).compositeOverDark(),
    ) {
        Column {
            Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Artwork(state.artworkUri?.path, Modifier.size(44.dp), RoundedCornerShape(8.dp), seed = state.album)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(state.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, color = Color.White)
                    Text(state.artist, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis, color = Color.White.copy(alpha = 0.75f))
                }
                IconButton(onClick = connection::togglePlay) {
                    Icon(if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (state.isPlaying) "Pause" else "Abspielen", tint = Color.White)
                }
                if (state.hasNext) {
                    IconButton(onClick = connection::next) { Icon(Icons.Rounded.SkipNext, "Weiter", tint = Color.White) }
                }
            }
            val progress = if (state.durationMs > 0) (position.toFloat() / state.durationMs).coerceIn(0f, 1f) else 0f
            LinearWavyProgressIndicator(
                progress = { progress },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 6.dp).height(6.dp),
                color = Color.White,
                trackColor = Color.White.copy(alpha = 0.2f),
                amplitude = { if (state.isPlaying) 1f else 0f },
            )
        }
    }
}

private fun Color.compositeOverDark(): Color {
    val base = Color(0xFF1A1A1A)
    val a = alpha
    return Color(red * a + base.red * (1 - a), green * a + base.green * (1 - a), blue * a + base.blue * (1 - a))
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun FullPlayer(
    state: PlayerUiState,
    connection: PlayerConnection,
    onCollapse: () -> Unit,
    modifier: Modifier = Modifier,
    liked: Boolean = false,
    onToggleLike: () -> Unit = {},
) {
    val position = rememberPosition(connection, state)
    val accent by animateColorAsState(
        rememberCoverColor(state.artworkUri?.path, MaterialTheme.colorScheme.primaryContainer), label = "accent",
    )
    var showQueue by remember { mutableStateOf(false) }
    var dragging by remember { mutableStateOf(false) }
    var dragValue by remember { mutableFloatStateOf(0f) }
    val artScale by animateFloatAsState(if (state.isPlaying) 1f else 0.86f, label = "artScale")

    CompositionLocalProvider(LocalContentColor provides Color.White) {
    Box(
        modifier.fillMaxSize().background(
            Brush.verticalGradient(listOf(accent, accent.copy(alpha = 0.6f).compositeOverDark(), Color(0xFF0B0B0B)))
        )
    ) {
        Column(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onCollapse) { Icon(Icons.Rounded.KeyboardArrowDown, "Minimieren", Modifier.size(32.dp)) }
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("WIRD ABGESPIELT", style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.7f))
                    Text(state.album.ifBlank { " " }, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                IconButton(onClick = { showQueue = true }) { Icon(Icons.AutoMirrored.Rounded.QueueMusic, "Warteschlange") }
            }

            Spacer(Modifier.weight(0.5f))
            AnimatedContent(
                targetState = state.artworkUri?.path to state.currentId,
                transitionSpec = { fadeIn() togetherWith fadeOut() },
                label = "art",
            ) { (art, id) ->
                Artwork(
                    art,
                    Modifier.widthIn(max = 420.dp).fillMaxWidth().aspectRatio(1f)
                        .padding(((1 - artScale) * 120).dp)
                        .shadow(24.dp, RoundedCornerShape(20.dp)),
                    RoundedCornerShape(20.dp),
                    seed = id.orEmpty(),
                    iconSize = 96.dp,
                )
            }
            Spacer(Modifier.weight(0.5f))

            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        state.title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold,
                        maxLines = 1, modifier = Modifier.basicMarquee(),
                    )
                    Text(state.artist, style = MaterialTheme.typography.titleMedium, color = Color.White.copy(alpha = 0.75f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                val heartScale by animateFloatAsState(
                    if (liked) 1.15f else 1f,
                    spring(dampingRatio = Spring.DampingRatioHighBouncy),
                    label = "heart",
                )
                IconButton(onClick = onToggleLike, enabled = state.currentId != null) {
                    Icon(
                        if (liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                        if (liked) "Gefällt mir nicht mehr" else "Gefällt mir",
                        Modifier.size(30.dp).graphicsLayer { scaleX = heartScale; scaleY = heartScale },
                    )
                }
            }
            Spacer(Modifier.height(16.dp))

            val duration = state.durationMs.coerceAtLeast(1)
            Slider(
                value = if (dragging) dragValue else (position.toFloat() / duration).coerceIn(0f, 1f),
                onValueChange = { dragging = true; dragValue = it },
                onValueChangeFinished = { connection.seekTo((dragValue * duration).toLong()); dragging = false },
                colors = SliderDefaults.colors(
                    thumbColor = Color.White, activeTrackColor = Color.White,
                    inactiveTrackColor = Color.White.copy(alpha = 0.25f),
                ),
            )
            Row(Modifier.fillMaxWidth()) {
                Text(formatDuration(if (dragging) (dragValue * duration).toLong() else position), style = MaterialTheme.typography.labelMedium, color = Color.White.copy(alpha = 0.7f))
                Spacer(Modifier.weight(1f))
                Text(formatDuration(state.durationMs), style = MaterialTheme.typography.labelMedium, color = Color.White.copy(alpha = 0.7f))
            }
            Spacer(Modifier.height(12.dp))

            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = connection::toggleShuffle) {
                    Icon(Icons.Rounded.Shuffle, "Zufallswiedergabe", tint = if (state.shuffle) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.7f))
                }
                IconButton(onClick = connection::previous, modifier = Modifier.size(56.dp)) {
                    Icon(Icons.Rounded.SkipPrevious, "Zurück", Modifier.size(40.dp))
                }
                // Expressive: the play button morphs from circle to rounded square while playing.
                val corner by animateDpAsState(if (state.isPlaying) 24.dp else 40.dp, label = "corner")
                FilledIconButton(
                    onClick = connection::togglePlay,
                    modifier = Modifier.size(80.dp),
                    shape = RoundedCornerShape(corner),
                    colors = IconButtonDefaults.filledIconButtonColors(containerColor = Color.White, contentColor = Color.Black),
                ) {
                    Icon(if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (state.isPlaying) "Pause" else "Abspielen", Modifier.size(44.dp))
                }
                // On the last track there is no "next": hide it but keep its slot so the row doesn't shift.
                IconButton(
                    onClick = connection::next,
                    enabled = state.hasNext,
                    modifier = Modifier.size(56.dp).alpha(if (state.hasNext) 1f else 0f),
                ) {
                    Icon(Icons.Rounded.SkipNext, if (state.hasNext) "Weiter" else null, Modifier.size(40.dp))
                }
                IconButton(onClick = connection::cycleRepeat) {
                    Icon(
                        if (state.repeatMode == Player.REPEAT_MODE_ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                        "Wiederholen",
                        tint = if (state.repeatMode != Player.REPEAT_MODE_OFF) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.7f),
                    )
                }
            }
            Spacer(Modifier.height(32.dp))
        }
    }
    }

    if (showQueue) {
        val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = false)
        ModalBottomSheet(onDismissRequest = { showQueue = false }, sheetState = sheet) {
            Text("Als Nächstes", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
            val listState = rememberLazyListState(initialFirstVisibleItemIndex = state.currentIndex.coerceAtLeast(0))
            LazyColumn(state = listState) {
                itemsIndexed(state.queue) { i, q ->
                    val current = i == state.currentIndex
                    Row(
                        Modifier.fillMaxWidth()
                            .background(if (current) MaterialTheme.colorScheme.surfaceContainerHighest else Color.Transparent)
                            .clickable { connection.skipTo(i) }
                            .padding(horizontal = 24.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Artwork(q.artworkUri?.path, Modifier.size(44.dp), RoundedCornerShape(6.dp), seed = q.id)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(q.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = if (current) FontWeight.Bold else FontWeight.Normal)
                            Text(q.artist, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                        }
                    }
                }
            }
        }
    }
}
