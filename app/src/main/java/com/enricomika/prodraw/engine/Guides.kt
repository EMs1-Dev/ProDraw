package com.enricomika.prodraw.engine

import com.enricomika.prodraw.tr
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

enum class GuideType(val raw: String) { NONE("Nessuna"), GRID("Griglia 2D"), ISO("Isometrica"), PERSPECTIVE("Prospettiva"), SYMMETRY("Simmetria");
    val label get() = tr(raw) }
enum class SymType(val raw: String) { VERTICAL("Verticale"), HORIZONTAL("Orizzontale"), QUADRANT("Quadranti"), RADIAL("Radiale");
    val label get() = tr(raw) }

data class Guide(
    val type: GuideType = GuideType.NONE,
    val step: Float = 128f,
    val angle: Float = 0f,
    val cx: Float = 0f, val cy: Float = 0f,
    val vps: List<Pair<Float, Float>> = emptyList(),
    val sym: SymType = SymType.VERTICAL,
    val rotational: Boolean = false,
    /** Tratto assistito: aggancia alle linee, o ripete il tratto con la simmetria. */
    val assist: Boolean = true,
    val color: Int = 0xFF3A8DFF.toInt(),
    val alpha: Float = .55f,
    val thickness: Float = 1.5f,
) {
    /** Le copie del tratto; [on]: il livello su cui si disegna segue le guide. */
    fun syms(on: Boolean = true): List<Sym> {
        if (type != GuideType.SYMMETRY || !assist || !on) return emptyList()
        val h = (PI / 2).toFloat(); val q = (PI / 4).toFloat()
        fun m(a: Float) = Sym(cx, cy, angle + a, true)
        fun r(a: Float) = Sym(cx, cy, a, false)
        return if (rotational) when (sym) {
            SymType.VERTICAL, SymType.HORIZONTAL -> listOf(r(2 * h))
            SymType.QUADRANT -> (1..3).map { r(it * h) }
            SymType.RADIAL -> (1..7).map { r(it * q) }
        } else when (sym) {
            SymType.VERTICAL -> listOf(m(h))
            SymType.HORIZONTAL -> listOf(m(0f))
            SymType.QUADRANT -> listOf(m(h), m(0f), r(2 * h))
            SymType.RADIAL -> (0..3).map { m(it * q) } + (1..3).map { r(it * h) }
        }
    }

    /** Direzioni ammesse passando per (x, y), in radianti. */
    fun directions(x: Float, y: Float): List<Float> = when (type) {
        GuideType.GRID -> listOf(angle, angle + (PI / 2).toFloat())
        GuideType.ISO -> listOf(30f, 90f, 150f).map { angle + it * StrokeBuilder.DEG }
        GuideType.PERSPECTIVE -> vps.map { kotlin.math.atan2(it.second - y, it.first - x) } + when (vps.size) {
            1 -> listOf(0f, (PI / 2).toFloat()); 2 -> listOf((PI / 2).toFloat()); else -> emptyList() }
        else -> emptyList()
    }
}

/** Aggancia un tratto alla linea guida più vicina alla direzione iniziale. */
class Snapper(private val g: Guide, private val threshold: Float) {
    private var x0 = 0f; private var y0 = 0f; private var started = false
    private var dx = 0f; private var dy = 0f; private var locked = false

    fun snap(p: Pt): Pt? {
        if (!started) { x0 = p.x; y0 = p.y; started = true; return p }
        val vx = p.x - x0; val vy = p.y - y0
        if (!locked) {
            val d = hypot(vx, vy)
            if (d < threshold) return null
            val best = g.directions(x0, y0).maxByOrNull { abs(cos(it) * vx + sin(it) * vy) } ?: return p
            dx = cos(best); dy = sin(best); locked = true
        }
        val t = vx * dx + vy * dy
        return Pt(x0 + dx * t, y0 + dy * t, p.p, p.tilt, p.az, p.t)
    }
}
