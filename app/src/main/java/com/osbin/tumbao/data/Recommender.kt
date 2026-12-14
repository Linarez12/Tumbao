package com.osbin.tumbao.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.Calendar

/**
 * Recomendaciones según lo que escucha el perfil, más tendencias y éxitos de Guatemala.
 * Todo sale de YouTube Music (radio de cada canción y listas de éxitos). Se guarda 30 min en memoria.
 */
class Recommender(private val innerTube: InnerTube, private val library: Library, private val radio: suspend (String) -> List<Song>) {

    data class Because(val artist: String, val artwork: String, val songs: List<Song>)
    data class TrendArtist(val name: String, val thumbnail: String, val browseId: String? = null)

    private class Cached<T>(val at: Long, val key: String, val value: T)
    private val ttl = 30 * 60 * 1000L
    private val lock = Mutex()
    private var forYouCache: Cached<List<Song>>? = null
    private var becauseCache: Cached<List<Because>>? = null
    private var chartsCache: Cached<Triple<List<Song>, List<Song>, List<TrendArtist>>>? = null

    /** Clave que cambia con el perfil y cuando el historial cambia bastante. */
    private fun profileKey(): String = library.history.value.take(3).joinToString { it.id } + "|" + library.counts.value.size / 10

    private fun <T> Cached<T>?.fresh(key: String) = this != null && this.key == key && System.currentTimeMillis() - at < ttl

    /** "Para ti": mezcla la radio de tus canciones más escuchadas y recientes, sin repetir lo que acabas de oír. */
    suspend fun forYou(force: Boolean = false): List<Song> = lock.withLock {
        val key = profileKey()
        if (!force && forYouCache.fresh(key)) return forYouCache!!.value
        val history = library.history.value
        val seeds = (library.mostPlayed.value.take(2) + history.take(6).distinctBy { it.artist }.take(3))
            .distinctBy { it.id }.take(4)
        if (seeds.isEmpty()) return emptyList()
        val heard = history.take(40).map { it.id }.toSet()
        val lists = coroutineScope { seeds.map { s -> async(Dispatchers.IO) { runCatching { radio(s.id) }.getOrDefault(emptyList()).drop(1) } }.awaitAll() }
        val mixed = mutableListOf<Song>()
        val seen = mutableSetOf<String>()
        val iters = lists.map { it.iterator() }
        while (mixed.size < 40 && iters.any { it.hasNext() }) {
            for (it in iters) if (it.hasNext()) {
                val s = it.next()
                if (s.id !in heard && seen.add(s.id)) mixed += s
            }
        }
        forYouCache = Cached(System.currentTimeMillis(), key, mixed)
        mixed
    }

    /** "Porque escuchas X": canciones parecidas a tus 2 artistas más escuchados. */
    suspend fun because(): List<Because> = lock.withLock {
        val key = profileKey()
        if (becauseCache.fresh(key)) return becauseCache!!.value
        val top = library.topArtists(2)
        val history = library.history.value
        val res = coroutineScope {
            top.map { a ->
                async(Dispatchers.IO) {
                    val seed = history.firstOrNull { it.artist.contains(a.name, true) } ?: return@async null
                    val songs = runCatching { radio(seed.id) }.getOrDefault(emptyList()).filter { it.id != seed.id }.take(15)
                    if (songs.isEmpty()) null else Because(a.name, a.artwork, songs)
                }
            }.awaitAll().filterNotNull()
        }
        becauseCache = Cached(System.currentTimeMillis(), key, res)
        res
    }

    /** Tendencias, éxitos y artistas del momento en Guatemala (YouTube Music Charts). */
    suspend fun charts(): Triple<List<Song>, List<Song>, List<TrendArtist>> = lock.withLock {
        if (chartsCache.fresh("charts")) return chartsCache!!.value
        val r = withContext(Dispatchers.IO) {
            runCatching {
                val c = innerTube.charts("GT")
                val trendId = c.playlists.firstOrNull { it.first.contains("tendencia", true) }?.second ?: c.playlists.getOrNull(0)?.second
                val hitsId = c.playlists.firstOrNull { it.first.contains("100", true) || it.first.contains("populares", true) }?.second
                    ?: c.playlists.getOrNull(2)?.second
                val trending = trendId?.let { runCatching { innerTube.playlistSongs(it) }.getOrNull() }.orEmpty()
                val hits = hitsId?.let { runCatching { innerTube.playlistSongs(it) }.getOrNull() }.orEmpty()
                Triple(trending, hits, c.artists.take(15).map { TrendArtist(it.name, it.thumbnail, it.browseId) })
            }.getOrNull()
        } ?: Triple(
            runCatching { innerTube.search("éxitos ${Calendar.getInstance().get(Calendar.YEAR)}") }.getOrDefault(emptyList()),
            emptyList(), emptyList(),
        )
        if (r.first.isNotEmpty() || r.second.isNotEmpty()) chartsCache = Cached(System.currentTimeMillis(), "charts", r)
        r
    }

    /** Una canción para que Tumbi la sugiera: de "Para ti" si hay historial, si no, de tendencias. */
    suspend fun suggestion(): Song? {
        val heard = library.history.value.take(60).map { it.id }.toSet()
        val pool = forYou().ifEmpty { charts().first }
        return pool.filter { it.id !in heard }.shuffled().firstOrNull()
    }

    fun invalidate() { forYouCache = null; becauseCache = null }
}
