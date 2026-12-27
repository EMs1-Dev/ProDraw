package com.enricomika.prodraw

/** Le novità della versione installata: si vedono una volta dopo l'aggiornamento, e poi dalle informazioni. A ogni versione cambiano insieme al CHANGELOG. */
object WhatsNew {
    const val VERSION = "0.13"
    val news = listOf(
        "Una scheda Accessibilità, in Impostazioni e in Azioni, raccoglie tutto ciò che aiuta a vedere, toccare e sentire.",
        "Comandi a un dito: una pillola da mettere dove vuoi per annullare, ripetere, ingrandire, spostare e adattare la tela.",
        "Con la lettura dello schermo ogni pulsante, cursore, colore e livello dice il suo nome, e ciò che si faceva trascinando ha un'azione.",
        "Contrasto alto, anche quando lo chiede il sistema, e pannelli che crescono con la dimensione dei testi.",
        "Il nome del colore quando lo prendi dalla tela o da una tavolozza, e suoni di conferma.",
        "Per la mano che trema: filtro del movimento per ogni pennello, partenza del tratto più sicura e tocco tollerante nei menu.",
        "Tastiera: con F6 si passa dalla tela ai pulsanti.",
    )
    val fixes = listOf(
        "Il pannello dei colori si apre senza esitazioni: il disco si calcola molto più in fretta.",
    )

    enum class Intro { None, Welcome, News }
    /** Cosa mostrare all'avvio. [seen]: il numero dell'ultima versione di cui si sono viste le novità, 0 se non c'è. */
    fun intro(seen: Int, current: Int, fresh: Boolean) = if (fresh) Intro.Welcome else if (seen < current) Intro.News else Intro.None
}
