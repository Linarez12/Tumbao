package com.osbin.tumbao

import com.osbin.tumbao.data.*
import okhttp3.OkHttpClient
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveVideoTest {
    @Test fun video() {
        val http = OkHttpClient()
        val it = InnerTube(http)
        // En vivo contra YouTube: desde servidores en la nube a veces responde 403; entonces se omite
        org.junit.Assume.assumeTrue("YouTube bloqueó esta máquina", runCatching { it.search("Ella Baila Sola") }.isSuccess)
        // Busca canciones/videos con la búsqueda general y muestra qué video eligió
        for (q in listOf("Tití Me Preguntó Bad Bunny letra", "Provenza Karol G lyrics", "Ella Baila Sola")) {
            val s = it.search(q).first()
            println("VIDEO '${s.title}' (${s.id}) -> ${it.videoFor(s)}")
        }
        val id = it.videoFor(Song("p38WgakuYDo", "DtMF", "Bad Bunny", ""))
        println("VIDEO id=$id")
        val v = StreamResolver(http).resolveVideo(id!!, 720)
        println("VIDEO ${v.mime} ${v.bitrate}p url=${v.url.take(60)}")
        assertTrue(v.bitrate in 144..720)
    }
}
