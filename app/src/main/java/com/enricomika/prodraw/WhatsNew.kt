package com.enricomika.prodraw

/** Le novità della versione installata: si vedono una volta dopo l'aggiornamento, e poi dalle informazioni. A ogni versione cambiano insieme al CHANGELOG. */
object WhatsNew {
    const val VERSION = "0.9"
    val news = listOf(
        "Pennelli: tieni premuto e trascina per riordinarli o portarli in un'altra raccolta. Si riordinano anche raccolte e librerie.",
        "Scorri un pennello verso destra per sceglierne più d'uno, e spostarli, copiarli, condividerli o eliminarli insieme.",
        "Una libreria si condivide intera, e ogni raccolta può avere la sua icona.",
        "Livelli: tieni premuto l'occhio per vedere solo quel livello, e di nuovo per rivedere gli altri.",
        "Trascina un colore sulla tela e fermati: si riempie subito, e spostandoti di lato regoli la soglia.",
        "Trasforma: un tocco fuori dal riquadro lo sposta di un pixel. Dopo l'uscita i passi restano nella cronologia.",
        "Fluidifica: si annulla e si ripete una spinta alla volta.",
        "Con la puntina una tavolozza si vede in tutte le schede del colore.",
    )
    val fixes = listOf(
        "Un gesto interrotto in Fluidifica lasciava la spinta fatta fino a quel momento.",
        "Sul telefono il pannello dei colori copriva la tela mentre trascinavi un colore, e tagliava il bordo del disco.",
    )

    enum class Intro { None, Welcome, News }
    /** Cosa mostrare all'avvio. [seen]: il numero dell'ultima versione di cui si sono viste le novità, 0 se non c'è. */
    fun intro(seen: Int, current: Int, fresh: Boolean) = if (fresh) Intro.Welcome else if (seen < current) Intro.News else Intro.None
}
