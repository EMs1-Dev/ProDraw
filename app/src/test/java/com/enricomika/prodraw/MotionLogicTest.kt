package com.enricomika.prodraw

import com.enricomika.prodraw.engine.*
import com.enricomika.prodraw.io.Ebml
import com.enricomika.prodraw.io.Lapse
import com.enricomika.prodraw.io.LapseQuality
import com.enricomika.prodraw.io.WebM
import com.enricomika.prodraw.io.LapseReader
import com.enricomika.prodraw.io.Palettes
import kotlin.math.PI
import kotlin.math.abs
import org.junit.Assert.*
import org.junit.Test

class MotionLogicTest {
    private fun doc(n: Int, a: Anim? = Anim()) = Doc.blank(300, 300).let { d -> d.copy(layers = (1..n).map { Layer(it, "L$it", arrayOfNulls(d.tileCount)) }, activeId = 1, anim = a) }

    @Test fun framesFollowGroupsAndClips() {
        var d = doc(5).grouped(listOf(2, 3), "G"); d = d.update(5) { it.copy(clip = true) }
        assertEquals(listOf(listOf(1), listOf(2, 3), listOf(4, 5)), d.frames.map { f -> f.leaves().map { it.id } }); assertEquals(1, d.copy(activeId = 3).frameIndex)
        val m = d.copy(activeId = 2).movingFrame(1); assertEquals(listOf(1, 4, 5, 2, 3), m.layers.map { it.id }); assertEquals(d.layers.map { it.id }, m.movingFrame(-1).layers.map { it.id }); assertSame(d, d.movingFrame(-1))
        val n = d.copy(activeId = 2).addingFrame(); assertEquals(listOf(1, 2, 3, 7, 4, 5), n.layers.map { it.id }); assertEquals(2, n.frameIndex)
        val c = d.copy(activeId = 3, anim = Anim(hold = mapOf(d.frames[1].id to 4))).duplicatingFrame(); assertEquals(4, c.frames.size); assertEquals(2, c.frameIndex); assertEquals(2, c.frames[2].leaves().size); assertEquals(4, c.anim!!.hold[c.frames[2].id]); assertEquals(c.layers.size, c.layers.map { it.id }.toSet().size)
    }

    @Test fun playbackOrder() {
        val d = doc(4); assertEquals(listOf(0, 1, 2, 3), d.sequence()); assertEquals(listOf(0, 1, 2, 3, 2, 1), d.copy(anim = Anim(loop = Loop.PINGPONG)).sequence())
        assertEquals(listOf(1, 2), d.copy(anim = Anim(back = true, front = true)).sequence()); assertEquals(listOf(0, 0, 0, 1, 3), d.update(3) { it.copy(visible = false) }.copy(anim = Anim(hold = mapOf(1 to 2))).sequence())
    }

    @Test fun lapsePlanLastsWhatItShould() {
        assertEquals(240, LapseReader.plan(9, 30, 30, 8).size); assertEquals(900, LapseReader.plan(5000, 30, 30, 8).size)
        val a = LapseReader.plan(5000, 30, 30); assertEquals(900, a.size); assertEquals(0, a[0]); assertEquals(4999, a.last()); assertTrue(a.zipWithNext().all { (x, y) -> y >= x }); assertEquals(145, LapseReader.plan(100, 30, 30).size); assertEquals(5045, LapseReader.plan(5000, 30, 0).size); assertTrue(LapseReader.plan(0, 30, 30).isEmpty())
        for ((w, h) in listOf(5520 to 3704, 2048 to 2048, 300 to 401, 8192 to 100)) { val (x, y) = Lapse.size(w, h); assertTrue(x % 2 == 0 && y % 2 == 0 && x <= 1920 && y <= 1920 && x * y <= 1920 * 1080); assertTrue(abs(x.toFloat() / y / (w.toFloat() / h) - 1) < .05f || h == 100) }
    }

    @Test fun lapseQualityChangesTheSize() { assertEquals(1280 to 720, Lapse.size(3840, 2160, LapseQuality.LIGHT)); assertEquals(3840 to 2160, Lapse.size(5120, 2880, LapseQuality.BEST)); assertEquals("un disegno piccolo non si ingrandisce", 300 to 400, Lapse.size(300, 401, LapseQuality.BEST)) }

    @Test fun matroskaNumbers() { assertArrayEquals(byteArrayOf(0x81.toByte()), Ebml.size(1)); assertArrayEquals("127 è riservato", byteArrayOf(0x40, 127), Ebml.size(127)); assertArrayEquals(byteArrayOf(0x1A, 0x45, 0xDF.toByte(), 0xA3.toByte()), Ebml.id(0x1A45DFA3)); assertArrayEquals(byteArrayOf(0), Ebml.int(0)); assertEquals(8, Ebml.long(5).size); assertEquals(0x4000, Ebml.size(16383).size.let { if (it == 3) 0x4000 else 0 }) }

    @Test fun coloursReachTheHoles() { val p = IntArray(64 * 32); for (y in 0 until 32) for (x in 0 until 20) p[y * 64 + x] = 0xFFFF0000.toInt(); WebM.bleed(p, 64, 32); assertEquals(0xFFFF0000.toInt(), p[0]); assertEquals("trasparente, ma rosso", 0x00FF0000, p[21]); assertEquals(0x00FF0000, p[63]) }

    @Test fun ditherCanBeOff() { val w = 64; val px = IntArray(w * w) { (255 shl 24) or ((it % w) * 4 shl 16) or ((it / w) * 4 shl 8) or ((it * 7) % 256) }; for (i in 0 until 400) px[i * 8] = 0xFF806040.toInt()
        fun picks(d: Boolean) = Palettes.quantize(px, w, w, d).second.let { q -> (0 until 400).map { q[it * 8] }.distinct().size }
        assertEquals("stesso colore, stesso posto", 1, picks(false)); assertTrue(picks(true) > 1) }

    @Test fun fewColoursStayExact() { val px = IntArray(100) { if (it == 0) 0 else (255 shl 24) or (it % 7 * 1000) }; val (pal, i) = Palettes.quantize(px, 10, 10); assertEquals(-1, i[0].toInt()); for (k in 1 until 100) assertEquals(px[k] and 0xFFFFFF, pal[i[k].toInt() and 255]) }

    @Test fun solidsAreWellFormed() {
        for (s in Solids.entries) { val m = s.mesh(); val d = m.data; var flip = 0; var mirror = 0
            for (v in d.indices step 8) { assertTrue("$s uv", d[v + 6] in 0f..1f && d[v + 7] in 0f..1f); val l = d[v + 3] * d[v + 3] + d[v + 4] * d[v + 4] + d[v + 5] * d[v + 5]; assertTrue("$s normale $l", abs(l - 1) < .02f) }
            for (t in m.idx.indices step 3) { val (a, b, c) = (0..2).map { m.idx[t + it] * 8 }; val n = Mesh.cross(d[b] - d[a], d[b + 1] - d[a + 1], d[b + 2] - d[a + 2], d[c] - d[a], d[c + 1] - d[a + 1], d[c + 2] - d[a + 2])
                if (n[0] * (d[a + 3] + d[b + 3] + d[c + 3]) + n[1] * (d[a + 4] + d[b + 4] + d[c + 4]) + n[2] * (d[a + 5] + d[b + 5] + d[c + 5]) <= 0) flip++
                if ((d[b + 6] - d[a + 6]) * (d[c + 7] - d[a + 7]) - (d[c + 6] - d[a + 6]) * (d[b + 7] - d[a + 7]) >= 0) mirror++ }
            assertTrue("$s: $flip facce al contrario su ${m.triangles}", flip <= m.triangles / 200); assertTrue("$s: $mirror specchiate su ${m.triangles}", mirror <= m.triangles / 200) }
    }

    @Test fun modelsWithoutCoordinatesGetTheirOwn() {
        val m = Solids.CUBE.mesh(); val pos = FloatArray(m.idx.size * 3) { m.data[m.idx[it / 3] * 8 + it % 3] }; val r = Mesh.of(pos, null, null); assertEquals(m.triangles, r.triangles)
        // Nessun punto della texture appartiene a due facce, e gli spigoli restano vivi.
        val n = 200; val own = IntArray(n * n); val d = r.data; var used = 0
        for (y in 0 until n) for (x in 0 until n) { val u = (x + .5f) / n; val v = (y + .5f) / n; for (t in r.idx.indices step 3) { val (a, b, c) = (0..2).map { r.idx[t + it] * 8 + 6 }; val s = { i: Int, j: Int -> (d[j] - d[i]) * (v - d[i + 1]) - (d[j + 1] - d[i + 1]) * (u - d[i]) }; val p = s(a, b); val q = s(b, c); val w = s(c, a); if (p > 1e-7 && q > 1e-7 && w > 1e-7 || p < -1e-7 && q < -1e-7 && w < -1e-7) own[y * n + x]++ }; if (own[y * n + x] > 0) used++; assertTrue("sovrapposte", own[y * n + x] < 2) }
        assertTrue("texture usata al ${used * 100 / n / n}%", used > n * n * .5); for (v in d.indices step 8) assertTrue(listOf(d[v + 3], d[v + 4], d[v + 5]).count { abs(it) > .99f } == 1)
        assertTrue(r.borders().isNotEmpty())
    }

    @Test fun cameraAndHitAgree() {
        val m = Solids.SPHERE.mesh(); val c = Cam(0f, 0f); val front = c.hit(m, 500f, 400f, 1000, 800)!!; assertNull(c.hit(m, 10f, 10f, 1000, 800)); val right = c.hit(m, 560f, 400f, 1000, 800)!!; assertTrue("a destra cresce u", right.x > front.x); assertTrue("in basso cresce v", c.hit(m, 500f, 460f, 1000, 800)!!.y > front.y)
        // Trascinando a destra il punto davanti si sposta a destra.
        val p = c.copy(yaw = .2f).project(m, 1000, 800); val q = c.project(m, 1000, 800); val i = (0 until m.count).minBy { q[it * 3 + 2] }; assertTrue(p[i * 3] > q[i * 3]); val t = c.copy(pitch = .2f).project(m, 1000, 800); assertTrue(t[i * 3 + 1] > q[i * 3 + 1]); assertEquals(PI.toFloat(), PI.toFloat(), 0f)
    }

    // ---- USD ----

    /** Scrive un file binario USD come lo descrive la specifica, con blocchi LZ4 fatti solo di testo in chiaro. */
    private class CrateWriter { val o = java.io.ByteArrayOutputStream(); val tokens = arrayListOf(""); fun tok(s: String): Int { val i = tokens.indexOf(s); if (i >= 0) return i; tokens += s; return tokens.lastIndex }
        fun le(n: Int, f: java.nio.ByteBuffer.() -> Unit) = java.nio.ByteBuffer.allocate(n).order(java.nio.ByteOrder.LITTLE_ENDIAN).apply(f).array()
        fun lz(b: ByteArray): ByteArray { val r = java.io.ByteArrayOutputStream(); r.write(0); var n = b.size; if (n < 15) r.write(n shl 4) else { r.write(0xF0); n -= 15; while (n >= 255) { r.write(255); n -= 255 }; r.write(n) }; r.write(b); return r.toByteArray() }
        fun ints(a: IntArray): ByteArray { val d = IntArray(a.size) { a[it] - if (it > 0) a[it - 1] else 0 }; val c = d.groupBy { it }.maxByOrNull { it.value.size }?.key ?: 0; val codes = ByteArray((a.size * 2 + 7) / 8); val v = java.io.ByteArrayOutputStream()
            d.forEachIndexed { i, x -> val k = if (x == c) 0 else if (x in -128..127) 1 else if (x in -32768..32767) 2 else 3; codes[i / 4] = (codes[i / 4].toInt() or (k shl (i % 4 * 2))).toByte(); if (k == 1) v.write(x) else if (k == 2) v.write(le(2) { putShort(x.toShort()) }) else if (k == 3) v.write(le(4) { putInt(x) }) }
            val z = lz(le(4) { putInt(c) } + codes + v.toByteArray()); return le(8) { putLong(z.size.toLong()) } + z }
        fun at(b: ByteArray): Long { val p = o.size().toLong(); o.write(b); return p }
        fun rep(type: Int, payload: Long, array: Boolean = false, inline: Boolean = false, packed: Boolean = false) = (if (array) 1L shl 63 else 0) or (if (inline) 1L shl 62 else 0) or (if (packed) 1L shl 61 else 0) or (type.toLong() shl 48) or payload
        fun token(s: String) = rep(11, tok(s).toLong(), inline = true)
        fun floats(type: Int, comps: Int, vararg f: Float) = rep(type, at(le(8 + f.size * 4) { putLong((f.size / comps).toLong()); f.forEach { putFloat(it) } }), array = true)
        fun intArray(a: IntArray) = if (a.size >= 16) rep(3, at(le(8) { putLong(a.size.toLong()) } + ints(a)), array = true, packed = true) else rep(3, at(le(8 + a.size * 4) { putLong(a.size.toLong()); a.forEach { putInt(it) } }), array = true)
        fun words(vararg s: String) = rep(11, at(le(8 + s.size * 4) { putLong(s.size.toLong()); s.forEach { putInt(tok(it)) } }), array = true)

        /** [specs]: percorso (con il punto per le proprietà), tipo e campi. */
        fun finish(specs: List<Triple<String, Int, Map<String, Long>>>, extra: List<String> = emptyList()): ByteArray { val all = specs.map { it.first }; val fields = ArrayList<Pair<Int, Long>>(); val sets = ArrayList<Int>(); val start = IntArray(specs.size)
            specs.forEachIndexed { i, (_, _, f) -> start[i] = sets.size; for ((k, v) in f) { sets += fields.size; fields += tok(k) to v }; sets += -1 }
            // L'albero dei percorsi: prima i figli, poi i fratelli.
            val pi = ArrayList<Int>(); val et = ArrayList<Int>(); val ju = ArrayList<Int>()
            fun kids(p: String) = all.filter { it != "/" && (if ('.' in it) it.substringBeforeLast('.') else it.substringBeforeLast('/').ifEmpty { "/" }) == p }
            fun put(p: String, last: Boolean) { val me = pi.size; pi += all.indexOf(p); val prop = '.' in p; et += if (p == "/") 0 else tok(p.substringAfterLast(if (prop) '.' else '/')) * if (prop) -1 else 1; ju += 0; val k = kids(p); k.forEachIndexed { i, x -> put(x, i == k.lastIndex) }; ju[me] = if (k.isEmpty()) (if (last) -2 else 0) else if (last) -1 else pi.size - me }
            put("/", true); val body = LinkedHashMap<String, Pair<Int, Int>>(); fun section(n: String, vararg b: ByteArray) { val p = o.size(); b.forEach { o.write(it) }; body[n] = p to o.size() - p }; fun n(x: Int) = le(8) { putLong(x.toLong()) }
            val text = tokens.joinToString("") { it + "\u0000" }.toByteArray(); val z = lz(text); section("TOKENS", n(tokens.size), n(text.size), n(z.size), z); section("STRINGS", n(0))
            val reps = lz(le(fields.size * 8) { fields.forEach { putLong(it.second) } }); section("FIELDS", n(fields.size), ints(IntArray(fields.size) { fields[it].first }), n(reps.size), reps); section("FIELDSETS", n(sets.size), ints(sets.toIntArray()))
            section("PATHS", n(all.size), n(pi.size), ints(pi.toIntArray()), ints(et.toIntArray()), ints(ju.toIntArray())); section("SPECS", n(specs.size), ints(IntArray(specs.size) { it }), ints(start), ints(IntArray(specs.size) { specs[it].second }))
            val toc = o.size(); o.write(n(body.size)); for ((k, v) in body) { o.write(k.toByteArray().copyOf(16)); o.write(n(v.first)); o.write(n(v.second)) }; val r = o.toByteArray(); "PXR-USDC".toByteArray().copyInto(r); r[9] = 8; le(8) { putLong(toc.toLong()) }.copyInto(r, 16); return r }
        init { o.write(ByteArray(88)) } }

    @Test fun binaryUsdIsRead() { val w = CrateWriter(); val n = 40; val counts = IntArray(n) { 3 }; val index = IntArray(n * 3) { (it * 7919) % 100000 - if (it % 5 == 0) 300 else 0 }
        val def = w.rep(42, 0, inline = true); val yes = w.rep(1, 0, inline = true); val target = w.at(byteArrayOf(3) + w.le(12) { putLong(1); putInt(5) }) // un elenco esplicito con un percorso
        val specs = listOf(Triple("/", 7, mapOf("upAxis" to w.token("Z"))), Triple("/A", 6, mapOf("specifier" to def, "typeName" to w.token("Xform"))), Triple("/A/M", 6, mapOf("specifier" to def, "typeName" to w.token("Mesh"))),
            Triple("/A.xformOp:translate", 1, mapOf("typeName" to w.token("double3"), "default" to w.rep(23, 1L or (2L shl 8) or (0xFDL shl 16), inline = true))), Triple("/A.xformOpOrder", 1, mapOf("default" to w.words("xformOp:translate", "!invert!xformOp:pivot"))), Triple("/A/Rosso", 6, mapOf("specifier" to def, "typeName" to w.token("Material"))),
            Triple("/A/M.points", 1, mapOf("default" to w.floats(24, 3, 1f, 2f, 3f, 4.5f, 5f, 6f))), Triple("/A/M.faceVertexCounts", 1, mapOf("default" to w.intArray(counts))), Triple("/A/M.faceVertexIndices", 1, mapOf("default" to w.intArray(index))),
            Triple("/A/M.primvars:st", 1, mapOf("interpolation" to w.token("faceVarying"), "default" to w.floats(20, 2, .25f, .5f))), Triple("/A/M.material:binding", 8, mapOf("targetPaths" to w.rep(34, target))),
            Triple("/A/Rosso.inputs:roughness", 1, mapOf("default" to w.rep(8, java.lang.Float.floatToRawIntBits(.35f).toLong(), inline = true))), Triple("/A/Via", 6, mapOf("specifier" to def, "active" to yes)))
        lateinit var file: ByteArray; val u = com.enricomika.prodraw.io.Usd.read(w.finish(specs).also { file = it }); assertTrue(u.zUp); val m = u.prims.getValue("/A/M"); assertEquals("Mesh", m.type); assertArrayEquals(floatArrayOf(1f, 2f, 3f, 4.5f, 5f, 6f), m.floats("points"), 0f)
        assertArrayEquals(counts, m.ints("faceVertexCounts")); assertArrayEquals(index, m.ints("faceVertexIndices")); assertEquals("faceVarying", m.interp["primvars:st"]); assertEquals(2, m.width["primvars:st"]); assertEquals(listOf("/A/Rosso"), m.links["material:binding"])
        val a = u.prims.getValue("/A"); assertArrayEquals(floatArrayOf(1f, 2f, -3f), a.floats("xformOp:translate"), 0f); assertEquals(listOf("xformOp:translate", "!invert!xformOp:pivot"), a.words("xformOpOrder")); assertEquals(.35f, u.prims.getValue("/A/Rosso").floats("inputs:roughness")!![0], 0f)
        assertEquals(false, u.prims.getValue("/A/Via").active); assertEquals(setOf("/A/M", "/A/Rosso", "/A/Via"), u.children.getValue("/A").map { it.path }.toSet())
        assertTrue(runCatching { com.enricomika.prodraw.io.Usd.read(file.copyOf(400)) }.isFailure) }

    @Test fun lz4CopiesOverlap() { // "ab" ripetuto con una copia che si sovrappone a se stessa, poi testo in chiaro
        val b = byteArrayOf(0, 0x26, 'a'.code.toByte(), 'b'.code.toByte(), 2, 0, 0x10, 'c'.code.toByte()); assertEquals("ababababababc", String(com.enricomika.prodraw.io.Usd.unpack(b, 0, b.size, 13))); assertEquals(1f, com.enricomika.prodraw.io.Usd.half(0x3C00), 0f); assertEquals(-.5f, com.enricomika.prodraw.io.Usd.half(0xB800), 0f) }

    @Test fun textUsdIsRead() { val t = """#usda 1.0
        (
            defaultPrim = "Casa" # commento
            upAxis = "Y"
            customLayerData = { string creator = "x { y" }
        )
        def Xform "Casa" ( kind = "component"
            prepend apiSchemas = ["A", "B"] )
        {
            float3 xformOp:rotateXYZ.timeSamples = { 0: (10, 20, 30), 1: (40, 50, 60), }
            uniform token[] xformOpOrder = ["xformOp:rotateXYZ"]
            quatf xformOp:orient = (1, 0, 0, .5)
            def Mesh "Muro" (active = false) { int[] faceVertexCounts = [3]
                point3f[] points = [(0, 0, 0), (1.5e0, 0, 0), (0, 1, 0)]
                texCoord2f[] primvars:st = [(0, 0), (1, 0), (0, 1)] (
                    interpolation = "varying"
                )
                rel material:binding = </Casa/Colore>
                token visibility = "inherited" }
            over "Porta" { }
            def Shader "S" { color3f inputs:diffuseColor.connect = </Casa/T.outputs:rgb>
                asset inputs:file = @a/b [1].png@
                float inputs:roughness = .25 }
        }"""
        val u = com.enricomika.prodraw.io.Usd.read(t.toByteArray()); assertEquals(false, u.zUp); val c = u.prims.getValue("/Casa"); assertEquals("Xform", c.type); assertArrayEquals(floatArrayOf(10f, 20f, 30f), c.floats("xformOp:rotateXYZ"), 0f); assertArrayEquals(floatArrayOf(0f, 0f, .5f, 1f), c.floats("xformOp:orient"), 0f)
        val m = u.prims.getValue("/Casa/Muro"); assertEquals(false, m.active); assertEquals(9, m.floats("points")!!.size); assertEquals("varying", m.interp["primvars:st"]); assertEquals(2, m.width["primvars:st"]); assertEquals(listOf("/Casa/Colore"), m.links["material:binding"]); assertEquals(false, u.prims.getValue("/Casa/Porta").def)
        val s = u.prims.getValue("/Casa/S"); assertEquals(listOf("/Casa/T.outputs:rgb"), s.links["inputs:diffuseColor"]); assertEquals("a/b [1].png", s.word("inputs:file")); assertEquals(.25f, s.floats("inputs:roughness")!![0], 0f) }
}
