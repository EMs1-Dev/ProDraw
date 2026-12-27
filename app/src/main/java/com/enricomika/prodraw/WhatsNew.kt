package com.enricomika.prodraw

/** Le novità della versione installata: si vedono una volta dopo l'aggiornamento, e poi dalle informazioni. A ogni versione cambiano insieme al CHANGELOG. */
object WhatsNew {
    const val VERSION = "0.7"
    val news = listOf(
        "Ritaglio: ruota il disegno, blocca le proporzioni e si aggancia ai bordi della tela e dei contenuti.",
        "Il pennello può restare grande uguale sullo schermo quando ingrandisci la vista. Si sceglie nelle Preferenze.",
        "L'interfaccia può sparire mentre disegni e tornare da sola. Anche questo si accende nelle Preferenze.",
        "Con la penna sospesa, due dita dell'altra mano cambiano il pennello: allargale per la dimensione, scorri per l'opacità.",
        "Si regolano l'attesa del tocco prolungato e quella delle forme automatiche.",
        "Il contorno del pennello può avere il colore scelto e seguire anche il tratto.",
    )
    val fixes = listOf(
        "In Ritaglia, con la tastiera, Invio tagliava anche quando avevi scelto di ridimensionare il disegno.",
        "Una misura non valida chiudeva il ritaglio e faceva perdere il riquadro.",
    )

    enum class Intro { None, Welcome, News }
    /** Cosa mostrare all'avvio. [seen]: il numero dell'ultima versione di cui si sono viste le novità, 0 se non c'è. */
    fun intro(seen: Int, current: Int, fresh: Boolean) = if (fresh) Intro.Welcome else if (seen < current) Intro.News else Intro.None
}
