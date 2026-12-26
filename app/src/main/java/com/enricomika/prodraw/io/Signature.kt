package com.enricomika.prodraw.io

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorSpace
import android.graphics.Paint
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.FilterOutputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.CRC32
import kotlin.math.max
import org.json.JSONArray

/** Una firma fatta a mano: per ogni tratto x, y e pressione di fila, con il lato lungo che va da 0 a 1. Resta nitida a ogni misura. */
class Signature(strokes: List<FloatArray>) {
    val strokes: List<FloatArray>; val w: Float; val h: Float
    init { val l = strokes.filter { it.size >= 3 }; fun ends(k: Int): Pair<Float, Float> { val v = l.flatMap { s -> s.filterIndexed { i, _ -> i % 3 == k } }; return (v.minOrNull() ?: 0f) to (v.maxOrNull() ?: 1f) }
        val (x0, x1) = ends(0); val (y0, y1) = ends(1); val k = 1f / max(max(x1 - x0, y1 - y0), 1e-4f)
        w = (x1 - x0) * k; h = (y1 - y0) * k; this.strokes = l.map { s -> FloatArray(s.size) { i -> when (i % 3) { 0 -> (s[i] - x0) * k; 1 -> (s[i] - y0) * k; else -> s[i].coerceIn(0f, 1f) } } } }

    fun json() = JSONArray(strokes.map { s -> JSONArray(s.map { Math.round(it * 10_000) / 10_000.0 }) }).toString()

    /** La firma con il lato lungo di [side] pixel, su sfondo trasparente. */
    fun draw(side: Int, color: Int, cs: ColorSpace = Export.SRGB): Bitmap { val m = side * .03f; val k = side - 2 * m; val b = Bitmap.createBitmap((w * k + 2 * m).toInt().coerceAtLeast(8), (h * k + 2 * m).toInt().coerceAtLeast(8), Bitmap.Config.ARGB_8888, true, cs)
        val c = Canvas(b); val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { setColor(Export.color(color, cs)); strokeCap = Paint.Cap.ROUND; style = Paint.Style.STROKE }
        for (s in strokes) { fun x(i: Int) = m + s[i * 3] * k
            fun y(i: Int) = m + s[i * 3 + 1] * k
            fun t(i: Int) = side * .014f * (.35f + s[i * 3 + 2])
            val n = s.size / 3
            if (n == 1) { p.strokeWidth = t(0) * 1.4f; c.drawPoint(x(0), y(0), p) }
            // Da un punto di mezzo all'altro, curvando sul punto vero: niente spigoli tra i pezzi.
            for (i in 0 until n - 1) { var ax = x(i); var ay = y(i); if (i > 0) { ax = (x(i - 1) + x(i)) / 2; ay = (y(i - 1) + y(i)) / 2 }; val end = i == n - 2; val bx = (x(i) + x(i + 1)) / 2; val by = (y(i) + y(i + 1)) / 2; val o = FloatArray(2); var px = ax; var py = ay
                for (q in 1..6) { val u = q / 6f; o[0] = (1 - u) * (1 - u) * ax + 2 * u * (1 - u) * x(i) + u * u * bx; o[1] = (1 - u) * (1 - u) * ay + 2 * u * (1 - u) * y(i) + u * u * by; p.strokeWidth = t(i) + (t(i + 1) - t(i)) * u * .5f; c.drawLine(px, py, o[0], o[1], p); px = o[0]; py = o[1] }
                if (end) { p.strokeWidth = t(i + 1); c.drawLine(px, py, x(i + 1), y(i + 1), p) } } }
        return b }

    companion object { fun parse(s: String?): Signature? = if (s.isNullOrEmpty()) null else runCatching { JSONArray(s).let { a -> Signature(List(a.length()) { i -> a.getJSONArray(i).let { q -> FloatArray(q.length()) { q.getDouble(it).toFloat() } } }) } }.getOrNull()?.takeIf { it.strokes.isNotEmpty() } }
}

/** Il nome dell'autore dentro i file che si esportano. */
object Credit {
    /** Fa passare tutto com'è, infilando [add] dopo i primi [at] byte. */
    private class Inject(o: OutputStream, private val at: Long, private val add: ByteArray) : FilterOutputStream(o) { private var n = 0L
        override fun write(b: Int) { if (n == at) out.write(add); n++; out.write(b) }
        override fun write(b: ByteArray, off: Int, len: Int) { if (n <= at && n + len > at) { val k = (at - n).toInt(); out.write(b, off, k); out.write(add); out.write(b, off + k, len - k) } else out.write(b, off, len); n += len } }

    /** Un blocco di testo subito dopo l'intestazione. */
    fun png(o: OutputStream, author: String): OutputStream { if (author.isBlank()) return o; val b = "iTXtAuthor".toByteArray() + ByteArray(5) + author.toByteArray()
        return Inject(o, 33, ByteArrayOutputStream().also { q -> DataOutputStream(q).run { writeInt(b.size - 4); write(b); writeInt(CRC32().apply { update(b) }.value.toInt()) } }.toByteArray()) }

    /** Un blocco EXIF con il solo campo "Artist", subito dopo l'inizio del file. */
    fun jpeg(o: OutputStream, author: String): OutputStream { if (author.isBlank()) return o; val a = artist(author); val t = ByteBuffer.allocate(26 + a.size).order(ByteOrder.LITTLE_ENDIAN).put("II".toByteArray()).putShort(42).putInt(8).putShort(1).putShort(315).putShort(2).putInt(a.size)
        if (a.size > 4) t.putInt(26) else t.put(a.copyOf(4)); t.putInt(0); if (a.size > 4) t.put(a); val body = "Exif".toByteArray() + ByteArray(2) + t.array(); val n = body.size + 2; return Inject(o, 2, byteArrayOf(-1, 0xE1.toByte(), (n shr 8).toByte(), n.toByte()) + body) }
    fun artist(s: String) = s.take(200).toByteArray() + 0
}
