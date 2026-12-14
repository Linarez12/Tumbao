package com.osbin.tumbao.data

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.playlist.PlaylistInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import java.text.Normalizer
import java.util.concurrent.atomic.AtomicInteger

enum class ImportSource(val label: String, val color: Long) {
    Spotify("Spotify", 0xFF1DB954),
    AppleMusic("Apple Music", 0xFFFA2D48),
    Deezer("Deezer", 0xFFA238FF),
    YouTube("YouTube Music", 0xFFFF0033),
    Csv("Archivo CSV", 0xFF8E8E93),
}

data class ImportTrack(val title: String, val artist: String, val durationMs: Long? = null, val album: String? = null) {
    val label get() = if (artist.isBlank()) title else "$title — $artist"
}

data class ImportedList(
    val name: String,
    val source: ImportSource,
    val url: String?,
    val cover: String? = null,
    val owner: String? = null,
    val tracks: List<ImportTrack> = emptyList(),
    /** Para YouTube no hace falta buscar: ya son canciones reproducibles. */
    val direct: List<Song>? = null,
    val warnings: List<String> = emptyList(),
) {
    val count get() = direct?.size ?: tracks.size
}

data class MatchResult(val found: List<Song>, val missing: List<ImportTrack>)

class ImportException(msg: String) : Exception(msg)

/**
 * Importa playlists públicas desde enlaces de Spotify, Apple Music, Deezer y YouTube (Music),
 * o desde un CSV (por ejemplo exportado con exportify.net), y busca cada canción en YouTube Music.
 * Sólo lee páginas públicas: no pide tu cuenta de esos servicios.
 */
class PlaylistImporter(private val http: OkHttpClient, private val innerTube: InnerTube) {

    private val browserUa = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/136.0.0.0 Safari/537.36"

    private val spotifyRx = Regex("""open\.spotify\.com/(?:intl-[a-zA-Z-]+/)?(?:embed/)?(?:user/[^/?#]+/)?(playlist|album|track)/([A-Za-z0-9]{22})""")
    private val spotifyUriRx = Regex("""spotify:(playlist|album|track):([A-Za-z0-9]{22})""")
    private val appleRx = Regex("""music\.apple\.com/(?:([a-zA-Z]{2})/)?(playlist|album|song)/(?:[^/?#]+/)?(pl\.[A-Za-z0-9._-]+|\d+)""")
    private val deezerRx = Regex("""deezer\.com/(?:[a-zA-Z]{2}/)?(playlist|album|track)/(\d+)""")
    private val ytListRx = Regex("""[?&]list=([A-Za-z0-9_-]+)""")
    private val ytVideoRx = Regex("""(?:youtube\.com/watch\?(?:.*&)?v=|youtu\.be/|music\.youtube\.com/watch\?(?:.*&)?v=)([A-Za-z0-9_-]{11})""")

    fun detect(text: String): ImportSource? {
        val t = text.lowercase()
        return when {
            "spotify" in t || "spoti.fi" in t -> ImportSource.Spotify
            "music.apple.com" in t || "apple.co/" in t -> ImportSource.AppleMusic
            "deezer" in t || "dzr.page.link" in t -> ImportSource.Deezer
            "youtube.com" in t || "youtu.be" in t -> ImportSource.YouTube
            else -> null
        }
    }

    /** Saca el primer enlace de un texto compartido ("Escucha esta playlist https://…"). */
    fun extractUrl(text: String): String? = Regex("""https?://\S+""").find(text)?.value?.trimEnd('.', ',', ')', '"', '\'')
        ?: spotifyUriRx.find(text)?.value

    /** Bloqueante: llamar desde Dispatchers.IO. */
    fun fetch(input: String): ImportedList {
        val raw = extractUrl(input) ?: throw ImportException("Pega un enlace de Spotify, Apple Music, Deezer o YouTube Music.")
        val url = resolveShortLink(raw)
        return when (detect(url)) {
            ImportSource.Spotify -> spotify(url)
            ImportSource.AppleMusic -> apple(url)
            ImportSource.Deezer -> deezer(url)
            ImportSource.YouTube -> youtube(url)
            else -> throw ImportException("Ese enlace no es de Spotify, Apple Music, Deezer ni YouTube Music.")
        }
    }

    private fun get(url: String): String {
        val req = Request.Builder().url(url).header("User-Agent", browserUa).header("Accept-Language", "es-419,es;q=0.9,en;q=0.8").build()
        http.newCall(req).execute().use { res ->
            if (res.code == 404) throw ImportException("No existe o es privada (404).")
            if (!res.isSuccessful) throw ImportException("El servicio respondió ${res.code}.")
            return res.body?.string().orEmpty()
        }
    }

    /** spotify.link, apple.co, dzr.page.link… → enlace largo. */
    private fun resolveShortLink(url: String): String {
        if (spotifyRx.containsMatchIn(url) || spotifyUriRx.containsMatchIn(url) || appleRx.containsMatchIn(url) ||
            deezerRx.containsMatchIn(url) || "youtu" in url) return url
        return runCatching {
            val req = Request.Builder().url(url).header("User-Agent", browserUa).build()
            http.newCall(req).execute().use { res ->
                val final = res.request.url.toString()
                if (final != url && detect(final) != null && (spotifyRx.containsMatchIn(final) || appleRx.containsMatchIn(final) || deezerRx.containsMatchIn(final))) return final
                val body = res.body?.string().orEmpty()
                (spotifyRx.find(body) ?: appleRx.find(body) ?: deezerRx.find(body))?.let { "https://" + it.value } ?: final
            }
        }.getOrDefault(url)
    }

    // ------------------------- Spotify -------------------------
    private fun spotify(url: String): ImportedList {
        val m = spotifyRx.find(url) ?: spotifyUriRx.find(url) ?: throw ImportException("Pega un enlace de playlist, álbum o canción de Spotify.")
        val (type, id) = m.destructured
        val html = get("https://open.spotify.com/embed/$type/$id")
        val next = Regex("""<script[^>]*id="__NEXT_DATA__"[^>]*>(.*?)</script>""", RegexOption.DOT_MATCHES_ALL).find(html)?.groupValues?.get(1)
            ?: throw ImportException("Spotify no devolvió la lista. ¿Es pública?")
        val entity = JSONObject(next).optJSONObject("props")?.optJSONObject("pageProps")?.optJSONObject("state")
            ?.optJSONObject("data")?.optJSONObject("entity") ?: throw ImportException("Spotify cambió su página; no pude leer la lista.")
        val name = entity.optString("name").ifBlank { entity.optString("title", "Spotify") }
        val cover = entity.optJSONObject("coverArt")?.optJSONArray("sources")?.let { a ->
            (0 until a.length()).map { a.getJSONObject(it) }.maxByOrNull { it.optInt("width") }?.optString("url")
        } ?: entity.optJSONObject("visualIdentity")?.optJSONArray("image")?.let { a ->
            (0 until a.length()).map { a.getJSONObject(it) }.maxByOrNull { it.optInt("maxWidth") }?.optString("url")
        }
        val owner = entity.optString("subtitle").replace(' ', ' ').ifBlank { null }
        val tracks = if (type == "track") {
            val artists = entity.optJSONArray("artists")?.let { a -> (0 until a.length()).joinToString(", ") { a.getJSONObject(it).optString("name") } }
            listOf(ImportTrack(name, artists ?: owner.orEmpty(), entity.optLong("duration").takeIf { it > 0 }))
        } else {
            val list = entity.optJSONArray("trackList") ?: JSONArray()
            (0 until list.length()).mapNotNull { i ->
                val t = list.getJSONObject(i)
                val title = t.optString("title").ifBlank { return@mapNotNull null }
                ImportTrack(title, t.optString("subtitle").replace(' ', ' '), t.optLong("duration").takeIf { it > 0 }, if (type == "album") name else null)
            }
        }
        if (tracks.isEmpty()) throw ImportException("Esa lista de Spotify está vacía o es privada.")
        val warn = if (type == "playlist" && tracks.size >= 100)
            listOf("Spotify sólo comparte las primeras 100 canciones en enlaces públicos. Para la lista completa expórtala como CSV en exportify.net e impórtala aquí.")
        else emptyList()
        return ImportedList(name, ImportSource.Spotify, "https://open.spotify.com/$type/$id", cover, owner, tracks, warnings = warn)
    }

    // ------------------------- Apple Music -------------------------
    private fun apple(url: String): ImportedList {
        val m = appleRx.find(url) ?: throw ImportException("Pega un enlace de playlist, álbum o canción de Apple Music.")
        val storefront = m.groupValues[1].lowercase().ifBlank { null }
        val type = m.groupValues[2]
        val id = m.groupValues[3]
        var last: Exception? = null
        for (sf in listOfNotNull(storefront, "us", "mx", "es").distinct()) {
            try {
                val page = if (sf == storefront) url.substringBefore('#') else "https://music.apple.com/$sf/$type/$id"
                return parseApple(get(page), type).copy(url = page)
            } catch (e: Exception) { last = e }
        }
        throw (last as? ImportException) ?: ImportException("No pude abrir esa lista de Apple Music. ¿Es pública?")
    }

    internal fun parseApple(html: String, type: String): ImportedList {
        val data = Regex("""<script[^>]*id="serialized-server-data"[^>]*>(.*?)</script>""", RegexOption.DOT_MATCHES_ALL).find(html)?.groupValues?.get(1)
            ?: throw ImportException("Apple Music no incluyó las canciones en la página.")
        val root: Any = if (data.trimStart().startsWith("[")) JSONArray(data) else JSONObject(data)
        val pageData = when (root) {
            is JSONObject -> root.optJSONArray("data")?.optJSONObject(0)?.optJSONObject("data")
            is JSONArray -> root.optJSONObject(0)?.optJSONObject("data")
            else -> null
        } ?: throw ImportException("Esa lista de Apple Music es privada o no existe.")
        val sections = pageData.optJSONArray("sections") ?: JSONArray()
        val secs = (0 until sections.length()).mapNotNull { sections.optJSONObject(it) }
        val header = secs.firstOrNull { it.optString("itemKind") in setOf("containerDetailHeaderLockup", "songDetailHeaderLockup") }
            ?.optJSONArray("items")?.optJSONObject(0)
        val name = header?.optString("title").orEmpty().ifBlank { "Apple Music" }
        val owner = header?.optJSONArray("subtitleLinks")?.optJSONObject(0)?.optString("title")
        val cover = header?.optJSONObject("artwork")?.optJSONObject("dictionary")?.optString("url")
            ?.replace("{w}", "600")?.replace("{h}", "600")?.replace("{c}", "bb")?.replace("{f}", "jpg")
        val tracks = secs.filter { it.optString("itemKind") in setOf("trackLockup", "songLockup", "musicTrackLockup") }
            .flatMap { s -> s.optJSONArray("items")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) } } ?: emptyList() }
            .mapNotNull { o ->
                val title = o.optString("title").ifBlank { return@mapNotNull null }
                val artist = o.optString("artistName").ifBlank {
                    o.optJSONArray("subtitleLinks")?.let { a -> (0 until a.length()).joinToString(", ") { a.getJSONObject(it).optString("title") } }.orEmpty()
                }.ifBlank { owner.orEmpty() }
                ImportTrack(title, artist, o.optLong("duration").takeIf { it > 0 }, if (type == "album") name else null)
            }
        if (tracks.isEmpty()) throw ImportException("Esa lista de Apple Music no tiene canciones que pueda leer.")
        val declared = header?.optInt("trackCount") ?: 0
        val warn = if (declared > tracks.size) listOf("Apple Music sólo mostró ${tracks.size} de $declared canciones en su página pública.") else emptyList()
        return ImportedList(name, ImportSource.AppleMusic, null, cover, owner, tracks, warnings = warn)
    }

    // ------------------------- Deezer -------------------------
    private fun deezer(url: String): ImportedList {
        val m = deezerRx.find(url) ?: throw ImportException("Pega un enlace de playlist, álbum o canción de Deezer.")
        val (type, id) = m.destructured
        val info = JSONObject(get("https://api.deezer.com/$type/$id"))
        info.optJSONObject("error")?.let { throw ImportException("Deezer: ${it.optString("message", "no encontrada")}") }
        if (type == "track") {
            val t = ImportTrack(info.optString("title"), info.optJSONObject("artist")?.optString("name").orEmpty(), info.optLong("duration") * 1000)
            return ImportedList(t.title, ImportSource.Deezer, url, info.optJSONObject("album")?.optString("cover_xl"), t.artist, listOf(t))
        }
        val name = info.optString("title", "Deezer")
        val tracks = mutableListOf<ImportTrack>()
        var next: String? = "https://api.deezer.com/$type/$id/tracks?limit=100"
        var pages = 0
        while (next != null && pages++ < 50) {
            val page = JSONObject(get(next))
            val arr = page.optJSONArray("data") ?: JSONArray()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                tracks += ImportTrack(o.optString("title"), o.optJSONObject("artist")?.optString("name").orEmpty(),
                    o.optLong("duration") * 1000, o.optJSONObject("album")?.optString("title"))
            }
            next = page.optString("next").takeIf { it.startsWith("https://api.deezer.com/") }
        }
        if (tracks.isEmpty()) throw ImportException("Esa lista de Deezer está vacía.")
        return ImportedList(name, ImportSource.Deezer, "https://www.deezer.com/$type/$id",
            info.optString("picture_xl").ifBlank { info.optString("cover_xl") }.ifBlank { null },
            info.optJSONObject("creator")?.optString("name") ?: info.optJSONObject("artist")?.optString("name"), tracks)
    }

    // ------------------------- YouTube / YouTube Music -------------------------
    private fun youtube(url: String): ImportedList {
        ytListRx.find(url)?.groupValues?.get(1)?.let { listId ->
            val yt = ServiceList.YouTube
            val info = PlaylistInfo.getInfo(yt, "https://www.youtube.com/playlist?list=$listId")
            val items = info.relatedItems.toMutableList()
            var page: Page? = info.nextPage
            var n = 0
            while (page != null && n++ < 40) {
                val more = PlaylistInfo.getMoreItems(yt, info.url, page)
                items += more.items
                page = more.nextPage
            }
            val songs = items.filterIsInstance<StreamInfoItem>().map {
                Song(
                    id = it.url.substringAfter("v=").substringBefore("&"),
                    title = it.name,
                    artist = it.uploaderName.orEmpty().removeSuffix(" - Topic"),
                    thumbnail = it.thumbnails.maxByOrNull { t -> t.height }?.url.orEmpty(),
                    durationSec = it.duration,
                )
            }.distinctBy { it.id }
            if (songs.isEmpty()) throw ImportException("Esa playlist de YouTube está vacía o es privada.")
            return ImportedList(info.name.ifBlank { "Playlist de YouTube" }, ImportSource.YouTube, url,
                songs.first().artwork, info.uploaderName, direct = songs)
        }
        ytVideoRx.find(url)?.groupValues?.get(1)?.let { vid ->
            val radio = innerTube.radio(vid)
            val song = radio.firstOrNull { it.id == vid } ?: throw ImportException("No encontré ese video.")
            return ImportedList(song.title, ImportSource.YouTube, url, song.artwork, song.artist, direct = listOf(song))
        }
        throw ImportException("Pega el enlace de una playlist de YouTube o YouTube Music (debe tener list=…).")
    }

    // ------------------------- CSV -------------------------
    fun parseCsv(content: String, fileName: String): ImportedList {
        val rows = csvRows(content.removePrefix("﻿"))
        if (rows.isEmpty()) throw ImportException("El archivo está vacío.")
        val head = rows.first().map { norm(it) }
        fun col(vararg names: String) = head.indexOfFirst { h -> names.any { h == it || h.startsWith(it) } }
        var ti = col("track name", "title", "titulo", "cancion", "song", "name", "nombre")
        var ai = col("artist name", "artist", "artista", "artists", "artistas")
        val di = col("duration ms", "duration", "duracion")
        val bi = col("album name", "album")
        val body = if (ti >= 0) rows.drop(1) else rows.also { ti = 0; ai = 1 }
        val tracks = body.mapNotNull { r ->
            val title = r.getOrNull(ti)?.trim().orEmpty().ifBlank { return@mapNotNull null }
            ImportTrack(title, r.getOrNull(ai)?.replace(";", ", ")?.trim().orEmpty(), r.getOrNull(di)?.trim()?.toLongOrNull(), r.getOrNull(bi))
        }
        if (tracks.isEmpty()) throw ImportException("No encontré canciones en el CSV (necesita columnas de título y artista).")
        return ImportedList(fileName.substringBeforeLast('.').ifBlank { "Playlist importada" }, ImportSource.Csv, null, tracks = tracks)
    }

    private fun csvRows(text: String): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        val sep = if (text.lineSequence().firstOrNull()?.count { it == ';' } ?: 0 > (text.lineSequence().firstOrNull()?.count { it == ',' } ?: 0)) ';' else ','
        var row = mutableListOf<String>(); val cell = StringBuilder(); var q = false; var i = 0
        while (i < text.length) {
            val c = text[i]
            when {
                q && c == '"' && text.getOrNull(i + 1) == '"' -> { cell.append('"'); i++ }
                c == '"' -> q = !q
                !q && c == sep -> { row += cell.toString(); cell.clear() }
                !q && (c == '\n' || c == '\r') -> {
                    if (c == '\r' && text.getOrNull(i + 1) == '\n') i++
                    row += cell.toString(); cell.clear()
                    if (row.any { it.isNotBlank() }) rows += row
                    row = mutableListOf()
                }
                else -> cell.append(c)
            }
            i++
        }
        row += cell.toString(); if (row.any { it.isNotBlank() }) rows += row
        return rows
    }

    // ------------------------- Emparejar con YouTube Music -------------------------
    suspend fun match(tracks: List<ImportTrack>, onProgress: (done: Int, total: Int) -> Unit): MatchResult = coroutineScope {
        val sem = Semaphore(4)
        val done = AtomicInteger(0)
        val results = tracks.map { t ->
            async(kotlinx.coroutines.Dispatchers.IO) {
                sem.withPermit {
                    val s = runCatching { best(t) }.getOrNull()
                    onProgress(done.incrementAndGet(), tracks.size)
                    t to s
                }
            }
        }.awaitAll()
        MatchResult(results.mapNotNull { it.second }.distinctBy { it.id }, results.filter { it.second == null }.map { it.first })
    }

    private fun best(t: ImportTrack): Song? {
        val mainArtist = t.artist.split(",", " & ", " feat").first().trim()
        val candidates = innerTube.search("${cleanTitle(t.title)} $mainArtist").take(8)
        val scored = candidates.map { it to score(t, it) }.maxByOrNull { it.second } ?: return null
        return scored.first.takeIf { scored.second >= 0.5 && titleScore(t, it = scored.first) >= 0.5 }
    }

    private fun titleScore(t: ImportTrack, it: Song): Double {
        val want = tokens(cleanTitle(t.title)); val got = tokens(cleanTitle(it.title))
        return if (want.isEmpty()) 0.0 else want.count { w -> w in got }.toDouble() / want.size
    }

    internal fun score(t: ImportTrack, s: Song): Double {
        val gotTitle = tokens(cleanTitle(s.title))
        val title = titleScore(t, s)
        val artistTokens = tokens(t.artist)
        val gotArtist = tokens(s.artist) + gotTitle
        val artist = if (artistTokens.isEmpty()) 0.5 else artistTokens.count { it in gotArtist }.toDouble() / artistTokens.size
        val dur = if (t.durationMs == null) 0.5 else if (s.durationSec <= 0) 0.3 else {
            val diff = kotlin.math.abs(t.durationMs / 1000 - s.durationSec)
            when { diff <= 3 -> 1.0; diff <= 10 -> 0.7; diff <= 30 -> 0.3; else -> 0.0 }
        }
        val penalty = if (Regex("live|en vivo|cover|karaoke|instrumental|remix|sped up|slowed").containsMatchIn(norm(s.title)) &&
            !Regex("live|en vivo|cover|karaoke|instrumental|remix|sped up|slowed").containsMatchIn(norm(t.title))) 0.15 else 0.0
        return 0.55 * title + 0.3 * artist + 0.15 * dur - penalty
    }

    companion object {
        fun norm(s: String): String = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "").replace(Regex("[^a-z0-9ñ ]"), " ").replace(Regex("\\s+"), " ").trim()

        fun cleanTitle(s: String): String = s
            .replace(Regex("""\s*[(\[](?:feat|ft|with|con|prod)[^)\]]*[)\]]""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\s*-\s*(?:\d{4}\s*)?(?:remaster(?:ed)?|remasterizad[oa]|versión|version|edit|radio edit).*$""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\s*[(\[](?:official|oficial|video|audio|lyric|letra|visualizer)[^)\]]*[)\]]""", RegexOption.IGNORE_CASE), "")
            .trim()

        private val STOP = setOf("the", "a", "el", "la", "los", "las", "de", "y", "and", "feat", "ft", "official", "video", "audio", "oficial", "topic",
            "que", "no", "es", "en", "mi", "tu", "me", "te", "lo", "un", "una", "of", "to", "in", "my", "you")
        fun tokens(s: String) = norm(s).split(' ').filter { it.length > 1 && it !in STOP }.toSet()
    }
}
