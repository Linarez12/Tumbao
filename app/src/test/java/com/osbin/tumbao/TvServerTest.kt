package com.osbin.tumbao

import com.osbin.tumbao.data.LyricLine
import com.osbin.tumbao.data.LyricWord
import com.osbin.tumbao.data.Song
import com.osbin.tumbao.pachanga.NowPlaying
import com.osbin.tumbao.tv.TvEngine
import com.osbin.tumbao.tv.TvLyrics
import com.osbin.tumbao.tv.TvServer
import kotlinx.coroutines.delay
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** Un teléfono de mentira: tres canciones (letra sincronizada con karaoke, sin letra, letra sin tiempos). */
class FakeTvEngine : TvEngine {
    val songs = listOf(
        Song("aaaaaaaaaaa", "Luces de Zacapa", "Los del Valle", "https://lh3.googleusercontent.com/x=w120-h120-l90-rj", 200),
        Song("bbbbbbbbbbb", "Instrumental de la tarde", "Tumbi Beats", "", 180),
        Song("ccccccccccc", "Canción sin tiempos", "Banda Ejemplo", "", 150),
    )
    var index = 0
    var playing = true
    private var startedAt = System.currentTimeMillis()
    private var pausedPos = 0L
    val actions = mutableListOf<String>()
    var lyricsDelayMs = 0L

    fun pos(): Long = if (playing) System.currentTimeMillis() - startedAt else pausedPos
    fun seek(ms: Long) { startedAt = System.currentTimeMillis() - ms; pausedPos = ms }

    override fun hostName() = "Osbin"
    override fun now(): NowPlaying? {
        val s = songs[index]
        if (pos() > s.durationSec * 1000) { index = (index + 1) % songs.size; seek(0) }
        return NowPlaying(songs[index], pos(), songs[index].durationSec * 1000, playing)
    }
    override fun upcoming(limit: Int) = (1..limit).map { songs[(index + it) % songs.size] }
    override fun control(action: String) {
        actions += action
        when (action) {
            "toggle" -> if (playing) { pausedPos = pos(); playing = false } else { playing = true; seek(pausedPos) }
            "next" -> { index = (index + 1) % songs.size; seek(0) }
            "prev" -> { index = (index - 1 + songs.size) % songs.size; seek(0) }
        }
    }
    override suspend fun lyrics(song: Song, durationSec: Int): TvLyrics? {
        delay(lyricsDelayMs)
        return when (song.id) {
            "aaaaaaaaaaa" -> {
                // letra inventada para la prueba
                val texts = listOf("", "Se prenden las luces en el valle", "Y el río canta bajito", "Bailamos hasta que salga el sol",
                    "Con el tumbao de la tarde", "", "Las calles se llenan de colores", "Y nadie se quiere ir", "Otra vez, otra vez", "Que suene otra vez")
                val lines = texts.mapIndexed { i, t ->
                    val at = 2000L + i * 3500L
                    val words = if (i == 2 || i == 3) t.split(" ").mapIndexed { j, w -> LyricWord(at + j * 450L, "$w ") } else emptyList()
                    LyricLine(at, t, words)
                }
                TvLyrics(lines, null, "LRCLib", translation = texts.map { if (it.isBlank()) "" else "(${it.length} letras) traducción" })
            }
            "ccccccccccc" -> TvLyrics(emptyList(), (1..30).joinToString("\n") { "Línea número $it de una letra sin tiempos" }, "YouTube Music")
            else -> null
        }
    }
}

class TvServerTest {
    private lateinit var server: TvServer
    private val engine = FakeTvEngine()
    private var audioOnTv = false
    private var allowControl = true
    private val port = 18642

    @Before fun start() {
        val tumbi = java.util.Base64.getEncoder().encodeToString(File("src/main/assets/tv/tumbi.svg").readBytes())
        val page = File("src/main/assets/tv/index.html").readText().replace("%%TUMBI%%", "data:image/svg+xml;base64,$tumbi")
        server = TvServer(port, engine, { audioOnTv }, { allowControl }) { page }
        server.start(5000, true)
    }
    @After fun stop() = server.stop()

    private fun get(path: String): Pair<Int, String> {
        val c = URL("http://127.0.0.1:$port$path").openConnection() as HttpURLConnection
        val code = c.responseCode
        return code to (if (code < 400) c.inputStream else c.errorStream).bufferedReader().readText()
    }
    private fun post(path: String, body: String): Int {
        val c = URL("http://127.0.0.1:$port$path").openConnection() as HttpURLConnection
        c.requestMethod = "POST"; c.doOutput = true; c.setRequestProperty("Content-Type", "application/json")
        c.outputStream.use { it.write(body.toByteArray()) }
        return c.responseCode
    }

    @Test fun pagina_y_estado() {
        val (code, html) = get("/")
        assertEquals(200, code); assertTrue(html.contains("Tumbao en la TV"))
        val s = JSONObject(get("/api/tv").second)
        assertEquals("Osbin", s.getString("host"))
        val n = s.getJSONObject("now")
        assertEquals("Luces de Zacapa", n.getString("title"))
        assertTrue("Portada grande para la TV", n.getString("artwork").contains("=w1200-h1200"))
        assertEquals(3, s.getJSONArray("next").length())
        assertEquals(1, server.connectedTvs())
    }

    @Test fun letra_se_prepara_aparte() {
        engine.lyricsDelayMs = 600
        get("/api/tv")
        assertEquals("loading", JSONObject(get("/api/tv/lyrics?id=aaaaaaaaaaa").second).getString("status"))
        Thread.sleep(1000)
        val l = JSONObject(get("/api/tv/lyrics?id=aaaaaaaaaaa").second)
        assertEquals("ready", l.getString("status")); assertEquals("synced", l.getString("kind"))
        val lines = l.getJSONArray("lines")
        assertEquals(10, lines.length())
        assertTrue("Karaoke por palabra", lines.getJSONObject(2).has("w"))
        assertTrue("Traducción", !lines.getJSONObject(1).isNull("tr"))
    }

    @Test fun sin_letra_y_letra_simple() {
        engine.control("next"); get("/api/tv"); Thread.sleep(300)
        assertEquals("none", JSONObject(get("/api/tv/lyrics?id=bbbbbbbbbbb").second).getString("kind"))
        engine.control("next"); get("/api/tv"); Thread.sleep(300)
        assertEquals("plain", JSONObject(get("/api/tv/lyrics?id=ccccccccccc").second).getString("kind"))
    }

    @Test fun control_desde_la_tv() {
        assertEquals(200, post("/api/tv/control", """{"action":"toggle"}"""))
        assertFalse(engine.playing)
        assertEquals(400, post("/api/tv/control", """{"action":"borrar"}"""))
        allowControl = false
        assertEquals(403, post("/api/tv/control", """{"action":"next"}"""))
        assertEquals(listOf("toggle"), engine.actions)
    }

    @Test fun el_telefono_solo_se_calla_cuando_la_tv_suena() {
        audioOnTv = true
        get("/api/tv")
        assertFalse(server.audioPlaying("aaaaaaaaaaa"))
        get("/api/tv?a=aaaaaaaaaaa")                     // la TV avisa que ya suena
        assertTrue(server.audioPlaying("aaaaaaaaaaa"))
        get("/api/tv")                                   // dejó de sonar
        assertFalse(server.audioPlaying("aaaaaaaaaaa"))
        assertEquals(200, post("/api/tv/report", """{"id":"aaaaaaaaaaa","blocked":true}"""))
        assertTrue(JSONObject(get("/api/tv").second).getJSONObject("now").getBoolean("blocked"))
    }

    /** Deja el servidor prendido para mirar la pantalla en un navegador: -Dtv.serve=segundos */
    @Test fun servir_para_mirar() {
        val secs = System.getProperty("tv.serve")?.toLongOrNull() ?: return
        engine.seek(7000)
        Thread.sleep(secs * 1000)
    }
}
