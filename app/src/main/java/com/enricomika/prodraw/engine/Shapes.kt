package com.enricomika.prodraw.engine

import com.enricomika.prodraw.tr
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.round
import kotlin.math.sin

data class V(val x: Float, val y: Float) {
    operator fun plus(o: V) = V(x + o.x, y + o.y)
    operator fun minus(o: V) = V(x - o.x, y - o.y)
    operator fun times(k: Float) = V(x * k, y * k)
    val len get() = hypot(x, y)
}

/** Forme automatiche: il tratto tenuto fermo alla fine diventa una figura pulita. */
sealed class Shape {
    abstract val label: String
    abstract fun outline(): List<V>
    abstract fun perfect(): Shape
    /** Scala e ruota mentre la penna resta appoggiata: [from] è dove si è fermata, [to] dove si trova ora. */
    abstract fun drag(from: V, to: V): Shape
    /** Punti da trascinare per ritoccare la figura. */
    abstract fun nodes(): List<V>
    abstract fun moveNode(i: Int, to: V): Shape
    abstract fun move(d: V): Shape
    /** Figure simili in cui si può trasformare, con il nome da mostrare. */
    abstract fun variants(): List<Pair<String, Shape>>

    data class Line(val a: V, val b: V) : Shape() {
        override val label get() = tr("Linea")
        override fun outline() = segment(a, b)
        override fun perfect(): Shape {
            val d = b - a; val st = (PI / 12).toFloat(); val an = round(atan2(d.y, d.x) / st) * st
            return Line(a, a + V(cos(an), sin(an)) * d.len)
        }
        override fun drag(from: V, to: V) = Line(a, b + (to - from))
        override fun nodes() = listOf(a, b)
        override fun moveNode(i: Int, to: V) = if (i == 0) Line(to, b) else Line(a, to)
        override fun move(d: V) = Line(a + d, b + d)
        override fun variants() = listOf(tr("Allinea") to perfect(), tr("Aggiungi un nodo") to Poly(listOf(a, (a + b) * .5f, b), false))
    }

    data class Arc(val c: V, val r: Float, val a0: Float, val sweep: Float) : Shape() {
        override val label get() = tr("Arco")
        override fun outline(): List<V> { val n = max(8, (abs(sweep) * r / 3f).toInt()); return (0..n).map { val a = a0 + sweep * it / n; V(c.x + cos(a) * r, c.y + sin(a) * r) } }
        override fun perfect(): Shape { val h = (PI / 2).toFloat(); return copy(sweep = (round(sweep / h).let { if (it == 0f) (if (sweep < 0) -1f else 1f) else it }) * h) }
        override fun drag(from: V, to: V): Shape { val (k, a) = ratio(c, from, to); return copy(r = r * k, a0 = a0 + a) }
        private fun at(t: Float) = V(c.x + cos(a0 + sweep * t) * r, c.y + sin(a0 + sweep * t) * r)
        override fun nodes() = listOf(at(0f), at(.5f), at(1f))
        /** Il nodo di mezzo scorre solo lungo l'asse dell'arco, così resta sotto il dito. */
        override fun moveNode(i: Int, to: V): Shape { val n = nodes().toMutableList()
            if (i != 1) n[i] = to else { val m = (n[0] + n[2]) * .5f; val k = n[2] - n[0]; val u = V(-k.y, k.x) * (1 / max(k.len, 1e-3f)); val d = to - m; n[1] = m + u * (d.x * u.x + d.y * u.y) }
            return through(n[0], n[1], n[2]) ?: this }
        override fun move(d: V) = copy(c = c + d)
        override fun variants() = listOf(tr("Quarti di cerchio") to perfect(), tr("Cerchio") to Ellipse(c, r, r, 0f))
    }

    data class Ellipse(val c: V, val rx: Float, val ry: Float, val rot: Float) : Shape() {
        override val label get() = if (abs(rx - ry) < .5f) tr("Cerchio") else tr("Ellisse")
        override fun outline(): List<V> {
            val n = max(24, ((rx + ry) * PI / 3).toInt()); val cs = cos(rot); val sn = sin(rot)
            return (0..n).map { val a = (2 * PI * it / n).toFloat(); val x = cos(a) * rx; val y = sin(a) * ry; V(c.x + x * cs - y * sn, c.y + x * sn + y * cs) }
        }
        override fun perfect(): Shape { val r = (rx + ry) / 2; return copy(rx = r, ry = r) }
        override fun drag(from: V, to: V): Shape { val (k, a) = ratio(c, from, to); return copy(rx = rx * k, ry = ry * k, rot = rot + a) }
        private val u get() = V(cos(rot), sin(rot)) * rx
        private val v get() = V(-sin(rot), cos(rot)) * ry
        override fun nodes() = listOf(c + u, c + v, c - u, c - v)
        /** Si muove un'estremità, quella opposta resta ferma. */
        override fun moveNode(i: Int, to: V): Shape { val o = nodes()[(i + 2) % 4]; val d = if (i < 2) to - o else o - to; val h = (d.len / 2).coerceAtLeast(1f); val a = atan2(d.y, d.x); val m = (to + o) * .5f
            return if (i % 2 == 0) Ellipse(m, h, ry, a) else Ellipse(m, rx, h, a - (PI / 2).toFloat()) }
        override fun move(d: V) = copy(c = c + d)
        override fun variants() = if (abs(rx - ry) < .5f) emptyList() else listOf(tr("Cerchio") to perfect())
    }

    data class Poly(val pts: List<V>, val closed: Boolean) : Shape() {
        override val label get() = when { !closed -> tr("Spezzata"); pts.size == 3 -> tr("Triangolo"); pts.size == 4 -> tr("Quadrilatero"); else -> tr("Poligono") }
        private val center get() = pts.reduce(V::plus) * (1f / pts.size)
        override fun outline() = (if (closed) pts + pts[0] else pts).zipWithNext().flatMap { (a, b) -> segment(a, b) }
        override fun perfect(): Shape {
            if (!closed) return this
            val c = center; val r = pts.map { (it - c).len }.average().toFloat(); val n = pts.size
            val dir = if (signedArea(pts) >= 0) 1 else -1
            // Un lato in orizzontale se è già quasi così, altrimenti si tiene l'orientamento disegnato.
            val e = pts[1] - pts[0]; var ang = atan2(e.y, e.x); val st = (PI / 12).toFloat(); ang = round(ang / st) * st
            val a0 = ang - dir * (PI / 2 + PI / n).toFloat()
            return Poly((0 until n).map { val a = a0 + dir * (2 * PI * it / n).toFloat(); V(c.x + cos(a) * r, c.y + sin(a) * r) }, true)
        }
        override fun drag(from: V, to: V): Shape {
            val c = center; val (k, a) = ratio(c, from, to); val cs = cos(a) * k; val sn = sin(a) * k
            return copy(pts = pts.map { val d = it - c; V(c.x + d.x * cs - d.y * sn, c.y + d.x * sn + d.y * cs) })
        }
        override fun nodes() = pts
        override fun moveNode(i: Int, to: V) = copy(pts = pts.mapIndexed { k, p -> if (k == i) to else p })
        override fun move(d: V) = copy(pts = pts.map { it + d })
        /** Il rettangolo più vicino a un quadrilatero. */
        private fun rectangle(square: Boolean): Shape { val c = center; val e = (pts[1] - pts[0]) + (pts[2] - pts[3]); val f = (pts[2] - pts[1]) + (pts[3] - pts[0]); var w = e.len / 4; var h = f.len / 4; if (square) { w = (w + h) / 2; h = w }
            val u = e * (1 / max(e.len, 1e-3f)); val n = V(-u.y, u.x) * (if (u.x * f.y - u.y * f.x >= 0) 1f else -1f); return Poly(listOf(c - u * w - n * h, c + u * w - n * h, c + u * w + n * h, c - u * w + n * h), true) }
        /** Un vertice in più a metà del lato più lungo. */
        private fun split(): Shape { val n = if (closed) pts.size else pts.size - 1; val i = (0 until n).maxBy { (pts[(it + 1) % pts.size] - pts[it]).len }; return copy(pts = pts.toMutableList().apply { add(i + 1, (pts[i] + pts[(i + 1) % pts.size]) * .5f) }) }
        override fun variants(): List<Pair<String, Shape>> = listOfNotNull(
            if (!closed) null else if (pts.size == 4) tr("Rettangolo") to rectangle(false) else null, if (!closed) null else if (pts.size == 4) tr("Quadrato") to rectangle(true) else if (pts.size == 3) tr("Equilatero") to perfect() else tr("Regolare") to perfect(),
            if (pts.size < 3) null else if (closed) tr("Apri") to Poly(pts, false) else tr("Chiudi") to Poly(pts, true), if (pts.size < 24) tr("Aggiungi un nodo") to split() else null)
    }

    companion object {
        fun signedArea(p: List<V>): Float { var s = 0f; for (i in p.indices) { val a = p[i]; val b = p[(i + 1) % p.size]; s += a.x * b.y - b.x * a.y }; return s / 2 }
        fun segment(a: V, b: V): List<V> { val n = max(1, ((b - a).len / 3f).toInt()); return (0..n).map { a + (b - a) * (it / n.toFloat()) } }
        /** L'arco che parte da [a], passa per [m] e arriva in [b]; nullo se sono allineati. */
        private fun through(a: V, m: V, b: V): Arc? { val (c, r) = circle(a, m, b) ?: return null; if (r > 1e5f) return null; val full = (2 * PI).toFloat()
            val a0 = atan2(a.y - c.y, a.x - c.x); var s = (atan2(b.y - c.y, b.x - c.x) - a0) % full; if (s < 0) s += full; val turn = (m.x - a.x) * (b.y - m.y) - (m.y - a.y) * (b.x - m.x); return Arc(c, r, a0, if (turn >= 0) s else s - full) }
        private fun ratio(c: V, f: V, t: V): Pair<Float, Float> {
            val a = f - c; val b = t - c
            if (a.len < 1f) return 1f to 0f
            return (b.len / a.len).coerceIn(.05f, 20f) to StrokeBuilder.wrap(atan2(b.y, b.x) - atan2(a.y, a.x))
        }

        /** Nulla se il tratto non somiglia a nessuna figura. */
        fun recognize(input: List<V>): Shape? {
            if (input.size < 3) return null
            val p = resample(input, 96) ?: return null
            var len = 0f; for (i in 1 until p.size) len += (p[i] - p[i - 1]).len
            if (len < 12f) return null
            val diag = hypot(p.maxOf { it.x } - p.minOf { it.x }, p.maxOf { it.y } - p.minOf { it.y })
            val a = p.first(); val b = p.last(); val chord = (b - a).len
            if (chord > len * .88f && p.maxOf { distSeg(it, a, b) } < chord * .06f) return Line(a, b)
            if (chord < len * .18f) {
                val el = fitEllipse(p); val ee = p.map { ellipseDist(it, el) }.average().toFloat() / diag
                val poly = corners(p, diag * .075f)
                val pe = if (poly.size >= 3) p.minOfPoly(poly) / diag else 1f
                if (poly.size in 3..4 && pe < ee * 1.15f) return Poly(poly, true)
                if (ee < .06f) return el
                if (poly.size in 3..8 && pe < .05f) return Poly(poly, true)
                return null
            }
            circle(a, p[p.size / 2], b)?.let { (c, r) ->
                if (r < len * 4 && p.map { abs((it - c).len - r) }.average() < diag * .025f) {
                    var sw = 0f; for (i in 1 until p.size) { val u = p[i - 1] - c; val v = p[i] - c; sw += StrokeBuilder.wrap(atan2(v.y, v.x) - atan2(u.y, u.x)) }
                    val s = a - c; return Arc(c, r, atan2(s.y, s.x), sw)
                }
            }
            val r = rdp(p, diag * .06f)
            if (r.size in 3..10) { val e = p.map { q -> r.zipWithNext().minOf { (u, v) -> distSeg(q, u, v) } }.average(); if (e < diag * .02f) return Poly(r, false) }
            return null
        }

        private fun List<V>.minOfPoly(q: List<V>) = map { p -> (q + q[0]).zipWithNext().minOf { (u, v) -> distSeg(p, u, v) } }.average().toFloat()

        private fun resample(p: List<V>, n: Int): List<V>? {
            var len = 0f; for (i in 1 until p.size) len += (p[i] - p[i - 1]).len
            if (len <= 0f) return null
            val st = len / (n - 1); val o = ArrayList<V>(n); o += p[0]; var acc = 0f
            for (i in 1 until p.size) {
                val d = (p[i] - p[i - 1]).len; if (d == 0f) continue
                var t = st - acc
                while (t <= d && o.size < n) { o += p[i - 1] + (p[i] - p[i - 1]) * (t / d); t += st }
                acc = d - (t - st)
            }
            while (o.size < n) o += p.last()
            return o
        }

        fun distSeg(p: V, a: V, b: V): Float {
            val d = b - a; val l2 = d.x * d.x + d.y * d.y
            val t = if (l2 == 0f) 0f else (((p.x - a.x) * d.x + (p.y - a.y) * d.y) / l2).coerceIn(0f, 1f)
            return (p - (a + d * t)).len
        }

        private fun rdp(p: List<V>, eps: Float): List<V> {
            if (p.size < 3) return p
            var mi = 0; var md = 0f
            for (i in 1 until p.size - 1) { val d = distSeg(p[i], p.first(), p.last()); if (d > md) { md = d; mi = i } }
            return if (md <= eps) listOf(p.first(), p.last()) else rdp(p.subList(0, mi + 1), eps).dropLast(1) + rdp(p.subList(mi, p.size), eps)
        }

        private fun corners(p: List<V>, eps: Float): List<V> {
            val far = p.indices.maxBy { (p[it] - p[0]).len }
            if (far == 0 || far == p.size - 1) return emptyList()
            var c = rdp(p.subList(0, far + 1), eps).dropLast(1) + rdp(p.subList(far, p.size), eps)
            if (c.size > 1 && (c.last() - c.first()).len < eps * 3) c = c.dropLast(1)
            // Toglie i vertici quasi dritti, per esempio l'inizio del tratto a metà di un lato.
            var again = true
            while (again && c.size > 3) {
                again = false
                for (i in c.indices) {
                    val u = c[(i + c.size - 1) % c.size] - c[i]; val v = c[(i + 1) % c.size] - c[i]
                    val cs = ((u.x * v.x + u.y * v.y) / (u.len * v.len + 1e-6f)).coerceIn(-1f, 1f)
                    if (acos(cs) > 2.6f) { c = c.filterIndexed { k, _ -> k != i }; again = true; break }
                }
            }
            return c
        }

        private fun fitEllipse(p: List<V>): Ellipse {
            val c = p.reduce(V::plus) * (1f / p.size)
            var xx = 0f; var yy = 0f; var xy = 0f
            for (q in p) { val d = q - c; xx += d.x * d.x; yy += d.y * d.y; xy += d.x * d.y }
            xx /= p.size; yy /= p.size; xy /= p.size
            val rot = .5f * atan2(2 * xy, xx - yy)
            // Semiassi dall'ingombro lungo gli assi principali: i momenti sottostimano le ellissi allungate.
            val cs = cos(rot); val sn = sin(rot)
            val u = p.map { (it.x - c.x) * cs + (it.y - c.y) * sn }.sorted(); val v = p.map { -(it.x - c.x) * sn + (it.y - c.y) * cs }.sorted()
            val o = V((u.first() + u.last()) / 2, (v.first() + v.last()) / 2); val ctr = V(c.x + o.x * cs - o.y * sn, c.y + o.x * sn + o.y * cs)
            var rx = (u.last() - u.first()) / 2; var ry = (v.last() - v.first()) / 2
            if (ry > rx * .9f && rx > ry * .9f) { val r = (rx + ry) / 2; rx = r; ry = r }
            return Ellipse(ctr, max(rx, 1f), max(ry, 1f), rot)
        }

        private fun ellipseDist(p: V, e: Ellipse): Float {
            val d = p - e.c; val cs = cos(e.rot); val sn = sin(e.rot); val x = d.x * cs + d.y * sn; val y = -d.x * sn + d.y * cs
            val k = hypot(x / e.rx, y / e.ry); if (k < 1e-4f) return e.ry
            return hypot(x, y) * abs(1 - 1 / k)
        }

        private fun circle(a: V, b: V, c: V): Pair<V, Float>? {
            val d = 2 * (a.x * (b.y - c.y) + b.x * (c.y - a.y) + c.x * (a.y - b.y)); if (abs(d) < 1e-3f) return null
            val a2 = a.x * a.x + a.y * a.y; val b2 = b.x * b.x + b.y * b.y; val c2 = c.x * c.x + c.y * c.y
            val o = V((a2 * (b.y - c.y) + b2 * (c.y - a.y) + c2 * (a.y - b.y)) / d, (a2 * (c.x - b.x) + b2 * (a.x - c.x) + c2 * (b.x - a.x)) / d)
            return o to (a - o).len
        }
    }
}
