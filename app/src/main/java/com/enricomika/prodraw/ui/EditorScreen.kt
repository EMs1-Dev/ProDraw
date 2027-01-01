package com.enricomika.prodraw.ui

import com.enricomika.prodraw.comma
import com.enricomika.prodraw.num
import com.enricomika.prodraw.brush.title
import com.enricomika.prodraw.trc
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.onLongClick
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.enricomika.prodraw.tr
import com.enricomika.prodraw.Editor
import com.enricomika.prodraw.Mode
import com.enricomika.prodraw.Panel
import com.enricomika.prodraw.SelTool
import com.enricomika.prodraw.engine.Filter
import com.enricomika.prodraw.engine.GuideType
import com.enricomika.prodraw.engine.Masks
import com.enricomika.prodraw.engine.SymType
import com.enricomika.prodraw.engine.Tool
import com.enricomika.prodraw.engine.V
import com.enricomika.prodraw.engine.framed
import com.enricomika.prodraw.engine.paged
import com.enricomika.prodraw.input.TMode
import com.enricomika.prodraw.io.Format
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

@Composable
fun EditorScreen(ed: Editor, onExport: (Format, Boolean) -> Unit, share: (java.io.File, String) -> Unit, onLapse: (Pair<Int, Boolean>) -> Unit) {
    val paint = remember(ed.space, ed.press, ed.proof) { ed.paint() }; Hints.on = ed.prefs.hints
    androidx.compose.runtime.CompositionLocalProvider(LocalPaint provides paint) { EditorContent(ed, onExport, share); if (ed.lapseOpen) LapsePlayer(ed, onLapse) }
}

@Composable
private fun EditorContent(ed: Editor, onExport: (Format, Boolean) -> Unit, share: (java.io.File, String) -> Unit) {
    val paint = LocalPaint.current
    val st by ed.engine.state.collectAsState()
    var sizing by remember { mutableStateOf(false) }
    // Quale cursore laterale si è appena toccato: accanto compare il pulsante per memorizzare la misura.
    var note by remember { mutableStateOf<Boolean?>(null) }; LaunchedEffect(note, sizing, ed.marksOf(true), ed.marksOf(false)) { if (note != null && !sizing) { kotlinx.coroutines.delay(4000); note = null } }

    BackHandler { ed.back(true) }
    LaunchedEffect(ed.drawn) { if (ed.drawn != null) { kotlinx.coroutines.delay(7000); ed.drawn = null } }

    BoxWithConstraints(Modifier.fillMaxSize()) { val area = constraints
        Overlay(ed, sizing, st.doc); if (ed.mode == Mode.COMPARE) CompareLine(ed)
        // Dai pixel e non da maxWidth: così segue anche un cambio di densità a finestra invariata.
        val dens = androidx.compose.ui.platform.LocalDensity.current; val wide = with(dens) { constraints.maxWidth.toDp() } >= 620.dp; val h = with(dens) { constraints.maxHeight.toDp() }
        if (ed.fullscreen) { Box(Modifier.align(Alignment.TopStart).windowInsetsPadding(WindowInsets.safeDrawing).padding(12.dp)) { PillRow { PillButton(Icons.Fit, tr("Mostra l'interfaccia"), size = 36.dp) { ed.fullscreen = false } } }; return@BoxWithConstraints }
        // Sparita, l'interfaccia resta composta ma lontana: così torna subito e non prende tocchi.
        val veil = androidx.compose.animation.core.animateFloatAsState(if (ed.tucked) 0f else 1f, label = "interfaccia"); val tuck = Modifier.fillMaxSize().graphicsLayer { alpha = veil.value; translationX = if (veil.value < .01f) 1e5f else 0f }
        Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(12.dp)) {
            val animated = st.doc?.framed == true
            Box(tuck) {
            // Pillola delle azioni sull'immagine
            PillRow(Modifier.align(if (wide) Alignment.TopStart else Alignment.TopCenter)) {
                PillButton(Icons.Gallery, tr("Galleria")) { ed.close() }
                PillButton(Icons.Actions, tr("Azioni"), ed.panel == Panel.ACTIONS) { ed.panel = if (ed.panel == Panel.ACTIONS) null else Panel.ACTIONS }
                PillButton(Icons.Adjust, tr("Regolazioni"), ed.panel == Panel.ADJUST || ed.mode == Mode.FILTER) { ed.panel = if (ed.panel == Panel.ADJUST) null else Panel.ADJUST }
                PillButton(Icons.Select, tr("Selezione"), ed.mode == Mode.SELECT, tint = if (st.doc?.selection != null) skin.accent else null, onLong = { ed.haptic(); ed.reselect() }, longLabel = tr("Riprendi l'ultima selezione")) { ed.startSelect() }
                PillButton(Icons.Transform, tr("Trasforma"), ed.mode == Mode.TRANSFORM) { ed.startTransform() }
            }
            // Pillola degli strumenti
            PillRow(Modifier.align(if (wide) Alignment.TopEnd else Alignment.BottomCenter)) {
                val drawing = ed.mode == Mode.DRAW || ed.painting
                PillButton(Icons.Brush, tr("Pennello"), drawing && ed.tool == Tool.BRUSH, onLong = { ed.carryBrush(Tool.BRUSH) }, longLabel = tr("Usa qui il pennello di adesso")) { ed.pickTool(Tool.BRUSH) }
                PillButton(Icons.Smudge, tr("Sfumino"), drawing && ed.tool == Tool.SMUDGE, onLong = { ed.carryBrush(Tool.SMUDGE) }, longLabel = tr("Usa qui il pennello di adesso")) { ed.pickTool(Tool.SMUDGE) }
                PillButton(Icons.Eraser, tr("Gomma"), drawing && ed.tool == Tool.ERASER, onLong = { ed.carryBrush(Tool.ERASER) }, longLabel = tr("Usa qui il pennello di adesso")) { ed.pickTool(Tool.ERASER) }
                PillButton(Icons.Layers, tr("Livelli"), ed.panel == Panel.LAYERS) { ed.panel = if (ed.panel == Panel.LAYERS) null else Panel.LAYERS }
                ColorButton(ed)
            }
            // Pillola laterale: dimensione, contagocce, opacità, annulla e ripeti
            val more = h > 400.dp; val sl = ((h - (if (wide) 330.dp else 420.dp) - (if (more) 46.dp else 0.dp)) / 2).coerceIn(64.dp, if (wide) 170.dp else 120.dp)
            // Con la tastiera aperta non c'è posto: finirebbe sopra le altre pillole.
            val typing = WindowInsets.ime.getBottom(dens) > 0
            val side = if (ed.prefs.sideRight) Alignment.CenterEnd else Alignment.CenterStart
            note?.takeIf { h > 330.dp && !typing }?.let { size -> val all = sl * 2 + 46.dp * (if (more) 4 else 3) + 10.dp; val y = if (size) sl / 2 + 5.dp - all / 2 else sl * 1.5f + 53.dp - all / 2; val has = ed.markHere(size) != null
                PillRow(Modifier.align(side).offset(y = y).padding(horizontal = 62.dp)) { Text(measure(ed, size), Modifier.padding(start = 12.dp, end = 6.dp), fontSize = 14.sp)
                    PillButton(if (has) Icons.Minus else Icons.Plus, if (has) tr("Togli questa tacca") else tr("Memorizza questa misura"), !has, size = 36.dp) { ed.toggleMark(size) } } }
            // Nel ritaglio non serve, e su un telefono coprirebbe le maniglie.
            if (h > 330.dp && !typing && ed.mode != Mode.CROP && ed.mode != Mode.COMPARE) PillColumn(Modifier.align(side).systemGestureExclusion()) {
                val c = ed.cfg
                SideSlider(tr("Dimensione"), c.size, sl, { sizing = it; if (it) note = true }, ed.marksOf(true)) { ed.setCfg(ed.tool, ed.cfg.copy(size = it)) }
                PillButton(Icons.Dropper, tr("Contagocce"), ed.picking) { ed.picking = !ed.picking }
                SideSlider(if (ed.tool == Tool.SMUDGE) tr("Forza") else tr("Opacità"), c.opacity, sl, { sizing = it; if (it) note = false }, ed.marksOf(false)) { ed.setCfg(ed.tool, ed.cfg.copy(opacity = it.coerceAtLeast(.01f))) }
                PillButton(Icons.Undo, tr("Annulla"), enabled = if (ed.mode == Mode.TRANSFORM) ed.boxUndo else st.canUndo) { ed.undo() }
                PillButton(Icons.Redo, tr("Ripeti"), enabled = if (ed.mode == Mode.TRANSFORM) ed.boxRedo else st.canRedo) { ed.redo() }
                if (more) PillButton(Icons.Quick, tr("Menu rapido"), ed.quickAt != null) { ed.run(com.enricomika.prodraw.Act.QUICK) }
            }
            FingerPill(ed, wide, area.maxWidth - with(dens) { 24.dp.roundToPx() }, area.maxHeight - with(dens) { 24.dp.roundToPx() }, if (ed.mode == Mode.TRANSFORM) ed.boxUndo else st.canUndo, if (ed.mode == Mode.TRANSFORM) ed.boxRedo else st.canRedo)
            // Barra della modalità in corso, e sotto i fotogrammi
            Column(Modifier.align(Alignment.BottomCenter).padding(bottom = if (wide) 0.dp else 66.dp).widthIn(max = 720.dp), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
                when { ed.filling -> FillBar(ed)
                    ed.picking || ed.loupe != null -> PillRow { PillButton(Icons.Dropper, tr("Chiudi il contagocce"), ed.picking, size = 38.dp) { ed.picking = false }; Chips(listOf(false, true), ed.pickInk, { if (it) tr("Pennello") else tr("Colore") }) { ed.pickWhat(it) } }
                    else -> {} }
                if (!ed.filling && (ed.picking || ed.loupe != null)) PillRow { Chips(listOf(false, true), ed.prefs.pickLayer, { if (it) tr("Solo “%1”", st.doc?.active?.name) else tr("Tutta l'immagine") }) { ed.pickFrom(it) } }
                when { ed.filling || ed.picking || ed.loupe != null -> {}
                    ed.finding -> PillRow { Text(tr("Tocca un punto della tela per sceglierne il livello"), Modifier.padding(start = 14.dp, end = 6.dp), fontSize = 14.sp); PillButton(Icons.Close, tr("Lascia stare"), size = 38.dp) { ed.finding = false } }
                     ed.mode == Mode.SELECT -> SelectBar(ed, st.doc?.selection != null); ed.mode == Mode.TRANSFORM -> TransformBar(ed); ed.mode == Mode.FILTER -> FilterBar(ed); ed.mode == Mode.GUIDE -> GuideBar(ed); ed.mode == Mode.CROP -> CropBar(ed); ed.mode == Mode.SHAPE -> ShapeBar(ed); ed.mode == Mode.RECOLOR -> RecolorBar(ed); ed.mode == Mode.COMPARE -> CompareBar(ed)
                    ed.shapeLabel != null -> PillRow { Text(ed.shapeLabel ?: "", Modifier.padding(horizontal = 16.dp, vertical = 9.dp), fontSize = 14.sp) }
                    ed.drawn != null && ed.panel == null && ed.mode == Mode.DRAW -> PillRow { Text(ed.drawn?.shape?.label ?: "", Modifier.padding(start = 14.dp, end = 6.dp), fontSize = 14.sp); Chip(tr("Modifica"), true, Icons.Pencil) { ed.startShape() } }
                    ed.carried != null && ed.panel == null && ed.mode == Mode.DRAW -> CarriedPill(ed, false) { ed.dropCarried(true) } }
                if (ed.hasModel && ed.mode == Mode.DRAW && !ed.filling) ModelBar(ed)
                if (animated && ed.mode == Mode.DRAW && !ed.filling) { if (st.doc!!.paged) Pages(ed, st.doc!!) else Timeline(ed, st.doc!!) }
            }
            }
            ReferenceWindow(ed, area.maxWidth - with(dens) { 24.dp.roundToPx() }, area.maxHeight - with(dens) { 24.dp.roundToPx() })
            Box(tuck) {
            ColorWindow(ed, area.maxWidth - with(dens) { 24.dp.roundToPx() }, area.maxHeight - with(dens) { 24.dp.roundToPx() }, share)
            // Pannelli
            // Posto e misure dipendono dal pannello, non da quello aperto: chi si sta chiudendo resta dov'è mentre svanisce.
            LaunchedEffect(wide, ed.prefs.colorFree) { ed.tintSees = !wide && !ed.prefs.colorFree }
            for (p in Panel.entries) { val left = p == Panel.ACTIONS || p == Panel.ADJUST || p == Panel.VERSIONS; val tall = if (p == Panel.TEXT) maxOf(h * .4f, 280.dp) else if (p == Panel.COLOR) maxOf(h * .62f, minOf(h - 130.dp, 680.dp)) else h * .62f // il disco dei colori deve starci intero
                val m = if (wide) Modifier.align(if (left) Alignment.TopStart else Alignment.TopEnd).padding(top = 64.dp).width(broad(if (p == Panel.BRUSHES || p == Panel.STUDIO) 400.dp else 340.dp).coerceAtMost(with(dens) { (area.maxWidth * .46f).toDp() })).heightIn(max = h - 110.dp)
                    else Modifier.align(if (left) Alignment.TopCenter else Alignment.BottomCenter).padding(top = if (left) 64.dp else 0.dp, bottom = if (left) 0.dp else 64.dp).fillMaxWidth().heightIn(max = tall)
                // Mentre si regola la soglia con il colore ancora in mano il suo pannello c'è, perché segue il dito, ma non si vede.
                AnimatedVisibility(ed.panel == p, if (p == Panel.COLOR && (ed.tintHeld != null || !wide && ed.tintDrag != null)) m.graphicsLayer { alpha = 0f } else m, enter = fadeIn() + scaleIn(initialScale = .95f), exit = fadeOut() + scaleOut(targetScale = .97f)) {
                val f = Modifier.fillMaxWidth()
                when (p) { Panel.BRUSHES -> BrushPanel(ed, f, share); Panel.STUDIO -> StudioPanel(ed, f); Panel.LAYERS -> LayersPanel(ed, f); Panel.COLOR -> ColorPanel(ed, f, share); Panel.ACTIONS -> ActionsPanel(ed, f, onExport); Panel.ADJUST -> AdjustPanel(ed, f); Panel.TEXT -> TextPanel(ed, f); Panel.SAVED -> SavedPanel(ed, f); Panel.MATERIAL -> MaterialPanel(ed, f); Panel.LIGHT -> LightPanel(ed, f); Panel.MOVE -> MovePanel(ed, f); Panel.VERSIONS -> VersionsPanel(ed, f)
                    Panel.CLIPBOARD -> PanelCard(f, tr("Copia e incolla")) { val e = ed.engine; fun go(x: () -> Unit) { ed.panel = null; x() }
                        MenuRow(Icons.Cut, tr("Taglia")) { go { e.copy(true) } }; MenuRow(Icons.Copy, tr("Copia")) { go { e.copy(false) } }; MenuRow(Icons.Layers, tr("Copia tutto")) { go { e.copy(false, true) } }; MenuRow(Icons.Clip, tr("Taglia e incolla")) { go { e.copy(true); e.paste() } }; MenuRow(Icons.Paste, tr("Incolla")) { go { e.paste() } } } }
            } }
            }
            LaunchedEffect(ed.message) { if (ed.message != null) { kotlinx.coroutines.delay(3200); ed.message = null } }
            Toast(ed.message, (if (wide) 72.dp else 130.dp) + if (animated) 34.dp else if (ed.hasModel) 10.dp else 0.dp)
        }
        ed.tintDrag?.let { it.first.o() to it.second }?.let { (p, c) -> Box(Modifier.offset { IntOffset(p.x.roundToInt() - 26.dp.roundToPx(), p.y.roundToInt() - 26.dp.roundToPx()) }.size(52.dp).clip(CircleShape).background(paint(c)).border(3.dp, Color.White, CircleShape)) }
        ed.ghost?.let { (p, t) -> PillRow(Modifier.offset { IntOffset(p.x.roundToInt() - 40.dp.roundToPx(), p.y.roundToInt() - 60.dp.roundToPx()) }) { ed.ghostTint?.let { c -> Box(Modifier.padding(start = 8.dp).size(22.dp).clip(CircleShape).background(paint(c)).border(1.dp, skin.line, CircleShape)) }; Text(t, Modifier.padding(horizontal = 14.dp, vertical = 7.dp).widthIn(max = 220.dp), fontSize = 14.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) } }
        // Con che pennello è fatto il tratto sotto la lente.
        ed.loupe?.takeIf { ed.pickInk }?.let { l -> PillRow(Modifier.layout { m, c -> val p = m.measure(c.copy(minWidth = 0, minHeight = 0)); layout(p.width, p.height) { val y = l.at.y.roundToInt() - 144.dp.roundToPx() - p.height; p.place((l.at.x.roundToInt() - p.width / 2).coerceIn(0, max(0, c.maxWidth - p.width)), if (y < 0) l.at.y.roundToInt() + 40.dp.roundToPx() else y) } }) { Text(l.ink?.let { it.brush.title } ?: tr("Nessun pennello"), Modifier.padding(horizontal = 14.dp, vertical = 7.dp).widthIn(max = 170.dp), fontSize = 14.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) } }
        ed.tune?.let { t -> val r = ed.diameter() / 2 * ed.view.scale
            PillRow(Modifier.offset { val x = t.at.x.roundToInt() - 40.dp.roundToPx(); val y = (t.at.y - r).roundToInt() - 64.dp.roundToPx(); IntOffset(x.coerceIn(0, max(0, area.maxWidth - 90.dp.roundToPx())), y.coerceIn(0, area.maxHeight)) }) { Text(measure(ed, t.size), Modifier.padding(horizontal = 14.dp, vertical = 8.dp), fontSize = 14.sp) } }
        QuickMenu(ed); LayerMenu(ed)
        HintLayer()
    }
}

private fun measure(ed: Editor, size: Boolean) = if (size) tr("%1 px", ed.diameter().let { if (it < 10) num("%.1f", it) else "${it.roundToInt()}" }) else "${(ed.brush.alpha(ed.cfg.opacity) * 100).roundToInt()}%"

/** Il cerchio del colore: tocco apre il pannello, pressione lunga torna al precedente, trascinamento riempie; fermandosi sulla tela e trascinando ancora si regola la soglia. */
@Composable
private fun ColorButton(ed: Editor) {
    val paint = LocalPaint.current; var at by remember { mutableStateOf(Offset.Zero) }
    fun toggle() = ed.toggleColor()
    Box(Modifier.size(44.dp).hoverName(tr("Colore")).onGloballyPositioned { at = it.positionInRoot() }.semantics { contentDescription = tr("Colore"); stateDescription = ed.colorName(ed.color); role = androidx.compose.ui.semantics.Role.Button; chosen(ed.colorShown); onClick { toggle(); true }; onLongClick(tr("Torna al colore precedente")) { ed.swapColor(); true } }.pointerInput(Unit) {
        awaitEachGesture {
            val d = awaitFirstDown(); d.consume(); var drag = false; var long = false; val t0 = d.uptimeMillis
            while (true) {
                val e = awaitPointerEvent(); val c = e.changes.firstOrNull { it.id == d.id } ?: break
                val far = c.position.y > size.height * 1.3f || c.position.y < -size.height * .3f || c.position.x < -size.width * 6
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

private fun V.o() = Offset(x, y)

/** Tutto ciò che si disegna sopra la tela: tratteggi, maniglie, contagocce, contorno del pennello. */
@Composable
private fun Overlay(ed: Editor, sizing: Boolean, doc: com.enricomika.prodraw.engine.Doc?) {
    val acc = skin.accent; val paint = LocalPaint.current
    val nibMask = if (ed.prefs.ringFill) tipMask(ed, ed.brush.shape) else null
    Canvas(Modifier.fillMaxSize().semantics { contentDescription = ed.canvasWords(doc); customActions = ed.canvasActions(); traversalIndex = 1f }) {
        ed.navRay?.let { p -> val m = ed.middle.o(); val q = p.o(); drawLine(Color(0xB0000000), m, q, 5.dp.toPx()); drawLine(acc, m, q, 2.5.dp.toPx()); drawCircle(Color(0xB0000000), 9.dp.toPx(), m); drawCircle(acc, 7.dp.toPx(), m); drawCircle(acc, 26.dp.toPx(), q, style = Stroke(3.dp.toPx())) }
        val view = ed.view; val white = Color.White; val dark = Color(0xB0000000)
        fun outline(p: Path, w: Float = 1.6f) { drawPath(p, dark, style = Stroke((w + 1.6f).dp.toPx())); drawPath(p, white, style = Stroke(w.dp.toPx())) }
        fun handle(v: V, c: Color = acc, r: Dp = 8.dp) { val o = v.o(); drawCircle(dark, (r + 2.dp).toPx(), o); drawCircle(white, (r + .8.dp).toPx(), o); drawCircle(c, (r - 1.5.dp).toPx(), o) }
        if (ed.draft.size > 1 && ed.mode == Mode.SELECT) {
            val p = Path(); ed.draft.forEachIndexed { i, v -> val s = view.toScreen(v); if (i == 0) p.moveTo(s.x, s.y) else p.lineTo(s.x, s.y) }; if (ed.selTool != SelTool.FREE) p.close()
            drawPath(p, dark, style = Stroke(3.dp.toPx())); drawPath(p, white, style = Stroke(1.6.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 10f)))) }
        if (ed.mode == Mode.SELECT && ed.selTool == SelTool.FREE) ed.draft.firstOrNull()?.let { handle(view.toScreen(it)) }
        // Gli allineamenti: gialli con la tela, azzurri con gli altri livelli.
        for (l in ed.snapLines) { val at = { v: Float -> view.toScreen(if (l.vertical) V(l.at, v) else V(v, l.at)).o() }; drawLine(dark, at(l.from), at(l.to), 3.4.dp.toPx()); drawLine(if (l.canvas) Color(0xFFFFCF4D) else Color(0xFF5CB3FF), at(l.from), at(l.to), 1.8.dp.toPx()) }
        ed.box?.takeIf { ed.mode == Mode.TRANSFORM }?.let { b ->
            val q = b.quad.map(view::toScreen); val p = Path()
            if (ed.tMode == TMode.WARP && b.warp != null) { val w = b.warp.map(view::toScreen)
                val n = b.side; for ((k, lw) in listOf(dark.copy(alpha = .45f) to 3.dp, white.copy(alpha = .85f) to 1.4.dp)) for (r in 0 until n) for (c in 0 until n) { val o = w[r * n + c].o(); if (c < n - 1) drawLine(k, o, w[r * n + c + 1].o(), lw.toPx()); if (r < n - 1) drawLine(k, o, w[r * n + c + n].o(), lw.toPx()) }; w.forEachIndexed { i, v -> handle(v, if (i == ed.warpNode) Color(0xFFFFCF4D) else acc, if (n > 4) 5.5.dp else 7.dp) } }
            else { q.forEachIndexed { i, v -> if (i == 0) p.moveTo(v.x, v.y) else p.lineTo(v.x, v.y) }; p.close(); outline(p)
                val top = view.toScreen(b.mid(0)); val out = top - view.toScreen(b.center); val rh = top + out * (Editor.HANDLE.dp.toPx() / max(1f, out.len)); drawLine(white, top.o(), rh.o(), 1.6.dp.toPx())
                handle(rh, if (ed.frameOnly) Color(0xFFFFCF4D) else Color(0xFF7FD1C7)); q.forEach { handle(it) }; for (i in 0..3) handle(view.toScreen(b.mid(i)), r = 6.dp) } }
        ed.shape?.takeIf { ed.mode == Mode.SHAPE }?.nodes()?.forEach { handle(view.toScreen(it), r = 9.dp) }
        if (ed.mode == Mode.CROP) { val q = ed.crop.corners.map(view::toScreen); val p = Path().apply { q.forEachIndexed { i, v -> if (i == 0) moveTo(v.x, v.y) else lineTo(v.x, v.y) }; close() }
            val o = Path().apply { fillType = androidx.compose.ui.graphics.PathFillType.EvenOdd; addRect(androidx.compose.ui.geometry.Rect(Offset.Zero, size)); addPath(p) }; drawPath(o, Color(0x99000000)); outline(p)
            // I terzi aiutano a raddrizzare e a comporre.
            if (!ed.cropScale) { for ((ink, lw) in listOf(dark.copy(alpha = .3f) to 2.4.dp, white.copy(alpha = .6f) to 1.dp)) for (k in 1..2) { val t = k / 3f; drawLine(ink, (q[0] + (q[1] - q[0]) * t).o(), (q[3] + (q[2] - q[3]) * t).o(), lw.toPx()); drawLine(ink, (q[0] + (q[3] - q[0]) * t).o(), (q[1] + (q[2] - q[1]) * t).o(), lw.toPx()) }
                q.forEach { handle(it) }; for (i in 0..3) handle((q[i] + q[(i + 1) % 4]) * .5f, r = 6.dp) } }
        if (ed.mode == Mode.GUIDE) { val g = ed.guide; if (g.type == GuideType.PERSPECTIVE) g.vps.forEach { handle(view.toScreen(V(it.first, it.second)), r = 11.dp) } else if (g.type != GuideType.NONE) handle(view.toScreen(V(g.cx, g.cy)), r = 11.dp) }
        val tune = ed.tune; val sizing = sizing || tune != null; val center = tune?.at?.o() ?: center
        if (ed.mode == Mode.FILTER && ed.filter == Filter.LIQUIFY || sizing) { val r = if (sizing) ed.diameter() / 2 * view.scale else ed.knobs[0] / 2 * view.scale
            if (sizing) { drawCircle(paint(ed.color).copy(alpha = if (ed.tool == Tool.BRUSH) ed.brush.alpha(ed.cfg.opacity) else .15f), r, center) }; drawCircle(dark, r + 1.dp.toPx(), center, style = Stroke(3.dp.toPx())); drawCircle(white, r, center, style = Stroke(1.5.dp.toPx())) }
        (ed.nib ?: ed.hover?.takeIf { tune == null && (ed.mode == Mode.DRAW || ed.painting && !ed.onHandle(it)) && !Hints.overUi })?.let { h -> val n = ed.nibNow(); val r = max(2f, n.r * view.scale); val turn = n.rot + view.rot; val c = h.o()
            // Una punta che gira a caso, o con il tratto, non ha un verso da mostrare: vale il cerchio che la contiene.
            val round = if (n.loose) 1f else max(n.round, min(1f, 2f / r))
            if (ed.prefs.ringFill && ed.nib == null) { val brush = ed.tool == Tool.BRUSH; footprint(ed.brush, nibMask, c, r, if (n.loose) n.round else round, turn, if (brush) paint(ed.color).copy(alpha = (ed.brush.alpha(ed.cfg.opacity) * n.cover).coerceIn(.08f, 1f)) else white.copy(alpha = .3f)) }
            // Nel colore scelto serve comunque un filo chiaro e uno scuro, o su una zona dello stesso colore sparirebbe.
            if (ed.ring(true) == 2) { contour(c, r + 1.5.dp.toPx(), round, turn, dark.copy(alpha = .35f), 1f); contour(c, max(1f, r - 1.5.dp.toPx()), round, turn, white.copy(alpha = .5f), 1f); contour(c, r, round, turn, paint(ed.color), 2.dp.toPx()) }
            else { contour(c, r + 1f, round, turn, dark.copy(alpha = .4f), 1.dp.toPx()); contour(c, r, round, turn, white, 1.dp.toPx()) } }
        if (ed.cloning) { val o = view.toScreen(ed.cloneAt).o(); val r = max(12.dp.toPx(), ed.diameter(Tool.BRUSH) / 2 * view.scale); val c = if (ed.cloneLock) acc else white
            drawCircle(dark, r, o, style = Stroke(4.dp.toPx())); drawCircle(c, r, o, style = Stroke(2.dp.toPx())); val k = 7.dp.toPx(); for ((w, cc) in listOf(4.dp to dark, 2.dp to c)) { drawLine(cc, o - Offset(k, 0f), o + Offset(k, 0f), w.toPx()); drawLine(cc, o - Offset(0f, k), o + Offset(0f, k), w.toPx()) } }
        if (ed.mode == Mode.FILTER && ed.filter == Filter.PERSPECTIVE) { val o = view.toScreen(ed.focus); if (ed.filterMode == 1) { val a = ed.focusArrow(); drawLine(dark, o.o(), a.o(), 4.dp.toPx()); drawLine(white, o.o(), a.o(), 2.dp.toPx()); handle(a, Color(0xFF7FD1C7)) }
            drawCircle(dark, 24.dp.toPx(), o.o(), style = Stroke(4.dp.toPx())); drawCircle(white, 24.dp.toPx(), o.o(), style = Stroke(2.dp.toPx())); handle(o, r = 7.dp) }
        ed.loupe?.let { l -> val c = l.at.o() - Offset(0f, 78.dp.toPx()); val r = 40.dp.toPx(); drawCircle(dark, r + 9.dp.toPx(), c, style = Stroke(18.dp.toPx() + 4f)); drawArc(paint(l.color), 180f, 180f, false, c - Offset(r + 8.dp.toPx(), r + 8.dp.toPx()), Size(2 * r + 16.dp.toPx(), 2 * r + 16.dp.toPx()), style = Stroke(16.dp.toPx())); drawArc(paint(ed.color), 0f, 180f, false, c - Offset(r + 8.dp.toPx(), r + 8.dp.toPx()), Size(2 * r + 16.dp.toPx(), 2 * r + 16.dp.toPx()), style = Stroke(16.dp.toPx()))
            drawCircle(dark, 6.dp.toPx(), l.at.o(), style = Stroke(3.dp.toPx())); drawCircle(white, 6.dp.toPx(), l.at.o(), style = Stroke(1.5.dp.toPx())) }
    }
}

// ==== barre delle modalità ====

@Composable
private fun Bar(title: String?, onCancel: (() -> Unit)?, onOk: () -> Unit, content: @Composable () -> Unit) = Column(Modifier.pillSurface(RoundedCornerShape(30.dp)).padding(8.dp), Arrangement.spacedBy(8.dp)) {
    if (title != null) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { if (onCancel != null) PillButton(Icons.Close, tr("Annulla le modifiche"), size = 40.dp, onClick = onCancel); Text(title, Modifier.weight(1f).padding(horizontal = 10.dp), fontSize = 15.sp, maxLines = 1); PillButton(Icons.Check, tr("Conferma"), true, size = 40.dp, onClick = onOk) }
    content()
}

@Composable
private fun FillBar(ed: Editor) = Bar(tr("Riempimento"), { ed.fillEnd(false) }, { ed.fillEnd(true) }) { PillSlider(tr("Soglia"), ed.prefs.fillTolerance, 0f, 1f) { ed.fillTolerance(it) }; Chip(tr("Continua toccando altre zone"), icon = Icons.Bucket) { ed.startRecolor() } }

/** Ogni tocco sulla tela riempie. */
@Composable
private fun RecolorBar(ed: Editor) = Bar(tr("Ricolora"), null, { ed.leaveMode() }) {
    Text(tr("Tocca una zona del livello attivo per darle il colore scelto. Tenendo giù, trascina di lato per regolare la soglia."), Modifier.padding(horizontal = 10.dp), fontSize = 12.sp, color = skin.dim)
    Chips(listOf(false, true), ed.recolorAll, { if (it) tr("Tutte le zone di quel colore") else tr("Solo la zona toccata") }) { ed.recolorAll = it }
    PillSlider(tr("Soglia"), ed.prefs.fillTolerance, 0f, 1f) { ed.prefs = ed.prefs.copy(fillTolerance = it) } }

/** Bassa e stretta, per non coprire i nodi. */
@Composable
private fun ShapeBar(ed: Editor) = Row(Modifier.pillSurface().padding(5.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) { val s = ed.shape
    PillButton(Icons.Close, tr("Annulla le modifiche"), size = 38.dp) { ed.endShape(false) }; Text(s?.label ?: tr("Forma"), fontSize = 14.sp, maxLines = 1)
    Row(Modifier.weight(1f, false).horizontalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp)) { s?.variants()?.forEach { (n, v) -> Chip(n) { ed.reshape(v) } } }
    PillButton(Icons.Check, tr("Conferma"), true, size = 38.dp) { ed.endShape(true) }
}

@Composable
private fun SelectBar(ed: Editor, has: Boolean) = Bar(null, null, {}) { val e = ed.engine; var feather by remember(ed.selTool) { mutableStateOf<Float?>(null) }; var veil by remember { mutableStateOf(false) }
    Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) { for (t in SelTool.entries) Chip(t.label, ed.selTool == t) { ed.chooseSelTool(t) } ; PillButton(Icons.Check, trc("pulsante", "Fine"), true, size = 38.dp) { ed.leaveMode() } }
    if (ed.selTool == SelTool.AUTO) PillSlider(tr("Soglia (o trascina di lato sulla tela)"), ed.selTolerance, 0f, 1f) { ed.selTolerance = it }
    feather?.let { f -> PillSlider(tr("Sfuma i bordi"), f, 0f, 200f, text = tr("%1 px", f.toInt())) { feather = it; e.selectFeather(it.toInt()) } }
    if (veil) PillSlider(tr("Velo fuori dalla selezione"), ed.prefs.veil, 0f, 1f) { ed.prefs = ed.prefs.copy(veil = it) }
    Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
        Chip(tr("Aggiungi"), ed.selOp == Masks.Op.ADD, Icons.Plus) { ed.selOp = Masks.Op.ADD }; Chip(tr("Togli"), ed.selOp == Masks.Op.SUBTRACT, Icons.Minus) { ed.selOp = Masks.Op.SUBTRACT }
        Chip(tr("Inverti"), icon = Icons.Invert, enabled = has) { e.selectInvert() }; Chip(tr("Sfuma"), feather != null, enabled = has) { feather = if (feather == null) 0f else null }; Chip(tr("Velo"), veil, Icons.Mask) { veil = !veil }
        Chip(tr("Salva"), icon = Icons.Save, enabled = has) { ed.saveSelection() }; Chip(tr("Salvate"), ed.panel == Panel.SAVED, Icons.Folder) { ed.panel = if (ed.panel == Panel.SAVED) null else Panel.SAVED }
        Chip(tr("Copia su livello"), icon = Icons.Copy, enabled = has) { e.copy(false); e.paste() }; Chip(tr("Riempi"), icon = Icons.Bucket, enabled = has) { e.fillLayer(ed.ink) }; Chip(tr("Cancella"), icon = Icons.Clear, enabled = has) { e.clearLayer() }; Chip(tr("Tutto")) { e.selectAll() }; Chip(tr("Riprendi l'ultima"), icon = Icons.Reset, enabled = !has) { ed.reselect() }; Chip(tr("Deseleziona"), icon = Icons.Close, enabled = has) { feather = null; e.selectNone() } }
}

@Composable
private fun TransformBar(ed: Editor) = Bar(ed.box?.let { tr("%1 × %2 px · %3° · x %4 y %5", it.width.roundToInt(), it.height.roundToInt(), degrees(it.angle), it.quad.minOf { p -> p.x }.roundToInt(), it.quad.minOf { p -> p.y }.roundToInt()) } ?: tr("Trasforma"), { ed.endTransform(false) }, { ed.endTransform(true) }) { val p = ed.prefs; var snap by rememberSaveable { mutableStateOf(false) }; var frame by rememberSaveable { mutableStateOf(false) }
    // Un riquadro deformato non ha una larghezza sola: lì i numeri non servono.
    val b = ed.box; val straight = ed.tMode == TMode.FREE || ed.tMode == TMode.UNIFORM; if (ed.boxNumbers && straight && b != null) Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        MeasureField(tr("Larghezza"), b.width, Modifier.weight(1f), ed::boxTyped) { if (it >= 1f) ed.boxSize(w = it) }
        PillButton(Icons.Link, tr("Mantieni le proporzioni"), ed.boxLink, size = 40.dp) { ed.boxLink = !ed.boxLink }
        MeasureField(tr("Altezza"), b.height, Modifier.weight(1f), ed::boxTyped) { if (it >= 1f) ed.boxSize(h = it) }
        MeasureField(tr("Angolo"), degrees(b.angle).replace(',', '.').toFloat(), Modifier.weight(1f), ed::boxTyped, true) { ed.boxAngle(it) } }
    // Con la tastiera aperta restano solo i numeri, così si vede il disegno mentre cambia.
    if (ed.boxNumbers && straight && WindowInsets.ime.getBottom(androidx.compose.ui.platform.LocalDensity.current) > 0) return@Bar
    Chips(TMode.entries, ed.tMode, { it.label }) { ed.chooseTMode(it) }
    if (ed.tMode == TMode.WARP) Chips(listOf(4, 6, 8), ed.box?.side, { tr("Griglia %1 × %2", (it ?: 4) - 1, (it ?: 4) - 1) }) { n -> ed.edit { it.startWarp(n ?: 4) } }
    if (ed.tMode == TMode.WARP && b != null) ed.warpNode?.let { i -> val z = b.depth?.getOrNull(i) ?: 0; Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) { Text(tr("Dove si ripiega"), Modifier.padding(horizontal = 8.dp), fontSize = 13.sp, color = skin.dim); for ((n, v) in listOf(tr("Davanti") to 1, tr("In mezzo") to 0, tr("Dietro") to -1)) Chip(n, z == v) { ed.nodeDepth(v) } } }
    Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp)) {
        if (straight) PillButton(Icons.Ruler, tr("Scrivi le misure"), ed.boxNumbers, size = 40.dp) { ed.boxNumbers = !ed.boxNumbers }
        PillButton(Icons.FlipH, tr("Capovolgi in orizzontale"), size = 40.dp) { ed.edit { it.flip(true) } }; PillButton(Icons.FlipV, tr("Capovolgi in verticale"), size = 40.dp) { ed.edit { it.flip(false) } }
        PillButton(Icons.Rotate, tr("Ruota di 45°"), size = 40.dp) { ed.edit { it.rotate((PI / 4).toFloat()) } }; PillButton(Icons.Fit, if (p.snap) tr("Riempi la tela") else tr("Adatta alla tela"), size = 40.dp) { val (w, h) = ed.desk(); ed.edit { it.fitTo(w, h, p.snap) } }
        PillButton(Icons.Magnet, tr("Aggancio"), p.snap || p.snapTurn, size = 40.dp) { snap = !snap }; PillButton(Icons.Reset, tr("Ripristina"), size = 40.dp) { ed.edit { b -> b.reset().let { if (ed.tMode == TMode.WARP) it.startWarp() else it } } }
        PillButton(Icons.Pinch, tr("Due dita muovono il disegno, non la tela"), p.pinchBox, size = 40.dp) { ed.prefs = p.copy(pinchBox = !p.pinchBox); ed.message = if (p.pinchBox) tr("Due dita muovono e ingrandiscono la tela") else tr("Due dita spostano, ingrandiscono e girano il disegno") }
        if (straight) PillButton(Icons.Frame, tr("Cornice inclinata"), frame, size = 40.dp) { frame = !frame; if (!frame) ed.frameOnly = false }
        listOf(tr("Netto"), trc("campionamento", "Lineare"), tr("Bicubico")).forEachIndexed { i, n -> Chip(n, ed.interp == i) { ed.chooseInterp(i) } } }
    // Solo la cornice: serve a tirare un disegno storto lungo i suoi lati, invece che in orizzontale e in verticale.
    if (frame && straight) { Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp)) { Chip(tr("Adatta la cornice al disegno"), icon = Icons.Frame) { if (ed.hugBox()) ed.chooseTMode(TMode.FREE) }; Chip(tr("Girala a mano"), ed.frameOnly, Icons.Rotate) { ed.frameOnly = !ed.frameOnly }; Chip(tr("Rimettila dritta"), icon = Icons.Reset, enabled = b != null && degrees(b.angle) != "0") { ed.straighten() } }
        Text(if (ed.frameOnly) tr("Trascina il pomello giallo: gira la cornice e il disegno resta fermo. Quando è a posto spegni “Girala a mano” e tira i lati in modo Libera.") else tr("Per un disegno storto: con la cornice inclinata come lui, in modo Libera tirando un lato si allunga nella sua direzione senza deformarsi di sbieco."), Modifier.padding(horizontal = 6.dp), fontSize = 12.sp, color = skin.dim) }
    if (snap) { Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp)) { Chip(if (ed.solid) tr("Allinea allo schermo") else tr("Allinea a tela e livelli"), p.snap) { ed.prefs = p.copy(snap = !p.snap) }; Chip(tr("Ruota a scatti di 15°"), p.snapTurn) { ed.prefs = p.copy(snapTurn = !p.snapTurn) } }
        if (p.snap && !ed.solid) Text(tr("Con l'aggancio acceso il pulsante Adatta riempie tutta la tela: ciò che sporge viene tagliato confermando."), Modifier.padding(horizontal = 6.dp), fontSize = 12.sp, color = skin.dim)
        if (p.snap) PillSlider(tr("Distanza di aggancio"), p.snapReach, 4f, 100f, text = tr("%1 px", p.snapReach.roundToInt())) { ed.prefs = ed.prefs.copy(snapReach = it) }
        if (p.snap) PillSlider(tr("Aggancia solo sotto questa velocità"), p.snapSpeed, 50f, com.enricomika.prodraw.io.Prefs.SNAP_ALWAYS, text = if (p.snapSpeed >= com.enricomika.prodraw.io.Prefs.SNAP_ALWAYS) tr("sempre") else "${p.snapSpeed.roundToInt()} dp/s") { ed.prefs = ed.prefs.copy(snapSpeed = it) } }
}

@Composable
private fun FilterBar(ed: Editor) { val f = ed.filter ?: return
    if (f == Filter.CLONE) { Bar(tr("Clona"), null, { ed.endFilter(true) }) { Text(if (ed.cloneLock) tr("Sorgente bloccata: ogni tratto riparte dallo stesso punto.") else tr("Trascina il disco sul punto da copiare, poi dipingi altrove."), Modifier.padding(horizontal = 10.dp), fontSize = 13.sp, color = skin.dim)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { Chip(tr("Blocca la sorgente"), ed.cloneLock, Icons.Lock) { ed.cloneLock = !ed.cloneLock }; Chip(tr("Pennello: %1", ed.brushOf(ed.tools.getValue(Tool.BRUSH).brush).name), icon = Icons.Brush) { ed.pickTool(Tool.BRUSH) } } }; return }
    Bar(f.label, { ed.endFilter(false) }, { ed.endFilter(true) }) {
        if (f != Filter.LIQUIFY) Chips(listOf(false, true), ed.fxPaint, { if (it) tr("A pennello") else tr("Tutto il livello") }) { ed.chooseFxPaint(it) }
        if (ed.fxPaint) Text(tr("Dipingi dove vuoi l'effetto; la gomma lo toglie. Il pennello si sceglie come sempre."), Modifier.padding(horizontal = 10.dp), fontSize = 12.sp, color = skin.dim)
        if (f.modes.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp)) { f.modes.forEachIndexed { i, n -> Chip(n, ed.filterMode == i) { ed.chooseFilterMode(i) } }
            // Gli interruttori stanno qui e non fra i cursori, dove potrebbero restare sotto il bordo.
            f.knobs.forEachIndexed { i, k -> if (k.toggle) { val on = ed.knobs.getOrElse(i) { k.def } > .5f; Chip(k.label, on, Icons.Drop) { ed.knob(i, if (on) 0f else 1f) } } } }
        if (f == Filter.LIQUIFY && ed.liquid) Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) { Box(Modifier.weight(1f)) { PillSlider(tr("Quantità di tutto l'effetto"), ed.liqAmount, 0f, 1f) { ed.reduceLiquid(it) } }; PillButton(Icons.Reset, tr("Togli tutto e ricomincia"), size = 38.dp) { ed.resetLiquid() } }
        if (f == Filter.CURVES) CurveEditor(ed)
        if (f == Filter.GRADIENT) GradientEditor(ed)
        Column(Modifier.heightIn(max = 190.dp).verticalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp)) { f.knobs.forEachIndexed { i, k -> val now = ed.knobs.getOrElse(i) { k.def }
            if (k.toggle || !k.inMode(ed.filterMode)) return@forEachIndexed
            PillSlider(k.label, now, k.min, k.max, text = now.let { v -> if (k.step) "${v.roundToInt()}" else if (k.raw.startsWith("Angolo") || k.raw == "Direzione") "${(v * 180 / PI).roundToInt()}°" else if (k.raw == "Tonalità") "${(v * 360).roundToInt()}°" else pretty(v, k.min, k.max) }) { ed.knob(i, if (k.step) it.roundToInt().toFloat() else it) } } }
        if (f == Filter.PERSPECTIVE) Text(if (ed.filterMode == 1) tr("Sposta il cerchio e gira la maniglia per scegliere da che parte sfocare.") else tr("Sposta il cerchio sul punto che resta nitido."), Modifier.padding(horizontal = 10.dp), fontSize = 12.sp, color = skin.dim)
        if (f == Filter.LIQUIFY) Text(when (ed.filterMode) { 5 -> tr("Trascina per spezzare i colori in schegge."); 6 -> tr("Trascina lungo una linea: ciò che sta ai lati si stringe verso di lei."); 7 -> tr("Trascina dove vuoi tornare all'originale."); else -> tr("Trascina sulla tela per deformare.") }, Modifier.padding(horizontal = 10.dp), fontSize = 12.sp, color = skin.dim)
    } }

@Composable
private fun GuideBar(ed: Editor) { val g = ed.guide; val d = ed.engine.state.value.doc
    Bar(tr("Guide e simmetria"), null, { ed.endMode() }) {
        Chips(GuideType.entries, g.type, { it.label }) { ed.updateGuide(g.copy(type = it, cx = if (g.cx == 0f) (d?.w ?: 0) / 2f else g.cx, cy = if (g.cy == 0f) (d?.h ?: 0) / 2f else g.cy)) }
        if (g.type == GuideType.SYMMETRY) Chips(SymType.entries, g.sym, { it.label }) { ed.updateGuide(g.copy(sym = it)) }
        if (g.type == GuideType.PERSPECTIVE) Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) { Text(if (g.vps.size < 3) tr("Tocca per aggiungere un punto di fuga (%1/3)", g.vps.size) else tr("Tre punti di fuga"), Modifier.padding(horizontal = 8.dp), fontSize = 13.sp, color = skin.dim); if (g.vps.isNotEmpty()) Chip(tr("Togli l'ultimo"), icon = Icons.Minus) { ed.updateGuide(g.copy(vps = g.vps.dropLast(1))) } }
        if (g.type != GuideType.NONE) {
            if (g.type == GuideType.GRID || g.type == GuideType.ISO) PillSlider(tr("Passo"), g.step, 16f, 600f, text = tr("%1 px", g.step.toInt())) { ed.updateGuide(g.copy(step = it)) }
            if (g.type != GuideType.PERSPECTIVE) PillSlider(tr("Angolo"), g.angle, (-PI / 2).toFloat(), (PI / 2).toFloat(), text = "${(g.angle * 180 / PI).roundToInt()}°") { ed.updateGuide(g.copy(angle = if (kotlin.math.abs(it) < .02f) 0f else it)) }
            PillSlider(tr("Visibilità"), g.alpha, 0f, 1f) { ed.updateGuide(g.copy(alpha = it)) }
            Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp)) { Chip(if (g.type == GuideType.SYMMETRY) tr("Ripeti il tratto") else tr("Tratto assistito"), g.assist, Icons.Magnet) { ed.assistAll(!g.assist) }; if (g.assist && d != null) Chip(tr("Su “%1”", d.active.name), d.active.assist, Icons.Layers) { ed.assist(d.active, !d.active.assist) }; if (g.type == GuideType.SYMMETRY) Chip(tr("Per rotazione"), g.rotational, Icons.Rotate) { ed.updateGuide(g.copy(rotational = !g.rotational)) }; Chip(tr("Usa il colore attuale")) { ed.updateGuide(g.copy(color = ed.color)) } }
        }
    } }

@Composable
private fun CropBar(ed: Editor) { val c = ed.crop; val d = ed.engine.state.value.doc ?: return; val scale = ed.cropScale; val full = d.w.toFloat() / d.h
    Bar(tr("Ritaglia e ridimensiona"), { ed.endCrop(false) }, { ed.endCrop(true) }) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            NumField(tr("Larghezza"), c.w.roundToInt(), Modifier.weight(1f)) { v -> ed.cropSize(w = v.toFloat()) }
            NumField(tr("Altezza"), c.h.roundToInt(), Modifier.weight(1f)) { v -> ed.cropSize(h = v.toFloat()) }
            if (!scale) { PillButton(Icons.Rotate, tr("Scambia larghezza e altezza"), size = 40.dp) { ed.flipCrop() }
                PillButton(Icons.Magnet, tr("Aggancia ai bordi"), ed.prefs.cropSnap, size = 40.dp) { ed.prefs = ed.prefs.copy(cropSnap = !ed.prefs.cropSnap) } } }
        if (!scale) { val wide = c.w >= c.h; fun turned(r: Float) = if (wide) r else 1 / r
            Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp)) { val on = ed.cropRatio
                Chip(tr("Libero"), on == null) { ed.shapeCrop(null) }; Chip(tr("Come la tela"), on == full) { ed.shapeCrop(full) }
                for ((n, r) in listOf("1:1" to 1f, "5:4" to 1.25f, "4:3" to 4 / 3f, "3:2" to 1.5f, "16:9" to 16 / 9f, tr("Foglio A") to kotlin.math.sqrt(2f))) Chip(n, on != null && on != full && (kotlin.math.abs(on - r) < 1e-4f || kotlin.math.abs(1 / on - r) < 1e-4f)) { ed.shapeCrop(turned(r)) }
                Chip(tr("Blocca così"), on != null && kotlin.math.abs(on - c.ratio) < 1e-3f && ed.cropRatio == ed.cropHeld) { ed.holdCrop() } }
            val deg = if (c.turn == 0f) 0f else -c.turn * 180 / Math.PI.toFloat()
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                PillSlider(tr("Rotazione"), deg, -45f, 45f, Modifier.weight(1f), num("%.1f°", deg)) { ed.turnCrop(it) }
                if (c.turn != 0f) { if (!c.fits(d.w.toFloat(), d.h.toFloat())) Chip(tr("Togli gli angoli vuoti")) { ed.cropInside() }; PillButton(Icons.Reset, tr("Raddrizza"), size = 40.dp) { ed.turnCrop(0f) } } } }
        SwitchRow(tr("Ridimensiona anche il disegno"), scale, tr("Tiene le proporzioni e ricalcola i pixel")) { ed.scaleCrop(it) }
    } }

/** In gradi, con un decimale se serve. */
private fun degrees(a: Float): String { val d = (a * 1800 / PI).roundToInt(); return if (d % 10 == 0) "${d / 10}" else num("%.1f", d / 10f) }

/** Un numero con la virgola: mentre si scrive vale ciò che è scritto, poi torna a seguire [value]. */
@Composable
internal fun MeasureField(label: String, value: Float, modifier: Modifier, done: () -> Unit, signed: Boolean = false, digits: Int = 1, unit: String? = null, on: (Float) -> Unit) {
    var t by remember { mutableStateOf<androidx.compose.ui.text.input.TextFieldValue?>(null) }; val s = (if (digits == 2) (value * 100).roundToInt() / 100f else (value * 10).roundToInt() / 10f).let { if (it == it.toInt().toFloat()) "${it.toInt()}" else comma("$it") }
    // Il tocco che apre la casella metterebbe il cursore in mezzo al numero: meglio averlo tutto scelto, pronto da riscrivere.
    var fresh by remember { mutableStateOf(false) }; val focus = androidx.compose.ui.platform.LocalFocusManager.current
    OutlinedTextField(t ?: androidx.compose.ui.text.input.TextFieldValue(s), { n -> val o = t?.text; if (fresh && n.text == o) { fresh = false; return@OutlinedTextField }; fresh = false; val c = n.text.filter { it.isDigit() || it == ',' || it == '.' || signed && it == '-' }.take(8); t = n.copy(text = c); if (o != null && c != o) c.replace(',', '.').toFloatOrNull()?.let(on) },
        modifier.onFocusChanged { if (it.isFocused) fresh = true; if (it.isFocused) t = androidx.compose.ui.text.input.TextFieldValue(s, androidx.compose.ui.text.TextRange(0, s.length)) else if (t != null) { t = null; done() } }, label = { Text(label, maxLines = 1) }, suffix = if (signed || unit != null) { { Text(unit ?: "°") } } else null, singleLine = true, shape = CircleShape,
        keyboardOptions = KeyboardOptions(keyboardType = if (signed) KeyboardType.Text else KeyboardType.Decimal, imeAction = androidx.compose.ui.text.input.ImeAction.Done), keyboardActions = androidx.compose.foundation.text.KeyboardActions { focus.clearFocus() })
}

@Composable
fun NumField(label: String, value: Int, modifier: Modifier, on: (Int) -> Unit) {
    var t by remember { mutableStateOf("$value") }; val cb by rememberUpdatedState(on); if ((t.toIntOrNull() ?: 0) != value && t.isNotEmpty()) t = "$value"
    OutlinedTextField(t, { s -> t = s.filter(Char::isDigit).take(5); t.toIntOrNull()?.takeIf { it > 0 }?.let(cb) }, modifier, label = { Text(label) }, singleLine = true, shape = CircleShape, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
}
