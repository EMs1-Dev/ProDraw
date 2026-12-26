package com.enricomika.prodraw

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.media.MediaExtractor
import android.media.MediaFormat
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.enricomika.prodraw.brush.Brush
import com.enricomika.prodraw.brush.P
import com.enricomika.prodraw.engine.*
import com.enricomika.prodraw.input.TMode
import com.enricomika.prodraw.input.TouchController
import com.enricomika.prodraw.input.View2D
import com.enricomika.prodraw.io.*
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.zip.ZipFile
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.abs

/** Le funzioni della 0.4: curva di pressione, menu rapidi, più disegni insieme, sfumature, assistente per livello, Fluidifica, texture separate, HEVC. */
@RunWith(AndroidJUnit4::class)
class ToolsTest {
    private val ins = InstrumentationRegistry.getInstrumentation()
    private val app = ins.targetContext.applicationContext as App
    private val e get() = app.engine
    private lateinit var ed: Editor
    private lateinit var tc: TouchController
    private lateinit var was: Prefs
    private var t0 = 0L
    private val hard = Brush("t", "t", "t", values = mapOf(P.STREAMLINE to 0f, P.SPACING to .1f, P.PRESS_SIZE to 0f))
    private val red = 0xFFFF0000.toInt(); private val blue = 0xFF0000FF.toInt(); private val green = 0xFF00FF00.toInt()
    private val doc get() = e.state.value.doc!!
    private val dir get() = File(app.cacheDir, "prova").apply { mkdirs() }

    private fun ui(f: () -> Unit) = ins.runOnMainSync(f)
    private fun <T> wait(f: ((T) -> Unit) -> Unit): T { var r: T? = null; val l = CountDownLatch(1); f { r = it; l.countDown() }; assertTrue("scaduto", l.await(60, TimeUnit.SECONDS)); @Suppress("UNCHECKED_CAST") return r as T }
    private fun idle() { wait<Unit> { c -> e.whenIdle { c(Unit) } }; ins.waitForIdleSync() }
    private fun until(why: String, ms: Long = 60000, f: () -> Boolean) { val end = SystemClock.uptimeMillis() + ms; var ok = false; while (!ok && SystemClock.uptimeMillis() < end) { ui { ok = f() }; if (!ok) SystemClock.sleep(40) }; assertTrue("$why: ${ed.message} ${ed.busy}", ok); idle() }
    private fun image(): Bitmap = wait { cb -> e.render(true) { b, _ -> cb(b) } }
    private fun stroke(x0: Float, y0: Float, x1: Float, y1: Float, color: Int, d: Float = 40f) { e.strokeBegin(Tool.BRUSH, hard, d, 1f, color, true, 0f, Pt(x0, y0, 1f)); e.strokeMove((1..20).map { i -> Pt(x0 + (x1 - x0) * i / 20, y0 + (y1 - y0) * i / 20, 1f) }, null); e.strokeEnd(); idle() }
    private fun near(want: Int, got: Int, tol: Int = 3, why: String = "") = assertTrue("$why atteso %08X, trovato %08X".format(want, got), listOf(0, 8, 16, 24).all { abs((want ushr it and 255) - (got ushr it and 255)) <= tol })
    private fun send(action: Int, t: Long, x: Float, y: Float, p: Float = .6f) { val pp = arrayOf(MotionEvent.PointerProperties().apply { id = 9; toolType = MotionEvent.TOOL_TYPE_STYLUS }); val pc = arrayOf(MotionEvent.PointerCoords().apply { this.x = x; this.y = y; pressure = p; touchMajor = 5f; size = .1f })
        val m = MotionEvent.obtain(t0, t0 + t, action, 1, pp, pc, 0, 0, 1f, 1f, 0, 0, 0x1002, 0); ui { tc.onTouch(m) }; m.recycle() }
    private val D = MotionEvent.ACTION_DOWN; private val M = MotionEvent.ACTION_MOVE; private val U = MotionEvent.ACTION_UP

    @Before fun open() { ui { ed = Editor(app); was = ed.prefs; ed.prefs = Prefs(penSeen = true); tc = TouchController(View(ins.targetContext), ed); ed.resized(1000, 1000, 0f, 0f); ed.create(1000, 1000, 300, -1); ed.moveView(View2D()) }; idle(); t0 = SystemClock.uptimeMillis() }
    @After fun close() { ui { ed.prefs = was }; val id = ed.openId ?: return; val l = CountDownLatch(1); ui { ed.save { l.countDown() } }; l.await(20, TimeUnit.SECONDS); ui { ed.close() }; until("chiuso") { ed.openId == null }; app.store.delete(id) }

    @Test fun pressureFollowsTheCurve() {
        fun width(pr: Float, y: Float): Int { val t = SystemClock.uptimeMillis() - t0; send(D, t, 200f, y, pr); for (i in 1..30) send(M, t + i * 8, 200f + i * 15, y, pr); send(U, t + 250, 650f, y, pr); idle(); val b = image(); return (0 until 200).count { b.getPixel(430, (y - 100 + it).toInt()) != -1 } }
        ui { ed.setCfg(Tool.BRUSH, ToolCfg("china", .9f, 1f)) }; val plain = width(.3f, 150f); ui { ed.prefs = ed.prefs.copy(curve = listOf(0f to 0f, .3f to 1f, 1f to 1f)) }; val strong = width(.3f, 400f); val full = width(1f, 650f); ui { ed.prefs = ed.prefs.copy(curve = listOf(0f to .05f, 1f to .05f)) }; val weak = width(1f, 880f)
        assertTrue("normale $plain, curva alta $strong, piena $full, curva bassa $weak", plain > 0 && strong > plain * 1.4f && abs(strong - full) <= 3 && weak < plain)
        val c = listOf(0f to .1f, .4f to .35f, 1f to .9f); ui { ed.prefs = ed.prefs.copy(curve = c) }; assertEquals("la curva resta", c, Settings(app).prefs.curve); ui { ed.prefs = ed.prefs.copy(curve = null) }; assertNull(Settings(app).prefs.curve)
    }

    @Test fun quickMenusComeAndGo() { val s = Settings(app); val keep = s.quicks; val at = s.quickNow
        try { s.quicks = listOf(Quick("Uno")); s.quickNow = 0; var x: Editor? = null; ui { x = Editor(app) }; val q = x!!
            ui { q.addQuick() }; assertEquals(2, q.quicks.size); assertEquals(1, q.quickNow); assertEquals("il nuovo parte dal vecchio", Act.quickDefaults, q.quick); ui { q.assignQuick(0, Act.FIT); q.renameQuick("Schizzi") }
            assertEquals(Act.FIT, Settings(app).quicks[1].acts[0]); assertEquals("Schizzi", Settings(app).quicks[1].name); assertEquals("l'altro non cambia", Act.quickDefaults, Settings(app).quicks[0].acts); assertEquals(1, Settings(app).quickNow)
            ui { q.run(Act.NEXT_QUICK, V(5f, 5f)) }; assertEquals(0, q.quickNow); assertEquals(V(5f, 5f), q.quickAt); ui { q.chooseQuick(-1) }; assertEquals("in tondo", 1, q.quickNow); ui { q.dropQuick() }; assertEquals(0, q.quickNow); assertEquals(1, q.quicks.size); ui { q.dropQuick() }; assertEquals("l'ultimo resta", 1, q.quicks.size)
        } finally { s.quicks = keep; s.quickNow = at } }

    @Test fun oldQuickMenuIsKept() { val sp = app.getSharedPreferences("prodraw", 0); val a = sp.getString("quicks", null); val b = sp.getString("quick", null)
        try { sp.edit().remove("quicks").putString("quick", "FIT|UNDO|REDO|COPY|PASTE|CUT").commit(); val q = Settings(app).quicks; assertEquals(1, q.size); assertEquals(listOf(Act.FIT, Act.UNDO, Act.REDO, Act.COPY, Act.PASTE, Act.CUT), q[0].acts) } finally { sp.edit().putString("quicks", a).putString("quick", b).commit() } }

    @Test fun gradientOfOnesOwn() {
        e.fillLayer(0xFF808080.toInt()); idle(); ui { ed.startFilter(Filter.GRADIENT) }; until("filtro") { ed.filter == Filter.GRADIENT }; ui { ed.chooseGradient(listOf(0f to red, .5f to green, .51f to blue, 1f to blue)) }; idle()
        ui { ed.endFilter(true) }; idle(); val p = image().getPixel(500, 500); assertTrue("%08X".format(p), Color.blue(p) + Color.green(p) > 240 && Color.red(p) < 10); val mine = ed.myGradients
        try { ui { ed.keepGradient() }; val g = Settings(app).gradients.last(); assertEquals(ed.gradient, g.stops); ui { ed.dropGradient(g) }; assertEquals(mine, Settings(app).gradients) } finally { Settings(app).gradients = mine } }

    @Test fun assistIsPerLayer() {
        ui { ed.updateGuide(Guide(GuideType.SYMMETRY, cx = 500f, cy = 500f)) }; stroke(100f, 200f, 200f, 200f, red); near(red, image().getPixel(850, 200), 3, "specchiato"); val first = doc.active
        ui { ed.assist(first, false) }; idle(); assertFalse(doc.active.assist); stroke(100f, 400f, 200f, 400f, blue); val b = image(); near(blue, b.getPixel(150, 400)); near(-1, b.getPixel(850, 400), 3, "non specchiato")
        e.addLayer(); idle(); assertFalse("il livello nuovo fa come quello sotto", doc.active.assist); ui { ed.assist(doc.active, true) }; idle(); stroke(100f, 600f, 200f, 600f, green); near(green, image().getPixel(850, 600), 3, "sull'altro livello sì")
        // La griglia aggancia solo sul livello assistito.
        ui { ed.updateGuide(Guide(GuideType.GRID, cx = 500f, cy = 500f)) }; assertNotNull(ed.snapper(6f)); e.touch { it.copy(activeId = first.id) }; idle(); assertNull(ed.snapper(6f))
        // Spento per tutti, si riaccende su un livello soltanto.
        ui { ed.assistAll(false) }; ui { ed.assist(doc.active, true) }; idle(); assertTrue(ed.guide.assist); assertEquals(listOf(first.id), doc.layers.filter { it.assist }.map { it.id })
        val l = CountDownLatch(1); ui { ed.save { l.countDown() } }; l.await(20, TimeUnit.SECONDS); assertEquals("resta nel file", doc.layers.map { it.assist }, app.store.load(ed.openId!!).doc.layers.map { it.assist }) }

    @Test fun liquifyWildAndCoasting() { if (!e.liquifySupported) return
        for (y in 100..900 step 100) stroke(100f, y.toFloat(), 900f, y.toFloat(), if (y % 200 == 0) red else blue, 30f)
        fun run(wild: Float): IntArray { assertTrue(wait { cb -> e.filterStart(Filter.LIQUIFY, cb) }); repeat(20) { k -> e.liquify(0, 400f + k * 10, 500f, 10f, 0f, 400f, 1f, wild) }; e.filterEnd(true); idle(); val b = image(); e.undo(); idle(); return IntArray(1000 * 1000).also { b.getPixels(it, 0, 1000, 0, 0, 1000, 1000) } }
        fun diff(a: IntArray, b: IntArray) = a.indices.count { a[it] != b[it] }
        val calm = run(0f); assertEquals("ripetibile", 0, diff(calm, run(0f))); val little = diff(calm, run(.15f)); val much = diff(calm, run(1f)); assertTrue("poca $little, tanta $much", little > 500 && much > little)
        // Con l'inerzia il disegno continua a muoversi dopo aver alzato la penna, poi si ferma.
        fun drag(inertia: Float): Pair<Bitmap, Bitmap> { ui { ed.startFilter(Filter.LIQUIFY) }; until("fluidifica") { ed.filter == Filter.LIQUIFY }; ui { ed.knob(0, 400f); ed.knob(1, 1f); ed.knob(3, inertia) }; t0 = SystemClock.uptimeMillis(); send(D, 0, 300f, 500f); for (i in 1..12) { SystemClock.sleep(12); send(M, i * 12L, 300f + i * 15, 500f) }; send(U, 150, 480f, 500f); idle(); val a = live(); SystemClock.sleep(1500); idle(); val b = live(); ui { ed.endFilter(false) }; idle(); return a to b }
        val (a, b) = drag(0f); assertTrue("senza inerzia sta ferma", a.sameAs(b)); val (_, d) = drag(1f); assertFalse("con l'inerzia va oltre", b.sameAs(d)); near(-1, image().getPixel(500, 550), 3, "annullato") }
    /** Ciò che si vede mentre la regolazione è aperta. */
    private fun live(): Bitmap = image()

    @Test fun denserMesh() {
        stroke(100f, 500f, 900f, 500f, red, 60f); ui { ed.startTransform(emptyList()) }; until("trasforma") { ed.mode == Mode.TRANSFORM }; ui { ed.chooseTMode(TMode.WARP); ed.edit { it.startWarp(8) } }; assertEquals(8, ed.box!!.side); val b = ed.box!!
        ui { ed.edit { it.dragWarp(3 * 8 + 3, b.warp!![27] + V(0f, 200f)) } }; ui { ed.endTransform(true) }; idle(); val i = image(); near(red, i.getPixel(150, 500), 3, "lontano dal punto non cambia"); near(red, i.getPixel(850, 500), 3, "lontano dal punto non cambia"); val x = b.warp!![27].x.toInt(); assertTrue("il punto è sceso", (560 until 760).any { Color.green(i.getPixel(x, it)) < 80 }) }

    @Test fun paletteFromTheCamera() { val before = ed.palettes; val layers = doc.layers.size
        try { var shot: File? = null; ui { ed.openCamera = { shot = ed.photoFile() }; ed.takePhoto(true) }; val b = Bitmap.createBitmap(300, 200, Bitmap.Config.ARGB_8888).apply { eraseColor(red) }; for (x in 150 until 300) for (y in 0 until 200) b.setPixel(x, y, blue); shot!!.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 95, it) }
            ui { ed.photoTaken(true) }; until("tavolozza") { ed.palettes.size == before.size + 1 }; val c = ed.palettes[0].colors; assertTrue("$c", c.any { Color.red(it) > 230 && Color.blue(it) < 40 } && c.any { Color.blue(it) > 230 && Color.red(it) < 40 }); assertFalse(shot!!.exists()); assertEquals("nessun livello", layers, doc.layers.size)
            // Annullando non succede niente, e uno scatto normale resta un livello.
            ui { ed.takePhoto(true); shot!!.createNewFile(); ed.photoTaken(false) }; idle(); assertEquals(before.size + 1, ed.palettes.size); ui { ed.takePhoto(false) }; shot!!.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 95, it) }; ui { ed.photoTaken(true) }; until("foto") { ed.mode == Mode.TRANSFORM }; ui { ed.endTransform(false) }; idle()
        } finally { ui { ed.updatePalettes(before) } } }

    @Test fun manyDrawingsAtOnce() { val made = ArrayList<String>(); val old = ed.openId!!; val l = CountDownLatch(1); ui { ed.close { l.countDown() } }; assertTrue(l.await(30, TimeUnit.SECONDS)); app.store.delete(old)
        try { fun solid(c: Int, w: Int = 200, h: Int = 100, deep: Int = 8) = Doc.blank(w, h, 72, c, Space.SRGB, deep)
            fun put(n: String, d: Doc, m: Mesh? = null) { val id = app.store.newId(); made += id; app.store.save(id, n, d, Guide(), null, Stats(author = "Ada")); if (m != null) Models.save(m, app.store.model(id)); Thread.sleep(5) }
            put("Foglio", solid(red)); put("Foglio", solid(green, 100, 300)); put("Pagine", solid(blue).let { d -> d.copy(layers = d.layers + Layer(2, "due", d.layers[0].tiles), anim = Anim(on = true, pages = true)) }); if (e.deepSupported) put("Fine", solid(red, deep = 16)); put("Sfera", Doc.blank(256, 256, bg = green), Solids.SPHERE.mesh())
            until("elenco") { ed.busy == null }; val all = app.store.list().filter { it.id in made }.sortedBy { made.indexOf(it.id) }; assertEquals(made.size, all.size)
            fun go(f: Format, joined: Boolean = false, list: List<Artwork> = all): List<Pair<File, Format>> { var got: List<Pair<File, Format>>? = null; ui { ed.exportMany(list, f, joined, null) { got = it } }; until(f.label) { got != null }; assertNull(ed.busy); return got!! }
            val png = go(Format.PNG); assertEquals(made.size, png.size); assertEquals(listOf("Foglio.png", "Foglio 2.png"), png.take(2).map { it.first.name }); assertEquals("Sfera.glb", png.last().first.name); BitmapFactory.decodeFile(png[1].first.path).let { assertEquals(100 to 300, it.width to it.height); near(green, it.getPixel(50, 50)) }; assertTrue(png[0].first.readBytes().toString(Charsets.ISO_8859_1).contains("Ada"))
            val m = Models.read("Sfera.glb", png.last().first.readBytes(), 1024); assertTrue(m.mesh.triangles > 100)
            for (f in listOf(Format.JPEG, Format.PSD, Format.ORA, Format.TIFF)) assertTrue(f.label, go(f, list = all.dropLast(1)).all { it.first.extension == f.ext && it.first.length() > 200 })
            fun pages(f: File) = Booklet(android.os.ParcelFileDescriptor.open(f, android.os.ParcelFileDescriptor.MODE_READ_ONLY)).use { b -> List(b.count) { b.page(it, 200, 200).getPixel(100, 100) } }
            val book = go(Format.PDF, true).single().first; val p = pages(book); assertEquals("ogni pagina del quaderno conta", made.size + 1, p.size); near(red, p[0], 6); near(green, p[1], 6); near(blue, p[2], 6); near(blue, p[3], 6); assertEquals(2, pages(go(Format.PDF, list = listOf(all[2])).single().first).size)
            // Salvando, ogni file passa di mano appena pronto; uno rotto non ferma gli altri.
            File(app.filesDir, "artworks/${made[1]}/meta.json").writeText("{"); val kept = ArrayList<String>(); ui { ed.exportMany(all.take(3), Format.PNG, false, { f, _ -> assertTrue(f.length() > 0); kept += f.name; "Prova" }) { fail() } }; until("salvati") { ed.busy == null && ed.message?.startsWith("Salvati 2 file in Prova") == true }; assertEquals(listOf("Foglio.png", "Pagine.png"), kept); assertTrue(ed.message!!, "“Foglio”" in ed.message!!)
        } finally { made.forEach(app.store::delete) } }

    @Test fun texturesOneByOne() {
        fun png(c: Int) = ByteArrayOutputStream().also { Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888).apply { eraseColor(c) }.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        val s = Solids.SPHERE.mesh(); val n = s.idx.size / 6 * 3; val m = Mesh(s.data, s.idx, listOf(Piece("Ala", 0, n, relief = png(0xFF8080FF.toInt())), Piece("Ala", n, s.idx.size))); val map = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFFC04000.toInt()) }
        val f = File(dir, "texture.zip"); f.outputStream().use { Models.writeTextures(m, listOf(Models.Sheet(png(red), Finish(map = map)), Models.Sheet(png(green), Finish(1f, .2f))), "Nave", it) }
        ZipFile(f).use { z -> assertEquals(setOf("Ala - colore.png", "Ala - metallo.png", "Ala - ruvidità.png", "Ala - rilievo.png", "Ala 2 - colore.png", "Ala 2 - metallo.png", "Ala 2 - ruvidità.png"), z.entries().toList().map { it.name }.toSet()); fun at(k: String) = BitmapFactory.decodeStream(z.getInputStream(z.getEntry(k))).getPixel(5, 5)
            near(red, at("Ala - colore.png")); near(0xFFC0C0C0.toInt(), at("Ala - metallo.png")); near(0xFF404040.toInt(), at("Ala - ruvidità.png")); near(-1, at("Ala 2 - metallo.png")); near(0xFF333333.toInt(), at("Ala 2 - ruvidità.png")) } }

    @Test fun lighterVideo() {
        fun film(hevc: Boolean, w: Int = 640, h: Int = 480, marks: Int = 1): Pair<File, Boolean> { val f = File(dir, "v$hevc$w.mp4"); val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); val c = android.graphics.Canvas(b); val p = android.graphics.Paint(); val r = java.util.Random(3); c.drawColor(-1); var ok = false
            Mp4(f, 30, light = hevc).use { m -> repeat(45) { repeat(marks) { p.color = r.nextInt() or (255 shl 24); c.drawCircle(r.nextInt(w) + 0f, r.nextInt(h) + 0f, if (marks > 1) 2f + r.nextInt(9) else 20f + r.nextInt(60), p) }; m.add(b) }; m.finish(); ok = m.light }; return f to ok }
        fun kind(f: File) = MediaExtractor().run { setDataSource(f.path); val s = getTrackFormat(0).getString(MediaFormat.KEY_MIME); release(); s }
        val (a, x) = film(false); assertFalse(x); assertEquals(MediaFormat.MIMETYPE_VIDEO_AVC, kind(a)); val (b, y) = film(true); assertEquals(if (y) MediaFormat.MIMETYPE_VIDEO_HEVC else MediaFormat.MIMETYPE_VIDEO_AVC, kind(b)); android.util.Log.i("ProDraw", "HEVC ${Mp4.hasLight} $y: ${b.length()} contro ${a.length()}")
        if (y) assertTrue("${b.length()} contro ${a.length()}", b.length() < a.length()); Film(app, android.net.Uri.fromFile(b)).use { assertEquals(640 to 480, it.w to it.h); assertTrue("${it.ms}", it.ms in 1300..1700) }
        // Il codificatore software degli emulatori si ferma a 512 punti: con un video piccolo HEVC deve servire davvero.
        if (Mp4.hasLight) { val (d, z) = film(true, 480, 320, 400); val (e, _) = film(false, 480, 320, 400); assertTrue(z); assertEquals(MediaFormat.MIMETYPE_VIDEO_HEVC, kind(d)); android.util.Log.i("ProDraw", "HEVC piccolo: ${d.length()} contro ${e.length()}"); assertTrue("${d.length()} contro ${e.length()}", d.length() < e.length())
            Film(app, android.net.Uri.fromFile(d)).use { assertEquals(480 to 320, it.w to it.h) } } }
}
