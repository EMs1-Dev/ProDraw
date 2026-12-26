package com.enricomika.prodraw.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.enricomika.prodraw.Editor
import com.enricomika.prodraw.engine.Doc
import com.enricomika.prodraw.engine.Loop
import com.enricomika.prodraw.engine.animated
import com.enricomika.prodraw.engine.backFrame
import com.enricomika.prodraw.engine.frameIndex
import com.enricomika.prodraw.engine.frontFrame
import com.enricomika.prodraw.Panel
import com.enricomika.prodraw.io.LapseReader
import kotlin.math.max
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

// ==== Animazione ====

/** I fotogrammi in fila. Tocco: ci si passa; un altro tocco apre le sue opzioni. */
@Composable
fun Timeline(ed: Editor, d: Doc) { val a = d.anim ?: return; val e = ed.engine; val thumbs by e.thumbs.collectAsState(); val paint = LocalPaint.current
    var open by remember { mutableStateOf(0) } // 1: fotogramma, 2: impostazioni
    androidx.activity.compose.BackHandler(open != 0) { open = 0 }
    val cur = d.frameIndex; val f = d.frames; val at = if (ed.playing) ed.playAt else cur; val scroll = rememberScrollState(); val cell = 50.dp; val step = with(LocalDensity.current) { (cell + 5.dp).roundToPx() }
    LaunchedEffect(at, f.size) { val v = scroll.viewportSize; if (at * step < scroll.value || (at + 1) * step > scroll.value + v) scroll.animateScrollTo(max(0, at * step - v / 2)) }
    Column(Modifier.pillSurface(RoundedCornerShape(28.dp)).padding(6.dp), Arrangement.spacedBy(8.dp)) {
        if (open == 1 && !ed.playing) f.getOrNull(cur)?.let { x -> val n = x.nodes[0]; val hold = a.hold[x.id] ?: 0
            Row(verticalAlignment = Alignment.CenterVertically) { Text(n.name, Modifier.weight(1f).padding(horizontal = 10.dp), fontSize = 14.sp, maxLines = 1); PillButton(Icons.Close, "Chiudi le opzioni", size = 34.dp) { open = 0 } }
            PillSlider("Resta fermo", hold.toFloat(), 0f, 60f, text = if (hold == 0) "1 fotogramma" else "${hold + 1} fotogrammi") { v -> val k = Math.round(v); if (k != hold) ed.changeAnim { it.copy(hold = if (k == 0) it.hold - x.id else it.hold + (x.id to k)) } }
            Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp)) { Chip("Prima", icon = Icons.Back, enabled = cur > 0) { ed.moveFrame(-1) }; Chip("Dopo", icon = Icons.Next, enabled = cur < f.size - 1) { ed.moveFrame(1) }
                Chip("Duplica", icon = Icons.Copy) { e.duplicateFrame() }; Chip("Elimina", icon = Icons.Trash, danger = true) { open = 0; e.deleteNodes(x.nodes.map { it.id }) }
                if (cur == 0 && f.size > 1) Chip("Sfondo fisso", a.back, Icons.Pin) { ed.changeAnim { it.copy(back = !it.back) } }; if (cur == f.size - 1 && f.size > 1) Chip("Primo piano fisso", a.front, Icons.Pin) { ed.changeAnim { it.copy(front = !it.front) } } } }
        if (open == 2 && !ed.playing) Column(Modifier.heightIn(max = 250.dp).verticalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) { Text("Animazione", Modifier.weight(1f).padding(horizontal = 10.dp), fontSize = 14.sp); PillButton(Icons.Close, "Chiudi le impostazioni", size = 34.dp) { open = 0 } }
            Chips(Loop.entries, a.loop, { it.label }) { l -> ed.changeAnim { it.copy(loop = l) } }
            PillSlider("Fotogrammi al secondo", a.fps.toFloat(), 1f, 60f, text = "${a.fps}") { v -> val k = Math.round(v); if (k != a.fps) ed.changeAnim { it.copy(fps = k) } }
            PillSlider("Fotogrammi vicini in trasparenza", a.onion.toFloat(), 0f, 6f, text = if (a.onion == 0) "Nessuno" else "${a.onion}") { v -> val k = Math.round(v); if (k != a.onion) ed.changeAnim { it.copy(onion = k) } }
            if (a.onion > 0) { PillSlider("Quanto si vedono", a.onionAlpha, .05f, 1f) { v -> ed.changeAnim { it.copy(onionAlpha = v) } }; SwitchRow("Colora i vicini", a.tint, "In rosso quelli prima, in verde quelli dopo") { v -> ed.changeAnim { it.copy(tint = v) } } } }
        Row(Modifier.height(54.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
            PillButton(if (ed.playing) Icons.Pause else Icons.Play, if (ed.playing) "Ferma" else "Riproduci", ed.playing, size = 42.dp) { ed.play() }
            Row(Modifier.weight(1f, false).horizontalScroll(scroll), Arrangement.spacedBy(5.dp)) { f.forEachIndexed { i, x -> val sel = i == at; val fixed = x === d.backFrame || x === d.frontFrame
                Box(Modifier.height(cell).aspectRatio(1f).clip(RoundedCornerShape(12.dp)).background(if (d.backgroundVisible) paint(d.background) else Color(0xFFB9B9C0)).border(if (sel) 3.dp else 1.dp, if (sel) skin.accent else skin.line, RoundedCornerShape(12.dp)).alpha(if (x.shown) 1f else .35f)
                    .clickable { if (ed.playing) ed.stop() else if (i == cur) { open = if (open == 1) 0 else 1; return@clickable }; ed.pickFrame(i) }.semantics { contentDescription = "Fotogramma ${i + 1}" }, Alignment.Center) {
                    for (l in x.leaves()) if (l.visible) thumbs[l.id]?.let { b -> Image(remember(b) { b.asImageBitmap() }, null, Modifier.fillMaxSize().padding(3.dp), contentScale = ContentScale.Fit, alpha = l.opacity) }
                    Text(if (fixed) "•" else "${i + 1}" + (a.hold[x.id]?.let { " +$it" } ?: ""), Modifier.align(Alignment.BottomEnd).padding(3.dp).clip(CircleShape).background(Color(0x99000000)).padding(horizontal = 5.dp), fontSize = 10.sp, lineHeight = 13.sp, color = Color.White) } } }
            PillButton(Icons.Plus, "Nuovo fotogramma", size = 42.dp) { ed.stop(); ed.leaveMode(); e.addFrame() }
            PillButton(Icons.Adjust, "Impostazioni dell'animazione", open == 2, size = 42.dp) { ed.stop(); open = if (open == 2) 0 else 2 }
        }
    }
}

/** Scheda Video del pannello Azioni. */
@Composable
fun VideoTab(ed: Editor) { val st by ed.engine.state.collectAsState(); val d = st.doc ?: return; val p = ed.prefs
    val size by produceState(0L, st.rev) { value = withContext(Dispatchers.IO) { ed.openId?.let { ed.store.lapse(it).length() } ?: 0L } }
    if (!ed.hasModel) { Label("Animazione")
    SwitchRow("Assistente animazione", d.animated, "Ogni livello o gruppo diventa un fotogramma. Si esporta come video, GIF o PNG animato") { ed.animate(it); if (it) ed.panel = null } }
    Label("Time-lapse")
    MenuRow(Icons.Play, "Guarda ed esporta il time-lapse", if (size == 0L) "Non c'è ancora niente di registrato" else if (size < 1_000_000) "Meno di 1 MB sul dispositivo" else "%.0f MB sul dispositivo".format(java.util.Locale.ITALY, size / 1e6)) { ed.panel = null; ed.lapseOpen = true }
    SwitchRow("Registra mentre disegno", p.lapse, "I passi annullati e i livelli privati non entrano nel video") { ed.prefs = p.copy(lapse = it) }
    if (size > 0) { var sure by remember { mutableStateOf(false) }; MenuRow(Icons.Trash, if (sure) "Tocca ancora per eliminare la registrazione" else "Elimina la registrazione", if (sure) "Non si può annullare" else null, danger = true) { if (sure) { sure = false; ed.removeLapse() } else sure = true } }
}

/** Come si guarda il modello 3D. */
@Composable
// Sui telefoni stretti la barra scorre: per questo i materiali e la realtà aumentata vengono prima dei comandi della vista.
fun ModelBar(ed: Editor) = PillRow { Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) { val c = ed.cam
    Chip("3D", ed.solid, Icons.Cube) { ed.showSolid(true) }; Box(Modifier.padding(2.dp)); Chip("Texture", !ed.solid, Icons.Image) { ed.showSolid(false) }
    PillButton(Icons.Shine, "Materiale", ed.panel == Panel.MATERIAL, size = 40.dp) { ed.panel = if (ed.panel == Panel.MATERIAL) null else Panel.MATERIAL }
    PillButton(Icons.Ar, "Realtà aumentata", size = 40.dp) { ed.startAr() }
    if (ed.solid) { PillButton(if (ed.camPan) Icons.Transform else Icons.Rotate, if (ed.camPan) "Le dita spostano il modello" else "Le dita girano il modello", size = 40.dp) { ed.camPan = !ed.camPan; ed.message = if (ed.camPan) "Le dita spostano il modello" else "Le dita girano il modello" }
        PillButton(Icons.Light, "Luce", c.light != 0, size = 40.dp) { val n = (c.light + 1) % 3; ed.look(c.copy(light = n)); ed.message = listOf("Senza luci: solo i colori", "Luce morbida", "Luce laterale")[n] }
        PillButton(Icons.Fit, "Vista iniziale", size = 40.dp) { ed.fitView() } }
    } }

/** Metallo e ruvidità: di tutto il modello, o da dipingere. */
@Composable
fun MaterialPanel(ed: Editor, modifier: Modifier) { val st by ed.engine.state.collectAsState(); val d = st.doc ?: return; val on = d.active.material
    fun word(m: Float, r: Float) = (if (m > .5f) "metallo " else "") + if (r < .2f) "lucido" else if (r < .5f) "satinato" else if (r < .8f) "opaco" else "ruvido"
    PanelCard(modifier, "Materiale") { Column(Modifier.weight(1f, false).verticalScroll(rememberScrollState()), Arrangement.spacedBy(9.dp)) {
        Label("Si dipinge"); FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { Chip("Il colore", !on, Icons.Drop) { if (on) ed.paintMaterial(false) }; Chip("Il materiale", on, Icons.Shine) { if (!on) ed.paintMaterial(true) } }
        Text(if (on) "Pennello, gomma e riempimento lavorano su “${d.active.name}” e non toccano i colori." else "I materiali stanno in livelli a parte: si vedono nel pannello Livelli.", Modifier.padding(horizontal = 6.dp), fontSize = 12.sp, color = skin.dim)
        PillSlider("Metallo", ed.metal, 0f, 1f) { ed.setFinish(it, ed.rough) }; PillSlider("Ruvidità", ed.rough, 0f, 1f) { ed.setFinish(ed.metal, it) }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { for ((n, m, r) in listOf(Triple("Specchio", 1f, .05f), Triple("Metallo", 1f, .25f), Triple("Metallo spazzolato", 1f, .55f), Triple("Smalto", 0f, .08f), Triple("Plastica", 0f, .35f), Triple("Argilla", 0f, .9f))) Chip(n, ed.metal == m && ed.rough == r) { ed.setFinish(m, r) } }
        if (!on) SwitchRow("Anche mentre dipingo il colore", ed.bothPaint, "Ogni pennellata lascia insieme colore e materiale") { ed.chooseBoth(it) }
        Label("Tutto il modello"); Text("Dove non hai dipinto nessun materiale: ${word(d.metal, d.rough)}.", Modifier.padding(horizontal = 6.dp), fontSize = 12.sp, color = skin.dim)
        PillSlider("Metallo del modello", d.metal, 0f, 1f, onDone = { ed.engine.seal() }) { ed.wholeFinish(it, d.rough) }; PillSlider("Ruvidità del modello", d.rough, 0f, 1f, onDone = { ed.engine.seal() }) { ed.wholeFinish(d.metal, it) } } } }

// ==== Time-lapse ====

@Composable
fun LapsePlayer(ed: Editor, export: (Pair<Int, Boolean>) -> Unit) {
    var rd by remember { mutableStateOf<LapseReader?>(null) }; var empty by remember { mutableStateOf(false) }; var at by remember { mutableStateOf(0) }; var run by remember { mutableStateOf(true) }; var shot by remember { mutableStateOf<Bitmap?>(null) }; var short by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) { rd = ed.lapseReader(); empty = rd == null }
    DisposableEffect(Unit) { onDispose { rd?.close(); ed.engine.filmEnd() } }; val look = ed.lapseLook
    val r = rd; val plan = remember(r, short, look) { if (r == null) emptyList() else ed.lapsePlan(r, if (short) 30 else 0) }
    // Uno scatto alla volta: si disegna fuori dal thread dell'interfaccia e si salta avanti se il dispositivo non sta al passo.
    fun shoot(rd: LapseReader, i: Int, k: Int) = runCatching { val (w, h) = ed.lapseSize(rd); Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { ed.lapseFrame(rd, k, LapseReader.turn(i, plan.size), it) } }.getOrNull()
    LaunchedEffect(r, plan, run, look) { if (r == null || !run) return@LaunchedEffect; if (at >= r.count - 1) at = 0; var i = plan.indexOfFirst { it >= at }.coerceAtLeast(0); var t = System.nanoTime()
        while (i < plan.size) { at = plan[i]; val b = withContext(Dispatchers.IO) { shoot(r, i, plan[i]) }; if (b != null) shot = b
            val spent = (System.nanoTime() - t) / 1e6; delay((33 - spent).toLong().coerceAtLeast(1)); i += max(1, ((System.nanoTime() - t) / 33_300_000).toInt()); t = System.nanoTime() }
        run = false }
    LaunchedEffect(r, at, run, look) { if (r != null && !run) withContext(Dispatchers.IO) { shoot(r, if (at >= r.count - 1) plan.lastIndex else plan.indexOfFirst { it >= at }.coerceAtLeast(0), at.coerceIn(0, r.count - 1)) }?.let { shot = it } }
    Box(Modifier.fillMaxSize().background(Color(0xF2101013)).eatTouches().windowInsetsPadding(WindowInsets.safeDrawing).padding(12.dp)) {
        shot?.let { b -> Image(remember(b) { b.asImageBitmap() }, "Time-lapse", Modifier.fillMaxSize().padding(top = 60.dp, bottom = if (ed.hasModel) 176.dp else 130.dp), contentScale = ContentScale.Fit) }
        if (r == null) { if (empty) Text("Non c'è ancora niente di registrato.\nDisegna qualcosa e torna qui.", Modifier.align(Alignment.Center), color = Color.White, fontSize = 16.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center) else CircularProgressIndicator(Modifier.align(Alignment.Center)) }
        PillRow(Modifier.align(Alignment.TopStart)) { PillButton(Icons.Close, "Chiudi il time-lapse") { ed.lapseOpen = false } }
        if (r != null) Column(Modifier.align(Alignment.BottomCenter).widthIn(max = 720.dp).pillSurface(RoundedCornerShape(28.dp)).padding(8.dp), Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { PillButton(if (run) Icons.Pause else Icons.Play, if (run) "Ferma" else "Riproduci", run, size = 42.dp) { run = !run }
                Box(Modifier.weight(1f)) { PillSlider("Momento", at.toFloat(), 0f, max(1, r.count - 1).toFloat(), text = "${at + 1} di ${r.count}") { run = false; at = Math.round(it) } } }
            if (ed.hasModel) Chips(com.enricomika.prodraw.LapseLook.entries, look, { it.label }) { ed.lapseLook = it }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { Chip("30 secondi", short) { short = true }; Chip("Completo", !short) { short = false }
                val s = if (short) 30 else 0; Chip("Condividi il video", icon = Icons.Share) { export(s to true) }; Chip("Salva", icon = Icons.Save) { export(s to false) } } }
    }
}
