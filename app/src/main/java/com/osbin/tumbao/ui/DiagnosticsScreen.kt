package com.osbin.tumbao.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.osbin.tumbao.TumbaoApp
import com.osbin.tumbao.data.PlaybackLog
import com.osbin.tumbao.data.Sesion
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Diagnóstico de reproducción (como el de Mochy): qué motor consigue el audio, cuánto tarda y por qué falla. */
@Composable
fun DiagnosticsScreen() {
    val nav = LocalNav.current
    val ctx = LocalContext.current
    val repo = TumbaoApp.repo
    val entries by PlaybackLog.entries.collectAsStateWithLifecycle()
    val engine by repo.library.engine.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var testing by remember { mutableStateOf(false) }
    val logged by Sesion.activa.collectAsStateWithLifecycle()

    fun header() = "Tumbao ${ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName} · Android ${Build.VERSION.RELEASE} · ${Build.MODEL}\n" +
        "Motor: ${engine.label} · Calidad: ${repo.effectiveQuality()} · yt-dlp ${repo.ytdlp.version()}${if (repo.ytdlp.nightly) " (nightly)" else ""} · " +
        "Sesión YouTube: ${if (logged) "sí" else "no"}" +
        (if (System.currentTimeMillis() < repo.preferYtDlpUntil) " · NewPipe viene fallando: yt-dlp arranca a la par" else "")

    LazyColumn(Modifier.fillMaxSize().background(T.bg).statusBarsPadding(), contentPadding = PaddingValues(bottom = nav.bottomPadding + 20.dp)) {
        item {
            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                CircleIcon(Icons.AutoMirrored.Rounded.ArrowBack, "Atrás") { nav.pop() }
                Spacer(Modifier.width(12.dp))
                Text("Diagnóstico", style = MaterialTheme.typography.headlineMedium)
            }
        }
        item {
            Column(Modifier.padding(horizontal = 16.dp).clip(RoundedCornerShape(18.dp)).background(T.card).padding(16.dp)) {
                Text(header(), style = MaterialTheme.typography.bodySmall, color = T.muted)
                Spacer(Modifier.height(12.dp))
                listOf("NewPipe", "yt-dlp").forEach { e ->
                    val st = PlaybackLog.stats(e)
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(e, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                        Text("✓ ${st.ok}   ✗ ${st.fail}   ${if (st.ok > 0) "${"%.1f".format(st.avgMs / 1000f)} s" else "—"}",
                            style = MaterialTheme.typography.bodyMedium)
                    }
                }
                if (!logged) Text("Consejo: si YouTube bloquea seguido, inicia sesión en Ajustes → Cuenta de YouTube.",
                    style = MaterialTheme.typography.bodySmall, color = T.accent, modifier = Modifier.padding(top = 8.dp))
            }
        }
        // Último cierre o error interno guardado (para mandarlo y arreglarlo)
        item {
            var crash by remember { mutableStateOf(com.osbin.tumbao.CrashLog.last()) }
            crash?.let { c ->
                Column(Modifier.padding(16.dp).clip(RoundedCornerShape(18.dp)).background(T.card).padding(16.dp)) {
                    Text("Último error guardado", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(6.dp))
                    Text(c.lines().take(14).joinToString("\n"), style = MaterialTheme.typography.bodySmall, color = T.muted,
                        fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace)
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        PillButton("Compartir", Icons.Rounded.Share) {
                            ctx.startActivity(android.content.Intent.createChooser(android.content.Intent(android.content.Intent.ACTION_SEND)
                                .setType("text/plain").putExtra(android.content.Intent.EXTRA_TEXT, c), "Mandar el error"))
                        }
                        PillButton("Borrar") { com.osbin.tumbao.CrashLog.clear(); crash = null }
                    }
                }
            }
        }
        item {
            Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PillButton(if (testing) "Probando…" else "Probar ahora", Icons.Rounded.PlayCircle, bg = T.accent, fg = T.onAccent) {
                    if (testing) return@PillButton
                    testing = true
                    scope.launch {
                        // Una canción conocida por cada motor, sin caché
                        withContext(Dispatchers.IO) {
                            val id = "kJQP7kiw5Fk"
                            runCatching { repo.resolver.invalidate(id); repo.resolver.resolve(id) }
                                .onSuccess { PlaybackLog.add(id, "NewPipe", 0, true, "prueba: ${it.bitrate} kbps") }
                                .onFailure { PlaybackLog.add(id, "NewPipe", 0, false, "prueba: ${it.message}") }
                            runCatching { repo.ytdlp.audio(id, false) }
                                .onSuccess { PlaybackLog.add(id, "yt-dlp", 0, true, "prueba: ${it.bitrate} kbps") }
                                .onFailure { PlaybackLog.add(id, "yt-dlp", 0, false, "prueba: ${it.message}") }
                        }
                        testing = false
                    }
                }
                PillButton("Copiar", Icons.Rounded.ContentCopy) {
                    (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
                        .setPrimaryClip(ClipData.newPlainText("Diagnóstico Tumbao", PlaybackLog.text(header())))
                    android.widget.Toast.makeText(ctx, "Copiado. Pégalo donde quieras reportar el problema.", android.widget.Toast.LENGTH_SHORT).show()
                }
                PillButton("Borrar", Icons.Rounded.DeleteSweep) { PlaybackLog.clear() }
            }
        }
        if (entries.isEmpty()) item { EmptyHint("Aquí aparece cada canción que se carga: con qué motor, cuánto tardó y si hubo error.") }
        val f = SimpleDateFormat("HH:mm:ss", Locale.US)
        items(entries, key = { it.at.toString() + it.engine + it.id }) { e ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 5.dp)) {
                Icon(if (e.ok) Icons.Rounded.CheckCircle else Icons.Rounded.Error, null,
                    tint = if (e.ok) T.accent else MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp).padding(top = 2.dp))
                Spacer(Modifier.width(10.dp))
                Column {
                    Text("${f.format(Date(e.at))} · ${e.engine} · ${if (e.ms > 0) "${e.ms} ms" else "prueba"} · ${e.id}", style = MaterialTheme.typography.labelMedium)
                    Text(e.detail, style = MaterialTheme.typography.bodySmall, color = T.muted, fontFamily = FontFamily.Monospace)
                }
            }
        }
    }
}
