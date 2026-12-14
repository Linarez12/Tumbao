package com.osbin.tumbao.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/** Playlist propia (creada o importada). */
data class Playlist(
    val id: String,
    val name: String,
    val songs: List<Song> = emptyList(),
    val coverPath: String? = null,
    val description: String = "",
    val source: String? = null,      // "Spotify", "Apple Music"… si fue importada
    val sourceUrl: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    /** "Descargar" activado: todas sus canciones (y las que se agreguen) se bajan solas. */
    val autoDownload: Boolean = false,
) {
    val totalSec get() = songs.sumOf { it.durationSec }

    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("name", name).put("cover", coverPath ?: JSONObject.NULL)
        .put("description", description).put("source", source ?: JSONObject.NULL)
        .put("sourceUrl", sourceUrl ?: JSONObject.NULL).put("createdAt", createdAt).put("autoDownload", autoDownload)
        .put("songs", JSONArray().apply { songs.forEach { put(it.toJson()) } })

    companion object {
        fun fromJson(o: JSONObject) = Playlist(
            id = o.getString("id"),
            name = o.optString("name"),
            songs = o.optJSONArray("songs")?.let { a -> (0 until a.length()).map { Song.fromJson(a.getJSONObject(it)) } } ?: emptyList(),
            coverPath = o.optString("cover").takeIf { !o.isNull("cover") && it.isNotBlank() },
            description = o.optString("description"),
            source = o.optString("source").takeIf { !o.isNull("source") && it.isNotBlank() },
            sourceUrl = o.optString("sourceUrl").takeIf { !o.isNull("sourceUrl") && it.isNotBlank() },
            createdAt = o.optLong("createdAt"),
            autoDownload = o.optBoolean("autoDownload", false),
        )
    }
}

data class ArtistStat(val name: String, val plays: Int, val artwork: String)

/**
 * Biblioteca del PERFIL activo: me gusta, historial, conteos y playlists.
 * Las descargas son del teléfono (compartidas entre perfiles). Todo es local: sin cuentas ni servidor.
 */
class Library(private val context: Context) {
    val settings = Settings(context)
    private val globalPrefs = context.getSharedPreferences("global_library", Context.MODE_PRIVATE)
    private var prefs: SharedPreferences = context.getSharedPreferences("library", Context.MODE_PRIVATE)
    val downloadDir: File = File(context.getExternalFilesDir(null) ?: context.filesDir, "music").apply { mkdirs() }
    val imagesDir: File = File(context.filesDir, "images").apply { mkdirs() }

    private val _favorites = MutableStateFlow<List<Song>>(emptyList())
    val favorites: StateFlow<List<Song>> = _favorites.asStateFlow()
    private val _history = MutableStateFlow<List<Song>>(emptyList())
    val history: StateFlow<List<Song>> = _history.asStateFlow()
    private val _playlists = MutableStateFlow<List<Playlist>>(emptyList())
    val playlists: StateFlow<List<Playlist>> = _playlists.asStateFlow()
    private val _mostPlayed = MutableStateFlow<List<Song>>(emptyList())
    val mostPlayed: StateFlow<List<Song>> = _mostPlayed.asStateFlow()
    private val _counts = MutableStateFlow<Map<String, Int>>(emptyMap())
    val counts: StateFlow<Map<String, Int>> = _counts.asStateFlow()

    private val _followed = MutableStateFlow<List<BrowseItem>>(emptyList())
    /** Artistas que sigues (para "Nuevo de tus artistas" y acceso rápido). */
    val followedArtists: StateFlow<List<BrowseItem>> = _followed.asStateFlow()
    private var profileId: String = Profiles.MAIN_ID
    val plays get() = PlayLog(File(context.filesDir, "plays_$profileId.log"))

    private val _downloads = MutableStateFlow<List<Song>>(emptyList())
    val downloads: StateFlow<List<Song>> = _downloads.asStateFlow()

    init {
        // Migración 0.3 → 0.4: las descargas pasaban por el perfil; ahora son globales.
        if (!globalPrefs.contains("downloads")) {
            globalPrefs.edit().putString("downloads", prefs.getString("downloads", "[]")).apply()
        }
        _downloads.value = loadSongs(globalPrefs, "downloads").filter { fileFor(it.id).exists() }
    }

    /** Carga la biblioteca de un perfil. El perfil principal usa el archivo de siempre ("library"). */
    fun loadProfile(profileId: String) {
        val name = if (profileId == Profiles.MAIN_ID) "library" else "library_$profileId"
        prefs = context.getSharedPreferences(name, Context.MODE_PRIVATE)
        _favorites.value = loadSongs(prefs, "favorites")
        _history.value = loadSongs(prefs, "history")
        _counts.value = runCatching {
            val o = JSONObject(prefs.getString("counts", "{}")!!)
            o.keys().asSequence().associateWith { o.getInt(it) }
        }.getOrDefault(emptyMap())
        _playlists.value = runCatching {
            val a = JSONArray(prefs.getString("playlists", "[]"))
            (0 until a.length()).map { Playlist.fromJson(a.getJSONObject(it)) }
        }.getOrDefault(emptyList())
        _mostPlayed.value = computeMostPlayed()
        this.profileId = profileId
        _followed.value = loadFollowed()
        _hidden.value = prefs.getStringSet("hidden", emptySet())!!.toSet()
    }

    // ---------- No recomendar ----------
    private val _hidden = MutableStateFlow<Set<String>>(emptySet())
    /** Canciones que no quieres que aparezcan en radio, autoplay ni recomendaciones. */
    val hiddenSongs: StateFlow<Set<String>> = _hidden.asStateFlow()
    fun toggleHidden(id: String) {
        _hidden.update { if (id in it) it - id else it + id }
        prefs.edit().putStringSet("hidden", _hidden.value).apply()
    }

    // ---------- Artistas seguidos ----------
    private fun loadFollowed(): List<BrowseItem> = runCatching {
        val a = JSONArray(prefs.getString("followed", "[]"))
        (0 until a.length()).map { a.getJSONObject(it) }.map {
            BrowseItem(it.getString("name"), "Artista", it.optString("thumb"), ItemKind.Artist, browseId = it.getString("id"))
        }
    }.getOrDefault(emptyList())

    fun toggleFollow(a: BrowseItem) {
        val id = a.browseId ?: return
        _followed.update { l -> if (l.any { it.browseId == id }) l.filterNot { it.browseId == id } else listOf(a) + l }
        prefs.edit().putString("followed", JSONArray().apply {
            _followed.value.forEach { put(JSONObject().put("name", it.title).put("thumb", it.thumbnail).put("id", it.browseId)) }
        }.toString()).apply()
    }

    // ---------- Respaldo ----------
    /** Todo lo del perfil activo en un JSON (Me gusta, historial, conteos, playlists, artistas). */
    fun exportBackup(): JSONObject = JSONObject()
        .put("app", "Tumbao").put("version", 1).put("createdAt", System.currentTimeMillis())
        .put("favorites", JSONArray(prefs.getString("favorites", "[]")))
        .put("history", JSONArray(prefs.getString("history", "[]")))
        .put("counts", JSONObject(prefs.getString("counts", "{}")!!))
        .put("playlists", JSONArray(prefs.getString("playlists", "[]")).also { a ->
            // Las portadas propias son archivos locales: no viajan en el respaldo
            for (i in 0 until a.length()) a.getJSONObject(i).let { o -> if (o.optString("cover").startsWith("/")) o.put("cover", JSONObject.NULL) }
        })
        .put("followed", JSONArray(prefs.getString("followed", "[]")))
        .put("plays", plays.readRaw())

    /** Mezcla un respaldo con el perfil activo (no borra nada). Devuelve un resumen. */
    fun importBackup(o: JSONObject): String {
        require(o.optString("app") == "Tumbao") { "Ese archivo no es un respaldo de Tumbao" }
        fun songs(k: String) = o.optJSONArray(k)?.let { a -> (0 until a.length()).map { Song.fromJson(a.getJSONObject(it)) } }.orEmpty()
        val favs = songs("favorites"); val hist = songs("history")
        _favorites.update { (it + favs).distinctBy { s -> s.id } }; saveSongs(prefs, "favorites", _favorites.value)
        _history.update { (it + hist).distinctBy { s -> s.id }.take(300) }; saveSongs(prefs, "history", _history.value)
        o.optJSONObject("counts")?.let { c ->
            _counts.update { m -> m.toMutableMap().apply { c.keys().forEach { k -> put(k, maxOf(get(k) ?: 0, c.getInt(k))) } } }
            prefs.edit().putString("counts", JSONObject(_counts.value as Map<*, *>).toString()).apply()
        }
        var newPl = 0
        o.optJSONArray("playlists")?.let { a ->
            val have = _playlists.value.map { it.id }.toSet()
            val incoming = (0 until a.length()).map { Playlist.fromJson(a.getJSONObject(it)) }.filter { it.id !in have }
            newPl = incoming.size
            _playlists.update { it + incoming }; savePlaylists()
        }
        o.optJSONArray("followed")?.let { a ->
            for (i in 0 until a.length()) a.getJSONObject(i).let { f ->
                if (_followed.value.none { it.browseId == f.getString("id") })
                    toggleFollow(BrowseItem(f.getString("name"), "Artista", f.optString("thumb"), ItemKind.Artist, browseId = f.getString("id")))
            }
        }
        o.optString("plays").takeIf { it.isNotBlank() }?.let { plays.merge(it) }
        _mostPlayed.value = computeMostPlayed()
        return "${favs.size} Me gusta, $newPl playlists nuevas y ${hist.size} del historial"
    }

    fun wipeProfile(profileId: String) {
        if (profileId == Profiles.MAIN_ID) return
        context.getSharedPreferences("library_$profileId", Context.MODE_PRIVATE).edit().clear().apply()
    }

    // ---------- Me gusta ----------
    fun isFavorite(id: String) = _favorites.value.any { it.id == id }

    fun toggleFavorite(song: Song) {
        _favorites.update { list -> if (list.any { it.id == song.id }) list.filterNot { it.id == song.id } else listOf(song) + list }
        saveSongs(prefs, "favorites", _favorites.value)
    }

    // ---------- Historial y estadísticas ----------
    private fun computeMostPlayed() =
        _history.value.filter { (_counts.value[it.id] ?: 0) >= 2 }.sortedByDescending { _counts.value[it.id] ?: 0 }.take(20)

    fun addToHistory(song: Song) {
        _history.update { list -> (listOf(song) + list.filterNot { it.id == song.id }).take(300) }
        saveSongs(prefs, "history", _history.value)
        _counts.update { it + (song.id to ((it[song.id] ?: 0) + 1)) }
        prefs.edit().putString("counts", JSONObject(_counts.value as Map<*, *>).toString()).apply()
        _mostPlayed.value = computeMostPlayed()
    }

    fun clearHistory() {
        _history.value = emptyList(); saveSongs(prefs, "history", emptyList())
        _counts.value = emptyMap(); prefs.edit().remove("counts").apply(); _mostPlayed.value = emptyList()
    }

    /** Minutos escuchados (aprox.: reproducciones × duración). */
    fun minutesListened(): Long {
        val byId = _history.value.associateBy { it.id }
        return _counts.value.entries.sumOf { (id, n) -> (byId[id]?.durationSec ?: 180L) * n } / 60
    }

    fun topArtists(limit: Int = 6): List<ArtistStat> {
        val byId = _history.value.associateBy { it.id }
        val plays = mutableMapOf<String, Int>()
        val art = mutableMapOf<String, String>()
        for ((id, n) in _counts.value) {
            val s = byId[id] ?: continue
            val main = s.artist.split(",", " & ", " y ", " x ", " X ", " feat", " ft.").first().trim()
            if (main.isBlank()) continue
            plays[main] = (plays[main] ?: 0) + n
            art.putIfAbsent(main, s.artwork)
        }
        return plays.entries.sortedByDescending { it.value }.take(limit).map { ArtistStat(it.key, it.value, art[it.key].orEmpty()) }
    }

    // ---------- Playlists ----------
    fun playlist(id: String) = _playlists.value.firstOrNull { it.id == id }

    private fun savePlaylists() {
        prefs.edit().putString("playlists", JSONArray().apply { _playlists.value.forEach { put(it.toJson()) } }.toString()).apply()
    }

    private fun editPlaylist(id: String, f: (Playlist) -> Playlist) {
        _playlists.update { list -> list.map { if (it.id == id) f(it) else it } }
        savePlaylists()
    }

    fun createPlaylist(name: String, songs: List<Song> = emptyList(), source: String? = null, sourceUrl: String? = null,
                       description: String = "", coverPath: String? = null): String {
        val p = Playlist(UUID.randomUUID().toString().take(12), name.ifBlank { "Mi playlist" }, songs.distinctBy { it.id },
            coverPath = coverPath, description = description, source = source, sourceUrl = sourceUrl)
        _playlists.update { listOf(p) + it }
        savePlaylists()
        return p.id
    }

    fun renamePlaylist(id: String, name: String) = editPlaylist(id) { it.copy(name = name.ifBlank { it.name }) }
    fun setAutoDownload(id: String, on: Boolean) = editPlaylist(id) { it.copy(autoDownload = on) }
    fun setPlaylistDescription(id: String, d: String) = editPlaylist(id) { it.copy(description = d) }

    fun setPlaylistCover(id: String, path: String?) {
        playlist(id)?.coverPath?.let { old -> if (old != path && old.startsWith(imagesDir.path)) File(old).delete() }
        editPlaylist(id) { it.copy(coverPath = path) }
    }

    fun deletePlaylist(id: String) {
        playlist(id)?.coverPath?.let { if (it.startsWith(imagesDir.path)) File(it).delete() }
        _playlists.update { list -> list.filterNot { it.id == id } }
        savePlaylists()
    }

    /** Devuelve cuántas canciones nuevas se agregaron (sin repetir). */
    fun addToPlaylist(id: String, songs: List<Song>): Int {
        var added = 0
        editPlaylist(id) { p ->
            val have = p.songs.map { it.id }.toSet()
            val fresh = songs.filter { it.id !in have }.distinctBy { it.id }
            added = fresh.size
            p.copy(songs = p.songs + fresh)
        }
        return added
    }

    fun removeFromPlaylist(id: String, songId: String) = editPlaylist(id) { p -> p.copy(songs = p.songs.filterNot { it.id == songId }) }

    fun moveInPlaylist(id: String, from: Int, to: Int) = editPlaylist(id) { p ->
        if (from !in p.songs.indices || to !in p.songs.indices) p
        else p.copy(songs = p.songs.toMutableList().apply { add(to, removeAt(from)) })
    }

    // ---------- Descargas (globales) ----------
    fun fileFor(id: String) = File(downloadDir, "$id.m4a")
    fun isDownloaded(id: String) = fileFor(id).exists()

    fun markDownloaded(song: Song) {
        _downloads.update { list -> listOf(song) + list.filterNot { it.id == song.id } }
        saveSongs(globalPrefs, "downloads", _downloads.value)
    }

    fun deleteDownload(song: Song) {
        fileFor(song.id).delete()
        _downloads.update { list -> list.filterNot { it.id == song.id } }
        saveSongs(globalPrefs, "downloads", _downloads.value)
    }

    fun findKnown(id: String): Song? =
        (_downloads.value + _favorites.value + _history.value).firstOrNull { it.id == id }

    // ---------- Ajustes (atajos usados por el reproductor) ----------
    val autoplay get() = settings.autoplay
    val engine get() = settings.engine
    val dataSaver get() = settings.dataSaver
    fun setAutoplay(v: Boolean) = settings.setAutoplay(v)
    fun setEngine(e: Engine) = settings.setEngine(e)
    fun setDataSaver(v: Boolean) = settings.setDataSaver(v)

    private fun loadSongs(p: SharedPreferences, key: String): List<Song> = runCatching {
        val arr = JSONArray(p.getString(key, "[]"))
        (0 until arr.length()).map { Song.fromJson(arr.getJSONObject(it)) }
    }.getOrDefault(emptyList())

    private fun saveSongs(p: SharedPreferences, key: String, list: List<Song>) {
        p.edit().putString(key, JSONArray().apply { list.forEach { put(it.toJson()) } }.toString()).apply()
    }
}

/** De dónde sacar el audio. */
enum class Engine(val label: String, val desc: String) {
    Auto("Automático", "NewPipe (rápido) y, si YouTube bloquea, yt-dlp con tu sesión"),
    YtDlp("Sólo yt-dlp", "Más lento al iniciar cada canción, pero más resistente"),
    NewPipe("Sólo NewPipe", "Rápido, pero YouTube lo bloquea a veces"),
}
