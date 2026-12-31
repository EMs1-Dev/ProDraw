package com.enricomika.prodraw

import android.app.Application
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.test.runner.AndroidJUnitRunner
import kotlin.concurrent.thread

/** Le prove cercano i comandi per nome, in italiano, qualunque lingua abbia il dispositivo. Se qualcosa si ferma, scrive dove: di suo Android dice solo che l'app non risponde. */
class ItalianRunner : AndroidJUnitRunner() {
    override fun newApplication(cl: ClassLoader?, name: String?, context: Context?): Application { Lang.forced = "it"; return super.newApplication(cl, name, context) }

    override fun onStart() { val tests = Thread.currentThread(); val main = Looper.getMainLooper().thread; val h = Handler(Looper.getMainLooper())
        thread(isDaemon = true, name = "guardia") { var back = SystemClock.uptimeMillis(); var top = ""; var since = back; h.post { back = SystemClock.uptimeMillis() }; var asked = SystemClock.uptimeMillis()
            while (true) { SystemClock.sleep(1000); val now = SystemClock.uptimeMillis(); if (back >= asked) { asked = now; h.post { back = SystemClock.uptimeMillis() } } else if (now - asked > 2500) Log.i("ProDraw", "interfaccia ferma da ${now - asked} ms: ${where(main)}")
                val t = where(tests); if (t != top) { top = t; since = now } else if (now - since > 15000) { Log.i("ProDraw", "prova ferma: $t"); since = now } } }
        super.onStart() }
    private fun where(t: Thread) = t.stackTrace.filter { !it.className.startsWith("java.lang.reflect") }.take(45).joinToString(" < ") { it.className.substringAfterLast('.') + "." + it.methodName + ":" + it.lineNumber }
}
