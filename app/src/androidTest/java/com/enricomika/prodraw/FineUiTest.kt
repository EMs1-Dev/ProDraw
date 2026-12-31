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
import com.enricomika.prodraw.brush.Group
import com.enricomika.prodraw.brush.P
import com.enricomika.prodraw.engine.Filter
import com.enricomika.prodraw.engine.Solids
import com.enricomika.prodraw.ui.Peek
import com.enricomika.prodraw.ui.Setup
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Le funzioni della 0.20 usate dai loro pannelli. */
@RunWith(AndroidJUnit4::class)
class FineUiTest {
    private val ins = InstrumentationRegistry.getInstrumentation(); private val auto = ins.uiAutomation; private val app = ins.targetContext.applicationContext as App
    private lateinit var act: MainActivity; private lateinit var ed: Editor; private lateinit var before: com.enricomika.prodraw.io.Prefs
    private fun ui(f: () -> Unit) = ins.runOnMainSync(f)
    private fun until(what: String, ms: Long = 20000, f: () -> Boolean) { val end = SystemClock.uptimeMillis() + ms; while (!f()) { if (SystemClock.uptimeMillis() > end) { shot("lang-ko"); fail(what) }; SystemClock.sleep(60) } }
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

    private val spec get() = ed.textOf(app.engine.state.value.doc)!!
    private fun shows(t: String) = inside { l -> l.any { n -> texts(n.config).any { it.contains(t) } } }
    private fun wantShown(t: String) = until("manca “$t”", 8000) { shows(t) }
    /** Porta in vista il comando [t] e lo sceglie. */
    private fun choose(t: String) { press(t); ins.waitForIdleSync(); SystemClock.sleep(250) }

    @Test fun textPanelTunesLetters() { ui { ed.startText() }; idle(); ui { ed.setText(spec.copy(text = "HAVE", size = 200f)) }; idle(); wantShown("Tutto maiuscolo"); wantShown("Peso delle lettere"); shot("fine-testo-1")
        choose("Nerissimo"); until("peso", 8000) { spec.weight == 900 && spec.bold }; choose("Tutto maiuscolo"); until("maiuscolo", 8000) { spec.caps }; wantShown("Nel testo, metti il cursore")
        fun pick(from: Int, to: Int) = until("si sceglie nel testo", 8000) { inside { l -> l.firstNotNullOfOrNull { n -> n.config.takeIf { SemanticsActions.SetSelection in it && "Testo del livello" in texts(it) } }?.let { it[SemanticsActions.SetSelection].action!!(from, to, false) } ?: false } }
        pick(2, 2); wantShown("Spazio fra “A” e “V”"); pick(1, 3); wantShown("Altezza di “AV” sulla riga"); shot("fine-testo-3"); pick(4, 4); until("in fondo non serve", 8000) { !shows("Altezza di") && !shows("Spazio fra “") }
        ui { ed.setText(spec.kerned(1..1, .3f).raised(2..2, .2f)) }; idle(); wantShown("Togli i ritocchi alle lettere"); ui { act.window.insetsController!!.hide(android.view.WindowInsets.Type.ime()) }; SystemClock.sleep(2500); shot("fine-testo-2"); choose("Togli i ritocchi alle lettere"); until("senza ritocchi", 8000) { spec.kern.isEmpty() && spec.rise.isEmpty() } }

    @Test fun canvasIsMeasuredOnPaper() { val id = ed.openId!!; ui { ed.prefs = ed.prefs.copy(lapse = true); ed.settingsUnit = com.enricomika.prodraw.ui.Measure.PX; ed.close() }; until("si chiude") { ed.openId == null }; SystemClock.sleep(600); app.store.delete(id); press("Nuova tela"); wantShown("Registrazione del time-lapse"); choose("Centimetri"); wantShown("17.34".let { if (shows(it)) it else "17,34" }); SystemClock.sleep(1500); shot("fine-tela")
        assertEquals(com.enricomika.prodraw.ui.Measure.CM, ed.settingsUnit); wantShown("px"); press("Crea"); until("si crea", 60000) { ed.openId != null && app.engine.state.value.doc != null }; idle(); ui { ed.settingsUnit = com.enricomika.prodraw.ui.Measure.PX } }

    @Test fun effectsShowOnlyTheirControls() { ui { app.engine.selectAll(); app.engine.fillLayer(0xFF3366CC.toInt()); app.engine.selectNone() }; idle(); ui { ed.startFilter(Filter.GLITCH) }; idle(); wantShown("Altezza bande"); assertFalse(shows("Frequenza")); choose("Onda"); wantShown("Frequenza"); assertFalse(shows("Altezza bande")); shot("fine-glitch"); choose("Divergenza"); wantShown("Rosso"); assertFalse(shows("Frequenza")); ui { ed.leaveMode(); ed.panel = Panel.ACTIONS }; idle(); choose("Esporta"); shot("fine-esporta") }

    /** Due dita che girano sulla scheda girano la miniatura e non aprono il disegno. */
    @Test fun twoFingersTurnAThumbnail() { val id = ed.openId!!; ui { app.engine.selectAll(); app.engine.fillLayer(0xFF3366CC.toInt()); app.engine.selectNone() }; idle(); ui { ed.close() }; until("si chiude") { ed.openId == null }; SystemClock.sleep(900)
        try { val r = inside { l -> l.first { n -> texts(n.config).any { it.contains("1000 per 1000 pixel") } }.boundsInWindow }; val cx = r.center.x; val cy = r.center.y; val d = minOf(r.width, r.height) * .3f; val t0 = SystemClock.uptimeMillis()
            fun send(a: Int, deg: Float, n: Int = 2) { val g = Math.toRadians(deg.toDouble()); val dx = (Math.cos(g) * d).toFloat(); val dy = (Math.sin(g) * d).toFloat(); val pc = arrayOf(MotionEvent.PointerCoords().apply { x = cx + dx; y = cy + dy; pressure = 1f; size = .1f }, MotionEvent.PointerCoords().apply { x = cx - dx; y = cy - dy; pressure = 1f; size = .1f })
                val e = MotionEvent.obtain(t0, SystemClock.uptimeMillis(), a, n, Array(2) { MotionEvent.PointerProperties().apply { this.id = it; toolType = MotionEvent.TOOL_TYPE_FINGER } }, pc, 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0); ui { act.window.decorView.dispatchTouchEvent(e) }; e.recycle() }
            val second = MotionEvent.ACTION_POINTER_DOWN or (1 shl 8); val gone = MotionEvent.ACTION_POINTER_UP or (1 shl 8); fun turn(to: Int) { send(MotionEvent.ACTION_DOWN, 0f, 1); send(second, 0f); for (i in 1..12) { send(MotionEvent.ACTION_MOVE, to * i / 12f); SystemClock.sleep(16); if (i == 6) shot("fine-gira") }; send(gone, to.toFloat()); send(MotionEvent.ACTION_UP, to.toFloat(), 1); SystemClock.sleep(900) }
            turn(80); until("gira di un quarto", 8000) { app.store.list().first { it.id == id }.turn == 1 }; assertNull("non si apre", ed.openId); turn(20); assertEquals("poco non basta", 1, app.store.list().first { it.id == id }.turn); turn(-85); until("torna dritta", 8000) { app.store.list().first { it.id == id }.turn == 0 }; assertNull(ed.openId) } finally { app.store.delete(id) } }

    @Test fun modelsOfferPaintThrough() { val id = ed.openId!!; ui { ed.close() }; until("si chiude") { ed.openId == null }; app.store.delete(id); ui { ed.createModel(Solids.SPHERE) }; until("il modello si apre", 60000) { ed.openId != null && app.engine.state.value.doc != null }; idle(); assertFalse("una parte sola: non serve", shows("Dipingi attraverso")); ui { ed.paintThrough(true) }; assertTrue(app.engine.through); ui { ed.close() }; until("si chiude") { ed.openId == null } ; val o = app.store.list().maxByOrNull { it.modified }!!.id; ui { ed.open(o) }; until("si riapre", 60000) { ed.openId == o && app.engine.state.value.doc != null }; assertFalse("a ogni apertura è spento", app.engine.through) }
}
