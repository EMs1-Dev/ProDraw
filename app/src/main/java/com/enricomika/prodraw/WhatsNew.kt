package com.enricomika.prodraw

/** Le novità della versione installata: si vedono una volta dopo l'aggiornamento, e poi dalle informazioni. A ogni versione cambiano insieme al CHANGELOG. */
object WhatsNew {
    const val VERSION = "0.11"
    val news = listOf(
        "Un pennello si prova prima di salvarlo: con l'editor aperto disegni sulla tela con i ritocchi già attivi.",
        "Foglio di prova nell'editor dei pennelli: i tratti cambiano a ogni ritocco, senza toccare il disegno.",
        "Le anteprime mostrano come il colore bagnato e lo sfumino trascinano il colore già steso.",
        "Pressione in punta: alle estremità del tratto è come premere sempre meno.",
        "Tavolozze: si riordinano trascinandole e si duplicano.",
        "Tieni premuto un colore per sostituirlo, rinominarlo, toglierlo o spostarlo, anche in un'altra tavolozza.",
        "Con “Con i nomi” ogni colore della tavolozza ha una scheda e un nome.",
    )
    val fixes = listOf(
        "Aprendo i colori mentre modificavi un pennello, i ritocchi andavano persi.",
    )

    enum class Intro { None, Welcome, News }
    /** Cosa mostrare all'avvio. [seen]: il numero dell'ultima versione di cui si sono viste le novità, 0 se non c'è. */
    fun intro(seen: Int, current: Int, fresh: Boolean) = if (fresh) Intro.Welcome else if (seen < current) Intro.News else Intro.None
}
