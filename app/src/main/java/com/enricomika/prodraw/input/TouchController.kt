package com.enricomika.prodraw.input

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import androidx.input.motionprediction.MotionEventPredictor
import com.enricomika.prodraw.Act
import com.enricomika.prodraw.Drawn
import com.enricomika.prodraw.Editor
import com.enricomika.prodraw.Gesture
import com.enricomika.prodraw.Mode
import com.enricomika.prodraw.Nav
import com.enricomika.prodraw.Panel
import com.enricomika.prodraw.engine.Pt
import com.enricomika.prodraw.engine.Shape
import com.enricomika.prodraw.engine.Snapper
import com.enricomika.prodraw.engine.V
import com.enricomika.prodraw.io.FingerMode
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.min

/**
 * Interpreta i tocchi sulla tela: penna, dito, gesti a più dita e palmo.
 *
 * Il palmo si scarta su più livelli: il sistema annulla i tocchi che riconosce come palmo; mentre la penna è
 * vicina o appoggiata (e subito dopo) i tocchi delle dita non contano; i contatti troppo larghi si ignorano;
 * se il palmo arriva prima della penna, il segno che stava lasciando viene cancellato.
 *
 * Due polpastrelli distinti fanno eccezione: lontani dalla punta e fra loro, piccoli e appoggiati insieme, sono l'altra
 * mano che annulla o ingrandisce, e valgono anche appena alzata la penna (vedi [early]).
 */
class TouchController(private val view: View, private val ed: Editor) {
    private val dp = view.resources.displayMetrics.density
    private val mm = view.resources.displayMetrics.xdpi / 25.4f
    private val slop = 9 * dp
    private val ui = Handler(Looper.getMainLooper())
    private val predictor = runCatching { MotionEventPredictor.newInstance(view) }.getOrNull()

    private class Finger(val x0: Float, val y0: Float, var x: Float, var y: Float, val t0: Long)

    private enum class S { IDLE, STROKE, PICK, TOOL, GESTURE, PAN, REEL, TUNE, DEAD }

    private var state = S.IDLE
    private var drawId = -1
    private var drawPen = false
    private val fingers = LinkedHashMap<Int, Finger>()
    private var lastPen = -10_000L
    /** Dove stava la penna l'ultima volta che la si è vista. */
    private var penAt = V(0f, 0f)

    /** Dita arrivate quando la penna si era appena alzata: da sole potrebbero essere il palmo, in due o tre insieme sono un gesto. */
    private val early = LinkedHashMap<Int, Finger>()
    /** Il gesto in corso è cominciato così: solo un tocco pulito vale, e tenere ferme le dita non ripete niente. */
    private var hasty = false

    // ---- tratto ----
    private val raw = ArrayList<V>()
    private var moved = false
    private var strokeStart = 0L
    private var pressureSum = 0f; private var pressureN = 0
    private var snapper: Snapper? = null
    private var shape: Shape? = null
    private var shapeAt = V(0f, 0f)
    /** La figura com'è adesso sulla tela, dopo essere stata stirata. */
    private var shown: Shape? = null
    private var perfect = false
    private var clone = false
    private var anchor = V(0f, 0f)
    private var lastScreen = V(0f, 0f)

    /** Vista del modello prima che un dito la girasse: se era il palmo si torna lì. */
    private var camWas: com.enricomika.prodraw.engine.Cam? = null

    /** Tocco del dito fuori da un pannello aperto: lo chiude e non disegna. */
    private var outside = false

    // ---- gesto ----
    private var gestureStart = 0L
    private var maxFingers = 0
    private var gestureMoved = false
    private var gestureDone = false
    private var gCenter = V(0f, 0f); private var gDist = 1f; private var gAngle = 0f
    private var gZoomTotal = 1f; private var gTurn = 0f; private var turning = false
    private var scrubX = 0f; private var scrubDir = 0; private var scrubs = 0

    /** Le due dita stanno muovendo ciò che si trasforma. */
    private var boxing = false
    /** Un dito si è mosso: non è più un tocco, anche se il gesto non è ancora cominciato. */
    private var strayed = false

    // ---- dita sotto la penna sospesa ----
    private var hovering = false; private var lastHover = -10_000L; private var hoverAt = V(0f, 0f)
    private var palmHere = false; private var tuneBySize: Boolean? = null; private var tuneGap = 1f; private var tuneY = 0f; private var tuneFrom = 0f; private var tunePen = V(0f, 0f)

    private fun fingerDraws() = when (ed.prefs.finger) { FingerMode.ALWAYS -> true; FingerMode.NEVER -> false; FingerMode.AUTO -> !ed.prefs.penSeen }
    private fun isPen(e: MotionEvent, i: Int) = e.getToolType(i) == MotionEvent.TOOL_TYPE_STYLUS || e.getToolType(i) == MotionEvent.TOOL_TYPE_ERASER || e.getToolType(i) == MotionEvent.TOOL_TYPE_MOUSE

    fun onTouch(e: MotionEvent): Boolean {
        if (outside && e.actionMasked == MotionEvent.ACTION_POINTER_DOWN) outside = false
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                if (e.actionMasked == MotionEvent.ACTION_DOWN) { fingers.clear(); early.clear(); if (state != S.IDLE) abort(); state = S.IDLE; outside = false; palmHere = false; view.requestUnbufferedDispatch(e) }
                down(e, e.actionIndex)
            }
            MotionEvent.ACTION_MOVE -> move(e)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                val canceled = e.flags and FLAG_CANCELED != 0
                up(e, e.actionIndex, canceled)
                if (e.actionMasked == MotionEvent.ACTION_UP) { fingers.clear(); stopTimers(); state = S.IDLE; drawId = -1 }
            }
            MotionEvent.ACTION_CANCEL -> { abort(); fingers.clear(); state = S.IDLE; drawId = -1 }
        }
        return true
    }

    /** Penna sospesa sopra lo schermo: serve per il cursore e per ignorare il palmo prima del contatto. */
    fun onHover(e: MotionEvent) {
        if (e.pointerCount == 0 || !isPen(e, 0) || e.getToolType(0) == MotionEvent.TOOL_TYPE_MOUSE) return
        lastPen = SystemClock.uptimeMillis(); hovering = e.actionMasked != MotionEvent.ACTION_HOVER_EXIT; lastHover = lastPen; hoverAt = V(e.x, e.y); penAt = hoverAt
        ed.pose = lean(e, 0)
        ed.hover = if (e.actionMasked == MotionEvent.ACTION_HOVER_EXIT || ed.ring(ed.prefs.hover) == 0) null else V(e.x, e.y)
    }

    private fun down(e: MotionEvent, i: Int) {
        val id = e.getPointerId(i); val x = e.getX(i); val y = e.getY(i); val now = e.eventTime
        if (isPen(e, i)) {
            val mouse = e.getToolType(i) == MotionEvent.TOOL_TYPE_MOUSE
            if (!mouse) { lastPen = now; penAt = V(x, y); ed.penSeen() }
            ed.hover = null; hovering = false; lastHover = -10_000L
            // Quello che le dita stavano facendo era il palmo che si appoggiava.
            if (state != S.IDLE) abort(); fingers.clear(); early.clear(); outside = false; stopTimers()
            begin(e, i, id, !mouse)
            return
        }
        // Mentre si sceglie un colore un altro dito cambia dove lo si legge.
        if (state == S.PICK && drawId >= 0) { if (now - lastPen >= PALM_MS || drawPen && e.getTouchMajor(i) <= PALM_MM * mm) { ed.haptic(); ed.pickFrom(!ed.prefs.pickLayer) }; return }
        if (drawPen && drawId >= 0) { if (e.getTouchMajor(i) <= PALM_MM * mm) shapeModifier(true); return }
        if ((state == S.IDLE || state == S.TUNE) && overhead(now)) { tuneDown(e, i, id, now); return }
        if (e.getTouchMajor(i) > PALM_MM * mm) return
        if (now - lastPen < PALM_MS) { earlyDown(e, i, id, now); return }
        fingers[id] = Finger(x, y, x, y, now)
        if (fingers.size == 1 && state == S.IDLE && ed.panel != null && ed.panel != Panel.STUDIO && ed.prefs.tapOutside && !ed.picking && !ed.finding) { outside = true; gestureStart = now; maxFingers = 1; gestureMoved = false; return }
        when {
            // Un dito solo sposta o ingrandisce, se lo si è chiesto; la penna continua a disegnare.
            fingers.size == 1 && state == S.IDLE && ed.nav != Nav.DRAW && !ed.picking && !ed.finding -> { ed.untuck(); camWas = null; state = if (ed.nav == Nav.MOVE) S.PAN else S.REEL; drawId = id; drawPen = false; lastScreen = V(x, y); reeled = 0f; if (state == S.REEL) ed.navRay = lastScreen }
            fingers.size == 1 && state == S.IDLE -> {
                if (ed.picking || ed.finding || (ed.mode != Mode.DRAW && (!ed.painting || ed.onHandle(V(x, y)))) || fingerDraws()) begin(e, i, id, false)
                else if (ed.solid) { ed.untuck(); state = S.PAN; drawId = id; drawPen = false; camWas = ed.cam; lastScreen = V(x, y) }
                else { ed.untuck(); gestureStart = now; maxFingers = 1; gestureMoved = false }
            }
            fingers.size >= 2 -> {
                // Un secondo dito trasforma il tocco in gesto, ma non interrompe un tratto già avviato.
                if (state == S.STROKE && shape != null) { shapeModifier(true); return }
                if ((state == S.STROKE || state == S.TOOL) && moved && now - strokeStart > 220) return
                if (state == S.STROKE || state == S.PICK || state == S.TOOL) { val t = strokeStart; abort(); gestureStart = t }
                startGesture(now)
            }
        }
    }

    /** Un polpastrello mentre la penna si è appena alzata. Uno solo non conta; insieme a un altro comincia un gesto. */
    private fun earlyDown(e: MotionEvent, i: Int, id: Int, now: Long) {
        val f = Finger(e.getX(i), e.getY(i), e.getX(i), e.getY(i), now); val at = V(f.x, f.y)
        if (e.getTouchMajor(i) > TIP_MM * mm || (at - penAt).len < NEAR_MM * mm) return
        if (state == S.GESTURE) { if (hasty && !gestureMoved && now - gestureStart < 250) { fingers[id] = f; startGesture(now) }; return }
        if (state != S.IDLE && state != S.DEAD || ed.picking || ed.finding) return
        early[id] = f; val l = early.values.filter { now - it.t0 < 200 && (it === f || (V(it.x0, it.y0) - at).len > APART_MM * mm) }
        if (l.size == 2) { fingers.clear(); fingers.putAll(early.filterValues { it in l }); early.clear(); outside = false; state = S.IDLE; maxFingers = 0; gestureStart = l.minOf { it.t0 }; startGesture(now); hasty = true; ui.removeCallbacks(repeatTimer) }
    }

    /** La penna è sospesa sopra la tela. Alcuni dispositivi la dicono lontana appena si appoggia un dito. */
    private fun overhead(now: Long) = ed.prefs.hoverTune && (ed.mode == Mode.DRAW || ed.painting) && !ed.picking && now - lastHover < (if (hovering) 1500 else 150)

    private fun tuneDown(e: MotionEvent, i: Int, id: Int, now: Long) {
        // Un contatto largo, o a ridosso della punta, è la mano che tiene la penna: per questo tocco le dita non contano.
        if (e.getTouchMajor(i) > TIP_MM * mm || (V(e.getX(i), e.getY(i)) - hoverAt).len < NEAR_MM * mm) palmHere = true
        if (palmHere) { if (state == S.TUNE) tuneEnd(); fingers.clear(); return }
        fingers[id] = Finger(e.getX(i), e.getY(i), e.getX(i), e.getY(i), now); gestureStart = -1
        // Tre dita appoggiate insieme sono un gesto anche con la penna sospesa.
        if (fingers.size > 2) { val from = fingers.values.minOf { it.t0 }; val still = tuneBySize == null && now - from < 250; tuneEnd(); if (still) { state = S.IDLE; maxFingers = 0; gestureStart = from; startGesture(now); hasty = true; ui.removeCallbacks(repeatTimer) } else state = S.DEAD; return }
        if (fingers.size == 2 && now - fingers.values.first().t0 < 400) { state = S.TUNE; tuneBySize = null; tunePen = hoverAt; tuneMark() }
    }
    /** Due dita appoggiate e tolte senza muoverle: sotto la penna sospesa è lo stesso gesto di sempre, di solito annulla. */
    private fun tuneTap(now: Long): Boolean = fingers.size == 2 && tuneBySize == null && state == S.TUNE && fingers.values.toList().let { (a, b) -> now - min(a.t0, b.t0) < 380 && hypot(a.x0 - b.x0, a.y0 - b.y0) > APART_MM * mm } && fingers.values.all { hypot(it.x - it.x0, it.y - it.y0) < slop }
    private fun tuneMark() { val (a, b) = fingers.values.toList(); tuneGap = hypot(a.x - b.x, a.y - b.y).coerceAtLeast(1f); tuneY = (a.y + b.y) / 2; tuneFrom = if (tuneBySize == true) ed.brushWidth else ed.cfg.opacity }

    /** Allargando o stringendo cambia la dimensione, scorrendo in verticale l'opacità: decide il primo movimento. */
    private fun tuneMove() { if (fingers.size != 2) return; val (a, b) = fingers.values.toList(); val gap = hypot(a.x - b.x, a.y - b.y).coerceAtLeast(1f); val y = (a.y + b.y) / 2
        if (tuneBySize == null) { val da = a.y - a.y0; val db = b.y - b.y0; val slide = if (da * db > 0) min(abs(da), abs(db)) else 0f; val far = maxOf(hypot(a.x - a.x0, da), hypot(b.x - b.x0, db))
            // Se la penna si sposta insieme ai contatti, a muoversi è la mano intera.
            if (far > slop && (hoverAt - tunePen).len > far * .5f) { state = S.DEAD; return }
            if (abs(gap - tuneGap) > 14 * dp && abs(gap - tuneGap) > slide) tuneBySize = true else if (slide > 14 * dp) tuneBySize = false else return
            tuneMark(); ed.haptic(); return }
        if (tuneBySize == true) ed.brushWidth = tuneFrom * gap / tuneGap else ed.setCfg(ed.tool, ed.cfg.copy(opacity = (tuneFrom - (y - tuneY) / (220 * dp)).coerceIn(.01f, 1f)))
        ed.tune = Editor.Tune(hoverAt, tuneBySize == true) }
    private fun tuneEnd() { ed.tune = null; tuneBySize = null }

    private fun begin(e: MotionEvent, i: Int, id: Int, pen: Boolean) {
        drawId = id; drawPen = pen; moved = false; strokeStart = e.eventTime; shape = null; shown = null; perfect = false
        val s = V(e.getX(i), e.getY(i)); anchor = s; lastScreen = s
        val button = pen && e.buttonState and (MotionEvent.BUTTON_STYLUS_PRIMARY or MotionEvent.BUTTON_SECONDARY) != 0
        val c = ed.view.toCanvas(s.x, s.y); camWas = null
        if (ed.solid && !pen && ed.mode == Mode.DRAW && !ed.picking && !ed.onModel(s)) { state = S.PAN; return } // fuori dal modello il dito lo gira
        if (ed.panning || e.buttonState and MotionEvent.BUTTON_TERTIARY != 0) { state = S.PAN; return }
        if (button && ed.prefs.penButton == 3) { state = S.DEAD; ed.run(Act.QUICK, s); return }
        if (ed.finding) { state = S.DEAD; ed.findLayer(s); return }
        if (ed.picking || (button && ed.prefs.penButton == 0)) { state = S.PICK; ed.pickAt(s, c); return }
        val paint = ed.painting && !ed.onHandle(s); clone = paint && ed.cloning
        if (ed.mode != Mode.DRAW && !paint) { state = S.TOOL; ed.toolDown(c, s, pen); return }
        state = S.STROKE
        raw.clear(); raw += c; pressureSum = 0f; pressureN = 0
        snapper = if (clone) null else ed.snapper(6 * dp / ed.view.scale)
        val p = point(e, i, -1); snapper?.snap(p)
        ed.strokeBegin(p, pen, e.getToolType(i) == MotionEvent.TOOL_TYPE_ERASER || (button && ed.prefs.penButton == 1))
        if (!paint && ed.gestures[Gesture.HOLD1] != Act.NONE) ui.postDelayed(pickTimer, (ed.prefs.holdWait * 1000).toLong())
        ed.inking(true); if (ed.prefs.ringDraw && ed.ring(true) > 0) { ed.pose = if (drawPen) lean(e, i) else Pt(0f, 0f, 1f); ed.nib = s }
    }

    private fun lean(e: MotionEvent, i: Int) = Pt(0f, 0f, 1f, e.getAxisValue(MotionEvent.AXIS_TILT, i), e.getAxisValue(MotionEvent.AXIS_ORIENTATION, i) - (PI / 2).toFloat() - ed.view.rot)

    private fun point(e: MotionEvent, i: Int, h: Int): Pt {
        fun ax(a: Int) = if (h < 0) e.getAxisValue(a, i) else e.getHistoricalAxisValue(a, i, h)
        val x = if (h < 0) e.getX(i) else e.getHistoricalX(i, h); val y = if (h < 0) e.getY(i) else e.getHistoricalY(i, h)
        val c = ed.view.toCanvas(x, y); val stylus = drawPen
        val pr = if (stylus) ed.prefs.press(ax(MotionEvent.AXIS_PRESSURE)) else .6f
        return Pt(c.x, c.y, pr, if (stylus) ax(MotionEvent.AXIS_TILT) else 0f, if (stylus) ax(MotionEvent.AXIS_ORIENTATION) - (PI / 2).toFloat() - ed.view.rot else 0f, if (h < 0) e.eventTime else e.getHistoricalEventTime(h))
    }

    private fun move(e: MotionEvent) {
        for (i in 0 until e.pointerCount) fingers[e.getPointerId(i)]?.let { it.x = e.getX(i); it.y = e.getY(i) }
        val i = if (drawId >= 0) e.findPointerIndex(drawId) else -1
        for (k in 0 until e.pointerCount) early[e.getPointerId(k)]?.let { it.x = e.getX(k); it.y = e.getY(k) }
        if (drawPen && i >= 0) { lastPen = e.eventTime; penAt = V(e.getX(i), e.getY(i)) }
        when (state) {
            S.STROKE -> if (i >= 0) strokeMove(e, i)
            S.PICK -> if (i >= 0) { val s = V(e.getX(i), e.getY(i)); ed.pickAt(s, ed.view.toCanvas(s.x, s.y)) }
            S.TOOL -> if (i >= 0) { val s = V(e.getX(i), e.getY(i)); if ((s - anchor).len > slop) moved = true; ed.toolMove(ed.view.toCanvas(s.x, s.y), s) }
            S.GESTURE -> gestureMove(e.eventTime)
            S.TUNE -> tuneMove()
            S.PAN -> if (i >= 0) { val s = V(e.getX(i), e.getY(i)); ed.pan(s - lastScreen); lastScreen = s }
            S.REEL -> if (i >= 0) { val s = V(e.getX(i), e.getY(i)); val c = ed.middle; val a = s - c; val b = lastScreen - c
                // Vicino al centro l'angolo salta: lì non si gira. La rotazione parte solo da un giro deciso.
                var t = if (min(a.len, b.len) < 40 * dp || !ed.prefs.rotate) 0f else (atan2(a.y, a.x) - atan2(b.y, b.x)).let { if (it > PI) it - (2 * PI).toFloat() else if (it < -PI) it + (2 * PI).toFloat() else it }
                val was = reeled; reeled += t; if (abs(was) < .26f) t = 0f; ed.reel(lastScreen, s, t); lastScreen = s }
            else -> {}
        }
    }
    /** Di quanto il dito ha girato attorno al centro. */
    private var reeled = 0f

    private fun strokeMove(e: MotionEvent, i: Int) {
        val s = V(e.getX(i), e.getY(i)); if (ed.prefs.ringDraw && ed.ring(true) > 0) { if (drawPen) ed.pose = lean(e, i); ed.nib = s }
        if (!moved && (s - anchor).len > slop * .6f) { moved = true; ui.removeCallbacks(pickTimer) }
        shape?.let { sh ->
            if ((s - lastScreen).len < 1f) return
            lastScreen = s; val base = if (perfect) sh.perfect() else sh; val d = base.drag(shapeAt, ed.view.toCanvas(s.x, s.y)); sendShape(if (perfect) d.perfectKeep(base) else d); return
        }
        val pts = ArrayList<Pt>(e.historySize + 1)
        fun take(p: Pt) { raw += V(p.x, p.y); pressureSum += p.p; pressureN++; val q = snapper?.let { it.snap(p) ?: return } ?: p; pts += q }
        for (h in 0 until e.historySize) take(point(e, i, h))
        take(point(e, i, -1))
        var pred: Pt? = null
        if (e.pointerCount == 1 && predictor != null && snapper == null) {
            predictor.record(e); predictor.predict()?.let { p -> val k = p.findPointerIndex(drawId); if (k >= 0) pred = point(p, k, -1); p.recycle() }
        }
        if (pts.isNotEmpty()) ed.engine.strokeMove(pts, pred)
        if (clone) { ed.cloneFollow(raw.last()); return }
        if ((s - lastScreen).len > 3.5f * dp) { lastScreen = s; ui.removeCallbacks(shapeTimer); if (ed.prefs.holdShape && moved) ui.postDelayed(shapeTimer, (ed.prefs.shapeWait * 1000).toLong()) }
    }

    /** Penna ferma a fine tratto: prova a riconoscere una figura. */
    private val shapeTimer = Runnable {
        if (state != S.STROKE || shape != null || ed.smudging) return@Runnable
        val sh = Shape.recognize(raw) ?: return@Runnable
        shape = sh; shapeAt = raw.last(); lastScreen = ed.view.toScreen(shapeAt)
        ed.haptic(); sendShape(sh)
    }

    /** Premuto senza muoversi: contagocce. */
    private val pickTimer = Runnable {
        if (state != S.STROKE || moved) return@Runnable
        ed.engine.strokeCancel(); inked(); ed.haptic(); val a = ed.gestures[Gesture.HOLD1] ?: Act.PICK
        if (a != Act.PICK && a != Act.PICK_BRUSH) { state = S.DEAD; ed.run(a, anchor, true); return@Runnable }
        state = S.PICK; if (a == Act.PICK_BRUSH) ed.pickInkOnce(); ed.pickAt(anchor, ed.view.toCanvas(anchor.x, anchor.y))
    }

    private fun Shape.perfectKeep(base: Shape): Shape = if (this is Shape.Line && base is Shape.Line) perfect() else this

    private fun shapeModifier(on: Boolean) { val sh = shape ?: return; if (on && !perfect) { perfect = true; ed.haptic(); sendShape(sh.perfect()) } }

    private fun sendShape(sh: Shape) {
        shown = sh; ed.shapeLabel = sh.label
        ed.engine.strokeReplace(ed.shapePoints(sh, pressure()))
    }

    private fun pressure() = if (!drawPen || pressureN == 0) .6f else pressureSum / pressureN

    private fun up(e: MotionEvent, i: Int, canceled: Boolean) {
        val id = e.getPointerId(i)
        if (id == drawId) {
            if (drawPen) { lastPen = e.eventTime; penAt = V(e.getX(i), e.getY(i)) }
            stopTimers(); if (state == S.STROKE) inked()
            if (canceled) abort() else when (state) {
                S.STROKE -> if (shape != null) { ed.engine.strokeCommit(); ed.worked(true); if (!ed.painting) shown?.let { ed.drawn = Drawn(it, pressure()) } } else { ed.worked(true)
                     snapper?.let { sn -> sn.snap(point(e, i, -1))?.let { ed.engine.strokeMove(listOf(it), null) } }; ed.engine.strokeEnd(); if (clone) ed.cloneDone(true) }
                S.PICK -> ed.pickEnd()
                S.REEL -> { ed.navRay = null; ed.snapRotation() }
                S.TOOL -> { val s = V(e.getX(i), e.getY(i)); ed.toolUp(ed.view.toCanvas(s.x, s.y), s, !moved && e.eventTime - strokeStart < 400) }
                else -> {}
            }
            shape = null; ed.shapeLabel = null; drawId = -1; state = if (fingers.size > 1 || drawPen) S.DEAD else S.IDLE; drawPen = false
            fingers.remove(id)
            return
        }
        early.remove(id); val tapped = !canceled && tuneTap(e.eventTime)
        val f = fingers.remove(id) ?: return
        if (outside) { outside = false; val still = hypot(f.x - f.x0, f.y - f.y0) < slop && e.eventTime - f.t0 < 600; if (!canceled && (still || fingerDraws())) ed.shutPanel(); maxFingers = 0; return }
        if (state == S.TUNE) { tuneEnd(); state = if (fingers.isEmpty()) S.IDLE else S.DEAD; if (tapped) ed.run(ed.gestures[Gesture.TAP2] ?: Act.NONE, V(f.x, f.y)); return }
        if (canceled) { gestureDone = true }
        if (state == S.GESTURE) {
            if (boxing) { boxing = false; gestureDone = true; ed.pinchBoxEnd(true) }
            if (fingers.isEmpty()) endGesture(e.eventTime) else if (gestureMoved && maxFingers == 2) { if (!gestureDone) quickPinch(e.eventTime); gestureDone = true } else if (gestureMoved) gestureDone = true
        } else if (state == S.IDLE && f.t0 == gestureStart) { maxFingers = 0
            if (!canceled && ed.mode == Mode.DRAW && hypot(f.x - f.x0, f.y - f.y0) < slop && e.eventTime - f.t0 < 300 && now(e)) ed.run(ed.gestures[Gesture.TAP1] ?: Act.NONE, V(f.x, f.y), true) }
    }

    /** Vero se la penna non era vicina: altrimenti il tocco è del palmo. */
    private fun now(e: MotionEvent) = e.eventTime - lastPen > PALM_MS

    /** Annulla quello che è in corso senza lasciare segni. */
    private fun abort() {
        stopTimers(); if (state == S.STROKE) inked(); if (state == S.TUNE) tuneEnd(); if (boxing) { boxing = false; ed.pinchBoxEnd(false) }
        when (state) { S.STROKE -> { ed.engine.strokeCancel(); if (clone) ed.cloneDone(false) }; S.PICK -> ed.pickCancel(); S.TOOL -> ed.toolCancel(); S.REEL -> ed.navRay = null; S.PAN -> if (ed.solid) camWas?.let(ed::look); else -> {} }; camWas = null
        shape = null; ed.shapeLabel = null; drawId = -1; drawPen = false; state = S.DEAD
    }

    private fun inked() { ed.nib = null; ed.inking(false) }

    private fun stopTimers() { ui.removeCallbacks(shapeTimer); ui.removeCallbacks(pickTimer); ui.removeCallbacks(repeatTimer) }

    // ==== gesti ====

    private fun startGesture(now: Long) {
        if (state != S.GESTURE) { hasty = false; strayed = false; if (state == S.IDLE || maxFingers == 0) gestureStart = min(gestureStart.takeIf { now - it < 250 } ?: now, now); maxFingers = 0; gestureMoved = false; gestureDone = false; gZoomTotal = 1f; gTurn = 0f; turning = false; scrubs = 0; scrubDir = 0 }
        state = S.GESTURE; drawId = -1; ed.navRay = null; ed.untuck()
        maxFingers = maxOf(maxFingers, fingers.size)
        measure(); scrubX = gCenter.x
        // Un terzo dito: non si stava trasformando.
        if (boxing) { boxing = false; ed.pinchBoxEnd(false) }
        ui.removeCallbacks(repeatTimer); if (repeats() != null && !hasty) ui.postDelayed(repeatTimer, (ed.prefs.undoWait * 1000).toLong())
    }

    private fun measure() {
        val f = fingers.values.toList(); gCenter = V(f.map { it.x }.average().toFloat(), f.map { it.y }.average().toFloat())
        if (f.size >= 2) { gDist = hypot(f[1].x - f[0].x, f[1].y - f[0].y).coerceAtLeast(1f); gAngle = atan2(f[1].y - f[0].y, f[1].x - f[0].x) }
    }

    private fun gestureMove(now: Long) {
        if (gestureDone || fingers.size < 2) return
        if (!gestureMoved) {
            if (fingers.values.all { hypot(it.x - it.x0, it.y - it.y0) < slop }) return
            strayed = true; if (hasty && now - lastPen < PALM_MS) return
            gestureMoved = true; ui.removeCallbacks(repeatTimer); measure()
            // In Trasforma le due dita tengono il disegno, non la tela.
            if (maxFingers == 2 && ed.pinchBox()) boxing = true
            return
        }
        val c0 = gCenter; val d0 = gDist; val a0 = gAngle; measure()
        if (maxFingers >= 3) {
            val f = fingers.values; val dy = f.map { it.y - it.y0 }.average(); val dx = f.map { it.x - it.x0 }.average()
            if (maxFingers == 3 && abs(dy) > 70 * dp && abs(dx) < abs(dy) * .6 && scrubs == 0) { gestureDone = true; ed.run(ed.gestures[if (dy > 0) Gesture.DOWN3 else Gesture.UP3] ?: Act.NONE, gCenter); return }
            val step = gCenter.x - scrubX
            if (abs(step) > 26 * dp) { val dir = if (step > 0) 1 else -1; if (dir != scrubDir) { scrubs++; scrubDir = dir }; scrubX = gCenter.x }
            if (maxFingers == 3 && scrubs >= 4) { gestureDone = true; ed.haptic(); ed.run(ed.gestures[Gesture.SCRUB3] ?: Act.NONE, gCenter) }
            return
        }
        val z = gDist / d0; var a = (gAngle - a0).let { if (it > PI) it - (2 * PI).toFloat() else if (it < -PI) it + (2 * PI).toFloat() else it }
        gZoomTotal *= z; gTurn += a
        if (boxing) { if (!turning && abs(gTurn) > .1f) turning = true else if (!turning) a = 0f; ed.pinchBoxMove(c0, gCenter, z, a); return }
        if (!ed.prefs.rotate) a = 0f else if (!turning) { if (abs(gTurn) > .14f) { turning = true } ; a = 0f }
        if (ed.solid) ed.turn(c0, gCenter, z) else ed.moveView(ed.view.gesture(c0, gCenter, z, a))
    }

    private fun quickPinch(now: Long) { if (now - gestureStart < 280 && gZoomTotal < .8f) ed.run(ed.gestures[Gesture.PINCH] ?: Act.NONE, gCenter) else ed.snapRotation() }

    private fun endGesture(now: Long) {
        ui.removeCallbacks(repeatTimer)
        if (!gestureDone && !gestureMoved && !strayed && now - gestureStart < 380 && (hasty || now - lastPen > PALM_MS)) tap(maxFingers)?.let { ed.run(ed.gestures[it] ?: Act.NONE, gCenter) }
        state = S.IDLE; maxFingers = 0
    }

    private fun tap(n: Int) = when (n) { 2 -> Gesture.TAP2; 3 -> Gesture.TAP3; 4 -> Gesture.TAP4; else -> null }
    /** Annulla o ripeti, se è quello che fanno le dita appoggiate. */
    private fun repeats() = tap(maxFingers)?.let { ed.gestures[it] }?.takeIf { it == Act.UNDO || it == Act.REDO }

    /** Dita tenute ferme: annulla o ripeti in rapida successione. */
    private val repeatTimer = object : Runnable {
        override fun run() {
            if (state != S.GESTURE || gestureMoved) return
            val a = repeats() ?: return; gestureDone = true; ed.run(a); ui.postDelayed(this, (1000 / ed.prefs.undoRate).toLong())
        }
    }

    companion object {
        /** Per questo tempo dopo l'ultimo segnale della penna i tocchi delle dita sono considerati palmo. */
        private const val PALM_MS = 350L
        /** Un polpastrello lascia un'impronta di 7-14 mm; oltre questa misura è il palmo. */
        private const val PALM_MM = 24f
        /** Per le dita sotto la penna sospesa si è più severi: l'altra mano tocca con le punte e sta lontana dalla penna. */
        private const val TIP_MM = 15f
        private const val NEAR_MM = 25f
        /** Fra due polpastrelli della stessa mano c'è almeno questo; i punti di contatto del palmo sono più fitti. */
        private const val APART_MM = 11f
        private const val FLAG_CANCELED = 0x20
    }
}
