package com.osbin.tumbao.cast

import android.content.Context
import android.net.wifi.WifiManager
import com.osbin.tumbao.TumbaoApp
import com.osbin.tumbao.pachanga.NowPlaying
import com.osbin.tumbao.pachanga.onMain
import com.osbin.tumbao.playback.Volume
import com.osbin.tumbao.tv.AndroidTvEngine
import com.osbin.tumbao.tv.TvCast
import com.osbin.tumbao.tv.TvServer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs

/**
 * "Transmitir" como Spotify o las apps de películas: busca las TVs del Wi-Fi (Chromecast/Google TV y Smart TVs
 * con DLNA) y manda la canción a la que elijas. El teléfono sigue llevando la cola: pausa, siguiente y adelantar
 * se pasan a la TV, y el teléfono se calla sólo cuando la TV ya está sonando.
 */
object Transmitir {
    sealed interface State {
        data object Idle : State
        data class Connecting(val name: String) : State
        data class Connected(val name: String, val kind: CastDevice.Kind, val playingOnTv: Boolean) : State
        data class Error(val message: String) : State
    }

    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state
    private val _devices = MutableStateFlow<List<CastDevice>>(emptyList())
    val devices: StateFlow<List<CastDevice>> = _devices
    private val _scanning = MutableStateFlow(false)
    val scanning: StateFlow<Boolean> = _scanning
    /** Aviso corto para mostrar (p. ej. "esta canción sonó en el teléfono"). */
    private val _notice = MutableStateFlow<String?>(null)
    val notice: StateFlow<String?> = _notice

    /** Un error aquí nunca cierra la app: se muestra como aviso y vuelve a sonar el teléfono. */
    private val crashGuard = kotlinx.coroutines.CoroutineExceptionHandler { _, e ->
        android.util.Log.e("Tumbao", "Transmitir", e)
        com.osbin.tumbao.CrashLog.record("Transmitir", e)
        runCatching { onMain { Volume.cast = 1f } }
        _state.value = State.Error("Algo falló al transmitir (${e.javaClass.simpleName}). Sigue sonando en el teléfono.")
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default + crashGuard)
    private var scanJob: Job? = null
    private var syncJob: Job? = null
    private var sink: CastSink? = null
    private val dlna = java.util.concurrent.ConcurrentHashMap<String, DlnaRenderer>()   // id -> aparato
    private var multicast: WifiManager.MulticastLock? = null

    // ---------- Buscar ----------
    fun startScan(ctx: Context) {
        if (scanJob?.isActive == true) return
        _scanning.value = true
        scanJob = scope.launch {
            launch { GoogleCast.startScan(ctx); GoogleCast.routes.collect { publish() } }
            multicast = runCatching {
                (ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager)
                    .createMulticastLock("tumbao:dlna").apply { setReferenceCounted(false); acquire() }
            }.getOrNull()
            var rounds = 0
            while (isActive) {
                val locs = withContext(Dispatchers.IO) { runCatching { Dlna.search(iface = com.osbin.tumbao.pachanga.Pachanga.localIp()) }.getOrDefault(emptySet()) }
                for (l in locs) if (dlna.values.none { it.location == l }) {
                    withContext(Dispatchers.IO) { Dlna.describe(l) }?.let { dlna[l] = it; publish() }
                }
                if (++rounds >= 2) _scanning.value = false
                delay(if (rounds < 3) 3000 else 10_000)
            }
        }
    }

    fun stopScan() {
        scanJob?.cancel(); scanJob = null; _scanning.value = false
        scope.launch { GoogleCast.stopScan() }
        runCatching { multicast?.release() }; multicast = null
    }

    private fun publish() {
        val g = GoogleCast.routes.value.map { CastDevice("cast:" + it.id, it.name, CastDevice.Kind.GoogleCast, it.description) }
        // Una TV con Chromecast también puede salir por DLNA: se deja la de Cast (funciona mejor)
        val names = g.map { it.name.lowercase() }.toSet()
        val d = dlna.values.filter { it.name.lowercase() !in names }
            .map { CastDevice("dlna:" + it.location, it.name, CastDevice.Kind.Dlna, it.manufacturer.ifBlank { "Smart TV" }) }
        _devices.value = (g + d).sortedBy { it.name.lowercase() }
    }

    // ---------- Conectar ----------
    fun connect(ctx: Context, d: CastDevice) {
        scope.launch {
            disconnectNow()
            _state.value = State.Connecting(d.name)
            // el teléfono le pasa el audio a la TV desde su propio servidor en el Wi-Fi
            val base = TvCast.url.value ?: TvCast.start(ctx).getOrElse { _state.value = State.Error(it.message ?: "Sin Wi-Fi"); return@launch }
            val s: CastSink? = when (d.kind) {
                CastDevice.Kind.Dlna -> dlna[d.id.removePrefix("dlna:")]?.let { DlnaSink(it) }
                CastDevice.Kind.GoogleCast -> GoogleCast.connect(d.id.removePrefix("cast:"))?.let { GoogleCastSink.of(it) }
            }
            if (s == null) { _state.value = State.Error("No me pude conectar a ${d.name}. Revisa que esté encendida y en el mismo Wi-Fi."); return@launch }
            sink = s
            _state.value = State.Connected(s.name, d.kind, false)
            syncJob = scope.launch { sync(s, d.kind, base) }
        }
    }

    fun disconnect() { scope.launch { disconnectNow() } }

    private suspend fun disconnectNow() {
        syncJob?.cancel(); syncJob = null
        val s = sink; sink = null
        if (s != null) runCatching { s.stop() }
        if (s is GoogleCastSink) runCatching { GoogleCast.disconnect() }
        onMainSafe { Volume.cast = 1f }
        if (_state.value !is State.Error) _state.value = State.Idle
    }

    // ---------- Mantener la TV al ritmo del teléfono ----------
    private suspend fun sync(s: CastSink, kind: CastDevice.Kind, base: String) {
        val c = CastSync(s, kind, base,
            phone = { runCatching { AndroidTvEngine.now() }.getOrNull() },
            audio = { id -> withContext(Dispatchers.IO) { runCatching { TumbaoApp.repo.castAudioBlocking(id) }.getOrNull() } },
            phoneVolume = { v -> onMainSafe { Volume.cast = v } },
            notice = { _notice.value = it })
        while (scope.isActive) {
            if (!c.step(System.currentTimeMillis())) {
                _state.value = State.Error("Se perdió la conexión con ${s.name}. Sigue sonando en el teléfono.")
                onMainSafe { Volume.cast = 1f }; sink = null; return
            }
            (_state.value as? State.Connected)?.let { st -> if (st.playingOnTv != c.muted) _state.value = st.copy(playingOnTv = c.muted) }
            delay(600)
        }
    }

    fun clearNotice() { _notice.value = null }
    fun clearError() { if (_state.value is State.Error) _state.value = State.Idle }

    private fun <T> onMainSafe(block: () -> T): T? = runCatching { onMain(block) }.getOrNull()
}
