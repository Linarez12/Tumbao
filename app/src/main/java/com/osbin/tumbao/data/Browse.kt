package com.osbin.tumbao.data

import com.osbin.tumbao.data.InnerTube.Companion.findAll
import com.osbin.tumbao.data.InnerTube.Companion.lastThumb
import com.osbin.tumbao.data.InnerTube.Companion.runsText
import org.json.JSONArray
import org.json.JSONObject

enum class ItemKind { Song, Video, Album, Artist, Playlist }

/** Elemento navegable de YouTube Music (artista, álbum, playlist o video). */
data class BrowseItem(
    val title: String,
    val subtitle: String,
    val thumbnail: String,
    val kind: ItemKind,
    val browseId: String? = null,
    val videoId: String? = null,
) {
    /** Miniatura grande (las de googleusercontent aceptan tamaño en la URL). */
    val image: String get() = if (thumbnail.contains("googleusercontent.com") || thumbnail.contains("ggpht.com"))
        thumbnail.replace(Regex("=w\\d+-h\\d+.*$"), "=w544-h544-l90-rj").replace(Regex("=s\\d+.*$"), "=s544") else thumbnail
    fun toSong() = videoId?.let { Song(it, title, subtitle.split(" • ").firstOrNull { p -> p.isNotBlank() && p.lowercase() !in setOf("canción", "video", "vídeo", "song") }.orEmpty(), thumbnail) }
}

data class Shelf(
    val title: String,
    val songs: List<Song> = emptyList(),
    val items: List<BrowseItem> = emptyList(),
    /** Para "Ver todo" */
    val moreBrowseId: String? = null,
)

data class ArtistPage(
    val id: String, val name: String, val description: String?, val thumbnail: String,
    val subscribers: String?, val shelves: List<Shelf>, val radioPlaylistId: String?,
)

data class CollectionPage(
    val id: String, val title: String, val subtitle: String, val info: String,
    val artist: String?, val artistId: String?, val thumbnail: String, val songs: List<Song>, val isAlbum: Boolean,
)

enum class SearchFilter(val label: String, val params: String?) {
    All("Todo", null),
    Songs("Canciones", "EgWKAQIIAWoMEA4QChADEAQQCRAF"),
    Videos("Videos", "EgWKAQIQAWoMEA4QChADEAQQCRAF"),
    Albums("Álbumes", "EgWKAQIYAWoMEA4QChADEAQQCRAF"),
    Artists("Artistas", "EgWKAQIgAWoMEA4QChADEAQQCRAF"),
    Playlists("Playlists", "EgeKAQQoAEABagwQDhAKEAMQBBAJEAU="),
}

private fun kindOf(browseId: String?, pageType: String?): ItemKind = when {
    pageType?.contains("ARTIST") == true || browseId?.startsWith("UC") == true -> ItemKind.Artist
    pageType?.contains("ALBUM") == true || browseId?.startsWith("MPRE") == true -> ItemKind.Album
    else -> ItemKind.Playlist
}

private fun browseOf(o: JSONObject?): Pair<String?, String?> {
    val b = o?.optJSONObject("browseEndpoint") ?: return null to null
    val pt = b.optJSONObject("browseEndpointContextSupportedConfigs")?.optJSONObject("browseEndpointContextMusicConfig")?.optString("pageType")
    return b.optString("browseId").ifBlank { null } to pt
}

/** Convierte cualquier tarjeta/renglón de YouTube Music en un BrowseItem. */
internal fun InnerTube.parseItem(o: JSONObject): BrowseItem? {
    o.optJSONObject("musicTwoRowItemRenderer")?.let { r ->
        val title = runsText(r.optJSONObject("title")).ifBlank { return null }
        val sub = runsText(r.optJSONObject("subtitle"))
        val thumb = lastThumb(r.optJSONObject("thumbnailRenderer")?.optJSONObject("musicThumbnailRenderer"))
        val nav = r.optJSONObject("navigationEndpoint")
        nav?.optJSONObject("watchEndpoint")?.optString("videoId")?.takeIf { it.isNotBlank() }?.let {
            return BrowseItem(title, sub, thumb, ItemKind.Video, videoId = it)
        }
        val (id, pt) = browseOf(nav)
        return id?.let { BrowseItem(title, sub, thumb, kindOf(it, pt), browseId = it) }
    }
    o.optJSONObject("musicResponsiveListItemRenderer")?.let { r ->
        val cols = r.optJSONArray("flexColumns") ?: return null
        val title = runsText(col(cols, 0)).ifBlank { return null }
        val sub = (1 until cols.length()).joinToString(" • ") { runsText(col(cols, it)) }.trim(' ', '•')
        val thumb = lastThumb(r.optJSONObject("thumbnail")?.optJSONObject("musicThumbnailRenderer"))
        r.optJSONObject("playlistItemData")?.optString("videoId")?.takeIf { it.isNotBlank() }?.let {
            return BrowseItem(title, sub, thumb, if (sub.lowercase().startsWith("canción") || sub.lowercase().startsWith("song")) ItemKind.Song else ItemKind.Video, videoId = it)
        }
        val (id, pt) = browseOf(r.optJSONObject("navigationEndpoint"))
        return id?.let { BrowseItem(title, sub, thumb, kindOf(it, pt), browseId = it) }
    }
    return null
}

/** Búsqueda por tipo. Para Canciones/Videos devuelve canciones; para el resto, tarjetas navegables. */
fun InnerTube.searchItems(query: String, filter: SearchFilter): List<BrowseItem> {
    val body = JSONObject().put("query", query)
    filter.params?.let { body.put("params", it) }
    val res = post("search", body)
    val items = mutableListOf<BrowseItem>()
    // Resultado destacado (normalmente el artista)
    for (card in findAll(res, "musicCardShelfRenderer")) {
        val (id, pt) = browseOf(card.optJSONObject("title")?.optJSONArray("runs")?.optJSONObject(0)?.optJSONObject("navigationEndpoint"))
        if (id != null) items += BrowseItem(runsText(card.optJSONObject("title")), runsText(card.optJSONObject("subtitle")),
            lastThumb(card.optJSONObject("thumbnail")?.optJSONObject("musicThumbnailRenderer")), kindOf(id, pt), browseId = id)
    }
    for (r in findAll(res, "musicResponsiveListItemRenderer")) parseItem(JSONObject().put("musicResponsiveListItemRenderer", r))?.let { items += it }
    val wanted = when (filter) {
        SearchFilter.Albums -> setOf(ItemKind.Album)
        SearchFilter.Artists -> setOf(ItemKind.Artist)
        SearchFilter.Playlists -> setOf(ItemKind.Playlist)
        SearchFilter.Videos -> setOf(ItemKind.Video)
        SearchFilter.Songs -> setOf(ItemKind.Song, ItemKind.Video)
        SearchFilter.All -> ItemKind.entries.toSet()
    }
    return items.filter { it.kind in wanted }.distinctBy { it.browseId ?: it.videoId }
}

/** Página de artista: encabezado + estantes (canciones top, álbumes, sencillos, videos, artistas similares…). */
fun InnerTube.artist(browseId: String): ArtistPage {
    val res = post("browse", JSONObject().put("browseId", browseId))
    val h = res.optJSONObject("header")?.let { hdr -> hdr.keys().asSequence().map { hdr.optJSONObject(it) }.firstOrNull() } ?: JSONObject()
    val name = runsText(h.optJSONObject("title"))
    val thumbs = findAll(h, "musicThumbnailRenderer").firstOrNull()
    val radio = findAll(h, "watchPlaylistEndpoint").firstOrNull()?.optString("playlistId")
    val shelves = mutableListOf<Shelf>()
    for (sec in findAll(res, "sectionListRenderer").firstOrNull()?.optJSONArray("contents")?.let { a -> (0 until a.length()).map { a.getJSONObject(it) } } ?: emptyList()) {
        sec.optJSONObject("musicShelfRenderer")?.let { s ->
            val songs = parseSearch(JSONObject().put("x", s)).map { if (it.artist.isBlank()) it.copy(artist = name) else it }
            if (songs.isNotEmpty()) shelves += Shelf(runsText(s.optJSONObject("title")).ifBlank { "Canciones" }, songs = songs,
                moreBrowseId = browseOf(s.optJSONObject("bottomEndpoint")).first)
        }
        sec.optJSONObject("musicCarouselShelfRenderer")?.let { s ->
            val hd = s.optJSONObject("header")?.optJSONObject("musicCarouselShelfBasicHeaderRenderer")
            val arr = s.optJSONArray("contents") ?: JSONArray()
            val items = (0 until arr.length()).mapNotNull { parseItem(arr.getJSONObject(it)) }
            if (items.isNotEmpty()) shelves += Shelf(runsText(hd?.optJSONObject("title")), items = items,
                moreBrowseId = findAll(hd?.optJSONObject("moreContentButton"), "browseEndpoint").firstOrNull()?.optString("browseId"))
        }
    }
    return ArtistPage(
        browseId, name,
        runsText(h.optJSONObject("description")).ifBlank { null },
        thumbs?.let { lastThumb(it) }.orEmpty(),
        runsText(findAll(h, "subscriberCountText").firstOrNull() ?: h.optJSONObject("subscriptionButton")).ifBlank { null },
        shelves, radio,
    )
}

/** Álbum o playlist de YouTube Music (MPRE… o VL…/PL…/OLAK…). */
fun InnerTube.collection(id: String): CollectionPage {
    val browseId = if (id.startsWith("MPRE") || id.startsWith("VL")) id else "VL$id"
    val res = post("browse", JSONObject().put("browseId", browseId))
    val h = findAll(res, "musicResponsiveHeaderRenderer").firstOrNull() ?: findAll(res, "musicDetailHeaderRenderer").firstOrNull() ?: JSONObject()
    val title = runsText(h.optJSONObject("title"))
    val strap = h.optJSONObject("straplineTextOne")
    val artist = runsText(strap).ifBlank { null }
    val artistId = strap?.optJSONArray("runs")?.optJSONObject(0)?.let { browseOf(it.optJSONObject("navigationEndpoint")).first }
    val thumb = findAll(h, "musicThumbnailRenderer").firstOrNull()?.let { lastThumb(it) }
        ?: lastThumb(findAll(h, "croppedSquareThumbnailRenderer").firstOrNull())
    val isAlbum = browseId.startsWith("MPRE")
    val songs = parseSearch(res).map { s ->
        s.copy(
            artist = s.artist.ifBlank { artist.orEmpty() },
            thumbnail = if (isAlbum && thumb.isNotBlank()) thumb else s.thumbnail,
        )
    }
    return CollectionPage(browseId, title, runsText(h.optJSONObject("subtitle")), runsText(h.optJSONObject("secondSubtitle")),
        artist, artistId, thumb, songs, isAlbum)
}

/** Letra (texto plano) de YouTube Music para un video, con su fuente ("Fuente: Musixmatch"…). */
fun InnerTube.lyrics(videoId: String): Pair<String, String?>? {
    val next = post("next", JSONObject().put("videoId", videoId))
    val id = findAll(next, "tabRenderer").firstNotNullOfOrNull { t ->
        t.optJSONObject("endpoint")?.optJSONObject("browseEndpoint")?.optString("browseId")?.takeIf { it.startsWith("MPLY") }
    } ?: return null
    val shelf = findAll(post("browse", JSONObject().put("browseId", id)), "musicDescriptionShelfRenderer").firstOrNull() ?: return null
    val text = runsText(shelf.optJSONObject("description")).ifBlank { return null }
    return text to runsText(shelf.optJSONObject("footer")).ifBlank { null }
}

private val ARTIST_SEP = Regex("""\s*(?:,|&|×|\bx\b|\by\b|\bfeat\.?|\bft\.?|\bfeaturing\b|\bwith\b)\s*""", RegexOption.IGNORE_CASE)

/** Título sin "(Video Oficial)", "[...]", "feat.", "- Lyrics"… (como Mochy). */
fun normalizeSongTitle(raw: String): String = raw
    .replace(Regex("\\s*\\[[^]]*]"), "")
    .replace(Regex("\\s*\\((?:feat\\.?|ft\\.?|featuring|with)\\b[^)]*\\)", RegexOption.IGNORE_CASE), "")
    .replace(Regex("\\s*\\((?:official\\s*|oficial\\s*)?(?:music\\s*)?(?:video|vídeo|videoclip|mv|lyrics?|letra|audio|visualizer|live|en vivo|remaster(?:ed)?|version|versión|edit|mix|remix)[^)]*\\)", RegexOption.IGNORE_CASE), "")
    .replace(Regex("\\s*-\\s*(?:official\\s*|oficial\\s*)?(?:music\\s*)?(?:video|vídeo|videoclip|mv|lyrics?|letra|audio|visualizer|live|en vivo|remaster(?:ed)?|version|edit|mix|remix)\\b.*$", RegexOption.IGNORE_CASE), "")
    .replace(Regex("\\s+"), " ").trim().trim('-').trim().lowercase()

private fun artistNames(raw: String) = raw.split(ARTIST_SEP).map { it.trim().lowercase() }.filter { it.isNotBlank() }

/**
 * Videoclip para una canción, como Mochy: si lo que suena ya es un video, ese mismo; si es una "canción"
 * de YouTube Music (sólo portada), su videoclip OFICIAL (OMV) del mismo artista y título. Si no hay, null:
 * mejor la portada que un video equivocado (teasers, fans, letras).
 */
fun InnerTube.videoFor(song: Song): String? {
    fun typeOf(o: JSONObject?) = findAll(o, "watchEndpointMusicConfig").firstOrNull()?.optString("musicVideoType")
    val r = post("next", JSONObject().put("videoId", song.id))
    val me = findAll(r, "playlistPanelVideoRenderer").firstOrNull { it.optString("videoId") == song.id }
    val type = typeOf(me ?: r)
    if (type != null && type != "MUSIC_VIDEO_TYPE_ATV") return song.id
    // La contraparte que ofrece el botón Canción/Video de YouTube Music
    findAll(r, "playlistPanelVideoWrapperRenderer").firstNotNullOfOrNull { w ->
        w.optJSONArray("counterpart")?.optJSONObject(0)?.let { findAll(it, "playlistPanelVideoRenderer").firstOrNull()?.optString("videoId") }
    }?.takeIf { it.isNotBlank() && it != song.id }?.let { return it }
    // Búsqueda estricta: sólo videos oficiales, mismo título y mismo artista
    val title = normalizeSongTitle(song.title)
    val artists = artistNames(song.artist)
    if (title.isBlank() || artists.isEmpty()) return null
    val res = post("search", JSONObject().put("query", "${song.title} ${song.artist}").put("params", SearchFilter.Videos.params))
    return findAll(res, "musicResponsiveListItemRenderer").firstNotNullOfOrNull { row ->
        val id = row.optJSONObject("playlistItemData")?.optString("videoId")?.takeIf { it.isNotBlank() } ?: return@firstNotNullOfOrNull null
        if (typeOf(row) != "MUSIC_VIDEO_TYPE_OMV") return@firstNotNullOfOrNull null
        val cols = row.optJSONArray("flexColumns") ?: return@firstNotNullOfOrNull null
        val t = normalizeSongTitle(runsText(col(cols, 0)))
        val candArtists = artistNames(runsText(col(cols, 1)).split(" • ").first())
        val titleOk = t.contains(title) || title.contains(t)
        val artistOk = artists.any { a -> candArtists.any { c -> c.contains(a) || a.contains(c) } }
        id.takeIf { titleOk && artistOk && t.isNotBlank() }
    }
}
