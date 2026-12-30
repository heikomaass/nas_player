package de.maass.nasmixes.work

import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.workDataOf
import de.maass.nasmixes.data.settings.MixSettings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import java.time.Duration
import java.time.LocalDateTime
import java.time.LocalTime
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

data class SyncState(
    val running: Boolean = false,
    val phase: String = "",
    val detail: String = "",
    val done: Int = 0,
    val total: Int = 0,
)

@Singleton
class SyncScheduler @Inject constructor(private val workManager: WorkManager) {

    /** Daily (or configured) refresh, preferably at night, on Wi-Fi. */
    fun schedulePeriodic(settings: MixSettings) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(if (settings.wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
            .setRequiresCharging(settings.chargingOnly)
            .setRequiresStorageNotLow(true)
            .build()
        val hours = settings.refreshIntervalHours.toLong().coerceAtLeast(6)
        val request = PeriodicWorkRequestBuilder<SyncWorker>(hours, TimeUnit.HOURS)
            .setConstraints(constraints)
            .setInitialDelay(delayUntilNight().toMinutes(), TimeUnit.MINUTES)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES)
            .setInputData(workDataOf(SyncWorker.KEY_MODE to SyncWorker.MODE_FULL))
            .build()
        workManager.enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.UPDATE, request)
    }

    private fun delayUntilNight(): Duration {
        val now = LocalDateTime.now()
        var next = now.with(LocalTime.of(3, 30))
        if (!next.isAfter(now)) next = next.plusDays(1)
        return Duration.between(now, next)
    }

    fun runNow(mode: String = SyncWorker.MODE_FULL) {
        val request = OneTimeWorkRequestBuilder<SyncWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .setInputData(workDataOf(SyncWorker.KEY_MODE to mode))
            .build()
        // A manual request must start now – replace a job that is waiting in retry backoff.
        // Downloads of newly created mixes queue behind a running sync instead.
        val policy = if (mode == SyncWorker.MODE_DOWNLOAD) ExistingWorkPolicy.APPEND_OR_REPLACE else ExistingWorkPolicy.REPLACE
        workManager.enqueueUniqueWork(ONE_TIME, policy, request)
    }

    fun cancel() {
        workManager.cancelUniqueWork(ONE_TIME)
    }

    val state: Flow<SyncState> = combine(
        workManager.getWorkInfosForUniqueWorkFlow(ONE_TIME),
        workManager.getWorkInfosForUniqueWorkFlow(PERIODIC),
    ) { a, b -> (a + b).firstOrNull { it.state == WorkInfo.State.RUNNING } }
        .map { info ->
            if (info == null) SyncState()
            else SyncState(
                running = true,
                phase = info.progress.getString(SyncWorker.P_PHASE) ?: "Synchronisiere …",
                detail = info.progress.getString(SyncWorker.P_DETAIL).orEmpty(),
                done = info.progress.getInt(SyncWorker.P_DONE, 0),
                total = info.progress.getInt(SyncWorker.P_TOTAL, 0),
            )
        }

    companion object {
        const val PERIODIC = "mix_refresh_periodic"
        const val ONE_TIME = "mix_refresh_now"
    }
}
