package com.enricomika.prodraw

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Path
import android.os.SystemClock
import android.view.MotionEvent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.enricomika.prodraw.brush.Brush
import com.enricomika.prodraw.brush.Defaults
import com.enricomika.prodraw.brush.P
import com.enricomika.prodraw.engine.*
import com.enricomika.prodraw.io.Export
import com.enricomika.prodraw.io.Format
import com.enricomika.prodraw.input.TMode
import com.enricomika.prodraw.input.TransformBox
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class EngineTest {
    private val app get() = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as App
    private val e get() = app.engine
    private val hard = Brush("t", "t", "t", values = mapOf(P.STREAMLINE to 0f, P.SPACING to .1f))
    private val red = 0xFFFF0000.toInt(); private val blue = 0xFF0000FF.toInt()
    private val errors = ArrayList<String>()

    private fun <T> wait(f: ((T) -> Unit) -> Unit): T { var r: T? = null; val l = CountDownLatch(1); f { r = it; l.countDown() }; assertTrue("scaduto; errori: $errors", l.await(60, TimeUnit.SECONDS)); @Suppress("UNCHECKED_CAST") return r as T }
    private fun idle() = wait<Unit> { c -> e.whenIdle { c(Unit) } }
    private fun image(bg: Boolean = true): Bitmap = wait { cb -> e.render(bg) { b, _ -> cb(b) } }
    private val doc get() = e.state.value.doc!!
    private fun stroke(x0: Float, y0: Float, x1: Float, y1: Float, tool: Tool = Tool.BRUSH, color: Int = red, op: Float = 1f, d: Float = 40f, b: Brush = hard) {
        e.strokeBegin(tool, b, d, op, color, true, 0f, Pt(x0, y0, 1f))
        for (i in 1..20) e.strokeMove(listOf(Pt(x0 + (x1 - x0) * i / 20, y0 + (y1 - y0) * i / 20, 1f, t = i * 8L)), Pt(x1 + 30, y1 + 30, 1f))
        e.strokeEnd(); idle() }
    private fun near(want: Int, got: Int, tol: Int = 3) { val ok = listOf(0, 8, 16, 24).all { Math.abs((want ushr it and 255) - (got ushr it and 255)) <= tol }; assertTrue("atteso %08X, trovato %08X %s".format(want, got, errors), ok) }

    @Before fun open() { e.onError = { errors += it }; e.open(Doc.blank(600, 500)); idle() }

    @Test fun strokePaintsAndPredictionLeavesNoTrace() {
        stroke(100f, 100f, 400f, 100f); val b = image(); near(red, b.getPixel(250, 100)); near(-1, b.getPixel(250, 160)); near(-1, b.getPixel(445, 145)); assertTrue(errors.isEmpty()) }

    @Test fun opacityIsCappedWhereStrokeCrosses() {
        e.strokeBegin(Tool.BRUSH, hard, 40f, .5f, red, true, 0f, Pt(100f, 100f, 1f)); e.strokeMove((1..40).map { Pt(100f + (if (it <= 20) it else 40 - it) * 15f, 100f, 1f, t = it * 8L) }, null); e.strokeEnd(); idle()
        near(0xFFFF8080.toInt(), image().getPixel(250, 100), 4) }

    @Test fun fiftyUndosRestoreExactly() {
        stroke(50f, 50f, 500f, 400f, b = Defaults.brushes.first { it.id == "carboncino" }); val before = image()
        for (i in 0 until 50) stroke(20f + i * 5, 400f, 500f - i * 3, 30f, color = if (i % 2 == 0) blue else red, tool = if (i % 5 == 4) Tool.ERASER else Tool.BRUSH, op = .7f, d = 25f)
        val after = image(); repeat(50) { e.undo() }; idle(); assertTrue(before.sameAs(image())); repeat(50) { e.redo() }; idle(); assertTrue(after.sameAs(image())) }

    @Test fun emptySelectionDoesNotBlockDrawing() {
        e.selectPath(Path().apply { moveTo(50f, 50f); lineTo(400f, 50f); close() }, Masks.Op.ADD); idle(); assertNull(doc.selection)
        stroke(100f, 100f, 400f, 100f); near(red, image().getPixel(250, 100)) }

    /** Riempire con lo stesso colore della linea non deve lasciare aloni, né far passare il colore oltre una linea sottile. */
    @Test fun fillLeavesNoHalo() {
        for (d in listOf(14f, 3f)) {
            e.open(Doc.blank(600, 500)); idle(); stroke(-20f, 80f, 620f, 420f, color = blue, d = d); e.fillStart(300f, 40f, blue, .2f); e.fillEnd(true); idle(); val b = image()
            for (x in 20 until 580 step 7) { val y = 80 + (x + 20) * 340 / 640; for (k in y - 30..y) near(blue, b.getPixel(x, k), 6); near(-1, b.getPixel(x, y + 14)) } } }

    @Test fun canceledStrokeLeavesNothing() {
        val before = image(); for (b in listOf(hard, Defaults.brushes.first { it.id == "olio" })) { e.strokeBegin(Tool.BRUSH, b, 60f, 1f, red, true, 0f, Pt(100f, 100f, 1f)); e.strokeMove((1..20).map { Pt(100f + it * 10, 120f, 1f, t = it * 8L) }, null); idle(); e.strokeCancel(); idle(); assertTrue(b.name, before.sameAs(image())); assertFalse(e.state.value.canUndo) } }

    @Test fun eraserAlphaLockClipAndMask() {
        stroke(100f, 100f, 400f, 100f); stroke(250f, 50f, 250f, 150f, Tool.ERASER); near(-1, image().getPixel(250, 100)); near(red, image().getPixel(150, 100))
        e.edit { it.update(it.activeId) { l -> l.copy(alphaLock = true) } }; stroke(150f, 40f, 150f, 200f, color = blue); image().let { near(blue, it.getPixel(150, 100)); near(-1, it.getPixel(150, 180)) }
        e.addLayer(); idle(); e.edit { it.update(it.activeId) { l -> l.copy(clip = true) } }; stroke(350f, 40f, 350f, 200f, color = 0xFF00FF00.toInt()); image().let { near(0xFF00FF00.toInt(), it.getPixel(350, 100)); near(-1, it.getPixel(350, 180)) }
        e.edit { it.update(it.activeId) { l -> l.copy(clip = false) } }; e.addMask(doc.activeId); idle(); assertTrue(doc.editMask); stroke(350f, 180f, 350f, 200f, color = Color.BLACK); image().let { near(-1, it.getPixel(350, 190)); near(0xFF00FF00.toInt(), it.getPixel(350, 60)) }
        e.undo(); idle(); near(0xFF00FF00.toInt(), image().getPixel(350, 190)); assertTrue("$errors", errors.isEmpty()) }

    @Test fun blendModesMatchFormula() {
        e.fillLayer(0xFF808080.toInt()); e.addLayer(); e.fillLayer(0xFF4080C0.toInt()); idle(); val top = intArrayOf(0x40, 0x80, 0xC0); val f = { v: Double -> (v * 255).toInt().coerceIn(0, 255) }
        fun check(m: Blend, g: (Double, Double) -> Double) { e.edit { it.update(it.activeId) { l -> l.copy(blend = m) } }; idle(); val p = image().getPixel(5, 5); val w = top.map { f(g(128 / 255.0, it / 255.0)) }; near(Color.rgb(w[0], w[1], w[2]), p, 3) }
        check(Blend.MULTIPLY) { b, s -> b * s }; check(Blend.SCREEN) { b, s -> b + s - b * s }; check(Blend.DIFFERENCE) { b, s -> Math.abs(b - s) }; check(Blend.ADD) { b, s -> b + s }; check(Blend.SUBTRACT) { b, s -> b - s }; check(Blend.LINEAR_BURN) { b, s -> b + s - 1 }; check(Blend.NORMAL) { _, s -> s }
        for (m in Blend.entries) { e.edit { it.update(it.activeId) { l -> l.copy(blend = m) } } }; idle(); assertTrue("$errors", errors.isEmpty()) }

    @Test fun selectionLimitsPaintAndFillStopsAtLines() {
        e.selectPath(Path().apply { addRect(100f, 100f, 300f, 300f, Path.Direction.CW) }, Masks.Op.ADD); stroke(50f, 200f, 500f, 200f); image().let { near(red, it.getPixel(200, 200)); near(-1, it.getPixel(400, 200)) }
        e.selectNone(); for ((a, b) in listOf((350f to 50f) to (550f to 50f), (550f to 50f) to (550f to 250f), (550f to 250f) to (350f to 250f), (350f to 250f) to (350f to 50f))) stroke(a.first, a.second, b.first, b.second, color = Color.BLACK, d = 8f)
        e.fillStart(450f, 150f, blue, .2f); e.fillEnd(true); idle(); image().let { near(blue, it.getPixel(450, 150)); near(blue, it.getPixel(360, 60)); near(-1, it.getPixel(580, 150)); near(Color.BLACK, it.getPixel(450, 50)) }
        e.selectAuto(450f, 150f, .1f, Masks.Op.ADD); e.selectAutoEnd(); e.selectFeather(10); idle(); assertNotNull(doc.selection); e.copy(true); e.paste(); idle(); assertEquals(2, doc.layers.size); near(blue, image().getPixel(450, 150), 6); assertTrue("$errors", errors.isEmpty()) }

    @Test fun transformMovesExactly() {
        stroke(100f, 100f, 200f, 100f); val i = wait<FloatInfo?> { e.transformStart(emptyList(), it) }!!; val b = TransformBox.of(i.bounds, 600, 500); e.transformUpdate(b.move(V(200f, 150f)).mesh(), 0); e.transformEnd(true); idle()
        image().let { near(-1, it.getPixel(150, 100)); near(red, it.getPixel(350, 250)) }; e.undo(); idle(); near(red, image().getPixel(150, 100))
        wait<FloatInfo?> { e.transformStart(emptyList(), it) }; e.transformUpdate(b.dragCorner(0, V(20f, 20f), TMode.DISTORT).mesh(), 2); e.transformUpdate(b.startWarp().mesh(), 1); e.transformEnd(false); idle(); near(red, image().getPixel(150, 100))
        val n = doc.layers.size; wait<FloatInfo?> { e.insertBitmap(Bitmap.createBitmap(50, 50, Bitmap.Config.ARGB_8888).apply { eraseColor(blue) }, "x", it) }; e.transformUpdate(TransformBox.of(IRect(0, 0, 50, 50), 50, 50).mesh(), 1); e.transformEnd(true); idle(); near(blue, image().getPixel(25, 25)); assertEquals(n + 1, doc.layers.size); e.undo(); idle(); assertEquals(n, doc.layers.size); assertTrue("$errors", errors.isEmpty()) }

    @Test fun filtersRunAndCancel() {
        stroke(100f, 100f, 400f, 300f); val before = image()
        for (f in Filter.entries) { assertTrue(wait { e.filterStart(f, it) }); val v = f.defaults(); val lut = if (f == Filter.CURVES) Curve.lut(listOf(listOf(0f to 1f, 1f to 0f)) + List(3) { listOf(0f to 0f, 1f to 1f) }) else Curve.gradient(Editor.gradients[0].stops)
            for (m in 0 until maxOf(1, f.modes.size)) if (f == Filter.LIQUIFY) e.liquify(m, 250f, 200f, 40f, 0f, 200f, 1f) else e.filterUpdate(if (f == Filter.PERSPECTIVE) v + floatArrayOf(300f, 250f) else v, m, lut); e.filterEnd(false); idle(); assertTrue("$f $errors", errors.isEmpty() && before.sameAs(image())) }
        assertTrue(wait { e.filterStart(Filter.HSB, it) }); e.filterUpdate(floatArrayOf(1 / 3f, 1f, 0f), 0, null); e.filterEnd(true); idle(); near(0xFF00FF00.toInt(), image().getPixel(250, 200)); e.invert(); idle(); near(0xFFFF00FF.toInt(), image().getPixel(250, 200)) }

    @Test fun canvasOperations() {
        stroke(100f, 100f, 200f, 100f); e.flipCanvas(true); idle(); near(red, image().getPixel(449, 100)); e.flipCanvas(true); e.rotateCanvas(); idle(); assertEquals(500 to 600, doc.w to doc.h); near(red, image().getPixel(399, 150)); e.undo(); idle(); near(red, image().getPixel(150, 100))
        e.cropCanvas(IRect(-50, -50, 300, 300)); idle(); assertEquals(350, doc.w); image(false).let { near(red, it.getPixel(200, 150)); assertEquals(0, it.getPixel(10, 10)) }; e.undo(); e.resizeCanvas(300, 250); idle(); near(red, image().getPixel(75, 50)); e.undo(); e.addLayer(); stroke(300f, 300f, 400f, 300f, color = blue); e.mergeDown(doc.activeId); idle(); assertEquals(1, doc.layers.size); image().let { near(red, it.getPixel(150, 100)); near(blue, it.getPixel(350, 300)) }; assertTrue("$errors", errors.isEmpty()) }

    @Test fun saveAndExport() {
        stroke(100f, 100f, 400f, 300f, b = Defaults.brushes.first { it.id == "acquerello" }); e.addLayer(); stroke(100f, 300f, 400f, 100f, color = blue); e.addMask(doc.activeId); stroke(250f, 150f, 250f, 250f, color = Color.BLACK); e.edit { it.update(it.activeId) { l -> l.copy(blend = Blend.MULTIPLY, opacity = .8f, name = "Prova é") } }; idle()
        val img = image(); val id = "test"; app.store.save(id, "Prova", doc, Guide(GuideType.ISO), null); stroke(20f, 20f, 60f, 60f); app.store.save(id, "Prova", doc, Guide(), null); e.undo(); idle(); app.store.save(id, "Prova", doc, Guide(GuideType.ISO), null)
        val (d, g, n) = app.store.load(id); assertEquals("Prova", n); assertEquals(GuideType.ISO, g.type); e.open(d); idle(); assertTrue(img.sameAs(image())); app.store.delete(id)
        val dir = File(app.getExternalFilesDir(null), "out").apply { mkdirs() }; for (f in Format.entries.filter { !it.moving && !it.solid }) File(dir, "t.${f.ext}").outputStream().use { Export.write(f, doc, img, it) }
        val o = ByteArrayOutputStream(); Export.write(Format.ORA, doc, img, o); val r = Export.readOra(o.toByteArray().inputStream()); assertEquals(3, r.layers.size); assertEquals("Prova é", r.layers[2].name); assertEquals(Blend.MULTIPLY, r.layers[2].blend); e.open(r); idle(); val im = image(false); near(img.getPixel(200, 170), im.getPixel(200, 170), 4); near(img.getPixel(250, 200), im.getPixel(250, 200), 4) }

    @Test fun previewsForEveryBrush() {
        val list = Defaults.brushes; val w = 420; val h = 120; val sheet = Bitmap.createBitmap(w * 4, h * ((list.size + 3) / 4), Bitmap.Config.ARGB_8888); val c = android.graphics.Canvas(sheet); c.drawColor(-1); val p = android.graphics.Paint().apply { textSize = 18f; isAntiAlias = true }
        list.forEachIndexed { i, b -> val t = wait<Bitmap> { e.brushPreview(b, w, h, 0xFF22303F.toInt(), cb = it) }; val px = IntArray(w * h); t.getPixels(px, 0, w, 0, 0, w, h); assertTrue("${b.name} vuoto", px.count { it ushr 24 > 20 } > 150); c.drawBitmap(t, (i % 4 * w).toFloat(), (i / 4 * h).toFloat(), null); c.drawText(b.name, i % 4 * w + 10f, i / 4 * h + 20f, p) }
        File(app.getExternalFilesDir(null), "out").apply { mkdirs() }.resolve("pennelli.png").outputStream().use { sheet.compress(Bitmap.CompressFormat.PNG, 100, it) }; assertTrue("$errors", errors.isEmpty()) }

    /** Molti più tratti di quanti ne tenga la memoria: i passi vecchi vanno su disco e tornano identici. */
    @Test fun hundredsOfUndosGoThroughDisk() {
        val old = e.hotBudget; e.hotBudget = 60_000L; val rnd = kotlin.random.Random(4)
        try {
            val marks = HashMap<Int, Bitmap>(); val n = 260
            for (i in 0 until n) { if (i % 65 == 0) marks[i] = image(); val x = rnd.nextFloat() * 560; val y = rnd.nextFloat() * 460
                e.strokeBegin(if (i % 7 == 6) Tool.ERASER else Tool.BRUSH, hard, 24f, .8f, rnd.nextInt() or (255 shl 24), true, 0f, Pt(x, y, 1f)); e.strokeMove(listOf(Pt(x + 40, y + 30, 1f, t = 8), Pt(x + 90, y + 10, 1f, t = 16)), null); e.strokeEnd(); if (i % 20 == 0) idle() }
            idle(); val end = image(); val l = CountDownLatch(1); Tile.background { l.countDown() }; l.await(60, TimeUnit.SECONDS)
            for (i in n - 1 downTo 0) { e.undo(); marks[i]?.let { m -> idle(); assertTrue("passo $i $errors", m.sameAs(image())) } }
            idle(); assertFalse(e.state.value.canUndo); repeat(n) { e.redo() }; idle(); assertTrue("ripeti $errors", end.sameAs(image())); assertTrue("$errors", errors.isEmpty())
        } finally { e.hotBudget = old } }

    /** Uguali a meno di un arrotondamento. */
    private fun same(a: Bitmap, b: Bitmap, tol: Int = 2) { val x = IntArray(a.width * a.height); val y = IntArray(x.size); a.getPixels(x, 0, a.width, 0, 0, a.width, a.height); b.getPixels(y, 0, a.width, 0, 0, a.width, a.height)
        val i = x.indices.firstOrNull { k -> x[k] != y[k] && listOf(0, 8, 16, 24).any { Math.abs((x[k] ushr it and 255) - (y[k] ushr it and 255)) > tol } }; if (i != null) fail("a ${i % a.width},${i / a.width}: %08X, %08X".format(x[i], y[i])) }

    private fun g(i: Int = 0) = doc.groups[i].id

    @Test fun groupsComposeMoveAndMerge() {
        val green = 0xFF00FF00.toInt(); val base = doc.activeId; e.fillLayer(0xFF808080.toInt()); e.addLayer(); stroke(100f, 100f, 400f, 100f); val a = doc.activeId; e.addLayer(); stroke(250f, 50f, 250f, 200f, color = blue); val b = doc.activeId
        val plain = image(); e.groupNodes(listOf(a, b)); idle(); assertTrue("un gruppo passante non cambia nulla", plain.sameAs(image())); assertEquals(1, doc.groups.size)
        e.edit { it.updateGroup(g()) { x -> x.copy(opacity = .5f) } }; idle(); image().let { near(0xFFC04040.toInt(), it.getPixel(150, 100), 3); near(0xFF4040C0.toInt(), it.getPixel(250, 100), 3); near(0xFF808080.toInt(), it.getPixel(20, 20)) }
        e.edit { it.updateGroup(g()) { x -> x.copy(opacity = 1f, blend = Blend.MULTIPLY) } }; idle(); near(0xFF800000.toInt(), image().getPixel(150, 100), 3)
        // Un livello ritagliato sopra il gruppo si vede solo dove il gruppo ha pixel.
        e.edit { it.updateGroup(g()) { x -> x.copy(blend = null) } }; e.touch { it.copy(activeId = b) }; e.addLayer(); e.fillLayer(green); idle(); val c = doc.activeId; assertEquals(g(), doc.active.group); e.place(listOf(c), 0, g()); e.edit { it.update(c) { l -> l.copy(clip = true) } }; idle()
        image().let { near(green, it.getPixel(150, 100)); near(0xFF808080.toInt(), it.getPixel(150, 200)) }; e.deleteLayer(c); idle()
        // Nascosto il gruppo, non si dipinge dentro.
        e.touch { it.copy(activeId = b) }; e.edit { it.updateGroup(g()) { x -> x.copy(visible = false) } }; idle(); near(0xFF808080.toInt(), image().getPixel(150, 100)); stroke(20f, 20f, 60f, 20f); idle(); assertEquals(1, errors.size); errors.clear(); e.edit { it.updateGroup(g()) { x -> x.copy(visible = true) } }
        // Trasformare il gruppo sposta tutti i livelli, maschere comprese.
        e.addMask(b); idle(); stroke(250f, 150f, 250f, 160f, color = Color.BLACK, d = 30f); near(0xFF808080.toInt(), image().getPixel(250, 155))
        val i = wait<FloatInfo?> { e.transformStart(listOf(g()), it) }!!; assertTrue("${i.bounds}", i.bounds.w in 330..345); e.transformUpdate(TransformBox.of(i.bounds, 600, 500).move(V(100f, 200f)).mesh(), 0); e.transformEnd(true); idle()
        val moved = image(); near(red, moved.getPixel(250, 300)); near(blue, moved.getPixel(350, 270)); near(0xFF808080.toInt(), moved.getPixel(350, 355)); near(0xFF808080.toInt(), moved.getPixel(150, 100))
        e.duplicateLayer(g()); idle(); assertEquals(2, doc.groups.size); assertEquals(5, doc.layers.size); near(red, image().getPixel(250, 300)); e.undo(); idle()
        e.flattenGroup(g()); idle(); assertEquals(0, doc.groups.size); assertEquals(2, doc.layers.size); same(moved, image()); e.undo(); idle(); e.mergeNodes(listOf(base, g())); idle(); assertEquals(1, doc.layers.size); same(moved, image()); e.undo(); idle(); e.mergeDown(g()); idle(); assertEquals(1, doc.layers.size); same(moved, image())
        assertTrue("$errors", errors.isEmpty()) }

    @Test fun cloneCopiesFromTheSource() {
        stroke(100f, 100f, 200f, 100f, d = 60f); stroke(150f, 90f, 150f, 110f, color = blue, d = 20f)
        e.strokeBegin(Tool.CLONE, hard, 40f, 1f, 0, true, 0f, Pt(300f, 300f, 1f), V(100f, 100f)); e.strokeMove((1..20).map { Pt(300f + it * 5, 300f, 1f, t = it * 8L) }, null); e.strokeEnd(); idle()
        image(false).let { near(red, it.getPixel(310, 300)); near(blue, it.getPixel(350, 300)); near(red, it.getPixel(390, 312)); assertEquals(0, it.getPixel(350, 330)); near(red, it.getPixel(150, 122)) }
        // Copiare il vuoto cancella; fuori dalla tela conta come vuoto.
        e.strokeBegin(Tool.CLONE, hard, 80f, 1f, 0, true, 0f, Pt(150f, 100f, 1f), V(-200f, -200f)); e.strokeMove(listOf(Pt(152f, 100f, 1f, t = 8)), null); e.strokeEnd(); idle(); assertEquals(0, image(false).getPixel(150, 100)); e.undo(); idle(); near(blue, image().getPixel(150, 100)); assertTrue("$errors", errors.isEmpty()) }

    @Test fun perspectiveBlurGrowsFromTheCentre() {
        for (x in listOf(60f, 300f, 540f)) stroke(x, -20f, x, 520f, color = Color.BLACK, d = 12f); val dark = { b: Bitmap, x: Int -> 255 - Color.red(b.getPixel(x, 250)) }; val v = floatArrayOf(.6f, 0f, 300f, 250f)
        assertTrue(wait { e.filterStart(Filter.PERSPECTIVE, it) }); e.filterUpdate(v, 0, null); idle(); e.filterEnd(true); idle(); image().let { assertTrue("centro ${dark(it, 300)}", dark(it, 300) > 200); assertTrue("bordi ${dark(it, 60)} ${dark(it, 540)}", dark(it, 60) in 20..180 && dark(it, 540) in 20..180) }; e.undo()
        assertTrue(wait { e.filterStart(Filter.PERSPECTIVE, it) }); e.filterUpdate(v, 1, null); e.filterEnd(true); idle(); image().let { assertTrue("da un lato solo ${dark(it, 60)} ${dark(it, 540)}", dark(it, 60) > 250 && dark(it, 540) < 200) }; assertTrue("$errors", errors.isEmpty()) }

    @Test fun colourSpacesKeepTheLook() {
        e.fillLayer(red); idle(); e.changeSpace(Space.P3); idle(); assertTrue(doc.space.p3); val b = image(); assertTrue(b.colorSpace!!.isWideGamut); near(red, b.getPixel(5, 5), 4); val raw = doc.active.tiles[0]!!.raw(); assertTrue("${raw[0].toInt() and 255} ${raw[1].toInt() and 255}", raw[0].toInt() and 255 in 232..236 && raw[1].toInt() and 255 in 49..53)
        // Un'immagine sRGB inserita su una tela P3 mantiene il suo colore.
        wait<FloatInfo?> { e.insertBitmap(Bitmap.createBitmap(50, 50, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF00C000.toInt()) }, "x", it) }; e.transformUpdate(TransformBox.of(IRect(0, 0, 50, 50), 50, 50).mesh(), 1); e.transformEnd(true); idle(); near(0xFF00C000.toInt(), image().getPixel(25, 25), 4)
        e.changeSpace(Space.SRGB); idle(); near(red, image().getPixel(100, 100), 4); repeat(3) { e.undo() }; idle(); assertEquals(Space.SRGB, doc.space); near(red, image().getPixel(100, 100), 0); assertTrue("$errors", errors.isEmpty()) }

    @Test fun groupsStacksAndPrintFiles() {
        val out = File(app.getExternalFilesDir(null), "out").apply { mkdirs() }; stroke(100f, 100f, 400f, 100f); val a = doc.activeId; e.addLayer(); stroke(250f, 50f, 250f, 300f, color = blue); val b = doc.activeId; e.addLayer(); stroke(50f, 400f, 550f, 400f, color = 0xFF00A040.toInt()); val c = doc.activeId
        e.groupNodes(listOf(a, b)); idle(); e.groupNodes(listOf(g(), c)); idle(); e.edit { d -> d.updateGroup(d.groups[0].id) { it.copy(name = "Interno é", opacity = .6f, blend = Blend.MULTIPLY) } }; idle(); assertEquals(2, doc.groups.size); val img = image()
        val t = TransformBox.of(IRect(0, 0, 1, 1), 1, 1); assertNotNull(t); val o = ByteArrayOutputStream(); Export.write(Format.ORA, doc, img, o); val r = Export.readOra(o.toByteArray().inputStream()); assertEquals(2, r.groups.size); assertEquals(1, r.groups.count { it.parent != 0 }); assertEquals("Interno é", r.groups.first { it.parent != 0 }.name)
        val press = app.profiles.press(""); for (f in listOf(Format.PSD, Format.TIFF)) File(out, "g.${f.ext}").outputStream().use { Export.write(f, doc, img, it) }; for (f in listOf(Format.TIFF, Format.PDF)) File(out, "cmyk.${f.ext}").outputStream().use { Export.write(f, doc, img, it, press) }; img.compress(Bitmap.CompressFormat.PNG, 100, File(out, "g.png").outputStream())
        val s = app.store; val pila = s.newId(); val ids = listOf(s.newId(pila), s.newId()); try {
            s.nameStack(pila, "Pila"); for (i in ids) s.save(i, "P", doc.copy(space = Space.P3), Guide(), null); assertEquals(pila, s.list().first { it.id == ids[0] }.stack); s.setStack(ids, pila); s.save(ids[1], "P", doc, Guide(), null); assertEquals("il salvataggio non perde la pila", 2, s.list().count { it.stack == pila }); assertEquals("Pila", s.stacks()[pila])
            assertEquals(Space.P3, s.load(ids[0]).doc.space); val l = s.load(ids[1]).doc; assertEquals(doc.groups, l.groups); e.open(l); idle(); assertTrue(img.sameAs(image())); e.open(r); idle(); assertTrue(image(false).getPixel(150, 100) != 0) } finally { ids.forEach(s::delete) }
        assertTrue("$errors", errors.isEmpty()) }

    @Test fun ownBrushFilesRoundTrip() {
        val tip = byteArrayOf(1, 2, 3); val b = hard.copy(name = "Mio", shape = "file:tips/x.png", grain = "carta"); val f = com.enricomika.prodraw.io.Import.export(listOf(b, hard)) { tip }; assertTrue(com.enricomika.prodraw.io.Import.isBrush(f)); val r = com.enricomika.prodraw.io.Import.brushes(f, "x")
        assertEquals(2, r.size); assertArrayEquals(tip, r[0].shape!!.png); assertEquals("carta", r[0].brush.grain); assertEquals(b.values, r[0].brush.values); assertNull(r[1].shape)
        val z = ByteArrayOutputStream().also { o -> java.util.zip.ZipOutputStream(o).use { it.putNextEntry(java.util.zip.ZipEntry("Swatches.json")); it.write("[{\"name\":\"Toni\",\"swatches\":[{\"hue\":0,\"saturation\":1,\"brightness\":1},null,{\"hue\":0.6666667,\"saturation\":1,\"brightness\":1}]}]".toByteArray()) } }.toByteArray()
        val p = com.enricomika.prodraw.io.Import.palettes(z, "a.swatches") { 0 }!!.single(); assertEquals("Toni", p.name); assertEquals(listOf(red, blue), p.colors) }
}
