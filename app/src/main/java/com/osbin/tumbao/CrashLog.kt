package com.osbin.tumbao

import android.content.Context
import android.os.Build
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Si la app se cierra de golpe (o algo falla por dentro), el error se guarda en el teléfono
 * para verlo después en Ajustes → Diagnóstico y mandarlo.
 */
object CrashLog {
    private var file: File? = null
    private var version = "?"

    fun install(ctx: Context) {
        file = File(ctx.filesDir, "ultimo_error.txt")
        version = runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: "?"
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            runCatching { write("Se cerró la app (hilo ${t.name})", e) }
            previous?.uncaughtException(t, e)
        }
    }

    /** Un error que se atrapó sin cerrar la app (se guarda igual, por si ayuda). */
    fun record(where: String, e: Throwable) { runCatching { write("Error en $where (la app siguió abierta)", e) } }

    private fun write(title: String, e: Throwable) {
        val f = file ?: return
        val sw = StringWriter(); e.printStackTrace(PrintWriter(sw))
        val text = buildString {
            append(title).append('\n')
            append(SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())).append(" · Tumbao ").append(version)
            append(" · Android ").append(Build.VERSION.RELEASE).append(" · ").append(Build.MANUFACTURER).append(' ').append(Build.MODEL).append("\n\n")
            append(sw.toString().take(12_000))
        }
        f.writeText(text)
    }

    fun last(): String? = file?.takeIf { it.exists() }?.readText()
    fun clear() { file?.delete() }
}
