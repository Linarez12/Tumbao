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
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.osbin.tumbao.TumbaoApp
import com.osbin.tumbao.data.Profile
import com.osbin.tumbao.data.Profiles
import com.osbin.tumbao.playback.PlayerConnection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun ProfileScreen(player: PlayerConnection) {
    val nav = LocalNav.current
    val repo = TumbaoApp.repo
    val lib = repo.library
    val profile by repo.profiles.current.collectAsStateWithLifecycle()
    val counts by lib.counts.collectAsStateWithLifecycle()
    val history by lib.history.collectAsStateWithLifecycle()
    val favorites by lib.favorites.collectAsStateWithLifecycle()
    val playlists by lib.playlists.collectAsStateWithLifecycle()
    val mostPlayed by lib.mostPlayed.collectAsStateWithLifecycle()
    var switching by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    val artists = remember(counts, history) { lib.topArtists(8) }
    val minutes = remember(counts, history) { lib.minutesListened() }
    val accentColor = Color(profile.color)
    val bg = T.bg

    if (switching) ProfilesSheet { switching = false }
    if (editing) EditProfileSheet(profile) { editing = false }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = nav.bottomPadding)) {
        item {
            Box(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(accentColor, accentColor.copy(alpha = 0.55f), bg)))) {
                Column(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        PillButton("Cambiar perfil", Icons.Rounded.SwitchAccount, bg = Black.copy(alpha = 0.25f), fg = White) { switching = true }
                        Spacer(Modifier.weight(1f))
                        CircleIcon(Icons.Rounded.Settings, "Ajustes", bg = Black.copy(alpha = 0.25f), tint = White) { nav.push(Route.Settings) }
                    }
                    Spacer(Modifier.height(18.dp))
                    Box(Modifier.clickable { editing = true }) {
                        Avatar(profile, 128.dp)
                        Box(Modifier.align(Alignment.BottomEnd).size(36.dp).clip(CircleShape).background(T.card2), Alignment.Center) {
                            Icon(Icons.Rounded.Edit, "Editar", Modifier.size(18.dp))
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    Text(profile.name, style = MaterialTheme.typography.headlineLarge, color = White, textAlign = TextAlign.Center)
                    Text(if (profile.id == Profiles.MAIN_ID) "Perfil principal" else "Perfil", color = White.copy(alpha = 0.7f), style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(18.dp))
                }
            }
        }
        item {
            Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Stat("${counts.values.sum()}", "reproducciones", Modifier.weight(1f))
                Stat(if (minutes >= 120) "${minutes / 60} h" else "$minutes min", "escuchado", Modifier.weight(1f))
                Stat("${favorites.size}", "me gusta", Modifier.weight(1f))
                Stat("${playlists.size}", "playlists", Modifier.weight(1f))
            }
        }
        item {
            Row(Modifier.padding(16.dp).fillMaxWidth().clip(RoundedCornerShape(22.dp))
                .background(Brush.linearGradient(listOf(Color(0xFFFF5C8A), Color(0xFF7B2FF7))))
                .clickable { nav.push(Route.Recap) }.padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.AutoAwesome, null, tint = White, modifier = Modifier.size(30.dp))
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text("Tu Recap", color = White, style = MaterialTheme.typography.titleLarge)
                    Text("Tus artistas, canciones y hábitos. Compártelo.", color = White.copy(alpha = 0.85f), style = MaterialTheme.typography.bodySmall)
                }
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = White)
            }
        }
        if (artists.isNotEmpty()) {
            item { SectionHeader("Tus artistas") }
            item {
                LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    items(artists) { a ->
                        Column(Modifier.width(96.dp).clickable { nav.search(a.name) }, horizontalAlignment = Alignment.CenterHorizontally) {
                            Artwork(a.artwork, Modifier.size(96.dp), corner = 48.dp)
                            Spacer(Modifier.height(6.dp))
                            Text(a.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${a.plays} veces", style = MaterialTheme.typography.labelSmall, color = T.muted)
                        }
                    }
                }
            }
        }
        if (playlists.isNotEmpty()) {
            item { SectionHeader("Tus playlists") { nav.select(Tab.Library) } }
            item {
                LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    items(playlists, key = { it.id }) { p -> PlaylistCard(p, 132.dp) { nav.push(Route.PlaylistPage(p.id)) } }
                }
            }
        }
        if (mostPlayed.isNotEmpty()) {
            item { SectionHeader("Tus canciones más escuchadas") }
            itemsIndexed(mostPlayed.take(10)) { i, s ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${i + 1}", color = T.muted, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 20.dp).width(22.dp))
                    Box(Modifier.weight(1f)) { SongRow(s, player, onClick = { player.play(mostPlayed, i) }) }
                }
            }
        }
        if (counts.isEmpty()) item { EmptyHint("Escucha música y aquí verás tus estadísticas, artistas y canciones favoritas.") }
    }
}

@Composable
private fun Stat(value: String, label: String, modifier: Modifier) {
    Column(modifier.clip(RoundedCornerShape(18.dp)).background(T.card).padding(vertical = 14.dp, horizontal = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, style = MaterialTheme.typography.titleLarge, maxLines = 1)
        Text(label, style = MaterialTheme.typography.labelSmall, color = T.muted, maxLines = 1)
    }
}

/** "¿Quién escucha?" — cambiar o crear perfiles. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfilesSheet(onDone: () -> Unit) {
    val profiles = TumbaoApp.repo.profiles
    val all by profiles.all.collectAsStateWithLifecycle()
    val current by profiles.current.collectAsStateWithLifecycle()
    var creating by remember { mutableStateOf(false) }
    if (creating) NameDialog("Nuevo perfil", "Nombre", "", "Crear", { creating = false }) { name ->
        val p = profiles.create(name); profiles.switchTo(p.id); creating = false; onDone()
    }
    ModalBottomSheet(onDismissRequest = onDone, containerColor = T.card, dragHandle = { BottomSheetDefaults.DragHandle(color = T.card2) }) {
        Text("¿Quién escucha?", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.fillMaxWidth().padding(8.dp), textAlign = TextAlign.Center)
        Text("Cada perfil tiene sus propios Me gusta, playlists e historial.", color = T.muted, style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp), textAlign = TextAlign.Center)
        LazyRow(Modifier.padding(vertical = 22.dp), contentPadding = PaddingValues(horizontal = 24.dp), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            items(all, key = { it.id }) { p ->
                Column(Modifier.width(84.dp).clickable { profiles.switchTo(p.id); onDone() }, horizontalAlignment = Alignment.CenterHorizontally) {
                    Avatar(p, 76.dp, ring = p.id == current.id)
                    Spacer(Modifier.height(8.dp))
                    Text(p.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        color = if (p.id == current.id) T.accent else T.text)
                }
            }
            item {
                Column(Modifier.width(84.dp).clickable { creating = true }, horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.size(76.dp).clip(CircleShape).background(T.card2), Alignment.Center) { Icon(Icons.Rounded.Add, null, Modifier.size(32.dp)) }
                    Spacer(Modifier.height(8.dp))
                    Text("Agregar", style = MaterialTheme.typography.titleSmall)
                }
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditProfileSheet(profile: Profile, onDone: () -> Unit) {
    val profiles = TumbaoApp.repo.profiles
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf(profile.name) }
    var deleting by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    val live by profiles.current.collectAsStateWithLifecycle()
    val shown = if (live.id == profile.id) live else profile
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        busy = true
        scope.launch { withContext(Dispatchers.IO) { profiles.setAvatar(profile.id, uri) }; busy = false }
    }
    if (deleting) ConfirmDialog("Eliminar perfil", "Se borran sus Me gusta, playlists e historial. Las descargas se quedan en el teléfono.", "Eliminar", { deleting = false }) {
        profiles.delete(profile.id); deleting = false; onDone()
    }
    ModalBottomSheet(onDismissRequest = { profiles.rename(profile.id, name); onDone() }, containerColor = T.card,
        dragHandle = { BottomSheetDefaults.DragHandle(color = T.card2) }) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("Editar perfil", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(16.dp))
            Box(Modifier.clickable { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }, Alignment.Center) {
                Avatar(shown, 112.dp)
                if (busy) CircularProgressIndicator(color = White)
            }
            Row(Modifier.padding(vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PillButton("Cambiar foto", Icons.Rounded.PhotoCamera) { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
                if (shown.avatarPath != null) PillButton("Quitar") { profiles.setAvatar(profile.id, null) }
            }
            OutlinedTextField(
                name, { name = it }, label = { Text("Nombre") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = T.accent, focusedLabelColor = T.accent, cursorColor = T.accent),
            )
            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (profile.id != Profiles.MAIN_ID) TextButton(onClick = { deleting = true }) { Text("Eliminar perfil", color = MaterialTheme.colorScheme.error) }
                Spacer(Modifier.weight(1f))
                PillButton("Guardar", bg = T.accent, fg = T.onAccent) { profiles.rename(profile.id, name); onDone() }
            }
        }
    }
}
