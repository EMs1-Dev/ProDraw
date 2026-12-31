package com.enricomika.prodraw.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.enricomika.prodraw.tr
import com.enricomika.prodraw.BuildConfig
import com.enricomika.prodraw.Editor
import com.enricomika.prodraw.WhatsNew
import androidx.compose.foundation.border
import com.enricomika.prodraw.R
import com.enricomika.prodraw.io.FingerMode

const val SOURCE = "https://github.com/EMs1-Dev/ProDraw"

@Composable
fun AppIcon(size: Dp) = Image(painterResource(R.drawable.app_icon), null, Modifier.size(size).clip(RoundedCornerShape(size * .24f)))

// ==== Primo avvio ====

@Composable
private fun Tip(icon: ImageVector, title: String, text: String) = Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(14.dp)) {
    Box(Modifier.size(42.dp).clip(RoundedCornerShape(14.dp)).background(skin.raised), Alignment.Center) { Icon(icon, null, Modifier.size(22.dp), tint = skin.accent) }
    Column(Modifier.weight(1f)) { Text(title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold); Text(text, fontSize = 13.sp, color = skin.dim, lineHeight = 18.sp) } }

/** Compare al primo avvio dopo l'installazione; si può rivedere dalle informazioni. */
@Composable
fun WelcomeScreen(ed: Editor) { val p = ed.prefs; BackHandler { ed.closeWelcome() }
    Box(Modifier.fillMaxSize().background(skin.bg).eatTouches().windowInsetsPadding(WindowInsets.safeDrawing).padding(16.dp), Alignment.Center) {
        Column(Modifier.widthIn(max = 560.dp).pillSurface(RoundedCornerShape(32.dp)).padding(22.dp), Arrangement.spacedBy(16.dp)) {
            Column(Modifier.weight(1f, false).verticalScroll(rememberScrollState()), Arrangement.spacedBy(16.dp)) {
                Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) { AppIcon(84.dp); Text(tr("Ti diamo il benvenuto in ProDraw"), fontSize = 23.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center); Text(tr("Disegno, pittura, animazione e modelli 3D, con tutti gli strumenti raccolti in poche pillole."), fontSize = 14.sp, color = skin.dim, textAlign = TextAlign.Center) }
                Tip(Icons.Pencil, tr("Penna e dita"), tr("La penna disegna con pressione e inclinazione. Dal suo primo tratto le dita servono solo per i gesti, così il palmo non lascia segni."))
                Tip(Icons.Hand, tr("I gesti da sapere"), tr("Due dita spostano, ingrandiscono e girano la tela. Un tocco con due dita annulla, con tre ripete."))
                Tip(Icons.Brush, tr("Pennelli"), tr("Tocca di nuovo uno strumento per scegliere il pennello. Puoi importare i tuoi file .abr, .brush e .brushset."))
                Tip(Icons.Cube, tr("Anche in 3D"), tr("Da Nuova tela parti da un solido; con Importa apri i tuoi modelli OBJ, GLB, STL e USDZ e li dipingi girandoli."))
                LangPicker(); Label(tr("Per cominciare")); Text(tr("Il dito disegna"), Modifier.padding(horizontal = 6.dp), fontSize = 14.sp); Chips(FingerMode.entries, p.finger, { it.label }) { ed.prefs = ed.prefs.copy(finger = it) }
                SwitchRow(tr("Barra laterale a destra"), p.sideRight, tr("Comoda se disegni con la sinistra")) { ed.prefs = ed.prefs.copy(sideRight = it) }
                SwitchRow(tr("Interfaccia chiara"), p.light) { ed.prefs = ed.prefs.copy(light = it) }
                Text(tr("Questa è la versione %1, ancora in prova: esporta una copia dei disegni a cui tieni.", BuildConfig.VERSION_NAME), Modifier.padding(horizontal = 6.dp), fontSize = 12.sp, color = skin.dim) }
            FlowRow(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp, Alignment.End), Arrangement.spacedBy(8.dp)) { Chip(tr("Accessibilità"), icon = Icons.Eye) { ed.closeWelcome(); ed.setup = Setup.ACCESS }; Chip(tr("Vedi tutti i gesti"), icon = Icons.Hand) { ed.closeWelcome(); ed.setup = Setup.HELP }; Chip(tr("Inizia a disegnare"), true, Icons.Check) { ed.closeWelcome() } } } }
}

/** Le novità, in basso sopra la galleria. */
@Composable
fun NewsBanner(ed: Editor) = Popup(Unit.takeIf { ed.news && !ed.welcome }, Alignment.BottomCenter, { ed.closeNews() }) { _, m ->
        Column(m.widthIn(max = 560.dp).pillSurface(RoundedCornerShape(28.dp)).padding(20.dp), Arrangement.spacedBy(12.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) { AppIcon(40.dp); Text(tr("Novità della versione %1", WhatsNew.VERSION), fontSize = 19.sp, fontWeight = FontWeight.Bold) }
            Column(Modifier.weight(1f, false).verticalScroll(rememberScrollState()), Arrangement.spacedBy(9.dp)) { Points(WhatsNew.news); if (WhatsNew.fixes.isNotEmpty()) { Text(tr("Problemi risolti"), Modifier.padding(top = 6.dp), fontSize = 15.sp, fontWeight = FontWeight.SemiBold); Points(WhatsNew.fixes) } }
            Box(Modifier.align(Alignment.End)) { Chip(tr("Ho capito"), true, Icons.Check) { ed.closeNews() } } } }
@Composable
private fun Points(l: List<String>) = l.forEach { Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { Text("•", color = skin.accent, fontWeight = FontWeight.Bold); Text(it, fontSize = 14.sp, lineHeight = 19.sp) } }

/** Cornice che appare quando si tengono dei file sopra l'app. */
@Composable
fun DropHere(ed: Editor) = Box(Modifier.fillMaxSize().padding(8.dp).border(3.dp, skin.accent, RoundedCornerShape(28.dp)), Alignment.Center) { Box(Modifier.pillSurface().padding(horizontal = 24.dp, vertical = 16.dp)) { Text(if (ed.openId == null) tr("Lascia qui per importare") else tr("Lascia qui per aggiungere al disegno")) } }

/** Dove mettere i file arrivati da un'altra app mentre si disegna. */
@Composable
fun ArrivedDialog(ed: Editor, l: List<android.net.Uri>) = androidx.compose.material3.AlertDialog({ ed.arrived = null }, { androidx.compose.material3.TextButton({ ed.arrived = null; ed.received(l) }) { Text(tr("Aggiungi qui")) } }, dismissButton = { androidx.compose.material3.TextButton({ ed.arrived = null; ed.apart(l) }) { Text(tr("Apri a parte")) } },
    title = { Text(if (l.size == 1) tr("È arrivato un file") else tr("Sono arrivati %1 file", l.size)) }, text = { Text(tr("Vuoi aggiungerlo a “%1” o aprirlo come disegno nuovo? Il disegno aperto viene comunque salvato.", ed.title).let { if (l.size == 1) it else it.replace(tr("aggiungerlo"), tr("aggiungerli")).replace(tr("aprirlo come disegno nuovo"), tr("aprirli come disegni nuovi")) }) })

// ==== Impostazioni dalla galleria ====

/** Solo ciò che non dipende da una tela aperta. */
enum class Setup(val raw: String) { PREFS("Preferenze"), CLOUD("Cloud"), ACCESS("Accessibilità"), HELP("Gesti"), KEYS("Tastiera"), INFO("Informazioni");
    val label get() = tr(raw) }

@Composable
fun SetupScreen(ed: Editor) = Popup(ed.setup, close = { ed.setup = null }) { tab, m ->
        PanelCard(m.widthIn(max = 520.dp).fillMaxHeight(.94f), tr("Impostazioni"), trailing = { PillButton(Icons.Close, tr("Chiudi le impostazioni"), size = 38.dp) { ed.setup = null } }) {
            Chips(Setup.entries, tab, { it.label }) { ed.setup = it }
            androidx.compose.runtime.key(tab) { Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())) { when (tab) { Setup.PREFS -> PrefsTab(ed); Setup.CLOUD -> CloudTab(ed); Setup.ACCESS -> AccessTab(ed); Setup.HELP -> GesturesTab(ed); Setup.KEYS -> KeysTab(); Setup.INFO -> InfoTab(ed) } } } } }

@Composable
private fun InfoTab(ed: Editor) = Column(Modifier.padding(6.dp), Arrangement.spacedBy(14.dp)) { val uri = LocalUriHandler.current; fun open(u: String) { runCatching { uri.openUri(u) }.onFailure { ed.message = tr("Nessuna app può aprire il collegamento") } }
    Row(Modifier.padding(top = 6.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) { AppIcon(72.dp); Column { Text("ProDraw", fontSize = 21.sp, fontWeight = FontWeight.Bold); Text(tr("Versione %1", BuildConfig.VERSION_NAME), fontSize = 14.sp, color = skin.dim) } }
    Text(tr("App per disegnare, dipingere, animare e colorare modelli 3D. I disegni restano sul dispositivo, a meno che tu non scelga un tuo server dove copiarli: niente account, pubblicità o statistiche."), fontSize = 14.sp)
    Text(tr("Software libero con licenza GNU GPL 3.0, senza alcuna garanzia.\n© 2026 EMs1-Dev"), fontSize = 13.sp, color = skin.dim)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { Chip(tr("Codice sorgente"), icon = Icons.Share) { open(SOURCE) }; Chip(tr("Licenza"), icon = Icons.Info) { open("$SOURCE/blob/main/LICENSE") }; Chip(tr("Segnala un problema"), icon = Icons.Pencil) { open("$SOURCE/issues") }; Chip(tr("Novità"), icon = Icons.Shine) { ed.setup = null; ed.news = true }; Chip(tr("Rivedi il benvenuto"), icon = Icons.Reset) { ed.setup = null; ed.welcome = true } }
    Label(tr("Componenti di altri"))
    Text(tr("AndroidX, Jetpack Compose e OkHttp, con licenza Apache 2.0. Profilo di stampa CGATS001, rilasciato senza vincoli."), Modifier.padding(horizontal = 6.dp), fontSize = 13.sp, color = skin.dim)
    Text(tr("La realtà aumentata funziona con Google Play Services per AR (ARCore), forniti da Google LLC e regolati dalle sue norme sulla privacy. Si attivano solo quando la apri."), Modifier.padding(horizontal = 6.dp), fontSize = 13.sp, color = skin.dim)
    Chip(tr("Norme sulla privacy di Google")) { open("https://policies.google.com/privacy") }
}
