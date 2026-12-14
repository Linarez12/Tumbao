package com.osbin.tumbao.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.osbin.tumbao.TumbaoApp
import com.osbin.tumbao.data.AppRelease
import com.osbin.tumbao.data.Updater
import kotlinx.coroutines.launch

/** **negrita** y `código` de las notas de GitHub. */
private fun inline(md: String): AnnotatedString = buildAnnotatedString {
    var i = 0
    val re = Regex("\\*\\*(.+?)\\*\\*|`(.+?)`|\\[(.+?)]\\((.+?)\\)")
    for (m in re.findAll(md)) {
        append(md.substring(i, m.range.first))
        when {
            m.groupValues[1].isNotEmpty() -> withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(m.groupValues[1]) }
            m.groupValues[2].isNotEmpty() -> withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(m.groupValues[2]) }
            else -> append(m.groupValues[3])
        }
        i = m.range.last + 1
    }
    append(md.substring(i))
}

/** Notas de la Release (Markdown sencillo: títulos, viñetas, negritas). */
@Composable
private fun ReleaseNotes(notes: String) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        notes.lines().map { it.trimEnd() }.filter { it.isNotBlank() && !it.startsWith("<!--") && !it.matches(Regex("^-{3,}$")) }.take(60).forEach { l ->
            when {
                l.startsWith("#") -> Text(inline(l.trimStart('#', ' ')), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 6.dp))
                l.trimStart().startsWith("- ") || l.trimStart().startsWith("* ") -> Row {
                    val indent = (l.length - l.trimStart().length) / 2
                    Spacer(Modifier.width((indent * 12).dp))
                    Text("•  ", color = T.accent)
                    Text(inline(l.trimStart().drop(2)), style = MaterialTheme.typography.bodyMedium)
                }
                else -> Text(inline(l), style = MaterialTheme.typography.bodyMedium, color = T.muted)
            }
        }
    }
}

/** Aviso de actualización: novedades + descargar e instalar aquí o abrir el APK en GitHub. */
@Composable
fun UpdateDialog() {
    val ctx = LocalContext.current
    val show by Updater.showDialog.collectAsStateWithLifecycle()
    val st by Updater.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    if (!show) return
    val http = TumbaoApp.repo.http
    val rel: AppRelease? = when (val s = st) {
        is Updater.State.Available -> s.release
        is Updater.State.Downloading -> s.release
        is Updater.State.Ready -> s.release
        is Updater.State.Error -> s.release
        else -> null
    }
    fun close() { Updater.showDialog.value = false }

    AlertDialog(
        onDismissRequest = { if (st !is Updater.State.Downloading) close() },
        containerColor = T.card,
        icon = { Icon(if (rel != null) Icons.Rounded.SystemUpdate else Icons.Rounded.CheckCircle, null, tint = T.accent) },
        title = {
            Text(when {
                rel != null -> "¡Hay una nueva versión!"
                st is Updater.State.Error -> "No se pudo revisar"
                else -> "Tumbao está al día"
            })
        },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                when (val s = st) {
                    is Updater.State.UpToDate -> Text("Tienes la versión más reciente (${s.version}).")
                    is Updater.State.Error -> if (rel == null) Text(s.message)
                    else -> {}
                }
                if (rel != null) {
                    Row(Modifier.clip(RoundedCornerShape(12.dp)).background(T.card2).padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text("${Updater.installedVersion(ctx)}  →  ", color = T.muted)
                        Text(rel.version, style = MaterialTheme.typography.titleMedium, color = T.accent)
                        Spacer(Modifier.weight(1f))
                        Text("${rel.apkSize / (1024 * 1024)} MB · ${rel.publishedAt}", style = MaterialTheme.typography.bodySmall, color = T.muted)
                    }
                    Spacer(Modifier.height(12.dp))
                    ReleaseNotes(rel.notes.ifBlank { "Mejoras y arreglos." })
                    when (val s = st) {
                        is Updater.State.Downloading -> {
                            Spacer(Modifier.height(14.dp))
                            LinearProgressIndicator(progress = { s.progress }, modifier = Modifier.fillMaxWidth(), color = T.accent, trackColor = T.card2)
                            Text("Descargando… ${(s.progress * 100).toInt()} %", style = MaterialTheme.typography.bodySmall, color = T.muted)
                        }
                        is Updater.State.Error -> Text(s.message, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 10.dp))
                        is Updater.State.Ready -> if (!Updater.canInstall(ctx)) Text(
                            "Android pide que permitas a Tumbao instalar apps. Activa el permiso y vuelve a tocar «Instalar».",
                            color = T.muted, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 10.dp))
                        else -> {}
                    }
                    Spacer(Modifier.height(10.dp))
                    Text("Se instala encima: no pierdes tus playlists ni tus Me gusta.", style = MaterialTheme.typography.bodySmall, color = T.muted)
                }
            }
        },
        confirmButton = {
            when (val s = st) {
                is Updater.State.Available, is Updater.State.Error -> if (rel != null)
                    Button(onClick = { scope.launch { Updater.download(ctx, http, rel) } }, colors = ButtonDefaults.buttonColors(containerColor = T.accent, contentColor = T.onAccent)) {
                        Icon(Icons.Rounded.Download, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Descargar e instalar")
                    } else TextButton(onClick = ::close) { Text("Cerrar") }
                is Updater.State.Ready -> Button(onClick = { Updater.install(ctx, s.file) }, colors = ButtonDefaults.buttonColors(containerColor = T.accent, contentColor = T.onAccent)) {
                    Icon(Icons.Rounded.InstallMobile, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Instalar")
                }
                is Updater.State.Downloading -> TextButton(onClick = {}, enabled = false) { Text("Descargando…") }
                else -> TextButton(onClick = ::close) { Text("Listo") }
            }
        },
        dismissButton = {
            if (rel != null && st !is Updater.State.Downloading) Column(horizontalAlignment = Alignment.End) {
                TextButton(onClick = { Updater.openInBrowser(ctx, rel.apkUrl) }) { Text("Descargar desde GitHub") }
                Row {
                    TextButton(onClick = { Updater.skip(ctx, rel.version) }) { Text("Omitir versión", color = T.muted) }
                    TextButton(onClick = ::close) { Text("Después", color = T.muted) }
                }
            }
        },
    )
}
