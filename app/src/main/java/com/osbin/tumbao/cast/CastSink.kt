package com.osbin.tumbao.cast

/** Lo que se manda a la TV para que lo ponga. */
data class CastItem(
    val songId: String, val url: String, val mime: String,
    val title: String, val artist: String, val artUrl: String,
    val durationMs: Long, val startMs: Long,
)

/** Lo que la TV dice que está haciendo. */
data class SinkStatus(val songId: String?, val positionMs: Long, val playing: Boolean, val buffering: Boolean, val ended: Boolean)

/** Una TV a la que se está transmitiendo (Chromecast o DLNA). Todas las llamadas pueden tardar: van fuera del hilo principal. */
interface CastSink {
    val name: String
    suspend fun load(item: CastItem)
    suspend fun play()
    suspend fun pause()
    suspend fun seek(ms: Long)
    suspend fun status(): SinkStatus?
    suspend fun stop()
    /** Se desconectó solo (la TV se apagó, cambió de app…). */
    val lost: Boolean
}

/** Una TV encontrada en el Wi-Fi. */
data class CastDevice(val id: String, val name: String, val kind: Kind, val detail: String = "") {
    enum class Kind { GoogleCast, Dlna }
}
