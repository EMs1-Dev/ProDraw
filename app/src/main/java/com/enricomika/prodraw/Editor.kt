package com.enricomika.prodraw

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Path
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.enricomika.prodraw.brush.Brush
import com.enricomika.prodraw.brush.Defaults
import com.enricomika.prodraw.brush.MINE
import com.enricomika.prodraw.brush.kept
import com.enricomika.prodraw.brush.shown
import com.enricomika.prodraw.brush.title
import com.enricomika.prodraw.engine.Anim
import com.enricomika.prodraw.engine.Cam
import com.enricomika.prodraw.engine.Clip
import com.enricomika.prodraw.engine.Doc
import com.enricomika.prodraw.engine.Engine
import com.enricomika.prodraw.engine.Filter
import com.enricomika.prodraw.engine.Gamut
import com.enricomika.prodraw.engine.Guide
import com.enricomika.prodraw.engine.GuideType
import com.enricomika.prodraw.engine.IRect
import com.enricomika.prodraw.engine.Layer
import com.enricomika.prodraw.engine.Loop
import com.enricomika.prodraw.engine.Masks
import com.enricomika.prodraw.engine.Mesh
import com.enricomika.prodraw.engine.Move
import com.enricomika.prodraw.engine.Scene
import com.enricomika.prodraw.engine.paged
import com.enricomika.prodraw.engine.framed
import com.enricomika.prodraw.engine.wrap
import com.enricomika.prodraw.engine.Pt
import com.enricomika.prodraw.engine.Press
import com.enricomika.prodraw.engine.Shape
import com.enricomika.prodraw.engine.Snapper
import com.enricomika.prodraw.engine.Solids
import com.enricomika.prodraw.engine.Space
import com.enricomika.prodraw.engine.TextArt
import com.enricomika.prodraw.engine.Swap
import com.enricomika.prodraw.engine.TextSpec
import com.enricomika.prodraw.engine.Tool
import com.enricomika.prodraw.engine.V
import com.enricomika.prodraw.engine.animated
import com.enricomika.prodraw.engine.frameIndex
import com.enricomika.prodraw.engine.movingFrame
import com.enricomika.prodraw.engine.sequence
import com.enricomika.prodraw.input.Aligner
import com.enricomika.prodraw.input.Frame
import com.enricomika.prodraw.input.Marks
import com.enricomika.prodraw.input.SnapLine
import com.enricomika.prodraw.input.TMode
import com.enricomika.prodraw.input.TransformBox
import com.enricomika.prodraw.input.View2D
import com.enricomika.prodraw.io.Apng
import com.enricomika.prodraw.io.Artwork
import com.enricomika.prodraw.io.BrushFile
import com.enricomika.prodraw.io.Export
import com.enricomika.prodraw.io.FrameZip
import com.enricomika.prodraw.io.Gif
import com.enricomika.prodraw.io.Gradient
import com.enricomika.prodraw.io.Gray
import com.enricomika.prodraw.io.Import
import com.enricomika.prodraw.io.Tip
import com.enricomika.prodraw.io.Format
import com.enricomika.prodraw.io.Film
import com.enricomika.prodraw.io.Booklet
import com.enricomika.prodraw.engine.pageList
import com.enricomika.prodraw.io.Lapse
import com.enricomika.prodraw.io.LapseReader
import com.enricomika.prodraw.io.Finish
import com.enricomika.prodraw.io.Models
import com.enricomika.prodraw.io.Skin
import com.enricomika.prodraw.io.Variants
import com.enricomika.prodraw.io.Mp4
import com.enricomika.prodraw.io.Prefs
import com.enricomika.prodraw.io.Psd
import com.enricomika.prodraw.io.Stats
import com.enricomika.prodraw.io.Palette
import java.io.File
import java.util.concurrent.Executors
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class Mode { DRAW, SELECT, TRANSFORM, FILTER, GUIDE, CROP, SHAPE, RECOLOR, COMPARE }
enum class Panel { BRUSHES, STUDIO, LAYERS, COLOR, ACTIONS, ADJUST, CLIPBOARD, TEXT, SAVED, MATERIAL, LIGHT, MOVE, VERSIONS }
/** Cosa mostra il time-lapse di un modello 3D. */
enum class LapseLook(val raw: String) { TURN("Modello che gira"), SEEN("Come l'ho visto"), FLAT("Texture");
    val label get() = tr(raw) }
enum class SelTool(val raw: String) { AUTO("Automatica"), FREE("Mano libera"), RECT("Rettangolo"), ELLIPSE("Ellisse");
    val label get() = tr(raw) }

data class ToolCfg(val brush: String, val size: Float, val opacity: Float)
class Loupe(val at: V, val color: Int, /** Il pennello trovato lì, se si cerca quello. */ val ink: com.enricomika.prodraw.engine.Ink? = null)
/** I livelli sotto il punto [at] dello schermo, dal più alto: si sceglie da un elenco. */
class LayerChoice(val at: V, val ids: List<Int>)
/** Una forma automatica appena disegnata, con la pressione media del tratto. */
class Drawn(val shape: Shape, val pressure: Float)

/** Stato dell'editor e tutte le azioni che l'interfaccia e i gesti possono chiedere. */
class Editor(app: Application) : AndroidViewModel(app) {
    private val a = app as App
    val engine = a.engine
    val store = a.store
    val settings = a.settings
    val profiles = a.profiles
    var haptic: () -> Unit = {}
    var sound: (Cue) -> Unit = {}
    private fun cue(c: Cue) { if (prefs.sounds) sound(c) }

    // ---- galleria ----
    var artworks by mutableStateOf<List<Artwork>>(emptyList()); private set
    /** Falso finché la galleria non è stata letta: vuota e non ancora letta non sono la stessa cosa. */
    var listed by mutableStateOf(false); private set
    var stacks by mutableStateOf<Map<String, String>>(emptyMap()); private set
    /** Pila aperta nella galleria. */
    var stackOpen by mutableStateOf<String?>(null)
    var openId by mutableStateOf<String?>(null); private set
    var title by mutableStateOf(tr("Senza titolo"))
    var busy by mutableStateOf<String?>(null); private set

    // ---- interfaccia ----
    /** Schermata di benvenuto: finché non la si chiude una volta. */
    var welcome by mutableStateOf(settings.fresh)
    fun closeWelcome() { welcome = false; settings.fresh = false; settings.lastSeen = BuildConfig.VERSION_CODE }
    /** Il riquadro con le novità, al primo avvio dopo un aggiornamento. */
    var news by mutableStateOf(WhatsNew.intro(settings.lastSeen, BuildConfig.VERSION_CODE, settings.fresh) == WhatsNew.Intro.News)
    fun closeNews() { news = false; settings.lastSeen = BuildConfig.VERSION_CODE }
    /** Impostazioni aperte dalla galleria. */
    var setup by mutableStateOf<com.enricomika.prodraw.ui.Setup?>(null)
    var mode by mutableStateOf(Mode.DRAW); private set
    var panel by mutableStateOf<Panel?>(null)
    var fullscreen by mutableStateOf(false)
    private var messageState by mutableStateOf<String?>(null)
    var message: String? get() = messageState; set(m) { messageState = m; if (m != null) cue(Cue.of(m)) }
    private var flat by mutableStateOf(View2D())
    /** Dallo schermo alla tela. Guardando un modello 3D si dipinge in pixel dello schermo. */
    val view get() = if (solid) DIRECT else flat
    var hover by mutableStateOf<V?>(null)
    /** Come sta la penna sospesa, o che disegna: inclinazione e orientamento, come li sente la tela. */
    var pose = Pt(0f, 0f, 1f)
    /** L'impronta da mostrare sotto la penna, in pixel della tela. */
    fun nibNow() = com.enricomika.prodraw.engine.nib(brush, diameter(), Pt(0f, 0f, prefs.ringPress, pose.tilt, pose.az), if (solid) 0f else view.rot)
    /** Dove sta disegnando la penna, se il contorno va mostrato anche allora. */
    var nib by mutableStateOf<V?>(null)
    /** Due dita stanno cambiando la dimensione, o l'opacità, sotto la penna sospesa in [at]. */
    class Tune(val at: V, val size: Boolean)
    var tune by mutableStateOf<Tune?>(null)
    /** Il cartellino sotto il dito mentre si trascina qualcosa dentro un pannello. */
    var ghost by mutableStateOf<Pair<V, String>?>(null)
    /** Il colore che si sta spostando, accanto al suo nome. */
    var ghostTint by mutableStateOf<Int?>(null)

    /** L'interfaccia è sparita perché si sta disegnando. */
    var tucked by mutableStateOf(false); private set
    private var tuckJob: Job? = null
    /** Un tratto comincia o finisce. L'interfaccia torna poco dopo l'ultimo, non tra uno e l'altro. */
    fun inking(on: Boolean) { tuckJob?.cancel(); tuckJob = if (on) { if (!prefs.tuck || tucked || panel != null) null else viewModelScope.launch { delay((prefs.tuckWait * 1000).toLong()); tucked = true } } else if (tucked) viewModelScope.launch { delay(TUCK_BACK); tucked = false } else null }
    fun untuck() { tuckJob?.cancel(); tuckJob = null; tucked = false }
    var shapeLabel by mutableStateOf<String?>(null)
    private var prefsState by mutableStateOf(settings.prefs)
    var prefs: Prefs get() = prefsState; set(p) { val rec = p.lapse != prefsState.lapse || p.lapseQuality != prefsState.lapseQuality; prefsState = p; settings.prefs = p; applyTheme(); if (rec) startLapse() }
    private var screen = 1 to 1
    private var inset = 0f to 0f

    // ---- strumenti ----
    var tool by mutableStateOf(Tool.BRUSH)
    val tools = mutableStateMapOf<Tool, ToolCfg>()
    var library by mutableStateOf<List<Brush>>(emptyList()); private set
    var color by mutableStateOf(settings.color); private set
    var previousColor by mutableStateOf(settings.color); private set
    /** Colore secondario: entra nei pennelli che ne usano due. */
    var second by mutableStateOf(settings.second); private set
    /** Nel pannello Colore si sta scegliendo il secondario. */
    var onSecond by mutableStateOf(false)
    /** Il colore che il pannello mostra e cambia. */
    val tint get() = if (onSecond) second else color
    fun chooseTint(c: Int) { if (onSecond) { second = c or (255 shl 24); settings.second = toShared(second) } else chooseColor(c) }
    /** La finestra dei colori staccata: se c'è, e dove. */
    var colorOpen by mutableStateOf(true); private set
    var colorSpot by mutableStateOf(settings.colorSpot); private set
    fun freeColor(at: Pair<Float, Float>?) { colorSpot = at ?: colorSpot; if (at != null) settings.colorSpot = at; if (!prefs.colorFree) { prefs = prefs.copy(colorFree = true); colorOpen = true; if (panel == Panel.COLOR) panel = null } }
    fun dockColor() { prefs = prefs.copy(colorFree = false); panel = Panel.COLOR }
    fun toggleColor() { if (prefs.colorFree) colorOpen = !colorOpen else if (panel == Panel.COLOR) shutPanel() else panel = Panel.COLOR }
    val colorShown get() = if (prefs.colorFree) colorOpen else panel == Panel.COLOR
    fun swapTints() { val c = color; chooseColor(second); second = c; settings.second = toShared(c) }
    var history by mutableStateOf(settings.history); private set
    var palettes by mutableStateOf(settings.palettes); private set
    private var pickOn by mutableStateOf(false)
    /** Il prossimo tocco sulla tela prende un colore, o un pennello. */
    var picking: Boolean get() = pickOn; set(v) { pickOn = v; if (!v) inkOnce = false }
    private var inkOnce by mutableStateOf(false)
    /** Il contagocce cerca il pennello con cui si è dipinto. */
    val pickInk get() = inkOnce || prefs.pickInk
    /** Solo per questa volta. */
    fun pickInkOnce() { inkOnce = true }
    var loupe by mutableStateOf<Loupe?>(null); private set
    private var editNow by mutableStateOf<Brush?>(null); private var studioTool = Tool.BRUSH; private var trialCfg by mutableStateOf<ToolCfg?>(null)
    /** Il pennello aperto nell'editor, con i ritocchi non ancora salvati. */
    var editing: Brush? get() = editNow; set(b) { editNow = b; if (b != null) studioTool = tool else scrawls = emptyList()
        trialCfg = if (b == null || tools.getValue(tool).brush == b.id) null else trialCfg?.takeIf { it.brush == b.id } ?: fresh(b, tool) }
    /** I tratti sul foglio di prova: restano finché l'editor non si chiude, anche passando dai colori. */
    var scrawls by mutableStateOf(emptyList<com.enricomika.prodraw.engine.Scrawl>()); var padTall by mutableStateOf(false); var padInk by mutableStateOf(0)
    /** Finché l'editor è aperto si disegna con il pennello che si sta ritoccando: i ritocchi si provano prima di salvarli. */
    val trying: Brush? get() = editNow?.takeIf { panel == Panel.STUDIO && tool == studioTool }
    fun endStudio(save: Boolean) { val b = editNow; val c = trialCfg; editing = null; panel = Panel.BRUSHES; if (!save || b == null) return; saveBrush(b); if (c != null) { chooseBrush(b); setCfg(tool, c) } }
    /** Chiude il pannello aperto; se copriva l'editor dei pennelli con dei ritocchi in corso, quello torna. */
    fun shutPanel() { panel = if (editNow != null && studioTool == tool && panel != Panel.BRUSHES && panel != Panel.STUDIO) Panel.STUDIO else null }
    var filling by mutableStateOf(false); private set
    val smudging get() = tool == Tool.SMUDGE

    private fun applyTheme() { engine.background = if (prefs.light) floatArrayOf(.84f, .84f, .86f) else floatArrayOf(.082f, .082f, .094f); engine.veil = prefs.veil; engine.hand = com.enricomika.prodraw.engine.Hand(prefs.motion, prefs.motionBack, prefs.tipStart); if (!prefs.oneFinger) navigate(Nav.DRAW); engine.requestFrame() }

    val cfg get() = trialCfg?.takeIf { trying != null } ?: tools.getValue(tool)
    val brush get() = trying ?: brushOf(cfg.brush)
    fun brushOf(id: String) = library.firstOrNull { it.id == id } ?: Defaults.brush
    /** Ultimi pennelli usati davvero, dal più recente. */
    var recent by mutableStateOf(settings.recent); private set
    private fun useBrush(id: String) { if (recent.firstOrNull() == id) return; recent = (listOf(id) + recent.filter { it != id }).take(16); settings.recent = recent }
    fun setCfg(t: Tool, c: ToolCfg) { if (t == tool && trying != null && trialCfg?.brush == c.brush) { trialCfg = c; return }; tools[t] = c; settings.setTool(t.name, c.brush, c.size, c.opacity) }
    /** Il pennello [b] appena preso con lo strumento [t], alle sue misure di partenza. */
    private fun fresh(b: Brush, t: Tool) = b.start(t).let { (s, o) -> ToolCfg(b.id, s, o) }
    fun chooseBrush(b: Brush) { setCfg(tool, fresh(b, tool)); if (tool == Tool.BRUSH && b.on(com.enricomika.prodraw.brush.P.MATTER)) lights() }
    fun newBrush(set: String = MINE) = Brush(newBrushId(0), tr("Nuovo pennello"), if (set in Defaults.sets && shelf.isEmpty()) MINE else set, custom = true, shelf = shelf, photo = myPhoto, values = mapOf(com.enricomika.prodraw.brush.P.PRESS_SIZE to .5f), author = author, made = System.currentTimeMillis())
    /** Mette sul pennello il nome e la firma di chi usa l'app. */
    fun signBrush(b: Brush) = b.copy(author = author.ifBlank { b.author }, sign = signature?.json() ?: "", photo = myPhoto.ifEmpty { b.photo }, made = if (b.made > 0) b.made else System.currentTimeMillis())
    /** L'immagine di una firma, scura su trasparente: quelle dei file si tingono quando si mostrano. */
    fun signImage(s: String): Bitmap? = if (s.startsWith("file:")) runCatching { android.graphics.BitmapFactory.decodeFile(File(a.filesDir, s.removePrefix("file:")).path) }.getOrNull() else com.enricomika.prodraw.io.Signature.parse(s)?.draw(600, 0xFF000000.toInt())
    fun pickTool(t: Tool) { if (fxPaint && t == Tool.SMUDGE) { message = tr("Gli effetti si dipingono con il pennello o si tolgono con la gomma"); return }
        if (fxPaint && tool != t) { tool = t; panel = null; return }
        if (tool == t && (mode == Mode.DRAW || painting)) { if (panel == Panel.BRUSHES) panel = null else if (panel == Panel.STUDIO) endStudio(false) else panel = if (editNow != null && studioTool == t) Panel.STUDIO else Panel.BRUSHES } else { leaveMode(); tool = t; panel = null } }

    /** Come [pickTool] ma non apre mai il pannello: per i tasti. */
    fun switchTool(t: Tool) { if (tool != t || mode != Mode.DRAW && !painting) pickTool(t) }
    fun step(size: Float, opacity: Float) { val c = cfg; setCfg(tool, c.copy(size = (c.size + size).coerceIn(0f, 1f), opacity = (c.opacity + opacity).coerceIn(.01f, 1f))) }

    // tacche memorizzate sui cursori laterali, per ogni pennello
    private var marks by mutableStateOf(settings.marks)
    private fun markKey(size: Boolean) = cfg.brush + if (size) "|s" else "|o"
    fun marksOf(size: Boolean) = marks[markKey(size)].orEmpty()
    /** La tacca che sta dove si trova il cursore, se c'è. */
    fun markHere(size: Boolean) = (if (size) cfg.size else cfg.opacity).let { v -> marksOf(size).firstOrNull { abs(it - v) < .012f } }
    /** Memorizza il valore attuale, o toglie la tacca se c'è già. Ce ne stanno sei. */
    fun toggleMark(size: Boolean) { val l = marksOf(size); val m = markHere(size); if (m == null && l.size >= 6) { message = tr("Ci stanno sei misure: togline una per memorizzarne un'altra"); return }
        val n = if (m != null) l - m else (l + if (size) cfg.size else cfg.opacity).sorted(); marks = if (n.isEmpty()) marks - markKey(size) else marks + (markKey(size) to n); settings.marks = marks }

    /** Formati di tela salvati. */
    var formats by mutableStateOf(settings.formats); private set
    fun saveFormat(f: com.enricomika.prodraw.io.CanvasFormat) { formats = formats.filter { it.name != f.name } + f; settings.formats = formats }
    fun removeFormat(f: com.enricomika.prodraw.io.CanvasFormat) { formats = formats - f; settings.formats = formats }

    fun saveBrush(b: Brush) {
        library = if (library.any { it.id == b.id }) library.map { if (it.id == b.id) b else it } else library + b
        persistBrushes()
    }
    /** Un pennello di serie torna com'era, uno personale va nel cestino. */
    fun removeBrush(b: Brush) { val def = Defaults.brushes.firstOrNull { it.id == b.id }
        if (def != null) { library = library.map { if (it.id == b.id) def else it }; persistBrushes() } else discard(library.filter { it.id == b.id }) }
    private fun discard(gone: List<Brush>) { if (gone.isEmpty()) return; val ids = gone.map { it.id }.toSet(); val now = System.currentTimeMillis()
        library = library.filter { it.id !in ids }; for ((t, c) in tools.toMap()) if (c.brush in ids) setCfg(t, c.copy(brush = Defaults.brush.id))
        bin = gone.map { com.enricomika.prodraw.io.Binned(it, now) } + bin; settings.bin = bin; persistBrushes() }

    // cestino dei pennelli
    var bin by mutableStateOf(settings.bin); private set
    fun restore(l: List<Brush>) { val ids = l.map { it.id }.toSet(); library = library + l.filter { b -> library.none { it.id == b.id } }.map { if (it.shelf.isEmpty() || it.shelf in shelves) it else it.copy(shelf = "") }
        bin = bin.filter { it.brush.id !in ids }; settings.bin = bin; persistBrushes(); message = l.singleOrNull()?.let { tr("Recuperato “%1” in “%2”", it.title, shown(it.category)) } ?: tr("Recuperati %1 pennelli", l.size) }
    /** Per sempre, con le immagini che nessun altro usa. */
    fun shred(l: List<Brush>) { val ids = l.map { it.id }.toSet(); bin = bin.filter { it.brush.id !in ids }; settings.bin = bin; cleanTips() }

    // librerie: quella principale non ha nome e contiene i pennelli di serie
    var shelves by mutableStateOf(settings.shelves); private set
    var shelf by mutableStateOf("")
    /** Raccolte vuote create a mano, con la loro libreria. */
    private var spare by mutableStateOf(settings.spareSets)
    private fun keepSpare(l: List<Pair<String, String>>) { spare = l.distinct(); settings.spareSets = spare }
    private fun keepShelves(l: List<String>) { shelves = l; settings.shelves = l }
    private fun fresh(name: String, taken: Collection<String>): String { val t = name.trim().ifEmpty { tr("Libreria") }.take(40); if (t !in taken) return t; var n = 2; while ("$t $n" in taken) n++; return "$t $n" }
    /** Categorie di una libreria: nella principale quelle di serie, poi i pennelli personali e le raccolte. */
    fun setsOf(s: String): List<String> { val own = library.filter { it.shelf == s }.map { it.category } + spare.filter { it.first == s }.map { it.second }; val l = if (s.isEmpty()) (Defaults.sets + MINE + own).distinct() else own.distinct()
        val pos = cards.filter { it.shelf == s }.map { it.name }; return if (pos.isEmpty()) l else l.sortedBy { n -> pos.indexOf(n).let { if (it < 0) Int.MAX_VALUE else it } } }
    private var cards by mutableStateOf(settings.cards)
    private fun keepCards(l: List<com.enricomika.prodraw.io.SetCard>) { cards = l.distinctBy { it.shelf to it.name }; settings.cards = cards }
    /** Fissa l'ordine delle raccolte di [s]; le icone restano. */
    private fun arrange(s: String, names: List<String>) = keepCards(cards.filter { it.shelf != s } + names.map { n -> cards.firstOrNull { it.shelf == s && it.name == n } ?: com.enricomika.prodraw.io.SetCard(s, n) })
    /** Il nome dell'icona scelta per una raccolta, vuoto se non se n'è scelta una. */
    fun iconOf(set: String, s: String = shelf) = cards.firstOrNull { it.shelf == s && it.name == set }?.icon.orEmpty()
    fun chooseIcon(set: String, icon: String, s: String = shelf) { arrange(s, setsOf(s)); keepCards(cards.map { if (it.shelf == s && it.name == set) it.copy(icon = icon) else it }) }
    private fun <T> List<T>.moved(x: T, before: T?): List<T> { val r = filter { it != x }; val i = r.indexOf(before).let { if (it < 0) r.size else it }; return r.take(i) + x + r.drop(i) }
    /** Porta una raccolta prima di [before], o in fondo. */
    fun moveSet(set: String, before: String?) = arrange(shelf, brushSets.moved(set, before))
    /** Una libreria un posto più su o più giù. Quella principale resta la prima. */
    fun moveShelf(s: String, by: Int) { val i = shelves.indexOf(s); if (i < 0 || i + by !in shelves.indices) return; keepShelves(shelves.toMutableList().apply { removeAt(i); add(i + by, s) }) }
    /** Porta dei pennelli della raccolta [set] prima di [before], o in fondo alla raccolta. */
    fun moveBrushes(ids: Set<String>, set: String, before: String?) { val (go, rest) = library.partition { it.id in ids }; val i = rest.indexOfFirst { it.id == before }.let { k -> if (k >= 0) k else rest.indexOfLast { it.shelf == shelf && it.category == set } + 1 }
        library = rest.take(i) + go + rest.drop(i); settings.order = library.map { it.id }; persistBrushes() }
    /** Lascia dei pennelli su una raccolta della libreria aperta. */
    fun dropBrushes(l: List<Brush>, set: String) { if (shelf.isEmpty() && set in Defaults.sets) message = tr("“%1” è una raccolta di serie: i pennelli si portano in “%2” o in una raccolta tua", shown(set), shown(MINE)) else placeBrushes(l, shelf, set, false) }
    /** Quelli di serie restano. */
    fun removeBrushes(l: List<Brush>) { val go = l.filter { it.custom }; discard(library.filter { b -> go.any { it.id == b.id } }); val stay = l.size - go.size
        message = (if (go.size == 1) tr("Un pennello è nel cestino") else tr("%1 pennelli sono nel cestino", go.size)) + if (stay > 0) tr(". Quelli di serie restano") else "" }
    fun twins(l: List<Brush>) { library = library + l.mapIndexed { i, b -> twin(b).copy(id = newBrushId(i)) }; persistBrushes(); message = if (l.size == 1) tr("Aggiunta una copia") else tr("Aggiunte %1 copie", l.size) }
    /** Tutta la libreria aperta in un file: raccolte, ordine e icone compresi. */
    fun exportShelf(share: (File, String) -> Unit) { val s = shelf; val name = s.ifEmpty { tr("Libreria ProDraw") }; val all = library.filter { it.shelf == s }; if (all.isEmpty()) { message = tr("Questa libreria è vuota"); return }
        val used = setsOf(s).filter { n -> all.any { it.category == n } || (s to n) in spare }; exportBrushes(all.sortedBy { used.indexOf(it.category) }.map { it.copy(set = it.category) }, name, share, Import.Shelf(name, used.map { com.enricomika.prodraw.io.SetCard("", it, iconOf(it, s)) })) }
    val brushSets get() = setsOf(shelf)
    fun brushesOf(set: String, s: String = shelf) = library.filter { it.shelf == s && it.category == set }
    fun addShelf(name: String) { val n = fresh(name, shelves); keepShelves(shelves + n); keepSpare(spare + (n to MINE)); shelf = n }
    fun renameShelf(to: String) { val from = shelf; if (from.isEmpty() || to.trim() == from || to.isBlank()) return; val n = fresh(to, shelves - from); keepShelves(shelves.map { if (it == from) n else it }); keepSpare(spare.map { if (it.first == from) n to it.second else it }); keepCards(cards.map { if (it.shelf == from) it.copy(shelf = n) else it })
        library = library.map { if (it.shelf == from) it.copy(shelf = n) else it }; shelf = n; persistBrushes() }
    /** Una copia di tutta la libreria aperta; dalla principale prende anche i pennelli di serie. */
    fun copyShelf() { val from = shelf; val n = fresh(tr("%1 copia", from.ifEmpty { tr("Pennelli") }), shelves); keepShelves(shelves + n); keepSpare(spare + spare.filter { it.first == from }.map { n to it.second }); keepCards(cards + cards.filter { it.shelf == from }.map { it.copy(shelf = n) })
        library = library + library.filter { it.shelf == from }.mapIndexed { i, b -> b.copy(id = newBrushId(i), shelf = n, set = b.category, custom = true) }; shelf = n; persistBrushes() }
    fun dropShelf() { val s = shelf; if (s.isEmpty()) return; discard(library.filter { it.shelf == s }); keepShelves(shelves - s); keepSpare(spare.filter { it.first != s }); keepCards(cards.filter { it.shelf != s }); shelf = "" }
    fun addSet(name: String): String { val n = fresh(name.ifBlank { tr("Raccolta") }, brushSets); keepSpare(spare + (shelf to n)); return n }
    fun renameSet(from: String, to: String) { val n = kept(to.trim()); if (n.isEmpty()) return; library = library.map { if (it.custom && it.shelf == shelf && it.category == from) it.copy(set = n) else it }; keepSpare(spare.map { if (it == shelf to from) shelf to n else it }); keepCards(cards.map { if (it.shelf == shelf && it.name == from) it.copy(name = n) else it }); persistBrushes() }
    fun removeSet(set: String) { discard(library.filter { it.custom && it.shelf == shelf && it.category == set }); keepSpare(spare - (shelf to set)); keepCards(cards.filter { it.shelf != shelf || it.name != set }) }
    /** Porta dei pennelli in un'altra raccolta, o ne fa una copia lì. Quelli di serie si possono solo copiare. */
    fun placeBrushes(l: List<Brush>, to: String, set: String?, copy: Boolean) { val move = if (copy) emptySet() else l.filter { it.custom }.map { it.id }.toSet(); fun there(b: Brush) = b.copy(shelf = to, set = set?.trim()?.ifEmpty { null } ?: b.category, custom = true)
        library = library.map { if (it.id in move) there(it) else it } + l.filter { it.id !in move }.mapIndexed { i, b -> there(b).copy(id = newBrushId(i)) }; persistBrushes()
        if (set == null) for ((c, s) in l.map { it.category to it.shelf }.distinct()) if (iconOf(c, to).isEmpty() && iconOf(c, s).isNotEmpty()) chooseIcon(c, iconOf(c, s), to)
        val n = l.singleOrNull()?.let { "“${it.title}”" } ?: tr("%1 pennelli", l.size); message = tr("%1 in “%2”", n, set?.trim()?.ifEmpty { null }?.let(::shown) ?: to.ifEmpty { "ProDraw" }) }
    fun twin(b: Brush) = b.copy(id = newBrushId(0), name = tr("%1 copia", b.title), set = b.category.takeIf { it !in Defaults.sets || b.shelf.isNotEmpty() } ?: MINE, custom = true, made = System.currentTimeMillis(), back = null)

    // recenti
    var pinned by mutableStateOf(settings.pinned); private set
    /** Prima quelli fissati, poi gli ultimi usati. */
    val lately get() = (pinned + recent).distinct().mapNotNull { id -> library.firstOrNull { it.id == id } }
    fun pin(id: String) { pinned = if (id in pinned) pinned - id else pinned + id; settings.pinned = pinned }
    fun forget(id: String) { pinned = pinned - id; settings.pinned = pinned; recent = recent - id; settings.recent = recent }
    /** Restano quelli fissati. */
    fun clearRecent() { recent = emptyList(); settings.recent = recent }
    /** Lo stesso pennello su un altro strumento, con la sua misura. */
    fun carryBrush(t: Tool) { if (t == tool || fxPaint) { pickTool(t); return }; val c = cfg; val n = brush.title; setCfg(t, brush.starts[t]?.let { ToolCfg(c.brush, it.first, it.second) } ?: ToolCfg(c.brush, c.size, if (t == Tool.ERASER) 1f else tools.getValue(t).opacity)); switchTool(t); haptic()
        message = when (t) { Tool.ERASER -> tr("La gomma usa “%1”", n); Tool.SMUDGE -> tr("Lo sfumino usa “%1”", n); else -> tr("Il pennello è “%1”", n) } }

    /** Toglie le immagini che nessun pennello usa più, neanche nel cestino. */
    private fun cleanTips() { val used = (library + bin.map { it.brush } + listOfNotNull(editing)).flatMap { it.files }.toSet() + myPhoto; viewModelScope.launch(Dispatchers.IO) { File(a.filesDir, "tips").listFiles().orEmpty().forEach { f -> val n = "file:tips/${f.name}"; if (n !in used && System.currentTimeMillis() - f.lastModified() > 60_000) { f.delete(); engine.forgetTip(n) } } } }
    private fun persistBrushes() { settings.brushes = library.filter { b -> Defaults.brushes.none { it == b } } }

    private fun name(uri: Uri): String = runCatching { a.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } }.getOrNull() ?: uri.lastPathSegment ?: "file"
    private fun bytes(uri: Uri): ByteArray = a.contentResolver.openInputStream(uri)!!.use { i -> val o = java.io.ByteArrayOutputStream(); val b = ByteArray(1 shl 16); while (true) { val n = i.read(b); if (n < 0) break; check(o.size() + n < 256 shl 20) { tr("File troppo grande") }; o.write(b, 0, n) }; o.toByteArray() }

    /** Pennelli da .abr, .brush, .brushset, dal formato di ProDraw, oppure immagini da usare come punta. */
    fun importBrushes(uris: List<Uri>, done: (String) -> Unit) { if (uris.isEmpty()) return; busy = tr("Importo i pennelli…")
        viewModelScope.launch {
            var bad: String? = null; val got = ArrayList<Brush>(); val whole = ArrayList<Pair<String, Import.Shelf>>()
            withContext(Dispatchers.IO) { for (u in uris) runCatching {
                val n = name(u); val base = n.substringBeforeLast('.').ifBlank { tr("Pennello") }; val head = head(u)
                fun add(l: List<BrushFile>, to: String = shelf) { val saved = java.util.IdentityHashMap<Tip, String>(); var shown = 0L; l.forEachIndexed { i, x -> val now = System.currentTimeMillis(); if (l.size > 20 && now - shown > 300) { shown = now; busy = tr("Importo i pennelli… %1 di %2", i + 1, l.size) }
                    got += withTips(x, saved).let { it.copy(id = newBrushId(got.size), custom = true, set = it.set.ifBlank { MINE }).copy(shelf = to) }.run { copy(set = category) } } }
                if (Import.isBrush(head) && head[0] == 0.toByte()) mapped(u, ".abr") { add(Import.abr(it, base)) }
                else if (Import.isBrush(head)) { val p = Import.pack(bytes(u), base); add(p.brushes, p.shelf?.let { s -> fresh(s.name, shelves + whole.map { it.first }).also { whole += it to s } } ?: shelf) }
                else { val f = tipFile(got.size); val img = decode(u, 1024); f.outputStream().use { img.compress(Bitmap.CompressFormat.PNG, 100, it) }; got += Brush(newBrushId(got.size), base, MINE, shape = "file:tips/${f.name}", custom = true, shelf = shelf, values = mapOf(com.enricomika.prodraw.brush.P.SPACING to .15f)) }
            }.onFailure { bad = "${name(u)}: ${it.message ?: tr("file non leggibile")}" } }
            busy = null; if (whole.isNotEmpty()) { keepShelves(shelves + whole.map { it.first }); keepCards(cards + whole.flatMap { (n, s) -> s.sets.map { it.copy(shelf = n) } }); keepSpare(spare + whole.flatMap { (n, s) -> s.sets.map { n to it.name } }); shelf = whole.last().first }
            if (got.isNotEmpty()) { library = library + got; persistBrushes(); done((got.firstOrNull { it.shelf == shelf } ?: got[0]).set) }
            message = listOfNotNull(if (whole.size == 1 && got.all { it.shelf == whole[0].first }) tr("Aggiunta la libreria “%1” con %2 pennelli", whole[0].first, got.size) else when (got.size) { 0 -> null; 1 -> tr("Aggiunto “%1”", got[0].name); else -> tr("Aggiunti %1 pennelli in ", got.size) + got.map { it.set }.distinct().let { s -> s.singleOrNull()?.let { "“$it”" } ?: tr("%1 raccolte", s.size) } }, bad).joinToString(". ").ifEmpty { tr("Nessun pennello trovato") }
        } }
    /** Cerca nel nome e nella categoria, senza badare a maiuscole e accenti. */
    fun findBrushes(q: String): List<Brush> { fun plain(s: String) = java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "").lowercase()
        val w = plain(q).split(' ').filter { it.isNotEmpty() }; return library.filter { b -> val t = plain(b.title + " " + shown(b.category) + " " + b.name); w.all { it in t } } }
    /** Più pennelli possono usare la stessa punta: [saved] la fa salvare una volta sola. */
    private fun withTips(x: BrushFile, saved: MutableMap<Tip, String>): Brush { fun put(t: Tip, shape: Boolean) = saved[t] ?: runCatching { saveTip(t, shape) }.getOrNull()?.also { saved[t] = it }
        return x.brush.copy(shape = x.shape?.let { put(it, true) } ?: x.brush.shape, grain = x.grain?.let { put(it, false) } ?: x.brush.grain, dual = x.second?.let { withTips(it, saved) } ?: x.brush.dual,
            sheen = x.sheen?.let { put(it, false) } ?: x.brush.sheen, burr = x.burr?.let { put(it, false) } ?: x.brush.burr, sign = x.sign?.let { put(it, false) } ?: x.brush.sign,
            // In una raccolta la stessa foto si ripete in ogni pennello: basta un file.
            photo = x.photo?.let { f -> saved[f] ?: saved.entries.firstOrNull { it.key.png?.contentEquals(f.png) == true }?.value ?: runCatching { face(android.graphics.BitmapFactory.decodeByteArray(f.png!!, 0, f.png.size)) }.getOrNull()?.also { saved[f] = it } } ?: x.brush.photo) }
    /** Una foto d'autore si conserva quadrata e piccola. */
    private fun square(b: Bitmap): Bitmap { val n = min(b.width, b.height); val q = Bitmap.createBitmap(b, (b.width - n) / 2, (b.height - n) / 2, n, n); return if (n > 384) Bitmap.createScaledBitmap(q, 384, 384, true) else q }
    private fun face(b: Bitmap): String { val f = tipFile(1); f.outputStream().use { square(b).compress(Bitmap.CompressFormat.JPEG, 92, it) }; return "file:tips/${f.name}" }
    /** Legge una foto d'autore e la passa a [done] già salvata. */
    fun importFace(uri: Uri, done: (String) -> Unit) { viewModelScope.launch { val n = withContext(Dispatchers.IO) { runCatching { face(decode(uri, 1024)) }.getOrNull() }; if (n == null) message = tr("Immagine non leggibile") else done(n) } }
    fun image(n: String): Bitmap? = if (n.startsWith("file:")) runCatching { android.graphics.BitmapFactory.decodeFile(File(a.filesDir, n.removePrefix("file:")).path) }.getOrNull() else null
    private fun newBrushId(i: Int) = "p${System.currentTimeMillis()}-$i"
    private fun tipFile(i: Int) = File(File(a.filesDir, "tips").apply { mkdirs() }, "${System.nanoTime()}-$i.png")
    /** Le immagini delle punte si salvano come disegni scuri su bianco, centrati in un quadrato. */
    private fun saveTip(t: Tip, shape: Boolean): String? { val f = tipFile(0)
        if (t.png != null && t.inverted) f.writeBytes(t.png)
        else { val g = t.gray ?: android.graphics.BitmapFactory.decodeByteArray(t.png!!, 0, t.png.size)?.let { o -> val k = 1024f / if (shape) max(o.width, o.height) else min(o.width, o.height)
                val b = if (k < 1f) Bitmap.createScaledBitmap(o, max(1, (o.width * k + .5f).toInt()), max(1, (o.height * k + .5f).toInt()), true) else o; val px = IntArray(b.width * b.height); b.getPixels(px, 0, b.width, 0, 0, b.width, b.height)
                Gray(b.width, b.height, ByteArray(px.size) { val c = px[it]; (((c shr 16 and 255) * 77 + (c shr 8 and 255) * 150 + (c and 255) * 29 shr 8) * (c ushr 24) / 255).toByte() }) } ?: return null
            val n = if (shape) max(g.w, g.h) else min(g.w, g.h); val x0 = (n - g.w) / 2; val y0 = (n - g.h) / 2
            val px = IntArray(n * n) { i -> val x = i % n - x0; val y = i / n - y0; val v = 255 - (if (x in 0 until g.w && y in 0 until g.h) g.px[y * g.w + x].toInt() and 255 else 0); (255 shl 24) or (v * 0x10101) }
            val full = Bitmap.createBitmap(px, n, n, Bitmap.Config.ARGB_8888); val b = if (n > 1024) Bitmap.createScaledBitmap(full, 1024, 1024, true) else full; f.outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }
        return "file:tips/${f.name}" }

    /** Prepara un file con questi pennelli e lo passa a [share]. */
    fun exportBrushes(list: List<Brush>, title: String, share: (File, String) -> Unit, whole: Import.Shelf? = null) = shareFile("$title.probrush", { pack(list, whole) }, share)
    private fun pack(list: List<Brush>, whole: Import.Shelf?) = Import.export(list, whole) { n -> File(a.filesDir, n.removePrefix("file:")).takeIf { it.exists() }?.readBytes() }
    private fun plain(name: String) = name.replace(Regex("[^\\p{L}\\p{N} ._-]"), "").trim().take(80).ifEmpty { "ProDraw" }
    private fun shareFile(name: String, make: () -> ByteArray, share: (File, String) -> Unit) { viewModelScope.launch {
        withContext(Dispatchers.IO) { runCatching { File(exportDir(), name.replace(Regex("[^\\p{L}\\p{N} ._-]"), "")).apply { writeBytes(make()) } } }.onSuccess { share(it, "application/octet-stream") }.onFailure { message = tr("Esportazione non riuscita: %1", it.message) } } }
    private fun colorsOf(u: Uri) = decode(u, 160).let { b -> val px = IntArray(b.width * b.height); b.getPixels(px, 0, b.width, 0, 0, b.width, b.height); Import.dominant(px) }
    private fun exportDir() = File(a.cacheDir, "export").apply { mkdirs(); listFiles()?.forEach { it.delete() } }

    fun importPalettes(uris: List<Uri>) { if (uris.isEmpty()) return
        viewModelScope.launch {
            var bad: String? = null; val got = ArrayList<Palette>()
            withContext(Dispatchers.IO) { val prof by lazy { profiles.profile("") }
                for (u in uris) runCatching { val n = name(u)
                    got += Import.palettes(bytes(u), n) { k -> Gamut.rgb(Gamut.fromLab(prof.lab(k))).let { c -> (255 shl 24) or c.fold(0) { x, v -> (x shl 8) or (v * 255 + .5f).toInt().coerceIn(0, 255) } } }
                        ?: listOf(Palette(n.substringBeforeLast('.').ifBlank { tr("Da immagine") }, colorsOf(u)))
                }.onFailure { bad = "${name(u)}: ${it.message ?: tr("file non leggibile")}" } }
            if (got.isNotEmpty()) updatePalettes(got + palettes)
            message = bad ?: if (got.size == 1) tr("Aggiunta la tavolozza “%1”", got[0].name) else tr("Aggiunte %1 tavolozze", got.size)
        } }
    fun exportPalettes(l: List<Palette>, share: (File, String) -> Unit) = shareFile("${titleOf(l)}.ase", { Import.toAse(l) }, share)
    private fun titleOf(l: List<Palette>) = if (l.size == 1) l[0].name.ifBlank { tr("Tavolozza") } else tr("%1 tavolozze", l.size)

    fun importTip(uri: Uri, done: (String) -> Unit) = viewModelScope.launch {
        val name = withContext(Dispatchers.IO) { runCatching {
            val dir = File(a.filesDir, "tips").apply { mkdirs() }; val n = "tips/${System.currentTimeMillis()}.png"
            val b = decode(uri, 1024); File(a.filesDir, n).outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }; dir; "file:$n" }.getOrNull() }
        if (name == null) message = tr("Immagine non leggibile") else done(name)
    }

    /** L'immagine di una grana in grigi, per farne una piastrella. */
    suspend fun fabric(name: String): com.enricomika.prodraw.io.Gray? = withContext(Dispatchers.IO) { image(name)?.let { b -> val px = IntArray(b.width * b.height); b.getPixels(px, 0, b.width, 0, 0, b.width, b.height)
        com.enricomika.prodraw.io.Gray(b.width, b.height, ByteArray(px.size) { val c = px[it]; val al = c ushr 24; ((((c shr 16 and 255) * 77 + (c shr 8 and 255) * 150 + (c and 255) * 29 shr 8) * al + 255 * (255 - al)) / 255).toByte() }) } }
    /** Salva la piastrella ricavata da [g]. */
    fun weave(g: com.enricomika.prodraw.io.Gray, o: com.enricomika.prodraw.io.Weave, done: (String) -> Unit) { viewModelScope.launch { val n = withContext(Dispatchers.Default) { runCatching { val n = if (min(g.w, g.h) < 800) 512 else 1024; val t = com.enricomika.prodraw.io.Seamless.tile(g, n, o); val f = tipFile(2)
        Bitmap.createBitmap(IntArray(t.size) { (255 shl 24) or ((t[it].toInt() and 255) * 0x10101) }, n, n, Bitmap.Config.ARGB_8888).let { b -> f.outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }; "file:tips/${f.name}" }.getOrNull() }; if (n == null) message = tr("Texture non salvata") else done(n) } }

    // ---- colore ----
    private var usedColor = 0
    /** Spazio della tela aperta. [color] e la cronologia sono espressi lì; tavolozze e preferenze restano in sRGB. */
    var space by mutableStateOf(Space.SRGB); private set
    var press by mutableStateOf<Press?>(null); private set
    var proof by mutableStateOf(true); private set
    fun showProof(on: Boolean) { proof = on; engine.proofOn = on; engine.requestFrame() }
    fun fromShared(c: Int) = if (space.p3) Gamut.convert(c, true) else c
    fun toShared(c: Int) = if (space.p3) Gamut.convert(c, false) else c
    private fun applySpace(s: Space) {
        if (s.p3 != space.p3) { val f = { c: Int -> Gamut.convert(c, s.p3) }; color = f(color); second = f(second); previousColor = f(previousColor); history = history.map(f); usedColor = 0 }
        val reload = s.cmyk && (!space.cmyk || s.icc != space.icc || press == null); space = s
        if (!s.cmyk) { press = null; engine.setPress(null) }
        else if (reload) viewModelScope.launch {
            val r = withContext(Dispatchers.Default) { runCatching { profiles.press(s.icc) }.recoverCatching { profiles.press("").also { _ -> withContext(Dispatchers.Main) { message = tr("Profilo di stampa non trovato: uso quello incluso") } } } }
            r.onSuccess { if (space == s) { press = it; engine.setPress(it) } }.onFailure { message = tr("Profilo di stampa non leggibile: %1", it.message) } }
    }
    fun importProfile(uri: Uri, done: (String) -> Unit) = viewModelScope.launch { withContext(Dispatchers.IO) { runCatching { profiles.add(bytes(uri)) } }.onSuccess(done).onFailure { message = it.message ?: tr("Profilo non leggibile") } }

    fun clearHistory() { history = emptyList(); settings.history = history }
    /** Un colore preso da un pannello e trascinato verso la tela: dov'è e qual è. */
    var tintDrag by mutableStateOf<Pair<V, Int>?>(null)
    /** Quale riquadro dello schermo occupa il pannello dei colori: lì il colore non cade sulla tela. */
    var colorArea = floatArrayOf(0f, 0f, 0f, 0f)
    /** Fermandosi sulla tela con un colore in mano si riempie subito: qui è dove, e da lì trascinando di lato cambia la soglia. */
    var tintHeld by mutableStateOf<V?>(null); private set
    private var tintJob: Job? = null; private var tintStill = V(0f, 0f); private var tintStart = V(0f, 0f); private var tintFrom = 0f
    /** Su uno schermo stretto il pannello coprirebbe la tela: mentre si trascina un colore non si vede, e conta solo quanto ci si è allontanati. */
    var tintSees by mutableStateOf(false)
    private fun overPanel(at: V) = colorShown && if (tintSees) (at - tintStart).len < 56 * px else colorArea.let { r -> at.x in r[0]..r[2] && at.y in r[1]..r[3] }
    /** Il colore [c] è arrivato in [at]. */
    fun tintMove(at: V, c: Int) { tintHeld?.let { h -> val t = (tintFrom + (at.x - h.x) / screen.first * 1.2f).coerceIn(0f, 1f); if (filling && t != prefs.fillTolerance) fillTolerance(t); return }
        if (tintDrag == null) tintStart = at
        if (tintDrag == null || (at - tintStill).len > 8 * px) { tintStill = at; tintJob?.cancel(); tintJob = viewModelScope.launch { delay((prefs.holdWait * 1000).toLong()); hold(c) } }; tintDrag = at to c }
    private fun hold(c: Int) { val (at, _) = tintDrag ?: return; if (overPanel(at)) return; pour(at, c, true); if (filling) { tintHeld = at; tintFrom = prefs.fillTolerance; tintDrag = null; haptic() } }
    private fun pour(at: V, c: Int, held: Boolean) { if (!onCanvas(at)) return; if (!onMaterial) chooseColor(c); fillDrop(at, held) }
    fun tintDrop() { tintJob?.cancel(); if (tintHeld != null) { tintHeld = null; panel = null; return }; val (at, c) = tintDrag ?: return; tintDrag = null; if (!overPanel(at)) pour(at, c, false) }
    /** Lasciato a metà strada. */
    fun tintCancel() { tintJob?.cancel(); tintDrag = null; if (tintHeld != null) { tintHeld = null; panel = null } }
    fun chooseColor(c: Int) { color = c or (255 shl 24); settings.color = toShared(color) }
    fun colorName(c: Int) = com.enricomika.prodraw.io.Tints.name(toShared(c))
    /** Come scegliere un colore, ma dicendone il nome a chi lo ha chiesto. */
    fun tellTint(c: Int) { chooseTint(c); tell(c) }
    private fun tell(c: Int) { if (prefs.tellColor) message = colorName(c) }
    fun swapColor() { val p = previousColor; previousColor = color; chooseColor(p) }
    /** La tavolozza che si vede anche nelle altre schede del colore. */
    val palette get() = palettes.firstOrNull { it.main }
    /** Sceglie la tavolozza al posto [i], o la toglie se era già lei. */
    fun choosePalette(i: Int) = updatePalettes(palettes.mapIndexed { k, p -> p.copy(main = k == i && !p.main) })
    fun movePalette(from: Int, before: Int) = updatePalettes(Palette.shift(palettes, from, before))
    fun movePalettes(from: Set<Int>, before: Int) = updatePalettes(Palette.shift(palettes, from, before))
    fun copyPalette(i: Int) { val p = palettes[i]; val names = palettes.map { it.name }.toSet(); var n = tr("%1 copia", shown(p.name)); var k = 2; while (n in names) n = tr("%1 copia %2", shown(p.name), k++); updatePalettes(palettes.toMutableList().apply { add(i + 1, p.copy(name = n, main = false)) }) }
    /** Porta un colore dentro la stessa tavolozza o in un'altra. */
    fun moveSwatch(from: Int, i: Int, to: Int, before: Int) { val c = palettes[from].colors.getOrNull(i) ?: return; if (from != to && c in palettes[to].colors) message = tr("“%1” aveva già questo colore", shown(palettes[to].name))
        updatePalettes(Palette.carry(palettes, from, i, to, before)) }
    fun updatePalettes(p: List<Palette>) { palettes = p; settings.palettes = p }
    private fun useColor() { if (usedColor == color) return; if (usedColor != 0) previousColor = usedColor; usedColor = color; history = (listOf(color) + history.filter { it != color }).take(10); settings.history = history.map(::toShared) }

    fun pickAt(s: V, c: V) { loupe = Loupe(s, loupe?.color ?: color, loupe?.ink)
        if (pickInk) engine.inkAt(c.x, c.y, reach(10), prefs.pickLayer) { f -> found = f; if (loupe != null) loupe = Loupe(s, f?.ink?.color ?: color, f?.ink) }
        else engine.pick(c.x, c.y, prefs.pickLayer) { if (loupe != null || picking) loupe = Loupe(s, it) } }
    private var found: Engine.Found? = null
    /** Quanti pixel della tela stanno in [dp] sullo schermo: di quanto si può sbagliare mira. */
    private fun reach(dp: Int) = (dp * px / (if (solid) 1f else view.scale)).toInt().coerceIn(1, 60)
    /** Un pennello lo si prende quando il motore ha risposto: chi tocca e basta non aspetta la lente. */
    fun pickEnd() { if (pickInk) { loupe = null; picking = false; engine.whenIdle { viewModelScope.launch { takeInk(found); found = null } }; return }
        loupe?.let { if (onMaterial) setFinish((it.color shr 16 and 255) / 255f, (it.color shr 8 and 255) / 255f) else { chooseColor(it.color); tell(it.color) } }; loupe = null; picking = false }
    fun pickCancel() { loupe = null; if (!picking) inkOnce = false }
    /** Dal colore al pennello e viceversa, anche con la lente aperta. */
    fun pickWhat(ink: Boolean) { inkOnce = false; prefs = prefs.copy(pickInk = ink); loupe?.let { pickAt(it.at, view.toCanvas(it.at.x, it.at.y)) } }
    /** Riprende pennello, misura, opacità e colore di un tratto. */
    private fun takeInk(f: Engine.Found?) { if (f == null) { message = tr("Qui non c'è nessun tratto"); return }; val k = f.ink; if (k == null) { message = tr("Non so con che pennello è fatto: lo ricordo solo per i tratti dati dalla versione 0.21 in poi"); return }
        if (onMaterial) setFinish((k.color shr 16 and 255) / 255f, (k.color shr 8 and 255) / 255f) else chooseColor(k.color)
        if (library.none { it.id == k.brush.id }) { val b = bin.firstOrNull { it.brush.id == k.brush.id }?.brush ?: k.brush.takeIf { b -> b.files.all { File(a.filesDir, it.removePrefix("file:")).exists() } }?.let { if (it.shelf.isEmpty() || it.shelf in shelves) it else it.copy(shelf = "") }
            if (b == null) { message = tr("Il pennello “%1” non c'è più: ho ripreso il colore", k.brush.title); return }; if (bin.any { it.brush.id == b.id }) restore(listOf(b)) else saveBrush(b) }
        if (editNow != null) editing = null; if (panel == Panel.STUDIO) panel = null; if (tool != Tool.BRUSH) { if (mode != Mode.DRAW && !painting) leaveMode(); tool = Tool.BRUSH }
        val b = brushOf(k.brush.id); setCfg(Tool.BRUSH, ToolCfg(b.id, cfg.size, k.opacity)); val real = diameter() / brushWidth.coerceAtLeast(.01f); brushWidth = k.size / real.coerceAtLeast(.001f)
        val same = b.look == k.brush.look; message = tr("%1 · %2 px · %3%", b.title, if (k.size < 10f) num("%.1f", k.size) else Math.round(k.size), Math.round(b.alpha(k.opacity) * 100)) + if (same) "" else tr(" · da allora l'hai ritoccato"); haptic() }
    /** Dal colore dell'immagine a quello del livello attivo e viceversa, anche con la lente aperta. */
    fun pickFrom(layer: Boolean) { prefs = prefs.copy(pickLayer = layer); loupe?.let { pickAt(it.at, view.toCanvas(it.at.x, it.at.y)) } }

    /** Il prossimo tocco sulla tela sceglie il livello. */
    var finding by mutableStateOf(false)
    var layerChoice by mutableStateOf<LayerChoice?>(null)
    fun findLayer(s: V) { finding = false; val c = view.toCanvas(s.x, s.y); aim(c.x, c.y); engine.layersAt(c.x, c.y, (10 * px / view.scale).toInt().coerceIn(1, 60)) { l -> if (l.isEmpty()) message = tr("Qui non c'è nessun livello") else if (l.size == 1) takeLayer(l[0]) else layerChoice = LayerChoice(s, l) } }
    fun takeLayer(id: Int) { layerChoice = null; val l = engine.state.value.doc?.layers?.firstOrNull { it.id == id } ?: return; picked = emptySet(); engine.touch { d -> if (d.activeId == id || d.layers.none { it.id == id }) d else d.copy(activeId = id, editMask = false) }; message = l.name }
    fun reselect() { if (mode != Mode.SELECT) leaveMode(); engine.reselect { message = if (it) tr("Selezione ripresa") else tr("Non c'è una selezione da riprendere") } }

    private fun onCanvas(s: V): Boolean { val c = view.toCanvas(s.x, s.y); val d = engine.state.value.doc ?: return false; return if (solid) onModel(s) else c.x >= 0 && c.y >= 0 && c.x < d.w && c.y < d.h }
    /** [held]: il dito che ha portato il colore è ancora giù; il pannello da cui viene resta, perché il gesto non si interrompa. */
    fun fillDrop(s: V, held: Boolean = false) { val c = view.toCanvas(s.x, s.y); val d = engine.state.value.doc ?: return; if (!onCanvas(s)) return; leaveMode(); val on = aim(c.x, c.y) ?: d; if (blocked(on = on)) return; if (!on.active.material) useColor(); if (!held) panel = null; filling = true; engine.fillStart(c.x, c.y, inkOf(on), prefs.fillTolerance) }
    fun fillTolerance(t: Float) { prefs = prefs.copy(fillTolerance = t); engine.fillUpdate(t) }
    fun fillEnd(ok: Boolean) { if (filling) { filling = false; engine.fillEnd(ok) } }

    // ricolora: ogni tocco dà il colore attuale alla zona toccata
    /** Cambia tutte le zone di quel colore, invece della sola zona toccata. */
    var recolorAll by mutableStateOf(false)
    private var recoloring = false
    fun startRecolor() { if (mode == Mode.RECOLOR) { leaveMode(); return }; leaveMode(); panel = null; if (!blocked()) mode = Mode.RECOLOR }
    private fun recolorAt(c: V) { val d = aim(c.x, c.y) ?: return; if (blocked(on = d)) return; if (!d.active.material) useColor(); recoloring = true; engine.fillStart(c.x, c.y, inkOf(d), prefs.fillTolerance, recolorAll, own = true) }
    private fun recolorEnd(ok: Boolean) { if (recoloring) { recoloring = false; engine.fillEnd(ok) } }

    // ---- vista ----
    fun resized(w: Int, h: Int, ix: Float, iy: Float) { val first = screen.first <= 1; val ch = screen != w to h; screen = w to h; inset = ix to iy; if (first || ch) fitView() }
    fun moveView(v: View2D) { flat = v; engine.setView(v.inverse(), v.scale) }
    private var docSize = 1 to 1
    fun fitView() { if (solid) { look(Cam(light = cam.light)); return }; val d = engine.state.value.doc; if (openId != null) fit(d?.w ?: docSize.first, d?.h ?: docSize.second) }
    private fun fit(w: Int, h: Int) { moveView(View2D.fit(w, h, screen.first, screen.second, inset.first, inset.second)) }
    /** Vicino a un angolo retto la vista si raddrizza da sola. */
    fun snapRotation() { if (solid || mode == Mode.CROP) return; val q = (PI / 2).toFloat(); val t = Math.round(view.rot / q) * q; if (abs(view.rot - t) in 1e-4f..0.07f) { val c = V(screen.first / 2f, screen.second / 2f); moveView(view.gesture(c, c, 1f, t - view.rot)) } }

    fun zoom(k: Float, at: V = V(screen.first / 2f, screen.second / 2f)) = if (solid) turn(at, at, k, false) else moveView(flat.gesture(at, at, k, 0f))
    fun pan(d: V) = if (solid) turn(V(0f, 0f), d, 1f, !camPan) else moveView(flat.gesture(V(0f, 0f), d, 1f, 0f))
    /** Barra spaziatrice premuta: si sposta la tela invece di disegnare. */
    var panning = false
    /** Cosa fa un dito sulla tela, quando lo si è scelto dalla pillola dei comandi a un dito. */
    var nav by mutableStateOf(Nav.DRAW); private set
    fun navigate(n: Nav) { nav = if (n == nav) Nav.DRAW else n; navRay = null }
    /** Il dito che ingrandisce: una linea lo unisce al centro. */
    var navRay by mutableStateOf<V?>(null)
    /** Un dito che si allontana dal centro ingrandisce, avvicinandosi riduce; girandogli attorno gira anche la tela. */
    fun reel(from: V, to: V, turn: Float) { val c = middle; val least = min(screen.first, screen.second) * .06f; val k = max(least, (to - c).len) / max(least, (from - c).len); navRay = to; if (solid) zoom(k) else moveView(view.gesture(c, c, k, turn)) }
    val middle get() = V(screen.first / 2f, screen.second / 2f)
    var fingerSpot by mutableStateOf(settings.fingerSpot); private set
    fun fingerAt(p: Pair<Float, Float>) { fingerSpot = p; settings.fingerSpot = p }

    // ---- modello 3D ----
    private var mesh: Mesh? = null
    var hasModel by mutableStateOf(false); private set
    /** Vero mentre si guarda il modello, falso con la texture in piano. */
    var solid by mutableStateOf(false); private set
    var cam by mutableStateOf(Cam()); private set
    /** Con le dita si sposta il modello invece di girarlo. */
    var camPan by mutableStateOf(false)
    fun look(c: Cam) { if (mode == Mode.SHAPE || !hasModel) return; drawn = null; hover = null; cam = c; if (solid) engine.setCam(c) }
    /** Un dito o due sul modello: lo gira (o lo sposta) e lo ingrandisce tenendo fermo il punto tra le dita. */
    fun turn(from: V, to: V, k: Float, orbit: Boolean = !camPan) { val m = min(screen.first, screen.second).toFloat(); val c = cam; val z = (c.zoom * k).coerceIn(.2f, 20f); val r = z / c.zoom; val d = to - from
        val fx = (to.x - screen.first / 2f) / m; val fy = (to.y - screen.second / 2f) / m; val px = c.px + if (orbit) 0f else d.x / m; val py = c.py + if (orbit) 0f else d.y / m
        look(c.copy(yaw = c.yaw + if (orbit) d.x / m * PI.toFloat() else 0f, pitch = (c.pitch + if (orbit) d.y / m * PI.toFloat() else 0f).coerceIn(-(PI / 2).toFloat(), (PI / 2).toFloat()), zoom = z, px = if (r == 1f) px else fx - (fx - px) * r, py = if (r == 1f) py else fy - (fy - py) * r)) }
    /** Il modello nella posa in cui si vede adesso. */
    private var shown: Mesh? = null
    private fun strike(x: Float, y: Float, hidden: Set<Int> = engine.state.value.doc?.veils.orEmpty()) = shown?.let { cam.strike(it, x, y, screen.first, screen.second, hidden = hidden) }
    /** Si dipinge sulla parte scelta anche dove un'altra la copre. */
    var through by mutableStateOf(false); private set
    fun paintThrough(on: Boolean) { leaveMode(); through = on; engine.through = on }
    fun onModel(s: V) = strike(s.x, s.y) != null
    fun showSolid(on: Boolean) { if (!hasModel || on == solid) return; leaveMode(); drawn = null; hover = null; solid = on; engine.setCam(if (on) cam else null) }
    /** Le guide si tracciano sulla texture. */
    private fun needFlat() { if (solid) { showSolid(false); message = tr("Le guide si preparano sulla texture in piano") } }
    /** Misure della superficie su cui si lavora: la tela, o lo schermo se si guarda il modello. */
    fun desk(): Pair<Int, Int> = if (solid) screen else engine.state.value.doc?.let { it.w to it.h } ?: docSize

    // ---- parti del modello ----
    /** I nomi delle parti; vuoto se il modello ne ha una sola. */
    val parts: List<String> get() = mesh?.pieces?.takeIf { it.size > 1 }?.map { it.name }.orEmpty()
    fun pickPart(k: Int) { leaveMode(); drawn = null; engine.touch { it.aimed(k) }; engine.seal() }
    fun veilPart(k: Int, on: Boolean) { leaveMode(); engine.edit { it.updatePart(k) { p -> p.copy(veiled = on) } } }
    /** Resta in vista solo la parte [k]; se è già sola tornano tutte. */
    fun soloPart(k: Int) { leaveMode(); engine.edit { d -> val alone = d.sheets.withIndex().all { it.value.veiled == (it.index != k) }; var o = d; for (i in d.sheets.indices) o = o.updatePart(i) { p -> p.copy(veiled = !alone && i != k) }; o } }
    /** La parte [k], pronta a ricevere la stessa cosa che si stava dipingendo: colore o materiale. */
    private fun Doc.aimed(k: Int): Doc { if (k == part || rest.getOrNull(k) == null) return this; val m = active.material; val n = turned(k); if (n.active.material == m) return n
        n.layers.lastOrNull { it.material == m && n.shown(it) && !it.locked }?.let { return n.copy(activeId = it.id, editMask = false) }
        val id = n.nextId(); return n.copy(layers = n.layers + Layer(id, if (m) tr("Materiale") else tr("Livello %1", n.layers.size + 1), arrayOfNulls(n.tileCount), material = m), activeId = id, editMask = false) }
    /** Passa alla parte che sta sotto il punto toccato. Una selezione o una modifica in corso tengono ferma quella attuale. */
    private fun aim(x: Float, y: Float): Doc? { val d = engine.state.value.doc ?: return null; if (!solid || d.rest.isEmpty() || d.selection != null || mode != Mode.DRAW && mode != Mode.SELECT && mode != Mode.RECOLOR) return d
        if (through && strike(x, y, d.unseen(true)) != null) return d
        val k = strike(x, y)?.first ?: return d; if (k == d.part) return d; engine.touch { it.aimed(k) }; engine.seal(); return d.aimed(k) }

    // ---- luci, ambiente e movimento del modello ----
    val scene get() = engine.state.value.doc?.scene ?: Scene()
    fun changeScene(key: String? = null, f: (Scene) -> Scene) { lights(); engine.edit(key) { d -> d.copy(scene = f(d.scene)) } }
    /** Come [changeScene], per ciò che non cambia l'aspetto: non si annulla. */
    fun changeMotion(f: (Scene) -> Scene) = engine.touch { d -> d.copy(scene = f(d.scene)) }
    val takes get() = mesh?.rig?.takes.orEmpty()
    var moving by mutableStateOf(false); private set
    /** A che punto è il movimento, in secondi. */
    var moment by mutableStateOf(0f); private set
    private var moveJob: Job? = null; private var home: Cam? = null
    /** Quanto dura un giro completo del movimento. */
    fun span(s: Scene = scene): Float = if (s.move != Move.NONE || takes.getOrNull(s.take) == null) s.seconds else takes[s.take].seconds / s.speed
    private fun poseOf(s: Scene, t: Float): Mesh? = mesh?.let { m -> val k = takes.getOrNull(s.take); if (k == null) m else m.posed(s.take, wrap(t * s.speed, k.seconds)) }
    private fun pose(m: Mesh?) { if (m != null && m !== shown) { shown = m; engine.setPose(m) } }
    fun playModel() { if (moving) { stop(true); return }; val s0 = scene; if (!s0.moving) { panel = Panel.MOVE; return }; leaveMode(); showSolid(true); drawn = null; moving = true; val was = moment; home = cam
        moveJob = viewModelScope.launch { val t0 = android.os.SystemClock.uptimeMillis(); while (true) { val s = scene; if (!s.moving) break; val t = was + (android.os.SystemClock.uptimeMillis() - t0) / 1000f; moment = wrap(t, span(s)); val m = withContext(Dispatchers.Default) { poseOf(s, t) }; pose(m); cam = s.move.of(home!!, moment / span(s), s.amount); engine.setCam(cam); delay(16) }; stop(true) } }
    /** Il movimento si ferma dov'è: ci si può dipingere sopra. Con [back] la vista torna quella di prima. */
    private fun rest(back: Boolean) { if (!moving) return; moveJob?.cancel(); moveJob = null; moving = false; if (back) home?.let { cam = it; if (solid) engine.setCam(it) }; home = null }
    /** Ferma il modello nell'istante [t] della sua animazione. */
    fun seek(t: Float) { rest(true); moment = t; pose(poseOf(scene, t)) }
    /** Il modello torna com'era nel file. */
    fun restPose() { rest(true); moment = 0f; pose(mesh) }

    // ---- materiali del modello ----
    /** Metallo e ruvidità con cui si dipinge, da 0 a 1. */
    var metal by mutableStateOf(1f); private set
    var rough by mutableStateOf(.25f); private set
    /** Le pennellate di colore lasciano anche il materiale. */
    var bothPaint by mutableStateOf(false); private set
    private fun finishCode() = (255 shl 24) or ((metal * 255 + .5f).toInt() shl 16) or ((rough * 255 + .5f).toInt() shl 8)
    fun setFinish(m: Float, r: Float) { metal = m.coerceIn(0f, 1f); rough = r.coerceIn(0f, 1f); engine.finishPaint = if (bothPaint && hasModel) finishCode() else null }
    fun chooseBoth(on: Boolean) { bothPaint = on; setFinish(metal, rough); if (on) lights() }
    /** Il livello attivo contiene materiale, non colori. */
    val onMaterial get() = engine.state.value.doc?.active?.material == true
    /** Ciò che lasciano pennello e riempimento sul livello attivo. */
    val ink get() = inkOf(engine.state.value.doc)
    private fun inkOf(d: Doc?) = if (d?.active?.material == true) finishCode() else color
    /** Il materiale si vede solo con le luci accese. */
    private fun lights() { if (solid && cam.light == 0) look(cam.copy(light = 1)) }
    /** Passa a dipingere il materiale: sul livello che c'è già, o su uno nuovo. */
    fun paintMaterial(on: Boolean) { leaveMode(); val d = engine.state.value.doc ?: return; lights()
        val l = d.layers.lastOrNull { it.material == on && d.shown(it) && !it.locked }; if (l != null) engine.touch { it.copy(activeId = l.id, editMask = false) } else if (on) engine.addMaterial() else engine.addLayer() }
    fun wholeFinish(m: Float, r: Float) { lights(); engine.edit("finish") { it.copy(metal = m, rough = r) } }

    // ---- realtà aumentata ----
    var openAr: () -> Unit = {}
    fun startAr() { val m = mesh ?: return; leaveMode(); panel = null; busy = tr("Preparo il modello…")
        engine.whenIdle { val d = engine.state.value.doc; if (d != null) { val out = ArrayList<ArSheet>(); engine.renderSheets { k, b, s -> val o = d.sheets[k]; out += ArSheet(b, Finish(o.metal, o.rough, s), !o.veiled); if (out.size == d.sheets.size) viewModelScope.launch { busy = null; ArScene.now = ArScene(m, out, d.scene); openAr() } } } } }
    private fun keepsShape(): Boolean { if (hasModel) message = tr("La tela è la texture di un modello: non si può ritagliare né girare"); return !hasModel }

    fun createModel(s: Solids) { busy = tr("Preparo il modello…"); viewModelScope.launch { val side = min(2048, engine.maxTexture); newModel(s.mesh(), Doc.blank(side, side, bg = 0xFFF3F1EC.toInt()), s.label, null) } }
    private suspend fun newModel(m: Mesh, d: Doc, name: String, note: String?) { val id = store.newId(stackOpen ?: ""); val r = withContext(Dispatchers.IO) { runCatching { Models.save(m, store.model(id)) } }; busy = null
        r.onSuccess { openDoc(id, d, Guide(cx = d.w / 2f, cy = d.h / 2f), name, true, model = m); if (note != null) message = note }.onFailure { message = it.message ?: tr("Modello non salvato") } }
    private suspend fun importModel(b: ByteArray, name: String) { val side = min(2048, engine.maxTexture); val pick = choose(withContext(Dispatchers.IO) { Models.variants(b) }); if (pick == null) { busy = null; return }
        val r = withContext(Dispatchers.IO) { runCatching { Models.read(name, b, side, pick).let { it to modelDoc(it.skins, it.mesh.rig != null) } }.recoverCatching { if (it is OutOfMemoryError) error(tr("Modello troppo grande per la memoria")) else throw it } }
        r.onSuccess { (x, d) -> val n = x.mesh.pieces.size; val t = x.mesh.rig?.takes?.size ?: 0
            newModel(x.mesh, d, name.substringBeforeLast('.').take(60).ifBlank { tr("Modello") }, tr("Modello di %1 triangoli", x.mesh.triangles) + (if (n > 1) tr(" in %1 parti", n) else "") + (if (t == 1) tr(", con un'animazione") else if (t > 1) tr(", con %1 animazioni", t) else "") + if (x.notes.isEmpty()) "" else ": " + x.notes.joinToString("; ")) }
            .onFailure { busy = null; message = tr("Modello non leggibile: %1", it.message) } }
    /** Il disegno di un modello: una tela per ogni parte, con i suoi colori e il suo materiale. I livelli hanno numeri diversi in ogni parte. */
    private fun modelDoc(skins: List<Skin>, moves: Boolean): Doc { val docs = skins.mapIndexed { k, s -> val n = k * PART; val base = Doc.blank(s.side, s.side, bg = 0xFFF3F1EC.toInt()); fun own(p: Bitmap, id: Int, name: String) = Export.fromBitmap(p, false).layers[0].copy(id = n + id, name = name).also { p.recycle() }
            val top = base.layers[0].copy(id = n + 1); val paint = s.paint()?.let { own(it, 1, tr("Colori del modello")) }; val f = s.finish(); val mat = f.map?.let { own(it, 3, tr("Materiale del modello")).copy(material = true) }
            base.copy(layers = listOfNotNull(paint, if (paint == null) top else top.copy(id = n + 2, name = tr("Livello 2")), mat), activeId = if (paint == null) n + 1 else n + 2, metal = f.metal, rough = f.rough) }
        val sc = Scene(take = if (moves) 0 else -1); return docs[0].copy(scene = sc, rest = if (docs.size == 1) emptyList() else docs.mapIndexed { k, d -> if (k == 0) null else d }) }
    /** Domanda aperta sulle varianti di un modello, con le risposte scelte finora. */
    class Ask(val list: List<Variants>, val done: (Map<String, String>?) -> Unit)
    var ask by mutableStateOf<Ask?>(null); private set
    private suspend fun choose(l: List<Variants>): Map<String, String>? { if (l.isEmpty()) return emptyMap(); val was = busy; busy = null; val q = kotlinx.coroutines.CompletableDeferred<Map<String, String>?>(); ask = Ask(l) { ask = null; q.complete(it) }; return q.await().also { busy = was } }

    private fun exportModel(f: Format, share: (File, Format) -> Unit) { val m = mesh ?: return; leaveMode(); panel = null; busy = tr("Preparo %1…", f.label); fun end(r: Result<File>) { viewModelScope.launch { busy = null; r.onSuccess { share(it, f) }.onFailure { message = tr("Esportazione non riuscita: %1", it.message) } } }
        fun png(b: Bitmap) = java.io.ByteArrayOutputStream().also { o -> val s = if (Export.isWide(b)) Bitmap.createBitmap(b.width, b.height, Bitmap.Config.ARGB_8888).also { android.graphics.Canvas(it).drawBitmap(b, 0f, 0f, null) } else b; s.compress(Bitmap.CompressFormat.PNG, 100, o) }.toByteArray()
        engine.whenIdle { if (f == Format.VIEW) { val k = 2160f / max(screen.first, screen.second); engine.picture((screen.first * k).toInt(), (screen.second * k).toInt(), cam) { b -> io.execute { end(runCatching { outFile(f.ext).apply { writeBytes(png(b ?: error(tr("vista non disponibile")))) } }) } } }
            else { val d = engine.state.value.doc!!; val n = d.sheets.size; val out = arrayOfNulls<Models.Sheet>(n); engine.renderSheets { k, b, s -> io.execute { runCatching { out[k] = Models.Sheet(png(b), Finish(d.sheets[k].metal, d.sheets[k].rough, s)); b.recycle(); if (n > 1) progress(tr("Preparo %1… %2/%3", f.label, k + 1, n)) }.onFailure { if (k == n - 1) return@execute end(Result.failure(it)) }
                if (k == n - 1) end(runCatching { val all = out.map { checkNotNull(it) { tr("memoria insufficiente") } }; outFile(f.ext, if (f == Format.TEXTURES) " texture" else "").also { o -> o.outputStream().buffered().use { when (f) { Format.GLB -> Models.writeGlb(m, all, title, it); Format.USDZ -> Models.writeUsdz(m, all, title, it); Format.TEXTURES -> Models.writeTextures(m, all, title, it); else -> Models.writeObj(m, all, title, it) } } } }) } } } } }

    /** Il modello che si muove, come video o immagine animata. */
    private fun exportReel(f: Format, share: (File, Format) -> Unit) { val s = scene; if (!s.moving) { message = tr("Prima scegli come si muove il modello"); panel = Panel.MOVE; return }; stop(); leaveMode(); panel = null; busy = tr("Preparo %1…", f.label); val c = cam; val end = shown
        engine.whenIdle { io.execute { val r = runCatching { val fps = if (f == Format.MP4 || f == Format.WEBM) 30 else 20; val sec = span(s).coerceIn(.1f, 60f); val n = Math.round(sec * fps).coerceAtLeast(2); val big = min(motionSide, if (f == Format.GIF) 720 else 1920); val k = big.toFloat() / max(screen.first, screen.second); val w = (screen.first * k).toInt() / 2 * 2; val h = (screen.second * k).toInt() / 2 * 2; val back = f == Format.MP4 || f != Format.WEBM && s.backdrop
                val file = outFile(f.ext); val o = when (f) { Format.MP4 -> Mp4(file, fps, filmQuality, prefs.hevc); Format.WEBM -> com.enricomika.prodraw.io.WebM(file, fps); Format.GIF -> gif(file, fps, true); Format.APNG -> Apng(file.outputStream().buffered(), n, fps, true); else -> FrameZip(file.outputStream().buffered()) }
                o.use { for (i in 0 until n) { if (i % 5 == 0) progress(tr("Preparo %1… %2%", f.label, i * 100 / n)); val t = sec * i / n; val q = java.util.concurrent.CompletableFuture<Bitmap?>(); engine.reel(poseOf(s, t)!!, w, h, s.move.of(c, t / sec, s.amount), back) { q.complete(it) }; val b = checkNotNull(q.get(60, java.util.concurrent.TimeUnit.SECONDS)) { tr("immagine non riuscita") }; o.add(b, 1); b.recycle() }; o.finish(); heavier(o) }; file }
            engine.reelEnd(end); viewModelScope.launch { busy = null; r.onSuccess { share(it, f) }.onFailure { message = tr("Esportazione non riuscita: %1", it.message) } } } } }

    // ---- azioni assegnabili ----
    var gestures by mutableStateOf(settings.gestures); private set
    fun assign(g: Gesture, a: Act) { gestures = gestures + (g to a); settings.gestures = gestures }
    fun resetGestures() { gestures = Gesture.entries.associateWith { it.def }; settings.gestures = gestures }
    var quicks by mutableStateOf(settings.quicks); private set
    var quickNow by mutableStateOf(settings.quickNow.coerceIn(0, quicks.size - 1)); private set
    /** Le voci del menu rapido in uso. */
    val quick get() = quicks[quickNow].acts
    fun assignQuick(i: Int, a: Act) = keepQuick(quicks[quickNow].let { q -> q.copy(acts = q.acts.mapIndexed { k, v -> if (k == i) a else v }) })
    fun renameQuick(n: String) = keepQuick(quicks[quickNow].copy(name = n))
    private fun keepQuick(q: Quick) { quicks = quicks.mapIndexed { k, v -> if (k == quickNow) q else v }; settings.quicks = quicks }
    fun chooseQuick(i: Int) { quickNow = i.mod(quicks.size); settings.quickNow = quickNow }
    /** Il menu nuovo parte da quello in uso: di solito cambia solo qualche voce. */
    fun addQuick() { if (quicks.size >= 12) { message = tr("Dodici menu rapidi sono il massimo"); return }; var n = quicks.size + 1; while (quicks.any { it.name == tr("Menu %1", n) }) n++; quicks = quicks + Quick(tr("Menu %1", n), quick); settings.quicks = quicks; chooseQuick(quicks.size - 1) }
    fun dropQuick() { if (quicks.size < 2) return; val i = quickNow; quicks = quicks.filterIndexed { k, _ -> k != i }; settings.quicks = quicks; chooseQuick(i.coerceAtMost(quicks.size - 1)) }
    /** Dove è aperto il menu rapido, sullo schermo. */
    var quickAt by mutableStateOf<V?>(null)

    // ---- pillole: cosa contengono e dove stanno ----
    var decks by mutableStateOf(settings.decks); private set
    var deckNow by mutableStateOf(settings.deckNow.coerceIn(0, decks.size - 1)); private set
    /** Com'erano le disposizioni quando si è cominciato a comporle; nullo se non si sta facendo. */
    var composing by mutableStateOf<Pair<List<Deck>, Int>?>(null); private set
    fun pills(wide: Boolean): Pills = decks[deckNow].pills(wide, prefs.sideRight)
    fun setPills(wide: Boolean, p: Pills?) = keepDeck(decks[deckNow].with(wide, p))
    private fun keepDeck(d: Deck) { decks = decks.mapIndexed { k, v -> if (k == deckNow) d else v }; settings.decks = decks }
    fun chooseDeck(i: Int, say: Boolean = false) { deckNow = i.mod(decks.size); settings.deckNow = deckNow; if (say) message = if (decks.size > 1) tr("Pillole: %1", decks[deckNow].name) else tr("C'è una disposizione sola: aggiungine altre componendo le pillole") }
    fun renameDeck(n: String) = keepDeck(decks[deckNow].copy(name = n))
    /** Aggiunge una disposizione e ci passa. Senza [kind] parte da una copia di quella di adesso. */
    fun addDeck(kind: Deck.Kind?) { if (decks.size >= Deck.MOST) { message = tr("%1 disposizioni sono il massimo", Deck.MOST); return }; val want = kind?.label ?: tr("%1 copia", decks[deckNow].name); var n = want; var k = 2; while (decks.any { it.name == n }) n = "$want ${k++}"
        decks = decks + (if (kind == null) decks[deckNow].copy(name = n) else Deck.of(n, kind, prefs.sideRight)); settings.decks = decks; chooseDeck(decks.size - 1) }
    fun dropDeck() { if (decks.size < 2) return; val i = deckNow; decks = decks.filterIndexed { k, _ -> k != i }; settings.decks = decks; chooseDeck(i.coerceAtMost(decks.size - 1)) }
    fun compose() { if (openId == null || composing != null) return; leaveMode(); picking = false; finding = false; fullscreen = false; panel = null; quickAt = null; message = null; composing = decks to deckNow }
    /** Ogni spostamento vale subito: qui si chiude, oppure si torna a com'era. */
    fun composed(keep: Boolean) { composing?.let { (d, i) -> if (!keep) { decks = d; settings.decks = d; chooseDeck(i) } }; composing = null }
    /** La barra laterale dall'altra parte, in tutte le disposizioni. */
    fun sideTo(right: Boolean) { if (right == prefs.sideRight) return; prefs = prefs.copy(sideRight = right); decks = decks.map { it.flipped() }; settings.decks = decks }
    /** Un pennello preferito dalla sua pillola: si dipinge con quello, da qualunque strumento si arrivi. */
    fun takeOwn(b: Brush) { if (tool != Tool.BRUSH || mode != Mode.DRAW && !painting) switchTool(Tool.BRUSH); panel = null; if (cfg.brush != b.id) chooseBrush(b) }
    private var lastBrush: String? = null

    /** [direct]: il gesto è un tocco sulla tela, e [at] il punto che si voleva indicare. */
    fun run(a: Act, at: V? = null, direct: Boolean = false) { if (composing != null) return
        fun toggle(p: Panel) { panel = if (panel == p) null else p }
        when (a) {
            Act.NONE -> {}; Act.QUICK -> { panel = null; quickAt = if (quickAt == null) at ?: V(screen.first / 2f, screen.second / 2f) else null }
            Act.UNDO -> undo(); Act.REDO -> redo(); Act.PICK -> picking = !picking; Act.PICK_BRUSH -> { val on = !picking; picking = on; inkOnce = on }; Act.VERSIONS -> { leaveMode(); toggle(Panel.VERSIONS) }; Act.SWAP_COLOR -> swapColor()
            Act.ERASER -> { val t = if (tool == Tool.ERASER) Tool.BRUSH else Tool.ERASER; if (painting) tool = t else { leaveMode(); tool = t; panel = null } }
            Act.LAST_BRUSH -> recent.firstOrNull { it != cfg.brush && library.any { b -> b.id == it } }?.let { chooseBrush(brushOf(it)); message = brush.title }
            Act.BRUSHES -> toggle(Panel.BRUSHES); Act.COLORS -> toggleColor(); Act.LAYERS -> toggle(Panel.LAYERS)
            Act.NEW_LAYER -> { leaveMode(); engine.addLayer() }; Act.DUPLICATE -> { leaveMode(); engine.touch { d -> d }; engine.state.value.doc?.let { engine.duplicateLayer(it.activeId) } }
            Act.MERGE_DOWN -> { leaveMode(); engine.state.value.doc?.let { if (it.below(it.activeId) == null) message = tr("Sotto non c'è nessun livello") else engine.mergeDown(it.activeId) } }
            Act.ALPHA_LOCK -> { leaveMode(); engine.edit { d -> message(if (d.active.alphaLock) tr("Alfa sbloccato") else tr("Alfa bloccato")); d.update(d.activeId) { it.copy(alphaLock = !it.alphaLock) } } }
            Act.CLEAR -> engine.clearLayer(); Act.CLIPBOARD -> showClipboard(); Act.COPY -> { engine.copy(false); message = tr("Copiato") }; Act.CUT -> engine.copy(true); Act.PASTE -> { leaveMode(); engine.paste() }
            Act.SELECT -> startSelect(); Act.DESELECT -> engine.selectNone(); Act.RESELECT -> reselect(); Act.FIND_LAYER -> { leaveMode(); panel = null; picking = false; if (direct && at != null) findLayer(at) else finding = !finding } Act.TRANSFORM -> startTransform(); Act.FIT -> fitView(); Act.MIRROR -> if (keepsShape()) { leaveMode(); engine.flipCanvas(true) }
            Act.FULLSCREEN -> fullscreen = !fullscreen; Act.REFERENCE -> showReference(!reference); Act.SAVE -> save { message = tr("Salvato") }; Act.RECOLOR -> startRecolor(); Act.PHOTO -> { panel = null; takePhoto(false) }; Act.NEXT_DECK -> chooseDeck(deckNow + 1, true); Act.COMPOSE -> compose()
            Act.NEXT_QUICK -> { chooseQuick(quickNow + 1); panel = null; quickAt = at ?: V(screen.first / 2f, screen.second / 2f) }
        }
    }
    private fun message(s: String) { viewModelScope.launch { message = s } }
    /** Il video leggero non è riuscito: meglio saperlo, visto che pesa il doppio. */
    private fun heavier(w: Any) { if (w is Mp4 && prefs.hevc && !w.light) message(tr("Questo dispositivo non arriva a questa misura in HEVC: il video è in H.264")) }

    /** Chiude ciò che è aperto, una cosa alla volta. Falso se non c'era niente da chiudere. */
    fun back(leave: Boolean): Boolean { when {
        lapseOpen -> lapseOpen = false; composing != null -> composed(true); quickAt != null -> quickAt = null; panel == Panel.STUDIO -> endStudio(false); panel != null -> shutPanel(); fullscreen -> fullscreen = false; filling -> fillEnd(false); layerChoice != null -> layerChoice = null; finding -> finding = false; picking -> picking = false
        mode == Mode.TRANSFORM -> endTransform(false); mode == Mode.FILTER -> endFilter(false); mode == Mode.CROP -> endCrop(false); mode == Mode.SHAPE -> endShape(false); mode == Mode.COMPARE -> { endCompare(); panel = Panel.VERSIONS }; mode != Mode.DRAW -> leaveMode(); leave -> close(); else -> return false }; return true }
    fun confirm() { if (mode == Mode.CROP) endCrop(true) else if (mode != Mode.DRAW || filling) leaveMode() }

    /** Vero (e lo dice) se tra i livelli su cui si sta per lavorare ce n'è uno bloccato. */
    private fun blocked(ids: Collection<Int> = emptyList(), on: Doc? = engine.state.value.doc): Boolean { val d = on ?: return true
        val l = d.roots(ids).flatMap { it.leaves() }.ifEmpty { listOf(d.active) }.firstOrNull { it.locked } ?: return false; message = Engine.lockedText(l); return true }

    fun saveSelection() { val n = (engine.state.value.doc?.saved?.maxOfOrNull { it.id } ?: 0) + 1; engine.saveSelection(tr("Selezione %1", n)); message = tr("Selezione salvata") }

    // ---- statistiche ----
    var stats by mutableStateOf(Stats()); private set
    private var lastTouch = 0L
    /** Il tempo conta solo mentre si lavora: le pause oltre il minuto non valgono. */
    fun worked(stroke: Boolean) { val now = android.os.SystemClock.elapsedRealtime(); val dt = now - lastTouch; lastTouch = now; stats = stats.copy(strokes = stats.strokes + if (stroke) 1 else 0, ms = stats.ms + if (dt in 1..60_000) dt else 0) }
    suspend fun diskSize() = withContext(Dispatchers.IO) { openId?.let { runCatching { store.size(it) }.getOrNull() } ?: 0L }

    // ---- finestra di riferimento ----
    var reference by mutableStateOf(false); private set
    var refImage by mutableStateOf<Bitmap?>(null); private set
    var refCanvas by mutableStateOf<Bitmap?>(null); private set
    /** Vero: mostra tutta la tela; falso: l'immagine scelta. */
    var refLive by mutableStateOf(true); private set
    private var refJob: Job? = null
    fun showReference(on: Boolean) { reference = on; refreshReference() }
    fun chooseReference(live: Boolean) { refLive = live; refreshReference() }
    private fun refreshReference() { if (!reference || !refLive || openId == null) return; refJob?.cancel(); refJob = viewModelScope.launch { delay(220); engine.thumbnail(1024, true) { b -> viewModelScope.launch { refCanvas = b } } } }
    fun importReference(uri: Uri) { val id = openId ?: return; viewModelScope.launch {
        val b = withContext(Dispatchers.IO) { runCatching { decode(uri, 2048).let { if (it.config == Bitmap.Config.ARGB_8888) it else it.copy(Bitmap.Config.ARGB_8888, false) }.also { b -> val f = store.reference(id); f.parentFile?.mkdirs(); f.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 92, it) } } }.getOrNull() }
        if (b == null) message = tr("Immagine non leggibile") else if (openId == id) { refImage = b; refLive = false; reference = true } } }
    fun removeReference() { openId?.let { store.reference(it).delete() }; refImage = null; chooseReference(true) }
    fun pickReference(c: Int) = chooseColor(if (refLive) c else fromShared(c))

    // ---- animazione ----
    var playing by mutableStateOf(false); private set
    /** Fotogramma mostrato durante la riproduzione. */
    var playAt by mutableStateOf(-1); private set
    private var playJob: Job? = null
    fun animate(on: Boolean, pages: Boolean = false) { leaveMode(); stop(); engine.touch { d -> d.copy(anim = (d.anim ?: Anim()).copy(on = on, pages = pages)) } }
    fun changeAnim(f: (Anim) -> Anim) { leaveMode(); engine.touch { d -> d.anim?.let { d.copy(anim = f(it)) } ?: d } }
    fun play() { if (playing) { stop(); return }; leaveMode(); val d = engine.state.value.doc?.takeIf { it.animated } ?: return; val seq = d.sequence(); if (seq.size < 2) { message = tr("Servono almeno due fotogrammi visibili"); return }
        playing = true; val a = d.anim!!
        playJob = viewModelScope.launch { val t0 = android.os.SystemClock.uptimeMillis()
            while (true) { val n = (android.os.SystemClock.uptimeMillis() - t0) * a.fps / 1000; if (a.loop == Loop.ONCE && n >= seq.size) break
                val k = seq[(n % seq.size).toInt()]; if (k != playAt) { playAt = k; engine.showFrame(k) }
                delay(((n + 1) * 1000 / a.fps + 1 - (android.os.SystemClock.uptimeMillis() - t0)).coerceAtLeast(1)) }
            playJob = null; stop() } }
    fun stop(back: Boolean = false) { rest(back); playJob?.cancel(); playJob = null; if (playing) { playing = false; playAt = -1; engine.showFrame(-1) } }
    /** Passa al fotogramma [i]. */
    fun pickFrame(i: Int) { stop(); leaveMode(); engine.touch { d -> val f = d.frames.getOrNull(i); if (f == null || i == d.frameIndex) d else d.copy(activeId = f.leaves().last().id, editMask = false) } }
    fun moveFrame(by: Int) { stop(); leaveMode(); engine.edit { d -> d.movingFrame(by).takeIf { it !== d } } }
    /** Il lavoro lungo in corso si può annullare. */
    var canQuit by mutableStateOf(false); private set
    @Volatile private var quit = false
    /** Il passo già cominciato deve finire: intanto lo si dice. */
    fun quitWork() { if (!canQuit) return; quit = true; canQuit = false; if (busy != null) busy = tr("Interrompo…") }
    private class Quit : RuntimeException()
    private fun checkQuit() { if (quit) throw Quit() }
    private fun longWork(s: String) { quit = false; canQuit = true; busy = s }
    private fun workDone() { quit = false; canQuit = false; busy = null }

    /** Un video da portare nell'animazione: si aspetta che chi disegna dica quale pezzo. */
    class VideoAsk(val uri: Uri, val name: String, val w: Int, val h: Int, val ms: Long, val fps: Float)
    var video by mutableStateOf<VideoAsk?>(null)
    fun askVideo(uri: Uri) { panel = null; busy = tr("Apro il video…"); viewModelScope.launch { val r = withContext(Dispatchers.IO) { runCatching { Film(a, uri).use { VideoAsk(uri, name(uri).substringBeforeLast('.').take(60).ifBlank { tr("Video") }, it.w, it.h, it.ms, it.fps) } } }; busy = null
        r.onSuccess { video = it }.onFailure { message = tr("Video non leggibile") } } }
    /** Vero se i fotogrammi possono andare nel disegno aperto. */
    val videoHere get() = openId != null && !hasModel
    /** Le misure della tela per un video, con il lato lungo di [side] pixel al massimo. */
    fun videoSize(v: VideoAsk, side: Int): Pair<Int, Int> { val k = min(1f, min(side, min(MAX_SIDE, engine.maxTexture)).toFloat() / max(v.w, v.h)); return (v.w * k).toInt().coerceAtLeast(16) to (v.h * k).toInt().coerceAtLeast(16) }
    /** Quanti fotogrammi ci stanno. */
    fun videoRoom(v: VideoAsk, side: Int, here: Boolean): Int { val d = engine.state.value.doc; return if (here && d != null) engine.maxLayers(d.w, d.h, d.depth) - d.layers.size else videoSize(v, side).let { engine.maxLayers(it.first, it.second, 8) } }

    /** Prende dal video [v] i fotogrammi tra [from] e [to] secondi. Con [here] entrano dopo il fotogramma attivo, altrimenti nasce un disegno. */
    fun importVideo(v: VideoAsk, from: Float, to: Float, fps: Int, side: Int, here: Boolean) { video = null; stop(); leaveMode(); longWork(tr("Prendo i fotogrammi…")); val into = if (here) engine.state.value.doc else null
        val (w, h) = into?.let { it.w to it.h } ?: videoSize(v, side); val space = into?.space ?: Space.SRGB; val depth = into?.depth ?: 8; val times = Film.times(from, to, fps, videoRoom(v, side, here).coerceAtLeast(1))
        viewModelScope.launch { val r = withContext(Dispatchers.IO) { runCatching { val swap = Swap(File(a.cacheDir, "importo"), chunk = Long.MAX_VALUE); val out = arrayOfNulls<Array<com.enricomika.prodraw.engine.Tile?>>(times.size); val ready = java.util.concurrent.atomic.AtomicInteger()
            // Mentre il video va avanti, altri thread preparano i livelli: mai più di quattro in attesa, o finirebbe la memoria.
            val pool = java.util.concurrent.Executors.newFixedThreadPool(3); val gate = java.util.concurrent.Semaphore(4); val wrong = java.util.concurrent.atomic.AtomicReference<Throwable?>()
            try { Film(a, v.uri).use { film -> film.frames(times, w, h) { i, b -> checkQuit(); wrong.get()?.let { throw it }; gate.acquire(); pool.execute { try { out[i] = Export.placed(b, w, h, space, depth).also { l -> l.forEach { it?.spill(swap) } }; progress(tr("Prendo i fotogrammi… %1/%2", ready.incrementAndGet(), times.size)) } catch (e: Throwable) { wrong.set(e) } finally { gate.release() } } } } } finally { pool.shutdown(); pool.awaitTermination(60, java.util.concurrent.TimeUnit.SECONDS) }
            checkQuit(); wrong.get()?.let { throw it }
            out.filterNotNull().also { check(it.isNotEmpty()) { tr("nessun fotogramma leggibile") } } } }; workDone()
            r.onSuccess { l -> if (into != null) { if (openId != null) engine.addFrames(l, tr("Video")) { it.copy(on = true, pages = false) } }
                else openDoc(store.newId(stackOpen ?: ""), Doc(w, h, l.mapIndexed { i, t -> Layer(i + 1, tr("Video %1", i + 1), t) }, 1, anim = Anim(fps = fps, onion = 0)), Guide(cx = w / 2f, cy = h / 2f), v.name, true); message = tr("%1 fotogrammi importati", l.size) }
                .onFailure { if (it !is Quit) message = tr("Video non importato: %1", it.message) } } }

    /** Un file che si può leggere saltando avanti e indietro: da una cartella in rete serve una copia, che sparisce da sola. */
    private fun seekable(uri: Uri): android.os.ParcelFileDescriptor { val p = a.contentResolver.openFileDescriptor(uri, "r") ?: error(tr("file non disponibile")); if (p.statSize > 0 && runCatching { android.system.Os.lseek(p.fileDescriptor, 0, android.system.OsConstants.SEEK_SET) }.isSuccess) return p; p.close()
        val t = File.createTempFile("importo", ".pdf", a.cacheDir); try { a.contentResolver.openInputStream(uri)!!.use { i -> t.outputStream().use { i.copyTo(it) } }; return android.os.ParcelFileDescriptor.open(t, android.os.ParcelFileDescriptor.MODE_READ_ONLY) } finally { t.delete() } }
    /** Un PDF diventa un quaderno: ogni pagina un livello. Con [here] le pagine si aggiungono dopo quella attiva. */
    fun importPdf(uri: Uri, here: Boolean = false) { stop(); leaveMode(); panel = null; longWork(tr("Leggo il PDF…")); val into = if (here) engine.state.value.doc else null
        viewModelScope.launch { val r = withContext(Dispatchers.IO) { runCatching { Booklet(seekable(uri)).use { b -> val side = min(MAX_SIDE, engine.maxTexture)
            val (dpi, w, h) = into?.let { Triple(it.dpi, it.w, it.h) } ?: Booklet.fit(b.count, b.size.first, b.size.second, side) { x, y -> engine.maxLayers(x, y, 8) }
            val n = min(b.count, if (into != null) engine.maxLayers(w, h, into.depth) - into.layers.size else engine.maxLayers(w, h, 8)); check(n > 0) { tr("hai raggiunto il numero massimo di livelli") }; val swap = Swap(File(a.cacheDir, "importo"), chunk = Long.MAX_VALUE)
            val l = List(n) { i -> checkQuit(); progress(tr("Leggo il PDF… %1/%2", i + 1, n)); val x = b.page(i, w, h); Export.placed(x, w, h, into?.space ?: Space.SRGB, into?.depth ?: 8).also { t -> t.forEach { it?.spill(swap) }; x.recycle() } }
            Triple(l, b.count, Doc(w, h, l.mapIndexed { i, t -> Layer(i + 1, tr("Pagina %1", i + 1), t) }, 1, dpi = dpi, anim = Anim(pages = true).takeIf { n > 1 })) } } }; workDone()
            r.onSuccess { (l, all, d) -> if (into != null) { if (openId != null) engine.addFrames(l, tr("Pagina")) { it.copy(on = true, pages = true) } } else openDoc(store.newId(stackOpen ?: ""), d, Guide(cx = d.w / 2f, cy = d.h / 2f), name(uri).substringBeforeLast('.').take(60).ifBlank { "PDF" }, true)
                message = if (l.size < all) tr("Il dispositivo ne regge %1: ho importato le prime %2 pagine su %3", l.size, l.size, all) else if (l.size == 1) tr("Una pagina importata") else tr("%1 pagine importate", l.size) }.onFailure { if (it !is Quit) message = tr("PDF non importato: %1", it.message) } } }

    /** Tutte le pagine visibili, in un PDF o in un archivio di immagini. */
    private fun exportPages(f: Format, share: (File, Format) -> Unit) { stop(); leaveMode(); panel = null; longWork(tr("Preparo le pagine…"))
        engine.whenIdle { val d = engine.state.value.doc?.public() ?: return@whenIdle; io.execute {
            val r = runCatching { val seq = d.pageList(); check(seq.isNotEmpty()) { tr("nessuna pagina visibile") }; val file = outFile(f.ext); file.outputStream().buffered().use { o -> val book = if (f == Format.PDF) com.enricomika.prodraw.io.Print.Book(o, if (d.space.cmyk) profiles.press(d.space.icc) else null, d.space.p3, d.dpi, stats.author, prefs.pdf) else null; val zip = if (book == null) FrameZip(o, "pagina") else null
                seq.forEachIndexed { i, k -> checkQuit(); progress(tr("Preparo le pagine… %1/%2", i + 1, seq.size)); val q = java.util.concurrent.CompletableFuture<Bitmap?>(); engine.renderFrame(k, max(d.w, d.h), true) { b -> q.complete(b) }
                    val b = checkNotNull(q.get(60, java.util.concurrent.TimeUnit.SECONDS)) { tr("pagina %1 non riuscita", i + 1) }; book?.page(b); zip?.add(b, 1); b.recycle() }
                book?.finish(); zip?.finish() }; file }
            viewModelScope.launch { workDone(); r.onSuccess { share(it, f) }.onFailure { if (it !is Quit) message = tr("Esportazione non riuscita: %1", it.message) } } } } }

    /** Lato massimo di ciò che si muove quando lo si esporta. */
    var motionSide by mutableStateOf(1080)
    var filmQuality by mutableStateOf(com.enricomika.prodraw.io.FilmQuality.GOOD)

    private fun outFile(ext: String, tail: String = "") = File(exportDir(), title.replace(Regex("[^\\p{L}\\p{N} _-]"), "").trim().ifEmpty { tr("disegno") } + tail + "." + ext)
    private fun progress(s: String) = viewModelScope.launch { if (busy != null && !quit) busy = s }

    private fun gif(f: File, fps: Int, again: Boolean) = Gif(f.outputStream().buffered(), fps, again, prefs.dither, if (prefs.gifShared) File.createTempFile("gif", null, a.cacheDir) else null, Math.round(prefs.gifAlpha * 255).coerceIn(1, 255))
    private fun exportMotion(f: Format, share: (File, Format) -> Unit) { stop(); leaveMode(); panel = null; busy = tr("Preparo %1…", f.label)
        engine.whenIdle { val d = engine.state.value.doc ?: return@whenIdle; io.execute {
            val r = runCatching { val a = d.anim!!; val seq = d.sequence(); check(seq.isNotEmpty()) { tr("nessun fotogramma visibile") }
                val runs = ArrayList<IntArray>(); for (k in seq) if (runs.isNotEmpty() && runs.last()[0] == k) runs.last()[1]++ else runs += intArrayOf(k, 1)
                val file = outFile(f.ext); val again = a.loop != Loop.ONCE
                val w = when (f) { Format.MP4 -> Mp4(file, a.fps, filmQuality, prefs.hevc); Format.WEBM -> com.enricomika.prodraw.io.WebM(file, a.fps); Format.GIF -> gif(file, a.fps, again); Format.APNG -> Apng(file.outputStream().buffered(), runs.size, a.fps, again); else -> FrameZip(file.outputStream().buffered()) }
                w.use { runs.forEachIndexed { i, (k, n) -> progress(tr("Preparo %1… %2/%3", f.label, i + 1, runs.size))
                    val q = java.util.concurrent.CompletableFuture<Bitmap?>(); engine.renderFrame(k, if (f == Format.MP4 || f == Format.WEBM) min(motionSide, 3840) else motionSide, f != Format.WEBM) { b -> q.complete(b) }
                    val b = checkNotNull(q.get(60, java.util.concurrent.TimeUnit.SECONDS)) { tr("fotogramma non riuscito") }
                    val s = if (f == Format.MP4 && !d.backgroundVisible) Bitmap.createBitmap(b.width, b.height, Bitmap.Config.ARGB_8888).also { o -> android.graphics.Canvas(o).apply { drawColor(-1); drawBitmap(b, 0f, 0f, null) } } else b
                    w.add(s, n); if (s !== b) s.recycle(); b.recycle() }; w.finish(); heavier(w) }; file }
            viewModelScope.launch { busy = null; r.onSuccess { share(it, f) }.onFailure { message = tr("Esportazione non riuscita: %1", it.message) } } } } }

    // ---- time-lapse ----
    private fun startLapse() { val id = openId ?: return; engine.record(if (prefs.lapse) Lapse(store.lapse(id), lapseQuality) else null) }
    /** Quanto è fitta la registrazione di questo disegno: la sua, o quella delle preferenze. */
    val lapseQuality get() = com.enricomika.prodraw.io.LapseQuality.entries.firstOrNull { it.name == stats.lapse } ?: prefs.lapseQuality
    fun chooseLapse(q: com.enricomika.prodraw.io.LapseQuality) { if (q == lapseQuality && stats.lapse.isNotEmpty()) return; stats = stats.copy(lapse = q.name); startLapse() }
    /** Aperto il riproduttore del time-lapse. */
    var lapseOpen by mutableStateOf(false)
    suspend fun lapseReader(): LapseReader? { val id = openId ?: return null; return withContext(Dispatchers.IO) { val l = java.util.concurrent.CountDownLatch(1); engine.whenIdle { Lapse.whenWritten { l.countDown() } }; l.await(5, java.util.concurrent.TimeUnit.SECONDS)
        runCatching { LapseReader(store.lapse(id)) }.getOrNull()?.let { if (it.count == 0) { it.close(); null } else it } } }
    fun removeLapse() { val id = openId ?: return; lapseOpen = false; engine.record(null); engine.whenIdle { Lapse.whenWritten { store.lapse(id).delete(); viewModelScope.launch { startLapse(); message = tr("Registrazione eliminata") } } } }
    /** Cosa si vede nel time-lapse di un modello. */
    var lapseLook by mutableStateOf(LapseLook.TURN)
    fun lapseSize(rd: LapseReader) = if (hasModel && lapseLook != LapseLook.FLAT) Lapse.size(screen.first, screen.second, lapseQuality) else rd.size
    /** Il modello che gira fa almeno un giro in otto secondi, anche se i tratti sono pochi. */
    fun lapsePlan(rd: LapseReader, seconds: Int) = LapseReader.plan(rd.count, 30, seconds, if (hasModel && lapseLook == LapseLook.TURN) 8 else 0)
    /** Disegna su [out] lo scatto [k]; [turn] è di quanti giri si è mosso il modello. Aspetta il motore: mai dal thread principale. */
    fun lapseFrame(rd: LapseReader, k: Int, turn: Float, out: Bitmap) { val how = lapseLook; if (!hasModel || how == LapseLook.FLAT) return rd.draw(k, out)
        val c = if (how == LapseLook.SEEN) rd.view(k)?.let { Cam(it[0], it[1], it[2], it[3], it[4], it[5].toInt()) } ?: Cam() else Cam().let { it.copy(yaw = it.yaw + turn * 2 * PI.toFloat(), light = max(1, cam.light)) }
        val q = java.util.concurrent.CompletableFuture<Bitmap?>(); engine.film(rd.frames(k), out.width, out.height, c) { q.complete(it) }; val b = checkNotNull(q.get(60, java.util.concurrent.TimeUnit.SECONDS)) { tr("fotogramma non riuscito") }; android.graphics.Canvas(out).drawBitmap(b, 0f, 0f, null); b.recycle() }
    fun exportLapse(seconds: Int, share: (File, Format) -> Unit) { lapseOpen = false; busy = tr("Preparo il video…"); viewModelScope.launch { val rd = lapseReader(); if (rd == null) { busy = null; message = tr("Non c'è ancora niente di registrato"); return@launch }
        val r = withContext(Dispatchers.IO) { runCatching { val file = outFile("mp4", " time-lapse"); val (w, h) = lapseSize(rd); val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); val plan = lapsePlan(rd, seconds); var last = -1
            Mp4(file, 30, filmQuality, prefs.hevc).use { m -> plan.forEachIndexed { i, k -> if (i % 30 == 0) progress(tr("Preparo il video… %1%", i * 100 / plan.size)); if (k != last || hasModel && lapseLook == LapseLook.TURN) lapseFrame(rd, k, LapseReader.turn(i, plan.size), out); last = k; m.add(out) }; m.finish(); heavier(m) }; file } }
        rd.close(); engine.filmEnd(); busy = null; r.onSuccess { share(it, Format.MP4) }.onFailure { message = tr("Esportazione non riuscita: %1", it.message) } } }

    // ---- livelli in viaggio verso un altro disegno ----
    var carried by mutableStateOf<Clip?>(null); private set
    fun carry(ids: Collection<Int>) { val c = engine.state.value.doc?.clip(ids) ?: return; carried = c; panel = null; picked = emptySet() }
    fun dropCarried(ok: Boolean) { val c = carried ?: return; if (!ok) { carried = null; return }; leaveMode(); engine.insertClip(c) { done -> if (done) { carried = null; message = if (c.layers.size == 1) tr("Livello aggiunto") else tr("%1 livelli aggiunti", c.layers.size) } } }

    // ---- testo ----
    var textId by mutableStateOf<Int?>(null); private set
    var fonts by mutableStateOf(engine.fonts.list()); private set
    fun textOf(d: Doc?) = d?.layers?.firstOrNull { it.id == textId }?.text
    fun startText() { leaveMode(); panel = null; val (dw, dh) = desk(); val c = view.toCanvas(screen.first / 2f, screen.second * .45f)
        val s = TextSpec(tr("Testo"), settings.font.takeIf { f -> fonts.any { it.first == f } } ?: "sans", (min(screen.first, screen.second) / view.scale * .13f).coerceIn(12f, dh * .5f), color, align = 1, view = if (solid) cam.let { listOf(it.yaw, it.pitch, it.zoom, it.px, it.py, dw.toFloat(), dh.toFloat()) } else null); val b = TextArt.bounds(s, engine.fonts.face(s.font))
        engine.addText(s.copy(m = listOf(1f, 0f, 0f, 1f, c.x.coerceIn(0f, dw.toFloat()), (c.y - b.height() / 2).coerceIn(0f, max(0f, dh - b.height()))))) { id -> if (id != null) { textId = id; panel = Panel.TEXT } } }
    fun editText(id: Int) { leaveMode(); if (blocked(listOf(id))) return
        // Un testo appoggiato sul modello si ritocca da dove lo si era scritto.
        engine.state.value.doc?.layers?.firstOrNull { it.id == id }?.text?.view?.let { v -> showSolid(true); look(Cam(v[0], v[1], v[2], v[3], v[4], cam.light)) }; textId = id; panel = Panel.TEXT }
    fun setText(s: TextSpec) { val id = textId ?: return; if (s.font != settings.font) settings.font = s.font; textQueue.incrementAndGet(); engine.setText(id, s); engine.whenIdle { textQueue.decrementAndGet() } }
    private val textQueue = java.util.concurrent.atomic.AtomicInteger()
    /** Il motore sta ancora disegnando ciò che si è scritto: il testo nel documento è vecchio. */
    val textLate get() = textQueue.get() > 0
    /** Cambia allineamento o verso di scrittura senza spostare il testo sulla tela: l'angolo in alto a sinistra resta dov'era. */
    fun relaid(s: TextSpec, n: TextSpec): TextSpec { val f = engine.fonts.face(s.font); val a = TextArt.bounds(s, f); val b = TextArt.bounds(n, f); val dx = a.left - b.left; val dy = a.top - b.top; return n.copy(m = s.m.toMutableList().also { it[4] += it[0] * dx + it[2] * dy; it[5] += it[1] * dx + it[3] * dy }) }
    fun textDone() { val id = textId ?: return; textId = null; engine.edit { d -> if (d.layers.firstOrNull { it.id == id }?.text?.text?.isBlank() == true) d.without(listOf(id)) else null }; engine.seal() }
    fun importFont(uri: Uri, done: (String) -> Unit) = viewModelScope.launch { withContext(Dispatchers.IO) { runCatching { engine.fonts.add(bytes(uri), name(uri)) } }.onSuccess { fonts = engine.fonts.list(); done(it) }.onFailure { message = it.message ?: tr("Carattere non leggibile") } }
    fun removeFont(id: String) { engine.fonts.remove(id); fonts = engine.fonts.list() }

    // ---- ritocco delle forme ----
    /** Ultima forma disegnata: finché non si fa altro la si può riaprire. */
    var drawn by mutableStateOf<Drawn?>(null)
    /** Figura in ritocco. */
    var shape by mutableStateOf<Shape?>(null); private set
    private var shapeWas: Drawn? = null
    fun shapePoints(s: Shape, p: Float) = s.outline().mapIndexed { i, v -> Pt(v.x, v.y, p, t = i * 4L) }
    fun startShape() { val w = drawn ?: return; drawn = null; panel = null; engine.strokeReopen { ok -> if (ok) { shapeWas = w; mode = Mode.SHAPE; reshape(w.shape) } else message = tr("La forma non si può più ritoccare") } }
    fun reshape(s: Shape) { shape = s; engine.strokeReplace(shapePoints(s, shapeWas?.pressure ?: .6f)) }
    fun endShape(ok: Boolean) { if (mode != Mode.SHAPE) return; val w = shapeWas ?: return; if (!ok) reshape(w.shape); val s = shape ?: w.shape; mode = Mode.DRAW; engine.strokeCommit(); shape = null; shapeWas = null; drawn = Drawn(s, w.pressure) }

    // ---- tratto ----
    fun penSeen() { if (!prefs.penSeen) prefs = prefs.copy(penSeen = true) }
    fun diameter(t: Tool = tool, on: Doc? = engine.state.value.doc) = (if (t == tool) brush.diameter(cfg.size) else tools.getValue(t).let { brushOf(it.brush).diameter(it.size) }).let { d -> val k = zoomScale(on); if (k == 1f) d else max(d * k, min(d, 1f)) } * inkScale(on)
    /** Larghezza del pennello in uso, come se la vista non contasse. */
    var brushWidth: Float get() = brush.diameter(cfg.size); set(d) = setCfg(tool, cfg.copy(size = brush.sizeFor(d)))
    /** Con la dimensione legata allo schermo il pennello è quello di sempre a tela intera, e si stringe ingrandendo la vista. */
    private fun zoomScale(d: Doc?): Float = if (!prefs.screenSize || d == null) 1f else (if (solid) 1f / cam.zoom else View2D.fit(d.w, d.h, screen.first, screen.second, inset.first, inset.second).scale / view.scale).coerceAtMost(2f)
    /** Sul modello un pennello copre, in media, gli stessi pixel di texture che coprirebbe in piano. */
    private fun inkScale(d: Doc? = engine.state.value.doc): Float { val m = mesh; return if (!solid || m == null || d == null) 1f else m.spread(d.part) / d.w * cam.scale(screen.first, screen.second) }
    fun snapper(threshold: Float): Snapper? { val g = engine.guide; return if (!solid && guided && g.type != GuideType.NONE && g.type != GuideType.SYMMETRY) Snapper(g, threshold) else null }
    fun strokeBegin(p: Pt, pen: Boolean, eraser: Boolean) {
        stop()
        fillEnd(true); if (panel != null && panel != Panel.STUDIO) shutPanel(); drawn = null; quickAt = null; worked(false)
        if (cloning) { val c = tools.getValue(Tool.BRUSH); cloneHome = cloneAt; cloneShift = cloneAt - V(p.x, p.y); engine.strokeBegin(Tool.CLONE, brushOf(c.brush), diameter(Tool.BRUSH), brushOf(c.brush).alpha(c.opacity), color, pen, prefs.smooth, p, cloneAt, spin = view.rot); return }
        val t = if (eraser) Tool.ERASER else tool; val c = if (t == tool) cfg else tools.getValue(t); val b = if (t == tool) brush else brushOf(c.brush); val d = aim(p.x, p.y); if (t == Tool.BRUSH && !fxPaint && d?.active?.material != true) useColor(); if (library.any { it.id == c.brush }) useBrush(c.brush)
        engine.strokeBegin(t, b.scaled(diameter(t, d) / b.diameter(c.size).coerceAtLeast(.1f)), diameter(t, d), b.alpha(c.opacity), inkOf(d), pen, prefs.smooth, p, second = if (d?.active?.material == true) inkOf(d) else second, spin = if (solid) 0f else view.rot, ink = if (t == Tool.BRUSH) com.enricomika.prodraw.engine.Ink(inkOf(d), diameter(t, d), c.opacity, bare(b)) else null)
    }
    /** Del pennello, ciò che serve a ritrovarlo: niente foto, firma e punto di ripristino. */
    private fun bare(b: Brush) = lastBare?.takeIf { it.first === b }?.second ?: b.copy(back = null, photo = "", sign = "").also { lastBare = b to it }
    private var lastBare: Pair<Brush, Brush>? = null
    fun undo() { if (prefs.sounds) cue(if (mode == Mode.FILTER || (if (mode == Mode.TRANSFORM) boxUndo else engine.state.value.canUndo)) Cue.TICK else Cue.NO); stop(); drawn = null; if (mode == Mode.TRANSFORM) { boxTravel(true); return }; if (liquidTravel(true)) return; if (mode == Mode.SHAPE || mode == Mode.FILTER && !painting) return; fillEnd(false); engine.undo() }
    fun redo() { if (prefs.sounds) cue(if (mode == Mode.FILTER || (if (mode == Mode.TRANSFORM) boxRedo else engine.state.value.canRedo)) Cue.TICK else Cue.NO); stop(); drawn = null; if (mode == Mode.TRANSFORM) { boxTravel(false); return }; if (liquidTravel(false)) return; if (mode == Mode.SHAPE || mode == Mode.FILTER && !cloning) return; fillEnd(false); engine.redo() }
    fun showClipboard() { if (mode == Mode.DRAW || mode == Mode.SELECT) panel = Panel.CLIPBOARD }

    // clona: il disco segna da dove si copia e segue il tratto
    val cloning get() = mode == Mode.FILTER && filter == Filter.CLONE
    /** Effetto dato a pennellate invece che a tutto il livello. */
    var fxPaint by mutableStateOf(false); private set
    fun chooseFxPaint(on: Boolean) { if (mode != Mode.FILTER || on == fxPaint) return; fxPaint = on; if (on && tool == Tool.SMUDGE) tool = Tool.BRUSH; engine.filterPaint(on) }
    /** Una regolazione in cui i tocchi sulla tela dipingono. */
    val painting get() = cloning || mode == Mode.FILTER && fxPaint
    var cloneAt by mutableStateOf(V(0f, 0f)); private set
    var cloneLock by mutableStateOf(false)
    private var cloneHome = V(0f, 0f); private var cloneShift = V(0f, 0f)
    fun cloneFollow(c: V) { cloneAt = c + cloneShift }
    fun cloneDone(ok: Boolean) { if (!ok || cloneLock) cloneAt = cloneHome
        val (w, h) = desk(); cloneAt = V(cloneAt.x.coerceIn(0f, w.toFloat()), cloneAt.y.coerceIn(0f, h.toFloat())) } // mai fuori portata
    private val px get() = a.resources.displayMetrics.density
    /** Vero se il punto dello schermo prende una maniglia (il disco di Clona, il centro della sfocatura) e non la tela. */
    fun onHandle(s: V) = if (cloning) (view.toScreen(cloneAt) - s).len < 26 * px else filter == Filter.PERSPECTIVE && ((view.toScreen(focus) - s).len < 34 * px || filterMode == 1 && (focusArrow() - s).len < 28 * px)

    // ---- un livello da solo ----
    /** Cosa si vedeva prima di guardare un livello solo, e in quale disegno; [eyesSolo] è ciò che si vede da solo. */
    private var eyesWas: Pair<String?, Map<Int, Boolean>>? = null; private var eyesSolo = emptyMap<Int, Boolean>()
    /** Mostra solo [id]; se si vede già solo lui, torna tutto com'era. */
    fun solo(id: Int) { haptic(); leaveMode(); val d = engine.state.value.doc ?: return; val want = d.lone(id); val now = d.eyes; val was = eyesWas?.takeIf { it.first == openId }?.second
        if (want.any { (k, v) -> now[k] != v }) { if (was == null || now != eyesSolo) eyesWas = openId to now; eyesSolo = d.seeing(want).eyes; engine.edit { it.seeing(want) }; message = tr("Si vede solo “%1”. Tieni premuto l'occhio per rivedere il resto", d.node(id)?.name) }
        else { val back = was ?: now.mapValues { true }; eyesWas = null; if (back.any { (k, v) -> now[k] != null && now[k] != v }) engine.edit { it.seeing(back) }; message = tr("Si vedono gli stessi livelli di prima").takeIf { was != null } ?: tr("Si vedono tutti i livelli") } }

    // ---- livelli scelti insieme (scorrendoli verso destra) ----
    var picked by mutableStateOf<Set<Int>>(emptySet())

    // ---- modalità ----
    /** Conferma e chiude qualunque modalità aperta. */
    fun leaveMode() {
        fillEnd(true)
        when (mode) { Mode.TRANSFORM -> endTransform(true); Mode.FILTER -> endFilter(true); Mode.SHAPE -> endShape(true); Mode.RECOLOR -> { recolorEnd(true); mode = Mode.DRAW }; Mode.CROP -> endCrop(false); Mode.COMPARE -> endCompare(); Mode.SELECT -> { closePolygon(); engine.selectAutoEnd(); mode = Mode.DRAW }; else -> mode = Mode.DRAW }
        picking = false
    }

    // selezione
    var selTool by mutableStateOf(SelTool.FREE)
    var selOp by mutableStateOf(Masks.Op.ADD)
    var selTolerance by mutableStateOf(.15f)
    var draft by mutableStateOf<List<V>>(emptyList()); private set
    private var autoDrag: V? = null
    private var polygon = false

    fun startSelect() { if (mode == Mode.SELECT) { leaveMode(); return }; leaveMode(); panel = null; mode = Mode.SELECT }
    fun chooseSelTool(t: SelTool) { closePolygon(); selTool = t }
    fun closePolygon() { if (draft.size > 2 && polygon) commitDraft(); draft = emptyList(); polygon = false }
    private fun commitDraft() { val p = Path(); draft.forEachIndexed { i, v -> if (i == 0) p.moveTo(v.x, v.y) else p.lineTo(v.x, v.y) }; p.close(); if (solid) V(draft.sumOf { it.x.toDouble() }.toFloat() / draft.size, draft.sumOf { it.y.toDouble() }.toFloat() / draft.size).let { aim(it.x, it.y) }; engine.selectPath(p, selOp); draft = emptyList(); polygon = false }

    // trasformazione
    var box by mutableStateOf<TransformBox?>(null); private set
    var tMode by mutableStateOf(TMode.UNIFORM); private set
    /** Le righe degli allineamenti raggiunti, finché si trascina. */
    var snapLines by mutableStateOf<List<SnapLine>>(emptyList()); private set
    /** Dove sono i contenuti degli altri livelli visibili, a cui agganciarsi. */
    private var others = emptyList<IRect>()
    private fun lookAround(moved: Collection<Int>) { others = emptyList(); val d = engine.state.value.doc ?: return; if (solid) return
        viewModelScope.launch { val r = withContext(Dispatchers.Default) { d.layers.filter { it.id !in moved && !it.material && d.shown(it) }.map { d.extent(it) } }; if (mode == Mode.TRANSFORM || mode == Mode.CROP) others = r } }
    var interp by mutableStateOf(1); private set
    private var grab: ((V) -> Unit)? = null

    fun startTransform(ids: Collection<Int> = picked) {
        if (mode == Mode.TRANSFORM) { endTransform(true); return }
        leaveMode(); panel = null; if (blocked(ids)) return
        engine.transformStart(ids) { i -> if (i == null) message = tr("Non c'è niente da trasformare su questo livello") else desk().let { (w, h) -> begin(TransformBox.of(i.bounds, w, h, TransformBox.hull(i.rims)), ids); still = box } }
    }
    private fun begin(b: TransformBox, ids: Collection<Int> = emptyList()) { box = b; still = null; steps.clear(); stepped(); boxLink = true; frameOnly = false; warpNode = null; mode = Mode.TRANSFORM; engine.state.value.doc?.let { d -> lookAround(d.roots(ids).flatMap { it.leaves() }.map { it.id }.ifEmpty { listOf(d.activeId) }) }; if (tMode == TMode.WARP) tMode = TMode.UNIFORM; push() }
    fun insert(b: Bitmap, name: String) { leaveMode(); panel = null
        engine.insertBitmap(b, name) { i -> val (w, h) = desk(); val room = if (solid) .4f else .9f; if (i != null) { val t = TransformBox.of(i.bounds, b.width, b.height); val k = min(1f, min(w * room / b.width, h * room / b.height)); begin(t.scale(k).let { it.move(V(w / 2f, h / 2f) - it.center) }) } } }

    // firma e autore
    var signature by mutableStateOf(settings.signature); private set
    fun sign(s: com.enricomika.prodraw.io.Signature?) { signature = s; settings.signature = s }
    var author by mutableStateOf(settings.author); private set
    /** Vale per i disegni nuovi. */
    fun authorIs(s: String) { author = s; settings.author = s }
    /** La tua foto: finisce sui pennelli firmati e nei disegni nuovi. */
    var myPhoto by mutableStateOf(settings.photo); private set
    fun photoIs(n: String) { myPhoto = n; settings.photo = n }
    /** La foto dell'autore del disegno aperto: sta nella sua cartella, quindi lo segue anche nelle copie. */
    var portrait by mutableStateOf<Bitmap?>(null); private set
    fun portrait(n: String) { val id = openId ?: return; viewModelScope.launch { val b = withContext(Dispatchers.IO) { runCatching { val o = store.face(id); if (n.isEmpty()) { o.delete(); null } else { val b = image(n); if (b != null) { o.parentFile?.mkdirs(); File(a.filesDir, n.removePrefix("file:")).copyTo(o, true) }; b } }.getOrNull() }; if (openId == id) portrait = b } }
    /** Contorno da mostrare sotto la penna: 0 nessuno, 1 bianco, 2 nel colore scelto. Il pennello può avere il suo. */
    fun ring(wanted: Boolean): Int = when (brush[com.enricomika.prodraw.brush.P.OUTLINE].toInt()) { 1 -> 0; 2 -> 1; 3 -> 2; else -> if (!wanted) 0 else if (prefs.ringColor) 2 else 1 }
    /** L'autore del disegno aperto. */
    fun credit(s: String) { stats = stats.copy(author = s); scheduleSave() }
    /** La firma in un livello nuovo, del colore attuale: in basso a destra, da spostare dove si vuole. */
    fun insertSignature() { val s = signature ?: return; leaveMode(); panel = null; val (w, h) = desk(); val b = s.draw((min(w, h) * .3f).toInt().coerceIn(120, 1600), color, if (engine.state.value.doc?.space?.p3 == true) Export.P3 else Export.SRGB); val m = min(w, h) * .03f
        engine.insertBitmap(b, tr("Firma")) { i -> if (i != null) { val t = TransformBox.of(i.bounds, b.width, b.height); begin(t.move((if (solid) V(w / 2f, h / 2f) else V(w - m - b.width / 2f, h - m - b.height / 2f)) - t.center))
            // In fondo alla tela finirebbe sotto la barra della trasformazione: la vista sale quanto basta.
            if (!solid) { val over = view.toScreen(V(w / 2f, h.toFloat())).y - (screen.second - 170 * px); if (over > 0) moveView(view.copy(ty = view.ty - over)) } } } }
    fun insertImage(uri: Uri) = viewModelScope.launch { val b = withContext(Dispatchers.IO) { runCatching { decode(uri, engine.maxTexture) }.getOrNull() }; if (b == null) message = tr("Immagine non leggibile") else insert(b, tr("Immagine")) }
    private fun push() { box?.let { engine.transformUpdate(it.mesh(), interp) } }
    private fun shape(f: (TransformBox) -> TransformBox) { box = box?.let(f); push() }
    /** Un passo della trasformazione. Con la stessa [key] più modifiche di fila sono un passo solo. */
    fun edit(key: String? = null, f: (TransformBox) -> TransformBox) { val o = box ?: return; val n = f(o); if (n == o) return; steps.mark(o to tMode, key); stepped(); box = n; push() }

    // I passi della trasformazione aperta: annulla e ripeti valgono per loro finché non si conferma.
    private val steps = com.enricomika.prodraw.input.Steps<Pair<TransformBox, TMode>>()
    private var held: Pair<TransformBox, TMode>? = null
    var boxUndo by mutableStateOf(false); private set
    var boxRedo by mutableStateOf(false); private set
    private fun stepped() { boxUndo = steps.canUndo; boxRedo = steps.canRedo }
    private fun boxTravel(back: Boolean) { val now = (box ?: return) to tMode; grab = null; held = null; snapLines = emptyList(); (if (back) steps.undo(now) else steps.redo(now))?.let { (b, m) -> box = b; tMode = m; if (b.side == 0 || (warpNode ?: 0) >= b.side * b.side) warpNode = null; push() }; stepped() }
    /** Larghezza e altezza cambiano insieme. */
    var boxLink by mutableStateOf(true)
    /** La maniglia gira il riquadro attorno al contenuto, che resta fermo. */
    var frameOnly by mutableStateOf(false)
    /** Il punto della maglia toccato per ultimo. */
    var warpNode by mutableStateOf<Int?>(null); private set
    /** Le caselle con le misure sono aperte: le apre anche un tocco su una maniglia. */
    var boxNumbers by mutableStateOf(false); private var boxHit = false; private var boxMiss = false
    /** Il numero che si sta scrivendo è finito. */
    fun boxTyped() = steps.seal()
    /** Le cifre si scrivono una alla volta: ognuna riparte dal riquadro di prima, senza accumulare arrotondamenti. */
    fun boxSize(w: Float? = null, h: Float? = null) { val key = if (w != null) "w" else "h"; val o = steps.open(key)?.first ?: box ?: return; if (o.width < .01f || o.height < .01f) return
        val k = (w ?: h!!).coerceIn(1f, 30000f) / (if (w != null) o.width else o.height); edit(key) { o.sized(o.width * (if (w != null || boxLink) k else 1f), o.height * (if (h != null || boxLink) k else 1f)) } }
    /** In gradi, in senso orario. */
    fun boxAngle(deg: Float) { val o = steps.open("a")?.first ?: box ?: return; val a = (deg * PI / 180).toFloat(); edit("a") { if (frameOnly) o.framed(a) ?: it else o.rotate(a - o.angle) } }
    /** La cornice si mette dritta come il disegno che contiene. Vero se è cambiata. */
    fun hugBox(): Boolean { val o = box ?: return false; edit { it.hugged() ?: it }; if (box == o) message = tr("La cornice è già aderente al disegno"); return box != o }

    // Due dita in Trasforma: spostano, ingrandiscono e girano il disegno invece della tela.
    private var pinch: TransformBox? = null; private var pinchFrom = V(0f, 0f); private var pinchZoom = 1f; private var pinchTurn = 0f
    /** Comincia, se la preferenza lo vuole e c'è qualcosa da trasformare. */
    fun pinchBox(): Boolean { val b = box; if (mode != Mode.TRANSFORM || !prefs.pinchBox || b == null) return false; steps.seal(); held = b to tMode; pinch = b; pinchZoom = 1f; pinchTurn = 0f; pinchFrom = V(Float.NaN, 0f); return true }
    /** Il centro delle dita va da [from] a [to], sullo schermo; [zoom] e [turn] si sommano a quelli già fatti. */
    fun pinchBoxMove(from: V, to: V, zoom: Float, turn: Float) { val b = pinch ?: return; if (pinchFrom.x.isNaN()) pinchFrom = from; val (w, h) = desk(); val side = max(b.width, b.height).coerceAtLeast(1f)
        pinchZoom = (pinchZoom * zoom).coerceIn(min(1f, 4f / side), max(1f, max(w, h) * 40f / side)); pinchTurn += turn; val c = view.toCanvas(pinchFrom.x, pinchFrom.y); val d = view.toCanvas(to.x, to.y)
        val a = if (prefs.snapTurn) TransformBox.snapAngle(b.angle + pinchTurn) - b.angle else pinchTurn; val n = b.scale(pinchZoom, c).rotate(a, c).move(d - c)
        // Solo spostando si aggancia: mentre si ingrandisce le righe si contenderebbero il disegno.
        val al = if (prefs.snap && pinchZoom in .98f..1.02f && a == 0f) Aligner(w.toFloat(), h.toFloat(), others, prefs.snapReach / view.scale) else null; val s = al?.moved(n) ?: n; shape { s }; snapLines = al?.lines(s).orEmpty() }
    fun pinchBoxEnd(ok: Boolean) { val b = pinch ?: return; pinch = null; snapLines = emptyList(); val h = held; held = null; if (box == null || h == null) return; if (!ok) shape { b } else if (b != box) { steps.mark(h); stepped() } }

    fun straighten() = edit { it.framed(0f) ?: it }
    fun nodeDepth(z: Int) { val i = warpNode ?: return; edit { it.layer(i, z) } }

    fun chooseTMode(m: TMode) { if (m == TMode.WARP) edit { it.startWarp() }; if (m == TMode.UNIFORM) boxLink = true else if (m == TMode.FREE) boxLink = false; tMode = m; warpNode = null; if (m == TMode.WARP || m == TMode.DISTORT) frameOnly = false }
    fun chooseInterp(i: Int) { interp = i; push() }
    /** Il riquadro appena aperto: chiudendo senza averlo cambiato non resta un passo vuoto da annullare. */
    private var still: TransformBox? = null
    fun endTransform(ok: Boolean) { if (mode != Mode.TRANSFORM) return; val moved = still == null || box != still; val t = box?.affine(); val trail = if (ok && moved && !prefs.oneStep) wayBack() else emptyList(); still = null; mode = Mode.DRAW; box = null; grab = null; held = null; steps.clear(); stepped(); snapLines = emptyList(); others = emptyList(); engine.transformEnd(ok && moved, t, trail) }
    /** Le pose per cui è passato il riquadro: diventano passi della cronologia. Salta quelle in cui il disegno non cambiava. */
    private fun wayBack(): List<Engine.Pose> { var last = still ?: return emptyList(); val end = box ?: return emptyList(); val o = ArrayList<TransformBox>()
        for ((b, _) in steps.trail) if (!b.looks(last)) { o += b; last = b }; while (o.isNotEmpty() && o.last().looks(end)) o.removeAt(o.lastIndex)
        return o.map { b -> Engine.Pose(b.affine()) { b.mesh() } } }
    /** Un tocco fuori dal riquadro lo sposta di un pixel da quella parte. Dentro non succede niente. */
    private fun nudge(c: V) { val b = box ?: return; if (b.holds(c)) return; val q = b.warp ?: b.quad; val x = c.x - c.x.coerceIn(q.minOf { it.x }, q.maxOf { it.x }); val y = c.y - c.y.coerceIn(q.minOf { it.y }, q.maxOf { it.y })
        // Accanto a un riquadro inclinato, ma dentro il suo ingombro, conta da che parte del centro si è toccato.
        val d = if (x == 0f && y == 0f) c - b.center else V(x, y); val by = if (abs(d.x) > abs(d.y)) V(if (d.x > 0) 1f else -1f, 0f) else V(0f, if (d.y > 0) 1f else -1f); edit { it.move(by) } }

    private fun grabBox(c: V, s: V): (V) -> Unit {
        val b = box!!; val r = 30 * a.resources.displayMetrics.density; boxHit = false; boxMiss = false
        fun near(p: V, rr: Float = r) = (view.toScreen(p) - s).len < rr
        val top = view.toScreen(b.mid(0)); val out = top - view.toScreen(b.center); val rh = top + out * (HANDLE * a.resources.displayMetrics.density / max(1f, out.len))
        val (w, h) = desk(); fun aligner() = if (prefs.snap && !rushing) Aligner(w.toFloat(), h.toFloat(), others, prefs.snapReach / view.scale) else null
        fun put(n: TransformBox, al: Aligner?) { shape { n }; snapLines = al?.lines(n).orEmpty() }
        if (tMode == TMode.WARP && b.warp != null) { val i = b.warp.indices.minBy { (view.toScreen(b.warp[it]) - s).len }; if (near(b.warp[i])) { warpNode = i; return { p -> shape { b.dragWarp(i, p) } } }; warpNode = null }
        else {
            if ((rh - s).len < r) { boxHit = true; val a0 = (c - b.center).let { kotlin.math.atan2(it.y, it.x) }; return { p -> var d = (p - b.center).let { kotlin.math.atan2(it.y, it.x) } - a0; if (prefs.snapTurn) d = TransformBox.snapAngle(b.angle + d) - b.angle; shape { if (frameOnly) b.framed(b.angle + d) ?: b else b.rotate(d) } } }
            val i = b.quad.indices.minBy { (view.toScreen(b.quad[it]) - s).len }; if (near(b.quad[i])) { boxHit = true; return { p -> val al = aligner(); put(al?.corner(b, i, p, tMode) ?: b.dragCorner(i, p, tMode), al) } }
            for (k in 0..3) if (near(b.mid(k), r * .8f)) return { p -> val al = aligner(); put(al?.side(b, k, p, tMode) ?: b.dragSide(k, p, tMode), al) }
        }
        boxMiss = true; return { p -> val al = aligner(); val n = b.move(p - c); put(al?.moved(n) ?: n, al) }
    }

    // regolazioni
    var filter by mutableStateOf<Filter?>(null); private set
    var knobs by mutableStateOf(FloatArray(0)); private set
    var filterMode by mutableStateOf(0); private set
    var curves by mutableStateOf(identity()); private set
    /** La mappa sfumatura in uso: posto fra ombre e luci, e colore. */
    var gradient by mutableStateOf(gradients[0].stops); private set
    /** Quelle salvate da chi disegna. */
    var myGradients by mutableStateOf(settings.gradients); private set
    fun keepGradient() { var n = myGradients.size + 1; while (myGradients.any { it.name == tr("Mia %1", n) }) n++; myGradients = myGradients + Gradient(tr("Mia %1", n), gradient); settings.gradients = myGradients; message = tr("Sfumatura salvata come “Mia %1”", n) }
    fun dropGradient(g: Gradient) { myGradients = myGradients - g; settings.gradients = myGradients }
    private fun identity() = List(4) { listOf(0f to 0f, 1f to 1f) }

    /** Le ombre e le luci del livello prima delle curve. */
    var histogram by mutableStateOf<com.enricomika.prodraw.engine.Histogram?>(null); private set

    fun startFilter(f: Filter) { if (f == Filter.LIQUIFY && !engine.liquifySupported) { message = tr("Fluidifica richiede una GPU con texture a virgola mobile"); return }
        leaveMode(); panel = null; val d = engine.state.value.doc ?: return; focus = desk().let { (w, h) -> V(w / 2f, h / 2f) }; if (blocked()) return
        if (f == Filter.CLONE) { if (!d.shown(d.active)) { message = tr("Il livello attivo è nascosto"); return }; engine.edit { it.copy(editMask = false).takeIf { _ -> it.editMask } }; filter = f; knobs = FloatArray(0); filterMode = 0; tool = Tool.BRUSH; cloneAt = focus; cloneLock = false; mode = Mode.FILTER; return }
        engine.filterStart(f) { ok -> if (ok) { filter = f; fxPaint = false; liqAmount = 1f; liquid = false; knobs = f.defaults(); filterMode = 0; curves = identity(); mode = Mode.FILTER; histogram = null; if (f == Filter.CURVES) engine.histogram { histogram = it }; runFilter() } } }
    fun knob(i: Int, v: Float) { knobs = knobs.copyOf().also { it[i] = v }; runFilter() }
    fun chooseFilterMode(m: Int) { filterMode = m; runFilter() }
    fun updateCurves(c: List<List<Pair<Float, Float>>>) { curves = c; runFilter() }
    fun chooseGradient(g: List<Pair<Float, Int>>) { gradient = g; runFilter() }
    private fun runFilter() { val f = filter ?: return; val lut = when (f) { Filter.CURVES -> com.enricomika.prodraw.engine.Curve.lut(curves); Filter.GRADIENT -> com.enricomika.prodraw.engine.Curve.gradient(gradient.map { it.first to fromShared(it.second) }); else -> null }; engine.filterUpdate(if (f == Filter.PERSPECTIVE) knobs + floatArrayOf(focus.x, focus.y) else knobs, filterMode, lut) }
    /** Centro della sfocatura prospettica, in pixel della tela (dello schermo, sul modello). */
    var focus by mutableStateOf(V(0f, 0f)); private set
    /** Maniglia che ne indica la direzione, sullo schermo. */
    fun focusArrow(): V { val a = knobs.getOrElse(1) { 0f } + view.rot; return view.toScreen(focus) + V(kotlin.math.cos(a), kotlin.math.sin(a)) * (72 * px) }
    fun endFilter(ok: Boolean) { if (mode != Mode.FILTER) return; glide?.cancel(); mode = Mode.DRAW; val clone = filter == Filter.CLONE; filter = null; fxPaint = false; if (!clone) engine.filterEnd(ok) }

    // guide
    var guide by mutableStateOf(Guide()); private set
    fun updateGuide(g: Guide) { guide = g; engine.setGuide(g); scheduleSave() }
    /** Le guide valgono per il livello su cui si sta disegnando? */
    private val guided get() = guide.assist && engine.state.value.doc?.active?.assist != false
    /** Accende o spegne il tratto assistito; accendendolo vale almeno per il livello attivo. */
    fun assistAll(on: Boolean) { updateGuide(guide.copy(assist = on)); if (on) engine.edit { d -> if (d.active.assist) null else d.update(d.activeId) { it.copy(assist = true) } } }
    /** Per un solo livello. Se era spento per tutti, si accende soltanto su questo. */
    fun assist(l: Layer, on: Boolean) { if (on && !guide.assist) { updateGuide(guide.copy(assist = true)); engine.edit { d -> d.copy(layers = d.layers.map { it.copy(assist = it.id == l.id) }) } } else engine.edit { d -> d.update(l.id) { it.copy(assist = on) } } }
    fun startGuide() { leaveMode(); needFlat(); panel = null; val d = engine.state.value.doc ?: return; if (guide.type == GuideType.NONE) updateGuide(guide.copy(type = GuideType.GRID, cx = d.w / 2f, cy = d.h / 2f)); mode = Mode.GUIDE }
    fun endMode() { mode = Mode.DRAW }

    // ritaglio
    var crop by mutableStateOf(Frame(V(0f, 0f), 1f, 1f)); private set
    /** Larghezza diviso altezza, se il riquadro deve restare in proporzione. */
    var cropRatio by mutableStateOf<Float?>(null); private set
    /** Invece di tagliare, porta tutto il disegno alla misura scritta. */
    var cropScale by mutableStateOf(false); private set
    fun startCrop() { if (!keepsShape()) return; leaveMode(); panel = null; val d = engine.state.value.doc ?: return; crop = whole(d); cropRatio = null; cropHeld = null; cropScale = false; mode = Mode.CROP; lookAround(emptySet())
        // La barra è alta: la tela si fa da parte, perché si possano prendere anche i bordi in basso.
        cropView = view; val bar = min((if (screen.first < 620 * px) 370 else 305) * px, screen.second * .5f).toInt(); moveView(View2D.fit(d.w, d.h, screen.first, screen.second - bar, inset.first, inset.second)) }
    private var cropView = View2D()
    private fun whole(d: Doc) = Frame(V(d.w / 2f, d.h / 2f), d.w.toFloat(), d.h.toFloat())
    fun cropSize(w: Float? = null, h: Float? = null) { val r = cropRatio ?: if (cropScale) crop.ratio else null; crop = crop.copy(w = w ?: if (r != null && h != null) h * r else crop.w, h = h ?: if (r != null && w != null) w / r else crop.h) }
    /** La proporzione bloccata com'era, senza sceglierne una dall'elenco. */
    var cropHeld by mutableStateOf<Float?>(null); private set
    fun holdCrop() { cropHeld = crop.ratio; cropRatio = cropHeld }
    fun shapeCrop(r: Float?) { cropHeld = null; cropRatio = r; if (r != null) crop = crop.shaped(r) }
    /** Il riquadro in piedi se era sdraiato, e viceversa. */
    fun flipCrop() { val d = engine.state.value.doc ?: return; val w = d.w.toFloat(); val h = d.h.toFloat(); val was = crop.fits(w, h); crop = crop.copy(w = crop.h, h = crop.w).let { if (was) it.inside(w, h) else it }; cropRatio = cropRatio?.let { 1 / it }; cropHeld = cropHeld?.let { cropRatio } }
    /** Gira il disegno sotto al riquadro, che sullo schermo resta dritto. */
    fun turnCrop(degrees: Float) { val t = if (abs(degrees) < .05f) 0f else -degrees * (PI / 180).toFloat(); val s = view.toScreen(crop.c); val d = crop.turn - t; crop = crop.copy(turn = t); moveView(view.gesture(s, s, 1f, d)) }
    fun cropInside() { val d = engine.state.value.doc ?: return; crop = crop.inside(d.w.toFloat(), d.h.toFloat()) }
    fun scaleCrop(on: Boolean) { val d = engine.state.value.doc ?: return; if (on) { turnCrop(0f); cropRatio = null; crop = whole(d) }; cropScale = on }
    fun endCrop(ok: Boolean) { if (mode != Mode.CROP) return; val f = crop; val w = Math.round(f.w); val h = Math.round(f.h)
        if (ok && !changeSize(w, h) { if (cropScale) engine.resizeCanvas(w, h) else if (f.turn != 0f) engine.cropCanvas(f.c, w, h, f.turn) else { val l = Math.round(f.c.x - f.w / 2); val t = Math.round(f.c.y - f.h / 2); engine.cropCanvas(IRect(l, t, l + w, t + h)) } }) return
        if (!ok) moveView(cropView); mode = Mode.DRAW; grab = null; snapLines = emptyList(); others = emptyList() }
    fun changeSize(w: Int, h: Int, f: () -> Unit): Boolean { val m = min(engine.maxTexture, MAX_SIDE); val n = engine.state.value.doc?.layers?.size ?: 1
        if (w !in 16..m || h !in 16..m) message = tr("La tela deve essere tra 16 e %1 pixel per lato", m) else if (n > engine.maxLayers(w, h)) message = tr("Troppi livelli per una tela così grande") else { f(); engine.whenIdle { viewModelScope.launch { fitView() } }; return true }; return false }

    // ---- puntatore nelle modalità diverse dal disegno ----
    private var edgeDir = V(1f, 0f); private var edgeOn = false
    private var toolStart = V(0f, 0f); private var toolLast = V(0f, 0f); private var knobStart = 0f; private var toolScreen = V(0f, 0f)

    fun toolDown(c: V, s: V, pen: Boolean) {
        stop(); toolStart = c; toolLast = c; toolScreen = s; panel = null
        when (mode) {
            Mode.SELECT -> when (selTool) {
                SelTool.AUTO -> { autoDrag = s; knobStart = selTolerance; aim(c.x, c.y); engine.selectAuto(c.x, c.y, selTolerance, selOp) }
                SelTool.FREE -> { if (draft.isNotEmpty() && (view.toScreen(draft[0]) - s).len < 24 * a.resources.displayMetrics.density && draft.size > 2) { commitDraft(); grab = {} } else { grab = null; draft = draft + c } }
                else -> draft = listOf(c)
            }
            Mode.TRANSFORM -> { rushing = false; paceAt = android.os.SystemClock.uptimeMillis(); paceFrom = s; steps.seal(); held = box?.let { it to tMode }; grab = grabBox(c, s) }
            Mode.FILTER -> { glide?.cancel(); drift = V(0f, 0f); driftAt = android.os.SystemClock.uptimeMillis(); knobStart = knobs.getOrElse(filter?.main(filterMode) ?: 0) { 0f }; edgeDir = V(1f, 0f); edgeOn = false; if (filter == Filter.LIQUIFY) engine.liquifyMark(); val near = { v: V, r: Float -> (v - s).len < r * px }
                grab = if (cloning) { val o = cloneAt; { p -> cloneAt = o + p - c } }
                    else if (filter == Filter.PERSPECTIVE && filterMode == 1 && near(focusArrow(), 28f)) { p -> knob(1, ((p - focus).let { kotlin.math.atan2(it.y, it.x) } + 2 * PI.toFloat()) % (2 * PI.toFloat())) }
                    else if (filter == Filter.PERSPECTIVE && near(view.toScreen(focus), 34f)) { val o = focus; { p -> focus = o + p - c; runFilter() } } else null }
            Mode.GUIDE -> grab = grabGuide(c, s)
            Mode.COMPARE -> splitFrom = split
            Mode.CROP -> grab = grabCrop(c)
            Mode.RECOLOR -> { knobStart = prefs.fillTolerance; recolorAt(c) }
            Mode.SHAPE -> shape?.let { o -> val n = o.nodes(); val i = n.indices.minBy { (view.toScreen(n[it]) - s).len }; val hit = (view.toScreen(n[i]) - s).len < 32 * px; shapeHit = hit
                grab = if (hit) { p -> reshape(o.moveNode(i, p)) } else { p -> reshape(o.move(p - c)) } }
            else -> {}
        }
    }

    /** Inerzia di Fluidifica: la spinta di un movimento, in pixel per millisecondo, e quando c'è stato. */
    private var drift = V(0f, 0f); private var driftAt = 0L; private var glide: Job? = null
    /** Quanto vale tutto ciò che si è spinto finora; una spinta nuova riparte da intero. */
    var liqAmount by mutableStateOf(1f); private set
    /** Si è già spinto qualcosa. */
    var liquid by mutableStateOf(false); private set
    private fun liquidNow(amount: Float, some: Boolean) { liqAmount = amount; liquid = some }
    private fun liquidTravel(back: Boolean): Boolean { if (mode != Mode.FILTER || filter != Filter.LIQUIFY) return false; glide?.cancel(); engine.liquifyTravel(back, ::liquidNow); return true }
    fun reduceLiquid(v: Float) { glide?.cancel(); liqAmount = v; engine.liquifyAmount(v) }
    fun resetLiquid() { glide?.cancel(); liqAmount = 1f; liquid = false; engine.liquifyReset() }
    private fun push(c: V, v: V) { liqAmount = 1f; liquid = true; engine.liquify(filterMode, c.x, c.y, v.x, v.y, knobs[0], knobs[1], knobs[2]) }
    private fun follow(v: V) { val t = android.os.SystemClock.uptimeMillis(); val dt = t - driftAt; if (dt < 4) return; val now = if (filterMode == 6) v else v * (1f / dt.coerceAtMost(100)); drift = if (dt > 100) now else drift * .5f + now * .5f; driftAt = t }
    /** Alzata la penna il liquido continua per la sua strada, sempre più piano. */
    private fun coast(from: V) { val k = knobs.getOrElse(3) { 0f }; if (k < .01f || android.os.SystemClock.uptimeMillis() - driftAt > 80) return; var v = drift * 16f; if (filterMode != 6 && v.len * view.scale < 1f) return
        glide = viewModelScope.launch { var c = from; var force = 1f; val keep = .72f + .25f * k; while (filter == Filter.LIQUIFY && mode == Mode.FILTER) { delay(16); force *= keep; if (force < .03f || filterMode !in 1..7 && v.len * force * view.scale < .3f) break
            // Senza una velocità propria "Bordo" insiste dov'è.
            val d = if (filterMode == 6) drift else v * force; if (filterMode != 6) c += d; engine.liquify(filterMode, c.x, c.y, d.x, d.y, knobs[0], knobs[1] * (if (filterMode == 0) 1f else force), knobs[2]) } } }

    /** Si trascina troppo in fretta perché l'aggancio trattenga. */
    private var rushing = false; private var paceAt = 0L; private var paceFrom = V(0f, 0f); private var settleJob: Job? = null
    private fun pace(s: V) { settleJob?.cancel(); val now = android.os.SystemClock.uptimeMillis(); val dt = now - paceAt; if (dt < 24) return
        rushing = prefs.snapSpeed < Prefs.SNAP_ALWAYS && (s - paceFrom).len / a.resources.displayMetrics.density * 1000 / dt > prefs.snapSpeed; paceAt = now; paceFrom = s }
    /** Se ci si ferma di colpo non arrivano altri movimenti: l'aggancio torna da solo. */
    private fun settle(c: V, s: V) { settleJob = viewModelScope.launch { kotlinx.coroutines.delay(90); rushing = false; paceAt = android.os.SystemClock.uptimeMillis(); paceFrom = s; if (mode == Mode.TRANSFORM) grab?.invoke(c) } }

    fun toolMove(c: V, s: V) {
        when (mode) {
            Mode.SELECT -> when (selTool) {
                SelTool.AUTO -> autoDrag?.let { d -> if (abs(s.x - d.x) > 12) { selTolerance = (knobStart + (s.x - d.x) / screen.first * 1.2f).coerceIn(0f, 1f); engine.selectAutoUpdate(selTolerance) } }
                SelTool.FREE -> if (grab == null && (view.toScreen(toolLast) - s).len > 2f) { draft = draft + c; toolLast = c }
                SelTool.RECT -> { val o = toolStart; draft = listOf(o, V(c.x, o.y), c, V(o.x, c.y)) }
                SelTool.ELLIPSE -> { val m = (toolStart + c) * .5f; val r = (c - toolStart) * .5f; draft = List(72) { val t = 2 * PI * it / 72; V(m.x + abs(r.x) * kotlin.math.cos(t).toFloat(), m.y + abs(r.y) * kotlin.math.sin(t).toFloat()) } }
            }
            Mode.TRANSFORM -> { pace(s); grab?.invoke(c); if (rushing) settle(c, s) }
            Mode.GUIDE, Mode.CROP -> grab?.invoke(c)
            Mode.COMPARE -> splitAt(splitFrom + (s.x - toolScreen.x) / screen.first)
            Mode.SHAPE -> if ((s - toolScreen).len > 4 * px) grab?.invoke(c)
            Mode.RECOLOR -> if (recoloring && abs(s.x - toolScreen.x) > 12 * px) { val t = (knobStart + (s.x - toolScreen.x) / screen.first).coerceIn(0f, 1f); prefs = prefs.copy(fillTolerance = t); engine.fillUpdate(t) }
            Mode.FILTER -> { val f = filter ?: return; grab?.let { it(c); return }
                if (f == Filter.LIQUIFY) { val d = c - toolLast; if (d.len * view.scale > 1.5f || filterMode in 1..7 && filterMode != 6) { var v = d
                    // La linea di "Bordo" segue il tratto, senza scatti.
                    if (filterMode == 6) { val n = d * (1 / d.len); val o = if (edgeOn) edgeDir * .75f + n * .25f else n; edgeDir = if (o.len < .05f) n else o * (1 / o.len); edgeOn = true; v = edgeDir }
                    push(c, v); follow(v); toolLast = c } }
                else if (f.knobs.isNotEmpty()) { val i = f.main(filterMode); val k = f.knobs[i]; if (abs(s.x - toolScreen.x) > 10) knob(i, (knobStart + (s.x - toolScreen.x) / screen.first * (k.max - k.min)).coerceIn(k.min, k.max)) } }
            else -> {}
        }
    }

    fun toolUp(c: V, s: V, tap: Boolean) { settleJob?.cancel()
        when (mode) {
            Mode.SELECT -> when (selTool) {
                SelTool.AUTO -> { engine.selectAutoEnd(); autoDrag = null }
                // Un tocco aggiunge un vertice del poligono, un trascinamento chiude la forma a mano libera.
                SelTool.FREE -> if (grab == null) { if (tap) polygon = true else if (!polygon) commitDraft() }
                else -> if (draft.size > 2) commitDraft() else draft = emptyList()
            }
            Mode.SHAPE -> if (tap && !shapeHit) endShape(true)
            Mode.RECOLOR -> recolorEnd(true)
            Mode.FILTER -> if (cloning && tap) { cloneLock = !cloneLock; haptic() } else if (filter == Filter.LIQUIFY && !tap && grab == null) coast(c)
            // Un tocco fermo non deve spostare niente, neanche di un pixel.
            Mode.TRANSFORM -> { snapLines = emptyList(); val h = held; held = null; if (tap && boxHit) boxNumbers = true; if (h != null && h.first != box) { if (tap) shape { h.first } else { steps.mark(h); stepped() } }; if (tap && boxMiss) nudge(c) }
            Mode.CROP -> snapLines = emptyList()
            Mode.GUIDE -> if (tap && guide.type == GuideType.PERSPECTIVE && guideHit == null && guide.vps.size < 3) updateGuide(guide.copy(vps = guide.vps + (c.x to c.y)))
            else -> {}
        }
        grab = null
    }

    fun toolCancel() { when (mode) { Mode.SELECT -> { if (polygon) draft = draft.dropLast(1) else draft = emptyList(); engine.selectAutoEnd() }; Mode.RECOLOR -> recolorEnd(false); Mode.FILTER -> if (filter == Filter.LIQUIFY) engine.liquifyCancel(::liquidNow); Mode.TRANSFORM -> { settleJob?.cancel(); held?.let { h -> if (h.first != box) shape { h.first } }; held = null }; else -> {} }; grab = null; snapLines = emptyList() }

    private var shapeHit = false
    private var guideHit: Int? = null
    private fun grabGuide(c: V, s: V): (V) -> Unit {
        val r = 32 * a.resources.displayMetrics.density; val g = guide; guideHit = null
        if (g.type == GuideType.PERSPECTIVE) { val i = g.vps.indices.firstOrNull { (view.toScreen(V(g.vps[it].first, g.vps[it].second)) - s).len < r }; guideHit = i; return { p -> if (i != null) updateGuide(guide.copy(vps = guide.vps.mapIndexed { k, v -> if (k == i) p.x to p.y else v })) } }
        return { p -> updateGuide(guide.copy(cx = g.cx + p.x - c.x, cy = g.cy + p.y - c.y)) }
    }
    private fun grabCrop(c: V): (V) -> Unit { if (cropScale) return {}
        val o = crop; val grip = o.grip(c, 34 * px / view.scale); val (w, h) = desk(); val m = if (prefs.cropSnap) Marks(w.toFloat(), h.toFloat(), others, 12 * px / view.scale) else null
        return { p -> val n = o.drag(grip, c, p, cropRatio != null, m); crop = n; snapLines = m?.touched(n).orEmpty().map { (v, at) -> SnapLine(v, at, 0f, (if (v) h else w).toFloat(), true) } } }

    // ---- file ----
    private val io = Executors.newSingleThreadExecutor()
    private var saveJob: Job? = null
    private var savedRev = 0L
    /** Ciò che è già scritto nel disegno aperto: chi lo apre solo per guardarlo non lo cambia, né qui né per gli altri dispositivi. */
    @Volatile private var kept: List<Any?>? = null

    fun refresh() { viewModelScope.launch { val (l, s) = withContext(Dispatchers.IO) { store.list() to store.stacks() }; artworks = l; stacks = s; listed = true; io.execute { LastWidget.show(a) { l.firstOrNull() } }; if (stackOpen != null && l.none { it.stack == stackOpen }) stackOpen = null } }

    /** Salva a 1,5 s dall'ultima modifica, ma mai oltre 15 s dalla prima non salvata: chi disegna senza pause non perde il lavoro. */
    private fun scheduleSave() {
        val now = android.os.SystemClock.elapsedRealtime(); if (dirtySince == 0L) dirtySince = now
        saveJob?.cancel(); saveJob = viewModelScope.launch { delay((dirtySince + 15_000 - now).coerceIn(0, 1500)); save() }
    }
    private var dirtySince = 0L

    /** Il documento è immutabile: si salva una copia coerente anche mentre si continua a disegnare. */
    fun save(done: () -> Unit = {}) {
        val id = openId ?: return done(); val s = engine.state.value; val d = s.doc ?: return done(); saveJob?.cancel(); dirtySince = 0; val g = guide; val n = title; val st = stats
        val all = listOf(id, d, g, n, st); if (all == kept) { io.execute { viewModelScope.launch { done() } }; return }
        engine.thumbnail(640) { b -> io.execute { runCatching { store.save(id, n, d, g, b, st); savedRev = s.rev; kept = all }.onFailure { viewModelScope.launch { message = tr("Salvataggio non riuscito: %1", it.message) } }; viewModelScope.launch { done() } } }
    }

    /** L'app passa in secondo piano: si salva, e il widget mostra a che punto si è. */
    fun leaving() = save { cloud.soon(); io.execute { LastWidget.show(a) { store.list().firstOrNull() } } }
    /** Dal widget. L'identificativo arriva da fuori: vale solo se è di un disegno che c'è. */
    fun reopen(id: String) { viewModelScope.launch { val up = kotlinx.coroutines.CompletableDeferred<Unit>(); engine.whenIdle { up.complete(Unit) }; up.await(); while (busy != null) delay(150); if (openId == id) return@launch
        if (withContext(Dispatchers.IO) { store.list().none { it.id == id } }) { message = tr("Questo disegno non c'è più"); refresh() } else if (openId == null) open(id) else close { open(id) } } }

    fun create(w: Int, h: Int, dpi: Int, bg: Int, space: Space = Space.SRGB, depth: Int = 8, lapse: com.enricomika.prodraw.io.LapseQuality? = null) = openDoc(store.newId(stackOpen ?: ""), Doc.blank(w, h, dpi, if (space.p3) Gamut.convert(bg, true) else bg, space, if (engine.deepSupported) depth else 8), Guide(cx = w / 2f, cy = h / 2f), tr("Senza titolo"), true, Stats(created = System.currentTimeMillis(), author = settings.author, lapse = lapse?.name.orEmpty()))

    // ---- versioni ----
    var versions by mutableStateOf<List<com.enricomika.prodraw.io.Version>>(emptyList()); private set
    fun readVersions() { val id = openId ?: return; io.execute { val l = runCatching { store.versions(id) }.getOrDefault(emptyList()); viewModelScope.launch { if (openId == id) versions = l } } }
    /** Salva, poi fa [work] sui file del disegno aperto e racconta com'è andata. */
    private fun <T> onFile(work: (String) -> T, done: (T) -> Unit) { val id = openId ?: return; engine.whenIdle { viewModelScope.launch { save { io.execute { val r = runCatching { work(id) }; viewModelScope.launch { if (openId == id) { r.onSuccess(done).onFailure { message = it.message ?: tr("Operazione non riuscita") }; readVersions() } } } } } } }
    /** Mette da parte il disegno com'è adesso. */
    fun keepVersion(name: String) { leaveMode(); onFile({ store.keep(it, name) }) { message = tr("Versione “%1” salvata", name); cloud.soon() } }
    fun nameVersion(v: com.enricomika.prodraw.io.Version, name: String) = onFile({ store.nameVersion(it, v.id, name) }) { cloud.soon() }
    fun dropVersion(v: com.enricomika.prodraw.io.Version) = onFile({ store.dropVersion(it, v.id) }) { message = tr("Versione “%1” eliminata", v.name); cloud.soon() }
    /** Il disegno torna com'era. Se adesso è diverso da tutte le versioni, prima si mette da parte anche questo momento. */
    fun returnTo(v: com.enricomika.prodraw.io.Version) { stop(); leaveMode(); panel = null; drawn = null; busy = tr("Torno a “%1”…", v.name); val was = engine.state.value.doc
        onFile({ runCatching { store.keep(it, tr("Prima di tornare a “%1”", v.name), true); store.loadVersion(it, v.id) } }) { r -> r.onFailure { busy = null; message = tr("Non riesco ad aprire la versione: %1", it.message) }.onSuccess { d -> engine.become(d) { ok -> busy = null; if (!ok) message = tr("Non riesco ad aprire la versione: %1", tr("il disegno è occupato")) else { message = tr("Sei tornato a “%1”: Annulla per ripensarci", v.name); picked = emptySet(); if (d.w != was?.w || d.h != was.h) { docSize = d.w to d.h; if (!solid) fit(d.w, d.h) } } } } } }
    /** Apre la versione come un disegno nuovo; questo resta com'è. */
    fun splitVersion(v: com.enricomika.prodraw.io.Version) { leaveMode(); panel = null; busy = tr("Apro il disegno…"); val n = tr("%1 · %2", title, v.name); onFile({ runCatching { store.split(it, v.id, n) } }) { r -> busy = null; r.onSuccess { id -> close { open(id) } }.onFailure { message = tr("Non riesco ad aprire la versione: %1", it.message) } } }

    /** La versione che si sta confrontando con il disegno di adesso. */
    var comparing by mutableStateOf<com.enricomika.prodraw.io.Version?>(null); private set
    /** Dove sta il cursore, da 0 a 1 dello schermo: a sinistra si vede la versione. */
    var split by mutableStateOf(.5f); private set
    private var splitFrom = .5f; private var wasSolid = false
    fun splitAt(f: Float) { split = f.coerceIn(0f, 1f); engine.split = split }
    fun startCompare(v: com.enricomika.prodraw.io.Version) { stop(); leaveMode(); panel = null; drawn = null; busy = tr("Apro la versione…")
        onFile({ runCatching { store.loadVersion(it, v.id) } }) { r -> r.onFailure { busy = null; message = tr("Non riesco ad aprire la versione: %1", it.message) }.onSuccess { d ->
            val back = solid; if (back) showSolid(false); splitAt(.5f); engine.compare(d) { ok -> busy = null; if (ok && openId != null) { wasSolid = back; comparing = v; mode = Mode.COMPARE } else { engine.compare(null); if (back) showSolid(true); message = tr("Non riesco ad aprire la versione: %1", tr("la memoria della GPU non basta")) } } } } }
    fun endCompare() { if (mode != Mode.COMPARE) return; mode = Mode.DRAW; comparing = null; engine.compare(null); if (wasSolid) { wasSolid = false; showSolid(true) } }

    // ---- cloud ----
    val cloud = (a as App).cloud
    init { viewModelScope.launch { var n = 0; cloud.state.collect { if (it.changes != n) { n = it.changes; if (listed) refresh() } } }; cloud.wake() }

    private fun openDoc(id: String, d: Doc, g: Guide, name: String, isNew: Boolean, st: Stats = Stats(created = System.currentTimeMillis(), author = settings.author), model: Mesh? = null, then: () -> Unit = {}) {
        stop(); lapseOpen = false; composing = null; store.hold(id); openId = id; stats = st; lastTouch = 0; drawn = null; quickAt = null; textId = null; shape = null; fxPaint = false; versions = emptyList(); comparing = null; reference = false; refLive = true; refCanvas = null; refImage = null
        viewModelScope.launch { val b = withContext(Dispatchers.IO) { store.reference(id).takeIf { it.exists() }?.let { android.graphics.BitmapFactory.decodeFile(it.path) } }; if (openId == id && b != null) { refImage = b; refLive = false } }
        portrait = null; if (isNew && myPhoto.isNotEmpty()) portrait(myPhoto) else viewModelScope.launch { val b = withContext(Dispatchers.IO) { store.face(id).takeIf { it.exists() }?.let { android.graphics.BitmapFactory.decodeFile(it.path) } }; if (openId == id && portrait == null) portrait = b }
        title = name; guide = g; mode = Mode.DRAW; panel = null; fullscreen = false; box = null; filter = null; draft = emptyList(); picked = emptySet(); applySpace(d.space)
        docSize = d.w to d.h; fit(d.w, d.h); kept = if (isNew) null else listOf(id, d, g, name, st); engine.open(d, g) { if (isNew) save(); then() }; startLapse()
        mesh = model; shown = model; moment = 0f; through = false; engine.through = false; hasModel = model != null; cam = Cam(); camPan = false; solid = hasModel; chooseBoth(false); engine.setModel(model); if (hasModel) engine.setCam(cam)
    }

    /** Con [drop] i livelli in mano vengono lasciati appena il disegno è aperto. */
    fun open(id: String, drop: Boolean = false) { busy = tr("Apro il disegno…"); store.hold(id)
        viewModelScope.launch { val r = withContext(Dispatchers.IO) { runCatching { store.load(id) to store.model(id).takeIf { it.exists() }?.let { Models.load(it) } } }; busy = null
            r.onSuccess { (o, m) -> val (d, g, n, st) = o; val deep = d.depth == 16 && !engine.deepSupported; if (deep) message = tr("Questo disegno è a 16 bit per canale e la GPU del dispositivo non li gestisce") else openDoc(id, d, g, n, false, st, m) { if (drop) dropCarried(true) } }.onFailure { message = tr("Non riesco ad aprire il disegno: %1", it.message) }; if (openId == null) store.hold(null) } }

    fun close(then: () -> Unit = {}) { stop(); leaveMode(); editing = null; panel = null; lapseOpen = false
        // whenIdle: la conferma di una trasformazione aperta deve entrare nel salvataggio.
        engine.whenIdle { viewModelScope.launch { save { openId = null; store.hold(null); engine.close(); applySpace(Space.SRGB); refresh(); cloud.soon(); then() } } } }

    fun rename(id: String, n: String) { viewModelScope.launch { withContext(Dispatchers.IO) { store.rename(id, n) }; refresh(); cloud.soon() } }
    /** Con che misure si è creata l'ultima tela. */
    var settingsUnit: com.enricomika.prodraw.ui.Measure get() = com.enricomika.prodraw.ui.Measure.entries.firstOrNull { it.name == settings.unit } ?: com.enricomika.prodraw.ui.Measure.PX; set(v) { settings.unit = v.name }
    /** Gira la miniatura di un disegno nella galleria, di quarti di giro. */
    fun turnThumb(id: String, by: Int = 1) { viewModelScope.launch { withContext(Dispatchers.IO) { store.turn(id, by) }; refresh(); cloud.soon() } }
    fun duplicate(id: String) { viewModelScope.launch { withContext(Dispatchers.IO) { store.duplicate(id) }; refresh(); cloud.soon() } }
    fun delete(id: String) { viewModelScope.launch { withContext(Dispatchers.IO) { store.delete(id) }; refresh(); cloud.soon() } }

    // pile
    private fun files(f: () -> Unit) = viewModelScope.launch { withContext(Dispatchers.IO) { runCatching(f) }.onFailure { message = it.message ?: tr("Operazione non riuscita") }; refresh(); cloud.soon() }
    /** Mette i disegni in una pila; senza [stack] ne crea una nuova. */
    fun stack(ids: Collection<String>, stack: String? = null) = files { if (stack == null) { val s = store.newId(); store.nameStack(s, tr("Pila")); store.setStack(ids, s) } else store.setStack(ids, stack) }
    fun unstack(ids: Collection<String>) = files { store.setStack(ids, "") }
    fun renameStack(id: String, n: String) = files { store.nameStack(id, n) }
    fun duplicateAll(ids: Collection<String>) = files { ids.forEach(store::duplicate) }
    fun deleteAll(ids: Collection<String>) = files { ids.forEach(store::delete) }

    private fun decode(uri: Uri, maxSide: Int): Bitmap = android.graphics.ImageDecoder.decodeBitmap(android.graphics.ImageDecoder.createSource(a.contentResolver, uri)) { d, i, _ ->
        d.allocator = android.graphics.ImageDecoder.ALLOCATOR_SOFTWARE; val k = min(1f, maxSide.toFloat() / max(i.size.width, i.size.height)); if (k < 1) d.setTargetSize((i.size.width * k).toInt().coerceAtLeast(1), (i.size.height * k).toInt().coerceAtLeast(1)) }

    /** Un PSD può essere più grande della memoria: si legge direttamente dal file, e i livelli pesanti restano su disco. */
    private fun psd(uri: Uri, side: Int, deep: Boolean): Psd.Result {
        val prof by lazy { profiles.profile("") }
        return mapped(uri, ".psd") { b -> val swap = if (b.limit() > 60 shl 20) Swap(File(a.cacheDir, "importo"), chunk = Long.MAX_VALUE) else null
            Psd.read(b, side, deep, engine::maxLayers, { t -> if (swap != null) t.spill(swap) }) { k -> Gamut.rgb(Gamut.fromLab(prof.lab(k))).fold(0) { x, v -> (x shl 8) or (v * 255 + .5f).toInt().coerceIn(0, 255) } } } }

    private fun head(uri: Uri) = a.contentResolver.openInputStream(uri)!!.use { i -> val b = ByteArray(16); var n = 0; while (n < 16) { val k = i.read(b, n, 16 - n); if (k < 0) break; n += k }; b.copyOf(n) }
    /** Il contenuto di un file, senza portarlo in memoria. */
    private fun <T> mapped(uri: Uri, ext: String, f: (java.nio.ByteBuffer) -> T): T {
        fun read(c: java.nio.channels.FileChannel): T { val n = c.size(); check(n < Int.MAX_VALUE) { tr("File troppo grande") }; return f(c.map(java.nio.channels.FileChannel.MapMode.READ_ONLY, 0, n)) }
        val direct = runCatching { a.contentResolver.openFileDescriptor(uri, "r") }.getOrNull()?.takeIf { it.statSize > 0 && runCatching { android.system.Os.lseek(it.fileDescriptor, 0, android.system.OsConstants.SEEK_SET) }.isSuccess }
        if (direct != null) return direct.use { p -> java.io.FileInputStream(p.fileDescriptor).use { read(it.channel) } }
        // Da una cartella in rete il file non si può leggere a pezzi: serve una copia.
        val t = File.createTempFile("importo", ext, a.cacheDir)
        try { a.contentResolver.openInputStream(uri)!!.use { i -> t.outputStream().use { i.copyTo(it) } }; return java.io.RandomAccessFile(t, "r").use { read(it.channel) } } finally { t.delete() }
    }

    // ---- file trascinati da e verso altre app ----
    /** Qualcuno sta tenendo dei file sopra l'app. */
    var dropping by mutableStateOf(false)
    private fun kind(uri: Uri): String { val t = a.contentResolver.getType(uri).orEmpty(); return when (val e = name(uri).substringAfterLast('.', "").lowercase()) { "brush", "brushset", "brushlibrary", "abr", "probrush" -> "brush"; "ase", "aco", "act", "gpl", "swatches" -> "palette"; "ttf", "otf", "ttc" -> "font"; "pdf" -> "pdf"; "psd", "ora" -> "file"
        else -> if (t == "application/pdf") "pdf" else if (t.startsWith("video/") || e in setOf("mp4", "m4v", "mov", "webm", "mkv", "3gp")) "video" else if (t.startsWith("font/")) "font" else if (t.startsWith("image/") && "photoshop" !in t && "openraster" !in t || e in setOf("png", "jpg", "jpeg", "webp", "heic", "avif", "gif", "bmp")) "image" else "file" } }
    /** Dalla galleria i file si aprono, uno dopo l'altro; in un disegno le immagini diventano livelli. Pennelli, tavolozze e caratteri vanno al loro posto da ovunque. */
    fun received(uris: List<Uri>) { if (busy != null || uris.isEmpty()) return; viewModelScope.launch { val by = withContext(Dispatchers.IO) { uris.groupBy(::kind) }; val say: (String) -> Unit = { message = it }
        by["palette"]?.let(::importPalettes); by["font"]?.forEach { importFont(it) { n -> message = tr("Carattere “%1” aggiunto", n) } }; by["brush"]?.let { importBrushes(it, say) }; val rest = uris.filter { u -> by.any { it.key !in setOf("palette", "font", "brush") && u in it.value } }; if (rest.isEmpty()) return@launch
        if (openId == null) { importFile(rest[0], rest.drop(1)); return@launch }
        val img = by["image"].orEmpty(); if (img.size == 1) insertImage(img[0]) else if (img.isNotEmpty()) insertImages(img) else by["pdf"]?.let { importPdf(it[0], !hasModel) } ?: by["video"]?.let { askVideo(it[0]) } ?: run { message = tr("Questo file si apre dalla galleria") } } }
    /** File da "Apri con" o "Condividi" mentre c'è un disegno aperto: si chiede dove metterli. */
    var arrived by mutableStateOf<List<Uri>?>(null)
    /** Aspetta che il motore sia pronto e che finisca un eventuale lavoro in corso. */
    fun arrive(uris: List<Uri>) { if (uris.isEmpty()) { message = tr("Nessun file da aprire"); return }; viewModelScope.launch { val up = kotlinx.coroutines.CompletableDeferred<Unit>(); engine.whenIdle { up.complete(Unit) }; up.await(); while (busy != null) delay(150)
        val by = withContext(Dispatchers.IO) { uris.groupBy { runCatching { kind(it) }.getOrDefault("file") } }; val kit = setOf("palette", "font", "brush")
        if (openId == null || by.keys.all { it in kit }) received(uris) else if ("file" in by) apart(uris) else arrived = uris } }
    /** Chiude il disegno aperto e apre questi file da soli. */
    fun apart(uris: List<Uri>) = close { received(uris) }

    // ---- foto ----
    var openCamera: () -> Unit = {}
    private val photo = File(File(a.cacheDir, "foto"), "scatto.jpg")
    /** Lo scatto da cui prendere solo i colori. È un file diverso: se il sistema chiude l'app mentre si fotografa, al ritorno si sa ancora a cosa serviva. */
    private val swatch = File(photo.parentFile, "tavolozza.jpg")
    private var forColors = false
    fun takePhoto(colors: Boolean) { forColors = colors; openCamera() }
    fun photoFile(): File { photo.parentFile?.mkdirs(); photo.delete(); swatch.delete(); return if (forColors) swatch else photo }
    /** La foto entra nel disegno, da posizionare. Se intanto l'app è stata chiusa dal sistema, diventa un disegno. */
    fun photoTaken(ok: Boolean) { if (swatch.exists()) { val u = Uri.fromFile(swatch); if (!ok || swatch.length() == 0L) { swatch.delete(); return }
            viewModelScope.launch { val c = withContext(Dispatchers.IO) { runCatching { colorsOf(u) }.getOrNull().also { swatch.delete() } }; if (c.isNullOrEmpty()) message = tr("Foto non leggibile") else { updatePalettes(listOf(Palette(tr("Dalla fotocamera"), c)) + palettes); message = tr("Tavolozza di %1 colori", c.size) } }; return }
        if (!ok || photo.length() == 0L) { photo.delete(); return }; val u = Uri.fromFile(photo); viewModelScope.launch { val b = withContext(Dispatchers.IO) { runCatching { decode(u, engine.maxTexture) }.getOrNull().also { photo.delete() } }
        if (b == null) message = tr("Foto non leggibile") else if (openId != null) insert(b, tr("Foto")) else withContext(Dispatchers.IO) { Export.fromBitmap(b, false) }.let { d -> openDoc(store.newId(stackOpen ?: ""), d, Guide(cx = d.w / 2f, cy = d.h / 2f), tr("Foto"), true) } } }

    /** Un livello per ogni immagine, intera e centrata nella tela. */
    private fun insertImages(uris: List<Uri>) { leaveMode(); val d = engine.state.value.doc ?: return; longWork(tr("Importo le immagini…")); viewModelScope.launch { val l = withContext(Dispatchers.IO) { uris.mapNotNull { u -> if (quit) null else runCatching { val b = decode(u, max(d.w, d.h)); Export.placed(b, d.w, d.h, d.space, d.depth) }.getOrNull() } }; workDone(); if (quit) return@launch
        if (l.isEmpty()) message = tr("Immagini non leggibili") else { engine.addFrames(l, tr("Immagine"), null); message = tr("%1 livelli aggiunti", l.size) } } }

    /** Aspetta un'esportazione da un altro thread: chi riceve il trascinamento sta leggendo il file. */
    private fun waitFor(start: ((File) -> Unit) -> Unit): File { val q = java.util.concurrent.CompletableFuture<File>(); viewModelScope.launch { start { q.complete(it) } }; var still = 0
        while (true) try { return q.get(300, java.util.concurrent.TimeUnit.MILLISECONDS) } catch (e: java.util.concurrent.TimeoutException) { if (busy != null) still = 0 else if (++still > 20) error(tr("file non pronto")) } }
    /** Il disegno aperto, nel formato [f]. */
    fun parcel(f: Format, shadow: Bitmap?) = com.enricomika.prodraw.ui.Parcel("$title.${f.ext}", f.mime, shadow) { waitFor { done -> export(f) { file, _ -> done(file) } } }
    /** L'anteprima da mostrare sotto il dito mentre si trascina. */
    var preview: Bitmap? = null; private set
    fun refreshPreview() = engine.thumbnail(320) { preview = it }
    /** Dei pennelli, in un file di ProDraw. */
    fun parcel(l: List<Brush>, shadow: Bitmap?) = ofBytes(if (l.size == 1) l[0].name else tr("%1 pennelli", l.size), "probrush", shadow) { pack(l, null) }
    fun parcel(p: Palette, shadow: Bitmap?) = bundle(listOf(p), shadow)
    /** Delle tavolozze, in un file solo. */
    fun bundle(l: List<Palette>, shadow: Bitmap?) = ofBytes(titleOf(l), "ase", shadow) { Import.toAse(l) }
    private fun ofBytes(name: String, ext: String, shadow: Bitmap?, make: () -> ByteArray) = plain(name).let { n -> com.enricomika.prodraw.ui.Parcel("$n.$ext", "application/octet-stream", shadow) { File(exportDir(), "$n.$ext").apply { writeBytes(make()) } } }
    /** Un solo livello, in PNG. */
    fun parcel(l: Layer, shadow: Bitmap?) = if (l.secret || l.material) null else com.enricomika.prodraw.ui.Parcel("${l.name}.png", "image/png", shadow) { waitFor { done -> engine.renderOnly(l.id) { b, d -> io.execute { runCatching { val o = File(exportDir(), "livello.png"); o.outputStream().buffered().use { Export.write(Format.PNG, d, b, it, author = stats.author) }; done(o) } } } } }
    /** Un disegno della galleria, in PNG: si apre di nascosto solo quando l'altra app lo legge. Di un modello si dà l'anteprima. */
    fun parcel(w: Artwork) = com.enricomika.prodraw.ui.Parcel("${w.name}.png", "image/png", android.graphics.BitmapFactory.decodeFile(w.thumb.path)) { if (store.model(w.id).exists()) w.thumb else { check(openId == null) { tr("c'è un disegno aperto") }; val (d, _, _, info) = store.load(w.id)
        waitFor { done -> if (openId != null || busy != null) return@waitFor; busy = tr("Preparo “%1”…", w.name); engine.open(d, Guide()) { engine.render(true) { b, deep -> io.execute { val r = runCatching { File(exportDir(), "disegno.png").also { o -> o.outputStream().buffered().use { Export.write(Format.PNG, d.public(), b, it, null, deep, info.author) } } }; viewModelScope.launch { engine.close(); busy = null; r.onSuccess(done).onFailure { message = tr("File non pronto: %1", it.message) } } } } } } } }

    /**
     * Esporta più disegni della galleria, uno per file, o tutti in un PDF con [joined]. I modelli 3D escono in GLB, qualunque sia il formato.
     * Con [keep] ogni file è salvato appena pronto e se ne dice la fine a chi disegna; altrimenti vanno tutti a [share].
     */
    fun exportMany(l: List<Artwork>, f: Format, joined: Boolean, keep: ((File, Format) -> String)?, share: (List<Pair<File, Format>>) -> Unit) { if (l.isEmpty() || busy != null) return; longWork(tr("Preparo i disegni…")); viewModelScope.launch {
        val out = ArrayList<Pair<File, Format>>(); val bad = ArrayList<String>(); var where = ""; val end = withContext(Dispatchers.IO) { runCatching { val dir = exportDir(); val used = HashSet<String>()
            fun file(name: String, ext: String): File { val b = name.replace(Regex("[^\\p{L}\\p{N} _-]"), "").trim().take(80).ifEmpty { tr("disegno") }; var n = b; var k = 2; while (!used.add("$n.$ext".lowercase())) n = "$b ${k++}"; return File(dir, "$n.$ext") }
            fun image(d: Doc, frame: Int = -1): Pair<Bitmap, Array<com.enricomika.prodraw.engine.Tile?>?> { val q = java.util.concurrent.CompletableFuture<Pair<Bitmap?, Array<com.enricomika.prodraw.engine.Tile?>?>>(); engine.renderOf(d, frame) { b, deep -> q.complete(b to deep) }; val (b, deep) = q.get(120, java.util.concurrent.TimeUnit.SECONDS); return checkNotNull(b) { tr("immagine non riuscita") } to deep }
            fun done(x: File, g: Format) { if (keep == null) out += x to g else { where = keep(x, g); out += x to g; x.delete() } }
            val one = if (joined) file(tr("Disegni"), "pdf") else null; val book = one?.let { com.enricomika.prodraw.io.Print.Book(it.outputStream().buffered(), null, false, 300, author, prefs.pdf) }; var pages = 0
            /** Il PDF di tutti è in sRGB: ogni disegno può avere il suo spazio colore. */
            fun plain(b: Bitmap) = if (!Export.isWide(b)) b else Bitmap.createBitmap(b.width, b.height, Bitmap.Config.ARGB_8888).also { android.graphics.Canvas(it).drawBitmap(b, 0f, 0f, null); b.recycle() }
            l.forEachIndexed { i, w -> checkQuit(); progress(tr("Preparo i disegni… %1 di %2", i + 1, l.size)); runCatching { val o = store.load(w.id); val d = o.doc; val model = store.model(w.id)
                if (model.exists() && !joined) { val m = Models.load(model); val n = d.sheets.size; val got = arrayOfNulls<Models.Sheet>(n); val q = java.util.concurrent.CompletableFuture<Unit>()
                    engine.sheetsOf(d) { k, b, s -> if (b != null) got[k] = runCatching { Models.Sheet(java.io.ByteArrayOutputStream().also { x -> plain(b).compress(Bitmap.CompressFormat.PNG, 100, x) }.toByteArray(), Finish(d.sheets[k].metal, d.sheets[k].rough, s)) }.getOrNull(); if (k == n - 1) q.complete(Unit) }; q.get(300, java.util.concurrent.TimeUnit.SECONDS)
                    val x = file(w.name, "glb"); x.outputStream().buffered().use { Models.writeGlb(m, got.map { checkNotNull(it) { tr("memoria insufficiente") } }, w.name, it) }; done(x, Format.GLB) }
                else { val seq = if ((joined || f == Format.PDF) && d.paged) d.public().pageList() else emptyList()
                    if (book != null && model.exists()) { val b = android.graphics.BitmapFactory.decodeFile(w.thumb.path) ?: plain(image(d).first); book.page(b, 72); b.recycle(); pages++ } // di un modello, com'è nella galleria
                    else if (book != null) for (k in seq.ifEmpty { listOf(-1) }) { checkQuit(); val b = plain(image(d, k).first); book.page(b, d.dpi); b.recycle(); pages++ }
                    else { val x = file(w.name, f.ext); val press = if (d.space.cmyk && (f == Format.TIFF || f == Format.PDF)) profiles.press(d.space.icc) else null
                        x.outputStream().buffered().use { s -> if (seq.isNotEmpty()) com.enricomika.prodraw.io.Print.Book(s, press, d.space.p3, d.dpi, o.stats.author, prefs.pdf).run { for (k in seq) { checkQuit(); val b = image(d, k).first; page(b); b.recycle() }; finish() }
                            else { val (b, deep) = image(d); Export.write(f, d.public(), b, s, press, deep, o.stats.author, prefs.pdf); b.recycle() } }; done(x, f) } } }.onFailure { if (it is Quit) throw it; android.util.Log.e("ProDraw", "esporta", it); bad += w.name } }
            if (keep == null || book != null) checkQuit() // annullato mentre si preparava l'ultimo
            if (book != null && pages > 0) { book.finish(); done(one, Format.PDF) } } }
        workDone(); val stop = end.exceptionOrNull(); val lost = if (bad.isEmpty()) "" else if (bad.size == 1) tr(" “%1” non è riuscito.", bad[0]) else tr(" %1 non sono riusciti.", bad.size)
        if (stop is Quit) { if (keep != null && out.isNotEmpty()) message = tr("Interrotto: %1 in %2", count(out.size), where) } else if (stop != null) message = tr("Esportazione non riuscita: %1", stop.message)
        else if (out.isEmpty()) message = tr("Esportazione non riuscita.") + lost else if (keep != null) message = tr("%1 in %2.%3", count(out.size), where, lost) else { if (lost.isNotEmpty()) message = lost.trim(); share(out) } } }
    private fun count(n: Int) = if (n == 1) tr("Salvato un file") else tr("Salvati %1 file", n)

    /** Un disegno della galleria da guardare a tutto schermo; nullo se basta la miniatura. */
    suspend fun glimpse(w: Artwork): Bitmap? = withContext(Dispatchers.IO) { runCatching { if (store.model(w.id).exists()) null else { val d = store.load(w.id).doc; val side = (a.resources.displayMetrics.let { max(it.widthPixels, it.heightPixels) } * 1.5f).toInt().coerceIn(2048, 3600)
        val q = kotlinx.coroutines.CompletableDeferred<Bitmap?>(); engine.glimpse(d, side) { q.complete(it) }; q.await() } }.getOrNull() }

    /** [next]: gli altri file da importare dopo questo, se sono immagini. */
    fun importFile(uri: Uri, next: List<Uri> = emptyList()) { busy = if (next.isEmpty()) tr("Importo…") else tr("Importo… ne mancano %1", next.size + 1)
        viewModelScope.launch {
            var notes = emptyList<String>(); val side = min(MAX_SIDE, engine.maxTexture); val deep = engine.deepSupported
            val file = name(uri); val model = withContext(Dispatchers.IO) { runCatching { val head = ByteArray(4); val n = a.contentResolver.openInputStream(uri)!!.use { it.read(head) }
                if (Models.isModel(file, head, n) || String(head, Charsets.ISO_8859_1).startsWith("PK") && java.util.zip.ZipInputStream(a.contentResolver.openInputStream(uri)!!.buffered()).use { z -> Models.inZip(generateSequence { z.nextEntry }.take(4000).map { it.name }.toList()) }) bytes(uri) else null } }
            model.getOrNull()?.let { importModel(it, file); return@launch }
            val type = a.contentResolver.getType(uri).orEmpty(); val pdf = withContext(Dispatchers.IO) { runCatching { String(head(uri), Charsets.ISO_8859_1).startsWith("%PDF") }.getOrDefault(false) }; if (pdf) { importPdf(uri); return@launch }
            if (type.startsWith("video/") || file.substringAfterLast('.').lowercase() in setOf("mp4", "m4v", "mov", "webm", "mkv", "3gp")) { askVideo(uri); return@launch }
            val r = withContext(Dispatchers.IO) { runCatching {
                val head = ByteArray(4); a.contentResolver.openInputStream(uri)!!.use { it.read(head) }; val sig = String(head, Charsets.ISO_8859_1)
                if (sig.startsWith("PK")) Export.readOra(a.contentResolver.openInputStream(uri)!!, deep)
                else if (sig == "8BPS") psd(uri, side, deep).also { notes = it.notes }.doc
                else Export.fromBitmap(decode(uri, side), deep) } }
            busy = null; if (notes.isNotEmpty()) message = tr("Importato, ma ") + notes.joinToString("; "); r.onSuccess { d -> openDoc(store.newId(stackOpen ?: ""), d, Guide(cx = d.w / 2f, cy = d.h / 2f), name(uri).substringBeforeLast('.').take(60).ifBlank { tr("Importato") }, true) { if (next.isNotEmpty()) viewModelScope.launch { close { importFile(next[0], next.drop(1)) } } } }.onFailure { if (next.isNotEmpty()) importFile(next[0], next.drop(1)); message = tr("File non leggibile: %1", it.message) }
        } }

    fun export(f: Format, share: (File, Format) -> Unit) { if (engine.state.value.doc?.paged == true && (f == Format.PDF || f == Format.FRAMES)) return exportPages(f, share); if (f.moving) return if (hasModel) exportReel(f, share) else exportMotion(f, share); if (f.solid) return exportModel(f, share); stop(); leaveMode(); panel = null; busy = tr("Preparo %1…", f.label)
        engine.whenIdle { val d = engine.state.value.doc?.public() ?: return@whenIdle
            engine.render(true) { img, deep -> io.execute {
                val r = runCatching { outFile(f.ext).also { o -> o.outputStream().buffered().use { Export.write(f, d, img, it, if (d.space.cmyk && (f == Format.TIFF || f == Format.PDF)) profiles.press(d.space.icc) else null, deep, stats.author, prefs.pdf) } } }
                img.recycle(); viewModelScope.launch { busy = null; r.onSuccess { share(it, f) }.onFailure { message = tr("Esportazione non riuscita: %1", it.message) } } } } } }

    // In fondo: lo stato del motore arriva subito, e tutte le proprietà qui sopra devono già esistere.
    init {
        val lib = settings.brushes.associateBy { it.id }
        library = Defaults.brushes.map { lib[it.id] ?: it } + lib.values.filter { b -> Defaults.brushes.none { it.id == b.id } }
        settings.order.withIndex().associate { it.value to it.index }.let { o -> if (o.isNotEmpty()) library = library.sortedBy { o[it.id] ?: Int.MAX_VALUE } }
        if (bin.any { it.left() <= 0 }) { bin = bin.filter { it.left() > 0 }; settings.bin = bin; cleanTips() }
        for ((t, d) in listOf(Tool.BRUSH to Defaults.brush, Tool.SMUDGE to Defaults.smudge, Tool.ERASER to Defaults.eraser)) {
            val s = settings.tool(t.name); tools[t] = if (s != null && library.any { it.id == s.first }) ToolCfg(s.first, s.second, s.third) else fresh(d, t)
        }
        engine.onError = { message = it }
        applyTheme(); refresh()
        viewModelScope.launch { engine.state.collect { st -> st.doc?.let { d -> if (d.space != space) applySpace(d.space); if (picked.isNotEmpty()) picked = picked.filter { d.node(it) != null }.toSet() }; if (st.doc != null && st.rev > 0) scheduleSave(); if (reference) refreshReference() } }
    }

    companion object { /** I livelli della parte k di un modello hanno numeri da k·PART in poi. */ const val PART = 1000;
        const val HANDLE = 44f
        /** L'interfaccia nascosta torna dopo tanti millesimi dall'ultimo tratto. */
        private const val TUCK_BACK = 1200L
        private val DIRECT = View2D()
        const val MAX_SIDE = 8192
        val gradients = listOf(
            Gradient.even("Notte", 0xFF0B1030, 0xFF3B2C7A, 0xFFB0528F, 0xFFFFC58A), Gradient.even("Seppia", 0xFF1E120A, 0xFF7A4B2A, 0xFFD9AE7A, 0xFFFFF4DD), Gradient.even("Mare", 0xFF04162B, 0xFF0F5C7A, 0xFF59C3C3, 0xFFF3F9E3),
            Gradient.even("Brace", 0xFF14060A, 0xFF8E1B2F, 0xFFF26A2E, 0xFFFFE9A6), Gradient.even("Muschio", 0xFF101A12, 0xFF39603D, 0xFFA3B86C, 0xFFF6F1D1), Gradient.even("Grigi", 0xFF000000, 0xFFFFFFFF),
        )
    }
}
