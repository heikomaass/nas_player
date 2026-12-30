package de.maass.nasmixes.work

import de.maass.nasmixes.playback.ActiveQueue
import android.content.Context
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import de.maass.nasmixes.data.db.PlaylistDao
import de.maass.nasmixes.data.db.PlaylistEntity
import de.maass.nasmixes.data.db.PlaylistStatus
import de.maass.nasmixes.data.db.TrackDao
import de.maass.nasmixes.data.smb.SmbShareHandle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.currentCoroutineContext

data class DownloadProgress(
    val playlists: List<PlaylistEntity>,
    val currentPlaylist: Int,
    val tracksDone: Int,
    val tracksTotal: Int,
    val bytesDone: Long,
    val bytesTotal: Long,
)

@Singleton
class Downloader @Inject constructor(
    @ApplicationContext private val context: Context,
    private val trackDao: TrackDao,
    private val playlistDao: PlaylistDao,
    private val activeQueue: ActiveQueue,
) {
    val musicDir get() = File(context.filesDir, "music").apply { mkdirs() }

    /** Downloads every playlist that is not READY yet. Returns true if all succeeded. */
    suspend fun downloadPending(
        handle: SmbShareHandle,
        onProgress: suspend (DownloadProgress) -> Unit,
    ): Boolean = withContext(Dispatchers.IO) {
        val pending = playlistDao.notReady()
        if (pending.isEmpty()) return@withContext true

        val tracksByPlaylist = pending.associate { it.id to playlistDao.tracksOnce(it.id) }
        val missing = tracksByPlaylist.values.flatten().distinctBy { it.path }
            .filter { it.localPath == null || !File(it.localPath).exists() }
        val bytesTotal = missing.sumOf { it.size }
        val tracksTotal = tracksByPlaylist.values.sumOf { it.size }
        var bytesDone = 0L
        var tracksDone = 0
        var allOk = true
        val fetched = HashSet<String>()

        pending.forEachIndexed { index, playlist ->
            playlistDao.setStatus(playlist.id, PlaylistStatus.DOWNLOADING, 0)
            var ok = 0
            var failed = 0
            for (track in tracksByPlaylist[playlist.id].orEmpty()) {
                currentCoroutineContext().ensureActive()
                val existing = track.localPath?.let(::File)?.takeIf { it.exists() }
                if (existing == null && track.path !in fetched) {
                    val target = File(musicDir, LibraryScanner.sha1(track.path) + ".mp3")
                    val result = runCatching {
                        copy(handle, track.path, track.size, target) { n ->
                            bytesDone += n
                        }
                    }
                    if (result.isSuccess) {
                        trackDao.setLocalPath(track.path, target.absolutePath)
                        fetched += track.path
                        ok++
                    } else {
                        Log.w(TAG, "Download failed: ${track.path}", result.exceptionOrNull())
                        failed++
                        // A broken connection fails everything – let the worker retry later.
                        val e = result.exceptionOrNull()
                        if (e is java.io.IOException && failed >= 3 && ok == 0) throw e
                    }
                } else ok++
                tracksDone++
                playlistDao.setStatus(playlist.id, PlaylistStatus.DOWNLOADING, ok)
                onProgress(DownloadProgress(pending, index, tracksDone, tracksTotal, bytesDone, bytesTotal))
            }
            val status = if (ok > 0 && failed <= ok / 10) PlaylistStatus.READY else PlaylistStatus.FAILED
            if (status == PlaylistStatus.FAILED) allOk = false
            playlistDao.setStatus(playlist.id, status, ok)
        }
        allOk
    }

    /**
     * Copies with explicit 64 KiB reads. Larger reads need SMB "large MTU" multi-credit
     * requests, which some NAS firmwares (and SMB 2.0.2) don't handle – 64 KiB always works.
     */
    private suspend fun copy(handle: SmbShareHandle, path: String, size: Long, target: File, onBytes: (Long) -> Unit) {
        val part = File(target.parentFile, target.name + ".part")
        handle.openRead(path).use { remote ->
            part.outputStream().buffered(256 * 1024).use { out ->
                val buf = ByteArray(CHUNK)
                var offset = 0L
                // Read exactly [size] bytes – never request past EOF.
                while (offset < size) {
                    currentCoroutineContext().ensureActive()
                    val want = minOf(CHUNK.toLong(), size - offset).toInt()
                    val n = remote.read(buf, offset, 0, want)
                    if (n <= 0) error("Unerwartetes Dateiende bei $offset / $size")
                    out.write(buf, 0, n)
                    offset += n
                    onBytes(n.toLong())
                }
            }
        }
        if (!part.renameTo(target)) error("Konnte $target nicht schreiben")
    }

    /** Deletes downloaded files that no playlist needs anymore. */
    suspend fun cleanup() = withContext(Dispatchers.IO) {
        val playing = activeQueue.paths
        trackDao.downloadedButUnused().filter { it.path !in playing }.forEach { t ->
            t.localPath?.let { File(it).delete() }
            trackDao.setLocalPath(t.path, null)
        }
        val known = trackDao.allLocalPaths().toSet()
        musicDir.listFiles()?.forEach { f -> if (f.absolutePath !in known) f.delete() }
    }

    companion object {
        private const val TAG = "Downloader"
        private const val CHUNK = 64 * 1024
    }

    fun usedBytes(): Long = musicDir.listFiles()?.sumOf { it.length() } ?: 0L
}
