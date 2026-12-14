package com.osbin.tumbao

import com.osbin.tumbao.data.Song
import com.osbin.tumbao.pachanga.NowPlaying
import com.osbin.tumbao.pachanga.PachangaEngine
import com.osbin.tumbao.pachanga.PachangaServer
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Reproductor falso para probar la Pachanga sin Android. */
class FakeEngine : PachangaEngine {
    val queue = mutableListOf(
        Song("Cr8K88UcO0s", "Tití Me Preguntó", "Bad Bunny", "", 243),
        Song("saGYMhApaH8", "Me Porto Bonito", "Bad Bunny", "", 178),
    )
    var current = 0
    val started = System.currentTimeMillis()
    private val catalog = listOf(
        Song("KU5V5WZVcVE", "NUEVAYoL", "Bad Bunny", "", 184),
        Song("0bhgM3VcM1Y", "La Noche Perfecta", "Fuerza Regida y Neton Vega", "", 195),
        Song("Uq9gPaIzbe8", "Ojitos Lindos", "Bad Bunny, Bomba Estéreo", "", 258),
        Song("doLMt10ytHY", "Suzuki", "Fuerza Regida", "", 114),
    )
    override fun hostName() = "Osbin"
    override fun hostAvatar(): ByteArray? = null
    override fun now() = queue.getOrNull(current)?.let { NowPlaying(it, (System.currentTimeMillis() - started) % (it.durationSec * 1000), it.durationSec * 1000, true) }
    override fun upcoming(limit: Int) = queue.drop(current + 1).take(limit)
    override fun add(song: Song, guestIds: Set<String>): Int {
        var pos = current + 1
        for (i in current + 1 until queue.size) if (queue[i].id in guestIds) pos = i + 1
        queue.add(pos, song)
        return pos - current
    }
    override fun skip() { if (current < queue.lastIndex) current++ }
    override fun search(q: String) = catalog.filter { it.title.contains(q, true) || it.artist.contains(q, true) }.ifEmpty { catalog }
    var playing = true
    var vol = 1f
    override fun control(action: String) { when (action) { "toggle" -> playing = !playing; "next" -> skip(); "prev" -> if (current > 0) current-- } }
    override fun volume() = vol
    override fun setVolume(v: Float) { vol = v }
    override fun move(from: Int, to: Int) { val b = current + 1; queue.add(b + to, queue.removeAt(b + from)) }
    override fun remove(songId: String) { queue.indexOfFirst { it.id == songId }.takeIf { it > current }?.let { queue.removeAt(it) } }
    override fun recommend(seeds: Map<String, List<String>>) = listOf(
        catalog[0] to seeds.keys.toList(), catalog[3] to seeds.keys.take(1))
}

class PachangaServerTest {
    private val http = OkHttpClient()
    private val page = File("src/main/assets/pachanga/index.html").readText()

    private fun get(url: String) = http.newCall(Request.Builder().url(url).build()).execute().use { it.code to JSONObject(it.body!!.string()) }
    private fun post(url: String, body: JSONObject) = http.newCall(Request.Builder().url(url)
        .post(body.toString().toRequestBody("application/json; charset=utf-8".toMediaType())).build()).execute().use { it.code to JSONObject(it.body!!.string()) }

    @Test fun flujoCompleto() {
        val engine = FakeEngine()
        val server = PachangaServer(18788, engine, "4821") { page }
        server.start(5000, false)
        try {
            val base = "http://127.0.0.1:18788"
            val html = http.newCall(Request.Builder().url("$base/?c=4821").build()).execute().use { it.body!!.string() }
            assertTrue(html.contains("Pachanga"))

            val (_, info) = get("$base/api/info?c=4821")
            assertEquals("Pachanga de Osbin", info.getString("room")); assertTrue(info.getBoolean("pinOk"))

            assertEquals(403, post("$base/api/join", JSONObject().put("c", "0000").put("name", "Ana")).first)
            val (_, ana) = post("$base/api/join", JSONObject().put("c", "4821").put("name", "Ana ñandú 🎵"))
            val (_, beto) = post("$base/api/join", JSONObject().put("c", "4821").put("name", "Beto").put("app", true))
            val ta = ana.getString("token"); val tb = beto.getString("token")
            assertEquals("Ana ñandú 🎵", ana.getJSONObject("you").getString("name"))

            val (_, st) = get("$base/api/state?t=$ta")
            assertEquals(3, st.getJSONArray("members").length()) // anfitrión + 2
            assertEquals("Tití Me Preguntó", st.getJSONObject("now").getString("title"))

            val (_, res) = get("$base/api/search?t=$ta&q=fuerza")
            val song = res.getJSONArray("results").getJSONObject(0)
            val (_, add1) = post("$base/api/add", JSONObject().put("t", ta).put("song", song))
            assertEquals(1, add1.getInt("position"))
            // Beto agrega otra: debe ir DESPUÉS de la de Ana (orden de llegada), no antes
            val other = get("$base/api/search?t=$tb&q=ojitos").second.getJSONArray("results").getJSONObject(0)
            val (_, add2) = post("$base/api/add", JSONObject().put("t", tb).put("song", other))
            assertEquals(2, add2.getInt("position"))
            assertEquals(409, post("$base/api/add", JSONObject().put("t", tb).put("song", other)).first.let { if (it == 429) 409 else it })

            val q = get("$base/api/state?t=$tb").second.getJSONArray("queue")
            assertEquals("Ana ñandú 🎵", q.getJSONObject(0).getJSONObject("addedBy").getString("name"))
            assertEquals("Beto", q.getJSONObject(1).getJSONObject("addedBy").getString("name"))

            assertEquals(200, post("$base/api/react", JSONObject().put("t", ta).put("emoji", "🔥")).first)
            assertEquals(400, post("$base/api/react", JSONObject().put("t", ta).put("emoji", "💩")).first)
            val r = get("$base/api/state?t=$tb&r=0").second.getJSONArray("reactions")
            assertEquals("🔥", r.getJSONObject(0).getString("emoji"))

            server.guestsCanControl = false
            assertEquals(403, post("$base/api/skip", JSONObject().put("t", ta)).first)
            server.guestsCanControl = true
            assertEquals(200, post("$base/api/skip", JSONObject().put("t", ta)).first)
            assertEquals(401, get("$base/api/state?t=nada").first)
            println("PACHANGA OK: cola=${engine.queue.map { it.title }}")

            // Para revisar la página a mano: -Dpachanga.serve=SEGUNDOS deja el servidor prendido
            System.getProperty("pachanga.serve")?.toLongOrNull()?.let { Thread.sleep(it * 1000) }
        } finally { server.stop() }
    }
}
