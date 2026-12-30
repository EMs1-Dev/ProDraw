package com.enricomika.prodraw

import com.enricomika.prodraw.brush.*
import com.enricomika.prodraw.engine.*
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.*
import org.junit.Test

/** La 0.18: punta girata a ogni tratto, tratto seguito in parte, chiaro e scuro separati, attacco legato alla penna, grane separate. */
class SpinLogicTest {
    private val b = Brush("t", "t", "t", values = mapOf(P.STREAMLINE to 0f, P.SPACING to .1f)); private val pi = PI.toFloat(); private val grey = 0xFF808080.toInt()
    private fun run(b: Brush, pts: List<Pt> = line(), seed: Int = 7, color: Int = grey, wet: Boolean = false) = StrokeBuilder(StrokeSpec(b, 40f, color, seed, true, wetMinSpacing = wet), -1f).let { s -> pts.forEach(s::add); s.finish(); s.out.let { d -> (0 until d.n).map { d.data.copyOfRange(it * Dabs.STRIDE, (it + 1) * Dabs.STRIDE) } } }
    private fun line(press: Float = 1f, lean: Float = 0f) = (0..60).map { Pt(it * 5f, 0f, press, lean / 180f * pi, t = it * 8L) }
    /** Un giro e mezzo, partendo verso destra. */
    private val loop = (0..300).map { val a = it / 100f * pi; Pt(400 * sin(a), 400 - 400 * cos(a), 1f, t = it * 8L) }

    @Test fun everyStrokeStartsTurnedItsOwnWay() { val s = b.with(P.SPIN_S, 1f); val all = (1..12).map { k -> run(s, seed = k).map { it[3] }.distinct().also { assertEquals("ferma per tutto il tratto", 1, it.size) }.single() }
        assertTrue("$all", all.distinct().size == 12 && all.max() - all.min() > 3f); assertEquals(run(s, seed = 3).map { it[3] }, run(s, seed = 3).map { it[3] })
        val was = run(b.with(P.JITTER, 1f).with(P.HUE_J, 1f)); val now = run(b.with(P.JITTER, 1f).with(P.HUE_J, 1f).with(P.SPIN_S, 1f)); for ((x, y) in was.zip(now)) for (i in x.indices) if (i != 3) assertEquals("il resto del caso non cambia", x[i], y[i], 0f)
        assertTrue(nib(s, 40f, Pt(0f, 0f, 1f)).loose); assertEquals(0f, nib(s, 40f, Pt(0f, 0f, 1f)).rot) }

    @Test fun theTipFollowsAsMuchAsAsked() { fun turned(k: Float) = run(b.with(P.FOLLOW, k), loop).let { it.last()[3] - it.first()[3] }
        val full = turned(1f); assertEquals(3f * pi, full, .3f)
        assertEquals(full / 2, turned(.5f), .01f); assertEquals(-full, turned(-1f), .01f); assertEquals(0f, turned(0f), 0f); val r = run(b.with(P.FOLLOW, .4f), loop).map { it[3] }; assertTrue("senza scatti", r.zipWithNext().all { (x, y) -> abs(y - x) < .1f })
        // Chi sta dritto rispetto allo schermo smette di starci appena segue il tratto, anche poco.
        fun spun(b: Brush) = StrokeBuilder(StrokeSpec(b.with(P.ORIENT, 1f), 40f, -1, 7, true, spin = 1f)).let { s -> line().forEach(s::add); s.finish(); s.out.data[3] }
        assertEquals(-1f, spun(b), 1e-5f); assertEquals(0f, spun(b.with(P.FOLLOW, .1f)), 1e-5f) }

    @Test fun anotherStrokeCanGoOnFromTheSameTurn() { val f = b.with(P.FOLLOW, .4f); val s = StrokeBuilder(StrokeSpec(f, 40f, -1, 7, true)); loop.forEach(s::add); val end = s.out.data[(s.out.n - 1) * Dabs.STRIDE + 3]; val t = StrokeBuilder(StrokeSpec(f, 40f, -1, 1, true)); t.steer(s.heading); s.tail(loop.last())!!.forEach(t::add); t.finish(); assertTrue(t.out.n > 0); assertEquals(end, t.out.data[3], .15f) }

    @Test fun lighterAndDarkerAreSeparate() { fun tones(b: Brush, c: Int = grey) = run(b, color = c).map { it[8] }
        val g = 128 / 255f
        val l = tones(b.with(P.LIGHT_J, .5f)); assertTrue(l.min() >= g - .01f && l.max() in .65f..(g + .5f * (1 - g) + .01f)); val d = tones(b.with(P.DARK_J, .5f)); assertTrue(d.max() <= g + .01f && d.min() in (g * .5f - .01f)..(.35f)); val both = tones(b.with(P.LIGHT_J, .5f).with(P.DARK_J, .5f)); assertTrue(both.max() > g + .1f && both.min() < g - .1f)
        val red = run(b.with(P.LIGHT_J, .8f), color = 0xFFFF0000.toInt()); assertTrue("anche un colore già pieno schiarisce", red.maxOf { it[9] } > .4f && red.all { it[8] == 1f })
        val one = (1..20).map { k -> run(b.with(P.DARK_S, .8f), seed = k).map { it[8] }.distinct().single() }; assertTrue(one.distinct().size > 12 && one.max() <= g + .01f); assertTrue((1..20).all { k -> run(b.with(P.LIGHT_S, .8f), seed = k)[0][8] >= g - .01f })
        val t = b.with(P.DARK_J, .9f).driveBy(P.DARK_J, Drive.TILT); assertEquals(1, run(t).map { it[8] }.distinct().size); assertTrue(run(t, line(lean = 75f)).map { it[8] }.distinct().size > 20) }

    @Test fun thePaintSticksWithThePen() { val w = b.with(P.WET, 1f).with(P.ATTACK, 1f); fun cover(b: Brush, lean: Float = 0f, press: Float = 1f) = run(b, line(press, lean), wet = true)[10][5]
        val full = cover(w); val t = w.driveBy(P.ATTACK, Drive.TILT)
        assertTrue("dritta quasi non attacca", cover(t) < full * .1f); assertEquals("di piatto attacca tutto", full, cover(t, 75f), 1e-4f); assertTrue(cover(t, 48f) > cover(t) * 2 && cover(t, 48f) < full * .9f); val p = w.driveBy(P.ATTACK, Drive.PRESS); assertTrue(cover(p, press = .3f) < cover(p, press = .8f)); assertEquals(full, cover(t.soaked()), 1e-4f); assertTrue(t.soaked().drives.isEmpty()); assertSame(w, w.soaked()); assertEquals("asciutto non conta", run(b)[10][5], run(t.with(P.WET, 0f))[10][5], 0f) }

    @Test fun materialGrainsSplitAndJoin() { val m = b.copy(sheen = "nuvole").with(P.MATTER, 1f).with(P.MATTER_SCALE, 2f); val s = m.split(true); assertEquals("nuvole", s.burr); assertEquals(2f, s[P.ROUGH_SCALE]); assertTrue(s.on(P.MATTER_SPLIT)); val j = s.copy(burr = "file:tips/x.png"); assertTrue("file:tips/x.png" in j.files); assertNotEquals(j.look, s.look); assertEquals("", j.split(false).burr); assertFalse(j.split(false).on(P.MATTER_SPLIT)) }
}
