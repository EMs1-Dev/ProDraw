package com.enricomika.prodraw

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.enricomika.prodraw.brush.Brush
import com.enricomika.prodraw.brush.P
import com.enricomika.prodraw.engine.*
import com.enricomika.prodraw.io.*
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Stili del testo, ricolora, livelli separati, video trasparente, firma e autore. */
@RunWith(AndroidJUnit4::class)
class NewsTest {
    private val ins = InstrumentationRegistry.getInstrumentation()
    private val app get() = ins.targetContext.applicationContext as App
    private val e get() = app.engine
    private val hard = Brush("t", "t", "t", values = mapOf(P.STREAMLINE to 0f, P.SPACING to .1f, P.PRESS_SIZE to 0f))
    private val red = 0xFFFF0000.toInt(); private val blue = 0xFF0000FF.toInt(); private val green = 0xFF00FF00.toInt()
    private val errors = java.util.Collections.synchronizedList(ArrayList<String>())
    private val doc get() = e.state.value.doc!!
    private val dir get() = File(app.getExternalFilesDir(null), "out").apply { mkdirs() }

    private fun <T> wait(f: ((T) -> Unit) -> Unit): T { var r: T? = null; val l = CountDownLatch(1); f { r = it; l.countDown() }; assertTrue("scaduto; errori: $errors", l.await(60, TimeUnit.SECONDS)); @Suppress("UNCHECKED_CAST") return r as T }
    private fun idle() { wait<Unit> { c -> e.whenIdle { c(Unit) } }; ins.waitForIdleSync() }
    private fun image(): Bitmap = wait { cb -> e.render(true) { b, _ -> cb(b) } }
    private fun stroke(x0: Float, y0: Float, x1: Float, y1: Float, color: Int, d: Float = 40f) { e.strokeBegin(Tool.BRUSH, hard, d, 1f, color, true, 0f, Pt(x0, y0, 1f)); e.strokeMove((1..20).map { i -> Pt(x0 + (x1 - x0) * i / 20, y0 + (y1 - y0) * i / 20, 1f) }, null); e.strokeEnd(); idle() }
    private fun near(want: Int, got: Int, tol: Int = 3, why: String = "") = assertTrue("$why atteso %08X, trovato %08X %s".format(want, got, errors), listOf(0, 8, 16, 24).all { Math.abs((want ushr it and 255) - (got ushr it and 255)) <= tol })
    private fun clean() { idle(); assertTrue("$errors", errors.isEmpty()) }

    @Before fun open() { e.onError = { errors += it }; e.open(Doc.blank(600, 500)); idle() }

    @Test fun textStyles() {
        val s = TextSpec("uno due tre\nuna riga molto più lunga\nfine", "sans", 40f, red, m = listOf(1f, 0f, 0f, 1f, 30f, 30f)); val f = Typeface.SANS_SERIF; val plain = TextArt.bounds(s, f)
        fun ink(t: TextSpec): Set<Int> { val id = wait<Int?> { cb -> e.addText(t, cb) }!!; val b = image(); val p = IntArray(600 * 500).also { b.getPixels(it, 0, 600, 0, 0, 600, 500) }; e.undo(); idle(); assertTrue(doc.layers.none { it.id == id }); return p.indices.filter { p[it] != -1 }.toSet() }
        fun right(p: Set<Int>, y0: Float, y1: Float) = p.filter { it / 600 in y0.toInt()..y1.toInt() }.maxOf { it % 600 }
        val a = ink(s); val lh = plain.height() / 3; val just = s.copy(align = 3); assertEquals(plain.width(), TextArt.bounds(just, f).width(), .5f); val j = ink(just)
        assertTrue("la prima riga arriva in fondo", right(a, 30f, 30 + lh * .9f) < 30 + plain.width() * .7f && right(j, 30f, 30 + lh * .9f) > 30 + plain.width() * .95f); assertEquals("l'ultima resta com'è", right(a, 32 + lh * 2, 29 + lh * 3).toFloat(), right(j, 32 + lh * 2, 29 + lh * 3).toFloat(), 1f)
        val u = ink(s.copy(underline = true)); assertTrue("la riga sotto aggiunge soltanto", u.containsAll(a) && u.size > a.size + plain.width()); val o = ink(s.copy(size = 90f, text = "I", outline = .03f)); val full = ink(s.copy(size = 90f, text = "I")); assertTrue("vuoto dentro: ${o.size} e ${full.size}", o.size < full.size * 1.6 && o.isNotEmpty() && (full - o).isNotEmpty())
        val v = TextArt.bounds(s.copy(text = "alto", vertical = true), f); assertTrue("$v", v.height() > v.width() * 2); val two = s.copy(text = "ab\ncd", vertical = true); assertTrue(TextArt.bounds(two, f).left == 0f); assertTrue("il giapponese va verso sinistra", TextArt.bounds(two.copy(text = "あい\nうえ"), f).right <= .01f)
        assertTrue(ink(two).isNotEmpty()); val all = s.copy(underline = true, outline = .05f, vertical = true, align = 3); wait<Int?> { cb -> e.addText(all, cb) }; app.store.save("stili", "P", doc, Guide(), null, Stats(author = "Ada")); val r = app.store.load("stili"); app.store.delete("stili")
        assertEquals("Ada", r.stats.author); val t = r.doc.active.text!!; assertTrue(t.underline && t.vertical && t.align == 3 && t.outline == .05f); clean()
    }

    @Test fun recolorTouchesOneOrAll() {
        stroke(100f, 100f, 200f, 100f, red); stroke(100f, 300f, 200f, 300f, red); stroke(400f, 100f, 500f, 100f, blue)
        fun tap(all: Boolean) { e.fillStart(150f, 100f, green, .2f, all, own = true); e.fillEnd(true); idle() }
        tap(false); var b = image(); near(green, b.getPixel(150, 100)); near(red, b.getPixel(150, 300)); near(blue, b.getPixel(450, 100)); near(-1, b.getPixel(300, 200)); e.undo(); idle()
        tap(true); b = image(); near(green, b.getPixel(150, 100)); near(green, b.getPixel(150, 300)); near(blue, b.getPixel(450, 100)); near(-1, b.getPixel(300, 200)); clean()
    }

    @Test fun crystalsAndEdgeBend() { if (!e.liquifySupported) return
        fun thick(b: Bitmap) = (0 until 500).count { b.getPixel(300, it) != -1 }
        fun run(kind: Int, dx: Float): Bitmap { assertTrue(wait { cb -> e.filterStart(Filter.LIQUIFY, cb) }); repeat(10) { k -> e.liquify(kind, 280f + k * 4, 250f, dx, 0f, 300f, 1f) }; e.filterEnd(true); idle(); return image().also { e.undo(); idle() } }
        stroke(100f, 250f, 500f, 250f, red, 80f); val flat = image(); val was = thick(flat); val edge = thick(run(6, 1f)); assertTrue("bordo: da $was a $edge", edge in 1 until was * 3 / 4)
        val c = run(5, 1f); var n = 0; for (x in 200..400 step 2) for (y in 180..320 step 2) if (flat.getPixel(x, y) != c.getPixel(x, y)) n++; assertTrue("cristalli: $n", n > 150); near(red, c.getPixel(120, 250), why = "lontano non cambia"); clean()
    }

    @Test fun layersAsImages() {
        stroke(100f, 100f, 200f, 100f, red); e.addLayer(); idle(); stroke(100f, 300f, 200f, 300f, blue); val top = doc.active.id; e.touch { d -> d.copy(groups = listOf(Group(90, "Sfondo/1")), layers = d.layers.map { if (it.id == top) it.copy(group = 90) else it }) }; e.addLayer(); idle(); e.touch { d -> d.copy(layers = d.layers.map { if (it.id == d.activeId) it.copy(visible = false) else it }) }; idle()
        val o = ByteArrayOutputStream(); Export.write(Format.LAYERS, doc, image(), o); val m = LinkedHashMap<String, Bitmap>(); ZipInputStream(ByteArrayInputStream(o.toByteArray())).use { z -> while (true) { val n = z.nextEntry ?: break; m[n.name] = BitmapFactory.decodeStream(ByteArrayInputStream(z.readBytes())) } }
        assertEquals("${m.keys}", 2, m.size); val k = m.keys.toList(); assertTrue("${m.keys}", k[0].startsWith("01 ") && k[1].startsWith("Sfondo1/02 ")); near(red, m[k[0]]!!.getPixel(150, 100)); near(0, m[k[0]]!!.getPixel(150, 300)); near(blue, m[k[1]]!!.getPixel(150, 300)); assertEquals(600, m[k[1]]!!.width); clean()
    }

    /** Il file resta in "out": che la trasparenza ci sia davvero lo si vede con un lettore che la conosce. */
    @Test fun transparentVideo() {
        val f = File(dir, "velo.webm"); WebM(f, 10).use { w -> for (k in 0 until 24) { val b = Bitmap.createBitmap(320, 240, Bitmap.Config.ARGB_8888); val c = android.graphics.Canvas(b); val p = android.graphics.Paint(); p.color = red; c.drawRect(k * 5f, 40f, k * 5f + 80, 120f, p); p.color = 0x8000FF00.toInt(); c.drawRect(160f, 140f, 300f, 220f, p); w.add(b); b.recycle() }; w.finish() }
        assertTrue(f.length() > 1000); android.media.MediaMetadataRetriever().use { r -> r.setDataSource(f.path); assertEquals("320", r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)); val ms = r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toLong(); assertTrue("$ms", ms in 2200..2600); near(red, r.getFrameAtTime(1_000_000, android.media.MediaMetadataRetriever.OPTION_CLOSEST)!!.getPixel(90, 80), 8) }
    }

    @Test fun authorInTheFiles() {
        stroke(100f, 100f, 200f, 100f, red); val img = image(); val who = "Zoë d'Àvila"; val f = listOf(Format.PNG, Format.JPEG, Format.TIFF, Format.PDF).associateWith { x -> File(dir, "autore.${x.ext}").also { o -> o.outputStream().use { Export.write(x, doc, img, it, author = who) } } }
        for (x in listOf(Format.PNG, Format.JPEG)) near(red, BitmapFactory.decodeFile(f[x]!!.path).getPixel(150, 100), 6); for (x in listOf(Format.JPEG, Format.TIFF)) { assertTrue("$x", String(f[x]!!.readBytes(), Charsets.ISO_8859_1).contains(String(who.toByteArray(), Charsets.ISO_8859_1))); assertEquals("il lettore di Android conosce solo l'ASCII", who.map { if (it.code < 128) "$it" else "??" }.joinToString(""), android.media.ExifInterface(f[x]!!.path).getAttribute(android.media.ExifInterface.TAG_ARTIST)?.replace(Regex("[^ -~]"), "?")) }
        assertTrue(String(f[Format.PNG]!!.readBytes()).contains("Author\u0000\u0000\u0000\u0000\u0000$who")); Booklet(android.os.ParcelFileDescriptor.open(f[Format.PDF]!!, android.os.ParcelFileDescriptor.MODE_READ_ONLY)).use { assertEquals(1, it.count) }
        val o = ByteArrayOutputStream(); Export.write(Format.PNG, doc, img, o); assertFalse(String(o.toByteArray()).contains("Author")); clean()
    }

    @Test fun signatureStaysSharp() {
        val s = Signature(listOf(floatArrayOf(10f, 20f, 1f, 110f, 20f, 1f, 210f, 70f, .5f), floatArrayOf(50f, 50f, .6f))); assertEquals(1f, s.w, .001f); assertEquals(.25f, s.h, .001f); val r = Signature.parse(s.json())!!; assertEquals(s.strokes.size, r.strokes.size); for ((a, b) in s.strokes.zip(r.strokes)) assertArrayEquals(a, b, .001f)
        val b = r.draw(400, blue); assertEquals(400, b.width); assertTrue(b.height in 110..130); near(blue, b.getPixel(60, 12), 40); assertEquals(0, Color.alpha(b.getPixel(390, 14))); assertNull(Signature.parse("[]")); assertNull(Signature.parse("boh"))
    }

    @Test fun previewOfAClosedDrawing() {
        stroke(100f, 100f, 200f, 100f, red); val d = doc; e.close(); idle(); val b = wait<Bitmap?> { cb -> e.glimpse(d, 300, cb) }!!; assertEquals(300, b.width); near(red, b.getPixel(75, 50), 6); assertNull(e.state.value.doc); clean()
    }

    @Test fun widgetShowsTheDrawing() {
        assertTrue(android.appwidget.AppWidgetManager.getInstance(app).installedProviders.any { it.provider.className == LastWidget::class.java.name }); val f = File(app.cacheDir, "mini.png"); f.outputStream().use { Bitmap.createBitmap(300, 200, Bitmap.Config.ARGB_8888).apply { eraseColor(green) }.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val b = Bitmap.createBitmap(500, 500, Bitmap.Config.ARGB_8888); ins.runOnMainSync { for (a in listOf(null, Artwork("x", "Tramonto sul mare", 300, 200, 0, f))) { val v = LastWidget.views(app, a).apply(app, android.widget.FrameLayout(app)); val s = android.view.View.MeasureSpec.makeMeasureSpec(500, android.view.View.MeasureSpec.EXACTLY); v.measure(s, s); v.layout(0, 0, 500, 500); assertTrue(v.hasOnClickListeners()); b.eraseColor(0); v.draw(android.graphics.Canvas(b)) } }
        near(green, b.getPixel(250, 200), 6); File(dir, "widget.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }

    @Test fun whatIsRememberedComesBack() { val s = app.settings; val m = s.marks; val f = s.formats
        try { s.marks = mapOf("china|s" to listOf(.1f, .5f)); assertEquals(listOf(.1f, .5f), s.marks["china|s"]); val x = CanvasFormat("Vignetta", 1200, 800, 300, -1, "p3", 16); s.formats = listOf(x); assertEquals(listOf(x), s.formats) } finally { s.marks = m; s.formats = f } }
}
