package com.enricomika.prodraw.ui

import com.enricomika.prodraw.num
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Build
import android.os.SystemClock
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.widget.FrameLayout
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.enricomika.prodraw.tr
import com.enricomika.prodraw.Act
import com.enricomika.prodraw.Cue
import com.enricomika.prodraw.Editor
import com.enricomika.prodraw.Mode
import com.enricomika.prodraw.Nav
import com.enricomika.prodraw.engine.Doc
import com.enricomika.prodraw.engine.V
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

// ==== Testi ingranditi ====

/** Un'altezza che contiene una riga di testo: cresce con i caratteri scelti nel sistema, un po' meno di loro. */
@Composable
fun tall(v: Dp): Dp = v * (1f + (with(LocalDensity.current) { 14.sp.toDp() / 14.dp } - 1f).coerceIn(0f, 1.2f) * .75f)

/** Una larghezza che segue i caratteri, ma solo in parte: accanto deve restare la tela. */
@Composable
fun broad(v: Dp): Dp = v * (1f + (with(LocalDensity.current) { 14.sp.toDp() / 14.dp } - 1f).coerceIn(0f, 1f) * .4f)

/** Il contrasto alto chiesto dal sistema (da Android 14), anche se cambia ad app aperta. */
@Composable
fun systemContrast(): Boolean { if (Build.VERSION.SDK_INT < 34) return false; val c = LocalContext.current; val m = remember(c) { c.getSystemService(android.app.UiModeManager::class.java) }; var v by remember { mutableStateOf(m.contrast) }
    DisposableEffect(m) { val l = android.app.UiModeManager.ContrastChangeListener { v = it }; m.addContrastChangeListener(c.mainExecutor, l); onDispose { m.removeContrastChangeListener(l) } }; return v >= .5f }

// ==== Lettura dello schermo ====

/** Un cursore per chi non lo trascina: la lettura dello schermo ne dice nome e valore e lo cambia, le frecce della tastiera anche. */
@Composable
fun Modifier.adjustable(label: String, text: String, value: Float, min: Float, max: Float, onDone: () -> Unit = {}, onChange: (Float) -> Unit): Modifier { val cb by rememberUpdatedState(onChange); val end by rememberUpdatedState(onDone); val now by rememberUpdatedState(value); var focus by remember { mutableStateOf(false) }
    fun go(v: Float): Boolean { val t = v.coerceIn(min, max); if (t == now) return false; cb(t); end(); return true }
    return onFocusChanged { focus = it.isFocused }.onKeyEvent { e -> val d = when (e.key) { Key.DirectionRight -> 1; Key.DirectionLeft -> -1; else -> 0 }; if (d == 0) false else { if (e.type == KeyEventType.KeyDown) go(now + d * (max - min) / 50f); true } }
        .focusable().then(if (focus) Modifier.border(2.dp, skin.accent, CircleShape) else Modifier)
        .clearAndSetSemantics { contentDescription = label; stateDescription = text; progressBarRangeInfo = ProgressBarRangeInfo(value.coerceIn(min, max), min..max); setProgress { go(it) } } }

/** Dice “selezionato” solo a ciò che lo è: sentirsi ripetere “non selezionato” a ogni pulsante stanca. */
fun androidx.compose.ui.semantics.SemanticsPropertyReceiver.chosen(on: Boolean) { if (on) selected = true }

/** Un'azione in più, che la lettura dello schermo elenca accanto a ciò che si sta esplorando. */
fun act(name: String, f: () -> Unit) = CustomAccessibilityAction(name) { f(); true }

/** Tinta, saturazione e luce a passi, per i riquadri in cui di solito si sceglie col dito. */
fun tintSteps(hsv: List<Float>, set: (Float, Float, Float) -> Unit): List<CustomAccessibilityAction> { val (h, s, v) = hsv
    fun a(n: String, h1: Float = h, s1: Float = s, v1: Float = v) = CustomAccessibilityAction(n) { set((h1 + 1f) % 1f, s1.coerceIn(0f, 1f), v1.coerceIn(0f, 1f)); true }
    return listOf(a(tr("Più chiaro"), v1 = v + .1f), a(tr("Più scuro"), v1 = v - .1f), a(tr("Più intenso"), s1 = s + .1f), a(tr("Meno intenso"), s1 = s - .1f), a(tr("Tinta successiva"), h1 = h + 1 / 24f), a(tr("Tinta precedente"), h1 = h - 1 / 24f)) }

/** Com'è il disegno, in poche parole. */
fun Editor.canvasWords(d: Doc?): String = listOfNotNull(tr("Tela “%1”", title), d?.let { tr("%1 per %2 pixel", it.w, it.h) }, d?.let { tr("livello attivo: %1", it.active.name) }, tr("vista al %1%", (view.scale * 100).roundToInt()),
    when (mode) { Mode.TRANSFORM -> tr("trasformazione in corso"); Mode.SELECT -> tr("selezione in corso"); Mode.CROP -> tr("ritaglio in corso"); else -> null }).joinToString(", ")

/** Ciò che sulla tela si fa con le dita, come elenco di azioni. */
fun Editor.canvasActions(): List<CustomAccessibilityAction> { fun a(n: String, f: () -> Unit) = CustomAccessibilityAction(n) { f(); true }
    val view = listOf(a(tr("Ingrandisci")) { zoom(1.5f) }, a(tr("Riduci")) { zoom(1 / 1.5f) }, a(tr("Adatta allo schermo")) { fitView() })
    if (mode == Mode.TRANSFORM) { val (w, h) = desk(); val dx = w / 20f; val dy = h / 20f
        return listOf(a(tr("Conferma")) { endTransform(true) }, a(tr("Sposta a sinistra")) { edit { it.move(V(-dx, 0f)) } }, a(tr("Sposta a destra")) { edit { it.move(V(dx, 0f)) } }, a(tr("Sposta in su")) { edit { it.move(V(0f, -dy)) } }, a(tr("Sposta in giù")) { edit { it.move(V(0f, dy)) } },
            a(tr("Più grande")) { edit { it.scale(1.1f) } }, a(tr("Più piccolo")) { edit { it.scale(1 / 1.1f) } }, a(tr("Ruota di 15 gradi")) { edit { it.rotate((PI / 12).toFloat()) } }, a(tr("Annulla la trasformazione")) { endTransform(false) }) }
    return listOf(a(tr("Annulla")) { undo() }, a(tr("Ripeti")) { redo() }) + view + listOf(a(tr("Nuovo livello")) { run(Act.NEW_LAYER) }, a(tr("Trasforma il livello")) { run(Act.TRANSFORM) }, a(tr("Copia")) { run(Act.COPY) }, a(tr("Incolla")) { run(Act.PASTE) }, a(tr("Mostra o nascondi l'interfaccia")) { run(Act.FULLSCREEN) }) }

// ==== Comandi a un dito ====

/** Una pillola da mettere dove si vuole: ciò che chiede due o tre dita, con un tocco solo. */
@Composable
fun BoxScope.FingerPill(ed: Editor, wide: Boolean, w: Int, h: Int, canUndo: Boolean, canRedo: Boolean) { if (!ed.prefs.oneFinger) return
    val dens = LocalDensity.current; val px = { v: Float -> with(dens) { v.dp.toPx() } }; var size by remember { mutableStateOf(IntSize.Zero) }; var pull by remember { mutableStateOf<Offset?>(null) }
    val home = ed.fingerSpot?.let { Offset(px(it.first), px(it.second)) } ?: Offset(if (wide) px(70f) else (w - size.width) / 2f, if (wide) h - size.height.toFloat() else px(62f))
    // Girando lo schermo resta comunque a portata.
    fun keep(o: Offset) = Offset(o.x.coerceIn(0f, max(0f, w - size.width.toFloat())), o.y.coerceIn(0f, max(0f, h - size.height.toFloat())))
    val spot by rememberUpdatedState(keep(home))
    PillRow(Modifier.align(Alignment.TopStart).offset { (pull?.let(::keep) ?: spot).let { IntOffset(it.x.roundToInt(), it.y.roundToInt()) } }.onSizeChanged { size = it }) {
        Box(Modifier.pointerInput(w, h) { detectDragGestures(onDragStart = { pull = spot }, onDragCancel = { pull = null }, onDragEnd = { pull?.let { val o = keep(it); with(dens) { ed.fingerAt(o.x.toDp().value to o.y.toDp().value) } }; pull = null }) { c, d -> c.consume(); pull = (pull ?: spot) + d } }.size(30.dp, 44.dp), Alignment.Center) { Icon(Icons.Grip, null, Modifier.size(18.dp), tint = skin.dim) }
        PillButton(Icons.Undo, tr("Annulla, a un dito"), enabled = canUndo) { ed.undo() }; PillButton(Icons.Redo, tr("Ripeti, a un dito"), enabled = canRedo) { ed.redo() }
        PillButton(Icons.Search, tr("Ingrandisci con un dito"), ed.nav == Nav.ZOOM) { ed.navigate(Nav.ZOOM) }; PillButton(Icons.Transform, tr("Sposta la tela con un dito"), ed.nav == Nav.MOVE) { ed.navigate(Nav.MOVE) }
        PillButton(Icons.Fit, tr("Adatta allo schermo")) { ed.fitView() } } }

// ==== Tocco tollerante ====

/**
 * Tiene fermo il dito per l'interfaccia che contiene: vale il primo punto toccato finché non ci si sposta davvero, un secondo dito non conta, e un tocco ripetuto per sbaglio nello stesso posto si perde.
 * Ciò che l'interfaccia non prende passa alla tela com'è.
 */
class CalmLayout(c: Context, private val on: () -> Boolean) : FrameLayout(c) { private val dp = c.resources.displayMetrics.density; private val slip = 26 * dp
    private var held = false; private var id = -1; private var x0 = 0f; private var y0 = 0f; private var free = false; private var dx = 0f; private var dy = 0f; private var lastUp = -1000L; private var lastX = 0f; private var lastY = 0f; private var drop = false
    private fun pass(e: MotionEvent, action: Int, x: Float, y: Float): Boolean { val i = e.findPointerIndex(id).coerceAtLeast(0); val p = MotionEvent.PointerProperties().also { e.getPointerProperties(i, it) }; val c = MotionEvent.PointerCoords().also { e.getPointerCoords(i, it); it.x = x; it.y = y }
        val n = MotionEvent.obtain(e.downTime, e.eventTime, action, 1, arrayOf(p), arrayOf(c), e.metaState, e.buttonState, e.xPrecision, e.yPrecision, e.deviceId, e.edgeFlags, e.source, e.flags); return super.dispatchTouchEvent(n).also { n.recycle() } }

    override fun dispatchTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN) { held = false; drop = false
            if (!on() || e.getToolType(0) == MotionEvent.TOOL_TYPE_MOUSE) return super.dispatchTouchEvent(e)
            if (e.eventTime - lastUp < AGAIN && hypot(e.x - lastX, e.y - lastY) < slip * 1.5f) { drop = true; return true }
            val r = super.dispatchTouchEvent(e); if (r) { held = true; id = e.getPointerId(0); x0 = e.x; y0 = e.y; free = false; dx = 0f; dy = 0f }; return r }
        if (drop) { if (e.actionMasked == MotionEvent.ACTION_UP) { lastUp = e.eventTime }; return true }
        if (!held) return super.dispatchTouchEvent(e)
        val i = e.findPointerIndex(id); if (i < 0) return true; val x = e.getX(i); val y = e.getY(i)
        // Partito il trascinamento, il salto fatto per superare la soglia non si vede.
        if (!free && hypot(x - x0, y - y0) > slip) { free = true; dx = x - x0; dy = y - y0 }
        val px = if (free) x - dx else x0; val py = if (free) y - dy else y0
        return when (e.actionMasked) { MotionEvent.ACTION_MOVE -> if (free) pass(e, MotionEvent.ACTION_MOVE, px, py) else true
            MotionEvent.ACTION_CANCEL -> { held = false; pass(e, MotionEvent.ACTION_CANCEL, px, py) }
            MotionEvent.ACTION_UP -> end(e, px, py)
            MotionEvent.ACTION_POINTER_UP -> if (e.getPointerId(e.actionIndex) == id) end(e, px, py) else true
            else -> true } }
    private fun end(e: MotionEvent, x: Float, y: Float): Boolean { held = false; drop = true; lastUp = e.eventTime; lastX = x0; lastY = y0; return pass(e, MotionEvent.ACTION_UP, x, y) }
    private companion object { /** Millisecondi in cui un altro tocco lì vicino è un tremito. */ const val AGAIN = 350L } }

// ==== Suoni ====

/** Tre suoni brevi, calcolati e non registrati: due note che salgono, due che scendono, un tic. */
class Sounds { private val tracks = HashMap<Cue, AudioTrack>()
    fun play(c: Cue) { runCatching { val t = tracks.getOrPut(c) { make(c) }; if (t.playState == AudioTrack.PLAYSTATE_PLAYING) t.stop(); t.reloadStaticData(); t.play() } }
    fun release() { tracks.values.forEach { runCatching { it.release() } }; tracks.clear() }
    private fun make(c: Cue): AudioTrack { val s = wave(c); return AudioTrack.Builder().setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
        .setAudioFormat(AudioFormat.Builder().setSampleRate(RATE).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build()).setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(s.size * 2).build().apply { write(s, 0, s.size) } }
    companion object { const val RATE = 44100
        /** Le note di un suono: frequenza e durata in millisecondi. */
        private fun notes(c: Cue) = when (c) { Cue.OK -> listOf(660f to 70, 990f to 110); Cue.NO -> listOf(330f to 110, 220f to 170); Cue.TICK -> listOf(1200f to 28) }
        fun wave(c: Cue): ShortArray = notes(c).flatMap { (f, ms) -> val n = RATE * ms / 1000; List(n) { i -> val t = i / n.toFloat(); val env = (t / .08f).coerceAtMost(1f) * ((1 - t) / .5f).coerceAtMost(1f); (sin(2 * PI * f * i / RATE) * env * 9000).toInt().toShort() } }.toShortArray() } }

// ==== Preferenze ====

@Composable
fun AccessTab(ed: Editor) { val p = ed.prefs; @Composable fun note(t: String) = Text(t, Modifier.padding(horizontal = 6.dp), fontSize = 12.sp, color = skin.dim)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Label(tr("Vedere")); SwitchRow(tr("Contrasto alto"), p.contrast, tr("Testi, bordi e scelte più marcati. Si accende da sé se lo chiede il sistema")) { ed.prefs = p.copy(contrast = it) }
        SwitchRow(tr("Interfaccia chiara"), p.light) { ed.prefs = p.copy(light = it) }
        SwitchRow(tr("Di' il nome del colore"), p.tellColor, tr("Con il contagocce o da una tavolozza, un avviso dice che colore è")) { ed.prefs = p.copy(tellColor = it) }
        SwitchRow(tr("Tavolozze con i nomi"), p.swatchNames, tr("Riquadri grandi, ciascuno con il nome del suo colore")) { ed.prefs = p.copy(swatchNames = it) }
        note(tr("I testi seguono la dimensione scelta nelle impostazioni del dispositivo. Quando sono molto grandi, tenendo premuta un'icona se ne vede il nome in grande."))
        Label(tr("Toccare")); SwitchRow(tr("Comandi a un dito"), p.oneFinger, tr("Una pillola sulla tela per annullare, ripetere, ingrandire, spostare e adattare senza gesti a più dita. Si trascina dalla maniglia")) { ed.prefs = p.copy(oneFinger = it) }
        SwitchRow(tr("Tocco tollerante"), p.calmTouch, tr("Nei menu conta il primo punto toccato: un dito che scivola, un secondo dito o un tocco ripetuto non fanno scattare altro")) { ed.prefs = p.copy(calmTouch = it) }
        PillSlider(tr("Tocco prolungato, attesa"), p.holdWait, .2f, 1.5f, text = num("%.2f s", p.holdWait)) { ed.prefs = ed.prefs.copy(holdWait = it) }
        Label(tr("Mano che trema")); PillSlider(tr("Filtro del movimento"), p.motion, 0f, 1f) { ed.prefs = ed.prefs.copy(motion = it) }
        if (p.motion > 0f) PillSlider(tr("Espressione da conservare"), p.motionBack, 0f, 1f) { ed.prefs = ed.prefs.copy(motionBack = it) }
        PillSlider(tr("Stabilizzazione"), p.smooth, 0f, .95f) { ed.prefs = ed.prefs.copy(smooth = it) }
        SwitchRow(tr("Il tratto parte sotto la punta"), p.tipStart, tr("Spento, parte dalla media dei primi punti: aiuta se la punta trema mentre si appoggia")) { ed.prefs = p.copy(tipStart = it) }
        note(tr("Il filtro toglie i tremolii e lascia la direzione; la stabilizzazione ammorbidisce tutto. Valgono per ogni pennello, insieme ai suoi."))
        Label(tr("Sentire")); SwitchRow(tr("Suoni di conferma"), p.sounds, tr("Due note che salgono se un'azione riesce, due che scendono se non si può fare, un tic per i gesti")) { ed.prefs = p.copy(sounds = it) }
        note(tr("Con la lettura dello schermo (TalkBack) pulsanti, cursori, colori e livelli si presentano per nome. Sulla tela le azioni si trovano nel menu di TalkBack, alla voce Azioni; per disegnare va messa in pausa.")) } }
