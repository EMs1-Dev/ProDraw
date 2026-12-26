package com.enricomika.prodraw

import android.graphics.Bitmap
import android.graphics.Color
import android.util.Base64
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.enricomika.prodraw.brush.Brush
import com.enricomika.prodraw.brush.P
import com.enricomika.prodraw.engine.*
import com.enricomika.prodraw.io.*
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/** Modelli in più parti, animazioni lette dai file, luci e ambienti. */
@RunWith(AndroidJUnit4::class)
class ModelTest {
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
    private fun stroke(x0: Float, y0: Float, x1: Float, y1: Float, color: Int, d: Float = 40f) { e.strokeBegin(Tool.BRUSH, hard, d, 1f, color, true, 0f, Pt(x0, y0, 1f)); e.strokeMove((1..20).map { i -> Pt(x0 + (x1 - x0) * i / 20, y0 + (y1 - y0) * i / 20, 1f, t = i * 8L) }, null); e.strokeEnd(); idle() }
    private fun near(want: Int, got: Int, tol: Int = 3, why: String = "") { val ok = listOf(0, 8, 16, 24).all { abs((want ushr it and 255) - (got ushr it and 255)) <= tol }; assertTrue("$why atteso %08X, trovato %08X %s".format(want, got, errors), ok) }
    private fun png(c: Int) = ByteArrayOutputStream().also { Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888).apply { eraseColor(c) }.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
    private fun view(c: Cam, w: Int = 400) = wait<Bitmap?> { cb -> e.picture(w, w, c, cb) }!!
    private fun light(p: Int) = Color.red(p) + Color.green(p) + Color.blue(p)

    /** Due mezze sfere accostate, ognuna con la sua texture. */
    private fun halves(): Mesh { val m = Solids.SPHERE.mesh(); val a = ArrayList<Int>(); val b = ArrayList<Int>(); for (t in m.idx.indices step 3) (if ((0..2).sumOf { m.data[m.idx[t + it] * 8].toDouble() } < 0) a else b) += listOf(m.idx[t], m.idx[t + 1], m.idx[t + 2]); return Mesh(m.data, (a + b).toIntArray(), listOf(Piece("Sinistra", 0, a.size), Piece("Destra", a.size, a.size + b.size))) }
    private fun sheet(k: Int, c: Int) = Doc.blank(512, 512, bg = c).let { d -> d.copy(layers = d.layers.map { it.copy(id = k * 1000 + 1) }, activeId = k * 1000 + 1) }
    private fun open(m: Mesh, d: Doc, cam: Cam) { val t = android.graphics.SurfaceTexture(false).apply { setDefaultBufferSize(800, 800) }; e.onError = { errors += it }; e.open(d); e.attachSurface(android.view.Surface(t), 800, 800); e.setModel(m); e.setCam(cam); idle() }

    @Test fun everyPartHasItsOwnTexture() {
        try { val m = halves(); val cam = Cam(0f, 0f, light = 0); open(m, sheet(0, red).copy(rest = listOf(null, sheet(1, green))), cam)
            assertEquals(0, m.part(0)); assertEquals(1, m.part(m.pieces[1].from)); assertEquals(0, cam.strike(m, 250f, 400f, 800, 800)!!.first); assertEquals(1, cam.strike(m, 550f, 400f, 800, 800)!!.first)
            val a = view(cam); near(red, a.getPixel(125, 200)); near(green, a.getPixel(275, 200))
            // Un tratto che attraversa il confine resta sulla parte che si dipinge.
            stroke(200f, 400f, 600f, 400f, blue); val b = view(cam); near(blue, b.getPixel(125, 200), 30); near(green, b.getPixel(275, 200))
            e.touch { it.turned(1) }; idle(); assertEquals(1, doc.part); assertNull(doc.rest[1]); assertEquals(red, doc.rest[0]!!.background); stroke(200f, 400f, 600f, 400f, red); val c = view(cam); near(blue, c.getPixel(125, 200), 30, "l'altra parte resta com'era"); near(red, c.getPixel(275, 200), 30)
            near(blue, wait { cb -> e.pick(250f, 400f, false, cb) }, 30, "il contagocce legge anche le altre parti")
            // Annullando si torna indietro anche nelle altre parti.
            e.undo(); idle(); near(green, view(cam).getPixel(275, 200)); e.undo(); idle(); val u = view(cam); near(red, u.getPixel(125, 200)); near(green, u.getPixel(275, 200)); assertEquals(0, doc.part); e.redo(); e.redo(); idle(); val v = view(cam); near(blue, v.getPixel(125, 200), 30); near(red, v.getPixel(275, 200), 30)
            // Nascosta: non si vede e lascia passare.
            e.edit { it.updatePart(0) { p -> p.copy(veiled = true) } }; idle(); assertEquals(setOf(0), doc.veils); assertNotEquals(blue, view(cam).getPixel(125, 200))
            val got = HashMap<Int, Bitmap>(); val l = CountDownLatch(2); e.renderSheets { k, x, _ -> got[k] = x; l.countDown() }; assertTrue(l.await(20, TimeUnit.SECONDS)); assertTrue((0 until 512 step 8).any { x -> (0 until 512 step 8).any { y -> Color.blue(got[0]!!.getPixel(x, y)) > 200 } }); assertTrue((0 until 512 step 8).any { x -> (0 until 512 step 8).any { y -> got[1]!!.getPixel(x, y) == green } })
            val id = app.store.newId(); app.store.save(id, "a", doc, Guide(), null); val o = app.store.load(id).doc; assertEquals(1, o.part); assertEquals(2, o.sheets.size); assertTrue(o.rest[0]!!.veiled); assertEquals(red, o.rest[0]!!.background)
            app.store.save(id, "a", o.copy(scene = Scene(Ambient.NEON, lights = listOf(Light(1f, .5f, red, 2f)), move = Move.SWING)), Guide(), null); val s = app.store.load(id).doc; assertEquals(Ambient.NEON, s.scene.ambient); assertEquals(Light(1f, .5f, red, 2f), s.scene.lights[0]); assertEquals(Move.SWING, s.scene.move); assertTrue(s.rest[0]!!.layers[0].tiles.any { it != null }); app.store.delete(id)
        } finally { e.detachSurface() }; idle(); assertTrue("$errors", errors.isEmpty())
    }

    @Test fun lightsAndPlacesChangeTheModel() {
        try { val m = Solids.SPHERE.mesh(); val cam = Cam(0f, 0f); open(m, sheet(0, 0xFFC0C0C0.toInt()), cam); fun set(s: Scene) { e.edit { it.copy(scene = s) }; idle() }
            set(Scene(strength = .1f, lights = listOf(Light(-1.4f, 0f, power = 1.5f)))); val l = view(cam); assertTrue("da sinistra", light(l.getPixel(90, 200)) > light(l.getPixel(310, 200)) + 150)
            set(Scene(strength = .1f, lights = listOf(Light(1.4f, 0f, red, 1.5f)))); val r = view(cam); val p = r.getPixel(310, 200); assertTrue("da destra e rossa: %08X".format(p), Color.red(p) > Color.green(p) + 80 && light(p) > light(r.getPixel(90, 200)) + 60)
            // Con le luci che seguono il modello, girandolo la parte illuminata gira con lui.
            set(Scene(strength = .1f, follow = true, lights = listOf(Light(0f, 0f, power = 1.5f)))); val t = cam.copy(yaw = (PI / 2).toFloat() * .9f); val f = view(t); assertTrue("segue", abs(light(f.getPixel(90, 200)) - light(f.getPixel(310, 200))) > 150); set(doc.scene.copy(follow = false)); val g = view(t); assertTrue("ferma", abs(light(g.getPixel(90, 200)) - light(g.getPixel(310, 200))) < 60)
            val looks = Ambient.entries.map { set(Scene(it, lights = emptyList())); view(cam).let { b -> b.getPixel(200, 90) to b.getPixel(200, 310) } }; assertEquals("ogni ambiente è diverso", Ambient.entries.size, looks.toSet().size)
            assertEquals(0, Color.alpha(view(cam).getPixel(3, 3))); set(Scene(Ambient.SKY, backdrop = true)); val pose = wait<Bitmap?> { cb -> e.reel(m, 200, 200, cam, true, cb) }!!; e.reelEnd(null); assertEquals(255, Color.alpha(pose.getPixel(3, 3))); assertTrue(Color.blue(pose.getPixel(3, 3)) > 60)
            for (x in listOf(Light(0f, 0f), Light(1f, .5f), Light(-2.5f, -.4f))) { val d = x.dir(); val b = x.toDisc(x.onDisc()).dir(); for (k in 0..2) assertEquals(d[k], b[k], .01f) }
        } finally { e.detachSurface() }; idle(); assertTrue("$errors", errors.isEmpty())
    }

    // ---- animazioni ----

    private fun corner(m: Mesh, i: Int) = FloatArray(3) { m.data[m.idx[i] * 8 + it] }
    private fun same(a: Mesh, b: Mesh, why: String, tol: Float = .004f) { assertEquals(a.idx.size, b.idx.size); for (i in a.idx.indices) { val p = corner(a, i); val q = corner(b, i); for (k in 0..2) assertEquals("$why, vertice $i", p[k], q[k], tol) } }

    /** Un vaso che si piega su due ossa e si gonfia: scritto in GLB, riletto e salvato, si muove allo stesso modo. */
    @Test fun animatedModelsSurviveTheTrip() {
        val m = Solids.VASE.mesh(); val n = m.count; val share = FloatArray(n * 4); for (v in 0 until n) { val w = ((m.data[v * 8 + 1] + 1) / 2).coerceIn(0f, 1f); share[v * 4] = 1 - w; share[v * 4 + 1] = w }
        fun turn(a: Float, y: Float) = floatArrayOf(cos(a), -sin(a), 0f, sin(a) * y, sin(a), cos(a), 0f, y - cos(a) * y, 0f, 0f, 1f, 0f)
        val still = turn(0f, 0f); val f = 31
        val take = Take("Piega", 30f, f, FloatArray(f * 24) { i -> val k = i / 24; if (i % 24 < 12) still[i % 24] else turn(k * .03f, .2f)[i % 12] }, FloatArray(f) { it / 30f })
        val fat = Morph(IntArray(n) { it }, FloatArray(n * 6) { i -> if (i % 6 in listOf(0, 2)) m.data[i / 6 * 8 + i % 6] * .3f else 0f })
        val a = Mesh(m.data, m.idx, listOf(Piece("Vaso", 0, m.idx.size)), Rig(2, ShortArray(n * 4) { (it % 4 % 2).toShort() }, share, still + still, listOf(take), listOf(fat)))
        same(a, a.posed(0, 0f), "all'inizio"); val o = ByteArrayOutputStream(); Models.writeGlb(a, listOf(Models.Sheet(png(green))), "Vaso", o); val b = Models.read("a.glb", o.toByteArray(), 64).mesh; assertEquals("Piega", b.rig!!.takes[0].name); assertEquals(1f, b.rig!!.takes[0].seconds, .01f)
        val file = File(dir, "r.bin"); Models.save(b, file); val c = Models.load(file); for (t in listOf(0f, .35f, 1f)) { same(a.posed(0, t), b.posed(0, t), "riletto a $t"); same(a.posed(0, t), c.posed(0, t), "salvato a $t") }
        val p = a.posed(0, 1f); assertTrue("si muove davvero", a.idx.indices.any { i -> abs(corner(p, i)[0] - corner(a, i)[0]) > .2f })
    }

    private fun bytes(vararg f: Float) = ByteBuffer.allocate(f.size * 4).order(ByteOrder.LITTLE_ENDIAN).apply { f.forEach { putFloat(it) } }.array()

    @Test fun gltfNodesMove() {
        val s = sin(PI / 4).toFloat(); val b = bytes(0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f, 0f) + bytes(0f, 1f) + bytes(0f, 0f, 0f, 2f, 0f, 0f) + bytes(0f, 0f, 0f, 1f, 0f, 0f, s, s)
        val js = """{"asset":{"version":"2.0"},"scenes":[{"nodes":[0]}],"nodes":[{"children":[1]},{"mesh":0}],"meshes":[{"primitives":[{"attributes":{"POSITION":0}}]}],"accessors":[{"bufferView":0,"componentType":5126,"count":3,"type":"VEC3"},{"bufferView":0,"byteOffset":36,"componentType":5126,"count":2,"type":"SCALAR"},{"bufferView":0,"byteOffset":44,"componentType":5126,"count":2,"type":"VEC3"},{"bufferView":0,"byteOffset":68,"componentType":5126,"count":2,"type":"VEC4"}],"bufferViews":[{"buffer":0,"byteLength":${b.size}}],"buffers":[{"byteLength":${b.size},"uri":"data:application/octet-stream;base64,${Base64.encodeToString(b, Base64.NO_WRAP)}"}],
            "animations":[{"name":"Via","samplers":[{"input":1,"output":2},{"input":1,"output":3}],"channels":[{"sampler":0,"target":{"node":0,"path":"translation"}},{"sampler":1,"target":{"node":1,"path":"rotation"}}]}]}"""
        val m = Models.read("a.gltf", js.toByteArray(), 64).mesh; val a = corner(m, 0); val x = corner(m, 1); val one = x[0] - a[0]
        fun at(t: Float, i: Int) = corner(m.posed(0, t), i).let { p -> FloatArray(3) { (p[it] - a[it]) / one } }
        assertArrayEquals(floatArrayOf(1f, 0f, 0f), at(.5f, 0), .01f); assertArrayEquals("metà giro e metà strada", floatArrayOf(1f + s, s, 0f), at(.5f, 1), .01f); assertArrayEquals(floatArrayOf(2f, 1f, 0f), at(1f, 1), .01f); assertArrayEquals(floatArrayOf(1f, 0f, 0f), at(1f, 2), .01f)
    }

    @Test fun usdSkeletonsAndTransformsMove() {
        fun id(y: Int) = "((1, 0, 0, 0), (0, 1, 0, 0), (0, 0, 1, 0), (0, $y, 0, 1))"
        val t = """#usda 1.0
(
    timeCodesPerSecond = 10
    upAxis = "Y"
)
def SkelRoot "R"
{
    double3 xformOp:translate.timeSamples = {
        0: (0, 0, 0),
        10: (0, 0, 4),
    }
    uniform token[] xformOpOrder = ["xformOp:translate"]
    def Skeleton "S"
    {
        uniform token[] joints = ["a", "a/b"]
        uniform matrix4d[] bindTransforms = [${id(0)}, ${id(1)}]
        uniform matrix4d[] restTransforms = [${id(0)}, ${id(1)}]
        rel skel:animationSource = </R/A>
    }
    def SkelAnimation "A"
    {
        uniform token[] joints = ["a", "a/b"]
        float3[] translations = [(0, 0, 0), (0, 1, 0)]
        quatf[] rotations.timeSamples = {
            0: [(1, 0, 0, 0), (1, 0, 0, 0)],
            10: [(1, 0, 0, 0), (0.70710677, 0, 0, 0.70710677)],
        }
        half3[] scales = [(1, 1, 1), (1, 1, 1)]
    }
    def Mesh "M"
    {
        int[] faceVertexCounts = [4]
        int[] faceVertexIndices = [0, 1, 2, 3]
        point3f[] points = [(0, 0, 0), (1, 0, 0), (1, 2, 0), (0, 2, 0)]
        int[] primvars:skel:jointIndices = [0, 0, 1, 1] (
            elementSize = 1
            interpolation = "vertex"
        )
        float[] primvars:skel:jointWeights = [1, 1, 1, 1] (
            elementSize = 1
            interpolation = "vertex"
        )
        rel skel:skeleton = </R/S>
    }
}
"""
        val m = Models.read("a.usda", t.toByteArray(), 64).mesh; val a = corner(m, 0); val one = corner(m, 1)[0] - a[0]; val top = m.idx.indices.first { abs(corner(m, it)[1] - a[1]) > one && abs(corner(m, it)[0] - a[0]) < one * .1f }
        assertEquals(1f, m.rig!!.takes[0].seconds, .01f); fun at(s: Float, i: Int) = corner(m.posed(0, s), i).let { p -> FloatArray(3) { (p[it] - a[it]) / one } }
        assertArrayEquals(floatArrayOf(0f, 2f, 0f), at(0f, top), .01f); assertArrayEquals("si piega e avanza", floatArrayOf(-1f, 1f, 4f), at(1f, top), .02f); assertArrayEquals("la base avanza soltanto", floatArrayOf(0f, 0f, 2f), at(.5f, 0), .02f)
    }
}
