package com.enricomika.prodraw

import android.content.Intent
import android.graphics.Bitmap
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsConfiguration
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.enricomika.prodraw.engine.Tool
import com.enricomika.prodraw.ui.name
import com.enricomika.prodraw.engine.V
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Le pillole composte trascinando, le disposizioni e i comandi spostati altrove. */
@RunWith(AndroidJUnit4::class)
class PillsUiTest {
    private val ins = InstrumentationRegistry.getInstrumentation(); private val auto = ins.uiAutomation; private val app = ins.targetContext.applicationContext as App
    private lateinit var act: MainActivity; private lateinit var ed: Editor; private lateinit var before: com.enricomika.prodraw.io.Prefs
    private fun ui(f: () -> Unit) = ins.runOnMainSync(f)
    private fun until(what: String, ms: Long = 20000, f: () -> Boolean) { val end = SystemClock.uptimeMillis() + ms; while (!f()) { if (SystemClock.uptimeMillis() > end) { shot("pillole-ko"); fail(what) }; SystemClock.sleep(60) } }
    private fun idle() { val l = CountDownLatch(1); app.engine.whenIdle { l.countDown() }; assertTrue(l.await(60, TimeUnit.SECONDS)); ins.waitForIdleSync() }
    private fun shot(n: String) { val b = auto.takeScreenshot() ?: return; File(ins.targetContext.getExternalFilesDir(null), "$n.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }
    private fun speak(l: String) { Lang.forced = l; ui { Lang.load(app) } }

    @Before fun open() { app.settings.run { fresh = false; lastSeen = BuildConfig.VERSION_CODE }; speak("it"); app.getSharedPreferences("prodraw", 0).edit().remove("decks").remove("deckNow").commit()
        act = ins.startActivitySync(Intent(ins.targetContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity; ed = ViewModelProvider(act)[Editor::class.java]; before = ed.prefs
        ui { ed.create(1000, 1000, 300, -1) }; until("si apre") { ed.openId != null && app.engine.state.value.doc != null }; idle() }
    @After fun shut() { val id = ed.openId; ui { ed.setup = null; ed.welcome = false; ed.panel = null; ed.leaveMode(); ed.prefs = before; if (id != null) ed.close() }; val end = SystemClock.uptimeMillis() + 20000; while (ed.openId != null && SystemClock.uptimeMillis() < end) SystemClock.sleep(100)
        repeat(3) { ins.waitForIdleSync(); SystemClock.sleep(250) }; if (id != null) app.store.delete(id); act.finish(); SystemClock.sleep(300); speak("it") }

    private fun hosts(v: View): List<RootForTest> = (if (v is RootForTest) listOf(v) else emptyList()) + ((v as? ViewGroup)?.let { g -> (0 until g.childCount).flatMap { hosts(g.getChildAt(it)) } } ?: emptyList())
    /** Tutte le finestre, anche menu e avvisi, che ne hanno una propria. */
    private fun roots(): List<View> = android.view.inspector.WindowInspector.getGlobalWindowViews()
    private fun <T> inside(f: (List<SemanticsNode>) -> T): T { ins.waitForIdleSync(); SystemClock.sleep(120); ins.waitForIdleSync(); var r: T? = null; ui { r = f(roots().flatMap(::hosts).flatMap { it.semanticsOwner.getAllSemanticsNodes(true) }) }; return r!! }
    private fun texts(c: SemanticsConfiguration) = c.getOrNull(SemanticsProperties.ContentDescription).orEmpty() + c.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } + listOfNotNull(c.getOrNull(SemanticsProperties.StateDescription), c.getOrNull(SemanticsActions.OnClick)?.label, c.getOrNull(SemanticsActions.OnLongClick)?.label) + c.getOrNull(SemanticsActions.CustomActions).orEmpty().map { it.label }
    private fun press(t: String) { until("manca “$t”", 8000) { inside { l -> l.firstNotNullOfOrNull { n -> n.config.takeIf { SemanticsActions.OnClick in it && texts(it).firstOrNull() == t } }?.let { it[SemanticsActions.OnClick].action!!(); true } ?: false } } }

    private fun shows(t: String) = inside { l -> l.any { n -> texts(n.config).any { it.contains(t) } } }
    private fun wantShown(t: String) = until("manca “$t”", 8000) { shows(t) }
    /** L'ultimo comando con quel nome: il primo può essere lo strumento nella barra. */
    private fun pressLast(t: String) { inside { l -> l.last { SemanticsActions.OnClick in it.config && texts(it.config).firstOrNull() == t }.config[SemanticsActions.OnClick].action!!() }; ins.waitForIdleSync(); SystemClock.sleep(250) }
    /** Porta in vista il comando [t] e lo sceglie. */
    private fun choose(t: String) { press(t); ins.waitForIdleSync(); SystemClock.sleep(250) }

    private val wide get() = act.window.decorView.let { it.width / it.resources.displayMetrics.density } >= 620f
    private val now get() = ed.pills(wide)
    private fun piece(p: Part) = Piece(p)
    private fun where(p: Piece) = now.entries.firstOrNull { p in it.value }?.key
    /** Dove sta sullo schermo il primo elemento con quel nome. */
    private fun at(t: String): V { var r: V? = null; until("manca “$t”", 8000) { r = inside { l -> l.firstOrNull { texts(it.config).firstOrNull() == t && it.boundsInRoot.width > 0 }?.boundsInRoot?.center?.let { V(it.x, it.y) } }; r != null }; return r!! }
    /** Il dito che passa da [a] a [b] sullo schermo; con [hold] prima si sta fermi, e alla fine si fa [still]. */
    private fun drag(a: V, b: V, hold: Long = 0, still: () -> Unit = {}) { val t0 = SystemClock.uptimeMillis(); val root = act.window.decorView
        fun send(k: Int, v: V) { val e = MotionEvent.obtain(t0, SystemClock.uptimeMillis(), k, v.x, v.y, 0); e.source = InputDevice.SOURCE_TOUCHSCREEN; ui { root.dispatchTouchEvent(e) }; e.recycle() }
        send(MotionEvent.ACTION_DOWN, a); if (hold > 0) SystemClock.sleep(hold); for (k in 1..12) { send(MotionEvent.ACTION_MOVE, a + (b - a) * (k / 12f)); SystemClock.sleep(16) }; ins.waitForIdleSync(); still(); send(MotionEvent.ACTION_UP, b); ins.waitForIdleSync(); SystemClock.sleep(300) }
    private fun compose() { ui { ed.run(Act.COMPOSE) }; wantShown("Componi le pillole"); ins.waitForIdleSync(); SystemClock.sleep(400) }

    @Test fun piecesAreDraggedAround() { shot("pillole-prima"); compose(); shot("pillole-componi"); val home = now; val up = where(piece(Part.GALLERY))!!; val free = at("Posto libero: ${Spot.BOTTOM_END.label}")
        drag(at("Trasforma"), free) { shot("pillole-trascina") }; assertEquals("nel posto libero nasce una pillola", Spot.BOTTOM_END, where(piece(Part.TRANSFORM)))
        drag(at("Selezione"), at("Trasforma") + V(4f, 0f)); assertEquals(listOf("TRANSFORM", "SELECT"), now[Spot.BOTTOM_END]!!.map { it.key })
        drag(at("Selezione"), at("Trasforma") - V(12f, 0f)); assertEquals("davanti", listOf("SELECT", "TRANSFORM"), now[Spot.BOTTOM_END]!!.map { it.key })
        drag(at("Regolazioni"), at("Componi le pillole")); assertNull("sull'elenco si toglie", where(piece(Part.ADJUST))); drag(at("Azioni"), at("Componi le pillole")); assertEquals("le azioni restano", up, where(piece(Part.ACTIONS)))
        val keep = now; val mid = act.window.decorView.let { V(it.width * .5f, it.height * .5f) }; drag(at("Galleria"), at("Galleria") + V(0f, if (up.top) 260f else -260f)); if (now != keep) fail("lasciato nel vuoto non succede niente, $mid")
        drag(at("Regolazioni"), at("Posto libero: ${Spot.BOTTOM_START.label}"), 700); assertEquals("dall'elenco, tenendo premuto", Spot.BOTTOM_START, where(piece(Part.ADJUST)))
        drag(at("Sposta la pillola: ${Spot.START.label}"), at("Posto libero: ${Spot.END.label}")); assertEquals("la pillola intera", home[Spot.START], now[Spot.END]); assertNull(now[Spot.START]); shot("pillole-composte")
        choose("Fine"); assertNull(ed.composing); shot("pillole-dopo"); val kept = now; assertEquals("resta nelle preferenze", kept, app.settings.decks[0].pills(wide, false)); choose("Trasforma"); until("i comandi spostati funzionano", 8000) { ed.mode == Mode.TRANSFORM || ed.message != null }; ui { ed.leaveMode() }
        compose(); drag(at("Sposta la pillola: ${Spot.END.label}"), at("Posto libero: ${Spot.START.label}")); assertNotEquals(kept, now); pressLast("Annulla"); assertEquals("annullare torna a com'era", kept, now); assertEquals(kept, app.settings.decks[0].pills(wide, false)) }

    @Test fun tappingDoesTheSame() { compose(); choose("Trasforma"); wantShown("Togli dalla pillola"); shot("pillole-menu"); choose("Porta in un'altra pillola"); choose(Spot.BOTTOM_START.label); assertEquals(Spot.BOTTOM_START, where(piece(Part.TRANSFORM)))
        choose("Ripeti"); choose("Sposta prima"); assertEquals(listOf("REDO", "UNDO"), now[Spot.START]!!.map { it.key }.filter { it == "UNDO" || it == "REDO" }); ui { ed.composed(true) } }

    @Test fun layoutsForEachMoment() { compose(); choose("Nuova disposizione"); wantShown("Da dove parte?"); choose("Inchiostro"); assertEquals(2, ed.decks.size); assertEquals("Inchiostro", ed.decks[ed.deckNow].name); assertNull("niente contagocce", where(piece(Part.PICK))); shot("pillole-inchiostro")
        choose("Pennelli"); val b = ed.library.sortedBy { x -> ed.recent.indexOf(x.id).let { if (it < 0) 999 else it } }.first { it.id != ed.brush.id }; shot("pillole-pennelli"); val mine = Piece.own(b.id); ui { ed.setPills(wide, Deck.put(now, mine, Spot.BOTTOM_END)) }; choose("Fine")
        ui { ed.switchTool(Tool.ERASER) }; shot("pillole-usate"); choose(mine.name(ed)!!); until("si prende il pennello preferito", 8000) { ed.tool == Tool.BRUSH && ed.brush.id == b.id }
        ui { ed.run(Act.NEXT_DECK) }; assertEquals(0, ed.deckNow); wantShown("Pillole: Completa"); wantShown("Contagocce"); ui { ed.run(Act.NEXT_DECK) }; assertEquals(1, ed.deckNow); assertNotNull(where(mine))
        compose(); choose("Elimina la disposizione"); assertEquals(1, ed.decks.size); pressLast("Annulla"); assertEquals("annullare la riporta", 2, ed.decks.size); assertEquals(1, ed.deckNow) }

    @Test fun crowdedPillsStillReachEverything() { val many = Piece.acts.take(18).map(Piece::act); ui { ed.setPills(wide, Deck.sane(now + (Spot.BOTTOM to many) + (Spot.START to now[Spot.START]!! + Piece.acts.drop(18).map(Piece::act)))) }; ins.waitForIdleSync(); SystemClock.sleep(1500); shot("pillole-tante"); val w = act.window.decorView.width; val h = act.window.decorView.height
        for (s in listOf(Spot.TOP_START, Spot.TOP, Spot.START)) now[s]?.first()?.let { val p = at(it.name(ed)!!); assertTrue("$s resta sullo schermo", p.x in 0f..w.toFloat() && p.y in 0f..h.toFloat()) }
        compose(); val a = at(many[1].name(ed)!!); drag(a, a - V(0f, 0f) + V(-60f, 0f)); assertEquals("di lato scorre", many, now[Spot.BOTTOM]); drag(at(many[2].name(ed)!!), at("Fine")); assertEquals("in su si prende", 17, now[Spot.BOTTOM]!!.size); ui { ed.composed(true) } }

    @Test fun itStartsFromTheActions() { until("tenendo premuto Azioni", 8000) { inside { l -> l.firstNotNullOfOrNull { n -> n.config.takeIf { SemanticsActions.OnLongClick in it && texts(it).firstOrNull() == "Azioni" } }?.let { it[SemanticsActions.OnLongClick].action!!(); true } ?: false } }; until("si compone", 8000) { ed.composing != null }; choose("Fine"); choose("Azioni"); choose("Preferenze"); choose("Componi le pillole"); assertNotNull(ed.composing); assertNull(ed.panel); ui { ed.composed(true) } }

    @Test fun keysAndCommandsWaitWhileComposing() { compose(); val t = ed.tool; ui { ed.run(Act.CLEAR); ed.run(Act.NEXT_DECK) }; auto.injectInputEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.KEYCODE_E), true); ins.waitForIdleSync(); assertEquals(t, ed.tool); ui { ed.setPills(wide, Deck.put(now, piece(Part.UNDO), Spot.BOTTOM_END)); ed.back(true) }; assertNull(ed.composing); assertEquals("con Indietro resta", Spot.BOTTOM_END, where(piece(Part.UNDO)))
        ui { ed.addDeck(Deck.Kind.SKETCH) }; val t0 = SystemClock.uptimeMillis(); ins.waitForIdleSync(); for (k in listOf(android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.ACTION_UP)) auto.injectInputEvent(android.view.KeyEvent(t0, t0, k, android.view.KeyEvent.KEYCODE_D, 0), true); until("il tasto D passa alla disposizione successiva", 8000) { ed.deckNow == 0 } }

    @Test fun panelsFollowTheirPill() { val p = Deck.put(Deck.put(now, piece(Part.LAYERS), Spot.START), piece(Part.SIZE), Spot.BOTTOM); ui { ed.setPills(wide, Deck.put(Deck.put(p, piece(Part.OPACITY), Spot.BOTTOM), piece(Part.COLOR), Spot.END)) }; ins.waitForIdleSync(); SystemClock.sleep(400); shot("pillole-sdraiate")
        val v = ed.cfg.size; val s = at("Dimensione"); drag(s, s + V(40f, 0f)) { shot("pillole-cursore") }; assertTrue("il cursore sdraiato va a destra", ed.cfg.size > v + .05f); wantShown("Memorizza questa misura")
        choose("Livelli"); wantShown("Nuovo livello"); val l = at("Nuovo livello"); shot("pillole-livelli"); if (wide) assertTrue("dalla parte della sua pillola", l.x < act.window.decorView.width / 2f); ui { ed.panel = null }
        ui { ed.sideTo(true) }; assertEquals(Spot.END, where(piece(Part.LAYERS))); assertEquals(Spot.START, where(piece(Part.COLOR))); ui { ed.sideTo(false) }; assertEquals(Spot.START, where(piece(Part.LAYERS)))
        ui { ed.setPills(wide, null) }; assertEquals(Deck.base(wide, false), now) }
}
