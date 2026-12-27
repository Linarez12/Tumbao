package com.osbin.tumbao.cast

import android.content.Context
import android.net.Uri
import androidx.mediarouter.media.MediaRouteSelector
import androidx.mediarouter.media.MediaRouter
import com.google.android.gms.cast.CastMediaControlIntent
import com.google.android.gms.cast.MediaInfo
import com.google.android.gms.cast.MediaLoadRequestData
import com.google.android.gms.cast.MediaMetadata
import com.google.android.gms.cast.MediaSeekOptions
import com.google.android.gms.cast.MediaStatus
import com.google.android.gms.cast.framework.CastContext
import com.google.android.gms.cast.framework.CastSession
import com.google.android.gms.cast.framework.OptionsProvider
import com.google.android.gms.cast.framework.SessionManagerListener
import com.google.android.gms.cast.framework.SessionProvider
import com.google.android.gms.cast.framework.media.CastMediaOptions
import com.google.android.gms.common.images.WebImage
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.Executors

/**
 * Google Cast con el receptor estándar de Google (no hace falta registrar nada):
 * la TV muestra la portada, el título y el artista, y reproduce el audio que le pasa el teléfono.
 */
class TumbaoCastOptions : OptionsProvider {
    override fun getCastOptions(context: Context): com.google.android.gms.cast.framework.CastOptions =
        com.google.android.gms.cast.framework.CastOptions.Builder()
            .setReceiverApplicationId(CastMediaControlIntent.DEFAULT_MEDIA_RECEIVER_APPLICATION_ID)
            // Tumbao ya tiene su propia notificación y controles: Cast no pone otros
            .setCastMediaOptions(CastMediaOptions.Builder().setNotificationOptions(null).setMediaSessionEnabled(false).build())
            .setStopReceiverApplicationWhenEndingSession(true)
            .build()

    override fun getAdditionalSessionProviders(context: Context): List<SessionProvider>? = null
}

object GoogleCast {
    @Volatile private var ctx: CastContext? = null
    @Volatile var unavailable: String? = null; private set
    /** Chromecast encontrados (ya convertidos en el hilo principal: MediaRouter no deja leerlos desde otro). */
    data class Route(val id: String, val name: String, val description: String)
    private val _routes = MutableStateFlow<List<Route>>(emptyList())
    val routes: StateFlow<List<Route>> = _routes
    private var router: MediaRouter? = null
    private var selector: MediaRouteSelector? = null
    private var session: CastSession? = null
    private var waiting: CompletableDeferred<CastSession?>? = null

    private val routerCb = object : MediaRouter.Callback() {
        override fun onRouteAdded(r: MediaRouter, route: MediaRouter.RouteInfo) = refresh()
        override fun onRouteRemoved(r: MediaRouter, route: MediaRouter.RouteInfo) = refresh()
        override fun onRouteChanged(r: MediaRouter, route: MediaRouter.RouteInfo) = refresh()
    }

    private val sessionCb = object : SessionManagerListener<CastSession> {
        override fun onSessionStarted(s: CastSession, id: String) { session = s; waiting?.complete(s) }
        override fun onSessionResumed(s: CastSession, wasSuspended: Boolean) { session = s; waiting?.complete(s) }
        override fun onSessionStartFailed(s: CastSession, error: Int) { waiting?.complete(null) }
        override fun onSessionEnded(s: CastSession, error: Int) { if (session === s) session = null; GoogleCastSink.markLost(s) }
        override fun onSessionSuspended(s: CastSession, reason: Int) {}
        override fun onSessionStarting(s: CastSession) {}
        override fun onSessionEnding(s: CastSession) {}
        override fun onSessionResuming(s: CastSession, id: String) {}
        override fun onSessionResumeFailed(s: CastSession, error: Int) {}
    }

    /** Prepara Cast (en el hilo principal). Si el teléfono no tiene Google Play Services, queda como no disponible. */
    suspend fun init(context: Context): CastContext? = withContext(Dispatchers.Main) {
        ctx?.let { return@withContext it }
        val c = runCatching {
            val d = CompletableDeferred<CastContext?>()
            CastContext.getSharedInstance(context.applicationContext, Executors.newSingleThreadExecutor())
                .addOnSuccessListener { d.complete(it) }.addOnFailureListener { unavailable = it.message; d.complete(null) }
            withTimeoutOrNull(8000) { d.await() }
        }.onFailure { unavailable = it.message }.getOrNull() ?: return@withContext null
        c.sessionManager.addSessionManagerListener(sessionCb, CastSession::class.java)
        router = MediaRouter.getInstance(context.applicationContext)
        selector = c.mergedSelector
        ctx = c
        c
    }

    suspend fun startScan(context: Context) {
        init(context) ?: return
        withContext(Dispatchers.Main) {
            val sel = selector ?: return@withContext
            router?.addCallback(sel, routerCb, MediaRouter.CALLBACK_FLAG_PERFORM_ACTIVE_SCAN)
            refresh()
        }
    }

    suspend fun stopScan() = withContext(Dispatchers.Main) {
        router?.removeCallback(routerCb)
        // sigue escuchando sin buscar activamente (ahorra batería)
        selector?.let { router?.addCallback(it, routerCb, 0) }
    }

    private fun refresh() {
        val r = router ?: return; val sel = selector ?: return
        _routes.value = runCatching {
            r.routes.filter { !it.isDefault && it.isEnabled && it.matchesSelector(sel) && !it.isBluetooth }
                .map { Route(it.id, it.name, it.description?.takeIf { d -> d.isNotBlank() } ?: "Chromecast") }
        }.getOrDefault(emptyList())
    }

    /** Se conecta al Chromecast elegido y espera a que la sesión empiece. */
    suspend fun connect(routeId: String): CastSession? {
        val d = CompletableDeferred<CastSession?>()
        withContext(Dispatchers.Main) {
            val r = router ?: return@withContext d.complete(null)
            val route = r.routes.firstOrNull { it.id == routeId } ?: return@withContext d.complete(null)
            session?.takeIf { it.isConnected && route.id == r.selectedRoute.id }?.let { return@withContext d.complete(it) }
            waiting = d
            r.selectRoute(route)
        }
        return withTimeoutOrNull(25_000) { d.await() }.also { waiting = null }
    }

    suspend fun disconnect() = withContext(Dispatchers.Main) {
        runCatching { ctx?.sessionManager?.endCurrentSession(true) }
        runCatching { router?.let { it.selectRoute(it.defaultRoute) } }
        session = null
    }
}

/** Transmitir a un Chromecast / Google TV. */
class GoogleCastSink private constructor(private val s: CastSession, override val name: String) : CastSink {
    // Cast exige el hilo principal para casi todo: aquí no se toca la sesión, sólo se lee la marca del listener
    override val lost: Boolean get() = synchronized(lostSessions) { s in lostSessions }
    private var current: String? = null

    private suspend fun <T> main(block: () -> T): T = withContext(Dispatchers.Main) {
        if (!s.isConnected && !s.isConnecting) { markLost(s); error("El Chromecast se desconectó") }
        block()
    }
    private fun rmc() = s.remoteMediaClient ?: error("El Chromecast no respondió")

    override suspend fun load(item: CastItem) = main {
        val meta = MediaMetadata(MediaMetadata.MEDIA_TYPE_MUSIC_TRACK).apply {
            putString(MediaMetadata.KEY_TITLE, item.title)
            putString(MediaMetadata.KEY_ARTIST, item.artist)
            putString(MediaMetadata.KEY_ALBUM_ARTIST, item.artist)
            if (item.artUrl.isNotBlank()) addImage(WebImage(Uri.parse(item.artUrl)))
        }
        val info = MediaInfo.Builder(item.url).setStreamType(MediaInfo.STREAM_TYPE_BUFFERED).setContentType(item.mime)
            .setMetadata(meta).apply { if (item.durationMs > 0) setStreamDuration(item.durationMs) }.build()
        rmc().load(MediaLoadRequestData.Builder().setMediaInfo(info).setAutoplay(true).setCurrentTime(item.startMs.coerceAtLeast(0)).build())
        current = item.songId
    }
    override suspend fun play() = main { rmc().play(); Unit }
    override suspend fun pause() = main { rmc().pause(); Unit }
    override suspend fun seek(ms: Long) = main { rmc().seek(MediaSeekOptions.Builder().setPosition(ms).build()); Unit }
    override suspend fun stop() { runCatching { main { runCatching { rmc().stop() }; current = null } } }

    override suspend fun status(): SinkStatus? = if (lost) null else main {
        val c = s.remoteMediaClient ?: return@main null
        val st = c.mediaStatus
        val id = c.mediaInfo?.contentId?.let { u -> Regex("/cast/audio/([A-Za-z0-9_-]{11})").find(u)?.groupValues?.get(1) }
        SinkStatus(id ?: current, c.approximateStreamPosition, c.isPlaying, c.isBuffering || c.isLoadingNextItem,
            st?.playerState == MediaStatus.PLAYER_STATE_IDLE && st.idleReason == MediaStatus.IDLE_REASON_FINISHED)
    }

    companion object {
        private val lostSessions = java.util.Collections.newSetFromMap(java.util.WeakHashMap<CastSession, Boolean>())
        fun markLost(s: CastSession) { synchronized(lostSessions) { lostSessions += s } }
        /** Se crea en el hilo principal (ahí sí se puede preguntar el nombre). */
        suspend fun of(s: CastSession): GoogleCastSink = withContext(Dispatchers.Main) {
            GoogleCastSink(s, runCatching { s.castDevice?.friendlyName }.getOrNull() ?: "Chromecast")
        }
    }
}
