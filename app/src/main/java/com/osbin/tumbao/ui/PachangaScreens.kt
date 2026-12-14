package com.osbin.tumbao.ui

import android.content.Intent
import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.automirrored.rounded.VolumeDown
import androidx.compose.material.icons.automirrored.rounded.Login
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import com.osbin.tumbao.TumbaoApp
import com.osbin.tumbao.data.Song
import com.osbin.tumbao.data.formatDuration
import com.osbin.tumbao.pachanga.*
import com.osbin.tumbao.playback.PlayerConnection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.random.Random

private val REACTIONS = listOf("🔥", "❤️", "💃", "🙌", "😂", "🎉")
private val PARTY = Color(0xFFFF5C8A)

// ======================= piezas compartidas =======================

@Composable
private fun QrCode(text: String, modifier: Modifier) {
    val bmp = remember(text) {
        val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 600, 600, mapOf(EncodeHintType.MARGIN to 1))
        Bitmap.createBitmap(m.width, m.height, Bitmap.Config.ARGB_8888).apply {
            for (x in 0 until m.width) for (y in 0 until m.height) setPixel(x, y, if (m[x, y]) 0xFF0B0B0C.toInt() else 0xFFFFFFFF.toInt())
        }.asImageBitmap()
    }
    Image(bmp, "Código QR de la Pachanga", modifier, filterQuality = FilterQuality.None)
}

/** Cara de un miembro: foto (bytes o URL) o la inicial. */
@Composable
private fun Face(name: String, avatar: Any?, size: androidx.compose.ui.unit.Dp, ring: Boolean = false) {
    val colors = listOf(0xFF6E6A50, 0xFF4F6B57, 0xFF59647A, 0xFF6F454B, 0xFF5A527A, 0xFF6B5B3F, 0xFF3C7A8C)
    Box(
        Modifier.size(size).clip(CircleShape).background(Color(colors[name.length % colors.size]))
            .then(if (ring) Modifier.background(PARTY) else Modifier),
        Alignment.Center,
    ) {
        if (avatar != null) AsyncImage(avatar, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().clip(CircleShape))
        else Text(name.firstOrNull()?.uppercase() ?: "?", color = White, fontWeight = FontWeight.Bold, fontSize = (size.value * 0.42f).sp)
    }
}

@Composable
private fun PersonChip(name: String, avatar: Any?, tag: String, highlight: Boolean = false, onClick: (() -> Unit)? = null) {
    Column(Modifier.width(78.dp).then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier), horizontalAlignment = Alignment.CenterHorizontally) {
        Box {
            Face(name, avatar, 62.dp)
            if (highlight) Box(Modifier.align(Alignment.BottomEnd).size(22.dp).clip(CircleShape).background(PARTY), Alignment.Center) {
                Icon(Icons.Rounded.Star, null, Modifier.size(14.dp), tint = White)
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(tag, style = MaterialTheme.typography.labelSmall, color = T.muted, maxLines = 1)
    }
}

/** Emojis que suben flotando cuando alguien reacciona. */
private data class Flying(val key: Long, val emoji: String, val name: String, val x: Float)

@Composable
private fun FloatingReactions(items: List<Flying>, onDone: (Long) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        items.forEach { f ->
            key(f.key) {
                val y = remember { Animatable(0f) }
                LaunchedEffect(Unit) { y.animateTo(1f, tween(2600)); onDone(f.key) }
                Column(
                    Modifier.offset(x = maxWidth * f.x, y = maxHeight * (0.85f - 0.6f * y.value)).alpha((1f - y.value).coerceIn(0f, 1f)),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(f.emoji, fontSize = 34.sp)
                    Text(f.name, style = MaterialTheme.typography.labelSmall, color = White,
                        modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(Black.copy(alpha = 0.5f)).padding(horizontal = 6.dp, vertical = 1.dp))
                }
            }
        }
    }
}

@Composable
private fun NowCard(song: Song?, positionMs: Long, durationMs: Long, playing: Boolean, byName: String?, byAvatar: Any?) {
    Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp).clip(RoundedCornerShape(26.dp)).background(Color(0xFF1C1A24))) {
        song?.let { AsyncImage(it.artwork, null, contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize().blur(40.dp).alpha(0.5f)) }
        Column(Modifier.padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (song != null) Artwork(song.artwork, Modifier.size(104.dp), corner = 16.dp)
                else Box(Modifier.size(104.dp).clip(RoundedCornerShape(16.dp)).background(Color(0xFF2A2833)), Alignment.Center) { TumbiFace(Modifier.size(70.dp)) }
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text(if (song == null) "Nada sonando" else if (playing) "SONANDO AHORA" else "EN PAUSA",
                        style = MaterialTheme.typography.labelMedium, color = White.copy(alpha = 0.6f))
                    Text(song?.title ?: "Pon la primera canción 👇", style = MaterialTheme.typography.titleLarge, color = White, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    song?.let { Text(it.artist, color = White.copy(alpha = 0.75f), maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    if (byName != null) Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Face(byName, byAvatar, 20.dp); Spacer(Modifier.width(6.dp))
                        Text("La puso $byName", style = MaterialTheme.typography.labelMedium, color = White.copy(alpha = 0.8f))
                    }
                }
            }
            if (durationMs > 0) {
                Spacer(Modifier.height(14.dp))
                LinearProgressIndicator(progress = { (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) }, Modifier.fillMaxWidth().height(5.dp).clip(CircleShape),
                    color = White, trackColor = White.copy(alpha = 0.2f), drawStopIndicator = {})
            }
        }
    }
}

@Composable
private fun ReactionBar(onReact: (String) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        REACTIONS.forEach { e ->
            Box(Modifier.size(50.dp).clip(CircleShape).background(T.card).clickable { onReact(e) }, Alignment.Center) { Text(e, fontSize = 24.sp) }
        }
    }
}

// ======================= ANFITRIÓN =======================

@Composable
fun PachangaHostScreen(player: PlayerConnection) {
    val nav = LocalNav.current
    val ctx = LocalContext.current
    val repo = TumbaoApp.repo
    val server by Pachanga.server.collectAsStateWithLifecycle()
    val url by Pachanga.url.collectAsStateWithLifecycle()
    val profile by repo.profiles.current.collectAsStateWithLifecycle()
    val ps by player.state.collectAsStateWithLifecycle()
    var error by remember { mutableStateOf<String?>(null) }
    var flying by remember { mutableStateOf(listOf<Flying>()) }
    var confirmStop by remember { mutableStateOf(false) }
    var kick by remember { mutableStateOf<Member?>(null) }

    val noMembers = remember { kotlinx.coroutines.flow.MutableStateFlow(emptyList<Member>()) }
    val noAdded = remember { kotlinx.coroutines.flow.MutableStateFlow(emptyMap<String, Member>()) }
    val members by (server?.membersFlow ?: noMembers).collectAsStateWithLifecycle()
    val addedBy by (server?.addedByFlow ?: noAdded).collectAsStateWithLifecycle()
    LaunchedEffect(server) {
        server?.reactionsFlow?.collect { r -> flying = flying + Flying(r.id, r.emoji, r.name, Random.nextFloat() * 0.75f + 0.05f) }
    }

    if (confirmStop) ConfirmDialog("Terminar la Pachanga", "Tus invitados ya no podrán poner canciones. La música sigue sonando.", "Terminar", { confirmStop = false }) {
        Pachanga.stop(); confirmStop = false
    }
    kick?.let { m ->
        ConfirmDialog("Sacar a ${m.name}", "Ya no podrá poner canciones (puede volver a escanear el QR).", "Sacar", { kick = null }) { server?.kick(m.id); kick = null }
    }

    Box(Modifier.fillMaxSize().background(T.bg)) {
        LazyColumn(Modifier.fillMaxSize().statusBarsPadding(), contentPadding = PaddingValues(bottom = nav.bottomPadding)) {
            item {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    CircleIcon(Icons.AutoMirrored.Rounded.ArrowBack, "Atrás", size = 36.dp) { nav.pop() }
                    Spacer(Modifier.width(14.dp))
                    Text("Pachanga", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f))
                    if (server != null) PillButton("Terminar", bg = MaterialTheme.colorScheme.error.copy(alpha = 0.15f), fg = MaterialTheme.colorScheme.error) { confirmStop = true }
                }
            }
            if (server == null || url == null) {
                item {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        TumbiFace(Modifier.size(140.dp), happy = true, earWiggle = 10f)
                        Text("Armá la Pachanga 🎉", style = MaterialTheme.typography.headlineLarge, textAlign = TextAlign.Center)
                        Spacer(Modifier.height(8.dp))
                        Text("Tu teléfono pone la música y tus amigos escanean un QR para agregar canciones a la cola y reaccionar. Pueden entrar desde Tumbao o desde el navegador, sin instalar nada.",
                            color = T.muted, textAlign = TextAlign.Center)
                        Spacer(Modifier.height(20.dp))
                        PillButton("Empezar la Pachanga", Icons.Rounded.Celebration, bg = PARTY, fg = White) {
                            Pachanga.start(ctx).onFailure { error = it.message }.onSuccess { error = null }
                        }
                        error?.let { Text(it, color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 12.dp)) }
                        Spacer(Modifier.height(12.dp))
                        PillButton("Unirme a la Pachanga de alguien", Icons.Rounded.QrCodeScanner) { nav.push(Route.PachangaGuest()) }
                        Spacer(Modifier.height(24.dp))
                        Text("En el mismo Wi-Fi entran con el QR. Si están en otro internet (otra casa, sus datos), activa «Por internet» y pásales el código.",
                            color = T.muted, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
                    }
                }
            } else {
                val link = url!!
                item {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).clip(RoundedCornerShape(26.dp)).background(T.card).padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Pachanga de ${profile.name}", style = MaterialTheme.typography.titleLarge)
                        Text("Escanéenlo con la cámara o con Tumbao", color = T.muted, style = MaterialTheme.typography.bodySmall)
                        Spacer(Modifier.height(14.dp))
                        Box(Modifier.clip(RoundedCornerShape(20.dp)).background(Color.White).padding(12.dp)) { QrCode(link, Modifier.size(230.dp)) }
                        Spacer(Modifier.height(12.dp))
                        Text("Código ${server!!.pin}", style = MaterialTheme.typography.headlineSmall, letterSpacing = 4.sp)
                        Text(link.removePrefix("http://").substringBefore("/?"), color = T.muted, style = MaterialTheme.typography.bodySmall)
                        Spacer(Modifier.height(12.dp))
                        PillButton("Compartir enlace", Icons.Rounded.Share) {
                            ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain")
                                .putExtra(Intent.EXTRA_TEXT, "¡Entra a mi Pachanga en Tumbao y pon canciones! 🎉 $link (conéctate a mi Wi-Fi)"), "Compartir Pachanga"))
                        }
                    }
                }
                item { RemoteCard(server!!.listeningPort, server!!.pin) }
                item {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp).clip(RoundedCornerShape(18.dp)).background(T.card).padding(vertical = 4.dp)) {
                        Text("¿Dónde suena la Pachanga?", style = MaterialTheme.typography.labelLarge, color = T.muted, modifier = Modifier.padding(start = 18.dp, top = 8.dp, bottom = 4.dp))
                        AudioOutputPicker(PARTY)
                    }
                }
                item {
                    val sv = server!!
                    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp).clip(RoundedCornerShape(18.dp)).background(T.card).padding(vertical = 4.dp)) {
                        Text("Ajustes de la Pachanga", style = MaterialTheme.typography.labelLarge, color = T.muted, modifier = Modifier.padding(start = 18.dp, top = 8.dp))
                        PartyToggle("Pueden cambiar lo que suena", "Pausar, seguir, saltar y regresar", sv.guestsCanControl) { sv.guestsCanControl = it }
                        PartyToggle("Pueden reordenar la cola", "Mover y quitar canciones de otros", sv.guestsCanReorder) { sv.guestsCanReorder = it }
                        PartyToggle("Pueden cambiar el volumen", "Si no, sólo tú lo controlas", sv.guestsCanVolume) { sv.guestsCanVolume = it }
                    }
                }
                item { SectionHeader("En la Pachanga (${members.size + 1})") }
                item {
                    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        item { PersonChip(profile.name, profile.avatarPath?.let { File(it) }, "Anfitrión", highlight = true) }
                        items(members, key = { it.id }) { m -> PersonChip(m.name, m.avatar, if (m.app) "Tumbao" else "Navegador") { kick = m } }
                    }
                    if (members.isEmpty()) Text("Todavía no entra nadie. ¡Pásales el QR! 📲", color = T.muted, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
                }
                item { Spacer(Modifier.height(12.dp)) }
                item {
                    val by = ps.current?.let { addedBy[it.id] }
                    NowCard(ps.current, ps.positionMs, ps.durationMs, ps.isPlaying, by?.name, by?.avatar)
                }
                item { ReactionBar { e -> server?.hostReact(e) } }
                val upcoming = ps.queue.drop(ps.index + 1).take(15)
                if (upcoming.isNotEmpty()) {
                    item { SectionHeader("Lo que viene") }
                    itemsIndexed(upcoming, key = { i, s -> "$i${s.id}" }) { i, s ->
                        val by = addedBy[s.id]
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.weight(1f)) { SongRow(s, player, onClick = { player.skipTo(ps.index + 1 + i) }) }
                            if (by != null) Box(Modifier.padding(end = 16.dp)) { Face(by.name, by.avatar, 28.dp) }
                        }
                    }
                }
                item { GroupRecs(load = { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { server?.groupRecs().orEmpty() } }, refreshKey = members.size) { player.enqueue(it) } }
            }
        }
        FloatingReactions(flying) { k -> flying = flying.filterNot { it.key == k } }
    }
}

// ======================= INVITADO (con la app) =======================

@Composable
fun PachangaGuestScreen(initialUrl: String?, player: com.osbin.tumbao.playback.PlayerConnection) {
    val nav = LocalNav.current
    val ctx = LocalContext.current
    val repo = TumbaoApp.repo
    val profile by repo.profiles.current.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var client by remember { mutableStateOf<PachangaClient?>(null) }
    var room by remember { mutableStateOf<RoomState?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var joining by remember { mutableStateOf(false) }
    var manual by remember { mutableStateOf("") }
    var tab by remember { mutableIntStateOf(0) }
    var q by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<Song>>(emptyList()) }
    var added by remember { mutableStateOf(setOf<String>()) }
    var flying by remember { mutableStateOf(listOf<Flying>()) }
    var toast by remember { mutableStateOf<String?>(null) }

    fun join(link: String) {
        joining = true; error = null
        scope.launch {
            try {
                val c = withContext(Dispatchers.IO) {
                    PachangaClient(repo.http, link).also { c ->
                        val avatar = profile.avatarPath?.let { runCatching { File(it).readBytes() }.getOrNull() }
                        c.join(profile.name, avatar, Pachanga.tasteSeeds())
                    }
                }
                client = c
            } catch (e: Exception) { error = e.message ?: "No pude entrar" }
            joining = false
        }
    }
    val scan = rememberLauncherForActivityResult(ScanContract()) { r ->
        r.contents?.let { txt ->
            val code = Regex("[?&]p=([A-Za-z0-9]{6})").find(txt)?.groupValues?.get(1)
            if (code != null) nav.push(Route.PachangaRemote(code.uppercase())) else join(txt)
        }
    }
    fun startScan() = scan.launch(ScanOptions().setDesiredBarcodeFormats(ScanOptions.QR_CODE).setPrompt("Escanea el QR de la Pachanga")
        .setBeepEnabled(false).setOrientationLocked(false))

    LaunchedEffect(Unit) { if (initialUrl != null) join(initialUrl) }
    // Actualiza la sala cada 2 segundos
    LaunchedEffect(client) {
        val c = client ?: return@LaunchedEffect
        while (isActive) {
            runCatching { withContext(Dispatchers.IO) { c.state() } }
                .onSuccess { s ->
                    room = s; error = null
                    ListenAlong.update(s.now?.song, s.positionMs, s.playing, s.sampledAt)
                    s.reactions.filter { it.memberId != s.you.id }.forEach { r -> flying = flying + Flying(r.id + Random.nextLong(1_000_000), r.emoji, r.name, Random.nextFloat() * 0.75f + 0.05f) }
                }
                .onFailure { error = it.message }
            delay(if (ListenAlong.on.value) 1000 else 2000)
        }
    }
    LaunchedEffect(q) {
        if (q.isBlank()) { results = emptyList(); return@LaunchedEffect }
        delay(450); results = repo.search(q)
    }
    LaunchedEffect(toast) { if (toast != null) { delay(2400); toast = null } }
    DisposableEffect(Unit) { onDispose { client?.let { c -> kotlinx.coroutines.GlobalScope.launch(Dispatchers.IO) { c.leave() } } } }

    Box(Modifier.fillMaxSize().background(T.bg)) {
        LazyColumn(Modifier.fillMaxSize().statusBarsPadding(), contentPadding = PaddingValues(bottom = nav.bottomPadding)) {
            item {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    CircleIcon(Icons.AutoMirrored.Rounded.ArrowBack, "Atrás", size = 36.dp) { nav.pop() }
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(room?.room ?: "Unirme a una Pachanga", style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        room?.let { Text("${it.members.size} personas", color = T.muted, style = MaterialTheme.typography.bodySmall) }
                    }
                    if (client != null) CircleIcon(Icons.AutoMirrored.Rounded.Logout, "Salir", size = 36.dp) {
                        val c = client; client = null; room = null
                        ListenAlong.stop(); scope.launch(Dispatchers.IO) { c?.leave() }
                    }
                }
            }
            val r = room
            if (client == null || r == null) {
                item {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        TumbiFace(Modifier.size(130.dp), happy = true, earWiggle = 10f)
                        Text("Entra como ${profile.name}", style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
                        Text("Escanea el QR que aparece en el teléfono de quien pone la música. Tienen que estar en la misma Wi-Fi.",
                            color = T.muted, textAlign = TextAlign.Center, modifier = Modifier.padding(vertical = 8.dp))
                        Spacer(Modifier.height(8.dp))
                        val nearby by com.osbin.tumbao.pachanga.PachangaDiscovery.nearby.collectAsStateWithLifecycle()
                        nearby.forEach { n ->
                            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp).clip(RoundedCornerShape(18.dp)).background(PARTY.copy(alpha = 0.15f))
                                .clickable { join(n.link) }.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Rounded.Wifi, null, tint = PARTY)
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text("Pachanga de ${n.host}", style = MaterialTheme.typography.titleMedium)
                                    Text("En tu misma red · toca para entrar", style = MaterialTheme.typography.bodySmall, color = T.muted)
                                }
                                Icon(Icons.AutoMirrored.Rounded.Login, null, tint = PARTY)
                            }
                        }
                        if (nearby.isNotEmpty()) Spacer(Modifier.height(10.dp))
                        if (joining) CircularProgressIndicator(color = PARTY)
                        else PillButton("Escanear QR", Icons.Rounded.QrCodeScanner, bg = PARTY, fg = White) { startScan() }
                        error?.let { Text(it, color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 12.dp)) }
                        Spacer(Modifier.height(24.dp))
                        Text("¿No puedes escanear? Escribe la dirección que sale debajo del QR:", color = T.muted, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
                        Spacer(Modifier.height(8.dp))
                        SearchField(manual, { manual = it }, "192.168.1.5:8788/?c=1234", onSearch = { if (manual.isNotBlank()) join(manual) })
                        Spacer(Modifier.height(24.dp))
                        Text("¿Estás en otro internet? Escribe el código de 6 letras que te pasó el anfitrión:", color = T.muted,
                            style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
                        Spacer(Modifier.height(8.dp))
                        var remoteCode by remember { mutableStateOf("") }
                        SearchField(remoteCode, { remoteCode = it.uppercase().filter { c -> c.isLetterOrDigit() }.take(6) }, "Ej. K7P2QX", onSearch = {
                            if (remoteCode.length == 6) nav.push(Route.PachangaRemote(remoteCode))
                        })
                        if (remoteCode.length == 6) {
                            Spacer(Modifier.height(10.dp))
                            PillButton("Entrar por internet", Icons.Rounded.Public, bg = PARTY, fg = White) { nav.push(Route.PachangaRemote(remoteCode)) }
                        }
                    }
                }
            } else {
                item {
                    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(r.members, key = { it.id }) { m ->
                            PersonChip(if (m.id == r.you.id) "${m.name} (tú)" else m.name, m.avatarUrl,
                                if (m.host) "Anfitrión" else if (m.app) "Tumbao" else "Navegador", highlight = m.host)
                        }
                    }
                }
                item { Spacer(Modifier.height(12.dp)) }
                item {
                    val elapsed = if (r.playing) System.currentTimeMillis() - r.receivedAt else 0
                    NowCard(r.now?.song, r.positionMs + elapsed, r.durationMs, r.playing, r.now?.addedBy?.name, r.now?.addedBy?.avatarUrl)
                }
                item {
                    val listening by ListenAlong.on.collectAsStateWithLifecycle()
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp).clip(RoundedCornerShape(18.dp))
                        .background(if (listening) PARTY else T.card)
                        .clickable { if (listening) ListenAlong.stop() else { ListenAlong.start(player); ListenAlong.update(r.now?.song, r.positionMs, r.playing, r.sampledAt) } }
                        .padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Headphones, null, tint = if (listening) White else PARTY)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(if (listening) "Escuchando aquí también" else "Escuchar en mi teléfono", style = MaterialTheme.typography.titleMedium, color = if (listening) White else T.text)
                            Text(if (listening) "Va al mismo tiempo que el anfitrión · toca para dejar de escuchar" else "Suena aquí y en el anfitrión a la vez, como la Jam",
                                style = MaterialTheme.typography.bodySmall, color = if (listening) White.copy(alpha = 0.85f) else T.muted)
                        }
                    }
                }
                if (r.canSkip) item {
                    fun act(a: String) = scope.launch(Dispatchers.IO) { runCatching { client?.control(a) }.onFailure { toast = it.message } }
                    Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { act("prev") }) { Icon(Icons.Rounded.SkipPrevious, "Anterior", Modifier.size(34.dp)) }
                        Spacer(Modifier.width(18.dp))
                        Box(Modifier.size(60.dp).clip(CircleShape).background(PARTY).clickable { act("toggle") }, Alignment.Center) {
                            Icon(if (r.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, "Reproducir", Modifier.size(34.dp), tint = White)
                        }
                        Spacer(Modifier.width(18.dp))
                        IconButton(onClick = { act("next") }) { Icon(Icons.Rounded.SkipNext, "Siguiente", Modifier.size(34.dp)) }
                    }
                }
                if (r.canVolume) item {
                    var v by remember(r.volume) { mutableFloatStateOf(r.volume) }
                    Row(Modifier.padding(horizontal = 24.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.AutoMirrored.Rounded.VolumeDown, null, tint = T.muted)
                        Slider(v, { v = it }, onValueChangeFinished = { scope.launch(Dispatchers.IO) { runCatching { client?.setVolume(v) } } },
                            modifier = Modifier.weight(1f), colors = SliderDefaults.colors(thumbColor = PARTY, activeTrackColor = PARTY))
                        Icon(Icons.AutoMirrored.Rounded.VolumeUp, null, tint = T.muted)
                    }
                }
                item {
                    ReactionBar { e ->
                        flying = flying + Flying(Random.nextLong(), e, "Tú", Random.nextFloat() * 0.75f + 0.05f)
                        scope.launch(Dispatchers.IO) { runCatching { client?.react(e) } }
                    }
                }
                item {
                    Row(Modifier.padding(horizontal = 16.dp).clip(CircleShape).background(T.card).padding(4.dp)) {
                        listOf("Cola", "Para el grupo", "Buscar").forEachIndexed { i, t ->
                            Text(t, style = MaterialTheme.typography.labelLarge, color = if (tab == i) T.text else T.muted, textAlign = TextAlign.Center,
                                modifier = Modifier.weight(1f).clip(CircleShape).background(if (tab == i) T.card2 else Color.Transparent).clickable { tab = i }.padding(vertical = 10.dp))
                        }
                    }
                }
                if (tab == 0) {
                    if (r.queue.isEmpty()) item { EmptyHint("La cola está vacía. Ve a «Buscar» y pon algo 🔥") }
                    itemsIndexed(r.queue, key = { i, g -> "$i${g.song.id}" }) { i, g ->
                        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("${i + 1}", color = T.muted, modifier = Modifier.width(26.dp))
                            Artwork(g.song.artwork, Modifier.size(48.dp))
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(g.song.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(g.song.artist + (formatDuration(g.song.durationSec).takeIf { it.isNotEmpty() }?.let { " · $it" } ?: ""),
                                    style = MaterialTheme.typography.bodySmall, color = T.muted, maxLines = 1)
                            }
                            g.addedBy?.let { Face(it.name, it.avatarUrl, 28.dp) }
                            val mine = g.addedBy?.id == r.you.id
                            if (r.canReorder || mine) {
                                var menuOpen by remember { mutableStateOf(false) }
                                Box {
                                    IconButton(onClick = { menuOpen = true }) { Icon(Icons.Rounded.MoreVert, "Opciones", tint = T.muted) }
                                    DropdownMenu(menuOpen, { menuOpen = false }, containerColor = T.card) {
                                        fun go(block: PachangaClient.() -> Unit) { menuOpen = false; scope.launch(Dispatchers.IO) { runCatching { client?.block() }.onFailure { toast = it.message } } }
                                        if (r.canReorder && i > 0) DropdownMenuItem({ Text("Que suene siguiente") }, { go { move(i, 0) } }, leadingIcon = { Icon(Icons.Rounded.VerticalAlignTop, null) })
                                        if (r.canReorder && i > 0) DropdownMenuItem({ Text("Subir") }, { go { move(i, i - 1) } }, leadingIcon = { Icon(Icons.Rounded.ArrowUpward, null) })
                                        if (r.canReorder && i < r.queue.lastIndex) DropdownMenuItem({ Text("Bajar") }, { go { move(i, i + 1) } }, leadingIcon = { Icon(Icons.Rounded.ArrowDownward, null) })
                                        DropdownMenuItem({ Text("Quitar de la cola") }, { go { remove(g.song.id) } }, leadingIcon = { Icon(Icons.Rounded.RemoveCircleOutline, null) })
                                    }
                                }
                            }
                        }
                    }
                } else if (tab == 1) {
                    item {
                        GroupRecs(load = { withContext(Dispatchers.IO) { client!!.recs() } }, refreshKey = r.members.size) { song ->
                            scope.launch {
                                try { val pos = withContext(Dispatchers.IO) { client!!.add(song) }; toast = "Agregada · va en el puesto $pos" }
                                catch (e: Exception) { toast = e.message }
                            }
                        }
                    }
                } else {
                    item { SearchField(q, { q = it }, "Busca una canción o artista", Modifier.padding(vertical = 10.dp), autoFocus = true) }
                    items(results, key = { it.id }) { s ->
                        val done = s.id in added
                        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                            Artwork(s.artwork, Modifier.size(48.dp))
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(s.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(s.artist, style = MaterialTheme.typography.bodySmall, color = T.muted, maxLines = 1)
                            }
                            CircleIcon(if (done) Icons.Rounded.Check else Icons.Rounded.Add, "Agregar",
                                bg = if (done) Color(0xFF34C759) else T.card2, tint = if (done) White else T.text) {
                                if (done) return@CircleIcon
                                scope.launch {
                                    try {
                                        val pos = withContext(Dispatchers.IO) { client!!.add(s) }
                                        added = added + s.id
                                        toast = if (pos <= 1) "¡Va después de la que suena! 🎉" else "Agregada · va en el puesto $pos"
                                    } catch (e: Exception) { toast = e.message }
                                }
                            }
                        }
                    }
                }
            }
        }
        FloatingReactions(flying) { k -> flying = flying.filterNot { it.key == k } }
        toast?.let { t ->
            Text(t, color = Black, style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = nav.bottomPadding + 8.dp)
                    .clip(CircleShape).background(White).padding(horizontal = 18.dp, vertical = 12.dp))
        }
    }
}

@Composable
private fun PartyToggle(title: String, sub: String, initial: Boolean, onChange: (Boolean) -> Unit) {
    var on by remember { mutableStateOf(initial) }
    Row(Modifier.fillMaxWidth().clickable { on = !on; onChange(on) }.padding(horizontal = 18.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(sub, style = MaterialTheme.typography.bodySmall, color = T.muted)
        }
        Switch(on, { on = it; onChange(it) }, colors = SwitchDefaults.colors(checkedTrackColor = PARTY, checkedThumbColor = White))
    }
}

/** "Recomendaciones del grupo" (como la Jam): mezcla lo que le gusta a cada quien y dice a quién le late cada una. */
@Composable
private fun GroupRecs(load: suspend () -> List<Pair<Song, List<String>>>, refreshKey: Any?, onAdd: (Song) -> Unit) {
    var recs by remember { mutableStateOf<List<Pair<Song, List<String>>>?>(null) }
    var added by remember { mutableStateOf(setOf<String>()) }
    LaunchedEffect(refreshKey) { recs = runCatching { load() }.getOrNull().orEmpty() }
    Column {
        SectionHeader("Recomendaciones del grupo")
        val r = recs
        when {
            r == null -> Loading()
            r.isEmpty() -> Text("Cuando entren invitados con Tumbao, aquí salen canciones que les gustan a varios.", color = T.muted,
                style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 20.dp))
            else -> r.take(12).forEach { (song, who) ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Artwork(song.artwork, Modifier.size(46.dp), corner = 8.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(song.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(if (who.size > 1) "Les gusta a ${who.joinToString(" y ")}" else "Para ${who.firstOrNull() ?: "el grupo"} · ${song.artist}",
                            style = MaterialTheme.typography.bodySmall, color = if (who.size > 1) PARTY else T.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    val done = song.id in added
                    IconButton(onClick = { if (!done) { onAdd(song); added = added + song.id } }) {
                        Icon(if (done) Icons.Rounded.CheckCircle else Icons.Rounded.AddCircleOutline, "Agregar", tint = if (done) PARTY else T.muted)
                    }
                }
            }
        }
    }
}

/** Pachanga por internet: código de 6 letras para quienes no están en el mismo Wi-Fi. */
@Composable
private fun RemoteCard(port: Int, pin: String) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val status by com.osbin.tumbao.pachanga.RemoteHost.status.collectAsStateWithLifecycle()
    val code by com.osbin.tumbao.pachanga.RemoteHost.code.collectAsStateWithLifecycle()
    val err by com.osbin.tumbao.pachanga.RemoteHost.error.collectAsStateWithLifecycle()
    val on = status != com.osbin.tumbao.pachanga.RemoteHost.Status.Off
    val prefs = remember { ctx.getSharedPreferences("pachanga", android.content.Context.MODE_PRIVATE) }
    var base by remember { mutableStateOf(prefs.getString("web_base", com.osbin.tumbao.pachanga.RemoteHost.DEFAULT_WEB)!!) }
    var editBase by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp).clip(RoundedCornerShape(18.dp)).background(T.card).padding(vertical = 4.dp)) {
        PartyToggle("Por internet", "Para amigos en otro Wi-Fi o con sus datos", on) { v ->
            if (v) com.osbin.tumbao.pachanga.RemoteHost.start(ctx, port, pin) else com.osbin.tumbao.pachanga.RemoteHost.stop()
        }
        if (on) Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            when (status) {
                com.osbin.tumbao.pachanga.RemoteHost.Status.Starting -> Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(18.dp), color = PARTY, strokeWidth = 2.dp); Spacer(Modifier.width(10.dp))
                    Text("Conectando…", color = T.muted)
                }
                com.osbin.tumbao.pachanga.RemoteHost.Status.On -> {
                    Text(code.orEmpty(), style = MaterialTheme.typography.displaySmall, letterSpacing = 6.sp, color = PARTY)
                    Text("En Tumbao: Pachanga → Unirme → «Código de otro internet»", color = T.muted, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
                    val web = com.osbin.tumbao.pachanga.RemoteHost.webLink(ctx)
                    if (web != null) {
                        Spacer(Modifier.height(10.dp))
                        Box(Modifier.clip(RoundedCornerShape(16.dp)).background(Color.White).padding(10.dp)) { QrCode(web, Modifier.size(170.dp)) }
                        Text("Sin la app: abren este QR o el enlace en el navegador", color = T.muted, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
                    }
                    Spacer(Modifier.height(10.dp))
                    PillButton("Compartir código", Icons.Rounded.Share, bg = PARTY, fg = White) {
                        val msg = "¡Entra a mi Pachanga en Tumbao! 🎉 Código: ${code}" + (web?.let { "\nDesde el navegador: $it" } ?: "")
                        ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, msg), "Compartir Pachanga"))
                    }
                }
                else -> {}
            }
            err?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp)) }
            Spacer(Modifier.height(8.dp))
            Text(if (base.isBlank()) "Configurar página web para invitados sin la app" else "Página web: $base", color = PARTY,
                style = MaterialTheme.typography.labelLarge, modifier = Modifier.clickable { editBase = !editBase })
            if (editBase) {
                Text("Pega la dirección donde publicaste la carpeta docs/pachanga del repositorio (GitHub Pages). Ej: https://tuusuario.github.io/Tumbao/pachanga",
                    color = T.muted, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(vertical = 6.dp))
                SearchField(base, { base = it.trim() }, "https://…github.io/Tumbao/pachanga", onSearch = {
                    prefs.edit().putString("web_base", base).apply(); editBase = false
                })
                PillButton("Guardar") { prefs.edit().putString("web_base", base).apply(); editBase = false }
            }
        }
    }
}
