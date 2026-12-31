package com.enricomika.prodraw.engine

import com.enricomika.prodraw.tr
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** Una parte del modello, con la sua texture: gli indici da [from] a [to]. [relief] è una mappa delle normali e [shade] delle ombre, come stanno nel file: si vedono ma non si dipingono. */
class Piece(val name: String, val from: Int, val to: Int, val relief: ByteArray? = null, val shade: ByteArray? = null)

/** Modello 3D da dipingere: per ogni vertice posizione, normale e coordinate sulla texture della sua parte (0,0 in alto a sinistra). */
class Mesh(val data: FloatArray, val idx: IntArray, pieces: List<Piece> = emptyList(), val rig: Rig? = null, private val still: Mesh? = null) {
    val pieces = pieces.ifEmpty { listOf(Piece("Modello", 0, idx.size)) }
    val count get() = data.size / S
    val triangles get() = idx.size / 3
    /** Quanto è lungo sul modello, in media, un lato intero della texture di ogni parte. */
    private val spreads: List<Float> by lazy { still?.spreads ?: this.pieces.map { p -> var a = 0.0; var u = 0.0; for (t in p.from until p.to step 3) { val (i, j, k) = at(t); a += len(cross(i, j, k)) * .5; u += abs(uvArea(i, j, k)) }; if (u < 1e-9) 1f else sqrt(a / u).toFloat() } }
    fun spread(part: Int = 0) = spreads.getOrElse(part) { 1f }
    /** La parte a cui appartiene il triangolo che comincia all'indice [t]. */
    fun part(t: Int): Int { var a = 0; var b = pieces.size - 1; while (a < b) { val m = (a + b + 1) / 2; if (pieces[m].from <= t) a = m else b = m - 1 }; return a }

    /** Il modello com'era nel file, senza animazione. */
    val rest get() = still ?: this
    private val base by lazy { rig!!.base(data) }
    /** Il modello dopo [t] secondi dell'animazione [take]. */
    fun posed(take: Int, t: Float): Mesh { val r = rig ?: return this; val o = rest; val k = r.takes.getOrNull(take) ?: return o; return Mesh(o.data.copyOf().also { r.pose(o.base, k, t, it) }, idx, pieces, rig, o) }

    private fun at(t: Int) = Triple(idx[t] * S, idx[t + 1] * S, idx[t + 2] * S)
    private fun uvArea(i: Int, j: Int, k: Int) = ((data[j + 6] - data[i + 6]).toDouble() * (data[k + 7] - data[i + 7]) - (data[k + 6] - data[i + 6]).toDouble() * (data[j + 7] - data[i + 7])) * .5
    private fun cross(i: Int, j: Int, k: Int) = cross(data[j] - data[i], data[j + 1] - data[i + 1], data[j + 2] - data[i + 2], data[k] - data[i], data[k + 1] - data[i + 1], data[k + 2] - data[i + 2])

    /** Centro e scala che portano il modello in una sfera di raggio 1. */
    fun fit(): FloatArray { val lo = FloatArray(3) { Float.MAX_VALUE }; val hi = FloatArray(3) { -Float.MAX_VALUE }
        for (v in data.indices step S) for (k in 0..2) { lo[k] = min(lo[k], data[v + k]); hi[k] = max(hi[k], data[v + k]) }
        val c = FloatArray(3) { (lo[it] + hi[it]) / 2 }; var r = 0f; for (v in data.indices step S) { val x = data[v] - c[0]; val y = data[v + 1] - c[1]; val z = data[v + 2] - c[2]; r = max(r, x * x + y * y + z * z) }
        return floatArrayOf(c[0], c[1], c[2], if (r > 0f) 1 / sqrt(r) else 1f) }
    /** Centrato nell'origine e grande quanto una sfera di raggio 1. */
    fun fitted(): Mesh { val c = fit(); return Mesh(data.copyOf().also { d -> for (v in d.indices step S) for (k in 0..2) d[v + k] = (d[v + k] - c[k]) * c[3] }, idx, pieces, rig) }

    /** I lati che stanno su un solo triangolo della texture: il bordo delle isole. */
    fun borders(part: Int = 0): IntArray { val from = pieces[part].from; val n = pieces[part].to - from; val same = ids(FloatArray(count * 2) { Math.round(data[it / 2 * S + 6 + it % 2] * 65535).toFloat() }, 2).first; val at = IntArray(count); for (v in 0 until count) at[same[v]] = v
        val e = LongArray(n) { q -> val i = from + q; val a = same[idx[i]]; val b = same[idx[if (i % 3 == 2) i - 2 else i + 1]]; min(a, b).toLong() shl 32 or max(a, b).toLong() }; e.sort(); val o = ArrayList<Int>()
        for (i in e.indices) if ((i == 0 || e[i - 1] != e[i]) && (i == e.size - 1 || e[i + 1] != e[i])) { o += at[(e[i] ushr 32).toInt()]; o += at[e[i].toInt()] }
        return o.toIntArray() }

    companion object {
        const val S = 8
        fun cross(ax: Float, ay: Float, az: Float, bx: Float, by: Float, bz: Float) = floatArrayOf(ay * bz - az * by, az * bx - ax * bz, ax * by - ay * bx)
        fun len(v: FloatArray) = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2])

        /** Un modello con i vertici uniti, e per ognuno il segno che avevano i suoi angoli. */
        class Welded(val mesh: Mesh, val tags: IntArray?)

        /** Da triangoli sciolti: [pos] ha nove numeri per triangolo, [nrm] e [uv] possono mancare. Gli angoli vivi restano vivi, il resto viene arrotondato. */
        fun of(pos: FloatArray, nrm: FloatArray?, uv: FloatArray?): Mesh = welded(pos, nrm, uv).mesh
        /** [ends]: dove finisce ogni parte, in vertici, con il suo nome e le sue mappe. Gli angoli con [tags] diversi restano separati. */
        fun welded(pos: FloatArray, nrm: FloatArray?, uv: FloatArray?, tags: IntArray? = null, ends: List<Pair<Int, Piece>> = emptyList()): Welded {
            val n = pos.size / 3; val nn = nrm ?: smooth(pos); val tt = uv ?: unwrap(pos); val w = if (tags != null) S + 1 else S; val all = FloatArray(n * w)
            for (i in 0 until n) { pos.copyInto(all, i * w, i * 3, i * 3 + 3); nn.copyInto(all, i * w + 3, i * 3, i * 3 + 3); tt.copyInto(all, i * w + 6, i * 2, i * 2 + 2); if (tags != null) all[i * w + S] = tags[i].toFloat() }
            val (idx, used) = ids(all, w); val d = FloatArray(used * S); val own = tags?.let { IntArray(used) }; var next = 0; for (i in 0 until n) if (idx[i] == next) { all.copyInto(d, next * S, i * w, i * w + S); own?.set(next, tags[i]); next++ }
            // Via i triangoli senza area.
            val keep = IntArray(n); var m = 0; val cut = ArrayList<Piece>(); var p = 0
            for (t in 0..n step 3) { while (p < ends.size && ends[p].first <= t) { val e = ends[p].second; cut += Piece(e.name, cut.lastOrNull()?.to ?: 0, m, e.relief, e.shade); p++ }; if (t < n && idx[t] != idx[t + 1] && idx[t + 1] != idx[t + 2] && idx[t] != idx[t + 2]) { keep[m++] = idx[t]; keep[m++] = idx[t + 1]; keep[m++] = idx[t + 2] } }
            return Welded(Mesh(d, keep.copyOf(m), cut), own)
        }

        private fun faces(pos: FloatArray): FloatArray { val f = FloatArray(pos.size / 3); for (t in 0 until pos.size / 9) { val i = t * 9; cross(pos[i + 3] - pos[i], pos[i + 4] - pos[i + 1], pos[i + 5] - pos[i + 2], pos[i + 6] - pos[i], pos[i + 7] - pos[i + 1], pos[i + 8] - pos[i + 2]).copyInto(f, t * 3) }; return f }
        /** A ogni gruppo di [st] numeri un indice, uguale per quelli che coincidono e in ordine di comparsa; poi quanti sono i diversi. */
        internal fun ids(a: FloatArray, st: Int): Pair<IntArray, Int> { val n = a.size / st; val cap = Integer.highestOneBit(max(16, n * 2)) * 2; val table = IntArray(cap); val o = IntArray(n); var used = 0
            for (i in 0 until n) { var h = 17; for (k in 0 until st) h = h * 31 + (a[i * st + k] + 0f).toRawBits(); h = h xor (h ushr 15); var s = (h * -0x61c88647) ushr 7 and (cap - 1)
                while (true) { val j = table[s] - 1; if (j < 0) { table[s] = i + 1; o[i] = used++; break }; var same = true; for (k in 0 until st) if (a[i * st + k] != a[j * st + k]) { same = false; break }; if (same) { o[i] = o[j]; break }; s = (s + 1) and (cap - 1) } }
            return o to used }
        private fun weld(pos: FloatArray) = ids(pos, 3).first

        internal fun smooth(pos: FloatArray): FloatArray { val f = faces(pos); val w = weld(pos); val at = Array(w.max() + 1) { IntArray(0) }; val cnt = IntArray(at.size); for (v in w) cnt[v]++; for (i in at.indices) at[i] = IntArray(cnt[i]); cnt.fill(0); for (i in w.indices) at[w[i]][cnt[w[i]]++] = i / 3
            val l = FloatArray(f.size / 3) { val a = f[it * 3]; val b = f[it * 3 + 1]; val c = f[it * 3 + 2]; sqrt(a * a + b * b + c * c) }; val o = FloatArray(pos.size)
            for (i in w.indices) { val t = i / 3; var x = 0f; var y = 0f; var z = 0f
                for (q in at[w[i]]) if (q == t || f[q * 3] * f[t * 3] + f[q * 3 + 1] * f[t * 3 + 1] + f[q * 3 + 2] * f[t * 3 + 2] > .7f * l[q] * l[t]) { x += f[q * 3]; y += f[q * 3 + 1]; z += f[q * 3 + 2] }
                val m = sqrt(x * x + y * y + z * z).takeIf { it > 0f } ?: 1f; o[i * 3] = x / m; o[i * 3 + 1] = y / m; o[i * 3 + 2] = z / m }
            return o }

        /** Per i modelli senza coordinate: le facce vicine che guardano dalla stessa parte formano un'isola, vista da quella direzione; poi le isole si dispongono in fila sulla texture. */
        fun unwrap(pos: FloatArray): FloatArray {
            val f = faces(pos); val n = pos.size / 9; val w = weld(pos)
            val dir = IntArray(n) { t -> var b = 0; for (k in 1..2) if (abs(f[t * 3 + k]) > abs(f[t * 3 + b])) b = k; b * 2 + if (f[t * 3 + b] < 0) 1 else 0 }
            val up = IntArray(n) { it }; fun root(a: Int): Int { var x = a; while (up[x] != x) { up[x] = up[up[x]]; x = up[x] }; return x }
            val edge = HashMap<Long, Int>(); for (t in 0 until n) for (k in 0..2) { val a = w[t * 3 + k]; val b = w[t * 3 + (k + 1) % 3]; val key = min(a, b).toLong() shl 32 or max(a, b).toLong(); val o = edge.put(key, t); if (o != null && dir[o] == dir[t]) up[root(o)] = root(t) }
            val uv = FloatArray(n * 6)
            for (t in 0 until n) for (k in 0..2) { val p = t * 9 + k * 3; val x = pos[p]; val y = pos[p + 1]; val z = pos[p + 2]; val (u, v) = when (dir[t]) { 0 -> -z to -y; 1 -> z to -y; 2 -> x to z; 3 -> x to -z; 4 -> x to -y; else -> -x to -y }; uv[t * 6 + k * 2] = u; uv[t * 6 + k * 2 + 1] = v }
            class Isle(var l: Float, var t: Float, var r: Float, var b: Float) { var x = 0f; var y = 0f }
            val isles = HashMap<Int, Isle>(); for (t in 0 until n) { val i = isles.getOrPut(root(t)) { Isle(Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE) }; for (k in 0..2) { val u = uv[t * 6 + k * 2]; val v = uv[t * 6 + k * 2 + 1]; i.l = min(i.l, u); i.r = max(i.r, u); i.t = min(i.t, v); i.b = max(i.b, v) } }
            val order = isles.values.sortedByDescending { it.b - it.t }; val area = order.sumOf { ((it.r - it.l) * (it.b - it.t)).toDouble() }.toFloat()
            // Si allarga il foglio finché tutte le isole ci stanno.
            var side = max(sqrt(area), max(order.maxOf { it.r - it.l }, order[0].b - order[0].t)) * 1.02f; if (side <= 0f) side = 1f
            while (true) { val gap = side * .008f; var x = gap; var y = gap; var row = 0f; var ok = true
                for (i in order) { val iw = i.r - i.l; val ih = i.b - i.t; if (x + iw + gap > side) { x = gap; y += row + gap; row = 0f }; if (x + iw + gap > side * 1.0001f || y + ih + gap > side) { ok = false; break }; i.x = x; i.y = y; x += iw + gap; row = max(row, ih) }
                if (ok) break; side *= 1.04f }
            for (t in 0 until n) { val i = isles.getValue(root(t)); for (k in 0..2) { uv[t * 6 + k * 2] = (uv[t * 6 + k * 2] - i.l + i.x) / side; uv[t * 6 + k * 2 + 1] = (uv[t * 6 + k * 2 + 1] - i.t + i.y) / side } }
            return uv
        }
    }
}

/** Punto di vista sul modello. [px] e [py] spostano l'immagine, in frazioni del lato corto dello schermo. */
data class Cam(val yaw: Float = -.55f, val pitch: Float = .3f, val zoom: Float = 1f, val px: Float = 0f, val py: Float = 0f,
               /** 0: niente luci, solo i colori. */
               val light: Int = 1) {
    /** Rotazione per righe. */
    fun rot(): FloatArray { val a = cos(yaw); val b = sin(yaw); val c = cos(pitch); val d = sin(pitch); return floatArrayOf(a, 0f, b, d * b, c, -d * a, -c * b, d, c * a) }
    fun scale(w: Int, h: Int) = min(w, h) * .4f * zoom
    fun cx(w: Int, h: Int) = w / 2f + px * min(w, h)
    fun cy(w: Int, h: Int) = h / 2f + py * min(w, h)

    /** Per ogni vertice x e y sullo schermo e la distanza (1 al centro, meno se più vicino). */
    fun project(m: Mesh, w: Int, h: Int): FloatArray { val r = rot(); val s = scale(w, h); val x0 = cx(w, h); val y0 = cy(w, h); val o = FloatArray(m.count * 3); val d = m.data
        for (i in 0 until m.count) { val k = i * Mesh.S; val x = d[k]; val y = d[k + 1]; val z = d[k + 2]; val q = 1 - (r[6] * x + r[7] * y + r[8] * z) / FAR
            o[i * 3] = x0 + s * (r[0] * x + r[1] * y + r[2] * z) / q; o[i * 3 + 1] = y0 - s * (r[3] * x + r[4] * y + r[5] * z) / q; o[i * 3 + 2] = q }
        return o }

    /** Il punto della texture (0..1) sotto un punto dello schermo; nullo fuori dal modello. */
    fun hit(m: Mesh, x: Float, y: Float, w: Int, h: Int, p: FloatArray = project(m, w, h)): V? = strike(m, x, y, w, h, p)?.second
    /** Come [hit], con la parte toccata. Quelle di [hidden] non ci sono. */
    fun strike(m: Mesh, x: Float, y: Float, w: Int, h: Int, p: FloatArray = project(m, w, h), hidden: Set<Int> = emptySet()): Pair<Int, V>? { var best = Float.MAX_VALUE; var o: V? = null; var who = 0; val ix = m.idx
        for ((part, piece) in m.pieces.withIndex()) if (part !in hidden) for (t in piece.from until piece.to step 3) { val a = ix[t] * 3; val b = ix[t + 1] * 3; val c = ix[t + 2] * 3; val bx = p[b] - p[a]; val by = p[b + 1] - p[a + 1]; val cx = p[c] - p[a]; val cy = p[c + 1] - p[a + 1]; val det = bx * cy - by * cx; if (abs(det) < 1e-9f) continue
            val dx = x - p[a]; val dy = y - p[a + 1]; val v = (dx * cy - dy * cx) / det; val u = (bx * dy - by * dx) / det; if (u < 0 || v < 0 || u + v > 1) continue
            val i0 = (1 - u - v) / p[a + 2]; val i1 = v / p[b + 2]; val i2 = u / p[c + 2]; val q = 1 / (i0 + i1 + i2); if (q >= best) continue; best = q; who = part; val d = m.data; val ka = ix[t] * 8; val kb = ix[t + 1] * 8; val kc = ix[t + 2] * 8
            o = V((d[ka + 6] * i0 + d[kb + 6] * i1 + d[kc + 6] * i2) * q, (d[ka + 7] * i0 + d[kb + 7] * i1 + d[kc + 7] * i2) * q) }
        return o?.let { who to it } }

    companion object { /** Distanza dell'occhio, in raggi del modello. */ const val FAR = 4f }
}

/** Modelli pronti da dipingere. */
enum class Solids(val raw: String) {
    SPHERE("Sfera"), CUBE("Cubo"), CYLINDER("Cilindro"), CONE("Cono"), TORUS("Ciambella"), VASE("Vaso");
    val label get() = tr(raw)

    fun mesh(): Mesh { val b = Builder()
        when (this) {
            SPHERE -> b.lathe(96, 48, { val a = (it - .5f) * PI.toFloat(); cos(a) to sin(a) })
            TORUS -> b.lathe(96, 48, { val a = (it * 2 - 1) * PI.toFloat(); .67f + .33f * cos(a) to .33f * sin(a) })
            VASE -> { val prof = listOf(0f to -1f, .42f to -1f, .5f to -.97f, .66f to -.6f, .72f to -.25f, .6f to .2f, .36f to .55f, .3f to .72f, .4f to .95f, .44f to 1f, .4f to 1f, .3f to .9f, .24f to .7f, .3f to .52f, .5f to .2f, .62f to -.25f, .56f to -.6f, .4f to -.88f, 0f to -.9f); b.lathe(96, 110, { t -> curve(prof, t) }) }
            CYLINDER -> { b.lathe(96, 8, { .7f to -1f + 2 * it }, 0f, 0f, 1f, .62f); b.cap(.7f, 1f, true, .25f, .81f, .17f); b.cap(.7f, -1f, false, .75f, .81f, .17f) }
            CONE -> { b.lathe(96, 32, { .85f * (1 - it) to -1f + 2 * it }, 0f, 0f, 1f, .62f); b.cap(.85f, -1f, false, .5f, .81f, .17f) }
            CUBE -> for (k in 0..5) { val c = k % 3; val r = k / 3; b.grid(8, 8) { u, v -> val x = u * 2 - 1; val y = v * 2 - 1; val p = when (k) { 0 -> floatArrayOf(x, y, 1f); 1 -> floatArrayOf(1f, y, -x); 2 -> floatArrayOf(-x, y, -1f); 3 -> floatArrayOf(-1f, y, x); 4 -> floatArrayOf(x, 1f, -y); else -> floatArrayOf(x, -1f, y) }
                val n = when (k) { 0 -> floatArrayOf(0f, 0f, 1f); 1 -> floatArrayOf(1f, 0f, 0f); 2 -> floatArrayOf(0f, 0f, -1f); 3 -> floatArrayOf(-1f, 0f, 0f); 4 -> floatArrayOf(0f, 1f, 0f); else -> floatArrayOf(0f, -1f, 0f) }; p + n + floatArrayOf((c + .01f + .98f * u) / 3, (r + .01f + .98f * (1 - v)) / 3) } }
        }
        return b.build().fitted() }

    private fun curve(p: List<Pair<Float, Float>>, t: Float): Pair<Float, Float> { val x = t * (p.size - 1); val i = floor(x).toInt().coerceIn(0, p.size - 2); val f = x - i; fun g(k: Int) = p[k.coerceIn(0, p.size - 1)]
        fun c(a: Float, b: Float, c: Float, d: Float) = .5f * (2 * b + (c - a) * f + (2 * a - 5 * b + 4 * c - d) * f * f + (3 * b - a - 3 * c + d) * f * f * f)
        return max(0f, c(g(i - 1).first, g(i).first, g(i + 1).first, g(i + 2).first)) to c(g(i - 1).second, g(i).second, g(i + 1).second, g(i + 2).second) }

    /** Griglie di punti; [f] dà posizione, normale e texture, con u verso destra e v verso l'alto guardando da fuori. */
    private class Builder { private val d = ArrayList<Float>(); private val ix = ArrayList<Int>()
        fun grid(nu: Int, nv: Int, f: (Float, Float) -> FloatArray) { val o = d.size / Mesh.S; for (j in 0..nv) for (i in 0..nu) for (x in f(i.toFloat() / nu, j.toFloat() / nv)) d += x
            for (j in 0 until nv) for (i in 0 until nu) { val a = o + j * (nu + 1) + i; val b = a + 1; val c = a + nu + 1; val e = c + 1; ix += listOf(a, b, e, a, e, c) } }
        /** Solido di rotazione dal profilo [p] (raggio, altezza), percorso dal basso verso l'alto. Occupa sulla texture il rettangolo dato. */
        fun lathe(nu: Int, nv: Int, p: (Float) -> Pair<Float, Float>, l: Float = 0f, t: Float = 0f, w: Float = 1f, h: Float = 1f) = grid(nu, nv) { u, v -> val a = -u * 2 * PI.toFloat(); val (r, y) = p(v); val e = .002f; val (r0, y0) = p(max(0f, v - e)); val (r1, y1) = p(min(1f, v + e)); val dr = r1 - r0; val dy = y1 - y0; val m = sqrt(dr * dr + dy * dy).takeIf { it > 0f } ?: 1f
            floatArrayOf(r * cos(a), y, r * sin(a), dy / m * cos(a), -dr / m, dy / m * sin(a), l + w * (.003f + .994f * u), t + h * (.997f - .994f * v)) }
        fun cap(r: Float, y: Float, top: Boolean, cu: Float, cv: Float, s: Float) = grid(96, 8) { u, v -> val a = (if (top) -u else u) * 2 * PI.toFloat(); val q = r * (1 - v); val x = q * cos(a); val z = q * sin(a); floatArrayOf(x, y, z, 0f, if (top) 1f else -1f, 0f, cu + x / r * s, cv + (if (top) z else -z) / r * s) }
        private fun same(i: Int, j: Int) = (0..2).all { abs(d[i * Mesh.S + it] - d[j * Mesh.S + it]) < 1e-6f }
        fun build() = Mesh(d.toFloatArray(), ix.toIntArray().toList().chunked(3).filter { (a, b, c) -> !same(a, b) && !same(b, c) && !same(a, c) }.flatten().toIntArray()) }
}
