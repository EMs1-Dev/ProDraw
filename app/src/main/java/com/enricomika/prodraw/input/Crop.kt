package com.enricomika.prodraw.input

import com.enricomika.prodraw.engine.IRect
import com.enricomika.prodraw.engine.V
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** Il riquadro di ritaglio: centro e misure in pixel della tela, e quanto è girato rispetto a lei, in radianti. */
data class Frame(val c: V, val w: Float, val h: Float, val turn: Float = 0f) {
    /** Dal riquadro, con l'origine al centro, alla tela. */
    fun at(x: Float, y: Float): V { val k = cos(turn); val s = sin(turn); return V(c.x + x * k - y * s, c.y + x * s + y * k) }
    private fun local(p: V): V { val k = cos(turn); val s = sin(turn); val d = p - c; return V(d.x * k + d.y * s, -d.x * s + d.y * k) }
    val corners get() = listOf(at(-w / 2, -h / 2), at(w / 2, -h / 2), at(w / 2, h / 2), at(-w / 2, h / 2))
    val ratio get() = w / h

    /** Cosa si è preso: -1, 0 o 1 per ogni asse. Due zeri spostano tutto. */
    fun grip(p: V, reach: Float): Pair<Int, Int> { val q = local(p); val side = { v: Float, half: Float -> if (abs(v + half) < reach) -1 else if (abs(v - half) < reach) 1 else 0 }; return side(q.x, w / 2) to side(q.y, h / 2) }

    /** Trascina [grip] da [from] a [to]. Con [locked] il riquadro resta in proporzione; [marks] lo attira. */
    fun drag(grip: Pair<Int, Int>, from: V, to: V, locked: Boolean, marks: Marks?): Frame { val (sx, sy) = grip; val m = marks?.takeIf { turn == 0f }
        if (sx == 0 && sy == 0) { val n = c + (to - from); return copy(c = if (m == null) n else V(n.x + (m.pullX(n.x - w / 2, n.x, n.x + w / 2) ?: 0f), n.y + (m.pullY(n.y - h / 2, n.y, n.y + h / 2) ?: 0f))) }
        val d = local(to) - local(from); var nw = if (sx == 0) w else w + sx * d.x; var nh = if (sy == 0) h else h + sy * d.y
        // Il bordo che si muove, sulla tela: quello opposto sta fermo.
        val edgeX = { v: Float -> c.x + sx * (v - w / 2) }; val edgeY = { v: Float -> c.y + sy * (v - h / 2) }
        if (!locked) { if (sx != 0) nw += sx * (m?.pullX(edgeX(nw)) ?: 0f); if (sy != 0) nh += sy * (m?.pullY(edgeY(nh)) ?: 0f) }
        else { var k = if (sx == 0) nh / h else if (sy == 0) nw / w else max(nw / w, nh / h)
            // In proporzione se ne può raggiungere uno solo: il più vicino.
            val px = if (sx == 0) null else m?.pullX(edgeX(k * w)); val py = if (sy == 0) null else m?.pullY(edgeY(k * h))
            if (px != null && (py == null || abs(px) <= abs(py))) k += sx * px / w else if (py != null) k += sy * py / h
            k = max(k, MIN / min(w, h)); nw = k * w; nh = k * h }
        nw = max(nw, MIN); nh = max(nh, MIN); return copy(c = at(sx * (nw - w) / 2, sy * (nh - h) / 2), w = nw, h = nh) }

    /** Il riquadro più grande con questa proporzione che sta in quello attuale. */
    fun shaped(r: Float) = if (w / h > r) copy(w = h * r) else copy(h = w / r)

    fun fits(cw: Float, ch: Float) = corners.all { it.x > -.5f && it.y > -.5f && it.x < cw + .5f && it.y < ch + .5f }
    /** Rimpicciolito quanto basta perché non resti fuori dalla tela, larga [cw] e alta [ch]. */
    fun inside(cw: Float, ch: Float): Frame { if (fits(cw, ch)) return this
        val o = V(c.x.coerceIn(cw * .02f, cw * .98f), c.y.coerceIn(ch * .02f, ch * .98f)); var k = 1f
        fun room(d: Float, at: Float, side: Float) = if (d > 1e-3f) (side - at) / d else if (d < -1e-3f) at / -d else 1f
        for (p in corners) { val d = p - c; k = min(k, min(room(d.x, o.x, cw), room(d.y, o.y, ch))) }
        return copy(c = o, w = max(w * k, 1f), h = max(h * k, 1f)) }

    companion object { const val MIN = 16f }
}

/** Le righe a cui si aggancia il ritaglio: bordi e centro della tela e dei contenuti, [others]. [reach] è la distanza da cui attirano. */
class Marks(w: Float, h: Float, others: List<IRect>, private val reach: Float) {
    private val rects = others.filter { !it.isEmpty }
    private val xs = listOf(0f, w) + rects.flatMap { listOf(it.l.toFloat(), it.r.toFloat()) }; private val ys = listOf(0f, h) + rects.flatMap { listOf(it.t.toFloat(), it.b.toFloat()) }
    private val mx = listOf(w / 2) + rects.map { (it.l + it.r) / 2f }; private val my = listOf(h / 2) + rects.map { (it.t + it.b) / 2f }
    private fun near(marks: List<Float>, v: Float) = marks.map { it - v }.filter { abs(it) <= reach }.minByOrNull { abs(it) }
    fun pullX(edge: Float) = near(xs, edge); fun pullY(edge: Float) = near(ys, edge)
    fun pullX(l: Float, m: Float, r: Float) = listOfNotNull(near(mx, m), near(xs, l), near(xs, r)).minByOrNull { abs(it) }
    fun pullY(t: Float, m: Float, b: Float) = listOfNotNull(near(my, m), near(ys, t), near(ys, b)).minByOrNull { abs(it) }

    /** Le righe toccate adesso da [f]: vere se verticali, con la loro posizione. */
    fun touched(f: Frame): List<Pair<Boolean, Float>> { if (f.turn != 0f) return emptyList(); fun on(a: List<Float>, vararg v: Float) = a.filter { m -> v.any { abs(it - m) < .1f } }.distinct()
        return (on(xs, f.c.x - f.w / 2, f.c.x + f.w / 2) + on(mx, f.c.x)).map { true to it } + (on(ys, f.c.y - f.h / 2, f.c.y + f.h / 2) + on(my, f.c.y)).map { false to it } }
}
