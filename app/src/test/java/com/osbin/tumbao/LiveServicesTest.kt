package com.osbin.tumbao

import com.osbin.tumbao.data.InnerTube
import com.osbin.tumbao.data.LyricsProvider
import com.osbin.tumbao.data.Song
import com.osbin.tumbao.data.StreamResolver
import okhttp3.OkHttpClient
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pega a los servicios reales. Útil para saber si YouTube cambió algo. */
class LiveServicesTest {
    private val http = OkHttpClient()

    @Test fun searchAndRadio() {
        val it = InnerTube(http)
        val res = it.search("Bad Bunny")
        res.take(5).forEach { s -> println("SEARCH ${s.id} | ${s.title} | ${s.artist} | ${s.durationSec}s | ${s.artwork}") }
        assertTrue(res.isNotEmpty())
        val radio = it.radio(res.first().id)
        radio.take(5).forEach { s -> println("RADIO ${s.id} | ${s.title} | ${s.artist} | ${s.durationSec}s") }
        assertTrue(radio.size > 10)
        println("SUGG " + it.suggestions("los tig"))
    }

    @Test fun resolveAudio() {
        val r = StreamResolver(http).resolve("Cr8K88UcO0s")
        println("AUDIO ${r.mime} ${r.bitrate}kbps ${r.url.take(70)}")
        assertTrue(r.url.startsWith("https://"))
        val m4a = StreamResolver(http).resolve("Cr8K88UcO0s", preferM4a = true)
        assertTrue(m4a.mime.contains("mp4"))
    }

    @Test fun lyrics() {
        val l = LyricsProvider(http).fetch(Song("x", "Bad Bunny - Tití Me Preguntó (Video Oficial)", "Bad Bunny", "", 291))
        println("LYRICS synced=${l?.synced?.size} first=${l?.synced?.take(3)}")
        assertTrue(l != null && l.synced.isNotEmpty())
        println("CLEAN " + LyricsProvider.cleanTitle("Bad Bunny - Tití Me Preguntó (Video Oficial)"))
    }
}
