package com.enricomika.prodraw.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.colorspace.ColorSpaces
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.foundation.layout.size
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.enricomika.prodraw.Editor
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Nome dell'icona su cui è sospesa la penna. */
object Hints {
    class Hint(val owner: Any, val text: String, val at: Rect, /** Tenendo premuto con i testi ingranditi: icona e nome in grande, al centro. */ val icon: androidx.compose.ui.graphics.vector.ImageVector? = null, val big: Boolean = false)
    var on = true
    /** Da quanto ingrandiscono i testi in poi. */
    const val LARGE = 1.3f
    var current by mutableStateOf<Hint?>(null); private set
    /** La penna è sopra una pillola: il contorno del pennello non serve. */
    var overUi by mutableStateOf(false)
    private var hiddenAt = 0L
    /** Passando da un'icona all'altra il nome cambia subito, senza riaspettare. */
    fun wait() = if (current != null || System.nanoTime() - hiddenAt < 400_000_000L) 40L else 380L
    fun show(h: Hint) { current = h }
    fun hide(owner: Any) { if (current?.owner === owner) { current = null; hiddenAt = System.nanoTime() } }
}

@Composable
fun Modifier.hoverName(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector? = null): Modifier { val large by rememberUpdatedState(androidx.compose.ui.platform.LocalDensity.current.fontScale >= Hints.LARGE); val pic by rememberUpdatedState(icon)
    val me = remember { Any() }; val at = remember { arrayOfNulls<LayoutCoordinates>(1) }; val scope = rememberCoroutineScope(); val text by rememberUpdatedState(label)
    DisposableEffect(Unit) { onDispose { Hints.hide(me) } }
    return onGloballyPositioned { at[0] = it }.pointerInput(Unit) {
        var job: Job? = null
        awaitPointerEventScope { while (true) {
            val e = awaitPointerEvent(PointerEventPass.Initial); val c = e.changes.firstOrNull() ?: continue
            when (e.type) {
                PointerEventType.Enter, PointerEventType.Move -> if (job == null && Hints.on && !c.pressed && c.type != PointerType.Touch) job = scope.launch { delay(Hints.wait()); at[0]?.takeIf { it.isAttached }?.let { Hints.show(Hints.Hint(me, text, it.boundsInRoot())) } }
                PointerEventType.Exit, PointerEventType.Press, PointerEventType.Release -> { job?.cancel(); job = null; Hints.hide(me)
                    if (e.type == PointerEventType.Press && large) job = scope.launch { delay(380); at[0]?.takeIf { it.isAttached }?.let { Hints.show(Hints.Hint(me, text, it.boundsInRoot(), pic, true)) } } }
            }
        } }
    }
}

/** Segnala quando la penna passa sopra una pillola. */
fun Modifier.hoverUi() = pointerInput(Unit) { awaitPointerEventScope { while (true) { val e = awaitPointerEvent(PointerEventPass.Initial); if (e.type == PointerEventType.Enter) Hints.overUi = true else if (e.type == PointerEventType.Exit) Hints.overUi = false } } }

/** Va messo per ultimo, a tutto schermo. Il nome sta dalla parte libera: sotto le barre in alto, sopra quelle in basso, di lato per quelle laterali. */
@Composable
fun HintLayer() {
    val h = Hints.current ?: return; val s = skin
    if (h.big) { Box(Modifier.fillMaxSize(), androidx.compose.ui.Alignment.Center) { androidx.compose.foundation.layout.Column(Modifier.shadow(12.dp, androidx.compose.foundation.shape.RoundedCornerShape(32.dp)).background(s.text, androidx.compose.foundation.shape.RoundedCornerShape(32.dp)).padding(28.dp), androidx.compose.foundation.layout.Arrangement.spacedBy(12.dp), androidx.compose.ui.Alignment.CenterHorizontally) {
        h.icon?.let { androidx.compose.material3.Icon(it, null, Modifier.size(96.dp), tint = s.bg) }; Text(h.text, color = s.bg, fontSize = 22.sp, fontWeight = FontWeight.SemiBold, textAlign = androidx.compose.ui.text.style.TextAlign.Center) } }; return }
    Layout({ Box(Modifier.shadow(8.dp, CircleShape).background(s.text, CircleShape).border(1.dp, s.line, CircleShape).padding(horizontal = 13.dp, vertical = 7.dp)) { Text(h.text, color = s.bg, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1) } }, Modifier.fillMaxSize()) { m, c ->
        val p = m[0].measure(Constraints(maxWidth = c.maxWidth)); val gap = 9.dp.roundToPx(); val w = c.maxWidth; val ht = c.maxHeight; val b = h.at; val cx = b.center.x.toInt() - p.width / 2; val cy = b.center.y.toInt() - p.height / 2
        val side = b.center.y > ht * .2f && b.center.y < ht * .8f && (b.right < w * .12f || b.left > w * .88f)
        val x = if (!side) cx else if (b.center.x < w / 2f) b.right.toInt() + gap else b.left.toInt() - gap - p.width
        val y = if (side) cy else if (b.center.y < ht * .5f) b.bottom.toInt() + gap else b.top.toInt() - gap - p.height
        layout(w, ht) { p.place(x.coerceIn(4, maxOf(4, w - p.width - 4)), y.coerceIn(4, maxOf(4, ht - p.height - 4))) }
    }
}

/** Dal colore della tela a quello da mostrare: P3 com'è, CMYK come uscirà dalla stampa. */
val LocalPaint = compositionLocalOf<(Int) -> Color> { { Color(it) } }

fun Editor.paint(): (Int) -> Color { val p = press?.takeIf { proof }; return if (space.p3) { c -> Color((c shr 16 and 255) / 255f, (c shr 8 and 255) / 255f, (c and 255) / 255f, 1f, ColorSpaces.DisplayP3) } else if (p != null) { c -> Color(p.show(c)) } else { c -> Color(c) } }
