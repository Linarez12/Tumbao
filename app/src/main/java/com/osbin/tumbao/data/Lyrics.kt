package com.osbin.tumbao.data

import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray

data class LyricWord(val timeMs: Long, val text: String)
/** Una línea; [words] trae tiempos por palabra cuando la letra es "LRC mejorado" (karaoke real). */
data class LyricLine(val timeMs: Long, val text: String, val words: List<LyricWord> = emptyList())
data class LyricsExtras(val lang: String, val translation: List<String>?, val romanized: List<String>?)

val NON_LATIN = setOf("ko", "ja", "zh", "ru", "uk", "ar", "he", "hi", "th", "el", "bg", "sr", "fa", "ka", "hy", "bn", "ta", "te", "ur")
val LYRICS_LANGS = linkedMapOf("es" to "Español", "en" to "Inglés", "pt" to "Portugués", "fr" to "Francés", "it" to "Italiano",
    "de" to "Alemán", "ko" to "Coreano", "ja" to "Japonés", "zh-CN" to "Chino")

data class Lyrics(
    val synced: List<LyricLine>, val plain: String?, val source: String? = null,
    /** Duración de la versión de la letra y si no coincide con lo que suena (otra versión → puede ir desfasada). */
    val durationSec: Int = 0, val mismatch: Boolean = false,
    /** Ajuste automático para el videoclip (ms que se suman a la posición). */
    val autoOffsetMs: Long = 0, val alignedToVideo: Boolean = false,
)

/** Letras desde LRCLib (gratis, sin llave). Prefiere letras sincronizadas. */
class LyricsProvider(private val http: OkHttpClient) {

    fun fetch(song: Song, playingSec: Int = 0): Lyrics? {
        val dur = if (playingSec > 0) playingSec.toLong() else song.durationSec
        val title = cleanTitle(song.title)
        val url = "https://lrclib.net/api/search".toHttpUrl().newBuilder()
            .addQueryParameter("track_name", title)
            .addQueryParameter("artist_name", song.artist.split(",", " y ", " & ", " x ", " X ").first().trim())
            .build()
        var arr = get(url.toString())
        if (arr == null || arr.length() == 0) {
            arr = get("https://lrclib.net/api/search".toHttpUrl().newBuilder()
                .addQueryParameter("q", "$title ${song.artist}").build().toString())
        }
        if (arr == null || arr.length() == 0) return null

        // La que tenga letra sincronizada y duración más parecida
        val best = (0 until arr.length()).map { arr.getJSONObject(it) }
            .sortedWith(compareBy(
                { if (it.optString("syncedLyrics").isNullOrBlank() || it.isNull("syncedLyrics")) 1 else 0 },
                { if (dur > 0) kotlin.math.abs(it.optDouble("duration", 0.0) - dur) else 0.0 },
            )).let { l ->
                // Mejor una letra sincronizada de la MISMA duración; si la sincronizada es de otra versión (±4 s), mejor nada
                l.firstOrNull { o -> dur <= 0 || kotlin.math.abs(o.optDouble("duration", 0.0) - dur) <= 4 } ?: l.first()
            }
        val lrcDur = best.optDouble("duration", 0.0).toInt()
        val mismatch = dur > 0 && kotlin.math.abs(lrcDur - dur) > 4
        val synced = if (best.isNull("syncedLyrics")) emptyList() else parseLrc(best.optString("syncedLyrics"))
        val plain = if (best.isNull("plainLyrics")) null else best.optString("plainLyrics")
        return Lyrics(synced, plain, "LRCLib", lrcDur, mismatch)
    }

    private fun gtx(q: String, target: String, dt: List<String>): JSONArray? {
        val b = "https://translate.googleapis.com/translate_a/single".toHttpUrl().newBuilder()
            .addQueryParameter("client", "gtx").addQueryParameter("sl", "auto").addQueryParameter("tl", target)
        dt.forEach { b.addQueryParameter("dt", it) }
        val url = b.addQueryParameter("q", q).build()
        val body = (1..2).firstNotNullOfOrNull {
            runCatching { http.newCall(Request.Builder().url(url).header("User-Agent", "Mozilla/5.0").build()).execute().use { r -> if (r.isSuccessful) r.body!!.string() else null } }.getOrNull()
        } ?: return null
        return JSONArray(body)
    }

    /** Pronunciación de UNA línea con Google (sólo para kanji/chino, que necesitan diccionario). */
    private fun remoteRoman(line: String): String? = runCatching {
        val parts = gtx(line, "en", listOf("rm"))?.getJSONArray(0) ?: return null
        (0 until parts.length()).map { parts.getJSONArray(it) }.firstNotNullOfOrNull { p -> p.optString(3).takeIf { !p.isNull(3) && it.isNotBlank() } }
    }.getOrNull()

    /** Traducción (si no está ya en [target]) y pronunciación línea por línea (coreano, japonés, ruso…). */
    fun extras(lines: List<String>, target: String = "es"): LyricsExtras? = runCatching {
        if (lines.isEmpty()) return null
        val tr = ArrayList<String>(lines.size)
        var detected: String? = null
        for (chunk in lines.chunked(25)) {
            val root = gtx(chunk.joinToString("\n") { it.ifBlank { "·" } }, target, listOf("t")) ?: return null
            detected = detected ?: root.optString(2)
            val parts = root.getJSONArray(0)
            val sb = StringBuilder()
            for (i in 0 until parts.length()) parts.getJSONArray(i).let { p -> if (!p.isNull(0)) sb.append(p.optString(0)) }
            val t = sb.split("\n")
            tr += chunk.indices.map { t.getOrElse(it) { "" }.trim().let { x -> if (x == "·") "" else x } }
        }
        // Pronunciación: local cuando se puede; las líneas con kanji/chino se piden de una en una (4 a la vez)
        val roman: List<String>? = if (lines.none { Romanizer.needs(it) }) null else {
            val pool = java.util.concurrent.Executors.newFixedThreadPool(4)
            try {
                lines.map { l ->
                    pool.submit<String> { if (!Romanizer.needs(l)) "" else Romanizer.local(l) ?: remoteRoman(l).orEmpty() }
                }.map { runCatching { it.get(15, java.util.concurrent.TimeUnit.SECONDS) }.getOrDefault("") }
            } finally { pool.shutdown() }
        }
        val lang = detected.orEmpty()
        LyricsExtras(
            lang = lang,
            translation = tr.takeIf { lang.substringBefore("-") != target.substringBefore("-") && it.any { l -> l.isNotBlank() } },
            romanized = roman?.takeIf { it.any { l -> l.isNotBlank() } },
        )
    }.getOrNull()

    fun translate(lines: List<String>, target: String = "es"): List<String>? = extras(lines, target)?.translation

    private fun get(url: String): JSONArray? = runCatching {
        http.newCall(Request.Builder().url(url).header("User-Agent", "Tumbao/0.1 (github.com)").build())
            .execute().use { if (it.isSuccessful) JSONArray(it.body!!.string()) else null }
    }.getOrNull()

    companion object {
        fun cleanTitle(t: String): String {
            var s = t.replace(
                Regex("\\s*[(\\[][^)\\]]*(video|vídeo|official|oficial|lyric|letra|audio|visualizer|en vivo|live)[^)\\]]*[)\\]]", RegexOption.IGNORE_CASE), ""
            )
            s = s.replace(Regex("\\s*[|｜].*$"), "")
            if (s.contains(" - ")) s = s.substringAfter(" - ") // "Artista - Canción" -> "Canción"
            return s.trim()
        }

        fun parseLrc(lrc: String): List<LyricLine> {
            val re = Regex("\\[(\\d+):(\\d+)(?:[.:](\\d+))?]")
            val wre = Regex("<(\\d+):(\\d+)(?:[.:](\\d+))?>")
            fun ms(mm: String, ss: String, frac: String) =
                mm.toLong() * 60_000 + ss.toLong() * 1000 + when (frac.length) { 0 -> 0L; 1 -> frac.toLong() * 100; 2 -> frac.toLong() * 10; else -> frac.take(3).toLong() }
            return lrc.lines().flatMap { line ->
                val body = line.replace(re, "")
                // Palabras con tiempo: "<00:12.10>Hola <00:12.60>mundo"
                val words = wre.findAll(body).toList().mapIndexed { i, m ->
                    val end = wre.findAll(body).toList().getOrNull(i + 1)?.range?.first ?: body.length
                    val (mm, ss, fr) = m.destructured
                    LyricWord(ms(mm, ss, fr), body.substring(m.range.last + 1, end))
                }.filter { it.text.isNotBlank() }
                val text = body.replace(wre, "").replace(Regex("\\s+"), " ").trim()
                re.findAll(line).map { m ->
                    val (mm, ss, frac) = m.destructured
                    LyricLine(ms(mm, ss, frac), text, words)
                }.toList()
            }.sortedBy { it.timeMs }
        }
    }
}
