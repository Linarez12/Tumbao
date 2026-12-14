package com.osbin.tumbao

import com.osbin.tumbao.data.Song
import com.osbin.tumbao.pachanga.PachangaServer
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** Funciones tipo Jam de Spotify en la Pachanga. */
class JamTest {
    private val http = OkHttpClient()
    private fun get(u: String) = http.newCall(Request.Builder().url(u).build()).execute().use { it.code to JSONObject(it.body!!.string()) }
    private fun post(u: String, b: JSONObject) = http.newCall(Request.Builder().url(u).post(b.toString().toRequestBody("application/json".toMediaType())).build())
        .execute().use { it.code to JSONObject(it.body!!.string()) }

    @Test fun jam() {
        val e = FakeEngine()
        val srv = PachangaServer(8899, e, "4321") { "<html></html>" }.apply { start(5000, true) }
        try {
            val b = "http://127.0.0.1:8899"
            val ana = post("$b/api/join", JSONObject().put("c", "4321").put("name", "Ana").put("app", true).put("taste", JSONArray(listOf("Cr8K88UcO0s")))).second.getString("token")
            val luis = post("$b/api/join", JSONObject().put("c", "4321").put("name", "Luis")).second.getString("token")
            srv.hostTaste = listOf("saGYMhApaH8")
            // controles (por defecto permitidos, como en la Jam)
            assertEquals(200, post("$b/api/control", JSONObject().put("t", ana).put("action", "toggle")).first)
            assertFalse(e.playing)
            // volumen: por defecto sólo el anfitrión
            assertEquals(403, post("$b/api/volume", JSONObject().put("t", ana).put("v", 0.3)).first)
            srv.guestsCanVolume = true
            assertEquals(200, post("$b/api/volume", JSONObject().put("t", ana).put("v", 0.3)).first)
            assertEquals(0.3f, e.vol, 0.01f)
            // Ana agrega 2, Luis 1; Luis no puede quitar las de Ana si no se permite reordenar
            val s1 = Song("KU5V5WZVcVE", "NUEVAYoL", "Bad Bunny", "", 184)
            val s2 = Song("doLMt10ytHY", "Suzuki", "Fuerza Regida", "", 114)
            post("$b/api/add", JSONObject().put("t", ana).put("song", s1.toJson())); Thread.sleep(2600)
            post("$b/api/add", JSONObject().put("t", ana).put("song", s2.toJson()))
            srv.guestsCanReorder = false
            assertEquals(403, post("$b/api/remove", JSONObject().put("t", luis).put("id", s1.id)).first)
            assertEquals(403, post("$b/api/move", JSONObject().put("t", ana).put("from", 1).put("to", 0)).first)
            assertEquals(200, post("$b/api/remove", JSONObject().put("t", ana).put("id", s2.id)).first) // lo suyo sí
            srv.guestsCanReorder = true
            val before = e.upcoming(10).map { it.id }
            assertEquals(200, post("$b/api/move", JSONObject().put("t", luis).put("from", before.lastIndex).put("to", 0)).first)
            assertEquals(before.last(), e.upcoming(10).first().id)
            // recomendaciones del grupo: nombres de quienes les gusta
            val recs = get("$b/api/recs?t=$luis").second.getJSONArray("results")
            println("RECS ${recs}")
            assertTrue(recs.length() >= 1)
            val st = get("$b/api/state?t=$luis").second
            println("ESTADO canControl=${st.get("canControl")} canReorder=${st.get("canReorder")} canVolume=${st.get("canVolume")} vol=${st.get("volume")}")
            assertTrue(st.getBoolean("canControl") && st.getBoolean("canVolume"))
            // control desactivado
            srv.guestsCanControl = false
            assertEquals(403, post("$b/api/control", JSONObject().put("t", luis).put("action", "next")).first)
        } finally { srv.stop() }
    }
}
