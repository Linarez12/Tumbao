package com.osbin.tumbao.ui

import android.content.Intent
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.osbin.tumbao.TumbaoApp
import com.osbin.tumbao.data.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen() {
    val nav = LocalNav.current
    val repo = TumbaoApp.repo
    val lib = repo.library
    val s = lib.settings
    val ctx = LocalContext.current
    val theme by s.theme.collectAsStateWithLifecycle()
    val pure by s.pureBlack.collectAsStateWithLifecycle()
    val accent by s.accent.collectAsStateWithLifecycle()
    val dynamic by s.dynamicColor.collectAsStateWithLifecycle()
    val playerBg by s.playerBackground.collectAsStateWithLifecycle()
    val corner by s.artCorner.collectAsStateWithLifecycle()
    val startTab by s.startTab.collectAsStateWithLifecycle()
    val hidden by s.hiddenSections.collectAsStateWithLifecycle()
    val lyricsSize by s.lyricsSize.collectAsStateWithLifecycle()
    val autoplay by s.autoplay.collectAsStateWithLifecycle()
    val saver by s.dataSaver.collectAsStateWithLifecycle()
    val engine by s.engine.collectAsStateWithLifecycle()
    val downloads by lib.downloads.collectAsStateWithLifecycle()
    val sesion by Sesion.activa.collectAsStateWithLifecycle()
    val motor by repo.ytdlp.estado.collectAsStateWithLifecycle()
    val profile by repo.profiles.current.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var aviso by remember { mutableStateOf<String?>(null) }
    var switching by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }
    var sheet by remember { mutableStateOf<String?>(null) }
    val sponsor by s.sponsorBlock.collectAsStateWithLifecycle()
    val eqOn by s.eqEnabled.collectAsStateWithLifecycle()
    val eqPreset by s.eqPreset.collectAsStateWithLifecycle()
    val speed by s.speed.collectAsStateWithLifecycle()
    val skipSil by s.skipSilence.collectAsStateWithLifecycle()
    val cacheMb by s.cacheMb.collectAsStateWithLifecycle()
    val translate by s.lyricsTranslate.collectAsStateWithLifecycle()
    var cacheUsed by remember { mutableLongStateOf(-1L) }
    LaunchedEffect(Unit) { cacheUsed = kotlinx.coroutines.withContext(Dispatchers.IO) { runCatching { com.osbin.tumbao.playback.AudioCache.usedMb(ctx) }.getOrDefault(0) } }
    val exportBackup = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch(Dispatchers.IO) {
            aviso = runCatching {
                ctx.contentResolver.openOutputStream(uri)!!.use { it.write(lib.exportBackup().toString().toByteArray()) }
                "Respaldo guardado ✔"
            }.getOrElse { "No se pudo guardar: ${it.message}" }
        }
    }
    val importBackup = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch(Dispatchers.IO) {
            aviso = runCatching {
                val txt = ctx.contentResolver.openInputStream(uri)!!.use { it.readBytes().decodeToString() }
                val r = lib.importBackup(org.json.JSONObject(txt))
                "Restaurado: $r"
            }.getOrElse { "No se pudo restaurar: ${it.message}" }
        }
    }
    when (sheet) {
        "eq" -> EqualizerSheet { sheet = null }
        "speed" -> SpeedSheet { sheet = null }
    }
    aviso?.let { a -> LaunchedEffect(a) { android.widget.Toast.makeText(ctx, a, android.widget.Toast.LENGTH_LONG).show() } }
    LaunchedEffect(Unit) { Sesion.revisar() }
    val login = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { Sesion.revisar() }

    if (switching) ProfilesSheet { switching = false }
    if (confirmClear) ConfirmDialog("Borrar historial", "Se borra el historial y «Lo más escuchado» de ${profile.name}.", "Borrar", { confirmClear = false }) {
        lib.clearHistory(); confirmClear = false
    }

    LazyColumn(Modifier.fillMaxSize().background(T.bg).statusBarsPadding(), contentPadding = PaddingValues(bottom = nav.bottomPadding)) {
        item {
            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                CircleIcon(Icons.AutoMirrored.Rounded.ArrowBack, "Atrás", size = 36.dp) { nav.pop() }
                Spacer(Modifier.width(14.dp))
                Text("Ajustes", style = MaterialTheme.typography.headlineLarge)
            }
        }
        item {
            Row(Modifier.padding(horizontal = 16.dp).clip(RoundedCornerShape(20.dp)).background(T.card).clickable { switching = true }.padding(14.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Avatar(profile, 52.dp)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(profile.name, style = MaterialTheme.typography.titleMedium)
                    Text("Toca para cambiar o agregar perfiles", style = MaterialTheme.typography.bodySmall, color = T.muted)
                }
                Icon(Icons.Rounded.SwitchAccount, null, tint = T.muted)
            }
        }

        // ---------------- Apariencia ----------------
        item { SettingsGroup("Apariencia") {
            Column(Modifier.padding(horizontal = 18.dp, vertical = 12.dp)) {
                Text("Tema", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(10.dp))
                Segmented(ThemeMode.entries.map { it.label }, ThemeMode.entries.indexOf(theme),
                    listOf(Icons.Rounded.BrightnessAuto, Icons.Rounded.LightMode, Icons.Rounded.DarkMode)) { s.setTheme(ThemeMode.entries[it]) }
            }
            SettingSwitch("Negro puro", "En modo oscuro usa negro total (ahorra batería en pantallas AMOLED)", pure) { s.setPureBlack(it) }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
                SettingSwitch("Colores de tu fondo de pantalla", "Material You: toma el color de acento de tu fondo", dynamic) { s.setDynamicColor(it) }
            val songColor by s.songColor.collectAsStateWithLifecycle()
            SettingSwitch("Color de la canción", "El acento de toda la app cambia con la portada de lo que suena", songColor) { s.setSongColor(it) }
            Column(Modifier.padding(vertical = 12.dp).then(if (dynamic) Modifier.background(Color.Transparent) else Modifier)) {
                Text("Color de acento", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(horizontal = 18.dp),
                    color = if (dynamic) T.muted else T.text)
                Spacer(Modifier.height(10.dp))
                LazyRow(contentPadding = PaddingValues(horizontal = 18.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(Accent.entries) { a ->
                        val c = if (a == Accent.Mono) T.text else Color(a.argb)
                        val sel = a == accent && !dynamic
                        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.clickable { s.setDynamicColor(false); s.setAccent(a) }) {
                            Box(Modifier.size(42.dp).clip(CircleShape).background(c)
                                .then(if (sel) Modifier.border(3.dp, T.bg, CircleShape).border(5.dp, c, CircleShape) else Modifier), Alignment.Center) {
                                if (sel) Icon(Icons.Rounded.Check, null, tint = if (a == Accent.Mono) T.bg else White, modifier = Modifier.size(20.dp))
                            }
                            Text(a.label, style = MaterialTheme.typography.labelSmall, color = T.muted, modifier = Modifier.padding(top = 4.dp))
                        }
                    }
                }
            }
            Column(Modifier.padding(horizontal = 18.dp, vertical = 12.dp)) {
                Text("Fondo del reproductor", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(10.dp))
                Segmented(listOf("Portada", "Difuminado", "Liso"), PlayerBackground.entries.indexOf(playerBg)) { s.setPlayerBackground(PlayerBackground.entries[it]) }
            }
            Column(Modifier.padding(horizontal = 18.dp, vertical = 12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Redondez de carátulas", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    Box(Modifier.size(34.dp).clip(RoundedCornerShape((corner * 34 / 156).dp + 2.dp)).background(Color(0xFF6E6A50)))
                }
                Slider(corner.toFloat(), { s.setArtCorner(it.toInt()) }, valueRange = 0f..40f,
                    colors = SliderDefaults.colors(thumbColor = T.accent, activeTrackColor = T.accent, inactiveTrackColor = T.card2))
            }
            Column(Modifier.padding(horizontal = 18.dp, vertical = 12.dp)) {
                Row { Text("Tamaño de la letra", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f)); Text("$lyricsSize", color = T.muted) }
                Slider(lyricsSize.toFloat(), { s.setLyricsSize(it.toInt()) }, valueRange = 20f..40f,
                    colors = SliderDefaults.colors(thumbColor = T.accent, activeTrackColor = T.accent, inactiveTrackColor = T.card2))
            }
        } }

        item { SettingsGroup("Tumbi, la mascota") {
            val mascot by s.mascot.collectAsStateWithLifecycle()
            val mascotRecs by s.mascotRecs.collectAsStateWithLifecycle()
            val t = rememberInfiniteTransition(label = "tumbi")
            val ph by t.animateFloat(0f, 1f, infiniteRepeatable(tween(520, easing = LinearEasing)), label = "p")
            val d = kotlin.math.sin(ph * 2 * Math.PI).toFloat()
            Row(Modifier.padding(horizontal = 18.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                TumbiFace(Modifier.size(64.dp), earWiggle = if (mascot) d * 14f else 0f, squash = if (mascot) d * 0.5f else 0f,
                    happy = mascot && d > 0.6f, eyesOpen = if (mascot) 1f else 0.1f)
                Spacer(Modifier.width(14.dp))
                Text("Tumbi pasea por la app, baila cuando suena música y te recomienda canciones. Tócalo para que te sugiera algo; mantenlo presionado para que se duerma.",
                    style = MaterialTheme.typography.bodySmall, color = T.muted)
            }
            SettingSwitch("Mostrar a Tumbi", "Aparece de vez en cuando sobre la barra de abajo", mascot) { s.setMascot(it) }
            SettingSwitch("Que recomiende canciones", "Según lo que escuchas, o tendencias si recién empiezas", mascotRecs) { s.setMascotRecs(it) }
        } }
        item { SettingsGroup("Pachanga") {
            SettingInfo(Icons.Rounded.Celebration, "Armar una Pachanga", "Tus amigos ponen canciones desde su celular, con la app o desde el navegador") { nav.push(Route.Pachanga) }
            SettingInfo(Icons.Rounded.QrCodeScanner, "Unirme a una Pachanga", "Escanea el QR de quien está poniendo la música") { nav.push(Route.PachangaGuest()) }
        } }
        item { SettingsGroup("Inicio") {
            Column(Modifier.padding(horizontal = 18.dp, vertical = 12.dp)) {
                Text("Abrir la app en", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(10.dp))
                Segmented(StartTab.entries.map { it.label }, StartTab.entries.indexOf(startTab)) { s.setStartTab(StartTab.entries[it]) }
            }
            HomeSection.entries.forEach { sec ->
                SettingSwitch(sec.label, "Mostrar en Inicio", sec.name !in hidden) { s.toggleSection(sec) }
            }
        } }

        // ---------------- Cuenta y audio ----------------
        item { SettingsGroup("Cuenta de YouTube") {
            if (sesion) {
                SettingInfo(Icons.Rounded.VerifiedUser, "Sesión iniciada", "yt-dlp usa tu sesión para que YouTube no bloquee la reproducción")
                SettingInfo(Icons.Rounded.Logout, "Cerrar sesión", "Borra las cookies guardadas en este teléfono", danger = true) { Sesion.cerrar(ctx) }
            } else {
                SettingInfo(Icons.Rounded.Login, "Iniciar sesión", "Recomendado: evita el error de «YouTube bloqueó la reproducción». Tu contraseña no se guarda.") {
                    login.launch(Intent(ctx, LoginActivity::class.java))
                }
            }
        } }
        item { SettingsGroup("Motor de audio") {
            Engine.entries.forEach { e ->
                Row(Modifier.fillMaxWidth().clickable { s.setEngine(e) }.padding(horizontal = 18.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(e.label, style = MaterialTheme.typography.titleMedium)
                        Text(e.desc, style = MaterialTheme.typography.bodySmall, color = T.muted)
                    }
                    RadioButton(selected = engine == e, onClick = { s.setEngine(e) }, colors = RadioButtonDefaults.colors(selectedColor = T.accent, unselectedColor = T.muted))
                }
            }
            val estado = when (val m = motor) {
                is EstadoMotor.Iniciando -> "Preparando…"
                is EstadoMotor.Actualizando -> m.texto
                is EstadoMotor.Listo -> "Versión ${m.version}"
                is EstadoMotor.Falla -> m.mensaje
            }
            SettingInfo(Icons.Rounded.Update, "Actualizar yt-dlp", aviso ?: estado) { scope.launch(Dispatchers.IO) { aviso = repo.ytdlp.actualizar() } }
            var nightly by remember { mutableStateOf(repo.ytdlp.nightly) }
            SettingSwitch("yt-dlp nightly", "Arreglos el mismo día cuando YouTube cambia algo (menos probado)", nightly) { v ->
                nightly = v; repo.ytdlp.nightly = v
                scope.launch(Dispatchers.IO) { aviso = repo.ytdlp.actualizar() }
            }
            SettingInfo(Icons.Rounded.MonitorHeart, "Diagnóstico de reproducción", "Qué motor contestó, cuánto tardó y los errores") { nav.push(Route.Diagnostics) }
        } }
        item { SettingsGroup("Calidad de audio") {
            val q by s.audioQuality.collectAsStateWithLifecycle()
            AudioQuality.entries.forEach { e ->
                Row(Modifier.fillMaxWidth().clickable { s.setAudioQuality(e) }.padding(horizontal = 18.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(e.label, style = MaterialTheme.typography.titleMedium)
                        Text(e.detail, style = MaterialTheme.typography.bodySmall, color = T.muted)
                    }
                    RadioButton(selected = q == e, onClick = { s.setAudioQuality(e) }, colors = RadioButtonDefaults.colors(selectedColor = T.accent, unselectedColor = T.muted))
                }
            }
        } }
        item { SettingsGroup("Reproducción") {
            SettingSwitch("Autoplay", "Al terminar la cola, seguir con canciones parecidas", autoplay) { s.setAutoplay(it) }
            SettingSwitch("Ahorro de datos", "Usar la calidad de audio más baja", saver) { s.setDataSaver(it) }
            SettingSwitch("Saltar partes sin música", "Intros habladas y finales de los videos, con SponsorBlock", sponsor) { s.setSponsorBlock(it) }
            SettingSwitch("Saltar silencios", "Quita silencios al inicio, al final y entre partes", skipSil) { s.setSkipSilence(it) }
            val keep by s.keepPlaying.collectAsStateWithLifecycle()
            val resume by s.resumeOnConnect.collectAsStateWithLifecycle()
            val mute by s.pauseOnMute.collectAsStateWithLifecycle()
            val mix by s.mixWithOthers.collectAsStateWithLifecycle()
            val skipErr by s.skipOnError.collectAsStateWithLifecycle()
            val swipe by s.miniSwipe.collectAsStateWithLifecycle()
            SettingSwitch("Seguir sonando al cerrar la app", "Si lo apagas, al quitar Tumbao de recientes se detiene la música", keep) { s.setKeepPlaying(it) }
            SettingSwitch("Reanudar al conectar audífonos o bocina", "Si la música se pausó al desconectarlos", resume) { s.setResumeOnConnect(it) }
            SettingSwitch("No pausar por otras apps", "Sigue sonando si abres TikTok, Instagram o un video. Las llamadas sí la pausan", mix) { s.setMixWithOthers(it) }
            SettingSwitch("Pausar con el volumen en 0", "Y sigue sola cuando lo subes", mute) { s.setPauseOnMute(it) }
            SettingSwitch("Si una canción no carga, pasar a la siguiente", "Si fallan 3 seguidas se detiene (seguro es el internet)", skipErr) { s.setSkipOnError(it) }
            SettingSwitch("Deslizar el mini reproductor", "A los lados para cambiar de canción", swipe) { s.setMiniSwipe(it) }
        } }
        item { SettingsGroup("Transiciones") {
            val fade by s.crossfade.collectAsStateWithLifecycle()
            Column(Modifier.padding(horizontal = 18.dp, vertical = 12.dp)) {
                Text("Fundido entre canciones · ${if (fade == 0) "apagado" else "$fade s"}", style = MaterialTheme.typography.titleMedium)
                Text("Baja suave al final de cada canción y sube al empezar la siguiente", style = MaterialTheme.typography.bodySmall, color = T.muted)
                Slider(fade.toFloat(), { s.setCrossfade(it.toInt()) }, valueRange = 0f..12f, steps = 11,
                    colors = SliderDefaults.colors(thumbColor = T.accent, activeTrackColor = T.accent, inactiveTrackColor = T.card2))
            }
            val vq by s.videoQuality.collectAsStateWithLifecycle()
            Column(Modifier.padding(horizontal = 18.dp, vertical = 8.dp)) {
                Text("Calidad del video", style = MaterialTheme.typography.titleMedium)
                Text("En el reproductor, toca «Video» para ver el videoclip sincronizado", style = MaterialTheme.typography.bodySmall, color = T.muted)
                val qs = listOf(360, 480, 720, 1080)
                Segmented(listOf("360p", "480p", "720p", "1080p"), qs.indexOf(vq).coerceAtLeast(0)) { s.setVideoQuality(qs[it]) }
            }
        } }
        item { SettingsGroup("Sonido") {
            SettingInfo(Icons.Rounded.GraphicEq, "Ecualizador", if (eqOn) "Activado · $eqPreset" else "Apagado") { sheet = "eq" }
            SettingInfo(Icons.Rounded.Speed, "Velocidad y tono", if (speed == 1f) "Normal" else "${"%.2f".format(speed)}×") { sheet = "speed" }
        } }
        item { SettingsGroup("Caché y datos") {
            Column(Modifier.padding(horizontal = 18.dp, vertical = 12.dp)) {
                Text("Caché de canciones · ${if (cacheMb >= 4096) "sin límite práctico" else "$cacheMb MB"}", style = MaterialTheme.typography.titleMedium)
                Text("Lo que escuchas se guarda para volver a sonar sin gastar datos. Usado: ${if (cacheUsed < 0) "…" else "$cacheUsed MB"}. El cambio se aplica al reabrir la app.",
                    style = MaterialTheme.typography.bodySmall, color = T.muted)
                val opts = listOf(256, 512, 1024, 2048, 4096)
                Segmented(listOf("256", "512", "1 GB", "2 GB", "4 GB"), opts.indexOf(cacheMb).coerceAtLeast(0)) { s.setCacheMb(opts[it]) }
            }
            SettingInfo(Icons.Rounded.CleaningServices, "Vaciar caché", "Las descargas no se tocan") {
                scope.launch(Dispatchers.IO) { com.osbin.tumbao.playback.AudioCache.clear(ctx); cacheUsed = 0; aviso = "Caché vaciada" }
            }
        } }
        item { SettingsGroup("Letras") {
            SettingSwitch("Traducir letras", "Debajo de cada línea, si la canción está en otro idioma. También hay un botón en la letra.", translate) { s.setLyricsTranslate(it) }
            val roman by s.lyricsRomanize.collectAsStateWithLifecycle()
            val karaoke by s.lyricsKaraoke.collectAsStateWithLifecycle()
            val lang by s.lyricsLang.collectAsStateWithLifecycle()
            Column(Modifier.padding(horizontal = 18.dp, vertical = 8.dp)) {
                Text("Traducir al", style = MaterialTheme.typography.titleMedium)
                LazyRow(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(LYRICS_LANGS.entries.toList()) { (code, name) ->
                        FilterChip(selected = lang == code, onClick = { s.setLyricsLang(code) }, label = { Text(name) }, border = null, shape = RoundedCornerShape(50),
                            colors = FilterChipDefaults.filterChipColors(containerColor = T.card2, labelColor = T.text, selectedContainerColor = T.accent, selectedLabelColor = T.onAccent))
                    }
                }
            }
            SettingSwitch("Pronunciación", "Letras en coreano, japonés, ruso… con su lectura en letras latinas", roman) { s.setLyricsRomanize(it) }
            SettingSwitch("Karaoke", "La línea que suena se va pintando palabra por palabra", karaoke) { s.setLyricsKaraoke(it) }
            val glow by s.lyricsGlow.collectAsStateWithLifecycle()
            SettingSwitch("Brillo en la línea que suena", "Un resplandor suave sobre la letra activa", glow) { s.setLyricsGlow(it) }
            val pauseHist by s.pauseSearchHistory.collectAsStateWithLifecycle()
            SettingSwitch("Pausar historial de búsquedas", "No guardar lo que buscas", pauseHist) { s.setPauseSearchHistory(it) }
        } }
        item { SettingsGroup("Biblioteca") {
            SettingInfo(Icons.Rounded.Download, "Importar playlists", "Spotify, Apple Music, Deezer, YouTube Music o CSV") { nav.push(Route.Import()) }
            SettingInfo(Icons.Rounded.ArrowCircleDown, "Descargas", "${downloads.size} canciones · ${lib.downloadDir.path}")
            SettingInfo(Icons.Rounded.AutoAwesome, "Tu Recap", "Tus estadísticas de la semana, mes o año") { nav.push(Route.Recap) }
            SettingInfo(Icons.Rounded.Backup, "Crear respaldo", "Me gusta, playlists, historial y artistas de ${profile.name} en un archivo") {
                exportBackup.launch("tumbao-respaldo-${profile.name.lowercase().replace(" ", "-")}.json")
            }
            SettingInfo(Icons.Rounded.Restore, "Restaurar respaldo", "Se mezcla con lo que ya tienes, no borra nada") { importBackup.launch(arrayOf("application/json", "*/*")) }
            SettingInfo(Icons.Rounded.History, "Borrar historial", "También reinicia «Lo más escuchado» de este perfil", danger = true) { confirmClear = true }
        } }
        item { SettingsGroup("Actualizaciones") {
            val up by com.osbin.tumbao.data.Updater.state.collectAsStateWithLifecycle()
            var auto by remember { mutableStateOf(com.osbin.tumbao.data.Updater.autoCheck(ctx)) }
            SettingInfo(Icons.Rounded.SystemUpdate, "Buscar actualizaciones", when (val u = up) {
                is com.osbin.tumbao.data.Updater.State.Checking -> "Revisando…"
                is com.osbin.tumbao.data.Updater.State.Available -> "¡Hay versión ${u.release.version}! Toca para verla"
                is com.osbin.tumbao.data.Updater.State.UpToDate -> "Tienes la última (${u.version})"
                else -> "Tienes la ${com.osbin.tumbao.data.Updater.installedVersion(ctx)}"
            }) { scope.launch { com.osbin.tumbao.data.Updater.check(ctx, repo.http, manual = true) } }
            SettingSwitch("Avisarme de versiones nuevas", "Revisa GitHub al abrir la app", auto) { auto = it; com.osbin.tumbao.data.Updater.setAutoCheck(ctx, it) }
            SettingInfo(Icons.Rounded.OpenInNew, "Ver todas las versiones", "github.com/Linarez12/Tumbao/releases") {
                com.osbin.tumbao.data.Updater.openInBrowser(ctx, com.osbin.tumbao.data.Updater.RELEASES)
            }
        } }
        item { SettingsGroup("Acerca de") {
            SettingInfo(Icons.Rounded.Info, "Tumbao ${com.osbin.tumbao.data.Updater.installedVersion(ctx)}", "Hecho por Osbin. Audio con NewPipeExtractor y yt-dlp, datos de YouTube Music, letras de LRCLib y YouTube Music, SponsorBlock. Diseño inspirado en Mochy Music.")
        } }
    }
}

@Composable
fun Segmented(options: List<String>, selected: Int, icons: List<ImageVector>? = null, onSelect: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().clip(CircleShape).background(T.card2).padding(4.dp)) {
        options.forEachIndexed { i, o ->
            Row(Modifier.weight(1f).clip(CircleShape).background(if (i == selected) T.bg else Color.Transparent).clickable { onSelect(i) }.padding(vertical = 9.dp),
                horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                icons?.getOrNull(i)?.let { Icon(it, null, Modifier.size(16.dp), tint = if (i == selected) T.text else T.muted); Spacer(Modifier.width(5.dp)) }
                Text(o, style = MaterialTheme.typography.labelLarge, color = if (i == selected) T.text else T.muted, maxLines = 1)
            }
        }
    }
}

@Composable
private fun SettingsGroup(title: String, content: @Composable ColumnScope.() -> Unit) {
    Text(title, style = MaterialTheme.typography.labelLarge, color = T.muted, modifier = Modifier.padding(start = 24.dp, top = 22.dp, bottom = 8.dp))
    Column(Modifier.padding(horizontal = 16.dp).clip(RoundedCornerShape(20.dp)).background(T.card), content = content)
}

@Composable
private fun SettingSwitch(title: String, sub: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(horizontal = 18.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(sub, style = MaterialTheme.typography.bodySmall, color = T.muted)
        }
        Spacer(Modifier.width(10.dp))
        Switch(checked = checked, onCheckedChange = onChange, colors = SwitchDefaults.colors(
            checkedTrackColor = if (T.accent == T.text) Color(0xFF34C759) else T.accent, checkedThumbColor = White,
            uncheckedTrackColor = T.card2, uncheckedBorderColor = T.card2, uncheckedThumbColor = T.muted))
    }
}

@Composable
private fun SettingInfo(icon: ImageVector, title: String, sub: String, danger: Boolean = false, onClick: (() -> Unit)? = null) {
    val color = if (danger) MaterialTheme.colorScheme.error else T.text
    Row(Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(horizontal = 18.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = if (danger) color else T.muted, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(16.dp))
        Column {
            Text(title, style = MaterialTheme.typography.titleMedium, color = color)
            Text(sub, style = MaterialTheme.typography.bodySmall, color = T.muted)
        }
    }
}
