package com.osbin.tumbao.ui

import android.Manifest
import android.content.Intent
import kotlinx.coroutines.launch
import androidx.lifecycle.lifecycleScope
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.osbin.tumbao.TumbaoApp
import com.osbin.tumbao.playback.PlayerConnection
import kotlinx.coroutines.flow.MutableStateFlow

class MainActivity : ComponentActivity() {
    private lateinit var player: PlayerConnection
    /** Texto compartido desde otra app (p. ej. "Compartir → Tumbao" en Spotify). */
    private val shared = MutableStateFlow<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        player = PlayerConnection(this)
        if (Build.VERSION.SDK_INT >= 33) {
            registerForActivityResult(ActivityResultContracts.RequestPermission()) {}.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        handleIntent(intent)
        setContent {
            TumbaoTheme {
                val dark = T.isDark
                LaunchedEffect(dark) {
                    val style = if (dark) SystemBarStyle.dark(Color.Transparent.toArgb())
                    else SystemBarStyle.light(Color.Transparent.toArgb(), Color.Transparent.toArgb())
                    enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
                }
                Root(player, shared)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(i: Intent?) {
        if (i?.action == android.provider.MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH) {
            // "Ok Google, pon … en Tumbao": busca y pone la primera; sin nada dicho, tus Me gusta
            val q = i.getStringExtra(android.app.SearchManager.QUERY).orEmpty()
            lifecycleScope.launch {
                val repo = com.osbin.tumbao.TumbaoApp.repo
                var waited = 0
                while (!player.isConnected && waited < 8000) { kotlinx.coroutines.delay(100); waited += 100 }
                val songs = if (q.isBlank()) repo.library.favorites.value.shuffled() else runCatching { repo.search(q).take(1) }.getOrDefault(emptyList())
                songs.firstOrNull()?.let { if (q.isBlank()) player.play(songs) else player.playRadio(it) }
            }
            return
        }
        val text = when (i?.action) {
            Intent.ACTION_SEND -> i.getStringExtra(Intent.EXTRA_TEXT)
            Intent.ACTION_VIEW -> i.dataString
            else -> null
        }
        if (!text.isNullOrBlank()) shared.value = text
    }

    override fun onDestroy() {
        player.release()
        super.onDestroy()
    }
}

@Composable
private fun Root(player: PlayerConnection, shared: MutableStateFlow<String?>) {
    val repo = TumbaoApp.repo
    val nav = remember { Nav(repo.library.settings.startTab.value) }
    val state by player.state.collectAsStateWithLifecycle()
    val profile by repo.profiles.current.collectAsStateWithLifecycle()
    val sharedText by shared.collectAsStateWithLifecycle()
    val hasSong = state.current != null

    val appCtx = androidx.compose.ui.platform.LocalContext.current
    // ¿Hay versión nueva en GitHub? (cada 6 h como mucho)
    LaunchedEffect(Unit) { kotlinx.coroutines.delay(2500); com.osbin.tumbao.data.Updater.check(appCtx, com.osbin.tumbao.TumbaoApp.repo.http) }
    UpdateDialog()
    val nowArt = player.state.collectAsStateWithLifecycle().value.current?.artwork
    LaunchedEffect(nowArt) { runCatching { SongColor.update(appCtx, nowArt) } }
    DisposableEffect(Unit) {
        com.osbin.tumbao.pachanga.PachangaDiscovery.startDiscovery(appCtx)
        onDispose { com.osbin.tumbao.pachanga.PachangaDiscovery.stopDiscovery() }
    }
    LaunchedEffect(sharedText) {
        sharedText?.let { nav.playerOpen = false; nav.push(Route.Import(it)); shared.value = null }
    }
    BackHandler(enabled = nav.playerOpen) { nav.playerOpen = false }
    BackHandler(enabled = !nav.playerOpen && nav.stack.isNotEmpty()) { nav.pop() }
    BackHandler(enabled = !nav.playerOpen && nav.stack.isEmpty() && nav.tab != Tab.Home) { nav.select(Tab.Home) }

    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    nav.bottomPadding = navBottom + 96.dp + (if (hasSong) 76.dp else 0.dp)

    CompositionLocalProvider(LocalNav provides nav) {
        Box(Modifier.fillMaxSize().background(T.bg)) {
            AnimatedContent(
                targetState = nav.top to nav.tab,
                transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(120)) },
                label = "screens",
            ) { (route, tab) ->
                when (route) {
                    is Route.Shelf -> CollectionScreen(route.c, player)
                    is Route.PlaylistPage -> PlaylistScreen(route.id, player)
                    is Route.Settings -> SettingsScreen()
                    is Route.Artist -> ArtistScreen(route.id, player)
                    is Route.Online -> OnlineCollectionScreen(route.id, player)
                    is Route.Recap -> RecapScreen(player)
                    is Route.Diagnostics -> DiagnosticsScreen()
                    is Route.Import -> ImportScreen(route.text, player)
                    is Route.Pachanga -> PachangaHostScreen(player)
                    is Route.PachangaGuest -> PachangaGuestScreen(route.url, player)
                    is Route.PachangaRemote -> PachangaRemoteScreen(route.code, player)
                    null -> when (tab) {
                        Tab.Home -> HomeScreen(player)
                        Tab.Search -> SearchScreen(player)
                        Tab.Library -> LibraryScreen(player)
                        Tab.Profile -> ProfileScreen(player)
                    }
                }
            }

            // Mini reproductor + barra flotante tipo píldora
            val bg = T.bg
            Column(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, bg.copy(alpha = 0.85f), bg)))
                    .navigationBarsPadding().padding(top = 18.dp, bottom = 10.dp),
            ) {
                if (hasSong) {
                    MiniPlayer(player) { nav.playerOpen = true }
                    Spacer(Modifier.height(10.dp))
                }
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 14.dp).height(70.dp)
                        .clip(RoundedCornerShape(35.dp)).background(T.p.navBar).padding(horizontal = 8.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically,
                ) {
                    Tab.entries.forEach { t ->
                        val sel = nav.tab == t && nav.stack.isEmpty()
                        Box(
                            Modifier.width(76.dp).height(54.dp).clip(CircleShape)
                                .background(if (sel) T.card2 else Color.Transparent)
                                .clickableNoRipple { nav.select(t) },
                            contentAlignment = Alignment.Center,
                        ) {
                            val tint = if (sel) T.text else T.text.copy(alpha = 0.7f)
                            when (t) {
                                Tab.Home -> Icon(if (sel) Icons.Rounded.Home else Icons.Outlined.Home, "Inicio", Modifier.size(27.dp), tint = tint)
                                Tab.Search -> Icon(Icons.Rounded.Search, "Buscar", Modifier.size(27.dp), tint = tint)
                                Tab.Library -> Icon(if (sel) Icons.Rounded.LibraryMusic else Icons.Outlined.LibraryMusic, "Biblioteca", Modifier.size(27.dp), tint = tint)
                                Tab.Profile -> Avatar(profile, 30.dp, ring = sel)
                            }
                        }
                    }
                }
            }

            // Tumbi, la mascota (se apaga en Ajustes)
            TumbiOverlay(player)

            AnimatedVisibility(
                visible = nav.playerOpen && hasSong,
                enter = slideInVertically(tween(320)) { it },
                exit = slideOutVertically(tween(260)) { it },
            ) {
                PlayerScreen(player) { nav.playerOpen = false }
            }
        }
    }
}
