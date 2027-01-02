package com.enricomika.prodraw.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.border
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.enricomika.prodraw.Act
import com.enricomika.prodraw.Editor
import com.enricomika.prodraw.Mode
import com.enricomika.prodraw.Panel
import com.enricomika.prodraw.Part
import com.enricomika.prodraw.Piece
import com.enricomika.prodraw.Pills
import com.enricomika.prodraw.Spot
import com.enricomika.prodraw.brush.title
import com.enricomika.prodraw.engine.EngineState
import com.enricomika.prodraw.engine.Tool
import com.enricomika.prodraw.engine.V
import com.enricomika.prodraw.tr
import kotlin.math.max
import kotlin.math.min

val Piece.icon get() = when (part) { Part.GALLERY -> Icons.Gallery; Part.ACTIONS -> Icons.Actions; Part.ADJUST -> Icons.Adjust; Part.SELECT -> Icons.Select; Part.TRANSFORM -> Icons.Transform; Part.BRUSH, Part.OWN -> Icons.Brush; Part.SMUDGE -> Icons.Smudge; Part.ERASER -> Icons.Eraser
    Part.LAYERS -> Icons.Layers; Part.COLOR -> Icons.Drop; Part.SIZE -> Icons.Width; Part.PICK -> Icons.Dropper; Part.OPACITY -> Icons.Fade; Part.UNDO -> Icons.Undo; Part.REDO -> Icons.Redo; Part.QUICK -> Icons.Quick; Part.OTHER -> act.icon }

/** Il nome da leggere; nullo se è un pennello che non c'è più. */
fun Piece.name(ed: Editor): String? = when (part) { Part.OTHER -> act.label; Part.OWN -> ed.library.firstOrNull { it.id == brush }?.title; else -> part.label }

/** Quanto è alta una pillola in fila, con lo spazio che la separa da ciò che ha accanto. */
val PILL = 54.dp; private val GAP = 8.dp; val PILL_GAP = 62.dp

/** Il comando che apre un pannello, se ne ha uno suo. */
fun opener(p: Panel) = when (p) { Panel.ACTIONS -> Part.ACTIONS; Panel.ADJUST -> Part.ADJUST; Panel.LAYERS -> Part.LAYERS; Panel.COLOR -> Part.COLOR; Panel.BRUSHES, Panel.STUDIO -> Part.BRUSH; else -> null }
/** Dove si apre un pannello: dalla parte della pillola che lo chiama. Vero a destra (o in basso, sugli schermi stretti), nullo se la pillola non lo dice. */
fun Pills.sideOf(p: Panel, wide: Boolean): Boolean? { val x = opener(p) ?: return null
    val s = entries.firstOrNull { (_, l) -> l.any { it.part == x } }?.key ?: return null; return if (wide) s.right else if (s.side) null else s.bottom }

/**
 * Mette ogni pillola al suo posto: [content] ne dà una per ogni [Spot], con il posto come layoutId, e può aggiungere un pezzo senza posto che va nello spazio rimasto in mezzo.
 * Quelle di uno stesso bordo non si coprono: se non ci stanno si stringono, e allora scorrono. Quelle di lato si fermano prima di quelle in alto e in basso.
 */
@Composable
fun PillFrame(modifier: Modifier = Modifier, content: @Composable () -> Unit) = Layout(content, modifier.fillMaxSize()) { ms, c -> val w = c.maxWidth; val h = c.maxHeight; val gap = GAP.roundToPx()
    val by = ms.filter { it.layoutId is Spot }.associateBy { it.layoutId as Spot }; val place = HashMap<Spot, Pair<androidx.compose.ui.layout.Placeable, IntArray>>()
    for (edge in listOf(listOf(Spot.TOP_START, Spot.TOP, Spot.TOP_END), listOf(Spot.BOTTOM_START, Spot.BOTTOM, Spot.BOTTOM_END))) { val here = edge.filter { it in by }; if (here.isEmpty()) continue
        val room = share(here.map { by.getValue(it).maxIntrinsicWidth(h) }, w - gap * (here.size - 1)); val got = here.mapIndexed { i, s -> by.getValue(s).measure(Constraints(maxWidth = max(0, room[i]))) }
        fun width(s: Spot) = here.indexOf(s).let { if (it < 0) 0 else got[it].width + gap }
        here.forEachIndexed { i, s -> val p = got[i]; val x = when (s.right) { false -> 0; true -> w - p.width; null -> ((w - p.width) / 2).coerceIn(width(edge[0]), max(width(edge[0]), w - width(edge[2]) - p.width)) }; place[s] = p to intArrayOf(x, if (s.top) 0 else h - p.height) } }
    for (s in listOf(Spot.START, Spot.END)) { val m = by[s] ?: continue; val mw = m.maxIntrinsicWidth(h); val l = if (s == Spot.START) 0 else w - mw
        fun taken(top: Boolean) = place.filter { (k, v) -> k.top == top && !k.side && v.second[0] < l + mw + gap && v.second[0] + v.first.width > l - gap }.maxOfOrNull { it.value.first.height + gap } ?: 0
        val t = taken(true); val b = taken(false); val p = m.measure(Constraints(maxHeight = max(0, h - t - b))); place[s] = p to intArrayOf(if (s == Spot.START) 0 else w - p.width, ((h - p.height) / 2).coerceIn(t, max(t, h - b - p.height))) }
    fun depth(f: (Spot) -> Boolean, k: (androidx.compose.ui.layout.Placeable) -> Int) = place.filter { f(it.key) }.maxOfOrNull { k(it.value.first) + gap } ?: 0
    val l = depth({ it == Spot.START }) { it.width }; val r = depth({ it == Spot.END }) { it.width }; val t = depth({ it.top }) { it.height }; val b = depth({ it.bottom }) { it.height }
    val rest = ms.filter { it.layoutId !is Spot }.map { it.measure(Constraints(maxWidth = max(0, w - l - r), maxHeight = max(0, h - t - b))) }
    layout(w, h) { place.values.forEach { (p, at) -> p.place(at[0], at[1]) }; rest.forEach { it.place(l + (w - l - r - it.width) / 2, t + (h - t - b - it.height) / 2) } } }

/** Divide [room] fra chi vorrebbe [want]: chi chiede poco ha tutto, gli altri si dividono il resto in parti uguali. */
internal fun share(want: List<Int>, room: Int): List<Int> { if (want.sum() <= room) return want; val o = IntArray(want.size); var left = max(0, room); var n = want.size
    for (i in want.indices.sortedBy { want[it] }) { o[i] = min(want[i], left / n); left -= o[i]; n-- }; return o.toList() }

/** La pillola di un posto: in fila o in colonna, e se non ci sta tutta scorre; chi la riempie lo sa da tight. */
@Composable
fun SpotPill(s: Spot, modifier: Modifier = Modifier, content: @Composable (tight: Boolean) -> Unit) { val roll = rememberScrollState(); val tight = roll.maxValue in 1 until Int.MAX_VALUE
    if (s.side) Column(modifier.layoutId(s).pillSurface().systemGestureExclusion().verticalScroll(roll, tight).padding(5.dp), Arrangement.spacedBy(2.dp), Alignment.CenterHorizontally) { content(tight) }
    else Row(modifier.layoutId(s).pillSurface().horizontalScroll(roll, tight).padding(5.dp), Arrangement.spacedBy(2.dp), Alignment.CenterVertically) { content(tight) } }

/** Quale cursore si sta usando, e dove sta: accanto compare il pulsante per memorizzare la misura. */
class Gauge { var sizing by mutableStateOf(false); var note by mutableStateOf<Boolean?>(null); val at = mutableStateMapOf<Boolean, Rect>(); var spot by mutableStateOf(Spot.START) }

/** Ciò di cui si può fare a meno quando lo schermo è molto basso. */
private val spare = setOf(Part.SIZE, Part.PICK, Part.OPACITY, Part.UNDO, Part.REDO, Part.QUICK)

/** Le pillole del disegno. [w] e [h] sono le misure dello schermo. */
@Composable
fun DrawingPills(ed: Editor, st: EngineState, p: Pills, wide: Boolean, w: Dp, h: Dp, sides: Boolean, g: Gauge) = PillFrame { val more = h > 400.dp
    for ((s, all) in p) { if (s.side && !sides && !(ed.mode != Mode.CROP && ed.mode != Mode.COMPARE && all.any { it.part !in spare })) continue
        // I pennelli eliminati lasciano il posto vuoto; su uno schermo basso il menu rapido cede lo spazio ai cursori.
        val l = all.filter { it.name(ed) != null && (more || !s.side || it.part != Part.QUICK || all.size < 6) }; if (l.isEmpty()) continue
        val n = l.count { it.part.slider }; val long = if (n == 0) 0.dp else if (s.side) ((h - (if (wide) 192.dp else 282.dp) - 46.dp * (l.size - n)) / n).coerceIn(64.dp, if (wide) 170.dp else 120.dp)
            else { val edge = p.filterKeys { it.top == s.top && !it.side }.values; ((w - 24.dp - GAP * (edge.size - 1) - edge.fold(0.dp) { a, x -> a + 10.dp + 46.dp * x.count { !it.part.slider } }) / edge.sumOf { x -> x.count { it.part.slider } }).coerceIn(72.dp, if (wide) 170.dp else 120.dp) }
        key(s) { SpotPill(s) { for (x in l) key(x.key) { PieceView(ed, st, x, s, long, g) } } } } }

@Composable
private fun PieceView(ed: Editor, st: EngineState, x: Piece, s: Spot, long: Dp, g: Gauge) { val drawing = ed.mode == Mode.DRAW || ed.painting; val box = ed.mode == Mode.TRANSFORM
    fun toggle(p: Panel) { ed.panel = if (ed.panel == p) null else p }
    @Composable fun tool(t: Tool) = PillButton(x.icon, x.part.label, drawing && ed.tool == t, onLong = { ed.carryBrush(t) }, longLabel = tr("Usa qui il pennello di adesso")) { ed.pickTool(t) }
    @Composable fun slider(size: Boolean) { val c = ed.cfg; SideSlider(if (size) tr("Dimensione") else if (ed.tool == Tool.SMUDGE) tr("Forza") else tr("Opacità"), if (size) c.size else c.opacity, long, { g.sizing = it; if (it) { g.note = size; g.spot = s } }, ed.marksOf(size), !s.side, { g.at[size] = it }) { ed.setCfg(ed.tool, if (size) ed.cfg.copy(size = it) else ed.cfg.copy(opacity = it.coerceAtLeast(.01f))) } }
    when (x.part) {
        Part.GALLERY -> PillButton(x.icon, tr("Galleria")) { ed.close() }
        Part.ACTIONS -> PillButton(x.icon, tr("Azioni"), ed.panel == Panel.ACTIONS, onLong = { ed.haptic(); ed.compose() }, longLabel = tr("Componi le pillole")) { toggle(Panel.ACTIONS) }
        Part.ADJUST -> PillButton(x.icon, tr("Regolazioni"), ed.panel == Panel.ADJUST || ed.mode == Mode.FILTER) { toggle(Panel.ADJUST) }
        Part.SELECT -> PillButton(x.icon, tr("Selezione"), ed.mode == Mode.SELECT, tint = if (st.doc?.selection != null) skin.accent else null, onLong = { ed.haptic(); ed.reselect() }, longLabel = tr("Riprendi l'ultima selezione")) { ed.startSelect() }
        Part.TRANSFORM -> PillButton(x.icon, tr("Trasforma"), box) { ed.startTransform() }
        Part.BRUSH -> tool(Tool.BRUSH); Part.SMUDGE -> tool(Tool.SMUDGE); Part.ERASER -> tool(Tool.ERASER)
        Part.LAYERS -> PillButton(x.icon, tr("Livelli"), ed.panel == Panel.LAYERS) { toggle(Panel.LAYERS) }
        Part.COLOR -> ColorButton(ed, s)
        Part.SIZE -> slider(true); Part.OPACITY -> slider(false)
        Part.PICK -> PillButton(x.icon, tr("Contagocce"), ed.picking) { ed.picking = !ed.picking }
        Part.UNDO -> PillButton(x.icon, tr("Annulla"), enabled = if (box) ed.boxUndo else st.canUndo) { ed.undo() }
        Part.REDO -> PillButton(x.icon, tr("Ripeti"), enabled = if (box) ed.boxRedo else st.canRedo) { ed.redo() }
        Part.QUICK -> PillButton(x.icon, tr("Menu rapido"), ed.quickAt != null) { ed.run(Act.QUICK) }
        Part.OTHER -> PillButton(x.icon, x.act.label, when (x.act) { Act.BRUSHES -> ed.panel == Panel.BRUSHES; Act.VERSIONS -> ed.panel == Panel.VERSIONS; Act.CLIPBOARD -> ed.panel == Panel.CLIPBOARD; Act.REFERENCE -> ed.reference; Act.RECOLOR -> ed.mode == Mode.RECOLOR; Act.FIND_LAYER -> ed.finding; Act.ALPHA_LOCK -> st.doc?.active?.alphaLock == true; else -> false }) { ed.run(x.act) }
        Part.OWN -> ed.library.firstOrNull { it.id == x.brush }?.let { b -> val on = drawing && ed.tool == Tool.BRUSH && ed.brush.id == b.id
            Box(Modifier.size(44.dp).hoverName(b.title).clip(CircleShape).background(if (on) skin.accent else Color.Transparent).clickable(role = Role.Button) { ed.takeOwn(b) }.semantics { contentDescription = b.title; chosen(on) }, Alignment.Center) { OwnTip(ed, b.shape, if (on) skin.onAccent else skin.text) } } } }

/** La punta di un pennello preferito, al posto dell'icona. */
@Composable
internal fun OwnTip(ed: Editor, shape: String, tint: Color) { val m = tipMask(ed, shape); if (m == null) Icon(Icons.Brush, null, Modifier.size(24.dp), tint = tint) else Box(Modifier.size(32.dp).border(1.dp, tint.copy(alpha = .35f), CircleShape), Alignment.Center) { Image(m, null, Modifier.size(22.dp), colorFilter = ColorFilter.tint(tint)) } }

/** Il colore: un tocco apre il pannello, tenendo premuto torna quello di prima, e trascinandolo fuori dalla pillola riempie. */
@Composable
private fun ColorButton(ed: Editor, s: Spot) {
    val paint = LocalPaint.current; var at by remember { mutableStateOf(Offset.Zero) }; val side by rememberUpdatedState(s.side)
    fun toggle() = ed.toggleColor()
    Box(Modifier.size(44.dp).hoverName(tr("Colore")).onGloballyPositioned { at = it.positionInRoot() }.semantics { contentDescription = tr("Colore"); stateDescription = ed.colorName(ed.color); role = Role.Button; chosen(ed.colorShown); onClick { toggle(); true }; onLongClick(tr("Torna al colore precedente")) { ed.swapColor(); true } }.pointerInput(Unit) {
        awaitEachGesture {
            val d = awaitFirstDown(); d.consume(); var drag = false; var long = false; val t0 = d.uptimeMillis
            while (true) {
                val e = awaitPointerEvent(); val c = e.changes.firstOrNull { it.id == d.id } ?: break
                // Finché scorre lungo la sua pillola non è ancora fuori.
                val off = if (side) c.position.x / size.width else c.position.y / size.height; val along = if (side) c.position.y / size.height else c.position.x / size.width; val far = off > 1.3f || off < -.3f || along < -6f || along > 7f
                if (!c.pressed) { if (drag) { if (far || ed.tintHeld != null) ed.tintDrop() } else { long = c.uptimeMillis - t0 > 420; if (long) ed.swapColor() else toggle() }; break }
                if (!drag && (c.position - d.position).getDistance() > viewConfiguration.touchSlop * 1.5f) drag = true
                // Finché è vicino al pulsante il colore non è ancora partito.
                if (drag) { val p = at + c.position; if (far || ed.tintHeld != null) ed.tintMove(V(p.x, p.y), ed.color) else ed.tintCancel() }; c.consume()
            }
            ed.tintCancel()
        }
    }, Alignment.Center) { Box(Modifier.size(32.dp).clip(CircleShape).background(paint(ed.color)).border(2.dp, if (ed.colorShown) skin.accent else skin.text.copy(alpha = .55f), CircleShape))
        // Con un pennello a due colori si vede anche il secondario.
        if (ed.tool == Tool.BRUSH && ed.brush.twoTone) Box(Modifier.align(Alignment.BottomEnd).padding(3.dp).size(16.dp).clip(CircleShape).background(paint(ed.second)).border(1.5.dp, skin.text.copy(alpha = .7f), CircleShape)) }
}
