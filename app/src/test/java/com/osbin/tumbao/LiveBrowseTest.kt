package com.osbin.tumbao

import com.osbin.tumbao.data.*
import okhttp3.OkHttpClient
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveBrowseTest {
    private val it = InnerTube(OkHttpClient())

    @Test fun filtros() {
        for (f in SearchFilter.entries) {
            val r = it.searchItems("Bad Bunny", f)
            println("FILTRO ${f.label}: ${r.size} -> " + r.take(4).joinToString { x -> "${x.kind}:${x.title}[${x.browseId ?: x.videoId}]" })
        }
        assertTrue(it.searchItems("Bad Bunny", SearchFilter.Artists).isNotEmpty())
    }

    @Test fun artistaYAlbum() {
        val id = it.searchItems("Bad Bunny", SearchFilter.Artists).first().browseId!!
        val a = it.artist(id)
        println("ARTISTA ${a.name} subs=${a.subscribers} radio=${a.radioPlaylistId} img=${a.thumbnail.take(60)}")
        a.shelves.forEach { s -> println("  ESTANTE ${s.title}: canciones=${s.songs.size} items=${s.items.size} mas=${s.moreBrowseId} :: " +
            (s.songs.take(2).map { x -> "${x.title}/${x.artist}" } + s.items.take(2).map { x -> "${x.kind}:${x.title}" })) }
        assertTrue(a.shelves.isNotEmpty())
        // En la región del sandbox YouTube Music no da "Álbumes"; probamos con una playlist del artista
        val alb = it.searchItems("Debí Tirar Más Fotos", SearchFilter.Albums).firstOrNull()
            ?: a.shelves.flatMap { s -> s.items }.first { x -> x.kind == ItemKind.Playlist }
        val c = it.collection(alb.browseId!!)
        println("ALBUM ${c.title} | ${c.subtitle} | ${c.info} | artista=${c.artist}/${c.artistId} | pistas=${c.songs.size}")
        c.songs.take(3).forEach { s -> println("  ${s.title} — ${s.artist} ${s.durationSec}s") }
        assertTrue(c.songs.size >= 5)
    }
}
