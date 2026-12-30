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
import kotlin.math.abs
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Le funzioni della 0.18 viste sui pixel, e ciò che resta di loro nel salvataggio. */
@RunWith(AndroidJUnit4::class)
class SpinTest {
    private val ins = InstrumentationRegistry.getInstrumentation(); private val e get() = (ins.targetContext.applicationContext as App).engine
    private val plain = Brush("t", "t", "t", values = mapOf(P.STREAMLINE to 0f, P.SPACING to .1f, P.PRESS_SIZE to 0f, P.HARDNESS to 1f)); private val flat = plain.with(P.ROUNDNESS, .15f)
    private fun sheet(b: Brush, d: Float, vararg l: Scrawl, color: Int = -1): Bitmap { var r: Bitmap? = null; val w = CountDownLatch(1); e.sketch(b, 420, 120, color, lines = l.toList(), diameter = d) { r = it; w.countDown() }; assertTrue(w.await(60, TimeUnit.SECONDS)); return r!! }
    private fun spot(x: Float) = Scrawl(listOf(Pt(x, 60f, 1f)), true)
    private fun line(lean: Float = 0f, down: Boolean = false) = Scrawl((0..40).map { if (down) Pt(210f, 10f + it * 2.5f, 1f, lean, t = it * 8L) else Pt(20f + it * 9, 60f, 1f, lean, t = it * 8L) }, true)
    private fun Bitmap.tall(x: IntRange) = (0 until height).count { y -> x.any { Color.alpha(getPixel(it, y)) > 60 } }
    private fun Bitmap.wide(y: Int) = (0 until width).count { Color.alpha(getPixel(it, y)) > 60 }

    @Test fun flatTipsLandTurnedEachTime() { val all = (0..5).map { spot(40f + it * 66) }.toTypedArray(); fun talls(b: Brush) = sheet(b, 60f, *all).let { m -> (0..5).map { m.tall(40 + it * 66 - 32..40 + it * 66 + 32) } }
        assertEquals("tutte uguali", 1, talls(flat).distinct().size); val t = talls(flat.with(P.SPIN_S, 1f)); assertTrue("$t", t.max() - t.min() > 15) }

    @Test fun theLineTurnsTheTipByDegrees() { fun w(k: Float) = sheet(flat.with(P.FOLLOW, k), 60f, line(down = true)).wide(60)
        val (none, half, full) = listOf(w(0f), w(.5f), w(1f)); assertTrue("$none $half $full", none > 50 && half in 30..48 && full < 16); assertEquals("al contrario una riga dritta è uguale", full.toFloat(), w(-1f).toFloat(), 3f) }

    @Test fun strokesGetOnlyDarkerOrOnlyLighter() { val c = 0xFF808080.toInt(); val lit = sheet(plain.with(P.LIGHT_J, .8f), 40f, line(), color = c); val dim = sheet(plain.with(P.DARK_J, .8f), 40f, line(), color = c)
        fun reds(m: Bitmap) = (40..380).map { Color.red(m.getPixel(it, 60)) }
        assertTrue(reds(lit).min() >= 124 && reds(lit).max() > 160); assertTrue(reds(dim).max() <= 132 && reds(dim).min() < 96) }

    @Test fun wetPaintSticksLeaning() { val b = plain.with(P.WET, 1f).driveBy(P.ATTACK, Drive.TILT); fun a(lean: Float) = Color.alpha(sheet(b, 40f, line(lean)).getPixel(200, 60))
        val up = a(0f); val down = a(1.3f); assertTrue("$up $down", down > 200 && up < down * .6f) }

    @Test fun everyNewSettingIsKept() { val b = plain.with(P.FOLLOW, -.4f).with(P.SPIN_S, 1f).with(P.LIGHT_J, .1f).with(P.DARK_J, .2f).with(P.LIGHT_S, .3f).with(P.DARK_S, .4f).driveBy(P.ATTACK, Drive.TILT).driveBy(P.DARK_J, Drive.LIGHT).with(P.MATTER, 1f).split(true).with(P.ROUGH_SCALE, 3f).copy(burr = "tela"); val r = Settings.brush(Settings.json(b)); assertEquals(b, r)
        assertFalse("chi non la usa non la salva", Settings.json(plain).has("burr")); assertEquals(1f, Settings.brush(Settings.json(plain.with(P.FOLLOW, 1f)))[P.FOLLOW]) }
}
