package de.maass.nasmixes

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import dagger.hilt.android.HiltAndroidApp
import de.maass.nasmixes.data.settings.SettingsRepository
import de.maass.nasmixes.work.SyncNotifications
import de.maass.nasmixes.work.SyncScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltAndroidApp
class NasMixesApp : Application(), Configuration.Provider {

    @Inject lateinit var workerFactory: HiltWorkerFactory
    @Inject lateinit var settings: SettingsRepository
    @Inject lateinit var scheduler: SyncScheduler

    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().setWorkerFactory(workerFactory).build()

    override fun onCreate() {
        super.onCreate()
        SyncNotifications.ensureChannel(this)
        appScope.launch(kotlinx.coroutines.Dispatchers.IO) { de.maass.nasmixes.playback.PlaceholderArt.init(this@NasMixesApp) }
        appScope.launch {
            if (settings.smb.first().isConfigured) scheduler.schedulePeriodic(settings.mix.first())
        }
    }
}
