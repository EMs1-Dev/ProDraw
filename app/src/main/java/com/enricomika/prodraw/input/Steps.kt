package com.enricomika.prodraw.input

/** I passi di una modifica ancora aperta: tornano indietro e avanti senza toccare la cronologia del disegno. */
class Steps<T>(private val limit: Int = 100) {
    private val past = ArrayDeque<T>(); private val next = ArrayDeque<T>(); private var key: String? = null
    val canUndo get() = past.isNotEmpty()
    val canRedo get() = next.isNotEmpty()
    /** Com'era prima dell'ultimo passo, se il passo aperto è [k]: chi riscrive un numero riparte da lì. */
    fun open(k: String?): T? = if (k != null && k == key) past.lastOrNull() else null
    /** Si sta per cambiare [now]. Con la stessa [k] di prima il passo è uno solo. */
    fun mark(now: T, k: String? = null) { next.clear(); if (k != null && k == key && past.isNotEmpty()) return; key = k; past.addLast(now); if (past.size > limit) past.removeFirst() }
    /** Il prossimo cambiamento sarà un passo nuovo, qualunque chiave abbia. */
    fun seal() { key = null }
    /** Tutto ciò per cui si è passati, dal più vecchio. */
    val trail: List<T> get() = past.toList()
    /** Come [undo], ma il passo sparisce: non si può ripetere. */
    fun drop(): T? { key = null; return past.removeLastOrNull() }
    fun undo(now: T): T? { key = null; val p = past.removeLastOrNull() ?: return null; next.addLast(now); return p }
    fun redo(now: T): T? { key = null; val n = next.removeLastOrNull() ?: return null; past.addLast(now); return n }
    fun clear() { past.clear(); next.clear(); key = null }
}
