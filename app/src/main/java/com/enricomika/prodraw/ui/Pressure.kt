package com.enricomika.prodraw.ui

import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.enricomika.prodraw.tr
import com.enricomika.prodraw.Editor
import kotlin.math.abs

/**
 * Riquadro con una curva da modellare: un tocco aggiunge un punto, trascinandolo fuori lo si toglie.
 * [freeEnds]: anche i due capi si spostano in orizzontale. [key] cambia quando si passa a un'altra curva.
 */
@Composable
fun CurveBox(pts: List<Pair<Float, Float>>, color: Color, modifier: Modifier = Modifier, key: Any? = Unit, freeEnds: Boolean = false, label: String = tr("Curva"), draw: DrawScope.() -> Unit = {}, on: (List<Pair<Float, Float>>) -> Unit) {
    val cur by rememberUpdatedState(pts); val cb by rememberUpdatedState(on); val line = skin.line; var hit by remember { mutableStateOf(-1) }; val pad = with(androidx.compose.ui.platform.LocalDensity.current) { 11.dp.toPx() }
    // Il margine lascia intere le maniglie dei due capi, che stanno negli angoli.
    fun at(p: Offset, s: androidx.compose.ui.unit.IntSize) = Offset((p.x - pad) / (s.width - 2 * pad), 1 - (p.y - pad) / (s.height - 2 * pad))
    // A voce: il punto di mezzo si alza e si abbassa a passi; se non c'è, nasce.
    fun mid(d: Float) { val c = cur; val i = c.indices.filter { it in 1 until c.lastIndex }.minByOrNull { abs(c[it].first - .5f) }?.takeIf { abs(c[it].first - .5f) < .2f }
        cb(if (i != null) c.mapIndexed { q, o -> if (q == i) o.first to (o.second + d).coerceIn(0f, 1f) else o } else (c + (.5f to (com.enricomika.prodraw.engine.Curve.eval(c)[128] + d).coerceIn(0f, 1f))).sortedBy { it.first }) }
    Canvas(modifier.semantics { contentDescription = label; stateDescription = tr("a metà vale %1%", Math.round(com.enricomika.prodraw.engine.Curve.eval(pts)[128] * 100)); customActions = listOf(act(tr("Alza a metà")) { mid(.05f) }, act(tr("Abbassa a metà")) { mid(-.05f) }) }.clip(RoundedCornerShape(16.dp)).background(skin.raised).track(key, onStart = { p, s ->
        val (ax, ay) = at(p, s); val x = ax.coerceIn(0f, 1f); val y = ay.coerceIn(0f, 1f); val c = cur; val i = c.indices.minBy { abs(c[it].first - x) + abs(c[it].second - y) * .05f }
        if (abs(c[i].first - x) < .07f) hit = i else if (c.size < 11) { val n = (c + (x to y)).sortedBy { it.first }; hit = n.indexOfFirst { it.first == x }; cb(n) } else hit = -1 }) { p, s ->
        val c = cur; if (hit !in c.indices) return@track; val (ax, y) = at(p, s); val last = c.size - 1
        if ((y < -.25f || y > 1.25f) && hit in 1 until last) { val h = hit; hit = -1; cb(c.filterIndexed { q, _ -> q != h }) }
        else { val lo = if (hit == 0) 0f else c[hit - 1].first + .02f; val hi = if (hit == last) 1f else c[hit + 1].first - .02f
            val x = if (!freeEnds && hit == 0) 0f else if (!freeEnds && hit == last) 1f else ax.coerceIn(lo, maxOf(lo, hi)); cb(c.mapIndexed { q, o -> if (q == hit) x to y.coerceIn(0f, 1f) else o }) } }) {
        inset(pad) { for (i in 0..4) { drawLine(line, Offset(size.width * i / 4, 0f), Offset(size.width * i / 4, size.height)); drawLine(line, Offset(0f, size.height * i / 4), Offset(size.width, size.height * i / 4)) }
        draw(); for ((x, y) in pts) drawCircle(color, 6.dp.toPx(), Offset(x * size.width, (1 - y) * size.height)) } }
}

/** La linea di 256 valori in 0..1. */
fun DrawScope.curveLine(v: FloatArray, c: Color) { val path = Path(); v.forEachIndexed { i, y -> val o = Offset(i / 255f * size.width, (1 - y) * size.height); if (i == 0) path.moveTo(o.x, o.y) else path.lineTo(o.x, o.y) }; drawPath(path, c, style = Stroke(2.dp.toPx())) }

/** Sensibilità della penna: un cursore per chi ha fretta, e la curva intera con un foglietto per provarla. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PressureEditor(ed: Editor) { val p = ed.prefs; var open by rememberSaveable { mutableStateOf(false) }
    PillSlider(tr("Sensibilità alla pressione"), 2f - p.pressure, .2f, 1.8f, text = if (p.curve != null) tr("Su misura") else if (p.pressure in .97f..1.03f) tr("Normale") else if (p.pressure < 1) tr("Più leggera") else tr("Più decisa")) { ed.prefs = ed.prefs.copy(pressure = 2f - it, curve = null) }
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { Chip(tr("Curva di pressione"), open, Icons.Curve) { open = !open }; if (open && p.curve != null) Chip(tr("Ripristina"), icon = Icons.Reset) { ed.prefs = ed.prefs.copy(curve = null) } }
    if (!open) return; var now by remember { mutableStateOf<Float?>(null) }; val acc = skin.accent; val ink = skin.text
    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        CurveBox(p.handles, acc, Modifier.size(200.dp), freeEnds = true, label = tr("Curva di pressione"), draw = { curveLine(FloatArray(256) { p.press(it / 255f) }, acc); now?.let { v -> val o = Offset(v * size.width, (1 - p.press(v)) * size.height); drawLine(ink.copy(alpha = .5f), Offset(o.x, size.height), o, 1.5.dp.toPx()); drawCircle(ink, 5.dp.toPx(), o) } }) { ed.prefs = ed.prefs.copy(curve = it) }
        TryPad(Modifier.size(200.dp), { ed.prefs.press(it) }) { now = it } }
    Text(tr("In basso la forza sulla punta, in altezza quanto preme il tratto. Tocca la curva per aggiungere un punto, trascinalo fuori per toglierlo."), Modifier.padding(horizontal = 6.dp), fontSize = 12.sp, color = skin.dim)
}

/** Un foglietto che mostra lo spessore del tratto mentre si preme; a ogni tratto nuovo ne restano tre. */
@Composable
private fun TryPad(modifier: Modifier, press: (Float) -> Float, on: (Float?) -> Unit) { var lines by remember { mutableStateOf<List<List<Pair<Offset, Float>>>>(emptyList()) }; val f by rememberUpdatedState(press); val cb by rememberUpdatedState(on); val ink = skin.text
    Box(modifier.clip(RoundedCornerShape(16.dp)).background(skin.raised).semantics { contentDescription = tr("Prova la penna") }.pointerInput(Unit) { awaitEachGesture { val d = awaitFirstDown(); d.consume(); 
        fun add(o: Offset, q: Float) { val v = q.coerceIn(0f, 1f); cb(v); lines = lines.dropLast(1) + listOf(lines.last() + (o to v)) }
        lines = lines.takeLast(3) + listOf(emptyList()); add(d.position, d.pressure)
        while (true) { val c = awaitPointerEvent().changes.firstOrNull { it.id == d.id } ?: break; if (!c.pressed) break; add(c.position, c.pressure); c.consume() }; cb(null) } }, Alignment.Center) {
        if (lines.isEmpty()) Text(tr("Prova qui la penna"), fontSize = 13.sp, color = skin.dim)
        Canvas(Modifier.fillMaxSize()) { fun w(q: Float) = (1f + f(q) * 26f).dp.toPx()
            for (l in lines) { if (l.size == 1) drawCircle(ink, w(l[0].second) / 2, l[0].first); for (i in 1 until l.size) drawLine(ink, l[i - 1].first, l[i].first, w(l[i].second), StrokeCap.Round) } } }
}
