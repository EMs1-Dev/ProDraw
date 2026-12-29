package com.enricomika.prodraw

/** Le novità della versione installata: si vedono una volta dopo l'aggiornamento, e poi dalle informazioni. A ogni versione cambiano insieme al CHANGELOG. */
object WhatsNew {
    const val VERSION = "0.16"
    val news = listOf(
        "La penna sospesa mostra già il segno: dentro il contorno si vede la punta, con forma, colore e opacità. Si accende dalle Preferenze.",
        "Il contorno segue la sagoma del pennello e, se vuoi, è largo come il tratto a una pressione scelta da te.",
        "Rotondità e angolo della punta si regolano trascinando la sua figura, nella scheda Forma.",
        "Rese pronte: velo, strati, coprente o impasto, con un tocco.",
        "Penna inclinata: ogni effetto può cominciare da un angolo suo.",
        "Pennelli doppi: la seconda punta può avere una dimensione sua, che non segue la prima.",
    )
    val fixes = listOf(
        "Con le punte piatte il contorno del pennello non è più un cerchio.",
    )

    enum class Intro { None, Welcome, News }
    /** Cosa mostrare all'avvio. [seen]: il numero dell'ultima versione di cui si sono viste le novità, 0 se non c'è. */
    fun intro(seen: Int, current: Int, fresh: Boolean) = if (fresh) Intro.Welcome else if (seen < current) Intro.News else Intro.None
}
