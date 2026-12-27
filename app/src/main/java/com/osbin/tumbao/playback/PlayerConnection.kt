package com.osbin.tumbao.playback

import android.content.ComponentName
import android.content.Context
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.osbin.tumbao.data.Song
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class PlayerUiState(
    val current: Song? = null,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val queue: List<Song> = emptyList(),
    val index: Int = 0,
    val shuffle: Boolean = false,
    val repeatMode: Int = Player.REPEAT_MODE_OFF,
    val error: String? = null,
    val codec: String? = null,
    /** Cuándo se leyó la posición (para interpolar entre lecturas). */
    val stamp: Long = System.currentTimeMillis(),
)

/** Traduce los errores de NewPipe/ExoPlayer a algo entendible. */
fun friendlyError(raw: String?): String? {
    raw ?: return null
    val m = raw.lowercase()
    return when {
        "blocked" in m || "bot" in m || "sign in" in m ->
            if (com.osbin.tumbao.data.Sesion.activa.value) "YouTube bloqueó la reproducción. Prueba Reintentar o actualiza yt-dlp en Ajustes."
            else "YouTube bloqueó la reproducción sin cuenta. Inicia sesión en Ajustes → Cuenta de YouTube."
        "unavailable" in m || "not available" in m || "private" in m -> "Esta canción no está disponible."
        "age" in m -> "Esta canción tiene restricción de edad."
        "403" in m -> "YouTube rechazó el audio (403)."
        "unable to connect" in m || "unknownhost" in m || "timeout" in m || "network" in m -> "Sin conexión a internet."
        else -> raw.removePrefix("No se pudo obtener el audio: ")
    }
}

/** Conecta la UI con PlaybackService a través de un MediaController. */
class PlayerConnection(context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var controller: MediaController? = null
    val isConnected get() = controller != null
    private val _state = MutableStateFlow(PlayerUiState())
    val state: StateFlow<PlayerUiState> = _state

    init {
        val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        val future = MediaController.Builder(context, token).buildAsync()
        future.addListener({
            controller = future.get().also { c ->
                c.addListener(object : Player.Listener {
                    override fun onEvents(player: Player, events: Player.Events) = refresh()
                })
            }
            refresh()
        }, ContextCompat.getMainExecutor(context))

        scope.launch {
            while (isActive) {
                if (controller?.isPlaying == true) refresh()
                delay(500)
            }
        }
    }

    private fun refresh() {
        val c = controller ?: return
        val queue = (0 until c.mediaItemCount).map { c.getMediaItemAt(it).toSong() }
        _state.value = PlayerUiState(
            current = c.currentMediaItem?.toSong(),
            isPlaying = c.isPlaying,
            isBuffering = c.playbackState == Player.STATE_BUFFERING,
            positionMs = c.currentPosition.coerceAtLeast(0),
            durationMs = c.duration.takeIf { it > 0 } ?: ((c.currentMediaItem?.mediaMetadata?.durationMs) ?: 0),
            queue = queue,
            index = c.currentMediaItemIndex,
            shuffle = c.shuffleModeEnabled,
            repeatMode = c.repeatMode,
            error = c.playerError?.let { e ->
                friendlyError(generateSequence(e as Throwable) { it.cause }.mapNotNull { it.message }.lastOrNull() ?: e.errorCodeName)
            },
            codec = c.currentTracks.groups.firstOrNull { it.type == androidx.media3.common.C.TRACK_TYPE_AUDIO }
                ?.getTrackFormat(0)?.sampleMimeType?.let {
                    when {
                        "opus" in it -> "OPUS"
                        "mp4a" in it || "aac" in it -> "AAC"
                        "flac" in it -> "FLAC"
                        "mpeg" in it -> "MP3"
                        else -> null
                    }
                },
        )
    }

    /** Reproduce una lista empezando en [start]. */
    fun play(songs: List<Song>, start: Int = 0) {
        val c = controller ?: return
        c.setMediaItems(songs.map { it.toMediaItem() }, start, 0)
        c.prepare()
        c.play()
    }

    /** Reproduce una canción y deja que la radio llene la cola. */
    fun playRadio(song: Song) = play(listOf(song))

    fun playNext(song: Song) {
        val c = controller ?: return
        if (c.mediaItemCount == 0) return play(listOf(song))
        c.addMediaItem(c.currentMediaItemIndex + 1, song.toMediaItem())
    }

    fun enqueue(song: Song) {
        val c = controller ?: return
        if (c.mediaItemCount == 0) return play(listOf(song))
        c.addMediaItem(song.toMediaItem())
    }

    fun playShuffled(songs: List<Song>) = play(smartShuffle(songs))
    fun setSpeed(speed: Float, pitch: Float) = controller?.setPlaybackParameters(androidx.media3.common.PlaybackParameters(speed, pitch))

    /** Cambia la canción que suena por otra versión (p. ej. su video) en el mismo punto. */
    fun replaceCurrent(song: Song) {
        val c = controller ?: return
        val idx = c.currentMediaItemIndex; val pos = c.currentPosition; val playing = c.playWhenReady
        c.replaceMediaItem(idx, song.toMediaItem())
        c.seekTo(idx, pos); c.prepare(); c.playWhenReady = playing
    }

    /** Cambia una canción de la cola (sin tocar la que suena). */
    fun replaceAt(index: Int, song: Song) {
        val c = controller ?: return
        if (index in 0 until c.mediaItemCount && index != c.currentMediaItemIndex) c.replaceMediaItem(index, song.toMediaItem())
    }

    fun pause() { controller?.pause() }
    fun resume() { controller?.let { if (it.playbackState == Player.STATE_IDLE) it.prepare(); it.play() } }

    /** Vuelve a intentar cargar la canción actual desde donde iba (también si se quedó cargando). */
    fun retry() { controller?.let { c -> val pos = c.currentPosition; c.stop(); c.prepare(); if (pos > 0) c.seekTo(pos); c.play() } }

    fun togglePlay() = controller?.run {
        if (playerError != null || playbackState == Player.STATE_IDLE) { prepare(); play() } else if (isPlaying) pause() else play()
    }
    fun next() = controller?.seekToNext()
    fun previous() = controller?.seekToPrevious()
    fun seekTo(ms: Long) { controller?.seekTo(ms); refresh() }
    fun skipTo(index: Int) = controller?.run { seekToDefaultPosition(index); play() }
    fun removeAt(index: Int) = controller?.removeMediaItem(index)
    fun move(from: Int, to: Int) = controller?.moveMediaItem(from, to)
    fun toggleShuffle() = controller?.run { shuffleModeEnabled = !shuffleModeEnabled }
    fun cycleRepeat() = controller?.run {
        repeatMode = when (repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
    }

    fun release() {
        scope.cancel()
        controller?.release()
    }
}
