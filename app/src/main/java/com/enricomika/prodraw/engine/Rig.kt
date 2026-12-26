package com.enricomika.prodraw.engine

import kotlin.math.abs
import kotlin.math.sqrt

/** Un'animazione contenuta nel file: [mats] ha, per ogni istante e per ogni osso, una matrice 3×4 per righe; [weights] la forza di ogni forma. */
class Take(val name: String, val fps: Float, val frames: Int, val mats: FloatArray, val weights: FloatArray) { val seconds get() = (frames - 1).coerceAtLeast(1) / fps }

/** Una deformazione (un sorriso, un occhio chiuso): di quanto si spostano i vertici [at], sei numeri ciascuno per posizione e normale. */
class Morph(val at: IntArray, val d: FloatArray)

/**
 * Ciò che fa muovere un modello. Anche i pezzi rigidi seguono un osso, da soli: così c'è un solo modo di animare.
 * [of] e [share]: fino a quattro ossa per vertice e quanto conta ciascuna. [rest]: le ossa nella posa in cui il modello si dipinge.
 */
class Rig(val bones: Int, val of: ShortArray, val share: FloatArray, val rest: FloatArray, val takes: List<Take>, val shapes: List<Morph> = emptyList(), val restShapes: FloatArray = FloatArray(shapes.size)) {
    private fun blend(m: FloatArray, from: Int, v: Int, o: FloatArray) { o.fill(0f); for (k in 0..3) { val w = share[v * 4 + k]; if (w == 0f) continue; val b = from + of[v * 4 + k] * 12; for (i in 0..11) o[i] += m[b + i] * w } }

    /** I vertici com'erano prima di essere portati dalle ossa: posizione e normale. [data] è il modello a riposo. */
    fun base(data: FloatArray): FloatArray { val n = data.size / Mesh.S; val o = FloatArray(n * 6); val m = FloatArray(12)
        for (v in 0 until n) { blend(rest, 0, v, m); val i = v * Mesh.S; val x = data[i] - m[3]; val y = data[i + 1] - m[7]; val z = data[i + 2] - m[11]
            val c0 = m[5] * m[10] - m[6] * m[9]; val c1 = m[6] * m[8] - m[4] * m[10]; val c2 = m[4] * m[9] - m[5] * m[8]; val det = m[0] * c0 + m[1] * c1 + m[2] * c2; val q = if (abs(det) < 1e-30f) 0f else 1 / det
            o[v * 6] = (c0 * x + (m[2] * m[9] - m[1] * m[10]) * y + (m[1] * m[6] - m[2] * m[5]) * z) * q; o[v * 6 + 1] = (c1 * x + (m[0] * m[10] - m[2] * m[8]) * y + (m[2] * m[4] - m[0] * m[6]) * z) * q; o[v * 6 + 2] = (c2 * x + (m[1] * m[8] - m[0] * m[9]) * y + (m[0] * m[5] - m[1] * m[4]) * z) * q
            // Una normale del modello torna indietro con la trasposta.
            val a = data[i + 3]; val b = data[i + 4]; val c = data[i + 5]; val nx = m[0] * a + m[4] * b + m[8] * c; val ny = m[1] * a + m[5] * b + m[9] * c; val nz = m[2] * a + m[6] * b + m[10] * c; val l = sqrt(nx * nx + ny * ny + nz * nz).takeIf { it > 0f } ?: 1f; o[v * 6 + 3] = nx / l; o[v * 6 + 4] = ny / l; o[v * 6 + 5] = nz / l }
        shapes.forEachIndexed { s, f -> val w = restShapes[s]; if (w != 0f) for (k in f.at.indices) for (j in 0..5) o[f.at[k] * 6 + j] -= f.d[k * 6 + j] * w }
        return o }

    /** Porta i vertici alla posa dell'animazione [take] dopo [t] secondi e li scrive in [out]. */
    fun pose(base: FloatArray, take: Take, t: Float, out: FloatArray) {
        val at = (t * take.fps).coerceIn(0f, take.frames - 1f); val f0 = at.toInt(); val f1 = minOf(f0 + 1, take.frames - 1); val u = at - f0; val nb = bones * 12; val mats = FloatArray(nb) { take.mats[f0 * nb + it] * (1 - u) + take.mats[f1 * nb + it] * u }
        var src = base; if (shapes.isNotEmpty()) { src = base.copyOf(); shapes.forEachIndexed { s, f -> val w = take.weights[f0 * shapes.size + s] * (1 - u) + take.weights[f1 * shapes.size + s] * u; if (abs(w) > 1e-5f) for (k in f.at.indices) for (j in 0..5) src[f.at[k] * 6 + j] += f.d[k * 6 + j] * w } }
        val m = FloatArray(12)
        for (v in 0 until out.size / Mesh.S) { if (share[v * 4] == 1f) System.arraycopy(mats, of[v * 4] * 12, m, 0, 12) else blend(mats, 0, v, m)
            val x = src[v * 6]; val y = src[v * 6 + 1]; val z = src[v * 6 + 2]; val i = v * Mesh.S; out[i] = m[0] * x + m[1] * y + m[2] * z + m[3]; out[i + 1] = m[4] * x + m[5] * y + m[6] * z + m[7]; out[i + 2] = m[8] * x + m[9] * y + m[10] * z + m[11]
            val a = src[v * 6 + 3]; val b = src[v * 6 + 4]; val c = src[v * 6 + 5]
            var nx = (m[5] * m[10] - m[6] * m[9]) * a + (m[6] * m[8] - m[4] * m[10]) * b + (m[4] * m[9] - m[5] * m[8]) * c; var ny = (m[2] * m[9] - m[1] * m[10]) * a + (m[0] * m[10] - m[2] * m[8]) * b + (m[1] * m[8] - m[0] * m[9]) * c; var nz = (m[1] * m[6] - m[2] * m[5]) * a + (m[2] * m[4] - m[0] * m[6]) * b + (m[0] * m[5] - m[1] * m[4]) * c
            val l = sqrt(nx * nx + ny * ny + nz * nz); if (l > 0f) { nx /= l; ny /= l; nz /= l } else { nx = 0f; ny = 0f; nz = 1f }; out[i + 3] = nx; out[i + 4] = ny; out[i + 5] = nz }
    }
}
