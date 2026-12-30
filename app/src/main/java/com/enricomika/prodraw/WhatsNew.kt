package com.enricomika.prodraw

/** Le novità della versione installata: si vedono una volta dopo l'aggiornamento, e poi dalle informazioni. A ogni versione cambiano insieme al CHANGELOG. */
object WhatsNew {
    const val VERSION = "0.18"
    val news = listOf(
        "La punta può girarsi a caso a ogni tratto, e seguire la linea solo in parte o al contrario. Si regola nella scheda Forma.",
        "Il colore a caso può andare solo verso il chiaro o solo verso lo scuro.",
        "Colore bagnato: quanto ne resta sulla tela può dipendere dall'inclinazione o dalla pressione della penna.",
        "Modelli 3D: metallo e ruvidità possono avere due grane diverse, ognuna con la sua scala.",
        "I pennelli importati somigliano di più agli originali. Quelli che hai già vanno importati di nuovo.",
    )
    val fixes = listOf(
        "Sui modelli 3D, il primo tratto con una grana nuova del materiale poteva riempire tutto il livello.",
    )

    enum class Intro { None, Welcome, News }
    /** Cosa mostrare all'avvio. [seen]: il numero dell'ultima versione di cui si sono viste le novità, 0 se non c'è. */
    fun intro(seen: Int, current: Int, fresh: Boolean) = if (fresh) Intro.Welcome else if (seen < current) Intro.News else Intro.None
}
