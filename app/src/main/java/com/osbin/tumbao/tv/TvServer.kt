package com.osbin.tumbao.tv

import com.osbin.tumbao.data.LyricLine
import com.osbin.tumbao.data.Song
import com.osbin.tumbao.pachanga.NowPlaying
import fi.iki.elonen.NanoHTTPD
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

/** Lo que la pantalla de la TV necesita saber del teléfono. */
interface TvEngine {
    fun hostName(): String
    fun now(): NowPlaying?
    fun upcoming(limit: Int): List<Song>
    fun control(action: String)
    /** Letra lista para la TV (puede tardar: se pide en segundo plano). */
    suspend fun lyrics(song: Song, durationSec: Int): TvLyrics?
    /** Enlace directo del audio para la TV (bloqueante). */
    fun castAudio(id: String, refresh: Boolean): com.osbin.tumbao.data.ResolvedAudio = error("Sin audio para la TV")
}

data class TvLyrics(
    val lines: List<LyricLine>, val plain: String?, val source: String?,
    val translation: List<String>? = null, val romanized: List<String>? = null,
)

/**
 * Servidor de la pantalla de TV, en la red Wi-Fi de la casa.
 * La TV abre la página y pregunta cada ~700 ms qué suena; la letra se pide aparte (una vez por canción).
 * Si la TV pone el sonido, avisa en cada consulta qué canción está sonando de verdad allá ([audioPlaying]),
 * así el teléfono sólo se calla cuando la TV ya suena.
 */
class TvServer(
    port: Int,
    private val engine: TvEngine,
    private val audioOnTv: () -> Boolean,
    private val allowControl: () -> Boolean,
    private val page: () -> String,
) : NanoHTTPD(port) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** TVs conectadas: dirección → última consulta. */
    private val tvs = ConcurrentHashMap<String, Long>()
    /** Canción que cada TV dice estar sonando → cuándo lo dijo. */
    private val audioReports = ConcurrentHashMap<String, Pair<String, Long>>()
    /** Canciones que la TV no puede reproducir (el dueño no deja verlas fuera de YouTube). */
    val blockedOnTv: MutableSet<String> = ConcurrentHashMap.newKeySet()

    private val lyricsCache = ConcurrentHashMap<String, JSONObject>()
    private val lyricsJobs = ConcurrentHashMap<String, Job>()

    /** Última vez que alguna TV dijo estar sonando (cualquier canción). */
    fun lastAudioAt(): Long = audioReports.values.maxOfOrNull { it.second } ?: 0L

    fun connectedTvs(now: Long = System.currentTimeMillis()): Int = tvs.values.count { now - it < 6000 }

    /** ¿Alguna TV está sonando esta canción ahora mismo? */
    fun audioPlaying(songId: String, now: Long = System.currentTimeMillis()): Boolean =
        audioReports.values.any { (id, at) -> id == songId && now - at < 3500 }

    override fun serve(session: IHTTPSession): Response = try {
        route(session)
    } catch (e: Exception) {
        json(Response.Status.INTERNAL_ERROR, JSONObject().put("ok", false).put("error", e.message ?: "Error"))
    }

    private fun route(s: IHTTPSession): Response {
        val path = s.uri.trimEnd('/').ifEmpty { "/" }
        val who = s.remoteIpAddress ?: "?"
        return when {
            path == "/" || path == "/index.html" || path == "/tv" ->
                newFixedLengthResponse(Response.Status.OK, "text/html; charset=utf-8", page()).noCache()

            path == "/api/tv" -> {
                val now = System.currentTimeMillis()
                tvs[who] = now
                s.parms["a"]?.takeIf { it.isNotBlank() }?.let { audioReports[who] = it to now } ?: audioReports.remove(who)
                val n = engine.now()
                n?.let { ensureLyrics(it) }
                json(Response.Status.OK, JSONObject().put("ok", true)
                    .put("host", engine.hostName())
                    .put("serverNow", now)
                    .put("audioOnTv", audioOnTv())
                    .put("canControl", allowControl())
                    .put("now", n?.let { p ->
                        songJson(p.song).put("positionMs", p.positionMs).put("durationMs", p.durationMs).put("playing", p.playing)
                            .put("blocked", p.song.id in blockedOnTv)
                    } ?: JSONObject.NULL)
                    .put("next", JSONArray().apply { engine.upcoming(3).forEach { put(songJson(it)) } }))
            }

            path.startsWith("/cast/audio/") -> castAudio(s, path.removePrefix("/cast/audio/").substringBefore("."))

            path == "/api/tv/lyrics" -> {
                val id = s.parms["id"].orEmpty()
                val l = lyricsCache[id]
                json(Response.Status.OK, l ?: JSONObject().put("ok", true).put("id", id).put("status", "loading"))
            }

            path == "/api/tv/report" && s.method == Method.POST -> {
                val b = body(s)
                val id = b.optString("id")
                if (id.matches(ID) && b.optBoolean("blocked")) blockedOnTv += id
                json(Response.Status.OK, JSONObject().put("ok", true))
            }

            path == "/api/tv/control" && s.method == Method.POST -> {
                if (!allowControl()) return json(Response.Status.FORBIDDEN, JSONObject().put("ok", false).put("error", "El control desde la TV está apagado"))
                val a = body(s).optString("action")
                if (a !in setOf("toggle", "play", "pause", "next", "prev")) return json(Response.Status.BAD_REQUEST, JSONObject().put("ok", false))
                engine.control(a)
                json(Response.Status.OK, JSONObject().put("ok", true))
            }

            else -> json(Response.Status.NOT_FOUND, JSONObject().put("ok", false).put("error", "No encontrado"))
        }
    }

    private val http = okhttp3.OkHttpClient.Builder()
        .connectTimeout(15, java.util.concurrent.TimeUnit.SECONDS).readTimeout(30, java.util.concurrent.TimeUnit.SECONDS).build()

    /**
     * El audio para el Chromecast / la TV con DLNA: el teléfono lo pide a YouTube y se lo pasa a la TV tal cual,
     * con soporte de "Range" (la TV pide trozos y puede adelantar). Si el enlace venció, se pide otro una vez.
     */
    private fun castAudio(s: IHTTPSession, id: String): Response {
        if (!id.matches(ID)) return json(Response.Status.BAD_REQUEST, JSONObject().put("ok", false))
        val range = s.headers["range"]
        var lastCode = 0
        for (refresh in listOf(false, true)) {
            val a = runCatching { engine.castAudio(id, refresh) }.getOrElse {
                return json(Response.Status.SERVICE_UNAVAILABLE, JSONObject().put("ok", false).put("error", it.message))
            }
            val req = okhttp3.Request.Builder().url(a.url).apply {
                a.headers.forEach { (k, v) -> header(k, v) }
                if (range != null) header("Range", range)
                if (s.method == Method.HEAD) head()
            }.build()
            val r = runCatching { http.newCall(req).execute() }.getOrNull() ?: continue
            lastCode = r.code
            if (r.code == 403 || r.code == 410 || r.code >= 500) { r.close(); continue }
            val status = if (r.code == 206) Response.Status.PARTIAL_CONTENT else if (r.isSuccessful) Response.Status.OK
                else { r.close(); return json(Response.Status.lookup(r.code) ?: Response.Status.BAD_REQUEST, JSONObject().put("ok", false)) }
            val len = r.header("Content-Length")?.toLongOrNull() ?: -1
            val mime = a.mime.ifBlank { r.header("Content-Type") ?: "audio/mp4" }
            val body = r.body
            val resp = if (s.method == Method.HEAD || body == null) { r.close(); newFixedLengthResponse(status, mime, "") }
                else if (len >= 0) newFixedLengthResponse(status, mime, body.byteStream(), len)
                else newChunkedResponse(status, mime, body.byteStream())
            r.header("Content-Range")?.let { resp.addHeader("Content-Range", it) }
            if (s.method == Method.HEAD && len >= 0) resp.addHeader("Content-Length", len.toString())
            resp.addHeader("Accept-Ranges", "bytes")
            // Lo que piden las TVs con DLNA (Samsung, LG…) para dejar adelantar
            resp.addHeader("contentFeatures.dlna.org", "DLNA.ORG_OP=01;DLNA.ORG_CI=0;DLNA.ORG_FLAGS=01700000000000000000000000000000")
            resp.addHeader("transferMode.dlna.org", "Streaming")
            resp.addHeader("Access-Control-Allow-Origin", "*")
            return resp
        }
        return json(Response.Status.SERVICE_UNAVAILABLE, JSONObject().put("ok", false).put("error", "YouTube respondió $lastCode"))
    }

    private fun ensureLyrics(n: NowPlaying) {
        val song = n.song
        if (lyricsCache.containsKey(song.id) || lyricsJobs.containsKey(song.id)) return
        val dur = (n.durationMs / 1000).toInt()
        lyricsJobs[song.id] = scope.launch {
            val l = runCatching { engine.lyrics(song, dur) }.getOrNull()
            lyricsCache[song.id] = lyricsJson(song.id, l)
            if (lyricsCache.size > 40) lyricsCache.keys.take(20).forEach { lyricsCache.remove(it) }
            lyricsJobs.remove(song.id)
        }
    }

    override fun stop() { super.stop(); scope.cancel() }

    private fun body(s: IHTTPSession): JSONObject {
        val m = HashMap<String, String>(); s.parseBody(m)
        return runCatching { JSONObject(m["postData"] ?: "{}") }.getOrDefault(JSONObject())
    }

    private fun json(status: Response.Status, o: JSONObject) =
        newFixedLengthResponse(status, "application/json; charset=utf-8", o.toString()).noCache()

    private fun Response.noCache() = apply {
        addHeader("Cache-Control", "no-store")
        addHeader("Access-Control-Allow-Origin", "*")
    }

    companion object {
        private val ID = Regex("[A-Za-z0-9_-]{11}")

        /** Portada grande para la TV. */
        fun bigArtwork(s: Song): String = when {
            s.thumbnail.contains("googleusercontent.com") ->
                s.thumbnail.replace(Regex("=w\\d+-h\\d+.*$"), "=w1200-h1200-l90-rj").replace(Regex("=s\\d+.*$"), "=s1200")
            else -> s.artwork
        }

        fun songJson(s: Song): JSONObject = JSONObject().put("id", s.id).put("title", s.title).put("artist", s.artist)
            .put("artwork", bigArtwork(s)).put("thumb", s.artwork).put("duration", s.durationSec)

        fun lyricsJson(id: String, l: TvLyrics?): JSONObject {
            val o = JSONObject().put("ok", true).put("id", id).put("status", "ready")
            if (l == null || (l.lines.isEmpty() && l.plain.isNullOrBlank())) return o.put("kind", "none")
            o.put("source", l.source ?: JSONObject.NULL)
            if (l.lines.isNotEmpty()) {
                o.put("kind", "synced").put("lines", JSONArray().apply {
                    l.lines.forEachIndexed { i, line ->
                        put(JSONObject().put("t", line.timeMs).put("text", line.text)
                            .put("tr", l.translation?.getOrNull(i)?.takeIf { it.isNotBlank() && it != line.text } ?: JSONObject.NULL)
                            .put("rom", l.romanized?.getOrNull(i)?.takeIf { it.isNotBlank() } ?: JSONObject.NULL)
                            .apply {
                                if (line.words.isNotEmpty()) put("w", JSONArray().apply {
                                    line.words.forEach { w -> put(JSONObject().put("t", w.timeMs).put("x", w.text)) }
                                })
                            })
                    }
                })
            } else o.put("kind", "plain").put("plain", l.plain)
            return o
        }
    }
}
