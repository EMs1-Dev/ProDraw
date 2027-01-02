package com.enricomika.prodraw.io

import android.content.Context
import com.enricomika.prodraw.tr
import com.enricomika.prodraw.Act
import com.enricomika.prodraw.Gesture
import com.enricomika.prodraw.Deck
import com.enricomika.prodraw.Quick
import com.enricomika.prodraw.brush.Brush
import com.enricomika.prodraw.brush.Defaults
import com.enricomika.prodraw.brush.P
import com.enricomika.prodraw.engine.Tool
import com.enricomika.prodraw.engine.Curve
import kotlin.math.pow
import org.json.JSONArray
import org.json.JSONObject

enum class FingerMode(val raw: String) { AUTO("Automatico"), ALWAYS("Sempre"), NEVER("Mai");
    val label get() = tr(raw) }

/** Un pennello nel cestino, e quando ci è finito. */
class Binned(val brush: Brush, val at: Long) {
    companion object { const val DAYS = 30 }
    /** Quanti giorni mancano prima che sparisca. */
    fun left(now: Long = System.currentTimeMillis()) = DAYS - ((now - at) / 86_400_000L).toInt()
}

/** Una raccolta di pennelli nell'elenco della sua libreria: il nome e l'icona, vuota per quella di serie. */
data class SetCard(val shelf: String, val name: String, val icon: String = "")

data class Prefs(
    /** AUTO: il dito disegna finché non si usa una penna, poi serve solo per i gesti. */
    val finger: FingerMode = FingerMode.AUTO,
    val penSeen: Boolean = false,
    /** Esponente della risposta alla pressione, scelto con il cursore; non conta se c'è [curve]. */
    val pressure: Float = 1f,
    val smooth: Float = 0f,
    val rotate: Boolean = true,
    val sideRight: Boolean = false,
    val light: Boolean = false,
    /** Contorno sotto la penna sospesa. Spento: molti dispositivi mostrano già la loro punta. */
    val hover: Boolean = false,
    val holdShape: Boolean = true,
    val penButton: Int = 0,
    val fillTolerance: Float = .2f,
    /** Un tocco del dito fuori da un pannello lo chiude, senza disegnare. */
    val tapOutside: Boolean = true,
    /** Nome dell'icona quando la penna ci passa sopra. */
    val hints: Boolean = true,
    /** Registra il time-lapse mentre si disegna. */
    val lapse: Boolean = true,
    val lapseQuality: LapseQuality = LapseQuality.GOOD,
    /** La tela intera su un monitor collegato. */
    val project: Boolean = false,
    /** Video in HEVC invece che in H.264. */
    val hevc: Boolean = false,
    /** La risposta alla pressione disegnata a mano, per punti in 0..1. */
    val curve: List<Pair<Float, Float>>? = null,
    /** Trasforma si aggancia alla tela e agli altri livelli, da quanti pixel dello schermo, e gira a scatti di 15°. */
    val snap: Boolean = false,
    val snapReach: Float = 20f,
    val snapTurn: Boolean = false,
    /** Quanto si vela ciò che sta fuori dalla selezione. */
    val veil: Float = .5f,
    /** Trascinando più in fretta di così, in dp al secondo, l'aggancio non trattiene. Al massimo aggancia sempre. */
    val snapSpeed: Float = SNAP_ALWAYS,
    /** Annulla continuo: quanti passi al secondo, e dopo quanti secondi comincia. */
    val undoRate: Float = 9f,
    val undoWait: Float = .62f,
    val pdf: PdfQuality = PdfQuality.BEST,
    /** Le GIF imitano con puntini i colori che mancano. */
    val dither: Boolean = true,
    /** Una sola tavolozza per tutta la GIF, e sotto quale opacità (0..1) un punto diventa trasparente. */
    val gifShared: Boolean = false,
    val gifAlpha: Float = .5f,
    /** Il pannello dei colori è una finestra che resta aperta mentre si disegna. */
    val colorFree: Boolean = false,
    /** Il pennello resta grande uguale sullo schermo: ingrandendo la vista copre meno tela. */
    val screenSize: Boolean = false,
    /** L'interfaccia sparisce mentre si disegna, dopo tanti secondi di tratto. */
    val tuck: Boolean = false,
    val tuckWait: Float = .5f,
    /** Secondi da stare fermi per il tocco prolungato e, a fine tratto, per le forme automatiche. */
    val holdWait: Float = .52f,
    val shapeWait: Float = .48f,
    /** Il contorno del pennello: anche mentre si disegna, e nel colore scelto invece che bianco. */
    val ringDraw: Boolean = false,
    val ringColor: Boolean = false,
    /** Dentro il contorno sotto la penna sospesa si vede la punta; e il contorno è largo come il tratto a quella pressione. */
    val ringFill: Boolean = false,
    val ringPress: Float = 1f,
    /** Con la penna sospesa, due dita cambiano dimensione e opacità. */
    val hoverTune: Boolean = true,
    /** Il ritaglio si aggancia ai bordi della tela e dei contenuti. */
    val cropSnap: Boolean = true,
    /** Il contagocce guarda solo il livello attivo, non l'immagine intera. */
    val pickLayer: Boolean = false,
    /** Il contagocce prende il pennello con cui si è dipinto lì, non solo il colore. */
    val pickInk: Boolean = false,
    /** Le tavolozze a schede, con il nome di ogni colore. */
    val swatchNames: Boolean = false,
    /** Confermata, una trasformazione è un passo solo della cronologia. */
    val oneStep: Boolean = false,
    // Accessibilità.
    /** Testi e bordi più marcati, anche quando il sistema non lo chiede. */
    val contrast: Boolean = false,
    /** I pulsanti sulla tela che fanno con un dito ciò che di solito ne vuole di più. */
    val oneFinger: Boolean = false,
    /** Il nome del colore appena scelto compare in un avviso. */
    val tellColor: Boolean = false,
    val sounds: Boolean = false,
    /** Nell'interfaccia conta il primo punto toccato: chi trema non fa scattare altro. */
    val calmTouch: Boolean = false,
    /** Filtro del movimento per tutti i pennelli, e quanto ne torna della mano. */
    val motion: Float = 0f,
    val motionBack: Float = 0f,
    /** Il tratto comincia sotto la punta; spento, dalla media dei primi punti. */
    val tipStart: Boolean = true,
    /** In Trasforma due dita muovono, ingrandiscono e girano il disegno; spento, la tela come sempre. */
    val pinchBox: Boolean = true,
    /** Nella galleria, la penna ferma sopra un disegno lo mostra in grande. */
    val peek: Boolean = true,
) {
    companion object { const val SNAP_ALWAYS = 1500f }
    private val table by lazy { curve?.let(Curve::eval) }
    /** Dalla forza sulla punta (0..1) a quella del tratto. */
    fun press(v: Float): Float { val p = v.coerceIn(0f, 1f); val t = table ?: return p.pow(pressure); val x = p * 255; val i = x.toInt().coerceAtMost(254); return t[i] + (t[i + 1] - t[i]) * (x - i) }
    /** I punti da cui si comincia a modellarla. */
    val handles get() = curve ?: (if (pressure in .97f..1.03f) listOf(0f, .5f, 1f) else listOf(0f, .25f, .5f, .75f, 1f)).map { it to it.pow(pressure) }
}


/** Colori (ARGB) e il loro posto fra le ombre, 0, e le luci, 1. */
data class Gradient(val name: String, val stops: List<Pair<Float, Int>>) { companion object { fun even(name: String, vararg c: Long) = Gradient(name, c.mapIndexed { i, x -> i / (c.size - 1f) to x.toInt() }) } }

/** Un formato di tela salvato da chi disegna. */
data class CanvasFormat(val name: String, val w: Int, val h: Int, val dpi: Int, val bg: Int, val space: String, val depth: Int)

class Settings(ctx: Context) {
    private val sp = ctx.getSharedPreferences("prodraw", Context.MODE_PRIVATE)
    /** I pennelli importati possono essere centinaia: a parte, per non riscriverli a ogni ritocco delle preferenze. */
    private val bp = ctx.getSharedPreferences("pennelli", Context.MODE_PRIVATE)

    /** Vero al primo avvio dopo l'installazione. Il segno sta fuori dai backup: chi reinstalla rivede il benvenuto anche se ritrova le sue preferenze. */
    private val seen = java.io.File(ctx.noBackupFilesDir, "benvenuto")
    var fresh: Boolean get() = !seen.exists(); set(v) { if (v) seen.delete() else runCatching { seen.createNewFile() } }

    /** Unità di misura delle tele nuove. */
    var unit: String get() = sp.getString("canvasUnit", "")!!; set(v) = sp.edit().putString("canvasUnit", v).apply()

    /** Numero dell'ultima versione di cui si sono viste le novità; 0 per chi arriva da prima che si contasse. */
    var lastSeen: Int get() = sp.getInt("lastSeenVersion", 0); set(v) = sp.edit().putInt("lastSeenVersion", v).apply()

    var prefs: Prefs
        get() = sp.run { Prefs(runCatching { FingerMode.valueOf(getString("finger", "AUTO")!!) }.getOrDefault(FingerMode.AUTO), getBoolean("penSeen", false), getFloat("pressure", 1f), getFloat("smooth", 0f), getBoolean("rotate", true), getBoolean("sideRight", false),
            getBoolean("light", false), getBoolean("outline", false), getBoolean("holdShape", true), getInt("penButton", 0), getFloat("fillTolerance", .2f), getBoolean("tapOutside", true), getBoolean("hints", true), getBoolean("lapse", true), runCatching { LapseQuality.valueOf(getString("lapseQuality", "GOOD")!!) }.getOrDefault(LapseQuality.GOOD), getBoolean("project", false), getBoolean("hevc", false), points(getString("pressureCurve", null)), getBoolean("snap", false), getFloat("snapReach", 20f), getBoolean("snapTurn", false), getFloat("selectionVeil", .5f),
            getFloat("snapSpeed", Prefs.SNAP_ALWAYS), getFloat("undoRate", 9f), getFloat("undoWait", .62f), runCatching { PdfQuality.valueOf(getString("pdfQuality", "BEST")!!) }.getOrDefault(PdfQuality.BEST), getBoolean("dither", true), colorFree = getBoolean("colorFree", false),
            screenSize = getBoolean("screenSize", false), tuck = getBoolean("tuck", false), tuckWait = getFloat("tuckWait", .5f), holdWait = getFloat("holdWait", .52f), shapeWait = getFloat("shapeWait", .48f), ringDraw = getBoolean("ringDraw", false), ringColor = getBoolean("ringColor", false), hoverTune = getBoolean("hoverTune", true), cropSnap = getBoolean("cropSnap", true), pickLayer = getBoolean("pickLayer", false), pickInk = getBoolean("pickInk", false), swatchNames = getBoolean("swatchNames", false)).copy(gifShared = getBoolean("gifShared", false), gifAlpha = getFloat("gifAlpha", .5f), pinchBox = getBoolean("pinchBox", true), peek = getBoolean("peek", true), oneStep = getBoolean("oneStep", false), contrast = getBoolean("contrast", false), oneFinger = getBoolean("oneFinger", false), tellColor = getBoolean("tellColor", false), sounds = getBoolean("sounds", false), calmTouch = getBoolean("calmTouch", false), motion = getFloat("motion", 0f), motionBack = getFloat("motionBack", 0f), tipStart = getBoolean("tipStart", true), ringFill = getBoolean("ringFill", false), ringPress = getFloat("ringPress", 1f)) }
        set(p) { sp.edit().putString("finger", p.finger.name).putBoolean("penSeen", p.penSeen).putFloat("pressure", p.pressure).putFloat("smooth", p.smooth).putBoolean("rotate", p.rotate).putBoolean("sideRight", p.sideRight)
            .putBoolean("light", p.light).putBoolean("outline", p.hover).putBoolean("holdShape", p.holdShape).putInt("penButton", p.penButton).putFloat("fillTolerance", p.fillTolerance).putBoolean("tapOutside", p.tapOutside).putBoolean("hints", p.hints).putBoolean("lapse", p.lapse).putString("lapseQuality", p.lapseQuality.name).putBoolean("project", p.project).putBoolean("hevc", p.hevc).putString("pressureCurve", p.curve?.joinToString(" ") { "${it.first},${it.second}" }).putBoolean("snap", p.snap).putFloat("snapReach", p.snapReach).putBoolean("snapTurn", p.snapTurn).putBoolean("pinchBox", p.pinchBox).putBoolean("peek", p.peek).putFloat("selectionVeil", p.veil)
            .putFloat("snapSpeed", p.snapSpeed).putFloat("undoRate", p.undoRate).putFloat("undoWait", p.undoWait).putString("pdfQuality", p.pdf.name).putBoolean("dither", p.dither).putBoolean("gifShared", p.gifShared).putFloat("gifAlpha", p.gifAlpha).putBoolean("colorFree", p.colorFree)
            .putBoolean("screenSize", p.screenSize).putBoolean("tuck", p.tuck).putFloat("tuckWait", p.tuckWait).putFloat("holdWait", p.holdWait).putFloat("shapeWait", p.shapeWait).putBoolean("ringDraw", p.ringDraw).putBoolean("ringColor", p.ringColor).putBoolean("hoverTune", p.hoverTune).putBoolean("cropSnap", p.cropSnap).putBoolean("pickLayer", p.pickLayer).putBoolean("pickInk", p.pickInk).putBoolean("swatchNames", p.swatchNames).putBoolean("oneStep", p.oneStep).putBoolean("contrast", p.contrast).putBoolean("oneFinger", p.oneFinger).putBoolean("tellColor", p.tellColor).putBoolean("sounds", p.sounds).putBoolean("calmTouch", p.calmTouch).putFloat("motion", p.motion).putFloat("motionBack", p.motionBack).putBoolean("tipStart", p.tipStart).putBoolean("ringFill", p.ringFill).putFloat("ringPress", p.ringPress).apply() }

    private fun points(s: String?) = runCatching { s!!.split(" ").map { it.split(",").let { (x, y) -> x.toFloat() to y.toFloat() } }.takeIf { it.size > 1 } }.getOrNull()

    var color: Int get() = sp.getInt("color", 0xFF1F2937.toInt()); set(v) = sp.edit().putInt("color", v).apply()
    var second: Int get() = sp.getInt("secondColor", 0xFFE4572E.toInt()); set(v) = sp.edit().putInt("secondColor", v).apply()
    /** Dove sta la finestra dei colori, in dp. */
    var colorSpot: Pair<Float, Float>? get() = if (sp.contains("colorX")) sp.getFloat("colorX", 0f) to sp.getFloat("colorY", 0f) else null; set(v) = sp.edit().run { if (v == null) remove("colorX").remove("colorY") else putFloat("colorX", v.first).putFloat("colorY", v.second) }.apply()
    /** Dove sta la pillola dei comandi a un dito, in dp. */
    var fingerSpot: Pair<Float, Float>? get() = if (sp.contains("fingerX")) sp.getFloat("fingerX", 0f) to sp.getFloat("fingerY", 0f) else null; set(v) = sp.edit().run { if (v == null) remove("fingerX").remove("fingerY") else putFloat("fingerX", v.first).putFloat("fingerY", v.second) }.apply()
    var history: List<Int> get() = ints(sp.getString("history", null)); set(v) = sp.edit().putString("history", JSONArray(v).toString()).apply()
    private fun ints(s: String?) = if (s == null) emptyList() else JSONArray(s).let { a -> List(a.length()) { a.getInt(it) } }

    var palettes: List<Palette>
        get() = sp.getString("palettes", null)?.let { s -> JSONArray(s).let { a -> List(a.length()) { val o = a.getJSONObject(it); Palette(o.getString("n"), ints(o.getString("c")), o.optBoolean("main"), o.optJSONArray("k")?.let { k -> List(k.length()) { i -> k.optString(i) } } ?: emptyList()) } } } ?: defaultPalettes
        set(v) = sp.edit().putString("palettes", JSONArray().apply { v.forEach { put(JSONObject().put("n", it.name).put("c", JSONArray(it.colors).toString()).apply { if (it.main) put("main", true); if (it.names.isNotEmpty()) put("k", JSONArray(it.names)) }) } }.toString()).apply()

    /** Pennelli dell'utente e modifiche a quelli di serie (stesso id). */
    var brushes: List<Brush>
        get() = runCatching { JSONArray(bp.getString("brushes", null) ?: sp.getString("brushes", "[]")).let { a -> List(a.length()) { brush(a.getJSONObject(it)) } } }.getOrDefault(emptyList())
        set(v) { bp.edit().putString("brushes", JSONArray().apply { v.forEach { put(json(it)) } }.toString()).apply(); if (sp.contains("brushes")) sp.edit().remove("brushes").apply() }

    /** I pennelli eliminati, dal più recente, e quando: si recuperano finché non scade il tempo. */
    var bin: List<Binned>
        get() = runCatching { JSONArray(bp.getString("bin", "[]")).let { a -> List(a.length()) { val o = a.getJSONObject(it); Binned(brush(o), o.optLong("gone")) } } }.getOrDefault(emptyList())
        set(v) = bp.edit().putString("bin", JSONArray().apply { v.forEach { put(json(it.brush).put("gone", it.at)) } }.toString()).apply()
    /** Le librerie oltre alla principale. */
    var shelves: List<String>
        get() = runCatching { JSONArray(bp.getString("shelves", "[]")).let { a -> List(a.length()) { a.getString(it) } } }.getOrDefault(emptyList())
        set(v) = bp.edit().putString("shelves", JSONArray(v).toString()).apply()
    /** Raccolte create a mano, come libreria e nome: restano nell'elenco anche vuote. */
    var spareSets: List<Pair<String, String>>
        get() = runCatching { JSONArray(bp.getString("sets", "[]")).let { a -> List(a.length()) { a.getJSONArray(it).let { p -> p.getString(0) to p.getString(1) } } } }.getOrDefault(emptyList())
        set(v) = bp.edit().putString("sets", JSONArray().apply { v.forEach { put(JSONArray(listOf(it.first, it.second))) } }.toString()).apply()
    /** Le raccolte nell'ordine scelto da chi disegna, con le loro icone. Quelle che non ci sono vengono dopo. */
    var cards: List<SetCard>
        get() = runCatching { JSONArray(bp.getString("cards", "[]")).let { a -> List(a.length()) { a.getJSONArray(it).let { p -> SetCard(p.getString(0), p.getString(1), p.getString(2)) } } } }.getOrDefault(emptyList())
        set(v) = bp.edit().putString("cards", JSONArray().apply { v.forEach { put(JSONArray(listOf(it.shelf, it.name, it.icon))) } }.toString()).apply()
    /** L'ordine dei pennelli, se qualcuno li ha spostati. */
    var order: List<String>
        get() = runCatching { JSONArray(bp.getString("order", "[]")).let { a -> List(a.length()) { a.getString(it) } } }.getOrDefault(emptyList())
        set(v) = bp.edit().putString("order", JSONArray(v).toString()).apply()
    /** Pennelli fissati in cima ai recenti. */
    var pinned: List<String>
        get() = sp.getString("pinned", null)?.split("|")?.filter { it.isNotEmpty() } ?: emptyList()
        set(v) = sp.edit().putString("pinned", v.joinToString("|")).apply()

    /** Il nome che va nei disegni nuovi e nei file esportati. */
    var author: String get() = sp.getString("author", "")!!; set(v) = sp.edit().putString("author", v).apply()
    /** La foto di chi disegna, "file:..." come le punte; vuoto se non c'è. */
    var photo: String get() = sp.getString("photo", "")!!; set(v) = sp.edit().putString("photo", v).apply()
    var signature: Signature? get() = Signature.parse(sp.getString("signature", null)); set(v) = sp.edit().putString("signature", v?.json()).apply()

    var formats: List<CanvasFormat>
        get() = runCatching { JSONArray(sp.getString("formats", "[]")).let { a -> List(a.length()) { val o = a.getJSONObject(it); CanvasFormat(o.getString("n"), o.getInt("w"), o.getInt("h"), o.getInt("dpi"), o.getInt("bg"), o.optString("space"), o.optInt("depth", 8)) } } }.getOrDefault(emptyList())
        set(v) = sp.edit().putString("formats", JSONArray().apply { v.forEach { put(JSONObject().put("n", it.name).put("w", it.w).put("h", it.h).put("dpi", it.dpi).put("bg", it.bg).put("space", it.space).put("depth", it.depth)) } }.toString()).apply()

    /** Tacche memorizzate sui cursori laterali: la chiave è il pennello, con "|s" per la dimensione e "|o" per l'opacità. */
    var marks: Map<String, List<Float>>
        get() = runCatching { JSONObject(sp.getString("marks", "{}")!!).let { j -> j.keys().asSequence().associateWith { k -> j.getJSONArray(k).let { a -> List(a.length()) { a.getDouble(it).toFloat() } } } } }.getOrDefault(emptyMap())
        set(v) = sp.edit().putString("marks", JSONObject().apply { v.forEach { (k, l) -> put(k, JSONArray(l.map { it.toDouble() })) } }.toString()).apply()

    /** Carattere scelto l'ultima volta. */
    var font: String get() = sp.getString("font", "sans")!!; set(v) = sp.edit().putString("font", v).apply()

    /** Ultimi pennelli usati, dal più recente. */
    var recent: List<String>
        get() = sp.getString("recent", null)?.split("|")?.filter { it.isNotEmpty() } ?: emptyList()
        set(v) = sp.edit().putString("recent", v.joinToString("|")).apply()

    /** Azione di ogni gesto personalizzabile. */
    var gestures: Map<Gesture, Act>
        get() = Gesture.entries.associateWith { g -> sp.getString("gesture-${g.name}", null)?.let { n -> Act.entries.firstOrNull { it.name == n } } ?: g.def }
        set(v) = sp.edit().apply { v.forEach { (g, a) -> putString("gesture-${g.name}", a.name) } }.apply()

    /** I menu rapidi, sei voci ciascuno. Fino alla 0.3 ce n'era uno solo, sotto "quick". */
    var quicks: List<Quick>
        get() = runCatching { JSONArray(sp.getString("quicks", null)!!).let { a -> List(a.length()) { val o = a.getJSONObject(it); Quick(o.getString("n"), acts(o.getString("a"))!!) } } }.getOrNull()?.ifEmpty { null } ?: listOf(Quick(tr("Menu 1"), acts(sp.getString("quick", null)) ?: Act.quickDefaults))
        set(v) = sp.edit().putString("quicks", JSONArray().apply { v.forEach { q -> put(JSONObject().put("n", q.name).put("a", q.acts.joinToString("|") { it.name })) } }.toString()).apply()
    private fun acts(s: String?) = s?.split("|")?.map { n -> Act.entries.firstOrNull { it.name == n } ?: Act.NONE }?.takeIf { it.size == 6 }
    /** Quello in uso. */
    /** Le disposizioni delle pillole. */
    var decks: List<Deck> get() = Deck.read(sp.getString("decks", null)) ?: listOf(Deck(Deck.Kind.WHOLE.label)); set(v) = sp.edit().putString("decks", Deck.write(v)).apply()
    var deckNow: Int get() = sp.getInt("deckNow", 0); set(v) = sp.edit().putInt("deckNow", v).apply()
    var quickNow: Int get() = sp.getInt("quickNow", 0); set(v) = sp.edit().putInt("quickNow", v).apply()

    /** Sfumature disegnate a mano per la mappa sfumatura. */
    var gradients: List<Gradient>
        get() = runCatching { JSONArray(sp.getString("gradients", "[]")).let { a -> List(a.length()) { val o = a.getJSONObject(it); val s = o.getJSONArray("s"); Gradient(o.getString("n"), List(s.length() / 2) { k -> s.getDouble(k * 2).toFloat() to s.getInt(k * 2 + 1) }) } } }.getOrDefault(emptyList())
        set(v) = sp.edit().putString("gradients", JSONArray().apply { v.forEach { g -> put(JSONObject().put("n", g.name).put("s", JSONArray().apply { g.stops.forEach { put(it.first.toDouble()); put(it.second) } })) } }.toString()).apply()

    /** Pennello, dimensione e opacità di ogni strumento. */
    fun tool(name: String): Triple<String, Float, Float>? = sp.getString("tool-$name", null)?.split("|")?.let { Triple(it[0], it[1].toFloat(), it[2].toFloat()) }
    fun setTool(name: String, brush: String, size: Float, op: Float) = sp.edit().putString("tool-$name", "$brush|$size|$op").apply()

    companion object {
        fun json(b: Brush): JSONObject = JSONObject().put("id", b.id).put("name", b.name).put("set", b.set).put("shape", b.shape).put("grain", b.grain).put("custom", b.custom).put("size", b.size.toDouble()).put("opacity", b.opacity.toDouble())
            .put("values", JSONObject().apply { b.values.forEach { (k, v) -> put(k.name, v.toDouble()) } }).apply { b.dual?.let { put("dual", json(it)) }; if (b.sheen.isNotEmpty()) put("sheen", b.sheen); if (b.burr.isNotEmpty()) put("burr", b.burr); if (b.author.isNotEmpty()) put("author", b.author); if (b.made > 0) put("made", b.made); if (b.sign.isNotEmpty()) put("sign", b.sign); b.back?.let { put("back", json(it)) }; if (b.shelf.isNotEmpty()) put("shelf", b.shelf); if (b.photo.isNotEmpty()) put("photo", b.photo); if (b.curves.isNotEmpty()) put("curves", JSONObject().apply { b.curves.forEach { (k, c) -> put(k.name, JSONArray(c.flatMap { listOf(it.first.toDouble(), it.second.toDouble()) })) } }); if (b.leans.isNotEmpty()) put("leans", JSONObject().apply { b.leans.forEach { (k, v) -> put(k.name, v.toDouble()) } })
                if (b.eases.isNotEmpty()) put("eases", JSONObject().apply { b.eases.forEach { (k, v) -> put(k.name, v.toDouble()) } }); if (b.drives.isNotEmpty()) put("drives", JSONObject().apply { b.drives.forEach { (k, d) -> put(k.name, d.name) } })
                if (b.starts.isNotEmpty()) put("starts", JSONObject().apply { b.starts.forEach { (t, s) -> put(t.name, JSONArray(listOf(s.first.toDouble(), s.second.toDouble()))) } }) }

        fun brush(j: JSONObject): Brush { val v = j.getJSONObject("values")
            return Brush(j.getString("id"), j.getString("name"), j.getString("set"), j.optString("shape"), j.optString("grain"), P.entries.filter { v.has(it.name) }.associateWith { v.getDouble(it.name).toFloat() }, j.optBoolean("custom"), j.optDouble("size", .3).toFloat(), j.optDouble("opacity", 1.0).toFloat(), j.optJSONObject("dual")?.let { brush(it) }, j.optString("sheen"), j.optString("author"), j.optLong("made"), j.optString("sign"), j.optJSONObject("back")?.let { brush(it) }, j.optString("shelf"), j.optString("photo"), bends(j.optJSONObject("curves")), each(j, "leans", com.enricomika.prodraw.brush.leaning + com.enricomika.prodraw.brush.drivable, P.TILT_FROM.min, P.TILT_FROM.max), each(j, "eases", com.enricomika.prodraw.brush.bendable, 0f, 1f),
                j.optJSONObject("drives")?.let { d -> com.enricomika.prodraw.brush.drivable.mapNotNull { p -> com.enricomika.prodraw.brush.Drive.entries.firstOrNull { it.name == d.optString(p.name) && it != com.enricomika.prodraw.brush.Drive.ALWAYS }?.let { p to it } }.toMap() } ?: emptyMap(),
                j.optJSONObject("starts")?.let { d -> listOf(Tool.SMUDGE, Tool.ERASER).mapNotNull { t -> d.optJSONArray(t.name)?.let { a -> val s = a.optDouble(0).toFloat(); val o = a.optDouble(1).toFloat(); if (s.isFinite() && o.isFinite()) t to (s.coerceIn(0f, 1f) to o.coerceIn(.01f, 1f)) else null } }.toMap() } ?: emptyMap(), j.optString("burr")) }
        /** I numeri scritti in [key], effetto per effetto: solo quelli in [known], dentro i limiti. */
        private fun each(b: JSONObject, key: String, known: List<P>, min: Float, max: Float): Map<P, Float> { val j = b.optJSONObject(key) ?: return emptyMap(); return known.mapNotNull { p -> j.optDouble(p.name).toFloat().takeIf { it.isFinite() }?.let { p to it.coerceIn(min, max) } }.toMap() }
        private fun bends(j: JSONObject?) = if (j == null) emptyMap() else com.enricomika.prodraw.brush.bendable.mapNotNull { p -> val a = j.optJSONArray(p.name) ?: return@mapNotNull null
            com.enricomika.prodraw.brush.curveOf(List(a.length() / 2) { a.optDouble(it * 2, -1.0).toFloat() to a.optDouble(it * 2 + 1, -1.0).toFloat() })?.let { p to it } }.toMap()

        private fun h(vararg s: String) = s.map { (0xFF000000 or it.toLong(16)).toInt() }
        val defaultPalettes = listOf(
            Palette("Base", h("000000", "3B3B40", "7A7A82", "BDBDC4", "FFFFFF", "D7263D", "F46036", "F9C80E", "2E933C", "1B6CA8", "5F3DC4", "C2255C", "7B4B2A", "C68B59", "F2CFA8")),
            Palette("Pelle", h("3B2219", "5A3426", "7D4A34", "A0633F", "C08054", "D69C72", "E8B892", "F3D0B1", "FAE3D0", "E59A8C", "C96F63", "8E3F3A")),
            Palette("Bosco", h("14231B", "23402F", "3A5F3F", "5E8250", "8FA76B", "C5CB93", "EDE6C2", "B98A4E", "85582F", "4F3320")),
            Palette("Mare", h("06192E", "0C3254", "13547A", "1D7D9C", "3FA9B8", "86CFCB", "CBEBE0", "F4F1DE", "E8C28A", "D9825B")),
            Palette("Tramonto", h("1E1233", "3D1E58", "6E2A6B", "A8386B", "DB4F5C", "F27B4B", "F9AE57", "FCD98A", "FFF2CF")),
        )
    }
}
