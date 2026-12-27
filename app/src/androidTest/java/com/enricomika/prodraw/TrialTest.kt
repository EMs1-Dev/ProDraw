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

/** Le funzioni della 0.11: tavolozze, prova dei pennelli non ancora salvati, foglio di prova. */
@RunWith(AndroidJUnit4::class)
class TrialTest {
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
    private fun line(b: Brush, y: Float, color: Int = red, d: Float = 80f, p: (Int) -> Float = { 1f }) { e.strokeBegin(Tool.BRUSH, b, d, 1f, color, true, 0f, Pt(150f, y, p(0))); e.strokeMove((1..60).map { Pt(150f + it * 10, y, p(it), t = it * 8L) }, null); e.strokeEnd(); idle() }
    private fun near(want: Int, got: Int, tol: Int = 3, why: String = "") = assertTrue("$why atteso %08X, trovato %08X".format(want, got), listOf(0, 8, 16, 24).all { abs((want ushr it and 255) - (got ushr it and 255)) <= tol })
    private fun send(action: Int, t: Long, x: Float, y: Float, p: Float = .6f) { val pp = arrayOf(MotionEvent.PointerProperties().apply { id = 9; toolType = MotionEvent.TOOL_TYPE_STYLUS }); val pc = arrayOf(MotionEvent.PointerCoords().apply { this.x = x; this.y = y; pressure = p; touchMajor = 5f; size = .1f })
        val m = MotionEvent.obtain(t0, t0 + t, action, 1, pp, pc, 0, 0, 1f, 1f, 0, 0, 0x1002, 0); ui { tc.onTouch(m) }; m.recycle() }
    private val D = MotionEvent.ACTION_DOWN; private val M = MotionEvent.ACTION_MOVE; private val U = MotionEvent.ACTION_UP

    @Before fun open() { ui { ed = Editor(app); was = ed.prefs; ed.prefs = Prefs(penSeen = true); tc = TouchController(View(ins.targetContext), ed); ed.resized(1000, 1000, 0f, 0f); ed.create(1000, 1000, 300, -1); ed.moveView(View2D()) }; idle(); t0 = SystemClock.uptimeMillis() }
    @After fun close() { ui { ed.prefs = was }; val id = ed.openId ?: return; val l = CountDownLatch(1); ui { ed.save { l.countDown() } }; l.await(20, TimeUnit.SECONDS); ui { ed.close() }; until("chiuso") { ed.openId == null }; app.store.delete(id) }

    private fun light(c: Int) = (Color.red(c) + Color.green(c) + Color.blue(c)) / 3f
    private fun row(b: Bitmap, y: Int, x0: Int = 200, x1: Int = 700) = IntArray(x1 - x0) { b.getPixel(x0 + it, y) }
    private val wet = hard.with(P.WET, 1f).with(P.DILUTION, .1f).with(P.PULL, .3f)

    private fun px(b: Bitmap) = IntArray(b.width * b.height).also { b.getPixels(it, 0, b.width, 0, 0, b.width, b.height) }
    private fun pen(y: Float) { send(D, 0, 300f, y); for (i in 1..20) send(M, i * 8L, 300f + i * 20, y); send(U, 170, 700f, y); idle() }
    private fun thick(b: Bitmap, x: Int = 500) = (0 until b.height).count { Color.red(b.getPixel(x, it)) < 128 }

    @Test fun strokesUseTheBrushBeingEdited() { val lib = ed.library; val cfg = ed.tools.getValue(Tool.BRUSH)
        try { val b = Defaults.brushes.first { it.id == "china" }.with(P.PRESS_SIZE, 0f).with(P.TAPER_IN, 0f).with(P.TAPER_OUT, 0f).with(P.MIN_SIZE, 10f).with(P.MAX_SIZE, 10f)
            ui { ed.chooseColor(0xFF000000.toInt()); ed.setCfg(Tool.BRUSH, ToolCfg("china", .5f, 1f)); ed.editing = b; ed.panel = Panel.STUDIO }; pen(300f); assertEquals(10f, thick(image()).toFloat(), 2f); assertEquals("l'editor resta aperto", Panel.STUDIO, ed.panel)
            ui { ed.editing = b.with(P.MAX_SIZE, 60f).with(P.MIN_SIZE, 60f) }; pen(600f); assertEquals(70f, thick(image()).toFloat(), 3f); assertEquals("la raccolta non è cambiata", lib, ed.library)
            // I colori si possono cambiare a metà: poi si torna all'editor con i ritocchi.
            ui { ed.panel = Panel.COLOR }; pen(800f); assertEquals(Panel.STUDIO, ed.panel); assertEquals(130f, thick(image()).toFloat(), 4f)
            ui { ed.toggleColor(); ed.toggleColor() }; assertEquals(Panel.STUDIO, ed.panel)
            ui { ed.endStudio(false) }; assertEquals(Panel.BRUSHES, ed.panel); assertNull(ed.editing); assertEquals(lib, ed.library); assertEquals(lib.first { it.id == "china" }, ed.brush)
        } finally { ui { ed.endStudio(false); ed.panel = null; ed.setCfg(Tool.BRUSH, cfg) } } }

    @Test fun aNewBrushHasItsOwnSizeUntilSaved() { val lib = ed.library; val cfg = ed.tools.getValue(Tool.BRUSH); val recent = ed.recent
        try { lateinit var b: Brush; ui { ed.chooseColor(0xFF000000.toInt()); b = ed.newBrush().copy(size = 1f, opacity = 1f).with(P.PRESS_SIZE, 0f).with(P.MIN_SIZE, 1f).with(P.MAX_SIZE, 80f); ed.editing = b; ed.panel = Panel.STUDIO }
            assertEquals(80f, ed.brushWidth, .1f); pen(300f); assertEquals(80f, thick(image()).toFloat(), 4f); ui { ed.brushWidth = 30f }; pen(600f); assertEquals(110f, thick(image()).toFloat(), 5f)
            assertEquals("il pennello scelto è ancora quello", cfg, ed.tools.getValue(Tool.BRUSH)); assertFalse("non finisce tra i recenti", b.id in ed.recent)
            ui { ed.endStudio(true) }; assertEquals(b, ed.brush); assertEquals("con la misura provata", 30f, ed.brushWidth, .1f); assertEquals(b.id, ed.cfg.brush)
        } finally { ui { ed.endStudio(false); ed.panel = null; ed.library.filter { it !in lib }.let { l -> l.forEach(ed::removeBrush); ed.shred(l) }; ed.setCfg(Tool.BRUSH, cfg) } } }

    @Test fun otherToolsKeepTheirBrush() { val was = ed.tools.toMap(); try { val b = hard.copy(id = "china").with(P.MIN_SIZE, 60f).with(P.MAX_SIZE, 60f); ui { ed.setCfg(Tool.BRUSH, ToolCfg("china", .5f, 1f)); ed.editing = b; ed.panel = Panel.STUDIO }
            assertEquals(b, ed.brush); val e2 = ed.brushOf(ed.tools.getValue(Tool.ERASER).brush); ui { ed.switchTool(Tool.ERASER) }; assertNull(ed.trying); assertEquals(e2, ed.brush)
            ui { ed.switchTool(Tool.BRUSH); ed.pickTool(Tool.BRUSH) }; assertEquals("tornando si ritrovano i ritocchi", Panel.STUDIO, ed.panel); assertEquals(b, ed.trying)
            ui { ed.back(false) }; assertNull(ed.trying); assertEquals(Panel.BRUSHES, ed.panel)
        } finally { ui { ed.endStudio(false); ed.panel = null; for ((t, c) in was) ed.setCfg(t, c) } } }

    @Test fun wetPreviewDragsColour() { val wet = Defaults.brushes.first { it.id == "bagnato" }; val clean = wait<Bitmap> { cb -> e.sketch(wet, 420, 120, red, lines = emptyList(), diameter = 20f) { cb(it) } }
        val yellow = clean.getPixel(126, 60); assertTrue("la striscia c'è", Color.red(yellow) > 230 && Color.alpha(yellow) == 255); assertEquals(0, Color.alpha(clean.getPixel(210, 60)))
        val p = wait<Bitmap> { cb -> e.brushPreview(wet, 420, 120, 0xFF3FA7D6.toInt()) { cb(it) } }; val a = px(clean); val z = px(p); assertTrue("il tratto la rimescola", a.indices.count { a[it] != 0 && a[it] != z[it] } > 100); assertTrue(a.indices.count { a[it] == 0 && z[it] != 0 } > 800)
        // Lo sfumino trova quattro fasce e ne porta una dentro l'altra, senza mettere colore suo.
        val bands = px(wait<Bitmap> { cb -> e.sketch(hard, 420, 120, green, smudge = true, lines = emptyList(), diameter = 20f) { cb(it) } }); val q = px(wait<Bitmap> { cb -> e.brushPreview(hard.copy(size = .5f), 420, 120, green, smudge = true) { cb(it) } })
        assertTrue(bands.indices.count { bands[it] != 0 && bands[it] != q[it] } > 300); assertTrue("niente verde", q.none { it ushr 24 > 60 && Color.green(it) > Color.red(it) + 60 && Color.green(it) > Color.blue(it) + 60 }) }

    @Test fun sketchFollowsTheBrush() { val l = listOf(Scrawl((0..40).map { Pt(20f + it * 9, 40f, 1f, t = it * 8L) }, true), Scrawl((0..40).map { Pt(20f + it * 9, 90f, 1f, t = it * 8L) }, true, false))
        fun rows(b: Brush, d: Float) = wait<Bitmap> { cb -> e.sketch(b, 400, 130, -1, lines = l, diameter = d) { cb(it) } }.let { m -> (0 until 130).count { Color.alpha(m.getPixel(200, it)) > 128 } }
        assertEquals("due tratti", 20f, rows(hard, 10f).toFloat(), 2f); assertEquals(60f, rows(hard, 30f).toFloat(), 2f)
        val t = hard.with(P.TAPER_OUT, 1f); val m = wait<Bitmap> { cb -> e.sketch(t, 400, 130, -1, lines = l, diameter = 20f) { cb(it) } }; fun at(y: Int, x: Int) = (y - 15..y + 15).count { Color.alpha(m.getPixel(x, it)) > 128 }
        assertTrue("l'estremità solo a tratto finito", at(40, 360) < 12 && at(90, 360) > 17)
        val again = wait<Bitmap> { cb -> e.sketch(hard.with(P.JITTER, 1f), 400, 130, -1, lines = l, diameter = 20f) { cb(it) } }; assertTrue("il caso non cambia a ogni ritocco", again.sameAs(wait<Bitmap> { cb -> e.sketch(hard.with(P.JITTER, 1f), 400, 130, -1, lines = l, diameter = 20f) { cb(it) } }))
        assertEquals("il disegno non si tocca", 0, thick(image())) }

    @Test fun palettesAreRearranged() { val old = ed.palettes; try { ui { ed.updatePalettes(listOf(Palette("A", listOf(red, blue), main = true, names = listOf("", "Mare")), Palette("B", listOf(green)))) }
            ui { ed.moveSwatch(0, 1, 1, 0) }; assertEquals(listOf(blue, green), ed.palettes[1].colors); ui { ed.copyPalette(0); ed.copyPalette(0) }; assertEquals(listOf("A", "A copia 2", "A copia", "B"), ed.palettes.map { it.name }); assertEquals("una sola resta in vista", 1, ed.palettes.count { it.main })
            ui { ed.movePalette(3, 0) }; assertEquals("B", ed.palettes[0].name); val r = Settings(app).palettes; assertEquals("salvate", ed.palettes, r); assertEquals("Mare", r[0].label(0))
        } finally { ui { ed.updatePalettes(old) } } }
}
