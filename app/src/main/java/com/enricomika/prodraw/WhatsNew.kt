package com.enricomika.prodraw

/** Le novità della versione installata: si vedono una volta dopo l'aggiornamento, e poi dalle informazioni. A ogni versione cambiano insieme al CHANGELOG. */
object WhatsNew {
    const val VERSION = "0.17"
    val news = listOf(
        "Dispersione, numero di timbri, grana e colore a caso possono seguire la penna: premendo, a mano leggera o inclinandola.",
        "Ogni effetto della pressione può avere la sua gradualità: per esempio la dimensione che arriva piano e l'opacità subito.",
        "Inizio e fine del tratto si possono legare: muovendo una lunghezza si muove anche l'altra.",
        "Ogni pennello ha le sue misure di partenza, diverse per pennello, sfumino e gomma. Si scelgono nella scheda Proprietà.",
    )
    val fixes = listOf(
        "I pennelli importati somigliano di più agli originali: si leggono anche i valori legati alla penna e le misure per sfumino e gomma. Quelli che hai già vanno importati di nuovo.",
    )

    enum class Intro { None, Welcome, News }
    /** Cosa mostrare all'avvio. [seen]: il numero dell'ultima versione di cui si sono viste le novità, 0 se non c'è. */
    fun intro(seen: Int, current: Int, fresh: Boolean) = if (fresh) Intro.Welcome else if (seen < current) Intro.News else Intro.None
}
