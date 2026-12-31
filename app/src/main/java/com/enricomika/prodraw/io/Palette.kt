package com.enricomika.prodraw.io

import com.enricomika.prodraw.tr
import kotlin.math.cbrt
import kotlin.math.pow

/**
 * [main]: si vede sotto tutte le schede del colore, non solo nelle tavolozze.
 * [names]: i nomi dati ai colori, vuoti dove vale quello automatico; l'elenco può essere più corto dei colori.
 */
data class Palette(val name: String, val colors: List<Int>, val main: Boolean = false, val names: List<String> = emptyList()) {
    fun given(i: Int) = names.getOrElse(i) { "" }
    fun label(i: Int) = given(i).ifEmpty { Tints.name(colors[i]) }
    private val pairs get() = colors.mapIndexed { i, c -> c to given(i) }
    private fun of(l: List<Pair<Int, String>>) = copy(colors = l.map { it.first }, names = l.map { it.second }.dropLastWhile { it.isEmpty() })

    /** Aggiunge un colore prima del posto [at]. Se c'era già si sposta lì, con il suo nome. */
    fun plus(c: Int, name: String = "", at: Int = colors.size): Palette { val old = colors.indexOf(c); val l = pairs.toMutableList(); if (old >= 0) l.removeAt(old); val n = name.ifEmpty { if (old >= 0) given(old) else "" }
        l.add((if (old in 0 until at) at - 1 else at).coerceIn(0, l.size), c to n); return of(l) }
    fun minus(i: Int) = of(pairs.filterIndexed { k, _ -> k != i })
    /** Cambia il colore al posto [i]; il nome vecchio non lo descrive più. Se [c] c'è già altrove resta solo qui. */
    fun swap(i: Int, c: Int) = if (colors[i] == c) this else of(pairs.mapIndexed { k, p -> if (k == i) c to "" else p }.filterIndexed { k, p -> k == i || p.first != c })
    fun rename(i: Int, n: String) = of(pairs.mapIndexed { k, p -> if (k == i) p.first to n.trim().take(40) else p })
    /** Senza ripetizioni, e non più di [MAX] colori. */
    fun tidy() = of(pairs.distinctBy { it.first }.take(MAX))

    companion object { const val MAX = 512
        /** Porta il colore [i] della tavolozza [from] nella tavolozza [to], prima del posto [at]. */
        fun carry(l: List<Palette>, from: Int, i: Int, to: Int, at: Int): List<Palette> { val a = l[from]; val c = a.colors[i]; val n = a.given(i)
            return l.mapIndexed { k, p -> if (k == to) p.plus(c, n, at) else if (k == from) p.minus(i) else p } }
        /** Porta le tavolozze [from], insieme e nel loro ordine, prima di quella che adesso è al posto [at]. */
        fun shift(l: List<Palette>, from: Set<Int>, at: Int): List<Palette> { val (go, stay) = l.indices.partition { it in from }; val k = stay.count { it < at }; return (stay.take(k) + go + stay.drop(k)).map { l[it] } }
        /** Porta la tavolozza [from] prima di quella che adesso è al posto [at]. */
        fun shift(l: List<Palette>, from: Int, at: Int) = l.toMutableList().apply { val p = removeAt(from); add((if (from < at) at - 1 else at).coerceIn(0, size), p) }.toList() }
}

/** Un nome in italiano per ogni colore: il più vicino, a occhio, tra quelli dell'elenco. */
object Tints {
    private val table = """000000 Nero|1C1C1E Nerofumo|3A3A3C Antracite|5C5C60 Grigio scuro|808080 Grigio|A6A6A8 Grigio medio|C8C8CC Grigio chiaro|E4E4E6 Grigio perla|FFFFFF Bianco|F7F3E8 Bianco panna|EFE6D2 Avorio|E3D5B8 Sabbia chiara
708090 Ardesia|4A5866 Ardesia scura|A9B4C0 Grigio azzurro|8C857B Tortora|B5ADA0 Pietra|5E564E Fango
FF0000 Rosso|DC143C Cremisi|B01030 Carminio|8B0000 Rosso scuro|5A0E16 Bordeaux|7B1E3A Vinaccia|E34234 Vermiglio|FF6F61 Corallo|FA8072 Salmone|C04A3A Terracotta|A33B2A Mattone|C96F63 Terra rosa
FF4F00 Arancio rosso|FF7F00 Arancione|F9A03F Mandarino|CC5500 Arancio bruciato|FFB347 Albicocca|FFCBA4 Pesca|F3D0B1 Pesca chiara|FAE3D0 Cipria
FFBF00 Ambra|FFD700 Oro|FFFF00 Giallo|FFF44F Limone|FFF6A5 Giallo pallido|E1C16E Grano|D4A017 Senape|C9A227 Ocra gialla|CC7722 Ocra|F0E68C Paglia
8B4513 Cuoio|5C3317 Cioccolato|3B2219 Caffè|7B4B2A Castagna|A0633F Terra di Siena|C08054 Rame|C68B59 Caramello|D2B48C Beige|E8B892 Biscotto|6F4E37 Bruno|9A7B4F Bronzo
808000 Oliva|556B2F Oliva scuro|6B8E23 Verde muschio|9ACD32 Verde acido|BFFF00 Lime|C5CB93 Verde lichene|8FA76B Salvia|A8D5A2 Verde menta|D3EBCD Verde pallido|77DD77 Verde pastello
00FF00 Verde fluo|32CD32 Verde prato|2E933C Verde foglia|008000 Verde|006400 Verde scuro|3A5F3F Verde felce|23402F Verde bosco|14231B Verde notte|2E8B57 Verde mare|50C878 Smeraldo|00A86B Giada|98FF98 Menta chiara|40826D Viridiana
008080 Ottanio|13547A Petrolio|00CED1 Turchese|40E0D0 Acquamarina|86CFCB Verde acqua|CBEBE0 Acqua chiara|00FFFF Ciano|007BA7 Ceruleo|E0F7FA Ghiaccio
87CEEB Celeste|ADD8E6 Azzurro chiaro|3FA7D6 Azzurro|007FFF Azzurro intenso|1E90FF Blu cielo|4682B4 Blu acciaio|1B6CA8 Blu mare|0047AB Cobalto|0000FF Blu|1F3A93 Oltremare|00008B Blu scuro|1F2937 Blu notte|06192E Blu abisso|2B3A55 Blu polvere
4B0082 Indaco|3D1E58 Melanzana|1E1233 Viola notte|5F3DC4 Viola blu|8000FF Viola|8A2BE2 Violetto|9966CC Ametista|B57EDC Lavanda|C8A2C8 Lilla|E6E0FA Lavanda chiara|CCCCFF Pervinca|6E2A6B Prugna|7F7FD5 Glicine
FF00FF Magenta|C71585 Porpora|C2255C Lampone|E0115F Rubino|FF1493 Rosa shocking|FF69B4 Rosa acceso|FFC0CB Rosa|FADADD Rosa pallido|DCAE96 Rosa antico|B76E79 Oro rosa|A8386B Ciclamino|DDA0DD Malva"""
        .split('|', '\n').map { it.trim() }.map { (0xFF000000 or it.take(6).toLong(16)).toInt() to it.drop(7) }
    private val spots by lazy { table.map { lab(it.first) } }
    private val known = java.util.concurrent.ConcurrentHashMap<Int, String>()

    /** Oklab: qui le distanze somigliano a quelle che vede l'occhio. */
    private fun lab(c: Int): FloatArray { fun ch(s: Int) = ((c shr s and 255) / 255f).let { if (it <= .04045f) it / 12.92f else ((it + .055f) / 1.055f).pow(2.4f) }
        val r = ch(16); val g = ch(8); val b = ch(0); val l = cbrt(.41222147f * r + .53633254f * g + .05144599f * b); val m = cbrt(.2119035f * r + .6806995f * g + .10739696f * b); val s = cbrt(.08830246f * r + .28171884f * g + .6299787f * b)
        return floatArrayOf(.21045426f * l + .7936178f * m - .004072047f * s, 1.9779985f * l - 2.4285922f * m + .4505937f * s, .025904037f * l + .78277177f * m - .80867577f * s) }

    fun name(c: Int): String = tr(raw(c))
    private fun raw(c: Int): String { if (known.size > 4000) known.clear(); return known.getOrPut(c or (255 shl 24)) { val a = lab(c)
        // La tinta conta più della luce: un verde scuro resta un verde.
        table[spots.indices.minBy { i -> val b = spots[i]; val l = a[0] - b[0]; val u = a[1] - b[1]; val v = a[2] - b[2]; l * l + 2.5f * (u * u + v * v) }].second } }
}
