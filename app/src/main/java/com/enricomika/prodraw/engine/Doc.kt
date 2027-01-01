package com.enricomika.prodraw.engine

import com.enricomika.prodraw.tr
import java.util.concurrent.Executors
import java.util.zip.Deflater
import java.util.zip.Inflater

const val TILE = 256

/** Metodi di fusione. [id] è il numero usato nello shader. */
enum class Blend(val raw: String, val psd: String, val ora: String) {
    NORMAL("Normale", "norm", "svg:src-over"),
    MULTIPLY("Moltiplica", "mul ", "svg:multiply"),
    DARKEN("Scurisci", "dark", "svg:darken"),
    COLOR_BURN("Colore brucia", "idiv", "svg:color-burn"),
    LINEAR_BURN("Brucia lineare", "lbrn", "krita:linear_burn"),
    DARKER("Colore più scuro", "dkCl", "krita:darker color"),
    LIGHTEN("Schiarisci", "lite", "svg:lighten"),
    SCREEN("Scolora", "scrn", "svg:screen"),
    COLOR_DODGE("Colore schiva", "div ", "svg:color-dodge"),
    ADD("Aggiungi", "lddg", "svg:plus"),
    LIGHTER("Colore più chiaro", "lgCl", "krita:lighter color"),
    OVERLAY("Sovrapponi", "over", "svg:overlay"),
    SOFT_LIGHT("Luce soffusa", "sLit", "svg:soft-light"),
    HARD_LIGHT("Luce intensa", "hLit", "svg:hard-light"),
    VIVID_LIGHT("Luce vivida", "vLit", "krita:vivid_light"),
    LINEAR_LIGHT("Luce lineare", "lLit", "krita:linear light"),
    PIN_LIGHT("Luce puntuale", "pLit", "krita:pin_light"),
    HARD_MIX("Miscela dura", "hMix", "krita:hard mix"),
    DIFFERENCE("Differenza", "diff", "svg:difference"),
    EXCLUSION("Esclusione", "smud", "krita:exclusion"),
    SUBTRACT("Sottrai", "fsub", "krita:subtract"),
    DIVIDE("Dividi", "fdiv", "krita:divide"),
    HUE("Tonalità", "hue ", "svg:hue"),
    SATURATION("Saturazione", "sat ", "svg:saturation"),
    COLOR("Colore", "colr", "svg:color"),
    LUMINOSITY("Luminosità", "lum ", "svg:luminosity"),
    /** Abbassa la luce fino a quella del livello, senza cambiare tinta: chi non la conosce legge "Scurisci". */
    SHADE("Ombra", "dark", "svg:darken");
    companion object { /** Nell'ordine in cui si mostrano: il numero di ognuna non può cambiare. */ val menu = entries.filter { it != SHADE }.flatMap { if (it == DARKEN) listOf(it, SHADE) else listOf(it) } }
    val label get() = tr(raw)

    val id get() = ordinal
}

private val packer = Executors.newSingleThreadExecutor { r -> Thread(r, "tile-pack").apply { priority = Thread.MIN_PRIORITY; isDaemon = true } }

fun deflate(b: ByteArray): ByteArray {
    val d = Deflater(Deflater.BEST_SPEED)
    try {
        d.setInput(b); d.finish()
        val out = java.io.ByteArrayOutputStream(b.size / 3 + 64); val buf = ByteArray(32768)
        while (!d.finished()) out.write(buf, 0, d.deflate(buf))
        return out.toByteArray()
    } finally { d.end() }
}

fun inflate(b: ByteArray, size: Int): ByteArray {
    val i = Inflater()
    try {
        i.setInput(b)
        val out = ByteArray(size); var n = 0
        while (n < size) { val k = i.inflate(out, n, size - n); if (k == 0 && (i.finished() || i.needsInput())) break; n += k }
        check(n == size) { tr("Dati danneggiati") }
        return out
    } finally { i.end() }
}

/**
 * Byte immutabili: un riquadro di pixel o una maschera. Nasce non compresso, viene compresso in background e,
 * se serve solo alla cronologia, può finire su disco. Essendo immutabile può stare insieme nel documento,
 * nella cronologia e nel salvataggio.
 */
class Tile private constructor(@Volatile private var data: ByteArray?, private val rawSize: Int, private var packed: Boolean) {
    private var seg: Swap.Segment? = null; private var at = 0L; private var packedSize = 0
    /** Byte occupati in memoria. */
    val size: Int get() = data?.size ?: 0
    val length get() = rawSize

    fun raw(): ByteArray { synchronized(this) { if (!packed) return data!! }; return inflate(packed(), rawSize) }

    fun packed(): ByteArray = synchronized(this) {
        data?.let { d -> if (!packed) { data = deflate(d); packed = true }; return data!! }
        seg!!.read(at, packedSize)
    }

    /** Sposta i byte su disco. Restituisce quanti ne ha scritti. */
    fun spill(s: Swap): Int = synchronized(this) {
        if (data == null) return 0
        val b = packed(); val (g, o) = s.write(b) ?: return 0
        seg = g; at = o; packedSize = b.size; data = null; b.size
    }

    companion object {
        /** Nullo se tutti i byte sono zero (riquadro vuoto). */
        fun of(raw: ByteArray): Tile? {
            if (raw.all0()) return null
            return Tile(raw, raw.size, false).also { t -> packer.execute { t.packed() } }
        }
        fun ofPacked(b: ByteArray, rawSize: Int) = Tile(b, rawSize, true)
        /** Un riquadro che resta nel file da cui viene, invece di occupare memoria. */
        fun ofSegment(s: Swap.Segment, at: Long, size: Int, rawSize: Int) = Tile(null, rawSize, true).also { it.seg = s; it.at = at; it.packedSize = size }
        fun background(f: () -> Unit) = packer.execute(f)
        private fun ByteArray.all0(): Boolean { for (b in this) if (b.toInt() != 0) return false; return true }
    }
}

data class Layer(
    val id: Int,
    val name: String,
    val tiles: Array<Tile?>,
    val visible: Boolean = true,
    val opacity: Float = 1f,
    val blend: Blend = Blend.NORMAL,
    val alphaLock: Boolean = false,
    val clip: Boolean = false,
    val reference: Boolean = false,
    val mask: Array<Tile?>? = null,
    val maskOn: Boolean = true,
    /** Gruppo che contiene il livello, 0 se è fuori da ogni gruppo. */
    val group: Int = 0,
    /** Bloccato: i pixel non si toccano e il livello non si elimina. */
    val locked: Boolean = false,
    /** Privato: si vede solo mentre si disegna, non finisce in anteprime ed esportazioni. */
    val secret: Boolean = false,
    /** Testo ancora modificabile; i riquadri ne sono il disegno. Sparisce appena si toccano i pixel. */
    val text: TextSpec? = null,
    /** Materiale di un modello 3D: il rosso dice quanto è metallo, il verde quanto è ruvido. Non si mescola con i colori. */
    val material: Boolean = false,
    /** I tratti su questo livello seguono le guide, se il tratto assistito è acceso. */
    val assist: Boolean = true,
    /** Con quali pennelli è stato dipinto; nullo se non si sa. */
    val traces: Traces? = null,
) {
    override fun equals(other: Any?) = this === other
    override fun hashCode() = System.identityHashCode(this)
}

/** Selezione messa da parte: un solo riquadro grande come la tela. */
class SavedSel(val id: Int, val name: String, val tiles: Array<Tile?>)

/** Livelli in viaggio verso un altro disegno (o negli appunti), con le misure di quello da cui vengono. */
class Clip(val w: Int, val h: Int, val depth: Int, val p3: Boolean, val layers: List<Layer>, val groups: List<Group> = emptyList())

/** Gruppo di livelli. Condivide la numerazione con i livelli. Senza [blend] è passante: i livelli si fondono con ciò che sta sotto. */
data class Group(val id: Int, val name: String, val parent: Int = 0, val visible: Boolean = true, val opacity: Float = 1f, val blend: Blend? = null, val open: Boolean = true)

/** Un elemento dell'albero dei livelli. */
sealed class Node(val id: Int) {
    class Leaf(val layer: Layer) : Node(layer.id)
    class Branch(val group: Group, val children: List<Node>) : Node(group.id)

    val clip get() = this is Leaf && layer.clip
    val shown get() = when (this) { is Leaf -> layer.visible && layer.opacity > 0f; is Branch -> group.visible && group.opacity > 0f }
    val opacity get() = when (this) { is Leaf -> layer.opacity; is Branch -> group.opacity }
    val blend get() = when (this) { is Leaf -> layer.blend; is Branch -> group.blend ?: Blend.NORMAL }
    val name get() = when (this) { is Leaf -> layer.name; is Branch -> group.name }
    val parent get() = when (this) { is Leaf -> layer.group; is Branch -> group.parent }
    fun leaves(): List<Layer> = when (this) { is Leaf -> listOf(layer); is Branch -> children.flatMap { it.leaves() } }
    fun all(): List<Node> = when (this) { is Leaf -> listOf(this); is Branch -> listOf(this) + children.flatMap { it.all() } }
}

/** Istantanea immutabile dell'intero documento: annulla e ripeti scambiano solo riferimenti. */
data class Doc(
    val w: Int, val h: Int,
    val layers: List<Layer>,
    val activeId: Int,
    val editMask: Boolean = false,
    val background: Int = 0xFFFFFFFF.toInt(),
    val backgroundVisible: Boolean = true,
    val selection: Tile? = null,
    val dpi: Int = 300,
    val groups: List<Group> = emptyList(),
    val space: Space = Space.SRGB,
    /** Bit per canale: 8, oppure 16 (numeri in virgola mobile a mezza precisione). */
    val depth: Int = 8,
    val saved: List<SavedSel> = emptyList(),
    /** Impostazioni dell'animazione; nullo se il disegno non è mai stato animato. */
    val anim: Anim? = null,
    /** Metallo e ruvidità di un modello 3D dove nessun livello di materiale dice altro. */
    val metal: Float = 0f, val rough: Float = .6f,
    /** Di un modello 3D: quale parte si sta dipingendo, i disegni delle altre (nullo al posto di questa) e se questa è nascosta. */
    val part: Int = 0, val rest: List<Doc?> = emptyList(), val veiled: Boolean = false,
    /** Luci e ambiente: valgono per tutto il modello. */
    val scene: Scene = Scene(),
) {
    // ---- parti di un modello ----
    /** Il disegno di ogni parte, compresa questa. */
    val sheets: List<Doc> get() = if (rest.isEmpty()) listOf(this) else rest.map { it ?: this }
    /** Lo stesso modello, ma si dipinge la parte [k]. */
    fun turned(k: Int): Doc { val n = rest.getOrNull(k) ?: return this; return n.copy(part = k, rest = rest.mapIndexed { i, o -> if (i == k) null else if (i == part) alone() else o }, scene = scene) }
    /** Solo questa parte. */
    fun alone() = copy(part = 0, rest = emptyList(), scene = Scene())
    fun updatePart(k: Int, f: (Doc) -> Doc) = if (k == part) f(this) else copy(rest = rest.mapIndexed { i, o -> if (i == k && o != null) f(o) else o })
    /** Le parti che non contano per chi dipinge: con [through] resta solo quella attiva. */
    fun unseen(through: Boolean) = if (through && !veiled) sheets.indices.toSet() - part else veils
    val veils: Set<Int> get() = sheets.withIndex().filter { it.value.veiled }.map { it.index }.toSet()
    /** Vero se le due parti si vedono allo stesso modo. */
    fun looks(o: Doc) = layers === o.layers && groups === o.groups && background == o.background && backgroundVisible == o.backgroundVisible && metal == o.metal && rough == o.rough && w == o.w && h == o.h && depth == o.depth

    /** Byte per pixel dei livelli; le maschere ne usano sempre uno. */
    val bpp get() = if (depth == 16) 8 else 4
    val cols get() = (w + TILE - 1) / TILE
    val rows get() = (h + TILE - 1) / TILE
    val tileCount get() = cols * rows
    val active get() = layers.first { it.id == activeId }
    val activeIndex get() = layers.indexOfFirst { it.id == activeId }
    /** Il rettangolo che contiene tutto ciò che c'è sul livello. */
    fun extent(l: Layer): IRect { val on = l.tiles.indices.filter { l.tiles[it] != null }; var b = IRect.EMPTY; val all = on.fold(IRect.EMPTY) { a, i -> a.union(tileRect(i)) }
        // Prima i riquadri ai margini: quelli interni di solito non serve aprirli.
        for (i in on.sortedBy { i -> tileRect(i).let { minOf(it.l - all.l, it.t - all.t, all.r - it.r, all.b - it.b) } }) { val r = tileRect(i); if (!b.isEmpty && r.l >= b.l && r.t >= b.t && r.r <= b.r && r.b <= b.b) continue
            val px = l.tiles[i]!!.raw(); val n = px.size / (r.w * r.h); val k = Masks.bounds(ByteArray(r.w * r.h) { q -> if (n == 8) (px[q * 8 + 6].toInt() or px[q * 8 + 7].toInt()).toByte() else px[q * n + 3] }, r.w, r.h); if (!k.isEmpty) b = b.union(IRect(r.l + k.l, r.t + k.t, r.l + k.r, r.t + k.b)) }
        return b }

    fun tileRect(i: Int): IRect {
        val x = i % cols * TILE; val y = i / cols * TILE
        return IRect(x, y, minOf(x + TILE, w), minOf(y + TILE, h))
    }
    fun update(id: Int, f: (Layer) -> Layer) = copy(layers = layers.map { if (it.id == id) f(it) else it })

    // ---- livelli privati ----
    val hasSecret get() = layers.any { it.secret && it.visible }
    /** Com'è il disegno per gli altri: i livelli privati sono nascosti. */
    fun hiding() = if (hasSecret) copy(layers = layers.map { if (it.secret) it.copy(visible = false) else it }) else this
    /** Come [hiding], ma i livelli privati (e quelli ritagliati su di essi) spariscono proprio. */
    fun public(): Doc { if (rest.isNotEmpty()) return alone().public()
        if (layers.none { it.secret || it.material }) return this
        val gone = HashSet<Int>()
        fun walk(ns: List<Node>) { var cut = false; for (n in ns) { if (n is Node.Leaf && n.layer.material) { gone += n.id; continue }; val s = n is Node.Leaf && n.layer.secret; if (!n.clip) cut = s; if (cut || s) gone += n.id; if (n is Node.Branch) walk(n.children) } }
        walk(tree); val rest = layers.filter { it.id !in gone }.ifEmpty { listOf(Layer(nextId(), tr("Livello 1"), arrayOfNulls(tileCount))) }
        return copy(layers = rest, activeId = if (rest.any { it.id == activeId }) activeId else rest.last().id, editMask = false).normalized()
    }

    // ---- albero dei livelli ----

    private val byId by lazy { groups.associateBy { it.id } }
    fun groupOf(id: Int) = byId[id]

    /** Gruppi che contengono [parent], dal più esterno. */
    fun chain(parent: Int): List<Int> { val o = ArrayList<Int>(); var g = byId[parent]; while (g != null && g.id !in o) { o.add(0, g.id); g = byId[g.parent] }; return o }

    /** Elementi del primo piano, dal basso verso l'alto. */
    val tree: List<Node> by lazy {
        fun build(ls: List<Pair<Layer, List<Int>>>, depth: Int): List<Node> {
            val m = LinkedHashMap<Int, ArrayList<Pair<Layer, List<Int>>>>(); for (p in ls) m.getOrPut(p.second.getOrNull(depth) ?: p.first.id) { ArrayList() } += p
            return m.map { (id, sub) -> if (sub.size == 1 && sub[0].second.size <= depth) Node.Leaf(sub[0].first) else Node.Branch(byId.getValue(id), build(sub, depth + 1)) }
        }
        build(layers.map { it to chain(it.group) }, 0)
    }
    val hasMaterial get() = layers.any { it.material }
    /** Solo i livelli di colore, o solo quelli di materiale. */
    val paintTree: List<Node> by lazy { if (hasMaterial) pick(tree, false) else tree }
    val matTree: List<Node> by lazy { pick(tree, true) }
    private fun pick(ns: List<Node>, mat: Boolean): List<Node> = ns.mapNotNull { n -> if (n is Node.Branch) pick(n.children, mat).takeIf { it.isNotEmpty() }?.let { Node.Branch(n.group, it) } else n.takeIf { (it as Node.Leaf).layer.material == mat } }
    val frames: List<Frame> by lazy { framesOf(tree) }
    fun node(id: Int): Node? = tree.firstNotNullOfOrNull { n -> n.all().firstOrNull { it.id == id } }
    fun siblings(id: Int): List<Node> { val p = node(id)?.parent ?: 0; return if (p == 0) tree else (node(p) as? Node.Branch)?.children ?: tree }
    /** L'elemento subito sotto nello stesso gruppo. */
    fun below(id: Int): Node? = siblings(id).let { s -> s.getOrNull(s.indexOfFirst { it.id == id } - 1) }
    fun nextId() = maxOf(layers.maxOf { it.id }, groups.maxOfOrNull { it.id } ?: 0) + 1
    /** Visibile davvero, contando i gruppi che lo contengono. */
    fun shown(l: Layer) = l.visible && chain(l.group).all { byId.getValue(it).visible }

    /** Cosa è acceso, livelli e gruppi. */
    val eyes: Map<Int, Boolean> get() = layers.associate { it.id to it.visible } + groups.associate { it.id to it.visible }
    /** Accende e spegne come dice [m]; chi non c'è resta com'è. */
    fun seeing(m: Map<Int, Boolean>) = copy(layers = layers.map { l -> m[l.id]?.takeIf { it != l.visible }?.let { l.copy(visible = it) } ?: l }, groups = groups.map { g -> m[g.id]?.takeIf { it != g.visible }?.let { g.copy(visible = it) } ?: g })
    /** Cosa resta acceso per vedere solo [id]: lui, i gruppi che lo contengono e, se è ritagliato, il livello che lo ritaglia. Dentro un gruppo non cambia niente. */
    fun lone(id: Int): Map<Int, Boolean> { val n = node(id) ?: return emptyMap(); val base = if (n.clip) siblings(id).takeWhile { it.id != id }.lastOrNull { !it.clip } else null
        val on = chain(n.parent) + listOfNotNull(id, base?.id); val free = listOfNotNull(n, base).flatMap { it.all() }.map { it.id } - on.toSet(); return (layers.map { it.id } + groups.map { it.id } - free.toSet()).associateWith { it in on } }

    /** Tiene vicini i livelli dello stesso gruppo e toglie i gruppi rimasti vuoti o orfani. */
    fun normalized(): Doc {
        if (groups.isEmpty() && layers.all { it.group == 0 }) return this
        val order = tree.flatMap { it.leaves() }; val used = tree.flatMap { it.all() }.filterIsInstance<Node.Branch>().map { it.id }.toSet()
        return copy(layers = order.map { if (it.group != 0 && it.group !in used) it.copy(group = 0) else it }, groups = groups.filter { it.id in used }.map { if (it.parent != 0 && it.parent !in used) it.copy(parent = 0) else it })
    }

    private fun reparent(ids: Set<Int>, parent: Int) = copy(layers = layers.map { if (it.id in ids) it.copy(group = parent) else it }, groups = groups.map { if (it.id in ids) it.copy(parent = parent) else it })
    fun updateGroup(id: Int, f: (Group) -> Group) = copy(groups = groups.map { if (it.id == id) f(it) else it })

    /** Toglie dall'elenco ciò che è già compreso in un gruppo scelto e lo ordina dal basso. */
    fun roots(ids: Collection<Int>): List<Node> = tree.flatMap { it.all() }.filter { n -> n.id in ids && chain(n.parent).none { it in ids } }.let { r -> val pos = layers.withIndex().associate { it.value.id to it.index }; r.sortedBy { pos.getValue(it.leaves().first().id) } }

    /** Mette gli elementi dentro [parent] (0 = fuori dai gruppi), subito sopra [below]; senza [below] vanno in fondo. */
    fun place(ids: Collection<Int>, parent: Int, below: Int?): Doc {
        val r = roots(ids); if (r.isEmpty() || chain(parent).any { g -> r.any { it.id == g } } || r.any { it.id == below }) return this
        val moving = r.flatMap { it.leaves() }; val mids = moving.map { it.id }.toSet(); val rest = layers.filter { it.id !in mids }
        val at = if (below != null) { val b = node(below)!!.leaves().map { it.id }.toSet(); rest.indexOfLast { it.id in b } + 1 }
            else if (parent == 0) 0 else { val p = node(parent)!!.leaves().map { it.id }.toSet(); rest.indexOfFirst { it.id in p }.let { if (it < 0) layers.indexOfFirst { l -> l.id in p }.coerceAtMost(rest.size) else it } }
        return copy(layers = rest.toMutableList().apply { addAll(at, moving) }).reparent(r.map { it.id }.toSet(), parent).normalized()
    }

    /** Raccoglie gli elementi in un gruppo nuovo, al posto del più alto. */
    fun grouped(ids: Collection<Int>, name: String): Doc {
        val r = roots(ids); if (r.isEmpty()) return this
        val g = nextId(); val top = r.last(); val moving = r.flatMap { it.leaves() }; val mids = moving.map { it.id }.toSet(); val last = top.leaves().last().id
        val rest = layers.filter { it.id !in mids }; val at = layers.takeWhile { it.id != last }.count { it.id !in mids }
        return copy(layers = rest.toMutableList().apply { addAll(at, moving) }, groups = groups + Group(g, name, top.parent)).reparent(r.map { it.id }.toSet(), g).normalized()
    }

    fun ungrouped(id: Int): Doc { val g = groupOf(id) ?: return this; val kids = (node(id) as Node.Branch).children.map { it.id }.toSet(); return reparent(kids, g.parent).let { d -> d.copy(groups = d.groups.filter { it.id != id }) }.normalized() }

    /** Unisce in un gruppo con l'elemento sotto; se sotto c'è già un gruppo ci entra. */
    fun combinedDown(id: Int, name: String): Doc { val b = below(id) ?: return this; return if (b is Node.Branch) place(listOf(id), b.id, b.children.last().id) else grouped(listOf(id, b.id), name) }

    fun duplicated(id: Int): Doc {
        val n = node(id) ?: return this; var next = nextId(); val map = n.all().associate { it.id to next++ }; fun m(i: Int) = map[i] ?: i
        fun nm(i: Int, s: String) = if (i == id) tr("%1 copia", s) else s
        val copies = n.leaves().map { it.copy(id = m(it.id), name = nm(it.id, it.name), group = m(it.group), reference = false) }
        val at = layers.indexOfFirst { it.id == n.leaves().last().id } + 1
        return copy(layers = layers.toMutableList().apply { addAll(at, copies) }, groups = groups + n.all().filterIsInstance<Node.Branch>().map { it.group.copy(id = m(it.id), name = nm(it.id, it.group.name), parent = m(it.group.parent)) },
            activeId = if (n is Node.Leaf) m(id) else m(activeId), editMask = false).normalized()
    }

    fun without(ids: Collection<Int>): Doc {
        val gone = roots(ids).flatMap { it.leaves() }.map { it.id }.toSet(); val rest = layers.filter { it.id !in gone }
        if (rest.isEmpty()) return copy(layers = listOf(Layer(nextId(), tr("Livello 1"), arrayOfNulls(tileCount))), groups = emptyList(), activeId = nextId(), editMask = false)
        val i = layers.take(activeIndex).lastOrNull { it.id !in gone }
        return copy(layers = rest, activeId = if (activeId in gone) (i ?: rest.first()).id else activeId, editMask = editMask && activeId !in gone).normalized()
    }

    /** Aggiunge livelli e gruppi di [c] sopra quello attivo, con numeri nuovi. */
    fun adding(c: Clip): Doc {
        var next = nextId(); val map = (c.layers.map { it.id } + c.groups.map { it.id }).associateWith { next++ }; val home = active.group
        val ls = c.layers.map { it.copy(id = map.getValue(it.id), group = map[it.group] ?: home, reference = false) }
        return copy(layers = layers.toMutableList().apply { addAll(activeIndex + 1, ls) }, groups = groups + c.groups.map { it.copy(id = map.getValue(it.id), parent = map[it.parent] ?: home) }, activeId = ls.last().id, editMask = false).normalized()
    }

    /** I nodi scelti, pronti per un altro disegno. */
    fun clip(ids: Collection<Int>): Clip? {
        val r = roots(ids); if (r.isEmpty()) return null; val g = r.flatMap { it.all() }.filterIsInstance<Node.Branch>().map { it.group }; val gi = g.map { it.id }.toSet()
        return Clip(w, h, depth, space.p3, r.flatMap { it.leaves() }.map { l -> (if (l.group in gi) l else l.copy(group = 0)).let { x -> x.copy(text = x.text?.loose(w, h)) } }, g.map { if (it.parent in gi) it else it.copy(parent = 0) })
    }

    companion object {
        fun blank(w: Int, h: Int, dpi: Int = 300, bg: Int = 0xFFFFFFFF.toInt(), space: Space = Space.SRGB, depth: Int = 8): Doc {
            val n = ((w + TILE - 1) / TILE) * ((h + TILE - 1) / TILE)
            return Doc(w, h, listOf(Layer(1, tr("Livello 1"), arrayOfNulls(n))), 1, background = bg, dpi = dpi, space = space, depth = depth)
        }
    }
}
