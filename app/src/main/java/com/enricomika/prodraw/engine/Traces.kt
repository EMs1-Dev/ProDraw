package com.enricomika.prodraw.engine

import com.enricomika.prodraw.brush.Brush
import java.util.BitSet
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/** Con cosa si è data una pennellata: [size] è quanto era larga, in pixel della tela, e [opacity] dove stava il cursore. */
data class Ink(val color: Int, val size: Float, val opacity: Float, val brush: Brush)

/**
 * Con quale pennello è stato dipinto ogni punto di un livello, a quadretti di [CELL] pixel. Serve al contagocce dei pennelli.
 *
 * [tiles] segue i riquadri del livello: per ogni quadretto due byte, il posto in [inks] più uno, oppure zero se non si sa.
 * È immutabile come il resto del documento, così annulla, copie e salvataggi non se ne devono occupare. Sta tutto nel livello:
 * portato in un altro disegno continua a sapere com'è fatto.
 */
class Traces(val inks: List<Ink>, val tiles: Array<Tile?>) {
    /** Il pennello di un quadretto, contando da quello in alto a sinistra della tela. */
    fun cell(w: Int, cx: Int, cy: Int): Ink? { val cols = (w + TILE - 1) / TILE; val t = tiles.getOrNull(cy / SIDE * cols + cx / SIDE)?.raw() ?: return null; val tw = min(SIDE, across(w) - cx / SIDE * SIDE); return inks.getOrNull(get(t, cy % SIDE * tw + cx % SIDE) - 1) }

    /** Il pennello sotto un punto della tela; se lì non si sa, il più vicino entro [reach] quadretti. */
    fun at(w: Int, h: Int, x: Int, y: Int, reach: Int = 2): Ink? { val cx = x / CELL; val cy = y / CELL; cell(w, cx, cy)?.let { return it }
        var best: Ink? = null; var far = Int.MAX_VALUE
        for (dy in -reach..reach) for (dx in -reach..reach) { val d = dx * dx + dy * dy; if (d >= far || cx + dx !in 0 until across(w) || cy + dy !in 0 until across(h)) continue; cell(w, cx + dx, cy + dy)?.let { best = it; far = d } }
        return best }

    /** Tutti i quadretti in fila, per riga. */
    private fun grid(w: Int, h: Int): ShortArray { val gw = across(w); val o = ShortArray(gw * across(h)); val cols = (w + TILE - 1) / TILE
        for ((i, t) in tiles.withIndex()) { if (t == null) continue; val b = t.raw(); val l = i % cols * SIDE; val top = i / cols * SIDE; val tw = min(SIDE, gw - l); for (k in 0 until b.size / 2) o[(top + k / tw) * gw + l + k % tw] = get(b, k).toShort() }
        return o }

    /** Gli stessi pennelli in una tela diversa: [from] porta il centro di un quadretto nuovo nella vecchia, in pixel. [scale] è di quanto si è ingrandita. */
    fun moved(w: Int, h: Int, nw: Int, nh: Int, scale: Float, from: (Float, Float) -> V): Traces { val a = grid(w, h); val gw = across(w); val gh = across(h); val kw = across(nw); val n = ShortArray(kw * across(nh))
        for (i in n.indices) { val p = from((i % kw + .5f) * CELL, (i / kw + .5f) * CELL); val x = floor(p.x / CELL).toInt(); val y = floor(p.y / CELL).toInt(); if (x in 0 until gw && y in 0 until gh) n[i] = a[y * gw + x] }
        return Traces(if (scale in .999f..1.001f) inks else inks.map { it.copy(size = it.size * scale) }, cut(n, nw, nh, null, null)) }

    fun tinted(f: (Int) -> Int) = Traces(inks.map { it.copy(color = f(it.color)) }, tiles)

    /** I quadretti come immagine da deformare: posto nei primi due byte, opaco dove si sa. Dove [out] dice di sì non c'è niente. */
    fun image(w: Int, h: Int, out: (Int, Int) -> Boolean): ByteArray { val g = grid(w, h); val gw = across(w); val o = ByteArray(g.size * 4)
        for (i in g.indices) { val v = g[i].toInt() and 0xFFFF; if (v == 0 || out(i % gw, i / gw)) continue; o[i * 4] = v.toByte(); o[i * 4 + 1] = (v shr 8).toByte(); o[i * 4 + 3] = -1 }
        return o }
    /** Il contrario di [image]. */
    fun fromImage(w: Int, h: Int, b: ByteArray) = Traces(inks, cut(ShortArray(b.size / 4) { if (b[it * 4 + 3].toInt() == 0) 0 else get(b, it * 2).toShort() }, w, h, null, null))

    companion object {
        const val CELL = 4
        /** Quadretti sul lato di un riquadro. */
        const val SIDE = TILE / CELL
        /** I posti si scrivono in due byte. */
        const val MOST = 65000
        fun across(n: Int) = (n + CELL - 1) / CELL
        private fun get(b: ByteArray, i: Int) = (b[i * 2].toInt() and 255) or (b[i * 2 + 1].toInt() and 255 shl 8)

        /** Divide i quadretti nei riquadri. Con [only] si rifanno solo quelli; gli altri sono quelli di [old]. */
        private fun cut(g: ShortArray, w: Int, h: Int, old: Array<Tile?>?, only: BitSet?): Array<Tile?> { val cols = (w + TILE - 1) / TILE; val gw = across(w); val gh = across(h)
            return Array(cols * ((h + TILE - 1) / TILE)) { i -> if (only != null && !only[i]) return@Array old?.get(i); val l = i % cols * SIDE; val t = i / cols * SIDE; val tw = min(SIDE, gw - l); val th = min(SIDE, gh - t)
                Tile.of(ByteArray(tw * th * 2) { k -> val v = g[(t + k / 2 / tw) * gw + l + k / 2 % tw].toInt(); (if (k and 1 == 0) v else v shr 8).toByte() }) } }

        /** Cosa succede ai quadretti coperti da un'operazione. */
        enum class Way { /** Sono del nuovo tratto. */ PAINT, /** Resta il pennello, cambia il colore. */ TINT, /** Non si sa più. */ WIPE }

        /**
         * I pennelli dopo un'operazione su [area] (in quadretti). [cover] dice quanto ha toccato ognuno, da 0 a 255: il punto più coperto, e la media.
         * Un tratto si prende i quadretti in cui si vede, e quelli appena sfiorati solo se non erano di nessuno; colore pieno e gomma contano dove coprono tutto.
         */
        fun after(m: Traces?, w: Int, h: Int, area: IRect, cover: (Int, Int) -> Int, mean: (Int, Int) -> Int, way: Way, ink: Ink?, color: Int = 0): Traces? {
            if (m == null && way != Way.PAINT || ink == null && way == Way.PAINT) return m
            val cols = (w + TILE - 1) / TILE; val gw = across(w); val a = area.clip(gw, across(h)); if (a.isEmpty) return m
            var inks = m?.inks ?: emptyList(); val swap = HashMap<Int, Int>()
            fun place(k: Ink): Int { val i = inks.indexOfLast { it == k }; if (i >= 0) return i + 1; if (inks.size >= MOST) return 0; inks = inks + k; return inks.size }
            val mine = if (way == Way.PAINT) place(ink!!) else 0
            var top = 0; if (way == Way.PAINT) for (y in a.t until a.b) for (x in a.l until a.r) top = max(top, cover(x, y)); val sure = max(2, top / 4)
            val out = m?.tiles?.copyOf() ?: arrayOfNulls(cols * ((h + TILE - 1) / TILE))
            for (ty in a.t / SIDE..(a.b - 1) / SIDE) for (tx in a.l / SIDE..(a.r - 1) / SIDE) { val i = ty * cols + tx; val tw = min(SIDE, gw - tx * SIDE); val th = min(SIDE, across(h) - ty * SIDE); val b = m?.tiles?.get(i)?.raw()?.copyOf() ?: if (way == Way.PAINT) ByteArray(tw * th * 2) else continue; var any = false
                for (y in max(a.t, ty * SIDE) until min(a.b, ty * SIDE + th)) for (x in max(a.l, tx * SIDE) until min(a.r, tx * SIDE + tw)) { val k = (y - ty * SIDE) * tw + x - tx * SIDE; val was = get(b, k)
                    val now = when (way) { Way.PAINT -> { val c = cover(x, y); if (c >= sure || c >= 2 && was == 0) mine else was }
                        Way.TINT -> if (was == 0 || mean(x, y) < 230) was else swap.getOrPut(was) { inks.getOrNull(was - 1)?.let { place(it.copy(color = color)) } ?: 0 }
                        Way.WIPE -> if (mean(x, y) < 230) was else 0 }
                    if (now != was) { b[k * 2] = now.toByte(); b[k * 2 + 1] = (now shr 8).toByte(); any = true } }
                if (any) out[i] = Tile.of(b) }
            return if (out.all { it == null }) null else Traces(inks, out) }

        /** I pennelli di più livelli uniti in uno, dal più basso. */
        fun merged(l: List<Traces?>, w: Int, h: Int): Traces? { val on = l.filterNotNull(); if (on.size < 2) return on.firstOrNull()
            val inks = ArrayList<Ink>(); val n = ShortArray(across(w) * across(h)); val place = HashMap<Ink, Int>()
            for (m in on) { val g = m.grid(w, h); val to = IntArray(m.inks.size + 1); m.inks.forEachIndexed { i, k -> to[i + 1] = place.getOrPut(k) { if (inks.size >= MOST) 0 else { inks += k; inks.size } } }
                for (i in g.indices) { val v = g[i].toInt() and 0xFFFF; if (v in 1..m.inks.size) n[i] = to[v].toShort() } }
            return Traces(inks, cut(n, w, h, null, null)) }

        /** I quadretti che un timbro tondo di raggio [r] copre, aggiunti a [into]. */
        fun disc(into: BitSet, w: Int, h: Int, x: Float, y: Float, r: Float) { val gw = across(w); val gh = across(h); val q = max(r, CELL * .5f) / CELL; val cx = x / CELL; val cy = y / CELL
            for (j in max(0, floor(cy - q).toInt())..min(gh - 1, ceil(cy + q).toInt())) { val dy = j + .5f - cy; val s = q * q - dy * dy; if (s < 0f) continue; val e = kotlin.math.sqrt(s); val a = max(0, Math.round(cx - e)); val b = min(gw, max(Math.round(cx + e), a + 1)); if (a < b) into.set(j * gw + a, j * gw + b) } }
    }
}
