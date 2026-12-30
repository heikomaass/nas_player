package de.maass.nasmixes.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import de.maass.nasmixes.data.db.TrackDao
import de.maass.nasmixes.data.settings.CredentialCipher
import de.maass.nasmixes.data.settings.MixSettings
import de.maass.nasmixes.data.settings.SettingsRepository
import de.maass.nasmixes.data.settings.SmbSettings
import de.maass.nasmixes.data.smb.SmbSource
import de.maass.nasmixes.work.Downloader
import de.maass.nasmixes.work.SyncScheduler
import de.maass.nasmixes.work.SyncWorker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

data class SmbForm(
    val host: String = "",
    val share: String = "",
    val path: String = "",
    val user: String = "",
    val password: String = "",
    val domain: String = "",
    val requireEncryption: Boolean = true,
    val hasStoredPassword: Boolean = false,
    val dirty: Boolean = false,
)

sealed interface TestState {
    data object Idle : TestState
    data object Running : TestState
    data class Ok(val message: String, val security: String, val encrypted: Boolean) : TestState
    data class Error(val message: String) : TestState
}

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val settings: SettingsRepository,
    private val smb: SmbSource,
    private val scheduler: SyncScheduler,
    private val downloader: Downloader,
    trackDao: TrackDao,
) : ViewModel() {

    private val _form = MutableStateFlow(SmbForm())
    val form: StateFlow<SmbForm> = _form

    private val _test = MutableStateFlow<TestState>(TestState.Idle)
    val test: StateFlow<TestState> = _test

    val mix = settings.mix.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), MixSettings())
    val status = settings.status.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val trackCount = trackDao.count().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)
    val sync = scheduler.state.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    private val _keyLocation = MutableStateFlow("…")
    val keyLocation: StateFlow<String> = _keyLocation

    private val _storage = MutableStateFlow(0L)
    val storage: StateFlow<Long> = _storage

    init {
        viewModelScope.launch {
            val s = settings.smb.first()
            _form.value = SmbForm(
                s.host, s.share, s.basePath, s.username, "", s.domain,
                requireEncryption = s.requireEncryption,
                hasStoredPassword = settings.hasPassword.first(),
            )
        }
        viewModelScope.launch {
            _keyLocation.value = withContext(Dispatchers.IO) { CredentialCipher.keyLocation() }
        }
        refreshStorage()
    }

    fun refreshStorage() = viewModelScope.launch {
        _storage.value = withContext(Dispatchers.IO) { downloader.usedBytes() }
    }

    fun update(transform: SmbForm.() -> SmbForm) {
        _form.value = _form.value.transform().copy(dirty = true)
        _test.value = TestState.Idle
    }

    /** Accepts URLs like smb://nas/Musik/Alben or nas:445/Musik in the server field. */
    private fun SmbForm.normalized(): SmbForm {
        val raw = host.trim().replace('\\', '/').removePrefix("smb://").removePrefix("SMB://").trim('/')
        if (!raw.contains('/')) return copy(host = raw)
        val parts = raw.split('/', limit = 3)
        return copy(
            host = parts[0],
            share = parts.getOrNull(1)?.takeIf { it.isNotBlank() } ?: share,
            path = parts.getOrNull(2)?.takeIf { it.isNotBlank() } ?: path,
        )
    }

    private fun SmbForm.toSettings(password: String) =
        SmbSettings(host, share, path, user, password, domain, requireEncryption)

    fun save() = viewModelScope.launch {
        val f = _form.value.normalized()
        settings.saveSmb(f.toSettings(""), f.password.takeIf { it.isNotEmpty() })
        _form.value = f.copy(dirty = false, password = "", hasStoredPassword = f.hasStoredPassword || f.password.isNotEmpty())
        scheduler.schedulePeriodic(settings.mix.first())
    }

    fun testConnection() = viewModelScope.launch {
        _test.value = TestState.Running
        val f = _form.value.normalized()
        _form.value = f
        val password = f.password.ifEmpty { settings.smbWithPassword().password }
        _test.value = withContext(Dispatchers.IO) {
            runCatching { smb.test(f.toSettings(password)) }
                .fold(
                    { r ->
                        TestState.Ok(
                            "Verbunden – ${r.folders} Ordner, ${r.mp3s} MP3s auf oberster Ebene",
                            r.security.summary,
                            r.security.encrypted,
                        )
                    },
                    { TestState.Error(it.message ?: it.javaClass.simpleName) },
                )
        }
    }

    fun saveAndScan() = viewModelScope.launch {
        save().join()
        scheduler.runNow(SyncWorker.MODE_FULL)
    }

    fun setMix(transform: MixSettings.() -> MixSettings) = viewModelScope.launch {
        val m = mix.value.transform()
        settings.saveMixSettings(m)
        if (settings.smb.first().isConfigured) scheduler.schedulePeriodic(m)
    }

    fun scan() = scheduler.runNow(SyncWorker.MODE_SCAN)
    fun refreshMixes() = scheduler.runNow(SyncWorker.MODE_FULL)
    fun cancelSync() = scheduler.cancel()
}
