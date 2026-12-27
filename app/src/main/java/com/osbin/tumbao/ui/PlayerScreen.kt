package com.osbin.tumbao.ui

import android.graphics.drawable.BitmapDrawable
import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.withStyle
import androidx.compose.foundation.lazy.items as lazyItems
import androidx.compose.ui.composed
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import androidx.palette.graphics.Palette
import coil.compose.AsyncImage
import coil.imageLoader
import coil.request.ImageRequest
import com.osbin.tumbao.TumbaoApp
import com.osbin.tumbao.data.Lyrics
import com.osbin.tumbao.data.formatDuration
import com.osbin.tumbao.playback.PlayerConnection
import kotlinx.coroutines.launch

fun Modifier.clickableNoRipple(onClick: () -> Unit) = composed {
    clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick)
}

/** Color oscuro dominante de la carátula (como el fondo del reproductor de Mochy). */
@Composable
fun rememberArtColor(url: String?): Color {
    val ctx = LocalContext.current
    var target by remember { mutableStateOf(Color(0xFF1C1A24)) }
    LaunchedEffect(url) {
        url ?: return@LaunchedEffect
        val res = ctx.imageLoader.execute(ImageRequest.Builder(ctx).data(url).allowHardware(false).size(128).build())
        val bmp = (res.drawable as? BitmapDrawable)?.bitmap ?: return@LaunchedEffect
        val p = Palette.from(bmp).generate()
        val sw = p.darkMutedSwatch ?: p.mutedSwatch ?: p.darkVibrantSwatch ?: p.dominantSwatch ?: return@LaunchedEffect
        target = lerp(Color(sw.rgb), Black, 0.35f)
    }
    return animateColorAsState(target, tween(700), label = "artColor").value
}

// ======================= MINI REPRODUCTOR =======================

@Composable
fun MiniPlayer(player: PlayerConnection, onOpen: () -> Unit) {
    val s by player.state.collectAsStateWithLifecycle()
    val song = s.current ?: return
    // Deslizar a los lados para cambiar de canción (como Spotify/Metrolist)
    val swipeOn by TumbaoApp.repo.library.settings.miniSwipe.collectAsStateWithLifecycle()
    val dx = remember { androidx.compose.animation.core.Animatable(0f) }
    val scope = rememberCoroutineScope()
    val density = androidx.compose.ui.platform.LocalDensity.current
    val limit = with(density) { 90.dp.toPx() }
    Box(
        Modifier.fillMaxWidth().padding(horizontal = 14.dp)
            .graphicsLayer { translationX = dx.value; alpha = 1f - (kotlin.math.abs(dx.value) / (limit * 3)).coerceAtMost(0.5f) }
            .clip(RoundedCornerShape(22.dp))
            .background(T.p.navBar).clickable(onClick = onOpen)
            .then(if (!swipeOn) Modifier else Modifier.pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragEnd = {
                        scope.launch {
                            when {
                                dx.value < -limit -> { dx.animateTo(-limit * 3); player.next(); dx.snapTo(limit * 2); dx.animateTo(0f) }
                                dx.value > limit -> { dx.animateTo(limit * 3); player.previous(); dx.snapTo(-limit * 2); dx.animateTo(0f) }
                                else -> dx.animateTo(0f)
                            }
                        }
                    },
                    onDragCancel = { scope.launch { dx.animateTo(0f) } },
                ) { _, d -> scope.launch { dx.snapTo(dx.value + d) } }
            })
    ) {
        Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            // En modo video el video sigue aquí en pequeño, en lugar de la portada (como Spotify)
            androidx.compose.animation.AnimatedContent(VideoMode.on, label = "mini") { video ->
                if (video) Box(Modifier.size(width = 88.dp, height = 52.dp).clip(RoundedCornerShape(12.dp))) {
                    Artwork(song.artwork, Modifier.matchParentSize(), corner = 12.dp)
                    VideoPane(player, song, Modifier.matchParentSize(), fill = true, showStatus = false, priority = VideoSession.MINI)
                } else Artwork(song.artwork, Modifier.size(52.dp), corner = 12.dp)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(song.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                Text(
                    s.error ?: song.artist, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (s.error != null) MaterialTheme.colorScheme.error else T.muted,
                )
            }
            Box(Modifier.size(44.dp).clickableNoRipple { player.togglePlay() }, Alignment.Center) {
                if (s.isBuffering) CircularProgressIndicator(Modifier.size(22.dp), color = T.text, strokeWidth = 2.dp)
                else Icon(if (s.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, "Reproducir", Modifier.size(32.dp), tint = T.text)
            }
            Box(Modifier.size(44.dp).clickableNoRipple { player.next() }, Alignment.Center) {
                Icon(Icons.Rounded.FastForward, "Siguiente", Modifier.size(32.dp), tint = T.text)
            }
        }
        val p = if (s.durationMs > 0) (s.positionMs.toFloat() / s.durationMs).coerceIn(0f, 1f) else 0f
        Box(Modifier.align(Alignment.BottomStart).fillMaxWidth(p).height(2.dp).background(T.text.copy(alpha = 0.6f)))
    }
}

// ======================= REPRODUCTOR COMPLETO =======================

/** El reproductor siempre va "oscuro sobre la carátula", aunque la app esté en modo claro. */
@Composable
fun PlayerScreen(player: PlayerConnection, onClose: () -> Unit) {
    val pure by TumbaoApp.repo.library.settings.pureBlack.collectAsStateWithLifecycle()
    val accent by TumbaoApp.repo.library.settings.accent.collectAsStateWithLifecycle()
    CompositionLocalProvider(
        LocalPalette provides darkPalette(pure, accent, null).copy(accent = if (T.isDark) T.accent else darkPalette(pure, accent, null).accent),
        androidx.compose.material3.LocalContentColor provides White,
    ) { PlayerContent(player, onClose) }
}

@Composable
private fun PlayerContent(player: PlayerConnection, onClose: () -> Unit) {
    val s by player.state.collectAsStateWithLifecycle()
    val song = s.current ?: run { LaunchedEffect(Unit) { onClose() }; return }
    val repo = TumbaoApp.repo
    val favs by repo.library.favorites.collectAsStateWithLifecycle()
    val downloads by repo.library.downloads.collectAsStateWithLifecycle()
    val isFav = favs.any { it.id == song.id }
    val bgMode by repo.library.settings.playerBackground.collectAsStateWithLifecycle()
    val artColor = rememberArtColor(song.artwork)
    val bg = when (bgMode) {
        com.osbin.tumbao.data.PlayerBackground.Art -> artColor
        com.osbin.tumbao.data.PlayerBackground.Blur -> lerp(artColor, Black, 0.55f)
        com.osbin.tumbao.data.PlayerBackground.Plain -> Color(0xFF0A0A0B)
        com.osbin.tumbao.data.PlayerBackground.Video -> Color(0xFF050505)
    }
    var pagerOpen by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var tool by remember { mutableStateOf<String?>(null) }
    when (tool) {
        "timer" -> SleepTimerSheet { tool = null }
        "speed" -> SpeedSheet { tool = null }
        "eq" -> EqualizerSheet { tool = null }
        "out" -> AudioOutputSheet { tool = null }
        "tv" -> TvSheet { tool = null }
    }

    // Arrastrar hacia abajo para cerrar
    val scope = rememberCoroutineScope()
    val dragY = remember { Animatable(0f) }
    val closeDist = with(LocalDensity.current) { 160.dp.toPx() }

    Box(
        Modifier.fillMaxSize()
            .graphicsLayer { translationY = dragY.value }
            .background(bg)
            .clickableNoRipple { }
            .pointerInput(Unit) {
                detectVerticalDragGestures(
                    onDragEnd = {
                        scope.launch { if (dragY.value > closeDist) onClose() else dragY.animateTo(0f) }
                    },
                ) { _, dy -> scope.launch { dragY.snapTo((dragY.value + dy).coerceAtLeast(0f)) } }
            }
    ) {
        val videoBg = bgMode == com.osbin.tumbao.data.PlayerBackground.Video && !VideoMode.on
        if (videoBg) Box(Modifier.fillMaxSize()) {
            // Fondo de video (como Mochy): el videoclip mudo detrás de todo, oscurecido para que se lea
            VideoPane(player, song, Modifier.fillMaxSize(), fill = true, showStatus = false, priority = VideoSession.BACKGROUND)
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Black.copy(alpha = 0.35f), 0.5f to Black.copy(alpha = 0.45f), 1f to Black.copy(alpha = 0.85f))))
        }
        if (bgMode == com.osbin.tumbao.data.PlayerBackground.Blur && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            AsyncImage(song.artwork, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().blur(70.dp).alpha(0.55f))
        }
        // Carátula de borde a borde arriba (o el video), desvanecida hacia el color de fondo
        if (VideoMode.on) Box(Modifier.fillMaxWidth().statusBarsPadding().padding(top = 56.dp)) {
            VideoPane(player, song, Modifier.fillMaxWidth())
        } else if (!videoBg) Box(Modifier.fillMaxWidth().aspectRatio(0.92f)) {
            AsyncImage(song.artwork, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color.Transparent, 0.55f to Color.Transparent, 1f to bg)))
            Box(Modifier.fillMaxWidth().height(120.dp).background(Brush.verticalGradient(listOf(Black.copy(alpha = 0.35f), Color.Transparent))))
        }

        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                CircleIcon(Icons.Rounded.KeyboardArrowDown, "Cerrar", size = 36.dp, bg = Black.copy(alpha = 0.3f), onClick = onClose)
                Spacer(Modifier.weight(1f))
                SongVideoSwitch()
                Spacer(Modifier.weight(1f))
                CircleIcon(Icons.Rounded.MoreHoriz, "Más", size = 36.dp, bg = Black.copy(alpha = 0.3f)) { menu = true }
            }
            Spacer(Modifier.weight(1f))

            Column(Modifier.padding(horizontal = 28.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                song.title, style = MaterialTheme.typography.headlineSmall, maxLines = 1,
                                overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
                            )
                            s.codec?.let {
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    it, fontSize = 10.sp, color = White.copy(alpha = 0.85f),
                                    modifier = Modifier.border(1.dp, White.copy(alpha = 0.6f), RoundedCornerShape(6.dp)).padding(horizontal = 5.dp, vertical = 1.dp),
                                )
                            }
                        }
                        val nav = LocalNav.current
                        Text(song.artist, style = MaterialTheme.typography.bodyLarge, color = White.copy(alpha = 0.65f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.clickableNoRipple {
                                scope.launch {
                                    val id = repo.findArtistId(song.artist)
                                    onClose(); if (id != null) nav.push(Route.Artist(id)) else nav.search(song.artist)
                                }
                            })
                    }
                    Spacer(Modifier.width(10.dp))
                    val heart by animateColorAsState(if (isFav) Heart else White, label = "h")
                    CircleIcon(if (isFav) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, "Me gusta", bg = White.copy(alpha = 0.12f), tint = heart) {
                        repo.library.toggleFavorite(song)
                    }
                    Spacer(Modifier.width(10.dp))
                    CircleIcon(Icons.Rounded.KeyboardArrowUp, "Letra y cola", bg = White.copy(alpha = 0.12f)) { pagerOpen = true }
                }

                s.error?.let { err ->
                    Row(Modifier.padding(top = 14.dp).clip(RoundedCornerShape(14.dp)).background(Black.copy(alpha = 0.3f)).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(err, style = MaterialTheme.typography.bodySmall, color = White.copy(alpha = 0.85f), modifier = Modifier.weight(1f))
                        Spacer(Modifier.width(8.dp))
                        PillButton("Reintentar", bg = White.copy(alpha = 0.2f)) { player.retry() }
                    }
                }

                Spacer(Modifier.height(22.dp))
                SeekBar(s.positionMs, s.durationMs) { player.seekTo(it) }
            }

            Row(
                Modifier.fillMaxWidth().padding(vertical = 26.dp),
                horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(72.dp).clickableNoRipple { player.previous() }, Alignment.Center) {
                    Icon(Icons.Rounded.FastRewind, "Anterior", Modifier.size(56.dp), tint = White)
                }
                Box(Modifier.size(86.dp).clickableNoRipple { player.togglePlay() }, Alignment.Center) {
                    if (s.isBuffering) CircularProgressIndicator(Modifier.size(44.dp), color = White, strokeWidth = 3.dp)
                    else Icon(if (s.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, "Reproducir", Modifier.size(76.dp), tint = White)
                }
                Box(Modifier.size(72.dp).clickableNoRipple { player.next() }, Alignment.Center) {
                    Icon(Icons.Rounded.FastForward, "Siguiente", Modifier.size(56.dp), tint = White)
                }
            }

            if (s.isBuffering) LoadingHint(player, song.id)
            PlayerTools(song, onTool = { tool = it })

            // Pestaña inferior tipo Mochy: abre letra / cola
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 28.dp)
                    .clip(RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp))
                    .background(White.copy(alpha = 0.07f)).clickable { pagerOpen = true }
                    .padding(vertical = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                PagerDots(0, 2)
                Text("Letra  ·  Cola", style = MaterialTheme.typography.labelMedium, color = White.copy(alpha = 0.5f), modifier = Modifier.padding(top = 6.dp))
            }
        }

        if (pagerOpen) LyricsQueuePager(player, bg) { pagerOpen = false }
    }

    if (menu) SongSheet(song, player, downloads.any { it.id == song.id }, onDismiss = { menu = false })
}

@Composable
private fun SeekBar(positionMs: Long, durationMs: Long, onSeek: (Long) -> Unit) {
    var dragging by remember { mutableStateOf<Float?>(null) }
    val dur = durationMs.coerceAtLeast(1)
    val frac = dragging ?: (positionMs.toFloat() / dur).coerceIn(0f, 1f)
    val h by animateFloatAsState(if (dragging != null) 8f else 5f, label = "h")
    Box(
        Modifier.fillMaxWidth().height(24.dp)
            .pointerInput(dur) {
                detectTapGestures { o -> onSeek(((o.x / size.width).coerceIn(0f, 1f) * dur).toLong()) }
            }
            .pointerInput(dur) {
                detectHorizontalDragGestures(
                    onDragStart = { o -> dragging = (o.x / size.width).coerceIn(0f, 1f) },
                    onDragEnd = { dragging?.let { onSeek((it * dur).toLong()) }; dragging = null },
                    onDragCancel = { dragging = null },
                ) { change, _ -> dragging = (change.position.x / size.width).coerceIn(0f, 1f) }
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(Modifier.fillMaxWidth().height(h.dp).clip(CircleShape).background(White.copy(alpha = 0.22f)))
        Box(Modifier.fillMaxWidth(frac).height(h.dp).clip(CircleShape).background(White))
    }
    Row(Modifier.fillMaxWidth()) {
        val pos = dragging?.let { (it * dur).toLong() } ?: positionMs
        Text(formatDuration(pos / 1000).ifEmpty { "0:00" }, style = MaterialTheme.typography.labelMedium, color = White.copy(alpha = 0.7f))
        Spacer(Modifier.weight(1f))
        Text(formatDuration(durationMs / 1000), style = MaterialTheme.typography.labelMedium, color = White.copy(alpha = 0.7f))
    }
}

@Composable
private fun PagerDots(current: Int, count: Int) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        repeat(count) { i ->
            Box(Modifier.size(if (i == current) 8.dp else 6.dp).clip(CircleShape).background(White.copy(alpha = if (i == current) 0.95f else 0.35f)))
        }
    }
}

// ======================= LETRA / COLA =======================

@Composable
private fun LyricsQueuePager(player: PlayerConnection, bg: Color, onClose: () -> Unit) {
    val s by player.state.collectAsStateWithLifecycle()
    val song = s.current ?: return
    val pager = rememberPagerState { 2 }
    val scope = rememberCoroutineScope()
    androidx.activity.compose.BackHandler { onClose() }

    var lyrics by remember(song.id) { mutableStateOf<Lyrics?>(null) }
    LaunchedEffect(song.id) {
        lyrics = null
        // Se espera a saber cuánto dura lo que suena para elegir la letra de ESA versión
        var waited = 0
        while (player.state.value.durationMs <= 0 && waited < 4000) { kotlinx.coroutines.delay(200); waited += 200 }
        val sec = (player.state.value.durationMs / 1000).toInt()
        lyrics = TumbaoApp.repo.lyrics(song, sec) ?: Lyrics(emptyList(), null)
    }
    var sharing by remember { mutableStateOf(false) }
    if (sharing) lyrics?.let { l -> LyricsShareSheet(song, l, bg) { sharing = false } }

    Box(Modifier.fillMaxSize().background(lerp(bg, Black, 0.15f)).clickableNoRipple { }) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            AsyncImage(song.artwork, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().blur(90.dp).alpha(0.35f))
        }
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            Box(Modifier.fillMaxWidth().padding(top = 8.dp).clickableNoRipple(onClose), Alignment.Center) {
                Box(Modifier.width(40.dp).height(5.dp).clip(CircleShape).background(White.copy(alpha = 0.45f)))
            }
            Row(Modifier.padding(horizontal = 24.dp, vertical = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                Artwork(song.artwork, Modifier.size(60.dp), corner = 10.dp)
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text(song.title, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(song.artist, style = MaterialTheme.typography.bodyMedium, color = White.copy(alpha = 0.65f), maxLines = 1)
                }
                Box(Modifier.size(44.dp).clickableNoRipple { player.togglePlay() }, Alignment.Center) {
                    Icon(if (s.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, null, Modifier.size(34.dp), tint = White)
                }
            }
            Row(Modifier.padding(horizontal = 24.dp), verticalAlignment = Alignment.CenterVertically) {
                listOf("Letra", "Cola").forEachIndexed { i, t ->
                    Text(
                        t, style = MaterialTheme.typography.titleSmall,
                        color = if (pager.currentPage == i) White else White.copy(alpha = 0.4f),
                        modifier = Modifier.padding(end = 18.dp).clickableNoRipple { scope.launch { pager.animateScrollToPage(i) } },
                    )
                }
                Spacer(Modifier.weight(1f))
                val hasLines = lyrics?.let { it.synced.isNotEmpty() || !it.plain.isNullOrBlank() } == true
                if (pager.currentPage == 0 && hasLines) {
                    Icon(Icons.Rounded.IosShare, "Compartir letra", tint = White.copy(alpha = 0.8f),
                        modifier = Modifier.size(22.dp).clickableNoRipple { sharing = true })
                    Spacer(Modifier.width(14.dp))
                }
                PagerDots(pager.currentPage, 2)
            }
            HorizontalPager(pager, Modifier.weight(1f)) { page ->
                if (page == 0) LyricsPage(song, lyrics, player) { player.seekTo(it) }
                else QueuePage(player)
            }
        }
    }
}

/** Texto de la línea activa con relleno palabra por palabra (karaoke). */
private fun karaokeText(line: com.osbin.tumbao.data.LyricLine, nextMs: Long, posMs: Long): androidx.compose.ui.text.AnnotatedString {
    val dim = White.copy(alpha = 0.38f)
    return androidx.compose.ui.text.buildAnnotatedString {
        if (line.words.isNotEmpty()) {
            // LRC mejorado: tiempos reales por palabra
            line.words.forEachIndexed { i, w ->
                val lit = posMs >= w.timeMs
                withStyle(androidx.compose.ui.text.SpanStyle(color = if (lit) White else dim)) { append(w.text) }
                if (i < line.words.lastIndex && !w.text.endsWith(" ") && !line.words[i + 1].text.startsWith(" ")) append(" ")
            }
        } else {
            // Sin tiempos por palabra: se reparte la duración de la línea según el largo de cada palabra
            val words = line.text.split(" ")
            val total = line.text.length.coerceAtLeast(1)
            val dur = (nextMs - line.timeMs).coerceIn(800, 12_000)
            val prog = ((posMs - line.timeMs).toFloat() / (dur * 0.92f)).coerceIn(0f, 1f) * total
            var acc = 0
            words.forEachIndexed { i, w ->
                val lit = acc + w.length * 0.5f <= prog
                withStyle(androidx.compose.ui.text.SpanStyle(color = if (lit) White else dim)) { append(w) }
                if (i < words.lastIndex) append(" ")
                acc += w.length + 1
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LyricsPage(song: com.osbin.tumbao.data.Song, lyrics: Lyrics?, player: PlayerConnection, onSeek: (Long) -> Unit) {
    val settings = TumbaoApp.repo.library.settings
    // Ajuste manual por canción (+ = la letra sale antes)
    val offsets = remember { TumbaoApp.instance.getSharedPreferences("lyrics_offset", android.content.Context.MODE_PRIVATE) }
    var offset by remember(song.id) { mutableLongStateOf(offsets.getLong(song.id, 0L)) }
    fun setOffset(v: Long) { offset = v; offsets.edit().putLong(song.id, v).apply() }
    // Posición interpolada cada cuadro (el reproductor sólo avisa cada medio segundo)
    val st by player.state.collectAsStateWithLifecycle()
    var positionMs by remember { mutableLongStateOf(0L) }
    LaunchedEffect(st, lyrics) {
        val speed = settings.speed.value
        while (true) {
            positionMs = st.positionMs + (if (st.isPlaying) ((System.currentTimeMillis() - st.stamp) * speed).toLong() else 0L) + offset + (lyrics?.autoOffsetMs ?: 0L)
            androidx.compose.runtime.withFrameMillis { }
            if (!st.isPlaying) break
        }
    }
    val lyricsSize by settings.lyricsSize.collectAsStateWithLifecycle()
    val translateOn by settings.lyricsTranslate.collectAsStateWithLifecycle()
    val target by settings.lyricsLang.collectAsStateWithLifecycle()
    val romanOn by settings.lyricsRomanize.collectAsStateWithLifecycle()
    val karaoke by settings.lyricsKaraoke.collectAsStateWithLifecycle()
    val glow by settings.lyricsGlow.collectAsStateWithLifecycle()
    val plainLines = remember(lyrics) { lyrics?.plain?.lines().orEmpty() }
    val sourceLines = remember(lyrics) { lyrics?.synced?.takeIf { it.isNotEmpty() }?.map { it.text } ?: plainLines }
    var extras by remember(song.id, target) { mutableStateOf<com.osbin.tumbao.data.LyricsExtras?>(null) }
    var langSheet by remember { mutableStateOf(false) }
    // Se pide una vez por canción: así sabemos el idioma y podemos ofrecer traducir con un toque
    LaunchedEffect(song.id, target, sourceLines) {
        extras = if (sourceLines.isNotEmpty()) TumbaoApp.repo.lyricsExtras(song.id, sourceLines, target) else null
    }
    val canTranslate = extras?.translation != null
    val showTr = translateOn && canTranslate
    val showRoman = romanOn && extras?.romanized != null

    if (langSheet) ModalBottomSheet(onDismissRequest = { langSheet = false }, containerColor = T.card, dragHandle = { BottomSheetDefaults.DragHandle(color = T.card2) }) {
        Text("Traducción de letras", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 22.dp))
        Text(extras?.lang?.let { "Esta canción está en: ${com.osbin.tumbao.data.LYRICS_LANGS[it] ?: it}" } ?: "", color = T.muted,
            style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 22.dp))
        Text("Traducir al:", style = MaterialTheme.typography.labelLarge, color = T.muted, modifier = Modifier.padding(start = 22.dp, top = 14.dp))
        androidx.compose.foundation.lazy.LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            lazyItems(com.osbin.tumbao.data.LYRICS_LANGS.entries.toList()) { (code, name) ->
                FilterChip(selected = target == code, onClick = { settings.setLyricsLang(code); settings.setLyricsTranslate(true) }, label = { Text(name) },
                    border = null, shape = RoundedCornerShape(50), colors = FilterChipDefaults.filterChipColors(containerColor = T.card2, labelColor = T.text,
                        selectedContainerColor = T.accent, selectedLabelColor = T.onAccent))
            }
        }
        listOf(Triple("Mostrar traducción", translateOn) { v: Boolean -> settings.setLyricsTranslate(v) },
            Triple("Pronunciación (coreano, japonés, ruso…)", romanOn) { v: Boolean -> settings.setLyricsRomanize(v) },
            Triple("Karaoke palabra por palabra", karaoke) { v: Boolean -> settings.setLyricsKaraoke(v) }).forEach { (t, v, f) ->
            Row(Modifier.fillMaxWidth().clickable { f(!v) }.padding(horizontal = 22.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(t, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                Switch(v, f, colors = SwitchDefaults.colors(checkedTrackColor = T.accent, checkedThumbColor = T.onAccent))
            }
        }
        if (lyrics?.synced?.isNotEmpty() == true) {
            Text("Sincronía de la letra", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 22.dp, top = 10.dp))
            Text(if (offset == 0L) "Sin ajuste" else "${if (offset > 0) "Adelantada" else "Atrasada"} ${"%.1f".format(kotlin.math.abs(offset) / 1000f)} s",
                style = MaterialTheme.typography.bodySmall, color = T.muted, modifier = Modifier.padding(start = 22.dp))
            Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PillButton("−0.5 s") { setOffset(offset - 500) }
                PillButton("Reiniciar") { setOffset(0) }
                PillButton("+0.5 s") { setOffset(offset + 500) }
            }
        }
        Spacer(Modifier.height(28.dp))
    }

    @Composable
    fun Extra(i: Int, active: Boolean = true) {
        if (showRoman) extras?.romanized?.getOrNull(i)?.takeIf { it.isNotBlank() && it != sourceLines.getOrNull(i) }?.let {
            Text(it, fontFamily = Inter, fontSize = (lyricsSize * 0.5f).sp, lineHeight = (lyricsSize * 0.66f).sp, fontStyle = androidx.compose.ui.text.font.FontStyle.Italic,
                color = White.copy(alpha = if (active) 0.7f else 0.4f))
        }
        if (showTr) extras?.translation?.getOrNull(i)?.takeIf { it.isNotBlank() && it != sourceLines.getOrNull(i) }?.let {
            Text(it, fontFamily = Inter, fontSize = (lyricsSize * 0.55f).sp, lineHeight = (lyricsSize * 0.72f).sp,
                color = White.copy(alpha = if (active) 0.75f else 0.4f), fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
        }
    }
    @Composable
    fun TranslatePill() {
        if (lyrics?.alignedToVideo == true)
            Text("Letra acomodada al videoclip ✓", color = White.copy(alpha = 0.55f), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
        else if (lyrics?.mismatch == true && lyrics.synced.isNotEmpty())
            Text("Esta letra es de otra versión y puede ir desfasada. Ajústala con ⚙.", color = White.copy(alpha = 0.6f),
                style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
        Row(Modifier.padding(top = 8.dp, bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (canTranslate) Row(Modifier.clip(CircleShape).background(if (translateOn) White else White.copy(alpha = 0.15f))
                .clickable { settings.setLyricsTranslate(!translateOn) }.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Translate, null, Modifier.size(16.dp), tint = if (translateOn) Black else White)
                Spacer(Modifier.width(6.dp))
                Text(if (translateOn) "Ver original" else "Traducir al ${(com.osbin.tumbao.data.LYRICS_LANGS[target] ?: target).lowercase()}",
                    color = if (translateOn) Black else White, style = MaterialTheme.typography.labelLarge)
            }
            Box(Modifier.clip(CircleShape).background(White.copy(alpha = 0.15f)).clickable { langSheet = true }.padding(8.dp)) {
                Icon(Icons.Rounded.Tune, "Opciones de letra", Modifier.size(16.dp), tint = White)
            }
        }
    }
    Box(Modifier.fillMaxSize().padding(horizontal = 24.dp), Alignment.Center) {
        when {
            lyrics == null -> CircularProgressIndicator(color = White)
            lyrics.synced.isNotEmpty() -> {
                val lines = lyrics.synced
                val active = lines.indexOfLast { it.timeMs <= positionMs + 150 }
                val state = rememberLazyListState()
                LaunchedEffect(active) { if (active >= 0) state.animateScrollToItem((active).coerceAtLeast(0)) }
                LazyColumn(state = state, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 8.dp, bottom = 300.dp)) {
                    item { TranslatePill() }
                    itemsIndexed(lines) { i, l ->
                        val isActive = i == active
                        val a by animateFloatAsState(if (isActive) 1f else 0.32f, label = "a")
                        val b by animateFloatAsState(if (isActive) 0f else 2.5f, label = "b")
                        Column(Modifier.fillMaxWidth().alpha(a).blur(b.dp).clickableNoRipple { onSeek(l.timeMs) }.padding(vertical = 10.dp)) {
                            val style = androidx.compose.ui.text.TextStyle(fontFamily = Inter, fontSize = lyricsSize.sp, lineHeight = (lyricsSize * 1.23f).sp,
                                fontWeight = androidx.compose.ui.text.font.FontWeight.ExtraBold, letterSpacing = (-0.8).sp, color = White,
                                // brillo suave en la línea que suena (como Mochy)
                                shadow = if (isActive && glow) androidx.compose.ui.graphics.Shadow(White.copy(alpha = 0.55f), blurRadius = 28f) else null)
                            if (isActive && karaoke && l.text.isNotBlank())
                                Text(karaokeText(l, lines.getOrNull(i + 1)?.timeMs ?: (l.timeMs + 5000), positionMs), style = style)
                            else Text(l.text.ifBlank { "♪" }, style = style)
                            Extra(i, isActive)
                        }
                    }
                    lyrics.source?.let { src -> item { Text("Letra: $src", color = White.copy(alpha = 0.45f), style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(top = 24.dp)) } }
                }
            }
            !lyrics.plain.isNullOrBlank() -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 8.dp)) {
                item { TranslatePill() }
                itemsIndexed(plainLines) { i, line ->
                    Column(Modifier.padding(vertical = 3.dp)) {
                        Text(line.ifBlank { " " }, fontFamily = Inter, fontSize = 20.sp, lineHeight = 28.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                        Extra(i)
                    }
                }
                item { Text("Sin tiempos sincronizados · Letra: ${lyrics.source ?: "—"}", color = White.copy(alpha = 0.45f), style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(top = 24.dp)) }
            }
            else -> Text("No encontré la letra de esta canción.", color = White.copy(alpha = 0.6f))
        }
    }
}

@Composable
private fun QueuePage(player: PlayerConnection) {
    val s by player.state.collectAsStateWithLifecycle()
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = s.index.coerceAtLeast(0))
    Column {
        Row(Modifier.padding(start = 24.dp, end = 16.dp, top = 12.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("${s.queue.size} canciones", style = MaterialTheme.typography.bodySmall, color = White.copy(alpha = 0.6f), modifier = Modifier.weight(1f))
            CircleIcon(Icons.Rounded.Shuffle, "Aleatorio", size = 36.dp, bg = if (s.shuffle) White else White.copy(alpha = 0.12f), tint = if (s.shuffle) Black else White) { player.toggleShuffle() }
            Spacer(Modifier.width(8.dp))
            CircleIcon(
                if (s.repeatMode == Player.REPEAT_MODE_ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat, "Repetir", size = 36.dp,
                bg = if (s.repeatMode != Player.REPEAT_MODE_OFF) White else White.copy(alpha = 0.12f),
                tint = if (s.repeatMode != Player.REPEAT_MODE_OFF) Black else White,
            ) { player.cycleRepeat() }
        }
        LazyColumn(state = listState) {
            itemsIndexed(s.queue) { i, song ->
                SongRow(song, player, isCurrent = i == s.index, onClick = { player.skipTo(i) }) { close ->
                    if (i > 0) SheetAction(Icons.Rounded.ArrowUpward, "Subir en la cola") { player.move(i, i - 1); close() }
                    if (i != s.index) SheetAction(Icons.Rounded.RemoveCircleOutline, "Quitar de la cola") { player.removeAt(i); close() }
                }
            }
        }
    }
}

/** Fila de herramientas del reproductor: temporizador, velocidad, ecualizador, compartir. */
@Composable
private fun PlayerTools(song: com.osbin.tumbao.data.Song, onTool: (String) -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val timer by com.osbin.tumbao.playback.SleepTimer.endsAt.collectAsStateWithLifecycle()
    val endSong by com.osbin.tumbao.playback.SleepTimer.endOfSong.collectAsStateWithLifecycle()
    val settings = TumbaoApp.repo.library.settings
    val speed by settings.speed.collectAsStateWithLifecycle()
    val pitch by settings.pitch.collectAsStateWithLifecycle()
    val eq by settings.eqEnabled.collectAsStateWithLifecycle()
    val skipped by com.osbin.tumbao.playback.SponsorBlock.skipped.collectAsStateWithLifecycle()
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(timer, skipped) { while (true) { now = System.currentTimeMillis(); kotlinx.coroutines.delay(1000) } }
    @Composable
    fun Tool(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, on: Boolean, onClick: () -> Unit) {
        Column(Modifier.clip(RoundedCornerShape(14.dp)).clickable(onClick = onClick).padding(horizontal = 4.dp, vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(icon, label, Modifier.size(22.dp), tint = if (on) White else White.copy(alpha = 0.55f))
            Text(label, fontSize = 10.sp, color = if (on) White else White.copy(alpha = 0.55f), maxLines = 1)
        }
    }
    Column(Modifier.fillMaxWidth().padding(bottom = 14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        if (now - skipped < 4000) Text("Saltando parte sin música ⏭", fontSize = 12.sp, color = White.copy(alpha = 0.8f), modifier = Modifier.padding(bottom = 6.dp))
        Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
            val left = timer?.let { ((it - now) / 60_000).coerceAtLeast(0) + 1 }
            Tool(Icons.Rounded.Bedtime, when { left != null -> "$left min"; endSong -> "Al final"; else -> "Dormir" }, left != null || endSong) { onTool("timer") }
            Tool(Icons.Rounded.Speed, if (speed == 1f && pitch == 1f) "Velocidad" else "${"%.2f".format(speed)}×", speed != 1f || pitch != 1f) { onTool("speed") }
            Tool(Icons.Rounded.GraphicEq, "Ecualizador", eq) { onTool("eq") }
            val outMode by com.osbin.tumbao.playback.AudioOutput.mode.collectAsStateWithLifecycle()
            Tool(Icons.Rounded.SpeakerGroup, if (outMode == com.osbin.tumbao.playback.AudioOutput.Mode.Auto) "Dispositivo" else com.osbin.tumbao.playback.AudioOutput.label().take(12),
                outMode != com.osbin.tumbao.playback.AudioOutput.Mode.Auto) { onTool("out") }
            val tvUrl by com.osbin.tumbao.tv.TvCast.url.collectAsStateWithLifecycle()
            val cast by com.osbin.tumbao.cast.Transmitir.state.collectAsStateWithLifecycle()
            val castOn = cast is com.osbin.tumbao.cast.Transmitir.State.Connected
            Tool(if (castOn) Icons.Rounded.CastConnected else Icons.Rounded.Cast,
                (cast as? com.osbin.tumbao.cast.Transmitir.State.Connected)?.name?.take(11) ?: if (tvUrl != null) "En la TV" else "Transmitir",
                castOn || tvUrl != null) { onTool("tv") }
            Tool(Icons.Rounded.Share, "Compartir", false) { shareSong(ctx, song) }
        }
    }
}

/** Bajo los controles, mientras carga: qué se está haciendo y, si tarda, un botón para reintentar. */
@Composable
private fun LoadingHint(player: com.osbin.tumbao.playback.PlayerConnection, songId: String) {
    val b by com.osbin.tumbao.TumbaoApp.repo.busqueda.collectAsStateWithLifecycle()
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(songId) { while (true) { now = System.currentTimeMillis(); kotlinx.coroutines.delay(1000) } }
    val mine = b?.takeIf { it.id == songId }
    val secs = mine?.let { ((now - it.desde) / 1000).toInt() } ?: 0
    Column(Modifier.fillMaxWidth().padding(bottom = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            (mine?.paso ?: "Cargando…") + if (secs >= 3) " ${secs} s" else "",
            style = MaterialTheme.typography.bodySmall, color = White.copy(alpha = 0.65f))
        if (secs >= 15) Text("Reintentar", color = White, style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.padding(top = 6.dp).clip(CircleShape).background(White.copy(alpha = 0.14f))
                .clickable { player.retry() }.padding(horizontal = 16.dp, vertical = 6.dp))
    }
}
