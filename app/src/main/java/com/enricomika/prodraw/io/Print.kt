package com.enricomika.prodraw.io

import com.enricomika.prodraw.tr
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

/** Quanto si comprimono le immagini dentro un PDF. [jpeg] nullo: nessuna perdita. */
enum class PdfQuality(val raw: String, private val hint: String, val jpeg: Int?) { GOOD("Buona", "File leggero, da leggere sullo schermo o spedire", 75), BETTER("Migliore", "Le perdite non si vedono a occhio nudo", 93), BEST("Massima", "Ogni pixel resta com'è: per la stampa, ma pesa di più", null);
    val label get() = tr(raw); val note get() = tr(hint) }

/** Formati per la stampa: TIFF e PDF con i pixel già in inchiostri. */
object Print {
    private const val ROWS = 64

    private fun deflate(b: ByteArray): ByteArray = ByteArrayOutputStream(b.size / 2 + 64).also { o -> val d = Deflater(6); DeflaterOutputStream(o, d).use { it.write(b) }; d.end() }.toByteArray()

    /** Righe dell'immagine: RGBA premoltiplicato com'è, oppure RGB ([flat]) o CMYK con la trasparenza stesa sul bianco. */
    private fun rows(img: Bitmap, y: Int, n: Int, press: Press?, d: Doc? = null, deep: Array<Tile?>? = null, flat: Boolean = false): ByteArray {
        if (deep != null && d != null) { val o = ByteArray(d.w * n * 8); var i = 0; Deep.rows(d, deep, null, y, y + n) { _, v -> for (f in v) { val k = (f * 65535f + .5f).toInt().coerceIn(0, 65535); o[i++] = k.toByte(); o[i++] = (k ushr 8).toByte() } }; return o }
        val strip = Bitmap.createBitmap(img, 0, y, img.width, n); val a = ByteArray(img.width * n * 4); strip.copyPixelsToBuffer(ByteBuffer.wrap(a)); if (strip !== img) strip.recycle()
        if (press == null && !flat) return a
        if (press == null) { val o = ByteArray(a.size / 4 * 3); for (i in 0 until a.size / 4) { val w = 255 - (a[i * 4 + 3].toInt() and 255); for (c in 0..2) o[i * 3 + c] = ((a[i * 4 + c].toInt() and 255) + w).coerceAtMost(255).toByte() }; return o }
        val o = ByteArray(a.size); var last = -1; var at = -1
        for (i in 0 until a.size / 4) {
            val k = i * 4; val w = 255 - (a[k + 3].toInt() and 255); val r = (a[k].toInt() and 255) + w; val g = (a[k + 1].toInt() and 255) + w; val b = (a[k + 2].toInt() and 255) + w; val c = (r shl 16) or (g shl 8) or b
            if (c == last) System.arraycopy(o, at, o, k, 4) else { press.ink(r.coerceAtMost(255), g.coerceAtMost(255), b.coerceAtMost(255), o, k); last = c; at = k }
        }
        return o
    }

    /** Strisce compresse in parallelo, in ordine. */
    private fun strips(img: Bitmap, press: Press?, d: Doc? = null, deep: Array<Tile?>? = null, flat: Boolean = false): List<ByteArray> { val n = (img.height + ROWS - 1) / ROWS
        return java.util.stream.IntStream.range(0, n).parallel().mapToObj { deflate(rows(img, it * ROWS, minOf(ROWS, img.height - it * ROWS), press, d, deep, flat)) }.toArray().map { it as ByteArray } }

    fun tiff(d: Doc, img: Bitmap, press: Press?, out: OutputStream, deep: Array<Tile?>? = null, author: String = "") {
        val fine = deep != null && press == null; val bits = if (fine) 16 else 8
        val icc = press?.profile?.icc ?: Gamut.icc(d.space.p3); val st = strips(img, press, d, if (fine) deep else null)
        class Tag(val id: Int, val type: Int, val n: Int, val v: ByteArray)
        fun le(n: Int, f: ByteBuffer.() -> Unit) = ByteBuffer.allocate(n).order(ByteOrder.LITTLE_ENDIAN).apply(f).array()
        fun sh(id: Int, vararg v: Int) = Tag(id, 3, v.size, le(v.size * 2) { v.forEach { putShort(it.toShort()) } })
        fun int(id: Int, v: List<Int>) = Tag(id, 4, v.size, le(v.size * 4) { v.forEach { putInt(it) } })
        fun rat(id: Int, v: Int) = Tag(id, 5, 1, le(8) { putInt(v); putInt(1) })
        fun tags(offs: List<Int>) = listOfNotNull(int(256, listOf(img.width)), int(257, listOf(img.height)), sh(258, bits, bits, bits, bits), sh(259, 8), sh(262, if (press != null) 5 else 2), int(273, offs), sh(277, 4), int(278, listOf(ROWS)), int(279, st.map { it.size }),
            rat(282, d.dpi), rat(283, d.dpi), sh(284, 1), sh(296, 2), if (author.isBlank()) null else Credit.artist(author).let { Tag(315, 2, it.size, it) }, if (press != null) sh(332, 1) else null, if (press == null) sh(338, 1) else null, Tag(34675, 7, icc.size, icc))
        fun pad(n: Int) = n + n % 2
        val t0 = tags(st.map { 0 }); val head = 8 + 2 + t0.size * 12 + 4; var p = head + t0.sumOf { if (it.v.size > 4) pad(it.v.size) else 0 }
        val tags = tags(st.map { s -> p.also { p += pad(s.size) } })
        out.write(le(8) { put('I'.code.toByte()); put('I'.code.toByte()); putShort(42); putInt(8) })
        var ext = head
        out.write(le(head - 8) { putShort(tags.size.toShort()); for (t in tags) { putShort(t.id.toShort()); putShort(t.type.toShort()); putInt(t.n); if (t.v.size > 4) { putInt(ext); ext += pad(t.v.size) } else put(t.v.copyOf(4)) }; putInt(0) })
        for (t in tags) if (t.v.size > 4) { out.write(t.v); if (t.v.size % 2 != 0) out.write(0) }
        for (s in st) { out.write(s); if (s.size % 2 != 0) out.write(0) }
    }

    /** Un PDF scritto una pagina alla volta: in memoria c'è solo quella in corso. Con [press] i pixel sono in inchiostri. */
    class Book(private val out: OutputStream, private val press: Press?, p3: Boolean, private val dpi: Int, author: String = "", private val quality: PdfQuality = PdfQuality.BEST) { private val pos = ArrayList<Int>(); private var at = 0; private val pages = ArrayList<Int>(); private var info = 0
        private fun n(v: Float) = "%.4f".format(java.util.Locale.ROOT, v)
        private fun raw(b: ByteArray) { out.write(b); at += b.size }
        private fun txt(s: String) = raw(s.toByteArray(Charsets.ISO_8859_1))
        private fun obj(id: Int, dict: String, stream: ByteArray? = null) { while (pos.size < id) pos += 0; pos[id - 1] = at; txt("$id 0 obj\n"); if (stream == null) txt("<< $dict >>") else { txt("<< $dict /Length ${stream.size} >>\nstream\n"); raw(stream); txt("\nendstream") }; txt("\nendobj\n") }
        init { txt("%PDF-1.5\n%\u00e2\u00e3\u00cf\u00d3\n"); obj(1, "/Type /Catalog /Pages 2 0 R"); obj(3, if (press != null) "/N 4 /Alternate /DeviceCMYK" else "/N 3 /Alternate /DeviceRGB", press?.profile?.icc ?: Gamut.icc(p3)); if (author.isNotBlank()) { info = 4; obj(4, "/Author <FEFF${author.toByteArray(Charsets.UTF_16BE).joinToString("") { "%02X".format(it) }}> /Creator (ProDraw)") } }

        fun page(img: Bitmap, dpi: Int = this.dpi) { val k = 72f / dpi
            // Gli inchiostri restano sempre senza perdite: il JPEG di Android sa solo RGB.
            if (quality.jpeg != null && press == null) { val me = pos.size + 1; pages += me; val s = ByteArrayOutputStream().also { o -> val b = Export.onWhite(img); b.compress(Bitmap.CompressFormat.JPEG, quality.jpeg, o); b.recycle() }.toByteArray()
                obj(me, "/Type /Page /Parent 2 0 R /MediaBox [0 0 ${n(img.width * k)} ${n(img.height * k)}] /Contents ${me + 1} 0 R /Resources << /XObject << /I0 ${me + 2} 0 R >> >>"); obj(me + 1, "", "q ${n(img.width * k)} 0 0 ${n(img.height * k)} 0 0 cm /I0 Do Q".toByteArray())
                obj(me + 2, "/Type /XObject /Subtype /Image /Width ${img.width} /Height ${img.height} /BitsPerComponent 8 /ColorSpace [/ICCBased 3 0 R] /Filter /DCTDecode", s); return }
            // Una striscia per immagine: ogni XObject resta piccolo e si comprime in parallelo.
            val st = strips(img, press, flat = true); val me = pos.size + 1; pages += me; val w = img.width; val h = img.height; fun tall(i: Int) = minOf(ROWS, h - i * ROWS)
            obj(me, "/Type /Page /Parent 2 0 R /MediaBox [0 0 ${n(w * k)} ${n(h * k)}] /Contents ${me + 1} 0 R /Resources << /XObject << ${st.indices.joinToString(" ") { "/I$it ${me + 2 + it} 0 R" }} >> >>")
            obj(me + 1, "", st.indices.joinToString("\n") { i -> "q ${n(w * k)} 0 0 ${n(tall(i) * k)} 0 ${n((h - i * ROWS - tall(i)) * k)} cm /I$i Do Q" }.toByteArray())
            st.forEachIndexed { i, s -> obj(me + 2 + i, "/Type /XObject /Subtype /Image /Width $w /Height ${tall(i)} /BitsPerComponent 8 /ColorSpace [/ICCBased 3 0 R] /Filter /FlateDecode", s) } }

        fun finish() { check(pages.isNotEmpty()) { tr("nessuna pagina") }; obj(2, "/Type /Pages /Kids [${pages.joinToString(" ") { "$it 0 R" }}] /Count ${pages.size}")
            val x = at; txt("xref\n0 ${pos.size + 1}\n0000000000 65535 f \n"); pos.forEach { txt("%010d 00000 n \n".format(java.util.Locale.ROOT, it)) }
            txt("trailer\n<< /Size ${pos.size + 1} /Root 1 0 R${if (info > 0) " /Info $info 0 R" else ""} >>\nstartxref\n$x\n%%EOF\n"); out.flush() }
    }
}
