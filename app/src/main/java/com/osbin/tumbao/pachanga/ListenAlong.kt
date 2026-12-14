package com.osbin.tumbao.pachanga

import com.osbin.tumbao.data.Song
import com.osbin.tumbao.playback.PlayerConnection
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.abs

/**
 * "Escuchar aquí también" (como la Jam de Spotify a distancia): el teléfono del invitado pone la misma canción
 * en el mismo segundo que el anfitrión y la va corrigiendo. El audio sale de YouTube en cada teléfono.
 */
object ListenAlong {
    private val _on = MutableStateFlow(false)
    val on: StateFlow<Boolean> = _on
    var player: PlayerConnection? = null
    private var lastSeekAt = 0L

    fun start(p: PlayerConnection) { player = p; _on.value = true }
    fun stop() { _on.value = false; player?.pause() }

    /**
     * Llega el estado del anfitrión. [hostPosMs] es su posición en [hostSampledAt] (reloj de este teléfono,
     * ya descontado el viaje por la red).
     */
    fun update(song: Song?, hostPosMs: Long, playing: Boolean, hostSampledAt: Long) {
        if (!_on.value) return
        val p = player ?: return
        val s = p.state.value
        val now = System.currentTimeMillis()
        val target = hostPosMs + if (playing) now - hostSampledAt else 0
        if (song == null) { p.pause(); return }
        if (s.current?.id != song.id) {
            // otra canción: se pone sola (sin radio), en el punto del anfitrión
            p.play(listOf(song))
            p.seekTo(target + 400)
            lastSeekAt = now
            if (!playing) p.pause()
            return
        }
        val mine = s.positionMs + if (s.isPlaying) now - s.stamp else 0
        // tras un salto se espera a que cargue antes de volver a corregir
        if (now - lastSeekAt > 3000 && abs(mine - target) > 1200) { p.seekTo(target + 300); lastSeekAt = now }
        if (playing && !s.isPlaying) p.resume() else if (!playing && s.isPlaying) p.pause()
    }
}
