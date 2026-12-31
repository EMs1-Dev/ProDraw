package com.enricomika.prodraw.io

import com.enricomika.prodraw.tr
import com.enricomika.prodraw.brush.Brush
import com.enricomika.prodraw.brush.Drive
import com.enricomika.prodraw.brush.P
import com.enricomika.prodraw.engine.Blend
import com.enricomika.prodraw.engine.Tool
import com.enricomika.prodraw.engine.Gamut
import com.enricomika.prodraw.engine.hsvToRgb
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.nio.ByteBuffer
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import org.json.JSONArray
import org.json.JSONObject

/** Immagine in scala di grigi: 255 = colore pieno. */
class Gray(val w: Int, val h: Int, val px: ByteArray)

/** Punta di un pennello importato: già in grigi, da leggere al momento con [read], oppure un PNG. [inverted]: nel PNG il chiaro non dipinge. */
class Tip(private val now: Gray? = null, val png: ByteArray? = null, val inverted: Boolean = false, private val read: (() -> Gray)? = null) {
    val gray get() = now ?: read?.invoke()
    /** La stessa immagine con chiari e scuri scambiati. */
    val negative: Tip by lazy { Tip(read = { val g = gray!!; Gray(g.w, g.h, ByteArray(g.px.size) { (255 - (g.px[it].toInt() and 255)).toByte() }) }) }
}
/** [second]: seconda punta di un pennello doppio. [sheen]: grana del materiale, [burr] quella della sola ruvidità. [sign]: la firma, quando è un'immagine. [photo]: chi l'ha fatto. */
class BrushFile(val brush: Brush, val shape: Tip? = null, val grain: Tip? = null, val second: BrushFile? = null, val sheen: Tip? = null, val sign: Tip? = null, val photo: Tip? = null, val burr: Tip? = null) { fun copy(set: String) = BrushFile(brush.copy(set = set), shape, grain, second, sheen, sign, photo, burr) }

/** Lettura di pennelli e tavolozze da file di altri programmi. Niente dipendenze da Android, tranne org.json. */
object Import {
    private const val MAX = 256L shl 20

    fun unzip(b: ByteArray): Map<String, ByteArray> {
        val m = LinkedHashMap<String, ByteArray>(); var total = 0L
        ZipInputStream(ByteArrayInputStream(b)).use { z -> while (true) { val e = z.nextEntry ?: break; if (e.isDirectory) continue; val o = ByteArrayOutputStream(); val buf = ByteArray(1 shl 16)
            while (true) { val n = z.read(buf); if (n < 0) break; total += n; check(total < MAX) { tr("File troppo grande") }; o.write(buf, 0, n) }; m[e.name] = o.toByteArray() } }
        return m
    }
    private fun isZip(b: ByteArray) = b.size > 4 && b[0] == 'P'.code.toByte() && b[1] == 'K'.code.toByte()
    private fun ByteArray.str(o: Int, n: Int) = String(this, o, n, Charsets.ISO_8859_1)
    private fun utf16(b: ByteBuffer, chars: Int): String { check(chars in 0..4096); val a = ByteArray(chars * 2); b.get(a); return String(a, Charsets.UTF_16BE).trimEnd('\u0000') }

    // ==== pennelli ====

    /** Vero per i file che [brushes] sa leggere. */
    fun isBrush(b: ByteArray): Boolean = isZip(b) || b.size > 8 && b[0] == 0.toByte() && b[1] in listOf<Byte>(1, 2, 6, 7, 8, 9, 10)

    /** Un .abr si legge anche direttamente dal file, senza portarlo in memoria. */
    fun abr(b: ByteBuffer, file: String): List<BrushFile> = Abr.read(b, file)

    /** Una libreria intera: il nome e le sue raccolte, in ordine. */
    class Shelf(val name: String, val sets: List<SetCard>)
    /** [shelf]: c'è se il file è una libreria intera e non dei pennelli sciolti. */
    class Pack(val brushes: List<BrushFile>, val shelf: Shelf? = null)

    fun pack(b: ByteArray, file: String): Pack {
        if (!isZip(b)) return Pack(abr(ByteBuffer.wrap(b), file))
        val z = unzip(b); val own = z["brushes.json"] ?: return Pack(foreign(z, file))
        return Pack(own(z, own), z["library.json"]?.let { j -> runCatching { val o = JSONObject(String(j)); val s = o.getJSONArray("sets"); Shelf(o.getString("name").trim().take(40).ifEmpty { file.take(40) }, List(s.length()) { s.getJSONObject(it).let { x -> SetCard("", x.getString("name").take(40), x.optString("icon")) } }) }.getOrNull() })
    }
    fun brushes(b: ByteArray, file: String) = pack(b, file).brushes

    private fun foreign(z: Map<String, ByteArray>, file: String): List<BrushFile> {
        // I pennelli doppi tengono la seconda punta in una sottocartella.
        val dirs = z.keys.filter { it.endsWith("Brush.archive") && "__MACOSX" !in it && !it.endsWith("Sub01/Brush.archive") }.map { it.removeSuffix("Brush.archive") }
        check(dirs.isNotEmpty()) { tr("Nel file non ci sono pennelli") }
        // Una raccolta dice il suo nome e l'ordine dei pennelli. Se sono più d'una, ogni pennello sta in quella della sua cartella.
        val infos = z.entries.filter { it.key.endsWith("brushset.plist") && "__MACOSX" !in it.key }.mapNotNull { e -> runCatching { e.key.removeSuffix("brushset.plist") to Plist.plain(e.value) }.getOrNull() }
        val groups = dirs.groupBy { d -> infos.filter { d.startsWith(it.first) }.maxByOrNull { it.first.length } ?: infos.singleOrNull() }; var n = 0
        return groups.flatMap { (g, ds) -> val info = g?.second; val order = (info?.get("brushes") as? List<*>)?.map { "$it" } ?: emptyList(); val set = (info?.get("name") as? String)?.trim()?.take(40)?.ifBlank { null } ?: if (dirs.size > 1) file.trim().take(40) else null
            ds.sortedBy { d -> order.indexOf(d.trimEnd('/').substringAfterLast('/')).let { if (it < 0) Int.MAX_VALUE else it } }.map { d -> n++; archive(z, d, if (dirs.size > 1) "$file $n" else file).let { if (set != null) it.copy(set) else it } } }
    }

    // ---- formato di ProDraw: uno zip con brushes.json e le immagini usate ----

    /** Con [shelf] il file è una libreria: chi lo apre la ritrova intera, con le raccolte nello stesso ordine. */
    fun export(all: List<Brush>, shelf: Shelf? = null, image: (String) -> ByteArray?): ByteArray { val list = all.map { it.copy(back = null, shelf = "") } // il punto di ripristino e la libreria restano a chi li ha creati
        val o = ByteArrayOutputStream(); val z = ZipOutputStream(o); fun put(n: String, b: ByteArray) { z.putNextEntry(ZipEntry(n)); z.write(b); z.closeEntry() }
        for (n in list.flatMap { it.files }.distinct()) image(n)?.let { put(n.removePrefix("file:"), it) }
        put("brushes.json", JSONArray().apply { list.forEach { put(Settings.json(it)) } }.toString().toByteArray())
        if (shelf != null) put("library.json", JSONObject().put("name", shelf.name).put("sets", JSONArray().apply { shelf.sets.forEach { put(JSONObject().put("name", it.name).put("icon", it.icon)) } }).toString().toByteArray()); z.finish(); return o.toByteArray()
    }

    private fun own(z: Map<String, ByteArray>, j: ByteArray): List<BrushFile> { val a = JSONArray(String(j)); fun tip(n: String) = if (n.startsWith("file:")) z[n.removePrefix("file:")]?.let { Tip(png = it, inverted = true) } else null
        fun bare(n: String) = if (n.startsWith("file:")) "" else n
        fun file(b: Brush): BrushFile = BrushFile(b.copy(shape = bare(b.shape), grain = bare(b.grain), sheen = bare(b.sheen), burr = bare(b.burr), sign = bare(b.sign), photo = bare(b.photo), dual = null, back = null), tip(b.shape), tip(b.grain), b.dual?.let { file(it) }, tip(b.sheen), tip(b.sign), tip(b.photo), tip(b.burr))
        return List(a.length()) { file(Settings.brush(a.getJSONObject(it))) } }

    // ---- .brush e .brushset: cartelle con immagini e un archivio di proprietà ----

    /** Fusione del pennello, nella numerazione di quel formato. */
    private val modes = mapOf(1 to Blend.MULTIPLY, 2 to Blend.SCREEN, 3 to Blend.ADD, 4 to Blend.LIGHTEN, 5 to Blend.EXCLUSION, 6 to Blend.DIFFERENCE, 7 to Blend.SUBTRACT, 8 to Blend.LINEAR_BURN, 9 to Blend.COLOR_DODGE, 10 to Blend.COLOR_BURN, 11 to Blend.OVERLAY, 12 to Blend.HARD_LIGHT,
        13 to Blend.COLOR, 14 to Blend.LUMINOSITY, 15 to Blend.HUE, 16 to Blend.SATURATION, 17 to Blend.SOFT_LIGHT, 19 to Blend.DARKEN)
    /** Il 100% di quei pennelli, in pixel. */
    private const val FULL = 220f

    /** I parametri di quel motore non sono i nostri: ognuno passa al nostro più vicino, nella sua unità di misura. */
    private fun archive(z: Map<String, ByteArray>, dir: String, fallback: String): BrushFile {
        val v = runCatching { Plist.keyed(z.getValue(dir + "Brush.archive")) }.getOrDefault(emptyMap())
        fun f(k: String): Float? = (v[k] as? Number)?.toFloat()?.takeIf { it.isFinite() }
        fun on(k: String) = v[k] == true || (v[k] as? Number)?.toInt() == 1
        fun bundled(k: String) = (v[k] as? String)?.takeIf { it != "\$null" && it.isNotBlank() }?.lowercase()
        val p = HashMap<P, Float>(); fun set(k: P, x: Float?) { if (x != null) p[k] = x.coerceIn(k.min, k.max) }
        set(P.SPACING, f("plotSpacing")?.coerceAtLeast(.03f)); set(P.JITTER, f("plotJitter")); set(P.FADE, f("dynamicsFalloff")?.let { it * .8f })
        set(P.STREAMLINE, f("plotSmoothing")); set(P.STABILIZE, f("plotMovingAverageStabilization"))
        set(P.TAPER_IN, f("pencilTaperStartLength")); set(P.TAPER_OUT, f("pencilTaperEndLength"))
        if ((p[P.TAPER_IN] ?: 0f) + (p[P.TAPER_OUT] ?: 0f) > 0f) { set(P.TAPER_SIZE, f("pencilTaperSize")); set(P.TAPER_OPACITY, f("pencilTaperOpacity")?.let { (1 - it) * .5f }) }
        set(P.TAPER_TIP, f("pencilTaperShape")?.takeIf { (p[P.TAPER_IN] ?: 0f) + (p[P.TAPER_OUT] ?: 0f) > 0f })
        // Con il dito valgono estremità sue, se sono diverse.
        val start = f("taperStartLength") ?: 0f; val end = f("taperEndLength") ?: 0f
        if (start + end > 0f || (p[P.TAPER_IN] ?: 0f) + (p[P.TAPER_OUT] ?: 0f) > 0f) { p[P.TOUCH_TAPER] = 1f; set(P.TOUCH_IN, start); set(P.TOUCH_OUT, end); if (start + end > 0f) { set(P.TOUCH_SIZE, f("taperSize")); set(P.TOUCH_OPACITY, f("taperOpacity")?.let { (1 - it) * .5f }); set(P.TOUCH_TIP, f("taperShape")); set(P.TOUCH_PRESS, f("taperPressure")) } }
        set(P.MOTION, f("plotFFTSmoothingAmount")); set(P.MOTION_EXPR, f("plotFFTSmoothingBias")); set(P.COUNT_J, f("shapeCountJitter"))
        if (on("pencilTipAnimation") && (p[P.TAPER_OUT] ?: 0f) + (p[P.TOUCH_OUT] ?: 0f) > 0f) p[P.TAPER_LIVE] = 1f; set(P.PRESS_EASE, f("dynamicsPressureSmoothing")); if (on("pencilTaperSizeLinked") && p[P.TAPER_IN] == p[P.TAPER_OUT] && (p[P.TAPER_IN] ?: 0f) > 0f) p[P.TAPER_LINK] = 1f; if (on("taperSizeLinked") && p.containsKey(P.TOUCH_IN) && p[P.TOUCH_IN] == p[P.TOUCH_OUT]) p[P.TOUCH_LINK] = 1f; if (on("stamp")) p[P.STAMP] = 1f
        set(P.MIN_ALPHA, f("minOpacity")); set(P.MAX_ALPHA, f("maxOpacity")?.takeIf { it > 0f && it >= (f("minOpacity") ?: 0f) })
        set(P.BLUR, f("dynamicsBlur")); set(P.BLUR_J, f("dynamicsBlurJitter")); set(P.PRESS_BLEED, f("dynamicsPressureBleed")?.let(Math::abs)); set(P.TILT_BLEED, f("dynamicsTiltBleed")?.let(Math::abs))
        // Gli angoli sono in radianti.
        val deg = (180 / Math.PI).toFloat(); val turn = Math.PI.toFloat()
        if (on("shapeRandomise")) p[P.SPIN_S] = 1f; set(P.SCATTER, f("shapeScatter")?.let { Math.abs(it) / turn }); set(P.COUNT, f("shapeCount")?.let { if (it <= 1f) Math.round(it * 16).toFloat() else it }); set(P.ROUNDNESS, f("shapeRoundness"))
        set(P.ANGLE, f("shapeAngle")?.let { a -> (a * deg + 540f).mod(360f) - 180f }); p[P.FOLLOW] = 0f; set(P.FOLLOW, f("shapeRotation")); p[P.AZIMUTH] = if (on("shapeAzimuth")) 1f else 0f; if (on("shapeFlipXJitter")) p[P.FLIP] = 1f; if (on("shapeFlipYJitter")) p[P.FLIP_Y] = 1f
        set(P.FLOW, f("dynamicsGlazedFlow")?.coerceAtLeast(.05f)); set(P.WET_EDGE, f("wetEdgesAmount")?.let { it * .6f }); set(P.BURN, f("burntEdgesAmount")); modes[f("burntEdgesBlendMode")?.toInt()]?.let { set(P.BURN_MODE, it.id.toFloat()) }; modes[f("extendedBlend")?.toInt()?.takeIf { it != 0 } ?: f("blendMode")?.toInt()]?.let { p[P.BLEND] = it.id.toFloat() }
        f("dynamicsMix")?.takeIf { it > .02f }?.let { p[P.WET] = 1f; set(P.PULL, it); set(P.DILUTION, f("dynamicsWetness") ?: .2f); set(P.CHARGE, f("dynamicsLoad")?.coerceAtLeast(.3f)); set(P.ATTACK, f("dynamicsWetAccumulation")); set(P.WET_J, f("dynamicsWetnessJitter")) }
        set(P.HUE_J, f("dynamicsJitterHue")); set(P.SAT_J, f("dynamicsJitterSaturation")); set(P.LIGHT_J, f("dynamicsJitterLightness")); set(P.DARK_J, f("dynamicsJitterDarkness")); set(P.SEC_J, f("jitterSecondary")); set(P.SEC_S, f("jitterStrokeSecondary")); set(P.HUE_S, f("dynamicsJitterStrokeHue")); set(P.SAT_S, f("dynamicsJitterStrokeSaturation")); set(P.LIGHT_S, f("dynamicsJitterStrokeLightness")); set(P.DARK_S, f("dynamicsJitterStrokeDarkness"))
        set(P.SPEED_SIZE, f("dynamicsSpeedSize")?.let { it * .5f }); set(P.SPEED_FLOW, f("dynamicsSpeedOpacity")?.let { it * .5f }); set(P.SIZE_J, f("dynamicsJitterSize")); set(P.FLOW_J, f("dynamicsJitterOpacity"))
        set(P.PRESS_SIZE, f("dynamicsPressureSize")?.let(Math::abs)); set(P.PRESS_OPACITY, f("dynamicsPressureOpacity")?.let(Math::abs))
        set(P.TILT_SIZE, f("dynamicsTiltSize")?.let { Math.abs(it) * 3f }); set(P.TILT_OPACITY, f("dynamicsTiltOpacity")?.let(Math::abs)); set(P.TILT_GRADE, f("dynamicsTiltGradation")?.let(Math::abs)); if ((p[P.TILT_SIZE] ?: 0f) > 0f) set(P.TILT_GRAIN, f("dynamicsTiltCompression")?.let { 1f - it })
        if (v["texturizedGrainFollowsCamera"] == false) p[P.GRAIN_CAMERA] = 0f; if (z.containsKey(dir + "Sub01/Brush.archive")) modes[f("dualBlendMode")?.toInt()]?.let { if (it.id <= Blend.DIVIDE.id) p[P.DUAL_MODE] = com.enricomika.prodraw.brush.dualOf(it) }
        for ((k, a, t) in listOf(Triple("Hue", P.PRESS_HUE, P.TILT_HUE), Triple("Saturation", P.PRESS_SAT, P.TILT_SAT), Triple("Brightness", P.PRESS_VAL, P.TILT_VAL), Triple("SecondaryColor", P.PRESS_SEC, P.TILT_SEC))) { set(a, f("dynamicsPressure$k")); set(t, f("dynamicsTilt$k")) }
        // Là si dice quanto resta aperta la punta a mano leggera, o con la penna inclinata.
        set(P.PRESS_ROUND, f("dynamicsPressureShapeRoundness")?.let { -it * (1f - (f("dynamicsPressureShapeRoundnessMinimum") ?: 1f)) }); set(P.TILT_ROUND, f("dynamicsTiltShapeRoundness")?.let { it * (1f - (f("dynamicsTiltShapeRoundnessMinimum") ?: 1f)) })
        // Ogni pennello di quel formato ha un materiale: conta solo se qualcuno l'ha cambiato.
        val metal = f("metallicAmount") ?: 0f; val rough = f("roughnessAmount") ?: .5f; if (metal > 0f || Math.abs(rough - .5f) > .005f) { p[P.MATTER] = 1f; set(P.METAL, metal); set(P.ROUGH, rough) }
        // Il cursore va dalla misura minima alla massima, dove l'autore lo ha lasciato.
        val starts = HashMap<Tool, Pair<Float, Float>>(); var at = .35f; val top = f("maxSize")
        if (top != null && top > 0f) { val lo = (f("minSize") ?: 0f).coerceIn(0f, top) * FULL; val hi = top * FULL; set(P.MIN_SIZE, lo.coerceAtLeast(1f)); set(P.MAX_SIZE, maxOf(hi, p.getValue(P.MIN_SIZE)))
            val a = p.getValue(P.MIN_SIZE); val b = p.getValue(P.MAX_SIZE)
            fun slide(x: Float): Float { val px = lo + (hi - lo) * x.coerceIn(0f, 1f); return if (b - a < 1f) 1f else Math.sqrt(((px - a) / (b - a)).toDouble().coerceIn(.0025, 1.0)).toFloat() }
            at = slide(f("paintSize") ?: .3f); for ((t, k) in listOf(Tool.SMUDGE to "smudge", Tool.ERASER to "erase")) f(k + "Size")?.let { starts[t] = slide(it) to (f(k + "Opacity") ?: 1f).coerceIn(.05f, 1f) } }
        val shape = z[dir + "Shape.png"]; val grain = z[dir + "Grain.png"]; val tip = bundled("bundledShapePath"); val paper = bundled("bundledGrainPath")
        if (shape == null) p[P.HARDNESS] = if (tip == null || "hard" in tip) 1f else if ("soft" in tip) 0f else .5f
        val built = if (grain == null && paper != null && "blank" !in paper) "carta" else ""
        if (grain != null || built.isNotEmpty()) { set(P.GRAIN_DEPTH, f("grainDepth") ?: .8f); if (p[P.GRAIN_DEPTH] == 0f) p[P.GRAIN_DEPTH] = .8f; set(P.GRAIN_MIN, f("grainDepthMinimum")); set(P.GRAIN_J, f("grainDepthJitter")); // Tutto a destra la grana sta ferma sulla tela; più è a sinistra, più la punta se la porta dietro.
            val still = f("textureMovement") ?: 1f; p[P.GRAIN_MOVING] = if (still < .995f) 1f else 0f
            if (still < .995f) { set(P.GRAIN_FOLLOW, 1f - still); p[P.GRAIN_START] = if (v["textureOffsetJitter"] == false) 2f else 1f; set(P.GRAIN_ZOOM, f("textureZoom")?.let { 1f - it }) }
            set(P.GRAIN_SCALE, f("textureScale")?.let { it * 2 }); set(P.GRAIN_CONTRAST, f("textureContrast")?.let { 1f + it * 2 }); set(P.GRAIN_BRIGHT, f("textureBrightness")?.let { it * .5f }); modes[f("grainBlendMode")?.toInt()]?.let { set(P.GRAIN_BLEND, it.id.toFloat()) }
            // Là la rotazione è rispetto alla tela, qui rispetto alla punta, che può già girare.
            if (p[P.GRAIN_MOVING] == 1f) f("textureRotation")?.let { set(P.GRAIN_TURN, it - p.getValue(P.FOLLOW)) } }
        // Le date partono dal 2001.
        val made = ((v["creationDate"] as? Map<*, *>)?.get("NS.time") as? Number)?.toDouble()?.takeIf { it > 0 }?.let { ((it + 978_307_200) * 1000).toLong() } ?: 0L
        // Là il filtro è spento, com'era una volta o migliorato.
        fun filter(k: String) = if (v[k + "Filter"] == false) 2f else if ((f(k + "FilterMode") ?: 0f) >= 1f) 1f else 0f
        if (shape != null) set(P.SHAPE_FILTER, filter("shape")); if (grain != null) set(P.GRAIN_FILTER, filter("texture"))
        val author = (v["authorName"] as? String)?.takeIf { it != "\$null" }?.trim()?.take(80) ?: ""
        return BrushFile(Brush("", (v["name"] as? String)?.takeIf { it.isNotBlank() && it != "\$null" } ?: fallback, "Personali", grain = built, custom = true, size = at, opacity = (f("paintOpacity") ?: 1f).coerceIn(.05f, 1f), values = p.filter { (k, x) -> x != k.def }, author = author, made = made,
                curves = bends.mapNotNull { (e, k) -> if ((p[e] ?: 0f) == 0f) null else drawn(v["dynamicsPressure${k}Curve"])?.let { e to it } }.toMap(), drives = leaned.filter { (k, l) -> l.any(::on) && (p[k] ?: 0f) > 0f }.mapValues { Drive.TILT }, starts = starts),
            shape?.let { Tip(png = it, inverted = on("shapeInverted")) }, grain?.let { Tip(png = it, inverted = on("textureInverted")) },
            (dir + "Sub01/").takeIf { z.containsKey(it + "Brush.archive") && !dir.endsWith("Sub01/") }?.let { archive(z, it, tr("Seconda punta")) }, sign = z[dir + "Signature/SignaturePicture.png"]?.let { Tip(png = it, inverted = true) }, photo = z[dir + "AuthorPicture/AuthorPicture.png"]?.let { Tip(png = it, inverted = true) })
    }

    /** I valori che là crescono inclinando la penna. */
    private val leaned = mapOf(P.JITTER to listOf("plotJitterTilt"), P.COUNT to listOf("shapeCountTilt"), P.GRAIN_DEPTH to listOf("textureDepthTilt"), P.HUE_J to listOf("hueJitterTilt"), P.SAT_J to listOf("saturationJitterTilt"), P.LIGHT_J to listOf("lightnessJitterTilt"), P.DARK_J to listOf("darknessJitterTilt"), P.ATTACK to listOf("attackTilt"), P.SEC_J to listOf("secondaryColorJitterTilt"))
    /** Le curve disegnate a mano per ogni effetto della pressione. */
    private val bends = mapOf(P.PRESS_SIZE to "Size", P.PRESS_OPACITY to "Opacity", P.PRESS_BLEED to "Bleed", P.PRESS_ROUND to "ShapeRoundness", P.PRESS_HUE to "Hue", P.PRESS_SAT to "Saturation", P.PRESS_VAL to "Brightness", P.PRESS_SEC to "SecondaryColor")
    /** Una di quelle curve; nulla se manca o è la diagonale, che non cambia niente. */
    internal fun drawn(curve: Any?): List<Pair<Float, Float>>? {
        val l = ((curve as? Map<*, *>)?.get("points") as? Map<*, *>)?.get("NS.objects") as? List<*> ?: return null
        return com.enricomika.prodraw.brush.curveOf(l.mapNotNull { s -> Regex("[-0-9.eE]+").findAll("$s").mapNotNull { it.value.toFloatOrNull() }.toList().takeIf { it.size == 2 }?.let { it[0] to it[1] } })?.takeIf { c -> c.first().first > .01f || c.last().first < .99f || c.any { Math.abs(it.first - it.second) > .01f } }
    }

    // ==== tavolozze ====

    private fun rgb(r: Float, g: Float, b: Float): Int { val c = { v: Float -> (v.coerceIn(0f, 1f) * 255 + .5f).toInt() }; return (255 shl 24) or (c(r) shl 16) or (c(g) shl 8) or c(b) }
    private fun lab(l: Float, a: Float, b: Float) = Gamut.rgb(Gamut.fromLab(doubleArrayOf(l.toDouble(), a.toDouble(), b.toDouble()))).let { rgb(it[0], it[1], it[2]) }

    /** [cmyk] converte gli inchiostri (0..1) in colore. Nullo se il formato non è riconosciuto (forse è un'immagine). */
    fun palettes(b: ByteArray, file: String, cmyk: (FloatArray) -> Int): List<Palette>? {
        val r = when {
            isZip(b) -> unzip(b).entries.firstOrNull { it.key.endsWith("Swatches.json") }?.let { swatches(String(it.value), file) } ?: error(tr("Nel file non ci sono tavolozze"))
            b.size > 12 && b.str(0, 4) == "ASEF" -> ase(b, file, cmyk)
            b.size > 12 && b.str(0, 12) == "GIMP Palette" -> gpl(String(b), file)
            file.endsWith(".act", true) && b.size >= 768 -> { val n = if (b.size >= 772) (ByteBuffer.wrap(b).getShort(768).toInt() and 0xFFFF).takeIf { it in 1..256 } ?: 256 else 256; listOf(Palette(file.substringBeforeLast('.'), (0 until n).map { rgb((b[it * 3].toInt() and 255) / 255f, (b[it * 3 + 1].toInt() and 255) / 255f, (b[it * 3 + 2].toInt() and 255) / 255f) })) }
            file.endsWith(".aco", true) || b.size > 4 && b[0] == 0.toByte() && b[1] in 1..2 && (b.size - 4) >= (ByteBuffer.wrap(b).getShort(2).toInt() and 0xFFFF) * 10 -> aco(b, file, cmyk)
            b.size < 100_000 && b.none { it in 0..8 || it < 0 } -> Regex("(?m)^\\s*(?:#|0x)?([0-9A-Fa-f]{6}|[0-9A-Fa-f]{8})\\s*$").findAll(String(b)).map { (0xFF000000 or it.groupValues[1].takeLast(6).toLong(16)).toInt() }.toList().let { if (it.isEmpty()) null else listOf(Palette(file.substringBeforeLast('.'), it)) }
            else -> null
        } ?: return null
        val clean = r.map { it.copy(name = it.name.ifBlank { file.substringBeforeLast('.') }.take(60), names = it.names.map(::called)).tidy() }.filter { it.colors.isNotEmpty() }
        check(clean.isNotEmpty()) { tr("La tavolozza è vuota") }; return clean
    }

    /** Il nome di un colore, se è un nome: molti programmi ci scrivono il codice o i valori, che si vedono già. */
    private fun called(s: String) = s.trim().trimEnd('\u0000').take(40).let { if (Regex("(?i)#?[0-9a-f]{6}([0-9a-f]{2})?|untitled|swatch ?\\d*|colou?r ?\\d*|[rcg][=:] ?\\d.*").matches(it)) "" else it }

    private fun aco(b: ByteArray, file: String, cmyk: (FloatArray) -> Int): List<Palette> {
        // Dopo l'elenco semplice i file più nuovi lo ripetono con i nomi: si legge quello.
        val d = ByteBuffer.wrap(b); val twice = 4 + (d.getShort(2).toInt() and 0xFFFF) * 10; if (d.getShort(0).toInt() == 1 && b.size > twice + 4 && d.getShort(twice).toInt() == 2) d.position(twice)
        val v = d.short.toInt(); val n = d.short.toInt() and 0xFFFF; val o = ArrayList<Int>(); val names = ArrayList<String>()
        for (i in 0 until n) { if (d.remaining() < 10) break
            val m = d.short.toInt(); val raw = IntArray(4) { d.short.toInt() }; val u = FloatArray(4) { (raw[it] and 0xFFFF) / 65535f }
            when (m) { 0 -> o += rgb(u[0], u[1], u[2]); 1 -> o += hsvToRgb(u[0], u[1], u[2]); 2 -> o += cmyk(FloatArray(4) { 1 - u[it] }); 7 -> o += lab(raw[0] / 100f, raw[1] / 100f, raw[2] / 100f); 8 -> o += (1 - (raw[0] and 0xFFFF) / 10000f).let { rgb(it, it, it) } }
            val name = if (v == 2 && d.remaining() >= 4) { d.position(d.position() + 2); utf16(d, d.short.toInt() and 0xFFFF) } else ""; while (names.size < o.size) names += name }
        return listOf(Palette(file.substringBeforeLast('.'), o, names = names))
    }

    private fun ase(b: ByteArray, file: String, cmyk: (FloatArray) -> Int): List<Palette> {
        val d = ByteBuffer.wrap(b); d.position(8); val n = d.int; val o = ArrayList<Pair<String, ArrayList<Pair<Int, String>>>>(); var cur: ArrayList<Pair<Int, String>>? = null; val loose = ArrayList<Pair<Int, String>>()
        for (i in 0 until n) { if (d.remaining() < 6) break
            val t = d.short.toInt() and 0xFFFF; val len = d.int; val end = d.position() + len; if (len < 0 || end > b.size) break
            if (t == 0xC001) { cur = ArrayList(); o += utf16(d, d.short.toInt()) to cur } else if (t == 0xC002) cur = null
            else if (t == 1) { val name = utf16(d, d.short.toInt()); val m = ByteArray(4).also { d.get(it) }.str(0, 4); fun f() = d.float
                val c = when (m) { "RGB " -> rgb(f(), f(), f()); "CMYK" -> cmyk(FloatArray(4) { f() }); "LAB " -> lab(f() * 100, f(), f()); "Gray" -> f().let { rgb(it, it, it) }; else -> null }
                if (c != null) (cur ?: loose) += c to name }
            d.position(end) }
        fun made(n: String, l: List<Pair<Int, String>>) = Palette(n, l.map { it.first }, names = l.map { it.second })
        return listOf(made(file.substringBeforeLast('.'), loose)) + o.map { made(it.first, it.second) }
    }

    fun toAse(p: Palette) = toAse(listOf(p))
    /** Più tavolozze in un file solo: ognuna è un gruppo. */
    fun toAse(l: List<Palette>): ByteArray { val o = ByteArrayOutputStream(); val d = DataOutputStream(o); d.writeBytes("ASEF"); d.writeInt(0x00010000); d.writeInt(l.sumOf { it.colors.size + 2 })
        fun name(s: String) { d.writeShort(s.length + 1); d.writeChars(s); d.writeShort(0) }
        for (p in l) { d.writeShort(0xC001); d.writeInt(2 + (p.name.length + 1) * 2); name(p.name)
            for ((i, c) in p.colors.withIndex()) { val n = p.given(i).ifEmpty { "%06X".format(c and 0xFFFFFF) }; d.writeShort(1); d.writeInt(2 + (n.length + 1) * 2 + 4 + 12 + 2); name(n); d.writeBytes("RGB "); for (s in intArrayOf(16, 8, 0)) d.writeFloat((c shr s and 255) / 255f); d.writeShort(2) }
            d.writeShort(0xC002); d.writeInt(0) }
        return o.toByteArray() }

    private fun gpl(t: String, file: String) = listOf(Palette(Regex("(?m)^Name:\\s*(.+)$").find(t)?.groupValues?.get(1)?.trim() ?: file.substringBeforeLast('.'),
        gplLine.findAll(t).map { m -> rgb(m.groupValues[1].toInt() / 255f, m.groupValues[2].toInt() / 255f, m.groupValues[3].toInt() / 255f) }.toList(), names = gplLine.findAll(t).map { it.groupValues[4] }.toList()))
    private val gplLine = Regex("(?m)^[ \\t]*(\\d{1,3})[ \\t]+(\\d{1,3})[ \\t]+(\\d{1,3})[ \\t]*(.*)$")

    private fun swatches(t: String, file: String): List<Palette> { val a = if (t.trimStart().startsWith("[")) JSONArray(t) else JSONArray().put(JSONObject(t))
        return List(a.length()) { i -> val p = a.getJSONObject(i); val s = p.getJSONArray("swatches"); Palette(p.optString("name", file), (0 until s.length()).mapNotNull { k -> s.optJSONObject(k)?.let { hsvToRgb(it.getDouble("hue").toFloat(), it.getDouble("saturation").toFloat(), it.getDouble("brightness").toFloat()) } }) } }

    /** I colori principali di un'immagine (ARGB): taglio della mediana, poi ordinati per tono e luce. */
    fun dominant(px: IntArray, n: Int = 24): List<Int> {
        val p = px.filter { it ushr 24 > 128 }; if (p.isEmpty()) return emptyList()
        fun ch(c: Int, k: Int) = c shr (16 - 8 * k) and 255
        fun spread(b: List<Int>) = (0..2).map { k -> val v = b.map { ch(it, k) }; k to v.max() - v.min() }.maxBy { it.second }
        val boxes = arrayListOf(p)
        while (boxes.size < n) { val i = boxes.indices.maxBy { val b = boxes[it]; spread(b).second * Math.cbrt(b.size.toDouble()) }; val (k, w) = spread(boxes[i]); if (w < 6) break
            val s = boxes.removeAt(i).sortedBy { ch(it, k) }; val mid = (ch(s.first(), k) + ch(s.last(), k)) / 2; val cut = ((s.indexOfFirst { ch(it, k) > mid } + s.size / 2) / 2).coerceIn(1, s.size - 1); boxes += s.subList(0, cut); boxes += s.subList(cut, s.size) }
        val c = boxes.map { b -> (255 shl 24) or (0..2).fold(0) { a, k -> a or (b.sumOf { ch(it, k).toLong() } / b.size).toInt().shl(16 - 8 * k) } }.distinct()
        fun lum(c: Int) = ch(c, 0) * .3f + ch(c, 1) * .59f + ch(c, 2) * .11f
        fun hue(c: Int): Int { val mx = (0..2).maxOf { ch(c, it) }; val mn = (0..2).minOf { ch(c, it) }; if (mx - mn < 24) return -1; val r = ch(c, 0); val g = ch(c, 1); val b = ch(c, 2); val d = (mx - mn).toFloat(); return ((if (mx == r) (g - b) / d + 6 else if (mx == g) (b - r) / d + 2 else (r - g) / d + 4) % 6).toInt() }
        return c.sortedWith(compareBy({ hue(it) }, { lum(it) }))
    }
}

/** Il minimo per leggere una lista binaria di proprietà: numeri, testi, elenchi e gruppi. */
private object Plist {
    private class Uid(val i: Int)
    private class Reader(val b: ByteArray) {
        val bb: ByteBuffer = ByteBuffer.wrap(b); fun n(o: Int, l: Int): Long { var v = 0L; for (i in 0 until l) v = (v shl 8) or (b[o + i].toLong() and 255); return v }
        val t = b.size - 32; val os = b[t + 6].toInt(); val rs = b[t + 7].toInt(); val count = n(t + 8, 8).toInt(); val top = n(t + 16, 8).toInt(); val table = n(t + 24, 8).toInt(); init { check(count in 1..1_000_000) }
        /** Elenchi e gruppi restano numeri di oggetto, da aprire solo se servono. */
        fun obj(i: Int, depth: Int = 0): Any? {
            check(i in 0 until count && depth < 12); var o = n(table + i * os, os).toInt(); val m = b[o].toInt() and 255; val kind = m shr 4; var len = m and 15; o++
            if (kind >= 4 && kind != 8 && len == 15) { val k = 1 shl (b[o].toInt() and 15); len = n(o + 1, k).toInt(); o += 1 + k }
            return when (kind) { 0 -> if (m == 9) true else if (m == 8) false else null; 1 -> n(o, 1 shl len); 2 -> if (len == 2) bb.getFloat(o) else if (len == 3) bb.getDouble(o) else null
                5 -> String(b, o, len, Charsets.US_ASCII); 6 -> String(b, o, len * 2, Charsets.UTF_16BE); 8 -> Uid(n(o, len + 1).toInt())
                10 -> List(len) { n(o + it * rs, rs).toInt() }; 13 -> (0 until len).associate { "${obj(n(o + it * rs, rs).toInt(), depth + 1)}" to n(o + (len + it) * rs, rs).toInt() }; else -> null }
        }
        /** Tutto aperto. [list]: gli oggetti a cui puntano i riferimenti di un archivio. */
        fun open(i: Int, list: List<*>?, depth: Int = 0): Any? { if (depth > 6) return null
            return when (val v = obj(i)) { is Uid -> (list?.getOrNull(v.i) as? Int)?.let { open(it, list, depth + 1) }; is Map<*, *> -> v.filterKeys { it != "\$class" }.mapValues { (_, x) -> open(x as Int, list, depth + 1) }; is List<*> -> v.map { open(it as Int, list, depth + 1) }; else -> v } }
    }
    private fun reader(b: ByteArray): Reader { check(b.size > 40 && String(b, 0, 6, Charsets.ISO_8859_1) == "bplist") { tr("Formato sconosciuto") }; return Reader(b) }

    @Suppress("UNCHECKED_CAST")
    fun plain(b: ByteArray): Map<String, Any?> = if (String(b, 0, 6, Charsets.ISO_8859_1) != "bplist") xml(String(b)) else reader(b).let { it.open(it.top, null) as Map<String, Any?> }
    private fun xml(s: String): Map<String, Any?> { fun t(x: String) = x.replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&")
        return mapOf("name" to Regex("<key>name</key>\\s*<string>([^<]*)").find(s)?.groupValues?.get(1)?.let(::t), "brushes" to Regex("<key>brushes</key>\\s*<array>(.*?)</array>", RegexOption.DOT_MATCHES_ALL).find(s)?.groupValues?.get(1)?.let { a -> Regex("<string>([^<]*)").findAll(a).map { t(it.groupValues[1]) }.toList() }) }

    /** L'oggetto principale di un archivio. */
    @Suppress("UNCHECKED_CAST")
    fun keyed(b: ByteArray): Map<String, Any?> { val r = reader(b); val root = r.obj(r.top) as Map<String, Int>; val list = r.obj(root.getValue("\$objects")) as List<*>
        return r.open((r.obj(root.getValue("\$top")) as Map<String, Int>).getValue("root"), list) as Map<String, Any?> }
}
