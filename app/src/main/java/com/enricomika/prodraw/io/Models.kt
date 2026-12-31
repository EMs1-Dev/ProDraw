package com.enricomika.prodraw.io

import com.enricomika.prodraw.tr
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import com.enricomika.prodraw.engine.Mesh
import com.enricomika.prodraw.engine.Morph
import com.enricomika.prodraw.engine.Piece
import com.enricomika.prodraw.engine.Rig
import com.enricomika.prodraw.engine.Take
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.StringTokenizer
import java.util.zip.DeflaterOutputStream
import java.util.zip.InflaterInputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt
import org.json.JSONArray
import org.json.JSONObject

/** L'aspetto di una parte: quanto è grande la sua texture e, da preparare solo quando servono, i colori (nulli se non ne aveva) e il materiale. */
class Skin(val name: String, val side: Int, val paint: () -> Bitmap?, val finish: () -> Finish)

/** Modello letto da un file. */
class Imported(val mesh: Mesh, val skins: List<Skin>, val notes: List<String>) { val paint get() = skins[0].paint(); val finish get() = skins[0].finish() }

/** Una scelta che il file lascia aperta: [key] la identifica, [chosen] è quella proposta. */
class Variants(val key: String, val name: String, val options: List<String>, val chosen: String)

/** Quanto la superficie è metallica e ruvida, da 0 a 1. [map]: punto per punto, metallo nel rosso e ruvidità nel verde. */
class Finish(val metal: Float = 0f, val rough: Float = ROUGH, val map: Bitmap? = null) { companion object { const val ROUGH = .6f } }

/** Lettura e scrittura dei modelli: OBJ (anche in uno ZIP con materiali e immagini), glTF, GLB e USDZ. */
object Models {
    private const val MAX = 500_000
    /** Triangoli sciolti di un materiale. */
    private class Part(val mat: Int, var name: String = "") { var tag = IntArray(0); var tagged = false; var pos = FloatArray(4096); var nrm = FloatArray(4096); var uv = FloatArray(4096); var n = 0; var hasN = true; var hasT = true
        fun add(x: Float, y: Float, z: Float, a: Float, b: Float, c: Float, u: Float, v: Float) { if ((n + 1) * 3 > pos.size) { pos = pos.copyOf(pos.size * 2); nrm = nrm.copyOf(pos.size); uv = uv.copyOf(pos.size) }
            pos[n * 3] = x; pos[n * 3 + 1] = y; pos[n * 3 + 2] = z; nrm[n * 3] = a; nrm[n * 3 + 1] = b; nrm[n * 3 + 2] = c; uv[n * 2] = u; uv[n * 2 + 1] = v; if (tagged) { if (n >= tag.size) tag = tag.copyOf(max(4096, n * 2)); tag[n] = next }; n++; check(n <= MAX * 3) { tr("Modello troppo complesso: al massimo mezzo milione di triangoli") } }
        /** Il vertice del file a cui si riferisce il prossimo [add]. */
        var next = 0; set(v) { field = v; tagged = true } }
    /** Un vertice portato al suo posto, con la normale. */
    private fun Part.place(m: DoubleArray, c: DoubleArray, pos: FloatArray, nrm: FloatArray?, v: Int, u: Float, w: Float, i: Int = v) { val x = pos[v * 3]; val y = pos[v * 3 + 1]; val z = pos[v * 3 + 2]; val on = nrm != null && i >= 0; val a = if (on) nrm!![i * 3] else 0f; val b = if (on) nrm!![i * 3 + 1] else 0f; val d = if (on) nrm!![i * 3 + 2] else 0f
        val nx = c[0] * a + c[3] * b + c[6] * d; val ny = c[1] * a + c[4] * b + c[7] * d; val nz = c[2] * a + c[5] * b + c[8] * d; val l = Math.sqrt(nx * nx + ny * ny + nz * nz).takeIf { it > 0 } ?: 1.0
        add((m[0] * x + m[4] * y + m[8] * z + m[12]).toFloat(), (m[1] * x + m[5] * y + m[9] * z + m[13]).toFloat(), (m[2] * x + m[6] * y + m[10] * z + m[14]).toFloat(), (nx / l).toFloat(), (ny / l).toFloat(), (nz / l).toFloat(), u, w) }
    /** Un canale (0 rosso, 1 verde, 2 blu) di un'immagine. */
    private class Chan(val image: ByteArray, val of: Int)
    private class Mat(val color: Int?, val image: ByteArray?, val metal: Float? = null, val rough: Float? = null, val metalMap: Chan? = null, val roughMap: Chan? = null, val relief: ByteArray? = null, val shade: ByteArray? = null) { val shiny get() = metal != null || rough != null || metalMap != null || roughMap != null }
    private val KINDS = setOf("obj", "gltf", "glb", "usd", "usda", "usdc", "usdz")

    fun isModel(name: String, b: ByteArray, n: Int): Boolean { val x = name.substringAfterLast('.').lowercase(); return x in setOf("obj", "gltf", "glb", "usdz", "usdc", "usda", "usd", "stl", "fbx") || n >= 4 && String(b, 0, 4, Charsets.ISO_8859_1) == "glTF" }

    /** Vero se l'archivio contiene un modello e non un disegno. */
    fun inZip(names: Collection<String>) = names.any { it.substringAfterLast('.').lowercase() in KINDS }

    /** I file di un archivio, saltando quelli che non servono. */
    fun unzip(b: ByteArray): Map<String, ByteArray> { val o = LinkedHashMap<String, ByteArray>(); var total = 0L; ZipInputStream(ByteArrayInputStream(b)).use { z -> while (true) { val e = z.nextEntry ?: break; if (e.isDirectory) continue; if (e.name.substringAfterLast('.').lowercase() !in KINDS + setOf("mtl", "bin", "png", "jpg", "jpeg", "webp")) continue
        val s = ByteArrayOutputStream(); val k = ByteArray(1 shl 16); while (true) { val n = z.read(k); if (n < 0) break; total += n; check(total < 400L shl 20) { tr("Archivio troppo grande") }; s.write(k, 0, n) }; o[e.name] = s.toByteArray() } }; return o }

    /** Le varianti fra cui si può scegliere prima di aprire un modello. */
    fun variants(b: ByteArray): List<Variants> = runCatching { val usd = if (Usd.isUsd(b)) listOf(b) else if (b.size > 4 && String(b, 0, 2, Charsets.ISO_8859_1) == "PK") unzip(b).values.filter { Usd.isUsd(it) } else emptyList()
        usd.take(1).flatMap { u -> Usd.read(u).choices.map { Variants("${it.where}{${it.name}=", it.name, it.options, it.chosen) } } }.getOrDefault(emptyList())

    /** [side]: lato massimo delle texture. [pick]: le varianti scelte. */
    fun read(name: String, b: ByteArray, side: Int, pick: Map<String, String> = emptyMap()): Imported {
        val sig = if (b.size >= 4) String(b, 0, 4, Charsets.ISO_8859_1) else ""; val ext = name.substringAfterLast('.').lowercase()
        if (ext == "fbx") error(tr("I file FBX non si possono leggere: esporta il modello come OBJ o GLB"))
        if (sig == "glTF") return gltf(b, emptyMap(), side)
        if (Usd.isUsd(b)) return usd(b, emptyMap(), side, pick)
        if (sig.startsWith("PK")) { val f = unzip(b); val all = f.keys.filter { it.substringAfterLast('.').lowercase() in KINDS }
            if (all.any { it.substringAfterLast('.').lowercase().startsWith("usd") }) return usdz(all, f, side, pick)
            val k = all.maxByOrNull { f.getValue(it).size } ?: error(tr("Nell'archivio non c'è un modello OBJ, glTF, GLB o USD"))
            return if (k.lowercase().endsWith("obj")) obj(f.getValue(k), f, side) else gltf(f.getValue(k), f, side) }
        return when { ext == "gltf" || sig.trimStart().startsWith("{") -> gltf(b, emptyMap(), side); ext == "stl" -> stl(b); else -> obj(b, emptyMap(), side) }
    }

    private fun find(f: Map<String, ByteArray>, name: String): ByteArray? { val n = name.replace('\\', '/').substringAfterLast('/').lowercase(); return f.entries.firstOrNull { it.key.substringAfterLast('/').lowercase() == n }?.value }
    private fun rgb(r: Double, g: Double, b: Double) = (255 shl 24) or ((r * 255 + .5).toInt().coerceIn(0, 255) shl 16) or ((g * 255 + .5).toInt().coerceIn(0, 255) shl 8) or (b * 255 + .5).toInt().coerceIn(0, 255)
    private fun gamma(v: Double) = if (v <= .0031308) v * 12.92 else 1.055 * Math.pow(v, 1 / 2.4) - .055

    // ---- OBJ ----

    private class Floats { var a = FloatArray(4096); var n = 0; fun add(v: Float) { if (n == a.size) a = a.copyOf(n * 2); a[n++] = v } }

    private fun obj(b: ByteArray, files: Map<String, ByteArray>, side: Int): Imported {
        val v = Floats(); val t = Floats(); val nn = Floats(); val parts = LinkedHashMap<String, Part>(); var cur: Part? = null; var mats = HashMap<String, Mat>()
        ByteArrayInputStream(b).bufferedReader().use { r -> while (true) { var l = r.readLine() ?: break; while (l.endsWith("\\")) l = l.dropLast(1) + " " + (r.readLine() ?: ""); val s = StringTokenizer(l); if (!s.hasMoreTokens()) continue
            when (s.nextToken()) {
                "v" -> repeat(3) { v.add(s.nextToken().toFloat()) }
                "vt" -> { t.add(s.nextToken().toFloat()); t.add(if (s.hasMoreTokens()) s.nextToken().toFloat() else 0f) }
                "vn" -> repeat(3) { nn.add(s.nextToken().toFloat()) }
                "usemtl" -> { val m = l.substringAfter("usemtl").trim(); cur = parts.getOrPut(m) { Part(parts.size, m) } }
                "mtllib" -> find(files, l.substringAfter("mtllib").trim())?.let { mats.putAll(mtl(String(it), files)) }
                "f" -> { val p = cur ?: parts.getOrPut("") { Part(parts.size) }.also { cur = it }; val c = ArrayList<IntArray>(4)
                    while (s.hasMoreTokens()) { val q = s.nextToken().split('/'); fun ix(k: Int, n: Int): Int { val x = q.getOrNull(k)?.toIntOrNull() ?: return -1; return if (x < 0) n + x else x - 1 }; c += intArrayOf(ix(0, v.n / 3), ix(1, t.n / 2), ix(2, nn.n / 3)) }
                    for (k in 1 until c.size - 1) for (q in arrayOf(c[0], c[k], c[k + 1])) { val i = q[0] * 3; check(i >= 0 && i + 2 < v.n) { tr("File OBJ danneggiato") }; val j = q[1]; val m = q[2]; val ht = j >= 0 && j * 2 + 1 < t.n; val hn = m >= 0 && m * 3 + 2 < nn.n; if (!ht) p.hasT = false; if (!hn) p.hasN = false
                        p.add(v.a[i], v.a[i + 1], v.a[i + 2], if (hn) nn.a[m * 3] else 0f, if (hn) nn.a[m * 3 + 1] else 0f, if (hn) nn.a[m * 3 + 2] else 0f, if (ht) t.a[j * 2] else 0f, if (ht) 1 - t.a[j * 2 + 1] else 0f) } } } } }
        return join(parts.values.filter { it.n > 0 }, parts.entries.associate { it.value.mat to mats[it.key] }, side, emptyList())
    }

    private fun mtl(s: String, files: Map<String, ByteArray>): Map<String, Mat> { val o = HashMap<String, Mat>(); var name = ""; var color: Int? = null; var img: ByteArray? = null; var me: Float? = null; var ro: Float? = null; var mm: ByteArray? = null; var rm: ByteArray? = null; var nm: ByteArray? = null
        fun end() { if (name.isNotEmpty()) o[name] = Mat(color, img, me, ro, mm?.let { Chan(it, 0) }, rm?.let { Chan(it, 0) }, nm) }
        fun map(l: String, k: String) = find(files, l.trim().substringAfter(k).trim()) ?: find(files, l.trim().substringAfterLast(' '))
        for (l in s.lines()) { val w = l.trim().split(Regex("\\s+")); when (w[0]) { "newmtl" -> { end(); name = l.substringAfter("newmtl").trim(); color = null; img = null; me = null; ro = null; mm = null; rm = null; nm = null }; "norm", "map_Kn" -> nm = map(l, w[0]); "Kd" -> if (w.size > 3) color = rgb(w[1].toDoubleOrNull() ?: .8, w[2].toDoubleOrNull() ?: .8, w[3].toDoubleOrNull() ?: .8); "map_Kd" -> img = map(l, "map_Kd"); "Pm" -> me = w.getOrNull(1)?.toFloatOrNull(); "Pr" -> ro = w.getOrNull(1)?.toFloatOrNull(); "map_Pm" -> mm = map(l, "map_Pm"); "map_Pr" -> rm = map(l, "map_Pr") } }; end(); return o }

    // ---- STL: solo forma, le coordinate si calcolano ----

    private fun stl(b: ByteArray): Imported { val p = Part(0); p.hasN = false; p.hasT = false; val q = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN)
        if (b.size >= 84 && 84L + q.getInt(80).toLong() * 50 == b.size.toLong()) for (i in 0 until q.getInt(80)) for (k in 1..3) { val a = 84 + i * 50 + k * 12; p.add(q.getFloat(a), q.getFloat(a + 8), -q.getFloat(a + 4), 0f, 0f, 0f, 0f, 0f) }
        else for (l in String(b).lineSequence()) { val w = l.trim(); if (w.startsWith("vertex")) { val s = StringTokenizer(w); s.nextToken(); val x = s.nextToken().toFloat(); val y = s.nextToken().toFloat(); val z = s.nextToken().toFloat(); p.add(x, z, -y, 0f, 0f, 0f, 0f, 0f) } }
        return join(listOf(p), emptyMap(), 0, emptyList()) }

    // ---- glTF ----

    private fun gltf(b: ByteArray, files: Map<String, ByteArray>, side: Int): Imported {
        var js = b; var bin: ByteArray? = null
        if (b.size > 12 && String(b, 0, 4, Charsets.ISO_8859_1) == "glTF") { val q = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN); check(q.getInt(4) == 2) { tr("Versione di glTF non riconosciuta") }; var p = 12; while (p + 8 <= b.size) { val n = q.getInt(p); val type = q.getInt(p + 4); check(n >= 0 && p + 8L + n <= b.size) { tr("File GLB danneggiato") }; val c = b.copyOfRange(p + 8, p + 8 + n); if (type == 0x4E4F534A) js = c else if (type == 0x004E4942) bin = c; p += 8 + n } }
        val j = JSONObject(String(js)); val req = j.optJSONArray("extensionsRequired")
        for (i in 0 until (req?.length() ?: 0)) { val x = req!!.getString(i); if ("draco" in x || "meshopt" in x || "basisu" in x) error(tr("Il modello è compresso (%1): esportalo senza compressione", x.substringAfterLast('_'))) }
        fun uri(u: String): ByteArray = if (u.startsWith("data:")) android.util.Base64.decode(u.substringAfter(','), android.util.Base64.DEFAULT)
            else find(files, android.net.Uri.decode(u)) ?: error(tr("Manca il file “%1”: usa un GLB, o uno ZIP con tutti i file", u.substringAfterLast('/')))
        fun list(k: String) = j.optJSONArray(k) ?: JSONArray()
        val bufs = HashMap<Int, ByteArray>()
        fun buf(i: Int) = bufs.getOrPut(i) { val x = list("buffers").getJSONObject(i); if (x.has("uri")) uri(x.getString("uri")) else checkNotNull(bin) { tr("File GLB danneggiato") } }
        fun fill(o: FloatArray, n: Int, c: Int, view: Int, off: Int, type: Int, norm: Boolean) { val v = list("bufferViews").getJSONObject(view); val q = ByteBuffer.wrap(buf(v.getInt("buffer"))).order(ByteOrder.LITTLE_ENDIAN); val size = when (type) { 5126, 5125 -> 4; 5122, 5123 -> 2; else -> 1 }; val st = v.optInt("byteStride").takeIf { it > 0 } ?: (c * size); val at = v.optInt("byteOffset") + off
            for (k in 0 until n) for (m in 0 until c) { val p = at + k * st + m * size; o[k * c + m] = when (type) { 5126 -> q.getFloat(p); 5125 -> q.getInt(p).toFloat(); 5123 -> (q.getShort(p).toInt() and 0xFFFF).let { if (norm) it / 65535f else it.toFloat() }; 5122 -> q.getShort(p).let { if (norm) max(-1f, it / 32767f) else it.toFloat() }; 5121 -> (q.get(p).toInt() and 255).let { if (norm) it / 255f else it.toFloat() }; else -> q.get(p).let { if (norm) max(-1f, it / 127f) else it.toFloat() } } } }
        fun acc(i: Int): Pair<Int, FloatArray> { val a = list("accessors").getJSONObject(i); val n = a.getInt("count"); val c = when (a.getString("type")) { "SCALAR" -> 1; "VEC2" -> 2; "VEC3" -> 3; "VEC4" -> 4; else -> error(tr("File glTF non valido")) }; val o = FloatArray(n * c); if (a.has("bufferView")) fill(o, n, c, a.getInt("bufferView"), a.optInt("byteOffset"), a.getInt("componentType"), a.optBoolean("normalized"))
            a.optJSONObject("sparse")?.let { s -> val m = s.getInt("count"); val si = s.getJSONObject("indices"); val sv = s.getJSONObject("values"); val ix = FloatArray(m); val d = FloatArray(m * c); fill(ix, m, 1, si.getInt("bufferView"), si.optInt("byteOffset"), si.getInt("componentType"), false); fill(d, m, c, sv.getInt("bufferView"), sv.optInt("byteOffset"), a.getInt("componentType"), a.optBoolean("normalized")); for (k in 0 until m) { val t = ix[k].toInt(); check(t in 0 until n) { tr("File glTF danneggiato") }; d.copyInto(o, t * c, k * c, k * c + c) } }
            return c to o }
        // Gli indici interi non passano dai numeri con la virgola, che oltre 16 milioni perdono precisione.
        fun ints(i: Int): IntArray { val a = list("accessors").getJSONObject(i); if (a.getInt("componentType") != 5125) return acc(i).second.let { f -> IntArray(f.size) { f[it].toInt() } }; val v = list("bufferViews").getJSONObject(a.getInt("bufferView")); val q = ByteBuffer.wrap(buf(v.getInt("buffer"))).order(ByteOrder.LITTLE_ENDIAN); val at = v.optInt("byteOffset") + a.optInt("byteOffset"); return IntArray(a.getInt("count")) { q.getInt(at + it * 4) } }
        val parts = LinkedHashMap<Int, Part>(); val nodes = List(list("nodes").length()) { list("nodes").getJSONObject(it) }; val notes = ArrayList<String>()
        fun nums(o: JSONObject, k: String) = o.optJSONArray(k)?.let { a -> FloatArray(a.length()) { a.getDouble(it).toFloat() } }
        val up = IntArray(nodes.size) { -1 }; nodes.forEachIndexed { i, n -> n.optJSONArray("children")?.let { c -> for (q in 0 until c.length()) up[c.getInt(q)] = i } }
        // Animazioni: per ogni nodo, i valori che cambiano.
        class Track(val times: FloatArray, val v: FloatArray, val w: Int, val how: String, val turn: Boolean) { fun at(t: Double): FloatArray { val n = times.size; val cubic = how == "CUBICSPLINE"; fun key(i: Int, part: Int = 1) = FloatArray(w) { v[(if (cubic) i * 3 + part else i) * w + it] }
            if (n == 1 || t <= times[0]) return key(0); if (t >= times[n - 1]) return key(n - 1); var i = java.util.Arrays.binarySearch(times, t.toFloat()); if (i < 0) i = -i - 2; i = i.coerceIn(0, n - 2); if (how == "STEP") return key(i); val d = times[i + 1] - times[i]; val u = if (d > 0) ((t - times[i]) / d).toFloat() else 0f; val a = key(i); val b = key(i + 1)
            if (cubic) { val m = key(i, 2); val o = key(i + 1, 0); val u2 = u * u; val u3 = u2 * u; return FloatArray(w) { (2 * u3 - 3 * u2 + 1) * a[it] + d * (u3 - 2 * u2 + u) * m[it] + (3 * u2 - 2 * u3) * b[it] + d * (u3 - u2) * o[it] } }
            return if (turn) M4.slerp(a, b, u) else FloatArray(w) { a[it] + (b[it] - a[it]) * u } } }
        val takes = ArrayList<Triple<String, Double, Double>>(); val tracks = ArrayList<Map<Pair<Int, String>, Track>>()
        for (i in 0 until list("animations").length()) { val a = list("animations").getJSONObject(i); val sm = a.getJSONArray("samplers"); val ch = a.getJSONArray("channels"); val o = HashMap<Pair<Int, String>, Track>()
            for (k in 0 until ch.length()) { val c = ch.getJSONObject(k); val t = c.getJSONObject("target"); val n = t.optInt("node", -1); if (n !in nodes.indices) continue; val p = t.getString("path"); val q = sm.getJSONObject(c.getInt("sampler")); val times = acc(q.getInt("input")).second; val v = acc(q.getInt("output")).second; if (times.isEmpty()) continue; val how = q.optString("interpolation", "LINEAR"); val w = v.size / times.size / (if (how == "CUBICSPLINE") 3 else 1); if (w > 0) o[n to p] = Track(times, v, w, how, p == "rotation") }
            if (o.isNotEmpty()) { val from = o.values.minOf { it.times[0] }.toDouble(); val to = o.values.maxOf { it.times.last() }.toDouble(); if (to > from) { takes += Triple(a.optString("name").ifBlank { tr("Animazione %1", takes.size + 1) }, from, to); tracks += o } } }
        fun local(i: Int, take: Int, t: Double): DoubleArray { val n = nodes[i]; val a = tracks.getOrNull(take); val own = a != null && listOf("translation", "rotation", "scale").any { (i to it) in a }; if (!own && n.has("matrix")) return nums(n, "matrix")!!.let { m -> DoubleArray(16) { m[it].toDouble() } }
            fun part(k: String, d: FloatArray) = a?.get(i to k)?.at(t) ?: nums(n, k) ?: d
            return M4.trs(part("translation", FloatArray(3)), part("rotation", floatArrayOf(0f, 0f, 0f, 1f)), part("scale", floatArrayOf(1f, 1f, 1f))) }
        // Le ossa: un nodo intero, oppure un'articolazione con la sua posa di partenza.
        val bones = ArrayList<Pair<Int, DoubleArray?>>(); val index = HashMap<String, Int>(); val shapes = ArrayList<Pair<Int, Int>>() // per ogni deformazione, il suo nodo e il suo numero
        fun world(take: Int, t: Double): (Int) -> DoubleArray { val got = HashMap<Int, DoubleArray>(); fun of(i: Int, depth: Int): DoubleArray = got[i] ?: run { check(depth < 400) { tr("File glTF danneggiato") }; val m = local(i, take, t); (if (up[i] < 0) m else M4.mul(of(up[i], depth + 1), m)).also { got[i] = it } }
            return { of(it, 0) } }
        fun pose(take: Int, t: Double): List<DoubleArray> { val w = world(take, t); return bones.map { (n, b) -> if (n < 0) M4.one() else if (b == null) w(n) else M4.mul(w(n), b) } }
        fun weights(take: Int, t: Double): FloatArray { val got = HashMap<Int, FloatArray>(); return FloatArray(shapes.size) { k -> val (n, q) = shapes[k]; val w = got.getOrPut(n) { tracks.getOrNull(take)?.get(n to "weights")?.at(t) ?: nums(nodes[n], "weights") ?: nums(list("meshes").getJSONObject(nodes[n].getInt("mesh")), "weights") ?: FloatArray(0) }; w.getOrElse(q) { 0f } } }
        fun bone(n: Int, skin: Int, joint: Int): Int = index.getOrPut("$n/$skin/$joint") { if (skin < 0) bones += n to null else { val s = list("skins").getJSONObject(skin); val ib = if (s.has("inverseBindMatrices")) acc(s.getInt("inverseBindMatrices")).second else null; bones += s.getJSONArray("joints").getInt(joint) to DoubleArray(16) { ib?.get(joint * 16 + it)?.toDouble() ?: if (it % 5 == 0) 1.0 else 0.0 } }; bones.size - 1 }
        // Prima si elencano le ossa, perché la posa di riposo le vuole tutte; poi si leggono le superfici.
        val used = ArrayList<Int>(); val seen = HashSet<Int>(); fun walk(i: Int, depth: Int) { check(depth < 200) { tr("File glTF danneggiato") }; if (!seen.add(i)) return; if (nodes[i].has("mesh")) used += i; val k = nodes[i].optJSONArray("children"); if (k != null) for (q in 0 until k.length()) walk(k.getInt(q), depth + 1) }
        val sc = list("scenes"); val roots = if (sc.length() > 0) sc.getJSONObject(j.optInt("scene")).optJSONArray("nodes") else null
        if (roots != null) for (i in 0 until roots.length()) walk(roots.getInt(i), 0) else if (nodes.isNotEmpty()) for (i in nodes.indices) if (up[i] < 0) walk(i, 0)
        for (n in used) { val sk = nodes[n].optInt("skin", -1); if (sk < 0) bone(n, -1, 0) else for (q in 0 until list("skins").getJSONObject(sk).getJSONArray("joints").length()) bone(-2, sk, q) }; if (used.isEmpty() && list("meshes").length() > 0) bones += -1 to null
        val rig = Rigger(takes, ::pose, ::weights)
        fun mesh(i: Int, node: Int) { val ps = list("meshes").getJSONObject(i).getJSONArray("primitives"); val sk = if (node >= 0) nodes[node].optInt("skin", -1) else -1
            for (k in 0 until ps.length()) { val p = ps.getJSONObject(k); val mode = p.optInt("mode", 4); if (mode !in 4..6) continue; val at = p.getJSONObject("attributes"); if (!at.has("POSITION")) continue; val pos = acc(at.getInt("POSITION")).second; val nrm = if (at.has("NORMAL")) acc(at.getInt("NORMAL")).second else null; val uv = if (at.has("TEXCOORD_0")) acc(at.getInt("TEXCOORD_0")).second else null; val count = pos.size / 3
                val ix = if (p.has("indices")) ints(p.getInt("indices")) else IntArray(count) { it }; val mat = p.optInt("material", -1); val o = parts.getOrPut(mat) { Part(mat, if (mat >= 0) list("materials").getJSONObject(mat).optString("name") else "") }; if (nrm == null) o.hasN = false; if (uv == null) o.hasT = false
                val from = if (sk >= 0 && at.has("JOINTS_0") && at.has("WEIGHTS_0")) { val jo = acc(at.getInt("JOINTS_0")).second; val we = acc(at.getInt("WEIGHTS_0")).second; check(jo.size >= count * 4 && we.size >= count * 4) { tr("File glTF danneggiato") }; var f = -1; for (v in 0 until count) { val q = rig.vertex(IntArray(4) { b -> index["-2/$sk/${jo[v * 4 + b].toInt()}"] ?: 0 }, FloatArray(4) { we[v * 4 + it] }); if (v == 0) f = q }; f } else rig.rigid(index["$node/-1/0"] ?: 0, count)
                val tg = p.optJSONArray("targets"); val w0 = if (tg != null && node >= 0) nums(nodes[node], "weights") ?: nums(list("meshes").getJSONObject(i), "weights") else null; val moved = if (w0?.any { it != 0f } == true) pos.copyOf() else pos
                if (tg != null && node >= 0) for (q in 0 until tg.length()) { val x = tg.getJSONObject(q); val dp = if (x.has("POSITION")) acc(x.getInt("POSITION")).second else FloatArray(pos.size); val dn = if (x.has("NORMAL")) acc(x.getInt("NORMAL")).second else null; if (dp.size != pos.size) continue
                    if (takes.isNotEmpty()) { shapes += node to q; rig.shape(from, dp, dn) }; val w = w0?.getOrNull(q) ?: 0f; if (w != 0f) for (e in pos.indices) moved[e] += dp[e] * w }
                val solid = sk < 0; val m0 = rig.at(from); val c0 = M4.cofactor(m0); val flip = M4.mirrored(m0)
                fun put(v: Int) { check(v in 0 until count) { tr("File glTF danneggiato") }; val m = if (solid) m0 else rig.at(from + v); val c = if (solid) c0 else M4.cofactor(m); o.next = from + v; o.place(m, c, moved, nrm, v, uv?.get(v * 2) ?: 0f, uv?.get(v * 2 + 1) ?: 0f) }
                val n = if (mode == 4) ix.size / 3 else ix.size - 2; for (t in 0 until n) { val (p0, p1, p2) = when (mode) { 4 -> Triple(ix[t * 3], ix[t * 3 + 1], ix[t * 3 + 2]); 5 -> if (t % 2 == 0) Triple(ix[t], ix[t + 1], ix[t + 2]) else Triple(ix[t + 1], ix[t], ix[t + 2]); else -> Triple(ix[0], ix[t + 1], ix[t + 2]) }; put(p0); if (flip) { put(p2); put(p1) } else { put(p1); put(p2) } } } }
        if (used.isNotEmpty()) for (n in used) mesh(nodes[n].getInt("mesh"), n) else for (i in 0 until list("meshes").length()) mesh(i, -1)
        val mats = HashMap<Int, Mat?>(); for (k in parts.keys) if (k >= 0) { val m = list("materials").getJSONObject(k); val p = m.optJSONObject("pbrMetallicRoughness"); val c = p?.optJSONArray("baseColorFactor"); val tx = p?.optJSONObject("baseColorTexture")
            fun image(x: JSONObject?) = x?.let { t -> runCatching { val im = list("images").getJSONObject(list("textures").getJSONObject(t.getInt("index")).getInt("source")); if (im.has("uri")) uri(im.getString("uri")) else { val v = list("bufferViews").getJSONObject(im.getInt("bufferView")); val o = v.optInt("byteOffset"); buf(v.getInt("buffer")).copyOfRange(o, o + v.getInt("byteLength")) } }.getOrElse { notes += tr("una texture non è leggibile"); null } }
            val img = image(tx); val mr = image(p?.optJSONObject("metallicRoughnessTexture"))
            mats[k] = Mat(c?.let { rgb(gamma(it.getDouble(0)), gamma(it.getDouble(1)), gamma(it.getDouble(2))) }, img, p?.optDouble("metallicFactor", 1.0)?.toFloat(), p?.optDouble("roughnessFactor", 1.0)?.toFloat(), mr?.let { Chan(it, 2) }, mr?.let { Chan(it, 1) }, image(m.optJSONObject("normalTexture")), image(m.optJSONObject("occlusionTexture"))) }
        return join(parts.values.filter { it.n > 0 }, mats, side, notes.distinct(), rig)
    }

    // ---- dalle superfici alle parti ----

    /** Oltre questo numero le parti più piccole ne formano una sola. */
    const val MOST = 32

    private fun join(all: List<Part>, mats: Map<Int, Mat?>, side: Int, notes: List<String>, rig: Rigger? = null): Imported { check(all.isNotEmpty()) { EMPTY }; val extra = ArrayList(notes); val hasN = all.all { it.hasN }
        val big = if (all.size <= MOST) all.toSet() else all.sortedByDescending { it.n }.take(MOST - 1).toSet(); val rest = all.filter { it !in big }; val groups = all.filter { it in big }.map { listOf(it) } + listOf(rest).filter { it.isNotEmpty() }
        val cap = if (groups.size <= 4) side else if (groups.size <= 12) side / 2 else side / 4
        val order = groups.flatten(); val total = order.sumOf { it.n }; val pos = FloatArray(total * 3); val nrm = if (hasN) FloatArray(total * 3) else null; val uv = FloatArray(total * 2); val tags = if (rig != null && rig.takes.isNotEmpty() && order.all { it.tagged }) IntArray(total) else null
        var at = 0; for (p in order) { p.pos.copyInto(pos, at * 3, 0, p.n * 3); if (nrm != null) p.nrm.copyInto(nrm, at * 3, 0, p.n * 3); tags?.let { p.tag.copyInto(it, at, 0, p.n) }; at += p.n }
        val ends = ArrayList<Pair<Int, Piece>>(); val skins = ArrayList<Skin>(); val names = HashSet<String>(); var bare = false; at = 0
        for (g in groups) { val n = g.sumOf { it.n }; val hasT = g.all { it.hasT }; val from = at; val own = if (hasT) FloatArray(n * 2) else Mesh.unwrap(pos.copyOfRange(at * 3, (at + n) * 3)); if (!hasT) bare = true
            // Le immagini ripetute (coordinate fuori da 0..1) si riportano dentro, triangolo per triangolo.
            if (hasT) { var q = 0; for (p in g) { for (t in 0 until p.n / 3) { val i = t * 6; val du = floor((p.uv[i] + p.uv[i + 2] + p.uv[i + 4]) / 3); val dv = floor((p.uv[i + 1] + p.uv[i + 3] + p.uv[i + 5]) / 3); for (k in 0..2) { own[q * 2 + i + k * 2] = (p.uv[i + k * 2] - du).coerceIn(0f, 1f); own[q * 2 + i + k * 2 + 1] = (p.uv[i + k * 2 + 1] - dv).coerceIn(0f, 1f) } }; q += p.n } }
            val base = if (g.size > 1) tr("Altre parti") else g[0].name.trim().take(60).ifEmpty { if (groups.size == 1) tr("Modello") else tr("Parte %1", skins.size + 1) }; var name = base; var k = 2; while (!names.add(name)) name = "$base ${k++}"; val x = mats[g[0].mat]; val plain = g.size == 1 && hasT
            skins += dressed(g, mats, own, hasT, cap, name); own.copyInto(uv, from * 2); at += n; ends += at to Piece(name, 0, 0, if (plain) x?.relief else null, if (plain) x?.shade else null) }
        if (bare) extra += if (groups.size > 1) tr("alcune parti non avevano coordinate per la texture: le ha create ProDraw") else tr("non aveva coordinate per la texture: le ha create ProDraw")
        val w = Mesh.welded(pos, nrm, uv, tags, ends); val fit = w.mesh.fit(); val m = w.mesh.fitted(); val bones = if (w.tags != null) rig!!.build(w.tags, fit) else null
        // Una parte di soli triangoli senza area non serve a nessuno.
        val keep = m.pieces.indices.filter { m.pieces[it].to > m.pieces[it].from }; check(keep.isNotEmpty()) { EMPTY }
        return Imported(Mesh(m.data, m.idx, keep.map { m.pieces[it] }, bones), keep.map { skins[it] }, extra)
    }

    /** L'aspetto di una parte. Se raccoglie più materiali che usano la stessa zona della texture, [uv] viene divisa in riquadri. */
    private fun dressed(parts: List<Part>, mats: Map<Int, Mat?>, uv: FloatArray, hasT: Boolean, cap: Int, name: String): Skin {
        val look = parts.map { mats[it.mat] }; fun width(b: ByteArray?): Int { if (b == null || cap <= 0) return 0; val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }; BitmapFactory.decodeByteArray(b, 0, b.size, o); return max(o.outWidth, o.outHeight) }
        val large = if (hasT) look.maxOf { max(width(it?.image), max(width(it?.metalMap?.image), width(it?.roughMap?.image))) } else 0; var side = cap; while (large > 0 && side / 2 >= max(large, 512)) side /= 2
        val grid = if (hasT && parts.size > 1 && overlap(parts, uv)) ceil(sqrt(parts.size.toFloat())).toInt() else 1; val px = side.toFloat() / grid; val m = if (grid > 1) .006f else 0f; var at = 0
        val starts = parts.mapIndexed { i, p -> val c = i % grid; val r = i / grid; if (grid > 1) for (k in at until at + p.n) { uv[k * 2] = (c + m + uv[k * 2] * (1 - 2 * m)) / grid; uv[k * 2 + 1] = (r + m + uv[k * 2 + 1] * (1 - 2 * m)) / grid }; at.also { at += p.n } }
        fun metal(x: Mat?) = x?.metal ?: if (x?.metalMap != null) 1f else 0f
        fun rough(x: Mat?) = x?.rough ?: if (x?.roughMap != null) 1f else Finish.ROUGH
        fun open(z: ByteArray?) = if (hasT) z?.let { BitmapFactory.decodeByteArray(it, 0, it.size) } else null
        fun sheet(draw: (Int, Bitmap) -> Unit): Bitmap? = if (side <= 0) null else Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888).also { b -> parts.indices.forEach { draw(it, b) } }
        fun lay(i: Int, b: Bitmap, img: Bitmap?, fill: Int?, tint: Int) { val cv = Canvas(b); val c = i % grid; val r = i / grid; val p = parts[i]; val s = starts[i]
            if (grid > 1) cv.clipRect(c * px, r * px, (c + 1) * px, (r + 1) * px) else if (parts.size > 1) cv.clipPath(android.graphics.Path().apply { for (t in s until s + p.n step 3) { moveTo(uv[t * 2] * side, uv[t * 2 + 1] * side); lineTo(uv[t * 2 + 2] * side, uv[t * 2 + 3] * side); lineTo(uv[t * 2 + 4] * side, uv[t * 2 + 5] * side); close() } })
            if (img != null) { val o = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG); if (tint != -1) o.colorFilter = android.graphics.LightingColorFilter(tint and 0xFFFFFF, 0); val g = px * m; cv.drawBitmap(img, Rect(0, 0, img.width, img.height), android.graphics.RectF(c * px + g, r * px + g, (c + 1) * px - g, (r + 1) * px - g), o); img.recycle() } else if (fill != null) cv.drawColor(fill) }
        val painted = look.any { it != null && (it.image != null || it.color != null) }; val varied = look.any { it?.metalMap != null || it?.roughMap != null } || look.distinctBy { metal(it) to rough(it) }.size > 1
        return Skin(name, side, { if (!painted) null else sheet { i, b -> lay(i, b, open(look[i]?.image), look[i]?.color, look[i]?.color ?: -1) } },
            { if (varied && side > 0 && look.any { it?.shiny == true }) Finish(map = sheet { i, b -> val x = look[i]; lay(i, b, if (hasT) shineOf(x, metal(x), rough(x)) else null, rgb(metal(x).toDouble(), rough(x).toDouble(), 0.0), -1) }) else Finish(metal(look[0]), rough(look[0])) })
    }

    /** Metallo e ruvidità, che possono stare in immagini diverse, in una sola. */
    private fun shineOf(x: Mat?, metal: Float, rough: Float): Bitmap? { if (x?.metalMap == null && x?.roughMap == null) return null
        fun open(c: Chan?) = c?.let { k -> BitmapFactory.decodeByteArray(k.image, 0, k.image.size) }
        val a = open(x.metalMap); val b = if (x.roughMap?.image === x.metalMap?.image) a else open(x.roughMap); val one = a ?: b ?: return null; val w = one.width; val h = one.height
        fun plane(s: Bitmap?, of: Int): IntArray? { if (s == null) return null; val t = if (s.width == w && s.height == h) s else Bitmap.createScaledBitmap(s, w, h, true); val p = IntArray(w * h); t.getPixels(p, 0, w, 0, 0, w, h); for (i in p.indices) p[i] = p[i] ushr (16 - of * 8) and 255; return p }
        val m = plane(a, x.metalMap?.of ?: 0); val r = plane(b, x.roughMap?.of ?: 0); return Bitmap.createBitmap(IntArray(w * h) { i -> (255 shl 24) or (((m?.get(i) ?: 255) * metal + .5f).toInt().coerceIn(0, 255) shl 16) or (((r?.get(i) ?: 255) * rough + .5f).toInt().coerceIn(0, 255) shl 8) }, w, h, Bitmap.Config.ARGB_8888) }

    // ---- USD ----

    /** Il modello può stare in più file dell'archivio: vale il primo, a meno che la forma non sia in un altro. */
    private fun usdz(all: List<String>, files: Map<String, ByteArray>, side: Int, pick: Map<String, String>): Imported { val list = all.filter { it.substringAfterLast('.').lowercase().startsWith("usd") }; var bad: Throwable? = null
        for (k in list) { val b = files.getValue(k); if (!Usd.isUsd(b)) { if (k.endsWith("usdz", true)) return read(k, b, side, pick); continue }; runCatching { return usd(b, files, side, pick) }.onFailure { if (bad == null || it.message != EMPTY) bad = it } }
        throw bad ?: IllegalStateException(tr("Nell'archivio non c'è un modello")) }
    private val EMPTY get() = tr("Nel file non c'è nessuna superficie")

    private fun usd(b: ByteArray, files: Map<String, ByteArray>, side: Int, pick: Map<String, String> = emptyMap()): Imported { val s = Usd.read(b, pick); val parts = LinkedHashMap<String, Part>(); val notes = ArrayList<String>(); val left = HashSet<String>()
        fun turn(axis: Int, deg: Double): DoubleArray { val a = Math.toRadians(deg); val c = Math.cos(a); val d = Math.sin(a); val i = (axis + 1) % 3; val j = (axis + 2) % 3; return M4.one().also { it[i * 4 + i] = c; it[i * 4 + j] = d; it[j * 4 + i] = -d; it[j * 4 + j] = c } }
        /** Il valore al fotogramma [t] del file; con [t] nullo quello fisso. */
        fun now(p: Usd.Prim, n: String, t: Double?, turning: Boolean = false): FloatArray? { val k = p.times[n]; if (t == null || k == null || k.times.isEmpty()) return p.floats(n); val z = k.times; if (t <= z[0]) return k[0]; if (t >= z.last()) return k[z.size - 1]; var i = java.util.Arrays.binarySearch(z, t); if (i < 0) i = -i - 2; i = i.coerceIn(0, z.size - 2); val a = k[i] ?: return null; val b = k[i + 1] ?: return a; if (a.size != b.size) return a; val u = ((t - z[i]) / (z[i + 1] - z[i])).toFloat()
            if (turning && a.size % 4 == 0) { val o = FloatArray(a.size); for (q in a.indices step 4) M4.slerp(a.copyOfRange(q, q + 4), b.copyOfRange(q, q + 4), u).copyInto(o, q); return o }; return FloatArray(a.size) { a[it] + (b[it] - a[it]) * u } }
        fun op(p: Usd.Prim, full: String, t: Double?): DoubleArray { val inv = full.startsWith("!invert!"); val n = full.removePrefix("!invert!"); val k = n.removePrefix("xformOp:").substringBefore(':'); val v = now(p, n, t, k == "orient") ?: return M4.one(); fun d(i: Int) = v.getOrElse(i) { 0f }.toDouble()
            val m = when (k) { "translate" -> M4.one().also { for (i in 0..2) it[12 + i] = d(i) }; "scale" -> M4.one().also { for (i in 0..2) it[i * 5] = if (v.size == 1) d(0) else d(i) }; "transform" -> if (v.size == 16) DoubleArray(16) { d(it) } else M4.one(); "orient" -> if (v.size == 4) M4.trs(FloatArray(3), v, floatArrayOf(1f, 1f, 1f)) else M4.one()
                else -> if (k.startsWith("rotate")) { val ax = k.removePrefix("rotate"); var r = M4.one(); for (c in ax) if (c in 'X'..'Z') r = M4.mul(turn(c - 'X', if (ax.length == 1) d(0) else d(c - 'X')), r); r } else M4.one() }
            return if (inv) M4.inverse(m) else m }
        val top = if (s.zUp) turn(0, -90.0) else M4.one()
        fun world(t: Double?): (String) -> DoubleArray { val got = HashMap<String, DoubleArray>(); fun of(path: String, depth: Int): DoubleArray = got[path] ?: run { check(depth < 400) { tr("File USD danneggiato") }; val p = s.prims[path]; val order = p?.words("xformOpOrder").orEmpty(); val up = path.substringBeforeLast('/'); var m = if (up.isEmpty() || order.firstOrNull() == "!resetXformStack!") top else of(up, depth + 1); for (o in order) if (o != "!resetXformStack!") m = M4.mul(m, op(p!!, o, t)); m.also { got[path] = it } }
            return { of(it, 0) } }
        fun binding(p: Usd.Prim): String? { var q: Usd.Prim? = p; while (q != null) { q.links["material:binding"]?.firstOrNull()?.let { return it }; q = s.prims[q.parent] }; return null }
        fun inherited(p: Usd.Prim, rel: String): Usd.Prim? { var q: Usd.Prim? = p; while (q != null) { q.links[rel]?.firstOrNull()?.let { return s.prims[it] }; q = s.prims[q.parent] }; return null }
        /** Uno scheletro: articolazioni con il loro genitore, posa in cui è stata fatta la pelle, posa di riposo e animazione. */
        class Bones(val p: Usd.Prim) { val names = p.words("joints").orEmpty(); private val at = names.withIndex().associate { it.value to it.index }; val up = names.map { n -> var q = n; var r = -1; while (r < 0 && '/' in q) { q = q.substringBeforeLast('/'); r = at[q] ?: -1 }; r }
            private fun mats(n: String) = p.floats(n)?.takeIf { it.size == names.size * 16 }?.let { a -> List(names.size) { i -> DoubleArray(16) { a[i * 16 + it].toDouble() } } }
            val bind = mats("bindTransforms") ?: List(names.size) { M4.one() }; private val still = mats("restTransforms"); val anim = inherited(p, "skel:animationSource"); private val moved = anim?.words("joints").orEmpty().withIndex().associate { it.value to it.index }
            fun pose(t: Double?): List<DoubleArray> { if (t == null || anim == null) return bind; val tr = now(anim, "translations", t); val ro = now(anim, "rotations", t, true); val sc = now(anim, "scales", t); val o = ArrayList<DoubleArray>()
                for (i in names.indices) { val k = moved[names[i]]; val m = if (k == null) still?.get(i) ?: (if (up[i] < 0) bind[i] else M4.mul(M4.inverse(bind[up[i]]), bind[i])) else { fun cut(a: FloatArray?, w: Int, d: FloatArray) = if (a != null && (k + 1) * w <= a.size) a.copyOfRange(k * w, k * w + w) else d
                    M4.trs(cut(tr, 3, FloatArray(3)), cut(ro, 4, floatArrayOf(0f, 0f, 0f, 1f)), cut(sc, 3, floatArrayOf(1f, 1f, 1f))) }; o += if (up[i] < 0 || up[i] >= i) m else M4.mul(o[up[i]], m) }; return o } }
        val skeletons = HashMap<String, Bones>()
        class Skin1(val bones: Bones, val geom: DoubleArray, val order: IntArray)
        /** Le ossa da calcolare: una superficie rigida, o un'articolazione vista da una superficie. */
        val bones = ArrayList<Triple<String, Skin1?, Int>>()
        fun pose(t: Double?): List<DoubleArray> { val w = world(t); val got = HashMap<Bones, List<DoubleArray>>(); return bones.map { (path, k, i) -> if (k == null) w(path) else { val q = k.bones; val now = got.getOrPut(q) { q.pose(t) }; M4.mul(M4.mul(M4.mul(w(q.p.path), now[i]), M4.inverse(q.bind[i])), k.geom) } } }
        val span = s.prims.values.flatMap { p -> p.times.filterKeys { it.startsWith("xformOp:") || it in setOf("translations", "rotations", "scales") }.values }.filter { it.times.size > 1 }; val from = span.minOfOrNull { it.times[0] } ?: 0.0; val to = span.maxOfOrNull { it.times.last() } ?: 0.0
        val rig = Rigger(if (to > from) listOf(Triple(tr("Animazione"), from / s.rate, to / s.rate)) else emptyList(), { i, t -> pose(if (i < 0) null else t * s.rate) })
        val first = HashMap<String, Int>(); val skinOf = HashMap<String, Skin1>()
        /** Prepara le ossa di una superficie, prima di leggerne i punti. */
        fun bones(p: Usd.Prim) { val sk = if (p.floats("primvars:skel:jointIndices") != null) inherited(p, "skel:skeleton")?.let { q -> skeletons.getOrPut(q.path) { Bones(q) } } else null; first[p.path] = bones.size
            if (sk == null || sk.names.isEmpty()) { bones += Triple(p.path, null, 0); return }; val own = p.words("skel:joints"); val order = if (own != null) IntArray(own.size) { sk.names.indexOf(own[it]).coerceAtLeast(0) } else IntArray(sk.names.size) { it }; val g = p.floats("primvars:skel:geomBindTransform")?.takeIf { it.size == 16 }?.let { a -> DoubleArray(16) { a[it].toDouble() } } ?: M4.one()
            val k = Skin1(sk, g, order); skinOf[p.path] = k; for (i in order) bones += Triple(p.path, k, i) }
        fun mesh(p: Usd.Prim) { val pos = p.floats("points") ?: return; val cnt = p.ints("faceVertexCounts") ?: return; val ix = p.ints("faceVertexIndices") ?: return; val kids = s.children[p.path].orEmpty()
            fun list(n: String, w: Int): ((Int, Int, Int) -> Int)? { val a = p.floats(n) ?: return null; if (a.isEmpty()) return null; val by = p.ints("$n:indices"); val how = p.interp[n] ?: "vertex"; return { corner, v, face -> val i = when (how) { "faceVarying" -> corner; "uniform" -> face; "constant" -> 0; else -> v }; (if (by != null) by.getOrElse(i) { -1 } else i).takeIf { it >= 0 && (it + 1) * w <= a.size } ?: -1 } }
            val nn = if (p.floats("primvars:normals")?.isNotEmpty() == true) "primvars:normals" else "normals"; val na = p.floats(nn); val nf = list(nn, 3)
            val tn = listOf("st", "UVMap", "st0", "st_0", "map1").map { "primvars:$it" }.firstOrNull { p.floats(it) != null } ?: p.values.keys.filter { it.startsWith("primvars:") && p.width[it] == 2 }.minOrNull(); val ta = tn?.let(p::floats); val tf = tn?.let { list(it, 2) }
            val own = HashMap<Int, String?>(); for (g in kids) if (g.type == "GeomSubset") { val b = g.links["material:binding"]?.firstOrNull() ?: continue; g.ints("indices")?.forEach { own[it] = b } }; val base = binding(p)
            val count = pos.size / 3; val b0 = first.getValue(p.path); val sk = skinOf[p.path]; val from = if (sk == null) rig.rigid(b0, count) else { val ji = p.floats("primvars:skel:jointIndices")!!; val jw = p.floats("primvars:skel:jointWeights") ?: FloatArray(ji.size) { 1f }; val same = p.interp["primvars:skel:jointIndices"] == "constant"; val w = (p.floats("primvars:skel:jointIndices:size")?.firstOrNull()?.toInt() ?: (ji.size / (if (same) 1 else count.coerceAtLeast(1)))).coerceAtLeast(1); var f = -1
                for (v in 0 until count) { val at = if (same) 0 else v * w; val best = (0 until w).filter { at + it < ji.size && at + it < jw.size }.sortedByDescending { jw[at + it] }.take(4); val q = rig.vertex(IntArray(4) { k -> b0 + (best.getOrNull(k)?.let { ji[at + it].toInt() } ?: 0).coerceIn(0, sk.order.size - 1) }, FloatArray(4) { k -> best.getOrNull(k)?.let { jw[at + it] } ?: 0f }); if (v == 0) f = q }; f }
            val m0 = if (count > 0) rig.at(from) else M4.one(); val c0 = M4.cofactor(m0); val flip = M4.mirrored(m0) != (p.word("orientation") == "leftHanded"); var at = 0
            for (f in cnt.indices) { val n = cnt[f]; if (n >= 3 && at + n <= ix.size) { val key = (if (f in own) own[f] else base) ?: ""; val o = parts.getOrPut(key) { Part(parts.size, key.substringAfterLast('/')) }; if (nf == null) o.hasN = false; if (tf == null) o.hasT = false
                fun put(corner: Int) { val v = ix[corner]; check(v in 0 until count) { tr("File USD danneggiato") }; val i = nf?.invoke(corner, v, f) ?: -1; val j = tf?.invoke(corner, v, f) ?: -1; if (nf != null && i < 0) o.hasN = false
                    val m = if (sk == null) m0 else rig.at(from + v); o.next = from + v; o.place(m, if (sk == null) c0 else M4.cofactor(m), pos, na, v, if (j < 0) 0f else ta!![j * 2], if (j < 0) 0f else 1 - ta!![j * 2 + 1], i) }
                for (k in 1 until n - 1) { put(at); if (flip) { put(at + k + 1); put(at + k) } else { put(at + k); put(at + k + 1) } } }; at += n } }
        val used = ArrayList<Usd.Prim>(); fun walk(path: String, depth: Int) { check(depth < 400) { tr("File USD danneggiato") }
            for (p in s.children[path].orEmpty()) { if (!p.def || !p.active || p.word("visibility") == "invisible" || p.word("purpose") in setOf("guide", "proxy")) continue; if (p.type in setOf("Sphere", "Cube", "Cylinder", "Cone", "Capsule", "PointInstancer")) left += p.type; if (p.type == "Mesh") used += p; walk(p.path, depth + 1) } }
        walk("/", 0); for (p in used) bones(p); for (p in used) mesh(p); check(parts.isNotEmpty()) { EMPTY }
        if (left.isNotEmpty()) notes += tr("alcune parti descritte come solidi perfetti non sono state importate")
        /** Segue i collegamenti fino a chi ha davvero il valore: un numero, o un'immagine con il suo canale. */
        fun source(node: String, name: String, depth: Int = 0): Any? { val p = s.prims[node] ?: return null; val l = p.links[name]?.firstOrNull() ?: return p.floats(name); if (depth > 20) return null; val to = l.substringBeforeLast('.'); val out = l.substringAfterLast('.'); val q = s.prims[to] ?: return null
            val id = q.word("info:id").orEmpty(); if (id == "UsdUVTexture" || id.startsWith("ND_image_") || id.startsWith("ND_tiledimage_")) { val f = q.word("inputs:file") ?: (source(to, "inputs:file", depth + 1) as? String); val b = f?.let { find(files, it.substringAfterLast('[').removeSuffix("]")) }; if (b == null) { notes += tr("una texture non è leggibile"); return p.floats(name) }; return Chan(b, when (out.substringAfterLast(':')) { "g" -> 1; "b" -> 2; else -> 0 }) }
            if (out in q.links || out in q.values) return source(to, out, depth + 1)
            // Nei nodi MaterialX un'immagine può passare da qualche conto (le normali da 0..1 a -1..1): conta da dove arriva.
            return if (id.startsWith("ND_")) listOf("inputs:in", "inputs:in1", "inputs:in2").firstOrNull { it in q.links }?.let { source(to, it, depth + 1) } else null }
        /** Il primo di questi ingressi che dice qualcosa: ogni famiglia di materiali li chiama a modo suo. */
        fun input(node: String, vararg names: String) = names.firstNotNullOfOrNull { source(node, "inputs:$it") }
        val known = setOf("UsdPreviewSurface", "ND_UsdPreviewSurface_surfaceshader", "ND_standard_surface_surfaceshader", "ND_open_pbr_surface_surfaceshader")
        fun surface(m: String): String? { for (start in listOf("outputs:surface", "outputs:mtlx:surface")) { var node = m; var out = start; for (step in 0..9) { val p = s.prims[node] ?: break; if (p.word("info:id") in known) return node; val l = p.links[out]?.firstOrNull() ?: break; node = l.substringBeforeLast('.'); out = l.substringAfterLast('.') } }
            return s.children[m]?.filter { it.word("info:id") in known }?.minByOrNull { known.indexOf(it.word("info:id")) }?.path }
        val mats = HashMap<Int, Mat?>(); for ((k, p) in parts) { val n = surface(k) ?: continue; fun num(x: Any?) = (x as? FloatArray)?.firstOrNull()
            val c = input(n, "diffuseColor", "base_color"); val me = input(n, "metallic", "metalness", "base_metalness"); val ro = input(n, "roughness", "specular_roughness")
            mats[p.mat] = Mat((c as? FloatArray)?.takeIf { it.size == 3 }?.let { rgb(gamma(it[0].toDouble()), gamma(it[1].toDouble()), gamma(it[2].toDouble())) }, (c as? Chan)?.image, if (me is Chan) null else num(me) ?: 0f, if (ro is Chan) null else num(ro) ?: .5f, me as? Chan, ro as? Chan, (source(n, "inputs:normal") as? Chan)?.image, (source(n, "inputs:occlusion") as? Chan)?.image) }
        return join(parts.values.filter { it.n > 0 }, mats, side, notes.distinct(), rig) }

    /** Vero se materiali diversi usano la stessa parte della texture, quindi servono riquadri separati. */
    private fun overlap(parts: List<Part>, uv: FloatArray): Boolean { val n = 128; val own = IntArray(n * n); var both = 0; var used = 0; var at = 0
        parts.forEachIndexed { i, p -> for (t in at until at + p.n step 3) for (k in 0..14) { val a = (k % 5 + .5f) / 5; val b = (k / 5 + .5f) / 3 * (1 - a); val c = 1 - a - b; val x = ((uv[t * 2] * a + uv[t * 2 + 2] * b + uv[t * 2 + 4] * c) * n).toInt().coerceIn(0, n - 1); val y = ((uv[t * 2 + 1] * a + uv[t * 2 + 3] * b + uv[t * 2 + 5] * c) * n).toInt().coerceIn(0, n - 1); val q = y * n + x; if (own[q] == 0) { own[q] = i + 1; used++ } else if (own[q] > 0 && own[q] != i + 1) { own[q] = -1; both++ } }; at += p.n }
        return both > used * .04f }

    // ---- file dell'app ----

    /** Versione 2: vertici, triangoli, parti con le loro mappe e, se il modello si muove, ossa e animazioni. */
    fun save(m: Mesh, f: File) { f.parentFile?.mkdirs(); val t = File(f.path + ".tmp"); DataOutputStream(BufferedOutputStream(DeflaterOutputStream(t.outputStream(), java.util.zip.Deflater(java.util.zip.Deflater.BEST_SPEED), 1 shl 16), 1 shl 16)).use { o ->
        val b = ByteBuffer.allocate(1 shl 16); fun flush() { o.write(b.array(), 0, b.position()); b.clear() }
        fun put(a: FloatArray) { o.writeInt(a.size); for (x in a) { if (b.remaining() < 4) flush(); b.putFloat(x) }; flush() }
        fun put(a: IntArray) { o.writeInt(a.size); for (x in a) { if (b.remaining() < 4) flush(); b.putInt(x) }; flush() }
        fun put(a: ByteArray?) { o.writeInt(a?.size ?: -1); if (a != null) o.write(a) }
        o.writeInt(2); put(m.data); put(m.idx); o.writeInt(m.pieces.size); for (p in m.pieces) { o.writeUTF(p.name.take(200)); o.writeInt(p.from); o.writeInt(p.to); put(p.relief); put(p.shade) }
        val r = m.rig; o.writeBoolean(r != null); if (r != null) { o.writeInt(r.bones); put(IntArray(r.of.size) { r.of[it].toInt() }); put(r.share); put(r.rest); put(r.restShapes); o.writeInt(r.shapes.size); for (s in r.shapes) { put(s.at); put(s.d) }; o.writeInt(r.takes.size); for (k in r.takes) { o.writeUTF(k.name.take(200)); o.writeFloat(k.fps); o.writeInt(k.frames); put(k.mats); put(k.weights) } } }
        check(t.renameTo(f)) { tr("Salvataggio del modello non riuscito") } }
    fun load(f: File): Mesh = DataInputStream(BufferedInputStream(InflaterInputStream(f.inputStream(), java.util.zip.Inflater(), 1 shl 16), 1 shl 16)).use { i -> val b = ByteArray(1 shl 16)
        fun raw(n: Int, use: (ByteBuffer) -> Unit) { var left = n.toLong() * 4; while (left > 0) { val k = min(left, b.size.toLong()).toInt(); i.readFully(b, 0, k); use(ByteBuffer.wrap(b, 0, k)); left -= k } }
        fun floats(n: Int = i.readInt()): FloatArray { val o = FloatArray(n); var at = 0; raw(n) { q -> while (q.hasRemaining()) o[at++] = q.getFloat() }; return o }
        fun ints(n: Int = i.readInt()): IntArray { val o = IntArray(n); var at = 0; raw(n) { q -> while (q.hasRemaining()) o[at++] = q.getInt() }; return o }
        fun bytes(): ByteArray? { val n = i.readInt(); return if (n < 0) null else ByteArray(n).also { i.readFully(it) } }
        when (i.readInt()) { 1 -> { val n = i.readInt(); val k = i.readInt(); Mesh(floats(n), ints(k)) }
            2 -> { val d = floats(); val x = ints(); val ps = List(i.readInt()) { Piece(i.readUTF(), i.readInt(), i.readInt(), bytes(), bytes()) }
                val rig = if (!i.readBoolean()) null else { val n = i.readInt(); val of = ints(); val sh = floats(); val rest = floats(); val rs = floats(); val shapes = List(i.readInt()) { Morph(ints(), floats()) }; val takes = List(i.readInt()) { Take(i.readUTF(), i.readFloat(), i.readInt(), floats(), floats()) }; Rig(n, ShortArray(of.size) { of[it].toShort() }, sh, rest, takes, shapes, rs) }; Mesh(d, x, ps, rig) }
            else -> error(tr("Il modello è stato salvato da una versione più recente di ProDraw")) } }

    // ---- esportazione ----

    /** Come vogliono i modelli: ruvidità nel verde e metallo nel blu. */
    private fun shinePng(b: Bitmap): ByteArray { val p = IntArray(b.width * b.height); b.getPixels(p, 0, b.width, 0, 0, b.width, b.height); for (i in p.indices) p[i] = (255 shl 24) or (p[i] and 0xFF00) or (p[i] ushr 16 and 255); return ByteArrayOutputStream().also { Bitmap.createBitmap(p, b.width, b.height, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray() }

    /** I colori di una parte, come PNG, e il suo materiale. */
    class Sheet(val png: ByteArray, val finish: Finish = Finish())
    private fun mime(b: ByteArray) = if (b.size > 2 && b[0] == 0xFF.toByte() && b[1] == 0xD8.toByte()) "image/jpeg" else "image/png"
    private fun ext(b: ByteArray) = if (mime(b) == "image/jpeg") "jpg" else "png"

    fun writeGlb(m: Mesh, texture: ByteArray, name: String, out: OutputStream, fin: Finish = Finish()) = writeGlb(m, m.pieces.map { Sheet(texture, fin) }, name, out)
    fun writeObj(m: Mesh, texture: ByteArray, name: String, out: OutputStream, fin: Finish = Finish()) = writeObj(m, m.pieces.map { Sheet(texture, fin) }, name, out)
    fun writeUsdz(m: Mesh, texture: ByteArray, name: String, out: OutputStream, fin: Finish = Finish()) = writeUsdz(m, m.pieces.map { Sheet(texture, fin) }, name, out)

    /** GLB: una superficie e un materiale per ogni parte. Se il modello si muove, ossa, deformazioni e animazioni vengono con lui. */
    fun writeGlb(m: Mesh, sheets: List<Sheet>, name: String, out: OutputStream) {
        fun pad(n: Int) = (n + 3) / 4 * 4
        val blobs = ArrayList<ByteArray>(); var size = 0; val views = ArrayList<String>(); val accs = ArrayList<String>(); val images = ArrayList<String>()
        fun view(b: ByteArray, more: String = ""): Int { views += "{\"buffer\":0,\"byteOffset\":$size,\"byteLength\":${b.size}$more}"; blobs += b; size += pad(b.size); return views.size - 1 }
        fun floats(n: Int, f: (Int) -> Float): ByteArray { val b = ByteBuffer.allocate(n * 4).order(ByteOrder.LITTLE_ENDIAN); for (i in 0 until n) b.putFloat(f(i)); return b.array() }
        fun acc(v: Int, type: Int, n: Int, kind: String, more: String = ""): Int { accs += "{\"bufferView\":$v,\"componentType\":$type,\"count\":$n,\"type\":\"$kind\"$more}"; return accs.size - 1 }
        fun range(n: Int, f: (Int) -> Float): String { val lo = FloatArray(3) { Float.MAX_VALUE }; val hi = FloatArray(3) { -Float.MAX_VALUE }; for (i in 0 until n) { val x = f(i); lo[i % 3] = min(lo[i % 3], x); hi[i % 3] = max(hi[i % 3], x) }; return ",\"min\":${lo.joinToString(",", "[", "]")},\"max\":${hi.joinToString(",", "[", "]")}" }
        fun image(b: ByteArray): Int { images += "{\"bufferView\":${view(b)},\"mimeType\":\"${mime(b)}\"}"; return images.size - 1 }
        val r = m.rig?.takeIf { it.takes.isNotEmpty() }; val rest = m.rest; val n = m.count; val base = r?.base(rest.data); val v = if (base == null) rest.data else FloatArray(n * 8) { val q = it / 8; val k = it % 8; if (k < 6) base[q * 6 + k] else rest.data[it] }
        val va = view(floats(v.size) { v[it] }, ",\"byteStride\":32,\"target\":34962"); val pos = acc(va, 5126, n, "VEC3", range(n * 3) { v[it / 3 * 8 + it % 3] }); val nrm = acc(va, 5126, n, "VEC3", ",\"byteOffset\":12"); val uv = acc(va, 5126, n, "VEC2", ",\"byteOffset\":24"); var at = "\"POSITION\":$pos,\"NORMAL\":$nrm,\"TEXCOORD_0\":$uv"; var targets = ""
        if (r != null) { val j = ByteBuffer.allocate(n * 8).order(ByteOrder.LITTLE_ENDIAN); for (x in r.of) j.putShort(x); at += ",\"JOINTS_0\":${acc(view(j.array(), ",\"target\":34962"), 5123, n, "VEC4")},\"WEIGHTS_0\":${acc(view(floats(n * 4) { r.share[it] }, ",\"target\":34962"), 5126, n, "VEC4")}"
            if (r.shapes.isNotEmpty()) targets = r.shapes.joinToString(",", ",\"targets\":[", "]") { s -> val k = s.at.size; fun part(o: Int, more: String): Int { if (k == 0) { accs += "{\"componentType\":5126,\"count\":$n,\"type\":\"VEC3\"$more}"; return accs.size - 1 }; val ix = ByteBuffer.allocate(k * 4).order(ByteOrder.LITTLE_ENDIAN).also { b -> s.at.forEach { b.putInt(it) } }.array(); accs += "{\"componentType\":5126,\"count\":$n,\"type\":\"VEC3\"$more,\"sparse\":{\"count\":$k,\"indices\":{\"bufferView\":${view(ix)},\"componentType\":5125},\"values\":{\"bufferView\":${view(floats(k * 3) { s.d[it / 3 * 6 + it % 3 + o] })}}}}"; return accs.size - 1 }
                "{\"POSITION\":${part(0, range(k * 3 + 3) { if (it < k * 3) s.d[it / 3 * 6 + it % 3] else 0f })},\"NORMAL\":${part(3, "")}}" } }
        val textures = ArrayList<String>(); fun texture(b: ByteArray): String { textures += "{\"source\":${image(b)},\"sampler\":0}"; return "{\"index\":${textures.size - 1}}" }
        val prims = ArrayList<String>(); val mats = ArrayList<String>()
        m.pieces.forEachIndexed { k, p -> val s = sheets[k]; val ix = ByteBuffer.allocate((p.to - p.from) * 4).order(ByteOrder.LITTLE_ENDIAN); for (i in p.from until p.to) ix.putInt(m.idx[i]); prims += "{\"attributes\":{$at},\"indices\":${acc(view(ix.array(), ",\"target\":34963"), 5125, p.to - p.from, "SCALAR")},\"material\":$k$targets}"
            val sh = s.finish.map?.let(::shinePng); mats += "{\"name\":${JSONObject.quote(p.name)},\"pbrMetallicRoughness\":{\"baseColorTexture\":${texture(s.png)},${if (sh != null) "\"metallicRoughnessTexture\":${texture(sh)}" else "\"metallicFactor\":${s.finish.metal},\"roughnessFactor\":${s.finish.rough}"}}${p.relief?.let { ",\"normalTexture\":${texture(it)}" } ?: ""}${p.shade?.let { ",\"occlusionTexture\":${texture(it)}" } ?: ""},\"doubleSided\":true}" }
        val nodes = ArrayList<String>(); var extra = ""; var skin = ""
        if (r != null) { fun trs(a: FloatArray, o: Int) = parts(a, o)
            val still = List(r.bones) { trs(r.rest, it * 12) }
            nodes += "{\"mesh\":0,\"skin\":0,\"name\":${JSONObject.quote(name)}}"; for (b in still) nodes += "{\"translation\":${b.slice(0..2)},\"rotation\":${b.slice(3..6)},\"scale\":${b.slice(7..9)}}"
            skin = ",\"skins\":[{\"joints\":${(1..r.bones).toList()}}]"
            extra = r.takes.joinToString(",", ",\"animations\":[", "]") { t -> val time = acc(view(floats(t.frames) { it / t.fps }), 5126, t.frames, "SCALAR", ",\"min\":[0],\"max\":[${(t.frames - 1) / t.fps}]"); val sm = ArrayList<String>(); val ch = ArrayList<String>()
                for (b in 0 until r.bones) { val f = List(t.frames) { trs(t.mats, (it * r.bones + b) * 12) }; for (q in 1 until f.size) { var d = 0f; for (c in 3..6) d += f[q][c] * f[q - 1][c]; if (d < 0) for (c in 3..6) f[q][c] = -f[q][c] }
                    for ((path, o, w) in listOf(Triple("translation", 0, 3), Triple("rotation", 3, 4), Triple("scale", 7, 3))) { if (f.all { x -> (o until o + w).all { kotlin.math.abs(x[it] - still[b][it]) < 1e-6f } }) continue; sm += "{\"input\":$time,\"output\":${acc(view(floats(t.frames * w) { f[it / w][o + it % w] }), 5126, t.frames, if (w == 4) "VEC4" else "VEC3")}}"; ch += "{\"sampler\":${sm.size - 1},\"target\":{\"node\":${b + 1},\"path\":\"$path\"}}" } }
                if (r.shapes.isNotEmpty()) { sm += "{\"input\":$time,\"output\":${acc(view(floats(t.weights.size) { t.weights[it] }), 5126, t.weights.size, "SCALAR")}}"; ch += "{\"sampler\":${sm.size - 1},\"target\":{\"node\":0,\"path\":\"weights\"}}" }
                if (ch.isEmpty()) { sm += "{\"input\":$time,\"output\":${acc(view(floats(t.frames * 3) { still[0][it % 3] }), 5126, t.frames, "VEC3")}}"; ch += "{\"sampler\":0,\"target\":{\"node\":1,\"path\":\"translation\"}}" }
                "{\"name\":${JSONObject.quote(t.name)},\"samplers\":[${sm.joinToString(",")}],\"channels\":[${ch.joinToString(",")}]}" }
        } else nodes += "{\"mesh\":0,\"name\":${JSONObject.quote(name)}}"
        val weights = if (r != null && r.shapes.isNotEmpty()) ",\"weights\":${r.restShapes.toList()}" else ""
        val js = """{"asset":{"version":"2.0","generator":"ProDraw"},"scene":0,"scenes":[{"nodes":${nodes.indices.toList()}}],"nodes":[${nodes.joinToString(",")}],"meshes":[{"primitives":[${prims.joinToString(",")}]$weights}],"materials":[${mats.joinToString(",")}],"textures":[${textures.joinToString(",")}],"samplers":[{"magFilter":9729,"minFilter":9987}],"images":[${images.joinToString(",")}],"accessors":[${accs.joinToString(",")}],"bufferViews":[${views.joinToString(",")}],"buffers":[{"byteLength":$size}]$skin$extra}""".toByteArray()
        val jp = js + ByteArray(pad(js.size) - js.size) { 32 }; val h = ByteBuffer.allocate(20).order(ByteOrder.LITTLE_ENDIAN).putInt(0x46546C67).putInt(2).putInt(28 + jp.size + size).putInt(jp.size).putInt(0x4E4F534A)
        out.write(h.array()); out.write(jp); out.write(ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putInt(size).putInt(0x004E4942).array()); for (b in blobs) { out.write(b); repeat(pad(b.size) - b.size) { out.write(0) } }; out.flush()
    }
    /** Una matrice 3×4 per righe divisa in spostamento, rotazione (x, y, z, w) e scala. */
    internal fun parts(a: FloatArray, o: Int): FloatArray { val s = FloatArray(3) { c -> sqrt((0..2).sumOf { (a[o + it * 4 + c] * a[o + it * 4 + c]).toDouble() }).toFloat() }
        fun m(r: Int, c: Int) = a[o + r * 4 + c]
        val det = m(0, 0) * (m(1, 1) * m(2, 2) - m(1, 2) * m(2, 1)) - m(0, 1) * (m(1, 0) * m(2, 2) - m(1, 2) * m(2, 0)) + m(0, 2) * (m(1, 0) * m(2, 1) - m(1, 1) * m(2, 0)); if (det < 0) s[0] = -s[0]
        if (s.any { it == 0f }) return floatArrayOf(m(0, 3), m(1, 3), m(2, 3), 0f, 0f, 0f, 1f, s[0], s[1], s[2]); fun q(r: Int, c: Int) = m(r, c) / s[c]
        val t = q(0, 0) + q(1, 1) + q(2, 2); val z = when { t > 0 -> { val k = sqrt(t + 1) * 2; floatArrayOf((q(2, 1) - q(1, 2)) / k, (q(0, 2) - q(2, 0)) / k, (q(1, 0) - q(0, 1)) / k, k / 4) }
            q(0, 0) > q(1, 1) && q(0, 0) > q(2, 2) -> { val k = sqrt(1 + q(0, 0) - q(1, 1) - q(2, 2)) * 2; floatArrayOf(k / 4, (q(0, 1) + q(1, 0)) / k, (q(0, 2) + q(2, 0)) / k, (q(2, 1) - q(1, 2)) / k) }
            q(1, 1) > q(2, 2) -> { val k = sqrt(1 + q(1, 1) - q(0, 0) - q(2, 2)) * 2; floatArrayOf((q(0, 1) + q(1, 0)) / k, k / 4, (q(1, 2) + q(2, 1)) / k, (q(0, 2) - q(2, 0)) / k) }
            else -> { val k = sqrt(1 + q(2, 2) - q(0, 0) - q(1, 1)) * 2; floatArrayOf((q(0, 2) + q(2, 0)) / k, (q(1, 2) + q(2, 1)) / k, k / 4, (q(1, 0) - q(0, 1)) / k) } }
        val l = sqrt(z[0] * z[0] + z[1] * z[1] + z[2] * z[2] + z[3] * z[3]); return floatArrayOf(m(0, 3), m(1, 3), m(2, 3), z[0] / l, z[1] / l, z[2] / l, z[3] / l, s[0], s[1], s[2]) }

    /** Nomi validi e tutti diversi per i file e gli oggetti di ogni parte. */
    private fun labels(m: Mesh): List<String> { val seen = HashSet<String>(); return m.pieces.map { p -> val b = java.text.Normalizer.normalize(p.name, java.text.Normalizer.Form.NFD).replace(Regex("[^A-Za-z0-9_]+"), "").let { if (it.isEmpty() || it[0].isDigit()) "Parte$it" else it }; var n = b; var k = 2; while (!seen.add(n.lowercase())) n = "${b}_${k++}"; n } }

    fun writeObj(m0: Mesh, sheets: List<Sheet>, name: String, out: OutputStream) { val m = m0.rest; val base = name.replace(Regex("[^A-Za-z0-9_-]"), "_").ifEmpty { "modello" }; val z = ZipOutputStream(out); fun entry(n: String, b: ByteArray) { z.putNextEntry(ZipEntry(n)); z.write(b); z.closeEntry() }
        val one = m.pieces.size == 1; val names = labels(m); fun file(k: Int, what: String) = if (one) "$base$what" else "${base}_${names[k]}$what"
        val s = StringBuilder("# ProDraw\nmtllib $base.mtl\n"); val d = m.data; for (v in d.indices step 8) s.append("v ").append(d[v]).append(' ').append(d[v + 1]).append(' ').append(d[v + 2]).append('\n'); for (v in d.indices step 8) s.append("vt ").append(d[v + 6]).append(' ').append(1 - d[v + 7]).append('\n'); for (v in d.indices step 8) s.append("vn ").append(d[v + 3]).append(' ').append(d[v + 4]).append(' ').append(d[v + 5]).append('\n')
        m.pieces.forEachIndexed { k, p -> s.append("o ${if (one) base else names[k]}\nusemtl ${names[k]}\n"); for (t in p.from until p.to step 3) { s.append('f'); for (c in 0..2) { val i = m.idx[t + c] + 1; s.append(' ').append(i).append('/').append(i).append('/').append(i) }; s.append('\n') } }
        entry("$base.obj", s.toString().toByteArray()); entry("$base.mtl", m.pieces.indices.joinToString("\n") { k -> val f = sheets[k].finish; val p = m.pieces[k]; "newmtl ${names[k]}\nKd 1 1 1\nmap_Kd ${file(k, ".png")}\n${if (f.map == null) "Pm ${f.metal}\nPr ${f.rough}\n" else "map_Pm ${file(k, "_${tr("metallo")}.png")}\nmap_Pr ${file(k, "_${tr("ruvido")}.png")}\n"}${p.relief?.let { "norm ${file(k, "_${tr("rilievo")}.${ext(it)}")}\n" } ?: ""}" }.toByteArray())
        m.pieces.forEachIndexed { i, p -> entry(file(i, ".png"), sheets[i].png); p.relief?.let { entry(file(i, "_${tr("rilievo")}.${ext(it)}"), it) }
            sheets[i].finish.map?.let { b -> for ((n, k) in listOf(tr("metallo") to 16, tr("ruvido") to 8)) entry(file(i, "_$n.png"), channel(b, k)) } }; z.finish(); z.flush() }

    private fun png(b: Bitmap) = ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
    /** Un canale di un'immagine, in grigio. */
    private fun channel(b: Bitmap, shift: Int): ByteArray { val q = IntArray(b.width * b.height); b.getPixels(q, 0, b.width, 0, 0, b.width, b.height); for (x in q.indices) q[x] = (255 shl 24) or (q[x] ushr shift and 255) * 0x10101; return png(Bitmap.createBitmap(q, b.width, b.height, Bitmap.Config.ARGB_8888)) }

    /** Le texture una per una, in un archivio: un'immagine per ogni qualità di ogni parte. Dove il materiale non è dipinto l'immagine è di un grigio uniforme, grande come quella del colore. */
    fun writeTextures(m: Mesh, sheets: List<Sheet>, name: String, out: OutputStream) { val z = ZipOutputStream(out).apply { setLevel(1) }; val used = HashSet<String>(); fun entry(n: String, b: ByteArray) { z.putNextEntry(ZipEntry(n)); z.write(b); z.closeEntry() }
        fun clean(s: String) = s.replace(Regex("[^\\p{L}\\p{N} _-]"), "").trim().take(60)
        m.pieces.forEachIndexed { i, p -> val s = sheets[i]; val f = s.finish; val base = (if (m.pieces.size == 1) clean(name).ifEmpty { tr("Modello") } else clean(p.name).ifEmpty { tr("Parte") }).let { b -> var n = b; var k = 2; while (!used.add(n.lowercase())) n = "$b ${k++}"; n }
            entry("$base - ${tr("colore")}.png", s.png); val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }; android.graphics.BitmapFactory.decodeByteArray(s.png, 0, s.png.size, o)
            for ((n, k, v) in listOf(Triple(tr("metallo"), 16, f.metal), Triple(tr("ruvidità"), 8, f.rough))) entry("$base - $n.png", f.map?.let { channel(it, k) } ?: Bitmap.createBitmap(max(1, o.outWidth), max(1, o.outHeight), Bitmap.Config.ARGB_8888).let { b -> val g = (v * 255 + .5f).toInt().coerceIn(0, 255); b.eraseColor((255 shl 24) or g * 0x10101); png(b).also { b.recycle() } })
            p.relief?.let { entry("$base - ${tr("rilievo")}.${ext(it)}", it) }; p.shade?.let { entry("$base - ${tr("ombre")}.${ext(it)}", it) } }
        z.finish(); z.flush() }

    /** USDZ: una scena in forma di testo più le immagini, in un archivio non compresso con i dati allineati a 64 byte. Una superficie per ogni parte, ferma. */
    fun writeUsdz(m0: Mesh, sheets: List<Sheet>, name: String, out: OutputStream) { val m = m0.rest; val d = m.data; val names = labels(m); val s = StringBuilder(m.count * 90 + m.idx.size * 8); val files = ArrayList<Pair<String, ByteArray>>()
        s.append("#usda 1.0\n(\n    defaultPrim = \"Modello\"\n    metersPerUnit = 0.1\n    upAxis = \"Y\"\n    doc = ${JSONObject.quote("ProDraw: " + name.filter { it >= ' ' }).replace("\\/", "/")}\n)\n\ndef Xform \"Modello\" (\n    kind = \"component\"\n)\n{\n    def Scope \"Forme\"\n    {\n")
        m.pieces.forEachIndexed { k, p -> // ogni superficie porta con sé solo i suoi vertici
            val own = IntArray(m.count) { -1 }; val list = IntArray(m.count); var n = 0; for (i in p.from until p.to) { val v = m.idx[i]; if (own[v] < 0) { own[v] = n; list[n++] = v } }
            fun rows(o: Int) { s.append('['); for (i in 0 until n) { val v = list[i] * 8; if (i > 0) s.append(", "); s.append('(').append(d[v + o]).append(", ").append(d[v + o + 1]).append(", ").append(d[v + o + 2]).append(')') }; s.append(']') }
            s.append("        def Mesh \"${names[k]}\" (\n            prepend apiSchemas = [\"MaterialBindingAPI\"]\n        )\n        {\n            uniform bool doubleSided = 1\n            uniform token subdivisionScheme = \"none\"\n            rel material:binding = </Modello/Materiali/${names[k]}>\n            int[] faceVertexCounts = [")
            for (i in p.from until p.to step 3) s.append(if (i > p.from) ", 3" else "3"); s.append("]\n            int[] faceVertexIndices = ["); for (i in p.from until p.to) { if (i > p.from) s.append(", "); s.append(own[m.idx[i]]) }
            s.append("]\n            point3f[] points = "); rows(0); s.append("\n            normal3f[] normals = "); rows(3); s.append(" (\n                interpolation = \"vertex\"\n            )\n            texCoord2f[] primvars:st = ["); for (i in 0 until n) { val v = list[i] * 8; if (i > 0) s.append(", "); s.append('(').append(d[v + 6]).append(", ").append(1 - d[v + 7]).append(')') }
            s.append("] (\n                interpolation = \"vertex\"\n            )\n        }\n\n") }
        s.append("    }\n\n    def Scope \"Materiali\"\n    {\n")
        m.pieces.forEachIndexed { k, p -> val at = "/Modello/Materiali/${names[k]}"; val f = sheets[k].finish; val sh = f.map?.let(::shinePng)
            s.append("        def Material \"${names[k]}\"\n        {\n            token outputs:surface.connect = <$at/Superficie.outputs:surface>\n\n            def Shader \"Superficie\"\n            {\n                uniform token info:id = \"UsdPreviewSurface\"\n                color3f inputs:diffuseColor.connect = <$at/Tinta.outputs:rgb>\n")
            if (sh == null) s.append("                float inputs:metallic = ${f.metal}\n                float inputs:roughness = ${f.rough}\n") else s.append("                float inputs:metallic.connect = <$at/Finitura.outputs:b>\n                float inputs:roughness.connect = <$at/Finitura.outputs:g>\n")
            if (p.relief != null) s.append("                normal3f inputs:normal.connect = <$at/Rilievo.outputs:rgb>\n"); if (p.shade != null) s.append("                float inputs:occlusion.connect = <$at/Ombra.outputs:r>\n")
            s.append("                token outputs:surface\n            }\n\n            def Shader \"Coordinate\"\n            {\n                uniform token info:id = \"UsdPrimvarReader_float2\"\n                string inputs:varname = \"st\"\n                float2 outputs:result\n            }\n")
            fun image(n: String, b: ByteArray, space: String, outs: String) { val file = "texture/${names[k]}_${n.lowercase()}.${ext(b)}"; files += file to b; s.append("\n            def Shader \"$n\"\n            {\n                uniform token info:id = \"UsdUVTexture\"\n                asset inputs:file = @$file@\n                token inputs:sourceColorSpace = \"$space\"\n                float2 inputs:st.connect = <$at/Coordinate.outputs:result>\n                token inputs:wrapS = \"clamp\"\n                token inputs:wrapT = \"clamp\"\n$outs            }\n") }
            image(tr("Tinta"), sheets[k].png, "sRGB", "                float3 outputs:rgb\n"); if (sh != null) image("Finitura", sh, "raw", "                float outputs:g\n                float outputs:b\n")
            p.relief?.let { image("Rilievo", it, "raw", "                float4 inputs:scale = (2, 2, 2, 1)\n                float4 inputs:bias = (-1, -1, -1, 0)\n                float3 outputs:rgb\n") }; p.shade?.let { image("Ombra", it, "raw", "                float outputs:r\n") }; s.append("        }\n\n") }
        s.append("    }\n}\n"); files.add(0, "modello.usda" to s.toString().toByteArray())
        val dir = ByteArrayOutputStream(); var at = 0; fun le(n: Int, f: (ByteBuffer) -> Unit) = ByteBuffer.allocate(n).order(ByteOrder.LITTLE_ENDIAN).also(f).array()
        for ((n, b) in files) { val nb = n.toByteArray(); val crc = java.util.zip.CRC32().apply { update(b) }.value.toInt(); var pad = (64 - (at + 30 + nb.size) % 64) % 64; if (pad in 1..3) pad += 64
            fun common(q: ByteBuffer, extra: Int) { q.putShort(20).putShort(0).putShort(0).putShort(0).putShort(0x21).putInt(crc).putInt(b.size).putInt(b.size).putShort(nb.size.toShort()).putShort(extra.toShort()) }
            out.write(le(30) { it.putInt(0x04034B50); common(it, pad) }); out.write(nb); if (pad > 0) out.write(le(pad) { it.putShort(0x1986).putShort((pad - 4).toShort()) }); out.write(b)
            dir.write(le(46) { it.putInt(0x02014B50).putShort(20); common(it, 0); it.putShort(0).putShort(0).putShort(0).putInt(0).putInt(at) }); dir.write(nb); at += 30 + nb.size + pad + b.size }
        out.write(dir.toByteArray()); out.write(le(22) { it.putInt(0x06054B50).putShort(0).putShort(0).putShort(files.size.toShort()).putShort(files.size.toShort()).putInt(dir.size()).putInt(at).putShort(0) }); out.flush() }
}
