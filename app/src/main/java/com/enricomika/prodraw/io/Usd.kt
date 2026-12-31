package com.enricomika.prodraw.io

import com.enricomika.prodraw.tr
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Lettura dei file USD, nelle due forme che si trovano dentro un USDZ: testo (usda) e binario (usdc).
 * Di entrambi si tiene la stessa cosa: i nodi con i loro valori. I numeri diventano sempre [FloatArray] o [IntArray],
 * le parole [String] o liste di parole.
 */
internal class Usd private constructor(all: MutableMap<String, Prim>, val zUp: Boolean, val rate: Double, pick: Map<String, String>) {
    /** Una scelta offerta dal file, per esempio il colore: [where] è il nodo che la contiene. */
    class Choice(val where: String, val name: String, val options: List<String>, val chosen: String)
    /** Valori che cambiano nel tempo; [times] è in fotogrammi del file. */
    class Samples(val times: DoubleArray, private val read: (Int) -> Any?) { private val got = HashMap<Int, FloatArray?>()
        operator fun get(i: Int): FloatArray? = got.getOrPut(i) { when (val v = read(i)) { is FloatArray -> v; is IntArray -> FloatArray(v.size) { v[it].toFloat() }; else -> null } } }
    class Prim(val path: String) { var type = ""; var def = true; var active = true; var picked: Map<String, String> = emptyMap(); val times = HashMap<String, Samples>()
        val values = HashMap<String, Any?>(); val links = HashMap<String, List<String>>(); val interp = HashMap<String, String>()
        /** Quanti numeri ha ogni elemento di una lista. */
        val width = HashMap<String, Int>()
        val parent get() = path.substringBeforeLast('/')
        val name get() = path.substringAfterLast('/')
        fun floats(n: String): FloatArray? = when (val v = values[n]) { is FloatArray -> v; is IntArray -> FloatArray(v.size) { v[it].toFloat() }; else -> null }
        fun ints(n: String): IntArray? = when (val v = values[n]) { is IntArray -> v; is FloatArray -> IntArray(v.size) { v[it].toInt() }; else -> null }
        fun word(n: String) = values[n] as? String
        fun words(n: String) = (values[n] as? List<*>)?.filterIsInstance<String>() }

    val choices = ArrayList<Choice>()
    val prims: Map<String, Prim> = settle(all, pick)

    /** Di ogni gruppo di varianti ne vale una sola: quella chiesta, o quella scelta nel file, o la prima. Ciò che dice si aggiunge a ciò che il nodo dice già da sé. */
    private fun settle(all: MutableMap<String, Prim>, pick: Map<String, String>): Map<String, Prim> {
        while (true) { val at = all.keys.firstOrNull { '{' in it } ?: break; val where = at.substringBefore('{'); val set = at.substringAfter('{').substringBefore('='); val head = "$where{$set="
            val options = all.keys.filter { it.startsWith(head) }.map { it.substring(head.length).substringBefore('}') }.filter { it.isNotEmpty() }.distinct()
            val won = (pick[head] ?: all[where]?.picked?.get(set))?.takeIf { it in options } ?: options.firstOrNull(); if (options.size > 1) choices += Choice(where, set, options, won!!)
            for (k in all.keys.filter { it.startsWith(head) }.toList()) { val p = all.remove(k)!!; if (won == null || !k.startsWith("$head$won}")) continue; val to = where + k.removePrefix("$head$won}"); val q = all[to]
                if (q == null) { all[to] = Prim(to).also { it.take(p) } } else q.take(p) } }
        return all.toList().sortedBy { it.first.count { c -> c == '/' } }.toMap() }
    private fun Prim.take(o: Prim) { if (type.isEmpty()) type = o.type; if (o.type.isNotEmpty() && o.def) def = true; if (!o.active) active = false; picked = o.picked + picked; o.values.forEach { (k, v) -> if (k !in values) values[k] = v }; o.links.forEach { (k, v) -> if (k !in links) links[k] = v }; o.interp.forEach { (k, v) -> if (k !in interp) interp[k] = v }; o.width.forEach { (k, v) -> if (k !in width) width[k] = v }; o.times.forEach { (k, v) -> if (k !in times) times[k] = v } }

    val children by lazy { prims.values.filter { it.path != "/" }.groupBy { it.parent.ifEmpty { "/" } } }

    companion object {
        fun isUsd(b: ByteArray) = b.size > 8 && String(b, 0, 8, Charsets.ISO_8859_1).let { it == "PXR-USDC" || it.startsWith("#usda") }
        /** [pick]: le varianti da usare, con chiave "nodo{gruppo=". */
        fun read(b: ByteArray, pick: Map<String, String> = emptyMap()): Usd = if (String(b, 0, 8, Charsets.ISO_8859_1) == "PXR-USDC") Crate(b).read(pick) else Text(String(b)).read(pick)
        private val BRACES = Regex("\\{[^}]*\\}")

        /** I valori che servono: il resto non si legge nemmeno. */
        private fun wanted(n: String) = n in setOf("points", "faceVertexCounts", "faceVertexIndices", "normals", "indices", "orientation", "visibility", "purpose", "xformOpOrder", "info:id", "elementType", "familyName", "joints", "bindTransforms", "restTransforms", "translations", "rotations", "scales", "skel:joints") || n.startsWith("xformOp:") || n.startsWith("inputs:") || n.startsWith("outputs:") || n.startsWith("primvars:")
        private fun MutableMap<String, Prim>.at(p: String) = getOrPut(p) { Prim(p) }

        // ---- compressione: blocchi LZ4 preceduti dal numero di pezzi ----

        fun unpack(b: ByteArray, from: Int, size: Int, max: Int): ByteArray { val o = ByteArray(max); var n = 0; val end = from + size; val chunks = b[from].toInt(); var p = from + 1
            fun block(a: Int, z: Int) { var i = a
                while (i < z) { val t = b[i++].toInt() and 255; var l = t ushr 4; if (l == 15) while (true) { val x = b[i++].toInt() and 255; l += x; if (x != 255) break }
                    b.copyInto(o, n, i, i + l); i += l; n += l; if (i >= z) break
                    val back = (b[i].toInt() and 255) or ((b[i + 1].toInt() and 255) shl 8); i += 2; var m = t and 15; if (m == 15) while (true) { val x = b[i++].toInt() and 255; m += x; if (x != 255) break }; m += 4
                    check(back in 1..n) { tr("dati compressi danneggiati") }; if (back >= m) { o.copyInto(o, n, n - back, n - back + m); n += m } else repeat(m) { o[n] = o[n - back]; n++ } } }
            if (chunks == 0) block(p, end) else repeat(chunks) { val s = ByteBuffer.wrap(b, p, 4).order(ByteOrder.LITTLE_ENDIAN).int; p += 4; block(p, p + s); p += s }
            return if (n == max) o else o.copyOf(n) }

        /** Interi scritti come differenze: la più comune una volta sola, poi due bit per dire quanto è lunga ognuna. */
        fun unpackInts(raw: ByteArray, n: Int, wide: Boolean): IntArray { val q = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN); val common = if (wide) q.long else q.int.toLong(); val codes = q.position(); q.position(codes + (n * 2 + 7) / 8); var v = 0L
            return IntArray(n) { i -> v += when (raw[codes + i / 4].toInt() ushr (i % 4 * 2) and 3) { 0 -> common; 1 -> if (wide) q.short.toLong() else q.get().toLong(); 2 -> if (wide) q.int.toLong() else q.short.toLong(); else -> if (wide) q.long else q.int.toLong() }; v.toInt() } }

        fun half(h: Int): Float { val e = h ushr 10 and 31; val m = h and 1023; val v = if (e == 0) m / 1024f / 16384f else if (e == 31) Float.MAX_VALUE else java.lang.Float.intBitsToFloat((e + 112 shl 23) or (m shl 13)); return if (h and 0x8000 != 0) -v else v }
    }

    // ==== binario ====

    private class Crate(private val raw: ByteArray) {
        private val b = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
        private val ver = raw[8] * 100 + raw[9]
        private val parts = HashMap<String, Int>()
        private lateinit var tokens: List<String>
        private lateinit var strings: IntArray
        private lateinit var paths: Array<String>

        private fun len(): Int { val n = b.long; check(n in 0..Int.MAX_VALUE.toLong()) { tr("File USD danneggiato") }; return n.toInt() }
        private fun ints(n: Int, wide: Boolean = false): IntArray { val s = len(); val at = b.position(); check(n <= raw.size.toLong() * 300 && s <= raw.size - at) { tr("File USD danneggiato") }; b.position(at + s); if (n == 0) return IntArray(0); val w = if (wide) 8 else 4; return unpackInts(unpack(raw, at, s, w + (n * 2 + 7) / 8 + n * w), n, wide) }
        private fun section(n: String) = b.position(parts[n] ?: error(tr("File USD incompleto")))

        fun read(pick: Map<String, String>): Usd { check(ver >= 4) { tr("Versione di USD troppo vecchia") }
            b.position(b.getLong(16).toInt()); repeat(len()) { val n = ByteArray(16); b.get(n); parts[String(n, Charsets.ISO_8859_1).substringBefore('\u0000')] = b.long.toInt(); b.long }
            section("TOKENS"); val nt = len(); val size = len(); val packed = len(); val t = unpack(raw, b.position(), packed, size); val list = ArrayList<String>(nt); var a = 0; for (i in t.indices) if (t[i].toInt() == 0) { list += String(t, a, i - a); a = i + 1 }; tokens = list
            section("STRINGS"); strings = IntArray(len()) { b.int }
            section("FIELDS"); val nf = len(); val names = ints(nf); val rs = len(); val reps = ByteBuffer.wrap(unpack(raw, b.position(), rs, nf * 8)).order(ByteOrder.LITTLE_ENDIAN)
            section("FIELDSETS"); val sets = ints(len())
            section("PATHS"); paths = Array(len()) { "" }; val np = len(); val pi = ints(np); val et = ints(np); val jump = ints(np); tree(pi, et, jump)
            section("SPECS"); val ns = len(); val sp = ints(ns); val sf = ints(ns); val st = ints(ns)
            val prims = LinkedHashMap<String, Prim>(); var z = false; var rate = 24.0
            for (i in 0 until ns) { val path = paths[sp[i]]; val f = HashMap<String, Long>(); var k = sf[i]; while (k < sets.size && sets[k] != -1) { f[tokens[names[sets[k]]]] = reps.getLong(sets[k] * 8); k++ }
                when (st[i]) { 7 -> { z = f["upAxis"]?.let(::value) == "Z"; ((f["timeCodesPerSecond"] ?: f["framesPerSecond"])?.let(::value) as? FloatArray)?.firstOrNull()?.let { if (it > 0) rate = it.toDouble() } }
                    6 -> prims.at(path).let { p -> p.type = f["typeName"]?.let(::value) as? String ?: ""; p.def = (f["specifier"]?.let(::value) as? IntArray)?.get(0) == 0; p.active = (f["active"]?.let(::value) as? IntArray)?.get(0) != 0; f["variantSelection"]?.let { p.picked = picks(it) } }
                    10 -> prims.at(path).def = false
                    1, 8 -> { val dot = path.lastIndexOf('.'); val n = path.substring(dot + 1); if (dot < 0 || !(wanted(n) || st[i] == 8)) continue; val p = prims.at(path.substring(0, dot))
                        (f["targetPaths"] ?: f["connectionPaths"])?.let { r -> p.links[n] = targets(r).map { it.replace(BRACES, "") } }; f["interpolation"]?.let { r -> p.interp[n] = value(r) as? String ?: "" }
                        if (st[i] == 1) { f["timeSamples"]?.let { s -> samples(s)?.let { p.times[n] = it } }; val r = f["default"] ?: f["timeSamples"]?.let(::first); if (r != null) { p.values[n] = value(r); p.width[n] = comps((r ushr 48 and 255).toInt()) } }; f["elementSize"]?.let { r -> (value(r) as? IntArray)?.let { p.values["$n:size"] = it } } } } }
            return Usd(prims, z, rate, pick) }

        private fun tree(pi: IntArray, et: IntArray, jump: IntArray) { val todo = ArrayList<Pair<Int, String?>>(); todo += 0 to null
            while (todo.isNotEmpty()) { var (i, up) = todo.removeAt(todo.lastIndex)
                while (i < pi.size) { val me = if (up == null) "/" else { val t = tokens[Math.abs(et[i])]; if (et[i] < 0) "$up.$t" else if (t.startsWith("{")) up + t else if (up == "/") "/$t" else "$up/$t" }; paths[pi[i]] = me; val j = jump[i]
                    if (up == null) up = "/"
                    if (j > 0) todo += i + j to up; if (j == -2) break; if (j != 0) up = me; i++ } } }

        /** Il primo valore di una sequenza animata. */
        private fun first(r: Long): Long? = runCatching { val a = (r and MASK).toInt(); val t = a + b.getLong(a).toInt() + 8; val v = t + b.getLong(t).toInt(); if (b.getLong(v) > 0) b.getLong(v + 8) else null }.getOrNull()
        private fun samples(r: Long): Samples? = runCatching { val a = (r and MASK).toInt(); val t = a + b.getLong(a).toInt(); val v = t + 8 + b.getLong(t + 8).toInt(); val times = value(b.getLong(t)) as FloatArray; val n = b.getLong(v).toInt(); check(n in 1..times.size); Samples(DoubleArray(n) { times[it].toDouble() }) { i -> runCatching { value(b.getLong(v + 8 + i * 8)) }.getOrNull() } }.getOrNull()
        /** Le varianti scelte nel file: coppie di parole. */
        private fun picks(r: Long): Map<String, String> = runCatching { b.position((r and MASK).toInt()); List(len()) { tokens[strings[b.int]] to tokens[strings[b.int]] }.toMap() }.getOrDefault(emptyMap())
        private fun targets(r: Long): List<String> { val o = ArrayList<String>(); b.position((r and MASK).toInt()); val h = b.get().toInt(); for (bit in intArrayOf(2, 4, 32, 64, 8, 16)) if (h and bit != 0) { val l = List(len()) { paths[b.int] }; if (bit != 8 && bit != 16) o += l }; return o }

        private fun comps(t: Int) = when (t) { 13 -> 4; 14 -> 9; 15 -> 16; in 16..18 -> 4; in 19..22 -> 2; in 23..26 -> 3; in 27..30 -> 4; else -> 1 }
        /** f, d, h, i: come sono scritti i numeri. */
        private fun kind(t: Int) = when (t) { 7, 18, 21, 25, 29 -> 'h'; 8, 17, 20, 24, 28 -> 'f'; 9, 13, 14, 15, 16, 19, 23, 27, 56 -> 'd'; 3, 4, 22, 26, 30 -> 'i'; else -> ' ' }

        private fun value(r: Long): Any? { val t = (r ushr 48 and 255).toInt(); val p = r and MASK; val low = p.toInt(); val array = r < 0; val inline = r ushr 62 and 1 == 1L; val packed = r ushr 61 and 1 == 1L; val c = comps(t); val k = kind(t)
            if (!array) { if (inline) return when (t) { 11, 12 -> tokens[low]; 10 -> tokens[strings[low]]; 1, 2, 3, 4, 5, 6, 42, 43, 44 -> intArrayOf(low); 8, 9 -> floatArrayOf(java.lang.Float.intBitsToFloat(low)); 7 -> floatArrayOf(half(low and 0xFFFF)); 21 -> floatArrayOf(half(low and 0xFFFF), half(low ushr 16))
                    13, 14, 15 -> { val s = t - 11; FloatArray(s * s) { if (it % (s + 1) == 0) (low ushr (it / s * 8)).toByte().toFloat() else 0f } }; else -> if (k != ' ') FloatArray(c) { (low ushr (it * 8)).toByte().toFloat() } else null }
                b.position(low); return when (t) { 41 -> List(len()) { tokens[b.int] }; 48 -> numbers('d', len()); else -> if (k == ' ') null else if (k == 'i') IntArray(c) { b.int } else numbers(k, c) } }
            if (p == 0L) return if (k == 'i' && c == 1) IntArray(0) else if (t in 10..12) emptyList<String>() else FloatArray(0)
            b.position(low); if (ver < 5) b.int; val n = if (ver < 7) b.int else len(); check(n >= 0 && n <= raw.size.toLong() * 300) { tr("File USD danneggiato") }
            return when { t == 11 || t == 12 -> List(n) { tokens[b.int] }; t == 10 -> List(n) { tokens[strings[b.int]] }
                t in 3..6 -> { val wide = t > 4; if (packed && n >= 16) ints(n, wide) else IntArray(n) { if (wide) b.long.toInt() else b.int } }
                k == ' ' -> null
                k == 'i' -> IntArray(n * c) { b.int }
                packed && c == 1 && n >= 16 -> when (b.get().toInt().toChar()) { 'i' -> ints(n).let { a -> FloatArray(n) { a[it].toFloat() } }; 't' -> { val l = numbers(k, b.int); val a = ints(n); FloatArray(n) { l[a[it]] } }; else -> error(tr("File USD danneggiato")) }
                else -> numbers(k, n * c) } }
        private fun numbers(k: Char, n: Int): FloatArray { check(n.toLong() * (if (k == 'h') 2 else if (k == 'f') 4 else 8) <= b.remaining()) { tr("File USD danneggiato") }; return if (k == 'f') FloatArray(n).also { b.asFloatBuffer().get(it) } else FloatArray(n) { if (k == 'd') b.double.toFloat() else half(b.short.toInt() and 0xFFFF) } }
        private companion object { const val MASK = 0xFFFFFFFFFFFFL }
    }

    // ==== testo ====

    private class Text(private val s: String) { private var p = 0; private val prims = LinkedHashMap<String, Prim>(); private var z = false; private var rate = 24.0
        private fun bad(): Nothing = error(tr("File USD non leggibile (carattere %1)", p))
        private fun ws(): Char { while (p < s.length) { val c = s[p]; if (c <= ' ' || c == ',' || c == ';') p++ else if (c == '#') { while (p < s.length && s[p] != '\n') p++ } else return c }; return '\u0000' }
        private fun word(): String { ws(); val a = p; while (p < s.length && (s[p].isLetterOrDigit() || s[p] in "_:.![]-+|")) p++; if (a == p) bad(); return s.substring(a, p) }
        private fun quoted(): String { val q = s[p]; val long = s.startsWith("$q$q$q", p); val end = if (long) "$q$q$q" else "$q"; p += end.length; val o = StringBuilder(); while (!s.startsWith(end, p)) { if (p >= s.length) bad(); if (s[p] == '\\') p++; o.append(s[p++]) }; p += end.length; return o.toString() }
        private fun asset(): String { val e = if (s.startsWith("@@@", p)) "@@@" else "@"; p += e.length; val i = s.indexOf(e, p); if (i < 0) bad(); return s.substring(p, i).also { p = i + e.length } }
        /** Salta fino alla parentesi che chiude quella su cui si è. */
        private fun skip() { var d = 0; while (p < s.length) { when (ws()) { '{', '(', '[' -> { d++; p++ }; '}', ')', ']' -> { d--; p++; if (d == 0) return }; '"', '\'' -> quoted(); '@' -> asset(); '\u0000' -> bad(); else -> p++ } } }
        private fun number(): Float { val a = p; while (p < s.length && s[p] !in " ,)]\t\r\n;:}") p++; return s.substring(a, p).toFloatOrNull() ?: 0f }

        private fun value(): Any? = when (val c = ws()) { '"', '\'' -> quoted(); '@' -> asset(); '<' -> { val i = s.indexOf('>', p); s.substring(p + 1, i).also { p = i + 1 } }
            '[', '(' -> { val close = if (c == '[') ']' else ')'; p++; var f = FloatArray(16); var n = 0; val w = ArrayList<String>()
                fun fill(end: Char) { while (true) { val x = ws(); if (x == end) { p++; return }; if (x == '(' || x == '[') { p++; fill(if (x == '(') ')' else ']') } else if (x == '"' || x == '\'' || x == '@' || x == '<') w += value() as String else if (x.isDigit() || x == '-' || x == '+' || x == '.') { if (n == f.size) f = f.copyOf(n * 2); f[n++] = number() } else if (x == '\u0000') bad() else w += word() } }
                fill(close); if (w.isNotEmpty()) w else f.copyOf(n) }
            '{' -> { p++; if (ws().let { it.isDigit() || it == '-' || it == '}' }) { val l = ArrayList<Pair<Double, Any?>>(); while (true) { val x = ws(); if (x == '}') { p++; break }; if (x == '\u0000') bad(); val a = p; while (p < s.length && s[p] !in " :\t\r\n") p++; val t = s.substring(a, p).toDoubleOrNull() ?: bad(); if (ws() != ':') bad(); p++; l += t to value() }; Samples(DoubleArray(l.size) { l[it].first }) { l[it].second } }
                else { var d = 1; while (d > 0) { when (ws()) { '{', '[', '(' -> skip(); '}' -> { p++; d-- }; '"', '\'' -> quoted(); '@' -> asset(); '\u0000' -> bad(); else -> p++ } }; null } }
            else -> if (c.isDigit() || c == '-' || c == '+' || c == '.') floatArrayOf(number()) else word().let { if (it == "None") null else if (it == "true") intArrayOf(1) else if (it == "false") intArrayOf(0) else it } }

        /** Le note tra parentesi tonde. */
        private fun meta(): Map<String, Any?> { val o = HashMap<String, Any?>(); if (ws() != '(') return o; p++; while (true) { val c = ws(); if (c == ')') { p++; return o }; if (c == '"' || c == '\'') { quoted(); continue }; var k = word(); if (k in MODS) k = word(); if (ws() == '=') { p++; o[k] = if (ws() != '{') value() else if (k == "variants") { p++; val m = HashMap<String, String>(); while (ws() != '}') { word(); val n = if (ws() == '"') quoted() else word(); if (ws() != '=') bad(); p++; m[n] = value() as? String ?: "" }; p++; m } else { skip(); null } } } }

        private fun body(path: String) { while (true) { val c = ws(); if (c == '}' || c == '\u0000') { p++; return }; var w = word()
            when (w) { "def", "over", "class" -> { val spec = w; val type = if (ws() == '"') "" else word(); ws(); val n = quoted(); val me = if (path == "/") "/$n" else "$path/$n"; val q = prims.at(me); q.type = type; q.def = spec == "def"; val m = meta(); q.active = (m["active"] as? IntArray)?.get(0) != 0; (m["variants"] as? Map<*, *>)?.let { v -> q.picked = v.entries.associate { "${it.key}" to "${it.value}" } }; if (ws() != '{') bad(); p++; body(me); continue }
                "variantSet" -> { ws(); val set = quoted(); if (ws() != '=') bad(); p++; if (ws() != '{') bad(); p++; while (ws() != '}') { val me = "$path{$set=${quoted()}}"; prims.at(me).def = false; meta(); if (ws() != '{') bad(); p++; body(me) }; p++; continue }; "reorder" -> { word(); ws(); p++; value(); continue } }
            while (w in MODS) w = word(); val rel = w == "rel"; val n = word(); val base = n.substringBefore('.'); val v = if (ws() == '=') { p++; value() } else null; val m = if (path == "/") emptyMap() else meta(); if (path == "/") continue
            val q = prims.at(path); if (!rel && !wanted(base)) continue
            if (rel || n.endsWith(".connect")) { q.links[base] = (v as? List<*>)?.filterIsInstance<String>() ?: listOfNotNull(v as? String); continue }
            // Nel testo i quaternioni hanno la parte reale davanti, nel binario in fondo.
            fun own(v: Any?) = if (w.startsWith("quat") && v is FloatArray) FloatArray(v.size) { v[it / 4 * 4 + (it + 1) % 4] } else v
            if (v is Samples) { q.times[base] = Samples(v.times) { own(v[it]) }; if (v.times.isNotEmpty() && base !in q.values) q.values[base] = own(v[0]) } else q.values[base] = own(v) ?: q.values[base]; (m["elementSize"] as? FloatArray)?.let { q.values["$base:size"] = it }; (m["interpolation"] as? String)?.let { q.interp[base] = it }
            q.width[base] = w.substringBefore('[').let { t -> if (t.startsWith("matrix")) 16 else if (t.startsWith("quat")) 4 else (t.lastOrNull()?.takeIf { it.isDigit() } ?: t.getOrNull(t.length - 2)?.takeIf { it.isDigit() })?.digitToInt() ?: 1 } } }

        fun read(pick: Map<String, String>): Usd { while (p < s.length && s[p] != '\n') p++; if (ws() == '(') { val m = meta(); z = m["upAxis"] == "Z"; ((m["timeCodesPerSecond"] ?: m["framesPerSecond"]) as? FloatArray)?.firstOrNull()?.let { if (it > 0) rate = it.toDouble() } }; prims.at("/"); body("/"); return Usd(prims, z, rate, pick) }
        private companion object { val MODS = setOf("prepend", "append", "add", "delete", "custom", "uniform", "varying", "config") }
    }
}
