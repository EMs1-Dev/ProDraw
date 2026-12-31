package com.enricomika.prodraw.io

import com.enricomika.prodraw.tr
import android.graphics.Bitmap
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.io.OutputStream
import java.util.zip.CRC32
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Qualcosa che riceve fotogrammi tutti della stessa misura. [ticks]: per quanti scatti dell'orologio resta. */
interface MotionWriter : AutoCloseable { fun add(b: Bitmap, ticks: Int = 1); fun finish() }

internal fun Bitmap.argb() = IntArray(width * height).also { getPixels(it, 0, width, 0, 0, width, height) }

/**
 * GIF animata: 255 colori scelti per ogni fotogramma, con diffusione dell'errore quando non bastano. Con [spool] la tavolozza è una sola per tutti:
 * i fotogrammi aspettano lì, compressi, finché non si sono visti tutti i colori. Sotto [solid] di opacità un punto è trasparente.
 */
class Gif(private val o: OutputStream, private val fps: Int, private val repeat: Boolean, private val dither: Boolean = true, private val spool: File? = null, private val solid: Int = 128) : MotionWriter {
    private val tally = if (spool != null) Palettes.Tally() else null; private var pal: Palettes.Pick? = null
    private val wait by lazy { DataOutputStream(DeflaterOutputStream(spool!!.outputStream().buffered(), Deflater(Deflater.BEST_SPEED))) }; private var kept = 0
    private var w = 0; private var h = 0; private var time = 0
    private var last: IntArray? = null
    private fun short(v: Int) { o.write(v and 255); o.write(v shr 8 and 255) }

    override fun add(b: Bitmap, ticks: Int) { val px = b.argb(); for (i in px.indices) px[i] = if (px[i] ushr 24 < solid) 0 else px[i] or (255 shl 24)
        if (tally == null) return put(px, b.width, b.height, ticks)
        tally.add(px); val raw = java.nio.ByteBuffer.allocate(px.size * 4); raw.asIntBuffer().put(px); wait.writeInt(b.width); wait.writeInt(b.height); wait.writeInt(ticks); wait.write(raw.array()); kept++ }
    private fun colors(p: IntArray) { for (i in 0..255) { val c = p.getOrElse(i) { 0 }; o.write(c shr 16 and 255); o.write(c shr 8 and 255); o.write(c and 255) } }

    private fun put(px: IntArray, bw: Int, bh: Int, ticks: Int) {
        if (w == 0) { w = bw; h = bh; o.write("GIF89a".toByteArray()); short(w); short(h); o.write(if (pal != null) 0xF7 else 0x70); o.write(0); o.write(0); pal?.let { colors(it.pal) }
            if (repeat) { o.write(byteArrayOf(0x21, -1, 11)); o.write("NETSCAPE2.0".toByteArray()); o.write(byteArrayOf(3, 1, 0, 0, 0)) } }
        // I centesimi di secondo non dividono bene tutti i ritmi: si arrotonda il totale, non ogni fotogramma.
        val t0 = Math.round(time * 100f / fps); time += ticks; val delay = max(2, Math.round(time * 100f / fps) - t0)
        val clear = px.any { it ushr 24 < 128 }; val prev = last
        // Senza trasparenze basta la parte cambiata rispetto al fotogramma prima.
        var l = 0; var t = 0; var r = w; var m = h
        if (!clear && prev != null) { l = w; t = h; r = 0; m = 0; for (y in 0 until h) for (x in 0 until w) if (px[y * w + x] != prev[y * w + x]) { if (x < l) l = x; if (x >= r) r = x + 1; if (y < t) t = y; if (y >= m) m = y + 1 }; if (r <= l) { l = 0; t = 0; r = 1; m = 1 } }
        val iw = r - l; val ih = m - t; val sub = if (iw == w && ih == h) px else IntArray(iw * ih) { px[(t + it / iw) * w + l + it % iw] }
        val (own, idx) = pal?.let { null to it.index(sub, iw, dither) } ?: Palettes.quantize(sub, iw, ih, dither)
        o.write(byteArrayOf(0x21, -7, 4)); o.write(if (clear) 2 shl 2 or 1 else 1 shl 2); short(delay); o.write(255); o.write(0)
        o.write(0x2C); short(l); short(t); short(iw); short(ih); if (own != null) { o.write(0x87); colors(own) } else o.write(0)
        lzw(idx); last = if (clear) null else px
    }

    private fun lzw(d: ByteArray) {
        o.write(8); val block = ByteArray(256); var bn = 0; var acc = 0; var bits = 0
        fun flush() { if (bn > 0) { o.write(bn); o.write(block, 0, bn); bn = 0 } }
        fun out(code: Int, size: Int) { acc = acc or (code shl bits); bits += size; while (bits >= 8) { block[bn++] = acc.toByte(); if (bn == 255) flush(); acc = acc ushr 8; bits -= 8 } }
        val table = IntArray(1 shl 14); val value = ShortArray(1 shl 14); var next = 258; var size = 9
        out(256, 9); var cur = d[0].toInt() and 255
        for (i in 1 until d.size) { val k = d[i].toInt() and 255; val key = (cur shl 8 or k) + 1; var s = (key * -0x61c88647) ushr 18
            while (table[s] != 0 && table[s] != key) s = (s + 1) and 16383
            if (table[s] == key) { cur = value[s].toInt(); continue }
            out(cur, size)
            if (next == 4096) { out(256, size); table.fill(0); next = 258; size = 9 } else { table[s] = key; value[s] = next.toShort(); if (next == 1 shl size) size++; next++ }
            cur = k }
        out(cur, size); if (next == 1 shl size && size < 12) size++ // il lettore aggiunge comunque una voce prima di leggere la fine
        out(257, size); if (bits > 0) out(0, 8 - bits); flush(); o.write(0)
    }

    override fun finish() { if (tally != null && kept > 0) { wait.close(); pal = tally.pick()
            java.io.DataInputStream(java.util.zip.InflaterInputStream(spool!!.inputStream().buffered())).use { i -> repeat(kept) { val bw = i.readInt(); val bh = i.readInt(); val t = i.readInt(); val raw = ByteArray(bw * bh * 4); i.readFully(raw); val px = IntArray(bw * bh); java.nio.ByteBuffer.wrap(raw).asIntBuffer().get(px); put(px, bw, bh, t) } } }
        o.write(0x3B); o.flush() }
    override fun close() { o.close(); if (kept > 0) runCatching { wait.close() }; spool?.delete() }
}

/** Riduzione a 255 colori (il 256° è il trasparente) con il taglio mediano. */
object Palettes {
    private class Box(val cells: IntArray, val from: Int, val to: Int, count: IntArray) {
        var axis = 0; var span = 0; var n = 0L
        init { val lo = intArrayOf(31, 31, 31); val hi = IntArray(3); for (i in from until to) { val c = cells[i]; n += count[c]; for (k in 0..2) { val v = c shr (10 - 5 * k) and 31; if (v < lo[k]) lo[k] = v; if (v > hi[k]) hi[k] = v } }
            for (k in 0..2) { val s = (hi[k] - lo[k]) * intArrayOf(3, 4, 2)[k]; if (s > span) { span = s; axis = k } } }
        val score get() = if (span == 0) 0.0 else span * Math.sqrt(n.toDouble())
    }

    private fun cell(r: Int, g: Int, b: Int) = (r shr 3 shl 10) or (g shr 3 shl 5) or (b shr 3)

    /** I colori visti finora, anche in più immagini. */
    class Tally { private val exact = LinkedHashMap<Int, Int>(); private val count = IntArray(32768); private val sr = LongArray(32768); private val sg = LongArray(32768); private val sb = LongArray(32768)
        fun add(px: IntArray) {
            if (exact.size <= 255) for (c in px) if (c ushr 24 >= 128 && (c and 0xFFFFFF) !in exact) { exact[c and 0xFFFFFF] = exact.size; if (exact.size > 255) break }
            for (c in px) if (c ushr 24 >= 128) { val r = c shr 16 and 255; val g = c shr 8 and 255; val b = c and 255; val k = cell(r, g, b); count[k]++; sr[k] += r.toLong(); sg[k] += g.toLong(); sb[k] += b.toLong() } }

        /** Pochi colori si tengono esatti; se sono troppi si scelgono i 255 che li raccontano meglio. */
        fun pick(): Pick { if (exact.size <= 255) return Pick(exact.keys.toIntArray(), exact)
            val cells = (0 until 32768).filter { count[it] > 0 }.toIntArray(); val boxes = java.util.PriorityQueue<Box>(256) { a, b -> b.score.compareTo(a.score) }; boxes += Box(cells, 0, cells.size, count)
            while (boxes.size < 255) { val b = boxes.poll()!!; if (b.span == 0) { boxes += b; break }
                val s = cells.slice(b.from until b.to).sortedBy { it shr (10 - 5 * b.axis) and 31 }; s.forEachIndexed { i, v -> cells[b.from + i] = v }
                var acc = 0L; var cut = b.from; while (cut < b.to - 1) { acc += count[cells[cut]]; cut++; if (acc * 2 >= b.n) break }
                boxes += Box(cells, b.from, cut, count); boxes += Box(cells, cut, b.to, count) }
            val list = boxes.toList(); return Pick(IntArray(list.size) { i -> val b = list[i]; var r = 0L; var g = 0L; var u = 0L; for (k in b.from until b.to) { r += sr[cells[k]]; g += sg[cells[k]]; u += sb[cells[k]] }; ((r / b.n).toInt() shl 16) or ((g / b.n).toInt() shl 8) or (u / b.n).toInt() }, null) }
    }

    /** Una tavolozza e il modo di tradurci dentro un'immagine; il 255 è il trasparente. */
    class Pick(val pal: IntArray, private val exact: Map<Int, Int>?) { private val near = ShortArray(32768) { -1 }
        private fun find(k: Int): Int { if (near[k] >= 0) return near[k].toInt(); val r = (k shr 10 and 31) * 8 + 4; val g = (k shr 5 and 31) * 8 + 4; val b = (k and 31) * 8 + 4; var best = 0; var bd = Int.MAX_VALUE
            for (i in pal.indices) { val p = pal[i]; val dr = (p shr 16 and 255) - r; val dg = (p shr 8 and 255) - g; val db = (p and 255) - b; val d = dr * dr * 3 + dg * dg * 4 + db * db * 2; if (d < bd) { bd = d; best = i } }; near[k] = best.toShort(); return best }

        fun index(px: IntArray, w: Int, dither: Boolean): ByteArray { if (exact != null) return ByteArray(px.size) { val c = px[it]; if (c ushr 24 < 128) -1 else exact.getValue(c and 0xFFFFFF).toByte() }
            val idx = ByteArray(px.size); var e0 = IntArray((w + 2) * 3); var e1 = IntArray((w + 2) * 3)
            for (y in 0 until px.size / w) { for (x in 0 until w) { val i = y * w + x; val c = px[i]; if (c ushr 24 < 128) { idx[i] = -1; continue }; val q = (x + 1) * 3
                    val r = ((c shr 16 and 255) + e0[q] / 16).coerceIn(0, 255); val g = ((c shr 8 and 255) + e0[q + 1] / 16).coerceIn(0, 255); val b = ((c and 255) + e0[q + 2] / 16).coerceIn(0, 255); val n = find(cell(r, g, b)); idx[i] = n.toByte(); if (!dither) continue; val p = pal[n]
                    for (k in 0..2) { val d = when (k) { 0 -> r - (p shr 16 and 255); 1 -> g - (p shr 8 and 255); else -> b - (p and 255) }; e0[q + 3 + k] += d * 7; e1[q - 3 + k] += d * 3; e1[q + k] += d * 5; e1[q + 3 + k] += d } }
                val t = e0; e0 = e1; e1 = t; e1.fill(0) }
            return idx }
    }

    /** Con [dither] i colori che mancano si imitano mescolando puntini di quelli vicini; senza, le zone restano piatte. */
    fun quantize(px: IntArray, w: Int, h: Int, dither: Boolean = true): Pair<IntArray, ByteArray> { val p = Tally().apply { add(px) }.pick(); return p.pal to p.index(px, w, dither) }
}

/** PNG animato: colori pieni e trasparenza sfumata. Il numero di fotogrammi va detto subito. */
class Apng(out: OutputStream, private val frames: Int, private val fps: Int, private val repeat: Boolean) : MotionWriter {
    private val o = DataOutputStream(out); private var seq = 0; private var first = true
    private fun chunk(type: String, b: ByteArray) { val k = type.toByteArray(Charsets.ISO_8859_1); val c = CRC32(); c.update(k); c.update(b); o.writeInt(b.size); o.write(k); o.write(b); o.writeInt(c.value.toInt()) }
    private fun bytes(f: DataOutputStream.() -> Unit) = ByteArrayOutputStream().also { DataOutputStream(it).f() }.toByteArray()

    override fun add(b: Bitmap, ticks: Int) { val w = b.width; val h = b.height; val px = b.argb()
        if (first) { o.write(byteArrayOf(-119, 80, 78, 71, 13, 10, 26, 10)); chunk("IHDR", bytes { writeInt(w); writeInt(h); writeByte(8); writeByte(6); writeByte(0); writeByte(0); writeByte(0) }); chunk("sRGB", byteArrayOf(0)); chunk("acTL", bytes { writeInt(frames); writeInt(if (repeat) 0 else 1) }) }
        chunk("fcTL", bytes { writeInt(seq++); writeInt(w); writeInt(h); writeInt(0); writeInt(0); writeShort(ticks); writeShort(fps); writeByte(0); writeByte(0) })
        val z = ByteArrayOutputStream(); val df = Deflater(6); val d = DeflaterOutputStream(z, df, 1 shl 15); var up = ByteArray(w * 4); var cur = ByteArray(w * 4); val line = ByteArray(w * 4 + 1)
        for (y in 0 until h) { for (x in 0 until w) { val c = px[y * w + x]; cur[x * 4] = (c shr 16).toByte(); cur[x * 4 + 1] = (c shr 8).toByte(); cur[x * 4 + 2] = c.toByte(); cur[x * 4 + 3] = (c ushr 24).toByte() }
            // Il filtro che lascia le differenze più piccole comprime meglio.
            var s = 0L; var u = 0L; for (i in cur.indices) { s += abs((cur[i] - if (i >= 4) cur[i - 4] else 0).toByte().toInt()); u += abs((cur[i] - up[i]).toByte().toInt()) }
            line[0] = if (s < u) 1 else 2; if (s < u) for (i in cur.indices) line[i + 1] = (cur[i] - if (i >= 4) cur[i - 4] else 0).toByte() else for (i in cur.indices) line[i + 1] = (cur[i] - up[i]).toByte()
            d.write(line); val t = up; up = cur; cur = t }
        d.finish(); df.end(); val data = z.toByteArray(); if (first) chunk("IDAT", data) else chunk("fdAT", bytes { writeInt(seq++); write(data) }); first = false }

    override fun finish() { chunk("IEND", ByteArray(0)); o.flush() }
    override fun close() = o.close()
}

/** Un PNG per fotogramma, numerati, in un archivio. */
class FrameZip(out: OutputStream, private val name: String = "") : MotionWriter {
    private val z = ZipOutputStream(out).apply { setLevel(1) }; private var n = 0
    override fun add(b: Bitmap, ticks: Int) = repeat(ticks) { z.putNextEntry(ZipEntry((if (name.isEmpty()) "" else "$name ") + "%04d.png".format(++n))); b.compress(Bitmap.CompressFormat.PNG, 100, z); z.closeEntry() }
    override fun finish() { z.finish(); z.flush() }
    override fun close() = z.close()
}

/** Un'immagine nei colori dei video. [old]: con i coefficienti dei video vecchi (BT.601). */
class Yuv(private val w: Int, private val h: Int, private val old: Boolean = false) { private val y8 = ByteArray(w * h); private val u8 = ByteArray(w * h / 4); private val v8 = ByteArray(w * h / 4)

    fun load(p: IntArray) { val c0 = if (old) intArrayOf(16829, 33039, 6416, -9714, -19070, 28784, 28784, -24103, -4681) else intArrayOf(11966, 40254, 4064, -6596, -22189, 28784, 28784, -26145, -2639); val t = min(4, Runtime.getRuntime().availableProcessors()); val rows = (h / 2 + t - 1) / t
        java.util.stream.IntStream.range(0, t).parallel().forEach { k -> for (j in k * rows until min(h / 2, (k + 1) * rows)) for (i in 0 until w / 2) { var rs = 0; var gs = 0; var bs = 0
            for (q in 0..3) { val at = (j * 2 + (q shr 1)) * w + i * 2 + (q and 1); val c = p[at]; val r = c shr 16 and 255; val g = c shr 8 and 255; val b = c and 255; rs += r; gs += g; bs += b; y8[at] = (16 + (r * c0[0] + g * c0[1] + b * c0[2] + 32768 shr 16)).toByte() }
            u8[j * (w / 2) + i] = (128 + (rs * c0[3] + gs * c0[4] + bs * c0[5] + 131072 shr 18)).toByte(); v8[j * (w / 2) + i] = (128 + (rs * c0[6] + gs * c0[7] + bs * c0[8] + 131072 shr 18)).toByte() } } }

    /** La trasparenza come immagine in grigio, su tutta la scala da 0 a 255. */
    fun alpha(p: IntArray) { for (i in y8.indices) y8[i] = (p[i] ushr 24).toByte(); u8.fill(-128); v8.fill(-128) }

    fun fill(img: android.media.Image) { for ((k, src) in listOf(y8, u8, v8).withIndex()) { val p = img.planes[k]; val pw = if (k == 0) w else w / 2; val ph = if (k == 0) h else h / 2; val bb = p.buffer; val base = bb.position()
        if (p.pixelStride == 1) for (j in 0 until ph) { bb.position(base + j * p.rowStride); bb.put(src, j * pw, pw) }
        else { val st = p.pixelStride; val row = ByteArray((pw - 1) * st + 1) // una riga alla volta: i byte in mezzo sono dell'altro colore e restano com'erano
            for (j in 0 until ph) { val o = base + j * p.rowStride; bb.position(o); bb.get(row); var i = j * pw; var x = 0; while (x < row.size) { row[x] = src[i++]; x += st }; bb.position(o); bb.put(row) } } } }
}

/** Quanto pesa un video: moltiplica i dati al secondo. */
enum class FilmQuality(val raw: String, val k: Float) { LIGHT("Leggera", .4f), GOOD("Buona", 1f), BEST("Massima", 2.5f);
    val label get() = tr(raw) }

/** Video H.264 o, con [light], HEVC: metà dei dati a parità di resa, ma non si apre ovunque. Usa il codificatore del dispositivo; se non sa fare HEVC di questa misura si torna a H.264, e [light] diventa falso. I pixel arrivano come YUV: niente superfici, quindi funziona da qualsiasi thread. */
class Mp4(file: File, private val fps: Int, private val quality: FilmQuality = FilmQuality.GOOD, light: Boolean = false) : MotionWriter {
    var light = light; private set
    private val mux = MediaMuxer(file.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4); private var codec: MediaCodec? = null
    private var w = 0; private var h = 0; private var track = -1; private var n = 0L; private var done = false
    private val info = MediaCodec.BufferInfo(); private lateinit var yuv: Yuv

    override fun add(b: Bitmap, ticks: Int) {
        val c = codec ?: start(b.width, b.height); yuv.load(if (b.width == w && b.height == h) b.argb() else { val s = Bitmap.createScaledBitmap(b, w, h, true); s.argb().also { if (s !== b) s.recycle() } })
        repeat(ticks) { var i: Int; do { drain(c); i = c.dequeueInputBuffer(20_000) } while (i < 0); yuv.fill(c.getInputImage(i)!!); c.queueInputBuffer(i, 0, w * h * 3 / 2, n++ * 1_000_000 / fps, 0) }
    }

    private fun start(bw: Int, bh: Int): MediaCodec {
        // Misure pari, e più piccole se il codificatore non arriva a tanto.
        for (hevc in if (light) listOf(true, false) else listOf(false)) for (k in if (hevc) floatArrayOf(1f) else floatArrayOf(1f, .75f, .5f, .35f, .25f)) { w = max(16, (bw * k).toInt() / 16 * 16).let { x -> if (k == 1f) max(16, bw / 2 * 2) else x }; h = max(16, Math.round(w.toFloat() * bh / bw) / 2 * 2)
            // Se la qualità massima è troppo per il codificatore, meglio scendere di qualità che di misura.
            for (exact in listOf(true, false)) for (q in setOf(quality.k, min(1f, quality.k))) { if (!exact) { w = w / 16 * 16; h = h / 16 * 16 }
                val f = MediaFormat.createVideoFormat(if (hevc) MediaFormat.MIMETYPE_VIDEO_HEVC else MediaFormat.MIMETYPE_VIDEO_AVC, w, h).apply { setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible); setInteger(MediaFormat.KEY_BIT_RATE, (min(24_000_000L, max(2_000_000L, w.toLong() * h * fps / 7)) * q * (if (hevc) .5f else 1f)).toInt())
                    setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1); setInteger(MediaFormat.KEY_COLOR_STANDARD, MediaFormat.COLOR_STANDARD_BT709); setInteger(MediaFormat.KEY_COLOR_RANGE, MediaFormat.COLOR_RANGE_LIMITED); setInteger(MediaFormat.KEY_COLOR_TRANSFER, MediaFormat.COLOR_TRANSFER_SDR_VIDEO) }
                // Il ritmo non può far parte della ricerca del codificatore: si imposta dopo.
                val name = MediaCodecList(MediaCodecList.REGULAR_CODECS).findEncoderForFormat(f) ?: continue; f.setInteger(MediaFormat.KEY_FRAME_RATE, fps)
                val c = MediaCodec.createByCodecName(name); if (runCatching { c.configure(f, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE); c.start() }.isFailure) { c.release(); continue }
                yuv = Yuv(w, h); codec = c; light = hevc; return c } }
        error(tr("Questo dispositivo non sa creare video")) }

    private fun drain(c: MediaCodec, wait: Long = 0): Boolean { while (true) { val i = c.dequeueOutputBuffer(info, wait)
        if (i == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) { track = mux.addTrack(c.outputFormat); mux.start() } else if (i < 0) return false
        else { if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0 && info.size > 0) mux.writeSampleData(track, c.getOutputBuffer(i)!!, info); c.releaseOutputBuffer(i, false); if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return true } } }

    override fun finish() { val c = codec ?: error(tr("Nessun fotogramma")); var i: Int; do { drain(c); i = c.dequeueInputBuffer(20_000) } while (i < 0); c.queueInputBuffer(i, 0, 0, n * 1_000_000 / fps, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
        val t0 = System.nanoTime(); while (!drain(c, 20_000)) check(System.nanoTime() - t0 < 20_000_000_000) { tr("Il codificatore non risponde") }; mux.stop(); done = true }
    override fun close() { codec?.let { runCatching { it.stop() }; it.release() }; codec = null; runCatching { mux.release() } }

    companion object { /** Il dispositivo ha un codificatore HEVC? */ val hasLight by lazy { runCatching { MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.any { c -> c.isEncoder && c.supportedTypes.any { it.equals(MediaFormat.MIMETYPE_VIDEO_HEVC, true) } } }.getOrDefault(false) } }
}
