package com.osbin.tumbao.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.osbin.tumbao.data.Lyrics
import com.osbin.tumbao.data.Song
import kotlinx.coroutines.launch

/** Elegir hasta 5 líneas y compartirlas como tarjeta (estilo Spotify). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LyricsShareSheet(song: Song, lyrics: Lyrics, artColor: Color, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val lines = remember(lyrics) {
        (lyrics.synced.takeIf { it.isNotEmpty() }?.map { it.text } ?: lyrics.plain?.lines().orEmpty()).filter { it.isNotBlank() }
    }
    val picked = remember { mutableStateListOf<Int>() }
    val palettes = listOf(artColor, Color(0xFFFF5C8A), Color(0xFF4D8DFF), Color(0xFF34C759), Color(0xFFFFC53D), Color(0xFF1C1C1E))
    var color by remember { mutableStateOf(artColor) }
    val layer = rememberGraphicsLayer()
    val scope = rememberCoroutineScope()
    val chosen = picked.sorted().map { lines[it] }

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = T.card, dragHandle = { BottomSheetDefaults.DragHandle(color = T.card2) },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxHeight(0.92f)) {
            Text("Compartir letra", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 22.dp))
            Text("Elige hasta 5 líneas", style = MaterialTheme.typography.bodySmall, color = T.muted, modifier = Modifier.padding(horizontal = 22.dp))
            // Vista previa = lo que se comparte
            Box(Modifier.fillMaxWidth().padding(16.dp), Alignment.Center) {
                Column(Modifier.widthIn(max = 340.dp).fillMaxWidth().clip(RoundedCornerShape(24.dp))
                    .drawWithContent { layer.record { this@drawWithContent.drawContent() }; drawLayer(layer) }
                    .background(Brush.verticalGradient(listOf(lerp(color, Color.White, 0.08f), lerp(color, Color.Black, 0.35f))))
                    .padding(20.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Artwork(song.artwork, Modifier.size(44.dp), corner = 8.dp)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(song.title, color = Color.White, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(song.artist, color = Color.White.copy(alpha = 0.8f), fontSize = 13.sp, maxLines = 1)
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                    Text(if (chosen.isEmpty()) "Toca las líneas de abajo…" else chosen.joinToString("\n"), color = Color.White,
                        fontFamily = Inter, fontWeight = FontWeight.ExtraBold, fontSize = 22.sp, lineHeight = 28.sp)
                    Spacer(Modifier.height(16.dp))
                    Text("TUMBAO", color = Color.White.copy(alpha = 0.7f), fontWeight = FontWeight.Black, fontSize = 11.sp, letterSpacing = 2.sp)
                }
            }
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                items(palettes) { c ->
                    Box(Modifier.size(34.dp).clip(CircleShape).background(c).clickable { color = c })
                }
            }
            LazyColumn(Modifier.weight(1f).padding(top = 8.dp)) {
                itemsIndexed(lines) { i, l ->
                    val on = i in picked
                    Text(l, style = MaterialTheme.typography.titleMedium, color = if (on) T.text else T.muted,
                        modifier = Modifier.fillMaxWidth().background(if (on) T.card2 else Color.Transparent)
                            .clickable { if (on) picked.remove(i) else if (picked.size < 5) picked.add(i) }
                            .padding(horizontal = 22.dp, vertical = 10.dp))
                }
            }
            Box(Modifier.fillMaxWidth().padding(16.dp), Alignment.Center) {
                PillButton("Compartir", Icons.Rounded.Share, bg = T.accent, fg = T.onAccent) {
                    if (chosen.isNotEmpty()) scope.launch {
                        shareImage(ctx, layer.toImageBitmap(), "tumbao-letra", "${song.title} — ${song.artist}\nhttps://music.youtube.com/watch?v=${song.id}")
                    }
                }
            }
        }
    }
}
