package com.enricomika.prodraw.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.enricomika.prodraw.Editor
import com.enricomika.prodraw.Lang
import com.enricomika.prodraw.io.Version
import com.enricomika.prodraw.tr
import java.text.DateFormat
import java.util.Date
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private fun moment(t: Long) = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, Lang.locale).format(Date(t))

/** I momenti del disegno messi da parte: un tocco ne apre i comandi. */
@Composable
fun VersionsPanel(ed: Editor, modifier: Modifier) { LaunchedEffect(ed.openId) { ed.readVersions() }; val l = ed.versions; var make by remember { mutableStateOf(false) }; var open by remember { mutableStateOf<String?>(null) }; var rename by remember { mutableStateOf<Version?>(null) }; var drop by remember { mutableStateOf<Version?>(null) }
    PanelCard(modifier, tr("Versioni del disegno"), trailing = { PillButton(Icons.Plus, tr("Salva questa versione"), size = 38.dp) { make = true } }) {
        if (l.isEmpty()) Text(tr("Tocca + per mettere da parte il disegno com'è adesso, per esempio “prima del colore”. Poi continui, e quando vuoi confronti i due momenti, torni indietro o apri quella versione come disegno a parte."), Modifier.padding(8.dp), fontSize = 13.sp, color = skin.dim)
        Column(Modifier.weight(1f, false).verticalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp)) { for (v in l) { val on = open == v.id
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(skin.raised)) {
                Row(Modifier.fillMaxWidth().clickable(onClickLabel = if (on) tr("Nascondi i comandi") else tr("Mostra i comandi"), role = Role.Button) { open = if (on) null else v.id }.padding(8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                    Thumb(v, 52.dp); Column(Modifier.weight(1f)) { Text(v.name, fontSize = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis); Text(moment(v.at), fontSize = 12.sp, color = skin.dim) }; Icon(if (on) Icons.Up else Icons.Down, null, Modifier.size(20.dp), tint = skin.dim) }
                if (on) Column(Modifier.padding(start = 6.dp, end = 6.dp, bottom = 6.dp)) {
                    MenuRow(Icons.Swap, tr("Confronta con adesso"), tr("Le due immagini una sull'altra, con un cursore in mezzo")) { ed.startCompare(v) }
                    MenuRow(Icons.Reset, tr("Torna a questa versione"), tr("Quello che c'è adesso resta tra le versioni")) { ed.returnTo(v) }
                    MenuRow(Icons.Copy, tr("Apri come disegno a parte"), tr("Questo resta com'è")) { ed.splitVersion(v) }
                    MenuRow(Icons.Pencil, tr("Rinomina")) { rename = v }
                    MenuRow(Icons.Trash, tr("Elimina"), danger = true) { drop = v } } } } }
        if (l.isNotEmpty()) Text(tr("I livelli rimasti uguali non occupano altro spazio. Le versioni stanno nel disegno, e lo seguono nel cloud."), Modifier.padding(horizontal = 6.dp), fontSize = 12.sp, color = skin.dim)
    }
    if (make) NameDialog(tr("Nome della versione"), tr("Versione %1", l.size + 1), { make = false }) { ed.keepVersion(it) }
    rename?.let { v -> NameDialog(tr("Nome della versione"), v.name, { rename = null }) { ed.nameVersion(v, it) } }
    drop?.let { v -> Sure(tr("Eliminare “%1”?", v.name), tr("Il disegno di adesso non cambia. La versione non si potrà recuperare."), tr("Elimina"), { drop = null }) { ed.dropVersion(v) } }
}

@Composable
private fun Thumb(v: Version, side: Dp) { val b by produceState<ImageBitmap?>(null, v.thumb.path) { value = withContext(Dispatchers.IO) { runCatching { BitmapFactory.decodeFile(v.thumb.path, BitmapFactory.Options().apply { inSampleSize = 3 })?.asImageBitmap() }.getOrNull() } }
    Box(Modifier.size(side).clip(RoundedCornerShape(12.dp)).background(skin.line), Alignment.Center) { b?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) } } }

/** La linea fra le due versioni. Non prende tocchi: si sposta trascinando dovunque sulla tela. */
@Composable
fun CompareLine(ed: Editor) { val v = ed.comparing ?: return
    BoxWithConstraints(Modifier.fillMaxSize()) { val w = constraints.maxWidth; val x = (ed.split * w).roundToInt()
        Box(Modifier.offset { IntOffset(x - 22.dp.roundToPx(), 0) }.width(44.dp).fillMaxHeight().semantics { contentDescription = tr("Cursore del confronto"); stateDescription = tr("%1% di “%2”", (ed.split * 100).roundToInt(), v.name); progressBarRangeInfo = ProgressBarRangeInfo(ed.split, 0f..1f); setProgress { ed.splitAt(it); true } }, Alignment.Center) {
            Box(Modifier.width(4.dp).fillMaxHeight().background(Color.Black.copy(alpha = .35f))); Box(Modifier.width(2.dp).fillMaxHeight().background(Color.White))
            Box(Modifier.size(40.dp).clip(CircleShape).background(skin.accent).border(2.dp, Color.White, CircleShape), Alignment.Center) { Icon(Icons.Swap, null, Modifier.size(22.dp), tint = skin.onAccent) } }
        Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(top = 76.dp)) {
            Tag(v.name, Modifier.align(Alignment.TopStart).offset { IntOffset(x - w, 0) }.fillMaxWidth(), Alignment.TopEnd); Tag(tr("Adesso"), Modifier.align(Alignment.TopStart).offset { IntOffset(x, 0) }.fillMaxWidth(), Alignment.TopStart) } } }

@Composable
private fun Tag(t: String, m: Modifier, at: Alignment) = Box(m.padding(horizontal = 10.dp), at) { PillRow { Text(t, Modifier.padding(horizontal = 12.dp, vertical = 5.dp).widthIn(max = 180.dp), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) } }

@Composable
fun CompareBar(ed: Editor) { val v = ed.comparing ?: return; PillRow { PillButton(Icons.Close, tr("Chiudi il confronto"), size = 38.dp) { ed.endCompare() }; Chip(tr("Torna a “%1”", if (v.name.length > 22) v.name.take(21) + "…" else v.name), icon = Icons.Reset) { ed.returnTo(v) } } }
