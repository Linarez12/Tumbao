package com.osbin.tumbao.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Registro de cómo se consiguió cada audio (motor, tiempo, calidad o error), para la pantalla de diagnóstico. */
object PlaybackLog {
    data class Entry(val at: Long, val id: String, val engine: String, val ms: Long, val ok: Boolean, val detail: String)
    data class Stats(val ok: Int, val fail: Int, val avgMs: Long)

    private const val MAX = 120
    private val _entries = MutableStateFlow<List<Entry>>(emptyList())
    val entries: StateFlow<List<Entry>> = _entries

    @Synchronized fun add(id: String, engine: String, ms: Long, ok: Boolean, detail: String) {
        _entries.value = (listOf(Entry(System.currentTimeMillis(), id, engine, ms, ok, detail.take(300))) + _entries.value).take(MAX)
    }

    fun stats(engine: String): Stats {
        val l = _entries.value.filter { it.engine == engine }
        val ok = l.filter { it.ok }
        return Stats(ok.size, l.size - ok.size, if (ok.isEmpty()) 0 else ok.sumOf { it.ms } / ok.size)
    }

    fun text(header: String): String {
        val f = SimpleDateFormat("HH:mm:ss", Locale.US)
        return header + "\n" + _entries.value.joinToString("\n") {
            "${f.format(Date(it.at))} ${if (it.ok) "OK " else "ERR"} ${it.engine.padEnd(7)} ${it.ms}ms ${it.id} ${it.detail}"
        }
    }

    fun clear() { _entries.value = emptyList() }
}

/** Calidad del audio (como Mochy): automática baja en datos móviles. */
enum class AudioQuality(val label: String, val detail: String) {
    Auto("Automática", "Alta con Wi-Fi, ahorro con datos móviles"),
    High("Alta", "La mejor que haya (~160 kbps Opus / 128 kbps AAC)"),
    Normal("Normal", "Alrededor de 128 kbps"),
    Low("Ahorro de datos", "La más baja (~50-70 kbps)"),
}

/** Lo que de verdad se pide a los motores. */
enum class EffectiveQuality { High, Normal, Low }

/** Las URLs de YouTube dicen cuándo vencen (parámetro expire, en segundos). */
fun urlExpiry(url: String, fallbackMs: Long): Long =
    Regex("[?&]expire=(\\d+)").find(url)?.groupValues?.get(1)?.toLongOrNull()?.let { it * 1000 - 10 * 60_000 } ?: fallbackMs
