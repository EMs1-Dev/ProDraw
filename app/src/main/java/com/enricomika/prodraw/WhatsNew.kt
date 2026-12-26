package com.enricomika.prodraw

/** Le novità della versione installata: si vedono una volta dopo l'aggiornamento, e poi dalle informazioni. A ogni versione cambiano insieme al CHANGELOG. */
object WhatsNew {
    const val VERSION = "0.4"
    val news = listOf(
        "La risposta della penna si modella con una curva di pressione, con un foglietto per provarla. Sta nelle preferenze.",
        "Dalla galleria si esportano o condividono più disegni insieme, anche in un solo PDF.",
        "Mappa sfumatura con i colori che vuoi tu, da salvare e riusare.",
        "Più menu rapidi, ognuno con il suo nome e le sue voci.",
        "Il tratto assistito si accende livello per livello.",
        "Tavolozza dai colori di uno scatto della fotocamera.",
        "In Fluidifica arrivano Distorsione e Inerzia, in Altera una griglia fino a 7 × 7.",
        "Texture dei modelli 3D esportate una per una, e video e time-lapse in HEVC, più leggeri.",
    )
    val fixes = listOf(
        "Le impostazioni della schermata iniziale si aprono e si chiudono con la stessa animazione dei pannelli.",
        "In Altera i punti della griglia stanno proprio sul disegno, e spostarne uno muove solo le caselle vicine.",
        "Nelle curve le maniglie agli angoli si vedevano a metà.",
    )

    enum class Intro { None, Welcome, News }
    /** Cosa mostrare all'avvio. [seen]: il numero dell'ultima versione di cui si sono viste le novità, 0 se non c'è. */
    fun intro(seen: Int, current: Int, fresh: Boolean) = if (fresh) Intro.Welcome else if (seen < current) Intro.News else Intro.None
}
