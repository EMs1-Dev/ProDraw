package com.enricomika.prodraw.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotateRad
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.enricomika.prodraw.tr
import com.enricomika.prodraw.Editor
import com.enricomika.prodraw.brush.Brush
import com.enricomika.prodraw.brush.P
import kotlin.math.*

/** La punta di profilo, da schiacciare e girare trascinando: le stesse due misure dei cursori sotto. */
@Composable
internal fun TipBox(ed: Editor, b: Brush, on: (Brush) -> Unit) {
    val cur by rememberUpdatedState(b); val cb by rememberUpdatedState(on); val s = skin; val mask = tipMask(ed, b.shape); val round = b[P.ROUNDNESS]; val angle = b[P.ANGLE]
    fun squash(v: Float) = cb(cur.with(P.ROUNDNESS, v.coerceIn(P.ROUNDNESS.min, 1f)))
    fun turn(v: Float) = cb(cur.with(P.ANGLE, TipPose.wrap(v)))
    val grab = remember { floatArrayOf(0f, 0f, 0f) }; val near = with(androidx.compose.ui.platform.LocalDensity.current) { 30.dp.toPx() }
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        Canvas(Modifier.size(150.dp).semantics { contentDescription = tr("Forma della punta"); stateDescription = tr("rotondità %1%, angolo %2 gradi", (round * 100).roundToInt(), angle.roundToInt())
            customActions = listOf(act(tr("Schiaccia")) { squash(cur[P.ROUNDNESS] - .1f) }, act(tr("Arrotonda")) { squash(cur[P.ROUNDNESS] + .1f) }, act(tr("Gira a destra")) { turn(cur[P.ANGLE] + 15f) }, act(tr("Gira a sinistra")) { turn(cur[P.ANGLE] - 15f) }) }
            .clip(RoundedCornerShape(20.dp)).background(s.raised).track(onStart = { p, z -> val r = TipPose.radius(z.width.toFloat()); val x = p.x - z.width / 2f; val y = p.y - z.height / 2f
                grab[0] = if (TipPose.squashes(x, y, r, cur[P.ROUNDNESS], cur[P.ANGLE], near)) 1f else 0f; grab[1] = atan2(y, x); grab[2] = cur[P.ANGLE] }) { p, z -> val r = TipPose.radius(z.width.toFloat()); val x = p.x - z.width / 2f; val y = p.y - z.height / 2f
                if (grab[0] > 0f) squash(TipPose.round(x, y, r, cur[P.ANGLE])) else turn(TipPose.snap(grab[2] + Math.toDegrees((atan2(y, x) - grab[1]).toDouble()).toFloat())) }) {
            val r = TipPose.radius(size.width); val c = center; val turn = angle / 180f * PI.toFloat(); drawCircle(s.line, r, c, style = Stroke(1.dp.toPx()))
            footprint(b, mask, c, r, round, turn, s.text.copy(alpha = .85f)); contour(c, r, round, turn, s.accent.copy(alpha = .8f), 1.5.dp.toPx())
            val u = Offset(cos(turn), sin(turn)); val v = Offset(-u.y, u.x); drawLine(s.accent, c + u * r, c + u * (r + 12.dp.toPx()), 2.dp.toPx())
            for (k in listOf(-1f, 1f)) knob(c + v * (r * round * k), s.raised, 7.dp.toPx()); knob(c + u * (r + 12.dp.toPx()), s.accent, 9.dp.toPx()) }
        Text(tr("Trascina i due punti chiari per schiacciare la punta e quello colorato per girarla: ogni 15 gradi si ferma un attimo."), Modifier.weight(1f), fontSize = 12.sp, color = s.dim) }
}

/** I conti del riquadro, in pixel dal suo centro. */
object TipPose {
    fun radius(side: Float) = side * .34f
    fun wrap(a: Float) = (a + 540f).mod(360f) - 180f
    /** Vicino a un multiplo di 15 gradi vale quello. */
    fun snap(a: Float): Float { val k = Math.round(a / 15f) * 15f; return if (abs(a - k) < 2.5f) k else Math.round(a).toFloat() }
    /** Quanto è rotonda la punta se il lato sta sotto il dito. */
    fun round(x: Float, y: Float, r: Float, angle: Float): Float { val t = angle / 180f * PI.toFloat(); return (abs(-x * sin(t) + y * cos(t)) / r).coerceIn(P.ROUNDNESS.min, 1f) }
    /** Vero se il dito ha preso uno dei due lati, entro [near], e non la maniglia che gira. */
    fun squashes(x: Float, y: Float, r: Float, round: Float, angle: Float, near: Float): Boolean { val t = angle / 180f * PI.toFloat(); val u = x * cos(t) + y * sin(t); val v = abs(-x * sin(t) + y * cos(t)); return hypot(u, v - r * round) < min(near, hypot(u - r * 1.2f, v)) }
}

/** Il bordo della punta: un'ellisse larga due volte [r]. */
internal fun DrawScope.contour(c: Offset, r: Float, round: Float, turn: Float, color: Color, width: Float) = rotateRad(turn, c) { val h = max(.5f, r * round); drawOval(color, Offset(c.x - r, c.y - h), Size(2 * r, 2 * h), style = Stroke(width)) }
/** La punta piena, com'è la sua immagine. */
internal fun DrawScope.footprint(b: Brush, mask: ImageBitmap?, c: Offset, r: Float, round: Float, turn: Float, color: Color) { val h = max(.5f, r * round)
    // Senza immagine la punta è un disco, sfumato quanto dice la durezza.
    if (b.shape.isEmpty()) { val hard = b[P.HARDNESS].coerceIn(0f, .98f); return rotateRad(turn, c) { scale(1f, h / r, c) { drawCircle(androidx.compose.ui.graphics.Brush.radialGradient(hard to color, (1f + hard) / 2 to color.copy(alpha = color.alpha * .5f), 1f to color.copy(alpha = 0f), center = c, radius = r), r, c) } } }
    if (mask == null || r < .75f) return
    // Sotto i due pixel l'immagine non ha più niente da dire.
    rotateRad(turn, c) { drawImage(mask, dstOffset = IntOffset((c.x - r).roundToInt(), (c.y - h).roundToInt()), dstSize = IntSize(max(1, (2 * r).roundToInt()), max(1, (2 * h).roundToInt())), alpha = color.alpha, colorFilter = ColorFilter.tint(color.copy(alpha = 1f)), filterQuality = FilterQuality.Medium) } }
