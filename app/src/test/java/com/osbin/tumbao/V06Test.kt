package com.osbin.tumbao

import com.osbin.tumbao.data.*
import com.osbin.tumbao.playback.smartShuffle
import okhttp3.OkHttpClient
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class V06Test {
    @Test fun recapYRegistro() {
        val f = File.createTempFile("plays", ".log"); f.delete()
        val log = PlayLog(f)
        val now = System.currentTimeMillis()
        val a = Song("a", "Tití Me Preguntó", "Bad Bunny", "t1", 240)
        val b = Song("b", "Provenza", "KAROL G", "t2", 210)
        val c = Song("c", "Intro", "Bad Bunny", "t3", 40)
        log.add(a, 10, now)            // muy corta: no cuenta
        repeat(3) { log.add(a, 200, now - it * 86_400_000L) }
        log.add(b, 180, now)
        log.add(c, 25, now)            // canción de 40 s: cuenta con 20 s
        val all = log.all()
        assertEquals(5, all.size)
        val r = Recap.compute(all, Recap.Range.All, now)
        println("RECAP min=${r.minutes} plays=${r.plays} top=${r.topSongs.first().first.title} artista=${r.topArtists.first()} racha=${r.streakDays} tipo=${r.personality.first}")
        assertEquals("Bad Bunny", r.topArtists.first().first)
        assertEquals("a", r.topSongs.first().first.id)
        assertEquals(3, r.streakDays)
        // respaldo del registro: mezclar no duplica
        val f2 = File.createTempFile("plays2", ".log"); f2.delete()
        val log2 = PlayLog(f2); log2.merge(log.readRaw()); log2.merge(log.readRaw())
        assertEquals(5, log2.all().size)
    }

    @Test fun aleatorioInteligente() {
        val songs = (1..12).map { Song("$it", "s$it", if (it % 3 == 0) "A" else if (it % 3 == 1) "B" else "C", "") }
        repeat(20) {
            val s = smartShuffle(songs)
            assertEquals(12, s.toSet().size)
            assertTrue(s.zipWithNext().none { (x, y) -> x.artist == y.artist })
        }
    }

    @Test fun letrasYouTubeMusicYTraduccion() {
        val http = OkHttpClient()
        val it = InnerTube(http)
        val l = it.lyrics("p38WgakuYDo")
        println("YTM LETRA: ${l?.first?.lines()?.take(2)} fuente=${l?.second}")
        assertNotNull(l)
        val tr = LyricsProvider(http).translate(listOf("I love you", "", "See you tomorrow"))
        println("TRADUCCION: $tr")
        // En vivo contra Google: desde servidores en la nube a veces responde "demasiadas solicitudes"; entonces se omite
        org.junit.Assume.assumeTrue("El traductor no respondió desde aquí", tr != null)
        assertEquals(3, tr!!.size)
        assertNull(LyricsProvider(http).translate(listOf("Te quiero mucho", "Nos vemos mañana")))
    }
}
