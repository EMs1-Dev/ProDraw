package com.enricomika.prodraw.ui

import com.enricomika.prodraw.trc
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
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateRotation
import androidx.compose.ui.input.pointer.pointerInput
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
import com.enricomika.prodraw.tr
import com.enricomika.prodraw.Editor
import com.enricomika.prodraw.io.Artwork
import com.enricomika.prodraw.io.Format
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private sealed class Item(val key: String, val time: Long) { class One(val a: Artwork) : Item(a.id, a.modified); class Many(val id: String, val name: String, val list: List<Artwork>) : Item("s$id", list.maxOf { it.modified }) }

@Composable
fun GalleryScreen(ed: Editor, export: (List<Artwork>, Format, Boolean, Boolean) -> Unit) { var out by remember { mutableStateOf<List<Artwork>?>(null) }
    var create by remember { mutableStateOf(false) }; var picking by remember { mutableStateOf(false) }; var picked by remember { mutableStateOf<Set<String>>(emptySet()) }; var move by remember { mutableStateOf<Set<String>?>(null) }; var del by remember { mutableStateOf(false) }; var look by remember { mutableStateOf<Pair<List<Artwork>, Int>?>(null) }
    val import = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(ed::importFile) }
    val spots = remember { HashMap<String, androidx.compose.ui.geometry.Rect>() }; val stack = ed.stackOpen; Hints.on = ed.prefs.hints; fun done() { picking = false; picked = emptySet() }
    val items = remember(ed.artworks, ed.stacks, stack) { if (stack != null) ed.artworks.filter { it.stack == stack }.map { Item.One(it) } else (ed.artworks.filter { it.stack.isEmpty() }.map { Item.One(it) } + ed.artworks.filter { it.stack.isNotEmpty() }.groupBy { it.stack }.map { (k, v) -> Item.Many(k, ed.stacks[k] ?: tr("Pila"), v) }).sortedByDescending { it.time } }
    // Scegliere una pila vuol dire scegliere tutti i suoi disegni.
    fun toggle(ids: List<String>) { picked = if (picked.containsAll(ids)) picked - ids.toSet() else picked + ids }
    // Tenendo premuto si sceglie il disegno; se poi il dito si muove lo si stava trascinando, e la scelta torna com'era.
    var before by remember { mutableStateOf(false to emptySet<String>()) }
    fun hold(ids: List<String>) { before = picking to picked; if (picking) toggle(ids) else { picking = true; picked = ids.toSet() } }
    fun lift() { picking = before.first; picked = before.second }
    androidx.activity.compose.BackHandler(stack != null || picking) { if (picking) done() else ed.stackOpen = null }
    Box(Modifier.fillMaxSize().background(skin.bg).eatTouches().windowInsetsPadding(WindowInsets.safeDrawing)) {
        LazyVerticalGrid(GridCells.Adaptive(150.dp), Modifier.fillMaxSize(), contentPadding = PaddingValues(20.dp, 84.dp, 20.dp, if (picking || ed.carried != null) 100.dp else 40.dp), horizontalArrangement = Arrangement.spacedBy(18.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) { items(items, key = { it.key }) { val key = it.key; androidx.compose.runtime.DisposableEffect(key) { onDispose { spots.remove(key) } }; Box(Modifier.onGloballyPositioned { c -> spots[key] = c.boundsInRoot() }.peek(ed.prefs.peek && look == null, if (it is Item.Many) it.name else (it as Item.One).a.name, if (it is Item.Many) it.list else listOf((it as Item.One).a))) { when (it) {
            is Item.One -> Card(ed, it.a, picking, it.a.id in picked, { toggle(listOf(it.a.id)) }, { hold(listOf(it.a.id)) }, ::lift, { val l = items.filterIsInstance<Item.One>().map { o -> o.a }; look = l to l.indexOf(it.a) }) { move = setOf(it.a.id) }
            is Item.Many -> { val ids = it.list.map { a -> a.id }; StackCard(ed, it, picking, picked.containsAll(ids), { hold(ids) }) { toggle(ids) } } } } } }
        if (ed.listed && ed.artworks.isEmpty()) Column(Modifier.align(Alignment.Center).widthIn(max = 360.dp).padding(24.dp), Arrangement.spacedBy(14.dp), Alignment.CenterHorizontally) { Text(tr("Ancora nessun disegno"), fontSize = 20.sp, fontWeight = FontWeight.SemiBold); Text(tr("Crea una tela nuova, oppure importa un'immagine, un PSD, un file OpenRaster o un modello 3D."), color = skin.dim, fontSize = 14.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center); Chip(tr("Nuova tela"), true, Icons.Plus) { create = true } }
        Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            // I pulsanti prendono il loro posto per primi: se il titolo non ci sta per intero cede prima la versione, poi il nome.
            val grown = androidx.compose.ui.platform.LocalDensity.current.fontScale
            androidx.compose.foundation.layout.BoxWithConstraints(Modifier.weight(1f)) { val named = maxWidth >= (65 + 73 * grown).dp; val dated = maxWidth >= (73 + 106 * grown).dp
                if (stack == null) Row(Modifier.pillSurface().padding(start = 9.dp, end = if (dated) 20.dp else if (named) 12.dp else 9.dp, top = 9.dp, bottom = 9.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) { AppIcon(34.dp); if (named) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { Text("ProDraw", Modifier.alignByBaseline(), fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis); if (dated) Text(com.enricomika.prodraw.BuildConfig.VERSION_NAME, Modifier.alignByBaseline(), fontSize = 12.sp, color = skin.dim, maxLines = 1) } }
            else PillRow { PillButton(Icons.Back, tr("Torna alla galleria")) { done(); ed.stackOpen = null }; Text(ed.stacks[stack] ?: tr("Pila"), Modifier.widthIn(max = 150.dp).padding(start = 4.dp, end = 16.dp), fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis) } }
            PillRow { if (ed.artworks.isNotEmpty()) PillButton(Icons.Pick, tr("Scegli più disegni"), picking) { if (picking) done() else picking = true }; CloudButton(ed); PillButton(Icons.Gear, tr("Impostazioni")) { ed.setup = Setup.PREFS }; PillButton(Icons.Image, tr("Importa un file")) { import.launch(arrayOf("*/*")) }; PillButton(Icons.Plus, tr("Nuova tela"), true) { create = true } } }
        if (picking) { val some = picked.isNotEmpty(); val multi = picked.size > 1
            Column(Modifier.align(Alignment.BottomCenter).padding(14.dp).pillSurface(RoundedCornerShape(28.dp)).padding(10.dp), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
                val shown = items.flatMap { if (it is Item.One) listOf(it.a) else (it as Item.Many).list }; Text(if (some) (if (multi) tr("%1 disegni scelti", picked.size) else tr("1 disegno scelto")) else tr("Tocca i disegni da scegliere"), fontSize = 13.sp, color = skin.dim)
                Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp)) {
                    Chip(tr("Anteprima"), icon = Icons.Eye, enabled = some) { look = shown.filter { it.id in picked } to 0 }
                    Chip(tr("Esporta…"), icon = Icons.Share, enabled = some) { out = shown.filter { it.id in picked } }
                    if (stack == null) Chip(tr("Impila"), icon = Icons.Stack, enabled = multi) { ed.stack(picked); done() } else Chip(tr("Togli dalla pila"), icon = Icons.Back, enabled = some) { ed.unstack(picked); done() }
                    Chip(tr("Sposta in…"), icon = Icons.Folder, enabled = some) { move = picked }; Chip(tr("Duplica"), icon = Icons.Copy, enabled = some) { ed.duplicateAll(picked); done() }; Chip(if (picked.size < shown.size) tr("Tutti") else tr("Nessuno"), icon = Icons.Check) { picked = if (picked.size < shown.size) shown.map { it.id }.toSet() else emptySet() }; Chip(tr("Elimina"), icon = Icons.Trash, danger = true, enabled = some) { del = true } } } }
        if (ed.carried != null && !picking) Box(Modifier.align(Alignment.BottomCenter).padding(14.dp)) { CarriedPill(ed, true) { p -> spots.entries.firstOrNull { it.value.contains(p) }?.let { if (it.key.startsWith("s")) ed.stackOpen = it.key.drop(1) else ed.open(it.key, true) } } }
        androidx.compose.runtime.LaunchedEffect(ed.message) { if (ed.message != null) { kotlinx.coroutines.delay(3200); ed.message = null } }
        Toast(ed.message, if (picking || ed.carried != null) 110.dp else 24.dp)
    }
    Popup(out, close = { out = null }) { l, m -> ExportMany(ed, l, m, { out = null }) { f, joined, share -> out = null; done(); export(l, f, joined, share) } }
    SetupScreen(ed); NewsBanner(ed); if (ed.welcome) WelcomeScreen(ed)
    look?.let { (l, i) -> PreviewScreen(ed, l, i) { look = null } }
    PeekLayer(ed); HintLayer()
    if (create) NewCanvas(ed) { create = false }
    move?.let { ids -> AlertDialog({ move = null }, { TextButton({ move = null }) { Text(trc("finestra", "Annulla")) } }, title = { Text(tr("Sposta in una pila")) }, text = { Column(Modifier.verticalScroll(rememberScrollState())) { fun go(s: String?) { ed.stack(ids, s); move = null; done() }
        MenuRow(Icons.Plus, tr("Nuova pila")) { go(null) }; if (stack != null) MenuRow(Icons.Back, tr("Fuori dalle pile")) { go("") }
        for ((k, n) in ed.stacks) if (k != stack && ed.artworks.any { it.stack == k }) MenuRow(Icons.Stack, n, count(ed.artworks.count { it.stack == k })) { go(k) } } }) }
    if (del) DeleteDialog(ed, if (picked.size == 1) tr("Eliminare il disegno scelto?") else tr("Eliminare %1 disegni?", picked.size), picked.size, { del = false }) { ed.deleteAll(picked); done() }
}

/** Cosa fare dei disegni scelti: un formato per tutti, da condividere o da salvare. */
@Composable
private fun ExportMany(ed: Editor, l: List<Artwork>, m: Modifier, close: () -> Unit, go: (Format, Boolean, Boolean) -> Unit) = PanelCard(m.widthIn(max = 480.dp), if (l.size == 1) tr("Esporta “%1”", l[0].name) else tr("Esporta %1 disegni", l.size), trailing = { PillButton(Icons.Close, tr("Chiudi"), size = 38.dp, onClick = close) }) {
    @Composable fun line(name: String, note: String, f: Format, joined: Boolean) = Row(verticalAlignment = Alignment.CenterVertically) { Box(Modifier.weight(1f)) { MenuRow(Icons.Share, name, note) { go(f, joined, true) } }; PillButton(Icons.Save, tr("Salva %1 sul dispositivo", name), size = 42.dp) { go(f, joined, false) } }
    Column(Modifier.weight(1f, false).verticalScroll(rememberScrollState())) {
        if (l.size > 1) line(tr("Un solo PDF"), tr("Una pagina per disegno, in sRGB"), Format.PDF, true)
        for (f in listOf(Format.PNG, Format.JPEG, Format.PSD, Format.ORA, Format.TIFF, Format.PDF)) line(f.label, f.note.takeIf { f != Format.PDF } ?: tr("Un PDF per disegno, con tutte le sue pagine"), f, false)
        PdfPicker(ed)
        Text(tr("Tocca un formato per condividere, la freccia per salvare. I modelli 3D escono in GLB; nel PDF unico entra la loro anteprima."), Modifier.padding(horizontal = 6.dp, vertical = 4.dp), fontSize = 12.sp, color = skin.dim) }
}

internal fun ago(t: Long): String { val m = (System.currentTimeMillis() - t) / 60_000; if (m >= 7 * 1440) return java.text.DateFormat.getDateInstance(java.text.DateFormat.LONG, com.enricomika.prodraw.Lang.locale).format(java.util.Date(t))
    val f = android.icu.text.RelativeDateTimeFormatter.getInstance(android.icu.util.ULocale.forLocale(com.enricomika.prodraw.Lang.locale)); val last = android.icu.text.RelativeDateTimeFormatter.Direction.LAST
    return if (m < 1) f.format(android.icu.text.RelativeDateTimeFormatter.Direction.PLAIN, android.icu.text.RelativeDateTimeFormatter.AbsoluteUnit.NOW) else if (m < 60) f.format(m.toDouble(), last, android.icu.text.RelativeDateTimeFormatter.RelativeUnit.MINUTES)
    else if (m < 1440) f.format((m / 60).toDouble(), last, android.icu.text.RelativeDateTimeFormatter.RelativeUnit.HOURS) else f.format((m / 1440).toDouble(), last, android.icu.text.RelativeDateTimeFormatter.RelativeUnit.DAYS) }
private fun count(n: Int) = if (n == 1) tr("1 disegno") else tr("%1 disegni", n)

@Composable
private fun DeleteDialog(ed: Editor, title: String, n: Int, close: () -> Unit, ok: () -> Unit) = AlertDialog(close, { TextButton({ close(); ok() }) { Text(tr("Elimina"), color = skin.danger) } }, dismissButton = { TextButton(close) { Text(trc("finestra", "Annulla")) } }, title = { Text(title) }, text = { Text(if (ed.cloud.account.value?.twoWay == true) tr("Sparirà da tutti i dispositivi collegati al cloud. Dalle impostazioni del cloud si può riprendere per 30 giorni.") else if (n == 1) tr("Il disegno non si potrà recuperare.") else tr("I disegni non si potranno recuperare.")) })

/** Due dita che girano sulla scheda girano la miniatura: segue le dita e poi si ferma al quarto di giro più vicino. */
@Composable
private fun Modifier.twist(key: Any, on: Boolean, done: (Int) -> Unit): Modifier { var turn by remember(key) { mutableStateOf(0f) }; val end by androidx.compose.runtime.rememberUpdatedState(done); val may by androidx.compose.runtime.rememberUpdatedState(on)
    return pointerInput(key) { awaitEachGesture { awaitFirstDown(requireUnconsumed = false); var two = false; var sum = 0f
        // Dal secondo dito in poi il gesto è nostro: niente scorrimento e niente apertura.
        while (true) { val e = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial); val n = e.changes.count { it.pressed }; if (n >= 2 && may) { two = true; sum += e.calculateRotation(); turn = sum }; if (two) e.changes.forEach { it.consume() }; if (n == 0) break }
        if (two) { val q = Math.round(sum / 90f); turn = 0f; if (q % 4 != 0) end(Math.floorMod(q, 4)) } } }.graphicsLayer { rotationZ = turn } }

@Composable
private fun Sheet(a: Artwork, modifier: Modifier) { val img by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, a.thumb.path, a.modified, a.turn) { value = withContext(Dispatchers.IO) { a.face()?.asImageBitmap() } }
    Box(modifier.clip(RoundedCornerShape(20.dp)).background(Color(0xFFBFBFC6)).border(1.dp, Color(0x55808088), RoundedCornerShape(20.dp))) { img?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) } } }

private fun Artwork.shape() = (seenW.toFloat() / seenH).coerceIn(.4f, 2.5f)

@Composable
private fun androidx.compose.foundation.layout.BoxScope.Tick(on: Boolean) = Box(Modifier.align(Alignment.TopEnd).padding(8.dp).size(28.dp).clip(androidx.compose.foundation.shape.CircleShape).background(if (on) skin.accent else skin.pill).border(1.5.dp, if (on) skin.accent else skin.dim, androidx.compose.foundation.shape.CircleShape), Alignment.Center) { if (on) androidx.compose.material3.Icon(Icons.Check, null, Modifier.size(18.dp), tint = skin.onAccent) }

@Composable
private fun Card(ed: Editor, a: Artwork, picking: Boolean, on: Boolean, pick: () -> Unit, hold: () -> Unit, lift: () -> Unit, look: () -> Unit, move: () -> Unit) {
    var menu by remember { mutableStateOf(false) }; var rename by remember { mutableStateOf(false) }; var del by remember { mutableStateOf(false) }
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f), Alignment.Center) {
            Sheet(a, Modifier.aspectRatio(a.shape(), a.seenH > a.seenW).twist(a.id, !picking) { ed.turnThumb(a.id, it) }.dragOut(a.id, lift) { ed.parcel(a) }.clip(RoundedCornerShape(20.dp)).combinedClickable(role = Role.Button, onClickLabel = if (picking) tr("Scegli") else tr("Apri"), onLongClickLabel = tr("Scegli insieme ad altri"), onLongClick = hold, onClick = { if (picking) pick() else ed.open(a.id, ed.carried != null) }).semantics { contentDescription = tr("%1, %2 per %3 pixel, modificato %4", a.name, a.w, a.h, ago(a.modified)); if (picking) selected = on })
            if (picking) Tick(on)
            Box(Modifier.align(Alignment.BottomEnd).padding(6.dp)) { if (!picking) PillRow { PillButton(Icons.More, tr("Opzioni di %1", a.name), size = 28.dp) { menu = true } }
                DropdownMenu(menu, { menu = false }, shape = RoundedCornerShape(24.dp)) { Column(Modifier.padding(horizontal = 8.dp).widthIn(min = 210.dp)) { MenuRow(Icons.Eye, tr("Anteprima")) { menu = false; look() }; MenuRow(Icons.Pencil, tr("Rinomina")) { menu = false; rename = true }; MenuRow(Icons.Rotate, tr("Gira la miniatura")) { ed.turnThumb(a.id) }; MenuRow(Icons.Copy, tr("Duplica")) { menu = false; ed.duplicate(a.id) }
                    MenuRow(Icons.Stack, tr("Sposta in una pila")) { menu = false; move() }; if (a.stack.isNotEmpty()) MenuRow(Icons.Back, tr("Togli dalla pila")) { menu = false; ed.unstack(listOf(a.id)) }; MenuRow(Icons.Trash, tr("Elimina"), danger = true) { menu = false; del = true } } } }
        }
        Text(a.name, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis); Text("${a.w} × ${a.h}", fontSize = 12.sp, color = skin.dim)
    }
    if (rename) NameDialog(tr("Nome del disegno"), a.name, { rename = false }) { ed.rename(a.id, it) }
    if (del) DeleteDialog(ed, tr("Eliminare \"%1\"?", a.name), 1, { del = false }) { ed.delete(a.id) }
}

@Composable
private fun StackCard(ed: Editor, s: Item.Many, picking: Boolean, on: Boolean, hold: () -> Unit, pick: () -> Unit) {
    var menu by remember { mutableStateOf(false) }; var rename by remember { mutableStateOf(false) }; var del by remember { mutableStateOf(false) }; val ids = s.list.map { it.id }
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(26.dp)).combinedClickable(role = Role.Button, onClickLabel = if (picking) tr("Scegli") else tr("Apri"), onLongClickLabel = tr("Scegli insieme ad altri"), onLongClick = hold, onClick = { if (picking) pick() else ed.stackOpen = s.id }).semantics { contentDescription = tr("Pila “%1”, %2", s.name, count(s.list.size)); if (picking) selected = on }, Alignment.Center) {
            s.list.take(3).withIndex().reversed().forEach { (i, a) -> Sheet(a, Modifier.fillMaxSize(.8f).wrapContentSize().aspectRatio(a.shape(), a.seenH > a.seenW).graphicsLayer { rotationZ = listOf(0f, 7f, -7f)[i]; translationX = listOf(0f, 7f, -7f)[i].dp.toPx() }) }
            if (picking) Tick(on)
            Box(Modifier.align(Alignment.BottomEnd).padding(6.dp)) { if (!picking) PillRow { PillButton(Icons.More, tr("Opzioni di %1", s.name), size = 28.dp) { menu = true } }
                DropdownMenu(menu, { menu = false }, shape = RoundedCornerShape(24.dp)) { Column(Modifier.padding(horizontal = 8.dp).widthIn(min = 210.dp)) { MenuRow(Icons.Pencil, tr("Rinomina")) { menu = false; rename = true }; MenuRow(Icons.Copy, tr("Duplica i disegni")) { menu = false; ed.duplicateAll(ids) }; MenuRow(Icons.Gallery, tr("Separa")) { menu = false; ed.unstack(ids) }; MenuRow(Icons.Trash, tr("Elimina tutto"), danger = true) { menu = false; del = true } } } }
        }
        Text(s.name, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold); Text(count(s.list.size), fontSize = 12.sp, color = skin.dim)
    }
    if (rename) NameDialog(tr("Nome della pila"), s.name, { rename = false }) { ed.renameStack(s.id, it) }
    if (del) DeleteDialog(ed, tr("Eliminare la pila \"%1\" con %2?", s.name, count(ids.size)), ids.size, { del = false }) { ed.deleteAll(ids) }
}

/** Come si danno le misure di una tela nuova; [inch] è quante unità fanno un pollice. */
enum class Measure(val raw: String, val sign: String, val inch: Float, val digits: Int) { PX("Pixel", "px", 1f, 0), CM("Centimetri", "cm", 2.54f, 2), MM("Millimetri", "mm", 25.4f, 1), INCH("Pollici", "in", 1f, 2); val label get() = tr(raw) }

@Composable
private fun NewCanvas(ed: Editor, close: () -> Unit) {
    val m = LocalContext.current.resources.displayMetrics; val lim = min(ed.engine.maxTexture, Editor.MAX_SIDE)
    data class Pre(val n: String, val w: Int, val h: Int, val dpi: Int = 300)
    val presets = listOf(Pre(tr("Schermo"), m.widthPixels, m.heightPixels, 264), Pre(tr("Quadrata"), 2048, 2048), Pre("A4", 2480, 3508), Pre("A5", 1748, 2480), Pre("4K", 3840, 2160, 72), Pre(tr("Verticale 9:16"), 1080, 1920, 72), Pre(tr("Foto 10 × 15"), 1181, 1772))
    var sel by remember { mutableStateOf<Pre?>(presets[1]) }; var w by remember { mutableStateOf(2048) }; var h by remember { mutableStateOf(2048) }; var dpi by remember { mutableStateOf(300) }; var bg by remember { mutableStateOf(0xFFFFFFFF.toInt()) }
    var space by remember { mutableStateOf(com.enricomika.prodraw.engine.Space.SRGB) }
    var depth by remember { mutableStateOf(8) }; var mine by remember { mutableStateOf<com.enricomika.prodraw.io.CanvasFormat?>(null) }; var naming by remember { mutableStateOf(false) }; var unit by remember { mutableStateOf(ed.settingsUnit) }; var lapse by remember { mutableStateOf(ed.prefs.lapseQuality) }; val layers = ed.engine.maxLayers(w.coerceAtLeast(1), h.coerceAtLeast(1), depth); val ok = w in 16..lim && h in 16..lim
    AlertDialog(close, { TextButton({ close(); ed.create(w, h, dpi.coerceIn(30, 1200), bg, space, depth, lapse.takeIf { it != ed.prefs.lapseQuality }) }, enabled = ok) { Text(tr("Crea")) } }, dismissButton = { TextButton(close) { Text(trc("finestra", "Annulla")) } }, title = { Text(tr("Nuova tela")) }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(12.dp)) {
            Chips<Pre?>(presets, sel, { it!!.n }) { p -> sel = p; mine = null; w = p!!.w; h = p.h; dpi = p.dpi }
            if (ed.formats.isNotEmpty()) { Label(tr("I tuoi formati")); Chips(ed.formats, mine, { it!!.name }) { f -> mine = f; sel = null; w = f!!.w; h = f.h; dpi = f.dpi; bg = f.bg; space = com.enricomika.prodraw.engine.Space.parse(f.space); depth = if (ed.engine.deepSupported) f.depth else 8 } }
            fun paper(px: Int): Float = px * unit.inch / dpi.coerceAtLeast(1)
            fun dots(v: Float, at: Int = dpi): Int = (v / unit.inch * at).roundToInt().coerceIn(1, 99999)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (unit == Measure.PX) { NumField(tr("Larghezza"), w, Modifier.weight(1f)) { w = it; sel = null; mine = null }; NumField(tr("Altezza"), h, Modifier.weight(1f)) { h = it; sel = null; mine = null } }
                else { MeasureField(tr("Larghezza"), paper(w), Modifier.weight(1f), {}, digits = unit.digits, unit = unit.sign) { w = dots(it); sel = null; mine = null }; MeasureField(tr("Altezza"), paper(h), Modifier.weight(1f), {}, digits = unit.digits, unit = unit.sign) { h = dots(it); sel = null; mine = null } }
                // Con le misure della carta cambiare i DPI cambia i pixel, non il foglio.
                NumField("DPI", dpi, Modifier.weight(.8f)) { n -> if (unit != Measure.PX && n in 30..1200) { val pw = paper(w); val ph = paper(h); w = dots(pw, n); h = dots(ph, n); sel = null }; dpi = n; mine = null } }
            Chips(Measure.entries, unit, { it.label }) { unit = it; ed.settingsUnit = it }
            mine.let { f -> if (f != null) Chip(tr("Togli “%1” dai tuoi formati", f.name), icon = Icons.Trash) { ed.removeFormat(f); mine = null } else Chip(tr("Salva questo formato"), icon = Icons.Save, enabled = ok) { naming = true } }
            Label(tr("Oppure un solido 3D da dipingere")); Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp)) { for (s in com.enricomika.prodraw.engine.Solids.entries) Chip(s.label, icon = Icons.Cube) { close(); ed.createModel(s) } }
            Text(tr("I tuoi modelli OBJ, GLB, glTF, STL e USDZ si aprono con Importa."), fontSize = 12.sp, color = skin.dim)
            Label(tr("Sfondo")); Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { for (c in listOf(0xFFFFFFFF, 0xFFF6EFE2, 0xFFB9B9C0, 0xFF24242A).map { it.toInt() }) Box(Modifier.size(42.dp).clip(androidx.compose.foundation.shape.CircleShape).background(Color(c)).border(if (c == bg) 3.dp else 1.dp, if (c == bg) skin.accent else skin.line, androidx.compose.foundation.shape.CircleShape).combinedClickable { bg = c; mine = null }.semantics { contentDescription = com.enricomika.prodraw.io.Tints.name(c); chosen(c == bg) }) }
            SpacePicker(ed, space) { space = it; mine = null }; DepthPicker(ed, depth) { depth = it; mine = null }
            if (ed.prefs.lapse) { Label(tr("Registrazione del time-lapse")); Chips(com.enricomika.prodraw.io.LapseQuality.entries, lapse, { it.label }) { lapse = it } }
            Text(if (ok) tr("Fino a %1 livelli su questo dispositivo", layers).let { if (unit == Measure.PX) it else "$w × $h px · $it" } else tr("Ogni lato deve essere tra 16 e %1 pixel", lim), fontSize = 13.sp, color = if (ok) skin.dim else skin.danger)
        } })
    if (naming) NameDialog(tr("Nome del formato"), "$w × $h", { naming = false }) { n -> com.enricomika.prodraw.io.CanvasFormat(n, w, h, dpi.coerceIn(30, 1200), bg, space.code(), depth).let { ed.saveFormat(it); mine = it; sel = null } }
}
