package com.osbin.tumbao.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import androidx.compose.ui.layout.ContentScale
import com.osbin.tumbao.TumbaoApp
import com.osbin.tumbao.data.*
import com.osbin.tumbao.playback.PlayerConnection
import kotlinx.coroutines.launch

/** Abre lo que sea que se toque: canción/video lo reproduce, lo demás navega. */
fun openItem(item: BrowseItem, nav: Nav, player: PlayerConnection) {
    when (item.kind) {
        ItemKind.Artist -> item.browseId?.let { nav.push(Route.Artist(it)) }
        ItemKind.Album, ItemKind.Playlist -> item.browseId?.let { nav.push(Route.Online(it)) }
        else -> item.toSong()?.let { player.playRadio(it) }
    }
}

@Composable
fun BrowseCard(item: BrowseItem, size: Dp = 150.dp, onClick: () -> Unit) {
    val round = item.kind == ItemKind.Artist
    Column(Modifier.width(size).clickable(onClick = onClick), horizontalAlignment = if (round) Alignment.CenterHorizontally else Alignment.Start) {
        if (round) AsyncImage(item.image, null, Modifier.size(size).clip(CircleShape).background(T.card2), contentScale = ContentScale.Crop)
        else Artwork(item.image, Modifier.size(if (item.kind == ItemKind.Video) size else size), corner = artCorner())
        Spacer(Modifier.height(8.dp))
        Text(item.title, maxLines = if (round) 1 else 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall,
            textAlign = if (round) TextAlign.Center else TextAlign.Start)
        if (!round) Text(item.subtitle, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = T.muted)
    }
}

@Composable
fun BrowseRow(item: BrowseItem, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        if (item.kind == ItemKind.Artist) AsyncImage(item.image, null, Modifier.size(54.dp).clip(CircleShape).background(T.card2), contentScale = ContentScale.Crop)
        else Artwork(item.image, Modifier.size(54.dp), corner = 8.dp)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(item.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(item.subtitle, style = MaterialTheme.typography.bodySmall, color = T.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(when (item.kind) {
            ItemKind.Artist -> Icons.Rounded.Person; ItemKind.Album -> Icons.Rounded.Album
            ItemKind.Playlist -> Icons.AutoMirrored.Rounded.QueueMusic; else -> Icons.Rounded.PlayArrow
        }, null, tint = T.muted, modifier = Modifier.size(20.dp))
    }
}

/** Página de artista: foto grande, seguir, radio, canciones top y estantes. */
@Composable
fun ArtistScreen(id: String, player: PlayerConnection) {
    val nav = LocalNav.current
    val repo = TumbaoApp.repo
    val lib = repo.library
    val current by player.state.collectAsStateWithLifecycle()
    val followed by lib.followedArtists.collectAsStateWithLifecycle()
    var page by remember { mutableStateOf<ArtistPage?>(null) }
    var failed by remember { mutableStateOf(false) }
    var showAll by remember { mutableStateOf(false) }
    var bio by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(id) { runCatching { repo.artist(id) }.onSuccess { page = it }.onFailure { failed = true } }

    val p = page
    if (p == null) {
        Column(Modifier.fillMaxSize().background(T.bg).statusBarsPadding()) {
            Row(Modifier.padding(16.dp)) { CircleIcon(Icons.AutoMirrored.Rounded.ArrowBack, "Atrás") { nav.pop() } }
            if (failed) EmptyHint("No pude abrir este artista. Revisa tu internet.") else Loading()
        }
        return
    }
    val isFollowed = followed.any { it.browseId == id }
    val topSongs = p.shelves.firstOrNull { it.songs.isNotEmpty() }?.songs.orEmpty()
    val artColor = rememberArtColor(p.thumbnail)

    LazyColumn(Modifier.fillMaxSize().background(T.bg), contentPadding = PaddingValues(bottom = nav.bottomPadding)) {
        item {
            Box(Modifier.fillMaxWidth().aspectRatio(1.1f)) {
                AsyncImage(p.thumbnail, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Brush.verticalGradient(
                    0f to Color.Black.copy(alpha = 0.35f), 0.45f to Color.Transparent, 1f to T.bg)))
                Row(Modifier.statusBarsPadding().padding(16.dp)) {
                    CircleIcon(Icons.AutoMirrored.Rounded.ArrowBack, "Atrás", size = 36.dp, bg = Black.copy(alpha = 0.35f), tint = White) { nav.pop() }
                }
                Column(Modifier.align(Alignment.BottomStart).padding(horizontal = 20.dp)) {
                    Text(p.name, style = MaterialTheme.typography.displaySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    p.subscribers?.let { Text("$it suscriptores", style = MaterialTheme.typography.bodySmall, color = T.muted) }
                }
            }
        }
        item {
            Row(Modifier.padding(horizontal = 20.dp, vertical = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                PillButton("Reproducir", Icons.Rounded.PlayArrow, bg = lerp(artColor, T.accent, 0.35f), fg = White) {
                    if (topSongs.isNotEmpty()) player.play(topSongs)
                }
                CircleIcon(Icons.Rounded.Shuffle, "Aleatorio") { if (topSongs.isNotEmpty()) player.playShuffled(topSongs) }
                CircleIcon(Icons.Rounded.Sensors, "Radio del artista") {
                    scope.launch {
                        val radio = p.radioPlaylistId?.let { runCatching { repo.collection(it).songs }.getOrNull() }
                            ?.takeIf { it.isNotEmpty() } ?: topSongs.firstOrNull()?.let { repo.radio(it.id) }.orEmpty()
                        if (radio.isNotEmpty()) player.play(radio)
                    }
                }
                Spacer(Modifier.weight(1f))
                OutlinedButton(
                    onClick = { lib.toggleFollow(BrowseItem(p.name, "Artista", p.thumbnail, ItemKind.Artist, browseId = id)) },
                    border = androidx.compose.foundation.BorderStroke(1.dp, if (isFollowed) T.accent else T.muted),
                ) { Text(if (isFollowed) "Siguiendo" else "Seguir", color = if (isFollowed) T.accent else T.text) }
            }
        }
        p.description?.let { d ->
            item {
                Text(d, style = MaterialTheme.typography.bodyMedium, color = T.muted, maxLines = if (bio) 40 else 3, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 20.dp).clickable { bio = !bio })
            }
        }
        if (topSongs.isNotEmpty()) {
            item { SectionHeader("Canciones populares", if (topSongs.size > 5) (if (showAll) "Menos" else "Ver todas") else null) { showAll = !showAll } }
            itemsIndexed(if (showAll) topSongs else topSongs.take(5), key = { _, s -> "top" + s.id }) { i, s ->
                SongRow(s, player, isCurrent = current.current?.id == s.id, onClick = { player.play(topSongs, i) })
            }
        }
        items(p.shelves.filter { it.items.isNotEmpty() }) { shelf ->
            SectionHeader(shelf.title, if (shelf.moreBrowseId?.startsWith("VL") == true) "Ver todo" else null) {
                shelf.moreBrowseId?.let { nav.push(Route.Online(it)) }
            }
            LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                items(shelf.items, key = { (it.browseId ?: it.videoId).orEmpty() + it.title }) { item ->
                    BrowseCard(item, if (item.kind == ItemKind.Artist) 120.dp else 150.dp) { openItem(item, nav, player) }
                }
            }
        }
    }
}

/** Álbum o playlist de YouTube Music, con opción de guardarla en la biblioteca. */
@Composable
fun OnlineCollectionScreen(id: String, player: PlayerConnection) {
    val nav = LocalNav.current
    val ctx = LocalContext.current
    val repo = TumbaoApp.repo
    val lib = repo.library
    val current by player.state.collectAsStateWithLifecycle()
    val playlists by lib.playlists.collectAsStateWithLifecycle()
    var page by remember { mutableStateOf<CollectionPage?>(null) }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(id) { runCatching { repo.collection(id) }.onSuccess { page = it }.onFailure { failed = true } }
    val c = page
    if (c == null) {
        Column(Modifier.fillMaxSize().background(T.bg).statusBarsPadding()) {
            Row(Modifier.padding(16.dp)) { CircleIcon(Icons.AutoMirrored.Rounded.ArrowBack, "Atrás") { nav.pop() } }
            if (failed) EmptyHint("No pude abrir esto. Revisa tu internet.") else Loading()
        }
        return
    }
    val url = "https://music.youtube.com/" + if (c.isAlbum) "browse/${c.id}" else "playlist?list=${c.id.removePrefix("VL")}"
    val saved = playlists.firstOrNull { it.sourceUrl == url }
    val artColor = rememberArtColor(c.thumbnail)
    LazyColumn(Modifier.fillMaxSize().background(T.bg), contentPadding = PaddingValues(bottom = nav.bottomPadding)) {
        item {
            ColorHeader(lerp(artColor, Color.Black, 0.1f), lerp(artColor, Color.Black, 0.35f), onBack = { nav.pop() }) {
                Box(Modifier.fillMaxWidth().padding(top = 8.dp), Alignment.Center) { Artwork(c.thumbnail, Modifier.size(220.dp), corner = artCorner()) }
                Spacer(Modifier.height(18.dp))
                Text(c.title, style = MaterialTheme.typography.headlineLarge, color = White, maxLines = 2, overflow = TextOverflow.Ellipsis)
                c.artist?.let { a ->
                    Text(a, style = MaterialTheme.typography.titleMedium, color = White,
                        modifier = Modifier.clickable(enabled = c.artistId != null) { c.artistId?.let { nav.push(Route.Artist(it)) } })
                }
                Text(listOf(c.subtitle, c.info).filter { it.isNotBlank() }.joinToString(" · "), style = MaterialTheme.typography.bodySmall,
                    color = White.copy(alpha = 0.75f), maxLines = 2)
                HeaderButtons({ if (c.songs.isNotEmpty()) player.play(c.songs) }, { if (c.songs.isNotEmpty()) player.playShuffled(c.songs) },
                    { shareText(ctx, "${c.title}\n$url") }) {
                    CircleIcon(if (saved != null) Icons.Rounded.LibraryAddCheck else Icons.Rounded.LibraryAdd,
                        if (saved != null) "Abrir en tu biblioteca" else "Guardar en tu biblioteca",
                        bg = if (saved != null) T.accent else White.copy(alpha = 0.22f), tint = White) {
                        if (saved != null) nav.push(Route.PlaylistPage(saved.id))
                        else lib.createPlaylist(c.title, c.songs, source = if (c.isAlbum) "Álbum" else "YouTube Music", sourceUrl = url)
                    }
                }
            }
        }
        if (c.songs.isEmpty()) item { EmptyHint("No trae canciones disponibles.") }
        itemsIndexed(c.songs, key = { i, s -> "$i" + s.id }) { i, s ->
            SongRow(s, player, isCurrent = current.current?.id == s.id, onClick = { player.play(c.songs, i) })
        }
    }
}

fun shareText(ctx: android.content.Context, text: String) {
    val i = android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain").putExtra(android.content.Intent.EXTRA_TEXT, text)
    ctx.startActivity(android.content.Intent.createChooser(i, "Compartir").addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
}
