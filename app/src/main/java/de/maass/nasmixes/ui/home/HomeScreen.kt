package de.maass.nasmixes.ui.home

import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyHorizontalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.carousel.HorizontalMultiBrowseCarousel
import androidx.compose.material3.carousel.rememberCarouselState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.maass.nasmixes.data.db.PlaylistEntity
import de.maass.nasmixes.data.db.PlaylistKind
import de.maass.nasmixes.data.db.PlaylistStatus
import de.maass.nasmixes.data.db.TrackEntity
import de.maass.nasmixes.ui.components.Artwork
import de.maass.nasmixes.ui.components.MixCollage
import de.maass.nasmixes.ui.components.formatMinutes
import de.maass.nasmixes.work.SyncState

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun HomeScreen(
    contentPadding: PaddingValues,
    onOpenPlaylist: (Long) -> Unit,
    onOpenSettings: () -> Unit,
    vm: HomeViewModel = hiltViewModel(),
) {
    val playlists by vm.playlists.collectAsStateWithLifecycle()
    val configured by vm.configured.collectAsStateWithLifecycle()
    val sync by vm.sync.collectAsStateWithLifecycle()
    val quickPicks by vm.quickPicks.collectAsStateWithLifecycle()
    val scroll = TopAppBarDefaults.enterAlwaysScrollBehavior()

    var genreFilter by rememberSaveable { mutableStateOf<String?>(null) }
    val all = playlists.orEmpty()
    val visible = all.filter { genreFilter == null || genreFilter in it.genreList }
    val auto = visible.filter { (it.kind == PlaylistKind.GENRE || it.kind == PlaylistKind.COMBINED) && !it.pinned }
    val mine = visible.filter { it.kind == PlaylistKind.CUSTOM || (it.pinned && it.kind != PlaylistKind.LIKES) }
    // newest month first; not affected by the genre filter (likes span genres)
    val likes = all.filter { it.kind == PlaylistKind.LIKES }.sortedByDescending { it.createdAt }
    val genres = all.flatMap { it.genreList }.distinct().sorted()

    Column(Modifier.fillMaxSize().nestedScroll(scroll.nestedScrollConnection)) {
        TopAppBar(
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(28.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Rounded.PlayArrow, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onPrimary)
                    }
                    Spacer(Modifier.width(8.dp))
                    Text("NAS Mixes", fontWeight = FontWeight.Bold)
                }
            },
            actions = {
                IconButton(onClick = vm::refreshNow, enabled = configured == true && !sync.running) {
                    Icon(Icons.Rounded.Refresh, "Jetzt neu mischen")
                }
                IconButton(onClick = onOpenSettings) { Icon(Icons.Rounded.Settings, "Einstellungen") }
            },
            scrollBehavior = scroll,
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = MaterialTheme.colorScheme.background,
                scrolledContainerColor = MaterialTheme.colorScheme.background,
            ),
        )

        LazyColumn(
            contentPadding = PaddingValues(bottom = contentPadding.calculateBottomPadding() + 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                AnimatedVisibility(sync.running, enter = expandVertically(), exit = shrinkVertically()) {
                    SyncCard(sync)
                }
            }

            if (genres.size > 1) item {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    item { GenreChip("Alle", genreFilter == null) { genreFilter = null } }
                    items(genres) { g -> GenreChip(g, genreFilter == g) { genreFilter = if (genreFilter == g) null else g } }
                }
            }

            when {
                configured == false -> item { OnboardingCard(onOpenSettings) }
                playlists != null && all.isEmpty() && !sync.running -> item { EmptyCard(vm::refreshNow) }
                playlists == null -> item {
                    Box(Modifier.fillMaxWidth().padding(48.dp), contentAlignment = Alignment.Center) { LoadingIndicator() }
                }
            }

            if (auto.isNotEmpty()) {
                item { SectionHeader("Deine Mixe", "Jeden Tag neu gemischt · ca. 1 Stunde") }
                item {
                    val state = rememberCarouselState { auto.size }
                    HorizontalMultiBrowseCarousel(
                        state = state,
                        preferredItemWidth = 260.dp,
                        itemSpacing = 12.dp,
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        modifier = Modifier.fillMaxWidth().height(300.dp),
                    ) { i ->
                        val p = auto[i]
                        MixCarouselItem(
                            p,
                            Modifier.maskClip(RoundedCornerShape(24.dp)),
                            onClick = { onOpenPlaylist(p.id) },
                            onPlay = { vm.play(p) },
                        )
                    }
                }
            }

            if (quickPicks.isNotEmpty() && genreFilter == null) {
                item { SectionHeader("Schnellauswahl", "Titel aus deinen Mixen") }
                item { QuickPicks(quickPicks, vm::playQuickPick) }
            }

            if (likes.isNotEmpty() && genreFilter == null) {
                item { SectionHeader("Deine Likes", "Jeden Monat eine eigene Playlist") }
                item {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        items(likes, key = { it.id }) { p -> MixTile(p) { onOpenPlaylist(p.id) } }
                    }
                }
            }

            if (mine.isNotEmpty()) {
                item { SectionHeader("Behalten", "Angepinnte und eigene Mixe") }
                item {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        items(mine, key = { it.id }) { p -> MixTile(p) { onOpenPlaylist(p.id) } }
                    }
                }
            }
        }
    }
}

@Composable
private fun GenreChip(label: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label) },
        shape = RoundedCornerShape(10.dp),
        colors = FilterChipDefaults.filterChipColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            selectedContainerColor = MaterialTheme.colorScheme.onSurface,
            selectedLabelColor = MaterialTheme.colorScheme.surface,
        ),
        border = null,
    )
}

@Composable
private fun SectionHeader(title: String, subtitle: String? = null) {
    Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 8.dp)) {
        subtitle?.let {
            Text(it, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SyncCard(sync: SyncState) {
    Card(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
        shape = RoundedCornerShape(20.dp),
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.CloudDownload, null)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(sync.phase, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (sync.detail.isNotBlank()) Text(sync.detail, style = MaterialTheme.typography.bodySmall)
                }
            }
            Spacer(Modifier.height(12.dp))
            if (sync.total > 0) {
                LinearWavyProgressIndicator(
                    progress = { sync.done.toFloat() / sync.total },
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                LinearWavyProgressIndicator(Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun OnboardingCard(onOpenSettings: () -> Unit) {
    Card(
        Modifier.fillMaxWidth().padding(16.dp),
        shape = RoundedCornerShape(28.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
    ) {
        Column(Modifier.padding(24.dp)) {
            Icon(Icons.Rounded.Dns, null, Modifier.size(40.dp))
            Spacer(Modifier.height(12.dp))
            Text("Verbinde dein NAS", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(4.dp))
            Text(
                "Gib deine Samba-Freigabe an. NAS Mixes liest die Genres deiner MP3s, " +
                    "stellt daraus täglich neue Mixe von etwa einer Stunde zusammen und lädt sie für unterwegs herunter.",
                style = MaterialTheme.typography.bodyMedium,
            )
            Spacer(Modifier.height(16.dp))
            Button(onClick = onOpenSettings) { Text("Jetzt einrichten") }
        }
    }
}

@Composable
private fun EmptyCard(onRefresh: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("Noch keine Mixe", style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(4.dp))
        Text(
            "Scanne deine Bibliothek und erstelle die ersten Mixe.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(16.dp))
        Button(onClick = onRefresh) { Text("Mixe erstellen") }
    }
}

@Composable
private fun MixCarouselItem(p: PlaylistEntity, modifier: Modifier, onClick: () -> Unit, onPlay: () -> Unit) {
    Box(modifier.fillMaxSize().clickable(onClick = onClick)) {
        MixCollage(p.coverList, p.name, Modifier.fillMaxSize(), RoundedCornerShape(0.dp), square = false)
        Column(
            Modifier.align(Alignment.BottomStart).padding(16.dp).fillMaxWidth(0.75f),
        ) {
            Text(
                p.name, color = Color.White, style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(
                statusLine(p), color = Color.White.copy(alpha = 0.8f),
                style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
        }
        if (p.status == PlaylistStatus.READY) {
            FilledIconButton(
                onClick = onPlay,
                modifier = Modifier.align(Alignment.BottomEnd).padding(12.dp).size(48.dp),
                colors = IconButtonDefaults.filledIconButtonColors(containerColor = Color.White, contentColor = Color.Black),
            ) { Icon(Icons.Rounded.PlayArrow, "Abspielen") }
        }
    }
}

@Composable
private fun MixTile(p: PlaylistEntity, onClick: () -> Unit) {
    Column(Modifier.width(150.dp).clickable(onClick = onClick)) {
        Box {
            MixCollage(p.coverList, p.name, Modifier.fillMaxWidth(), RoundedCornerShape(12.dp))
            if (p.kind == PlaylistKind.LIKES) Icon(
                Icons.Rounded.Favorite, null, tint = Color.White,
                modifier = Modifier.align(Alignment.TopEnd).padding(8.dp).size(18.dp),
            ) else if (p.pinned) Icon(
                Icons.Rounded.PushPin, "Angepinnt", tint = Color.White,
                modifier = Modifier.align(Alignment.TopEnd).padding(8.dp).size(18.dp),
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(p.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(
            statusLine(p), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis,
        )
    }
}

private fun statusLine(p: PlaylistEntity): String = when (p.status) {
    PlaylistStatus.READY -> "${p.subtitle} · ${formatMinutes(p.totalDurationMs)}"
    PlaylistStatus.PENDING -> "Wartet auf Download …"
    PlaylistStatus.DOWNLOADING -> "Lädt … ${p.downloadedCount}/${p.trackCount}"
    PlaylistStatus.FAILED -> "Download fehlgeschlagen"
}

@Composable
private fun QuickPicks(tracks: List<TrackEntity>, onPlay: (Int) -> Unit) {
    LazyHorizontalGrid(
        rows = GridCells.Fixed(4),
        modifier = Modifier.fillMaxWidth().height(64.dp * 4),
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        itemsIndexed(tracks, key = { _, t -> t.path }) { i, t ->
            Row(
                Modifier.width(300.dp).height(64.dp).clip(RoundedCornerShape(8.dp)).clickable { onPlay(i) },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Artwork(t.coverPath, Modifier.size(48.dp), RoundedCornerShape(6.dp), seed = t.album)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(t.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        "${t.artist} · ${t.album}".trimEnd(' ', '·'), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}
