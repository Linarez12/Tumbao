package com.osbin.tumbao.tv

import android.content.Context
import android.net.wifi.WifiManager
import androidx.media3.common.C
import androidx.media3.common.Player
import com.osbin.tumbao.TumbaoApp
import com.osbin.tumbao.data.Song
import com.osbin.tumbao.pachanga.NowPlaying
import com.osbin.tumbao.pachanga.Pachanga
import com.osbin.tumbao.pachanga.onMain
import com.osbin.tumbao.playback.Volume
import com.osbin.tumbao.playback.toSong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** Dónde se escucha mientras la TV muestra la canción. */
enum class TvSound(val label: String, val hint: String) {
    Phone("En el teléfono", "La TV sólo muestra. El sonido sigue en el teléfono o tu bocina"),
    Tv("En la TV", "Suena en la TV y el teléfono se calla"),
    Both("En los dos", "Suena en la TV y en el teléfono a la vez"),
}

/**
 * "Ver en la TV": el teléfono abre una página en el Wi-Fi de la casa y la TV (o una compu) la abre en su navegador.
 * Allí sale la portada, el título, la letra sincronizada y lo que sigue; si se quiere, también el sonido.
 */
object TvCast {
    private val _url = MutableStateFlow<String?>(null)
    val url: StateFlow<String?> = _url
    private val _tvs = MutableStateFlow(0)
    /** Cuántas TVs están mirando ahora. */
    val tvs: StateFlow<Int> = _tvs
    private val _sound = MutableStateFlow(TvSound.Phone)
    val sound: StateFlow<TvSound> = _sound
    private val _control = MutableStateFlow(true)
    /** Se puede pausar/cambiar con el control de la TV. */
    val control: StateFlow<Boolean> = _control
    /** El sonido está saliendo de la TV ahora mismo (el teléfono está callado). */
    private val _tvAudio = MutableStateFlow(false)
    val tvAudio: StateFlow<Boolean> = _tvAudio

    private var server: TvServer? = null
    private var watcher: Job? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default + kotlinx.coroutines.CoroutineExceptionHandler { _, e ->
        com.osbin.tumbao.CrashLog.record("TV", e)
        runCatching { onMain { Volume.tv = 1f } }
    })

    fun setSound(s: TvSound) { _sound.value = s; applyVolume() }
    fun setControl(v: Boolean) { _control.value = v }

    fun start(ctx: Context): Result<String> = runCatching {
        _url.value?.let { return Result.success(it) }
        val ip = Pachanga.localIp() ?: error("Conecta el teléfono al mismo Wi-Fi que la TV.")
        val tumbi = ctx.assets.open("tv/tumbi.svg").use { it.readBytes() }
        val page = ctx.assets.open("tv/index.html").bufferedReader().use { it.readText() }
            .replace("%%TUMBI%%", "data:image/svg+xml;base64," + android.util.Base64.encodeToString(tumbi, android.util.Base64.NO_WRAP))
        var last: Exception? = null
        for (port in PORTS) {
            val s = TvServer(port, AndroidTvEngine, audioOnTv = { _sound.value != TvSound.Phone }, allowControl = { _control.value }) { page }
            try {
                s.start(8000, true)
                server = s
                val link = if (port == 80) "http://$ip" else "http://$ip:$port"
                _url.value = link
                wifiLock = (ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager)
                    .createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "tumbao:tv").apply { setReferenceCounted(false); acquire() }
                watcher = scope.launch { watch() }
                return Result.success(link)
            } catch (e: Exception) { last = e }
        }
        throw last ?: IllegalStateException("No pude abrir la pantalla para la TV")
    }

    fun stop() {
        watcher?.cancel(); watcher = null
        server?.stop(); server = null
        _url.value = null; _tvs.value = 0; _tvAudio.value = false
        onMainSafe { Volume.tv = 1f }
        runCatching { wifiLock?.release() }; wifiLock = null
    }

    /** Cada medio segundo: cuántas TVs hay y si el teléfono se debe callar. */
    private suspend fun watch() {
        while (scope.isActive) {
            _tvs.value = server?.connectedTvs() ?: 0
            applyVolume()
            delay(500)
        }
    }

    /**
     * El teléfono sólo se calla si se eligió "En la TV" Y una TV confirma que ESTA canción ya suena allá.
     * Si la TV no puede (canción bloqueada fuera de YouTube, sonido sin activar, TV apagada), sigue sonando el teléfono.
     */
    private fun applyVolume() {
        val s = server
        val currentId = onMainSafe { Pachanga.player?.currentMediaItem?.mediaId }
        val now = System.currentTimeMillis()
        val tvPlays = s != null && currentId != null && s.audioPlaying(currentId, now)
        // Al cambiar de canción la TV tarda un poco en cargar la nueva: se sigue callado unos segundos
        // (si no, el teléfono sonaría un instante en cada cambio). Si la canción no se puede en la TV, suena el teléfono.
        val tvJustPlayed = s != null && currentId != null && currentId !in s.blockedOnTv && now - s.lastAudioAt() < 6000
        _tvAudio.value = (tvPlays || tvJustPlayed) && _sound.value != TvSound.Phone
        val mute = _sound.value == TvSound.Tv && (tvPlays || tvJustPlayed)
        val want = if (mute) 0f else 1f
        if (Volume.tv != want) onMainSafe { Volume.tv = want }
    }

    private fun <T> onMainSafe(block: () -> T): T? = runCatching { onMain(block) }.getOrNull()

    private val PORTS = listOf(8642, 8643, 8644, 8645, 8646)
}

/** Conecta la pantalla de la TV con el reproductor y las letras de la app. */
internal object AndroidTvEngine : TvEngine {
    private val repo get() = TumbaoApp.repo

    override fun hostName(): String = repo.profiles.current.value.name

    override fun now(): NowPlaying? = onMain {
        val p = Pachanga.player ?: return@onMain null
        val item = p.currentMediaItem ?: return@onMain null
        NowPlaying(item.toSong(), p.currentPosition.coerceAtLeast(0), p.duration.takeIf { it > 0 } ?: (item.mediaMetadata.durationMs ?: 0), p.isPlaying)
    }

    override fun upcoming(limit: Int): List<Song> = onMain {
        val p = Pachanga.player ?: return@onMain emptyList()
        val tl = p.currentTimeline
        if (tl.isEmpty) return@onMain emptyList()
        val out = mutableListOf<Song>()
        var i = p.currentMediaItemIndex
        while (out.size < limit) {
            i = tl.getNextWindowIndex(i, Player.REPEAT_MODE_OFF, p.shuffleModeEnabled)
            if (i == C.INDEX_UNSET) break
            out += p.getMediaItemAt(i).toSong()
        }
        out
    }

    override fun control(action: String) = onMain {
        val p = Pachanga.player ?: return@onMain
        when (action) {
            "play" -> { if (p.playbackState == Player.STATE_IDLE) p.prepare(); p.play() }
            "pause" -> p.pause()
            "toggle" -> if (p.isPlaying) p.pause() else { if (p.playbackState == Player.STATE_IDLE) p.prepare(); p.play() }
            "next" -> p.seekToNext()
            "prev" -> p.seekToPrevious()
        }
    }

    override fun castAudio(id: String, refresh: Boolean) = repo.castAudioBlocking(id, refresh)

    override suspend fun lyrics(song: Song, durationSec: Int): TvLyrics? {
        val l = repo.lyrics(song, durationSec) ?: return null
        val s = repo.library.settings
        val lines = l.synced.map { it.text }.ifEmpty { l.plain?.lines().orEmpty() }
        // La traducción / pronunciación sigue lo que el usuario tiene puesto en la app
        val extras = if ((s.lyricsTranslate.value || s.lyricsRomanize.value) && lines.isNotEmpty())
            runCatching { repo.lyricsExtras(song.id, lines, s.lyricsLang.value) }.getOrNull() else null
        return TvLyrics(
            lines = l.synced, plain = l.plain, source = l.source,
            translation = extras?.translation?.takeIf { s.lyricsTranslate.value && l.synced.isNotEmpty() },
            romanized = extras?.romanized?.takeIf { s.lyricsRomanize.value && l.synced.isNotEmpty() },
        )
    }
}
