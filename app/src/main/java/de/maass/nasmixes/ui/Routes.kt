package de.maass.nasmixes.ui

import kotlinx.serialization.Serializable

@Serializable data object HomeRoute
@Serializable data object GenresRoute
@Serializable data object SettingsRoute
@Serializable data class PlaylistRoute(val id: Long)
