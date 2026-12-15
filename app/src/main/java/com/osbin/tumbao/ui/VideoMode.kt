package com.osbin.tumbao.ui

import android.content.Context
import android.os.SystemClock
import android.view.TextureView
import androidx.annotation.OptIn
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import com.osbin.tumbao.TumbaoApp
import com.osbin.tumbao.data.Song
import com.osbin.tumbao.playback.PlayerConnection
import kotlinx.coroutines.*
import kotlin.math.abs

/** Modo video encendido/apagado (sobrevive a cerrar y abrir el reproductor). */
object VideoMode {
    var on by mutableStateOf(false)
}

/**
 * Un solo video mudo para toda la app, sincronizado con la canción. Lo pueden mostrar varias vistas
 * (reproductor grande y mini reproductor): la más nueva se queda con la imagen y, cuando se va,
 * la anterior la recupera. Así al minimizar el video sigue en pequeño sin volver a cargar (como Spotify).
 */
@OptIn(UnstableApi::class)
object VideoSession {
    var ready by mutableStateOf(false); private set
    var loading by mutableStateOf(false); private set
    var error by mutableStateOf<String?>(null); private set
    var ratio by mutableFloatStateOf(16f / 9f); private set
    /** Canción cuyo video está cargado. */
    var songId by mutableStateOf<String?>(null); private set

    private var exo: ExoPlayer? = null
    /** Pantallitas donde se puede dibujar el video; sólo una a la vez (la de más prioridad). */
    private class Slot(val view: TextureView, val priority: Int)
    private val views = ArrayList<Slot>()
    private var shown: TextureView? = null

    /** Prioridad: reproductor grande > fondo de video > mini reproductor. */
    const val BIG = 2; const val BACKGROUND = 1; const val MINI = 0

    private fun pickSurface() {
        val p = exo ?: return
        // la de más prioridad; si empatan, la más nueva
        val best = views.withIndex().maxWithOrNull(compareBy({ it.value.priority }, { it.index }))?.value?.view
        if (best === shown) return
        shown?.let { p.clearVideoTextureView(it) }
        shown = best
        best?.let { p.setVideoTextureView(it) }
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var loadJob: Job? = null
    private var syncJob: Job? = null
    private var releaseJob: Job? = null

    // Ajustes de sincronía (mismas ideas que Mochy): saltar si va muy lejos, alcanzar con ±4 % si va cerca
    private const val JUMP_MS = 1200L
    private const val IN_STEP_MS = 60L
    private var seekLatencyMs = 400L
    private var seekStartedAt = 0L

    private fun player(ctx: Context): ExoPlayer = exo ?: ExoPlayer.Builder(ctx.applicationContext)
        .setLoadControl(DefaultLoadControl.Builder().setBufferDurationsMs(4_000, 20_000, 700, 1_500).build())
        .build().apply {
            volume = 0f
            addListener(object : Player.Listener {
                override fun onVideoSizeChanged(v: VideoSize) { if (v.width > 0 && v.height > 0) ratio = v.width * v.pixelWidthHeightRatio / v.height }
                override fun onRenderedFirstFrame() { ready = true; loading = false }
                override fun onPlaybackStateChanged(state: Int) {
                    if (state == Player.STATE_READY && seekStartedAt > 0) {
                        // aprender cuánto tarda un salto en esta conexión para apuntar más adelante la próxima vez
                        seekLatencyMs = ((seekLatencyMs * 2 + (SystemClock.elapsedRealtime() - seekStartedAt)) / 3).coerceIn(150, 2500)
                        seekStartedAt = 0
                    }
                }
                override fun onPlayerError(e: androidx.media3.common.PlaybackException) { retry() }
            })
            exo = this
            shown = null
        }

    fun attach(ctx: Context, view: TextureView, priority: Int) {
        releaseJob?.cancel()
        views.removeAll { it.view === view }; views += Slot(view, priority)
        player(ctx)
        pickSurface()
    }

    fun detach(view: TextureView) {
        views.removeAll { it.view === view }
        if (shown === view) { exo?.clearVideoTextureView(view); shown = null }
        pickSurface()
        if (views.isEmpty()) releaseJob = scope.launch { delay(30_000); release() }
    }

    /** Asegura que el video de [song] esté cargado y siguiendo al audio. */
    fun follow(ctx: Context, player: PlayerConnection, song: Song) {
        val p = player(ctx)
        conn = player
        if (songId != song.id) {
            songId = song.id; ready = false; error = null; loading = true; retried = false
            loadJob?.cancel()
            loadJob = scope.launch {
                val repo = TumbaoApp.repo
                map = null; videoId = null
                runCatching { repo.resolveVideo(song) }
                    .onSuccess { (vid, v) ->
                        // El audio SIEMPRE es la canción; el video sólo se acomoda encima (como Mochy)
                        videoId = vid
                        load(p, v)
                        if (vid != song.id) timelineJob = scope.launch { map = com.osbin.tumbao.sync.VideoTimeline.build(song, vid) }
                        prefetchNext(player)
                    }
                    .onFailure { error = it.message ?: "Este tema no tiene video"; loading = false }
            }
        }
        if (syncJob?.isActive != true) syncJob = scope.launch { sync(player) }
    }

    /** Dónde va cada momento de la canción en el video (intro, escenas, cortes); null = mismo tiempo. */
    var map by mutableStateOf<com.osbin.tumbao.sync.SongVideoMap?>(null); private set
    private var videoId: String? = null
    private var timelineJob: Job? = null
    private var retried = false
    private var conn: PlayerConnection? = null

    private fun load(p: ExoPlayer, v: com.osbin.tumbao.data.ResolvedAudio) {
        val http = OkHttpDataSource.Factory(TumbaoApp.repo.http).setDefaultRequestProperties(v.headers)
        p.setMediaSource(ProgressiveMediaSource.Factory(com.osbin.tumbao.playback.ChunkedDataSource.Factory(http))
            .createMediaSource(MediaItem.fromUri(v.url)))
        p.prepare()
    }

    /** Si el enlace falló (vencido o bloqueado), se pide uno nuevo por yt-dlp una vez. */
    private fun retry() {
        val p = exo ?: return
        val id = songId ?: return
        if (retried) { error = "No se pudo cargar el video"; loading = false; return }
        retried = true; error = null; loading = true
        loadJob?.cancel()
        loadJob = scope.launch {
            runCatching { TumbaoApp.repo.resolveVideo(com.osbin.tumbao.data.Song(videoId ?: id, "", "", ""), fresh = true) }
                .onSuccess { (_, v) -> load(p, v) }
                .onFailure { error = "No se pudo cargar el video"; loading = false }
        }
    }

    /**
     * Mientras suena una, se prepara el video de la siguiente: su videoclip, su enlace y su sincronía.
     */
    private fun prefetchNext(player: PlayerConnection) {
        val s = player.state.value
        val nextIdx = s.index + 1
        val next = s.queue.getOrNull(nextIdx) ?: return
        scope.launch {
            runCatching {
                val (vid, _) = TumbaoApp.repo.resolveVideo(next)
                // también se deja listo el mapa de sincronía
                if (vid != next.id) com.osbin.tumbao.sync.VideoTimeline.build(next, vid)
            }
        }
    }

    private suspend fun sync(player: PlayerConnection) {
        while (true) {
            val p = exo ?: return
            val s = player.state.value
            if (s.current?.id == songId && p.playbackState != Player.STATE_IDLE) {
                val speed = TumbaoApp.repo.library.settings.speed.value
                val songMs = s.positionMs + if (s.isPlaying) ((System.currentTimeMillis() - s.stamp) * speed).toLong() else 0
                val target = map?.videoMsAt(songMs) ?: songMs
                val dur = p.duration
                if (target < 0 || (dur > 0 && target > dur - 300)) {
                    // esa parte de la canción no está en el video: se queda quieto en el cuadro más cercano
                    p.playWhenReady = false; delay(250); continue
                }
                val diff = p.currentPosition - target
                val seeking = seekStartedAt > 0 && SystemClock.elapsedRealtime() - seekStartedAt < 3000
                when {
                    seeking -> {}
                    abs(diff) > JUMP_MS || !s.isPlaying && abs(diff) > 250 -> {
                        // apunta adelante lo que tarda en cargar, para llegar ya alineado
                        seekStartedAt = SystemClock.elapsedRealtime()
                        p.seekTo((target + if (s.isPlaying) (seekLatencyMs * speed).toLong() else 0).coerceAtLeast(0))
                        p.playbackParameters = PlaybackParameters(speed)
                    }
                    abs(diff) > IN_STEP_MS -> p.playbackParameters = PlaybackParameters(speed * if (diff > 0) 0.96f else 1.04f)
                    else -> p.playbackParameters = PlaybackParameters(speed)
                }
                p.playWhenReady = s.isPlaying
            } else exo?.playWhenReady = false
            delay(200)
        }
    }

    fun release() {
        loadJob?.cancel(); syncJob?.cancel(); timelineJob?.cancel(); map = null
        exo?.release(); exo = null; shown = null
        songId = null; ready = false; loading = false; error = null
    }
}

/** Muestra el video compartido; [fill] recorta para llenar (para el mini reproductor). */
@Composable
fun VideoPane(player: PlayerConnection, song: Song, modifier: Modifier = Modifier, fill: Boolean = false, showStatus: Boolean = true, priority: Int = VideoSession.BIG) {
    val ctx = LocalContext.current
    LaunchedEffect(song.id) { VideoSession.follow(ctx, player, song) }
    val a by animateFloatAsState(if (VideoSession.ready) 1f else 0f, label = "video")
    Box(modifier.background(if (VideoSession.ready || !fill) Color.Black else Color.Transparent), Alignment.Center) {
        var view by remember { mutableStateOf<TextureView?>(null) }
        DisposableEffect(Unit) { onDispose { view?.let { VideoSession.detach(it) } } }
        // si el reproductor de video se volvió a crear, se le devuelve esta pantallita
        LaunchedEffect(VideoSession.songId) { view?.let { VideoSession.attach(ctx, it, priority) } }

        val r = VideoSession.ratio.coerceIn(0.5f, 2.4f)
        if (fill) BoxWithConstraints(Modifier.fillMaxSize().clip(androidx.compose.ui.graphics.RectangleShape), contentAlignment = Alignment.Center) {
            // llenar recortando (como la portada): el lado corto se ajusta y lo demás se corta
            val w = maxOf(maxWidth, maxHeight * r); val h = w / r
            AndroidView(factory = { c -> TextureView(c).also { view = it; VideoSession.attach(c, it, priority) } },
                modifier = Modifier.requiredSize(w, maxOf(h, maxHeight)).alpha(a))
        } else AndroidView(factory = { c -> TextureView(c).also { view = it; VideoSession.attach(c, it, priority) } },
            modifier = Modifier.fillMaxWidth().aspectRatio(r).alpha(a))
        // Mientras carga se ve la portada (no una pantalla negra)
        if (!VideoSession.ready && !fill) Artwork(song.artwork, Modifier.matchParentSize(), corner = 0.dp)
        if (showStatus) {
            if (VideoSession.loading && VideoSession.error == null) CircularProgressIndicator(color = White, modifier = Modifier.size(32.dp))
            VideoSession.error?.let {
                Text(it, color = White, modifier = Modifier.clip(CircleShape).background(Black.copy(alpha = 0.6f)).padding(horizontal = 14.dp, vertical = 8.dp))
            }
        }
    }
}

/** Selector "Canción | Video" de arriba del reproductor. */
@Composable
fun SongVideoSwitch(modifier: Modifier = Modifier) {
    Row(modifier.clip(CircleShape).background(Black.copy(alpha = 0.3f)).padding(3.dp)) {
        listOf("Canción" to false, "Video" to true).forEach { (t, v) ->
            Text(t, color = if (VideoMode.on == v) Black else White, style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.clip(CircleShape).background(if (VideoMode.on == v) White else Color.Transparent)
                    .clickable { VideoMode.on = v; if (!v) VideoSession.release() }.padding(horizontal = 14.dp, vertical = 6.dp))
        }
    }
}
