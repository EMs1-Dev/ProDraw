package com.enricomika.prodraw.ui

import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.enricomika.prodraw.tr
import com.enricomika.prodraw.Editor
import com.enricomika.prodraw.engine.Curve
import com.enricomika.prodraw.engine.hsvToRgb
import com.enricomika.prodraw.engine.rgbToHsv
import com.enricomika.prodraw.io.Gradient
import kotlin.math.abs

/**
 * La mappa sfumatura: a sinistra il colore delle ombre, a destra quello delle luci.
 * Un tocco sulla striscia aggiunge un colore, trascinare lo sposta, portarlo fuori lo toglie; quello scelto si cambia con i cursori.
 */
@Composable
fun GradientEditor(ed: Editor) { val stops = ed.gradient; val cur by rememberUpdatedState(stops); val paint = LocalPaint.current; fun show(c: Int) = paint(ed.fromShared(c))
    var sel by remember { mutableStateOf(-1) }; val accent = skin.accent
    // Più campioni di quanti siano i colori: la striscia mostra proprio ciò che finirà nel disegno.
    fun brush(s: List<Pair<Float, Int>>) = Brush.horizontalGradient((0..32).map { show(Curve.colorAt(s, it / 32f)) })
    Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) { val mine = ed.myGradients
        for (g in mine + Editor.gradients) Column(horizontalAlignment = Alignment.CenterHorizontally) { val on = g.stops == stops; val own = g in mine
            Canvas(Modifier.size(72.dp, 36.dp).clip(RoundedCornerShape(18.dp)).border(if (on) 2.5.dp else 1.dp, if (on) accent else skin.line, RoundedCornerShape(18.dp)).combinedClickable(onLongClickLabel = if (own) tr("Elimina la sfumatura") else null, onLongClick = if (own) ({ ed.dropGradient(g) }) else null) { sel = -1; ed.chooseGradient(g.stops) }.semantics { contentDescription = tr("Sfumatura %1", com.enricomika.prodraw.brush.shown(g.name)); chosen(on) }) { drawRect(brush(g.stops)) }
            Text(com.enricomika.prodraw.brush.shown(g.name), Modifier.clearAndSetSemantics { }, fontSize = 11.sp, color = skin.dim) } }
    var hit by remember { mutableStateOf(-1) }
    Canvas(Modifier.fillMaxWidth().height(44.dp).semantics { contentDescription = tr("Colori della sfumatura"); stateDescription = stops.joinToString(", ") { com.enricomika.prodraw.io.Tints.name(it.second) }
        customActions = stops.mapIndexed { i, (x, c) -> act(tr("Modifica %1, al %2%", com.enricomika.prodraw.io.Tints.name(c), Math.round(x * 100))) { sel = i } } + listOfNotNull(act(tr("Aggiungi un colore a metà")) { ed.chooseGradient(cur + (.5f to Curve.colorAt(cur, .5f))); sel = cur.size }.takeIf { stops.size < 10 }) }.track(onStart = { p, s -> val pad = s.height / 2f; val x = ((p.x - pad) / (s.width - s.height)).coerceIn(0f, 1f); val c = cur; val i = c.indices.minBy { abs(c[it].first - x) }
        hit = if (abs(c[i].first - x) * (s.width - s.height) < pad) i else if (c.size < 10) { ed.chooseGradient(c + (x to Curve.colorAt(c, x))); c.size } else -1; sel = hit }) { p, s ->
        val c = cur; if (hit !in c.indices) return@track
        if ((p.y < -s.height || p.y > s.height * 2) && c.size > 2) { val h = hit; hit = -1; sel = -1; ed.chooseGradient(c.filterIndexed { k, _ -> k != h }) }
        else { val x = ((p.x - s.height / 2f) / (s.width - s.height)).coerceIn(0f, 1f); if (x != c[hit].first) ed.chooseGradient(c.mapIndexed { k, v -> if (k == hit) x to v.second else v }) } }) {
        val h = 24.dp.toPx(); val pad = size.height / 2; drawRoundRect(brush(stops), Offset(0f, pad - h / 2), Size(size.width, h), CornerRadius(h)); val w = size.width - size.height
        stops.forEachIndexed { i, (x, c) -> val o = Offset(pad + x * w, pad); if (i == sel) drawCircle(accent, 19.dp.toPx(), o); knob(o, show(c)) } }
    Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp)) { fun set(c: Int) = ed.chooseGradient(cur.mapIndexed { k, v -> if (k == sel) v.first to c else v })
        if (sel in stops.indices) { Chip(tr("Usa il colore attuale"), icon = Icons.Drop) { set(ed.toShared(ed.color)) }; if (stops.size > 2) Chip(tr("Togli"), icon = Icons.Minus) { val h = sel; sel = -1; ed.chooseGradient(cur.filterIndexed { k, _ -> k != h }) } }
        Chip(tr("Inverti"), icon = Icons.FlipH) { ed.chooseGradient(cur.map { 1 - it.first to it.second }) }
        if (ed.myGradients.none { it.stops == stops } && Editor.gradients.none { it.stops == stops }) Chip(tr("Salva"), icon = Icons.Save) { ed.keepGradient() } }
    if (sel in stops.indices) { val c = stops[sel].second; var hsv by remember(sel) { mutableStateOf(rgbToHsv(c).toList()) }
        // Un grigio non ha una tinta: si tiene quella che c'era, così i cursori non saltano.
        if (hsvToRgb(hsv[0], hsv[1], hsv[2]) != c) hsv = rgbToHsv(c).let { n -> listOf(if (n[1] == 0f) hsv[0] else n[0], if (n[2] == 0f) hsv[1] else n[1], n[2]) }
        Bars(hsv) { h, s, v -> hsv = listOf(h, s, v); ed.chooseGradient(cur.mapIndexed { k, x -> if (k == sel) x.first to hsvToRgb(h, s, v) else x }) } }
    else Text(tr("Tocca la striscia per aggiungere un colore, trascinalo per spostarlo. Quelle salvate si tolgono tenendole premute."), Modifier.padding(horizontal = 10.dp), fontSize = 12.sp, color = skin.dim)
}
