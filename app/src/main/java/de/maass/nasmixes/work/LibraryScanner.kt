package de.maass.nasmixes.work

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import de.maass.nasmixes.data.db.TrackDao
import de.maass.nasmixes.data.db.TrackEntity
import de.maass.nasmixes.data.smb.RemoteFile
import de.maass.nasmixes.data.smb.SmbMediaDataSource
import de.maass.nasmixes.data.smb.SmbShareHandle
import de.maass.nasmixes.domain.GenreNormalizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject
import javax.inject.Singleton

data class ScanResult(val total: Int, val updated: Int, val removed: Int, val failed: Int)

@Singleton
class LibraryScanner @Inject constructor(
    @ApplicationContext private val context: Context,
    private val trackDao: TrackDao,
) {
    private val coverDir get() = File(context.filesDir, "covers").apply { mkdirs() }

    suspend fun scan(
        handle: SmbShareHandle,
        onProgress: suspend (phase: String, done: Int, total: Int) -> Unit,
    ): ScanResult = withContext(Dispatchers.IO) {
        onProgress("Ordner werden durchsucht …", 0, 0)
        val remote = handle.walk({ it.endsWith(".mp3", ignoreCase = true) })
        val known = trackDao.fingerprints().associateBy { it.path }

        val changed = remote.filter { f ->
            val k = known[f.path]
            k == null || k.size != f.size || k.lastModified != f.lastModified
        }
        val remotePaths = remote.mapTo(HashSet()) { it.path }
        val removed = known.keys.filter { it !in remotePaths }

        val done = AtomicInteger(0)
        val failed = AtomicInteger(0)
        val permits = Semaphore(4)
        onProgress("Tags werden gelesen …", 0, changed.size)
        coroutineScope {
            changed.map { file ->
                async {
                    permits.withPermit {
                        ensureActive()
                        val entity = runCatching { readTrack(handle, file) }
                            .onFailure { Log.w(TAG, "Could not read ${file.path}", it) }
                            .getOrNull()
                        if (entity == null) failed.incrementAndGet()
                        else trackDao.upsertWithGenres(entity.first, entity.second)
                        val n = done.incrementAndGet()
                        if (n % 5 == 0 || n == changed.size) onProgress("Tags werden gelesen …", n, changed.size)
                    }
                }
            }.awaitAll()
        }

        removed.chunked(500).forEach { trackDao.deleteUnreferenced(it) }
        trackDao.deleteOrphanGenres()
        ScanResult(remote.size, changed.size - failed.get(), removed.size, failed.get())
    }

    private fun readTrack(handle: SmbShareHandle, f: RemoteFile): Pair<TrackEntity, List<String>> =
        handle.openRead(f.path).use { smbFile ->
            val source = SmbMediaDataSource(smbFile, f.size)
            val mmr = MediaMetadataRetriever()
            try {
                mmr.setDataSource(source)
                fun meta(key: Int) = mmr.extractMetadata(key)?.trim()?.takeIf { it.isNotEmpty() }

                val fileName = f.path.substringAfterLast('\\').substringBeforeLast('.')
                val artist = meta(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                    ?: meta(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST)
                    ?: fileName.substringBefore(" - ", "").ifBlank { "Unbekannter Künstler" }
                val title = meta(MediaMetadataRetriever.METADATA_KEY_TITLE)
                    ?: fileName.substringAfter(" - ")
                val album = meta(MediaMetadataRetriever.METADATA_KEY_ALBUM).orEmpty()
                val genreRaw = meta(MediaMetadataRetriever.METADATA_KEY_GENRE)
                val duration = meta(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L

                val coverKey = sha1(if (album.isNotBlank()) "$artist|$album".lowercase() else f.path)
                val coverFile = File(coverDir, "$coverKey.jpg")
                val coverPath = when {
                    coverFile.exists() -> coverFile.absolutePath
                    else -> mmr.embeddedPicture?.let { saveCover(it, coverFile) }
                }

                TrackEntity(
                    path = f.path,
                    size = f.size,
                    lastModified = f.lastModified,
                    title = title,
                    artist = artist,
                    album = album,
                    genreRaw = genreRaw,
                    durationMs = duration,
                    coverPath = coverPath,
                ) to GenreNormalizer.normalize(genreRaw)
            } finally {
                mmr.release()
                source.close()
            }
        }

    private fun saveCover(bytes: ByteArray, target: File): String? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0) return null
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= 512) sample *= 2
        val bmp = BitmapFactory.decodeByteArray(
            bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample },
        ) ?: return null
        val tmp = File(target.parentFile, target.name + ".part")
        tmp.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 88, it) }
        bmp.recycle()
        tmp.renameTo(target)
        return target.absolutePath
    }

    companion object {
        private const val TAG = "LibraryScanner"
        fun sha1(s: String): String = MessageDigest.getInstance("SHA-1")
            .digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
    }
}
