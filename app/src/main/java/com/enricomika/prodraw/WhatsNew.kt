package com.enricomika.prodraw

/** Le novità della versione installata: si vedono una volta dopo l'aggiornamento, e poi dalle informazioni. A ogni versione cambiano insieme al CHANGELOG. */
object WhatsNew {
    const val VERSION = "0.5"
    val news = listOf(
        "Nel pannello Colore c'è anche un colore secondario, da scambiare con il principale con un tocco.",
        "Il colore del pennello può seguire la pressione e l'inclinazione della penna, o passare al secondario. Prova “Due tinte” e “Matita bicolore”.",
        "Trasforma si allinea alla tela e agli altri livelli, con righe che lo mostrano e una distanza da regolare. Sta sotto la calamita.",
        "Nelle Curve si vede l'istogramma del livello.",
        "Il Rumore può essere a colori, con ottave e turbolenza.",
        "Il velo fuori dalla selezione si regola, fino a toglierlo.",
    )
    val fixes = listOf(
        "Con i pennelli che cambiano colore a ogni tratto, la punta del tratto poteva mostrare per un attimo un altro colore.",
        "Il contorno della selezione mancava su alcuni lati.",
    )

    enum class Intro { None, Welcome, News }
    /** Cosa mostrare all'avvio. [seen]: il numero dell'ultima versione di cui si sono viste le novità, 0 se non c'è. */
    fun intro(seen: Int, current: Int, fresh: Boolean) = if (fresh) Intro.Welcome else if (seen < current) Intro.News else Intro.None
}
