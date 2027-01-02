package com.enricomika.prodraw

import org.json.JSONArray
import org.json.JSONObject

/** Dove può stare una pillola: lungo i bordi alti e bassi è in fila, sui lati è in colonna. */
enum class Spot(val raw: String) {
    TOP_START("In alto a sinistra"), TOP("In alto al centro"), TOP_END("In alto a destra"), START("Sul lato sinistro"), END("Sul lato destro"),
    BOTTOM_START("In basso a sinistra"), BOTTOM("In basso al centro"), BOTTOM_END("In basso a destra"),;
    val label get() = tr(raw)
    val top get() = this <= TOP_END; val bottom get() = this >= BOTTOM_START; val side get() = this == START || this == END
    /** Vero a destra, falso a sinistra, nullo al centro. */
    val right get() = when (this) { TOP_START, START, BOTTOM_START -> false; TOP_END, END, BOTTOM_END -> true; else -> null }
}

/** I comandi che hanno un loro modo di stare in una pillola. [OTHER] è una delle azioni di gesti e menu rapido, [OWN] un pennello preferito. */
enum class Part(val raw: String) {
    GALLERY("Galleria"), ACTIONS("Azioni"), ADJUST("Regolazioni"), SELECT("Selezione"), TRANSFORM("Trasforma"), BRUSH("Pennello"), SMUDGE("Sfumino"), ERASER("Gomma"), LAYERS("Livelli"), COLOR("Colore"),
    SIZE("Dimensione"), PICK("Contagocce"), OPACITY("Opacità"), UNDO("Annulla"), REDO("Ripeti"), QUICK("Menu rapido"), OTHER(""), OWN("");
    val label get() = tr(raw)
    val slider get() = this == SIZE || this == OPACITY
}

/** Un comando in una pillola. */
data class Piece(val part: Part, val act: Act = Act.NONE, val brush: String = "") {
    val key get() = when (part) { Part.OTHER -> "act:${act.name}"; Part.OWN -> "brush:$brush"; else -> part.name }

    companion object {
        /** Nullo se non si riconosce, per esempio perché viene da una versione più nuova. */
        fun of(key: String): Piece? = if (key.startsWith("brush:")) own(key.drop(6)) else if (key.startsWith("act:")) Act.entries.firstOrNull { it.name == key.drop(4) && it in acts }?.let(::act) else Part.entries.firstOrNull { it.name == key && it != Part.OTHER && it != Part.OWN }?.let { Piece(it) }
        fun act(a: Act) = Piece(Part.OTHER, a)
        fun own(brush: String) = Piece(Part.OWN, brush = brush)
        /** Le azioni che nelle pillole non hanno già un comando loro. */
        val acts = Act.entries - setOf(Act.NONE, Act.QUICK, Act.UNDO, Act.REDO, Act.PICK, Act.SELECT, Act.TRANSFORM, Act.LAYERS, Act.COLORS)
        /** Tutto ciò che si può mettere in una pillola, pennelli a parte. */
        val all = Part.entries.filter { it != Part.OTHER && it != Part.OWN }.map { Piece(it) } + acts.map(::act)
    }
}

/** I comandi di ogni pillola. I posti vuoti non ci sono. */
typealias Pills = Map<Spot, List<Piece>>

/** Una disposizione con il suo nome. [wide] vale sugli schermi larghi e [slim] su quelli stretti; finché non si toccano sono nulle e seguono quella di partenza. */
data class Deck(val name: String, val wide: Pills? = null, val slim: Pills? = null) {
    fun pills(wide: Boolean, right: Boolean) = (if (wide) this.wide else slim) ?: base(wide, right)
    fun with(wide: Boolean, p: Pills?) = if (wide) copy(wide = p) else copy(slim = p)
    /** La barra laterale è passata dall'altra parte. */
    fun flipped() = copy(wide = wide?.let(::flip), slim = slim?.let(::flip))

    /** Le disposizioni da cui si può partire. */
    enum class Kind(val raw: String) { WHOLE("Completa"), SKETCH("Schizzo"), INK("Inchiostro"), PAINT("Pittura"); val label get() = tr(raw) }

    companion object {
        const val MOST = 8
        private fun p(vararg x: Part) = x.map { Piece(it) }
        private val image = p(Part.GALLERY, Part.ACTIONS, Part.ADJUST, Part.SELECT, Part.TRANSFORM); private val tools = p(Part.BRUSH, Part.SMUDGE, Part.ERASER, Part.LAYERS, Part.COLOR)
        private fun set(wide: Boolean, right: Boolean, a: List<Piece>, b: List<Piece>, side: List<Piece>, other: List<Piece> = emptyList()): Pills =
            listOf((if (wide) Spot.TOP_START else Spot.TOP) to a, (if (wide) Spot.TOP_END else Spot.BOTTOM) to b, (if (right) Spot.END else Spot.START) to side, (if (right) Spot.START else Spot.END) to other).filter { it.second.isNotEmpty() }.toMap()
        fun base(wide: Boolean, right: Boolean, kind: Kind = Kind.WHOLE): Pills = when (kind) {
            Kind.WHOLE -> set(wide, right, image, tools, p(Part.SIZE, Part.PICK, Part.OPACITY, Part.UNDO, Part.REDO, Part.QUICK))
            Kind.SKETCH -> set(wide, right, p(Part.GALLERY, Part.ACTIONS, Part.TRANSFORM), p(Part.BRUSH, Part.ERASER, Part.LAYERS, Part.COLOR), p(Part.SIZE, Part.OPACITY, Part.UNDO, Part.REDO) + Piece.act(Act.MIRROR))
            Kind.INK -> set(wide, right, p(Part.GALLERY, Part.ACTIONS, Part.SELECT, Part.TRANSFORM), p(Part.BRUSH, Part.ERASER, Part.LAYERS, Part.COLOR), p(Part.SIZE, Part.UNDO, Part.REDO) + Piece.act(Act.LAST_BRUSH) + Piece.act(Act.MIRROR))
            Kind.PAINT -> set(wide, right, image, tools, p(Part.SIZE, Part.PICK, Part.OPACITY, Part.UNDO, Part.REDO), listOf(Act.PICK_BRUSH, Act.SWAP_COLOR, Act.LAST_BRUSH, Act.ALPHA_LOCK, Act.RECOLOR).map(Piece::act))
        }
        fun of(name: String, kind: Kind, right: Boolean) = if (kind == Kind.WHOLE) Deck(name) else Deck(name, base(true, right, kind), base(false, right, kind))
        private fun flip(p: Pills): Pills = p.mapKeys { (k, _) -> when (k) { Spot.START -> Spot.END; Spot.END -> Spot.START; else -> k } }

        // ---- operazioni: danno sempre una disposizione nuova e sana ----

        /** Mette [x] nella pillola [to] davanti al comando di posto [at]; se stava già da qualche parte si sposta. */
        fun put(p: Pills, x: Piece, to: Spot, at: Int = Int.MAX_VALUE): Pills { val old = p[to].orEmpty().indexOf(x); val l = p[to].orEmpty().filter { it != x }; val i = (if (old in 0 until at) at - 1 else at).coerceIn(0, l.size)
            return sane(p.mapValues { (_, v) -> v.filter { it != x } } + (to to l.take(i) + x + l.drop(i))) }
        /** Toglie [x]. Le azioni restano: da lì si torna a comporre le pillole. */
        fun take(p: Pills, x: Piece): Pills = if (fixed(x)) p else sane(p.mapValues { (_, v) -> v.filter { it != x } })
        fun fixed(x: Piece) = x.part == Part.ACTIONS
        /** Porta la pillola di [from] in [to]; se lì ce n'è già una si scambiano. */
        fun carry(p: Pills, from: Spot, to: Spot): Pills = sane(p + (from to p[to].orEmpty()) + (to to p[from].orEmpty()))
        /** Niente doppioni né pillole vuote, sempre nello stesso ordine, e il pulsante delle azioni c'è comunque. */
        fun sane(p: Pills): Pills { val seen = HashSet<Piece>(); val o = LinkedHashMap<Spot, List<Piece>>(); for (s in Spot.entries) p[s].orEmpty().filter { seen.add(it) }.takeIf { it.isNotEmpty() }?.let { o[s] = it }
            val a = Piece(Part.ACTIONS); if (a !in seen) { val s = o.keys.firstOrNull { it.top } ?: Spot.TOP_START; o[s] = listOf(a) + o[s].orEmpty(); return sane(o) }; return o }

        // ---- da e verso le preferenze ----
        private fun json(p: Pills) = JSONObject().apply { for ((s, l) in p) put(s.name, JSONArray(l.map { it.key })) }
        private fun pills(j: JSONObject?): Pills? = j?.let { o -> sane(Spot.entries.mapNotNull { s -> o.optJSONArray(s.name)?.let { a -> s to List(a.length()) { a.optString(it) }.mapNotNull(Piece::of) } }.toMap()) }
        fun write(l: List<Deck>): String = JSONArray().apply { for (d in l) put(JSONObject().put("n", d.name).apply { d.wide?.let { put("wide", json(it)) }; d.slim?.let { put("slim", json(it)) } }) }.toString()
        /** Nullo se non c'è niente di leggibile. */
        fun read(s: String?): List<Deck>? = runCatching { JSONArray(s!!).let { a -> List(a.length()) { i -> a.getJSONObject(i).let { Deck(it.getString("n"), pills(it.optJSONObject("wide")), pills(it.optJSONObject("slim"))) } } } }.getOrNull()?.take(MOST)?.ifEmpty { null }
    }
}
