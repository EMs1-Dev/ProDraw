package com.enricomika.prodraw

/** Le novità della versione installata: si vedono una volta dopo l'aggiornamento, e poi dalle informazioni. A ogni versione cambiano insieme al CHANGELOG. */
object WhatsNew {
    const val VERSION = "0.2"
    val news = listOf(
        "Assistente pagine per fumetti e quaderni: una pagina alla volta, esportazione in un PDF di più pagine e importazione dei PDF.",
        "I video si importano nell'animazione: scegli il pezzo e quanti fotogrammi al secondo.",
        "I modelli 3D si muovono: le animazioni di GLB e USDZ si riproducono, si dipingono in posa e si esportano come video, GIF o PNG animato.",
        "Luci 3D regolabili una per una, fino a sei, e otto ambienti diversi.",
        "Ogni parte di un modello ha la sua texture e i suoi livelli, e si può nascondere.",
        "I file si trascinano da e verso le altre app, anche a schermo diviso.",
        "I modelli USDZ con più versioni chiedono quale aprire, e mostrano rilievo e ombre dei materiali.",
    )
    val fixes = listOf(
        "I modelli USDZ più recenti si aprivano senza colori.",
        "L'icona delle impostazioni sembrava un sole: ora è un ingranaggio.",
    )

    enum class Intro { None, Welcome, News }
    /** Cosa mostrare all'avvio. [seen]: il numero dell'ultima versione di cui si sono viste le novità, 0 se non c'è. */
    fun intro(seen: Int, current: Int, fresh: Boolean) = if (fresh) Intro.Welcome else if (seen < current) Intro.News else Intro.None
}
