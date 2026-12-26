package com.enricomika.prodraw.io

import com.enricomika.prodraw.engine.Mesh
import com.enricomika.prodraw.engine.Morph
import com.enricomika.prodraw.engine.Rig
import com.enricomika.prodraw.engine.Take
import kotlin.math.acos
import kotlin.math.ceil
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** Matrici 4×4 per colonne. */
internal object M4 {
    fun one() = DoubleArray(16) { if (it % 5 == 0) 1.0 else 0.0 }
    fun mul(a: DoubleArray, b: DoubleArray) = DoubleArray(16) { i -> val c = i / 4; val r = i % 4; var v = 0.0; for (k in 0..3) v += a[k * 4 + r] * b[c * 4 + k]; v }
    fun trs(t: FloatArray, q: FloatArray, s: FloatArray): DoubleArray { val l = sqrt(q[0] * q[0] + q[1] * q[1] + q[2] * q[2] + q[3] * q[3]).toDouble().takeIf { it > 0 } ?: 1.0; val x = q[0] / l; val y = q[1] / l; val z = q[2] / l; val w = if (q.all { it == 0f }) 1.0 else q[3] / l
        return doubleArrayOf((1 - 2 * (y * y + z * z)) * s[0], 2 * (x * y + z * w) * s[0], 2 * (x * z - y * w) * s[0], 0.0, 2 * (x * y - z * w) * s[1], (1 - 2 * (x * x + z * z)) * s[1], 2 * (y * z + x * w) * s[1], 0.0, 2 * (x * z + y * w) * s[2], 2 * (y * z - x * w) * s[2], (1 - 2 * (x * x + y * y)) * s[2], 0.0, t[0].toDouble(), t[1].toDouble(), t[2].toDouble(), 1.0) }
    fun inverse(m: DoubleArray): DoubleArray { fun c(a: Int, b: Int, d: Int, e: Int) = m[a] * m[b] - m[d] * m[e]
        val o = one(); val det = m[0] * c(5, 10, 9, 6) - m[4] * c(1, 10, 9, 2) + m[8] * c(1, 6, 5, 2); if (det == 0.0) return o
        o[0] = c(5, 10, 9, 6) / det; o[4] = -c(4, 10, 8, 6) / det; o[8] = c(4, 9, 8, 5) / det; o[1] = -c(1, 10, 9, 2) / det; o[5] = c(0, 10, 8, 2) / det; o[9] = -c(0, 9, 8, 1) / det; o[2] = c(1, 6, 5, 2) / det; o[6] = -c(0, 6, 4, 2) / det; o[10] = c(0, 5, 4, 1) / det
        for (r in 0..2) o[12 + r] = -(o[r] * m[12] + o[4 + r] * m[13] + o[8 + r] * m[14]); return o }
    /** Le normali seguono la matrice dei cofattori, che resta giusta anche con scale diverse sui tre assi. */
    fun cofactor(m: DoubleArray) = doubleArrayOf(m[5] * m[10] - m[6] * m[9], m[6] * m[8] - m[4] * m[10], m[4] * m[9] - m[5] * m[8], m[2] * m[9] - m[1] * m[10], m[0] * m[10] - m[2] * m[8], m[1] * m[8] - m[0] * m[9], m[1] * m[6] - m[2] * m[5], m[2] * m[4] - m[0] * m[6], m[0] * m[5] - m[1] * m[4])
    /** Vero se la matrice specchia. */
    fun mirrored(m: DoubleArray) = cofactor(m).let { m[0] * it[0] + m[1] * it[1] + m[2] * it[2] < 0 }
    fun slerp(a: FloatArray, b: FloatArray, u: Float): FloatArray { var d = a[0] * b[0] + a[1] * b[1] + a[2] * b[2] + a[3] * b[3]; val f = if (d < 0) -1f else 1f; d *= f; val p: Float; val q: Float
        if (d > .9995f) { p = 1 - u; q = u } else { val g = acos(d); val s = sin(g); p = sin((1 - u) * g) / s; q = sin(u * g) / s }; val o = FloatArray(4) { a[it] * p + b[it] * q * f }; val l = sqrt(o.sumOf { (it * it).toDouble() }).toFloat(); for (i in 0..3) o[i] /= l; return o }
}

/**
 * Raccoglie, mentre si legge un file, da quali ossa dipende ogni vertice, e alla fine prepara le animazioni a passo fisso.
 * [pose] dà le matrici delle ossa per un'animazione a un certo istante (-1: a riposo), [blend] la forza delle deformazioni.
 */
internal class Rigger(val takes: List<Triple<String, Double, Double>>, private val pose: (Int, Double) -> List<DoubleArray>, private val blend: (Int, Double) -> FloatArray = { _, _ -> FloatArray(0) }) {
    private var of = ShortArray(4096); private var share = FloatArray(4096); private var n = 0
    /** Deformazioni: primo vertice sorgente, spostamenti e, se ci sono, quelli delle normali. */
    private class Shape(val first: Int, val pos: FloatArray, val nrm: FloatArray?)
    private val shapes = ArrayList<Shape>()
    val rest by lazy { pose(-1, 0.0) }
    val restBlend by lazy { blend(-1, 0.0) }

    /** Un vertice del file: le ossa e il loro peso. Restituisce il numero con cui ritrovarlo. */
    fun vertex(b: IntArray, w: FloatArray): Int { if ((n + 1) * 4 > of.size) { of = of.copyOf(of.size * 2); share = share.copyOf(of.size) }; val sum = w.sum(); for (k in 0..3) { of[n * 4 + k] = b[k].toShort(); share[n * 4 + k] = if (sum > 0f) w[k] / sum else if (k == 0) 1f else 0f }; return n++ }
    fun rigid(bone: Int, count: Int): Int { val first = n; repeat(count) { vertex(intArrayOf(bone, 0, 0, 0), floatArrayOf(1f, 0f, 0f, 0f)) }; return first }
    fun shape(first: Int, pos: FloatArray, nrm: FloatArray?): Int { shapes += Shape(first, pos, nrm); return shapes.size - 1 }
    /** La matrice di riposo di un vertice. */
    fun at(v: Int): DoubleArray { val o = DoubleArray(16); for (k in 0..3) { val w = share[v * 4 + k]; if (w != 0f) { val m = rest[of[v * 4 + k].toInt()]; for (i in 0..15) o[i] += m[i] * w } }; return o }
    fun bonesOf(v: Int) = of[v * 4].toInt()
    fun alone(v: Int) = share[v * 4] == 1f

    /** [fit]: centro e scala con cui il modello è stato messo in una sfera di raggio 1. [tags]: il vertice del file per ogni vertice del modello. */
    fun build(tags: IntArray, fit: FloatArray): Rig? { if (takes.isEmpty()) return null; val nb = rest.size
        fun pack(l: List<DoubleArray>, o: FloatArray, at: Int) { l.forEachIndexed { b, m -> for (r in 0..2) { for (c in 0..2) o[at + b * 12 + r * 4 + c] = (m[c * 4 + r] * fit[3]).toFloat(); o[at + b * 12 + r * 4 + 3] = ((m[12 + r] - fit[r]) * fit[3]).toFloat() } } }
        val still = FloatArray(nb * 12).also { pack(rest, it, 0) }; val per = LIMIT / takes.size
        val list = takes.mapIndexed { i, (name, a, b) -> var fps = 30.0; while ((b - a) * fps * (nb * 12 + shapes.size) > per && fps > 4) fps /= 2; val f = min(ceil((b - a) * fps - 1e-6).toInt().coerceAtLeast(1) + 1, max(2, per / (nb * 12 + shapes.size).coerceAtLeast(1))); val real = (f - 1) / (b - a).coerceAtLeast(1e-6)
            val mats = FloatArray(f * nb * 12); val ws = FloatArray(f * shapes.size); for (k in 0 until f) { val t = a + (b - a) * k / (f - 1); pack(pose(i, t), mats, k * nb * 12); if (shapes.isNotEmpty()) blend(i, t).copyInto(ws, k * shapes.size) }; Take(name, real.toFloat(), f, mats, ws) }
        val morphs = shapes.map { s -> val at = ArrayList<Int>(); val count = s.pos.size / 3; for (v in tags.indices) { val q = tags[v] - s.first; if (q in 0 until count && (0..2).any { s.pos[q * 3 + it] != 0f || s.nrm != null && s.nrm[q * 3 + it] != 0f }) at += v }
            Morph(at.toIntArray(), FloatArray(at.size * 6) { i -> val q = tags[at[i / 6]] - s.first; if (i % 6 < 3) s.pos[q * 3 + i % 6] else s.nrm?.get(q * 3 + i % 6 - 3) ?: 0f }) }
        return Rig(nb, ShortArray(tags.size * 4) { of[tags[it / 4] * 4 + it % 4] }, FloatArray(tags.size * 4) { share[tags[it / 4] * 4 + it % 4] }, still, list, morphs, if (shapes.isEmpty()) FloatArray(0) else restBlend) }

    private fun max(a: Int, b: Int) = if (a > b) a else b
    private companion object { /** Quanti numeri al massimo per tutte le animazioni di un modello. */ const val LIMIT = 12_000_000 }
}
