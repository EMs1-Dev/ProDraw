package com.enricomika.prodraw

import com.enricomika.prodraw.brush.Brush
import com.enricomika.prodraw.brush.Defaults
import com.enricomika.prodraw.brush.P
import com.enricomika.prodraw.engine.*
import com.enricomika.prodraw.input.Aligner
import com.enricomika.prodraw.input.SnapLine
import com.enricomika.prodraw.input.TMode
import com.enricomika.prodraw.io.Import
import com.enricomika.prodraw.io.Palette
import com.enricomika.prodraw.io.Prefs
import com.enricomika.prodraw.input.TransformBox
import com.enricomika.prodraw.input.View2D
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Test

class LogicTest {
    private fun spec(b: Brush, d: Float = 20f, pen: Boolean = true, syms: List<Sym> = emptyList()) = StrokeSpec(b, d, 0xFF336699.toInt(), 5, pen, syms)
    private val plain = Brush("x", "x", "x", values = mapOf(P.STREAMLINE to 0f, P.SPACING to .1f))
    private fun run(s: StrokeSpec, pts: List<Pt>, total: Float = -1f) = StrokeBuilder(s, total).apply { pts.forEach { add(it) }; finish() }
    private fun line(n: Int = 40, p: (Int) -> Float = { 1f }) = (0..n).map { Pt(10f + it * 5f, 50f, p(it), t = it * 8L) }

    @Test fun fillEverywhereOrNot() { val w = 9; val px = ByteArray(w * 4); fun set(x: Int, r: Int, b: Int) { px[x * 4] = r.toByte(); px[x * 4 + 2] = b.toByte(); px[x * 4 + 3] = -1 }
        for (x in 0..2) set(x, 255, 0); for (x in 3..5) set(x, 0, 255); for (x in 6..8) set(x, 255, 0)
        fun hit(all: Boolean) = Masks.flood(px, w, 1, 1, 0, .2f, false, all).indices.filter { Masks.flood(px, w, 1, 1, 0, .2f, false, all)[it] != 0.toByte() }
        assertTrue(6 !in hit(false)); assertTrue(1 in hit(false)); assertEquals(listOf(0, 1, 2, 6, 7, 8), hit(true).filter { it !in 3..5 }) }

    @Test fun newsFollowTheVersion() {
        assertEquals("le novità sono di un'altra versione", BuildConfig.VERSION_NAME, WhatsNew.VERSION); assertTrue(WhatsNew.news.isNotEmpty())
        val log = java.io.File("../CHANGELOG.md").readText(); assertTrue("manca la sezione ${BuildConfig.VERSION_NAME} nel CHANGELOG", Regex("(?m)^## ${Regex.escape(BuildConfig.VERSION_NAME)} - ").containsMatchIn(log))
        assertEquals(WhatsNew.Intro.Welcome, WhatsNew.intro(0, 2, true)); assertEquals("chi arriva dalla 0.1 non ha nessun numero", WhatsNew.Intro.News, WhatsNew.intro(0, 2, false)); assertEquals(WhatsNew.Intro.News, WhatsNew.intro(1, 2, false)); assertEquals(WhatsNew.Intro.None, WhatsNew.intro(2, 2, false))
    }

    @Test fun strokeReachesBothEndsWithoutGaps() {
        for (b in listOf(plain, plain.with(P.STREAMLINE, .8f), plain.with(P.STABILIZE, 1f))) {
            val o = run(spec(b), line()).out; val xs = (0 until o.n).map { o.data[it * Dabs.STRIDE] }
            assertTrue("inizio ${xs.min()}", xs.min() < 11f); assertTrue("fine ${xs.max()}", xs.max() > 207f)
            assertTrue("buco", xs.sorted().zipWithNext().all { (a, c) -> c - a < 4f })
        }
    }

    @Test fun pressureChangesSize() {
        val o = run(spec(plain.with(P.PRESS_SIZE, 1f)), line { it / 40f }).out
        val r = { i: Int -> o.data[i * Dabs.STRIDE + 2] }; assertTrue(r(o.n - 2) > r(o.n / 4) * 2)
    }

    @Test fun penFlattensTheTip() { fun round(b: Brush, tilt: Float = 0f, p: (Int) -> Float) = run(spec(b), line(p = p).map { Pt(it.x, it.y, it.p, tilt, t = it.t) }).out.let { o -> List(o.n) { o.data[it * Dabs.STRIDE + 4] } }
        assertTrue(round(plain) { it / 40f }.all { it == 1f })
        val press = round(plain.with(P.PRESS_ROUND, 1f)) { it / 40f }; assertTrue("$press", press.first() > .9f && press.last() < .12f)
        val open = round(plain.with(P.PRESS_ROUND, -.8f)) { it / 40f }; assertTrue("$open", open.first() in .19f..(.3f) && open.last() > .9f)
        val lean = round(plain.with(P.TILT_ROUND, 1f), (PI / 2).toFloat()) { 1f }; assertTrue("$lean", lean.all { it in .05f..(.3f) }); val j = round(plain.with(P.ROUND_J, .5f)) { 1f }; assertTrue(j.all { it in .5f..1f } && j.distinct().size > 10) }

    @Test fun grainTurns() { fun turn(b: Brush, down: Boolean = true) = run(spec(b), line().map { if (down) Pt(50f, it.x, it.p, t = it.t) else it }).out.let { o -> o.data[(o.n - 3) * Dabs.STRIDE + 12] }
        val deg = (PI / 180).toFloat()
        assertEquals(0f, turn(plain), 0f); assertEquals(30 * deg, turn(plain.with(P.GRAIN_ANGLE, 30f)), 1e-4f); assertEquals("ferma sulla tela non gira", 0f, turn(plain.with(P.GRAIN_TURN, 1f)), 0f)
        val m = plain.with(P.GRAIN_MOVING, 1f); assertEquals(90 * deg, turn(m.with(P.GRAIN_TURN, 1f)), .01f); assertEquals(-45 * deg, turn(m.with(P.GRAIN_TURN, -.5f)), .01f); assertEquals(0f, turn(m.with(P.GRAIN_TURN, 1f), false), .01f) }

    @Test fun strokeIsDeterministicForEveryBrush() {
        for (b in Defaults.brushes) { val a = run(spec(b), line()); val c = run(spec(b), line()); assertTrue(b.name, a.out.n > 0 && a.out.n == c.out.n); assertArrayEquals(b.name, a.out.data, c.out.data, 0f); assertTrue(b.name, a.out.data.take(a.out.n * Dabs.STRIDE).all { it.isFinite() }) }
    }

    @Test fun tapLeavesOneDab() { assertEquals(1, run(spec(plain), listOf(Pt(5f, 5f, .5f))).out.n) }

    @Test fun endTaperShrinks() {
        val b = plain.with(P.TAPER_OUT, .3f); val len = run(spec(b), line()).length; val o = run(spec(b), line(), len).out
        assertTrue(o.data[(o.n - 1) * Dabs.STRIDE + 2] < o.data[(o.n / 4) * Dabs.STRIDE + 2] * .4f)
    }

    @Test fun symmetryMirrors() {
        val g = Guide(GuideType.SYMMETRY, cx = 100f, cy = 100f); val s = g.syms().single()
        assertEquals(170f, s.x(30f, 40f), .01f); assertEquals(40f, s.y(30f, 40f), .01f)
        assertEquals(3, g.copy(sym = SymType.QUADRANT).syms().size); assertEquals(7, g.copy(sym = SymType.RADIAL).syms().size); assertEquals(7, g.copy(sym = SymType.RADIAL, rotational = true).syms().size)
    }

    @Test fun assistSnapsToGrid() {
        val s = Snapper(Guide(GuideType.GRID), 5f); s.snap(Pt(0f, 0f, 1f)); assertNull(s.snap(Pt(2f, 0f, 1f))); val p = s.snap(Pt(50f, 9f, 1f))!!; assertEquals(50f, p.x, .01f); assertEquals(0f, p.y, .01f)
    }

    // ---- forme ----
    private val r = Random(1)
    private fun jitter(p: List<V>, a: Float) = p.map { V(it.x + (r.nextFloat() - .5f) * a, it.y + (r.nextFloat() - .5f) * a) }
    private fun poly(vararg v: V, closed: Boolean = true) = (if (closed) v.toList() + v[0] else v.toList()).zipWithNext().flatMap { (a, b) -> (0..30).map { a + (b - a) * (it / 30f) } }
    private fun ellipse(rx: Float, ry: Float, sweep: Double = 2 * PI) = (0..90).map { val a = sweep * it / 90; V(200 + rx * cos(a).toFloat(), 200 + ry * sin(a).toFloat()) }

    @Test fun recognizesShapes() {
        repeat(20) {
            assertTrue(Shape.recognize(jitter(poly(V(0f, 0f), V(300f, 80f), closed = false), 4f)) is Shape.Line)
            val c = Shape.recognize(jitter(ellipse(100f, 100f), 5f)); assertTrue("$c", c is Shape.Ellipse && abs(c.rx - 100) < 8)
            val e = Shape.recognize(jitter(ellipse(160f, 70f), 5f)); assertTrue("$e", e is Shape.Ellipse && abs(e.rx - 160) < 14 && abs(e.ry - 70) < 14)
            val q = Shape.recognize(jitter(poly(V(0f, 0f), V(200f, 0f), V(200f, 150f), V(0f, 150f)), 5f)); assertTrue("$q", q is Shape.Poly && q.closed && q.pts.size == 4)
            val m = Shape.recognize(jitter(poly(V(100f, 0f), V(200f, 0f), V(200f, 150f), V(0f, 150f), V(0f, 0f)), 5f)); assertTrue("lato $m", m is Shape.Poly && m.pts.size == 4)
            val t = Shape.recognize(jitter(poly(V(0f, 0f), V(200f, 20f), V(80f, 180f)), 5f)); assertTrue("$t", t is Shape.Poly && t.pts.size == 3)
            val a = Shape.recognize(jitter(ellipse(120f, 120f, PI), 4f)); assertTrue("$a", a is Shape.Arc)
            val z = Shape.recognize(jitter(poly(V(0f, 0f), V(150f, 0f), V(150f, 150f), closed = false), 4f)); assertTrue("$z", z is Shape.Poly && !z.closed)
        }
    }

    @Test fun perfectSquareHasEqualSides() {
        val p = Shape.Poly(listOf(V(0f, 0f), V(200f, 8f), V(196f, 150f), V(-4f, 146f)), true).perfect() as Shape.Poly
        val s = p.pts.indices.map { (p.pts[(it + 1) % 4] - p.pts[it]).len }; assertTrue(s.max() - s.min() < .1f); assertEquals(p.pts[0].y, p.pts[1].y, .1f)
    }

    // ---- maschere ----
    @Test fun floodStopsAtLine() {
        val w = 60; val h = 40; val px = ByteArray(w * h * 4); for (y in 0 until h) { val i = (y * w + 30) * 4; px[i + 3] = -1 }
        val m = Masks.flood(px, w, h, 5, 5, .1f); assertEquals(-1, m[10 * w + 29].toInt()); assertEquals(0, m[10 * w + 31].toInt()); assertEquals(IRect(0, 0, 30, 40), Masks.bounds(m, w, h))
    }
    @Test fun maskOps() {
        val a = byteArrayOf(-1, 0, 100); val b = byteArrayOf(0, -1, -1)
        assertArrayEquals(byteArrayOf(-1, -1, -1), Masks.combine(a, b, Masks.Op.ADD)); assertArrayEquals(byteArrayOf(-1, 0, 0), Masks.combine(a, b, Masks.Op.SUBTRACT)); assertArrayEquals(byteArrayOf(-1, 0, 0), Masks.combine(null, b, Masks.Op.SUBTRACT))
        val f = Masks.feather(ByteArray(100 * 100) { if (it % 100 < 50) -1 else 0 }, 100, 100, 10); assertEquals(255, f[5010].toInt() and 255); assertEquals(0, f[5090].toInt()); assertTrue((f[5050].toInt() and 255) in 90..165)
    }
    @Test fun tilesSurviveCompression() { val b = ByteArray(5000) { (it * 7 % 13).toByte() }; val t = Tile.of(b)!!; t.packed(); assertArrayEquals(b, t.raw()); assertNull(Tile.of(ByteArray(10))) }

    // ---- vista e trasformazioni ----
    @Test fun viewRoundTrip() {
        val v = View2D(1.7f, .6f, 40f, -20f); val p = V(123f, 456f); val s = v.toScreen(p); val q = v.toCanvas(s.x, s.y); assertEquals(p.x, q.x, .01f); assertEquals(p.y, q.y, .01f)
        val m = v.inverse(); assertEquals(p.x, m[0] * s.x + m[3] * s.y + m[6], .02f); assertEquals(p.y, m[1] * s.x + m[4] * s.y + m[7], .02f)
        val g = v.gesture(s, V(s.x + 10, s.y + 5), 1.3f, .2f).toScreen(p); assertEquals(s.x + 10, g.x, .05f); assertEquals(s.y + 5, g.y, .05f)
    }
    @Test fun transformHandles() {
        val b = TransformBox.of(IRect(0, 0, 100, 50), 100, 100)
        val u = b.dragCorner(2, V(200f, 100f), TMode.UNIFORM); assertEquals(200f, u.width, .1f); assertEquals(100f, u.height, .1f)
        val f = b.dragCorner(2, V(150f, 200f), TMode.FREE); assertEquals(150f, f.width, .1f); assertEquals(200f, f.height, .1f)
        val s = b.dragSide(1, V(180f, 10f), TMode.FREE); assertEquals(180f, s.width, .1f); assertEquals(50f, s.height, .1f)
        val m = b.dragCorner(2, V(80f, 40f), TMode.DISTORT).mesh(); for (i in 0 until 6) { val w = m[i * 5 + 2]; assertTrue(w > 0) }; assertEquals(80f, m[10] / m[12], .01f)
        assertEquals(24 * 24 * 30, b.startWarp().mesh().size); assertEquals(b.flip(true).flip(true), b)
    }
    @Test fun meshOfAnyDensity() {
        val b = TransformBox.of(IRect(0, 0, 100, 50), 100, 100).rotate(.3f); fun at(m: FloatArray, i: Int) = V(m[i * 5], m[i * 5 + 1])
        for (n in listOf(4, 6, 8)) { val w = b.startWarp(n); assertEquals(n, w.side); assertEquals(n * n, w.warp!!.size); val m = w.mesh(); val a = b.affine()!!; for (i in 0 until m.size / 5) { val x = m[i * 5 + 3] * 100; val y = m[i * 5 + 4] * 100; assertTrue("non toccata non deforma", (at(m, i) - V(a[0] * x + a[2] * y + a[4], a[1] * x + a[3] * y + a[5])).len < .05f) } }
        // La superficie passa per i punti; con la griglia fitta l'effetto resta vicino.
        val f = b.startWarp(8); val k = 3 * 8 + 3; val to = f.warp!![k] + V(0f, 9f); val d = f.dragWarp(k, to).mesh(); val c = f.mesh(); assertTrue((0 until d.size / 5).any { (at(d, it) - to).len < .01f })
        val moved = (0 until d.size / 5).filter { (at(d, it) - at(c, it)).len > .01f }; assertTrue(moved.all { abs(d[it * 5 + 3] * 7 - 3) <= 2.01f && abs(d[it * 5 + 4] * 2 * 7 - 3) <= 2.01f })
        // Passando a una griglia più fitta la forma resta quella; anche gli angoli.
        val g = b.startWarp(4).dragWarp(0, V(-20f, -10f)).dragWarp(6, V(70f, 30f)); val h = g.startWarp(8); assertTrue((g.quad[0] - h.quad[0]).len < .01f); val p = g.mesh(); val q = h.mesh(); fun find(m: FloatArray, u: Float, v: Float) = at(m, (0 until m.size / 5).minBy { abs(m[it * 5 + 3] - u) + abs(m[it * 5 + 4] - v) })
        for (u in listOf(0f, .5f, 1f)) for (v in listOf(0f, .25f, .5f)) assertTrue("$u $v", (find(p, u, v) - find(q, u, v)).len < 2.5f)
        assertEquals(h, h.flip(true).flip(true)); assertEquals(h, h.flip(false).flip(false)); assertTrue(h.dragWarp(63, V(200f, 200f)).quad[2] == V(200f, 200f)) }

    @Test fun pressureCurve() { val p = Prefs(); for (v in listOf(0f, .2f, .7f, 1f)) assertEquals(v, p.press(v), .001f); assertEquals(.25f, p.copy(pressure = 2f).press(.5f), .001f); assertEquals(3, p.handles.size); assertEquals(5, p.copy(pressure = 2f).handles.size); assertEquals(.0625f, p.copy(pressure = 2f).handles[1].second, .001f)
        val c = p.copy(pressure = 2f, curve = listOf(.1f to .2f, .5f to .9f, .8f to 1f)); assertEquals(.2f, c.press(0f), .001f); assertEquals(.9f, c.press(.5f), .01f); assertEquals(1f, c.press(.9f), .001f); assertEquals(1f, c.press(3f), .001f); assertEquals(c.curve, c.handles); for (i in 0..99) assertTrue(c.press(i / 100f) <= c.press((i + 1) / 100f) + 1e-5f) }

    @Test fun gradientStops() { val r = 0xFFFF0000.toInt(); val b = 0xFF0000FF.toInt(); val s = listOf(.75f to b, .25f to r); assertEquals(r, Curve.colorAt(s, 0f)); assertEquals(r, Curve.colorAt(s, .25f)); assertEquals(b, Curve.colorAt(s, .9f)); assertEquals(0xFF800080.toInt(), Curve.colorAt(s, .5f)); val l = Curve.gradient(s); assertEquals(-1, l[0].toInt()); assertEquals(0, l[2].toInt()); assertEquals(-1, l[255 * 4 + 2].toInt()); assertEquals(-1, l[255 * 4 + 3].toInt())
        assertEquals(0xFF010101.toInt(), Curve.colorAt(listOf(.5f to 0xFF000000.toInt(), .5f to 0xFF010101.toInt()), .6f)); val g = com.enricomika.prodraw.io.Gradient.even("g", 0xFF000000, 0xFF808080, 0xFFFFFFFF); assertEquals(listOf(0f, .5f, 1f), g.stops.map { it.first }); assertTrue(Guide(GuideType.SYMMETRY).syms().isNotEmpty() && Guide(GuideType.SYMMETRY).syms(false).isEmpty()) }

    @Test fun curvesAndColors() {
        val c = Curve.eval(listOf(0f to 0f, 1f to 1f)); assertTrue(c.indices.all { abs(c[it] - it / 255f) < .005f }); for (x in intArrayOf(0xFF000000.toInt(), -1, 0xFFD7263D.toInt(), 0xFF1B6CA8.toInt())) { val h = rgbToHsv(x); assertEquals(x, hsvToRgb(h[0], h[1], h[2])) }
        val q = Random(3); repeat(200_000) { val x = q.nextInt() or (255 shl 24); val h = rgbToHsv(x); assertEquals(x, hsvToRgb(h[0], h[1], h[2])) }
    }

    // ---- livelli in gruppi ----

    private fun docOf(n: Int) = Doc(256, 256, (1..n).map { Layer(it, "L$it", arrayOfNulls(1)) }, 1)
    private fun check(d: Doc, leaves: Set<Int>?) {
        val pos = d.layers.withIndex().associate { it.value.id to it.index }
        for (g in d.groups) { val n = d.node(g.id) as Node.Branch; val p = n.leaves().map { pos.getValue(it.id) }; assertTrue("gruppo vuoto", p.isNotEmpty()); assertEquals("non contigui", p.size - 1, p.max() - p.min()) }
        assertEquals(d.layers.map { it.id }, d.tree.flatMap { it.leaves() }.map { it.id }); assertEquals(d.layers.size + d.groups.size, (d.layers.map { it.id } + d.groups.map { it.id }).toSet().size)
        assertTrue(d.layers.any { it.id == d.activeId }); if (leaves != null) assertEquals(leaves, pos.keys)
    }

    @Test fun groupsNestAndReorder() {
        var d = docOf(5).grouped(listOf(2, 4), "A"); check(d, (1..5).toSet()); assertEquals(listOf(1, 3, 2, 4, 5), d.layers.map { it.id }); val a = d.groups[0].id
        d = d.grouped(listOf(a, 5), "B"); val b = d.groups.last().id; assertEquals(b, d.groupOf(a)!!.parent); assertEquals(3, d.tree.size)
        assertSame("un gruppo non entra in sé stesso", d, d.place(listOf(b), a, 2)); d = d.place(listOf(1), a, 2); check(d, (1..5).toSet()); assertEquals(listOf(3, 2, 1, 4, 5), d.layers.map { it.id }); assertEquals(a, d.layers[2].group)
        d = d.place(listOf(5), a, null); assertEquals(listOf(3, 5, 2, 1, 4), d.layers.map { it.id }); d = d.ungrouped(a); assertEquals(1, d.groups.size); assertTrue(d.layers.drop(1).all { it.group == b }); d = d.without(listOf(b)); assertEquals(listOf(3), d.layers.map { it.id }); assertTrue(d.groups.isEmpty()); assertEquals(3, d.activeId)
        d = d.without(listOf(3)); assertEquals(1, d.layers.size); check(d, null)
        val c = docOf(3).combinedDown(3, "G"); assertEquals(1, c.groups.size); val e = c.place(listOf(1), 0, c.groups[0].id).combinedDown(1, "G2"); assertEquals("entra nel gruppo che sta sotto", 1, e.groups.size); assertEquals(3, (e.tree.single() as Node.Branch).children.size) }

    @Test fun randomTreeEditsStayConsistent() {
        val r = Random(11); var d = docOf(8)
        repeat(3000) { val all = d.layers.map { it.id } + d.groups.map { it.id }; val any = { all[r.nextInt(all.size)] }; val n = d.layers.map { it.id }.toSet()
            d = when (r.nextInt(8)) { 0, 1 -> d.grouped(List(r.nextInt(1, 4)) { any() }, "g").also { check(it, n) }; 2 -> d.ungrouped(any()).also { check(it, n) }; 3 -> d.combinedDown(any(), "g").also { check(it, n) }
                4, 5 -> { val b = any(); d.place(List(r.nextInt(1, 3)) { any() }, d.node(b)!!.parent, b).also { check(it, n) } }
                6 -> if (d.layers.size < 14) d.duplicated(any()).also { check(it, null) } else d.without(listOf(any())).also { check(it, null) }
                else -> { val g = d.groups.randomOrNull(r)?.id ?: 0; d.place(listOf(any()), g, null).also { check(it, n) } } } } }

    @Test fun oldHistorySurvivesOnDisk() {
        val dir = java.io.File(System.getProperty("java.io.tmpdir"), "prodraw-test-${System.nanoTime()}"); val sw = Swap(dir, 1L shl 30, 100_000); val r = Random(3)
        val t = List(60) { ByteArray(20_000) { r.nextInt(6).toByte() } }.map { it to Tile.of(it)!! }; var n = 0L; for ((_, x) in t) { n += x.spill(sw); assertEquals(0, x.size); assertEquals(0, x.spill(sw)) }; sw.reset(); assertTrue(n > 200_000)
        for ((b, x) in t.shuffled(r)) { assertArrayEquals(b, x.raw()); assertArrayEquals(b, inflate(x.packed(), b.size)) }; assertEquals("i file sono già scollegati", 0, dir.list()!!.size); dir.delete() }

    // ---- colore ----

    @Test fun printProfileMatchesReference() {
        val c = Cmyk(java.io.File("src/main/assets/icc/cgats001.icc").readBytes())
        for ((i, w) in listOf(listOf(0, 0, 0, 0) to 0xFFFFFF, listOf(255, 0, 0, 0) to 0x00AEEF, listOf(0, 255, 0, 0) to 0xEC008C, listOf(0, 0, 255, 0) to 0xFFF200, listOf(0, 0, 0, 255) to 0x231F20, listOf(128, 64, 200, 30) to 0x7F9256, listOf(60, 60, 60, 60) to 0x9D9795)) {
            val g = Gamut.rgb(Gamut.fromLab(c.lab(FloatArray(4) { i[it] / 255f }))); for (k in 0..2) assertEquals("$i canale $k", (w shr (16 - 8 * k) and 255) / 255f, g[k], .02f) }
        val p = Press(c, c.table()); assertEquals(listOf(0, 0, 0, 0), p.percent(-1)); val k = p.percent(0xFF000000.toInt()); assertTrue("nero $k", k[3] > 90 && k.sum() <= 322)
        for (x in listOf(0xFF808080, 0xFFC08060, 0xFF406040, 0xFF8090A0, 0xFFE0C080, 0xFF303030, 0xFF703040).map { it.toInt() }) { val s = p.show(x); for (b in listOf(0, 8, 16)) assertTrue("%06X -> %06X".format(x and 0xFFFFFF, s and 0xFFFFFF), abs((x shr b and 255) - (s shr b and 255)) <= 9) }
        val gray = (10..255 step 5).map { p.percent((255 shl 24) or it * 0x10101).sum() }; assertTrue("i grigi crescono in modo regolare $gray", gray.zipWithNext().all { (a, b) -> b <= a + 6 }) }

    @Test fun gamutConversionIsReversible() { for (x in listOf(0xFFFF0000, 0xFF12AB34, 0xFFFFFFFF, 0xFF000000, 0xFF4060F0).map { it.toInt() }) { val y = Gamut.convert(Gamut.convert(x, true), false); for (b in listOf(0, 8, 16)) assertTrue("%08X %08X".format(x, y), abs((x shr b and 255) - (y shr b and 255)) <= 3) } }

    // ---- file di altri programmi ----

    private fun bytes(f: java.io.DataOutputStream.() -> Unit) = java.io.ByteArrayOutputStream().also { java.io.DataOutputStream(it).f() }.toByteArray()

    @Test fun photoshopBrushesOldAndNew() {
        val px = ByteArray(12) { (it * 20).toByte() }
        val v2 = bytes { writeShort(2); writeShort(2); writeShort(2); val b = bytes { writeInt(0); writeShort(30); writeInt(5); writeChars("Punt\u0000"); writeByte(1); repeat(4) { writeShort(0) }; writeInt(0); writeInt(0); writeInt(3); writeInt(4); writeShort(8); writeByte(0); write(px) }; writeInt(b.size); write(b)
            writeShort(1); val c = bytes { writeInt(0); writeShort(25); writeInt(0); writeShort(50); writeShort(80); writeShort(45); writeShort(100) }; writeInt(c.size); write(c) }
        val a = Import.brushes(v2, "f"); assertEquals(2, a.size); assertEquals("Punt", a[0].brush.name); assertArrayEquals(px, a[0].shape!!.gray!!.px); assertEquals(4, a[0].shape!!.gray!!.w); assertEquals(.3f, a[0].brush[P.SPACING], .001f); assertEquals(.8f, a[1].brush[P.ROUNDNESS], .001f)
        // Dalla versione 6: punte, trame, descrizioni e cartelle in blocchi separati.
        fun java.io.DataOutputStream.uni(s: String) { writeInt(s.length + 1); writeChars(s); writeShort(0) }
        fun java.io.DataOutputStream.id(s: String) { writeInt(if (s.length == 4) 0 else s.length); writeBytes(s) }
        fun java.io.DataOutputStream.obj(t: String, vararg v: Pair<String, Any>) { uni(""); id(t); writeInt(v.size); fun put(x: Any) { when (x) { is String -> { writeBytes("TEXT"); uni(x) }; is Boolean -> { writeBytes("bool"); writeBoolean(x) }; is Int -> { writeBytes("long"); writeInt(x) }; is Double -> { writeBytes("UntF#Prc"); writeDouble(x) }
            is List<*> -> { writeBytes("VlLs"); writeInt(x.size); x.forEach { put(it!!) } }; is Function<*> -> { writeBytes("Objc"); @Suppress("UNCHECKED_CAST") (x as (java.io.DataOutputStream) -> Unit)(this) } } }; for ((k, x) in v) { id(k); put(x) } }
        fun o(t: String, vararg v: Pair<String, Any>): (java.io.DataOutputStream) -> Unit = { it.obj(t, *v) }
        for (sub in 1..2) { fun key(i: Int) = "\$" + "xy"[i].toString().repeat(35)
            fun java.io.DataOutputStream.block(k: String, b: ByteArray) { writeBytes("8BIM$k"); writeInt(b.size); write(b); write(ByteArray((4 - b.size % 4) % 4)) }; fun items(l: List<ByteArray>) = bytes { for (s in l) { writeInt(s.size); write(s); write(ByteArray((4 - s.size % 4) % 4)) } }
            val tips = (0..1).map { i -> bytes { writeByte(36); writeBytes(key(i)); write(ByteArray(if (sub == 1) 10 else 264)); writeInt(10); writeInt(20); writeInt(13); writeInt(24); writeShort(8); writeByte(1); repeat(3) { writeShort(2) }; repeat(3) { writeByte(-3); writeByte(200) } } }
            val paper = bytes { writeInt(1); writeInt(3); writeShort(2); writeShort(4); uni("Trama"); writeByte(5); writeBytes("trama"); writeInt(3); writeInt(0); repeat(4) { writeInt(0) }; writeInt(24); for (c in listOf(255, 0, 0)) { writeInt(1); writeInt(23 + 8); writeInt(8); repeat(4) { writeInt(0) }; writeShort(8); writeByte(0); repeat(8) { writeByte(if (it % 4 < 2) c else 255) } } }
            fun tip(i: Int) = o("sampledBrush", "Dmtr" to 64.0, "Angl" to 30.0, "Rndn" to 100.0, "Spcn" to 40.0, "sampledData" to key(i))
            fun by(n: Int) = o("brVr", "bVTy" to n, "jitter" to 0.0, "Mnm " to 0.0)
            val desc = bytes { writeInt(16); obj("null", "Brsh" to listOf(o("brushPreset", "Nm  " to "\$\$\$/Presets/x=Foglie", "Brsh" to tip(0), "useTipDynamics" to true, "minimumDiameter" to 20.0, "szVr" to by(2), "angleDynamics" to by(6), "useTexture" to true, "Txtr" to o("Ptrn", "Idnt" to "trama"), "textureBlendMode" to "Mltp", "textureDepth" to 50.0, "InvT" to true),
                o("brushPreset", "Nm  " to "Doppio", "Brsh" to o("computedBrush", "Dmtr" to 40.0, "Hrdn" to 50.0, "Spcn" to 10.0), "dualBrush" to o("dualBrush", "useDualBrush" to true, "BlnM" to "Mltp", "Brsh" to tip(1))))) }
            val tree = bytes { writeInt(16); obj("null", "hierarchy" to listOf(o("Grup", "Nm  " to "Bosco"), o("preset"), o("groupEnd"), o("preset"))) }
            fun file(vararg b: Pair<String, ByteArray>) = bytes { writeShort(10); writeShort(sub); for ((k, x) in b) block(k, x) }
            val whole = file("samp" to items(tips), "patt" to items(listOf(paper)), "desc" to desc, "phry" to tree)
            val r = Import.brushes(whole, "f"); assertEquals("sub $sub", 2, r.size); val b0 = r[0].brush; assertEquals("Foglie", b0.name); assertEquals("Bosco", b0.set); assertEquals(.4f, b0[P.SPACING], .001f); assertEquals(64f, b0.diameter(b0.size), .5f); assertEquals(-30f, b0[P.ANGLE], .01f); assertEquals(.8f, b0[P.PRESS_SIZE], .001f); assertTrue(b0.on(P.FOLLOW)); assertEquals(.5f, b0[P.GRAIN_DEPTH], .001f)
            assertTrue(r[0].shape!!.gray!!.px.all { it == 200.toByte() }); assertEquals(3, r[0].shape!!.gray!!.h); val g = r[0].grain!!.gray!!; assertEquals(4, g.w); assertEquals("la trama allungata si ripete", 4, g.h); assertEquals("rosso, invertito", 179, g.px[0].toInt() and 255); assertEquals(0, g.px[3].toInt())
            assertEquals("f", r[1].brush.set); assertNull(r[1].shape); assertEquals(.5f, r[1].brush[P.HARDNESS], .001f); assertEquals(1.6f, r[1].brush[P.DUAL_SIZE], .001f); assertNotNull(r[1].second!!.shape)
            // Senza descrizioni restano le punte; i file rovinati non bloccano niente.
            assertEquals(2, Import.brushes(file("samp" to items(tips)), "f").size); repeat(300) { val c = whole.copyOf(); val rr = Random(it); repeat(4) { c[rr.nextInt(c.size)] = rr.nextInt().toByte() }; try { Import.brushes(c, "f").forEach { x -> x.shape?.gray; x.grain?.gray } } catch (e: Exception) { } } }
        assertThrows(Exception::class.java) { Import.brushes(ByteArray(40), "f") }
        repeat(400) { val c = v2.copyOf(); val rr = Random(it); repeat(4) { c[rr.nextInt(c.size)] = rr.nextInt().toByte() }; try { Import.brushes(c, "f") } catch (e: Exception) { } } }

    @Test fun palettesFromEveryFormat() {
        val none = { _: FloatArray -> 0xFF123456.toInt() }; val want = listOf(0xFFFF0000.toInt(), 0xFF336699.toInt()); val p = Palette("Prova", want)
        assertEquals(listOf(p), Import.palettes(Import.toAse(p), "x.ase", none)); assertEquals("con i nomi dei colori", listOf(p.copy(names = listOf("rosso", "blu"))), Import.palettes("GIMP Palette\nName: Prova\nColumns: 2\n#\n255 0 0 rosso\n 51 102 153\tblu\n".toByteArray(), "x.gpl", none)); assertEquals(want, Import.palettes("FF0000\n#336699\n".toByteArray(), "x.hex", none)!![0].colors)
        val aco = bytes { writeShort(1); writeShort(4); writeShort(0); writeShort(0xFFFF); repeat(3) { writeShort(0) }; writeShort(0); writeShort(0x3333); writeShort(0x6666); writeShort(0x9999); writeShort(0); writeShort(2); repeat(4) { writeShort(0) }; writeShort(8); writeShort(10000); repeat(3) { writeShort(0) } }
        assertEquals(want + 0xFF123456.toInt() + 0xFF000000.toInt(), Import.palettes(aco, "x.aco", none)!![0].colors)
        assertEquals(want, Import.palettes(ByteArray(772).also { byteArrayOf(-1, 0, 0, 0x33, 0x66, 0x99.toByte()).copyInto(it); it[769] = 2 }, "x.act", none)!![0].colors)
        assertNull("un'immagine non è una tavolozza", Import.palettes(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 13, 10, 26, 10, 0, 0, 0, 13), "x.png", none))
        val img = IntArray(900) { if (it % 3 == 0) want[0] else if (it % 3 == 1) want[1] else 0xFFFFFFFF.toInt() }; assertEquals((want + 0xFFFFFFFF.toInt()).toSet(), Import.dominant(img).toSet()) }

    @Test fun halfFloatsRoundTrip() {
        assertEquals(0f, Half.float(Half.of(0f)), 0f); assertEquals(1f, Half.float(Half.of(1f)), 0f); assertEquals(0x3C00, Half.of(1f)); assertEquals(0x3800, Half.of(.5f))
        for (i in 0..65535) { val v = i / 65535f; val r = Half.float(Half.of(v)); assertTrue("$v $r", abs(v - r) <= maxOf(v / 2000f, 1e-6f)) }; for (i in 0..255) assertEquals(i, Math.round(Half.float(Half.of(i / 255f)) * 255)) }

    @Test fun shapeNodesMoveWhatTheySay() {
        val shapes = listOf(Shape.Line(V(10f, 10f), V(110f, 60f)), Shape.Arc(V(50f, 50f), 40f, .3f, 1.9f), Shape.Arc(V(50f, 50f), 40f, .3f, -2.5f), Shape.Ellipse(V(100f, 80f), 60f, 30f, .4f), Shape.Poly(listOf(V(0f, 0f), V(100f, 10f), V(110f, 90f), V(-5f, 80f)), true), Shape.Poly(listOf(V(0f, 0f), V(100f, 10f), V(110f, 90f)), false))
        for (s in shapes) { val n = s.nodes(); for (i in n.indices) { val to = n[i] + V(13f, -9f); val m = s.moveNode(i, to); assertTrue("$s nodo $i: ${m.nodes()}", (m.nodes()[i] - to).len < if (s is Shape.Arc && i == 1) 16f else .5f)
            // Gli altri nodi di linee, archi e poligoni restano fermi; dell'ellisse quello opposto.
            for (k in n.indices) if (k != i && (s !is Shape.Ellipse && !(s is Shape.Arc && k == 1) || k == (i + 2) % 4)) assertTrue("$s: muovendo $i si sposta $k", (m.nodes()[k] - n[k]).len < .5f) }
            val d = V(7f, 3f); s.move(d).nodes().forEachIndexed { i, v -> assertTrue((v - n[i] - d).len < .01f) }; for ((name, v) in s.variants()) assertTrue(name, v.outline().size > 1 && v.outline().all { it.x.isFinite() && it.y.isFinite() }) }
        val sq = shapes[4].variants().first { it.first == "Quadrato" }.second.nodes(); val sides = (0..3).map { (sq[(it + 1) % 4] - sq[it]).len }; assertTrue("$sides", sides.max() - sides.min() < .01f); for (i in 0..3) { val a = sq[(i + 1) % 4] - sq[i]; val b = sq[(i + 2) % 4] - sq[(i + 1) % 4]; assertEquals(0f, a.x * b.x + a.y * b.y, .5f) }
        assertEquals(5, shapes[4].variants().first { it.first == "Aggiungi un nodo" }.second.nodes().size) }

    @Test fun affineMatchesTheBox() {
        val b = TransformBox.of(IRect(20, 30, 220, 130), 600, 500); val t = b.move(V(40f, 10f)).rotate(.7f).dragCorner(2, V(400f, 380f), TMode.UNIFORM); val m = t.affine()!!; val c = listOf(V(20f, 30f), V(220f, 30f), V(220f, 130f), V(20f, 130f))
        c.forEachIndexed { i, p -> assertTrue((V(m[0] * p.x + m[2] * p.y + m[4], m[1] * p.x + m[3] * p.y + m[5]) - t.quad[i]).len < .1f) }; assertNull(b.dragCorner(0, V(90f, 90f), TMode.DISTORT).affine()); assertNull(b.startWarp().affine()) }

    @Test fun shortcutsAreUniqueAndClipsKeepGroups() {
        val k = Key.all.map { Triple(it.code, it.ctrl, it.shift) }; assertEquals(k.size, k.toSet().size); assertEquals(6, Act.quickDefaults.size)
        val d = Doc(10, 10, listOf(Layer(1, "a", arrayOfNulls(1)), Layer(2, "b", arrayOfNulls(1), group = 5), Layer(3, "c", arrayOfNulls(1), group = 5, secret = true), Layer(4, "d", arrayOfNulls(1), clip = true, group = 5)), 1, groups = listOf(Group(5, "g")))
        val c = d.clip(listOf(5))!!; val r = d.adding(c); assertEquals(7, r.layers.size); assertEquals(2, r.groups.size); assertEquals(r.layers.size + r.groups.size, (r.layers.map { it.id } + r.groups.map { it.id }).toSet().size); assertEquals(3, r.layers.count { it.group != 5 && it.group != 0 })
        assertEquals("il ritagliato sul privato esce con lui", listOf("a", "b"), d.public().layers.map { it.name }) }

    private fun tints(b: Brush, pts: List<Pt>, pen: Boolean = true) = StrokeBuilder(StrokeSpec(b, 20f, 0xFF0000FF.toInt(), 5, pen, second = 0xFFFF0000.toInt())).apply { pts.forEach { add(it) }; finish() }.out.let { o -> (0 until o.n).map { i -> o.data.copyOfRange(i * Dabs.STRIDE + 8, i * Dabs.STRIDE + 11).toList() } }

    /** Il colore secondario e quello che cambia con la penna. */
    @Test fun colorFollowsThePen() {
        val blue = listOf(0f, 0f, 1f); val rise = line { it / 40f }; assertEquals(listOf(blue), tints(plain, rise).distinct())
        val a = tints(plain.with(P.PRESS_SEC, 1f), rise); assertTrue("${a.first()}", a.first()[2] > .95f); assertTrue("${a.last()}", a.last()[0] > .9f && a.last()[2] < .1f); assertTrue("cambia a poco a poco", a.zipWithNext().all { (x, y) -> y[0] >= x[0] - .01f && y[0] - x[0] < .1f })
        val b = tints(plain.with(P.PRESS_SEC, -1f), rise); assertTrue("al contrario ${b.first()} ${b.last()}", b.first()[0] > .95f && b.last()[2] > .9f)
        val up = line(); val flat = up.map { Pt(it.x, it.y, 1f, 1.3f, 0f, it.t) }; val t = plain.with(P.TILT_SEC, 1f); assertEquals(listOf(blue), tints(t, up).distinct()); assertTrue(tints(t, flat).last()[0] > .99f); assertEquals("il dito non ha inclinazione", listOf(blue), tints(t, flat, false).distinct())
        val h = tints(plain.with(P.PRESS_HUE, 1f), up).last(); assertTrue("mezzo giro dal blu è il giallo: $h", h[0] > .95f && h[1] > .95f && h[2] < .05f)
        assertTrue("più scuro", tints(plain.with(P.PRESS_VAL, -.5f), up).last()[2] in .45f.. .55f); assertTrue("meno saturo", tints(plain.with(P.TILT_SAT, -.5f), flat).last()[0] in .45f.. .55f)
        val j = tints(plain.with(P.SEC_J, 1f), up); assertTrue("ogni timbro il suo", j.distinct().size > 20 && j.any { it[0] > .8f } && j.any { it[0] < .2f }); val k = tints(plain.with(P.SEC_S, 1f), up); assertEquals("uno per tratto", 1, k.distinct().size); assertTrue(k[0][0] > .01f)
        assertTrue(plain.with(P.TILT_SEC, .2f).twoTone); assertFalse(plain.with(P.HUE_J, .2f).twoTone); assertTrue(plain.with(P.HUE_J, .2f).lively); assertFalse(plain.lively)
    }

    /** Trasforma si aggancia alla tela e agli altri livelli. */
    @Test fun boxesAlign() {
        val other = IRect(600, 100, 800, 300); val al = Aligner(1000f, 1000f, listOf(other, IRect(0, 0, 1000, 1000)), 10f); fun box(x: Int, y: Int, w: Int = 100, h: Int = 60) = TransformBox.of(IRect(x, y, x + w, y + h), 1000, 1000)
        fun at(b: TransformBox) = b.quad[0]
        assertEquals("centro con centro", V(450f, 400f), at(al.moved(box(456, 400)))); assertEquals("bordo sinistro con quello del livello", V(600f, 400f), at(al.moved(box(593, 400)))); assertEquals("bordo in basso", V(300f, 240f), at(al.moved(box(300, 247))))
        assertEquals("troppo lontano", V(585f, 400f), at(al.moved(box(585, 400)))); assertEquals("angolo della tela", V(0f, 940f), at(al.moved(box(4, 935)))); assertEquals("il bordo cerca il centro della tela", V(500f, 700f), at(al.moved(box(494, 700))))
        val l = al.lines(al.moved(box(593, 400))); assertEquals(listOf(SnapLine(true, 600f, 100f, 460f, false)), l); assertEquals(listOf(SnapLine(true, 500f, 0f, 1000f, true)), al.lines(box(450, 400))); assertTrue(al.lines(box(585, 400)).isEmpty())
        val f = al.corner(box(300, 400), 2, V(594f, 495f), TMode.FREE); assertEquals(V(600f, 500f), f.quad[2]); assertEquals(V(300f, 400f), f.quad[0])
        val u = al.corner(box(300, 400), 2, V(594f, 576f), TMode.UNIFORM); assertEquals(600f, u.quad[2].x, .01f); assertEquals("resta in proporzione", 100 / 60f, u.width / u.height, .001f)
        val s = al.side(box(300, 400), 1, V(597f, 480f), TMode.FREE); assertEquals(600f, s.quad[1].x, .01f); assertEquals(300f, s.quad[0].x, .01f); assertEquals(60f, s.height, .01f)
        val r = box(300, 400).rotate(.3f); assertEquals("storto: il ridimensionamento resta libero", r.dragCorner(2, V(597f, 470f), TMode.FREE), al.corner(r, 2, V(597f, 470f), TMode.FREE))
        val turned = al.moved(r.move(V(250f, 0f) - V(r.quad.minOf { it.x } - 300f, 0f) + V(47f, 0f))); assertEquals("storto: conta l'ingombro", 600f, turned.quad.minOf { it.x }, .01f)
    }

    @Test fun layerExtent() {
        val d = Doc(700, 600, emptyList(), 1); fun layer(vararg p: Pair<Int, Int>, bytes: Int = 4): Layer { val t = Array(d.tileCount) { i -> val r = d.tileRect(i); ByteArray(r.w * r.h * bytes).also { b -> for ((x, y) in p) if (x in r.l until r.r && y in r.t until r.b) b[((y - r.t) * r.w + x - r.l) * bytes + bytes - 1] = 60 } }; return Layer(1, "a", Array(d.tileCount) { Tile.of(t[it]) }) }
        assertEquals(IRect(20, 30, 681, 591), d.extent(layer(20 to 300, 680 to 310, 300 to 30, 310 to 590))); assertEquals(IRect(5, 6, 6, 7), d.extent(layer(5 to 6, bytes = 8))); assertTrue(d.extent(layer()).isEmpty)
    }

    @Test fun histogramHeights() {
        val c = List(3) { IntArray(256) }; c[0][100] = 50; c[0][0] = 9000; c[1][200] = 25; val h = Histogram(c).heights(listOf(0, 1, 2)); assertEquals("il nero pieno non schiaccia il resto", 1f, h[0][25]); assertEquals(1f, h[0][0]); assertEquals("stessa scala", .5f, h[1][50]); assertTrue(h[2].all { it == 0f })
        assertEquals("da solo riempie", 1f, Histogram(c).heights(listOf(1))[0][50]); assertTrue(Histogram(List(3) { IntArray(256) }).heights(listOf(0))[0].all { it == 0f }) }

    @Test fun loneLayer() { fun l(id: Int, group: Int = 0, clip: Boolean = false, on: Boolean = true) = Layer(id, "$id", arrayOfNulls(1), group = group, clip = clip, visible = on)
        // Dal basso: 1, gruppo 10 (2, 3 ritagliato su 2, 4 spento), 5 ritagliato sul gruppo, 6.
        val d = Doc(10, 10, listOf(l(1), l(2, 10), l(3, 10, true), l(4, 10, on = false), l(5, clip = true), l(6)), 1, groups = listOf(Group(10, "g")))
        fun on(id: Int) = d.seeing(d.lone(id)).eyes.filterValues { it }.keys
        assertEquals(setOf(1), on(1)); assertEquals("il gruppo che lo contiene resta acceso", setOf(2, 10), on(2)); assertEquals("anche chi lo ritaglia", setOf(3, 2, 10), on(3)); assertEquals("dentro il gruppo non cambia niente", setOf(2, 3, 10), on(10)); assertEquals("ritagliato su un gruppo", setOf(5, 10, 2, 3), on(5)); assertEquals("uno spento si accende", setOf(4, 10), on(4))
        val back = d.seeing(d.lone(3)).seeing(d.eyes); assertEquals(d.eyes, back.eyes); assertTrue(d.lone(99).isEmpty()); assertSame("chi non cambia resta lo stesso", d.layers[0], d.seeing(d.lone(1)).layers[0]) }

    @Test fun letterTuningFollowsItsLetters() { val s = TextSpec("AVE", kern = mapOf(0 to .2f), rise = mapOf(2 to .5f)); assertSame(s, s.typed("AVE"))
        assertEquals("scrivendo prima si spostano", mapOf(2 to .2f) to mapOf(4 to .5f), s.typed("O AVE").let { it.kern to it.rise }); assertEquals("in mezzo solo chi viene dopo", mapOf(0 to .2f) to mapOf(3 to .5f), s.typed("AVVE").let { it.kern to it.rise })
        assertEquals("tolta la lettera sparisce il ritocco", emptyMap<Int, Float>() to mapOf(1 to .5f), s.typed("VE").let { it.kern to it.rise }); assertTrue(s.typed("").let { it.kern.isEmpty() && it.rise.isEmpty() })
        assertEquals(mapOf(0 to .3f, 1 to .3f), TextSpec("AB").raised(0..1, .3f).rise); assertTrue("a zero non resta niente", TextSpec("AB").raised(0..1, .3f).raised(0..1, 0f).rise.isEmpty()); assertEquals(setOf(1), TextSpec("AB").kerned(1..9, .3f).kern.keys)
        assertEquals(listOf(400, 700, 300), listOf(TextSpec("a"), TextSpec("a", bold = true), TextSpec("a", bold = true, weight = 300)).map { it.heft }) }
}
