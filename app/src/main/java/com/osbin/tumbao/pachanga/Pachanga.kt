package com.osbin.tumbao.pachanga

import android.content.Context
import android.net.wifi.WifiManager
import android.os.Handler
import android.os.Looper
import androidx.media3.common.C
import androidx.media3.common.Player
import com.osbin.tumbao.TumbaoApp
import com.osbin.tumbao.data.Song
import com.osbin.tumbao.playback.toMediaItem
import com.osbin.tumbao.playback.toSong
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.runBlocking
import java.io.File
import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.random.Random

/** Ejecuta en el hilo principal (ExoPlayer sólo se toca desde ahí) y espera el resultado. */
private val main = Handler(Looper.getMainLooper())
internal fun <T> onMain(block: () -> T): T {
    if (Looper.myLooper() == Looper.getMainLooper()) return block()
    val latch = CountDownLatch(1)
    var r: Result<T>? = null
    main.post { r = runCatching(block); latch.countDown() }
    if (!latch.await(4, TimeUnit.SECONDS)) error("El reproductor no respondió")
    return r!!.getOrThrow()
}

/** Conecta la Pachanga con el ExoPlayer de PlaybackService. */
private class AndroidEngine : PachangaEngine {
    private val repo get() = TumbaoApp.repo
    private fun player(): Player = Pachanga.player ?: error("Abre Tumbao en el teléfono del anfitrión")

    override fun hostName() = repo.profiles.current.value.name
    override fun hostAvatar(): ByteArray? = repo.profiles.current.value.avatarPath?.let { runCatching { File(it).readBytes() }.getOrNull() }

    override fun now(): NowPlaying? = onMain {
        val p = Pachanga.player ?: return@onMain null
        val item = p.currentMediaItem ?: return@onMain null
        NowPlaying(item.toSong(), p.currentPosition.coerceAtLeast(0), p.duration.takeIf { it > 0 } ?: ((item.mediaMetadata.durationMs) ?: 0), p.isPlaying)
    }

    /** Índices de lo que viene, en el orden real de reproducción. */
    private fun upcomingIndices(p: Player, limit: Int): List<Int> {
        val tl = p.currentTimeline
        if (tl.isEmpty) return emptyList()
        val out = mutableListOf<Int>()
        var i = p.currentMediaItemIndex
        while (out.size < limit) {
            i = tl.getNextWindowIndex(i, Player.REPEAT_MODE_OFF, p.shuffleModeEnabled)
            if (i == C.INDEX_UNSET) break
            out += i
        }
        return out
    }

    override fun upcoming(limit: Int): List<Song> = onMain {
        val p = Pachanga.player ?: return@onMain emptyList()
        upcomingIndices(p, limit).map { p.getMediaItemAt(it).toSong() }
    }

    override fun add(song: Song, guestIds: Set<String>): Int = onMain {
        val p = player()
        if (p.mediaItemCount == 0) {
            p.setMediaItem(song.toMediaItem()); p.prepare(); p.play()
            return@onMain 0
        }
        p.shuffleModeEnabled = false // en Pachanga se respeta el orden de llegada
        val cur = p.currentMediaItemIndex
        var at = cur + 1
        for (i in cur + 1 until p.mediaItemCount) if (p.getMediaItemAt(i).mediaId in guestIds) at = i + 1
        p.addMediaItem(at, song.toMediaItem())
        if (!p.isPlaying && p.playbackState == Player.STATE_ENDED) { p.seekTo(at, 0); p.play() }
        at - cur
    }

    override fun skip() = onMain { player().seekToNext() }

    override fun search(q: String): List<Song> = runBlocking { repo.search(q) }

    override fun control(action: String) = onMain {
        val p = player()
        when (action) {
            "play" -> { if (p.playbackState == Player.STATE_IDLE) p.prepare(); p.play() }
            "pause" -> p.pause()
            "toggle" -> if (p.isPlaying) p.pause() else { if (p.playbackState == Player.STATE_IDLE) p.prepare(); p.play() }
            "next" -> p.seekToNext()
            "prev" -> p.seekToPrevious()
        }
    }

    override fun volume(): Float = com.osbin.tumbao.playback.Volume.base
    override fun setVolume(v: Float) = onMain { com.osbin.tumbao.playback.Volume.base = v }

    override fun move(from: Int, to: Int) = onMain {
        val p = player()
        val idx = upcomingIndices(p, 200)
        if (from !in idx.indices || to !in idx.indices || from == to) return@onMain
        p.moveMediaItem(idx[from], idx[to])
    }

    override fun remove(songId: String) = onMain {
        val p = player()
        upcomingIndices(p, 500).firstOrNull { p.getMediaItemAt(it).mediaId == songId }?.let { p.removeMediaItem(it) }; Unit
    }

    /** Para cada persona: radio de 2 de sus canciones; se intercalan y se marca a quién le late cada una. */
    override fun recommend(seeds: Map<String, List<String>>): List<Pair<Song, List<String>>> = runBlocking {
        val who = LinkedHashMap<String, MutableList<String>>()
        val byId = LinkedHashMap<String, Song>()
        val lists = seeds.map { (name, ids) ->
            name to ids.shuffled().take(2).flatMap { id -> runCatching { repo.radio(id).drop(1).take(15) }.getOrDefault(emptyList()) }
        }
        val maxLen = lists.maxOfOrNull { it.second.size } ?: 0
        for (i in 0 until maxLen) for ((name, l) in lists) l.getOrNull(i)?.let { s ->
            byId.putIfAbsent(s.id, s); who.getOrPut(s.id) { mutableListOf() }.let { if (name !in it) it += name }
        }
        // Primero lo que coincide entre más personas
        byId.values.sortedByDescending { who[it.id]?.size ?: 0 }.map { it to who[it.id].orEmpty() }
    }
}

/** Estado global de la Pachanga del anfitrión. */
object Pachanga {
    /** Lo pone PlaybackService al crearse. */
    @Volatile var player: Player? = null

    private val _server = MutableStateFlow<PachangaServer?>(null)
    val server: StateFlow<PachangaServer?> = _server
    private val _url = MutableStateFlow<String?>(null)
    val url: StateFlow<String?> = _url
    private var wifiLock: WifiManager.WifiLock? = null

    fun localIp(): String? = runCatching {
        NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback && !it.isVirtual }
            .sortedBy { n -> when { n.name.startsWith("wlan") -> 0; n.name.startsWith("ap") || n.name.startsWith("swlan") -> 1; else -> 2 } }
            .flatMap { it.inetAddresses.toList() }
            .firstOrNull { it is Inet4Address && it.isSiteLocalAddress }?.hostAddress
    }.getOrNull()

    /** Arranca el servidor. Devuelve el enlace para el QR o un error entendible. */
    fun start(ctx: Context): Result<String> = runCatching {
        _server.value?.let { return Result.success(_url.value!!) }
        val ip = localIp() ?: error("Conéctate a una red Wi-Fi o activa tu zona Wi-Fi (hotspot) para armar la Pachanga.")
        val page = ctx.assets.open("pachanga/index.html").bufferedReader().readText()
        val pin = Random.nextInt(1000, 10000).toString()
        var last: Exception? = null
        for (port in 8788..8798) {
            val peer = runCatching { ctx.assets.open("pachanga/peerjs.min.js").bufferedReader().use { it.readText() } }.getOrNull()
            val s = PachangaServer(port, AndroidEngine(), pin, peer) { page }
            try {
                s.start(8000, true)
                _server.value = s
                s.hostTaste = tasteSeeds()
                val link = "http://$ip:$port/?c=$pin"
                PachangaDiscovery.advertise(ctx, port, pin, repo().profiles.current.value.name)
                _url.value = link
                wifiLock = (ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager)
                    .createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "tumbao:pachanga").apply { setReferenceCounted(false); acquire() }
                return Result.success(link)
            } catch (e: Exception) { last = e }
        }
        throw last ?: IllegalStateException("No pude abrir la Pachanga")
    }

    private fun repo() = TumbaoApp.repo

    /** Lo que más escucha este perfil (para las recomendaciones del grupo). */
    fun tasteSeeds(): List<String> {
        val lib = repo().library
        return (lib.mostPlayed.value + lib.favorites.value.take(10) + lib.history.value.take(10)).map { it.id }.distinct().take(10)
    }

    fun stop() {
        RemoteHost.stop()
        PachangaDiscovery.stopAdvertising()
        _server.value?.stop()
        _server.value = null
        _url.value = null
        runCatching { wifiLock?.release() }
        wifiLock = null
    }
}
