package com.osbin.tumbao.data

import java.io.File
import java.util.Calendar

/** Una escucha real: qué canción, cuándo y cuántos segundos se oyó. */
data class Play(val id: String, val title: String, val artist: String, val thumb: String, val at: Long, val sec: Int)

/**
 * Registro de escuchas (una línea por escucha, separado por tabuladores) para el Recap.
 * Sólo cuenta si se escuchó al menos 30 s (o la mitad de una canción corta), como hacen Last.fm y Spotify.
 */
class PlayLog(private val file: File) {
    @Synchronized fun add(song: Song, seconds: Int, at: Long = System.currentTimeMillis()) {
        val min = if (song.durationSec in 1..59) (song.durationSec / 2).toInt() else 30
        if (seconds < min) return
        fun clean(s: String) = s.replace('\t', ' ').replace('\n', ' ')
        file.appendText(listOf(song.id, clean(song.title), clean(song.artist), song.thumbnail, at, seconds).joinToString("\t") + "\n")
    }

    fun all(): List<Play> = runCatching {
        if (!file.exists()) emptyList() else file.readLines().mapNotNull { l ->
            val p = l.split('\t'); if (p.size < 6) null
            else Play(p[0], p[1], p[2], p[3], p[4].toLongOrNull() ?: return@mapNotNull null, p[5].toIntOrNull() ?: 0)
        }
    }.getOrDefault(emptyList())

    fun readRaw(): String = if (file.exists()) file.readText() else ""
    @Synchronized fun merge(raw: String) {
        val have = readRaw().lines().toHashSet()
        val fresh = raw.lines().filter { it.isNotBlank() && it !in have }
        if (fresh.isNotEmpty()) file.appendText(fresh.joinToString("\n") + "\n")
    }
}

data class RecapStats(
    val label: String,
    val minutes: Long,
    val plays: Int,
    val distinctSongs: Int,
    val topSongs: List<Pair<Play, Int>>,
    val topArtists: List<Triple<String, Int, String>>,   // nombre, minutos, foto
    val topHour: Int?,
    val streakDays: Int,
    val personality: Pair<String, String>,
)

object Recap {
    enum class Range(val label: String) { Week("Esta semana"), Month("Este mes"), Year("Este año"), All("Desde siempre") }

    fun mainArtist(a: String) = a.split(",", " & ", " y ", " x ", " X ", " feat", " ft.").first().trim()

    fun compute(all: List<Play>, range: Range, now: Long = System.currentTimeMillis()): RecapStats {
        val cal = Calendar.getInstance().apply { timeInMillis = now; set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }
        when (range) {
            Range.Week -> cal.add(Calendar.DAY_OF_YEAR, -6)
            Range.Month -> cal.set(Calendar.DAY_OF_MONTH, 1)
            Range.Year -> cal.set(Calendar.DAY_OF_YEAR, 1)
            Range.All -> cal.timeInMillis = 0
        }
        val plays = all.filter { it.at >= cal.timeInMillis && it.at <= now }
        val bySong = plays.groupBy { it.id }
        val topSongs = bySong.values.map { it.last() to it.size }.sortedByDescending { it.second }.take(10)
        val byArtist = plays.groupBy { mainArtist(it.artist) }.filterKeys { it.isNotBlank() }
        val topArtists = byArtist.map { (n, l) -> Triple(n, l.sumOf { it.sec } / 60, l.last().thumb) }.sortedByDescending { it.second }.take(5)
        val hours = plays.groupingBy { Calendar.getInstance().apply { timeInMillis = it.at }.get(Calendar.HOUR_OF_DAY) }.eachCount()
        val topHour = hours.maxByOrNull { it.value }?.key
        // Racha: días seguidos (terminando hoy o ayer) con al menos una escucha
        val days = all.map { (it.at / 86_400_000L) }.toSet()
        var d = now / 86_400_000L; if (d !in days) d -= 1
        var streak = 0; while (d in days) { streak++; d-- }
        val distinctArtists = byArtist.size
        val repeatRatio = if (plays.isEmpty()) 0.0 else plays.size.toDouble() / bySong.size
        val personality = when {
            plays.isEmpty() -> "Recién llegado" to "Ponle play a algo y aquí te digo qué tipo de oyente eres."
            topHour != null && (topHour >= 23 || topHour < 5) -> "Búho nocturno" to "Tu música suena más cuando todos duermen."
            repeatRatio >= 3.0 -> "Fiel al repeat" to "Cuando una canción te pega, la escuchas hasta gastarla."
            distinctArtists >= 25 -> "Explorador" to "Saltas entre muchísimos artistas. Nada te queda chico."
            topArtists.firstOrNull()?.let { it.second * 2 > plays.sumOf { p -> p.sec } / 60 } == true -> "Fan número uno" to "Un artista se lleva más de la mitad de tu tiempo."
            topHour != null && topHour in 5..9 -> "Madrugador" to "Arrancas el día con música."
            else -> "Todoterreno" to "Un poco de todo, a cualquier hora."
        }
        return RecapStats(range.label, plays.sumOf { it.sec.toLong() } / 60, plays.size, bySong.size, topSongs, topArtists, topHour, streak, personality)
    }
}
