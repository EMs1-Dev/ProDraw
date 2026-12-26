package com.enricomika.prodraw.io

import android.graphics.Bitmap
import com.enricomika.prodraw.engine.Doc
import com.enricomika.prodraw.engine.Gamut
import com.enricomika.prodraw.engine.Press
import com.enricomika.prodraw.engine.Tile
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream

/** Formati per la stampa: TIFF e PDF con i pixel già in inchiostri. */
object Print {
    private const val ROWS = 64

    private fun deflate(b: ByteArray): ByteArray = ByteArrayOutputStream(b.size / 2 + 64).also { o -> val d = Deflater(6); DeflaterOutputStream(o, d).use { it.write(b) }; d.end() }.toByteArray()

    /** Righe dell'immagine: RGBA premoltiplicato com'è, oppure CMYK con la trasparenza stesa sul bianco. */
    private fun rows(img: Bitmap, y: Int, n: Int, press: Press?, d: Doc? = null, deep: Array<Tile?>? = null): ByteArray {
        if (deep != null && d != null) { val o = ByteArray(d.w * n * 8); var i = 0; Deep.rows(d, deep, null, y, y + n) { _, v -> for (f in v) { val k = (f * 65535f + .5f).toInt().coerceIn(0, 65535); o[i++] = k.toByte(); o[i++] = (k ushr 8).toByte() } }; return o }
        val strip = Bitmap.createBitmap(img, 0, y, img.width, n); val a = ByteArray(img.width * n * 4); strip.copyPixelsToBuffer(ByteBuffer.wrap(a)); if (strip !== img) strip.recycle()
        if (press == null) return a
        val o = ByteArray(a.size); var last = -1; var at = -1
        for (i in 0 until a.size / 4) {
            val k = i * 4; val w = 255 - (a[k + 3].toInt() and 255); val r = (a[k].toInt() and 255) + w; val g = (a[k + 1].toInt() and 255) + w; val b = (a[k + 2].toInt() and 255) + w; val c = (r shl 16) or (g shl 8) or b
            if (c == last) System.arraycopy(o, at, o, k, 4) else { press.ink(r.coerceAtMost(255), g.coerceAtMost(255), b.coerceAtMost(255), o, k); last = c; at = k }
        }
        return o
    }

    /** Strisce compresse in parallelo, in ordine. */
    private fun strips(img: Bitmap, press: Press?, d: Doc? = null, deep: Array<Tile?>? = null): List<ByteArray> { val n = (img.height + ROWS - 1) / ROWS
        return java.util.stream.IntStream.range(0, n).parallel().mapToObj { deflate(rows(img, it * ROWS, minOf(ROWS, img.height - it * ROWS), press, d, deep)) }.toArray().map { it as ByteArray } }

    fun tiff(d: Doc, img: Bitmap, press: Press?, out: OutputStream, deep: Array<Tile?>? = null) {
        val fine = deep != null && press == null; val bits = if (fine) 16 else 8
        val icc = press?.profile?.icc ?: Gamut.icc(d.space.p3); val st = strips(img, press, d, if (fine) deep else null)
        class Tag(val id: Int, val type: Int, val n: Int, val v: ByteArray)
        fun le(n: Int, f: ByteBuffer.() -> Unit) = ByteBuffer.allocate(n).order(ByteOrder.LITTLE_ENDIAN).apply(f).array()
        fun sh(id: Int, vararg v: Int) = Tag(id, 3, v.size, le(v.size * 2) { v.forEach { putShort(it.toShort()) } })
        fun int(id: Int, v: List<Int>) = Tag(id, 4, v.size, le(v.size * 4) { v.forEach { putInt(it) } })
        fun rat(id: Int, v: Int) = Tag(id, 5, 1, le(8) { putInt(v); putInt(1) })
        fun tags(offs: List<Int>) = listOfNotNull(int(256, listOf(img.width)), int(257, listOf(img.height)), sh(258, bits, bits, bits, bits), sh(259, 8), sh(262, if (press != null) 5 else 2), int(273, offs), sh(277, 4), int(278, listOf(ROWS)), int(279, st.map { it.size }),
            rat(282, d.dpi), rat(283, d.dpi), sh(284, 1), sh(296, 2), if (press != null) sh(332, 1) else null, if (press == null) sh(338, 1) else null, Tag(34675, 7, icc.size, icc))
        fun pad(n: Int) = n + n % 2
        val t0 = tags(st.map { 0 }); val head = 8 + 2 + t0.size * 12 + 4; var p = head + t0.sumOf { if (it.v.size > 4) pad(it.v.size) else 0 }
        val tags = tags(st.map { s -> p.also { p += pad(s.size) } })
        out.write(le(8) { put('I'.code.toByte()); put('I'.code.toByte()); putShort(42); putInt(8) })
        var ext = head
        out.write(le(head - 8) { putShort(tags.size.toShort()); for (t in tags) { putShort(t.id.toShort()); putShort(t.type.toShort()); putInt(t.n); if (t.v.size > 4) { putInt(ext); ext += pad(t.v.size) } else put(t.v.copyOf(4)) }; putInt(0) })
        for (t in tags) if (t.v.size > 4) { out.write(t.v); if (t.v.size % 2 != 0) out.write(0) }
        for (s in st) { out.write(s); if (s.size % 2 != 0) out.write(0) }
    }

    fun pdf(d: Doc, img: Bitmap, press: Press, out: OutputStream) {
        // Una striscia per immagine: ogni XObject resta piccolo e si comprime in parallelo.
        val st = strips(img, press); val k = 72f / d.dpi; val n = { v: Float -> "%.4f".format(java.util.Locale.ROOT, v) }; val pos = ArrayList<Int>(); var at = 0
        fun raw(b: ByteArray) { out.write(b); at += b.size }
        fun txt(s: String) = raw(s.toByteArray(Charsets.ISO_8859_1))
        fun obj(dict: String, stream: ByteArray? = null) { pos += at; txt("${pos.size} 0 obj\n"); if (stream == null) txt("<< $dict >>") else { txt("<< $dict /Length ${stream.size} >>\nstream\n"); raw(stream); txt("\nendstream") }; txt("\nendobj\n") }
        txt("%PDF-1.5\n%\u00e2\u00e3\u00cf\u00d3\n")
        obj("/Type /Catalog /Pages 2 0 R"); obj("/Type /Pages /Kids [3 0 R] /Count 1")
        obj("/Type /Page /Parent 2 0 R /MediaBox [0 0 ${n(d.w * k)} ${n(d.h * k)}] /Contents 4 0 R /Resources << /XObject << ${st.indices.joinToString(" ") { "/I$it ${it + 6} 0 R" }} >> >>")
        obj("", st.indices.joinToString("\n") { i -> val h = minOf(ROWS, d.h - i * ROWS); "q ${n(d.w * k)} 0 0 ${n(h * k)} 0 ${n((d.h - i * ROWS - h) * k)} cm /I$i Do Q" }.toByteArray())
        obj("/N 4 /Alternate /DeviceCMYK", press.profile.icc)
        st.forEachIndexed { i, s -> obj("/Type /XObject /Subtype /Image /Width ${d.w} /Height ${minOf(ROWS, d.h - i * ROWS)} /BitsPerComponent 8 /ColorSpace [/ICCBased 5 0 R] /Filter /FlateDecode", s) }
        val x = at; txt("xref\n0 ${pos.size + 1}\n0000000000 65535 f \n"); pos.forEach { txt("%010d 00000 n \n".format(java.util.Locale.ROOT, it)) }
        txt("trailer\n<< /Size ${pos.size + 1} /Root 1 0 R >>\nstartxref\n$x\n%%EOF\n")
    }
}
