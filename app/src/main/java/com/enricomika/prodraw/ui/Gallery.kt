package com.enricomika.prodraw.ui

import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.horizontalScroll
import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.enricomika.prodraw.Editor
import com.enricomika.prodraw.io.Artwork
import com.enricomika.prodraw.io.Format
import kotlin.math.min
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private sealed class Item(val key: String, val time: Long) { class One(val a: Artwork) : Item(a.id, a.modified); class Many(val id: String, val name: String, val list: List<Artwork>) : Item("s$id", list.maxOf { it.modified }) }

@Composable
fun GalleryScreen(ed: Editor, export: (List<Artwork>, Format, Boolean, Boolean) -> Unit) { var out by remember { mutableStateOf<List<Artwork>?>(null) }
    var create by remember { mutableStateOf(false) }; var picking by remember { mutableStateOf(false) }; var picked by remember { mutableStateOf<Set<String>>(emptySet()) }; var move by remember { mutableStateOf<Set<String>?>(null) }; var del by remember { mutableStateOf(false) }; var look by remember { mutableStateOf<Pair<List<Artwork>, Int>?>(null) }
    val import = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(ed::importFile) }
    val spots = remember { HashMap<String, androidx.compose.ui.geometry.Rect>() }; val stack = ed.stackOpen; Hints.on = ed.prefs.hints; fun done() { picking = false; picked = emptySet() }
    val items = remember(ed.artworks, ed.stacks, stack) { if (stack != null) ed.artworks.filter { it.stack == stack }.map { Item.One(it) } else (ed.artworks.filter { it.stack.isEmpty() }.map { Item.One(it) } + ed.artworks.filter { it.stack.isNotEmpty() }.groupBy { it.stack }.map { (k, v) -> Item.Many(k, ed.stacks[k] ?: "Pila", v) }).sortedByDescending { it.time } }
    // Scegliere una pila vuol dire scegliere tutti i suoi disegni.
    fun toggle(ids: List<String>) { picked = if (picked.containsAll(ids)) picked - ids.toSet() else picked + ids }
    // Tenendo premuto si sceglie il disegno; se poi il dito si muove lo si stava trascinando, e la scelta torna com'era.
    var before by remember { mutableStateOf(false to emptySet<String>()) }
    fun hold(ids: List<String>) { before = picking to picked; if (picking) toggle(ids) else { picking = true; picked = ids.toSet() } }
    fun lift() { picking = before.first; picked = before.second }
    androidx.activity.compose.BackHandler(stack != null || picking) { if (picking) done() else ed.stackOpen = null }
    Box(Modifier.fillMaxSize().background(skin.bg).eatTouches().windowInsetsPadding(WindowInsets.safeDrawing)) {
        LazyVerticalGrid(GridCells.Adaptive(150.dp), Modifier.fillMaxSize(), contentPadding = PaddingValues(20.dp, 84.dp, 20.dp, if (picking || ed.carried != null) 100.dp else 40.dp), horizontalArrangement = Arrangement.spacedBy(18.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) { items(items, key = { it.key }) { val key = it.key; androidx.compose.runtime.DisposableEffect(key) { onDispose { spots.remove(key) } }; Box(Modifier.onGloballyPositioned { c -> spots[key] = c.boundsInRoot() }) { when (it) {
            is Item.One -> Card(ed, it.a, picking, it.a.id in picked, { toggle(listOf(it.a.id)) }, { hold(listOf(it.a.id)) }, ::lift, { val l = items.filterIsInstance<Item.One>().map { o -> o.a }; look = l to l.indexOf(it.a) }) { move = setOf(it.a.id) }
            is Item.Many -> { val ids = it.list.map { a -> a.id }; StackCard(ed, it, picking, picked.containsAll(ids), { hold(ids) }) { toggle(ids) } } } } } }
        if (ed.listed && ed.artworks.isEmpty()) Column(Modifier.align(Alignment.Center).widthIn(max = 360.dp).padding(24.dp), Arrangement.spacedBy(14.dp), Alignment.CenterHorizontally) { Text("Ancora nessun disegno", fontSize = 20.sp, fontWeight = FontWeight.SemiBold); Text("Crea una tela nuova, oppure importa un'immagine, un PSD, un file OpenRaster o un modello 3D.", color = skin.dim, fontSize = 14.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center); Chip("Nuova tela", true, Icons.Plus) { create = true } }
        Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            // I pulsanti prendono il loro posto per primi: con i caratteri grandi, su un telefono è il titolo ad accorciarsi.
            val grown = androidx.compose.ui.platform.LocalDensity.current.fontScale; val roomy = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp >= 600
            Box(Modifier.weight(1f)) { if (stack == null) Row(Modifier.pillSurface().padding(start = 9.dp, end = if (roomy || grown < 1.6f) 20.dp else 9.dp, top = 9.dp, bottom = 9.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) { AppIcon(34.dp); Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { if (roomy || grown < 1.6f) Text("ProDraw", Modifier.alignByBaseline(), fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis); if (roomy || grown < 1.2f) Text(com.enricomika.prodraw.BuildConfig.VERSION_NAME, Modifier.alignByBaseline(), fontSize = 12.sp, color = skin.dim) } }
            else PillRow { PillButton(Icons.Back, "Torna alla galleria") { done(); ed.stackOpen = null }; Text(ed.stacks[stack] ?: "Pila", Modifier.widthIn(max = 150.dp).padding(start = 4.dp, end = 16.dp), fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis) } }
            PillRow { if (ed.artworks.isNotEmpty()) PillButton(Icons.Pick, "Scegli più disegni", picking) { if (picking) done() else picking = true }; PillButton(Icons.Gear, "Impostazioni") { ed.setup = Setup.PREFS }; PillButton(Icons.Image, "Importa un file") { import.launch(arrayOf("*/*")) }; PillButton(Icons.Plus, "Nuova tela", true) { create = true } } }
        if (picking) { val some = picked.isNotEmpty(); val multi = picked.size > 1
            Column(Modifier.align(Alignment.BottomCenter).padding(14.dp).pillSurface(RoundedCornerShape(28.dp)).padding(10.dp), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
                val shown = items.flatMap { if (it is Item.One) listOf(it.a) else (it as Item.Many).list }; Text(if (some) (if (multi) "${picked.size} disegni scelti" else "1 disegno scelto") else "Tocca i disegni da scegliere", fontSize = 13.sp, color = skin.dim)
                Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp)) {
                    Chip("Anteprima", icon = Icons.Eye, enabled = some) { look = shown.filter { it.id in picked } to 0 }
                    Chip("Esporta…", icon = Icons.Share, enabled = some) { out = shown.filter { it.id in picked } }
                    if (stack == null) Chip("Impila", icon = Icons.Stack, enabled = multi) { ed.stack(picked); done() } else Chip("Togli dalla pila", icon = Icons.Back, enabled = some) { ed.unstack(picked); done() }
                    Chip("Sposta in…", icon = Icons.Folder, enabled = some) { move = picked }; Chip("Duplica", icon = Icons.Copy, enabled = some) { ed.duplicateAll(picked); done() }; Chip(if (picked.size < shown.size) "Tutti" else "Nessuno", icon = Icons.Check) { picked = if (picked.size < shown.size) shown.map { it.id }.toSet() else emptySet() }; Chip("Elimina", icon = Icons.Trash, danger = true, enabled = some) { del = true } } } }
        if (ed.carried != null && !picking) Box(Modifier.align(Alignment.BottomCenter).padding(14.dp)) { CarriedPill(ed, true) { p -> spots.entries.firstOrNull { it.value.contains(p) }?.let { if (it.key.startsWith("s")) ed.stackOpen = it.key.drop(1) else ed.open(it.key, true) } } }
        androidx.compose.runtime.LaunchedEffect(ed.message) { if (ed.message != null) { kotlinx.coroutines.delay(3200); ed.message = null } }
        Toast(ed.message, if (picking || ed.carried != null) 110.dp else 24.dp)
    }
    Popup(out, close = { out = null }) { l, m -> ExportMany(ed, l, m, { out = null }) { f, joined, share -> out = null; done(); export(l, f, joined, share) } }
    SetupScreen(ed); NewsBanner(ed); if (ed.welcome) WelcomeScreen(ed)
    look?.let { (l, i) -> PreviewScreen(ed, l, i) { look = null } }
    HintLayer()
    if (create) NewCanvas(ed) { create = false }
    move?.let { ids -> AlertDialog({ move = null }, { TextButton({ move = null }) { Text("Annulla") } }, title = { Text("Sposta in una pila") }, text = { Column(Modifier.verticalScroll(rememberScrollState())) { fun go(s: String?) { ed.stack(ids, s); move = null; done() }
        MenuRow(Icons.Plus, "Nuova pila") { go(null) }; if (stack != null) MenuRow(Icons.Back, "Fuori dalle pile") { go("") }
        for ((k, n) in ed.stacks) if (k != stack && ed.artworks.any { it.stack == k }) MenuRow(Icons.Stack, n, count(ed.artworks.count { it.stack == k })) { go(k) } } }) }
    if (del) DeleteDialog(if (picked.size == 1) "Eliminare il disegno scelto?" else "Eliminare ${picked.size} disegni?", picked.size, { del = false }) { ed.deleteAll(picked); done() }
}

/** Cosa fare dei disegni scelti: un formato per tutti, da condividere o da salvare. */
@Composable
private fun ExportMany(ed: Editor, l: List<Artwork>, m: Modifier, close: () -> Unit, go: (Format, Boolean, Boolean) -> Unit) = PanelCard(m.widthIn(max = 480.dp), if (l.size == 1) "Esporta “${l[0].name}”" else "Esporta ${l.size} disegni", trailing = { PillButton(Icons.Close, "Chiudi", size = 38.dp, onClick = close) }) {
    @Composable fun line(name: String, note: String, f: Format, joined: Boolean) = Row(verticalAlignment = Alignment.CenterVertically) { Box(Modifier.weight(1f)) { MenuRow(Icons.Share, name, note) { go(f, joined, true) } }; PillButton(Icons.Save, "Salva $name sul dispositivo", size = 42.dp) { go(f, joined, false) } }
    Column(Modifier.weight(1f, false).verticalScroll(rememberScrollState())) {
        if (l.size > 1) line("Un solo PDF", "Una pagina per disegno, in sRGB", Format.PDF, true)
        for (f in listOf(Format.PNG, Format.JPEG, Format.PSD, Format.ORA, Format.TIFF, Format.PDF)) line(f.label, f.note.takeIf { f != Format.PDF } ?: "Un PDF per disegno, con tutte le sue pagine", f, false)
        PdfPicker(ed)
        Text("Tocca un formato per condividere, la freccia per salvare. I modelli 3D escono in GLB; nel PDF unico entra la loro anteprima.", Modifier.padding(horizontal = 6.dp, vertical = 4.dp), fontSize = 12.sp, color = skin.dim) }
}

private fun ago(t: Long) = android.text.format.DateUtils.getRelativeTimeSpanString(t, System.currentTimeMillis(), android.text.format.DateUtils.MINUTE_IN_MILLIS)
private fun count(n: Int) = if (n == 1) "1 disegno" else "$n disegni"

@Composable
private fun DeleteDialog(title: String, n: Int, close: () -> Unit, ok: () -> Unit) = AlertDialog(close, { TextButton({ close(); ok() }) { Text("Elimina", color = skin.danger) } }, dismissButton = { TextButton(close) { Text("Annulla") } }, title = { Text(title) }, text = { Text(if (n == 1) "Il disegno non si potrà recuperare." else "I disegni non si potranno recuperare.") })

@Composable
private fun Sheet(a: Artwork, modifier: Modifier) { val img by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, a.thumb.path, a.modified) { value = withContext(Dispatchers.IO) { BitmapFactory.decodeFile(a.thumb.path)?.asImageBitmap() } }
    Box(modifier.clip(RoundedCornerShape(20.dp)).background(Color(0xFFBFBFC6)).border(1.dp, Color(0x55808088), RoundedCornerShape(20.dp))) { img?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) } } }

private fun Artwork.shape() = (w.toFloat() / h).coerceIn(.4f, 2.5f)

@Composable
private fun androidx.compose.foundation.layout.BoxScope.Tick(on: Boolean) = Box(Modifier.align(Alignment.TopEnd).padding(8.dp).size(28.dp).clip(androidx.compose.foundation.shape.CircleShape).background(if (on) skin.accent else skin.pill).border(1.5.dp, if (on) skin.accent else skin.dim, androidx.compose.foundation.shape.CircleShape), Alignment.Center) { if (on) androidx.compose.material3.Icon(Icons.Check, null, Modifier.size(18.dp), tint = skin.onAccent) }

@Composable
private fun Card(ed: Editor, a: Artwork, picking: Boolean, on: Boolean, pick: () -> Unit, hold: () -> Unit, lift: () -> Unit, look: () -> Unit, move: () -> Unit) {
    var menu by remember { mutableStateOf(false) }; var rename by remember { mutableStateOf(false) }; var del by remember { mutableStateOf(false) }
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f), Alignment.Center) {
            Sheet(a, Modifier.aspectRatio(a.shape(), a.h > a.w).dragOut(a.id, lift) { ed.parcel(a) }.combinedClickable(role = Role.Button, onClickLabel = if (picking) "Scegli" else "Apri", onLongClickLabel = "Scegli insieme ad altri", onLongClick = hold, onClick = { if (picking) pick() else ed.open(a.id, ed.carried != null) }).semantics { contentDescription = "${a.name}, ${a.w} per ${a.h} pixel, modificato ${ago(a.modified)}"; if (picking) selected = on })
            if (picking) Tick(on)
            Box(Modifier.align(Alignment.BottomEnd).padding(6.dp)) { if (!picking) PillRow { PillButton(Icons.More, "Opzioni di ${a.name}", size = 28.dp) { menu = true } }
                DropdownMenu(menu, { menu = false }, shape = RoundedCornerShape(24.dp)) { Column(Modifier.padding(horizontal = 8.dp).widthIn(min = 210.dp)) { MenuRow(Icons.Eye, "Anteprima") { menu = false; look() }; MenuRow(Icons.Pencil, "Rinomina") { menu = false; rename = true }; MenuRow(Icons.Copy, "Duplica") { menu = false; ed.duplicate(a.id) }
                    MenuRow(Icons.Stack, "Sposta in una pila") { menu = false; move() }; if (a.stack.isNotEmpty()) MenuRow(Icons.Back, "Togli dalla pila") { menu = false; ed.unstack(listOf(a.id)) }; MenuRow(Icons.Trash, "Elimina", danger = true) { menu = false; del = true } } } }
        }
        Text(a.name, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis); Text("${a.w} × ${a.h}", fontSize = 12.sp, color = skin.dim)
    }
    if (rename) NameDialog("Nome del disegno", a.name, { rename = false }) { ed.rename(a.id, it) }
    if (del) DeleteDialog("Eliminare \"${a.name}\"?", 1, { del = false }) { ed.delete(a.id) }
}

@Composable
private fun StackCard(ed: Editor, s: Item.Many, picking: Boolean, on: Boolean, hold: () -> Unit, pick: () -> Unit) {
    var menu by remember { mutableStateOf(false) }; var rename by remember { mutableStateOf(false) }; var del by remember { mutableStateOf(false) }; val ids = s.list.map { it.id }
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(26.dp)).combinedClickable(role = Role.Button, onClickLabel = if (picking) "Scegli" else "Apri", onLongClickLabel = "Scegli insieme ad altri", onLongClick = hold, onClick = { if (picking) pick() else ed.stackOpen = s.id }).semantics { contentDescription = "Pila “${s.name}”, ${count(s.list.size)}"; if (picking) selected = on }, Alignment.Center) {
            s.list.take(3).withIndex().reversed().forEach { (i, a) -> Sheet(a, Modifier.fillMaxSize(.8f).wrapContentSize().aspectRatio(a.shape(), a.h > a.w).graphicsLayer { rotationZ = listOf(0f, 7f, -7f)[i]; translationX = listOf(0f, 7f, -7f)[i].dp.toPx() }) }
            if (picking) Tick(on)
            Box(Modifier.align(Alignment.BottomEnd).padding(6.dp)) { if (!picking) PillRow { PillButton(Icons.More, "Opzioni di ${s.name}", size = 28.dp) { menu = true } }
                DropdownMenu(menu, { menu = false }, shape = RoundedCornerShape(24.dp)) { Column(Modifier.padding(horizontal = 8.dp).widthIn(min = 210.dp)) { MenuRow(Icons.Pencil, "Rinomina") { menu = false; rename = true }; MenuRow(Icons.Copy, "Duplica i disegni") { menu = false; ed.duplicateAll(ids) }; MenuRow(Icons.Gallery, "Separa") { menu = false; ed.unstack(ids) }; MenuRow(Icons.Trash, "Elimina tutto", danger = true) { menu = false; del = true } } } }
        }
        Text(s.name, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold); Text(count(s.list.size), fontSize = 12.sp, color = skin.dim)
    }
    if (rename) NameDialog("Nome della pila", s.name, { rename = false }) { ed.renameStack(s.id, it) }
    if (del) DeleteDialog("Eliminare la pila \"${s.name}\" con ${count(ids.size)}?", ids.size, { del = false }) { ed.deleteAll(ids) }
}

@Composable
private fun NewCanvas(ed: Editor, close: () -> Unit) {
    val m = LocalContext.current.resources.displayMetrics; val lim = min(ed.engine.maxTexture, Editor.MAX_SIDE)
    data class Pre(val n: String, val w: Int, val h: Int, val dpi: Int = 300)
    val presets = listOf(Pre("Schermo", m.widthPixels, m.heightPixels, 264), Pre("Quadrata", 2048, 2048), Pre("A4", 2480, 3508), Pre("A5", 1748, 2480), Pre("4K", 3840, 2160, 72), Pre("Verticale 9:16", 1080, 1920, 72), Pre("Foto 10 × 15", 1181, 1772))
    var sel by remember { mutableStateOf<Pre?>(presets[1]) }; var w by remember { mutableStateOf(2048) }; var h by remember { mutableStateOf(2048) }; var dpi by remember { mutableStateOf(300) }; var bg by remember { mutableStateOf(0xFFFFFFFF.toInt()) }
    var space by remember { mutableStateOf(com.enricomika.prodraw.engine.Space.SRGB) }
    var depth by remember { mutableStateOf(8) }; var mine by remember { mutableStateOf<com.enricomika.prodraw.io.CanvasFormat?>(null) }; var naming by remember { mutableStateOf(false) }; val layers = ed.engine.maxLayers(w.coerceAtLeast(1), h.coerceAtLeast(1), depth); val ok = w in 16..lim && h in 16..lim
    AlertDialog(close, { TextButton({ close(); ed.create(w, h, dpi.coerceIn(30, 1200), bg, space, depth) }, enabled = ok) { Text("Crea") } }, dismissButton = { TextButton(close) { Text("Annulla") } }, title = { Text("Nuova tela") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(12.dp)) {
            Chips<Pre?>(presets, sel, { it!!.n }) { p -> sel = p; mine = null; w = p!!.w; h = p.h; dpi = p.dpi }
            if (ed.formats.isNotEmpty()) { Label("I tuoi formati"); Chips(ed.formats, mine, { it!!.name }) { f -> mine = f; sel = null; w = f!!.w; h = f.h; dpi = f.dpi; bg = f.bg; space = com.enricomika.prodraw.engine.Space.parse(f.space); depth = if (ed.engine.deepSupported) f.depth else 8 } }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { NumField("Larghezza", w, Modifier.weight(1f)) { w = it; sel = null; mine = null }; NumField("Altezza", h, Modifier.weight(1f)) { h = it; sel = null; mine = null }; NumField("DPI", dpi, Modifier.weight(.8f)) { dpi = it; mine = null } }
            mine.let { f -> if (f != null) Chip("Togli “${f.name}” dai tuoi formati", icon = Icons.Trash) { ed.removeFormat(f); mine = null } else Chip("Salva questo formato", icon = Icons.Save, enabled = ok) { naming = true } }
            Label("Oppure un solido 3D da dipingere"); Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp)) { for (s in com.enricomika.prodraw.engine.Solids.entries) Chip(s.label, icon = Icons.Cube) { close(); ed.createModel(s) } }
            Text("I tuoi modelli OBJ, GLB, glTF, STL e USDZ si aprono con Importa.", fontSize = 12.sp, color = skin.dim)
            Label("Sfondo"); Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { for (c in listOf(0xFFFFFFFF, 0xFFF6EFE2, 0xFFB9B9C0, 0xFF24242A).map { it.toInt() }) Box(Modifier.size(42.dp).clip(androidx.compose.foundation.shape.CircleShape).background(Color(c)).border(if (c == bg) 3.dp else 1.dp, if (c == bg) skin.accent else skin.line, androidx.compose.foundation.shape.CircleShape).combinedClickable { bg = c; mine = null }.semantics { contentDescription = com.enricomika.prodraw.io.Tints.name(c); chosen(c == bg) }) }
            SpacePicker(ed, space) { space = it; mine = null }; DepthPicker(ed, depth) { depth = it; mine = null }
            Text(if (ok) "Fino a $layers livelli su questo dispositivo" else "Ogni lato deve essere tra 16 e $lim pixel", fontSize = 13.sp, color = if (ok) skin.dim else skin.danger)
        } })
    if (naming) NameDialog("Nome del formato", "$w × $h", { naming = false }) { n -> com.enricomika.prodraw.io.CanvasFormat(n, w, h, dpi.coerceIn(30, 1200), bg, space.code(), depth).let { ed.saveFormat(it); mine = it; sel = null } }
}
