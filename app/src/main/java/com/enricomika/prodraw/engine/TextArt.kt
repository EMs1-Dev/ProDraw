package com.enricomika.prodraw.engine

import com.enricomika.prodraw.tr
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
import kotlin.math.max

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
    /** 0 a sinistra, 1 al centro, 2 a destra, 3 giustificato. In verticale: in alto, al centro, in basso. */
    val align: Int = 0,
    val leading: Float = 1f,
    val tracking: Float = 0f,
    val m: List<Float> = listOf(1f, 0f, 0f, 1f, 0f, 0f),
    /** Vero se i pixel del livello vengono da un altro programma: si tengono quelli finché il testo non viene modificato. */
    val raster: Boolean = false,
    /** Punto di vista da cui il testo è appoggiato su un modello 3D (i valori di [Cam] e le misure dello schermo): [m] è in pixel di quello schermo. */
    val view: List<Float>? = null,
    val underline: Boolean = false,
    /** Spessore del contorno in parti del corpo del carattere; 0 per le lettere piene. */
    val outline: Float = 0f,
    /** Le lettere stanno una sotto l'altra. Le colonne vanno verso destra, o verso sinistra se la scrittura è dell'Asia orientale. */
    val vertical: Boolean = false,
) {
    /** Staccato dal suo modello resta com'è disegnato; ritoccandolo ricomincia al centro della tela. */
    fun loose(w: Int, h: Int) = if (view == null) this else copy(view = null, raster = true, m = listOf(1f, 0f, 0f, 1f, w / 2f, h / 2f - size))
    /** Applica sopra alla posizione attuale un'altra trasformazione della tela. */
    fun mapped(t: FloatArray) = copy(m = listOf(t[0] * m[0] + t[2] * m[1], t[1] * m[0] + t[3] * m[1], t[0] * m[2] + t[2] * m[3], t[1] * m[2] + t[3] * m[3], t[0] * m[4] + t[2] * m[5] + t[4], t[1] * m[4] + t[3] * m[5] + t[5]))
    val title get() = text.lines().firstOrNull { it.isNotBlank() }?.trim()?.take(24) ?: tr("Testo")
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
        val tag = if (b.size > 12) String(b, 0, 4, Charsets.ISO_8859_1) else ""; check(tag == "OTTO" || tag == "true" || tag == "ttcf" || tag == "\u0000\u0001\u0000\u0000") { tr("Non è un carattere .ttf o .otf") }
        dir.mkdirs(); val f = File(dir, name.replace(Regex("[^\\p{L}\\p{N} ._-]"), "").trim().ifEmpty { "carattere.ttf" }); val t = File(dir, f.name + ".tmp"); t.writeBytes(b)
        if (runCatching { Typeface.Builder(t).build() }.getOrNull() == null) { t.delete(); error(tr("Carattere non leggibile")) }
        check(t.renameTo(f)); val id = "file:fonts/${f.name}"; faces.remove(id); return id
    }
    @Synchronized fun remove(id: String) { if (id.startsWith("file:fonts/")) { File(root, id.removePrefix("file:")).delete(); faces.remove(id) } }

    companion object {
        val builtIn get() = listOf("sans" to tr("Lineare"), "serif" to tr("Graziato"), "condensed" to tr("Stretto"), "mono" to tr("Fisso"), "cursive" to tr("Corsivo"))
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
        textAlign = Paint.Align.LEFT
        if (s.outline > 0) { style = Paint.Style.STROKE; strokeWidth = s.outline * s.size; strokeJoin = Paint.Join.ROUND }
    }

    /** Un pezzo di scritta e dove si appoggia; [y] è la linea di base. */
    class Run(val text: String, val x: Float, val y: Float)
    /** La scritta già impaginata: i pezzi, le righe da tirare sotto (inizio, fine, altezza) e l'ingombro. */
    class Page(val runs: List<Run>, val rules: List<FloatArray>, val box: RectF)

    private fun eastern(t: String) = t.any { it in '\u3040'..'\u30FF' || it in '\u3400'..'\u9FFF' || it in '\uAC00'..'\uD7AF' }
    /** Le lettere come si vedono: un accento o un'emoji composta restano interi. */
    private fun letters(t: String): List<String> { val b = java.text.BreakIterator.getCharacterInstance(); b.setText(t); val o = ArrayList<String>(); var i = b.first(); while (true) { val n = b.next(); if (n == java.text.BreakIterator.DONE) return o; o += t.substring(i, n); i = n } }

    /** Impagina il testo: l'origine sta in alto, sul lato da cui si allinea (a sinistra se è giustificato). */
    private fun page(s: TextSpec, p: Paint): Page { val f = p.fontMetrics; val h = f.descent - f.ascent; val lines = s.text.lines(); val runs = ArrayList<Run>(); val rules = ArrayList<FloatArray>()
        // Una riga giustificata si allarga fino alla più lunga; l'ultima di ogni paragrafo resta com'è.
        fun last(i: Int) = i == lines.lastIndex || lines[i + 1].isBlank()
        if (!s.vertical) { val lh = h * s.leading; val ws = lines.map { p.measureText(it) }; val w = ws.max(); val left = when (s.align) { 1 -> -w / 2; 2 -> -w; else -> 0f }
            lines.forEachIndexed { i, l -> val y = lh * i - f.ascent; val words = l.trim().split(Regex("\\s+")); val full = s.align == 3 && !last(i) && words.size > 1
                val x = when (s.align) { 1 -> -ws[i] / 2; 2 -> -ws[i]; else -> 0f }
                if (full) { val each = words.map { p.measureText(it) }; val gap = (w - each.sum()) / (words.size - 1); var at = 0f; words.forEachIndexed { k, t -> runs += Run(t, at, y); at += each[k] + gap } } else if (l.isNotEmpty()) runs += Run(l, x, y)
                if (s.underline && l.isNotBlank()) rules += floatArrayOf(x, x + if (full) w else ws[i], y + f.descent * .45f) }
            return Page(runs, rules, RectF(left, 0f, left + w, lh * (lines.size - 1) + h)) }
        val cells = lines.map(::letters); val step = h * .82f * (1f + s.tracking); val cw = max(s.size, cells.flatten().maxOfOrNull { p.measureText(it) } ?: 0f); val col = cw * 1.1f * s.leading; val dir = if (eastern(s.text)) -1 else 1
        val tall = max(1, cells.maxOf { it.size }) * step; val top = when (s.align) { 1 -> -tall / 2; 2 -> -tall; else -> 0f }
        cells.forEachIndexed { i, c -> val cx = (cw / 2 + col * i) * dir; val gaps = c.count { it.isBlank() }; val stretch = if (s.align == 3 && !last(i) && gaps > 0) (tall - c.size * step) / gaps else 0f; var y = when (s.align) { 1 -> -c.size * step / 2; 2 -> -c.size * step; else -> 0f }; val from = y
            for (t in c) { if (!t.isBlank()) runs += Run(t, cx - p.measureText(t) / 2, y + (step - h) / 2 - f.ascent) else y += stretch; y += step }
            if (s.underline && c.isNotEmpty()) rules += floatArrayOf(from, y, cx + cw * .5f * dir) }
        val wide = cw + col * (lines.size - 1); return Page(runs, rules, RectF(if (dir > 0) 0f else -wide, top, if (dir > 0) wide else 0f, top + tall)) }

    /** Ingombro nelle coordinate del testo. */
    fun bounds(s: TextSpec, face: Typeface): RectF = page(s, paint(s, face)).box

    /** Disegna il testo nei riquadri della tela [d], direttamente alla dimensione finale. */
    fun tiles(d: Doc, s: TextSpec, face: Typeface): Array<Tile?> {
        val out = arrayOfNulls<Tile>(d.tileCount); if (s.text.isBlank()) return out
        val p = paint(s, face); val pg = page(s, p); val m = Matrix().apply { setValues(floatArrayOf(s.m[0], s.m[2], s.m[4], s.m[1], s.m[3], s.m[5], 0f, 0f, 1f)) }
        // Sporgenze di corsivi e svolazzi: un margine largo costa solo qualche riquadro vuoto in più.
        val b = RectF(pg.box).apply { inset(-s.size, -s.size * .6f) }; m.mapRect(b); val r = IRect(floor(b.left).toInt(), floor(b.top).toInt(), ceil(b.right).toInt(), ceil(b.bottom).toInt()).clip(d.w, d.h); if (r.isEmpty) return out
        val cs = ColorSpace.get(if (d.space.p3) ColorSpace.Named.DISPLAY_P3 else ColorSpace.Named.SRGB); p.setColor(Color.pack((s.color shr 16 and 255) / 255f, (s.color shr 8 and 255) / 255f, (s.color and 255) / 255f, 1f, cs))
        for (y in r.t / TILE..(r.b - 1) / TILE) for (x in r.l / TILE..(r.r - 1) / TILE) { val i = y * d.cols + x; val q = d.tileRect(i)
            val bmp = Bitmap.createBitmap(q.w, q.h, if (d.depth == 16) Bitmap.Config.RGBA_F16 else Bitmap.Config.ARGB_8888, true, cs); val c = Canvas(bmp)
            c.translate(-q.l.toFloat(), -q.t.toFloat()); c.concat(m); for (t in pg.runs) c.drawText(t.text, t.x, t.y, p); if (pg.rules.isNotEmpty()) { val q = Paint(p).apply { style = Paint.Style.FILL }; val th = s.size * if (s.outline > 0) s.outline else if (s.bold) .075f else .05f
                for (u in pg.rules) if (s.vertical) c.drawRect(u[2] - th / 2, u[0], u[2] + th / 2, u[1], q) else c.drawRect(u[0], u[2], u[1], u[2] + th, q) }
            out[i] = tile(bmp, d.depth); bmp.recycle() }
        return out
    }

    /** Pixel di una bitmap (stesso spazio colore della tela) come riquadro. */
    fun tile(b: Bitmap, depth: Int): Tile? { val bb = ByteBuffer.allocate(b.rowBytes * b.height); b.copyPixelsToBuffer(bb); val a = bb.array()
        if (depth == 16) for (i in 0 until a.size / 2) { val h = (a[i * 2].toInt() and 255) or ((a[i * 2 + 1].toInt() and 255) shl 8); if (h > Half.ONE) { val v = if (h >= 0x8000) 0 else Half.ONE; a[i * 2] = v.toByte(); a[i * 2 + 1] = (v ushr 8).toByte() } }
        return Tile.of(a) }
}
