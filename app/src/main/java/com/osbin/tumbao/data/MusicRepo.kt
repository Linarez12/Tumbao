package com.osbin.tumbao.data

import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs
import kotlinx.coroutines.sync.withLock

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.withPermit
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

/** Punto único de acceso a datos: búsqueda, radio, letras, descargas. */
class MusicRepo(val library: Library, private val ctx: android.content.Context) {
    val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    private val innerTube = InnerTube(http)
    val importer = PlaylistImporter(http, innerTube)
    val resolver = StreamResolver(http)
    private val lyricsProvider = LyricsProvider(http)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    val ytdlp = YtDlp(ctx)
    val profiles = Profiles(ctx, library)
    val recommender = Recommender(innerTube, library) { seed -> radio(seed) }

    init {
        scope.launch { ytdlp.iniciar() }
        scope.launch { loadUrls() }
    }

    // ---------- Audio: NewPipe primero (rápido), yt-dlp + sesión si YouTube bloquea ----------
    private val cache = java.util.concurrent.ConcurrentHashMap<String, ResolvedAudio>()
    /** Canciones donde NewPipe ya falló o dio 403: van directo a yt-dlp. */
    private val forzarYtDlp = java.util.concurrent.ConcurrentHashMap<String, Long>()

    // Si NewPipe falla varias veces seguidas (YouTube cambió algo), se usa yt-dlp primero un rato
    @Volatile private var newPipeFails = 0
    /** Cuándo falló NewPipe por última vez: si fue hace poco, yt-dlp arranca de una vez (sin esperar 4 s). */
    @Volatile private var lastNewPipeFail = 0L

    /** Lo que se está buscando ahora, para mostrarlo bajo el botón de play ("Buscando…", "Probando yt-dlp…"). */
    data class Busqueda(val id: String, val paso: String, val desde: Long)
    private val _busqueda = MutableStateFlow<Busqueda?>(null)
    val busqueda: StateFlow<Busqueda?> = _busqueda
    private fun paso(id: String, texto: String) { _busqueda.value = Busqueda(id, texto, _busqueda.value?.takeIf { it.id == id }?.desde ?: System.currentTimeMillis()) }
    private fun listo(id: String) { if (_busqueda.value?.id == id) _busqueda.value = null }

    // Las URLs de YouTube duran unas horas: se guardan en disco para que lo ya escuchado arranque al instante
    private val urlFile by lazy { java.io.File(ctx.filesDir, "urls_audio.json") }
    private var saveJob: Job? = null
    private fun loadUrls() = runCatching {
        if (!urlFile.exists()) return@runCatching
        val now = System.currentTimeMillis()
        val o = org.json.JSONObject(urlFile.readText())
        o.keys().forEach { k ->
            val j = o.getJSONObject(k)
            val exp = j.getLong("e"); if (exp - now < 15 * 60_000) return@forEach
            val h = j.optJSONObject("h"); val headers = mutableMapOf<String, String>()
            h?.keys()?.forEach { hk -> headers[hk] = h.getString(hk) }
            cache.putIfAbsent(k, ResolvedAudio(j.getString("u"), j.getString("m"), j.optInt("b"), exp, headers))
        }
    }
    private fun saveUrlsSoon() {
        saveJob?.cancel()
        saveJob = scope.launch {
            delay(2000)
            runCatching {
                val now = System.currentTimeMillis()
                val o = org.json.JSONObject()
                cache.entries.filter { it.value.expiresAt - now > 15 * 60_000 }.sortedByDescending { it.value.expiresAt }.take(400).forEach { (k, v) ->
                    o.put(k, org.json.JSONObject().put("u", v.url).put("m", v.mime).put("b", v.bitrate).put("e", v.expiresAt)
                        .put("h", org.json.JSONObject(v.headers as Map<*, *>)))
                }
                val tmp = java.io.File(urlFile.path + ".tmp"); tmp.writeText(o.toString()); tmp.renameTo(urlFile)
            }
        }
    }
    @Volatile var preferYtDlpUntil = 0L
        private set

    /** La calidad que toca ahora: en "Automática" baja sola con datos móviles. */
    fun effectiveQuality(): EffectiveQuality {
        val s = library.settings
        if (s.dataSaver.value) return EffectiveQuality.Low
        return when (s.audioQuality.value) {
            AudioQuality.High -> EffectiveQuality.High
            AudioQuality.Normal -> EffectiveQuality.Normal
            AudioQuality.Low -> EffectiveQuality.Low
            AudioQuality.Auto -> {
                val cm = ctx.getSystemService(android.content.Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
                if (cm.isActiveNetworkMetered) EffectiveQuality.Low else EffectiveQuality.High
            }
        }
    }

    private fun np(id: String, q: EffectiveQuality): ResolvedAudio {
        val t = System.currentTimeMillis()
        return try {
            resolver.resolve(id, quality = q).also {
                newPipeFails = 0
                PlaybackLog.add(id, "NewPipe", System.currentTimeMillis() - t, true, "${it.bitrate} kbps ${it.mime}")
            }
        } catch (e: Exception) {
            PlaybackLog.add(id, "NewPipe", System.currentTimeMillis() - t, false, e.message ?: e.javaClass.simpleName)
            throw e
        }
    }

    /**
     * NewPipe de verdad falló (no es que se cancelara porque el usuario cambió de canción).
     * Antes cada cancelación contaba como fallo: tras unos toques rápidos se mandaba TODO a yt-dlp
     * por una hora y las canciones nuevas tardaban muchísimo en cargar.
     */
    private fun newPipeFalló() {
        lastNewPipeFail = System.currentTimeMillis()
        if (++newPipeFails >= 3) { preferYtDlpUntil = System.currentTimeMillis() + 20 * 60_000; newPipeFails = 0 }
    }

    /** NewPipe cancelable; anota el fallo sólo si fue un fallo real. */
    private suspend fun npSeguro(id: String, q: EffectiveQuality): ResolvedAudio = try {
        kotlinx.coroutines.runInterruptible(Dispatchers.IO) { np(id, q) }
    } catch (e: kotlinx.coroutines.CancellationException) { throw e
    } catch (e: Exception) {
        if (kotlinx.coroutines.currentCoroutineContext()[Job]?.isActive != false && e !is java.io.InterruptedIOException) newPipeFalló()
        throw e
    }

    private suspend fun yd(id: String, q: EffectiveQuality): ResolvedAudio {
        val t = System.currentTimeMillis()
        return try {
            ytdlp.audio(id, q == EffectiveQuality.Low, q).also {
                PlaybackLog.add(id, "yt-dlp", System.currentTimeMillis() - t, true, "${it.bitrate} kbps ${it.mime}")
            }
        } catch (e: Exception) {
            PlaybackLog.add(id, "yt-dlp", System.currentTimeMillis() - t, false, e.message ?: e.javaClass.simpleName)
            throw e
        }
    }

    /**
     * Bloqueante: se llama desde el hilo de carga de ExoPlayer o desde Dispatchers.IO.
     * Modo Automático: arranca NewPipe (rápido); si en 4 s no contesta, arranca también yt-dlp y gana el primero
     * que traiga audio. Si NewPipe viene fallando, se usa yt-dlp primero durante una hora.
     */
    /** Una búsqueda de audio en curso, compartida por todos los que piden la misma canción. */
    /**
     * La búsqueda de audio corre aparte y el hilo de ExoPlayer sólo espera (ver [SharedFlights]):
     * al cambiar de canción la espera se corta al instante y la caché de esa canción queda libre
     * (antes se quedaba trabada y al volver a ella cargaba para siempre).
     */
    private val audioFlights = SharedFlights<ResolvedAudio>(scope, timeoutMs = 40_000, graceMs = 12_000)

    // ---------- Audio para la TV (Chromecast / DLNA): AAC en m4a, lo que cualquier TV reproduce ----------
    private val castFlights = SharedFlights<ResolvedAudio>(scope, timeoutMs = 40_000, graceMs = 20_000)
    private val castCache = java.util.concurrent.ConcurrentHashMap<String, ResolvedAudio>()

    fun castAudioBlocking(id: String, refresh: Boolean = false): ResolvedAudio {
        if (refresh) castCache.remove(id)
        castCache[id]?.takeIf { it.expiresAt - System.currentTimeMillis() > 10 * 60_000 }?.let { return it }
        return castFlights.getBlocking("cast|$id") {
            (try { kotlinx.coroutines.runInterruptible(Dispatchers.IO) { resolver.resolve(id, preferM4a = true, quality = EffectiveQuality.High) } }
            catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) { resolveNow(id, EffectiveQuality.High) }).also { castCache[id] = it }
        }
    }

    fun resolveAudioBlocking(id: String): ResolvedAudio {
        val q = effectiveQuality()
        val key = "$id|$q"
        cache[key]?.takeIf { it.expiresAt > System.currentTimeMillis() }?.let { return it }
        return try {
            audioFlights.getBlocking(key) { resolveNow(id, q).also { cache[key] = it; saveUrlsSoon() } }
        } finally { listo(id) }
    }

    private suspend fun resolveNow(id: String, q: EffectiveQuality): ResolvedAudio {
        val motor = library.engine.value
        paso(id, "Buscando la canción en YouTube…")
        return when {
            motor == Engine.NewPipe -> npSeguro(id, q)
            motor == Engine.YtDlp || ytDlpForzado(id) -> { paso(id, "Buscando con yt-dlp…"); yd(id, q) }
            // Automático: NewPipe y yt-dlp compiten; si NewPipe viene fallando, yt-dlp sale de una vez
            else -> race(id, q)
        }
    }

    /** Las canciones cuyo enlace de NewPipe dio 403 van por yt-dlp un rato (no para siempre). */
    private fun ytDlpForzado(id: String): Boolean {
        val t = forzarYtDlp[id] ?: return false
        if (System.currentTimeMillis() - t > 30 * 60_000) { forzarYtDlp.remove(id); return false }
        return true
    }

    private suspend fun race(id: String, q: EffectiveQuality): ResolvedAudio = kotlinx.coroutines.coroutineScope {
        val errors = mutableListOf<String>()
        val result = kotlinx.coroutines.CompletableDeferred<ResolvedAudio>()
        var pending = 2 // NewPipe y, si hace falta, yt-dlp
        fun fail(e: Throwable, who: String) = synchronized(errors) {
            if (e is kotlinx.coroutines.CancellationException) return@synchronized
            errors += "$who: ${e.message?.take(80)}"
            if (--pending <= 0 && !result.isCompleted) result.completeExceptionally(IllegalStateException(errors.joinToString(" · ")))
        }
        // fuera de este scope: si gana yt-dlp no hay que esperar a que NewPipe termine
        val first = scope.launch { runCatching { npSeguro(id, q) }.onSuccess { result.complete(it) }.onFailure { fail(it, "NewPipe") } }
        var second: Job? = null
        val starter = launch {
            // si NewPipe falla rápido o tarda más de 4 s, entra yt-dlp
            val ahora = System.currentTimeMillis()
            val espera = if (ahora < preferYtDlpUntil || ahora - lastNewPipeFail < 10 * 60_000) 0L else 4000L
            withTimeoutOrNull(espera) { while (first.isActive) delay(100) }
            if (!result.isCompleted) {
                paso(id, "Probando otro camino (yt-dlp)…")
                second = scope.launch { runCatching { yd(id, q) }.onSuccess { result.complete(it) }.onFailure { fail(it, "yt-dlp") } }
            }
        }
        try { result.await() } finally { first.cancel(); starter.cancel(); second?.cancel() }
    }

    /** Tras un 403 o URL vencida: se olvida la URL y la próxima vez se usa yt-dlp. */
    fun invalidateAudio(id: String) { EffectiveQuality.entries.forEach { cache.remove("$id|$it") }; resolver.invalidate(id); forzarYtDlp[id] = System.currentTimeMillis() }

    /** Resuelve por adelantado (para que la siguiente canción arranque sin esperar a yt-dlp). */
    fun prefetch(id: String) {
        if (library.isDownloaded(id) || cache["$id|${effectiveQuality()}"]?.let { it.expiresAt > System.currentTimeMillis() } == true) return
        scope.launch { runCatching { resolveAudioBlocking(id) } }
    }

    suspend fun search(query: String): List<Song> = withContext(Dispatchers.IO) {
        val primary = runCatching { innerTube.search(query) }.getOrDefault(emptyList())
        if (primary.size >= 5) primary
        else (primary + runCatching { resolver.searchFallback(query) }.getOrDefault(emptyList())).distinctBy { it.id }
    }

    private val pages = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, Any>>()
    @Suppress("UNCHECKED_CAST")
    private fun <T : Any> cached(key: String, load: () -> T): T {
        val now = System.currentTimeMillis()
        pages[key]?.let { (t, v) -> if (now - t < 20 * 60_000) return v as T }
        return load().also { pages[key] = now to it }
    }
    suspend fun searchItems(query: String, filter: SearchFilter) = withContext(Dispatchers.IO) {
        cached("s:${filter.name}:$query") { innerTube.searchItems(query, filter) }
    }
    suspend fun artist(id: String): ArtistPage = withContext(Dispatchers.IO) { cached("a:$id") { innerTube.artist(id) } }
    suspend fun collection(id: String): CollectionPage = withContext(Dispatchers.IO) { cached("c:$id") { innerTube.collection(id) } }
    /** Busca el canal de artista por nombre (para "Ir al artista" desde una canción). */
    suspend fun findArtistId(name: String): String? = runCatching {
        val main = name.split(",", "&", " feat", " ft.", " x ", " y ").first().trim()
        searchItems(main, SearchFilter.Artists).firstOrNull()?.browseId
    }.getOrNull()

    /** (id del video, URL del video sin audio). */
    // Qué video corresponde a cada canción (no cambia) y su enlace (dura unas horas)
    private val videoIds = java.util.concurrent.ConcurrentHashMap<String, String>()
    private val videoUrls = java.util.concurrent.ConcurrentHashMap<String, ResolvedAudio>()
    private val videoLocks = java.util.concurrent.ConcurrentHashMap<String, kotlinx.coroutines.sync.Mutex>()

    /** Id del videoclip de una canción (rápido si ya se buscó). */
    private val noVideo = java.util.Collections.newSetFromMap(java.util.concurrent.ConcurrentHashMap<String, Boolean>())

    /** Id del videoclip de una canción, o null si no tiene videoclip oficial (rápido si ya se buscó). */
    suspend fun videoIdFor(song: Song): String? = withContext(Dispatchers.IO) {
        if (song.id in noVideo) return@withContext null
        videoIds[song.id] ?: runCatching { innerTube.videoFor(song) }.getOrNull()
            ?.also { videoIds[song.id] = it; videoIds[it] = it } ?: run { noVideo += song.id; null }
    }

    /**
     * (id del video, enlace del video sin audio). Se guarda en memoria: volver a una canción o
     * prepararla antes de que suene es instantáneo. [fresh] pide un enlace nuevo (y prueba yt-dlp primero).
     */
    suspend fun resolveVideo(song: Song, fresh: Boolean = false): Pair<String, ResolvedAudio> = withContext(Dispatchers.IO) {
        val vid = videoIdFor(song) ?: error("Esta canción no tiene videoclip oficial")
        val q = library.settings.videoQuality.value
        videoLocks.getOrPut(vid) { kotlinx.coroutines.sync.Mutex() }.withLock {
            if (fresh) videoUrls.remove(vid)
            videoUrls[vid]?.takeIf { it.expiresAt - System.currentTimeMillis() > 10 * 60_000 }?.let { return@withLock vid to it }
            val v = if (fresh) runCatching { ytdlp.video(vid, q) }.getOrElse { resolver.resolveVideo(vid, q) }
                else runCatching { resolver.resolveVideo(vid, q) }.getOrElse { e -> runCatching { ytdlp.video(vid, q) }.getOrElse { throw e } }
            videoUrls[vid] = v
            vid to v
        }
    }

    suspend fun suggestions(query: String) = withContext(Dispatchers.IO) { innerTube.suggestions(query) }

    suspend fun radio(seed: String): List<Song> = withContext(Dispatchers.IO) {
        runCatching { innerTube.radio(seed) }.getOrDefault(emptyList())
            .ifEmpty { runCatching { resolver.related(seed) }.getOrDefault(emptyList()) }
            .let { l -> val h = library.hiddenSongs.value; l.filterIndexed { i, s -> i == 0 || s.id !in h } }
    }

    val videoLyrics by lazy { VideoLyrics(http) }

    private val lyricsCache = java.util.concurrent.ConcurrentHashMap<String, Lyrics>()
    suspend fun lyrics(song: Song, playingSec: Int = 0): Lyrics? = lyricsCache["${song.id}:$playingSec"] ?: lyricsUncached(song, playingSec)?.also {
        lyricsCache["${song.id}:$playingSec"] = it; if (lyricsCache.size > 60) lyricsCache.clear()
    }

    private suspend fun lyricsUncached(song: Song, playingSec: Int): Lyrics? = withContext(Dispatchers.IO) {
        var lrc = runCatching { lyricsProvider.fetch(song, playingSec) }.getOrNull()
            ?.takeIf { it.synced.isNotEmpty() || !it.plain.isNullOrBlank() }
        // Lo que suena es de otra duración que la letra (videoclip con intro, versión distinta): acomodarla al video
        if (lrc != null && lrc.synced.isNotEmpty() && playingSec > 0 && lrc.durationSec > 0 && abs(playingSec - lrc.durationSec) > 3) {
            // Como Mochy: cada línea se mueve al punto del video donde de verdad se canta (intro, escenas, cortes)
            val map = videoLyrics.align(lrc.synced, song.id)
            lrc = when {
                map != null -> lrc.copy(
                    synced = lrc.synced.map { l ->
                        val d = map.deltaAt(l.timeMs)
                        l.copy(timeMs = l.timeMs + d, words = l.words.map { w -> w.copy(timeMs = w.timeMs + d) })
                    }.sortedBy { it.timeMs },
                    alignedToVideo = true, mismatch = false)
                // Sin subtítulos: lo normal es que el video tenga intro → se corre la diferencia (si es razonable)
                playingSec - lrc.durationSec in 4..45 -> lrc.copy(autoOffsetMs = -(playingSec - lrc.durationSec) * 1000L, alignedToVideo = true)
                else -> lrc
            }
        }
        if (lrc != null) return@withContext lrc
        // Respaldo 1: la letra que muestra YouTube Music (sin tiempos)
        val ytm = runCatching { innerTube.lyrics(song.id) }.getOrNull()
        // Respaldo 2: subtítulos hechos a mano del video, que ya vienen sincronizados
        val cues = videoLyrics.captions(song.id)
        val fromCaptions = videoLyrics.asLyrics(cues)
        when {
            fromCaptions.size >= 8 -> Lyrics(fromCaptions, null, "Subtítulos de YouTube")
            ytm != null -> Lyrics(emptyList(), ytm.first, ytm.second ?: "YouTube Music")
            else -> null
        }
    }

    private val extrasCache = java.util.concurrent.ConcurrentHashMap<String, LyricsExtras>()
    suspend fun lyricsExtras(songId: String, lines: List<String>, target: String): LyricsExtras? = withContext(Dispatchers.IO) {
        val k = "$songId:$target:${lines.size}"
        extrasCache[k] ?: lyricsProvider.extras(lines, target)?.also { extrasCache[k] = it }
    }

    // ---------- Descargas ----------
    /** id -> progreso 0..1 (o -1 si falló) */
    private val _progress = MutableStateFlow<Map<String, Float>>(emptyMap())
    val downloadProgress: StateFlow<Map<String, Float>> = _progress.asStateFlow()

    fun download(song: Song) {
        if (library.isDownloaded(song.id) || _progress.value.containsKey(song.id)) return
        _progress.update { it + (song.id to 0f) }
        scope.launch { dlSlots.withPermit {
            val target = library.fileFor(song.id)
            val tmp = File(target.parentFile, "${song.id}.part")
            try {
                val viaYtDlp = library.engine.value != Engine.NewPipe && runCatching {
                    ytdlp.descargar(song.id, tmp) { p -> _progress.update { it + (song.id to p.coerceIn(0f, 1f)) } }
                }.isSuccess
                if (!viaYtDlp) {
                val audio = resolver.resolve(song.id, preferM4a = true)
                // Se baja por pedazos de 1 MB: YouTube limita las descargas de un solo jalón.
                val chunk = 1L shl 20
                var pos = 0L
                var total = -1L
                tmp.outputStream().use { out ->
                    while (total < 0 || pos < total) {
                        val req = Request.Builder().url(audio.url)
                            .header("User-Agent", InnerTube.USER_AGENT)
                            .header("Range", "bytes=$pos-${pos + chunk - 1}")
                            .build()
                        http.newCall(req).execute().use { res ->
                            if (!res.isSuccessful) error("HTTP ${res.code}")
                            if (total < 0) {
                                total = res.header("Content-Range")?.substringAfter("/")?.toLongOrNull()
                                    ?: res.body!!.contentLength()
                            }
                            val bytes = res.body!!.bytes()
                            if (bytes.isEmpty()) error("respuesta vacía")
                            out.write(bytes)
                            pos += bytes.size
                        }
                        _progress.update { it + (song.id to (pos.toFloat() / total).coerceIn(0f, 1f)) }
                    }
                }
                } // fin descarga directa
                tmp.renameTo(target)
                library.markDownloaded(song)
                _progress.update { it - song.id }
            } catch (e: Exception) {
                tmp.delete()
                _progress.update { it + (song.id to -1f) }
                kotlinx.coroutines.delay(3000)
                _progress.update { it - song.id }
            }
        } }
    }

    /** Máximo 2 descargas a la vez (las demás esperan su turno). */
    private val dlSlots = kotlinx.coroutines.sync.Semaphore(2)

    /** Playlists con "Descargar" activado: baja lo que falte, también lo que se agregue después (como Spotify). */
    private fun watchPlaylistDownloads() = scope.launch {
        library.playlists.collect { pls ->
            pls.filter { it.autoDownload }.flatMap { it.songs }.distinctBy { it.id }
                .filter { !library.isDownloaded(it.id) }.forEach { download(it) }
        }
    }

    /** Al apagar "Descargar": borra las de esa playlist que no estén en otra playlist descargada. */
    fun removePlaylistDownloads(id: String) {
        val p = library.playlist(id) ?: return
        val keep = library.playlists.value.filter { it.autoDownload && it.id != id }.flatMap { it.songs }.map { it.id }.toSet()
        p.songs.filter { it.id !in keep }.forEach { s -> library.downloads.value.firstOrNull { it.id == s.id }?.let { library.deleteDownload(it) } }
    }

    // Al final de la clase: aquí ya están creadas todas las propiedades que usa download().
    init { watchPlaylistDownloads() }
}
