package com.enricomika.prodraw

/** Le novità della versione installata: si vedono una volta dopo l'aggiornamento, e poi dalle informazioni. A ogni versione cambiano insieme al CHANGELOG. */
object WhatsNew {
    const val VERSION = "0.15"
    val news = listOf(
        "Penna inclinata: si sceglie da che angolo comincia a contare, quanto il tratto si sfuma verso il bordo e se la grana cresce con lui.",
        "Cerca tra punte e grane: per nome o per pennello che le usa, comprese quelle dei pennelli importati.",
        "Pennelli doppi: le due punte si combinano anche con le fusioni dei livelli.",
        "Anteprima del pennello: pressione minima e massima, inclinazione e colore bagnato si regolano nelle Proprietà.",
        "Modelli 3D: la grana può restare stesa sulla superficie invece di seguire la vista.",
        "La punta si specchia a caso in orizzontale, in verticale o in entrambi i modi.",
    )
    val fixes = listOf(
        "Importando un pennello si distinguono i due specchi, e restano la gradazione dell'inclinazione e la fusione tra le due punte.",
        "Nell'editor del pennello ogni scheda si apre dall'inizio.",
    )

    enum class Intro { None, Welcome, News }
    /** Cosa mostrare all'avvio. [seen]: il numero dell'ultima versione di cui si sono viste le novità, 0 se non c'è. */
    fun intro(seen: Int, current: Int, fresh: Boolean) = if (fresh) Intro.Welcome else if (seen < current) Intro.News else Intro.None
}
