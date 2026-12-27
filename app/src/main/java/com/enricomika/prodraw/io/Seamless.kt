package com.enricomika.prodraw.io

import com.enricomika.prodraw.engine.StrokeBuilder.Companion.DEG
import java.util.stream.IntStream
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Come ricavare da una foto una piastrella che si ripete senza giunte.
 * [zoom]: quanto si ingrandisce la foto. [turn]: gradi. [overlap]: quanta parte della piastrella serve a fondere un bordo nell'altro.
 * [hard]: fusione più netta. [even]: toglie le differenze di luce ampie, quelle che fanno vedere la ripetizione. [mirror]: niente fusione, la foto si specchia.
 * [full]: il punto più scuro diventa nero e il più chiaro bianco, o una foto spenta darebbe una grana che non si vede.
 */
data class Weave(val zoom: Float = 1f, val turn: Float = 0f, val overlap: Float = .4f, val hard: Float = .4f, val even: Float = .8f, val mirror: Boolean = false, val negative: Boolean = false, val full: Boolean = true)

object Seamless {
    /** Una piastrella [n]×[n] di grigi (0 nero, 255 bianco) che combacia con sé stessa su tutti i lati. */
    fun tile(g: Gray, n: Int, o: Weave): ByteArray {
        // Una foto molto più grande della piastrella si riduce prima, o il dettaglio diventa rumore.
        if (min(g.w, g.h) >= n * 2.4f * o.zoom && min(g.w, g.h) > 8) return tile(half(g), n, o)
        // La luce media di ogni zona si fonde con dolcezza, il dettaglio in modo più netto: così non si vede né un gradino né una fascia sfocata.
        val low = soft(g); val all = low.sum() / low.size
        val side = min(g.w, g.h); val band = if (o.mirror) 0 else (n * o.overlap.coerceIn(0f, 1f) * .5f).toInt(); val span = if (o.mirror) n / 2f else (n + band).toFloat()
        val k = side / span / o.zoom.coerceIn(.2f, 8f); val c = cos(o.turn * DEG) * k; val s = sin(o.turn * DEG) * k
        val w = .5f - .46f * o.hard.coerceIn(0f, 1f); val broad = FloatArray(band) { ramp((it + .5f) / band, .5f) }; val sharp = FloatArray(band) { ramp((it + .5f) / band, w) }
        val raw = FloatArray(n * n); val px = g.px; val gw = g.w; val gh = g.h; val ox = gw / 2f - .5f; val oy = gh / 2f - .5f
        // Le righe non dipendono l'una dall'altra: se le dividono i processori.
        IntStream.range(0, n).parallel().forEach { y -> for (x in 0 until n) {
            var zone = 0f; var fine = 0f; var e = 0f
            for (j in 0..(if (y < band) 1 else 0)) for (i in 0..(if (x < band) 1 else 0)) {
                val u = (if (o.mirror) fold(x, n) else (x + i * n).toFloat()) + .5f - span / 2; val v = (if (o.mirror) fold(y, n) else (y + j * n).toFloat()) + .5f - span / 2
                val sx = u * c - v * s + ox; val sy = u * s + v * c + oy; val xi = floor(sx).toInt(); val yi = floor(sy).toInt(); val fx = sx - xi; val fy = sy - yi
                val x0 = back(xi, gw); val x1 = back(xi + 1, gw); val y0 = back(yi, gh) * gw; val y1 = back(yi + 1, gh) * gw
                val a = y0 + x0; val b = y0 + x1; val p = y1 + x0; val q = y1 + x1; val wa = (1 - fx) * (1 - fy); val wb = fx * (1 - fy); val wp = (1 - fx) * fy; val wq = fx * fy
                val l = low[a] * wa + low[b] * wb + low[p] * wp + low[q] * wq
                val d = (px[a].toInt() and 255) * wa + (px[b].toInt() and 255) * wb + (px[p].toInt() and 255) * wp + (px[q].toInt() and 255) * wq - l
                val dw = part(sharp, x, i, band) * part(sharp, y, j, band); zone += l * part(broad, x, i, band) * part(broad, y, j, band); fine += d * dw; e += dw * dw }
            // Mescolando due trame diverse il contrasto cala: qui torna quello di prima.
            val v = zone + (all - zone) * o.even + fine / sqrt(max(e, 1e-4f)); raw[y * n + x] = if (o.negative) 255f - v else v } }
        var lo = 0f; var hi = 255f; if (o.full) { val h = IntArray(256); for (v in raw) h[v.toInt().coerceIn(0, 255)]++; val few = raw.size / 100; var a = 0; var k = 0; while (a <= few) a += h[k++]; lo = k - 1f; a = 0; k = 255; while (a <= few) a += h[k--]; hi = k + 1f; if (hi - lo < 8f) { lo = 0f; hi = 255f } }
        val m = 255f / (hi - lo); val out = ByteArray(raw.size) { ((raw[it] - lo) * m + .5f).toInt().coerceIn(0, 255).toByte() }
        return out
    }

    private fun half(g: Gray): Gray { val w = g.w / 2; val h = g.h / 2
        fun v(x: Int, y: Int) = g.px[y * g.w + x].toInt() and 255
        return Gray(w, h, ByteArray(w * h) { val x = it % w * 2; val y = it / w * 2; ((v(x, y) + v(x + 1, y) + v(x, y + 1) + v(x + 1, y + 1) + 2) / 4).toByte() }) }

    /** Il peso della copia [i] al punto [x]: la 0 è quella che resta, la 1 arriva dal bordo opposto. */
    private fun part(w: FloatArray, x: Int, i: Int, band: Int) = if (x >= band) 1f else if (i == 0) w[x] else 1f - w[x]
    private fun ramp(t: Float, w: Float): Float { val u = ((t - .5f + w) / (2 * w)).coerceIn(0f, 1f); return u * u * (3 - 2 * u) }
    private fun fold(x: Int, n: Int): Float = if (x < n / 2) x.toFloat() else (n - 1 - x).toFloat()
    /** Fuori dalla foto si torna indietro come in uno specchio. */
    private fun back(i: Int, n: Int): Int { if (i in 0 until n) return i; val m = Math.floorMod(i, 2 * n); return if (m < n) m else 2 * n - 1 - m }
    /** La foto molto sfocata: tre medie mobili di fila valgono quasi una gaussiana. */
    private fun soft(g: Gray): FloatArray { var a = FloatArray(g.px.size) { (g.px[it].toInt() and 255).toFloat() }; var b = FloatArray(a.size); val r = max(1, min(g.w, g.h) / 12)
        repeat(3) { pass(a, b, g.w, g.h, 1, g.w, r); pass(b, a, g.h, g.w, g.w, 1, r) }; return a }
    private fun pass(a: FloatArray, b: FloatArray, n: Int, rows: Int, step: Int, row: Int, r: Int) { val m = 2 * r + 1
        for (y in 0 until rows) { val o = y * row; var s = 0f; for (i in -r..r) s += a[o + back(i, n) * step]
            for (x in 0 until n) { b[o + x * step] = s / m; s += a[o + back(x + r + 1, n) * step] - a[o + back(x - r, n) * step] } } }

    /** Quanto si vede la giunta: il salto medio tra i lati opposti diviso per quello medio tra pixel vicini. Vicino a 1 non si vede. */
    fun seam(t: ByteArray, n: Int): Float { var j = 0f; var i = 0f; fun v(x: Int, y: Int) = t[y * n + x].toInt() and 255
        for (y in 0 until n) { j += abs(v(0, y) - v(n - 1, y)) + abs(v(y, 0) - v(y, n - 1)); for (x in 1 until n) i += abs(v(x, y) - v(x - 1, y)) + abs(v(y, x) - v(y, x - 1)) }
        return (j / (2 * n)) / max(i / (2f * n * (n - 1)), .01f) }
}
