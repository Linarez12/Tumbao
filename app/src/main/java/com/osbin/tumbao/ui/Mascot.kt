package com.osbin.tumbao.ui

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.*
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.osbin.tumbao.TumbaoApp
import com.osbin.tumbao.data.Song
import com.osbin.tumbao.playback.PlayerConnection
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

// ---------- Dibujo de Tumbi (mismo diseño que el logo, en coordenadas 0..120) ----------

private val INK = Color(0xFF2B1B3D)
private val NOTE = Color(0xFFFF5C8A)
private val BODY = Color(0xFFFFF6F0)
private val SHADE = Color(0xFFF1DED4)
private val CHEEK = Color(0xD9FF7AA8)

private val bodyPath = PathParser().parsePathString("M60 40 C89 40 106 57 106 79 C106 99 87 108 60 108 C33 108 14 99 14 79 C14 57 31 40 60 40 Z").toPath()
private val shadePath = PathParser().parsePathString("M22 94 C34 103 86 103 98 94 C92 103 78 106.5 60 106.5 C42 106.5 28 103 22 94 Z").toPath()
private val flagPath = PathParser().parsePathString("M30 7 C22 9 15 15 15 25 C18.5 19.5 24 17.5 30 18 Z").toPath()
private val mouthPath = PathParser().parsePathString("M53.5 83 q3.25 4.2 6.5 0 q3.25 4.2 6.5 0").toPath()

/** Una corchea-oreja (la izquierda; la derecha es su espejo). */
private fun DrawScope.note(fill: Color, outline: Boolean) {
    val style = if (outline) Stroke(6f, join = StrokeJoin.Round) else androidx.compose.ui.graphics.drawscope.Fill
    rotate(-20f, Offset(38f, 35f)) { drawOval(fill, Offset(28f, 27.4f), Size(20f, 15.2f), style = style) }
    drawRoundRect(fill, Offset(27.6f, 7f), Size(4.6f, 29f), CornerRadius(2f), style = style)
    drawPath(flagPath, fill, style = style)
}

@Composable
fun TumbiFace(
    modifier: Modifier,
    earWiggle: Float = 0f,     // grados extra de las orejas
    squash: Float = 0f,        // >0 aplasta, <0 estira
    eyesOpen: Float = 1f,      // 0 = parpadeo
    happy: Boolean = false,    // ojitos ^ ^ cuando baila
    talking: Float = 0f,       // 0..1 boca abierta
    lookX: Float = 0f,         // -1..1 mirada
) {
    Canvas(modifier) {
        val k = size.minDimension / 120f
        scale(k, k, pivot = Offset.Zero) {
            withTransform({ scale(1f + squash * 0.12f, 1f - squash * 0.12f, pivot = Offset(60f, 108f)) }) {
                // orejas: contorno y relleno, izquierda y derecha (espejo)
                for (outline in listOf(true, false)) {
                    val c = if (outline) INK else NOTE
                    withTransform({ rotate(-10f - earWiggle, Offset(38f, 35f)) }) { note(c, outline) }
                    withTransform({ scale(-1f, 1f, pivot = Offset(60f, 0f)); rotate(-10f + earWiggle, Offset(38f, 35f)) }) { note(c, outline) }
                }
                drawPath(bodyPath, BODY)
                drawPath(bodyPath, INK, style = Stroke(3f))
                drawPath(shadePath, SHADE)
                val dx = lookX * 2.5f
                if (happy) {
                    for (cx in listOf(44f, 76f)) drawArc(INK, 200f, 140f, false, Offset(cx - 6f + dx, 70f), Size(12f, 10f),
                        style = Stroke(3f, cap = StrokeCap.Round))
                } else {
                    for (cx in listOf(44f, 76f)) {
                        val h = 13.6f * eyesOpen.coerceIn(0.08f, 1f)
                        drawOval(INK, Offset(cx - 5.2f + dx, 74f - h / 2), Size(10.4f, h))
                        if (eyesOpen > 0.5f) drawCircle(Color.White, 1.9f, Offset(cx + 2f + dx, 71.3f))
                    }
                }
                drawOval(CHEEK, Offset(24.5f, 80.5f), Size(15f, 9f))
                drawOval(CHEEK, Offset(80.5f, 80.5f), Size(15f, 9f))
                if (talking > 0.05f) {
                    val h = 3f + 7f * talking
                    drawOval(INK, Offset(55f, 82f), Size(10f, h))
                    drawOval(Color(0xFFFF7AA8), Offset(57f, 82f + h * 0.45f), Size(6f, h * 0.5f))
                } else drawPath(mouthPath, INK, style = Stroke(2.6f, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
        }
    }
}

// ---------- Tumbi paseando por la app ----------

private data class Bubble(val text: String, val song: Song? = null)

private val TIPS = listOf(
    "¡Hola! Soy Tumbi 🎵",
    "Arma una Pachanga y que tus amigos pongan canciones desde su celular 🎉",
    "Puedes importar tus playlists de Spotify en Biblioteca → Importar",
    "Desliza hacia abajo el reproductor para cerrarlo",
    "Toca una línea de la letra para saltar a esa parte",
    "En una playlist toca ⬇ para descargarla completa",
    "Si te aburro, me puedes apagar en Ajustes 😴",
)
private val DANCE_LINES = listOf("¡Qué rolón! 🔥", "¡Esta me encanta! 💃", "♪ ♫ ♪", "¡Súbele! 🔊")

@Composable
fun TumbiOverlay(player: PlayerConnection) {
    val nav = LocalNav.current
    val settings = TumbaoApp.repo.library.settings
    val enabled by settings.mascot.collectAsStateWithLifecycle()
    val recs by settings.mascotRecs.collectAsStateWithLifecycle()
    val state by player.state.collectAsStateWithLifecycle()
    var sleeping by rememberSaveable { mutableStateOf(false) }
    if (!enabled || sleeping || nav.playerOpen) return

    val ctx = LocalContext.current
    val density = LocalDensity.current
    val sizeDp = 58.dp
    val scope = rememberCoroutineScope()

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val sizePx = with(density) { sizeDp.toPx() }
        val maxX = constraints.maxWidth - sizePx
        val floorY = constraints.maxHeight - with(density) { nav.bottomPadding.toPx() } - sizePx + with(density) { 6.dp.toPx() }
        val x = remember { Animatable(-sizePx * 1.5f) }
        val hop = remember { Animatable(0f) }            // altura del salto (px, negativo = arriba)
        var facing by remember { mutableFloatStateOf(1f) }
        var bubble by remember { mutableStateOf<Bubble?>(null) }
        var eyes by remember { mutableFloatStateOf(1f) }
        var talking by remember { mutableFloatStateOf(0f) }
        val playing = state.isPlaying
        val playingNow by rememberUpdatedState(playing)
        val recsNow by rememberUpdatedState(recs)

        // baile cuando suena música
        val beat = rememberInfiniteTransition(label = "beat")
        val phase by beat.animateFloat(0f, 1f, infiniteRepeatable(tween(520, easing = LinearEasing)), label = "ph")
        val dance = if (playing && hop.value == 0f) sin(phase * 2 * PI).toFloat() else 0f

        suspend fun hopTo(target: Float) {
            facing = if (target >= x.value) 1f else -1f
            val dist = target - x.value
            val steps = (kotlin.math.abs(dist) / (sizePx * 0.8f)).roundToInt().coerceAtLeast(1)
            val start = x.value
            repeat(steps) { i ->
                val from = start + dist * i / steps
                val to = start + dist * (i + 1) / steps
                animate(0f, 1f, animationSpec = tween(300, easing = LinearEasing)) { t, _ ->
                    scope.launch { x.snapTo(from + (to - from) * t); hop.snapTo(-sin(t * PI).toFloat() * sizePx * 0.32f) }
                }
            }
            hop.snapTo(0f)
        }

        suspend fun say(b: Bubble, ms: Long = 7000) {
            bubble = b
            // mueve la boca un ratito, como si hablara
            repeat(6) { talking = if (it % 2 == 0) 1f else 0.2f; delay(110) }
            talking = 0f
            delay(ms)
            if (bubble == b) bubble = null
        }

        suspend fun suggestion(): Bubble {
            if (recsNow) {
                val s = runCatching { TumbaoApp.repo.recommender.suggestion() }.getOrNull()
                if (s != null) return Bubble(listOf("¿Y si escuchamos «${s.title}»?", "Te va a gustar «${s.title}» 🎶", "Mira esta: «${s.title}»").random(), s)
            }
            return Bubble(TIPS.random())
        }

        // parpadeo
        LaunchedEffect(Unit) {
            while (true) {
                delay(Random.nextLong(2500, 5500))
                animate(1f, 0f, animationSpec = tween(70)) { v, _ -> eyes = v }
                animate(0f, 1f, animationSpec = tween(90)) { v, _ -> eyes = v }
            }
        }

        // rutina: entra, pasea un rato, a veces recomienda, se va, vuelve más tarde
        LaunchedEffect(Unit) {
            delay(5000)
            var first = true
            while (true) {
                val fromLeft = Random.nextBoolean()
                x.snapTo(if (fromLeft) -sizePx * 1.5f else maxX + sizePx * 1.5f)
                hopTo(Random.nextFloat() * maxX * 0.8f + maxX * 0.1f)
                repeat(Random.nextInt(2, 4)) {
                    delay(Random.nextLong(5000, 11000))
                    when {
                        first -> { first = false; say(Bubble(TIPS.first())) }
                        playingNow && Random.nextFloat() < 0.25f -> say(Bubble(DANCE_LINES.random()), 3500)
                        Random.nextFloat() < 0.45f -> say(suggestion())
                        else -> hopTo(Random.nextFloat() * maxX)
                    }
                }
                delay(Random.nextLong(3000, 6000))
                hopTo(if (x.value < maxX / 2) -sizePx * 1.5f else maxX + sizePx * 1.5f)
                delay(Random.nextLong(70_000, 160_000))
            }
        }

        val danceY = dance * sizePx * 0.06f
        // Tumbi
        Box(
            Modifier.offset { IntOffset(x.value.roundToInt(), (floorY + hop.value + danceY).roundToInt()) }
                .size(sizeDp)
                .pointerInput(Unit) {
                    detectTapGestures(
                        onTap = { scope.launch { animate(0f, 1f, animationSpec = tween(380)) { t, _ -> scope.launch { hop.snapTo(-sin(t * PI).toFloat() * sizePx * 0.5f) } }; hop.snapTo(0f) }
                            scope.launch { say(suggestion()) } },
                        onLongPress = {
                            sleeping = true
                            Toast.makeText(ctx, "Tumbi se fue a dormir 💤 Lo puedes apagar en Ajustes.", Toast.LENGTH_SHORT).show()
                        },
                    )
                },
        ) {
            TumbiFace(
                Modifier.fillMaxSize(),
                earWiggle = if (playing) dance * 14f else 0f,
                squash = if (hop.value < 0f) -0.6f else dance * 0.5f,
                eyesOpen = eyes, happy = playing && dance > 0.6f, talking = talking, lookX = facing * 0.6f,
            )
        }

        // Globo de diálogo
        val b = bubble
        AnimatedVisibility(
            visible = b != null,
            enter = fadeIn() + scaleIn(initialScale = 0.8f), exit = fadeOut() + scaleOut(targetScale = 0.8f),
            modifier = Modifier.offset {
                val w = with(density) { 240.dp.toPx() }
                val bx = (x.value + sizePx / 2 - w / 2).coerceIn(with(density) { 8.dp.toPx() }, constraints.maxWidth - w - with(density) { 8.dp.toPx() })
                IntOffset(bx.roundToInt(), (floorY - with(density) { (if (b?.song != null) 78 else 62).dp.toPx() }).roundToInt())
            },
        ) {
            val shown = b ?: return@AnimatedVisibility
            Row(
                Modifier.width(240.dp).shadow(8.dp, RoundedCornerShape(18.dp)).clip(RoundedCornerShape(18.dp)).background(T.card2)
                    .clickable { shown.song?.let { player.playRadio(it) }; bubble = null }
                    .padding(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                shown.song?.let { Artwork(it.artwork, Modifier.size(44.dp)); Spacer(Modifier.width(10.dp)) }
                Column(Modifier.weight(1f)) {
                    Text(shown.text, style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    shown.song?.let { Text(it.artist, style = MaterialTheme.typography.labelSmall, color = T.muted, maxLines = 1) }
                }
                if (shown.song != null) Icon(Icons.Rounded.PlayArrow, "Escuchar", tint = T.accent)
            }
        }
    }
}
