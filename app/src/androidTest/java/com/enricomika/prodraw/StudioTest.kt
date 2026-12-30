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

/** Le funzioni della 0.6: bordi bruciati, grana, punta che si schiaccia, materiale e autore del pennello, qualità dei PDF, finestra dei colori, annulla continuo, soglia dell'aggancio, rumore additivo. */
@RunWith(AndroidJUnit4::class)
class StudioTest {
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

    @Test fun burntEdges() { val c = 0xFF80A0C0.toInt(); val b = hard.with(P.HARDNESS, 1f)
        line(b, 200f, c); line(b.with(P.BURN, 1f), 400f, c); line(b.with(P.BURN, 1f).with(P.BURN_MODE, Blend.SCREEN.id.toFloat()), 600f, c); val i = image(); near(c, i.getPixel(450, 200)); near(c, i.getPixel(450, 165), 3, "senza, il bordo è uguale")
        near(c, i.getPixel(450, 400), 6, "al centro resta il colore"); val dark = i.getPixel(450, 362); assertTrue("bordo %08X".format(dark), Color.red(dark) < 0x68 && Color.green(dark) < 0x88); val glow = i.getPixel(450, 562); assertTrue("bordo acceso %08X".format(glow), Color.red(glow) > 0x98)
        assertNotNull(wait<Bitmap> { cb -> e.brushPreview(b.with(P.BURN, 1f), 420, 120, c) { cb(it) } }) }

    @Test fun grainBlendsAndTurns() { val b = hard.with(P.GRAIN_DEPTH, 1f).with(P.GRAIN_CONTRAST, 2f).copy(grain = com.enricomika.prodraw.engine.Textures.grains.keys.first { it.isNotEmpty() })
        fun shot(x: Brush): IntArray { line(x, 300f, blue, 120f); val i = image(); e.undo(); idle(); assertEquals("${x.values}: fuori dal tratto", -1, i.getPixel(450, 100)); assertEquals(-1, i.getPixel(450, 450)); return IntArray(300 * 60).also { i.getPixels(it, 0, 300, 250, 270, 300, 60) } }
        val base = shot(b); assertTrue(base.distinct().size > 8); assertArrayEquals(base, shot(b.with(P.GRAIN_BLEND, 1f))); assertFalse("girata", base.contentEquals(shot(b.with(P.GRAIN_ANGLE, 90f)))); assertArrayEquals("intera", base, shot(b.with(P.GRAIN_ANGLE, 0f)))
        val looks = listOf(Blend.OVERLAY, Blend.COLOR_BURN, Blend.SCREEN, Blend.SUBTRACT, Blend.HARD_MIX, Blend.DIVIDE).map { m -> shot(b.with(P.GRAIN_BLEND, m.id.toFloat())).toList() }; assertFalse(looks.any { it == base.toList() }) }

    @Test fun pressureOpensTheTip() { line(hard.with(P.PRESS_ROUND, 1f), 300f) { if (it < 30) 0f else 1f }; val i = image(); fun tall(x: Int) = (200..400).count { i.getPixel(x, it) != -1 }
        assertTrue("${tall(250)} ${tall(650)}", tall(250) > 70 && tall(650) < 20)
        // Il bagnato raccoglie il colore con la stessa punta con cui lo lascia.
        line(hard.with(P.PRESS_ROUND, 1f).with(P.WET, 1f), 700f) { 1f }; val w = image(); assertTrue((600..800).count { w.getPixel(450, it) != -1 } < 20) }

    /** Il pennello con il suo materiale lo lascia nel livello apposito, sopra a quello scelto nel pannello. */
    @Test fun ownMaterial() {
        val t = android.graphics.SurfaceTexture(false).apply { setDefaultBufferSize(500, 500) }
        try { e.attachSurface(android.view.Surface(t), 500, 500); e.setModel(Solids.SPHERE.mesh()); val cam = Cam(0f, 0f); e.setCam(cam); idle(); fun spot(x: Float) = cam.strike(Solids.SPHERE.mesh(), x, 250f, 500, 500) != null
            assertTrue(spot(250f))
            fun draw(b: Brush) { e.strokeBegin(Tool.BRUSH, b, 60f, 1f, red, true, 0f, Pt(200f, 250f, 1f)); e.strokeMove((1..20).map { Pt(200f + it * 5, 250f, 1f, t = it * 8L) }, null); e.strokeEnd(); idle() }
            fun tones(k: Int): List<Int> { val l = doc.layers.last { it.material }; return l.tiles.filterNotNull().flatMap { x -> val r = x.raw(); (0 until r.size / 4).filter { r[it * 4 + 3] == (-1).toByte() }.map { r[it * 4 + k].toInt() and 255 } } }
            e.finishPaint = null; draw(hard); assertTrue(doc.layers.none { it.material }); draw(hard.with(P.MATTER, 1f).with(P.METAL, .8f).with(P.ROUGH, .4f)); assertEquals(1, doc.layers.count { it.material }); assertTrue(tones(0).isNotEmpty()); assertTrue(tones(0).all { abs(it - 204) <= 1 }); assertTrue(tones(1).all { abs(it - 102) <= 1 })
            e.undo(); idle(); assertTrue("annulla toglie insieme colore e materiale", doc.layers.none { it.material }); val g = com.enricomika.prodraw.engine.Textures.grains.keys.first { it.isNotEmpty() }
            draw(hard.with(P.MATTER, 1f).with(P.METAL, 1f).with(P.ROUGH, 1f).with(P.ROUGH_GRAIN, 1f).copy(sheen = g)); assertTrue("la grana non tocca il metallo: ${tones(0).groupingBy { it }.eachCount().toSortedMap()}", tones(0).all { it >= 254 }); assertTrue("${tones(1).distinct().size}", tones(1).distinct().size > 6); val joint = tones(1); e.undo(); idle()
            // Separate: ognuno la sua grana e la sua scala. Uguali danno lo stesso risultato di quando sono unite.
            val other = com.enricomika.prodraw.engine.Textures.grains.keys.last { it.isNotEmpty() && it != g }; val m = hard.with(P.MATTER, 1f).with(P.METAL, 1f).with(P.ROUGH, 1f).with(P.ROUGH_GRAIN, 1f).copy(sheen = g).split(true)
            fun both(b: Brush): Pair<List<Int>, List<Int>> { draw(b); val x = tones(0) to tones(1); e.undo(); idle(); return x }
            assertEquals(joint, both(m).second); val two = both(m.with(P.METAL_GRAIN, 1f).copy(burr = other)); assertTrue(two.first.distinct().size > 6 && two.second.distinct().size > 6); assertEquals("il metallo ha la prima", joint, two.first); assertNotEquals("la ruvidità la seconda", joint, two.second); assertNotEquals("e la sua scala", joint, both(m.with(P.ROUGH_SCALE, .3f)).second); assertEquals(joint, both(m.with(P.MATTER_SCALE, .3f)).second)
            draw(hard.with(P.MATTER, 1f).with(P.METAL, 1f).with(P.ROUGH, 1f))
            // Sul livello di materiale vale quello del pennello, non il colore passato.
            e.touch { d -> d.copy(activeId = d.layers.last { it.material }.id) }; idle(); draw(hard.with(P.MATTER, 1f).with(P.METAL, 0f).with(P.ROUGH, .2f)); assertTrue(tones(0).any { it == 0 } && tones(1).any { abs(it - 51) <= 1 }); assertEquals(1, doc.layers.count { it.material })
        } finally { e.setModel(null); e.detachSurface(); idle() } }

    @Test fun authorSignatureAndResetPoint() { val was = ed.author; val sig = ed.signature
        try { ui { ed.authorIs("Zoë Prova"); ed.sign(Signature(listOf(floatArrayOf(0f, 0f, .5f, 1f, .4f, .8f, 2f, 0f, .4f)))) }; var b = ed.newBrush(); assertEquals("Zoë Prova", b.author); assertTrue(b.made > 0); b = ed.signBrush(b); assertNotNull(ed.signImage(b.sign))
            b = b.copy(back = b).with(P.SPACING, .9f); assertNotEquals(b.back!!.look, b.look); assertEquals(b.back!!.look, b.with(P.SPACING, b.back!![P.SPACING]).look.copy(values = b.back!!.values)); val r = Settings.brush(Settings.json(b)); assertEquals(b, r)
            // Un'immagine come firma viaggia nel file; il punto di ripristino resta a casa.
            val png = ByteArrayOutputStream().also { Bitmap.createBitmap(8, 4, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray(); val x = b.copy(sign = "file:tips/x.png", sheen = "file:tips/y.png", burr = "file:tips/z.png"); val f = Import.brushes(Import.export(listOf(x)) { png }, "a").single()
            assertEquals("Zoë Prova", f.brush.author); assertEquals(b.made, f.brush.made); assertNull(f.brush.back); assertArrayEquals(png, f.sign!!.png); assertArrayEquals(png, f.sheen!!.png); assertArrayEquals(png, f.burr!!.png); assertEquals("", f.brush.burr); assertEquals(x.burr, Settings.brush(Settings.json(x)).burr); assertEquals("", f.brush.sign)
            ui { ed.saveBrush(b) }; assertEquals(b, Settings(app).brushes.first { it.id == b.id }); ui { ed.removeBrush(b); ed.shred(listOf(b)) }; assertTrue(Settings(app).brushes.none { it.id == b.id })
        } finally { ui { ed.authorIs(was); ed.sign(sig) } } }

    @Test fun pdfQuality() { e.fillStart(500f, 500f, 0xFF3060A0.toInt(), .2f); e.fillEnd(true); for (i in 0..9) line(hard.with(P.GRAIN_DEPTH, 1f).copy(grain = com.enricomika.prodraw.engine.Textures.grains.keys.first { it.isNotEmpty() }), 60f + i * 95, if (i % 2 == 0) red else green, 60f); val img = image()
        val f = PdfQuality.entries.map { q -> File(dir, "q$q.pdf").also { o -> o.outputStream().use { Export.write(Format.PDF, doc, img, it, pdf = q) } } }; val n = f.map { it.length() }; println("PDF: $n"); assertTrue("$n", n[0] < n[1] && n[1] < n[2])
        for (x in f) android.graphics.pdf.PdfRenderer(android.os.ParcelFileDescriptor.open(x, android.os.ParcelFileDescriptor.MODE_READ_ONLY)).use { r -> r.openPage(0).use { p -> assertEquals(240, p.width); val b = Bitmap.createBitmap(1000, 1000, Bitmap.Config.ARGB_8888); p.render(b, null, null, 1); near(0xFF3060A0.toInt(), b.getPixel(40, 500), 6, x.name) } }
        assertEquals(PdfQuality.BEST, Prefs().pdf); ui { ed.prefs = ed.prefs.copy(pdf = PdfQuality.GOOD, dither = false) }; val s = Settings(app).prefs; assertEquals(PdfQuality.GOOD, s.pdf); assertFalse(s.dither) }

    private fun fingers(a: Int, t: Long, n: Int) { val m = MotionEvent.obtain(t0, t0 + t, a, n, Array(n) { i -> MotionEvent.PointerProperties().apply { id = i; toolType = MotionEvent.TOOL_TYPE_FINGER } }, Array(n) { i -> MotionEvent.PointerCoords().apply { x = 400f + i * 150; y = 500f; pressure = .5f; touchMajor = 5f; size = .1f } }, 0, 0, 1f, 1f, 0, 0, 0x1002, 0); ui { tc.onTouch(m) }; m.recycle() }
    @Test fun heldUndoHasItsPace() { SystemClock.sleep(600) // il palmo si ignora per un po' dopo la penna
        fun held(rate: Float, wait: Float): Int { for (i in 0..11) stroke(100f, 100f + i * 60, 300f, 100f + i * 60, red); ui { ed.prefs = ed.prefs.copy(undoRate = rate, undoWait = wait) }; t0 = SystemClock.uptimeMillis(); fingers(MotionEvent.ACTION_DOWN, 0, 1); fingers(MotionEvent.ACTION_POINTER_DOWN or (1 shl 8), 10, 2); SystemClock.sleep(1000); fingers(MotionEvent.ACTION_POINTER_UP or (1 shl 8), 1010, 2); fingers(MotionEvent.ACTION_UP, 1020, 1); idle()
            val i = image(); val left = (0..11).count { i.getPixel(200, 100 + it * 60) != -1 }; while (e.state.value.canUndo) { e.undo(); idle() }; return 12 - left }
        val fast = held(20f, .25f); val slow = held(2f, .25f); val late = held(20f, 1.5f); assertTrue("$fast $slow $late", fast >= 7 && slow in 1..3 && late == 0) }

    @Test fun snapOnlyWhenSlow() { stroke(620f, 200f, 720f, 200f, red); val o = doc.extent(doc.active); ui { e.addLayer() }; idle(); stroke(200f, 600f, 300f, 600f, blue, 260f); val mine = doc.extent(doc.active); val gap = (o.l - mine.l).toFloat()
        fun drag(speed: Float): Pair<Float, Float> { ui { ed.prefs = ed.prefs.copy(snap = true, snapReach = 12f, snapSpeed = speed); ed.startTransform() }; until("trasforma") { ed.mode == Mode.TRANSFORM }; SystemClock.sleep(400); var c = V(0f, 0f); ui { c = ed.box!!.center + V(0f, 5f); ed.toolDown(c, c, true) }; val was = ed.box!!.center
            for (i in 1..8) { SystemClock.sleep(30); ui { val p = c + V(gap - 7f, -200f) * (i / 8f); ed.toolMove(p, p) } }; val rush = ed.box!!.center.x - was.x; SystemClock.sleep(400); ins.waitForIdleSync(); val still = ed.box!!.center.x - was.x; ui { ed.toolUp(c, c, false); ed.endTransform(false) }; idle(); return rush to still }
        val always = drag(Prefs.SNAP_ALWAYS); assertEquals(gap, always.first, .01f); val slow = drag(50f); assertEquals("di corsa non trattiene", gap - 7f, slow.first, .01f); assertEquals("fermandosi sì", gap, slow.second, .01f) }

    @Test fun additiveNoise() { e.fillStart(500f, 500f, 0xFF606060.toInt(), .2f); e.fillEnd(true); idle(); fun run(mode: Int, add: Float): List<Int> { assertTrue(wait { e.filterStart(Filter.NOISE, it) }); e.filterUpdate(floatArrayOf(.6f, 6f, 5f, 0f, 0f, add), mode, null); e.filterEnd(true); idle(); val b = image(); e.undo(); idle(); return IntArray(40_000).also { b.getPixels(it, 0, 200, 300, 300, 200, 200) }.map { Color.green(it) } }
        val all = (0..3).map { m -> val a = run(m, 0f); val b = run(m, 1f); assertTrue("modo $m: ${a.min()} ${a.max()}", a.min() < 0x5C); assertTrue("modo $m solo luce: ${b.min()}", b.min() >= 0x5F && b.max() > 0x80); a }; assertEquals(4, all.distinct().size) }

    @Test fun colorsComeOff() { try { ui { ed.panel = Panel.COLOR }; assertTrue(ed.colorShown); ui { ed.freeColor(120f to 200f) }; assertNull(ed.panel); assertTrue(ed.colorShown && ed.prefs.colorFree); assertEquals(120f to 200f, Settings(app).colorSpot)
            // Disegnando resta aperta; il pulsante la nasconde e la rimostra.
            send(D, 0, 300f, 300f); send(M, 20, 500f, 300f); send(U, 40, 500f, 300f); idle(); assertTrue(ed.colorShown); ui { ed.toggleColor() }; assertFalse(ed.colorShown); ui { ed.toggleColor(); ed.panel = Panel.LAYERS }; assertTrue(ed.colorShown); ui { ed.dockColor() }; assertEquals(Panel.COLOR, ed.panel); assertFalse(Settings(app).prefs.colorFree); ui { ed.toggleColor() }; assertNull(ed.panel) } finally { Settings(app).colorSpot = null } }
}
