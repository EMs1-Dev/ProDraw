package com.enricomika.prodraw.engine

import com.enricomika.prodraw.tr
import kotlin.math.max

/** Un cursore di una regolazione. [step]: va di uno in uno. [toggle]: è un interruttore, 0 o 1. */
class Knob(val raw: String, val min: Float, val max: Float, val def: Float, val step: Boolean = false, val toggle: Boolean = false, /** I modi in cui c'è; nullo se c'è sempre. */ private val only: Set<Int>? = null) { fun inMode(m: Int) = only == null || m in only; val label get() = raw.split(": ").joinToString(": ") { tr(it) } }

/** Quanti punti di un livello hanno ogni valore di rosso, verde e blu. */
class Histogram(val counts: List<IntArray>) {
    /** Altezze in 0..1 dei canali [show], in [n] colonne con la stessa scala. Nero e bianco pieni non contano nella scala: di solito schiaccerebbero tutto il resto. */
    fun heights(show: List<Int>, n: Int = 64): List<FloatArray> { val k = 256 / n; val s = show.map { c -> IntArray(n) { i -> (0 until k).sumOf { counts[c][i * k + it] } } }
        val top = s.maxOf { a -> (1 until n - 1).maxOf { a[it] } }.takeIf { it > 0 } ?: s.maxOf { it.max() }.coerceAtLeast(1)
        return s.map { a -> FloatArray(n) { (a[it] / top.toFloat()).coerceAtMost(1f) } } }
}

enum class Filter(val raw: String, val knobs: List<Knob>, private val kinds: List<String> = emptyList()) {
    HSB("Tonalità, saturazione, luminosità", listOf(Knob("Tonalità", -.5f, .5f, 0f), Knob("Saturazione", 0f, 2f, 1f), Knob("Luminosità", -1f, 1f, 0f))),
    BALANCE("Bilanciamento colore", listOf("Ombre", "Mezzitoni", "Luci").flatMap { r -> listOf("Ciano · Rosso", "Magenta · Verde", "Giallo · Blu").map { Knob("$r: $it", -1f, 1f, 0f) } }),
    CURVES("Curve", emptyList()),
    GRADIENT("Mappa sfumatura", listOf(Knob("Intensità", 0f, 1f, 1f))),
    GAUSS("Sfocatura gaussiana", listOf(Knob("Raggio", 0f, 200f, 12f))),
    MOTION("Sfocatura movimento", listOf(Knob("Distanza", 0f, 400f, 60f), Knob("Angolo", 0f, 3.1416f, 0f))),
    PERSPECTIVE("Sfocatura prospettica", listOf(Knob("Intensità", 0f, 1f, .35f), Knob("Direzione", 0f, 6.2832f, 0f, only = setOf(1))), listOf("Posizionale", "Direzionale")),
    NOISE("Rumore", listOf(Knob("Quantità", 0f, 1f, .25f), Knob("Scala", 1f, 40f, 1f), Knob("Ottave", 1f, 8f, 5f, step = true, only = setOf(1, 2, 3)), Knob("Turbolenza", 0f, 1f, 0f, only = setOf(1, 2, 3)), Knob("A colori", 0f, 1f, 0f, toggle = true), Knob("Additivo", 0f, 1f, 0f, toggle = true)), listOf("Grana fine", "Nuvole", "Cumuli", "Creste")),
    SHARPEN("Nitidezza", listOf(Knob("Quantità", 0f, 1f, .4f), Knob("Raggio", .5f, 6f, 1.2f))),
    BLOOM("Bagliore", listOf(Knob("Raggio", 2f, 200f, 50f), Knob("Soglia", 0f, 1f, .6f), Knob("Intensità", 0f, 1f, .5f), Knob("Bruciatura", 0f, 1f, 0f))),
    HALFTONE("Mezzetinte", listOf(Knob("Punto", 3f, 60f, 12f), Knob("Angolo", 0f, 1.5708f, .4f)), listOf("Colore", "Bianco e nero", "Sopra il disegno")),
    CHROMA("Aberrazione cromatica", listOf(Knob("Spostamento", 0f, 80f, 10f), Knob("Angolo", 0f, 6.2832f, 0f)), listOf("Prospettica", "Direzionale")),
    GLITCH("Disturbo digitale", listOf(Knob("Intensità", 0f, 1f, .6f, only = setOf(1, 2, 3, 4)), Knob("Spostamento", 0f, 300f, 60f, only = setOf(0)), Knob("Altezza bande", 4f, 200f, 28f, only = setOf(0)), Knob("Righe", 0f, 1f, .3f, only = setOf(0)),
        Knob("Quantità", 0f, 1f, .4f, only = setOf(1, 3)), Knob("Dimensione dei blocchi", 4f, 200f, 32f, only = setOf(1, 3)), Knob("Ampiezza dell'onda", 0f, 300f, 40f, only = setOf(2)), Knob("Frequenza", 0f, 1f, .4f, only = setOf(2)),
        Knob("Rosso", -150f, 150f, 14f, only = setOf(4)), Knob("Verde", -150f, 150f, -10f, only = setOf(4)), Knob("Blu", -150f, 150f, 8f, only = setOf(4)), Knob("Ingrandimento", .25f, 6f, 1f, only = setOf(1, 2, 3, 4)), Knob("Variante", 0f, 1f, .2f)), listOf("Bande", "Artefatti", "Onda", "Segnale", "Divergenza")),
    LIQUIFY("Fluidifica", listOf(Knob("Dimensione", 20f, 800f, 250f), Knob("Forza", .05f, 1f, .6f), Knob("Distorsione", 0f, 1f, 0f), Knob("Inerzia", 0f, 1f, 0f)), listOf("Spingi", "Ruota destra", "Ruota sinistra", "Pizzica", "Espandi", "Cristalli", "Bordo", "Ricostruisci")),
    CLONE("Clona", emptyList());
    val label get() = tr(raw); val modes get() = kinds.map { tr(it) }

    /** Il cursore che si muove trascinando sulla tela. */
    fun main(mode: Int) = knobs.indexOfFirst { it.inMode(mode) && !it.toggle }
    fun defaults() = FloatArray(knobs.size) { knobs[it].def }
}

/** Curve morbide monotone passanti per i punti (x, y) in 0..1. */
object Curve {
    fun eval(pts: List<Pair<Float, Float>>): FloatArray {
        val p = pts.sortedBy { it.first }; val n = p.size
        val d = FloatArray(n - 1) { (p[it + 1].second - p[it].second) / max(1e-4f, p[it + 1].first - p[it].first) }
        val m = FloatArray(n) { if (it == 0) d[0] else if (it == n - 1) d[n - 2] else if (d[it - 1] * d[it] <= 0) 0f else 2 * d[it - 1] * d[it] / (d[it - 1] + d[it]) }
        return FloatArray(256) { i ->
            val x = i / 255f
            if (x <= p[0].first) p[0].second else if (x >= p[n - 1].first) p[n - 1].second else {
                val k = p.indexOfLast { it.first <= x }.coerceAtMost(n - 2); val h = max(1e-4f, p[k + 1].first - p[k].first); val t = (x - p[k].first) / h
                val t2 = t * t; val t3 = t2 * t
                ((2 * t3 - 3 * t2 + 1) * p[k].second + (t3 - 2 * t2 + t) * h * m[k] + (-2 * t3 + 3 * t2) * p[k + 1].second + (t3 - t2) * h * m[k + 1]).coerceIn(0f, 1f)
            }
        }
    }

    /** Tabella RGBA di 256 voci: la curva generale viene applicata prima di quelle dei canali. */
    fun lut(channels: List<List<Pair<Float, Float>>>): ByteArray {
        val g = eval(channels[0]); val c = (1..3).map { eval(channels[it]) }; val o = ByteArray(1024)
        for (i in 0 until 256) { val j = (g[i] * 255f + .5f).toInt().coerceIn(0, 255); for (k in 0..2) o[i * 4 + k] = (c[k][j] * 255f + .5f).toInt().toByte(); o[i * 4 + 3] = -1 }
        return o
    }

    /** Il colore di una sfumatura nel punto [t]; prima del primo colore e dopo l'ultimo non cambia più. */
    fun colorAt(stops: List<Pair<Float, Int>>, t: Float): Int {
        val p = stops.sortedBy { it.first }; if (t <= p[0].first) return p[0].second; if (t >= p.last().first) return p.last().second
        val k = p.indexOfLast { it.first <= t }; val (x, a) = p[k]; val (y, b) = p[k + 1]; val f = (t - x) / max(1e-5f, y - x)
        return intArrayOf(16, 8, 0).fold(255 shl 24) { o, s -> val u = a shr s and 255; val v = b shr s and 255; o or ((u + (v - u) * f + .5f).toInt() shl s) }
    }

    fun gradient(stops: List<Pair<Float, Int>>): ByteArray { val o = ByteArray(1024)
        for (i in 0 until 256) { val c = colorAt(stops, i / 255f); o[i * 4] = (c shr 16).toByte(); o[i * 4 + 1] = (c shr 8).toByte(); o[i * 4 + 2] = c.toByte(); o[i * 4 + 3] = -1 }
        return o }
}
