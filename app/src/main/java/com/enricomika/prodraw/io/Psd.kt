package com.enricomika.prodraw.io

import com.enricomika.prodraw.tr
import com.enricomika.prodraw.engine.Blend
import com.enricomika.prodraw.engine.Doc
import com.enricomika.prodraw.engine.Gamut
import com.enricomika.prodraw.engine.Group
import com.enricomika.prodraw.engine.Half
import com.enricomika.prodraw.engine.IRect
import com.enricomika.prodraw.engine.Layer
import com.enricomika.prodraw.engine.Node
import com.enricomika.prodraw.engine.Space
import com.enricomika.prodraw.engine.TILE
import com.enricomika.prodraw.engine.TextSpec
import com.enricomika.prodraw.engine.Tile
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.util.zip.Inflater

/** Il formato PSD, a 8 e 16 bit per canale. In lettura anche PSB, scala di grigi e CMYK. */
object Psd {

    // ==== scrittura ====

    private fun packBits(src: ByteArray, n: Int, out: ByteArrayOutputStream): Int {
        val start = out.size(); var i = 0
        while (i < n) {
            var run = 1; while (i + run < n && run < 128 && src[i + run] == src[i]) run++
            if (run > 1) { out.write(257 - run); out.write(src[i].toInt()); i += run }
            else { var k = 1; while (i + k < n && k < 128 && (i + k + 1 >= n || src[i + k] != src[i + k + 1])) k++; out.write(k - 1); out.write(src, i, k); i += k }
        }
        return out.size() - start
    }

    private class Plane(h: Int) { val counts = IntArray(h); val data = ByteArrayOutputStream()
        fun row(y: Int, b: ByteArray) { counts[y] = packBits(b, b.size, data) }
        fun counts(o: DataOutputStream) = counts.forEach { o.writeShort(it) }
        fun bytes(): ByteArray = ByteArrayOutputStream(data.size() + counts.size * 2 + 2).also { o -> DataOutputStream(o).apply { writeShort(1); counts(this); data.writeTo(this) } }.toByteArray() }

    private fun put(b: ByteArray, x: Int, deep: Boolean, v: Float) { if (deep) { val k = (v * 65535f + .5f).toInt().coerceIn(0, 65535); b[x * 2] = (k ushr 8).toByte(); b[x * 2 + 1] = k.toByte() } else b[x] = (v * 255f + .5f).toInt().coerceIn(0, 255).toByte() }

    /** Canali R, G, B, A compressi, una fascia di riquadri alla volta. Non premoltiplicati, oppure stesi sul bianco. */
    private fun colors(d: Doc, t: Array<Tile?>, white: Boolean = false): Array<Plane> {
        val deep = d.depth == 16; val out = Array(4) { Plane(d.h) }; val row = Array(4) { ByteArray(d.w * d.depth / 8) }; val v = FloatArray(4)
        for (ty in 0 until d.rows) { val raw = Array(d.cols) { t[ty * d.cols + it]?.raw() }
            for (y in ty * TILE until minOf(d.h, ty * TILE + TILE)) {
                for (tx in 0 until d.cols) { val r = d.tileRect(ty * d.cols + tx); val b = raw[tx]
                    if (b == null) { for (c in 0..3) java.util.Arrays.fill(row[c], r.l * d.depth / 8, r.r * d.depth / 8, if (white) -1 else 0); continue }
                    for (x in 0 until r.w) { val k = ((y - r.t) * r.w + x) * 4
                        for (c in 0..3) v[c] = if (deep) Half.get(b, (k + c) * 2) else (b[k + c].toInt() and 255) / 255f
                        val a = v[3]; for (c in 0..2) put(row[c], r.l + x, deep, if (white) v[c] + 1f - a else if (a > 0f) v[c] / a else 0f); put(row[3], r.l + x, deep, a) } }
                for (c in 0..3) out[c].row(y, row[c]) } }
        return out
    }

    private fun gray(d: Doc, t: Array<Tile?>): Plane { val deep = d.depth == 16; val out = Plane(d.h); val row = ByteArray(d.w * d.depth / 8)
        for (ty in 0 until d.rows) { val raw = Array(d.cols) { t[ty * d.cols + it]?.raw() }
            for (y in ty * TILE until minOf(d.h, ty * TILE + TILE)) { for (tx in 0 until d.cols) { val r = d.tileRect(ty * d.cols + tx); val b = raw[tx]; for (x in 0 until r.w) put(row, r.l + x, deep, if (b == null) 0f else (b[(y - r.t) * r.w + x].toInt() and 255) / 255f) }; out.row(y, row) } }
        return out }

    /** [merged]: riquadri dell'immagine finale, nello stesso formato dei livelli. */
    fun write(d: Doc, merged: Array<Tile?>, out: OutputStream) {
        val o = DataOutputStream(out); val deep = d.depth == 16
        o.writeBytes("8BPS"); o.writeShort(1); o.write(ByteArray(6)); o.writeShort(3); o.writeInt(d.h); o.writeInt(d.w); o.writeShort(d.depth); o.writeShort(3)
        o.writeInt(0)
        val res = ByteArrayOutputStream(); DataOutputStream(res).apply { writeBytes("8BIM"); writeShort(1005); writeShort(0); writeInt(16); writeInt(d.dpi shl 16); writeShort(1); writeShort(1); writeInt(d.dpi shl 16); writeShort(1); writeShort(1)
            if (d.space.p3) { val icc = Gamut.icc(true); writeBytes("8BIM"); writeShort(1039); writeShort(0); writeInt(icc.size); write(icc); if (icc.size % 2 != 0) writeByte(0) } }
        o.writeInt(res.size()); res.writeTo(o)
        class L(val name: String, val blend: String, val op: Int, val clip: Boolean, val vis: Boolean, val lock: Boolean, val ch: List<Pair<Int, ByteArray>>, val mask: Boolean, val maskOn: Boolean = true, val section: Int = 0, val locked: Boolean = false)
        val ls = ArrayList<L>()
        if (d.backgroundVisible) {
            fun solid(v: Int): ByteArray { val p = Plane(d.h); val r = ByteArray(d.w * d.depth / 8) { v.toByte() }; for (y in 0 until d.h) p.row(y, r); return p.bytes() }
            ls += L(tr("Sfondo"), "norm", 255, false, true, false, listOf(-1 to solid(255), 0 to solid(d.background shr 16), 1 to solid(d.background shr 8), 2 to solid(d.background)), false)
        }
        // Un gruppo è racchiuso tra due livelli vuoti: il segnaposto di chiusura sotto, il nome sopra.
        val none = listOf(-1, 0, 1, 2).map { it to ByteArray(2) }
        fun add(n: Node) {
            if (n is Node.Branch) { ls += L("</Layer group>", "norm", 255, false, true, false, none, false, section = 3); n.children.forEach { add(it) }
                ls += L(n.name, n.group.blend?.psd ?: "pass", (n.opacity * 255 + .5f).toInt(), false, n.group.visible, false, none, false, section = if (n.group.open) 1 else 2); return }
            val l = (n as Node.Leaf).layer; val p = colors(d, l.tiles); val ch = arrayListOf(-1 to p[3].bytes(), 0 to p[0].bytes(), 1 to p[1].bytes(), 2 to p[2].bytes())
            if (l.mask != null) ch += -2 to gray(d, l.mask).bytes()
            ls += L(l.name, l.blend.psd, (l.opacity * 255 + .5f).toInt(), l.clip, l.visible, l.alphaLock, ch, l.mask != null, l.maskOn, locked = l.locked)
        }
        d.tree.forEach { add(it) }
        val info = ByteArrayOutputStream(); DataOutputStream(info).apply {
            writeShort(ls.size)
            for (l in ls) {
                writeInt(0); writeInt(0); writeInt(if (l.section > 0) 0 else d.h); writeInt(if (l.section > 0) 0 else d.w); writeShort(l.ch.size); l.ch.forEach { (id, b) -> writeShort(id); writeInt(b.size) }
                writeBytes("8BIM"); writeBytes(if (l.blend == "pass") "norm" else l.blend); writeByte(l.op); writeByte(if (l.clip) 1 else 0); writeByte((if (l.vis) 0 else 2) or (if (l.lock) 1 else 0)); writeByte(0)
                val ex = ByteArrayOutputStream(); DataOutputStream(ex).apply {
                    if (l.mask) { writeInt(20); writeInt(0); writeInt(0); writeInt(d.h); writeInt(d.w); writeByte(255); writeByte(if (l.maskOn) 0 else 2); writeShort(0) } else writeInt(0)
                    writeInt(0)
                    val nm = l.name.toByteArray(Charsets.ISO_8859_1).take(255).toByteArray(); writeByte(nm.size); write(nm); repeat((4 - (nm.size + 1) % 4) % 4) { writeByte(0) }
                    val u = l.name.take(255); writeBytes("8BIM"); writeBytes("luni"); val len = 4 + u.length * 2; writeInt((len + 3) / 4 * 4); writeInt(u.length); writeChars(u); repeat((4 - len % 4) % 4) { writeByte(0) }
                    if (l.locked) { writeBytes("8BIM"); writeBytes("lspf"); writeInt(4); writeInt(7) }
                    if (l.section > 0) { writeBytes("8BIM"); writeBytes("lsct"); writeInt(12); writeInt(l.section); writeBytes("8BIM"); writeBytes(l.blend) }
                }
                writeInt(ex.size()); ex.writeTo(this)
            }
            ls.forEach { l -> l.ch.forEach { write(it.second) } }
            repeat((4 - size() % 4) % 4) { writeByte(0) }
        }
        // A 16 bit i livelli stanno in un blocco a parte, come vuole il formato.
        if (deep) { o.writeInt(8 + 12 + info.size()); o.writeInt(0); o.writeInt(0); o.writeBytes("8BIM"); o.writeBytes("Lr16"); o.writeInt(info.size()); info.writeTo(o) }
        else { o.writeInt(info.size() + 8); o.writeInt(info.size()); info.writeTo(o); o.writeInt(0) }
        val flat = colors(d, merged, true); o.writeShort(1); for (c in 0..2) flat[c].counts(o); for (c in 0..2) flat[c].data.writeTo(o); o.flush()
    }

    // ==== lettura ====

    /** [notes]: ciò che nel file c'era e qui non si può tenere. */
    class Result(val doc: Doc, val notes: List<String>)

    private class Rec(val r: IRect) { val ch = ArrayList<Pair<Int, Long>>(); val planes = HashMap<Int, ByteArray>(); /** Dove inizia e finisce ogni canale nel file. */ val at = HashMap<Int, Pair<Int, Int>>(); var name = ""; var blend = "norm"; var op = 255; var fill = 255; var clip = false; var flags = 0; var section = 0
        var mr: IRect? = null; var mDef = 0; var mOff = false; var locked = false; var solid: Int? = null; var adjust = false; var type: ByteArray? = null; var effects = false }

    private val ADJUST = setOf("levl", "curv", "brit", "CgEd", "blnc", "hue ", "hue2", "selc", "mixr", "grdm", "phfl", "expA", "vibA", "post", "thrs", "nvrt", "blwh", "clrL", "GdFl", "PtFl")
    private val WIDE = setOf("LMsk", "Lr16", "Lr32", "Layr", "Mt16", "Mt32", "Mtrn", "Alph", "FMsk", "lnk2", "FEid", "FXid", "PxSD")

    /** [cmyk] converte inchiostri 0..1 in un colore sRGB. [room] è il numero massimo di livelli per una tela. [made] riceve ogni riquadro appena pronto, da più thread: può metterlo su disco. */
    fun read(b: ByteBuffer, maxSide: Int, deepOk: Boolean, room: (Int, Int, Int) -> Int, made: (Tile) -> Unit = {}, cmyk: (FloatArray) -> Int): Result {
        fun str(n: Int) = ByteArray(n).also { b.get(it) }.let { String(it, Charsets.ISO_8859_1) }
        fun u16() = b.short.toInt() and 0xFFFF
        check(b.remaining() > 26 && str(4) == "8BPS") { tr("Non è un file PSD") }
        val psb = when (b.short.toInt()) { 1 -> false; 2 -> true; else -> error(tr("Versione PSD sconosciuta")) }
        fun len() = if (psb) b.long else b.int.toLong() and 0xFFFFFFFFL
        b.position(b.position() + 6); val channels = u16(); val h = b.int; val w = b.int; val depth = u16(); val mode = u16()
        check(w in 1..maxSide && h in 1..maxSide) { tr("La tela è %1 × %2 pixel: qui si arriva a %3 per lato", w, h, maxSide) }
        check(depth == 8 || depth == 16) { tr("I file a %1 bit per canale non sono supportati", depth) }
        check(mode == 1 || mode == 3 || mode == 4) { tr("Il file non è in RGB, CMYK o scala di grigi") }
        fun skip(n: Long) { check(n >= 0 && b.position() + n <= b.limit()) { tr("File incompleto") }; b.position((b.position() + n).toInt()) }
        skip(b.int.toLong() and 0xFFFFFFFFL)
        var dpi = 300; var p3 = false; var profile: String? = null; var icc: Matrix3? = null; val notes = ArrayList<String>()
        val resEnd = b.int + b.position(); check(resEnd in 0..b.limit()) { tr("File incompleto") }
        while (b.position() + 12 <= resEnd) { b.int; val id = u16(); val nl = b.get().toInt() and 255; skip((nl + if (nl % 2 == 0) 1 else 0).toLong()); val n = b.int; val at = b.position(); if (n < 0 || at + n > resEnd) break
            if (id == 1005 && n >= 4) dpi = (b.getInt(at) ushr 16).coerceIn(1, 2400)
            if (id == 1039 && n > 128) { val raw = ByteArray(n).also { b.position(at); b.get(it) }; val t = String(raw, Charsets.ISO_8859_1).replace("\u0000", ""); p3 = tr("Display P3") in t
                if (mode == 3 && !p3 && "sRGB" !in t) { icc = runCatching { Matrix3.parse(raw) }.getOrNull(); if (icc == null) profile = (Regex("Adobe RGB[ \\w()]*|ProPhoto[ \\w]*|Rec\\.? ?2020").find(t) ?: Regex("[A-Z][\\w ().-]{3,40}").find(t.drop(132)))?.value?.trim() ?: com.enricomika.prodraw.tr("sconosciuto") else p3 = icc!!.wide } }
            b.position(minOf(resEnd, at + n + n % 2)) }
        b.position(resEnd)
        if (profile != null) notes += tr("il profilo colore del file (%1) non è tra quelli supportati, quindi i colori possono risultare un po' diversi", profile)
        val space = if (p3) Space.P3 else Space.SRGB; val deep = depth == 16 && deepOk; if (depth == 16 && !deep) notes += tr("aperto a 8 bit per canale: la GPU non arriva a 16")
        val shell = Doc(w, h, emptyList(), 0, dpi = dpi, space = space, depth = if (deep) 16 else 8); val conv = Conv(mode, depth, if (mode == 4) Inks(cmyk) else null, icc, made)

        val lmLen = len(); val lmEnd = b.position() + lmLen; check(lmLen >= 0 && lmEnd <= b.limit()) { tr("File incompleto") }; val recs = ArrayList<Rec>()
        if (lmLen > 0) {
            val n = len(); val at = b.position(); if (n > 0) recs += records(b, psb); b.position(at); skip(n)
            if (b.position() + 4 <= lmEnd) { skip(b.int.toLong() and 0xFFFFFFFFL)
                while (recs.isEmpty() && b.position() + 12 <= lmEnd) { val sig = str(4); if (sig != "8BIM" && sig != "8B64") break; val key = str(4); val l = if (psb && key in WIDE) b.long else b.int.toLong() and 0xFFFFFFFFL; val p = b.position(); if (l < 0 || p + l > lmEnd) break
                    if ((key == "Lr16" || key == "Layr") && l > 2) recs += records(b, psb); b.position(minOf(lmEnd, p + (l + 3) / 4 * 4).toInt()) } }
        }

        val many = recs.count { it.section == 0 && !it.adjust } > room(w, h, shell.depth) + 1
        val layers = ArrayList<Layer>(); val groups = ArrayList<Group>(); var id = 1; val open = ArrayList<Int>(); var lost = 0; var bg: Int? = null; var written = 0; val fx = recs.count { it.effects }
        if (!many) for ((k, r) in recs.withIndex()) {
            // I canali si leggono un livello alla volta: tutti insieme non starebbero in memoria.
            for ((c, p) in r.at) { val q = if (c == -2) r.mr!! else r.r; b.position(p.first); r.planes[c] = plane(b, q.w, q.h, depth / 8, psb, p.second) }
            val op = r.op / 255f * (r.fill / 255f); val vis = r.flags and 2 == 0
            when {
                r.section == 3 -> open += id++
                r.section == 1 || r.section == 2 -> { val g = open.removeLastOrNull() ?: id++; groups += Group(g, r.name.ifBlank { tr("Gruppo") }, open.lastOrNull() ?: 0, vis, op, if (r.blend == "pass") null else blend(r.blend), r.section == 1) }
                r.adjust -> lost++
                else -> {
                    val solid = r.solid?.let { c -> icc?.color(c) ?: c }; val type = r.type?.let { t -> runCatching { text(t, r.r) { c -> icc?.color(c) ?: c } }.getOrNull() }; if (type != null) written++
                    if (k == 0 && vis && op == 1f && r.mr == null && recs.count { it.section == 0 && !it.adjust } > 1) { val u = solid ?: conv.uniform(r.planes, r.r, w, h); if (u != null) { bg = u; r.planes.clear(); continue } }
                    val tiles = if (solid != null) fill(shell, solid) else conv.tiles(shell, r.planes, r.r); val mr = r.mr; val mp = r.planes[-2]
                    val mask = if (mr != null && (mp != null || r.mDef == 0)) maskTiles(shell, mp, mr, r.mDef, depth) else null; r.planes.clear(); mask?.forEach { t -> if (t != null) made(t) }
                    layers += Layer(id++, r.name.ifBlank { tr("Livello %1", id) }, tiles, vis, op, blend(r.blend), r.flags and 1 != 0 && !r.locked, r.clip, false, mask, !r.mOff, open.lastOrNull() ?: 0, r.locked, text = type)
                }
            }
        }
        if (lost > 0) notes += if (lost == 1) tr("un livello di regolazione è stato saltato") else tr("%1 livelli di regolazione sono stati saltati", lost)
        if (fx > 0 && !many) notes += if (fx == 1) tr("un livello ha effetti (ombre, contorni…) che non sono stati ripresi") else tr("%1 livelli hanno effetti (ombre, contorni…) che non sono stati ripresi", fx)
        if (written > 0) notes += tr("le scritte restano come nell'originale finché non le modifichi: a quel punto prendono un carattere di ProDraw")
        b.position(lmEnd.toInt())
        if (layers.isEmpty() || many) {
            if (many) notes.add(0, tr("i livelli sono %1, troppi per questo dispositivo: ho aperto l'immagine unita", recs.count { it.section == 0 }))
            check(b.remaining() > 2) { tr("Nel file non ci sono immagini") }
            val comp = u16(); val all = IRect(0, 0, w, h); val n = channels.coerceAtMost(if (mode == 4) 5 else if (mode == 1) 2 else 4); val bs = depth / 8; val planes = HashMap<Int, ByteArray>(); val color = if (mode == 1) 1 else if (mode == 4) 4 else 3
            if (comp == 0) for (c in 0 until n) planes[if (c < color) c else -1] = ByteArray(w * h * bs).also { b.get(it) }
            else if (comp == 1) { val counts = IntArray(channels * h) { if (psb) b.int else u16() }; for (c in 0 until n) { val o = ByteArray(w * h * bs); for (y in 0 until h) { val e = b.position() + counts[c * h + y]; unpack(b, o, y * w * bs, w * bs, e); b.position(e) }; planes[if (c < color) c else -1] = o } }
            else error(tr("Immagine compressa in un modo non supportato"))
            return Result(shell.copy(layers = listOf(Layer(1, tr("Immagine"), conv.tiles(shell, planes, all))), activeId = 1, backgroundVisible = false), notes)
        }
        return Result(shell.copy(layers = layers, activeId = layers.last().id, groups = groups, background = bg ?: -1, backgroundVisible = bg != null).normalized(), notes)
    }

    private fun blend(k: String) = Blend.entries.firstOrNull { it.psd == k } ?: Blend.NORMAL
    private fun fill(d: Doc, c: Int) = Array(d.tileCount) { i -> val r = d.tileRect(i); val px = ByteArray(r.w * r.h * d.bpp); for (k in 0 until r.w * r.h) for (j in 0..3) { val v = if (j == 3) 255 else c shr (16 - 8 * j) and 255; if (d.depth == 16) Half.put(px, (k * 4 + j) * 2, v / 255f) else px[k * 4 + j] = v.toByte() }; Tile.of(px) }

    private fun records(b: ByteBuffer, psb: Boolean): List<Rec> {
        fun str(n: Int) = ByteArray(n).also { b.get(it) }.let { String(it, Charsets.ISO_8859_1) }
        fun rect(): IRect { val t = b.int; val l = b.int; val bt = b.int; val r = b.int; return IRect(l, t, r, bt) }
        val out = ArrayList<Rec>(); val n = Math.abs(b.short.toInt())
        for (i in 0 until n) {
            val r = Rec(rect()); check(r.r.w in 0..300_000 && r.r.h in 0..300_000) { tr("Livello danneggiato") }; val nc = b.short.toInt(); check(nc in 0..56) { tr("Livello danneggiato") }
            for (c in 0 until nc) r.ch += b.short.toInt() to if (psb) b.long else b.int.toLong() and 0xFFFFFFFFL
            str(4); r.blend = str(4); r.op = b.get().toInt() and 255; r.clip = b.get().toInt() != 0; r.flags = b.get().toInt(); b.get()
            val ex = b.int; val end = b.position() + ex; check(ex >= 0 && end <= b.limit()) { tr("File incompleto") }
            val ml = b.int; val mAt = b.position(); if (ml >= 18) { r.mr = rect(); r.mDef = b.get().toInt() and 255; r.mOff = b.get().toInt() and 2 != 0 }; b.position(mAt + ml)
            b.position(b.int + b.position()); val nl = b.get().toInt() and 255; r.name = str(nl); b.position(b.position() + (4 - (nl + 1) % 4) % 4)
            while (b.position() + 12 <= end) { val sig = str(4); if (sig != "8BIM" && sig != "8B64") break; val key = str(4); val l = if (psb && key in WIDE) b.long.toInt() else b.int; val at = b.position(); if (l < 0 || at + l > end) break
                when (key) {
                    "luni" -> { val c = b.int; if (c in 0..4096 && c * 2 + 4 <= l) r.name = String(ByteArray(c * 2).also { b.get(it) }, Charsets.UTF_16BE).trimEnd('\u0000') }
                    "lsct", "lsdk" -> { r.section = b.int; if (l >= 12) { b.int; r.blend = str(4) } }
                    "iOpa" -> r.fill = b.get().toInt() and 255; "lspf" -> r.locked = b.int and 2 != 0
                    "SoCo" -> { val a = ByteArray(l).also { b.get(it) }; val t = String(a, Charsets.ISO_8859_1); fun v(k: String): Int? = t.indexOf(k + "doub").takeIf { it >= 0 }?.let { p -> ByteBuffer.wrap(a).getDouble(p + k.length + 4).let { (it + .5).toInt().coerceIn(0, 255) } }
                        val x = v("Rd  "); val y = v("Grn "); val z = v("Bl  "); if (x != null && y != null && z != null) r.solid = (255 shl 24) or (x shl 16) or (y shl 8) or z else r.adjust = true }
                    "TySh" -> if (l in 100..(4 shl 20)) r.type = ByteArray(l).also { b.get(it) }
                    "lfx2", "lmfx" -> if (l in 16..(4 shl 20)) { val t = String(ByteArray(l).also { b.get(it) }, Charsets.ISO_8859_1); r.effects = "enabbool\u0001" in t && "masterFXSwitchbool\u0000" !in t }
                    in ADJUST -> r.adjust = true }
                b.position(minOf(end, at + l + l % 2)) }
            b.position(end); out += r
        }
        for (r in out) for ((id, l) in r.ch) { val at = b.position(); check(l >= 0 && at + l <= b.limit()) { tr("File incompleto") }
            val q = if (id == -2) r.mr ?: IRect.EMPTY else r.r; if (id >= -2 && id < 5 && l > 2 && !q.isEmpty && r.section == 0) r.at[id] = at to (at + l).toInt(); b.position((at + l).toInt()) }
        return out
    }

    /** Il testo di un livello di scritte, se non è incurvato. I pixel restano quelli del file: qui si ricavano solo i dati per modificarlo. */
    private fun text(a: ByteArray, r: IRect, color: (Int) -> Int): TextSpec? {
        val t = String(a, Charsets.ISO_8859_1); val b = ByteBuffer.wrap(a); if ("warpStyle" in t && "warpNone" !in t) return null
        val m = DoubleArray(6) { b.getDouble(2 + it * 8) }; val k = t.indexOf("Txt TEXT"); if (k < 0 || m.any { !it.isFinite() }) return null
        val n = b.getInt(k + 8); if (n !in 1..20000 || k + 12 + n * 2 > a.size) return null; val s = String(a, k + 12, n * 2, Charsets.UTF_16BE).trimEnd('\u0000', '\r', '\n').replace('\r', '\n').replace('\u0003', '\n'); if (s.isBlank()) return null
        val e = t.substringAfter("/EngineDict", ""); val run = e.substringBefore("/ResourceDict"); val res = e.substringAfter("/ResourceDict", "")
        fun num(k: String) = Regex("/$k (-?[0-9]*\\.?[0-9]+)").find(run)?.groupValues?.get(1)?.toFloatOrNull()
        fun yes(k: String) = "/$k true" in run
        val lines = s.count { it == '\n' } + 1; val sx = Math.hypot(m[0], m[1]).toFloat().coerceAtLeast(1e-3f)
        val size = num("FontSize")?.takeIf { it > 0f } ?: ((r.h - r.w * (Math.abs(m[1]) / sx).toFloat()).coerceAtLeast(r.h * .3f) / lines / .72f / sx)
        val names = Regex("/Name \\(\u00FE\u00FF(.*?)\\)\\s*/Script", RegexOption.DOT_MATCHES_ALL).findAll(res).map { q -> String(q.groupValues[1].replace(Regex("\\\\(.)", RegexOption.DOT_MATCHES_ALL), "$1").toByteArray(Charsets.ISO_8859_1), Charsets.UTF_16BE) }.toList()
        val f = names.getOrNull(num("Font")?.toInt() ?: 0)?.lowercase().orEmpty()
        fun has(vararg w: String) = w.any { it in f }
        val font = if (has("mono", "courier", "consol")) "mono" else if (has("condensed", "narrow", "impact", "bebas", "oswald")) "condensed" else if (has("script", "brush", "hand", "cursive", "corsiva", "chancery")) "cursive" else if (!has("sans") && has("serif", "times", "georgia", "garamond", "palatino", "baskerville", "bodoni", "didot", "cambria", "roman", "trajan", "minion")) "serif" else "sans"
        val rgb = Regex("/FillColor\\s*<<\\s*/Type 1\\s*/Values \\[([^\\]]*)]").find(run)?.groupValues?.get(1)?.trim()?.split(Regex("\\s+"))?.mapNotNull { it.toFloatOrNull() }?.takeIf { it.size == 4 }?.drop(1)?.fold(255) { c, v -> (c shl 8) or (v * 255 + .5f).toInt().coerceIn(0, 255) } ?: (255 shl 24)
        val align = when (num("Justification")?.toInt()) { 1 -> 2; 2 -> 1; 3, 4, 5, 6 -> 3; else -> 0 }; val lead = if (yes("AutoLeading") || num("Leading") == null || num("Leading") == 0f) 1f else (num("Leading")!! / (size * 1.17f)).coerceIn(.5f, 3f)
        // L'origine del file sta sulla prima linea di base; in un riquadro di testo sta nell'angolo in alto.
        val box = Regex("/BoxBounds \\[([^\\]]*)]").find(run)?.groupValues?.get(1)?.trim()?.split(Regex("\\s+"))?.mapNotNull { it.toFloatOrNull() }?.takeIf { it.size == 4 && "/ShapeType 1" in run }
        val upright = Regex("Ornt.{0,8}Vrtc", RegexOption.DOT_MATCHES_ALL).containsMatchIn(t)
        val x = if (box == null) (if (upright) -size / 2 else 0f) else when (align) { 0, 3 -> box[0]; 1 -> (box[0] + box[2]) / 2; else -> box[2] }; val y = box?.get(1) ?: if (upright) 0f else -.93f * size; val q = m.map { it.toFloat() }
        return TextSpec(s, font, size, color(rgb), yes("FauxBold") || has("bold", "black", "heavy"), yes("FauxItalic") || has("italic", "oblique"), align, lead, (num("Tracking") ?: 0f) / 1000f, listOf(q[0], q[1], q[2], q[3], q[4] + q[0] * x + q[2] * y, q[5] + q[1] * x + q[3] * y), raster = true, underline = yes("Underline"), vertical = upright, caps = num("FontCaps")?.toInt() == 2,
            weight = if (has("thin", "hairline")) 100 else if (has("extralight", "ultralight")) 200 else if (has("light")) 300 else if (has("semibold", "demibold")) 600 else if (has("medium")) 500 else if (has("extrabold", "ultrabold")) 800 else if (has("black", "heavy")) 900 else 0)
    }

    private fun unpack(b: ByteBuffer, o: ByteArray, at: Int, n: Int, end: Int) { var x = 0
        while (x < n && b.position() < end) { val c = b.get().toInt(); if (c >= 0) { val k = minOf(c + 1, n - x); b.get(o, at + x, k); x += k } else if (c != -128) { val v = b.get(); val k = minOf(1 - c, n - x); java.util.Arrays.fill(o, at + x, at + x + k, v); x += k } } }

    private fun plane(b: ByteBuffer, w: Int, h: Int, bs: Int, psb: Boolean, end: Int): ByteArray {
        check(w.toLong() * h * bs < 1L shl 29) { tr("Livello troppo grande") }; val row = w * bs; val o = ByteArray(row * h)
        when (val c = b.short.toInt()) {
            0 -> b.get(o)
            1 -> { val counts = IntArray(h) { if (psb) b.int else b.short.toInt() and 0xFFFF }; for (y in 0 until h) { val e = b.position() + counts[y]; check(e <= end) { tr("Livello danneggiato") }; unpack(b, o, y * row, row, e); b.position(e) } }
            2, 3 -> { val z = ByteArray(end - b.position()).also { b.get(it) }; val i = Inflater(); i.setInput(z); var n = 0; while (n < o.size) { val k = i.inflate(o, n, o.size - n); if (k == 0 && (i.finished() || i.needsInput())) break; n += k }; i.end()
                if (c == 3) for (y in 0 until h) { val s = y * row; if (bs == 1) for (x in 1 until w) o[s + x] = (o[s + x] + o[s + x - 1]).toByte()
                    else for (x in 1 until w) { val k = s + x * 2; val v = (((o[k].toInt() and 255) shl 8) or (o[k + 1].toInt() and 255)) + (((o[k - 2].toInt() and 255) shl 8) or (o[k - 1].toInt() and 255)); o[k] = (v ushr 8).toByte(); o[k + 1] = v.toByte() } } }
            else -> error(tr("Livello compresso in un modo non supportato")) }
        return o
    }

    private fun maskTiles(d: Doc, p: ByteArray?, r: IRect, def: Int, depth: Int): Array<Tile?> { val bs = depth / 8
        return Array(d.tileCount) { i -> val q = d.tileRect(i); val o = ByteArray(q.w * q.h); if (def != 0) java.util.Arrays.fill(o, def.toByte())
            if (p != null) for (y in maxOf(q.t, r.t) until minOf(q.b, r.b)) for (x in maxOf(q.l, r.l) until minOf(q.r, r.r)) o[(y - q.t) * q.w + x - q.l] = p[((y - r.t) * r.w + x - r.l) * bs]; Tile.of(o) } }

    /** Da inchiostri a colore con una tabella: chiamare il profilo a ogni pixel sarebbe lentissimo. */
    private class Inks(f: (FloatArray) -> Int) { private val n = 13; private val t = IntArray(n * n * n * n) { i -> f(floatArrayOf(i / (n * n * n) / 12f, i / (n * n) % n / 12f, i / n % n / 12f, i % n / 12f)) }
        fun rgb(v: FloatArray, o: FloatArray) { o.fill(0f, 0, 3); val b = IntArray(4); val fr = FloatArray(4); for (k in 0..3) { val x = v[k].coerceIn(0f, 1f) * 12f; b[k] = x.toInt().coerceAtMost(11); fr[k] = x - b[k] }
            for (m in 0..15) { var g = 1f; var i = 0; for (k in 0..3) { val hi = m shr k and 1; g *= if (hi == 1) fr[k] else 1f - fr[k]; i = i * n + b[k] + hi }; if (g > 0f) { val c = t[i]; o[0] += (c shr 16 and 255) * g; o[1] += (c shr 8 and 255) * g; o[2] += (c and 255) * g } }
            for (k in 0..2) o[k] /= 255f } }

    /** Profilo RGB descritto da tre primari e tre curve (Adobe RGB, ProPhoto, Rec. 2020…): porta i colori nel nostro spazio più vicino. */
    private class Matrix3(val curves: List<FloatArray>, m: DoubleArray, val wide: Boolean) {
        private val k = FloatArray(9) { m[it].toFloat() }
        private val byte = curves.map { c -> FloatArray(256) { v -> c[v * (c.size - 1) / 255] } }
        private fun lin(c: Int, v: Float): Float { val t = curves[c]; val x = v.coerceIn(0f, 1f) * (t.size - 1); val i = x.toInt().coerceAtMost(t.size - 2); return t[i] + (t[i + 1] - t[i]) * (x - i) }
        fun apply(o: FloatArray) { val r = lin(0, o[0]); val g = lin(1, o[1]); val b = lin(2, o[2]); for (i in 0..2) o[i] = ENC[((k[i * 3] * r + k[i * 3 + 1] * g + k[i * 3 + 2] * b).coerceIn(0f, 1f) * N + .5f).toInt()] }
        /** Come [apply], da tre byte a un colore 0xRRGGBB. */
        fun apply(ri: Int, gi: Int, bi: Int): Int { val r = byte[0][ri]; val g = byte[1][gi]; val b = byte[2][bi]
            fun ch(i: Int) = BYTE[((k[i] * r + k[i + 1] * g + k[i + 2] * b).coerceIn(0f, 1f) * N + .5f).toInt()].toInt() and 255
            return (ch(0) shl 16) or (ch(3) shl 8) or ch(6) }
        fun color(c: Int) = (c and (255 shl 24)) or apply(c shr 16 and 255, c shr 8 and 255, c and 255)

        companion object {
            private const val N = 16384
            private val ENC = FloatArray(N + 1) { Gamut.enc(it / N.toFloat()) }; private val BYTE = ByteArray(N + 1) { (ENC[it] * 255f + .5f).toInt().toByte() }
            /** Nullo se il profilo è di un altro tipo. */
            fun parse(b: ByteArray): Matrix3? {
                val d = ByteBuffer.wrap(b)
                fun s(o: Int) = String(b, o, 4, Charsets.ISO_8859_1)
                if (s(16) != "RGB " || s(20) != "XYZ ") return null
                val at = (0 until d.getInt(128)).associate { s(132 + it * 12) to d.getInt(136 + it * 12) }
                fun fix(o: Int) = d.getInt(o) / 65536.0
                val p = listOf("rXYZ", "gXYZ", "bXYZ").map { at[it] ?: return null }; val m = DoubleArray(9) { fix(p[it % 3] + 8 + it / 3 * 4) }
                val curves = listOf("rTRC", "gTRC", "bTRC").map { n -> val o = at[n] ?: return null; val z = 1024
                    when (s(o)) { "curv" -> { val c = d.getInt(o + 8); if (c == 0) FloatArray(2) { it.toFloat() } else if (c == 1) { val g = (d.getShort(o + 12).toInt() and 0xFFFF) / 256.0; FloatArray(z) { Math.pow(it / (z - 1.0), g).toFloat() } } else { if (c !in 2..65536) return null; FloatArray(c) { (d.getShort(o + 12 + it * 2).toInt() and 0xFFFF) / 65535f } } }
                        "para" -> { val type = d.getShort(o + 8).toInt(); if (type !in 0..4) return null; val n0 = intArrayOf(1, 3, 4, 5, 7)[type]; val v = DoubleArray(7) { if (it < n0) fix(o + 12 + it * 4) else 0.0 }; val (g, a, bb, c, dd) = v
                            FloatArray(z) { i -> val x = i / (z - 1.0); (when (type) { 0 -> Math.pow(x, g); 1 -> if (x >= -bb / a) Math.pow(a * x + bb, g) else 0.0; 2 -> if (x >= -bb / a) Math.pow(a * x + bb, g) + c else c; 3 -> if (x >= dd) Math.pow(a * x + bb, g) else c * x; else -> if (x >= dd) Math.pow(a * x + bb, g) + v[5] else c * x + v[6] }).toFloat().coerceIn(0f, 1f) } }
                        else -> return null } }
                // Se in sRGB i suoi primari finirebbero fuori, il disegno nasce in P3.
                fun to(p3: Boolean) = Gamut.fromXyz(p3).let { f -> DoubleArray(9) { i -> (0..2).sumOf { f[i / 3 * 3 + it] * m[it * 3 + i % 3] } } }
                val srgb = to(false); val wide = srgb.any { it < -.03 }; return Matrix3(curves, if (wide) to(true) else srgb, wide)
            }
        }
    }

    private class Conv(val mode: Int, depth: Int, val inks: Inks?, val icc: Matrix3?, val made: (Tile) -> Unit) {
        val bs = depth / 8
        /** Memoria di lavoro di un solo thread. */
        private class Work { val px = FloatArray(4); val v = FloatArray(4); val last = FloatArray(4) { -1f }; val out = FloatArray(3) }
        private fun s(p: ByteArray, i: Int) = if (bs == 1) (p[i].toInt() and 255) / 255f else (((p[i * 2].toInt() and 255) shl 8) or (p[i * 2 + 1].toInt() and 255)) / 65535f

        /** Colore e opacità del pixel [i]. */
        private fun at(p: Map<Int, ByteArray>, i: Int, w: Work): FloatArray { val o = w.px; o[3] = p[-1]?.let { s(it, i) } ?: 1f
            when (mode) { 1 -> { val g = p[0]?.let { s(it, i) } ?: 0f; o[0] = g; o[1] = g; o[2] = g }
                4 -> { for (c in 0..3) w.v[c] = p[c]?.let { 1f - s(it, i) } ?: 0f; if (!w.v.contentEquals(w.last)) { inks!!.rgb(w.v, w.out); w.v.copyInto(w.last) }; w.out.copyInto(o) }
                else -> { for (c in 0..2) o[c] = p[c]?.let { s(it, i) } ?: 0f; icc?.apply(o) } }
            return o }

        /** I riquadri si preparano su tutti i processori: una foto da stampa ha centinaia di milioni di pixel. */
        fun tiles(d: Doc, p: Map<Int, ByteArray>, r: IRect): Array<Tile?> { val out = arrayOfNulls<Tile>(d.tileCount); if (p.isEmpty()) return out
            java.util.stream.IntStream.range(0, d.tileCount).parallel().forEach { i -> val q = d.tileRect(i); if (maxOf(q.l, r.l) < minOf(q.r, r.r) && maxOf(q.t, r.t) < minOf(q.b, r.b)) out[i] = tile(d, p, r, q)?.also(made) }; return out }

        private fun tile(d: Doc, p: Map<Int, ByteArray>, r: IRect, q: IRect): Tile? { val l = maxOf(q.l, r.l); val t = maxOf(q.t, r.t); val e = minOf(q.r, r.r); val b = minOf(q.b, r.b); val o = ByteArray(q.w * q.h * d.bpp); val deep = d.depth == 16
            val pr = p[0]; val pg = p[1]; val pb = p[2]; val pa = p[-1]
            if (mode == 3 && bs == 1 && !deep && pr != null && pg != null && pb != null) { // il caso più comune, senza passare dai decimali
                for (y in t until b) { var i = (y - r.t) * r.w + l - r.l; var k = ((y - q.t) * q.w + l - q.l) * 4
                    for (x in l until e) { val a = if (pa == null) 255 else pa[i].toInt() and 255
                        if (a != 0) { var c0 = pr[i].toInt() and 255; var c1 = pg[i].toInt() and 255; var c2 = pb[i].toInt() and 255; if (icc != null) { val c = icc.apply(c0, c1, c2); c0 = c shr 16; c1 = c shr 8 and 255; c2 = c and 255 }
                            if (a != 255) { c0 = (c0 * a + 127) / 255; c1 = (c1 * a + 127) / 255; c2 = (c2 * a + 127) / 255 }; o[k] = c0.toByte(); o[k + 1] = c1.toByte(); o[k + 2] = c2.toByte(); o[k + 3] = a.toByte() }
                        i++; k += 4 } }
                return Tile.of(o) }
            val w = Work()
            for (y in t until b) for (x in l until e) { val px = at(p, (y - r.t) * r.w + x - r.l, w); val a = px[3]; if (a <= 0f) continue; val k = ((y - q.t) * q.w + x - q.l) * 4
                for (c in 0..3) { val f = if (c == 3) a else px[c] * a; if (deep) Half.put(o, (k + c) * 2, f) else o[k + c] = (f * 255f + .5f).toInt().toByte() } }
            return Tile.of(o) }

        /** Il colore, se il livello è una tinta piena che copre tutta la tela: diventa lo sfondo. */
        fun uniform(p: Map<Int, ByteArray>, r: IRect, w: Int, h: Int): Int? {
            if (r.l > 0 || r.t > 0 || r.r < w || r.b < h || p.isEmpty()) return null
            for (a in p.values) for (i in bs until a.size) if (a[i] != a[i % bs]) return null
            val o = at(p, 0, Work()); if (o[3] < 1f) return null
            return (255 shl 24) or (0..2).fold(0) { c, k -> (c shl 8) or (o[k] * 255f + .5f).toInt() } }
    }
}
