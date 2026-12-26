package com.enricomika.prodraw.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorSpace
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import java.io.File
import java.nio.ByteBuffer
import kotlin.math.ceil
import kotlin.math.floor

/**
 * Un testo che resta modificabile. [m] porta le sue coordinate (origine in alto, sul lato da cui si allinea)
 * sulla tela: x' = m0·x + m2·y + m4, y' = m1·x + m3·y + m5.
 */
data class TextSpec(
    val text: String,
    val font: String = "sans",
    val size: Float = 120f,
    val color: Int = -0x1000000,
    val bold: Boolean = false,
    val italic: Boolean = false,
    /** 0 a sinistra, 1 al centro, 2 a destra. */
    val align: Int = 0,
    val leading: Float = 1f,
    val tracking: Float = 0f,
    val m: List<Float> = listOf(1f, 0f, 0f, 1f, 0f, 0f),
    /** Vero se i pixel del livello vengono da un altro programma: si tengono quelli finché il testo non viene modificato. */
    val raster: Boolean = false,
    /** Punto di vista da cui il testo è appoggiato su un modello 3D (i valori di [Cam] e le misure dello schermo): [m] è in pixel di quello schermo. */
    val view: List<Float>? = null,
) {
    /** Staccato dal suo modello resta com'è disegnato; ritoccandolo ricomincia al centro della tela. */
    fun loose(w: Int, h: Int) = if (view == null) this else copy(view = null, raster = true, m = listOf(1f, 0f, 0f, 1f, w / 2f, h / 2f - size))
    /** Applica sopra alla posizione attuale un'altra trasformazione della tela. */
    fun mapped(t: FloatArray) = copy(m = listOf(t[0] * m[0] + t[2] * m[1], t[1] * m[0] + t[3] * m[1], t[0] * m[2] + t[2] * m[3], t[1] * m[2] + t[3] * m[3], t[0] * m[4] + t[2] * m[5] + t[4], t[1] * m[4] + t[3] * m[5] + t[5]))
    val title get() = text.lines().firstOrNull { it.isNotBlank() }?.trim()?.take(24) ?: "Testo"
}

/** Caratteri di sistema e quelli aggiunti da file. */
class Fonts(ctx: Context) {
    private val dir = File(ctx.filesDir, "fonts"); private val root = ctx.filesDir
    private val faces = HashMap<String, Typeface>()

    fun imported(): List<Pair<String, String>> = dir.listFiles().orEmpty().filter { it.length() > 0 }.map { "file:fonts/${it.name}" to (runCatching { fullName(it.readBytes()) }.getOrNull() ?: it.nameWithoutExtension) }.sortedBy { it.second.lowercase() }
    fun list() = builtIn + imported()

    @Synchronized fun face(id: String): Typeface = faces.getOrPut(id) { when (id) {
        "serif" -> Typeface.SERIF; "mono" -> Typeface.MONOSPACE; "cursive" -> Typeface.create("cursive", Typeface.NORMAL); "condensed" -> Typeface.create("sans-serif-condensed", Typeface.NORMAL)
        else -> if (id.startsWith("file:")) runCatching { Typeface.Builder(File(root, id.removePrefix("file:"))).build() }.getOrNull() ?: Typeface.SANS_SERIF else Typeface.SANS_SERIF } }

    /** Aggiunge un file .ttf o .otf e ne restituisce il nome interno. */
    @Synchronized fun add(b: ByteArray, name: String): String {
        val tag = if (b.size > 12) String(b, 0, 4, Charsets.ISO_8859_1) else ""; check(tag == "OTTO" || tag == "true" || tag == "ttcf" || tag == "\u0000\u0001\u0000\u0000") { "Non è un carattere .ttf o .otf" }
        dir.mkdirs(); val f = File(dir, name.replace(Regex("[^\\p{L}\\p{N} ._-]"), "").trim().ifEmpty { "carattere.ttf" }); val t = File(dir, f.name + ".tmp"); t.writeBytes(b)
        if (runCatching { Typeface.Builder(t).build() }.getOrNull() == null) { t.delete(); error("Carattere non leggibile") }
        check(t.renameTo(f)); val id = "file:fonts/${f.name}"; faces.remove(id); return id
    }
    @Synchronized fun remove(id: String) { if (id.startsWith("file:fonts/")) { File(root, id.removePrefix("file:")).delete(); faces.remove(id) } }

    companion object {
        val builtIn = listOf("sans" to "Lineare", "serif" to "Graziato", "condensed" to "Stretto", "mono" to "Fisso", "cursive" to "Corsivo")
        /** Il nome completo scritto dentro il file (voce 4 della tabella "name"). */
        fun fullName(raw: ByteArray): String? {
            val b = ByteBuffer.wrap(raw); val base = if (String(raw, 0, 4, Charsets.ISO_8859_1) == "ttcf") b.getInt(12) else 0; val n = b.getShort(base + 4).toInt()
            for (i in 0 until n) { val r = base + 12 + i * 16; if (String(raw, r, 4, Charsets.ISO_8859_1) != "name") continue
                val t = b.getInt(r + 8); val c = b.getShort(t + 2).toInt(); val s = t + (b.getShort(t + 4).toInt() and 0xFFFF); var latin: String? = null
                for (k in 0 until c) { val e = t + 6 + k * 12; if (b.getShort(e + 6).toInt() != 4) continue; val len = b.getShort(e + 8).toInt() and 0xFFFF; val at = s + (b.getShort(e + 10).toInt() and 0xFFFF)
                    if (b.getShort(e).toInt() == 1) latin = String(raw, at, len, Charsets.ISO_8859_1) else return String(raw, at, len, Charsets.UTF_16BE).takeIf { it.isNotBlank() } }
                return latin?.takeIf { it.isNotBlank() } }
            return null
        }
    }
}

object TextArt {
    private fun paint(s: TextSpec, face: Typeface) = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        typeface = Typeface.create(face, (if (s.bold) Typeface.BOLD else 0) or (if (s.italic) Typeface.ITALIC else 0)); textSize = s.size; letterSpacing = s.tracking; hinting = Paint.HINTING_OFF
        textAlign = when (s.align) { 1 -> Paint.Align.CENTER; 2 -> Paint.Align.RIGHT; else -> Paint.Align.LEFT }
    }

    /** Ingombro nelle coordinate del testo. */
    fun bounds(s: TextSpec, face: Typeface): RectF { val p = paint(s, face); val f = p.fontMetrics; val w = s.text.lines().maxOf { p.measureText(it) }; val lh = (f.descent - f.ascent) * s.leading
        val l = when (s.align) { 1 -> -w / 2; 2 -> -w; else -> 0f }; return RectF(l, 0f, l + w, lh * (s.text.lines().size - 1) + f.descent - f.ascent) }

    /** Disegna il testo nei riquadri della tela [d], direttamente alla dimensione finale. */
    fun tiles(d: Doc, s: TextSpec, face: Typeface): Array<Tile?> {
        val out = arrayOfNulls<Tile>(d.tileCount); if (s.text.isBlank()) return out
        val p = paint(s, face); val f = p.fontMetrics; val lh = (f.descent - f.ascent) * s.leading; val m = Matrix().apply { setValues(floatArrayOf(s.m[0], s.m[2], s.m[4], s.m[1], s.m[3], s.m[5], 0f, 0f, 1f)) }
        // Sporgenze di corsivi e svolazzi: un margine largo costa solo qualche riquadro vuoto in più.
        val b = bounds(s, face).apply { inset(-s.size, -s.size * .6f) }; m.mapRect(b); val r = IRect(floor(b.left).toInt(), floor(b.top).toInt(), ceil(b.right).toInt(), ceil(b.bottom).toInt()).clip(d.w, d.h); if (r.isEmpty) return out
        val cs = ColorSpace.get(if (d.space.p3) ColorSpace.Named.DISPLAY_P3 else ColorSpace.Named.SRGB); p.setColor(Color.pack((s.color shr 16 and 255) / 255f, (s.color shr 8 and 255) / 255f, (s.color and 255) / 255f, 1f, cs))
        for (y in r.t / TILE..(r.b - 1) / TILE) for (x in r.l / TILE..(r.r - 1) / TILE) { val i = y * d.cols + x; val q = d.tileRect(i)
            val bmp = Bitmap.createBitmap(q.w, q.h, if (d.depth == 16) Bitmap.Config.RGBA_F16 else Bitmap.Config.ARGB_8888, true, cs); val c = Canvas(bmp)
            c.translate(-q.l.toFloat(), -q.t.toFloat()); c.concat(m); s.text.lines().forEachIndexed { k, l -> c.drawText(l, 0f, lh * k - f.ascent, p) }
            out[i] = tile(bmp, d.depth); bmp.recycle() }
        return out
    }

    /** Pixel di una bitmap (stesso spazio colore della tela) come riquadro. */
    fun tile(b: Bitmap, depth: Int): Tile? { val bb = ByteBuffer.allocate(b.rowBytes * b.height); b.copyPixelsToBuffer(bb); val a = bb.array()
        if (depth == 16) for (i in 0 until a.size / 2) { val h = (a[i * 2].toInt() and 255) or ((a[i * 2 + 1].toInt() and 255) shl 8); if (h > Half.ONE) { val v = if (h >= 0x8000) 0 else Half.ONE; a[i * 2] = v.toByte(); a[i * 2 + 1] = (v ushr 8).toByte() } }
        return Tile.of(a) }
}
