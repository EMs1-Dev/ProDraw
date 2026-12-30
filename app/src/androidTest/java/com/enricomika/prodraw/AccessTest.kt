package com.enricomika.prodraw

import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import android.os.SystemClock
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction
import android.view.ViewGroup
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsConfiguration
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import com.enricomika.prodraw.ui.HintLayer
import com.enricomika.prodraw.ui.Icons
import com.enricomika.prodraw.ui.PillButton
import com.enricomika.prodraw.ui.ProTheme
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.enricomika.prodraw.brush.P
import com.enricomika.prodraw.engine.V
import com.enricomika.prodraw.input.TouchController
import com.enricomika.prodraw.input.View2D
import com.enricomika.prodraw.io.FingerMode
import com.enricomika.prodraw.ui.CalmLayout
import com.enricomika.prodraw.ui.Setup
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** L'interfaccia letta come la legge un servizio di accessibilità: ogni comando ha un nome e si usa senza gesti. */
@RunWith(AndroidJUnit4::class)
class AccessTest {
    private val ins = InstrumentationRegistry.getInstrumentation(); private val auto = ins.uiAutomation; private val app = ins.targetContext.applicationContext as App
    private lateinit var act: MainActivity; private lateinit var ed: Editor; private lateinit var before: com.enricomika.prodraw.io.Prefs
    private fun ui(f: () -> Unit) = ins.runOnMainSync(f)
    private fun until(what: String, ms: Long = 20000, f: () -> Boolean) { val end = SystemClock.uptimeMillis() + ms; while (!f()) { if (SystemClock.uptimeMillis() > end) { shot("access-ko"); fail(what) }; SystemClock.sleep(60) } }
    private fun idle() { val l = CountDownLatch(1); app.engine.whenIdle { l.countDown() }; assertTrue(l.await(60, TimeUnit.SECONDS)); ins.waitForIdleSync() }
    private fun shot(n: String) { val b = auto.takeScreenshot() ?: return; File(ins.targetContext.getExternalFilesDir(null), "$n.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }

    @Before fun open() { app.settings.run { fresh = false; lastSeen = BuildConfig.VERSION_CODE }
        act = ins.startActivitySync(Intent(ins.targetContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity; ed = ViewModelProvider(act)[Editor::class.java]; before = ed.prefs
        ui { ed.create(1000, 1000, 300, -1) }; until("si apre") { ed.openId != null && app.engine.state.value.doc != null }; idle() }
    @After fun shut() { val id = ed.openId; ui { ed.setup = null; ed.panel = null; ed.leaveMode(); ed.prefs = before; ed.close() }; val end = SystemClock.uptimeMillis() + 20000; while (ed.openId != null && SystemClock.uptimeMillis() < end) SystemClock.sleep(100)
        repeat(3) { ins.waitForIdleSync(); SystemClock.sleep(250) }; if (id != null) app.store.delete(id); act.finish(); SystemClock.sleep(300) }

    // ---- albero ----
    /** Senza un servizio vero in ascolto il sistema non sa che l'albero è cambiato, e ne ridarebbe la copia vecchia: reimpostarlo la butta. */
    private fun fresh() { auto.serviceInfo = auto.serviceInfo }
    private fun AccessibilityNodeInfo.kid(i: Int) = if (android.os.Build.VERSION.SDK_INT >= 33) getChild(i, AccessibilityNodeInfo.FLAG_PREFETCH_DESCENDANTS_HYBRID or AccessibilityNodeInfo.FLAG_PREFETCH_UNINTERRUPTIBLE) else getChild(i)
    private fun nodes(): List<AccessibilityNodeInfo> { fresh(); val out = ArrayList<AccessibilityNodeInfo>(); fun go(n: AccessibilityNodeInfo?) { if (n == null) return; out += n; for (i in 0 until n.childCount) go(n.kid(i)) }; for (w in 1..3) { out.clear(); if (w > 1) fresh(); go(auto.rootInActiveWindow); if (out.size > 3) break; SystemClock.sleep(150) }; return out }
    private fun own(n: AccessibilityNodeInfo) = listOfNotNull(n.contentDescription, n.text, n.hintText).joinToString(" ").trim()
    private fun words(n: AccessibilityNodeInfo): String = (own(n) + " " + (0 until n.childCount).mapNotNull { n.getChild(it) }.joinToString(" ") { words(it) }).trim()
    private fun find(name: String) = nodes().firstOrNull { it.contentDescription?.toString() == name || it.text?.toString() == name }
    /** Ciò che sta oltre il bordo di un elenco si raggiunge scorrendolo, come fa la lettura dello schermo. */
    private fun seek(name: String): AccessibilityNodeInfo? { find(name)?.let { return it }; for (way in listOf(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD, AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)) for (n in nodes().filter { it.isScrollable }) for (k in 1..6) { if (!n.performAction(way)) break; ins.waitForIdleSync(); SystemClock.sleep(250); find(name)?.let { return it } }; return null }
    private fun node(name: String): AccessibilityNodeInfo { var n: AccessibilityNodeInfo? = null; until("manca “$name” tra ${nodes().map(::own).filter { it.isNotEmpty() }}", 8000) { n = seek(name); n != null }; return n!! }
    private fun tap(name: String) { var n: AccessibilityNodeInfo? = node(name); while (n != null && !n.isClickable) { if (n.stateDescription?.toString() in listOf("Selected", "Selezionato")) return; n = n.parent }; assertNotNull("“$name” non si tocca", n); assertTrue(name, n!!.performAction(AccessibilityNodeInfo.ACTION_CLICK)); ins.waitForIdleSync(); SystemClock.sleep(250) }
    private fun AccessibilityNodeInfo.does(label: String) { val a = actionList.firstOrNull { it.label?.toString() == label }; assertNotNull("“$label” tra ${actionList.mapNotNull { it.label }}", a); assertTrue(performAction(a!!.id)); ins.waitForIdleSync() }

    // ---- da dentro: più rapido, e vede anche ciò che un elenco tiene fuori dal bordo ----
    private fun hosts(v: View): List<RootForTest> = (if (v is RootForTest) listOf(v) else emptyList()) + ((v as? ViewGroup)?.let { g -> (0 until g.childCount).flatMap { hosts(g.getChildAt(it)) } } ?: emptyList())
    /** Ciò che si è appena cambiato si vede dal fotogramma dopo: letto prima, un comando ha ancora i valori vecchi. */
    private fun redrawn() { ins.waitForIdleSync(); repeat(3) { val l = CountDownLatch(1); ui { android.view.Choreographer.getInstance().postFrameCallback { l.countDown() } }; assertTrue("nessun fotogramma", l.await(20, TimeUnit.SECONDS)) }; ins.waitForIdleSync() }
    private fun <T> inside(f: (List<SemanticsNode>) -> T): T { redrawn(); var r: T? = null; ui { r = f(hosts(act.window.decorView).flatMap { it.semanticsOwner.getAllSemanticsNodes(true) }) }; return r!! }
    private fun name(c: SemanticsConfiguration) = (c.getOrNull(SemanticsProperties.ContentDescription).orEmpty() + c.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } + listOfNotNull(c.getOrNull(SemanticsProperties.EditableText)?.text)).joinToString(" ").trim()
    private fun name(n: SemanticsNode) = name(n.config)
    /** I comandi senza nome, e i cursori che non si regolano, nel pezzo di interfaccia aperto adesso. La descrizione di un nodo si ricalcola a ogni lettura: si legge una volta sola. */
    private fun audit(where: String): List<String> { SystemClock.sleep(450); return inside { l -> assertTrue("$where: ${l.size} nodi", l.size > 8); val all = l.map { it to it.config }
        all.filter { (_, c) -> (SemanticsActions.OnClick in c || SemanticsActions.OnLongClick in c || SemanticsActions.SetProgress in c || SemanticsProperties.ToggleableState in c) && name(c).isEmpty() }.map { (n, _) -> "$where: senza nome in ${n.boundsInRoot} dentro “${generateSequence(n.parent) { p -> p.parent }.map { name(it) }.firstOrNull { t -> t.isNotEmpty() }}”" } +
            all.filter { (_, c) -> SemanticsProperties.ProgressBarRangeInfo in c && SemanticsActions.SetProgress !in c && name(c).isNotEmpty() }.map { (_, c) -> "$where: ${name(c)} non si regola" } } }
    private fun press(t: String) { until("manca “$t”", 8000) { inside { l -> l.firstNotNullOfOrNull { n -> n.config.takeIf { SemanticsActions.OnClick in it && name(it) == t } }?.let { it[SemanticsActions.OnClick].action!!(); true } ?: false } } }

    private fun sweep(f: ((String) -> Unit) -> Unit) { val bad = ArrayList<String>(); f { bad += audit(it) }; assertTrue(bad.joinToString("\n"), bad.isEmpty()) }
    private fun panel(p: Panel?) { ui { ed.panel = p }; ins.waitForIdleSync() }

    @Test fun canvasAndPanelsAreNamed() = sweep { look -> ui { ed.prefs = ed.prefs.copy(oneFinger = true); app.engine.addLayer() }; idle(); ui { app.engine.addMask(app.engine.state.value.doc!!.activeId) }; idle(); look("tela")
        for (p in listOf(Panel.BRUSHES, Panel.LAYERS, Panel.ADJUST, Panel.CLIPBOARD, Panel.SAVED)) { panel(p); look(p.name) } }
    @Test fun coloursAreNamed() = sweep { look -> panel(Panel.COLOR); for (t in listOf("Classico", "Armonia", "Valori", "Tavolozze", "Disco")) { press(t); look("colori $t") }; press("Tavolozze"); ui { ed.prefs = ed.prefs.copy(swatchNames = true) }; look("tavolozze con i nomi") }
    @Test fun curvesTrialColoursAndChosenPalettesAreNamed() { val old = ed.palettes; val red = 0xFFFF0000.toInt(); try { sweep { look -> val b = com.enricomika.prodraw.brush.Defaults.brushes.first { it.id == "china" }.copy(grain = "carta")
        ui { ed.editing = b; ed.panel = Panel.STUDIO }; press("Penna"); press("Curva di “Pressione → dimensione”, quella comune"); look("curva"); assertTrue(P.PRESS_SIZE !in ed.editing!!.curves)
        until("la curva si alza senza trascinare", 5000) { inside { l -> l.firstOrNull { name(it) == "Curva di “Pressione → dimensione”" }?.config?.getOrNull(SemanticsActions.CustomActions)?.firstOrNull { it.label == "Alza a metà" }?.action?.invoke() == true } }; ins.waitForIdleSync(); assertTrue(P.PRESS_SIZE in ed.editing!!.curves); press("Torna alla comune"); assertTrue(ed.editing!!.curves.isEmpty())
        press("Grana"); press("Netto"); assertEquals(2f, ed.editing!![P.GRAIN_FILTER]); press("Colori del foglio di prova"); look("colori di prova"); press("Attuale"); ui { ed.endStudio(false) }
        ui { ed.updatePalettes(listOf("Uno", "Due", "Tre").map { com.enricomika.prodraw.io.Palette(it, listOf(red)) }); ed.panel = Panel.COLOR }; press("Tavolozze"); press("Scegli"); press("Scegli “Uno”"); press("Scegli “Tre”"); look("tavolozze scelte"); press("Elimina"); SystemClock.sleep(400); look("conferma") } } finally { ui { ed.updatePalettes(old); ed.padInk = 0 } } }
    @Test fun tipSearchAndBrushDetailsAreNamed() = sweep { look -> val b = com.enricomika.prodraw.brush.Defaults.brushes.first { it.id == "carbone-tela" }.copy(grain = "carta").with(P.WET, 1f).with(P.TILT_SIZE, 1f)
        fun pick(start: String) = until("manca la figura “$start”", 8000) { inside { l -> l.firstNotNullOfOrNull { n -> n.config.takeIf { SemanticsActions.OnClick in it && name(it).startsWith("$start, usata da") } }?.let { it[SemanticsActions.OnClick].action!!(); true } ?: false } }
        ui { ed.editing = b; ed.panel = Panel.STUDIO }; press("Forma"); look("forma"); press("Cerca una punta"); look("cerca punte"); pick("Spugna"); ins.waitForIdleSync(); assertEquals("spugna", ed.editing!!.shape); press("Cerca una punta"); press("Grana"); press("Cerca una grana"); look("cerca grane"); pick("Tela"); ins.waitForIdleSync(); assertEquals("tela", ed.editing!!.grain); press("Cerca una grana"); look("grana")
        press("Penna"); look("penna"); press("Doppio"); press("Scolora"); ins.waitForIdleSync(); assertEquals(com.enricomika.prodraw.brush.dualOf(com.enricomika.prodraw.engine.Blend.SCREEN), ed.editing!![P.DUAL_MODE]); look("doppio"); press("Sottrai"); press("Proprietà"); look("anteprima"); ui { ed.endStudio(false) } }
    @Test fun nibControlsAreNamedAndMove() = sweep { look -> val b = com.enricomika.prodraw.brush.Defaults.brushes.first { it.id == "carbone-tela" }.copy(dual = com.enricomika.prodraw.brush.Defaults.brushes.first { it.id == "gel" }).with(P.TILT_SIZE, 1f).with(P.TILT_HUE, .5f).with(P.ROUNDNESS, .5f).with(P.ANGLE, 0f)
        fun does(n: String, a: String) { until("manca $a", 6000) { inside { l -> l.firstOrNull { name(it) == n }?.config?.getOrNull(SemanticsActions.CustomActions)?.firstOrNull { it.label == a }?.action?.invoke() == true } }; ins.waitForIdleSync() }
        fun flip(t: String) { until("manca l'interruttore $t", 6000) { inside { l -> l.firstOrNull { SemanticsProperties.ToggleableState in it.config && name(it).startsWith(t) }?.config?.get(SemanticsActions.OnClick)?.action?.invoke() == true } }; ins.waitForIdleSync() }
        ui { ed.editing = b; ed.panel = Panel.STUDIO }; press("Forma"); look("forma"); does("Forma della punta", "Schiaccia"); assertEquals(.4f, ed.editing!![P.ROUNDNESS], .001f); does("Forma della punta", "Gira a sinistra"); assertEquals(-15f, ed.editing!![P.ANGLE], .001f)
        press("Resa"); press("Velo medio"); ins.waitForIdleSync(); assertEquals(.6f, ed.editing!![P.FLOW]); look("resa"); press("Penna"); press("Angolo di “Inclinazione → dimensione”, quello comune"); look("angolo"); ui { ed.editing = ed.editing!!.leanTo(P.TILT_SIZE, 10f) }; press("Torna al comune"); ins.waitForIdleSync(); assertTrue(ed.editing!!.leans.isEmpty())
        press("Variazione colore"); press("Angolo di “Inclinazione → tonalità”, quello comune"); look("angolo del colore"); press("Doppio"); flip("Dimensioni legate"); assertTrue(ed.editing!!.on(P.DUAL_FREE)); look("doppio"); flip("Dimensioni legate"); assertFalse(ed.editing!!.on(P.DUAL_FREE)); ui { ed.endStudio(false) }
        val was = ed.prefs; ui { ed.prefs = was.copy(hover = true); ed.panel = Panel.ACTIONS }; press("Preferenze"); flip("Punta dentro il contorno"); assertTrue(ed.prefs.ringFill); look("preferenze"); ui { ed.prefs = was } }
    @Test fun penLinksEndsAndStartsAreNamed() { val old = ed.cfg; val library = ed.library; try { sweep { look -> val b = com.enricomika.prodraw.brush.Defaults.brushes.first { it.id == "carbone-tela" }.copy(id = "prova-legami", name = "Prova legami", custom = true, size = .4f, opacity = .7f).with(P.JITTER, 1f).with(P.COUNT, 5f).with(P.HUE_J, .4f).with(P.PRESS_SIZE, .5f).with(P.TAPER_IN, .2f).with(P.TAPER_OUT, .5f)
        fun flip(t: String) { until("manca l'interruttore $t", 6000) { inside { l -> l.firstOrNull { SemanticsProperties.ToggleableState in it.config && name(it).startsWith(t) }?.config?.get(SemanticsActions.OnClick)?.action?.invoke() == true } }; ins.waitForIdleSync() }
        fun slide(t: String, v: Float) { until("manca il cursore $t", 6000) { inside { l -> l.firstOrNull { SemanticsActions.SetProgress in it.config && name(it).startsWith(t) }?.config?.get(SemanticsActions.SetProgress)?.action?.invoke(v) == true } }; ins.waitForIdleSync() }
        // Anche la barra degli strumenti ha una gomma e uno sfumino: qui servono quelli dell'editor, che si sceglie tra più voci.
        fun pick(t: String) { until("manca la scelta $t", 6000) { inside { l -> l.lastOrNull { SemanticsActions.OnClick in it.config && name(it) == t }?.config?.get(SemanticsActions.OnClick)?.action?.invoke() == true } }; ins.waitForIdleSync() }
        val drive = com.enricomika.prodraw.brush.Drive.TILT; ui { ed.editing = b; ed.panel = Panel.STUDIO }; press("Tracciato"); press("Da cosa dipende “Dispersione laterale”: sempre"); press("Inclinando"); ins.waitForIdleSync(); assertEquals(drive, ed.editing!!.drive(P.JITTER)); look("dispersione"); slide("Comincia da", 45f); assertEquals(45f, ed.editing!!.lean(P.JITTER), 1f); press("Torna al comune"); ins.waitForIdleSync(); assertTrue(ed.editing!!.leans.isEmpty()); press("Sempre"); ins.waitForIdleSync(); assertTrue(ed.editing!!.drives.isEmpty())
        press("Forma"); press("Da cosa dipende “Timbri per punto”: sempre"); press("Premendo"); look("timbri"); press("Variazione colore"); press("Da cosa dipende “${P.HUE_J.label}”: sempre"); press("A mano leggera"); look("colore a caso"); ins.waitForIdleSync(); assertEquals(2, ed.editing!!.drives.size)
        press("Penna"); press("Curva di “Pressione → dimensione”, quella comune"); slide("Gradualità", .5f); assertEquals(.5f, ed.editing!!.ease(P.PRESS_SIZE), .02f); look("gradualità"); press("Come gli altri"); ins.waitForIdleSync(); assertTrue(ed.editing!!.eases.isEmpty())
        press("Estremità"); flip("Inizio e fine insieme"); assertEquals(.5f, ed.editing!![P.TAPER_IN]); slide("Fine", .3f); assertEquals(.3f, ed.editing!![P.TAPER_IN], .01f); assertEquals(ed.editing!![P.TAPER_IN], ed.editing!![P.TAPER_OUT]); look("estremità")
        press("Proprietà"); pick("Gomma"); slide("Dimensione di partenza", .9f); slide("Opacità di partenza", .5f); look("misure"); assertEquals(.9f, ed.editing!!.start(com.enricomika.prodraw.engine.Tool.ERASER).first, .01f); pick("Sfumino"); press("Usa quelle dei cursori"); ins.waitForIdleSync(); assertEquals(ed.cfg.size, ed.editing!!.start(com.enricomika.prodraw.engine.Tool.SMUDGE).first); press("Come il pennello"); ins.waitForIdleSync(); assertEquals(1, ed.editing!!.starts.size)
        // Preso dalla gomma ci va da solo, preso dal pennello no.
        val done = ed.editing!!; ui { ed.endStudio(false); ed.panel = null; ed.saveBrush(done); ed.chooseBrush(done) }; assertEquals(.4f, ed.cfg.size); assertEquals(.7f, ed.cfg.opacity); val rubber = ed.tools.getValue(com.enricomika.prodraw.engine.Tool.ERASER)
        ui { ed.carryBrush(com.enricomika.prodraw.engine.Tool.ERASER) }; assertEquals(.9f, ed.cfg.size, .01f); assertEquals(.5f, ed.cfg.opacity, .01f); ui { ed.setCfg(com.enricomika.prodraw.engine.Tool.ERASER, rubber); ed.switchTool(com.enricomika.prodraw.engine.Tool.BRUSH) } } }
        finally { ui { ed.setCfg(com.enricomika.prodraw.engine.Tool.BRUSH, old); ed.library.filter { x -> library.none { it.id == x.id } }.forEach(ed::removeBrush) } } }
    @Test fun tipColourAndMaterialDetailsAreNamed() = sweep { look -> ui { ed.editing = com.enricomika.prodraw.brush.Defaults.brushes.first { it.id == "foglia-oro" }.with(P.WET, 1f).with(P.ORIENT, 0f); ed.panel = Panel.STUDIO }
        fun flip(t: String) { until("manca l'interruttore $t", 6000) { inside { l -> l.firstOrNull { SemanticsProperties.ToggleableState in it.config && name(it).startsWith(t) }?.config?.get(SemanticsActions.OnClick)?.action?.invoke() == true } }; ins.waitForIdleSync() }
        fun slide(t: String, v: Float) { until("manca il cursore $t", 6000) { inside { l -> l.firstOrNull { SemanticsActions.SetProgress in it.config && name(it).startsWith(t) }?.config?.get(SemanticsActions.SetProgress)?.action?.invoke(v) == true } }; ins.waitForIdleSync() }
        press("Forma"); slide("Segui il tratto", .5f); assertEquals(.5f, ed.editing!![P.FOLLOW], .01f); slide("Segui il tratto", .02f); assertEquals("vicino al centro si ferma lì", 0f, ed.editing!![P.FOLLOW]); slide("Segui il tratto", -.99f); assertEquals(-1f, ed.editing!![P.FOLLOW]); flip("Girata a caso a ogni tratto"); assertTrue(ed.editing!!.on(P.SPIN_S)); look("forma")
        press("Colore bagnato"); press("Da cosa dipende “Attacco”: sempre"); press("Inclinando"); look("attacco"); ins.waitForIdleSync(); assertEquals(1, ed.editing!!.drives.size); press("Variazione colore"); slide("Solo più scuro", .4f); assertEquals(.4f, ed.editing!![P.DARK_J], .01f); press("Da cosa dipende “${P.DARK_J.label}”: sempre"); look("scuro")
        press("Materiale 3D"); flip("Grane separate per metallo e ruvidità"); assertEquals(ed.editing!!.sheen, ed.editing!!.burr); slide("Scala della grana nella ruvidità", 2f); assertEquals(2f, ed.editing!![P.ROUGH_SCALE], .02f); look("materiale"); flip("Grane separate per metallo e ruvidità"); assertEquals("", ed.editing!!.burr); ui { ed.endStudio(false) } }
    @Test fun actionsAreNamed() = sweep { look -> panel(Panel.ACTIONS); for (t in listOf("Aggiungi", "Tela", "Esporta", "Video", "Preferenze", "Accessibilità", "Gesti", "Tastiera")) { press(t); look("azioni $t") } }
    @Test fun modesAreNamed() = sweep { look -> ui { ed.startSelect() }; look("selezione"); ui { ed.leaveMode(); ed.startText() }; idle(); look("testo"); ui { ed.leaveMode(); ed.panel = null; ed.showReference(true) }; look("riferimento"); ui { ed.showReference(false); ed.run(Act.QUICK) }; look("menu rapido"); ui { ed.quickAt = null } }

    @Test fun galleryAndSetupAreNamed() { val id = ed.openId!!; ui { ed.close() }; until("si chiude") { ed.openId == null }; SystemClock.sleep(600); val bad = ArrayList(audit("galleria"))
        until("il disegno si presenta") { inside { l -> l.any { SemanticsActions.OnClick in it.config && name(it).contains("1000 per 1000 pixel") } } }
        for (s in Setup.entries) { ui { ed.setup = s }; bad += audit("impostazioni ${s.label}") }; ui { ed.setup = null; ed.welcome = true }; bad += audit("benvenuto"); ui { ed.closeWelcome() }; app.store.delete(id); assertTrue(bad.joinToString("\n"), bad.isEmpty()) }

    @Test fun slidersMoveWithoutDragging() { val s = node("Dimensione"); val r = s.rangeInfo; assertNotNull(r); val was = ed.cfg.size
        assertTrue(s.performAction(AccessibilityAction.ACTION_SET_PROGRESS.id, Bundle().apply { putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, if (r.current > .5f) .2f else .8f) })); ins.waitForIdleSync(); assertNotEquals(was, ed.cfg.size)
        ui { ed.panel = Panel.COLOR }; tap("Valori"); node("Rosso").performAction(AccessibilityAction.ACTION_SET_PROGRESS.id, Bundle().apply { putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, 1f) }); ins.waitForIdleSync(); assertEquals(255, ed.tint shr 16 and 255) }

    @Test fun canvasAndColourSpeak() { val c = nodes().first { own(it).startsWith("Tela “") }; assertTrue(own(c), own(c).contains("1000 per 1000 pixel") && own(c).contains("livello attivo")); val z = ed.view.scale; c.does("Ingrandisci"); assertTrue(ed.view.scale > z * 1.3f); c.does("Adatta allo schermo"); c.does("Nuovo livello"); idle(); assertEquals(2, app.engine.state.value.doc!!.layers.size)
        ui { ed.chooseTint(0xFFFF0000.toInt()) }; ins.waitForIdleSync(); until("il colore dice come si chiama", 5000) { nodes().any { own(it) == "Colore" && it.stateDescription?.toString() == "Rosso" } } }

    @Test fun layersMoveWithActions() { ui { app.engine.addLayer(); app.engine.addLayer(); ed.panel = Panel.LAYERS }; idle(); val e = app.engine; val top = e.state.value.doc!!.layers.maxBy { l -> e.state.value.doc!!.layers.indexOf(l) }
        val at = { e.state.value.doc!!.layers.indexOfFirst { it.id == top.id } }; assertEquals(2, at()); fun row() = nodes().first { n -> n.actionList.any { it.label?.toString() == "Sposta giù" } && words(n).contains(top.name) }
        until("la riga", 6000) { runCatching { row() }.isSuccess }; row().does("Sposta giù"); idle(); assertEquals(1, at()); SystemClock.sleep(300); row().does("Sposta giù"); idle(); assertEquals(0, at()); SystemClock.sleep(300); row().does("Sposta su"); idle(); assertEquals(1, at()) }

    @Test fun shiftLeavesAGroup() { val e = app.engine; ui { e.addLayer() }; idle(); val ids = e.state.value.doc!!.layers.map { it.id }; ui { e.groupNodes(ids) }; idle(); assertEquals(1, e.state.value.doc!!.tree.size); val top = e.state.value.doc!!.layers.last().id
        ui { com.enricomika.prodraw.ui.shift(ed, top, -1) }; idle(); assertEquals("dal bordo si esce dal gruppo", 2, e.state.value.doc!!.tree.size) }

    @Test fun coloursAreTold() { ui { ed.prefs = ed.prefs.copy(tellColor = true); ed.message = null; ed.tellTint(0xFFFF0000.toInt()) }; assertTrue("${ed.message}", ed.message!!.contains("Rosso")); ui { ed.prefs = ed.prefs.copy(tellColor = false); ed.message = null; ed.tellTint(0xFF0000FF.toInt()) }; assertNull(ed.message)
        val heard = ArrayList<Cue>(); ui { ed.sound = { heard += it }; ed.prefs = ed.prefs.copy(sounds = true); ed.message = "Copiato"; ed.message = "Sotto non c'è nessun livello" }; assertEquals(listOf(Cue.OK, Cue.NO), heard); ui { ed.message = null } }

    @Test fun oneFingerMovesAndZooms() { var t = SystemClock.uptimeMillis(); val tc = TouchController(View(ins.targetContext), ed); ui { ed.prefs = ed.prefs.copy(oneFinger = true, finger = FingerMode.ALWAYS); ed.moveView(View2D()); ed.navigate(Nav.MOVE) }
        fun finger(vararg p: V) { val t0 = t; p.forEachIndexed { i, v -> val a = if (i == 0) MotionEvent.ACTION_DOWN else MotionEvent.ACTION_MOVE; ui { MotionEvent.obtain(t0, t, a, v.x, v.y, 0).let { tc.onTouch(it); it.recycle() } }; t += 16 }; ui { MotionEvent.obtain(t0, t, MotionEvent.ACTION_UP, p.last().x, p.last().y, 0).let { tc.onTouch(it); it.recycle() } }; t += 900 }
        val from = ed.view; finger(V(300f, 300f), V(350f, 320f), V(400f, 340f), V(450f, 360f)); assertTrue("si sposta ${ed.view}", ed.view.tx > from.tx + 100 && ed.view.scale == from.scale); idle(); assertEquals("il dito non dipinge", 0, app.engine.state.value.doc!!.active.tiles.count { it != null })
        ui { ed.navigate(Nav.ZOOM) }; val m = ed.middle; val z = ed.view.scale; finger(m + V(100f, 0f), m + V(150f, 0f), m + V(200f, 0f), m + V(300f, 0f)); assertTrue("ingrandisce ${ed.view.scale}", ed.view.scale > z * 2f); assertNull(ed.navRay); val k = ed.view.scale; finger(m + V(300f, 0f), m + V(200f, 0f), m + V(150f, 0f)); assertTrue(ed.view.scale < k * .7f)
        ui { ed.navigate(Nav.ZOOM) }; assertEquals("ritoccandolo si smette", Nav.DRAW, ed.nav) }

    @Test fun calmTouchKeepsTheFirstPoint() { val got = ArrayList<String>(); var on = true
        val v = object : View(ins.targetContext) { override fun onTouchEvent(e: MotionEvent): Boolean { got += "${e.actionMasked}:${e.x.toInt()}:${e.pointerCount}"; return true } }; val c = CalmLayout(ins.targetContext) { on }.apply { addView(v); layout(0, 0, 1000, 1000) }; ui { v.layout(0, 0, 1000, 1000) }
        val dp = ins.targetContext.resources.displayMetrics.density; var t = 10000L; var down = t; fun send(a: Int, x: Float) = ui { if (a == MotionEvent.ACTION_DOWN) down = t; MotionEvent.obtain(down, t, a, x, 500f, 0).let { c.dispatchTouchEvent(it); it.recycle() }; t += 16 }
        send(0, 500f); send(2, 500f + 10 * dp); send(1, 500f + 12 * dp); assertEquals("lo scivolamento non conta", listOf("0:500:1", "1:500:1"), got); got.clear()
        send(0, 502f); send(1, 502f); assertTrue("un tocco ripetuto subito si perde $got", got.isEmpty()); t += 600; send(0, 502f); send(1, 502f); assertEquals(2, got.size); got.clear(); t += 600
        send(0, 200f); send(2, 200f + 60 * dp); send(2, 200f + 90 * dp); send(1, 200f + 90 * dp); assertEquals("chi trascina davvero trascina", (200 + 30 * dp).toInt(), got[2].split(":")[1].toInt()); got.clear(); t += 600; on = false; send(0, 500f); send(2, 505f); send(1, 505f); assertEquals(listOf("0:500:1", "2:505:1", "1:505:1"), got) }

    @Test fun keyboardReachesTheButtons() { fun key(k: Int) { ins.sendKeyDownUpSync(k); ins.waitForIdleSync(); SystemClock.sleep(200) }; key(KeyEvent.KEYCODE_F6); key(KeyEvent.KEYCODE_TAB); assertFalse("Tab non nasconde più l'interfaccia", ed.fullscreen); val f = nodes().firstOrNull { it.isFocused && words(it).isNotEmpty() }; assertNotNull("un comando ha il fuoco", f); key(KeyEvent.KEYCODE_F6); key(KeyEvent.KEYCODE_B); assertEquals(com.enricomika.prodraw.engine.Tool.BRUSH, ed.tool) }

    @Test fun holdingAButtonShowsItsNameInLarge() { var clicks = 0; val d = act.resources.displayMetrics.density; val hint = { com.enricomika.prodraw.ui.Hints.current }
        fun show(scale: Float) = ui { act.setContentView(ComposeView(act).apply { setContent { CompositionLocalProvider(LocalDensity provides Density(d, scale)) { ProTheme(false) { Box(Modifier.fillMaxSize()) { Box(Modifier.align(Alignment.Center)) { PillButton(Icons.Layers, "Livelli") { clicks++ } }; HintLayer() } } } } }) }
        fun hold(during: () -> Unit) { val v = act.window.decorView; val t = SystemClock.uptimeMillis(); fun send(a: Int) = ui { val e = MotionEvent.obtain(t, SystemClock.uptimeMillis(), a, v.width / 2f, v.height / 2f, 0).apply { source = android.view.InputDevice.SOURCE_TOUCHSCREEN }; act.dispatchTouchEvent(e); e.recycle() }
            SystemClock.sleep(900); send(MotionEvent.ACTION_DOWN); during(); send(MotionEvent.ACTION_UP); ins.waitForIdleSync() }
        show(1.8f); hold { until("il nome in grande", 4000) { hint()?.big == true }; assertEquals("Livelli", hint()!!.text); SystemClock.sleep(300); shot("access-big") }; assertNull("alzando il dito sparisce", hint()); assertEquals("e il pulsante fa il suo", 1, clicks)
        show(1f); hold { SystemClock.sleep(900); assertNull("con i testi normali non serve", hint()) } }
}
