package com.osbin.tumbao.playback

import android.app.PendingIntent
import android.content.Intent
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaLibraryService.MediaLibrarySession
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.osbin.tumbao.TumbaoApp
import com.osbin.tumbao.data.InnerTube
import com.osbin.tumbao.data.Song
import com.osbin.tumbao.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.io.IOException

const val SONG_SCHEME = "tumbao"

@androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])
fun Song.toMediaItem(): MediaItem = MediaItem.Builder()
    .setMediaId(id)
    .setUri("$SONG_SCHEME://song/$id")
    .setCustomCacheKey(id)
    .setMediaMetadata(
        MediaMetadata.Builder()
            .setTitle(title)
            .setArtist(artist)
            .setArtworkUri(Uri.parse(artwork))
            .setDurationMs(if (durationSec > 0) durationSec * 1000 else null)
            .setExtras(android.os.Bundle().apply { putString("thumb", thumbnail) })
            .build()
    ).build()

fun MediaItem.toSong(): Song = Song(
    id = mediaId,
    title = mediaMetadata.title?.toString().orEmpty(),
    artist = mediaMetadata.artist?.toString().orEmpty(),
    thumbnail = mediaMetadata.extras?.getString("thumb") ?: mediaMetadata.artworkUri?.toString().orEmpty(),
    durationSec = (mediaMetadata.durationMs ?: 0L) / 1000,
)

@OptIn(UnstableApi::class)
class PlaybackService : MediaLibraryService() {
    private var session: MediaLibrarySession? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val repo get() = TumbaoApp.repo
    private var loadingRadioFor: String? = null
    private val retried = mutableSetOf<String>()
    private val tracker = ListenTracker()
    private var errorSkips = 0

    override fun onCreate() {
        super.onCreate()

        val http = OkHttpDataSource.Factory(repo.http) // el User-Agent va en cada URL resuelta
        val upstream = DefaultDataSource.Factory(this, http)
        val local = DefaultDataSource.Factory(this)
        // "tumbao://song/<id>" -> archivo descargado o URL fresca de YouTube (resuelta al reproducir)
        val resolving = ResolvingDataSource.Factory(upstream) { spec ->
            if (spec.uri.scheme != SONG_SCHEME) return@Factory spec
            val id = spec.uri.lastPathSegment ?: throw IOException("id vacío")
            try {
                val audio = repo.resolveAudioBlocking(id)
                spec.withUri(Uri.parse(audio.url)).withAdditionalHeaders(audio.headers)
            } catch (e: Exception) {
                throw IOException("No se pudo obtener el audio: ${e.message}", e)
            }
        }

        // Descargas → archivo; lo demás pasa por la caché (clave = id de la canción) y sólo si falta se resuelve la URL
        val cached = CacheDataSource.Factory()
            .setCache(AudioCache.get(this))
            .setUpstreamDataSourceFactory(resolving)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
        val sources = LocalFirstDataSource.Factory(local, cached)
        PlayerSources.songs = sources
        PlayerSources.listen = LocalFirstDataSource.Factory(local, resolving)

        val attrs = AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build()
        val player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(sources))
            // Con "No pausar por otras apps" no se pide el foco de audio: TikTok y compañía ya no pausan la música
            .setAudioAttributes(attrs, /* handleAudioFocus = */ !repo.library.settings.mixWithOthers.value)
            .setHandleAudioBecomingNoisy(true) // pausa al quitar audífonos
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()

        scope.launch {
            repo.library.settings.mixWithOthers.collect { mix -> player.setAudioAttributes(attrs, !mix) }
        }
        AudioFx.attach(player, scope)
        AudioOutput.init(this)
        AudioOutput.apply()
        Behaviors.attach(this, player, scope)
        SponsorBlock.watch(player, scope)
        Crossfade.run(player, scope)
        QueueStore.restore(this, player)
        tracker.onNewSong(player.currentMediaItem?.toSong(), false)
        scope.launch { while (true) { kotlinx.coroutines.delay(15_000); if (player.isPlaying) QueueStore.save(this@PlaybackService, player) } }

        player.addListener(object : Player.Listener {
            override fun onAudioSessionIdChanged(audioSessionId: Int) = AudioFx.onSessionId(audioSessionId)
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                tracker.onPlaying(isPlaying)
                if (isPlaying) errorSkips = 0
                if (!isPlaying) QueueStore.save(this@PlaybackService, player)
            }
            override fun onMediaItemTransition(item: MediaItem?, reason: Int) {
                tracker.onNewSong(item?.toSong(), player.isPlaying)
                if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO && SleepTimer.consumeEndOfSong()) player.pause()
                item ?: return
                QueueStore.save(this@PlaybackService, player)
                repo.library.addToHistory(item.toSong())
                maybeExtendQueue(player)
                // Dejar lista la URL de la siguiente canción (yt-dlp tarda unos segundos)
                val next = player.nextMediaItemIndex
                if (next != androidx.media3.common.C.INDEX_UNSET) {
                    repo.prefetch(player.getMediaItemAt(next).mediaId)
                    // y la de después también, por si el usuario salta seguido
                    if (next + 1 < player.mediaItemCount && player.shuffleModeEnabled.not()) repo.prefetch(player.getMediaItemAt(next + 1).mediaId)
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                // URL vencida o rechazada: se vuelve a resolver una vez y se reintenta.
                val id = player.currentMediaItem?.mediaId ?: return
                val cause = error.cause
                if (id !in retried && (cause is HttpDataSource.InvalidResponseCodeException || cause is IOException)) {
                    retried += id
                    repo.invalidateAudio(id) // el reintento va por yt-dlp
                    // Puede llegar otro formato: no mezclar con lo que quedó a medias en la caché
                    runCatching { AudioCache.get(this@PlaybackService).removeResource(id) }
                    player.prepare()
                    player.play()
                } else if (player.hasNextMediaItem() && (
                    generateSequence(error as Throwable) { it.cause }.any { "unavailable" in (it.message ?: "").lowercase() } ||
                        // "Si una canción no carga, pasar a la siguiente": pero si fallan 3 seguidas es la red, no la canción
                        (repo.library.settings.skipOnError.value && ++errorSkips <= 3))
                ) {
                    // Sólo se salta si ESA canción no está disponible (no si YouTube bloqueó la red).
                    player.seekToNextMediaItem()
                    player.prepare()
                    player.play()
                }
            }
        })

        val openApp = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        com.osbin.tumbao.pachanga.Pachanga.player = player

        session = MediaLibrarySession.Builder(this, player, AutoLibrary(this, scope))
            .setSessionActivity(openApp)
            .build()

        player.addListener(object : Player.Listener {
            override fun onEvents(p: Player, events: Player.Events) = WidgetUpdater.onPlayer(this@PlaybackService, p)
        })
    }

    /** Autoplay tipo YouTube Music: al llegar a las últimas 2 canciones se agrega la radio. */
    private fun maybeExtendQueue(player: Player) {
        if (!repo.library.autoplay.value || player.repeatMode != Player.REPEAT_MODE_OFF) return
        if (player.mediaItemCount - player.currentMediaItemIndex > 2) return
        val seed = player.currentMediaItem?.mediaId ?: return
        if (loadingRadioFor == seed) return
        loadingRadioFor = seed
        scope.launch {
            val existing = (0 until player.mediaItemCount).map { player.getMediaItemAt(it).mediaId }.toSet()
            val more = repo.radio(seed).filter { it.id !in existing }.take(25)
            player.addMediaItems(more.map { it.toMediaItem() })
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        val p = session?.player
        // "Seguir sonando al cerrar la app": si está apagado, deslizar la app la detiene
        if (p != null && !TumbaoApp.repo.library.settings.keepPlaying.value) { p.pause(); stopSelf(); return }
        if (p == null || !p.playWhenReady || p.mediaItemCount == 0) stopSelf()
    }

    override fun onDestroy() {
        tracker.flush()
        session?.player?.let { QueueStore.save(this, it) }
        AudioOutput.release()
        AudioFx.release()
        SleepTimer.cancel()
        com.osbin.tumbao.pachanga.Pachanga.player = null
        com.osbin.tumbao.pachanga.Pachanga.stop()
        scope.cancel()
        session?.run { player.release(); release() }
        session = null
        super.onDestroy()
    }
}
