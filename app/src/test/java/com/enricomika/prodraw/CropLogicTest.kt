package com.enricomika.prodraw

import com.enricomika.prodraw.brush.Brush
import com.enricomika.prodraw.brush.P
import com.enricomika.prodraw.engine.IRect
import com.enricomika.prodraw.engine.V
import com.enricomika.prodraw.input.Frame
import com.enricomika.prodraw.input.Marks
import org.junit.Assert.*
import org.junit.Test

class CropLogicTest {
    private val f = Frame(V(500f, 400f), 1000f, 800f)
    private fun near(a: V, x: Float, y: Float) { assertEquals(x, a.x, .05f); assertEquals(y, a.y, .05f) }

    @Test fun edgesMoveAndTheOppositeStays() {
        assertEquals(1 to 1, f.grip(V(995f, 795f), 20f)); assertEquals(-1 to 0, f.grip(V(5f, 400f), 20f)); assertEquals(0 to 0, f.grip(V(500f, 300f), 20f))
        val n = f.drag(1 to 1, V(1000f, 800f), V(900f, 600f), false, null); near(n.corners[0], 0f, 0f); near(n.corners[2], 900f, 600f)
        val l = f.drag(-1 to 0, V(0f, 400f), V(100f, 450f), false, null); near(l.corners[0], 100f, 0f); near(l.corners[2], 1000f, 800f)
        val tiny = f.drag(1 to 1, V(1000f, 800f), V(-500f, -500f), false, null); assertEquals(Frame.MIN, tiny.w, 0f); near(tiny.corners[0], 0f, 0f) }

    @Test fun lockedKeepsTheRatio() {
        for (g in listOf(1 to 1, -1 to 1, 1 to 0, 0 to -1)) { val n = f.drag(g, V(0f, 0f), V(-130f * g.first, -90f * g.second), true, null); assertEquals("$g", 1.25f, n.ratio, 1e-3f); assertTrue(n.w < 1000f) }
        near(f.drag(1 to 1, V(1000f, 800f), V(500f, 400f), true, null).corners[0], 0f, 0f)
        assertEquals(Frame.MIN, f.drag(1 to 1, V(1000f, 800f), V(-900f, -900f), true, null).h, .01f)
        val s = f.shaped(1f); assertEquals(800f, s.w, 0f); assertEquals(800f, s.h, 0f); assertEquals(500f, f.shaped(2f).h, 0f) }

    @Test fun snapsToCanvasAndContent() {
        val m = Marks(1000f, 800f, listOf(IRect(200, 100, 600, 500)), 12f); val half = Frame(V(300f, 300f), 300f, 300f)
        near(half.drag(1 to 1, V(450f, 450f), V(593f, 508f), false, m).corners[2], 600f, 500f)
        near(half.drag(1 to 1, V(450f, 450f), V(560f, 460f), false, m).corners[2], 560f, 460f)
        near(half.drag(0 to 0, V(0f, 0f), V(195f, 0f), false, m).c, 500f, 300f) // il centro della tela
        near(half.drag(0 to 0, V(0f, 0f), V(-145f, -146f), false, m).corners[0], 0f, 0f)
        val k = half.drag(1 to 1, V(450f, 450f), V(595f, 595f), true, m); assertEquals(1f, k.ratio, 1e-4f); assertEquals(600f, k.corners[2].x, .05f)
        assertEquals(listOf(true to 600f, false to 500f), m.touched(half.drag(1 to 1, V(450f, 450f), V(593f, 508f), false, m)))
        val turned = half.copy(turn = .3f); assertEquals("girato non si aggancia", turned.drag(1 to 0, turned.at(150f, 0f), turned.at(293f, 0f), false, null), turned.drag(1 to 0, turned.at(150f, 0f), turned.at(293f, 0f), false, m)); assertTrue(m.touched(turned).isEmpty()) }

    @Test fun turnedFrameDragsAlongItsSides() {
        val t = f.copy(turn = .4f); val a = t.corners[0]; val n = t.drag(1 to 1, t.at(500f, 400f), t.at(300f, 100f), false, null); near(n.corners[0], a.x, a.y); assertEquals(800f, n.w, .05f); assertEquals(500f, n.h, .05f); assertEquals(.4f, n.turn, 0f) }

    @Test fun insideLeavesNoEmptyCorners() {
        for (turn in listOf(-.7f, -.2f, .05f, .5f, .78f)) for (c in listOf(V(500f, 400f), V(200f, 700f), V(1200f, 100f))) { val n = Frame(c, 1000f, 800f, turn).inside(1000f, 800f)
            assertTrue("$turn $c", n.fits(1000f, 800f)); assertEquals(1.25f, n.ratio, .01f); assertEquals(turn, n.turn, 0f) }
        assertSame(f, f.inside(1000f, 800f)); assertTrue(f.copy(turn = .1f).inside(1000f, 800f).w > 850f) }

    @Test fun sizeSliderInvertsTheDiameter() {
        val b = Brush("x", "x", "x", values = mapOf(P.MIN_SIZE to 2f, P.MAX_SIZE to 200f)); for (s in listOf(0f, .1f, .5f, 1f)) assertEquals(s, b.sizeFor(b.diameter(s)), 1e-3f)
        assertEquals(1f, b.sizeFor(900f), 0f); assertEquals(0f, b.sizeFor(.1f), 0f) }
}
