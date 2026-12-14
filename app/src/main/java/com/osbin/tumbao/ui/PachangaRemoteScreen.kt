package com.osbin.tumbao.ui

import android.annotation.SuppressLint
import android.graphics.BitmapFactory
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.WebViewAssetLoader
import com.osbin.tumbao.TumbaoApp
import com.osbin.tumbao.data.Song
import com.osbin.tumbao.pachanga.ListenAlong
import com.osbin.tumbao.playback.PlayerConnection
import okio.ByteString.Companion.toByteString
import org.json.JSONObject
import java.io.File

/**
 * Entrar a una Pachanga POR INTERNET con el código (cada quien con su red). Usa la misma página de los invitados
 * del navegador, dentro de la app, y "Escuchar aquí" suena con el reproductor de Tumbao.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun PachangaRemoteScreen(code: String, player: PlayerConnection) {
    val nav = LocalNav.current
    val profile by TumbaoApp.repo.profiles.current.collectAsState()
    var web by remember { mutableStateOf<WebView?>(null) }
    androidx.activity.compose.BackHandler { if (web?.canGoBack() == true) web?.goBack() else nav.pop() }
    DisposableEffect(Unit) { onDispose { web?.destroy() } }
    Box(Modifier.fillMaxSize().background(Color.Black).statusBarsPadding()) {
        AndroidView(factory = { ctx ->
            val loader = WebViewAssetLoader.Builder().addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(ctx)).build()
            WebView(ctx).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.mediaPlaybackRequiresUserGesture = false
                webChromeClient = WebChromeClient()
                webViewClient = object : WebViewClient() {
                    override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? = loader.shouldInterceptRequest(request.url)
                }
                addJavascriptInterface(object {
                    @JavascriptInterface fun profileName(): String = profile.name
                    @JavascriptInterface fun profileAvatar(): String = runCatching {
                        val f = File(profile.avatarPath!!)
                        val bmp = BitmapFactory.decodeFile(f.path)
                        val out = java.io.ByteArrayOutputStream()
                        android.graphics.Bitmap.createScaledBitmap(bmp, 192, 192, true).compress(android.graphics.Bitmap.CompressFormat.JPEG, 82, out)
                        "data:image/jpeg;base64," + out.toByteArray().toByteString().base64()
                    }.getOrDefault("")
                    @JavascriptInterface fun setListening(on: Boolean) {
                        post { if (on) ListenAlong.start(player) else ListenAlong.stop() }
                    }
                    @JavascriptInterface fun sync(songJson: String, posMs: Double, playing: Boolean, sampledAt: Double) {
                        val song = runCatching { JSONObject(songJson).let { o -> Song(o.getString("id"), o.optString("title"), o.optString("artist"), o.optString("thumbnail"), o.optLong("duration")) } }.getOrNull()
                        post { ListenAlong.update(song, posMs.toLong(), playing, sampledAt.toLong()) }
                    }
                }, "TumbaoNative")
                loadUrl("https://appassets.androidplatform.net/assets/pachanga/index.html?p=$code")
                web = this
            }
        }, modifier = Modifier.fillMaxSize())
    }
}
