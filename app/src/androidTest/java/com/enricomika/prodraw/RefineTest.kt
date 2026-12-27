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
import com.enricomika.prodraw.io.Binned
import com.enricomika.prodraw.io.FingerMode
import com.enricomika.prodraw.io.Settings
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Trasforma a numeri e a passi, contagocce e livelli toccati, librerie di pennelli, colori e Fluidifica: da Editor in giù. */
@RunWith(AndroidJUnit4::class)
class RefineTest {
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
    private fun tap(n: Int) { val f = Array(n) { F(it, 400f + it * 80, 900f) }; t0 = SystemClock.uptimeMillis(); send(D, 0, 0, f[0]); for (i in 1 until n) send(PD, i, 10L * i, *f.sliceArray(0..i)); for (i in n - 1 downTo 1) send(PU, i, 60L + n - i, *f.sliceArray(0..i)); send(U, 0, 90, f[0]); idle() }

    @Test fun openingTransformLeavesNoStep() {
        block(300f, 300f, 500f, 500f, red); idle()
        val was = image(); val doc = e.state.value.doc; ui { ed.startTransform() }; until("trasforma") { ed.mode == Mode.TRANSFORM }; ui { ed.endTransform(true) }; idle(); assertSame("niente da annullare", doc, e.state.value.doc); assertTrue(was.sameAs(image()))
        ui { ed.startTransform() }; until("trasforma") { ed.mode == Mode.TRANSFORM }; ui { ed.boxAngle(90f); ed.endTransform(true) }; idle(); assertNotSame(doc, e.state.value.doc) }

    @Test fun numbersAndStepsInTransform() {
        block(300f, 400f, 500f, 500f, red); transform(); val start = ed.box!!; assertEquals(200f, start.width, .1f); assertFalse(ed.boxUndo)
        // Una cifra alla volta: il passo è uno solo, e le proporzioni non si perdono passando per "1".
        ui { for (v in listOf(1f, 10f, 100f)) ed.boxSize(w = v); ed.boxTyped() }; assertEquals(100f, ed.box!!.width, .01f); assertEquals(50f, ed.box!!.height, .01f)
        ui { ed.boxLink = false; ed.boxSize(h = 80f); ed.boxTyped(); ed.boxAngle(90f) }; assertEquals(90f, Math.toDegrees(ed.box!!.angle.toDouble()).toFloat(), .01f)
        ui { ed.undo() }; assertEquals(0f, ed.box!!.angle, 1e-4f); assertEquals(80f, ed.box!!.height, .01f); ui { ed.undo() }; assertEquals(50f, ed.box!!.height, .01f); ui { ed.undo() }; assertEquals(start, ed.box); assertFalse(ed.boxUndo); assertTrue(ed.boxRedo)
        ui { ed.undo() }; assertEquals("si resta in Trasforma", Mode.TRANSFORM, ed.mode); ui { repeat(3) { ed.redo() } }; assertFalse(ed.boxRedo); ui { ed.endTransform(true) }; idle()
        span(image(), red).zip(listOf(360, 400, 440, 500)) { a, b -> assertEquals("alto 100 e largo 80, attorno allo stesso centro", b.toFloat(), a.toFloat(), 1.5f) }; assertTrue(undoable)
        // Uscendo i passi restano: prima quello non girato, poi quello con le proporzioni di partenza, poi l'originale.
        fun spanIs(why: String, vararg want: Int) = span(image(), red).zip(want.toList()) { a, b -> assertEquals(why, b.toFloat(), a.toFloat(), 1.5f) }
        ui { ed.undo() }; idle(); spanIs("non girato", 350, 410, 450, 490); ui { ed.undo() }; idle(); spanIs("largo 100", 350, 425, 450, 475); ui { ed.undo() }; idle(); assertEquals(listOf(300, 400, 500, 500), span(image(), red)); assertTrue("prima c'è il riempimento", undoable)
        ui { repeat(3) { ed.redo() } }; idle(); spanIs("di nuovo in fondo", 360, 400, 440, 500); assertFalse(e.state.value.canRedo) }

    @Test fun fingersUndoTheTransform() {
        block(300f, 400f, 500f, 500f, red); ui { ed.prefs = ed.prefs.copy(snap = false) }; transform(); val start = ed.box!!
        t0 = SystemClock.uptimeMillis(); val p = pen(400f, 450f); send(D, 0, 0, p); for (i in 1..10) { p.x += 10f; send(M, 0, i * 16L, p) }; send(U, 0, 500, p); val moved = ed.box!!; assertEquals(500f, moved.center.x, .5f); assertTrue(ed.boxUndo)
        SystemClock.sleep(1300); tap(2); assertEquals("due dita annullano", start, ed.box); tap(3); assertEquals("tre dita ripetono", moved, ed.box); assertEquals(Mode.TRANSFORM, ed.mode)
        // Il primo dito tocca il contenuto e scivola un po': il gesto a due dita non deve lasciarlo spostato.
        t0 = SystemClock.uptimeMillis(); val a = F(0, 500f, 450f); val b = F(1, 620f, 450f); send(D, 0, 0, a); a.x += 14f; send(M, 0, 16, a); send(PD, 1, 30, a, b); a.x -= 60f; b.x += 60f; send(M, 0, 60, a, b); send(PU, 1, 400, a, b); send(U, 0, 410, a); idle(); assertEquals(moved, ed.box); ui { ed.endTransform(false) }; idle() }

    @Test fun frameTurnsAroundStillContent() {
        block(300f, 400f, 500f, 500f, red); transform(); ui { ed.boxAngle(30f); ed.boxTyped() }; idle(); val was = image(); ui { ed.frameOnly = true; ed.boxAngle(0f); ed.boxTyped() }; idle(); assertEquals(0f, ed.box!!.angle, 1e-4f); val now = image()
        var n = 0; for (x in 0 until 1000 step 3) for (y in 0 until 1000 step 3) { val p = was.getPixel(x, y); val q = now.getPixel(x, y); if (Math.abs((p shr 8 and 255) - (q shr 8 and 255)) > 140) n++ }; assertTrue("$n pixel diversi", n < 12)
        val w = ed.box!!.width; assertEquals(200 * .8660f + 100 * .5f, w, 1.5f); ui { ed.frameOnly = false; ed.boxLink = false; ed.boxSize(w = w * 1.5f) }; ui { ed.endTransform(true) }; idle(); 
        // Le punte sono sfumate: il bordo è dove il colore copre almeno metà del pixel.
        val im = image(); val s = mutableListOf(999, 999, 0, 0); for (x in 0 until 1000) for (y in 0 until 1000) if ((im.getPixel(x, y) shr 8 and 255) < 128) { s[0] = minOf(s[0], x); s[1] = minOf(s[1], y); s[2] = maxOf(s[2], x + 1); s[3] = maxOf(s[3], y + 1) }
        assertEquals("ora si allarga lungo l'orizzontale", w * 1.5f, (s[2] - s[0]).toFloat(), 4f); assertEquals(200 * .5f + 100 * .866f, (s[3] - s[1]).toFloat(), 4f) }

    @Test fun foldedPartGoesInFront() {
        block(200f, 400f, 400f, 600f, red); block(400f, 400f, 600f, 600f, blue); transform(); ui { ed.chooseTMode(TMode.WARP) }
        // La colonna di destra, blu, si ripiega sopra quella rossa.
        fun fold() = ui { ed.edit { b -> val n = b.side; b.copy(warp = b.warp!!.mapIndexed { i, v -> if (i % n == n - 1) V(210f, v.y) else if (i % n == n - 2) V(330f, v.y) else v }) } }
        fold(); idle(); near(blue, image().getPixel(260, 500), 30, "chi viene dopo copre"); val b = ed.box!!; val n = b.side; assertNull(ed.warpNode)
        ui { for (i in 0 until n * n) if (i % n < 2) ed.edit { it.layer(i, 1) } }; idle(); near(red, image().getPixel(260, 500), 30, "il rosso è davanti"); ui { repeat(2 * n) { ed.undo() } }; idle(); near(blue, image().getPixel(260, 500), 30, "annullato")
        t0 = SystemClock.uptimeMillis(); val c = ed.box!!.warp!![0]; val p = pen(c.x + 5, c.y + 5); send(D, 0, 0, p); send(U, 0, 60, p); assertEquals("un tocco sceglie il punto", 0, ed.warpNode); val before = ed.box; ui { ed.nodeDepth(-1) }; assertEquals(-1, ed.box!!.depth!![0]); ui { ed.undo() }; assertEquals(before, ed.box); ui { ed.endTransform(false) }; idle() }

    @Test fun pickerOnTheActiveLayer() { val was = ed.prefs.pickLayer; val ink = ed.color; try {
        block(100f, 100f, 400f, 400f, red); e.addLayer(); block(200f, 200f, 300f, 300f, blue); e.touch { d -> d.copy(activeId = d.layers[0].id) }; idle(); ui { ed.pickFrom(false); ed.picking = true }
        fun at(x: Float, y: Float, second: Boolean = false): Int { ui { ed.picking = true }; t0 = SystemClock.uptimeMillis(); val f = F(0, x, y); val g = F(1, x + 300, y); send(D, 0, 0, f); if (second) { send(PD, 1, 40, f, g); send(PU, 1, 90, f, g) }; idle(); send(U, 0, 300, f); idle(); return ed.color }
        assertEquals(blue, at(250f, 250f)); assertEquals("sotto c'è il rosso", red, at(250f, 250f, true)); assertTrue(ed.prefs.pickLayer); assertTrue("resta così", Settings(app).prefs.pickLayer); assertEquals(red, at(250f, 250f)); assertEquals(blue, at(250f, 250f, true)); assertFalse(ed.picking)
        } finally { ui { ed.pickFrom(was); ed.chooseColor(ink); ed.picking = false } } }

    @Test fun touchFindsTheLayer() {
        block(100f, 100f, 400f, 400f, red); val low = doc.activeId; e.addLayer(); block(200f, 200f, 300f, 300f, blue); val top = doc.activeId; e.addLayer(); block(200f, 200f, 300f, 300f, green); val gone = doc.activeId; e.touch { d -> d.copy(layers = d.layers.map { if (it.id == gone) it.copy(visible = false) else it }) }; idle()
        fun touch(x: Float, y: Float) { ui { ed.message = null; ed.run(Act.FIND_LAYER) }; assertTrue(ed.finding); t0 = SystemClock.uptimeMillis(); val f = F(0, x, y); send(D, 0, 0, f); send(U, 0, 60, f); idle(); idle(); assertFalse(ed.finding) }
        touch(150f, 150f); assertEquals(low, doc.activeId); assertNull(ed.layerChoice); touch(250f, 250f); assertEquals("dal più alto, senza quelli nascosti", listOf(top, low), ed.layerChoice!!.ids); ui { ed.takeLayer(top) }; idle(); assertEquals(top, doc.activeId); assertNull(ed.layerChoice)
        touch(800f, 800f); assertEquals(top, doc.activeId); assertNotNull(ed.message); touch(405f, 250f); assertEquals("vicino al bordo vale lo stesso", low, doc.activeId); assertFalse("scegliere non è un passo da annullare", doc.layers.size != 3) }

    @Test fun lastSelectionComesBack() {
        ui { ed.message = null; ed.reselect() }; idle(); assertNull(doc.selection); assertTrue(ed.message!!.startsWith("Non c'è")); e.selectPath(Path().apply { addRect(RectF(100f, 100f, 300f, 300f), Path.Direction.CW) }, Masks.Op.ADD); idle(); val s = doc.selection!!.raw()
        e.selectNone(); idle(); assertNull(doc.selection); ui { ed.reselect() }; idle(); assertArrayEquals(s, doc.selection!!.raw()); ui { ed.undo() }; idle(); assertNull("si annulla", doc.selection) }

    @Test fun binAndLibraries() { val ids = ed.library.map { it.id }.toSet(); val cfg = ed.tools.toMap(); try {
        val b = ed.newBrush().copy(name = "Prova"); ui { ed.saveBrush(b); ed.chooseBrush(b); ed.removeBrush(b) }; assertTrue(ed.library.none { it.id == b.id }); assertEquals(b.id, ed.bin[0].brush.id); assertEquals("lo strumento torna a un pennello che c'è", Defaults.brush.id, ed.cfg.brush)
        assertEquals("resta anche riaprendo", b, Settings(app).bin[0].brush); ui { ed.restore(listOf(b)) }; assertEquals(b, ed.library.first { it.id == b.id }); assertTrue(ed.bin.none { it.brush.id == b.id })
        // Una libreria con la sua raccolta; i pennelli di serie si copiano, quelli propri si spostano.
        ui { ed.addShelf("Studio"); ed.addShelf("Studio") }; assertEquals("Studio 2", ed.shelf); assertEquals(listOf(MINE), ed.brushSets); ui { ed.renameShelf("Fumetti") }; val set = Defaults.brushes[0].set
        ui { ed.placeBrushes(listOf(b), "Fumetti", "Chine", false); ed.placeBrushes(Defaults.brushes.filter { it.set == set }, "Fumetti", null, false) }; assertEquals("Fumetti", ed.library.first { it.id == b.id }.shelf); assertEquals(setOf(MINE, "Chine", set), ed.brushSets.toSet()); assertEquals(Defaults.brushes.count { it.set == set }, ed.brushesOf(set).size); assertEquals("quelli di serie restano", Defaults.brushes.count { it.set == set }, ed.brushesOf(set, "").size)
        val again = Settings(app); assertEquals(listOf("Studio", "Fumetti"), again.shelves.takeLast(2)); assertEquals("Fumetti", again.brushes.first { it.id == b.id }.shelf)
        ui { ed.renameSet("Chine", "Inchiostri"); ed.copyShelf() }; assertEquals("Fumetti copia", ed.shelf); assertEquals(1, ed.brushesOf("Inchiostri").size); val n = ed.library.count { it.shelf == "Fumetti copia" }; ui { ed.removeSet("Inchiostri") }; assertFalse("Inchiostri" in ed.brushSets); val was = ed.bin.size; ui { ed.dropShelf() }; assertEquals("", ed.shelf); assertEquals(was + n - 1, ed.bin.size)
        val lost = ed.bin[0].brush; ui { ed.restore(listOf(lost)) }; assertEquals("la libreria non c'è più: torna in quella principale", "", ed.library.first { it.id == lost.id }.shelf)
        val f = java.io.File(app.filesDir, "tips").apply { mkdirs() }.resolve("prova.png").apply { writeBytes(ByteArray(3)); setLastModified(System.currentTimeMillis() - 120_000) }; val t = ed.newBrush().copy(id = "conpunta", shape = "file:tips/prova.png"); ui { ed.saveBrush(t); ed.removeBrush(t); ed.shred(listOf(lost)) }; SystemClock.sleep(500); assertTrue("nel cestino la punta resta", f.exists()); ui { ed.shred(listOf(t)) }; until("punta tolta") { !f.exists() }
        assertEquals(1, Binned(b, System.currentTimeMillis() - 29 * 86_400_000L).left()); assertTrue(Binned(b, System.currentTimeMillis() - 31 * 86_400_000L).left() <= 0)
        } finally { ui { for (s in listOf("Studio", "Fumetti", "Fumetti copia")) if (s in ed.shelves) { ed.shelf = s; ed.dropShelf() }; ed.library.filter { it.id !in ids }.forEach(ed::removeBrush); ed.shred(ed.bin.map { it.brush }); cfg.forEach { (t, c) -> ed.setCfg(t, c) } } } }

    @Test fun recentsAndSharedBrush() { val cfg = ed.tools.toMap(); val pins = ed.pinned; val old = ed.recent; try {
        val (a, b) = Defaults.brushes; ui { ed.clearRecent(); pins.forEach(ed::pin); ed.chooseBrush(a); ed.pin(b.id) }; assertEquals(listOf(b.id), ed.lately.map { it.id }); assertEquals(listOf(b.id), Settings(app).pinned); penStroke(0); assertEquals("i fissati prima", listOf(b.id, a.id), ed.lately.map { it.id }); ui { ed.clearRecent() }; assertEquals(listOf(b.id), ed.lately.map { it.id }); ui { ed.forget(b.id) }; assertTrue(ed.lately.isEmpty())
        ui { ed.setCfg(Tool.BRUSH, ToolCfg(a.id, .37f, .5f)); ed.carryBrush(Tool.ERASER) }; assertEquals(Tool.ERASER, ed.tool); assertEquals(ToolCfg(a.id, .37f, 1f), ed.cfg); val force = ed.tools.getValue(Tool.SMUDGE).opacity; ui { ed.carryBrush(Tool.SMUDGE) }; assertEquals(ToolCfg(a.id, .37f, force), ed.cfg); assertEquals(.5f, ed.tools.getValue(Tool.BRUSH).opacity, 0f)
        } finally { ui { cfg.forEach { (t, c) -> ed.setCfg(t, c) }; ed.switchTool(Tool.BRUSH); ed.clearRecent(); pins.forEach { if (it !in ed.pinned) ed.pin(it) } } } }

    @Test fun historyAndDraggedSwatch() { val ink = ed.color; val tol = ed.prefs.fillTolerance; try {
        ui { ed.chooseColor(green) }; penStroke(0); assertTrue(green in ed.history); ui { ed.clearHistory() }; assertTrue(ed.history.isEmpty() && Settings(app).history.isEmpty()); ui { ed.undo() }; idle()
        ui { ed.panel = Panel.COLOR; ed.colorArea = floatArrayOf(600f, 0f, 1000f, 500f); ed.tintDrag = V(700f, 100f) to blue; ed.tintDrop() }; assertNull(ed.tintDrag); assertFalse("sul pannello non riempie", ed.filling); assertEquals(green, ed.color)
        ui { ed.tintDrag = V(300f, 700f) to blue; ed.tintDrop() }; idle(); assertTrue(ed.filling); ui { ed.fillEnd(true) }; idle(); near(blue, image().getPixel(500, 500)); assertEquals(blue, ed.color); assertEquals(listOf(blue), ed.history)
        } finally { ui { ed.chooseColor(ink); ed.prefs = ed.prefs.copy(fillTolerance = tol) } } }

    @Test fun liquifyCanBeReduced() { if (!e.liquifySupported) return
        block(300f, 300f, 500f, 700f, red); ui { ed.startFilter(Filter.LIQUIFY) }; until("fluidifica") { ed.mode == Mode.FILTER }; idle(); val flat = image(); assertFalse(ed.liquid)
        fun edge(): Int { idle(); val b = image(); return (300 until 1000).last { (b.getPixel(it, 500) shr 8 and 255) < 128 } + 1 }
        fun pushRight() { t0 = SystemClock.uptimeMillis(); val p = pen(480f, 500f); send(D, 0, 0, p); for (i in 1..20) { p.x += 6f; send(M, 0, i * 16L, p) }; send(U, 0, 600, p); idle() }
        pushRight(); val full = edge(); assertTrue("$full", full > 530); assertTrue(ed.liquid); ui { ed.reduceLiquid(.5f) }; val half = edge(); assertEquals("a metà", 500 + (full - 500) / 2f, half.toFloat(), (full - 500) * .18f); ui { ed.reduceLiquid(0f) }; assertEquals(500, edge()); ui { ed.reduceLiquid(1f) }; assertEquals(full, edge())
        // Una spinta nuova riparte da ciò che si vede, non dalla deformazione intera.
        ui { ed.reduceLiquid(0f) }; ed.engine.liquify(0, 100f, 100f, 0f, 0f, 50f, 0f); assertEquals(500, edge()); pushRight(); assertEquals(1f, ed.liqAmount, 0f); assertEquals(full.toFloat(), edge().toFloat(), 3f)
        ui { ed.resetLiquid() }; idle(); assertFalse(ed.liquid); 
        // Il renderer software può arrotondare di un'unità sul bordo: conta che non resti traccia della spinta.
        val a = IntArray(flat.width * flat.height); val b = a.copyOf(); flat.getPixels(a, 0, flat.width, 0, 0, flat.width, flat.height); image().getPixels(b, 0, flat.width, 0, 0, flat.width, flat.height)
        val off = a.indices.maxOf { i -> (0..24 step 8).maxOf { s -> kotlin.math.abs((a[i] ushr s and 255) - (b[i] ushr s and 255)) } }; assertTrue("scarto $off, pixel ${a.indices.count { a[it] != b[it] }}, primo ${a.indices.firstOrNull { a[it] != b[it] }?.let { "${it % flat.width},${it / flat.width} ${a[it].toUInt().toString(16)} ${b[it].toUInt().toString(16)}" }}", off <= 1); ui { ed.endFilter(false) }; idle() }
}
