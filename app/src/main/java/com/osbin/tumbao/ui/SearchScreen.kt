package com.osbin.tumbao.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.osbin.tumbao.TumbaoApp
import com.osbin.tumbao.data.*
import androidx.compose.foundation.lazy.LazyRow
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import com.osbin.tumbao.playback.PlayerConnection
import kotlinx.coroutines.delay

private data class Mood(val label: String, val query: String, val color: Color, val icon: ImageVector)

private val MOODS = listOf(
    Mood("Relax", "música relajante chill", Color(0xFF59647A), Icons.Rounded.Spa),
    Mood("En camino", "canciones para viajar", Color(0xFF6D6A3E), Icons.Rounded.DirectionsBus),
    Mood("Energía", "música para entrenar", Color(0xFF6C6C4E), Icons.Rounded.Bolt),
    Mood("Buena vibra", "canciones alegres", Color(0xFF4F6B57), Icons.Rounded.WbSunny),
    Mood("Concentración", "lofi para estudiar", Color(0xFF5B6262), Icons.Rounded.Headphones),
    Mood("Fiesta", "reggaetón fiesta", Color(0xFF5A527A), Icons.Rounded.Celebration),
    Mood("Romance", "baladas románticas", Color(0xFF6F454B), Icons.Rounded.FavoriteBorder),
    Mood("Triste", "canciones tristes", Color(0xFF5C5C61), Icons.Rounded.WaterDrop),
    Mood("Dormir", "música para dormir", Color(0xFF524E6E), Icons.Rounded.Bedtime),
    Mood("Alabanza", "alabanzas cristianas", Color(0xFF6B5B3F), Icons.Rounded.WbTwilight),
    Mood("Marimba", "marimba guatemalteca", Color(0xFF5E4A3A), Icons.Rounded.Piano),
    Mood("Regional", "banda y corridos", Color(0xFF4C5E6E), Icons.Rounded.MusicNote),
)

@Composable
fun SearchScreen(player: PlayerConnection) {
    val nav = LocalNav.current
    val repo = TumbaoApp.repo
    val current by player.state.collectAsStateWithLifecycle()
    var text by rememberSaveable { mutableStateOf("") }
    var submitted by rememberSaveable { mutableStateOf("") }
    var results by remember { mutableStateOf<List<Song>>(emptyList()) }
    var filter by rememberSaveable { mutableStateOf(SearchFilter.All) }
    var items by remember { mutableStateOf<List<BrowseItem>>(emptyList()) }
    var suggestions by remember { mutableStateOf<List<String>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    val isLink = repo.importer.extractUrl(text)?.let { repo.importer.detect(it) } != null
    fun go(q: String) {
        if (repo.importer.extractUrl(q)?.let { repo.importer.detect(it) } != null) { nav.push(Route.Import(q)); return }
        text = q; submitted = q.trim(); focus.clearFocus()
        repo.library.settings.addSearch(q)
    }
    val recentSearches by repo.library.settings.searchHistory.collectAsStateWithLifecycle()

    LaunchedEffect(nav.pendingSearch) { nav.pendingSearch?.let { q -> nav.pendingSearch = null; go(q) } }
    LaunchedEffect(submitted, filter) {
        if (submitted.isBlank()) { results = emptyList(); return@LaunchedEffect }
        loading = true; suggestions = emptyList()
        coroutineScope {
            val songs = async { if (filter == SearchFilter.All || filter == SearchFilter.Songs) repo.search(submitted) else emptyList() }
            val other = async {
                if (filter == SearchFilter.Songs) emptyList()
                else runCatching { repo.searchItems(submitted, filter) }.getOrDefault(emptyList())
            }
            results = songs.await(); items = other.await()
        }
        loading = false
    }
    LaunchedEffect(text) {
        if (text.isBlank()) { submitted = ""; suggestions = emptyList(); return@LaunchedEffect }
        if (text == submitted || isLink) return@LaunchedEffect
        delay(250)
        suggestions = repo.suggestions(text).take(6)
    }

    LazyColumn(Modifier.fillMaxSize().statusBarsPadding(), contentPadding = PaddingValues(bottom = nav.bottomPadding)) {
        item { ScreenHeader("Buscar") { nav.push(Route.Settings) } }
        item { SearchField(text, { text = it }, "Canciones, artistas o un enlace…", onSearch = { go(text) }) }

        if (isLink) item {
            ImportBanner("Importar esta playlist", "Detecté un enlace de ${repo.importer.detect(text)?.label}") { nav.push(Route.Import(text)) }
        } else if (text.isNotBlank() && text != submitted) {
            items(suggestions) { s ->
                Row(Modifier.fillMaxWidth().clickable { go(s) }.padding(horizontal = 24.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Search, null, Modifier.size(20.dp), tint = T.muted)
                    Spacer(Modifier.width(16.dp))
                    Text(s, style = MaterialTheme.typography.bodyLarge)
                }
            }
        } else if (submitted.isNotBlank()) {
            item {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(SearchFilter.entries) { f ->
                        FilterChip(selected = filter == f, onClick = { filter = f }, label = { Text(f.label) },
                            colors = FilterChipDefaults.filterChipColors(containerColor = T.card, labelColor = T.text,
                                selectedContainerColor = T.accent, selectedLabelColor = T.onAccent),
                            border = null, shape = RoundedCornerShape(50))
                    }
                }
            }
            if (loading) item { Loading() }
            else if (results.isEmpty() && items.isEmpty()) item { EmptyHint("No encontré nada con ese filtro.") }
            else if (filter == SearchFilter.All) {
                // Resultado destacado (artista/álbum) arriba, como YouTube Music
                items.firstOrNull { it.kind == ItemKind.Artist || it.kind == ItemKind.Album }?.let { top ->
                    item { SectionHeader("Mejor resultado") }
                    item { BrowseRow(top) { openItem(top, nav, player) } }
                }
                if (results.isNotEmpty()) {
                    item { SectionHeader("Canciones", "Ver todas") { filter = SearchFilter.Songs } }
                    items(results.take(6), key = { "s" + it.id }) { s -> SongRow(s, player, isCurrent = current.current?.id == s.id, onClick = { player.playRadio(s) }) }
                }
                val groups = listOf(SearchFilter.Artists to ItemKind.Artist, SearchFilter.Albums to ItemKind.Album, SearchFilter.Playlists to ItemKind.Playlist)
                for ((f, k) in groups) {
                    val g = items.filter { it.kind == k }
                    if (g.isNotEmpty()) {
                        item { SectionHeader(f.label, "Ver más") { filter = f } }
                        item {
                            LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                                items(g, key = { it.browseId.orEmpty() }) { b -> BrowseCard(b, if (k == ItemKind.Artist) 110.dp else 140.dp) { openItem(b, nav, player) } }
                            }
                        }
                    }
                }
            } else if (filter == SearchFilter.Songs) {
                items(results, key = { "s" + it.id }) { s -> SongRow(s, player, isCurrent = current.current?.id == s.id, onClick = { player.playRadio(s) }) }
            } else {
                items(items, key = { (it.browseId ?: it.videoId).orEmpty() }) { b -> BrowseRow(b) { openItem(b, nav, player) } }
            }
        } else {
            if (recentSearches.isNotEmpty()) {
                item { SectionHeader("Búsquedas recientes", "Borrar") { repo.library.settings.clearSearches() } }
                items(recentSearches.take(8), key = { "h$it" }) { h ->
                    Row(Modifier.fillMaxWidth().clickable { go(h) }.padding(start = 24.dp, end = 12.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.History, null, Modifier.size(20.dp), tint = T.muted)
                        Spacer(Modifier.width(16.dp))
                        Text(h, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f), maxLines = 1)
                        IconButton(onClick = { repo.library.settings.removeSearch(h) }) { Icon(Icons.Rounded.Close, "Quitar", Modifier.size(18.dp), tint = T.muted) }
                    }
                }
            }
            item { ImportBanner("Trae tus playlists", "De Spotify, Apple Music, Deezer, YouTube Music o CSV") { nav.push(Route.Import()) } }
            item {
                SectionHeader("Ánimos y momentos")
                HorizontalDivider(Modifier.padding(horizontal = 20.dp).padding(bottom = 14.dp), color = T.card2)
            }
            items(MOODS.chunked(2)) { row ->
                Row(Modifier.padding(horizontal = 20.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    row.forEach { m -> MoodTile(m, Modifier.weight(1f)) { go(m.query) } }
                }
            }
        }
    }
}

@Composable
fun ImportBanner(title: String, sub: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp).clip(RoundedCornerShape(20.dp))
            .background(Brush.horizontalGradient(listOf(Color(0xFF1DB954).copy(alpha = 0.22f), Color(0xFFFA2D48).copy(alpha = 0.18f), Color(0xFFA238FF).copy(alpha = 0.18f))))
            .clickable(onClick = onClick).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Download, null, Modifier.size(28.dp), tint = T.text)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(sub, style = MaterialTheme.typography.bodySmall, color = T.muted)
        }
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = T.muted)
    }
}

@Composable
private fun MoodTile(m: Mood, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier.height(84.dp).clip(RoundedCornerShape(16.dp))
            .background(Brush.horizontalGradient(listOf(m.color.copy(alpha = 0.95f), m.color.copy(alpha = 0.7f))))
            .clickable(onClick = onClick),
    ) {
        Icon(m.icon, null, tint = White.copy(alpha = 0.18f),
            modifier = Modifier.size(76.dp).align(Alignment.CenterEnd).offset(x = 14.dp).rotate(-14f))
        Text(m.label, style = MaterialTheme.typography.titleMedium, color = White,
            modifier = Modifier.align(Alignment.CenterStart).padding(start = 16.dp))
    }
}
