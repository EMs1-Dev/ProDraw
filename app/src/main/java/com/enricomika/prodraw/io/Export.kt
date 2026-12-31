package com.enricomika.prodraw.io

import com.enricomika.prodraw.tr
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.ColorSpace
import com.enricomika.prodraw.engine.Blend
import com.enricomika.prodraw.engine.Doc
import com.enricomika.prodraw.engine.Group
import com.enricomika.prodraw.engine.Layer
import com.enricomika.prodraw.engine.Node
import com.enricomika.prodraw.engine.Press
import com.enricomika.prodraw.engine.Space
import com.enricomika.prodraw.engine.TextArt
import com.enricomika.prodraw.engine.Tile
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

enum class Format(val raw: String, val ext: String, val mime: String, private val hint: String, val moving: Boolean = false, val solid: Boolean = false) {
    PNG("PNG", "png", "image/png", "Alta qualità, tiene la trasparenza"),
    JPEG("JPEG", "jpg", "image/jpeg", "File leggero, senza livelli"),
    PSD("PSD", "psd", "image/vnd.adobe.photoshop", "Con livelli, maschere e fusioni"),
    ORA("OpenRaster", "ora", "image/openraster", "Con livelli, per Krita, GIMP e MyPaint"),
    LAYERS("Livelli separati", "zip", "application/zip", "Un PNG per ogni livello visibile, in un archivio"),
    TIFF("TIFF", "tif", "image/tiff", "Senza perdite, per la stampa"),
    PDF("PDF", "pdf", "application/pdf", "Una pagina, per la stampa"),
    MP4("Video MP4", "mp4", "video/mp4", "Si vede ovunque, senza trasparenza", moving = true),
    WEBM("Video WebM trasparente", "webm", "video/webm", "Senza sfondo, per il montaggio e il web", moving = true),
    GIF("GIF animata", "gif", "image/gif", "Per il web e le chat, 255 colori per fotogramma", moving = true),
    APNG("PNG animato", "png", "image/png", "Colori pieni e trasparenza", moving = true),
    FRAMES("Fotogrammi PNG", "zip", "application/zip", "Un'immagine per fotogramma, in un archivio", moving = true),
    GLB("Modello GLB", "glb", "model/gltf-binary", "Modello, texture e materiali in un solo file", solid = true),
    USDZ("Modello USDZ", "usdz", "model/vnd.usdz+zip", "Per iPhone, iPad e i programmi che leggono USD", solid = true),
    OBJ("Modello OBJ", "zip", "application/zip", "OBJ, materiale e texture in un archivio", solid = true),
    TEXTURES("Texture separate", "zip", "application/zip", "Per ogni parte un PNG del colore, del metallo e della ruvidità, più rilievo e ombre se ci sono", solid = true),
    VIEW("Immagine della vista 3D", "png", "image/png", "Il modello come lo vedi, su sfondo trasparente", solid = true),;
    val label get() = tr(raw); val note get() = tr(hint) }

object Export {
    /** Pixel RGBA premoltiplicati di un livello intero. */
    private fun pixels(d: Doc, t: Array<Tile?>, bpp: Int): ByteArray {
        val o = ByteArray(d.w * d.h * bpp)
        for (i in t.indices) { val b = t[i]?.raw() ?: continue; val r = d.tileRect(i); for (y in 0 until r.h) System.arraycopy(b, y * r.w * bpp, o, ((r.t + y) * d.w + r.l) * bpp, r.w * bpp) }
        return o
    }

    val SRGB: ColorSpace = ColorSpace.get(ColorSpace.Named.SRGB)
    val P3: ColorSpace = ColorSpace.get(ColorSpace.Named.DISPLAY_P3)
    private val Space.android get() = if (p3) P3 else SRGB
    /** Le immagini a 16 bit in sRGB arrivano come "sRGB esteso", che si dichiara a gamma ampia senza esserlo. */
    private val EXTENDED = listOf(ColorSpace.Named.EXTENDED_SRGB, ColorSpace.Named.LINEAR_EXTENDED_SRGB).map { ColorSpace.get(it) }
    fun isWide(b: Bitmap) = b.colorSpace?.let { it.isWideGamut && it.model == ColorSpace.Model.RGB && it !in EXTENDED } == true
    /** Un colore del documento, con il suo spazio. */
    fun color(c: Int, cs: ColorSpace) = Color.pack((c shr 16 and 255) / 255f, (c shr 8 and 255) / 255f, (c and 255) / 255f, 1f, cs)

    fun onWhite(image: Bitmap) = Bitmap.createBitmap(image.width, image.height, Bitmap.Config.ARGB_8888, true, image.colorSpace ?: SRGB).also { b -> android.graphics.Canvas(b).apply { drawColor(-1); drawBitmap(image, 0f, 0f, null) } }

    /** Con [press] i formati di stampa (TIFF e PDF) escono in CMYK con il profilo incorporato. [deep]: immagine finale a 16 bit, se il disegno lo è. */
    fun write(f: Format, d: Doc, image: Bitmap, out: OutputStream, press: Press? = null, deep: Array<Tile?>? = null, author: String = "", pdf: PdfQuality = PdfQuality.BEST) {
        when (f) {
            Format.TIFF -> Print.tiff(d, image, press, out, deep, author)
            Format.PNG -> Credit.png(out, author).let { o -> if (deep != null) Deep.png(d, deep, o) else image.compress(Bitmap.CompressFormat.PNG, 100, o) }
            Format.JPEG -> {
                val b = onWhite(image)
                b.compress(Bitmap.CompressFormat.JPEG, 95, Credit.jpeg(out, author)); b.recycle() }
            Format.PDF -> Print.Book(out, press, d.space.p3, d.dpi, author, pdf).run { page(image); finish() }
            Format.ORA -> ora(d, image, out, deep)
            Format.LAYERS -> layers(d, out)
            Format.MP4, Format.WEBM, Format.GIF, Format.APNG, Format.FRAMES -> error(tr("Serve un'animazione"))
            Format.GLB, Format.USDZ, Format.OBJ, Format.TEXTURES, Format.VIEW -> error(tr("Serve un modello"))
            Format.PSD -> Psd.write(d, deep ?: tiles(d.w, d.h, image, 0, 0, d.space, 8), out)
        }
        out.flush()
    }

    // ---- OpenRaster ----

    private fun bitmap(d: Doc, l: Layer): Bitmap {
        val p = pixels(d, l.tiles, 4)
        if (l.mask != null && l.maskOn) { val m = pixels(d, l.mask, 1); for (i in m.indices) { val k = m[i].toInt() and 255; if (k != 255) for (c in 0..3) p[i * 4 + c] = ((p[i * 4 + c].toInt() and 255) * k / 255).toByte() } }
        return Bitmap.createBitmap(d.w, d.h, Bitmap.Config.ARGB_8888, true, d.space.android).apply { copyPixelsFromBuffer(ByteBuffer.wrap(p)) }
    }

    /** Un PNG grande come la tela per ogni livello che si vede, numerati dal basso; i gruppi diventano cartelle. Restano fuori opacità e fusione, che un'immagine da sola non può dire. */
    private fun layers(d: Doc, out: OutputStream) { val z = ZipOutputStream(out).apply { setLevel(1) }; val l = d.layers.filter { d.shown(it) }; check(l.isNotEmpty()) { tr("nessun livello visibile") }; fun clean(s: String) = s.replace(Regex("[^\\p{L}\\p{N} _-]"), "").trim().take(60).ifEmpty { tr("Senza nome") }
        l.forEachIndexed { i, x -> var path = ""; var g = x.group; while (g != 0) { val o = d.groups.firstOrNull { it.id == g } ?: break; path = clean(o.name) + "/" + path; g = o.parent }
            z.putNextEntry(ZipEntry(path + "%02d ".format(i + 1) + clean(x.name) + (if (x.material) " (${tr("materiale")})" else "") + ".png")); if (d.depth == 16) Deep.png(d, x.tiles, z, x.mask?.takeIf { x.maskOn }) else bitmap(d, x).let { b -> b.compress(Bitmap.CompressFormat.PNG, 100, z); b.recycle() }; z.closeEntry() }
        z.finish() }

    private fun png(b: Bitmap) = ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace("\"", "&quot;")

    private fun ora(d: Doc, image: Bitmap, out: OutputStream, deep: Array<Tile?>?) {
        val z = ZipOutputStream(out)
        fun put(n: String, b: ByteArray, stored: Boolean = false) {
            val e = ZipEntry(n); if (stored) { e.method = ZipEntry.STORED; e.size = b.size.toLong(); e.compressedSize = e.size; e.crc = CRC32().apply { update(b) }.value }
            z.putNextEntry(e); z.write(b); z.closeEntry()
        }
        put("mimetype", "image/openraster".toByteArray(), true)
        val x = StringBuilder("<?xml version='1.0' encoding='UTF-8'?>\n<image version=\"0.0.3\" w=\"${d.w}\" h=\"${d.h}\" xres=\"${d.dpi}\" yres=\"${d.dpi}\">\n<stack>\n")
        fun attrs(n: Node, op: String) = "name=\"${esc(n.name)}\" x=\"0\" y=\"0\" opacity=\"${n.opacity}\" visibility=\"${if (if (n is Node.Leaf) n.layer.visible else (n as Node.Branch).group.visible) "visible" else "hidden"}\" composite-op=\"$op\"${if (n.blend == Blend.SHADE) " prodraw-op=\"shade\"" else ""}"
        fun put(n: Node) { when (n) {
            is Node.Leaf -> { val l = n.layer; x.append("<layer src=\"data/layer${l.id}.png\" ${attrs(n, if (l.clip && l.blend == Blend.NORMAL) "svg:src-atop" else l.blend.ora)}/>\n"); if (d.depth == 16) put("data/layer${l.id}.png", ByteArrayOutputStream().also { o -> Deep.png(d, l.tiles, o, l.mask?.takeIf { l.maskOn }) }.toByteArray()) else { val b = bitmap(d, l); put("data/layer${l.id}.png", png(b)); b.recycle() } }
            is Node.Branch -> { x.append("<stack ${attrs(n, n.blend.ora)} isolation=\"${if (n.group.blend == null) "auto" else "isolate"}\">\n"); n.children.reversed().forEach { put(it) }; x.append("</stack>\n") } } }
        d.tree.reversed().forEach { put(it) }
        if (d.backgroundVisible) {
            val b = Bitmap.createBitmap(d.w, d.h, Bitmap.Config.ARGB_8888, true, d.space.android); b.eraseColor(color(d.background, d.space.android)); put("data/background.png", png(b)); b.recycle()
            x.append("<layer name=\"Sfondo\" src=\"data/background.png\" x=\"0\" y=\"0\" opacity=\"1.0\" visibility=\"visible\" composite-op=\"svg:src-over\"/>\n")
        }
        x.append("</stack>\n</image>\n")
        put("stack.xml", x.toString().toByteArray()); val merged = if (deep != null) ByteArrayOutputStream().also { Deep.png(d, deep, it) }.toByteArray() else png(image); put("mergedimage.png", merged)
        val k = 256f / maxOf(d.w, d.h); val t = if (k < 1) Bitmap.createScaledBitmap(image, (d.w * k).toInt().coerceAtLeast(1), (d.h * k).toInt().coerceAtLeast(1), true) else image
        put("Thumbnails/thumbnail.png", png(t)); z.finish()
    }

    /** Apre un file .ora: ogni livello PNG diventa un livello. Con [deepOk] i PNG a 16 bit restano tali. */
    fun readOra(i: InputStream, deepOk: Boolean = false): Doc {
        val files = HashMap<String, ByteArray>(); var total = 0L
        ZipInputStream(i).use { z -> while (true) { val e = z.nextEntry ?: break; if (e.name == "stack.xml" || e.name.startsWith("data/")) { val b = z.readBytes(); total += b.size; check(total < 512L shl 20) { tr("File troppo grande") }; files[e.name] = b } } }
        val p = android.util.Xml.newPullParser().apply { setInput((files["stack.xml"] ?: error(tr("File OpenRaster non valido"))).inputStream(), null) }
        var w = 0; var h = 0; var dpi = 300; val layers = ArrayList<Layer>(); var id = 1; val groups = ArrayList<Group>(); val inside = ArrayList<Int>(); var space: Space? = null; var depth = 0
        while (p.next() != org.xmlpull.v1.XmlPullParser.END_DOCUMENT) {
            if (p.eventType == org.xmlpull.v1.XmlPullParser.END_TAG && p.name == "stack") inside.removeLastOrNull()
            if (p.eventType != org.xmlpull.v1.XmlPullParser.START_TAG) continue
            fun a(n: String) = p.getAttributeValue(null, n)
            if (p.name == "image") { w = a("w").toInt(); h = a("h").toInt(); dpi = a("xres")?.toFloatOrNull()?.toInt() ?: 300; check(w in 1..16384 && h in 1..16384) { tr("Dimensioni non valide") } }
            if (p.name == "stack") {
                if (inside.isEmpty()) inside += 0
                else { val op = a("composite-op"); groups += Group(id, a("name") ?: tr("Gruppo"), inside.last(), a("visibility") != "hidden", a("opacity")?.toFloatOrNull() ?: 1f, if (a("isolation") == "isolate" || op != null && op != "svg:src-over") Blend.SHADE.takeIf { a("prodraw-op") == "shade" } ?: Blend.entries.firstOrNull { it.ora == op } ?: Blend.NORMAL else null); inside += id++ }
            }
            if (p.name == "layer") {
                val src = files[a("src") ?: ""] ?: continue; val b = android.graphics.BitmapFactory.decodeByteArray(src, 0, src.size) ?: continue
                val op = a("composite-op") ?: ""; val sp = space ?: (if (isWide(b)) Space.P3 else Space.SRGB).also { space = it }; if (depth == 0) depth = if (deepOk && b.config == Bitmap.Config.RGBA_F16) 16 else 8
                layers += Layer(id++, a("name") ?: tr("Livello %1", id), tiles(w, h, b, a("x")?.toFloatOrNull()?.toInt() ?: 0, a("y")?.toFloatOrNull()?.toInt() ?: 0, sp, depth), a("visibility") != "hidden", a("opacity")?.toFloatOrNull() ?: 1f,
                    Blend.SHADE.takeIf { a("prodraw-op") == "shade" } ?: Blend.entries.firstOrNull { it.ora == op } ?: Blend.NORMAL, clip = op == "svg:src-atop", group = inside.lastOrNull() ?: 0); b.recycle()
            }
        }
        check(layers.isNotEmpty()) { tr("Nessun livello nel file") }
        return Doc(w, h, layers.reversed(), layers.first().id, backgroundVisible = false, dpi = dpi, groups = groups, space = space ?: Space.SRGB, depth = depth).normalized()
    }

    fun fromBitmap(b: Bitmap, deepOk: Boolean = false): Doc { val sp = if (isWide(b)) Space.P3 else Space.SRGB; val n = if (deepOk && b.config == Bitmap.Config.RGBA_F16) 16 else 8; return Doc(b.width, b.height, listOf(Layer(1, tr("Immagine"), tiles(b.width, b.height, b, 0, 0, sp, n))), 1, space = sp, depth = n) }

    /** I pixel di un livello grande [w] × [h] con [b] intera e centrata. */
    fun placed(b: Bitmap, w: Int, h: Int, space: Space, depth: Int): Array<Tile?> { if (b.width == w && b.height == h) return tiles(w, h, b, 0, 0, space, depth); val k = minOf(w.toFloat() / b.width, h.toFloat() / b.height)
        val s = Bitmap.createScaledBitmap(b, (b.width * k + .5f).toInt().coerceIn(1, w), (b.height * k + .5f).toInt().coerceIn(1, h), true); return tiles(w, h, s, (w - s.width) / 2, (h - s.height) / 2, space, depth).also { if (s !== b) s.recycle() } }

    private fun tiles(w: Int, h: Int, b: Bitmap, x: Int, y: Int, space: Space, depth: Int): Array<Tile?> {
        val shell = Doc(w, h, emptyList(), 0); val s = if (depth == 16 || b.config == Bitmap.Config.ARGB_8888) b else b.copy(Bitmap.Config.ARGB_8888, false)
        // Stesso formato e stesso spazio colore: basta copiare le righe, che è molto più svelto del disegnare.
        if (depth == 8 && s.config == Bitmap.Config.ARGB_8888 && s.isPremultiplied && (s.colorSpace ?: SRGB) == space.android) { val a = ByteArray(s.rowBytes * s.height); s.copyPixelsToBuffer(ByteBuffer.wrap(a)); val line = s.rowBytes
            return Array(shell.tileCount) { i -> val r = shell.tileRect(i); val x0 = maxOf(r.l, x); val x1 = minOf(r.l + r.w, x + s.width); val o = ByteArray(r.w * r.h * 4)
                if (x1 > x0) for (yy in maxOf(r.t, y) until minOf(r.t + r.h, y + s.height)) System.arraycopy(a, (yy - y) * line + (x0 - x) * 4, o, ((yy - r.t) * r.w + x0 - r.l) * 4, (x1 - x0) * 4); Tile.of(o) } }
        return Array(shell.tileCount) { i -> val r = shell.tileRect(i); val t = Bitmap.createBitmap(r.w, r.h, if (depth == 16) Bitmap.Config.RGBA_F16 else Bitmap.Config.ARGB_8888, true, space.android); android.graphics.Canvas(t).drawBitmap(s, (x - r.l).toFloat(), (y - r.t).toFloat(), null)
            TextArt.tile(t, depth).also { t.recycle() } }
    }
}
