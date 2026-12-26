package com.enricomika.prodraw.engine

enum class Loop(val label: String) { LOOP("A ciclo"), PINGPONG("Avanti e indietro"), ONCE("Una volta") }

/**
 * Animazione a fotogrammi: ogni elemento del primo piano dei livelli (livello o gruppo) è un fotogramma, dal basso verso l'alto.
 * [hold]: di quanti fotogrammi in più resta fermo ciascuno, per numero di livello o gruppo.
 */
data class Anim(
    val on: Boolean = true,
    val fps: Int = 12,
    val loop: Loop = Loop.LOOP,
    /** Quanti fotogrammi vicini si intravedono da ogni lato. */
    val onion: Int = 1,
    val onionAlpha: Float = .4f,
    /** Prima in rosso, dopo in verde. */
    val tint: Boolean = true,
    /** Il primo fotogramma fa da sfondo fisso, l'ultimo da primo piano. */
    val back: Boolean = false,
    val front: Boolean = false,
    val hold: Map<Int, Int> = emptyMap(),
)

/** Un fotogramma: un elemento con i livelli ritagliati su di esso. */
class Frame(val nodes: List<Node>) {
    val id get() = nodes[0].id
    val shown get() = nodes[0].shown
    fun leaves() = nodes.flatMap { it.leaves() }
}

internal fun framesOf(tree: List<Node>): List<Frame> { val o = ArrayList<ArrayList<Node>>(); for (n in tree) if (n.clip && o.isNotEmpty()) o.last() += n else o += arrayListOf(n); return o.map { Frame(it) } }

val Doc.animated get() = anim?.on == true
/** Il fotogramma che contiene il livello attivo. */
val Doc.frameIndex: Int get() = frames.indexOfFirst { f -> f.leaves().any { it.id == activeId } }.coerceAtLeast(0)
val Doc.backFrame: Frame? get() = frames.firstOrNull().takeIf { anim?.back == true && frames.size > 1 }
val Doc.frontFrame: Frame? get() = frames.lastOrNull().takeIf { anim?.front == true && frames.size > (if (anim.back) 2 else 1) }

/** Ordine di riproduzione, un numero per ogni scatto dell'orologio. Con [bounce] c'è anche il ritorno. */
fun Doc.sequence(bounce: Boolean = anim?.loop == Loop.PINGPONG): List<Int> {
    val a = anim ?: return emptyList(); val b = backFrame; val f = frontFrame
    val run = frames.withIndex().filter { (_, x) -> x !== b && x !== f && x.shown }.map { it.index }
    val all = if (bounce && run.size > 2) run + run.subList(1, run.size - 1).reversed() else run
    return all.flatMap { i -> List(1 + (a.hold[frames[i].id] ?: 0)) { i } }
}

/** Un fotogramma vuoto subito dopo quello attivo. */
fun Doc.addingFrame(): Doc { val id = nextId(); val at = layers.indexOfFirst { it.id == frames[frameIndex].leaves().last().id } + 1
    return copy(layers = layers.toMutableList().apply { add(at, Layer(id, "Fotogramma ${frames.size + 1}", arrayOfNulls(tileCount))) }, activeId = id, editMask = false) }

/** Copia del fotogramma attivo, subito dopo. */
fun Doc.duplicatingFrame(): Doc { val f = frames[frameIndex]; var d = this; var n = nextId(); val leaves = f.leaves()
    val ids = HashMap<Int, Int>(); for (x in f.nodes.flatMap { it.all() }) ids[x.id] = n++
    val copies = leaves.map { it.copy(id = ids.getValue(it.id), group = ids[it.group] ?: 0, reference = false) }; val at = layers.indexOfFirst { it.id == leaves.last().id } + 1
    d = d.copy(layers = d.layers.toMutableList().apply { addAll(at, copies) }, groups = d.groups + f.nodes.flatMap { it.all() }.filterIsInstance<Node.Branch>().map { it.group.copy(id = ids.getValue(it.id), parent = ids[it.group.parent] ?: 0) },
        activeId = ids[activeId] ?: copies.last().id, editMask = false)
    return d.copy(anim = anim?.let { a -> a.hold[f.id]?.let { h -> a.copy(hold = a.hold + (ids.getValue(f.id) to h)) } ?: a }).normalized() }

/** Sposta il fotogramma attivo di [by] posti. */
fun Doc.movingFrame(by: Int): Doc { val i = frameIndex; val j = (i + by).coerceIn(0, frames.size - 1); if (i == j) return this
    val f = frames.toMutableList(); f.add(j, f.removeAt(i)); return copy(layers = f.flatMap { it.leaves() }).normalized() }
