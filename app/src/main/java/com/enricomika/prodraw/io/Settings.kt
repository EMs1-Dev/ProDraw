package com.enricomika.prodraw.io

import android.content.Context
import com.enricomika.prodraw.Act
import com.enricomika.prodraw.Gesture
import com.enricomika.prodraw.brush.Brush
import com.enricomika.prodraw.brush.Defaults
import com.enricomika.prodraw.brush.P
import org.json.JSONArray
import org.json.JSONObject

enum class FingerMode(val label: String) { AUTO("Automatico"), ALWAYS("Sempre"), NEVER("Mai") }

data class Prefs(
    /** AUTO: il dito disegna finché non si usa una penna, poi serve solo per i gesti. */
    val finger: FingerMode = FingerMode.AUTO,
    val penSeen: Boolean = false,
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
)

data class Palette(val name: String, val colors: List<Int>)

/** Un formato di tela salvato da chi disegna. */
data class CanvasFormat(val name: String, val w: Int, val h: Int, val dpi: Int, val bg: Int, val space: String, val depth: Int)

class Settings(ctx: Context) {
    private val sp = ctx.getSharedPreferences("prodraw", Context.MODE_PRIVATE)
    /** I pennelli importati possono essere centinaia: a parte, per non riscriverli a ogni ritocco delle preferenze. */
    private val bp = ctx.getSharedPreferences("pennelli", Context.MODE_PRIVATE)

    /** Vero al primo avvio dopo l'installazione. Il segno sta fuori dai backup: chi reinstalla rivede il benvenuto anche se ritrova le sue preferenze. */
    private val seen = java.io.File(ctx.noBackupFilesDir, "benvenuto")
    var fresh: Boolean get() = !seen.exists(); set(v) { if (v) seen.delete() else runCatching { seen.createNewFile() } }

    /** Numero dell'ultima versione di cui si sono viste le novità; 0 per chi arriva da prima che si contasse. */
    var lastSeen: Int get() = sp.getInt("lastSeenVersion", 0); set(v) = sp.edit().putInt("lastSeenVersion", v).apply()

    var prefs: Prefs
        get() = sp.run { Prefs(runCatching { FingerMode.valueOf(getString("finger", "AUTO")!!) }.getOrDefault(FingerMode.AUTO), getBoolean("penSeen", false), getFloat("pressure", 1f), getFloat("smooth", 0f), getBoolean("rotate", true), getBoolean("sideRight", false),
            getBoolean("light", false), getBoolean("outline", false), getBoolean("holdShape", true), getInt("penButton", 0), getFloat("fillTolerance", .2f), getBoolean("tapOutside", true), getBoolean("hints", true), getBoolean("lapse", true), runCatching { LapseQuality.valueOf(getString("lapseQuality", "GOOD")!!) }.getOrDefault(LapseQuality.GOOD), getBoolean("project", false)) }
        set(p) { sp.edit().putString("finger", p.finger.name).putBoolean("penSeen", p.penSeen).putFloat("pressure", p.pressure).putFloat("smooth", p.smooth).putBoolean("rotate", p.rotate).putBoolean("sideRight", p.sideRight)
            .putBoolean("light", p.light).putBoolean("outline", p.hover).putBoolean("holdShape", p.holdShape).putInt("penButton", p.penButton).putFloat("fillTolerance", p.fillTolerance).putBoolean("tapOutside", p.tapOutside).putBoolean("hints", p.hints).putBoolean("lapse", p.lapse).putString("lapseQuality", p.lapseQuality.name).putBoolean("project", p.project).apply() }

    var color: Int get() = sp.getInt("color", 0xFF1F2937.toInt()); set(v) = sp.edit().putInt("color", v).apply()
    var history: List<Int> get() = ints(sp.getString("history", null)); set(v) = sp.edit().putString("history", JSONArray(v).toString()).apply()
    private fun ints(s: String?) = if (s == null) emptyList() else JSONArray(s).let { a -> List(a.length()) { a.getInt(it) } }

    var palettes: List<Palette>
        get() = sp.getString("palettes", null)?.let { s -> JSONArray(s).let { a -> List(a.length()) { val o = a.getJSONObject(it); Palette(o.getString("n"), ints(o.getString("c"))) } } } ?: defaultPalettes
        set(v) = sp.edit().putString("palettes", JSONArray().apply { v.forEach { put(JSONObject().put("n", it.name).put("c", JSONArray(it.colors).toString())) } }.toString()).apply()

    /** Pennelli dell'utente e modifiche a quelli di serie (stesso id). */
    var brushes: List<Brush>
        get() = runCatching { JSONArray(bp.getString("brushes", null) ?: sp.getString("brushes", "[]")).let { a -> List(a.length()) { brush(a.getJSONObject(it)) } } }.getOrDefault(emptyList())
        set(v) { bp.edit().putString("brushes", JSONArray().apply { v.forEach { put(json(it)) } }.toString()).apply(); if (sp.contains("brushes")) sp.edit().remove("brushes").apply() }

    /** Il nome che va nei disegni nuovi e nei file esportati. */
    var author: String get() = sp.getString("author", "")!!; set(v) = sp.edit().putString("author", v).apply()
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

    /** Le sei voci del menu rapido. */
    var quick: List<Act>
        get() = sp.getString("quick", null)?.split("|")?.mapNotNull { n -> Act.entries.firstOrNull { it.name == n } }?.takeIf { it.size == 6 } ?: Act.quickDefaults
        set(v) = sp.edit().putString("quick", v.joinToString("|") { it.name }).apply()

    /** Pennello, dimensione e opacità di ogni strumento. */
    fun tool(name: String): Triple<String, Float, Float>? = sp.getString("tool-$name", null)?.split("|")?.let { Triple(it[0], it[1].toFloat(), it[2].toFloat()) }
    fun setTool(name: String, brush: String, size: Float, op: Float) = sp.edit().putString("tool-$name", "$brush|$size|$op").apply()

    companion object {
        fun json(b: Brush): JSONObject = JSONObject().put("id", b.id).put("name", b.name).put("set", b.set).put("shape", b.shape).put("grain", b.grain).put("custom", b.custom).put("size", b.size.toDouble()).put("opacity", b.opacity.toDouble())
            .put("values", JSONObject().apply { b.values.forEach { (k, v) -> put(k.name, v.toDouble()) } }).apply { b.dual?.let { put("dual", json(it)) } }

        fun brush(j: JSONObject): Brush { val v = j.getJSONObject("values")
            return Brush(j.getString("id"), j.getString("name"), j.getString("set"), j.optString("shape"), j.optString("grain"), P.entries.filter { v.has(it.name) }.associateWith { v.getDouble(it.name).toFloat() }, j.optBoolean("custom"), j.optDouble("size", .3).toFloat(), j.optDouble("opacity", 1.0).toFloat(), j.optJSONObject("dual")?.let { brush(it) }) }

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
