package com.enricomika.prodraw

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.enricomika.prodraw.brush.Brush
import com.enricomika.prodraw.brush.P
import com.enricomika.prodraw.engine.*
import com.enricomika.prodraw.io.*
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Le funzioni della 0.20: lettere ritoccate una per una, pesi, Ombra, i modi del disturbo, tavolozza unica nelle GIF, pittura attraverso, miniature girate. */
@RunWith(AndroidJUnit4::class)
class FineTest {
    private val ins = InstrumentationRegistry.getInstrumentation(); private val app = ins.targetContext.applicationContext as App; private val e get() = app.engine
    private lateinit var ed: Editor; private lateinit var was: Prefs
    private val doc get() = e.state.value.doc!!; private val dir get() = File(app.cacheDir, "prova").apply { mkdirs() }
    private val red = 0xFFFF0000.toInt(); private val blue = 0xFF0000FF.toInt(); private val green = 0xFF00FF00.toInt()
    private val hard = Brush("t", "t", "t", values = mapOf(P.STREAMLINE to 0f, P.SPACING to .1f, P.PRESS_SIZE to 0f))
    private fun ui(f: () -> Unit) = ins.runOnMainSync(f)
    private fun <T> wait(f: ((T) -> Unit) -> Unit): T { var r: T? = null; val l = CountDownLatch(1); f { r = it; l.countDown() }; assertTrue("scaduto", l.await(60, TimeUnit.SECONDS)); @Suppress("UNCHECKED_CAST") return r as T }
    private fun idle() { wait<Unit> { c -> e.whenIdle { c(Unit) } }; ins.waitForIdleSync() }
    private fun image(): Bitmap = wait { cb -> e.render(true) { b, _ -> cb(b) } }
    private fun near(want: Int, got: Int, tol: Int = 3, why: String = "") = assertTrue("$why atteso %08X, trovato %08X".format(want, got), listOf(0, 8, 16, 24).all { abs((want ushr it and 255) - (got ushr it and 255)) <= tol })
    private fun until(why: String, f: () -> Boolean) { val end = SystemClock.uptimeMillis() + 60000; while (!f()) { assertTrue(why, SystemClock.uptimeMillis() < end); SystemClock.sleep(50) }; idle() }

    @Before fun open() { ui { ed = Editor(app); was = ed.prefs; ed.prefs = Prefs(penSeen = true); ed.resized(800, 800, 0f, 0f); ed.create(600, 600, 300, -1) }; idle() }
    @After fun shut() { val id = ed.openId; ui { ed.prefs = was; if (id != null) ed.close() }; until("si chiude") { ed.openId == null }; if (id != null) app.store.delete(id) }

    // ---- testo ----
    private val page = Doc.blank(600, 400)
    /** La copertura del testo su un foglio, per pixel. */
    private fun ink(s: TextSpec): Array<IntArray> { val o = Array<IntArray>(400) { IntArray(600) }; TextArt.tiles(page, s, app.engine.fonts.face(s.font)).forEachIndexed { i, t -> if (t != null) { val q = page.tileRect(i); val b = t.raw(); for (y in 0 until q.h) for (x in 0 until q.w) o[q.t + y][q.l + x] = b[(y * q.w + x) * 4 + 3].toInt() and 255 } }; return o }
    private fun Array<IntArray>.sum() = sumOf { r -> r.sumOf { it.toLong() } }
    private fun Array<IntArray>.box(): IntArray { val ys = indices.filter { y -> this[y].any { it > 60 } }; val xs = (0 until 600).filter { x -> any { it[x] > 60 } }; return intArrayOf(xs.first(), ys.first(), xs.last(), ys.last()) }
    private fun at(t: String) = TextSpec(t, size = 90f, m = listOf(1f, 0f, 0f, 1f, 60f, 90f))

    @Test fun lettersAreTuned() { val a = at("HHH"); val b0 = ink(a).box()
        assertTrue("maiuscolo", ink(at("Aé ß").copy(caps = true)).contentDeepEquals(ink(at("AÉ SS")))); assertEquals("il testo resta scritto com'era", "Aé ß", at("Aé ß").copy(caps = true).text)
        val k = ink(a.kerned(0..0, .5f)).box(); assertEquals(b0[0], k[0]); assertTrue("${k[2]} e ${b0[2]}", abs(k[2] - b0[2] - 45) <= 1); assertEquals("dopo l'ultima lettera non si allarga niente", b0[2], ink(a.kerned(2..2, .5f)).box()[2])
        val r = ink(a.raised(1..1, .4f)).box(); assertTrue("${r[1]} e ${b0[1]}", abs(b0[1] - r[1] - 36) <= 1); assertEquals(b0[3], r[3]); assertTrue("alzarne una non ne sposta le altre", abs(b0[2] - r[2]) <= 1)
        for (al in 0..3) assertTrue("allineamento $al", ink(a.copy(text = "HH H\nH", align = al).kerned(0..0, .3f)).sum() > 1000)
        val v = a.copy(vertical = true); val v0 = ink(v).box(); val v1 = ink(v.kerned(0..0, .5f)).box(); assertTrue("in verticale si allontana in basso", abs(v1[3] - v0[3] - 45) <= 1)
        val av = at("HAVE"); assertTrue("A e V restano vicine come vuole il carattere", abs(ink(av).box()[2] - ink(av.raised(1..1, .01f)).box()[2]) <= 1); assertTrue(ink(at("שלום").kerned(1..1, .5f)).sum() > 0) }

    @Test fun weightsAreReal() { val w = e.fonts.weights("sans"); assertTrue("$w", 400 in w && w.any { it >= 600 }); var last = 0L; for (x in w) { val s = ink(at("Peso").copy(weight = x)).sum(); assertTrue("$x in $w", s > last); last = s }
        assertTrue("chi non sceglie un peso resta com'era", ink(at("Peso").copy(bold = true)).contentDeepEquals(ink(at("Peso").copy(weight = 700)))) }

    @Test fun textTuningIsSaved() { val s = at("Ciao").copy(caps = true, weight = 300).kerned(1..1, .25f).raised(0..2, -.5f); e.addText(s) {}; idle(); val id = app.store.newId(); app.store.save(id, "a", doc, Guide(), null); assertEquals(s, app.store.load(id).doc.layers.first { it.text != null }.text); app.store.delete(id) }

    // ---- fusione ----
    @Test fun shadeDarkensWithoutChangingHue() { fun on(c: Int): Int { e.selectAll(); e.fillLayer(0xFFC86432.toInt()); e.selectNone(); e.addLayer(); e.selectAll(); e.fillLayer(c); e.selectNone(); idle(); val top = doc.activeId; e.edit { it.update(top) { l -> l.copy(blend = Blend.SHADE) } }; idle(); return image().getPixel(300, 300) }
        val p = on(0xFF323232.toInt()); assertTrue("più scuro %08X".format(p), Color.red(p) < 120); assertEquals("stessa tinta", 200f / 100, Color.red(p).toFloat() / Color.green(p), .08f); assertEquals(200f / 50, Color.red(p).toFloat() / Color.blue(p), .25f); assertEquals(50f, Color.red(p) * .3f + Color.green(p) * .59f + Color.blue(p) * .11f, 2f)
        near(0xFFC86432.toInt(), on(0xFFF0F0F0.toInt()), 2, "un livello più chiaro non cambia niente")
        val f = File(dir, "o.ora"); val img = image(); f.outputStream().use { Export.write(Format.ORA, doc, img, it) }; val o = f.inputStream().use { Export.readOra(it) }; assertTrue(o.layers.any { it.blend == Blend.SHADE }); assertEquals(Blend.entries.toSet(), Blend.menu.toSet()); assertEquals(Blend.SHADE, Blend.menu[Blend.menu.indexOf(Blend.DARKEN) + 1]) }

    // ---- effetti ----
    private fun scene() { e.selectAll(); e.fillLayer(0xFF808080.toInt()); e.selectNone(); e.strokeBegin(Tool.BRUSH, hard, 120f, 1f, red, true, 0f, Pt(300f, 60f, 1f)); e.strokeMove((1..20).map { Pt(300f, 60f + it * 24, 1f) }, null); e.strokeEnd(); idle() }
    private fun fx(f: Filter, mode: Int, vararg k: Pair<String, Float>): Bitmap { ui { ed.startFilter(f) }; idle(); ui { ed.chooseFilterMode(mode); for ((n, v) in k) ed.knob(f.knobs.indexOfFirst { it.raw == n && it.inMode(mode) }.also { assertTrue(n, it >= 0) }, v) }; idle(); return image().also { ui { ed.leaveMode() }; idle()} }
    private fun diff(a: Bitmap, b: Bitmap): Int { var n = 0; for (y in 0 until 600 step 3) for (x in 0 until 600 step 3) if (listOf(0, 8, 16).any { abs((a.getPixel(x, y) ushr it and 255) - (b.getPixel(x, y) ushr it and 255)) > 12 }) n++; return n }
    private fun fresh(f: () -> Bitmap): Bitmap { val b = f(); ui { e.undo() }; idle(); return b }

    @Test fun glitchHasFiveModes() { scene(); val a = image(); val z = "Intensità" to 0f; val f = Filter.GLITCH; assertEquals(5, f.modes.size)
        for (m in 1..4) { assertEquals("a zero il modo $m non fa niente", 0, diff(a, fresh { fx(f, m, z) })); assertTrue("il modo $m si vede", diff(a, fresh { fx(f, m, "Intensità" to 1f) }) > 100); assertEquals("Intensità", f.knobs[f.main(m)].raw) }
        assertEquals("Spostamento", f.knobs[f.main(0)].raw); assertTrue(diff(a, fresh { fx(f, 0) }) > 100)
        assertEquals("l'onda vuole ampiezza e frequenza", 0, diff(a, fresh { fx(f, 2, "Intensità" to 1f, "Frequenza" to 0f) })); assertEquals("il segnale vuole una quantità", 0, diff(a, fresh { fx(f, 3, "Intensità" to 1f, "Quantità" to 0f) }))
        // Solo il rosso si sposta: a destra e in basso della riga compare, a sinistra manca.
        val d = fresh { fx(f, 4, "Intensità" to 1f, "Rosso" to 40f, "Verde" to 0f, "Blu" to 0f) }; assertTrue("%08X".format(d.getPixel(380, 300)), Color.red(d.getPixel(380, 300)) > 240 && Color.green(d.getPixel(380, 300)) in 90..140); assertTrue("%08X".format(d.getPixel(245, 300)), Color.red(d.getPixel(245, 300)) < 140) }

    @Test fun halftoneAndBloomHaveTheirNewWays() { scene(); val h = fresh { fx(Filter.HALFTONE, 2, "Punto" to 16f) }; val seen = (0 until 60).map { h.getPixel(280 + it % 40, 290 + it / 2) }; assertTrue("il rosso resta sotto i punti", seen.all { Color.red(it) > 90 && Color.green(it) < 60 }); assertTrue("e i punti si vedono", h.let { b -> (0 until 100).map { Color.green(b.getPixel(60 + it, 300)) }.let { it.max() - it.min() > 40 } })
        fun glow(k: Float) = fresh { fx(Filter.BLOOM, 0, "Soglia" to 0f, "Intensità" to .5f, "Bruciatura" to k) }.getPixel(100, 300)
        val a = Color.red(glow(0f)); val b = Color.red(glow(1f)); assertTrue("$a e $b", b > a + 15) }

    // ---- GIF ----
    @Test fun gifCanShareOnePalette() { val w = 120; val h = 90; val shots = (0 until 4).map { k -> Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply { for (y in 0 until h) for (x in 0 until w) setPixel(x, y, Color.rgb(x * 2, y * 2, k * 60)) } }
        fun make(shared: Boolean): ByteArray { val o = ByteArrayOutputStream(); Gif(o, 10, true, true, if (shared) File(dir, "coda") else null).use { g -> shots.forEach { g.add(it) }; g.finish() }; return o.toByteArray() }
        val a = make(false); val b = make(true); assertFalse(File(dir, "coda").exists()); assertEquals("tavolozza comune", 0xF7, b[10].toInt() and 255); assertTrue("${b.size} e ${a.size}", b.size < a.size)
        val f = File(dir, "s.gif").apply { writeBytes(b) }; assertTrue(ImageDecoder.decodeDrawable(ImageDecoder.createSource(f)) is AnimatedImageDrawable); val r = BitmapFactory.decodeFile(f.path); near(shots[0].getPixel(60, 45), r.getPixel(60, 45), 40)
        val half = Bitmap.createBitmap(40, 40, Bitmap.Config.ARGB_8888).apply { eraseColor(0x66FF0000) }; fun clear(at: Int) = ByteArrayOutputStream().let { o -> Gif(o, 10, true, solid = at).run { add(half); finish() }; Color.alpha(BitmapFactory.decodeByteArray(o.toByteArray(), 0, o.size()).getPixel(20, 20)) == 0 }
        assertTrue(clear(128)); assertFalse(clear(50)) }

    // ---- galleria e time-lapse ----
    @Test fun thumbnailsTurnAndLapseQualityStays() { val id = ed.openId!!; scene(); ui { ed.close() }; until("si chiude") { ed.openId == null }; assertEquals(0, app.store.list().first { it.id == id }.turn); app.store.turn(id, 1); ui { ed.open(id) }; until("si apre") { ed.openId == id && e.state.value.doc != null }
        ui { ed.chooseLapse(LapseQuality.BEST) }; assertEquals(LapseQuality.BEST, ed.lapseQuality); scene(); ui { ed.close() }; until("si chiude") { ed.openId == null }; val a = app.store.list().first { it.id == id }; assertEquals("salvando resta girata", 1, a.turn)
        val b = BitmapFactory.decodeFile(a.thumb.path); val t = a.face()!!; assertEquals(b.width, t.height); assertEquals(b.getPixel(3, b.height - 4), t.getPixel(3, 3)); app.store.turn(id, 3); assertEquals(0, app.store.list().first { it.id == id }.turn)
        assertEquals("BEST", app.store.load(id).stats.lapse); assertEquals(LapseQuality.GOOD, ed.prefs.lapseQuality); ui { ed.open(id) }; until("si riapre") { ed.openId == id && e.state.value.doc != null }; assertEquals(LapseQuality.BEST, ed.lapseQuality)
        ui { ed.close() }; until("si chiude") { ed.openId == null }; app.store.delete(id); ui { ed.create(300, 200, 300, -1, lapse = LapseQuality.LIGHT) }; until("nuova") { ed.openId != null }; assertEquals(LapseQuality.LIGHT, ed.lapseQuality) }

    // ---- modelli ----
    /** Una sfera dentro un'altra: da fuori quella piccola è tutta coperta. */
    private fun shells(): Mesh { val m = Solids.SPHERE.mesh(); val n = m.idx.size; val small = FloatArray(m.data.size) { if (it % 8 < 3) m.data[it] * .6f else m.data[it] }; return Mesh(m.data + small, m.idx + IntArray(n) { m.idx[it] + m.count }, listOf(Piece("Fuori", 0, n), Piece("Dentro", n, n * 2))) }
    @Test fun paintGoesThrough() { val m = shells(); val cam = Cam(0f, 0f, light = 0); val front = cam.strike(m, 400f, 400f, 800, 800)!!.first; val back = 1 - front
        fun sheet(k: Int) = Doc.blank(256, 256).let { d -> d.copy(layers = d.layers.map { it.copy(id = k * 1000 + 1) }, activeId = k * 1000 + 1) }
        val t = android.graphics.SurfaceTexture(false).apply { setDefaultBufferSize(800, 800) }; e.open(sheet(0).copy(rest = listOf(null, sheet(1)))); e.attachSurface(android.view.Surface(t), 800, 800); e.setModel(m); e.setCam(cam); e.touch { if (back == 0) it else it.turned(back) }; idle()
        fun line() { e.strokeBegin(Tool.BRUSH, hard, 60f, 1f, blue, true, 0f, Pt(300f, 400f, 1f)); e.strokeMove((1..20).map { Pt(300f + it * 10, 400f, 1f, t = it * 8L) }, null); e.strokeEnd(); idle() }
        fun painted(): Int { val b = image(); var n = 0; for (y in 0 until 256 step 2) for (x in 0 until 256 step 2) if (Color.red(b.getPixel(x, y)) < 100) n++; return n }
        try { assertEquals(back, doc.part); line(); assertEquals("coperta non si dipinge", 0, painted()); e.through = true; idle(); assertEquals(setOf(front), doc.unseen(true)); line(); assertTrue("attraverso sì: ${painted()}", painted() > 60)
            e.touch { it.turned(front) }; idle(); assertEquals("l'altra parte non si tocca", 0, painted()) } finally { e.through = false; e.setModel(null); e.setCam(null); e.detachSurface(); idle() } }
}
