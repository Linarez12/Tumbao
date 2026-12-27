package com.osbin.tumbao.cast

import com.osbin.tumbao.data.ResolvedAudio
import com.osbin.tumbao.pachanga.NowPlaying
import com.osbin.tumbao.tv.TvServer
import kotlin.math.abs

/**
 * Un paso de la sincronización teléfono → TV (se llama cada ~600 ms). Separado para poder probarlo sin TV.
 * - Canción nueva en el teléfono → se manda a la TV, empezando donde va el teléfono.
 * - Pausa / sigue → igual en la TV.
 * - El usuario adelanta en el teléfono → la TV también; si se desfasan más de 3.5 s → se corrige.
 * - El teléfono se calla SÓLO cuando la TV ya está sonando esa canción (o la estaba sonando y carga la siguiente).
 * - Si una canción no se puede mandar, suena en el teléfono y se sigue con la próxima.
 */
class CastSync(
    private val s: CastSink,
    private val kind: CastDevice.Kind,
    private val base: String,
    private val phone: suspend () -> NowPlaying?,
    private val audio: suspend (String) -> ResolvedAudio?,
    private val phoneVolume: (Float) -> Unit,
    private val notice: (String) -> Unit = {},
) {
    var loaded: String? = null; private set
    var failed: String? = null; private set
    /** El teléfono está callado porque suena en la TV. */
    var muted = false; private set

    private var lastCmd = 0L
    private var lastSeek = 0L
    private var lastTvPlaying = 0L
    private var pendingSeek = false
    private var prev: NowPlaying? = null
    private var prevAt = 0L

    private fun setMuted(m: Boolean) { if (m != muted || !m) phoneVolume(if (m) 0f else 1f); muted = m }

    /** Devuelve false si se perdió la TV. */
    suspend fun step(now: Long): Boolean {
        if (s.lost) { setMuted(false); return false }
        val p = phone() ?: return true

        if (p.song.id != loaded && p.song.id != failed) {
            val a = audio(p.song.id)
            if (a == null) {
                failed = p.song.id; notice("\"${p.song.title}\" no se pudo mandar a la TV: suena en el teléfono")
                setMuted(false); if (loaded != null) runCatching { s.pause() }; return true
            }
            val start = (p.positionMs + if (p.playing) 1200 else 0).coerceAtLeast(0)
            val item = CastItem(p.song.id, "$base/cast/audio/${p.song.id}.m4a", a.mime.ifBlank { "audio/mp4" },
                p.song.title, p.song.artist, TvServer.bigArtwork(p.song), p.durationMs, start)
            if (runCatching { s.load(item) }.isFailure) {
                failed = p.song.id; notice("La TV no aceptó \"${p.song.title}\": suena en el teléfono"); setMuted(false); return true
            }
            loaded = p.song.id; failed = null; lastCmd = now; lastSeek = now
            pendingSeek = kind == CastDevice.Kind.Dlna && start > 3000    // DLNA no siempre deja empezar a la mitad
            if (!p.playing) runCatching { s.pause() }
            prev = p; prevAt = now
            return true
        }
        if (p.song.id == failed) { setMuted(false); prev = p; prevAt = now; return true }

        val st = runCatching { s.status() }.getOrNull()
        val tvPlaysThis = st != null && st.songId == loaded && st.playing
        if (tvPlaysThis) lastTvPlaying = now

        val expected = prev?.takeIf { it.song.id == p.song.id }?.let { it.positionMs + if (it.playing) now - prevAt else 0 }
        val jumped = expected != null && abs(p.positionMs - expected) > 2500
        if (st != null) {
            when {
                pendingSeek && tvPlaysThis -> { runCatching { s.seek(p.positionMs + 600) }; pendingSeek = false; lastSeek = now }
                jumped -> { runCatching { s.seek(p.positionMs + 400) }; lastSeek = now }
                tvPlaysThis && p.playing && abs(st.positionMs - p.positionMs) > 3500 && now - lastSeek > 8000 -> {
                    runCatching { s.seek(p.positionMs + 700) }; lastSeek = now
                }
            }
            if (now - lastCmd > 1500 && !st.buffering) {
                if (p.playing && !st.playing) { runCatching { s.play() }; lastCmd = now }
                else if (!p.playing && st.playing) { runCatching { s.pause() }; lastCmd = now }
            }
        }
        setMuted(tvPlaysThis || (now - lastTvPlaying < 6000 && st?.songId == loaded && lastTvPlaying > 0))
        prev = p; prevAt = now
        return true
    }
}
