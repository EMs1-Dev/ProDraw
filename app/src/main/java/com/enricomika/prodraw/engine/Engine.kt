package com.enricomika.prodraw.engine

import com.enricomika.prodraw.tr
import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorSpace
import android.graphics.Paint
import android.graphics.Path
import android.opengl.GLES30.*
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.Process
import android.util.Log
import android.view.Surface
import com.enricomika.prodraw.brush.Brush
import com.enricomika.prodraw.brush.P
import com.enricomika.prodraw.io.Lapse
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.BitSet
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

enum class Tool { BRUSH, SMUDGE, ERASER, CLONE }

/** Quello che l'interfaccia vede: istantanea immutabile più ciò che si può annullare. */
class EngineState(val doc: Doc?, val canUndo: Boolean, val canRedo: Boolean, val rev: Long)

/** Dove sta il contenuto staccato e i punti che ne fanno il contorno. */
class FloatInfo(val bounds: IRect, val rims: List<V> = emptyList())

/**
 * Motore raster. Tutto lo stato OpenGL vive su un solo thread; i metodi pubblici si possono chiamare
 * da qualsiasi thread e si limitano ad accodare il lavoro. Le risposte arrivano sul thread principale.
 */
class Engine(private val app: Context) {
    private val thread = HandlerThread("gl", Process.THREAD_PRIORITY_DISPLAY).apply { start() }
    private val gl = Handler(thread.looper)
    private val main = Handler(Looper.getMainLooper())

    private val _state = MutableStateFlow(EngineState(null, false, false, 0))
    val state: StateFlow<EngineState> = _state
    private val _thumbs = MutableStateFlow<Map<Int, Bitmap>>(emptyMap())
    val thumbs: StateFlow<Map<Int, Bitmap>> = _thumbs
    var onError: (String) -> Unit = {}
    @Volatile var maxTexture = 4096; private set
    @Volatile var liquifySupported = false; private set
    /** Vero se la GPU sa disegnare su livelli a 16 bit per canale. */
    @Volatile var deepSupported = false; private set
    val fonts = Fonts(app)

    // ---- risorse GL ----
    private lateinit var egl: Egl
    private val programs = HashMap<Pair<String, String>, Program>()
    private val shapeTex = HashMap<String, Tex?>()
    private val grainTex = HashMap<String, Tex?>()
    private lateinit var dabBuf: DynBuffer
    private lateinit var meshBuf: DynBuffer
    private var halfFloat = false
    private var surface: Surface? = null
    private var sw = 1; private var sh = 1

    private class GpuLayer(val color: Tex, var mask: Tex? = null)

    private val gpu = HashMap<Int, GpuLayer>()
    private var comp: Tex? = null
    private var tmp: Tex? = null
    /** Tele d'appoggio per gruppi e maschere di ritaglio, una per livello di annidamento. */
    private val groups = ArrayList<Tex>()
    private var stroke: Tex? = null
    /** Copertura della seconda punta dei pennelli doppi. */
    private var stroke2: Tex? = null
    private var sel: Tex? = null

    // ---- documento e cronologia ----
    private var doc: Doc? = null
    /** [dropped]: riquadri che esistono solo in questo passo. [cold]: già destinati al disco, [disk] byte scritti. */
    private class Step(val doc: Doc?, val dropped: List<Tile>, val shift: Shift? = null) { var cold = false; @Volatile var disk = 0L }
    /** Un passo intermedio di Trasforma: si ridisegna partendo da [base] solo se ci si torna. */
    private class Shift(val base: Doc, val ids: List<Int>, val pose: Pose, val interp: Int)
    private val swap = Swap(File(app.cacheDir, "cronologia"))
    private val undo = ArrayDeque<Step>()
    private val redo = ArrayDeque<Step>()
    private var coalesceKey: String? = null
    private var rev = 0L
    private var clipboard: Clip? = null
    /** Formato dei livelli del disegno aperto. */
    private val cf get() = if (doc?.depth == 16) Fmt.RGBA16F else Fmt.RGBA8

    private var dirty = IRect.EMPTY
    private var framePending = false

    // ---- vista ----
    @Volatile private var viewInv = floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f)
    @Volatile private var viewScale = 1f
    @Volatile var guide = Guide(); private set
    @Volatile var background = floatArrayOf(.08f, .08f, .09f)
    @Volatile var maskVisible = true
    /** Quanto si vede il velo fuori dalla selezione, in 0..1. */
    @Volatile var veil = .5f
    /** Aiuti per la mano, dalle preferenze. */
    @Volatile var hand = Hand.FREE

    // ---- esecuzione ----
    private fun post(f: () -> Unit) {
        gl.post {
            try { f() } catch (e: Throwable) {
                Log.e("ProDraw", "motore", e)
                val m = if (e is OutOfMemoryError) tr("Memoria insufficiente: riduci la tela o i livelli") else e.message ?: e.toString()
                main.post { onError(m) }
            }
        }
    }

    private fun <T> reply(cb: (T) -> Unit, v: T) { main.post { cb(v) } }

    init {
        post { initGl() }
    }

    private fun initGl() {
        egl = Egl()
        programs.clear(); shapeTex.clear(); grainTex.clear(); gpu.clear()
        comp = null; tmp = null; groups.clear(); stroke = null; stroke2 = null; sel = null; over.clear(); floatTex = null; cutTex = null; floatInk = null; floatCam = null; floatMesh = null; fxShot = null; fxBase = null; shineTex = null; films.clear(); reelTex = null; worn.clear(); disp = null; fxTmp = null; predTex = null; predRect = IRect.EMPTY; lut = null; selNew = true
        val v = IntArray(1); glGetIntegerv(GL_MAX_TEXTURE_SIZE, v, 0); maxTexture = v[0]
        val ext = glGetString(GL_EXTENSIONS) ?: ""; val ver = glGetString(GL_VERSION) ?: ""
        halfFloat = ext.contains("GL_EXT_color_buffer_half_float") || ext.contains("GL_EXT_color_buffer_float") || Regex("ES 3\\.[2-9]").containsMatchIn(ver)
        liquifySupported = halfFloat; deepSupported = halfFloat; halfRead = null
        dabBuf = DynBuffer(); meshBuf = DynBuffer()
        glDisable(GL_DEPTH_TEST); glDisable(GL_DITHER); glPixelStorei(GL_PACK_ALIGNMENT, 1)
        Log.i("ProDraw", "GL $ver, ${glGetString(GL_RENDERER)}, half float $halfFloat, max ${v[0]}")
    }

    /** Il sistema può togliere il contesto quando l'app è in secondo piano: si ricrea tutto dai riquadri in memoria. */
    private fun recover() {
        runCatching { egl.release() }
        live = null; filter = null
        solid?.lost(); initGl(); surface?.let { egl.attach(it, doc?.space?.p3 == true) }; castTex = null; castNew = true; castSurface?.let { egl.attachMonitor(it) }
        doc?.let { sync(null, it) }
    }

    internal fun prog(fs: String, vs: String = Shaders.RECT_VS) = programs.getOrPut(vs to fs) { Program(vs, fs) }.use()

    // ==== superficie ====

    fun attachSurface(s: Surface, w: Int, h: Int) = runSync { surface = s; if (sw != w || sh != h) turned = true; sw = w; sh = h; egl.attach(s, doc?.space?.p3 == true); frame() }
    fun detachSurface() = runSync { surface = null; egl.detach() }

    // ---- monitor esterno ----
    private var castSurface: Surface? = null; private var castW = 0; private var castH = 0
    /** Cosa va ridisegnato sul monitor, nelle coordinate della tela; [castNew] se tutto. */
    private var castArea = IRect.EMPTY; private var castNew = true; private var castAt = 0L; private var castLate = false
    /** Copia della tela senza ciò che resta privato; serve solo quando differisce da quella che si vede. */
    private var castTex: Tex? = null
    fun attachMonitor(s: Surface, w: Int, h: Int) = runSync { castSurface = s; castW = w; castH = h; castNew = true; egl.attachMonitor(s); schedule() }
    fun detachMonitor() = runSync { castSurface = null; egl.detachMonitor(); castTex?.release(); castTex = null }
    /** La tela intera, o il modello com'è inquadrato. Livelli privati e fotogrammi vicini restano su questo schermo. */
    private fun cast(view: Tex?) { val d = doc; if (!egl.hasMonitor || view == null && castArea.isEmpty && !castNew) return
        val now = android.os.SystemClock.uptimeMillis(); if (now - castAt < 15 && !castNew) { if (!castLate) { castLate = true; gl.postDelayed({ castLate = false; schedule() }, 16) }; return }; castAt = now
        val own = d != null && view == null && showing < 0 && (d.hasSecret || d.framed && !d.paged); var t = view ?: comp
        if (own) { val c = castTex?.takeIf { it.w == d!!.w && it.h == d.h && it.fmt == cf }; val n = c ?: Tex(d!!.w, d.h, cf).also { castTex?.release(); castTex = it }; val all = IRect(0, 0, d!!.w, d.h); composite(if (c == null || castNew) all else castArea.clip(d.w, d.h), n, true, d.hiding()); t = n } else { castTex?.release(); castTex = null }
        castArea = IRect.EMPTY; castNew = false; val src = t.takeIf { d != null }
        egl.onMonitor { glBindFramebuffer(GL_FRAMEBUFFER, 0); glDisable(GL_SCISSOR_TEST); glDisable(GL_BLEND); glViewport(0, 0, castW, castH); glClearColor(.07f, .07f, .08f, 1f); glClear(GL_COLOR_BUFFER_BIT)
            if (src != null) { val k = min(castW / src.w.toFloat(), castH / src.h.toFloat()); val w = (src.w * k).toInt().coerceAtLeast(1); val h = (src.h * k).toInt().coerceAtLeast(1); val x = (castW - w) / 2; val y = (castH - h) / 2; glViewport(x, y, w, h)
                rect(prog(Shaders.MONITOR_FS).tex("uTex", 0, src).f("uFit", x.toFloat(), y.toFloat(), w.toFloat(), h.toFloat()).i("uP3", d!!.space.p3 && view == null), IRect(0, 0, w, h), w, h) } } }

    private fun runSync(f: () -> Unit) {
        val l = CountDownLatch(1)
        gl.post { try { f() } catch (e: Throwable) { Log.e("ProDraw", "superficie", e) } finally { l.countDown() } }
        l.await(4, TimeUnit.SECONDS)
    }

    fun setView(inv: FloatArray, scale: Float) { viewInv = inv; viewScale = scale; requestFrame() }
    fun setGuide(g: Guide) { guide = g; requestFrame() }
    fun requestFrame() { gl.post { schedule() } }

    private fun schedule() {
        if (framePending) return
        framePending = true
        post { framePending = false; frame() }
    }

    private fun invalidate(r: IRect) { val d = doc ?: return; val c = r.clip(d.w, d.h); dirty = dirty.union(c); if (lapse != null) lapseArea = lapseArea.union(c); schedule() }
    private fun invalidateAll() { doc?.let { invalidate(IRect(0, 0, it.w, it.h)) } }

    private fun frame() {
        if (doc != null) {
            drainMoves()
            showPrediction()
            if (turned) { turned = false; follow() }
            refresh()
        }
        if (!egl.hasWindow) { shoot(); return }
        val wide = doc?.space?.p3 == true; if (egl.wide != wide) surface?.let { egl.attach(it, wide) } // anche annullando un cambio di profilo
        val view = present()
        if (!egl.swap()) { recover(); schedule() } else { shoot(); cast(view) }
    }

    /** Aggiorna l'immagine composta dove è cambiata. */
    private fun refresh() { if (dirty.isEmpty) return; val d = doc!!; composite(dirty, onion = showing < 0 && !d.paged, frame = if (showing in d.frames.indices) showing else d.frameIndex); solid?.let { it.finish(d.part, d.metal, d.rough); it.changed(comp!!, gloss(d, dirty), dirty) }; if (egl.hasMonitor) castArea = castArea.union(dirty); dirty = IRect.EMPTY }

    // ---- materiali del modello ----
    /** I livelli di materiale uniti: metallo nel rosso, ruvidità nel verde. Nullo se non ce ne sono. */
    private var shineTex: Tex? = null
    /** Se c'è, le pennellate di colore lasciano anche questo materiale (codificato come un colore). */
    @Volatile var finishPaint: Int? = null
    private fun gloss(d: Doc, area: IRect): Tex? {
        if (solid == null || !d.hasMaterial) { shineTex?.release(); shineTex = null; return null }
        val had = shineTex?.takeIf { it.w == d.w && it.h == d.h && it.fmt == cf }; val t = had ?: Tex(d.w, d.h, cf).also { shineTex?.release(); shineTex = it }
        materials(d, t, if (had != null) area.clip(d.w, d.h) else IRect(0, 0, d.w, d.h)); return t
    }
    private fun materials(d: Doc, t: Tex, r: IRect) { if (r.isEmpty) return; t.clear(d.metal, d.rough, 0f, 1f, r); compose(d.matTree, t, r, 0) }
    /** Metallo e ruvidità da esportare con il modello; nullo se valgono quelli generali. */
    fun renderFinish(cb: (Bitmap?) -> Unit) = post { val d = doc?.hiding(); cb(if (d == null || solid == null) null else finishOf(d)) }
    private fun finishOf(d: Doc): Bitmap? { if (!d.hasMaterial) return null; val t = Tex(d.w, d.h, cf); materials(d, t, IRect(0, 0, d.w, d.h)); return bitmap(t, cs = SRGB).also { t.release() } }

    // ---- parti del modello ----
    /** Per ogni parte che non si sta dipingendo, il disegno che la sua texture mostra. */
    private val worn = HashMap<Int, Doc>()
    /** Esegue [f] con le tele di un altro disegno al posto di quelle aperte. */
    private fun <T> aside(o: Doc, f: (Doc) -> T): T { val d0 = doc; val g0 = HashMap(gpu); val c0 = comp; val t0 = tmp; val h0 = ArrayList(groups); val s0 = sel; val x0 = shineTex
        doc = o; gpu.clear(); comp = null; groups.clear(); sel = null; shineTex = null; tmp = Tex(o.w, o.h, cf)
        try { for (l in o.layers) { val g = GpuLayer(Tex(o.w, o.h, cf).apply { clear() }, l.mask?.let { Tex(o.w, o.h, Fmt.R8).apply { clear() } }); gpu[l.id] = g; for (i in l.tiles.indices) if (l.tiles[i] != null) uploadTile(g.color, o.tileRect(i), l.tiles[i]); l.mask?.forEachIndexed { i, t -> if (t != null) uploadTile(g.mask!!, o.tileRect(i), t) } }; return f(o) }
        finally { for (g in gpu.values) { g.color.release(); g.mask?.release() }; (groups + listOf(tmp, comp, shineTex)).forEach { it?.release() }; gpu.clear(); groups.clear(); gpu.putAll(g0); groups.addAll(h0); doc = d0; comp = c0; tmp = t0; sel = s0; shineTex = x0 } }
    /** Veste le parti il cui disegno è cambiato. */
    private fun dress(d: Doc) { val so = solid ?: return; so.scene = d.scene; so.hidden = d.veils; so.part = d.part; worn.remove(d.part)
        for ((k, o) in d.rest.withIndex()) { if (o == null || k >= so.mesh.pieces.size || worn[k]?.looks(o) == true) continue; worn[k] = o
            aside(o) { val all = IRect(0, 0, o.w, o.h); val t = Tex(o.w, o.h, cf); composite(all, t, true, o); so.finish(k, o.metal, o.rough); val m = if (o.hasMaterial) Tex(o.w, o.h, cf).also { materials(o, it, all) } else null; so.changed(t, m, all, k); t.release(); m?.release() } } }
    /** Applica [f] al disegno di ogni parte. */
    private fun everywhere(d: Doc, f: (Doc) -> Doc): Doc = f(d).let { n -> if (d.rest.isEmpty()) n else n.copy(rest = d.rest.map { o -> o?.let { aside(it, f) } }) }
    /** Colori e materiali di ogni parte, uno alla volta, senza i livelli privati. */
    fun renderSheets(cb: (Int, Bitmap, Bitmap?) -> Unit) = post { val d = doc ?: return@post; d.sheets.forEachIndexed { k, o -> fun one(q: Doc) { val t = Tex(q.w, q.h, cf); composite(IRect(0, 0, q.w, q.h), t, true, q); val b = bitmap(t); t.release(); cb(k, b, finishOf(q)) }; if (o === d) one(d.hiding()) else aside(o.hiding()) { one(it) } } }
    /** Unendo colori e materiali non resterebbe né l'uno né l'altro. */
    private fun mixed(ls: List<Layer>): Boolean { val m = ls.any { it.material } && ls.any { !it.material }; if (m) main.post { onError(tr("Un livello di materiale non si può unire a uno di colore")) }; return m }

    /** Disegna lo schermo; se si sta guardando il modello, ne restituisce l'immagine. */
    private fun present(): Tex? {
        glBindFramebuffer(GL_FRAMEBUFFER, 0); glViewport(0, 0, sw, sh); glDisable(GL_SCISSOR_TEST); glDisable(GL_BLEND)
        val d = doc; val bg = background; val so = solid; val ca = cam
        val c = if (d != null && so != null && ca == null && d.active.material) shineTex ?: comp else comp // in piano, di un livello di materiale si vede il materiale
        if (d == null || c == null) { glClearColor(bg[0], bg[1], bg[2], 1f); glClear(GL_COLOR_BUFFER_BIT); return null }
        if (so != null && ca != null) { so.veil = veil; val chosen = sel != null && maskVisible && floatTex == null; if (chosen && selNew) { so.select(sel); selNew = false } else if (sel == null) { so.select(null); selNew = true }
            so.look(ca, sw, sh); val t = so.render(bg, chosen); glBindFramebuffer(GL_FRAMEBUFFER, 0); glViewport(0, 0, sw, sh); rect(prog(Shaders.SHOW_FS).tex("uTex", 0, t).f("uH", sh.toFloat()), IRect(0, 0, sw, sh), sw, sh); return t }
        val g = guide; val pr = press?.takeIf { proofOn && d.space.cmyk }
        if (pr != null && lut == null) lut = Lut3(pr.proof, Cmyk.GRID)
        val twin = twinTex; val seen = sel != null && maskVisible && floatTex == null && twin == null
        val p = prog(Shaders.PRESENT_FS).tex("uTex", 0, c).tex("uSel", 1, sel).m3("uInv", viewInv).f("uScreen", sw.toFloat(), sh.toFloat())
            .f("uCanvas", d.w.toFloat(), d.h.toFloat()).f("uScale", viewScale).f("uBg", bg[0], bg[1], bg[2]).i("uHasSel", seen).f("uVeil", veil)
            .i("uNearest", viewScale > 3f).i("uGuide", g.type.ordinal).i("uSym", g.sym.ordinal)
        if (g.type != GuideType.NONE) p.f("uGStep", g.step).f("uGAng", g.angle).f("uGAlpha", g.alpha).f("uGThick", g.thickness).f("uGC", g.cx, g.cy)
            .f("uGCol", (g.color shr 16 and 255) / 255f, (g.color shr 8 and 255) / 255f, (g.color and 255) / 255f).i("uVpN", g.vps.size)
            .v2("uVp[0]", FloatArray(6) { val v = g.vps.getOrNull(it / 2); if (v == null) 0f else if (it % 2 == 0) v.first else v.second })
        p.i("uLut", 5).i("uProof", pr != null).i("uP3", d.space.p3 && !egl.p3).i("uDeep", d.depth == 16); if (pr != null) lut!!.bind(p, "uLut", 5)
        rect(p, IRect(0, 0, sw, sh), sw, sh)
        if (twin != null) { val k = min(d.w / twin.w.toFloat(), d.h / twin.h.toFloat()); val ox = (d.w - twin.w * k) / 2; val oy = (d.h - twin.h * k) / 2; val m = viewInv.copyOf(); for (i in 0..1) { m[i] /= k; m[i + 3] /= k }; m[6] = (m[6] - ox) / k; m[7] = (m[7] - oy) / k
            glEnable(GL_SCISSOR_TEST); glScissor(0, 0, (split * sw).toInt().coerceIn(0, sw), sh); p.tex("uTex", 0, twin).m3("uInv", m).f("uCanvas", twin.w.toFloat(), twin.h.toFloat()).f("uScale", viewScale * k).i("uNearest", viewScale * k > 3f).i("uGuide", 0).i("uSym", 0)
            rect(p, IRect(0, 0, sw, sh), sw, sh); glDisable(GL_SCISSOR_TEST); return null }
        so?.outline(viewInv, d.w, d.h, sw, sh); return null
    }

    // ---- confronto con un'altra versione ----
    private var twinTex: Tex? = null
    /** Fin dove, da sinistra, si vede l'altra versione: da 0 a 1 dello schermo. */
    @Volatile var split = .5f; set(v) { field = v; requestFrame() }
    /** A sinistra di [split] si vede [o], alla stessa grandezza; nullo per smettere. Risponde falso se non ce la fa. */
    fun compare(o: Doc?, cb: (Boolean) -> Unit = {}) = post { twinTex?.release(); twinTex = null; val d = doc
        val ok = d != null && o != null && runCatching { twinTex = aside(o.sheets.getOrElse(d.part) { o }) { q -> Tex(q.w, q.h, cf).also { composite(IRect(0, 0, q.w, q.h), it, true, q) } } }.onFailure { Log.e("ProDraw", "confronto", it) }.isSuccess; schedule(); reply(cb, ok) }
    /** Il disegno diventa [o], in un passo che si può annullare. */
    fun become(o: Doc, cb: (Boolean) -> Unit) = post { val d = doc; if (d == null || busy() || o.depth == 16 && !deepSupported) return@post reply(cb, false); push(if (o.part != d.part && d.part in o.rest.indices) o.turned(d.part) else o); reply(cb, true) }

    // ---- modello 3D ----
    private var solid: Solid? = null
    private var cam: Cam? = null
    /** La selezione è cambiata da quando il modello l'ha ricevuta. */
    private var selNew = true
    /** Il punto di vista è cambiato mentre qualcosa è appoggiato sul modello. */
    private var turned = false
    /** Il modello, se si sta lavorando su quello e non sulla texture in piano. */
    private val on3d get() = solid?.takeIf { cam != null }
    private fun aim(so: Solid, c: Cam = cam!!, w: Int = sw, h: Int = sh) { so.look(c, w, h); so.aim() }
    /** Quanto le istantanee del modello sono più fitte dello schermo, senza esagerare con la memoria. */
    private fun sharp(w: Int = sw, h: Int = sh) = Math.sqrt(16e6 / (w.toDouble() * h)).coerceIn(1.0, 2.0).toFloat().coerceAtMost(maxTexture.toFloat() / max(w, h))
    private fun follow() { val m = floatMesh
        if (floatCam != null && m != null && on3d != null) { renderFloat(m, floatInterp); invalidateAll() }
        else if (fxShot != null) filter?.let { f -> if (!fxStale) { fxStale = true; publish(false) }; if (f.kind == Filter.PERSPECTIVE) fxArgs?.let { (v, k) -> runFilter(f.kind, v, k, null); invalidateAll() } } }
    /** Il modello su cui la tela fa da texture. */
    fun setModel(m: Mesh?) = post { solid?.release(); worn.clear(); solid = m?.let { Solid(it, this) }; selNew = true; if (m == null) cam = null; doc?.let(::dress); invalidateAll(); schedule() }
    /** Lo stesso modello in un'altra posa. */
    fun setPose(m: Mesh) = post { solid?.let { it.reshape(m); schedule() } }
    /** Punto di vista; nullo per vedere la texture in piano. */
    fun setCam(c: Cam?) = post { if (live == null && !((floatTex != null || filter != null) && (c == null) != (cam == null))) { val n = c.takeIf { solid != null }; if (n != cam) turned = true; cam = n }; schedule() }
    /** Dove cade sulla tela un punto dello schermo, se si sta guardando il modello. */
    /** Le parti davanti a quella attiva non la coprono. */
    @Volatile var through = false; set(v) { if (field == v) return; field = v; post { invalidateAll() } }
    private fun onCanvas(x: Float, y: Float): V? { val s = solid; val c = cam; val d = doc!!; if (s == null || c == null) return V(x, y); return c.strike(s.mesh, x, y, sw, sh, hidden = d.unseen(through))?.takeIf { it.first == d.part }?.second?.let { V((it.x * d.w).coerceIn(0f, d.w - 1f), (it.y * d.h).coerceIn(0f, d.h - 1f)) } }
    /** Il modello dipinto, su sfondo trasparente e senza i livelli privati. */
    fun picture(w: Int, h: Int, view: Cam, cb: (Bitmap?) -> Unit) = post { val s = solid; val d = doc; if (s == null || d == null) return@post cb(null); if (!dirty.isEmpty) { refresh(); schedule() }; val own = bare(d); val b = runCatching { s.picture(own, w, h, view) { bitmap(it) } }.getOrNull(); own.values.forEach { it.release() }; cb(b) }
    /** Le texture delle parti che hanno livelli privati, senza. */
    private fun bare(d: Doc): Map<Int, Tex> { val m = HashMap<Int, Tex>(); fun put(k: Int, o: Doc) { m[k] = Tex(o.w, o.h, cf).also { composite(IRect(0, 0, o.w, o.h), it, true, o) } }; d.sheets.forEachIndexed { k, o -> if (o.hasSecret) { if (o === d) put(k, d.hiding()) else aside(o.hiding()) { put(k, it) } } }; return m }
    /** Il modello che si muove, un'immagine alla volta e senza i livelli privati: [shape] è la posa. Alla fine serve [reelEnd]. */
    fun reel(shape: Mesh, w: Int, h: Int, view: Cam, background: Boolean, cb: (Bitmap?) -> Unit) = post { cb(runCatching { val s = solid!!; if (!dirty.isEmpty) { refresh(); schedule() }; if (reelTex == null) reelTex = bare(doc!!); s.reshape(shape); s.film(reelTex!!, w, h, view, if (background) this.background else null) { bitmap(it) } }.onFailure { Log.e("ProDraw", "reel", it) }.getOrNull()) }
    private var reelTex: Map<Int, Tex>? = null
    fun reelEnd(shape: Mesh?) = post { reelTex?.values?.forEach { it.release() }; reelTex = null; solid?.cut(); if (shape != null) solid?.reshape(shape); schedule() }

    private class Film(val t: Tex) { var seen = 0L }
    private val films = HashMap<Int, Film>()
    /** Il modello con [b] come texture: un'immagine del time-lapse. Finito il video serve [filmEnd]. */
    fun film(b: Bitmap, w: Int, h: Int, c: Cam, cb: (Bitmap?) -> Unit) = film(mapOf(0 to b), w, h, c, cb)
    /** [sheets]: la texture di ogni parte; quelle che mancano restano come sono adesso. */
    fun film(sheets: Map<Int, Bitmap>, w: Int, h: Int, c: Cam, cb: (Bitmap?) -> Unit) = post { cb(runCatching { val s = solid!!; if (!dirty.isEmpty) { refresh(); schedule() }
        for ((k, b) in sheets) { val f = films[k]?.takeIf { it.t.w == b.width && it.t.h == b.height } ?: Film(Tex(b.width, b.height, Fmt.RGBA8)).also { films.put(k, it)?.t?.release() }; val now = (System.identityHashCode(b).toLong() shl 32) or (b.generationId.toLong() and 0xFFFFFFFFL)
            if (f.seen != now) { val bb = ByteBuffer.allocateDirect(b.rowBytes * b.height); b.copyPixelsToBuffer(bb); bb.flip(); f.t.upload(0, 0, f.t.w, f.t.h, bb); f.seen = now } }
        s.film(sheets.keys.associateWith { films.getValue(it).t }, w, h, c, background) { bitmap(it, cs = SRGB) } }.onFailure { Log.e("ProDraw", "film", it) }.getOrNull()) }
    private fun freeFilms() { films.values.forEach { it.t.release() }; films.clear() }
    fun filmEnd() = post { solid?.cut(); freeFilms() }

    // ---- anteprima di stampa ----
    private var press: Press? = null
    private var lut: Lut3? = null
    @Volatile var proofOn = true
    fun setPress(p: Press?) = post { press = p; lut?.release(); lut = null; schedule() }

    internal fun rect(p: Program, r: IRect, w: Int, h: Int) {
        p.f("uRect", r.l.toFloat(), r.t.toFloat(), r.r.toFloat(), r.b.toFloat()).f("uSize", w.toFloat(), h.toFloat())
        glDrawArrays(GL_TRIANGLE_STRIP, 0, 4)
    }

    // ==== composizione ====

    /** Fotogramma mostrato durante la riproduzione, -1 mentre si disegna. */
    private var showing = -1
    fun showFrame(k: Int) = post { if (showing != k) { showing = k; invalidateAll() } }

    /** Il fotogramma [k] tra lo sfondo e il primo piano fissi; con [onion] sotto si intravedono i vicini. */
    private fun composeFrame(d: Doc, k: Int, target: Tex, r: IRect, onion: Boolean) {
        val a = d.anim!!; val f = d.frames; val cur = f.getOrNull(k) ?: return; val back = d.backFrame; val front = d.frontFrame
        back?.let { compose(it.nodes, target, r, 0) }
        if (cur !== back && cur !== front) {
            if (onion) for (n in a.onion downTo 1) for (i in intArrayOf(k - n, k + n)) { val o = f.getOrNull(i)?.takeIf { it !== back && it !== front && it.shown } ?: continue
                val h = helper(0); h.clear(rect = r); compose(o.nodes, h, r, 1); target.bindFbo(); glEnable(GL_BLEND); glBlendEquation(GL_FUNC_ADD); glBlendFunc(GL_ONE, GL_ONE_MINUS_SRC_ALPHA)
                val p = prog(Shaders.ONION_FS).tex("uTex", 0, h).f("uAlpha", a.onionAlpha * (1f - (n - 1f) / a.onion)).i("uOn", a.tint); if (i < k) p.f("uTint", .93f, .25f, .22f) else p.f("uTint", .1f, .62f, .35f)
                rect(p, r, target.w, target.h); glDisable(GL_BLEND) }
            compose(cur.nodes, target, r, 0)
        }
        front?.let { compose(it.nodes, target, r, 0) }
    }

    private fun composite(area: IRect, target: Tex = comp!!, withBackground: Boolean = true, d: Doc = doc!!, onion: Boolean = false, frame: Int = d.frameIndex) {
        val r = area.clip(d.w, d.h); if (r.isEmpty) return
        if (withBackground && d.backgroundVisible) { val b = d.background; target.clear((b shr 16 and 255) / 255f, (b shr 8 and 255) / 255f, (b and 255) / 255f, 1f, r) }
        else target.clear(rect = r)
        if (d.framed) composeFrame(d, frame, target, r, onion) else compose(d.paintTree, target, r, 0)
    }

    private fun helper(depth: Int): Tex { val d = doc!!; while (groups.size <= depth) groups += Tex(d.w, d.h, cf); return groups[depth] }

    /** Disegna i nodi dal basso. Un gruppo passante va dritto su [target]; gli altri passano da una tela d'appoggio. */
    private fun compose(nodes: List<Node>, target: Tex, r: IRect, depth: Int) {
        var i = 0
        while (i < nodes.size) {
            val base = nodes[i]; var j = i + 1
            while (j < nodes.size && nodes[j].clip) j++
            val clips = nodes.subList(i + 1, j).filter { it.shown }
            if (base.shown) {
                if (clips.isEmpty() && base is Node.Leaf) drawLayer(base.layer, target, r, base.blend, base.opacity, false)
                else if (clips.isEmpty() && base is Node.Branch && base.group.blend == null && base.opacity >= 1f) compose(base.children, target, r, depth)
                else {
                    val g = helper(depth); g.clear(rect = r); content(base, g, r, depth + 1)
                    for (c in clips) drawLayer((c as Node.Leaf).layer, g, r, c.blend, c.opacity, true)
                    drawTex(g, target, r, base.blend, base.opacity)
                }
            }
            i = j
        }
    }

    /** Il contenuto di un nodo, senza la sua opacità e la sua fusione. */
    private fun content(n: Node, target: Tex, r: IRect, depth: Int) = when (n) { is Node.Leaf -> drawLayer(n.layer, target, r, Blend.NORMAL, 1f, false); is Node.Branch -> compose(n.children, target, r, depth) }

    private fun drawLayer(l: Layer, target: Tex, r: IRect, blend: Blend, opacity: Float, atop: Boolean) {
        val g = gpu[l.id] ?: return; val o = over[l.id]
        val st = live?.takeIf { (it.layerId == l.id || it.mateId == l.id) && it.mode != 3 }; val mate = st != null && st.mateId == l.id
        val f = filter?.takeIf { it.paint && l.id == overId }
        if (f != null) { blendInto(target, r, blend, opacity, atop) { it.tex("uLayer", 0, g.color); layerUniforms(it, g, l.maskOn, st, f) }; return }
        blendInto(target, r, blend, opacity, atop) { it.tex("uLayer", 0, o?.color ?: g.color); layerUniforms(it, if (o?.mask != null) o else g, l.maskOn, st, mate = mate) }
    }

    private fun drawTex(t: Tex, target: Tex, r: IRect, blend: Blend, opacity: Float) =
        blendInto(target, r, blend, opacity, false) { it.tex("uLayer", 0, t); layerUniforms(it, null, false, null) }

    private fun layerUniforms(p: Program, g: GpuLayer?, maskOn: Boolean, st: Live?, fx: Fx? = null, mate: Boolean = false) {
        val m = g?.mask?.takeIf { maskOn }; val pair = st?.takeIf { it.spec2 != null }
        p.tex("uDual", 5, if (pair != null) stroke2 else null).i("uDualMode", pair?.dualMode ?: 0)
            .tex("uFx", 6, if (fx != null) over[overId]!!.color else null).tex("uFxMask", 7, fx?.mask).i("uFxOn", fx != null)
        p.tex("uMask", 1, m).i("uHasMask", m != null).tex("uStroke", 2, if (st != null) stroke else null).i("uStrokeMode", st?.mode ?: 0).i("uStrokeBlend", if (mate) 0 else st?.blend ?: 0)
            .tex("uSel", 3, sel).i("uHasSel", sel != null).i("uOnMask", st?.onMask == true).i("uAlphaLock", st?.alphaLock == true && !mate).i("uFlatOn", mate || st?.flat == true)
        if (st != null && (mate || st.flat)) { val b = st.spec!!.brush; val own = b.on(P.MATTER); val two = b.on(P.MATTER_SPLIT); fun grain(n: String, how: Float) = if (own && how > 0f) tipTex(grainTex, n.ifEmpty { b.grain }, false) else null
            val gm = grain(b.sheen, b[P.METAL_GRAIN]); val gr = if (two) grain(b.burr, b[P.ROUGH_GRAIN]) else grain(b.sheen, b[P.ROUGH_GRAIN])
            p.tex("uSheenTex", 8, gm).tex("uBurrTex", 9, gr).f("uSheen", if (gm != null) b[P.METAL_GRAIN] else 0f, if (gr != null) b[P.ROUGH_GRAIN] else 0f, b[P.MATTER_SCALE]).f("uBurr", b[if (two) P.ROUGH_SCALE else P.MATTER_SCALE]) } else p.tex("uSheenTex", 8, null).tex("uBurrTex", 9, null)
        if (st != null && (mate || st.flat)) st.mateColor.let { c -> p.f("uFlatC", (c shr 16 and 255) / 255f, (c shr 8 and 255) / 255f, (c and 255) / 255f) }
        p.f("uCut", st?.cut ?: 0f).i("uLumi", st?.lumi == true && !st.onMask && !mate && !st.flat); p.f("uBurn", if (st == null || st.onMask || mate || st.flat) 0f else st.burn).i("uBurnMode", st?.burnMode ?: 1).f("uBurnR", st?.burnRadius ?: 1f)
            .f("uStrokeOpacity", st?.opacity ?: 1f).f("uWetEdge", st?.wetEdge ?: 0f).f("uEdgeR", st?.edgeRadius ?: 0f).f("uClone", st?.cloneX ?: 0f, st?.cloneY ?: 0f)
    }

    private inline fun blendInto(target: Tex, r: IRect, blend: Blend, opacity: Float, atop: Boolean, setup: (Program) -> Unit) {
        val simple = blend == Blend.NORMAL && !atop
        if (!simple) tmp!!.copyFrom(target, r)
        target.bindFbo()
        if (simple) { glEnable(GL_BLEND); glBlendEquation(GL_FUNC_ADD); glBlendFunc(GL_ONE, GL_ONE_MINUS_SRC_ALPHA) } else glDisable(GL_BLEND)
        val p = prog(Shaders.LAYER_FS); setup(p)
        p.tex("uBack", 4, if (simple) null else tmp).i("uMode", blend.id).i("uAtop", atop).f("uOpacity", opacity).i("uOut", if (simple) 3 else 0)
        rect(p, r, target.w, target.h)
        glDisable(GL_BLEND)
    }

    // ==== sincronizzazione documento -> GPU ====

    private fun direct(n: Int) = (scratch.takeIf { it.capacity() >= n } ?: ByteBuffer.allocateDirect(n).order(ByteOrder.nativeOrder()).also { scratch = it }).apply { clear(); limit(n) }
    private var scratch: ByteBuffer = ByteBuffer.allocateDirect(TILE * TILE * 4).order(ByteOrder.nativeOrder())

    private fun uploadTile(t: Tex, r: IRect, tile: Tile?) {
        if (tile == null) { t.clear(rect = r); return }
        val b = tile.raw(); val bb = direct(b.size); bb.put(b); bb.flip()
        t.upload(r.l, r.t, r.w, r.h, bb)
    }

    internal fun readPixels(t: Tex, r: IRect): ByteArray {
        if (t.fmt == Fmt.RGBA16F) return readHalf(t, r)
        t.bindFbo(); val n = r.w * r.h * 4; val bb = direct(n)
        glReadPixels(r.l, r.t, r.w, r.h, GL_RGBA, GL_UNSIGNED_BYTE, bb)
        val o = ByteArray(n); bb.position(0); bb.get(o)
        if (t.fmt != Fmt.R8) return o
        return ByteArray(r.w * r.h) { o[it * 4] }
    }

    private var halfRead: Boolean? = null
    private fun readHalf(t: Tex, r: IRect): ByteArray {
        t.bindFbo(); val n = r.w * r.h * 4
        val ok = halfRead ?: IntArray(2).let { v -> glGetIntegerv(GL_IMPLEMENTATION_COLOR_READ_FORMAT, v, 0); glGetIntegerv(GL_IMPLEMENTATION_COLOR_READ_TYPE, v, 1); v[0] == GL_RGBA && v[1] == GL_HALF_FLOAT }.also { halfRead = it }
        val bb = direct(n * if (ok) 2 else 4); glReadPixels(r.l, r.t, r.w, r.h, GL_RGBA, if (ok) GL_HALF_FLOAT else GL_FLOAT, bb); bb.position(0)
        if (!ok) return Half.pack(bb, n)
        return ByteArray(n * 2).also { bb.get(it) }
    }

    /** Pixel a 8 bit qualunque sia il formato: per riempimento, selezione automatica, contagocce e miniature. */
    private fun read8(t: Tex, r: IRect): ByteArray {
        if (t.fmt != Fmt.RGBA16F) return readPixels(t, r)
        val q = Tex(r.w, r.h, Fmt.RGBA8); q.grab(t, r); return readPixels(q, IRect(0, 0, r.w, r.h)).also { q.release() }
    }

    /** Avvisa e risponde vero se tra i livelli ce n'è uno bloccato. */
    private fun locked(ls: List<Layer>): Boolean { val l = ls.firstOrNull { it.locked } ?: return false; main.post { onError(lockedText(l)) }; return true }
    /** Toccando i pixel un testo smette di essere modificabile. */
    private fun warnText(l: Layer) { if (l.text != null) main.post { onError(tr("Il testo è diventato un'immagine. Annulla per tornare a modificarlo")) } }

    private fun sync(old: Doc?, new: Doc) {
        val resized = old == null || old.w != new.w || old.h != new.h || old.depth != new.depth || comp == null
        // La parte appena lasciata è già vestita, se la sua ultima modifica è già stata disegnata.
        if (old != null && old.part != new.part) { if (dirty.isEmpty) worn[old.part] = old; dirty = IRect.EMPTY; lapseFull = true; lapseArea = IRect.EMPTY; again = null }
        if (resized) {
            for (g in gpu.values) { g.color.release(); g.mask?.release() }
            gpu.clear(); (listOf(comp, tmp, stroke, stroke2, sel, shineTex) + groups).forEach { it?.release() }
            shineTex = null; groups.clear(); sel = null; stroke2 = null
            comp = Tex(new.w, new.h, cf); tmp = Tex(new.w, new.h, cf)
            stroke = Tex(new.w, new.h, if (halfFloat) Fmt.RGBA16F else Fmt.RGBA8).apply { clear() }
        }
        val ids = new.layers.map { it.id }.toSet()
        gpu.keys.filter { it !in ids }.forEach { k -> gpu.remove(k)!!.let { it.color.release(); it.mask?.release() } }
        var area = if (resized) IRect(0, 0, new.w, new.h) else IRect.EMPTY
        for (l in new.layers) {
            val fresh = l.id !in gpu
            val g = gpu.getOrPut(l.id) { GpuLayer(Tex(new.w, new.h, cf).apply { clear() }) }
            val prev = if (fresh || resized) null else old!!.layers.firstOrNull { it.id == l.id }
            for (i in l.tiles.indices) if (l.tiles[i] !== prev?.tiles?.get(i)) { val r = new.tileRect(i); uploadTile(g.color, r, l.tiles[i]); area = area.union(r) }
            if (l.mask == null) { g.mask?.release(); g.mask = null }
            else {
                val had = g.mask != null && prev?.mask != null
                val m = g.mask ?: Tex(new.w, new.h, Fmt.R8).apply { clear() }.also { g.mask = it }
                for (i in l.mask.indices) if (!had || l.mask[i] !== prev!!.mask!![i]) { val r = new.tileRect(i); uploadTile(m, r, l.mask[i]); area = area.union(r) }
            }
        }
        if (resized || old!!.selection !== new.selection) uploadSelection(new)
        // Se cambia l'elenco o una proprietà dei livelli va ricomposta tutta la tela.
        val same = !resized && old!!.background == new.background && old.metal == new.metal && old.rough == new.rough && old.backgroundVisible == new.backgroundVisible && old.layers.size == new.layers.size &&
            old.layers.zip(new.layers).all { (a, b) -> a.id == b.id && a.visible == b.visible && a.opacity == b.opacity && a.blend == b.blend && a.clip == b.clip && a.maskOn == b.maskOn && a.material == b.material && a.group == b.group && (a.mask == null) == (b.mask == null) } &&
            (old.anim == new.anim || !old.framed && !new.framed) && (!new.framed || old.frameIndex == new.frameIndex) && old.groups.map { it.copy(name = "", open = true) } == new.groups.map { it.copy(name = "", open = true) }
        dress(new); invalidate(if (same) area else IRect(0, 0, new.w, new.h))
        schedule()
    }

    private fun uploadSelection(d: Doc) {
        val s = d.selection; selNew = true
        if (s == null) { sel?.release(); sel = null; return }
        whole(sel ?: Tex(d.w, d.h, Fmt.R8).also { sel = it }, s)
    }

    /** Carica una maschera grande come la tela. */
    private fun whole(t: Tex, s: Tile) = whole(t, s.raw())
    private fun whole(t: Tex, raw: ByteArray) {
        val bb = direct(raw.size); bb.put(raw); bb.flip(); t.upload(0, 0, t.w, t.h, bb)
        if (scratch.capacity() > 1 shl 20) scratch = ByteBuffer.allocateDirect(TILE * TILE * 4).order(ByteOrder.nativeOrder())
    }

    /** Rilegge dalla GPU i riquadri toccati e li mette nel documento. */
    private fun capture(d: Doc, id: Int, onMask: Boolean, touched: BitSet?): Doc = d.update(id) { l ->
        val g = gpu[id]!!; val src = if (onMask) g.mask!! else g.color
        val tiles = (if (onMask) l.mask!! else l.tiles).copyOf()
        for (i in tiles.indices) if (touched == null || touched[i]) tiles[i] = Tile.of(readPixels(src, d.tileRect(i)))
        if (onMask) l.copy(mask = tiles) else l.copy(tiles = tiles, text = null)
    }

    // ==== cronologia ====

    private fun tilesOf(d: Doc): Sequence<Tile> = own(d) + d.rest.asSequence().filterNotNull().flatMap { own(it) }
    private fun own(d: Doc) = d.layers.asSequence().flatMap { it.tiles.asSequence() + (it.mask?.asSequence() ?: emptySequence()) + (it.traces?.tiles?.asSequence() ?: emptySequence()) }.filterNotNull() + listOfNotNull(d.selection) + d.saved.asSequence().mapNotNull { it.tiles[0] }

    /** I riquadri di [a] che non stanno in [b]. */
    private fun only(a: Doc, b: Doc): List<Tile> { val keep = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<Tile, Boolean>()); tilesOf(b).forEach { keep.add(it) }; return tilesOf(a).filter { it !in keep }.toList() }

    /** Conferma un nuovo stato. Con la stessa [key] consecutiva i cambi continui di un cursore valgono un solo passo. */
    private fun push(new: Doc, key: String? = null, uploaded: Boolean = false) {
        val old = doc ?: return
        if (key == null || key != coalesceKey || undo.isEmpty()) {
            undo.addLast(Step(old, only(old, new))); stepNo++
        }
        coalesceKey = key
        redo.clear(); trim()
        doc = new; new.selection?.let { lastSel = new.part to it }
        if (!uploaded) sync(old, new)
        publish()
    }

    /** In memoria restano solo i passi più vicini; gli altri vanno su disco e si perdono solo oltre [MAX_UNDO] passi o a spazio finito. */
    private fun trim() {
        while (undo.size > MAX_UNDO) undo.removeFirst()
        if (swap.failed) { // niente disco: si torna al limite della memoria
            var total = undo.sumOf { s -> s.dropped.sumOf { it.size.toLong() } }; val budget = Runtime.getRuntime().maxMemory() / 3
            while (undo.size > 5 && total > budget) total -= undo.removeFirst().dropped.sumOf { it.size.toLong() }
            return
        }
        cool(undo)
        var disk = undo.sumOf { it.disk }; while (undo.size > 5 && disk > swap.limit) disk -= undo.removeFirst().disk
    }

    private fun cool(q: ArrayDeque<Step>) {
        var hot = 0L
        for (s in q.asReversed()) {
            if (s.cold) break
            hot += s.dropped.sumOf { it.size.toLong() }
            if (hot > hotBudget) { s.cold = true; Tile.background { var n = 0L; for (t in s.dropped) n += t.spill(swap); s.disk = n } }
        }
    }
    var hotBudget = Runtime.getRuntime().maxMemory() / 10

    private fun publish(changed: Boolean = true) {
        if (changed) { rev++; if (lapse != null) { lapseWant = true; schedule() } }
        val f = filter?.takeIf { it.paint }; val liq = filter?.kind == Filter.LIQUIFY
        _state.value = EngineState(doc, if (liq) liqSteps.canUndo && !fxStale else if (f != null) f.steps.isNotEmpty() else undo.isNotEmpty(), if (liq) liqSteps.canRedo && !fxStale else f == null && redo.isNotEmpty(), rev)
        gl.removeCallbacks(thumbTask); gl.postDelayed(thumbTask, 180)
    }

    fun undo() = post { if (filter?.paint == true && live == null) fxUndo(); if (busy()) return@post; travel(undo, redo) }
    fun redo() = post { if (busy()) return@post; travel(redo, undo) }

    private fun travel(from: ArrayDeque<Step>, to: ArrayDeque<Step>) {
        val s = from.removeLastOrNull() ?: return; val cur = doc!!
        val new = s.doc ?: replay(s.shift!!); to.addLast(Step(cur, only(cur, new))); cool(to); doc = new; coalesceKey = null
        val gone = if (from === undo) { stepNo--; lapseBack() } else { stepNo++; false }
        if (s.doc != null) sync(cur, new) else invalidateAll(); publish(); if (gone) { lapseArea = IRect.EMPTY; lapseWant = false }
    }

    // ==== time-lapse ====

    private var lapse: Lapse? = null
    /** Parte della tela cambiata dall'ultimo scatto. */
    private var lapseArea = IRect.EMPTY
    private var lapseWant = false
    private var lapseFull = true
    private var lapseSize = Triple(0, 0, 0)
    /** Posizione nella cronologia, e a quale posizione corrisponde ogni scatto di questa sessione. */
    private var stepNo = 0
    private val lapseSteps = ArrayList<Pair<Int, IRect>>()

    /** Da qui in poi ogni modifica lascia uno scatto in [l]; nullo per smettere. */
    fun record(l: Lapse?) = post { lapse?.close(); lapse = l; lapseArea = IRect.EMPTY; lapseWant = false; lapseFull = true; lapseSteps.clear() }

    /** Annullando, gli scatti dei passi annullati spariscono. Vero se la registrazione è già allo stato giusto. */
    private fun lapseBack(): Boolean {
        val l = lapse ?: return false; var n = 0; var a = IRect.EMPTY
        while (lapseSteps.isNotEmpty() && lapseSteps.last().first > stepNo) { a = a.union(lapseSteps.removeAt(lapseSteps.lastIndex).second); n++ }
        if (n > 0) l.drop(n); if (lapseSteps.isEmpty()) lapseFull = true
        if (n > 0 && lapseSteps.lastOrNull()?.first == stepNo && !lapseWant) return true
        lapseArea = lapseArea.union(a); return false
    }

    /** Fotografa in piccolo ciò che è cambiato. I livelli privati e i fotogrammi vicini non entrano nel video. */
    private fun shoot() {
        val l = lapse ?: return; val d = doc ?: return; if (!lapseWant || filter != null || floatTex != null || showing >= 0) return
        lapseWant = false; if (lapseArea.isEmpty) return
        val (w, h) = Lapse.size(d.w, d.h, l.quality); val size = Triple(w, h, d.part); val full = lapseFull || lapseSize != size || lapseSteps.size % Lapse.KEY == 0; val kx = w.toFloat() / d.w; val ky = h.toFloat() / d.h; val g = 16
        val r = if (full) IRect(0, 0, w, h) else IRect(((lapseArea.l * kx).toInt() - 1) / g * g, ((lapseArea.t * ky).toInt() - 1) / g * g, ((lapseArea.r * kx).toInt() + 1 + g) / g * g, ((lapseArea.b * ky).toInt() + 1 + g) / g * g).clip(w, h)
        val own = d.hasSecret || d.framed; val src = if (own) Tex(d.w, d.h, cf).also { composite(IRect((r.l / kx).toInt() - 4, (r.t / ky).toInt() - 4, (r.r / kx).toInt() + 5, (r.b / ky).toInt() + 5), it, true, d.hiding()) } else comp!!
        val t = Tex(r.w, r.h, Fmt.RGBA8); t.bindFbo(); glDisable(GL_BLEND)
        rect(prog(Shaders.LAPSE_FS).tex("uTex", 0, src).f("uOutSize", w.toFloat(), h.toFloat()).f("uOff", r.l.toFloat(), r.t.toFloat()).i("uP3", d.space.p3), IRect(0, 0, r.w, r.h), r.w, r.h)
        l.add(readPixels(t, IRect(0, 0, r.w, r.h)), w, h, r, full, cam?.let { floatArrayOf(it.yaw, it.pitch, it.zoom, it.px, it.py, it.light.toFloat()) }, d.part); t.release(); if (own) src.release()
        lapseSteps += stepNo to lapseArea; lapseArea = IRect.EMPTY; lapseFull = false; lapseSize = size
    }

    private fun busy() = live != null || filter != null || floatTex != null

    // ==== documento ====

    fun open(d: Doc, g: Guide = Guide(), done: () -> Unit = {}) = post {
        undo.clear(); redo.clear(); swap.reset(); coalesceKey = null; lastSel = d.selection?.let { d.part to it }; live = null; again = null; filter?.mask?.release(); filter = null; freeFloat(); showing = -1; stepNo = 0; solid?.release(); solid = null; cam = null; lapse?.close(); lapse = null; worn.clear(); freeFilms()
        _thumbs.value = emptyMap(); thumbSource.clear()
        guide = g; doc = d; sync(null, d); rev = 0; publish(false); reply({ _: Unit -> done() }, Unit)
    }

    fun close() = post {
        for (g in gpu.values) { g.color.release(); g.mask?.release() }
        gpu.clear(); (listOf(comp, tmp, stroke, stroke2, sel, shineTex, predTex, fxTmp, filter?.mask) + groups).forEach { it?.release() }
        comp = null; tmp = null; shineTex = null; twinTex?.release(); twinTex = null; freeFilms(); worn.clear(); groups.clear(); predTex = null; predRect = IRect.EMPTY; fxTmp = null; stroke = null; stroke2 = null; sel = null; again = null; freeFloat()
        doc = null; undo.clear(); redo.clear(); swap.reset(); live = null; filter = null; showing = -1; lapse?.close(); lapse = null; solid?.release(); solid = null; cam = null; publish(false)
    }

    /** Modifica le proprietà del documento (livelli, sfondo...). La funzione gira sul thread del motore. */
    fun edit(key: String? = null, f: (Doc) -> Doc?) = post {
        val d = doc ?: return@post; if (busy()) return@post
        f(d)?.let { if (it !== d) push(it, key) }
    }

    /** Come [edit] ma senza creare un passo di annullamento, per esempio per scegliere il livello attivo. */
    fun touch(f: (Doc) -> Doc) = post { val d = doc ?: return@post; if (busy()) return@post; val n = f(d); doc = n; sync(d, n); publish() }

    fun maxLayers(w: Int, h: Int, depth: Int = doc?.depth ?: 8): Int {
        val mi = ActivityManager.MemoryInfo(); (app.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(mi)
        return ((mi.totalMem * .33 / (w.toLong() * h * (if (depth == 16) 8 else 4))).toInt() - 6).coerceIn(2, 200)
    }

    private fun emptyTiles(d: Doc) = arrayOfNulls<Tile>(d.tileCount)
    private fun nextId(d: Doc) = d.nextId()
    private fun room(d: Doc, more: Int = 1): Boolean { val ok = d.layers.size + more <= maxLayers(d.w, d.h, d.depth); if (!ok) main.post { onError(tr("Hai raggiunto il numero massimo di livelli per questa tela")) }; return ok }
    private fun Doc.insertAbove(l: Layer) = copy(layers = layers.toMutableList().apply { add(activeIndex + 1, l.copy(group = active.group)) }, activeId = l.id, editMask = false)

    fun addFrame() = edit { d -> if (!room(d)) null else d.addingFrame() }
    fun addFrames(list: List<Array<Tile?>>, name: String, set: ((Anim) -> Anim)?) = edit { d -> if (!room(d, list.size)) null else (if (set == null) d else d.copy(anim = set(d.anim ?: Anim()))).addingFrames(list, name) }
    fun duplicateFrame() = edit { d -> if (!room(d, d.frames[d.frameIndex].leaves().size)) null else d.duplicatingFrame() }
    fun addMaterial() = edit { d -> if (!room(d)) null else { val id = nextId(d); val n = d.layers.count { it.material }; d.insertAbove(Layer(id, if (n == 0) tr("Materiale") else tr("Materiale %1", n + 1), emptyTiles(d), material = true)) } }
    fun addLayer() = edit { d -> if (!room(d)) null else { val id = nextId(d); d.insertAbove(Layer(id, tr("Livello %1", if (d.rest.isEmpty()) id else id % 1000), emptyTiles(d), assist = d.active.assist)) } }
    /** Le operazioni qui sotto valgono sia per i livelli sia per i gruppi. */
    fun duplicateLayer(id: Int) = edit { d -> val n = d.node(id); if (n == null || !room(d, n.leaves().size)) null else d.duplicated(id) }
    fun deleteLayer(id: Int) = deleteNodes(listOf(id))
    fun deleteNodes(ids: Collection<Int>) = edit { d -> if (locked(d.roots(ids).flatMap { it.leaves() })) null else d.without(ids) }
    fun place(ids: Collection<Int>, parent: Int, below: Int?) = edit { d -> d.place(ids, parent, below).takeIf { it.layers.map { l -> l.id to l.group } != d.layers.map { l -> l.id to l.group } || it.groups != d.groups } }
    fun groupNodes(ids: Collection<Int>) = edit { d -> d.grouped(ids, tr("Gruppo %1", d.groups.size + 1)) }
    fun ungroup(id: Int) = edit { d -> d.ungrouped(id) }
    fun combineDown(id: Int) = edit { d -> d.combinedDown(id, tr("Gruppo %1", d.groups.size + 1)) }
    fun addMask(id: Int) = edit { d -> // dalla selezione, se c'è; altrimenti tutto visibile
        val s = d.selection?.raw()
        val m = Array(d.tileCount) { i -> val r = d.tileRect(i); Tile.of(ByteArray(r.w * r.h) { k -> if (s == null) -1 else s[(r.t + k / r.w) * d.w + r.l + k % r.w] }) }
        d.update(id) { it.copy(mask = m, maskOn = true) }.copy(activeId = id, editMask = true)
    }
    fun clearLayer() = post {
        val d = doc ?: return@post; if (busy() || locked(listOf(d.active))) return@post
        if (d.selection == null && !d.editMask) push(d.update(d.activeId) { it.copy(tiles = emptyTiles(d), text = null, traces = null) }) else fillWhole(0, 2)
    }
    fun fillLayer(color: Int) = post { val d = doc; if (d != null && !busy() && !locked(listOf(d.active))) fillWhole(color, 1) }

    // ---- testo ----
    /** I livelli visibili che hanno qualcosa nel punto toccato, dal più alto. Se lì non c'è niente cerca intorno, fino a [reach] pixel. */
    fun layersAt(x: Float, y: Float, reach: Int, cb: (List<Int>) -> Unit) = post {
        val d = doc ?: return@post; val at = onCanvas(x, y) ?: return@post reply(cb, emptyList()); val xi = at.x.toInt(); val yi = at.y.toInt()
        val near = IRect(xi - reach, yi - reach, xi + reach + 1, yi + reach + 1).clip(d.w, d.h); if (near.isEmpty) return@post reply(cb, emptyList())
        val here = ArrayList<Int>(); val round = ArrayList<Int>()
        for (l in d.layers.asReversed()) { if (!d.shown(l) || l.opacity <= 0f || l.material != d.active.material) continue; val g = gpu[l.id] ?: continue
            val c = read8(g.color, near); val m = if (l.maskOn) g.mask?.let { readPixels(it, near) } else null
            fun on(i: Int) = (c[i * 4 + 3].toInt() and 255) * (m?.let { it[i].toInt() and 255 } ?: 255) > 10 * 255
            if (xi in near.l until near.r && yi in near.t until near.b && on((yi - near.t) * near.w + xi - near.l)) here += l.id else if ((0 until near.w * near.h).any(::on)) round += l.id }
        reply(cb, here.ifEmpty { round })
    }

    fun addText(s: TextSpec, cb: (Int?) -> Unit) = post {
        val d = doc ?: return@post; if (busy() || !room(d)) return@post reply(cb, null)
        val id = nextId(d); push(d.insertAbove(Layer(id, s.title, textTiles(d, s), text = s)), "text$id"); reply(cb, id)
    }
    fun setText(id: Int, spec: TextSpec) { textNext[id] = spec; post { textNext.remove(id)?.let { textNow(id, it) } } }
    /** Chi scrive in fretta manda un testo per lettera: si disegna solo l'ultimo arrivato. */
    private val textNext = java.util.concurrent.ConcurrentHashMap<Int, TextSpec>()
    private fun textNow(id: Int, s: TextSpec) {
        val d = doc ?: return; val l = d.layers.firstOrNull { it.id == id } ?: return; if (busy() || l.text == null || locked(listOf(l))) return
        push(d.update(id) { it.copy(text = s.copy(raster = false), name = if (it.name == it.text!!.title) s.title else it.name, tiles = textTiles(d, s)) }, "text$id")
    }
    /** I pixel di un testo. Se è appoggiato sul modello si scrive sullo schermo di allora e si proietta sulla texture. */
    private fun textTiles(d: Doc, s: TextSpec): Array<Tile?> { val v = s.view; val so = solid; val face = fonts.face(s.font); if (v == null || so == null) return TextArt.tiles(d, s, face)
        val w = v[5].toInt(); val h = v[6].toInt(); val k = sharp(w, h); val page = Doc((w * k).toInt(), (h * k).toInt(), emptyList(), 0).copy(space = d.space, depth = d.depth); val ink = Tex(page.w, page.h, cf).apply { clear() }
        TextArt.tiles(page, s.mapped(floatArrayOf(k, 0f, 0f, k, 0f, 0f)), face).forEachIndexed { i, t -> if (t != null) uploadTile(ink, page.tileRect(i), t) }
        // Un testo resta appoggiato su ciò che si vede: riscrivendolo non deve cambiare posto.
        so.solid = true; aim(so, Cam(v[0], v[1], v[2], v[3], v[4]), w, h); return baked(d) { t, _ -> so.cast(Shaders.CAST_FS, t, false) { it.tex("uShot", 0, ink) } }.also { ink.release(); so.solid = false } }
    private fun viewOf() = cam?.let { listOf(it.yaw, it.pitch, it.zoom, it.px, it.py, sw.toFloat(), sh.toFloat()) }

    /** Le modifiche successive dello stesso tipo cominciano un passo nuovo della cronologia. */
    fun seal() = post { coalesceKey = null }

    // ---- selezioni salvate ----
    fun saveSelection(name: String) = edit { d -> d.selection?.let { s -> d.copy(saved = d.saved + SavedSel((d.saved.maxOfOrNull { it.id } ?: 0) + 1, name, arrayOf(s))) } }
    fun loadSelection(id: Int, op: Masks.Op) = post { val d = doc ?: return@post; if (busy()) return@post; val m = d.saved.firstOrNull { it.id == id }?.tiles?.get(0)?.raw() ?: return@post
        select(d, if (d.selection == null && op == Masks.Op.ADD) m else Masks.combine(d.selection?.raw(), m, op)) }
    fun dropSelection(id: Int) = edit { d -> d.copy(saved = d.saved.filter { it.id != id }) }
    fun renameSelection(id: Int, name: String) = edit { d -> d.copy(saved = d.saved.map { if (it.id == id) SavedSel(id, name, it.tiles) else it }) }

    /** I pennelli di più livelli che ne diventano uno: quelli nascosti non contano. */
    private fun tracesOf(d: Doc, ls: List<Layer>) = Traces.merged(ls.filter { d.shown(it) }.map { it.traces }, d.w, d.h)

    private fun fillWhole(color: Int, mode: Int) {
        val d = doc!!; live = Live(null, d.activeId, d.editMask, mode, 1f, mode == 1 && d.active.alphaLock); live!!.fill = color
        stroke!!.clear((color shr 16 and 255) / 255f, (color shr 8 and 255) / 255f, (color and 255) / 255f, 1f)
        live!!.touchAll(d); commitLive()
    }

    /** Disegna su una tela nuova e ne legge i riquadri. */
    private fun baked(d: Doc, draw: (Tex, IRect) -> Unit): Array<Tile?> {
        val t = Tex(d.w, d.h, cf).apply { clear() }; draw(t, IRect(0, 0, d.w, d.h))
        return Array(d.tileCount) { Tile.of(readPixels(t, d.tileRect(it))) }.also { t.release() }
    }

    /** Toglie i nodi [gone] e mette [l] al posto dell'ultimo dei livelli di [at]. */
    private fun Doc.swapIn(l: Layer, at: Node, gone: List<Node>): Doc {
        val ids = gone.flatMap { it.leaves() }.map { it.id }.toSet(); val top = at.leaves().last().id
        return copy(layers = layers.flatMap { if (it.id == top) listOf(l) else if (it.id in ids) emptyList() else listOf(it) }, activeId = l.id, editMask = false).normalized()
    }

    fun mergeDown(id: Int) = post {
        val d = doc ?: return@post; if (busy()) return@post
        val up = d.node(id) ?: return@post; val lo = d.below(id) ?: return@post; if (locked(up.leaves() + lo.leaves()) || mixed(up.leaves() + lo.leaves())) return@post
        fun draw(n: Node, g: Tex, r: IRect, first: Boolean) { if (!n.shown) return
            if (n is Node.Leaf) drawLayer(n.layer, g, r, if (first) Blend.NORMAL else n.blend, n.opacity, !first && n.clip)
            else { val h = helper(0); h.clear(); content(n, h, r, 1); drawTex(h, g, r, if (first) Blend.NORMAL else n.blend, n.opacity) } }
        val tiles = baked(d) { g, r -> draw(lo, g, r, true); draw(up, g, r, false) }
        val l = if (lo is Node.Leaf) lo.layer.copy(tiles = tiles, mask = null, opacity = 1f, visible = true, text = null, traces = tracesOf(d, lo.leaves() + up.leaves())) else Layer(d.nextId(), lo.name, tiles, blend = lo.blend, group = lo.parent, material = lo.leaves().all { it.material }, traces = tracesOf(d, lo.leaves() + up.leaves()))
        push(d.swapIn(l, up, listOf(lo, up)))
    }

    /** Un gruppo diventa un solo livello, con la stessa opacità e fusione. */
    fun flattenGroup(id: Int) = post {
        val d = doc ?: return@post; if (busy()) return@post; val n = d.node(id) as? Node.Branch ?: return@post; if (locked(n.leaves()) || mixed(n.leaves())) return@post
        push(d.swapIn(Layer(d.nextId(), n.name, baked(d) { g, r -> compose(n.children, g, r, 0) }, opacity = n.opacity, visible = n.group.visible, blend = n.blend, group = n.parent, material = n.leaves().all { it.material }, traces = tracesOf(d, n.leaves())), n, listOf(n)))
    }

    /** Unisce gli elementi scelti, al posto del più alto. */
    fun mergeNodes(ids: Collection<Int>) = post {
        val d = doc ?: return@post; if (busy()) return@post; val r = d.roots(ids); if (r.flatMap { it.leaves() }.size < 2 || locked(r.flatMap { it.leaves() }) || mixed(r.flatMap { it.leaves() })) return@post
        push(d.swapIn(Layer(d.nextId(), r.last().name, baked(d) { g, a -> compose(r, g, a, 0) }, group = r.last().parent, material = r.all { n -> n.leaves().all { it.material } }, traces = tracesOf(d, r.flatMap { it.leaves() })), r.last(), r))
    }

    fun flatten() = post {
        val d = doc ?: return@post; if (busy() || locked(d.layers)) return@post
        push(d.copy(layers = listOfNotNull(Layer(nextId(d), tr("Unito"), baked(d) { g, r -> compose(d.paintTree, g, r, 0) }, traces = tracesOf(d, d.layers.filter { !it.material })), if (d.hasMaterial) Layer(nextId(d) + 1, tr("Materiale"), baked(d) { g, r -> compose(d.matTree, g, r, 0) }, material = true, traces = tracesOf(d, d.layers.filter { it.material })) else null), groups = emptyList(), activeId = nextId(d), editMask = false))
    }

    /** Ridisegna ogni livello in una tela nuova. [map] porta un punto della tela nuova in quella vecchia (0..1). */
    private fun remap(nw: Int, nh: Int, interp: Int = 1, map: (Float, Float) -> Pair<Float, Float>) {
        val d = doc!!; val blank = d.copy(w = nw, h = nh)
        // La trasformazione dai pixel vecchi ai nuovi. I testi la usano per ridisegnarsi invece di deformarsi.
        val o = map(0f, 0f); val a = map(1f, 0f); val b = map(0f, 1f); val xx = (a.first - o.first) * d.w / nw; val xy = (a.second - o.second) * d.h / nw; val yx = (b.first - o.first) * d.w / nh; val yy = (b.second - o.second) * d.h / nh; val det = xx * yy - xy * yx; val ox = o.first * d.w; val oy = o.second * d.h
        val t = floatArrayOf(yy / det, -xy / det, -yx / det, xx / det, (yx * oy - yy * ox) / det, (xy * ox - xx * oy) / det)
        // Si disegna la vecchia tela al suo nuovo posto: fuori resta trasparente.
        val quad = FloatArray(4 * 5); listOf(0f to 0f, 1f to 0f, 0f to 1f, 1f to 1f).forEachIndexed { i, (u, v) -> val x = u * d.w; val y = v * d.h; floatArrayOf(t[0] * x + t[2] * y + t[4], t[1] * x + t[3] * y + t[5], 1f, u, v).copyInto(quad, i * 5) }
        val color = Tex(nw, nh, cf); val gray by lazy { Tex(nw, nh, Fmt.R8) }
        fun draw(t: Tex, out: Tex) {
            out.clear(); out.bindFbo(); glDisable(GL_BLEND)
            prog(Shaders.MESH_FS, Shaders.MESH_VS).tex("uTex", 0, t).i("uInterp", interp).f("uSize", nw.toFloat(), nh.toFloat())
            drawMesh(quad, 4, GL_TRIANGLE_STRIP)
        }
        fun run(t: Tex, out: Tex): Array<Tile?> { draw(t, out); return Array(blank.tileCount) { Tile.of(readPixels(out, blank.tileRect(it))) } }
        val layers = d.layers.map { l -> val g = gpu[l.id]!!; val s = l.text?.loose(d.w, d.h)?.mapped(t); l.copy(tiles = if (s != null && !s.raster) TextArt.tiles(blank, s, fonts.face(s.font)) else run(g.color, color), mask = g.mask?.let { run(it, gray) }, text = s, traces = l.traces?.moved(d.w, d.h, nw, nh, kotlin.math.sqrt(1f / Math.abs(det))) { x, y -> map(x / nw, y / nh).let { V(it.first * d.w, it.second * d.h) } }) }
        val saved = d.saved.map { s -> val m = Tex(d.w, d.h, Fmt.R8); whole(m, s.tiles[0]!!); draw(m, gray); m.release(); SavedSel(s.id, s.name, arrayOf(Tile.of(readPixels(gray, IRect(0, 0, nw, nh))))) }.filter { it.tiles[0] != null }
        color.release(); if (d.saved.isNotEmpty() || d.layers.any { it.mask != null }) gray.release()
        push(blank.copy(layers = layers, selection = null, saved = saved))
    }

    /** Cambia spazio colore. Tra sRGB e P3 i pixel vengono ricalcolati perché l'aspetto non cambi. */
    fun changeSpace(sp: Space) = post {
        val d = doc ?: return@post; if (busy() || d.space == sp) return@post
        if (d.space.p3 == sp.p3) { push(d.copy(space = sp, rest = d.rest.map { it?.copy(space = sp) })); return@post }
        push(everywhere(d) { respaced(it, sp) })
    }
    private fun respaced(d: Doc, sp: Space): Doc {
        val t = Tex(d.w, d.h, cf); val m = if (sp.p3) Gamut.SRGB_TO_P3 else Gamut.P3_TO_SRGB
        val ls = d.layers.map { l -> if (l.material) return@map l; t.clear(); pass(Shaders.GAMUT, gpu[l.id]!!.color, gpu[l.id]!!.color, t, m, false); l.copy(tiles = Array(d.tileCount) { if (l.tiles[it] == null) null else Tile.of(readPixels(t, d.tileRect(it))) }, text = l.text?.let { it.copy(color = Gamut.convert(it.color, sp.p3)) }, traces = l.traces?.tinted { Gamut.convert(it, sp.p3) }) }
        t.release(); return d.copy(layers = ls, background = Gamut.convert(d.background, sp.p3), space = sp)
    }

    /** Passa da 8 a 16 bit per canale o viceversa. */
    fun changeDepth(n: Int) = post {
        val d = doc ?: return@post; if (busy() || d.depth == n) return@post
        if (n == 16 && !halfFloat) return@post main.post { onError(tr("La GPU di questo dispositivo non disegna a 16 bit per canale")) }.let {}
        if (d.sheets.any { it.layers.size > maxLayers(it.w, it.h, n) }) return@post main.post { onError(tr("Troppi livelli per lavorare a 16 bit su questa tela")) }.let {}
        push(everywhere(d) { redepth(it, n) })
    }
    private fun redepth(d: Doc, n: Int): Doc {
        val t = Tex(d.w, d.h, if (n == 16) Fmt.RGBA16F else Fmt.RGBA8); val all = IRect(0, 0, d.w, d.h)
        val ls = d.layers.map { l -> t.bindFbo(); glDisable(GL_BLEND); rect(prog(Shaders.COPY_FS).tex("uTex", 0, gpu[l.id]!!.color), all, d.w, d.h); l.copy(tiles = Array(d.tileCount) { if (l.tiles[it] == null) null else Tile.of(readPixels(t, d.tileRect(it))) }) }
        t.release(); return d.copy(layers = ls, depth = n)
    }

    /** Aggiunge livelli presi altrove. Restano grandi uguale, al centro, e si rimpiccioliscono solo se non ci stanno. */
    fun insertClip(c: Clip, cb: (Boolean) -> Unit = {}) = post {
        val d = doc ?: return@post reply(cb, false); if (busy() || !room(d, c.layers.size)) return@post reply(cb, false)
        val own = Clip(c.w, c.h, c.depth, c.p3, c.layers.map { it.copy(material = it.material && solid != null, text = it.text?.loose(c.w, c.h)) }, c.groups)
        push(d.adding(adapted(own, d)).copy(selection = null)); reply(cb, true)
    }

    private fun adapted(c: Clip, d: Doc): Clip {
        if (c.w == d.w && c.h == d.h && c.depth == d.depth && c.p3 == d.space.p3) return c
        val k = minOf(1f, d.w / c.w.toFloat(), d.h / c.h.toFloat()); val ox = Math.round((d.w - c.w * k) / 2).toFloat(); val oy = Math.round((d.h - c.h * k) / 2).toFloat(); val from = Doc(c.w, c.h, emptyList(), 0); val all = IRect(0, 0, d.w, d.h)
        val quad = FloatArray(20); for (i in 0..3) { val x = (i and 1).toFloat(); val y = (i shr 1).toFloat(); floatArrayOf(ox + x * c.w * k, oy + y * c.h * k, 1f, x, y).copyInto(quad, i * 5) }
        val out = Tex(d.w, d.h, cf); val out2 = if (c.p3 != d.space.p3) Tex(d.w, d.h, cf) else null
        fun move(src: Array<Tile?>, f: Fmt, o: Tex, bg: Float) { val s = Tex(c.w, c.h, f, mips = k < 1f); for (i in src.indices) uploadTile(s, from.tileRect(i), src[i]); if (k < 1f) s.genMips()
            o.clear(bg, bg, bg, bg); o.bindFbo(); glDisable(GL_BLEND); prog(Shaders.MESH_FS, Shaders.MESH_VS).tex("uTex", 0, s).i("uInterp", if (k < 1f) 1 else 0).f("uSize", d.w.toFloat(), d.h.toFloat()); drawMesh(quad, 4, GL_TRIANGLE_STRIP); s.release() }
        fun read(t: Tex) = Array(d.tileCount) { Tile.of(readPixels(t, d.tileRect(it))) }
        val ls = c.layers.map { l ->
            val s = l.text?.mapped(floatArrayOf(k, 0f, 0f, k, ox, oy))?.let { if (out2 != null) it.copy(color = Gamut.convert(it.color, d.space.p3)) else it }
            val t = if (s != null && !s.raster) TextArt.tiles(d, s, fonts.face(s.font)) else { move(l.tiles, if (c.depth == 16) Fmt.RGBA16F else Fmt.RGBA8, out, 0f)
                if (out2 != null && !l.material) { pass(Shaders.GAMUT, out, out, out2, if (d.space.p3) Gamut.SRGB_TO_P3 else Gamut.P3_TO_SRGB, false); read(out2) } else read(out) }
            val m = l.mask?.let { x -> val g = Tex(d.w, d.h, Fmt.R8); move(x, Fmt.R8, g, 1f); read(g).also { g.release() } }
            val k0 = l.traces?.moved(c.w, c.h, d.w, d.h, k) { x, y -> V((x - ox) / k, (y - oy) / k) }?.let { if (out2 != null && !l.material) it.tinted { q -> Gamut.convert(q, d.space.p3) } else it }
            l.copy(tiles = t, mask = m, text = s, traces = k0) }
        out.release(); out2?.release(); return Clip(d.w, d.h, d.depth, d.space.p3, ls, c.groups)
    }

    fun flipCanvas(horizontal: Boolean) = post { val d = doc ?: return@post; if (!busy()) remap(d.w, d.h) { x, y -> if (horizontal) 1 - x to y else x to 1 - y } }
    fun rotateCanvas() = post { val d = doc ?: return@post; if (!busy()) remap(d.h, d.w) { x, y -> y to 1 - x } }
    fun resizeCanvas(w: Int, h: Int) = post { if (doc != null && !busy()) remap(w, h) { x, y -> x to y } }
    fun cropCanvas(r: IRect) = post { val d = doc ?: return@post; if (!busy() && !r.isEmpty) remap(r.w, r.h) { x, y -> (r.l + x * r.w) / d.w to (r.t + y * r.h) / d.h } }
    /** Ritaglia un riquadro di [w] per [h] pixel girato di [turn] radianti attorno al suo centro, [c]. */
    fun cropCanvas(c: V, w: Int, h: Int, turn: Float) = post { val d = doc ?: return@post; val k = cos(turn); val s = sin(turn); if (!busy() && w > 0 && h > 0) remap(w, h, 2) { x, y -> val a = (x - .5f) * w; val b = (y - .5f) * h; (c.x + a * k - b * s) / d.w to (c.y + a * s + b * k) / d.h } }

    // ==== tratto ====

    /** Tratto in corso. mode: 1 pittura, 2 gomma, 3 bagnato o sfumino (agisce subito sul livello), 4 clona. */
    private inner class Live(val spec: StrokeSpec?, val layerId: Int, val onMask: Boolean, val mode: Int, val opacity: Float, val alphaLock: Boolean) {
        val touched = BitSet(); val raw = ArrayList<Pt>(); var builder = spec?.let { StrokeBuilder(it) }
        /** Seconda punta di un pennello doppio: stesso percorso, timbri suoi. */
        val spec2 = spec?.let { s -> s.brush.dual?.let { StrokeSpec(it.grown(s.brush.secondWidth(s.diameter)), s.brush.secondWidth(s.diameter), s.color, s.seed xor 0x5A5A, s.pen, s.syms, s.extraSmooth, second = s.second, spin = s.spin, hand = s.hand) } }
        var builder2 = spec2?.let { StrokeBuilder(it) }; val dualMode = spec?.brush?.get(P.DUAL_MODE)?.let { Math.round(it) } ?: 0
        /** Con che pennello si dipinge, da ricordare; nullo se non va ricordato. */
        var ink: Ink? = null
        /** Il colore di un riempimento. */
        var fill = 0
        /** Dove è passato un pennello bagnato, in quadretti. */
        val wash = BitSet()
        /** Vero se alla fine il tratto è una forma, quindi ritoccabile. */
        var shaped = false
        val wetEdge = spec?.brush?.get(P.WET_EDGE) ?: 0f; val blend = if (mode == 1) Math.round(spec?.brush?.get(P.BLEND) ?: 0f) else 0
        val burn = if (mode == 1) spec?.brush?.get(P.BURN) ?: 0f else 0f; val burnMode = spec?.brush?.get(P.BURN_MODE)?.let { Math.round(it) } ?: 1
        val cut = if (mode in 1..2) spec?.brush?.get(P.CUT) ?: 0f else 0f; val lumi = mode == 1 && spec?.brush?.on(P.LUMI) == true
        /** L'estremità finale si mostra mentre si disegna: i timbri che potrebbero farne parte aspettano in [wait]. */
        var tip = false; val wait = Dabs()
        /** Il bordo dipende dai pixel vicini: cambia anche fuori dai timbri. */
        val edged get() = wetEdge > 0f || burn > 0f
        val burnRadius = burnRadius(spec?.diameter ?: 0f)
        val reach = if (burn > 0f) BURN_MAX else EDGE_MAX
        /** Il livello è di materiale e il pennello ha il suo: il tratto lascia quello. */
        var flat = false
        /** Il disegno prima che si aggiungesse il livello di materiale: è lì che deve tornare Annulla. */
        var before: Doc? = null
        val edgeRadius = edgeRadius(spec?.diameter ?: 0f)
        var area = IRect.EMPTY; var smudge = false; var charge = 0f; var pull = 0f; var dabIndex = 0; var fade = 1f; var cloneX = 0f; var cloneY = 0f
        val carry = ArrayList<Tex>()
        /** Il modello su cui si dipinge: i timbri sono in pixel dello schermo. */
        var solid: Solid? = null
        /** Livello di materiale che riceve lo stesso tratto, con il suo valore. */
        var mateId = -1; var mateColor = 0
        /** Clona sul modello: da dove si copia, rispetto alla penna. */
        var from: V? = null
        /** Quanto colore c'è sulla punta e quanto ne trascina. */
        fun soak(smear: Boolean, b: Brush) { smudge = smear; charge = if (smear) 0f else 1f - b[P.DILUTION]; pull = if (smear) (.55f + .43f * opacity) * b[P.SMEAR] else .2f + .78f * b[P.PULL] }
        fun touchAll(d: Doc) { touched.set(0, d.tileCount); area = IRect(0, 0, d.w, d.h) }
        fun mark(d: Doc, r: IRect) {
            val c = r.clip(d.w, d.h); if (c.isEmpty) return
            area = area.union(c)
            for (y in c.t / TILE..(c.b - 1) / TILE) for (x in c.l / TILE..(c.r - 1) / TILE) touched.set(y * d.cols + x)
        }
        fun free() { carry.forEach { it.release() }; carry.clear() }
    }

    private var live: Live? = null
    private val moves = ConcurrentLinkedQueue<Pt>()
    @Volatile private var predicted: Pt? = null
    private var predRect = IRect.EMPTY

    fun strokeBegin(tool: Tool, given: Brush, diameter: Float, opacity: Float, color: Int, pen: Boolean, smooth: Float, first: Pt, source: V? = null, second: Int = color, spin: Float = 0f, ink: Ink? = null) {
        moves.clear(); predicted = null; val brush = (if (pen) given else given.forFinger()).let { if (tool == Tool.SMUDGE) it.soaked() else it }.grown(diameter) // l'attacco è del colore: lo sfumino non ne mette
        post {
            val fx = filter?.paint == true
            val d = doc ?: return@post; if (live != null || floatTex != null || filter != null && !fx) return@post
            val l = d.active; if (!d.shown(l)) { main.post { onError(tr("Il livello attivo è nascosto")) }; return@post }; if (locked(listOf(l))) return@post
            val clone = tool == Tool.CLONE; val wet = !clone && !fx && !d.editMask && (tool == Tool.SMUDGE || (tool == Tool.BRUSH && brush.on(P.WET)))
            val spec = StrokeSpec(brush, diameter, color, (System.nanoTime() and 0xFFFFFF).toInt(), pen, if (clone || cam != null) emptyList() else guide.syms(l.assist), smooth, wet, second, spin, hand)
            val so = on3d; val stamp = clone && so != null; so?.look(cam!!, sw, sh)
            live = Live(spec, l.id, d.editMask && !clone && !fx, if (clone && !stamp) 4 else if (wet) 3 else if (tool == Tool.ERASER) 2 else 1, opacity, l.alphaLock && !fx).apply {
                smudge = tool == Tool.SMUDGE; if (source != null) { cloneX = Math.round(source.x - first.x).toFloat(); cloneY = Math.round(source.y - first.y).toFloat(); if (stamp) from = V(cloneX, cloneY) }
                if (wet) soak(smudge, brush)
            }
            live!!.ink = ink.takeIf { tool == Tool.BRUSH && !fx }
            live!!.let { it.tip = it.mode != 3 && so == null && it.spec2 == null && brush.on(P.TAPER_LIVE) && brush[P.TAPER_OUT] > 0f }
            live!!.solid = so; so?.begin(if (halfFloat) Fmt.RGBA16F else Fmt.RGBA8, live!!.spec2 != null, if (wet || stamp) gpu[l.id]!!.color else null, laid(live!!)); if (!clone && !fx) pair(live!!, l); twin(live!!); feed(first); schedule()
        }
    }

    /** Dipingendo i colori con un materiale, il tratto finisce anche nel livello di materiale più in alto; se manca si crea. */
    private fun pair(s: Live, l: Layer) { val own = s.spec?.brush?.takeIf { s.mode == 1 }?.finish; val k = own ?: finishPaint ?: return; if (l.material && !s.onMask && own != null) { s.flat = true; s.mateColor = k }
        if (solid == null || l.material || s.onMask || s.mode !in 1..2) return; val d = doc!!
        val m = d.layers.lastOrNull { it.material && !it.locked && d.shown(it) } ?: run { if (s.mode == 2 || !room(d)) return; Layer(nextId(d), tr("Materiale"), emptyTiles(d), material = true).also { val n = d.copy(layers = d.layers + it); s.before = d; doc = n; sync(d, n) } }
        s.mateId = m.id; s.mateColor = k }

    /** Una delle due punte ha una grana da stendere sulla superficie del modello? */
    private fun laid(s: Live) = listOfNotNull(s.spec?.brush, s.spec2?.brush).any(::lies)
    private fun lies(b: Brush) = !b.on(P.GRAIN_CAMERA) && !b.on(P.GRAIN_MOVING) && b.grain.isNotEmpty() && b[P.GRAIN_DEPTH] > 0f
    private fun twin(s: Live) { val d = doc!!; if (s.spec2 != null && stroke2 == null) stroke2 = Tex(d.w, d.h, stroke!!.fmt).apply { clear() } }

    fun strokeMove(points: List<Pt>, prediction: Pt?) { moves.addAll(points); predicted = prediction; requestFrame() }

    fun strokeEnd() = post {
        val s = live ?: return@post; drainMoves(); clearPrediction()
        s.builder!!.finish(); s.builder2?.finish(); rest(s); flush(s)
        if (s.mode != 3 && (s.spec!!.brush[P.TAPER_OUT] > 0f || (s.spec2?.brush?.get(P.TAPER_OUT) ?: 0f) > 0f) && s.raw.size > 2) rebuild(s, s.raw, s.builder!!.length)
        commitLive()
    }

    /** Finito il tratto, i timbri in attesa vanno al loro posto. */
    private fun rest(s: Live) { if (!s.tip) return; s.tip = false; lay(s, s.wait) }

    fun strokeCancel() { moves.clear(); predicted = null; post { live?.let { clearPrediction(); rollback(it); unmake(it); live = null; it.free(); schedule() } } }
    /** Toglie il livello di materiale aggiunto per un tratto che poi non c'è stato. */
    private fun unmake(s: Live) { s.before?.let { val d = doc!!; doc = it; sync(d, it); s.before = null } }

    /** Sostituisce il tratto con una forma pulita, senza ancora confermarlo. */
    fun strokeReplace(points: List<Pt>) = post {
        val s = live ?: return@post; moves.clear(); predicted = null; clearPrediction()
        s.raw.clear(); s.raw.addAll(points); s.shaped = true; s.tip = false; s.wait.clear()
        fun StrokeSpec.clean() = StrokeSpec(brush.with(P.STREAMLINE, 0f).with(P.STABILIZE, 0f).with(P.MOTION, 0f), diameter, color, seed, true, syms, 0f, wetMinSpacing, second, spin)
        val clean = s.spec!!.clean(); val two = s.spec2?.clean()
        rebuild(s, points, 0f, clean, two)
        if (clean.brush[P.TAPER_OUT] > 0f && s.mode != 3) rebuild(s, points, s.builder!!.length, clean, two)
        schedule()
    }

    /** L'ultima forma confermata, finché il disegno è rimasto com'era subito dopo. */
    private var again: Pair<Live, Doc>? = null
    /** Riapre l'ultima forma per ritoccarla: il tratto torna provvisorio e aspetta un [strokeReplace]. */
    fun strokeReopen(cb: (Boolean) -> Unit) = post {
        val (o, after) = again ?: return@post reply(cb, false); again = null
        if (busy() || doc !== after || undo.isEmpty()) return@post reply(cb, false)
        travel(undo, redo); redo.removeLast(); publish(false)
        live = Live(o.spec, o.layerId, o.onMask, o.mode, o.opacity, o.alphaLock).apply { smudge = o.smudge; charge = o.charge; pull = o.pull; solid = o.solid; mateId = o.mateId; mateColor = o.mateColor; flat = o.flat; ink = o.ink }; twin(live!!)
        o.solid?.begin(if (halfFloat) Fmt.RGBA16F else Fmt.RGBA8, o.spec2 != null, if (o.mode == 3) gpu[o.layerId]!!.color else null, laid(o))
        reply(cb, true)
    }

    /** Conferma la forma così com'è, senza altri punti. */
    fun strokeCommit() = post { if (live != null) { moves.clear(); clearPrediction(); rest(live!!); commitLive() } }

    private fun rebuild(s: Live, pts: List<Pt>, total: Float, spec: StrokeSpec = s.spec!!, spec2: StrokeSpec? = s.spec2) {
        rollback(s); s.dabIndex = 0; s.fade = 1f; s.free()
        for (b in listOfNotNull(StrokeBuilder(spec, total).also { s.builder = it }, spec2?.let { StrokeBuilder(it, total) }.also { s.builder2 = it })) { for (p in pts) b.add(p); b.finish() }
        flush(s)
    }

    private fun rollback(s: Live) {
        val d = doc!!; s.solid?.wipe(); if (s.area.isEmpty) return
        if (s.mode == 3) { val g = gpu[s.layerId]!!; val l = d.layers.first { it.id == s.layerId }; var i = s.touched.nextSetBit(0); while (i >= 0) { uploadTile(g.color, d.tileRect(i), l.tiles[i]); i = s.touched.nextSetBit(i + 1) } }
        else stroke!!.clear(rect = s.area)
        if (s.spec2 != null) stroke2!!.clear(rect = s.area)
        if (s.solid != null && s.mode == 3) s.solid!!.begin(if (halfFloat) Fmt.RGBA16F else Fmt.RGBA8, s.spec2 != null, gpu[s.layerId]!!.color, laid(s))
        invalidate(IRect(s.area.l / TILE * TILE, s.area.t / TILE * TILE, s.area.r + TILE, s.area.b + TILE)); s.touched.clear(); s.wash.clear(); s.area = IRect.EMPTY
    }

    private fun feed(p: Pt) { live?.let { it.raw.add(p); it.builder!!.add(p); it.builder2?.add(p) } }

    private fun drainMoves() {
        val s = live?.takeIf { it.builder != null } ?: return
        var any = false
        while (true) { val p = moves.poll() ?: break; if (!any) { clearPrediction(); any = true }; feed(p) }
        if (any || s.builder!!.out.n > 0) flush(s)
    }

    private fun flush(s: Live) {
        val d = doc!!; val dabs = s.builder!!.out; val two = s.builder2?.out?.takeIf { it.n > 0 }
        s.solid?.let { flushSolid(s, it, dabs, two); return }
        if (two != null) { // prima la seconda punta: i pennelli bagnati la leggono subito
            var r = IRect.EMPTY; for (i in 0 until two.n) { val b = dabRect(two, i); s.mark(d, b); r = r.union(b) }
            drawDabs(two, stroke2!!, s.spec2!!.brush); two.clear(); invalidate(if (s.edged) r.grow(s.reach) else r)
        }
        if (dabs.n == 0) return
        if (s.tip) { clearPrediction(); s.wait.take(dabs); dabs.clear(); val full = s.builder!!.let { it.length - it.outReach }; var k = 0; while (k < s.wait.n && s.wait.from[k * 2] <= full) k++
            if (k > 0) { val done = Dabs().apply { take(s.wait, 0, k) }; s.wait.drop(k); lay(s, done) }; schedule(); return }
        lay(s, dabs)
    }

    private fun lay(s: Live, dabs: Dabs) { val d = doc!!; if (dabs.n == 0) return
        if (s.mode == 3) wetDabs(s, dabs) else {
            var r = IRect.EMPTY
            for (i in 0 until dabs.n) { val b = dabRect(dabs, i); s.mark(d, b); r = r.union(b) }
            drawDabs(dabs, stroke!!, s.spec!!.brush); invalidate(if (s.edged) r.grow(s.reach) else r)
        }
        dabs.clear()
    }

    /** Sul modello: si timbra nello spazio dello schermo e si proietta sulla texture. */
    private fun flushSolid(s: Live, so: Solid, dabs: Dabs, two: Dabs?) {
        if (dabs.n == 0 && two == null) return; val d = doc!!; var r = IRect.EMPTY; val wet = s.mode == 3
        if (two != null) { for (i in 0 until two.n) r = r.union(dabRect(two, i)); drawDabs(two, so.ink2!!, s.spec2!!.brush, so); two.clear() }
        for (i in 0 until dabs.n) r = r.union(dabRect(dabs, i))
        if (dabs.n > 0) { if (wet) wetDabs(s, dabs, so); drawDabs(dabs, so.ink!!, s.spec!!.brush, so); dabs.clear() }
        val a = so.project(r, d.w, d.h, d.cols, s.touched, listOfNotNull(so.ink!! to if (wet) gpu[s.layerId]!!.color else stroke!!, if (s.spec2 != null) so.ink2!! to stroke2!! else null), wet, sel, s.from)
        s.area = s.area.union(a); if (!a.isEmpty) invalidate(if (s.edged) a.grow(s.reach) else a)
    }

    private fun dabRect(d: Dabs, i: Int): IRect {
        val k = i * Dabs.STRIDE; val r = d.data[k + 2] * max(1f, d.data[k + 4]) * 1.4143f + 2f
        return IRect(floor(d.data[k] - r).toInt(), floor(d.data[k + 1] - r).toInt(), ceil(d.data[k] + r).toInt(), ceil(d.data[k + 1] + r).toInt())
    }

    private fun bindDabs() {
        glBindBuffer(GL_ARRAY_BUFFER, dabBuf.id)
        for (a in 0..4) { glEnableVertexAttribArray(a); glVertexAttribPointer(a, 4, GL_FLOAT, false, Dabs.STRIDE * 4, a * 16); glVertexAttribDivisor(a, 1) }
    }
    private fun unbindDabs() { for (a in 0..4) { glVertexAttribDivisor(a, 0); glDisableVertexAttribArray(a) }; glBindBuffer(GL_ARRAY_BUFFER, 0) }

    /** Caricare un'immagine la aggancia all'unità attiva: se ne usa una che nessuno tocca, o prenderebbe il posto del livello che si sta componendo. */
    private fun tipTex(m: HashMap<String, Tex?>, n: String, shape: Boolean): Tex? { if (n !in m && m.size >= 40) { m.values.forEach { it?.release() }; m.clear() }
        return m.getOrPut(n) { glActiveTexture(GL_TEXTURE15); try { loadTip(n, shape) } finally { glActiveTexture(GL_TEXTURE0) } } }
    private fun tipUniforms(p: Program, b: Brush, so: Solid? = null) { val sheet = so?.spots?.takeIf { lies(b) }
        p.tex("uSpots", 9, sheet).i("uLaid", sheet != null).f("uSheet", doc?.w?.toFloat() ?: 1f, doc?.h?.toFloat() ?: 1f)
        val sh = tipTex(shapeTex, b.shape, true); val gr = if (b[P.GRAIN_DEPTH] > 0f) tipTex(grainTex, b.grain, false) else null
        p.tex("uShape", 0, sh).tex("uGrain", 1, gr).i("uHasShape", sh != null).i("uHasGrain", gr != null).i("uMoving", b.on(P.GRAIN_MOVING)).i("uSlide", b.on(P.GRAIN_MOVING) && b[P.GRAIN_START] > .5f)
            .i("uGrMode", Math.round(b[P.GRAIN_BLEND])).i("uShapeF", Math.round(b[P.SHAPE_FILTER])).i("uGrainF", Math.round(b[P.GRAIN_FILTER])).f("uHard", b[P.HARDNESS]).f("uGr", b[P.GRAIN_DEPTH], b[P.GRAIN_SCALE], b[P.GRAIN_CONTRAST], b[P.GRAIN_BRIGHT])
    }

    private fun loadTip(name: String, shape: Boolean): Tex? {
        if (name.isEmpty()) return null
        val n = if (name.startsWith("file:")) 1024 else if (!shape) 512 else 256 // le punte importate hanno dettagli minuti
        val data = if (name.startsWith("file:")) Textures.fromFile(File(app.filesDir, name.removePrefix("file:")), n) else if (shape) Textures.shape(name, n) else Textures.grain(name, n)
        return data?.let { Textures.tex(it, n, !shape) }
    }

    private fun drawDabs(d: Dabs, target: Tex, b: Brush, so: Solid? = null) {
        dabBuf.set(d.data, d.n * Dabs.STRIDE)
        val p = prog(Shaders.DAB_FS, Shaders.DAB_VS); tipUniforms(p, b, so); p.f("uSize", target.w.toFloat(), target.h.toFloat())
        target.bindFbo(); glEnable(GL_BLEND)
        if (b.on(P.GLAZE)) { glBlendEquation(GL_MAX); glBlendFunc(GL_ONE, GL_ONE) } else { glBlendEquation(GL_FUNC_ADD); glBlendFunc(GL_ONE, GL_ONE_MINUS_SRC_ALPHA) }
        bindDabs(); glDrawArraysInstanced(GL_TRIANGLE_STRIP, 0, 4, d.n); unbindDabs()
        glBlendEquation(GL_FUNC_ADD); glDisable(GL_BLEND)
    }

    /** Un foglio fuori dal disegno su cui stendere colore bagnato: [under] fa da copia di lavoro. */
    private class Bench(val paper: Tex, val under: Tex, val twin: Tex?)

    private fun wetDabs(s: Live, dabs: Dabs, so: Solid? = null, bench: Bench? = null) {
        val b = s.spec!!.brush; val layer = bench?.paper ?: so?.view ?: gpu[s.layerId]!!.color; val under = bench?.under ?: so?.under ?: tmp!!; val w = layer.w; val h = layer.h; val twin = if (bench != null) bench.twin else so?.ink2 ?: stroke2; val flat = so == null && bench == null
        val copies = s.spec.syms.size + 1; val one = FloatArray(Dabs.STRIDE); val fmt = if (halfFloat) Fmt.RGBA16F else Fmt.RGBA8
        val res = (s.spec.diameter).toInt().coerceIn(16, 256)
        for (i in 0 until dabs.n) {
            val full = dabRect(dabs, i); val r = full.clip(w, h); val c = s.dabIndex % copies; val first = s.dabIndex < copies; s.dabIndex++
            while (s.carry.size < copies * 2) s.carry += Tex(res, res, fmt).apply { clear() }
            if (r.isEmpty) continue
            if (flat) { s.mark(doc!!, r); invalidate(r); if (s.ink != null) Traces.disc(s.wash, w, h, dabs.data[i * Dabs.STRIDE], dabs.data[i * Dabs.STRIDE + 1], dabs.data[i * Dabs.STRIDE + 2] * .85f) }
            System.arraycopy(dabs.data, i * Dabs.STRIDE, one, 0, Dabs.STRIDE); val blur = one[14] * one[14] * one[2] * .5f
            under.copyFrom(layer, if (blur > .3f) r.grow(ceil(blur).toInt() + 1).clip(w, h) else r)
            val a = s.carry[c * 2]; val z = s.carry[c * 2 + 1]
            if (!first) {
                dabBuf.set(one, Dabs.STRIDE); layer.bindFbo(); glDisable(GL_BLEND)
                val p = prog(Shaders.WET_FS, Shaders.DAB_VS); tipUniforms(p, b, so); val two = s.spec2 != null && s.dualMode != 5
                p.tex("uDual", 5, if (two) twin else null).i("uDualMode", if (two) s.dualMode else 0)
                p.tex("uUnder", 2, under).tex("uCarry", 3, a).tex("uSel", 4, if (flat) sel else null).i("uHasSel", sel != null && flat).i("uAlphaLock", s.alphaLock)
                    .f("uCharge", s.charge * s.fade * one[15] * (if (s.smudge) 0f else 1f)).f("uGrade", b[P.GRADE]).f("uBlur", blur).f("uMelt", (b[P.SPACING] * 3f).coerceIn(.12f, 1f)).f("uSize", w.toFloat(), h.toFloat())
                // Per i pennelli bagnati l'opacità attenua il deposito, per lo sfumino la forza sta nel trascinamento.
                one[5] = one[5] * (if (s.smudge) 1f else s.opacity); dabBuf.set(one, Dabs.STRIDE)
                bindDabs(); glDrawArraysInstanced(GL_TRIANGLE_STRIP, 0, 4, 1); unbindDabs()
                s.fade = (s.fade - (1f - b[P.CHARGE]) * .012f / copies).coerceAtLeast(.02f)
            }
            z.bindFbo(); glDisable(GL_BLEND)
            val q = prog(Shaders.CARRY_FS).tex("uUnder", 2, under).tex("uCarry", 3, a).f("uDab", one[0], one[1], one[2], one[3]).f("uRound", one[4]).f("uFlip", one[11]).f("uPull", if (first) 0f else s.pull).f("uRes", res.toFloat(), res.toFloat())
            rect(q, IRect(0, 0, res, res), res, res)
            s.carry[c * 2] = z; s.carry[c * 2 + 1] = a
        }
    }

    /** Punti previsti: disegnati nel tratto ma tolti prima del fotogramma dopo, non arrivano mai al livello. */
    private fun showPrediction() {
        clearPrediction()
        val s = live ?: return; val d = doc!!; val p = predicted
        if (s.tip) { val all = Dabs(); all.take(s.wait); var end = s.builder!!.length; if (p != null) ahead(s, p)?.let { all.take(it.out, ahead = end); end += it.length }
            if (all.n > 0) overlay(s.builder!!.tapered(all, end), s.spec!!.brush, d, Long.MAX_VALUE); return }
        if (p != null) ahead(s, p)?.let { overlay(it.out, s.spec!!.brush, d, 1_500_000) }
    }

    /** Il pezzo di tratto fino al punto previsto [p], se il pennello non ha niente di casuale che farebbe tremare. */
    private fun ahead(s: Live, p: Pt): StrokeBuilder? {
        if (s.mode == 3 || s.builder == null || s.spec2 != null || s.solid != null) return null
        val b = s.spec!!.brush
        if (b[P.SCATTER] > 0f || b[P.JITTER] > 0f || b[P.SIZE_J] > 0f || b[P.FLOW_J] > 0f || b.on(P.FLIP) || b.on(P.FLIP_Y) || b.on(P.GRAIN_MOVING) && b[P.GRAIN_DEPTH] > 0f || b[P.ROUND_J] > 0f || b[P.ROUND_W] > 0f || b[P.HUE_J] > 0f || b[P.SAT_J] > 0f || b[P.VAL_J] > 0f || b[P.LIGHT_J] > 0f || b[P.DARK_J] > 0f || b[P.SEC_J] > 0f || b[P.SPACING_J] > 0f || b[P.COUNT_J] > 0f || b[P.GRAIN_J] > 0f || b[P.TAPER_IN] > 0f && s.builder!!.length < b[P.TAPER_IN] * s.spec.diameter * 14f) return null
        val tail = s.builder!!.tail(p) ?: return null
        val tb = StrokeBuilder(StrokeSpec(b.with(P.STREAMLINE, 0f).with(P.STABILIZE, 0f).with(P.MOTION, 0f).with(P.TAPER_IN, 0f).with(P.HUE_S, 0f).with(P.SAT_S, 0f).with(P.VAL_S, 0f).with(P.LIGHT_S, 0f).with(P.DARK_S, 0f).with(P.SEC_S, 0f).with(P.SPIN_S, 0f).with(P.ANGLE, b[P.ANGLE] + s.builder!!.whirl / StrokeBuilder.DEG), s.spec.diameter, s.builder!!.tone, 1, true, s.spec.syms, second = s.spec.second, spin = s.spec.spin))
        if (b[P.FOLLOW].let { it != 0f && it != 1f }) tb.steer(s.builder!!.heading)
        tail.forEach { tb.add(it) }; tb.finish(); return tb.takeIf { it.out.n > 0 }
    }

    /** Timbri provvisori sopra il tratto, che [clearPrediction] toglie. */
    private fun overlay(dabs: Dabs, b: Brush, d: Doc, most: Long) {
        var r = IRect.EMPTY; for (i in 0 until dabs.n) r = r.union(dabRect(dabs, i)); r = r.clip(d.w, d.h)
        if (r.isEmpty || r.w.toLong() * r.h > most) return
        val t = predTex?.takeIf { it.w == d.w && it.h == d.h } ?: Tex(d.w, d.h, stroke!!.fmt).also { predTex?.release(); predTex = it }
        t.copyFrom(stroke!!, r); drawDabs(dabs, stroke!!, b); predRect = r; dirty = dirty.union(r.grow(live?.reach ?: BURN_MAX).clip(d.w, d.h))
    }
    private var predTex: Tex? = null
    private fun clearPrediction() { if (!predRect.isEmpty) { stroke!!.copyFrom(predTex!!, predRect); dirty = dirty.union(predRect.grow(live?.reach ?: BURN_MAX).clip(doc!!.w, doc!!.h)); predRect = IRect.EMPTY } }

    private fun commitLive() {
        val s = live ?: return; val d = doc!!
        if (s.area.isEmpty) { unmake(s); live = null; s.free(); schedule(); return }
        val g = gpu[s.layerId]!!; val r = s.area
        filter?.takeIf { it.paint }?.let { f -> // la pennellata allarga o restringe la zona dell'effetto
            val old = arrayOfNulls<Tile>(d.tileCount); for (i in old.indices) if (s.touched[i]) old[i] = Tile.of(readPixels(f.mask!!, d.tileRect(i))); f.steps += s.touched to old
            tmp!!.bindFbo(); glDisable(GL_BLEND); val p = prog(Shaders.LAYER_FS).tex("uLayer", 0, g.color); layerUniforms(p, g, true, s, f); p.tex("uBack", 4, null).i("uOut", 4); rect(p, r, d.w, d.h)
            f.mask!!.copyFrom(tmp!!, r); stroke!!.clear(rect = r); if (s.spec2 != null) stroke2!!.clear(rect = r)
            live = null; s.free(); invalidate(r); publish(false); return
        }
        val traces = if (s.onMask) null else marked(d, s)
        if (s.mode != 3) {
            val t = tmp!!; t.bindFbo(); glDisable(GL_BLEND)
            val p = prog(Shaders.LAYER_FS).tex("uLayer", 0, g.color); layerUniforms(p, g, true, s)
            p.tex("uBack", 4, null).i("uOut", if (s.onMask) 2 else 1); rect(p, r, d.w, d.h)
            if (s.onMask) { g.mask!!.bindFbo(); rect(prog(Shaders.COPY_FS).tex("uTex", 0, t), r, d.w, d.h) } else g.color.copyFrom(t, r)
            gpu[s.mateId]?.let { m -> t.bindFbo(); glDisable(GL_BLEND); val q = prog(Shaders.LAYER_FS).tex("uLayer", 0, m.color); layerUniforms(q, m, true, s, mate = true); q.tex("uBack", 4, null).i("uOut", 1); rect(q, r, d.w, d.h); m.color.copyFrom(t, r) }
            stroke!!.clear(rect = r)
        }
        if (s.spec2 != null) stroke2!!.clear(rect = r)
        live = null; s.free(); invalidate(r); frame(); if (!s.onMask) warnText(d.layers.first { it.id == s.layerId })
        val new = capture(d, s.layerId, s.onMask, s.touched).let { n -> if (s.onMask || traces === d.layers.first { it.id == s.layerId }.traces) n else n.update(s.layerId) { it.copy(traces = traces) } }.let { if (s.mateId in gpu) capture(it, s.mateId, false, s.touched) else it }; s.before?.let { doc = it }; push(new, uploaded = true); again = if (s.shaped) s to doc!! else null
    }

    /** Con che pennelli è dipinto il livello dopo [s]. Si chiama prima che il tratto si fonda col livello, perché è dal tratto che si vede dove passa. */
    private fun marked(d: Doc, s: Live): Traces? { val was = d.layers.first { it.id == s.layerId }.traces; val c = Traces.CELL
        if (s.mode == 3) { val ink = s.ink ?: return was // lo sfumino sposta il colore di altri pennelli: resta a loro
            if (s.solid != null) return was ?: null; val gw = Traces.across(d.w); val on = d.selection?.raw()
            fun hit(x: Int, y: Int) = if (s.wash[y * gw + x] && (on == null || (on[min(d.h - 1, y * c + c / 2) * d.w + min(d.w - 1, x * c + c / 2)].toInt() and 255) > 60)) 255 else 0
            return Traces.after(was, d.w, d.h, IRect(s.area.l / c, s.area.t / c, (s.area.r + c - 1) / c, (s.area.b + c - 1) / c), ::hit, ::hit, Traces.Companion.Way.PAINT, ink) }
        val way = if (s.mode == 1 && s.ink != null) Traces.Companion.Way.PAINT else if (s.mode == 1 && s.spec == null) Traces.Companion.Way.TINT else Traces.Companion.Way.WIPE
        if (was == null && way != Traces.Companion.Way.PAINT || way == Traces.Companion.Way.WIPE && s.opacity < .9f) return was
        val a = IRect(s.area.l / c, s.area.t / c, (s.area.r + c - 1) / c, (s.area.b + c - 1) / c); val t = Tex(a.w, a.h, Fmt.RGBA8); t.bindFbo(); glDisable(GL_BLEND)
        rect(prog(Shaders.PASSED_FS).tex("uTex", 0, stroke).tex("uSel", 1, sel).i("uHasSel", sel != null).iv("uOff", a.l, a.t).i("uCell", c), IRect(0, 0, a.w, a.h), a.w, a.h)
        val b = readPixels(t, IRect(0, 0, a.w, a.h)); t.release(); fun at(x: Int, y: Int) = ((y - a.t) * a.w + x - a.l) * 4
        return Traces.after(was, d.w, d.h, a, { x, y -> b[at(x, y)].toInt() and 255 }, { x, y -> b[at(x, y) + 1].toInt() and 255 }, way, s.ink, s.fill) }

    // ==== riempimento ====

    private var fillPixels: ByteArray? = null
    private var fillAt = 0 to 0
    private var fillColor = 0
    /** I contorni vengono letti da un altro livello (quello di riferimento). */
    private var fillOther = false
    private var fillAll = false

    /** Con [everywhere] cambiano tutte le zone di quel colore, non solo quella toccata. Con [own] contano solo i pixel del livello attivo, anche se c'è un livello di riferimento. */
    fun fillStart(x: Float, y: Float, color: Int, tolerance: Float, everywhere: Boolean = false, own: Boolean = false) = post {
        val d = doc ?: return@post; if (busy()) return@post
        val at = onCanvas(x, y) ?: return@post; val xi = at.x.toInt(); val yi = at.y.toInt(); if (xi !in 0 until d.w || yi !in 0 until d.h) return@post
        if (locked(listOf(d.active))) return@post
        val ref = d.layers.firstOrNull { it.reference && !own } ?: d.active; fillAll = everywhere
        fillPixels = read8(gpu[ref.id]!!.color, IRect(0, 0, d.w, d.h)); fillAt = xi to yi; fillColor = color; fillOther = ref.id != d.activeId
        live = Live(null, d.activeId, d.editMask, 1, 1f, d.active.alphaLock); live!!.fill = color; pair(live!!, d.active); doFill(tolerance)
    }

    fun fillUpdate(tolerance: Float) = post { if (fillPixels != null && live != null) doFill(tolerance) }
    fun fillEnd(ok: Boolean) = post { if (fillPixels != null) { fillPixels = null; if (ok) commitLive() else { live?.let { rollback(it); unmake(it) }; live = null; schedule() } } }

    private fun doFill(tol: Float) {
        val d = doc!!; val s = live!!; if (!s.area.isEmpty) rollback(s)
        val m = Masks.flood(fillPixels!!, d.w, d.h, fillAt.first, fillAt.second, tol, true, fillAll)
        val b = Masks.bounds(m, d.w, d.h); if (b.isEmpty) return
        val t = Tex(d.w, d.h, Fmt.R8); val bb = ByteBuffer.allocateDirect(m.size); bb.put(m); bb.flip(); t.upload(0, 0, d.w, d.h, bb)
        val at = (fillAt.second * d.w + fillAt.first) * 4; fun seed(k: Int) = (fillPixels!![at + k].toInt() and 255) / 255f
        stroke!!.bindFbo(); glDisable(GL_BLEND)
        rect(prog(MASK_FILL).tex("uTex", 0, t).f("uCol", (fillColor shr 16 and 255) / 255f, (fillColor shr 8 and 255) / 255f, (fillColor and 255) / 255f)
            .tex("uDst", 1, gpu[s.layerId]!!.color).i("uMode", if (s.onMask) 0 else if (fillOther) 2 else 1).f("uSeed", seed(0), seed(1), seed(2), seed(3)), b, d.w, d.h)
        t.release(); s.mark(d, b); invalidate(b)
    }

    // ==== selezione ====

    private var autoPixels: ByteArray? = null
    private var autoBase: Tile? = null
    private var autoAt = 0 to 0
    private var autoOp = Masks.Op.ADD
    private var featherBase: Tile? = null

    /** Una selezione vuota equivale a nessuna selezione: altrimenti bloccherebbe il disegno senza motivo apparente. */
    private fun select(d: Doc, m: ByteArray?, key: String? = null) {
        val s = m?.takeIf { a -> a.any { it != 0.toByte() } }
        if (s != null || d.selection != null) push(d.copy(selection = s?.let { Tile.of(it) }), key)
    }

    /** Traccia in coordinate tela (o dello schermo, se si guarda il modello: vale per ciò che si vede): mano libera, rettangolo o ellisse arrivano tutti come [Path]. */
    fun selectPath(path: Path, op: Masks.Op) = post {
        val d = doc ?: return@post; if (busy()) return@post
        val so = on3d; val w = if (so != null) sw else d.w; val h = if (so != null) sh else d.h; val b = Bitmap.createBitmap(w, h, Bitmap.Config.ALPHA_8)
        Canvas(b).drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG))
        val raw = ByteBuffer.allocate(b.rowBytes * h); b.copyPixelsToBuffer(raw); val a = raw.array(); val rb = b.rowBytes; b.recycle()
        var m = if (rb == w) a else ByteArray(w * h) { a[it / w * rb + it % w] }
        if (so != null) { aim(so); val s = Tex(w, h, Fmt.R8); whole(s, m); val t = Tex(d.w, d.h, Fmt.R8).apply { clear() }; so.cast(Shaders.CAST_FS, t, false) { it.tex("uShot", 0, s) }; m = readPixels(t, IRect(0, 0, d.w, d.h)); s.release(); t.release() }
        select(d, Masks.combine(d.selection?.raw(), m, op))
    }

    fun selectAuto(x: Float, y: Float, tolerance: Float, op: Masks.Op) = post {
        val d = doc ?: return@post; if (busy()) return@post
        val at = onCanvas(x, y) ?: return@post; val xi = at.x.toInt(); val yi = at.y.toInt(); if (xi !in 0 until d.w || yi !in 0 until d.h) return@post
        val ref = d.layers.firstOrNull { it.reference } ?: d.active
        autoPixels = read8(gpu[ref.id]!!.color, IRect(0, 0, d.w, d.h)); autoBase = d.selection; autoAt = xi to yi; autoOp = op
        coalesceKey = null; autoRun(tolerance)
    }
    fun selectAutoUpdate(tolerance: Float) = post { if (autoPixels != null) autoRun(tolerance) }
    fun selectAutoEnd() = post { autoPixels = null; autoBase = null }
    private fun autoRun(t: Float) { val d = doc!!; select(d, Masks.combine(autoBase?.raw(), Masks.flood(autoPixels!!, d.w, d.h, autoAt.first, autoAt.second, t), autoOp), "auto") }

    fun selectInvert() = post { val d = doc ?: return@post; if (!busy()) select(d, d.selection?.let { Masks.invert(it.raw()) }) }
    fun selectNone() = post { val d = doc ?: return@post; if (!busy() && d.selection != null) push(d.copy(selection = null)) }
    /** L'ultima selezione di questo disegno, con la parte del modello su cui stava. */
    private var lastSel: Pair<Int, Tile>? = null
    /** Riprende l'ultima selezione tolta; [cb] riceve falso se non ce n'è una. */
    fun reselect(cb: (Boolean) -> Unit) = post { val d = doc ?: return@post; if (busy()) return@post; val s = lastSel?.takeIf { it.first == d.part && d.selection == null }?.second; if (s != null && s.raw().size == d.w * d.h) { push(d.copy(selection = s)); reply(cb, true) } else reply(cb, d.selection != null) }
    fun selectAll() = post { val d = doc ?: return@post; if (!busy()) select(d, ByteArray(d.w * d.h) { -1 }) }
    fun selectLayer(id: Int) = post { val d = doc ?: return@post; if (!busy()) { val p = read8(gpu[id]!!.color, IRect(0, 0, d.w, d.h)); select(d, ByteArray(d.w * d.h) { p[it * 4 + 3] }) } }
    fun selectFeather(radius: Int) = post {
        val d = doc ?: return@post; val s = d.selection ?: return@post; if (busy()) return@post
        if (coalesceKey != "feather") featherBase = s
        select(d, Masks.feather(featherBase!!.raw(), d.w, d.h, radius), "feather")
    }

    /** Copia (o taglia) la parte selezionata del livello attivo; con [all] copia l'intera immagine visibile. */
    fun copy(cut: Boolean, all: Boolean = false) = post {
        val d = doc ?: return@post; if (busy()) return@post
        val area = IRect(0, 0, d.w, d.h)
        if (cut && locked(listOf(d.active))) return@post
        val src = if (all) Tex(d.w, d.h, cf).also { composite(area, it) } else gpu[d.activeId]!!.color
        val t = tmp!!; t.bindFbo(); glDisable(GL_BLEND)
        rect(prog(Shaders.CUT_FS).tex("uTex", 0, src).tex("uSel", 1, sel).i("uHasSel", sel != null).f("uKeep", 1f), area, d.w, d.h)
        clipboard = Clip(d.w, d.h, d.depth, d.space.p3, listOf(Layer(1, tr("Da selezione"), Array(d.tileCount) { Tile.of(readPixels(t, d.tileRect(it))) }, traces = if (all) tracesOf(d, d.layers.filter { !it.material }) else d.active.traces)))
        if (all) src.release()
        if (cut) fillWhole(0, 2)
    }

    fun paste() = post {
        val d = doc ?: return@post; if (busy() || !room(d)) return@post
        val c = clipboard ?: return@post main.post { onError(tr("Non c'è nulla da incollare")) }.let {}
        push(d.adding(adapted(c, d)).copy(selection = null))
    }

    // ==== trasformazione ====

    /** Livelli mostrati con un contenuto provvisorio (trasformazione o regolazione in corso). */
    private val over = HashMap<Int, GpuLayer>()
    private var overId = -1
    private var floatTex: Tex? = null
    private var cutTex: Tex? = null
    private var floatNewLayer = false

    private fun freeFloat() { over.values.forEach { it.color.release(); it.mask?.release() }; over.clear(); listOf(floatTex, cutTex, floatInk, fxShot, fxBase).forEach { it?.release() }; floatTex = null; cutTex = null; floatInk = null; fxShot = null; fxBase = null; fxStale = false; fxArgs = null; floatCam = null; floatMesh = null; overId = -1; liqForget() }

    // Sul modello la parte da spostare è un'istantanea presa da [floatCam], grande come lo schermo, che si riappoggia da dove si guarda.
    private var floatCam: Cam? = null
    private var floatMesh: FloatArray? = null
    private var floatInterp = 1
    private var floatInk: Tex? = null
    /** Vero se la parte staccata è tornata esattamente dov'era. */
    private fun unmoved(): Boolean { val m = floatMesh ?: return true; return floatCam == cam && (0 until m.size / 5).all { i -> val w = m[i * 5 + 2]; Math.abs(m[i * 5] / w - m[i * 5 + 3] * sw) < .01f && Math.abs(m[i * 5 + 1] / w - m[i * 5 + 4] * sh) < .01f } }

    /** Separa il livello in parte da spostare ([floatTex]) e parte che resta ([cutTex]). */
    private fun cutOut(id: Int, mips: Boolean) {
        val d = doc!!; val c = cutTex!!; val so = solid; val from = floatCam
        if (so != null && from != null) { val src = gpu[id]!!.color; val t = tmp!!; t.bindFbo(); glDisable(GL_BLEND); rect(prog(Shaders.CUT_FS).tex("uTex", 0, src).tex("uSel", 1, sel).i("uHasSel", sel != null).f("uKeep", 1f), IRect(0, 0, d.w, d.h), d.w, d.h)
            aim(so, from); floatTex?.release(); floatTex = so.shot(t, sharp(), true); c.copyFrom(src); so.cast(Shaders.CAST_CUT_FS, c, false) { it.tex("uLayer", 0, src).tex("uSel", 2, sel).i("uHasSel", sel != null) }; return }
        val f = floatTex!!
        for ((t, k) in listOf(f to 1f, c to 0f)) { t.bindFbo(); glDisable(GL_BLEND); rect(prog(Shaders.CUT_FS).tex("uTex", 0, gpu[id]!!.color).tex("uSel", 1, sel).i("uHasSel", sel != null).f("uKeep", k), IRect(0, 0, d.w, d.h), d.w, d.h) }
        if (mips) f.genMips()
    }

    /** Stacca il contenuto (selezionato) dei livelli scelti, o di quello attivo. Risponde nulla se non c'è niente da spostare. */
    fun transformStart(ids: Collection<Int>, cb: (FloatInfo?) -> Unit) = post {
        val d = doc ?: return@post reply(cb, null); if (busy()) return@post reply(cb, null)
        val ls = d.roots(ids).flatMap { it.leaves() }.ifEmpty { listOf(d.active) }; if (locked(ls)) return@post reply(cb, null); val all = IRect(0, 0, d.w, d.h)
        floatCam = on3d?.let { cam }; val w = if (floatCam != null) sw else d.w; val h = if (floatCam != null) sh else d.h
        if (floatCam == null) floatTex = Tex(d.w, d.h, cf, mips = true); cutTex = Tex(d.w, d.h, cf); floatNewLayer = false
        fun alpha(): ByteArray { val f = floatTex!!; if (floatCam == null) return read8(f, all); val q = Tex(w, h, Fmt.RGBA8); q.bindFbo(); glDisable(GL_BLEND); rect(prog(Shaders.SCALE_FS).tex("uTex", 0, f).f("uOutSize", w.toFloat(), h.toFloat()).f("uBg", 0f, 0f, 0f, 0f), IRect(0, 0, w, h), w, h); return readPixels(q, IRect(0, 0, w, h)).also { q.release() } }
        var b = IRect.EMPTY; val rims = ArrayList<V>(); val used = ArrayList<Layer>()
        for (l in ls) { if (ls.size > 1 && l.tiles.all { it == null }) continue
            cutOut(l.id, ls.size == 1); val px = alpha(); val m = ByteArray(w * h) { px[it * 4 + 3] }; val k = Masks.bounds(m, w, h); if (!k.isEmpty) { b = b.union(k); rims += Masks.rims(m, w, h, k); used += l } }
        if (b.isEmpty) { freeFloat(); return@post reply(cb, null) }
        for (l in used) lift(d, l.id)
        if (used.size == 1 && ls.size > 1) cutOut(used[0].id, true)
        reply(cb, FloatInfo(b, rims))
    }

    private fun lift(d: Doc, id: Int) { val g = gpu[id]!!; over[id] = GpuLayer(Tex(d.w, d.h, cf).also { it.copyFrom(g.color) }, g.mask?.takeIf { sel == null && floatCam == null }?.let { m -> Tex(d.w, d.h, Fmt.R8).also { it.copyFrom(m) } }) }

    /** Inserisce un'immagine in un livello nuovo, già in trasformazione. */
    fun insertBitmap(bmp: Bitmap, name: String, cb: (FloatInfo?) -> Unit) = post {
        val d = doc ?: return@post reply(cb, null); if (busy() || !room(d)) return@post reply(cb, null)
        val n = d.insertAbove(Layer(nextId(d), name, emptyTiles(d))); push(n)
        floatTex = upload(bmp, true); cutTex = Tex(d.w, d.h, cf).apply { clear() }; over[n.activeId] = GpuLayer(Tex(d.w, d.h, cf).apply { clear() }); floatNewLayer = true; floatCam = on3d?.let { cam }
        reply(cb, FloatInfo(IRect(0, 0, bmp.width, bmp.height)))
    }

    private fun upload(b: Bitmap, mips: Boolean): Tex {
        if (b.config == Bitmap.Config.RGBA_F16 && doc?.depth == 16) {
            var c = b; if (b.colorSpace != colorSpace()) { c = Bitmap.createBitmap(b.width, b.height, Bitmap.Config.RGBA_F16, true, colorSpace()); Canvas(c).drawBitmap(b, 0f, 0f, null) }
            val bb = ByteBuffer.allocateDirect(c.rowBytes * c.height); c.copyPixelsToBuffer(bb); bb.flip(); return Tex(c.width, c.height, Fmt.RGBA16F, mips = mips).apply { upload(0, 0, w, h, bb); if (mips) genMips() }
        }
        val cs = colorSpace(); var c = if (b.config == Bitmap.Config.ARGB_8888) b else b.copy(Bitmap.Config.ARGB_8888, false)
        if ((c.colorSpace ?: SRGB) != cs) { val src = c; c = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888, true, cs); Canvas(c).drawBitmap(src, 0f, 0f, null) }
        val bb = ByteBuffer.allocateDirect(c.width * c.height * 4); c.copyPixelsToBuffer(bb); bb.flip()
        return Tex(c.width, c.height, Fmt.RGBA8, mips = mips).apply { upload(0, 0, w, h, bb); if (mips) genMips() }
    }

    /** [mesh]: triangoli come x·w, y·w, w, u, v in pixel della tela (dello schermo, sul modello) e 0..1 dell'immagine. [interp]: 0 netto, 1 lineare, 2 bicubico. */
    fun transformUpdate(mesh: FloatArray, interp: Int) = post { if (floatTex != null) { renderFloat(mesh, interp); invalidateAll() } }

    private fun renderFloat(mesh: FloatArray, interp: Int) {
        floatMesh = mesh; floatInterp = interp; val so = on3d
        if (floatCam != null && so != null) { val k = sharp(); val iw = (sw * k).toInt(); val ih = (sh * k).toInt(); val ink = floatInk?.takeIf { it.w == iw && it.h == ih } ?: Tex(iw, ih, cf).also { floatInk?.release(); floatInk = it }
            for ((id, o) in over) { if (over.size > 1) cutOut(id, true); ink.clear(); warp(ink, floatTex!!, mesh, interp, sw, sh); aim(so); o.color.copyFrom(cutTex!!); so.cast(Shaders.CAST_FS, o.color, true) { it.tex("uShot", 0, ink) } }; return }
        for ((id, o) in over) {
            if (over.size > 1) cutOut(id, true)
            o.color.copyFrom(cutTex!!); warp(o.color, floatTex!!, mesh, interp)
            o.mask?.let { m -> m.clear(1f, 1f, 1f, 1f); warp(m, gpu[id]!!.mask!!, mesh, interp) } // fuori dal riquadro la maschera lascia vedere
        }
    }

    private fun warp(o: Tex, src: Tex, mesh: FloatArray, interp: Int, w: Int = o.w, h: Int = o.h) {
        o.bindFbo(); glEnable(GL_BLEND); glBlendEquation(GL_FUNC_ADD); glBlendFunc(GL_ONE, GL_ONE_MINUS_SRC_ALPHA)
        prog(Shaders.MESH_FS, Shaders.MESH_VS).tex("uTex", 0, src).i("uInterp", interp).f("uSize", w.toFloat(), h.toFloat())
        drawMesh(mesh, mesh.size / 5, GL_TRIANGLES); glDisable(GL_BLEND)
    }

    private fun drawMesh(m: FloatArray, n: Int, mode: Int) {
        meshBuf.set(m, n * 5); glEnableVertexAttribArray(0); glEnableVertexAttribArray(1)
        glVertexAttribPointer(0, 3, GL_FLOAT, false, 20, 0); glVertexAttribPointer(1, 2, GL_FLOAT, false, 20, 12)
        glDrawArrays(mode, 0, n); glDisableVertexAttribArray(0); glDisableVertexAttribArray(1); glBindBuffer(GL_ARRAY_BUFFER, 0)
    }

    /** Una posa del contenuto staccato. [affine]: lo stesso spostamento come trasformazione della tela, se non deforma; così i testi restano testi. [mesh]: come in [transformUpdate]. */
    class Pose(val affine: FloatArray?, val mesh: () -> FloatArray)

    /** Con [ok] il contenuto resta dov'è. [trail]: le pose per cui è passato, dalla prima: restano nella cronologia, una per passo. */
    fun transformEnd(ok: Boolean, affine: FloatArray? = null, trail: List<Pose> = emptyList()) = post {
        val d = doc ?: return@post; if (floatTex == null) return@post
        if (ok && !(floatCam != null && !floatNewLayer && unmoved())) { val from = if (floatCam != null) viewOf() else null; val flat = floatCam == null && cam == null && !floatNewLayer; val ids = over.keys.toList(); val interp = floatInterp
            val n = settle(d, affine?.takeIf { floatCam == cam }, from, true); if (floatNewLayer) coalesceKey = "insert"
            push(n, if (floatNewLayer) "insert" else null, uploaded = true); coalesceKey = null
            if (flat && trail.isNotEmpty()) { for (p in trail) { undo.addLast(Step(null, emptyList(), Shift(d, ids, p, interp))); stepNo++ }; trim(); publish(false) }
        } else { val undoNew = floatNewLayer; freeFloat(); if (undoNew) { travel(undo, redo); redo.removeLastOrNull(); publish() } }
        invalidateAll()
    }

    /** Mette nel documento il contenuto staccato, com'è adesso. */
    private fun settle(d: Doc, affine: FloatArray?, from: List<Float>?, warn: Boolean): Doc {
        var n = d; val texts = if (affine != null && d.selection == null) over.keys.mapNotNull { id -> d.layers.first { it.id == id }.let { l -> l.text?.takeIf { it.view == from }?.let { l.id to it.mapped(affine) } } } else emptyList()
        val drift = d.layers.filter { it.id in over && it.traces != null }.associate { it.id to drifted(d, it.traces!!) }
        for ((id, o) in over) { val g = gpu[id]!!; g.color.copyFrom(o.color); n = capture(n, id, false, null); if (id in drift) n = n.update(id) { it.copy(traces = drift[id]) }; if (o.mask != null) { g.mask!!.copyFrom(o.mask!!); n = capture(n, id, true, null) } }
        if (warn) over.keys.filter { id -> texts.none { it.first == id } }.forEach { id -> warnText(d.layers.first { it.id == id }) }
        freeFloat(); n = n.copy(selection = null)
        for ((id, s) in texts) { if (s.raster) { n = n.update(id) { it.copy(text = s) }; continue }; n = n.update(id) { it.copy(text = s, tiles = textTiles(d, s)) }; n.layers.first { it.id == id }.tiles.forEachIndexed { i, t -> uploadTile(gpu[id]!!.color, d.tileRect(i), t) } }
        uploadSelection(n); return n }

    /** I pennelli seguono ciò che si è spostato. Sul modello non si sa dove finiscono: lì si dimenticano. */
    private fun drifted(d: Doc, m: Traces): Traces? { val on = d.selection?.raw(); val c = Traces.CELL; fun chosen(x: Int, y: Int) = on == null || (on[min(d.h - 1, y * c + c / 2) * d.w + min(d.w - 1, x * c + c / 2)].toInt() and 255) > 127
        val mesh = floatMesh; val gw = Traces.across(d.w); val gh = Traces.across(d.h); if (floatNewLayer) return m; if (mesh == null && floatCam == null) return m
        fun sheet(b: ByteArray) = Tex(gw, gh, Fmt.RGBA8).also { t -> val bb = ByteBuffer.allocateDirect(b.size); bb.put(b); bb.flip(); t.upload(0, 0, gw, gh, bb) }
        val stay = m.image(d.w, d.h, ::chosen); if (floatCam != null) return m.fromImage(d.w, d.h, stay)
        val out = sheet(stay); val go = sheet(m.image(d.w, d.h) { x, y -> !chosen(x, y) }); warp(out, go, mesh!!, 0, d.w, d.h); return m.fromImage(d.w, d.h, readPixels(out, IRect(0, 0, gw, gh))).also { out.release(); go.release() } }

    /** Rifà un passo intermedio di Trasforma. Le tele restano già a posto per il documento che restituisce. */
    private fun replay(s: Shift): Doc { val b = s.base; val cur = doc; doc = b; sync(cur, b); floatCam = null; floatNewLayer = false
        floatTex = Tex(b.w, b.h, cf, mips = true); cutTex = Tex(b.w, b.h, cf); for (id in s.ids) lift(b, id); if (s.ids.size == 1) cutOut(s.ids[0], true)
        renderFloat(s.pose.mesh(), s.interp); return settle(b, s.pose.affine, null, false) }

    // ==== regolazioni ====

    private class Fx(val kind: Filter) {
        /** Effetto dipinto a pennello: si vede solo dove [mask] è piena. [steps]: maschera com'era prima di ogni pennellata. */
        var paint = false; var mask: Tex? = null; val steps = ArrayList<Pair<BitSet, Array<Tile?>>>()
    }

    private var filter: Fx? = null
    private var fxTmp: Tex? = null
    private var disp: Array<Tex>? = null

    fun filterStart(kind: Filter, cb: (Boolean) -> Unit) = post {
        val d = doc ?: return@post reply(cb, false); if (busy() || locked(listOf(d.active))) return@post reply(cb, false)
        filter = Fx(kind); overId = d.activeId
        over[overId] = GpuLayer(Tex(d.w, d.h, cf).also { it.copyFrom(gpu[d.activeId]!!.color) })
        val so = on3d?.takeIf { kind == Filter.PERSPECTIVE || kind == Filter.LIQUIFY }; if (so != null) { aim(so); fxShot = so.shot(gpu[d.activeId]!!.color, sharp(), true) }
        if (kind == Filter.LIQUIFY) { disp = shifts(d); liqAmount = 1f; publish(false) }
        reply(cb, true)
    }

    /** Sul modello: il livello visto dallo schermo, da cui l'effetto prende i colori; [fxStale] se poi il modello è stato girato. */
    private var fxShot: Tex? = null
    private var fxStale = false
    private var fxArgs: Pair<FloatArray, Int>? = null
    /** Fluidifica: ciò che si è già ottenuto dai punti di vista precedenti. */
    private var fxBase: Tex? = null
    private fun shifts(d: Doc): Array<Tex> { val w = if (fxShot != null) sw else d.w; val h = if (fxShot != null) sh else d.h; return Array(2) { Tex((w + 1) / 2, (h + 1) / 2, Fmt.RG16F).apply { clear() } } }
    /** Le due regolazioni che spostano i colori lungo lo schermo: si applicano ai punti visibili della superficie. */
    private fun castFilter(k: Filter, v: FloatArray, mode: Int) { val so = on3d ?: return; val out = over[overId]!!.color; val d = doc!!; aim(so)
        if (fxStale) { fxStale = false; if (k == Filter.LIQUIFY) { fxBase = (fxBase ?: Tex(d.w, d.h, cf)).also { it.copyFrom(out) }; disp?.forEach { it.release() }; disp = shifts(d); liqForget(); publish(false) }; fxShot!!.release(); fxShot = so.shot(fxBase ?: gpu[overId]!!.color, sharp(), true) }
        val src = fxBase ?: gpu[overId]!!.color; out.copyFrom(src)
        so.cast(if (k == Filter.LIQUIFY) Shaders.CAST_WARP_FS else Shaders.CAST_BLUR_FS, out, false) { p -> p.tex("uShot", 0, fxShot).tex("uLayer", 2, src).tex("uSel", 3, sel).tex("uDisp", 4, disp?.get(0)).i("uHasSel", sel != null); if (k == Filter.LIQUIFY) p.f("uAmount", liqAmount) else p.fv("P[0]", floatArrayOf(v[0], v[1], v[2], v[3], mode.toFloat())) } }

    /** Come sono distribuiti i colori del livello attivo, o della sua parte selezionata. */
    fun histogram(cb: (Histogram?) -> Unit) = post {
        val d = doc ?: return@post reply(cb, null); val src = gpu[d.activeId]?.color ?: return@post reply(cb, null); val w = min(d.w, 512); val h = min(d.h, 512)
        val t = Tex(w, h, Fmt.RGBA8); t.bindFbo(); glDisable(GL_BLEND)
        rect(prog(Shaders.COUNT_FS).tex("uTex", 0, src).tex("uSel", 1, sel).i("uHasSel", sel != null).f("uStep", d.w / w.toFloat(), d.h / h.toFloat()), IRect(0, 0, w, h), w, h); val px = readPixels(t, IRect(0, 0, w, h)); t.release()
        val n = List(3) { IntArray(256) }; for (i in 0 until w * h) if (px[i * 4 + 3].toInt() and 255 > 127) for (c in 0..2) n[c][px[i * 4 + c].toInt() and 255]++
        reply(cb, Histogram(n))
    }

    /** L'effetto su tutto il livello, oppure solo dove passa il pennello. */
    fun filterPaint(on: Boolean) = post {
        val f = filter ?: return@post; val d = doc!!; if (live != null || f.paint == on) return@post
        f.paint = on; f.steps.clear(); if (on) (f.mask ?: Tex(d.w, d.h, cf).also { f.mask = it }).clear()
        invalidateAll(); publish(false)
    }
    private fun fxUndo() { val f = filter!!; val d = doc!!; val (b, old) = f.steps.removeLastOrNull() ?: return; for (i in old.indices) if (b[i]) uploadTile(f.mask!!, d.tileRect(i), old[i]); invalidateAll(); publish(false) }

    fun filterUpdate(v: FloatArray, mode: Int, lut: ByteArray?) = post { filter?.let { if (it.kind != Filter.LIQUIFY) { runFilter(it.kind, v, mode, lut); invalidateAll() } } }

    private fun pass(fs: String, src: Tex, orig: Tex, dst: Tex, par: FloatArray, last: Boolean, dx: Float = 0f, dy: Float = 0f, aux: Tex? = null) {
        dst.bindFbo(); glDisable(GL_BLEND)
        val p = prog(fs).tex("uSrc", 0, src).tex("uOrig", 1, orig).tex("uSel", 2, sel).tex("uAux", 3, aux).i("uHasSel", sel != null).i("uLast", last).f("uDir", dx, dy).fv("P[0]", par.copyOf(12))
        rect(p, IRect(0, 0, dst.w, dst.h), dst.w, dst.h)
    }

    private fun runFilter(k: Filter, v: FloatArray, mode: Int, lut: ByteArray?) {
        if (fxShot != null) { fxArgs = v to mode; return castFilter(k, v, mode) }
        val src = gpu[overId]!!.color; val out = over[overId]!!.color; val d = doc!!; val t = tmp!!
        fun t2() = fxTmp?.takeIf { it.w == d.w && it.h == d.h } ?: Tex(d.w, d.h, cf).also { fxTmp?.release(); fxTmp = it }
        when (k) {
            Filter.HSB -> pass(Shaders.HSB, src, src, out, v, true)
            Filter.BALANCE -> pass(Shaders.BALANCE, src, src, out, v, true)
            Filter.CURVES, Filter.GRADIENT -> {
                val l = Tex(256, 1, Fmt.RGBA8); val bb = ByteBuffer.allocateDirect(1024); bb.put(lut ?: return); bb.flip(); l.upload(0, 0, 256, 1, bb)
                pass(if (k == Filter.CURVES) Shaders.CURVES else Shaders.GRADMAP, src, src, out, v, true, aux = l); l.release() }
            Filter.GAUSS -> { pass(Shaders.GAUSS, src, src, t, v, false, 1f, 0f); pass(Shaders.GAUSS, t, src, out, v, true, 0f, 1f) }
            Filter.MOTION -> pass(Shaders.MOTION, src, src, out, v, true)
            // v: intensità, direzione, centro x e y.
            Filter.PERSPECTIVE -> { val p = floatArrayOf(v[0], v[2], v[3], v[1], 1 / 32f, mode.toFloat()); pass(Shaders.PERSPECTIVE, src, src, t, p, false); p[4] = 1f; pass(Shaders.PERSPECTIVE, t, src, out, p, true) }
            Filter.CLONE -> return
            Filter.NOISE -> pass(Shaders.NOISE, src, src, out, floatArrayOf(v[0], v[1], mode.toFloat(), v.getOrElse(4) { 0f }, v.getOrElse(2) { 5f }, v.getOrElse(3) { 0f }, v.getOrElse(5) { 0f }), true)
            Filter.SHARPEN -> pass(Shaders.SHARPEN, src, src, out, v, true)
            Filter.BLOOM -> { pass(Shaders.BRIGHT, src, src, t, v, false); pass(Shaders.GAUSS, t, src, t2(), v, false, 1f, 0f); pass(Shaders.GAUSS, t2(), src, t, v, false, 0f, 1f); pass(Shaders.BLOOM, t, src, out, v, true) }
            Filter.HALFTONE -> pass(Shaders.HALFTONE, src, src, out, floatArrayOf(v[0], v[1], mode.toFloat()), true)
            Filter.CHROMA -> pass(Shaders.CHROMA, src, src, out, floatArrayOf(v[0], mode.toFloat(), v[1]), true)
            Filter.GLITCH -> { fun k(i: Int) = v.getOrElse(i) { 0f }
                if (mode == 0) pass(Shaders.GLITCH, src, src, out, floatArrayOf(k(1), k(2), k(12), k(3)), true)
                else pass(Shaders.BREAK, src, src, out, floatArrayOf(mode.toFloat(), k(0), k(12), if (mode == 2) k(6) else k(4), if (mode == 2) k(7) else k(5), k(8), k(9), k(10), k(11)), true) }
            Filter.LIQUIFY -> pass(Shaders.WARP, src, src, out, floatArrayOf(liqAmount), true, aux = disp!![0])
        }
    }

    /** Un movimento del pennello di fluidificazione; [kind] è il posto del modo in [Filter.LIQUIFY]. Per "Bordo" (6) [dx] e [dy] sono la direzione della linea, lunga 1. [wild]: quanto è irregolare la spinta. */
    fun liquify(kind: Int, x: Float, y: Float, dx: Float, dy: Float, size: Float, strength: Float, wild: Float = 0f) = post {
        val f = filter ?: return@post; if (disp == null) return@post; if (fxStale) runFilter(f.kind, FloatArray(0), 0, null)
        // Ciò che si era ridotto resta com'è: la spinta nuova arriva intera.
        if (liqMark || liqSteps.canRedo) { liqMark = false; liqOpen = true; liqStep() }
        if (liqAmount != 1f) { shove(Shove(8, 0f, 0f, 0f, 0f, 1f, liqAmount, 0f)); liqAmount = 1f }
        shove(Shove(kind, x, y, dx, dy, size, strength, wild)); runFilter(f.kind, FloatArray(0), 0, null); invalidateAll()
    }

    // I passi di Fluidifica. Le spinte si ricordano una per una; ogni tanto si tiene anche una copia della deformazione, per non doverle rifare tutte.
    private class Shove(val kind: Int, val x: Float, val y: Float, val dx: Float, val dy: Float, val size: Float, val strength: Float, val wild: Float)
    private val shoves = ArrayList<Shove>()
    /** Quante spinte contano adesso: le altre sono state annullate. */
    private var shoved = 0
    private val shots = java.util.TreeMap<Int, Tex>()
    /** Quante spinte contavano, e quanto valeva tutto l'effetto. */
    private val liqSteps = com.enricomika.prodraw.input.Steps<Pair<Int, Float>>(500)
    private var liqMark = false; private var liqOpen = false
    private fun liqForget() { shoves.clear(); shoved = 0; shots.values.forEach { it.release() }; shots.clear(); liqSteps.clear(); liqOpen = false }
    private fun liqTrim() { while (shoves.size > shoved) shoves.removeAt(shoves.lastIndex); shots.tailMap(shoved, false).let { m -> m.values.forEach { it.release() }; m.clear() } }
    private fun shove(s: Shove) { liqTrim(); shoves += s; shoved++; act(s) }
    private fun act(s: Shove) { if (s.kind == WIPE) disp!!.forEach { it.clear() } else shift(s.kind, s.x, s.y, s.dx, s.dy, s.size, s.strength, s.wild) }
    private fun liqStep(key: String? = null) { liqTrim(); val had = liqSteps.canUndo && liqSteps.open(key) != null; liqSteps.mark(shoved to liqAmount, key); publish(false); if (had || shoved in shots) return
        val d = disp!![0]; shots[shoved] = Tex(d.w, d.h, Fmt.RG16F).also { it.copyFrom(d) }
        // Oltre il limite se ne va la copia più vicina alle altre, mai le ultime due.
        val most = (LIQ_BYTES / (d.w * d.h * 4L)).toInt().coerceIn(3, 40); while (shots.size > most) { val k = shots.keys.toList(); val i = (0 until k.size - 2).minBy { k[it + 1] - if (it == 0) 0 else k[it - 1] }; shots.remove(k[i])!!.release() } }
    private fun liqGo(s: Pair<Int, Float>) { val (n, a) = s; val near = shots.floorEntry(n); var i = if (shoved <= n && (near == null || near.key <= shoved)) shoved else { if (near == null) disp!!.forEach { it.clear() } else disp!![0].copyFrom(near.value); near?.key ?: 0 }
        while (i < n) act(shoves[i++]); shoved = n; liqAmount = a; runFilter(Filter.LIQUIFY, FloatArray(0), 0, null); invalidateAll(); publish(false) }
    private fun liqNow(cb: (Float, Boolean) -> Unit) { val a = liqAmount; val some = fxBase != null || shoved > 0 && shoves[shoved - 1].kind != WIPE; main.post { cb(a, some) } }
    /** Comincia un tratto: la sua prima spinta sarà un passo nuovo. */
    fun liquifyMark() = post { liqMark = true; liqOpen = false }
    /** Il tratto in corso non vale: torna com'era prima, senza che si possa ripetere. */
    fun liquifyCancel(cb: (Float, Boolean) -> Unit) = post { liqMark = false; if (filter?.kind == Filter.LIQUIFY && liqOpen) { liqOpen = false; liqSteps.drop()?.let { liqGo(it); liqTrim() }; liqNow(cb) } }
    /** Un passo indietro o avanti. Risponde quanto vale l'effetto e se ce n'è ancora. */
    fun liquifyTravel(back: Boolean, cb: (Float, Boolean) -> Unit) = post { if (filter?.kind != Filter.LIQUIFY || disp == null) return@post; liqMark = false; liqOpen = false; val now = shoved to liqAmount
        if (fxStale) { runFilter(Filter.LIQUIFY, FloatArray(0), 0, null); invalidateAll() } else (if (back) liqSteps.undo(now) else liqSteps.redo(now))?.let(::liqGo); liqNow(cb) }

    private fun shift(kind: Int, x: Float, y: Float, dx: Float, dy: Float, size: Float, strength: Float, wild: Float) { val dd = disp!!; val dst = dd[1]; dst.bindFbo(); glDisable(GL_BLEND)
        val p = prog(Shaders.LIQ_FS).tex("uDisp", 0, dd[0]).f("uC", x, y).f("uV", dx, dy).f("uDispSize", dst.w.toFloat(), dst.h.toFloat()).f("uR", size / 2f).f("uS", strength).f("uCanvasScale", 2f).f("uWild", wild).i("uKind", kind)
        rect(p, IRect(0, 0, dst.w, dst.h), dst.w, dst.h); disp = arrayOf(dd[1], dd[0]) }

    /** Quanto conta tutto ciò che si è spinto finora, da 0 a 1. */
    private var liqAmount = 1f
    fun liquifyAmount(v: Float) = post { val f = filter ?: return@post; if (disp == null) return@post; if (fxStale) runFilter(f.kind, FloatArray(0), 0, null); liqStep("amount"); liqAmount = v; runFilter(f.kind, FloatArray(0), 0, null); invalidateAll() }
    /** Toglie ogni spinta senza chiudere Fluidifica. */
    fun liquifyReset() = post { val f = filter ?: return@post; val d = doc ?: return@post; if (disp == null) return@post; val so = on3d; if (fxShot == null || !fxStale && fxBase == null) { liqStep(); shove(Shove(WIPE, 0f, 0f, 0f, 0f, 0f, 0f, 0f)); liqAmount = 1f; runFilter(f.kind, FloatArray(0), 0, null); invalidateAll(); return@post }
        // Sul modello, girato nel frattempo, si riparte da un'istantanea nuova: i passi di prima non valgono più.
        disp?.forEach { it.release() }; disp = shifts(d); liqAmount = 1f; liqForget(); publish(false)
        if (so != null) { fxStale = false; fxBase?.release(); fxBase = null; fxShot!!.release(); aim(so); fxShot = so.shot(gpu[overId]!!.color, sharp(), true) }
        runFilter(f.kind, FloatArray(0), 0, null); invalidateAll() }

    fun filterEnd(keep: Boolean) = post {
        val d = doc ?: return@post; val f = filter ?: return@post; if (live != null) return@post
        val id = overId; val ok = keep && (!f.paint || f.steps.isNotEmpty()); val g = gpu[id]!!
        if (ok && f.paint) { tmp!!.bindFbo(); glDisable(GL_BLEND); val p = prog(Shaders.LAYER_FS).tex("uLayer", 0, g.color); layerUniforms(p, g, true, null, f); p.tex("uBack", 4, null).i("uOut", 1); rect(p, IRect(0, 0, d.w, d.h), d.w, d.h); g.color.copyFrom(tmp!!) }
        else if (ok) g.color.copyFrom(over[id]!!.color)
        filter = null; f.mask?.release(); if (ok) warnText(d.active) else publish(false)
        freeFloat(); disp?.forEach { it.release() }; disp = null; fxTmp?.release(); fxTmp = null
        if (ok) push(capture(d, id, false, null), uploaded = true)
        invalidateAll()
    }

    fun invert() = post {
        val d = doc ?: return@post; if (busy() || locked(listOf(d.active))) return@post; warnText(d.active)
        val src = gpu[d.activeId]!!.color; val t = tmp!!
        val l = Tex(256, 1, Fmt.RGBA8); val lut = Curve.lut(listOf(listOf(0f to 1f, 1f to 0f)) + List(3) { listOf(0f to 0f, 1f to 1f) })
        val bb = ByteBuffer.allocateDirect(1024); bb.put(lut); bb.flip(); l.upload(0, 0, 256, 1, bb)
        pass(Shaders.CURVES, src, src, t, FloatArray(0), true, aux = l); l.release(); src.copyFrom(t); invalidateAll()
        push(capture(d, d.activeId, false, null), uploaded = true)
    }

    // ==== lettura ====

    fun pick(x: Float, y: Float, layerOnly: Boolean, cb: (Int) -> Unit) = post {
        val d = doc ?: return@post; val so = on3d; val other = if (so != null) cam!!.strike(so.mesh, x, y, sw, sh, hidden = d.veils)?.takeIf { it.first != d.part } else null
        val far = other?.let { so!!.pad(it.first) }; val at = if (far != null) other.second.let { V(it.x * (far.w - 1), it.y * (far.h - 1)) } else onCanvas(x, y) ?: return@post; val xi = at.x.toInt(); val yi = at.y.toInt(); if (xi !in 0 until (far?.w ?: d.w) || yi !in 0 until (far?.h ?: d.h)) return@post
        val b = read8(if (far != null) far else if (layerOnly) gpu[d.activeId]!!.color else if (d.active.material) shineTex ?: comp!! else comp!!, IRect(xi, yi, xi + 1, yi + 1)); val a = b[3].toInt() and 255; if (a == 0) return@post
        fun c(i: Int) = ((b[i].toInt() and 255) * 255 / a).coerceAtMost(255)
        reply(cb, (255 shl 24) or (c(0) shl 16) or (c(1) shl 8) or c(2))
    }

    /** Cosa si sa di un tratto: [ink] è nullo se c'è qualcosa ma non si sa con che pennello è fatto. */
    class Found(val ink: Ink?)
    /** Con che pennello è dipinto il punto toccato, o il più vicino entro [reach] pixel; nullo se lì non c'è niente. Conta il livello più in alto che si vede. */
    fun inkAt(x: Float, y: Float, reach: Int, layerOnly: Boolean, cb: (Found?) -> Unit) = post {
        val d = doc ?: return@post reply(cb, null); val at = onCanvas(x, y) ?: return@post reply(cb, null); val xi = at.x.toInt(); val yi = at.y.toInt()
        val r = IRect(xi - reach, yi - reach, xi + reach + 1, yi + reach + 1).clip(d.w, d.h); if (r.isEmpty) return@post reply(cb, null)
        var best: Pair<Layer, Int>? = null; var far = Int.MAX_VALUE
        for (l in if (layerOnly) listOf(d.active) else d.layers.asReversed()) { if (!d.shown(l) || l.opacity <= 0f || l.material != d.active.material) continue; val g = gpu[l.id] ?: continue
            val p = read8(g.color, r); val m = if (l.maskOn) g.mask?.let { readPixels(it, r) } else null
            for (i in 0 until r.w * r.h) { if ((p[i * 4 + 3].toInt() and 255) * (m?.let { it[i].toInt() and 255 } ?: 255) <= 12 * 255) continue; val dx = r.l + i % r.w - xi; val dy = r.t + i / r.w - yi; val k = dx * dx + dy * dy; if (k < far) { far = k; best = l to i } }
            if (far <= 2) break }
        reply(cb, best?.let { (l, i) -> Found(l.traces?.at(d.w, d.h, r.l + i % r.w, r.t + i / r.w)) }) }

    private fun colorSpace() = if (doc?.space?.p3 == true) ColorSpace.get(ColorSpace.Named.DISPLAY_P3) else SRGB
    private fun bitmap(t: Tex, w: Int = t.w, h: Int = t.h, cs: ColorSpace = colorSpace()): Bitmap {
        if (t.fmt == Fmt.RGBA16F) { val q = Tex(w, h, Fmt.RGBA8); q.grab(t, IRect(0, 0, w, h)); return bitmap(q, cs = cs).also { q.release() } }
        t.bindFbo(); val bb = ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.nativeOrder()); glReadPixels(0, 0, w, h, GL_RGBA, GL_UNSIGNED_BYTE, bb); bb.position(0)
        return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888, true, cs).apply { copyPixelsFromBuffer(bb) }
    }

    /** Immagine finale a piena risoluzione, senza i livelli privati. Nei disegni a 16 bit arrivano anche i riquadri a piena precisione. */
    fun render(background: Boolean, cb: (Bitmap, Array<Tile?>?) -> Unit) = post {
        val d = doc ?: return@post; val t = Tex(d.w, d.h, cf); composite(IRect(0, 0, d.w, d.h), t, background, d.hiding()); val b = bitmap(t)
        val deep = if (d.depth == 16) Array(d.tileCount) { Tile.of(readPixels(t, d.tileRect(it))) } else null; t.release(); cb(b, deep)
    }

    /** Il solo livello [id], pieno e senza sfondo. */
    fun renderOnly(id: Int, cb: (Bitmap, Doc) -> Unit) = post { val d = doc ?: return@post; val l = d.layers.firstOrNull { it.id == id } ?: return@post; val one = d.alone().copy(layers = listOf(l.copy(visible = true, opacity = 1f, blend = Blend.NORMAL, clip = false, group = 0)), groups = emptyList(), activeId = id, anim = null, backgroundVisible = false, depth = 8)
        val t = Tex(d.w, d.h, cf); composite(IRect(0, 0, d.w, d.h), t, false, one); val b = bitmap(t); t.release(); cb(b, one) }

    /** Il fotogramma [k], ridotto a [side] pixel al massimo e senza livelli privati; nullo se non si può. */
    fun renderFrame(k: Int, side: Int, background: Boolean, cb: (Bitmap?) -> Unit) = post {
        val b = runCatching { val d = doc!!.hiding(); val t = Tex(d.w, d.h, cf); try { composite(IRect(0, 0, d.w, d.h), t, background, d, false, k); scaled(t, side, d) } finally { t.release() } }.getOrNull(); cb(b)
    }

    /** Un disegno che non è aperto, in un'immagine di [side] pixel al massimo e senza i livelli privati. */
    fun glimpse(o: Doc, side: Int, cb: (Bitmap?) -> Unit) = post { cb(if (o.depth == 16 && !deepSupported) null else runCatching { aside(o.hiding()) { d -> val t = Tex(d.w, d.h, cf); try { composite(IRect(0, 0, d.w, d.h), t, true, d); scaled(t, side, d) } finally { t.release() } } }.onFailure { Log.e("ProDraw", "anteprima", it) }.getOrNull()) }

    /** Un disegno che non è aperto, a grandezza naturale e pronto da esportare; con [frame] uno solo dei suoi fotogrammi. Nullo se la GPU non ce la fa. */
    fun renderOf(o: Doc, frame: Int = -1, cb: (Bitmap?, Array<Tile?>?) -> Unit) = post { var deep: Array<Tile?>? = null; val b = if (o.depth == 16 && !deepSupported) null else runCatching { aside(o.hiding()) { d -> val t = Tex(d.w, d.h, cf); try { val all = IRect(0, 0, d.w, d.h); if (frame < 0) composite(all, t, true, d) else composite(all, t, true, d, false, frame)
        if (d.depth == 16) deep = Array(d.tileCount) { Tile.of(readPixels(t, d.tileRect(it))) }; bitmap(t) } finally { t.release() } } }.onFailure { Log.e("ProDraw", tr("disegno chiuso"), it) }.getOrNull(); cb(b, deep) }
    /** Colori e materiali di ogni parte di un modello che non è aperto. */
    fun sheetsOf(o: Doc, cb: (Int, Bitmap?, Bitmap?) -> Unit) = post { o.sheets.forEachIndexed { k, x -> val r = runCatching { aside(x.hiding()) { q -> val t = Tex(q.w, q.h, cf); try { composite(IRect(0, 0, q.w, q.h), t, true, q); bitmap(t) to finishOf(q) } finally { t.release() } } }.onFailure { Log.e("ProDraw", tr("modello chiuso"), it) }.getOrNull(); cb(k, r?.first, r?.second) } }

    /** Versione ridotta per la galleria. Con [all] ci sono anche i livelli privati. */
    fun thumbnail(side: Int, all: Boolean = false, cb: (Bitmap) -> Unit): Unit = thumbnail(side, all, true, cb)

    private fun thumbnail(side: Int, all: Boolean, model: Boolean, cb: (Bitmap) -> Unit): Unit = post {
        val d = doc ?: return@post; val c = comp ?: return@post
        if (!dirty.isEmpty) { refresh(); schedule() }
        solid?.let { s -> val k = min(1f, side.toFloat() / max(d.w, d.h)); if (!all && model) return@post picture(max(1, (d.w * k).toInt()), max(1, (d.h * k).toInt()), (cam ?: Cam()).copy(zoom = 1f, px = 0f, py = 0f)) { b -> if (b != null) cb(b) else thumbnail(side, all, false, cb) } }
        if (!all && d.hasSecret || d.framed) { val t = Tex(d.w, d.h, cf); composite(IRect(0, 0, d.w, d.h), t, true, if (all) d else d.hiding()); cb(scaled(t, side, d)); t.release() } else cb(scaled(c, side, d))
    }

    private fun scaled(c: Tex, side: Int, d: Doc): Bitmap {
        val k = min(1f, side.toFloat() / max(d.w, d.h)); val w = max(1, (d.w * k).toInt()); val h = max(1, (d.h * k).toInt())
        val t = Tex(w, h, Fmt.RGBA8); t.bindFbo(); glDisable(GL_BLEND); rect(prog(Shaders.SCALE_FS).tex("uTex", 0, c).f("uOutSize", w.toFloat(), h.toFloat()).f("uBg", 0f, 0f, 0f, 0f), IRect(0, 0, w, h), w, h)
        return bitmap(t).also { t.release() }
    }

    private val thumbSource = HashMap<Int, Any>()
    private val thumbTask = Runnable {
        val d = doc ?: return@Runnable; if (live != null) return@Runnable
        val map = _thumbs.value.filterKeys { k -> d.layers.any { it.id == k } }.toMutableMap()
        for (l in d.layers) {
            val g = gpu[l.id] ?: continue
            if (thumbSource[l.id] !== l.tiles || l.id !in map) { map[l.id] = scaled(g.color, 112, d); thumbSource[l.id] = l.tiles }
            val mk = -l.id; val m = l.mask
            if (m == null) map.remove(mk) else if (thumbSource[mk] !== m || mk !in map) { map[mk] = scaled(g.mask!!, 112, d); thumbSource[mk] = m }
        }
        _thumbs.value = map
    }

    /** Disegna un tratto di prova del pennello, con pressione variabile. */
    fun brushPreview(b: Brush, w: Int, h: Int, color: Int, second: Int = color, smudge: Boolean = false, cb: (Bitmap) -> Unit) = sketch(b, w, h, color, second, smudge, cb = cb)

    /**
     * Un foglio di prova: i tratti di [lines], tutti con il pennello com'è adesso, oppure una linea ondulata.
     * Chi trascina il colore ne trova già di steso, da mescolare.
     */
    fun sketch(b: Brush, w: Int, h: Int, color: Int, second: Int = color, smudge: Boolean = false, lines: List<Scrawl>? = null, diameter: Float = 0f, opacity: Float = 1f, smooth: Float = 0f, cb: (Bitmap) -> Unit) = post {
        val fmt = if (halfFloat) Fmt.RGBA16F else Fmt.RGBA8; fun sheet(f: Fmt = fmt) = Tex(w, h, f).apply { clear() }
        val wet = smudge || b.on(P.WET) && (lines != null || b.on(P.SHOW_WET))
        val st = sheet(); val two = b.dual?.let { sheet() }; val out = sheet(Fmt.RGBA8); var paper = sheet(); var spare = sheet()
        // Da un timbro solo si riconoscono le punte che hanno una figura.
        val lone = lines == null && !wet && b.on(P.STAMP); val show = b[P.SHOW]
        val dia = if (lines != null) diameter else if (lone) h * (if (show > 0f) .1f + .85f * show else .8f) else if (show > 0f) h * (.03f + .6f * show) else (b.diameter(b.size) * .5f).coerceIn(h * .07f, h * .36f)
        // La grana resta proporzionata alla dimensione ridotta del campione.
        fun Brush.small() = if (lines != null) this else (if (lone) with(P.TAPER_IN, 0f).with(P.TAPER_OUT, 0f).with(P.JITTER, 0f).with(P.JITTER_LINEAR, 0f) else this).with(P.GRAIN_SCALE, (this[P.GRAIN_SCALE] * .5f).coerceAtLeast(.1f)).with(P.STREAMLINE, 0f).with(P.STABILIZE, 0f).with(P.MOTION, 0f)
        // Con quanta forza, e come tiene la penna, chi traccia l'anteprima.
        val low = b[P.SHOW_LOW]; val high = max(low, b[P.SHOW_HIGH]); val tilt = b[P.SHOW_TILT] * StrokeBuilder.DEG; val turn = b[P.SHOW_TURN] * StrokeBuilder.DEG
        val wave = { if (lone) Scrawl(listOf(Pt(w * .5f, h * .5f, high, tilt, turn)), true) else Scrawl((0..60).map { i -> val t = i / 60f; Pt(w * (.08f + .84f * t), h * .5f - sin(t * 6.283f) * h * .2f, (low + (high - low) * sin(t * 3.1416f)).coerceIn(.04f, 1f), tilt, turn, i * 9L) }, true) }
        fun press(from: Tex, to: Tex, ink: Boolean, k: Brush) { to.bindFbo(); glDisable(GL_BLEND)
            val p = prog(Shaders.LAYER_FS).tex("uLayer", 0, from).tex("uMask", 1, null).tex("uStroke", 2, st).tex("uSel", 3, null).tex("uBack", 4, null).i("uHasMask", false).i("uHasSel", false).i("uOnMask", false).i("uAlphaLock", false)
                .i("uStrokeMode", if (ink) 1 else 0).i("uStrokeBlend", if (lines != null) Math.round(k[P.BLEND]) else 0).i("uFxOn", false).i("uFlatOn", false).tex("uDual", 5, two).i("uDualMode", if (two != null) Math.round(k[P.DUAL_MODE]) else 0).f("uStrokeOpacity", opacity).f("uCut", k[P.CUT]).i("uLumi", k.on(P.LUMI)).f("uWetEdge", k[P.WET_EDGE]).f("uBurn", k[P.BURN]).i("uBurnMode", Math.round(k[P.BURN_MODE])).f("uBurnR", burnRadius(dia)).tex("uSheenTex", 8, null).tex("uBurrTex", 9, null).f("uEdgeR", edgeRadius(dia)).i("uOut", 1)
            rect(p, IRect(0, 0, w, h), w, h) }
        // Lo sfumino non ha colore suo: gli serve un foglio già pieno, a fasce. Al pennello bastano due strisce da attraversare.
        if (smudge) listOf(0xF2C14E, 0xD1495B, 0x3FA7D6, 0xF4F1EA).forEachIndexed { i, c -> fun x(k: Int) = (w * (.06f + .22f * k)).toInt()
            paper.clear((c shr 16 and 255) / 255f, (c shr 8 and 255) / 255f, (c and 255) / 255f, 1f, IRect(x(i), (h * .12f).toInt(), x(i + 1), (h * .88f).toInt())) }
        else if (wet) { val d = Dabs(); for ((x, c) in listOf(.3f to 0xF2C14E, .68f to 0xD1495B)) for (i in 0..40) d.add(w * x, h * (.14f + .72f * i / 40), minOf(w * .055f, h * .13f), 0f, 1f, 1f, 0f, 0f, (c shr 16 and 255) / 255f, (c shr 8 and 255) / 255f, (c and 255) / 255f, 1f, 0f, 1f, 0f, 1f); drawDabs(d, paper, Brush("", "", "")) }
        (lines ?: listOf(wave())).forEachIndexed { i, l -> if (l.points.isEmpty()) return@forEachIndexed
            val k = (if (l.pen) b else b.forFinger()).let { if (smudge) it.soaked() else it }.small().let { x -> x.dual?.let { x.copy(dual = it.small()) } ?: x }.let { if (lines != null) it.grown(dia) else it.scaled(dia / b.diameter(b.size).coerceAtLeast(.1f)) }; val seed = 7 + i * 131
            if (i > 0) { st.clear(); two?.clear() }
            if (wet) { val s = Live(StrokeSpec(k, dia, l.ink ?: color, seed, l.pen, extraSmooth = smooth, wetMinSpacing = true, second = l.second ?: second), -1, false, 3, opacity, false); s.soak(smudge, k)
                for (x in listOfNotNull(s.builder, s.builder2)) { l.points.forEach(x::add); if (l.done) x.finish() }
                s.builder2?.let { drawDabs(it.out, two!!, k.dual!!) }; wetDabs(s, s.builder!!.out, bench = Bench(paper, spare, two)); s.free() }
            else { fun ink(x: Brush, d: Float, t: Tex) { fun build(total: Float) = StrokeBuilder(StrokeSpec(x, d, l.ink ?: color, seed, l.pen, extraSmooth = smooth, second = l.second ?: second), total).apply { l.points.forEach { add(it) }; if (l.done) finish() }
                    drawDabs(build(-1f).let { if ((l.done || x.on(P.TAPER_LIVE)) && x[P.TAPER_OUT] > 0f) build(it.length) else it }.out, t, x) }
                ink(k, dia, st); if (two != null) ink(k.dual!!.let { if (lines != null) it.grown(k.secondWidth(dia)) else it }, k.secondWidth(dia), two); press(paper, spare, true, k); val t = paper; paper = spare; spare = t } }
        press(paper, out, false, b)
        val bmp = bitmap(out); for (t in listOfNotNull(st, two, out, paper, spare)) t.release(); reply(cb, bmp)
    }

    fun forgetTip(name: String) = post { shapeTex.remove(name)?.release(); grainTex.remove(name)?.release() }

    /** Esegue [f] quando tutto il lavoro già accodato è finito. */
    fun whenIdle(f: () -> Unit) = post { f() }

    companion object {
        fun lockedText(l: Layer) = tr("“%1” è bloccato: sbloccalo dal pannello Livelli", l.name)
        const val MAX_UNDO = 5000
        /** Spinta che azzera tutte le altre. */
        private const val WIPE = -1
        /** Memoria della GPU per i passi di Fluidifica. */
        private const val LIQ_BYTES = 96L shl 20
        private val SRGB = ColorSpace.get(ColorSpace.Named.SRGB)
        private const val EDGE_MAX = 16
        private const val BURN_MAX = 42
        private fun burnRadius(diameter: Float) = (diameter * .16f).coerceIn(3f, BURN_MAX - 2f)
        /** Larghezza del bordo scuro lasciato dall'acqua. */
        private fun edgeRadius(diameter: Float) = (diameter * .07f).coerceIn(2f, EDGE_MAX - 1f)
        /** Sul bordo si scrive il colore finale: quello della linea resta, solo la parte di sfondo diventa riempimento. */
        private const val MASK_FILL = "#version 300 es\nprecision highp float; uniform sampler2D uTex,uDst; uniform vec3 uCol; uniform vec4 uSeed; uniform int uMode; out vec4 o; void main(){ ivec2 q=ivec2(gl_FragCoord.xy); float m=texelFetch(uTex,q,0).r; if(uMode==0||m==0.||m>.998){ o=vec4(uCol*m,m); return; } vec4 p=texelFetch(uDst,q,0); o=uMode==2?p+vec4(uCol,1.)*(1.-p.a):clamp(p+(vec4(uCol,1.)-uSeed)*m,0.,1.); o.rgb=min(o.rgb,o.a); }"
    }
}
