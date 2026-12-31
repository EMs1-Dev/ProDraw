package com.enricomika.prodraw.ui

import android.graphics.Bitmap
import android.view.MotionEvent
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.semantics.Role
import com.enricomika.prodraw.io.Tints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInteropFilter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.enricomika.prodraw.tr
import com.enricomika.prodraw.Editor
import com.enricomika.prodraw.brush.Brush
import com.enricomika.prodraw.engine.Pt
import com.enricomika.prodraw.engine.Scrawl
import com.enricomika.prodraw.engine.Tool
import kotlin.coroutines.resume
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.suspendCancellableCoroutine

/** Tutto ciò da cui dipende il foglio: se cambia qualcosa si ridisegna. */
private data class Sheet(val b: Brush, val lines: List<Scrawl>, val size: IntSize, val diameter: Float, val opacity: Float, val smudge: Boolean, val text: Int)

/** Il foglio di prova: i tratti già fatti si ridisegnano a ogni ritocco del pennello, senza toccare il disegno. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun BrushPad(ed: Editor, b: Brush) {
    val lines = ed.scrawls; val tall = ed.padTall; var size by remember { mutableStateOf(IntSize.Zero) }
    /** L'immagine, e se è già a colori o va tinta come i testi. */
    var shot by remember { mutableStateOf<Pair<Bitmap, Boolean>?>(null) }
    // Largo come sulla tela che si vede adesso, purché ci stia.
    val smudge = ed.tool == Tool.SMUDGE; val dia = (ed.diameter() * if (ed.solid) 1f else ed.view.scale).coerceIn(1f, (size.height * .8f).coerceAtLeast(1f))
    // Con dei tratti a colori il foglio è come la tela: così si vede come verranno. Chi non ha un colore suo resta leggibile.
    val doc = ed.engine.state.collectAsState().value.doc; val dyed = lines.any { it.ink != null }; val paper = if (dyed && doc != null && doc.backgroundVisible) LocalPaint.current(doc.background) else skin.raised; val text = if (paper.luminance() > .35f) 0xFF1C1C20.toInt() else 0xFFF4F4F6.toInt()
    val now by rememberUpdatedState(Sheet(b.scaled(dia / ed.brushWidth.coerceAtLeast(.1f)), lines, size, dia, b.alpha(ed.cfg.opacity), smudge, text))
    // Un'immagine alla volta: se intanto cambia ancora qualcosa si salta direttamente all'ultimo stato.
    LaunchedEffect(Unit) { snapshotFlow { now }.conflate().collect { s -> val shown = shows(s.b, s.smudge); val tinted = shown || s.lines.any { it.ink != null }
        shot = if (s.lines.isEmpty() || s.size.width == 0) null else suspendCancellableCoroutine { c -> ed.engine.sketch(s.b, s.size.width, s.size.height, if (shown) TRY else if (tinted) s.text else -1, TRY2, s.smudge, s.lines, s.diameter, s.opacity, ed.prefs.smooth) { if (c.isActive) c.resume(it to tinted) } } } }
    val ink = ed.padInk.let { i -> when (i) { AUTO -> null; NOW -> ed.toShared(ed.tint); OTHER -> ed.toShared(ed.second); else -> i } }; var inks by remember { mutableStateOf(false) }
    val pts = remember { ArrayList<Pt>() }; val held = remember { intArrayOf(-1) }; val h by animateDpAsState(if (tall) 240.dp else 92.dp, label = "foglio")
    fun put(pen: Boolean, done: Boolean) { ed.scrawls = ed.scrawls.dropLast(1) + Scrawl(pts.toList(), pen, done, ink, if (ink == null) null else ed.toShared(ed.second)) }
    Box(Modifier.fillMaxWidth().height(h).clip(RoundedCornerShape(20.dp)).background(paper).onSizeChanged { size = it }.semantics { contentDescription = tr("Foglio di prova") }.pointerInteropFilter { e ->
        val i = if (e.actionMasked == MotionEvent.ACTION_DOWN) 0 else e.findPointerIndex(held[0]); if (i < 0) return@pointerInteropFilter true; val pen = e.getToolType(i) == MotionEvent.TOOL_TYPE_STYLUS
        fun add(k: Int) { fun ax(a: Int) = if (k < 0) e.getAxisValue(a, i) else e.getHistoricalAxisValue(a, i, k)
            pts += Pt(if (k < 0) e.getX(i) else e.getHistoricalX(i, k), if (k < 0) e.getY(i) else e.getHistoricalY(i, k), if (pen) ed.prefs.press(ax(MotionEvent.AXIS_PRESSURE)) else .6f,
                if (pen) ax(MotionEvent.AXIS_TILT) else 0f, if (pen) ax(MotionEvent.AXIS_ORIENTATION) - (Math.PI / 2).toFloat() else 0f, if (k < 0) e.eventTime else e.getHistoricalEventTime(k)) }
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { held[0] = e.getPointerId(0); pts.clear(); add(-1); ed.scrawls = ed.scrawls.takeLast(MOST - 1) + Scrawl(emptyList(), pen, false); put(pen, false) }
            MotionEvent.ACTION_MOVE -> { for (k in 0 until e.historySize) add(k); add(-1); put(pen, false) }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> if (e.actionIndex == i) { held[0] = -1; put(pen, true) }
            MotionEvent.ACTION_CANCEL -> { held[0] = -1; ed.scrawls = ed.scrawls.dropLast(1) } }
        true }) {
        val s = shot; if (lines.isEmpty() || s == null) StrokePreview(ed, b, Modifier.fillMaxSize().padding(8.dp), smudge)
        else Image(s.first.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds, colorFilter = if (s.second) null else ColorFilter.tint(skin.text)) }
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(2.dp), Alignment.CenterVertically) { Text(tr("Prova il pennello qui sopra, o sulla tela: i ritocchi valgono subito."), Modifier.weight(1f).padding(horizontal = 6.dp), fontSize = 12.sp, color = skin.dim)
        PillButton(Icons.Drop, tr("Colori del foglio di prova"), inks || ink != null, size = 34.dp) { inks = !inks }
        if (lines.isNotEmpty()) PillButton(Icons.Clear, tr("Pulisci il foglio di prova"), size = 34.dp) { ed.scrawls = emptyList() }
        PillButton(Icons.Fit, if (tall) tr("Riduci il foglio di prova") else tr("Ingrandisci il foglio di prova"), tall, size = 34.dp) { ed.padTall = !tall } }
    // Ogni tratto tiene il colore con cui è nato: così si vede anche come due tinte si sovrappongono.
    if (inks) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) { Chip(tr("Automatico"), ed.padInk == AUTO) { ed.padInk = AUTO }; Chip(tr("Attuale"), ed.padInk == NOW) { ed.padInk = NOW }; Chip(tr("Secondario"), ed.padInk == OTHER) { ed.padInk = OTHER }
        for (c in ed.palette?.colors?.take(24)?.ifEmpty { null } ?: PLAIN) { val on = ed.padInk == c; Box(Modifier.size(34.dp).clip(CircleShape).border(if (on) 2.5.dp else 0.dp, if (on) skin.accent else Color.Transparent, CircleShape).padding(if (on) 5.dp else 1.dp).clip(CircleShape).background(LocalPaint.current(ed.fromShared(c))).border(1.dp, skin.line, CircleShape).clickable(role = Role.Button) { ed.padInk = c }.semantics { contentDescription = Tints.name(c); chosen(on) }) } }
}
/** Da dove viene il colore dei prossimi tratti di prova; ogni altro valore è il colore stesso, che è sempre negativo. */
private const val AUTO = 0; private const val NOW = 1; private const val OTHER = 2
/** I colori proposti a chi non ha una tavolozza in primo piano. */
private val PLAIN = listOf(0xFF1C1C20, 0xFFFFFFFF, 0xFFD1495B, 0xFFFF7A59, 0xFFF2C14E, 0xFF3F9E6E, 0xFF3FA7D6, 0xFF5B4FC9).map { it.toInt() }
/** Quanti tratti restano sul foglio: a ogni ritocco si rifanno tutti. */
private const val MOST = 12
