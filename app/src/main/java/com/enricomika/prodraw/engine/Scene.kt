package com.enricomika.prodraw.engine

import com.enricomika.prodraw.tr
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/**
 * Ciò che sta intorno al modello. [low] e [high] illuminano da sotto e da sopra, [floor] e [sky] sono quello che si vede riflesso,
 * [band] è la striscia dell'orizzonte (può togliere luce), [glow] un bagliore in direzione [at] (giro e altezza), largo [wide].
 */
enum class Ambient(val raw: String, internal val low: FloatArray, internal val high: FloatArray, internal val floor: FloatArray, internal val sky: FloatArray, internal val band: FloatArray, internal val glow: FloatArray, internal val at: Pair<Float, Float>, internal val wide: Float) {
    STUDIO("Studio", rgb(.26f, .26f, .26f), rgb(.48f, .48f, .48f), rgb(.168f, .16f, .15f), rgb(.903f, .95f, 1.007f), rgb(-.22f, -.22f, -.22f), rgb(0f, 0f, 0f), 0f to 0f, 1f),
    SKY("Cielo aperto", rgb(.3f, .29f, .25f), rgb(.5f, .58f, .7f), rgb(.3f, .28f, .2f), rgb(.45f, .68f, 1f), rgb(.3f, .28f, .2f), rgb(1.2f, 1.1f, .85f), .9f to .8f, .12f),
    SUNSET("Tramonto", rgb(.24f, .15f, .2f), rgb(.42f, .36f, .5f), rgb(.16f, .08f, .11f), rgb(.32f, .3f, .55f), rgb(.62f, .26f, .02f), rgb(1.4f, .72f, .25f), -.7f to .06f, .3f),
    NIGHT("Notte", rgb(.05f, .06f, .1f), rgb(.12f, .15f, .27f), rgb(.02f, .03f, .06f), rgb(.08f, .12f, .28f), rgb(.05f, .06f, .1f), rgb(.7f, .8f, 1f), .8f to .9f, .06f),
    ROOM("Stanza", rgb(.24f, .19f, .14f), rgb(.46f, .39f, .3f), rgb(.22f, .14f, .08f), rgb(.55f, .42f, .28f), rgb(.05f, .03f, 0f), rgb(1.3f, 1.05f, .7f), -1.1f to .35f, .16f),
    WOOD("Bosco", rgb(.13f, .15f, .08f), rgb(.32f, .42f, .26f), rgb(.1f, .09f, .04f), rgb(.5f, .72f, .35f), rgb(-.08f, -.04f, -.08f), rgb(.7f, .8f, .4f), .4f to 1.1f, .4f),
    NEON("Neon", rgb(.3f, .06f, .3f), rgb(.07f, .26f, .4f), rgb(.5f, .03f, .4f), rgb(.03f, .3f, .55f), rgb(.1f, .02f, .15f), rgb(.1f, 1.1f, 1.2f), 1.3f to .3f, .1f),
    DARK("Buio", rgb(.015f, .015f, .02f), rgb(.03f, .03f, .035f), rgb(.01f, .01f, .012f), rgb(.05f, .05f, .06f), rgb(0f, 0f, 0f), rgb(0f, 0f, 0f), 0f to 0f, 1f);
    val label get() = tr(raw)
}
private fun rgb(r: Float, g: Float, b: Float) = floatArrayOf(r, g, b)

/** Una luce lontana. [yaw]: giro intorno al modello, 0 davanti e π dietro; [pitch]: altezza. */
data class Light(val yaw: Float, val pitch: Float, val color: Int = -1, val power: Float = 1f) {
    fun dir() = floatArrayOf(sin(yaw) * cos(pitch), sin(pitch), cos(yaw) * cos(pitch))
    /** Posizione su un disco: davanti sta al centro, di lato a metà raggio, dietro sul bordo. */
    fun onDisc(): V { val d = dir(); val a = kotlin.math.acos(d[2].coerceIn(-1f, 1f)) / PI.toFloat(); val l = kotlin.math.hypot(d[0], d[1]); return if (l < 1e-5f) V(0f, if (d[2] < 0) -1f else 0f) else V(d[0] / l * a, -d[1] / l * a) }
    fun toDisc(p: V): Light { val r = p.len.coerceAtMost(1f); val a = r * PI.toFloat(); val x = if (p.len > 0f) p.x / p.len * sin(a) else 0f; val y = if (p.len > 0f) -p.y / p.len * sin(a) else 0f; return copy(yaw = atan2(x, cos(a)), pitch = asin(y.coerceIn(-1f, 1f))) }
}

/** Come si muove da solo un modello, con la posizione nel giro da 0 a 1 e quanto è ampio il movimento. */
enum class Move(val raw: String) { NONE("Fermo"), TURN("Giro completo"), SWING("Oscilla"), FLOAT("Galleggia"), NOD("Annuisce"), BOUNCE("Saltella"), CLOSE("Si avvicina");
    val label get() = tr(raw)
    fun of(c: Cam, t: Float, k: Float): Cam { val s = sin(t * 2 * PI.toFloat()); val u = (1 - cos(t * 2 * PI.toFloat())) / 2
        return when (this) { NONE -> c; TURN -> c.copy(yaw = c.yaw + t * 2 * PI.toFloat()); SWING -> c.copy(yaw = c.yaw + s * k * .9f); NOD -> c.copy(pitch = (c.pitch + s * k * .5f).coerceIn(-1.57f, 1.57f)); CLOSE -> c.copy(zoom = c.zoom * (1 + u * k * .8f))
            FLOAT -> c.copy(yaw = c.yaw + s * k * .25f, pitch = c.pitch + sin(t * 4 * PI.toFloat()) * k * .05f, py = c.py - s * k * .05f * c.zoom); BOUNCE -> c.copy(py = c.py - abs(s) * k * .16f * c.zoom) } }
}

/** Luci, ambiente e movimento di un modello. [follow]: le luci restano attaccate al modello quando lo si gira. */
data class Scene(val ambient: Ambient = Ambient.STUDIO, val strength: Float = 1f, val turn: Float = 0f, val exposure: Float = 1f, val backdrop: Boolean = false, val follow: Boolean = false, val lights: List<Light> = listOf(FRONT),
                 val move: Move = Move.NONE, val seconds: Float = 6f, val amount: Float = .5f,
                 /** Animazione del file da riprodurre, -1 per nessuna, e a quale velocità. */
                 val take: Int = -1, val speed: Float = 1f) {
    val moving get() = move != Move.NONE || take >= 0
    /** Le luci per lo shader. [rot]: come è girato il modello, per righe; [spin]: di quanto è girata la stanza (solo in realtà aumentata). */
    internal fun apply(p: Program, rot: FloatArray, spin: Float = 0f): Program { val n = lights.size.coerceAtMost(MAX); val d = FloatArray(MAX * 3); val c = FloatArray(MAX * 3)
        for (i in 0 until n) { val v = lights[i].copy(yaw = lights[i].yaw + spin).dir(); for (k in 0..2) { d[i * 3 + k] = if (follow) rot[k * 3] * v[0] + rot[k * 3 + 1] * v[1] + rot[k * 3 + 2] * v[2] else v[k]; c[i * 3 + k] = (lights[i].color shr (16 - k * 8) and 255) / 255f * lights[i].power } }
        val a = ambient; fun f(n: String, v: FloatArray, k: Float = strength) { p.f(n, v[0] * k, v[1] * k, v[2] * k) }
        f("uLow", a.low); f("uHigh", a.high); f("uFloor", a.floor); f("uSky", a.sky); f("uBand", a.band); f("uGlow", a.glow); val g = Light(a.at.first, a.at.second).dir(); p.f("uGlowAt", g[0], g[1], g[2]).f("uWide", a.wide).f("uExposure", exposure).i("uLights", n).v3("uL[0]", d).v3("uLC[0]", c)
        // Dalla vista all'ambiente: girato di [turn] e, se segue il modello, senza la rotazione della vista.
        val co = cos(turn + spin); val si = sin(turn + spin); val r = if (follow) rot else floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f); val w = FloatArray(9)
        for (k in 0..2) { val x = r[k * 3]; val y = r[k * 3 + 1]; val z = r[k * 3 + 2]; w[k * 3] = co * x - si * z; w[k * 3 + 1] = y; w[k * 3 + 2] = si * x + co * z }
        return p.m3("uAround", w) }

    companion object { const val MAX = 6; val FRONT = Light(.5097f, .672f)
        val SIDE = Light(-1.2142f, .4167f, power = 1.52f)
        /** Disposizioni pronte: nome, forza dell'ambiente, luci. */
        val SETS = listOf(Triple("Frontale", 1f, listOf(FRONT)), Triple("Laterale", .55f, listOf(SIDE)), Triple("Tre luci", .6f, listOf(Light(-.75f, .5f, -1, 1.1f), Light(.9f, .15f, 0xFFDCE8FF.toInt(), .45f), Light(2.75f, .55f, 0xFFFFE8CC.toInt(), 1.3f))),
            Triple("Controluce", .35f, listOf(Light(2.6f, .4f, -1, 1.8f), Light(-2.6f, .4f, -1, 1.8f))), Triple("Caldo e freddo", .45f, listOf(Light(-1.2f, .25f, 0xFFFF9A4D.toInt(), 1.3f), Light(1.2f, .25f, 0xFF4D9AFF.toInt(), 1.3f)))) }
}
/** Passo più corto di [max] per chi scorre un'animazione. */
internal fun wrap(t: Float, max: Float) = if (max <= 0f) 0f else ((t % max) + max) % max
