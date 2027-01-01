package com.enricomika.prodraw

import com.enricomika.prodraw.brush.Defaults
import com.enricomika.prodraw.brush.Drive
import com.enricomika.prodraw.brush.Group
import com.enricomika.prodraw.brush.MINE
import com.enricomika.prodraw.brush.P
import com.enricomika.prodraw.brush.kept
import com.enricomika.prodraw.brush.shown
import com.enricomika.prodraw.brush.tipHits
import com.enricomika.prodraw.brush.title
import com.enricomika.prodraw.engine.Blend
import com.enricomika.prodraw.engine.Filter
import com.enricomika.prodraw.engine.Solids
import com.enricomika.prodraw.engine.Textures
import com.enricomika.prodraw.io.Format
import com.enricomika.prodraw.io.Tints
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Le traduzioni: che ci siano tutte, che tengano i valori al loro posto, e che i nomi salvati non cambino con la lingua. */
class LangLogicTest {
    private val en = Lang.parse(File("src/main/assets/lang/en.po").readText())
    @After fun back() = Lang.use("it", emptyMap())
    private fun english() = Lang.use("en", en)

    private val lit = "\"((?:[^\"\\\\]|\\\\.)*)\""
    private fun plain(s: String) = Regex("\\\\(.)").replace(s) { if (it.groupValues[1] == "n") "\n" else it.groupValues[1] }
    private val code by lazy { File("src/main/java").walk().filter { it.extension == "kt" && it.name != "Lang.kt" }.map { it.readText() }.toList() }
    /** Le chiavi scritte nel codice, con il contesto davanti se c'è. */
    private val keys by lazy { code.flatMap { s -> Regex("\\btr\\($lit").findAll(s).map { plain(it.groupValues[1]) } + Regex("\\btrc\\($lit, $lit").findAll(s).map { plain(it.groupValues[1]) + "\u0004" + plain(it.groupValues[2]) } }.toSet() }
    /** Le etichette fisse, tradotte solo quando si mostrano. */
    private val labels by lazy { Act.entries.map { it.raw } + Gesture.entries.map { it.raw } + Blend.entries.map { it.raw } + Filter.entries.map { it.raw } + Filter.entries.flatMap { f -> f.knobs.flatMap { it.raw.split(": ") } } + Solids.entries.map { it.raw } +
        Group.entries.map { it.raw } + P.entries.map { it.raw } + Drive.entries.map { it.raw } + SelTool.entries.map { it.raw } + Format.entries.map { it.raw }.filter { it !in setOf("PNG", "JPEG", "PSD", "TIFF", "PDF") } + com.enricomika.prodraw.ui.Setup.entries.map { it.raw } + com.enricomika.prodraw.io.FingerMode.entries.map { it.raw } +
        com.enricomika.prodraw.engine.Move.entries.map { it.raw } + com.enricomika.prodraw.engine.Ambient.entries.map { it.raw } + com.enricomika.prodraw.engine.GuideType.entries.map { it.raw } + com.enricomika.prodraw.engine.SymType.entries.map { it.raw } + com.enricomika.prodraw.engine.Loop.entries.map { it.raw } +
        com.enricomika.prodraw.io.LapseQuality.entries.map { it.raw } + com.enricomika.prodraw.io.FilmQuality.entries.map { it.raw } + com.enricomika.prodraw.io.PdfQuality.entries.map { it.raw } + com.enricomika.prodraw.input.TMode.entries.map { it.raw } + LapseLook.entries.map { it.raw } +
        com.enricomika.prodraw.engine.Scene.SETS.map { it.first } + Textures.shapes.values + Textures.grains.values + Defaults.words }

    @Test fun nothingIsLeftUntranslated() { assertTrue("poche chiavi: ${keys.size}", keys.size > 1000)
        val miss = (keys + labels).filter { k -> k !in en && Regex("\\p{L}{2}").containsMatchIn(k.replace(Regex("%\\d"), "")) }; assertTrue("${miss.size} testi senza traduzione: ${miss.take(20)}", miss.isEmpty()) }

    /** Un testo tra virgolette con parole italiane, fuori da tr(): qualcuno se n'è dimenticato. */
    @Test fun noItalianOutsideTheTranslation() { val word = Regex("(^|[ “])(il|la|gli|di|un|una|con|non|del|della|nel|che|è|sono|questo|questa|livello|disegno|pennello)( |$)")
        val bad = File("src/main/java").walk().filter { it.extension == "kt" && it.name !in setOf("Lang.kt", "Palette.kt") }.flatMap { f -> f.readLines().asSequence().map { it.trim() }.filter { !it.startsWith("//") && !it.startsWith("*") && !it.startsWith("/*") }.flatMap { l ->
            Regex("(\\btrc?\\((?:$lit, )?)?$lit").findAll(l.substringBefore(" // ")).filter { it.groupValues[1].isEmpty() }.map { plain(it.groupValues.last()) }.filter { word.containsMatchIn(it) && '$' !in it && it !in en }.map { f.name + ": " + it } } }.toList()
            .filter { b -> listOf("Actions.kt: ", "video letto un fotogramma", "Brush.kt:  con il dito", "Panels.kt:  con il dito", "Editor.kt: disegno", "Glyphs.kt: pennello").none { it in b } }
        assertTrue(bad.joinToString("\n"), bad.isEmpty()) }

    @Test fun valuesKeepTheirPlace() { val v = Regex("%(\\d|\\.\\d+f)"); val bad = en.filter { (k, t) -> v.findAll(k).map { it.value }.sorted().toList() != v.findAll(t).map { it.value }.sorted().toList() }; assertTrue("$bad", bad.isEmpty())
        val edge = en.filter { (k, t) -> val a = k.substringAfter('\u0004'); a.startsWith(" ") != t.startsWith(" ") || a.endsWith(" ") != t.endsWith(" ") || a.endsWith("…") != t.endsWith("…") || a.count { it == '\n' } != t.count { it == '\n' } }; assertTrue("spazi o puntini diversi: $edge", edge.isEmpty())
        val old = en.keys.filter { k -> k !in keys && k !in labels && code.none { s -> "\"" + k.replace("\\", "\\\\").replace("\n", "\\n").replace("\"", "\\\"") + "\"" in s || Regex("(^|[|\n\"])[0-9A-F]{6} ${Regex.escape(k)}(?=[|\n\"])").containsMatchIn(s) } }; assertTrue("non servono più: $old", old.isEmpty()) }

    @Test fun readsThePoFormat() { val m = Lang.parse("# nota\nmsgid \"\"\nmsgstr \"\"\n\"Language: en\\n\"\n\n#: a.kt\nmsgid \"Fine\"\nmsgstr \"End\"\n\nmsgctxt \"pulsante\"\nmsgid \"Fine\"\nmsgstr \"Done\"\n\nmsgid \"\"\n\"due \"\n\"righe\\n\\\"qui\\\"\"\nmsgstr \"two \"\n\"lines\\n\\\"here\\\"\"\n\nmsgid \"vuota\"\nmsgstr \"\"\n")
        assertEquals(mapOf("Fine" to "End", "pulsante\u0004Fine" to "Done", "due righe\n\"qui\"" to "two lines\n\"here\""), m); Lang.use("en", m)
        assertEquals("End", tr("Fine")); assertEquals("Done", trc("pulsante", "Fine")); assertEquals("un contesto nuovo usa la traduzione comune", "End", trc("altro", "Fine")); assertEquals("vuota", tr("vuota")); assertEquals("mai tradotto", tr("mai tradotto")) }

    @Test fun valuesAreFilledOnce() { assertEquals("“100%2” al 5%", tr("“%1” al %2%", "100%2", 5)); assertEquals("al 100% e %.1f", tr("al 100% e %.1f")); assertEquals("a, null", tr("%1, %2", "a", null)) }

    @Test fun numbersFollowTheLanguage() { assertEquals("1,5", num("%.1f", 1.5f)); assertEquals("0,5", comma("0.5")); english(); assertEquals("1.5", num("%.1f", 1.5f)); assertEquals("0.5", comma("0.5")) }

    /** Un pennello di serie resta lo stesso in ogni lingua: cambia solo come si mostra. */
    @Test fun builtInNamesAreOnlyShownTranslated() { val b = Defaults.brushes.first { it.id == "matita-hb" }; assertEquals("Matita HB", b.title); english()
        assertEquals("HB pencil", b.title); assertEquals("Matita HB", b.name); assertEquals("My brushes", shown(MINE)); assertEquals("i nomi di chi disegna non si toccano", "Annulla", shown("Annulla"))
        assertEquals(MINE, kept("my brushes ")); assertEquals("Schizzo", kept("Sketch")); assertEquals("Alberi", kept("Alberi"))
        val names = Defaults.brushes.map { it.title }; assertEquals("due pennelli con lo stesso nome", names.size, names.toSet().size); val sets = (Defaults.sets + MINE).map(::shown); assertEquals(sets.size, sets.toSet().size)
        assertEquals(listOf("Leaf"), tipHits(Textures.shapes, Defaults.brushes, "leaf") { listOf(it.shape) }.map { it.name }.take(1)) }

    @Test fun colorsHaveEnglishNames() { assertEquals("Rosso", Tints.name(0xFFFF0000.toInt())); english(); assertEquals("Red", Tints.name(0xFFFF0000.toInt())); assertEquals("Black", Tints.name(0xFF000000.toInt())) }

    /** I suoni di conferma si scelgono dal testo dell'avviso: devono essere gli stessi in ogni lingua. */
    @Test fun messagesSoundTheSame() { val said = code.flatMap { s -> Regex("message = (?:if \\([^\\n;]*?\\) )?tr\\($lit").findAll(s).map { plain(it.groupValues[1]) } }.toSet(); assertTrue("pochi avvisi: ${said.size}", said.size > 60)
        val bad = said.filter { Cue.of(it) != Cue.of(en.getValue(it)) }; assertTrue(bad.joinToString("\n") { "${Cue.of(it)}: $it = ${en[it]}" }, bad.isEmpty())
        assertEquals("i nomi non c'entrano", Cue.OK, Cue.of("Versione “Prima del colore” salvata")); assertEquals(Cue.OK, Cue.of("Version “no color” saved")) }
}
