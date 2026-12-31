package com.enricomika.prodraw

/** Le novità della versione installata: si vedono una volta dopo l'aggiornamento, e poi dalle informazioni. A ogni versione cambiano insieme al CHANGELOG. */
object WhatsNew {
    const val VERSION = "0.20"
    val news get() = listOf(
        tr("Testo: peso delle lettere, tutto maiuscolo, spazio fra due lettere e altezza sulla riga."),
        tr("Disturbo digitale ha quattro modi nuovi. Mezzetinte può stare sopra i colori del disegno, e Bagliore può bruciare le luci."),
        tr("Nuovo metodo di fusione Ombra: scurisce senza sporcare le tinte."),
        tr("Una tela nuova si può misurare in centimetri, millimetri o pollici, e ogni disegno ha la sua qualità del time-lapse."),
        tr("Modelli 3D: con Dipingi attraverso il pennello raggiunge la parte scelta anche dietro alle altre."),
        tr("Galleria: due dita girano la miniatura di un disegno."),
        tr("GIF: una sola tavolozza per tutti i fotogrammi, e da quale opacità un punto è trasparente."),
    )
    val fixes get() = emptyList<String>()

    enum class Intro { None, Welcome, News }
    /** Cosa mostrare all'avvio. [seen]: il numero dell'ultima versione di cui si sono viste le novità, 0 se non c'è. */
    fun intro(seen: Int, current: Int, fresh: Boolean) = if (fresh) Intro.Welcome else if (seen < current) Intro.News else Intro.None
}
