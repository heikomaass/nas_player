package de.maass.nasmixes.work

import de.maass.nasmixes.data.smb.LocalNetworkPermissionException
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.util.Log
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import de.maass.nasmixes.data.db.PlaylistDao
import de.maass.nasmixes.data.db.PlaylistKind
import de.maass.nasmixes.data.settings.SettingsRepository
import de.maass.nasmixes.data.smb.SmbSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first

/**
 * One worker for everything that talks to the NAS:
 * - MODE_FULL:     scan → new generation of mixes → download → replace old mixes
 * - MODE_SCAN:     scan the library only
 * - MODE_DOWNLOAD: download pending (e.g. freshly created custom) mixes
 *
 * Old mixes are only removed after the new ones are completely on the device,
 * so there is always something playable offline.
 */
@HiltWorker
class SyncWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val settings: SettingsRepository,
    private val smb: SmbSource,
    private val scanner: LibraryScanner,
    private val mixes: MixRepository,
    private val downloader: Downloader,
    private val playlistDao: PlaylistDao,
) : CoroutineWorker(context, params) {

    private val mode get() = inputData.getString(KEY_MODE) ?: MODE_FULL

    override suspend fun getForegroundInfo(): ForegroundInfo =
        foreground(SyncNotifications.progress(applicationContext, "Mixe werden vorbereitet", "Verbinde mit NAS …", null, emptyList(), -1))

    private fun foreground(n: android.app.Notification) =
        ForegroundInfo(SyncNotifications.ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)

    private suspend fun show(n: android.app.Notification) {
        // Starting a foreground service from the background can be refused – then just post.
        runCatching { setForeground(foreground(n)) }.onFailure {
            runCatching { applicationContext.getSystemService(NotificationManager::class.java).notify(SyncNotifications.ID, n) }
        }
    }

    private suspend fun report(phase: String, detail: String, done: Int, total: Int, segments: List<Int> = emptyList()) {
        setProgress(workDataOf(P_PHASE to phase, P_DETAIL to detail, P_DONE to done, P_TOTAL to total))
        val chip = if (total > 0) "${(done * 100 / total)}%" else null
        val segs = segments.ifEmpty { if (total > 0) listOf(total) else emptyList() }
        show(SyncNotifications.progress(applicationContext, phase, detail, chip, segs, if (total > 0) done else -1))
    }

    override suspend fun doWork(): Result {
        val smbSettings = settings.smbWithPassword()
        if (!smbSettings.isConfigured) return Result.failure()
        val nm = applicationContext.getSystemService(NotificationManager::class.java)

        return try {
            report("Verbinde mit NAS", smbSettings.host, 0, 0)
            smb.open(smbSettings).use { handle ->
                Log.i(TAG, "Connected: ${handle.security.summary}")
                if (mode == MODE_FULL || mode == MODE_SCAN) {
                    val result = scanner.scan(handle) { phase, done, total ->
                        report("Bibliothek wird gescannt", if (total > 0) "$phase $done / $total" else phase, done, total)
                    }
                    Log.i(TAG, "Scan: $result")
                    settings.markScanned()
                }

                if (mode == MODE_FULL) {
                    // Remove automatic mixes that never finished downloading in an earlier run.
                    val stale = playlistDao.notReady().filter { it.kind == PlaylistKind.GENRE || it.kind == PlaylistKind.COMBINED }
                    playlistDao.delete(stale.map { it.id })
                    val generation = playlistDao.maxGeneration() + 1
                    report("Neue Mixe werden erstellt", "", 0, 0)
                    mixes.generateMixes(settings.mix.first(), generation)

                    val ok = download(handle)
                    if (ok) {
                        playlistDao.delete(playlistDao.replaceable(generation).map { it.id })
                    }
                    downloader.cleanup()
                    settings.markRefreshed()
                    nm.notify(
                        SyncNotifications.DONE_ID,
                        SyncNotifications.finished(
                            applicationContext,
                            if (ok) "Neue Mixe sind offline verfügbar" else "Einige Titel konnten nicht geladen werden",
                            "Tippe, um reinzuhören",
                            ok,
                        ),
                    )
                } else if (mode == MODE_DOWNLOAD) {
                    download(handle)
                    downloader.cleanup()
                }
            }
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            Log.e(TAG, "Sync failed", t)
            settings.setError(t.message ?: t.javaClass.simpleName)
            if (runAttemptCount < 2 && t !is LocalNetworkPermissionException) Result.retry() else {
                nm.notify(
                    SyncNotifications.DONE_ID,
                    SyncNotifications.finished(applicationContext, "Synchronisierung fehlgeschlagen", t.message ?: "Unbekannter Fehler", false),
                )
                Result.failure()
            }
        }
    }

    private suspend fun download(handle: de.maass.nasmixes.data.smb.SmbShareHandle): Boolean =
        downloader.downloadPending(handle) { p ->
            val mb = { b: Long -> "%.0f".format(b / 1_048_576.0) }
            report(
                "Lade „${p.playlists[p.currentPlaylist].name}“",
                "${p.tracksDone} / ${p.tracksTotal} Titel · ${mb(p.bytesDone)} / ${mb(p.bytesTotal)} MB",
                p.tracksDone,
                p.tracksTotal,
                p.playlists.map { it.trackCount },
            )
        }

    companion object {
        private const val TAG = "SyncWorker"
        const val KEY_MODE = "mode"
        const val MODE_FULL = "full"
        const val MODE_SCAN = "scan"
        const val MODE_DOWNLOAD = "download"
        const val P_PHASE = "phase"
        const val P_DETAIL = "detail"
        const val P_DONE = "done"
        const val P_TOTAL = "total"
    }
}
