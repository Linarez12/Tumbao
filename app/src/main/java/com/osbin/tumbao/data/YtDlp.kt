package com.osbin.tumbao.data

import kotlinx.coroutines.launch
import android.content.Context
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import java.io.File

sealed class EstadoMotor {
    data object Iniciando : EstadoMotor()
    data class Actualizando(val texto: String) : EstadoMotor()
    data class Listo(val version: String) : EstadoMotor()
    data class Falla(val mensaje: String) : EstadoMotor()
}

/**
 * Envoltura de yt-dlp (youtubedl-android, con Python incluido). Basado en el Motor de MultiDownloader.
 * Todas las funciones son bloqueantes: llamarlas desde Dispatchers.IO.
 */
class YtDlp(private val ctx: Context) {
    private val _estado = MutableStateFlow<EstadoMotor>(EstadoMotor.Iniciando)
    val estado: StateFlow<EstadoMotor> = _estado
    private val candado = Mutex()
    @Volatile var listo = false
        private set
    private val prefs = ctx.getSharedPreferences("ytdlp", Context.MODE_PRIVATE)

    suspend fun iniciar() = candado.withLock {
        if (listo) return@withLock
        try {
            YoutubeDL.getInstance().init(ctx)
            listo = true
            _estado.value = EstadoMotor.Listo(version())
            // YouTube cambia seguido: actualizar yt-dlp una vez al día
            if (System.currentTimeMillis() - prefs.getLong("ultimaActualizacion", 0) > 20L * 60 * 60 * 1000) {
                runCatching { actualizarInterno() }.onFailure { _estado.value = EstadoMotor.Listo(version()) }
            }
        } catch (e: Exception) {
            _estado.value = EstadoMotor.Falla("No se pudo preparar yt-dlp: ${e.message}")
        }
    }

    /** Canal nightly: arreglos de YouTube el mismo día (a veces menos probado). */
    var nightly: Boolean
        get() = prefs.getBoolean("nightly", false)
        set(v) { prefs.edit().putBoolean("nightly", v).putLong("ultimaActualizacion", 0).apply() }

    fun version(): String = runCatching { YoutubeDL.getInstance().version(ctx) ?: "?" }.getOrDefault("?")

    suspend fun actualizar(): String { iniciar(); return candado.withLock { actualizarInterno() } }

    private fun actualizarInterno(): String {
        _estado.value = EstadoMotor.Actualizando("Actualizando yt-dlp…")
        return try {
            val nightly = prefs.getBoolean("nightly", false)
            val r = YoutubeDL.getInstance().updateYoutubeDL(ctx, if (nightly) YoutubeDL.UpdateChannel._NIGHTLY else YoutubeDL.UpdateChannel._STABLE)
            prefs.edit().putLong("ultimaActualizacion", System.currentTimeMillis()).apply()
            val v = version()
            _estado.value = EstadoMotor.Listo(v)
            if (r == YoutubeDL.UpdateStatus.ALREADY_UP_TO_DATE) "yt-dlp ya está al día ($v)" else "yt-dlp actualizado a $v"
        } catch (e: Exception) {
            _estado.value = EstadoMotor.Listo(version())
            "No se pudo actualizar: ${e.message?.take(120)}"
        }
    }

    private fun comunes(r: YoutubeDLRequest) {
        r.addOption("--no-warnings")
        r.addOption("--no-playlist")
        r.addOption("--encoding", "utf-8")
        val cookies = Sesion.archivo(ctx)
        if (cookies.exists()) r.addOption("--cookies", cookies.absolutePath)
    }

    private fun mensajeError(e: Throwable): String {
        val t = e.message ?: e.toString()
        return t.lines().lastOrNull { it.startsWith("ERROR:") }?.removePrefix("ERROR:")?.trim() ?: t.trim().take(300)
    }

    private val seq = java.util.concurrent.atomic.AtomicLong()

    /** Corre yt-dlp; si la corrutina se cancela (el usuario ya cambió de canción) se mata el proceso. */
    private suspend fun ejecutarCancelable(r: YoutubeDLRequest, tag: String) = kotlinx.coroutines.coroutineScope {
        var terminado = false
        val vigia = this.launch {
            try { kotlinx.coroutines.awaitCancellation() } finally { if (!terminado) runCatching { YoutubeDL.getInstance().destroyProcessById(tag) } }
        }
        try { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { YoutubeDL.getInstance().execute(r, tag) } }
        finally { terminado = true; vigia.cancel() }
    }

    /** URL directa del mejor audio + cabeceras que pide YouTube para esa URL. */
    suspend fun audio(videoId: String, dataSaver: Boolean, quality: EffectiveQuality? = null): ResolvedAudio {
        val q = quality ?: if (dataSaver) EffectiveQuality.Low else EffectiveQuality.High
        iniciar()
        if (!listo) error((estado.value as? EstadoMotor.Falla)?.mensaje ?: "yt-dlp no está listo")
        Sesion.preparar(ctx)
        // nombre único: dos búsquedas de la misma canción ya no chocan por el proceso ni por el archivo
        val tag = "audio_${videoId}_${seq.incrementAndGet()}"
        val salida = File(ctx.cacheDir, "yt_$tag.json").apply { delete() }
        val r = YoutubeDLRequest("https://www.youtube.com/watch?v=$videoId")
        r.addOption("--simulate")
        r.addOption("-f", when (q) {
            EffectiveQuality.Low -> "wa[ext=m4a]/wa/ba"
            EffectiveQuality.Normal -> "ba[abr<=140][ext=m4a]/ba[abr<=140]/ba[ext=m4a]/ba/b"
            EffectiveQuality.High -> "ba[ext=m4a]/ba/b"
        })
        r.addCommands(listOf("--print-to-file", "%()j", salida.absolutePath))
        comunes(r)
        try {
            ejecutarCancelable(r, tag)
        } catch (e: kotlinx.coroutines.CancellationException) {
            salida.delete(); throw e
        } catch (e: Exception) {
            salida.delete()
            error(mensajeError(e))
        }
        val txt = salida.takeIf { it.exists() }?.readText()?.trim().orEmpty().also { salida.delete() }
        if (txt.isEmpty()) error("yt-dlp no devolvió información")
        val j = JSONObject(txt.lineSequence().first { it.isNotBlank() })
        // Con -f elegido, yt-dlp deja la URL en "url" (o en requested_formats si combinó)
        val fmt = j.optJSONArray("requested_formats")?.optJSONObject(0) ?: j
        val url = fmt.optString("url").ifBlank { error("yt-dlp no devolvió URL de audio") }
        val headers = mutableMapOf<String, String>()
        (fmt.optJSONObject("http_headers") ?: j.optJSONObject("http_headers"))?.let { h ->
            h.keys().forEach { k -> headers[k] = h.optString(k) }
        }
        val ext = fmt.optString("ext")
        return ResolvedAudio(
            url = url,
            mime = if (ext == "webm") "audio/webm" else "audio/mp4",
            bitrate = fmt.optDouble("abr", 0.0).toInt(),
            expiresAt = urlExpiry(url, System.currentTimeMillis() + 4 * 60 * 60 * 1000L),
            headers = headers,
        )
    }

    /** URL del video (sin audio) hasta [maxHeight], por si NewPipe falla. */
    suspend fun video(videoId: String, maxHeight: Int): ResolvedAudio {
        iniciar()
        if (!listo) error("yt-dlp no está listo")
        Sesion.preparar(ctx)
        val salida = File(ctx.cacheDir, "ytv_$videoId.json").apply { delete() }
        val r = YoutubeDLRequest("https://www.youtube.com/watch?v=$videoId")
        r.addOption("--simulate")
        r.addOption("-f", "bv*[height<=$maxHeight][vcodec^=avc1]/bv*[height<=$maxHeight]/b[height<=$maxHeight]")
        r.addCommands(listOf("--print-to-file", "%()j", salida.absolutePath))
        comunes(r)
        try { YoutubeDL.getInstance().execute(r, "video_$videoId") } catch (e: Exception) { salida.delete(); error(mensajeError(e)) }
        val txt = salida.takeIf { it.exists() }?.readText()?.trim().orEmpty().also { salida.delete() }
        val j = JSONObject(txt.lineSequence().first { it.isNotBlank() })
        val fmt = j.optJSONArray("requested_formats")?.optJSONObject(0) ?: j
        val headers = mutableMapOf<String, String>()
        (fmt.optJSONObject("http_headers") ?: j.optJSONObject("http_headers"))?.let { h -> h.keys().forEach { k -> headers[k] = h.optString(k) } }
        return ResolvedAudio(fmt.optString("url").ifBlank { error("yt-dlp no devolvió video") }, "video/mp4", fmt.optInt("height"),
            System.currentTimeMillis() + 4 * 60 * 60 * 1000L, headers)
    }

    /** Descarga el audio (m4a si se puede, sin convertir) a [destino]. */
    suspend fun descargar(videoId: String, destino: File, alAvanzar: (Float) -> Unit) {
        iniciar()
        if (!listo) error("yt-dlp no está listo")
        Sesion.preparar(ctx)
        val tmpDir = File(ctx.cacheDir, "dl_$videoId").apply { deleteRecursively(); mkdirs() }
        val r = YoutubeDLRequest("https://www.youtube.com/watch?v=$videoId")
        r.addOption("-f", "ba[ext=m4a]/ba")
        r.addOption("-o", File(tmpDir, "audio.%(ext)s").absolutePath)
        r.addOption("--newline"); r.addOption("--no-mtime")
        r.addOption("--retries", "5"); r.addOption("--fragment-retries", "5")
        comunes(r)
        try {
            YoutubeDL.getInstance().execute(r, "dl_$videoId") { pct, _, _ -> if (pct >= 0) alAvanzar(pct / 100f) }
            val f = tmpDir.listFiles()?.firstOrNull { !it.name.endsWith(".part") && it.length() > 0 }
                ?: error("no se generó el archivo")
            f.copyTo(destino, overwrite = true)
        } catch (e: IllegalStateException) {
            throw e
        } catch (e: Exception) {
            error(mensajeError(e))
        } finally {
            tmpDir.deleteRecursively()
        }
    }
}
