package com.enricomika.prodraw.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyHorizontalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventTimeoutCancellationException
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.enricomika.prodraw.Deck
import com.enricomika.prodraw.Editor
import com.enricomika.prodraw.Part
import com.enricomika.prodraw.Piece
import com.enricomika.prodraw.Pills
import com.enricomika.prodraw.Spot
import com.enricomika.prodraw.brush.title
import com.enricomika.prodraw.tr
import com.enricomika.prodraw.trc
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Si trascina: [start], poi [move] con i punti nella finestra, e [end] dice se il dito si è alzato o se il gesto è stato interrotto.
 * Dove si scorre ([roll]: vero di lato, falso in su e in giù) si parte muovendosi di traverso o tenendo premuto. Un tocco semplice resta a chi sta sotto.
 */
private fun Modifier.lift(k: Any?, roll: Boolean?, start: (Offset) -> Unit, move: (Offset) -> Unit, end: (Boolean) -> Unit): Modifier = composed {
    val go by rememberUpdatedState(start); val to by rememberUpdatedState(move); val done by rememberUpdatedState(end); val origin = remember { arrayOf(Offset.Zero) }; val buzz = LocalHapticFeedback.current
    onGloballyPositioned { origin[0] = it.positionInRoot() }.pointerInput(k, roll) { awaitEachGesture { val d = awaitFirstDown(false, PointerEventPass.Initial); var on = false; var ok = false; val wait = viewConfiguration.longPressTimeoutMillis
        try { while (true) {
            val e = if (on || roll == null) awaitPointerEvent(PointerEventPass.Initial) else try { withTimeout(wait) { awaitPointerEvent(PointerEventPass.Initial) } } catch (_: PointerEventTimeoutCancellationException) { on = true; buzz.performHapticFeedback(HapticFeedbackType.LongPress); go(origin[0] + d.position); continue }
            val c = e.changes.firstOrNull { it.id == d.id } ?: break; if (c.changedToUpIgnoreConsumed()) { if (on) { c.consume(); ok = true }; break }
            val v = c.position - d.position; if (!on && v.getDistance() > viewConfiguration.touchSlop) { if (roll != null && (abs(v.x) >= abs(v.y)) == roll) break; on = true; go(origin[0] + c.position) }
            if (on) { to(origin[0] + c.position); c.consume() } } } finally { if (on) done(ok) } } } }

/** Ciò che si ha in mano: un comando, o la pillola intera che sta in [spot]. */
private class Held(val piece: Piece?, val spot: Spot?, val name: String)
/** Dove finirebbe: davanti al comando [at] di [spot]. [line] è il segno da mostrare. */
private class Aim(val spot: Spot, val at: Int, val line: Rect)

/** Dove stanno sullo schermo le pillole e i loro comandi, per capire su cosa si lascia. */
private class Board { val spots = HashMap<Spot, Rect>(); val pieces = HashMap<String, Rect>(); var card = Rect.Zero; var origin = Offset.Zero
    fun aim(p: Offset, pills: Pills, h: Held, reach: Float, thick: Float): Aim? {
        if (card.contains(p)) return null
        val (s, r) = spots.entries.map { it.key to it.value }.filter { (_, r) -> r.inflate(reach).contains(p) }.minByOrNull { (_, r) -> (r.center - p).getDistance() - r.minDimension / 2 } ?: return null
        val l = pills[s].orEmpty(); if (h.piece == null || l.isEmpty()) return Aim(s, 0, r)
        val at = l.indexOfFirst { x -> pieces[x.key]?.let { if (s.side) p.y < it.center.y else p.x < it.center.x } == true }.let { if (it < 0) l.size else it }
        val a = l.getOrNull(at)?.let { pieces[it.key] }; val b = l.getOrNull(at - 1)?.let { pieces[it.key] }; val m = if (s.side) a?.top ?: b!!.bottom else a?.left ?: b!!.right
        return Aim(s, at, if (s.side) Rect(r.left + 2 * thick, m - thick, r.right - 2 * thick, m + thick) else Rect(m - thick, r.top + 2 * thick, m + thick, r.bottom - 2 * thick)) } }

/** Le pillole da comporre: si trascinano i comandi da una all'altra, le pillole intere dalla loro maniglia, e dall'elenco in mezzo si prende ciò che manca. */
@Composable
fun Composer(ed: Editor, pills: Pills, wide: Boolean) { val board = remember { Board() }; var held by remember { mutableStateOf<Held?>(null) }; var at by remember { mutableStateOf(Offset.Zero) }; var aim by remember { mutableStateOf<Aim?>(null) }
    val now by rememberUpdatedState(pills); val tone = skin.accent; val dens = androidx.compose.ui.platform.LocalDensity.current; val reach = with(dens) { 22.dp.toPx() }; val thick = with(dens) { 1.5.dp.toPx() }
    fun set(p: Pills) { if (p != now) { ed.haptic(); ed.setPills(wide, p) } }
    fun track(p: Offset) { at = p; aim = held?.let { board.aim(p, now, it, reach, thick) } }
    fun drop(ok: Boolean) { val h = held; val a = aim; held = null; aim = null; if (!ok || h == null) return; val x = h.piece
        if (x == null) { if (a != null && a.spot != h.spot) set(Deck.carry(now, h.spot!!, a.spot)) } else if (a != null) set(Deck.put(now, x, a.spot, a.at)) else if (board.card.contains(at)) { if (Deck.fixed(x)) ed.message = tr("Il pulsante delle azioni non si può togliere: serve a tornare qui") else set(Deck.take(now, x)) } }
    fun hold(h: Held, roll: Boolean?) = Modifier.lift(h.piece?.key ?: h.spot, roll, { held = h; track(it) }, { track(it) }, { drop(it) })
    Box(Modifier.fillMaxSize().onGloballyPositioned { board.origin = it.positionInRoot() }.eatTouches().drawBehind { val o = 60.dp.toPx(); drawRect(Color.Black.copy(alpha = .5f), Offset(-o, -o), Size(size.width + 2 * o, size.height + 2 * o)) }) {
        PillFrame { for (s in Spot.entries) key(s) { val l = pills[s].orEmpty(); val placed = Modifier.onGloballyPositioned { board.spots[s] = it.boundsInRoot() }
            if (l.isEmpty()) { val hot = aim?.spot == s; val d = if (wide) PILL else 40.dp; Box(Modifier.layoutId(s).then(placed).size(if (s.side) PILL else d, if (s.side) d else PILL), Alignment.Center) { Box(Modifier.size(d).clip(CircleShape).background(if (hot) skin.accent.copy(alpha = .3f) else skin.pill.copy(alpha = .8f)).border(if (hot) 2.dp else 1.dp, if (hot) skin.accent else skin.dim, CircleShape).semantics { contentDescription = tr("Posto libero: %1", s.label) }, Alignment.Center) { Icon(Icons.Plus, null, Modifier.size(18.dp), tint = skin.dim) } } }
            else SpotPill(s, placed.alpha(if (held?.spot == s) .4f else 1f)) { tight -> Grip(s, hold(Held(null, s, tr("Pillola")), null)) { to -> set(Deck.carry(now, s, to)) }
                for ((i, x) in l.withIndex()) key(x.key) { val n = x.name(ed) ?: tr("Pennello eliminato"); Slot(ed, x, n, s, i, l.size, held?.piece == x, hold(Held(x, null, n), if (tight) !s.side else null).onGloballyPositioned { board.pieces[x.key] = it.boundsInRoot() }, { set(it) }, { now }) } } }
            Shelf(ed, pills, wide, held?.piece?.let { h -> pills.values.any { h in it } } == true, Modifier.onGloballyPositioned { board.card = it.boundsInRoot() }, { x, n -> hold(Held(x, null, n), true) }) { set(it) } }
        aim?.let { a -> if (pills[a.spot] != null) Canvas(Modifier.fillMaxSize()) { val r = a.line.translate(-board.origin); if (held?.piece == null) drawRoundRect(tone, r.topLeft, r.size, CornerRadius(r.minDimension / 2), style = androidx.compose.ui.graphics.drawscope.Stroke(3.dp.toPx())) else drawRoundRect(tone, r.topLeft, Size(r.width, r.height), CornerRadius(thick)) } }
        held?.let { h -> Box(Modifier.layout { m, c -> val b = m.measure(c.copy(minWidth = 0, minHeight = 0)); val p = at - board.origin; layout(c.maxWidth, c.maxHeight) { b.place((p.x.roundToInt() - 24.dp.roundToPx()).coerceIn(0, maxOf(0, c.maxWidth - b.width)), (p.y.roundToInt() - 76.dp.roundToPx()).coerceIn(0, maxOf(0, c.maxHeight - b.height))) } }) { PillRow { h.piece?.let { Face(ed, it) } ?: Icon(Icons.Grip, null, Modifier.padding(10.dp).size(20.dp)); Text(h.name, Modifier.padding(end = 12.dp).widthIn(max = 180.dp), fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) } } }
    } }

/** L'icona di un comando, o la punta se è un pennello. */
@Composable
private fun Face(ed: Editor, x: Piece) = Box(Modifier.size(40.dp), Alignment.Center) { val b = if (x.part == Part.OWN) ed.library.firstOrNull { it.id == x.brush } else null; if (b != null) OwnTip(ed, b.shape, skin.text) else Icon(x.icon, null, Modifier.size(24.dp), tint = skin.text) }

/** I posti in cui portare qualcosa, da scegliere con un tocco. */
@Composable
private fun Places(but: Spot?, pick: (Spot) -> Unit) { for (s in Spot.entries) if (s != but) MenuRow(Icons.Pill, s.label) { pick(s) } }

@Composable
private fun Menu(open: Boolean, close: () -> Unit, content: @Composable () -> Unit) = DropdownMenu(open, close, shape = RoundedCornerShape(24.dp)) { Column(Modifier.padding(horizontal = 8.dp).widthIn(min = 210.dp)) { content() } }

@Composable
private fun Grip(s: Spot, lift: Modifier, to: (Spot) -> Unit) { var open by remember { mutableStateOf(false) }; val n = tr("Sposta la pillola: %1", s.label)
    Box(lift.size(if (s.side) 44.dp else 26.dp, if (s.side) 26.dp else 44.dp).clip(CircleShape).clickable(role = Role.Button) { open = true }.semantics { contentDescription = n }, Alignment.Center) { Icon(Icons.Grip, null, Modifier.size(18.dp), tint = skin.dim); Menu(open, { open = false }) { Label(tr("Dove va la pillola?")); Places(s) { open = false; to(it) } } } }

/** Un comando dentro una pillola: si trascina, oppure un tocco apre le stesse scelte. */
@Composable
private fun Slot(ed: Editor, x: Piece, name: String, s: Spot, i: Int, n: Int, gone: Boolean, lift: Modifier, set: (Pills) -> Unit, now: () -> Pills) { var open by remember { mutableStateOf(false) }; var away by remember { mutableStateOf(false) }; fun go(f: () -> Pills) { open = false; set(f()) }
    Box(lift.alpha(if (gone) .3f else 1f).size(44.dp).hoverName(name).clip(CircleShape).clickable(role = Role.Button) { away = false; open = true }.semantics { contentDescription = name }, Alignment.Center) { Face(ed, x)
        Menu(open, { open = false }) { Label(name); if (away) Places(s) { to -> go { Deck.put(now(), x, to) } } else {
            if (i > 0) MenuRow(if (s.side) Icons.Up else Icons.Back, tr("Sposta prima")) { go { Deck.put(now(), x, s, i - 1) } }; if (i < n - 1) MenuRow(if (s.side) Icons.Down else Icons.Next, tr("Sposta dopo")) { go { Deck.put(now(), x, s, i + 2) } }
            MenuRow(Icons.Pill, tr("Porta in un'altra pillola")) { away = true }; if (!Deck.fixed(x)) MenuRow(Icons.Trash, tr("Togli dalla pillola"), danger = true) { go { Deck.take(now(), x) } } } } } }

/** L'elenco di ciò che si può aggiungere, le disposizioni, e come finire. Lasciandoci sopra un comando lo si toglie. */
@Composable
private fun Shelf(ed: Editor, pills: Pills, wide: Boolean, drop: Boolean, modifier: Modifier, hold: (Piece, String) -> Modifier, set: (Pills) -> Unit) { var own by remember { mutableStateOf(false) }; var new by remember { mutableStateOf(false) }; var name by remember { mutableStateOf(false) }
    val used = remember(pills) { pills.values.flatten().toSet() }; val free = remember(used, own, ed.library, ed.recent) { if (!own) Piece.all.filter { it !in used } else ed.library.sortedBy { b -> ed.recent.indexOf(b.id).let { if (it < 0) Int.MAX_VALUE else it } }.map { Piece.own(it.id) }.filter { it !in used } }
    Column(modifier.widthIn(max = 560.dp).pillSurface(RoundedCornerShape(28.dp)).then(if (drop) Modifier.border(2.dp, skin.danger, RoundedCornerShape(28.dp)) else Modifier).padding(14.dp), Arrangement.spacedBy(10.dp)) {
        Column(Modifier.weight(1f, false).verticalScroll(rememberScrollState()), Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(2.dp), Alignment.CenterVertically) { Box(Modifier.weight(1f)) { Label(tr("Componi le pillole")) }; PillButton(Icons.Pencil, tr("Rinomina la disposizione"), size = 38.dp) { name = true }; if (ed.decks.size > 1) PillButton(Icons.Trash, tr("Elimina la disposizione"), size = 38.dp, tint = skin.danger) { ed.dropDeck() } }
            // Il riquadro non deve cambiare altezza mentre ci si trascina sopra qualcosa.
            Box(Modifier.padding(horizontal = 6.dp)) { Text(tr("Trascina i comandi dove li vuoi, o toccali per scegliere. Dalla maniglia si sposta la pillola intera."), Modifier.alpha(if (drop) 0f else 1f), fontSize = 13.sp, color = skin.dim); if (drop) Text(tr("Lascia qui per toglierlo"), fontSize = 13.sp, color = skin.danger) }
            Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) { ed.decks.forEachIndexed { i, d -> Chip(d.name, i == ed.deckNow, role = Role.RadioButton) { ed.chooseDeck(i) } }
                Box { PillButton(Icons.Plus, tr("Nuova disposizione"), size = 38.dp) { new = true }; Menu(new, { new = false }) { Label(tr("Da dove parte?")); MenuRow(Icons.Copy, tr("Copia di questa")) { new = false; ed.addDeck(null) }; for (k in Deck.Kind.entries) MenuRow(Icons.Pill, k.label) { new = false; ed.addDeck(k) } } }
            }
            Chips(listOf(false, true), own, { if (it) tr("Pennelli") else tr("Comandi") }) { own = it }
            if (free.isEmpty()) Text(tr("Sono già tutti nelle pillole."), Modifier.padding(horizontal = 6.dp), fontSize = 13.sp, color = skin.dim)
            else key(own) { LazyHorizontalGrid(GridCells.Fixed(3), Modifier.fillMaxWidth().height(tall(46.dp) * 3 + 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { items(free, { it.key }) { x -> val n = x.name(ed) ?: return@items; var open by remember { mutableStateOf(false) }
                Row(hold(x, n).fillMaxSize().clip(CircleShape).background(skin.raised).clickable(role = Role.Button) { open = true }.padding(start = 6.dp, end = 14.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) { Face(ed, x); Text(n, Modifier.widthIn(max = 150.dp), fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Menu(open, { open = false }) { Label(tr("Dove metti “%1”?", n)); Places(null) { open = false; set(Deck.put(pills, x, it)) } } } } } }
        }
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp, Alignment.End), Alignment.CenterVertically) { PillButton(Icons.Reset, tr("Torna alla disposizione di partenza"), enabled = pills != Deck.base(wide, ed.prefs.sideRight), size = 38.dp) { ed.setPills(wide, null) }; Box(Modifier.weight(1f)); Chip(trc("finestra", "Annulla")) { ed.composed(false) }; Chip(trc("pulsante", "Fine"), true, Icons.Check) { ed.composed(true) } }
    }
    if (name) NameDialog(tr("Nome della disposizione"), ed.decks[ed.deckNow].name, { name = false }) { ed.renameDeck(it) } }
