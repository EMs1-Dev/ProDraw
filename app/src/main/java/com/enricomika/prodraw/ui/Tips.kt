package com.enricomika.prodraw.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.enricomika.prodraw.tr
import com.enricomika.prodraw.Editor
import com.enricomika.prodraw.brush.Brush
import com.enricomika.prodraw.brush.TipHit
import com.enricomika.prodraw.brush.tipHits
import com.enricomika.prodraw.engine.Textures
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Le punte o le grane fra cui scegliere: quelle pronte, un'immagine propria e, cercando, anche quelle degli altri pennelli. */
@Composable
internal fun TipPicker(ed: Editor, title: String, items: Map<String, String>, cur: String, on: (String) -> Unit, import: () -> Unit) {
    val grain = items === Textures.grains; var query by rememberSaveable(title) { mutableStateOf<String?>(null) }; val q = query
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { Box(Modifier.weight(1f)) { Label(title) }; PillButton(Icons.Search, if (grain) tr("Cerca una grana") else tr("Cerca una punta"), q != null, size = 38.dp) { query = if (q == null) "" else null } }
    if (q == null) return FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for ((k, v) in items) Chip(tr(v), cur == k) { on(k) }
        Chip(if (cur.startsWith("file:")) tr("Tua immagine") else tr("Da immagine"), cur.startsWith("file:"), Icons.Image, onClick = import) }
    val keys = androidx.compose.ui.platform.LocalFocusManager.current
    val find = remember { FocusRequester() }
    OutlinedTextField(q, { query = it }, Modifier.fillMaxWidth().focusRequester(find), placeholder = { Text(tr("Nome, o pennello che la usa")) }, singleLine = true, shape = CircleShape, leadingIcon = { Icon(Icons.Search, null, Modifier.size(20.dp)) })
    LaunchedEffect(Unit) { runCatching { find.requestFocus() } }
    // Chiusa la ricerca la tastiera non serve più: da sola a volte resta aperta.
    val board = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current; DisposableEffect(Unit) { onDispose { board?.hide() } }
    val hits = remember(q, ed.library) { tipHits(items, ed.library, q) { b -> if (grain) listOf(b.grain, b.sheen, b.burr) else listOf(b.shape) } }
    if (hits.isEmpty()) Text(tr("Nessun risultato"), Modifier.padding(horizontal = 6.dp), fontSize = 13.sp, color = skin.dim)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { for (h in hits.take(MOST)) key(h.key) { Tile(ed, h, grain, h.key == cur) { keys.clearFocus(); on(h.key) } } }
    if (hits.size > MOST) Text(tr("E altre %1: scrivi qualcosa di più preciso.", hits.size - MOST), Modifier.padding(horizontal = 6.dp), fontSize = 12.sp, color = skin.dim)
}
private const val MOST = 40

private val thumbs = mutableStateMapOf<String, ImageBitmap>()
/** L'immagine della punta [k], appena è pronta. */
@Composable
internal fun tipMask(ed: Editor, k: String): ImageBitmap? { LaunchedEffect(k) { ready(ed, k, false) }; return thumbs["s$k"] }
private suspend fun ready(ed: Editor, k: String, grain: Boolean) { val id = (if (grain) "g" else "s") + k; if (id !in thumbs) withContext(Dispatchers.Default) { runCatching { thumb(ed, k, grain) }.getOrNull() }?.let { if (thumbs.size > 200) thumbs.clear(); thumbs[id] = it } }
@Composable
private fun Tile(ed: Editor, h: TipHit, grain: Boolean, sel: Boolean, pick: () -> Unit) { val id = (if (grain) "g" else "s") + h.key; val s = skin; val r = RoundedCornerShape(18.dp)
    LaunchedEffect(id) { ready(ed, h.key, grain) }
    Column(Modifier.width(84.dp).clip(r).background(if (sel) s.accent.copy(alpha = .24f) else s.raised).border(if (sel) 2.dp else if (s.strong) 1.dp else 0.dp, if (sel) s.accent else if (s.strong) s.line else Color.Transparent, r).clickable(role = Role.Button, onClick = pick)
        .semantics(true) { chosen(sel); if (h.brushes.isNotEmpty()) contentDescription = tr("%1, usata da %2", h.name, h.brushes.take(3).joinToString()) }.padding(6.dp), Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally) {
        Box(Modifier.size(56.dp), Alignment.Center) { thumbs[id]?.let { Image(it, null, Modifier.fillMaxSize().clip(RoundedCornerShape(12.dp)), colorFilter = ColorFilter.tint(s.text)) } }
        Text(h.name, fontSize = 12.sp, maxLines = 2, minLines = 2, lineHeight = 14.sp, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center) } }

/** Bianca dove la punta lascia colore, trasparente dove no. */
private fun thumb(ed: Editor, k: String, grain: Boolean): ImageBitmap? { val n = 128
    val d = if (k.startsWith("file:")) Textures.fromFile(File(ed.getApplication<android.app.Application>().filesDir, k.removePrefix("file:")), n) ?: return null
        else if (k.isEmpty()) { if (grain) return null; ByteArray(n * n) { i -> val x = (i % n + .5f) / n * 2 - 1; val y = (i / n + .5f) / n * 2 - 1; ((1f - kotlin.math.hypot(x, y)) * n / 2).coerceIn(0f, 1f).let { (it * 255).toInt().toByte() } } }
        else if (grain) Textures.grain(k, n * 2).let { g -> ByteArray(n * n) { i -> g[i / n * n * 2 + i % n] } } else Textures.shape(k, n)
    return Bitmap.createBitmap(IntArray(n * n) { (d[it].toInt() and 255 shl 24) or 0xFFFFFF }, n, n, Bitmap.Config.ARGB_8888).asImageBitmap() }
