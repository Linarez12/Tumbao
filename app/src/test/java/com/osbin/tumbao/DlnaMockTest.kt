package com.osbin.tumbao

import com.osbin.tumbao.cast.CastItem
import com.osbin.tumbao.cast.Dlna
import com.osbin.tumbao.cast.DlnaSink
import com.osbin.tumbao.data.ResolvedAudio
import com.osbin.tumbao.tv.TvServer
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume
import org.junit.Test
import java.io.File
import java.net.URL

/**
 * Contra una TV DLNA de mentira (mock.py): la busca en la red, se conecta, le manda la canción y la TV
 * descarga el audio del teléfono. Sólo corre con -Ddlna.mock=1 (necesita el simulador encendido).
 */
class DlnaMockTest {
    @Test fun de_punta_a_punta() = runBlocking {
        Assume.assumeTrue(System.getProperty("dlna.mock") != null)
        val locs = Dlna.search(2500, iface = "127.0.0.1")
        println("DLNA encontradas: $locs")
        assertTrue(locs.any { it.contains(":8899/desc.xml") })
        val r = Dlna.describe(locs.first { it.contains(":8899") })!!
        assertEquals("[TV] Sala & Comedor", r.name)
        assertEquals("http://127.0.0.1:8899/AVTransport/control", r.avTransport)

        // El teléfono: su servidor le pasa el audio a la TV (el primer enlace "venció" → pide otro)
        val engine = object : com.osbin.tumbao.tv.TvEngine by FakeTvEngine() {
            override fun castAudio(id: String, refresh: Boolean) =
                ResolvedAudio(if (refresh) "http://127.0.0.1:8898/cancion.m4a" else "http://127.0.0.1:8898/vencido", "audio/mp4", 128,
                    Long.MAX_VALUE, mapOf("X-Prueba" to "1"))
        }
        val server = TvServer(18650, engine, { false }, { true }) { "" }.apply { start(5000, true) }
        try {
            val sink = DlnaSink(r)
            sink.load(CastItem("aaaaaaaaaaa", "http://127.0.0.1:18650/cast/audio/aaaaaaaaaaa.m4a", "audio/mp4",
                "Luces & Sombras", "Los <del> Valle", "https://lh3.googleusercontent.com/x=w1200-h1200", 200_000, 0))
            Thread.sleep(1500)
            val st = sink.status()!!
            println("Estado: $st")
            assertTrue("La TV suena", st.playing)
            val log = JSONObject(URL("http://127.0.0.1:8899/log").readText())
            println("Registro de la TV: $log")
            val fetch = log.getJSONArray("fetch").getJSONObject(0)
            assertEquals("La TV recibió un trozo del audio", 206, fetch.getInt("status"))
            assertEquals(4096, fetch.getInt("len"))
            assertTrue(fetch.getString("range").startsWith("bytes 0-4095/"))
            assertTrue("Cabecera DLNA para dejar adelantar", fetch.getString("dlna").contains("DLNA.ORG_OP=01"))
            val meta = Dlna.unescape(log.getString("meta"))
            assertTrue("Título en la ficha: $meta", meta.contains("<dc:title>Luces &amp; Sombras</dc:title>"))
            assertTrue(meta.contains("albumArtURI"))
            sink.pause(); Thread.sleep(200)
            assertFalse(sink.status()!!.playing)
            sink.seek(65_000)
            assertTrue(sink.status()!!.positionMs in 65_000..66_000)
            sink.play(); Thread.sleep(1200)
            assertTrue(sink.status()!!.playing)
            assertEquals(listOf("Stop", "SetAVTransportURI", "Play"), (0 until 3).map { log.getJSONArray("soap").getString(it) })
        } finally { server.stop() }
    }
}
