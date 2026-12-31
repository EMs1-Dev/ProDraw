package com.enricomika.prodraw.io

import com.enricomika.prodraw.tr
import android.content.Context
import android.graphics.Bitmap
import com.enricomika.prodraw.engine.Anim
import com.enricomika.prodraw.engine.Blend
import com.enricomika.prodraw.engine.Doc
import com.enricomika.prodraw.engine.Group
import com.enricomika.prodraw.engine.Guide
import com.enricomika.prodraw.engine.GuideType
import com.enricomika.prodraw.engine.IRect
import com.enricomika.prodraw.engine.Ambient
import com.enricomika.prodraw.engine.Layer
import com.enricomika.prodraw.engine.Light
import com.enricomika.prodraw.engine.Move
import com.enricomika.prodraw.engine.Scene
import com.enricomika.prodraw.engine.Loop
import com.enricomika.prodraw.engine.SavedSel
import com.enricomika.prodraw.engine.Space
import com.enricomika.prodraw.engine.Swap
import com.enricomika.prodraw.engine.SymType
import com.enricomika.prodraw.engine.TextSpec
import com.enricomika.prodraw.engine.Tile
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.IdentityHashMap
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

data class Artwork(val id: String, val name: String, val w: Int, val h: Int, val modified: Long, val thumb: File, val stack: String = "", /** Di quanti quarti di giro è ruotata la miniatura, in senso orario. */ val turn: Int = 0) {
    /** Le misure come si vedono nella galleria. */
    val seenW get() = if (turn % 2 == 0) w else h
    val seenH get() = if (turn % 2 == 0) h else w
    /** La miniatura già girata. Legge dal disco. */
    fun face(): Bitmap? = android.graphics.BitmapFactory.decodeFile(thumb.path)?.let(::turned)
    fun turned(b: Bitmap): Bitmap = if (turn == 0) b else Bitmap.createBitmap(b, 0, 0, b.width, b.height, android.graphics.Matrix().apply { postRotate(turn * 90f) }, true)
}

/** Quanto si è lavorato a un disegno. [created] è 0 per quelli nati prima che si contasse. */
data class Stats(val strokes: Int = 0, val ms: Long = 0, val created: Long = 0, val author: String = "", /** Qualità del time-lapse di questo disegno; vuota se segue le preferenze. */ val lapse: String = "")
data class Opened(val doc: Doc, val guide: Guide, val name: String, val stats: Stats)

/**
 * Un disegno è una cartella: meta.json più un file per livello. Si riscrivono solo i livelli cambiati,
 * con un nome nuovo; meta.json viene sostituito per ultimo in modo atomico. Se l'app viene chiusa a metà
 * di un salvataggio resta valida la versione precedente.
 */
class ArtworkStore(files: File) {
    constructor(ctx: Context) : this(ctx.filesDir)
    private val root = File(files, "artworks").apply { mkdirs(); settle(this) }
    private val names = IdentityHashMap<Array<Tile?>, String>()
    private var namesFor = ""

    private fun dir(id: String) = File(root, id)

    // ---- per il cloud ----
    /** Il disegno aperto nell'editor: finché lo è i suoi file non si sostituiscono da fuori. */
    @Volatile private var open = ""
    /** Senza aspettare: lo chiama l'interfaccia, e un salvataggio può tenere occupato l'archivio per secondi. Basta che [load] aspetti: chi stava sostituendo il disegno a quel punto ha finito. */
    fun hold(id: String?) { open = id ?: "" }
    fun held(id: String) = open == id
    /** Gli identificativi dei disegni che ci sono, dal più recente. */
    fun ids() = list().map { it.id }
    fun meta(id: String) = JSONObject(File(dir(id), "meta.json").readText())
    fun file(id: String, name: String) = File(dir(id), name)
    /** I file che fanno il disegno, senza quelli di passaggio. */
    fun parts(id: String) = dir(id).listFiles().orEmpty().filter { it.isFile && !it.name.endsWith(".tmp") }.sortedBy { it.name }
    /** Cambia se cambia un file del disegno, o il nome della sua pila. Nulla se il disegno non c'è. */
    @Synchronized fun signature(id: String, names: Map<String, String>): String? { val stack = runCatching { meta(id).optString("stack") }.getOrNull() ?: return null
        val s = parts(id).joinToString("|") { "${it.name},${it.length()},${it.lastModified()}" } + "|$stack|" + names[stack].orEmpty(); return java.security.MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(java.util.Locale.ROOT, it) } }
    /** Toglie il disegno, se non è aperto. */
    @Synchronized fun drop(id: String): Boolean { if (held(id)) return false; dir(id).deleteRecursively(); return true }
    /** Mette al posto di [id] ciò che [fill] scrive in una cartella nuova: o tutto o niente. Falso se intanto il disegno è stato aperto. */
    fun adopt(id: String, stack: String, stackName: String, suffix: String, fill: (File) -> Unit): Boolean { val tmp = File(root, ".new-$id"); tmp.deleteRecursively(); tmp.mkdirs()
        try { fill(tmp); val m = File(tmp, "meta.json"); val j = JSONObject(m.readText()); j.getInt("w"); j.getInt("h"); j.getLong("modified"); j.getJSONArray("layers"); if (suffix.isNotEmpty()) m.writeText(j.put("name", j.getString("name") + suffix).toString())
            synchronized(this) { if (held(id)) return false; val d = dir(id); val old = File(root, ".old-$id"); old.deleteRecursively(); if (d.exists()) check(d.renameTo(old)) { tr("Salvataggio non riuscito") }; if (!tmp.renameTo(d)) { old.renameTo(d); error(tr("Salvataggio non riuscito")) }; old.deleteRecursively()
                if (namesFor == id) { names.clear(); namesFor = "" }; if (stack.isNotEmpty() && stackName.isNotEmpty() && stacks()[stack] != stackName) nameStack(stack, stackName) }
            return true } finally { tmp.deleteRecursively() } }

    fun list(): List<Artwork> = root.listFiles().orEmpty().filter { !it.name.startsWith(".") }.mapNotNull { d ->
        runCatching { val j = JSONObject(File(d, "meta.json").readText()); Artwork(d.name, j.getString("name"), j.getInt("w"), j.getInt("h"), j.getLong("modified"), File(d, j.optString("thumb", "thumb.png")), j.optString("stack"), j.optInt("turn") and 3) }.getOrNull()
    }.sortedByDescending { it.modified }

    /** Un disegno nuovo può nascere già dentro una pila. */
    fun newId(stack: String = "") = UUID.randomUUID().toString().also { if (stack.isNotEmpty()) born[it] = stack }
    private val born = java.util.concurrent.ConcurrentHashMap<String, String>()

    // ---- pile: ogni disegno dice in quale sta, qui ci sono solo i nomi ----
    private val stackFile = File(root, "stacks.json")
    @Synchronized fun stacks(): Map<String, String> = runCatching { JSONObject(stackFile.readText()).let { j -> j.keys().asSequence().associateWith { j.getString(it) } } }.getOrDefault(emptyMap())
    @Synchronized fun nameStack(id: String, name: String) { val used = list().map { it.stack }.toSet() + id; val m = stacks().filterKeys { it in used } + (id to name)
        val t = File(root, "stacks.tmp"); t.writeText(JSONObject(m).toString()); t.renameTo(stackFile) }
    @Synchronized fun setStack(ids: Collection<String>, stack: String) { for (id in ids) meta(id) { it.put("stack", stack) } }
    private fun meta(id: String, f: (JSONObject) -> Unit) { val m = File(dir(id), "meta.json"); val j = JSONObject(m.readText()); f(j); val t = File(dir(id), "meta.tmp"); t.writeText(j.toString()); check(t.renameTo(m)) { tr("Salvataggio non riuscito") } }

    @Synchronized
    fun save(id: String, name: String, doc: Doc, guide: Guide, thumb: Bitmap?, stats: Stats = Stats()) {
        val d = dir(id).apply { mkdirs() }
        if (namesFor != id) { names.clear(); namesFor = id }
        val old = runCatching { JSONObject(File(d, "meta.json").readText()) }.getOrNull()
        val stamp = java.lang.Long.toString(System.currentTimeMillis(), 36)
        val used = HashSet<String>(); var k = 0
        fun file(t: Array<Tile?>): String = names.getOrPut(t) { "l$stamp-${k++}.bin".also { write(File(d, it), t) } }.also { used += it }
        /** Ciò che c'è in una tela: per un modello ce n'è una per parte, e quella attiva sta all'esterno come nei disegni normali. */
        fun body(doc: Doc): JSONObject {
            val layers = JSONArray()
            for (l in doc.layers) layers.put(JSONObject().put("id", l.id).put("name", l.name).put("visible", l.visible).put("opacity", l.opacity.toDouble()).put("blend", l.blend.name)
                .put("alphaLock", l.alphaLock).put("clip", l.clip).put("reference", l.reference).put("maskOn", l.maskOn).put("group", l.group).put("locked", l.locked).put("private", l.secret).put("material", l.material).put("assist", l.assist).put("file", file(l.tiles)).apply { l.mask?.let { put("mask", file(it)) }; l.text?.let { put("text", json(it)) } })
            val saved = JSONArray(); for (s in doc.saved) saved.put(JSONObject().put("id", s.id).put("name", s.name).put("file", file(s.tiles)))
            val groups = JSONArray(); for (g in doc.groups) groups.put(JSONObject().put("id", g.id).put("name", g.name).put("parent", g.parent).put("visible", g.visible).put("opacity", g.opacity.toDouble()).put("open", g.open).apply { g.blend?.let { put("blend", it.name) } })
            return JSONObject().put("w", doc.w).put("h", doc.h).put("dpi", doc.dpi).put("bg", doc.background).put("bgVisible", doc.backgroundVisible).put("active", doc.activeId).put("layers", layers).put("groups", groups).put("space", doc.space.code()).put("depth", doc.depth).put("saved", saved)
                .put("metal", doc.metal.toDouble()).put("rough", doc.rough.toDouble()).apply { doc.anim?.let { put("anim", json(it)) }; if (doc.veiled) put("veiled", true); if (doc.scene != Scene()) put("scene", json(doc.scene)); if (doc.rest.isNotEmpty()) { put("part", doc.part); put("parts", JSONArray().also { a -> doc.rest.forEach { a.put(it?.let(::body) ?: JSONObject.NULL) } }) } }
        }
        var th = old?.optString("thumb") ?: ""
        if (thumb != null) { th = "t$stamp.png"; FileOutputStream(File(d, th)).use { thumb.compress(Bitmap.CompressFormat.PNG, 100, it) } }
        val meta = body(doc).put("version", 2).put("name", name).put("modified", System.currentTimeMillis()).put("guide", guide.json()).put("thumb", th)
            .put("strokes", stats.strokes).put("ms", stats.ms).put("created", stats.created).put("author", stats.author).put("lapse", stats.lapse).put("turn", old?.optInt("turn") ?: 0).put("stack", old?.optString("stack") ?: born.remove(id) ?: "")
        val tmp = File(d, "meta.tmp"); FileOutputStream(tmp).use { it.write(meta.toString().toByteArray()); it.fd.sync() }
        check(tmp.renameTo(File(d, "meta.json"))) { tr("Salvataggio non riuscito") }
        // Solo ora si possono togliere i file della versione precedente.
        d.listFiles().orEmpty().forEach { f -> if (f.name != "meta.json" && f.name !in used && f.name != th && f.name != REFERENCE && f.name != LAPSE && f.name != MODEL && f.name != FACE) f.delete() }
        names.entries.removeIf { it.value !in used }
    }

    /** Immagine di riferimento del disegno: può non esserci. */
    fun reference(id: String) = File(dir(id), REFERENCE)
    /** Registrazione del time-lapse e modello 3D, se ci sono. */
    fun lapse(id: String) = File(dir(id), LAPSE)
    fun model(id: String) = File(dir(id), MODEL)
    /** La foto dell'autore. */
    fun face(id: String) = File(dir(id), FACE)
    /** Spazio occupato su disco. */
    fun size(id: String) = dir(id).listFiles().orEmpty().sumOf { it.length() }

    @Synchronized
    fun load(id: String): Opened {
        val d = dir(id); val j = JSONObject(File(d, "meta.json").readText()); names.clear(); namesFor = id
        return Opened(body(d, j), guide(j.optJSONObject("guide")), j.getString("name"), Stats(j.optInt("strokes"), j.optLong("ms"), j.optLong("created"), j.optString("author"), j.optString("lapse")))
    }

    private fun body(d: File, j: JSONObject): Doc {
        val w = j.getInt("w"); val h = j.getInt("h"); val depth = j.optInt("depth", 8); val shell = Doc(w, h, emptyList(), 0, depth = depth)
        fun tiles(f: String, bpp: Int) = read(File(d, f), shell, bpp).also { names[it] = f }
        val a = j.getJSONArray("layers")
        val layers = (0 until a.length()).map { i -> val l = a.getJSONObject(i)
            Layer(l.getInt("id"), l.getString("name"), tiles(l.getString("file"), shell.bpp), l.getBoolean("visible"), l.getDouble("opacity").toFloat(),
                runCatching { Blend.valueOf(l.getString("blend")) }.getOrDefault(Blend.NORMAL), l.getBoolean("alphaLock"), l.getBoolean("clip"), l.getBoolean("reference"),
                if (l.has("mask")) tiles(l.getString("mask"), 1) else null, l.getBoolean("maskOn"), l.optInt("group"), l.optBoolean("locked"), l.optBoolean("private"), l.optJSONObject("text")?.let { t -> runCatching { text(t) }.getOrNull() }, l.optBoolean("material"), l.optBoolean("assist", true)) }
        val sa = j.optJSONArray("saved") ?: JSONArray(); val saved = (0 until sa.length()).map { i -> val s = sa.getJSONObject(i); val f = s.getString("file"); SavedSel(s.getInt("id"), s.getString("name"), read(File(d, f), shell, 1, true).also { names[it] = f }) }
        val ga = j.optJSONArray("groups") ?: JSONArray()
        val groups = (0 until ga.length()).map { i -> val g = ga.getJSONObject(i); Group(g.getInt("id"), g.getString("name"), g.optInt("parent"), g.optBoolean("visible", true), g.optDouble("opacity", 1.0).toFloat(), runCatching { Blend.valueOf(g.getString("blend")) }.getOrNull(), g.optBoolean("open", true)) }
        val active = j.getInt("active")
        val pa = j.optJSONArray("parts"); val rest = if (pa == null) emptyList() else List(pa.length()) { k -> pa.optJSONObject(k)?.let { body(d, it) } }
        return Doc(w, h, layers, if (layers.any { it.id == active }) active else layers.last().id, background = j.getInt("bg"), backgroundVisible = j.getBoolean("bgVisible"), dpi = j.optInt("dpi", 300), groups = groups, space = Space.parse(j.optString("space")), depth = depth, saved = saved, anim = j.optJSONObject("anim")?.let { runCatching { anim(it) }.getOrNull() }, metal = j.optDouble("metal", 0.0).toFloat(), rough = j.optDouble("rough", .6).toFloat(),
            part = j.optInt("part"), rest = rest, veiled = j.optBoolean("veiled"), scene = j.optJSONObject("scene")?.let { runCatching { scene(it) }.getOrNull() } ?: Scene()).normalized()
    }

    @Synchronized
    fun rename(id: String, name: String) = meta(id) { it.put("name", name) }

    /** Gira la miniatura di [by] quarti: il disegno non cambia. */
    @Synchronized
    fun turn(id: String, by: Int) = meta(id) { it.put("turn", (it.optInt("turn") + by) and 3) }

    @Synchronized
    fun duplicate(id: String) {
        val n = newId(); val tmp = File(root, ".$n"); dir(id).copyRecursively(tmp)
        val f = File(tmp, "meta.json"); val j = JSONObject(f.readText()); f.writeText(j.put("name", tr("%1 copia", j.getString("name"))).put("modified", System.currentTimeMillis()).toString()); tmp.renameTo(dir(n))
    }

    @Synchronized
    fun delete(id: String) { dir(id).deleteRecursively() }

    private fun write(f: File, t: Array<Tile?>) = FileOutputStream(f).use { fo ->
        val o = DataOutputStream(BufferedOutputStream(fo, 1 shl 16)); o.writeInt(t.size)
        for (x in t) if (x == null) o.writeInt(0) else { val b = x.packed(); o.writeInt(b.size); o.write(b) }
        o.flush(); fo.fd.sync()
    }

    /** Un livello pesante non si carica: i suoi riquadri restano nel file, che sopravvive finché servono anche se intanto viene sostituito. */
    private fun lazy(f: File, d: Doc, bpp: Int): Array<Tile?> { val r = java.io.RandomAccessFile(f, "r"); val s = Swap.Segment(r); check(r.readInt() == d.tileCount) { tr("Livello danneggiato") }; var at = 4L; val end = r.length()
        return Array(d.tileCount) { k -> r.seek(at); val n = r.readInt(); at += 4; if (n == 0) null else { check(n > 0 && at + n <= end) { tr("Livello danneggiato") }; val q = d.tileRect(k); Tile.ofSegment(s, at, n, q.w * q.h * bpp).also { at += n } } } }

    /** Con [whole] il file contiene un solo riquadro grande come la tela. */
    private fun read(f: File, d: Doc, bpp: Int, whole: Boolean = false): Array<Tile?> = if (!whole && f.length() > 4 shl 20) lazy(f, d, bpp) else DataInputStream(BufferedInputStream(f.inputStream(), 1 shl 16)).use { i ->
        val count = if (whole) 1 else d.tileCount; check(i.readInt() == count) { tr("Livello danneggiato") }
        Array(count) { k -> val n = i.readInt(); if (n == 0) null else { val b = ByteArray(n); i.readFully(b); val r = if (whole) IRect(0, 0, d.w, d.h) else d.tileRect(k); Tile.ofPacked(b, r.w * r.h * bpp) } }
    }

    private fun json(s: Scene) = JSONObject().put("ambient", s.ambient.name).put("strength", s.strength.toDouble()).put("turn", s.turn.toDouble()).put("exposure", s.exposure.toDouble()).put("backdrop", s.backdrop).put("follow", s.follow).put("move", s.move.name).put("seconds", s.seconds.toDouble()).put("amount", s.amount.toDouble()).put("take", s.take).put("speed", s.speed.toDouble())
        .put("lights", JSONArray().also { a -> s.lights.forEach { a.put(JSONObject().put("yaw", it.yaw.toDouble()).put("pitch", it.pitch.toDouble()).put("color", it.color).put("power", it.power.toDouble())) } })
    private fun scene(j: JSONObject): Scene { fun f(k: String) = j.getDouble(k).toFloat()
        val l = j.getJSONArray("lights")
        return Scene(runCatching { Ambient.valueOf(j.getString("ambient")) }.getOrDefault(Ambient.STUDIO), f("strength"), f("turn"), f("exposure"), j.getBoolean("backdrop"), j.getBoolean("follow"), List(l.length()) { i -> l.getJSONObject(i).let { Light(it.getDouble("yaw").toFloat(), it.getDouble("pitch").toFloat(), it.getInt("color"), it.getDouble("power").toFloat()) } }, runCatching { Move.valueOf(j.getString("move")) }.getOrDefault(Move.NONE), f("seconds"), f("amount"), j.getInt("take"), f("speed")) }
    private fun json(a: Anim) = JSONObject().put("on", a.on).put("fps", a.fps).put("loop", a.loop.name).put("onion", a.onion).put("alpha", a.onionAlpha.toDouble()).put("pages", a.pages).put("tint", a.tint).put("back", a.back).put("front", a.front).put("hold", JSONObject(a.hold.mapKeys { "${it.key}" }))
    private fun anim(j: JSONObject) = Anim(j.getBoolean("on"), j.getInt("fps").coerceIn(1, 60), Loop.valueOf(j.getString("loop")), j.getInt("onion"), j.getDouble("alpha").toFloat(), j.getBoolean("tint"), j.getBoolean("back"), j.getBoolean("front"), j.getJSONObject("hold").let { h -> h.keys().asSequence().associate { it.toInt() to h.getInt(it) } }, j.optBoolean("pages"))
    private fun json(t: TextSpec) = JSONObject().put("t", t.text).put("font", t.font).put("size", t.size.toDouble()).put("color", t.color).put("bold", t.bold).put("italic", t.italic).put("align", t.align).put("leading", t.leading.toDouble()).put("tracking", t.tracking.toDouble()).put("m", JSONArray(t.m.map { it.toDouble() })).put("raster", t.raster).put("underline", t.underline).put("outline", t.outline.toDouble()).put("vertical", t.vertical).put("caps", t.caps).put("weight", t.weight).put("kern", marks(t.kern)).put("rise", marks(t.rise)).apply { t.view?.let { v -> put("view", JSONArray(v.map { it.toDouble() })) } }
    private fun text(j: JSONObject) = TextSpec(j.getString("t"), j.getString("font"), j.getDouble("size").toFloat(), j.getInt("color"), j.optBoolean("bold"), j.optBoolean("italic"), j.optInt("align"), j.optDouble("leading", 1.0).toFloat(), j.optDouble("tracking").let { if (it.isNaN()) 0f else it.toFloat() }, j.getJSONArray("m").let { a -> List(6) { a.getDouble(it).toFloat() } }, j.optBoolean("raster"), j.optJSONArray("view")?.let { a -> List(7) { a.getDouble(it).toFloat() } }, j.optBoolean("underline"), j.optDouble("outline", 0.0).toFloat(), j.optBoolean("vertical"), j.optBoolean("caps"), j.optInt("weight"), marks(j.optJSONObject("kern")), marks(j.optJSONObject("rise")))
    private fun marks(m: Map<Int, Float>) = JSONObject().also { o -> m.forEach { (k, v) -> o.put("$k", v.toDouble()) } }
    private fun marks(o: JSONObject?): Map<Int, Float> = o?.keys()?.asSequence()?.mapNotNull { k -> k.toIntOrNull()?.let { it to o.optDouble(k, 0.0).toFloat() } }?.toMap().orEmpty()

    private companion object {
        /** L'app può essere stata chiusa mentre sostituiva un disegno: se manca quello nuovo torna il vecchio. */
        fun settle(root: File) { for (f in root.listFiles().orEmpty()) if (f.name.startsWith(".old-")) { val d = File(root, f.name.removePrefix(".old-")); if (d.exists()) f.deleteRecursively() else f.renameTo(d) } else if (f.name.startsWith(".new-")) f.deleteRecursively() }
        const val REFERENCE = "riferimento.jpg"; const val LAPSE = "timelapse.bin"; const val MODEL = "modello.bin"; const val FACE = "autore.jpg" }

    private fun Guide.json() = JSONObject().put("type", type.name).put("step", step.toDouble()).put("angle", angle.toDouble()).put("cx", cx.toDouble()).put("cy", cy.toDouble()).put("sym", sym.name)
        .put("rot", rotational).put("assist", assist).put("color", color).put("alpha", alpha.toDouble()).put("thick", thickness.toDouble()).put("vps", JSONArray().apply { vps.forEach { put(it.first.toDouble()); put(it.second.toDouble()) } })

    private fun guide(j: JSONObject?): Guide = if (j == null) Guide() else runCatching {
        val v = j.getJSONArray("vps")
        Guide(GuideType.valueOf(j.getString("type")), j.getDouble("step").toFloat(), j.getDouble("angle").toFloat(), j.getDouble("cx").toFloat(), j.getDouble("cy").toFloat(),
            (0 until v.length() / 2).map { v.getDouble(it * 2).toFloat() to v.getDouble(it * 2 + 1).toFloat() }, SymType.valueOf(j.getString("sym")), j.getBoolean("rot"), j.getBoolean("assist"), j.getInt("color"), j.getDouble("alpha").toFloat(), j.getDouble("thick").toFloat())
    }.getOrDefault(Guide())
}
