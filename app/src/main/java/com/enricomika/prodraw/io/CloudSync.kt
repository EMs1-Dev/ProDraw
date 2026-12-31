package com.enricomika.prodraw.io

import com.enricomika.prodraw.tr
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

/**
 * Tiene uguali i disegni del dispositivo e quelli in una cartella WebDAV.
 *
 * Sul server ci sono `index/<disegno>.json`, uno per disegno, e `drawings/<disegno>/`, con i suoi file divisi in pezzi.
 * Un pezzo si chiama come la sua impronta SHA-256: se c'è già non si rimanda, se arriva guasto ci si accorge, e da un salvataggio
 * all'altro viaggia solo ciò che è cambiato. L'indice si scrive per ultimo: finché non c'è, per gli altri vale la versione di prima.
 *
 * Per decidere non si guardano gli orologi. Di ogni disegno si ricorda la versione vista l'ultima volta sul server e com'erano allora i file
 * del dispositivo: se è cambiata una parte sola vince quella; se sono cambiate entrambe si tengono tutt'e due, una come copia.
 */
class CloudSync(private val dav: Dav, private val folder: String, private val store: ArtworkStore, private val memory: File, private val device: String, private val twoWay: Boolean,
                private val now: () -> Long = System::currentTimeMillis, private val alive: () -> Boolean = { true }, private val tell: (Step) -> Unit = {}) {

    class Step(val name: String, val up: Boolean, val part: Float)
    /** [again]: qualcosa è cambiato mentre lo si mandava, conviene rifare un giro. */
    class Report { var up = 0; var down = 0; var gone = 0; var twins = 0; var again = false; val failed = LinkedHashMap<String, Throwable>() }
    class Cancelled : IOException("interrotto")

    /** Un file: nome, misura e impronte dei suoi pezzi. */
    data class Item(val name: String, val size: Long, val parts: List<String>)
    /** Una voce dell'indice. [deleted] è quando è stato eliminato, 0 se c'è. */
    data class Card(val id: String, val rev: String, val name: String, val modified: Long, val w: Int, val h: Int, val stack: String, val stackName: String, val device: String, val deleted: Long, val files: List<Item>) { val size get() = files.sumOf { it.size } }
    /** Cosa si sapeva di un disegno l'ultima volta: [etag] dell'indice, sua versione, e firma dei file di qui (vuota se qui non c'era). */
    private class Seen(val etag: String, val card: Card?, val rev: String, val sig: String)

    private val index = "$folder/index"; private fun card(id: String) = "$index/$id.json"; private fun room(id: String) = "$folder/drawings/$id"

    /** Un giro completo. Un disegno che non riesce non ferma gli altri; un server che non risponde o rifiuta l'accesso sì. */
    fun run(): Report { val out = Report(); dav.mkdirs(index); dav.mkdirs("$folder/drawings"); val seen = recall(); val far = look(seen)
        val here = store.ids(); val names = store.stacks()
        val order = (here + far.keys + seen.keys).distinct()
        for (id in order) { check(); val e = seen[id]; val r = far[id]; val there = id in here
            try { if (there) both(id, e, r, names, seen, out) else away(id, e, r, seen, out) }
            catch (x: Cancelled) { throw x }
            catch (x: Busy) { out.again = true }
            catch (x: Exception) { if (x is DavError && x.code in setOf(401, 403, 507) || x is IOException && x !is DavError && x !is java.io.FileNotFoundException && x !is Broken) throw x; out.failed[r?.second?.name ?: id] = x }
            save(seen) }
        return out }

    /** Il disegno c'è qui. */
    private fun both(id: String, e: Seen?, r: Pair<String, Card?>?, names: Map<String, String>, seen: MutableMap<String, Seen>, out: Report) {
        val sig = store.signature(id, names) ?: return; val far = r?.second
        if (far == null) { upload(id, r?.first, sig, names, seen, e); out.up++; return }
        val mine = e == null || e.sig != sig; val theirs = e == null || e.rev != far.rev
        when {
            // Primo incontro, o stato dimenticato: se sono già uguali basta segnarselo.
            mine && theirs && far.deleted == 0L && same(id, far) -> seen[id] = Seen(r.first, far, far.rev, sig)
            !mine && !theirs -> seen[id] = Seen(r.first, far, far.rev, sig)
            !theirs -> { upload(id, r.first, sig, names, seen, e); out.up++ }
            // Eliminato altrove e qui non più toccato: sparisce anche qui. Se invece lo si è cambiato, torna.
            far.deleted != 0L -> if (mine || !twoWay) { upload(id, r.first, sig, names, seen, e); out.up++ } else if (store.drop(id)) { seen[id] = Seen(r.first, far, far.rev, ""); out.gone++ }
            !mine -> if (twoWay && download(far, id)) { seen[id] = Seen(r.first, far, far.rev, store.signature(id, store.stacks()) ?: ""); out.down++ }
            else -> { // Cambiato da entrambe le parti: la versione del server diventa un disegno a sé, questa resta al suo posto.
                val twin = UUID.randomUUID().toString(); if (download(far, twin, " (" + far.device.ifEmpty { "cloud" } + ")")) { out.twins++; out.again = true; upload(id, r.first, sig, names, seen, e); out.up++ } } } }

    /** Il disegno qui non c'è. */
    private fun away(id: String, e: Seen?, r: Pair<String, Card?>?, seen: MutableMap<String, Seen>, out: Report) { val far = r?.second
        if (far == null) { seen.remove(id); return }
        // La cartella c'è ma non si legge: non è un disegno eliminato.
        if (store.file(id, "meta.json").exists()) throw Broken(tr("il disegno sul dispositivo non si legge"))
        val had = e != null && e.sig.isNotEmpty()
        if (!twoWay) { seen[id] = Seen(r.first, far, far.rev, ""); return }
        if (far.deleted != 0L) { seen[id] = Seen(r.first, far, far.rev, ""); if (now() - far.deleted > KEEP && far.files.isNotEmpty()) { unchanged(id, r.first); dav.delete(room(id), true); put(far.copy(rev = UUID.randomUUID().toString(), files = emptyList()), seen, "") }; return }
        // Eliminato qui dopo l'ultima volta, e altrove non toccato: si segna, ma i file restano ancora un mese.
        if (had && e!!.rev == far.rev) { unchanged(id, r.first); put(far.copy(rev = UUID.randomUUID().toString(), deleted = now(), device = device), seen, ""); out.gone++; return }
        if (download(far, id)) { seen[id] = Seen(r.first, far, far.rev, store.signature(id, store.stacks()) ?: ""); out.down++ } }

    /** Cosa c'è sul server e non qui, compreso ciò che è stato eliminato da meno di un mese. */
    fun missing(): List<Card> { val seen = recall(); val here = store.ids().toSet(); return look(seen).also { save(seen) }.values.mapNotNull { it.second }.filter { it.id !in here && it.files.isNotEmpty() }.sortedByDescending { it.modified } }
    /** Riprende un disegno dal server, anche se era stato eliminato. */
    fun restore(id: String) { val seen = recall(); val (etag, c) = look(seen)[id] ?: throw Broken(); val far = c ?: throw Broken(); check(download(far, id)) { tr("Il disegno è aperto") }
        // Con la firma vuota il prossimo giro lo rimanda, e così sul server non risulta più eliminato.
        seen[id] = Seen(etag, far, far.rev, if (far.deleted != 0L) "?" else store.signature(id, store.stacks()) ?: ""); save(seen) }

    // ---- server ----
    /** L'indice: per ogni disegno il suo ETag e la voce. Si rilegge solo ciò che è cambiato; una voce illeggibile è nulla. */
    private fun look(seen: Map<String, Seen>): Map<String, Pair<String, Card?>> = dav.list(index).orEmpty().filter { !it.dir && it.name.endsWith(".json") && ID.matches(it.name.removeSuffix(".json")) }.associate { f -> val id = f.name.removeSuffix(".json"); check(); val e = seen[id]
        id to (f.etag to (e?.card?.takeIf { f.etag.isNotEmpty() && f.etag == e.etag } ?: dav.get(card(id), 4 shl 20)?.let { runCatching { read(id, JSONObject(String(it))) }.getOrNull() })) }

    /** Tra quando si è letto l'indice e adesso un altro dispositivo può averlo cambiato: allora si riprova al prossimo giro. */
    private fun unchanged(id: String, etag: String?) { val e = dav.stat(card(id)); if ((e?.etag ?: "") != (etag ?: "")) throw Busy() }
    private fun put(c: Card, seen: MutableMap<String, Seen>, sig: String) { val tag = dav.put(card(c.id), write(c).toString().toByteArray()); seen[c.id] = Seen(tag ?: "", c, c.rev, sig) }

    private fun upload(id: String, etag: String?, sig: String, names: Map<String, String>, seen: MutableMap<String, Seen>, e: Seen?) {
        val meta = store.meta(id); val title = meta.getString("name"); val list = store.parts(id); val total = list.sumOf { it.length() }.coerceAtLeast(1); var done = 0L; tell(Step(title, true, 0f))
        val there = dav.list(room(id))?.associate { it.name to it.size }.let { if (it == null) { dav.mkdir(room(id)); emptyMap() } else it }.toMutableMap()
        val old = (e?.card?.files ?: emptyList()).associateBy { it.name }; val buf = ByteArray(PART)
        val files = list.map { f -> val n = f.length(); val parts = ArrayList<String>()
            f.inputStream().use { i -> while (true) { check(); val k = fill(i, buf); if (k == 0) break; val h = hash(buf, k); parts += h; if (there[h] != k.toLong()) { dav.put(room(id) + "/" + h, buf, k); there[h] = k.toLong() }; done += k; tell(Step(title, true, done.toFloat() / total)) } }
            if (f.length() != n) throw Busy(); Item(f.name, n, parts) }
        // Mentre si mandava può essere stato salvato di nuovo: quello che si è letto potrebbe essere di due versioni diverse.
        if (store.signature(id, names) != sig) throw Busy()
        unchanged(id, etag); val stack = meta.optString("stack")
        put(Card(id, UUID.randomUUID().toString(), title, meta.getLong("modified"), meta.getInt("w"), meta.getInt("h"), stack, names[stack].orEmpty(), device, 0, files), seen, sig)
        // I pezzi della versione di prima che non servono più. Altri, sconosciuti, potrebbero essere di un dispositivo che sta mandando adesso.
        val used = files.flatMap { it.parts }.toSet(); for (h in old.values.flatMap { it.parts }.toSet() - used) runCatching { dav.delete(room(id) + "/" + h) } }

    /** Scarica [c] al posto di [id], tutto o niente. Falso se quel disegno è aperto. */
    private fun download(c: Card, id: String, suffix: String = ""): Boolean { if (store.held(id)) return false; tell(Step(c.name, false, 0f)); val total = c.size.coerceAtLeast(1); var done = 0L
        return store.adopt(id, c.stack, c.stackName, suffix) { dir -> for (f in c.files) { if (!FILE.matches(f.name)) throw Broken(); val mine = store.file(c.id, f.name).takeIf { it.exists() && it.length() == f.size && prints(it) == f.parts }
            if (mine != null) { mine.copyTo(File(dir, f.name)); done += f.size } else File(dir, f.name).outputStream().buffered().use { o -> for (h in f.parts) { check(); if (!HASH.matches(h)) throw Broken(); val b = dav.get(room(c.id) + "/" + h, PART) ?: throw Broken(tr("manca un pezzo")); if (hash(b, b.size) != h) throw Broken(tr("un pezzo è arrivato guasto")); o.write(b); done += b.size; tell(Step(c.name, false, done.toFloat() / total)) } }
            if (File(dir, f.name).length() != f.size) throw Broken() } } }

    private fun same(id: String, c: Card): Boolean { val l = store.parts(id); return l.map { it.name }.toSet() == c.files.map { it.name }.toSet() && c.files.all { f -> val m = store.file(id, f.name); m.length() == f.size && prints(m) == f.parts } }
    private fun prints(f: File): List<String> { val o = ArrayList<String>(); val b = ByteArray(PART); f.inputStream().use { i -> while (true) { check(); val k = fill(i, b); if (k == 0) break; o += hash(b, k) } }; return o }
    private fun fill(i: java.io.InputStream, b: ByteArray): Int { var n = 0; while (n < b.size) { val k = i.read(b, n, b.size - n); if (k < 0) break; n += k }; return n }
    private fun hash(b: ByteArray, n: Int) = MessageDigest.getInstance("SHA-256").run { update(b, 0, n); digest() }.joinToString("") { "%02x".format(java.util.Locale.ROOT, it) }
    private fun check() { if (!alive()) throw Cancelled() }

    // ---- memoria ----
    private fun recall(): MutableMap<String, Seen> = runCatching { val j = JSONObject(memory.readText()); val o = LinkedHashMap<String, Seen>(); for (id in j.keys()) { val e = j.getJSONObject(id); o[id] = Seen(e.getString("etag"), e.optJSONObject("card")?.let { read(id, it) }, e.getString("rev"), e.getString("sig")) }; o }.getOrDefault(LinkedHashMap())
    private fun save(m: Map<String, Seen>) { val j = JSONObject(); for ((id, e) in m) j.put(id, JSONObject().put("etag", e.etag).put("rev", e.rev).put("sig", e.sig).apply { e.card?.let { put("card", write(it)) } }); val t = File(memory.path + ".tmp"); t.writeText(j.toString()); t.renameTo(memory) }

    /** Il disegno è cambiato, qui o sul server, mentre ci si lavorava. */
    class Busy : IOException(tr("cambiato nel frattempo"))
    /** Dati arrivati o letti che non tornano: riguarda quel disegno, non gli altri. */
    class Broken(m: String = tr("dati sul server non validi")) : IOException(m)

    companion object {
        /** Abbastanza piccoli da passare dai limiti di caricamento dei server. */
        const val PART = 8 shl 20
        /** Quanto restano sul server i disegni eliminati. */
        const val KEEP = 30L * 86_400_000
        val ID = Regex("[0-9a-fA-F-]{36}"); private val HASH = Regex("[0-9a-f]{64}"); private val FILE = Regex("[A-Za-z0-9][A-Za-z0-9._-]{0,80}")

        private fun write(c: Card) = JSONObject().put("v", 1).put("rev", c.rev).put("name", c.name).put("modified", c.modified).put("w", c.w).put("h", c.h).put("stack", c.stack).put("stackName", c.stackName).put("device", c.device).put("deleted", c.deleted)
            .put("files", JSONArray().also { a -> c.files.forEach { a.put(JSONObject().put("n", it.name).put("s", it.size).put("p", JSONArray(it.parts))) } })
        private fun read(id: String, j: JSONObject): Card { require(j.getInt("v") == 1); val a = j.getJSONArray("files")
            return Card(id, j.getString("rev"), j.getString("name"), j.getLong("modified"), j.getInt("w"), j.getInt("h"), j.optString("stack"), j.optString("stackName"), j.optString("device"), j.optLong("deleted"), List(a.length()) { i -> val f = a.getJSONObject(i); val p = f.getJSONArray("p"); Item(f.getString("n"), f.getLong("s"), List(p.length()) { p.getString(it) }) }) }
    }
}
