package com.enricomika.prodraw.engine

import com.enricomika.prodraw.tr
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer

/**
 * Memoria della cronologia su disco. I passi più vecchi finiscono qui, così il numero di annullamenti non
 * dipende dalla RAM. I file vengono scollegati appena creati: se l'app viene chiusa lo spazio si libera da solo,
 * e un blocco resta leggibile finché almeno un riquadro lo usa.
 */
class Swap(private val dir: File, val limit: Long = minOf(4L shl 30, dir.apply { mkdirs() }.usableSpace / 3), private val chunk: Long = 64L shl 20) {
    class Segment(private val f: RandomAccessFile) {
        var end = 0L; private set
        fun append(b: ByteArray): Long { val at = end; val bb = ByteBuffer.wrap(b); var p = at; while (bb.hasRemaining()) p += f.channel.write(bb, p); end = p; return at }
        fun read(at: Long, n: Int): ByteArray { val bb = ByteBuffer.allocate(n); var p = at; while (bb.hasRemaining()) { val k = f.channel.read(bb, p); if (k < 0) throw IOException(tr("Cronologia danneggiata")); p += k }; return bb.array() }
        @Suppress("unused") protected fun finalize() { runCatching { f.close() } }
    }

    private var cur: Segment? = null
    @Volatile var failed = limit < (32L shl 20); private set

    /** Nullo se il disco non accetta altri dati: chi chiama tiene i byte in memoria. */
    @Synchronized
    fun write(b: ByteArray): Pair<Segment, Long>? {
        if (failed) return null
        return try {
            dir.mkdirs() // il sistema può svuotare la cache in qualsiasi momento
            val s = cur?.takeIf { it.end < chunk } ?: File.createTempFile("cronologia", ".bin", dir).let { f -> Segment(RandomAccessFile(f, "rw")).also { f.delete() } }.also { cur = it }
            s to s.append(b)
        } catch (e: IOException) { failed = true; null }
    }

    /** Un documento nuovo riparte da un file nuovo: quello vecchio sparisce quando nessuno lo usa più. */
    @Synchronized fun reset() { cur = null }
}
