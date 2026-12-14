package com.osbin.tumbao

import com.osbin.tumbao.data.*
import okhttp3.OkHttpClient
import org.junit.Assert.*
import org.junit.Test

class VideoLyricsTest {
    private val vtt = """WEBVTT
Kind: captions
Language: es

00:00:21.500 --> 00:00:24.000
♪ Yo no sé qué me pasó contigo ♪

00:00:24.100 --> 00:00:27.000
<c>si te vi</c> por primera vez

00:00:27.200 --> 00:00:30.000
y ahora no te puedo olvidar

00:00:31.000 --> 00:00:34.000
dime si tú sientes lo mismo, mi amor

00:00:35.000 --> 00:00:38.000
que esta noche no se acaba
"""
    @Test fun alinearConSubtitulos() {
        val cues = VideoLyrics.parseVtt(vtt)
        assertEquals(5, cues.size)
        assertEquals("si te vi por primera vez", cues[1].text)
        // La letra del álbum empieza 15 s antes (el video tiene intro de 15 s)
        val lines = listOf(
            LyricLine(6_400, "Yo no sé qué me pasó contigo"), LyricLine(9_000, "Si te vi por primera vez"),
            LyricLine(12_100, "Y ahora no te puedo olvidar"), LyricLine(16_000, "Dime si tú sientes lo mismo, mi amor"),
            LyricLine(20_000, "Que esta noche no se acaba"),
        )
        val off = VideoLyrics(OkHttpClient()).offsetFor(lines, cues)
        println("OFFSET $off")
        assertNotNull(off)
        assertTrue(off!! in -15_200L..-14_900L)
        val map = com.osbin.tumbao.sync.CaptionAligner.align(lines, cues)?.map
        println("MAPA $map  6400->${map?.videoMsAt(6400)} 20000->${map?.videoMsAt(20000)}")
        assertTrue(map!!.videoMsAt(6400) in 21_000L..22_000L)
        // Subtítulos de otra canción: no se mueve nada
        val other = VideoLyrics.parseVtt(vtt.replace("contigo", "x").replace("primera", "y").replace("olvidar", "z").replace("mismo", "w").replace("noche", "v")
            .replace("Yo no sé qué me pasó", "aa bb cc").replace("si te vi por", "dd ee").replace("y ahora no te puedo", "ff gg").replace("dime si tú sientes lo", "hh ii").replace("que esta", "jj kk"))
        assertNull(VideoLyrics(OkHttpClient()).offsetFor(lines, other))
    }
}
