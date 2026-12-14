package com.osbin.tumbao.ui

import android.annotation.SuppressLint
import android.graphics.Color as AColor
import android.os.Bundle
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.osbin.tumbao.data.Sesion

/** Navegador interno para iniciar sesión en YouTube una sola vez (adaptado de MultiDownloader). */
class LoginActivity : ComponentActivity() {
    private val urlLogin = "https://accounts.google.com/ServiceLogin?service=youtube&uilel=3&passive=true" +
        "&continue=https%3A%2F%2Fwww.youtube.com%2Fsignin%3Faction_handle_signin%3Dtrue%26app%3Dm%26next%3Dhttps%253A%252F%252Fm.youtube.com%252F"

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(SystemBarStyle.dark(AColor.TRANSPARENT), SystemBarStyle.dark(AColor.TRANSPARENT))
        super.onCreate(savedInstanceState)
        CookieManager.getInstance().setAcceptCookie(true)
        setContent {
            TumbaoTheme {
                var iniciada by remember { mutableStateOf(Sesion.revisar()) }
                Column(Modifier.fillMaxSize().background(T.bg).statusBarsPadding().navigationBarsPadding()) {
                    Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        CircleIcon(Icons.Rounded.Close, "Cerrar", size = 36.dp) { finish() }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(if (iniciada) "Sesión iniciada" else "Iniciar sesión en YouTube", style = MaterialTheme.typography.titleMedium)
                            Text(
                                if (iniciada) "Ya puedes tocar Listo" else "Sólo una vez. Tu contraseña no se guarda en la app.",
                                style = MaterialTheme.typography.bodySmall, color = T.muted,
                            )
                        }
                        PillButton("Listo", Icons.Rounded.Check, bg = if (iniciada) T.accent else T.card2, fg = if (iniciada) T.onAccent else T.text) {
                            Sesion.exportar(this@LoginActivity)
                            setResult(if (Sesion.revisar()) RESULT_OK else RESULT_CANCELED)
                            finish()
                        }
                    }
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { c ->
                            WebView(c).apply {
                                settings.javaScriptEnabled = true
                                settings.domStorageEnabled = true
                                settings.userAgentString = Sesion.agenteLimpio(settings.userAgentString)
                                CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                                webViewClient = object : WebViewClient() {
                                    override fun onPageFinished(view: WebView?, url: String?) {
                                        CookieManager.getInstance().flush()
                                        iniciada = Sesion.revisar()
                                    }
                                }
                                loadUrl(if (Sesion.revisar()) "https://m.youtube.com/" else urlLogin)
                            }
                        },
                    )
                }
            }
        }
    }

    override fun onPause() {
        super.onPause()
        Sesion.exportar(this)
    }
}
