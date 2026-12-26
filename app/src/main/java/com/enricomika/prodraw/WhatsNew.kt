package com.enricomika.prodraw

/** Le novità della versione installata: si vedono una volta dopo l'aggiornamento, e poi dalle informazioni. A ogni versione cambiano insieme al CHANGELOG. */
object WhatsNew {
    const val VERSION = "0.6"
    val news = listOf(
        "Pennelli: bordi bruciati, fusione e rotazione della grana, e una punta che si schiaccia con la pressione o l'inclinazione. Prova “Lavis bruciato”.",
        "Sui modelli 3D un pennello può avere metallo e ruvidità suoi, anche con una grana. Prova “Foglia d'oro” con le luci accese.",
        "Ogni pennello ha autore, data, firma e un punto di ripristino a cui tornare.",
        "Il pannello Colore si stacca: trascinalo per il titolo e resta aperto mentre disegni.",
        "Si scelgono la qualità dei PDF e, nelle GIF, se imitare con puntini i colori che mancano.",
        "Annulla continuo con attesa e velocità a piacere, nelle Preferenze.",
        "L'aggancio può lavorare solo quando trascini piano, e il Rumore può aggiungere solo luce.",
    )
    val fixes = listOf(
        "Annullando il primo tratto con un materiale restava un livello “Materiale” vuoto.",
        "Nel Rumore, “Creste” disegnava solchi: ora fa creste, e i solchi si chiamano “Cumuli”.",
    )

    enum class Intro { None, Welcome, News }
    /** Cosa mostrare all'avvio. [seen]: il numero dell'ultima versione di cui si sono viste le novità, 0 se non c'è. */
    fun intro(seen: Int, current: Int, fresh: Boolean) = if (fresh) Intro.Welcome else if (seen < current) Intro.News else Intro.None
}
