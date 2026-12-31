package com.enricomika.prodraw.ui

import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.selected
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.enricomika.prodraw.tr
import com.enricomika.prodraw.Editor
import com.enricomika.prodraw.engine.V
import com.enricomika.prodraw.io.Palette

/** Un posto: il colore [i] della tavolozza [pal], oppure, con [i] a -1, la tavolozza stessa. */
private data class Spot(val pal: Int, val i: Int = -1)

/** Dove sta ogni cosa nella finestra, anche ciò che lo scorrimento ha portato fuori vista. */
private class Places { val map = HashMap<Spot, Rect>(); var view = Rect.Zero
    fun put(s: Spot, c: LayoutCoordinates) { val o = c.positionInRoot(); map[s] = Rect(o, Size(c.size.width.toFloat(), c.size.height.toFloat())) }
    /** Dove finirebbe ciò che si lascia in [p]: per una tavolozza conta solo l'altezza. */
    fun land(held: Spot, p: Offset, l: List<Palette>): Spot? {
        if (p.x !in view.left..view.right) return null
        if (held.i < 0) return Spot(l.indices.firstOrNull { map[Spot(it)]?.let { r -> p.y < r.center.y } == true } ?: l.size)
        val k = l.indices.firstOrNull { map[Spot(it)]?.let { r -> p.y in r.top..r.bottom } == true } ?: return null
        return Spot(k, l[k].colors.indices.firstOrNull { map[Spot(k, it)]?.let { r -> p.y < r.top || p.y < r.bottom && p.x < r.center.x } == true } ?: l[k].colors.size) } }

/** Una riga nello spazio prima dell'elemento, o dopo se è l'ultimo della fila. */
private fun Modifier.gapMark(before: Boolean, after: Boolean, c: Color) = drawBehind { val w = 3.dp.toPx(); val d = 2.5.dp.toPx()
    if (before) drawLine(c, Offset(-d, w), Offset(-d, size.height - w), w, StrokeCap.Round); if (after) drawLine(c, Offset(size.width + d, w), Offset(size.width + d, size.height - w), w, StrokeCap.Round) }

@Composable
internal fun PaletteTab(ed: Editor, scroll: ScrollState, share: (java.io.File, String) -> Unit) {
    val cur = ed.toShared(ed.tint); val all = ed.palettes; val named = ed.prefs.swatchNames
    val files = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { ed.importPalettes(it) }
    val photo = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { u -> if (u != null) ed.importPalettes(listOf(u)) }
    fun upd(i: Int, f: (Palette) -> Palette) { val l = ed.palettes; if (i in l.indices) ed.updatePalettes(l.mapIndexed { k, p -> if (k == i) f(p) else p }) }
    var rename by remember { mutableStateOf<Spot?>(null) }
    // Tavolozze scelte insieme, per posto: se l'elenco cambia la scelta decade.
    var many by remember { mutableStateOf(false) }; var picked by remember(all.map { it.name }) { mutableStateOf(emptySet<Int>()) }; var sure by remember { mutableStateOf(false) }; val group by rememberUpdatedState(picked)
    fun stop() { many = false; picked = emptySet() }
    /** Ciò che si porta via partendo da [i]: tutte quelle scelte, se è una di loro. */
    fun bunch(i: Int) = if (i in group) group else setOf(i)
    // Ciò che si sposta: un colore o una tavolozza. L'elenco cambia solo quando lo si lascia.
    val places = remember { Places() }; var held by remember { mutableStateOf<Spot?>(null) }; var at by remember { mutableStateOf(Offset.Zero) }; val now by rememberUpdatedState(all)
    val land by remember { derivedStateOf { val p = at; held?.let { places.land(it, p, now) } } }
    val edge = with(LocalDensity.current) { 40.dp.toPx() }
    LaunchedEffect(held != null) { while (held != null) { withFrameNanos { }; val v = places.view; if (v.height < edge * 2.5f || at.x !in v.left..v.right) continue
        val k = if (at.y < v.top + edge) at.y - v.top - edge else if (at.y > v.bottom - edge) at.y - v.bottom + edge else continue; scroll.scrollBy((k / edge).coerceIn(-1.5f, 1.5f) * edge * .22f) } }
    val view = LocalView.current; val away = remember { booleanArrayOf(false) }
    fun drag(s: Spot, p: Offset) { if (away[0]) return; val a = now.getOrNull(s.pal) ?: return
        // Una tavolozza portata fuori dal pannello diventa un file da lasciare in un'altra app.
        if (s.i < 0 && leaves(places.view, p, view)) { val l = bunch(s.pal).sorted().mapNotNull(now::getOrNull).filter { it.colors.isNotEmpty() }; if (l.isNotEmpty()) { away[0] = true; held = null; ed.ghost = null; start(view, ed.bundle(l, paletteShadow(l.flatMap { it.colors }.map(ed::fromShared)))); return } }
        held = s; at = p; ed.ghostTint = a.colors.getOrNull(s.i)?.let(ed::fromShared); ed.ghost = V(p.x, p.y) to if (s.i >= 0) a.label(s.i) else bunch(s.pal).size.let { if (it > 1) tr("%1 tavolozze", it) else a.name.ifBlank { tr("Tavolozza") } } }
    fun drop(ok: Boolean) { val h = held; val l = land; held = null; ed.ghost = null; ed.ghostTint = null; if (away[0]) { away[0] = false; return }; if (!ok || h == null || l == null) return
        if (h.i < 0) { val g = bunch(h.pal); if (g.size > 1) ed.movePalettes(g, l.pal) else ed.movePalette(h.pal, l.pal); stop() } else ed.moveSwatch(h.pal, h.i, l.pal, l.i) }
    DisposableEffect(Unit) { onDispose { ed.ghost = null; ed.ghostTint = null } }

    Column(Modifier.fillMaxWidth().onGloballyPositioned { c -> places.view = c.parentLayoutCoordinates?.boundsInRoot() ?: c.boundsInRoot() }, Arrangement.spacedBy(10.dp)) {
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Chip(tr("Nuova"), icon = Icons.Plus) { ed.updatePalettes(listOf(Palette(tr("Nuova"), listOf(cur))) + ed.palettes) }
            Chip(tr("Da file"), icon = Icons.Save) { files.launch(arrayOf("*/*")) }
            Chip(tr("Da una foto"), icon = Icons.Image) { photo.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
            Chip(tr("Dalla fotocamera"), icon = Icons.Camera) { ed.takePhoto(true) }
            Chip(tr("Con i nomi"), named, Icons.Text) { ed.prefs = ed.prefs.copy(swatchNames = !named) }
            if (all.size > 1) Chip(tr("Scegli"), many, Icons.Check) { if (many) stop() else many = true } }
        if (many) { val some = picked.isNotEmpty()
            Row(verticalAlignment = Alignment.CenterVertically) { Text(if (!some) tr("Tocca le tavolozze da scegliere") else if (picked.size == 1) tr("1 scelta") else tr("%1 scelte", picked.size), Modifier.weight(1f).padding(start = 6.dp), fontSize = 13.sp, color = skin.dim); if (picked.size < all.size) Chip(tr("Tutte")) { picked = all.indices.toSet() } }
            if (some) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { val l = picked.sorted().mapNotNull(all::getOrNull)
                Chip(tr("Condividi"), icon = Icons.Share, enabled = l.any { it.colors.isNotEmpty() }) { ed.exportPalettes(l.filter { it.colors.isNotEmpty() }, share) }; Chip(tr("Elimina"), icon = Icons.Trash, danger = true) { sure = true } } }
        if (sure) Sure(if (picked.size == 1) tr("Eliminare la tavolozza?") else tr("Eliminare %1 tavolozze?", picked.size), tr("Non si potranno recuperare."), tr("Elimina"), { sure = false }) { val g = picked; stop(); ed.updatePalettes(ed.palettes.filterIndexed { k, _ -> k !in g }) }
        all.forEachIndexed { i, p -> key(i) { val me = Spot(i); val l = land; val moving = held; val pal = moving != null && moving.i < 0; var menu by remember { mutableStateOf(false) }
            val line = skin.accent; val top = pal && l?.pal == i; val end = pal && l?.pal == all.size && i == all.lastIndex
            Column(Modifier.fillMaxWidth().onGloballyPositioned { places.put(me, it) }.alpha(if (pal && i in bunch(moving!!.pal)) .4f else 1f)
                .drawBehind { val w = 3.dp.toPx(); val d = 5.dp.toPx(); if (top) drawLine(line, Offset(w * 3, -d), Offset(size.width - w * 3, -d), w, StrokeCap.Round); if (end) drawLine(line, Offset(w * 3, size.height + d), Offset(size.width - w * 3, size.height + d), w, StrokeCap.Round) }
                .clip(RoundedCornerShape(18.dp)).background(skin.raised).border(if (i in picked || !pal && moving != null && l?.pal == i && moving.pal != i) 1.5.dp else 0.dp, if (i in picked || !pal && moving != null && l?.pal == i && moving.pal != i) line else Color.Transparent, RoundedCornerShape(18.dp)).padding(10.dp), Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    run { var o by remember { mutableStateOf(Offset.Zero) }
                        Box(Modifier.onGloballyPositioned { o = it.positionInRoot() }.pointerInput(i) { detectDragGestures(onDragStart = { drag(me, o + it) }, onDragEnd = { drop(true) }, onDragCancel = { drop(false) }) { c, _ -> c.consume(); drag(me, o + c.position) } }.size(26.dp, 34.dp), Alignment.CenterStart) { Icon(Icons.Grip, null, Modifier.size(18.dp), tint = skin.dim) } }
                    var typed by remember(i) { mutableStateOf<String?>(null) }; BasicTextField(typed ?: com.enricomika.prodraw.brush.shown(p.name), { n -> typed = n; upd(i) { it.copy(name = n) } }, Modifier.weight(1f).padding(start = 4.dp), textStyle = TextStyle(color = skin.text, fontSize = 15.sp), singleLine = true, cursorBrush = SolidColor(skin.accent))
                    if (many) PillButton(Icons.Check, tr("Scegli “%1”", com.enricomika.prodraw.brush.shown(p.name)), i in picked, size = 34.dp) { picked = if (i in picked) picked - i else picked + i }
                    else {
                    PillButton(Icons.Pin, if (p.main) tr("Non mostrarla nelle altre schede") else tr("Mostrala in tutte le schede"), p.main, size = 34.dp) { ed.choosePalette(i) }
                    PillButton(Icons.Plus, tr("Aggiungi il colore attuale"), size = 34.dp) { if (cur !in p.colors) upd(i) { it.plus(cur) } }
                    Box { PillButton(Icons.More, tr("Altro su “%1”", com.enricomika.prodraw.brush.shown(p.name)), size = 34.dp) { menu = true }
                        DropdownMenu(menu, { menu = false }, shape = RoundedCornerShape(24.dp)) { Column(Modifier.padding(horizontal = 8.dp).widthIn(min = 210.dp)) {
                            if (i > 0) MenuRow(Icons.Up, tr("Sposta su")) { menu = false; ed.movePalette(i, i - 1) }; if (i < all.lastIndex) MenuRow(Icons.Down, tr("Sposta giù")) { menu = false; ed.movePalette(i, i + 2) }; MenuRow(Icons.Copy, tr("Duplica")) { menu = false; ed.copyPalette(i) }; MenuRow(Icons.Share, tr("Condividi")) { menu = false; ed.exportPalettes(listOf(p), share) }
                            MenuRow(Icons.Trash, tr("Elimina"), danger = true) { menu = false; ed.updatePalettes(ed.palettes.filterIndexed { k, _ -> k != i }) } } } } } }
                val swatch = @Composable { k: Int, m: Modifier -> Swatch(ed, p, k, named, cur, m, moving == Spot(i, k), moving != null && !pal && l == Spot(i, k), moving != null && !pal && l == Spot(i, k + 1) && k == p.colors.lastIndex,
                    { places.put(Spot(i, k), it) }, { drag(Spot(i, k), it) }, ::drop, { upd(i) { it.swap(k, cur) } }, { rename = Spot(i, k) }, { upd(i) { it.rename(k, "") } }, { upd(i) { it.minus(k) } }) }
                if (named) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp), maxItemsInEachRow = 3) { for (k in p.colors.indices) swatch(k, Modifier.weight(1f)); repeat((3 - p.colors.size % 3) % 3) { Box(Modifier.weight(1f)) } }
                else FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) { for (k in p.colors.indices) swatch(k, Modifier) }
                if (p.colors.isEmpty()) Text(tr("Vuota: aggiungi un colore con +, o trascinane qui uno da un'altra tavolozza."), Modifier.padding(horizontal = 4.dp), fontSize = 12.sp, color = skin.dim)
            }
        } }
        Text(tr("Tieni premuto un colore per sostituirlo, rinominarlo o toglierlo; senza alzare il dito lo sposti, anche in un'altra tavolozza. Trascinato subito di lato, fino al disegno, riempie: se ti fermi sulla tela, spostandoti di lato regoli la soglia. Con la puntina una tavolozza si vede anche nelle altre schede. Dalla maniglia ☰ una tavolozza si riordina, o si porta fuori dal pannello per lasciarla in un'altra app; con Scegli se ne portano via più d'una, in un file solo. Si aprono file .aco, .ase, .gpl, .act, .swatches, elenchi di codici esadecimali e immagini."), fontSize = 12.sp, color = skin.dim)
    }
    rename?.let { s -> val p = all.getOrNull(s.pal); if (p == null || s.i !in p.colors.indices) rename = null else NameDialog(tr("Nome del colore"), p.label(s.i), { rename = null }) { n -> upd(s.pal) { if (n == it.label(s.i)) it else it.rename(s.i, n) } } }
}

/** I primi colori, da mostrare sotto il dito. */
private fun paletteShadow(l: List<Int>): android.graphics.Bitmap { val n = l.size.coerceIn(1, 20); val cols = kotlin.math.ceil(kotlin.math.sqrt(n * 1.6f)).toInt(); val rows = (n + cols - 1) / cols; val b = android.graphics.Bitmap.createBitmap(cols * 40 + 8, rows * 40 + 8, android.graphics.Bitmap.Config.ARGB_8888)
    val c = android.graphics.Canvas(b); val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG); for (i in 0 until n) { p.color = l[i]; val x = 8f + i % cols * 40; val y = 8f + i / cols * 40; c.drawRoundRect(x, y, x + 32, y + 32, 9f, 9f, p) }; return b }

/** Un colore della tavolozza [p]: un quadretto, o una scheda con il nome. */
@Composable
private fun Swatch(ed: Editor, p: Palette, k: Int, named: Boolean, cur: Int, modifier: Modifier, going: Boolean, before: Boolean, after: Boolean, place: (LayoutCoordinates) -> Unit, drag: (Offset) -> Unit, drop: (Boolean) -> Unit, swap: () -> Unit, rename: () -> Unit, auto: () -> Unit, drop1: () -> Unit) {
    val c = p.colors[k]; val here = ed.fromShared(c); val on = c == cur; var menu by remember { mutableStateOf(false) }; val shape = RoundedCornerShape(if (named) 14.dp else 10.dp); val label = p.label(k)
    Box(modifier) {
        val m = Modifier.onGloballyPositioned(place).gapMark(before, after, skin.accent).holdDrag(k, { menu = true }, { menu = false }, drag, drop).swatch(ed, here).alpha(if (going) .35f else 1f)
        // Il menu e gli spostamenti, che col dito chiedono di tenere premuto e trascinare.
        val moves = listOf(act(tr("Altro su questo colore")) { menu = true }, act(tr("Sposta prima")) { ed.moveSwatch(ed.palettes.indexOf(p), k, ed.palettes.indexOf(p), k - 1) }.takeIf { k > 0 }, act(tr("Sposta dopo")) { ed.moveSwatch(ed.palettes.indexOf(p), k, ed.palettes.indexOf(p), k + 2) }.takeIf { k < p.colors.lastIndex }).filterNotNull()
        val edge = Modifier.border(if (on) 2.dp else 1.dp, if (on) skin.accent else skin.line, shape)
        if (named) Column(m.fillMaxWidth().clip(shape).background(skin.pill).then(edge).clickable { ed.tellTint(here) }.semantics { chosen(on); customActions = moves }) { Box(Modifier.fillMaxWidth().height(44.dp).background(LocalPaint.current(here)))
            Text(label, Modifier.fillMaxWidth().height(tall(34.dp)).padding(horizontal = 8.dp, vertical = 3.dp), fontSize = 11.sp, lineHeight = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis) }
        else Box(m.size(32.dp).clip(shape).background(LocalPaint.current(here)).then(edge).clickable { ed.tellTint(here) }.semantics { contentDescription = label; chosen(on); customActions = moves })
        DropdownMenu(menu, { menu = false }, shape = RoundedCornerShape(24.dp)) { Column(Modifier.padding(horizontal = 8.dp).widthIn(min = 230.dp, max = 300.dp)) { fun go(f: () -> Unit) { menu = false; f() }
            Label("$label · #%06X".format(c and 0xFFFFFF)); MenuRow(Icons.Swap, tr("Sostituisci con il colore attuale")) { go(swap) }; MenuRow(Icons.Pencil, tr("Rinomina")) { go(rename) }
            if (p.given(k).isNotEmpty()) MenuRow(Icons.Reset, tr("Rimetti il nome automatico")) { go(auto) }; MenuRow(Icons.Trash, tr("Togli dalla tavolozza"), danger = true) { go(drop1) } } }
    }
}
