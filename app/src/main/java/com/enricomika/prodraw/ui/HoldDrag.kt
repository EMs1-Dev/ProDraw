package com.enricomika.prodraw.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LocalPinnableContainer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalHapticFeedback

/**
 * Tenendo premuto si chiama [press], per esempio per aprire un menu; muovendosi poi si trascina: [move] riceve i punti nella finestra
 * e [end] dice se il dito si è alzato o se il gesto è stato interrotto. L'elemento di un elenco resta vivo anche se scorre via.
 */
fun Modifier.holdDrag(key: Any?, press: () -> Unit, start: () -> Unit, move: (Offset) -> Unit, end: (Boolean) -> Unit): Modifier = composed {
    val down by rememberUpdatedState(press); val go by rememberUpdatedState(start); val to by rememberUpdatedState(move); val done by rememberUpdatedState(end); var origin by remember { mutableStateOf(Offset.Zero) }
    val pin = LocalPinnableContainer.current; val buzz = LocalHapticFeedback.current
    onGloballyPositioned { origin = it.positionInRoot() }.pointerInput(key) { awaitEachGesture { val d = awaitFirstDown(requireUnconsumed = false); val l = awaitLongPressOrCancellation(d.id) ?: return@awaitEachGesture
        buzz.performHapticFeedback(HapticFeedbackType.LongPress); down(); var on = false; var ok = false; val held = pin?.pin()
        // Da qui il gesto è nostro: né lo scorrimento né il tocco devono più vederlo.
        try { while (true) { val c = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == l.id } ?: break; val up = c.changedToUpIgnoreConsumed(); c.consume(); if (up) { ok = true; break }
            if (!on && (c.position - l.position).getDistance() > viewConfiguration.touchSlop) { on = true; go() }; if (on) to(origin + c.position) } } finally { held?.release(); if (on) done(ok) } } } }

/** Un elenco e il suo posto nella finestra, per sapere su quale elemento sta il dito. */
class Shelfed(val list: LazyListState) { var area = Rect.Zero
    fun has(p: Offset) = p.x in area.left..area.right
    /** La chiave dell'elemento sotto [p]. */
    fun under(p: Offset) = if (!area.contains(p)) null else (p.y - area.top).let { y -> list.layoutInfo.visibleItemsInfo.firstOrNull { y >= it.offset && y < it.offset + it.size }?.key }
    /** Il primo elemento, fra quelli che vanno bene a [ok], che resterebbe sotto a ciò che si lascia in [p]. */
    fun after(p: Offset, ok: (Any) -> Boolean) = (p.y - area.top).let { y -> list.layoutInfo.visibleItemsInfo.firstOrNull { ok(it.key) && y < it.offset + it.size / 2 }?.key }
    /** Vicino ai bordi l'elenco scorre da solo. */
    suspend fun creep(p: Offset, edge: Float) { if (!has(p) || area.height < edge * 2.5f) return; val k = if (p.y < area.top + edge) (p.y - area.top - edge) else if (p.y > area.bottom - edge) p.y - area.bottom + edge else return; list.scrollBy((k / edge).coerceIn(-1.5f, 1.5f) * edge * .22f) } }
