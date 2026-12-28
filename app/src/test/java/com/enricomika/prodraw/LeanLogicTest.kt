package com.enricomika.prodraw

import com.enricomika.prodraw.brush.*
import com.enricomika.prodraw.engine.*
import kotlin.math.PI
import kotlin.math.abs
import org.junit.Assert.*
import org.junit.Test

/** Inclinazione della penna, specchi separati, fusioni tra le due punte e ricerca delle punte. */
class LeanLogicTest {
    private val b = Brush("t", "t", "t", values = mapOf(P.STREAMLINE to 0f, P.SPACING to .1f))
    private fun run(b: Brush, lean: Float, seed: Int = 7) = StrokeBuilder(StrokeSpec(b, 40f, -1, seed, true), -1f).let { s -> for (i in 0..40) s.add(Pt(i * 5f, 0f, 1f, lean / 180f * PI.toFloat(), t = i * 8L)); s.finish(); s.out }
    private fun Dabs.at(i: Int) = data.copyOfRange(i * Dabs.STRIDE, (i + 1) * Dabs.STRIDE)
    private fun dab(b: Brush, lean: Float) = run(b, lean).let { it.at(it.n / 2) }

    @Test fun theStartAngleDecidesWhenTheTiltCounts() { val t = b.with(P.TILT_SIZE, 1f)
        assertEquals("com'è sempre stato", 20f, dab(t, 28f)[2], .1f); assertTrue(dab(t, 35f)[2] > 22f); assertEquals(40f, dab(t, 70f)[2], .1f)
        val late = t.with(P.TILT_FROM, 50f); assertEquals(20f, dab(late, 48f)[2], .1f); assertTrue(dab(late, 60f)[2] in 25f..36f); assertEquals("di piatto è sempre pieno", 40f, dab(late, 70f)[2], .1f)
        assertTrue(dab(t.with(P.TILT_FROM, 0f), 10f)[2] > 22f)
        // Con il valore di fabbrica l'effetto è lo stesso di prima: da mezzo radiante a uno e due.
        for (d in listOf(20f, 33f, 45f, 60f, 80f)) assertEquals("$d gradi", 20f * (1 + ((d / 180f * PI.toFloat() - .5f) / .7f).coerceIn(0f, 1f)), dab(t, d)[2], .02f) }

    @Test fun gradationAndGrainFollowTheTilt() { val t = b.with(P.TILT_GRADE, .8f).with(P.TILT_SIZE, 2f)
        assertEquals(0f, dab(t, 10f)[16]); assertEquals(.8f, dab(t, 75f)[16], .001f); assertEquals("la trama resta della sua misura", 1f, dab(t, 75f)[17]); assertEquals("o cresce con il timbro", 3f, dab(t.with(P.TILT_GRAIN, 1f), 75f)[17], .001f); assertEquals(2f, dab(t.with(P.TILT_GRAIN, .5f), 75f)[17], .001f)
        val m = dab(b, 75f); assertEquals(0f, m[16]); assertEquals(1f, m[17]) }

    @Test fun theTwoMirrorsAreSeparate() { fun signs(b: Brush) = run(b, 0f).let { d -> (0 until d.n).map { i -> d.at(i).let { (it[11] < 0) to (abs(it[3]) > 1f) } }.toSet() }
        assertEquals(setOf(false to false), signs(b)); assertEquals("di lato", setOf(false to false, true to false), signs(b.with(P.FLIP, 1f)))
        assertEquals("dall'alto in basso: di lato e mezzo giro", setOf(false to false, true to true), signs(b.with(P.FLIP_Y, 1f))); assertEquals(4, signs(b.with(P.FLIP, 1f).with(P.FLIP_Y, 1f)).size) }

    @Test fun dualBlendsHaveTheirOwnNumbers() { assertEquals(1f, dualOf(Blend.MULTIPLY)); assertEquals(3f, dualOf(Blend.COLOR_BURN)); assertEquals(4f, dualOf(Blend.LINEAR_BURN))
        for (x in Blend.entries.filter { it.id in 1..21 }) assertTrue(x.name, dualOf(x) in P.DUAL_MODE.min..P.DUAL_MODE.max); assertEquals(DUAL_BLEND + Blend.SCREEN.id.toFloat(), dualOf(Blend.SCREEN)) }

    @Test fun tipsAreFoundByNameAndByBrush() { val list = listOf(b.copy(id = "1", name = "Carboncino", shape = "punta-ruvida"), b.copy(id = "2", name = "Tempera à l'eau", shape = "file:tips/a.png", dual = b.copy(name = "Sabbia", shape = "file:tips/b.png")), b.copy(id = "3", name = "Altra", shape = "file:tips/a.png"))
        fun find(q: String) = tipHits(Textures.shapes, list, q) { listOf(it.shape) }
        assertEquals(Textures.shapes.keys + setOf("file:tips/a.png", "file:tips/b.png"), find("").map { it.key }.toSet()); assertEquals("spugna", find("SPUG").first().key); assertEquals("dal pennello che la usa", listOf("punta-ruvida"), find("carbon").map { it.key })
        assertEquals("senza badare agli accenti", listOf("file:tips/a.png", "file:tips/b.png"), find("tempera a").map { it.key }); assertEquals("Tempera à l'eau", find("tempera")[0].name); assertEquals(listOf("Tempera à l'eau", "Altra"), find("altra").first { it.key.endsWith("a.png") }.brushes); assertTrue(find("inesistente").isEmpty())
        assertEquals("prima chi ce l'ha nel nome", "stella", tipHits(Textures.shapes, listOf(b.copy(name = "Stella cadente", shape = "macchia")), "stella") { listOf(it.shape) }.first().key) }
}
