package com.enricomika.prodraw

import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.LocaleList
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.Locale

/**
 * Le lingue dell'app. I testi nel codice sono in italiano e fanno da chiave: `assets/lang/<codice>.po` dice come si
 * traducono, nel formato di gettext che i programmi per traduttori sanno aprire. Un testo senza traduzione resta in italiano.
 *
 * Per aggiungere una lingua: una copia di `en.po` tradotta, una riga in [all], una cartella `res/values-<codice>` e una riga in `res/xml/locales.xml`.
 */
object Lang {
    /** Le lingue che ci sono, ognuna con il suo nome. */
    val all = linkedMapOf("it" to "Italiano", "en" to "English")
    private class Words(val code: String, val map: Map<String, String>)
    /** È uno stato: quando cambia, ciò che è sullo schermo si riscrive da solo. */
    private var words by mutableStateOf(Words("it", emptyMap()))
    val code get() = words.code
    /** Per numeri e date. */
    val locale: Locale get() = if (code == "it") Locale.ITALY else Locale.US
    /** Una lingua imposta dai test, più forte di ogni scelta. */
    @Volatile var forced: String? = null

    /** La lingua scelta da chi usa l'app, vuota per seguire il dispositivo. */
    fun chosen(c: Context): String = if (Build.VERSION.SDK_INT >= 33) c.getSystemService(LocaleManager::class.java).applicationLocales.let { if (it.isEmpty) "" else it[0].language } else prefs(c).getString("lang", "").orEmpty()
    fun choose(c: Context, code: String) {
        if (Build.VERSION.SDK_INT >= 33) c.getSystemService(LocaleManager::class.java).applicationLocales = if (code.isEmpty()) LocaleList.getEmptyLocaleList() else LocaleList.forLanguageTags(code)
        else prefs(c).edit().putString("lang", code).apply()
        load(c.applicationContext, code); LastWidget.refresh(c) }
    private fun prefs(c: Context) = c.getSharedPreferences("lang", Context.MODE_PRIVATE)

    /** Un contesto che parla la lingua dell'app, per i testi che stanno nelle risorse. Da Android 13 ci pensa il sistema. */
    fun wrap(c: Context, pick: String = if (Build.VERSION.SDK_INT >= 33) "" else chosen(c)): Context { val l = forced ?: pick
        return if (l.isEmpty()) c else c.createConfigurationContext(Configuration(c.resources.configuration).apply { setLocale(Locale.forLanguageTag(l)) }) }

    /** Legge la lingua giusta. Quale sia lo dicono le risorse, così app e sistema scelgono allo stesso modo: l'inglese se non c'è quella del dispositivo. */
    fun load(c: Context, pick: String = chosen(c)) { val l = wrap(c, pick).getString(R.string.lang); if (l == code) return
        use(l, if (l == "it") emptyMap() else c.assets.open("lang/$l.po").bufferedReader().use { parse(it.readText()) }) }
    internal fun use(code: String, map: Map<String, String>) { words = Words(code, map) }

    /** Un file .po in un elenco da testo a traduzione. Il contesto, se c'è, sta davanti al testo. */
    fun parse(po: String): Map<String, String> { val o = HashMap<String, String>(4096); var ctx: String? = null; val id = StringBuilder(); val to = StringBuilder(); val cx = StringBuilder(); var at: StringBuilder? = null
        fun flush() { if (id.isNotEmpty() && to.isNotEmpty()) o[key(ctx, id.toString())] = to.toString(); ctx = null; id.clear(); to.clear(); cx.clear() }
        for (raw in po.lineSequence()) { val l = raw.trim(); if (l.isEmpty() || l[0] == '#') continue
            when { l.startsWith("msgctxt ") -> { flush(); at = cx }
                l.startsWith("msgid ") -> { if (at !== cx) flush(); at = id }
                l.startsWith("msgstr ") -> { if (cx.isNotEmpty()) ctx = cx.toString(); at = to } }
            val a = l.indexOf('"'); val b = l.lastIndexOf('"'); if (a in 0 until b) at?.let { unescape(l, a + 1, b, it) } }
        flush(); return o }
    private fun unescape(s: String, from: Int, to: Int, o: StringBuilder) { var i = from
        while (i < to) { val c = s[i]; if (c == '\\' && i + 1 < to) { i++; o.append(when (s[i]) { 'n' -> '\n'; 't' -> '\t'; else -> s[i] }) } else o.append(c); i++ } }
    private fun key(ctx: String?, s: String) = if (ctx == null) s else "$ctx\u0004$s"

    internal fun find(ctx: String?, s: String): String { val m = words.map; return if (m.isEmpty()) s else m[key(ctx, s)] ?: m[s] ?: s }
    /** Mette [a] al posto di %1, %2 e così via. */
    internal fun fill(s: String, a: Array<out Any?>): String { if (a.isEmpty()) return s; val o = StringBuilder(s.length + 24); var i = 0
        while (i < s.length) { val c = s[i]; val n = if (c == '%' && i + 1 < s.length) s[i + 1] - '1' else -1; if (n in a.indices) { o.append(a[n]); i += 2 } else { o.append(c); i++ } }
        return o.toString() }
}

/** Il testo [s] nella lingua dell'app, con [a] al posto di %1, %2… */
fun tr(s: String, vararg a: Any?) = Lang.fill(Lang.find(null, s), a)
/** Come [tr], per una parola che in italiano ha più significati: [ctx] dice quale. */
fun trc(ctx: String, s: String) = Lang.find(ctx, s)
/** Un numero con i decimali alla maniera della lingua: "%.1f". */
fun num(f: String, vararg a: Any?): String = f.format(Lang.locale, *a)
/** Un numero già scritto con il punto, con la virgola se la lingua la usa. */
fun comma(s: String) = if (Lang.code == "it") s.replace('.', ',') else s
