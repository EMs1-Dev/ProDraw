package com.enricomika.prodraw

import android.content.Intent
import android.graphics.Bitmap
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.enricomika.prodraw.engine.Tool
import com.enricomika.prodraw.ui.Hints
import java.io.File
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** La penna sospesa sulle icone, con eventi iniettati nel sistema come quelli veri. */
@RunWith(AndroidJUnit4::class)
class HoverTest {
    private val ins = InstrumentationRegistry.getInstrumentation()
    private var down = 0L; private var lost = 0

    private fun send(action: Int, x: Float, y: Float, tool: Int = MotionEvent.TOOL_TYPE_STYLUS) { val t = SystemClock.uptimeMillis(); if (action == MotionEvent.ACTION_DOWN) down = t
        val pp = arrayOf(MotionEvent.PointerProperties().apply { id = 0; toolType = tool }); val pc = arrayOf(MotionEvent.PointerCoords().apply { this.x = x; this.y = y; pressure = if (action == MotionEvent.ACTION_DOWN) .5f else 0f })
        val e = MotionEvent.obtain(if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_UP) down else t, t, action, 1, pp, pc, 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_STYLUS, 0); val ok = ins.uiAutomation.injectInputEvent(e, true); if (!ok) lost++; e.recycle() }
    private fun over(x: Float, y: Float, ms: Long = 1500): String? { send(MotionEvent.ACTION_HOVER_MOVE, x, y); send(MotionEvent.ACTION_HOVER_MOVE, x + 1, y); val end = SystemClock.uptimeMillis() + ms; while (SystemClock.uptimeMillis() < end && Hints.current == null) SystemClock.sleep(30); SystemClock.sleep(150); return Hints.current?.text }
    private fun shot(n: String) { SystemClock.sleep(400); val b = ins.uiAutomation.takeScreenshot(); File(ins.targetContext.getExternalFilesDir(null), "$n.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }

    @Test fun namesAppearNextToIcons() {
        (ins.targetContext.applicationContext as App).settings.run { fresh = false; lastSeen = BuildConfig.VERSION_CODE } // niente riquadri davanti
        val act = ins.startActivitySync(Intent(ins.targetContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity; SystemClock.sleep(2500)
        val ed = ViewModelProvider(act)[Editor::class.java]; ins.runOnMainSync { ed.prefs = ed.prefs.copy(hints = true); ed.create(1000, 1000, 300, -1) }
        val end = SystemClock.uptimeMillis() + 20000; while (ed.openId == null && SystemClock.uptimeMillis() < end) SystemClock.sleep(100); SystemClock.sleep(3000)
        val d = act.resources.displayMetrics.density; val w = act.window.decorView.width.toFloat(); val top = 39 * d; val names = LinkedHashSet<String>()
        send(MotionEvent.ACTION_HOVER_ENTER, w / 2, 400f)
        try {
            var x = 20 * d; while (x < w - 10 * d) { if (x < 270 * d || x > w - 270 * d) over(x, top, 700)?.let { names += it }; x += 23 * d }
            if (names.isEmpty()) shot("hover0")
            assertTrue("$names persi $lost fuoco ${act.hasWindowFocus()} pennello ${ed.hover} su ${Hints.overUi} aperto ${ed.openId} dens $d w $w", names.containsAll(listOf("Galleria", "Azioni", "Livelli", "Colore")) && names.size >= 10)
            assertNotNull(over(w - 86 * d, top)); assertTrue("sopra le pillole il contorno del pennello sparisce", Hints.overUi); shot("hover1")
            over(w / 2, 600f, 300); assertNull("lontano dalle icone il nome sparisce", Hints.current); assertFalse(Hints.overUi)
            assertNotNull(over(38 * d, 275 * d)); shot("hover2")
            over(w - 86 * d, top); send(MotionEvent.ACTION_HOVER_EXIT, w - 86 * d, top); send(MotionEvent.ACTION_DOWN, w - 86 * d, top); SystemClock.sleep(60); assertNull("toccando sparisce", Hints.current); send(MotionEvent.ACTION_UP, w - 86 * d, top); SystemClock.sleep(600); assertEquals(Panel.LAYERS, ed.panel)
            ins.runOnMainSync { ed.prefs = ed.prefs.copy(hints = false) }; SystemClock.sleep(300); over(w / 2, 600f, 200); assertNull("spento dalle preferenze", over(w - 86 * d, top)); ins.runOnMainSync { ed.prefs = ed.prefs.copy(hints = true) }
        } finally { val id = ed.openId; ins.runOnMainSync { ed.close() }; val stop = SystemClock.uptimeMillis() + 20000; while (ed.openId != null && SystemClock.uptimeMillis() < stop) SystemClock.sleep(100)
            // Chiudere mentre la galleria si sta ancora componendo farebbe scadere il tempo del sistema su un emulatore lento.
            repeat(3) { ins.waitForIdleSync(); SystemClock.sleep(300) }; if (id != null) (ins.targetContext.applicationContext as App).store.delete(id); act.finish() }
    }

    @Test fun theNibShowsBeforeTouching() {
        (ins.targetContext.applicationContext as App).settings.run { fresh = false; lastSeen = BuildConfig.VERSION_CODE }
        val act = ins.startActivitySync(Intent(ins.targetContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity; SystemClock.sleep(2500)
        val ed = ViewModelProvider(act)[Editor::class.java]; val was = ed.prefs; ins.runOnMainSync { ed.create(1000, 1000, 300, -1) }
        val end = SystemClock.uptimeMillis() + 20000; while (ed.openId == null && SystemClock.uptimeMillis() < end) SystemClock.sleep(100); SystemClock.sleep(3000); val old = ed.tools.toMap(); val tint = ed.tint
        try { ins.runOnMainSync { ed.prefs = was.copy(hover = true, ringFill = true, ringPress = 1f); ed.setCfg(Tool.BRUSH, ToolCfg("punta-tronca", 1f, 1f)); ed.chooseTint(0xFFFF0000.toInt()) }; SystemClock.sleep(800)
            val x = act.window.decorView.width / 2f; val y = act.window.decorView.height / 2f; send(MotionEvent.ACTION_HOVER_ENTER, x, y); send(MotionEvent.ACTION_HOVER_MOVE, x, y); SystemClock.sleep(600); shot("nib1"); val r = ed.diameter() / 2 * ed.view.scale
            fun look() = ins.uiAutomation.takeScreenshot().copy(Bitmap.Config.ARGB_8888, false)
            fun red(b: Bitmap, dx: Float, dy: Float) = b.getPixel((x + dx).toInt(), (y + dy).toInt()).let { android.graphics.Color.red(it) > 200 && android.graphics.Color.green(it) < 90 }
            /** Su un emulatore carico il contorno arriva dopo: si guarda finché non è come deve. */
            fun soon(f: (Bitmap) -> Boolean): Boolean { val t = SystemClock.uptimeMillis() + 8000; while (!f(look())) { if (SystemClock.uptimeMillis() > t) return false; SystemClock.sleep(200) }; return true }
            val a = look(); val k = r * .5f; assertTrue("la punta si vede piena, larga $r", red(a, 0f, 0f) && red(a, k, -k)); assertFalse("ed è di taglio", red(a, k, k)); assertEquals("sulla tela non resta niente", 0, ed.engine.state.value.let { if (it.canUndo) 1 else 0 })
            ins.runOnMainSync { ed.setCfg(Tool.BRUSH, ToolCfg("china", 1f, 1f)); ed.prefs = ed.prefs.copy(ringPress = .2f) }; send(MotionEvent.ACTION_HOVER_MOVE, x, y); SystemClock.sleep(600); shot("nib2"); val w = ed.diameter() / 2 * ed.view.scale; val b = look(); assertTrue(red(b, 0f, 0f)); assertFalse("a mano leggera è più stretta", red(b, w * .7f, 0f))
            ins.runOnMainSync { ed.prefs = ed.prefs.copy(ringPress = 1f) }; send(MotionEvent.ACTION_HOVER_MOVE, x, y); assertTrue("premendo è larga $w", soon { red(it, w * .7f, 0f) })
            ins.runOnMainSync { ed.prefs = ed.prefs.copy(ringFill = false) }; send(MotionEvent.ACTION_HOVER_MOVE, x, y); assertTrue("spenta resta il contorno", soon { !red(it, 0f, 0f) }); send(MotionEvent.ACTION_HOVER_EXIT, x, y)
        } finally { val id = ed.openId; ins.runOnMainSync { ed.prefs = was; ed.chooseTint(tint); old.forEach { (t, c) -> ed.setCfg(t, c) }; ed.close() }; val stop = SystemClock.uptimeMillis() + 20000; while (ed.openId != null && SystemClock.uptimeMillis() < stop) SystemClock.sleep(100)
            repeat(3) { ins.waitForIdleSync(); SystemClock.sleep(300) }; if (id != null) (ins.targetContext.applicationContext as App).store.delete(id); act.finish() }
    }
}
