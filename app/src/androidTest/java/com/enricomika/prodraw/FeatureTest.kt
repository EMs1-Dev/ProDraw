package com.enricomika.prodraw

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Path
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.enricomika.prodraw.brush.Brush
import com.enricomika.prodraw.brush.Defaults
import com.enricomika.prodraw.brush.P
import com.enricomika.prodraw.engine.*
import com.enricomika.prodraw.input.TransformBox
import com.enricomika.prodraw.io.BrushFile
import com.enricomika.prodraw.io.Export
import com.enricomika.prodraw.io.Format
import com.enricomika.prodraw.io.Import
import com.enricomika.prodraw.io.Psd
import com.enricomika.prodraw.io.Stats
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** 16 bit, blocco, livelli privati, pennelli doppi, effetti a pennello, selezioni salvate, testo, forme, PSD, livelli tra disegni. */
@RunWith(AndroidJUnit4::class)
class FeatureTest {
    private val ins = InstrumentationRegistry.getInstrumentation()
    private val app get() = ins.targetContext.applicationContext as App
    private val e get() = app.engine
    private val hard = Brush("t", "t", "t", values = mapOf(P.STREAMLINE to 0f, P.SPACING to .1f))
    private val red = 0xFFFF0000.toInt(); private val blue = 0xFF0000FF.toInt(); private val green = 0xFF00FF00.toInt()
    private val errors = java.util.Collections.synchronizedList(ArrayList<String>())
    private val doc get() = e.state.value.doc!!

    private fun <T> wait(f: ((T) -> Unit) -> Unit): T { var r: T? = null; val l = CountDownLatch(1); f { r = it; l.countDown() }; assertTrue("scaduto; errori: $errors", l.await(60, TimeUnit.SECONDS)); @Suppress("UNCHECKED_CAST") return r as T }
    private fun idle() { wait<Unit> { c -> e.whenIdle { c(Unit) } }; ins.waitForIdleSync() }
    private fun image(bg: Boolean = true): Bitmap = wait { cb -> e.render(bg) { b, _ -> cb(b) } }
    private fun begin(x: Float, y: Float, tool: Tool = Tool.BRUSH, color: Int = red, op: Float = 1f, d: Float = 40f, b: Brush = hard) = e.strokeBegin(tool, b, d, op, color, true, 0f, Pt(x, y, 1f))
    private fun stroke(x0: Float, y0: Float, x1: Float, y1: Float, tool: Tool = Tool.BRUSH, color: Int = red, op: Float = 1f, d: Float = 40f, b: Brush = hard) { begin(x0, y0, tool, color, op, d, b); e.strokeMove((1..20).map { i -> Pt(x0 + (x1 - x0) * i / 20, y0 + (y1 - y0) * i / 20, 1f, t = i * 8L) }, null); e.strokeEnd(); idle() }
    private fun near(want: Int, got: Int, tol: Int = 3, why: String = "") { val ok = listOf(0, 8, 16, 24).all { Math.abs((want ushr it and 255) - (got ushr it and 255)) <= tol }; assertTrue("$why atteso %08X, trovato %08X %s".format(want, got, errors), ok) }
    private fun same(a: Bitmap, b: Bitmap, tol: Int, why: String = "") { assertEquals(a.width, b.width); val x = IntArray(a.width * a.height); val y = IntArray(x.size); a.getPixels(x, 0, a.width, 0, 0, a.width, a.height); b.getPixels(y, 0, a.width, 0, 0, a.width, a.height)
        val i = x.indices.firstOrNull { k -> x[k] != y[k] && listOf(0, 8, 16, 24).any { Math.abs((x[k] ushr it and 255) - (y[k] ushr it and 255)) > tol } }; if (i != null) fail("$why a ${i % a.width},${i / a.width}: %08X, %08X".format(x[i], y[i])) }
    private fun pixels(b: Bitmap) = IntArray(b.width * b.height).also { b.getPixels(it, 0, b.width, 0, 0, b.width, b.height) }
    private fun clean() { idle(); assertTrue("$errors", errors.isEmpty()) }
    private fun hsb(b: Float) = Filter.HSB.defaults().also { it[2] = b }
    private fun rect(l: Float, t: Float, r: Float, b: Float) = Path().apply { addRect(l, t, r, b, Path.Direction.CW) }

    @Before fun open() { e.onError = { errors += it }; e.open(Doc.blank(600, 500)); idle() }

    // ---- 16 bit ----

    @Test fun sixteenBitsKeepSmoothShades() {
        assertTrue("GPU senza mezza precisione", e.deepSupported)
        // Scurire molto e poi schiarire: a 8 bit restano pochi gradini, a 16 no.
        fun shades(depth: Int): Int { e.open(Doc.blank(600, 500, depth = depth)); idle(); e.fillLayer(Color.BLACK); stroke(20f, 250f, 580f, 250f, color = Color.WHITE, op = .16f, d = 460f, b = Defaults.brushes.first { it.id == "aero-morbido" }); val b = image(); wait<Boolean> { e.filterStart(Filter.CURVES, it) }
            val lut = Curve.lut(listOf(listOf(0f to 0f, .1f to 1f, 1f to 1f)) + List(3) { listOf(0f to 0f, 1f to 1f) }); e.filterUpdate(FloatArray(0), 0, lut); e.filterEnd(true); idle(); val r = image(); assertFalse(b.sameAs(r)); return (0 until 500).map { r.getPixel(300, it) and 255 }.distinct().size }
        val eight = shades(8); val deep = shades(16); assertTrue("8 bit: $eight sfumature, 16 bit: $deep", deep > eight * 2); clean() }

    @Test fun sixteenBitsDoEverythingEightDo() {
        fun scene(depth: Int): Bitmap { e.open(Doc.blank(600, 500, depth = depth)); idle(); assertEquals(depth, doc.depth); stroke(50f, 50f, 500f, 400f); e.addLayer(); stroke(50f, 400f, 500f, 50f, color = blue, op = .5f); e.edit { it.update(it.activeId) { l -> l.copy(blend = Blend.MULTIPLY, opacity = .8f) } }
            e.addMask(doc.activeId); idle(); stroke(250f, 150f, 250f, 250f, color = Color.BLACK); e.edit { it.copy(editMask = false) }; stroke(100f, 300f, 400f, 300f, Tool.ERASER, op = .5f); e.addLayer(); e.fillStart(20f, 480f, green, .2f); e.fillEnd(true); idle(); wait<Boolean> { e.filterStart(Filter.GAUSS, it) }; e.filterUpdate(floatArrayOf(6f), 0, null); e.filterEnd(true)
            val i = wait<FloatInfo?> { e.transformStart(emptyList(), it) }!!; e.transformUpdate(TransformBox.of(i.bounds, 600, 500).move(V(12f, 8f)).mesh(), 1); e.transformEnd(true); e.selectPath(rect(300f, 300f, 400f, 400f), Masks.Op.ADD); e.fillLayer(red); e.selectNone(); e.flipCanvas(true); idle(); return image() }
        val a = scene(8); val b = scene(16); same(a, b, 4, "8 e 16 bit"); val steps = generateSequence { if (e.state.value.canUndo) { e.undo(); idle(); 1 } else null }.count(); repeat(steps) { e.redo() }; idle(); assertTrue("ripeti", b.sameAs(image()))
        // Avanti e indietro tra le due profondità.
        e.changeDepth(8); idle(); assertEquals(8, doc.depth); same(b, image(), 2, "a 8"); e.undo(); idle(); assertEquals(16, doc.depth); assertTrue(b.sameAs(image())); e.changeSpace(Space.P3); idle(); same(b.copy(Bitmap.Config.ARGB_8888, false), image().let { p -> Bitmap.createBitmap(600, 500, Bitmap.Config.ARGB_8888).also { android.graphics.Canvas(it).drawBitmap(p, 0f, 0f, null) } }, 4, "P3"); clean() }

    @Test fun sixteenBitFilesRoundTrip() {
        e.open(Doc.blank(600, 500, depth = 16)); idle(); stroke(100f, 100f, 400f, 300f, b = Defaults.brushes.first { it.id == "acquerello" }); e.addLayer(); stroke(100f, 300f, 400f, 100f, color = blue, op = .37f); idle(); val img = image(); val id = "deep"
        app.store.save(id, "P", doc, Guide(), null, Stats(7, 90_000, 5)); val o = app.store.load(id); app.store.delete(id); assertEquals(Stats(7, 90_000, 5), o.stats); assertEquals(16, o.doc.depth); e.open(o.doc); idle(); assertTrue("salvataggio", img.sameAs(image()))
        val deep = wait<Array<Tile?>> { cb -> e.render(true) { _, t -> cb(t!!) } }; val dir = File(app.getExternalFilesDir(null), "out16").apply { deleteRecursively(); mkdirs() }; File(dir, "rif.png").outputStream().use { img.compress(Bitmap.CompressFormat.PNG, 100, it) }
        for (f in Format.entries.filter { !it.moving && !it.solid }) File(dir, "t.${f.ext}").outputStream().use { Export.write(f, doc, img, it, null, deep) }
        val png = BitmapFactory.decodeFile(File(dir, "t.png").path); assertEquals(Bitmap.Config.RGBA_F16, png.config); same(img, png.copy(Bitmap.Config.ARGB_8888, false), 1, "PNG"); e.open(Export.fromBitmap(png, true)); idle(); assertEquals(16, doc.depth); assertEquals(Space.SRGB, doc.space); same(img, image(), 1, "PNG riaperto")
        e.open(Export.readOra(File(dir, "t.ora").inputStream(), true)); idle(); assertEquals(16, doc.depth); assertEquals(3, doc.layers.size); same(img, image(), 1, "ORA")
        e.open(read(File(dir, "t.psd").readBytes()).doc); idle(); assertEquals(16, doc.depth); assertEquals(2, doc.layers.size); same(img, image(), 1, "PSD"); clean() }

    // ---- livelli ----

    @Test fun lockedLayerCannotChange() {
        stroke(100f, 100f, 400f, 100f); val id = doc.activeId; e.addLayer(); stroke(100f, 200f, 400f, 200f, color = blue); val up = doc.activeId; e.edit { d -> d.copy(activeId = id).update(id) { it.copy(locked = true) } }; idle(); val b = image(); val d = doc
        val tries = listOf<Pair<String, () -> Unit>>("tratto" to { stroke(100f, 100f, 400f, 400f, color = green) }, "gomma" to { stroke(100f, 100f, 400f, 100f, Tool.ERASER) }, "sfumino" to { stroke(100f, 90f, 400f, 110f, Tool.SMUDGE) }, "svuota" to { e.clearLayer() }, "riempi" to { e.fillLayer(green) }, "secchiello" to { e.fillStart(20f, 20f, green, .2f); e.fillEnd(true) }, "inverti" to { e.invert() }, "taglia" to { e.copy(true) },
            "elimina" to { e.deleteLayer(id) }, "unisci giù" to { e.mergeDown(up) }, "effetto" to { assertFalse(wait { e.filterStart(Filter.HSB, it) }) }, "trasforma" to { assertNull(wait<FloatInfo?> { e.transformStart(emptyList(), it) }) })
        for ((n, f) in tries) { errors.clear(); f(); idle(); assertTrue(n, b.sameAs(image())); assertEquals(n, d.layers, doc.layers); assertTrue("$n: manca l'avviso", errors.any { "bloccato" in it }) }
        errors.clear(); e.edit { it.update(id) { l -> l.copy(locked = false) } }; stroke(100f, 100f, 400f, 400f, color = green); assertFalse(b.sameAs(image())); clean() }

    @Test fun privateLayerNeverLeaves() {
        stroke(100f, 100f, 400f, 100f); e.addLayer(); stroke(100f, 200f, 400f, 200f, color = blue); val id = doc.activeId; e.edit { it.update(id) { l -> l.copy(secret = true, name = "Appunti") } }; idle()
        image().let { near(red, it.getPixel(250, 100)); near(-1, it.getPixel(250, 200)) }; near(-1, wait<Bitmap> { e.thumbnail(600, false, it) }.getPixel(250, 200)); near(blue, wait<Bitmap> { e.thumbnail(600, true, it) }.getPixel(250, 200), 4, "sulla tela si vede")
        val img = image(); for (f in listOf(Format.PSD, Format.ORA)) { val o = ByteArrayOutputStream(); Export.write(f, doc.public(), img, o); val r = if (f == Format.PSD) read(o.toByteArray()).doc else Export.readOra(o.toByteArray().inputStream()); assertFalse("$f", r.layers.any { it.name == "Appunti" }); assertTrue(r.layers.isNotEmpty()) }
        app.store.save("priv", "P", doc, Guide(), null); val l = app.store.load("priv").doc.layers.last(); app.store.delete("priv"); assertTrue(l.secret && l.tiles.any { it != null }); clean() }

    @Test fun layersTravelBetweenDrawings() {
        stroke(100f, 100f, 400f, 100f); val a = doc.activeId; e.addLayer(); stroke(100f, 200f, 400f, 200f, color = blue); val b = doc.activeId; e.groupNodes(listOf(a, b)); e.addMask(b); idle(); val clip = doc.clip(listOf(doc.groups[0].id))!!; assertEquals(2, clip.layers.size); assertEquals(1, clip.groups.size); val img = image()
        e.open(Doc.blank(600, 500)); idle(); assertTrue(wait { e.insertClip(clip, it) }); idle(); assertTrue("stessa tela", img.sameAs(image())); assertEquals(3, doc.layers.size); assertEquals(1, doc.groups.size); assertEquals(1, doc.layers.count { it.mask != null }); e.undo(); idle(); assertEquals(1, doc.layers.size)
        // Più grande: stessa misura, al centro.
        e.open(Doc.blank(1000, 900)); idle(); assertTrue(wait { e.insertClip(clip, it) }); idle(); image().let { near(red, it.getPixel(200 + 250, 200 + 100)); near(blue, it.getPixel(200 + 250, 200 + 200)); near(-1, it.getPixel(250, 100)) }
        // Più piccola, a 16 bit e in P3: si rimpicciolisce e i colori restano quelli.
        e.open(Doc.blank(300, 400, space = Space.P3, depth = 16)); idle(); assertTrue(wait { e.insertClip(clip, it) }); idle(); assertEquals(16, doc.depth); image().let { near(red, it.getPixel(125, 75 + 50), 6); near(blue, it.getPixel(125, 75 + 100), 6); near(-1, it.getPixel(125, 40)) }; clean() }

    // ---- pennelli doppi ----

    @Test fun dualBrushCombinesTwoTips() {
        val dots = Brush("d", "Punti", "t", values = mapOf(P.STREAMLINE to 0f, P.SPACING to 1.6f, P.DUAL_SIZE to .5f))
        fun paint(mode: Int, two: Boolean = true): Pair<Int, Int> { e.open(Doc.blank(600, 500)); idle(); val before = image(); val b = (if (two) hard.copy(dual = dots) else hard).with(P.DUAL_MODE, mode.toFloat()).with(P.DUAL_SIZE, .5f)
            begin(100f, 250f, b = b, d = 80f); e.strokeMove((1..20).map { Pt(100f + it * 20, 250f, 1f, t = it * 8L) }, null); e.strokeCancel(); idle(); assertTrue("annullato $mode", before.sameAs(image()))
            stroke(100f, 250f, 500f, 250f, b = b, d = 80f); val i = image(); val px = pixels(i); val c = px.count { it != -1 }; val full = px.count { it == red }; e.undo(); idle(); assertTrue("undo $mode", before.sameAs(image())); e.redo(); idle(); assertTrue("redo $mode", i.sameAs(image())); return c to full }
        val one = paint(1, false); val inter = paint(1); val sub = paint(2); assertTrue("interseca $inter di $one", inter.first in one.first / 12..one.first / 2); assertTrue("sottrai $sub", sub.first in one.first / 2..one.first * 95 / 100); assertEquals("le due parti si completano", one.first.toFloat(), (inter.first + sub.first).toFloat(), one.first * .08f)
        for (m in 3..5) { val c = paint(m); assertTrue("modo $m: $c", c.first > 0 && c.first <= one.first * 1.05) }
        // Anche con i pennelli bagnati e la gomma.
        val olio = Defaults.brushes.first { it.id == "olio" }.copy(dual = dots); val was = image(); stroke(100f, 400f, 500f, 400f, b = olio, d = 80f, color = blue); assertFalse(was.sameAs(image())); stroke(100f, 250f, 500f, 250f, Tool.ERASER, b = hard.copy(dual = dots), d = 80f); clean()
        // Andata e ritorno dal file dei pennelli, seconda punta compresa.
        val png = ByteArrayOutputStream().also { Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray(); val z = Import.export(listOf(hard.copy(name = "Doppio", dual = dots.copy(shape = "file:tips/x.png")))) { png }
        val r: BrushFile = Import.brushes(z, "a.probrush").single(); assertEquals("Doppio", r.brush.name); assertEquals("Punti", r.second!!.brush.name); assertNotNull(r.second!!.shape) }

    // ---- effetti a pennello ----

    @Test fun effectsCanBePainted() {
        e.fillLayer(0xFF808080.toInt()); idle(); val before = image(); fun p(x: Int, y: Int) = image().getPixel(x, y) and 255
        assertTrue(wait { e.filterStart(Filter.HSB, it) }); e.filterUpdate(hsb(Filter.HSB.knobs[2].min), 0, null); idle(); val all = p(300, 250); assertTrue("tutto il livello: $all", all < 60); e.filterPaint(true); idle(); assertTrue("ancora niente", before.sameAs(image()))
        stroke(100f, 250f, 500f, 250f, color = green); assertEquals(all, p(300, 250)); assertEquals(128, p(300, 100)); stroke(300f, 100f, 300f, 400f, op = .5f); about((all + 128) / 2, p(300, 120), 4); stroke(200f, 200f, 200f, 300f, Tool.ERASER); assertEquals(128, p(200, 250)); e.undo(); idle(); assertEquals(all, p(200, 250))
        // Cambiare i valori dopo aver dipinto vale anche per ciò che è già dipinto.
        e.filterUpdate(hsb(Filter.HSB.knobs[2].max), 0, null); idle(); assertTrue(p(300, 250) > 200); e.filterEnd(true); idle(); assertTrue(p(300, 250) > 200); assertEquals(128, p(300, 60)); assertTrue(e.state.value.canUndo); e.undo(); idle(); assertTrue(before.sameAs(image()))
        assertTrue(wait { e.filterStart(Filter.GAUSS, it) }); e.filterUpdate(floatArrayOf(20f), 0, null); e.filterPaint(true); stroke(100f, 250f, 500f, 250f); e.filterEnd(false); idle(); assertTrue(before.sameAs(image())); clean() }
    private fun about(a: Int, b: Int, tol: Int, why: String = "") = assertEquals(why, a.toFloat(), b.toFloat(), tol.toFloat())

    // ---- selezioni ----

    @Test fun selectionsAreKeptWithTheDrawing() {
        fun painted(): List<Boolean> { stroke(20f, 200f, 580f, 200f); val i = image(); e.undo(); idle(); return listOf(150, 250, 350, 450).map { i.getPixel(it, 200) == red } }
        e.selectPath(rect(100f, 100f, 300f, 300f), Masks.Op.ADD); e.saveSelection("A"); e.selectNone(); e.selectPath(rect(200f, 100f, 400f, 300f), Masks.Op.ADD); e.saveSelection("B"); e.selectNone(); idle(); assertEquals(listOf("A", "B"), doc.saved.map { it.name }); val (a, b) = doc.saved.map { it.id }
        e.loadSelection(a, Masks.Op.REPLACE); idle(); assertEquals(listOf(true, true, false, false), painted()); e.loadSelection(b, Masks.Op.ADD); idle(); assertEquals(listOf(true, true, true, false), painted()); e.loadSelection(a, Masks.Op.SUBTRACT); idle(); assertEquals(listOf(false, false, true, false), painted())
        e.renameSelection(a, "Cielo"); idle(); app.store.save("sel", "P", doc, Guide(), null); val o = app.store.load("sel").doc; app.store.delete("sel"); assertEquals(listOf("Cielo", "B"), o.saved.map { it.name }); e.open(o); idle(); e.loadSelection(a, Masks.Op.REPLACE); idle(); assertEquals(listOf(true, true, false, false), painted())
        // Seguono la tela quando si capovolge.
        e.selectNone(); e.flipCanvas(true); idle(); e.loadSelection(a, Masks.Op.REPLACE); idle(); assertEquals(listOf(false, false, true, true), painted()); e.dropSelection(b); idle(); assertEquals(1, doc.saved.size); clean() }

    // ---- testo ----

    @Test fun textStaysEditable() {
        val s = TextSpec("Ciao", "sans", 60f, red, m = listOf(1f, 0f, 0f, 1f, 50f, 50f)); fun box(): android.graphics.Rect { val p = pixels(image()); val on = p.indices.filter { p[it] != -1 }; return android.graphics.Rect(on.minOf { it % 600 }, on.first() / 600, on.maxOf { it % 600 }, on.last() / 600) }
        val id = wait<Int?> { e.addText(s, it) }!!; idle(); val a = box(); assertEquals("Ciao", doc.active.name); for (n in listOf("Ciao a", "Ciao a tutti")) e.setText(id, doc.active.text!!.copy(text = n)); idle(); val b = box(); assertTrue("$a $b", b.width() > a.width() * 2); assertEquals("Ciao a tutti", doc.active.name); about(a.left, b.left, 2)
        // Trasformarlo non lo spixella: resta testo, con la posizione nuova.
        val i = wait<FloatInfo?> { e.transformStart(emptyList(), it) }!!; val t = TransformBox.of(i.bounds, 600, 500).move(V(40f, 200f)).rotate((Math.PI / 2).toFloat()); e.transformUpdate(t.mesh(), 1); e.transformEnd(true, t.affine()); idle(); assertNotNull(doc.active.text); val c = box(); about(b.width(), c.height(), 4, "ruotato"); about(b.height(), c.width(), 4)
        e.setText(id, doc.active.text!!.copy(text = "Ciao", size = 40f)); idle(); assertTrue(box().height() < c.height() / 2); app.store.save("txt", "P", doc, Guide(), null); val o = app.store.load("txt").doc; app.store.delete("txt"); assertEquals(doc.active.text, o.active.text)
        e.undo(); idle(); assertEquals(c, box()); e.redo(); idle(); val before = doc.active.text; stroke(20f, 20f, 100f, 20f); assertNull("dopo un tratto è un'immagine", doc.active.text); assertTrue(errors.removeAll { "testo" in it }); e.undo(); idle(); assertEquals(before, doc.active.text); clean() }

    @Test fun fontsCanBeImported() {
        val f = File("/system/fonts").listFiles()!!.first { it.name.endsWith(".ttf") && "Mono" in it.name }; val n = e.fonts.list().size; val id = e.fonts.add(f.readBytes(), f.name); try { assertEquals(n + 1, e.fonts.list().size); assertTrue(e.fonts.list().last().second.isNotBlank()); assertNotNull(wait<Int?> { e.addText(TextSpec("iiii\nMMMM", id, 60f, red, align = 1, tracking = .1f), it) }); idle(); assertTrue(doc.active.tiles.any { it != null }) } finally { e.fonts.remove(id) }
        assertTrue(runCatching { e.fonts.add(ByteArray(200) { 3 }, "rotto.ttf") }.isFailure); assertEquals(n, e.fonts.list().size); clean() }

    // ---- forme ----

    @Test fun lastShapeCanBeReopened() {
        fun pts(s: Shape): List<Pt> { return s.outline().mapIndexed { i, v -> Pt(v.x, v.y, 1f, t = i * 4L) } }; val was = image(); val l = Shape.Line(V(100f, 100f), V(400f, 100f)); begin(100f, 100f); e.strokeReplace(pts(l)); e.strokeCommit(); idle(); near(red, image().getPixel(250, 100))
        assertTrue(wait { e.strokeReopen(it) }); e.strokeReplace(pts(l.moveNode(1, V(100f, 400f)))); e.strokeCommit(); idle(); image().let { near(-1, it.getPixel(250, 100)); near(red, it.getPixel(100, 300)) }; e.undo(); idle(); assertTrue("un solo passo", was.sameAs(image())); assertFalse(e.state.value.canUndo)
        begin(100f, 100f); e.strokeReplace(pts(l)); e.strokeCommit(); stroke(10f, 400f, 50f, 400f); assertFalse("dopo un altro tratto non si riapre", wait { e.strokeReopen(it) }); clean() }

    // ---- PSD ----

    private val press by lazy { app.profiles.profile("") }
    private fun read(b: ByteArray) = Psd.read(ByteBuffer.wrap(b), 8192, true, { _, _, _ -> 60 }) { k -> Gamut.rgb(Gamut.fromLab(press.lab(k))).fold(0) { x, v -> (x shl 8) or (v * 255 + .5f).toInt().coerceIn(0, 255) } }
    private fun asset(n: String) = ins.context.assets.open(n).use { it.readBytes() }

    @Test fun psdFromOtherProgramsOpens() {
        for (n in listOf("rle8.psd", "raw8.psd", "zip8.psd", "pred8.psd", "zip16.psd", "pred16.psd", "rle16.psb")) { val r = read(asset(n)); val d = r.doc; assertEquals(n, 300 to 280, d.w to d.h); assertEquals(n, if ("16" in n) 16 else 8, d.depth); assertEquals(n, 150, d.dpi); assertEquals(n, n == "zip8.psd", d.space.p3)
            assertEquals(n, listOf("Rosso", "Sfumatura", "Verde", "Nascosto"), d.layers.map { it.name }); assertTrue(n, d.backgroundVisible); near(0xFFF0E6D2.toInt(), d.background, 0, n); val g = d.groups.single(); assertEquals("Gruppo é", g.name); assertTrue(n, g.open && g.blend == Blend.NORMAL); assertEquals(128 / 255f, g.opacity, .001f)
            val (a, b, c, h) = d.layers; assertTrue(n, a.group == g.id && b.group == g.id && c.group == 0 && a.mask != null && b.clip && b.blend == Blend.MULTIPLY && c.locked && !h.visible && h.alphaLock); assertTrue(n, r.notes.any { "regolazione" in it }); assertEquals(n, n == "raw8.psd", r.notes.any { "Adobe RGB" in it })
            e.open(d); idle(); image().let { i ->
                fun raw(x: Int, y: Int): Int { val c = i.getColor(x, y); return Color.rgb((c.red() * 255 + .5f).toInt(), (c.green() * 255 + .5f).toInt(), (c.blue() * 255 + .5f).toInt()) }
                near(0xFFF0E6D2.toInt(), raw(5, 5), 2, n); near(0xFF78CD87.toInt(), raw(220, 200), 3, n); near(0xFFDC877D.toInt(), raw(80, 90), 3, n); near(0xFFF0E6D2.toInt(), raw(45, 90), 2, n); near(0xFFF0E6D2.toInt(), raw(20, 220), 2, n)
                // Rosso moltiplicato per la sfumatura (circa il 9%), al 50%.
                near(0xFF817470.toInt(), raw(120, 45), 6, n); near(0xFFF0E6D2.toInt(), raw(200, 45), 2, n) } }
        val c = read(asset("cmyk.psd")); e.open(c.doc); idle(); image().getPixel(60, 60).let { assertTrue("ciano %08X".format(it), Color.red(it) < 60 && Color.blue(it) > 190) }; image().getPixel(200, 200).let { assertTrue("nero %08X".format(it), Color.red(it) < 60 && Color.green(it) < 60) }; assertEquals(2, c.doc.layers.size)
        for (n in listOf("grigi.psd", "piatto16.psd")) { e.open(read(asset(n)).doc); idle(); image().let { i -> assertEquals(n, 150f * 255 / 299, Color.red(i.getPixel(150, 10)).toFloat(), 2f); if (n == "grigi.psd") assertEquals(Color.red(i.getPixel(150, 10)), Color.blue(i.getPixel(150, 10))) } }; clean() }

    @Test fun brokenPsdFailsCleanly() {
        val rnd = kotlin.random.Random(9); val src = listOf("rle8.psd", "pred8.psd").map { asset(it) }; var ok = 0
        for (k in 0 until 120) { val b = src[k % 2]; val c = if (k % 3 == 0) b.copyOf(rnd.nextInt(b.size)) else b.copyOf().also { x -> repeat(12) { x[rnd.nextInt(if (k % 3 == 1) 4000 else x.size)] = rnd.nextInt().toByte() } }
            val t0 = System.nanoTime(); try { read(c); ok++ } catch (x: Exception) { } catch (x: OutOfMemoryError) { fail("memoria esaurita al caso $k") }; assertTrue("caso $k lento", System.nanoTime() - t0 < 15e9) }; assertTrue(ok < 120) }

    @Test fun ownPsdKeepsLayers() {
        stroke(100f, 100f, 400f, 300f); val a = doc.activeId; e.addLayer(); stroke(100f, 300f, 400f, 100f, color = blue); val b = doc.activeId; e.addMask(b); stroke(250f, 150f, 250f, 250f, color = Color.BLACK); e.edit { d -> d.update(b) { it.copy(blend = Blend.SCREEN, opacity = .6f, clip = true, name = "Prova é") } }; e.groupNodes(listOf(a, b)); e.edit { d -> d.updateGroup(d.groups[0].id) { it.copy(name = "Insieme", opacity = .7f) } }; idle(); val img = image()
        val o = ByteArrayOutputStream(); Export.write(Format.PSD, doc, img, o); val r = read(o.toByteArray()); assertTrue("${r.notes}", r.notes.isEmpty()); assertEquals(doc.layers.map { it.name }, r.doc.layers.map { it.name }); assertEquals("Insieme", r.doc.groups.single().name); e.open(r.doc); idle(); same(img, image(), 2, "PSD"); clean() }
}
