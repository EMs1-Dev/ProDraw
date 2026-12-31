package com.enricomika.prodraw.ui

import android.graphics.BitmapFactory
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.enricomika.prodraw.Editor
import com.enricomika.prodraw.io.Artwork
import kotlin.math.min
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Il disegno, o la pila, su cui nella galleria la penna sta ferma sospesa. */
object Peek {
    class Look(val owner: Any, val name: String, val list: List<Artwork>, val at: Rect)
    var current by mutableStateOf<Look?>(null); private set
    /** L'ultimo mostrato resta qui mentre svanisce. */
    var last: Look? = null; private set
    private var hiddenAt = 0L
    /** Un attimo per non saltar fuori a ogni passaggio; da un disegno all'altro si aspetta meno. */
    fun wait() = if (current != null || System.nanoTime() - hiddenAt < 500_000_000L) 120L else 450L
    fun show(l: Look) { last = l; current = l }
    fun hide(owner: Any) { if (current?.owner === owner) { current = null; hiddenAt = System.nanoTime() } }
}

/** Con la penna, o il mouse, ferma qui sopra compare l'anteprima di [list]. Toccando sparisce. */
@Composable
fun Modifier.peek(on: Boolean, name: String, list: List<Artwork>): Modifier { val me = remember { Any() }; val at = remember { arrayOfNulls<LayoutCoordinates>(1) }; val scope = rememberCoroutineScope()
    val works by rememberUpdatedState(list); val title by rememberUpdatedState(name); val may by rememberUpdatedState(on)
    DisposableEffect(Unit) { onDispose { Peek.hide(me) } }
    return onGloballyPositioned { at[0] = it }.pointerInput(Unit) { var job: Job? = null; var spent = false
        awaitPointerEventScope { while (true) { val e = awaitPointerEvent(PointerEventPass.Initial); val c = e.changes.firstOrNull() ?: continue
            when (e.type) {
                PointerEventType.Enter, PointerEventType.Move -> { if (e.type == PointerEventType.Enter) spent = false
                    if (job == null && !spent && may && !c.pressed && c.type != PointerType.Touch) job = scope.launch { delay(Peek.wait()); at[0]?.takeIf { it.isAttached }?.let { Peek.show(Peek.Look(me, title, works, it.boundsInRoot())) } } }
                // Dopo un tocco o uno scorrimento non ricompare finché la penna non se ne va e torna.
                PointerEventType.Exit, PointerEventType.Press, PointerEventType.Release, PointerEventType.Scroll -> { job?.cancel(); job = null; Peek.hide(me); spent = e.type != PointerEventType.Exit } } } } } }

/** Va messo sopra la galleria, a tutto schermo. Sta dalla parte più libera, senza coprire il disegno indicato. */
@Composable
fun PeekLayer(ed: Editor) { val now = Peek.current; val l = now ?: Peek.last ?: return
    AnimatedVisibility(now != null, Modifier.fillMaxSize().clearAndSetSemantics {}, enter = fadeIn() + scaleIn(initialScale = .94f), exit = fadeOut() + scaleOut(targetScale = .97f)) {
        Layout({ Box { Card(ed, l) } }) { m, c -> val w = c.maxWidth; val h = c.maxHeight; val gap = 16.dp.roundToPx(); val b = l.at
            // Le quattro parti libere attorno alla scheda: vince quella dove il disegno viene più grande.
            val a = l.list.first(); val k = a.w.toFloat() / a.h; val extra = 44.dp.roundToPx()
            fun fits(rw: Float, rh: Float) = min(rw / k, rh - extra).coerceAtLeast(0f)
            val rooms = listOf(Rect(b.right, 0f, w.toFloat(), h.toFloat()), Rect(0f, 0f, b.left, h.toFloat()), Rect(0f, b.bottom, w.toFloat(), h.toFloat()), Rect(0f, 0f, w.toFloat(), b.top)).map { it.deflate(gap.toFloat()) }.filter { it.width > 0 && it.height > 0 }
            val r = rooms.maxByOrNull { fits(it.width, it.height) }?.takeIf { fits(it.width, it.height) > 120.dp.toPx() } ?: Rect(0f, 0f, w.toFloat(), h.toFloat()).deflate(gap.toFloat() * 2)
            val p = m[0].measure(Constraints(maxWidth = r.width.toInt(), maxHeight = r.height.toInt()))
            // Accanto alla scheda, ma sempre intera dentro la parte libera.
            val x = (b.center.x - p.width / 2).coerceIn(r.left, maxOf(r.left, r.right - p.width)); val y = (b.center.y - p.height / 2).coerceIn(r.top, maxOf(r.top, r.bottom - p.height))
            layout(w, h) { p.place(x.toInt(), y.toInt()) } } } }

@Composable
private fun Card(ed: Editor, l: Peek.Look) { val s = skin; val shape = RoundedCornerShape(26.dp)
    Column(Modifier.shadow(18.dp, shape).background(s.pill, shape).border(1.dp, s.line, shape).padding(10.dp), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
        val a = l.list.first()
        if (l.list.size == 1) Layout({ Leaf(ed, a, true) }, Modifier.weight(1f, false)) { m, c -> val k = min(min(c.maxWidth / a.w.toFloat(), c.maxHeight / a.h.toFloat()), 640.dp.toPx() / maxOf(a.w, a.h)); val p = m[0].measure(Constraints.fixed((a.w * k).toInt().coerceAtLeast(1), (a.h * k).toInt().coerceAtLeast(1))); layout(p.width, p.height) { p.place(0, 0) } }
        // Una pila: i suoi primi nove disegni.
        else { val n = if (l.list.size > 4) 3 else 2; Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { l.list.take(n * n).chunked(n).forEach { row -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { row.forEach { Box(Modifier.size(if (n == 3) 104.dp else 140.dp), Alignment.Center) { Leaf(ed, it, false) } } } } } }
        Text(l.name, Modifier.padding(horizontal = 8.dp).then(if (l.list.size > 1) Modifier.width(280.dp) else Modifier), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = s.text, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = androidx.compose.ui.text.style.TextAlign.Center) } }

/** Prima la miniatura, che c'è già; se la penna resta, l'immagine intera. */
@Composable
private fun Leaf(ed: Editor, a: Artwork, sharp: Boolean) { val img by produceState<ImageBitmap?>(null, a.id, a.modified, sharp) { value = withContext(Dispatchers.IO) { BitmapFactory.decodeFile(a.thumb.path)?.asImageBitmap() }; if (sharp) { delay(350); ed.glimpse(a)?.let { value = it.asImageBitmap() } } }
    img?.let { Image(it, null, Modifier.clip(RoundedCornerShape(18.dp)).background(Color(0xFFBFBFC6)), contentScale = ContentScale.Fit) } ?: Box(Modifier.fillMaxSize()) }
