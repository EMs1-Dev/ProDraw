package com.enricomika.prodraw.ui

import com.enricomika.prodraw.trc
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.enricomika.prodraw.tr
import com.enricomika.prodraw.Editor
import com.enricomika.prodraw.io.Cloud
import com.enricomika.prodraw.io.CloudAccount
import com.enricomika.prodraw.io.CloudSync
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import okhttp3.HttpUrl

/** Nella galleria, solo se c'è un cloud: dice com'è andata e porta alle sue impostazioni. */
@Composable
fun CloudButton(ed: Editor) { val a by ed.cloud.account.collectAsStateWithLifecycle(); val s by ed.cloud.state.collectAsStateWithLifecycle(); if (a == null) return
    PillButton(if (s.running) Icons.Sync else if (s.error != null) Icons.CloudOff else Icons.Cloud, if (s.running) tr("Cloud: sincronizzo") else if (s.error != null) tr("Cloud: c'è un problema") else tr("Cloud"), s.error != null && !s.running) { ed.setup = Setup.CLOUD } }

@Composable
fun CloudTab(ed: Editor) = Column(Modifier.padding(6.dp), Arrangement.spacedBy(12.dp)) { val a by ed.cloud.account.collectAsStateWithLifecycle(); a.let { if (it == null) Join(ed) else Joined(ed, it) } }

@Composable private fun Note(t: String) = Text(t, Modifier.padding(horizontal = 6.dp), fontSize = 12.sp, color = skin.dim)

@Composable
private fun Join(ed: Editor) { val go = rememberCoroutineScope(); val uri = LocalUriHandler.current; val ctx = LocalContext.current
    var address by rememberSaveable { mutableStateOf("") }; var user by rememberSaveable { mutableStateOf("") }; var pass by remember { mutableStateOf("") }; var folder by rememberSaveable { mutableStateOf("ProDraw") }; var other by rememberSaveable { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }; var job by remember { mutableStateOf<Job?>(null) }; var waiting by remember { mutableStateOf(false) }; var plain by remember { mutableStateOf<(() -> Unit)?>(null) }; var after by remember { mutableStateOf<(() -> Unit)?>(null) }
    val may = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> val f = after; after = null; if (ok) f?.invoke() else error = tr("Senza il permesso per la rete locale non si può raggiungere un server di casa") }
    fun start(u: HttpUrl, f: suspend () -> Unit) { fun run() { error = null; job = go.launch { try { f() } catch (x: kotlinx.coroutines.CancellationException) { throw x } catch (x: Exception) { error = Cloud.say(x).replaceFirstChar { it.uppercase() } } finally { job = null; waiting = false } } }
        fun near() { go.launch { if (Build.VERSION.SDK_INT >= 37 && Cloud.nearby(u) && ctx.checkSelfPermission(Manifest.permission.ACCESS_LOCAL_NETWORK) != PackageManager.PERMISSION_GRANTED) { after = ::run; may.launch(Manifest.permission.ACCESS_LOCAL_NETWORK) } else run() } }
        if (u.isHttps) near() else plain = ::near }
    fun url(): HttpUrl? = Cloud.address(address).also { if (it == null) error = tr("Scrivi l'indirizzo del server, per esempio cloud.esempio.it") }

    Text(tr("Una copia dei disegni sul tuo server, e gli stessi disegni su tutti i tuoi dispositivi. Funziona con Nextcloud e con qualunque spazio WebDAV."), Modifier.padding(horizontal = 6.dp), fontSize = 14.sp)
    OutlinedTextField(address, { address = it.take(400); error = null }, Modifier.fillMaxWidth(), label = { Text(if (other) tr("Indirizzo WebDAV") else tr("Indirizzo del server")) }, singleLine = true, shape = CircleShape, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false))
    if (other) { OutlinedTextField(user, { user = it.take(200); error = null }, Modifier.fillMaxWidth(), label = { Text(tr("Nome utente")) }, singleLine = true, shape = CircleShape, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, autoCorrectEnabled = false))
        OutlinedTextField(pass, { pass = it.take(400); error = null }, Modifier.fillMaxWidth(), label = { Text(tr("Password")) }, singleLine = true, shape = CircleShape, visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false))
        OutlinedTextField(folder, { folder = it.take(200) }, Modifier.fillMaxWidth(), label = { Text(tr("Cartella")) }, singleLine = true, shape = CircleShape) }
    val busy = job != null
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (busy) Chip(trc("finestra", "Annulla"), icon = Icons.Close) { job?.cancel(); job = null; waiting = false }
        else if (other) Chip(tr("Collega"), true, Icons.Check, enabled = address.isNotBlank() && user.isNotBlank()) { url()?.let { u -> start(u) { ed.cloud.connect(CloudAccount(u.toString(), user.trim(), pass, tidy(folder))) } } }
        else Chip(tr("Accedi con Nextcloud"), true, Icons.Cloud, enabled = address.isNotBlank()) { url()?.let { u -> val r = Cloud.root(u); start(r) { val k = ed.cloud.knock(r); waiting = true; runCatching { uri.openUri(k.page) }.onFailure { error(tr("nessuna app può aprire la pagina di accesso")) }; ed.cloud.connect(ed.cloud.answer(k, r)) } } }
        if (!busy) Chip(if (other) tr("Ho un Nextcloud") else tr("Un altro server WebDAV"), icon = if (other) Icons.Cloud else Icons.Folder) { other = !other; error = null } }
    if (busy) { LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 6.dp)); if (waiting) Note(tr("Nel browser entra nel tuo account e consenti l'accesso a ProDraw, poi torna qui.")) }
    error?.let { Text(it, Modifier.padding(horizontal = 6.dp), fontSize = 13.sp, color = skin.danger) }
    Note(if (other) tr("L'indirizzo è quello che il tuo servizio indica per WebDAV. Se permette password per le singole app, usane una.") else tr("Si apre il browser per entrare: ProDraw riceve una password tutta sua, che puoi togliere quando vuoi dalle impostazioni di Nextcloud."))
    Note(tr("I disegni vanno solo al server che scegli. Non sono cifrati: può leggerli chi lo gestisce."))
    plain?.let { f -> AlertDialog({ plain = null }, { TextButton({ plain = null; f() }) { Text(tr("Collega lo stesso")) } }, dismissButton = { TextButton({ plain = null }) { Text(trc("finestra", "Annulla")) } }, title = { Text(tr("Connessione non cifrata")) }, text = { Text(tr("Con un indirizzo http:// password e disegni viaggiano in chiaro: chi è sulla stessa rete può leggerli. Va bene solo per un server nella tua rete di casa.")) }) }
}
private fun tidy(f: String) = f.split('/').map { it.trim() }.filter { it.isNotEmpty() && it != "." && it != ".." }.joinToString("/").ifEmpty { "ProDraw" }

@Composable
private fun Joined(ed: Editor, a: CloudAccount) { val s by ed.cloud.state.collectAsStateWithLifecycle(); val go = rememberCoroutineScope(); var leave by remember { mutableStateOf(false) }
    var list by remember { mutableStateOf<List<CloudSync.Card>?>(null) }; var looking by remember { mutableStateOf(false) }; var trouble by remember { mutableStateOf<String?>(null) }
    Row(Modifier.padding(horizontal = 6.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) { Icon(Icons.Cloud, null, Modifier.size(34.dp), tint = skin.accent); Column(Modifier.weight(1f)) { Text(a.host, fontSize = 16.sp); Text("${a.user} · ${a.folder}", fontSize = 13.sp, color = skin.dim) } }
    if (s.running) { LinearProgressIndicator({ s.part }, Modifier.fillMaxWidth().padding(horizontal = 6.dp)); Note(if (s.name.isEmpty()) tr("Confronto i disegni…") else if (s.up) tr("Mando “%1”", s.name) else tr("Scarico “%1”", s.name)) }
    else Text(s.error?.let { tr("Non riuscito: %1", it) } ?: if (s.last == 0L) tr("Non ancora sincronizzato") else tr("Tutto a posto, %1", ago(s.last)), Modifier.padding(horizontal = 6.dp), fontSize = 13.sp, color = if (s.error != null) skin.danger else skin.dim)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { Chip(tr("Sincronizza ora"), true, Icons.Sync, enabled = !s.running) { ed.cloud.now() }; Chip(tr("Scollega"), icon = Icons.Close) { leave = true } }
    Label(tr("Cosa fare")); Chips(listOf(true, false), a.twoWay, { if (it) tr("Sincronizza") else tr("Solo copia") }) { on -> ed.cloud.change { it.copy(twoWay = on) } }
    Note(if (a.twoWay) tr("I disegni sono gli stessi su tutti i dispositivi collegati, anche quando ne elimini uno: sul server resta recuperabile per 30 giorni. Se lo stesso disegno cambia in due posti si tengono entrambe le versioni.") else tr("I disegni vanno solo da qui al server. Ciò che elimini qui resta là, e niente viene scaricato se non lo chiedi."))
    SwitchRow(tr("Da solo"), a.auto, tr("Quando chiudi un disegno, quando apri l'app e quando la lasci")) { on -> ed.cloud.change { it.copy(auto = on) } }
    if (a.auto) SwitchRow(tr("Solo con reti senza limiti"), a.wifi, tr("Di solito il Wi-Fi: non consuma i dati del telefono")) { on -> ed.cloud.change { it.copy(wifi = on) } }
    Label(tr("Sul server e non qui"))
    fun look() { looking = true; trouble = null; go.launch { runCatching { ed.cloud.missing() }.onSuccess { list = it }.onFailure { trouble = Cloud.say(it).replaceFirstChar { c -> c.uppercase() } }; looking = false } }
    if (looking) LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 6.dp)) else Chip(if (list == null) tr("Cerca") else tr("Aggiorna l'elenco"), icon = Icons.Find) { look() }
    trouble?.let { Text(it, Modifier.padding(horizontal = 6.dp), fontSize = 13.sp, color = skin.danger) }
    list?.let { l -> if (l.isEmpty()) Note(tr("Qui ci sono tutti i disegni del server.")) else for (c in l.take(200)) Row(Modifier.padding(horizontal = 6.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Text(c.name, fontSize = 15.sp, maxLines = 1); Text((if (c.deleted != 0L) tr("Eliminato %1", ago(c.deleted)) else tr("Modificato %1", ago(c.modified))) + " · ${c.device}", fontSize = 12.sp, color = skin.dim) }
        PillButton(Icons.Save, tr("Riprendi %1", c.name), size = 42.dp, enabled = !s.running && !looking) { looking = true; trouble = null; go.launch { runCatching { ed.cloud.restore(c.id) }.onSuccess { list = list?.filter { o -> o.id != c.id }; ed.message = tr("“%1” è di nuovo nella galleria", c.name) }.onFailure { trouble = Cloud.say(it).replaceFirstChar { x -> x.uppercase() } }; looking = false } } } }
    Note(tr("Pennelli, tavolozze e impostazioni restano su questo dispositivo."))
    if (leave) AlertDialog({ leave = false }, { TextButton({ leave = false; ed.cloud.disconnect() }) { Text(tr("Scollega")) } }, dismissButton = { TextButton({ leave = false }) { Text(trc("finestra", "Annulla")) } }, title = { Text(tr("Scollegare il cloud?")) }, text = { Text(tr("I disegni restano sia qui sia sul server, ma non si aggiornano più.")) })
}
