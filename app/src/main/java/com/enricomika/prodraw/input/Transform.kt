package com.enricomika.prodraw.input

import com.enricomika.prodraw.tr
import com.enricomika.prodraw.engine.IRect
import com.enricomika.prodraw.engine.V
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlin.math.sin

/** Vista della tela: porta le coordinate tela sullo schermo. */
data class View2D(val scale: Float = 1f, val rot: Float = 0f, val tx: Float = 0f, val ty: Float = 0f) {
    private val c get() = cos(rot)
    private val s get() = sin(rot)
    fun toScreen(p: V) = V(tx + scale * (p.x * c - p.y * s), ty + scale * (p.x * s + p.y * c))
    fun toCanvas(x: Float, y: Float): V { val dx = (x - tx) / scale; val dy = (y - ty) / scale; return V(dx * c + dy * s, -dx * s + dy * c) }
    /** Matrice schermo -> tela, per colonne. */
    fun inverse() = floatArrayOf(c / scale, -s / scale, 0f, s / scale, c / scale, 0f, -(c * tx + s * ty) / scale, -(-s * tx + c * ty) / scale, 1f)

    /** Sposta, scala e ruota tenendo sotto le dita lo stesso punto della tela. */
    fun gesture(from: V, to: V, zoom: Float, turn: Float): View2D {
        val z = (scale * zoom).coerceIn(.02f, 60f) / scale; val co = cos(turn) * z; val si = sin(turn) * z
        val dx = tx - from.x; val dy = ty - from.y
        return View2D(scale * z, rot + turn, to.x + dx * co - dy * si, to.y + dx * si + dy * co)
    }

    companion object {
        fun fit(cw: Int, ch: Int, sw: Int, sh: Int, padX: Float, padY: Float, rot: Float = 0f): View2D {
            val s = min((sw - 2 * padX) / cw, (sh - 2 * padY) / ch).coerceAtLeast(.02f)
            return View2D(s, 0f, (sw - cw * s) / 2, (sh - ch * s) / 2)
        }
    }
}

enum class TMode(val raw: String) { FREE("Libera"), UNIFORM("Uniforme"), DISTORT("Distorci"), WARP("Altera");
    val label get() = tr(raw) }

/**
 * Riquadro in trasformazione: quattro angoli (alto sx, alto dx, basso dx, basso sx) e, per Altera, una maglia quadrata di punti di controllo.
 * [tex]: a quali punti dell'originale corrispondono gli angoli, se il riquadro è stato girato attorno al contenuto. [hull]: il contorno del contenuto, nell'originale.
 * [depth]: per ogni punto della maglia, se dove si ripiega sta dietro (-1), in mezzo o davanti (1).
 */
data class TransformBox(val src: IRect, val texW: Int, val texH: Int, val quad: List<V>, val warp: List<V>? = null, val tex: List<V>? = null, val hull: List<V> = rect(src), val depth: List<Int>? = null) {
    val center get() = quad.reduce(V::plus) * .25f
    val rotateHandle: V get() { val top = mid(0); val out = top - center; val l = max(out.len, 1f); return top + out * (1f / l) }
    fun mid(i: Int) = (quad[i] + quad[(i + 1) % 4]) * .5f
    val angle get() = (quad[1] - quad[0]).let { atan2(it.y, it.x) }
    val width get() = (quad[1] - quad[0]).len
    val height get() = (quad[3] - quad[0]).len

    fun map(f: (V) -> V) = copy(quad = quad.map(f), warp = warp?.map(f))
    fun move(d: V) = map { it + d }
    fun rotate(a: Float, c: V = center): TransformBox { val co = cos(a); val si = sin(a); return map { val d = it - c; V(c.x + d.x * co - d.y * si, c.y + d.x * si + d.y * co) } }
    fun scale(k: Float, c: V = center) = map { c + (it - c) * k }

    /** Scala lungo i due assi del riquadro tenendo fermo [pivot]. */
    fun scaleAxes(kx: Float, ky: Float, pivot: V): TransformBox {
        val u = quad[1] - quad[0]; val v = quad[3] - quad[0]; val det = u.x * v.y - u.y * v.x
        if (abs(det) < 1e-3f) return this
        return map { val d = it - pivot; val a = (d.x * v.y - d.y * v.x) / det; val b = (u.x * d.y - u.y * d.x) / det; pivot + u * (a * kx) + v * (b * ky) }
    }

    fun dragCorner(i: Int, to: V, mode: TMode): TransformBox {
        if (mode == TMode.DISTORT) return copy(quad = quad.mapIndexed { k, p -> if (k == i) to else p }, warp = null)
        val o = quad[(i + 2) % 4]; val p = quad[i]
        if (mode == TMode.UNIFORM) { val d = p - o; val l2 = d.x * d.x + d.y * d.y; if (l2 < 1f) return this; val k = ((to.x - o.x) * d.x + (to.y - o.y) * d.y) / l2; return scale(if (abs(k) < .01f) .01f else k, o) }
        val u = quad[1] - quad[0]; val v = quad[3] - quad[0]; val det = u.x * v.y - u.y * v.x; if (abs(det) < 1e-3f) return this
        fun loc(d: V) = V((d.x * v.y - d.y * v.x) / det, (u.x * d.y - u.y * d.x) / det)
        val a = loc(p - o); val b = loc(to - o); fun k(n: Float, d: Float) = if (abs(d) < 1e-3f) 1f else (n / d).let { if (abs(it) < .01f) .01f else it }
        return scaleAxes(k(b.x, a.x), k(b.y, a.y), o)
    }

    /** Lati: 0 alto, 1 destra, 2 basso, 3 sinistra. */
    fun dragSide(i: Int, to: V, mode: TMode): TransformBox {
        val m = mid(i); if (mode == TMode.DISTORT) { val d = to - m; return copy(quad = quad.mapIndexed { k, p -> if (k == i || k == (i + 1) % 4) p + d else p }, warp = null) }
        val o = mid((i + 2) % 4); val d = m - o; val l2 = d.x * d.x + d.y * d.y; if (l2 < 1f) return this
        val k = (((to.x - o.x) * d.x + (to.y - o.y) * d.y) / l2).let { if (abs(it) < .01f) .01f else it }
        return if (mode == TMode.UNIFORM) scale(k, o) else if (i % 2 == 0) scaleAxes(1f, k, o) else scaleAxes(k, 1f, o)
    }

    /** Punti di controllo per lato della maglia; 0 se non c'è. */
    val side get() = warp?.let { sqrt(it.size.toFloat()).roundToInt() } ?: 0
    /** La maglia di [n] punti per lato. Se ce n'era già una resta la sua forma, ripresa con i punti nuovi. */
    fun startWarp(n: Int = side.coerceAtLeast(4)): TransformBox = if (side == n) this else copy(warp = List(n * n) { val u = it % n / (n - 1f); val v = it / n / (n - 1f); if (warp == null) bil(u, v) else surface(warp, side, u, v) }, depth = depth?.let { d -> val m = side; List(n * n) { d[(it / n / (n - 1f) * (m - 1)).roundToInt() * m + (it % n / (n - 1f) * (m - 1)).roundToInt()] } })
    /** Il punto [i] della maglia davanti (1), in mezzo (0) o dietro (-1). */
    fun layer(i: Int, z: Int) = copy(depth = List(side * side) { if (it == i) z else depth?.get(it) ?: 0 }.takeIf { l -> l.any { it != 0 } })
    fun dragWarp(i: Int, to: V): TransformBox { val b = startWarp(); val n = b.side; val w = b.warp!!.toMutableList(); val d = to - w[i]; w[i] = to
        // Muovendo un angolo i punti vicini lo seguono, così la maglia non si accartoccia.
        val x = i % n; val y = i / n; if (x % (n - 1) == 0 && y % (n - 1) == 0) { val p = if (x == 0) 1 else x - 1; val q = if (y == 0) 1 else y - 1; for (k in listOf(y * n + p, q * n + x, q * n + p)) w[k] = w[k] + d * .66f }
        return copy(quad = listOf(w[0], w[n - 1], w[n * n - 1], w[n * n - n]), warp = w) }

    private fun bil(u: Float, v: Float) = (quad[0] * (1 - u) + quad[1] * u) * (1 - v) + (quad[3] * (1 - u) + quad[2] * u) * v

    // Capovolgendo cambia quale punto dell'originale finisce dove; la profondità segue i suoi punti.
    fun flip(horizontal: Boolean) = if (horizontal) copy(quad = listOf(quad[1], quad[0], quad[3], quad[2]), warp = warp?.let { w -> val n = side; List(n * n) { w[it / n * n + n - 1 - it % n] } })
        else copy(quad = listOf(quad[3], quad[2], quad[1], quad[0]), warp = warp?.let { w -> val n = side; List(n * n) { w[(n - 1 - it / n) * n + it % n] } })

    private val pins get() = tex ?: rect(src)
    /** Largo [w] e alto [h], fermo al centro. */
    fun sized(w: Float, h: Float): TransformBox = if (width < .01f || height < .01f) this else scaleAxes(w / width, h / height, center)
    /** Il riquadro girato fino a [a] attorno al contenuto, che resta dov'è. Nullo se è deformato. */
    fun framed(a: Float): TransformBox? { val m = affine() ?: return null; val det = m[0] * m[3] - m[2] * m[1]; if (abs(det) < 1e-9f) return null
        val e = V(cos(a), sin(a)); val n = V(-e.y, e.x); val p = hull.map { V(m[0] * it.x + m[2] * it.y + m[4], m[1] * it.x + m[3] * it.y + m[5]) }
        val x = p.map { it.x * e.x + it.y * e.y }; val y = p.map { it.x * n.x + it.y * n.y }; val l = x.min(); val r = max(x.max(), l + 1f); val t = y.min(); val b = max(y.max(), t + 1f)
        val q = listOf(e * l + n * t, e * r + n * t, e * r + n * b, e * l + n * b)
        return copy(quad = q, tex = q.map { val dx = it.x - m[4]; val dy = it.y - m[5]; V((dx * m[3] - dy * m[2]) / det, (dy * m[0] - dx * m[1]) / det) }) }

    /** Il riquadro girato quanto serve a stare stretto attorno al contenuto: parallelo a uno dei suoi lati, con meno vuoto possibile. */
    fun hugged(): TransformBox? { val m = affine() ?: return null; val p = hull.map { V(m[0] * it.x + m[2] * it.y, m[1] * it.x + m[3] * it.y) }; var best = 0f; var room = Float.MAX_VALUE
        fun area(a: Float): Float { val c = cos(a); val s = sin(a); val x = p.map { it.x * c + it.y * s }; val y = p.map { it.y * c - it.x * s }; return (x.max() - x.min()) * (y.max() - y.min()) }
        // Prima dritto: inclinarlo deve valere la pena, altrimenti un disegno tondo lo girerebbe a caso.
        room = area(0f) * .985f; val q = (PI / 2).toFloat()
        for (i in p.indices) { val d = p[(i + 1) % p.size] - p[i]; if (d.len < 1e-3f) continue; var a = atan2(d.y, d.x) % q; if (a > q / 2) a -= q; if (a < -q / 2) a += q; val r = area(a); if (r < room) { room = r; best = a } }
        return framed(best) }

    /** La stessa trasformazione come [a, b, c, d, tx, ty] sulla tela; nulla se deforma (distorsione, prospettiva, maglia). */
    fun affine(): FloatArray? { if (warp != null) return null; val e = quad[0] - quad[1] + quad[2] - quad[3]; if (e.len > .5f) return null
        val p = quad[1] - quad[0]; val q = quad[3] - quad[0]; val a = pins[1] - pins[0]; val b = pins[3] - pins[0]; val k = a.x * b.y - a.y * b.x; if (abs(k) < 1e-9f) return null
        val u = (p * b.y - q * a.y) * (1f / k); val v = (q * a.x - p * b.x) * (1f / k); val t = quad[0] - u * pins[0].x - v * pins[0].y; return floatArrayOf(u.x, u.y, v.x, v.y, t.x, t.y) }

    /** Vero se [p] sta dentro il riquadro, o dentro la maglia. */
    fun holds(p: V): Boolean { val n = side; val e = warp?.let { w -> (0 until n).map { w[it] } + (1 until n).map { w[it * n + n - 1] } + (n - 2 downTo 0).map { w[(n - 1) * n + it] } + (n - 2 downTo 1).map { w[it * n] } } ?: quad
        var into = false; for (i in e.indices) { val a = e[i]; val b = e[(i + 1) % e.size]; if ((a.y > p.y) != (b.y > p.y) && p.x < (b.x - a.x) * (p.y - a.y) / (b.y - a.y) + a.x) into = !into }; return into }

    /** Vero se il contenuto si vede nello stesso modo, anche quando il riquadro che lo tiene è un altro. */
    fun looks(o: TransformBox): Boolean { fun near(a: List<V>, b: List<V>) = a.size == b.size && a.indices.all { (a[it] - b[it]).len < .02f }
        val a = affine(); val b = o.affine(); if (a != null && b != null) return (hull + o.hull).all { val x = (a[0] - b[0]) * it.x + (a[2] - b[2]) * it.y + a[4] - b[4]; val y = (a[1] - b[1]) * it.x + (a[3] - b[3]) * it.y + a[5] - b[5]; abs(x) < .02f && abs(y) < .02f }
        val n = max(side, o.side); return near(pins, o.pins) && near(quad, o.quad) && (n == 0 || depth == o.depth && near(startWarp(n).warp!!, o.startWarp(n).warp!!)) }

    fun reset() = copy(quad = rect(src), warp = null, tex = null, depth = null)
    /** Al centro della tela, intero, oppure con [fill] grande abbastanza da coprirla tutta. */
    fun fitTo(w: Int, h: Int, fill: Boolean = false): TransformBox { val k = if (fill) max(w / width, h / height) else min(w / width, h / height); val r = reset(); val c = r.center; return r.scale(k * width / max(1f, r.width), c).move(V(w / 2f, h / 2f) - c) }

    /** Triangoli per il motore: x·w, y·w, w, u, v. */
    fun mesh(): FloatArray {
        val t0 = pins[0]; val ta = pins[1] - t0; val tb = pins[3] - t0
        fun tu(u: Float, v: Float) = (t0.x + ta.x * u + tb.x * v) / texW
        fun tv(u: Float, v: Float) = (t0.y + ta.y * u + tb.y * v) / texH
        val w = warp
        if (w != null) {
            val m = side; val n = (m - 1) * 8; val o = FloatArray(n * n * 30); var k = 0
            val g = Array(n + 1) { y -> Array(n + 1) { x -> surface(w, m, x / n.toFloat(), y / n.toFloat()) } }
            fun put(x: Int, y: Int) { val p = g[y][x]; o[k++] = p.x; o[k++] = p.y; o[k++] = 1f; o[k++] = tu(x.toFloat() / n, y.toFloat() / n); o[k++] = tv(x.toFloat() / n, y.toFloat() / n) }
            // Chi si disegna dopo copre: le caselle vicine ai punti portati davanti vanno per ultime.
            val z = depth; val cells = (0 until n * n).toMutableList(); if (z != null) {
                fun deep(i: Int): Float { val fx = (i % n + .5f) / 8; val fy = (i / n + .5f) / 8; val x = fx.toInt(); val y = fy.toInt(); val a = fx - x; val b = fy - y; val d = { q: Int, r: Int -> z[r * m + q].toFloat() }; return (d(x, y) * (1 - a) + d(x + 1, y) * a) * (1 - b) + (d(x, y + 1) * (1 - a) + d(x + 1, y + 1) * a) * b }
                val key = FloatArray(n * n, ::deep); cells.sortBy { key[it] } }
            for (i in cells) { val x = i % n; val y = i / n; put(x, y); put(x + 1, y); put(x, y + 1); put(x + 1, y); put(x + 1, y + 1); put(x, y + 1) }
            return o
        }
        val (a, b, c, d) = quad
        val sx = a.x - b.x + c.x - d.x; val sy = a.y - b.y + c.y - d.y
        val x1 = b.x - c.x; val x2 = d.x - c.x; val y1 = b.y - c.y; val y2 = d.y - c.y; val det = x1 * y2 - x2 * y1
        var g = if (abs(det) < 1e-4f) 0f else (sx * y2 - x2 * sy) / det; var h = if (abs(det) < 1e-4f) 0f else (x1 * sy - sx * y1) / det
        if (min(1 + g, min(1 + h, 1 + g + h)) <= .02f) { g = 0f; h = 0f } // quadrilatero non convesso
        val ws = floatArrayOf(1f, 1 + g, 1 + g + h, 1 + h); val us = floatArrayOf(0f, 1f, 1f, 0f); val vs = floatArrayOf(0f, 0f, 1f, 1f)
        val o = FloatArray(30); var k = 0
        for (i in intArrayOf(0, 1, 2, 0, 2, 3)) { o[k++] = quad[i].x * ws[i]; o[k++] = quad[i].y * ws[i]; o[k++] = ws[i]; o[k++] = tu(us[i], vs[i]); o[k++] = tv(us[i], vs[i]) }
        return o
    }

    /** Superficie morbida che passa per tutti gli [n]×[n] punti: spostarne uno muove solo le caselle vicine. */
    private fun surface(w: List<V>, n: Int, u: Float, v: Float): V {
        // Fuori dal bordo la maglia continua dritta, così una maglia non toccata non deforma niente.
        fun at(x: Int, y: Int): V = if (x < 0) at(0, y) * 2f - at(1, y) else if (x >= n) at(n - 1, y) * 2f - at(n - 2, y) else if (y < 0) at(x, 0) * 2f - at(x, 1) else if (y >= n) at(x, n - 1) * 2f - at(x, n - 2) else w[y * n + x]
        fun k(t: Float) = floatArrayOf((-t + 2 * t * t - t * t * t) / 2, (2 - 5 * t * t + 3 * t * t * t) / 2, (t + 4 * t * t - 3 * t * t * t) / 2, (t * t * t - t * t) / 2)
        val gx = u * (n - 1); val gy = v * (n - 1); val x0 = gx.toInt().coerceIn(0, n - 2); val y0 = gy.toInt().coerceIn(0, n - 2); val kx = k(gx - x0); val ky = k(gy - y0); var x = 0f; var y = 0f
        for (j in 0..3) for (i in 0..3) { val p = at(x0 + i - 1, y0 + j - 1); val c = kx[i] * ky[j]; x += p.x * c; y += p.y * c }
        return V(x, y)
    }

    companion object {
        fun rect(r: IRect) = listOf(V(r.l.toFloat(), r.t.toFloat()), V(r.r.toFloat(), r.t.toFloat()), V(r.r.toFloat(), r.b.toFloat()), V(r.l.toFloat(), r.b.toFloat()))
        fun of(b: IRect, tw: Int, th: Int, hull: List<V> = rect(b)) = TransformBox(b, tw, th, rect(b), hull = hull)
        /** Il contorno convesso di [p]. */
        fun hull(p: List<V>): List<V> { val s = p.distinct().sortedWith(compareBy({ it.x }, { it.y })); if (s.size < 3) return s
            fun half(l: List<V>): List<V> { val o = ArrayList<V>(); for (q in l) { while (o.size > 1 && (o[o.size - 1] - o[o.size - 2]).let { a -> val b = q - o[o.size - 2]; a.x * b.y - a.y * b.x } <= 0) o.removeAt(o.size - 1); o += q }; return o.dropLast(1) }
            return half(s) + half(s.asReversed()) }
        fun snapAngle(a: Float): Float { val s = (PI / 12).toFloat(); return round(a / s) * s }
    }
}
