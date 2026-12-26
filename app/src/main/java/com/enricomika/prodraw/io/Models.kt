package com.enricomika.prodraw.io

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import com.enricomika.prodraw.engine.Mesh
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

/** Modello letto da un file, con i suoi colori già distribuiti sulla texture (nulli se non ne aveva). */
class Imported(val mesh: Mesh, val paint: Bitmap?, val notes: List<String>, val finish: Finish = Finish())

/** Quanto la superficie è metallica e ruvida, da 0 a 1. [map]: punto per punto, metallo nel rosso e ruvidità nel verde. */
class Finish(val metal: Float = 0f, val rough: Float = ROUGH, val map: Bitmap? = null) { companion object { const val ROUGH = .6f } }

/** Lettura e scrittura dei modelli: OBJ (anche in uno ZIP con materiali e immagini), glTF, GLB e USDZ. */
object Models {
    private const val MAX = 500_000
    /** Triangoli sciolti di un materiale. */
    private class Part(val mat: Int) { var pos = FloatArray(4096); var nrm = FloatArray(4096); var uv = FloatArray(4096); var n = 0; var hasN = true; var hasT = true
        fun add(x: Float, y: Float, z: Float, a: Float, b: Float, c: Float, u: Float, v: Float) { if ((n + 1) * 3 > pos.size) { pos = pos.copyOf(pos.size * 2); nrm = nrm.copyOf(pos.size); uv = uv.copyOf(pos.size) }
            pos[n * 3] = x; pos[n * 3 + 1] = y; pos[n * 3 + 2] = z; nrm[n * 3] = a; nrm[n * 3 + 1] = b; nrm[n * 3 + 2] = c; uv[n * 2] = u; uv[n * 2 + 1] = v; n++; check(n <= MAX * 3) { "Modello troppo complesso: al massimo mezzo milione di triangoli" } } }
    /** Un canale (0 rosso, 1 verde, 2 blu) di un'immagine. */
    private class Chan(val image: ByteArray, val of: Int)
    private class Mat(val color: Int?, val image: ByteArray?, val metal: Float? = null, val rough: Float? = null, val metalMap: Chan? = null, val roughMap: Chan? = null) { val shiny get() = metal != null || rough != null || metalMap != null || roughMap != null }
    private val KINDS = setOf("obj", "gltf", "glb", "usd", "usda", "usdc", "usdz")

    fun isModel(name: String, b: ByteArray, n: Int): Boolean { val x = name.substringAfterLast('.').lowercase(); return x in setOf("obj", "gltf", "glb", "usdz", "usdc", "usda", "usd", "stl", "fbx") || n >= 4 && String(b, 0, 4, Charsets.ISO_8859_1) == "glTF" }

    /** Vero se l'archivio contiene un modello e non un disegno. */
    fun inZip(names: Collection<String>) = names.any { it.substringAfterLast('.').lowercase() in KINDS }

    /** I file di un archivio, saltando quelli che non servono. */
    fun unzip(b: ByteArray): Map<String, ByteArray> { val o = LinkedHashMap<String, ByteArray>(); var total = 0L; ZipInputStream(ByteArrayInputStream(b)).use { z -> while (true) { val e = z.nextEntry ?: break; if (e.isDirectory) continue; if (e.name.substringAfterLast('.').lowercase() !in KINDS + setOf("mtl", "bin", "png", "jpg", "jpeg", "webp")) continue
        val s = ByteArrayOutputStream(); val k = ByteArray(1 shl 16); while (true) { val n = z.read(k); if (n < 0) break; total += n; check(total < 400L shl 20) { "Archivio troppo grande" }; s.write(k, 0, n) }; o[e.name] = s.toByteArray() } }; return o }

    fun read(name: String, b: ByteArray, side: Int): Imported {
        val sig = if (b.size >= 4) String(b, 0, 4, Charsets.ISO_8859_1) else ""; val ext = name.substringAfterLast('.').lowercase()
        if (ext == "fbx") error("I file FBX non si possono leggere: esporta il modello come OBJ o GLB")
        if (sig == "glTF") return gltf(b, emptyMap(), side)
        if (Usd.isUsd(b)) return usd(b, emptyMap(), side)
        if (sig.startsWith("PK")) { val f = unzip(b); val all = f.keys.filter { it.substringAfterLast('.').lowercase() in KINDS }
            if (all.any { it.substringAfterLast('.').lowercase().startsWith("usd") }) return usdz(all, f, side)
            val k = all.maxByOrNull { f.getValue(it).size } ?: error("Nell'archivio non c'è un modello OBJ, glTF, GLB o USD")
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
                "usemtl" -> { val m = l.substringAfter("usemtl").trim(); cur = parts.getOrPut(m) { Part(parts.size) } }
                "mtllib" -> find(files, l.substringAfter("mtllib").trim())?.let { mats.putAll(mtl(String(it), files)) }
                "f" -> { val p = cur ?: parts.getOrPut("") { Part(parts.size) }.also { cur = it }; val c = ArrayList<IntArray>(4)
                    while (s.hasMoreTokens()) { val q = s.nextToken().split('/'); fun ix(k: Int, n: Int): Int { val x = q.getOrNull(k)?.toIntOrNull() ?: return -1; return if (x < 0) n + x else x - 1 }; c += intArrayOf(ix(0, v.n / 3), ix(1, t.n / 2), ix(2, nn.n / 3)) }
                    for (k in 1 until c.size - 1) for (q in arrayOf(c[0], c[k], c[k + 1])) { val i = q[0] * 3; check(i >= 0 && i + 2 < v.n) { "File OBJ danneggiato" }; val j = q[1]; val m = q[2]; val ht = j >= 0 && j * 2 + 1 < t.n; val hn = m >= 0 && m * 3 + 2 < nn.n; if (!ht) p.hasT = false; if (!hn) p.hasN = false
                        p.add(v.a[i], v.a[i + 1], v.a[i + 2], if (hn) nn.a[m * 3] else 0f, if (hn) nn.a[m * 3 + 1] else 0f, if (hn) nn.a[m * 3 + 2] else 0f, if (ht) t.a[j * 2] else 0f, if (ht) 1 - t.a[j * 2 + 1] else 0f) } } } } }
        return join(parts.values.filter { it.n > 0 }, parts.entries.associate { it.value.mat to mats[it.key] }, side, emptyList())
    }

    private fun mtl(s: String, files: Map<String, ByteArray>): Map<String, Mat> { val o = HashMap<String, Mat>(); var name = ""; var color: Int? = null; var img: ByteArray? = null; var me: Float? = null; var ro: Float? = null; var mm: ByteArray? = null; var rm: ByteArray? = null
        fun end() { if (name.isNotEmpty()) o[name] = Mat(color, img, me, ro, mm?.let { Chan(it, 0) }, rm?.let { Chan(it, 0) }) }
        fun map(l: String, k: String) = find(files, l.trim().substringAfter(k).trim()) ?: find(files, l.trim().substringAfterLast(' '))
        for (l in s.lines()) { val w = l.trim().split(Regex("\\s+")); when (w[0]) { "newmtl" -> { end(); name = l.substringAfter("newmtl").trim(); color = null; img = null; me = null; ro = null; mm = null; rm = null }; "Kd" -> if (w.size > 3) color = rgb(w[1].toDoubleOrNull() ?: .8, w[2].toDoubleOrNull() ?: .8, w[3].toDoubleOrNull() ?: .8); "map_Kd" -> img = map(l, "map_Kd"); "Pm" -> me = w.getOrNull(1)?.toFloatOrNull(); "Pr" -> ro = w.getOrNull(1)?.toFloatOrNull(); "map_Pm" -> mm = map(l, "map_Pm"); "map_Pr" -> rm = map(l, "map_Pr") } }; end(); return o }

    // ---- STL: solo forma, le coordinate si calcolano ----

    private fun stl(b: ByteArray): Imported { val p = Part(0); p.hasN = false; p.hasT = false; val q = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN)
        if (b.size >= 84 && 84L + q.getInt(80).toLong() * 50 == b.size.toLong()) for (i in 0 until q.getInt(80)) for (k in 1..3) { val a = 84 + i * 50 + k * 12; p.add(q.getFloat(a), q.getFloat(a + 8), -q.getFloat(a + 4), 0f, 0f, 0f, 0f, 0f) }
        else for (l in String(b).lineSequence()) { val w = l.trim(); if (w.startsWith("vertex")) { val s = StringTokenizer(w); s.nextToken(); val x = s.nextToken().toFloat(); val y = s.nextToken().toFloat(); val z = s.nextToken().toFloat(); p.add(x, z, -y, 0f, 0f, 0f, 0f, 0f) } }
        return join(listOf(p), emptyMap(), 0, emptyList()) }

    // ---- glTF ----

    private fun gltf(b: ByteArray, files: Map<String, ByteArray>, side: Int): Imported {
        var js = b; var bin: ByteArray? = null
        if (b.size > 12 && String(b, 0, 4, Charsets.ISO_8859_1) == "glTF") { val q = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN); check(q.getInt(4) == 2) { "Versione di glTF non riconosciuta" }; var p = 12; while (p + 8 <= b.size) { val n = q.getInt(p); val type = q.getInt(p + 4); check(n >= 0 && p + 8L + n <= b.size) { "File GLB danneggiato" }; val c = b.copyOfRange(p + 8, p + 8 + n); if (type == 0x4E4F534A) js = c else if (type == 0x004E4942) bin = c; p += 8 + n } }
        val j = JSONObject(String(js)); val req = j.optJSONArray("extensionsRequired")
        for (i in 0 until (req?.length() ?: 0)) { val x = req!!.getString(i); if ("draco" in x || "meshopt" in x || "basisu" in x) error("Il modello è compresso (${x.substringAfterLast('_')}): esportalo senza compressione") }
        fun uri(u: String): ByteArray = if (u.startsWith("data:")) android.util.Base64.decode(u.substringAfter(','), android.util.Base64.DEFAULT)
            else find(files, android.net.Uri.decode(u)) ?: error("Manca il file “${u.substringAfterLast('/')}”: usa un GLB, o uno ZIP con tutti i file")
        fun list(k: String) = j.optJSONArray(k) ?: JSONArray()
        val bufs = HashMap<Int, ByteArray>()
        fun buf(i: Int) = bufs.getOrPut(i) { val x = list("buffers").getJSONObject(i); if (x.has("uri")) uri(x.getString("uri")) else checkNotNull(bin) { "File GLB danneggiato" } }
        fun acc(i: Int): Pair<Int, FloatArray> { val a = list("accessors").getJSONObject(i); val n = a.getInt("count"); val c = when (a.getString("type")) { "SCALAR" -> 1; "VEC2" -> 2; "VEC3" -> 3; "VEC4" -> 4; else -> error("File glTF non valido") }; val o = FloatArray(n * c); if (!a.has("bufferView")) return c to o; val v = list("bufferViews").getJSONObject(a.getInt("bufferView")); val q = ByteBuffer.wrap(buf(v.getInt("buffer"))).order(ByteOrder.LITTLE_ENDIAN)
            val type = a.getInt("componentType"); val size = when (type) { 5126, 5125 -> 4; 5122, 5123 -> 2; else -> 1 }; val st = v.optInt("byteStride").takeIf { it > 0 } ?: (c * size); val at = v.optInt("byteOffset") + a.optInt("byteOffset"); val norm = a.optBoolean("normalized")
            for (k in 0 until n) for (m in 0 until c) { val p = at + k * st + m * size; o[k * c + m] = when (type) { 5126 -> q.getFloat(p); 5125 -> q.getInt(p).toFloat(); 5123 -> (q.getShort(p).toInt() and 0xFFFF).let { if (norm) it / 65535f else it.toFloat() }; 5122 -> q.getShort(p).let { if (norm) max(-1f, it / 32767f) else it.toFloat() }; 5121 -> (q.get(p).toInt() and 255).let { if (norm) it / 255f else it.toFloat() }; else -> q.get(p).let { if (norm) max(-1f, it / 127f) else it.toFloat() } } }
            return c to o }
        // Gli indici interi non passano dai numeri con la virgola, che oltre 16 milioni perdono precisione.
        fun ints(i: Int): IntArray { val a = list("accessors").getJSONObject(i); if (a.getInt("componentType") != 5125) return acc(i).second.let { f -> IntArray(f.size) { f[it].toInt() } }; val v = list("bufferViews").getJSONObject(a.getInt("bufferView")); val q = ByteBuffer.wrap(buf(v.getInt("buffer"))).order(ByteOrder.LITTLE_ENDIAN); val at = v.optInt("byteOffset") + a.optInt("byteOffset"); return IntArray(a.getInt("count")) { q.getInt(at + it * 4) } }
        val parts = LinkedHashMap<Int, Part>(); val nodes = list("nodes"); val notes = ArrayList<String>()
        fun mesh(i: Int, m: FloatArray) { val ps = list("meshes").getJSONObject(i).getJSONArray("primitives")
            for (k in 0 until ps.length()) { val p = ps.getJSONObject(k); val mode = p.optInt("mode", 4); if (mode !in 4..6) continue; val at = p.getJSONObject("attributes"); if (!at.has("POSITION")) continue; val pos = acc(at.getInt("POSITION")).second; val nrm = if (at.has("NORMAL")) acc(at.getInt("NORMAL")).second else null; val uv = if (at.has("TEXCOORD_0")) acc(at.getInt("TEXCOORD_0")).second else null
                val ix = if (p.has("indices")) ints(p.getInt("indices")) else IntArray(pos.size / 3) { it }; val mat = p.optInt("material", -1); val o = parts.getOrPut(mat) { Part(mat) }; if (nrm == null) o.hasN = false; if (uv == null) o.hasT = false
                // Le normali seguono la matrice dei cofattori, che resta giusta anche con scale diverse sui tre assi.
                val c = floatArrayOf(m[5] * m[10] - m[6] * m[9], m[6] * m[8] - m[4] * m[10], m[4] * m[9] - m[5] * m[8], m[2] * m[9] - m[1] * m[10], m[0] * m[10] - m[2] * m[8], m[1] * m[8] - m[0] * m[9], m[1] * m[6] - m[2] * m[5], m[2] * m[4] - m[0] * m[6], m[0] * m[5] - m[1] * m[4]); val flip = m[0] * c[0] + m[1] * c[1] + m[2] * c[2] < 0
                fun put(v: Int) { check(v >= 0 && v * 3 + 2 < pos.size) { "File glTF danneggiato" }; val x = pos[v * 3]; val y = pos[v * 3 + 1]; val z = pos[v * 3 + 2]; val a = nrm?.get(v * 3) ?: 0f; val b1 = nrm?.get(v * 3 + 1) ?: 0f; val d = nrm?.get(v * 3 + 2) ?: 0f; val nx = c[0] * a + c[3] * b1 + c[6] * d; val ny = c[1] * a + c[4] * b1 + c[7] * d; val nz = c[2] * a + c[5] * b1 + c[8] * d; val l = sqrt(nx * nx + ny * ny + nz * nz).takeIf { it > 0f } ?: 1f
                    o.add(m[0] * x + m[4] * y + m[8] * z + m[12], m[1] * x + m[5] * y + m[9] * z + m[13], m[2] * x + m[6] * y + m[10] * z + m[14], nx / l, ny / l, nz / l, uv?.get(v * 2) ?: 0f, uv?.get(v * 2 + 1) ?: 0f) }
                val n = if (mode == 4) ix.size / 3 else ix.size - 2; for (t in 0 until n) { val (p0, p1, p2) = when (mode) { 4 -> Triple(ix[t * 3], ix[t * 3 + 1], ix[t * 3 + 2]); 5 -> if (t % 2 == 0) Triple(ix[t], ix[t + 1], ix[t + 2]) else Triple(ix[t + 1], ix[t], ix[t + 2]); else -> Triple(ix[0], ix[t + 1], ix[t + 2]) }; put(p0); if (flip) { put(p2); put(p1) } else { put(p1); put(p2) } } } }
        fun mul(a: FloatArray, b: FloatArray) = FloatArray(16) { i -> val c = i / 4; val r = i % 4; (0..3).sumOf { (a[it * 4 + r] * b[c * 4 + it]).toDouble() }.toFloat() }
        fun walk(i: Int, up: FloatArray, depth: Int) { check(depth < 200) { "File glTF danneggiato" }; val n = nodes.getJSONObject(i); fun arr(k: String, d: FloatArray) = n.optJSONArray(k)?.let { a -> FloatArray(a.length()) { a.getDouble(it).toFloat() } } ?: d
            val m = if (n.has("matrix")) arr("matrix", up) else { val t = arr("translation", floatArrayOf(0f, 0f, 0f)); val (x, y, z, w) = arr("rotation", floatArrayOf(0f, 0f, 0f, 1f)).toList(); val s = arr("scale", floatArrayOf(1f, 1f, 1f))
                floatArrayOf((1 - 2 * (y * y + z * z)) * s[0], 2 * (x * y + z * w) * s[0], 2 * (x * z - y * w) * s[0], 0f, 2 * (x * y - z * w) * s[1], (1 - 2 * (x * x + z * z)) * s[1], 2 * (y * z + x * w) * s[1], 0f, 2 * (x * z + y * w) * s[2], 2 * (y * z - x * w) * s[2], (1 - 2 * (x * x + y * y)) * s[2], 0f, t[0], t[1], t[2], 1f) }
            val g = mul(up, m); if (n.has("mesh")) mesh(n.getInt("mesh"), g); val k = n.optJSONArray("children"); if (k != null) for (q in 0 until k.length()) walk(k.getInt(q), g, depth + 1) }
        val one = FloatArray(16) { if (it % 5 == 0) 1f else 0f }; val sc = list("scenes"); val roots = if (sc.length() > 0) sc.getJSONObject(j.optInt("scene")).optJSONArray("nodes") else null
        if (roots != null) for (i in 0 until roots.length()) walk(roots.getInt(i), one, 0) else for (i in 0 until list("meshes").length()) mesh(i, one)
        val mats = HashMap<Int, Mat?>(); for (k in parts.keys) if (k >= 0) { val m = list("materials").getJSONObject(k); val p = m.optJSONObject("pbrMetallicRoughness"); val c = p?.optJSONArray("baseColorFactor"); val tx = p?.optJSONObject("baseColorTexture")
            fun image(x: JSONObject?) = x?.let { t -> runCatching { val im = list("images").getJSONObject(list("textures").getJSONObject(t.getInt("index")).getInt("source")); if (im.has("uri")) uri(im.getString("uri")) else { val v = list("bufferViews").getJSONObject(im.getInt("bufferView")); val o = v.optInt("byteOffset"); buf(v.getInt("buffer")).copyOfRange(o, o + v.getInt("byteLength")) } }.getOrElse { notes += "una texture non è leggibile"; null } }
            val img = image(tx); val mr = image(p?.optJSONObject("metallicRoughnessTexture"))
            mats[k] = Mat(c?.let { rgb(gamma(it.getDouble(0)), gamma(it.getDouble(1)), gamma(it.getDouble(2))) }, img, p?.optDouble("metallicFactor", 1.0)?.toFloat(), p?.optDouble("roughnessFactor", 1.0)?.toFloat(), mr?.let { Chan(it, 2) }, mr?.let { Chan(it, 1) }) }
        return join(parts.values.filter { it.n > 0 }, mats, side, notes.distinct())
    }

    // ---- unione dei materiali ----

    private fun join(parts: List<Part>, mats: Map<Int, Mat?>, side: Int, notes: List<String>): Imported {
        check(parts.isNotEmpty()) { EMPTY }; val total = parts.sumOf { it.n }; val hasT = parts.all { it.hasT }; val hasN = parts.all { it.hasN }
        val pos = FloatArray(total * 3); val nrm = if (hasN) FloatArray(total * 3) else null; var at = 0; for (p in parts) { p.pos.copyInto(pos, at * 3, 0, p.n * 3); if (nrm != null) p.nrm.copyInto(nrm, at * 3, 0, p.n * 3); at += p.n }
        val extra = ArrayList(notes)
        val uv = if (hasT) FloatArray(total * 2) else Mesh.unwrap(pos)
        // Le immagini ripetute (coordinate fuori da 0..1) si riportano dentro, triangolo per triangolo.
        if (hasT) { at = 0; for (p in parts) { for (t in 0 until p.n / 3) { val i = t * 6; val du = floor((p.uv[i] + p.uv[i + 2] + p.uv[i + 4]) / 3); val dv = floor((p.uv[i + 1] + p.uv[i + 3] + p.uv[i + 5]) / 3); for (k in 0..2) { uv[at * 2 + i + k * 2] = (p.uv[i + k * 2] - du).coerceIn(0f, 1f); uv[at * 2 + i + k * 2 + 1] = (p.uv[i + k * 2 + 1] - dv).coerceIn(0f, 1f) } }; at += p.n } }
        val grid = if (hasT && parts.size > 1 && overlap(parts, uv)) ceil(sqrt(parts.size.toFloat())).toInt() else 1
        fun sheet(on: Boolean) = if (side > 0 && on) Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888) else null
        val paint = sheet(parts.any { mats[it.mat]?.let { m -> m.image != null || m.color != null } == true }); val look = parts.map { mats[it.mat] }; val px = side.toFloat() / grid; val m = if (grid > 1) .006f else 0f
        fun metal(x: Mat?) = x?.metal ?: if (x?.metalMap != null) 1f else 0f
        fun rough(x: Mat?) = x?.rough ?: if (x?.roughMap != null) 1f else Finish.ROUGH
        val varied = look.any { it?.metalMap != null || it?.roughMap != null } || look.distinctBy { metal(it) to rough(it) }.size > 1; val shine = sheet(varied && look.any { it?.shiny == true })
        at = 0
        parts.forEachIndexed { i, p -> val c = i % grid; val r = i / grid; if (grid > 1) for (k in at until at + p.n) { uv[k * 2] = (c + m + uv[k * 2] * (1 - 2 * m)) / grid; uv[k * 2 + 1] = (r + m + uv[k * 2 + 1] * (1 - 2 * m)) / grid }
            val x = mats[p.mat]; val color = x?.color ?: -1
            fun lay(b: Bitmap, img: Bitmap?, fill: Int?, tint: Int) { val cv = Canvas(b)
                if (grid > 1) cv.clipRect(c * px, r * px, (c + 1) * px, (r + 1) * px) else if (parts.size > 1) cv.clipPath(android.graphics.Path().apply { for (t in at until at + p.n step 3) { moveTo(uv[t * 2] * side, uv[t * 2 + 1] * side); lineTo(uv[t * 2 + 2] * side, uv[t * 2 + 3] * side); lineTo(uv[t * 2 + 4] * side, uv[t * 2 + 5] * side); close() } })
                if (img != null) { val o = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG); if (tint != -1) o.colorFilter = android.graphics.LightingColorFilter(tint and 0xFFFFFF, 0); val g = px * m; cv.drawBitmap(img, Rect(0, 0, img.width, img.height), android.graphics.RectF(c * px + g, r * px + g, (c + 1) * px - g, (r + 1) * px - g), o); img.recycle() } else if (fill != null) cv.drawColor(fill) }
            fun open(z: ByteArray?) = if (hasT) z?.let { BitmapFactory.decodeByteArray(it, 0, it.size) } else null
            if (paint != null) lay(paint, open(x?.image), x?.color, color)
            if (shine != null) lay(shine, if (hasT) shineOf(x, metal(x), rough(x)) else null, rgb(metal(x).toDouble(), rough(x).toDouble(), 0.0), -1)
            at += p.n }
        if (!hasT) extra += "non aveva coordinate per la texture: le ha create ProDraw"
        return Imported(Mesh.of(pos, nrm, uv).fitted(), paint, extra, if (varied) Finish(map = shine) else Finish(metal(look[0]), rough(look[0])))
    }

    /** Metallo e ruvidità, che possono stare in immagini diverse, in una sola. */
    private fun shineOf(x: Mat?, metal: Float, rough: Float): Bitmap? { if (x?.metalMap == null && x?.roughMap == null) return null
        fun open(c: Chan?) = c?.let { k -> BitmapFactory.decodeByteArray(k.image, 0, k.image.size) }
        val a = open(x.metalMap); val b = if (x.roughMap?.image === x.metalMap?.image) a else open(x.roughMap); val one = a ?: b ?: return null; val w = one.width; val h = one.height
        fun plane(s: Bitmap?, of: Int): IntArray? { if (s == null) return null; val t = if (s.width == w && s.height == h) s else Bitmap.createScaledBitmap(s, w, h, true); val p = IntArray(w * h); t.getPixels(p, 0, w, 0, 0, w, h); for (i in p.indices) p[i] = p[i] ushr (16 - of * 8) and 255; return p }
        val m = plane(a, x.metalMap?.of ?: 0); val r = plane(b, x.roughMap?.of ?: 0); return Bitmap.createBitmap(IntArray(w * h) { i -> (255 shl 24) or (((m?.get(i) ?: 255) * metal + .5f).toInt().coerceIn(0, 255) shl 16) or (((r?.get(i) ?: 255) * rough + .5f).toInt().coerceIn(0, 255) shl 8) }, w, h, Bitmap.Config.ARGB_8888) }

    // ---- USD ----

    /** Il modello può stare in più file dell'archivio: vale il primo, a meno che la forma non sia in un altro. */
    private fun usdz(all: List<String>, files: Map<String, ByteArray>, side: Int): Imported { val list = all.filter { it.substringAfterLast('.').lowercase().startsWith("usd") }; var bad: Throwable? = null
        for (k in list) { val b = files.getValue(k); if (!Usd.isUsd(b)) { if (k.endsWith("usdz", true)) return read(k, b, side); continue }; runCatching { return usd(b, files, side) }.onFailure { if (bad == null || it.message != EMPTY) bad = it } }
        throw bad ?: IllegalStateException("Nell'archivio non c'è un modello") }
    private const val EMPTY = "Nel file non c'è nessuna superficie"

    private fun usd(b: ByteArray, files: Map<String, ByteArray>, side: Int): Imported { val s = Usd.read(b); val parts = LinkedHashMap<String, Part>(); val notes = ArrayList<String>(); val left = HashSet<String>()
        fun mul(a: DoubleArray, b: DoubleArray) = DoubleArray(16) { i -> val c = i / 4; val r = i % 4; var v = 0.0; for (k in 0..3) v += a[k * 4 + r] * b[c * 4 + k]; v }
        fun one() = DoubleArray(16) { if (it % 5 == 0) 1.0 else 0.0 }
        fun turn(axis: Int, deg: Double): DoubleArray { val a = Math.toRadians(deg); val c = Math.cos(a); val d = Math.sin(a); val i = (axis + 1) % 3; val j = (axis + 2) % 3; return one().also { it[i * 4 + i] = c; it[i * 4 + j] = d; it[j * 4 + i] = -d; it[j * 4 + j] = c } }
        fun inverse(m: DoubleArray): DoubleArray { fun c(a: Int, b: Int, d: Int, e: Int) = m[a] * m[b] - m[d] * m[e]
            val o = one(); val det = m[0] * c(5, 10, 9, 6) - m[4] * c(1, 10, 9, 2) + m[8] * c(1, 6, 5, 2); if (det == 0.0) return o
            o[0] = c(5, 10, 9, 6) / det; o[4] = -c(4, 10, 8, 6) / det; o[8] = c(4, 9, 8, 5) / det; o[1] = -c(1, 10, 9, 2) / det; o[5] = c(0, 10, 8, 2) / det; o[9] = -c(0, 9, 8, 1) / det; o[2] = c(1, 6, 5, 2) / det; o[6] = -c(0, 6, 4, 2) / det; o[10] = c(0, 5, 4, 1) / det
            for (r in 0..2) o[12 + r] = -(o[r] * m[12] + o[4 + r] * m[13] + o[8 + r] * m[14]); return o }
        fun op(p: Usd.Prim, full: String): DoubleArray { val inv = full.startsWith("!invert!"); val n = full.removePrefix("!invert!"); val v = p.floats(n) ?: return one(); fun d(i: Int) = v.getOrElse(i) { 0f }.toDouble()
            val k = n.removePrefix("xformOp:").substringBefore(':'); val m = when (k) { "translate" -> one().also { for (i in 0..2) it[12 + i] = d(i) }; "scale" -> one().also { for (i in 0..2) it[i * 5] = if (v.size == 1) d(0) else d(i) }; "transform" -> if (v.size == 16) DoubleArray(16) { d(it) } else one()
                "orient" -> { val l = Math.sqrt((0..3).sumOf { d(it) * d(it) }).takeIf { it > 0 } ?: 1.0; val x = d(0) / l; val y = d(1) / l; val z = d(2) / l; val w = d(3) / l; doubleArrayOf(1 - 2 * (y * y + z * z), 2 * (x * y + z * w), 2 * (x * z - y * w), 0.0, 2 * (x * y - z * w), 1 - 2 * (x * x + z * z), 2 * (y * z + x * w), 0.0, 2 * (x * z + y * w), 2 * (y * z - x * w), 1 - 2 * (x * x + y * y), 0.0, 0.0, 0.0, 0.0, 1.0) }
                else -> if (k.startsWith("rotate")) { val ax = k.removePrefix("rotate"); var r = one(); for (c in ax) if (c in 'X'..'Z') r = mul(turn(c - 'X', if (ax.length == 1) d(0) else d(c - 'X')), r); r } else one() }
            return if (inv) inverse(m) else m }
        fun binding(p: Usd.Prim): String? { var q: Usd.Prim? = p; while (q != null) { q.links["material:binding"]?.firstOrNull()?.let { return it }; q = s.prims[q.parent] }; return null }
        fun mesh(p: Usd.Prim, m: DoubleArray) { val pos = p.floats("points") ?: return; val cnt = p.ints("faceVertexCounts") ?: return; val ix = p.ints("faceVertexIndices") ?: return; val kids = s.children[p.path].orEmpty()
            fun list(n: String, w: Int): ((Int, Int, Int) -> Int)? { val a = p.floats(n) ?: return null; if (a.isEmpty()) return null; val by = p.ints("$n:indices"); val how = p.interp[n] ?: "vertex"; return { corner, v, face -> val i = when (how) { "faceVarying" -> corner; "uniform" -> face; "constant" -> 0; else -> v }; (if (by != null) by.getOrElse(i) { -1 } else i).takeIf { it >= 0 && (it + 1) * w <= a.size } ?: -1 } }
            val nn = if (p.floats("primvars:normals")?.isNotEmpty() == true) "primvars:normals" else "normals"; val na = p.floats(nn); val nf = list(nn, 3)
            val tn = listOf("st", "UVMap", "st0", "st_0", "map1").map { "primvars:$it" }.firstOrNull { p.floats(it) != null } ?: p.values.keys.filter { it.startsWith("primvars:") && p.width[it] == 2 }.minOrNull(); val ta = tn?.let(p::floats); val tf = tn?.let { list(it, 2) }
            val own = HashMap<Int, String?>(); for (g in kids) if (g.type == "GeomSubset") { val b = g.links["material:binding"]?.firstOrNull() ?: continue; g.ints("indices")?.forEach { own[it] = b } }; val base = binding(p)
            val c = doubleArrayOf(m[5] * m[10] - m[6] * m[9], m[6] * m[8] - m[4] * m[10], m[4] * m[9] - m[5] * m[8], m[2] * m[9] - m[1] * m[10], m[0] * m[10] - m[2] * m[8], m[1] * m[8] - m[0] * m[9], m[1] * m[6] - m[2] * m[5], m[2] * m[4] - m[0] * m[6], m[0] * m[5] - m[1] * m[4])
            val flip = (m[0] * c[0] + m[1] * c[1] + m[2] * c[2] < 0) != (p.word("orientation") == "leftHanded"); var at = 0
            for (f in cnt.indices) { val n = cnt[f]; if (n >= 3 && at + n <= ix.size) { val key = (if (f in own) own[f] else base) ?: ""; val o = parts.getOrPut(key) { Part(parts.size) }; if (nf == null) o.hasN = false; if (tf == null) o.hasT = false
                fun put(corner: Int) { val v = ix[corner]; check(v >= 0 && v * 3 + 2 < pos.size) { "File USD danneggiato" }; val x = pos[v * 3]; val y = pos[v * 3 + 1]; val z = pos[v * 3 + 2]; val i = nf?.invoke(corner, v, f) ?: -1; val j = tf?.invoke(corner, v, f) ?: -1; if (nf != null && i < 0) o.hasN = false
                    val a = if (i < 0) 0f else na!![i * 3]; val b1 = if (i < 0) 0f else na!![i * 3 + 1]; val d = if (i < 0) 0f else na!![i * 3 + 2]; val nx = c[0] * a + c[3] * b1 + c[6] * d; val ny = c[1] * a + c[4] * b1 + c[7] * d; val nz = c[2] * a + c[5] * b1 + c[8] * d; val l = Math.sqrt(nx * nx + ny * ny + nz * nz).takeIf { it > 0 } ?: 1.0
                    o.add((m[0] * x + m[4] * y + m[8] * z + m[12]).toFloat(), (m[1] * x + m[5] * y + m[9] * z + m[13]).toFloat(), (m[2] * x + m[6] * y + m[10] * z + m[14]).toFloat(), (nx / l).toFloat(), (ny / l).toFloat(), (nz / l).toFloat(), if (j < 0) 0f else ta!![j * 2], if (j < 0) 0f else 1 - ta!![j * 2 + 1]) }
                for (k in 1 until n - 1) { put(at); if (flip) { put(at + k + 1); put(at + k) } else { put(at + k); put(at + k + 1) } } }; at += n } }
        fun walk(path: String, up: DoubleArray, depth: Int) { check(depth < 400) { "File USD danneggiato" }
            for (p in s.children[path].orEmpty()) { if (!p.def || !p.active || p.word("visibility") == "invisible" || p.word("purpose") in setOf("guide", "proxy")) continue; if (p.type in setOf("Sphere", "Cube", "Cylinder", "Cone", "Capsule", "PointInstancer")) left += p.type
                var m = up; val order = p.words("xformOpOrder").orEmpty(); if (order.firstOrNull() == "!resetXformStack!") m = one(); for (o in order) if (o != "!resetXformStack!") m = mul(m, op(p, o)); if (p.type == "Mesh") mesh(p, m); walk(p.path, m, depth + 1) } }
        walk("/", if (s.zUp) turn(0, -90.0) else one(), 0); check(parts.isNotEmpty()) { EMPTY }
        if (left.isNotEmpty()) notes += "alcune parti descritte come solidi perfetti non sono state importate"
        /** Segue i collegamenti fino a chi ha davvero il valore: un numero, o un'immagine con il suo canale. */
        fun source(node: String, name: String, depth: Int = 0): Any? { val p = s.prims[node] ?: return null; val l = p.links[name]?.firstOrNull() ?: return p.floats(name); if (depth > 20) return null; val to = l.substringBeforeLast('.'); val out = l.substringAfterLast('.'); val q = s.prims[to] ?: return null
            if (q.word("info:id") == "UsdUVTexture") { val f = q.word("inputs:file") ?: (source(to, "inputs:file", depth + 1) as? String); val b = f?.let { find(files, it.substringAfterLast('[').removeSuffix("]")) }; if (b == null) { notes += "una texture non è leggibile"; return p.floats(name) }; return Chan(b, when (out.substringAfterLast(':')) { "g" -> 1; "b" -> 2; else -> 0 }) }
            return if (out in q.links || out in q.values) source(to, out, depth + 1) else null }
        fun surface(m: String): String? { var node = m; var out = "outputs:surface"; repeat(10) { val p = s.prims[node] ?: return null; if (p.word("info:id") == "UsdPreviewSurface") return node; val l = p.links[out]?.firstOrNull() ?: return s.children[m]?.firstOrNull { it.word("info:id") == "UsdPreviewSurface" }?.path; node = l.substringBeforeLast('.'); out = l.substringAfterLast('.') }; return null }
        val mats = HashMap<Int, Mat?>(); for ((k, p) in parts) { val n = surface(k) ?: continue; fun num(x: Any?) = (x as? FloatArray)?.firstOrNull()
            val c = source(n, "inputs:diffuseColor"); val me = source(n, "inputs:metallic"); val ro = source(n, "inputs:roughness")
            mats[p.mat] = Mat((c as? FloatArray)?.takeIf { it.size == 3 }?.let { rgb(gamma(it[0].toDouble()), gamma(it[1].toDouble()), gamma(it[2].toDouble())) }, (c as? Chan)?.image, if (me is Chan) null else num(me) ?: 0f, if (ro is Chan) null else num(ro) ?: .5f, me as? Chan, ro as? Chan) }
        return join(parts.values.filter { it.n > 0 }, mats, side, notes.distinct()) }

    /** Vero se materiali diversi usano la stessa parte della texture, quindi servono riquadri separati. */
    private fun overlap(parts: List<Part>, uv: FloatArray): Boolean { val n = 128; val own = IntArray(n * n); var both = 0; var used = 0; var at = 0
        parts.forEachIndexed { i, p -> for (t in at until at + p.n step 3) for (k in 0..14) { val a = (k % 5 + .5f) / 5; val b = (k / 5 + .5f) / 3 * (1 - a); val c = 1 - a - b; val x = ((uv[t * 2] * a + uv[t * 2 + 2] * b + uv[t * 2 + 4] * c) * n).toInt().coerceIn(0, n - 1); val y = ((uv[t * 2 + 1] * a + uv[t * 2 + 3] * b + uv[t * 2 + 5] * c) * n).toInt().coerceIn(0, n - 1); val q = y * n + x; if (own[q] == 0) { own[q] = i + 1; used++ } else if (own[q] > 0 && own[q] != i + 1) { own[q] = -1; both++ } }; at += p.n }
        return both > used * .04f }

    // ---- file dell'app ----

    fun save(m: Mesh, f: File) { f.parentFile?.mkdirs(); val t = File(f.path + ".tmp"); DataOutputStream(BufferedOutputStream(DeflaterOutputStream(t.outputStream()), 1 shl 16)).use { o -> o.writeInt(1); o.writeInt(m.data.size); o.writeInt(m.idx.size); for (x in m.data) o.writeFloat(x); for (x in m.idx) o.writeInt(x) }; check(t.renameTo(f)) { "Salvataggio del modello non riuscito" } }
    fun load(f: File): Mesh = DataInputStream(BufferedInputStream(InflaterInputStream(f.inputStream()), 1 shl 16)).use { i -> check(i.readInt() == 1) { "Modello non riconosciuto" }; val a = i.readInt(); val b = i.readInt(); Mesh(FloatArray(a) { i.readFloat() }, IntArray(b) { i.readInt() }) }

    // ---- esportazione ----

    /** Come vogliono i modelli: ruvidità nel verde e metallo nel blu. */
    private fun shinePng(b: Bitmap): ByteArray { val p = IntArray(b.width * b.height); b.getPixels(p, 0, b.width, 0, 0, b.width, b.height); for (i in p.indices) p[i] = (255 shl 24) or (p[i] and 0xFF00) or (p[i] ushr 16 and 255); return ByteArrayOutputStream().also { Bitmap.createBitmap(p, b.width, b.height, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray() }

    fun writeGlb(m: Mesh, texture: ByteArray, name: String, out: OutputStream, fin: Finish = Finish()) {
        fun pad(n: Int) = (n + 3) / 4 * 4
        val sh = fin.map?.let(::shinePng); val st = pad(texture.size)
        val n = m.count; val vb = n * 32; val ib = m.idx.size * 4; val bin = ByteBuffer.allocate(vb + ib + st + pad(sh?.size ?: 0)).order(ByteOrder.LITTLE_ENDIAN); for (x in m.data) bin.putFloat(x); for (x in m.idx) bin.putInt(x); bin.put(texture); if (sh != null) { bin.position(vb + ib + st); bin.put(sh) }
        val lo = FloatArray(3) { Float.MAX_VALUE }; val hi = FloatArray(3) { -Float.MAX_VALUE }; for (v in m.data.indices step 8) for (k in 0..2) { lo[k] = min(lo[k], m.data[v + k]); hi[k] = max(hi[k], m.data[v + k]) }
        fun arr(f: FloatArray) = f.joinToString(",", "[", "]")
        val js = """{"asset":{"version":"2.0","generator":"ProDraw"},"scene":0,"scenes":[{"nodes":[0]}],"nodes":[{"mesh":0,"name":${JSONObject.quote(name)}}],"meshes":[{"primitives":[{"attributes":{"POSITION":0,"NORMAL":1,"TEXCOORD_0":2},"indices":3,"material":0}]}],"materials":[{"pbrMetallicRoughness":{"baseColorTexture":{"index":0},${if (sh != null) "\"metallicRoughnessTexture\":{\"index\":1}" else "\"metallicFactor\":${fin.metal},\"roughnessFactor\":${fin.rough}"}},"doubleSided":true}],"textures":[{"source":0,"sampler":0}${if (sh != null) ",{\"source\":1,\"sampler\":0}" else ""}],"samplers":[{"magFilter":9729,"minFilter":9987}],"images":[{"bufferView":2,"mimeType":"image/png"}${if (sh != null) ",{\"bufferView\":3,\"mimeType\":\"image/png\"}" else ""}],"accessors":[{"bufferView":0,"componentType":5126,"count":$n,"type":"VEC3","min":${arr(lo)},"max":${arr(hi)}},{"bufferView":0,"byteOffset":12,"componentType":5126,"count":$n,"type":"VEC3"},{"bufferView":0,"byteOffset":24,"componentType":5126,"count":$n,"type":"VEC2"},{"bufferView":1,"componentType":5125,"count":${m.idx.size},"type":"SCALAR"}],"bufferViews":[{"buffer":0,"byteLength":$vb,"byteStride":32,"target":34962},{"buffer":0,"byteOffset":$vb,"byteLength":$ib,"target":34963},{"buffer":0,"byteOffset":${vb + ib},"byteLength":${texture.size}}${if (sh != null) ",{\"buffer\":0,\"byteOffset\":${vb + ib + st},\"byteLength\":${sh.size}}" else ""}],"buffers":[{"byteLength":${bin.capacity()}}]}""".toByteArray()
        val jp = js + ByteArray(pad(js.size) - js.size) { 32 }; val h = ByteBuffer.allocate(20).order(ByteOrder.LITTLE_ENDIAN).putInt(0x46546C67).putInt(2).putInt(28 + jp.size + bin.capacity()).putInt(jp.size).putInt(0x4E4F534A)
        out.write(h.array()); out.write(jp); out.write(ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putInt(bin.capacity()).putInt(0x004E4942).array()); out.write(bin.array()); out.flush()
    }

    fun writeObj(m: Mesh, texture: ByteArray, name: String, out: OutputStream, fin: Finish = Finish()) { val base = name.replace(Regex("[^A-Za-z0-9_-]"), "_").ifEmpty { "modello" }; val z = ZipOutputStream(out); fun entry(n: String, b: ByteArray) { z.putNextEntry(ZipEntry(n)); z.write(b); z.closeEntry() }
        val s = StringBuilder("# ProDraw\nmtllib $base.mtl\no $base\n"); val d = m.data; for (v in d.indices step 8) s.append("v ").append(d[v]).append(' ').append(d[v + 1]).append(' ').append(d[v + 2]).append('\n'); for (v in d.indices step 8) s.append("vt ").append(d[v + 6]).append(' ').append(1 - d[v + 7]).append('\n'); for (v in d.indices step 8) s.append("vn ").append(d[v + 3]).append(' ').append(d[v + 4]).append(' ').append(d[v + 5]).append('\n')
        s.append("usemtl colori\n"); for (t in m.idx.indices step 3) { s.append('f'); for (k in 0..2) { val i = m.idx[t + k] + 1; s.append(' ').append(i).append('/').append(i).append('/').append(i) }; s.append('\n') }
        entry("$base.obj", s.toString().toByteArray()); entry("$base.mtl", "newmtl colori\nKd 1 1 1\nmap_Kd $base.png\n${if (fin.map == null) "Pm ${fin.metal}\nPr ${fin.rough}\n" else "map_Pm ${base}_metallo.png\nmap_Pr ${base}_ruvido.png\n"}".toByteArray()); entry("$base.png", texture)
        fin.map?.let { b -> for ((n, k) in listOf("metallo" to 16, "ruvido" to 8)) { val p = IntArray(b.width * b.height); b.getPixels(p, 0, b.width, 0, 0, b.width, b.height); for (i in p.indices) p[i] = (255 shl 24) or (p[i] ushr k and 255) * 0x10101; entry("${base}_$n.png", ByteArrayOutputStream().also { Bitmap.createBitmap(p, b.width, b.height, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()) } }; z.finish(); z.flush() }

    /** USDZ: una scena in forma di testo più le immagini, in un archivio non compresso con i dati allineati a 64 byte. */
    fun writeUsdz(m: Mesh, texture: ByteArray, name: String, out: OutputStream, fin: Finish = Finish()) { val d = m.data; val sh = fin.map?.let(::shinePng); val s = StringBuilder(m.count * 90 + m.idx.size * 8)
        fun three(k: Int) { s.append('['); for (v in d.indices step 8) { if (v > 0) s.append(", "); s.append('(').append(d[v + k]).append(", ").append(d[v + k + 1]).append(", ").append(d[v + k + 2]).append(')') }; s.append(']') }
        s.append("#usda 1.0\n(\n    defaultPrim = \"Modello\"\n    metersPerUnit = 0.1\n    upAxis = \"Y\"\n    doc = ${JSONObject.quote("ProDraw: " + name.filter { it >= ' ' }).replace("\\/", "/")}\n)\n\ndef Xform \"Modello\" (\n    kind = \"component\"\n)\n{\n    def Mesh \"Forma\" (\n        prepend apiSchemas = [\"MaterialBindingAPI\"]\n    )\n    {\n        uniform bool doubleSided = 1\n        uniform token subdivisionScheme = \"none\"\n        rel material:binding = </Modello/Materiali/Colori>\n        int[] faceVertexCounts = [")
        for (i in 0 until m.triangles) s.append(if (i > 0) ", 3" else "3"); s.append("]\n        int[] faceVertexIndices = ["); m.idx.forEachIndexed { i, v -> if (i > 0) s.append(", "); s.append(v) }
        s.append("]\n        point3f[] points = "); three(0); s.append("\n        normal3f[] normals = "); three(3); s.append(" (\n            interpolation = \"vertex\"\n        )\n        texCoord2f[] primvars:st = ["); for (v in d.indices step 8) { if (v > 0) s.append(", "); s.append('(').append(d[v + 6]).append(", ").append(1 - d[v + 7]).append(')') }
        s.append("] (\n            interpolation = \"vertex\"\n        )\n    }\n\n    def Scope \"Materiali\"\n    {\n        def Material \"Colori\"\n        {\n            token outputs:surface.connect = </Modello/Materiali/Colori/Superficie.outputs:surface>\n\n            def Shader \"Superficie\"\n            {\n                uniform token info:id = \"UsdPreviewSurface\"\n                color3f inputs:diffuseColor.connect = </Modello/Materiali/Colori/Tinta.outputs:rgb>\n")
        if (sh == null) s.append("                float inputs:metallic = ${fin.metal}\n                float inputs:roughness = ${fin.rough}\n") else s.append("                float inputs:metallic.connect = </Modello/Materiali/Colori/Finitura.outputs:b>\n                float inputs:roughness.connect = </Modello/Materiali/Colori/Finitura.outputs:g>\n")
        s.append("                token outputs:surface\n            }\n\n            def Shader \"Coordinate\"\n            {\n                uniform token info:id = \"UsdPrimvarReader_float2\"\n                string inputs:varname = \"st\"\n                float2 outputs:result\n            }\n")
        fun image(n: String, file: String, space: String, outs: String) { s.append("\n            def Shader \"$n\"\n            {\n                uniform token info:id = \"UsdUVTexture\"\n                asset inputs:file = @$file@\n                token inputs:sourceColorSpace = \"$space\"\n                float2 inputs:st.connect = </Modello/Materiali/Colori/Coordinate.outputs:result>\n                token inputs:wrapS = \"clamp\"\n                token inputs:wrapT = \"clamp\"\n$outs            }\n") }
        image("Tinta", "texture/colori.png", "sRGB", "                float3 outputs:rgb\n"); if (sh != null) image("Finitura", "texture/finitura.png", "raw", "                float outputs:g\n                float outputs:b\n"); s.append("        }\n    }\n}\n")
        val files = listOfNotNull("modello.usda" to s.toString().toByteArray(), "texture/colori.png" to texture, sh?.let { "texture/finitura.png" to it })
        val dir = ByteArrayOutputStream(); var at = 0; fun le(n: Int, f: (ByteBuffer) -> Unit) = ByteBuffer.allocate(n).order(ByteOrder.LITTLE_ENDIAN).also(f).array()
        for ((n, b) in files) { val nb = n.toByteArray(); val crc = java.util.zip.CRC32().apply { update(b) }.value.toInt(); var pad = (64 - (at + 30 + nb.size) % 64) % 64; if (pad in 1..3) pad += 64
            fun common(q: ByteBuffer, extra: Int) { q.putShort(20).putShort(0).putShort(0).putShort(0).putShort(0x21).putInt(crc).putInt(b.size).putInt(b.size).putShort(nb.size.toShort()).putShort(extra.toShort()) }
            out.write(le(30) { it.putInt(0x04034B50); common(it, pad) }); out.write(nb); if (pad > 0) out.write(le(pad) { it.putShort(0x1986).putShort((pad - 4).toShort()) }); out.write(b)
            dir.write(le(46) { it.putInt(0x02014B50).putShort(20); common(it, 0); it.putShort(0).putShort(0).putShort(0).putInt(0).putInt(at) }); dir.write(nb); at += 30 + nb.size + pad + b.size }
        out.write(dir.toByteArray()); out.write(le(22) { it.putInt(0x06054B50).putShort(0).putShort(0).putShort(files.size.toShort()).putShort(files.size.toShort()).putInt(dir.size()).putInt(at).putShort(0) }); out.flush() }
}
