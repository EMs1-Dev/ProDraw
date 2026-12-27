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

/** Le funzioni della 0.12: grana che scorre, estremità dal vivo, soglia, luce, limiti, file da trascinare fuori. */
@RunWith(AndroidJUnit4::class)
class DetailTest {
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

    private fun px(b: Bitmap) = IntArray(b.width * b.height).also { b.getPixels(it, 0, b.width, 0, 0, b.width, b.height) }
    private fun clean() { e.clearLayer(); idle() }
    /** Quanto è spesso il segno rosso nella colonna [x]. */
    private fun thick(b: Bitmap, x: Int) = (0 until b.height).count { Color.green(b.getPixel(x, it)) < 128 }
    private fun begin(b: Brush, y: Float = 400f, d: Float = 40f, to: Int = 60, tool: Tool = Tool.BRUSH) { e.strokeBegin(tool, b, d, 1f, red, true, 0f, Pt(150f, y, 1f)); for (i in 1..to) { e.strokeMove(listOf(Pt(150f + i * 10, y, 1f, t = i * 8L)), null); if (i % 5 == 0) idle() } }
    private fun drift(a: Bitmap, b: Bitmap): Float { val x = px(a); val y = px(b); var s = 0L; var n = 0; for (i in x.indices) { val d = abs(Color.green(x[i]) - Color.green(y[i])); if (x[i] != -1 || y[i] != -1) { s += d; n++ } }; return s / n.coerceAtLeast(1).toFloat() }

    @Test fun endShowsWhileDrawing() { val b = hard.with(P.TAPER_OUT, .5f); val live = b.with(P.TAPER_LIVE, 1f)
        begin(b); val blunt = image(); assertTrue("di solito è piena fino in fondo ${thick(blunt, 740)}", thick(blunt, 740) > 34); e.strokeEnd(); idle(); val want = image(); clean()
        begin(live); val shown = image(); assertTrue("${thick(shown, 740)}", thick(shown, 740) in 1..12); assertEquals(40f, thick(shown, 300).toFloat(), 2f)
        for (x in 170..745 step 25) assertEquals("in $x", thick(want, x).toFloat(), thick(shown, x).toFloat(), 4f)
        // Aspettando senza muoversi l'immagine non cambia: i timbri provvisori non si accumulano.
        repeat(5) { e.requestFrame(); idle() }; assertTrue(shown.sameAs(image())); e.strokeEnd(); idle(); assertTrue("il tratto finito è lo stesso", want.sameAs(image()))
        ui { ed.undo() }; idle(); assertEquals("non resta niente", 0, px(image()).count { it != -1 })
        begin(live, to = 1); e.strokeEnd(); idle(); clean(); begin(live); e.strokeCancel(); idle(); assertEquals(0, px(image()).count { it != -1 }) }

    @Test fun endFollowsPredictionAndShapes() { val live = hard.with(P.TAPER_OUT, .5f).with(P.TAPER_LIVE, 1f); begin(live); e.strokeMove(listOf(Pt(760f, 400f, 1f, t = 500)), Pt(790f, 400f, 1f, t = 520)); idle(); val far = image(); assertTrue("arriva al punto previsto", (765..795).any { thick(far, it) > 0 })
        e.strokeReplace(listOf(Pt(200f, 600f, 1f), Pt(500f, 600f, 1f), Pt(800f, 600f, 1f))); idle(); val s = image(); assertEquals("la linea ha preso il posto del tratto", 0, (300..500).sumOf { y -> if (s.getPixel(400, y) != -1) 1L else 0L }.toInt()); assertTrue(thick(s, 500) > 34 && thick(s, 790) < 16); e.strokeCommit(); idle(); assertTrue(s.sameAs(image())) }

    @Test fun slidingGrainMeetsThePaper() { val g = hard.copy(grain = "tela").with(P.GRAIN_DEPTH, 1f).with(P.GRAIN_CONTRAST, 2f).with(P.SPACING, .25f)
        for ((why, k) in listOf("tonda" to g, "schiacciata e girata" to g.with(P.ROUNDNESS, .5f).with(P.ANGLE, 30f))) {
            line(k, 400f); val paper = image(); clean(); val m = k.with(P.GRAIN_MOVING, 1f).with(P.GRAIN_START, 2f); val turned = m.with(P.GRAIN_ANGLE, -k[P.ANGLE])
            line(turned.with(P.GRAIN_FOLLOW, 0f), 400f); val still = image(); clean(); line(turned, 400f); val stuck = image(); clean()
            assertTrue("$why: ${drift(paper, still)}", drift(paper, still) < 6f); assertTrue("$why: ${drift(paper, stuck)}", drift(paper, stuck) > 25f) } }

    @Test fun grainGrowsWithTheBrush() { val g = hard.copy(grain = "tela").with(P.GRAIN_DEPTH, 1f).with(P.GRAIN_CONTRAST, 2f).with(P.GRAIN_ZOOM, 1f).with(P.MIN_SIZE, 1f).with(P.MAX_SIZE, 157f) // a metà cursore: 40 px
        fun same(b: Brush, d: Float): Bitmap { line(b, 400f, d = d); return image().also { clean() } }; val plain = g.with(P.GRAIN_ZOOM, 0f)
        assertTrue(same(g, 40f).sameAs(same(plain, 40f))); assertTrue(drift(same(g, 120f), same(plain.with(P.GRAIN_SCALE, 3f), 120f)) < .5f); assertTrue(drift(same(g, 120f), same(plain, 120f)) > 5f) }

    @Test fun thresholdLeavesNoHalfTones() { val soft = hard.with(P.HARDNESS, 0f); fun tones(b: Brush, t: Tool = Tool.BRUSH): Pair<Int, Int> { begin(b, d = 80f, tool = t); val a = image(); e.strokeEnd(); idle(); val z = image(); assertTrue("come si vedeva", (150..650).all { x -> (340..460).all { y -> a.getPixel(x, y) == z.getPixel(x, y) } }); val p = px(z); return p.count { it != -1 && it != red } to p.count { it == red } }
        val (many, _) = tones(soft); assertTrue(many > 2000); clean(); val (none, low) = tones(soft.with(P.CUT, .2f)); assertEquals(0, none); clean(); val (_, high) = tones(soft.with(P.CUT, .9f)); assertTrue("$low $high", low > high * 1.2 && high > 1000)
        e.fillLayer(red); idle(); val (edge, _) = tones(soft.with(P.CUT, .5f), Tool.ERASER); assertEquals("anche la gomma", 0, edge) }

    @Test fun coloursCanMixLikeLight() { fun mid(b: Brush): Int { clean(); e.fillLayer(red); idle(); e.strokeBegin(Tool.BRUSH, b, 200f, .5f, green, true, 0f, Pt(300f, 500f, 1f)); e.strokeMove((1..20).map { Pt(300f + it * 20, 500f, 1f) }, null); e.strokeEnd(); idle(); return image().getPixel(500, 500) }
        near(0xFF808000.toInt(), mid(hard)); near(0xFFBCBC00.toInt(), mid(hard.with(P.LUMI, 1f)), 4); near(0xFF800000.toInt(), mid(hard.with(P.BLEND, 1f)), 4, "moltiplica"); near(0xFFBC0000.toInt(), mid(hard.with(P.BLEND, 1f).with(P.LUMI, 1f)), 4, "moltiplica in luce")
        clean(); line(hard.with(P.LUMI, 1f), 400f); near(red, image().getPixel(400, 400), 1); val b = image(); assertEquals("fuori dal tratto non cambia niente", -1, b.getPixel(400, 700)) }

    @Test fun smudgeStrengthIsOfTheBrush() { fun pulled(s: Float): Int { clean(); line(hard, 500f, d = 200f); e.strokeBegin(Tool.SMUDGE, hard.with(P.SMEAR, s), 60f, 1f, green, true, 0f, Pt(400f, 500f, 1f)); e.strokeMove((1..60).map { Pt(400f, 500f + it * 6, 1f, t = it * 8L) }, null); e.strokeEnd(); idle(); val b = image(); return (605 until 900).count { Color.green(b.getPixel(400, it)) < 200 } }
        val r = listOf(1f, .7f, .4f, 0f).map(::pulled); assertTrue("$r", r[0] > 250 && r.zipWithNext().all { (a, b) -> a > b + 30 } && r[3] < 80) }

    @Test fun oneStampPreview() { val leaf = Defaults.brushes.first { it.id == "foglie" }.with(P.STAMP, 1f); fun wide(b: Brush): Int { val m = wait<Bitmap> { cb -> e.brushPreview(b, 420, 120, red) { cb(it) } }; val x = (0 until 420).filter { c -> (0 until 120).any { Color.alpha(m.getPixel(c, it)) > 60 } }; return if (x.isEmpty()) 0 else x.last() - x.first() + 1 }
        val one = wide(leaf); assertTrue("$one", one in 20..110); assertTrue(wide(leaf.with(P.STAMP, 0f)) > 250); assertTrue(wide(leaf.with(P.SHOW, .2f)) < one * .6); assertTrue("senza estremità che lo cancellino", wide(hard.with(P.TAPER_IN, 1f).with(P.TAPER_OUT, 1f).with(P.STAMP, 1f)) in 90..100) }

    @Test fun sliderStaysWithinTheLimits() { val was = ed.tools.toMap(); val lib = ed.library; try { val b = ed.newBrush().with(P.PRESS_SIZE, 0f).with(P.HARDNESS, 1f).with(P.MIN_SIZE, 40f).with(P.MAX_SIZE, 40f).with(P.MIN_ALPHA, .2f).with(P.MAX_ALPHA, .6f); ui { ed.saveBrush(b); ed.chooseBrush(b); ed.setCfg(Tool.BRUSH, ed.cfg.copy(opacity = .5f)); ed.chooseColor(0xFF000000.toInt()) }
            send(D, 0, 300f, 400f); for (i in 1..20) send(M, i * 8L, 300f + i * 20, 400f); send(U, 170, 700f, 400f); idle(); near(0xFF999999.toInt(), image().getPixel(500, 400), 3)
        } finally { ui { ed.library.filter { it !in lib }.let { l -> l.forEach(ed::removeBrush); ed.shred(l) }; for ((t, c) in was) ed.setCfg(t, c) } } }

    @Test fun transformCanBeOneStep() { fun run(one: Boolean): Int { clean(); line(hard, 500f); val was = doc; ui { ed.prefs = ed.prefs.copy(oneStep = one); ed.startTransform() }; until("trasforma") { ed.mode == Mode.TRANSFORM }; ui { ed.boxAngle(30f); ed.boxTyped(); ed.boxAngle(60f); ed.boxTyped(); ed.boxAngle(90f); ed.endTransform(true) }; idle(); var n = 0; while (doc !== was && n < 9) { ui { ed.undo() }; idle(); n++ }; return n }
        assertEquals(3, run(false)); assertEquals(1, run(true)); assertTrue("si ricorda", Settings(app).prefs.oneStep) }

    @Test fun brushesAndPalettesLeaveAsFiles() { fun read(p: com.enricomika.prodraw.ui.Parcel) = app.contentResolver.openInputStream(HandOver.offer(app, p.name, p.mime, p.make))!!.use { it.readBytes() }
        val b = Defaults.brushes.take(2); val p = ed.parcel(b, null); assertEquals("2 pennelli.probrush", p.name); assertEquals(b.map { it.values }, Import.brushes(read(p), "x").map { it.brush.values }); assertEquals("Matita HB.probrush", ed.parcel(b.take(1), null).name)
        val c = Palette("Mare/1", listOf(red, blue), names = listOf("", "Mare")); val q = ed.parcel(c, null); assertEquals("Mare1.ase", q.name); val back = Import.palettes(read(q), "x") { 0 }!!.single(); assertEquals(c.colors, back.colors); assertEquals("Mare", back.label(1)) }
}
