package com.enricomika.prodraw.ui

import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.compose.rememberLauncherForActivityResult
import android.graphics.Bitmap
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.composed
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.enricomika.prodraw.Editor
import com.enricomika.prodraw.engine.hsvToRgb
import com.enricomika.prodraw.engine.rgbToHsv
import com.enricomika.prodraw.io.Palette
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

private enum class CTab(val label: String) { DISC("Disco"), CLASSIC("Classico"), HARMONY("Armonia"), VALUES("Valori"), PALETTES("Tavolozze") }
private enum class Harmony(val label: String, val turns: List<Float>) { COMP("Complementare", listOf(.5f)), SPLIT("Divisa", listOf(.4167f, .5833f)), ANALOG("Analoghe", listOf(-.0833f, .0833f)), TRIAD("Triade", listOf(.3333f, .6667f)), TETRA("Tetrade", listOf(.25f, .5f, .75f)) }

/** Disco -> quadrato, perché anche i colori "d'angolo" (bianco, nero, pieno) siano raggiungibili nel cerchio. */
private fun discToSquare(x: Float, y: Float): Pair<Float, Float> {
    val r = 2 * sqrt(2f); fun s(v: Float) = sqrt(max(0f, v))
    return (.5f * s(2 + x * x - y * y + r * x) - .5f * s(2 + x * x - y * y - r * x)).coerceIn(-1f, 1f) to (.5f * s(2 - x * x + y * y + r * y) - .5f * s(2 - x * x + y * y - r * y)).coerceIn(-1f, 1f)
}

fun Modifier.track(key: Any? = Unit, onStart: (Offset, IntSize) -> Unit = { _, _ -> }, on: (Offset, IntSize) -> Unit) = pointerInput(key) {
    awaitEachGesture { val d = awaitFirstDown(); d.consume(); onStart(d.position, size); on(d.position, size)
        while (true) { val c = awaitPointerEvent().changes.firstOrNull { it.id == d.id } ?: break; if (!c.pressed) break; on(c.position, size); c.consume() } }
}

internal fun DrawScope.knob(at: Offset, c: Color, r: Float = 13.dp.toPx()) { drawCircle(Color.Black.copy(alpha = .35f), r + 1.5.dp.toPx(), at); drawCircle(Color.White, r, at); drawCircle(c, r - 3.dp.toPx(), at) }

@Composable
fun ColorPanel(ed: Editor, modifier: Modifier, share: (java.io.File, String) -> Unit, free: Boolean = false, handle: Modifier = Modifier, room: androidx.compose.ui.unit.Dp = 460.dp) {
    val paint = LocalPaint.current; var tab by rememberSaveable { mutableStateOf(CTab.DISC) }
    var hsv by remember { mutableStateOf(rgbToHsv(ed.tint).toList()) }
    if (hsvToRgb(hsv[0], hsv[1], hsv[2]) != ed.tint) hsv = rgbToHsv(ed.tint).let { n -> listOf(if (n[1] == 0f) hsv[0] else n[0], if (n[2] == 0f) hsv[1] else n[1], n[2]) }
    fun set(h: Float = hsv[0], s: Float = hsv[1], v: Float = hsv[2]) { hsv = listOf(h, s, v); ed.chooseTint(hsvToRgb(h, s, v)) }

    // Il pannello ancorato si stacca trascinandolo per il titolo, e resta dove lo si lascia.
    val dens = androidx.compose.ui.platform.LocalDensity.current; var pull by remember { mutableStateOf(Offset.Zero) }; val spot = remember { arrayOfNulls<androidx.compose.ui.layout.LayoutCoordinates>(1) }; val home = { spot[0]?.takeIf { it.isAttached }?.positionInParentBox() ?: Offset.Zero }
    val grip = if (free) handle else Modifier.pointerInput(Unit) { detectDragGestures(onDragCancel = { pull = Offset.Zero }, onDragEnd = { val p = pull; pull = Offset.Zero; val o = home() + p; if (p.getDistance() > 32.dp.toPx()) with(dens) { ed.freeColor(o.x.toDp().value to o.y.toDp().value) } }) { c, d -> c.consume(); pull += d } }.semantics { contentDescription = "Trascina per staccare il pannello dei colori" }
    PanelCard((if (free) modifier else modifier).onGloballyPositioned { val r = it.boundsInRoot(); ed.colorArea = floatArrayOf(r.left, r.top, r.right, r.bottom) }.let { m -> if (free) m else m.onGloballyPositioned { spot[0] = it }.graphicsLayer { translationX = pull.x; translationY = pull.y } }, "Colore", handle = grip, trailing = {
        if (!ed.onSecond) Row(Modifier.clip(CircleShape).border(1.dp, skin.line, CircleShape)) {
            Box(Modifier.swatch(ed, ed.tint).size(44.dp, 30.dp).background(paint(ed.tint)).semantics { contentDescription = "Colore attuale" })
            Box(Modifier.size(44.dp, 30.dp).background(paint(ed.previousColor)).clickable { ed.swapColor() }.semantics { contentDescription = "Colore precedente" }) }
        Box(Modifier.size(4.dp)); if (free) { PillButton(Icons.Pin, "Riattacca il pannello dei colori", true, size = 34.dp) { ed.dockColor() }; PillButton(Icons.Close, "Chiudi i colori", size = 34.dp) { ed.toggleColor() } } else PillButton(Icons.Pin, "Stacca il pannello dei colori", size = 34.dp) { val o = home(); with(dens) { ed.freeColor(ed.colorSpot ?: (o.x.toDp().value - 24 to o.y.toDp().value + 24)) } }
    }) {
        // Il secondario si sceglie con gli stessi comandi; chiudendo il pannello si torna al principale.
        androidx.compose.runtime.DisposableEffect(Unit) { onDispose { ed.onSecond = false } }
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) { TintChip("Principale", ed.color, !ed.onSecond, Modifier.weight(1f)) { ed.onSecond = false }; TintChip("Secondario", ed.second, ed.onSecond, Modifier.weight(1f)) { ed.onSecond = true }
            PillButton(Icons.Swap, "Scambia principale e secondario", size = 38.dp) { ed.swapTints() } }
        Chips(CTab.entries, tab, { it.label }) { tab = it }
        Column(Modifier.weight(1f, false).heightIn(max = minOf(460.dp, room)).verticalScroll(rememberScrollState()), Arrangement.spacedBy(10.dp), Alignment.CenterHorizontally) {
            when (tab) {
                CTab.DISC -> Disc(hsv, ::set)
                CTab.CLASSIC -> {
                    val cur = paint(ed.tint)
                    Canvas(Modifier.fillMaxWidth().aspectRatio(1.35f).clip(RoundedCornerShape(18.dp)).track { p, s -> set(s = (p.x / s.width).coerceIn(0f, 1f), v = 1 - (p.y / s.height).coerceIn(0f, 1f)) }) {
                        drawRect(Brush.horizontalGradient(listOf(Color.White, paint(hsvToRgb(hsv[0], 1f, 1f))))); drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black)))
                        knob(Offset(hsv[1] * size.width, (1 - hsv[2]) * size.height), cur) }
                    Bars(hsv, ::set)
                }
                CTab.HARMONY -> HarmonyTab(ed, hsv, ::set)
                CTab.VALUES -> {
                    Bars(hsv, ::set)
                    val c = ed.tint
                    for ((n, sh) in listOf("R" to 16, "G" to 8, "B" to 0)) { val v = c shr sh and 255
                        Bar(n, v / 255f, "$v", (0..1).map { paint((c and (255 shl sh).inv()) or ((it * 255) shl sh)) }) { f -> ed.chooseTint((c and (255 shl sh).inv()) or ((f * 255 + .5f).toInt() shl sh)) } }
                    var hex by remember(c) { mutableStateOf("%06X".format(c and 0xFFFFFF)) }
                    OutlinedTextField(hex, { t -> hex = t.uppercase().filter { it in "0123456789ABCDEF" }.take(6); if (hex.length == 6) ed.chooseTint(hex.toInt(16)) }, Modifier.fillMaxWidth(), prefix = { Text("#") }, label = { Text("Esadecimale") }, singleLine = true, shape = CircleShape, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done))
                    ed.press?.let { p -> val k = remember(c, p) { p.percent(c) }; Text("In stampa: C ${k[0]}%  M ${k[1]}%  Y ${k[2]}%  K ${k[3]}%", Modifier.fillMaxWidth().padding(horizontal = 6.dp), fontSize = 13.sp, color = skin.dim) }
                }
                CTab.PALETTES -> Palettes(ed, share)
            }
        }
        // Le tavolozze possono avere centinaia di colori: se ne vedono due file e mezza, le altre scorrono.
        if (tab != CTab.PALETTES) ed.palette?.let { p -> val cur = ed.toShared(ed.tint); FlowRow(Modifier.fillMaxWidth().heightIn(max = 82.dp).verticalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            for (c in p.colors) { val s = ed.fromShared(c); Box(Modifier.swatch(ed, s).size(29.dp).clip(RoundedCornerShape(9.dp)).background(paint(s)).border(if (c == cur) 2.dp else 1.dp, if (c == cur) skin.accent else skin.line, RoundedCornerShape(9.dp)).clickable { ed.chooseTint(s) }.semantics { contentDescription = "Colore di “${p.name}”" }) } } }
        if (ed.history.isNotEmpty()) Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) { for (c in ed.history) Box(Modifier.swatch(ed, c, true).weight(1f).aspectRatio(1f).clip(CircleShape).background(paint(c)).border(1.dp, skin.line, CircleShape).clickable { ed.chooseTint(c) }); repeat(10 - ed.history.size) { Box(Modifier.weight(1f)) }; PillButton(Icons.Trash, "Svuota la cronologia dei colori", size = 32.dp, tint = skin.dim) { ed.clearHistory() } }
    }
}

/** Un campione che si può trascinare sulla tela per riempire. Dentro un elenco che scorre si parte di lato; [any]: da ogni parte. */
private fun Modifier.swatch(ed: Editor, now: Int, any: Boolean = false) = composed { var at by remember { mutableStateOf(Offset.Zero) }; val color by rememberUpdatedState(now)
    onGloballyPositioned { at = it.positionInRoot() }.pointerInput(any) { awaitEachGesture { val d = awaitFirstDown(false); var on = false; val c = color // riempiendo la cronologia cambia, ma in mano resta questo
        try { while (true) { val e = awaitPointerEvent(if (on) PointerEventPass.Main else PointerEventPass.Initial).changes.firstOrNull { it.id == d.id } ?: break; val m = e.position - d.position
            if (!on && m.getDistance() > viewConfiguration.touchSlop && e.pressed) { if (any || kotlin.math.abs(m.x) > kotlin.math.abs(m.y)) on = true else break }
            if (!e.pressed) { if (on) { e.consume(); ed.tintDrop() }; break }
            if (on) { val p = at + e.position; ed.tintMove(com.enricomika.prodraw.engine.V(p.x, p.y), c); e.consume() } } } finally { if (on) ed.tintCancel() } } } }

/** Posto nella pagina dell'editor, tolto il margine che la circonda. */
private fun androidx.compose.ui.layout.LayoutCoordinates.positionInParentBox(): Offset { var p: androidx.compose.ui.layout.LayoutCoordinates = this; while (true) { val q = p.parentLayoutCoordinates ?: break
    if (q.size.width > size.width * 1.5f) { p = q; break }; p = q }; return p.localPositionOf(this, Offset.Zero) }

/** I colori in una finestra che si sposta e resta aperta mentre si disegna. */
@Composable
fun ColorWindow(ed: Editor, w: Int, h: Int, share: (java.io.File, String) -> Unit) { if (!ed.prefs.colorFree || !ed.colorOpen) return
    val dens = androidx.compose.ui.platform.LocalDensity.current; val px = { v: Float -> with(dens) { v.dp.toPx() } }; val first = ed.colorSpot ?: (90f to 90f)
    var x by remember(ed.colorSpot) { mutableStateOf(px(first.first)) }; var y by remember(ed.colorSpot) { mutableStateOf(px(first.second)) }; var size by remember { mutableStateOf(IntSize.Zero) }
    // Dopo una rotazione dello schermo resta comunque a portata.
    fun atX() = x.coerceIn(0f, max(0f, w - size.width.toFloat()))
    fun atY() = y.coerceIn(0f, max(0f, h - size.height.toFloat()))
    val drag = Modifier.pointerInput(w, h) { detectDragGestures(onDragStart = { x = atX(); y = atY() }, onDragEnd = { with(dens) { ed.freeColor(atX().toDp().value to atY().toDp().value) } }) { c, d -> c.consume(); x += d.x; y += d.y } }.semantics { contentDescription = "Sposta la finestra dei colori" }
    ColorPanel(ed, Modifier.offset { androidx.compose.ui.unit.IntOffset(Math.round(atX()), Math.round(atY())) }.onSizeChanged { size = it }.width(min(340f, w / dens.density - 8).dp), share, true, drag, (h / dens.density - 220).coerceAtLeast(80f).dp) }

@Composable
private fun TintChip(text: String, c: Int, active: Boolean, modifier: Modifier, on: () -> Unit) = Row(modifier.height(38.dp).clip(CircleShape).background(if (active) skin.raised else Color.Transparent).border(1.dp, if (active) skin.accent else skin.line, CircleShape).clickable(onClick = on).semantics { selected = active }.padding(start = 6.dp, end = 10.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
    Box(Modifier.size(26.dp).clip(CircleShape).background(LocalPaint.current(c)).border(1.dp, skin.line, CircleShape)); Text(text, fontSize = 14.sp, maxLines = 1) }

@Composable
private fun Disc(hsv: List<Float>, set: (Float, Float, Float) -> Unit) {
    val paint = LocalPaint.current; val cur by rememberUpdatedState(hsv); val hue = (hsv[0] * 180).toInt()
    val inner = remember(hue, paint) { val n = 128; val px = IntArray(n * n) { i -> val x = (i % n + .5f) / n * 2 - 1; val y = (i / n + .5f) / n * 2 - 1; val (u, v) = discToSquare(x, y); paint(hsvToRgb(hue / 180f, (u + 1) / 2, (1 - v) / 2)).convert(androidx.compose.ui.graphics.colorspace.ColorSpaces.DisplayP3).let { c -> val b = { f: Float -> (f * 255 + .5f).toInt().coerceIn(0, 255) }; (255 shl 24) or (b(c.blue) shl 16) or (b(c.green) shl 8) or b(c.red) } }
        Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888, true, com.enricomika.prodraw.io.Export.P3).apply { copyPixelsFromBuffer(java.nio.IntBuffer.wrap(px)) }.asImageBitmap() }
    val ring = remember(paint) { Brush.sweepGradient((0..12).map { paint(hsvToRgb(it / 12f, 1f, 1f)) }) }
    var onRing by remember { mutableStateOf(false) }
    Canvas(Modifier.fillMaxWidth().aspectRatio(1f).padding(4.dp).track(onStart = { p, s -> onRing = hypot(p.x - s.width / 2f, p.y - s.height / 2f) > s.width * .40f }) { p, s ->
        val x = p.x - s.width / 2f; val y = p.y - s.height / 2f
        if (onRing) set(((atan2(y, x) / (2 * PI).toFloat()) + 1f) % 1f, cur[1], cur[2])
        else { val r = s.width * .36f; val k = min(1f, r / max(1f, hypot(x, y))); val (u, v) = discToSquare(x * k / r, y * k / r); set(cur[0], (u + 1) / 2, (1 - v) / 2) }
    }) {
        val w = size.width; val c = center; drawCircle(ring, w * .455f, style = Stroke(w * .08f))
        val r = w * .36f; val clip = androidx.compose.ui.graphics.Path().apply { addOval(androidx.compose.ui.geometry.Rect(c, r)) }
        drawContext.canvas.save(); drawContext.canvas.clipPath(clip)
        drawImage(inner, dstOffset = IntOffset((c.x - r).toInt(), (c.y - r).toInt()), dstSize = IntSize((2 * r).toInt() + 1, (2 * r).toInt() + 1), filterQuality = FilterQuality.Medium); drawContext.canvas.restore()
        val a = hsv[0] * 2 * PI.toFloat(); knob(c + Offset(cos(a), sin(a)) * (w * .455f), paint(hsvToRgb(hsv[0], 1f, 1f)))
        val u = hsv[1] * 2 - 1; val v = 1 - hsv[2] * 2; knob(c + Offset(u * sqrt(1 - v * v / 2), v * sqrt(1 - u * u / 2)) * r, paint(hsvToRgb(hsv[0], hsv[1], hsv[2])), 15.dp.toPx())
    }
}

@Composable
private fun Bar(n: String, v: Float, text: String, colors: List<Color>, on: (Float) -> Unit) = Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    val cb by rememberUpdatedState(on)
    Text(n, Modifier.size(16.dp, 20.dp), fontSize = 13.sp, color = skin.dim)
    Canvas(Modifier.weight(1f).height(34.dp).semantics { contentDescription = "$n $text" }.track { p, s -> cb(((p.x - s.height / 2f) / (s.width - s.height)).coerceIn(0f, 1f)) }) {
        val h = 18.dp.toPx(); drawRoundRect(Brush.horizontalGradient(colors), Offset(0f, (size.height - h) / 2), Size(size.width, h), androidx.compose.ui.geometry.CornerRadius(h))
        val i = (v * (colors.size - 1)); val k = i.toInt().coerceIn(0, colors.size - 2); knob(Offset(size.height / 2 + v * (size.width - size.height), size.height / 2), androidx.compose.ui.graphics.lerp(colors[k], colors[k + 1], i - k)) }
    Text(text, Modifier.size(34.dp, 20.dp), fontSize = 13.sp, color = skin.dim)
}

@Composable
internal fun Bars(hsv: List<Float>, set: (Float, Float, Float) -> Unit) { val paint = LocalPaint.current; val (h, s, v) = hsv
    Bar("T", h, "${(h * 360).toInt()}°", (0..12).map { paint(hsvToRgb(it / 12f, 1f, 1f)) }) { set(it, s, v) }
    Bar("S", s, "${(s * 100).toInt()}%", listOf(paint(hsvToRgb(h, 0f, v)), paint(hsvToRgb(h, 1f, v)))) { set(h, it, v) }
    Bar("L", v, "${(v * 100).toInt()}%", listOf(Color.Black, paint(hsvToRgb(h, s, 1f)))) { set(h, s, it) } }

@Composable
private fun HarmonyTab(ed: Editor, hsv: List<Float>, set: (Float, Float, Float) -> Unit) {
    val paint = LocalPaint.current; var kind by rememberSaveable { mutableStateOf(Harmony.COMP) }; val cur by rememberUpdatedState(hsv)
    val sweep = remember(paint) { Brush.sweepGradient((0..12).map { paint(hsvToRgb(it / 12f, 1f, 1f)) }) }
    Canvas(Modifier.fillMaxWidth(.86f).aspectRatio(1f).track { p, s -> val x = p.x - s.width / 2f; val y = p.y - s.height / 2f; set((atan2(y, x) / (2 * PI).toFloat() + 1f) % 1f, min(1f, hypot(x, y) / (s.width * .48f)), cur[2]) }) {
        val r = size.width * .48f; drawCircle(sweep, r); drawCircle(Brush.radialGradient(listOf(Color.White, Color.Transparent), radius = r), r); drawCircle(Color.Black.copy(alpha = 1 - hsv[2]), r)
        for (t in listOf(0f) + kind.turns) { val a = (hsv[0] + t) * 2 * PI.toFloat(); knob(center + Offset(cos(a), sin(a)) * (r * hsv[1]), paint(hsvToRgb(hsv[0] + t, hsv[1], hsv[2])), (if (t == 0f) 15 else 11).dp.toPx()) } }
    Bar("L", hsv[2], "${(hsv[2] * 100).toInt()}%", listOf(Color.Black, paint(hsvToRgb(hsv[0], hsv[1], 1f)))) { set(hsv[0], hsv[1], it) }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { for (t in listOf(0f) + kind.turns) { val c = hsvToRgb(hsv[0] + t, hsv[1], hsv[2]); Box(Modifier.swatch(ed, c).size(44.dp).clip(CircleShape).background(paint(c)).border(1.dp, skin.line, CircleShape).clickable { ed.chooseTint(c) }) } }
    Chips(Harmony.entries, kind, { it.label }) { kind = it }
}

@Composable
private fun Palettes(ed: Editor, share: (java.io.File, String) -> Unit) {
    val paint = LocalPaint.current; val cur = ed.toShared(ed.tint)
    val files = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { ed.importPalettes(it) }
    val photo = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { u -> if (u != null) ed.importPalettes(listOf(u)) }
    fun upd(i: Int, p: Palette?) = ed.updatePalettes(ed.palettes.toMutableList().apply { if (p == null) removeAt(i) else this[i] = p })
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Chip("Nuova", icon = Icons.Plus) { ed.updatePalettes(listOf(Palette("Nuova", listOf(cur))) + ed.palettes) }
        Chip("Da file", icon = Icons.Save) { files.launch(arrayOf("*/*")) }
        Chip("Da una foto", icon = Icons.Image) { photo.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
        Chip("Dalla fotocamera", icon = Icons.Camera) { ed.takePhoto(true) } }
    ed.palettes.forEachIndexed { i, p -> androidx.compose.runtime.key(i, ed.palettes.size) {
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(skin.raised).padding(10.dp), Arrangement.spacedBy(8.dp)) {
            var name by remember { mutableStateOf(p.name) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                androidx.compose.foundation.text.BasicTextField(name, { name = it; upd(i, p.copy(name = it)) }, Modifier.weight(1f).padding(start = 4.dp), textStyle = androidx.compose.ui.text.TextStyle(color = skin.text, fontSize = 15.sp), singleLine = true, cursorBrush = androidx.compose.ui.graphics.SolidColor(skin.accent))
                PillButton(Icons.Pin, if (p.main) "Non mostrarla nelle altre schede" else "Mostrala in tutte le schede", p.main, size = 34.dp) { ed.choosePalette(i) }
                PillButton(Icons.Plus, "Aggiungi il colore attuale", size = 34.dp) { if (cur !in p.colors) upd(i, p.copy(colors = p.colors + cur)) }
                PillButton(Icons.Share, "Condividi tavolozza", size = 34.dp) { ed.exportPalette(p, share) }
                PillButton(Icons.Trash, "Elimina tavolozza", size = 34.dp) { upd(i, null) } }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                for (c in p.colors) Box(Modifier.swatch(ed, ed.fromShared(c)).size(32.dp).clip(RoundedCornerShape(10.dp)).background(paint(ed.fromShared(c))).border(if (c == cur) 2.dp else 1.dp, if (c == cur) skin.accent else skin.line, RoundedCornerShape(10.dp)).combinedClickable(onLongClickLabel = "Togli dalla tavolozza", onLongClick = { upd(i, p.copy(colors = p.colors - c)) }) { ed.chooseTint(ed.fromShared(c)) }) }
        }
    } }
    Text("Con la puntina una tavolozza si vede anche nelle altre schede. Trascina un colore di lato, fino al disegno, per riempire: se ti fermi sulla tela, spostandoti di lato regoli la soglia. Tienilo premuto per toglierlo. Si aprono file .aco, .ase, .gpl, .act, .swatches, elenchi di codici esadecimali e immagini.", fontSize = 12.sp, color = skin.dim)
}
