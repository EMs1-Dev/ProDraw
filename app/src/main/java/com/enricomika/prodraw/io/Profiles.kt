package com.enricomika.prodraw.io

import com.enricomika.prodraw.tr
import android.content.Context
import com.enricomika.prodraw.engine.Cmyk
import com.enricomika.prodraw.engine.Press
import java.io.File
import java.util.zip.CRC32

/** Profili di stampa: quello incluso (CGATS001, stampa offset su carta patinata, di pubblico dominio) e quelli dell'utente. */
class Profiles(private val ctx: Context) {
    private val dir = File(ctx.filesDir, "icc")

    /** Identificativo (vuoto = incluso) e nome da mostrare. */
    fun list(): List<Pair<String, String>> = listOf("" to tr("Offset patinata")) + dir.listFiles().orEmpty().filter { it.extension == "icc" }.sortedBy { it.name }.map { it.name to it.nameWithoutExtension }

    private fun bytes(id: String) = if (id.isEmpty()) ctx.assets.open("icc/cgats001.icc").use { it.readBytes() } else File(dir, File(id).name).readBytes()
    fun profile(id: String) = Cmyk(bytes(id))

    /** Controlla il file e lo aggiunge. Il nome viene dal profilo stesso. */
    fun add(b: ByteArray): String {
        val p = Cmyk(b); val n = p.name.replace(Regex("[^\\p{L}\\p{N} ._()-]"), "").trim().ifEmpty { tr("Profilo") }.take(60) + ".icc"
        dir.mkdirs(); File(dir, n).writeBytes(b); return n
    }

    private var last: Pair<String, Press>? = null

    /** La tabella si calcola una volta sola e resta nella cache. */
    @Synchronized
    fun press(id: String): Press {
        last?.let { if (it.first == id) return it.second }
        val b = bytes(id); val f = File(ctx.cacheDir, "icc-%08x.lut".format(CRC32().apply { update(b) }.value)); val size = Cmyk.GRID * Cmyk.GRID * Cmyk.GRID * 4; val c = Cmyk(b)
        val t = f.takeIf { it.length() == size.toLong() }?.readBytes() ?: c.table().also { t -> val tmp = File(f.path + ".tmp"); tmp.writeBytes(t); tmp.renameTo(f) }
        return Press(c, t).also { last = id to it }
    }
}
