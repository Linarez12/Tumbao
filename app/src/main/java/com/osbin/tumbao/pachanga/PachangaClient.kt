package com.osbin.tumbao.pachanga

import com.osbin.tumbao.data.Song
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okio.ByteString.Companion.toByteString
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class GuestMember(val id: String, val name: String, val avatarUrl: String?, val host: Boolean, val app: Boolean)
data class GuestSong(val song: Song, val addedBy: GuestMember?)
data class GuestReaction(val id: Long, val emoji: String, val name: String, val memberId: String)
data class RoomState(
    val room: String, val you: GuestMember, val canSkip: Boolean,
    val canReorder: Boolean = false, val canVolume: Boolean = false, val volume: Float = 1f,
    val now: GuestSong?, val positionMs: Long, val durationMs: Long, val playing: Boolean,
    val queue: List<GuestSong>, val members: List<GuestMember>, val reactions: List<GuestReaction>,
    val receivedAt: Long = System.currentTimeMillis(),
    /** Cuándo tomó el anfitrión la posición, en el reloj de ESTE teléfono (descontada la mitad del viaje). */
    val sampledAt: Long = receivedAt,
)

class PachangaException(msg: String) : Exception(msg)

/** Cliente de la Pachanga para invitados que tienen Tumbao (habla con la misma API que la página web). */
class PachangaClient(http: OkHttpClient, link: String) {
    private val http = http.newBuilder().connectTimeout(5, TimeUnit.SECONDS).readTimeout(10, TimeUnit.SECONDS).build()
    val base: String
    val pin: String
    var token: String? = null
        private set
    private var lastReaction = 0L

    init {
        val fixed = if (link.startsWith("http")) link.trim() else "http://${link.trim()}"
        val url = fixed.toHttpUrlOrNull() ?: throw PachangaException("Ese código QR no es de una Pachanga")
        base = "${url.scheme}://${url.host}:${url.port}"
        pin = url.queryParameter("c").orEmpty()
    }

    private fun call(path: String, body: JSONObject? = null): JSONObject {
        val b = Request.Builder().url(base + path)
        if (body != null) b.post(body.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
        val res = try { http.newCall(b.build()).execute() } catch (e: Exception) {
            throw PachangaException("No encuentro la Pachanga. ¿Estás en la misma red Wi-Fi que el anfitrión?")
        }
        res.use {
            val j = runCatching { JSONObject(it.body!!.string()) }.getOrDefault(JSONObject())
            if (!it.isSuccessful || !j.optBoolean("ok")) throw PachangaException(j.optString("error", "Error ${it.code}"))
            return j
        }
    }

    fun info(): Pair<String, String> = call("/api/info?c=$pin").let { it.getString("room") to it.getJSONObject("host").getString("name") }

    fun join(name: String, avatar: ByteArray?, taste: List<String> = emptyList()) {
        val b = JSONObject().put("c", pin).put("name", name).put("app", true).put("taste", org.json.JSONArray(taste))
        avatar?.takeIf { it.size < 240_000 }?.let { b.put("avatar", it.toByteString().base64()) }
        token = call("/api/join", b).getString("token")
    }

    private fun member(o: JSONObject?) = o?.let {
        GuestMember(it.getString("id"), it.optString("name"), it.optString("avatar").takeIf { a -> !it.isNull("avatar") && a.isNotBlank() }?.let { a -> base + a },
            it.optBoolean("host"), it.optBoolean("app"))
    }

    private fun gsong(o: JSONObject) = GuestSong(Song.fromJson(o), member(o.optJSONObject("addedBy")))

    fun state(): RoomState {
        val sentAt = System.currentTimeMillis()
        val j = call("/api/state?t=$token&r=$lastReaction")
        val now = j.optJSONObject("now")
        val reactions = j.getJSONArray("reactions").let { a -> (0 until a.length()).map { a.getJSONObject(it) } }
            .map { GuestReaction(it.getLong("id"), it.getString("emoji"), it.getString("name"), it.getString("memberId")) }
        reactions.maxOfOrNull { it.id }?.let { lastReaction = maxOf(lastReaction, it) }
        return RoomState(
            room = j.getString("room"), you = member(j.getJSONObject("you"))!!, canSkip = j.optBoolean("canSkip"),
            canReorder = j.optBoolean("canReorder"), canVolume = j.optBoolean("canVolume"), volume = j.optDouble("volume", 1.0).toFloat(),
            now = now?.let { gsong(it) }, positionMs = now?.optLong("positionMs") ?: 0, durationMs = now?.optLong("durationMs") ?: 0,
            sampledAt = System.currentTimeMillis() - (System.currentTimeMillis() - sentAt) / 2,
            playing = now?.optBoolean("playing") ?: false,
            queue = j.getJSONArray("queue").let { a -> (0 until a.length()).map { gsong(a.getJSONObject(it)) } },
            members = j.getJSONArray("members").let { a -> (0 until a.length()).mapNotNull { member(a.getJSONObject(it)) } },
            reactions = reactions,
        )
    }

    fun add(song: Song): Int = call("/api/add", JSONObject().put("t", token).put("song", song.toJson())).optInt("position")
    fun react(emoji: String) { call("/api/react", JSONObject().put("t", token).put("emoji", emoji)) }
    fun skip() { call("/api/skip", JSONObject().put("t", token)) }
    fun control(action: String) { call("/api/control", JSONObject().put("t", token).put("action", action)) }
    fun setVolume(v: Float) { call("/api/volume", JSONObject().put("t", token).put("v", v.toDouble())) }
    fun move(from: Int, to: Int) { call("/api/move", JSONObject().put("t", token).put("from", from).put("to", to)) }
    fun remove(id: String) { call("/api/remove", JSONObject().put("t", token).put("id", id)) }
    fun recs(): List<Pair<Song, List<String>>> = call("/api/recs?t=$token").getJSONArray("results").let { a ->
        (0 until a.length()).map { a.getJSONObject(it) }.map { o -> Song.fromJson(o) to o.optJSONArray("likedBy").let { w -> (0 until (w?.length() ?: 0)).map { w!!.getString(it) } } }
    }
    fun leave() { runCatching { call("/api/leave", JSONObject().put("t", token)) } }
}
