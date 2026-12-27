package com.osbin.tumbao.playback

import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.osbin.tumbao.TumbaoApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Comportamientos como Mochy/Metrolist:
 * - Reanudar al conectar audífonos o bocina, si la música se pausó por desconectarlos.
 * - Pausar cuando el volumen queda en 0 y seguir al subirlo.
 */
object Behaviors {
    private var pausedByUnplug = 0L
    private var pausedByMute = false
    private var pausedByCall = false

    fun attach(ctx: Context, p: ExoPlayer, scope: CoroutineScope) {
        val s = TumbaoApp.repo.library.settings
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        p.addListener(object : Player.Listener {
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                if (!playWhenReady && reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY) pausedByUnplug = System.currentTimeMillis()
                if (playWhenReady) { pausedByUnplug = 0; pausedByMute = false }
            }
        })
        val outputs = setOf(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_WIRED_HEADSET,
            AudioDeviceInfo.TYPE_USB_HEADSET) + (if (android.os.Build.VERSION.SDK_INT >= 31) setOf(AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_BLE_SPEAKER) else emptySet())
        am.registerAudioDeviceCallback(object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) {
                if (!s.resumeOnConnect.value || pausedByUnplug == 0L) return
                // sólo si se desconectó hace poco (no al día siguiente)
                if (added.any { it.isSink && it.type in outputs } && System.currentTimeMillis() - pausedByUnplug < 30 * 60_000) {
                    pausedByUnplug = 0
                    Handler(Looper.getMainLooper()).postDelayed({ p.play() }, 1200) // el Bluetooth tarda en estar listo
                }
            }
        }, Handler(Looper.getMainLooper()))
        scope.launch {
            var zeroSince = 0L
            while (isActive) {
                // Sin foco de audio, Android ya no pausa en llamadas: se hace aquí (normal, WhatsApp, Meet…)
                if (s.mixWithOthers.value) {
                    val enLlamada = am.mode == AudioManager.MODE_IN_CALL || am.mode == AudioManager.MODE_IN_COMMUNICATION ||
                        am.mode == AudioManager.MODE_RINGTONE
                    if (enLlamada && p.isPlaying) { pausedByCall = true; p.pause() }
                    else if (!enLlamada && pausedByCall) { pausedByCall = false; p.play() }
                } else pausedByCall = false
                if (s.pauseOnMute.value) {
                    val vol = am.getStreamVolume(AudioManager.STREAM_MUSIC)
                    if (vol == 0 && p.isPlaying) {
                        if (zeroSince == 0L) zeroSince = System.currentTimeMillis()
                        else if (System.currentTimeMillis() - zeroSince > 1500) { pausedByMute = true; p.pause(); zeroSince = 0 }
                    } else zeroSince = 0
                    if (vol > 0 && pausedByMute) { pausedByMute = false; p.play() }
                }
                delay(700)
            }
        }
    }
}
