package com.enricomika.prodraw

/** Le novità della versione installata: si vedono una volta dopo l'aggiornamento, e poi dalle informazioni. A ogni versione cambiano insieme al CHANGELOG. */
object WhatsNew {
    const val VERSION = "0.10"
    val news = listOf(
        "Colore bagnato: attacco, grado, sfocatura e bagnato casuale. La sfocatura scioglie il colore già steso, anche con lo sfumino.",
        "Due pennelli nuovi: Olio grezzo e Bagnato su bagnato.",
        "Editor dei pennelli: spaziatura e numero di timbri casuali, spaziatura legata alla velocità, profondità della grana che cambia da sola o premendo.",
        "Pressione e inclinazione regolano anche il flusso: a metà pressione il tratto copre a metà.",
        "Un filtro toglie i tremolii allo stesso modo a ogni velocità.",
        "Con il dito un pennello può avere estremità diverse da quelle della penna.",
        "Una foto diventa una texture che si ripete senza giunte.",
        "Foto dell'autore su pennelli e disegni, e contorno sotto la penna scelto per ogni pennello.",
    )
    val fixes = listOf(
        "La punta del tratto tremolava mentre disegnavi con i pennelli a flusso casuale, specchiati a caso o con la grana che segue la punta.",
    )

    enum class Intro { None, Welcome, News }
    /** Cosa mostrare all'avvio. [seen]: il numero dell'ultima versione di cui si sono viste le novità, 0 se non c'è. */
    fun intro(seen: Int, current: Int, fresh: Boolean) = if (fresh) Intro.Welcome else if (seen < current) Intro.News else Intro.None
}
