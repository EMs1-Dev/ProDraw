package com.enricomika.prodraw

/** Le novità della versione installata: si vedono una volta dopo l'aggiornamento, e poi dalle informazioni. A ogni versione cambiano insieme al CHANGELOG. */
object WhatsNew {
    const val VERSION = "0.12"
    val news = listOf(
        "La grana può scorrere sotto la punta: scegli quanto il pennello se la trascina dietro, e se cresce con la dimensione.",
        "La fine del tratto si assottiglia già mentre disegni, per i pennelli che lo vogliono.",
        "Pressione graduale: il tratto si ingrossa a poco a poco.",
        "Soglia di trasparenza, per bordi netti da pixel, e colori che si mescolano come luci.",
        "Ogni pennello può avere limiti di opacità e una sua forza come sfumino.",
        "Due pennelli nuovi: Pixel e Carbone strisciato.",
        "Porta pennelli e tavolozze fuori dal pannello per lasciarli in un'altra app.",
        "Trasforma: con l'aggancio acceso Adatta riempie la tela, e dalle impostazioni può diventare un passo solo da annullare.",
    )
    val fixes = listOf(
        "I pennelli importati la cui grana scorre a metà ora la trascinano quanto voluto dall'autore.",
    )

    enum class Intro { None, Welcome, News }
    /** Cosa mostrare all'avvio. [seen]: il numero dell'ultima versione di cui si sono viste le novità, 0 se non c'è. */
    fun intro(seen: Int, current: Int, fresh: Boolean) = if (fresh) Intro.Welcome else if (seen < current) Intro.News else Intro.None
}
