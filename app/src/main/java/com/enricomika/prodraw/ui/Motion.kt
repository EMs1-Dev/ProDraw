package com.enricomika.prodraw.ui

import com.enricomika.prodraw.num
import com.enricomika.prodraw.trc
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.stateDescription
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
import androidx.compose.foundation.layout.size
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
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.pointerInput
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
import com.enricomika.prodraw.tr
import com.enricomika.prodraw.Editor
import com.enricomika.prodraw.engine.Doc
import com.enricomika.prodraw.engine.Loop
import com.enricomika.prodraw.engine.animated
import com.enricomika.prodraw.engine.pageList
import com.enricomika.prodraw.engine.paged
import com.enricomika.prodraw.engine.backFrame
import com.enricomika.prodraw.engine.frameIndex
import com.enricomika.prodraw.engine.frontFrame
import com.enricomika.prodraw.Panel
import com.enricomika.prodraw.io.LapseReader
import kotlin.math.max
import kotlin.math.min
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
            Row(verticalAlignment = Alignment.CenterVertically) { Text(n.name, Modifier.weight(1f).padding(horizontal = 10.dp), fontSize = 14.sp, maxLines = 1); PillButton(Icons.Close, tr("Chiudi le opzioni"), size = 34.dp) { open = 0 } }
            PillSlider(tr("Resta fermo"), hold.toFloat(), 0f, 60f, text = if (hold == 0) tr("1 fotogramma") else tr("%1 fotogrammi", hold + 1)) { v -> val k = Math.round(v); if (k != hold) ed.changeAnim { it.copy(hold = if (k == 0) it.hold - x.id else it.hold + (x.id to k)) } }
            Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp)) { Chip(tr("Prima"), icon = Icons.Back, enabled = cur > 0) { ed.moveFrame(-1) }; Chip(tr("Dopo"), icon = Icons.Next, enabled = cur < f.size - 1) { ed.moveFrame(1) }
                Chip(tr("Duplica"), icon = Icons.Copy) { e.duplicateFrame() }; Chip(tr("Elimina"), icon = Icons.Trash, danger = true) { open = 0; e.deleteNodes(x.nodes.map { it.id }) }
                if (cur == 0 && f.size > 1) Chip(tr("Sfondo fisso"), a.back, Icons.Pin) { ed.changeAnim { it.copy(back = !it.back) } }; if (cur == f.size - 1 && f.size > 1) Chip(tr("Primo piano fisso"), a.front, Icons.Pin) { ed.changeAnim { it.copy(front = !it.front) } } } }
        if (open == 2 && !ed.playing) Column(Modifier.heightIn(max = 250.dp).verticalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) { Text(tr("Animazione"), Modifier.weight(1f).padding(horizontal = 10.dp), fontSize = 14.sp); PillButton(Icons.Close, tr("Chiudi le impostazioni"), size = 34.dp) { open = 0 } }
            Chips(Loop.entries, a.loop, { it.label }) { l -> ed.changeAnim { it.copy(loop = l) } }
            PillSlider(tr("Fotogrammi al secondo"), a.fps.toFloat(), 1f, 60f, text = "${a.fps}") { v -> val k = Math.round(v); if (k != a.fps) ed.changeAnim { it.copy(fps = k) } }
            PillSlider(tr("Fotogrammi vicini in trasparenza"), a.onion.toFloat(), 0f, 6f, text = if (a.onion == 0) tr("Nessuno") else "${a.onion}") { v -> val k = Math.round(v); if (k != a.onion) ed.changeAnim { it.copy(onion = k) } }
            if (a.onion > 0) { PillSlider(tr("Quanto si vedono"), a.onionAlpha, .05f, 1f) { v -> ed.changeAnim { it.copy(onionAlpha = v) } }; SwitchRow(tr("Colora i vicini"), a.tint, tr("In rosso quelli prima, in verde quelli dopo")) { v -> ed.changeAnim { it.copy(tint = v) } } } }
        Row(Modifier.height(54.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
            PillButton(if (ed.playing) Icons.Pause else Icons.Play, if (ed.playing) tr("Ferma") else tr("Riproduci"), ed.playing, size = 42.dp) { ed.play() }
            Row(Modifier.weight(1f, false).horizontalScroll(scroll), Arrangement.spacedBy(5.dp)) { f.forEachIndexed { i, x -> val sel = i == at; val fixed = x === d.backFrame || x === d.frontFrame
                Box(Modifier.height(cell).aspectRatio(1f).clip(RoundedCornerShape(12.dp)).background(if (d.backgroundVisible) paint(d.background) else Color(0xFFB9B9C0)).border(if (sel) 3.dp else 1.dp, if (sel) skin.accent else skin.line, RoundedCornerShape(12.dp)).alpha(if (x.shown) 1f else .35f)
                    .clickable { if (ed.playing) ed.stop() else if (i == cur) { open = if (open == 1) 0 else 1; return@clickable }; ed.pickFrame(i) }.semantics { contentDescription = tr("Fotogramma %1 di %2", i + 1, f.size); chosen(sel); if (!x.shown) stateDescription = tr("nascosto") }, Alignment.Center) {
                    for (l in x.leaves()) if (l.visible) thumbs[l.id]?.let { b -> Image(remember(b) { b.asImageBitmap() }, null, Modifier.fillMaxSize().padding(3.dp), contentScale = ContentScale.Fit, alpha = l.opacity) }
                    Text(if (fixed) "•" else "${i + 1}" + (a.hold[x.id]?.let { " +$it" } ?: ""), Modifier.align(Alignment.BottomEnd).padding(3.dp).clip(CircleShape).background(Color(0x99000000)).padding(horizontal = 5.dp), fontSize = 10.sp, lineHeight = 13.sp, color = Color.White) } } }
            PillButton(Icons.Plus, tr("Nuovo fotogramma"), size = 42.dp) { ed.stop(); ed.leaveMode(); e.addFrame() }
            PillButton(Icons.Adjust, tr("Impostazioni dell'animazione"), open == 2, size = 42.dp) { ed.stop(); open = if (open == 2) 0 else 2 }
        }
    }
}

/** Le pagine di un fumetto o di un quaderno. */
@Composable
fun Pages(ed: Editor, d: Doc) { val a = d.anim ?: return; val e = ed.engine; val thumbs by e.thumbs.collectAsState(); val paint = LocalPaint.current; var open by remember { mutableStateOf(false) }; androidx.activity.compose.BackHandler(open) { open = false }
    val f = d.frames; val cur = d.frameIndex; val x = f[cur]; val back = d.backFrame; val front = d.frontFrame; val shape = (d.w.toFloat() / d.h).coerceIn(.5f, 1.8f); val cell = 62.dp; val scroll = rememberScrollState(); val step = with(LocalDensity.current) { (cell * shape + 6.dp).roundToPx() }
    LaunchedEffect(cur, f.size) { val v = scroll.viewportSize; if (cur * step < scroll.value || (cur + 1) * step > scroll.value + v) scroll.animateScrollTo(max(0, cur * step - v / 2)) }
    fun number(i: Int) = i + 1 - if (back != null) 1 else 0
    Column(Modifier.pillSurface(RoundedCornerShape(28.dp)).padding(6.dp), Arrangement.spacedBy(8.dp)) {
        if (open) { Row(verticalAlignment = Alignment.CenterVertically) { Text(if (x === back) tr("Sotto tutte le pagine") else if (x === front) tr("Sopra tutte le pagine") else tr("Pagina %1 di %2", number(cur), d.pageList().size.coerceAtLeast(number(cur))), Modifier.weight(1f).padding(horizontal = 10.dp), fontSize = 14.sp, maxLines = 1); PillButton(Icons.Close, tr("Chiudi le opzioni"), size = 34.dp) { open = false } }
            Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp)) { Chip(tr("Prima"), icon = Icons.Back, enabled = cur > 0) { ed.moveFrame(-1) }; Chip(tr("Dopo"), icon = Icons.Next, enabled = cur < f.size - 1) { ed.moveFrame(1) }; Chip(tr("Duplica"), icon = Icons.Copy) { e.duplicateFrame() }; Chip(tr("Elimina"), icon = Icons.Trash, danger = true, enabled = f.size > 1) { open = false; e.deleteNodes(x.nodes.map { it.id }) }
                if (cur == 0 && f.size > 1) Chip(tr("Sotto a tutte"), a.back, Icons.Pin) { ed.changeAnim { it.copy(back = !it.back) } }; if (cur == f.size - 1 && f.size > 1) Chip(tr("Sopra a tutte"), a.front, Icons.Pin) { ed.changeAnim { it.copy(front = !it.front) } } } }
        Row(Modifier.height(66.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
            PillButton(Icons.Back, tr("Pagina precedente"), enabled = cur > 0, size = 40.dp) { ed.pickFrame(cur - 1) }
            Row(Modifier.weight(1f, false).horizontalScroll(scroll), Arrangement.spacedBy(6.dp)) { f.forEachIndexed { i, p -> val sel = i == cur; val fixed = p === back || p === front
                Box(Modifier.height(cell).aspectRatio(shape).clip(RoundedCornerShape(8.dp)).background(if (d.backgroundVisible) paint(d.background) else Color(0xFFB9B9C0)).border(if (sel) 3.dp else 1.dp, if (sel) skin.accent else skin.line, RoundedCornerShape(8.dp)).alpha(if (p.shown) 1f else .35f)
                    .clickable { if (sel) open = !open else ed.pickFrame(i) }.semantics { contentDescription = if (fixed) tr("Pagina fissa") else tr("Pagina %1", number(i)); chosen(sel) }, Alignment.Center) {
                    for (l in p.leaves()) if (l.visible) thumbs[l.id]?.let { b -> Image(remember(b) { b.asImageBitmap() }, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit, alpha = l.opacity) }
                    Text(if (fixed) "•" else "${number(i)}", Modifier.align(Alignment.BottomEnd).padding(3.dp).clip(CircleShape).background(Color(0x99000000)).padding(horizontal = 5.dp), fontSize = 10.sp, lineHeight = 13.sp, color = Color.White) } } }
            PillButton(Icons.Next, tr("Pagina successiva"), enabled = cur < f.size - 1, size = 40.dp) { ed.pickFrame(cur + 1) }
            PillButton(Icons.Plus, tr("Nuova pagina"), size = 42.dp) { ed.leaveMode(); e.addFrame() } } }
}

/** Quale pezzo di un video portare nell'animazione. */
@Composable
fun VideoDialog(ed: Editor, v: Editor.VideoAsk) { val long = v.ms / 1000f; var from by remember(v) { mutableStateOf(0f) }; var to by remember(v) { mutableStateOf(min(long, 5f)) }; var fps by remember(v) { mutableStateOf(12) }; var side by remember(v) { mutableStateOf(1280) }; var here by remember(v) { mutableStateOf(ed.videoHere) }
    val most = ed.videoRoom(v, side, here); val want = com.enricomika.prodraw.io.Film.times(from, to, fps).size; fun sec(s: Float) = num("%d:%04.1f", (s / 60).toInt(), s % 60)
    fun close() { ed.video = null }
    val shots by androidx.compose.runtime.produceState<Pair<Bitmap?, Bitmap?>>(null to null, v, from, to) { kotlinx.coroutines.delay(250); for (rough in listOf(true, false)) value = withContext(Dispatchers.IO) { runCatching { com.enricomika.prodraw.io.Film(ed.getApplication(), v.uri).use { it.shot((from * 1000).toLong(), 360, 360, rough) to it.shot((to * 1000).toLong() - 40, 360, 360, rough) } }.getOrDefault(value) } }
    androidx.compose.material3.AlertDialog(::close, { androidx.compose.material3.TextButton({ ed.importVideo(v, from, to, fps, side, here) }, enabled = most > 0) { Text(tr("Importa")) } }, dismissButton = { androidx.compose.material3.TextButton(::close) { Text(trc("finestra", "Annulla")) } }, title = { Text(tr("Importa il video")) }, text = { Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(10.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { for ((n, b) in listOf(tr("Inizio") to shots.first, tr("Fine") to shots.second)) Box(Modifier.weight(1f).aspectRatio((v.w.toFloat() / v.h).coerceIn(.75f, 2f)).clip(RoundedCornerShape(14.dp)).background(Color.Black), Alignment.BottomStart) { b?.let { Image(remember(it) { it.asImageBitmap() }, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }; Text(n, Modifier.padding(6.dp).clip(CircleShape).background(Color(0x99000000)).padding(horizontal = 8.dp, vertical = 2.dp), fontSize = 11.sp, color = Color.White) } }
        PillSlider(tr("Da"), from, 0f, long, text = sec(from)) { from = it.coerceAtMost((long - .1f).coerceAtLeast(0f)); if (to < from + .1f) to = min(long, from + .1f) }; PillSlider("A", to, 0f, long, text = sec(to)) { to = it.coerceAtLeast(min(long, .1f)); if (from > to - .1f) from = max(0f, to - .1f) }
        Label(tr("Fotogrammi al secondo")); Chips(listOf(6, 8, 12, 15, 24, 30), fps, { "$it" }) { fps = it }
        if (ed.videoHere) { Label(tr("Dove")); Chips(listOf(true, false), here, { if (it) tr("In questo disegno") else tr("In un disegno nuovo") }) { here = it } }
        if (!here) { Label(tr("Lato lungo")); Chips(listOf(720, 1280, 1920, 3840).filter { it <= max(v.w, v.h) || it == 720 }, side, { tr("%1 px", it) }) { side = it } }
        Text(if (most <= 0) tr("In questo disegno non c'è più posto per altri livelli.") else if (want > most) tr("Sarebbero %1 fotogrammi, ma qui ce ne stanno %2: si importano i primi %3. Accorcia il pezzo, o scegli meno fotogrammi al secondo o un lato più corto.", want, most, most) else if (want == 1) tr("Un fotogramma.") else tr("%1 fotogrammi, ognuno in un livello. L'audio non si importa.", want), fontSize = 13.sp, color = if (want > most) skin.danger else skin.dim) } }) }

/** Scheda Video del pannello Azioni. */
@Composable
fun VideoTab(ed: Editor) { val st by ed.engine.state.collectAsState(); val d = st.doc ?: return; val p = ed.prefs
    val size by produceState(0L, st.rev) { value = withContext(Dispatchers.IO) { ed.openId?.let { ed.store.lapse(it).length() } ?: 0L } }
    val film = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { it?.let(ed::askVideo) }; val pdf = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { it?.let { u -> ed.importPdf(u, true) } }
    if (!ed.hasModel) { Label(tr("Animazione"))
    SwitchRow(tr("Assistente animazione"), d.animated, tr("Ogni livello o gruppo diventa un fotogramma. Si esporta come video, GIF o PNG animato")) { ed.animate(it); if (it) ed.panel = null }
    MenuRow(Icons.Film, tr("Importa un video"), tr("Scegli il pezzo e quanti fotogrammi prendere")) { film.launch(arrayOf("video/*")) }
    Label(tr("Pagine"))
    SwitchRow(tr("Assistente pagine"), d.paged, tr("Per fumetti e quaderni: ogni livello o gruppo diventa una pagina, e si esporta tutto in un PDF")) { ed.animate(it, true); if (it) ed.panel = null }
    MenuRow(Icons.Book, tr("Importa le pagine di un PDF"), tr("Si aggiungono dopo la pagina attuale")) { pdf.launch(arrayOf("application/pdf")) } }
    Label(tr("Time-lapse"))
    MenuRow(Icons.Play, tr("Guarda ed esporta il time-lapse"), if (size == 0L) tr("Non c'è ancora niente di registrato") else if (size < 1_000_000) tr("Meno di 1 MB sul dispositivo") else num(tr("%.0f MB sul dispositivo"), size / 1e6)) { ed.panel = null; ed.lapseOpen = true }
    SwitchRow(tr("Registra mentre disegno"), p.lapse, tr("I passi annullati e i livelli privati non entrano nel video")) { ed.prefs = p.copy(lapse = it) }
    if (p.lapse) { Text(tr("Qualità della registrazione"), Modifier.padding(horizontal = 6.dp, vertical = 4.dp), fontSize = 14.sp); Chips(com.enricomika.prodraw.io.LapseQuality.entries, ed.lapseQuality, { it.label }) { ed.chooseLapse(it) }; if (ed.lapseQuality != p.lapseQuality) Chip(tr("Usala anche per i disegni nuovi")) { ed.prefs = p.copy(lapseQuality = ed.lapseQuality) }; Text(tr("Vale per questo disegno, da adesso in poi. Più è alta, più spazio occupa."), Modifier.padding(horizontal = 6.dp, vertical = 4.dp), fontSize = 12.sp, color = skin.dim) }
    if (size > 0) { var sure by remember { mutableStateOf(false) }; MenuRow(Icons.Trash, if (sure) tr("Tocca ancora per eliminare la registrazione") else tr("Elimina la registrazione"), if (sure) tr("Non si può annullare") else null, danger = true) { if (sure) { sure = false; ed.removeLapse() } else sure = true } }
}

/** Come si guarda il modello 3D. */
@Composable
// Sui telefoni stretti la barra scorre: per questo i materiali e la realtà aumentata vengono prima dei comandi della vista.
fun ModelBar(ed: Editor) = PillRow { Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) { val c = ed.cam
    Chip("3D", ed.solid, Icons.Cube) { ed.showSolid(true) }; Box(Modifier.padding(2.dp)); Chip(tr("Texture"), !ed.solid, Icons.Image) { ed.showSolid(false) }
    PillButton(Icons.Shine, tr("Materiale"), ed.panel == Panel.MATERIAL, size = 40.dp) { ed.panel = if (ed.panel == Panel.MATERIAL) null else Panel.MATERIAL }
    PillButton(Icons.Light, tr("Luci e ambiente"), ed.panel == Panel.LIGHT, size = 40.dp) { ed.showSolid(true); ed.panel = if (ed.panel == Panel.LIGHT) null else Panel.LIGHT }
    PillButton(if (ed.moving) Icons.Pause else Icons.Play, if (ed.moving) tr("Ferma il movimento") else tr("Movimento"), ed.moving || ed.panel == Panel.MOVE, size = 40.dp, onLong = { ed.panel = Panel.MOVE }) { if (ed.moving) ed.playModel() else ed.panel = if (ed.panel == Panel.MOVE) null else Panel.MOVE }
    PillButton(Icons.Ar, tr("Realtà aumentata"), size = 40.dp) { ed.startAr() }
    if (ed.solid) { PillButton(if (ed.camPan) Icons.Transform else Icons.Rotate, if (ed.camPan) tr("Le dita spostano il modello") else tr("Le dita girano il modello"), size = 40.dp) { ed.camPan = !ed.camPan; ed.message = if (ed.camPan) tr("Le dita spostano il modello") else tr("Le dita girano il modello") }
        PillButton(Icons.Fit, tr("Vista iniziale"), size = 40.dp) { ed.fitView() } }
    } }

/** Metallo e ruvidità: di tutto il modello, o da dipingere. */
@Composable
fun MaterialPanel(ed: Editor, modifier: Modifier) { val st by ed.engine.state.collectAsState(); val d = st.doc ?: return; val on = d.active.material
    fun word(m: Float, r: Float) = (if (m > .5f) tr("metallo") + " " else "") + if (r < .2f) tr("lucido") else if (r < .5f) tr("satinato") else if (r < .8f) tr("opaco") else tr("ruvido")
    PanelCard(modifier, tr("Materiale")) { Column(Modifier.weight(1f, false).verticalScroll(rememberScrollState()), Arrangement.spacedBy(9.dp)) {
        Label(tr("Si dipinge")); FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { Chip(tr("Il colore"), !on, Icons.Drop) { if (on) ed.paintMaterial(false) }; Chip(tr("Il materiale"), on, Icons.Shine) { if (!on) ed.paintMaterial(true) } }
        Text(if (on) tr("Pennello, gomma e riempimento lavorano su “%1” e non toccano i colori.", d.active.name) else tr("I materiali stanno in livelli a parte: si vedono nel pannello Livelli."), Modifier.padding(horizontal = 6.dp), fontSize = 12.sp, color = skin.dim)
        PillSlider(tr("Metallo"), ed.metal, 0f, 1f) { ed.setFinish(it, ed.rough) }; PillSlider(tr("Ruvidità"), ed.rough, 0f, 1f) { ed.setFinish(ed.metal, it) }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { for ((n, m, r) in listOf(Triple(tr("Specchio"), 1f, .05f), Triple(tr("Metallo"), 1f, .25f), Triple(tr("Metallo spazzolato"), 1f, .55f), Triple(tr("Smalto"), 0f, .08f), Triple(tr("Plastica"), 0f, .35f), Triple(tr("Argilla"), 0f, .9f))) Chip(n, ed.metal == m && ed.rough == r) { ed.setFinish(m, r) } }
        if (!on) SwitchRow(tr("Anche mentre dipingo il colore"), ed.bothPaint, tr("Ogni pennellata lascia insieme colore e materiale")) { ed.chooseBoth(it) }
        Label(ed.parts.getOrNull(d.part)?.let { tr("Tutta la parte “%1”", it) } ?: tr("Tutto il modello")); Text(tr("Dove non hai dipinto nessun materiale: %1.", word(d.metal, d.rough)), Modifier.padding(horizontal = 6.dp), fontSize = 12.sp, color = skin.dim)
        PillSlider(tr("Metallo del modello"), d.metal, 0f, 1f, onDone = { ed.engine.seal() }) { ed.wholeFinish(it, d.rough) }; PillSlider(tr("Ruvidità del modello"), d.rough, 0f, 1f, onDone = { ed.engine.seal() }) { ed.wholeFinish(d.metal, it) } } } }

/** Le parti di un modello: tocco, ci si dipinge; l'occhio le nasconde. */
@Composable
fun PartsRow(ed: Editor, d: Doc) { val names = ed.parts; if (names.isEmpty()) return; val list = d.sheets; val scroll = androidx.compose.foundation.lazy.rememberLazyListState(d.part.coerceAtLeast(1) - 1); LaunchedEffect(d.part) { scroll.animateScrollToItem((d.part - 1).coerceAtLeast(0)) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) { Row(verticalAlignment = Alignment.CenterVertically) { Box(Modifier.weight(1f)) { Label(tr("Parti del modello")) }
            val solo = list.withIndex().all { it.value.veiled == (it.index != d.part) }; PillButton(if (list[d.part].veiled) Icons.EyeOff else Icons.Eye, if (list[d.part].veiled) tr("Mostra la parte") else tr("Nascondi la parte"), size = 34.dp) { ed.veilPart(d.part, !list[d.part].veiled) }; Chip(if (solo) tr("Mostra tutte") else tr("Solo questa"), solo) { ed.soloPart(d.part) }; Chip(tr("Dipingi attraverso"), ed.through, Icons.Brush) { ed.paintThrough(!ed.through); if (ed.through) ed.message = tr("Il pennello arriva sulla parte scelta anche dove un'altra la copre") } }
        androidx.compose.foundation.lazy.LazyRow(state = scroll, horizontalArrangement = Arrangement.spacedBy(6.dp)) { items(names.size) { k -> Chip(names[k].let { if (it.length > 26) it.take(25) + "…" else it }, k == d.part, if (list[k].veiled) Icons.EyeOff else null) { if (k != d.part) ed.pickPart(k) } } } } }

/** Luci e ambiente del modello. Sul disco ogni luce sta dove guarda: al centro davanti, sul bordo dietro. */
@Composable
fun LightPanel(ed: Editor, modifier: Modifier) { val st by ed.engine.state.collectAsState(); val d = st.doc ?: return; val s = d.scene; var sel by remember { mutableStateOf(0) }; val k = sel.coerceAtMost(s.lights.size - 1); val on = ed.cam.light != 0; val done = { ed.engine.seal() }
    PanelCard(modifier, tr("Luci e ambiente"), trailing = { androidx.compose.material3.Switch(on, { ed.look(ed.cam.copy(light = if (it) 1 else 0)) }, Modifier.semantics { contentDescription = tr("Luci accese") }) }) { Column(Modifier.weight(1f, false).verticalScroll(rememberScrollState()), Arrangement.spacedBy(9.dp)) {
        if (!on) Text(tr("Senza luci il modello mostra solo i colori dipinti."), Modifier.padding(horizontal = 6.dp), fontSize = 12.sp, color = skin.dim)
        Label(tr("Disposizioni pronte")); Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp)) { for ((n, a, l) in com.enricomika.prodraw.engine.Scene.SETS) Chip(tr(n), s.lights == l && s.strength == a) { sel = 0; ed.changeScene { it.copy(lights = l, strength = a) } } }
        Label(trc("modello", "Luci"))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            LightDisc(s.lights, k, Modifier.size(150.dp), { sel = it }, { i, l -> ed.changeScene("luce$i") { o -> o.copy(lights = o.lights.mapIndexed { q, x -> if (q == i) l else x }) } }, done)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) { Chip(tr("Aggiungi"), icon = Icons.Plus, enabled = s.lights.size < com.enricomika.prodraw.engine.Scene.MAX) { val n = s.lights.size; ed.changeScene { it.copy(lights = it.lights + com.enricomika.prodraw.engine.Light(-.9f + n * 1.3f, .5f, -1, .8f)) }; sel = n }
                Chip(tr("Togli"), icon = Icons.Trash, enabled = s.lights.isNotEmpty(), danger = true) { ed.changeScene { it.copy(lights = it.lights.filterIndexed { i, _ -> i != k }) }; sel = (k - 1).coerceAtLeast(0) }; Text(tr("Trascina il punto: al centro la luce viene da davanti, sul bordo da dietro."), fontSize = 11.sp, lineHeight = 14.sp, color = skin.dim) } }
        s.lights.getOrNull(k)?.let { l -> fun set(key: String?, f: (com.enricomika.prodraw.engine.Light) -> com.enricomika.prodraw.engine.Light) = ed.changeScene(key) { o -> o.copy(lights = o.lights.mapIndexed { q, x -> if (q == k) f(x) else x }) }
            PillSlider(tr("Intensità della luce %1", k + 1), l.power, 0f, 3f, onDone = done) { v -> set("forza$k") { it.copy(power = v) } }
            Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) { for (c in listOf(-1, 0xFFFFE3C2.toInt(), 0xFFFFB066.toInt(), 0xFFFF6B5A.toInt(), 0xFFFF6BD0.toInt(), 0xFF9A7BFF.toInt(), 0xFF6BA8FF.toInt(), 0xFFCFE4FF.toInt(), 0xFF5BE0C0.toInt(), 0xFF9BE05B.toInt())) Dot(c, l.color == c, tr("Colore della luce")) { set(null) { it.copy(color = c) } }
                val own = ed.toShared(ed.color) or (255 shl 24); Chip(tr("Colore attuale"), l.color == own) { set(null) { it.copy(color = own) } } } }
        SwitchRow(tr("Girano con il modello"), s.follow, tr("Le luci e l'ambiente restano attaccati al modello quando lo giri")) { v -> ed.changeScene { it.copy(follow = v) } }
        Label(tr("Ambiente")); FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { for (a in com.enricomika.prodraw.engine.Ambient.entries) Chip(a.label, s.ambient == a) { ed.changeScene { it.copy(ambient = a) } } }
        PillSlider(tr("Quanto illumina"), s.strength, 0f, 2f, onDone = done) { v -> ed.changeScene("ambiente") { it.copy(strength = v) } }
        PillSlider(tr("Gira l'ambiente"), (s.turn * 180 / Math.PI).toFloat(), 0f, 360f, text = "${Math.round(s.turn * 180 / Math.PI)}°", onDone = done) { v -> ed.changeScene("giro") { it.copy(turn = (v * Math.PI / 180).toFloat()) } }
        PillSlider(tr("Esposizione"), s.exposure, .25f, 2.5f, onDone = done) { v -> ed.changeScene("esposizione") { it.copy(exposure = v) } }
        SwitchRow(tr("Mostra l'ambiente dietro"), s.backdrop, tr("Sfocato, al posto dello sfondo dell'app")) { v -> ed.changeScene { it.copy(backdrop = v) } } } } }

@Composable
private fun Dot(c: Int, on: Boolean, name: String, onClick: () -> Unit) = Box(Modifier.size(34.dp).clip(CircleShape).background(Color(c)).border(if (on) 3.dp else 1.dp, if (on) skin.accent else skin.line, CircleShape).clickable(onClick = onClick).semantics { contentDescription = "$name: ${com.enricomika.prodraw.io.Tints.name(c)}"; chosen(on) })

@Composable
private fun LightDisc(lights: List<com.enricomika.prodraw.engine.Light>, sel: Int, modifier: Modifier, pick: (Int) -> Unit, move: (Int, com.enricomika.prodraw.engine.Light) -> Unit, done: () -> Unit) { val s = skin; val now by androidx.compose.runtime.rememberUpdatedState(lights); val mv by androidx.compose.runtime.rememberUpdatedState(move); val pk by androidx.compose.runtime.rememberUpdatedState(pick); val end by androidx.compose.runtime.rememberUpdatedState(done)
    androidx.compose.foundation.Canvas(modifier.semantics { contentDescription = tr("Posizione delle luci"); val l = lights.getOrNull(sel); if (l != null) { stateDescription = tr("scelta la luce %1 di %2", sel + 1, lights.size)
        fun go(n: String, dx: Float, dy: Float) = act(n) { mv(sel, l.toDisc(l.onDisc() + com.enricomika.prodraw.engine.V(dx, dy))); end() }
        customActions = lights.indices.filter { it != sel }.map { i -> act(tr("Scegli la luce %1", i + 1)) { pk(i) } } + listOf(go(tr("Luce a sinistra"), -.1f, 0f), go(tr("Luce a destra"), .1f, 0f), go(tr("Luce in su"), 0f, -.1f), go(tr("Luce in giù"), 0f, .1f)) } }.pointerInput(Unit) { awaitEachGesture { val d = awaitFirstDown(); d.consume(); val r = size.width / 2f - 12.dp.toPx(); fun at(o: androidx.compose.ui.geometry.Offset) = com.enricomika.prodraw.engine.V((o.x - size.width / 2f) / r, (o.y - size.height / 2f) / r)
            if (now.isEmpty()) return@awaitEachGesture; val p = at(d.position); val i = now.indices.minBy { (now[it].onDisc() - p).len }; pk(i); val off = now[i].onDisc() - p; val grab = off.len * r < 26.dp.toPx(); if (!grab) mv(i, now[i].toDisc(p))
            while (true) { val c = awaitPointerEvent().changes.firstOrNull { it.id == d.id } ?: break; if (!c.pressed) break; if (c.position != c.previousPosition) mv(i, now[i].toDisc(at(c.position) + if (grab) off else com.enricomika.prodraw.engine.V(0f, 0f))); c.consume() }; end() } }) {
        val r = size.width / 2f - 12.dp.toPx(); drawCircle(androidx.compose.ui.graphics.Brush.radialGradient(listOf(s.raised, s.raised, s.bg), center, r), r); drawCircle(s.line, r, style = androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx())); drawCircle(s.dim.copy(alpha = .5f), r / 2, style = androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx(), pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(8f, 8f))))
        lights.forEachIndexed { i, l -> val v = l.onDisc(); val o = center + androidx.compose.ui.geometry.Offset(v.x * r, v.y * r); val z = (6 + 4 * l.power.coerceAtMost(2f)).dp.toPx(); drawCircle(Color(0x90000000), z + 2.5f.dp.toPx(), o); drawCircle(if (i == sel) s.accent else Color.White, z + 1.6f.dp.toPx(), o); drawCircle(Color(l.color), z, o) } } }

/** Come si muove il modello: con le sue animazioni, o girando da solo. */
@Composable
fun MovePanel(ed: Editor, modifier: Modifier) { val st by ed.engine.state.collectAsState(); val d = st.doc ?: return; val s = d.scene; val span = ed.span(s)
    PanelCard(modifier, tr("Movimento"), trailing = { if (s.moving) PillButton(if (ed.moving) Icons.Pause else Icons.Play, if (ed.moving) tr("Ferma") else tr("Riproduci"), ed.moving, size = 38.dp) { val p = ed.panel; ed.playModel(); ed.panel = p } }) { Column(Modifier.weight(1f, false).verticalScroll(rememberScrollState()), Arrangement.spacedBy(9.dp)) {
        if (ed.takes.isNotEmpty()) { Label(tr("Animazioni del modello")); FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { Chip(tr("Nessuna"), s.take < 0) { ed.restPose(); ed.changeMotion { it.copy(take = -1) } }; ed.takes.forEachIndexed { i, t -> Chip(t.name, s.take == i) { ed.changeMotion { it.copy(take = i) } } } }
            if (s.take >= 0) { PillSlider(tr("Velocità"), s.speed, .1f, 3f) { v -> ed.changeMotion { it.copy(speed = v) } }; val len = ed.takes.getOrNull(s.take)?.seconds ?: 1f
                PillSlider(tr("Momento"), if (ed.moving && s.move != com.enricomika.prodraw.engine.Move.NONE) 0f else ed.moment.coerceAtMost(len / s.speed), 0f, len / s.speed, text = num("%.1f s", ed.moment)) { ed.seek(it) }
                Text(tr("Fermandolo a metà si può dipingere il modello in quella posa."), Modifier.padding(horizontal = 6.dp), fontSize = 12.sp, color = skin.dim); if (!ed.moving && ed.moment > 0f) Chip(tr("Torna alla posa iniziale"), icon = Icons.Reset) { ed.restPose() } } }
        Label(tr("Movimento della vista")); FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { for (m in com.enricomika.prodraw.engine.Move.entries) Chip(m.label, s.move == m) { ed.changeMotion { it.copy(move = m) } } }
        if (s.move != com.enricomika.prodraw.engine.Move.NONE) { PillSlider(tr("Durata"), s.seconds, 1f, 30f, text = num(tr("%.1f secondi"), s.seconds)) { v -> ed.changeMotion { it.copy(seconds = v) } }; if (s.move != com.enricomika.prodraw.engine.Move.TURN) PillSlider(tr("Ampiezza"), s.amount, .05f, 1f) { v -> ed.changeMotion { it.copy(amount = v) } } }
        Text(if (s.moving) num(tr("Dura %.1f secondi. Da Azioni, Esporta diventa un video, una GIF o un PNG animato."), span) else tr("Scegli un movimento per riprodurlo o esportarlo come video."), Modifier.padding(horizontal = 6.dp), fontSize = 12.sp, color = skin.dim) } } }

/** Un modello con più varianti: si sceglie prima di aprirlo. */
@Composable
fun VariantsDialog(ask: Editor.Ask) { var pick by remember(ask) { mutableStateOf(ask.list.associate { it.key to it.chosen }) }
    androidx.compose.material3.AlertDialog({ ask.done(null) }, { androidx.compose.material3.TextButton({ ask.done(pick) }) { Text(tr("Importa")) } }, dismissButton = { androidx.compose.material3.TextButton({ ask.done(null) }) { Text(trc("finestra", "Annulla")) } }, title = { Text(tr("Quale versione?")) }, text = { Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
        Text(tr("Questo modello contiene più versioni: se ne importa una."), fontSize = 14.sp); for (v in ask.list) { Label(v.name); FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { for (o in v.options) Chip(o, pick[v.key] == o) { pick = pick + (v.key to o) } } } } }) }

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
        shot?.let { b -> Image(remember(b) { b.asImageBitmap() }, tr("Time-lapse"), Modifier.fillMaxSize().padding(top = 60.dp, bottom = if (ed.hasModel) 222.dp else 176.dp), contentScale = ContentScale.Fit) }
        if (r == null) { if (empty) Text(tr("Non c'è ancora niente di registrato.\nDisegna qualcosa e torna qui."), Modifier.align(Alignment.Center), color = Color.White, fontSize = 16.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center) else CircularProgressIndicator(Modifier.align(Alignment.Center)) }
        PillRow(Modifier.align(Alignment.TopStart)) { PillButton(Icons.Close, tr("Chiudi il time-lapse")) { ed.lapseOpen = false } }
        if (r != null) Column(Modifier.align(Alignment.BottomCenter).widthIn(max = 720.dp).pillSurface(RoundedCornerShape(28.dp)).padding(8.dp), Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { PillButton(if (run) Icons.Pause else Icons.Play, if (run) tr("Ferma") else tr("Riproduci"), run, size = 42.dp) { run = !run }
                Box(Modifier.weight(1f)) { PillSlider(tr("Momento"), at.toFloat(), 0f, max(1, r.count - 1).toFloat(), text = tr("%1 di %2", at + 1, r.count)) { run = false; at = Math.round(it) } } }
            if (ed.hasModel) Chips(com.enricomika.prodraw.LapseLook.entries, look, { it.label }) { ed.lapseLook = it }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { Chip(tr("30 secondi"), short) { short = true }; Chip(tr("Completo"), !short) { short = false } }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp), itemVerticalAlignment = Alignment.CenterVertically) { Text(tr("Qualità del video"), Modifier.padding(horizontal = 8.dp), fontSize = 13.sp, color = skin.dim); for (q in com.enricomika.prodraw.io.FilmQuality.entries) Chip(q.label, ed.filmQuality == q) { ed.filmQuality = q }; if (com.enricomika.prodraw.io.Mp4.hasLight) Chip(tr("HEVC, più leggero"), ed.prefs.hevc, Icons.Film) { ed.prefs = ed.prefs.copy(hevc = !ed.prefs.hevc) } }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val s = if (short) 30 else 0; Chip(tr("Condividi il video"), icon = Icons.Share) { export(s to true) }; Chip(tr("Salva"), icon = Icons.Save) { export(s to false) } } }
    }
}
