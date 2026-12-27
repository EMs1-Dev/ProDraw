package com.enricomika.prodraw

/** Le novità della versione installata: si vedono una volta dopo l'aggiornamento, e poi dalle informazioni. A ogni versione cambiano insieme al CHANGELOG. */
object WhatsNew {
    const val VERSION = "0.14"
    val news = listOf(
        "Pressione: dimensione, opacità, flusso, grana, schiacciamento e colore possono avere ognuno la propria curva, da modellare nell'editor del pennello.",
        "Filtro della punta e della grana: morbido, nitido o netto, per decidere quanto dettaglio resta.",
        "Foglio di prova a colori: scegli il colore di ogni tratto, quello attuale, il secondario o uno della tavolozza.",
        "Più tavolozze insieme: si scelgono, si riordinano, si condividono e si trascinano in un'altra app in un file solo.",
    )
    val fixes = listOf(
        "Importando un pennello, le sue curve di pressione restano com'erano disegnate, invece di diventare una sola.",
    )

    enum class Intro { None, Welcome, News }
    /** Cosa mostrare all'avvio. [seen]: il numero dell'ultima versione di cui si sono viste le novità, 0 se non c'è. */
    fun intro(seen: Int, current: Int, fresh: Boolean) = if (fresh) Intro.Welcome else if (seen < current) Intro.News else Intro.None
}
