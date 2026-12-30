package de.maass.nasmixes.domain

import de.maass.nasmixes.data.db.TrackEntity

/** "Artist A, Artist B, Artist C und mehr" – the line under a mix name. */
fun mixSubtitle(tracks: List<TrackEntity>): String {
    val artists = tracks.map { it.artist }.filter { !it.startsWith("Unbekannt") }.distinct()
    return when {
        artists.isEmpty() -> "${tracks.size} Titel"
        artists.size <= 3 -> artists.joinToString(", ")
        else -> artists.take(3).joinToString(", ") + " und mehr"
    }
}

/** Up to four distinct covers for the collage, joined with '|'. */
fun mixCoverPaths(tracks: List<TrackEntity>): String =
    tracks.mapNotNull { it.coverPath }.distinct().take(4).joinToString("|")
