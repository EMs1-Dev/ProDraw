package com.enricomika.prodraw

/** Le novità della versione installata: si vedono una volta dopo l'aggiornamento, e poi dalle informazioni. A ogni versione cambiano insieme al CHANGELOG. */
object WhatsNew {
    const val VERSION = "0.19"
    val news get() = listOf(
        tr("L'app parla anche inglese. Segue la lingua del dispositivo, oppure la scegli tu nelle Preferenze."),
        tr("I disegni si possono copiare sul tuo Nextcloud o su un server WebDAV, anche per ritrovarli uguali su più dispositivi. Si comincia da Impostazioni, Cloud."),
        tr("Trasforma: due dita spostano, ingrandiscono e girano il disegno invece della tela. Si spegne dalla barra o dalle Preferenze."),
        tr("Trasforma: la cornice si può inclinare come il disegno, per tirarne i lati senza deformarlo."),
        tr("Nella galleria, la penna tenuta sospesa su un disegno lo mostra in grande."),
    )
    val fixes get() = listOf(
        tr("Annullare con due dita funziona appena alzi la penna, senza aspettare."),
    )

    enum class Intro { None, Welcome, News }
    /** Cosa mostrare all'avvio. [seen]: il numero dell'ultima versione di cui si sono viste le novità, 0 se non c'è. */
    fun intro(seen: Int, current: Int, fresh: Boolean) = if (fresh) Intro.Welcome else if (seen < current) Intro.News else Intro.None
}
