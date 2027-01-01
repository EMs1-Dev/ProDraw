package com.enricomika.prodraw

import android.content.Intent
import android.graphics.Bitmap
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.enricomika.prodraw.io.ArtworkStore
import com.enricomika.prodraw.io.Cloud
import com.enricomika.prodraw.io.CloudSync
import com.enricomika.prodraw.io.Dav
import com.enricomika.prodraw.ui.Setup
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.After
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Il cloud sul dispositivo, con un server finto e un secondo dispositivo finto che scrive nella stessa cartella. I disegni che c'erano prima non si toccano. */
@RunWith(AndroidJUnit4::class)
class CloudTest {
    private val ins = InstrumentationRegistry.getInstrumentation(); private val app = ins.targetContext.applicationContext as App; private val dav = MiniDav(); private val base = File(app.cacheDir, "altro-dispositivo")
    private lateinit var act: MainActivity; private lateinit var ed: Editor; private val mine = ArrayList<String>()
    private fun ui(f: () -> Unit) = ins.runOnMainSync(f)
    private fun until(what: String, ms: Long = 20000, f: () -> Boolean) { val end = SystemClock.uptimeMillis() + ms; while (!f()) { if (SystemClock.uptimeMillis() > end) { shot("cloud-ko"); fail(what + " · " + app.cloud.state.value) }; SystemClock.sleep(60) } }
    private fun idle() { val l = CountDownLatch(1); app.engine.whenIdle { l.countDown() }; assertTrue(l.await(60, TimeUnit.SECONDS)); ins.waitForIdleSync() }
    private fun shot(n: String) { val b = ins.uiAutomation.takeScreenshot() ?: return; File(ins.targetContext.getExternalFilesDir(null), "$n.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }
    private fun hosts(v: View): List<RootForTest> = (if (v is RootForTest) listOf(v) else emptyList()) + ((v as? ViewGroup)?.let { g -> (0 until g.childCount).flatMap { hosts(g.getChildAt(it)) } } ?: emptyList())
    private fun nodes() = android.view.inspector.WindowInspector.getGlobalWindowViews().flatMap(::hosts).flatMap { it.semanticsOwner.getAllSemanticsNodes(true) }.map { it.config }
    private fun shows(t: String): Boolean { var r = false; ins.waitForIdleSync(); ui { r = nodes().any { c -> (c.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } + c.getOrNull(SemanticsProperties.ContentDescription).orEmpty()).any { t in it } } }; return r }
    private fun press(t: String) = until("manca “$t”") { var r = false; ins.waitForIdleSync(); ui { r = nodes().firstOrNull { c -> SemanticsActions.OnClick in c && SemanticsProperties.Disabled !in c && (c.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } + c.getOrNull(SemanticsProperties.ContentDescription).orEmpty()).any { it == t } }?.get(SemanticsActions.OnClick)?.action?.invoke() == true }; r }
    private fun type(field: String, t: String) = until("manca il campo $field") { var r = false; ins.waitForIdleSync(); ui { r = nodes().firstOrNull { c -> SemanticsActions.SetText in c && c.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == field } }?.get(SemanticsActions.SetText)?.action?.invoke(androidx.compose.ui.text.AnnotatedString(t)) == true }; r }

    private val born = System.currentTimeMillis()
    @Before fun open() { if (app.cloud.account.value?.host == "127.0.0.1") app.cloud.disconnect(); assumeTrue("un account vero non si tocca", app.cloud.account.value == null); app.settings.run { fresh = false; lastSeen = BuildConfig.VERSION_CODE }; base.deleteRecursively()
        act = ins.startActivitySync(Intent(ins.targetContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity; ed = ViewModelProvider(act)[Editor::class.java] }
    @After fun shut() { if (::act.isInitialized) { app.cloud.disconnect(); ui { ed.setup = null; if (ed.openId != null) ed.close() }; val end = SystemClock.uptimeMillis() + 15000; while (ed.openId != null && SystemClock.uptimeMillis() < end) SystemClock.sleep(100); SystemClock.sleep(500); mine.forEach { app.store.delete(it) }; act.finish() }; dav.close(); base.deleteRecursively() }

    private fun draw(color: Int): String { ui { ed.create(600, 400, 300, -1) }; until("si apre") { ed.openId != null && app.engine.state.value.doc != null }; idle(); val id = ed.openId!!; mine += id; ui { app.engine.selectAll(); app.engine.fillLayer(color); app.engine.selectNone() }; idle(); ui { ed.close() }; until("si chiude") { ed.openId == null }; return id }
    private fun settled(what: String) = until(what, 60000) { app.cloud.state.value.let { !it.running && it.last > 0 && it.error == null } }

    @Test fun drawingsTravelBothWays() { val id = draw(0xFFCC3322.toInt()); app.store.keep(id, "bozza"); ui { ed.setup = Setup.CLOUD }; press("Un altro server WebDAV")
        // Password sbagliata: si dice, e non resta niente.
        type("Indirizzo WebDAV", dav.url); type("Nome utente", "anna"); type("Password", "sbagliata"); press("Collega"); press("Collega lo stesso"); until("l'errore si vede") { shows("Nome utente o password non accettati") }; assertNull(app.cloud.account.value); shot("cloud-errore")
        type("Password", "segreta"); press("Collega"); press("Collega lo stesso"); until("si collega") { app.cloud.account.value != null }; settled("primo giro"); assertTrue(dav.paths("ProDraw/index").contains("ProDraw/index/$id.json")); until("si vede com'è andata") { shows("Tutto a posto") }; shot("cloud-collegato")
        assertFalse("la password non è scritta in chiaro", File(app.noBackupFilesDir, "cloud.json").readText().contains("segreta")); assertEquals("si rilegge dopo un riavvio", "segreta", Cloud(app).account.value!!.pass)
        // Un secondo dispositivo lo riceve, lo rinomina e ne aggiunge uno.
        val other = ArtworkStore(base); val sync = { CloudSync(Dav(dav.url.toHttpUrl(), "anna", "segreta"), "ProDraw", other, File(base, "visti.json"), "Tablet", true) {}.run() }
        sync(); val got = other.list().first { it.id == id }; assertEquals(600, got.w); assertEquals("le versioni viaggiano col disegno", listOf("bozza"), other.versions(id).map { it.name }); assertEquals(600, other.loadVersion(id, other.versions(id)[0].id).w)
        app.store.keep(id, "seconda"); ui { app.cloud.now() }; SystemClock.sleep(300); settled("una versione in più"); sync(); assertEquals("anche se il disegno non è cambiato", 2, other.versions(id).size); other.rename(id, "Dal tablet"); sync(); SystemClock.sleep(50); val rev = dav.count("PUT"); ui { ed.setup = Setup.CLOUD }; press("Sincronizza ora"); until("il nome nuovo arriva") { app.store.list().any { it.id == id && it.name == "Dal tablet" } }; settled("secondo giro"); assertEquals("non si rimanda ciò che è uguale", rev, dav.count("PUT"))
        ui { ed.setup = null }; until("la galleria si aggiorna da sola") { shows("Dal tablet") }
        // Eliminato qui sparisce anche di là, ma si può riprendere.
        ui { ed.delete(id) }; until("eliminato") { app.store.list().none { it.id == id } }; ui { app.cloud.now() }; SystemClock.sleep(300); settled("terzo giro"); sync(); assertTrue(other.list().none { it.id == id })
        val lost = runBlocking { app.cloud.missing() }; assertEquals(listOf(id), lost.map { it.id }); assertTrue(lost[0].deleted > 0); ui { ed.setup = Setup.CLOUD }; press("Cerca"); press("Riprendi Dal tablet"); until("torna", 40000) { app.store.list().any { it.id == id } }; shot("cloud-ripreso")
        // Torna con il suo contenuto, e si apre.
        ui { ed.setup = null; ed.open(id) }; until("si riapre", 40000) { ed.openId == id && app.engine.state.value.doc != null }; idle(); val d = app.engine.state.value.doc!!; assertEquals(600, d.w); assertTrue(d.layers.any { l -> l.tiles.any { it != null } }) }

    /** Il disegno aperto non si tocca mentre ci si lavora: ciò che arriva dal server aspetta. */
    @Test fun theOpenDrawingIsLeftAlone() { val id = draw(0xFF2266AA.toInt()); runBlocking { app.cloud.connect(com.enricomika.prodraw.io.CloudAccount(dav.url, "anna", "segreta")) }; settled("primo giro")
        val other = ArtworkStore(base); val sync = { CloudSync(Dav(dav.url.toHttpUrl(), "anna", "segreta"), "ProDraw", other, File(base, "visti.json"), "Tablet", true) {}.run() }; sync(); other.rename(id, "Altrove"); sync()
        ui { ed.open(id) }; until("si apre") { ed.openId == id && app.engine.state.value.doc != null }; idle(); ui { app.cloud.now() }; SystemClock.sleep(2500); until("finisce", 40000) { !app.cloud.state.value.running }; assertTrue("è rimasto com'era", app.store.list().first { it.id == id }.name != "Altrove")
        ui { ed.close() }; until("si chiude") { ed.openId == null }; ui { app.cloud.now() }; until("chiuso senza cambiarlo, si aggiorna", 40000) { app.store.list().any { it.id == id && it.name == "Altrove" } }; assertEquals("nessun doppione", 0, app.store.list().count { it.name.startsWith("Altrove (") && it.modified > born }) }
}
