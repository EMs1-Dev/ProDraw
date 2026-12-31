package com.enricomika.prodraw.io

import com.enricomika.prodraw.tr
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import com.enricomika.prodraw.engine.IRect
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.util.concurrent.Executors
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** Quanto è fitta la registrazione: lato lungo e corto del video che ne può uscire, e qualità delle immagini. */
enum class LapseQuality(val raw: String, val long: Int, val short: Int, val jpeg: Int, val limit: Long) { LIGHT("Leggera, 720p", 1280, 720, 85, 400L shl 20), GOOD("Buona, 1080p", 1920, 1080, 90, 600L shl 20), BEST("Massima, 4K", 3840, 2160, 95, 1536L shl 20);
    val label get() = tr(raw) }

/**
 * Registrazione del disegno. Invece di un video si tiene, per ogni modifica, solo il rettangolo cambiato (JPEG):
 * pesa poco, non impegna l'encoder mentre si disegna e i passi annullati si tolgono accorciando il file.
 * Ogni voce: tipo (1 = immagine intera, 2 = c'è anche il punto di vista sul modello 3D, il resto è il numero della parte dipinta), larghezza, altezza, rettangolo, lunghezza, dati.
 */
class Lapse(private val file: File, val quality: LapseQuality = LapseQuality.GOOD) {
    private var f: RandomAccessFile? = null
    private val at = ArrayList<Long>()
    private var stopped = false

    private var closed = false

    // Aprire un disegno non deve cambiarne i file: la registrazione nasce con il primo scatto, e si accorcia solo se la coda è rovinata.
    init { io.execute { runCatching { if (file.exists()) f = RandomAccessFile(file, "rw").also { val end = index(it).second; if (end != it.length()) it.setLength(end) } } } }
    private fun start(): RandomAccessFile? = f ?: if (closed) null else { file.parentFile?.mkdirs(); RandomAccessFile(file, "rw").also { f = it } }

    fun add(rgba: ByteArray, w: Int, h: Int, r: IRect, full: Boolean, view: FloatArray? = null, part: Int = 0) = io.execute { runCatching {
        val o = start() ?: return@execute; val pos = o.length(); if (pos > quality.limit) stopped = true
        at += pos; if (stopped) return@execute
        val b = Bitmap.createBitmap(r.w, r.h, Bitmap.Config.ARGB_8888); b.copyPixelsFromBuffer(ByteBuffer.wrap(rgba)); val j = ByteArrayOutputStream(rgba.size / 16 + 1024); b.compress(Bitmap.CompressFormat.JPEG, quality.jpeg, j); b.recycle()
        val head = ByteBuffer.allocate(HEAD).put(((if (full) 1 else 0) or (if (view != null) 2 else 0) or (part.coerceIn(0, 31) shl 2)).toByte()).putShort(w.toShort()).putShort(h.toShort()).putShort(r.l.toShort()).putShort(r.t.toShort()).putShort(r.w.toShort()).putShort(r.h.toShort()).putInt(j.size() + if (view != null) VIEW else 0)
        val v = if (view != null) ByteBuffer.allocate(VIEW).also { b2 -> for (x in view) b2.putFloat(x) }.array() else ByteArray(0); o.seek(pos); o.write(head.array() + v + j.toByteArray()) } }

    /** Toglie gli ultimi [n] scatti di questa sessione. */
    fun drop(n: Int) = io.execute { runCatching { val o = f ?: return@execute; repeat(n) { if (at.isNotEmpty()) o.setLength(min(o.length(), at.removeAt(at.lastIndex))) } } }
    fun close() = io.execute { closed = true; runCatching { f?.close() }; f = null }

    /** [view]: da dove si guardava il modello, con i valori di [com.enricomika.prodraw.engine.Cam]. */
    class Rec(val at: Long, val size: Int, val full: Boolean, val w: Int, val h: Int, val l: Int, val t: Int, val view: FloatArray? = null, val part: Int = 0)

    companion object {
        private val io = Executors.newSingleThreadExecutor { Thread(it, "time-lapse").apply { priority = Thread.MIN_PRIORITY + 1 } }
        private const val HEAD = 17; private const val VIEW = 24
        /** Ogni quanti scatti se ne fa uno intero, per potersi spostare avanti e indietro. */
        const val KEY = 150

        /** Misure del video per una tela: al massimo il lato lungo e l'area della qualità scelta, sempre pari. */
        fun size(w: Int, h: Int, q: LapseQuality = LapseQuality.GOOD): Pair<Int, Int> { val k = min(1f, min(q.long.toFloat() / max(w, h), sqrt(q.long.toFloat() * q.short / (w.toFloat() * h)))); return max(2, (w * k).toInt() / 2 * 2) to max(2, (h * k).toInt() / 2 * 2) }

        /** Esegue [g] quando tutti gli scatti già presi sono sul disco. */
        fun whenWritten(g: () -> Unit) = io.execute(g)

        /** Le voci intere e la posizione a cui finiscono: se l'app è stata chiusa a metà di una scrittura la coda si scarta. */
        internal fun index(r: RandomAccessFile): Pair<List<Rec>, Long> { val o = ArrayList<Rec>(); var p = 0L; val end = r.length(); val b = ByteArray(HEAD)
            while (p + HEAD <= end) { r.seek(p); r.readFully(b); val q = ByteBuffer.wrap(b); val type = q.get().toInt(); val full = type and 1 != 0; val w = q.short.toInt(); val h = q.short.toInt(); val l = q.short.toInt(); val t = q.short.toInt(); q.short; q.short; val n = q.int
                if (n <= 0 || w <= 0 || h <= 0 || p + HEAD + n > end) break
                val view = if (type and 2 != 0 && n > VIEW) ByteArray(VIEW).let { v -> r.readFully(v); val x = ByteBuffer.wrap(v); FloatArray(VIEW / 4) { x.float } } else null; val skip = if (view != null) VIEW else 0; o += Rec(p + HEAD + skip, n - skip, full, w, h, l, t, view, type shr 2 and 31); p += HEAD + n }
            return o to p }
    }
}

/** Rilegge una registrazione, scatto per scatto. */
class LapseReader(file: File) : AutoCloseable {
    private val f = RandomAccessFile(file, "r")
    private val list = Lapse.index(f).first.let { l -> l.dropWhile { !it.full } }
    val count get() = list.size
    val size get() = list.lastOrNull()?.let { it.w to it.h } ?: (2 to 2)
    /** Da dove si guardava il modello allo scatto [k]; se in quel momento si vedeva la texture, vale l'ultima vista prima (o la prima dopo). */
    fun view(k: Int): FloatArray? = (k downTo 0).firstNotNullOfOrNull { list[it].view } ?: list.firstNotNullOfOrNull { it.view }
    private class State { var cur: Bitmap? = null; var pos = -1 }
    private val states = HashMap<Int, State>()
    val parts by lazy { list.map { it.part }.distinct() }

    /** L'immagine dopo lo scatto [k]. È sempre la stessa bitmap, aggiornata: va usata prima della chiamata dopo. */
    @Synchronized fun frame(k: Int): Bitmap = state(list[k].part, k)!!
    /** Le texture di tutte le parti dopo lo scatto [k]; una parte non ancora dipinta è come al suo primo scatto. */
    @Synchronized fun frames(k: Int): Map<Int, Bitmap> = parts.mapNotNull { p -> (state(p, k) ?: state(p, list.indexOfFirst { it.part == p }))?.let { p to it } }.toMap()
    private fun state(part: Int, k: Int): Bitmap? { val s = states.getOrPut(part) { State() }; val last = (k downTo 0).firstOrNull { list[it].part == part } ?: return null; val key = (last downTo 0).first { list[it].part == part && list[it].full }
        if (s.pos > last || s.pos < key) s.pos = key - 1
        while (s.pos < last) { val r = list[++s.pos]; if (r.part != part) continue; val b = ByteArray(r.size); f.seek(r.at); f.readFully(b); val p = BitmapFactory.decodeByteArray(b, 0, b.size) ?: continue
            val c = s.cur?.takeIf { it.width == r.w && it.height == r.h } ?: Bitmap.createBitmap(r.w, r.h, Bitmap.Config.ARGB_8888).also { s.cur = it }
            Canvas(c).drawBitmap(p, r.l.toFloat(), r.t.toFloat(), null); p.recycle() }
        return s.cur }

    /** Disegna lo scatto [k] su [out] senza deformarlo, anche se allora la tela aveva altre misure. */
    fun draw(k: Int, out: Bitmap) { val b = frame(k); val c = Canvas(out); if (b.width == out.width && b.height == out.height) { c.drawBitmap(b, 0f, 0f, null); return }
        val s = min(out.width.toFloat() / b.width, out.height.toFloat() / b.height); val w = b.width * s; val h = b.height * s; val x = (out.width - w) / 2; val y = (out.height - h) / 2
        c.drawColor(0xFF1A1A1E.toInt()); c.drawBitmap(b, Rect(0, 0, b.width, b.height), RectF(x, y, x + w, y + h), Paint(Paint.FILTER_BITMAP_FLAG)) }

    @Synchronized override fun close() { runCatching { f.close() }; states.clear() }

    companion object {
        /** Di quanti giri è avanzato il modello all'immagine [i] di [n]: uno ogni dodici secondi, sempre interi. */
        fun turn(i: Int, n: Int) = if (n < 2) 0f else i.toFloat() / (n - 1) * max(1, (n / 360f + .5f).toInt())

        /** Gli scatti da mostrare perché il video duri al massimo [seconds] (0 = tutti), con una pausa sull'opera finita; dura almeno [least] secondi. */
        fun plan(count: Int, fps: Int, seconds: Int, least: Int = 0): List<Int> { if (count == 0) return emptyList(); val rest = List(max(fps * 3 / 2, least * fps - count)) { count - 1 }; val room = if (seconds <= 0) count else seconds * fps - rest.size
            return (if (count <= room) (0 until count).toList() else List(room) { (it.toLong() * (count - 1) / (room - 1)).toInt() }) + rest }
    }
}
