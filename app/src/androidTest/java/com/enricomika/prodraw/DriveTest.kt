package com.enricomika.prodraw

import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.enricomika.prodraw.brush.*
import com.enricomika.prodraw.engine.*
import com.enricomika.prodraw.io.Settings
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Le funzioni della 0.17 viste sui pixel, e ciò che resta di loro nel salvataggio. */
@RunWith(AndroidJUnit4::class)
class DriveTest {
    private val ins = InstrumentationRegistry.getInstrumentation(); private val app get() = ins.targetContext.applicationContext as App; private val e get() = app.engine
    private val plain = Brush("t", "t", "t", values = mapOf(P.STREAMLINE to 0f, P.SPACING to .1f, P.PRESS_SIZE to 0f, P.HARDNESS to 1f))
    private fun sheet(b: Brush, d: Float, vararg l: Scrawl): Bitmap { var r: Bitmap? = null; val w = CountDownLatch(1); e.sketch(b, 420, 120, -1, lines = l.toList(), diameter = d) { r = it; w.countDown() }; assertTrue(w.await(60, TimeUnit.SECONDS)); return r!! }
    private fun line(p: Float = 1f, lean: Float = 0f) = Scrawl((0..40).map { Pt(20f + it * 9, 60f, p, lean, t = it * 8L) }, true)
    private fun Bitmap.tall() = (0 until height).count { y -> (0 until width).any { Color.alpha(getPixel(it, y)) > 60 } }

    @Test fun theLineSpreadsOnlyWhenAsked() { val b = plain.with(P.JITTER, 4f); val wide = sheet(b, 14f, line()).tall(); assertTrue("$wide", wide > 40)
        val t = b.driveBy(P.JITTER, Drive.TILT); assertTrue(sheet(t, 14f, line()).tall() < 18); assertTrue(sheet(t, 14f, line(lean = 1.3f)).tall() > wide * .8f); val p = b.driveBy(P.JITTER, Drive.PRESS); assertTrue(sheet(p, 14f, line(.1f)).tall() < 22); assertTrue(sheet(p, 14f, line()).tall() > wide * .8f) }

    @Test fun grainAppearsWithThePressure() { val b = plain.copy(grain = "tela").with(P.GRAIN_DEPTH, 1f).with(P.GRAIN_CONTRAST, 3f).driveBy(P.GRAIN_DEPTH, Drive.PRESS)
        fun holes(p: Float) = sheet(b, 40f, line(p)).let { m -> (50..70).sumOf { y -> (60..360).count { Color.alpha(m.getPixel(it, y)) < 200 } } }
        assertEquals("a mano leggera è pieno", 0, holes(0f)); assertTrue("${holes(1f)}", holes(1f) > 200) }

    @Test fun everyNewSettingIsKept() { val two = plain.copy(dual = plain.driveBy(P.COUNT, Drive.LIGHT)); val b = two.with(P.TAPER_LINK, 1f).with(P.TOUCH_LINK, 1f).easeTo(P.PRESS_SIZE, .3f).easeTo(P.PRESS_OPACITY, 0f).driveBy(P.JITTER, Drive.PRESS).driveBy(P.HUE_J, Drive.TILT).leanTo(P.HUE_J, 50f).startAt(Tool.ERASER, .8f, .4f).startAt(Tool.SMUDGE, .1f, .9f)
        val r = Settings.brush(JSONObject(Settings.json(b).toString())); assertEquals(b.eases, r.eases); assertEquals(b.drives, r.drives); assertEquals(b.leans, r.leans); assertEquals(b.starts, r.starts); assertEquals(b.dual!!.drives, r.dual!!.drives); assertTrue(r.on(P.TAPER_LINK) && r.on(P.TOUCH_LINK))
        val back = Settings.brush(Settings.json(b.copy(back = plain))).back!!; assertTrue(back.eases.isEmpty() && back.drives.isEmpty() && back.starts.isEmpty())
        // Un pennello di prima, e uno con valori senza senso.
        val old = Settings.json(plain); assertFalse(old.has("eases") || old.has("drives") || old.has("starts")); assertEquals(plain.start(Tool.ERASER), Settings.brush(old).start(Tool.ERASER))
        val odd = Settings.json(plain).put("eases", JSONObject("{\"PRESS_SIZE\":9,\"BOH\":1,\"PRESS_FLOW\":\"x\"}")).put("drives", JSONObject("{\"JITTER\":\"LUNA\",\"SPACING\":\"PRESS\",\"COUNT\":\"PRESS\"}")).put("starts", JSONObject("{\"ERASER\":[5],\"SMUDGE\":[7,-1],\"BRUSH\":[0,0]}")); val o = Settings.brush(odd)
        assertEquals(mapOf(P.PRESS_SIZE to 1f), o.eases); assertEquals(mapOf(P.COUNT to Drive.PRESS), o.drives); assertEquals(mapOf(Tool.SMUDGE to (1f to .01f)), o.starts) }
}
