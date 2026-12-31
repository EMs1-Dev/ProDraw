package com.enricomika.prodraw

import java.io.BufferedInputStream
import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.util.TreeMap
import kotlin.concurrent.thread

/** Un server WebDAV in memoria. Risponde a PROPFIND come fanno Nextcloud ([apache] falso) o Apache, che scrivono le stesse cose in modo diverso. */
class MiniDav(private val apache: Boolean = false, private val user: String = "anna", private val pass: String = "segreta", private val prefix: String = "/remote.php/dav/files/anna") : AutoCloseable {
    private val s = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1")); val port get() = s.localPort
    val url get() = "http://127.0.0.1:$port$prefix/"
    /** Percorso senza barra finale; nullo per le cartelle. */
    val files = TreeMap<String, ByteArray?>().apply { put("", null) }; private val tags = HashMap<String, Int>(); private var n = 0
    /** Le richieste arrivate, "METODO percorso". */
    val log = java.util.Collections.synchronizedList(ArrayList<String>())
    /** Chiamata prima di rispondere: se torna un numero è lo stato da dare, con -1 la connessione cade. */
    @Volatile var trip: (String, String) -> Int? = { _, _ -> null }
    /** Risposte fuori da WebDAV: percorso intero e corpo della richiesta. */
    @Volatile var extra: (String, String, String) -> Pair<Int, String>? = { _, _, _ -> null }

    init { thread(isDaemon = true) { while (!s.isClosed) { val c = runCatching { s.accept() }.getOrNull() ?: break; thread(isDaemon = true) { c.use { runCatching { while (serve(it, it.input())) { } } } } } } }
    private val ins = java.util.WeakHashMap<Socket, BufferedInputStream>()
    private fun Socket.input() = synchronized(ins) { ins.getOrPut(this) { BufferedInputStream(getInputStream()) } }
    override fun close() = s.close()

    @Synchronized fun put(p: String, b: ByteArray?) { files[p] = b; tags[p] = ++n }
    fun count(m: String) = log.count { it.startsWith("$m ") }
    fun paths(under: String) = synchronized(this) { files.keys.filter { it.startsWith("$under/") } }

    private fun line(i: InputStream): String? { val o = StringBuilder(); while (true) { val c = i.read(); if (c < 0) return if (o.isEmpty()) null else o.toString(); if (c == 10) return o.toString().trimEnd('\r'); o.append(c.toChar()) } }
    private fun serve(c: Socket, i: InputStream): Boolean {
        val (m, target) = (line(i) ?: return false).split(' '); val h = HashMap<String, String>(); while (true) { val l = line(i) ?: return false; if (l.isEmpty()) break; h[l.substringBefore(':').lowercase()] = l.substringAfter(':').trim() }
        val body = ByteArray(h["content-length"]?.toInt() ?: 0); var k = 0; while (k < body.size) { val r = i.read(body, k, body.size - k); if (r < 0) return false; k += r }
        fun out(code: Int, b: ByteArray = ByteArray(0), head: String = ""): Boolean { c.getOutputStream().run { write("HTTP/1.1 $code X\r\nContent-Length: ${b.size}\r\n$head\r\n".toByteArray()); if (m != "HEAD") write(b); flush() }; return true }
        val full = URLDecoder.decode(target.substringBefore('?'), "UTF-8"); extra(m, full, String(body))?.let { (code, t) -> return out(code, t.toByteArray(), "Content-Type: application/json\r\n") }
        if (!full.startsWith(prefix)) return out(404); val p = full.removePrefix(prefix).trim('/'); log += "$m $p"
        if (h["authorization"] != "Basic " + java.util.Base64.getEncoder().encodeToString("$user:$pass".toByteArray())) return out(401, head = "WWW-Authenticate: Basic realm=\"x\"\r\n")
        trip(m, p)?.let { if (it < 0) return false; return out(it) }
        synchronized(this) { val there = p in files; val parent = p.substringBeforeLast('/', ""); return when (m) {
            "PROPFIND" -> if (!there) out(404) else out(207, xml(listOf(p) + if (h["depth"] == "1") files.keys.filter { it.isNotEmpty() && it.substringBeforeLast('/', "") == p } else emptyList()).toByteArray(), "Content-Type: application/xml\r\n")
            "MKCOL" -> if (there) out(405) else if (parent !in files) out(409) else { put(p, null); out(201) }
            "PUT" -> if (parent !in files) out(409) else { put(p, body); out(201, head = if (apache) "" else "ETag: \"${tags[p]}\"\r\n") }
            "GET" -> files[p]?.let { out(200, it) } ?: out(404)
            "DELETE" -> if (!there) out(404) else { files.keys.removeAll { it == p || it.startsWith("$p/") }; out(204) }
            else -> out(501) } } }

    private fun xml(l: List<String>): String { val d = if (apache) "D" else "d"; val g = if (apache) "lp1" else "d"
        return "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<$d:multistatus xmlns:$d=\"DAV:\"" + (if (apache) "" else " xmlns:s=\"http://sabredav.org/ns\" xmlns:oc=\"http://owncloud.org/ns\"") + ">" + l.joinToString("") { p -> val dir = files[p] == null
            val href = (if (apache) "http://127.0.0.1:$port" else "") + (prefix + "/" + p).split('/').joinToString("/") { java.net.URLEncoder.encode(it, "UTF-8").replace("+", "%20") } + if (dir && p.isNotEmpty()) "/" else ""
            val tag = "<$g:getetag>&quot;${tags[p] ?: 0}&quot;</$g:getetag>"; val type = if (dir) "<$g:resourcetype><$d:collection/></$g:resourcetype>" else "<$g:resourcetype/>"; val size = if (dir) "" else "<$g:getcontentlength>${files[p]!!.size}</$g:getcontentlength>"
            "<$d:response" + (if (apache) " xmlns:lp1=\"DAV:\"" else "") + "><$d:href>$href</$d:href><$d:propstat><$d:prop>$tag$type$size</$d:prop><$d:status>HTTP/1.1 200 OK</$d:status></$d:propstat>" + (if (dir && !apache) "<$d:propstat><$d:prop><$d:getcontentlength/></$d:prop><$d:status>HTTP/1.1 404 Not Found</$d:status></$d:propstat>" else "") + "</$d:response>" } + "</$d:multistatus>" }
}
