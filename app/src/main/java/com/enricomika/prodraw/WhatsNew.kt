package com.enricomika.prodraw

/** Le novità della versione installata: si vedono una volta dopo l'aggiornamento, e poi dalle informazioni. A ogni versione cambiano insieme al CHANGELOG. */
object WhatsNew {
    const val VERSION = "0.22"
    val news get() = listOf(
        tr("Pillole componibili: trascina i comandi da una pillola all'altra, aggiungine di nuovi, anche i tuoi pennelli preferiti, e sposta ogni pillola sul bordo che preferisci. Si comincia tenendo premuto Azioni, oppure dalle Preferenze."),
        tr("Più disposizioni, per esempio una per lo schizzo, una per l'inchiostro e una per la pittura. Passi dall'una all'altra con il comando “Disposizione successiva”, da un gesto, dal menu rapido o da una pillola."),
    )
    val fixes get() = emptyList<String>()

    enum class Intro { None, Welcome, News }
    /** Cosa mostrare all'avvio. [seen]: il numero dell'ultima versione di cui si sono viste le novità, 0 se non c'è. */
    fun intro(seen: Int, current: Int, fresh: Boolean) = if (fresh) Intro.Welcome else if (seen < current) Intro.News else Intro.None
}
