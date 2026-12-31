package com.enricomika.prodraw.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.enricomika.prodraw.tr
import com.enricomika.prodraw.Editor
import com.enricomika.prodraw.io.Gray
import com.enricomika.prodraw.io.Seamless
import com.enricomika.prodraw.io.Weave
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val SMALL = 200

/** Rende ripetibile l'immagine [name] di una grana: sopra si vede la piastrella accostata a sé stessa, sotto si regola. */
@Composable
fun LoomDialog(ed: Editor, name: String, close: () -> Unit, done: (String) -> Unit) = Dialog(close, DialogProperties(usePlatformDefaultWidth = false)) {
    var o by remember { mutableStateOf(Weave()) }; var tile by remember { mutableStateOf<ImageBitmap?>(null) }; var busy by remember { mutableStateOf(false) }
    val src by produceState<Gray?>(null, name) { value = ed.fabric(name); if (value == null) close() }
    LaunchedEffect(src, o) { val g = src ?: return@LaunchedEffect; tile = withContext(Dispatchers.Default) { val t = Seamless.tile(g, SMALL, o); Bitmap.createBitmap(IntArray(t.size) { (255 shl 24) or ((t[it].toInt() and 255) * 0x10101) }, SMALL, SMALL, Bitmap.Config.ARGB_8888).asImageBitmap() } }
    PanelCard(Modifier.padding(16.dp).widthIn(max = 560.dp), tr("Texture ripetibile"), trailing = { PillButton(Icons.Close, tr("Lascia l'immagine com'è"), size = 38.dp, onClick = close)
        PillButton(Icons.Check, tr("Usa questa texture"), true, enabled = src != null && !busy, size = 38.dp) { val g = src; if (g != null && !busy) { busy = true; ed.weave(g, o) { done(it); close() } } } }) {
        Canvas(Modifier.fillMaxWidth().height(230.dp).clip(RoundedCornerShape(20.dp)).background(skin.raised).semantics { contentDescription = tr("Anteprima della texture ripetuta") }) { val b = tile ?: return@Canvas; val s = (size.height / 2f).roundToInt()
            for (y in 0..2) for (x in 0..(size.width / s).toInt() + 1) drawImage(b, dstOffset = IntOffset(x * s, y * s - s / 2), dstSize = IntSize(s, s)) }
        Column(Modifier.weight(1f, false).heightIn(max = 420.dp).verticalScroll(rememberScrollState()), Arrangement.spacedBy(7.dp)) {
            Text(tr("L'immagine si ripete su tutto il tratto: qui i bordi si fondono perché non si vedano le giunte. Il chiaro è dove il colore manca."), Modifier.padding(horizontal = 6.dp), fontSize = 12.sp, color = skin.dim)
            PillSlider(tr("Scala"), o.zoom, 1f, 4f, text = "${(o.zoom * 100).roundToInt()}%") { o = o.copy(zoom = it) }
            PillSlider(tr("Rotazione"), o.turn, -180f, 180f, text = "${o.turn.roundToInt()}°") { o = o.copy(turn = it) }
            if (!o.mirror) { PillSlider(tr("Sovrapposizione dei bordi"), o.overlap, 0f, 1f) { o = o.copy(overlap = it) }; PillSlider(tr("Fusione netta"), o.hard, 0f, 1f) { o = o.copy(hard = it) } }
            PillSlider(tr("Uniforma la luce"), o.even, 0f, 1f) { o = o.copy(even = it) }
            SwitchRow(tr("Specchia invece di fondere"), o.mirror, tr("Adatto ai motivi regolari")) { o = o.copy(mirror = it) }
            SwitchRow(tr("Contrasto pieno"), o.full, tr("Dal nero al bianco, anche se la foto è spenta")) { o = o.copy(full = it) }
            SwitchRow(tr("Inverti chiari e scuri"), o.negative) { o = o.copy(negative = it) } }
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp, Alignment.End)) { Chip(tr("Ricomincia"), icon = Icons.Reset, enabled = o != Weave()) { o = Weave() }; Chip(tr("Com'è")) { close() } } } }
