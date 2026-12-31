package com.enricomika.prodraw

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.opengl.GLES11Ext
import android.opengl.GLES30.*
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import android.os.Bundle
import android.view.Gravity
import android.view.MotionEvent
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.enricomika.prodraw.engine.Fmt
import com.enricomika.prodraw.engine.Mesh
import com.enricomika.prodraw.engine.Program
import com.enricomika.prodraw.engine.Scene
import com.enricomika.prodraw.engine.reliefOf
import com.enricomika.prodraw.engine.wrap
import com.enricomika.prodraw.engine.Shaders
import com.enricomika.prodraw.engine.Tex
import com.enricomika.prodraw.io.Finish
import com.enricomika.prodraw.ui.Icons
import com.enricomika.prodraw.ui.PillButton
import com.enricomika.prodraw.ui.PillRow
import com.enricomika.prodraw.ui.ProTheme
import com.google.ar.core.Anchor
import com.google.ar.core.ArCoreApk
import com.google.ar.core.Config
import com.google.ar.core.Coordinates2d
import com.google.ar.core.Frame
import com.google.ar.core.LightEstimate
import com.google.ar.core.Plane
import com.google.ar.core.Session
import com.google.ar.core.TrackingState
import com.google.ar.core.exceptions.CameraNotAvailableException
import com.google.ar.core.exceptions.UnavailableDeviceNotCompatibleException
import com.google.ar.core.exceptions.UnavailableUserDeclinedInstallationException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.ConcurrentLinkedQueue
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.atan2
import kotlin.math.hypot

/** Quello che la realtà aumentata deve mostrare: una copia, indipendente dal disegno aperto. */
class ArSheet(val colors: Bitmap, val finish: Finish, val shown: Boolean = true)
class ArScene(val mesh: Mesh, val sheets: List<ArSheet>, val light: Scene = Scene()) { companion object { @Volatile var now: ArScene? = null } }

/** Il modello appoggiato su una superficie vera, vista dalla fotocamera. Un tocco lo mette, un dito lo sposta, due lo ingrandiscono e lo girano. */
class ArActivity : ComponentActivity(), GLSurfaceView.Renderer {
    private var session: Session? = null
    private var asked = false
    private var hint by mutableStateOf(tr("Preparo la fotocamera…"))
    private var blocked = false
    private lateinit var view: GLSurfaceView
    private val scene = ArScene.now
    private val camera = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> if (!ok) stop(tr("Per vedere il modello nella stanza serve il permesso della fotocamera. Puoi concederlo dalle impostazioni del dispositivo.")) }

    override fun onCreate(state: Bundle?) {
        androidx.activity.SystemBarStyle.dark(0).let { enableEdgeToEdge(it, it) }; super.onCreate(state); if (scene == null) { finish(); return }
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        view = GLSurfaceView(this).apply { preserveEGLContextOnPause = true; setEGLContextClientVersion(3); setEGLConfigChooser(8, 8, 8, 8, 16, 0); setRenderer(this@ArActivity); setOnTouchListener { _, e -> touch(e); true } }
        setContent { ProTheme(false) { Box(Modifier.fillMaxSize()) { AndroidView({ FrameLayout(it).apply { addView(view, FrameLayout.LayoutParams(-1, -1, Gravity.CENTER)) } }, Modifier.fillMaxSize())
            Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(12.dp)) {
                PillRow(Modifier.align(Alignment.TopStart)) { PillButton(Icons.Close, tr("Chiudi la realtà aumentata")) { finish() }; if (placed) PillButton(Icons.Reset, tr("Rimetti da capo")) { commands += { anchor?.detach(); anchor = null; grow = 1f; spin = 0f; placed = false } }; if (placed && scene?.light?.take?.let { it >= 0 } == true) PillButton(if (playing) Icons.Pause else Icons.Play, if (playing) tr("Ferma") else tr("Riproduci")) { playing = !playing } }
                if (hint.isNotEmpty()) PillRow(Modifier.align(Alignment.BottomCenter)) { Text(hint, Modifier.padding(horizontal = 16.dp, vertical = 9.dp), fontSize = 14.sp) } } } } }
    }

    private fun stop(why: String) { blocked = true; hint = why }

    override fun onResume() { super.onResume(); if (scene == null || blocked) return; view.onResume()
        if (session == null) {
            // Il permesso si chiede solo se il dispositivo può davvero fare qualcosa con la fotocamera.
            val can = ArCoreApk.getInstance().checkAvailability(this)
            if (can.isTransient) { view.postDelayed({ if (!isFinishing && session == null) { onResume() } }, 250); return }
            if (can.isUnsupported) return stop(tr("Questo dispositivo non supporta la realtà aumentata di Google (ARCore)."))
            if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) { if (!asked2) { asked2 = true; camera.launch(Manifest.permission.CAMERA) }; return }
            try { if (ArCoreApk.getInstance().requestInstall(this, !asked) == ArCoreApk.InstallStatus.INSTALL_REQUESTED) { asked = true; return }
                session = Session(this).also { s -> s.configure(Config(s).apply { planeFindingMode = Config.PlaneFindingMode.HORIZONTAL; lightEstimationMode = Config.LightEstimationMode.AMBIENT_INTENSITY; updateMode = Config.UpdateMode.LATEST_CAMERA_IMAGE; focusMode = Config.FocusMode.AUTO }) }
            } catch (e: Exception) { return stop(when (e) { is UnavailableDeviceNotCompatibleException -> tr("Questo dispositivo non supporta la realtà aumentata di Google (ARCore)."); is UnavailableUserDeclinedInstallationException -> tr("Per la realtà aumentata serve Google Play Services per AR."); is com.google.ar.core.exceptions.FatalException -> tr("Non riesco a installare Google Play Services per AR. Prova a installarlo dal Play Store e riapri."); is com.google.ar.core.exceptions.CameraNotAvailableException -> tr("La fotocamera è già in uso da un'altra app."); else -> tr("La realtà aumentata non è disponibile su questo dispositivo.") }) }
        }
        try { session!!.resume(); running = true; hint = LOOK } catch (e: CameraNotAvailableException) { session = null; stop(tr("La fotocamera è occupata da un'altra app.")) }
    }
    private var asked2 = false

    override fun onPause() { super.onPause(); if (scene == null) return; running = false; view.onPause(); session?.pause() }
    override fun onDestroy() { super.onDestroy(); session?.close(); session = null; if (isFinishing) ArScene.now = null }

    // ==== gesti ====

    private val commands = ConcurrentLinkedQueue<() -> Unit>()
    private var placed by mutableStateOf(false)
    private var two = 0f to 0f
    private var downAt = 0f to 0f; private var dragging = false; private var many = false
    private fun span(e: MotionEvent): Pair<Float, Float> { val x = e.getX(1) - e.getX(0); val y = e.getY(1) - e.getY(0); return hypot(x, y) to atan2(y, x) }

    private fun touch(e: MotionEvent) { when (e.actionMasked) {
        MotionEvent.ACTION_DOWN -> { downAt = e.x to e.y; dragging = false; many = false }
        MotionEvent.ACTION_POINTER_DOWN -> { many = true; two = span(e) }
        MotionEvent.ACTION_MOVE -> if (e.pointerCount > 1) { val n = span(e); val k = n.first / two.first.coerceAtLeast(1f); val a = n.second - two.second; two = n; commands += { grow = (grow * k).coerceIn(.1f, 12f); spin -= a } }
            else if (!many && (dragging || hypot(e.x - downAt.first, e.y - downAt.second) > 12 * resources.displayMetrics.density)) { dragging = true; val x = e.x; val y = e.y; if (placed) commands += { place(x, y, false) } }
        MotionEvent.ACTION_UP -> if (!many && !dragging) { val x = e.x; val y = e.y; commands += { place(x, y, true) } } } }

    // ==== disegno, sul thread della superficie ====

    @Volatile private var running = false
    private var frame: Frame? = null
    private var anchor: Anchor? = null
    private var grow = 1f; private var spin = 0f; private var face = 0f
    private var width = 1; private var height = 1
    private var back = 0; private lateinit var backProg: Program; private lateinit var solidProg: Program; private lateinit var floorProg: Program
    private var tex: List<Tex> = emptyList(); private var shine: List<Tex?> = emptyList(); private var relief: List<Tex?> = emptyList(); private var from = 0L
    private var playing by mutableStateOf(true)
    private val bufs = IntArray(3)
    private val screen = floats(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)); private val seen = floats(FloatArray(8))
    private val base = scene?.mesh?.data?.let { d -> var m = Float.MAX_VALUE; for (i in d.indices step 8) m = minOf(m, d[i + 1]); m } ?: 0f

    private fun floats(a: FloatArray): FloatBuffer = ByteBuffer.allocateDirect(a.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().also { it.put(a); it.position(0) }

    /** Mette (o sposta) il modello sulla superficie toccata, girato verso chi guarda. */
    private fun place(x: Float, y: Float, turn: Boolean) { val f = frame ?: return; if (f.camera.trackingState != TrackingState.TRACKING) return
        val h = f.hitTest(x, y).firstOrNull { (it.trackable as? Plane)?.isPoseInPolygon(it.hitPose) == true } ?: return
        if (turn) { val p = h.hitPose; val c = f.camera.pose; face = atan2(c.tx() - p.tx(), c.tz() - p.tz()) }
        anchor?.detach(); anchor = h.createAnchor(); placed = true; hint = "" }

    override fun onSurfaceCreated(gl: GL10?, c: EGLConfig?) { val s = scene ?: return
        val t = IntArray(1); glGenTextures(1, t, 0); back = t[0]; glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, back); for (p in intArrayOf(GL_TEXTURE_MIN_FILTER, GL_TEXTURE_MAG_FILTER)) glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, p, GL_LINEAR)
        for (p in intArrayOf(GL_TEXTURE_WRAP_S, GL_TEXTURE_WRAP_T)) glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, p, GL_CLAMP_TO_EDGE)
        backProg = Program(Shaders.AR_BACK_VS, Shaders.AR_BACK_FS); solidProg = Program(Shaders.AR_VS, Shaders.AR_FS); floorProg = Program(Shaders.AR_VS, Shaders.AR_FLOOR_FS)
        fun up(b: Bitmap): Tex { val a = if (b.config == Bitmap.Config.ARGB_8888) b else b.copy(Bitmap.Config.ARGB_8888, false); val q = ByteBuffer.allocateDirect(a.rowBytes * a.height); a.copyPixelsToBuffer(q); q.flip(); return Tex(a.width, a.height, Fmt.RGBA8, mips = true).apply { upload(0, 0, w, h, q); genMips() } }
        tex = s.sheets.map { up(it.colors) }; shine = s.sheets.map { it.finish.map?.let(::up) }; relief = s.mesh.pieces.map { runCatching { reliefOf(it) }.getOrNull() }; glGenBuffers(3, bufs, 0)
        val v = floats(s.mesh.data); glBindBuffer(GL_ARRAY_BUFFER, bufs[0]); glBufferData(GL_ARRAY_BUFFER, s.mesh.data.size * 4, v, if (s.mesh.rig != null) GL_DYNAMIC_DRAW else GL_STATIC_DRAW); glBindBuffer(GL_ARRAY_BUFFER, 0)
        val i = ByteBuffer.allocateDirect(s.mesh.idx.size * 4).order(ByteOrder.nativeOrder()); i.asIntBuffer().put(s.mesh.idx); glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, bufs[1]); glBufferData(GL_ELEMENT_ARRAY_BUFFER, i.capacity(), i, GL_STATIC_DRAW); glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, 0) }

    override fun onSurfaceChanged(gl: GL10?, w: Int, h: Int) { width = w; height = h; glViewport(0, 0, w, h) }

    override fun onDrawFrame(gl: GL10?) { glClearColor(.07f, .07f, .08f, 1f); glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT); val s = session ?: return; if (!running || back == 0) return
        @Suppress("DEPRECATION") val turn = windowManager.defaultDisplay.rotation; s.setDisplayGeometry(turn, width, height); s.setCameraTextureName(back)
        val f = try { s.update() } catch (_: Exception) { return }; frame = f; while (true) (commands.poll() ?: break)()
        if (f.timestamp == 0L) return
        screen.position(0); seen.position(0); f.transformCoordinates2d(Coordinates2d.OPENGL_NORMALIZED_DEVICE_COORDINATES, screen, Coordinates2d.TEXTURE_NORMALIZED, seen); screen.position(0); seen.position(0)
        glDisable(GL_DEPTH_TEST); glDepthMask(false); backProg.use().i("uTex", 0); glActiveTexture(GL_TEXTURE0); glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, back); glEnableVertexAttribArray(0); glEnableVertexAttribArray(1)
        glVertexAttribPointer(0, 2, GL_FLOAT, false, 0, screen); glVertexAttribPointer(1, 2, GL_FLOAT, false, 0, seen); glDrawArrays(GL_TRIANGLE_STRIP, 0, 4); glDisableVertexAttribArray(0); glDisableVertexAttribArray(1)
        val c = f.camera; if (c.trackingState != TrackingState.TRACKING) { if (hint != LOST && anchor != null) runOnUiThread { hint = LOST }; return } else if (hint == LOST) runOnUiThread { hint = "" }
        val pr = FloatArray(16); val vi = FloatArray(16); val vp = FloatArray(16); c.getProjectionMatrix(pr, 0, .02f, 60f); c.getViewMatrix(vi, 0); Matrix.multiplyMM(vp, 0, pr, 0, vi, 0)
        val light = f.lightEstimate.takeIf { it.state == LightEstimate.State.VALID }?.pixelIntensity ?: .45f
        glDepthMask(true); val a = anchor
        if (a == null) { val planes = s.getAllTrackables(Plane::class.java).filter { it.trackingState == TrackingState.TRACKING && it.subsumedBy == null }; if (planes.isNotEmpty() && hint == LOOK) runOnUiThread { hint = tr("Tocca la superficie dove appoggiare il modello") }; for (p in planes) floor(p, vp); return }
        if (a.trackingState != TrackingState.TRACKING) return
        val m = FloatArray(16); a.pose.toMatrix(m, 0); val pos = floatArrayOf(m[12], m[13], m[14]); val k = SIZE * grow; Matrix.setIdentityM(m, 0); Matrix.translateM(m, 0, pos[0], pos[1], pos[2]); Matrix.rotateM(m, 0, Math.toDegrees((face + spin).toDouble()).toFloat(), 0f, 1f, 0f); Matrix.scaleM(m, 0, k, k, k)
        val sh = m.copyOf(); Matrix.translateM(m, 0, 0f, -base, 0f); quad(sh, vp)
        glEnable(GL_DEPTH_TEST); glDepthFunc(GL_LESS); val sc = scene!!
        val take = sc.mesh.rig?.takes?.getOrNull(sc.light.take); if (take != null && playing) { val now = android.os.SystemClock.uptimeMillis(); if (from == 0L) from = now; val v = floats(sc.mesh.posed(sc.light.take, wrap((now - from) / 1000f * sc.light.speed, take.seconds)).data); glBindBuffer(GL_ARRAY_BUFFER, bufs[0]); glBufferData(GL_ARRAY_BUFFER, v.capacity() * 4, v, GL_DYNAMIC_DRAW) }
        // Le luci scelte dall'utente stanno attorno al modello, dalla parte di chi l'ha appoggiato.
        solidProg.use(); sc.light.copy(follow = false).apply(solidProg, floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f), face); solidProg.f("uEye", c.pose.tx(), c.pose.ty(), c.pose.tz()).f("uBright", (.55f + light).coerceIn(.35f, 1.25f)); matrices(solidProg, m, vp)
        glBindBuffer(GL_ARRAY_BUFFER, bufs[0]); for ((i, n) in intArrayOf(3, 3, 2).withIndex()) { glEnableVertexAttribArray(i); glVertexAttribPointer(i, n, GL_FLOAT, false, 32, i * 12) }
        glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, bufs[1]); for ((k, p) in sc.mesh.pieces.withIndex()) { val q = sc.sheets[k]; if (!q.shown) continue
            solidProg.tex("uTex", 0, tex[k]).tex("uMat", 1, shine[k]).i("uHasMat", shine[k] != null).f("uFinish", q.finish.metal, q.finish.rough).tex("uRelief", 2, relief[k]).i("uHasRelief", relief[k] != null); glDrawElements(GL_TRIANGLES, p.to - p.from, GL_UNSIGNED_INT, p.from * 4) }; glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, 0); glBindBuffer(GL_ARRAY_BUFFER, 0); for (i in 0..2) glDisableVertexAttribArray(i); glDisable(GL_DEPTH_TEST) }

    private fun matrices(p: Program, m: FloatArray, vp: FloatArray) { glUniformMatrix4fv(glGetUniformLocation(p.id, "uModel"), 1, false, m, 0); glUniformMatrix4fv(glGetUniformLocation(p.id, "uVP"), 1, false, vp, 0) }

    /** Triangoli a ventaglio posati sul pavimento: x, y, z e coordinate per ogni punto. */
    private fun flat(v: FloatArray, m: FloatArray, vp: FloatArray, shadow: Boolean) { val b = floats(v); floorProg.use().i("uShadow", shadow).f("uTint", if (shadow) 0f else .55f, if (shadow) 0f else .5f, if (shadow) 0f else .42f, if (shadow) .42f else .55f); matrices(floorProg, m, vp); glEnable(GL_BLEND); glBlendEquation(GL_FUNC_ADD); glBlendFunc(GL_ONE, GL_ONE_MINUS_SRC_ALPHA)
        glEnableVertexAttribArray(0); glEnableVertexAttribArray(2); b.position(0); glVertexAttribPointer(0, 3, GL_FLOAT, false, 20, b); val uv = b.duplicate().also { it.position(3) }; glVertexAttribPointer(2, 2, GL_FLOAT, false, 20, uv); glDrawArrays(GL_TRIANGLE_FAN, 0, v.size / 5); glDisableVertexAttribArray(0); glDisableVertexAttribArray(2); glDisable(GL_BLEND) }
    private fun quad(m: FloatArray, vp: FloatArray) = flat(floatArrayOf(-1.1f, .002f, -1.1f, 0f, 0f, 1.1f, .002f, -1.1f, 1f, 0f, 1.1f, .002f, 1.1f, 1f, 1f, -1.1f, .002f, 1.1f, 0f, 1f), m, vp, true)
    private fun floor(p: Plane, vp: FloatArray) { val q = p.polygon; q.rewind(); val n = q.remaining() / 2; if (n < 3) return; val v = FloatArray(n * 5); for (i in 0 until n) { v[i * 5] = q.get(); v[i * 5 + 2] = q.get() }; val m = FloatArray(16); p.centerPose.toMatrix(m, 0); flat(v, m, vp, false) }

    private companion object { val LOOK get() = tr("Muovi piano il dispositivo per trovare un tavolo o il pavimento"); val LOST get() = tr("Ho perso la posizione: inquadra di nuovo la superficie")
        /** Metri a cui corrisponde il raggio del modello, finché non lo si ingrandisce. */
        const val SIZE = .15f }
}
