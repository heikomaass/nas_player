package de.maass.nasmixes.ui.components

import de.maass.nasmixes.playback.PlaceholderArt
import android.graphics.BitmapFactory
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.palette.graphics.Palette
import coil3.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.absoluteValue

private val placeholderPalettes = PlaceholderArt.palettes.map { (a, b) -> listOf(Color(a), Color(b)) }

@Composable
fun Artwork(
    path: String?,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(8.dp),
    seed: String = path.orEmpty(),
    iconSize: Dp = 28.dp,
) {
    // a cover file can vanish (cleanup, storage cleared) – then draw the placeholder instead of nothing
    val existing = remember(path) { path?.takeIf { File(it).exists() } }
    Box(modifier.clip(shape), contentAlignment = Alignment.Center) {
        if (existing != null) {
            AsyncImage(
                model = File(existing),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            val colors = placeholderPalettes[PlaceholderArt.paletteIndex(seed)]
            Box(
                Modifier.fillMaxSize().background(Brush.linearGradient(colors)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.MusicNote, null, tint = Color.White.copy(alpha = 0.85f), modifier = Modifier.size(iconSize))
            }
        }
    }
}

/** 2×2 cover collage like the YouTube Music mix tiles. */
@Composable
fun MixCollage(
    covers: List<String>,
    seed: String,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(16.dp),
    square: Boolean = true,
) {
    Box(modifier.then(if (square) Modifier.aspectRatio(1f) else Modifier).clip(shape).background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
        if (covers.size >= 4) {
            Column(Modifier.fillMaxSize()) {
                for (row in 0..1) Row(Modifier.fillMaxWidth().weight(1f)) {
                    for (col in 0..1) Artwork(
                        covers[row * 2 + col],
                        Modifier.weight(1f).fillMaxSize(),
                        shape = RoundedCornerShape(0.dp),
                    )
                }
            }
        } else {
            Artwork(covers.firstOrNull(), Modifier.fillMaxSize(), RoundedCornerShape(0.dp), seed = seed, iconSize = 48.dp)
        }
        // subtle bottom shade for legibility of overlays
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(0.6f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.45f))
            )
        )
    }
}

/** Dominant dark colour of a cover, for gradient backgrounds. */
@Composable
fun rememberCoverColor(path: String?, fallback: Color = MaterialTheme.colorScheme.primaryContainer): Color {
    val color by produceState(fallback, path) {
        value = withContext(Dispatchers.IO) {
            path?.let { p ->
                runCatching {
                    val bmp = BitmapFactory.decodeFile(p, BitmapFactory.Options().apply { inSampleSize = 4 })
                    val palette = Palette.from(bmp).generate()
                    bmp.recycle()
                    val swatch = palette.darkVibrantSwatch ?: palette.dominantSwatch ?: palette.darkMutedSwatch
                    swatch?.rgb?.let { ensureDark(Color(it)) }
                }.getOrNull()
            } ?: fallback
        }
    }
    return remember(color) { color }
}

/** Keeps gradient backgrounds dark enough for white text (YouTube-Music style). */
fun ensureDark(c: Color): Color {
    var color = c
    repeat(4) { if (color.luminance() > 0.18f) color = lerp(color, Color.Black, 0.3f) }
    return color
}

fun formatDuration(ms: Long): String {
    val totalSec = ms / 1000
    val h = totalSec / 3600
    val m = (totalSec % 3600) / 60
    val s = totalSec % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

fun formatMinutes(ms: Long): String {
    val min = (ms + 30_000) / 60_000
    return if (min >= 60) "${min / 60} Std. ${min % 60} Min." else "$min Min."
}
