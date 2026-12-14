package com.osbin.tumbao.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.osbin.tumbao.TumbaoApp
import com.osbin.tumbao.data.Playlist
import com.osbin.tumbao.data.Song
import com.osbin.tumbao.data.saveSquareImage
import com.osbin.tumbao.playback.PlayerConnection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

enum class Collection(val title: String, val icon: ImageVector, val colors: List<Color>) {
    Liked("Me gusta", Icons.Rounded.FavoriteBorder, listOf(Color(0xFF3C7A8C), Color(0xFF7A5A6E), Color(0xFFB4503C))),
    Downloads("Descargas", Icons.Rounded.ArrowCircleDown, listOf(Color(0xFF3F5E8C), Color(0xFF4A3F7A), Color(0xFF2A2A40))),
    History("Historial", Icons.Rounded.History, listOf(Color(0xFF6E6A50), Color(0xFF4F5E5A), Color(0xFF2E3440))),
}

@Composable
fun collectionSongs(c: Collection): List<Song> {
    val lib = TumbaoApp.repo.library
    return when (c) {
        Collection.Liked -> lib.favorites.collectAsStateWithLifecycle().value
        Collection.Downloads -> lib.downloads.collectAsStateWithLifecycle().value
        Collection.History -> lib.history.collectAsStateWithLifecycle().value
    }
}

private fun durText(sec: Long) = if (sec <= 0) "" else if (sec >= 3600) " · ${sec / 3600} h ${(sec % 3600) / 60} min" else " · ${sec / 60} min"

// ======================= BIBLIOTECA =======================

@Composable
fun LibraryScreen(player: PlayerConnection) {
    val nav = LocalNav.current
    val lib = TumbaoApp.repo.library
    val current by player.state.collectAsStateWithLifecycle()
    val playlists by lib.playlists.collectAsStateWithLifecycle()
    val followed by lib.followedArtists.collectAsStateWithLifecycle()
    var filter by rememberSaveable { mutableStateOf("") }
    var chip by rememberSaveable { mutableIntStateOf(0) }
    var creating by remember { mutableStateOf(false) }
    val liked = collectionSongs(Collection.Liked)
    val downloads = collectionSongs(Collection.Downloads)
    val f = filter.trim()
    val pls = if (f.isBlank()) playlists else playlists.filter { it.name.contains(f, true) }
    val base = when (chip) { 2 -> liked; 3 -> downloads; else -> (liked + downloads).distinctBy { it.id } }
    val songs = if (f.isBlank()) base else base.filter { it.title.contains(f, true) || it.artist.contains(f, true) }

    if (creating) NameDialog("Nueva playlist", "Nombre", "", "Crear", { creating = false }) { name ->
        creating = false; nav.push(Route.PlaylistPage(lib.createPlaylist(name)))
    }

    LazyColumn(Modifier.fillMaxSize().statusBarsPadding(), contentPadding = PaddingValues(bottom = nav.bottomPadding)) {
        item { ScreenHeader("Biblioteca") { nav.push(Route.Settings) } }
        item { SearchField(filter, { filter = it }, "Busca en tu biblioteca") }
        item {
            Row(Modifier.padding(horizontal = 16.dp, vertical = 16.dp).clip(CircleShape).background(T.card).padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                listOf("Todo", "Playlists", "Me gusta", "Descargas").forEachIndexed { i, t ->
                    Text(t, style = MaterialTheme.typography.labelLarge, color = if (chip == i) T.text else T.muted,
                        modifier = Modifier.clip(CircleShape).background(if (chip == i) T.card2 else Color.Transparent)
                            .clickable { chip = i }.padding(horizontal = 14.dp, vertical = 9.dp))
                }
            }
        }
        if (chip == 0 && f.isBlank()) item {
            Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Collection.entries.forEach { c -> CollectionTile(c, collectionSongs(c).size, Modifier.weight(1f)) { nav.push(Route.Shelf(c)) } }
            }
        }
        if (chip == 0 && f.isBlank() && followed.isNotEmpty()) {
            item { SectionHeader("Artistas que sigues") }
            item {
                LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    items(followed, key = { it.browseId.orEmpty() }) { a -> BrowseCard(a, 96.dp) { openItem(a, nav, player) } }
                }
            }
        }
        if (chip <= 1) {
            item {
                Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 16.dp, top = 24.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Playlists", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                    PillButton("Importar", Icons.Rounded.Download) { nav.push(Route.Import()) }
                    Spacer(Modifier.width(8.dp))
                    PillButton("Nueva", Icons.Rounded.Add, bg = T.accent, fg = T.onAccent) { creating = true }
                }
            }
            if (pls.isEmpty()) item { EmptyHint(if (f.isBlank()) "Crea una playlist o importa las tuyas de Spotify, Apple Music o Deezer." else "Ninguna playlist se llama así.") }
            items(pls.chunked(2), key = { row -> row.joinToString { it.id } }) { row ->
                Row(Modifier.padding(horizontal = 20.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    row.forEach { p ->
                        BoxWithConstraints(Modifier.weight(1f)) { PlaylistCard(p, maxWidth) { nav.push(Route.PlaylistPage(p.id)) } }
                    }
                    if (row.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
        if (chip != 1) {
            item { SectionHeader(when (chip) { 2 -> "Me gusta"; 3 -> "Descargas"; else -> "Canciones guardadas" }) }
            if (songs.isEmpty()) item {
                EmptyHint(if (f.isNotBlank()) "Nada coincide con «$f»." else "Dale ♡ a una canción o descárgala para verla aquí.")
            }
            itemsIndexed(songs, key = { _, s -> "s" + s.id }) { i, s ->
                SongRow(s, player, isCurrent = current.current?.id == s.id, onClick = { player.play(songs, i) })
            }
        }
    }
}

@Composable
private fun CollectionTile(c: Collection, count: Int, modifier: Modifier, onClick: () -> Unit) {
    Column(modifier.clip(RoundedCornerShape(20.dp)).background(T.card).clickable(onClick = onClick).padding(12.dp)) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(14.dp)).background(Brush.linearGradient(c.colors)),
            contentAlignment = Alignment.Center) { Icon(c.icon, null, Modifier.size(36.dp), tint = White) }
        Spacer(Modifier.height(8.dp))
        Text(c.title, style = MaterialTheme.typography.titleSmall, maxLines = 1)
        Text("$count canciones", style = MaterialTheme.typography.labelSmall, color = T.muted)
    }
}

/** Encabezado de color con texto blanco que al final se funde con el fondo (sirve en claro y oscuro). */
@Composable
internal fun ColorHeader(top: Color, bottom: Color, onBack: () -> Unit, trailing: @Composable RowScope.() -> Unit = {}, content: @Composable ColumnScope.() -> Unit) {
    val bg = T.bg
    Column(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(top, bottom)))) {
        Column(Modifier.statusBarsPadding().padding(horizontal = 20.dp)) {
            Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                CircleIcon(Icons.AutoMirrored.Rounded.ArrowBack, "Atrás", size = 36.dp, bg = Black.copy(alpha = 0.3f), tint = White, onClick = onBack)
                Spacer(Modifier.weight(1f))
                trailing()
            }
            content()
        }
        Box(Modifier.fillMaxWidth().height(28.dp).background(Brush.verticalGradient(listOf(bottom, bg))))
    }
}

@Composable
internal fun HeaderButtons(onPlay: () -> Unit, onShuffle: () -> Unit, onSearch: () -> Unit, extra: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        PillButton("Reproducir", Icons.Rounded.PlayArrow, bg = White, fg = Black, onClick = onPlay)
        CircleIcon(Icons.Rounded.Shuffle, "Aleatorio", bg = White.copy(alpha = 0.22f), tint = White, onClick = onShuffle)
        CircleIcon(Icons.Rounded.Search, "Buscar", bg = White.copy(alpha = 0.22f), tint = White, onClick = onSearch)
        extra()
    }
}

/** Página de colección (Me gusta, Descargas, Historial), como "Liked" de Mochy. */
@Composable
fun CollectionScreen(c: Collection, player: PlayerConnection) {
    val nav = LocalNav.current
    val songs = collectionSongs(c)
    val current by player.state.collectAsStateWithLifecycle()
    var searching by remember { mutableStateOf(false) }
    var filter by remember { mutableStateOf("") }
    var confirmClear by remember { mutableStateOf(false) }
    val list = if (filter.isBlank()) songs else songs.filter { it.title.contains(filter, true) || it.artist.contains(filter, true) }

    if (confirmClear) ConfirmDialog("Borrar historial", "Se borra el historial y «Lo más escuchado» de este perfil.", "Borrar", { confirmClear = false }) {
        TumbaoApp.repo.library.clearHistory(); confirmClear = false
    }
    LazyColumn(Modifier.fillMaxSize().background(T.bg), contentPadding = PaddingValues(bottom = nav.bottomPadding)) {
        item {
            ColorHeader(c.colors[0], c.colors[1], onBack = { nav.pop() }) {
                Icon(c.icon, null, tint = White, modifier = Modifier.size(110.dp).align(Alignment.CenterHorizontally))
                Spacer(Modifier.height(40.dp))
                Text(c.title, style = MaterialTheme.typography.headlineLarge, color = White)
                Text("${songs.size} canciones" + durText(songs.sumOf { it.durationSec }), style = MaterialTheme.typography.bodySmall, color = White.copy(alpha = 0.75f))
                HeaderButtons({ if (songs.isNotEmpty()) player.play(songs) }, { if (songs.isNotEmpty()) player.playShuffled(songs) },
                    { searching = !searching; if (!searching) filter = "" }) {
                    if (c == Collection.History && songs.isNotEmpty()) {
                        Spacer(Modifier.weight(1f))
                        Text("Borrar", color = White.copy(alpha = 0.8f), modifier = Modifier.clickable { confirmClear = true })
                    }
                }
            }
        }
        if (searching) item { SearchField(filter, { filter = it }, "Buscar en ${c.title}", Modifier.padding(bottom = 8.dp), autoFocus = true) }
        if (list.isEmpty()) item { EmptyHint("Aquí no hay nada todavía.") }
        itemsIndexed(list, key = { _, s -> s.id }) { i, s ->
            SongRow(s, player, isCurrent = current.current?.id == s.id, onClick = { player.play(list, i) })
        }
    }
}

// ======================= PLAYLIST =======================

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlaylistScreen(id: String, player: PlayerConnection) {
    val nav = LocalNav.current
    val ctx = LocalContext.current
    val repo = TumbaoApp.repo
    val lib = repo.library
    val playlists by lib.playlists.collectAsStateWithLifecycle()
    val p = playlists.firstOrNull { it.id == id } ?: run { LaunchedEffect(Unit) { nav.pop() }; return }
    val current by player.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var menu by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var adding by remember { mutableStateOf(false) }
    var searching by remember { mutableStateOf(false) }
    var filter by remember { mutableStateOf("") }
    var askRemove by remember { mutableStateOf(false) }
    val downloads by lib.downloads.collectAsStateWithLifecycle()
    val progress by repo.downloadProgress.collectAsStateWithLifecycle()
    val downloadedCount = p.songs.count { s -> downloads.any { it.id == s.id } }
    val downloading = p.songs.count { progress.containsKey(it.id) }
    fun toggleDownload() {
        if (!p.autoDownload) lib.setAutoDownload(p.id, true)
        else { lib.setAutoDownload(p.id, false); if (downloadedCount > 0) askRemove = true }
    }
    val artColor = rememberArtColor(p.coverPath?.let { if (it.startsWith("http")) it else File(it).toURI().toString() } ?: p.songs.firstOrNull()?.artwork)
    val pickCover = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch {
            val path = withContext(Dispatchers.IO) { saveSquareImage(ctx, uri, File(lib.imagesDir, "pl_${p.id}_${System.currentTimeMillis()}.jpg"), 900) }
            if (path != null) lib.setPlaylistCover(p.id, path)
        }
    }
    val list = if (filter.isBlank()) p.songs else p.songs.filter { it.title.contains(filter, true) || it.artist.contains(filter, true) }

    if (renaming) NameDialog("Renombrar", "Nombre", p.name, "Guardar", { renaming = false }) { lib.renamePlaylist(p.id, it); renaming = false }
    if (deleting) ConfirmDialog("Eliminar playlist", "¿Eliminar «${p.name}»? Las canciones no se borran de tu biblioteca.", "Eliminar", { deleting = false }) {
        deleting = false; nav.pop(); lib.deletePlaylist(p.id)
    }
    if (adding) AddSongsSheet(p) { adding = false }
    if (askRemove) AlertDialog(
        onDismissRequest = { askRemove = false }, containerColor = T.card,
        title = { Text("Dejar de descargar", style = MaterialTheme.typography.titleLarge) },
        text = { Text("¿Quitar también las $downloadedCount canciones ya descargadas de esta playlist? Las que estén en otra playlist descargada se quedan.", color = T.muted) },
        confirmButton = { TextButton(onClick = { repo.removePlaylistDownloads(p.id); askRemove = false }) { Text("Quitar", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = { askRemove = false }) { Text("Dejarlas", color = T.muted) } },
    )
    if (menu) ModalBottomSheet(onDismissRequest = { menu = false }, containerColor = T.card, dragHandle = { BottomSheetDefaults.DragHandle(color = T.card2) }) {
        Column(Modifier.padding(bottom = 28.dp)) {
            SheetAction(Icons.Rounded.Add, "Agregar canciones") { menu = false; adding = true }
            SheetAction(Icons.Rounded.Edit, "Renombrar") { menu = false; renaming = true }
            SheetAction(Icons.Rounded.Image, "Cambiar portada") { menu = false; pickCover.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
            if (p.coverPath != null) SheetAction(Icons.Rounded.HideImage, "Usar mosaico de carátulas") { menu = false; lib.setPlaylistCover(p.id, null) }
            SheetAction(if (p.autoDownload) Icons.Rounded.DownloadDone else Icons.Rounded.ArrowCircleDown,
                if (p.autoDownload) "Dejar de descargar" else "Descargar playlist") { menu = false; toggleDownload() }
            SheetAction(Icons.Rounded.DeleteOutline, "Eliminar playlist", color = MaterialTheme.colorScheme.error) { menu = false; deleting = true }
        }
    }

    LazyColumn(Modifier.fillMaxSize().background(T.bg), contentPadding = PaddingValues(bottom = nav.bottomPadding)) {
        item {
            ColorHeader(lerp(artColor, Color.Black, 0.1f), lerp(artColor, Color.Black, 0.35f), onBack = { nav.pop() },
                trailing = { CircleIcon(Icons.Rounded.MoreHoriz, "Opciones", size = 36.dp, bg = Black.copy(alpha = 0.3f), tint = White) { menu = true } }) {
                Box(Modifier.fillMaxWidth().padding(top = 8.dp), Alignment.Center) {
                    PlaylistCover(p, 220.dp, Modifier.clickable { pickCover.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) })
                }
                Spacer(Modifier.height(18.dp))
                Text(p.name, style = MaterialTheme.typography.headlineLarge, color = White, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.clickable { renaming = true })
                val origin = p.source?.let { " · de $it" } ?: ""
                Text("${p.songs.size} canciones" + durText(p.totalSec) + origin, style = MaterialTheme.typography.bodySmall, color = White.copy(alpha = 0.75f))
                if (p.autoDownload) Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(if (downloading > 0) Icons.Rounded.Downloading else Icons.Rounded.DownloadDone, null, Modifier.size(16.dp), tint = Color(0xFF34C759))
                    Spacer(Modifier.width(6.dp))
                    Text(if (downloading > 0 || downloadedCount < p.songs.size) "Descargando… $downloadedCount de ${p.songs.size}" else "Descargada · disponible sin internet",
                        style = MaterialTheme.typography.bodySmall, color = White.copy(alpha = 0.85f))
                }
                if (p.description.isNotBlank()) Text(p.description, style = MaterialTheme.typography.bodySmall, color = White.copy(alpha = 0.75f), maxLines = 3)
                HeaderButtons({ if (p.songs.isNotEmpty()) player.play(p.songs) }, { if (p.songs.isNotEmpty()) player.playShuffled(p.songs) },
                    { searching = !searching; if (!searching) filter = "" }) {
                    CircleIcon(if (p.autoDownload) Icons.Rounded.DownloadDone else Icons.Rounded.ArrowCircleDown,
                        if (p.autoDownload) "Dejar de descargar" else "Descargar playlist",
                        bg = if (p.autoDownload) Color(0xFF34C759) else White.copy(alpha = 0.22f), tint = White) { toggleDownload() }
                    CircleIcon(Icons.Rounded.Add, "Agregar canciones", bg = White.copy(alpha = 0.22f), tint = White) { adding = true }
                }
            }
        }
        if (searching) item { SearchField(filter, { filter = it }, "Buscar en la playlist", Modifier.padding(bottom = 8.dp), autoFocus = true) }
        if (p.songs.isEmpty()) item {
            Column(Modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Todavía está vacía", style = MaterialTheme.typography.titleMedium)
                Text("Agrega canciones desde aquí o con «⋯ → Agregar a una playlist» en cualquier canción.",
                    color = T.muted, textAlign = TextAlign.Center, modifier = Modifier.padding(vertical = 8.dp))
                PillButton("Agregar canciones", Icons.Rounded.Add, bg = T.accent, fg = T.onAccent) { adding = true }
            }
        }
        itemsIndexed(list, key = { _, s -> s.id }) { _, s ->
            val idx = p.songs.indexOfFirst { it.id == s.id }
            SongRow(s, player, isCurrent = current.current?.id == s.id, onClick = { player.play(p.songs, idx) }) { close ->
                SheetAction(Icons.Rounded.RemoveCircleOutline, "Quitar de esta playlist") { lib.removeFromPlaylist(p.id, s.id); close() }
                if (idx > 0) SheetAction(Icons.Rounded.ArrowUpward, "Subir") { lib.moveInPlaylist(p.id, idx, idx - 1); close() }
                if (idx < p.songs.lastIndex) SheetAction(Icons.Rounded.ArrowDownward, "Bajar") { lib.moveInPlaylist(p.id, idx, idx + 1); close() }
            }
        }
    }
}

/** Buscar y agregar canciones a una playlist sin salir de ella. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddSongsSheet(p: Playlist, onDone: () -> Unit) {
    val repo = TumbaoApp.repo
    val lib = repo.library
    val playlists by lib.playlists.collectAsStateWithLifecycle()
    val inList = playlists.firstOrNull { it.id == p.id }?.songs?.map { it.id }?.toSet() ?: emptySet()
    val favs by lib.favorites.collectAsStateWithLifecycle()
    val history by lib.history.collectAsStateWithLifecycle()
    var q by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<Song>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    LaunchedEffect(q) {
        if (q.isBlank()) { results = emptyList(); return@LaunchedEffect }
        delay(450); loading = true; results = repo.search(q); loading = false
    }
    val shown = if (q.isBlank()) (favs + history).distinctBy { it.id }.take(40) else results

    ModalBottomSheet(onDismissRequest = onDone, containerColor = T.card, dragHandle = { BottomSheetDefaults.DragHandle(color = T.card2) },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Text("Agregar a «${p.name}»", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
        SearchField(q, { q = it }, "Buscar canciones…", Modifier.padding(vertical = 8.dp))
        if (q.isBlank()) Text("De tus Me gusta e historial", color = T.muted, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
        LazyColumn(Modifier.fillMaxHeight(0.85f), contentPadding = PaddingValues(bottom = 32.dp)) {
            if (loading) item { Loading() }
            items(shown, key = { it.id }) { s ->
                val added = s.id in inList
                Row(Modifier.fillMaxWidth().clickable { if (added) lib.removeFromPlaylist(p.id, s.id) else lib.addToPlaylist(p.id, listOf(s)) }
                    .padding(horizontal = 20.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                    Artwork(s.artwork, Modifier.size(48.dp))
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(s.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(s.artist, style = MaterialTheme.typography.bodySmall, color = T.muted, maxLines = 1)
                    }
                    Icon(if (added) Icons.Rounded.CheckCircle else Icons.Rounded.AddCircleOutline, if (added) "Quitar" else "Agregar",
                        tint = if (added) T.accent else T.muted)
                }
            }
        }
    }
}
