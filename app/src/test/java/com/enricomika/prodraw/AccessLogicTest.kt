package com.enricomika.prodraw

import com.enricomika.prodraw.brush.Brush
import com.enricomika.prodraw.brush.P
import com.enricomika.prodraw.engine.Dabs
import com.enricomika.prodraw.engine.Hand
import com.enricomika.prodraw.engine.Pt
import com.enricomika.prodraw.engine.StrokeBuilder
import com.enricomika.prodraw.engine.StrokeSpec
import com.enricomika.prodraw.ui.Sounds
import com.enricomika.prodraw.ui.tintSteps
import kotlin.math.abs
import kotlin.math.sin
import org.junit.Assert.*
import org.junit.Test

/** Mano che trema, suoni e passi di colore. */
class AccessLogicTest {
    private val plain = Brush("t", "t", "t", values = mapOf(P.STREAMLINE to 0f, P.SPACING to .1f))
    private fun run(h: Hand, pts: List<Pt>, b: Brush = plain) = StrokeBuilder(StrokeSpec(b, 40f, -1, 7, true, hand = h), -1f).let { s -> pts.forEach(s::add); s.finish(); List(s.out.n) { s.out.data.copyOfRange(it * Dabs.STRIDE, (it + 1) * Dabs.STRIDE) } }
    private val shaky = (0..200).map { Pt(it * 5f, 12f * sin(it * 1.9f), 1f, 0f, t = it * 8L) }
    private fun wobble(l: List<FloatArray>) = l.filter { it[0] in 200f..800f }.map { abs(it[1]) }.average()

    @Test fun motionFilterSteadiesEveryBrush() {
        val raw = wobble(run(Hand.FREE, shaky)); val some = wobble(run(Hand(.5f), shaky)); val much = wobble(run(Hand(1f), shaky)); assertTrue("$raw $some $much", some < raw * .7 && much < some)
        assertTrue("l'espressione ne ridà una parte", wobble(run(Hand(1f, 1f), shaky)) > much)
        val own = plain.with(P.MOTION, .5f); assertTrue("si somma a quello del pennello", wobble(run(Hand(.5f), shaky, own)) < wobble(run(Hand.FREE, shaky, own))) }

    @Test fun startCanAverageAShakyTip() { val jump = listOf(Pt(0f, 30f, 1f, 0f, t = 0)) + (1..60).map { Pt(it * 4f, 0f, 1f, 0f, t = it * 8L) }
        assertEquals(30f, run(Hand.FREE, jump).first()[1], .5f); assertTrue(run(Hand(tip = false), jump).first()[1] < 6f)
        // Un tocco breve lascia comunque il segno.
        assertTrue(run(Hand(tip = false), jump.take(1)).isNotEmpty()); assertTrue(run(Hand(tip = false), jump.take(4)).isNotEmpty()) }

    @Test fun defaultHandChangesNothing() { val a = run(Hand.FREE, shaky); val b = run(Hand(), shaky); assertEquals(a.size, b.size); a.zip(b).forEach { (x, y) -> assertArrayEquals(x, y, 0f) } }

    @Test fun messagesSoundRight() { for (m in listOf("Copiato", "Salvato in Immagini", "Selezione salvata", "Privato: non finisce nel video")) assertEquals(m, Cue.OK, Cue.of(m))
        for (m in listOf("Sotto non c'è nessun livello", "Il livello è bloccato", "Salvataggio non riuscito: spazio")) assertEquals(m, Cue.NO, Cue.of(m)) }

    @Test fun soundsAreShortAndEndQuietly() { for (c in Cue.entries) { val w = Sounds.wave(c); assertTrue("$c", w.size in 1000..Sounds.RATE / 3); assertEquals(0, w.first().toInt()); assertTrue(abs(w.last().toInt()) < 300); assertTrue(w.maxOf { abs(it.toInt()) } in 4000..12000) } }

    @Test fun colourStepsStayInRange() { var got = listOf(0f, 0f, 0f); fun go(n: String, from: List<Float>) { tintSteps(from) { h, s, v -> got = listOf(h, s, v) }.first { it.label == n }.action() }
        go("Più chiaro", listOf(.5f, .5f, .95f)); assertEquals(1f, got[2], 0f); go("Tinta precedente", listOf(0f, 1f, 1f)); assertEquals(23 / 24f, got[0], .001f); go("Tinta successiva", listOf(.99f, 1f, 1f)); assertTrue(got[0] < .05f); go("Meno intenso", listOf(0f, .05f, 1f)); assertEquals(0f, got[1], 0f) }

    @Test fun discShortcutKeepsTheColours() { fun at(p: IntArray, x: Int, y: Int) = p[y * 128 + x].let { listOf(it and 255, it shr 8 and 255, it shr 16 and 255) }
        for (h in listOf(0f, .13f, .4f, .66f, .9f)) { val px = com.enricomika.prodraw.ui.discPixels { s, v -> androidx.compose.ui.graphics.Color(com.enricomika.prodraw.engine.hsvToRgb(h, s, v)) }
            // Al centro del disco c'è metà intensità e metà luce.
            val c = androidx.compose.ui.graphics.Color(com.enricomika.prodraw.engine.hsvToRgb(h, .5f, .5f)).convert(androidx.compose.ui.graphics.colorspace.ColorSpaces.DisplayP3); val want = listOf(c.red, c.green, c.blue).map { it * 255 }
            at(px, 64, 64).zip(want).forEach { (a, b) -> assertEquals("tinta $h", b, a.toFloat(), 4f) }; assertTrue("in alto a sinistra il bianco", at(px, 19, 19).min() > 220); assertTrue("in basso il nero", at(px, 64, 127).max() < 12) } }
}
