package com.enricomika.prodraw

/** Le novità della versione installata: si vedono una volta dopo l'aggiornamento, e poi dalle informazioni. A ogni versione cambiano insieme al CHANGELOG. */
object WhatsNew {
    const val VERSION = "0.21"
    val news get() = listOf(
        tr("Contagocce dei pennelli: tieni premuto un tratto e riprendi il pennello, la dimensione, l'opacità e il colore con cui è fatto. Si sceglie con “Pennello” nella barra del contagocce, e vale per i tratti dati da questa versione in poi."),
        tr("Versioni del disegno: metti da parte un momento, per esempio “prima del colore”, e poi confrontalo con adesso spostando un cursore."),
        tr("A una versione puoi tornare, oppure aprirla come disegno a parte. Sono in Azioni, alla scheda Tela."),
    )
    val fixes get() = emptyList<String>()

    enum class Intro { None, Welcome, News }
    /** Cosa mostrare all'avvio. [seen]: il numero dell'ultima versione di cui si sono viste le novità, 0 se non c'è. */
    fun intro(seen: Int, current: Int, fresh: Boolean) = if (fresh) Intro.Welcome else if (seen < current) Intro.News else Intro.None
}
