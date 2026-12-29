package com.enricomika.prodraw

import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.enricomika.prodraw.brush.*
import com.enricomika.prodraw.engine.*
import com.enricomika.prodraw.io.Settings
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Le funzioni della 0.16 viste sui pixel: angoli separati, seconda punta slegata, rese pronte, impronta. */
@RunWith(AndroidJUnit4::class)
class NibTest {
    private val ins = InstrumentationRegistry.getInstrumentation(); private val app get() = ins.targetContext.applicationContext as App; private val e get() = app.engine
    private val plain = Brush("t", "t", "t", values = mapOf(P.STREAMLINE to 0f, P.SPACING to .1f, P.PRESS_SIZE to 0f, P.HARDNESS to 1f))
    private fun <T> wait(f: ((T) -> Unit) -> Unit): T { var r: T? = null; val l = CountDownLatch(1); f { r = it; l.countDown() }; assertTrue("scaduto", l.await(60, TimeUnit.SECONDS)); @Suppress("UNCHECKED_CAST") return r as T }
    private fun sheet(b: Brush, d: Float, vararg l: Scrawl) = wait<Bitmap> { cb -> e.sketch(b, 420, 120, -1, lines = l.toList(), diameter = d) { cb(it) } }
    private fun preview(b: Brush) = wait<Bitmap> { cb -> e.brushPreview(b, 420, 120, -1) { cb(it) } }
    private fun line(lean: Float = 0f, p: Float = 1f) = Scrawl((0..40).map { Pt(20f + it * 9, 60f, p, lean, t = it * 8L) }, true)
    private fun Bitmap.a(x: Int, y: Int) = Color.alpha(getPixel(x, y))
    private fun Bitmap.tall(x: Int) = (0 until height).count { a(x, it) > 60 }

    @Test fun effectsStartApart() { val b = plain.with(P.TILT_SIZE, 1f).with(P.TILT_OPACITY, .8f); val lean = 45 * StrokeBuilder.DEG; val both = sheet(b, 30f, line(lean)); val apart = sheet(b.leanTo(P.TILT_OPACITY, 58f), 30f, line(lean))
        assertEquals("si allargano uguali", both.tall(200).toFloat(), apart.tall(200).toFloat(), 2f); assertTrue(both.tall(200) > 36)
        fun one(x: Brush) = sheet(x, 30f, Scrawl(listOf(Pt(200f, 60f, 1f, lean)), true)).a(200, 60)
        assertTrue("trasparente solo dove è cominciato ${one(b)}", one(b) < 190); assertTrue(one(b.leanTo(P.TILT_OPACITY, 58f)) > 250) }

    @Test fun theSecondTipStaysWide() { val b = plain.copy(dual = plain).with(P.DUAL_MODE, 1f).with(P.DUAL_SIZE, .5f); val free = b.linked(false, 40f)
        assertTrue("slegare non cambia il tratto", sheet(b, 40f, line()).sameAs(sheet(free, 40f, line()))); assertEquals(20f, sheet(free, 40f, line()).tall(200).toFloat(), 3f)
        assertEquals("raddoppiando la prima la seconda cresce", 40f, sheet(b, 80f, line()).tall(200).toFloat(), 3f); assertEquals("o resta com'è", 20f, sheet(free, 80f, line()).tall(200).toFloat(), 3f)
        // Nell'elenco dei pennelli il campione è ridotto: le due punte restano in proporzione.
        val k = b.with(P.MAX_SIZE, 300f).copy(size = 1f); assertEquals(preview(k).tall(210).toFloat(), preview(k.linked(false, 300f)).tall(210).toFloat(), 2f) }

    @Test fun rendersCoverAsPromised() { fun mid(n: String, x: Brush = plain, vararg l: Scrawl = arrayOf(line())) = sheet(renders.first { it.name == n }.put(x), 40f, *l).a(200, 60)
        assertEquals(255 * .3f, mid("Velo leggero").toFloat(), 4f); assertEquals(255 * .6f, mid("Velo medio").toFloat(), 4f); assertTrue(mid("Velo pieno") > 250 && mid("Coprente") > 250); for (sp in listOf(.04f, .1f, .2f)) assertEquals("a strati con $sp", 128f, mid("A strati", plain.with(P.SPACING, sp)).toFloat(), 22f)
        // Avanti e indietro senza staccare.
        val twice = Scrawl((0..80).map { Pt(20f + (if (it <= 40) it else 80 - it) * 9, 60f, 1f, t = it * 8L) }, true); assertEquals("il velo non cresce", 255 * .3f, mid("Velo leggero", plain, twice).toFloat(), 4f); assertTrue("gli strati sì ${mid("A strati", plain, twice)}", mid("A strati", plain, twice) in 170..225) }

    @Test fun theOutlineIsAsWideAsTheMark() { val b = plain.with(P.PRESS_SIZE, .8f).with(P.TILT_SIZE, 1f).with(P.ROUNDNESS, .5f)
        for (p in listOf(.2f, .6f, 1f)) for (lean in listOf(0f, 1.3f)) { val m = sheet(b, 36f, Scrawl(listOf(Pt(200f, 60f, p, lean)), true)); val n = nib(b, 36f, Pt(0f, 0f, p, lean)); assertEquals("larga $p $lean", 2 * n.r, (0 until 420).count { m.a(it, 60) > 100 }.toFloat(), 2.5f); assertEquals("alta $p $lean", 2 * n.r * n.round, (0 until 120).count { m.a(200, it) > 100 }.toFloat(), 2.5f) } }

    @Test fun everythingIsKept() { val b = plain.leanTo(P.TILT_SIZE, 12f).leanTo(P.TILT_SEC, 44f).with(P.DUAL_FREE, 1f).with(P.DUAL_OWN, 77f).copy(dual = plain.leanTo(P.TILT_ROUND, 5f)); val r = Settings.brush(Settings.json(b)); assertEquals(b.leans, r.leans); assertEquals(mapOf(P.TILT_ROUND to 5f), r.dual!!.leans); assertEquals(77f, r[P.DUAL_OWN]); assertTrue(r.on(P.DUAL_FREE))
        assertFalse("chi non ne ha non li scrive", Settings.json(plain).has("leans")); val bad = Settings.json(plain).put("leans", JSONObject("""{"TILT_SIZE":900,"TILT_OPACITY":"x","ANGLE":10,"BOH":3}""")); assertEquals(mapOf(P.TILT_SIZE to 60f), Settings.brush(bad).leans)
        val s = app.settings; val was = s.prefs; try { s.prefs = was.copy(ringFill = true, ringPress = .4f, hoverTune = false, cropSnap = true, pickLayer = true, swatchNames = false); val n = s.prefs; assertTrue(n.ringFill && n.pickLayer && n.cropSnap); assertFalse(n.hoverTune || n.swatchNames); assertEquals(.4f, n.ringPress) } finally { s.prefs = was } }
}
