package com.enricomika.prodraw.io

import android.graphics.Bitmap
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat
import android.os.Bundle
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import kotlin.math.max
import kotlin.math.min

/**
 * Video WebM con lo sfondo trasparente. Android non sa scriverne: si comprimono due filmati, i colori e la trasparenza,
 * e li si mette insieme nel contenitore come vuole il formato (la trasparenza viaggia accanto a ogni fotogramma).
 */
class WebM(private val file: File, private val fps: Int) : MotionWriter {
    private class Packet(val us: Long, val key: Boolean, val data: ByteArray)
    /** Uno dei due codificatori. */
    private class Encoder(val c: MediaCodec) { val out = ArrayDeque<Packet>(); private val info = MediaCodec.BufferInfo()
        fun put(us: Long, sync: Boolean, fill: (android.media.Image) -> Unit, n: Int) { var i: Int; do { drain(); i = c.dequeueInputBuffer(20_000) } while (i < 0); if (sync) c.setParameters(Bundle().apply { putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0) }); fill(c.getInputImage(i)!!); c.queueInputBuffer(i, 0, n, us, 0) }
        fun drain(wait: Long = 0): Boolean { while (true) { val i = c.dequeueOutputBuffer(info, wait); if (i == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) continue; if (i < 0) return false
            if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0 && info.size > 0) { val b = c.getOutputBuffer(i)!!; b.position(info.offset); b.limit(info.offset + info.size); out += Packet(info.presentationTimeUs, info.flags and MediaCodec.BUFFER_FLAG_KEY_FRAME != 0, ByteArray(info.size).also { b.get(it) }) }
            c.releaseOutputBuffer(i, false); if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return true } }
        fun end(us: Long) { var i: Int; do { drain(); i = c.dequeueInputBuffer(20_000) } while (i < 0); c.queueInputBuffer(i, 0, 0, us, MediaCodec.BUFFER_FLAG_END_OF_STREAM); val t0 = System.nanoTime(); while (!drain(20_000)) check(System.nanoTime() - t0 < 20_000_000_000) { com.enricomika.prodraw.tr("Il codificatore non risponde") } }
        fun release() { runCatching { c.stop() }; c.release() } }

    private var color: Encoder? = null; private var alpha: Encoder? = null; private var w = 0; private var h = 0; private var n = 0L; private lateinit var yuv: Yuv; private lateinit var veil: Yuv
    private val f = RandomAccessFile(file, "rw").apply { setLength(0) }
    private var vp9 = true

    override fun add(b: Bitmap, ticks: Int) { if (color == null) start(b.width, b.height)
        val px = if (b.width == w && b.height == h) b.argb() else { val s = Bitmap.createScaledBitmap(b, w, h, true); s.argb().also { if (s !== b) s.recycle() } }
        veil.alpha(px); bleed(px, w, h); yuv.load(px)
        repeat(ticks) { val us = n * 1_000_000 / fps; val key = n % (fps * 2) == 0L; color!!.put(us, key, yuv::fill, w * h * 3 / 2); alpha!!.put(us, key, veil::fill, w * h * 3 / 2); n++; pair() } }

    private fun start(bw: Int, bh: Int) {
        for (k in floatArrayOf(1f, .75f, .5f, .35f, .25f)) for (mime in listOf(MediaFormat.MIMETYPE_VIDEO_VP9, MediaFormat.MIMETYPE_VIDEO_VP8)) { w = max(16, (bw * k).toInt() / 2 * 2); h = max(16, (bh * k).toInt() / 2 * 2)
            fun make(rate: Long): Encoder? { val m = MediaFormat.createVideoFormat(mime, w, h).apply { setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible); setInteger(MediaFormat.KEY_BIT_RATE, rate.coerceIn(500_000, 20_000_000).toInt()); setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2) }
                val name = MediaCodecList(MediaCodecList.REGULAR_CODECS).findEncoderForFormat(m) ?: return null; m.setInteger(MediaFormat.KEY_FRAME_RATE, fps); val c = MediaCodec.createByCodecName(name)
                return if (runCatching { c.configure(m, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE); c.start() }.isFailure) { c.release(); null } else Encoder(c) }
            val area = w.toLong() * h * fps; val a = make(area / 7) ?: continue; val b = make(area / 12); if (b == null) { a.release(); continue }
            color = a; alpha = b; vp9 = mime == MediaFormat.MIMETYPE_VIDEO_VP9; yuv = Yuv(w, h, true); veil = Yuv(w, h); head(); return }
        error(com.enricomika.prodraw.tr("Questo dispositivo non sa creare video WebM")) }

    /** Mette insieme i fotogrammi pronti da entrambe le parti. */
    private fun pair() { val a = color!!.out; val b = alpha!!.out
        while (a.isNotEmpty() && b.isNotEmpty()) { val x = a.first(); val y = b.first(); if (x.us < y.us) a.removeFirst() else if (y.us < x.us) b.removeFirst() else { a.removeFirst(); b.removeFirst(); write(x, y) } } }

    // ---- contenitore ----
    private var sizeAt = 0L; private var body = 0L; private var seekAt = 0L; private var lengthAt = 0L; private val cues = ArrayList<Pair<Long, Long>>()
    private var cluster: ByteArrayOutputStream? = null; private var from = 0L; private var last = -1L

    private fun head() { fun int(id: Long, v: Long) = Ebml.item(id, Ebml.int(v))
        f.write(Ebml.item(0x1A45DFA3, int(0x4286, 1) + int(0x42F7, 1) + int(0x42F2, 4) + int(0x42F3, 8) + Ebml.item(0x4282, "webm".toByteArray()) + int(0x4287, 4) + int(0x4285, 2)))
        f.write(Ebml.id(0x18538067)); sizeAt = f.filePointer; f.write(Ebml.long(0)); body = f.filePointer
        seekAt = body; f.write(seek(0, 0, 0)) // le posizioni vere si scrivono alla fine
        infoAt = f.filePointer - body; val len = Ebml.item(0x4489, ByteArray(8)); val info = int(0x2AD7B1, 1_000_000) + Ebml.item(0x4D80, "ProDraw".toByteArray()) + Ebml.item(0x5741, "ProDraw".toByteArray()) + len
        f.write(Ebml.item(0x1549A966, info)); lengthAt = f.filePointer - 8
        tracksAt = f.filePointer - body
        // Molti lettori non guardano queste righe e danno per buona la BT.601: si usa quella, e la si dichiara.
        val hue = Ebml.item(0x55B0, int(0x55B1, 6) + int(0x55B9, 1) + int(0x55BA, 1) + int(0x55BB, 1))
        f.write(Ebml.item(0x1654AE6B, Ebml.item(0xAE, int(0xD7, 1) + int(0x73C5, 1) + int(0x9C, 0) + int(0x55EE, 1) + Ebml.item(0x86, (if (vp9) "V_VP9" else "V_VP8").toByteArray()) + int(0x83, 1) + int(0x23E383, 1_000_000_000L / fps)
            + Ebml.item(0xE0, int(0xB0, w.toLong()) + int(0xBA, h.toLong()) + int(0x53C0, 1) + hue)))) }
    private var infoAt = 0L; private var tracksAt = 0L
    private fun seek(info: Long, tracks: Long, cue: Long): ByteArray { fun one(id: Long, at: Long) = Ebml.item(0x4DBB, Ebml.item(0x53AB, Ebml.id(id)) + Ebml.item(0x53AC, ByteBuffer.allocate(8).putLong(at).array()))
        return Ebml.item(0x114D9B74, one(0x1549A966, info) + one(0x1654AE6B, tracks) + one(0x1C53BB6B, cue)) }

    private fun write(x: Packet, y: Packet) { val ms = x.us / 1000; val key = x.key && y.key
        if (cluster == null || key || ms - from > 20_000 || cluster!!.size() > 8 shl 20) { flush(); cluster = ByteArrayOutputStream().also { it.write(Ebml.item(0xE7, Ebml.int(ms))) }; from = ms; if (key || cues.isEmpty()) cues += ms to f.filePointer - body }
        val rel = (ms - from).toInt(); val o = cluster!!
        o.write(Ebml.item(0xA0, Ebml.item(0xA1, byteArrayOf(0x81.toByte(), (rel shr 8).toByte(), rel.toByte(), 0) + x.data) + Ebml.item(0x75A1, Ebml.item(0xA6, Ebml.item(0xEE, Ebml.int(1)) + Ebml.item(0xA5, y.data)))
            + if (key) ByteArray(0) else Ebml.item(0xFB, ByteBuffer.allocate(2).putShort((last - ms).toInt().coerceIn(-32768, -1).toShort()).array())))
        last = ms }
    private fun flush() { cluster?.let { f.write(Ebml.item(0x1F43B675, it.toByteArray())) }; cluster = null }

    override fun finish() { val a = color ?: error(com.enricomika.prodraw.tr("Nessun fotogramma")); val end = n * 1_000_000 / fps; a.end(end); alpha!!.end(end); pair(); check(last >= 0) { com.enricomika.prodraw.tr("nessun fotogramma compresso") }; flush()
        val cue = f.filePointer - body; f.write(Ebml.item(0x1C53BB6B, cues.fold(ByteArray(0)) { s, (t, at) -> s + Ebml.item(0xBB, Ebml.item(0xB3, Ebml.int(t)) + Ebml.item(0xB7, Ebml.item(0xF7, Ebml.int(1)) + Ebml.item(0xF1, Ebml.int(at)))) }))
        val all = f.filePointer - body; f.seek(sizeAt); f.write(Ebml.long(all)); f.seek(seekAt); f.write(seek(infoAt, tracksAt, cue)); f.seek(lengthAt); f.writeDouble(n * 1000.0 / fps) }
    override fun close() { color?.release(); alpha?.release(); color = null; alpha = null; runCatching { f.close() } }

    companion object {
        /** Dove è tutto trasparente il colore non si vede, ma la compressione lo mescola ai bordi: lì si stende quello dei pixel vicini. */
        internal fun bleed(p: IntArray, w: Int, h: Int) { val s = 16; val above = IntArray((w + s - 1) / s) { 0x808080 }; var any = false
            for (y in 0 until h step s) { var left = -1
                for (x in 0 until w step s) { var a = 0L; var r = 0L; var g = 0L; var b = 0L; var hole = false; val y1 = min(h, y + s); val x1 = min(w, x + s)
                    for (j in y until y1) for (i in x until x1) { val c = p[j * w + i]; val k = c ushr 24; if (k == 0) hole = true else { a += k; r += (c shr 16 and 255) * k; g += (c shr 8 and 255) * k; b += (c and 255) * k } }
                    val m = if (a > 0) ((r / a).toInt() shl 16) or ((g / a).toInt() shl 8) or (b / a).toInt() else if (left >= 0) left else above[x / s]; if (a > 0) any = true
                    if (hole) for (j in y until y1) for (i in x until x1) if (p[j * w + i] ushr 24 == 0) p[j * w + i] = m
                    left = if (a > 0 || left >= 0) m else -1; above[x / s] = m } } }
    }
}

/** I mattoni di un file Matroska: numero, lunghezza, contenuto. */
internal object Ebml {
    fun id(v: Long): ByteArray { var n = 1; while (v ushr (8 * n) != 0L) n++; return ByteArray(n) { (v ushr (8 * (n - 1 - it))).toByte() } }
    fun int(v: Long): ByteArray = id(v)
    /** Una lunghezza sempre in otto byte, per poterla riscrivere dopo. */
    fun long(v: Long): ByteArray = ByteBuffer.allocate(8).putLong(v or (1L shl 56)).array()
    fun size(v: Long): ByteArray { var n = 1; while (n < 8 && v >= (1L shl (7 * n)) - 1) n++; return ByteArray(n) { ((v or (1L shl (7 * n))) ushr (8 * (n - 1 - it))).toByte() } }
    fun item(id: Long, b: ByteArray): ByteArray = id(id) + size(b.size.toLong()) + b
}
