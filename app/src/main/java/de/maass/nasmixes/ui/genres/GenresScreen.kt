package de.maass.nasmixes.ui.genres

import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.Switch
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.ListItem
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.maass.nasmixes.ui.components.formatMinutes

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun GenresScreen(
    contentPadding: PaddingValues,
    onMixCreated: (Long) -> Unit,
    vm: GenresViewModel = hiltViewModel(),
) {
    val genres by vm.genres.collectAsStateWithLifecycle()
    val selected by vm.selected.collectAsStateWithLifecycle()
    val syncing by vm.syncRunning.collectAsStateWithLifecycle()
    val plan by vm.plan.collectAsStateWithLifecycle()
    val noOwnMix by vm.noOwnMix.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }

    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text("Genres", fontWeight = FontWeight.Bold) },
            actions = {
                if (selected.isNotEmpty()) TextButton(onClick = vm::clear) { Text("Auswahl löschen") }
            },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
        )
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        ) {
            Text(
                if (selected.isEmpty())
                    "Wähle die Genres für deine Mixe. Ohne Auswahl werden die vier größten Genres verwendet."
                else
                    "Aus den gewählten Genres entstehen Mixe von ca. einer Stunde – Genres mit mehr Musik bekommen mehr.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                leadingIcon = { Icon(Icons.Rounded.Search, null) },
                placeholder = { Text("Genre suchen") },
                singleLine = true,
                shape = RoundedCornerShape(28.dp),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(16.dp))
            when {
                genres == null -> LoadingIndicator(Modifier.align(Alignment.CenterHorizontally))
                genres!!.isEmpty() -> Column {
                    Text("Noch keine Titel in der Bibliothek.", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(onClick = vm::scanLibrary, enabled = !syncing) {
                        Icon(Icons.Rounded.Sync, null); Spacer(Modifier.width(8.dp)); Text("Bibliothek scannen")
                    }
                }
                else -> FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    genres!!.filter { query.isBlank() || it.genre.contains(query.trim(), ignoreCase = true) }
                        .forEach { g ->
                            val isSel = g.genre in selected
                            FilterChip(
                                selected = isSel,
                                onClick = { vm.toggle(g.genre) },
                                label = {
                                    Column(Modifier.padding(vertical = 6.dp)) {
                                        Text(g.genre, style = MaterialTheme.typography.labelLarge)
                                        Text(
                                            "${g.trackCount} Titel · ${formatMinutes(g.totalDurationMs)}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                },
                                leadingIcon = if (isSel) { { Icon(Icons.Rounded.Check, null, Modifier.size(18.dp)) } } else null,
                                shape = RoundedCornerShape(12.dp),
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                ),
                            )
                        }
                }
            }
            plan?.takeIf { it.genres.isNotEmpty() }?.let { p ->
                Spacer(Modifier.height(24.dp))
                Text("Nächste Neuerstellung", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(
                    "Mit „Eigene Mixe“ aus bekommt ein Genre keinen eigenen Mix, seine Titel landen aber weiter in „Dein Mix“.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(4.dp))
                p.genres.forEach { g ->
                    val n = p.ownMixes[g] ?: 0
                    val enabled = g !in noOwnMix
                    ListItem(
                        headlineContent = { Text(g) },
                        supportingContent = {
                            Text(
                                when {
                                    !enabled && p.combined -> "Nur in „Dein Mix“"
                                    !enabled -> "Kein Mix"
                                    n == 1 -> "1 eigener Mix"
                                    else -> "$n eigene Mixe"
                                }
                            )
                        },
                        trailingContent = {
                            // the whole row toggles (bigger touch target, one accessibility node)
                            Switch(checked = enabled, onCheckedChange = null)
                        },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        modifier = Modifier.toggleable(value = enabled, role = Role.Switch) { vm.setOwnMix(g, it) },
                    )
                }
                ListItem(
                    headlineContent = { Text("„Dein Mix“") },
                    supportingContent = { Text(if (p.combined) "Alle Genres zusammen" else "Aus (in den Einstellungen)") },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                )
            }
            Spacer(Modifier.height(24.dp))
        }

        Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)) {
            Row(
                Modifier.fillMaxWidth().padding(16.dp).padding(bottom = contentPadding.calculateBottomPadding()),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedButton(
                    onClick = { vm.createCustomMix(onMixCreated) },
                    enabled = selected.isNotEmpty(),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Rounded.AutoAwesome, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Einmal-Mix")
                }
                Button(onClick = vm::regenerateAll, enabled = !syncing, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Rounded.Sync, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Neu mischen")
                }
            }
        }
    }
}
