package de.maass.nasmixes.ui.settings

import android.app.NotificationManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.text.format.DateUtils
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import de.maass.nasmixes.data.smb.LocalNetworkAccess
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SettingsScreen(
    contentPadding: PaddingValues,
    onBack: (() -> Unit)?,
    vm: SettingsViewModel = hiltViewModel(),
) {
    val form by vm.form.collectAsStateWithLifecycle()
    val test by vm.test.collectAsStateWithLifecycle()
    val mix by vm.mix.collectAsStateWithLifecycle()
    val status by vm.status.collectAsStateWithLifecycle()
    val trackCount by vm.trackCount.collectAsStateWithLifecycle()
    val sync by vm.sync.collectAsStateWithLifecycle()
    val storage by vm.storage.collectAsStateWithLifecycle()
    val keyLocation by vm.keyLocation.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var pendingNetworkAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    var networkDenied by remember { mutableStateOf(false) }
    val networkPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        networkDenied = !granted
        if (granted) pendingNetworkAction?.invoke()
        pendingNetworkAction = null
    }
    // Runs [action] once the local-network permission (Android 17+) is granted.
    fun withLocalNetwork(action: () -> Unit) {
        if (LocalNetworkAccess.isGranted(context)) { networkDenied = false; action() }
        else { pendingNetworkAction = action; networkPermission.launch(LocalNetworkAccess.PERMISSION) }
    }
    var showPassword by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current

    LaunchedEffect(sync?.running) { vm.refreshStorage() }

    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text("Einstellungen", fontWeight = FontWeight.Bold) },
            navigationIcon = {
                onBack?.let { IconButton(onClick = it) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Zurück") } }
            },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
        )
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = contentPadding.calculateBottomPadding() + 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Section("Samba-Freigabe") {
                Field("Server (IP oder Name)", form.host, "z. B. 192.168.1.10 oder smb://nas/Musik") { vm.update { copy(host = it) } }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Field("Freigabe", form.share, "Musik", Modifier.weight(1f)) { vm.update { copy(share = it) } }
                    Field("Unterordner", form.path, "optional", Modifier.weight(1f)) { vm.update { copy(path = it) } }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Field("Benutzer", form.user, "", Modifier.weight(1f)) { vm.update { copy(user = it) } }
                    Field("Domäne", form.domain, "optional", Modifier.weight(0.6f)) { vm.update { copy(domain = it) } }
                }
                OutlinedTextField(
                    value = form.password,
                    onValueChange = { v -> vm.update { copy(password = v) } },
                    label = { Text("Passwort") },
                    placeholder = { if (form.hasStoredPassword) Text("•••••••• (gespeichert)") },
                    singleLine = true,
                    visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    trailingIcon = {
                        IconButton(onClick = { showPassword = !showPassword }) {
                            Icon(if (showPassword) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility, "Passwort anzeigen")
                        }
                    },
                    supportingText = { Text("Verschlüsselt mit einem Schlüssel im Android Keystore ($keyLocation).") },
                    modifier = Modifier.fillMaxWidth(),
                )
                SwitchRow(
                    "Nur verschlüsselte Verbindung",
                    "Erlaubt nur SMB 3 mit Verschlüsselung. Ausschalten nur für alte NAS ohne SMB3.",
                    form.requireEncryption,
                ) { v -> vm.update { copy(requireEncryption = v) } }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton(onClick = { focus.clearFocus(); withLocalNetwork { vm.testConnection() } }, enabled = form.host.isNotBlank() && (form.share.isNotBlank() || form.host.contains('/')) && test != TestState.Running) {
                        Text("Verbindung testen")
                    }
                    Button(onClick = { focus.clearFocus(); withLocalNetwork { vm.save() } }, enabled = form.dirty) { Text("Speichern") }
                }
                if (networkDenied && !LocalNetworkAccess.isGranted(context)) {
                    StatusLine(
                        Icons.Rounded.ErrorOutline,
                        "Ohne Zugriff auf das lokale Netzwerk kann die App dein NAS nicht erreichen.",
                        MaterialTheme.colorScheme.error,
                    )
                    FilledTonalButton(onClick = {
                        context.startActivity(
                            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                        )
                    }) { Text("App-Berechtigungen öffnen") }
                }
                when (val t = test) {
                    TestState.Running -> Row(verticalAlignment = Alignment.CenterVertically) {
                        LoadingIndicator(Modifier.size(32.dp)); Spacer(Modifier.width(8.dp)); Text("Verbinde …")
                    }
                    is TestState.Ok -> Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        StatusLine(Icons.Rounded.CheckCircle, t.message, Color(0xFF7BD88F))
                        if (t.encrypted) StatusLine(Icons.Rounded.Lock, t.security, Color(0xFF7BD88F))
                        else StatusLine(Icons.Rounded.LockOpen, t.security, Color(0xFFFFB74D))
                    }
                    is TestState.Error -> StatusLine(Icons.Rounded.ErrorOutline, t.message, MaterialTheme.colorScheme.error)
                    TestState.Idle -> Unit
                }
            }

            Section("Automatisch neu mischen") {
                Text("Intervall", style = MaterialTheme.typography.labelLarge)
                val options = listOf(12 to "12 Std.", 24 to "Täglich", 72 to "3 Tage", 168 to "Woche")
                Row(horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)) {
                    options.forEachIndexed { i, (hours, label) ->
                        ToggleButton(
                            checked = mix.refreshIntervalHours == hours,
                            onCheckedChange = { vm.setMix { copy(refreshIntervalHours = hours) } },
                            shapes = when (i) {
                                0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                                options.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                                else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                            },
                            modifier = Modifier.weight(1f).semantics { role = Role.RadioButton },
                        ) { Text(label, maxLines = 1) }
                    }
                }
                Spacer(Modifier.height(12.dp))
                Text("Anzahl Mixe", style = MaterialTheme.typography.labelLarge)
                Text(
                    "Genres mit mehr Musik bekommen mehr Mixe. Jedes gewählte Genre bekommt mindestens einen.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                val counts = listOf(4, 6, 8, 12)
                Row(horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)) {
                    counts.forEachIndexed { i, n ->
                        ToggleButton(
                            checked = mix.mixCount == n,
                            onCheckedChange = { vm.setMix { copy(mixCount = n) } },
                            shapes = when (i) {
                                0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                                counts.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                                else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                            },
                            modifier = Modifier.weight(1f).semantics { role = Role.RadioButton },
                        ) { Text("$n", maxLines = 1) }
                    }
                }
                SwitchRow("Nur im WLAN", "Mixe werden nachts über WLAN geladen", mix.wifiOnly) { vm.setMix { copy(wifiOnly = it) } }
                SwitchRow("Nur beim Laden", "Schont den Akku", mix.chargingOnly) { vm.setMix { copy(chargingOnly = it) } }
                SwitchRow("„Dein Mix“", "Zusätzlicher Mix aus allen gewählten Genres", mix.combinedMix) { vm.setMix { copy(combinedMix = it) } }
            }

            Section("Bibliothek") {
                val st = status
                InfoRow("Titel in der Bibliothek", "$trackCount")
                InfoRow("Offline gespeichert", Formatter.formatShortFileSize(context, storage))
                InfoRow("Letzter Scan", st?.lastScanAt?.takeIf { it > 0 }?.let { DateUtils.getRelativeTimeSpanString(it).toString() } ?: "nie")
                InfoRow("Zuletzt neu gemischt", st?.lastRefreshAt?.takeIf { it > 0 }?.let { DateUtils.getRelativeTimeSpanString(it).toString() } ?: "nie")
                st?.lastError?.let { StatusLine(Icons.Rounded.ErrorOutline, "Letzter Fehler: $it", MaterialTheme.colorScheme.error) }
                if (sync?.running == true) {
                    Text("${sync?.phase} ${sync?.detail}", style = MaterialTheme.typography.bodySmall)
                    OutlinedButton(onClick = vm::cancelSync) { Text("Abbrechen") }
                } else Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(onClick = vm::scan) { Text("Scannen") }
                    Button(onClick = vm::refreshMixes) { Text("Jetzt neu mischen") }
                }
            }

            if (Build.VERSION.SDK_INT >= 36) {
                val nm = context.getSystemService(NotificationManager::class.java)
                if (!nm.canPostPromotedNotifications()) {
                    Section("Live Updates") {
                        Text(
                            "Erlaube Live Updates, damit der Download-Fortschritt als Chip in der Statusleiste " +
                                "und auf dem Sperrbildschirm erscheint.",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        OutlinedButton(onClick = {
                            context.startActivity(
                                Intent(Settings.ACTION_APP_NOTIFICATION_PROMOTION_SETTINGS)
                                    .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                            )
                        }) { Text("Live Updates aktivieren") }
                    }
                }
            }
        }
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Card(
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            content()
        }
    }
}

@Composable
private fun Field(label: String, value: String, hint: String, modifier: Modifier = Modifier.fillMaxWidth(), onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        placeholder = { if (hint.isNotEmpty()) Text(hint) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
        modifier = modifier,
    )
}

@Composable
private fun SwitchRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = { Text(subtitle) },
        trailingContent = { Switch(checked = checked, onCheckedChange = onChange) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    )
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun StatusLine(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = color, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(8.dp))
        Text(text, color = color, style = MaterialTheme.typography.bodyMedium)
    }
}

