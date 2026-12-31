package com.enricomika.prodraw.io

import com.enricomika.prodraw.tr
import com.enricomika.prodraw.brush.Brush
import com.enricomika.prodraw.brush.MINE
import com.enricomika.prodraw.brush.Drive
import com.enricomika.prodraw.brush.P
import com.enricomika.prodraw.engine.Blend
import java.nio.ByteBuffer
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Pennelli di Photoshop (.abr). I file recenti sono raccolte di centinaia di megabyte: qui si legge solo l'indice,
 * punte e trame si decodificano una alla volta quando qualcuno le chiede, e chi usa la stessa riceve lo stesso [Tip].
 */
internal object Abr {
    /** Lato massimo a cui serve una punta o una trama. */
    private const val SIDE = 1024

    fun read(raw: ByteBuffer, file: String): List<BrushFile> { val b = raw.duplicate(); b.position(0); val v = b.short.toInt()
        val out = when (v) { 1, 2 -> old(b, v, file); in 6..10 -> recent(b, file); else -> error(tr("Versione di pennelli Photoshop non supportata (%1)", v)) }
        check(out.isNotEmpty()) { tr("Nel file non ci sono punte leggibili") }; return out }

    private fun ByteBuffer.text(n: Int): String { check(n in 0..65536); val a = ByteArray(n); get(a); return String(a, Charsets.ISO_8859_1) }
    private fun ByteBuffer.wide(): String { val n = int; check(n in 0..65536); val a = ByteArray(n * 2); get(a); return String(a, Charsets.UTF_16BE).trimEnd('\u0000') }
    private fun ByteBuffer.at(p: Int): ByteBuffer = duplicate().also { it.position(p) }
    /** I nomi di serie hanno davanti una chiave di traduzione: "$$$/…=Nome". */
    private fun clean(s: String) = (if (s.startsWith("$$$")) s.substringAfterLast('=') else s).trim().take(60)

    /** La misura del pennello sta a poco più di metà cursore, così resta spazio per ingrandirlo. */
    private fun MutableMap<P, Float>.size(d: Float): Float { val hi = (d * 2.5f).coerceIn(12f, P.MAX_SIZE.max); this[P.MAX_SIZE] = hi; return sqrt(((d - P.MIN_SIZE.def) / (hi - P.MIN_SIZE.def)).coerceIn(.0025f, 1f)) }
    private fun MutableMap<P, Float>.put(p: P, v: Double?) { if (v != null && v.isFinite()) this[p] = v.toFloat().coerceIn(p.min, p.max) }
    /** Là gli angoli crescono in senso antiorario. */
    private fun turn(a: Double) = (-a + 540).mod(360.0) - 180

    // ---- versioni 1 e 2: un pennello dopo l'altro ----

    private fun old(b: ByteBuffer, v: Int, file: String): List<BrushFile> { val out = ArrayList<BrushFile>(); val n = b.short.toInt() and 0xFFFF
        for (i in 0 until n) { if (b.remaining() < 6) break
            val type = b.short.toInt(); val size = b.int; val end = b.position() + size; if (size < 0 || end > b.limit() || end < 0) break
            runCatching { b.int; val p = HashMap<P, Float>(); p.put(P.SPACING, b.short / 100.0); p[P.STREAMLINE] = .1f; fun name() = (if (v == 2) clean(b.wide()) else "").ifBlank { "$file ${i + 1}" }
                if (type == 2) { val s = name(); b.get(); b.position(b.position() + 8); val at = b.position(); val g = tip(b, at, end); val d = box(b, at).let { max(it[0], it[1]) }; val c = p.size(d.toFloat()); out += BrushFile(Brush("", s, MINE, custom = true, size = c, values = p), Tip(g)) }
                else if (type == 1) { val s = name(); val d = b.short.toFloat(); p.put(P.ROUNDNESS, b.short / 100.0); p.put(P.ANGLE, turn(b.short.toDouble())); p.put(P.HARDNESS, b.short / 100.0); val c = p.size(d); out += BrushFile(Brush("", s, MINE, custom = true, size = c, values = p)) } }
            b.position(end) }
        return out }

    // ---- immagini ----

    /** Larghezza e altezza di una punta, da dove iniziano le sue misure. */
    private fun box(b: ByteBuffer, at: Int): IntArray { val t = b.getInt(at); val l = b.getInt(at + 4); return intArrayOf(b.getInt(at + 12) - l, b.getInt(at + 8) - t) }
    private fun tip(b: ByteBuffer, at: Int, end: Int): Gray { val (w, h) = box(b, at); val d = b.getShort(at + 16).toInt(); val rle = b.get(at + 18).toInt() == 1; return Shrink(w, h).also { s -> rows(b.at(at + 19), w, h, d, rle, end) { y, line, step -> s.add(y, line, step, 1) } }.done() }

    /** Rimpicciolisce mentre legge, riga per riga: una trama di 4000 pixel non entra mai intera in memoria. */
    private class Shrink(val w: Int, val h: Int) { init { check(w in 1..30000 && h in 1..30000) { tr("Immagine di dimensioni non valide") } }
        val k = (max(w, h) + SIDE - 1) / SIDE; val ow = (w + k - 1) / k; val oh = (h + k - 1) / k; val sum = LongArray(ow * oh)
        fun add(y: Int, line: ByteArray, step: Int, weight: Int) { val o = y / k * ow; for (x in 0 until w) sum[o + x / k] += ((line[x * step].toInt() and 255) * weight).toLong() }
        fun done(scale: Int = 1) = Gray(ow, oh, ByteArray(ow * oh) { i -> val x = i % ow; val y = i / ow; val n = min(k, w - x * k) * min(k, h - y * k); (sum[i] / (n.toLong() * scale)).coerceIn(0, 255).toByte() }) }

    private fun rows(b: ByteBuffer, w: Int, h: Int, depth: Int, rle: Boolean, end: Int, on: (Int, ByteArray, Int) -> Unit) { check(w in 1..30000 && h in 1..30000) { tr("Immagine di dimensioni non valide") }
        val step = if (depth == 16) 2 else 1; val row = w * step; val line = ByteArray(row)
        if (rle) b.position(b.position() + h * 2) // lunghezze delle righe: i dati si descrivono da soli
        for (y in 0 until h) {
            if (!rle) b.get(line) else { var x = 0; while (x < row && b.position() < end) { val n = b.get().toInt(); if (n >= 0) { val c = min(n + 1, row - x); b.get(line, x, c); x += c } else if (n != -128) { val v = b.get(); val c = min(1 - n, row - x); line.fill(v, x, x + c); x += c } } }
            on(y, line, step) } }

    private class Pattern(val w: Int, val h: Int, val tip: Tip)
    /** Una trama diventa una grana quadrata che si ripete: se è molto allungata il lato corto ci sta più volte. */
    private fun pattern(b: ByteBuffer, from: Int, end: Int): Pair<String, Pattern>? { val q = b.at(from); if (q.int != 1) return null
        val mode = q.int; val h = q.short.toInt() and 0xFFFF; val w = q.short.toInt() and 0xFFFF; q.wide(); val id = q.text(q.get().toInt() and 255); if (w == 0 || h == 0) return null
        val lut = if (mode == 2) { val c = ByteArray(768); q.get(c); q.int; ByteArray(256) { i -> (((c[i * 3].toInt() and 255) * 77 + (c[i * 3 + 1].toInt() and 255) * 150 + (c[i * 3 + 2].toInt() and 255) * 29) shr 8).toByte() } } else null
        val at = q.position()
        return id to Pattern(w, h, Tip(read = { val c = b.at(at); c.int; c.int; repeat(4) { c.int }; val n = c.int; val s = Shrink(w, h); val weights = if (mode == 3) intArrayOf(77, 150, 29) else if (mode == 4) intArrayOf(64, 64, 64, 64) else intArrayOf(256)
            var k = 0; while (k < min(n, weights.size)) { if (c.int == 0) { k++; continue }; val len = c.int; val next = c.position() + len; val d = c.int; repeat(4) { c.int }; c.short; val rle = c.get().toInt() == 1; val j = k
                rows(c, w, h, d, rle, min(end, next)) { y, line, step -> if (lut != null) for (x in 0 until w) line[x] = lut[line[x].toInt() and 255]; s.add(y, line, step, weights[j]) }; c.position(next); k++ }
            tile(s.done(256)) })) }

    private fun tile(g: Gray): Gray { val n = max(g.w, g.h); if (g.w == g.h) return g; val kx = Math.round(n / g.w.toFloat()); val ky = Math.round(n / g.h.toFloat())
        fun p(x: Int, y: Int) = g.px[y.mod(g.h) * g.w + x.mod(g.w)].toInt() and 255
        return Gray(n, n, ByteArray(n * n) { i -> val u = (i % n) * g.w * kx / n.toFloat(); val v = (i / n) * g.h * ky / n.toFloat(); val x = u.toInt(); val y = v.toInt(); val fx = u - x; val fy = v - y
            ((p(x, y) * (1 - fx) + p(x + 1, y) * fx) * (1 - fy) + (p(x, y + 1) * (1 - fx) + p(x + 1, y + 1) * fx) * fy + .5f).toInt().toByte() }) }

    // ---- versioni 6-10: punte, trame, descrizioni e cartelle in blocchi separati ----

    private fun recent(b: ByteBuffer, file: String): List<BrushFile> { val sub = b.short.toInt(); val tips = LinkedHashMap<String, Pair<Int, Tip>>(); val papers = HashMap<String, Pattern>(); var list = emptyList<Obj>(); var sets = emptyList<String>()
        while (b.remaining() >= 12) { val sig = b.text(4); val key = b.text(4); val len = b.int; val start = b.position(); val stop = start.toLong() + len; if (sig != "8BIM" || len < 0 || stop > b.limit()) break; val end = stop.toInt()
            /** Elementi in fila, ognuno con la sua lunghezza e allineato a 4. */
            fun each(f: (Int, Int) -> Unit) { var p = start; while (p + 4 < end) { val n = b.getInt(p); if (n <= 0 || n > end - p - 4) break; runCatching { f(p + 4, p + 4 + n) }; p += 4 + (n + 3) / 4 * 4 } }
            when (key) {
                "samp" -> each { p, e -> val id = b.at(p + 1).text(b.get(p).toInt() and 255); val at = p + if (sub == 1) 47 else 301; val (w, h) = box(b, at); check(w in 1..30000 && h in 1..30000); tips[id] = max(w, h) to Tip(read = { tip(b, at, e) }) }
                "patt" -> each { p, e -> pattern(b, p, e)?.let { papers[it.first] = it.second } }
                "desc" -> list = runCatching { objects(b.at(start + 4))["Brsh"] as? List<*> }.getOrNull().orEmpty().filterIsInstance<Obj>()
                "phry" -> sets = runCatching { folders(objects(b.at(start + 4))["hierarchy"] as List<*>) }.getOrDefault(emptyList()) }
            val next = start + (len.toLong() + 3) / 4 * 4; if (next >= b.limit()) break; b.position(next.toInt()) }
        val made = list.mapIndexedNotNull { i, o -> runCatching { preset(o, tips, papers, sets.getOrNull(i)?.takeIf { sets.size == list.size && it.isNotBlank() } ?: if (list.size > 1) file.take(40) else MINE, "$file ${i + 1}") }.getOrNull() }
        // Senza descrizioni restano le punte da sole.
        return made.ifEmpty { tips.values.mapIndexed { i, (d, t) -> val p = hashMapOf(P.SPACING to .25f, P.STREAMLINE to .1f); val c = p.size(d.toFloat()); BrushFile(Brush("", "$file ${i + 1}", MINE, custom = true, size = c, values = p), t) } } }

    /** La cartella di ogni pennello, nell'ordine dell'elenco. */
    private fun folders(l: List<*>): List<String> { val open = ArrayList<String>(); val o = ArrayList<String>(); for (x in l) when ((x as Obj).type) { "Grup" -> open += clean(x["Nm  "] as? String ?: ""); "groupEnd" -> open.removeLastOrNull(); "preset" -> o += open.lastOrNull() ?: "" }; return o }

    // ---- descrittori: oggetti con voci di vario tipo ----

    private class Obj(val type: String, private val v: Map<String, Any?>) {
        operator fun get(k: String) = v[k]
        fun num(k: String) = (v[k] as? Number)?.toDouble(); fun on(k: String) = v[k] == true; fun obj(k: String) = v[k] as? Obj; fun str(k: String) = v[k] as? String }
    private fun key(b: ByteBuffer): String { val n = b.int; return b.text(if (n == 0) 4 else n) }
    private fun objects(b: ByteBuffer, depth: Int = 0): Obj { check(depth < 24); b.wide(); val t = key(b); val n = b.int; check(n in 0..100_000); val m = HashMap<String, Any?>(); repeat(n) { val k = key(b); m[k] = value(b, b.text(4), depth) }; return Obj(t, m) }
    private fun value(b: ByteBuffer, t: String, depth: Int): Any? = when (t) {
        "Objc", "GlbO" -> objects(b, depth + 1); "TEXT" -> b.wide(); "UntF" -> { b.int; b.double }; "doub" -> b.double; "long" -> b.int; "comp" -> b.long; "bool" -> b.get().toInt() != 0
        "enum" -> { key(b); key(b) }; "VlLs" -> { val n = b.int; check(n in 0..1_000_000); List(n) { value(b, b.text(4), depth + 1) } }; "type", "GlbC" -> { b.wide(); key(b) }
        "tdta", "alis", "Pth " -> { val n = b.int; check(n in 0..b.remaining()); b.position(b.position() + n); null }; "UnFl" -> { b.int; val n = b.int; check(n in 0..b.remaining() / 8); List(n) { b.double } }
        else -> error(tr("Voce sconosciuta: %1", t)) }

    // ---- da quel motore al nostro ----

    private val blends = mapOf("Mltp" to Blend.MULTIPLY, "Scrn" to Blend.SCREEN, "Ovrl" to Blend.OVERLAY, "Drkn" to Blend.DARKEN, "Lghn" to Blend.LIGHTEN, "CBrn" to Blend.COLOR_BURN, "linearBurn" to Blend.LINEAR_BURN, "CDdg" to Blend.COLOR_DODGE, "linearDodge" to Blend.ADD, "SftL" to Blend.SOFT_LIGHT, "HrdL" to Blend.HARD_LIGHT,
        "Dfrn" to Blend.DIFFERENCE, "Xclu" to Blend.EXCLUSION, "H   " to Blend.HUE, "Strt" to Blend.SATURATION, "Clr " to Blend.COLOR, "Lmns" to Blend.LUMINOSITY, "blendSubtraction" to Blend.SUBTRACT)
    /** Come la seconda punta agisce sulla prima, tra le nostre combinazioni. */
    private val duals = mapOf("CBrn" to 3f, "linearHeight" to 3f, "Hght" to 3f, "linearBurn" to 4f, "hardMix" to 4f, "Sbtr" to 2f, "Drkn" to com.enricomika.prodraw.brush.dualOf(Blend.DARKEN), "Ovrl" to com.enricomika.prodraw.brush.dualOf(Blend.OVERLAY), "CDdg" to com.enricomika.prodraw.brush.dualOf(Blend.COLOR_DODGE))

    /** Da cosa dipende quel valore: qui interessano la pressione e l'inclinazione. */
    private fun driven(o: Obj?) = when (o?.num("bVTy")?.toInt()) { 2 -> Drive.PRESS; 3 -> Drive.TILT; else -> null }

    /** Punta, spaziatura, angolo e distribuzione: uguali per la prima e la seconda punta. */
    private fun shape(o: Obj, from: Obj, tips: Map<String, Pair<Int, Tip>>, p: HashMap<P, Float>, by: HashMap<P, Drive>): Triple<Float, String, Tip?> { val s = o.str("sampledData")?.let { tips[it] }; var name = ""
        p[P.STREAMLINE] = .1f; p.put(P.SPACING, if (o["Intr"] == false) .1 else o.num("Spcn")?.div(100)); p.put(P.ROUNDNESS, o.num("Rndn")?.div(100)); p.put(P.ANGLE, o.num("Angl")?.let(::turn))
        when (o.type) { "computedBrush" -> p.put(P.HARDNESS, o.num("Hrdn")?.div(100)); "dBrush" -> { name = "setole"; p[P.FOLLOW] = 1f }; "dTips" -> p[P.HARDNESS] = .8f }
        if (from.on("useScatter")) { val j = from.obj("scatterDynamics")?.num("jitter")?.div(100); p.put(P.JITTER, j?.times(2)); if (from.on("bothAxes")) p.put(P.JITTER_LINEAR, j?.times(2)); p.put(P.COUNT, from.num("Cnt "))
            driven(from.obj("scatterDynamics"))?.let { by[P.JITTER] = it; if (from.on("bothAxes")) by[P.JITTER_LINEAR] = it }; val n = from.obj("countDynamics"); driven(n)?.let { by[P.COUNT] = it }; p.put(P.COUNT_J, n?.num("jitter")?.div(100)) }
        return Triple((o.num("Dmtr") ?: s?.first?.toDouble() ?: 50.0).toFloat().coerceIn(1f, P.MAX_SIZE.max), name, s?.second) }

    private fun preset(o: Obj, tips: Map<String, Pair<Int, Tip>>, papers: Map<String, Pattern>, set: String, fallback: String): BrushFile {
        val t = o.obj("Brsh") ?: error(tr("Pennello senza punta")); val p = HashMap<P, Float>(); val by = HashMap<P, Drive>(); val (dia, built, tip) = shape(t, o, tips, p, by); val tool = o.obj("toolOptions")
        fun Obj?.by() = this?.num("bVTy")?.toInt() ?: 0
        fun Obj?.jitter() = (this?.num("jitter") ?: 0.0) / 100
        if (o.on("useTipDynamics")) {
            val z = o.obj("szVr"); val least = (o.num("minimumDiameter") ?: 0.0) / 100; if (z.by() == 2) p.put(P.PRESS_SIZE, 1 - least) else if (z.by() == 3) p.put(P.TILT_SIZE, (o.num("tiltScale") ?: 100.0) / 100); p.put(P.SIZE_J, z.jitter() * (1 - least))
            val a = o.obj("angleDynamics"); when (a.by()) { 5, 6 -> p[P.FOLLOW] = 1f; 3, 7, 8 -> p[P.AZIMUTH] = 1f }; p.put(P.SCATTER, a.jitter())
            // A mano leggera la punta si chiude fino al minimo, premendo si apre.
            val round = o.obj("roundnessDynamics"); val flat = 1 - (o.num("minimumRoundness") ?: 100.0) / 100; if (round.by() == 2) p.put(P.PRESS_ROUND, -flat) else if (round.by() == 3) p.put(P.TILT_ROUND, flat); p.put(P.ROUND_J, round.jitter() * flat)
            if (o.on("flipX")) p[P.FLIP] = 1f; if (o.on("flipY")) p[P.FLIP_Y] = 1f }
        else if (tool?.on("usePressureOverridesSize") == true) p[P.PRESS_SIZE] = 1f
        // Lì flusso e opacità rispondono alla penna separatamente, qui insieme: vale il più deciso dei due.
        val op = o.obj("opVr"); val fl = o.obj("prVr")
        if (o.on("usePaintDynamics")) { val both = listOf(op, fl); both.filter { it.by() == 2 }.maxOfOrNull { 1 - (it?.num("Mnm ") ?: 0.0) / 100 }?.let { p.put(P.PRESS_OPACITY, it) }; both.filter { it.by() == 3 }.maxOfOrNull { 1 - (it?.num("Mnm ") ?: 0.0) / 100 }?.let { p.put(P.TILT_OPACITY, it) }; p.put(P.FLOW_J, both.maxOf { it.jitter() }) }
        else if (tool?.on("usePressureOverridesOpacity") == true) p[P.PRESS_OPACITY] = 1f
        if (o.on("useColorDynamics")) { val each = o["colorDynamicsPerTip"] != false; p.put(if (each) P.HUE_J else P.HUE_S, o.num("H   ")?.div(100)); p.put(if (each) P.VAL_J else P.VAL_S, o.num("Brgh")?.div(100)); p.put(if (each) P.SAT_J else P.SAT_S, o.num("Strt")?.div(100))
            // Lì a mano leggera esce il colore di sfondo e premendo quello in primo piano: il contrario di qui.
            val two = o.obj("clVr"); p.put(if (each) P.SEC_J else P.SEC_S, two.jitter()); if (two.by() == 2) p[P.PRESS_SEC] = -1f else if (two.by() == 3) p[P.TILT_SEC] = 1f }
        if (o.on("Wtdg")) p[P.WET_EDGE] = .8f
        // La trama: in quei modi anche una profondità bassa si vede bene.
        val paper = if (o.on("useTexture")) o.obj("Txtr")?.str("Idnt")?.let { papers[it] } else null
        if (paper != null) { val d = (o.num("textureDepth") ?: 100.0) / 100; val m = o.str("textureBlendMode"); val soft = m == "Mltp" || m == "Ovrl" || m == "Sbtr"; p.put(P.GRAIN_DEPTH, if (soft) d else sqrt(d)); p.put(P.GRAIN_SCALE, max(paper.w, paper.h) * (o.num("textureScale") ?: 100.0) / 100 / 512)
            p.put(P.GRAIN_CONTRAST, (1 + (o.num("textureContrast") ?: 0.0) / 100) * if (soft) 1.0 else if (m == "hardMix") 2.5 else 1.5); p.put(P.GRAIN_BRIGHT, (o.num("textureBrightness") ?: 0.0) / 255); if (m == "Ovrl") p[P.GRAIN_BLEND] = Blend.OVERLAY.id.toFloat()
            // La profondità va dal suo minimo, a mano leggera, fino a quella piena.
            val how = o.obj("textureDepthDynamics"); driven(how)?.let { by[P.GRAIN_DEPTH] = it }; if (how != null) { p.put(P.GRAIN_J, how.jitter()); if (d > 0) p.put(P.GRAIN_MIN, ((o.num("minimumDepth") ?: 0.0) / 100 / d).let { if (soft) it else sqrt(it) }) } }
        if (tool != null) { p.put(P.FLOW, tool.num("flow")?.div(100)?.coerceAtLeast(.02)); blends[tool.str("Md  ")]?.let { p[P.BLEND] = it.id.toFloat() }
            if (tool.type == "MixB") { p[P.WET] = 1f; p.put(P.PULL, tool.num("mix")?.div(100)); p.put(P.DILUTION, tool.num("wetness")?.div(100)); p.put(P.CHARGE, tool.num("dryness")?.div(100)?.coerceAtLeast(.05)) } }
        // Il pennello doppio: la seconda punta misura quanto dice il file rispetto alla prima.
        val two = o.obj("dualBrush")?.takeIf { it.on("useDualBrush") }?.let { d -> val s = d.obj("Brsh") ?: return@let null; val q = HashMap<P, Float>(); val own = HashMap<P, Drive>(); val (d2, b2, t2) = shape(s, d, tips, q, own); if (d.on("Flip")) q[P.FLIP] = 1f; q.size(d2)
            p[P.DUAL_MODE] = duals[d.str("BlnM")] ?: 1f; p.put(P.DUAL_SIZE, d2 / dia.toDouble()); BrushFile(Brush("", clean(s.str("Nm  ") ?: "").ifBlank { tr("Seconda punta") }, MINE, b2, custom = true, values = q.filter { (k, v) -> v != k.def }, drives = own.filter { (k, _) -> (q[k] ?: 0f) > 0f }), t2) }
        val at = p.size(dia); val strength = (tool?.num("Opct") ?: tool?.num("Prs ") ?: 100.0) / 100
        return BrushFile(Brush("", clean(o.str("Nm  ") ?: "").ifBlank { fallback }, set, built, custom = true, size = at, opacity = strength.toFloat().coerceIn(.05f, 1f), values = p.filter { (k, v) -> v != k.def }, drives = by.filter { (k, _) -> (p[k] ?: 0f) > 0f }), tip, paper?.let { if (o.on("InvT")) it.tip.negative else it.tip }, two)
    }
}
