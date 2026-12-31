package com.enricomika.prodraw.io

import com.enricomika.prodraw.tr
import android.content.Context
import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.ParcelFileDescriptor
import kotlin.math.max
import kotlin.math.min

/** Un video da cui prendere fotogrammi. */
class Film(private val ctx: Context, private val uri: Uri) : AutoCloseable {
    private val r = MediaMetadataRetriever().also { m -> try { m.setDataSource(ctx, uri) } catch (e: Throwable) { m.release(); throw e } }
    private fun num(k: Int) = r.extractMetadata(k)?.toDoubleOrNull() ?: 0.0
    val ms = num(MediaMetadataRetriever.METADATA_KEY_DURATION).toLong()
    val w: Int; val h: Int
    /** Fotogrammi al secondo del video. */
    val fps: Float = num(MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT).let { n -> if (n > 0 && ms > 0) (n * 1000 / ms).toFloat() else 30f }.coerceIn(1f, 240f)
    init { val a = num(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH).toInt(); val b = num(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT).toInt(); val turned = num(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION).toInt() % 180 != 0; w = if (turned) b else a; h = if (turned) a else b
        if (w <= 0 || h <= 0 || ms <= 0) { r.release(); error(tr("nessuna immagine nel video")) } }

    /** Com'è il video all'istante [at], largo al massimo [tw] e alto al massimo [th]. Con [rough] basta il fotogramma chiave più vicino, che arriva subito. */
    fun shot(at: Long, tw: Int, th: Int, rough: Boolean = false): Bitmap? = r.getScaledFrameAtTime(at.coerceIn(0, ms) * 1000, if (rough) MediaMetadataRetriever.OPTION_CLOSEST_SYNC else MediaMetadataRetriever.OPTION_CLOSEST, tw, th)?.let { b -> if (b.config == Bitmap.Config.ARGB_8888) b else b.copy(Bitmap.Config.ARGB_8888, false).also { b.recycle() } }
    override fun close() = r.release()

    /**
     * I fotogrammi agli istanti [times], in ordine: il video si legge una volta sola dall'inizio alla fine del pezzo. Prenderli uno per uno vorrebbe dire
     * ricominciare ogni volta dal fotogramma chiave precedente. I video HDR, e quelli che il decodificatore non dà in chiaro, passano comunque di lì.
     * Le immagini sono grandi almeno [tw] × [th], o quanto il video.
     */
    fun frames(times: List<Long>, tw: Int, th: Int, each: (Int, Bitmap) -> Unit) { var next = 0; var mine = false; fun give(b: Bitmap) { mine = true; each(next, b); mine = false; next++ }
        try { pass(times, tw, th, { times.getOrNull(next) }, ::give) } catch (e: Exception) { if (mine) throw e; android.util.Log.i("ProDraw", "video letto un fotogramma alla volta: $e"); while (next < times.size) shot(times[next], tw, th).let { b -> if (b == null) next++ else give(b) } } }

    private fun pass(times: List<Long>, tw: Int, th: Int, wanted: () -> Long?, give: (Bitmap) -> Unit) { val ex = MediaExtractor(); var codec: MediaCodec? = null
        try { ex.setDataSource(ctx, uri, null); val track = (0 until ex.trackCount).first { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)!!.startsWith("video/") }; val f = ex.getTrackFormat(track); fun MediaFormat.int(k: String, d: Int) = if (containsKey(k)) getInteger(k) else d
            check(f.int(MediaFormat.KEY_COLOR_TRANSFER, 3) !in setOf(MediaFormat.COLOR_TRANSFER_HLG, MediaFormat.COLOR_TRANSFER_ST2084)) { "HDR" }
            ex.selectTrack(track); ex.seekTo(times[0] * 1000, MediaExtractor.SEEK_TO_PREVIOUS_SYNC); f.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
            val c = MediaCodec.createDecoderByType(f.getString(MediaFormat.KEY_MIME)!!).also { codec = it }; c.configure(f, null, null, 0); c.start(); val turn = f.int(MediaFormat.KEY_ROTATION, 0); val half = (500_000 / fps).toLong(); val info = MediaCodec.BufferInfo(); var fed = false; var last: Bitmap? = null; var idle = 0
            while (true) { val t = wanted() ?: return
                if (!fed) { val i = c.dequeueInputBuffer(5_000); if (i >= 0) { val n = ex.readSampleData(c.getInputBuffer(i)!!, 0); if (n < 0) { c.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); fed = true } else { c.queueInputBuffer(i, 0, n, ex.sampleTime, 0); ex.advance() } } }
                val o = c.dequeueOutputBuffer(info, 5_000); if (o < 0) { check(++idle < 1000) { tr("il decodificatore non risponde") }; continue }; idle = 0
                if (info.size > 0 && info.presentationTimeUs >= t * 1000 - half) { val b = checkNotNull(c.getOutputImage(o)) { tr("formato chiuso") }.use { rgb(it, c.getOutputFormat(o), turn, max(tw, th)) }; last = b; while (true) { val w = wanted() ?: break; if (info.presentationTimeUs < w * 1000 - half) break; give(b) } }
                c.releaseOutputBuffer(o, false)
                // Gli istanti oltre l'ultimo fotogramma prendono l'ultimo.
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) { val b = checkNotNull(last) { tr("nessun fotogramma") }; while (wanted() != null) give(b); return } }
        } finally { ex.release(); codec?.let { runCatching { it.stop() }; it.release() } } }

    /** Da luminanza e colore a RGB, con le regole dichiarate dal video. Se serve più piccolo si fa la media di quadrati di pixel. */
    private fun rgb(m: android.media.Image, f: MediaFormat, turn: Int, side: Int): Bitmap { check(m.format == android.graphics.ImageFormat.YUV_420_888) { "formato ${m.format}" }; val r = m.cropRect; val s = max(1, max(r.width(), r.height()) / side); val w = r.width() / s; val h = r.height() / s; val px = IntArray(w * h)
        // I piani si copiano prima: leggerli un byte alla volta dai buffer di sistema è lentissimo.
        val (yp, up, vp) = m.planes
        fun bytes(b: java.nio.ByteBuffer): ByteArray { b.rewind(); return ByteArray(b.remaining()).also { b.get(it) } }
        val y = bytes(yp.buffer); val u = bytes(up.buffer); val v = bytes(vp.buffer); val yr = yp.rowStride; val yx = yp.pixelStride; val ur = up.rowStride; val ux = up.pixelStride; val vr = vp.rowStride; val vx = vp.pixelStride; val left = r.left; val top = r.top
        val std = if (f.containsKey(MediaFormat.KEY_COLOR_STANDARD)) f.getInteger(MediaFormat.KEY_COLOR_STANDARD) else 0; val full = f.containsKey(MediaFormat.KEY_COLOR_RANGE) && f.getInteger(MediaFormat.KEY_COLOR_RANGE) == MediaFormat.COLOR_RANGE_FULL
        val (kr, kb) = when (std) { MediaFormat.COLOR_STANDARD_BT601_PAL, MediaFormat.COLOR_STANDARD_BT601_NTSC -> .299f to .114f; MediaFormat.COLOR_STANDARD_BT2020 -> .2627f to .0593f; MediaFormat.COLOR_STANDARD_BT709 -> .2126f to .0722f; else -> if (r.height() >= 720 || r.width() >= 1280) .2126f to .0722f else .299f to .114f }
        val cs = if (full) 1f else 255f / 224; val kg = 1 - kr - kb; fun fix(t: Float): Int { return Math.round(t * 65536) }
        val rv = fix(2 * (1 - kr) * cs); val bu = fix(2 * (1 - kb) * cs); val gu = fix(2 * (1 - kb) * cs * kb / kg); val gv = fix(2 * (1 - kr) * cs * kr / kg); val area = s * s; val light = IntArray(256) { fix((it - if (full) 0 else 16) * if (full) 1f else 255f / 219) + 32768 }
        java.util.stream.IntStream.range(0, h).parallel().forEach { j -> val y0 = top + j * s; val cy = (y0 + s / 2) / 2; val uy = cy * ur; val vy = cy * vr; var at = j * w
            for (i in 0 until w) { val x0 = left + i * s; val l = if (s == 1) light[y[y0 * yr + x0 * yx].toInt() and 255] else { var sum = 0; for (b in 0 until s) { val row = (y0 + b) * yr; for (a in 0 until s) sum += y[row + (x0 + a) * yx].toInt() and 255 }; light[sum / area] }
                val cx = (x0 + s / 2) / 2; val cu = (u[uy + cx * ux].toInt() and 255) - 128; val cv = (v[vy + cx * vx].toInt() and 255) - 128
                var cr = (l + rv * cv) shr 16; var cg = (l - gu * cu - gv * cv) shr 16; var cb = (l + bu * cu) shr 16; if (cr < 0) cr = 0 else if (cr > 255) cr = 255; if (cg < 0) cg = 0 else if (cg > 255) cg = 255; if (cb < 0) cb = 0 else if (cb > 255) cb = 255
                px[at++] = (255 shl 24) or (cr shl 16) or (cg shl 8) or cb } }
        val b = Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888); return if (turn % 360 == 0) b else Bitmap.createBitmap(b, 0, 0, w, h, android.graphics.Matrix().apply { postRotate(turn.toFloat()) }, true) }

    companion object {
        /** Gli istanti, in millisecondi, da prendere tra [from] e [to] secondi: mai più di [most]. */
        fun times(from: Float, to: Float, fps: Int, most: Int = Int.MAX_VALUE): List<Long> { val n = max(1, Math.round((to - from) * fps)); return List(min(n, most)) { Math.round((from + (it + .5) / fps) * 1000.0) } }
    }
}

/** Un PDF da sfogliare: [fd] deve permettere di saltare avanti e indietro. */
class Booklet(private val fd: ParcelFileDescriptor) : AutoCloseable {
    private val r = try { PdfRenderer(fd) } catch (e: SecurityException) { fd.close(); error(tr("il PDF è protetto da una password")) } catch (e: Throwable) { fd.close(); throw e }
    val count = r.pageCount
    /** Misure della prima pagina, in punti tipografici. */
    val size: Pair<Int, Int> = r.openPage(0).use { it.width to it.height }

    /** La pagina [k] su carta bianca, intera e centrata in [w] × [h] pixel. */
    fun page(k: Int, w: Int, h: Int): Bitmap = r.openPage(k).use { p -> val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); b.eraseColor(-1); val s = min(w.toFloat() / p.width, h.toFloat() / p.height)
        p.render(b, null, android.graphics.Matrix().apply { setScale(s, s); postTranslate((w - p.width * s) / 2, (h - p.height * s) / 2) }, PdfRenderer.Page.RENDER_MODE_FOR_PRINT); b }
    override fun close() { r.close(); runCatching { fd.close() } }

    companion object {
        /** La risoluzione più alta con cui [count] pagine di [w] × [h] punti stanno nel dispositivo: punti per pollice, larghezza e altezza in pixel. */
        fun fit(count: Int, w: Int, h: Int, side: Int, room: (Int, Int) -> Int): Triple<Int, Int, Int> { var last = Triple(72, 1, 1)
            for (dpi in listOf(300, 250, 200, 150, 120, 96)) { val pw = Math.round(w * dpi / 72f).coerceAtLeast(16); val ph = Math.round(h * dpi / 72f).coerceAtLeast(16); last = Triple(dpi, pw, ph); if (max(pw, ph) <= side && room(pw, ph) >= count) return last }
            val k = min(1f, side.toFloat() / max(last.second, last.third)); return Triple((last.first * k).toInt().coerceAtLeast(1), (last.second * k).toInt().coerceAtLeast(16), (last.third * k).toInt().coerceAtLeast(16)) }
    }
}
