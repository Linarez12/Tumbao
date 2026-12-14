package com.osbin.tumbao.ui

import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.osbin.tumbao.R
import com.osbin.tumbao.TumbaoApp
import com.osbin.tumbao.data.Accent
import com.osbin.tumbao.data.ThemeMode

// Colores fijos (para encima de carátulas, que siempre son oscuras)
val White = Color(0xFFFFFFFF)
val Black = Color(0xFF000000)
val Heart = Color(0xFFFF4D6D)

/** Paleta activa de Tumbao (cambia con claro/oscuro, negro puro y color de acento). */
@Immutable
data class Palette(
    val isDark: Boolean,
    val bg: Color,
    val card: Color,
    val card2: Color,
    val text: Color,
    val muted: Color,
    val accent: Color,
    val onAccent: Color,
    val divider: Color,
    val navBar: Color,
)

val LocalPalette = staticCompositionLocalOf { darkPalette(true, Accent.Mono, null) }

/** Atajos: T.bg, T.text… dentro de cualquier @Composable. */
object T {
    val p: Palette @Composable @ReadOnlyComposable get() = LocalPalette.current
    val bg: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.bg
    val card: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.card
    val card2: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.card2
    val text: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.text
    val muted: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.muted
    val accent: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.accent
    val onAccent: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.onAccent
    val isDark: Boolean @Composable @ReadOnlyComposable get() = LocalPalette.current.isDark
}

private fun onColor(c: Color) = if (c.luminance() > 0.5f) Color.Black else Color.White

fun darkPalette(pureBlack: Boolean, accent: Accent, dynamicAccent: Color?): Palette {
    val text = Color(0xFFFFFFFF)
    val acc = dynamicAccent ?: if (accent == Accent.Mono) text else Color(accent.argb)
    return Palette(
        isDark = true,
        bg = if (pureBlack) Color(0xFF000000) else Color(0xFF121214),
        card = if (pureBlack) Color(0xFF161618) else Color(0xFF1E1E21),
        card2 = if (pureBlack) Color(0xFF242427) else Color(0xFF2C2C30),
        text = text, muted = Color(0xFF8E8E93),
        accent = acc, onAccent = onColor(acc),
        divider = Color(0xFF2C2C2E), navBar = if (pureBlack) Color(0xF01C1C1E) else Color(0xF0252528),
    )
}

fun lightPalette(accent: Accent, dynamicAccent: Color?): Palette {
    val text = Color(0xFF0B0B0C)
    val acc = dynamicAccent ?: if (accent == Accent.Mono) text else Color(accent.argb)
    return Palette(
        isDark = false,
        bg = Color(0xFFFFFFFF), card = Color(0xFFF2F2F5), card2 = Color(0xFFE4E4E9),
        text = text, muted = Color(0xFF6C6C72),
        accent = acc, onAccent = onColor(acc),
        divider = Color(0xFFE3E3E8), navBar = Color(0xF2F4F4F7),
    )
}

val Inter = FontFamily(
    Font(R.font.inter_regular, FontWeight.Normal),
    Font(R.font.inter_medium, FontWeight.Medium),
    Font(R.font.inter_semibold, FontWeight.SemiBold),
    Font(R.font.inter_bold, FontWeight.Bold),
    Font(R.font.inter_extrabold, FontWeight.ExtraBold),
)

private fun t(size: Int, weight: FontWeight, spacing: Double = -0.2) =
    TextStyle(fontFamily = Inter, fontSize = size.sp, fontWeight = weight, letterSpacing = spacing.sp)

private val typography = Typography(
    displaySmall = t(34, FontWeight.ExtraBold, -1.0),
    headlineLarge = t(30, FontWeight.ExtraBold, -0.9),
    headlineMedium = t(26, FontWeight.Bold, -0.7),
    headlineSmall = t(23, FontWeight.Bold, -0.6),
    titleLarge = t(20, FontWeight.Bold, -0.5),
    titleMedium = t(16, FontWeight.SemiBold, -0.3),
    titleSmall = t(14, FontWeight.SemiBold, -0.2),
    bodyLarge = t(16, FontWeight.Normal),
    bodyMedium = t(14, FontWeight.Normal),
    bodySmall = t(13, FontWeight.Normal, -0.1),
    labelLarge = t(14, FontWeight.SemiBold),
    labelMedium = t(12, FontWeight.Medium, 0.0),
    labelSmall = t(11, FontWeight.Medium, 0.0),
)

/** ¿Se está mostrando en oscuro? (según el ajuste o el sistema) */
@Composable
fun isDarkNow(): Boolean {
    val mode by TumbaoApp.repo.library.settings.theme.collectAsStateWithLifecycle()
    return when (mode) { ThemeMode.Dark -> true; ThemeMode.Light -> false; ThemeMode.System -> isSystemInDarkTheme() }
}

@Composable
fun TumbaoTheme(content: @Composable () -> Unit) {
    val s = TumbaoApp.repo.library.settings
    val dark = isDarkNow()
    val pure by s.pureBlack.collectAsStateWithLifecycle()
    val accent by s.accent.collectAsStateWithLifecycle()
    val dynamic by s.dynamicColor.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    val dynScheme = if (dynamic && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
        (if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)) else null

    // "Color de la canción": el acento de toda la app sale de la portada que suena (como Metrolist/Mochy)
    val songOn by s.songColor.collectAsStateWithLifecycle()
    val songColor by SongColor.color.collectAsStateWithLifecycle()
    val song = if (songOn) songColor?.let { animateColorAsState(it, tween(800), label = "song").value } else null
    val base = if (dark) darkPalette(pure, accent, song ?: dynScheme?.primary) else lightPalette(accent, song ?: dynScheme?.primary)
    val bg by animateColorAsState(base.bg, tween(300), label = "bg")
    val text by animateColorAsState(base.text, tween(300), label = "tx")
    val pal = base.copy(bg = bg, text = text)

    val m3 = (if (dark) darkColorScheme() else lightColorScheme()).copy(
        primary = pal.accent, onPrimary = pal.onAccent, secondary = pal.muted,
        background = pal.bg, onBackground = pal.text, surface = pal.bg, onSurface = pal.text,
        surfaceVariant = pal.card, onSurfaceVariant = pal.muted,
        surfaceContainerLowest = pal.bg, surfaceContainerLow = pal.card, surfaceContainer = pal.card,
        surfaceContainerHigh = pal.card2, surfaceContainerHighest = pal.card2,
        secondaryContainer = pal.card2, onSecondaryContainer = pal.text,
        outline = pal.divider, outlineVariant = pal.divider,
        error = Color(0xFFFF5A5A),
    )
    MaterialTheme(
        colorScheme = m3,
        typography = typography,
        shapes = Shapes(small = RoundedCornerShape(12.dp), medium = RoundedCornerShape(20.dp), large = RoundedCornerShape(28.dp)),
    ) {
        // Esto arregla las letras negras en modo oscuro: TODO texto hereda el color del tema.
        CompositionLocalProvider(LocalPalette provides pal, LocalContentColor provides pal.text, content = content)
    }
}


/** Color vivo de la portada que suena (para el acento de toda la app). */
object SongColor {
    val color = kotlinx.coroutines.flow.MutableStateFlow<Color?>(null)
    private var forUrl: String? = null

    suspend fun update(ctx: android.content.Context, url: String?) {
        if (url == null || url == forUrl) return
        forUrl = url
        val res = coil.Coil.imageLoader(ctx).execute(coil.request.ImageRequest.Builder(ctx).data(url).allowHardware(false).size(128).build())
        val bmp = (res.drawable as? android.graphics.drawable.BitmapDrawable)?.bitmap ?: return
        val p = androidx.palette.graphics.Palette.from(bmp).generate()
        val sw = p.vibrantSwatch ?: p.lightVibrantSwatch ?: p.mutedSwatch ?: p.dominantSwatch ?: return
        // que se lea bien sobre fondo oscuro y claro
        val hsv = FloatArray(3); android.graphics.Color.colorToHSV(sw.rgb, hsv)
        hsv[1] = hsv[1].coerceIn(0.45f, 0.9f); hsv[2] = hsv[2].coerceIn(0.65f, 0.95f)
        color.value = Color(android.graphics.Color.HSVToColor(hsv))
    }
}
