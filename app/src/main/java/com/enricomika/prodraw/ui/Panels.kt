package com.enricomika.prodraw.ui

import com.enricomika.prodraw.engine.Space
import com.enricomika.prodraw.engine.Node
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.foundation.horizontalScroll
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.enricomika.prodraw.Editor
import com.enricomika.prodraw.Panel
import com.enricomika.prodraw.brush.Brush
import com.enricomika.prodraw.brush.Defaults
import com.enricomika.prodraw.brush.Group
import com.enricomika.prodraw.brush.MINE
import com.enricomika.prodraw.brush.P
import com.enricomika.prodraw.engine.Blend
import com.enricomika.prodraw.engine.Filter
import com.enricomika.prodraw.engine.Layer
import com.enricomika.prodraw.engine.Textures
import com.enricomika.prodraw.io.FingerMode
import com.enricomika.prodraw.engine.animated
import com.enricomika.prodraw.engine.paged
import com.enricomika.prodraw.io.Format
import kotlin.math.roundToInt

// ==== Livelli ====

private class Line(val node: Node, val depth: Int)
/** Dove finirebbe ciò che si trascina: gruppo, elemento sotto, riga da evidenziare e posizione della linea. */
private class Drop(val parent: Int, val below: Int?, val into: Int?, val line: Int?)

private fun lines(nodes: List<Node>, depth: Int, closed: Int?, o: ArrayList<Line> = ArrayList()): List<Line> { for (n in nodes.reversed()) { o += Line(n, depth); if (n is Node.Branch && n.group.open && n.id != closed) lines(n.children, depth + 1, closed, o) }; return o }

/** [i]: riga trascinata, [pos]: posizione attuale in righe, [side]: spostamento orizzontale (-1, 0, 1), per scegliere se entrare nel gruppo che finisce lì. */
private fun dropAt(rows: List<Line>, i: Int, pos: Float, side: Int): Drop {
    val me = rows[i].node
    rows.indices.firstOrNull { it != i && kotlin.math.abs(pos - it) < .3f && (rows[it].node as? Node.Branch)?.group?.open == false }?.let { val g = rows[it].node as Node.Branch; return Drop(g.id, g.children.last().id, g.id, null) }
    val k = rows.indices.count { if (it < i) pos > it + .5f else it > i && pos > it - .5f }; val rest = rows.filterIndexed { n, _ -> n != i }
    val up = rest.getOrNull(k - 1)?.node; val lo = rest.getOrNull(k)?.node
    if (up is Node.Branch && up.group.open) return Drop(up.id, up.children.lastOrNull { it.id != me.id }?.id, null, k)
    if (up != null && up.parent != 0 && up.parent != lo?.parent && (side > 0 || side == 0 && me.parent == up.parent)) return Drop(up.parent, null, null, k)
    return Drop(lo?.parent ?: 0, lo?.id, null, k)
}

@Composable
fun LayersPanel(ed: Editor, modifier: Modifier) {
    val st by ed.engine.state.collectAsState(); val thumbs by ed.engine.thumbs.collectAsState(); val doc = st.doc ?: return; val e = ed.engine; val paint = LocalPaint.current
    var open by remember { mutableStateOf<Int?>(null) }; var multi by remember { mutableStateOf(false) }
    var drag by remember { mutableStateOf<Int?>(null) }; var dy by remember { mutableStateOf(0f) }; var dx by remember { mutableStateOf(0f) }
    val dens = LocalDensity.current; val rowH = with(dens) { 62.dp.toPx() }; val step = with(dens) { 26.dp.toPx() }; val rows = remember(doc.tree, drag) { lines(doc.tree, 0, drag) }
    fun target(id: Int): Drop? { val i = rows.indexOfFirst { it.node.id == id }; return if (i < 0) null else dropAt(rows, i, i + dy / rowH, if (dx > step) 1 else if (dx < -step) -1 else 0) }
    fun pick(id: Int) { ed.picked = if (id in ed.picked) ed.picked - id else ed.picked + id }
    val away = drag != null && dx < -step * 5; val at = if (away) null else drag?.let { target(it) }; val picking = multi || ed.picked.isNotEmpty()
    PanelCard(modifier, "Livelli", trailing = {
        Text("${doc.layers.size}/${remember(doc.w, doc.h, doc.depth) { e.maxLayers(doc.w, doc.h) }}", color = skin.dim, fontSize = 13.sp)
        PillButton(Icons.Pick, "Scegli più livelli", picking, size = 38.dp) { if (picking) { multi = false; ed.picked = emptySet() } else { multi = true; open = null } }
        if (ed.hasModel) PillButton(Icons.Shine, "Nuovo livello di materiale", size = 38.dp) { e.addMaterial() }
        PillButton(Icons.Plus, "Nuovo livello", size = 38.dp) { e.addLayer() }
    }) {
        PartsRow(ed, doc)
        Column(Modifier.weight(1f, false).verticalScroll(rememberScrollState())) {
            var n = -1
            rows.forEach { r -> androidx.compose.runtime.key(r.node.id) { val node = r.node; val id = node.id; val dragged = drag == id
                if (!dragged) n++; val here = !dragged && at?.line == n
                Box(Modifier.fillMaxWidth().height(6.dp), Alignment.Center) { if (here) Box(Modifier.fillMaxWidth().padding(start = (12 * r.depth).dp).height(3.dp).clip(CircleShape).background(skin.accent)) }
                val end by rememberUpdatedState { if (away) ed.carry(if (id in ed.picked) ed.picked else listOf(id)) else target(id)?.let { t -> if (kotlin.math.abs(dy) > rowH * .3f || kotlin.math.abs(dx) > step) e.place(if (id in ed.picked) ed.picked else listOf(id), t.parent, t.below) }; drag = null }
                val grip = Modifier.pointerInput(id) { detectDragGestures(onDragStart = { open = null; drag = id; dy = 0f; dx = 0f }, onDragCancel = { drag = null }, onDragEnd = { end() }) { c, d -> c.consume(); dy += d.y; dx += d.x } }
                // Scorrere verso destra aggiunge o toglie dalla scelta, senza cambiare il livello attivo.
                val swipe = Modifier.pointerInput(id) { var sum = 0f; detectHorizontalDragGestures(onDragStart = { sum = 0f }, onDragEnd = { if (sum > step * 1.5f) { open = null; pick(id) } }) { c, d -> sum += d; c.consume() } }
                Column(Modifier.zIndex(if (dragged) 1f else 0f).offset { IntOffset(if (dragged) (if (away) dx.roundToInt() else dx.roundToInt().coerceIn(-step.toInt(), step.toInt())) else 0, if (dragged) dy.roundToInt() else 0) }.padding(start = (12 * r.depth).dp)) {
                    if (node is Node.Leaf) { val l = node.layer; val active = id == doc.activeId
                        LayerRow(ed, l, active, doc.editMask && active, id in ed.picked, doc.chain(l.group).any { doc.groupOf(it)?.visible == false }, thumbs[id], thumbs[-id], onClick = {
                            if (picking) pick(id) else if (active && !doc.editMask) open = if (open == id) null else id else { open = null; e.touch { it.copy(activeId = id, editMask = false) } } }, swipe, grip)
                        if (open == id && active && drag == null) LayerOptions(ed, l, doc.below(id))
                    } else { val b = node as Node.Branch
                        GroupRow(ed, b, open == id, id in ed.picked, at?.into == id, onClick = { if (picking) pick(id) else open = if (open == id) null else id }, swipe, grip)
                        if (open == id && drag == null) GroupOptions(ed, b, doc.below(id) != null) }
                }
            } }
            Box(Modifier.fillMaxWidth().height(6.dp), Alignment.Center) { if (at?.line != null && at.line > n) Box(Modifier.fillMaxWidth().height(3.dp).clip(CircleShape).background(skin.accent)) }
        }
        if (away) Text("Lascia qui per portarlo in un altro disegno", Modifier.padding(horizontal = 6.dp), fontSize = 13.sp, color = skin.accent)
        if (picking) { val ids = ed.picked; fun go(f: () -> Unit) { f(); ed.picked = emptySet(); multi = false }; val some = ids.isNotEmpty()
            Text(if (some) doc.roots(ids).size.let { if (it == 1) "1 scelto" else "$it scelti" } else "Tocca i livelli da scegliere", Modifier.padding(horizontal = 6.dp), fontSize = 12.sp, color = skin.dim)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Chip("Raggruppa", icon = Icons.Folder, enabled = some) { go { e.groupNodes(ids) } }; Chip("Trasforma", icon = Icons.Transform, enabled = some) { ed.startTransform(); go {} }
                Chip("Porta in un altro disegno", icon = Icons.Hand, enabled = some) { ed.carry(ids); multi = false }; Chip("Unisci", icon = Icons.Merge, enabled = ids.size > 1) { go { e.mergeNodes(ids) } }; Chip("Elimina", icon = Icons.Trash, danger = true, enabled = some) { go { e.deleteNodes(ids) } } } }
        else Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(skin.raised).padding(8.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            Box(Modifier.size(46.dp, 34.dp).clip(RoundedCornerShape(10.dp)).background(paint(doc.background)).border(1.dp, skin.line, RoundedCornerShape(10.dp)).clickable { val c = ed.color; e.edit("bg") { it.copy(background = c, backgroundVisible = true) } }.semantics { contentDescription = "Usa il colore attuale come sfondo" })
            Column(Modifier.weight(1f)) { Text("Sfondo", fontSize = 14.sp); Text("Tocca il riquadro per usare il colore attuale", fontSize = 11.sp, color = skin.dim) }
            PillButton(if (doc.backgroundVisible) Icons.Eye else Icons.EyeOff, "Mostra o nascondi lo sfondo", size = 36.dp) { e.edit { it.copy(backgroundVisible = !it.backgroundVisible) } } }
    }
}

@Composable
private fun GroupRow(ed: Editor, b: Node.Branch, on: Boolean, picked: Boolean, into: Boolean, onClick: () -> Unit, swipe: Modifier, grip: Modifier) { val s = skin; val sh = RoundedCornerShape(18.dp); val g = b.group
    Row(Modifier.fillMaxWidth().height(56.dp).clip(sh).background(if (picked) s.accent.copy(alpha = .16f) else s.raised).border(if (on || picked || into) 1.5.dp else 0.dp, if (into) s.accent else if (picked) s.accent.copy(alpha = .7f) else if (on) s.dim else Color.Transparent, sh).then(swipe).clickable(onClick = onClick).padding(horizontal = 7.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
        PillButton(if (g.open) Icons.Down else Icons.Next, if (g.open) "Chiudi ${g.name}" else "Apri ${g.name}", size = 34.dp) { ed.engine.touch { it.updateGroup(g.id) { x -> x.copy(open = !x.open) } } }
        Icon(Icons.Folder, null, Modifier.size(22.dp), tint = s.accent)
        Column(Modifier.weight(1f)) { Text(g.name, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold); val n = b.leaves().size
            Text(listOfNotNull(if (n == 1) "1 livello" else "$n livelli", g.blend?.label, "${(g.opacity * 100).roundToInt()}%".takeIf { g.opacity < 1f }).joinToString(" · "), fontSize = 11.sp, color = s.dim, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        PillButton(if (g.visible) Icons.Eye else Icons.EyeOff, if (g.visible) "Nascondi ${g.name}" else "Mostra ${g.name}", size = 34.dp, tint = if (g.visible) null else s.dim) { ed.engine.edit { it.updateGroup(g.id) { x -> x.copy(visible = !x.visible) } } }
        Box(grip.size(26.dp, 40.dp), Alignment.Center) { Icon(Icons.Grip, "Trascina per riordinare", Modifier.size(18.dp), tint = s.dim) }
    }
}

@Composable
private fun GroupOptions(ed: Editor, b: Node.Branch, hasBelow: Boolean) { val e = ed.engine; val g = b.group; var rename by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 6.dp), Arrangement.spacedBy(8.dp)) {
        PillSlider("Opacità", g.opacity, 0f, 1f) { v -> e.edit("gop${g.id}") { it.updateGroup(g.id) { x -> x.copy(opacity = v) } } }
        Chips(listOf<Blend?>(null) + Blend.entries, g.blend, { it?.label ?: "Passante" }) { m -> e.edit("gbl${g.id}") { it.updateGroup(g.id) { x -> x.copy(blend = m) } } }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Chip("Trasforma tutto", icon = Icons.Transform) { ed.startTransform(listOf(g.id)) }; Chip("Duplica", icon = Icons.Copy) { e.duplicateLayer(g.id) }; Chip("Porta in un altro disegno", icon = Icons.Hand) { ed.carry(listOf(g.id)) }
            Chip("Unisci in un livello", icon = Icons.Merge) { e.flattenGroup(g.id) }; if (hasBelow) Chip("Raggruppa col sotto", icon = Icons.Folder) { e.combineDown(g.id) }
            Chip("Separa", icon = Icons.Layers) { e.ungroup(g.id) }; Chip("Rinomina", icon = Icons.Pencil) { rename = true }; Chip("Elimina", icon = Icons.Trash, danger = true) { e.deleteLayer(g.id) } }
    }
    if (rename) NameDialog("Nome del gruppo", g.name, { rename = false }) { n -> e.edit { it.updateGroup(g.id) { x -> x.copy(name = n) } } }
}

@Composable
private fun LayerRow(ed: Editor, l: Layer, active: Boolean, maskActive: Boolean, picked: Boolean, faded: Boolean, thumb: Bitmap?, mask: Bitmap?, onClick: () -> Unit, swipe: Modifier, grip: Modifier) {
    val s = skin; val sh = RoundedCornerShape(18.dp)
    Row(Modifier.fillMaxWidth().padding(start = if (l.clip) 16.dp else 0.dp).height(56.dp).clip(sh).alpha(if (faded) .55f else 1f).background(if (active) s.accent.copy(alpha = .22f) else if (picked) s.accent.copy(alpha = .16f) else s.raised).border(if (active || picked) 1.5.dp else 0.dp, if (active) s.accent else if (picked) s.accent.copy(alpha = .7f) else Color.Transparent, sh).then(swipe).clickable(onClick = onClick).padding(horizontal = 7.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        if (l.clip) Icon(Icons.Clip, "Maschera di ritaglio", Modifier.size(16.dp), tint = s.dim)
        Thumb(thumb, active && !maskActive && l.mask != null, Modifier.dragOut(l) { ed.parcel(l, thumb) }) { if (l.mask == null) onClick() else ed.engine.touch { it.copy(activeId = l.id, editMask = false) } }
        if (l.mask != null) Thumb(mask, maskActive, Modifier.alpha(if (l.maskOn) 1f else .4f)) { ed.engine.touch { it.copy(activeId = l.id, editMask = true) } }
        Column(Modifier.weight(1f)) {
            Text(l.name, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal)
            val info = listOfNotNull(l.blend.label.takeIf { l.blend != Blend.NORMAL }, "${(l.opacity * 100).roundToInt()}%".takeIf { l.opacity < 1f }, "testo".takeIf { l.text != null }, "materiale".takeIf { l.material }, "bloccato".takeIf { l.locked }, "privato".takeIf { l.secret }, "alfa".takeIf { l.alphaLock }, "riferimento".takeIf { l.reference }, "non assistito".takeIf { ed.guide.type != com.enricomika.prodraw.engine.GuideType.NONE && ed.guide.assist && !l.assist }).joinToString(" · ")
            if (info.isNotEmpty()) Text(info, fontSize = 11.sp, color = s.dim, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        PillButton(if (l.visible) Icons.Eye else Icons.EyeOff, if (l.visible) "Nascondi ${l.name}" else "Mostra ${l.name}", size = 34.dp, tint = if (l.visible) null else s.dim) { ed.engine.edit { it.update(l.id) { x -> x.copy(visible = !x.visible) } } }
        Box(grip.size(26.dp, 40.dp), Alignment.Center) { Icon(Icons.Grip, "Trascina per riordinare", Modifier.size(18.dp), tint = s.dim) }
    }
}

@Composable
private fun Thumb(b: Bitmap?, ring: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) = Box(modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).background(Color(0xFFBFBFC6)).border(if (ring) 2.dp else 0.dp, if (ring) skin.accent else Color.Transparent, RoundedCornerShape(12.dp)).clickable(onClick = onClick), Alignment.Center) { if (b != null) Image(b.asImageBitmap(), null, contentScale = ContentScale.Fit) }

@Composable
private fun LayerOptions(ed: Editor, l: Layer, below: Node?) {
    val hasBelow = below != null
    val e = ed.engine; var rename by remember { mutableStateOf(false) }
    fun set(f: (Layer) -> Layer) = e.edit { it.update(l.id, f) }
    Column(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 6.dp), Arrangement.spacedBy(8.dp)) {
        PillSlider("Opacità", l.opacity, 0f, 1f) { v -> e.edit("op${l.id}") { it.update(l.id) { x -> x.copy(opacity = v) } } }
        Chips(Blend.entries, l.blend, { it.label }) { b -> e.edit("bl${l.id}") { it.update(l.id) { x -> x.copy(blend = b) } } }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (l.text != null) Chip("Modifica testo", icon = Icons.Text) { ed.editText(l.id) }
            Chip("Blocca", l.locked, Icons.Lock) { set { it.copy(locked = !it.locked) } }
            Chip("Privato", l.secret, Icons.EyeOff) { set { it.copy(secret = !it.secret) }; if (!l.secret) ed.message = "Privato: non compare nelle esportazioni e nelle anteprime della galleria" }
            Chip("Blocca alfa", l.alphaLock, Icons.Lock) { set { it.copy(alphaLock = !it.alphaLock) } }
            if (hasBelow) Chip("Ritaglio", l.clip, Icons.Clip) { set { it.copy(clip = !it.clip) } }
            if (l.mask == null) Chip("Maschera", icon = Icons.Mask) { e.addMask(l.id) }
            else { Chip("Maschera attiva", l.maskOn, Icons.Mask) { set { it.copy(maskOn = !it.maskOn) } }; Chip("Togli maschera", icon = Icons.Mask) { e.edit { it.update(l.id) { x -> x.copy(mask = null, maskOn = true) }.copy(editMask = false) } } }
            if (ed.guide.type != com.enricomika.prodraw.engine.GuideType.NONE) Chip("Segui le guide", ed.guide.assist && l.assist, Icons.Magnet) { ed.assist(l, !(ed.guide.assist && l.assist)) }
            Chip("Riferimento", l.reference, Icons.Pin) { e.edit { d -> d.copy(layers = d.layers.map { it.copy(reference = it.id == l.id && !l.reference) }) } }
            Chip("Seleziona", icon = Icons.Select) { e.selectLayer(l.id); if (ed.mode != com.enricomika.prodraw.Mode.SELECT) ed.startSelect() }
            Chip("Riempi", icon = Icons.Bucket) { e.fillLayer(ed.ink) }
            Chip("Inverti", icon = Icons.Invert) { e.invert() }
            Chip("Svuota", icon = Icons.Clear) { e.clearLayer() }
            Chip("Duplica", icon = Icons.Copy) { e.duplicateLayer(l.id) }; Chip("Porta in un altro disegno", icon = Icons.Hand) { ed.carry(listOf(l.id)) }
            if (hasBelow) { Chip("Unisci giù", icon = Icons.Merge) { e.mergeDown(l.id) }; Chip(if (below is Node.Branch) "Metti in ${below.name}" else "Raggruppa col sotto", icon = Icons.Folder) { e.combineDown(l.id) } }
            Chip("Rinomina", icon = Icons.Pencil) { rename = true }
            Chip("Elimina", icon = Icons.Trash, danger = true) { e.deleteLayer(l.id) }
        }
    }
    if (rename) NameDialog("Nome del livello", l.name, { rename = false }) { n -> set { it.copy(name = n) } }
}

@Composable
fun NameDialog(title: String, initial: String, close: () -> Unit, ok: (String) -> Unit) {
    var t by remember { mutableStateOf(initial) }
    AlertDialog(close, { TextButton({ if (t.isNotBlank()) ok(t.trim()); close() }) { Text("Salva") } }, dismissButton = { TextButton(close) { Text("Annulla") } }, title = { Text(title) }, text = { OutlinedTextField(t, { t = it }, singleLine = true, shape = CircleShape) })
}

// ==== Pennelli ====

private val previews = mutableStateMapOf<Brush, Bitmap>()

@Composable
fun StrokePreview(ed: Editor, b: Brush, modifier: Modifier) {
    // Chi cambia colore si vede a colori, con due tinte fisse; gli altri prendono quella dei testi.
    val colored = b.lively && P.entries.any { it.group == Group.COLOR && kotlin.math.abs(b[it]) > .15f }
    LaunchedEffect(b) { if (b !in previews) ed.engine.brushPreview(b, 420, 120, if (colored) 0xFF3FA7D6.toInt() else -1, 0xFFFF7A59.toInt()) { if (previews.size > 150) previews.clear(); previews[b] = it } }
    Box(modifier) { previews[b]?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit, colorFilter = if (colored) null else ColorFilter.tint(skin.text)) } }
}

@Composable
fun BrushPanel(ed: Editor, modifier: Modifier, share: (java.io.File, String) -> Unit) {
    val cur = ed.brush; val sets = listOf("Recenti") + ed.brushSets; var asking by remember { mutableStateOf(0) }; var query by remember { mutableStateOf<String?>(null) }
    var set by rememberSaveable(ed.tool) { mutableStateOf(cur.category) }; if (set !in sets) set = MINE; val mine = set !in Defaults.sets && set != "Recenti"
    val files = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { ed.importBrushes(it) { n -> set = n } }
    PanelCard(modifier, if (ed.cloning) "Clona con" else when (ed.tool) { com.enricomika.prodraw.engine.Tool.BRUSH -> "Pennelli"; com.enricomika.prodraw.engine.Tool.SMUDGE -> "Sfuma con"; else -> "Cancella con" }, trailing = {
        PillButton(Icons.Search, "Cerca un pennello", query != null, size = 38.dp) { query = if (query == null) "" else null }
        PillButton(Icons.Save, "Importa pennelli da file", size = 38.dp) { files.launch(arrayOf("*/*")) }
        PillButton(Icons.Plus, "Nuovo pennello", size = 38.dp) { ed.editing = ed.newBrush(); ed.panel = Panel.STUDIO }
        PillButton(Icons.Pencil, "Modifica pennello", size = 38.dp) { ed.editing = cur; ed.panel = Panel.STUDIO } }) {
        val find = remember { androidx.compose.ui.focus.FocusRequester() }
        if (query != null) { OutlinedTextField(query!!, { query = it }, Modifier.fillMaxWidth().focusRequester(find), placeholder = { Text("Nome o categoria") }, singleLine = true, shape = CircleShape, leadingIcon = { Icon(Icons.Search, null, Modifier.size(20.dp)) }); LaunchedEffect(Unit) { runCatching { find.requestFocus() } } }
        val search = query?.trim().orEmpty()
        Row(Modifier.weight(1f, false), Arrangement.spacedBy(10.dp)) {
            if (search.isEmpty()) LazyColumn(Modifier.width(112.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) { items(sets) { s ->
                Box(Modifier.fillMaxWidth().height(40.dp).clip(CircleShape).background(if (s == set) skin.accent.copy(alpha = .24f) else Color.Transparent).clickable { set = s }.padding(horizontal = 12.dp), Alignment.CenterStart) { Text(s, fontSize = 13.sp, maxLines = 1, color = if (s == set) skin.accent else skin.text) } } }
            val list = if (search.isNotEmpty()) ed.findBrushes(search) else if (set == "Recenti") ed.recent.mapNotNull { id -> ed.library.firstOrNull { it.id == id } } else ed.library.filter { it.category == set }
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items(list, key = { it.id }) { b -> val on = b.id == cur.id
                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(if (on) skin.accent.copy(alpha = .22f) else skin.raised).border(if (on) 1.5.dp else 0.dp, if (on) skin.accent else Color.Transparent, RoundedCornerShape(18.dp))
                        .combinedClickable(onLongClick = { ed.editing = b; ed.panel = Panel.STUDIO }) { if (on) { ed.editing = b; ed.panel = Panel.STUDIO } else ed.chooseBrush(b) }.padding(horizontal = 12.dp, vertical = 7.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) { Text(b.name, Modifier.weight(1f), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis); val note = if (search.isNotEmpty() || set == "Recenti") b.category else if (b.dual != null) "doppio" else ""; if (note.isNotEmpty()) Text(note, fontSize = 11.sp, color = skin.dim, maxLines = 1) }; StrokePreview(ed, b, Modifier.fillMaxWidth().height(46.dp)) } }
                if (search.isEmpty() && mine && list.isNotEmpty()) item { FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { Chip("Condividi tutti", icon = Icons.Share) { ed.exportBrushes(list, if (set == MINE) "Pennelli ProDraw" else set, share) }
                    if (set != MINE) { Chip("Rinomina", icon = Icons.Pencil) { asking = 1 }; Chip("Elimina la raccolta", icon = Icons.Trash, danger = true) { asking = 2 } } } }
                if (list.isEmpty()) item { Text(if (search.isNotEmpty()) "Nessun pennello con questo nome." else if (set == "Recenti") "Qui compaiono gli ultimi pennelli usati." else "Qui trovi i pennelli creati da te. Usa + per farne uno, duplica un pennello esistente dall'editor, oppure importane da file: .abr di Photoshop, .brush e .brushset, .probrush di ProDraw, o un'immagine da usare come punta.", Modifier.padding(8.dp), fontSize = 13.sp, color = skin.dim) }
            }
        }
        Text("Tocca di nuovo il pennello scelto per modificarlo.", fontSize = 12.sp, color = skin.dim)
        if (asking == 1) NameDialog("Nome della raccolta", set, { asking = 0 }) { n -> ed.renameSet(set, n); set = n.trim().ifEmpty { set } }
        if (asking == 2) androidx.compose.material3.AlertDialog({ asking = 0 }, { TextButton({ asking = 0; ed.removeSet(set); set = MINE }) { Text("Elimina", color = skin.danger) } }, dismissButton = { TextButton({ asking = 0 }) { Text("Annulla") } }, title = { Text("Eliminare “$set”?") }, text = { Text("Spariscono tutti i pennelli della raccolta. I disegni già fatti non cambiano.") })
    }
}

@Composable
fun StudioPanel(ed: Editor, modifier: Modifier) {
    val b = ed.editing ?: return; var group by rememberSaveable { mutableStateOf(Group.STROKE) }; val builtIn = Defaults.brushes.any { it.id == b.id }
    var tip by remember { mutableStateOf(0) }; var second by remember { mutableStateOf(false) }
    // Di un pennello doppio si ritocca una punta alla volta, con gli stessi comandi.
    val two = second && b.dual != null; val t = if (two) b.dual else b; fun set(n: Brush) { ed.editing = if (two) b.copy(dual = n) else n }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { u -> if (u != null) ed.importTip(u) { n -> set(if (tip == 0) t.copy(shape = n) else if (tip == 2) sheened(t, n) else t.copy(grain = n).let { g -> if (g[P.GRAIN_DEPTH] == 0f) g.with(P.GRAIN_DEPTH, .8f) else g }) } }
    fun done() { ed.saveBrush(b); if (ed.cfg.brush != b.id) ed.chooseBrush(b); ed.editing = null; ed.panel = Panel.BRUSHES }
    PanelCard(modifier, "Editor pennello", trailing = { PillButton(Icons.Close, "Chiudi senza salvare", size = 38.dp) { ed.editing = null; ed.panel = Panel.BRUSHES }; PillButton(Icons.Check, "Salva pennello", true, size = 38.dp) { done() } }) {
        Box(Modifier.fillMaxWidth().height(92.dp).clip(RoundedCornerShape(20.dp)).background(skin.raised)) { StrokePreview(ed, b, Modifier.fillMaxSize().padding(8.dp)) }
        if (b.dual != null) Chips(listOf(false, true), two, { if (it) "Seconda punta" else "Punta principale" }) { second = it; if (it && (group in whole)) group = Group.SHAPE }
        Chips(if (two) Group.entries - whole else Group.entries, group, { it.label }) { group = it }
        Column(Modifier.weight(1f, false).verticalScroll(rememberScrollState()), Arrangement.spacedBy(7.dp)) {
            if (group == Group.SHAPE) { Label("Punta"); TipChips(Textures.shapes, t.shape, { set(t.copy(shape = it)) }) { tip = 0; pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) } }
            if (group == Group.GRAIN) { Label("Texture"); TipChips(Textures.grains, t.grain, { g -> set(t.copy(grain = g).let { if (g.isNotEmpty() && it[P.GRAIN_DEPTH] == 0f) it.with(P.GRAIN_DEPTH, .8f) else it }) }) { tip = 1; pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) } }
            if (group == Group.MATTER) Text("Solo sui modelli 3D: insieme al colore il tratto lascia questo metallo e questa ruvidità, al posto di quelli del pannello Materiale. Si vedono con le luci accese.", Modifier.padding(horizontal = 6.dp), fontSize = 12.sp, color = skin.dim)
            if (group == Group.ABOUT) AboutBrush(ed, b)
            if (group == Group.PROPS) OutlinedTextField(b.name, { ed.editing = b.copy(name = it) }, Modifier.fillMaxWidth(), label = { Text("Nome") }, singleLine = true, shape = CircleShape)
            if (group == Group.DUAL) DualTab(ed, b) { second = true; group = Group.SHAPE }
            else for (p in P.entries.filter { it.group == group && (group != Group.MATTER || it == P.MATTER || t.on(P.MATTER)) && (it != P.BURN_MODE || t[P.BURN] > 0f) && (it != P.GRAIN_TURN || t.on(P.GRAIN_MOVING)) }) {
                colorParts[p]?.let { Label(it) }
                if (p.toggle) SwitchRow(p.label, t.on(p)) { set(t.with(p, if (it) 1f else 0f)) }
                else if (p == P.BLEND) { if (!two) { Label(p.label); com.enricomika.prodraw.engine.Blend.entries.let { all -> Chips(all, all[t[p].roundToInt()], { it.label }) { set(t.with(p, it.id.toFloat())) } } } }
                else if (p == P.GRAIN_BLEND || p == P.BURN_MODE) { Label(p.label); Chips(tipBlends, com.enricomika.prodraw.engine.Blend.entries[t[p].roundToInt()], { it.label }) { set(t.with(p, it.id.toFloat())) } }
                // Dove i valori vanno dal minuscolo all'enorme il cursore è più fine in basso.
                else if (p == P.JITTER || p == P.MIN_SIZE || p == P.MAX_SIZE) PillSlider(p.label, kotlin.math.sqrt(t[p]), kotlin.math.sqrt(p.min), kotlin.math.sqrt(p.max), text = if (p == P.JITTER) "${(t[p] * 100).roundToInt()}%" else "${t[p].roundToInt()} px") { v -> set(t.with(p, v * v)) }
                else PillSlider(if (group == Group.COLOR) p.label.substringBefore(" (").substringAfter("→ ").replaceFirstChar { it.uppercase() } else p.label, t[p], p.min, p.max, text = when (p) { P.ANGLE, P.GRAIN_ANGLE -> "${t[p].roundToInt()}°"; P.PRESS_HUE, P.TILT_HUE -> "${(t[p] * 180).roundToInt()}°"; P.COUNT -> "${t[p].toInt()}"; P.PRESS_CURVE -> "%.2f".format(t[p]); else -> pretty(t[p], p.min, p.max) }) { v -> set(t.with(p, v)) }
            }
            if (group == Group.MATTER && t.on(P.MATTER)) { Label("Grana del materiale"); TipChips(Textures.grains, t.sheen, { set(sheened(t, it)) }) { tip = 2; pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }; if (t.sheen.isEmpty()) Text("Se non ne scegli una vale quella del tratto.", Modifier.padding(horizontal = 6.dp), fontSize = 12.sp, color = skin.dim) }
            if (group == Group.PEN) Text("Schiacciamento: sopra lo zero la punta si stringe premendo; sotto è stretta a mano leggera e premendo si apre.", Modifier.padding(horizontal = 6.dp), fontSize = 12.sp, color = skin.dim)
            if (group == Group.COLOR) Text("Il colore secondario si sceglie nel pannello Colore. Con la pressione, sotto lo zero si parte da lui e premendo si arriva al principale.", Modifier.padding(horizontal = 6.dp), fontSize = 12.sp, color = skin.dim)
            if (group == Group.PROPS) Row(Modifier.padding(top = 6.dp), Arrangement.spacedBy(6.dp)) {
                Chip("Duplica", icon = Icons.Copy) { ed.editing = b.copy(id = "p" + System.currentTimeMillis(), name = b.name + " copia", set = "Personali", custom = true, made = System.currentTimeMillis(), back = null) }
                if (builtIn) Chip("Ripristina", icon = Icons.Reset) { ed.removeBrush(b); ed.editing = Defaults.brushes.first { it.id == b.id } }
                else if (ed.library.any { it.id == b.id }) Chip("Elimina", icon = Icons.Trash, danger = true) { ed.removeBrush(b); ed.editing = null; ed.panel = Panel.BRUSHES } }
        }
    }
}

/** Schede che riguardano il pennello intero e non una delle sue due punte. */
private val whole = setOf(Group.DUAL, Group.MATTER, Group.PROPS, Group.ABOUT)
/** Le fusioni che hanno senso su un valore solo, senza colore. */
private val tipBlends = com.enricomika.prodraw.engine.Blend.entries.filter { it.id in 1..21 && it != com.enricomika.prodraw.engine.Blend.DARKER && it != com.enricomika.prodraw.engine.Blend.LIGHTER }
/** Una grana scelta si deve vedere: se nessun cursore la usa parte dalla ruvidità. */
private fun sheened(b: Brush, n: String) = b.copy(sheen = n).let { if (n.isNotEmpty() && it[P.METAL_GRAIN] + it[P.ROUGH_GRAIN] == 0f) it.with(P.ROUGH_GRAIN, .6f) else it }

/** Chi ha fatto il pennello, quando, la sua firma, e il punto a cui si può tornare. */
@Composable
private fun AboutBrush(ed: Editor, b: Brush) { val dim = Modifier.padding(horizontal = 6.dp); fun day(t: Long) = java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.LONG, java.text.DateFormat.SHORT).format(java.util.Date(t))
    AuthorField(b.author, "Autore del pennello") { ed.editing = b.copy(author = it) }
    if (b.made > 0) Text("Creato il ${day(b.made)}", dim, fontSize = 13.sp, color = skin.dim)
    val img by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, b.sign) { value = if (b.sign.isEmpty()) null else kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { ed.signImage(b.sign)?.asImageBitmap() } }
    img?.let { Box(Modifier.fillMaxWidth().height(84.dp).clip(RoundedCornerShape(20.dp)).background(skin.raised).padding(10.dp), Alignment.Center) { Image(it, "Firma dell'autore", Modifier.fillMaxSize(), contentScale = ContentScale.Fit, colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(skin.text)) } }
    val mine = ed.author.isNotBlank() || ed.signature != null
    Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp)) { Chip("Firma questo pennello", icon = Icons.Pencil, enabled = mine) { ed.editing = ed.signBrush(b) }; if (b.sign.isNotEmpty()) Chip("Togli la firma", icon = Icons.Close) { ed.editing = b.copy(sign = "") } }
    if (!mine) { Text("Per firmare serve il tuo nome o la tua firma: li chiede una volta sola.", dim, fontSize = 12.sp, color = skin.dim); SignRow(ed) }
    Label("Punto di ripristino"); Text(if (b.back == null) "Conserva il pennello com'è adesso: dopo averlo ritoccato potrai tornarci." else if (b.back.look == b.look) "Il pennello è com'era quando l'hai conservato." else "Il pennello è cambiato da quando l'hai conservato.", dim, fontSize = 12.sp, color = skin.dim)
    Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp)) { Chip(if (b.back == null) "Conserva com'è" else "Aggiorna", icon = Icons.Save) { ed.editing = b.copy(back = b.copy(back = null)) }
        b.back?.let { k -> Chip("Torna a com'era", icon = Icons.Reset, enabled = k.look != b.look) { ed.editing = b.copy(shape = k.shape, grain = k.grain, values = k.values, size = k.size, opacity = k.opacity, dual = k.dual, sheen = k.sheen) }; Chip("Togli", icon = Icons.Close) { ed.editing = b.copy(back = null) } } } }

/** Dove comincia ogni parte della variazione di colore. */
private val colorParts = mapOf(P.HUE_J to "A caso, a ogni timbro", P.HUE_S to "A caso, a ogni tratto", P.PRESS_HUE to "Premendo", P.TILT_HUE to "Inclinando la penna")

/** Seconda punta: la sua traccia si combina con quella principale. */
@Composable
private fun DualTab(ed: Editor, b: Brush, edit: () -> Unit) { val d = b.dual; var choose by remember(d == null) { mutableStateOf(d == null) }; var set by remember { mutableStateOf("Texture") }
    if (d != null) {
        Label("Seconda punta: " + d.name); StrokePreview(ed, d, Modifier.fillMaxWidth().height(46.dp))
        Chips(com.enricomika.prodraw.brush.dualModes.indices.toList(), b[P.DUAL_MODE].roundToInt() - 1, { com.enricomika.prodraw.brush.dualModes[it] }) { ed.editing = b.with(P.DUAL_MODE, it + 1f) }
        PillSlider(P.DUAL_SIZE.label, b[P.DUAL_SIZE], P.DUAL_SIZE.min, P.DUAL_SIZE.max) { v -> ed.editing = b.with(P.DUAL_SIZE, v) }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { Chip("Modifica la seconda punta", icon = Icons.Pencil, onClick = edit); Chip("Cambia", choose, Icons.Brush) { choose = !choose }; Chip("Togli", icon = Icons.Trash, danger = true) { ed.editing = b.copy(dual = null) } }
    } else Text("Aggiungi una seconda punta: la sua traccia ritaglia, scava o rinforza quella principale. Scegli da quale pennello partire.", Modifier.padding(horizontal = 6.dp), fontSize = 13.sp, color = skin.dim)
    if (choose) { val sets = ed.brushSets.filter { s -> ed.library.any { it.category == s } }; Chips(sets, set, { it }) { set = it }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { for (x in ed.library.filter { it.category == set && it.id != b.id }) Chip(x.name, d?.name == x.name) { ed.editing = b.copy(dual = x.copy(dual = null)); choose = false } } }
}

@Composable
private fun TipChips(items: Map<String, String>, cur: String, on: (String) -> Unit, import: () -> Unit) = FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
    for ((k, v) in items) Chip(v, cur == k) { on(k) }
    Chip(if (cur.startsWith("file:")) "Tua immagine" else "Da immagine", cur.startsWith("file:"), Icons.Image, onClick = import) }

// ==== Regolazioni ====

@Composable
fun AdjustPanel(ed: Editor, modifier: Modifier) = PanelCard(modifier, "Regolazioni") {
    Column(Modifier.weight(1f, false).verticalScroll(rememberScrollState())) {
        val icons = mapOf(Filter.HSB to Icons.Adjust, Filter.LIQUIFY to Icons.Smudge, Filter.CLONE to Icons.Stamp, Filter.PERSPECTIVE to Icons.Zoom, Filter.GAUSS to Icons.Drop)
        Label("Colore"); for (f in Filter.entries.take(4)) MenuRow(icons[f] ?: Icons.Invert, f.label) { ed.startFilter(f) }
        MenuRow(Icons.Bucket, "Ricolora", "Tocca una zona per darle il colore scelto") { ed.startRecolor() }
        Label("Effetti"); for (f in Filter.entries.drop(4)) MenuRow(icons[f] ?: Icons.Adjust, f.label) { ed.startFilter(f) }
        Text("Si applicano al livello attivo o alla sola parte selezionata.", Modifier.padding(6.dp), fontSize = 12.sp, color = skin.dim)
    }
}

/** Curve: un tocco aggiunge un punto, trascinandolo fuori lo si toglie. */
@Composable
fun CurveEditor(ed: Editor) {
    var ch by remember { mutableStateOf(0) }; val names = listOf("Tutti", "Rosso", "Verde", "Blu"); val cols = listOf(skin.text, Color(0xFFFF6B6B), Color(0xFF5BD18B), Color(0xFF6BA8FF)); val curves = ed.curves
    val bars = remember(ed.histogram, ch) { ed.histogram?.heights(if (ch == 0) listOf(0, 1, 2) else listOf(ch - 1)) }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        CurveBox(curves[ch], cols[ch], Modifier.size(190.dp), ch, draw = {
            // Sotto le curve, i colori del livello com'erano: tutti e tre insieme o quello che si sta ritoccando.
            bars?.forEachIndexed { i, b -> val p = androidx.compose.ui.graphics.Path().apply { moveTo(0f, size.height); b.forEachIndexed { n, v -> lineTo((n + .5f) / b.size * size.width, (1 - v) * size.height) }; lineTo(size.width, size.height); close() }; drawPath(p, cols[if (ch == 0) i + 1 else ch].copy(alpha = .38f)) }
            for (k in 0..3) if (k == ch || k == 0 || curves[k].size > 2) curveLine(com.enricomika.prodraw.engine.Curve.eval(curves[k]), cols[k].copy(alpha = if (k == ch) 1f else .35f)) }) { n -> ed.updateCurves(curves.mapIndexed { k, v -> if (k == ch) n else v }) }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) { names.forEachIndexed { i, n -> Chip(n, ch == i) { ch = i } } }
    }
}

// ==== Azioni ====

private enum class ATab(val label: String) { ADD("Aggiungi"), CANVAS("Tela"), SHARE("Esporta"), VIDEO("Video"), PREFS("Preferenze"), HELP("Gesti"), KEYS("Tastiera") }

@Composable
fun ActionsPanel(ed: Editor, modifier: Modifier, onExport: (Format, Boolean) -> Unit) {
    var tab by rememberSaveable { mutableStateOf(ATab.ADD) }; var info by remember { mutableStateOf(false) }; var name by remember { mutableStateOf(false) }
    var sign by remember { mutableStateOf(false) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { it?.let(ed::insertImage) }
    val e = ed.engine; fun close(f: () -> Unit) { ed.panel = null; f() }
    PanelCard(modifier, "Azioni") {
        Chips(ATab.entries, tab, { it.label }) { tab = it }
        Column(Modifier.weight(1f, false).verticalScroll(rememberScrollState())) {
            when (tab) {
                ATab.ADD -> {
                    MenuRow(Icons.Image, "Inserisci una foto", "In un livello nuovo, pronta da posizionare") { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
                    MenuRow(Icons.Camera, "Scatta una foto", "Si apre la fotocamera, e lo scatto finisce in un livello nuovo") { ed.takePhoto(false) }
                    MenuRow(Icons.Text, "Aggiungi testo", "Resta modificabile dal pannello dei livelli") { ed.startText() }
                    MenuRow(Icons.Pencil, "Firma", if (ed.signature == null) "Creala una volta sola, poi la ritrovi qui" else "In un livello nuovo, del colore scelto") { if (ed.signature == null) sign = true else ed.insertSignature() }
                    MenuRow(Icons.Cut, "Taglia") { close { e.copy(true) } }; MenuRow(Icons.Copy, "Copia") { close { e.copy(false) } }
                    MenuRow(Icons.Layers, "Copia tutto il visibile") { close { e.copy(false, true) } }; MenuRow(Icons.Paste, "Incolla") { close { e.paste() } } }
                ATab.CANVAS -> {
                    val free = !ed.hasModel; if (free) MenuRow(Icons.Crop, "Ritaglia e ridimensiona") { ed.startCrop() }
                    MenuRow(Icons.Guide, "Guide e simmetria", if (ed.guide.type.ordinal == 0) null else "Attiva: " + ed.guide.type.label) { ed.startGuide() }
                    if (free) { MenuRow(Icons.FlipH, "Capovolgi in orizzontale") { close { e.flipCanvas(true) } }; MenuRow(Icons.FlipV, "Capovolgi in verticale") { close { e.flipCanvas(false) } }
                    MenuRow(Icons.Rotate, "Ruota di 90°") { close { e.rotateCanvas(); e.whenIdle { android.os.Handler(android.os.Looper.getMainLooper()).post { ed.fitView() } } } } }
                    MenuRow(Icons.Merge, "Unisci tutti i livelli") { close { e.flatten() } }
                    MenuRow(Icons.Image, "Finestra di riferimento", "Tutta la tela, o un'immagine da tenere d'occhio") { close { ed.showReference(true) } }
                    MenuRow(Icons.Fit, "Adatta allo schermo") { close { ed.fitView() } }
                    MenuRow(Icons.Pencil, "Rinomina il disegno", ed.title) { name = true }
                    if (ed.space.cmyk) SwitchRow("Anteprima di stampa", ed.proof, "Mostra i colori come usciranno dagli inchiostri") { ed.showProof(it) }
                    MenuRow(Icons.Info, "Informazioni e statistiche", ed.space.kind.label) { info = true } }
                ATab.VIDEO -> VideoTab(ed)
                ATab.SHARE -> { val now = ed.engine.state.collectAsState().value.doc; val moving = now?.animated == true || ed.hasModel; val pages = now?.paged == true
                    LaunchedEffect(Unit) { ed.refreshPreview() }; Text("Per portare un file in un'altra app a schermo diviso, tieni premuto un formato e trascinalo.", Modifier.padding(horizontal = 6.dp, vertical = 4.dp), fontSize = 12.sp, color = skin.dim)
                    if (pages) { Label("Tutte le pagine"); for ((f, n, t) in listOf(Triple(Format.PDF, "PDF di più pagine", "Tutte le pagine visibili, in ordine"), Triple(Format.FRAMES, "Immagini PNG", "Un'immagine per pagina, in un archivio"))) Row(verticalAlignment = Alignment.CenterVertically) { Box(Modifier.weight(1f).dragOut(f) { ed.parcel(f, ed.preview) }) { MenuRow(Icons.Share, n, t) { onExport(f, true) } }; PillButton(Icons.Save, "Salva $n sul dispositivo", size = 42.dp) { onExport(f, false) } }; PdfPicker(ed); Label("Pagina attuale") }
                    if (moving) { Label(if (ed.hasModel) "Video e immagini animate" else "Animazione"); Chips(listOf(720, 1080, 4096), ed.motionSide, { if (it > 2000) "Misura piena" else "Fino a $it px" }) { ed.motionSide = it }; Text("Qualità del video MP4", Modifier.padding(start = 6.dp, top = 6.dp, bottom = 4.dp), fontSize = 12.sp, color = skin.dim); Chips(com.enricomika.prodraw.io.FilmQuality.entries, ed.filmQuality, { it.label }) { ed.filmQuality = it }; if (com.enricomika.prodraw.io.Mp4.hasLight) SwitchRow("Video leggero (HEVC)", ed.prefs.hevc, "Pesa fino alla metà; qualche programma vecchio non lo apre") { ed.prefs = ed.prefs.copy(hevc = it) } }
                    if (ed.hasModel && now?.scene?.moving != true) Text("Il video riprende il modello che si muove: scegli il movimento dal pulsante ▷ sotto il modello.", Modifier.padding(horizontal = 6.dp), fontSize = 12.sp, color = skin.dim)
                    for (f in Format.entries.filter { (moving || !it.moving) && (ed.hasModel || !it.solid) && !(pages && it == Format.PDF) }.sortedBy { !it.moving && !it.solid }) { if (f == Format.GLB) Label("Modello 3D"); if (f == Format.PNG && (moving || ed.hasModel)) Label(if (ed.hasModel) ed.parts.getOrNull(now?.part ?: 0)?.let { "Texture di “$it”" } ?: "Texture" else "Fotogramma attuale")
                    Row(verticalAlignment = Alignment.CenterVertically) { Box(Modifier.weight(1f).dragOut(f) { ed.parcel(f, ed.preview) }) { MenuRow(Icons.Share, f.label, f.note) { onExport(f, true) } }; PillButton(Icons.Save, "Salva ${f.label} sul dispositivo", size = 42.dp) { onExport(f, false) } }
                    if (f == Format.PDF) PdfPicker(ed); if (f == Format.GIF) SwitchRow("Retinatura nella GIF", ed.prefs.dither, "Imita con puntini i colori che mancano. Spenta, le zone restano piatte e il file pesa meno") { ed.prefs = ed.prefs.copy(dither = it) } } }
                ATab.PREFS -> PrefsTab(ed)
                ATab.HELP -> GesturesTab(ed)
                ATab.KEYS -> KeysTab()
            }
        }
    }
    if (name) NameDialog("Nome del disegno", ed.title, { name = false }) { ed.title = it; ed.save() }
    if (info) CanvasInfo(ed) { info = false }
    if (sign) SignDialog(ed, { sign = false }) { ed.insertSignature() }
}

/** Quanto si comprimono i PDF: vale per tutti i modi di esportarli. */
@Composable
fun PdfPicker(ed: Editor) = Column(Modifier.padding(start = 6.dp, bottom = 6.dp), Arrangement.spacedBy(5.dp)) { val q = ed.prefs.pdf; Text("Qualità del PDF", fontSize = 12.sp, color = skin.dim); Chips(com.enricomika.prodraw.io.PdfQuality.entries, q, { it.label }) { ed.prefs = ed.prefs.copy(pdf = it) }
    Text(if (ed.openId != null && ed.space.cmyk) "In CMYK le immagini restano sempre senza perdite." else q.note + ".", fontSize = 12.sp, color = skin.dim) }

@Composable
private fun CanvasInfo(ed: Editor, close: () -> Unit) { val st by ed.engine.state.collectAsState(); val d = st.doc ?: return
    AlertDialog(close, { TextButton(close) { Text("Chiudi") } }, title = { Text(ed.title) }, text = { Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(10.dp)) {
        Text("Dimensioni: ${d.w} × ${d.h} px\nRisoluzione: ${d.dpi} DPI (${"%.1f".format(d.w * 2.54f / d.dpi)} × ${"%.1f".format(d.h * 2.54f / d.dpi)} cm)\nLivelli: ${d.layers.size} su ${ed.engine.maxLayers(d.w, d.h)}\nColore: ${d.space.kind.label}, ${d.depth} bit per canale", fontSize = 14.sp)
        val s = ed.stats; val size by androidx.compose.runtime.produceState(0L, st.rev) { value = ed.diskSize() }
        Label("Statistiche"); Text(listOfNotNull("Tratti: ${s.strokes}", "Tempo di lavoro: ${duration(s.ms)}", "Creato il " + java.text.SimpleDateFormat("d MMMM yyyy, HH:mm", java.util.Locale.ITALIAN).format(java.util.Date(s.created)).takeIf { s.created > 0 }.orEmpty().ifEmpty { "—" }, "Spazio sul dispositivo: ${"%.1f".format(size / 1e6)} MB").joinToString("\n"), Modifier.padding(start = 6.dp), fontSize = 14.sp)
        Label("Autore"); AuthorField(s.author, "Nome, finisce nei file esportati") { ed.credit(it) }
        SpacePicker(ed, d.space) { ed.engine.changeSpace(it) }; DepthPicker(ed, d.depth) { ed.engine.changeDepth(it) } } })
}

private fun duration(ms: Long): String { val m = ms / 60_000; return if (m < 1) "meno di un minuto" else if (m < 60) "$m min" else "${m / 60} h ${m % 60} min" }

@Composable
fun DepthPicker(ed: Editor, cur: Int, on: (Int) -> Unit) { if (!ed.engine.deepSupported) return; Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { Label("Bit per canale"); Chips(listOf(8, 16), cur, { "$it bit" }) { on(it) }
    Text(if (cur == 16) "Sfumature senza gradini anche dopo molte regolazioni. Occupa il doppio della memoria." else "Più livelli a disposizione. Con sfumature molto ampie possono vedersi dei gradini.", fontSize = 12.sp, color = skin.dim) } }

/** Scelta dello spazio colore, con il profilo di stampa se è CMYK. */
@Composable
fun SpacePicker(ed: Editor, cur: Space, on: (Space) -> Unit) { var list by remember { mutableStateOf(ed.profiles.list()) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u -> if (u != null) ed.importProfile(u) { id -> list = ed.profiles.list(); on(Space(Space.Kind.CMYK, id)) } }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Label("Profilo colore"); Chips(Space.Kind.entries, cur.kind, { it.label }) { on(Space(it)) }
        Text(when (cur.kind) { Space.Kind.RGB -> "Va bene ovunque: web, social, altri schermi."; Space.Kind.P3 -> "Colori più accesi, sugli schermi che li mostrano."; Space.Kind.CMYK -> "Per la stampa: lo schermo simula gli inchiostri, TIFF e PDF escono in CMYK." }, fontSize = 12.sp, color = skin.dim)
        if (cur.cmyk) { Chips(list, list.firstOrNull { it.first == cur.icc } ?: list[0], { it.second }) { on(Space(Space.Kind.CMYK, it.first)) }
            Chip("Importa un profilo ICC", icon = Icons.Plus) { pick.launch(arrayOf("*/*")) } } }
}

@Composable
fun PrefsTab(ed: Editor) { val p = ed.prefs
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Label("Il dito disegna"); Chips(FingerMode.entries, p.finger, { it.label }) { ed.prefs = p.copy(finger = it, penSeen = if (it == FingerMode.AUTO) false else p.penSeen) }
        Text("Automatico: dopo il primo uso della penna le dita servono solo per i gesti, così il palmo non lascia segni.", Modifier.padding(horizontal = 6.dp), fontSize = 12.sp, color = skin.dim)
        SwitchRow("Dita sotto la penna sospesa", p.hoverTune, "Con la penna sollevata sopra la tela, due dita dell'altra mano: allargale per la dimensione, scorri in su o in giù per l'opacità. Non tutti i dispositivi sentono le dita con la penna vicina") { ed.prefs = p.copy(hoverTune = it) }
        PressureEditor(ed)
        PillSlider("Stabilizzazione per tutti i pennelli", p.smooth, 0f, .95f) { ed.prefs = p.copy(smooth = it) }
        Label("Pulsante della penna"); Chips(listOf(0, 1, 3, 2), p.penButton, { listOf("Contagocce", "Gomma", "Niente", "Menu rapido")[it] }) { ed.prefs = p.copy(penButton = it) }
        Label("Dimensione del pennello"); Chips(listOf(false, true), p.screenSize, { if (it) "Legata allo schermo" else "Legata alla tela" }) { ed.prefs = p.copy(screenSize = it) }
        Text(if (p.screenSize) "Ingrandendo la vista il tratto resta largo uguale sotto la penna: per i dettagli basta avvicinarsi." else "Il pennello copre sempre gli stessi pixel, comunque sia ingrandita la vista.", Modifier.padding(horizontal = 6.dp), fontSize = 12.sp, color = skin.dim)
        SwitchRow("Nascondi l'interfaccia mentre disegni", p.tuck, "Torna poco dopo l'ultimo tratto, o subito toccando con un dito") { ed.prefs = p.copy(tuck = it) }
        if (p.tuck) PillSlider("Dopo un tratto di", p.tuckWait, 0f, 3f, text = "%.1f s".format(java.util.Locale.ITALY, p.tuckWait)) { ed.prefs = ed.prefs.copy(tuckWait = it) }
        SwitchRow("Tocca fuori per chiudere", p.tapOutside, "Un tocco del dito fuori dal pannello aperto lo chiude senza disegnare") { ed.prefs = p.copy(tapOutside = it) }
        SwitchRow("Nomi delle icone con la penna", p.hints, "Compaiono tenendo la penna sospesa sopra un'icona") { ed.prefs = p.copy(hints = it) }
        PillSlider("Velo fuori dalla selezione", p.veil, 0f, 1f) { ed.prefs = ed.prefs.copy(veil = it) }
        SwitchRow("Forme automatiche", p.holdShape, "Resta fermo a fine tratto") { ed.prefs = p.copy(holdShape = it) }
        if (p.holdShape) PillSlider("Forme automatiche, attesa", p.shapeWait, .2f, 1.5f, text = "%.2f s".format(p.shapeWait)) { ed.prefs = ed.prefs.copy(shapeWait = it) }
        PillSlider("Tocco prolungato, attesa", p.holdWait, .2f, 1.5f, text = "%.2f s".format(p.holdWait)) { ed.prefs = ed.prefs.copy(holdWait = it) }
        PillSlider("Annulla continuo, attesa", p.undoWait, .25f, 1.5f, text = "%.2f s".format(p.undoWait)) { ed.prefs = ed.prefs.copy(undoWait = it) }; PillSlider("Annulla continuo, velocità", p.undoRate, 2f, 25f, text = "${p.undoRate.roundToInt()} al secondo") { ed.prefs = ed.prefs.copy(undoRate = it.roundToInt().toFloat()) }
        Text("Tieni ferme due dita per annullare a raffica, tre per ripetere.", Modifier.padding(horizontal = 6.dp), fontSize = 12.sp, color = skin.dim)
        SwitchRow("Rotazione con due dita", p.rotate) { ed.prefs = p.copy(rotate = it) }
        SwitchRow("Contorno del pennello", p.hover, "Un cerchio grande come il pennello sotto la penna sospesa. Alcuni dispositivi mostrano già una loro punta") { ed.prefs = p.copy(hover = it) }
        SwitchRow("Contorno mentre disegni", p.ringDraw, "Il cerchio segue anche la penna o il dito che disegna") { ed.prefs = p.copy(ringDraw = it) }
        if (p.hover || p.ringDraw) Chips(listOf(false, true), p.ringColor, { if (it) "Nel colore scelto" else "Bianco" }) { ed.prefs = p.copy(ringColor = it) }
        SwitchRow("Barra laterale a destra", p.sideRight) { ed.prefs = p.copy(sideRight = it) }
        SwitchRow("Interfaccia chiara", p.light) { ed.prefs = p.copy(light = it) }
        SwitchRow("Tela sullo schermo esterno", p.project, "Con un monitor o una TV collegati, lì si vede il disegno intero senza menu") { ed.prefs = p.copy(project = it) }
        Label("Firma e autore"); SignRow(ed); AuthorField(ed.author, "Il tuo nome, per i disegni nuovi") { ed.authorIs(it) }
        Text("Il nome entra nelle informazioni di PNG, JPEG, TIFF e PDF. Lascialo vuoto per non metterlo.", Modifier.padding(horizontal = 6.dp), fontSize = 12.sp, color = skin.dim)
    } }
