package com.enricomika.prodraw

import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.enricomika.prodraw.brush.*
import com.enricomika.prodraw.engine.*
import com.enricomika.prodraw.io.Settings
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.abs

/** Le funzioni della 0.15 viste sui pixel: penna inclinata, anteprime, specchi, grana sui modelli, fusioni tra le due punte. */
@RunWith(AndroidJUnit4::class)
class LeanTest {
    private val ins = InstrumentationRegistry.getInstrumentation(); private val app get() = ins.targetContext.applicationContext as App; private val e get() = app.engine
    private val tip = File(ins.targetContext.filesDir, "tips/prova-angolo.png"); private val key = "file:tips/${tip.name}"
    private val errors = java.util.Collections.synchronizedList(ArrayList<String>())
    private val plain = Brush("t", "t", "t", values = mapOf(P.STREAMLINE to 0f, P.SPACING to .1f, P.PRESS_SIZE to 0f, P.HARDNESS to 1f))
    private fun <T> wait(f: ((T) -> Unit) -> Unit): T { var r: T? = null; val l = CountDownLatch(1); f { r = it; l.countDown() }; assertTrue("scaduto $errors", l.await(60, TimeUnit.SECONDS)); @Suppress("UNCHECKED_CAST") return r as T }
    private fun idle() { wait<Unit> { c -> e.whenIdle { c(Unit) } }; ins.waitForIdleSync() }
    private fun sheet(b: Brush, d: Float, vararg l: Scrawl) = wait<Bitmap> { cb -> e.sketch(b, 420, 120, -1, lines = l.toList(), diameter = d) { cb(it) } }
    private fun preview(b: Brush, color: Int = -1) = wait<Bitmap> { cb -> e.sketch(b, 420, 120, color) { cb(it) } }
    private fun spot(x: Float, lean: Float = 0f) = Scrawl(listOf(Pt(x, 60f, 1f, lean)), true)
    private fun line(lean: Float) = Scrawl((0..40).map { Pt(20f + it * 9, 60f, 1f, lean, t = it * 8L) }, true)
    private fun Bitmap.a(x: Int, y: Int) = Color.alpha(getPixel(x, y))
    private fun Bitmap.tall(x: Int) = (0 until height).count { a(x, it) > 60 }

    /** Una punta piena solo nel quarto in alto a sinistra. */
    @Before fun open() { tip.parentFile!!.mkdirs(); val n = 128; tip.outputStream().use { Bitmap.createBitmap(IntArray(n * n) { i -> if (i % n < n / 2 && i / n < n / 2) 0xFF000000.toInt() else -1 }, n, n, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it) }; e.forgetTip(key) }
    @After fun shut() { e.forgetTip(key); tip.delete() }

    @Test fun mirrorsTurnTheTipOneWayAtATime() { val b = plain.copy(shape = key)
        /** In quali quarti cade la punta, su otto timbri. */
        fun quarters(b: Brush): Set<String> { val m = sheet(b.with(P.SPACING, 1.25f), 40f, Scrawl((0..71).map { Pt(35f + it * 5, 60f, 1f, t = it * 8L) }, true)); return (0..7).flatMap { k -> val x = 35 + k * 50; listOf("as" to m.a(x - 8, 52), "ad" to m.a(x + 8, 52), "bs" to m.a(x - 8, 68), "bd" to m.a(x + 8, 68)).filter { it.second > 128 }.map { it.first } }.toSet() }
        assertEquals(setOf("as"), quarters(b)); assertEquals(setOf("as", "ad"), quarters(b.with(P.FLIP, 1f))); assertEquals(setOf("as", "bs"), quarters(b.with(P.FLIP_Y, 1f))); assertEquals(4, quarters(b.with(P.FLIP, 1f).with(P.FLIP_Y, 1f)).size) }

    @Test fun gradationSoftensTheLeaningTip() { val b = plain.with(P.TILT_GRADE, 1f); val up = sheet(b, 80f, spot(210f)); val flat = sheet(b, 80f, spot(210f, 1.3f))
        assertTrue("dritta è piena", up.a(210, 60) > 250 && up.a(240, 60) > 250); assertTrue("inclinata è piena al centro ${flat.a(210, 60)}", flat.a(210, 60) > 240); assertTrue("e sfuma: ${flat.a(230, 60)}, ${flat.a(245, 60)}", flat.a(230, 60) in 90..200 && flat.a(245, 60) < 25)
        assertTrue("senza gradazione no", sheet(plain, 80f, spot(210f, 1.3f)).a(240, 60) > 250) }

    @Test fun grainKeepsItsSizeUnlessAsked() { val b = plain.copy(grain = "tela").with(P.GRAIN_DEPTH, 1f).with(P.GRAIN_CONTRAST, 3f).with(P.TILT_SIZE, 2f); val still = sheet(b, 40f, line(1.3f)); val grows = sheet(b.with(P.TILT_GRAIN, 1f), 40f, line(1.3f))
        /** Quante volte la trama passa da chiara a scura lungo una riga. */
        fun beats(m: Bitmap) = listOf(45, 52, 60, 67, 75).sumOf { y -> (61..359).count { (m.a(it, y) > 128) != (m.a(it - 1, y) > 128) } }
        assertEquals("la larghezza è la stessa", still.tall(200).toFloat(), grows.tall(200).toFloat(), 14f); assertTrue("${beats(still)} contro ${beats(grows)}", beats(still) > beats(grows) * 1.8f) }

    @Test fun previewFollowsItsHand() { val b = plain.with(P.PRESS_SIZE, 1f).with(P.SHOW, .5f); val m = preview(b); assertTrue("di fabbrica si assottiglia ${m.tall(40)} ${m.tall(210)}", m.tall(40) < m.tall(210) / 2)
        val even = preview(b.with(P.SHOW_LOW, 1f)); assertTrue("pressione uguale ovunque ${even.tall(50)} ${even.tall(210)}", even.tall(50) > even.tall(210) * .7f); val light = preview(b.with(P.SHOW_HIGH, .3f)); assertTrue("leggera ${light.tall(210)} di ${m.tall(210)}", light.tall(210) < m.tall(210) * .55f)
        val tilt = b.with(P.TILT_SIZE, 1f); assertTrue(m.sameAs(preview(tilt))); assertTrue("inclinata si allarga", preview(tilt.with(P.SHOW_TILT, 70f)).tall(210) > m.tall(210) * 1.4f)
        val wet = plain.with(P.WET, 1f).with(P.PULL, .9f); assertTrue("il bagnato trova due strisce", preview(wet).a(126, 20) > 200); assertEquals("senza, il foglio è vuoto", 0, preview(wet.with(P.SHOW_WET, 0f)).a(126, 20))
        // Sono regolazioni dell'anteprima: il tratto vero non cambia.
        assertTrue(sheet(b, 40f, line(0f)).sameAs(sheet(b.with(P.SHOW_LOW, 1f).with(P.SHOW_TILT, 60f).with(P.SHOW_WET, 0f), 40f, line(0f)))) }

    @Test fun theTwoTipsBlendLikeLayers() { val half = plain.with(P.PRESS_OPACITY, 1f); val b = half.copy(dual = half).with(P.DUAL_SIZE, 1f)
        val press = Scrawl(listOf(Pt(210f, 60f, .5f)), true)
        fun mid(m: Blend) = sheet(b.with(P.DUAL_MODE, DUAL_BLEND + m.id.toFloat()), 60f, press).a(210, 60) / 255f
        val one = sheet(b.copy(dual = null), 60f, press).a(210, 60) / 255f; assertEquals(.5f, one, .03f)
        val s = one; for ((m, want) in listOf(Blend.MULTIPLY to s * s, Blend.SCREEN to 2 * s - s * s, Blend.ADD to 1f, Blend.DIFFERENCE to 0f, Blend.LIGHTEN to s, Blend.SUBTRACT to 0f, Blend.EXCLUSION to 2 * s - 2 * s * s)) assertEquals(m.label, want, mid(m), .05f)
        assertEquals("Moltiplica è la nostra Interseca", mid(Blend.MULTIPLY), sheet(b.with(P.DUAL_MODE, dualOf(Blend.MULTIPLY)), 60f, press).a(210, 60) / 255f, .02f)
        // Dove c'è solo la seconda punta, più larga, le fusioni che schiariscono la lasciano vedere e le altre no.
        val wide = b.with(P.DUAL_SIZE, 2f); fun edge(m: Blend) = sheet(wide.with(P.DUAL_MODE, dualOf(m)), 50f, press).a(250, 60)
        assertTrue("${edge(Blend.SCREEN)}", edge(Blend.SCREEN) > 90); assertEquals(0, edge(Blend.MULTIPLY)); assertEquals(0, edge(Blend.DARKEN)) }

    @Test fun grainLiesOnTheModelOrFollowsTheView() { val t = android.graphics.SurfaceTexture(false).apply { setDefaultBufferSize(800, 800) }; val black = 0xFF000000.toInt()
        val b = plain.copy(grain = "nuvole").with(P.GRAIN_DEPTH, 1f).with(P.GRAIN_CONTRAST, 2.5f).with(P.GRAIN_SCALE, .5f)
        try { e.onError = { errors += it }; val d = Doc.blank(1024, 1024, bg = -1); e.open(d); e.attachSurface(android.view.Surface(t), 800, 800); e.setModel(Solids.SPHERE.mesh()); idle()
            /** Dipinge la stessa zona guardandola da due parti e dice quanto è diverso ciò che resta sulla texture. */
            fun gap(b: Brush): Pair<Double, Double> { val seen = listOf(0f, .25f).map { yaw -> e.setCam(Cam(yaw, 0f, light = 0)); idle(); e.strokeBegin(Tool.BRUSH, b, 200f, 1f, black, true, 0f, Pt(250f, 400f, 1f)); e.strokeMove((1..20).map { i -> Pt(250f + 15f * i, 400f, 1f, t = i * 8L) }, null); e.strokeEnd(); idle()
                    val m = wait<Bitmap> { cb -> e.renderSheets { _, x, _ -> cb(x) } }; e.undo(); idle(); m }
                val all = ArrayList<Pair<Int, Int>>(); for (y in 482..542 step 2) for (x in 0 until 1024 step 2) { val near = { m: Bitmap -> (-60..60 step 20).all { k -> (-40..40 step 20).any { j -> Color.red(m.getPixel((x + k).mod(1024), y + j)) < 200 } } }; if (seen.all(near)) all += Color.red(seen[0].getPixel(x, y)) to Color.red(seen[1].getPixel(x, y)) }
                assertTrue("zona comune ${all.size} $errors", all.size > 300); val m = all.map { it.first }.average(); return all.map { abs(it.first - it.second) }.average() to Math.sqrt(all.sumOf { (it.first - m) * (it.first - m) } / all.size) }
            val (still, v) = gap(b.with(P.GRAIN_CAMERA, 0f)); assertTrue("c'è una trama: $v", v > 25); val (moves, _) = gap(b)
            assertTrue("stesa sulla superficie resta quella ($still), seguendo la vista cambia ($moves)", still < 12 && moves > still * 3 && moves > 25)
        } finally { e.setModel(null); e.detachSurface() }; idle(); assertTrue("$errors", errors.isEmpty()) }

    @Test fun everyNewSettingIsKept() { val b = plain.with(P.TILT_FROM, 40f).with(P.TILT_GRADE, .4f).with(P.TILT_GRAIN, .5f).with(P.FLIP_Y, 1f).with(P.GRAIN_CAMERA, 0f).with(P.SHOW_LOW, .2f).with(P.SHOW_HIGH, .7f).with(P.SHOW_TILT, 50f).with(P.SHOW_TURN, -90f).with(P.SHOW_WET, 0f).with(P.DUAL_MODE, dualOf(Blend.SCREEN))
        assertEquals(b.values, Settings.brush(Settings.json(b)).values.filterKeys { it in b.values }) }
}
