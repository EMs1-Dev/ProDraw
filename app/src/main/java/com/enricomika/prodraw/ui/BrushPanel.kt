package com.enricomika.prodraw.ui

import com.enricomika.prodraw.trc
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.customActions
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.enricomika.prodraw.tr
import com.enricomika.prodraw.Editor
import com.enricomika.prodraw.Panel
import com.enricomika.prodraw.brush.Brush
import com.enricomika.prodraw.brush.Defaults
import com.enricomika.prodraw.brush.MINE
import com.enricomika.prodraw.brush.shown
import com.enricomika.prodraw.brush.title
import com.enricomika.prodraw.engine.Tool

private const val RECENT = "Recenti"
private const val BIN = "Cestino"
private const val MAIN = "ProDraw"
private enum class Ask { NONE, SET_ICON, SET_NAME, SET_NEW, SET_DROP, SHELF_NEW, SHELF_NAME, SHELF_DROP, BIN_EMPTY }
/** Pennelli da portare altrove; [whole]: è una raccolta intera, che tiene il suo nome. */
private class Move(val list: List<Brush>, val copy: Boolean, val whole: Boolean)

/** Dove finirebbe ciò che si trascina: prima di un elemento, in fondo all'elenco, o dentro una raccolta. */
private data class Landing(val before: String? = null, val last: Boolean = false, val into: String? = null)
private const val SET = "raccolta:"
/** La riga che mostra dove cadrà un elemento: nello spazio sopra di lui, o sotto se è l'ultimo. */
private fun Modifier.mark(above: Boolean, below: Boolean, c: Color) = drawBehind { val w = 3.dp.toPx(); if (above) drawLine(c, Offset(w * 2, -w), Offset(size.width - w * 2, -w), w, StrokeCap.Round); if (below) drawLine(c, Offset(w * 2, size.height + w), Offset(size.width - w * 2, size.height + w), w, StrokeCap.Round) }

@Composable
internal fun Sure(title: String, text: String, ok: String, close: () -> Unit, on: () -> Unit) = AlertDialog(close, { TextButton({ close(); on() }) { Text(ok, color = skin.danger) } }, dismissButton = { TextButton(close) { Text(trc("finestra", "Annulla")) } }, title = { Text(title) }, text = { Text(text) })

@Composable
fun BrushPanel(ed: Editor, modifier: Modifier, share: (java.io.File, String) -> Unit) {
    val cur = ed.brush; remember(ed.tool) { ed.shelf = cur.shelf; 0 }; val sets = listOf(RECENT) + ed.brushSets + (if (ed.bin.isEmpty()) emptyList() else listOf(BIN))
    var ask by remember { mutableStateOf(Ask.NONE) }; var query by remember { mutableStateOf<String?>(null) }; var moving by remember { mutableStateOf<Move?>(null) }; var shelves by remember { mutableStateOf(false) }
    var set by rememberSaveable(ed.tool) { mutableStateOf(cur.category) }; if (set !in sets) set = ed.brushSets.let { if (MINE in it) MINE else it.firstOrNull() ?: RECENT }
    val listed = set != RECENT && set != BIN; val mine = listed && (ed.shelf.isNotEmpty() || set !in Defaults.sets)
    val files = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { ed.importBrushes(it) { n -> set = n } }
    fun edit(b: Brush) { ed.editing = b; ed.panel = Panel.STUDIO }
    val search = query?.trim().orEmpty(); val list = if (search.isNotEmpty()) ed.findBrushes(search) else if (set == RECENT) ed.lately else ed.brushesOf(set)
    // Pennelli scelti insieme: si comincia dal menu o scorrendo un pennello verso destra.
    var many by remember(ed.tool) { mutableStateOf(false) }; var picked by remember(set, ed.shelf, search.isEmpty()) { mutableStateOf(emptySet<String>()) }; val picks = list.filter { it.id in picked }; val picking = many || picks.isNotEmpty()
    fun pick(b: Brush) { picked = if (b.id in picked) picked - b.id else picked + b.id; if (picked.isEmpty()) many = false }
    // Ciò che si trascina: dei pennelli, oppure una raccolta.
    var held by remember { mutableStateOf<Any?>(null) }; var at by remember { mutableStateOf(Offset.Zero) }; val left = rememberLazyListState().let { remember(it) { Shelfed(it) } }; val right = rememberLazyListState().let { remember(it) { Shelfed(it) } }; val own = listed && search.isEmpty()
    val land by remember(own, set, search.isEmpty()) { derivedStateOf { val h = held; val p = at
        if (h is String) { val k = left.after(p) { it is String && it.startsWith(SET) && it != SET + RECENT && it != SET + BIN && it != SET + h } as String?; Landing(k?.removePrefix(SET), k == null) }
        else if (h !is List<*>) null
        else if (search.isEmpty() && left.has(p)) (left.under(p) as? String)?.removePrefix(SET)?.takeIf { it != RECENT && it != BIN && it != set }?.let { Landing(into = it) }
        else if (own && right.area.contains(p)) { val ids = h.map { (it as Brush).id }; val k = right.after(p) { it is String && it !in ids } as String?; Landing(k, k == null) } else null } }
    val edge = with(androidx.compose.ui.platform.LocalDensity.current) { 40.dp.toPx() }; LaunchedEffect(held != null) { while (held != null) { withFrameNanos { }; if (held is String || left.has(at)) left.creep(at, edge) else right.creep(at, edge) } }
    // Portati fuori dal pannello, i pennelli diventano un file da lasciare in un'altra app.
    val view = androidx.compose.ui.platform.LocalView.current; val box = remember { arrayOf(androidx.compose.ui.geometry.Rect.Zero) }; val away = remember { booleanArrayOf(false) }
    fun drag(what: Any, name: String, p: Offset) { if (away[0]) return
        if (what is List<*> && leaves(box[0], p, view)) { away[0] = true; held = null; ed.ghost = null; val l = what.map { it as Brush }; start(view, ed.parcel(l, brushShadow(l[0]))); return }
        held = what; at = p; ed.ghost = com.enricomika.prodraw.engine.V(p.x, p.y) to name }
    fun drop(ok: Boolean) { val h = held; val l = land; held = null; ed.ghost = null; if (away[0]) { away[0] = false; return }; if (!ok || l == null) return
        if (h is String) ed.moveSet(h, l.before) else if (h is List<*>) { val b = h.map { it as Brush }; if (l.into != null) ed.dropBrushes(b, l.into) else ed.moveBrushes(b.map { it.id }.toSet(), set, l.before); picked = emptySet(); many = false } }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { ed.ghost = null } }
    PanelCard(modifier.onGloballyPositioned { box[0] = it.boundsInRoot() }, if (ed.cloning) tr("Clona con") else when (ed.tool) { Tool.BRUSH -> tr("Pennelli"); Tool.SMUDGE -> tr("Sfuma con"); else -> tr("Cancella con") }, trailing = {
        PillButton(Icons.Search, tr("Cerca un pennello"), query != null, size = 38.dp) { query = if (query == null) "" else null }
        PillButton(Icons.Save, tr("Importa pennelli da file"), size = 38.dp) { files.launch(arrayOf("*/*")) }
        PillButton(Icons.Plus, tr("Nuovo pennello"), size = 38.dp) { edit(ed.newBrush(if (mine) set else MINE)) }
        PillButton(Icons.Pencil, tr("Modifica pennello"), size = 38.dp) { edit(cur) } }) {
        val find = remember { FocusRequester() }
        if (query != null) { OutlinedTextField(query!!, { query = it }, Modifier.fillMaxWidth().focusRequester(find), placeholder = { Text(tr("Nome o categoria")) }, singleLine = true, shape = CircleShape, leadingIcon = { Icon(Icons.Search, null, Modifier.size(20.dp)) }); LaunchedEffect(Unit) { runCatching { find.requestFocus() } } }
        Row(Modifier.weight(1f, false), Arrangement.spacedBy(10.dp)) {
            if (search.isEmpty()) LazyColumn(Modifier.width(broad(126.dp)).onGloballyPositioned { left.area = it.boundsInRoot() }, left.list, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                item { Box {
                    Row(Modifier.fillMaxWidth().height(tall(40.dp)).clip(CircleShape).background(skin.raised).clickable(role = Role.Button, onClickLabel = tr("Scegli la libreria")) { shelves = true }.padding(start = 12.dp, end = 8.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) { Text(ed.shelf.ifEmpty { MAIN }, Modifier.weight(1f), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis); Icon(Icons.Down, tr("Librerie di pennelli"), Modifier.size(16.dp)) }
                    DropdownMenu(shelves, { shelves = false }, shape = RoundedCornerShape(24.dp)) { Column(Modifier.padding(horizontal = 8.dp).widthIn(min = 220.dp, max = 300.dp)) { fun go(f: () -> Unit) { shelves = false; f() }
                        for (s in listOf("") + ed.shelves) key(s) { Row(verticalAlignment = Alignment.CenterVertically) { Box(Modifier.weight(1f)) { MenuRow(if (s == ed.shelf) Icons.Check else Icons.Book, s.ifEmpty { MAIN }) { go { ed.shelf = s; set = ed.brushSets.firstOrNull() ?: RECENT } } }
                            if (s.isNotEmpty() && ed.shelves.size > 1) Box(Modifier.pointerInput(s) { var y = 0f; val h = size.height.toFloat(); detectVerticalDragGestures(onDragStart = { y = 0f }) { c, d -> c.consume(); y += d; if (y > h * .6f) { ed.moveShelf(s, 1); y -= h } else if (y < -h * .6f) { ed.moveShelf(s, -1); y += h } } }.semantics { contentDescription = tr("Ordine di “%1”", shown(s)); customActions = listOf(act(tr("Sposta su")) { ed.moveShelf(s, -1) }, act(tr("Sposta giù")) { ed.moveShelf(s, 1) }) }.size(36.dp, 42.dp), Alignment.Center) { Icon(Icons.Grip, null, Modifier.size(18.dp), tint = skin.dim) } } }
                        MenuRow(Icons.Plus, tr("Nuova libreria")) { go { ask = Ask.SHELF_NEW } }; MenuRow(Icons.Copy, tr("Duplica questa")) { go { ed.copyShelf() } }; MenuRow(Icons.Share, tr("Condividi questa")) { go { ed.exportShelf(share) } }
                        if (ed.shelf.isNotEmpty()) { MenuRow(Icons.Pencil, tr("Rinomina questa")) { go { ask = Ask.SHELF_NAME } }; MenuRow(Icons.Trash, tr("Elimina questa"), danger = true) { go { ask = Ask.SHELF_DROP } } } } } } }
                items(sets, key = { SET + it }) { s -> val fixed = s == RECENT || s == BIN; val on = s == set; val into = land?.into == s; val l = land.takeIf { held is String }; val c = if (on) skin.accent else skin.text
                    Row((if (fixed) Modifier else Modifier.holdDrag(s, {}, {}, { drag(s, s, it) }, ::drop)).fillMaxWidth().height(tall(40.dp)).alpha(if (held == s) .4f else 1f).mark(l?.before == s, l?.last == true && s == ed.brushSets.lastOrNull { it != held }, skin.accent).clip(CircleShape).background(if (on) skin.accent.copy(alpha = .24f) else Color.Transparent)
                        .border(if (into) 2.dp else 0.dp, if (into) skin.accent else Color.Transparent, CircleShape).clickable(role = Role.Tab) { set = s }.semantics { selected = on; if (!fixed) customActions = ed.brushSets.let { l -> val i = l.indexOf(s); listOfNotNull(act(tr("Sposta su")) { ed.moveSet(s, l[i - 1]) }.takeIf { i > 0 }, act(tr("Sposta giù")) { ed.moveSet(s, l.getOrNull(i + 2)) }.takeIf { i in 0 until l.lastIndex }) } }.padding(start = 10.dp, end = 8.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                        Icon(if (s == RECENT) Icons.Reset else if (s == BIN) Icons.Trash else Glyphs.of(ed.iconOf(s), s), null, Modifier.size(16.dp), tint = if (on) skin.accent else skin.dim); Text(shown(s), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, color = c) } }
                item { Row(Modifier.fillMaxWidth().height(tall(40.dp)).clip(CircleShape).clickable(onClickLabel = tr("Nuova raccolta"), role = Role.Button) { ask = Ask.SET_NEW }.padding(horizontal = 10.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) { Icon(Icons.Plus, null, Modifier.size(16.dp), tint = skin.dim); Text(tr("Raccolta"), fontSize = 13.sp, color = skin.dim) } } }
            if (set == BIN && search.isEmpty()) { BinList(ed, Modifier.weight(1f)) { ask = Ask.BIN_EMPTY }; return@Row }
            LazyColumn(Modifier.weight(1f).onGloballyPositioned { right.area = it.boundsInRoot() }, right.list, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items(list, key = { it.id }) { b -> val on = b.id == cur.id; var menu by remember { mutableStateOf(false) }; val sel = b.id in picked; val going = (held as? List<*>)?.any { (it as Brush).id == b.id } == true; val l = land.takeIf { held is List<*> }
                    val bunch = { if (sel) picks else listOf(b) }
                    Column(Modifier.holdDrag(b.id, { if (!picking) menu = true }, { menu = false }, { p -> bunch().let { drag(it, if (it.size == 1) b.title else tr("%1 pennelli", it.size), p) } }, ::drop)
                        .pointerInput(b.id, picked, many) { var sum = 0f; detectHorizontalDragGestures(onDragStart = { sum = 0f }, onDragEnd = { if (sum > 36.dp.toPx()) pick(b) }) { c, d -> sum += d; c.consume() } }
                        .fillMaxWidth().alpha(if (going) .4f else 1f).mark(l?.before == b.id, l?.last == true && b.id == list.lastOrNull()?.id, skin.accent).clip(RoundedCornerShape(18.dp)).background(if (on) skin.accent.copy(alpha = .22f) else skin.raised).border(if (on || sel) 1.5.dp else 0.dp, if (on || sel) skin.accent else Color.Transparent, RoundedCornerShape(18.dp))
                        .clickable(role = Role.Button, onClickLabel = if (picking) tr("Scegli") else if (on) tr("Modifica") else tr("Usa")) { if (picking) pick(b) else if (on) edit(b) else ed.chooseBrush(b) }
                        .semantics { chosen(on || sel); val i = list.indexOf(b); customActions = listOfNotNull(act(tr("Altro")) { menu = true }, act(tr("Scegli insieme ad altri")) { pick(b) }, act(tr("Sposta su")) { ed.moveBrushes(setOf(b.id), set, list[i - 1].id) }.takeIf { own && i > 0 }, act(tr("Sposta giù")) { ed.moveBrushes(setOf(b.id), set, list.getOrNull(i + 2)?.id) }.takeIf { own && i in 0 until list.lastIndex }) }.padding(start = 12.dp, end = 6.dp, top = 5.dp, bottom = 7.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) { if (picking) Icon(if (sel) Icons.Check else Icons.Clear, if (sel) tr("Scelto") else tr("Non scelto"), Modifier.size(16.dp).alpha(if (sel) 1f else 0f), tint = skin.accent); if (b.id in ed.pinned) Icon(Icons.Pin, tr("Fissato"), Modifier.size(14.dp), tint = skin.accent)
                            Text(b.title, Modifier.weight(1f), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis); val note = if (search.isNotEmpty() || set == RECENT) shown(b.category) else if (b.dual != null) tr("doppio") else ""; if (note.isNotEmpty()) Text(note, fontSize = 11.sp, color = skin.dim, maxLines = 1)
                            Box { PillButton(Icons.More, tr("Altro su %1", b.title), size = 32.dp) { menu = true }; BrushMenu(ed, b, menu, set == RECENT, { menu = false }, ::edit, { moving = Move(listOf(b), it, false) }, share) { many = true; pick(b) } } }
                        StrokePreview(ed, b, Modifier.fillMaxWidth().height(46.dp)) } }
                if (list.isEmpty()) item { Text(if (search.isNotEmpty()) tr("Nessun pennello con questo nome.") else if (set == RECENT) tr("Qui compaiono gli ultimi pennelli usati. Con ⋯ se ne può fissare uno in cima.") else tr("Qui trovi i pennelli creati da te. Usa + per farne uno, copiane uno dalle altre raccolte con ⋯, oppure importane da file: .abr di Photoshop, .brush e .brushset, .probrush di ProDraw, o un'immagine da usare come punta."), Modifier.padding(8.dp), fontSize = 13.sp, color = skin.dim) }
                if (search.isEmpty() && set == RECENT && ed.recent.isNotEmpty()) item { Chip(tr("Svuota i recenti"), icon = Icons.Clear) { ed.clearRecent() } }
                if (search.isEmpty() && listed && !picking) item { FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Chip(tr("Icona"), icon = Glyphs.of(ed.iconOf(set), set)) { ask = Ask.SET_ICON }
                    if (mine && list.isNotEmpty()) Chip(tr("Condividi tutti"), icon = Icons.Share) { ed.exportBrushes(list, if (set == MINE) tr("Pennelli ProDraw") else shown(set), share) }
                    if (list.isNotEmpty() && ed.shelves.isNotEmpty()) { if (mine) Chip(tr("Sposta la raccolta"), icon = Icons.Folder) { moving = Move(list, false, true) }; Chip(tr("Copia la raccolta"), icon = Icons.Copy) { moving = Move(list, true, true) } }
                    if (mine && (set != MINE || ed.shelf.isNotEmpty())) { Chip(tr("Rinomina"), icon = Icons.Pencil) { ask = Ask.SET_NAME }; Chip(tr("Elimina la raccolta"), icon = Icons.Trash, danger = true) { if (list.isEmpty()) ed.removeSet(set) else ask = Ask.SET_DROP } } } }
            }
        }
        if (picking) { val some = picks.isNotEmpty(); fun done() { picked = emptySet(); many = false }
            Row(verticalAlignment = Alignment.CenterVertically) { Text(if (picks.size == 1) tr("1 scelto") else if (some) tr("%1 scelti", picks.size) else tr("Tocca i pennelli da scegliere"), Modifier.weight(1f).padding(start = 6.dp), fontSize = 13.sp, color = skin.dim); if (picks.size < list.size) Chip(tr("Tutti")) { picked = list.map { it.id }.toSet() }; Box(Modifier.width(6.dp)); PillButton(Icons.Close, tr("Smetti di scegliere"), size = 38.dp) { done() } }
            Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp)) {
                if (picks.any { it.custom }) Chip(tr("Sposta in…"), icon = Icons.Folder) { moving = Move(picks.filter { it.custom }, false, false) }; Chip(tr("Copia in…"), icon = Icons.Folder, enabled = some) { moving = Move(picks, true, false) }; Chip(tr("Duplica"), icon = Icons.Copy, enabled = some) { ed.twins(picks); done() }
                Chip(tr("Condividi"), icon = Icons.Share, enabled = some) { ed.exportBrushes(picks, if (picks.size == 1) picks[0].name else tr("%1 pennelli", picks.size), share) }; if (picks.any { it.custom }) Chip(tr("Elimina"), icon = Icons.Trash, danger = true) { ed.removeBrushes(picks); done() } } }
        else if (set == BIN || androidx.compose.ui.platform.LocalDensity.current.fontScale < Hints.LARGE) Text(if (set == BIN) tr("I pennelli eliminati restano qui %1 giorni.", com.enricomika.prodraw.io.Binned.DAYS) else tr("Tocca di nuovo il pennello scelto per modificarlo. Tienilo premuto e trascinalo per spostarlo, anche in un'altra app; scorri verso destra per sceglierne più d'uno."), fontSize = 12.sp, color = skin.dim)
        val done = { ask = Ask.NONE }
        when (ask) { Ask.NONE -> {}
            Ask.SET_ICON -> AlertDialog(done, { TextButton(done) { Text(tr("Chiudi")) } }, title = { Text(tr("Icona di “%1”", shown(set))) }, text = { val s = Glyphs.of(ed.iconOf(set), set); FlowRow(Modifier.verticalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) { for ((n, g) in Glyphs.all) PillButton(g, n.replaceFirstChar { it.uppercase() }, g === s, size = 46.dp) { ed.chooseIcon(set, n); done() } } })
            Ask.SET_NAME -> NameDialog(tr("Nome della raccolta"), set, done) { n -> ed.renameSet(set, n); set = n.trim() }
            Ask.SET_NEW -> NameDialog(tr("Nuova raccolta"), "", done) { n -> set = ed.addSet(n) }
            Ask.SET_DROP -> Sure(tr("Eliminare “%1”?", shown(set)), tr("I suoi pennelli vanno nel cestino, da cui si possono recuperare. I disegni già fatti non cambiano."), tr("Elimina"), done) { ed.removeSet(set) }
            Ask.SHELF_NEW -> NameDialog(tr("Nuova libreria"), "", done) { n -> ed.addShelf(n); set = MINE }
            Ask.SHELF_NAME -> NameDialog(tr("Nome della libreria"), ed.shelf, done) { n -> ed.renameShelf(n) }
            Ask.SHELF_DROP -> Sure(tr("Eliminare la libreria “%1”?", ed.shelf), tr("Tutti i suoi pennelli vanno nel cestino, da cui si possono recuperare."), tr("Elimina"), done) { ed.dropShelf() }
            Ask.BIN_EMPTY -> Sure(tr("Svuotare il cestino?"), tr("I pennelli eliminati non si potranno più recuperare."), tr("Svuota"), done) { ed.shred(ed.bin.map { it.brush }) } }
        moving?.let { m -> MoveDialog(ed, m) { if (it) { picked = emptySet(); many = false }; moving = null } }
    }
}

@Composable
private fun BrushMenu(ed: Editor, b: Brush, open: Boolean, recent: Boolean, close: () -> Unit, edit: (Brush) -> Unit, move: (Boolean) -> Unit, share: (java.io.File, String) -> Unit, choose: () -> Unit) = DropdownMenu(open, close, shape = RoundedCornerShape(24.dp)) {
    Column(Modifier.padding(horizontal = 8.dp).widthIn(min = 210.dp)) { fun go(f: () -> Unit) { close(); f() }; val pinned = b.id in ed.pinned
        MenuRow(Icons.Pencil, tr("Modifica")) { go { edit(b) } }; MenuRow(Icons.Copy, tr("Duplica")) { go { ed.saveBrush(ed.twin(b)); ed.message = tr("La copia è in “%1”", shown(ed.twin(b).category)) } }
        MenuRow(Icons.Pin, if (pinned) tr("Non fissare più") else tr("Fissa tra i recenti")) { go { ed.pin(b.id) } }; if (recent) MenuRow(Icons.Minus, tr("Togli dai recenti")) { go { ed.forget(b.id) } }
        if (b.custom) MenuRow(Icons.Folder, tr("Sposta in…")) { go { move(false) } }; MenuRow(Icons.Folder, tr("Copia in…")) { go { move(true) } }
        MenuRow(Icons.Share, tr("Condividi")) { go { ed.exportBrushes(listOf(b), b.title, share) } }; MenuRow(Icons.Pick, tr("Scegli più pennelli")) { go(choose) }
        if (b.custom) MenuRow(Icons.Trash, tr("Elimina"), danger = true) { go { ed.removeBrush(b); ed.message = tr("“%1” è nel cestino dei pennelli", b.title) } } }
}

/** Dove portare un pennello o una raccolta: libreria, e raccolta esistente o nuova. */
@Composable
private fun MoveDialog(ed: Editor, m: Move, end: (Boolean) -> Unit) { val close = { end(false) }; val here = m.list.firstOrNull()?.shelf ?: ""
    var shelf by remember { mutableStateOf(if (m.whole) (listOf("") + ed.shelves).first { it != here } else here) }; val sets = ed.setsOf(shelf).filter { shelf.isNotEmpty() || it !in Defaults.sets }
    var set by remember(shelf) { mutableStateOf(sets.firstOrNull() ?: MINE) }; var fresh by remember { mutableStateOf("") }
    val what = m.list.singleOrNull()?.takeIf { !m.whole }?.let { "“${it.title}”" } ?: if (m.whole) "“${shown(m.list.first().category)}”" else tr("%1 pennelli", m.list.size)
    AlertDialog(close, { TextButton({ ed.placeBrushes(m.list, shelf, if (m.whole) null else fresh.ifBlank { set }, m.copy); end(true) }) { Text(if (m.copy) tr("Copia") else tr("Sposta")) } }, dismissButton = { TextButton(close) { Text(trc("finestra", "Annulla")) } }, title = { Text((if (m.copy) tr("Copia ") else tr("Sposta ")) + what) }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (ed.shelves.isNotEmpty()) { Label(tr("Libreria")); FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { for (s in listOf("") + ed.shelves) if (!m.whole || s != here) Chip(s.ifEmpty { MAIN }, s == shelf) { shelf = s } } }
            if (!m.whole) { Label(tr("Raccolta")); FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { for (s in sets) Chip(shown(s), fresh.isBlank() && s == set) { set = s; fresh = "" } }
                OutlinedTextField(fresh, { fresh = it }, Modifier.fillMaxWidth(), label = { Text(tr("Oppure una nuova")) }, singleLine = true, shape = CircleShape) } } })
}

@Composable
private fun BinList(ed: Editor, modifier: Modifier, empty: () -> Unit) = LazyColumn(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
    items(ed.bin, key = { it.brush.id }) { x -> val b = x.brush; Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(skin.raised).padding(start = 12.dp, end = 6.dp, top = 5.dp, bottom = 7.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Text(b.title, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis); Text(x.left().let { if (it == 1) tr("ancora un giorno") else tr("ancora %1 giorni", it) }, fontSize = 11.sp, color = skin.dim) }
            PillButton(Icons.Reset, tr("Recupera %1", b.title), size = 32.dp) { ed.restore(listOf(b)) }; PillButton(Icons.Trash, tr("Elimina %1 per sempre", b.title), size = 32.dp, tint = skin.danger) { ed.shred(listOf(b)) } }
        StrokePreview(ed, b, Modifier.fillMaxWidth().height(40.dp)) } }
    item { FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { Chip(tr("Recupera tutti"), icon = Icons.Reset) { ed.restore(ed.bin.map { it.brush }) }; Chip(tr("Svuota il cestino"), icon = Icons.Trash, danger = true, onClick = empty) } }
}
