package com.enricomika.prodraw

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.media.MediaMetadataRetriever
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.enricomika.prodraw.brush.Brush
import com.enricomika.prodraw.brush.P
import com.enricomika.prodraw.engine.*
import com.enricomika.prodraw.io.*
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Animazione, time-lapse e modelli 3D. */
@RunWith(AndroidJUnit4::class)
class MotionTest {
    private val ins = InstrumentationRegistry.getInstrumentation()
    private val app get() = ins.targetContext.applicationContext as App
    private val e get() = app.engine
    private val hard = Brush("t", "t", "t", values = mapOf(P.STREAMLINE to 0f, P.SPACING to .1f, P.PRESS_SIZE to 0f))
    private val red = 0xFFFF0000.toInt(); private val blue = 0xFF0000FF.toInt(); private val green = 0xFF00FF00.toInt()
    private val errors = java.util.Collections.synchronizedList(ArrayList<String>())
    private val doc get() = e.state.value.doc!!
    private val dir get() = File(app.cacheDir, "prova").apply { mkdirs() }

    private fun <T> wait(f: ((T) -> Unit) -> Unit): T { var r: T? = null; val l = CountDownLatch(1); f { r = it; l.countDown() }; assertTrue("scaduto; errori: $errors", l.await(60, TimeUnit.SECONDS)); @Suppress("UNCHECKED_CAST") return r as T }
    private fun idle() { wait<Unit> { c -> e.whenIdle { c(Unit) } }; ins.waitForIdleSync() }
    private fun image(): Bitmap = wait { cb -> e.render(true) { b, _ -> cb(b) } }
    private fun stroke(x0: Float, y0: Float, x1: Float, y1: Float, color: Int, d: Float = 40f, tool: Tool = Tool.BRUSH, b: Brush = hard) { e.strokeBegin(tool, b, d, 1f, color, true, 0f, Pt(x0, y0, 1f)); e.strokeMove((1..20).map { i -> Pt(x0 + (x1 - x0) * i / 20, y0 + (y1 - y0) * i / 20, 1f, t = i * 8L) }, null); e.strokeEnd(); idle() }
    private fun near(want: Int, got: Int, tol: Int = 3, why: String = "") { val ok = listOf(0, 8, 16, 24).all { Math.abs((want ushr it and 255) - (got ushr it and 255)) <= tol }; assertTrue("$why atteso %08X, trovato %08X %s".format(want, got, errors), ok) }
    private fun clean() { idle(); assertTrue("$errors", errors.isEmpty()) }
    private fun solid(w: Int, h: Int, c: Int) = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply { eraseColor(c) }

    @Before fun open() { e.onError = { errors += it }; e.open(Doc.blank(600, 500)); idle() }

    // ---- pagine e video ----

    @Test fun pagesBecomeOnePdf() {
        e.touch { it.copy(anim = Anim(pages = true), dpi = 72) }; stroke(100f, 100f, 200f, 100f, red); e.addFrame(); stroke(100f, 300f, 200f, 300f, blue); e.addFrame(); stroke(400f, 100f, 500f, 100f, green)
        assertEquals("Pagina 3", doc.active.name); val b = image(); near(green, b.getPixel(450, 100)); near(-1, b.getPixel(150, 300))
        val picked = wait<Int> { cb -> e.pick(150f, 300f, false, cb) }; near(-1, picked, why = "le altre pagine non si intravedono")
        assertEquals(listOf(0, 1, 2), doc.pageList()); e.touch { it.copy(anim = it.anim!!.copy(back = true)) }; idle(); assertEquals(listOf(1, 2), doc.pageList())
        val f = File(dir, "pagine.pdf"); f.outputStream().use { o -> val book = Print.Book(o, null, false, 72); for (k in doc.pageList()) book.page(wait<Bitmap?> { cb -> e.renderFrame(k, 600, true, cb) }!!); book.finish() }
        Booklet(android.os.ParcelFileDescriptor.open(f, android.os.ParcelFileDescriptor.MODE_READ_ONLY)).use { p -> assertEquals(2, p.count); assertEquals(600 to 500, p.size); val one = p.page(0, 600, 500); near(red, one.getPixel(150, 100), 6); near(blue, one.getPixel(150, 300), 6); near(-1, one.getPixel(450, 100), 6)
            val two = p.page(1, 300, 400); near(green, two.getPixel(225, 125), 6, "seconda pagina, centrata in alto e in basso"); near(-1, two.getPixel(225, 10), 6) }
        assertEquals(Triple(300, 2479, 3508), Booklet.fit(10, 595, 842, 8192) { _, _ -> 100 }); assertEquals(150, Booklet.fit(60, 595, 842, 8192) { w, h -> 200_000_000 / (w * h) }.first); clean()
    }

    @Test fun videoFramesComeIn() {
        val f = File(dir, "film.mp4"); Mp4(f, 10).use { w -> for (c in listOf(red, green, blue)) w.add(solid(320, 160, c), 10); w.finish() }
        Film(app, android.net.Uri.fromFile(f)).use { v -> assertEquals(320 to 160, v.w to v.h); assertTrue("${v.ms}", v.ms in 2800..3200); assertTrue("${v.fps}", v.fps in 8f..12f); val t = Film.times(0f, 3f, 2); assertEquals(6, t.size); assertEquals(listOf(250L, 750L), t.take(2)); assertEquals(3, Film.times(0f, 3f, 2, 3).size)
            val l = arrayOfNulls<Array<Tile?>>(6).also { o -> v.frames(t, 600, 500) { i, b -> assertNull(o[i]); o[i] = Export.placed(b, 600, 500, Space.SRGB, 8) } }.map { it!! }; near(green, v.shot(1500, 100, 100)!!.getPixel(50, 20), 24); e.addFrames(l, "Video") { it.copy(fps = 2) }; idle(); assertEquals(7, doc.frames.size); assertEquals(1, doc.frameIndex); assertTrue(doc.animated)
            for ((k, c) in listOf(1 to red, 4 to green, 6 to blue)) { val b = wait<Bitmap?> { cb -> e.renderFrame(k, 600, true, cb) }!!; near(c, b.getPixel(300, 250), 24, "fotogramma $k"); near(-1, b.getPixel(300, 20), 3, "sopra e sotto resta vuoto") } }
        e.undo(); idle(); assertEquals(1, doc.frames.size); clean()
    }

    // ---- animazione ----

    @Test fun framesPlayOneAtATime() {
        stroke(100f, 100f, 200f, 100f, red); e.touch { it.copy(anim = Anim(onion = 1, onionAlpha = .5f)) }; e.addFrame(); stroke(100f, 300f, 200f, 300f, blue); e.addFrame(); stroke(400f, 100f, 500f, 100f, green)
        assertEquals(3, doc.frames.size); assertEquals(2, doc.frameIndex)
        // L'immagine esportata è il fotogramma attuale da solo; sullo schermo quello prima si intravede.
        val b = image(); near(green, b.getPixel(450, 100)); near(-1, b.getPixel(150, 300)); near(-1, b.getPixel(150, 100))
        val seen = wait<Bitmap> { cb -> e.thumbnail(600, true, cb) }; near(-1, seen.getPixel(150, 300), why = "le miniature sono senza velature")
        val picked = wait<Int> { cb -> e.pick(150f, 300f, false, cb) }; assertTrue("il vicino si intravede: %08X".format(picked), picked != -1 && Color.red(picked) > 150)
        val f = wait<Bitmap?> { cb -> e.renderFrame(0, 300, true, cb) }!!; assertEquals(300, f.width); near(red, f.getPixel(75, 50)); near(-1, f.getPixel(225, 50))
        // Sfondo fisso: il primo fotogramma sta sotto a tutti.
        e.touch { it.copy(anim = it.anim!!.copy(back = true)) }; idle(); val g = image(); near(red, g.getPixel(150, 100)); near(green, g.getPixel(450, 100)); assertEquals(listOf(1, 2), doc.sequence())
        e.duplicateFrame(); idle(); assertEquals(4, doc.frames.size); assertEquals(3, doc.frameIndex); e.undo(); idle(); assertEquals(3, doc.frames.size); clean()
    }

    @Test fun animationIsSavedAndExported() {
        for ((i, c) in listOf(red, green, blue).withIndex()) { if (i > 0) e.addFrame(); if (i == 0) { e.touch { it.copy(anim = Anim(fps = 10, loop = Loop.PINGPONG)) } }; stroke(50f, 100f + i * 100, 550f, 100f + i * 100, c) }
        e.touch { d -> d.copy(anim = d.anim!!.copy(hold = mapOf(d.frames[1].id to 2))) }; idle(); assertEquals(listOf(0, 1, 1, 1, 2, 1, 1, 1), doc.sequence())
        val id = app.store.newId(); app.store.save(id, "a", doc, Guide(), null); val o = app.store.load(id).doc; assertEquals(doc.anim, o.anim); app.store.delete(id)
        val shots = listOf(0, 1, 2, 1).map { k -> wait<Bitmap?> { cb -> e.renderFrame(k, 300, true, cb) }!! }; val ticks = listOf(1, 3, 1, 3)
        // GIF: la rilegge il decodificatore di sistema.
        val gif = File(dir, "a.gif"); Gif(gif.outputStream().buffered(), 10, true).use { g -> shots.forEachIndexed { i, b -> g.add(b, ticks[i]) }; g.finish() }
        val dr = ImageDecoder.decodeDrawable(ImageDecoder.createSource(gif)); assertTrue(dr is AnimatedImageDrawable); assertEquals(300, dr.intrinsicWidth); near(red, BitmapFactory.decodeFile(gif.path).getPixel(150, 50), 6)
        // PNG animato: chi non lo conosce vede il primo fotogramma.
        val png = File(dir, "a.png"); Apng(png.outputStream().buffered(), 4, 10, true).use { g -> shots.forEachIndexed { i, b -> g.add(b, ticks[i]) }; g.finish() }; near(red, BitmapFactory.decodeFile(png.path).getPixel(150, 50))
        val mp4 = File(dir, "a.mp4"); Mp4(mp4, 10).use { g -> shots.forEachIndexed { i, b -> g.add(b, ticks[i]) }; g.finish() }
        MediaMetadataRetriever().use { m -> m.setDataSource(mp4.path); assertEquals(300, m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)!!.toInt()); assertEquals(8, m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT)!!.toInt()); val t = m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toInt(); assertTrue("durata $t", t in 700..900)
            near(red, m.getFrameAtIndex(0)!!.getPixel(150, 50), 24, "video 0"); near(green, m.getFrameAtIndex(2)!!.getPixel(150, 100), 24, "video 2"); near(blue, m.getFrameAtIndex(4)!!.getPixel(150, 150), 24, "video 4") }
        val zip = ByteArrayOutputStream(); FrameZip(zip).use { g -> shots.forEachIndexed { i, b -> g.add(b, ticks[i]) }; g.finish() }; ZipInputStream(zip.toByteArray().inputStream()).use { z -> assertEquals(8, generateSequence { z.nextEntry }.count()) }; clean()
    }

    @Test fun gifKeepsPhotosAndTransparency() {
        val w = 160; val h = 120; val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); for (y in 0 until h) for (x in 0 until w) b.setPixel(x, y, if (x < 20) 0 else Color.rgb(x * 255 / w, y * 255 / h, (x * 7 + y * 3) % 256))
        val o = ByteArrayOutputStream(); Gif(o, 12, true).run { add(b); finish() }; val r = BitmapFactory.decodeByteArray(o.toByteArray(), 0, o.size()); assertEquals(0, Color.alpha(r.getPixel(5, 5))); var err = 0L
        for (y in 0 until h) for (x in 20 until w) { val p = b.getPixel(x, y); val q = r.getPixel(x, y); err += Math.abs(Color.red(p) - Color.red(q)) + Math.abs(Color.green(p) - Color.green(q)) + Math.abs(Color.blue(p) - Color.blue(q)) }
        val mean = err / 3.0 / ((w - 20) * h); assertTrue("scarto medio $mean", mean < 14)
    }

    // ---- time-lapse ----

    private fun lapse(): File { val f = File(dir, "l.bin"); f.delete(); e.record(Lapse(f)); return f }
    private fun shots(f: File): LapseReader { idle(); val l = CountDownLatch(1); Lapse.whenWritten { l.countDown() }; l.await(20, TimeUnit.SECONDS); return LapseReader(f) }

    @Test fun lapseFollowsTheDrawing() {
        val f = lapse(); stroke(100f, 100f, 300f, 100f, red); stroke(100f, 300f, 300f, 300f, blue); stroke(400f, 100f, 400f, 400f, green)
        shots(f).use { r -> assertEquals(3, r.count); assertEquals(600 to 500, r.size); near(-1, r.frame(0).getPixel(200, 300), 6); near(red, r.frame(0).getPixel(200, 100), 12); near(-1, r.frame(1).getPixel(400, 200), 6); near(green, r.frame(2).getPixel(400, 200), 12); near(red, r.frame(2).getPixel(200, 100), 12); near(-1, r.frame(0).getPixel(400, 200), 6) }
        // I passi annullati spariscono, e ciò che si disegna dopo riparte da lì.
        e.undo(); e.undo(); idle(); shots(f).use { assertEquals(1, it.count) }; stroke(100f, 300f, 300f, 300f, green); shots(f).use { r -> assertEquals(2, r.count); near(green, r.frame(1).getPixel(200, 300), 12); near(red, r.frame(1).getPixel(200, 100), 12); near(-1, r.frame(1).getPixel(400, 200), 6) }
        // Un livello privato non entra nel video.
        e.addLayer(); e.edit { d -> d.update(d.activeId) { it.copy(secret = true) } }; stroke(500f, 50f, 500f, 450f, red); shots(f).use { r -> near(-1, r.frame(r.count - 1).getPixel(500, 250), 6) }
        // Cambiando misura il video resta della misura finale.
        e.cropCanvas(IRect(0, 0, 300, 400)); idle(); shots(f).use { r -> assertEquals(300 to 400, r.size); val b = solid(300, 400, 0); r.draw(0, b); r.draw(r.count - 1, b); near(red, b.getPixel(200, 100), 12) }
        // Un file interrotto a metà si apre lo stesso.
        val n = shots(f).use { it.count }; e.record(null); idle(); val all = f.readBytes(); f.writeBytes(all.copyOf(all.size - 40)); LapseReader(f).use { assertEquals(n - 1, it.count) }; clean()
    }

    @Test fun lapseBecomesVideo() {
        val f = lapse(); repeat(12) { stroke(50f + it * 40, 60f, 50f + it * 40, 440f, if (it % 2 == 0) red else blue, 24f) }
        shots(f).use { r -> assertEquals(12, r.count); val plan = LapseReader.plan(r.count, 8, 30); assertEquals(12 + 12, plan.size); val out = File(dir, "l.mp4"); val b = solid(r.size.first, r.size.second, 0); Mp4(out, 8).use { m -> for (k in plan) { r.draw(k, b); m.add(b) }; m.finish() }
            MediaMetadataRetriever().use { m -> m.setDataSource(out.path); assertEquals(24, m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT)!!.toInt()); near(red, m.getFrameAtIndex(23)!!.getPixel(50, 250), 24) } }; clean()
    }

    // ---- 3D ----

    /** Finestra finta grande come lo schermo della prova. */
    private fun model(m: Mesh, cam: Cam, w: Int = 800, h: Int = 800) { val t = android.graphics.SurfaceTexture(false).apply { setDefaultBufferSize(w, h) }; e.open(Doc.blank(1024, 1024)); e.attachSurface(android.view.Surface(t), w, h); e.setModel(m); e.setCam(cam); idle() }
    private fun texel(b: Bitmap, v: V) = b.getPixel((v.x * b.width).toInt().coerceIn(0, b.width - 1), (v.y * b.height).toInt().coerceIn(0, b.height - 1))

    @Test fun strokesLandOnTheVisibleSurface() {
        try { for (s in Solids.entries) { val m = s.mesh(); val cam = Cam(yaw = .4f, pitch = .5f); model(m, cam)
            stroke(330f, 400f, 470f, 400f, red, 60f); val b = image(); var hit = 0
            for (x in 340..460 step 10) { val v = cam.hit(m, x.toFloat(), 400f, 800, 800) ?: continue; hit++; near(red, texel(b, v), 40, "$s a $x") }; assertTrue("$s: $hit", hit > 5)
            // Dietro non arriva niente: girando il modello lo stesso punto dello schermo è pulito.
            if (s == Solids.SPHERE) { val back = cam.copy(yaw = cam.yaw + Math.PI.toFloat(), pitch = -cam.pitch); near(-1, texel(b, back.hit(m, 400f, 400f, 800, 800)!!), why = "$s dietro") }
            val p = wait<Int> { cb -> e.pick(400f, 400f, false, cb) }; if (cam.hit(m, 400f, 400f, 800, 800) != null) near(red, p, 40, "$s contagocce")
            e.undo(); idle(); val c = image(); near(-1, texel(c, cam.hit(m, 400f, 400f, 800, 800) ?: V(.5f, .5f)), why = "$s annullato") }
        } finally { e.detachSurface() }; clean()
    }

    @Test fun smudgeAndFillWorkOnTheModel() {
        try { val m = Solids.SPHERE.mesh(); val cam = Cam(yaw = 0f, pitch = 0f); model(m, cam); stroke(300f, 400f, 500f, 400f, red, 80f); val at = cam.hit(m, 400f, 470f, 800, 800)!!; near(-1, texel(image(), at), why = "prima")
            stroke(400f, 400f, 400f, 520f, 0, 80f, Tool.SMUDGE); val b = image(); val c = texel(b, at); assertTrue("lo sfumino porta il colore: %08X".format(c), Color.green(c) < 235 && Color.red(c) > 200)
            e.undo(); idle(); near(-1, texel(image(), at), why = "annullato"); e.fillStart(400f, 300f, blue, .2f); e.fillEnd(true); idle(); val v = cam.hit(m, 400f, 300f, 800, 800)!!; near(blue, texel(image(), v), 6); near(red, texel(image(), cam.hit(m, 400f, 400f, 800, 800)!!), 40)
            val pic = wait<Bitmap?> { cb -> e.picture(400, 400, cam, cb) }!!; assertEquals(0, Color.alpha(pic.getPixel(5, 5))); val q = pic.getPixel(200, 200); assertTrue("%08X".format(q), Color.red(q) > 120 && Color.blue(q) < 90)
        } finally { e.detachSurface() }; clean()
    }

    @Test fun modelsRoundTrip() {
        val m = Solids.VASE.mesh(); val tex = ByteArrayOutputStream().also { solid(64, 64, green).compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray(); val f = File(dir, "m.bin"); Models.save(m, f); val s = Models.load(f); assertArrayEquals(m.data, s.data, 0f); assertArrayEquals(m.idx, s.idx)
        val sheen = Finish(map = solid(64, 64, Color.rgb(204, 51, 0)))
        for (k in 0..5) { val o = ByteArrayOutputStream(); val fin = if (k > 2) sheen else Finish(.8f, .2f); when (k % 3) { 0 -> Models.writeGlb(m, tex, "Vaso \"blu\"", o, fin); 1 -> Models.writeObj(m, tex, "Vaso", o, fin); else -> Models.writeUsdz(m, tex, "Vaso \"blu\"", o, fin) }; val r = Models.read(listOf("a.glb", "a.zip", "a.usdz")[k % 3], o.toByteArray(), 128)
            if (k > 2) near(Color.rgb(204, 51, 0), r.finish.map!!.getPixel(60, 60), why = "materiale $k") else { assertEquals("$k", .8f, r.finish.metal, .001f); assertEquals("$k", .2f, r.finish.rough, .001f) }
            assertEquals(m.triangles, r.mesh.triangles); assertNotNull(r.paint); near(green, r.paint!!.getPixel(60, 60)); val cam = Cam(); for (x in 200..600 step 50) for (y in 200..600 step 50) { val a = cam.hit(m, x.toFloat(), y.toFloat(), 800, 800); val b = cam.hit(r.mesh, x.toFloat(), y.toFloat(), 800, 800); assertEquals("$k $x,$y", a == null, b == null); if (a != null) assertTrue("$k $x,$y $a $b", (a - b!!).len < .01f) } }
        val bad = runCatching { Models.read("a.glb", byteArrayOf(0x67, 0x6C, 0x54, 0x46, 2, 0, 0, 0, 9, 0, 0, 0, 1, 1, 1, 1, 1, 1, 1, 1), 64) }; assertTrue(bad.isFailure); assertTrue(runCatching { Models.read("a.usdz", ByteArray(10), 64) }.isFailure)
    }

    @Test fun objWithTwoMaterialsAndNoCoordinates() {
        val obj = "mtllib a.mtl\nv 0 0 0\nv 1 0 0\nv 1 1 0\nv 0 1 0\nv 0 0 1\nv 1 0 1\nv 1 1 1\nv 0 1 1\nvt 0 0\nvt 1 0\nvt 1 1\nvt 0 1\nusemtl rosso\nf 5/1 6/2 7/3 8/4\nusemtl blu\nf 2/1 1/2 4/3 3/4\n"; val mtl = "newmtl rosso\nKd 1 0 0\nnewmtl blu\nKd 0 0 1\n"
        val z = ByteArrayOutputStream(); java.util.zip.ZipOutputStream(z).use { o -> for ((n, t) in listOf("x/a.obj" to obj, "x/a.mtl" to mtl)) { o.putNextEntry(java.util.zip.ZipEntry(n)); o.write(t.toByteArray()); o.closeEntry() } }
        val r = Models.read("a.zip", z.toByteArray(), 256); assertEquals(4, r.mesh.triangles)
        assertEquals(listOf("rosso", "blu"), r.mesh.pieces.map { it.name }); fun seen(c: Cam) = c.strike(r.mesh, 400f, 400f, 800, 800)!!.let { (k, v) -> texel(r.skins[k].paint()!!, v) }
        near(red, seen(Cam(0f, 0f))); near(blue, seen(Cam(Math.PI.toFloat(), 0f)))
        val c = Models.read("c.obj", obj.replace(Regex("/\\d"), "").replace("mtllib a.mtl", "").toByteArray(), 256); assertNull(c.paint); assertEquals(4, c.mesh.triangles); assertEquals(1, c.notes.size)
    }

    // ---- materiali ----

    private val steel = Color.rgb(255, 51, 0)
    private fun finish(): Bitmap? = wait { cb -> e.renderFinish(cb) }

    @Test fun materialsArePaintedApartFromColors() {
        try { val m = Solids.SPHERE.mesh(); val cam = Cam(0f, 0f); model(m, cam); val at = cam.hit(m, 400f, 400f, 800, 800)!!; val far = cam.hit(m, 400f, 250f, 800, 800)!!; assertNull(finish())
            e.addMaterial(); stroke(330f, 400f, 470f, 400f, steel, 60f); near(-1, texel(image(), at), why = "i colori non cambiano"); near(steel, texel(finish()!!, at), 6, "materiale"); near(Color.rgb(0, 153, 0), texel(finish()!!, far), 3, "valori generali")
            // Le luci lo mostrano: il metallo bianco riflette, l'opaco no.
            val lit = wait<Bitmap?> { cb -> e.picture(800, 800, cam, cb) }!!; assertNotEquals(lit.getPixel(400, 400), lit.getPixel(400, 470))
            e.edit { it.copy(metal = 1f) }; idle(); near(Color.rgb(255, 153, 0), texel(finish()!!, far), 3, "tutto metallo"); e.undo(); idle()
            val id = app.store.newId(); app.store.save(id, "a", doc.copy(metal = .4f, rough = .3f), Guide(), null); val o = app.store.load(id).doc; app.store.delete(id); assertEquals(listOf(false, true), o.layers.map { it.material }); assertEquals(.4f, o.metal, 0f); assertEquals(.3f, o.rough, 0f); assertEquals(1, o.public().layers.size)
            // Con un colore addosso: un tratto solo, un annulla solo.
            e.touch { it.copy(activeId = 1) }; e.finishPaint = steel; stroke(330f, 250f, 470f, 250f, blue, 60f); near(blue, texel(image(), far), 30); near(steel, texel(finish()!!, far), 30); e.undo(); idle(); near(-1, texel(image(), far)); near(Color.rgb(0, 153, 0), texel(finish()!!, far), 3)
            e.finishPaint = null; e.mergeNodes(doc.layers.map { it.id }); idle(); assertEquals(1, errors.size); errors.clear(); assertEquals(2, doc.layers.size); e.flatten(); idle(); assertEquals(listOf(false, true), doc.layers.map { it.material }); near(steel, texel(finish()!!, at), 6)
        } finally { e.finishPaint = null; e.detachSurface() }; clean()
    }

    @Test fun selectionAndTransformWorkOnTheModel() {
        try { val m = Solids.SPHERE.mesh(); val cam = Cam(0f, 0f); model(m, cam); fun at(x: Float, y: Float, c: Cam = cam) = texel(image(), c.hit(m, x, y, 800, 800)!!)
            e.selectPath(android.graphics.Path().apply { addRect(300f, 300f, 400f, 500f, android.graphics.Path.Direction.CW) }, Masks.Op.ADD); stroke(320f, 400f, 480f, 400f, red, 60f); near(red, at(370f, 400f), 30, "dentro"); near(-1, at(440f, 400f), why = "fuori"); e.selectNone(); idle()
            // Si prende il segno rosso e lo si porta altrove, sempre seguendo la superficie.
            val i = wait<FloatInfo?> { cb -> e.transformStart(emptyList(), cb) }!!; assertTrue("${i.bounds}", i.bounds.l in 292..312 && i.bounds.r in 392..408 && i.bounds.t in 360..378)
            val box = com.enricomika.prodraw.input.TransformBox.of(i.bounds, 800, 800); e.transformUpdate(box.mesh(), 1); idle(); e.transformEnd(true); idle(); near(red, at(370f, 400f), 30, "fermo")
            wait<FloatInfo?> { cb -> e.transformStart(emptyList(), cb) }; e.transformUpdate(box.move(V(80f, 90f)).mesh(), 1); idle(); e.transformEnd(true); idle(); near(red, at(440f, 490f), 40, "spostato"); near(-1, at(365f, 400f), why = "da dove è partito"); e.undo(); idle(); near(red, at(370f, 400f), 30)
            // Girando il modello durante lo spostamento, il pezzo resta dov'è sullo schermo.
            wait<FloatInfo?> { cb -> e.transformStart(emptyList(), cb) }; e.transformUpdate(box.mesh(), 1); val turned = Cam(1.2f, 0f); e.setCam(turned); idle(); android.os.SystemClock.sleep(300); idle(); e.transformEnd(true); idle(); near(red, at(360f, 400f, turned), 40, "girato"); near(-1, at(370f, 400f), why = "vecchio posto")
        } finally { e.detachSurface() }; clean()
    }

    @Test fun textCloneAndDistortionsWorkOnTheModel() {
        try { val m = Solids.SPHERE.mesh(); val cam = Cam(0f, 0f); model(m, cam); fun at(x: Float, y: Float) = texel(image(), cam.hit(m, x, y, 800, 800)!!)
            val s = TextSpec("\u2588", size = 120f, color = red, align = 1, m = listOf(1f, 0f, 0f, 1f, 400f, 330f), view = listOf(0f, 0f, 1f, 0f, 0f, 800f, 800f)); val id = wait<Int?> { cb -> e.addText(s, cb) }!!; near(red, at(400f, 400f), 30, "testo"); near(-1, at(250f, 400f), why = "accanto")
            val i = wait<FloatInfo?> { cb -> e.transformStart(emptyList(), cb) }!!; val box = com.enricomika.prodraw.input.TransformBox.of(i.bounds, 800, 800).move(V(-130f, 0f)); e.transformUpdate(box.mesh(), 1); e.transformEnd(true, box.affine()); idle(); near(red, at(270f, 400f), 40, "testo spostato"); assertNotNull("resta testo", doc.layers.first { it.id == id }.text)
            e.setText(id, doc.layers.first { it.id == id }.text!!.copy(color = blue)); idle(); near(blue, at(270f, 400f), 40, "testo ritoccato"); near(-1, at(400f, 400f))
            // Clona: la sorgente è un punto dello schermo, come la penna.
            e.strokeBegin(Tool.CLONE, hard, 50f, 1f, 0, true, 0f, Pt(480f, 400f, 1f), V(270f, 400f)); e.strokeMove(listOf(Pt(485f, 400f, 1f, t = 9), Pt(490f, 400f, 1f, t = 18)), null); e.strokeEnd(); idle(); near(blue, at(485f, 400f), 40, "clonato"); e.undo(); idle(); near(-1, at(485f, 400f))
            if (e.liquifySupported) { assertTrue(wait { cb -> e.filterStart(Filter.LIQUIFY, cb) }); repeat(12) { k -> e.liquify(0, 300f + k * 6, 400f, 6f, 0f, 200f, 1f) }; idle(); e.filterEnd(true); idle(); near(blue, at(345f, 400f), 40, "spinto"); e.undo(); idle(); near(-1, at(345f, 400f), why = "annullato") }
            assertTrue(wait { cb -> e.filterStart(Filter.PERSPECTIVE, cb) }); val edge = 270f + i.bounds.w / 2f; val was = at(edge + 14f, 400f); near(-1, was); e.filterUpdate(floatArrayOf(1f, 0f, 400f, 400f), 0, null); idle(); e.filterEnd(true); idle(); val c = at(edge + 6f, 400f); assertTrue("sfocato: %08X".format(c), c != -1 && c != blue); near(-1, at(400f, 200f), 8, "lontano")
            e.selectAuto(270f, 400f, .3f, Masks.Op.ADD); idle(); assertNotNull(doc.selection); assertTrue("solo gli avvisi sul testo: $errors", errors.all { "Il testo" in it }); errors.clear()
        } finally { e.detachSurface() }; clean()
    }

    @Test fun lapseRemembersHowTheModelWasSeen() {
        try { val m = Solids.SPHERE.mesh(); val cam = Cam(0f, 0f); model(m, cam); val f = lapse(); stroke(330f, 400f, 470f, 400f, red, 60f); val side = Cam(.5f, .2f, 1.5f); e.setCam(side); stroke(330f, 400f, 470f, 400f, blue, 60f)
            shots(f).use { r -> assertEquals(2, r.count); assertArrayEquals(floatArrayOf(0f, 0f, 1f, 0f, 0f, 1f), r.view(0), 0f); assertArrayEquals(floatArrayOf(.5f, .2f, 1.5f, 0f, 0f, 1f), r.view(1), 0f)
                val a = wait<Bitmap?> { cb -> e.film(r.frame(0), 400, 300, cam, cb) }!!; assertEquals(400, a.width); val p = a.getPixel(200, 150); assertTrue("rosso: %08X".format(p), Color.red(p) > 120 && Color.blue(p) < 90)
                val b = wait<Bitmap?> { cb -> e.film(r.frame(1), 400, 300, side, cb) }!!; val q = b.getPixel(200, 150); assertTrue("blu: %08X".format(q), Color.blue(q) > 120 && Color.red(q) < 90); e.filmEnd() }
        } finally { e.record(null); e.detachSurface() }; clean()
    }

    /** La fotocamera qui non c'è: si controlla almeno che la GPU accetti i programmi della realtà aumentata. */
    @Test fun augmentedRealityShadersCompile() { val l = CountDownLatch(1); var bad: Throwable? = null
        Thread { runCatching { Egl().let { g -> for ((v, f) in listOf(Shaders.AR_BACK_VS to Shaders.AR_BACK_FS, Shaders.AR_VS to Shaders.AR_FS, Shaders.AR_VS to Shaders.AR_FLOOR_FS)) Program(v, f); g.release() } }.onFailure { bad = it }; l.countDown() }.start(); assertTrue(l.await(30, TimeUnit.SECONDS)); assertNull("$bad", bad) }
}
