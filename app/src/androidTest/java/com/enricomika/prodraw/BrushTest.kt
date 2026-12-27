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

/** Le funzioni della 0.10: colore bagnato, estremità con il dito, contorno del pennello, texture ripetibili, foto dell'autore. */
@RunWith(AndroidJUnit4::class)
class BrushTest {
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

    @Test fun attackDecidesHowMuchPaintStays() { fun left(a: Float): Float { line(wet.with(P.ATTACK, a), 300f, blue); val r = row(image(), 300).map { 255f - Color.red(it) }.average().toFloat(); e.undo(); idle(); return r }
        val l = listOf(0f, .3f, .7f, 1f).map(::left); assertTrue("$l", l[0] < 40 && l[1] > l[0] + 20 && l[2] > l[1] + 40 && l[3] >= l[2] && l[3] > 200) }

    @Test fun blurMeltsWhatIsThere() {
        // Righe verticali nere: dopo la sfocatura restano grigie, e fuori dal tratto intatte.
        for (x in 0 until 12) stroke(200f + x * 40, 200f, 200f + x * 40, 600f, Color.BLACK, 16f)
        fun edge(b: Bitmap, y: Int) = row(b, y).toList().zipWithNext { p, q -> abs(light(p) - light(q)) }.max()
        val was = image(); assertTrue(edge(was, 400) > 100)
        val clear = wet.with(P.DILUTION, 1f).with(P.PULL, 0f).with(P.ATTACK, .3f)
        fun after(x: Brush): Bitmap { e.strokeBegin(Tool.BRUSH, x, 120f, 1f, red, true, 0f, Pt(150f, 400f, 1f)); e.strokeMove((1..60).map { Pt(150f + it * 10, 400f, 1f, t = it * 8L) }, null); e.strokeEnd(); idle(); return image().also { e.undo(); idle() } }
        val soft = after(clear.with(P.BLUR, .9f)); assertTrue("${edge(soft, 400)}", edge(soft, 400) < 40); assertArrayEquals("fuori", row(was, 250), row(soft, 250)); assertTrue(was.sameAs(image()))
        // Con una selezione si scioglie solo lì dentro.
        e.selectPath(android.graphics.Path().apply { addRect(android.graphics.RectF(0f, 0f, 450f, 1000f), android.graphics.Path.Direction.CW) }, Masks.Op.ADD); val half = after(clear.with(P.BLUR, .9f)); e.selectNone(); idle(); assertArrayEquals(row(was, 400, 460, 700), row(half, 400, 460, 700)); assertTrue(row(half, 400, 200, 430).toList().zipWithNext { p, q -> abs(light(p) - light(q)) }.max() < 40)
        // Lo sfumino usa la stessa sfocatura; il bordo della tela non porta dentro niente.
        e.strokeBegin(Tool.SMUDGE, hard.with(P.BLUR, 1f), 160f, .3f, red, true, 0f, Pt(0f, 400f, 1f)); e.strokeMove((1..100).map { Pt(it * 10f, 400f, 1f, t = it * 8L) }, null); e.strokeEnd(); idle(); val s = image(); assertTrue(edge(s, 400) < 60); near(-1, s.getPixel(3, 400), 6, "bordo sinistro") }

    @Test fun gradeHardensTheTip() { val soft = wet.with(P.HARDNESS, 0f).with(P.SPACING, 2f); fun mid(g: Float): Int { line(soft.with(P.GRADE, g), 300f, blue, 160f); val b = image(); e.undo(); idle(); return (220 until 380).count { val r = Color.red(b.getPixel(470, it)); r in 30..225 } }
        val a = mid(0f); val b = mid(1f); assertTrue("$a -> $b", b < a * .6f && b > 0) }

    @Test fun wetJitterChangesEveryStamp() { val b = wet.with(P.SPACING, 1f).with(P.DILUTION, 0f); fun shades(j: Float): Int { line(b.with(P.WET_J, j), 300f, blue, 40f); val i = image(); e.undo(); idle(); return (4 until 14).map { Color.red(i.getPixel(150 + it * 40, 300)) / 12 }.toSet().size }
        assertTrue(shades(0f) <= 2); assertTrue("${shades(1f)}", shades(1f) >= 4) }

    @Test fun fingerTaperAndGrainDepth() { val b = hard.with(P.TOUCH_TAPER, 1f).with(P.TOUCH_OUT, 1f).with(P.TOUCH_IN, 0f)
        fun thick(pen: Boolean): Int { e.strokeBegin(Tool.BRUSH, b, 40f, 1f, red, pen, 0f, Pt(150f, 300f, 1f)); e.strokeMove((1..60).map { Pt(150f + it * 10, 300f, 1f, t = it * 8L) }, null); e.strokeEnd(); idle(); val i = image(); e.undo(); idle(); return (250 until 350).count { Color.green(i.getPixel(725, it)) < 128 } }
        assertTrue("${thick(true)} ${thick(false)}", thick(true) >= 38 && thick(false) < 26)
        val g = hard.with(P.GRAIN_DEPTH, 1f).with(P.GRAIN_CONTRAST, 5f).with(P.PRESS_BLEED, 1f).copy(grain = "carta"); fun holes(p: Float): Int { line(g, 500f, blue) { p }; val r = row(image(), 500).count { Color.red(it) > 60 }; e.undo(); idle(); return r }
        assertEquals("premendo la grana si riempie", 0, holes(1f)); assertTrue("${holes(.1f)}", holes(.1f) > 15) }

    @Test fun everyBrushStillPaints() { for (id in listOf("olio-grezzo", "bagnato", "olio", "spatola")) { val b = Defaults.brushes.first { it.id == id }; val was = image(); line(b, 400f, blue, 120f); val i = image(); assertFalse(id, was.sameAs(i)); assertTrue(id, row(i, 400).count { Color.red(it) < 200 } > 250); e.undo(); idle(); assertTrue(id, was.sameAs(image())) } }

    @Test fun outlinePerBrush() { val b = ed.brush; val keep = ed.library.first { it.id == b.id }
        try { fun with(o: Float) { ui { ed.saveBrush(b.with(P.OUTLINE, o)) } }; ui { ed.prefs = ed.prefs.copy(hover = false, ringColor = false) }
            with(0f); assertEquals(0, ed.ring(false)); assertEquals(1, ed.ring(true)); with(1f); assertEquals(0, ed.ring(true)); with(2f); assertEquals(1, ed.ring(false)); with(3f); assertEquals(2, ed.ring(false))
            fun hover(): V? { val t = SystemClock.uptimeMillis(); val m = MotionEvent.obtain(t, t, MotionEvent.ACTION_HOVER_MOVE, 1, arrayOf(MotionEvent.PointerProperties().apply { id = 9; toolType = MotionEvent.TOOL_TYPE_STYLUS }), arrayOf(MotionEvent.PointerCoords().apply { x = 400f; y = 300f }), 0, 0, 1f, 1f, 0, 0, 0x4002, 0); ui { tc.onHover(m) }; m.recycle(); return ed.hover }
            assertNotNull("il suo contorno si vede anche con quello generale spento", hover()); with(1f); ui { ed.prefs = ed.prefs.copy(hover = true) }; assertNull(hover()) } finally { ui { ed.saveBrush(keep); ed.removeBrush(keep) } } }

    private fun photo(c: Int, w: Int = 500, h: Int = 300) = File(dir, "foto-$c.png").also { f -> Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply { eraseColor(c) }.let { b -> f.outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } } }

    @Test fun authorPhotoTravels() { val keep = ed.myPhoto; val files = ed.library.map { it.id }.toSet()
        try { var n = ""; ui { ed.importFace(android.net.Uri.fromFile(photo(red))) { n = it } }; until("foto") { n.isNotEmpty() }; ui { ed.photoIs(n) }; assertEquals(n, Settings(app).photo)
            val i = ed.image(n)!!; assertEquals(i.width, i.height); near(red, i.getPixel(10, 10), 6)
            // Va sui pennelli firmati e nel loro file, e torna indietro.
            val b = ed.signBrush(hard.copy(id = "foto-prova", name = "Con foto", set = "Personali", custom = true)); assertEquals(n, b.photo); assertTrue(n in b.files); assertEquals(b.photo, Settings.brush(Settings.json(b)).photo); assertEquals(hard.copy(id = "").look, b.copy(id = "").look.copy(custom = false))
            var out: File? = null; ui { ed.exportBrushes(listOf(b, b.copy(id = "foto-due", name = "Due")), "Prova", { f, _ -> out = f }) }; until("file") { out != null }; val copy = File(dir, "p.probrush"); out!!.copyTo(copy, true)
            ui { ed.importBrushes(listOf(android.net.Uri.fromFile(copy))) {} }; until("importati") { ed.library.count { it.id !in files } == 2 }; val got = ed.library.filter { it.id !in files }; assertTrue(got[0].photo.startsWith("file:")); assertEquals("una foto sola per tutti", got[0].photo, got[1].photo); near(red, ed.image(got[0].photo)!!.getPixel(5, 5), 8); ui { got.forEach { ed.removeBrush(it) } }
            // Un disegno nuovo la riceve, la tiene dopo il salvataggio e la può cambiare.
            val old = ed.openId!!; ui { ed.close() }; until("chiuso") { ed.openId == null }; app.store.delete(old); ui { ed.create(400, 400, 300, -1) }; until("foto nel disegno") { ed.portrait != null }; val id = ed.openId!!; assertTrue(app.store.face(id).exists())
            var m = ""; ui { ed.importFace(android.net.Uri.fromFile(photo(blue))) { m = it } }; until("altra") { m.isNotEmpty() }; ui { ed.portrait(m) }; until("cambiata") { ed.portrait?.getPixel(5, 5)?.let { Color.blue(it) > 200 } == true }
            stroke(50f, 50f, 300f, 300f, red); wait<Unit> { c -> ui { ed.save { c(Unit) } } }; assertTrue("il salvataggio non la toglie", app.store.face(id).exists()); ui { ed.close() }; until("chiuso") { ed.openId == null }; assertNull(ed.portrait.takeIf { ed.openId != null })
            ui { ed.open(id) }; until("riaperto") { ed.openId == id && ed.portrait != null }; near(blue, ed.portrait!!.getPixel(5, 5), 8); ui { ed.portrait("") }; until("tolta") { ed.portrait == null }; assertFalse(app.store.face(id).exists())
        } finally { ui { ed.photoIs(keep) } } }

    @Test fun photoBecomesATexture() { val f = File(dir, "stoffa.png"); val r = java.util.Random(4); Bitmap.createBitmap(IntArray(600 * 400) { val v = (it % 600) / 5 + r.nextInt(100); (255 shl 24) or v * 0x10101 }, 600, 400, Bitmap.Config.ARGB_8888).let { b -> f.outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }
        var n = ""; ui { ed.importTip(android.net.Uri.fromFile(f)) { n = it } }; until("importata") { n.isNotEmpty() }; val g = kotlinx.coroutines.runBlocking { ed.fabric(n) }!!; assertEquals(600 to 400, g.w to g.h); assertTrue(g.px[599].toInt() and 255 > 100)
        var m = ""; ui { ed.weave(g, Weave()) { m = it } }; until("tessuta") { m.isNotEmpty() }; val b = ed.image(m)!!; assertEquals(512, b.width)
        val px = IntArray(512 * 512).also { b.getPixels(it, 0, 512, 0, 0, 512, 512) }; assertTrue(Seamless.seam(ByteArray(px.size) { (px[it] and 255).toByte() }, 512) < 1.6f)
        // Usata come grana lascia buchi e pieni.
        line(hard.copy(grain = m).with(P.GRAIN_DEPTH, 1f).with(P.GRAIN_CONTRAST, 3f), 400f, blue); val i = row(image(), 400).map { Color.red(it) }; assertTrue("${i.min()} ${i.max()}", i.min() < 90 && i.max() > 120) }
}
