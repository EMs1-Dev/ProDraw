package com.enricomika.prodraw

import android.graphics.Bitmap
import android.graphics.Path
import android.graphics.RectF
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.enricomika.prodraw.brush.Defaults
import com.enricomika.prodraw.brush.MINE
import com.enricomika.prodraw.engine.*
import com.enricomika.prodraw.input.TMode
import com.enricomika.prodraw.input.TouchController
import com.enricomika.prodraw.input.View2D
import com.enricomika.prodraw.io.FingerMode
import com.enricomika.prodraw.io.Palette
import com.enricomika.prodraw.io.Settings
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Passi di Trasforma e di Fluidifica, un livello da solo, colore trascinato e ordine della libreria: da Editor in giù. */
@RunWith(AndroidJUnit4::class)
class OrderTest {
    private val ins = InstrumentationRegistry.getInstrumentation()
    private val app = ins.targetContext.applicationContext as App
    private lateinit var ed: Editor
    private lateinit var tc: TouchController
    private var t0 = 0L

    private fun ui(f: () -> Unit) = ins.runOnMainSync(f)
    private fun idle() { val l = CountDownLatch(1); app.engine.whenIdle { l.countDown() }; assertTrue(l.await(60, TimeUnit.SECONDS)); ins.waitForIdleSync() }
    private class F(val id: Int, var x: Float, var y: Float, val tool: Int = MotionEvent.TOOL_TYPE_FINGER, var p: Float = 1f, val major: Float = 40f)

    private fun send(action: Int, idx: Int, t: Long, vararg f: F, flags: Int = 0) {
        val pp = Array(f.size) { i -> MotionEvent.PointerProperties().apply { id = f[i].id; toolType = f[i].tool } }
        val pc = Array(f.size) { i -> MotionEvent.PointerCoords().apply { x = f[i].x; y = f[i].y; pressure = f[i].p; touchMajor = f[i].major; size = .1f } }
        val e = MotionEvent.obtain(t0, t0 + t, action or (idx shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), f.size, pp, pc, 0, 0, 1f, 1f, 0, 0, 0x1002, flags)
        ui { tc.onTouch(e) }; e.recycle()
    }
    private val D = MotionEvent.ACTION_DOWN; private val M = MotionEvent.ACTION_MOVE; private val U = MotionEvent.ACTION_UP; private val PD = MotionEvent.ACTION_POINTER_DOWN; private val PU = MotionEvent.ACTION_POINTER_UP
    private fun pen(x: Float, y: Float, p: Float = .6f) = F(9, x, y, MotionEvent.TOOL_TYPE_STYLUS, p, 5f)
    private val undoable get() = app.engine.state.value.canUndo
    private val painted get() = app.engine.state.value.doc!!.active.tiles.count { it != null }

    @Before fun setup() { ui {
        ed = Editor(app); ed.prefs = ed.prefs.copy(finger = FingerMode.AUTO, penSeen = false, smooth = 0f, pressure = 1f, curve = null, rotate = true, holdShape = true); tc = TouchController(View(ins.targetContext), ed)
        ed.resized(1000, 1000, 0f, 0f); ed.create(1000, 1000, 300, -1); ed.moveView(View2D()) }; idle(); t0 = SystemClock.uptimeMillis() }
    @After fun clean() { val id = ed.openId ?: return; val l = CountDownLatch(1); ui { ed.save { l.countDown() } }; l.await(20, TimeUnit.SECONDS); app.store.delete(id) }

    private fun penStroke(t: Long, y: Float = 300f) { val p = pen(200f, y); send(D, 0, t, p); for (i in 1..20) { p.x += 20f; send(M, 0, t + i * 8, p) }; send(U, 0, t + 170, p); idle() }

    private val e get() = app.engine
    private val doc get() = e.state.value.doc!!
    private val red = 0xFFFF0000.toInt(); private val blue = 0xFF0000FF.toInt(); private val green = 0xFF00FF00.toInt()
    private fun image(): Bitmap { var b: Bitmap? = null; val l = CountDownLatch(1); e.render(true) { x, _ -> b = x; l.countDown() }; assertTrue(l.await(30, TimeUnit.SECONDS)); return b!! }
    private fun near(want: Int, got: Int, tol: Int = 4, why: String = "") = assertTrue("$why atteso %08X, trovato %08X".format(want, got), listOf(0, 8, 16, 24).all { Math.abs((want ushr it and 255) - (got ushr it and 255)) <= tol })
    private fun until(why: String, f: () -> Boolean) { val t = SystemClock.uptimeMillis(); while (!f()) { assertTrue("scaduto: $why", SystemClock.uptimeMillis() - t < 20_000); SystemClock.sleep(20) } }
    private fun block(l: Float, t: Float, r: Float, b: Float, c: Int) { e.selectPath(Path().apply { addRect(RectF(l, t, r, b), Path.Direction.CW) }, Masks.Op.ADD); e.fillLayer(c); e.selectNone(); idle() }
    private fun transform() { ui { ed.startTransform() }; until("trasforma") { ed.mode == Mode.TRANSFORM }; idle() }
    /** Quanti pixel di [c] ci sono, e dove cominciano e finiscono. */
    private fun span(b: Bitmap, c: Int): List<Int> { var l = 9999; var t = 9999; var r = 0; var d = 0; val p = IntArray(1000 * 1000).also { b.getPixels(it, 0, 1000, 0, 0, 1000, 1000) }; for (i in p.indices) if (p[i] == c) { val x = i % 1000; val y = i / 1000; l = minOf(l, x); r = maxOf(r, x + 1); t = minOf(t, y); d = maxOf(d, y + 1) }; return listOf(l, t, r, d) }

    private fun same(why: String, a: Bitmap, b: Bitmap, tol: Int = 2) { val x = IntArray(1000 * 1000); val y = IntArray(1000 * 1000); a.getPixels(x, 0, 1000, 0, 0, 1000, 1000); b.getPixels(y, 0, 1000, 0, 0, 1000, 1000)
        var worst = 0; var at = 0; for (i in x.indices) for (s in 0..24 step 8) { val d = Math.abs((x[i] ushr s and 255) - (y[i] ushr s and 255)); if (d > worst) { worst = d; at = i } }; assertTrue("$why: scarto $worst in ${at % 1000},${at / 1000}", worst <= tol) }
    private fun drag(x: Float, y: Float, dx: Float, dy: Float = 0f, up: Boolean = true): F { t0 = SystemClock.uptimeMillis(); val p = pen(x, y); send(D, 0, 0, p); for (i in 1..10) { p.x += dx / 10; p.y += dy / 10; send(M, 0, i * 16L, p) }; if (up) send(U, 0, 600, p); idle(); return p }
    private fun touch(x: Float, y: Float) { t0 = SystemClock.uptimeMillis(); val f = pen(x, y); send(D, 0, 0, f); send(U, 0, 60, f); idle() }

    /** Quello che si vedeva dentro Trasforma a ogni passo è quello che si ritrova dopo, anche con maschera, più livelli o una selezione. */
    private fun steps(why: String) { transform(); ui { ed.prefs = ed.prefs.copy(snap = false) }; val seen = ArrayList<Bitmap>(); seen += image()
        ui { ed.boxAngle(30f); ed.boxTyped() }; idle(); seen += image(); drag(420f, 460f, 160f, 60f); seen += image(); ui { ed.boxSize(w = 320f); ed.boxTyped() }; idle(); seen += image(); ui { ed.endTransform(true) }; idle(); val end = image(); same("$why, uscendo", seen.last(), end)
        for (k in 2 downTo 0) { ui { ed.undo() }; idle(); same("$why, indietro $k", seen[k], image()) }; for (k in 1..3) { ui { ed.redo() }; idle(); same("$why, avanti $k", seen[k], image()) }; assertFalse(e.state.value.canRedo) }
    @Test fun transformStepsSurvive() { block(300f, 400f, 500f, 500f, red); steps("un livello") }
    @Test fun transformStepsWithMask() { block(300f, 400f, 500f, 500f, red); e.selectPath(Path().apply { addRect(RectF(340f, 380f, 460f, 520f), Path.Direction.CW) }, Masks.Op.ADD); e.addMask(doc.activeId); e.selectNone(); idle(); e.touch { it.copy(editMask = false) }; idle(); steps("con maschera") }
    @Test fun transformStepsOfSelection() { block(300f, 400f, 500f, 500f, red); e.selectPath(Path().apply { addRect(RectF(350f, 420f, 450f, 520f), Path.Direction.CW) }, Masks.Op.ADD); idle(); steps("una parte"); ui { repeat(3) { ed.undo() } }; idle(); assertNotNull("torna anche la selezione", doc.selection) }
    @Test fun transformStepsOfMany() { block(300f, 400f, 500f, 500f, red); val a = doc.activeId; e.addLayer(); block(350f, 450f, 550f, 600f, blue); val b = doc.activeId; ui { ed.picked = setOf(a, b) }; idle(); steps("due livelli") }

    @Test fun cancelledTransformLeavesNothing() { block(300f, 400f, 500f, 500f, red); val was = doc; transform(); ui { ed.boxAngle(20f); ed.boxTyped(); ed.boxAngle(40f); ed.endTransform(false) }; idle(); assertSame(was, doc)
        // Tornando da dove si era partiti prima di uscire non deve restare niente.
        transform(); ui { ed.boxAngle(20f); ed.boxTyped(); ed.undo(); ed.endTransform(true) }; idle(); assertSame(was, doc) }

    @Test fun tapOutsideMovesOnePixel() { block(300f, 400f, 500f, 500f, red); transform(); val c = ed.box!!.center; fun at(x: Float, y: Float) = ed.box!!.center.let { assertEquals(c.x + x, it.x, .001f); assertEquals(c.y + y, it.y, .001f) }
        touch(800f, 450f); at(1f, 0f); touch(820f, 460f); at(2f, 0f); touch(400f, 100f); at(2f, -1f); touch(100f, 450f); at(1f, -1f); touch(400f, 800f); at(1f, 0f); assertFalse(ed.boxNumbers)
        touch(400f, 430f); at(1f, 0f); ui { ed.boxNumbers = false; ed.undo() }; at(1f, -1f); ui { ed.redo(); ed.endTransform(true) }; idle(); assertEquals(listOf(301, 400, 501, 500), span(image(), red)); ui { ed.undo() }; idle(); assertEquals(listOf(301, 399, 501, 499), span(image(), red)) }

    @Test fun liquifyStepByStep() { if (!e.liquifySupported) return
        block(300f, 300f, 500f, 700f, red); val clean = image(); ui { ed.startFilter(Filter.LIQUIFY) }; until("fluidifica") { ed.mode == Mode.FILTER }; ui { ed.knob(3, 0f) }; idle(); assertFalse("appena entrati niente da annullare", undoable); val seen = arrayListOf(image())
        for (y in listOf(350f, 450f, 550f, 650f)) { drag(480f, y, 120f); seen += image() }; assertTrue(undoable && ed.liquid); ui { ed.reduceLiquid(.7f); ed.reduceLiquid(.5f) }; idle(); seen += image(); drag(480f, 500f, 80f); seen += image(); assertEquals(1f, ed.liqAmount, 0f); ui { ed.resetLiquid() }; idle(); same("azzerato", seen[0], image()); assertFalse(ed.liquid)
        ui { ed.undo() }; idle(); same("azzerare si annulla", seen[6], image(), 3); assertTrue(ed.liquid); ui { ed.undo() }; idle(); assertEquals("il cursore è un passo solo", .5f, ed.liqAmount, 0f)
        for (k in 5 downTo 0) { same("indietro $k", seen[k], image(), 3); ui { ed.undo() }; idle() }; assertFalse(undoable); assertFalse(ed.liquid); assertEquals("si resta in Fluidifica", Mode.FILTER, ed.mode)
        for (k in 1..6) { assertTrue(e.state.value.canRedo); ui { ed.redo() }; idle(); same("avanti $k", seen[k], image(), 3) }
        // Una spinta nuova dopo aver annullato cancella ciò che si poteva ripetere.
        ui { repeat(4) { ed.undo() } }; idle(); same("al secondo", seen[2], image(), 3); drag(480f, 600f, 90f); assertFalse(e.state.value.canRedo); val branch = image(); ui { ed.undo() }; idle(); same("di nuovo al secondo", seen[2], image(), 3); ui { ed.redo() }; idle(); same("il ramo nuovo", branch, image(), 3)
        // Un tratto interrotto non lascia traccia.
        val p = drag(480f, 400f, -90f, up = false); send(MotionEvent.ACTION_CANCEL, 0, 300, p); idle(); same("interrotto", branch, image(), 3); assertFalse(e.state.value.canRedo)
        ui { ed.endFilter(true) }; idle(); same("applicato", branch, image(), 3); ui { ed.undo() }; idle(); same("un passo solo fuori", clean, image()) }

    @Test fun liquifyLongLog() { if (!e.liquifySupported) return
        block(300f, 300f, 500f, 700f, red); ui { ed.startFilter(Filter.LIQUIFY) }; until("fluidifica") { ed.mode == Mode.FILTER }; ui { ed.knob(3, 0f) }; idle(); val seen = ArrayList<Bitmap>()
        repeat(48) { k -> if (k % 12 == 0) seen += image(); drag(400f + k % 5 * 20, 320f + k * 7, if (k % 2 == 0) 40f else -40f) }; ui { repeat(48) { ed.undo() } }; idle(); assertFalse(undoable); same("tutto annullato", seen[0], image())
        for (k in 1..3) { ui { repeat(12) { ed.redo() } }; idle(); same("dopo ${k * 12}", seen[k], image(), 6) }; ui { ed.endFilter(false) }; idle() }

    @Test fun holdingAColourTunesTheFill() { val ink = ed.color; val pr = ed.prefs; try {
        block(0f, 0f, 1000f, 1000f, 0xFFC8C8C8.toInt()); block(300f, 300f, 700f, 700f, 0xFFB4B4B4.toInt()); ui { ed.prefs = ed.prefs.copy(fillTolerance = .02f, holdWait = .2f); ed.panel = Panel.COLOR; ed.colorArea = floatArrayOf(700f, 0f, 1000f, 1000f) }; val was = doc
        ui { ed.tintMove(V(800f, 100f), blue) }; SystemClock.sleep(400); idle(); assertNull("sul pannello non parte", ed.tintHeld); assertFalse(ed.filling)
        ui { ed.tintMove(V(500f, 500f), blue) }; until("parte da solo") { ed.tintHeld != null }; idle(); assertTrue(ed.filling); assertNull(ed.tintDrag); assertEquals("il pannello segue il dito", Panel.COLOR, ed.panel); val few = image(); near(blue, few.getPixel(500, 500)); near(0xFFC8C8C8.toInt(), few.getPixel(100, 100))
        ui { ed.tintMove(V(800f, 500f), blue) }; idle(); assertTrue(ed.prefs.fillTolerance > .3f); near(blue, image().getPixel(100, 100)); ui { ed.tintMove(V(500f, 520f), blue) }; idle(); assertEquals(.02f, ed.prefs.fillTolerance, .001f); near(0xFFC8C8C8.toInt(), image().getPixel(100, 100))
        ui { ed.tintDrop() }; assertNull(ed.tintHeld); assertNull(ed.panel); assertTrue("la barra resta", ed.filling); ui { ed.fillEnd(true) }; idle(); near(blue, image().getPixel(500, 500)); ui { ed.undo() }; idle(); assertEquals("un passo solo", was.layers.map { it.id }, doc.layers.map { it.id }); near(0xFFB4B4B4.toInt(), image().getPixel(500, 500))
        // Su uno schermo stretto il pannello sparisce mentre si trascina: conta solo quanto ci si è allontanati.
        ui { ed.panel = Panel.COLOR; ed.colorArea = floatArrayOf(0f, 0f, 1000f, 1000f); ed.tintSees = true; ed.tintMove(V(500f, 500f), green); ed.tintMove(V(510f, 500f), green); ed.tintDrop() }; idle(); assertFalse("troppo vicino a dove è partito", ed.filling)
        ui { ed.tintMove(V(500f, 500f), green); ed.tintMove(V(150f, 850f), green); ed.tintDrop() }; idle(); assertTrue(ed.filling); ui { ed.fillEnd(false); ed.tintSees = false }; idle()
        // Da chiuso il posto del pannello non conta più.
        ui { ed.tintMove(V(850f, 850f), green); ed.tintDrop() }; idle(); assertTrue(ed.filling); ui { ed.fillEnd(false) }; idle()
        } finally { ui { ed.panel = null; ed.chooseColor(ink); ed.prefs = pr } } }

    @Test fun oneLayerAlone() { block(100f, 100f, 300f, 300f, red); val a = doc.activeId; e.addLayer(); block(200f, 200f, 400f, 400f, blue); val b = doc.activeId; e.addLayer(); block(300f, 300f, 500f, 500f, green); val c = doc.activeId; e.touch { d -> d.copy(layers = d.layers.map { if (it.id == c) it.copy(visible = false) else it }) }; idle()
        val was = doc.eyes; ui { ed.solo(a) }; idle(); assertEquals(mapOf(a to true, b to false, c to false), doc.eyes); near(red, image().getPixel(250, 250)); ui { ed.undo() }; idle(); assertEquals("un passo solo", was, doc.eyes); ui { ed.redo() }; idle()
        ui { ed.solo(a) }; idle(); assertEquals("di nuovo come prima, col verde nascosto", was, doc.eyes); ui { ed.solo(a) }; idle(); ui { ed.solo(b) }; idle(); assertEquals(mapOf(a to false, b to true, c to false), doc.eyes); ui { ed.solo(b) }; idle(); assertEquals("passando da uno all'altro si ricorda l'inizio", was, doc.eyes) }

    @Test fun mainPalette() { val was = ed.palettes; try { ui { ed.updatePalettes(listOf(Palette("A", listOf(red)), Palette("B", listOf(blue)))) }; assertNull(ed.palette); ui { ed.choosePalette(1) }; assertEquals("B", ed.palette!!.name); assertEquals("B", Settings(app).palettes.first { it.main }.name); ui { ed.choosePalette(0) }; assertEquals(listOf(true, false), ed.palettes.map { it.main }); ui { ed.choosePalette(0) }; assertNull(ed.palette) } finally { ui { ed.updatePalettes(was) } } }

    @Test fun libraryOrderAndIcons() { val ids = ed.library.map { it.id }; val st = Settings(app); val cards = st.cards; val order = st.order; val cfg = ed.tools.toMap(); try {
        val set = Defaults.brushes[0].set; val l = ed.brushesOf(set).map { it.id }; ui { ed.moveBrushes(setOf(l[2]), set, l[0]) }; assertEquals(listOf(l[2], l[0], l[1]) + l.drop(3), ed.brushesOf(set).map { it.id }); ui { ed.moveBrushes(setOf(l[2], l[0]), set, null) }; assertEquals(listOf(l[1]) + l.drop(3) + listOf(l[2], l[0]), ed.brushesOf(set).map { it.id }); assertEquals("gli altri non si perdono", ids.toSet(), ed.library.map { it.id }.toSet())
        lateinit var again: Editor; ui { again = Editor(app) }; assertEquals("resta riaprendo l'app", ed.library.map { it.id }, again.library.map { it.id })
        val sets = ed.brushSets; ui { ed.moveSet(sets[3], sets[0]); ed.chooseIcon(sets[1], "luna") }; assertEquals(listOf(sets[3], sets[0], sets[1], sets[2]) + sets.drop(4), ed.brushSets); assertEquals("luna", ed.iconOf(sets[1])); assertEquals("", ed.iconOf(sets[0])); ui { again = Editor(app) }; assertEquals(ed.brushSets, again.brushSets); assertEquals("luna", again.iconOf(sets[1]))
        // Una libreria nuova segue i nomi delle sue raccolte, e le icone vengono dietro a ciò che si copia.
        ui { ed.addShelf("Uno"); ed.addShelf("Due"); ed.addShelf("Tre") }; val n = ed.shelves.takeLast(3); ui { ed.moveShelf(n[2], -1); ed.moveShelf(n[2], -1) }; assertEquals(listOf(n[2], n[0], n[1]), ed.shelves.takeLast(3))
        ui { ed.shelf = n[0]; ed.placeBrushes(Defaults.brushes.filter { it.set == sets[1] }, n[0], null, false) }; assertEquals("luna", ed.iconOf(sets[1])); ui { ed.renameSet(sets[1], "Notte") }; assertEquals("luna", ed.iconOf("Notte")); ui { ed.renameShelf("Uno bis") }; assertEquals("luna", ed.iconOf("Notte")); ui { ed.copyShelf() }; assertEquals("luna", ed.iconOf("Notte"))
        // Quelli di serie non si eliminano né si lasciano dove non possono stare.
        val b = ed.brushesOf("Notte"); ui { ed.shelf = ""; ed.message = null; ed.dropBrushes(b, sets[0]) }; assertTrue(ed.message!!.contains("raccolta di serie")); val k = ed.library.size; ui { ed.removeBrushes(listOf(Defaults.brushes[0]) + b[0]) }; assertEquals(k - 1, ed.library.size); assertTrue(ed.message!!.contains("restano")); ui { ed.twins(listOf(Defaults.brushes[0], Defaults.brushes[1])) }; assertEquals(k + 1, ed.library.size); assertEquals("copie con nomi loro", ed.library.size, ed.library.map { it.id }.toSet().size)
        } finally { tidy(ids, cfg); st.cards = cards; st.order = order } }

    @Test fun libraryInAFile() { val l = Defaults.brushes.take(4).mapIndexed { i, b -> b.copy(set = "S${i / 2}") }; val shelf = com.enricomika.prodraw.io.Import.Shelf("La mia", listOf(com.enricomika.prodraw.io.SetCard("", "S1", "luna"), com.enricomika.prodraw.io.SetCard("", "S0")))
        val p = com.enricomika.prodraw.io.Import.pack(com.enricomika.prodraw.io.Import.export(l, shelf) { null }, "file"); assertEquals("La mia", p.shelf!!.name); assertEquals(listOf("S1" to "luna", "S0" to ""), p.shelf!!.sets.map { it.name to it.icon }); assertEquals(l.map { it.name }, p.brushes.map { it.brush.name }); assertNull("pennelli sciolti", com.enricomika.prodraw.io.Import.pack(com.enricomika.prodraw.io.Import.export(l) { null }, "file").shelf) }

    @Test fun wholeLibraryTravels() { val ids = ed.library.map { it.id }; val st = Settings(app); val cards = st.cards; val order = st.order; val cfg = ed.tools.toMap(); try {
        ui { ed.addShelf("Viaggio"); for (i in listOf(0, 1)) ed.placeBrushes(Defaults.brushes.filter { it.set == Defaults.sets[i] }.take(3), "Viaggio", "Set $i", false); ed.addSet("Vuota"); ed.moveSet("Vuota", ed.brushSets[0]); ed.chooseIcon("Set 1", "onda"); ed.moveBrushes(setOf(ed.brushesOf("Set 0")[2].id), "Set 0", ed.brushesOf("Set 0")[0].id) }
        val sets = ed.brushSets.filter { it != MINE }; val names = sets.associateWith { s -> ed.brushesOf(s).map { it.name } }; var f: java.io.File? = null; ui { ed.exportShelf { x, _ -> f = x } }; until("file") { f != null }; assertEquals("Viaggio.probrush", f!!.name); val keep = java.io.File(app.cacheDir, "Viaggio.probrush").also { f!!.copyTo(it, true) }
        ui { ed.shelf = ""; ed.message = null; ed.importBrushes(listOf(android.net.Uri.fromFile(keep))) {} }; until("importata") { ed.message != null }; assertEquals(ed.message, "Viaggio 2", ed.shelf); assertEquals(sets, ed.brushSets.filter { it != MINE }); assertEquals(names, sets.associateWith { s -> ed.brushesOf(s).map { it.name } }); assertEquals("onda", ed.iconOf("Set 1")); keep.delete()
        } finally { tidy(ids, cfg); st.cards = cards; st.order = order } }

    private fun tidy(ids: List<String>, cfg: Map<Tool, ToolCfg>) = ui { for (s in ed.shelves.filter { it.matches(Regex("(Uno|Due|Tre|Viaggio).*")) }) { ed.shelf = s; ed.dropShelf() }; ed.library.filter { it.id !in ids }.forEach(ed::removeBrush); ed.shred(ed.bin.map { it.brush }); cfg.forEach { (t, c) -> ed.setCfg(t, c) } }
}
