package com.osbin.tumbao.pachanga

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.WebViewAssetLoader
import com.osbin.tumbao.TumbaoApp
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okio.ByteString.Companion.toByteString
import org.json.JSONObject

/**
 * Pachanga por internet (cada quien con su Wi-Fi o sus datos). El anfitrión se registra en el servidor
 * público de PeerJS con un código; los invitados se conectan directo a su teléfono por WebRTC y cada pedido
 * se pasa tal cual al servidor local de la Pachanga. No hace falta tener servidor propio.
 */
object RemoteHost {
    enum class Status { Off, Starting, On, Error }
    private val _status = MutableStateFlow(Status.Off); val status: StateFlow<Status> = _status
    private val _code = MutableStateFlow<String?>(null); val code: StateFlow<String?> = _code
    private val _error = MutableStateFlow<String?>(null); val error: StateFlow<String?> = _error

    private var web: WebView? = null
    private var port = 0
    private var pin = ""
    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    const val PREFIX = "tumbao-pch-"
    /** Página para invitados sin la app (GitHub Pages del repositorio). */
    const val DEFAULT_WEB = "https://linarez12.github.io/Tumbao/pachanga"
    private const val ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789"

    fun newCode() = (1..6).map { ALPHABET.random() }.joinToString("")

    /** Enlace para los que entran desde el navegador (página publicada en GitHub Pages u otro lado). */
    fun webLink(ctx: Context): String? {
        val base = ctx.getSharedPreferences("pachanga", Context.MODE_PRIVATE).getString("web_base", RemoteHost.DEFAULT_WEB)!!.trim().trimEnd('/')
        val c = _code.value ?: return null
        return if (base.isBlank()) null else "$base/?p=$c"
    }

    @SuppressLint("SetJavaScriptEnabled")
    fun start(ctx: Context, localPort: Int, localPin: String) {
        if (web != null) return
        port = localPort; pin = localPin
        val c = newCode()
        _code.value = c; _status.value = Status.Starting; _error.value = null
        val loader = WebViewAssetLoader.Builder().addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(ctx)).build()
        val w = WebView(ctx.applicationContext)
        w.settings.javaScriptEnabled = true
        w.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? = loader.shouldInterceptRequest(request.url)
        }
        w.addJavascriptInterface(Bridge(), "TumbaoHost")
        w.loadUrl("https://appassets.androidplatform.net/assets/pachanga/host.html")
        web = w
    }

    fun stop() {
        main.post {
            web?.evaluateJavascript("stop()", null)
            web?.destroy(); web = null
        }
        _status.value = Status.Off; _code.value = null
    }

    private class Bridge {
        @JavascriptInterface fun ready() = main.post { web?.evaluateJavascript("start(${JSONObject.quote(PREFIX + _code.value)})", null) }.let { }
        @JavascriptInterface fun onOpen(id: String) { _status.value = Status.On }
        @JavascriptInterface fun onError(type: String) {
            _error.value = when (type) {
                "network", "server-error", "socket-error", "socket-closed" -> "Sin conexión con el servidor de enlace. Revisa tu internet."
                "unavailable-id" -> "Ese código ya está en uso; vuelve a activar"
                "browser-incompatible" -> "Este teléfono no soporta conexiones por internet (WebRTC)"
                else -> null
            }
            if (type == "unavailable-id" || type == "browser-incompatible") _status.value = Status.Error
        }

        /** Un pedido de un invitado: se manda al servidor local y la respuesta vuelve por el mismo canal. */
        @JavascriptInterface fun request(cid: String, raw: String) {
            scope.launch {
                val m = runCatching { JSONObject(raw) }.getOrNull() ?: return@launch
                val id = m.optString("id")
                val path = m.optString("path").takeIf { it.startsWith("/") } ?: "/"
                val out = JSONObject().put("id", id)
                runCatching {
                    var body = m.optString("body").takeIf { m.has("body") && !m.isNull("body") }
                    // Por internet el código secreto ya hace de PIN: se agrega solo al unirse
                    if (path.startsWith("/api/join") && body != null) body = JSONObject(body).apply { if (optString("c").isBlank()) put("c", pin) }.toString()
                    val url = "http://127.0.0.1:$port" + if (path.startsWith("/api/info")) path.replace(Regex("([?&])c=[^&]*"), "$1").let { p -> p + (if ('?' in p) "&" else "?") + "c=$pin" } else path
                    val req = Request.Builder().url(url)
                    if (body != null) req.post(body.toRequestBody("application/json; charset=utf-8".toMediaType()))
                    TumbaoApp.repo.http.newCall(req.build()).execute().use { r ->
                        val type = r.header("Content-Type").orEmpty()
                        val bytes = r.body!!.bytes()
                        out.put("status", r.code).put("type", type)
                        if (type.contains("json") || type.startsWith("text")) out.put("body", bytes.decodeToString())
                        else out.put("b64", bytes.toByteString().base64())
                    }
                }.onFailure { out.put("status", 502).put("body", JSONObject().put("ok", false).put("error", "La Pachanga no respondió").toString()) }
                main.post { web?.evaluateJavascript("reply(${JSONObject.quote(cid)}, ${JSONObject.quote(out.toString())})", null) }
            }
        }
    }
}
