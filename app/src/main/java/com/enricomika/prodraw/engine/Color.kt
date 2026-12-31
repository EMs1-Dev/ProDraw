package com.enricomika.prodraw.engine

import com.enricomika.prodraw.tr
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.nio.ByteBuffer
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * Spazio colore della tela. Con P3 i pixel sono valori Display P3. Con CMYK i livelli restano in sRGB: lo schermo
 * mostra la simulazione di stampa del profilo [icc] ("" = quello incluso) e i file per la stampa escono in CMYK.
 */
data class Space(val kind: Kind, val icc: String = "") {
    enum class Kind(val label: String) { RGB("sRGB"), P3("Display P3"), CMYK("CMYK") }
    val p3 get() = kind == Kind.P3
    val cmyk get() = kind == Kind.CMYK
    fun code() = when (kind) { Kind.RGB -> "srgb"; Kind.P3 -> "p3"; Kind.CMYK -> "cmyk:$icc" }

    companion object {
        val SRGB = Space(Kind.RGB)
        val P3 = Space(Kind.P3)
        fun parse(s: String?) = when { s == "p3" -> P3; s != null && s.startsWith("cmyk") -> Space(Kind.CMYK, s.substringAfter(':', "")); else -> SRGB }
    }
}

object Gamut {
    fun lin(v: Float) = if (v <= .04045f) v / 12.92f else ((v + .055f) / 1.055f).pow(2.4f)
    fun enc(v: Float) = if (v <= .0031308f) v.coerceAtLeast(0f) * 12.92f else 1.055f * v.pow(1 / 2.4f) - .055f

    // Per righe, luce lineare, stesso bianco D65.
    val P3_TO_SRGB = floatArrayOf(1.2249402f, -.2249402f, 0f, -.0420569f, 1.0420569f, 0f, -.0196376f, -.0786361f, 1.0982735f)
    val SRGB_TO_P3 = floatArrayOf(.8224620f, .1775380f, 0f, .0331942f, .9668058f, 0f, .0170826f, .0723974f, .9105199f)

    /** Stesso colore visto, espresso nell'altro spazio (tagliato se non ci sta). */
    fun convert(c: Int, toP3: Boolean): Int {
        val m = if (toP3) SRGB_TO_P3 else P3_TO_SRGB; val v = FloatArray(3) { lin((c shr (16 - it * 8) and 255) / 255f) }
        var o = c and (255 shl 24)
        for (i in 0..2) o = o or ((enc((m[i * 3] * v[0] + m[i * 3 + 1] * v[1] + m[i * 3 + 2] * v[2]).coerceIn(0f, 1f)) * 255 + .5f).toInt() shl (16 - i * 8))
        return o
    }

    // sRGB -> XYZ con bianco D50, quello dei profili ICC.
    private val TO_XYZ = doubleArrayOf(.4360747, .3850649, .1430804, .2225045, .7168786, .0606169, .0139322, .0971045, .7141733)
    private val FROM_XYZ = doubleArrayOf(3.1338561, -1.6168667, -.4906146, -.9787684, 1.9161415, .0334540, .0719453, -.2289914, 1.4052427)
    private val P3_XYZ = doubleArrayOf(.5151187, .2919778, .1571035, .2411892, .6922441, .0665668, -.0010505, .0418791, .7840713)
    private val P3_FROM = inverse(P3_XYZ)
    /** Da XYZ (bianco D50) a rosso, verde e blu lineari. */
    fun fromXyz(p3: Boolean) = if (p3) P3_FROM else FROM_XYZ
    private fun inverse(m: DoubleArray): DoubleArray { val (a, b, c, d, e) = m; val f = m[5]; val g = m[6]; val h = m[7]; val i = m[8]; val k = a * (e * i - f * h) - b * (d * i - f * g) + c * (d * h - e * g)
        return doubleArrayOf((e * i - f * h) / k, (c * h - b * i) / k, (b * f - c * e) / k, (f * g - d * i) / k, (a * i - c * g) / k, (c * d - a * f) / k, (d * h - e * g) / k, (b * g - a * h) / k, (a * e - b * d) / k) }
    val WHITE = doubleArrayOf(.9642, 1.0, .8249)

    fun mul(m: DoubleArray, v: DoubleArray) = DoubleArray(3) { m[it * 3] * v[0] + m[it * 3 + 1] * v[1] + m[it * 3 + 2] * v[2] }
    fun xyz(r: Float, g: Float, b: Float) = mul(TO_XYZ, doubleArrayOf(lin(r).toDouble(), lin(g).toDouble(), lin(b).toDouble()))
    fun rgb(xyz: DoubleArray) = mul(FROM_XYZ, xyz).let { v -> FloatArray(3) { enc(v[it].coerceIn(0.0, 1.0).toFloat()) } }

    fun toLab(x: DoubleArray): DoubleArray { val f = DoubleArray(3) { val t = x[it] / WHITE[it]; if (t > 216.0 / 24389) Math.cbrt(t) else (24389.0 / 27 * t + 16) / 116 }; return doubleArrayOf(116 * f[1] - 16, 500 * (f[0] - f[1]), 200 * (f[1] - f[2])) }
    fun fromLab(l: DoubleArray): DoubleArray { val y = (l[0] + 16) / 116; val f = doubleArrayOf(y + l[1] / 500, y, y - l[2] / 200); return DoubleArray(3) { val c = f[it] * f[it] * f[it]; WHITE[it] * (if (c > 216.0 / 24389) c else (116 * f[it] - 16) * 27 / 24389) } }

    /** Profilo ICC minimo da incorporare nei file. */
    fun icc(p3: Boolean): ByteArray {
        val m = if (p3) P3_XYZ else TO_XYZ; val name = if (p3) tr("Display P3") else "sRGB"
        fun s15(v: Double) = Math.round(v * 65536).toInt()
        fun tag(f: DataOutputStream.() -> Unit) = ByteArrayOutputStream().also { DataOutputStream(it).f() }.toByteArray()
        fun xyz(a: Double, b: Double, c: Double) = tag { writeBytes("XYZ "); writeInt(0); writeInt(s15(a)); writeInt(s15(b)); writeInt(s15(c)) }
        val trc = tag { writeBytes("curv"); writeInt(0); writeInt(1024); for (i in 0 until 1024) writeShort((lin(i / 1023f) * 65535 + .5f).toInt()) }
        val tags = listOf("desc" to tag { writeBytes("desc"); writeInt(0); writeInt(name.length + 1); writeBytes(name); writeByte(0); writeInt(0); writeInt(0); writeShort(0); writeByte(0); write(ByteArray(67)) },
            "cprt" to tag { writeBytes("text"); writeInt(0); writeBytes("CC0"); writeByte(0) }, "wtpt" to xyz(WHITE[0], WHITE[1], WHITE[2]),
            "rXYZ" to xyz(m[0], m[3], m[6]), "gXYZ" to xyz(m[1], m[4], m[7]), "bXYZ" to xyz(m[2], m[5], m[8]), "rTRC" to trc, "gTRC" to trc, "bTRC" to trc)
        val body = ByteArrayOutputStream(); val at = java.util.IdentityHashMap<ByteArray, Int>(); val base = 128 + 4 + tags.size * 12
        for ((_, b) in tags) if (b !in at) { at[b] = base + body.size(); body.write(b); while (body.size() % 4 != 0) body.write(0) }
        return tag {
            writeInt(base + body.size()); writeInt(0); writeInt(0x02400000); writeBytes("mntrRGB XYZ "); for (v in listOf(2026, 1, 1, 0, 0, 0)) writeShort(v); writeBytes("acsp"); write(ByteArray(24)); writeInt(0)
            writeInt(s15(WHITE[0])); writeInt(s15(WHITE[1])); writeInt(s15(WHITE[2])); write(ByteArray(48))
            writeInt(tags.size); for ((n, b) in tags) { writeBytes(n); writeInt(at.getValue(b)); writeInt(b.size) }; body.writeTo(this)
        }
    }
}

/** Profilo di stampa ICC (versione 2, a tabelle): dal colore agli inchiostri e ritorno. */
class Cmyk(val icc: ByteArray) {
    private class Lut(val nIn: Int, val nOut: Int, val grid: Int, val inN: Int, val outN: Int, val inT: FloatArray, val clut: FloatArray, val outT: FloatArray, val wide: Boolean) {
        private fun curve(t: FloatArray, o: Int, n: Int, v: Float): Float { val x = v.coerceIn(0f, 1f) * (n - 1); val i = x.toInt().coerceAtMost(n - 2); return t[o + i] + (t[o + i + 1] - t[o + i]) * (x - i) }
        fun eval(v: FloatArray, out: FloatArray) {
            val idx = IntArray(nIn); val fr = FloatArray(nIn)
            for (c in 0 until nIn) { val x = curve(inT, c * inN, inN, v[c]) * (grid - 1); idx[c] = x.toInt().coerceIn(0, grid - 2); fr[c] = x - idx[c] }
            java.util.Arrays.fill(out, 0f)
            for (k in 0 until (1 shl nIn)) {
                var w = 1f; var p = 0; for (c in 0 until nIn) { val hi = k shr c and 1; w *= if (hi == 1) fr[c] else 1 - fr[c]; p = p * grid + idx[c] + hi }
                if (w != 0f) for (o in 0 until nOut) out[o] += w * clut[p * nOut + o]
            }
            for (o in 0 until nOut) out[o] = curve(outT, o * outN, outN, out[o])
        }
    }

    val name: String
    private val a2b: Lut
    private val b2a: Lut?
    /** Nero più profondo ottenibile, per portare le ombre dentro la stampa senza tagliarle. */
    private val black: DoubleArray

    init {
        val b = ByteBuffer.wrap(icc); fun s4(o: Int) = String(icc, o, 4, Charsets.ISO_8859_1)
        require(icc.size > 132 && s4(36) == "acsp") { tr("Non è un profilo ICC") }
        require(s4(16) == "CMYK") { tr("Il profilo non è CMYK") }
        require(s4(20) == "Lab ") { tr("Profilo CMYK di tipo non supportato") }
        val tags = (0 until b.getInt(128)).associate { val o = 132 + it * 12; s4(o) to b.getInt(o + 4) }
        fun lut(vararg n: String): Lut? {
            val o = n.firstNotNullOfOrNull { tags[it] } ?: return null; val wide = when (s4(o)) { "mft2" -> true; "mft1" -> false; else -> return null }
            val i = icc[o + 8].toInt(); val q = icc[o + 9].toInt(); val g = icc[o + 10].toInt() and 255
            val inN = if (wide) b.getShort(o + 48).toInt() else 256; val outN = if (wide) b.getShort(o + 50).toInt() else 256; var p = o + if (wide) 52 else 48
            fun take(c: Int) = FloatArray(c) { if (wide) { (b.getShort(p).toInt() and 0xFFFF) / 65535f.also { p += 2 } } else (icc[p++].toInt() and 255) / 255f }
            var size = q; repeat(i) { size *= g }
            return Lut(i, q, g, inN, outN, take(inN * i), take(size), take(outN * q), wide)
        }
        a2b = requireNotNull(lut("A2B1", "A2B0")?.takeIf { it.nIn == 4 && it.nOut == 3 }) { tr("Profilo senza le tabelle necessarie (serve un ICC versione 2)") }
        b2a = lut("B2A1", "B2A0")?.takeIf { it.nIn == 3 && it.nOut == 4 }
        name = tags["desc"]?.let { o -> if (s4(o) == "desc") String(icc, o + 12, (b.getInt(o + 8) - 1).coerceIn(0, 100), Charsets.ISO_8859_1) else null } ?: "CMYK"
        black = listOf(floatArrayOf(.8f, .7f, .7f, 1f), floatArrayOf(.6f, .5f, .5f, 1f), floatArrayOf(0f, 0f, 0f, 1f)).map { Gamut.fromLab(lab(it)) }.minBy { it[1] }
    }

    /** Inchiostri 0..1 -> Lab, relativo al bianco della carta. */
    fun lab(ink: FloatArray): DoubleArray {
        val o = FloatArray(3); a2b.eval(ink, o); val k = if (a2b.wide) 65535f / 65280f else 1f; val e = if (a2b.wide) 65535f / 256f else 255f
        return doubleArrayOf((o[0] * k * 100).toDouble(), (o[1] * e - 128).toDouble(), (o[2] * e - 128).toDouble())
    }

    /** Compensazione del punto di nero: il nero dello schermo diventa il nero più scuro della stampa, e viceversa. */
    private fun squeeze(x: DoubleArray) = DoubleArray(3) { val w = Gamut.WHITE[it]; val k = black[1]; x[it] * (1 - k) + w * k }
    private fun stretch(x: DoubleArray) = DoubleArray(3) { val w = Gamut.WHITE[it]; val k = black[1]; (x[it] - w * k) / (1 - k) }

    fun ink(r: Float, g: Float, b: Float): FloatArray {
        val t = Gamut.toLab(squeeze(Gamut.xyz(r, g, b)))
        b2a?.let { l -> val o = FloatArray(4); val k = if (l.wide) 65280f / 65535f else 1f; val e = if (l.wide) 256f / 65535f else 1 / 255f
            l.eval(floatArrayOf((t[0] / 100).toFloat() * k, (t[1] + 128).toFloat() * e, (t[2] + 128).toFloat() * e), o); return o }
        return solve(t, r, g, b)
    }

    /**
     * Quando il profilo descrive solo l'andata, gli inchiostri si cercano: il nero cresce con lo scuro e cala con la
     * saturazione, poi ciano, magenta e giallo si aggiustano finché il colore stampato è il più vicino possibile.
     */
    private fun solve(t: DoubleArray, r: Float, g: Float, b: Float): FloatArray {
        val mx = max(r, max(g, b)); val mn = min(r, min(g, b)); val sat = if (mx > 0f) (mx - mn) / mx else 0f
        val dark = ((1 - mx - .1f) / .9f).coerceIn(0f, 1f); val k0 = (dark.pow(1.25f) * (1 - .25f * sat)).coerceIn(0f, 1f)
        val x = floatArrayOf(((1 - r - k0) / (1 - k0 + .02f)).coerceIn(0f, 1f), ((1 - g - k0) / (1 - k0 + .02f)).coerceIn(0f, 1f), ((1 - b - k0) / (1 - k0 + .02f)).coerceIn(0f, 1f), k0)
        fun err(v: FloatArray) = lab(v).let { l -> doubleArrayOf(l[0] - t[0], l[1] - t[1], l[2] - t[2]) }
        fun n2(e: DoubleArray) = e[0] * e[0] + e[1] * e[1] + e[2] * e[2]
        var e = err(x); var lam = .1
        for (pass in 0..1) { // prima solo CMY, poi si muove anche il nero se non basta
            val n = if (pass == 0) 3 else 4; if (pass == 1 && n2(e) < 1.0) break
            for (it in 0 until 14) {
                if (n2(e) < .02) break
                val j = Array(n) { c -> val h = if (x[c] > .5f) -.02f else .02f; val y = x.copyOf(); y[c] += h; val f = err(y); DoubleArray(3) { q -> (f[q] - e[q]) / h } }
                val a = Array(n) { p -> DoubleArray(n + 1) { q -> if (q == n) -(j[p][0] * e[0] + j[p][1] * e[1] + j[p][2] * e[2]) else j[p][0] * j[q][0] + j[p][1] * j[q][1] + j[p][2] * j[q][2] + if (p == q) lam * 100 else 0.0 } }
                val s = gauss(a) ?: break
                val y = x.copyOf(); for (c in 0 until n) y[c] = (y[c] + s[c].toFloat()).coerceIn(0f, 1f)
                val f = err(y); if (n2(f) < n2(e)) { y.copyInto(x); e = f; lam = max(lam * .4, 1e-3) } else { lam *= 5; if (lam > 1e4) break }
            }
        }
        val tot = x[0] + x[1] + x[2]; val room = MAX_INK - x[3]; if (tot > room) for (c in 0..2) x[c] *= room / tot
        return x
    }

    private fun gauss(a: Array<DoubleArray>): DoubleArray? {
        val n = a.size
        for (c in 0 until n) { val p = (c until n).maxBy { abs(a[it][c]) }; if (abs(a[p][c]) < 1e-12) return null; val t = a[c]; a[c] = a[p]; a[p] = t
            for (r in 0 until n) if (r != c) { val f = a[r][c] / a[c][c]; for (k in c..n) a[r][k] -= f * a[c][k] } }
        return DoubleArray(n) { a[it][n] / a[it][it] }
    }

    /** Come appare a schermo un insieme di inchiostri. */
    fun screen(ink: FloatArray) = Gamut.rgb(stretch(Gamut.fromLab(lab(ink))))

    /** Tabella pronta all'uso: [GRID]³ nodi, 4 byte di inchiostri. L'indice cresce prima lungo il rosso. */
    fun table(): ByteArray {
        val o = ByteArray(GRID * GRID * GRID * 4); val s = GRID - 1f
        java.util.stream.IntStream.range(0, GRID * GRID).parallel().forEach { j -> val g = j % GRID; val b = j / GRID
            for (r in 0 until GRID) { val v = ink(r / s, g / s, b / s); val p = (j * GRID + r) * 4; for (c in 0..3) o[p + c] = (v[c].coerceIn(0f, 1f) * 255 + .5f).toInt().toByte() } }
        return o
    }

    /** Dalla tabella degli inchiostri a quella dell'anteprima (RGBA). */
    fun proof(table: ByteArray): ByteArray { val v = FloatArray(4); val o = ByteArray(table.size)
        for (i in 0 until table.size / 4) { for (c in 0..3) v[c] = (table[i * 4 + c].toInt() and 255) / 255f; val s = screen(v); for (c in 0..2) o[i * 4 + c] = (s[c].coerceIn(0f, 1f) * 255 + .5f).toInt().toByte(); o[i * 4 + 3] = -1 }
        return o }

    companion object {
        const val GRID = 33
        private const val MAX_INK = 3.2f
    }
}

/** Un profilo con la sua tabella: converte i pixel per i file di stampa. */
class Press(val profile: Cmyk, val table: ByteArray) {
    val proof by lazy { profile.proof(table) }

    private val one = ByteArray(4)
    /** Il colore come uscirà dalla stampa, per l'interfaccia. */
    @Synchronized fun show(c: Int): Int { look(proof, c shr 16 and 255, c shr 8 and 255, c and 255, one, 0); return (255 shl 24) or ((one[0].toInt() and 255) shl 16) or ((one[1].toInt() and 255) shl 8) or (one[2].toInt() and 255) }
    /** Percentuali C, M, Y, K. */
    @Synchronized fun percent(c: Int): List<Int> { ink(c shr 16 and 255, c shr 8 and 255, c and 255, one, 0); return one.map { Math.round((it.toInt() and 255) / 2.55f) } }

    /** Inchiostri 0..255 di un colore RGB, scritti in [o] da [at]. */
    fun ink(r: Int, g: Int, b: Int, o: ByteArray, at: Int) = look(table, r, g, b, o, at)

    private fun look(table: ByteArray, r: Int, g: Int, b: Int, o: ByteArray, at: Int) {
        val n = Cmyk.GRID; val x = r * (n - 1); val y = g * (n - 1); val z = b * (n - 1)
        val xi = min(x / 255, n - 2); val yi = min(y / 255, n - 2); val zi = min(z / 255, n - 2); val fx = x - xi * 255; val fy = y - yi * 255; val fz = z - zi * 255
        val p = ((zi * n + yi) * n + xi) * 4; val dy = n * 4; val dz = n * n * 4
        for (c in 0..3) {
            fun t(q: Int) = table[p + q + c].toInt() and 255
            fun l(q: Int) = t(q) * (255 - fx) + t(q + 4) * fx
            val a = l(0).toLong() * (255 - fy) + l(dy).toLong() * fy; val d = l(dz).toLong() * (255 - fy) + l(dz + dy).toLong() * fy
            o[at + c] = ((a * (255 - fz) + d * fz + HALF) / FULL).toInt().toByte()
        }
    }
    private companion object { const val FULL = 255L * 255 * 255; const val HALF = FULL / 2 }
}
