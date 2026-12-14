package com.osbin.tumbao

import com.osbin.tumbao.data.InnerTube
import okhttp3.OkHttpClient
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveChartsTest {
    @Test fun chartsGuatemala() {
        val it = InnerTube(OkHttpClient())
        val c = it.charts("GT")
        c.playlists.forEach { p -> println("LISTA ${p.first} -> ${p.second}") }
        println("ARTISTAS " + c.artists.take(8).joinToString { a -> a.name })
        val trend = it.playlistSongs(c.playlists.first().second)
        trend.take(5).forEach { s -> println("TEND ${s.title} — ${s.artist} (${s.durationSec}s)") }
        println("TOTAL tendencias: ${trend.size}")
        assertTrue(trend.size >= 10 && c.artists.isNotEmpty())
    }
}
