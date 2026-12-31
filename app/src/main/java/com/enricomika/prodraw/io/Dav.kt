package com.enricomika.prodraw.io

import java.io.IOException
import java.net.URLDecoder
import java.util.concurrent.TimeUnit
import javax.xml.parsers.DocumentBuilderFactory
import okhttp3.Credentials
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.w3c.dom.Element

/** Il server ha risposto di no. [code] è quello di HTTP. */
class DavError(val code: Int, what: String) : IOException("$what: $code")

/**
 * Il minimo di WebDAV che serve per tenere dei file su un server: elencare, creare cartelle, scrivere, leggere, cancellare.
 * I percorsi sono relativi a [base], a segmenti separati da "/", e si codificano qui.
 */
class Dav(val base: HttpUrl, private val user: String, private val pass: String, client: OkHttpClient = http) {
    class Entry(val name: String, val etag: String, val size: Long, val dir: Boolean)

    private val http = client
    private val auth = Credentials.basic(user, pass, Charsets.UTF_8)

    private fun url(path: String, dir: Boolean = false): HttpUrl = base.newBuilder().apply { if (base.pathSegments.last().isEmpty()) removePathSegment(base.pathSize - 1); path.split('/').filter { it.isNotEmpty() }.forEach(::addPathSegment); if (dir) addPathSegment("") }.build()

    private fun <T> call(method: String, u: HttpUrl, body: RequestBody? = null, head: Map<String, String> = emptyMap(), ok: (Response) -> T): T =
        http.newCall(Request.Builder().url(u).method(method, body).header("Authorization", auth).header("User-Agent", AGENT).apply { head.forEach { (k, v) -> header(k, v) } }.build()).execute().use(ok)

    /** Ciò che sta dentro una cartella, senza scendere nelle sue. Nullo se la cartella non c'è. */
    fun list(path: String): List<Entry>? = find(path, "1")?.let { (l, self) -> l.filter { it.first != self }.map { it.second } }
    /** Un solo file o una sola cartella; nullo se non c'è. */
    fun stat(path: String, dir: Boolean = false): Entry? = find(path, "0", dir)?.first?.firstOrNull()?.second

    private fun find(path: String, depth: String, dir: Boolean = true): Pair<List<Pair<String, Entry>>, String>? { val u = url(path, dir)
        return call("PROPFIND", u, ASK.toRequestBody(XML), mapOf("Depth" to depth)) { r ->
            if (r.code == 404) return@call null; if (r.code != 207) throw DavError(r.code, "PROPFIND")
            // Un server può averci mandati altrove: i percorsi che elenca sono quelli di dove siamo finiti.
            parse(r.body.bytes()) to clean(r.request.url.encodedPath) } }

    /** Crea la cartella; se c'è già va bene. */
    fun mkdir(path: String) = call("MKCOL", url(path, true)) { r -> if (!r.isSuccessful && r.code != 405) throw DavError(r.code, "MKCOL") }
    /** La cartella con tutte quelle che la contengono. */
    fun mkdirs(path: String) { val p = path.split('/').filter { it.isNotEmpty() }; if (p.isEmpty() || stat(path, true) != null) return; for (i in p.indices) { val d = p.take(i + 1).joinToString("/"); if (stat(d, true) == null) mkdir(d) } }

    /** Scrive il file; torna il suo ETag, se il server lo dice. */
    fun put(path: String, data: ByteArray, size: Int = data.size): String? = call("PUT", url(path), data.toRequestBody(BYTES, 0, size)) { r -> if (!r.isSuccessful) throw DavError(r.code, "PUT"); r.header("ETag") }
    /** Il contenuto di un file; nullo se non c'è. Oltre [max] byte non è un file nostro. */
    fun get(path: String, max: Int): ByteArray? = call("GET", url(path)) { r -> if (r.code == 404) return@call null; if (!r.isSuccessful) throw DavError(r.code, "GET")
        val s = r.body.source(); if (s.request(max + 1L)) throw IOException(com.enricomika.prodraw.tr("file troppo grande")); s.readByteArray() }
    /** Cancella un file o una cartella intera; se non c'è più va bene. */
    fun delete(path: String, dir: Boolean = false) = call("DELETE", url(path, dir)) { r -> if (!r.isSuccessful && r.code != 404) throw DavError(r.code, "DELETE") }

    companion object {
        const val AGENT = "ProDraw"
        private val XML = "application/xml; charset=utf-8".toMediaType(); private val BYTES = "application/octet-stream".toMediaType()
        private const val ASK = "<?xml version=\"1.0\" encoding=\"utf-8\"?><d:propfind xmlns:d=\"DAV:\"><d:prop><d:getetag/><d:getcontentlength/><d:resourcetype/></d:prop></d:propfind>"
        /** Da una connessione cifrata non si passa mai a una in chiaro, neanche se il server lo chiede. */
        val http: OkHttpClient by lazy { OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(90, TimeUnit.SECONDS).writeTimeout(90, TimeUnit.SECONDS).followSslRedirects(false).build() }

        private fun clean(p: String) = URLDecoder.decode(p.replace("+", "%2B"), "UTF-8").trimEnd('/')
        /** Le risposte di PROPFIND: percorso e voce. I server usano prefissi diversi per lo stesso spazio dei nomi. */
        internal fun parse(xml: ByteArray): List<Pair<String, Entry>> {
            val f = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true; isExpandEntityReferences = false }
            val d = f.newDocumentBuilder().apply { setEntityResolver { _, _ -> org.xml.sax.InputSource(java.io.StringReader("")) } }.parse(xml.inputStream())
            fun Element.all(n: String) = getElementsByTagNameNS("DAV:", n).let { l -> (0 until l.length).map { l.item(it) as Element } }
            return d.documentElement.all("response").mapNotNull { r ->
                val href = r.all("href").firstOrNull()?.textContent?.trim() ?: return@mapNotNull null
                // L'indirizzo può essere intero o solo il percorso.
                val path = clean(if ("://" in href) "/" + href.substringAfter("://").substringAfter('/', "") else href)
                // Conta solo il gruppo delle proprietà trovate: in quello del 404 ci sono gli stessi nomi, vuoti.
                val good = r.all("propstat").firstOrNull { " 200" in (it.all("status").firstOrNull()?.textContent ?: " 200") } ?: return@mapNotNull null
                path to Entry(path.substringAfterLast('/'), good.all("getetag").firstOrNull()?.textContent?.trim().orEmpty(), good.all("getcontentlength").firstOrNull()?.textContent?.trim()?.toLongOrNull() ?: -1, good.all("collection").isNotEmpty()) } }
    }
}
