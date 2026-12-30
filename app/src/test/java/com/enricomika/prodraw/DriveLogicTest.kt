package com.enricomika.prodraw

import com.enricomika.prodraw.brush.*
import com.enricomika.prodraw.engine.*
import kotlin.math.PI
import kotlin.math.abs
import org.junit.Assert.*
import org.junit.Test

/** La 0.17: valori che dipendono dalla penna, gradualità per ogni effetto, estremità legate e misure di partenza. */
class DriveLogicTest {
    private val b = Brush("t", "t", "t", values = mapOf(P.STREAMLINE to 0f, P.SPACING to .1f), size = .4f, opacity = .7f)
    private class Dot(val d: FloatArray) { operator fun get(i: Int) = d[i] }
    private fun run(b: Brush, press: Float = 1f, lean: Float = 0f, pen: Boolean = true, second: Int = -1) = StrokeBuilder(StrokeSpec(b, 40f, 0xFF336699.toInt(), 7, pen, second = second), -1f).let { s -> for (i in 0..60) s.add(Pt(i * 5f, 0f, press, lean / 180f * PI.toFloat(), t = i * 8L)); s.finish(); s.out }
    private fun Dabs.all() = (0 until n).map { Dot(data.copyOfRange(it * Dabs.STRIDE, (it + 1) * Dabs.STRIDE)) }
    private fun Dabs.wide() = all().maxOf { abs(it[1]) }

    @Test fun scatterFollowsThePen() { val j = b.with(P.JITTER, 2f); val full = run(j).wide(); assertTrue(full > 30f)
        val p = j.driveBy(P.JITTER, Drive.PRESS); assertEquals("premendo a fondo è quella di sempre", full, run(p).wide(), .01f); assertEquals(full * .5f, run(p, .5f).wide(), .1f); assertEquals(0f, run(p, 0f).wide(), .001f)
        val l = j.driveBy(P.JITTER, Drive.LIGHT); assertEquals(0f, run(l).wide(), .001f); assertEquals(full * .75f, run(l, .25f).wide(), .1f)
        val t = j.driveBy(P.JITTER, Drive.TILT); assertEquals("dritta no", 0f, run(t).wide(), .001f); assertEquals(full, run(t, lean = 75f).wide(), .01f); assertEquals("con il dito non c'è inclinazione", 0f, run(t, lean = 75f, pen = false).wide(), .001f)
        val late = t.leanTo(P.JITTER, 60f); assertEquals(0f, run(late, lean = 55f).wide(), .001f); assertTrue(run(t, lean = 55f).wide() > full * .4f)
        // La curva di pressione comune vale anche qui.
        assertEquals(full * .25f, run(p.with(P.PRESS_CURVE, 2f), .5f).wide(), .1f) }

    @Test fun drivingAValueNeverMovesTheOthers() { val wild = drivable.fold(b.with(P.GRAIN_DEPTH, .8f)) { x, p -> x.with(p, if (p == P.COUNT) 4f else .5f) }
        for (p in drivable) { val was = run(wild).all(); val now = run(wild.driveBy(p, Drive.PRESS)).all(); assertEquals(p.name, was.size, now.size); for ((x, y) in was.zip(now)) assertArrayEquals(p.name, x.d, y.d, 1e-3f) } }

    @Test fun stampsPileUpWithThePressure() { val c = b.with(P.COUNT, 9f).driveBy(P.COUNT, Drive.PRESS); fun per(p: Float) = run(c, p).n / run(b, p).n.toFloat()
        assertEquals(9f, per(1f), .01f); assertEquals(5f, per(.5f), .01f); assertEquals("uno resta sempre", 1f, per(0f), .01f) }

    @Test fun grainAndColourFollowToo() { val grain = b.copy(grain = "tela").with(P.GRAIN_DEPTH, .8f); val slot = 13
        val g = grain.driveBy(P.GRAIN_DEPTH, Drive.PRESS); assertEquals(1f, run(g).all()[5][slot], .001f); assertEquals(.4f, run(g, .4f).all()[5][slot], .001f); assertEquals("mai sotto il minimo", .6f, run(g.with(P.GRAIN_MIN, .6f), 0f).all()[5][slot], .001f)
        fun hues(b: Brush, p: Float) = run(b, p).all().map { d -> d.d.toList() }.toSet().map { it.slice(8..10) }.distinct().size
        val h = b.with(P.HUE_J, 1f).driveBy(P.HUE_J, Drive.PRESS); assertTrue(hues(h, 1f) > 20); assertTrue(hues(h, 0f) <= 2) }

    @Test fun eachEffectHasItsOwnPace() { val pts = (0..100).map { Pt(it * 10f, 0f, if (it < 2) .1f else 1f, t = it * 8L) }
        fun go(b: Brush) = StrokeBuilder(StrokeSpec(b, 40f, -1, 7, true), -1f).let { s -> pts.forEach(s::add); s.finish(); s.out.all() }
        val two = b.with(P.PRESS_SIZE, 1f).with(P.PRESS_OPACITY, 1f); fun List<Dot>.reach(i: Int, v: Float) = first { it[i] > v }[0]
        val same = go(two); val split = go(two.easeTo(P.PRESS_SIZE, .5f))
        assertEquals("l'opacità non cambia passo", same.reach(5, .95f), split.reach(5, .95f), 12f); assertTrue("la dimensione arriva dopo", split.reach(2, 18f) > same.reach(2, 18f) + 100f); assertEquals("ma arriva", 20f, split.last()[2], .8f)
        // Dare a tutti lo stesso passo è come cambiare quello comune.
        val common = go(two.with(P.PRESS_EASE, .4f)); val each = go(two.easeTo(P.PRESS_SIZE, .4f).easeTo(P.PRESS_OPACITY, .4f)); assertEquals(common.size, each.size); for ((x, y) in common.zip(each)) { assertEquals(x[2], y[2], .02f); assertEquals(x[5], y[5], .01f) }
        // Un effetto pronto in un pennello lento.
        val quick = go(two.with(P.PRESS_EASE, .6f).easeTo(P.PRESS_OPACITY, 0f)); assertTrue(quick.reach(5, .9f) + 100f < quick.reach(2, 18f)); assertEquals(P.PRESS_EASE.def, b.ease(P.PRESS_SIZE)); assertEquals(b, b.easeTo(P.PRESS_SIZE, .3f).easeTo(P.PRESS_SIZE, null)) }

    @Test fun paceSurvivesEveryFilter() { val slow = b.with(P.PRESS_SIZE, 1f).easeTo(P.PRESS_SIZE, .5f); for (x in listOf(slow, slow.with(P.STABILIZE, 1f), slow.with(P.MOTION, .8f), slow.with(P.STREAMLINE, .9f), slow.with(P.TAPER_OUT, .5f).with(P.TAPER_PRESS, 1f))) for (pen in listOf(true, false)) { val d = run(x, .8f, pen = pen).all(); assertTrue(d.size > 5); assertTrue(d.all { k -> k.d.all { it.isFinite() } && k[2] in .2f..20.1f }) }
        val s = StrokeBuilder(StrokeSpec(slow, 40f, -1, 7, true)); for (i in 0..20) s.add(Pt(i * 5f, 0f, .1f + i * .04f, t = i * 8L)); assertTrue("anche la coda prevista lo porta", s.tail(Pt(110f, 0f, 1f))!!.all { it.own != null }) }

    @Test fun theTwoEndsMoveTogether() { val x = b.with(P.TAPER_IN, .2f).with(P.TAPER_OUT, .5f); assertEquals(.2f, x.tied(P.TAPER_OUT, .9f)[P.TAPER_IN]); val l = x.tied(P.TAPER_LINK, 1f); assertEquals("vale la più lunga", .5f, l[P.TAPER_IN]); assertEquals(.5f, l[P.TAPER_OUT])
        l.tied(P.TAPER_IN, .3f).let { assertEquals(.3f, it[P.TAPER_IN]); assertEquals(.3f, it[P.TAPER_OUT]) }; l.tied(P.TAPER_OUT, .8f).let { assertEquals(.8f, it[P.TAPER_IN]) }; assertEquals("le altre no", .5f, l.tied(P.TAPER_SIZE, .9f)[P.TAPER_IN]); assertEquals("il dito ha le sue", .2f, l.tied(P.TAPER_IN, .3f)[P.TOUCH_IN])
        val f = b.with(P.TOUCH_TAPER, 1f).tied(P.TOUCH_LINK, 1f).tied(P.TOUCH_IN, .7f); assertEquals(.7f, f[P.TOUCH_OUT]); assertEquals(0f, f[P.TAPER_OUT]); val free = l.tied(P.TAPER_LINK, 0f).tied(P.TAPER_IN, .1f); assertEquals(.5f, free[P.TAPER_OUT]) }

    @Test fun everyToolHasItsStart() { assertEquals(.4f to .7f, b.start(Tool.BRUSH)); assertEquals("come sempre", .4f to .7f, b.start(Tool.SMUDGE)); assertEquals("la gomma parte piena", .4f to 1f, b.start(Tool.ERASER))
        val x = b.startAt(Tool.ERASER, .9f, .5f).startAt(Tool.SMUDGE, .2f, 0f); assertEquals(.9f to .5f, x.start(Tool.ERASER)); assertEquals(.2f to .01f, x.start(Tool.SMUDGE)); assertEquals(.4f to .7f, x.start(Tool.BRUSH))
        val y = x.startAt(Tool.BRUSH, .1f, .3f); assertEquals(.1f, y.size); assertEquals(.3f, y.opacity); assertEquals(2, y.starts.size); assertNotEquals(b.look, x.look) }
}
