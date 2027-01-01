package com.enricomika.prodraw

import android.graphics.Bitmap
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.enricomika.prodraw.brush.Brush
import com.enricomika.prodraw.brush.Defaults
import com.enricomika.prodraw.brush.P
import com.enricomika.prodraw.engine.*
import com.enricomika.prodraw.io.*
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Le funzioni della 0.21: il contagocce dei pennelli e le versioni del disegno. */
@RunWith(AndroidJUnit4::class)
class MomentsTest {
    private val ins = InstrumentationRegistry.getInstrumentation(); private val app = ins.targetContext.applicationContext as App; private val e get() = app.engine
    private lateinit var ed: Editor; private lateinit var was: Prefs
    private val doc get() = e.state.value.doc!!
    private val red = 0xFFFF0000.toInt(); private val blue = 0xFF0000FF.toInt(); private val green = 0xFF00FF00.toInt()
    private val hard = Brush("prova-a", "Duro", "Personali", custom = true, values = mapOf(P.STREAMLINE to 0f, P.SPACING to .1f, P.PRESS_SIZE to 0f)); private val wet = Brush("prova-b", "Bagnato", "Personali", custom = true, values = mapOf(P.STREAMLINE to 0f, P.SPACING to .1f, P.PRESS_SIZE to 0f, P.WET to 1f, P.DILUTION to 0f))
    private fun ui(f: () -> Unit) = ins.runOnMainSync(f)
    private fun <T> wait(f: ((T) -> Unit) -> Unit): T { var r: T? = null; val l = CountDownLatch(1); f { r = it; l.countDown() }; assertTrue("scaduto", l.await(60, TimeUnit.SECONDS)); @Suppress("UNCHECKED_CAST") return r as T }
    private fun idle() { wait<Unit> { c -> e.whenIdle { c(Unit) } }; ins.waitForIdleSync() }
    private fun image(): Bitmap = wait { cb -> e.render(true) { b, _ -> cb(b) } }
    private fun until(why: String, f: () -> Boolean) { val end = SystemClock.uptimeMillis() + 60000; while (!f()) { assertTrue(why, SystemClock.uptimeMillis() < end); SystemClock.sleep(50) }; idle() }
    private fun line(y: Float, b: Brush, size: Float, c: Int, x0: Float = 60f, x1: Float = 540f, tool: Tool = Tool.BRUSH, op: Float = 1f) { e.strokeBegin(tool, b, size, op, c, true, 0f, Pt(x0, y, 1f), ink = if (tool == Tool.BRUSH) Ink(c, size, op, b) else null); e.strokeMove((1..20).map { Pt(x0 + (x1 - x0) * it / 20, y, 1f) }, null); e.strokeEnd(); idle() }
    private fun found(x: Int, y: Int, only: Boolean = false, reach: Int = 2): Engine.Found? { var r: Engine.Found? = null; val l = CountDownLatch(1); e.inkAt(x.toFloat(), y.toFloat(), reach, only) { r = it; l.countDown() }; assertTrue(l.await(60, TimeUnit.SECONDS)); return r }
    private fun at(x: Int, y: Int) = found(x, y)?.ink

    @Before fun open() { ui { ed = Editor(app); was = ed.prefs; ed.prefs = Prefs(penSeen = true); ed.resized(600, 600, 0f, 0f); ed.create(600, 600, 300, -1); ed.saveBrush(hard); ed.saveBrush(wet) }; idle(); until("salvato") { File(app.filesDir, "artworks/${ed.openId}/meta.json").exists() } }
    @After fun shut() { val id = ed.openId; ui { ed.leaveMode(); ed.removeBrushes(listOf(hard, wet)); ed.shred(listOf(hard, wet)); ed.prefs = was; if (id != null) ed.close() }; until("si chiude") { ed.openId == null }; if (id != null) app.store.delete(id) }

    // ---- contagocce dei pennelli ----
    @Test fun everyStrokeRemembersItsBrush() { assertNull("la tela vuota", found(300, 300)); line(100f, hard, 30f, red); line(200f, hard, 50f, blue, op = .5f); line(300f, wet, 60f, green)
        assertEquals(Ink(red, 30f, 1f, hard), at(300, 100)); assertEquals(Ink(blue, 50f, .5f, hard), at(300, 210)); assertEquals(wet, at(300, 300)?.brush); assertNull(found(300, 400))
        line(100f, hard, 20f, green, x0 = 200f, x1 = 400f); assertEquals("conta l'ultimo", green, at(300, 100)?.color); assertEquals("fuori dal nuovo resta il primo", red, at(300, 112)?.color); assertEquals(red, at(100, 100)?.color)
        ui { e.undo() }; idle(); assertEquals("annullando torna il primo", red, at(300, 100)?.color); ui { e.redo() }; idle(); assertEquals(green, at(300, 100)?.color)
        line(200f, hard, 60f, red, tool = Tool.ERASER); assertNull("cancellato", found(300, 200)); e.selectAll(); e.fillLayer(blue); e.selectNone(); idle(); assertEquals("il colore pieno non è un tratto", null, at(300, 200)); assertNotNull(found(300, 200)); assertEquals("ma su un tratto ne cambia solo il colore", Ink(blue, 30f, 1f, hard), at(100, 100)) }

    @Test fun theBrushFollowsTheDrawing() { line(100f, hard, 30f, red); ui { e.flipCanvas(false) }; idle(); assertEquals(red, at(300, 500)?.color); assertNull(found(300, 100)); ui { e.rotateCanvas() }; idle(); assertEquals("girata", red, at(100, 300)?.color ?: at(500, 300)?.color); ui { e.undo(); e.undo() }; idle(); assertEquals(red, at(300, 100)?.color)
        ui { e.resizeCanvas(1200, 1200) }; idle(); assertEquals("ingrandita la tela, il tratto è il doppio", 60f, at(600, 200)!!.size, .5f); ui { e.undo() }; idle()
        ui { ed.startTransform() }; until("si stacca") { ed.box != null }; ui { ed.edit("p") { it.move(V(0f, 200f)) } }; idle(); ui { ed.leaveMode() }; idle(); assertEquals("spostato", red, at(300, 300)?.color); assertNull(found(300, 100))
        e.addLayer(); idle(); line(300f, hard, 10f, blue); assertEquals(blue, at(300, 300)?.color); assertEquals("sotto resta il primo", red, at(300, 312)?.color); assertNull("solo il livello attivo", found(300, 312, only = true, reach = 1))
        e.mergeDown(doc.activeId); idle(); assertEquals(1, doc.layers.size); assertEquals(blue, at(300, 300)?.color); assertEquals(red, at(300, 312)?.color)
        e.copy(false); e.clearLayer(); idle(); assertNull(doc.active.traces); assertNull(found(300, 300)); e.paste(); idle(); assertEquals("incollato", red, at(300, 312)?.color)
        e.changeSpace(Space.P3); idle(); val q = at(300, 312)!!.color; assertEquals("lo stesso rosso, scritto in P3", Gamut.convert(red, true), q) }

    @Test fun theBrushIsSavedWithTheDrawing() { line(100f, hard, 30f, red); line(300f, wet, 44f, blue, op = .7f); val id = ed.openId!!; wait<Unit> { c -> ui { ed.save { c(Unit) } } }; val o = app.store.load(id).doc; val l = o.layers.first { it.traces != null }
        assertEquals(Ink(red, 30f, 1f, hard), l.traces!!.at(600, 600, 300, 100)); assertEquals(Ink(blue, 44f, .7f, wet), l.traces!!.at(600, 600, 300, 300)); File(app.filesDir, "artworks/$id").listFiles()!!.first { it.name.startsWith("i") }.writeText("{"); assertNull("senza i pennelli il livello si apre lo stesso", app.store.load(id).doc.layers[0].traces); assertTrue(app.store.load(id).doc.layers[0].tiles.any { it != null }) }

    private fun take(x: Float, y: Float) { ui { ed.message = null; val s = ed.view.toScreen(V(x, y)); ed.pickAt(s, V(x, y)); ed.pickEnd() }; until("si prende") { ed.message != null } }
    @Test fun theDropperBringsTheBrushBack() { ui { ed.prefs = ed.prefs.copy(pickInk = true); ed.chooseBrush(hard); ed.brushWidth = 40f; ed.setCfg(Tool.BRUSH, ed.cfg.copy(opacity = .6f)); ed.chooseColor(red) }; val cfg = ed.cfg
        fun draw(y: Float) { ui { ed.strokeBegin(Pt(60f, y, 1f), true, false); e.strokeMove((1..20).map { Pt(60f + it * 24, y, 1f) }, null); e.strokeEnd() }; idle() }
        draw(100f); ui { ed.chooseBrush(Defaults.brush); ed.chooseColor(blue); ed.switchTool(Tool.ERASER) }; take(300f, 100f); assertEquals(Tool.BRUSH, ed.tool); assertEquals(hard.id, ed.brush.id); assertEquals(red, ed.color); assertEquals(cfg.opacity, ed.cfg.opacity, .001f); assertEquals(40f, ed.brushWidth, .5f); assertFalse(ed.picking)
        ui { ed.prefs = ed.prefs.copy(screenSize = true); ed.moveView(ed.view.copy(scale = ed.view.scale * 2)) }; take(300f, 100f); assertEquals("largo uguale anche con la vista ingrandita", 40f, ed.diameter(), .5f); ui { ed.prefs = ed.prefs.copy(screenSize = false) }
        ui { ed.removeBrush(hard) }; take(300f, 100f); assertEquals("torna dal cestino", hard.id, ed.brush.id); ui { ed.removeBrush(hard); ed.shred(listOf(hard)) }; take(300f, 100f); assertEquals("torna dal disegno", hard.id, ed.brush.id); assertTrue(ed.library.any { it.id == hard.id })
        ui { ed.saveBrush(hard.with(P.HARDNESS, .2f)) }; take(300f, 100f); assertTrue(ed.message!!, ed.message!!.contains("ritoccato"))
        take(300f, 400f); assertEquals("Qui non c'è nessun tratto", ed.message); ui { e.selectAll(); e.fillLayer(green); e.selectNone() }; idle(); take(300f, 400f); assertTrue(ed.message!!, ed.message!!.startsWith("Non so")) }

    @Test fun shapesMirrorsAndMasks() { ui { ed.updateGuide(Guide(GuideType.SYMMETRY, cx = 300f, cy = 300f, sym = SymType.VERTICAL, rotational = false)) }; idle(); line(100f, hard, 30f, red, x0 = 60f, x1 = 200f); assertEquals("anche allo specchio", red, at(450, 100)?.color); line(300f, wet, 40f, blue, x0 = 60f, x1 = 200f); assertEquals(blue, at(450, 300)?.color)
        e.addMask(doc.activeId); idle(); line(100f, hard, 30f, 0xFF000000.toInt(), x0 = 60f, x1 = 200f); assertNull("nascosto dalla maschera", found(150, 100)); e.edit { it.copy(editMask = false) }; idle(); assertEquals(red, doc.active.traces!!.at(600, 600, 150, 100)?.color) }

    // ---- versioni ----
    private val dir get() = File(app.filesDir, "artworks/${ed.openId}"); private fun files() = dir.listFiles()!!.map { it.name }.toSet()
    private fun keep(n: String) { val k = ed.versions.size; ui { ed.keepVersion(n) }; until("si salva $n") { ed.versions.size == k + 1 } }
    private fun save() = wait<Unit> { c -> ui { ed.save { c(Unit) } } }

    @Test fun versionsComeBack() { line(100f, hard, 30f, red); keep("prima del colore"); val before = files(); assertEquals("prima del colore", ed.versions[0].name); e.addLayer(); idle(); line(300f, hard, 60f, blue); save(); val shared = before.filter { it.startsWith("l") }; assertTrue("i file della versione restano", files().containsAll(shared)); val a = image()
        assertEquals(blue, a.getPixel(300, 300)); ui { ed.returnTo(ed.versions[0]) }; until("torna") { ed.busy == null && doc.layers.size == 1 }; val b = image(); assertEquals(red, b.getPixel(300, 100)); assertEquals(-1, b.getPixel(300, 300)); until("anche adesso è messo da parte") { ed.versions.size == 2 }; assertEquals("Prima di tornare a “prima del colore”", ed.versions[0].name)
        save(); assertTrue("i livelli uguali non si riscrivono", JSONFiles(dir).containsAll(shared.filter { it in JSONFiles(dir, ed.versions[1].id) })); assertEquals(red, at(300, 100)?.color)
        ui { e.undo() }; idle(); assertEquals("si può annullare", blue, image().getPixel(300, 300)); ui { ed.returnTo(ed.versions[1]) }; until("torna di nuovo") { ed.busy == null && doc.layers.size == 1 }; save(); SystemClock.sleep(300); assertEquals("uguale a una che c'è già, non se ne aggiunge un'altra", 2, ed.versions.size)
        for (v in ed.versions.toList()) { val n = ed.versions.size; ui { ed.dropVersion(v) }; until("si elimina") { ed.versions.size == n - 1 } }; line(400f, hard, 20f, green); save(); val o = app.store.load(ed.openId!!).doc; assertEquals(1, o.layers.size); assertEquals("senza versioni restano solo i file del disegno", JSONFiles(dir) + "meta.json", files().filter { it[0] in "lvi" || it == "meta.json" }.toSet()) }
    /** I file dei livelli di cui parla la descrizione. */
    private fun JSONFiles(d: File, v: String = "meta"): Set<String> = Regex("\"(?:file|mask|traces|inks)\":\"([^\"]+)\"").findAll(File(d, "$v.json").readText()).map { it.groupValues[1] }.toSet()

    @Test fun aVersionBecomesADrawing() { line(100f, hard, 30f, red); keep("bozza"); line(300f, hard, 60f, blue); val first = ed.openId!!; ui { ed.splitVersion(ed.versions[0]) }; until("si apre") { ed.openId != null && ed.openId != first && ed.busy == null && e.state.value.doc != null }; val second = ed.openId!!
        try { assertEquals("Senza titolo · bozza", ed.title); val b = image(); assertEquals(red, b.getPixel(300, 100)); assertEquals(-1, b.getPixel(300, 300)); ui { ed.close() }; until("si chiude") { ed.openId == null }; ui { ed.open(first) }; until("si riapre") { ed.openId == first && e.state.value.doc != null }; assertEquals(blue, image().getPixel(300, 300)); ui { ed.readVersions() }; until("la versione resta") { ed.versions.size == 1 }
            ui { ed.nameVersion(ed.versions[0], "inchiostro") }; until("si rinomina") { ed.versions[0].name == "inchiostro" } } finally { app.store.delete(second) } }

    @Test fun versionsOfAnotherSize() { line(100f, hard, 30f, red); keep("quadrato"); ui { e.cropCanvas(IRect(0, 0, 600, 300)) }; idle(); assertEquals(300, doc.h); ui { ed.startCompare(ed.versions[0]) }; until("confronto") { ed.mode == Mode.COMPARE }; ui { ed.splitAt(.25f) }; idle(); assertEquals(300, doc.h); ui { assertTrue(ed.back(false)) }; idle(); assertEquals(Mode.DRAW, ed.mode); assertEquals(Panel.VERSIONS, ed.panel)
        ui { ed.returnTo(ed.versions[0]) }; until("torna") { ed.busy == null && doc.h == 600 }; assertEquals(red, image().getPixel(300, 100)); ui { e.undo() }; idle(); assertEquals(300, doc.h) }

    @Test fun brokenVersionsDoNoHarm() { line(100f, hard, 30f, red); keep("una"); val v = ed.versions[0]; val f = File(dir, "${v.id}.json"); val t = f.readText(); f.writeText("{rotto"); line(300f, hard, 60f, blue); save(); assertTrue("non sapendo cosa le serve non si butta niente", files().containsAll(Regex("\"file\":\"([^\"]+)\"").findAll(t).map { it.groupValues[1] }.toSet())); assertEquals(0, app.store.versions(ed.openId!!).size)
        f.writeText(t); ui { ed.returnTo(v) }; until("torna") { ed.busy == null && image().getPixel(300, 300) == -1 }; assertEquals(red, image().getPixel(300, 100)) }
}
