package com.enricomika.prodraw

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.media.MediaExtractor
import android.media.MediaFormat
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.enricomika.prodraw.brush.Brush
import com.enricomika.prodraw.brush.Defaults
import com.enricomika.prodraw.brush.P
import com.enricomika.prodraw.engine.*
import com.enricomika.prodraw.input.TMode
import com.enricomika.prodraw.input.TouchController
import com.enricomika.prodraw.input.View2D
import com.enricomika.prodraw.io.*
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.zip.ZipFile
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.abs

/** Le funzioni della 0.5: colore secondario, aggancio, istogramma, rumore, velo della selezione. */
@RunWith(AndroidJUnit4::class)
class ColorTest {
    private val ins = InstrumentationRegistry.getInstrumentation()
    private val app = ins.targetContext.applicationContext as App
    private val e get() = app.engine
    private lateinit var ed: Editor
    private lateinit var tc: TouchController
    private lateinit var was: Prefs
    private var t0 = 0L
    private val hard = Brush("t", "t", "t", values = mapOf(P.STREAMLINE to 0f, P.SPACING to .1f, P.PRESS_SIZE to 0f))
    private val red = 0xFFFF0000.toInt(); private val blue = 0xFF0000FF.toInt(); private val green = 0xFF00FF00.toInt()
    private val doc get() = e.state.value.doc!!
    private val dir get() = File(app.cacheDir, "prova").apply { mkdirs() }

    private fun ui(f: () -> Unit) = ins.runOnMainSync(f)
    private fun <T> wait(f: ((T) -> Unit) -> Unit): T { var r: T? = null; val l = CountDownLatch(1); f { r = it; l.countDown() }; assertTrue("scaduto", l.await(60, TimeUnit.SECONDS)); @Suppress("UNCHECKED_CAST") return r as T }
    private fun idle() { wait<Unit> { c -> e.whenIdle { c(Unit) } }; ins.waitForIdleSync() }
    private fun until(why: String, ms: Long = 60000, f: () -> Boolean) { val end = SystemClock.uptimeMillis() + ms; var ok = false; while (!ok && SystemClock.uptimeMillis() < end) { ui { ok = f() }; if (!ok) SystemClock.sleep(40) }; assertTrue("$why: ${ed.message} ${ed.busy}", ok); idle() }
    private fun image(): Bitmap = wait { cb -> e.render(true) { b, _ -> cb(b) } }
    private fun stroke(x0: Float, y0: Float, x1: Float, y1: Float, color: Int, d: Float = 40f) { e.strokeBegin(Tool.BRUSH, hard, d, 1f, color, true, 0f, Pt(x0, y0, 1f)); e.strokeMove((1..20).map { i -> Pt(x0 + (x1 - x0) * i / 20, y0 + (y1 - y0) * i / 20, 1f) }, null); e.strokeEnd(); idle() }
    private fun near(want: Int, got: Int, tol: Int = 3, why: String = "") = assertTrue("$why atteso %08X, trovato %08X".format(want, got), listOf(0, 8, 16, 24).all { abs((want ushr it and 255) - (got ushr it and 255)) <= tol })
    private fun send(action: Int, t: Long, x: Float, y: Float, p: Float = .6f) { val pp = arrayOf(MotionEvent.PointerProperties().apply { id = 9; toolType = MotionEvent.TOOL_TYPE_STYLUS }); val pc = arrayOf(MotionEvent.PointerCoords().apply { this.x = x; this.y = y; pressure = p; touchMajor = 5f; size = .1f })
        val m = MotionEvent.obtain(t0, t0 + t, action, 1, pp, pc, 0, 0, 1f, 1f, 0, 0, 0x1002, 0); ui { tc.onTouch(m) }; m.recycle() }
    private val D = MotionEvent.ACTION_DOWN; private val M = MotionEvent.ACTION_MOVE; private val U = MotionEvent.ACTION_UP

    @Before fun open() { ui { ed = Editor(app); was = ed.prefs; ed.prefs = Prefs(penSeen = true); tc = TouchController(View(ins.targetContext), ed); ed.resized(1000, 1000, 0f, 0f); ed.create(1000, 1000, 300, -1); ed.moveView(View2D()) }; idle(); t0 = SystemClock.uptimeMillis() }
    @After fun close() { ui { ed.prefs = was }; val id = ed.openId ?: return; val l = CountDownLatch(1); ui { ed.save { l.countDown() } }; l.await(20, TimeUnit.SECONDS); ui { ed.close() }; until("chiuso") { ed.openId == null }; app.store.delete(id) }

    @Test fun secondColor() {
        ui { ed.chooseColor(blue); ed.onSecond = true; ed.chooseTint(red) }; assertEquals(blue, ed.color); assertEquals(red, ed.second); assertEquals(red, ed.tint); ui { ed.onSecond = false }; assertEquals(blue, ed.tint)
        val b = hard.with(P.PRESS_SEC, 1f)
        fun draw(b: Brush, y: Float, p: (Int) -> Float) { e.strokeBegin(Tool.BRUSH, b, 40f, 1f, blue, true, 0f, Pt(100f, y, p(0)), second = red); e.strokeMove((1..60).map { Pt(100f + it * 10, y, p(it), t = it * 8L) }, Pt(710f, y, 1f)); e.strokeEnd(); idle() }
        draw(b, 200f) { it / 60f }; val a = image(); assertTrue("%08X".format(a.getPixel(110, 200)), Color.blue(a.getPixel(110, 200)) > 225); assertTrue("%08X".format(a.getPixel(695, 200)), Color.red(a.getPixel(695, 200)) > 225); val m = a.getPixel(400, 200); assertTrue("a metà %08X".format(m), Color.red(m) in 90..170 && Color.blue(m) in 90..170)
        // Bagnato: il colore lo mette il timbro, la tela solo dopo.
        draw(b.with(P.WET, 1f).with(P.DILUTION, 0f).with(P.PULL, 0f), 400f) { 1f }; assertTrue(image().getPixel(500, 400).let { Color.red(it) > 200 && Color.blue(it) < 60 })
        ui { ed.swapTints() }; assertEquals(red, ed.color); assertEquals(blue, ed.second); ui { ed.swapTints() }; assertEquals(red, Settings(app).second)
        for (id in listOf("due-tinte", "matita-bicolore")) { val x = Defaults.brushes.first { it.id == id }; assertTrue(x.twoTone); assertNotNull(wait<Bitmap> { cb -> e.brushPreview(x, 420, 120, blue, red) { cb(it) } }) }
    }

    /** Si trascina il contenuto di un livello finché non si allinea a quello di un altro. */
    @Test fun snapping() {
        stroke(620f, 200f, 720f, 200f, red); idle(); val o = doc.extent(doc.active); ui { e.addLayer() }; idle(); stroke(200f, 600f, 300f, 600f, blue, 260f); idle(); val mine = doc.extent(doc.active)
        fun drag(dx: Float, dy: Float, end: Boolean = true): V { ui { ed.startTransform() }; until("trasforma") { ed.mode == Mode.TRANSFORM }; SystemClock.sleep(400); var was = V(0f, 0f)
            ui { val c = ed.box!!.center + V(0f, 5f); was = ed.box!!.center; ed.toolDown(c, c, true); for (i in 1..10) { val p = c + V(dx, dy) * (i / 10f); ed.toolMove(p, p) } }
            val r = ed.box!!.center - was; val lines = ed.snapLines; if (end) { if (ed.prefs.snap) assertTrue("righe $lines", lines.isNotEmpty()) else assertTrue(lines.isEmpty()) }
            ui { val p = V(0f, 0f); ed.toolUp(p, p, false); assertTrue(ed.snapLines.isEmpty()); ed.endTransform(false) }; idle(); return r }
        val gap = (o.l - mine.l).toFloat(); assertEquals("spento", gap - 7f, drag(gap - 7f, -200f).x, .01f)
        ui { ed.prefs = ed.prefs.copy(snap = true, snapReach = 12f) }; assertEquals("allineato all'altro livello", gap, drag(gap - 7f, -200f).x, .01f); assertEquals("fuori portata", gap - 15f, drag(gap - 15f, -200f, false).x, .01f)
        ui { ed.prefs = ed.prefs.copy(snapReach = 40f) }; assertEquals("distanza più lunga", gap, drag(gap - 15f, -200f).x, .01f)
        val mid = 500f - (mine.l + mine.r) / 2f; assertEquals("centro della tela", mid, drag(mid + 6f, 40f).x, .01f)
        val s = Settings(app).prefs; assertTrue(s.snap); assertEquals(40f, s.snapReach); assertFalse(s.snapTurn)
    }

    @Test fun histogram() {
        e.selectPath(android.graphics.Path().apply { addRect(0f, 0f, 500f, 1000f, android.graphics.Path.Direction.CW) }, com.enricomika.prodraw.engine.Masks.Op.REPLACE); idle(); stroke(300f, 300f, 700f, 300f, 0xFF804020.toInt(), 200f); idle()
        val h = wait<Histogram?> { e.histogram(it) }!!; for ((c, v) in listOf(0 to 0x80, 1 to 0x40, 2 to 0x20)) { val top = h.counts[c].indices.maxBy { h.counts[c][it] }; assertTrue("canale $c: $top", abs(top - v) <= 1); assertTrue("${h.counts[c].sum()}", h.counts[c].sum() > 5000) }
        ui { ed.startFilter(Filter.CURVES) }; until("curve") { ed.histogram != null }; ui { ed.endFilter(false); ed.startFilter(Filter.HSB) }; until("altro") { ed.filter == Filter.HSB }; assertNull(ed.histogram); ui { ed.endFilter(false) }
    }

    @Test fun noise() {
        e.fillStart(500f, 500f, 0xFF808080.toInt(), .2f); e.fillEnd(true); idle()
        fun run(mode: Int, vararg v: Float): IntArray { assertTrue(wait { e.filterStart(Filter.NOISE, it) }); e.filterUpdate(v, mode, null); e.filterEnd(true); idle(); val b = image(); e.undo(); idle(); return IntArray(250_000).also { b.getPixels(it, 0, 500, 200, 200, 500, 500) } }
        fun gray(p: IntArray) = p.all { abs(Color.red(it) - Color.blue(it)) <= 1 && abs(Color.red(it) - Color.green(it)) <= 1 }
        fun rough(p: IntArray) = (0 until 499 * 500).sumOf { i -> if (i % 500 == 499) 0 else abs(Color.green(p[i]) - Color.green(p[i + 1])) }
        for (m in 0..3) { val mono = run(m, 1f, 6f, 5f, 0f, 0f); val color = run(m, 1f, 6f, 5f, 0f, 1f); assertTrue("modo $m grigio", gray(mono)); assertFalse("modo $m a colori", gray(color)); assertTrue(mono.distinct().size > 20)
            assertArrayEquals("come nella 0.4 senza i comandi nuovi", mono, run(m, 1f, 6f)) }
        val one = rough(run(1, 1f, 20f, 1f, 0f, 0f)); val many = rough(run(1, 1f, 20f, 8f, 0f, 0f)); assertTrue("più ottave, più dettagli: $one $many", many > one * 1.5); assertFalse("la turbolenza cambia il disegno", run(1, 1f, 20f, 3f, 0f, 0f).contentEquals(run(1, 1f, 20f, 3f, 1f, 0f)))
        assertEquals(6, Filter.NOISE.defaults().size); assertEquals(4, Filter.NOISE.modes.size)
    }

    @Test fun veilIsKept() { ui { ed.prefs = ed.prefs.copy(veil = .9f) }; assertEquals(.9f, e.veil); assertEquals(.9f, Settings(app).prefs.veil); assertEquals(.5f, Prefs().veil) }
}
