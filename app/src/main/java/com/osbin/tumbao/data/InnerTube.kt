package com.osbin.tumbao.data

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

/**
 * Cliente mínimo de la API interna de YouTube Music (InnerTube, cliente WEB_REMIX),
 * igual que lo hacen Mochy / RiMusic / InnerTune. Sólo metadatos: búsqueda y radio.
 * El audio lo resuelve NewPipeExtractor (ver StreamResolver).
 */
class InnerTube(
    private val http: OkHttpClient,
    private val hl: String = "es",
    private val gl: String = "GT",
) {
    private val base = "https://music.youtube.com/youtubei/v1"
    private val clientVersion = "1.20251201.01.00"

    internal fun post(endpoint: String, body: JSONObject): JSONObject {
        body.put(
            "context", JSONObject().put(
                "client", JSONObject()
                    .put("clientName", "WEB_REMIX")
                    .put("clientVersion", clientVersion)
                    .put("hl", hl).put("gl", gl)
            )
        )
        val req = Request.Builder()
            .url("$base/$endpoint?prettyPrint=false")
            .header("Origin", "https://music.youtube.com")
            .header("Referer", "https://music.youtube.com/")
            .header("User-Agent", USER_AGENT)
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .build()
        http.newCall(req).execute().use { res ->
            val text = res.body?.string().orEmpty()
            if (!res.isSuccessful) error("InnerTube $endpoint HTTP ${res.code}")
            return JSONObject(text)
        }
    }

    /** Busca canciones. Primero con el filtro "Canciones"; si no trae nada, búsqueda general. */
    fun search(query: String): List<Song> {
        val filtered = runCatching {
            parseSearch(post("search", JSONObject().put("query", query).put("params", SONGS_PARAMS)))
        }.getOrDefault(emptyList())
        if (filtered.size >= 5) return filtered
        val general = parseSearch(post("search", JSONObject().put("query", query)))
        return (filtered + general).distinctBy { it.id }
    }

    /** Radio / "siguiente" de YouTube Music a partir de una canción (hasta ~50 temas). */
    fun radio(videoId: String): List<Song> {
        val res = post(
            "next", JSONObject()
                .put("videoId", videoId)
                .put("playlistId", "RDAMVM$videoId")
                .put("isAudioOnly", true)
        )
        return findAll(res, "playlistPanelVideoRenderer").mapNotNull { r ->
            val id = r.optString("videoId").ifBlank { return@mapNotNull null }
            val byline = runsText(r.optJSONObject("longBylineText"))
            Song(
                id = id,
                title = runsText(r.optJSONObject("title")),
                artist = byline.split(" • ").firstOrNull()?.trim().orEmpty(),
                thumbnail = lastThumb(r.optJSONObject("thumbnail")),
                durationSec = parseDuration(runsText(r.optJSONObject("lengthText"))),
            )
        }.distinctBy { it.id }
    }

    data class ChartArtist(val name: String, val thumbnail: String, val browseId: String? = null)
    data class Charts(val playlists: List<Pair<String, String>>, val artists: List<ChartArtist>)

    /** Listas de éxitos de YouTube Music para un país (tendencias, más populares, artistas principales). */
    fun charts(country: String = gl): Charts {
        val res = post("browse", JSONObject().put("browseId", "FEmusic_charts")
            .put("formData", JSONObject().put("selectedValues", JSONArray().put(country))))
        val playlists = mutableListOf<Pair<String, String>>()
        val artists = mutableListOf<ChartArtist>()
        for (shelf in findAll(res, "musicCarouselShelfRenderer")) {
            val items = shelf.optJSONArray("contents") ?: continue
            for (i in 0 until items.length()) {
                val it = items.optJSONObject(i) ?: continue
                it.optJSONObject("musicTwoRowItemRenderer")?.let { r ->
                    val id = findAll(r, "browseEndpoint").map { b -> b.optString("browseId") }.firstOrNull { b -> b.startsWith("VL") }
                    if (id != null) playlists += runsText(r.optJSONObject("title")) to id.removePrefix("VL")
                }
                it.optJSONObject("musicResponsiveListItemRenderer")?.let { r ->
                    val cols = r.optJSONArray("flexColumns") ?: return@let
                    val name = runsText(col(cols, 0))
                    if (name.isNotBlank()) artists += ChartArtist(name, lastThumb(r.optJSONObject("thumbnail")?.optJSONObject("musicThumbnailRenderer")),
                        r.optJSONObject("navigationEndpoint")?.optJSONObject("browseEndpoint")?.optString("browseId")?.takeIf { b -> b.startsWith("UC") })
                }
            }
        }
        return Charts(playlists, artists)
    }

    /** Canciones de una playlist de YouTube Music (primera página, ~100). */
    fun playlistSongs(playlistId: String): List<Song> =
        parseSearch(post("browse", JSONObject().put("browseId", "VL" + playlistId.removePrefix("VL"))))

    /** Autocompletado de la barra de búsqueda. */
    fun suggestions(query: String): List<String> = runCatching {
        val res = post("music/get_search_suggestions", JSONObject().put("input", query))
        findAll(res, "searchSuggestionRenderer").map { runsText(it.optJSONObject("suggestion")) }
            .filter { it.isNotBlank() }
    }.getOrDefault(emptyList())

    internal fun parseSearch(res: JSONObject): List<Song> {
        val out = mutableListOf<Song>()
        for (r in findAll(res, "musicResponsiveListItemRenderer")) {
            val id = r.optJSONObject("playlistItemData")?.optString("videoId")
                ?.ifBlank { null } ?: continue
            val cols = r.optJSONArray("flexColumns") ?: continue
            val title = runsText(col(cols, 0))
            val parts = runsText(col(cols, 1)).split(" • ").map { it.trim() }.filter { it.isNotEmpty() }
            // Saltar episodios de podcast
            if (parts.firstOrNull()?.lowercase() in setOf("episodio", "episode")) continue
            val hasType = parts.size >= 2 && parts[0].lowercase() in TYPE_WORDS
            val artist = (if (hasType) parts.getOrNull(1) else parts.getOrNull(0)).orEmpty()
            val dur = parts.lastOrNull { it.matches(Regex("\\d+(:\\d{2})+")) }
                ?: r.optJSONArray("fixedColumns")?.optJSONObject(0)?.optJSONObject("musicResponsiveListItemFixedColumnRenderer")
                    ?.optJSONObject("text")?.let { runsText(it) }?.takeIf { it.matches(Regex("\\d+(:\\d{2})+")) }
            out += Song(
                id = id,
                title = title,
                artist = artist,
                thumbnail = lastThumb(r.optJSONObject("thumbnail")?.optJSONObject("musicThumbnailRenderer")),
                durationSec = parseDuration(dur),
            )
        }
        return out.distinctBy { it.id }
    }

    internal fun col(cols: JSONArray, i: Int): JSONObject? =
        cols.optJSONObject(i)?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")?.optJSONObject("text")

    companion object {
        const val USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:128.0) Gecko/20100101 Firefox/128.0"
        const val SONGS_PARAMS = "EgWKAQIIAWoMEA4QChADEAQQCRAF"
        private val TYPE_WORDS = setOf("canción", "song", "vídeo", "video", "sencillo", "single")

        fun runsText(o: JSONObject?): String {
            val runs = o?.optJSONArray("runs") ?: return o?.optString("simpleText").orEmpty()
            return buildString { for (i in 0 until runs.length()) append(runs.optJSONObject(i)?.optString("text")) }
        }

        fun lastThumb(o: JSONObject?): String {
            val arr = o?.optJSONObject("thumbnail")?.optJSONArray("thumbnails")
                ?: o?.optJSONArray("thumbnails") ?: return ""
            return arr.optJSONObject(arr.length() - 1)?.optString("url").orEmpty()
        }

        fun findAll(root: Any?, key: String, acc: MutableList<JSONObject> = mutableListOf()): List<JSONObject> {
            when (root) {
                is JSONObject -> for (k in root.keys()) {
                    val v = root.opt(k)
                    if (k == key && v is JSONObject) acc += v
                    findAll(v, key, acc)
                }
                is JSONArray -> for (i in 0 until root.length()) findAll(root.opt(i), key, acc)
            }
            return acc
        }
    }
}
