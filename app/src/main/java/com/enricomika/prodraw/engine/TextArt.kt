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
import kotlin.math.min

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
    /** Tutto maiuscolo: cambia solo come si vede, il testo resta com'è scritto. */
    val caps: Boolean = false,
    /** Spessore delle lettere, da 100 a 900; 0 se decide [bold]. */
    val weight: Int = 0,
    /** Spazio in più dopo una lettera e quanto una lettera sta sopra la riga, in parti del corpo del carattere. La chiave è il posto della lettera in [text]. */
    val kern: Map<Int, Float> = emptyMap(),
    val rise: Map<Int, Float> = emptyMap(),
) {
    /** Il peso che si vede. */
    val heft get() = if (weight > 0) weight else if (bold) 700 else 400
    /** Lo stesso testo riscritto: i ritocchi restano sulle loro lettere, e quelli delle lettere tolte spariscono. */
    fun typed(n: String): TextSpec { if (n == text) return this; if (kern.isEmpty() && rise.isEmpty()) return copy(text = n)
        val a = text.commonPrefixWith(n).length; val z = text.substring(a).commonSuffixWith(n.substring(a)).length; val by = n.length - text.length
        fun move(m: Map<Int, Float>) = m.mapNotNull { (k, v) -> if (k < a) k to v else if (k >= text.length - z) k + by to v else null }.toMap()
        return copy(text = n, kern = move(kern), rise = move(rise)) }
    /** Ritocca le lettere [at]; un valore nullo toglie il ritocco. */
    fun kerned(at: IntRange, v: Float) = copy(kern = tweak(kern, at, v))
    fun raised(at: IntRange, v: Float) = copy(rise = tweak(rise, at, v))
    private fun tweak(m: Map<Int, Float>, at: IntRange, v: Float) = if (kotlin.math.abs(v) < .004f) m - at.toSet() else m + at.filter { it in text.indices }.associateWith { v }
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
        else -> if (id.startsWith("file:")) runCatching { Typeface.Builder(File(root, id.removePrefix("file:"))).build() }.getOrNull()?.also { TextArt.loose += it } ?: Typeface.SANS_SERIF else Typeface.SANS_SERIF } }

    /** Aggiunge un file .ttf o .otf e ne restituisce il nome interno. */
    @Synchronized fun add(b: ByteArray, name: String): String {
        val tag = if (b.size > 12) String(b, 0, 4, Charsets.ISO_8859_1) else ""; check(tag == "OTTO" || tag == "true" || tag == "ttcf" || tag == "\u0000\u0001\u0000\u0000") { tr("Non è un carattere .ttf o .otf") }
        weighed.clear(); dir.mkdirs(); val f = File(dir, name.replace(Regex("[^\\p{L}\\p{N} ._-]"), "").trim().ifEmpty { "carattere.ttf" }); val t = File(dir, f.name + ".tmp"); t.writeBytes(b)
        if (runCatching { Typeface.Builder(t).build() }.getOrNull() == null) { t.delete(); error(tr("Carattere non leggibile")) }
        check(t.renameTo(f)); val id = "file:fonts/${f.name}"; faces.remove(id); return id
    }
    @Synchronized fun remove(id: String) { if (id.startsWith("file:fonts/")) { File(root, id.removePrefix("file:")).delete(); faces.remove(id) } }

    private val weighed = HashMap<String, List<Int>>()
    /** I pesi davvero diversi di un carattere: si scrive una parola con ognuno e si guarda quanto inchiostro lascia. */
    @Synchronized fun weights(id: String): List<Int> = weighed.getOrPut(id) { val f = face(id); val b = Bitmap.createBitmap(320, 64, Bitmap.Config.ALPHA_8); val c = Canvas(b); val px = ByteBuffer.allocate(b.rowBytes * b.height)
        val ink = (100..900 step 100).map { w -> b.eraseColor(0); c.drawText("Hamburg 0123", 4f, 46f, Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 40f; TextArt.dress(this, f, w, false) }); px.rewind(); b.copyPixelsToBuffer(px); w to px.array().sumOf { it.toInt() and 255 } }
        b.recycle(); ink.groupBy { it.second }.values.map { g -> val l = g.map { it.first }; if (400 in l) 400 else if (700 in l) 700 else l.first() }.sorted() }

    companion object {
        /** I nomi dei pesi, da 100 a 900. */
        val weightNames get() = listOf(tr("Sottilissimo"), tr("Extra leggero"), tr("Leggero"), tr("Normale"), tr("Medio"), tr("Semigrassetto"), tr("Grassetto"), tr("Extra grassetto"), tr("Nerissimo"))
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
    /** I caratteri che vengono da un file: quelli di sistema accettano la regolazione del peso senza cambiare davvero. */
    internal val loose: MutableSet<Typeface> = java.util.Collections.synchronizedSet(java.util.Collections.newSetFromMap(java.util.WeakHashMap()))
    /** Il carattere con un certo peso: scelto nella famiglia, o regolato dentro un file a peso variabile. */
    internal fun dress(p: Paint, face: Typeface, weight: Int, italic: Boolean) { p.typeface = face; if (face in loose && runCatching { p.setFontVariationSettings("'wght' $weight") }.getOrDefault(false)) { if (italic) p.textSkewX = -.25f } else p.typeface = Typeface.create(face, weight, italic) }

    private fun paint(s: TextSpec, face: Typeface) = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        if (s.weight > 0) dress(this, face, s.weight, s.italic) else typeface = Typeface.create(face, (if (s.bold) Typeface.BOLD else 0) or (if (s.italic) Typeface.ITALIC else 0)); textSize = s.size; letterSpacing = s.tracking; hinting = Paint.HINTING_OFF
        textAlign = Paint.Align.LEFT
        if (s.outline > 0) { style = Paint.Style.STROKE; strokeWidth = s.outline * s.size; strokeJoin = Paint.Join.ROUND }
    }

    /** Un pezzo di scritta e dove si appoggia; [y] è la linea di base. */
    class Run(val text: String, val x: Float, val y: Float)
    /** La scritta già impaginata: i pezzi, le righe da tirare sotto (inizio, fine, altezza) e l'ingombro. */
    class Page(val runs: List<Run>, val rules: List<FloatArray>, val box: RectF)

    private fun eastern(t: String) = t.any { it in '\u3040'..'\u30FF' || it in '\u3400'..'\u9FFF' || it in '\uAC00'..'\uD7AF' }
    /** Le lettere come si vedono: un accento o un'emoji composta restano interi. */
    internal fun letters(t: String): List<String> { val b = java.text.BreakIterator.getCharacterInstance(); b.setText(t); val o = ArrayList<String>(); var i = b.first(); while (true) { val n = b.next(); if (n == java.text.BreakIterator.DONE) return o; o += t.substring(i, n); i = n } }

    /** Una riga come si vede: [at] dice di quale lettera del testo è ogni segno, perché in maiuscolo una può diventare due. */
    private class Line(val t: String, val at: IntArray)
    private fun lines(s: TextSpec): List<Line> { val o = ArrayList<Line>(); var i = 0
        for (l in s.text.lines()) { if (!s.caps) o += Line(l, IntArray(l.length) { i + it }) else { val b = StringBuilder(); val at = ArrayList<Int>(); var k = 0
                while (k < l.length) { val n = Character.charCount(l.codePointAt(k)); val up = l.substring(k, k + n).uppercase(java.util.Locale.ROOT); b.append(up); repeat(up.length) { at += i + k + min(it, n - 1) }; k += n }; o += Line(b.toString(), at.toIntArray()) }
            i += l.length; if (s.text.startsWith("\r\n", i)) i += 2 else i++ }
        return o }

    /** Un pezzo di riga da [from] a [to]. Si spezza solo dove una lettera è ritoccata: altrove restano le legature e lo spazio fra le coppie del carattere. */
    private class Strip(val bits: List<Triple<String, Float, Float>>, val w: Float)
    private fun strip(s: TextSpec, p: Paint, l: Line, from: Int = 0, to: Int = l.t.length): Strip { val t = l.t.substring(from, to); val full = p.measureText(t); if (t.isEmpty()) return Strip(emptyList(), 0f)
        // Le scritture da destra a sinistra restano intere: spezzarle ne cambierebbe l'ordine.
        if (s.kern.isEmpty() && s.rise.isEmpty() || java.text.Bidi.requiresBidi(t.toCharArray(), 0, t.length)) return Strip(listOf(Triple(t, 0f, 0f)), full)
        val bits = ArrayList<Triple<String, Float, Float>>(); var extra = 0f; var i = 0; var start = 0; var head = 0; val cells = letters(t)
        // Dove comincia un pezzo si misura con la sua prima lettera: così resta lo spazio che il carattere vuole fra coppie come A e V.
        fun at() = if (start == 0) 0f else p.measureText(t, 0, head) - p.measureText(t, start, head)
        fun up(k: Int) = s.rise[l.at[from + k]] ?: 0f
        cells.forEachIndexed { n, c -> val e = i + c.length; if (i == start) head = e; val gap = s.kern[l.at[from + e - 1]] ?: 0f; val end = n == cells.lastIndex
            if (end || gap != 0f || up(e) != up(i)) { bits += Triple(t.substring(start, e), at() + extra, up(start) * s.size); start = e; if (!end) extra += gap * s.size }; i = e }
        return Strip(bits, full + extra) }

    /** Impagina il testo: l'origine sta in alto, sul lato da cui si allinea (a sinistra se è giustificato). */
    private fun page(s: TextSpec, p: Paint): Page { val f = p.fontMetrics; val h = f.descent - f.ascent; val rows = lines(s); val lines = rows.map { it.t }; val runs = ArrayList<Run>(); val rules = ArrayList<FloatArray>()
        // Una riga giustificata si allarga fino alla più lunga; l'ultima di ogni paragrafo resta com'è.
        fun last(i: Int) = i == lines.lastIndex || lines[i + 1].isBlank()
        if (!s.vertical) { val lh = h * s.leading; val strips = rows.map { strip(s, p, it) }; val ws = strips.map { it.w }; val w = ws.max(); val left = when (s.align) { 1 -> -w / 2; 2 -> -w; else -> 0f }
            lines.forEachIndexed { i, l -> val y = lh * i - f.ascent; val words = Regex("\\S+").findAll(l).map { strip(s, p, rows[i], it.range.first, it.range.last + 1) }.toList(); val full = s.align == 3 && !last(i) && words.size > 1; fun put(q: Strip, x: Float) = q.bits.forEach { (t, dx, up) -> runs += Run(t, x + dx, y - up) }
                val x = when (s.align) { 1 -> -ws[i] / 2; 2 -> -ws[i]; else -> 0f }
                if (full) { val gap = (w - words.sumOf { it.w.toDouble() }.toFloat()) / (words.size - 1); var at = 0f; for (q in words) { put(q, at); at += q.w + gap } } else put(strips[i], x)
                if (s.underline && l.isNotBlank()) rules += floatArrayOf(x, x + if (full) w else ws[i], y + f.descent * .45f) }
            return Page(runs, rules, RectF(left, 0f, left + w, lh * (lines.size - 1) + h)) }
        val cells = lines.map(::letters); val step = h * .82f * (1f + s.tracking); val cw = max(s.size, cells.flatten().maxOfOrNull { p.measureText(it) } ?: 0f); val col = cw * 1.1f * s.leading; val dir = if (eastern(s.text)) -1 else 1
        val offs = cells.mapIndexed { i, c -> var k = 0; c.map { t -> k += t.length; rows[i].at[k - 1] } }; fun more(i: Int) = offs[i].dropLast(1).sumOf { (s.kern[it] ?: 0f).toDouble() }.toFloat() * s.size
        val long = cells.indices.map { cells[it].size * step + more(it) }; val tall = max(step, long.max()); val top = when (s.align) { 1 -> -tall / 2; 2 -> -tall; else -> 0f }
        cells.forEachIndexed { i, c -> val cx = (cw / 2 + col * i) * dir; val gaps = c.count { it.isBlank() }; val stretch = if (s.align == 3 && !last(i) && gaps > 0) (tall - long[i]) / gaps else 0f; var y = when (s.align) { 1 -> -long[i] / 2; 2 -> -long[i]; else -> 0f }; val from = y
            c.forEachIndexed { n, t -> val o = offs[i][n]; if (!t.isBlank()) runs += Run(t, cx - p.measureText(t) / 2 + (s.rise[o] ?: 0f) * s.size, y + (step - h) / 2 - f.ascent) else y += stretch; y += step + if (n < c.lastIndex) (s.kern[o] ?: 0f) * s.size else 0f }
            if (s.underline && c.isNotEmpty()) rules += floatArrayOf(from, y, cx + cw * .5f * dir) }
        val wide = cw + col * (lines.size - 1); return Page(runs, rules, RectF(if (dir > 0) 0f else -wide, top, if (dir > 0) wide else 0f, top + tall)) }

    /** Ingombro nelle coordinate del testo. */
    fun bounds(s: TextSpec, face: Typeface): RectF = page(s, paint(s, face)).box

    /** Disegna il testo nei riquadri della tela [d], direttamente alla dimensione finale. */
    fun tiles(d: Doc, s: TextSpec, face: Typeface): Array<Tile?> {
        val out = arrayOfNulls<Tile>(d.tileCount); if (s.text.isBlank()) return out
        val p = paint(s, face); val pg = page(s, p); val m = Matrix().apply { setValues(floatArrayOf(s.m[0], s.m[2], s.m[4], s.m[1], s.m[3], s.m[5], 0f, 0f, 1f)) }
        // Sporgenze di corsivi e svolazzi: un margine largo costa solo qualche riquadro vuoto in più.
        val b = RectF(pg.box).apply { val up = (s.rise.values.maxOfOrNull { kotlin.math.abs(it) } ?: 0f) * s.size; inset(-s.size - up, -s.size * .6f - up) }; m.mapRect(b); val r = IRect(floor(b.left).toInt(), floor(b.top).toInt(), ceil(b.right).toInt(), ceil(b.bottom).toInt()).clip(d.w, d.h); if (r.isEmpty) return out
        val cs = ColorSpace.get(if (d.space.p3) ColorSpace.Named.DISPLAY_P3 else ColorSpace.Named.SRGB); p.setColor(Color.pack((s.color shr 16 and 255) / 255f, (s.color shr 8 and 255) / 255f, (s.color and 255) / 255f, 1f, cs))
        for (y in r.t / TILE..(r.b - 1) / TILE) for (x in r.l / TILE..(r.r - 1) / TILE) { val i = y * d.cols + x; val q = d.tileRect(i)
            val bmp = Bitmap.createBitmap(q.w, q.h, if (d.depth == 16) Bitmap.Config.RGBA_F16 else Bitmap.Config.ARGB_8888, true, cs); val c = Canvas(bmp)
            c.translate(-q.l.toFloat(), -q.t.toFloat()); c.concat(m); for (t in pg.runs) c.drawText(t.text, t.x, t.y, p); if (pg.rules.isNotEmpty()) { val q = Paint(p).apply { style = Paint.Style.FILL }; val th = s.size * if (s.outline > 0) s.outline else if (s.heft >= 600) .075f else .05f
                for (u in pg.rules) if (s.vertical) c.drawRect(u[2] - th / 2, u[0], u[2] + th / 2, u[1], q) else c.drawRect(u[0], u[2], u[1], u[2] + th, q) }
            out[i] = tile(bmp, d.depth); bmp.recycle() }
        return out
    }

    /** Pixel di una bitmap (stesso spazio colore della tela) come riquadro. */
    fun tile(b: Bitmap, depth: Int): Tile? { val bb = ByteBuffer.allocate(b.rowBytes * b.height); b.copyPixelsToBuffer(bb); val a = bb.array()
        if (depth == 16) for (i in 0 until a.size / 2) { val h = (a[i * 2].toInt() and 255) or ((a[i * 2 + 1].toInt() and 255) shl 8); if (h > Half.ONE) { val v = if (h >= 0x8000) 0 else Half.ONE; a[i * 2] = v.toByte(); a[i * 2 + 1] = (v ushr 8).toByte() } }
        return Tile.of(a) }
}
