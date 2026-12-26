package com.enricomika.prodraw.input

import com.enricomika.prodraw.engine.IRect
import com.enricomika.prodraw.engine.V
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Un allineamento raggiunto, da mostrare: la posizione [at] e il tratto [from]..[to] che unisce le due cose allineate. [canvas]: è della tela, non di un altro livello. */
data class SnapLine(val vertical: Boolean, val at: Float, val from: Float, val to: Float, val canvas: Boolean)

/**
 * Aggancia un riquadro alla tela, larga [w] e alta [h], e ai contenuti degli altri livelli, [others].
 * I bordi cercano i bordi e i centri i centri; il centro della tela attira anche i bordi. [reach] è la distanza da cui comincia ad attirare.
 */
class Aligner(private val w: Float, private val h: Float, others: List<IRect>, private val reach: Float) {
    private class Mark(val at: Float, val center: Boolean, val rect: IRect?)
    private val rects = others.filter { !it.isEmpty && !(it.l <= 0 && it.t <= 0 && it.r >= w && it.b >= h) }.distinct()
    private val xs = listOf(Mark(w / 2, true, null), Mark(0f, false, null), Mark(w, false, null)) + rects.flatMap { listOf(Mark((it.l + it.r) / 2f, true, it), Mark(it.l.toFloat(), false, it), Mark(it.r.toFloat(), false, it)) }
    private val ys = listOf(Mark(h / 2, true, null), Mark(0f, false, null), Mark(h, false, null)) + rects.flatMap { listOf(Mark((it.t + it.b) / 2f, true, it), Mark(it.t.toFloat(), false, it), Mark(it.b.toFloat(), false, it)) }

    private class Box(val l: Float, val t: Float, val r: Float, val b: Float)
    private fun around(b: TransformBox): Box { val p = b.quad + b.warp.orEmpty(); return Box(p.minOf { it.x }, p.minOf { it.y }, p.maxOf { it.x }, p.maxOf { it.y }) }
    private fun fits(m: Mark, center: Boolean) = m.center == center || m.rect == null && m.center

    /** Di quanto spostarsi per raggiungere il richiamo più vicino; nullo se sono tutti lontani. A parità vince la tela. */
    private fun pull(marks: List<Mark>, vararg from: Pair<Float, Boolean>): Float? { var best: Float? = null
        for (m in marks) for ((v, c) in from) if (fits(m, c)) { val d = m.at - v; if (abs(d) <= reach && abs(d) < (best?.let(::abs) ?: Float.MAX_VALUE) - .01f) best = d }
        return best }

    /** Il riquadro spostato, se qualcosa lo attira. */
    fun moved(b: TransformBox): TransformBox { val o = around(b)
        return b.move(V(pull(xs, (o.l + o.r) / 2 to true, o.l to false, o.r to false) ?: 0f, pull(ys, (o.t + o.b) / 2 to true, o.t to false, o.b to false) ?: 0f)) }

    /** L'angolo [i] portato in [to], fermandosi agli allineamenti. */
    fun corner(b: TransformBox, i: Int, to: V, mode: TMode): TransformBox {
        val free = b.dragCorner(i, to, mode); if (mode != TMode.DISTORT && !straight(b)) return free
        val c = free.quad[i]; val dx = pull(xs, c.x to false); val dy = pull(ys, c.y to false); if (dx == null && dy == null) return free
        if (mode != TMode.UNIFORM) return b.dragCorner(i, V(c.x + (dx ?: 0f), c.y + (dy ?: 0f)), mode)
        // In proporzione se ne può raggiungere uno solo: il più vicino.
        val o = b.quad[(i + 2) % 4]; val d = b.quad[i] - o; val byX = dx != null && (dy == null || abs(dx) <= abs(dy))
        val k = if (byX) (if (abs(d.x) < 1f) return free else (c.x + dx!! - o.x) / d.x) else if (abs(d.y) < 1f) return free else (c.y + dy!! - o.y) / d.y
        return b.dragCorner(i, o + d * k, mode)
    }

    /** Il lato [k] portato in [to], fermandosi agli allineamenti. */
    fun side(b: TransformBox, k: Int, to: V, mode: TMode): TransformBox {
        val free = b.dragSide(k, to, mode); if (!straight(b)) return free
        val m = free.mid(k); val out = b.mid(k) - b.mid((k + 2) % 4)
        return if (abs(out.x) > abs(out.y)) b.dragSide(k, V(m.x + (pull(xs, m.x to false) ?: return free), m.y), mode) else b.dragSide(k, V(m.x, m.y + (pull(ys, m.y to false) ?: return free)), mode)
    }

    private fun straight(b: TransformBox) = listOf(b.quad[1] - b.quad[0], b.quad[3] - b.quad[0]).all { min(abs(it.x), abs(it.y)) <= .002f * max(abs(it.x), abs(it.y)) }

    /** Gli allineamenti in cui il riquadro si trova adesso. */
    fun lines(b: TransformBox): List<SnapLine> { val o = around(b)
        fun find(vertical: Boolean, marks: List<Mark>, center: Float, lo: Float, hi: Float, from: Float, to: Float, side: Float) = marks.filter { m -> listOf(center to true, lo to false, hi to false).any { (v, c) -> fits(m, c) && abs(m.at - v) < .1f } }
            .groupBy { it.at to (it.rect == null) }.map { (k, l) -> SnapLine(vertical, k.first, if (k.second) 0f else min(from, l.minOf { (if (vertical) it.rect!!.t else it.rect!!.l).toFloat() }), if (k.second) side else max(to, l.maxOf { (if (vertical) it.rect!!.b else it.rect!!.r).toFloat() }), k.second) }
        return (find(true, xs, (o.l + o.r) / 2, o.l, o.r, o.t, o.b, h) + find(false, ys, (o.t + o.b) / 2, o.t, o.b, o.l, o.r, w)).sortedBy { it.canvas } }
}
