package com.enricomika.prodraw

import com.enricomika.prodraw.brush.Brush
import com.enricomika.prodraw.brush.P
import com.enricomika.prodraw.brush.bendable
import com.enricomika.prodraw.brush.curveOf
import com.enricomika.prodraw.engine.Dabs
import com.enricomika.prodraw.engine.Pt
import com.enricomika.prodraw.engine.StrokeBuilder
import com.enricomika.prodraw.engine.StrokeSpec
import com.enricomika.prodraw.io.Import
import com.enricomika.prodraw.io.Palette
import org.junit.Assert.*
import org.junit.Test

/** Curve proprie degli effetti della pressione, e tavolozze portate insieme. */
class BendLogicTest {
    private val b = Brush("t", "t", "t", values = mapOf(P.STREAMLINE to 0f, P.SPACING to .1f, P.PRESS_SIZE to 1f, P.PRESS_OPACITY to 1f))
    /** Raggio e alfa di un timbro a metà tratto, premendo [p]. */
    private fun dab(b: Brush, p: Float, color: Int = -1, second: Int = -1) = StrokeBuilder(StrokeSpec(b, 40f, color, 7, true, second = second), -1f).let { s -> for (i in 0..40) s.add(Pt(i * 5f, 0f, p, 0f, t = i * 8L)); s.finish(); val k = s.out.n / 2 * Dabs.STRIDE; s.out.data.copyOfRange(k, k + Dabs.STRIDE) }
    private val low = listOf(0f to 0f, .5f to .1f, 1f to 1f)

    @Test fun eachEffectFollowsItsOwnCurve() { val plain = dab(b, .5f); assertEquals(10f, plain[2], .2f); assertEquals(.5f, plain[5], .02f)
        val size = dab(b.bend(P.PRESS_SIZE, low), .5f); assertEquals(2f, size[2], .2f); assertEquals("l'opacità resta la sua", .5f, size[5], .02f)
        val cover = dab(b.bend(P.PRESS_OPACITY, low), .5f); assertEquals(10f, cover[2], .2f); assertEquals(.1f, cover[5], .02f)
        // La curva comune non tocca chi ne ha una propria.
        val both = dab(b.bend(P.PRESS_SIZE, low).with(P.PRESS_CURVE, 2f), .5f); assertEquals(2f, both[2], .2f); assertEquals(.25f, both[5], .02f)
        val tone = b.with(P.PRESS_SEC, 1f); val red = 0xFFFF0000.toInt(); val blue = 0xFF0000FF.toInt(); assertEquals(.5f, dab(tone, .5f, red, blue)[10], .02f); assertEquals(.1f, dab(tone.bend(P.PRESS_SEC, low), .5f, red, blue)[10], .02f) }

    @Test fun aCurveLikeTheCommonOneChangesNothing() { val line = listOf(0f to 0f, 1f to 1f); for (p in listOf(.1f, .4f, .9f)) assertArrayEquals(dab(b, p), dab(bendable.fold(b) { x, e -> x.bend(e, line) }, p), .02f)
        for (g in listOf(.5f, 1f, 2f)) { val k = b.with(P.PRESS_CURVE, g); assertEquals("si parte da quella comune", dab(k, .5f)[2], dab(k.bend(P.PRESS_SIZE, k.handles(P.PRESS_SIZE)), .5f)[2], .3f) }
        assertEquals(b, b.bend(P.PRESS_SIZE, low).bend(P.PRESS_SIZE, null)); assertNotEquals(b.look, b.bend(P.PRESS_SIZE, low).look) }

    @Test fun badCurvesAreRefused() { assertNull(curveOf(listOf(.2f to .3f, .2f to .8f, Float.NaN to 1f)))
        assertEquals(listOf(0f to 0f, .5f to .5f, 1f to 1f), curveOf(listOf(1f to 2f, 0f to -3f, .5f to .5f))) }

    @Test fun drawnCurvesComeFromTheOtherFormat() { fun of(vararg s: String) = mapOf("points" to mapOf("NS.objects" to s.toList()))
        assertNull("la diagonale non conta", Import.drawn(of("{0.000000, 0.000000}", "{1.000000, 1.000000}"))); assertNull(Import.drawn(null)); assertNull(Import.drawn(of("{x}")))
        assertEquals(listOf(0f to .2f, .4f to .7f, 1f to 1f), Import.drawn(of("{0.4, 0.7}", "{0.0, 0.2}", "{1.0, 1.0}"))) }

    @Test fun palettesMoveTogether() { val l = "abcde".map { Palette("$it", listOf(-1)) }; fun go(s: Set<Int>, at: Int) = Palette.shift(l, s, at).joinToString("") { it.name }
        assertEquals("bdace", go(setOf(0, 2), 4)); assertEquals("ceabd", go(setOf(2, 4), 0)); assertEquals("acebd", go(setOf(1, 3), 5)); assertEquals("abcde", go(setOf(1, 2), 1)); assertEquals("abcde", go(setOf(1, 2), 3)); assertEquals("abcde", go(l.indices.toSet(), 2))
        for (i in l.indices) for (at in 0..5) assertEquals(Palette.shift(l, i, at), Palette.shift(l, setOf(i), at)) }

    @Test fun manyPalettesTravelInOneFile() { val r = 0xFFFF0000.toInt(); val g = 0xFF00FF00.toInt(); val l = listOf(Palette("Mare", listOf(r, g), names = listOf("", "Prato")), Palette("Bosco è", listOf(g)))
        assertEquals(l, Import.palettes(Import.toAse(l), "x.ase") { 0 }) }
}
