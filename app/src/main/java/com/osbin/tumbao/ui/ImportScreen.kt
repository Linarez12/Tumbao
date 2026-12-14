package com.osbin.tumbao.ui

import android.content.ClipboardManager
import android.content.Context
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.osbin.tumbao.TumbaoApp
import com.osbin.tumbao.data.ImportSource
import com.osbin.tumbao.data.ImportTrack
import com.osbin.tumbao.data.ImportedList
import com.osbin.tumbao.data.Song
import com.osbin.tumbao.playback.PlayerConnection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private sealed interface ImportState {
    data object Idle : ImportState
    data object Fetching : ImportState
    data class Preview(val list: ImportedList) : ImportState
    data class Matching(val list: ImportedList, val done: Int, val total: Int) : ImportState
    data class Ready(val list: ImportedList, val found: List<Song>, val missing: List<ImportTrack>) : ImportState
    data class Failed(val msg: String) : ImportState
}

@Composable
fun ImportScreen(initial: String?, player: PlayerConnection) {
    val nav = LocalNav.current
    val ctx = LocalContext.current
    val repo = TumbaoApp.repo
    val imp = repo.importer
    val scope = rememberCoroutineScope()
    var link by remember { mutableStateOf(initial.orEmpty()) }
    var state by remember { mutableStateOf<ImportState>(ImportState.Idle) }
    var name by remember { mutableStateOf("") }

    fun fetch(text: String) {
        state = ImportState.Fetching
        scope.launch {
            state = try {
                val l = withContext(Dispatchers.IO) { imp.fetch(text) }
                name = l.name
                ImportState.Preview(l)
            } catch (e: Exception) { ImportState.Failed(e.message ?: "No se pudo leer el enlace") }
        }
    }

    fun match(l: ImportedList) {
        if (l.direct != null) { state = ImportState.Ready(l, l.direct, emptyList()); return }
        state = ImportState.Matching(l, 0, l.tracks.size)
        scope.launch {
            val r = imp.match(l.tracks) { d, t -> scope.launch { if (state is ImportState.Matching) state = ImportState.Matching(l, d, t) } }
            state = ImportState.Ready(l, r.found, r.missing)
        }
    }

    val csv = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        state = ImportState.Fetching
        scope.launch {
            state = try {
                val (text, fname) = withContext(Dispatchers.IO) {
                    val n = ctx.contentResolver.query(uri, null, null, null, null)?.use { c ->
                        val i = c.getColumnIndex(OpenableColumns.DISPLAY_NAME); if (c.moveToFirst() && i >= 0) c.getString(i) else null
                    } ?: "Playlist importada.csv"
                    (ctx.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) } ?: "") to n
                }
                val l = imp.parseCsv(text, fname); name = l.name; ImportState.Preview(l)
            } catch (e: Exception) { ImportState.Failed(e.message ?: "No pude leer el archivo") }
        }
    }

    LaunchedEffect(Unit) { if (!initial.isNullOrBlank()) fetch(initial) }

    LazyColumn(Modifier.fillMaxSize().background(T.bg).statusBarsPadding(), contentPadding = PaddingValues(bottom = nav.bottomPadding)) {
        item {
            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                CircleIcon(Icons.AutoMirrored.Rounded.ArrowBack, "Atrás", size = 36.dp) { nav.pop() }
                Spacer(Modifier.width(14.dp))
                Text("Importar playlist", style = MaterialTheme.typography.headlineMedium)
            }
        }
        when (val st = state) {
            ImportState.Idle, is ImportState.Failed -> {
                item {
                    Text("Pega el enlace de una playlist, álbum o canción. La busco en YouTube Music y la guardo como playlist tuya.",
                        color = T.muted, modifier = Modifier.padding(horizontal = 20.dp))
                }
                item {
                    Row(Modifier.padding(horizontal = 20.dp, vertical = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ImportSource.entries.filter { it != ImportSource.Csv }.forEach { s ->
                            Text(s.label, style = MaterialTheme.typography.labelMedium, color = White,
                                modifier = Modifier.clip(CircleShape).background(Color(s.color)).padding(horizontal = 10.dp, vertical = 5.dp), maxLines = 1)
                        }
                    }
                }
                item {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp).clip(RoundedCornerShape(18.dp)).background(T.card).padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Link, null, tint = T.muted)
                        Spacer(Modifier.width(10.dp))
                        Box(Modifier.weight(1f)) {
                            if (link.isEmpty()) Text("https://open.spotify.com/playlist/…", color = T.muted, maxLines = 1)
                            BasicTextField(link, { link = it }, textStyle = MaterialTheme.typography.bodyLarge.copy(color = T.text),
                                cursorBrush = SolidColor(T.accent), maxLines = 3, modifier = Modifier.fillMaxWidth())
                        }
                        Text("Pegar", color = T.accent, style = MaterialTheme.typography.labelLarge, modifier = Modifier.clickable {
                            val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cm.primaryClip?.getItemAt(0)?.coerceToText(ctx)?.toString()?.let { link = it }
                        }.padding(start = 8.dp))
                    }
                }
                if (st is ImportState.Failed) item {
                    Text(st.msg, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp))
                }
                item {
                    Row(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        PillButton("Importar", Icons.Rounded.Download, bg = T.accent, fg = T.onAccent) { if (link.isNotBlank()) fetch(link) }
                        PillButton("Desde archivo CSV", Icons.Rounded.Description) { csv.launch(arrayOf("text/*", "text/csv", "application/csv", "application/vnd.ms-excel", "*/*")) }
                    }
                }
                item { Tips() }
            }
            ImportState.Fetching -> item {
                Column(Modifier.fillMaxWidth().padding(48.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(color = T.accent); Spacer(Modifier.height(12.dp)); Text("Leyendo la playlist…", color = T.muted)
                }
            }
            is ImportState.Preview -> {
                item { ListHeader(st.list, name) { name = it } }
                st.list.warnings.forEach { w -> item { Warning(w) } }
                item {
                    Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        PillButton(if (st.list.direct != null) "Continuar" else "Buscar en YouTube Music", Icons.Rounded.Search, bg = T.accent, fg = T.onAccent) { match(st.list) }
                        PillButton("Cancelar") { state = ImportState.Idle }
                    }
                }
                val preview = st.list.direct?.map { it.title to it.artist } ?: st.list.tracks.map { it.title to it.artist }
                items(preview.take(200)) { (t, a) -> TrackLine(t, a, null) }
            }
            is ImportState.Matching -> {
                item { ListHeader(st.list, name) { name = it } }
                item {
                    Column(Modifier.padding(20.dp)) {
                        Text("Buscando en YouTube Music… ${st.done} de ${st.total}", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(10.dp))
                        LinearProgressIndicator(progress = { if (st.total == 0) 0f else st.done.toFloat() / st.total }, Modifier.fillMaxWidth().height(6.dp).clip(CircleShape),
                            color = T.accent, trackColor = T.card2, drawStopIndicator = {})
                        Text("Puedes dejar esta pantalla abierta; tarda unos segundos por canción.", color = T.muted, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
                    }
                }
            }
            is ImportState.Ready -> {
                item { ListHeader(st.list, name) { name = it } }
                item {
                    Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                        Text("Encontré ${st.found.size} de ${st.list.count} canciones", style = MaterialTheme.typography.titleLarge)
                        if (st.missing.isNotEmpty()) Text("${st.missing.size} no aparecieron; puedes buscarlas tú después.", color = T.muted)
                    }
                }
                item {
                    Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        PillButton("Guardar playlist", Icons.Rounded.Check, bg = T.accent, fg = T.onAccent) {
                            val l = st.list
                            val id = repo.library.createPlaylist(name.ifBlank { l.name }, st.found, source = l.source.label, sourceUrl = l.url,
                                description = l.owner?.let { "De $it" } ?: "", coverPath = l.cover)
                            nav.pop(); nav.push(Route.PlaylistPage(id))
                        }
                        PillButton("Reproducir", Icons.Rounded.PlayArrow) { if (st.found.isNotEmpty()) player.play(st.found) }
                    }
                }
                if (st.missing.isNotEmpty()) {
                    item { SectionHeader("No encontradas") }
                    items(st.missing) { t -> TrackLine(t.title, t.artist, Icons.Rounded.SearchOff) }
                }
                item { SectionHeader("Encontradas") }
                items(st.found, key = { it.id }) { s -> SongRow(s, player, onClick = { player.play(st.found, st.found.indexOf(s)) }) }
            }
        }
    }
}

@Composable
private fun ListHeader(l: ImportedList, name: String, onName: (String) -> Unit) {
    Row(Modifier.padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(96.dp).clip(RoundedCornerShape(14.dp)).background(Color(l.source.color)), Alignment.Center) {
            if (l.cover != null) AsyncImage(l.cover, null, modifier = Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
            else Icon(Icons.Rounded.QueueMusic, null, tint = White, modifier = Modifier.size(40.dp))
        }
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(l.source.label, color = Color(l.source.color), style = MaterialTheme.typography.labelLarge)
            BasicTextField(name, onName, textStyle = MaterialTheme.typography.titleLarge.copy(color = T.text), cursorBrush = SolidColor(T.accent), maxLines = 2)
            Text(listOfNotNull(l.owner, "${l.count} canciones").joinToString(" · "), color = T.muted, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun TrackLine(title: String, artist: String, icon: androidx.compose.ui.graphics.vector.ImageVector?) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        icon?.let { Icon(it, null, tint = T.muted, modifier = Modifier.size(20.dp)); Spacer(Modifier.width(12.dp)) }
        Column {
            Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (artist.isNotBlank()) Text(artist, style = MaterialTheme.typography.bodySmall, color = T.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun Warning(text: String) {
    Row(Modifier.padding(horizontal = 16.dp, vertical = 6.dp).clip(RoundedCornerShape(14.dp)).background(Color(0x33FFC53D)).padding(12.dp)) {
        Icon(Icons.Rounded.Info, null, tint = Color(0xFFFFC53D)); Spacer(Modifier.width(10.dp))
        Text(text, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun Tips() {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp).clip(RoundedCornerShape(18.dp)).background(T.card).padding(16.dp)) {
        Text("Consejos", style = MaterialTheme.typography.titleMedium)
        listOf(
            "En Spotify: playlist → ⋯ → Compartir → Copiar enlace. También puedes compartirla directo a Tumbao.",
            "Las playlists deben ser públicas.",
            "Spotify sólo muestra 100 canciones en enlaces públicos. Para listas más largas expórtala en exportify.net (CSV) e impórtala con «Desde archivo CSV».",
            "En Apple Music: ⋯ → Compartir → Copiar enlace.",
        ).forEach { Text("• $it", color = T.muted, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp)) }
    }
}
