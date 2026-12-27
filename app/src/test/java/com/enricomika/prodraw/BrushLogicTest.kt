package com.enricomika.prodraw

import com.enricomika.prodraw.brush.Brush
import com.enricomika.prodraw.brush.P
import com.enricomika.prodraw.engine.Dabs
import com.enricomika.prodraw.engine.Pt
import com.enricomika.prodraw.engine.StrokeBuilder
import com.enricomika.prodraw.engine.StrokeSpec
import com.enricomika.prodraw.io.Gray
import com.enricomika.prodraw.io.Seamless
import com.enricomika.prodraw.io.Weave
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Test

/** Le regolazioni fini dei pennelli, un timbro alla volta, e le texture ripetibili. */
class BrushLogicTest {
    private val plain = Brush("t", "t", "t", values = mapOf(P.STREAMLINE to 0f, P.SPACING to .25f))
    private fun run(b: Brush, pts: List<Pt> = line(), pen: Boolean = true, total: Float = -1f, d: Float = 40f, wet: Boolean = false): List<FloatArray> { val s = StrokeBuilder(StrokeSpec(if (pen) b else b.forFinger(), d, -1, 7, pen, wetMinSpacing = wet), total); pts.forEach { s.add(it) }; s.finish()
        return List(s.out.n) { s.out.data.copyOfRange(it * Dabs.STRIDE, (it + 1) * Dabs.STRIDE) } }
    private fun line(p: Float = 1f, ms: Long = 40, tilt: Float = 0f, n: Int = 100) = (0..n).map { Pt(it * 10f, 0f, p, tilt, t = it * ms) }
    private fun gaps(l: List<FloatArray>) = l.zipWithNext { a, b -> hypot(b[0] - a[0], b[1] - a[1]) }

    @Test fun spacingCanBeLooseOrFollowSpeed() {
        val even = gaps(run(plain)); assertTrue(even.all { abs(it - 10f) < .2f })
        val loose = gaps(run(plain.with(P.SPACING_J, 1f))); assertTrue(loose.min() < 4f && loose.max() > 16f); assertEquals("in media resta quella", 10.0, loose.average(), 1.2)
        fun far(k: Float, ms: Long) = gaps(run(plain.with(P.SPEED_SPACING, k), line(ms = ms))).drop(20).average()
        assertTrue(far(1f, 1) > far(1f, 100) * 2.5); assertTrue(far(-1f, 1) < far(-1f, 100) * .5); assertEquals(far(0f, 1), far(0f, 100), .01)
    }

    @Test fun stampCountVaries() { val b = plain.with(P.COUNT, 10f).with(P.SPACING, 1f); fun counts(j: Float) = run(b.with(P.COUNT_J, j)).groupBy { it[0] }.values.map { it.size }
        assertTrue(counts(0f).all { it == 10 }); val half = counts(.5f); assertTrue("$half", half.min() in 5..6 && half.max() in 9..10); assertTrue(counts(1f).min() in 1..3) }

    @Test fun fingerHasItsOwnTaper() { val b = plain.with(P.TAPER_IN, 0f).with(P.TOUCH_TAPER, 1f).with(P.TOUCH_IN, .5f).with(P.TOUCH_SIZE, 0f)
        assertEquals(20f, run(b)[1][2], .01f); assertTrue(run(b, pen = false)[1][2] < run(b, pen = false).last()[2] * .4f)
        val two = b.copy(dual = b); assertEquals(.5f, two.forFinger().dual!![P.TAPER_IN]); assertSame(plain, plain.forFinger())
        // La punta tozza torna piena prima di quella sottile.
        val t = plain.with(P.TAPER_IN, 1f); val at = 12; val r = listOf(0f, .5f, 1f).map { run(t.with(P.TAPER_TIP, it))[at][0] to run(t.with(P.TAPER_TIP, it)).minBy { d -> abs(d[0] - 200f) }[2] }.map { it.second }; assertTrue("$r", r[0] < r[1] && r[1] < r[2]) }

    @Test fun taperCanWorkThroughPressure() { val b = plain.with(P.TAPER_IN, .5f).with(P.TAPER_OUT, .5f).with(P.TAPER_SIZE, 1f); val k = b.with(P.TAPER_PRESS, 1f)
        assertTrue("senza legami con la pressione non cambia niente", run(k, total = 1000f).all { abs(it[2] - 20f) < .01f })
        val r = run(k.with(P.PRESS_SIZE, 1f), total = 1000f); assertTrue("${r[1][2]}", r[1][2] < 5f && r[r.size - 2][2] < 5f); assertEquals(20f, r[r.size / 2][2], .01f)
        assertTrue("a metà strada", run(b.with(P.PRESS_SIZE, 1f).with(P.TAPER_PRESS, .5f), total = 1000f)[0][2] in 9f..12f); assertEquals("a zero non c'è", 20f, run(b.with(P.PRESS_SIZE, 1f), total = 1000f)[0][2], .01f)
        assertEquals(.7f, plain.with(P.TOUCH_TAPER, 1f).with(P.TOUCH_PRESS, .7f).forFinger()[P.TAPER_PRESS]) }

    /** Quanto copre il tratto in un punto, sommando i timbri che ci passano sopra. */
    private fun cover(l: List<FloatArray>, x: Float = 495f) = 1f - l.filter { abs(it[0] - x) < it[2] }.fold(1f) { a, d -> a * (1f - d[5]) }

    @Test fun flowDoesNotDependOnSpacing() { for (gap in listOf(.05f, .1f, .25f)) { val b = plain.with(P.SPACING, gap).with(P.PRESS_FLOW, 1f)
            for (p in listOf(.25f, .5f, .75f)) assertEquals("spaziatura $gap pressione $p", p, cover(run(b, line(p))), .06f)
            assertEquals(1f, cover(run(b, line(1f))), 0f) }
        val t = plain.with(P.TILT_FLOW, 1f); assertEquals(1f, cover(run(t)), 0f); assertTrue(cover(run(t, line(tilt = 1.0f))) < .4f) }

    @Test fun grainDepthMoves() { fun deep(b: Brush, p: Float = 1f) = run(b, line(p)).map { it[13] }
        assertTrue(deep(plain).all { it == 1f }); val j = deep(plain.with(P.GRAIN_J, 1f)); assertTrue(j.min() < .1f && j.max() > .9f)
        assertTrue(deep(plain.with(P.GRAIN_J, 1f).with(P.GRAIN_MIN, .6f)).min() >= .6f); assertEquals(.5f, deep(plain.with(P.PRESS_BLEED, 1f), .5f).last(), .01f)
        val w = run(plain.with(P.BLUR, .8f).with(P.BLUR_J, 1f).with(P.WET_J, .5f)); assertTrue(w.minOf { it[14] } < .2f && w.maxOf { it[14] } in .6f..(.8f)); assertTrue(w.minOf { it[15] } in .5f..(.6f)) }

    @Test fun motionFilterRemovesWobbleAtAnySpeed() {
        fun wobble(b: Brush, step: Float): Pair<Float, FloatArray> { val r = Random(3); val pts = (0..(900 / step).toInt()).map { Pt(it * step, 5f * sin(it * step / 4f) + r.nextFloat(), 1f, t = it * 8L) } + Pt(910f, 0f, 1f, t = 99999); val l = run(b.with(P.SPACING, .05f), pts); return l.filter { it[0] in 300f..800f }.maxOf { abs(it[1]) } to l.last() }
        for (step in listOf(2f, 5f)) { val (raw, _) = wobble(plain, step); val (calm, end) = wobble(plain.with(P.MOTION, .7f), step); val (some, _) = wobble(plain.with(P.MOTION, .7f).with(P.MOTION_EXPR, 1f), step)
            assertTrue("passo $step: $raw -> $calm", calm < raw * .35f); assertTrue("$calm $some $raw", some > calm * 1.2f && some < raw); assertEquals("arriva in fondo", 910f, end[0], 3f) }
        // Una curva ampia resta dov'è.
        val arc = (0..200).map { val a = it / 200f * 3.14f; Pt(500 - 400 * kotlin.math.cos(a), 400 * sin(a), 1f, t = it * 8L) }; for (d in run(plain.with(P.MOTION, .5f), arc)) assertEquals(400f, hypot(d[0] - 500, d[1]), 8f) }

    @Test fun texturesRepeatWithoutSeams() { val r = Random(5); val w = 300; val h = 220
        // Rumore granuloso con una luce che cresce da sinistra a destra: accostato così com'è fa uno scalino.
        val g = Gray(w, h, ByteArray(w * h) { (40 + (it % w) * 150 / w + r.nextInt(50)).toByte() }); val n = 128
        val rough = Seamless.tile(g, n, Weave(overlap = 0f, even = 0f)); assertTrue("${Seamless.seam(rough, n)}", Seamless.seam(rough, n) > 2f)
        for (o in listOf(Weave(), Weave(even = 0f), Weave(overlap = 1f, hard = 1f), Weave(turn = 33f, zoom = 2f), Weave(mirror = true))) { val t = Seamless.tile(g, n, o); assertTrue("$o ${Seamless.seam(t, n)}", Seamless.seam(t, n) < 1.35f) }
        // Il contrasto della grana non cala dove i bordi si fondono.
        val t = Seamless.tile(g, n, Weave(even = 1f, overlap = .8f)); fun spread(x: IntRange) = x.flatMap { a -> (60 until 128).map { t[it * n + a].toInt() and 255 } }.let { l -> val m = l.average(); Math.sqrt(l.sumOf { (it - m) * (it - m) } / l.size) }
        assertEquals(spread(80..120), spread(12..40), spread(80..120) * .25)
        val a = Seamless.tile(g, 64, Weave(full = false)); val b = Seamless.tile(g, 64, Weave(full = false, negative = true)); assertTrue(a.indices.all { abs((a[it].toInt() and 255) + (b[it].toInt() and 255) - 255) <= 1 })
        // Una foto spenta arriva comunque dal nero al bianco.
        val dull = Seamless.tile(Gray(w, h, ByteArray(w * h) { (100 + r.nextInt(30)).toByte() }), n, Weave()).map { it.toInt() and 255 }; assertTrue(dull.count { it < 30 } > 50 && dull.count { it > 225 } > 50)
        assertEquals(64 * 64, Seamless.tile(Gray(1, 1, byteArrayOf(9)), 64, Weave()).size) }
}
