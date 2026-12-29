package com.enricomika.prodraw

import com.enricomika.prodraw.brush.*
import com.enricomika.prodraw.engine.*
import com.enricomika.prodraw.ui.TipPose
import kotlin.math.PI
import kotlin.math.abs
import org.junit.Assert.*
import org.junit.Test

/** Angoli per ogni effetto, seconda punta slegata, rese pronte e impronta sotto la penna sospesa. */
class NibLogicTest {
    private val b = Brush("t", "t", "t", values = mapOf(P.STREAMLINE to 0f, P.SPACING to .1f))
    private fun rad(d: Float) = d / 180f * PI.toFloat()
    private fun dab(b: Brush, lean: Float, second: Int = -1) = StrokeBuilder(StrokeSpec(b, 40f, 0xFF000000.toInt(), 7, true, second = second), -1f).let { s -> for (i in 0..40) s.add(Pt(i * 5f, 0f, 1f, rad(lean), t = i * 8L)); s.finish(); val i = s.out.n / 2; s.out.data.copyOfRange(i * Dabs.STRIDE, (i + 1) * Dabs.STRIDE) }

    @Test fun everyEffectMayStartFromItsOwnAngle() { val t = b.with(P.TILT_SIZE, 1f).with(P.TILT_ROUND, .5f).with(P.TILT_GRADE, 1f)
        val own = t.leanTo(P.TILT_ROUND, 55f).leanTo(P.TILT_GRADE, 5f); val m = dab(own, 45f); val was = dab(t, 45f)
        assertEquals("chi non ha un angolo suo segue quello comune", was[2], m[2], 1e-4f); assertEquals("sotto il suo angolo la punta resta tonda", 1f, m[4], 1e-4f); assertTrue(was[4] < .9f)
        assertTrue("chi comincia prima è più avanti ${was[16]} ${m[16]}", m[16] > was[16] + .1f); assertTrue(dab(own, 10f)[16] > .05f); assertEquals(0f, dab(t, 10f)[16])
        for (p in leaning) assertEquals(p.name, 28.64789f, b.lean(p)); assertEquals(60f, b.leanTo(P.TILT_SIZE, 90f).lean(P.TILT_SIZE)); assertEquals(b, own.copy(values = b.values).leanTo(P.TILT_ROUND, null).leanTo(P.TILT_GRADE, null))
        assertEquals("spostando quello comune chi ha il suo non si muove", 55f, own.with(P.TILT_FROM, 10f).lean(P.TILT_ROUND)); assertEquals(10f, own.with(P.TILT_FROM, 10f).lean(P.TILT_SIZE)); assertNotEquals(t.look, own.look) }

    @Test fun colourEffectsHaveTheirAngleToo() { val t = b.with(P.TILT_SEC, 1f); assertTrue(dab(t, 45f)[8] > .1f); assertEquals("comincia più tardi", 0f, dab(t.leanTo(P.TILT_SEC, 50f), 45f)[8]); assertEquals(1f, dab(t.leanTo(P.TILT_SEC, 50f), 75f)[8], .01f) }

    @Test fun theSecondTipCanKeepItsSize() { val two = b.with(P.DUAL_SIZE, .5f).copy(dual = b)
        assertEquals(20f, two.secondWidth(40f)); val free = two.linked(false, 40f); assertEquals("slegandola non cambia niente", 20f, free.secondWidth(40f)); assertEquals("ma poi resta com'è", 20f, free.secondWidth(200f)); assertEquals(100f, two.secondWidth(200f))
        val back = free.linked(true, 80f); assertFalse(back.on(P.DUAL_FREE)); assertEquals("né legandola di nuovo", 20f, back.secondWidth(80f), 1e-3f); assertEquals(40f, back.secondWidth(160f), 1e-3f)
        assertEquals("su un foglio ridotto si riduce", 10f, free.scaled(.5f).secondWidth(20f)); assertSame(two, two.scaled(.5f)); assertSame(free, free.scaled(1f)); assertEquals("misure impossibili", P.DUAL_SIZE.max, free.linked(true, 1f)[P.DUAL_SIZE]) }

    @Test fun readyMadeRendersAreRecognised() { assertEquals(renders.size, renders.map { it.name }.toSet().size)
        for (sp in listOf(.02f, .1f, .6f)) { val x = b.with(P.SPACING, sp).with(P.BURN, .3f); for (r in renders) { val y = r.put(x); assertEquals("${r.name} $sp", listOf(r), renders.filter { it.on(y) }); assertEquals("non tocca il resto", .3f, y[P.BURN]); for ((p, v) in r.of(x)) assertTrue("${r.name} ${p.name}", v in p.min..p.max) } }
        assertEquals("un pennello nuovo", "Coprente", renders.single { it.on(b) }.name); assertTrue(renders.none { it.on(b.with(P.FLOW, .77f)) })
        // Una passata a strati copre a metà, con timbri fitti o radi.
        for (sp in listOf(.03f, .1f, .25f)) { val a = renders.first { it.name == "A strati" }.put(b.with(P.SPACING, sp))[P.FLOW]; assertEquals(.5f, 1f - Math.pow(1.0 - a, 1.0 / sp).toFloat(), .02f) } }

    @Test fun theNibIsTheOneThatWouldBeLeft() { val q = b.with(P.PRESS_SIZE, 1f).with(P.TILT_SIZE, 1f).with(P.ROUNDNESS, .4f).with(P.ANGLE, 30f)
        val n = nib(q, 40f, Pt(0f, 0f, 1f)); assertEquals(20f, n.r, .01f); assertEquals(.4f, n.round, .01f); assertEquals(rad(30f), n.rot, .001f); assertFalse(n.loose)
        assertEquals("a metà pressione", 10f, nib(q, 40f, Pt(0f, 0f, .5f)).r, .3f); assertEquals("inclinata", 40f, nib(q, 40f, Pt(0f, 0f, 1f, 1.3f)).r, .1f)
        assertEquals("orientata", 1f + rad(30f), nib(q.with(P.AZIMUTH, 1f), 40f, Pt(0f, 0f, 1f, 0f, 1f)).rot, .001f); assertEquals("ferma sullo schermo", rad(30f) - .5f, nib(q.with(P.ORIENT, 1f), 40f, Pt(0f, 0f, 1f), .5f).rot, .001f)
        // Ciò che va a caso o si restringe alle estremità non c'entra.
        val wild = q.with(P.SIZE_J, 1f).with(P.TAPER_IN, 1f).with(P.TAPER_SIZE, 0f).with(P.JITTER, 3f).with(P.COUNT, 8f).with(P.STREAMLINE, .9f).with(P.MOTION, .8f).with(P.STABILIZE, 1f); nib(wild, 40f, Pt(0f, 0f, 1f)).let { assertEquals(20f, it.r, .01f); assertEquals(.4f, it.round, .01f) }
        assertTrue(nib(q.with(P.SCATTER, 1f), 40f, Pt(0f, 0f, 1f)).loose); assertTrue(nib(q.with(P.FOLLOW, 1f), 40f, Pt(0f, 0f, 1f)).loose)
        assertEquals("copertura di una passata", .5f, nib(renders.first { it.name == "A strati" }.put(b), 40f, Pt(0f, 0f, 1f)).cover, .02f); assertEquals(.3f, nib(renders.first { it.name == "Velo leggero" }.put(b), 40f, Pt(0f, 0f, 1f)).cover, .001f)
        for (x in Defaults.brushes) nib(x, 60f, Pt(0f, 0f, 1f)).let { assertTrue("${x.id} ${it.r} ${it.cover}", it.r in 20f..60f && it.cover in .02f..1f) } }

    @Test fun theTipBoxReadsTheFinger() { val r = TipPose.radius(200f)
        assertEquals("la maniglia che gira", false, TipPose.squashes(r * 1.2f, 0f, r, .5f, 0f, 40f)); assertTrue("il lato di sopra", TipPose.squashes(0f, -r * .5f, r, .5f, 0f, 40f)); assertTrue(TipPose.squashes(0f, r * .5f, r, .5f, 0f, 40f)); assertTrue("con la punta girata", TipPose.squashes(r * .5f, 0f, r, .5f, 90f, 40f)); assertFalse(TipPose.squashes(0f, r * 1.2f, r, .5f, 90f, 40f)); assertFalse("lontano da tutto si gira", TipPose.squashes(-r, -r, r, .3f, 0f, 40f))
        assertEquals(.5f, TipPose.round(9f, r * .5f, r, 0f), .001f); assertEquals(1f, TipPose.round(0f, r * 3, r, 0f)); assertEquals(P.ROUNDNESS.min, TipPose.round(r, 0f, r, 0f)); assertEquals(.5f, TipPose.round(r * .5f, 0f, r, 90f), .001f)
        assertEquals(45f, TipPose.snap(43.8f)); assertEquals(40f, TipPose.snap(40.2f)); assertEquals(-170f, TipPose.wrap(190f)); assertEquals(175f, TipPose.wrap(-185f)); assertTrue(abs(TipPose.wrap(720f)) < .001f) }
}
