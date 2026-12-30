package de.maass.nasmixes.data.smb

import com.hierynomus.msdtyp.AccessMask
import com.hierynomus.msfscc.FileAttributes
import com.hierynomus.mssmb2.SMB2CreateDisposition
import com.hierynomus.mssmb2.SMB2Dialect
import com.hierynomus.mssmb2.SMB3EncryptionCipher
import com.hierynomus.mssmb2.SMB2ShareAccess
import com.hierynomus.protocol.commons.EnumWithValue.EnumUtils
import com.hierynomus.smbj.SMBClient
import com.hierynomus.smbj.SmbConfig
import com.hierynomus.smbj.auth.AuthenticationContext
import com.hierynomus.smbj.connection.Connection
import com.hierynomus.smbj.session.Session
import com.hierynomus.smbj.share.DiskShare
import com.hierynomus.smbj.share.File
import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import de.maass.nasmixes.data.settings.SmbSettings
import java.io.Closeable
import java.util.EnumSet
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

data class RemoteFile(val path: String, val size: Long, val lastModified: Long)

/** An open SMB share. Not thread-confined: smbj multiplexes requests over one connection. */
class SmbShareHandle internal constructor(
    private val client: SMBClient,
    private val connection: Connection,
    private val session: Session,
    val share: DiskShare,
    val basePath: String,
    val security: SmbSecurity,
) : Closeable {

    /** Recursively lists all files below [basePath] whose name matches [filter]. */
    fun walk(filter: (String) -> Boolean, onDirectory: (String) -> Unit = {}): List<RemoteFile> {
        val out = mutableListOf<RemoteFile>()
        val stack = ArrayDeque<String>().apply { add(basePath) }
        while (stack.isNotEmpty()) {
            val dir = stack.removeLast()
            onDirectory(dir)
            val entries = runCatching { share.list(dir) }.getOrElse { continue }
            for (e in entries) {
                val name = e.fileName
                if (name == "." || name == ".." || name.startsWith(".")) continue
                val path = if (dir.isEmpty()) name else "$dir\\$name"
                val isDir = EnumUtils.isSet(e.fileAttributes, FileAttributes.FILE_ATTRIBUTE_DIRECTORY)
                if (isDir) stack.add(path)
                else if (filter(name)) out += RemoteFile(path, e.endOfFile, e.lastWriteTime.toEpochMillis())
            }
        }
        return out
    }

    fun openRead(path: String): File = share.openFile(
        path,
        EnumSet.of(AccessMask.GENERIC_READ),
        null,
        SMB2ShareAccess.ALL,
        SMB2CreateDisposition.FILE_OPEN,
        null,
    )

    override fun close() {
        runCatching { share.close() }
        runCatching { session.close() }
        runCatching { connection.close() }
        runCatching { client.close() }
    }
}

/** What was actually negotiated with the server. */
data class SmbSecurity(
    val dialect: String,
    val encrypted: Boolean,
    val cipher: String?,
) {
    val summary: String
        get() = if (encrypted) "$dialect, verschlüsselt" + (cipher?.let { " ($it)" } ?: "")
        else "$dialect, UNVERSCHLÜSSELT"
}

class SmbSecurityException(message: String, cause: Throwable? = null) : Exception(message, cause)

data class SmbTestReport(val folders: Int, val mp3s: Int, val security: SmbSecurity)

@Singleton
class SmbSource @Inject constructor(
    @param:ApplicationContext private val context: Context,
) {

    fun open(s: SmbSettings): SmbShareHandle {
        require(s.isConfigured) { "Samba-Server ist nicht konfiguriert" }
        if (!LocalNetworkAccess.isGranted(context)) throw LocalNetworkPermissionException()
        val builder = SmbConfig.builder()
            .withTimeout(30, TimeUnit.SECONDS)
            .withSoTimeout(45, TimeUnit.SECONDS)
            // Always encrypt when the server can (SMB 3.x), even if it doesn't insist.
            .withEncryptData(true)
        if (s.requireEncryption) {
            builder
                .withDialects(SMB2Dialect.SMB_3_1_1, SMB2Dialect.SMB_3_0_2, SMB2Dialect.SMB_3_0)
                .withSigningRequired(true)
        }
        val client = SMBClient(builder.build())
        try {
            val (host, port) = parseHost(s.host)
            val connection = try {
                if (port != null) client.connect(host, port) else client.connect(host)
            } catch (e: Exception) {
                if (s.requireEncryption && isNegotiationFailure(e)) throw SmbSecurityException(
                    "Der Server spricht kein SMB3 und kann daher nicht verschlüsseln. " +
                        "Auf dem NAS „server min protocol = SMB3“ setzen oder in der App " +
                        "„Nur verschlüsselte Verbindung“ ausschalten.", e,
                )
                throw e
            }
            if (s.requireEncryption && s.username.isBlank()) {
                throw SmbSecurityException("Gastzugänge können nicht verschlüsselt werden – bitte Benutzer und Passwort angeben.")
            }
            val auth = if (s.username.isBlank()) AuthenticationContext.guest()
            else AuthenticationContext(s.username, s.password.toCharArray(), s.domain.ifBlank { null })
            val session = connection.authenticate(auth)
            val security = securityOf(connection, session)
            if (s.requireEncryption && !security.encrypted) {
                runCatching { session.close() }
                throw SmbSecurityException(
                    "Verbindung wäre unverschlüsselt (${security.dialect}). " +
                        "Auf dem NAS „server smb encrypt = required“ setzen.",
                )
            }
            val share = session.connectShare(s.share) as? DiskShare
                ?: error("„${s.share}“ ist keine Dateifreigabe")
            val base = s.basePath.replace('/', '\\').trim('\\')
            if (base.isNotEmpty() && !share.folderExists(base)) {
                error("Ordner „${s.basePath}“ existiert nicht in der Freigabe")
            }
            return SmbShareHandle(client, connection, session, share, base, security)
        } catch (t: Throwable) {
            client.close()
            throw t
        }
    }

    private fun securityOf(connection: Connection, session: Session): SmbSecurity {
        val ctx = connection.connectionContext
        val dialect = when (ctx.negotiatedProtocol.dialect) {
            SMB2Dialect.SMB_3_1_1 -> "SMB 3.1.1"
            SMB2Dialect.SMB_3_0_2 -> "SMB 3.0.2"
            SMB2Dialect.SMB_3_0 -> "SMB 3.0"
            SMB2Dialect.SMB_2_1 -> "SMB 2.1"
            SMB2Dialect.SMB_2_0_2 -> "SMB 2.0.2"
            else -> "SMB 2.x"
        }
        val encrypted = runCatching { session.shouldEncryptData() }.getOrDefault(false)
        val cipher = if (!encrypted) null else when (ctx.cipherId) {
            null -> "AES-128-CCM" // SMB 3.0/3.0.2 have no cipher negotiation, CCM is fixed
            SMB3EncryptionCipher.AES_128_GCM -> "AES-128-GCM"
            SMB3EncryptionCipher.AES_128_CCM -> "AES-128-CCM"
            else -> "AES"
        }
        return SmbSecurity(dialect, encrypted, cipher)
    }

    private fun isNegotiationFailure(e: Throwable): Boolean {
        var t: Throwable? = e
        while (t != null) {
            val m = t.message.orEmpty().lowercase()
            if ("dialect" in m || "negotiat" in m || "not supported" in m) return true
            t = t.cause
        }
        return false
    }

    /** Opens the share and counts MP3s in the first directory level – for the settings screen. */
    fun test(s: SmbSettings): SmbTestReport = open(s).use { h ->
        val top = h.share.list(h.basePath)
        val dirs = top.count {
            it.fileName !in setOf(".", "..") &&
                EnumUtils.isSet(it.fileAttributes, FileAttributes.FILE_ATTRIBUTE_DIRECTORY)
        }
        val mp3 = top.count { it.fileName.endsWith(".mp3", ignoreCase = true) }
        SmbTestReport(dirs, mp3, h.security)
    }

    private fun parseHost(raw: String): Pair<String, Int?> {
        val h = raw.trim().removePrefix("smb://").substringBefore('/')
        val idx = h.lastIndexOf(':')
        return if (idx > 0 && h.substring(idx + 1).all(Char::isDigit)) {
            h.substring(0, idx) to h.substring(idx + 1).toInt()
        } else h to null
    }
}
