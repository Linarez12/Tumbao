package com.osbin.tumbao.playback

import android.content.Context
import android.media.audiofx.BassBoost
import android.media.audiofx.DynamicsProcessing
import android.media.audiofx.Equalizer
import android.net.Uri
import android.os.Build
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.exoplayer.ExoPlayer
import com.osbin.tumbao.TumbaoApp
import com.osbin.tumbao.data.Song
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Caché de audio: lo que ya escuchaste vuelve a sonar sin gastar datos (como Metrolist/Kreate). */
@OptIn(UnstableApi::class)
object AudioCache {
    @Volatile private var cache: SimpleCache? = null
    fun get(ctx: Context): SimpleCache = cache ?: synchronized(this) {
        cache ?: SimpleCache(
            File(ctx.cacheDir, "audio"),
            LeastRecentlyUsedCacheEvictor(TumbaoApp.repo.library.settings.cacheMb.value * 1024L * 1024L),
            StandaloneDatabaseProvider(ctx),
        ).also { cache = it }
    }
    fun usedMb(ctx: Context): Long = get(ctx).cacheSpace / (1024 * 1024)
    fun clear(ctx: Context) { val c = get(ctx); c.keys.toList().forEach { runCatching { c.removeResource(it) } } }
}

/** Si la canción está descargada lee el archivo; si no, va por la caché/red. */
@OptIn(UnstableApi::class)
class LocalFirstDataSource(private val local: DataSource, private val remote: DataSource) : DataSource {
    private var active: DataSource? = null
    override fun addTransferListener(l: TransferListener) { local.addTransferListener(l); remote.addTransferListener(l) }
    override fun open(spec: DataSpec): Long {
        val id = spec.uri.takeIf { it.scheme == SONG_SCHEME }?.lastPathSegment
        val file = id?.let { TumbaoApp.repo.library.fileFor(it) }
        return if (file != null && file.exists()) { active = local; local.open(spec.withUri(Uri.fromFile(file))) }
        else { active = remote; remote.open(spec) }
    }
    override fun read(buffer: ByteArray, offset: Int, length: Int) = active!!.read(buffer, offset, length)
    override fun getUri() = active?.uri
    override fun getResponseHeaders() = active?.responseHeaders ?: emptyMap()
    override fun close() { try { active?.close() } finally { active = null } }

    class Factory(private val local: DataSource.Factory, private val remote: DataSource.Factory) : DataSource.Factory {
        override fun createDataSource() = LocalFirstDataSource(local.createDataSource(), remote.createDataSource())
    }
}

/**
 * Efectos de sonido sobre la sesión de audio del reproductor:
 * velocidad/tono, saltar silencios, ecualizador, refuerzo de graves y nivelado de volumen.
 */
@OptIn(UnstableApi::class)
object AudioFx {
    var player: ExoPlayer? = null
        private set
    private var eq: Equalizer? = null
    private var bass: BassBoost? = null
    private var dyn: DynamicsProcessing? = null
    private var job: Job? = null

    data class EqInfo(val bands: List<Int>, val minMb: Int, val maxMb: Int, val presets: List<String>)
    private val _info = MutableStateFlow<EqInfo?>(null)
    val info: StateFlow<EqInfo?> = _info.asStateFlow()

    /** Presets propios (en dB, se reparten sobre las bandas que tenga el teléfono). */
    val PRESETS = linkedMapOf(
        "Plano" to floatArrayOf(0f, 0f, 0f, 0f, 0f),
        "Bajos" to floatArrayOf(6f, 4f, 0f, 0f, 1f),
        "Reggaetón" to floatArrayOf(5f, 3f, -1f, 1f, 3f),
        "Voces" to floatArrayOf(-2f, 0f, 4f, 3f, 0f),
        "Acústico" to floatArrayOf(3f, 1f, 1f, 2f, 3f),
        "Rock" to floatArrayOf(4f, 2f, -2f, 2f, 4f),
        "Electrónica" to floatArrayOf(5f, 2f, 0f, 2f, 5f),
        "Audífonos baratos" to floatArrayOf(3f, 1f, 0f, 2f, 4f),
        "Noche (suave)" to floatArrayOf(-1f, 0f, 1f, -1f, -4f),
    )

    fun attach(p: ExoPlayer, scope: CoroutineScope) {
        player = p
        val s = TumbaoApp.repo.library.settings
        p.audioSessionId.takeIf { it != C.AUDIO_SESSION_ID_UNSET }?.let { initEffects(it) }
        job = scope.launch {
            launch { combine(s.speed, s.pitch) { a, b -> a to b }.collect { (sp, pi) -> p.playbackParameters = PlaybackParameters(sp, pi) } }
            launch { s.skipSilence.collect { p.skipSilenceEnabled = it } }
            launch { combine(s.eqEnabled, s.eqLevels) { on, lv -> on to lv }.collect { applyEq() } }
            launch { s.bass.collect { applyEq() } }
            launch { s.normalize.collect { applyDyn(it) } }
        }
    }

    fun onSessionId(id: Int) { release(effectsOnly = true); initEffects(id) }

    private fun initEffects(session: Int) {
        eq = runCatching { Equalizer(0, session) }.getOrNull()
        bass = runCatching { BassBoost(0, session) }.getOrNull()
        eq?.let { e ->
            val r = e.bandLevelRange
            _info.value = EqInfo((0 until e.numberOfBands).map { e.getCenterFreq(it.toShort()) / 1000 }, r[0].toInt(), r[1].toInt(), PRESETS.keys.toList())
        }
        if (Build.VERSION.SDK_INT >= 28) dyn = runCatching { buildDyn(session) }.getOrNull()
        applyEq(); applyDyn(TumbaoApp.repo.library.settings.normalize.value)
    }

    /** Niveles de un preset para N bandas (interpola los 5 puntos del preset). */
    fun presetLevels(name: String, bands: Int, min: Int, max: Int): List<Int> {
        val pts = PRESETS[name] ?: return List(bands) { 0 }
        return (0 until bands).map { i ->
            val x = if (bands == 1) 0f else i * (pts.size - 1f) / (bands - 1f)
            val lo = x.toInt().coerceAtMost(pts.size - 1); val hi = (lo + 1).coerceAtMost(pts.size - 1)
            val db = pts[lo] + (pts[hi] - pts[lo]) * (x - lo)
            (db * 100).toInt().coerceIn(min, max)
        }
    }

    fun applyEq() {
        val s = TumbaoApp.repo.library.settings
        eq?.let { e ->
            runCatching {
                e.enabled = s.eqEnabled.value
                val levels = s.eqLevels.value.split(",").mapNotNull { it.trim().toIntOrNull() }
                for (b in 0 until e.numberOfBands) e.setBandLevel(b.toShort(), (levels.getOrNull(b) ?: 0).toShort())
            }
        }
        bass?.let { b -> runCatching {
            val st = s.bass.value
            b.enabled = s.eqEnabled.value && st > 0
            if (b.strengthSupported) b.setStrength(st.coerceIn(0, 1000).toShort())
        } }
    }

    @androidx.annotation.RequiresApi(28)
    private fun buildDyn(session: Int): DynamicsProcessing {
        val cfg = DynamicsProcessing.Config.Builder(DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION, 2,
            false, 0, true, 1, false, 0, true).build()
        val d = DynamicsProcessing(0, session, cfg)
        // Compresor suave + limitador: canciones bajitas suben y las muy fuertes no revientan
        val band = DynamicsProcessing.MbcBand(true, 20000f, 5f, 120f, 3f, -26f, 8f, -90f, 1f, 0f, 7f)
        d.setMbcBandAllChannelsTo(0, band)
        d.setLimiterAllChannelsTo(DynamicsProcessing.Limiter(true, true, 0, 1f, 60f, 10f, -1.5f, 0f))
        return d
    }

    private fun applyDyn(on: Boolean) { runCatching { dyn?.enabled = on } }

    fun release(effectsOnly: Boolean = false) {
        runCatching { eq?.release() }; runCatching { bass?.release() }; runCatching { dyn?.release() }
        eq = null; bass = null; dyn = null
        if (!effectsOnly) { job?.cancel(); player = null }
    }
}

/** Volumen final = el que elige el anfitrión × fundido entre canciones × desvanecido del temporizador. */
object Volume {
    @Volatile var base = 1f; set(v) { field = v.coerceIn(0f, 1f); apply() }
    @Volatile var fade = 1f; set(v) { field = v.coerceIn(0f, 1f); apply() }
    @Volatile var sleep = 1f; set(v) { field = v.coerceIn(0f, 1f); apply() }
    /** 0 cuando la música está sonando en la TV y no debe sonar también en el teléfono. */
    @Volatile var tv = 1f; set(v) { field = v.coerceIn(0f, 1f); apply() }
    /** 0 mientras se transmite a un Chromecast / TV con DLNA y ya suena allá. */
    @Volatile var cast = 1f; set(v) { field = v.coerceIn(0f, 1f); apply() }
    fun apply() { AudioFx.player?.volume = base * fade * sleep * tv * cast }
}

/**
 * Fundido entre canciones: baja el volumen al final de una y lo sube al empezar la siguiente.
 * (Con un solo reproductor no se pueden encimar dos canciones; esto evita los cortes bruscos.)
 */
object Crossfade {
    fun run(p: Player, scope: CoroutineScope) = scope.launch {
        val s = TumbaoApp.repo.library.settings
        while (isActive) {
            val secs = s.crossfade.value
            if (secs <= 0 || !p.isPlaying) { if (Volume.fade != 1f && secs <= 0) Volume.fade = 1f; delay(250); continue }
            val fadeMs = secs * 1000f
            val pos = p.currentPosition; val dur = p.duration
            val out = if (dur > 0 && p.hasNextMediaItem() && p.repeatMode != Player.REPEAT_MODE_ONE) ((dur - pos) / fadeMs) else 1f
            val inn = pos / (fadeMs * 0.6f)
            Volume.fade = minOf(out, inn, 1f).coerceAtLeast(0f)
            delay(80)
        }
    }
}

/** Temporizador para dormir: pausa con desvanecido, o al terminar la canción. */
object SleepTimer {
    private val _endsAt = MutableStateFlow<Long?>(null)
    val endsAt: StateFlow<Long?> = _endsAt.asStateFlow()
    private val _endOfSong = MutableStateFlow(false)
    val endOfSong: StateFlow<Boolean> = _endOfSong.asStateFlow()
    private var job: Job? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    fun start(minutes: Int) {
        cancel()
        _endsAt.value = System.currentTimeMillis() + minutes * 60_000L
        job = scope.launch {
            while (true) {
                val left = (_endsAt.value ?: return@launch) - System.currentTimeMillis()
                val p = AudioFx.player
                if (left <= 0) { p?.pause(); Volume.sleep = 1f; _endsAt.value = null; return@launch }
                if (left < 15_000) Volume.sleep = (left / 15_000f).coerceIn(0.05f, 1f)
                delay(500)
            }
        }
    }

    fun atEndOfSong() { cancel(); _endOfSong.value = true }
    fun cancel() { job?.cancel(); job = null; _endsAt.value = null; _endOfSong.value = false; Volume.sleep = 1f }

    /** Lo llama el servicio al cambiar de canción. Devuelve true si debe pausar. */
    internal fun consumeEndOfSong(): Boolean = _endOfSong.value.also { if (it) _endOfSong.value = false }
}

/** SponsorBlock: segmentos "music_offtopic" (partes sin música en videos musicales). */
object SponsorBlock {
    private val cache = java.util.concurrent.ConcurrentHashMap<String, List<LongRange>>()
    private val _skipped = MutableStateFlow(0L)
    /** Cambia cada vez que se salta algo (la UI muestra un aviso). */
    val skipped: StateFlow<Long> = _skipped.asStateFlow()

    suspend fun segments(id: String): List<LongRange> = cache[id] ?: withContext(Dispatchers.IO) {
        runCatching {
            val url = "https://sponsor.ajay.app/api/skipSegments".toHttpUrl().newBuilder()
                .addQueryParameter("videoID", id).addQueryParameter("categories", "[\"music_offtopic\"]").build()
            TumbaoApp.repo.http.newCall(Request.Builder().url(url).build()).execute().use { r ->
                if (r.code == 404) emptyList()
                else {
                    val a = JSONArray(r.body!!.string())
                    (0 until a.length()).map { a.getJSONObject(it).getJSONArray("segment") }
                        .map { (it.getDouble(0) * 1000).toLong()..(it.getDouble(1) * 1000).toLong() }
                }
            }
        }.getOrDefault(emptyList()).also { cache[id] = it }
    }

    /** Vigila la posición y salta los segmentos. */
    fun watch(p: Player, scope: CoroutineScope) = scope.launch {
        var segs: List<LongRange> = emptyList(); var forId: String? = null
        while (isActive) {
            val id = p.currentMediaItem?.mediaId
            if (!TumbaoApp.repo.library.settings.sponsorBlock.value || id == null || TumbaoApp.repo.library.isDownloaded(id)) { delay(1000); continue }
            if (id != forId) { forId = id; segs = emptyList(); segs = segments(id) }
            if (p.isPlaying && segs.isNotEmpty()) {
                val pos = p.currentPosition
                segs.firstOrNull { pos in it && it.last - pos > 1000 }?.let { seg ->
                    val dur = p.duration
                    if (dur > 0 && seg.last >= dur - 1500) { if (p.hasNextMediaItem()) p.seekToNextMediaItem() } else p.seekTo(seg.last)
                    _skipped.value = System.currentTimeMillis()
                }
            }
            delay(400)
        }
    }
}

/** Guarda la cola para retomarla al abrir la app (como Kreate/Metrolist). */
object QueueStore {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("queue", Context.MODE_PRIVATE)

    fun save(ctx: Context, p: Player) {
        if (p.mediaItemCount == 0) return
        val items = JSONArray()
        val from = (p.currentMediaItemIndex - 50).coerceAtLeast(0)
        val to = (p.currentMediaItemIndex + 200).coerceAtMost(p.mediaItemCount)
        for (i in from until to) items.put(p.getMediaItemAt(i).toSong().toJson())
        prefs(ctx).edit().putString("items", items.toString()).putInt("index", p.currentMediaItemIndex - from)
            .putLong("pos", p.currentPosition.coerceAtLeast(0)).apply()
    }

    fun restore(ctx: Context, p: Player) {
        if (p.mediaItemCount > 0) return
        val pr = prefs(ctx)
        val songs = runCatching { JSONArray(pr.getString("items", "[]")).let { a -> (0 until a.length()).map { Song.fromJson(a.getJSONObject(it)) } } }
            .getOrDefault(emptyList())
        if (songs.isEmpty()) return
        val idx = pr.getInt("index", 0).coerceIn(0, songs.lastIndex)
        p.setMediaItems(songs.map { it.toMediaItem() }, idx, pr.getLong("pos", 0))
        p.playWhenReady = false
    }
}

/** Mide cuánto se escuchó de verdad cada canción y lo anota para el Recap. */
class ListenTracker {
    private var song: Song? = null
    private var accMs = 0L
    private var since: Long? = null

    fun onPlaying(playing: Boolean) {
        val now = System.currentTimeMillis()
        if (playing && since == null) since = now
        if (!playing) since?.let { accMs += now - it; since = null }
    }

    fun onNewSong(next: Song?, playing: Boolean) {
        flush()
        song = next; accMs = 0; since = if (playing) System.currentTimeMillis() else null
    }

    fun flush() {
        val s = song ?: return
        val total = accMs + (since?.let { System.currentTimeMillis() - it } ?: 0)
        runCatching { TumbaoApp.repo.library.plays.add(s, (total / 1000).toInt()) }
        song = null; accMs = 0; since = null
    }
}

/** Aleatorio "inteligente": reparte a los artistas para que no suene el mismo dos veces seguidas. */
fun smartShuffle(songs: List<Song>): List<Song> {
    val queues = songs.shuffled().groupBy { it.artist.lowercase() }.mapValues { ArrayDeque(it.value) }.toMutableMap()
    val out = ArrayList<Song>(songs.size)
    var last: String? = null
    while (queues.isNotEmpty()) {
        // El artista con más canciones pendientes (distinto al anterior); empates al azar
        val pick = queues.entries.filter { it.key != last }.shuffled().maxByOrNull { it.value.size }
            ?: queues.entries.first()
        out += pick.value.removeFirst()
        last = pick.key
        if (pick.value.isEmpty()) queues.remove(pick.key)
    }
    return out
}

/** Fuentes de datos del reproductor, para quien necesite "escuchar" una canción o video (sincronía de videos). */
object PlayerSources {
    @Volatile var songs: androidx.media3.datasource.DataSource.Factory? = null
    /** Sin caché: para escuchar el audio de un videoclip sin llenar la caché de canciones. */
    @Volatile var listen: androidx.media3.datasource.DataSource.Factory? = null
}
