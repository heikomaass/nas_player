package de.maass.nasmixes.playback

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import dagger.hilt.android.qualifiers.ApplicationContext
import de.maass.nasmixes.data.db.TrackEntity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

data class QueueEntry(val id: String, val title: String, val artist: String, val artworkUri: Uri?)

data class PlayerUiState(
    val hasMedia: Boolean = false,
    /**
     * Playback is *wanted* (play pressed, not ended). Unlike Player.isPlaying this stays true
     * while ExoPlayer briefly buffers after a seek, so the UI doesn't flip to "paused".
     */
    val isPlaying: Boolean = false,
    /** False on the last track (without repeat) – then "next" would do nothing. */
    val hasNext: Boolean = false,
    /** Increments on every seek/jump, so position polling can resync immediately. */
    val positionJumps: Int = 0,
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val artworkUri: Uri? = null,
    val durationMs: Long = 0,
    val shuffle: Boolean = false,
    val repeatMode: Int = Player.REPEAT_MODE_OFF,
    val queue: List<QueueEntry> = emptyList(),
    val currentIndex: Int = 0,
    val currentId: String? = null,
)

/** UI-side handle to [PlaybackService] via a [MediaController]. */
@Singleton
class PlayerConnection @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private var future: ListenableFuture<MediaController>? = null
    private var controller: MediaController? = null
    private val pending = mutableListOf<(MediaController) -> Unit>()

    private var jumps = 0
    private val _state = MutableStateFlow(PlayerUiState())
    val state: StateFlow<PlayerUiState> = _state.asStateFlow()

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            if (events.contains(Player.EVENT_POSITION_DISCONTINUITY)) jumps++
            publish(player)
        }
    }

    fun connect() {
        if (future != null) return
        val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        val f = MediaController.Builder(context, token).buildAsync()
        future = f
        f.addListener({
            val c = runCatching { f.get() }.getOrNull() ?: run { future = null; return@addListener }
            controller = c
            c.addListener(listener)
            publish(c)
            pending.forEach { it(c) }
            pending.clear()
        }, ContextCompat.getMainExecutor(context))
    }

    private fun withController(block: (MediaController) -> Unit) {
        controller?.let(block) ?: run { pending += block; connect() }
    }

    private fun publish(p: Player) {
        val queue = (0 until p.mediaItemCount).map { i ->
            val item = p.getMediaItemAt(i)
            QueueEntry(
                item.mediaId,
                item.mediaMetadata.title?.toString().orEmpty(),
                item.mediaMetadata.artist?.toString().orEmpty(),
                item.mediaMetadata.artworkUri.realCover(),
            )
        }
        val md = p.mediaMetadata
        _state.value = PlayerUiState(
            hasMedia = p.mediaItemCount > 0,
            isPlaying = p.wantsToPlay(),
            positionJumps = jumps,
            hasNext = p.hasNextMediaItem(),
            title = md.title?.toString().orEmpty(),
            artist = md.artist?.toString().orEmpty(),
            album = md.albumTitle?.toString().orEmpty(),
            artworkUri = md.artworkUri.realCover(),
            durationMs = p.duration.takeIf { it > 0 } ?: 0,
            shuffle = p.shuffleModeEnabled,
            repeatMode = p.repeatMode,
            queue = queue,
            currentIndex = p.currentMediaItemIndex,
            currentId = p.currentMediaItem?.mediaId,
        )
    }

    fun positionMs(): Long = controller?.currentPosition ?: 0L
    fun bufferedMs(): Long = controller?.bufferedPosition ?: 0L

    /** Id of the mix the current queue was started from (null if unknown, e.g. after resumption). */
    var queueSource: Long? = null
        private set

    fun play(tracks: List<TrackEntity>, startIndex: Int = 0, shuffle: Boolean = false, source: Long? = null) {
        val items = tracks.mapNotNull { it.toMediaItem() }
        if (items.isEmpty()) return
        queueSource = source
        withController { c ->
            c.shuffleModeEnabled = shuffle
            val start = if (shuffle) (items.indices).random() else startIndex.coerceIn(items.indices)
            c.setMediaItems(items, start, 0L)
            c.prepare()
            c.play()
        }
    }

    fun togglePlay() = withController {
        if (it.wantsToPlay()) it.pause()
        else {
            if (it.playbackState == Player.STATE_ENDED) it.seekToDefaultPosition(0)
            if (it.playbackState == Player.STATE_IDLE) it.prepare()
            it.play()
        }
    }
    fun next() = withController { it.seekToNext() }
    fun previous() = withController { it.seekToPrevious() }
    fun seekTo(ms: Long) = withController { it.seekTo(ms) }
    fun skipTo(index: Int) = withController { it.seekToDefaultPosition(index); it.play() }
    /** Removes a track from the queue if that queue was started from mix [source]. */
    fun removeFromQueue(source: Long, mediaId: String) {
        if (queueSource != source) return
        withController { c ->
            for (i in c.mediaItemCount - 1 downTo 0) {
                if (c.getMediaItemAt(i).mediaId == mediaId) c.removeMediaItem(i)
            }
        }
    }

    /**
     * Puts [track] back into the queue of mix [source], right after the nearest preceding mix track
     * that is still queued ([mixOrder] = the mix's tracks in order, including [track]).
     */
    fun reinsertIntoQueue(source: Long, track: TrackEntity, mixOrder: List<TrackEntity>) {
        if (queueSource != source) return
        val item = track.toMediaItem() ?: return
        withController { c ->
            val queued = (0 until c.mediaItemCount).map { c.getMediaItemAt(it).mediaId }
            if (track.path in queued) return@withController
            val before = mixOrder.takeWhile { it.path != track.path }.map { it.path }
            val anchor = before.lastOrNull { it in queued }
            val index = if (anchor == null) 0 else queued.indexOf(anchor) + 1
            c.addMediaItem(index, item)
        }
    }

    fun toggleShuffle() = withController { it.shuffleModeEnabled = !it.shuffleModeEnabled }
    fun cycleRepeat() = withController {
        it.repeatMode = when (it.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
    }
}

/** Same rule Media3 uses for its play/pause button: buffering after a seek still counts as playing. */
private fun Player.wantsToPlay(): Boolean =
    playWhenReady &&
        playbackState != Player.STATE_ENDED &&
        playbackState != Player.STATE_IDLE &&
        playbackSuppressionReason == Player.PLAYBACK_SUPPRESSION_REASON_NONE

/** Placeholder PNGs are only for system UI; inside the app the vector placeholder is drawn instead. */
private fun Uri?.realCover(): Uri? = this?.takeUnless { PlaceholderArt.isPlaceholder(it) }

fun TrackEntity.toMediaItem(): MediaItem? {
    val file = localPath?.let(::File)?.takeIf { it.exists() } ?: return null
    val uri = Uri.fromFile(file)
    return MediaItem.Builder()
        .setMediaId(path)
        .setUri(uri)
        .setRequestMetadata(MediaItem.RequestMetadata.Builder().setMediaUri(uri).build())
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(title)
                .setArtist(artist)
                .setAlbumTitle(album.ifBlank { null })
                .setArtworkUri(
                    coverPath?.let(::File)?.takeIf { it.exists() }?.let(Uri::fromFile)
                        ?: PlaceholderArt.uriFor(album.ifBlank { title })
                )
                .setDurationMs(durationMs.takeIf { it > 0 })
                .setIsPlayable(true)
                .setIsBrowsable(false)
                .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
                .build()
        )
        .build()
}
