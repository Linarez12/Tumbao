package com.osbin.tumbao.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.osbin.tumbao.data.StartTab

enum class Tab { Home, Search, Library, Profile }

sealed interface Route {
    data class Shelf(val c: Collection) : Route
    data class PlaylistPage(val id: String) : Route
    data object Settings : Route
    data class Artist(val id: String) : Route
    data class Online(val id: String) : Route
    data object Recap : Route
    data object Diagnostics : Route
    data class Import(val text: String? = null) : Route
    data object Pachanga : Route
    data class PachangaGuest(val url: String? = null) : Route
    data class PachangaRemote(val code: String) : Route
}

/** Navegación simple: pestaña actual + pila de pantallas encima. */
class Nav(start: StartTab) {
    var tab by mutableStateOf(when (start) { StartTab.Search -> Tab.Search; StartTab.Library -> Tab.Library; else -> Tab.Home })
    val stack = mutableStateListOf<Route>()
    var bottomPadding: Dp by mutableStateOf(0.dp)
    var playerOpen by mutableStateOf(false)
    /** Búsqueda pedida desde otra pantalla (p. ej. tocar un artista). */
    var pendingSearch by mutableStateOf<String?>(null)
    fun search(q: String) { pendingSearch = q; select(Tab.Search) }
    val top get() = stack.lastOrNull()

    fun push(r: Route) { stack.add(r) }
    fun pop(): Boolean = if (stack.isNotEmpty()) { stack.removeAt(stack.lastIndex); true } else false
    fun select(t: Tab) { stack.clear(); tab = t }
}

val LocalNav = staticCompositionLocalOf<Nav> { error("Nav no disponible") }
