package com.enricomika.prodraw

import com.enricomika.prodraw.io.Import
import com.enricomika.prodraw.io.Palette
import com.enricomika.prodraw.io.Tints
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import org.junit.Assert.*
import org.junit.Test

/** Tavolozze: spostare, sostituire, i nomi dei colori e come passano nei file. */
class PaletteLogicTest {
    private val r = 0xFFFF0000.toInt(); private val g = 0xFF00FF00.toInt(); private val b = 0xFF0000FF.toInt(); private val y = 0xFFFFFF00.toInt()
    private val p = Palette("A", listOf(r, g, b), names = listOf("", "Prato"))

    @Test fun swatchesMoveInsideOnePalette() { fun go(i: Int, at: Int) = Palette.carry(listOf(p), 0, i, 0, at)[0]
        assertEquals(listOf(g, r, b), go(1, 0).colors); assertEquals("il nome segue il colore", "Prato", go(1, 0).given(0)); assertEquals(listOf(g, b, r), go(0, 3).colors); assertEquals(listOf(g, r, b), go(0, 2).colors)
        for (i in 0..2) { assertEquals("al suo posto", p, go(i, i)); assertEquals("subito dopo di sé", p, go(i, i + 1)) } }

    @Test fun swatchesMoveBetweenPalettes() { val q = Palette("B", listOf(y, g)); val l = Palette.carry(listOf(p, q), 0, 1, 1, 0)
        assertEquals(listOf(r, b), l[0].colors); assertEquals("quello che c'era già non si ripete", listOf(g, y), l[1].colors); assertEquals("Prato", l[1].given(0))
        val m = Palette.carry(listOf(p, q), 0, 0, 1, 2); assertEquals(listOf(y, g, r), m[1].colors); assertEquals("Prato", m[0].given(0))
        assertEquals("anche in una vuota", listOf(b), Palette.carry(listOf(p, Palette("C", emptyList())), 0, 2, 1, 0)[1].colors) }

    @Test fun palettesMove() { val l = listOf("a", "b", "c").map { Palette(it, listOf(r)) }; fun go(i: Int, at: Int) = Palette.shift(l, i, at).joinToString("") { it.name }
        assertEquals("cab", go(2, 0)); assertEquals("bca", go(0, 3)); assertEquals("bac", go(0, 2)); assertEquals("abc", go(1, 1)); assertEquals("abc", go(1, 2)) }

    @Test fun replaceRenameRemove() { val s = p.swap(1, y); assertEquals(listOf(r, y, b), s.colors); assertEquals("il nome vecchio non vale più", "", s.given(1)); assertEquals("Giallo", s.label(1)); assertSame(p, p.swap(1, g))
        assertEquals("il doppione sparisce", listOf(b, g), p.swap(0, b).colors); assertEquals("Prato", p.swap(0, b).given(1))
        val n = p.rename(2, "  Notte "); assertEquals(listOf("", "Prato", "Notte"), n.names); assertEquals(listOf("", "Prato"), n.rename(2, "").names); assertEquals(listOf("", "Notte"), n.minus(1).names); assertEquals(listOf(r, g, b), p.plus(r).minus(2).plus(r, at = 0).plus(b).colors)
        assertEquals(listOf(r, g), Palette("x", listOf(r, g, r), names = listOf("a", "", "c")).tidy().colors) }

    @Test fun everyColourHasASensibleName() { for ((c, n) in listOf(r to "Rosso", b to "Blu", 0xFF000000.toInt() to "Nero", -1 to "Bianco", 0xFF808080.toInt() to "Grigio", 0xFF1F2937.toInt() to "Blu notte")) assertEquals(n, Tints.name(c))
        fun has(c: Long, vararg w: String) = Tints.name(c.toInt()).let { n -> assertTrue("%06X: $n".format(c and 0xFFFFFF), w.any { it in n }) }
        has(0xFF0A3D0A, "Verde"); has(0xFFFF8800, "Aranci"); has(0xFFEE0000, "Rosso"); has(0xFF0000CC, "Blu", "Cobalto"); has(0xFF777777, "Grigio"); has(0xFFFEFEFE, "Bianco"); has(0xFF22BB22, "Verde") }

    @Test fun namesTravelInFiles() { val none = { _: FloatArray -> 0 }; val q = Palette("Mia", listOf(r, g, b), names = listOf("", "Prato", "Notte fonda")); assertEquals(listOf(q), Import.palettes(Import.toAse(q), "x.ase", none))
        // Un .aco con i nomi: prima l'elenco semplice, poi lo stesso con i nomi.
        val o = ByteArrayOutputStream(); val d = DataOutputStream(o); val l = listOf(r to "Fuoco", b to "Swatch 2")
        for (v in 1..2) { d.writeShort(v); d.writeShort(l.size); for ((c, n) in l) { d.writeShort(0); for (s in listOf(16, 8, 0)) d.writeShort((c shr s and 255) * 257); d.writeShort(0); if (v == 2) { d.writeShort(0); d.writeShort(n.length + 1); d.writeChars(n); d.writeShort(0) } } }
        assertEquals(listOf(Palette("x", listOf(r, b), names = listOf("Fuoco"))), Import.palettes(o.toByteArray(), "x.aco", none)) }
}
