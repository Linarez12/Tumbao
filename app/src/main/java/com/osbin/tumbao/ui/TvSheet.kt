package com.osbin.tumbao.ui

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.osbin.tumbao.tv.TvCast
import com.osbin.tumbao.tv.TvSound

/** "Ver en la TV": portada, título y letra en la pantalla grande, desde el navegador de la TV. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TvSheet(onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val url by TvCast.url.collectAsStateWithLifecycle()
    val tvs by TvCast.tvs.collectAsStateWithLifecycle()
    val sound by TvCast.sound.collectAsStateWithLifecycle()
    val control by TvCast.control.collectAsStateWithLifecycle()
    val tvAudio by TvCast.tvAudio.collectAsStateWithLifecycle()
    var error by remember { mutableStateOf<String?>(null) }
    val clip = LocalClipboardManager.current

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = T.card, dragHandle = { BottomSheetDefaults.DragHandle(color = T.card2) }) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 22.dp).padding(bottom = 28.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Cast, null, Modifier.size(26.dp), tint = T.accent)
                Spacer(Modifier.width(10.dp))
                Text("Transmitir a la TV", style = MaterialTheme.typography.titleLarge)
            }
            Spacer(Modifier.height(14.dp))
            CastDevices()
            Spacer(Modifier.height(26.dp))
            Text("Con la letra en pantalla", style = MaterialTheme.typography.titleMedium)
            Text("Abre Tumbao en el navegador de la TV: portada, título y letra sincronizada.", style = MaterialTheme.typography.bodySmall, color = T.muted)
            Spacer(Modifier.height(12.dp))

            val link = url
            if (link == null) {
                Steps()
                Spacer(Modifier.height(18.dp))
                Button(
                    onClick = { TvCast.start(ctx).onFailure { error = it.message } },
                    modifier = Modifier.fillMaxWidth().height(52.dp), shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(containerColor = T.accent),
                ) { Icon(Icons.Rounded.Language, null); Spacer(Modifier.width(8.dp)); Text("Mostrar en el navegador de la TV", fontWeight = FontWeight.Bold) }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 10.dp)) }
            } else {
                // La dirección grande, para copiarla en la TV
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(T.card2).padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text("En el navegador de tu TV escribe:", style = MaterialTheme.typography.bodyMedium, color = T.muted)
                    Spacer(Modifier.height(8.dp))
                    Text(link.removePrefix("http://"), fontSize = 26.sp, fontWeight = FontWeight.ExtraBold, color = T.text, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(12.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(9.dp).clip(CircleShape).background(if (tvs > 0) androidx.compose.ui.graphics.Color(0xFF5BE3B0) else T.muted))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            when (tvs) { 0 -> "Esperando a la TV…"; 1 -> "1 pantalla conectada"; else -> "$tvs pantallas conectadas" },
                            style = MaterialTheme.typography.labelLarge, color = if (tvs > 0) T.text else T.muted,
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        PillButton("Copiar", Icons.Rounded.ContentCopy) { clip.setText(AnnotatedString(link)) }
                        PillButton("Compartir", Icons.Rounded.Share) {
                            ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain")
                                .putExtra(Intent.EXTRA_TEXT, "Mira lo que suena en Tumbao: $link"), "Abrir en otra pantalla"))
                        }
                    }
                }

                Spacer(Modifier.height(22.dp))
                Text("¿Dónde suena?", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                TvSound.entries.forEach { opt ->
                    val sel = opt == sound
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(RoundedCornerShape(16.dp))
                            .background(if (sel) T.accent.copy(alpha = 0.16f) else T.card2)
                            .border(if (sel) 1.5.dp else 0.dp, if (sel) T.accent else T.card2, RoundedCornerShape(16.dp))
                            .clickable { TvCast.setSound(opt) }.padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            when (opt) { TvSound.Phone -> Icons.Rounded.PhoneAndroid; TvSound.Tv -> Icons.Rounded.Tv; TvSound.Both -> Icons.Rounded.SpeakerGroup },
                            null, tint = if (sel) T.accent else T.muted,
                        )
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(opt.label, style = MaterialTheme.typography.titleSmall)
                            Text(opt.hint, style = MaterialTheme.typography.bodySmall, color = T.muted)
                        }
                        if (sel) Icon(Icons.Rounded.CheckCircle, null, tint = T.accent)
                    }
                }
                if (sound != TvSound.Phone) Text(
                    if (tvAudio) "🔊 Ya está sonando en la TV"
                    else "En la TV presiona OK para activar su sonido. Mientras tanto sigue sonando el teléfono.",
                    style = MaterialTheme.typography.bodySmall, color = if (tvAudio) T.text else T.muted, modifier = Modifier.padding(top = 6.dp, start = 4.dp),
                )

                Spacer(Modifier.height(14.dp))
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable { TvCast.setControl(!control) }.padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Usar el control de la TV", style = MaterialTheme.typography.titleSmall)
                        Text("OK pausa · ◀ ▶ cambia de canción", style = MaterialTheme.typography.bodySmall, color = T.muted)
                    }
                    Switch(control, { TvCast.setControl(it) }, colors = SwitchDefaults.colors(checkedTrackColor = T.accent))
                }

                Spacer(Modifier.height(16.dp))
                Steps()
                Spacer(Modifier.height(16.dp))
                OutlinedButton(onClick = { TvCast.stop() }, modifier = Modifier.fillMaxWidth().height(48.dp), shape = CircleShape) {
                    Icon(Icons.Rounded.Close, null); Spacer(Modifier.width(6.dp)); Text("Dejar de mostrar en la TV")
                }
            }
        }
    }
}

/** TVs del mismo Wi-Fi: Chromecast / Google TV y Smart TVs con DLNA, como en Spotify o las apps de películas. */
@Composable
private fun CastDevices() {
    val ctx = LocalContext.current
    val devices by com.osbin.tumbao.cast.Transmitir.devices.collectAsStateWithLifecycle()
    val scanning by com.osbin.tumbao.cast.Transmitir.scanning.collectAsStateWithLifecycle()
    val state by com.osbin.tumbao.cast.Transmitir.state.collectAsStateWithLifecycle()
    val notice by com.osbin.tumbao.cast.Transmitir.notice.collectAsStateWithLifecycle()
    DisposableEffect(Unit) {
        com.osbin.tumbao.cast.Transmitir.startScan(ctx)
        onDispose { com.osbin.tumbao.cast.Transmitir.stopScan() }
    }
    val st = state
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(T.card2).padding(vertical = 8.dp)) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("TVs en tu Wi-Fi", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            if (scanning) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = T.accent)
        }
        devices.forEach { d ->
            val connected = (st as? com.osbin.tumbao.cast.Transmitir.State.Connected)?.name == d.name
            val connecting = (st as? com.osbin.tumbao.cast.Transmitir.State.Connecting)?.name == d.name
            Row(
                Modifier.fillMaxWidth().clickable {
                    if (connected) com.osbin.tumbao.cast.Transmitir.disconnect() else com.osbin.tumbao.cast.Transmitir.connect(ctx, d)
                }.padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(if (connected) T.accent else T.card), Alignment.Center) {
                    Icon(if (d.kind == com.osbin.tumbao.cast.CastDevice.Kind.GoogleCast) Icons.Rounded.Cast else Icons.Rounded.Tv, null,
                        tint = if (connected) androidx.compose.ui.graphics.Color.White else T.text)
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(d.name, style = MaterialTheme.typography.titleSmall, maxLines = 1)
                    Text(
                        when {
                            connected -> if ((st as com.osbin.tumbao.cast.Transmitir.State.Connected).playingOnTv) "Sonando aquí · toca para desconectar" else "Conectada · cargando la canción…"
                            connecting -> "Conectando…"
                            d.kind == com.osbin.tumbao.cast.CastDevice.Kind.GoogleCast -> "Google Cast · ${d.detail}"
                            else -> "DLNA · ${d.detail}"
                        },
                        style = MaterialTheme.typography.bodySmall, color = if (connected) T.accent else T.muted, maxLines = 1,
                    )
                }
                when {
                    connecting -> CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = T.accent)
                    connected -> Icon(Icons.Rounded.CheckCircle, null, tint = T.accent)
                }
            }
        }
        if (devices.isEmpty()) Text(
            if (scanning) "Buscando TVs en tu Wi-Fi…" else "No encontré TVs. Revisa que la TV esté encendida y en el mismo Wi-Fi que el teléfono.",
            style = MaterialTheme.typography.bodySmall, color = T.muted, modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
        )
        (st as? com.osbin.tumbao.cast.Transmitir.State.Error)?.let { e ->
            Text(e.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp).clickable { com.osbin.tumbao.cast.Transmitir.clearError() })
        }
        notice?.let { n ->
            Text(n, style = MaterialTheme.typography.bodySmall, color = T.muted,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp).clickable { com.osbin.tumbao.cast.Transmitir.clearNotice() })
        }
    }
    Text("Chromecast, Google TV y TVs con Chromecast integrado muestran la portada y el título. Las Smart TV con DLNA (Samsung, LG…) muestran lo que cada TV permita.",
        style = MaterialTheme.typography.bodySmall, color = T.muted, modifier = Modifier.padding(top = 8.dp, start = 4.dp, end = 4.dp))
}

@Composable
private fun Steps() {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(T.card2.copy(alpha = 0.6f)).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Cómo funciona", style = MaterialTheme.typography.titleSmall)
        Tip("1", "El teléfono y la TV tienen que estar en el mismo Wi-Fi.")
        Tip("2", "Abre el navegador de la TV (Samsung: Internet · LG: Navegador web · Android TV / Fire TV: Chrome, Silk o cualquier navegador).")
        Tip("3", "Escribe la dirección que te da Tumbao. Sirve también en una compu o tablet.")
        Tip("📺", "¿Tu TV no tiene navegador (Chromecast)? Usa \"Transmitir pantalla\" del celular y abre esa misma dirección en Chrome con el teléfono acostado.")
    }
}

@Composable
private fun Tip(n: String, text: String) {
    Row {
        Box(Modifier.size(22.dp).clip(CircleShape).background(T.accent.copy(alpha = 0.18f)), Alignment.Center) {
            Text(n, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = T.accent)
        }
        Spacer(Modifier.width(10.dp))
        Text(text, style = MaterialTheme.typography.bodySmall, color = T.text.copy(alpha = 0.85f))
    }
}
