package com.osbin.tumbao.data

import android.annotation.SuppressLint
import android.content.Context
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import kotlin.coroutines.resume

/**
 * Sesión de YouTube dentro de la app (WebView), adaptada de MultiDownloader.
 * Las cookies se exportan a cookies.txt para yt-dlp, así YouTube no bloquea por "bot".
 * La contraseña nunca pasa por la app: sólo se guardan las cookies, en el almacenamiento privado.
 */
object Sesion {
    private val _activa = MutableStateFlow(false)
    val activa: StateFlow<Boolean> = _activa
    private var ultimoRefresco = 0L
    private val dominios = listOf("https://www.youtube.com", "https://accounts.google.com", "https://www.google.com")

    fun archivo(ctx: Context) = File(ctx.filesDir, "youtube_cookies.txt")

    /** El user-agent del WebView dice "wv"; Google a veces rechaza el inicio de sesión por eso. */
    fun agenteLimpio(original: String) = original.replace("; wv)", ")").replace(Regex("""Version/\d+\.\d+\s"""), "")

    fun revisar(): Boolean {
        val c = runCatching { CookieManager.getInstance().getCookie("https://www.youtube.com") }.getOrNull() ?: ""
        val si = c.contains("LOGIN_INFO=") || c.contains("SAPISID=")
        _activa.value = si
        return si
    }

    /** Guarda las cookies del WebView en formato cookies.txt (Netscape). */
    fun exportar(ctx: Context): Boolean {
        val cm = CookieManager.getInstance()
        cm.flush()
        if (!revisar()) { archivo(ctx).delete(); return false }
        val vence = System.currentTimeMillis() / 1000 + 180L * 24 * 3600
        val sb = StringBuilder("# Netscape HTTP Cookie File\n# Generado por Tumbao. No compartas este archivo.\n")
        for (url in dominios) {
            val dominio = "." + url.removePrefix("https://").removePrefix("www.").removePrefix("accounts.")
            val txt = cm.getCookie(url) ?: continue
            for (par in txt.split(";")) {
                val i = par.indexOf('=')
                if (i <= 0) continue
                sb.append(dominio).append("\tTRUE\t/\tTRUE\t").append(vence).append('\t')
                    .append(par.substring(0, i).trim()).append('\t').append(par.substring(i + 1).trim()).append('\n')
            }
        }
        archivo(ctx).writeText(sb.toString())
        return true
    }

    /** Antes de usar yt-dlp: renueva la sesión visitando YouTube por dentro (cada 20 min) y exporta. */
    suspend fun preparar(ctx: Context) {
        val hay = withContext(Dispatchers.Main) { revisar() }
        if (!hay) { archivo(ctx).delete(); return }
        if (System.currentTimeMillis() - ultimoRefresco > 20 * 60 * 1000) {
            withContext(Dispatchers.Main) { withTimeoutOrNull(20_000) { visitarYoutube(ctx) } }
            ultimoRefresco = System.currentTimeMillis()
        }
        withContext(Dispatchers.Main) { exportar(ctx) }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private suspend fun visitarYoutube(ctx: Context) = suspendCancellableCoroutine { cont ->
        val wv = WebView(ctx.applicationContext)
        wv.settings.javaScriptEnabled = true
        wv.settings.domStorageEnabled = true
        wv.settings.userAgentString = agenteLimpio(wv.settings.userAgentString)
        var listo = false
        wv.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView?, url: String?) {
                if (listo) return
                listo = true
                view?.postDelayed({
                    CookieManager.getInstance().flush()
                    wv.destroy()
                    if (cont.isActive) cont.resume(Unit)
                }, 2000)
            }
        }
        cont.invokeOnCancellation { runCatching { wv.destroy() } }
        wv.loadUrl("https://www.youtube.com/")
    }

    fun cerrar(ctx: Context) {
        CookieManager.getInstance().removeAllCookies(null)
        CookieManager.getInstance().flush()
        archivo(ctx).delete()
        _activa.value = false
    }
}
