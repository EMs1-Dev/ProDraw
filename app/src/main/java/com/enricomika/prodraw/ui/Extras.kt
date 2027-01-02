package com.enricomika.prodraw.ui

import com.enricomika.prodraw.comma
import com.enricomika.prodraw.trc
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.customActions
import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.enricomika.prodraw.tr
import com.enricomika.prodraw.Act
import com.enricomika.prodraw.Editor
import com.enricomika.prodraw.Gesture
import com.enricomika.prodraw.Key
import com.enricomika.prodraw.Panel
import com.enricomika.prodraw.engine.Masks
import com.enricomika.prodraw.engine.TextSpec
import com.enricomika.prodraw.engine.V
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

// ==== Testo ====

@Composable
fun TextPanel(ed: Editor, modifier: Modifier) {
    val st by ed.engine.state.collectAsState(); val now = ed.textOf(st.doc); val id = ed.textId
    DisposableEffect(Unit) { onDispose { ed.textDone() } }
    if (now == null || id == null) { LaunchedEffect(id) { kotlinx.coroutines.delay(600); if (ed.panel == Panel.TEXT && ed.textOf(ed.engine.state.value.doc) == null) ed.panel = null }; return }
    var field by remember(id) { mutableStateOf(TextFieldValue(now.text, TextRange(0, now.text.length))) }; val focus = remember { FocusRequester() }; var forget by remember { mutableStateOf<String?>(null) }
    // Chi cambia lo stile subito dopo aver scritto non deve perdere le ultime lettere.
    val spec = now.typed(field.text)
    // Un annulla cambia il testo da fuori: il campo lo segue. Se invece il motore è solo rimasto indietro, lo si aspetta.
    LaunchedEffect(now.text) { do kotlinx.coroutines.delay(400) while (ed.textLate); ed.textOf(ed.engine.state.value.doc)?.let { if (it.text != field.text) field = TextFieldValue(it.text, TextRange(it.text.length)) } }
    LaunchedEffect(id) { if (now.text == tr("Testo")) runCatching { focus.requestFocus() } }
    val font = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u -> if (u != null) ed.importFont(u) { f -> ed.textOf(ed.engine.state.value.doc)?.let { ed.setText(it.copy(font = f)) } } }
    val heavy by androidx.compose.runtime.produceState(emptyList<Int>(), now.font) { value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { runCatching { ed.engine.fonts.weights(now.font) }.getOrDefault(emptyList()) } }
    PanelCard(modifier, tr("Testo"), trailing = { PillButton(Icons.Check, trc("pulsante", "Fine"), true, size = 38.dp) { ed.panel = null } }) {
        Column(Modifier.weight(1f, false).verticalScroll(rememberScrollState()), Arrangement.spacedBy(9.dp)) {
            OutlinedTextField(field, { val changed = it.text != field.text; field = it; if (changed) ed.setText(now.typed(it.text)) }, Modifier.fillMaxWidth().focusRequester(focus).semantics { contentDescription = tr("Testo del livello") }, minLines = 2, maxLines = 5, shape = RoundedCornerShape(20.dp), keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences))
            LetterTuning(spec, field.selection) { ed.setText(it) }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for ((k, n) in ed.fonts) FontChip(ed, k, n, spec.font == k, { if (k.startsWith("file:")) forget = k }) { ed.setText(spec.copy(font = k)) }
                Chip(tr("Importa un carattere"), icon = Icons.Plus) { font.launch(arrayOf("*/*")) } }
            PillSlider(tr("Dimensione"), spec.size, 8f, max(400f, spec.size), text = tr("%1 px", spec.size.roundToInt())) { ed.setText(spec.copy(size = it)) }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (heavy.size <= 2) Chip(tr("Grassetto"), spec.heft >= 600) { ed.setText(spec.copy(bold = spec.heft < 600, weight = 0)) }; Chip(trc("stile", "Corsivo"), spec.italic) { ed.setText(spec.copy(italic = !spec.italic)) }; Chip(tr("Sottolineato"), spec.underline) { ed.setText(spec.copy(underline = !spec.underline)) }
                Chip(tr("Solo contorno"), spec.outline > 0) { ed.setText(spec.copy(outline = if (spec.outline > 0) 0f else .04f)) }; Chip(tr("Tutto maiuscolo"), spec.caps) { ed.setText(ed.relaid(spec, spec.copy(caps = !spec.caps))) }; Chip(tr("Verticale"), spec.vertical) { ed.setText(ed.relaid(spec, spec.copy(vertical = !spec.vertical))) } }
            if (heavy.size > 2) { val at = heavy.minByOrNull { kotlin.math.abs(it - spec.heft) }; Label(tr("Peso delle lettere")); val names = com.enricomika.prodraw.engine.Fonts.weightNames; Chips(heavy, at, { names[(it ?: 400) / 100 - 1] }) { w -> if (w != null) ed.setText(ed.relaid(spec, spec.copy(weight = w, bold = w >= 600))) } }
            if (spec.outline > 0) PillSlider(tr("Spessore del contorno"), spec.outline, .005f, .2f, text = tr("%1 px", comma("${(spec.outline * spec.size * 10).roundToInt() / 10f}"))) { ed.setText(spec.copy(outline = it)) }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                (if (spec.vertical) listOf(tr("In alto"), tr("Al centro"), tr("In basso"), tr("Giustificato")) else listOf(tr("A sinistra"), tr("Al centro"), tr("A destra"), tr("Giustificato"))).forEachIndexed { i, n -> Chip(n, spec.align == i) { ed.setText(ed.relaid(spec, spec.copy(align = i))) } } }
            if (spec.align == 3) Text(tr("Le righe si allargano fino alla più lunga; l'ultima di ogni paragrafo resta com'è."), Modifier.padding(horizontal = 6.dp), fontSize = 12.sp, color = skin.dim)
            PillSlider(tr("Interlinea"), spec.leading, .6f, 3f) { ed.setText(spec.copy(leading = it)) }
            PillSlider(tr("Spazio tra le lettere"), spec.tracking, -.1f, 1f) { ed.setText(spec.copy(tracking = it)) }
            if (spec.kern.isNotEmpty() || spec.rise.isNotEmpty()) Chip(tr("Togli i ritocchi alle lettere"), icon = Icons.Reset) { ed.setText(spec.copy(kern = emptyMap(), rise = emptyMap())) }
            Text(tr("Nel testo, metti il cursore fra due lettere per avvicinarle o allontanarle, oppure sceglile per alzarle o abbassarle."), Modifier.padding(horizontal = 6.dp), fontSize = 12.sp, color = skin.dim)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Chip(tr("Usa il colore attuale"), icon = Icons.Drop) { ed.setText(spec.copy(color = ed.color)) }; Chip(tr("Sposta e ridimensiona"), icon = Icons.Transform) { ed.panel = null; ed.startTransform() } }
            Text(tr("Il testo resta modificabile finché non ci disegni sopra."), Modifier.padding(horizontal = 6.dp), fontSize = 12.sp, color = skin.dim)
        }
    }
    forget?.let { f -> AlertDialog({ forget = null }, { TextButton({ ed.removeFont(f); forget = null }) { Text(tr("Togli"), color = skin.danger) } }, dismissButton = { TextButton({ forget = null }) { Text(trc("finestra", "Annulla")) } }, title = { Text(tr("Togliere questo carattere?")) }, text = { Text(tr("I testi che lo usano restano come sono, ma modificandoli useranno il carattere lineare.")) }) }
}

/** I ritocchi alle singole lettere: con il cursore fra due si cambia il loro spazio, con delle lettere scelte la loro altezza sulla riga. */
@Composable
private fun LetterTuning(s: TextSpec, sel: TextRange, set: (TextSpec) -> Unit) { val t = s.text; val a = sel.min.coerceIn(0, t.length); val b = sel.max.coerceIn(0, t.length)
    if (a == b && a > 0 && a < t.length && t[a - 1] != '\n' && t[a] != '\n') { val i = t.offsetByCodePoints(a, -1); val e = t.offsetByCodePoints(a, 1)
        PillSlider(tr("Spazio fra “%1” e “%2”", t.substring(i, a), t.substring(a, e)), s.kern[a - 1] ?: 0f, -.5f, 1f) { set(s.kerned(a - 1..a - 1, it)) } }
    else if (b > a && (a > 0 || b < t.length)) { val part = t.substring(a, b).replace('\n', ' '); PillSlider(tr("Altezza di “%1” sulla riga", if (part.length > 12) part.take(11) + "…" else part), s.rise[a] ?: 0f, -1f, 1f) { set(s.raised(a until b, it)) } } }

@Composable
private fun FontChip(ed: Editor, id: String, name: String, on: Boolean, onLong: () -> Unit, onClick: () -> Unit) { val face = remember(id) { runCatching { androidx.compose.ui.text.font.FontFamily(ed.engine.fonts.face(id)) }.getOrNull() }
    Box(Modifier.height(tall(38.dp)).clip(CircleShape).background(if (on) skin.accent else skin.raised).combinedClickable(role = Role.RadioButton, onLongClickLabel = tr("Togli il carattere"), onLongClick = onLong, onClick = onClick).semantics { selected = on }.padding(horizontal = 14.dp), Alignment.Center) { Text(name, color = if (on) skin.onAccent else skin.text, fontSize = 15.sp, maxLines = 1, fontFamily = face) } }

// ==== Selezioni salvate ====

@Composable
fun SavedPanel(ed: Editor, modifier: Modifier) { val st by ed.engine.state.collectAsState(); val d = st.doc ?: return; val e = ed.engine; var rename by remember { mutableStateOf<Int?>(null) }
    PanelCard(modifier, tr("Selezioni salvate"), trailing = { PillButton(Icons.Plus, tr("Salva la selezione attuale"), enabled = d.selection != null, size = 38.dp) { ed.saveSelection() } }) {
        if (d.saved.isEmpty()) Text(tr("Seleziona una zona e tocca + per ritrovarla qui quando serve. Le selezioni si salvano con il disegno."), Modifier.padding(8.dp), fontSize = 13.sp, color = skin.dim)
        Column(Modifier.weight(1f, false).verticalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp)) { for (s in d.saved.reversed()) Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(skin.raised).clickable(onClickLabel = tr("Carica"), role = Role.Button) { e.loadSelection(s.id, Masks.Op.REPLACE) }.padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(s.name, Modifier.weight(1f), fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            PillButton(Icons.Plus, tr("Aggiungi %1 alla selezione", s.name), size = 34.dp) { e.loadSelection(s.id, Masks.Op.ADD) }; PillButton(Icons.Minus, tr("Togli %1 dalla selezione", s.name), size = 34.dp) { e.loadSelection(s.id, Masks.Op.SUBTRACT) }
            PillButton(Icons.Pencil, tr("Rinomina %1", s.name), size = 34.dp) { rename = s.id }; PillButton(Icons.Trash, tr("Elimina %1", s.name), size = 34.dp, tint = skin.danger) { e.dropSelection(s.id) } } }
        if (d.saved.isNotEmpty()) Text(tr("Un tocco sul nome la carica al posto di quella attuale."), Modifier.padding(horizontal = 6.dp), fontSize = 12.sp, color = skin.dim)
    }
    rename?.let { id -> NameDialog(tr("Nome della selezione"), d.saved.firstOrNull { it.id == id }?.name ?: "", { rename = null }) { e.renameSelection(id, it) } }
}

// ==== Azioni, gesti e tasti ====

val Act.icon: ImageVector get() = when (this) {
    Act.NONE -> Icons.Close; Act.QUICK -> Icons.Quick; Act.NEXT_QUICK -> Icons.Next; Act.UNDO -> Icons.Undo; Act.REDO -> Icons.Redo; Act.PICK -> Icons.Dropper; Act.PICK_BRUSH -> Icons.DropBrush; Act.NEXT_DECK -> Icons.Pills; Act.COMPOSE -> Icons.Pill; Act.VERSIONS -> Icons.Book; Act.SWAP_COLOR -> Icons.Swap; Act.ERASER -> Icons.Eraser; Act.LAST_BRUSH -> Icons.Sync; Act.BRUSHES -> Icons.Stamp
    Act.COLORS -> Icons.Drop; Act.LAYERS -> Icons.Layers; Act.NEW_LAYER -> Icons.Plus; Act.DUPLICATE -> Icons.Stack; Act.COPY -> Icons.Copy; Act.MERGE_DOWN -> Icons.Merge; Act.ALPHA_LOCK -> Icons.Lock; Act.CLEAR -> Icons.Clear; Act.CLIPBOARD -> Icons.Pick; Act.PASTE -> Icons.Paste; Act.CUT -> Icons.Cut
    Act.SELECT -> Icons.Select; Act.DESELECT -> Icons.Unselect; Act.TRANSFORM -> Icons.Transform; Act.FIT -> Icons.Fit; Act.FULLSCREEN -> Icons.EyeOff; Act.MIRROR -> Icons.FlipH; Act.REFERENCE -> Icons.Image; Act.SAVE -> Icons.Save; Act.RECOLOR -> Icons.Bucket; Act.PHOTO -> Icons.Camera; Act.FIND_LAYER -> Icons.Find; Act.RESELECT -> Icons.Reset }

@Composable
fun ActDialog(title: String, cur: Act, close: () -> Unit, on: (Act) -> Unit) = AlertDialog(close, { TextButton(close) { Text(trc("finestra", "Annulla")) } }, title = { Text(title) }, text = { Column(Modifier.verticalScroll(rememberScrollState())) {
    for (a in Act.entries) Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(if (a == cur) skin.accent.copy(alpha = .22f) else Color.Transparent).clickable(role = Role.RadioButton) { on(a); close() }.semantics { selected = a == cur }.padding(horizontal = 10.dp, vertical = 11.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) { Icon(a.icon, null, Modifier.size(20.dp)); Text(a.label, fontSize = 15.sp) } } })

@Composable
fun GesturesTab(ed: Editor) { var pick by remember { mutableStateOf<Gesture?>(null) }
    Text(tr("Tocca un gesto per scegliere cosa fa."), Modifier.padding(6.dp), fontSize = 12.sp, color = skin.dim)
    for (g in Gesture.entries) { val a = ed.gestures[g] ?: g.def; Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable(role = Role.Button) { pick = g }.padding(horizontal = 8.dp, vertical = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Icon(a.icon, null, Modifier.size(20.dp), tint = if (a == Act.NONE) skin.dim else skin.accent); Column(Modifier.weight(1f)) { Text(g.label, fontSize = 14.sp); Text(a.label + if ((a == Act.UNDO || a == Act.REDO) && g.name.startsWith("TAP") && g != Gesture.TAP1) tr(" (tenendo premuto: a raffica)") else "", fontSize = 12.sp, color = skin.dim) } } }
    Chip(tr("Ripristina i gesti"), icon = Icons.Reset) { ed.resetGestures() }
    Label(tr("Sempre attivi"))
    for ((g, t) in listOf(tr("Due dita") to tr("Zoom, spostamento e rotazione"), tr("Due dita con la penna sospesa") to tr("Allargando, la dimensione del pennello; scorrendo in su o in giù, l'opacità"), tr("Disegna e resta fermo") to tr("Forma pulita; con un altro dito diventa perfetta. Poi si ritocca con Modifica"), tr("Trascina il colore sulla tela") to tr("Riempimento"), tr("Tieni premuto il colore") to tr("Torna al colore precedente"), tr("Scorri un livello verso destra") to tr("Lo sceglie insieme ad altri, per raggrupparli o spostarli"), tr("Trascina un livello fuori dal pannello") to tr("Lo prendi in mano per portarlo in un altro disegno"), tr("Tieni premuta una voce del menu rapido") to tr("La cambia con un'altra azione"), tr("F6 sulla tastiera") to tr("Dalla tela ai pulsanti e ritorno: lì Tab e le frecce scorrono i comandi"), tr("Penna sospesa su un'icona") to tr("Mostra il suo nome"), tr("Se più dita sono scomode") to tr("In Accessibilità ci sono i Comandi a un dito: annulla, ripeti, ingrandisci e sposta con un tocco")))
        Column(Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) { Text(g, fontSize = 14.sp, fontWeight = FontWeight.Medium); Text(t, fontSize = 13.sp, color = skin.dim) }
    pick?.let { g -> ActDialog(g.label, ed.gestures[g] ?: g.def, { pick = null }) { ed.assign(g, it) } }
}

@Composable
fun KeysTab() { Text(tr("Con una tastiera collegata. In più: Spazio tenuto premuto sposta la tela, le frecce spostano ciò che stai trasformando, la rotella del mouse ingrandisce."), Modifier.padding(6.dp), fontSize = 12.sp, color = skin.dim)
    for ((g, l) in Key.all.groupBy { it.group }) { Label(g); for ((n, k) in l.groupBy { it.label }) Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 5.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) { Text(n, Modifier.weight(1f), fontSize = 14.sp)
        Text(k.joinToString("  o  ") { it.text }, Modifier.clip(RoundedCornerShape(10.dp)).background(skin.raised).padding(horizontal = 9.dp, vertical = 4.dp), fontSize = 12.sp, color = skin.dim) } } }

/** Sei azioni attorno al punto toccato, raggiungibili senza spostare la mano. */
@Composable
fun QuickMenu(ed: Editor) { val at = ed.quickAt ?: return; var change by remember { mutableStateOf<Int?>(null) }; val close by rememberUpdatedState { ed.quickAt = null }
    Layout({
        ed.quick.forEachIndexed { i, a -> Row(Modifier.pillSurface().combinedClickable(role = Role.Button, onLongClickLabel = tr("Cambia questa voce"), onLongClick = { change = i }) { ed.quickAt = null; ed.run(a, at) }.semantics { contentDescription = tr("Menu rapido: %1", a.label) }.padding(horizontal = 15.dp, vertical = 12.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { Icon(a.icon, null, Modifier.size(20.dp)); Text(a.label, Modifier.widthIn(max = 112.dp), fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) } }
        PillRow { PillButton(Icons.Close, tr("Chiudi il menu rapido"), size = 38.dp) { ed.quickAt = null } }
        QuickSwitch(ed)
    }, Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { close() } }) { m, c ->
        val edge = 10.dp.roundToPx(); val gap = 28.dp.roundToPx(); val p = m.map { it.measure(Constraints(maxWidth = max(1, c.maxWidth / 2 - gap - edge))) }; val up = 104.dp.roundToPx(); val mid = 40.dp.roundToPx()
        val left = maxOf(p[4].width, p[5].width) + gap; val right = maxOf(p[1].width, p[2].width) + gap; val tall = up + p[0].height
        val x = at.x.roundToInt().coerceIn(left + edge, max(left + edge, c.maxWidth - right - edge)); val y = at.y.roundToInt().coerceIn(tall + edge, max(tall + edge, c.maxHeight - tall - edge))
        layout(c.maxWidth, c.maxHeight) {
            fun put(i: Int, px: Int, cy: Int) = p[i].place(px, cy - p[i].height / 2)
            put(0, x - p[0].width / 2, y - up); put(1, x + gap, y - mid); put(2, x + gap, y + mid); put(3, x - p[3].width / 2, y + up); put(4, x - gap - p[4].width, y + mid); put(5, x - gap - p[5].width, y - mid); put(6, x - p[6].width / 2, y)
            // Il nome del menu sta sotto l'ultima voce, o sopra la prima se lì non c'è posto.
            val far = up + p[3].height / 2 + 10.dp.roundToPx() + p[7].height / 2; put(7, (x - p[7].width / 2).coerceIn(edge, max(edge, c.maxWidth - edge - p[7].width)), if (y + far + p[7].height / 2 + edge <= c.maxHeight) y + far else y - far) }
    }
    change?.let { i -> ActDialog(tr("Voce del menu rapido"), ed.quick[i], { change = null }) { ed.assignQuick(i, it) } }
}

/** I livelli uno sopra l'altro nel punto toccato: si sceglie quello che si voleva. */
@Composable
fun LayerMenu(ed: Editor) { val c = ed.layerChoice ?: return; val st by ed.engine.state.collectAsState(); val thumbs by ed.engine.thumbs.collectAsState(); val close by rememberUpdatedState { ed.layerChoice = null }
    Layout({ Column(Modifier.pillSurface(RoundedCornerShape(26.dp)).widthIn(min = 180.dp, max = 260.dp).heightIn(max = 330.dp).verticalScroll(rememberScrollState()).padding(8.dp), Arrangement.spacedBy(3.dp)) {
        for (l in c.ids.mapNotNull { id -> st.doc?.layers?.firstOrNull { it.id == id } }) { val on = l.id == st.doc?.activeId
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(if (on) skin.accent.copy(alpha = .22f) else Color.Transparent).clickable(role = Role.Button) { ed.takeLayer(l.id) }.semantics { chosen(on) }.padding(6.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) { Thumb(thumbs[l.id], false) { ed.takeLayer(l.id) }; Text(l.name, Modifier.weight(1f, false), fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) } } }
    }, Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { close() } }) { m, k -> val p = m[0].measure(Constraints(maxWidth = k.maxWidth, maxHeight = k.maxHeight)); val e = 10.dp.roundToPx(); val gap = 26.dp.roundToPx()
        val x = c.at.x.roundToInt(); val left = if (x + gap + p.width + e <= k.maxWidth) x + gap else x - gap - p.width
        layout(k.maxWidth, k.maxHeight) { p.place(left.coerceIn(e, max(e, k.maxWidth - p.width - e)), (c.at.y.roundToInt() - p.height / 2).coerceIn(e, max(e, k.maxHeight - p.height - e))) } }
}

/** Passa da un menu rapido all'altro, ne aggiunge e ne toglie. */
@Composable
private fun QuickSwitch(ed: Editor) { var list by remember { mutableStateOf(false) }; var name by remember { mutableStateOf(false) }; val many = ed.quicks.size > 1
    PillRow { if (many) PillButton(Icons.Back, tr("Menu precedente"), size = 34.dp) { ed.chooseQuick(ed.quickNow - 1) }
        Box { Text(ed.quicks[ed.quickNow].name, Modifier.clip(CircleShape).clickable(onClickLabel = tr("Scegli il menu rapido")) { list = true }.padding(horizontal = 14.dp, vertical = 7.dp).widthIn(max = 130.dp), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            DropdownMenu(list, { list = false }, shape = RoundedCornerShape(24.dp)) { Column(Modifier.padding(horizontal = 8.dp).widthIn(min = 210.dp)) {
                if (many) ed.quicks.forEachIndexed { i, q -> MenuRow(if (i == ed.quickNow) Icons.Check else Icons.Quick, q.name) { list = false; ed.chooseQuick(i) } }
                MenuRow(Icons.Plus, tr("Nuovo menu rapido")) { list = false; ed.addQuick() }; MenuRow(Icons.Pencil, tr("Rinomina questo")) { list = false; name = true }; if (many) MenuRow(Icons.Trash, tr("Elimina questo"), danger = true) { list = false; ed.dropQuick() } } } }
        if (many) PillButton(Icons.Next, tr("Menu successivo"), size = 34.dp) { ed.chooseQuick(ed.quickNow + 1) } }
    if (name) NameDialog(tr("Nome del menu rapido"), ed.quicks[ed.quickNow].name, { name = false }) { ed.renameQuick(it) }
}

// ==== Finestra di riferimento ====

/** Finestra mobile con tutta la tela o un'immagine da guardare: dita per muovere e ingrandire, pressione lunga per prendere un colore. */
@Composable
fun ReferenceWindow(ed: Editor, w: Int, h: Int) {
    if (!ed.reference) return; val dens = LocalDensity.current; fun px(v: Float) = with(dens) { v.dp.toPx() }
    var x by rememberSaveable { mutableStateOf(px(78f)) }; var y by rememberSaveable { mutableStateOf(px(84f)) }; var sw by rememberSaveable { mutableStateOf(px(260f)) }; var sh by rememberSaveable { mutableStateOf(px(280f)) }
    val ww = min(sw, w - px(16f)); val hh = min(sh, h - px(16f)); val at = Offset(x.coerceIn(0f, max(0f, w - ww)), y.coerceIn(0f, max(0f, h - hh)))
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(ed::importReference) }
    val b = if (ed.refLive) ed.refCanvas else ed.refImage
    Column(Modifier.offset { IntOffset(at.x.roundToInt(), at.y.roundToInt()) }.size(with(dens) { ww.toDp() }, with(dens) { hh.toDp() }).pillSurface(RoundedCornerShape(24.dp)).padding(7.dp), Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth().pointerInput(w, h) { detectDragGestures(onDragStart = { x = x.coerceIn(0f, max(0f, w - min(sw, w - px(16f)))); y = y.coerceIn(0f, max(0f, h - min(sh, h - px(16f)))) }) { c, d -> c.consume(); x += d.x; y += d.y } }, Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
            for ((live, n) in listOf(true to tr("Tela"), false to tr("Immagine"))) Box(Modifier.height(tall(32.dp)).clip(CircleShape).background(if (ed.refLive == live) skin.accent else skin.raised).clickable(role = Role.RadioButton) { ed.chooseReference(live) }.semantics { selected = ed.refLive == live }.padding(horizontal = 11.dp), Alignment.Center) { Text(n, fontSize = 13.sp, maxLines = 1, color = if (ed.refLive == live) skin.onAccent else skin.text) }
            Box(Modifier.weight(1f)); PillButton(Icons.Close, tr("Chiudi il riferimento"), size = 32.dp) { ed.showReference(false) } }
        Box(Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color(0xFF8E8E96)), Alignment.Center) {
            if (b != null) RefView(ed, b) else if (!ed.refLive) Chip(tr("Scegli un'immagine"), icon = Icons.Image) { pick.launch(arrayOf("image/*")) }
            Row(Modifier.align(Alignment.BottomEnd)) {
                if (b != null && !ed.refLive) PillButton(Icons.Image, tr("Cambia immagine di riferimento"), size = 34.dp, tint = Color.White) { pick.launch(arrayOf("image/*")) }
                Box(Modifier.size(34.dp).pointerInput(w, h) { detectDragGestures(onDragStart = { sw = min(sw, w - px(16f)); sh = min(sh, h - px(16f)) }) { c, d -> c.consume(); sw = (sw + d.x).coerceIn(px(190f), w - px(16f)); sh = (sh + d.y).coerceIn(px(150f), h - px(16f)) } }.semantics { contentDescription = tr("Misura della finestra di riferimento"); customActions = listOf(act(tr("Più grande")) { sw = (sw * 1.25f).coerceAtMost(w - px(16f)); sh = (sh * 1.25f).coerceAtMost(h - px(16f)) }, act(tr("Più piccola")) { sw = (sw / 1.25f).coerceAtLeast(px(190f)); sh = (sh / 1.25f).coerceAtLeast(px(150f)) }) }, Alignment.Center) { Icon(Icons.Corner, null, Modifier.size(20.dp), tint = Color.White) } }
        }
    }
}

@Composable
private fun RefView(ed: Editor, b: Bitmap) { var zoom by remember(ed.refLive) { mutableStateOf(1f) }; var pan by remember(ed.refLive) { mutableStateOf(Offset.Zero) }; val cur by rememberUpdatedState(b); val img = remember(b) { b.asImageBitmap() }
    fun fit(s: Size) = min(s.width / cur.width, s.height / cur.height) * zoom
    fun hold(s: Size) { val k = fit(s); val mx = max(0f, (cur.width * k - s.width) / 2 + s.width * .3f); val my = max(0f, (cur.height * k - s.height) / 2 + s.height * .3f); pan = Offset(pan.x.coerceIn(-mx, mx), pan.y.coerceIn(-my, my)) }
    fun s(z: IntSize) = Size(z.width.toFloat(), z.height.toFloat())
    Canvas(Modifier.fillMaxSize().semantics { contentDescription = tr("Immagine di riferimento"); customActions = listOf(act(tr("Ingrandisci")) { zoom = (zoom * 1.5f).coerceAtMost(24f) }, act(tr("Riduci")) { zoom = (zoom / 1.5f).coerceAtLeast(.5f) }, act(tr("Vedi tutto")) { zoom = 1f; pan = Offset.Zero }) }.pointerInput(Unit) { detectTapGestures(onDoubleTap = { zoom = 1f; pan = Offset.Zero }, onLongPress = { p -> val k = fit(s(size)); val x = ((p.x - size.width / 2f - pan.x) / k + cur.width / 2f).toInt(); val y = ((p.y - size.height / 2f - pan.y) / k + cur.height / 2f).toInt()
        if (x in 0 until cur.width && y in 0 until cur.height) { ed.haptic(); ed.pickReference(cur.getPixel(x, y)) } }) }
        .pointerInput(Unit) { detectTransformGestures { c, d, z, _ -> val o = Offset(size.width / 2f, size.height / 2f); val z1 = (zoom * z).coerceIn(.5f, 24f); val k = z1 / zoom; pan = (pan + o - c) * k + c - o + d; zoom = z1; hold(s(size)) } }) {
        val k = fit(size); val w = b.width * k; val h = b.height * k
        drawImage(img, dstOffset = IntOffset(((size.width - w) / 2 + pan.x).roundToInt(), ((size.height - h) / 2 + pan.y).roundToInt()), dstSize = IntSize(max(1, w.roundToInt()), max(1, h.roundToInt())), filterQuality = if (k > 3f) FilterQuality.None else FilterQuality.Medium) }
}

// ==== Livelli in mano ====

/** I livelli presi da un disegno restano in questa pillola, anche in galleria, finché non li si lascia. [drop] riceve il punto in cui la si lascia trascinandola. */
@Composable
fun CarriedPill(ed: Editor, inGallery: Boolean, drop: (Offset) -> Unit) { val c = ed.carried ?: return; var d by remember { mutableStateOf(Offset.Zero) }; val done by rememberUpdatedState(drop); val at = remember { arrayOfNulls<androidx.compose.ui.layout.LayoutCoordinates>(1) }
    Row(Modifier.offset { IntOffset(d.x.roundToInt(), d.y.roundToInt()) }.onGloballyPositioned { at[0] = it }.pillSurface().pointerInput(Unit) { var p = Offset.Zero; detectDragGestures(onDragStart = { p = it }, onDragCancel = { d = Offset.Zero }, onDragEnd = { val r = at[0]?.takeIf { it.isAttached }?.localToRoot(p); d = Offset.Zero; if (r != null) done(r) }) { e, v -> e.consume(); d += v } }
        .padding(5.dp).padding(start = 12.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
        Icon(Icons.Hand, null, Modifier.size(20.dp), tint = skin.accent); Column(Modifier.widthIn(max = 230.dp)) { Text(if (c.layers.size == 1) tr("In mano: %1", c.layers[0].name) else tr("In mano: %1 livelli", c.layers.size), fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis); if (inGallery) Text(tr("Tocca il disegno in cui lasciarli"), fontSize = 11.sp, color = skin.dim) }
        if (!inGallery) { Chip(tr("Lascia qui"), true) { ed.dropCarried(true) }; Chip(tr("Galleria"), icon = Icons.Gallery) { ed.close() } }
        PillButton(Icons.Close, tr("Lascia perdere"), size = 38.dp) { ed.dropCarried(false) } }
}
