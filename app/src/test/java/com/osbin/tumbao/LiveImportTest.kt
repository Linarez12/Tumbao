package com.osbin.tumbao

import com.osbin.tumbao.data.ImportTrack
import com.osbin.tumbao.data.InnerTube
import com.osbin.tumbao.data.PlaylistImporter
import com.osbin.tumbao.data.StreamResolver
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pega a Spotify, Apple Music, Deezer y YouTube reales. Sirve para saber si cambiaron sus páginas. */
class LiveImportTest {
    private val http = OkHttpClient()
    private val it = InnerTube(http)
    private val imp = PlaylistImporter(http, it).also { StreamResolver(http) } // StreamResolver inicializa NewPipe

    private fun show(link: String) {
        val r = runCatching { imp.fetch(link) }
        r.onFailure { e -> println("FAIL $link -> ${e.message}") }
        r.onSuccess { l ->
            println("OK ${l.source.label}: '${l.name}' de ${l.owner} · ${l.count} canciones · portada=${l.cover?.take(60)} · avisos=${l.warnings}")
            (l.direct?.map { "${it.title} — ${it.artist}" } ?: l.tracks.map { it.label }).take(3).forEach { s -> println("    · $s") }
        }
    }

    @Test fun spotify() = show("Mira esta playlist https://open.spotify.com/playlist/37i9dQZF1DXcBWIGoYBM5M?si=abc")
    @Test fun spotifyAlbum() = show("https://open.spotify.com/album/3RQQmkQEvNCY4prGKE6oc5")
    @Test fun apple() = show("https://music.apple.com/us/playlist/todays-hits/pl.f4d106fed2bd41149aaacabb233eb5eb")
    @Test fun deezer() = show("https://www.deezer.com/es/playlist/3155776842")
    @Test fun youtube() = show("https://music.youtube.com/playlist?list=RDCLAK5uy_kmPRjHDECIcuVwnKsx2Ng7fyNgFKWNJFs")

    @Test fun csv() {
        val l = imp.parseCsv("\"Track URI\",\"Track Name\",\"Artist Name(s)\",\"Album Name\",\"Duration (ms)\"\n" +
            "\"spotify:track:1\",\"Tití Me Preguntó\",\"Bad Bunny\",\"Un Verano Sin Ti\",\"243716\"\n" +
            "\"spotify:track:2\",\"Ojitos Lindos\",\"Bad Bunny;Bomba Estéreo\",\"Un Verano Sin Ti\",\"258298\"\n", "Mi lista.csv")
        println("CSV '${l.name}': ${l.tracks}")
        assertTrue(l.tracks.size == 2 && l.tracks[1].artist == "Bad Bunny, Bomba Estéreo")
    }

    @Test fun matching() = runBlocking {
        val tracks = listOf(
            ImportTrack("Tití Me Preguntó", "Bad Bunny", 243716),
            ImportTrack("Ojitos Lindos", "Bad Bunny, Bomba Estéreo", 258298),
            ImportTrack("Bohemian Rhapsody - Remastered 2011", "Queen", 354320),
            ImportTrack("Cancion que no existe xqzv", "Nadie Nadie", 100000),
        )
        val r = imp.match(tracks) { d, t -> println("  progreso $d/$t") }
        r.found.forEach { println("MATCH ${it.title} — ${it.artist} (${it.durationSec}s) ${it.id}") }
        println("MISSING ${r.missing.map { it.label }}")
        assertTrue(r.found.size >= 2)
    }
}
