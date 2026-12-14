package com.osbin.tumbao.data

import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.localization.ContentCountry
import org.schabi.newpipe.extractor.localization.Localization
import org.schabi.newpipe.extractor.search.SearchInfo
import org.schabi.newpipe.extractor.services.youtube.linkHandler.YoutubeSearchQueryHandlerFactory
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import java.util.concurrent.ConcurrentHashMap

/** Puente HTTP para NewPipeExtractor (el equivalente en Java/Kotlin de yt-dlp). */
class OkHttpNewPipeDownloader(private val http: OkHttpClient) : Downloader() {
    override fun execute(request: Request): Response {
        val body = request.dataToSend()?.toRequestBody()
        val b = okhttp3.Request.Builder().url(request.url()).method(request.httpMethod(), body)
            .header("User-Agent", InnerTube.USER_AGENT)
        for ((k, values) in request.headers()) {
            b.removeHeader(k)
            values.forEach { b.addHeader(k, it) }
        }
        http.newCall(b.build()).execute().use { res ->
            return Response(
                res.code, res.message, res.headers.toMultimap(),
                res.body?.string(), res.request.url.toString()
            )
        }
    }
}

data class ResolvedAudio(
    val url: String,
    val mime: String,
    val bitrate: Int,
    val expiresAt: Long,
    val headers: Map<String, String> = emptyMap(),
)

class StreamResolver(http: OkHttpClient) {
    init {
        NewPipe.init(OkHttpNewPipeDownloader(http), Localization("es", "GT"), ContentCountry("GT"))
    }

    private val cache = ConcurrentHashMap<String, ResolvedAudio>()

    /** Devuelve la URL directa del mejor audio. Bloqueante: llamar fuera del hilo principal. */
    fun resolve(videoId: String, preferM4a: Boolean = false, dataSaver: Boolean = false, quality: EffectiveQuality? = null): ResolvedAudio {
        val q = quality ?: if (dataSaver) EffectiveQuality.Low else EffectiveQuality.High
        val now = System.currentTimeMillis()
        if (!preferM4a && q == EffectiveQuality.High) cache[videoId]?.takeIf { it.expiresAt > now }?.let { return it }

        val info = StreamInfo.getInfo(ServiceList.YouTube, "https://www.youtube.com/watch?v=$videoId")
        val streams = info.audioStreams.filter { it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP && it.isUrl }
        require(streams.isNotEmpty()) { "Sin audio disponible para $videoId" }
        val pick: AudioStream = (if (preferM4a) streams.filter { it.format?.suffix == "m4a" }.ifEmpty { streams } else streams)
            .let { list ->
                when (q) {
                    EffectiveQuality.Low -> list.minBy { it.averageBitrate }
                    EffectiveQuality.High -> list.maxBy { it.averageBitrate }
                    // la más cercana a 128 kbps
                    EffectiveQuality.Normal -> list.minBy { kotlin.math.abs(it.averageBitrate - 128) }
                }
            }
        val r = ResolvedAudio(
            url = pick.content,
            mime = pick.format?.mimeType ?: "audio/mp4",
            bitrate = pick.averageBitrate,
            expiresAt = urlExpiry(pick.content, now + 4 * 60 * 60 * 1000L),
            headers = mapOf("User-Agent" to InnerTube.USER_AGENT),
        )
        if (!preferM4a && q == EffectiveQuality.High) cache[videoId] = r
        return r
    }

    fun invalidate(videoId: String) { cache.remove(videoId) }

    /** Video sin audio (el audio ya lo pone el reproductor), H.264 hasta [maxHeight]. */
    fun resolveVideo(videoId: String, maxHeight: Int): ResolvedAudio {
        val info = StreamInfo.getInfo(ServiceList.YouTube, "https://www.youtube.com/watch?v=$videoId")
        val only = info.videoOnlyStreams.filter { it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP && it.isUrl && it.height in 1..maxHeight }
        val pick = only.filter { it.format?.suffix == "mp4" && it.codec?.startsWith("avc") != false }.maxByOrNull { it.height }
            ?: only.maxByOrNull { it.height }
            ?: info.videoStreams.filter { it.isUrl && it.height in 1..maxHeight }.maxByOrNull { it.height }
            ?: error("Este video no tiene imagen disponible")
        return ResolvedAudio(pick.content, pick.format?.mimeType ?: "video/mp4", pick.height,
            System.currentTimeMillis() + 4 * 60 * 60 * 1000L, mapOf("User-Agent" to InnerTube.USER_AGENT))
    }

    /** Búsqueda de respaldo por si InnerTube no responde. */
    fun searchFallback(query: String): List<Song> {
        val yt = ServiceList.YouTube
        val q = yt.searchQHFactory.fromQuery(query, listOf(YoutubeSearchQueryHandlerFactory.VIDEOS), "")
        return SearchInfo.getInfo(yt, q).relatedItems.filterIsInstance<StreamInfoItem>().map { it.toSong() }
    }

    fun related(videoId: String): List<Song> =
        StreamInfo.getInfo(ServiceList.YouTube, "https://www.youtube.com/watch?v=$videoId")
            .relatedItems.filterIsInstance<StreamInfoItem>().map { it.toSong() }

    private fun StreamInfoItem.toSong() = Song(
        id = url.substringAfter("v=").substringBefore("&"),
        title = name,
        artist = uploaderName.orEmpty().removeSuffix(" - Topic"),
        thumbnail = thumbnails.maxByOrNull { it.height }?.url.orEmpty(),
        durationSec = duration,
    )
}
