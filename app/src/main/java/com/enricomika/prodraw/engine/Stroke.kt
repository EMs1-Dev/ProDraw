package com.enricomika.prodraw.engine

import com.enricomika.prodraw.brush.Brush
import com.enricomika.prodraw.brush.Drive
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
class Pt(val x: Float, val y: Float, val p: Float, val tilt: Float = 0f, val az: Float = 0f, val t: Long = 0,
    /** Dentro un tratto: la pressione degli effetti che la seguono a un passo loro. */
    val own: FloatArray? = null)

/** Un tratto sul foglio di prova dell'editor dei pennelli; [done]: il dito si è alzato; [ink] e [second]: i suoi colori, se sono stati scelti. */
class Scrawl(val points: List<Pt>, val pen: Boolean, val done: Boolean = true, val ink: Int? = null, val second: Int? = null)

/** Elenco piatto di timbri: x, y, raggio, rotazione | rotondità, alfa, grana x, y | r, g, b, verso | rotazione e profondità della grana, sfocatura, carica | gradazione, quanto è cresciuta la grana. */
class Dabs {
    var data = FloatArray(STRIDE * 256)
    /** Per ogni timbro, a che distanza dall'inizio del tratto sta e con quale pressione. */
    var from = FloatArray(512)
    var n = 0
    fun add(x: Float, y: Float, r: Float, rot: Float, round: Float, alpha: Float, gx: Float, gy: Float, cr: Float, cg: Float, cb: Float, flip: Float, turn: Float = 0f, deep: Float = 1f, blur: Float = 0f, load: Float = 1f, soft: Float = 0f, grow: Float = 1f, at: Float = 0f, press: Float = 1f) {
        room(1); from[n * 2] = at; from[n * 2 + 1] = press
        val i = n++ * STRIDE
        data[i] = x; data[i + 1] = y; data[i + 2] = r; data[i + 3] = rot; data[i + 4] = round; data[i + 5] = alpha
        data[i + 6] = gx; data[i + 7] = gy; data[i + 8] = cr; data[i + 9] = cg; data[i + 10] = cb; data[i + 11] = flip; data[i + 12] = turn; data[i + 13] = deep; data[i + 14] = blur; data[i + 15] = load; data[i + 16] = soft; data[i + 17] = grow; data[i + 18] = 0f; data[i + 19] = 0f
    }
    private fun room(k: Int) { while ((n + k) * STRIDE > data.size) { data = data.copyOf(data.size * 2); from = from.copyOf(from.size * 2) } }
    /** Aggiunge i timbri di [o] da [a] a [b], con le distanze spostate di [ahead]. */
    fun take(o: Dabs, a: Int = 0, b: Int = o.n, ahead: Float = 0f) { val k = b - a; if (k <= 0) return; room(k); System.arraycopy(o.data, a * STRIDE, data, n * STRIDE, k * STRIDE); for (i in 0 until k) { from[(n + i) * 2] = o.from[(a + i) * 2] + ahead; from[(n + i) * 2 + 1] = o.from[(a + i) * 2 + 1] }; n += k }
    /** Toglie i primi [k]. */
    fun drop(k: Int) { if (k <= 0) return; System.arraycopy(data, k * STRIDE, data, 0, (n - k) * STRIDE); System.arraycopy(from, k * 2, from, 0, (n - k) * 2); n -= k }
    fun clear() { n = 0 }
    companion object { const val STRIDE = 20 }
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

/** L'impronta della punta: mezza larghezza, rotondità, rotazione in radianti, copertura di una passata e se la direzione cambia a caso o con il tratto. */
class Nib(val r: Float, val round: Float, val rot: Float, val cover: Float, val soft: Float, val loose: Boolean)

/** L'impronta che lascerebbe il pennello largo [d] toccando in [q], senza ciò che va a caso o dipende dal cammino. La calcola chi fa i tratti veri, così coincide. */
fun nib(b: Brush, d: Float, q: Pt, spin: Float = 0f): Nib {
    val calm = b.copy(values = b.values - NOISE, dual = null); val o = StrokeBuilder(StrokeSpec(calm, d, -1, 1, true, spin = spin)).run { add(q); finish(); out.data }
    val a = o[5].coerceIn(0f, 1f); val one = b.on(P.GLAZE) || b.on(P.WET)
    return Nib(o[2], o[4], o[3], if (one) a else 1f - (1f - a).pow(1f / b[P.SPACING].coerceIn(.01f, 1f)), o[16], b[P.SCATTER] > .2f || b[P.FOLLOW] != 0f || b.on(P.SPIN_S)) }
private val NOISE = setOf(P.TAPER_IN, P.TAPER_OUT, P.JITTER, P.JITTER_LINEAR, P.COUNT, P.COUNT_J, P.SCATTER, P.SIZE_J, P.FLOW_J, P.ROUND_J, P.ROUND_W, P.FLIP, P.FLIP_Y, P.FOLLOW, P.SPIN_S, P.FADE, P.STABILIZE, P.MOTION, P.STREAMLINE, P.SPEED_SIZE, P.SPEED_FLOW)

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
    /** Di quanto è girata la vista, in radianti. */
    val spin: Float = 0f,
    val hand: Hand = Hand.FREE,
)

/** Aiuti per la mano, uguali per tutti i pennelli: filtro del movimento, quanto ne torna del gesto, e se il tratto parte sotto la punta. */
data class Hand(val motion: Float = 0f, val back: Float = 0f, val tip: Boolean = true) { companion object { val FREE = Hand(); /** Da quanti punti si ricava la partenza, se non è sotto la punta. */ const val EARLY = 8 } }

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
    private val motion = 1f - (1f - b[P.MOTION]) * (1f - s.hand.motion); private val expr = max(if (b[P.MOTION] > 0f) b[P.MOTION_EXPR] else 0f, if (s.hand.motion > 0f) s.hand.back else 0f); private val reach = 12f + 190f * motion * motion; private val grid = max(1f, reach / 48f)
    private val trail = ArrayDeque<V>()

    /** Quanto colore resta, per i soli pennelli bagnati. */
    private val soaks = s.wetMinSpacing && b.on(P.WET) && (b[P.ATTACK] < 1f || P.ATTACK in b.drives)
    /** Di quanto è girata la punta in tutto il tratto. */
    val whirl = if (b.on(P.SPIN_S)) Random(s.seed * 31 + 13).nextFloat() * 2f * PI.toFloat() else 0f

    private var last: Pt? = null       // ultimo punto filtrato
    private var mid: Pt? = null        // fine dell'ultimo segmento disegnato
    private var lastRaw: Pt? = null
    private var toNext = 0f            // distanza al prossimo timbro
    private var speed = 0f
    private var dir = 0f
    private var hasDir = false
    /** La direzione del tratto, giri interi compresi: chi la segue solo in parte ne ha bisogno per continuare un altro tratto. */
    val heading get() = dir
    fun steer(d: Float) { dir = d; hasDir = true }
    private var pressure = -1f
    /** Il colore di questo tratto, prima di ciò che cambia timbro per timbro. */
    val tone: Int
    private val lively = b.lively
    private val hsv = FloatArray(3)

    init {
        val h = rnd.nextFloat() - .5f; val v = rnd.nextFloat() - .5f
        var c = s.color; if (b[P.SEC_S] > 0f) c = blend(c, s.second, rnd.nextFloat() * b[P.SEC_S])
        tone = (if (b[P.HUE_S] > 0f || b[P.VAL_S] > 0f || b[P.SAT_S] > 0f) shift(c, h * b[P.HUE_S], if (b[P.SAT_S] > 0f) (rnd.nextFloat() - .5f) * b[P.SAT_S] else 0f, v * b[P.VAL_S]) else c).let { fade(it, if (b[P.LIGHT_S] > 0f) rnd.nextFloat() * b[P.LIGHT_S] else 0f, if (b[P.DARK_S] > 0f) rnd.nextFloat() * b[P.DARK_S] else 0f) }
    }

    /** Porta il colore verso il bianco e poi verso il nero. */
    private fun fade(c: Int, light: Float, dark: Float): Int { val a = if (light > 0f) blend(c, -1, light) else c; return if (dark > 0f) blend(a, 0xFF000000.toInt(), dark) else a }
    private fun shift(c: Int, h: Float, s: Float, v: Float): Int { rgbToHsv(c, hsv); return hsvToRgb((hsv[0] + h + 2f) % 1f, (hsv[1] + s).coerceIn(0f, 1f), (hsv[2] + v).coerceIn(0f, 1f)) }

    // Ogni effetto della pressione segue la sua curva, se ne ha una, altrimenti quella comune.
    private val lines = arrayOfNulls<FloatArray>(P.entries.size).also { a -> for ((p, c) in b.bends) a[p.ordinal] = c }
    /** Gli effetti con una gradualità propria, il posto di ognuno in [Pt.own] e la pressione a cui sono arrivati. */
    private val slow = com.enricomika.prodraw.brush.bendable.filter { it in b.eases && b[it] != 0f && b.eases[it] != b[P.PRESS_EASE] }
    private val slots = IntArray(P.entries.size) { -1 }.also { a -> slow.forEachIndexed { i, p -> a[p.ordinal] = i } }
    private val pace = FloatArray(slow.size) { b.ease(slow[it]) }; private var springs: FloatArray? = null
    /** La pressione del timbro che si sta facendo, e la stessa passata dalla curva comune; [apart] e [thinned]: quelle degli effetti a parte, e quanto le riduce l'estremità. */
    private var force = 0f; private var soft = 0f; private var apart: FloatArray? = null; private var thinned = 1f
    private fun push(p: Float) { apart = null; if (p != force) { force = p; soft = p.pow(b[P.PRESS_CURVE]) } }
    /** Quanto vale la pressione per l'effetto [p]. */
    private fun by(p: P): Float { val c = lines[p.ordinal]; val i = slots[p.ordinal]; val o = apart
        if (i < 0 || o == null) return if (c == null) soft else look(c, force)
        val f = o[i].coerceIn(0f, 1f) * thinned; return if (c == null) f.pow(b[P.PRESS_CURVE]) else look(c, f) }

    private val drives = arrayOfNulls<Drive>(P.entries.size).also { a -> for ((p, d) in b.drives) a[p.ordinal] = d }
    /** Da 0 a 1, quanto conta adesso [p] secondo ciò da cui dipende. */
    private fun share(p: P) = when (drives[p.ordinal]) { null, Drive.ALWAYS -> 1f; Drive.PRESS -> soft; Drive.LIGHT -> 1f - soft; Drive.TILT -> flat(p) }
    /** Il valore di [p] in questo timbro. */
    private fun now(p: P) = b[p] * share(p)

    /** Il colore di un timbro, con inclinazione [k] in 0..1. */
    private fun tint(): Int {
        val w = 1f - (1f - part(b[P.PRESS_SEC], by(P.PRESS_SEC))) * (1f - b[P.TILT_SEC] * flat(P.TILT_SEC)) * (1f - if (b[P.SEC_J] > 0f) rnd.nextFloat() * now(P.SEC_J) else 0f)
        val c = if (w > 0f) blend(tone, s.second, w) else tone
        val h = (rnd.nextFloat() - .5f) * now(P.HUE_J) + (b[P.PRESS_HUE] * by(P.PRESS_HUE) + b[P.TILT_HUE] * flat(P.TILT_HUE)) * .5f
        val sa = (rnd.nextFloat() - .5f) * 2f * now(P.SAT_J) + b[P.PRESS_SAT] * by(P.PRESS_SAT) + b[P.TILT_SAT] * flat(P.TILT_SAT)
        val v = (rnd.nextFloat() - .5f) * 2f * now(P.VAL_J) + b[P.PRESS_VAL] * by(P.PRESS_VAL) + b[P.TILT_VAL] * flat(P.TILT_VAL)
        val m = if (h == 0f && sa == 0f && v == 0f) c else shift(c, h, sa, v)
        return fade(m, if (b[P.LIGHT_J] > 0f) rnd.nextFloat() * now(P.LIGHT_J) else 0f, if (b[P.DARK_J] > 0f) rnd.nextFloat() * now(P.DARK_J) else 0f)
    }

    /** I primi punti, finché non se ne conosce la media da cui partire. */
    private var early: ArrayList<Pt>? = if (s.hand.tip) null else ArrayList()
    private fun depart() { val l = early ?: return; early = null; if (l.isEmpty()) return; var x = 0f; var y = 0f; for (p in l) { x += p.x; y += p.y }; val e = l.last(); add(Pt(x / l.size, y / l.size, e.p, e.tilt, e.az, e.t)) }

    private val hurry = FloatArray(slow.size) { 1f }
    fun add(raw: Pt) {
        early?.let { it += raw; if (it.size >= Hand.EARLY) depart(); return }
        val lr = lastRaw; var ease = 1f
        if (lr != null) {
            val dt = (raw.t - lr.t).coerceIn(1, 100).toFloat()
            fun rush(k: Float) = if (k > 0f) dt / (dt + 500f * k * k) else 1f
            ease = rush(b[P.PRESS_EASE]); for (i in pace.indices) hurry[i] = rush(pace[i])
            val v = hypot(raw.x - lr.x, raw.y - lr.y) / dt
            speed += (v / 6f - speed) * .25f
        }
        lastRaw = raw
        // Senza penna la pressione non esiste: la si ricava dalla velocità, come farebbe la mano.
        val target = if (s.pen) raw.p else (.8f - .45f * min(1f, speed))
        pressure = if (pressure < 0) (if (s.pen) target else .55f) else pressure + (target - pressure) * (if (s.pen) .6f else .2f) * ease
        if (slow.isNotEmpty()) { val was = springs; springs = FloatArray(slow.size) { i -> val to = raw.own?.getOrNull(i) ?: target; if (was == null) (if (s.pen) to else .55f) else was[i] + (to - was[i]) * (if (s.pen) .6f else .2f) * hurry[i] } }
        var q = Pt(raw.x, raw.y, pressure, raw.tilt, raw.az, raw.t, springs)
        if (windowSize > 1) {
            window.addLast(q); if (window.size > windowSize) window.removeFirst()
            var x = 0f; var y = 0f; for (w in window) { x += w.x; y += w.y }
            q = Pt(x / window.size, y / window.size, q.p, q.tilt, q.az, q.t, q.own)
        }
        if (motion > 0f) q = settle(q)
        val l = last
        if (l == null) { last = q; mid = q; toNext = 0f; return }
        val k = 1f - smooth * .92f
        step(Pt(l.x + (q.x - l.x) * k, l.y + (q.y - l.y) * k, q.p, q.tilt, q.az, q.t, q.own))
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
        val at = c * .3f; val fx = mx + sx / ss * at; val fy = my + sy / ss * at; val back = expr * (1f - .6f * motion)
        return Pt(mix(fx, q.x, back), mix(fy, q.y, back), q.p, q.tilt, q.az, q.t, q.own)
    }

    private fun step(q: Pt) {
        val l = last!!; val m0 = mid!!
        if (hypot(q.x - l.x, q.y - l.y) < .05f) { last = Pt(l.x, l.y, q.p, q.tilt, q.az, q.t, q.own); return }
        val m1 = lerp(l, q, .5f)
        curve(m0, l, m1)
        mid = m1; last = q
    }

    /** Porta il tratto fino all'ultimo punto reale (la stabilizzazione resta sempre un po' indietro). */
    fun finish() {
        depart()
        val r = lastRaw ?: return
        if (length == 0f && last != null && hypot(r.x - last!!.x, r.y - last!!.y) < .5f && toNext == 0f) { dab(last!!); return }
        if (windowSize > 1) for (i in 0 until windowSize) add(Pt(r.x, r.y, r.p, r.tilt, r.az, r.t + 1))
        if (smooth > .02f || motion > 0f) {
            val l = last!!; val n = 4
            for (i in 1..n) step(lerp(l, Pt(r.x, r.y, pressure, r.tilt, r.az, r.t, springs), i / n.toFloat()))
        }
        val m = mid!!; val e = last!!
        if (hypot(e.x - m.x, e.y - m.y) > .05f) curve(m, lerp(m, e, .5f), e)
    }

    /** Coda provvisoria: dal punto già disegnato fino a dove la penna dovrebbe trovarsi al prossimo fotogramma. */
    fun tail(predicted: Pt): List<Pt>? {
        val m = mid ?: return null; val l = last ?: return null; val r = lastRaw ?: return null
        val k = 1f - smooth * .92f
        return listOf(m, l, Pt(l.x + (predicted.x - r.x) * k, l.y + (predicted.y - r.y) * k, l.p, l.tilt, l.az, l.t + 8, l.own))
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
                val step = dab(Pt(px + (x - px) * f, py + (y - py) * f, a.p + (e.p - a.p) * w, a.tilt + (e.tilt - a.tilt) * w, a.az + wrap(e.az - a.az) * w, own = between(a.own, e.own, w)))
                pos += step
            }
            toNext = pos - seg
            length += seg
            px = x; py = y
        }
    }

    private var dabAt = 0f
    /** Da che inclinazione, in radianti, la penna comincia a contare come di piatto, per ogni effetto. */
    private val leans = FloatArray(P.entries.size).also { a -> for (p in com.enricomika.prodraw.brush.leaning + com.enricomika.prodraw.brush.drivable) a[p.ordinal] = b.lean(p) * DEG }
    /** L'inclinazione della penna in questo timbro. */
    private var tilt = 0f
    /** Quanto pesa l'inclinazione sull'effetto [p]: da 0, penna dritta, a 1. */
    private fun flat(p: P): Float { val from = leans[p.ordinal]; return if (s.pen) ((tilt - from) / (FLAT - from)).coerceIn(0f, 1f) else 0f }

    // La grana che scorre sotto la punta: quanta ne è già passata, in pixel, girata come la punta.
    private val slides = b.on(P.GRAIN_MOVING) && b[P.GRAIN_START] > .5f
    private var slid: V? = null; private var grainX = 0f; private var grainY = 0f
    init { if (slides && b[P.GRAIN_START] < 1.5f) { val r = Random(s.seed * 31 + 7); grainX = r.nextFloat() * 512f; grainY = r.nextFloat() * 512f } }

    /** Quanta parte del tratto è lunga l'estremità finale, al massimo. */
    val outReach = b[P.TAPER_OUT] * s.diameter * 14f

    /** Da 0 in punta a 1 dove il tratto è pieno. Finché la lunghezza [total] non si sa conta solo l'inizio. */
    private fun taper(at: Float, total: Float): Float {
        var tp = 1f; val inLen = b[P.TAPER_IN] * s.diameter * 14f
        if (inLen > 0f) tp = min(tp, at / (if (total > 0) min(inLen, total * .5f) else inLen))
        if (outReach > 0f && total > 0f) tp = min(tp, (total - at) / min(outReach, total * .5f))
        if (tp < 1f) { tp = tp.coerceIn(0f, 1f); val tip = b[P.TAPER_TIP]; tp = if (tip == .5f) 1f - (1f - tp) * (1f - tp) else 1f - (1f - tp).pow(2f.pow(2f * tip)) }
        return tp
    }

    /**
     * L'estremità di un tratto non ancora finito: stringe i timbri di [d] come se il tratto finisse a [total], e infittisce quelli
     * che così resterebbero staccati. È una stima per lo schermo: alla fine il tratto si rifà con la lunghezza vera.
     */
    fun tapered(d: Dabs, total: Float): Dabs {
        val copies = s.syms.size + 1; val fill = b[P.COUNT] < 2f && b[P.JITTER] == 0f; val o = Dabs(); val gap = max(.02f, b[P.SPACING])
        fun size(p: Float, t: Float): Float { push(p); return mix(1f, by(P.PRESS_SIZE), b[P.PRESS_SIZE]) * mix(b[P.TAPER_SIZE], 1f, t) }
        fun cover(p: Float, t: Float): Float { push(p); return mix(1f, by(P.PRESS_OPACITY), b[P.PRESS_OPACITY]) * thin(mix(1f, by(P.PRESS_FLOW), b[P.PRESS_FLOW]), gap) * mix(1f - b[P.TAPER_OPACITY], 1f, t) }
        fun press(p: Float, t: Float) = p.coerceIn(0f, 1f) * mix(1f, t, b[P.TAPER_PRESS])
        for (i in 0 until d.n) { val was = taper(d.from[i * 2], -1f); val p = d.from[i * 2 + 1]
            fun put(f: Float) { val j = o.n; o.take(d, i, i + 1); val k = j * Dabs.STRIDE
                if (f > 0f) { val m = (i + copies) * Dabs.STRIDE; for (c in 0..2) o.data[k + c] = mix(o.data[k + c], d.data[m + c], f); o.from[j * 2] = mix(o.from[j * 2], d.from[(i + copies) * 2], f) }
                val t = taper(o.from[j * 2], total); val a = press(p, was); val z = press(p, t); o.data[k + 2] = max(.3f, o.data[k + 2] * size(z, t) / max(1e-4f, size(a, was))); o.data[k + 5] *= (cover(z, t) / max(1e-4f, cover(a, was))).coerceAtMost(1f) }
            val first = o.n; put(0f); if (!fill || i + copies >= d.n) continue
            val k = i * Dabs.STRIDE; val m = k + copies * Dabs.STRIDE; val far = hypot(d.data[m] - d.data[k], d.data[m + 1] - d.data[k + 1]); val n = (far / max(.4f, o.data[first * Dabs.STRIDE + 2] * 2f * gap)).toInt().coerceAtMost(24)
            for (h in 1 until n) put(h / n.toFloat()) }
        return o
    }

    /** Emette i timbri in un punto e restituisce la distanza dal prossimo. */
    private fun dab(q: Pt): Float {
        val tp = taper(dabAt, totalLength)
        thinned = mix(1f, tp, b[P.TAPER_PRESS]); push(q.p.coerceIn(0f, 1f) * thinned); apart = q.own
        var size = s.diameter * mix(1f, by(P.PRESS_SIZE), b[P.PRESS_SIZE])
        var alpha = b[P.FLOW] * mix(1f, by(P.PRESS_OPACITY), b[P.PRESS_OPACITY])
        val sp = min(1f, speed)
        size *= speedFactor(b[P.SPEED_SIZE], sp); alpha *= speedFactor(b[P.SPEED_FLOW], sp)
        tilt = q.tilt; val wide = b[P.TILT_SIZE] * flat(P.TILT_SIZE); size *= 1f + wide; alpha *= 1f - b[P.TILT_OPACITY] * flat(P.TILT_OPACITY)
        if (tp < 1f) { size *= mix(b[P.TAPER_SIZE], 1f, tp); alpha *= mix(1f - b[P.TAPER_OPACITY], 1f, tp) }
        if (b[P.FADE] > 0f) alpha *= (1f - dabAt / (s.diameter * (8f + 80f * (1f - b[P.FADE])))).coerceIn(0f, 1f)
        size = max(size, .6f)
        val hurry = b[P.SPEED_SPACING].let { if (it >= 0f) 1f + 3f * it * sp else 1f + .8f * it * sp }
        val gap = (if (s.wetMinSpacing) max(.07f, b[P.SPACING]) else b[P.SPACING]) * hurry
        val flow = mix(1f, by(P.PRESS_FLOW), b[P.PRESS_FLOW]) * (1f - b[P.TILT_FLOW] * flat(P.TILT_FLOW)) * (if (soaks) .02f + .98f * now(P.ATTACK) else 1f); if (flow < 1f) alpha *= thin(flow, gap)
        val bleed = (1f - b[P.PRESS_BLEED] * by(P.PRESS_BLEED)) * (1f - b[P.TILT_BLEED] * flat(P.TILT_BLEED))
        val thick = b[P.ROUNDNESS] * (1f - part(b[P.PRESS_ROUND], by(P.PRESS_ROUND))) * (1f - b[P.TILT_ROUND] * flat(P.TILT_ROUND))
        var rot0 = b[P.ANGLE] * DEG + whirl
        if (b[P.FOLLOW] != 0f) rot0 += b[P.FOLLOW] * dir
        if (b.on(P.AZIMUTH) && s.pen) rot0 += q.az
        if (b.on(P.ORIENT) && b[P.FOLLOW] == 0f && !b.on(P.AZIMUTH)) rot0 -= s.spin
        val turn = b[P.GRAIN_ANGLE] * DEG + if (b.on(P.GRAIN_MOVING)) b[P.GRAIN_TURN] * dir else 0f
        if (slides) { val o = slid; val rest = 1f - b[P.GRAIN_FOLLOW]; val dx = (q.x - (o?.x ?: 0f)) * rest; val dy = (q.y - (o?.y ?: 0f)) * rest; val c = cos(rot0 + turn); val n = sin(rot0 + turn); grainX += dx * c + dy * n; grainY += dy * c - dx * n; slid = V(q.x, q.y) }
        val most = b[P.COUNT].toInt().coerceAtLeast(1).let { if (drives[P.COUNT.ordinal] == null) it else 1 + ((it - 1) * share(P.COUNT) + .5f).toInt() }
        val count = if (b[P.COUNT_J] > 0f && most > 1) (most - (rnd.nextFloat() * (most * now(P.COUNT_J) + 1f)).toInt()).coerceIn(1, most) else most
        val soft = b[P.TILT_GRADE] * flat(P.TILT_GRADE); val grow = 1f + wide * b[P.TILT_GRAIN]
        repeat(count) {
            var r = size * .5f; var al = alpha
            if (b[P.SIZE_J] > 0) r *= 1f - rnd.nextFloat() * now(P.SIZE_J)
            if (b[P.FLOW_J] > 0) al *= 1f - rnd.nextFloat() * now(P.FLOW_J)
            var round = (if (b[P.ROUND_J] > 0) thick * (1f - rnd.nextFloat() * now(P.ROUND_J)) else thick).coerceAtLeast(.05f)
            if (b[P.ROUND_W] > 0) { val w = (1f - rnd.nextFloat() * now(P.ROUND_W)).coerceAtLeast(.05f); r *= w; round /= w }
            var rot = rot0
            if (b[P.SCATTER] > 0) rot += (rnd.nextFloat() - .5f) * 2f * PI.toFloat() * now(P.SCATTER)
            val lat = if (b[P.JITTER] > 0) (rnd.nextFloat() - .5f) * size * now(P.JITTER) else 0f
            val lin = if (b[P.JITTER_LINEAR] > 0) (rnd.nextFloat() - .5f) * size * now(P.JITTER_LINEAR) else 0f
            val x = q.x - sin(dir) * lat + cos(dir) * lin; val y = q.y + cos(dir) * lat + sin(dir) * lin
            var flip = if (b.on(P.FLIP) && rnd.nextBoolean()) -1f else 1f
            // Specchiare dall'alto in basso è specchiare di lato e poi fare mezzo giro.
            if (b.on(P.FLIP_Y) && rnd.nextBoolean()) { flip = -flip; rot += PI.toFloat() }
            var gx = rnd.nextFloat(); var gy = rnd.nextFloat()
            if (slides) { val rest = 1f - b[P.GRAIN_FOLLOW]; val dx = (x - q.x) * rest; val dy = (y - q.y) * rest; val c = cos(rot + turn); val n = sin(rot + turn); gx = (grainX + dx * c + dy * n) / 512f; gy = (grainY + dy * c - dx * n) / 512f }
            val c = if (lively) tint() else tone
            val cr = (c shr 16 and 255) / 255f; val cg = (c shr 8 and 255) / 255f; val cb = (c and 255) / 255f
            val deep = mix(b[P.GRAIN_MIN], 1f, bleed * share(P.GRAIN_DEPTH) * if (b[P.GRAIN_J] > 0f) 1f - rnd.nextFloat() * now(P.GRAIN_J) else 1f)
            val blur = if (b[P.BLUR_J] > 0f) b[P.BLUR] * (1f - rnd.nextFloat() * now(P.BLUR_J)) else b[P.BLUR]
            val load = if (b[P.WET_J] > 0f) 1f - rnd.nextFloat() * now(P.WET_J) else 1f
            out.add(x, y, r, rot, round, al, gx, gy, cr, cg, cb, flip, turn, deep, blur, load, soft, grow, dabAt, q.p)
            for (sy in s.syms) out.add(sy.x(x, y), sy.y(x, y), r, sy.rot(rot), round, al, gx, gy, cr, cg, cb, sy.flip(flip), turn, deep, blur, load, soft, grow, dabAt, q.p)
        }
        val loose = if (b[P.SPACING_J] > 0f) 1f + (rnd.nextFloat() * 2f - 1f) * .9f * now(P.SPACING_J) else 1f
        return max(if (s.wetMinSpacing) 1f else .4f, size * gap * loose)
    }

    private fun speedFactor(k: Float, sp: Float) = if (k >= 0) 1f - k + k * (.3f + .7f * sp) else 1f + k * sp

    companion object {
        /** L'inclinazione a cui la penna è del tutto di piatto. */
        const val FLAT = 1.2f
        const val DEG = (PI / 180).toFloat()
        fun mix(a: Float, b: Float, t: Float) = a + (b - a) * t
        /** L'alfa di un timbro perché quelli sovrapposti, distanti [gap] diametri, coprano in tutto [f]. */
        fun thin(f: Float, gap: Float) = 1f - (1f - f.coerceIn(0f, 1f)).pow(gap.coerceIn(.01f, 1f))
        /** Il valore in [x] di una curva di 256 punti. */
        fun look(c: FloatArray, x: Float): Float { val f = x.coerceIn(0f, 1f) * 255f; val i = f.toInt().coerceAtMost(254); return mix(c[i], c[i + 1], f - i) }
        /** Quanto pesa un effetto [a] con la pressione [t]. Sotto lo zero il verso si inverte: tutto a mano leggera, niente premendo. */
        fun part(a: Float, t: Float) = if (a >= 0f) a * t else -a * (1f - t)
        fun wrap(a: Float): Float { var x = a; while (x > PI) x -= (2 * PI).toFloat(); while (x < -PI) x += (2 * PI).toFloat(); return x }
        /** Da [a] a [b], come mescolando due luci dello stesso peso. */
        fun blend(a: Int, b: Int, t: Float): Int { val w = t.coerceIn(0f, 1f); return intArrayOf(16, 8, 0).fold(255 shl 24) { o, n -> val x = a shr n and 255; val y = b shr n and 255; o or ((x + (y - x) * w + .5f).toInt() shl n) } }
        fun lerp(a: Pt, b: Pt, t: Float) = Pt(mix(a.x, b.x, t), mix(a.y, b.y, t), mix(a.p, b.p, t), mix(a.tilt, b.tilt, t), a.az + wrap(b.az - a.az) * t, b.t, between(a.own, b.own, t))
        private fun between(a: FloatArray?, b: FloatArray?, t: Float) = if (a == null || b == null) b ?: a else FloatArray(b.size) { mix(a[it], b[it], t) }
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
