package com.osbin.tumbao.playback

import android.content.Context
import android.net.Uri
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService.LibraryParams
import androidx.media3.session.MediaLibraryService.MediaLibrarySession
import androidx.media3.session.MediaSession
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import com.osbin.tumbao.TumbaoApp
import com.osbin.tumbao.data.Song
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Biblioteca para Android Auto (y cualquier app que explore medios): carpetas con
 * Para ti, Me gusta, Descargas, Recientes y tus playlists, más búsqueda por voz.
 */
@OptIn(UnstableApi::class)
class AutoLibrary(private val ctx: Context, private val scope: CoroutineScope) : MediaLibrarySession.Callback {
    private val repo get() = TumbaoApp.repo
    private val lib get() = repo.library
    private var lastSearch: List<Song> = emptyList()

    private fun folder(id: String, title: String, sub: String? = null) = MediaItem.Builder().setMediaId(id).setMediaMetadata(
        MediaMetadata.Builder().setTitle(title).setSubtitle(sub).setIsBrowsable(true).setIsPlayable(false)
            .setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_MIXED).build()).build()

    /** Canción dentro de una carpeta: "carpeta/idDelVideo" para poder poner toda la carpeta en la cola. */
    private fun song(parent: String, s: Song) = s.toMediaItem().buildUpon().setMediaId("$parent/${s.id}")
        .setMediaMetadata(MediaMetadata.Builder().setTitle(s.title).setArtist(s.artist).setArtworkUri(Uri.parse(s.artwork))
            .setIsBrowsable(false).setIsPlayable(true).setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC).build()).build()

    private suspend fun songsOf(parent: String): List<Song> = when {
        parent == "foryou" -> runCatching { repo.recommender.forYou(false) }.getOrDefault(emptyList())
        parent == "fav" -> lib.favorites.value
        parent == "dl" -> lib.downloads.value
        parent == "recent" -> lib.history.value.take(60)
        parent == "top" -> lib.mostPlayed.value
        parent == "search" -> lastSearch
        parent.startsWith("pl:") -> lib.playlist(parent.removePrefix("pl:"))?.songs.orEmpty()
        else -> emptyList()
    }

    private fun <T> future(block: suspend () -> T): ListenableFuture<T> = SettableFuture.create<T>().also { f ->
        scope.launch { runCatching { block() }.onSuccess { f.set(it) }.onFailure { f.setException(it) } }
    }

    override fun onGetLibraryRoot(session: MediaLibrarySession, browser: MediaSession.ControllerInfo, params: LibraryParams?) =
        Futures.immediateFuture(LibraryResult.ofItem(folder("root", "Tumbao"), params))

    override fun onGetChildren(
        session: MediaLibrarySession, browser: MediaSession.ControllerInfo, parentId: String, page: Int, pageSize: Int, params: LibraryParams?,
    ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> = future {
        val items = when (parentId) {
            "root" -> listOf(folder("foryou", "Para ti"), folder("fav", "Me gusta"), folder("dl", "Descargas", "Sin internet"),
                folder("recent", "Recientes"), folder("top", "Lo más escuchado"), folder("pls", "Playlists"))
            "pls" -> lib.playlists.value.map { folder("pl:${it.id}", it.name, "${it.songs.size} canciones") }
            else -> songsOf(parentId).map { song(parentId, it) }
        }
        LibraryResult.ofItemList(ImmutableList.copyOf(items), params)
    }

    override fun onGetItem(session: MediaLibrarySession, browser: MediaSession.ControllerInfo, mediaId: String) = future {
        val id = mediaId.substringAfterLast("/")
        val s = lib.findKnown(id) ?: Song(id, "", "", "")
        LibraryResult.ofItem(s.toMediaItem(), null)
    }

    override fun onSearch(session: MediaLibrarySession, browser: MediaSession.ControllerInfo, query: String, params: LibraryParams?) = future {
        lastSearch = repo.search(query).take(30)
        session.notifySearchResultChanged(browser, query, lastSearch.size, params)
        LibraryResult.ofVoid()
    }

    override fun onGetSearchResult(
        session: MediaLibrarySession, browser: MediaSession.ControllerInfo, query: String, page: Int, pageSize: Int, params: LibraryParams?,
    ) = future {
        if (lastSearch.isEmpty()) lastSearch = repo.search(query).take(30)
        LibraryResult.ofItemList(ImmutableList.copyOf(lastSearch.map { song("search", it) }), params)
    }

    /** Si se toca una canción de una carpeta, suena toda la carpeta desde ahí. */
    override fun onSetMediaItems(
        mediaSession: MediaSession, controller: MediaSession.ControllerInfo, mediaItems: MutableList<MediaItem>, startIndex: Int, startPositionMs: Long,
    ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> = future {
        val one = mediaItems.singleOrNull()
        if (one != null && one.mediaId.contains("/")) {
            val parent = one.mediaId.substringBeforeLast("/"); val id = one.mediaId.substringAfterLast("/")
            val list = songsOf(parent).ifEmpty { listOf(lib.findKnown(id) ?: Song(id, one.mediaMetadata.title?.toString().orEmpty(), one.mediaMetadata.artist?.toString().orEmpty(), "")) }
            MediaSession.MediaItemsWithStartPosition(list.map { it.toMediaItem() }, list.indexOfFirst { it.id == id }.coerceAtLeast(0), 0)
        } else if (one != null && one.mediaId.isEmpty() && one.requestMetadata.searchQuery != null) {
            // "Ok Google, pon … en Tumbao"
            val found = repo.search(one.requestMetadata.searchQuery!!).take(1)
            MediaSession.MediaItemsWithStartPosition(found.map { it.toMediaItem() }, 0, 0)
        } else MediaSession.MediaItemsWithStartPosition(fix(mediaItems), startIndex, startPositionMs)
    }

    // El controlador no manda la URI por seguridad; se reconstruye desde el mediaId.
    override fun onAddMediaItems(mediaSession: MediaSession, controller: MediaSession.ControllerInfo, mediaItems: MutableList<MediaItem>) =
        Futures.immediateFuture(fix(mediaItems))

    private fun fix(items: List<MediaItem>): MutableList<MediaItem> = items.map {
        val id = it.mediaId.substringAfterLast("/")
        it.buildUpon().setMediaId(id).setUri("$SONG_SCHEME://song/$id").setCustomCacheKey(id).build()
    }.toMutableList()
}
