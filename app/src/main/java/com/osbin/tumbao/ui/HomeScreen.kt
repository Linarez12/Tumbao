package com.osbin.tumbao.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Celebration
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.osbin.tumbao.R
import com.osbin.tumbao.TumbaoApp
import com.osbin.tumbao.data.HomeSection
import com.osbin.tumbao.data.Recommender
import com.osbin.tumbao.data.Song
import com.osbin.tumbao.playback.PlayerConnection
import kotlinx.coroutines.launch
import java.util.Calendar

@Composable
fun HomeScreen(player: PlayerConnection) {
    val nav = LocalNav.current
    val repo = TumbaoApp.repo
    val lib = repo.library
    val rec = repo.recommender
    val history by lib.history.collectAsStateWithLifecycle()
    val mostPlayed by lib.mostPlayed.collectAsStateWithLifecycle()
    val playlists by lib.playlists.collectAsStateWithLifecycle()
    val hidden by lib.settings.hiddenSections.collectAsStateWithLifecycle()
    val profile by repo.profiles.current.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var forYou by remember(profile.id) { mutableStateOf<List<Song>>(emptyList()) }
    var because by remember(profile.id) { mutableStateOf<List<Recommender.Because>>(emptyList()) }
    var trending by remember { mutableStateOf<List<Song>>(emptyList()) }
    var hits by remember { mutableStateOf<List<Song>>(emptyList()) }
    var artists by remember { mutableStateOf<List<Recommender.TrendArtist>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    fun show(s: HomeSection) = s.name !in hidden

    LaunchedEffect(profile.id, history.isEmpty()) {
        loading = true
        if (history.isNotEmpty()) {
            launch { forYou = rec.forYou() }
            launch { because = rec.because() }
        }
        val c = rec.charts(); trending = c.first; hits = c.second; artists = c.third
        loading = false
    }
    val nearby by com.osbin.tumbao.pachanga.PachangaDiscovery.nearby.collectAsStateWithLifecycle()
    val online by com.osbin.tumbao.data.NetworkState.online.collectAsStateWithLifecycle()
    val downloadsOffline by TumbaoApp.repo.library.downloads.collectAsStateWithLifecycle()
    val hero = forYou.firstOrNull() ?: trending.firstOrNull()
    val greeting = when (Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) {
        in 5..11 -> "Buenos días"; in 12..18 -> "Buenas tardes"; else -> "Buenas noches"
    }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = nav.bottomPadding)) {
        if (show(HomeSection.Hero)) item {
            Hero(hero, if (forYou.isNotEmpty()) history.firstOrNull()?.artist else null,
                onSettings = { nav.push(Route.Settings) }, onParty = { nav.push(Route.Pachanga) },
                onPlay = { hero?.let { h -> if (forYou.isNotEmpty()) player.play(forYou) else player.playRadio(h) } })
        } else item {
            Row(Modifier.statusBarsPadding().padding(start = 20.dp, end = 16.dp, top = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("$greeting, ${profile.name}", style = MaterialTheme.typography.headlineLarge, modifier = Modifier.weight(1f))
                CircleIcon(Icons.Rounded.Celebration, "Pachanga") { nav.push(Route.Pachanga) }
                Spacer(Modifier.width(8.dp))
                CircleIcon(Icons.Rounded.Settings, "Ajustes") { nav.push(Route.Settings) }
            }
        }
        // Sin internet: lo descargado primero (como el modo sin conexión de Mochy)
        if (!online) {
            item {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).clip(RoundedCornerShape(18.dp)).background(T.card).padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.WifiOff, null, tint = T.muted)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Estás sin internet", style = MaterialTheme.typography.titleMedium)
                        Text(if (downloadsOffline.isEmpty()) "Descarga canciones o playlists para escucharlas así." else "Puedes escuchar tus ${downloadsOffline.size} descargas.",
                            style = MaterialTheme.typography.bodySmall, color = T.muted)
                    }
                    if (downloadsOffline.isNotEmpty()) PillButton("Escuchar", Icons.Rounded.PlayArrow, bg = T.accent, fg = T.onAccent) { player.play(downloadsOffline.shuffled()) }
                }
            }
        }
        // Como la Jam: si alguien en tu Wi-Fi tiene una Pachanga, te invita
        nearby.firstOrNull()?.let { n ->
            item {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp).clip(RoundedCornerShape(20.dp))
                    .background(Brush.horizontalGradient(listOf(Color(0xFFFF5C8A), Color(0xFFA98BFF))))
                    .clickable { nav.push(Route.PachangaGuest(n.link)) }.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Celebration, null, tint = Color.White, modifier = Modifier.size(28.dp))
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("${n.host} armó una Pachanga", style = MaterialTheme.typography.titleMedium, color = Color.White)
                        Text("Está en tu misma red. ¡Únete y pon canciones!", style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.85f))
                    }
                    Text("Unirme", color = Color.White, style = MaterialTheme.typography.labelLarge)
                }
            }
        }
        if (show(HomeSection.Recent) && history.isNotEmpty()) {
            item { SectionHeader("Escuchado recientemente") { nav.push(Route.Shelf(Collection.History)) } }
            item { SongCardRow(history.take(15), player) }
        }
        if (show(HomeSection.Mix) && forYou.size > 1) {
            item {
                SectionHeader("Para ti", action = "Otra mezcla") { scope.launch { forYou = rec.forYou(force = true) } }
            }
            item { SongCardRow(forYou.drop(1).take(20), player, playAll = forYou) }
        }
        if (show(HomeSection.Because)) because.forEach { b ->
            item {
                Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 16.dp, top = 26.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Artwork(b.artwork, Modifier.size(42.dp), corner = 21.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Porque escuchas", style = MaterialTheme.typography.labelMedium, color = T.muted)
                        Text(b.artist, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    CircleIcon(Icons.Rounded.PlayArrow, "Reproducir", size = 36.dp, bg = T.accent, tint = T.onAccent) { player.play(b.songs) }
                }
            }
            item { SongCardRow(b.songs, player) }
        }
        if (show(HomeSection.Playlists) && playlists.isNotEmpty()) {
            item { SectionHeader("Tus playlists") { nav.select(Tab.Library) } }
            item {
                LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    items(playlists.take(12), key = { it.id }) { p -> PlaylistCard(p) { nav.push(Route.PlaylistPage(p.id)) } }
                }
            }
        }
        if (show(HomeSection.Trending) && trending.isNotEmpty()) {
            item { SectionHeader("Tendencias en Guatemala", action = "Reproducir") { player.play(trending) } }
            itemsIndexed(trending.take(10)) { i, s ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${i + 1}", style = MaterialTheme.typography.titleMedium, color = T.muted, modifier = Modifier.padding(start = 20.dp).width(24.dp))
                    Box(Modifier.weight(1f)) { SongRow(s, player, onClick = { player.play(trending, i) }) }
                }
            }
        }
        if (show(HomeSection.Artists) && artists.isNotEmpty()) {
            item { SectionHeader("Artistas del momento") }
            item {
                LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    items(artists) { a ->
                        Column(Modifier.width(92.dp).clickable { val id = a.browseId; if (id != null) nav.push(Route.Artist(id)) else nav.search(a.name) }, horizontalAlignment = Alignment.CenterHorizontally) {
                            Artwork(a.thumbnail, Modifier.size(92.dp), corner = 46.dp)
                            Spacer(Modifier.height(6.dp))
                            Text(a.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
        if (show(HomeSection.Hits) && hits.isNotEmpty()) {
            item { SectionHeader("Lo más popular en Guatemala", action = "Reproducir") { player.play(hits) } }
            item { SongCardRow(hits.take(25), player, playAll = hits) }
        }
        if (show(HomeSection.MostPlayed) && mostPlayed.isNotEmpty()) {
            item { SectionHeader("Lo más escuchado") }
            item { SongCardRow(mostPlayed, player) }
        }
        if (trending.isEmpty() && forYou.isEmpty() && loading) item { Loading() }
        if (trending.isEmpty() && forYou.isEmpty() && !loading && history.isEmpty()) item {
            EmptyHint("Busca algo o toca un ánimo en Buscar para empezar. Tumbi te irá recomendando según lo que escuches.")
        }
    }
}

@Composable
private fun SongCardRow(songs: List<Song>, player: PlayerConnection, playAll: List<Song> = songs) {
    LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        itemsIndexed(songs, key = { _, s -> s.id }) { _, s ->
            SongCard(s) { player.play(playAll, playAll.indexOfFirst { it.id == s.id }.coerceAtLeast(0)) }
        }
    }
}

@Composable
private fun Hero(hero: Song?, because: String?, onSettings: () -> Unit, onParty: () -> Unit, onPlay: () -> Unit) {
    val bg = T.bg
    Box(Modifier.fillMaxWidth().height(480.dp)) {
        if (hero != null) AsyncImage(hero.artwork, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        else Box(Modifier.fillMaxSize().background(Color(0xFF2A2833)))
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    0f to Black.copy(alpha = 0.40f), 0.40f to Black.copy(alpha = 0.15f),
                    0.78f to Black.copy(alpha = 0.72f), 0.90f to Black.copy(alpha = 0.72f), 1f to bg,
                )
            )
        )
        Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Image(painterResource(R.drawable.ic_logo), "Tumbao", Modifier.size(42.dp))
            Spacer(Modifier.weight(1f))
            Row(Modifier.clip(CircleShape).background(Black.copy(alpha = 0.4f)).clickable(onClick = onParty).padding(horizontal = 14.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Celebration, null, Modifier.size(18.dp), tint = White)
                Spacer(Modifier.width(6.dp))
                Text("Pachanga", style = MaterialTheme.typography.labelLarge, color = White)
            }
            Spacer(Modifier.width(8.dp))
            CircleIcon(Icons.Rounded.Settings, "Ajustes", bg = Black.copy(alpha = 0.4f), tint = White, onClick = onSettings)
        }
        Column(Modifier.align(Alignment.BottomStart).padding(start = 20.dp, end = 20.dp, bottom = 52.dp)) {
            if (hero != null) {
                Text(
                    buildAnnotatedString {
                        if (because != null) {
                            withStyle(SpanStyle(color = White.copy(alpha = 0.65f))) { append("Porque escuchas ") }
                            withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = White)) { append(because) }
                        } else withStyle(SpanStyle(color = White.copy(alpha = 0.65f))) { append("En tendencia en Guatemala") }
                    },
                    style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Text("${hero.artist} - ${hero.title}", style = MaterialTheme.typography.headlineSmall, color = White,
                    maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(vertical = 6.dp))
                Spacer(Modifier.height(8.dp))
                PillButton("Escuchar", Icons.AutoMirrored.Rounded.ArrowForward, bg = White.copy(alpha = 0.22f), fg = White, onClick = onPlay)
            }
        }
    }
}
