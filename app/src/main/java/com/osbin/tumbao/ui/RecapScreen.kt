package com.osbin.tumbao.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.osbin.tumbao.TumbaoApp
import com.osbin.tumbao.data.Recap
import com.osbin.tumbao.data.RecapStats
import com.osbin.tumbao.playback.PlayerConnection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val RECAP_COLORS = listOf(
    listOf(Color(0xFFFF5C8A), Color(0xFF7B2FF7)),
    listOf(Color(0xFF2EC4D6), Color(0xFF1B3A8C)),
    listOf(Color(0xFFFFC53D), Color(0xFFFF5C3D)),
    listOf(Color(0xFF34C759), Color(0xFF0B5D4B)),
    listOf(Color(0xFFA98BFF), Color(0xFF2B1B3D)),
)

private fun hourText(h: Int) = when (h) {
    in 5..11 -> "en la mañana"; in 12..18 -> "en la tarde"; in 19..22 -> "en la noche"; else -> "de madrugada"
} + " (${if (h % 12 == 0) 12 else h % 12} ${if (h < 12) "a. m." else "p. m."})"

/** Tumbao Recap: tus números de la semana, mes, año o desde siempre (como Wrapped/Replay, pero cuando quieras). */
@Composable
fun RecapScreen(player: PlayerConnection) {
    val nav = LocalNav.current
    val ctx = LocalContext.current
    val lib = TumbaoApp.repo.library
    val profile by TumbaoApp.repo.profiles.current.collectAsState()
    var range by remember { mutableStateOf(Recap.Range.Month) }
    var stats by remember { mutableStateOf<RecapStats?>(null) }
    LaunchedEffect(range, profile.id) { stats = withContext(Dispatchers.IO) { Recap.compute(lib.plays.all(), range) } }
    val layer = rememberGraphicsLayer()
    val scope = rememberCoroutineScope()

    LazyColumn(Modifier.fillMaxSize().background(T.bg).statusBarsPadding(), contentPadding = PaddingValues(bottom = nav.bottomPadding + 24.dp)) {
        item {
            Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                CircleIcon(Icons.AutoMirrored.Rounded.ArrowBack, "Atrás") { nav.pop() }
                Spacer(Modifier.width(12.dp))
                Text("Tu Recap", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f))
                CircleIcon(Icons.Rounded.Share, "Compartir") {
                    scope.launch { shareImage(ctx, layer.toImageBitmap(), "tumbao-recap", "Mi Recap de Tumbao 🎧") }
                }
            }
        }
        item {
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(Recap.Range.entries) { r ->
                    FilterChip(selected = range == r, onClick = { range = r }, label = { Text(r.label) }, border = null, shape = RoundedCornerShape(50),
                        colors = FilterChipDefaults.filterChipColors(containerColor = T.card, labelColor = T.text, selectedContainerColor = T.accent, selectedLabelColor = T.onAccent))
                }
            }
        }
        val s = stats
        if (s == null) { item { Loading() }; return@LazyColumn }
        if (s.plays == 0) {
            item { EmptyHint("Todavía no hay escuchas en este rango. Cuenta toda canción que oigas al menos 30 segundos.") }
            return@LazyColumn
        }
        // Tarjeta resumen: es la que se comparte como imagen
        item {
            Column(Modifier.padding(16.dp).clip(RoundedCornerShape(28.dp))
                .drawWithContent { layer.record { this@drawWithContent.drawContent() }; drawLayer(layer) }
                .background(Brush.linearGradient(RECAP_COLORS[0])).padding(22.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Avatar(profile, 40.dp)
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text(profile.name, color = White, style = MaterialTheme.typography.titleMedium)
                        Text("Recap · ${s.label.lowercase()}", color = White.copy(alpha = 0.8f), style = MaterialTheme.typography.bodySmall)
                    }
                    Spacer(Modifier.weight(1f))
                    Text("TUMBAO", color = White.copy(alpha = 0.85f), fontWeight = FontWeight.Black, letterSpacing = 2.sp)
                }
                Spacer(Modifier.height(20.dp))
                Text("${s.minutes}", color = White, fontSize = 64.sp, fontWeight = FontWeight.Black, lineHeight = 64.sp)
                Text("minutos escuchando música", color = White, style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(18.dp))
                Row {
                    Column(Modifier.weight(1f)) {
                        Text("Top artistas", color = White.copy(alpha = 0.8f), style = MaterialTheme.typography.labelLarge)
                        s.topArtists.take(5).forEachIndexed { i, a -> Text("${i + 1}. ${a.first}", color = White, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold) }
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Top canciones", color = White.copy(alpha = 0.8f), style = MaterialTheme.typography.labelLarge)
                        s.topSongs.take(5).forEachIndexed { i, (p, _) -> Text("${i + 1}. ${p.title}", color = White, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold) }
                    }
                }
                Spacer(Modifier.height(16.dp))
                Text("Eres: ${s.personality.first}", color = White, style = MaterialTheme.typography.titleLarge)
            }
        }
        s.topArtists.firstOrNull()?.let { a ->
            item {
                StoryCard(RECAP_COLORS[1], "Tu artista #1") {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Artwork(a.third, Modifier.size(88.dp).clip(CircleShape), corner = 44.dp)
                        Spacer(Modifier.width(16.dp))
                        Column {
                            Text(a.first, color = White, style = MaterialTheme.typography.headlineSmall, maxLines = 2)
                            Text("${a.second} minutos juntos", color = White.copy(alpha = 0.85f))
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    PillButton("Ver artista", Icons.Rounded.Person, bg = White, fg = Color.Black) {
                        scope.launch { TumbaoApp.repo.findArtistId(a.first)?.let { nav.push(Route.Artist(it)) } ?: nav.search(a.first) }
                    }
                }
            }
        }
        item {
            StoryCard(RECAP_COLORS[2], "Tus canciones más escuchadas") {
                s.topSongs.take(5).forEachIndexed { i, (p, n) ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("${i + 1}", color = White, fontWeight = FontWeight.Black, fontSize = 22.sp, modifier = Modifier.width(30.dp))
                        Artwork(p.thumb, Modifier.size(46.dp), corner = 8.dp)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(p.title, color = White, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
                            Text("${p.artist} · $n veces", color = White.copy(alpha = 0.8f), maxLines = 1, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                PillButton("Escuchar tu top", Icons.Rounded.PlayArrow, bg = White, fg = Color.Black) {
                    val songs = s.topSongs.map { (p, _) -> com.osbin.tumbao.data.Song(p.id, p.title, p.artist, p.thumb) }
                    player.play(songs)
                }
            }
        }
        item {
            StoryCard(RECAP_COLORS[3], "Tus hábitos") {
                Habit(Icons.Rounded.Schedule, s.topHour?.let { "Escuchas más ${hourText(it)}" } ?: "—")
                Habit(Icons.Rounded.LocalFireDepartment, if (s.streakDays > 1) "Racha de ${s.streakDays} días seguidos" else "Escucha mañana para empezar una racha")
                Habit(Icons.Rounded.MusicNote, "${s.distinctSongs} canciones distintas · ${s.plays} reproducciones")
            }
        }
        item {
            StoryCard(RECAP_COLORS[4], "Tu tipo de oyente") {
                Text(s.personality.first, color = White, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Black)
                Text(s.personality.second, color = White.copy(alpha = 0.85f))
            }
        }
    }
}

@Composable
private fun StoryCard(colors: List<Color>, title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth().clip(RoundedCornerShape(28.dp))
        .background(Brush.linearGradient(colors)).padding(22.dp)) {
        Text(title, color = White.copy(alpha = 0.85f), style = MaterialTheme.typography.labelLarge)
        Spacer(Modifier.height(12.dp))
        content()
    }
}

@Composable
private fun Habit(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String) {
    Row(Modifier.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = White, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(12.dp))
        Text(text, color = White, style = MaterialTheme.typography.titleMedium)
    }
}
