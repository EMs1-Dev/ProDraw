package com.enricomika.prodraw.io

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.enricomika.prodraw.tr
import com.enricomika.prodraw.App
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.UnknownHostException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import org.json.JSONObject

/** Il server a cui si è collegati. [url] è la radice WebDAV; [server] c'è solo per Nextcloud, dove la password è di quest'app e si può revocare. */
data class CloudAccount(val url: String, val user: String, val pass: String, val folder: String = "ProDraw", val server: String = "", /** Anche dal server al dispositivo; altrimenti è solo una copia. */ val twoWay: Boolean = true, val auto: Boolean = true, val wifi: Boolean = true) {
    val host get() = url.toHttpUrlOrNull()?.host ?: url
}

/** [part]: a che punto è il disegno [name], in su o in giù. [last]: quando è finito l'ultimo giro riuscito, 0 se mai. */
data class CloudState(val running: Boolean = false, val name: String = "", val up: Boolean = true, val part: Float = 0f, val last: Long = 0, val error: String? = null, /** Cresce ogni volta che dal server è cambiato qualcosa qui. */ val changes: Int = 0)

/** Collegamento a un cloud: account, quando sincronizzare e a che punto si è. */
class Cloud(private val app: App) {
    // Fuori dai backup di Android: ritrovare su un altro dispositivo la memoria di cosa c'era, senza i disegni, li farebbe credere eliminati.
    private val file = File(app.noBackupFilesDir, "cloud.json"); private val memory = File(app.noBackupFilesDir, "cloud-visti.json")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO); private val lock = Mutex(); @Volatile private var pending = false
    private val _state = MutableStateFlow(CloudState()); val state: StateFlow<CloudState> = _state
    private val _account = MutableStateFlow(load()); val account: StateFlow<CloudAccount?> = _account

    private fun load(): CloudAccount? = runCatching { val j = JSONObject(file.readText()); _state.value = CloudState(last = j.optLong("last"), error = j.optString("error").ifEmpty { null }); CloudAccount(j.getString("url"), j.getString("user"), open(j.getString("pass")), j.getString("folder"), j.optString("server"), j.getBoolean("twoWay"), j.getBoolean("auto"), j.getBoolean("wifi")) }.getOrNull()
    @Synchronized private fun store(a: CloudAccount?) { if (a == null) { file.delete(); return }; val s = _state.value
        val t = File(file.path + ".tmp"); t.writeText(JSONObject().put("url", a.url).put("user", a.user).put("pass", seal(a.pass)).put("folder", a.folder).put("server", a.server).put("twoWay", a.twoWay).put("auto", a.auto).put("wifi", a.wifi).put("last", s.last).put("error", s.error ?: "").toString()); t.renameTo(file) }

    /** Cambia le scelte, non il server. */
    fun change(f: (CloudAccount) -> CloudAccount) { val a = f(_account.value ?: return); _account.value = a; store(a); if (a.auto) soon() else app.getSystemService(JobScheduler::class.java).cancel(JOB) }

    /** Prova l'accesso e, se va, lo tiene. */
    suspend fun connect(a: CloudAccount) = withContext(Dispatchers.IO) { val d = dav(a); if (d.stat("", true) == null) throw DavError(404, "PROPFIND"); d.mkdirs(a.folder)
        memory.delete(); _state.value = CloudState(); _account.value = a; store(a); now() }
    /** I disegni restano dove sono, qui e sul server. */
    fun disconnect() { val a = _account.value ?: return; app.getSystemService(JobScheduler::class.java).cancel(JOB); job?.cancel(); _account.value = null; store(null); memory.delete(); _state.value = CloudState(changes = _state.value.changes)
        // La password creata per quest'app non serve più.
        if (a.server.isNotEmpty()) scope.launch { runCatching { Dav.http.newCall(Request.Builder().url(a.server.trimEnd('/') + "/ocs/v2.php/core/apppassword").delete().header("OCS-APIRequest", "true").header("User-Agent", Dav.AGENT).header("Authorization", okhttp3.Credentials.basic(a.user, a.pass, Charsets.UTF_8)).build()).execute().close() } } }

    private fun dav(a: CloudAccount) = Dav(a.url.toHttpUrlOrNull() ?: throw IOException("indirizzo"), a.user, a.pass)
    private fun sync(a: CloudAccount, alive: () -> Boolean) = CloudSync(dav(a), a.folder, app.store, memory, device(), a.twoWay, alive = alive) { s -> _state.value = _state.value.copy(name = s.name, up = s.up, part = s.part) }
    private fun device(): String = runCatching { android.provider.Settings.Global.getString(app.contentResolver, "device_name") }.getOrNull()?.takeIf { it.isNotBlank() } ?: Build.MODEL

    private var job: Job? = null
    /** Subito, mentre l'app è aperta. Se è già in corso, un altro giro alla fine. */
    fun now() { pending = true; if (job?.isActive != true) job = scope.launch { pass { isActive } } }

    /** Tutti i giri che servono. Vero se è andato bene. */
    private suspend fun pass(alive: () -> Boolean): Boolean { lock.lock()
        try { var tries = 0; var good = true
            while (pending && tries++ < 5 && alive()) { pending = false; val a = _account.value ?: return true; _state.value = _state.value.copy(running = true, name = "", part = 0f)
                val r = runCatching { sync(a, alive).run() }; val rep = r.getOrNull(); val x = r.exceptionOrNull() ?: rep?.failed?.values?.firstOrNull(); if (_account.value?.url != a.url) return true
                if (x is CloudSync.Cancelled || x is kotlinx.coroutines.CancellationException) { _state.value = _state.value.copy(running = false); return false }
                good = x == null; val s = _state.value; _state.value = s.copy(last = if (r.isSuccess) System.currentTimeMillis() else s.last, error = x?.let { say(it, rep?.failed?.keys?.firstOrNull()) }, changes = s.changes + if (rep != null && rep.down + rep.gone + rep.twins > 0) 1 else 0)
                if (rep?.again == true && tries < 4) { pending = true; delay(2500) } }
            return good }
        finally { _state.value = _state.value.copy(running = false); _account.value?.let(::store); lock.unlock() } }

    /** I disegni che sono sul server e non qui. */
    suspend fun missing(): List<CloudSync.Card> = withContext(Dispatchers.IO) { val a = _account.value ?: return@withContext emptyList(); lock.lock(); try { sync(a) { true }.missing() } finally { lock.unlock() } }
    suspend fun restore(id: String) = withContext(Dispatchers.IO) { val a = _account.value ?: return@withContext; lock.lock(); try { _state.value = _state.value.copy(running = true, name = ""); sync(a) { true }.restore(id); val s = _state.value; _state.value = s.copy(changes = s.changes + 1) } finally { _state.value = _state.value.copy(running = false); lock.unlock() } }

    /** Fra poco, anche se intanto l'app viene chiusa: ci pensa Android quando c'è la rete adatta. */
    fun soon() { val a = _account.value ?: return; if (!a.auto) return; pending = true; if (_state.value.running) return
        val j = JobInfo.Builder(JOB, ComponentName(app, CloudJob::class.java)).setRequiredNetworkType(if (a.wifi) JobInfo.NETWORK_TYPE_UNMETERED else JobInfo.NETWORK_TYPE_ANY).setMinimumLatency(4000).setBackoffCriteria(60_000, JobInfo.BACKOFF_POLICY_EXPONENTIAL).build()
        runCatching { app.getSystemService(JobScheduler::class.java).schedule(j) } }
    /** Aprendo l'app: subito se la rete va bene, per trovare i disegni già aggiornati. */
    fun wake() { val a = _account.value ?: return; if (!a.auto) return; val c = app.getSystemService(ConnectivityManager::class.java); val n = c.getNetworkCapabilities(c.activeNetwork)
        if (n != null && (!a.wifi || n.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED))) now() else soon() }

    internal fun work(done: (Boolean) -> Unit): Job = scope.launch { pending = true; done(!pass { isActive }) }

    // ---- accesso a Nextcloud ----
    /** Il codice da far approvare nel browser: [page] è la pagina, [poll] dove chiedere se è fatta. */
    class Knock(val page: String, val poll: String, val token: String)
    suspend fun knock(server: HttpUrl): Knock = withContext(Dispatchers.IO) {
        Dav.http.newCall(Request.Builder().url(server.newBuilder().addPathSegments("index.php/login/v2").build()).post(FormBody.Builder().build()).header("User-Agent", Dav.AGENT).build()).execute().use { r -> if (!r.isSuccessful) throw DavError(r.code, "login"); val j = runCatching { JSONObject(r.body.string()) }.getOrElse { throw DavError(404, "login") }; val p = j.getJSONObject("poll"); Knock(safe(j.getString("login"), server), safe(p.getString("endpoint"), server), p.getString("token")) } }
    /** Aspetta che si dica di sì nel browser: al massimo venti minuti, quanto vale il codice. */
    suspend fun answer(k: Knock, server: HttpUrl): CloudAccount = withContext(Dispatchers.IO) { val end = System.currentTimeMillis() + 20 * 60_000
        while (System.currentTimeMillis() < end) { delay(2000)
            // Mentre si è nel browser la rete può andare e venire.
            val j = try { Dav.http.newCall(Request.Builder().url(k.poll).post(FormBody.Builder().add("token", k.token).build()).header("User-Agent", Dav.AGENT).build()).execute().use { r -> if (r.isSuccessful) JSONObject(r.body.string()) else null } } catch (x: IOException) { null } ?: continue
            val s = safe(j.getString("server"), server).trimEnd('/'); val user = j.getString("loginName"); val pass = j.getString("appPassword"); return@withContext CloudAccount(s + "/remote.php/dav/files/" + home(s, user, pass) + "/", user, pass, server = s) }
        throw IOException(tr("tempo scaduto")) }
    /** Il nome con cui si entra può essere un indirizzo di posta: le cartelle stanno sotto l'identificativo dell'utente. */
    private fun home(server: String, user: String, pass: String): String = Dav.http.newCall(Request.Builder().url("$server/ocs/v2.php/cloud/user?format=json").header("OCS-APIRequest", "true").header("User-Agent", Dav.AGENT).header("Authorization", okhttp3.Credentials.basic(user, pass, Charsets.UTF_8)).build()).execute().use { r -> val id = runCatching { JSONObject(r.body.string()).getJSONObject("ocs").getJSONObject("data").getString("id") }.getOrDefault(user); android.net.Uri.encode(id) }

    companion object {
        const val JOB = 19
        /** Dietro un proxy il server a volte si crede in chiaro: se noi ci siamo arrivati cifrati, si resta cifrati. */
        private fun safe(u: String, from: HttpUrl) = if (from.isHttps && u.startsWith("http://")) "https://" + u.drop(7) else u.also { require(it.startsWith("https://") || it.startsWith("http://") && !from.isHttps) }

        /** Da ciò che si è scritto all'indirizzo: senza schema è https. Nullo se non è un indirizzo. */
        fun address(t: String): HttpUrl? { val s = t.trim(); if (s.isEmpty() || s.any { it.isWhitespace() }) return null; val u = (if ("://" in s) s else "https://$s").toHttpUrlOrNull() ?: return null; return u.newBuilder().username("").password("").query(null).fragment(null).build() }
        /** La radice di un Nextcloud, anche se si è incollato l'indirizzo di una sua pagina o quello WebDAV. */
        fun root(u: HttpUrl): HttpUrl { val p = u.pathSegments; val i = p.indexOfFirst { it == "index.php" || it == "remote.php" || it == "apps" || it == "login" || it == "s" }; val keep = (if (i >= 0) p.take(i) else p).filter { it.isNotEmpty() }; return u.newBuilder().encodedPath("/").apply { keep.forEach(::addPathSegment) }.build() }

        /** Il server è nella rete di casa: da Android 17 per raggiungerlo serve un permesso. */
        suspend fun nearby(u: HttpUrl): Boolean = withContext(Dispatchers.IO) { u.host.endsWith(".local") || runCatching { InetAddress.getAllByName(u.host).any { a -> val b = a.address; a.isSiteLocalAddress || a.isLinkLocalAddress || b.size == 16 && (b[0].toInt() and 0xFE) == 0xFC || b.size == 4 && b[0].toInt() == 100 && (b[1].toInt() and 0xC0) == 64 } }.getOrDefault(false) }

        /** L'errore detto in modo che si capisca cosa fare. */
        fun say(x: Throwable, what: String? = null): String = (if (what != null) "“$what”: " else "") + when {
            x is DavError && x.code == 401 -> tr("nome utente o password non accettati")
            x is DavError && x.code == 403 -> tr("il server non permette di scrivere in questa cartella")
            x is DavError && x.code == 404 -> tr("a questo indirizzo non c'è niente")
            x is DavError && x.code in setOf(405, 501) -> tr("questo indirizzo non accetta WebDAV")
            x is DavError && x.code == 413 -> tr("il server rifiuta file di 8 MB: va alzato il suo limite di caricamento")
            x is DavError && x.code == 507 -> tr("sul server è finito lo spazio")
            x is DavError -> tr("il server ha risposto %1", x.code)
            x is UnknownHostException -> tr("server non trovato: controlla l'indirizzo e la connessione")
            x is javax.net.ssl.SSLException -> tr("il certificato del server non è valido")
            x is java.net.ConnectException || x is java.net.SocketTimeoutException -> tr("il server non risponde")
            x is org.xml.sax.SAXException -> tr("questo indirizzo non accetta WebDAV")
            else -> x.message ?: tr("qualcosa non ha funzionato") }

        // La password si cifra con una chiave che non esce dal dispositivo.
        private fun key(): SecretKey { val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }; (ks.getKey("prodraw-cloud", null) as? SecretKey)?.let { return it }
            return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run { init(KeyGenParameterSpec.Builder("prodraw-cloud", KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build()); generateKey() } }
        private fun seal(s: String): String { val c = Cipher.getInstance("AES/GCM/NoPadding"); c.init(Cipher.ENCRYPT_MODE, key()); return Base64.encodeToString(c.iv + c.doFinal(s.toByteArray()), Base64.NO_WRAP) }
        private fun open(s: String): String { val b = Base64.decode(s, Base64.NO_WRAP); val c = Cipher.getInstance("AES/GCM/NoPadding"); c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, b, 0, 12)); return String(c.doFinal(b, 12, b.size - 12)) }
    }
}

/** La sincronizzazione quando l'app non è in primo piano. */
class CloudJob : JobService() {
    private var job: Job? = null
    override fun onStartJob(p: JobParameters): Boolean { job = (application as App).cloud.work { again -> jobFinished(p, again) }; return true }
    /** Android la interrompe: riprenderà, e i pezzi già arrivati non si rimandano. */
    override fun onStopJob(p: JobParameters): Boolean { job?.cancel(); return true }
}
