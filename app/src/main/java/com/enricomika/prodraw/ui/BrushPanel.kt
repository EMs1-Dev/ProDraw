package com.enricomika.prodraw.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.enricomika.prodraw.Editor
import com.enricomika.prodraw.Panel
import com.enricomika.prodraw.brush.Brush
import com.enricomika.prodraw.brush.Defaults
import com.enricomika.prodraw.brush.MINE
import com.enricomika.prodraw.engine.Tool

private const val RECENT = "Recenti"
private const val BIN = "Cestino"
private const val MAIN = "ProDraw"
private enum class Ask { NONE, SET_NAME, SET_NEW, SET_DROP, SHELF_NEW, SHELF_NAME, SHELF_DROP, BIN_EMPTY }
/** Pennelli da portare altrove; [whole]: è una raccolta intera, che tiene il suo nome. */
private class Move(val list: List<Brush>, val copy: Boolean, val whole: Boolean)

@Composable
private fun Sure(title: String, text: String, ok: String, close: () -> Unit, on: () -> Unit) = AlertDialog(close, { TextButton({ close(); on() }) { Text(ok, color = skin.danger) } }, dismissButton = { TextButton(close) { Text("Annulla") } }, title = { Text(title) }, text = { Text(text) })

@Composable
fun BrushPanel(ed: Editor, modifier: Modifier, share: (java.io.File, String) -> Unit) {
    val cur = ed.brush; remember(ed.tool) { ed.shelf = cur.shelf; 0 }; val sets = listOf(RECENT) + ed.brushSets + (if (ed.bin.isEmpty()) emptyList() else listOf(BIN))
    var ask by remember { mutableStateOf(Ask.NONE) }; var query by remember { mutableStateOf<String?>(null) }; var moving by remember { mutableStateOf<Move?>(null) }; var shelves by remember { mutableStateOf(false) }
    var set by rememberSaveable(ed.tool) { mutableStateOf(cur.category) }; if (set !in sets) set = ed.brushSets.let { if (MINE in it) MINE else it.firstOrNull() ?: RECENT }
    val listed = set != RECENT && set != BIN; val mine = listed && (ed.shelf.isNotEmpty() || set !in Defaults.sets)
    val files = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { ed.importBrushes(it) { n -> set = n } }
    fun edit(b: Brush) { ed.editing = b; ed.panel = Panel.STUDIO }
    PanelCard(modifier, if (ed.cloning) "Clona con" else when (ed.tool) { Tool.BRUSH -> "Pennelli"; Tool.SMUDGE -> "Sfuma con"; else -> "Cancella con" }, trailing = {
        PillButton(Icons.Search, "Cerca un pennello", query != null, size = 38.dp) { query = if (query == null) "" else null }
        PillButton(Icons.Save, "Importa pennelli da file", size = 38.dp) { files.launch(arrayOf("*/*")) }
        PillButton(Icons.Plus, "Nuovo pennello", size = 38.dp) { edit(ed.newBrush(if (mine) set else MINE)) }
        PillButton(Icons.Pencil, "Modifica pennello", size = 38.dp) { edit(cur) } }) {
        val find = remember { FocusRequester() }
        if (query != null) { OutlinedTextField(query!!, { query = it }, Modifier.fillMaxWidth().focusRequester(find), placeholder = { Text("Nome o categoria") }, singleLine = true, shape = CircleShape, leadingIcon = { Icon(Icons.Search, null, Modifier.size(20.dp)) }); LaunchedEffect(Unit) { runCatching { find.requestFocus() } } }
        val search = query?.trim().orEmpty()
        Row(Modifier.weight(1f, false), Arrangement.spacedBy(10.dp)) {
            if (search.isEmpty()) LazyColumn(Modifier.width(118.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                item { Box {
                    Row(Modifier.fillMaxWidth().height(40.dp).clip(CircleShape).background(skin.raised).clickable(onClickLabel = "Scegli la libreria") { shelves = true }.padding(start = 12.dp, end = 8.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) { Text(ed.shelf.ifEmpty { MAIN }, Modifier.weight(1f), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis); Icon(Icons.Down, "Librerie di pennelli", Modifier.size(16.dp)) }
                    DropdownMenu(shelves, { shelves = false }, shape = RoundedCornerShape(24.dp)) { Column(Modifier.padding(horizontal = 8.dp).widthIn(min = 220.dp, max = 300.dp)) { fun go(f: () -> Unit) { shelves = false; f() }
                        for (s in listOf("") + ed.shelves) MenuRow(if (s == ed.shelf) Icons.Check else Icons.Book, s.ifEmpty { MAIN }) { go { ed.shelf = s; set = ed.brushSets.firstOrNull() ?: RECENT } }
                        MenuRow(Icons.Plus, "Nuova libreria") { go { ask = Ask.SHELF_NEW } }; MenuRow(Icons.Copy, "Duplica questa") { go { ed.copyShelf() } }
                        if (ed.shelf.isNotEmpty()) { MenuRow(Icons.Pencil, "Rinomina questa") { go { ask = Ask.SHELF_NAME } }; MenuRow(Icons.Trash, "Elimina questa", danger = true) { go { ask = Ask.SHELF_DROP } } } } } } }
                items(sets) { s -> Box(Modifier.fillMaxWidth().height(40.dp).clip(CircleShape).background(if (s == set) skin.accent.copy(alpha = .24f) else Color.Transparent).clickable { set = s }.padding(horizontal = 12.dp), Alignment.CenterStart) { Text(s, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, color = if (s == set) skin.accent else skin.text) } }
                item { Row(Modifier.fillMaxWidth().height(40.dp).clip(CircleShape).clickable { ask = Ask.SET_NEW }.padding(horizontal = 10.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) { Icon(Icons.Plus, null, Modifier.size(16.dp), tint = skin.dim); Text("Raccolta", fontSize = 13.sp, color = skin.dim) } } }
            if (set == BIN && search.isEmpty()) { BinList(ed, Modifier.weight(1f)) { ask = Ask.BIN_EMPTY }; return@Row }
            val list = if (search.isNotEmpty()) ed.findBrushes(search) else if (set == RECENT) ed.lately else ed.brushesOf(set)
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items(list, key = { it.id }) { b -> val on = b.id == cur.id; var menu by remember { mutableStateOf(false) }
                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(if (on) skin.accent.copy(alpha = .22f) else skin.raised).border(if (on) 1.5.dp else 0.dp, if (on) skin.accent else Color.Transparent, RoundedCornerShape(18.dp))
                        .combinedClickable(onLongClick = { menu = true }) { if (on) edit(b) else ed.chooseBrush(b) }.padding(start = 12.dp, end = 6.dp, top = 5.dp, bottom = 7.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) { if (b.id in ed.pinned) Icon(Icons.Pin, "Fissato", Modifier.size(14.dp), tint = skin.accent)
                            Text(b.name, Modifier.weight(1f), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis); val note = if (search.isNotEmpty() || set == RECENT) b.category else if (b.dual != null) "doppio" else ""; if (note.isNotEmpty()) Text(note, fontSize = 11.sp, color = skin.dim, maxLines = 1)
                            Box { PillButton(Icons.More, "Altro su ${b.name}", size = 32.dp) { menu = true }; BrushMenu(ed, b, menu, set == RECENT, { menu = false }, ::edit, { moving = Move(listOf(b), it, false) }, share) } }
                        StrokePreview(ed, b, Modifier.fillMaxWidth().height(46.dp)) } }
                if (list.isEmpty()) item { Text(if (search.isNotEmpty()) "Nessun pennello con questo nome." else if (set == RECENT) "Qui compaiono gli ultimi pennelli usati. Con ⋯ se ne può fissare uno in cima." else "Qui trovi i pennelli creati da te. Usa + per farne uno, copiane uno dalle altre raccolte con ⋯, oppure importane da file: .abr di Photoshop, .brush e .brushset, .probrush di ProDraw, o un'immagine da usare come punta.", Modifier.padding(8.dp), fontSize = 13.sp, color = skin.dim) }
                if (search.isEmpty() && set == RECENT && ed.recent.isNotEmpty()) item { Chip("Svuota i recenti", icon = Icons.Clear) { ed.clearRecent() } }
                if (search.isEmpty() && listed) item { FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (mine && list.isNotEmpty()) Chip("Condividi tutti", icon = Icons.Share) { ed.exportBrushes(list, if (set == MINE) "Pennelli ProDraw" else set, share) }
                    if (list.isNotEmpty() && ed.shelves.isNotEmpty()) { if (mine) Chip("Sposta la raccolta", icon = Icons.Folder) { moving = Move(list, false, true) }; Chip("Copia la raccolta", icon = Icons.Copy) { moving = Move(list, true, true) } }
                    if (mine && (set != MINE || ed.shelf.isNotEmpty())) { Chip("Rinomina", icon = Icons.Pencil) { ask = Ask.SET_NAME }; Chip("Elimina la raccolta", icon = Icons.Trash, danger = true) { if (list.isEmpty()) ed.removeSet(set) else ask = Ask.SET_DROP } } } }
            }
        }
        Text(if (set == BIN) "I pennelli eliminati restano qui ${com.enricomika.prodraw.io.Binned.DAYS} giorni." else "Tocca di nuovo il pennello scelto per modificarlo. Tieni premuto Sfumino o Gomma per usarci lo stesso pennello.", fontSize = 12.sp, color = skin.dim)
        val done = { ask = Ask.NONE }
        when (ask) { Ask.NONE -> {}
            Ask.SET_NAME -> NameDialog("Nome della raccolta", set, done) { n -> ed.renameSet(set, n); set = n.trim() }
            Ask.SET_NEW -> NameDialog("Nuova raccolta", "", done) { n -> set = ed.addSet(n) }
            Ask.SET_DROP -> Sure("Eliminare “$set”?", "I suoi pennelli vanno nel cestino, da cui si possono recuperare. I disegni già fatti non cambiano.", "Elimina", done) { ed.removeSet(set) }
            Ask.SHELF_NEW -> NameDialog("Nuova libreria", "", done) { n -> ed.addShelf(n); set = MINE }
            Ask.SHELF_NAME -> NameDialog("Nome della libreria", ed.shelf, done) { n -> ed.renameShelf(n) }
            Ask.SHELF_DROP -> Sure("Eliminare la libreria “${ed.shelf}”?", "Tutti i suoi pennelli vanno nel cestino, da cui si possono recuperare.", "Elimina", done) { ed.dropShelf() }
            Ask.BIN_EMPTY -> Sure("Svuotare il cestino?", "I pennelli eliminati non si potranno più recuperare.", "Svuota", done) { ed.shred(ed.bin.map { it.brush }) } }
        moving?.let { m -> MoveDialog(ed, m) { moving = null } }
    }
}

@Composable
private fun BrushMenu(ed: Editor, b: Brush, open: Boolean, recent: Boolean, close: () -> Unit, edit: (Brush) -> Unit, move: (Boolean) -> Unit, share: (java.io.File, String) -> Unit) = DropdownMenu(open, close, shape = RoundedCornerShape(24.dp)) {
    Column(Modifier.padding(horizontal = 8.dp).widthIn(min = 210.dp)) { fun go(f: () -> Unit) { close(); f() }; val pinned = b.id in ed.pinned
        MenuRow(Icons.Pencil, "Modifica") { go { edit(b) } }; MenuRow(Icons.Copy, "Duplica") { go { ed.saveBrush(ed.twin(b)); ed.message = "La copia è in “${ed.twin(b).category}”" } }
        MenuRow(Icons.Pin, if (pinned) "Non fissare più" else "Fissa tra i recenti") { go { ed.pin(b.id) } }; if (recent) MenuRow(Icons.Minus, "Togli dai recenti") { go { ed.forget(b.id) } }
        if (b.custom) MenuRow(Icons.Folder, "Sposta in…") { go { move(false) } }; MenuRow(Icons.Folder, "Copia in…") { go { move(true) } }
        MenuRow(Icons.Share, "Condividi") { go { ed.exportBrushes(listOf(b), b.name, share) } }
        if (b.custom) MenuRow(Icons.Trash, "Elimina", danger = true) { go { ed.removeBrush(b); ed.message = "“${b.name}” è nel cestino dei pennelli" } } }
}

/** Dove portare un pennello o una raccolta: libreria, e raccolta esistente o nuova. */
@Composable
private fun MoveDialog(ed: Editor, m: Move, close: () -> Unit) { val here = m.list.firstOrNull()?.shelf ?: ""
    var shelf by remember { mutableStateOf(if (m.whole) (listOf("") + ed.shelves).first { it != here } else here) }; val sets = ed.setsOf(shelf).filter { shelf.isNotEmpty() || it !in Defaults.sets }
    var set by remember(shelf) { mutableStateOf(sets.firstOrNull() ?: MINE) }; var fresh by remember { mutableStateOf("") }
    val what = m.list.singleOrNull()?.takeIf { !m.whole }?.let { "“${it.name}”" } ?: "“${m.list.first().category}”"
    AlertDialog(close, { TextButton({ ed.placeBrushes(m.list, shelf, if (m.whole) null else fresh.ifBlank { set }, m.copy); close() }) { Text(if (m.copy) "Copia" else "Sposta") } }, dismissButton = { TextButton(close) { Text("Annulla") } }, title = { Text((if (m.copy) "Copia " else "Sposta ") + what) }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (ed.shelves.isNotEmpty()) { Label("Libreria"); FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { for (s in listOf("") + ed.shelves) if (!m.whole || s != here) Chip(s.ifEmpty { MAIN }, s == shelf) { shelf = s } } }
            if (!m.whole) { Label("Raccolta"); FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { for (s in sets) Chip(s, fresh.isBlank() && s == set) { set = s; fresh = "" } }
                OutlinedTextField(fresh, { fresh = it }, Modifier.fillMaxWidth(), label = { Text("Oppure una nuova") }, singleLine = true, shape = CircleShape) } } })
}

@Composable
private fun BinList(ed: Editor, modifier: Modifier, empty: () -> Unit) = LazyColumn(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
    items(ed.bin, key = { it.brush.id }) { x -> val b = x.brush; Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(skin.raised).padding(start = 12.dp, end = 6.dp, top = 5.dp, bottom = 7.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Text(b.name, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis); Text(x.left().let { if (it == 1) "ancora un giorno" else "ancora $it giorni" }, fontSize = 11.sp, color = skin.dim) }
            PillButton(Icons.Reset, "Recupera ${b.name}", size = 32.dp) { ed.restore(listOf(b)) }; PillButton(Icons.Trash, "Elimina ${b.name} per sempre", size = 32.dp, tint = skin.danger) { ed.shred(listOf(b)) } }
        StrokePreview(ed, b, Modifier.fillMaxWidth().height(40.dp)) } }
    item { FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { Chip("Recupera tutti", icon = Icons.Reset) { ed.restore(ed.bin.map { it.brush }) }; Chip("Svuota il cestino", icon = Icons.Trash, danger = true, onClick = empty) } }
}
