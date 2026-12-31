package com.enricomika.prodraw

import com.enricomika.prodraw.engine.IRect
import com.enricomika.prodraw.engine.Masks
import com.enricomika.prodraw.engine.V
import com.enricomika.prodraw.input.Steps
import com.enricomika.prodraw.input.TMode
import com.enricomika.prodraw.input.TransformBox
import kotlin.math.PI
import org.junit.Assert.*
import org.junit.Test

/** Il riquadro di Trasforma: misure scritte, riquadro girato, pieghe e passi. */
class BoxLogicTest {
    private val box = TransformBox.of(IRect(100, 200, 300, 260), 1000, 1000)
    private fun near(a: V, b: V, e: Float = .05f) = assertTrue("$a invece di $b", (a - b).len < e)
    /** Dove finisce il punto [p] dell'originale, letto dai triangoli del motore. */
    private fun where(b: TransformBox, p: V): V { val m = b.mesh(); var best = 1e9f; var out = V(0f, 0f)
        for (t in m.indices step 15) { val q = List(3) { k -> V(m[t + k * 5 + 3] * b.texW, m[t + k * 5 + 4] * b.texH) }; val o = List(3) { k -> V(m[t + k * 5] / m[t + k * 5 + 2], m[t + k * 5 + 1] / m[t + k * 5 + 2]) }
            val a = q[1] - q[0]; val c = q[2] - q[0]; val d = p - q[0]; val det = a.x * c.y - c.x * a.y; val u = (d.x * c.y - c.x * d.y) / det; val v = (a.x * d.y - d.x * a.y) / det; val far = maxOf(-u, -v, u + v - 1, 0f)
            if (far < best) { best = far; out = o[0] + (o[1] - o[0]) * u + (o[2] - o[0]) * v } }
        return out }

    @Test fun sizeAndAngleAreExact() {
        val b = box.sized(80f, 90f); assertEquals(80f, b.width, .01f); assertEquals(90f, b.height, .01f); near(box.center, b.center)
        val t = b.rotate((30 * PI / 180).toFloat()).sized(120f, 10f); assertEquals(120f, t.width, .01f); assertEquals(10f, t.height, .01f); assertEquals(30f, (t.angle * 180 / PI).toFloat(), .01f)
        val w = box.startWarp(4).sized(400f, 60f); near(V(0f, 230f), w.warp!![4] * (1 / 3f) + w.warp!![8] * (2 / 3f) + V(0f, 0f) - V(0f, w.warp!![4].y / 3 + w.warp!![8].y * 2 / 3 - 230f)); assertEquals(400f, w.width, .01f) }

    @Test fun fitShowsAllAndFillLeavesNoGap() { val b = box.rotate(.4f); val a = b.fitTo(1000, 800); assertEquals(1000f, a.width, .05f); assertEquals(300f, a.height, .05f); near(V(500f, 400f), a.center)
        val f = b.fitTo(1000, 800, true); assertEquals(800f, f.height, .05f); assertEquals(800f * 200 / 60, f.width, .1f); near(V(500f, 400f), f.center); assertEquals(0f, f.angle, 1e-4f) }

    @Test fun turningTheFrameLeavesContentStill() {
        for (start in listOf(box, box.rotate(.7f), box.flip(true).rotate(-.4f).move(V(30f, -20f)))) for (a in listOf(0f, .5f, -1.2f)) {
            val f = start.framed(a)!!; assertEquals(a, f.angle, 1e-3f); for (p in listOf(V(100f, 200f), V(300f, 260f), V(170f, 215f))) near(where(start, p), where(f, p))
            // Da lì in poi le modifiche seguono gli assi nuovi, e i testi hanno la stessa trasformazione dei pixel.
            val g = f.sized(f.width * 2, f.height).rotate(.2f); val m = g.affine()!!; val p = V(170f, 215f); near(V(m[0] * p.x + m[2] * p.y + m[4], m[1] * p.x + m[3] * p.y + m[5]), where(g, p)) }
        assertNull(box.dragCorner(0, V(50f, 90f), TMode.DISTORT).framed(0f)); assertEquals(box, box.rotate(1f).framed(0f)!!.reset()) }

    @Test fun frameHugsTheContour() { // un rombo: dritto è largo quanto la diagonale, girato di 45° quanto il lato
        val w = 200; val m = ByteArray(w * w) { val x = it % w; val y = it / w; if (kotlin.math.abs(x + .5f - 100) + kotlin.math.abs(y + .5f - 100) <= 50) 1 else 0 }
        val b = Masks.bounds(m, w, w); val hull = TransformBox.hull(Masks.rims(m, w, w, b)); assertTrue("${hull.size}", hull.size in 4..120)
        val t = TransformBox.of(b, w, w, hull); assertEquals(100f, t.width, 1f); val f = t.framed((PI / 4).toFloat())!!; assertEquals(71.5f, f.width, 1.2f); assertEquals(71.5f, f.height, 1.2f); assertEquals(100f, f.framed(0f)!!.width, 1.2f) }

    @Test fun foldedMeshHonoursDepth() {
        val b = box.startWarp(4); fun first(t: TransformBox) = t.mesh().let { V(it[3], it[4]) }
        assertEquals(V(.1f, .2f), first(b)); val c = b.layer(0, 1); assertNotEquals(V(.1f, .2f), first(c)); assertEquals(b.mesh().size, c.mesh().size); assertEquals(b.mesh().toList().chunked(15).toSet(), c.mesh().toList().chunked(15).toSet())
        val last = c.mesh().takeLast(15); assertEquals(.1f, last[3], .02f); assertEquals(.2f, last[4], .02f)
        assertEquals(1, c.startWarp(6).depth!![0]); assertNull(c.layer(0, 0).depth); assertEquals(1, c.startWarp(8).depth!!.max()) }

    @Test fun stepsGoBackAndForth() {
        val s = Steps<Int>(3); var v = 0; fun go(n: Int, k: String? = null) { s.mark(v, k); v = n }
        go(1); go(2, "w"); go(25, "w"); assertEquals(1, s.open("w")); go(256, "w"); assertNull(s.open("h")); v = s.undo(v)!!; assertEquals(1, v); v = s.redo(v)!!; assertEquals(256, v); assertFalse(s.canRedo)
        go(3, "w"); s.seal(); go(4, "w"); v = s.undo(v)!!; assertEquals(3, v); go(9); assertFalse(s.canRedo); go(10); go(11); repeat(3) { v = s.undo(v)!! }; assertNull(s.undo(v)); assertEquals(3, v) }

    @Test fun sameLookDifferentFrame() {
        assertTrue(box.looks(box)); assertFalse(box.looks(box.move(V(1f, 0f)))); assertFalse(box.looks(box.rotate(.01f))); assertFalse(box.looks(box.flip(true))); assertTrue(box.looks(box.move(V(5f, 3f)).move(V(-5f, -3f))))
        val w = box.startWarp(4); assertTrue("la maglia appena aperta non cambia niente", box.looks(w)); assertTrue(w.looks(box)) }

    @Test fun insideAndOutside() {
        assertTrue(box.holds(V(200f, 230f))); assertFalse(box.holds(V(99f, 230f))); val r = box.rotate((PI / 4).toFloat()); assertTrue(r.holds(r.center)); assertFalse("angolo dell'ingombro", r.holds(V(120f, 300f))); assertTrue(box.startWarp(4).holds(V(299f, 201f))); assertFalse(box.startWarp(4).holds(V(301f, 201f))) }

    @Test fun droppedStepsDoNotComeBack() {
        val s = Steps<Int>(); s.mark(1); s.mark(2); s.mark(3); assertEquals(listOf(1, 2, 3), s.trail); assertEquals(3, s.drop()); assertFalse(s.canRedo); assertEquals(2, s.undo(3)); assertEquals(listOf(1), s.trail); assertTrue(s.canRedo); s.drop(); assertNull(s.drop()) }

    /** La cornice si stringe attorno a un disegno storto, senza muoverlo; a uno già dritto, o tondo, non fa niente. */
    @Test fun theFrameHugsATiltedDrawing() { val a = .35f; val r = TransformBox.rect(IRect(100, 100, 500, 220)); val c = V(300f, 160f); fun turn(p: V): V { val d = p - c; return V(c.x + d.x * kotlin.math.cos(a) - d.y * kotlin.math.sin(a), c.y + d.x * kotlin.math.sin(a) + d.y * kotlin.math.cos(a)) }
        val h = r.map(::turn); val b = TransformBox.of(IRect(h.minOf { it.x }.toInt(), h.minOf { it.y }.toInt(), h.maxOf { it.x }.toInt() + 1, h.maxOf { it.y }.toInt() + 1), 1000, 1000, h); val n = b.hugged()!!
        assertEquals(a, n.angle, .01f); assertEquals(400f, n.width, 2f); assertEquals(120f, n.height, 2f); assertTrue("il disegno non si muove", n.looks(b)); assertTrue(n.hugged()!!.looks(n)); assertEquals(n.angle, n.hugged()!!.angle, .001f)
        // Tirando un lato si allunga lungo la sua direzione: resta un rettangolo.
        val m = n.dragSide(1, n.mid(1) + (n.mid(1) - n.center), TMode.FREE).affine()!!; val q = h.map { V(m[0] * it.x + m[2] * it.y + m[4], m[1] * it.x + m[3] * it.y + m[5]) }; val u = q[1] - q[0]; val v = q[3] - q[0]; assertEquals(0f, (u.x * v.x + u.y * v.y) / (u.len * v.len), .01f)
        val straight = TransformBox.of(IRect(10, 10, 200, 90), 300, 300); assertEquals(0f, straight.hugged()!!.angle, 0f); val round = TransformBox.of(IRect(0, 0, 200, 200), 300, 300, List(64) { val t = it * 6.2831855f / 64; V(100 + 100 * kotlin.math.cos(t), 100 + 100 * kotlin.math.sin(t)) }); assertEquals(0f, round.hugged()!!.angle, 0f) }
}
