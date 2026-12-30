package de.maass.nasmixes

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.mutableIntStateOf
import androidx.core.content.ContextCompat
import dagger.hilt.android.AndroidEntryPoint
import de.maass.nasmixes.data.smb.LocalNetworkAccess
import de.maass.nasmixes.playback.PlayerConnection
import de.maass.nasmixes.ui.AppRoot
import de.maass.nasmixes.ui.theme.NasMixesTheme
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject lateinit var player: PlayerConnection

    private val openPlayerSignal = mutableIntStateOf(0)

    private val startupPermissions =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        handleIntent(intent)

        val missing = buildList {
            if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
            if (LocalNetworkAccess.isRequired) add(LocalNetworkAccess.PERMISSION)
        }.filter { ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isNotEmpty()) startupPermissions.launch(missing.toTypedArray())

        setContent {
            NasMixesTheme {
                AppRoot(player, openPlayerSignal.intValue)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        player.connect()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        if (intent?.getBooleanExtra(EXTRA_OPEN_PLAYER, false) == true) openPlayerSignal.intValue++
    }

    companion object {
        const val EXTRA_OPEN_PLAYER = "open_player"
    }
}
