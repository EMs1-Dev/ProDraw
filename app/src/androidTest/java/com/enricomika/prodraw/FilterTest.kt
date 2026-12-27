package com.enricomika.prodraw

import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.enricomika.prodraw.brush.Brush
import com.enricomika.prodraw.brush.Defaults
import com.enricomika.prodraw.brush.P
import com.enricomika.prodraw.engine.*
import com.enricomika.prodraw.io.*
import java.io.File
import org.json.JSONObject
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.abs

/** Le funzioni della 0.14: filtri di punta e grana, curve di pressione sul disegno, colori del foglio di prova, più tavolozze insieme. */
@RunWith(AndroidJUnit4::class)
class FilterTest {
    private val ins = InstrumentationRegistry.getInstrumentation(); private val app = ins.targetContext.applicationContext as App; private val e get() = app.engine
    private lateinit var ed: Editor; private lateinit var pal: List<Palette>
    private val tip = File(app.filesDir, "tips/prova-filtro.png")
    private val red = 0xFFFF0000.toInt(); private val blue = 0xFF0000FF.toInt(); private val green = 0xFF00FF00.toInt()
    private val plain = Brush("t", "t", "t", values = mapOf(P.STREAMLINE to 0f, P.SPACING to .1f))
    private fun ui(f: () -> Unit) = ins.runOnMainSync(f)
    private fun <T> wait(f: ((T) -> Unit) -> Unit): T { var r: T? = null; val l = CountDownLatch(1); f { r = it; l.countDown() }; assertTrue("scaduto", l.await(60, TimeUnit.SECONDS)); @Suppress("UNCHECKED_CAST") return r as T }
    private fun sheet(b: Brush, d: Float, vararg l: Scrawl, w: Int = 420, h: Int = 120) = wait<Bitmap> { cb -> e.sketch(b, w, h, -1, lines = l.toList(), diameter = d) { cb(it) } }
    private fun line(y: Float, p: Float = 1f, ink: Int? = null) = Scrawl((0..40).map { Pt(20f + it * 9, y, p, t = it * 8L) }, true, true, ink, ink)
    private fun Bitmap.alphas() = IntArray(width * height).also { getPixels(it, 0, width, 0, 0, width, height) }.map { it ushr 24 }

    /** Una scacchiera di quadretti di 16 pixel su 1024. */
    @Before fun open() { ui { ed = Editor(app); pal = ed.palettes }; tip.parentFile!!.mkdirs(); val n = 1024; val px = IntArray(n * n) { i -> if (((i % n) / 16 + (i / n) / 16) % 2 == 0) -1 else 0xFF000000.toInt() }
        tip.outputStream().use { Bitmap.createBitmap(px, n, n, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it) }; e.forgetTip("file:tips/${tip.name}") }
    @After fun shut() { ui { ed.updatePalettes(pal) }; e.forgetTip("file:tips/${tip.name}"); tip.delete() }

    /** Quanta parte del timbro è una via di mezzo tra pieno e vuoto, e quanto varia. */
    private fun greys(b: Brush, d: Float): Pair<Float, Double> { val a = sheet(b, d, Scrawl(listOf(Pt(210f, 60f, 1f)), true)).let { m -> val k = (d * .3f).toInt(); (60 - k..60 + k).flatMap { y -> (210 - k..210 + k).map { x -> Color.alpha(m.getPixel(x, y)) } } }
        val m = a.average(); return a.count { it in 24..231 } / a.size.toFloat() to Math.sqrt(a.sumOf { (it - m) * (it - m) } / a.size) }

    @Test fun tipFilterChoosesHowDetailsSurvive() { val b = plain.copy(shape = "file:tips/${tip.name}")
        // Rimpicciolita quindici volte la scacchiera è più fitta dei pixel: solo il filtro netto la lascia in bianco e nero.
        val (g0, v0) = greys(b, 68f); val (g1, v1) = greys(b.with(P.SHAPE_FILTER, 1f), 68f); val (g2, v2) = greys(b.with(P.SHAPE_FILTER, 2f), 68f)
        assertTrue("morbido $g0 $v0, nitido $g1 $v1, netto $g2 $v2", g0 > .9f && g2 < .02f && v0 < v1 && v1 < v2) }

    @Test fun grainFilterChoosesHowDetailsSurvive() { val b = plain.copy(grain = "file:tips/${tip.name}").with(P.GRAIN_DEPTH, 1f).with(P.GRAIN_SCALE, .13f)
        val (g0, v0) = greys(b, 100f); val (g1, v1) = greys(b.with(P.GRAIN_FILTER, 1f), 100f); val (g2, v2) = greys(b.with(P.GRAIN_FILTER, 2f), 100f)
        assertTrue("morbido $g0 $v0, nitido $g1 $v1, netto $g2 $v2", g0 > .9f && g2 < .02f && v0 < v1 && v1 < v2) }

    @Test fun softIsTheFilterOfEveryBrush() { for (id in listOf("matita-6b", "spugna", "bagnato")) { val b = Defaults.brushes.first { it.id == id }; val a = sheet(b, 40f, line(60f)); assertTrue(id, a.alphas().any { it > 60 }); assertTrue("$id: chi non sceglie un filtro ha quello morbido", a.sameAs(sheet(b.with(P.SHAPE_FILTER, 0f).with(P.GRAIN_FILTER, 0f), 40f, line(60f)))) } }

    @Test fun curvesShapeTheStroke() { val b = plain.with(P.PRESS_SIZE, 1f); fun tall(x: Brush) = sheet(x, 60f, line(60f, .5f)).let { m -> (0 until 120).count { Color.alpha(m.getPixel(200, it)) > 128 } }
        assertEquals(30, tall(b), 3); assertEquals(12, tall(b.bend(P.PRESS_SIZE, listOf(0f to 0f, .5f to .2f, 1f to 1f))), 3); assertEquals(54, tall(b.bend(P.PRESS_SIZE, listOf(0f to 0f, .5f to .9f, 1f to 1f))), 3) }
    private fun assertEquals(want: Int, got: Int, tol: Int) = assertTrue("atteso $want, trovato $got", abs(want - got) <= tol)

    @Test fun everyTrialStrokeKeepsItsColour() { val m = sheet(plain, 20f, line(20f, ink = red), line(60f, ink = blue), line(100f)); assertEquals(red, m.getPixel(200, 20)); assertEquals(blue, m.getPixel(200, 60)); assertEquals("chi non ne ha uno prende quello del foglio", -1, m.getPixel(200, 100))
        // Un pennello bagnato porta il colore scelto sul foglio, e due tinte si mescolano dove si incontrano.
        val wet = plain.with(P.WET, 1f).with(P.DILUTION, .2f); val c = sheet(wet, 30f, line(60f, ink = red)).getPixel(200, 60); assertTrue("%08X".format(c), Color.red(c) > 150 && Color.green(c) < 90) }

    @Test fun curvesAreSavedAndCleaned() { val b = plain; val low = listOf(0f to 0f, .5f to .1f, 1f to 1f); val c = b.bend(P.PRESS_SIZE, low).bend(P.PRESS_HUE, listOf(0f to 1f, 1f to 0f)); assertEquals(c.curves, Settings.brush(JSONObject(Settings.json(c).toString())).curves)
        assertTrue(Settings.brush(Settings.json(b)).curves.isEmpty())
        val bad = Settings.json(b).put("curves", JSONObject("""{"PRESS_SIZE":[0.5],"PRESS_OPACITY":[1,2,0,-3,0.5,0.5],"ANGLE":[0,0,1,1]}""")); assertEquals(mapOf(P.PRESS_OPACITY to listOf(0f to 0f, .5f to .5f, 1f to 1f)), Settings.brush(bad).curves) }

    private fun read(p: com.enricomika.prodraw.ui.Parcel) = p.make().readBytes()
    @Test fun palettesLeaveTogether() { val l = listOf(Palette("Mare", listOf(red, blue)), Palette("Bosco", listOf(green)), Palette("", listOf(red))); val p = ed.bundle(l.take(2), null); assertEquals("2 tavolozze.ase", p.name); assertEquals(l.take(2), Import.palettes(read(p), p.name) { 0 })
        assertEquals("Mare.ase", ed.bundle(l.take(1), null).name); assertEquals("Tavolozza.ase", ed.bundle(l.takeLast(1), null).name)
        ui { ed.updatePalettes(l); ed.movePalettes(setOf(0, 1), 3) }; assertEquals(listOf("", "Mare", "Bosco"), ed.palettes.map { it.name })
        var f: File? = null; ui { ed.exportPalettes(l.take(2)) { o, _ -> f = o } }; val end = SystemClock.uptimeMillis() + 10000; while (f == null && SystemClock.uptimeMillis() < end) SystemClock.sleep(50); assertEquals("2 tavolozze.ase", f!!.name)
        ui { ed.updatePalettes(emptyList()); ed.importPalettes(listOf(Uri.fromFile(f))) }; while (ed.palettes.size < 2 && SystemClock.uptimeMillis() < end) SystemClock.sleep(50); assertEquals(l.take(2).map { it.colors }, ed.palettes.map { it.colors }) }
}
