package com.enricomika.prodraw.ui

import com.enricomika.prodraw.tr
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs

@Immutable
class Skin(val bg: Color, val pill: Color, val raised: Color, val line: Color, val text: Color, val dim: Color, val accent: Color, val onAccent: Color, val danger: Color, /** Contrasto alto: bordi netti anche attorno a ciò che si tocca. */ val strong: Boolean = false)

private val Dark = Skin(Color(0xFF151518), Color(0xF5232328), Color(0xFF33333A), Color(0x1FFFFFFF), Color(0xFFEFEFF3), Color(0xFFA0A0AC), Color(0xFFFFB86B), Color(0xFF2B1700), Color(0xFFFF7B72))
private val Light = Skin(Color(0xFFD9D9DE), Color(0xFAFFFFFF), Color(0xFFECECF1), Color(0x1A000000), Color(0xFF1C1C21), Color(0xFF666672), Color(0xFFB55A12), Color.White, Color(0xFFC62F26))
private val DarkStrong = Skin(Color.Black, Color(0xFF0E0E10), Color(0xFF26262C), Color(0xB3FFFFFF), Color.White, Color(0xFFDADAE2), Color(0xFFFFC98A), Color.Black, Color(0xFFFFA9A2), true)
private val LightStrong = Skin(Color(0xFFC9C9D0), Color.White, Color(0xFFE6E6EC), Color(0xB3000000), Color.Black, Color(0xFF3A3A42), Color(0xFF7A3500), Color.White, Color(0xFF9A1410), true)

val LocalSkin = staticCompositionLocalOf { Dark }
val skin: Skin @Composable get() = LocalSkin.current

@Composable
fun ProTheme(light: Boolean, strong: Boolean = false, content: @Composable () -> Unit) {
    val s = if (strong) (if (light) LightStrong else DarkStrong) else if (light) Light else Dark
    val m = if (light) lightColorScheme(primary = s.accent, onPrimary = s.onAccent, surface = Color.White, onSurface = s.text, background = s.bg)
    else darkColorScheme(primary = s.accent, onPrimary = s.onAccent, surface = Color(0xFF232328), onSurface = s.text, background = s.bg, surfaceContainerHigh = Color(0xFF2A2A30))
    MaterialTheme(m) { androidx.compose.runtime.CompositionLocalProvider(LocalSkin provides s, androidx.compose.material3.LocalContentColor provides s.text, content = content) }
}

/** Icone disegnate per l'app, tutte a tratto su griglia 24. */
object Icons {
    internal fun i(vararg d: String): ImageVector = ImageVector.Builder(defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f).apply {
        for (p in d) addPath(addPathNodes(p), stroke = SolidColor(Color.Black), strokeLineWidth = 1.8f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round)
    }.build()
    val Gallery = i("M4,6a2,2 0 0 1 2,-2h3v7H4z", "M13,4h5a2,2 0 0 1 2,2v3h-7z", "M4,15h5v5H6a2,2 0 0 1 -2,-2z", "M13,13h7v5a2,2 0 0 1 -2,2h-5z")
    val Actions = i("M4,7h9", "M17,7h3", "M15,5v4", "M4,12h3", "M11,12h9", "M9,10v4", "M4,17h11", "M19,17h1", "M17,15v4")
    val Adjust = i("M5,19L15,9", "M17.5,3.5v4", "M15.5,5.5h4", "M8,4v3", "M6.5,5.5h3", "M19,13v3", "M17.5,14.5h3")
    val Select = i("M12,4c5,0 8,2.4 8,5.5S16.5,15 12,15S4,12.6 4,9.5S7,4 12,4z", "M8,14.3c-1.5,0.4 -2,1.4 -1.4,2.3c0.7,1 0.4,2.4 -1.6,3.4")
    val Transform = i("M12,3v18", "M3,12h18", "M9.5,5.5L12,3l2.5,2.5", "M9.5,18.5L12,21l2.5,-2.5", "M5.5,9.5L3,12l2.5,2.5", "M18.5,9.5L21,12l-2.5,2.5")
    val Brush = i("M20,4c-4,2 -7.5,5 -9.5,8.5l2,2C16,12.300 18.500,8.500 20,4z", "M9.5,13.500c-2.500,0 -3.500,1.500 -3.500,3.200c0,1.300 -0.800,2.300 -2,2.800c3.500,1 7.500,0 7.500,-3.500")
    val Smudge = i("M9,13V5.500a1.500,1.500 0 0 1 3,0V11l5,1.200c1.500,0.400 2.200,1.300 2,2.800l-0.700,3.500a2,2 0 0 1 -2,1.500h-4.500c-1,0 -1.700,-0.400 -2.300,-1.200L5.500,14.500c-0.600,-1 0.700,-2.200 1.700,-1.500z")
    val Eraser = i("M9,19L4.600,14.600a1.500,1.500 0 0 1 0,-2.100l7.900,-7.900a1.500,1.500 0 0 1 2.100,0l4.800,4.800a1.500,1.500 0 0 1 0,2.100L12,19z", "M8.500,8.700l6.800,6.800", "M9,19h11")
    val Layers = i("M12,4l8.500,4.500L12,13L3.500,8.500z", "M3.500,12.500L12,17l8.500,-4.500", "M3.500,16.300L12,20.800l8.500,-4.500")
    val Undo = i("M8,5L4,9l4,4", "M4,9h10a5,5 0 0 1 0,10h-3")
    val Redo = i("M16,5l4,4l-4,4", "M20,9H10a5,5 0 0 0 0,10h3")
    val Plus = i("M12,5v14", "M5,12h14")
    val Minus = i("M5,12h14")
    val Close = i("M6,6l12,12", "M18,6L6,18")
    val Check = i("M5,12.500l4.500,4.500L19,7.500")
    val Eye = i("M2.500,12c2.500,-4.500 5.800,-6.500 9.500,-6.500s7,2 9.500,6.500c-2.500,4.500 -5.800,6.500 -9.500,6.500s-7,-2 -9.500,-6.500z", "M12,9.300a2.700,2.700 0 1 0 0.010,0z")
    val EyeOff = i("M4,9c2,2.700 4.700,4 8,4s6,-1.300 8,-4", "M12,13v3", "M7,12.200l-1.400,2.600", "M17,12.200l1.400,2.600")
    val Dropper = i("M14,6l4,4", "M16,8l-8.500,8.500l-3,3.000l0.500,-3.500L13.500,7.500", "M15,7l1.800,-1.800a1.700,1.700 0 0 1 2.400,2.400L17.400,9.400")
    val Trash = i("M5,7h14", "M9.500,7V4.500h5V7", "M7,7l0.800,12.500h8.400L17,7", "M10.500,10.500v5.500", "M13.500,10.500v5.500")
    val Copy = i("M9,9h10v11H9z", "M15,9V4H5v11h4")
    val Paste = i("M8,5H6v15h12V5h-2", "M9,3.500h6v3H9z", "M12,10v6", "M9,13h6")
    val Cut = i("M7,15a2.500,2.500 0 1 0 0.010,0z", "M17,15a2.500,2.500 0 1 0 0.010,0z", "M8.500,15.500L16,4", "M15.500,15.500L8,4")
    val Share = i("M12,15V4", "M8.500,7.500L12,4l3.500,3.500", "M7,11H5v9h14v-9h-2")
    val Save = i("M12,4v11", "M8.500,11.500L12,15l3.500,-3.500", "M5,16v4h14v-4")
    val Image = i("M4,5h16v14H4z", "M4,16l4.500,-4.500l4,4l2.500,-2.500l5,5", "M15.500,8.200a1.300,1.300 0 1 0 0.010,0z")
    val Camera = i("M4,8h3.500l1.500,-2.500h6l1.500,2.500H20v11H4z", "M12,10a3.300,3.300 0 1 0 0.010,0z")
    val Text = i("M5,7V5h14v2", "M12,5v14", "M9.500,19h5")
    val Crop = i("M7,3v14h14", "M3,7h14v14")
    val FlipH = i("M12,3v18", "M9,7L4,17h5z", "M15,7l5,10h-5z")
    val FlipV = i("M3,12h18", "M7,9L17,4v5z", "M7,15l10,5v-5z")
    val Rotate = i("M19,8a8,8 0 1 0 1,5", "M19.500,3.500V8H15")
    val Guide = i("M4,4h16v16H4z", "M4,9.300h16", "M4,14.700h16", "M9.300,4v16", "M14.700,4v16")
    val Gear = i("M10.236,5.640 L10.465,2.828 L13.535,2.828 L13.764,5.640 A6.600,6.600 0 0 1 15.250,6.256 L17.401,4.429 L19.571,6.599 L17.744,8.750 A6.600,6.600 0 0 1 18.360,10.236 L21.172,10.465 L21.172,13.535 L18.360,13.764 A6.600,6.600 0 0 1 17.744,15.250 L19.571,17.401 L17.401,19.571 L15.250,17.744 A6.600,6.600 0 0 1 13.764,18.360 L13.535,21.172 L10.465,21.172 L10.236,18.360 A6.600,6.600 0 0 1 8.750,17.744 L6.599,19.571 L4.429,17.401 L6.256,15.250 A6.600,6.600 0 0 1 5.640,13.764 L2.828,13.535 L2.828,10.465 L5.640,10.236 A6.600,6.600 0 0 1 6.256,8.750 L4.429,6.599 L6.599,4.429 L8.750,6.256 A6.600,6.600 0 0 1 10.236,5.640z", "M12,9.200a2.800,2.800 0 1 0 0.010,0z")
    val Book = i("M12,6.500C10,5 7.500,4.500 4,4.500v13c3.500,0 6,0.500 8,2c2,-1.500 4.500,-2 8,-2v-13c-3.500,0 -6,0.500 -8,2z", "M12,6.500v13")
    val Info = i("M12,3.500a8.500,8.500 0 1 0 0.010,0z", "M12,11v5.500", "M12,7.800v0.100")
    val Merge = i("M7,4v4c0,3 5,3 5,7v5", "M17,4v4c0,3 -5,3 -5,7", "M9,17.500l3,3l3,-3")
    val Lock = i("M6,11h12v9H6z", "M8.500,11V8a3.500,3.500 0 0 1 7,0v3")
    val Mask = i("M4,5h16v14H4z", "M12,8.500a3.500,3.500 0 1 0 0.010,0z")
    val Clip = i("M8,4v10a4,4 0 0 0 4,4h7", "M16,15l3,3l-3,3")
    val Pin = i("M12,14v6", "M8,4h8l-1,5l3,4H6l3,-4z")
    val Invert = i("M12,4a8,8 0 1 0 0.010,0z", "M12,4v16", "M12,8h5.500", "M12,12h8", "M12,16h5.500")
    val Bucket = i("M5,12l7,-7l7,7l-7,7z", "M9,8L7,4.500", "M20.500,16c-1,1.500 -1.500,2.200 -1.500,3a1.500,1.500 0 0 0 3,0c0,-0.800 -0.500,-1.500 -1.500,-3z")
    val Clear = i("M5,5h14v14H5z", "M9,9l6,6", "M15,9l-6,6")
    val Pencil = i("M4,20l1,-4L16,5l3,3L8,19z", "M14,7l3,3")
    val More = i("M6,12v0.100", "M12,12v0.100", "M18,12v0.100")
    val Fit = i("M4,9V4h5", "M20,9V4h-5", "M4,15v5h5", "M20,15v5h-5")
    val Find = i("M12,3L3,8l9,5l6,-3.300", "M3,13l7,3.900", "M13,13l3,8l1.700,-3.300L21,16z")
    val Link = i("M10,14a4,4 0 0 0 5.700,0l3,-3a4,4 0 0 0 -5.700,-5.700l-1,1", "M14,10a4,4 0 0 0 -5.700,0l-3,3a4,4 0 0 0 5.700,5.700l1,-1")
    val Ruler = i("M3,16L16,3l5,5L8,21z", "M7,12l2,2", "M10,9l3,3", "M13,6l2,2")
    val Cloud = i("M7,18.5a4.2,4.2 0 0,1 -.4,-8.4a5.6,5.6 0 0,1 10.8,-1.3a4.9,4.9 0 0,1 -.4,9.7z")
    val CloudOff = i("M7,18.5a4.2,4.2 0 0,1 -.4,-8.4a5.6,5.6 0 0,1 10.8,-1.3a4.9,4.9 0 0,1 -.4,9.7z", "M12,10.5v3.4", "M12,16.2v.1")
    val Sync = i("M4,12a8,8 0 0,1 13.8,-5.5L20,9", "M20,4.5V9h-4.5", "M20,12a8,8 0 0,1 -13.8,5.5L4,15", "M4,19.5V15h4.5")
    val Pinch = i("M8,16a2.6,2.6 0 1,0 .01,0", "M17,3a2.6,2.6 0 1,0 .01,0", "M13,13l4,-3", "M3,9V3h6", "M21,15v6h-6")
    val Frame = i("M4,10L14,4l6,10L10,20z", "M3,3h3", "M3,3v3", "M21,21h-3", "M21,21v-3")
    val Magnet = i("M5,5v7a7,7 0 0 0 14,0V5h-4v7a3,3 0 0 1 -6,0V5z", "M5,9h4", "M15,9h4")
    val Swap = i("M4,8H19", "M15.500,4.500L19,8L15.500,11.500", "M20,16H5", "M8.500,12.500L5,16L8.500,19.500")
    val Reset = i("M5,8a8,8 0 1 1 -1,5", "M4.500,3.500V8H9")
    val Grip = i("M8,8h8", "M8,12h8", "M8,16h8")
    val Down = i("M6,9.500l6,6l6,-6")
    val Up = i("M6,14.500l6,-6l6,6")
    val Folder = i("M3.500,7.500a1.500,1.500 0 0 1 1.500,-1.500h4l2,2.500h8a1.500,1.500 0 0 1 1.500,1.500v7.500a1.500,1.500 0 0 1 -1.500,1.500H5a1.500,1.500 0 0 1 -1.500,-1.500z")
    val Next = i("M9.500,6l6,6l-6,6")
    val Back = i("M14.500,6l-6,6l6,6")
    val Stack = i("M7,9h12v11H7z", "M5,16H4V5h12v1.500")
    val Pick = i("M4,5h5v5H4z", "M4,14h5v5H4z", "M13,7.500h7", "M13,16.500h7")
    val Stamp = i("M9,14c0,-3 -1.500,-4 -1.500,-6.500a4.500,4.500 0 0 1 9,0C16.500,10 15,11 15,14z", "M5.500,14h13v3.500h-13z", "M6.500,20.500h11")
    val Zoom = i("M12,9.500a2.500,2.500 0 1 0 0.010,0z", "M4,4l3.500,3.500", "M20,4l-3.500,3.500", "M4,20l3.500,-3.500", "M20,20l-3.500,-3.500")
    val Drop = i("M12,4c3.500,4 5.500,6.800 5.500,9.500a5.500,5.500 0 0 1 -11,0C6.500,10.800 8.500,8 12,4z")
    val Lean = i("M3,20h18", "M5,20L16,4", "M12,20a7,7 0 0 0 -3,-5.8")
    /** Un cursore spinto da una freccia: il valore dipende da altro. */
    val Drive = i("M3,17h18", "M9,14v6", "M9,3v7", "M6,7.5L9,10.5L12,7.5")
    /** Contagocce e pennellata. */
    val DropBrush = i("M12,4l4,4", "M14,6l-7.500,7.500l-2.500,3l3,-2.500L15.500,7.500", "M13,5l1.800,-1.800a1.700,1.700 0 0 1 2.400,2.400L15.400,7.400", "M4,20.500c4,-2.500 6,1.500 9,0s4,-1.500 7,-0.500")
    val Unselect = i("M12,5c4.600,0 7.500,2.800 7.500,7s-2.900,7 -7.500,7S4.500,16.200 4.500,12S7.400,5 12,5z", "M4,4l16,16")
    val Pills = i("M6.500,4.500h11a2.800,2.800 0 0 1 0,5.600h-11a2.800,2.800 0 0 1 0,-5.600z", "M12,14h5.500a2.800,2.800 0 0 1 0,5.600h-5.500", "M3.500,16.800h6.500", "M7.500,14.300l2.500,2.500l-2.500,2.500")
    /** Dimensione e opacità, quando non sono cursori. */
    val Width = i("M5,8.500a1,1 0 1 0 0.010,0z", "M15,5.500a5,5 0 1 0 0.010,0z")
    val Fade = i("M12,4a8,8 0 1 0 0.010,0z", "M12,4v16", "M15,7v0.100", "M15,12v0.100", "M15,17v0.100", "M18,9.500v0.100", "M18,14.500v0.100")
    /** Una pillola con i suoi comandi. */
    val Pill = i("M7.500,7.500h9a4.500,4.500 0 0 1 0,9h-9a4.500,4.500 0 0 1 0,-9z", "M8,12v0.100", "M12,12v0.100", "M16,12v0.100")
    val Curve = i("M4,20C12,20 12,4 20,4", "M4,4v16h16")
    val Quick = i("M12,9.500a2.500,2.500 0 1 0 0.010,0z", "M12,3v2.500", "M12,18.500V21", "M4.300,7.500l2.100,1.250", "M17.600,15.250l2.100,1.250", "M4.300,16.500l2.100,-1.250", "M17.600,8.750l2.100,-1.250")
    val Search = i("M10.500,5a5.500,5.500 0 1 0 0.010,0z", "M14.600,14.600L20,20")
    val Corner = i("M19,9L9,19", "M19,14l-5,5")
    val Cube = i("M12,3l8,4.500v9L12,21l-8,-4.500v-9z", "M4,7.500l8,4.500l8,-4.500", "M12,12v9")
    val Shine = i("M12,4a8,8 0 1 0 0.010,0z", "M8,9.500a5,5 0 0 1 3.500,-2.500", "M14.500,17a6,6 0 0 0 2.700,-3.500")
    val Ar = i("M4,8V4h4", "M20,8V4h-4", "M4,16v4h4", "M20,16v4h-4", "M12,7.500l4,2.250v4.500l-4,2.250l-4,-2.250v-4.500z", "M8,9.750l4,2.250l4,-2.250", "M12,12v4.500")
    val Light = i("M12,3.500a5.500,5.500 0 0 0 -3,10.100V16h6v-2.400a5.500,5.500 0 0 0 -3,-10.100z", "M9.500,18.500h5", "M10.500,21h3")
    val Play = i("M8,5.500l10.500,6.500l-10.500,6.500z")
    val Pause = i("M9,6v12", "M15,6v12")
    val Film = i("M4,5h16v14H4z", "M8,5v14", "M16,5v14", "M4,9.700h4", "M4,14.300h4", "M16,9.700h4", "M16,14.300h4")
    val Hand = i("M5,12h14", "M9,8l-4,4l4,4", "M15,8l4,4l-4,4")
}

/** Lo sfondo di un riquadro: toccarlo chiude. Il riquadro tiene per sé i suoi tocchi. */
@Composable
fun Modifier.tapOut(close: () -> Unit): Modifier { val f by rememberUpdatedState(close); return pointerInput(Unit) { detectTapGestures { f() } } }

/**
 * Un riquadro sopra uno sfondo scurito, che si apre e si chiude come i pannelli della tela. Si vede finché [item] non è nullo; mentre svanisce mostra ancora l'ultimo.
 * Il contenuto applica al riquadro il [Modifier] che riceve: è lui a crescere, non lo sfondo.
 */
@Composable
fun <T : Any> Popup(item: T?, align: Alignment = Alignment.Center, close: () -> Unit, content: @Composable (T, Modifier) -> Unit) { val last = remember { arrayOfNulls<Any>(1) }; if (item != null) last[0] = item; BackHandler(item != null, close)
    AnimatedVisibility(item != null, enter = fadeIn(), exit = fadeOut()) {
        @Suppress("UNCHECKED_CAST") Box(Modifier.fillMaxSize().background(Color(0x66000000)).tapOut(close).semantics { contentDescription = tr("Chiudi"); onClick { close(); true }; isTraversalGroup = true }.windowInsetsPadding(WindowInsets.safeDrawing).padding(14.dp), align) { content(last[0] as T, Modifier.animateEnterExit(scaleIn(initialScale = .95f), scaleOut(targetScale = .97f))) } }
}

fun Modifier.eatTouches() = pointerInput(Unit) { detectTapGestures { } }

@Composable
fun Modifier.pillSurface(shape: Shape = RoundedCornerShape(50)) = this.shadow(10.dp, shape, ambientColor = Color.Black, spotColor = Color.Black).clip(shape).background(skin.pill).border(if (skin.strong) 1.5.dp else 1.dp, skin.line, shape).eatTouches().hoverUi().semantics { isTraversalGroup = true }

@Composable
fun PillRow(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) = Row(modifier.pillSurface().padding(5.dp), Arrangement.spacedBy(2.dp), Alignment.CenterVertically, content = content)

@Composable
fun PillColumn(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) = Column(modifier.pillSurface().padding(5.dp), Arrangement.spacedBy(2.dp), Alignment.CenterHorizontally, content = content)

@Composable
fun PillButton(icon: ImageVector, label: String, active: Boolean = false, enabled: Boolean = true, size: Dp = 44.dp, tint: Color? = null, onLong: (() -> Unit)? = null, longLabel: String? = null, onClick: () -> Unit) {
    val s = skin; val bg by animateColorAsState(if (active) s.accent else Color.Transparent, label = "pill")
    Box(Modifier.size(size).hoverName(label, icon).clip(CircleShape).background(bg).combinedClickable(enabled = enabled, role = Role.Button, onLongClickLabel = longLabel, onLongClick = onLong, onClick = onClick).semantics { contentDescription = label; chosen(active) }, Alignment.Center) {
        Icon(icon, null, Modifier.size(size * .54f), tint = if (active) s.onAccent else (tint ?: s.text).copy(alpha = if (enabled) 1f else if (s.strong) .5f else .3f))
    }
}

/** Pannello a scomparsa accanto alle pillole. */
@Composable
fun PanelCard(modifier: Modifier = Modifier, title: String? = null, trailing: @Composable RowScope.() -> Unit = {}, handle: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) =
    Column(modifier.pillSurface(RoundedCornerShape(28.dp)).then(if (title != null) Modifier.semantics { paneTitle = title } else Modifier).padding(14.dp), Arrangement.spacedBy(10.dp)) {
        if (title != null) Row(handle.fillMaxWidth().heightIn(min = 36.dp).padding(start = 6.dp), verticalAlignment = Alignment.CenterVertically) { Text(title, Modifier.weight(1f).semantics { heading() }, fontSize = 19.sp, fontWeight = FontWeight.SemiBold); trailing() }
        content()
    }

@Composable
fun Chip(text: String, active: Boolean = false, icon: ImageVector? = null, danger: Boolean = false, enabled: Boolean = true, role: Role = Role.Button, onClick: () -> Unit) {
    val s = skin; val fg = if (active) s.onAccent else if (danger) s.danger else s.text
    Row(Modifier.height(tall(38.dp)).clip(CircleShape).background(if (active) s.accent else s.raised).then(if (s.strong) Modifier.border(if (active) 2.dp else 1.dp, if (active) s.text else s.line, CircleShape) else Modifier).clickable(enabled = enabled, role = role, onClick = onClick).semantics { if (role == Role.Button) chosen(active) else selected = active }.padding(horizontal = 14.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
        if (icon != null) Icon(icon, null, Modifier.size(18.dp), tint = fg.copy(alpha = if (enabled) 1f else .35f))
        Text(text, color = fg.copy(alpha = if (enabled) 1f else .35f), fontSize = 14.sp, maxLines = 1)
    }
}

@Composable
fun <T> Chips(items: List<T>, current: T, label: (T) -> String, modifier: Modifier = Modifier, onPick: (T) -> Unit) =
    Row(modifier.horizontalScroll(rememberScrollState()).selectableGroup(), Arrangement.spacedBy(6.dp)) { for (i in items) Chip(label(i), i == current, role = Role.RadioButton) { onPick(i) } }

@Composable
fun SwitchRow(text: String, on: Boolean, hint: String? = null, onChange: (Boolean) -> Unit) =
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).toggleable(on, role = Role.Switch, onValueChange = onChange).heightIn(min = 48.dp).padding(horizontal = 6.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { Text(text, fontSize = 15.sp); if (hint != null) Text(hint, fontSize = 12.sp, color = skin.dim) }
        Spacer(Modifier.width(8.dp)); Switch(on, null, colors = SwitchDefaults.colors(uncheckedBorderColor = if (skin.strong) skin.dim else skin.line, uncheckedTrackColor = skin.raised, uncheckedThumbColor = skin.dim))
    }

/** Cursore orizzontale a pillola: etichetta e valore stanno dentro. */
@Composable
fun PillSlider(label: String, value: Float, min: Float, max: Float, modifier: Modifier = Modifier, text: String = pretty(value, min, max), onDone: () -> Unit = {}, onChange: (Float) -> Unit) {
    val s = skin; val cb by rememberUpdatedState(onChange); val end by rememberUpdatedState(onDone); val v by rememberUpdatedState(value)
    Box(modifier.fillMaxWidth().height(tall(40.dp)).adjustable(label, text, value, min, max, onDone, onChange).clip(CircleShape).background(s.raised).then(if (s.strong) Modifier.border(1.dp, s.line, CircleShape) else Modifier).pointerInput(min, max) {
        awaitEachGesture {
            val d = awaitFirstDown(); val x0 = d.position.x; val v0 = v; var on = false
            // Trascinamento relativo: toccare non fa saltare il valore; allontanarsi in verticale lo rende più fine.
            while (true) {
                val e = awaitPointerEvent(); val c = e.changes.firstOrNull { it.id == d.id } ?: break
                if (!c.pressed) { if (!on && !c.isConsumed) cb((min + (max - min) * (c.position.x / size.width)).coerceIn(min, max)); if (on || !c.isConsumed) end(); break }
                if (!on && c.isConsumed) break
                if (!on && abs(c.position.x - x0) > viewConfiguration.touchSlop) on = true
                if (!on && abs(c.position.y - d.position.y) > viewConfiguration.touchSlop) break
                if (on) { cb((v0 + (c.position.x - x0) / size.width * (max - min)).coerceIn(min, max)); c.consume() }
            }
        }
    }) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(((value - min) / (max - min)).coerceIn(0f, 1f)).background(s.accent.copy(alpha = .38f)))
        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp).align(Alignment.Center), verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f), fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis); Text(text, fontSize = 13.sp, color = s.dim)
        }
    }
}

fun pretty(v: Float, min: Float, max: Float): String = if (max - min <= 6f) "${Math.round(v * 100)}%" else "${Math.round(v)}"

/** Cursore di una pillola, lungo [long]: in piedi sui lati, sdraiato con [flat]. Allontanandosi mentre si trascina il passo diventa più fine. [where] riceve il suo posto nella finestra. */
@Composable
fun SideSlider(label: String, value: Float, long: Dp, onDrag: (Boolean) -> Unit, marks: List<Float> = emptyList(), flat: Boolean = false, where: (androidx.compose.ui.geometry.Rect) -> Unit = {}, onChange: (Float) -> Unit) {
    val s = skin; val cb by rememberUpdatedState(onChange); val dr by rememberUpdatedState(onDrag); val v by rememberUpdatedState(value); val ms by rememberUpdatedState(marks); val put by rememberUpdatedState(where)
    Box(Modifier.size(if (flat) long else 44.dp, if (flat) 44.dp else long).onGloballyPositioned { put(it.boundsInRoot()) }.hoverName(label).adjustable(label, "${Math.round(value * 100)}%", value, 0f, 1f, {}, onChange).padding(if (flat) 7.dp else 4.dp).padding(horizontal = if (flat) 0.dp else 3.dp).clip(CircleShape).background(s.raised).then(if (s.strong) Modifier.border(1.dp, s.line, CircleShape) else Modifier).pointerInput(flat) {
        // Lungo il cursore, da zero in su, e di traverso.
        fun along(o: Offset) = if (flat) o.x else size.height - o.y
        fun across(o: Offset) = if (flat) o.y else o.x
        awaitEachGesture {
            val full = if (flat) size.width else size.height; val thick = if (flat) size.height else size.width
            val d = awaitFirstDown(); d.consume(); var y = along(d.position); var cur = v; dr(true); var moved = false
            while (true) {
                val c = awaitPointerEvent().changes.firstOrNull { it.id == d.id } ?: break; val at = along(c.position)
                // Un tocco vicino a una tacca ci porta il cursore.
                if (!c.pressed) { if (!moved) ms.minByOrNull { abs(it * full - at) }?.let { if (abs(it * full - at) < 14.dp.toPx()) cb(it) }; break }
                if (!moved && abs(at - along(d.position)) < 4.dp.toPx()) continue; moved = true
                val side = (abs(across(c.position) - across(d.position)) - thick).coerceAtLeast(0f); val fine = 1f / (1f + side / (28.dp.toPx()))
                cur = (cur + (at - y) / full * fine).coerceIn(0f, 1f); y = at; cb(cur); c.consume()
            }
            dr(false)
        }
    }, if (flat) Alignment.CenterStart else Alignment.BottomCenter) {
        fun upTo(f: Float) = if (flat) Modifier.fillMaxHeight().fillMaxWidth(f) else Modifier.fillMaxWidth().fillMaxHeight(f)
        val end = if (flat) Alignment.CenterEnd else Alignment.TopCenter
        Box(upTo(value.coerceIn(.02f, 1f)).background(s.accent.copy(alpha = .42f)))
        for (m in marks) Box(upTo(m.coerceIn(.02f, 1f))) { Box(Modifier.align(end).then(if (flat) Modifier.fillMaxHeight().width(2.dp) else Modifier.fillMaxWidth().height(2.dp)).background(s.accent)) }
        Box(upTo(value.coerceIn(.06f, 1f))) { Box(Modifier.align(end).padding(top = if (flat) 0.dp else 5.dp, end = if (flat) 5.dp else 0.dp).size(if (flat) 4.dp else 14.dp, if (flat) 14.dp else 4.dp).clip(CircleShape).background(s.text)) }
    }
}

@Composable
fun BoxScope.Toast(text: String?, bottom: Dp) {
    // La lettura dello schermo sente solo ciò che cambia: il posto dell'avviso c'è sempre, anche vuoto.
    Box(Modifier.align(Alignment.BottomCenter).padding(bottom = bottom, start = 24.dp, end = 24.dp).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite; if (text != null) contentDescription = text }) { if (text != null) Box(Modifier.pillSurface(RoundedCornerShape(24.dp)).padding(horizontal = 18.dp, vertical = 11.dp)) { Text(text, Modifier.clearAndSetSemantics { }, fontSize = 14.sp) } }
}

@Composable
fun Label(t: String) = Text(t, Modifier.padding(start = 6.dp, top = 4.dp).semantics { heading() }, fontSize = 13.sp, color = skin.dim, fontWeight = FontWeight.Medium)

@Composable
fun MenuRow(icon: ImageVector, text: String, hint: String? = null, danger: Boolean = false, onClick: () -> Unit) =
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 8.dp, vertical = 10.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(22.dp), tint = if (danger) skin.danger else skin.text)
        Column(Modifier.weight(1f)) { Text(text, fontSize = 15.sp, color = if (danger) skin.danger else skin.text); if (hint != null) Text(hint, fontSize = 12.sp, color = skin.dim) }
    }
