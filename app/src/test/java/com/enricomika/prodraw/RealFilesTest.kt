package com.enricomika.prodraw

import com.enricomika.prodraw.brush.Brush
import com.enricomika.prodraw.brush.Drive
import com.enricomika.prodraw.brush.P
import com.enricomika.prodraw.engine.*
import com.enricomika.prodraw.io.Import
import com.enricomika.prodraw.io.Models
import com.enricomika.prodraw.io.Psd
import com.enricomika.prodraw.io.Usd
import java.io.File
import java.io.RandomAccessFile
import java.nio.channels.FileChannel
import kotlin.math.abs
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

/** File veri nella cartella "test" del progetto: senza la cartella queste prove si saltano. */
class RealFilesTest {
    private fun file(end: String): File { val f = File("../test").listFiles().orEmpty().firstOrNull { it.name.endsWith(end) }; assumeTrue("manca $end", f != null); return f!! }

    @Test fun brushSet() {
        val l = Import.brushes(file(".brushset").readBytes(), "raccolta"); val b = l.map { it.brush }
        assertEquals(listOf("Anime Bokeh", "Single Spark", "Sparse Glitters", "Magic Sparkles", "A Little Bokeh", "Twinkling Lights", "Final Touches"), b.map { it.name })
        assertTrue(b[0].set, b.all { it.set == b[0].set && "Halleyvision" in it.set })
        for (x in b) println("${x.name}: ${x.diameter(x.size).toInt()} px (${x[P.MIN_SIZE].toInt()}-${x[P.MAX_SIZE].toInt()}) " + x.values.entries.joinToString { "${it.key}=${"%.2f".format(it.value)}" })
        assertEquals(Blend.ADD.id.toFloat(), b[0][P.BLEND]); assertEquals(0f, b[3][P.BLEND], 0f + 25f); assertTrue(b[5][P.JITTER] > 13f); assertEquals("girata a ogni tratto, e un po' a ogni timbro", .23f, b[4][P.SCATTER], .01f); assertTrue(b[4].on(P.SPIN_S) && !b[0].on(P.SPIN_S)); assertEquals(.454f, b[4][P.FOLLOW], .001f); assertEquals(0f, b[1][P.FOLLOW]); assertEquals(4, b.count { it[P.FOLLOW] in .2f..(.5f) }); assertEquals(1f, b[3][P.FLIP])
        assertNull(l[5].shape); assertNotNull(l[0].shape); assertNull(l[5].grain); assertEquals("", b[5].grain); assertEquals(.5f, b[5][P.HARDNESS])
        assertTrue(b.all { it.author == "Halleyvision" && it.made in 1_500_000_000_000..1_900_000_000_000 }); assertTrue(l.all { it.sign?.png != null }); assertTrue(b.none { it.on(P.MATTER) || it[P.BURN] > 0 || it[P.PRESS_ROUND] != 0f || it[P.TILT_ROUND] != 0f })
        assertTrue("foto dell'autore", l.all { it.photo?.png != null }); assertTrue(b.any { it[P.BLUR] > .8f } && b.any { it[P.BLUR_J] > .4f } && b.any { it[P.COUNT_J] > .1f } && b.any { it[P.PRESS_BLEED] > .1f }); assertTrue(b.any { it.on(P.TOUCH_TAPER) })
        assertTrue("opacità limitata", b.any { abs(it[P.MAX_ALPHA] - .683f) < .01f && it[P.MIN_ALPHA] > 0f }); assertTrue("i suoi autori l'hanno spenta", b.none { it.on(P.TAPER_LIVE) })
        assertTrue("misure per sfumino e gomma", b.all { it.starts.keys == setOf(Tool.SMUDGE, Tool.ERASER) && it.start(Tool.ERASER).second == 1f }); assertTrue(b.any { it.start(Tool.SMUDGE).second == .8f && it.start(Tool.SMUDGE).first > it.size }); assertTrue(b.all { it.drives.isEmpty() })
    }

    @Test fun singleBrush() { val b = Import.brushes(file(".brush").readBytes(), "x").single().brush; println(b); assertTrue(b.name.startsWith("Just")); assertEquals("Personali", b.set); assertEquals(1f, b[P.HARDNESS]); assertEquals(1f, b[P.PRESS_CURVE], .01f); assertTrue(b.diameter(b.size) in 60f..90f); assertTrue(b.on(P.TAPER_LINK) && b[P.TAPER_IN] == b[P.TAPER_OUT]); assertTrue(b.start(Tool.SMUDGE).first > b.size && b.start(Tool.ERASER).first < b.size) }

    /** Un modello della galleria di Apple: due varianti di materiale, con immagini per colore, metallo e ruvidità. */
    @Test fun appleGlove() { val all = Models.unzip(file(".usdz").readBytes()); val b = all.entries.first { it.key.endsWith(".usdc") }.value; val u = Usd.read(b)
        val c = u.choices.single(); assertEquals("Material", c.name); assertEquals(listOf("New", "Worn"), c.options); assertEquals("New", c.chosen)
        val at = "/glove_baseball/geo/glove_baseball/entity_grp/geometry_grp/glove_baseball_mesh"; val m = u.prims.getValue(at); assertEquals(30812, m.ints("faceVertexCounts")!!.size); assertEquals(92436, m.ints("faceVertexIndices")!!.size); assertEquals(listOf("/glove_baseball/mtl/glove_new_mat_1"), m.links["material:binding"])
        val worn = Usd.read(b, mapOf("${c.where}{${c.name}=" to "Worn")); assertEquals("Worn", worn.choices.single().chosen); assertTrue(worn.prims.getValue(at).links["material:binding"]!!.single().contains("worn")) }

    private fun psd(end: String, room: Int): Pair<Psd.Result, Long> { val f = file(end); val t = System.nanoTime(); val swap = Swap(File(System.getProperty("java.io.tmpdir"), "prova-psd"), chunk = Long.MAX_VALUE, limit = 4L shl 30)
        return RandomAccessFile(f, "r").use { Psd.read(it.channel.map(FileChannel.MapMode.READ_ONLY, 0, f.length()), 8192, true, { _, _, _ -> room }, { t -> t.spill(swap) }) { error("niente CMYK") } } to (System.nanoTime() - t) / 1_000_000 }

    /** Unisce i livelli a mano su alcuni pixel e li confronta con l'immagine già unita che sta nel file. */
    private fun compare(end: String): Triple<Psd.Result, Double, Int> {
        val (r, ms) = psd(end, 200); val (m, _) = psd(end, 0); val d = r.doc; assertEquals(1, m.doc.layers.size); assertEquals(d.w, m.doc.w); assertEquals(d.space, m.doc.space); println("$end: ${d.w}x${d.h}, ${d.layers.size} livelli, ${d.space}, $ms ms; ${r.notes}")
        var sum = 0.0; var n = 0; var worst = 0
        for (i in 0 until d.tileCount step maxOf(1, d.tileCount / 60)) { val q = d.tileRect(i); val raw = d.layers.map { it.tiles[i]?.raw() }; val flat = m.doc.layers[0].tiles[i]?.raw()
            for (k in 0 until q.w * q.h step 37) { val o = FloatArray(3) { (d.background shr (16 - it * 8) and 255) / 255f }
                for ((j, l) in d.layers.withIndex()) { val p = raw[j] ?: continue; if (!l.visible) continue; val a = (p[k * 4 + 3].toInt() and 255) / 255f; if (a == 0f) continue
                    for (c in 0..2) { val s = (p[k * 4 + c].toInt() and 255) / 255f / a; val b = if (l.blend == Blend.OVERLAY) (if (o[c] < .5f) 2 * o[c] * s else 1 - 2 * (1 - o[c]) * (1 - s)) else s; o[c] += (b - o[c]) * a * l.opacity } }
                for (c in 0..2) { val e = Math.abs(o[c] * 255 - (flat!![k * 4 + c].toInt() and 255)).toInt(); sum += e; worst = maxOf(worst, e); n++ } } }
        println("differenza media ${"%.2f".format(sum / n)}, massima $worst"); return Triple(r, sum / n, worst)
    }

    @Test fun lettering() { val (r, mean, _) = compare("2019.psd"); assertTrue("media $mean", mean < 1.0); val d = r.doc; assertTrue(d.backgroundVisible); assertEquals(12, d.layers.size)
        for (l in d.layers) l.text?.let { println("${l.name}: $it") }; val t = d.layers.mapNotNull { it.text }; assertEquals("due scritte sono incurvate e restano immagini", 5, t.size); assertTrue(t.all { it.raster }); assertEquals("LICEO FRANCESCO PETRARCA", t[0].text); assertEquals(83.33f, t[0].size, .1f); assertTrue(t.any { it.m[1] != 0f }) }

    @Test fun bigPhoto() { val (r, mean, _) = compare("1979.psd"); assertTrue("media $mean", mean < 4.0); assertTrue(r.doc.space.p3); assertEquals(9, r.doc.layers.size + if (r.doc.backgroundVisible) 1 else 0); assertTrue("${r.notes}", r.notes.isEmpty()) }

    /** Una raccolta di Photoshop da 375 MB: si legge dal file, senza portarlo in memoria. */
    @Test fun photoshopPack() { val f = file(".abr"); val t = System.nanoTime(); RandomAccessFile(f, "r").use { r -> val l = Import.abr(r.channel.map(FileChannel.MapMode.READ_ONLY, 0, f.length()), "pacco"); println("${l.size} pennelli in ${(System.nanoTime() - t) / 1_000_000} ms")
        assertEquals(465, l.size); assertEquals(listOf("Erasers", "Drawing Box", "Inkbox", "FX Box", "Paintbox", "Real Oils", "Classic", "Bonus", "Tech Pens"), l.map { it.brush.set }.distinct()); assertEquals("Kyle's Eraser - Basic", l[0].brush.name)
        val tips = l.flatMap { listOfNotNull(it.shape, it.second?.shape) }.distinct(); val papers = l.mapNotNull { it.grain }.distinct(); println("${tips.size} punte, ${papers.size} trame, ${l.count { it.second != null }} doppi"); assertTrue(tips.size in 100..170); assertTrue(papers.size in 40..80); assertEquals(267, l.count { it.second != null }); assertEquals(385, l.count { it.grain != null })
        val flat = l.filter { it.brush[P.PRESS_ROUND] < 0f }; println("${flat.size} si aprono premendo, " + l.count { it.brush[P.TILT_ROUND] > 0f } + " con l'inclinazione, " + l.count { it.brush[P.ROUND_J] > 0f } + " a caso"); assertTrue("${flat.size}", flat.size in 20..250)
        for (g in tips.map { it.gray!! } + papers.map { it.gray!! }) { assertTrue("${g.w}x${g.h}", maxOf(g.w, g.h) <= 1024 && g.px.any { it != g.px[0] }) }; for (p in papers) p.gray!!.let { assertEquals(it.w, it.h) }; println("immagini lette in ${(System.nanoTime() - t) / 1_000_000} ms")
        val e = l[0].brush; assertEquals(90f, e.diameter(e.size), 1f); assertEquals(.1f, e[P.SPACING], .001f); assertEquals(1f, e[P.PRESS_SIZE]); assertEquals(1f, e[P.PRESS_OPACITY]); assertEquals(3f, e[P.DUAL_MODE]); assertEquals(25 / 90f, e[P.DUAL_SIZE], .01f); assertEquals(.3f, e[P.GRAIN_DEPTH], .01f)
        for (p in listOf(P.JITTER, P.COUNT, P.GRAIN_DEPTH)) println("${p.label}: " + Drive.entries.associateWith { d -> l.count { it.brush[p] > p.def && it.brush.drive(p) == d } }); assertTrue(l.count { it.brush.drive(P.JITTER) == Drive.PRESS } > 20 && l.count { it.brush.drive(P.GRAIN_DEPTH) == Drive.PRESS } > 100 && l.any { it.brush.drive(P.GRAIN_DEPTH) == Drive.TILT }); assertTrue(l.all { x -> x.brush.drives.keys.all { x.brush[it] > 0f } })
        for (x in l) assertTrue(x.brush.name, x.brush.name.isNotBlank() && !x.brush.name.startsWith("$$$") && x.brush.values.all { (k, v) -> v in k.min..k.max }); assertTrue(l.count { it.brush.on(P.WET) } in 60..90) ; val two = l.filter { it.brush.twoTone }; println("${two.size} a due colori: " + two.take(5).joinToString { "${it.brush.name} ${it.brush[P.SEC_J]} ${it.brush[P.PRESS_SEC]}" }); assertTrue(two.isNotEmpty()) } }
}
