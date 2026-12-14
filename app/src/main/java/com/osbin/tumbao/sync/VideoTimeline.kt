package com.osbin.tumbao.sync

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import com.osbin.tumbao.TumbaoApp
import com.osbin.tumbao.data.Song
import com.osbin.tumbao.playback.PlayerSources
import com.osbin.tumbao.playback.SONG_SCHEME
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/**
 * Dónde cae cada momento de la canción en su videoclip (igual que Mochy):
 * 1) leyendo los subtítulos del video contra la letra sincronizada de la canción;
 * 2) si no hay subtítulos, escuchando los primeros 90 s de ambos y comparando sus huellas de audio.
 * Si nada funciona, null: el video va al mismo tiempo que la canción.
 */
@OptIn(UnstableApi::class)
object VideoTimeline {
    private val cache = ConcurrentHashMap<String, Result<SongVideoMap?>>()
    private val audio by lazy {
        VideoAudioSync({ PlayerSources.listen ?: error("reproductor no listo") }, java.util.Collections.synchronizedSet(HashSet()))
    }

    suspend fun build(song: Song, videoId: String): SongVideoMap? {
        val key = "${song.id}>$videoId"
        cache[key]?.let { return it.getOrNull() }
        val map = try { Result.success(run {
            val repo = TumbaoApp.repo
            val lyrics = repo.lyrics(song, song.durationSec.toInt())
            val byCaptions = lyrics?.synced?.takeIf { it.size >= 4 && !lyrics.alignedToVideo }?.let { lines ->
                withContext(Dispatchers.IO) { repo.videoLyrics.align(lines, videoId) }
            }
            byCaptions ?: audio.match(
                VideoAudioSync.Source(Uri.parse("$SONG_SCHEME://song/${song.id}"), song.id, listeningOnly = true),
                VideoAudioSync.Source(Uri.parse("$SONG_SCHEME://song/$videoId"), videoId, listeningOnly = true),
            )
        }) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { Result.failure(e) }
        if (map.isSuccess) cache[key] = map
        return map.getOrNull()
    }
}
