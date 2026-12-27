package com.enricomika.prodraw.engine

import com.enricomika.prodraw.brush.Brush
import com.enricomika.prodraw.brush.P
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

/** Un punto della penna in coordinate tela. [tilt] in radianti (0 = verticale), [az] orientamento. */
class Pt(val x: Float, val y: Float, val p: Float, val tilt: Float = 0f, val az: Float = 0f, val t: Long = 0)

/** Un tratto sul foglio di prova dell'editor dei pennelli; [done]: il dito si è alzato. */
class Scrawl(val points: List<Pt>, val pen: Boolean, val done: Boolean = true)

/** Elenco piatto di timbri: x, y, raggio, rotazione | rotondità, alfa, grana x, y | r, g, b, verso | rotazione e profondità della grana, sfocatura, carica. */
class Dabs {
    var data = FloatArray(STRIDE * 256)
    var n = 0
    fun add(x: Float, y: Float, r: Float, rot: Float, round: Float, alpha: Float, gx: Float, gy: Float, cr: Float, cg: Float, cb: Float, flip: Float, turn: Float = 0f, deep: Float = 1f, blur: Float = 0f, load: Float = 1f) {
        if ((n + 1) * STRIDE > data.size) data = data.copyOf(data.size * 2)
        val i = n++ * STRIDE
        data[i] = x; data[i + 1] = y; data[i + 2] = r; data[i + 3] = rot; data[i + 4] = round; data[i + 5] = alpha
        data[i + 6] = gx; data[i + 7] = gy; data[i + 8] = cr; data[i + 9] = cg; data[i + 10] = cb; data[i + 11] = flip; data[i + 12] = turn; data[i + 13] = deep; data[i + 14] = blur; data[i + 15] = load
    }
    fun clear() { n = 0 }
    companion object { const val STRIDE = 16 }
}

/** Copia speculare o ruotata attorno a (cx, cy). */
class Sym(private val cx: Float, private val cy: Float, private val angle: Float, private val mirror: Boolean) {
    private val c = cos(if (mirror) 2 * angle else angle)
    private val s = sin(if (mirror) 2 * angle else angle)
    fun x(x: Float, y: Float) = cx + (x - cx) * c + (if (mirror) 1 else -1) * (y - cy) * s
    fun y(x: Float, y: Float) = cy + (x - cx) * s + (if (mirror) -1 else 1) * (y - cy) * c
    fun rot(r: Float) = if (mirror) 2 * angle - r + PI.toFloat() else r + angle
    fun flip(f: Float) = if (mirror) -f else f
}

class StrokeSpec(
    val brush: Brush,
    val diameter: Float,
    val color: Int,
    val seed: Int,
    val pen: Boolean,
    val syms: List<Sym> = emptyList(),
    /** Stabilizzazione globale scelta nelle preferenze, sommata a quella del pennello. */
    val extraSmooth: Float = 0f,
    val wetMinSpacing: Boolean = false,
    /** Colore secondario, per i pennelli che ne usano due. */
    val second: Int = color,
)

/**
 * Trasforma i punti della penna in timbri. È deterministico: gli stessi punti con lo stesso seme danno
 * gli stessi timbri, così il tratto si può rifare per l'affusolatura finale e per le forme automatiche.
 */
class StrokeBuilder(private val s: StrokeSpec, private val totalLength: Float = -1f) {
    val out = Dabs()
    var length = 0f; private set

    private val b = s.brush
    private val rnd = Random(s.seed)
    private val smooth = 1f - (1f - b[P.STREAMLINE]) * (1f - s.extraSmooth)
    private val window = ArrayDeque<Pt>()
    private val windowSize = 1 + (b[P.STABILIZE] * 24).toInt()

    // Filtro del movimento: il percorso degli ultimi [reach] pixel, un punto ogni [grid].
    private val motion = b[P.MOTION]; private val reach = 12f + 190f * motion * motion; private val grid = max(1f, reach / 48f)
    private val trail = ArrayDeque<V>()

    /** Quanto colore resta, per i soli pennelli bagnati. */
    private val attack = if (s.wetMinSpacing && b.on(P.WET) && b[P.ATTACK] < 1f) .02f + .98f * b[P.ATTACK] else 1f

    private var last: Pt? = null       // ultimo punto filtrato
    private var mid: Pt? = null        // fine dell'ultimo segmento disegnato
    private var lastRaw: Pt? = null
    private var toNext = 0f            // distanza al prossimo timbro
    private var speed = 0f
    private var dir = 0f
    private var hasDir = false
    private var pressure = -1f
    /** Il colore di questo tratto, prima di ciò che cambia timbro per timbro. */
    val tone: Int
    private val lively = b.lively
    private val hsv = FloatArray(3)

    init {
        val h = rnd.nextFloat() - .5f; val v = rnd.nextFloat() - .5f
        var c = s.color; if (b[P.SEC_S] > 0f) c = blend(c, s.second, rnd.nextFloat() * b[P.SEC_S])
        tone = if (b[P.HUE_S] > 0f || b[P.VAL_S] > 0f || b[P.SAT_S] > 0f) shift(c, h * b[P.HUE_S], if (b[P.SAT_S] > 0f) (rnd.nextFloat() - .5f) * b[P.SAT_S] else 0f, v * b[P.VAL_S]) else c
    }

    private fun shift(c: Int, h: Float, s: Float, v: Float): Int { rgbToHsv(c, hsv); return hsvToRgb((hsv[0] + h + 2f) % 1f, (hsv[1] + s).coerceIn(0f, 1f), (hsv[2] + v).coerceIn(0f, 1f)) }

    /** Il colore di un timbro, con pressione [p] e inclinazione [k] in 0..1. */
    private fun tint(p: Float, k: Float): Int {
        val w = 1f - (1f - part(b[P.PRESS_SEC], p)) * (1f - b[P.TILT_SEC] * k) * (1f - if (b[P.SEC_J] > 0f) rnd.nextFloat() * b[P.SEC_J] else 0f)
        val c = if (w > 0f) blend(tone, s.second, w) else tone
        val h = (rnd.nextFloat() - .5f) * b[P.HUE_J] + (b[P.PRESS_HUE] * p + b[P.TILT_HUE] * k) * .5f
        val sa = (rnd.nextFloat() - .5f) * 2f * b[P.SAT_J] + b[P.PRESS_SAT] * p + b[P.TILT_SAT] * k
        val v = (rnd.nextFloat() - .5f) * 2f * b[P.VAL_J] + b[P.PRESS_VAL] * p + b[P.TILT_VAL] * k
        return if (h == 0f && sa == 0f && v == 0f) c else shift(c, h, sa, v)
    }

    fun add(raw: Pt) {
        val lr = lastRaw
        if (lr != null) {
            val dt = (raw.t - lr.t).coerceIn(1, 100).toFloat()
            val v = hypot(raw.x - lr.x, raw.y - lr.y) / dt
            speed += (v / 6f - speed) * .25f
        }
        lastRaw = raw
        // Senza penna la pressione non esiste: la si ricava dalla velocità, come farebbe la mano.
        val target = if (s.pen) raw.p else (.8f - .45f * min(1f, speed))
        pressure = if (pressure < 0) (if (s.pen) target else .55f) else pressure + (target - pressure) * (if (s.pen) .6f else .2f)
        var q = Pt(raw.x, raw.y, pressure, raw.tilt, raw.az, raw.t)
        if (windowSize > 1) {
            window.addLast(q); if (window.size > windowSize) window.removeFirst()
            var x = 0f; var y = 0f; for (w in window) { x += w.x; y += w.y }
            q = Pt(x / window.size, y / window.size, q.p, q.tilt, q.az, q.t)
        }
        if (motion > 0f) q = settle(q)
        val l = last
        if (l == null) { last = q; mid = q; toNext = 0f; return }
        val k = 1f - smooth * .92f
        step(Pt(l.x + (q.x - l.x) * k, l.y + (q.y - l.y) * k, q.p, q.tilt, q.az, q.t))
    }

    /** Il punto sulla retta che meglio segue l'ultimo pezzo di percorso: i tremolii più corti di quel pezzo spariscono, la direzione resta. */
    private fun settle(q: Pt): Pt {
        val o = trail.lastOrNull(); if (o == null) { trail.addLast(V(q.x, q.y)); return q }
        val d = hypot(q.x - o.x, q.y - o.y); val n = (d / grid).toInt()
        for (i in 1..n) { val t = i * grid / d; trail.addLast(V(o.x + (q.x - o.x) * t, o.y + (q.y - o.y) * t)) }
        val most = (reach / grid).toInt() + 1; while (trail.size > most) trail.removeFirst()
        if (trail.size < 3) return q
        val c = trail.size - 1; var mx = 0f; var my = 0f; for (v in trail) { mx += v.x; my += v.y }; mx /= trail.size; my /= trail.size
        var sx = 0f; var sy = 0f; var ss = 0f; trail.forEachIndexed { i, v -> val u = i - c / 2f; sx += u * (v.x - mx); sy += u * (v.y - my); ss += u * u }
        val at = c * .3f; val fx = mx + sx / ss * at; val fy = my + sy / ss * at; val back = b[P.MOTION_EXPR] * (1f - .6f * motion)
        return Pt(mix(fx, q.x, back), mix(fy, q.y, back), q.p, q.tilt, q.az, q.t)
    }

    private fun step(q: Pt) {
        val l = last!!; val m0 = mid!!
        if (hypot(q.x - l.x, q.y - l.y) < .05f) { last = Pt(l.x, l.y, q.p, q.tilt, q.az, q.t); return }
        val m1 = lerp(l, q, .5f)
        curve(m0, l, m1)
        mid = m1; last = q
    }

    /** Porta il tratto fino all'ultimo punto reale (la stabilizzazione resta sempre un po' indietro). */
    fun finish() {
        val r = lastRaw ?: return
        if (length == 0f && last != null && hypot(r.x - last!!.x, r.y - last!!.y) < .5f && toNext == 0f) { dab(last!!); return }
        if (windowSize > 1) for (i in 0 until windowSize) add(Pt(r.x, r.y, r.p, r.tilt, r.az, r.t + 1))
        if (smooth > .02f || motion > 0f) {
            val l = last!!; val n = 4
            for (i in 1..n) step(lerp(l, Pt(r.x, r.y, pressure, r.tilt, r.az, r.t), i / n.toFloat()))
        }
        val m = mid!!; val e = last!!
        if (hypot(e.x - m.x, e.y - m.y) > .05f) curve(m, lerp(m, e, .5f), e)
    }

    /** Coda provvisoria: dal punto già disegnato fino a dove la penna dovrebbe trovarsi al prossimo fotogramma. */
    fun tail(predicted: Pt): List<Pt>? {
        val m = mid ?: return null; val l = last ?: return null; val r = lastRaw ?: return null
        val k = 1f - smooth * .92f
        return listOf(m, l, Pt(l.x + (predicted.x - r.x) * k, l.y + (predicted.y - r.y) * k, l.p, l.tilt, l.az, l.t + 8))
    }

    private fun curve(a: Pt, c: Pt, e: Pt) {
        val approx = hypot(c.x - a.x, c.y - a.y) + hypot(e.x - c.x, e.y - c.y)
        if (approx <= 0f) return
        val n = max(1, min(400, (approx / 2f).toInt()))
        var px = a.x; var py = a.y
        for (i in 1..n) {
            val t = i / n.toFloat(); val u = 1 - t
            val x = u * u * a.x + 2 * u * t * c.x + t * t * e.x
            val y = u * u * a.y + 2 * u * t * c.y + t * t * e.y
            val seg = hypot(x - px, y - py)
            if (seg <= 0f) continue
            val d = atan2(y - py, x - px)
            if (!hasDir) { dir = d; hasDir = true } else dir += wrap(d - dir) * min(1f, seg / max(2f, s.diameter * .12f))
            var pos = toNext
            while (pos <= seg) {
                val f = pos / seg; val w = (i - 1 + f) / n
                dabAt = length + pos
                val step = dab(Pt(px + (x - px) * f, py + (y - py) * f, a.p + (e.p - a.p) * w, a.tilt + (e.tilt - a.tilt) * w, a.az + wrap(e.az - a.az) * w))
                pos += step
            }
            toNext = pos - seg
            length += seg
            px = x; py = y
        }
    }

    private var dabAt = 0f

    /** Emette i timbri in un punto e restituisce la distanza dal prossimo. */
    private fun dab(q: Pt): Float {
        var tp = 1f
        val inLen = b[P.TAPER_IN] * s.diameter * 14f; val outLen = b[P.TAPER_OUT] * s.diameter * 14f
        if (inLen > 0f) tp = min(tp, dabAt / (if (totalLength > 0) min(inLen, totalLength * .5f) else inLen))
        if (outLen > 0f && totalLength > 0f) tp = min(tp, (totalLength - dabAt) / min(outLen, totalLength * .5f))
        if (tp < 1f) { tp = tp.coerceIn(0f, 1f); val tip = b[P.TAPER_TIP]; tp = if (tip == .5f) 1f - (1f - tp) * (1f - tp) else 1f - (1f - tp).pow(2f.pow(2f * tip)) }
        val p = (q.p.coerceIn(0f, 1f) * mix(1f, tp, b[P.TAPER_PRESS])).pow(b[P.PRESS_CURVE])
        var size = s.diameter * mix(1f, p, b[P.PRESS_SIZE])
        var alpha = b[P.FLOW] * mix(1f, p, b[P.PRESS_OPACITY])
        val sp = min(1f, speed)
        size *= speedFactor(b[P.SPEED_SIZE], sp); alpha *= speedFactor(b[P.SPEED_FLOW], sp)
        val k = if (s.pen) ((q.tilt - .5f) / .7f).coerceIn(0f, 1f) else 0f
        if (k > 0f) {
            size *= 1f + b[P.TILT_SIZE] * k; alpha *= 1f - b[P.TILT_OPACITY] * k
        }
        if (tp < 1f) { size *= mix(b[P.TAPER_SIZE], 1f, tp); alpha *= mix(1f - b[P.TAPER_OPACITY], 1f, tp) }
        if (b[P.FADE] > 0f) alpha *= (1f - dabAt / (s.diameter * (8f + 80f * (1f - b[P.FADE])))).coerceIn(0f, 1f)
        size = max(size, .6f)
        val hurry = b[P.SPEED_SPACING].let { if (it >= 0f) 1f + 3f * it * sp else 1f + .8f * it * sp }
        val gap = (if (s.wetMinSpacing) max(.07f, b[P.SPACING]) else b[P.SPACING]) * hurry
        val flow = mix(1f, p, b[P.PRESS_FLOW]) * (1f - b[P.TILT_FLOW] * k) * attack; if (flow < 1f) alpha *= thin(flow, gap)
        val bleed = (1f - b[P.PRESS_BLEED] * p) * (1f - b[P.TILT_BLEED] * k)
        val flat = b[P.ROUNDNESS] * (1f - part(b[P.PRESS_ROUND], p)) * (1f - b[P.TILT_ROUND] * k)
        val turn = b[P.GRAIN_ANGLE] * DEG + if (b.on(P.GRAIN_MOVING)) b[P.GRAIN_TURN] * dir else 0f
        val most = b[P.COUNT].toInt().coerceAtLeast(1)
        val count = if (b[P.COUNT_J] > 0f && most > 1) (most - (rnd.nextFloat() * (most * b[P.COUNT_J] + 1f)).toInt()).coerceIn(1, most) else most
        repeat(count) {
            var r = size * .5f; var al = alpha
            if (b[P.SIZE_J] > 0) r *= 1f - rnd.nextFloat() * b[P.SIZE_J]
            if (b[P.FLOW_J] > 0) al *= 1f - rnd.nextFloat() * b[P.FLOW_J]
            val round = (if (b[P.ROUND_J] > 0) flat * (1f - rnd.nextFloat() * b[P.ROUND_J]) else flat).coerceAtLeast(.05f)
            var rot = b[P.ANGLE] * DEG
            if (b.on(P.FOLLOW)) rot += dir
            if (b.on(P.AZIMUTH) && s.pen) rot += q.az
            if (b[P.SCATTER] > 0) rot += (rnd.nextFloat() - .5f) * 2f * PI.toFloat() * b[P.SCATTER]
            val lat = if (b[P.JITTER] > 0) (rnd.nextFloat() - .5f) * size * b[P.JITTER] else 0f
            val lin = if (b[P.JITTER_LINEAR] > 0) (rnd.nextFloat() - .5f) * size * b[P.JITTER_LINEAR] else 0f
            val x = q.x - sin(dir) * lat + cos(dir) * lin; val y = q.y + cos(dir) * lat + sin(dir) * lin
            val flip = if (b.on(P.FLIP) && rnd.nextBoolean()) -1f else 1f
            val gx = rnd.nextFloat(); val gy = rnd.nextFloat()
            val c = if (lively) tint(p, k) else tone
            val cr = (c shr 16 and 255) / 255f; val cg = (c shr 8 and 255) / 255f; val cb = (c and 255) / 255f
            val deep = mix(b[P.GRAIN_MIN], 1f, bleed * if (b[P.GRAIN_J] > 0f) 1f - rnd.nextFloat() * b[P.GRAIN_J] else 1f)
            val blur = if (b[P.BLUR_J] > 0f) b[P.BLUR] * (1f - rnd.nextFloat() * b[P.BLUR_J]) else b[P.BLUR]
            val load = if (b[P.WET_J] > 0f) 1f - rnd.nextFloat() * b[P.WET_J] else 1f
            out.add(x, y, r, rot, round, al, gx, gy, cr, cg, cb, flip, turn, deep, blur, load)
            for (sy in s.syms) out.add(sy.x(x, y), sy.y(x, y), r, sy.rot(rot), round, al, gx, gy, cr, cg, cb, sy.flip(flip), turn, deep, blur, load)
        }
        val loose = if (b[P.SPACING_J] > 0f) 1f + (rnd.nextFloat() * 2f - 1f) * .9f * b[P.SPACING_J] else 1f
        return max(if (s.wetMinSpacing) 1f else .4f, size * gap * loose)
    }

    private fun speedFactor(k: Float, sp: Float) = if (k >= 0) 1f - k + k * (.3f + .7f * sp) else 1f + k * sp

    companion object {
        const val DEG = (PI / 180).toFloat()
        fun mix(a: Float, b: Float, t: Float) = a + (b - a) * t
        /** L'alfa di un timbro perché quelli sovrapposti, distanti [gap] diametri, coprano in tutto [f]. */
        fun thin(f: Float, gap: Float) = 1f - (1f - f.coerceIn(0f, 1f)).pow(gap.coerceIn(.01f, 1f))
        /** Quanto pesa un effetto [a] con la pressione [t]. Sotto lo zero il verso si inverte: tutto a mano leggera, niente premendo. */
        fun part(a: Float, t: Float) = if (a >= 0f) a * t else -a * (1f - t)
        fun wrap(a: Float): Float { var x = a; while (x > PI) x -= (2 * PI).toFloat(); while (x < -PI) x += (2 * PI).toFloat(); return x }
        /** Da [a] a [b], come mescolando due luci dello stesso peso. */
        fun blend(a: Int, b: Int, t: Float): Int { val w = t.coerceIn(0f, 1f); return intArrayOf(16, 8, 0).fold(255 shl 24) { o, n -> val x = a shr n and 255; val y = b shr n and 255; o or ((x + (y - x) * w + .5f).toInt() shl n) } }
        fun lerp(a: Pt, b: Pt, t: Float) = Pt(mix(a.x, b.x, t), mix(a.y, b.y, t), mix(a.p, b.p, t), mix(a.tilt, b.tilt, t), a.az + wrap(b.az - a.az) * t, b.t)
    }
}

/** Tonalità, saturazione e valore 0..1. */
fun rgbToHsv(c: Int, o: FloatArray = FloatArray(3)): FloatArray {
    val r = (c shr 16 and 255) / 255f; val g = (c shr 8 and 255) / 255f; val b = (c and 255) / 255f
    val mx = max(r, max(g, b)); val mn = min(r, min(g, b)); val d = mx - mn
    o[0] = if (d == 0f) 0f else when (mx) { r -> ((g - b) / d + 6f) % 6f; g -> (b - r) / d + 2f; else -> (r - g) / d + 4f } / 6f
    o[1] = if (mx == 0f) 0f else d / mx
    o[2] = mx
    return o
}

fun hsvToRgb(h: Float, s: Float, v: Float): Int {
    val x = (h - kotlin.math.floor(h)) * 6f; val c = v * s
    val y = c * (1 - abs(x % 2 - 1)); val m = v - c
    val (r, g, b) = when (x.toInt()) { 0 -> Triple(c, y, 0f); 1 -> Triple(y, c, 0f); 2 -> Triple(0f, c, y); 3 -> Triple(0f, y, c); 4 -> Triple(y, 0f, c); else -> Triple(c, 0f, y) }
    fun q(f: Float) = ((f + m) * 255f + .5f).toInt().coerceIn(0, 255)
    return (255 shl 24) or (q(r) shl 16) or (q(g) shl 8) or q(b)
}
