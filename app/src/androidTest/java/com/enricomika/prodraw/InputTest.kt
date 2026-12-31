package com.enricomika.prodraw

import com.enricomika.prodraw.engine.V
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.enricomika.prodraw.input.TouchController
import com.enricomika.prodraw.input.View2D
import com.enricomika.prodraw.io.FingerMode
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Penna, dito, palmo e gesti con MotionEvent costruiti a mano, come li manda il sistema. */
@RunWith(AndroidJUnit4::class)
class InputTest {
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

    @Test fun pressureReachesTheStroke() {
        fun width(pr: Float, y: Float): Int { val p = pen(200f, y, pr); val t = SystemClock.uptimeMillis() - t0; send(D, 0, t, p); for (i in 1..30) { p.x += 15f; send(M, 0, t + i * 8, p) }; send(U, 0, t + 250, p); idle()
            var b: android.graphics.Bitmap? = null; val l = CountDownLatch(1); app.engine.render(true) { x, _ -> b = x; l.countDown() }; l.await(30, TimeUnit.SECONDS); return (0 until 200).count { b!!.getPixel(430, (y - 100 + it).toInt()) != -1 } }
        ui { ed.setCfg(com.enricomika.prodraw.engine.Tool.BRUSH, ToolCfg("china", .9f, 1f)) }; val light = width(.2f, 200f); val strong = width(1f, 600f); assertTrue("leggera $light, forte $strong", light > 0 && strong > light * 2) }

    @Test fun penDrawsThenFingersOnlyGesture() {
        val f = F(0, 100f, 100f); send(D, 0, 0, f); for (i in 1..10) { f.x += 30f; send(M, 0, i * 8L, f) }; send(U, 0, 100, f); idle(); assertTrue("il dito disegna senza penna", undoable); app.engine.undo(); idle()
        penStroke(1000); assertTrue(undoable); app.engine.undo(); idle(); assertFalse(undoable); assertTrue(ed.prefs.penSeen)
        val g = F(0, 100f, 100f); send(D, 0, 3000, g); for (i in 1..10) { g.x += 30f; send(M, 0, 3000 + i * 8L, g) }; send(U, 0, 3100, g); idle(); assertFalse("dopo la penna il dito non disegna", undoable) }

    @Test fun palmBeforePenIsErased() {
        val palm = F(0, 600f, 700f, major = 60f); send(D, 0, 0, palm); palm.x += 40f; send(M, 0, 20, palm); val p = pen(200f, 300f); send(PD, 1, 40, palm, p); for (i in 1..20) { p.x += 15f; palm.x += 2f; send(M, 0, 40 + i * 8L, palm, p) }
        send(PU, 1, 220, palm, p); send(U, 0, 300, palm); idle(); assertTrue(undoable); app.engine.undo(); idle(); assertFalse("un solo tratto: quello della penna", undoable); assertEquals(0, painted) }

    @Test fun palmDuringAndAfterPenIsIgnored() {
        val p = pen(200f, 300f); send(D, 0, 0, p); for (i in 1..10) { p.x += 20f; send(M, 0, i * 8L, p) }; val a = F(1, 700f, 800f); val b = F(2, 760f, 830f); val v = ed.view
        send(PD, 1, 90, p, a); send(PD, 2, 95, p, a, b); for (i in 1..10) { p.x += 20f; a.y += 6f; send(M, 0, 95 + i * 8L, p, a, b) }; send(PU, 2, 190, p, a, b); send(PU, 1, 195, p, a); send(U, 0, 200, p); idle(); assertTrue(undoable); assertEquals("la vista non si muove", v, ed.view)
        // Due contatti del palmo subito dopo la penna non devono valere "annulla".
        send(D, 0, 300, a); send(PD, 1, 305, a, b); send(PU, 1, 340, a, b); send(U, 0, 345, a); idle(); assertTrue(undoable); assertTrue(painted > 0) }

    @Test fun systemCancelRemovesStroke() {
        val p = pen(200f, 300f); send(D, 0, 0, p); for (i in 1..10) { p.x += 20f; send(M, 0, i * 8L, p) }; send(MotionEvent.ACTION_CANCEL, 0, 90, p); idle(); assertFalse(undoable); assertEquals(0, painted)
        val q = pen(200f, 300f); send(D, 0, 200, q); for (i in 1..10) { q.x += 20f; send(M, 0, 200 + i * 8L, q) }; send(U, 0, 300, q, flags = 0x20); idle(); assertFalse("FLAG_CANCELED", undoable) }

    @Test fun tapsUndoRedoAndPinchZooms() {
        penStroke(0); val n = painted; val a = F(0, 300f, 300f); val b = F(1, 500f, 300f); val c = F(2, 700f, 300f)
        send(D, 0, 1000, a); send(PD, 1, 1010, a, b); send(PU, 1, 1080, a, b); send(U, 0, 1090, a); idle(); assertEquals("due dita annullano", 0, painted)
        send(D, 0, 2000, a); send(PD, 1, 2010, a, b); send(PD, 2, 2020, a, b, c); send(PU, 2, 2080, a, b, c); send(PU, 1, 2085, a, b); send(U, 0, 2090, a); idle(); assertEquals("tre dita ripetono", n, painted)
        val s = ed.view.scale; send(D, 0, 3000, a); send(PD, 1, 3010, a, b); for (i in 1..20) { b.x += 10f; a.x -= 5f; send(M, 0, 3010 + i * 16L, a, b) }; send(PU, 1, 3400, a, b); send(U, 0, 3410, a); idle(); assertTrue("zoom ${ed.view.scale}", ed.view.scale > s * 1.5f); assertEquals(n, painted) }

    @Test fun holdMakesCleanShape() {
        val p = pen(200f, 300f); send(D, 0, 0, p); for (i in 1..30) { p.x += 15f; p.y += if (i % 2 == 0) 3f else -3f; send(M, 0, i * 8L, p) }; Thread.sleep(900); ins.waitForIdleSync(); assertEquals("Linea", ed.shapeLabel); send(U, 0, 1300, p); idle(); assertTrue(undoable); assertNull(ed.shapeLabel) }

    private fun fingerTap(t: Long, x: Float = 600f, y: Float = 600f) { val f = F(0, x, y); send(D, 0, t, f); send(U, 0, t + 60, f); idle() }

    @Test fun tapOutsideClosesPanelsWithoutDrawing() {
        ui { ed.prefs = ed.prefs.copy(tapOutside = true); ed.panel = Panel.LAYERS }; fingerTap(0); assertNull(ed.panel); assertFalse("non disegna", undoable)
        ui { ed.panel = Panel.LAYERS }; penStroke(1000); assertNull(ed.panel); assertTrue("la penna disegna", undoable); app.engine.undo(); idle(); assertTrue(ed.prefs.penSeen)
        ui { ed.panel = Panel.COLOR }; fingerTap(3000); assertNull("anche quando il dito serve solo ai gesti", ed.panel); assertFalse(undoable)
        ui { ed.panel = Panel.COLOR }; val palm = F(0, 600f, 700f, major = 60f); send(D, 0, 5000, palm); send(U, 0, 6200, palm); assertEquals("una mano appoggiata a lungo non chiude", Panel.COLOR, ed.panel)
        ui { ed.prefs = ed.prefs.copy(tapOutside = false) }; fingerTap(8000); assertEquals(Panel.COLOR, ed.panel); ui { ed.prefs = ed.prefs.copy(tapOutside = true) }
        // Due dita con un pannello aperto restano un gesto.
        val v = ed.view; val a = F(0, 300f, 600f); val b = F(1, 500f, 600f); send(D, 0, 10000, a); send(PD, 1, 10020, a, b); for (i in 1..12) { b.x += 15f; send(M, 0, 10020 + i * 16L, a, b) }; send(PU, 1, 10400, a, b); send(U, 0, 10420, a); assertTrue(ed.view.scale > v.scale) }

    @Test fun cloneDiscFollowsAndLocks() {
        ui { ed.setCfg(com.enricomika.prodraw.engine.Tool.BRUSH, ToolCfg("china", .9f, 1f)); ed.chooseColor(0xFFFF0000.toInt()) }; penStroke(0); ui { ed.startFilter(com.enricomika.prodraw.engine.Filter.CLONE) }; idle(); assertTrue(ed.cloning)
        val p = pen(500f, 500f); send(D, 0, 1000, p); for (i in 1..10) { p.x -= 20f; p.y -= 20f; send(M, 0, 1000 + i * 8L, p) }; send(U, 0, 1200, p); idle(); assertEquals(300f, ed.cloneAt.x, .5f); assertEquals(300f, ed.cloneAt.y, .5f); val before = painted
        val q = pen(300f, 700f); send(D, 0, 2000, q); for (i in 1..20) { q.x += 10f; send(M, 0, 2000 + i * 8L, q) }; assertEquals("il disco segue il tratto", 500f, ed.cloneAt.x, 1f); send(U, 0, 2200, q); idle(); assertTrue(painted > before)
        val s = ed.cloneAt; val t = pen(s.x, s.y); send(D, 0, 3000, t); send(U, 0, 3050, t); assertTrue(ed.cloneLock); val r = pen(300f, 850f); send(D, 0, 4000, r); for (i in 1..10) { r.x += 10f; send(M, 0, 4000 + i * 8L, r) }; send(U, 0, 4100, r); idle(); assertEquals("bloccato: torna al punto di partenza", s, ed.cloneAt)
        ui { ed.undo() }; idle(); ui { ed.undo() }; idle(); assertEquals(before, painted); ui { ed.endFilter(true) }; assertEquals(Mode.DRAW, ed.mode) }

    @Test fun brushesAndPalettesFromFiles() {
        val dir = java.io.File(app.cacheDir, "prova").apply { mkdirs() }; val old = ed.library.map { it.id }.toSet(); val pal = ed.palettes
        fun file(n: String, b: ByteArray) = android.net.Uri.fromFile(java.io.File(dir, n).apply { writeBytes(b) })
        fun until(f: () -> Boolean) { val end = SystemClock.uptimeMillis() + 20000; while (!f() && SystemClock.uptimeMillis() < end) SystemClock.sleep(50); assertTrue("messaggio: ${ed.message}", f()) }
        try {
            // Un .abr vecchio stile: una punta 40x40 piena a sinistra e vuota a destra.
            val abr = java.io.ByteArrayOutputStream().also { o -> java.io.DataOutputStream(o).run { writeShort(1); writeShort(1); writeShort(2); writeInt(14 + 9 + 1600); writeInt(0); writeShort(20); writeByte(1); repeat(4) { writeShort(0) }; writeInt(0); writeInt(0); writeInt(40); writeInt(40); writeShort(8); writeByte(0); for (i in 0 until 1600) writeByte(if (i % 40 < 20) 255 else 0) } }.toByteArray()
            ui { ed.importBrushes(listOf(file("mezza.abr", abr))) {} }; until { ed.library.size > old.size }; val b = ed.library.first { it.id !in old }; assertEquals("Personali", b.set)
            ui { ed.chooseBrush(b); ed.chooseColor(0xFFFF0000.toInt()) }; penStroke(0); assertTrue("il pennello importato dipinge", painted > 0)
            var out: java.io.File? = null; ui { ed.exportBrushes(listOf(b), "Prova", { f, _ -> out = f }) }; until { out != null }; val n = ed.library.size; ui { ed.importBrushes(listOf(android.net.Uri.fromFile(java.io.File(dir, "x.probrush").also { out!!.copyTo(it, true) }))) {} }; until { ed.library.size == n + 1 }
            ui { ed.importPalettes(listOf(file("p.gpl", "GIMP Palette\nName: Test\n255 0 0 a\n0 0 255 b\n".toByteArray()))) }; until { ed.palettes.size == pal.size + 1 }; assertEquals(listOf(0xFFFF0000.toInt(), 0xFF0000FF.toInt()), ed.palettes[0].colors)
            ui { ed.importPalettes(listOf(file("rotto.xyz", ByteArray(50) { 7 }))) }; until { ed.message?.contains("rotto.xyz") == true }; assertEquals(pal.size + 1, ed.palettes.size)
            ui { ed.message = null; ed.importBrushes(listOf(file("rotto.abr", ByteArray(50) { 7 }))) {} }; until { ed.message?.contains("rotto.abr") == true }
            // Su una tela P3 i colori delle tavolozze restano quelli.
            ui { app.engine.changeSpace(com.enricomika.prodraw.engine.Space.P3) }; until { ed.space.p3 }; val r = 0xFF20A040.toInt(); val back = ed.toShared(ed.fromShared(r)); for (k in listOf(0, 8, 16)) assertTrue("%08X".format(back), Math.abs((back shr k and 255) - (r shr k and 255)) <= 3)
        } finally { ui { ed.library.filter { it.id !in old }.let { l -> l.forEach(ed::removeBrush); ed.shred(l) }; ed.updatePalettes(pal) }; dir.deleteRecursively() } }

    // ---- funzioni aggiunte ----

    private fun until(f: () -> Boolean) { val end = SystemClock.uptimeMillis() + 20000; while (!f() && SystemClock.uptimeMillis() < end) { SystemClock.sleep(40); ins.waitForIdleSync() }; assertTrue("messaggio: ${ed.message}", f()) }
    private val doc get() = app.engine.state.value.doc!!
    private fun key(code: Int, meta: Int = 0): Boolean { var r = false; ui { r = Key.press(ed, android.view.KeyEvent(0, 0, android.view.KeyEvent.ACTION_DOWN, code, 0, meta)) }; idle(); return r }
    private val brush = com.enricomika.prodraw.engine.Tool.BRUSH; private val eraser = com.enricomika.prodraw.engine.Tool.ERASER
    private fun holdLine(t: Long): F { val p = pen(200f, 300f); send(D, 0, t, p); for (i in 1..30) { p.x += 15f; send(M, 0, t + i * 8, p) }; Thread.sleep(900); ins.waitForIdleSync(); send(U, 0, t + 1300, p); idle(); return p }
    private fun color(x: Int, y: Int): Int { var b: android.graphics.Bitmap? = null; val l = CountDownLatch(1); app.engine.render(true) { i, _ -> b = i; l.countDown() }; assertTrue(l.await(30, TimeUnit.SECONDS)); return b!!.getPixel(x, y) }

    @Test fun gesturesFollowTheChoices() {
        try {
            penStroke(0); val a = F(0, 300f, 300f); val b = F(1, 500f, 300f); val c = F(2, 700f, 300f); ui { ed.assign(Gesture.TAP2, Act.MIRROR); ed.assign(Gesture.TAP1, Act.ERASER) }; val n = painted
            send(D, 0, 1000, a); send(PD, 1, 1010, a, b); send(PU, 1, 1080, a, b); send(U, 0, 1090, a); idle(); assertEquals("non annulla più", n, painted); assertEquals("due passi: tratto e specchio", true, undoable); assertEquals(brush, ed.tool)
            fingerTap(3000); assertEquals("con la penna in uso il dito fa la sua azione", eraser, ed.tool); ui { ed.pickTool(brush) }
            // Tre dita verso l'alto: menu rapido sotto la mano.
            send(D, 0, 5000, a); send(PD, 1, 5010, a, b); send(PD, 2, 5020, a, b, c); for (i in 1..12) { for (f in listOf(a, b, c)) f.y -= 25f; send(M, 0, 5020 + i * 16L, a, b, c) }; assertNotNull(ed.quickAt); send(PU, 2, 5300, a, b, c); send(PU, 1, 5310, a, b); send(U, 0, 5320, a); idle()
            val layers = doc.layers.size; ui { ed.quickAt = null; ed.assignQuick(0, Act.NEW_LAYER); ed.run(ed.quick[0]) }; idle(); assertEquals(layers + 1, doc.layers.size); assertEquals(Act.MIRROR, com.enricomika.prodraw.io.Settings(app).gestures[Gesture.TAP2])
        } finally { ui { ed.resetGestures(); Act.quickDefaults.forEachIndexed { i, x -> ed.assignQuick(i, x) } } } }

    @Test fun shapeNodesCanBeDragged() {
        ui { ed.setCfg(brush, ToolCfg("china", .4f, 1f)); ed.chooseColor(0xFFFF0000.toInt()) }; holdLine(0); assertEquals("Linea", ed.drawn?.shape?.label); ui { ed.startShape() }; idle(); assertEquals(Mode.SHAPE, ed.mode); val nodes = ed.shape!!.nodes(); assertEquals(2, nodes.size)
        val p = pen(nodes[1].x, nodes[1].y); send(D, 0, 3000, p); for (i in 1..20) { p.y += 20f; send(M, 0, 3000 + i * 8L, p) }; send(U, 0, 3300, p); idle(); assertEquals(Mode.SHAPE, ed.mode); assertEquals(nodes[1].y + 400f, ed.shape!!.nodes()[1].y, 3f)
        ui { ed.reshape(ed.shape!!.variants().first { it.first == "Aggiungi un nodo" }.second) }; assertEquals(3, ed.shape!!.nodes().size); val mid = ed.shape!!.nodes()[1]; ui { ed.endShape(true) }; idle(); assertEquals(Mode.DRAW, ed.mode); assertNotEquals(-1, color(mid.x.toInt(), mid.y.toInt())); assertEquals(-1, color(500, 300))
        // Riaprendo e rinunciando torna com'era; un solo annulla toglie tutto.
        ui { ed.startShape() }; idle(); ui { ed.reshape(ed.shape!!.move(com.enricomika.prodraw.engine.V(0f, 200f))); ed.endShape(false) }; idle(); assertNotEquals(-1, color(mid.x.toInt(), mid.y.toInt())); ui { ed.undo() }; idle(); assertFalse(undoable); assertNull(ed.drawn) }

    @Test fun keyboardShortcuts() {
        val ctrl = android.view.KeyEvent.META_CTRL_ON or android.view.KeyEvent.META_CTRL_LEFT_ON; val shift = android.view.KeyEvent.META_SHIFT_ON or android.view.KeyEvent.META_SHIFT_LEFT_ON; val K = android.view.KeyEvent::class.java; fun k(n: String) = K.getField("KEYCODE_$n").getInt(null)
        penStroke(0); val n = painted; assertTrue(key(k("Z"), ctrl)); assertEquals(0, painted); assertTrue(key(k("Z"), ctrl or shift)); assertEquals(n, painted); assertTrue(key(k("E"))); assertEquals(eraser, ed.tool); key(k("E")); assertNull("il tasto non apre il pannello", ed.panel); key(k("B")); val s = ed.cfg.size; key(k("LEFT_BRACKET")); assertTrue(ed.cfg.size < s)
        key(k("N"), ctrl or shift); assertEquals(2, doc.layers.size); key(k("J"), ctrl); assertEquals(3, doc.layers.size); key(k("A"), ctrl); assertNotNull(doc.selection); key(k("D"), ctrl); assertNull(doc.selection); key(k("L")); assertEquals(Panel.LAYERS, ed.panel); key(k("ESCAPE")); assertNull(ed.panel); assertFalse("un tasto qualunque non è una scorciatoia", key(k("K")))
        ui { app.engine.edit { it.copy(activeId = it.layers[0].id) } }; idle(); key(k("V")); assertEquals(Mode.TRANSFORM, ed.mode); val c = ed.box!!.center; key(k("DPAD_RIGHT"), shift); assertEquals(c.x + 10, ed.box!!.center.x, .01f); key(k("ENTER")); assertEquals(Mode.DRAW, ed.mode); val z = ed.view.scale; key(k("EQUALS")); assertTrue(ed.view.scale > z); key(k("Q")); assertNotNull(ed.quickAt); key(k("ESCAPE")); assertNull(ed.quickAt)
        // Con la barra spaziatrice la penna sposta la tela.
        ui { ed.panning = true }; val v = ed.view; val was = app.engine.state.value.rev; val p = pen(300f, 300f); send(D, 0, 5000, p); p.x += 100f; send(M, 0, 5010, p); send(U, 0, 5020, p); idle(); ui { ed.panning = false }; assertEquals(100f, ed.view.toScreen(com.enricomika.prodraw.engine.V(0f, 0f)).x - v.toScreen(com.enricomika.prodraw.engine.V(0f, 0f)).x, .5f); assertEquals(was, app.engine.state.value.rev) }

    @Test fun textFromTheEditor() {
        ui { ed.startText() }; idle(); until { ed.panel == Panel.TEXT && ed.textId != null }; val id = ed.textId!!; ui { ed.setText(ed.textOf(doc)!!.copy(text = "Prova\nlunga lunga")) }; idle(); fun left(): Int { val t = ed.textOf(doc)!!; return (com.enricomika.prodraw.engine.TextArt.bounds(t, app.engine.fonts.face(t.font)).left + t.m[4]).toInt() }
        val l = left(); ui { ed.setText(ed.textOf(doc)!!.let { t -> ed.relaid(t, t.copy(align = 0)) }) }; idle(); assertEquals("allineare non sposta", l.toFloat(), left().toFloat(), 1f); ui { ed.panel = null; ed.textDone() }; idle(); assertNotNull(doc.layers.first { it.id == id }.text)
        ui { ed.startTransform() }; idle(); until { ed.mode == Mode.TRANSFORM }; ui { ed.edit { it.rotate(.5f) }; ed.endTransform(true) }; idle(); assertNotNull("trasformato resta testo", doc.layers.first { it.id == id }.text); ui { ed.editText(id) }; assertEquals(Panel.TEXT, ed.panel); ui { ed.setText(ed.textOf(doc)!!.copy(text = " ")); ed.panel = null; ed.textDone() }; idle(); assertTrue("vuoto sparisce", doc.layers.none { it.id == id }) }

    @Test fun effectsArePaintedByThePen() {
        ui { app.engine.fillLayer(0xFF808080.toInt()); ed.setCfg(brush, ToolCfg("china", .9f, 1f)); ed.startFilter(com.enricomika.prodraw.engine.Filter.HSB) }; idle(); until { ed.mode == Mode.FILTER }; ui { ed.chooseFxPaint(true); ed.knob(2, -1f) }; idle(); assertTrue(ed.painting); penStroke(0); assertTrue("dipinto", color(400, 300) and 255 < 20); assertEquals(128, color(400, 700) and 255)
        ui { ed.pickTool(eraser); ed.setCfg(eraser, ToolCfg("china", 1f, 1f)) }; assertEquals(Mode.FILTER, ed.mode); penStroke(2000); assertEquals("la gomma lo toglie", 128f, (color(400, 300) and 255).toFloat(), 3f); ui { ed.undo() }; idle(); assertTrue(color(400, 300) and 255 < 20); ui { ed.pickTool(brush); ed.endFilter(true) }; idle(); assertEquals(Mode.DRAW, ed.mode); assertTrue(color(400, 300) and 255 < 20); ui { ed.undo() }; idle(); assertEquals(128, color(400, 300) and 255) }

    @Test fun recentsSearchLocksAndStats() {
        ui { ed.setCfg(brush, ToolCfg("china", .5f, 1f)) }; val s = ed.stats.strokes; penStroke(0); assertEquals("china", ed.recent.first()); assertEquals(s + 1, ed.stats.strokes); ui { ed.setCfg(brush, ToolCfg("olio", .5f, 1f)) }; penStroke(1000); assertEquals(listOf("olio", "china"), ed.recent.take(2)); ui { ed.run(Act.LAST_BRUSH) }; assertEquals("china", ed.cfg.brush)
        assertTrue(ed.findBrushes("CARBON").size >= 2); assertTrue(ed.findBrushes("zzz").isEmpty()); assertTrue(ed.findBrushes("texture").all { it.set == "Texture" || "exture" in it.name })
        ui { app.engine.edit { d -> d.update(d.activeId) { it.copy(locked = true) } } }; idle(); ui { ed.fillDrop(com.enricomika.prodraw.engine.V(800f, 800f)) }; idle(); assertFalse(ed.filling); assertTrue("bloccato" in ed.message!!); ui { ed.startTransform() }; idle(); assertEquals(Mode.DRAW, ed.mode)
        var done = false; ui { ed.save { done = true } }; until { done }; assertEquals(ed.stats.strokes, app.store.load(ed.openId!!).stats.strokes); assertTrue(app.store.load(ed.openId!!).stats.created > 0) }

    @Test fun layersCarriedAndFilesImported() {
        penStroke(0); val first = ed.openId!!; ui { ed.carry(listOf(doc.activeId)) }; assertEquals(1, ed.carried!!.layers.size); var second = ""
        val f = java.io.File(app.cacheDir, "Prova mia.psd").apply { writeBytes(ins.context.assets.open("rle8.psd").use { it.readBytes() }) }
        try {
            ui { ed.importFile(android.net.Uri.fromFile(f)) }; until { ed.openId != first && ed.openId != null && ed.busy == null && doc.w == 300 }; idle(); second = ed.openId!!; assertEquals("Prova mia", ed.title); assertTrue("${ed.message}", "regolazione" in ed.message!!); val n = doc.layers.size; ui { ed.dropCarried(true) }; until { ed.carried == null }; idle(); assertEquals(n + 1, doc.layers.size)
            // Immagine di riferimento: resta con il disegno anche dopo il salvataggio.
            val png = java.io.File(app.cacheDir, "rif.png").apply { outputStream().use { android.graphics.Bitmap.createBitmap(40, 20, android.graphics.Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF3366CC.toInt()) }.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) } }
            ui { ed.importReference(android.net.Uri.fromFile(png)) }; until { ed.refImage != null }; assertTrue(ed.reference); ui { app.engine.addLayer() }; idle(); var done = false; ui { ed.save { done = true } }; until { done }; assertTrue(app.store.reference(second).exists()); ui { ed.pickReference(ed.refImage!!.getPixel(5, 5)) }; for (k in listOf(0, 8, 16)) assertTrue(Math.abs((ed.color shr k and 255) - (0x3366CC shr k and 255)) < 5); ui { ed.chooseReference(true) }; until { ed.refCanvas != null }
            ui { ed.open(first) }; until { ed.openId == first && ed.busy == null }; assertNull(ed.refImage); assertFalse(ed.reference); idle()
        } finally { f.delete(); if (second.isNotEmpty()) app.store.delete(second) } }

    @Test fun filesTravelBetweenApps() {
        fun png(n: String, w: Int, h: Int, c: Int) = java.io.File(app.cacheDir, n).apply { outputStream().use { android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888).apply { eraseColor(c) }.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) } }
        val a = png("uno.png", 80, 40, 0xFFFF0000.toInt()); val b = png("due.png", 40, 80, 0xFF0000FF.toInt()); val uris = listOf(a, b).map { android.net.Uri.fromFile(it) }; val first = ed.openId!!; val made = HashSet<String>()
        fun read(p: com.enricomika.prodraw.ui.Parcel): Pair<ByteArray, String> { val u = com.enricomika.prodraw.io.HandOver.offer(app, p.name, p.mime, p.make); assertEquals(p.mime, app.contentResolver.getType(u)); val n = app.contentResolver.query(u, null, null, null, null)!!.use { it.moveToFirst(); it.getString(0) }; return app.contentResolver.openInputStream(u)!!.use { it.readBytes() } to n }
        try {
            // In un disegno aperto due immagini diventano due livelli interi, senza toccare l'animazione.
            ui { ed.received(uris) }; until("livelli") { doc.layers.size == 3 && ed.busy == null }; assertNull(doc.anim)
            // Un livello esce da solo in PNG, col suo nome e con la trasparenza intorno.
            val red = doc.layers[1]; val (one, n) = read(ed.parcel(red, null)!!); assertEquals("Immagine 1.png", n); val x = android.graphics.BitmapFactory.decodeByteArray(one, 0, one.size); assertEquals(1000, x.width); assertEquals(0xFFFF0000.toInt(), x.getPixel(500, 500)); assertEquals(0, x.getPixel(500, 100)); assertNull("i livelli privati non escono", ed.parcel(red.copy(secret = true), null))
            val pdf = read(ed.parcel(com.enricomika.prodraw.io.Format.PDF, null)).first; assertEquals("%PDF", String(pdf, 0, 4)); until("pronto") { ed.busy == null }
            var done = false; ui { ed.close { done = true } }; until("chiuso") { done }
            // Dalla galleria un disegno si legge anche senza aprirlo; due file si importano uno dopo l'altro.
            val art = app.store.list().first { it.id == first }; val whole = read(ed.parcel(art)).first; val y = android.graphics.BitmapFactory.decodeByteArray(whole, 0, whole.size); assertEquals(1000, y.width); assertEquals(0xFF0000FF.toInt(), y.getPixel(500, 500)); until("chiuso di nuovo") { ed.busy == null }; assertNull(ed.openId)
            val before = app.store.list().map { it.id }.toSet(); ui { ed.received(uris) }; until("secondo file") { ed.openId != null && ed.title == "due" && ed.busy == null }; ui { done = false; ed.close { done = true } }; until("chiuso") { done }; val got = app.store.list().filter { it.id !in before }; made += got.map { it.id }; assertEquals(setOf("uno", "due"), got.map { it.name }.toSet())
        } finally { a.delete(); b.delete(); made.forEach(app.store::delete); app.store.delete(first) } }

    private fun until(why: String, ms: Long = 40000, f: () -> Boolean) { val end = SystemClock.uptimeMillis() + ms; var ok = false; while (!ok && SystemClock.uptimeMillis() < end) { ui { ok = f() }; if (!ok) SystemClock.sleep(50) }; assertTrue("$why: ${ed.message}", ok); idle() }

    @Test fun modelIsTurnedByFingersAndPaintedByPen() {
        val old = ed.openId; val tex = android.graphics.SurfaceTexture(false).apply { setDefaultBufferSize(1000, 1000) }; app.engine.attachSurface(android.view.Surface(tex), 1000, 1000)
        try { ui { ed.createModel(com.enricomika.prodraw.engine.Solids.SPHERE) }; until("modello") { ed.hasModel && ed.openId != old && ed.busy == null }; assertTrue(ed.solid)
            // Fuori dal modello il dito lo gira, sopra disegna finché non si è vista una penna.
            val c0 = ed.cam; val f = F(0, 40f, 40f); send(D, 0, 0, f); for (i in 1..10) { f.x += 10f; send(M, 0, i * 8L, f) }; send(U, 0, 100, f); idle(); assertFalse(undoable); assertTrue("gira", ed.cam.yaw > c0.yaw)
            val g = F(0, 450f, 500f); send(D, 0, 1000, g); for (i in 1..10) { g.x += 10f; send(M, 0, 1000 + i * 8L, g) }; send(U, 0, 1100, g); idle(); assertTrue("il dito dipinge", undoable); app.engine.undo(); idle()
            val c1 = ed.cam; penStroke(2000, 500f); assertTrue("la penna dipinge", undoable); assertEquals("e il modello sta fermo", c1, ed.cam)
            // Dopo la penna il dito gira anche sopra il modello; due dita ingrandiscono.
            val h = F(0, 450f, 500f); send(D, 0, 4000, h); for (i in 1..10) { h.y += 10f; send(M, 0, 4000 + i * 8L, h) }; send(U, 0, 4100, h); idle(); assertTrue("inclina", ed.cam.pitch > c1.pitch); val z = ed.cam.zoom
            val a = F(0, 450f, 500f); val b = F(1, 550f, 500f); send(D, 0, 5000, a); send(PD, 1, 5005, a, b); for (i in 1..10) { a.x -= 10f; b.x += 10f; send(M, 0, 5005 + i * 16L, a, b) }; send(PU, 1, 5200, a, b); send(U, 0, 5205, a); idle(); assertTrue("ingrandisce ${ed.cam.zoom}", ed.cam.zoom > z * 1.5f); assertTrue("il gesto non annulla", undoable)
            // Il palmo appoggiato prima della penna non sposta il modello.
            val c2 = ed.cam; val palm = F(0, 700f, 800f, major = 60f); send(D, 0, 6000, palm); palm.x += 30f; send(M, 0, 6020, palm); val p = pen(400f, 500f); send(PD, 1, 6040, palm, p); for (i in 1..10) { p.x += 10f; send(M, 0, 6040 + i * 8L, palm, p) }; send(PU, 1, 6200, palm, p); send(U, 0, 6210, palm); idle(); assertEquals(c2, ed.cam)
            // La tela non si ritaglia; le selezioni restano sul modello.
            ui { ed.startCrop() }; assertNotNull(ed.message); assertTrue(ed.solid); ui { ed.startSelect() }; assertTrue(ed.solid); assertEquals(Mode.SELECT, ed.mode); ui { ed.startSelect() }; assertEquals(Mode.DRAW, ed.mode)
            for (k in listOf(com.enricomika.prodraw.io.Format.GLB, com.enricomika.prodraw.io.Format.OBJ, com.enricomika.prodraw.io.Format.USDZ, com.enricomika.prodraw.io.Format.VIEW)) { var o: java.io.File? = null; ui { ed.export(k) { x, _ -> o = x } }; until(k.label) { o != null }; assertTrue(k.label, o!!.length() > 1000) }
            // Riaperto dalla galleria è ancora un modello.
            val id = ed.openId!!; ui { ed.close() }; until("chiuso") { ed.openId == null && ed.busy == null }; assertTrue(app.store.model(id).exists()); ui { ed.open(id) }; until("riaperto") { ed.openId == id && ed.busy == null }; assertTrue(ed.hasModel && ed.solid)
        } finally { app.engine.detachSurface(); if (old != null) app.store.delete(old) } }

    @Test fun animationAndLapseFromTheEditor() {
        val seen = ed.prefs.lapse; assertTrue("si registra da subito", seen); penStroke(0); ui { ed.animate(true) }; idle(); app.engine.addFrame(); idle(); penStroke(1000, 600f); assertEquals(2, app.engine.state.value.doc!!.frames.size)
        ui { ed.play() }; assertTrue(ed.playing); penStroke(2000, 700f); assertFalse("disegnando si ferma", ed.playing)
        for (k in listOf(com.enricomika.prodraw.io.Format.GIF, com.enricomika.prodraw.io.Format.APNG, com.enricomika.prodraw.io.Format.FRAMES)) { var o: java.io.File? = null; ui { ed.export(k) { x, _ -> o = x } }; until(k.label) { o != null && ed.busy == null }; assertTrue(k.label, o!!.length() > 200) }
        ui { ed.animate(false) }; idle(); val l = CountDownLatch(1); com.enricomika.prodraw.io.Lapse.whenWritten { l.countDown() }; l.await(20, TimeUnit.SECONDS); kotlinx.coroutines.runBlocking { ed.lapseReader() }!!.use { assertTrue("${it.count} pose", it.count >= 3) }; ui { ed.removeLapse() }; idle(); assertNull(kotlinx.coroutines.runBlocking { ed.lapseReader() }?.use { r -> r.count.takeIf { it > 0 } }) }

    private fun hover(action: Int, x: Float, y: Float) { val pp = arrayOf(MotionEvent.PointerProperties().apply { id = 0; toolType = MotionEvent.TOOL_TYPE_STYLUS }); val pc = arrayOf(MotionEvent.PointerCoords().apply { this.x = x; this.y = y }); val t = SystemClock.uptimeMillis()
        val e = MotionEvent.obtain(t, t, action, 1, pp, pc, 0, 0, 1f, 1f, 0, 0, 0x4002, 0); ui { tc.onHover(e) }; e.recycle() }
    private fun now() = SystemClock.uptimeMillis() - t0
    private val HM = MotionEvent.ACTION_HOVER_MOVE; private val HX = MotionEvent.ACTION_HOVER_EXIT

    /** Due dita che si muovono di (ax, ay) e (bx, by) mentre la penna è sospesa e si sposta di px. */
    private fun two(ax: Float, ay: Float, bx: Float, by: Float, px: Float = 0f, major: Float = 40f, exit: Boolean = false) { hover(HM, 850f, 850f); if (exit) hover(HX, 850f, 850f); val a = F(0, 200f, 300f, major = major); val b = F(1, 400f, 300f, major = major); send(D, 0, now(), a); send(PD, 1, now(), a, b)
        for (i in 1..10) { a.x += ax / 10; a.y += ay / 10; b.x += bx / 10; b.y += by / 10; if (px != 0f) hover(HM, 850f + px * i / 10, 850f); send(M, 0, now(), a, b) }; send(PU, 1, now(), a, b); send(U, 0, now(), a) }

    @Test fun fingersUnderTheHoveringPenTuneTheBrush() {
        val v = ed.view; ui { ed.setCfg(com.enricomika.prodraw.engine.Tool.BRUSH, ed.cfg.copy(size = .4f, opacity = .5f)) }; val d0 = ed.brushWidth
        two(-100f, 0f, 100f, 0f); assertTrue("allargando cresce: $d0 ${ed.brushWidth}", ed.brushWidth > d0 * 1.4f); assertEquals(.5f, ed.cfg.opacity, 0f); assertNull(ed.tune)
        val big = ed.brushWidth; two(60f, 0f, -60f, 0f, exit = true); assertTrue("stringendo cala, anche se il sistema dà la penna per lontana", ed.brushWidth < big * .8f)
        val s = ed.cfg.size; two(0f, -90f, 0f, -90f); assertTrue("in su più opaco: ${ed.cfg.opacity}", ed.cfg.opacity > .6f); assertEquals(s, ed.cfg.size, 0f); val o = ed.cfg.opacity
        two(0f, 120f, 0f, 120f); assertTrue(ed.cfg.opacity < o); val c = ed.cfg
        two(0f, 120f, 0f, 120f, px = 100f); assertEquals("la mano intera che si sposta non conta", c, ed.cfg); two(-100f, 0f, 100f, 0f, major = 400f); assertEquals("né il palmo", c, ed.cfg)
        val palm = F(0, 830f, 860f); hover(HM, 850f, 850f); send(D, 0, now(), palm); val a = F(1, 200f, 300f); val b = F(2, 400f, 300f); send(PD, 1, now(), palm, a); send(PD, 2, now(), palm, a, b); a.x -= 100f; send(M, 0, now(), palm, a, b); send(MotionEvent.ACTION_CANCEL, 0, now(), palm, a, b); assertEquals("né le dita a ridosso della punta", c, ed.cfg)
        ui { ed.prefs = ed.prefs.copy(hoverTune = false) }; two(-100f, 0f, 100f, 0f); assertEquals(c, ed.cfg); assertEquals("la vista non si muove", v, ed.view); assertFalse(undoable); ui { ed.prefs = ed.prefs.copy(hoverTune = true) } }

    @Test fun interfaceHidesWhileDrawing() {
        ui { ed.prefs = ed.prefs.copy(tuck = true, tuckWait = .2f, ringDraw = true) }
        try { val p = pen(200f, 300f); send(D, 0, now(), p); p.x += 40f; send(M, 0, now(), p); assertFalse(ed.tucked); assertNotNull("il contorno segue la penna", ed.nib); SystemClock.sleep(600); assertTrue("durante il tratto sparisce", ed.tucked); p.x += 40f; send(M, 0, now(), p); send(U, 0, now(), p); assertNull(ed.nib)
            SystemClock.sleep(300); assertTrue("non torna subito", ed.tucked); SystemClock.sleep(1500); assertFalse("poi torna", ed.tucked)
            val q = pen(200f, 400f); send(D, 0, now(), q); SystemClock.sleep(500); assertTrue(ed.tucked); q.x += 60f; send(M, 0, now(), q); send(U, 0, now(), q); SystemClock.sleep(420); val f = F(0, 500f, 500f); send(D, 0, now(), f); assertFalse("un dito la richiama", ed.tucked); send(U, 0, now(), f)
            ui { ed.prefs = ed.prefs.copy(tuckWait = 3f) }; penStroke(now()); SystemClock.sleep(300); assertFalse("un tratto breve non la nasconde", ed.tucked)
        } finally { ui { ed.prefs = ed.prefs.copy(tuck = false, tuckWait = .5f, ringDraw = false) } } }

    @Test fun holdTimeIsAdjustable() {
        val ink = ed.color; ui { ed.prefs = ed.prefs.copy(holdWait = 1.2f) }
        try { val p = pen(200f, 300f); send(D, 0, now(), p); SystemClock.sleep(750); assertNull("ancora presto", ed.loupe); SystemClock.sleep(800); assertNotNull(ed.loupe); send(U, 0, now(), p) } finally { ui { ed.chooseColor(ink); ed.prefs = ed.prefs.copy(holdWait = .52f) } } }

    @Test fun brushSizeCanFollowTheScreen() {
        ui { ed.fitView(); ed.setCfg(com.enricomika.prodraw.engine.Tool.BRUSH, ed.cfg.copy(size = .7f)) }; val d = ed.diameter(); val v = ed.view
        try { ui { ed.prefs = ed.prefs.copy(screenSize = true) }; assertEquals("a tela intera non cambia nulla", d, ed.diameter(), d * .01f); ui { ed.moveView(v.copy(scale = v.scale * 4)) }; assertEquals(d / 4, ed.diameter(), d * .01f)
            ui { ed.moveView(v.copy(scale = v.scale / 8)) }; assertEquals("allontanando cresce al massimo del doppio", d * 2, ed.diameter(), d * .02f); ui { ed.prefs = ed.prefs.copy(screenSize = false) }; assertEquals(d, ed.diameter(), 0f) } finally { ui { ed.prefs = ed.prefs.copy(screenSize = false) } } }

    // ---- ritaglio ----
    private fun picture(): android.graphics.Bitmap { var b: android.graphics.Bitmap? = null; val l = CountDownLatch(1); app.engine.render(true) { x, _ -> b = x; l.countDown() }; assertTrue(l.await(30, TimeUnit.SECONDS)); return b!! }
    private fun dark(c: Int) = (c shr 8 and 255) < 128
    private fun drag(x: Float, y: Float, tx: Float, ty: Float) { val p = pen(x, y); send(D, 0, now(), p); for (i in 1..8) { p.x = x + (tx - x) * i / 8; p.y = y + (ty - y) * i / 8; send(M, 0, now(), p) }; send(U, 0, now(), p) }

    @Test fun cropLocksSnapsAndConfirms() {
        ui { ed.startCrop(); ed.shapeCrop(1.25f) }; assertEquals(1000f, ed.crop.w, 0f); assertEquals(800f, ed.crop.h, 0f)
        fun pull(x: Float, y: Float, tx: Float, ty: Float) { val a = ed.view.toScreen(com.enricomika.prodraw.engine.V(x, y)); val b = ed.view.toScreen(com.enricomika.prodraw.engine.V(tx, ty)); drag(a.x, a.y, b.x, b.y) }
        assertTrue("la tela lascia posto alla barra", ed.view.toScreen(com.enricomika.prodraw.engine.V(0f, 1000f)).y < 800f); pull(1000f, 900f, 600f, 700f); assertEquals(1.25f, ed.crop.ratio, .01f); assertTrue(ed.crop.w < 900f)
        ui { ed.flipCrop() }; assertEquals(.8f, ed.crop.ratio, .01f); assertTrue(ed.crop.fits(1000f, 1000f)); ui { ed.cropSize(w = 400f) }; assertEquals(500f, ed.crop.h, 1f)
        ui { ed.shapeCrop(null); ed.cropSize(500f, 300f) }; val c = ed.crop.corners[2]; pull(c.x, c.y, 994f, 992f); assertEquals("agganciato al bordo", 1000f, ed.crop.corners[2].x, .01f); assertEquals(1000f, ed.crop.corners[2].y, .01f); assertTrue("le righe spariscono alla fine", ed.snapLines.isEmpty())
        val w = Math.round(ed.crop.w); val h = Math.round(ed.crop.h); ui { ed.confirm() }; idle(); assertEquals(w to h, app.engine.state.value.doc!!.let { it.w to it.h }); assertEquals(Mode.DRAW, ed.mode)
        ui { ed.startCrop(); ed.scaleCrop(true); ed.cropSize(w = 300f); ed.confirm() }; idle(); assertEquals("Invio ridimensiona, se si sta ridimensionando", 300, app.engine.state.value.doc!!.w)
        ui { ed.startCrop(); ed.cropSize(9f, 9f); ed.endCrop(true) }; assertEquals("una misura impossibile non chiude", Mode.CROP, ed.mode); ui { ed.endCrop(false) }; assertEquals(Mode.DRAW, ed.mode) }

    @Test fun turnedCropRotatesTheDrawing() {
        ui { ed.chooseColor(0xFF101014.toInt()); ed.setCfg(com.enricomika.prodraw.engine.Tool.BRUSH, ToolCfg("china", .8f, 1f)) }
        val p = pen(300f, 500f, 1f); send(D, 0, now(), p); for (i in 1..40) { p.x += 10f; send(M, 0, now() + i * 8, p) }; send(U, 0, now() + 340, p); idle(); assertTrue(dark(picture().getPixel(500, 500)))
        ui { ed.startCrop(); ed.turnCrop(30f) }; assertEquals("il disegno gira sullo schermo", Math.toRadians(30.0).toFloat(), ed.view.rot, 1e-3f); val q = ed.crop.corners.map(ed.view::toScreen); assertEquals("e il riquadro resta dritto", q[0].y, q[1].y, .1f); assertFalse(ed.crop.fits(1000f, 1000f))
        ui { ed.endCrop(false) }; assertEquals(0f, ed.view.rot, 1e-4f); assertEquals(1000, app.engine.state.value.doc!!.w)
        ui { ed.startCrop(); ed.turnCrop(30f); ed.endCrop(true) }; idle(); val b = picture(); assertEquals(1000, b.width)
        // La riga orizzontale ora scende verso destra di 30°.
        val k = Math.cos(Math.toRadians(30.0)); val s = Math.sin(Math.toRadians(30.0)); for (d in listOf(-150, 0, 150)) assertTrue("$d", dark(b.getPixel((500 + d * k).toInt(), (500 + d * s).toInt()))); assertFalse(dark(b.getPixel(350, 500))); assertFalse(dark(b.getPixel(650, 500)))
        ui { ed.undo() }; idle(); assertTrue(dark(picture().getPixel(350, 500)))
        ui { ed.startCrop(); ed.turnCrop(-20f); ed.cropInside(); ed.endCrop(true) }; idle(); assertTrue(app.engine.state.value.doc!!.w in 700..850) }

    private val mm = ins.targetContext.resources.displayMetrics.xdpi / 25.4f
    /** Due polpastrelli dell'altra mano, lontani dalla penna e distinti fra loro. */
    private fun twoTips() = F(0, 200f + 30 * mm, 300f + 45 * mm) to F(1, 200f + 48 * mm, 300f + 40 * mm)
    private fun tapTwo(t: Long, a: F, b: F) { send(D, 0, t, a); send(PD, 1, t + 15, a, b); send(PU, 1, t + 80, a, b); send(U, 0, t + 90, a); idle() }

    @Test fun undoRightAfterThePen() { val (a, b) = twoTips()
        // La penna sta a x 200, così anche su uno schermo piccolo c'è posto per le dita.
        fun dot(t: Long) { val p = pen(200f, 260f); send(D, 0, t, p); for (i in 1..8) { p.y += 5f; send(M, 0, t + i * 8, p) }; send(U, 0, t + 80, p); idle() }
        dot(0); assertTrue(undoable); tapTwo(130, a, b); assertFalse("50 ms dopo la penna", undoable)
        // Anche se la penna resta sospesa lì vicino e continua a farsi sentire.
        dot(1000); assertTrue(undoable); ui { ed.prefs = ed.prefs.copy(hoverTune = false) }; send(D, 0, 1200, a); hover(200f, 300f); send(PD, 1, 1215, a, b); hover(201f, 300f); send(PU, 1, 1280, a, b); send(U, 0, 1290, a); idle(); assertFalse("con la penna sospesa", undoable)
        // Tre dita, sempre subito: ripete.
        val c = F(2, 200f + 66 * mm, 300f + 42 * mm); dot(2000); tapTwo(2130, a, b); assertFalse(undoable); send(D, 0, 2300, a); send(PD, 1, 2310, a, b); send(PD, 2, 2320, a, b, c); send(PU, 2, 2380, a, b, c); send(PU, 1, 2385, a, b); send(U, 0, 2390, a); idle(); assertTrue("ripete", undoable) }
    private fun hover(x: Float, y: Float) { val e = MotionEvent.obtain(t0, SystemClock.uptimeMillis(), MotionEvent.ACTION_HOVER_MOVE, 1, arrayOf(MotionEvent.PointerProperties().apply { id = 9; toolType = MotionEvent.TOOL_TYPE_STYLUS }), arrayOf(MotionEvent.PointerCoords().apply { this.x = x; this.y = y }), 0, 0, 1f, 1f, 0, 0, 0x4002, 0); ui { tc.onHover(e) }; e.recycle() }

    @Test fun palmRightAfterThePenStillDoesNothing() { val (a, b) = twoTips()
        fun dot(t: Long) { val p = pen(200f, 260f); send(D, 0, t, p); for (i in 1..8) { p.y += 5f; send(M, 0, t + i * 8, p) }; send(U, 0, t + 80, p); idle() }
        dot(0); tapTwo(130, F(0, 200f + 10 * mm, 300f + 5 * mm), F(1, 200f + 30 * mm, 300f + 5 * mm)); assertTrue("troppo vicino alla penna", undoable)
        dot(1000); tapTwo(1130, a, F(1, a.x + 6 * mm, a.y)); assertTrue("contatti fitti", undoable); dot(2000); tapTwo(2130, F(0, a.x, a.y, major = 18 * mm), b); assertTrue("contatto largo", undoable)
        // Appoggiate a lungo, o mosse: non è un tocco, e tenerle ferme non annulla a raffica.
        val n = painted; dot(3000); send(D, 0, 3130, a); send(PD, 1, 3140, a, b); Thread.sleep(900); send(PU, 1, 4100, a, b); send(U, 0, 4110, a); idle(); assertTrue(undoable); assertEquals(n, painted)
        dot(5000); val v = ed.view; val (c, d) = twoTips(); send(D, 0, 5130, c); send(PD, 1, 5140, c, d); for (i in 1..6) { c.y += 8f; d.y += 8f; send(M, 0, 5140 + i * 8L, c, d) }; send(PU, 1, 5200, c, d); send(U, 0, 5205, c); idle(); assertEquals("la mano che si sposta non muove la tela", v, ed.view); assertTrue(undoable) }

    /** Con la penna sospesa due dita ferme annullano, invece di aspettare che la penna si allontani. */
    @Test fun twoFingersTapUnderTheHoveringPen() { val (a, b) = twoTips(); val p = pen(200f, 260f); send(D, 0, 0, p); for (i in 1..8) { p.y += 5f; send(M, 0, i * 8L, p) }; send(U, 0, 80, p); idle(); assertTrue(undoable); ui { ed.prefs = ed.prefs.copy(hoverTune = true) }; val w = ed.brushWidth
        t0 = SystemClock.uptimeMillis(); hover(200f, 300f); tapTwo(20, a, b); assertFalse(undoable); assertEquals(w, ed.brushWidth, 0f) }

    @Test fun twoFingersMoveTheTransformedDrawing() { penStroke(0, 500f); ui { ed.prefs = ed.prefs.copy(pinchBox = true, snap = false, snapTurn = false); ed.startTransform(emptyList()) }; val end = SystemClock.uptimeMillis() + 20_000; while (ed.box == null && SystemClock.uptimeMillis() < end) Thread.sleep(30); val b0 = ed.box!!; val v = ed.view
        // Le dita si allontanano del doppio attorno al centro, girano di un quarto e scendono di 100.
        fun pinch(t: Long) { val a = F(0, 400f, 500f); val b = F(1, 600f, 500f); send(D, 0, t, a); send(PD, 1, t + 10, a, b); for (i in 0..40) { val k = i / 40f; val r = 100 + 100 * k; val g = (Math.PI / 2 * k).toFloat(); val y = 500 + 100 * k; a.x = 500 - r * kotlin.math.cos(g); a.y = y - r * kotlin.math.sin(g); b.x = 500 + r * kotlin.math.cos(g); b.y = y + r * kotlin.math.sin(g); send(M, 0, t + 10 + i * 12L, a, b) }; send(PU, 1, t + 520, a, b); send(U, 0, t + 530, a); idle() }
        pinch(1000); val b1 = ed.box!!; assertEquals("la tela resta ferma", v, ed.view); assertEquals(2f, b1.width / b0.width, .3f); assertEquals(Math.PI / 2, b1.angle - b0.angle.toDouble(), .2); // Il punto sotto le dita resta sotto le dita.
        val c0 = v.toCanvas(500f, 500f); val z = b1.width / b0.width; val g1 = b1.angle - b0.angle; val o = (b0.center - c0) * z; val want = v.toCanvas(500f, 600f) + V(o.x * kotlin.math.cos(g1) - o.y * kotlin.math.sin(g1), o.x * kotlin.math.sin(g1) + o.y * kotlin.math.cos(g1)); assertTrue("$want ${b1.center}", (want - b1.center).len < 40f)
        assertTrue(ed.boxUndo); val a = F(0, 300f, 300f); val b = F(1, 500f, 300f); tapTwo(3000, a, b); assertEquals("due dita ferme annullano il gesto intero", b0, ed.box); ui { ed.redo() }; assertEquals(b1, ed.box)
        // Se le dita erano il palmo, all'arrivo della penna torna com'era.
        val c = F(0, 400f, 500f); val d = F(1, 600f, 500f); send(D, 0, 5000, c); send(PD, 1, 5010, c, d); for (i in 1..10) { c.x -= 12f; send(M, 0, 5010 + i * 12L, c, d) }; assertNotEquals(b1, ed.box); val p = pen(900f, 900f); send(PD, 2, 5200, c, d, p); send(PU, 2, 5210, c, d, p); send(PU, 1, 5220, c, d); send(U, 0, 5230, c); idle(); assertTrue(ed.box!!.quad.indices.all { (ed.box!!.quad[it] - b1.quad[it]).len < 1.5f })
        ui { ed.prefs = ed.prefs.copy(pinchBox = false) }; val b2 = ed.box; pinch(8000); assertEquals("spento, si muove la tela", b2, ed.box); assertNotEquals(v, ed.view); ui { ed.prefs = ed.prefs.copy(pinchBox = true); ed.endTransform(false) }; idle() }
}
