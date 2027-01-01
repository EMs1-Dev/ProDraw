package com.enricomika.prodraw

import com.enricomika.prodraw.brush.Brush
import com.enricomika.prodraw.engine.*
import org.junit.Assert.*
import org.junit.Test

/** I ricordi dei tratti, senza schermo né GPU. */
class TracesLogicTest {
    private val a = Ink(0xFFFF0000.toInt(), 20f, 1f, Brush("a", "a", "a")); private val b = Ink(0xFF0000FF.toInt(), 30f, .5f, Brush("b", "b", "b"))
    private val w = 600; private val h = 500
    private fun put(t: Traces?, r: IRect, ink: Ink, way: Traces.Companion.Way = Traces.Companion.Way.PAINT, color: Int = 0): Traces? { val full = { _: Int, _: Int -> 255 }; return Traces.after(t, w, h, IRect(r.l / 4, r.t / 4, r.r / 4, r.b / 4), full, full, way, ink, color) }

    @Test fun theLastStrokeWins() { val one = put(null, IRect(0, 0, 400, 400), a)!!; assertEquals(a, one.at(w, h, 300, 300)); assertNull(one.at(w, h, 500, 300)); val two = put(one, IRect(200, 200, 300, 300), b)!!; assertEquals(b, two.at(w, h, 250, 250)); assertEquals(a, two.at(w, h, 100, 100)); assertEquals("il primo non è cambiato", a, one.at(w, h, 250, 250)); assertEquals(setOf(a, b), two.inks.toSet()) }
    @Test fun erasingForgets() { val t = put(put(null, IRect(0, 0, 400, 400), a), IRect(0, 0, 400, 400), b, Traces.Companion.Way.WIPE); assertNull(t?.at(w, h, 100, 100)) }
    @Test fun tintingKeepsTheBrush() { val t = put(put(null, IRect(0, 0, 400, 400), a), IRect(0, 0, 600, 500), b, Traces.Companion.Way.TINT, 0xFF00FF00.toInt())!!; assertEquals(a.copy(color = 0xFF00FF00.toInt()), t.at(w, h, 100, 100)); assertNull("dove non c'erano tratti non ne nascono", t.at(w, h, 500, 450)) }
    @Test fun nearMissesAreFound() { val t = put(null, IRect(100, 100, 120, 120), a)!!; assertNull(t.at(w, h, 126, 110, 1)); assertEquals(a, t.at(w, h, 126, 110, 3)); assertNull(t.at(w, h, 300, 300, 3)); assertNull("fuori dalla tela", t.at(w, h, -5, 9000, 2)) }
}
