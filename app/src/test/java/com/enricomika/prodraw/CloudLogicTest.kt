package com.enricomika.prodraw

import com.enricomika.prodraw.io.ArtworkStore
import com.enricomika.prodraw.io.Cloud
import com.enricomika.prodraw.io.CloudSync
import com.enricomika.prodraw.io.Dav
import com.enricomika.prodraw.io.DavError
import java.io.File
import java.util.UUID
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Due dispositivi e un server finto: i disegni devono restare uguali e nessuno deve andare perso. */
class CloudLogicTest {
    @get:Rule val tmp = TemporaryFolder()
    private var srv = MiniDav()
    @After fun stop() = srv.close()

    private inner class Device(val name: String, var twoWay: Boolean = true) { val home: File = tmp.newFolder(); val store = ArtworkStore(home); val memory = File(home, "visti.json"); var clock = 1_000_000_000_000L
        fun sync() = CloudSync(Dav(srv.url.toHttpUrl(), "anna", "segreta"), "Disegni miei/ProDraw", store, memory, name, twoWay, { clock })
        fun run() = sync().run().also { assertTrue("${it.failed}", it.failed.isEmpty()) }
        private var tick = 0
        /** Scrive un disegno come fa il salvataggio: file nuovi per i livelli, poi meta.json, poi via quelli vecchi. */
        fun draw(id: String, title: String, vararg layers: ByteArray, stack: String = "") { val d = File(home, "artworks/$id").apply { mkdirs() }; val old = d.listFiles()!!.filter { it.name.startsWith("l") }; val names = layers.map { b -> old.firstOrNull { it.readBytes().contentEquals(b) }?.name ?: "l${name.length}x${tick++}-0.bin".also { File(d, it).writeBytes(b) } }
            File(d, "meta.json").writeText(JSONObject().put("name", title).put("w", 100).put("h", 80).put("modified", 1L + tick++).put("thumb", "t.png").put("stack", stack).put("layers", JSONArray(names)).toString()); old.filter { it.name !in names }.forEach { it.delete() } }
        fun titles() = store.list().map { it.name }.sorted()
        fun bytes(id: String) = File(home, "artworks/$id").listFiles()!!.associate { it.name to it.readBytes().toList() } }
    private fun blob(n: Int, seed: Int) = ByteArray(n).also { java.util.Random(seed.toLong()).nextBytes(it) }
    private fun id() = UUID.randomUUID().toString()

    @Test fun aDrawingReachesTheOtherDeviceIdentical() { for (apache in listOf(false, true)) { srv.close(); srv = MiniDav(apache); val a = Device("Tablet"); val b = Device("Telefono"); val x = id(); a.store.nameStack("pila1", "Vacanze"); a.draw(x, "Mare è blu + 100%", blob(5000, 1), blob(300, 2), stack = "pila1")
        assertEquals(1, a.run().up); val r = b.run(); assertEquals(1, r.down); assertEquals(0, r.up); assertEquals(a.bytes(x), b.bytes(x)); assertEquals("Vacanze", b.store.stacks()["pila1"])
        // Dopo il primo giro di controllo non viaggia più niente.
        a.run(); b.run(); srv.log.clear(); a.run(); b.run(); assertEquals("${srv.log}", 0, srv.count("PUT") + srv.count("GET") + srv.count("DELETE")) } }

    @Test fun onlyWhatChangedTravels() { val a = Device("Tablet"); val b = Device("Telefono"); val x = id(); val still = blob(200_000, 1); a.draw(x, "Prova", still, blob(1000, 2)); a.run(); b.run(); srv.log.clear()
        a.draw(x, "Prova", still, blob(1000, 3)); assertEquals(1, a.run().up); assertEquals("un livello, meta.json e l'indice: ${srv.log}", 3, srv.count("PUT")); assertEquals("i due pezzi vecchi", 2, srv.count("DELETE")); srv.log.clear()
        assertEquals(1, b.run().down); assertEquals(a.bytes(x), b.bytes(x)); assertEquals("${srv.log}", 3, srv.count("GET")); assertTrue(File(b.home, "artworks").listFiles()!!.none { it.name.startsWith(".") }) }

    @Test fun bigFilesGoInPieces() { val a = Device("Tablet"); val b = Device("Telefono"); val x = id(); val big = blob(CloudSync.PART * 2 + 77, 5); a.draw(x, "Grande", big); a.run(); assertEquals(3 + 1, srv.paths("Disegni miei/ProDraw/drawings/$x").size); b.run(); assertEquals(a.bytes(x), b.bytes(x))
        // Un file che si allunga in fondo, come il time-lapse, rimanda solo la coda.
        srv.log.clear(); File(a.home, "artworks/$x/timelapse.bin").writeBytes(big); a.run(); assertEquals("gli stessi pezzi ci sono già: ${srv.log}", 1, srv.count("PUT")) }

    @Test fun changedOnBothSidesKeepsBoth() { val a = Device("Tablet"); val b = Device("Telefono"); val x = id(); a.draw(x, "Gatto", blob(900, 1)); a.run(); b.run(); a.draw(x, "Gatto", blob(900, 2)); b.draw(x, "Gatto", blob(900, 3)); val mineA = a.bytes(x).values.toSet(); val mineB = b.bytes(x)
        a.run(); val r = b.run(); assertEquals(1, r.twins); assertEquals(listOf("Gatto", "Gatto (Tablet)"), b.titles()); assertEquals("la mia resta com'era", mineB, b.bytes(x)); val twin = b.store.list().first { it.id != x }; assertTrue(b.bytes(twin.id).filterKeys { it != "meta.json" }.values.all { it in mineA })
        b.run(); a.run(); assertEquals(b.titles(), a.titles()); assertEquals(b.bytes(x), a.bytes(x)); assertEquals(b.bytes(twin.id), a.bytes(twin.id)); a.run(); b.run(); assertEquals("nessuna copia di copie", 2, a.titles().size) }

    @Test fun theSameDrawingMetTwiceIsNotDoubled() { val a = Device("Tablet"); val b = Device("Telefono"); val x = id(); a.draw(x, "Uno", blob(900, 1)); a.run(); b.run(); b.memory.delete(); val r = b.run(); assertEquals(0, r.twins + r.up + r.down); assertEquals(listOf("Uno"), b.titles()) }

    @Test fun deletingTravelsAndCanBeUndone() { val a = Device("Tablet"); val b = Device("Telefono"); val x = id(); val y = id(); a.draw(x, "Via", blob(900, 1)); a.draw(y, "Resta", blob(900, 2)); a.run(); b.run(); val was = a.bytes(x); a.store.delete(x); assertEquals(1, a.run().gone); assertEquals(1, b.run().gone); assertEquals(listOf("Resta"), b.titles())
        val lost = b.sync().missing().single(); assertEquals("Via", lost.name); assertTrue(lost.deleted > 0); b.sync().restore(x); assertEquals(was, b.bytes(x)); assertEquals(1, b.run().up); assertEquals(1, a.run().down); assertEquals(was, a.bytes(x)); assertTrue(a.sync().missing().isEmpty()) }

    @Test fun deletedHereButChangedThereComesBack() { val a = Device("Tablet"); val b = Device("Telefono"); val x = id(); a.draw(x, "Ape", blob(900, 1)); a.run(); b.run(); a.store.delete(x); b.draw(x, "Ape", blob(900, 7)); b.run(); a.run(); assertEquals(b.bytes(x), a.bytes(x))
        // E al contrario: eliminato sul server, cambiato qui.
        b.store.delete(x); b.run(); a.draw(x, "Ape", blob(900, 8)); a.run(); b.run(); assertEquals(a.bytes(x), b.bytes(x)) }

    @Test fun theBinIsEmptiedAfterAMonth() { val a = Device("Tablet"); val x = id(); a.draw(x, "Vecchio", blob(900, 1)); a.run(); a.store.delete(x); a.run(); a.clock += CloudSync.KEEP - 1000; a.run(); assertEquals(1, a.sync().missing().size); assertTrue(srv.paths("Disegni miei/ProDraw/drawings/$x").isNotEmpty())
        a.clock += 2000; a.run(); assertTrue(a.sync().missing().isEmpty()); assertTrue(srv.paths("Disegni miei/ProDraw/drawings/$x").isEmpty()); val b = Device("Nuovo"); b.run(); assertTrue(b.titles().isEmpty()) }

    @Test fun onlyCopyNeverTouchesTheDevice() { val a = Device("Tablet", false); val b = Device("Telefono"); val x = id(); a.draw(x, "Mio", blob(900, 1)); b.draw(id(), "Tuo", blob(900, 2)); b.run(); a.run(); assertEquals(listOf("Mio"), a.titles()); a.store.delete(x); a.run(); assertEquals("sul server resta", listOf("Mio", "Tuo"), a.sync().missing().map { it.name }.sorted()); b.run(); assertEquals(listOf("Mio", "Tuo"), b.titles())
        // Passando a "Sincronizza" ciò che si era tolto torna, invece di sparire anche dal server.
        a.twoWay = true; a.run(); assertEquals(listOf("Mio", "Tuo"), a.titles()); b.run(); assertEquals(2, b.titles().size) }

    @Test fun aBrokenConnectionResumes() { val a = Device("Tablet"); val b = Device("Telefono"); val x = id(); a.draw(x, "Lungo", *Array(6) { blob(5000, it) }); var n = 0; srv.trip = { m, p -> if (m == "PUT" && "/drawings/" in p && ++n > 3) -1 else null }
        assertTrue(runCatching { a.sync().run() }.exceptionOrNull() is java.io.IOException); b.run(); assertTrue("a metà non si vede niente", b.titles().isEmpty()); srv.trip = { _, _ -> null }; srv.log.clear(); a.run(); assertEquals("solo i pezzi che mancavano e l'indice: ${srv.log}", 7 - 3 + 1, srv.count("PUT")); b.run(); assertEquals(a.bytes(x), b.bytes(x)) }

    @Test fun damagedPiecesAreRefused() { val a = Device("Tablet"); val b = Device("Telefono"); val x = id(); val y = id(); a.draw(x, "Rotto", blob(900, 1)); a.draw(y, "Sano", blob(900, 2)); a.run(); b.run(); val was = b.bytes(x); a.draw(x, "Rotto", blob(900, 9)); a.draw(y, "Sano", blob(900, 10)); a.run()
        for (p in srv.paths("Disegni miei/ProDraw/drawings/$x")) srv.put(p, srv.files[p]!!.copyOf().also { it[0] = (it[0] + 1).toByte() }); val r = b.sync().run(); assertEquals(setOf("Rotto"), r.failed.keys); assertEquals("l'altro arriva lo stesso", 1, r.down); assertEquals("quello di qui resta intero", was, b.bytes(x)) }

    @Test fun anOpenDrawingIsNotReplaced() { val a = Device("Tablet"); val b = Device("Telefono"); val x = id(); a.draw(x, "Aperto", blob(900, 1)); a.run(); b.run(); val was = b.bytes(x); b.store.hold(x); a.draw(x, "Aperto", blob(900, 2)); a.run(); assertEquals(0, b.run().down); assertEquals(was, b.bytes(x)); b.store.hold(null); assertEquals(1, b.run().down); assertEquals(a.bytes(x), b.bytes(x)) }

    @Test fun anIndexChangedMeanwhileIsNotOverwritten() { val a = Device("Tablet"); val b = Device("Telefono"); val x = id(); a.draw(x, "Corsa", blob(900, 1)); a.run(); b.run(); a.draw(x, "Corsa", blob(900, 2)); b.draw(x, "Corsa", blob(900, 3)); var once = true
        // Mentre il telefono manda i suoi pezzi, il tablet finisce per primo.
        srv.trip = { m, p -> if (once && m == "PUT" && "/drawings/" in p) { once = false; a.run() }; null }; val r = b.sync().run(); assertTrue(r.again); assertEquals(0, r.up); srv.trip = { _, _ -> null }; assertEquals(1, b.run().twins); b.run(); a.run(); assertEquals(b.titles(), a.titles()); assertEquals(2, a.titles().size) }

    @Test fun aDrawingThatCannotBeReadIsNotDeletedElsewhere() { val a = Device("Tablet"); val x = id(); a.draw(x, "Guasto", blob(900, 1)); a.run(); File(a.home, "artworks/$x/meta.json").writeText("{"); val r = a.sync().run(); assertEquals(1, r.failed.size); assertEquals(0, r.gone); val b = Device("Telefono"); b.run(); assertEquals(listOf("Guasto"), b.titles()) }

    @Test fun namesFromTheServerCannotEscape() { val a = Device("Tablet"); val x = id(); a.draw(x, "Cattivo", blob(900, 1)); a.run(); val p = "Disegni miei/ProDraw/index/$x.json"; srv.put(p, String(srv.files[p]!!).replace("\"n\":\"meta.json\"", "\"n\":\"../../fuori.json\"").toByteArray()); srv.put("Disegni miei/ProDraw/index/..json", "{}".toByteArray()); val b = Device("Telefono"); assertEquals(1, b.sync().run().failed.size); assertTrue(b.titles().isEmpty()); assertFalse(File(b.home, "fuori.json").exists()); assertTrue(b.home.walk().none { it.name == "fuori.json" }) }

    @Test fun anUnreadableIndexDoesNotStopTheOthers() { val a = Device("Tablet"); val x = id(); val y = id(); a.draw(x, "Uno", blob(900, 1)); a.draw(y, "Due", blob(900, 2)); a.run(); srv.put("Disegni miei/ProDraw/index/$x.json", "{ troncato".toByteArray()); val b = Device("Telefono"); b.run(); assertEquals(listOf("Due"), b.titles()); a.run(); b.run(); assertEquals("chi ce l'ha lo rimanda", listOf("Due", "Uno"), b.titles()) }

    @Test fun refusalsAreTold() { val a = Device("Tablet"); a.draw(id(), "X", blob(10, 1)); val x = runCatching { CloudSync(Dav(srv.url.toHttpUrl(), "anna", "sbagliata"), "ProDraw", a.store, a.memory, "x", true).run() }.exceptionOrNull(); assertEquals(401, (x as DavError).code)
        srv.trip = { m, _ -> if (m == "PUT") 507 else null }; assertEquals(507, (runCatching { a.sync().run() }.exceptionOrNull() as DavError).code); srv.trip = { m, _ -> if (m == "PUT") 423 else null }; assertEquals("un disegno bloccato non ferma il giro", 1, a.sync().run().failed.size) }

    @Test fun addressesAreUnderstood() { assertEquals("https://cloud.esempio.it/", Cloud.address(" cloud.esempio.it ").toString()); assertEquals("http://192.168.1.5:8080/dav", Cloud.address("http://192.168.1.5:8080/dav").toString()); assertNull(Cloud.address("")); assertNull(Cloud.address("due parole")); assertEquals("https://x.it/", Cloud.address("https://io:segreta@x.it/?a=b#c").toString())
        fun root(s: String) = Cloud.root(Cloud.address(s)!!).toString()
        assertEquals("https://x.it/", root("x.it")); assertEquals("https://x.it/nc", root("x.it/nc/")); assertEquals("https://x.it/nc", root("https://x.it/nc/index.php/apps/files")); assertEquals("https://x.it/", root("https://x.it/remote.php/dav/files/anna/")); assertEquals("https://x.it/", root("https://x.it/apps/dashboard/")) }
}
