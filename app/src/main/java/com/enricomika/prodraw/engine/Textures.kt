package com.enricomika.prodraw.engine

import android.graphics.BitmapFactory
import java.io.File
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

/** Punte e grane generate dal codice: nessuna immagine presa da altre app. */
object Textures {
    val shapes = linkedMapOf("" to "Tonda", "punta-ruvida" to "Ruvida", "setole" to "Setole", "piatto" to "Piatta", "macchia" to "Macchia", "spugna" to "Spugna", "spruzzo" to "Spruzzo", "foglia" to "Foglia", "stella" to "Stella")
    val grains = linkedMapOf("" to "Nessuna", "carta" to "Carta", "tela" to "Tela", "nuvole" to "Nuvole", "trama" to "Trama")

    private fun hash(x: Int, y: Int, s: Int): Float {
        var h = x * 374761393 + y * 668265263 + s * 1274126177; h = (h xor (h ushr 13)) * 1274126177; h = h xor (h ushr 16)
        return (h and 0xFFFFFF) / 16777215f
    }

    /** Rumore ripetibile ai bordi con periodo [per]. */
    private fun noise(x: Float, y: Float, per: Int, s: Int): Float {
        val xi = floor(x).toInt(); val yi = floor(y).toInt(); var fx = x - xi; var fy = y - yi
        fx = fx * fx * (3 - 2 * fx); fy = fy * fy * (3 - 2 * fy)
        fun h(a: Int, b: Int) = hash(Math.floorMod(a, per), Math.floorMod(b, per), s)
        val a = h(xi, yi) + (h(xi + 1, yi) - h(xi, yi)) * fx; val b = h(xi, yi + 1) + (h(xi + 1, yi + 1) - h(xi, yi + 1)) * fx
        return a + (b - a) * fy
    }

    private fun fbm(u: Float, v: Float, per: Int, oct: Int, s: Int): Float {
        var a = 0f; var g = .5f; var p = per; var n = 0f
        repeat(oct) { a += noise(u * p, v * p, p, s + it) * g; n += g; g *= .5f; p *= 2 }
        return a / n
    }

    private inline fun gen(n: Int, f: (Float, Float) -> Float): ByteArray {
        val o = ByteArray(n * n)
        for (y in 0 until n) for (x in 0 until n) o[y * n + x] = (f((x + .5f) / n, (y + .5f) / n).coerceIn(0f, 1f) * 255f + .5f).toInt().toByte()
        return o
    }

    private fun ss(a: Float, b: Float, x: Float): Float { val t = ((x - a) / (b - a)).coerceIn(0f, 1f); return t * t * (3 - 2 * t) }

    fun shape(name: String, n: Int = 256): ByteArray = when (name) {
        "punta-ruvida" -> gen(n) { u, v ->
            val x = u * 2 - 1; val y = v * 2 - 1; val d = hypot(x, y) + (fbm(u, v, 6, 3, 3) - .5f) * .35f
            (1 - ss(.6f, .92f, d)) * ss(.28f, .62f, fbm(u, v, 24, 2, 9)) }
        "setole" -> { // ciuffi disposti di traverso rispetto al tratto
            val r = Random(4); val o = FloatArray(n * n)
            repeat(150) {
                val a = r.nextFloat() * 2 * PI.toFloat(); val q = r.nextFloat().pow(.55f) * .86f
                splat(o, n, .5f + cos(a) * q * .5f, .5f + sin(a) * q * .5f, .012f + r.nextFloat() * .035f, .35f + r.nextFloat() * .65f) }
            toBytes(o) }
        "piatto" -> gen(n) { u, v ->
            val x = abs(u * 2 - 1); val y = abs(v * 2 - 1)
            (1 - ss(.16f, .3f, x)) * (1 - ss(.86f, .98f, y)) * (.45f + .55f * ss(.25f, .6f, noise(3f, v * 40f, 40, 5))) }
        "macchia" -> gen(n) { u, v ->
            val x = u * 2 - 1; val y = v * 2 - 1; val a = atan2(y, x); val e = .78f + (fbm((cos(a) * .37f + 1) * .5f, (sin(a) * .41f + 1) * .5f, 5, 4, 27) - .5f) * .6f
            (1 - ss(e - .14f, e + .04f, hypot(x, y))) * (.8f + .2f * fbm(u, v, 8, 3, 22)) }
        "spugna" -> gen(n) { u, v ->
            val d = hypot(u * 2 - 1, v * 2 - 1); (1 - ss(.55f, .97f, d + (fbm(u, v, 5, 2, 31) - .5f) * .3f)) * ss(.48f, .58f, fbm(u, v, 12, 3, 32)) }
        "spruzzo" -> {
            val r = Random(11); val o = FloatArray(n * n)
            repeat(420) {
                val a = r.nextFloat() * 2 * PI.toFloat(); val q = r.nextFloat().pow(.8f) * .94f
                splat(o, n, .5f + cos(a) * q * .5f, .5f + sin(a) * q * .5f, .003f + r.nextFloat().pow(5) * .035f, .5f + r.nextFloat() * .5f) }
            toBytes(o) }
        "foglia" -> gen(n) { u, v ->
            val x = u * 2 - 1; val y = v * 2 - 1; val w = .42f * (1 - x * x).coerceAtLeast(0f).pow(.8f) * (1 - x * .25f)
            val body = 1 - ss(w - .02f, w + .01f, abs(y)); val vein = 1 - .55f * (1 - ss(0f, .02f, abs(y))); val side = 1 - .3f * (1 - ss(0f, .05f, abs(((x - abs(y) * .8f) * 5f).let { it - floor(it) } - .5f)))
            if (abs(x) > .95f) 0f else body * vein * side }
        "stella" -> gen(n) { u, v ->
            val x = u * 2 - 1; val y = v * 2 - 1; val d = hypot(x, y); val q = abs(x).pow(.55f) + abs(y).pow(.55f); max(1 - ss(.86f, .98f, q), (1 - ss(0f, .75f, d)) * .45f) }
        else -> gen(n) { u, v -> 1 - ss(.97f, 1f, hypot(u * 2 - 1, v * 2 - 1)) }
    }

    fun grain(name: String, n: Int = 512): ByteArray = when (name) {
        "carta" -> gen(n) { u, v -> .5f + (fbm(u, v, 64, 3, 41) - .5f) * 1.5f + (fbm(u, v, 12, 2, 42) - .5f) * .35f }
        "tela" -> gen(n) { u, v ->
            val f = 40f; val a = sin(u * f * 2 * PI.toFloat()); val b = sin(v * f * 2 * PI.toFloat()); val over = (floor(u * f).toInt() + floor(v * f).toInt()) % 2 == 0
            .5f + (if (over) abs(a) * .3f - abs(b) * .1f else abs(b) * .3f - abs(a) * .1f) + (fbm(u, v, 48, 2, 51) - .5f) * .7f }
        "nuvole" -> gen(n) { u, v -> .5f + (fbm(u, v, 5, 5, 61) - .5f) * 1.9f }
        "trama" -> gen(n) { u, v ->
            val f = 24f; fun l(t: Float) = 1 - ss(.12f, .3f, abs(t - floor(t) - .5f))
            max(l((u + v) * f), l((u - v) * f)) * (.7f + .3f * noise(u * 64, v * 64, 64, 71)) }
        else -> ByteArray(n * n) { -1 }
    }

    private fun splat(o: FloatArray, n: Int, cx: Float, cy: Float, r: Float, a: Float) {
        val x0 = max(0, ((cx - r) * n).toInt() - 1); val x1 = min(n - 1, ((cx + r) * n).toInt() + 1)
        val y0 = max(0, ((cy - r) * n).toInt() - 1); val y1 = min(n - 1, ((cy + r) * n).toInt() + 1)
        for (y in y0..y1) for (x in x0..x1) {
            val d = hypot((x + .5f) / n - cx, (y + .5f) / n - cy); val c = a * (((r - d) * n) + .5f).coerceIn(0f, 1f); val i = y * n + x
            o[i] = max(o[i], c)
        }
    }

    private fun toBytes(f: FloatArray) = ByteArray(f.size) { (f[it].coerceIn(0f, 1f) * 255f + .5f).toInt().toByte() }

    /** Immagine dell'utente come maschera: scuro = pieno, oppure l'alfa se l'immagine è trasparente. */
    fun fromFile(f: File, n: Int): ByteArray? {
        val src = BitmapFactory.decodeFile(f.path) ?: return null
        val side = min(src.width, src.height)
        val sq = android.graphics.Bitmap.createBitmap(src, (src.width - side) / 2, (src.height - side) / 2, side, side)
        val b = android.graphics.Bitmap.createScaledBitmap(sq, n, n, true)
        val px = IntArray(n * n); b.getPixels(px, 0, n, 0, 0, n, n)
        val alpha = px.any { (it ushr 24) < 250 }
        return ByteArray(n * n) {
            val c = px[it]; val a = c ushr 24
            (if (alpha) a else 255 - ((c shr 16 and 255) * 77 + (c shr 8 and 255) * 150 + (c and 255) * 29 shr 8)).toByte()
        }
    }

    fun tex(data: ByteArray, n: Int, repeat: Boolean) = Tex(n, n, Fmt.R8, mips = true, repeat = repeat).apply {
        val bb = ByteBuffer.allocateDirect(data.size); bb.put(data); bb.flip(); upload(0, 0, n, n, bb); genMips() }
}
