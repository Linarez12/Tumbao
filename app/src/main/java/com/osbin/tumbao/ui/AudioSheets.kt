package com.osbin.tumbao.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.osbin.tumbao.TumbaoApp
import com.osbin.tumbao.playback.AudioFx
import com.osbin.tumbao.playback.SleepTimer
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

@Composable
private fun sliderColors() = SliderDefaults.colors(thumbColor = T.accent, activeTrackColor = T.accent, inactiveTrackColor = T.card2)

@Composable
private fun SheetTitle(text: String, sub: String? = null) {
    Column(Modifier.padding(horizontal = 22.dp, vertical = 4.dp)) {
        Text(text, style = MaterialTheme.typography.titleLarge)
        sub?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = T.muted) }
    }
}

/** Ecualizador con presets + bandas + graves. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EqualizerSheet(onDismiss: () -> Unit) {
    val s = TumbaoApp.repo.library.settings
    val info by AudioFx.info.collectAsStateWithLifecycle()
    val on by s.eqEnabled.collectAsStateWithLifecycle()
    val levelsRaw by s.eqLevels.collectAsStateWithLifecycle()
    val preset by s.eqPreset.collectAsStateWithLifecycle()
    val bass by s.bass.collectAsStateWithLifecycle()
    val normalize by s.normalize.collectAsStateWithLifecycle()
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = T.card, dragHandle = { BottomSheetDefaults.DragHandle(color = T.card2) }) {
        Row(Modifier.padding(end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { SheetTitle("Ecualizador", "Se aplica a todo lo que suena en Tumbao") }
            Switch(on, { s.setEqEnabled(it) }, colors = SwitchDefaults.colors(checkedTrackColor = T.accent, checkedThumbColor = T.onAccent))
        }
        val eq = info
        if (eq == null) {
            Text("Dale play a una canción para activar el ecualizador.", color = T.muted, modifier = Modifier.padding(22.dp))
        } else {
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(eq.presets) { name ->
                    FilterChip(selected = preset == name, onClick = {
                        s.setEqPreset(name); s.setEqEnabled(true)
                        s.setEqLevels(AudioFx.presetLevels(name, eq.bands.size, eq.minMb, eq.maxMb).joinToString(","))
                    }, label = { Text(name) }, border = null, shape = RoundedCornerShape(50),
                        colors = FilterChipDefaults.filterChipColors(containerColor = T.card2, labelColor = T.text, selectedContainerColor = T.accent, selectedLabelColor = T.onAccent))
                }
            }
            val levels = levelsRaw.split(",").mapNotNull { it.trim().toIntOrNull() }
            Row(Modifier.fillMaxWidth().height(220.dp).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                eq.bands.forEachIndexed { i, hz ->
                    Column(Modifier.weight(1f).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
                        val v = levels.getOrElse(i) { 0 }
                        Text("${if (v > 0) "+" else ""}${(v / 100f).roundToInt()}", style = MaterialTheme.typography.labelSmall, color = T.muted)
                        VerticalEqSlider(
                            value = v, min = eq.minMb, max = eq.maxMb, enabled = on,
                            onChange = { nv ->
                                val n = List(eq.bands.size) { j -> if (j == i) nv else levels.getOrElse(j) { 0 } }
                                s.setEqPreset("Personalizado"); s.setEqLevels(n.joinToString(","))
                            },
                            modifier = Modifier.weight(1f).width(44.dp).padding(vertical = 8.dp))
                        Text(if (hz >= 1000) "${hz / 1000}k" else "$hz", style = MaterialTheme.typography.labelSmall, color = T.muted)
                    }
                }
            }
            Text("Refuerzo de graves", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 22.dp, top = 14.dp))
            Slider(bass.toFloat(), { s.setBass(it.roundToInt()) }, valueRange = 0f..1000f, enabled = on, colors = sliderColors(), modifier = Modifier.padding(horizontal = 18.dp))
        }
        Row(Modifier.fillMaxWidth().clickable { s.setNormalize(!normalize) }.padding(horizontal = 22.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Nivelar volumen", style = MaterialTheme.typography.titleMedium)
                Text("Sube las canciones bajitas y evita que otras truenen (Android 9+)", style = MaterialTheme.typography.bodySmall, color = T.muted)
            }
            Switch(normalize, { s.setNormalize(it) }, colors = SwitchDefaults.colors(checkedTrackColor = T.accent, checkedThumbColor = T.onAccent))
        }
        Spacer(Modifier.height(28.dp))
    }
}

/** Velocidad y tono (estilo Metrolist/Kreate). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SpeedSheet(onDismiss: () -> Unit) {
    val s = TumbaoApp.repo.library.settings
    val speed by s.speed.collectAsStateWithLifecycle()
    val pitch by s.pitch.collectAsStateWithLifecycle()
    val skip by s.skipSilence.collectAsStateWithLifecycle()
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = T.card, dragHandle = { BottomSheetDefaults.DragHandle(color = T.card2) }) {
        SheetTitle("Velocidad y tono")
        Text("Velocidad · ${"%.2f".format(speed)}×", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 22.dp, top = 14.dp))
        Slider(speed, { s.setSpeed((it * 20).roundToInt() / 20f) }, valueRange = 0.5f..2f, colors = sliderColors(), modifier = Modifier.padding(horizontal = 18.dp))
        Text("Tono · ${"%.2f".format(pitch)}×", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 22.dp, top = 6.dp))
        Slider(pitch, { s.setPitch((it * 20).roundToInt() / 20f) }, valueRange = 0.5f..2f, colors = sliderColors(), modifier = Modifier.padding(horizontal = 18.dp))
        Row(Modifier.padding(horizontal = 18.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PillButton("Normal", Icons.Rounded.RestartAlt) { s.setSpeed(1f); s.setPitch(1f) }
            PillButton("Nightcore") { s.setSpeed(1.25f); s.setPitch(1.25f) }
            PillButton("Slowed") { s.setSpeed(0.85f); s.setPitch(0.85f) }
        }
        Row(Modifier.fillMaxWidth().clickable { s.setSkipSilence(!skip) }.padding(horizontal = 22.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Saltar silencios", style = MaterialTheme.typography.titleMedium)
                Text("Quita los silencios al inicio, al final y entre partes", style = MaterialTheme.typography.bodySmall, color = T.muted)
            }
            Switch(skip, { s.setSkipSilence(it) }, colors = SwitchDefaults.colors(checkedTrackColor = T.accent, checkedThumbColor = T.onAccent))
        }
        Spacer(Modifier.height(28.dp))
    }
}

/** Temporizador para dormir. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SleepTimerSheet(onDismiss: () -> Unit) {
    val endsAt by SleepTimer.endsAt.collectAsStateWithLifecycle()
    val endOfSong by SleepTimer.endOfSong.collectAsStateWithLifecycle()
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(endsAt) { while (endsAt != null) { now = System.currentTimeMillis(); delay(1000) } }
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = T.card, dragHandle = { BottomSheetDefaults.DragHandle(color = T.card2) }) {
        SheetTitle("Temporizador", when {
            endsAt != null -> { val left = ((endsAt!! - now) / 1000).coerceAtLeast(0); "Se pausa en ${left / 60}:${"%02d".format(left % 60)} (con desvanecido)" }
            endOfSong -> "Se pausa al terminar esta canción"
            else -> "La música se pausa sola"
        })
        Column(Modifier.padding(vertical = 8.dp)) {
            listOf(5, 10, 15, 30, 45, 60, 90).forEach { m ->
                SheetAction(Icons.Rounded.Timer, if (m < 60) "$m minutos" else if (m == 60) "1 hora" else "1 h ${m - 60} min") { SleepTimer.start(m); onDismiss() }
            }
            SheetAction(Icons.Rounded.MusicOff, "Al terminar la canción") { SleepTimer.atEndOfSong(); onDismiss() }
            if (endsAt != null || endOfSong) SheetAction(Icons.Rounded.TimerOff, "Apagar temporizador", color = MaterialTheme.colorScheme.error) { SleepTimer.cancel(); onDismiss() }
        }
        Spacer(Modifier.height(20.dp))
    }
}

/** "¿Dónde suena?" como en Spotify: automático, este teléfono, una bocina conectada, o bocina + teléfono. */
@Composable
fun AudioOutputPicker(accent: androidx.compose.ui.graphics.Color = T.accent) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(Unit) { com.osbin.tumbao.playback.AudioOutput.init(ctx) }
    val out = com.osbin.tumbao.playback.AudioOutput
    val devices by out.devices.collectAsStateWithLifecycle()
    val mode by out.mode.collectAsStateWithLifecycle()
    val target by out.target.collectAsStateWithLifecycle()
    val echo by out.echoDelayMs.collectAsStateWithLifecycle()
    val notice by out.notice.collectAsStateWithLifecycle()
    LaunchedEffect(notice) { notice?.let { android.widget.Toast.makeText(ctx, it, android.widget.Toast.LENGTH_LONG).show(); out.clearNotice() } }

    @Composable
    fun Option(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, sub: String, selected: Boolean, enabled: Boolean = true, onClick: () -> Unit) {
        Row(Modifier.fillMaxWidth().clickable(enabled = enabled, onClick = onClick).padding(horizontal = 18.dp, vertical = 10.dp)
            .alpha(if (enabled) 1f else 0.4f), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(if (selected) accent else T.card2), Alignment.Center) {
                Icon(icon, null, tint = if (selected) androidx.compose.ui.graphics.Color.White else T.text, modifier = Modifier.size(22.dp))
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, color = if (selected) accent else T.text)
                Text(sub, style = MaterialTheme.typography.bodySmall, color = T.muted)
            }
            if (selected) Icon(Icons.Rounded.CheckCircle, null, tint = accent)
        }
    }
    Column {
        Option(Icons.Rounded.AutoMode, "Automático", "Donde Android lo mande (bocina si hay, si no el teléfono)", mode == com.osbin.tumbao.playback.AudioOutput.Mode.Auto) {
            out.select(com.osbin.tumbao.playback.AudioOutput.Mode.Auto)
        }
        Option(Icons.Rounded.PhoneAndroid, "Sólo este teléfono", "Por el altavoz, aunque haya bocina conectada", mode == com.osbin.tumbao.playback.AudioOutput.Mode.Phone) {
            out.select(com.osbin.tumbao.playback.AudioOutput.Mode.Phone)
        }
        devices.forEach { d ->
            val icon = when (d.kind) {
                com.osbin.tumbao.playback.AudioOutput.Kind.Bluetooth -> Icons.Rounded.Bluetooth
                com.osbin.tumbao.playback.AudioOutput.Kind.Wired -> Icons.Rounded.Headphones
                else -> Icons.Rounded.Speaker
            }
            Option(icon, d.name, "Sólo en ${if (d.kind == com.osbin.tumbao.playback.AudioOutput.Kind.Bluetooth) "esta bocina" else "este dispositivo"}",
                mode == com.osbin.tumbao.playback.AudioOutput.Mode.Device && target == d.id) {
                out.select(com.osbin.tumbao.playback.AudioOutput.Mode.Device, d.id)
            }
        }
        val first = devices.firstOrNull { it.id == target } ?: devices.firstOrNull()
        Option(Icons.Rounded.SpeakerGroup, if (first != null) "${first.name} + este teléfono" else "Bocina + este teléfono",
            if (first != null) "Suena en los dos a la vez" else "Conecta una bocina por Bluetooth para usarlo",
            mode == com.osbin.tumbao.playback.AudioOutput.Mode.Both, enabled = first != null) {
            out.select(com.osbin.tumbao.playback.AudioOutput.Mode.Both, first?.id)
        }
        if (mode == com.osbin.tumbao.playback.AudioOutput.Mode.Both) {
            Column(Modifier.padding(horizontal = 18.dp, vertical = 6.dp)) {
                Text("Quitar el eco · ${echo} ms", style = MaterialTheme.typography.titleSmall)
                Text("La bocina Bluetooth suena un poquito tarde. Mueve esto hasta que el teléfono y la bocina suenen parejos.",
                    style = MaterialTheme.typography.bodySmall, color = T.muted)
                Slider(echo.toFloat(), { out.setEchoDelay((it / 10).roundToInt() * 10) }, valueRange = 0f..600f,
                    colors = SliderDefaults.colors(thumbColor = accent, activeTrackColor = accent, inactiveTrackColor = T.card2))
            }
        }
        if (devices.isEmpty()) Text("No veo bocinas ni audífonos conectados. Conéctalos en Ajustes de Bluetooth del teléfono y aparecen aquí solos.",
            style = MaterialTheme.typography.bodySmall, color = T.muted, modifier = Modifier.padding(horizontal = 18.dp, vertical = 6.dp))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AudioOutputSheet(onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = T.card, dragHandle = { BottomSheetDefaults.DragHandle(color = T.card2) }) {
        SheetTitle("¿Dónde suena?")
        AudioOutputPicker()
        Spacer(Modifier.height(28.dp))
    }
}

/**
 * Deslizador vertical del ecualizador, dibujado a mano: se queda dentro de su espacio
 * (el Slider girado de Material se salía y tapaba los presets).
 */
@Composable
private fun VerticalEqSlider(value: Int, min: Int, max: Int, enabled: Boolean, onChange: (Int) -> Unit, modifier: Modifier = Modifier) {
    val accent = if (enabled) T.accent else T.muted
    val track = T.card2
    val latest by androidx.compose.runtime.rememberUpdatedState(onChange)
    fun valueAt(y: Float, h: Float): Int {
        val f = (1f - (y / h)).coerceIn(0f, 1f)
        val raw = min + f * (max - min)
        return ((raw / 50f).roundToInt() * 50).coerceIn(min, max)   // pasos de 0.5 dB
    }
    androidx.compose.foundation.Canvas(
        modifier
            .pointerInput(enabled, min, max) {
                if (!enabled) return@pointerInput
                detectTapGestures { latest(valueAt(it.y, size.height.toFloat())) }
            }
            .pointerInput(enabled, min, max) {
                if (!enabled) return@pointerInput
                detectVerticalDragGestures(onDragStart = { latest(valueAt(it.y, size.height.toFloat())) }) { change, _ ->
                    change.consume(); latest(valueAt(change.position.y, size.height.toFloat()))
                }
            }
    ) {
        val cx = size.width / 2
        val w = 10.dp.toPx()
        val r = 11.dp.toPx()
        val top = r; val bottom = size.height - r; val len = bottom - top
        fun yOf(v: Int) = bottom - (v - min).toFloat() / (max - min) * len
        val zero = yOf(0.coerceIn(min, max)); val y = yOf(value.coerceIn(min, max))
        drawRoundRect(track, androidx.compose.ui.geometry.Offset(cx - w / 2, top), androidx.compose.ui.geometry.Size(w, len),
            androidx.compose.ui.geometry.CornerRadius(w / 2))
        // línea del 0 dB
        drawLine(accent.copy(alpha = 0.35f), androidx.compose.ui.geometry.Offset(cx - w * 1.3f, zero), androidx.compose.ui.geometry.Offset(cx + w * 1.3f, zero), 2.dp.toPx())
        val a = minOf(zero, y); val b = maxOf(zero, y)
        if (b - a > 0.5f) drawRoundRect(accent, androidx.compose.ui.geometry.Offset(cx - w / 2, a), androidx.compose.ui.geometry.Size(w, b - a),
            androidx.compose.ui.geometry.CornerRadius(w / 2))
        drawCircle(accent, r, androidx.compose.ui.geometry.Offset(cx, y))
        drawCircle(Color.White.copy(alpha = 0.9f), r * 0.42f, androidx.compose.ui.geometry.Offset(cx, y))
    }
}
