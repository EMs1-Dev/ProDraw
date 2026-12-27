package com.enricomika.prodraw

/** Le novità della versione installata: si vedono una volta dopo l'aggiornamento, e poi dalle informazioni. A ogni versione cambiano insieme al CHANGELOG. */
object WhatsNew {
    const val VERSION = "0.8"
    val news = listOf(
        "Trasforma: scrivi larghezza, altezza e angolo a numeri, e annulla un passo alla volta. In Altera scegli quale parte sta davanti quando ripieghi.",
        "Tocca un punto della tela per scegliere il livello che c'è lì. Il pulsante è nel pannello Livelli.",
        "Il contagocce può leggere solo il livello attivo. Per riprendere l'ultima selezione, tieni premuto Selezione.",
        "Pennelli: più librerie, un cestino da cui recuperarli e i preferiti fissati in cima ai recenti.",
        "Tieni premuto Sfumino o Gomma per usarci il pennello che hai in mano.",
        "Trascina un colore dal pannello alla tela per riempire. La cronologia dei colori si può svuotare.",
        "Fluidifica: alla fine riduci tutto l'effetto con un cursore.",
    )
    val fixes = listOf(
        "In Trasforma, un secondo dito appoggiato mentre trascinavi lasciava il riquadro spostato a metà.",
        "Aprire e chiudere Trasforma senza muovere nulla lasciava un passo vuoto da annullare.",
    )

    enum class Intro { None, Welcome, News }
    /** Cosa mostrare all'avvio. [seen]: il numero dell'ultima versione di cui si sono viste le novità, 0 se non c'è. */
    fun intro(seen: Int, current: Int, fresh: Boolean) = if (fresh) Intro.Welcome else if (seen < current) Intro.News else Intro.None
}
