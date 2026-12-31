package com.enricomika.prodraw.ui

import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.enricomika.prodraw.tr
import com.enricomika.prodraw.Editor
import com.enricomika.prodraw.io.Artwork
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** I disegni a tutto schermo, senza aprirli: si scorrono di lato, si ingrandiscono con due dita o toccando due volte. */
@Composable
fun PreviewScreen(ed: Editor, list: List<Artwork>, start: Int, close: () -> Unit) { val pages = rememberPagerState(start) { list.size }; var bars by remember { mutableStateOf(true) }; var big by remember { mutableStateOf(false) }
    BackHandler(onBack = close); val a = list.getOrNull(pages.currentPage) ?: return
    Box(Modifier.fillMaxSize().background(Color(0xFF101013)).eatTouches()) {
        HorizontalPager(pages, Modifier.fillMaxSize(), pageSpacing = 24.dp, userScrollEnabled = !big, key = { list[it].id }) { i -> Plate(ed, list[i], i == pages.currentPage, { big = it }) { bars = !bars } }
        if (bars) Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(12.dp)) {
            PillRow(Modifier.align(Alignment.TopStart)) { PillButton(Icons.Close, tr("Chiudi l'anteprima"), onClick = close); Text(a.name, Modifier.widthIn(max = 180.dp).padding(start = 4.dp, end = 16.dp), fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            PillRow(Modifier.align(Alignment.TopEnd)) { PillButton(Icons.Pencil, tr("Apri il disegno"), true) { close(); ed.open(a.id) } }
            if (list.size > 1) PillRow(Modifier.align(Alignment.BottomCenter)) { val go = rememberCoroutineScope(); fun to(k: Int) { go.launch { pages.animateScrollToPage(k) } }
                PillButton(Icons.Back, tr("Disegno precedente"), enabled = pages.currentPage > 0, size = 38.dp) { to(pages.currentPage - 1) }; Text(tr("%1 di %2", pages.currentPage + 1, list.size), Modifier.padding(horizontal = 8.dp), fontSize = 14.sp); PillButton(Icons.Next, tr("Disegno successivo"), enabled = pages.currentPage < list.size - 1, size = 38.dp) { to(pages.currentPage + 1) } } } }
}
@Composable
private fun Plate(ed: Editor, a: Artwork, now: Boolean, onBig: (Boolean) -> Unit, tap: () -> Unit) {
    var k by remember { mutableFloatStateOf(1f) }; var at by remember { mutableStateOf(Offset.Zero) }; val told by rememberUpdatedState(onBig); val touched by rememberUpdatedState(tap)
    LaunchedEffect(now) { if (now) told(k > 1f) else { k = 1f; at = Offset.Zero } }
    // Prima la miniatura, che c'è già; poi l'immagine intera.
    val img by produceState<ImageBitmap?>(null, a.id, a.modified) { value = withContext(Dispatchers.IO) { BitmapFactory.decodeFile(a.thumb.path)?.asImageBitmap() }; ed.glimpse(a)?.let { value = it.asImageBitmap() } }
    fun limit(o: Offset, z: Float, s: IntSize) = Offset(o.x.coerceIn(-s.width * (z - 1) / 2, s.width * (z - 1) / 2), o.y.coerceIn(-s.height * (z - 1) / 2, s.height * (z - 1) / 2))
    /** Ingrandisce tenendo fermo il punto [c]. */
    fun zoom(to: Float, c: Offset, pan: Offset, s: IntSize) { val z = to.coerceIn(1f, 12f); val m = c - Offset(s.width / 2f, s.height / 2f); at = limit(m - (m - at) * (z / k) + pan, z, s); k = z; told(z > 1f) }
    Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures(onDoubleTap = { zoom(if (k > 1f) 1f else 2.5f, it, Offset.Zero, size) }) { touched() } }.pointerInput(Unit) { awaitEachGesture { awaitFirstDown(requireUnconsumed = false)
        while (true) { val e = awaitPointerEvent(); val n = e.changes.count { it.pressed }; if (n == 0) break
            if (n > 1 || k > 1f && e.changes.any { it.positionChanged() }) { val c = e.calculateCentroid(); if (c != Offset.Unspecified) zoom(k * e.calculateZoom(), c, e.calculatePan(), size); e.changes.forEach { it.consume() } } } } }, Alignment.Center) {
        img?.let { Image(it, a.name, Modifier.fillMaxSize().graphicsLayer { scaleX = k; scaleY = k; translationX = at.x; translationY = at.y }, contentScale = ContentScale.Fit) } }
}
