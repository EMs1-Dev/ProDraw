package com.enricomika.prodraw

/** Le novità della versione installata: si vedono una volta dopo l'aggiornamento, e poi dalle informazioni. A ogni versione cambiano insieme al CHANGELOG. */
object WhatsNew {
    const val VERSION = "0.3"
    val news = listOf(
        "Galleria: tenendo premuto un disegno lo si seleziona, e i tre puntini aprono il menu. C'è l'anteprima a tutto schermo, con zoom.",
        "“Apri con” e “Condividi” dalle altre app, e foto scattate direttamente su un livello.",
        "Le misure del pennello si memorizzano sulla barra laterale, i formati di tela si salvano con un nome.",
        "Testo sottolineato, solo contorno, verticale e giustificato.",
        "Ricolora: un tocco cambia colore a una zona, o a tutte quelle dello stesso colore. In Fluidifica arrivano Cristalli e Bordo.",
        "Esportazione dei livelli come immagini separate, video con sfondo trasparente e qualità di video e time-lapse a scelta.",
        "La tua firma sempre pronta, e il nome dell'autore dentro i file esportati.",
        "La tela intera su un monitor o una TV, e un widget per riaprire l'ultimo disegno.",
    )
    val fixes = listOf(
        "Le impostazioni della schermata iniziale si chiudono anche toccando fuori.",
        "Scrivendo in fretta un testo su una tela grande il disegno restava indietro.",
    )

    enum class Intro { None, Welcome, News }
    /** Cosa mostrare all'avvio. [seen]: il numero dell'ultima versione di cui si sono viste le novità, 0 se non c'è. */
    fun intro(seen: Int, current: Int, fresh: Boolean) = if (fresh) Intro.Welcome else if (seen < current) Intro.News else Intro.None
}
