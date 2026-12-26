package com.enricomika.prodraw

import android.app.Presentation
import android.content.Context
import android.os.Bundle
import android.view.Display
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.WindowManager
import com.enricomika.prodraw.engine.Engine

/** La tela intera su un monitor o una TV, senza interfaccia. Il motore la ridisegna quando cambia. */
class Projector(c: Context, d: Display, private val engine: Engine) : Presentation(c, d) {
    override fun onCreate(savedInstanceState: Bundle?) { super.onCreate(savedInstanceState)
        // I tasti devono continuare ad arrivare al dispositivo.
        window?.addFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE)
        setContentView(SurfaceView(context).apply { holder.addCallback(object : SurfaceHolder.Callback {
            override fun surfaceCreated(h: SurfaceHolder) {}
            override fun surfaceChanged(h: SurfaceHolder, f: Int, w: Int, hh: Int) = engine.attachMonitor(h.surface, w, hh)
            override fun surfaceDestroyed(h: SurfaceHolder) = engine.detachMonitor() }) }) }
}
