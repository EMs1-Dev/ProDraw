package com.enricomika.prodraw.ui

import com.enricomika.prodraw.num
import com.enricomika.prodraw.trc
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.Role
import com.enricomika.prodraw.engine.Tool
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
import androidx.compose.foundation.layout.isImeVisible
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
import androidx.compose.ui.focus.onFocusChanged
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
import com.enricomika.prodraw.tr
import com.enricomika.prodraw.Editor
import com.enricomika.prodraw.Panel
import com.enricomika.prodraw.brush.DUAL_BLEND
import com.enricomika.prodraw.brush.Brush
import com.enricomika.prodraw.brush.Defaults
import com.enricomika.prodraw.brush.Drive
import com.enricomika.prodraw.brush.Group
import com.enricomika.prodraw.brush.MINE
import com.enricomika.prodraw.brush.shown
import com.enricomika.prodraw.brush.title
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

/** Un posto più su ([by] -1) o più giù (1), come trascinandolo di una riga; dal bordo di un gruppo se ne esce. */
internal fun shift(ed: Editor, id: Int, by: Int): Boolean { val d = ed.engine.state.value.doc ?: return false; val rows = lines(d.tree, 0, id); val i = rows.indexOfFirst { it.node.id == id }; if (i < 0) return false; val up = rows[i].node.parent
    val t = if (i + by in rows.indices) dropAt(rows, i, i + by * .6f, 0) else if (up != 0) Drop(d.groupOf(up)?.parent ?: 0, null, null, null) else return false
    ed.engine.place(listOf(id), t.parent, t.below); return true }

@Composable
fun LayersPanel(ed: Editor, modifier: Modifier) {
    val st by ed.engine.state.collectAsState(); val thumbs by ed.engine.thumbs.collectAsState(); val doc = st.doc ?: return; val e = ed.engine; val paint = LocalPaint.current
    var open by remember { mutableStateOf<Int?>(null) }; var multi by remember { mutableStateOf(false) }
    var drag by remember { mutableStateOf<Int?>(null) }; var dy by remember { mutableStateOf(0f) }; var dx by remember { mutableStateOf(0f) }
    val dens = LocalDensity.current; val rowH = with(dens) { 62.dp.toPx() }; val step = with(dens) { 26.dp.toPx() }; val rows = remember(doc.tree, drag) { lines(doc.tree, 0, drag) }
    fun target(id: Int): Drop? { val i = rows.indexOfFirst { it.node.id == id }; return if (i < 0) null else dropAt(rows, i, i + dy / rowH, if (dx > step) 1 else if (dx < -step) -1 else 0) }
    fun pick(id: Int) { ed.picked = if (id in ed.picked) ed.picked - id else ed.picked + id }
    val away = drag != null && dx < -step * 5; val at = if (away) null else drag?.let { target(it) }; val picking = multi || ed.picked.isNotEmpty()
    PanelCard(modifier, tr("Livelli"), trailing = {
        Text("${doc.layers.size}/${remember(doc.w, doc.h, doc.depth) { e.maxLayers(doc.w, doc.h) }}", color = skin.dim, fontSize = 13.sp)
        PillButton(Icons.Pick, tr("Scegli più livelli"), picking, size = 38.dp) { if (picking) { multi = false; ed.picked = emptySet() } else { multi = true; open = null } }
        PillButton(Icons.Find, tr("Scegli un livello toccando la tela"), size = 38.dp) { ed.run(com.enricomika.prodraw.Act.FIND_LAYER) }
        if (ed.hasModel) PillButton(Icons.Shine, tr("Nuovo livello di materiale"), size = 38.dp) { e.addMaterial() }
        PillButton(Icons.Plus, tr("Nuovo livello"), size = 38.dp) { e.addLayer() }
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
        if (away) Text(tr("Lascia qui per portarlo in un altro disegno"), Modifier.padding(horizontal = 6.dp), fontSize = 13.sp, color = skin.accent)
        if (picking) { val ids = ed.picked; fun go(f: () -> Unit) { f(); ed.picked = emptySet(); multi = false }; val some = ids.isNotEmpty()
            Text(if (some) doc.roots(ids).size.let { if (it == 1) tr("1 scelto") else tr("%1 scelti", it) } else tr("Tocca i livelli da scegliere"), Modifier.padding(horizontal = 6.dp), fontSize = 12.sp, color = skin.dim)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Chip(tr("Raggruppa"), icon = Icons.Folder, enabled = some) { go { e.groupNodes(ids) } }; Chip(tr("Trasforma"), icon = Icons.Transform, enabled = some) { ed.startTransform(); go {} }
                Chip(tr("Porta in un altro disegno"), icon = Icons.Hand, enabled = some) { ed.carry(ids); multi = false }; Chip(tr("Unisci"), icon = Icons.Merge, enabled = ids.size > 1) { go { e.mergeNodes(ids) } }; Chip(tr("Elimina"), icon = Icons.Trash, danger = true, enabled = some) { go { e.deleteNodes(ids) } } } }
        else Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(skin.raised).padding(8.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            Box(Modifier.size(46.dp, 34.dp).clip(RoundedCornerShape(10.dp)).background(paint(doc.background)).border(1.dp, skin.line, RoundedCornerShape(10.dp)).clickable { val c = ed.color; e.edit("bg") { it.copy(background = c, backgroundVisible = true) } }.semantics { contentDescription = tr("Usa il colore attuale come sfondo"); stateDescription = ed.colorName(doc.background) })
            Column(Modifier.weight(1f)) { Text(tr("Sfondo"), fontSize = 14.sp); Text(tr("Tocca il riquadro per usare il colore attuale"), fontSize = 11.sp, color = skin.dim) }
            PillButton(if (doc.backgroundVisible) Icons.Eye else Icons.EyeOff, tr("Mostra o nascondi lo sfondo"), size = 36.dp) { e.edit { it.copy(backgroundVisible = !it.backgroundVisible) } } }
    }
}

@Composable
private fun GroupRow(ed: Editor, b: Node.Branch, on: Boolean, picked: Boolean, into: Boolean, onClick: () -> Unit, swipe: Modifier, grip: Modifier) { val s = skin; val tasks = rowActions(ed, b.id, picked); val sh = RoundedCornerShape(18.dp); val g = b.group
    Row(Modifier.fillMaxWidth().height(tall(56.dp)).clip(sh).background(if (picked) s.accent.copy(alpha = .16f) else s.raised).border(if (on || picked || into) 1.5.dp else 0.dp, if (into) s.accent else if (picked) s.accent.copy(alpha = .7f) else if (on) s.dim else Color.Transparent, sh).then(swipe).clickable(role = Role.Button, onClick = onClick).semantics { chosen(picked); customActions = tasks }.padding(horizontal = 7.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
        PillButton(if (g.open) Icons.Down else Icons.Next, if (g.open) tr("Chiudi %1", g.name) else tr("Apri %1", g.name), size = 34.dp) { ed.engine.touch { it.updateGroup(g.id) { x -> x.copy(open = !x.open) } } }
        Icon(Icons.Folder, tr("Gruppo"), Modifier.size(22.dp), tint = s.accent)
        Column(Modifier.weight(1f)) { Text(g.name, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold); val n = b.leaves().size
            Text(listOfNotNull(if (n == 1) tr("1 livello") else tr("%1 livelli", n), g.blend?.label, "${(g.opacity * 100).roundToInt()}%".takeIf { g.opacity < 1f }).joinToString(" · "), fontSize = 11.sp, color = s.dim, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        PillButton(if (g.visible) Icons.Eye else Icons.EyeOff, if (g.visible) tr("Nascondi %1", g.name) else tr("Mostra %1", g.name), size = 34.dp, tint = if (g.visible) null else s.dim, onLong = { ed.solo(g.id) }, longLabel = tr("Mostra solo questo")) { ed.engine.edit { it.updateGroup(g.id) { x -> x.copy(visible = !x.visible) } } }
        Box(grip.size(26.dp, 40.dp), Alignment.Center) { Icon(Icons.Grip, null, Modifier.size(18.dp), tint = s.dim) }
    }
}

@Composable
private fun GroupOptions(ed: Editor, b: Node.Branch, hasBelow: Boolean) { val e = ed.engine; val g = b.group; var rename by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 6.dp), Arrangement.spacedBy(8.dp)) {
        PillSlider(tr("Opacità"), g.opacity, 0f, 1f) { v -> e.edit("gop${g.id}") { it.updateGroup(g.id) { x -> x.copy(opacity = v) } } }
        Chips(listOf<Blend?>(null) + Blend.menu, g.blend, { it?.label ?: tr("Passante") }) { m -> e.edit("gbl${g.id}") { it.updateGroup(g.id) { x -> x.copy(blend = m) } } }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Chip(tr("Trasforma tutto"), icon = Icons.Transform) { ed.startTransform(listOf(g.id)) }; Chip(tr("Duplica"), icon = Icons.Copy) { e.duplicateLayer(g.id) }; Chip(tr("Porta in un altro disegno"), icon = Icons.Hand) { ed.carry(listOf(g.id)) }
            Chip(tr("Unisci in un livello"), icon = Icons.Merge) { e.flattenGroup(g.id) }; if (hasBelow) Chip(tr("Raggruppa col sotto"), icon = Icons.Folder) { e.combineDown(g.id) }
            if (ed.prefs.oneFinger) { Chip(tr("Sposta su"), icon = Icons.Up) { shift(ed, g.id, -1) }; Chip(tr("Sposta giù"), icon = Icons.Down) { shift(ed, g.id, 1) } }
            Chip(tr("Separa"), icon = Icons.Layers) { e.ungroup(g.id) }; Chip(tr("Rinomina"), icon = Icons.Pencil) { rename = true }; Chip(tr("Elimina"), icon = Icons.Trash, danger = true) { e.deleteLayer(g.id) } }
    }
    if (rename) NameDialog(tr("Nome del gruppo"), g.name, { rename = false }) { n -> e.edit { it.updateGroup(g.id) { x -> x.copy(name = n) } } }
}

/** Ciò che su una riga si fa trascinando o scorrendo. */
private fun rowActions(ed: Editor, id: Int, picked: Boolean) = listOf(act(tr("Sposta su")) { shift(ed, id, -1) }, act(tr("Sposta giù")) { shift(ed, id, 1) }, act(if (picked) tr("Togli dalla scelta") else tr("Scegli insieme ad altri")) { ed.picked = if (id in ed.picked) ed.picked - id else ed.picked + id }, act(tr("Porta in un altro disegno")) { ed.carry(listOf(id)) })

@Composable
private fun LayerRow(ed: Editor, l: Layer, active: Boolean, maskActive: Boolean, picked: Boolean, faded: Boolean, thumb: Bitmap?, mask: Bitmap?, onClick: () -> Unit, swipe: Modifier, grip: Modifier) {
    val s = skin; val sh = RoundedCornerShape(18.dp); val tasks = rowActions(ed, l.id, picked)
    Row(Modifier.fillMaxWidth().padding(start = if (l.clip) 16.dp else 0.dp).height(tall(56.dp)).clip(sh).alpha(if (faded) .55f else 1f).background(if (active) s.accent.copy(alpha = .22f) else if (picked) s.accent.copy(alpha = .16f) else s.raised).border(if (active || picked) 1.5.dp else 0.dp, if (active) s.accent else if (picked) s.accent.copy(alpha = .7f) else Color.Transparent, sh).then(swipe).clickable(role = Role.Button, onClickLabel = if (active) tr("Apri le opzioni") else tr("Rendi attivo"), onClick = onClick).semantics { chosen(active || picked); stateDescription = listOfNotNull(if (active) tr("attivo") else null, if (picked) tr("scelto") else null, if (!l.visible) tr("nascosto") else null).joinToString(", ").ifEmpty { tr("visibile") }; customActions = tasks }.padding(horizontal = 7.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        if (l.clip) Icon(Icons.Clip, tr("Maschera di ritaglio"), Modifier.size(16.dp), tint = s.dim)
        Thumb(thumb, active && !maskActive && l.mask != null, Modifier.dragOut(l) { ed.parcel(l, thumb) }, if (l.mask == null) null else tr("Dipingi su “%1”", l.name)) { if (l.mask == null) onClick() else ed.engine.touch { it.copy(activeId = l.id, editMask = false) } }
        if (l.mask != null) Thumb(mask, maskActive, Modifier.alpha(if (l.maskOn) 1f else .4f), tr("Dipingi sulla maschera di “%1”", l.name)) { ed.engine.touch { it.copy(activeId = l.id, editMask = true) } }
        Column(Modifier.weight(1f)) {
            Text(l.name, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal)
            val info = listOfNotNull(l.blend.label.takeIf { l.blend != Blend.NORMAL }, "${(l.opacity * 100).roundToInt()}%".takeIf { l.opacity < 1f }, "testo".takeIf { l.text != null }, tr("materiale").takeIf { l.material }, tr("bloccato").takeIf { l.locked }, tr("privato").takeIf { l.secret }, tr("alfa").takeIf { l.alphaLock }, tr("riferimento").takeIf { l.reference }, tr("non assistito").takeIf { ed.guide.type != com.enricomika.prodraw.engine.GuideType.NONE && ed.guide.assist && !l.assist }).joinToString(" · ")
            if (info.isNotEmpty()) Text(info, fontSize = 11.sp, color = s.dim, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        PillButton(if (l.visible) Icons.Eye else Icons.EyeOff, if (l.visible) tr("Nascondi %1", l.name) else tr("Mostra %1", l.name), size = 34.dp, tint = if (l.visible) null else s.dim, onLong = { ed.solo(l.id) }, longLabel = tr("Mostra solo questo")) { ed.engine.edit { it.update(l.id) { x -> x.copy(visible = !x.visible) } } }
        Box(grip.size(26.dp, 40.dp), Alignment.Center) { Icon(Icons.Grip, null, Modifier.size(18.dp), tint = s.dim) }
    }
}

@Composable
internal fun Thumb(b: Bitmap?, ring: Boolean, modifier: Modifier = Modifier, label: String? = null, onClick: () -> Unit) = Box(modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).background(Color(0xFFBFBFC6)).border(if (ring) 2.dp else 0.dp, if (ring) skin.accent else Color.Transparent, RoundedCornerShape(12.dp)).then(if (label == null) Modifier.clearAndSetSemantics { } else Modifier.semantics { contentDescription = label; chosen(ring) }).clickable(onClick = onClick), Alignment.Center) { if (b != null) Image(b.asImageBitmap(), null, contentScale = ContentScale.Fit) }

@Composable
private fun LayerOptions(ed: Editor, l: Layer, below: Node?) {
    val hasBelow = below != null
    val e = ed.engine; var rename by remember { mutableStateOf(false) }
    fun set(f: (Layer) -> Layer) = e.edit { it.update(l.id, f) }
    Column(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 6.dp), Arrangement.spacedBy(8.dp)) {
        PillSlider(tr("Opacità"), l.opacity, 0f, 1f) { v -> e.edit("op${l.id}") { it.update(l.id) { x -> x.copy(opacity = v) } } }
        Chips(Blend.menu, l.blend, { it.label }) { b -> e.edit("bl${l.id}") { it.update(l.id) { x -> x.copy(blend = b) } } }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (l.text != null) Chip(tr("Modifica testo"), icon = Icons.Text) { ed.editText(l.id) }
            Chip(tr("Blocca"), l.locked, Icons.Lock) { set { it.copy(locked = !it.locked) } }
            Chip(tr("Privato"), l.secret, Icons.EyeOff) { set { it.copy(secret = !it.secret) }; if (!l.secret) ed.message = tr("Privato: non compare nelle esportazioni e nelle anteprime della galleria") }
            Chip(tr("Blocca alfa"), l.alphaLock, Icons.Lock) { set { it.copy(alphaLock = !it.alphaLock) } }
            if (hasBelow) Chip(tr("Ritaglio"), l.clip, Icons.Clip) { set { it.copy(clip = !it.clip) } }
            if (l.mask == null) Chip(tr("Maschera"), icon = Icons.Mask) { e.addMask(l.id) }
            else { Chip(tr("Maschera attiva"), l.maskOn, Icons.Mask) { set { it.copy(maskOn = !it.maskOn) } }; Chip(tr("Togli maschera"), icon = Icons.Mask) { e.edit { it.update(l.id) { x -> x.copy(mask = null, maskOn = true) }.copy(editMask = false) } } }
            if (ed.guide.type != com.enricomika.prodraw.engine.GuideType.NONE) Chip(tr("Segui le guide"), ed.guide.assist && l.assist, Icons.Magnet) { ed.assist(l, !(ed.guide.assist && l.assist)) }
            Chip(tr("Riferimento"), l.reference, Icons.Pin) { e.edit { d -> d.copy(layers = d.layers.map { it.copy(reference = it.id == l.id && !l.reference) }) } }
            Chip(tr("Seleziona"), icon = Icons.Select) { e.selectLayer(l.id); if (ed.mode != com.enricomika.prodraw.Mode.SELECT) ed.startSelect() }
            Chip(tr("Riempi"), icon = Icons.Bucket) { e.fillLayer(ed.ink) }
            Chip(tr("Inverti"), icon = Icons.Invert) { e.invert() }
            Chip(trc("livello", "Svuota"), icon = Icons.Clear) { e.clearLayer() }
            Chip(tr("Duplica"), icon = Icons.Copy) { e.duplicateLayer(l.id) }; Chip(tr("Porta in un altro disegno"), icon = Icons.Hand) { ed.carry(listOf(l.id)) }
            if (ed.prefs.oneFinger) { Chip(tr("Sposta su"), icon = Icons.Up) { shift(ed, l.id, -1) }; Chip(tr("Sposta giù"), icon = Icons.Down) { shift(ed, l.id, 1) } }
            if (hasBelow) { Chip(tr("Unisci giù"), icon = Icons.Merge) { e.mergeDown(l.id) }; Chip(if (below is Node.Branch) tr("Metti in %1", below.name) else tr("Raggruppa col sotto"), icon = Icons.Folder) { e.combineDown(l.id) } }
            Chip(tr("Rinomina"), icon = Icons.Pencil) { rename = true }
            Chip(tr("Elimina"), icon = Icons.Trash, danger = true) { e.deleteLayer(l.id) }
        }
    }
    if (rename) NameDialog(tr("Nome del livello"), l.name, { rename = false }) { n -> set { it.copy(name = n) } }
}

@Composable
fun NameDialog(title: String, initial: String, close: () -> Unit, ok: (String) -> Unit) {
    var t by remember { mutableStateOf(initial) }
    AlertDialog(close, { TextButton({ if (t.isNotBlank()) ok(t.trim()); close() }) { Text(tr("Salva")) } }, dismissButton = { TextButton(close) { Text(trc("finestra", "Annulla")) } }, title = { Text(title) }, text = { OutlinedTextField(t, { t = it }, singleLine = true, shape = CircleShape) })
}

// ==== Pennelli ====

private val previews = mutableStateMapOf<Pair<Brush, Boolean>, Bitmap>()
/** Chi cambia o trascina il colore si vede a colori, con due tinte fisse; gli altri prendono quella dei testi. */
internal fun shows(b: Brush, smudge: Boolean, wet: Boolean = true) = smudge || wet && b.on(P.WET) || b.lively && P.entries.any { it.group == Group.COLOR && kotlin.math.abs(b[it]) > .15f }

@Composable
fun StrokePreview(ed: Editor, b: Brush, modifier: Modifier, smudge: Boolean = false) { val colored = shows(b, smudge, b.on(P.SHOW_WET)); val key = b to smudge
    LaunchedEffect(key) { if (key !in previews) ed.engine.brushPreview(b, 420, 120, if (colored) TRY else -1, TRY2, smudge) { if (previews.size > 150) previews.clear(); previews[key] = it } }
    Box(modifier) { previews[key]?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit, colorFilter = if (colored) null else ColorFilter.tint(skin.text)) } }
}

/** L'anteprima di un pennello, scura, da mostrare sotto il dito. */
internal fun brushShadow(b: Brush): Bitmap? = previews[b to false]?.let { p -> Bitmap.createBitmap(p.width, p.height, Bitmap.Config.ARGB_8888).also { o -> android.graphics.Canvas(o).drawBitmap(p, 0f, 0f, android.graphics.Paint().apply { if (!shows(b, false, b.on(P.SHOW_WET))) colorFilter = android.graphics.PorterDuffColorFilter(0xFF1C1C20.toInt(), android.graphics.PorterDuff.Mode.SRC_IN) }) } }

internal const val TRY = 0xFF3FA7D6.toInt()
internal const val TRY2 = 0xFFFF7A59.toInt()

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun StudioPanel(ed: Editor, modifier: Modifier) {
    val b = ed.editing ?: return; var group by rememberSaveable { mutableStateOf(Group.STROKE) }; val builtIn = Defaults.brushes.any { it.id == b.id }
    var tip by remember { mutableStateOf(0) }; var second by remember { mutableStateOf(false) }
    // Di un pennello doppio si ritocca una punta alla volta, con gli stessi comandi.
    val two = second && b.dual != null; val t = if (two) b.dual else b; fun set(n: Brush) { ed.editing = if (two) b.copy(dual = n) else n }
    var loom by remember { mutableStateOf<String?>(null) }; var leant by remember { mutableStateOf<P?>(null) }; var bent by remember { mutableStateOf<P?>(null) }; var led by remember { mutableStateOf<P?>(null) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { u -> if (u != null) ed.importTip(u) { n -> if (tip == 1) loom = n; set(if (tip == 0) t.copy(shape = n) else if (tip == 2) sheened(t, n) else if (tip == 3) burred(t, n) else t.copy(grain = n).let { g -> if (g[P.GRAIN_DEPTH] == 0f) g.with(P.GRAIN_DEPTH, .8f) else g }) } }
    PanelCard(modifier, tr("Editor pennello"), trailing = { PillButton(Icons.Close, tr("Chiudi senza salvare"), size = 38.dp) { ed.endStudio(false) }; PillButton(Icons.Check, tr("Salva pennello"), true, size = 38.dp) { ed.endStudio(true) } }) {
        // Con la tastiera aperta lo spazio è poco: resta solo ciò che si sta scrivendo o cercando.
        // Ogni scheda si apre dall'inizio.
        val roll = rememberScrollState(); LaunchedEffect(group, two) { roll.scrollTo(0) }
        var writing by remember { mutableStateOf(false) }; val typing = writing && androidx.compose.foundation.layout.WindowInsets.isImeVisible
        if (!typing) BrushPad(ed, b)
        if (!typing && b.dual != null) Chips(listOf(false, true), two, { if (it) tr("Seconda punta") else tr("Punta principale") }) { second = it; if (it && (group in whole)) group = Group.SHAPE }
        if (!typing) Chips(if (two) Group.entries - whole else Group.entries, group, { it.label }) { group = it }
        Column(Modifier.weight(1f, false).onFocusChanged { writing = it.hasFocus }.verticalScroll(roll), Arrangement.spacedBy(7.dp)) {
            if (group == Group.SHAPE) { TipPicker(ed, tr("Punta"), Textures.shapes, t.shape, { set(t.copy(shape = it)) }) { tip = 0; pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) } }
            if (group == Group.SHAPE) { Label(tr("Rotondità e angolo")); TipBox(ed, t, ::set) }
            if (group == Group.RENDER || group == Group.WET && !two) { val list = com.enricomika.prodraw.brush.renders.filter { !two || it.of(t)[P.WET] == 0f }; val cur = list.find { it.on(t) }
                Label(tr("Resa")); Chips(list, cur, { it!!.name }) { set(it!!.put(t)) }; Text(cur?.note ?: tr("Su misura: scegline una per ripartire da valori già pronti."), Modifier.padding(horizontal = 6.dp), fontSize = 12.sp, color = skin.dim) }
            if (group == Group.GRAIN) { TipPicker(ed, tr("Texture"), Textures.grains, t.grain, { g -> set(t.copy(grain = g).let { if (g.isNotEmpty() && it[P.GRAIN_DEPTH] == 0f) it.with(P.GRAIN_DEPTH, .8f) else it }) }) { tip = 1; pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
                if (t.grain.startsWith("file:")) Chip(tr("Rendi ripetibile"), icon = Icons.Adjust) { loom = t.grain } }
            loom?.let { n -> LoomDialog(ed, n, { loom = null }) { set(t.copy(grain = it)) } }
            if (group == Group.MATTER) Text(tr("Solo sui modelli 3D: insieme al colore il tratto lascia questo metallo e questa ruvidità, al posto di quelli del pannello Materiale. Si vedono con le luci accese."), Modifier.padding(horizontal = 6.dp), fontSize = 12.sp, color = skin.dim)
            if (group == Group.ABOUT) AboutBrush(ed, b)
            if (group == Group.PROPS) { var typed by remember(b.id) { mutableStateOf<String?>(null) }; OutlinedTextField(typed ?: b.title, { typed = it; ed.editing = b.copy(name = it) }, Modifier.fillMaxWidth(), label = { Text(tr("Nome")) }, singleLine = true, shape = CircleShape) }
            if (group == Group.PROPS) StartSizes(ed, b)
            if (group == Group.PROPS) Label(tr("Limiti e anteprima"))
            if (group == Group.DUAL) DualTab(ed, b) { second = true; group = Group.SHAPE }
            else for (p in P.entries.filter { it.group == group && useful(it, t) }) {
                colorParts[p]?.let { Label(it) }
                if (p.toggle) SwitchRow(p.label, t.on(p), if (p == P.TAPER_LINK || p == P.TOUCH_LINK) tr("Muovendo una delle due lunghezze si muove anche l'altra") else null) { set(if (p == P.MATTER_SPLIT) t.split(it) else t.tied(p, if (it) 1f else 0f)) }
                else if (p == P.BLEND) { if (!two) { Label(p.label); com.enricomika.prodraw.engine.Blend.entries.let { all -> Chips(com.enricomika.prodraw.engine.Blend.menu, all[t[p].roundToInt()], { it.label }) { set(t.with(p, it.id.toFloat())) } } } }
                else if (p == P.OUTLINE) { Label(tr("Contorno sotto la penna")); Chips(com.enricomika.prodraw.brush.outlines.indices.toList(), t[p].roundToInt(), { com.enricomika.prodraw.brush.outlines[it] }) { set(t.with(p, it.toFloat())) } }
                else if (p == P.GRAIN_START) { Label(p.label); Chips(com.enricomika.prodraw.brush.grainStarts.indices.toList(), t[p].roundToInt(), { com.enricomika.prodraw.brush.grainStarts[it] }) { set(t.with(p, it.toFloat())) } }
                else if (p == P.SHAPE_FILTER || p == P.GRAIN_FILTER) { Label(p.label); Chips(com.enricomika.prodraw.brush.tipFilters.indices.toList(), t[p].roundToInt(), { com.enricomika.prodraw.brush.tipFilters[it] }) { set(t.with(p, it.toFloat())) } }
                else if (p in com.enricomika.prodraw.brush.bendable) { val open = bent == p && t[p] != 0f; val own = p in t.curves; val late = p in t.eases
                    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) { Box(Modifier.weight(1f)) { PillSlider(if (group == Group.PEN) p.label else p.label.substringAfter("→ ").replaceFirstChar { it.uppercase() }, t[p], p.min, p.max, text = if (p == P.PRESS_HUE) "${(t[p] * 180).roundToInt()}°" else pretty(t[p], p.min, p.max)) { v -> set(t.with(p, v)) } }
                        if (t[p] != 0f) PillButton(Icons.Curve, tr("Curva di “%1”", p.label) + (if (own) tr(", propria") else tr(", quella comune")) + if (late) tr(", con una gradualità propria") else "", own || late || open, size = 38.dp) { bent = if (open) null else p } }
                    if (open) { val acc = skin.accent; CurveBox(t.handles(p), acc, Modifier.fillMaxWidth().height(170.dp), p, label = tr("Curva di “%1”", p.label), draw = { curveLine(t.bends[p] ?: com.enricomika.prodraw.engine.Curve.eval(t.handles(p)), acc) }) { set(t.bend(p, it)) }
                        Row(verticalAlignment = Alignment.CenterVertically) { Text(if (own) tr("Vale solo per questo effetto.") else tr("È quella comune: toccala per darne una propria a questo effetto."), Modifier.weight(1f).padding(horizontal = 6.dp), fontSize = 12.sp, color = skin.dim); if (own) Chip(tr("Torna alla comune"), icon = Icons.Reset) { set(t.bend(p, null)) } }
                        PillSlider(tr("Gradualità"), t.ease(p), 0f, 1f) { v -> set(t.easeTo(p, v)) }
                        Row(verticalAlignment = Alignment.CenterVertically) { Text(if (late) tr("Questo effetto segue la mano con un passo tutto suo.") else tr("È quella della scheda %1: spostala per dare a questo effetto un passo suo.", Group.STABLE.label), Modifier.weight(1f).padding(horizontal = 6.dp), fontSize = 12.sp, color = skin.dim); if (late) Chip(tr("Come gli altri"), icon = Icons.Reset) { set(t.easeTo(p, null)) } } } }
                else if (p == P.GRAIN_BLEND || p == P.BURN_MODE) { Label(p.label); Chips(tipBlends, com.enricomika.prodraw.engine.Blend.entries[t[p].roundToInt()], { it.label }) { set(t.with(p, it.id.toFloat())) } }
                // Il centro e gli estremi sono le posizioni che si cercano di più: vicino il cursore ci si ferma.
                else if (p == P.FOLLOW) PillSlider(p.label, t[p], -1f, 1f, text = "${(t[p] * 100).roundToInt()}%") { v -> set(t.with(p, if (kotlin.math.abs(v) < .05f) 0f else if (kotlin.math.abs(v) > .97f) kotlin.math.sign(v) else v)) }
                // Dove i valori vanno dal minuscolo all'enorme il cursore è più fine in basso.
                else if (p == P.JITTER) Driven(t, p, led == p, { led = it }, ::set) { PillSlider(p.label, kotlin.math.sqrt(t[p]), 0f, kotlin.math.sqrt(p.max), text = "${(t[p] * 100).roundToInt()}%") { v -> set(t.with(p, v * v)) } }
                else if (p == P.MIN_SIZE || p == P.MAX_SIZE) PillSlider(p.label, kotlin.math.sqrt(t[p]), kotlin.math.sqrt(p.min), kotlin.math.sqrt(p.max), text = tr("%1 px", t[p].roundToInt())) { v -> set(t.with(p, v * v)) }
                else { val name = if (p == P.MATTER_SCALE && t.on(P.MATTER_SPLIT)) tr("Scala della grana nel metallo") else if (group == Group.COLOR) p.label.substringBefore(" (").substringAfter("→ ").replaceFirstChar { it.uppercase() } else tr(p.raw.removeSuffix(" con il dito"))
                    val text = when (p) { P.ANGLE, P.GRAIN_ANGLE -> "${t[p].roundToInt()}°"; P.PRESS_HUE, P.TILT_HUE -> "${(t[p] * 180).roundToInt()}°"; P.COUNT -> "${t[p].toInt()}"; P.CUT -> if (t[p] == 0f) tr("spenta") else pretty(t[p], p.min, p.max); P.TILT_FROM, P.SHOW_TILT, P.SHOW_TURN -> "${t[p].roundToInt()}°"; P.SHOW -> if (t[p] == 0f) tr("automatica") else pretty(t[p], p.min, p.max); P.PRESS_CURVE -> num("%.2f", t[p]); else -> pretty(t[p], p.min, p.max) }
                    if (p in com.enricomika.prodraw.brush.drivable) Driven(t, p, led == p, { led = it }, ::set) { PillSlider(name, t[p], p.min, p.max, text = text) { v -> set(t.with(p, v)) } }
                    else if (p !in com.enricomika.prodraw.brush.leaning) PillSlider(name, t[p], p.min, p.max, text = text) { v -> set(t.tied(p, v)) }
                    else { val open = leant == p && t[p] != 0f; val own = p in t.leans
                        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) { Box(Modifier.weight(1f)) { PillSlider(name, t[p], p.min, p.max, text = text) { v -> set(t.with(p, v)) } }
                            if (t[p] != 0f) PillButton(Icons.Lean, tr("Angolo di “%1”", p.label) + if (own) tr(", proprio") else tr(", quello comune"), own || open, size = 38.dp) { leant = if (open) null else p } }
                        if (open) { PillSlider(tr("Comincia da"), t.lean(p), P.TILT_FROM.min, P.TILT_FROM.max, text = "${t.lean(p).roundToInt()}°") { v -> set(t.leanTo(p, v)) }
                            Row(verticalAlignment = Alignment.CenterVertically) { Text(if (own) tr("Vale solo per questo effetto.") else tr("È quello comune: spostalo per darne uno proprio a questo effetto."), Modifier.weight(1f).padding(horizontal = 6.dp), fontSize = 12.sp, color = skin.dim); if (own) Chip(tr("Torna al comune"), icon = Icons.Reset) { set(t.leanTo(p, null)) } } } } }
            }
            if (group == Group.MATTER && t.on(P.MATTER)) { val two = t.on(P.MATTER_SPLIT); TipPicker(ed, if (two) tr("Grana del metallo") else tr("Grana del materiale"), Textures.grains, t.sheen, { set(sheened(t, it)) }) { tip = 2; pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }; if (two) TipPicker(ed, tr("Grana della ruvidità"), Textures.grains, t.burr, { set(burred(t, it)) }) { tip = 3; pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }; if (t.sheen.isEmpty() || two && t.burr.isEmpty()) Text(tr("Se non ne scegli una vale quella del tratto."), Modifier.padding(horizontal = 6.dp), fontSize = 12.sp, color = skin.dim) }
            if (group == Group.SHAPE) Text(tr("Segui il tratto: al 100% la punta gira con la linea, a metà la segue solo in parte, sotto lo zero gira al contrario."), Modifier.padding(horizontal = 6.dp), fontSize = 12.sp, color = skin.dim)
            if (group == Group.WET) Text(tr("Attacco: quanto colore resta sulla tela a ogni passaggio. Grado: fa risaltare la trama della punta. Grado e sfocatura valgono anche per lo sfumino; la sfocatura scioglie il colore già steso."), Modifier.padding(horizontal = 6.dp), fontSize = 12.sp, color = skin.dim)
            if (group == Group.TAPER && t[P.TAPER_IN] + t[P.TAPER_OUT] > 0f) Text(tr("Pressione in punta: agli estremi è come premere sempre meno, e cambia tutto ciò che il pennello lega alla pressione."), Modifier.padding(horizontal = 6.dp), fontSize = 12.sp, color = skin.dim)
            if (group == Group.GRAIN && t.on(P.GRAIN_MOVING)) Text(if (t[P.GRAIN_START] > .5f) tr("Quanto segue la punta: a zero ci passa sopra come sulla carta, al massimo la punta se la porta dietro e la striscia.") else tr("Diversa a ogni timbro la trama si confonde. Con le altre due si può scegliere quanto la punta se la trascina dietro."), Modifier.padding(horizontal = 6.dp), fontSize = 12.sp, color = skin.dim)
            if (group == Group.RENDER && !t.on(P.WET)) Text(tr("Soglia: dove il tratto copre più di così è pieno, il resto sparisce, senza bordi sfumati. Per luminosità: i colori si mescolano come luci, e tra due tinte lontane non passa il grigio."), Modifier.padding(horizontal = 6.dp), fontSize = 12.sp, color = skin.dim)
            if (group == Group.SHAPE && t.shape.isNotEmpty() || group == Group.GRAIN && t.grain.isNotEmpty()) Text(tr("Filtro: morbido media i dettagli troppo fini per vedersi; nitido ne conserva di più; netto non sfuma mai, e ingrandendo si vedono i quadretti."), Modifier.padding(horizontal = 6.dp), fontSize = 12.sp, color = skin.dim)
            if (group == Group.STABLE) Text(tr("Il filtro del movimento toglie i tremolii allo stesso modo a ogni velocità; l'espressione ne lascia tornare una parte. Con la pressione graduale il tratto si ingrossa a poco a poco."), Modifier.padding(horizontal = 6.dp), fontSize = 12.sp, color = skin.dim)
            if (group == Group.GRAIN && useful(P.GRAIN_CAMERA, t)) Text(tr("Sui modelli 3D: se segue la vista, la grana sta ferma davanti a te e girando il modello i tratti si coprono a vicenda, come su stoffa e pieghe. Spento, è stesa sulla superficie e continua uguale da ogni lato, come i mattoni di un muro."), Modifier.padding(horizontal = 6.dp), fontSize = 12.sp, color = skin.dim)
            if (group == Group.PEN) Text(tr("L'inclinazione si misura dalla penna dritta: sotto l'angolo scelto non succede niente (ogni effetto può averne uno suo, con il pulsante accanto al cursore), e l'effetto è pieno quando la penna è quasi sdraiata. La gradazione sfuma il timbro verso il bordo, come la mina usata di piatto."), Modifier.padding(horizontal = 6.dp), fontSize = 12.sp, color = skin.dim)
            if (group == Group.PEN) Text(tr("La curva comune vale per tutti gli effetti che non ne hanno una propria: si modella con il pulsante accanto al cursore. Schiacciamento: sopra lo zero la punta si stringe premendo; sotto è stretta a mano leggera e premendo si apre."), Modifier.padding(horizontal = 6.dp), fontSize = 12.sp, color = skin.dim)
            if (group == Group.COLOR) Text(tr("Il colore secondario si sceglie nel pannello Colore. Con la pressione, sotto lo zero si parte da lui e premendo si arriva al principale."), Modifier.padding(horizontal = 6.dp), fontSize = 12.sp, color = skin.dim)
            if (group == Group.PROPS) Row(Modifier.padding(top = 6.dp), Arrangement.spacedBy(6.dp)) {
                Chip(tr("Duplica"), icon = Icons.Copy) { ed.editing = ed.twin(b) }
                if (builtIn) Chip(tr("Ripristina"), icon = Icons.Reset) { ed.removeBrush(b); ed.editing = Defaults.brushes.first { it.id == b.id } }
                else if (ed.library.any { it.id == b.id }) Chip(tr("Elimina"), icon = Icons.Trash, danger = true) { ed.endStudio(false); ed.removeBrush(b) } }
        }
    }
}

/** Un valore che può dipendere dalla penna: il cursore [slider] e, accanto, da cosa dipende. */
@Composable
private fun Driven(t: Brush, p: P, asked: Boolean, onOpen: (P?) -> Unit, set: (Brush) -> Unit, slider: @Composable () -> Unit) {
    val alive = t[p] > if (p == P.COUNT) 1.99f else 0f; val open = asked && alive; val how = t.drive(p)
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) { Box(Modifier.weight(1f)) { slider() }
        if (alive) PillButton(Icons.Drive, tr("Da cosa dipende “%1”: %2", p.label, how.label.lowercase()), open || how != Drive.ALWAYS, size = 38.dp) { onOpen(if (open) null else p) } }
    if (!open) return
    Chips(Drive.entries, how, { it.label }) { set(t.driveBy(p, it)) }
    val own = p in t.leans; if (how == Drive.TILT) PillSlider(tr("Comincia da"), t.lean(p), P.TILT_FROM.min, P.TILT_FROM.max, text = "${t.lean(p).roundToInt()}°") { v -> set(t.leanTo(p, v)) }
    Row(verticalAlignment = Alignment.CenterVertically) { Text(when (how) { Drive.ALWAYS -> tr("Il valore scelto vale per tutto il tratto."); Drive.PRESS -> tr("Si parte %1 e premendo a fondo si arriva al valore scelto.", if (p == P.COUNT) tr("da uno") else tr("da zero")); Drive.LIGHT -> tr("Il valore scelto si ha a mano leggera, e premendo si riduce."); Drive.TILT -> tr("Con la penna dritta non c'è, e inclinandola si arriva al valore scelto. Con il dito resta spento.") }, Modifier.weight(1f).padding(horizontal = 6.dp), fontSize = 12.sp, color = skin.dim)
        if (how == Drive.TILT && own) Chip(tr("Torna al comune"), icon = Icons.Reset) { set(t.leanTo(p, null)) } }
}

/** Dove vanno i due cursori laterali quando si prende il pennello, strumento per strumento. */
@Composable
private fun StartSizes(ed: Editor, b: Brush) { var tool by remember { mutableStateOf(ed.tool.takeIf { it != Tool.CLONE } ?: Tool.BRUSH) }; val (size, opacity) = b.start(tool); fun put(s: Float, o: Float) { ed.editing = b.startAt(tool, s, o) }
    Label(tr("Misure di partenza")); Chips(listOf(Tool.BRUSH, Tool.SMUDGE, Tool.ERASER), tool, { when (it) { Tool.SMUDGE -> tr("Sfumino"); Tool.ERASER -> tr("Gomma"); else -> tr("Pennello") } }) { tool = it }
    PillSlider(tr("Dimensione di partenza"), size, 0f, 1f, text = tr("%1 px", b.diameter(size).let { if (it < 10f) num("%.1f", it) else "${it.roundToInt()}" })) { put(it, opacity) }
    PillSlider(if (tool == Tool.SMUDGE) tr("Forza di partenza") else tr("Opacità di partenza"), opacity, .01f, 1f, text = "${(b.alpha(opacity) * 100).roundToInt()}%") { put(size, it) }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { val c = ed.cfg; Chip(tr("Usa quelle dei cursori"), icon = Icons.Check, enabled = c.size != size || c.opacity != opacity) { put(c.size, c.opacity) }
        if (tool in b.starts) Chip(tr("Come il pennello"), icon = Icons.Reset) { ed.editing = b.copy(starts = b.starts - tool) } }
    Text(tr("I cursori laterali ci vanno quando scegli questo pennello. Sfumino e gomma, finché non le cambi, partono dalla dimensione del pennello."), Modifier.padding(horizontal = 6.dp), fontSize = 12.sp, color = skin.dim) }

/** I comandi che adesso non cambierebbero niente non si mostrano. */
private fun useful(p: P, t: Brush) = when (p) {
    P.SHAPE_FILTER -> t.shape.isNotEmpty(); P.GRAIN_FILTER -> t.grain.isNotEmpty(); P.BURN_MODE -> t[P.BURN] > 0f; P.GRAIN_TURN, P.GRAIN_START -> t.on(P.GRAIN_MOVING); P.GRAIN_FOLLOW -> t.on(P.GRAIN_MOVING) && t[P.GRAIN_START] > .5f
    P.TAPER_LIVE -> !t.on(P.WET) && t.dual == null && (t[P.TAPER_OUT] > 0f || t.on(P.TOUCH_TAPER) && t[P.TOUCH_OUT] > 0f); P.CUT, P.LUMI -> !t.on(P.WET); P.ORIENT -> t[P.FOLLOW] == 0f && !t.on(P.AZIMUTH); P.ROUGH_SCALE -> t.on(P.MATTER) && t.on(P.MATTER_SPLIT)
    P.MOTION_EXPR -> t[P.MOTION] > 0f; P.COUNT_J -> t[P.COUNT] >= 2f; P.BLUR_J -> t[P.BLUR] > 0f
    P.GRAIN_MIN -> t[P.GRAIN_J] + t[P.PRESS_BLEED] + t[P.TILT_BLEED] > 0f || P.GRAIN_DEPTH in t.drives; P.TAPER_LINK -> t[P.TAPER_IN] + t[P.TAPER_OUT] > 0f; P.TOUCH_LINK -> t.on(P.TOUCH_TAPER); P.TAPER_TIP, P.TAPER_PRESS -> t[P.TAPER_IN] + t[P.TAPER_OUT] > 0f
    P.TOUCH_IN, P.TOUCH_OUT, P.TOUCH_SIZE, P.TOUCH_OPACITY -> t.on(P.TOUCH_TAPER); P.TOUCH_TIP, P.TOUCH_PRESS -> t.on(P.TOUCH_TAPER) && t[P.TOUCH_IN] + t[P.TOUCH_OUT] > 0f
    P.DILUTION, P.PULL, P.CHARGE, P.ATTACK, P.WET_J, P.SHOW_WET -> t.on(P.WET)
    P.GRAIN_CAMERA -> t.grain.isNotEmpty() && !t.on(P.GRAIN_MOVING); P.TILT_GRAIN -> t[P.TILT_SIZE] > 0f && t.grain.isNotEmpty()
    P.SHOW_LOW -> !t.on(P.STAMP) || t.on(P.WET) && t.on(P.SHOW_WET); P.SHOW_TURN -> t.on(P.AZIMUTH) || t.dual?.on(P.AZIMUTH) == true
    else -> p.group != Group.MATTER || p == P.MATTER || t.on(P.MATTER) }

/** Schede che riguardano il pennello intero e non una delle sue due punte. */
private val whole = setOf(Group.DUAL, Group.MATTER, Group.PROPS, Group.ABOUT)
/** Le fusioni che hanno senso su un valore solo, senza colore. */
private val tipBlends = com.enricomika.prodraw.engine.Blend.entries.filter { it.id in 1..21 && it != com.enricomika.prodraw.engine.Blend.DARKER && it != com.enricomika.prodraw.engine.Blend.LIGHTER }
/** Quelle uguali a una delle combinazioni qui sopra non si ripetono. */
private val dualBlends: List<com.enricomika.prodraw.engine.Blend?> = tipBlends.filter { com.enricomika.prodraw.brush.dualOf(it) >= DUAL_BLEND }
/** Una grana scelta si deve vedere: se nessun cursore la usa parte dalla ruvidità. */
private fun sheened(b: Brush, n: String) = b.copy(sheen = n).let { val two = it.on(P.MATTER_SPLIT); if (n.isNotEmpty() && it[P.METAL_GRAIN] + (if (two) 0f else it[P.ROUGH_GRAIN]) == 0f) it.with(if (two) P.METAL_GRAIN else P.ROUGH_GRAIN, .6f) else it }
private fun burred(b: Brush, n: String) = b.copy(burr = n).let { if (n.isNotEmpty() && it[P.ROUGH_GRAIN] == 0f) it.with(P.ROUGH_GRAIN, .6f) else it }

/** Chi ha fatto il pennello, quando, la sua firma, e il punto a cui si può tornare. */
@Composable
private fun AboutBrush(ed: Editor, b: Brush) { val dim = Modifier.padding(horizontal = 6.dp); fun day(t: Long) = java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.LONG, java.text.DateFormat.SHORT, com.enricomika.prodraw.Lang.locale).format(java.util.Date(t))
    AuthorCard(ed, faceOf(ed, b.photo), b.author, tr("Autore del pennello"), { ed.editing = b.copy(author = it) }) { n -> ed.editing?.let { ed.editing = it.copy(photo = n) } }
    if (b.made > 0) Text(tr("Creato il %1", day(b.made)), dim, fontSize = 13.sp, color = skin.dim)
    val img by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, b.sign) { value = if (b.sign.isEmpty()) null else kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { ed.signImage(b.sign)?.asImageBitmap() } }
    img?.let { Box(Modifier.fillMaxWidth().height(84.dp).clip(RoundedCornerShape(20.dp)).background(skin.raised).padding(10.dp), Alignment.Center) { Image(it, tr("Firma dell'autore"), Modifier.fillMaxSize(), contentScale = ContentScale.Fit, colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(skin.text)) } }
    val mine = ed.author.isNotBlank() || ed.signature != null || ed.myPhoto.isNotEmpty()
    Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp)) { Chip(tr("Firma questo pennello"), icon = Icons.Pencil, enabled = mine) { ed.editing = ed.signBrush(b) }; if (b.sign.isNotEmpty()) Chip(tr("Togli la firma"), icon = Icons.Close) { ed.editing = b.copy(sign = "") } }
    if (!mine) { Text(tr("Per firmare serve il tuo nome o la tua firma: li chiede una volta sola."), dim, fontSize = 12.sp, color = skin.dim); SignRow(ed) }
    Label(tr("Punto di ripristino")); Text(if (b.back == null) tr("Conserva il pennello com'è adesso: dopo averlo ritoccato potrai tornarci.") else if (b.back.look == b.look) tr("Il pennello è com'era quando l'hai conservato.") else tr("Il pennello è cambiato da quando l'hai conservato."), dim, fontSize = 12.sp, color = skin.dim)
    Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp)) { Chip(if (b.back == null) tr("Conserva com'è") else tr("Aggiorna"), icon = Icons.Save) { ed.editing = b.copy(back = b.copy(back = null)) }
        b.back?.let { k -> Chip(tr("Torna a com'era"), icon = Icons.Reset, enabled = k.look != b.look) { ed.editing = b.copy(shape = k.shape, grain = k.grain, values = k.values, size = k.size, opacity = k.opacity, dual = k.dual, sheen = k.sheen, burr = k.burr, curves = k.curves, leans = k.leans, eases = k.eases, drives = k.drives, starts = k.starts) }; Chip(tr("Togli"), icon = Icons.Close) { ed.editing = b.copy(back = null) } } } }

/** Dove comincia ogni parte della variazione di colore. */
private val colorParts get() = mapOf(P.HUE_J to tr("A caso, a ogni timbro"), P.HUE_S to tr("A caso, a ogni tratto"), P.PRESS_HUE to tr("Premendo"), P.TILT_HUE to tr("Inclinando la penna"))

/** Seconda punta: la sua traccia si combina con quella principale. */
@Composable
private fun DualTab(ed: Editor, b: Brush, edit: () -> Unit) { val d = b.dual; var choose by remember(d == null) { mutableStateOf(d == null) }; var set by remember { mutableStateOf(tr("Texture")) }
    if (d != null) {
        Label(tr("Seconda punta: ") + d.name); StrokePreview(ed, d, Modifier.fillMaxWidth().height(46.dp))
        val mode = b[P.DUAL_MODE].roundToInt(); Chips(com.enricomika.prodraw.brush.dualModes.indices.toList(), mode - 1, { com.enricomika.prodraw.brush.dualModes[it] }) { ed.editing = b.with(P.DUAL_MODE, it + 1f) }
        Label(tr("Oppure una fusione dei livelli")); Chips(dualBlends, dualBlends.find { it?.id == mode - DUAL_BLEND }, { it!!.label }) { ed.editing = b.with(P.DUAL_MODE, DUAL_BLEND + it!!.id.toFloat()) }
        val free = b.on(P.DUAL_FREE); SwitchRow(tr("Dimensioni legate"), !free, if (free) tr("La seconda punta ha una misura sua, che il cursore della dimensione non cambia") else tr("La seconda punta cresce e si stringe insieme alla prima")) { ed.editing = b.linked(it, ed.brushWidth) }
        if (free) PillSlider(P.DUAL_OWN.label, kotlin.math.sqrt(b[P.DUAL_OWN]), 1f, kotlin.math.sqrt(P.DUAL_OWN.max), text = tr("%1 px", b[P.DUAL_OWN].roundToInt())) { v -> ed.editing = b.with(P.DUAL_OWN, v * v) }
        else PillSlider(P.DUAL_SIZE.label, b[P.DUAL_SIZE], P.DUAL_SIZE.min, P.DUAL_SIZE.max) { v -> ed.editing = b.with(P.DUAL_SIZE, v) }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { Chip(tr("Modifica la seconda punta"), icon = Icons.Pencil, onClick = edit); Chip(tr("Cambia"), choose, Icons.Brush) { choose = !choose }; Chip(tr("Togli"), icon = Icons.Trash, danger = true) { ed.editing = b.copy(dual = null) } }
    } else Text(tr("Aggiungi una seconda punta: la sua traccia ritaglia, scava o rinforza quella principale. Scegli da quale pennello partire."), Modifier.padding(horizontal = 6.dp), fontSize = 13.sp, color = skin.dim)
    if (choose) { val sets = ed.brushSets.filter { s -> ed.library.any { it.category == s } }; Chips(sets, set, { shown(it) }) { set = it }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { for (x in ed.library.filter { it.category == set && it.id != b.id }) Chip(x.title, d?.name == x.name) { ed.editing = b.copy(dual = x.copy(dual = null)); choose = false } } }
}

// ==== Regolazioni ====

@Composable
fun AdjustPanel(ed: Editor, modifier: Modifier) = PanelCard(modifier, tr("Regolazioni")) {
    Column(Modifier.weight(1f, false).verticalScroll(rememberScrollState())) {
        val icons = mapOf(Filter.HSB to Icons.Adjust, Filter.LIQUIFY to Icons.Smudge, Filter.CLONE to Icons.Stamp, Filter.PERSPECTIVE to Icons.Zoom, Filter.GAUSS to Icons.Drop)
        Label(tr("Colore")); for (f in Filter.entries.take(4)) MenuRow(icons[f] ?: Icons.Invert, f.label) { ed.startFilter(f) }
        MenuRow(Icons.Bucket, tr("Ricolora"), tr("Tocca una zona per darle il colore scelto")) { ed.startRecolor() }
        Label(tr("Effetti")); for (f in Filter.entries.drop(4)) MenuRow(icons[f] ?: Icons.Adjust, f.label) { ed.startFilter(f) }
        Text(tr("Si applicano al livello attivo o alla sola parte selezionata."), Modifier.padding(6.dp), fontSize = 12.sp, color = skin.dim)
    }
}

/** Curve: un tocco aggiunge un punto, trascinandolo fuori lo si toglie. */
@Composable
fun CurveEditor(ed: Editor) {
    var ch by remember { mutableStateOf(0) }; val names = listOf(tr("Tutti"), tr("Rosso"), tr("Verde"), tr("Blu")); val cols = listOf(skin.text, Color(0xFFFF6B6B), Color(0xFF5BD18B), Color(0xFF6BA8FF)); val curves = ed.curves
    val bars = remember(ed.histogram, ch) { ed.histogram?.heights(if (ch == 0) listOf(0, 1, 2) else listOf(ch - 1)) }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        CurveBox(curves[ch], cols[ch], Modifier.size(190.dp), ch, label = tr("Curva: %1", names[ch]), draw = {
            // Sotto le curve, i colori del livello com'erano: tutti e tre insieme o quello che si sta ritoccando.
            bars?.forEachIndexed { i, b -> val p = androidx.compose.ui.graphics.Path().apply { moveTo(0f, size.height); b.forEachIndexed { n, v -> lineTo((n + .5f) / b.size * size.width, (1 - v) * size.height) }; lineTo(size.width, size.height); close() }; drawPath(p, cols[if (ch == 0) i + 1 else ch].copy(alpha = .38f)) }
            for (k in 0..3) if (k == ch || k == 0 || curves[k].size > 2) curveLine(com.enricomika.prodraw.engine.Curve.eval(curves[k]), cols[k].copy(alpha = if (k == ch) 1f else .35f)) }) { n -> ed.updateCurves(curves.mapIndexed { k, v -> if (k == ch) n else v }) }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) { names.forEachIndexed { i, n -> Chip(n, ch == i) { ch = i } } }
    }
}

// ==== Azioni ====

private enum class ATab(val raw: String) { ADD("Aggiungi"), CANVAS("Tela"), SHARE("Esporta"), VIDEO("Video"), PREFS("Preferenze"), ACCESS("Accessibilità"), HELP("Gesti"), KEYS("Tastiera");
    val label get() = tr(raw) }

@Composable
fun ActionsPanel(ed: Editor, modifier: Modifier, onExport: (Format, Boolean) -> Unit) {
    var tab by rememberSaveable { mutableStateOf(ATab.ADD) }; var info by remember { mutableStateOf(false) }; var name by remember { mutableStateOf(false) }
    var sign by remember { mutableStateOf(false) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { it?.let(ed::insertImage) }
    val e = ed.engine; fun close(f: () -> Unit) { ed.panel = null; f() }
    PanelCard(modifier, tr("Azioni")) {
        Chips(ATab.entries, tab, { it.label }) { tab = it }
        Column(Modifier.weight(1f, false).verticalScroll(rememberScrollState())) {
            when (tab) {
                ATab.ADD -> {
                    MenuRow(Icons.Image, tr("Inserisci una foto"), tr("In un livello nuovo, pronta da posizionare")) { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
                    MenuRow(Icons.Camera, tr("Scatta una foto"), tr("Si apre la fotocamera, e lo scatto finisce in un livello nuovo")) { ed.takePhoto(false) }
                    MenuRow(Icons.Text, tr("Aggiungi testo"), tr("Resta modificabile dal pannello dei livelli")) { ed.startText() }
                    MenuRow(Icons.Pencil, tr("Firma"), if (ed.signature == null) tr("Creala una volta sola, poi la ritrovi qui") else tr("In un livello nuovo, del colore scelto")) { if (ed.signature == null) sign = true else ed.insertSignature() }
                    MenuRow(Icons.Cut, tr("Taglia")) { close { e.copy(true) } }; MenuRow(Icons.Copy, tr("Copia")) { close { e.copy(false) } }
                    MenuRow(Icons.Layers, tr("Copia tutto il visibile")) { close { e.copy(false, true) } }; MenuRow(Icons.Paste, tr("Incolla")) { close { e.paste() } } }
                ATab.CANVAS -> {
                    val free = !ed.hasModel; if (free) MenuRow(Icons.Crop, tr("Ritaglia e ridimensiona")) { ed.startCrop() }
                    MenuRow(Icons.Guide, tr("Guide e simmetria"), if (ed.guide.type.ordinal == 0) null else tr("Attiva: ") + ed.guide.type.label) { ed.startGuide() }
                    if (free) { MenuRow(Icons.FlipH, tr("Capovolgi in orizzontale")) { close { e.flipCanvas(true) } }; MenuRow(Icons.FlipV, tr("Capovolgi in verticale")) { close { e.flipCanvas(false) } }
                    MenuRow(Icons.Rotate, tr("Ruota di 90°")) { close { e.rotateCanvas(); e.whenIdle { android.os.Handler(android.os.Looper.getMainLooper()).post { ed.fitView() } } } } }
                    MenuRow(Icons.Book, tr("Versioni del disegno"), tr("Metti da parte un momento, poi confrontalo o tornaci")) { ed.panel = Panel.VERSIONS }
                    MenuRow(Icons.Merge, tr("Unisci tutti i livelli")) { close { e.flatten() } }
                    MenuRow(Icons.Image, tr("Finestra di riferimento"), tr("Tutta la tela, o un'immagine da tenere d'occhio")) { close { ed.showReference(true) } }
                    MenuRow(Icons.Fit, tr("Adatta allo schermo")) { close { ed.fitView() } }
                    MenuRow(Icons.Pencil, tr("Rinomina il disegno"), ed.title) { name = true }
                    if (ed.space.cmyk) SwitchRow(tr("Anteprima di stampa"), ed.proof, tr("Mostra i colori come usciranno dagli inchiostri")) { ed.showProof(it) }
                    MenuRow(Icons.Info, tr("Informazioni e statistiche"), ed.space.kind.label) { info = true } }
                ATab.VIDEO -> VideoTab(ed)
                ATab.SHARE -> { val now = ed.engine.state.collectAsState().value.doc; val moving = now?.animated == true || ed.hasModel; val pages = now?.paged == true
                    LaunchedEffect(Unit) { ed.refreshPreview() }; Text(tr("Per portare un file in un'altra app a schermo diviso, tieni premuto un formato e trascinalo."), Modifier.padding(horizontal = 6.dp, vertical = 4.dp), fontSize = 12.sp, color = skin.dim)
                    if (pages) { Label(tr("Tutte le pagine")); for ((f, n, t) in listOf(Triple(Format.PDF, tr("PDF di più pagine"), tr("Tutte le pagine visibili, in ordine")), Triple(Format.FRAMES, tr("Immagini PNG"), tr("Un'immagine per pagina, in un archivio")))) Row(verticalAlignment = Alignment.CenterVertically) { Box(Modifier.weight(1f).dragOut(f) { ed.parcel(f, ed.preview) }) { MenuRow(Icons.Share, n, t) { onExport(f, true) } }; PillButton(Icons.Save, tr("Salva %1 sul dispositivo", n), size = 42.dp) { onExport(f, false) } }; PdfPicker(ed); Label(tr("Pagina attuale")) }
                    if (moving) { Label(if (ed.hasModel) tr("Video e immagini animate") else tr("Animazione")); Chips(listOf(720, 1080, 4096), ed.motionSide, { if (it > 2000) tr("Misura piena") else tr("Fino a %1 px", it) }) { ed.motionSide = it }; Text(tr("Qualità del video MP4"), Modifier.padding(start = 6.dp, top = 6.dp, bottom = 4.dp), fontSize = 12.sp, color = skin.dim); Chips(com.enricomika.prodraw.io.FilmQuality.entries, ed.filmQuality, { it.label }) { ed.filmQuality = it }; if (com.enricomika.prodraw.io.Mp4.hasLight) SwitchRow(tr("Video leggero (HEVC)"), ed.prefs.hevc, tr("Pesa fino alla metà; qualche programma vecchio non lo apre")) { ed.prefs = ed.prefs.copy(hevc = it) } }
                    if (ed.hasModel && now?.scene?.moving != true) Text(tr("Il video riprende il modello che si muove: scegli il movimento dal pulsante ▷ sotto il modello."), Modifier.padding(horizontal = 6.dp), fontSize = 12.sp, color = skin.dim)
                    for (f in Format.entries.filter { (moving || !it.moving) && (ed.hasModel || !it.solid) && !(pages && it == Format.PDF) }.sortedBy { !it.moving && !it.solid }) { if (f == Format.GLB) Label(tr("Modello 3D")); if (f == Format.PNG && (moving || ed.hasModel)) Label(if (ed.hasModel) ed.parts.getOrNull(now?.part ?: 0)?.let { tr("Texture di “%1”", it) } ?: tr("Texture") else tr("Fotogramma attuale"))
                    Row(verticalAlignment = Alignment.CenterVertically) { Box(Modifier.weight(1f).dragOut(f) { ed.parcel(f, ed.preview) }) { MenuRow(Icons.Share, f.label, f.note) { onExport(f, true) } }; PillButton(Icons.Save, tr("Salva %1 sul dispositivo", f.label), size = 42.dp) { onExport(f, false) } }
                    if (f == Format.PDF) PdfPicker(ed); if (f == Format.GIF) SwitchRow(tr("Retinatura nella GIF"), ed.prefs.dither, tr("Imita con puntini i colori che mancano. Spenta, le zone restano piatte e il file pesa meno")) { ed.prefs = ed.prefs.copy(dither = it) }
                    if (f == Format.GIF) { SwitchRow(tr("Una sola tavolozza nella GIF"), ed.prefs.gifShared, tr("Tutti i fotogrammi usano gli stessi 255 colori: niente sfarfallio e file più piccolo, ma meno sfumature")) { ed.prefs = ed.prefs.copy(gifShared = it) }
                        if (now?.backgroundVisible == false) PillSlider(tr("Trasparente sotto l'opacità"), ed.prefs.gifAlpha, .02f, 1f, text = "${(ed.prefs.gifAlpha * 100).roundToInt()}%") { ed.prefs = ed.prefs.copy(gifAlpha = it) } } } }
                ATab.PREFS -> PrefsTab(ed)
                ATab.ACCESS -> AccessTab(ed)
                ATab.HELP -> GesturesTab(ed)
                ATab.KEYS -> KeysTab()
            }
        }
    }
    if (name) NameDialog(tr("Nome del disegno"), ed.title, { name = false }) { ed.title = it; ed.save() }
    if (info) CanvasInfo(ed) { info = false }
    if (sign) SignDialog(ed, { sign = false }) { ed.insertSignature() }
}

/** Quanto si comprimono i PDF: vale per tutti i modi di esportarli. */
@Composable
fun PdfPicker(ed: Editor) = Column(Modifier.padding(start = 6.dp, bottom = 6.dp), Arrangement.spacedBy(5.dp)) { val q = ed.prefs.pdf; Text(tr("Qualità del PDF"), fontSize = 12.sp, color = skin.dim); Chips(com.enricomika.prodraw.io.PdfQuality.entries, q, { it.label }) { ed.prefs = ed.prefs.copy(pdf = it) }
    Text(if (ed.openId != null && ed.space.cmyk) tr("In CMYK le immagini restano sempre senza perdite.") else q.note + ".", fontSize = 12.sp, color = skin.dim) }

@Composable
private fun CanvasInfo(ed: Editor, close: () -> Unit) { val st by ed.engine.state.collectAsState(); val d = st.doc ?: return
    AlertDialog(close, { TextButton(close) { Text(tr("Chiudi")) } }, title = { Text(ed.title) }, text = { Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(10.dp)) {
        Text(tr("Dimensioni: %1 × %2 px\nRisoluzione: %3 DPI (%4 × %5 cm)\nLivelli: %6 su %7\nColore: %8, %9 bit per canale", d.w, d.h, d.dpi, num("%.1f", d.w * 2.54f / d.dpi), num("%.1f", d.h * 2.54f / d.dpi), d.layers.size, ed.engine.maxLayers(d.w, d.h), d.space.kind.label, d.depth), fontSize = 14.sp)
        val s = ed.stats; val size by androidx.compose.runtime.produceState(0L, st.rev) { value = ed.diskSize() }
        Label(tr("Statistiche")); Text(listOfNotNull(tr("Tratti: %1", s.strokes), tr("Tempo di lavoro: %1", duration(s.ms)), tr("Creato il %1", if (s.created > 0) java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.LONG, java.text.DateFormat.SHORT, com.enricomika.prodraw.Lang.locale).format(java.util.Date(s.created)) else "—"), tr("Spazio sul dispositivo: %1 MB", num("%.1f", size / 1e6))).joinToString("\n"), Modifier.padding(start = 6.dp), fontSize = 14.sp)
        Label(tr("Autore")); AuthorCard(ed, ed.portrait, s.author, tr("Nome, finisce nei file esportati"), { ed.credit(it) }) { ed.portrait(it) }
        SpacePicker(ed, d.space) { ed.engine.changeSpace(it) }; DepthPicker(ed, d.depth) { ed.engine.changeDepth(it) } } })
}

private fun duration(ms: Long): String { val m = ms / 60_000; return if (m < 1) tr("meno di un minuto") else if (m < 60) tr("%1 min", m) else tr("%1 h %2 min", m / 60, m % 60) }

@Composable
fun DepthPicker(ed: Editor, cur: Int, on: (Int) -> Unit) { if (!ed.engine.deepSupported) return; Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { Label(tr("Bit per canale")); Chips(listOf(8, 16), cur, { tr("%1 bit", it) }) { on(it) }
    Text(if (cur == 16) tr("Sfumature senza gradini anche dopo molte regolazioni. Occupa il doppio della memoria.") else tr("Più livelli a disposizione. Con sfumature molto ampie possono vedersi dei gradini."), fontSize = 12.sp, color = skin.dim) } }

/** Scelta dello spazio colore, con il profilo di stampa se è CMYK. */
@Composable
fun SpacePicker(ed: Editor, cur: Space, on: (Space) -> Unit) { var list by remember { mutableStateOf(ed.profiles.list()) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u -> if (u != null) ed.importProfile(u) { id -> list = ed.profiles.list(); on(Space(Space.Kind.CMYK, id)) } }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Label(tr("Profilo colore")); Chips(Space.Kind.entries, cur.kind, { it.label }) { on(Space(it)) }
        Text(when (cur.kind) { Space.Kind.RGB -> tr("Va bene ovunque: web, social, altri schermi."); Space.Kind.P3 -> tr("Colori più accesi, sugli schermi che li mostrano."); Space.Kind.CMYK -> tr("Per la stampa: lo schermo simula gli inchiostri, TIFF e PDF escono in CMYK.") }, fontSize = 12.sp, color = skin.dim)
        if (cur.cmyk) { Chips(list, list.firstOrNull { it.first == cur.icc } ?: list[0], { it.second }) { on(Space(Space.Kind.CMYK, it.first)) }
            Chip(tr("Importa un profilo ICC"), icon = Icons.Plus) { pick.launch(arrayOf("*/*")) } } }
}

/** La lingua dell'app: quella del dispositivo o una a scelta. Sono le stesse che si trovano nelle impostazioni di Android. */
@Composable
fun LangPicker() { val c = LocalContext.current; var cur by remember(com.enricomika.prodraw.Lang.code) { mutableStateOf(com.enricomika.prodraw.Lang.chosen(c)) }
    Label(tr("Lingua")); Chips(listOf("") + com.enricomika.prodraw.Lang.all.keys, cur, { com.enricomika.prodraw.Lang.all[it] ?: tr("Come il dispositivo") }) { cur = it; com.enricomika.prodraw.Lang.choose(c, it) } }

@Composable
fun PrefsTab(ed: Editor) { val p = ed.prefs
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (ed.openId != null) MenuRow(Icons.Pill, tr("Componi le pillole"), tr("Scegli quali comandi contengono e dove stanno")) { ed.compose() }
        LangPicker()
        Label(tr("Il dito disegna")); Chips(FingerMode.entries, p.finger, { it.label }) { ed.prefs = p.copy(finger = it, penSeen = if (it == FingerMode.AUTO) false else p.penSeen) }
        Text(tr("Automatico: dopo il primo uso della penna le dita servono solo per i gesti, così il palmo non lascia segni."), Modifier.padding(horizontal = 6.dp), fontSize = 12.sp, color = skin.dim)
        SwitchRow(tr("Dita sotto la penna sospesa"), p.hoverTune, tr("Con la penna sollevata sopra la tela, due dita dell'altra mano: allargale per la dimensione, scorri in su o in giù per l'opacità. Non tutti i dispositivi sentono le dita con la penna vicina")) { ed.prefs = p.copy(hoverTune = it) }
        PressureEditor(ed)
        PillSlider(tr("Stabilizzazione per tutti i pennelli"), p.smooth, 0f, .95f) { ed.prefs = p.copy(smooth = it) }
        Label(tr("Pulsante della penna")); Chips(listOf(0, 1, 3, 2), p.penButton, { listOf(tr("Contagocce"), tr("Gomma"), tr("Niente"), tr("Menu rapido"))[it] }) { ed.prefs = p.copy(penButton = it) }
        Label(tr("Dimensione del pennello")); Chips(listOf(false, true), p.screenSize, { if (it) tr("Legata allo schermo") else tr("Legata alla tela") }) { ed.prefs = p.copy(screenSize = it) }
        Text(if (p.screenSize) tr("Ingrandendo la vista il tratto resta largo uguale sotto la penna: per i dettagli basta avvicinarsi.") else tr("Il pennello copre sempre gli stessi pixel, comunque sia ingrandita la vista."), Modifier.padding(horizontal = 6.dp), fontSize = 12.sp, color = skin.dim)
        SwitchRow(tr("Nascondi l'interfaccia mentre disegni"), p.tuck, tr("Torna poco dopo l'ultimo tratto, o subito toccando con un dito")) { ed.prefs = p.copy(tuck = it) }
        if (p.tuck) PillSlider(tr("Dopo un tratto di"), p.tuckWait, 0f, 3f, text = num("%.1f s", p.tuckWait)) { ed.prefs = ed.prefs.copy(tuckWait = it) }
        SwitchRow(tr("Tocca fuori per chiudere"), p.tapOutside, tr("Un tocco del dito fuori dal pannello aperto lo chiude senza disegnare")) { ed.prefs = p.copy(tapOutside = it) }
        SwitchRow(tr("Anteprima dei disegni con la penna"), p.peek, tr("Nella galleria, tenendo la penna sospesa sopra un disegno lo si vede in grande")) { ed.prefs = p.copy(peek = it) }
        SwitchRow(tr("Nomi delle icone con la penna"), p.hints, tr("Compaiono tenendo la penna sospesa sopra un'icona")) { ed.prefs = p.copy(hints = it) }
        PillSlider(tr("Velo fuori dalla selezione"), p.veil, 0f, 1f) { ed.prefs = ed.prefs.copy(veil = it) }
        SwitchRow(tr("Forme automatiche"), p.holdShape, tr("Resta fermo a fine tratto")) { ed.prefs = p.copy(holdShape = it) }
        if (p.holdShape) PillSlider(tr("Forme automatiche, attesa"), p.shapeWait, .2f, 1.5f, text = num("%.2f s", p.shapeWait)) { ed.prefs = ed.prefs.copy(shapeWait = it) }
        PillSlider(tr("Tocco prolungato, attesa"), p.holdWait, .2f, 1.5f, text = num("%.2f s", p.holdWait)) { ed.prefs = ed.prefs.copy(holdWait = it) }
        SwitchRow(tr("In Trasforma due dita muovono il disegno"), p.pinchBox, tr("Lo spostano, lo ingrandiscono e lo girano; spento, muovono la tela come sempre")) { ed.prefs = p.copy(pinchBox = it) }
        SwitchRow(tr("Trasforma in un passo solo"), p.oneStep, tr("Dopo la conferma Annulla toglie l'intera trasformazione, invece di ripercorrerla")) { ed.prefs = p.copy(oneStep = it) }
        PillSlider(tr("Annulla continuo, attesa"), p.undoWait, .25f, 1.5f, text = num("%.2f s", p.undoWait)) { ed.prefs = ed.prefs.copy(undoWait = it) }; PillSlider(tr("Annulla continuo, velocità"), p.undoRate, 2f, 25f, text = tr("%1 al secondo", p.undoRate.roundToInt())) { ed.prefs = ed.prefs.copy(undoRate = it.roundToInt().toFloat()) }
        Text(tr("Tieni ferme due dita per annullare a raffica, tre per ripetere."), Modifier.padding(horizontal = 6.dp), fontSize = 12.sp, color = skin.dim)
        SwitchRow(tr("Rotazione con due dita"), p.rotate) { ed.prefs = p.copy(rotate = it) }
        SwitchRow(tr("Contorno del pennello"), p.hover, tr("La sagoma del pennello sotto la penna sospesa. Alcuni dispositivi mostrano già una loro punta. Ogni pennello può avere il suo, dalle Proprietà")) { ed.prefs = p.copy(hover = it) }
        SwitchRow(tr("Contorno mentre disegni"), p.ringDraw, tr("Segue anche la penna o il dito che disegna")) { ed.prefs = p.copy(ringDraw = it) }
        if (p.hover || p.ringDraw) Chips(listOf(false, true), p.ringColor, { if (it) tr("Nel colore scelto") else tr("Bianco") }) { ed.prefs = p.copy(ringColor = it) }
        // Un pennello può mostrare il contorno anche se qui è spento.
        if (p.ringDraw || ed.ring(p.hover) > 0) { SwitchRow(tr("Punta dentro il contorno"), p.ringFill, tr("Sotto la penna sospesa si vede già il segno che lascerebbe: forma, colore e opacità")) { ed.prefs = p.copy(ringFill = it) }
            PillSlider(tr("Pressione stimata"), p.ringPress, .05f, 1f) { ed.prefs = ed.prefs.copy(ringPress = it) }
            Text(tr("Il contorno è largo come il tratto a quella pressione. Conta solo con i pennelli che cambiano premendo."), Modifier.padding(horizontal = 6.dp), fontSize = 12.sp, color = skin.dim) }
        SwitchRow(tr("Barra laterale a destra"), p.sideRight) { ed.sideTo(it) }
        SwitchRow(tr("Interfaccia chiara"), p.light) { ed.prefs = p.copy(light = it) }
        SwitchRow(tr("Tela sullo schermo esterno"), p.project, tr("Con un monitor o una TV collegati, lì si vede il disegno intero senza menu")) { ed.prefs = p.copy(project = it) }
        Label(tr("Firma e autore")); SignRow(ed); AuthorCard(ed, faceOf(ed, ed.myPhoto), ed.author, tr("Il tuo nome, per i disegni nuovi"), { ed.authorIs(it) }, mine = false) { ed.photoIs(it) }
        Text(tr("Il nome entra nelle informazioni di PNG, JPEG, TIFF e PDF. Lascialo vuoto per non metterlo. La foto va sui pennelli che firmi e nei disegni nuovi, e non entra nelle immagini esportate."), Modifier.padding(horizontal = 6.dp), fontSize = 12.sp, color = skin.dim)
    } }
