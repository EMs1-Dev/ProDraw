package com.enricomika.prodraw.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.produceState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.enricomika.prodraw.tr
import com.enricomika.prodraw.Editor
import com.enricomika.prodraw.io.Signature

/** Il foglio su cui firmare. */
@Composable
fun SignDialog(ed: Editor, close: () -> Unit, done: () -> Unit = {}) = Dialog(close, DialogProperties(usePlatformDefaultWidth = false)) { var strokes by remember { mutableStateOf<List<List<Float>>>(emptyList()) }
    PanelCard(Modifier.padding(16.dp).widthIn(max = 640.dp), tr("La tua firma"), trailing = { PillButton(Icons.Close, tr("Chiudi senza salvare"), size = 38.dp, onClick = close) }) {
        Box(Modifier.fillMaxWidth().aspectRatio(2.2f).clip(RoundedCornerShape(20.dp)).background(Color(0xFFFDFCF8)).semantics { contentDescription = tr("Foglio per la firma") }.pointerInput(Unit) { awaitEachGesture { val d = awaitFirstDown(); d.consume(); val pen = d.type == PointerType.Stylus
            fun add(p: Offset, f: Float) { val l = strokes.last(); if (l.size >= 3 && (Offset(l[l.size - 3], l[l.size - 2]) - p).getDistance() < 2f) return; strokes = strokes.dropLast(1) + listOf(l + listOf(p.x, p.y, if (pen) f else .6f)) }
            strokes = strokes + listOf(emptyList()); add(d.position, d.pressure)
            while (true) { val c = awaitPointerEvent().changes.firstOrNull { it.id == d.id } ?: break; if (!c.pressed) break; for (q in c.historical) add(q.position, c.pressure); add(c.position, c.pressure); c.consume() } } }, Alignment.Center) {
            if (strokes.isEmpty()) Text(tr("Firma qui"), color = Color(0xFFA8A8B0), fontSize = 16.sp)
            Canvas(Modifier.fillMaxSize()) { val y = size.height * .74f; drawLine(Color(0x22000000), Offset(size.width * .08f, y), Offset(size.width * .92f, y), 1.dp.toPx())
                for (s in strokes) for (i in 0 until s.size / 3) { val a = Offset(s[i * 3], s[i * 3 + 1]); val b = if (i > 0) Offset(s[i * 3 - 3], s[i * 3 - 2]) else a; drawLine(Color(0xFF1C1C21), b, a, 5.dp.toPx() * (.35f + s[i * 3 + 2]), StrokeCap.Round) } } }
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp, Alignment.End)) { Chip(tr("Ricomincia"), icon = Icons.Reset, enabled = strokes.isNotEmpty()) { strokes = emptyList() }
            Chip(tr("Salva"), true, Icons.Check, enabled = strokes.isNotEmpty()) { ed.sign(Signature(strokes.map { it.toFloatArray() })); close(); done() } } } }

/** La firma com'è, da toccare per rifarla. */
@Composable
fun SignRow(ed: Editor) { var pad by remember { mutableStateOf(false) }; val s = ed.signature; val ink = skin.text.toArgb()
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        if (s != null) Box(Modifier.weight(1f).height(56.dp).clip(RoundedCornerShape(16.dp)).background(skin.raised).padding(8.dp)) { Image(remember(s, ink) { s.draw(600, ink).asImageBitmap() }, tr("La tua firma"), Modifier.fillMaxSize(), contentScale = ContentScale.Fit, alignment = Alignment.CenterStart) }
        Chip(if (s == null) tr("Crea la tua firma") else tr("Rifai"), icon = Icons.Pencil) { pad = true }; if (s != null) PillButton(Icons.Trash, tr("Elimina la firma"), size = 38.dp, tint = skin.danger) { ed.sign(null) } }
    if (pad) SignDialog(ed, { pad = false }) }

@Composable
fun AuthorField(value: String, label: String, on: (String) -> Unit) = OutlinedTextField(value, { on(it.take(80)) }, Modifier.fillMaxWidth(), label = { Text(label) }, singleLine = true, shape = CircleShape)

/** Foto e nome di chi ha disegnato. Toccando la foto se ne sceglie una; [mine] mette quella delle preferenze. */
@Composable
fun AuthorCard(ed: Editor, face: Bitmap?, name: String, label: String, onName: (String) -> Unit, mine: Boolean = true, onFace: (String) -> Unit) {
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { u -> if (u != null) ed.importFace(u, onFace) }
    fun choose() = pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        Box(Modifier.size(60.dp).clip(CircleShape).background(skin.raised).clickable { choose() }.semantics { contentDescription = if (face == null) tr("Aggiungi una foto dell'autore") else tr("Cambia la foto dell'autore") }, Alignment.Center) {
            if (face != null) Image(remember(face) { face.asImageBitmap() }, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) else androidx.compose.material3.Icon(Icons.Image, null, Modifier.size(24.dp), tint = skin.dim) }
        Box(Modifier.weight(1f)) { AuthorField(name, label, onName) } }
    val own = mine && ed.myPhoto.isNotEmpty()
    if (face != null || own) Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp)) { if (own) Chip(tr("Usa la mia foto")) { onFace(ed.myPhoto) }; if (face != null) Chip(tr("Togli la foto"), icon = Icons.Close) { onFace("") } } }

/** Un'immagine salvata tra le punte, letta fuori dal filo principale. */
@Composable
fun faceOf(ed: Editor, n: String): Bitmap? { val b by produceState<Bitmap?>(null, n) { value = if (n.isEmpty()) null else withContext(Dispatchers.IO) { ed.image(n) } }; return b }
