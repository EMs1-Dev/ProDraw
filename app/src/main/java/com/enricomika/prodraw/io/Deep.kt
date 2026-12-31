package com.enricomika.prodraw.io

import com.enricomika.prodraw.tr
import com.enricomika.prodraw.engine.Doc
import com.enricomika.prodraw.engine.Gamut
import com.enricomika.prodraw.engine.Half
import com.enricomika.prodraw.engine.TILE
import com.enricomika.prodraw.engine.Tile
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.OutputStream
import java.util.zip.CRC32
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream

/** Lettura per righe dei riquadri a 16 bit e scrittura in PNG: le bitmap di sistema fermerebbero tutto a 8 bit. */
object Deep {
    /** Chiama [f] per ogni riga, dall'alto, con i valori RGBA premoltiplicati 0..1. [mask] è una maschera da applicare. */
    fun rows(d: Doc, t: Array<Tile?>, mask: Array<Tile?>? = null, from: Int = 0, to: Int = d.h, f: (Int, FloatArray) -> Unit) {
        val row = FloatArray(d.w * 4); var band = -1; var raw = emptyArray<ByteArray?>(); var mk = emptyArray<ByteArray?>()
        for (y in from until to) { val ty = y / TILE
            if (ty != band) { band = ty; raw = Array(d.cols) { t[ty * d.cols + it]?.raw() }; if (mask != null) mk = Array(d.cols) { mask[ty * d.cols + it]?.raw() } }
            for (tx in 0 until d.cols) { val r = d.tileRect(ty * d.cols + tx); val b = raw[tx]; val m = if (mask != null) mk[tx] else null
                if (b == null || mask != null && m == null) { row.fill(0f, r.l * 4, r.r * 4); continue }
                val o = (y - r.t) * r.w
                for (x in 0 until r.w) { val k = if (m == null) 1f else (m[o + x].toInt() and 255) / 255f; for (c in 0..3) row[(r.l + x) * 4 + c] = Half.get(b, ((o + x) * 4 + c) * 2) * k } }
            f(y, row) }
    }

    fun png(d: Doc, t: Array<Tile?>, out: OutputStream, mask: Array<Tile?>? = null) {
        val o = DataOutputStream(out)
        fun chunk(type: String, b: ByteArray, n: Int = b.size) { val k = type.toByteArray(Charsets.ISO_8859_1); val c = CRC32(); c.update(k); c.update(b, 0, n); o.writeInt(n); o.write(k); o.write(b, 0, n); o.writeInt(c.value.toInt()) }
        fun bytes(f: DataOutputStream.() -> Unit) = ByteArrayOutputStream().also { DataOutputStream(it).f() }.toByteArray()
        o.write(byteArrayOf(-119, 80, 78, 71, 13, 10, 26, 10)); chunk("IHDR", bytes { writeInt(d.w); writeInt(d.h); writeByte(16); writeByte(6); writeByte(0); writeByte(0); writeByte(0) })
        if (d.space.p3) chunk("iCCP", bytes { writeBytes(tr("Display P3")); writeByte(0); writeByte(0); write(ByteArrayOutputStream().also { z -> DeflaterOutputStream(z).use { it.write(Gamut.icc(true)) } }.toByteArray()) }) else chunk("sRGB", byteArrayOf(0))
        chunk("pHYs", bytes { val m = Math.round(d.dpi / .0254).toInt(); writeInt(m); writeInt(m); writeByte(1) })
        val idat = object : OutputStream() { val buf = ByteArray(1 shl 16); var n = 0; fun push() { if (n > 0) chunk("IDAT", buf, n); n = 0 }
            override fun write(b: Int) { buf[n++] = b.toByte(); if (n == buf.size) push() }
            override fun write(b: ByteArray, off: Int, len: Int) { var i = off; var l = len; while (l > 0) { val k = minOf(l, buf.size - n); System.arraycopy(b, i, buf, n, k); n += k; i += k; l -= k; if (n == buf.size) push() } } }
        val df = Deflater(5); val z = DeflaterOutputStream(idat, df, 1 shl 15); val cur = ByteArray(d.w * 8); val line = ByteArray(d.w * 8 + 1); line[0] = 1
        rows(d, t, mask) { _, v ->
            for (x in 0 until d.w) { val a = v[x * 4 + 3]; for (c in 0..3) { val q = if (c == 3) a else if (a > 0f) v[x * 4 + c] / a else 0f; val k = (q * 65535f + .5f).toInt().coerceIn(0, 65535); cur[x * 8 + c * 2] = (k ushr 8).toByte(); cur[x * 8 + c * 2 + 1] = k.toByte() } }
            for (i in cur.indices) line[i + 1] = (cur[i] - if (i >= 8) cur[i - 8] else 0).toByte() // differenza dal pixel a sinistra
            z.write(line) }
        z.finish(); df.end(); idat.push(); chunk("IEND", ByteArray(0)); o.flush()
    }
}
