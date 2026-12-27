package com.osbin.tumbao

import com.osbin.tumbao.cast.CastDevice
import com.osbin.tumbao.cast.CastItem
import com.osbin.tumbao.cast.CastSink
import com.osbin.tumbao.cast.CastSync
import com.osbin.tumbao.cast.SinkStatus
import com.osbin.tumbao.data.ResolvedAudio
import com.osbin.tumbao.data.Song
import com.osbin.tumbao.pachanga.NowPlaying
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

/** Una TV de mentira que tarda en arrancar como una de verdad. */
class FakeSink(private val startDelayMs: Long = 1500) : CastSink {
    override val name = "TV de prueba"
    override var lost = false
    var item: CastItem? = null
    var pos = 0L; var playing = false; var loadAt = 0L
    var clock = 0L
    val cmds = mutableListOf<String>()
    var failLoad = false
    override suspend fun load(item: CastItem) { if (failLoad) error("no"); this.item = item; pos = item.startMs; playing = false; loadAt = clock; cmds += "load:${item.songId}@${item.startMs}" }
    override suspend fun play() { playing = true; cmds += "play" }
    override suspend fun pause() { playing = false; cmds += "pause" }
    override suspend fun seek(ms: Long) { pos = ms; cmds += "seek:$ms" }
    override suspend fun stop() { item = null; cmds += "stop" }
    override suspend fun status(): SinkStatus? {
        val it = item ?: return SinkStatus(null, 0, false, false, false)
        val started = clock - loadAt >= startDelayMs
        return SinkStatus(it.songId, pos, playing && started, !started, false)
    }
    fun advance(ms: Long) { clock += ms; if (playing && clock - loadAt >= startDelayMs) pos += ms }
}

class CastSyncTest {
    private val a = Song("aaaaaaaaaaa", "Uno", "Artista", "", 200)
    private val b = Song("bbbbbbbbbbb", "Dos", "Artista", "", 180)
    private var now = 0L
    private var phone: NowPlaying? = NowPlaying(a, 10_000, 200_000, true)
    private var volume = 1f
    private val notices = mutableListOf<String>()
    private val noAudio = mutableSetOf<String>()

    private fun sync(sink: FakeSink, kind: CastDevice.Kind = CastDevice.Kind.GoogleCast) = CastSync(sink, kind, "http://192.168.1.5:8642",
        phone = { phone }, audio = { id -> if (id in noAudio) null else ResolvedAudio("u", "audio/mp4", 128, Long.MAX_VALUE) },
        phoneVolume = { volume = it }, notice = { notices += it })

    /** Avanza el tiempo como el teléfono (y la TV) y da un paso. */
    private fun tick(c: CastSync, sink: FakeSink, ms: Long = 600) = runBlocking {
        now += ms; sink.advance(ms)
        phone = phone?.let { if (it.playing) it.copy(positionMs = it.positionMs + ms) else it }
        c.step(now)
    }

    @Test fun manda_la_cancion_y_el_telefono_se_calla_solo_cuando_la_tv_suena() {
        val sink = FakeSink(); val c = sync(sink)
        tick(c, sink)
        assertEquals("aaaaaaaaaaa", sink.item?.songId)
        assertTrue("Empieza donde va el teléfono (+ lo que tarda en cargar)", sink.item!!.startMs in 10_500..12_500)
        assertEquals("http://192.168.1.5:8642/cast/audio/aaaaaaaaaaa.m4a", sink.item!!.url)
        tick(c, sink); assertEquals("Mientras la TV carga, sigue sonando el teléfono", 1f, volume)
        repeat(4) { tick(c, sink) }
        assertTrue("La TV ya suena", sink.playing)
        assertEquals("Ahora sí se calla el teléfono", 0f, volume)
    }

    @Test fun pausa_sigue_y_adelantar() {
        val sink = FakeSink(); val c = sync(sink)
        repeat(6) { tick(c, sink) }
        phone = phone!!.copy(playing = false)
        repeat(4) { tick(c, sink) }
        assertFalse("Pausa en la TV", sink.playing)
        phone = phone!!.copy(playing = true)
        repeat(4) { tick(c, sink) }
        assertTrue("Sigue en la TV", sink.playing)
        phone = phone!!.copy(positionMs = 120_000)     // el usuario adelanta
        tick(c, sink)
        assertTrue("Adelanta la TV: ${sink.cmds}", sink.cmds.any { c -> c.startsWith("seek:") && c.removePrefix("seek:").toLong() in 120_000..122_000 })
        assertTrue(sink.pos in 120_000..122_000)
    }

    @Test fun cambio_de_cancion_sin_que_suene_el_telefono_en_medio() {
        val sink = FakeSink(); val c = sync(sink)
        repeat(6) { tick(c, sink) }
        assertEquals(0f, volume)
        phone = NowPlaying(b, 0, 180_000, true)       // siguiente canción
        tick(c, sink)
        assertEquals("bbbbbbbbbbb", sink.item?.songId)
        tick(c, sink)
        assertEquals("Mientras la TV carga la siguiente, el teléfono sigue callado", 0f, volume)
        repeat(4) { tick(c, sink) }
        assertEquals(0f, volume)
    }

    @Test fun si_la_tv_no_puede_suena_en_el_telefono() {
        val sink = FakeSink(); val c = sync(sink)
        repeat(6) { tick(c, sink) }
        noAudio += b.id
        phone = NowPlaying(b, 0, 180_000, true)
        tick(c, sink); tick(c, sink)
        assertEquals("Suena en el teléfono", 1f, volume)
        assertTrue(notices.single().contains("Dos"))
        assertTrue("La TV se pausa", sink.cmds.last() == "pause")
    }

    @Test fun dlna_adelanta_cuando_ya_suena() {
        val sink = FakeSink(); val c = sync(sink, CastDevice.Kind.Dlna)
        phone = NowPlaying(a, 60_000, 200_000, true)
        repeat(6) { tick(c, sink) }
        assertTrue("Lleva la TV a donde va el teléfono: ${sink.cmds}", sink.cmds.any { it.startsWith("seek:") })
        assertTrue(kotlin.math.abs(sink.pos - phone!!.positionMs) < 3500)
    }

    @Test fun se_desfasa_y_se_corrige() {
        val sink = FakeSink(); val c = sync(sink)
        repeat(6) { tick(c, sink) }
        sink.pos -= 6000                                  // la TV se atrasó (internet lento)
        repeat(16) { tick(c, sink) }
        assertTrue(kotlin.math.abs(sink.pos - phone!!.positionMs) < 3500)
    }

    @Test fun tv_perdida() {
        val sink = FakeSink(); val c = sync(sink)
        repeat(6) { tick(c, sink) }
        sink.lost = true
        assertFalse(tick(c, sink))
        assertEquals("Vuelve a sonar el teléfono", 1f, volume)
    }
}
