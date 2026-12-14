package com.osbin.tumbao.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.osbin.tumbao.TumbaoApp
import com.osbin.tumbao.data.Playlist
import com.osbin.tumbao.data.Profile
import com.osbin.tumbao.data.Song
import com.osbin.tumbao.data.formatDuration
import com.osbin.tumbao.playback.PlayerConnection
import java.io.File

/** Redondez de carátulas elegida en Ajustes (0–28 dp). */
@Composable
fun artCorner(): Dp = TumbaoApp.repo.library.settings.artCorner.collectAsStateWithLifecycle().value.dp

@Composable
fun Artwork(url: String, modifier: Modifier = Modifier, corner: Dp = 8.dp) {
    AsyncImage(
        model = url, contentDescription = null, contentScale = ContentScale.Crop,
        modifier = modifier.clip(RoundedCornerShape(corner)).background(T.card2),
    )
}

/** Foto de perfil redonda; si no hay foto, la inicial sobre el color del perfil. */
@Composable
fun Avatar(profile: Profile, size: Dp, modifier: Modifier = Modifier, ring: Boolean = false) {
    Box(
        modifier.size(size).clip(CircleShape)
            .then(if (ring) Modifier.border(2.dp, T.accent, CircleShape) else Modifier)
            .background(Color(profile.color)),
        contentAlignment = Alignment.Center,
    ) {
        if (profile.avatarPath != null) {
            AsyncImage(File(profile.avatarPath), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().clip(CircleShape))
        } else {
            Text(profile.initial, color = White, fontFamily = Inter, fontWeight = FontWeight.Bold, fontSize = (size.value * 0.42f).sp)
        }
    }
}

/** Portada de playlist: la propia, o un mosaico de 4 carátulas, o un degradado con nota. */
@Composable
fun PlaylistCover(p: Playlist, size: Dp, modifier: Modifier = Modifier, corner: Dp = artCorner()) {
    val shape = RoundedCornerShape(corner)
    Box(modifier.size(size).clip(shape).background(T.card2)) {
        when {
            p.coverPath != null -> AsyncImage(
                if (p.coverPath.startsWith("http")) p.coverPath else File(p.coverPath), null,
                contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(),
            )
            p.songs.size >= 4 -> Column {
                p.songs.take(4).chunked(2).forEach { row ->
                    Row(Modifier.weight(1f)) {
                        row.forEach { s -> AsyncImage(s.artwork, null, contentScale = ContentScale.Crop, modifier = Modifier.weight(1f).fillMaxHeight()) }
                    }
                }
            }
            p.songs.isNotEmpty() -> AsyncImage(p.songs.first().artwork, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            else -> Box(
                Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Color(0xFF59647A), Color(0xFF5A527A)))),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Rounded.MusicNote, null, Modifier.size(size * 0.38f), tint = White) }
        }
    }
}

/** Encabezado grande tipo Mochy: título + botón redondo (ajustes). */
@Composable
fun ScreenHeader(title: String, onSettings: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(start = 20.dp, end = 16.dp, top = 24.dp, bottom = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = MaterialTheme.typography.displaySmall, modifier = Modifier.weight(1f))
        CircleIcon(Icons.Rounded.Settings, "Ajustes", onClick = onSettings)
    }
}

@Composable
fun CircleIcon(
    icon: ImageVector, desc: String?, size: Dp = 40.dp, bg: Color = T.card2,
    tint: Color = T.text, modifier: Modifier = Modifier, onClick: () -> Unit,
) {
    Box(
        modifier.size(size).clip(CircleShape).background(bg).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, desc, Modifier.size(size * 0.5f), tint = tint) }
}

@Composable
fun PillButton(text: String, icon: ImageVector? = null, bg: Color = T.card2, fg: Color = T.text, onClick: () -> Unit) {
    Row(
        Modifier.clip(CircleShape).background(bg).clickable(onClick = onClick).padding(horizontal = 18.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        icon?.let { Icon(it, null, Modifier.size(18.dp), tint = fg); Spacer(Modifier.width(6.dp)) }
        Text(text, style = MaterialTheme.typography.labelLarge, color = fg)
    }
}

@Composable
fun SearchField(
    value: String, onValueChange: (String) -> Unit, placeholder: String,
    modifier: Modifier = Modifier, onSearch: () -> Unit = {}, autoFocus: Boolean = false,
) {
    val focus = remember { FocusRequester() }
    if (autoFocus) LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    Row(
        modifier.fillMaxWidth().padding(horizontal = 16.dp).height(50.dp).clip(CircleShape).background(T.card).padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Search, null, Modifier.size(20.dp), tint = T.muted)
        Spacer(Modifier.width(10.dp))
        Box(Modifier.weight(1f)) {
            if (value.isEmpty()) Text(placeholder, color = T.muted, style = MaterialTheme.typography.bodyLarge, maxLines = 1)
            BasicTextField(
                value = value, onValueChange = onValueChange, singleLine = true,
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = T.text),
                cursorBrush = SolidColor(T.accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSearch() }),
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
            )
        }
        if (value.isNotEmpty()) Icon(Icons.Rounded.Close, "Borrar", Modifier.size(20.dp).clickable { onValueChange("") }, tint = T.muted)
    }
}

@Composable
fun SectionHeader(text: String, action: String? = null, onMore: (() -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth().padding(start = 20.dp, end = 16.dp, top = 26.dp, bottom = 12.dp)
            .then(if (onMore != null) Modifier.clickable(onClick = onMore) else Modifier),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, style = MaterialTheme.typography.titleLarge, color = T.text.copy(alpha = 0.9f))
        if (onMore != null) {
            if (action != null) { Spacer(Modifier.weight(1f)); Text(action, color = T.muted, style = MaterialTheme.typography.labelLarge) }
            else Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = T.muted)
        }
    }
}

/** Tarjeta grande de carátula (Escuchado recientemente). */
@Composable
fun SongCard(song: Song, size: Dp = 156.dp, onClick: () -> Unit) {
    Column(Modifier.width(size).clickable(onClick = onClick)) {
        Artwork(song.artwork, Modifier.size(size), corner = artCorner())
        Spacer(Modifier.height(8.dp))
        Text(song.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
        Text(song.artist, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = T.muted)
    }
}

@Composable
fun PlaylistCard(p: Playlist, size: Dp = 156.dp, onClick: () -> Unit) {
    Column(Modifier.width(size).clickable(onClick = onClick)) {
        PlaylistCover(p, size)
        Spacer(Modifier.height(8.dp))
        Text(p.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
        Text("${p.songs.size} canciones" + (p.source?.let { " · $it" } ?: ""), maxLines = 1,
            style = MaterialTheme.typography.bodySmall, color = T.muted)
    }
}

@Composable
fun SongRow(
    song: Song,
    player: PlayerConnection,
    isCurrent: Boolean = false,
    onClick: () -> Unit,
    extraActions: (@Composable ColumnScope.(close: () -> Unit) -> Unit)? = null,
) {
    val repo = TumbaoApp.repo
    val progress by repo.downloadProgress.collectAsStateWithLifecycle()
    val downloads by repo.library.downloads.collectAsStateWithLifecycle()
    val downloaded = downloads.any { it.id == song.id }
    var menu by remember { mutableStateOf(false) }

    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(start = 20.dp, end = 8.dp, top = 7.dp, bottom = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box {
            Artwork(song.artwork, Modifier.size(50.dp), corner = 8.dp)
            if (isCurrent) Box(
                Modifier.size(50.dp).clip(RoundedCornerShape(8.dp)).background(Black.copy(alpha = 0.55f)),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Rounded.GraphicEq, null, tint = White) }
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(song.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium,
                color = if (isCurrent) T.accent else T.text)
            Text(
                listOf(song.artist, formatDuration(song.durationSec)).filter { it.isNotBlank() }.joinToString(" • "),
                maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = T.muted,
            )
        }
        when (val p = progress[song.id]) {
            null -> if (downloaded) Icon(Icons.Rounded.ArrowCircleDown, "Descargada", Modifier.size(18.dp), tint = T.muted)
            else -> if (p < 0) Icon(Icons.Rounded.ErrorOutline, "Falló", Modifier.size(18.dp), tint = MaterialTheme.colorScheme.error)
            else CircularProgressIndicator(progress = { p }, Modifier.size(18.dp), strokeWidth = 2.dp, color = T.accent, trackColor = T.card2)
        }
        IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreHoriz, "Más", tint = T.muted) }
    }
    if (menu) SongSheet(song, player, downloaded, onDismiss = { menu = false }, extra = extraActions)
}

/** Menú de canción como hoja inferior (estilo Mochy). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SongSheet(
    song: Song, player: PlayerConnection, downloaded: Boolean, onDismiss: () -> Unit,
    extra: (@Composable ColumnScope.(close: () -> Unit) -> Unit)? = null,
) {
    val lib = TumbaoApp.repo.library
    val favs by lib.favorites.collectAsStateWithLifecycle()
    val fav = favs.any { it.id == song.id }
    var addTo by remember { mutableStateOf(false) }
    val nav = LocalNav.current
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    if (addTo) { AddToPlaylistSheet(listOf(song)) { addTo = false; onDismiss() }; return }

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = T.card, dragHandle = { BottomSheetDefaults.DragHandle(color = T.card2) }) {
        Row(Modifier.padding(horizontal = 20.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Artwork(song.artwork, Modifier.size(56.dp), corner = 10.dp)
            Spacer(Modifier.width(14.dp))
            Column {
                Text(song.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(song.artist, style = MaterialTheme.typography.bodySmall, color = T.muted, maxLines = 1)
            }
        }
        HorizontalDivider(Modifier.padding(vertical = 12.dp), color = T.card2)
        Column(Modifier.padding(bottom = 24.dp)) {
            SheetAction(Icons.Rounded.Sensors, "Iniciar radio") { player.playRadio(song); onDismiss() }
            SheetAction(Icons.AutoMirrored.Rounded.QueueMusic, "Reproducir después") { player.playNext(song); onDismiss() }
            SheetAction(Icons.AutoMirrored.Rounded.PlaylistAdd, "Agregar a la cola") { player.enqueue(song); onDismiss() }
            SheetAction(Icons.Rounded.LibraryAdd, "Agregar a una playlist") { addTo = true }
            SheetAction(if (fav) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, if (fav) "Quitar de Me gusta" else "Me gusta") {
                lib.toggleFavorite(song); onDismiss()
            }
            if (downloaded) SheetAction(Icons.Rounded.DeleteOutline, "Borrar descarga") { lib.deleteDownload(song); onDismiss() }
            else SheetAction(Icons.Rounded.ArrowCircleDown, "Descargar") { TumbaoApp.repo.download(song); onDismiss() }
            SheetAction(Icons.Rounded.Person, "Ir al artista") {
                scope.launch {
                    val id = TumbaoApp.repo.findArtistId(song.artist)
                    onDismiss()
                    if (id != null) { nav.playerOpen = false; nav.push(Route.Artist(id)) } else nav.search(song.artist)
                }
            }
            SheetAction(Icons.Rounded.Share, "Compartir") { shareSong(ctx, song); onDismiss() }
            val hidden by lib.hiddenSongs.collectAsStateWithLifecycle()
            SheetAction(Icons.Rounded.DoNotDisturbOn, if (song.id in hidden) "Volver a recomendar" else "No recomendar esta canción") {
                lib.toggleHidden(song.id); onDismiss()
            }
            extra?.invoke(this, onDismiss)
        }
    }
}

/** Elegir playlist (o crear una nueva) para agregar canciones. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddToPlaylistSheet(songs: List<Song>, onDone: (String?) -> Unit) {
    val lib = TumbaoApp.repo.library
    val playlists by lib.playlists.collectAsStateWithLifecycle()
    var newName by remember { mutableStateOf<String?>(null) }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    fun toast(msg: String) = android.widget.Toast.makeText(ctx, msg, android.widget.Toast.LENGTH_SHORT).show()

    if (newName != null) {
        NameDialog("Nueva playlist", "Nombre", newName!!, "Crear", onDismiss = { newName = null }) { name ->
            val id = lib.createPlaylist(name, songs)
            toast("Creada «$name»"); newName = null; onDone(id)
        }
    }
    ModalBottomSheet(onDismissRequest = { onDone(null) }, containerColor = T.card, dragHandle = { BottomSheetDefaults.DragHandle(color = T.card2) }) {
        Text("Agregar a playlist", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
        LazyColumn(Modifier.fillMaxHeight(0.7f), contentPadding = PaddingValues(bottom = 24.dp)) {
            item {
                Row(Modifier.fillMaxWidth().clickable { newName = "" }.padding(horizontal = 20.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(52.dp).clip(RoundedCornerShape(10.dp)).background(T.card2), Alignment.Center) { Icon(Icons.Rounded.Add, null) }
                    Spacer(Modifier.width(14.dp))
                    Text("Nueva playlist", style = MaterialTheme.typography.titleMedium)
                }
            }
            items(playlists, key = { it.id }) { p ->
                Row(Modifier.fillMaxWidth().clickable {
                    val n = lib.addToPlaylist(p.id, songs)
                    toast(if (n > 0) "Agregada a «${p.name}»" else "Ya estaba en «${p.name}»"); onDone(p.id)
                }.padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    PlaylistCover(p, 52.dp, corner = 10.dp)
                    Spacer(Modifier.width(14.dp))
                    Column {
                        Text(p.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${p.songs.size} canciones", style = MaterialTheme.typography.bodySmall, color = T.muted)
                    }
                }
            }
        }
    }
}

@Composable
fun NameDialog(title: String, label: String, initial: String, confirm: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var text by remember { mutableStateOf(initial) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = T.card,
        title = { Text(title, style = MaterialTheme.typography.titleLarge) },
        text = {
            OutlinedTextField(
                text, { text = it }, label = { Text(label) }, singleLine = true, modifier = Modifier.focusRequester(focus),
                colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = T.accent, focusedLabelColor = T.accent, cursorColor = T.accent),
            )
        },
        confirmButton = { TextButton(onClick = { if (text.isNotBlank()) onConfirm(text.trim()) }) { Text(confirm, color = T.accent) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar", color = T.muted) } },
    )
}

@Composable
fun ConfirmDialog(title: String, text: String, confirm: String, onDismiss: () -> Unit, onConfirm: () -> Unit) = AlertDialog(
    onDismissRequest = onDismiss, containerColor = T.card,
    title = { Text(title, style = MaterialTheme.typography.titleLarge) }, text = { Text(text, color = T.muted) },
    confirmButton = { TextButton(onClick = onConfirm) { Text(confirm, color = MaterialTheme.colorScheme.error) } },
    dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar", color = T.muted) } },
)

@Composable
fun SheetAction(icon: ImageVector, text: String, color: Color = T.text, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 24.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = color)
        Spacer(Modifier.width(18.dp))
        Text(text, style = MaterialTheme.typography.bodyLarge, color = color)
    }
}

@Composable
fun EmptyHint(text: String) {
    Text(
        text, color = T.muted, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 48.dp),
    )
}

@Composable
fun Loading() = Box(Modifier.fillMaxWidth().padding(40.dp), Alignment.Center) { CircularProgressIndicator(color = T.accent) }

fun shareSong(ctx: android.content.Context, song: Song) {
    val text = "${song.title} — ${song.artist}\nhttps://music.youtube.com/watch?v=${song.id}"
    val i = android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain").putExtra(android.content.Intent.EXTRA_TEXT, text)
    ctx.startActivity(android.content.Intent.createChooser(i, "Compartir canción").addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
}
