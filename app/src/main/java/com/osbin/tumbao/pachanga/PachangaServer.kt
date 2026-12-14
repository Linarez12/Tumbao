package com.osbin.tumbao.pachanga

import com.osbin.tumbao.data.Song
import fi.iki.elonen.NanoHTTPD
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import okio.ByteString.Companion.decodeBase64
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** Lo que la Pachanga necesita del reproductor del anfitrión (en Android lo implementa PachangaHost). */
interface PachangaEngine {
    fun hostName(): String
    fun hostAvatar(): ByteArray?
    fun now(): NowPlaying?
    fun upcoming(limit: Int): List<Song>
    /** Agrega a la cola; [after] = ids que ya pusieron los invitados (para respetar el orden de llegada). */
    fun add(song: Song, guestIds: Set<String>): Int
    fun skip()
    fun search(q: String): List<Song>
    /** play | pause | toggle | next | prev */
    fun control(action: String) {}
    fun volume(): Float = 1f
    fun setVolume(v: Float) {}
    /** Mueve dentro de "lo que viene" (posiciones 0 = la siguiente). */
    fun move(from: Int, to: Int) {}
    fun remove(songId: String) {}
    /** Recomendaciones del grupo a partir de semillas (ids de canciones) de cada persona. */
    fun recommend(seeds: Map<String, List<String>>): List<Pair<Song, List<String>>> = emptyList()
}

data class NowPlaying(val song: Song, val positionMs: Long, val durationMs: Long, val playing: Boolean)

data class Member(
    val id: String, val name: String, val avatar: ByteArray?, val app: Boolean,
    /** Canciones que le gustan (sólo invitados con la app): sirven para las recomendaciones del grupo. */
    val taste: List<String> = emptyList(),
    val joinedAt: Long = System.currentTimeMillis(), @Volatile var lastSeen: Long = System.currentTimeMillis(),
) {
    val hasAvatar get() = avatar != null
}

data class Reaction(val id: Long, val emoji: String, val memberId: String, val name: String, val at: Long = System.currentTimeMillis())

/**
 * Servidor HTTP de la Pachanga. Corre en el teléfono del anfitrión dentro de la red Wi-Fi.
 * Sirve la página web para invitados sin app y una API JSON que usan la página y la app.
 */
class PachangaServer(
    port: Int,
    private val engine: PachangaEngine,
    val pin: String,
    /** La librería PeerJS (para la página en modo "por internet"). */
    private val peerJs: String? = null,
    private val page: () -> String,
) : NanoHTTPD(port) {

    private val members = ConcurrentHashMap<String, Member>()           // token -> miembro
    private val addedBy = ConcurrentHashMap<String, String>()            // songId -> memberId
    private val lastAdd = ConcurrentHashMap<String, Long>()
    private val reactions = ArrayDeque<Reaction>()
    private var reactionSeq = 0L

    /** Como en la Jam de Spotify: el anfitrión decide qué pueden hacer los invitados. */
    @Volatile var guestsCanControl = true
    @Volatile var guestsCanReorder = true
    @Volatile var guestsCanVolume = false
    @Volatile var hostTaste: List<String> = emptyList()
    private var recsCache: Pair<Long, List<Pair<Song, List<String>>>>? = null
    private var recsKey = ""

    private val _members = MutableStateFlow<List<Member>>(emptyList())
    val membersFlow: StateFlow<List<Member>> = _members
    private val _addedBy = MutableStateFlow<Map<String, Member>>(emptyMap())
    val addedByFlow: StateFlow<Map<String, Member>> = _addedBy
    private val _reactions = MutableSharedFlow<Reaction>(extraBufferCapacity = 32)
    val reactionsFlow: SharedFlow<Reaction> = _reactions

    companion object {
        const val HOST_ID = "host"
        val EMOJIS = setOf("🔥", "❤️", "💃", "🙌", "😂", "🎉", "😍", "👏")
        private const val MAX_PENDING_PER_GUEST = 5
        private const val ADD_COOLDOWN_MS = 2500L
        private const val MAX_AVATAR = 250_000
        const val MAX_MEMBERS = 32
    }

    private fun json(code: Response.IStatus, o: Any) =
        newFixedLengthResponse(code, "application/json; charset=utf-8", o.toString()).withCors()

    private fun Response.withCors() = apply {
        addHeader("Access-Control-Allow-Origin", "*")
        addHeader("Cache-Control", "no-store")
    }

    private fun err(code: Response.IStatus, msg: String) = json(code, JSONObject().put("ok", false).put("error", msg))

    private fun body(s: IHTTPSession): JSONObject {
        val len = s.headers["content-length"]?.toIntOrNull() ?: 0
        if (len <= 0) return JSONObject()
        val buf = ByteArray(len.coerceAtMost(600_000))
        var read = 0
        while (read < buf.size) { val n = s.inputStream.read(buf, read, buf.size - read); if (n < 0) break; read += n }
        return runCatching { JSONObject(String(buf, 0, read, Charsets.UTF_8)) }.getOrDefault(JSONObject())
    }

    private fun publishMembers() {
        val now = System.currentTimeMillis()
        members.entries.removeIf { now - it.value.lastSeen > 90_000 }   // se fueron
        _members.value = members.values.sortedBy { it.joinedAt }
        val byId = members.values.associateBy { it.id }
        _addedBy.value = addedBy.mapNotNull { (song, mid) -> byId[mid]?.let { song to it } }.toMap()
    }

    fun memberJson(m: Member?, host: Boolean = false): JSONObject =
        if (host) JSONObject().put("id", HOST_ID).put("name", engine.hostName()).put("avatar", if (engine.hostAvatar() != null) "/api/avatar/$HOST_ID" else JSONObject.NULL)
            .put("host", true).put("app", true)
        else JSONObject().put("id", m!!.id).put("name", m.name).put("avatar", if (m.hasAvatar) "/api/avatar/${m.id}" else JSONObject.NULL)
            .put("host", false).put("app", m.app)

    private fun songJson(s: Song) = s.toJson().put("artwork", s.artwork).also { o ->
        val mid = addedBy[s.id]
        val m = members.values.firstOrNull { it.id == mid }
        o.put("addedBy", if (m != null) memberJson(m) else JSONObject.NULL)
    }

    override fun serve(s: IHTTPSession): Response = try {
        if (s.method == Method.OPTIONS) newFixedLengthResponse(Response.Status.OK, "text/plain", "").withCors().apply {
            addHeader("Access-Control-Allow-Methods", "GET, POST, OPTIONS"); addHeader("Access-Control-Allow-Headers", "Content-Type")
        } else route(s)
    } catch (e: Exception) {
        err(Response.Status.INTERNAL_ERROR, e.message ?: "error")
    }

    private fun route(s: IHTTPSession): Response {
        val path = s.uri.trimEnd('/').ifEmpty { "/" }
        val q = s.parms
        fun member(token: String?) = token?.let { members[it] }?.also { it.lastSeen = System.currentTimeMillis() }

        return when {
            path == "/peerjs.min.js" -> peerJs?.let { newFixedLengthResponse(Response.Status.OK, "application/javascript", it).withCors() }
                ?: err(Response.Status.NOT_FOUND, "No encontrado")

            path == "/" || path == "/index.html" ->
                newFixedLengthResponse(Response.Status.OK, "text/html; charset=utf-8", page()).withCors()

            path == "/api/info" -> json(Response.Status.OK, JSONObject().put("ok", true)
                .put("room", "Pachanga de ${engine.hostName()}").put("host", memberJson(null, host = true))
                .put("pinOk", q["c"] == pin).put("members", members.size + 1))

            path == "/api/join" && s.method == Method.POST -> {
                val b = body(s)
                if (b.optString("c") != pin) return err(Response.Status.FORBIDDEN, "Código incorrecto")
                val name = b.optString("name").trim().take(30).ifBlank { return err(Response.Status.BAD_REQUEST, "Escribe tu nombre") }
                val avatar = b.optString("avatar").takeIf { it.isNotBlank() }?.substringAfter("base64,")
                    ?.decodeBase64()?.toByteArray()?.takeIf { it.size in 100..MAX_AVATAR }
                // Si el mismo dispositivo vuelve a entrar con su token, se reutiliza
                val old = member(b.optString("t").ifBlank { null })
                val token = old?.let { members.entries.first { e -> e.value === it }.key } ?: UUID.randomUUID().toString()
                if (old == null && members.size + 1 >= MAX_MEMBERS) return err(Response.Status.FORBIDDEN, "La Pachanga está llena ($MAX_MEMBERS personas)")
                val taste = b.optJSONArray("taste")?.let { a -> (0 until minOf(a.length(), 10)).map { a.optString(it) }.filter { it.matches(Regex("[A-Za-z0-9_-]{11}")) } }.orEmpty()
                val m = Member(old?.id ?: UUID.randomUUID().toString().take(8), name, avatar ?: old?.avatar, b.optBoolean("app"), taste.ifEmpty { old?.taste.orEmpty() })
                members[token] = m
                publishMembers()
                json(Response.Status.OK, JSONObject().put("ok", true).put("token", token).put("you", memberJson(m)))
            }

            path == "/api/state" -> {
                val m = member(q["t"]) ?: return err(Response.Status.UNAUTHORIZED, "Vuelve a entrar a la Pachanga")
                publishMembers()
                val now = engine.now()
                val since = q["r"]?.toLongOrNull() ?: 0
                val rs = synchronized(reactions) { reactions.filter { it.id > since && System.currentTimeMillis() - it.at < 15_000 } }
                json(Response.Status.OK, JSONObject().put("ok", true)
                    .put("room", "Pachanga de ${engine.hostName()}")
                    .put("you", memberJson(m))
                    .put("canSkip", guestsCanControl).put("canControl", guestsCanControl)
                    .put("canReorder", guestsCanReorder).put("canVolume", guestsCanVolume).put("volume", engine.volume().toDouble())
                    .put("now", now?.let { n ->
                        songJson(n.song).put("positionMs", n.positionMs).put("durationMs", n.durationMs).put("playing", n.playing)
                            .put("serverNow", System.currentTimeMillis())
                    } ?: JSONObject.NULL)
                    .put("queue", JSONArray().apply { engine.upcoming(30).forEach { put(songJson(it)) } })
                    .put("members", JSONArray().apply { put(memberJson(null, host = true)); _members.value.forEach { put(memberJson(it)) } })
                    .put("reactions", JSONArray().apply {
                        rs.forEach { put(JSONObject().put("id", it.id).put("emoji", it.emoji).put("name", it.name).put("memberId", it.memberId)) }
                    }))
            }

            path == "/api/search" -> {
                member(q["t"]) ?: return err(Response.Status.UNAUTHORIZED, "Vuelve a entrar a la Pachanga")
                val text = q["q"].orEmpty().trim().take(100)
                if (text.isBlank()) return json(Response.Status.OK, JSONObject().put("ok", true).put("results", JSONArray()))
                val res = engine.search(text).take(25)
                json(Response.Status.OK, JSONObject().put("ok", true).put("results", JSONArray().apply { res.forEach { put(it.toJson().put("artwork", it.artwork)) } }))
            }

            path == "/api/add" && s.method == Method.POST -> {
                val b = body(s)
                val m = member(b.optString("t")) ?: return err(Response.Status.UNAUTHORIZED, "Vuelve a entrar a la Pachanga")
                val song = runCatching { Song.fromJson(b.getJSONObject("song")) }.getOrNull()
                    ?.takeIf { it.id.matches(Regex("[A-Za-z0-9_-]{11}")) } ?: return err(Response.Status.BAD_REQUEST, "Canción inválida")
                val now = System.currentTimeMillis()
                if (now - (lastAdd[m.id] ?: 0) < ADD_COOLDOWN_MS) return err(Response.Status.TOO_MANY_REQUESTS, "Espera un momento")
                val upcoming = engine.upcoming(200)
                if (upcoming.any { it.id == song.id }) return err(Response.Status.CONFLICT, "Esa ya está en la cola")
                if (upcoming.count { addedBy[it.id] == m.id } >= MAX_PENDING_PER_GUEST)
                    return err(Response.Status.TOO_MANY_REQUESTS, "Ya tienes $MAX_PENDING_PER_GUEST canciones en la cola; espera a que suenen")
                lastAdd[m.id] = now
                addedBy[song.id] = m.id
                val pos = engine.add(song, addedBy.keys)
                publishMembers()
                json(Response.Status.OK, JSONObject().put("ok", true).put("position", pos))
            }

            path == "/api/react" && s.method == Method.POST -> {
                val b = body(s)
                val m = member(b.optString("t")) ?: return err(Response.Status.UNAUTHORIZED, "Vuelve a entrar a la Pachanga")
                val e = b.optString("emoji").takeIf { it in EMOJIS } ?: return err(Response.Status.BAD_REQUEST, "Emoji no válido")
                val r = synchronized(reactions) {
                    Reaction(++reactionSeq, e, m.id, m.name).also { reactions.addLast(it); while (reactions.size > 50) reactions.removeFirst() }
                }
                _reactions.tryEmit(r)
                json(Response.Status.OK, JSONObject().put("ok", true))
            }

            path == "/api/skip" && s.method == Method.POST -> {
                member(body(s).optString("t")) ?: return err(Response.Status.UNAUTHORIZED, "Vuelve a entrar a la Pachanga")
                if (!guestsCanControl) return err(Response.Status.FORBIDDEN, "El anfitrión no permite cambiar lo que suena")
                engine.skip()
                json(Response.Status.OK, JSONObject().put("ok", true))
            }

            path == "/api/control" && s.method == Method.POST -> {
                val b = body(s)
                member(b.optString("t")) ?: return err(Response.Status.UNAUTHORIZED, "Vuelve a entrar a la Pachanga")
                if (!guestsCanControl) return err(Response.Status.FORBIDDEN, "El anfitrión no permite cambiar lo que suena")
                val a = b.optString("action").takeIf { it in setOf("play", "pause", "toggle", "next", "prev") } ?: return err(Response.Status.BAD_REQUEST, "Acción no válida")
                engine.control(a)
                json(Response.Status.OK, JSONObject().put("ok", true))
            }

            path == "/api/volume" && s.method == Method.POST -> {
                val b = body(s)
                member(b.optString("t")) ?: return err(Response.Status.UNAUTHORIZED, "Vuelve a entrar a la Pachanga")
                if (!guestsCanVolume) return err(Response.Status.FORBIDDEN, "Sólo el anfitrión controla el volumen")
                engine.setVolume(b.optDouble("v", 1.0).toFloat().coerceIn(0f, 1f))
                json(Response.Status.OK, JSONObject().put("ok", true))
            }

            path == "/api/move" && s.method == Method.POST -> {
                val b = body(s)
                member(b.optString("t")) ?: return err(Response.Status.UNAUTHORIZED, "Vuelve a entrar a la Pachanga")
                if (!guestsCanReorder) return err(Response.Status.FORBIDDEN, "El anfitrión no permite reordenar la cola")
                engine.move(b.optInt("from", -1), b.optInt("to", -1))
                json(Response.Status.OK, JSONObject().put("ok", true))
            }

            path == "/api/remove" && s.method == Method.POST -> {
                val b = body(s)
                val m = member(b.optString("t")) ?: return err(Response.Status.UNAUTHORIZED, "Vuelve a entrar a la Pachanga")
                val id = b.optString("id")
                // Lo tuyo siempre lo puedes quitar; lo de otros, sólo si el anfitrión lo permite
                if (addedBy[id] != m.id && !guestsCanReorder) return err(Response.Status.FORBIDDEN, "Sólo puedes quitar tus canciones")
                engine.remove(id); addedBy.remove(id); publishMembers()
                json(Response.Status.OK, JSONObject().put("ok", true))
            }

            path == "/api/recs" -> {
                member(q["t"]) ?: return err(Response.Status.UNAUTHORIZED, "Vuelve a entrar a la Pachanga")
                val recs = groupRecs()
                json(Response.Status.OK, JSONObject().put("ok", true).put("results", JSONArray().apply {
                    recs.forEach { (song, who) -> put(songJson(song).put("likedBy", JSONArray(who))) }
                }))
            }

            path == "/api/leave" && s.method == Method.POST -> {
                body(s).optString("t").takeIf { it.isNotBlank() }?.let { members.remove(it) }
                publishMembers()
                json(Response.Status.OK, JSONObject().put("ok", true))
            }

            path.startsWith("/api/avatar/") -> {
                val id = path.removePrefix("/api/avatar/")
                val bytes = if (id == HOST_ID) engine.hostAvatar() else members.values.firstOrNull { it.id == id }?.avatar
                bytes?.let { newFixedLengthResponse(Response.Status.OK, "image/jpeg", ByteArrayInputStream(it), it.size.toLong()).withCors() }
                    ?: err(Response.Status.NOT_FOUND, "Sin foto")
            }

            else -> err(Response.Status.NOT_FOUND, "No encontrado")
        }
    }

    /** "Recomendaciones del grupo": mezcla lo que le gusta a cada quien; se recalcula al entrar/salir gente. */
    @Synchronized fun groupRecs(): List<Pair<Song, List<String>>> {
        val seeds = LinkedHashMap<String, List<String>>()
        if (hostTaste.isNotEmpty()) seeds[engine.hostName()] = hostTaste
        members.values.filter { it.taste.isNotEmpty() }.forEach { seeds[it.name] = it.taste }
        val key = seeds.entries.joinToString { it.key + it.value.size }
        val now = System.currentTimeMillis()
        recsCache?.let { (t, v) -> if (key == recsKey && now - t < 5 * 60_000) return filterQueued(v) }
        val r = runCatching { engine.recommend(seeds) }.getOrDefault(emptyList())
        recsCache = now to r; recsKey = key
        return filterQueued(r)
    }

    private fun filterQueued(v: List<Pair<Song, List<String>>>): List<Pair<Song, List<String>>> {
        val queued = engine.upcoming(200).map { it.id }.toSet() + listOfNotNull(engine.now()?.song?.id)
        return v.filter { it.first.id !in queued }.take(30)
    }

    /** El anfitrión saca a alguien. */
    fun kick(memberId: String) {
        members.entries.removeIf { it.value.id == memberId }
        publishMembers()
    }

    /** Reacción del propio anfitrión (desde la app). */
    fun hostReact(emoji: String) {
        val r = synchronized(reactions) { Reaction(++reactionSeq, emoji, HOST_ID, engine.hostName()).also { reactions.addLast(it) } }
        _reactions.tryEmit(r)
    }
}
