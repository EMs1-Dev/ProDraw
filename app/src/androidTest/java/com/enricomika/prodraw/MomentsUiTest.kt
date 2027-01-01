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
import com.enricomika.prodraw.brush.Defaults
import com.enricomika.prodraw.engine.Tool
import com.enricomika.prodraw.engine.V
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Il contagocce dei pennelli e le versioni, usati con la penna e dai loro pannelli. */
@RunWith(AndroidJUnit4::class)
class MomentsUiTest {
    private val ins = InstrumentationRegistry.getInstrumentation(); private val auto = ins.uiAutomation; private val app = ins.targetContext.applicationContext as App
    private lateinit var act: MainActivity; private lateinit var ed: Editor; private lateinit var before: com.enricomika.prodraw.io.Prefs
    private fun ui(f: () -> Unit) = ins.runOnMainSync(f)
    private fun until(what: String, ms: Long = 20000, f: () -> Boolean) { val end = SystemClock.uptimeMillis() + ms; while (!f()) { if (SystemClock.uptimeMillis() > end) { shot("momenti-ko"); fail(what) }; SystemClock.sleep(60) } }
    private fun idle() { val l = CountDownLatch(1); app.engine.whenIdle { l.countDown() }; assertTrue(l.await(60, TimeUnit.SECONDS)); ins.waitForIdleSync() }
    private fun shot(n: String) { val b = auto.takeScreenshot() ?: return; File(ins.targetContext.getExternalFilesDir(null), "$n.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }
    private fun speak(l: String) { Lang.forced = l; ui { Lang.load(app) } }

    @Before fun open() { app.settings.run { fresh = false; lastSeen = BuildConfig.VERSION_CODE }; speak("it")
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

    private val red = 0xFFFF0000.toInt(); private val blue = 0xFF0000FF.toInt()
    private val doc get() = app.engine.state.value.doc!!
    /** La penna sullo schermo vero, che passa per i punti [p] della tela; con [hold] alla fine resta ferma e intanto si fa [still]. */
    private fun pen(vararg p: V, hold: Long = 0, still: () -> Unit = {}) { val t0 = SystemClock.uptimeMillis(); val root = act.window.decorView; var last = p[0]
        fun send(a: Int, v: V) { last = v; val s = ed.view.toScreen(v); val e = MotionEvent.obtain(t0, SystemClock.uptimeMillis(), a, 1, arrayOf(MotionEvent.PointerProperties().apply { id = 0; toolType = MotionEvent.TOOL_TYPE_STYLUS }), arrayOf(MotionEvent.PointerCoords().apply { x = s.x; y = s.y; pressure = 1f; touchMajor = 4f }), 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_STYLUS, 0); ui { root.dispatchTouchEvent(e) }; e.recycle() }
        send(MotionEvent.ACTION_DOWN, p[0]); for (i in 1 until p.size) for (k in 1..8) { send(MotionEvent.ACTION_MOVE, p[i - 1] + (p[i] - p[i - 1]) * (k / 8f)); SystemClock.sleep(8) }
        if (hold > 0) { SystemClock.sleep(hold); idle(); still() }; send(MotionEvent.ACTION_UP, last); idle() }
    private fun seen(x: Float, y: Float): Int { ins.waitForIdleSync(); SystemClock.sleep(400); val s = ed.view.toScreen(V(x, y)); val at = IntArray(2); val b = auto.takeScreenshot(); return b.copy(Bitmap.Config.ARGB_8888, false).getPixel((s.x + at[0]).toInt(), (s.y + at[1]).toInt()) }
    private fun near(a: Int, b: Int) = listOf(0, 8, 16).all { kotlin.math.abs((a ushr it and 255) - (b ushr it and 255)) < 40 }

    @Test fun holdingAStrokeTakesItsBrush() { val ink = Defaults.brushes.first { b -> b.id != Defaults.brush.id && !b.on(com.enricomika.prodraw.brush.P.WET) && b.diameter(1f) > 60f }; ui { ed.prefs = ed.prefs.copy(pickInk = false, pickLayer = false); ed.switchTool(Tool.BRUSH); ed.chooseBrush(ink); ed.brushWidth = 60f; ed.chooseColor(red) }; val w = ed.brushWidth; pen(V(200f, 500f), V(800f, 500f)); assertNotNull(doc.active.traces)
        ui { ed.chooseBrush(Defaults.brush); ed.chooseColor(blue) }; choose("Contagocce"); wantShown("Tutta l'immagine"); pressLast("Pennello"); until("si sceglie il pennello", 8000) { ed.prefs.pickInk }; pen(V(500f, 500f)); until("si prende toccando", 8000) { ed.brush.id == ink.id }; assertEquals(red, ed.color); assertEquals(w, ed.brushWidth, .5f); wantShown(" px · "); shot("momenti-preso"); assertFalse(ed.picking)
        ui { ed.chooseBrush(Defaults.brush); ed.chooseColor(blue); ed.message = null }; val u = app.engine.state.value.rev; pen(V(500f, 500f), hold = 1100) { until("la lente trova il pennello", 10000) { ed.loupe?.ink?.brush?.id == ink.id }; SystemClock.sleep(300); shot("momenti-lente") }; until("si prende tenendo premuto", 8000) { ed.brush.id == ink.id }; assertEquals(red, ed.color); assertEquals("tenendo premuto non si disegna", u, app.engine.state.value.rev)
        ui { ed.prefs = ed.prefs.copy(pickInk = false); ed.chooseColor(blue); ed.chooseBrush(Defaults.brush) }; ui { ed.run(Act.PICK_BRUSH) }; assertTrue(ed.picking && ed.pickInk); pen(V(500f, 500f)); until("con il comando", 8000) { ed.brush.id == ink.id }; assertFalse("solo per quella volta", ed.pickInk); ui { ed.chooseBrush(Defaults.brush); ed.chooseColor(blue) }; pen(V(500f, 500f), hold = 1100) { until("la lente del colore", 10000) { ed.loupe != null } }; until("prende solo il colore", 8000) { android.graphics.Color.red(ed.color) > 200 && ed.color != blue }; assertEquals(Defaults.brush.id, ed.brush.id) }

    @Test fun versionsFromTheirPanel() { ui { app.engine.selectAll(); app.engine.fillLayer(red); app.engine.selectNone() }; idle(); ui { ed.run(Act.VERSIONS) }; wantShown("prima del colore"); choose("Salva questa versione"); wantShown("Nome della versione"); choose("Salva"); until("si salva", 15000) { ed.versions.size == 1 }; assertEquals("Versione 1", ed.versions[0].name); wantShown("Versione 1")
        ui { app.engine.selectAll(); app.engine.fillLayer(blue); app.engine.selectNone() }; idle(); ui { ed.panel = Panel.VERSIONS }; choose("Versione 1"); wantShown("Confronta con adesso"); shot("momenti-versioni"); choose("Confronta con adesso"); until("confronto", 20000) { ed.mode == Mode.COMPARE }; until("il pannello si chiude", 5000) { !shows("Apri come disegno a parte") }; ui { ed.fitView(); ed.message = null }; idle(); SystemClock.sleep(600)
        val l = ed.view.toCanvas(ed.split * act.window.decorView.width, 0f).x; shot("momenti-confronto"); assertTrue("a sinistra c'era rosso", near(red, seen(l - 120, 700f))); assertTrue("a destra è blu", near(blue, seen(l + 120, 700f)))
        pen(V(500f, 700f), V(800f, 700f)); assertTrue("il cursore segue la penna", ed.split > .55f); assertTrue(near(red, seen(l + 120, 850f))); assertTrue("confrontando non si disegna", app.engine.state.value.doc!!.active.traces == null)
        until("chi non vede lo muove", 8000) { inside { n -> n.firstOrNull { "Cursore del confronto" in texts(it.config) }?.let { it.config[SemanticsActions.SetProgress].action!!(.2f) } ?: false } }; assertEquals(.2f, ed.split, .001f); assertTrue(near(blue, seen(l - 40, 850f)))
        choose("Chiudi il confronto"); assertEquals(Mode.DRAW, ed.mode); ui { ed.panel = Panel.VERSIONS }; choose("Versione 1"); choose("Torna a questa versione"); until("torna", 20000) { ed.busy == null && ed.versions.size == 2 }; idle(); assertTrue(near(red, seen(500f, 850f)))
        ui { ed.panel = Panel.VERSIONS }; choose("Versione 1"); choose("Elimina"); wantShown("La versione non si potrà recuperare"); shot("momenti-elimina"); pressLast("Elimina"); until("si elimina", 15000) { ed.versions.size == 1 } }
}
