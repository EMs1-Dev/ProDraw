package com.enricomika.prodraw

import com.enricomika.prodraw.ui.share
import org.junit.Assert.*
import org.junit.Test

/** Le pillole componibili, senza schermo. */
class DecksLogicTest {
    private val base = Deck.base(true, false); private fun p(x: Part) = Piece(x); private val all get() = base.values.flatten()
    private fun keys(p: Pills) = p.mapValues { (_, v) -> v.map { it.key } }

    @Test fun theStartIsWhatItAlwaysWas() { assertEquals(listOf(Spot.TOP_START, Spot.START, Spot.TOP_END).toSet(), base.keys); assertEquals(setOf(Spot.TOP, Spot.BOTTOM, Spot.END), Deck.base(false, true).keys)
        assertEquals(listOf("SIZE", "PICK", "OPACITY", "UNDO", "REDO", "QUICK"), keys(base)[Spot.START]); assertEquals(16, all.size)
        for (k in Deck.Kind.entries) for (w in listOf(true, false)) for (r in listOf(true, false)) Deck.base(w, r, k).let { assertEquals("$k", it, Deck.sane(it)); assertTrue(p(Part.GALLERY) in it.values.flatten()) } }

    @Test fun piecesMove() { val a = Deck.put(base, p(Part.UNDO), Spot.TOP_START, 1); assertEquals(listOf("GALLERY", "UNDO", "ACTIONS", "ADJUST", "SELECT", "TRANSFORM"), keys(a)[Spot.TOP_START]); assertFalse(p(Part.UNDO) in a[Spot.START]!!); assertEquals(all.toSet(), a.values.flatten().toSet())
        assertEquals("avanti nella stessa pillola", listOf("PICK", "OPACITY", "SIZE", "UNDO", "REDO", "QUICK"), keys(Deck.put(base, p(Part.SIZE), Spot.START, 3))[Spot.START]); assertEquals("indietro", listOf("REDO", "SIZE", "PICK", "OPACITY", "UNDO", "QUICK"), keys(Deck.put(base, p(Part.REDO), Spot.START, 0))[Spot.START])
        assertEquals("subito prima o dopo di sé non cambia niente", base, Deck.put(base, p(Part.PICK), Spot.START, 1)); assertEquals(base, Deck.put(base, p(Part.PICK), Spot.START, 2)); assertEquals("in un posto libero nasce una pillola", listOf("act:MIRROR"), keys(Deck.put(base, Piece.act(Act.MIRROR), Spot.BOTTOM))[Spot.BOTTOM])
        assertEquals("lo scambio", base[Spot.START], Deck.carry(base, Spot.START, Spot.TOP_END)[Spot.TOP_END]); assertFalse("in un posto libero si sposta", Spot.START in Deck.carry(base, Spot.START, Spot.END)) }

    @Test fun theWayBackIsNeverLost() { assertEquals(base, Deck.take(base, p(Part.ACTIONS))); var x = base; for (i in all) x = Deck.take(x, i); assertEquals(mapOf(Spot.TOP_START to listOf("ACTIONS")), keys(x)); assertEquals(listOf("ACTIONS"), keys(Deck.sane(emptyMap())).values.single())
        assertEquals("i doppioni spariscono", 1, Deck.sane(mapOf(Spot.TOP to listOf(p(Part.UNDO), p(Part.UNDO)), Spot.END to listOf(p(Part.UNDO)))).values.flatten().count { it == p(Part.UNDO) }) }

    @Test fun decksAreSaved() { val d = listOf(Deck("Una"), Deck("Due “strana”", Deck.put(base, Piece.own("file:x|y \"z\""), Spot.BOTTOM_END), null)); assertEquals(d, Deck.read(Deck.write(d))); assertNull(Deck.read(null)); assertNull(Deck.read("{")); assertNull(Deck.read("[]"))
        val odd = Deck.read("""[{"n":"x","wide":{"TOP":["UNDO","act:VIENE_DAL_FUTURO","OTHER","act:UNDO","brush:b"],"ALTROVE":["REDO"]}}]""")!![0].wide!!; assertEquals("ciò che non si conosce si salta", listOf("ACTIONS", "UNDO", "brush:b"), keys(odd)[Spot.TOP]) }

    @Test fun theSideBarChangesSide() { val d = Deck("x", Deck.put(base, Piece.act(Act.SAVE), Spot.END), null).flipped(); assertEquals(listOf("act:SAVE"), keys(d.wide!!)[Spot.START]); assertEquals(6, d.wide!![Spot.END]!!.size); assertNull(d.slim) }
    @Test fun everyActionHasOnePlace() { assertEquals(Piece.all.size, Piece.all.map { it.key }.toSet().size); for (x in Piece.all) assertEquals(x, Piece.of(x.key)); assertEquals("nessuna azione resta fuori", Act.entries.size - 1, Piece.all.count { it.part == Part.OTHER } + 8) }
    @Test fun crowdedPillsShareTheEdge() { assertEquals(listOf(10, 20), share(listOf(10, 20), 30)); assertEquals(listOf(40, 30, 40), share(listOf(300, 30, 200), 110)); assertEquals(listOf(0, 0), share(listOf(5, 5), -3)) }
}
