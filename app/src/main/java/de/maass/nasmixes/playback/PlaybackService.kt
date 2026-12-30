package de.maass.nasmixes.playback

import de.maass.nasmixes.R
import androidx.media3.session.DefaultMediaNotificationProvider
import android.util.Log
import java.io.File
import androidx.media3.common.Timeline
import androidx.media3.common.PlaybackException
import kotlinx.coroutines.launch
import de.maass.nasmixes.work.LikesRepository
import android.app.PendingIntent
import android.content.Intent
import android.os.Bundle
import androidx.core.content.edit
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.CommandButton
import androidx.media3.session.MediaSession
import androidx.media3.common.MediaMetadata
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import dagger.hilt.android.AndroidEntryPoint
import de.maass.nasmixes.data.db.TrackDao
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.guava.future
import kotlinx.coroutines.withContext
import javax.inject.Inject
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import de.maass.nasmixes.MainActivity

/**
 * Plays downloaded files only. The [MediaSession] feeds the system media surfaces:
 * the media notification / Quick Settings player, lock screen, output switcher,
 * Bluetooth & car, and the status-bar media chip on Android 16+/17 devices.
 *
 * It is a [MediaLibraryService] so System UI can offer **playback resumption**
 * (the "resume" card in the Quick Settings player after a reboot).
 */
@OptIn(UnstableApi::class)
@AndroidEntryPoint
class PlaybackService : MediaLibraryService() {

    @Inject lateinit var trackDao: TrackDao
    @Inject lateinit var likes: LikesRepository
    @Inject lateinit var activeQueue: ActiveQueue
    private var likedPaths: Set<String> = emptySet()

    private var session: MediaLibrarySession? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val prefs by lazy { getSharedPreferences("playback_state", MODE_PRIVATE) }

    override fun onCreate() {
        super.onCreate()
        val player = ExoPlayer.Builder(this)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                /* handleAudioFocus = */ true,
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build()

        val openApp = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).putExtra(MainActivity.EXTRA_OPEN_PLAYER, true)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        PlaceholderArt.init(this) // tiny, and only rendered once; must exist before items are built
        setMediaNotificationProvider(
            DefaultMediaNotificationProvider.Builder(this).build().apply { setSmallIcon(R.drawable.ic_stat_music) }
        )
        session = MediaLibrarySession.Builder(this, player, Callback())
            .setSessionActivity(openApp)
            .build()

        player.addListener(object : Player.Listener {
            override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) = updateButtons()
            override fun onRepeatModeChanged(repeatMode: Int) = updateButtons()
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                saveState()
                updateButtons()
            }
            override fun onIsPlayingChanged(isPlaying: Boolean) = saveState()

            override fun onTimelineChanged(timeline: Timeline, reason: Int) {
                val p = session?.player ?: return
                activeQueue.paths = (0 until p.mediaItemCount).mapTo(HashSet()) { p.getMediaItemAt(it).mediaId }
            }

            // A queued file can be gone (e.g. deleted outside the app). Drop every queued item whose
            // file is missing and carry on, instead of stopping playback with an error.
            override fun onPlayerError(error: PlaybackException) {
                if (error.errorCode != PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND) return
                val p = session?.player ?: return
                val missing = (p.mediaItemCount - 1 downTo 0).filter { i ->
                    val path = p.getMediaItemAt(i).localConfiguration?.uri?.path
                    path == null || !File(path).exists()
                }
                if (missing.isEmpty()) return
                Log.w("PlaybackService", "Skipping ${missing.size} missing file(s)")
                missing.forEach { p.removeMediaItem(it) } // descending, so indices stay valid
                if (p.mediaItemCount > 0) {
                    p.prepare()
                    p.play()
                }
            }
        })
        updateButtons()
        // keep the heart in notification / lock screen in sync with likes made anywhere in the app
        scope.launch {
            likes.likedPaths.collect { likedPaths = it; updateButtons() }
        }
    }

    private fun updateButtons() {
        val s = session ?: return
        val p = s.player
        val shuffle = CommandButton.Builder(
            if (p.shuffleModeEnabled) CommandButton.ICON_SHUFFLE_ON else CommandButton.ICON_SHUFFLE_OFF,
        )
            .setDisplayName("Zufallswiedergabe")
            .setSessionCommand(SessionCommand(CMD_TOGGLE_SHUFFLE, Bundle.EMPTY))
            .setSlots(CommandButton.SLOT_OVERFLOW)
            .build()
        val repeatIcon = when (p.repeatMode) {
            Player.REPEAT_MODE_ONE -> CommandButton.ICON_REPEAT_ONE
            Player.REPEAT_MODE_ALL -> CommandButton.ICON_REPEAT_ALL
            else -> CommandButton.ICON_REPEAT_OFF
        }
        val repeat = CommandButton.Builder(repeatIcon)
            .setDisplayName("Wiederholen")
            .setSessionCommand(SessionCommand(CMD_CYCLE_REPEAT, Bundle.EMPTY))
            .setSlots(CommandButton.SLOT_OVERFLOW)
            .build()
        val currentId = p.currentMediaItem?.mediaId
        val liked = currentId != null && currentId in likedPaths
        val like = CommandButton.Builder(if (liked) CommandButton.ICON_HEART_FILLED else CommandButton.ICON_HEART_UNFILLED)
            .setDisplayName(if (liked) "Gefällt mir nicht mehr" else "Gefällt mir")
            .setSessionCommand(SessionCommand(CMD_TOGGLE_LIKE, Bundle.EMPTY))
            .setSlots(CommandButton.SLOT_FORWARD_SECONDARY, CommandButton.SLOT_OVERFLOW)
            .setEnabled(currentId != null)
            .build()
        s.setMediaButtonPreferences(ImmutableList.of(like, shuffle, repeat))
    }

    /** Remembers queue + position for playback resumption. */
    private fun saveState() {
        val p = session?.player ?: return
        if (p.mediaItemCount == 0) return
        prefs.edit {
            putString(KEY_QUEUE, (0 until p.mediaItemCount).joinToString("\n") { p.getMediaItemAt(it).mediaId })
            putInt(KEY_INDEX, p.currentMediaItemIndex)
            putLong(KEY_POSITION, p.currentPosition)
        }
    }

    private inner class Callback : MediaLibrarySession.Callback {

        override fun onGetLibraryRoot(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<MediaItem>> = Futures.immediateFuture(
            LibraryResult.ofItem(
                MediaItem.Builder()
                    .setMediaId("root")
                    .setMediaMetadata(MediaMetadata.Builder().setIsBrowsable(true).setIsPlayable(false).build())
                    .build(),
                params,
            )
        )

        override fun onGetChildren(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            parentId: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> =
            Futures.immediateFuture(LibraryResult.ofItemList(ImmutableList.of(), params))

        /** System UI asks for the last queue, e.g. after a reboot or when tapping "resume". */
        override fun onPlaybackResumption(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            isForPlayback: Boolean,
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> = scope.future {
            val ids = prefs.getString(KEY_QUEUE, null)?.split('\n')?.filter { it.isNotBlank() }.orEmpty()
            val items = withContext(Dispatchers.IO) {
                ids.mapNotNull { trackDao.byPath(it)?.toMediaItem() }
            }
            if (items.isEmpty()) throw UnsupportedOperationException("Nichts zum Fortsetzen")
            val index = prefs.getInt(KEY_INDEX, 0).coerceIn(items.indices)
            MediaSession.MediaItemsWithStartPosition(items, index, prefs.getLong(KEY_POSITION, 0))
        }

        override fun onConnect(session: MediaSession, controller: MediaSession.ControllerInfo): MediaSession.ConnectionResult {
            val commands = MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon()
                .add(SessionCommand(CMD_TOGGLE_SHUFFLE, Bundle.EMPTY))
                .add(SessionCommand(CMD_CYCLE_REPEAT, Bundle.EMPTY))
                .add(SessionCommand(CMD_TOGGLE_LIKE, Bundle.EMPTY))
                .build()
            return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                .setAvailableSessionCommands(commands)
                .build()
        }

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle,
        ): ListenableFuture<SessionResult> {
            val p = session.player
            when (customCommand.customAction) {
                CMD_TOGGLE_SHUFFLE -> p.shuffleModeEnabled = !p.shuffleModeEnabled
                CMD_TOGGLE_LIKE -> p.currentMediaItem?.mediaId?.let { path -> scope.launch { likes.toggle(path) } }
                CMD_CYCLE_REPEAT -> p.repeatMode = when (p.repeatMode) {
                    Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                    Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                    else -> Player.REPEAT_MODE_OFF
                }
            }
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }

        /** Controllers only send metadata; restore the playable file URI from the request metadata. */
        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
        ): ListenableFuture<MutableList<MediaItem>> = Futures.immediateFuture(
            mediaItems.mapNotNull { item ->
                val uri = item.requestMetadata.mediaUri ?: item.localConfiguration?.uri ?: return@mapNotNull null
                item.buildUpon().setUri(uri).build()
            }.toMutableList()
        )
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        val p = session?.player
        if (p == null || !p.playWhenReady || p.mediaItemCount == 0) stopSelf()
    }

    override fun onDestroy() {
        saveState()
        activeQueue.paths = emptySet()
        scope.cancel()
        session?.run {
            player.release()
            release()
        }
        session = null
        super.onDestroy()
    }

    companion object {
        const val CMD_TOGGLE_SHUFFLE = "toggle_shuffle"
        const val CMD_CYCLE_REPEAT = "cycle_repeat"
        const val CMD_TOGGLE_LIKE = "toggle_like"
        private const val KEY_QUEUE = "queue"
        private const val KEY_INDEX = "index"
        private const val KEY_POSITION = "position"
    }
}
