package com.osbin.tumbao.playback

import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.abs

/**
 * ¿Dónde suena? (como el selector de dispositivos de Spotify):
 * automático, sólo este teléfono, una bocina/audífonos conectados, o la bocina Y el teléfono a la vez.
 */
@OptIn(UnstableApi::class)
object AudioOutput {
    enum class Mode { Auto, Phone, Device, Both }

    data class Out(val id: Int, val name: String, val kind: Kind)
    enum class Kind(val label: String) { Bluetooth("Bluetooth"), Wired("Audífonos con cable"), Usb("USB"), Other("Salida de audio") }

    private val _devices = MutableStateFlow<List<Out>>(emptyList())
    /** Bocinas y audífonos conectados (sin contar el altavoz del teléfono). */
    val devices: StateFlow<List<Out>> = _devices
    private val _mode = MutableStateFlow(Mode.Auto)
    val mode: StateFlow<Mode> = _mode
    private val _target = MutableStateFlow<Int?>(null)
    /** Dispositivo elegido para Device/Both. */
    val target: StateFlow<Int?> = _target
    private val _echoMs = MutableStateFlow(220)
    /** Cuánto se retrasa el teléfono en "Ambos" para ir parejo con la bocina (el Bluetooth siempre llega tarde). */
    val echoDelayMs: StateFlow<Int> = _echoMs
    private val _notice = MutableStateFlow<String?>(null)
    val notice: StateFlow<String?> = _notice

    private var am: AudioManager? = null
    private var ctx: Context? = null
    private var echo: ExoPlayer? = null
    private var echoJob: Job? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private fun kindOf(t: Int) = when (t) {
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> Kind.Bluetooth
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_LINE_ANALOG -> Kind.Wired
        AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_HEADSET -> Kind.Usb
        else -> if (Build.VERSION.SDK_INT >= 31 && (t == AudioDeviceInfo.TYPE_BLE_HEADSET || t == AudioDeviceInfo.TYPE_BLE_SPEAKER)) Kind.Bluetooth else Kind.Other
    }

    private val useful = setOf(
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_WIRED_HEADSET,
        AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_LINE_ANALOG,
    ) + (if (Build.VERSION.SDK_INT >= 31) setOf(AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_BLE_SPEAKER) else emptySet())

    fun init(context: Context) {
        if (am != null) return
        ctx = context.applicationContext
        val m = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        am = m
        _echoMs.value = context.getSharedPreferences("audio_output", Context.MODE_PRIVATE).getInt("echo_ms", 220)
        refresh()
        m.registerAudioDeviceCallback(object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) = refresh()
            override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) {
                refresh()
                val t = _target.value
                if (t != null && _devices.value.none { it.id == t } && _mode.value != Mode.Auto && _mode.value != Mode.Phone) {
                    _notice.value = "Se desconectó la bocina: ahora suena en el teléfono"
                    select(Mode.Auto)
                }
            }
        }, Handler(Looper.getMainLooper()))
    }

    private fun refresh() {
        val m = am ?: return
        _devices.value = m.getDevices(AudioManager.GET_DEVICES_OUTPUTS).filter { it.type in useful }
            .map { Out(it.id, it.productName?.toString()?.takeIf { n -> n.isNotBlank() && n != Build.MODEL } ?: kindOf(it.type).label, kindOf(it.type)) }
            .distinctBy { it.name + it.kind }
    }

    private fun info(id: Int?) = am?.getDevices(AudioManager.GET_DEVICES_OUTPUTS)?.firstOrNull { it.id == id }
    private fun speaker() = am?.getDevices(AudioManager.GET_DEVICES_OUTPUTS)?.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }

    fun select(mode: Mode, deviceId: Int? = null) {
        val dev = deviceId ?: _target.value ?: _devices.value.firstOrNull()?.id
        if ((mode == Mode.Device || mode == Mode.Both) && info(dev) == null) {
            _notice.value = "No hay bocina conectada. Conéctala por Bluetooth primero."
            return
        }
        _mode.value = mode; _target.value = if (mode == Mode.Device || mode == Mode.Both) dev else _target.value
        apply()
    }

    fun setEchoDelay(ms: Int) {
        _echoMs.value = ms.coerceIn(0, 800)
        ctx?.getSharedPreferences("audio_output", Context.MODE_PRIVATE)?.edit()?.putInt("echo_ms", _echoMs.value)?.apply()
    }

    fun clearNotice() { _notice.value = null }

    /** Se llama al crear el reproductor y cada vez que cambia la elección. */
    fun apply() {
        val p = AudioFx.player ?: return
        when (_mode.value) {
            Mode.Auto -> { p.setPreferredAudioDevice(null); stopEcho() }
            Mode.Phone -> { p.setPreferredAudioDevice(speaker()); stopEcho() }
            Mode.Device -> { p.setPreferredAudioDevice(info(_target.value)); stopEcho() }
            Mode.Both -> { p.setPreferredAudioDevice(info(_target.value)); startEcho(p) }
        }
    }

    /**
     * "Ambos": un segundo reproductor por el altavoz del teléfono con la misma canción (sale de la caché, no gasta
     * datos de más), siguiendo al principal con el retraso del Bluetooth para que no se oiga eco.
     */
    private fun startEcho(main: ExoPlayer) {
        val c = ctx ?: return
        val src = PlayerSources.songs ?: return
        val e = echo ?: ExoPlayer.Builder(c).setMediaSourceFactory(DefaultMediaSourceFactory(src)).build().also { echo = it }
        e.setPreferredAudioDevice(speaker())
        echoJob?.cancel()
        echoJob = scope.launch {
            var loadedFor: String? = null
            while (isActive) {
                val item = main.currentMediaItem
                if (item == null) { e.playWhenReady = false; delay(300); continue }
                if (item.mediaId != loadedFor) { loadedFor = item.mediaId; e.setMediaItem(item); e.prepare() }
                e.volume = main.volume
                val speed = main.playbackParameters.speed
                val target = (main.currentPosition - _echoMs.value).coerceAtLeast(0)
                val diff = e.currentPosition - target
                when {
                    e.playbackState != Player.STATE_READY && e.playbackState != Player.STATE_BUFFERING -> {}
                    abs(diff) > 900 -> { e.seekTo(target); e.playbackParameters = PlaybackParameters(speed) }
                    abs(diff) > 25 -> e.playbackParameters = PlaybackParameters(speed * if (diff > 0) 0.97f else 1.03f)
                    else -> e.playbackParameters = PlaybackParameters(speed)
                }
                e.playWhenReady = main.isPlaying && main.currentPosition >= _echoMs.value
                delay(120)
            }
        }
    }

    private fun stopEcho() {
        echoJob?.cancel(); echoJob = null
        echo?.release(); echo = null
    }

    fun release() { stopEcho() }

    /** Texto corto para mostrar dónde está sonando. */
    fun label(): String {
        val dev = _devices.value.firstOrNull { it.id == _target.value }
        return when (_mode.value) {
            Mode.Auto -> "Automático"
            Mode.Phone -> "Este teléfono"
            Mode.Device -> dev?.name ?: "Bocina"
            Mode.Both -> "${dev?.name ?: "Bocina"} + teléfono"
        }
    }
}
