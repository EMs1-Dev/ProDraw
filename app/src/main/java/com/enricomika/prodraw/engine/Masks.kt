package com.enricomika.prodraw.engine

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Operazioni sulle maschere a 8 bit (selezione e riempimento), senza dipendenze da Android. */
object Masks {
    private fun diff(px: ByteArray, i: Int, r: Int, g: Int, b: Int, a: Int): Int {
        val k = i * 4
        return max(max(abs((px[k].toInt() and 255) - r), abs((px[k + 1].toInt() and 255) - g)), max(abs((px[k + 2].toInt() and 255) - b), abs((px[k + 3].toInt() and 255) - a)))
    }

    /**
     * Riempimento a righe da (x, y) su pixel RGBA. Al bordo la copertura è proporzionale alla differenza
     * di colore, così il riempimento entra sotto il contorno sfumato di una linea senza lasciare un alone.
     * Con [wide] il bordo è di due pixel; il secondo si aggiunge solo dove la linea si fa più piena, così una
     * linea sottile non viene scavalcata.
     * Con [everywhere] entrano tutti i pixel di quel colore, anche lontani dal punto.
     */
    fun flood(px: ByteArray, w: Int, h: Int, x: Int, y: Int, tolerance: Float, wide: Boolean = false, everywhere: Boolean = false): ByteArray {
        val out = ByteArray(w * h)
        if (x !in 0 until w || y !in 0 until h) return out
        val s = (y * w + x) * 4
        val r = px[s].toInt() and 255; val g = px[s + 1].toInt() and 255; val b = px[s + 2].toInt() and 255; val a = px[s + 3].toInt() and 255
        val tol = (tolerance * 255f).toInt()
        val full = (-1).toByte()
        var stack = IntArray(4096); var sp = 0
        if (everywhere) { for (i in out.indices) if (diff(px, i, r, g, b, a) <= tol) out[i] = full } else stack[sp++] = y * w + x
        while (sp > 0) {
            val p = stack[--sp]
            if (out[p] == full) continue
            val row = p - p % w
            var l = p; while (l > row && out[l - 1] != full && diff(px, l - 1, r, g, b, a) <= tol) l--
            var e = p; while (e < row + w - 1 && out[e + 1] != full && diff(px, e + 1, r, g, b, a) <= tol) e++
            java.util.Arrays.fill(out, l, e + 1, full)
            for (dir in intArrayOf(-w, w)) {
                val base = row + dir; if (base < 0 || base >= w * h) continue
                var run = false
                for (q in l + dir..e + dir) {
                    val ok = out[q] != full && diff(px, q, r, g, b, a) <= tol
                    if (ok && !run) { if (sp == stack.size) stack = stack.copyOf(sp * 2); stack[sp++] = q }
                    run = ok
                }
            }
        }
        // Contorno di copertura parziale.
        var ring = IntArray(if (wide) 4096 else 0); var rn = 0
        for (yy in 0 until h) for (xx in 0 until w) {
            val i = yy * w + xx
            if (out[i] != 0.toByte()) continue
            val n = (xx > 0 && out[i - 1] == full) || (xx < w - 1 && out[i + 1] == full) || (yy > 0 && out[i - w] == full) || (yy < h - 1 && out[i + w] == full)
            if (n) { val c = 255 - diff(px, i, r, g, b, a); out[i] = c.coerceIn(0, 254).toByte(); if (wide) { if (rn == ring.size) ring = ring.copyOf(rn * 2); ring[rn++] = i } }
        }
        for (k in 0 until rn) {
            val i = ring[k]; val xx = i % w; val yy = i / w; val di = diff(px, i, r, g, b, a)
            for (dir in 0..3) {
                val j = when (dir) { 0 -> if (xx > 0) i - 1 else -1; 1 -> if (xx < w - 1) i + 1 else -1; 2 -> if (yy > 0) i - w else -1; else -> if (yy < h - 1) i + w else -1 }
                if (j < 0 || out[j] != 0.toByte()) continue
                val dj = diff(px, j, r, g, b, a); if (dj >= di) out[j] = (255 - dj).coerceIn(0, 254).toByte()
            }
        }
        return out
    }

    enum class Op { REPLACE, ADD, SUBTRACT }

    fun combine(base: ByteArray?, m: ByteArray, op: Op): ByteArray = when {
        op == Op.REPLACE || (base == null && op == Op.ADD) -> m
        base == null -> ByteArray(m.size) { (255 - (m[it].toInt() and 255)).toByte() }
        op == Op.ADD -> ByteArray(m.size) { max(base[it].toInt() and 255, m[it].toInt() and 255).toByte() }
        else -> ByteArray(m.size) { min(base[it].toInt() and 255, 255 - (m[it].toInt() and 255)).toByte() }
    }

    fun invert(m: ByteArray) = ByteArray(m.size) { (255 - (m[it].toInt() and 255)).toByte() }

    /** Tre passate di media mobile: quasi una gaussiana, costo indipendente dal raggio. */
    fun feather(m: ByteArray, w: Int, h: Int, radius: Int): ByteArray {
        if (radius <= 0) return m
        val r = max(1, radius / 2); var a = m; var b = ByteArray(m.size)
        repeat(3) {
            for (y in 0 until h) box(a, b, y * w, 1, w, r)
            val t = if (a === m) ByteArray(m.size) else a
            for (x in 0 until w) box(b, t, x, w, h, r)
            a = t
        }
        return a
    }

    private fun box(s: ByteArray, d: ByteArray, o: Int, st: Int, n: Int, r: Int) {
        val div = 2 * r + 1; var sum = 0
        for (i in -r..r) sum += s[o + i.coerceIn(0, n - 1) * st].toInt() and 255
        for (i in 0 until n) {
            d[o + i * st] = ((sum + div / 2) / div).toByte()
            sum += (s[o + min(n - 1, i + r + 1) * st].toInt() and 255) - (s[o + max(0, i - r) * st].toInt() and 255)
        }
    }

    /** I punti estremi di ogni riga: bastano per il contorno convesso. */
    fun rims(m: ByteArray, w: Int, h: Int, b: IRect): List<V> { val o = ArrayList<V>(); for (y in b.t until b.b) { val a = y * w; var l = b.l; while (l < b.r && m[a + l] == 0.toByte()) l++; if (l == b.r) continue; var r = b.r; while (m[a + r - 1] == 0.toByte()) r--
        for (x in intArrayOf(l, r)) { o += V(x.toFloat(), y.toFloat()); o += V(x.toFloat(), y + 1f) } }; return o }

    fun bounds(m: ByteArray, w: Int, h: Int): IRect {
        var l = w; var t = h; var r = 0; var b = 0
        for (y in 0 until h) { val o = y * w; for (x in 0 until w) if (m[o + x] != 0.toByte()) { if (x < l) l = x; if (x >= r) r = x + 1; if (y < t) t = y; b = y + 1 } }
        return if (r <= l) IRect.EMPTY else IRect(l, t, r, b)
    }
}
