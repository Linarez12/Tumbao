package com.osbin.tumbao

import com.osbin.tumbao.sync.AudioMatcher
import com.osbin.tumbao.sync.AudioPrinter
import org.junit.Assert.*
import org.junit.Test
import java.nio.ShortBuffer
import kotlin.math.sin
import kotlin.random.Random

/** El video = 7 s de intro + la misma canción: la huella debe decir "el video va 7 s adelante". */
class AudioMatchTest {
    private fun music(seconds: Int, rate: Int, seed: Int): ShortArray {
        val r = Random(seed); val out = ShortArray(seconds * rate * 2)
        var f1 = 220.0; var f2 = 330.0
        for (i in 0 until seconds * rate) {
            if (i % (rate / 4) == 0) { f1 = 150.0 + r.nextInt(900); f2 = 200.0 + r.nextInt(2500) }
            val t = i.toDouble() / rate
            val v = (sin(2 * Math.PI * f1 * t) * 7000 + sin(2 * Math.PI * f2 * t) * 4000 + (r.nextDouble() - 0.5) * 800).toInt().toShort()
            out[2 * i] = v; out[2 * i + 1] = v
        }
        return out
    }
    private fun prints(pcm: ShortArray, rate: Int) = AudioPrinter().apply {
        var pos = 0; val block = 4096 * 2
        while (pos < pcm.size) { val n = minOf(block, pcm.size - pos); feed(ShortBuffer.wrap(pcm, pos, n).slice(), 2, rate, pos / 2 * 1_000_000L / rate); pos += n }
    }.finish()!!

    @Test fun intro() {
        val rate = 44100
        val song = music(60, rate, 1)
        val intro = music(7, rate, 99)
        val video = intro + song
        val map = AudioMatcher.match(prints(song, rate), prints(video, rate))
        println("AUDIO $map  10000->${map?.videoMsAt(10_000)}")
        assertNotNull(map)
        assertTrue(map!!.videoMsAt(10_000) in 16_800L..17_200L)
    }
}
