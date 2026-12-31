package com.enricomika.prodraw.ui

import com.enricomika.prodraw.tr
import android.content.ClipData
import android.content.ClipDescription
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Point
import android.graphics.RectF
import android.view.View
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import com.enricomika.prodraw.io.HandOver
import java.io.File

/** Cosa si porta fuori dall'app: [make] prepara il file solo se qualcuno lo prende. */
class Parcel(val name: String, val mime: String, val shadow: Bitmap?, val make: () -> File)

/** Tenendo premuto e poi muovendosi si trascina un file verso un'altra app. [lift] si chiama quando parte, per chiudere un menu aperto dalla stessa pressione. */
fun Modifier.dragOut(key: Any?, lift: () -> Unit = {}, what: () -> Parcel?): Modifier = composed { val view = LocalView.current; val get by rememberUpdatedState(what); val up by rememberUpdatedState(lift)
    pointerInput(key) { awaitEachGesture { val d = awaitFirstDown(requireUnconsumed = false); val l = awaitLongPressOrCancellation(d.id) ?: return@awaitEachGesture
        // Da qui il gesto è nostro: lo scorrimento non deve più vederlo.
        while (true) { val c = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == l.id } ?: break; if (c.changedToUpIgnoreConsumed()) break; if ((c.position - l.position).getDistance() > viewConfiguration.touchSlop) { c.consume(); up(); get()?.let { start(view, it) }; break } } } } }

/** Vero quando il dito, in [p], ha portato fuori dal pannello [box] ciò che spostava: di lato, o oltre il bordo della finestra. */
internal fun leaves(box: androidx.compose.ui.geometry.Rect, p: androidx.compose.ui.geometry.Offset, v: View): Boolean { val far = 48 * v.resources.displayMetrics.density
    return box.width > 0 && (p.x < box.left - far || p.x > box.right + far || p.x < 0 || p.y < 0 || p.x > v.rootView.width || p.y > v.rootView.height) }

/** Da un trascinamento nostro, con il dito ancora giù, a uno che può finire in un'altra app. */
internal fun start(v: View, p: Parcel) { val uri = HandOver.offer(v.context, p.name, p.mime, p.make)
    v.startDragAndDrop(ClipData(ClipDescription(p.name, arrayOf(p.mime)), ClipData.Item(uri)), Ghost(v, p.shadow), "ProDraw", View.DRAG_FLAG_GLOBAL or View.DRAG_FLAG_GLOBAL_URI_READ) }

/** L'immaginetta sotto il dito. */
private class Ghost(v: View, private val b: Bitmap?) : View.DragShadowBuilder(v) { private val side = 112 * v.resources.displayMetrics.density; private val w: Float; private val h: Float
    init { val k = if (b == null) 1f else b.width.toFloat() / b.height; w = if (k > 1) side else side * k.coerceAtLeast(.3f); h = if (k > 1) side / k.coerceAtMost(3.3f) else side }
    override fun onProvideShadowMetrics(size: Point, touch: Point) { size.set(w.toInt().coerceAtLeast(1), h.toInt().coerceAtLeast(1)); touch.set(size.x / 2, size.y / 2) }
    override fun onDrawShadow(c: Canvas) { val r = RectF(0f, 0f, w, h); val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG); val path = android.graphics.Path().apply { addRoundRect(r, side * .12f, side * .12f, android.graphics.Path.Direction.CW) }; c.clipPath(path); p.color = 0xCCEFEFF2.toInt(); c.drawRect(r, p); p.color = -1; b?.let { c.drawBitmap(it, null, r, p) } } }
