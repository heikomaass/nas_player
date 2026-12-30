package de.maass.nasmixes.data.smb

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat

/**
 * Android 17 blocks connections into the local network (where the NAS lives) for apps that
 * target API 37 unless ACCESS_LOCAL_NETWORK is granted at runtime. Older releases don't need it.
 */
object LocalNetworkAccess {
    const val PERMISSION = Manifest.permission.ACCESS_LOCAL_NETWORK

    val isRequired: Boolean get() = Build.VERSION.SDK_INT >= 37

    fun isGranted(context: Context): Boolean =
        !isRequired || ContextCompat.checkSelfPermission(context, PERMISSION) == PackageManager.PERMISSION_GRANTED
}

class LocalNetworkPermissionException : Exception(
    "Zugriff auf das lokale Netzwerk ist nicht erlaubt. In den App-Einstellungen unter " +
        "Berechtigungen „Geräte in der Nähe“ / „Lokales Netzwerk“ erlauben.",
)
