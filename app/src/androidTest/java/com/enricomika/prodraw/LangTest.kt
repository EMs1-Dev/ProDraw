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

/** L'app in inglese: si apre tutto e non deve comparire niente in italiano. E la scelta della lingua, e l'anteprima con la penna nella galleria. */
@RunWith(AndroidJUnit4::class)
class LangTest {
    private val ins = InstrumentationRegistry.getInstrumentation(); private val auto = ins.uiAutomation; private val app = ins.targetContext.applicationContext as App
    private lateinit var act: MainActivity; private lateinit var ed: Editor; private lateinit var before: com.enricomika.prodraw.io.Prefs
    private fun ui(f: () -> Unit) = ins.runOnMainSync(f)
    private fun until(what: String, ms: Long = 20000, f: () -> Boolean) { val end = SystemClock.uptimeMillis() + ms; while (!f()) { if (SystemClock.uptimeMillis() > end) { shot("lang-ko"); fail(what) }; SystemClock.sleep(60) } }
    private fun idle() { val l = CountDownLatch(1); app.engine.whenIdle { l.countDown() }; assertTrue(l.await(60, TimeUnit.SECONDS)); ins.waitForIdleSync() }
    private fun shot(n: String) { val b = auto.takeScreenshot() ?: return; File(ins.targetContext.getExternalFilesDir(null), "$n.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }
    private fun speak(l: String) { Lang.forced = l; ui { Lang.load(app) } }

    @Before fun open() { app.settings.run { fresh = false; lastSeen = BuildConfig.VERSION_CODE }; speak("en")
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

    private val seen = HashSet(app.store.list().map { it.name }); private val bad = LinkedHashSet<String>()
    /** I testi italiani con una traduzione diversa: vederne uno vuol dire che da qualche parte non passa da tr(). */
    private val italian by lazy { Lang.parse(app.assets.open("lang/en.po").bufferedReader().use { it.readText() }).filter { (k, v) -> k != v }.keys.map { it.substringAfter('\u0004') }.toSet() }
    private val english by lazy { Lang.parse(app.assets.open("lang/en.po").bufferedReader().use { it.readText() }).values.toSet() }
    private val words = Regex("(^|[ “(])(il|lo|la|gli|le|di|un|una|con|non|del|della|nel|che|è|sono|questo|questa|da|dal|sul|livello|disegno|pennello|penna|dita)([ ,.;:”)]|$)")
    private fun look(where: String) { val l = inside { n -> n.flatMap { texts(it.config) } }; assertTrue("$where: ${l.size} testi", l.size > 5); for (t in l) if (seen.add(t) && (t in italian && t !in english || words.containsMatchIn(t))) bad += "$where: $t" }
    private fun done(min: Int) { assertTrue("visti solo ${seen.size} testi", seen.size > min); assertTrue(bad.joinToString("\n"), bad.isEmpty()) }

    @Test fun panelsSpeakEnglish() { ui { ed.prefs = ed.prefs.copy(oneFinger = true); app.engine.addLayer() }; idle(); look("tela"); assertTrue("Layer 1 in ${app.engine.state.value.doc!!.layers.map { it.name }}", app.engine.state.value.doc!!.layers.any { it.name == "Layer 1" })
        for (p in listOf(Panel.BRUSHES, Panel.LAYERS, Panel.ADJUST, Panel.CLIPBOARD, Panel.SAVED)) { ui { ed.panel = p }; look(p.name); if (p == Panel.BRUSHES || p == Panel.LAYERS) shot("en-${p.name.lowercase()}") }
        ui { ed.panel = Panel.COLOR }; for (t in listOf("Classic", "Harmony", "Values", "Palettes", "Disc")) { press(t); look(t) }
        ui { ed.panel = Panel.ACTIONS }; for (t in listOf("Add", "Canvas", "Export", "Video", "Preferences", "Accessibility", "Gestures", "Keyboard")) { press(t); look("azioni $t"); if (t == "Preferences" || t == "Export") shot("en-${t.lowercase()}") }; done(250) }
    @Test fun brushStudioSpeaksEnglish() { ui { ed.editing = Defaults.brushes.first { it.id == "carbone-tela" }.copy(grain = "carta").with(P.WET, 1f).with(P.TILT_SIZE, 1f).with(P.PRESS_SIZE, .5f).with(P.MATTER, 1f).with(P.HUE_J, .4f); ed.panel = Panel.STUDIO }
        for (g in Group.entries) { press(g.label); look("editor ${g.name}"); if (g == Group.DYNAMICS) shot("en-studio") }; ui { ed.endStudio(false) }; done(150) }
    @Test fun modesSpeakEnglish() { ui { ed.startSelect() }; look("selezione"); ui { ed.leaveMode(); ed.startCrop() }; look("ritaglio"); ui { ed.leaveMode(); ed.startRecolor() }; look("ricolora"); ui { ed.leaveMode(); app.engine.selectAll(); app.engine.fillLayer(0xFF3366CC.toInt()) }; idle(); ui { app.engine.selectNone() }; idle()
        ui { ed.startTransform(emptyList()) }; until("si trasforma") { ed.box != null }; look("trasforma"); press("Tilted frame"); look("cornice"); shot("en-trasforma"); ui { ed.leaveMode() }; idle()
        for (f in Filter.entries) { ui { ed.startFilter(f) }; idle(); look(f.name); ui { ed.leaveMode() }; idle() }; ui { ed.startText() }; idle(); look("testo"); ui { ed.leaveMode(); ed.panel = null; ed.showReference(true) }; look("riferimento"); ui { ed.showReference(false); ed.run(Act.QUICK) }; look("menu rapido"); ui { ed.quickAt = null }; done(110) }
    @Test fun galleryAndSettingsSpeakEnglish() { val id = ed.openId!!; ui { ed.close() }; until("si chiude") { ed.openId == null }; SystemClock.sleep(600); look("galleria"); shot("en-galleria"); press("New canvas"); look("nuova tela"); shot("en-nuova"); press("Cancel")
        for (s in Setup.entries) { ui { ed.setup = s }; look("impostazioni ${s.name}"); shot("en-setup-${s.name.lowercase()}") }; ui { ed.setup = null; ed.welcome = true }; look("benvenuto"); shot("en-benvenuto"); ui { ed.closeWelcome(); ed.news = true }; SystemClock.sleep(500); look("novità"); shot("en-novita"); ui { ed.closeNews() }; app.store.delete(id); done(200) }
    @Test fun modelsSpeakEnglish() { val id = ed.openId!!; ui { ed.close() }; until("si chiude") { ed.openId == null }; app.store.delete(id); ui { ed.createModel(Solids.SPHERE) }; until("il modello si apre", 60000) { ed.openId != null && app.engine.state.value.doc != null }; idle(); look("modello")
        for (p in listOf(Panel.MATERIAL, Panel.LIGHT, Panel.MOVE)) { ui { ed.panel = p }; look(p.name) }; ui { ed.panel = Panel.ACTIONS }; press("Export"); look("esporta modello"); done(80) }

    /** Cambiando lingua il disegno resta aperto dov'era, e i nomi di serie si traducono senza cambiare davvero. */
    @Test fun languageCanBeChosen() { val id = ed.openId; val was = act; Lang.forced = null
        try { ui { ed.panel = Panel.ACTIONS; Lang.choose(app, "it") }; until("italiano") { Lang.code == "it" && inside { l -> l.any { "Azioni" in texts(it.config) } } }; assertEquals("it", Lang.chosen(app)); SystemClock.sleep(800); assertSame(id, ed.openId); assertFalse("l'attività non si ricrea", was.isDestroyed || was.isFinishing)
            assertEquals("Ultimo disegno", Lang.wrap(app).getString(R.string.widget_label)); press("Preferenze"); press("English"); until("inglese") { Lang.code == "en" && inside { l -> l.any { "Actions" in texts(it.config) } } }; assertEquals("en", Lang.chosen(app)); assertSame(id, ed.openId)
            press("Same as the device"); until("segue il dispositivo") { Lang.chosen(app).isEmpty() }; SystemClock.sleep(500); assertEquals(if (android.content.res.Resources.getSystem().configuration.locales[0].language == "it") "it" else "en", Lang.code) }
        finally { ui { Lang.choose(app, "") }; SystemClock.sleep(500); Lang.forced = "en"; ui { Lang.load(app) } } }

    /** La penna ferma sopra un disegno lo mostra in grande; il dito no, e toccando sparisce. */
    @Test fun penOverADrawingShowsIt() { val id = ed.openId!!; ui { app.engine.selectAll(); app.engine.fillLayer(0xFF3366CC.toInt()); app.engine.selectNone() }; idle(); ui { ed.close() }; until("si chiude") { ed.openId == null }; SystemClock.sleep(900)
        val at = inside { l -> l.first { n -> texts(n.config).any { it.contains("1000 by 1000 pixels") } }.boundsInWindow }.center
        fun pen(a: Int, tool: Int = MotionEvent.TOOL_TYPE_STYLUS) { val t = SystemClock.uptimeMillis(); val e = MotionEvent.obtain(t, t, a, 1, arrayOf(MotionEvent.PointerProperties().apply { this.id = 0; toolType = tool }), arrayOf(MotionEvent.PointerCoords().apply { x = at.x; y = at.y }), 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_STYLUS or InputDevice.SOURCE_TOUCHSCREEN, 0)
            ui { val v = act.window.decorView; if (a == MotionEvent.ACTION_DOWN || a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) v.dispatchTouchEvent(e) else v.dispatchGenericMotionEvent(e) }; e.recycle() }
        try { ui { ed.prefs = ed.prefs.copy(peek = false) }; ins.waitForIdleSync(); SystemClock.sleep(900); ins.waitForIdleSync(); pen(MotionEvent.ACTION_HOVER_ENTER); repeat(8) { pen(MotionEvent.ACTION_HOVER_MOVE); SystemClock.sleep(100) }; assertNull("spenta", Peek.current); pen(MotionEvent.ACTION_HOVER_EXIT)
            ui { ed.prefs = ed.prefs.copy(peek = true) }; ins.waitForIdleSync(); SystemClock.sleep(900); ins.waitForIdleSync(); pen(MotionEvent.ACTION_HOVER_ENTER); pen(MotionEvent.ACTION_HOVER_MOVE); SystemClock.sleep(150); assertNull("non subito", Peek.current); until("compare", 5000) { Peek.current != null }; assertEquals(id, Peek.current!!.list.single().id); SystemClock.sleep(1500); shot("en-anteprima")
            pen(MotionEvent.ACTION_HOVER_EXIT); until("sparisce", 3000) { Peek.current == null } } finally { app.store.delete(id) } }
}
