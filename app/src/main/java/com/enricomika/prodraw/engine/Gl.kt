package com.enricomika.prodraw.engine

import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.opengl.GLES30.*
import android.view.Surface
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

enum class Fmt(val internal: Int, val format: Int, val type: Int, val bpp: Int) {
    RGBA8(GL_RGBA8, GL_RGBA, GL_UNSIGNED_BYTE, 4),
    RGBA16F(GL_RGBA16F, GL_RGBA, GL_HALF_FLOAT, 8),
    RG16F(GL_RG16F, GL_RG, GL_HALF_FLOAT, 4),
    R8(GL_R8, GL_RED, GL_UNSIGNED_BYTE, 1),
    /** Interi: servono a portare numeri esatti, qui le coordinate di una texture. */
    RG32UI(GL_RG32UI, GL_RG_INTEGER, GL_UNSIGNED_INT, 8),
}

/** Texture con il suo framebuffer. La riga 0 è sempre il bordo alto della tela. */
class Tex(val w: Int, val h: Int, val fmt: Fmt, linear: Boolean = true, val mips: Boolean = false, repeat: Boolean = false) {
    val id: Int
    val fbo: Int by lazy {
        val a = IntArray(1); glGenFramebuffers(1, a, 0)
        glBindFramebuffer(GL_FRAMEBUFFER, a[0])
        glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, id, 0)
        hasFbo = true
        a[0]
    }
    private var hasFbo = false

    init {
        val a = IntArray(1); glGenTextures(1, a, 0); id = a[0]
        glBindTexture(GL_TEXTURE_2D, id)
        val levels = if (mips) 32 - Integer.numberOfLeadingZeros(maxOf(w, h)) else 1
        glTexStorage2D(GL_TEXTURE_2D, levels, fmt.internal, w, h)
        val f = if (linear) GL_LINEAR else GL_NEAREST
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, if (mips) GL_LINEAR_MIPMAP_LINEAR else f)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, f)
        val wrap = if (repeat) GL_REPEAT else GL_CLAMP_TO_EDGE
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, wrap)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, wrap)
    }

    fun bindFbo() { glBindFramebuffer(GL_FRAMEBUFFER, fbo); glViewport(0, 0, w, h) }

    fun clear(r: Float = 0f, g: Float = 0f, b: Float = 0f, a: Float = 0f, rect: IRect? = null) {
        bindFbo()
        if (rect != null) { glEnable(GL_SCISSOR_TEST); glScissor(rect.l, rect.t, rect.w, rect.h) } else glDisable(GL_SCISSOR_TEST)
        glClearColor(r, g, b, a); glClear(GL_COLOR_BUFFER_BIT)
        glDisable(GL_SCISSOR_TEST)
    }

    fun upload(x: Int, y: Int, w: Int, h: Int, data: ByteBuffer) {
        glBindTexture(GL_TEXTURE_2D, id)
        glPixelStorei(GL_UNPACK_ALIGNMENT, 1)
        glTexSubImage2D(GL_TEXTURE_2D, 0, x, y, w, h, fmt.format, fmt.type, data)
    }

    fun genMips() { glBindTexture(GL_TEXTURE_2D, id); glGenerateMipmap(GL_TEXTURE_2D) }

    fun copyFrom(src: Tex, r: IRect = IRect(0, 0, minOf(w, src.w), minOf(h, src.h))) {
        if (r.isEmpty) return
        val sf = src.fbo; val df = fbo
        glDisable(GL_SCISSOR_TEST)
        glBindFramebuffer(GL_READ_FRAMEBUFFER, sf)
        glBindFramebuffer(GL_DRAW_FRAMEBUFFER, df)
        glBlitFramebuffer(r.l, r.t, r.r, r.b, r.l, r.t, r.r, r.b, GL_COLOR_BUFFER_BIT, GL_NEAREST)
    }

    /** Copia la zona [r] di [src] nell'angolo di questa texture, anche tra formati diversi. */
    fun grab(src: Tex, r: IRect) {
        val sf = src.fbo; val df = fbo; glDisable(GL_SCISSOR_TEST)
        glBindFramebuffer(GL_READ_FRAMEBUFFER, sf); glBindFramebuffer(GL_DRAW_FRAMEBUFFER, df)
        glBlitFramebuffer(r.l, r.t, r.r, r.b, 0, 0, r.w, r.h, GL_COLOR_BUFFER_BIT, GL_NEAREST)
    }

    fun release() {
        if (hasFbo) glDeleteFramebuffers(1, intArrayOf(fbo), 0)
        glDeleteTextures(1, intArrayOf(id), 0)
    }
}

data class IRect(val l: Int, val t: Int, val r: Int, val b: Int) {
    val w get() = r - l
    val h get() = b - t
    val isEmpty get() = r <= l || b <= t
    fun union(o: IRect) = if (isEmpty) o else if (o.isEmpty) this else IRect(minOf(l, o.l), minOf(t, o.t), maxOf(r, o.r), maxOf(b, o.b))
    fun clip(w: Int, h: Int) = IRect(l.coerceIn(0, w), t.coerceIn(0, h), r.coerceIn(0, w), b.coerceIn(0, h))
    fun grow(n: Int) = IRect(l - n, t - n, r + n, b + n)

    companion object { val EMPTY = IRect(0, 0, 0, 0) }
}

class Program(vs: String, fs: String) {
    val id = glCreateProgram()
    private val locs = HashMap<String, Int>()

    init {
        val v = shader(GL_VERTEX_SHADER, vs); val f = shader(GL_FRAGMENT_SHADER, fs)
        glAttachShader(id, v); glAttachShader(id, f); glLinkProgram(id)
        val ok = IntArray(1); glGetProgramiv(id, GL_LINK_STATUS, ok, 0)
        check(ok[0] != 0) { "link: " + glGetProgramInfoLog(id) }
        glDeleteShader(v); glDeleteShader(f)
    }

    private fun shader(type: Int, src: String): Int {
        val s = glCreateShader(type); glShaderSource(s, src); glCompileShader(s)
        val ok = IntArray(1); glGetShaderiv(s, GL_COMPILE_STATUS, ok, 0)
        check(ok[0] != 0) { "shader: " + glGetShaderInfoLog(s) + "\n" + src.lines().mapIndexed { i, l -> "${i + 1}: $l" }.joinToString("\n") }
        return s
    }

    fun use(): Program { glUseProgram(id); return this }
    private fun loc(n: String) = locs.getOrPut(n) { glGetUniformLocation(id, n) }
    fun i(n: String, v: Int) = apply { glUniform1i(loc(n), v) }
    fun i(n: String, v: Boolean) = i(n, if (v) 1 else 0)
    fun iv(n: String, a: Int, b: Int) = apply { glUniform2i(loc(n), a, b) }
    fun f(n: String, v: Float) = apply { glUniform1f(loc(n), v) }
    fun f(n: String, a: Float, b: Float) = apply { glUniform2f(loc(n), a, b) }
    fun f(n: String, a: Float, b: Float, c: Float) = apply { glUniform3f(loc(n), a, b, c) }
    fun f(n: String, a: Float, b: Float, c: Float, d: Float) = apply { glUniform4f(loc(n), a, b, c, d) }
    fun fv(n: String, v: FloatArray) = apply { glUniform1fv(loc(n), v.size, v, 0) }
    fun v2(n: String, v: FloatArray) = apply { glUniform2fv(loc(n), v.size / 2, v, 0) }
    fun v3(n: String, v: FloatArray) = apply { glUniform3fv(loc(n), v.size / 3, v, 0) }
    fun v4(n: String, v: FloatArray) = apply { glUniform4fv(loc(n), v.size / 4, v, 0) }
    fun m3(n: String, v: FloatArray) = apply { glUniformMatrix3fv(loc(n), 1, false, v, 0) }
    fun tex(n: String, unit: Int, t: Tex?) = apply {
        glActiveTexture(GL_TEXTURE0 + unit); glBindTexture(GL_TEXTURE_2D, t?.id ?: 0); glUniform1i(loc(n), unit)
        glActiveTexture(GL_TEXTURE0)
    }
}

/** Buffer dinamico di float per timbri e maglie. */
class DynBuffer {
    val id: Int
    private var fb: FloatBuffer = alloc(4096)
    init { val a = IntArray(1); glGenBuffers(1, a, 0); id = a[0] }
    private fun alloc(n: Int) = ByteBuffer.allocateDirect(n * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
    fun set(data: FloatArray, n: Int) {
        if (fb.capacity() < n) fb = alloc(n * 2)
        fb.clear(); fb.put(data, 0, n); fb.flip()
        glBindBuffer(GL_ARRAY_BUFFER, id)
        glBufferData(GL_ARRAY_BUFFER, n * 4, fb, GL_STREAM_DRAW)
    }
}

/** Contesto EGL proprio: resta vivo anche senza una superficie a schermo. */
class Egl {
    private val display: EGLDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
    private val config: EGLConfig
    private val context: EGLContext
    private val pbuffer: EGLSurface
    private var window: EGLSurface? = null

    init {
        val v = IntArray(2); check(EGL14.eglInitialize(display, v, 0, v, 1)) { "eglInitialize" }
        val cfgs = arrayOfNulls<EGLConfig>(1); val n = IntArray(1)
        EGL14.eglChooseConfig(display, intArrayOf(
            EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_RENDERABLE_TYPE, EGLExt.EGL_OPENGL_ES3_BIT_KHR,
            EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT or EGL14.EGL_PBUFFER_BIT, EGL14.EGL_NONE), 0, cfgs, 0, 1, n, 0)
        config = checkNotNull(cfgs[0]) { com.enricomika.prodraw.tr("Nessuna configurazione OpenGL ES 3") }
        context = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT,
            intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE), 0)
        check(context != EGL14.EGL_NO_CONTEXT) { "eglCreateContext" }
        pbuffer = EGL14.eglCreatePbufferSurface(display, config, intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0)
        EGL14.eglMakeCurrent(display, pbuffer, pbuffer, context)
    }

    val hasWindow get() = window != null

    private val canP3 = (EGL14.eglQueryString(display, EGL14.EGL_EXTENSIONS) ?: "").contains("EGL_EXT_gl_colorspace_display_p3_passthrough")
    /** Vero se i pixel scritti nella finestra vengono letti dallo schermo come Display P3. */
    var p3 = false; private set
    /** Quello che era stato chiesto: può non essere disponibile. */
    var wide = false; private set

    fun attach(s: Surface, wide: Boolean) {
        detach(); this.wide = wide
        fun make(a: IntArray) = EGL14.eglCreateWindowSurface(display, config, s, a, 0)?.takeIf { it != EGL14.EGL_NO_SURFACE }
        var w = if (wide && canP3) make(intArrayOf(EGL_GL_COLORSPACE, DISPLAY_P3_PASSTHROUGH, EGL14.EGL_NONE)) else null
        p3 = w != null; if (w == null) { EGL14.eglGetError(); w = make(intArrayOf(EGL14.EGL_NONE)) }
        if (w == null) { EGL14.eglGetError(); return }
        window = w
        EGL14.eglMakeCurrent(display, w, w, context)
    }

    fun detach() {
        EGL14.eglMakeCurrent(display, pbuffer, pbuffer, context)
        window?.let { EGL14.eglDestroySurface(display, it) }
        window = null
    }

    // ---- secondo schermo ----
    private var monitor: EGLSurface? = null
    val hasMonitor get() = monitor != null
    fun attachMonitor(s: Surface) { detachMonitor(); monitor = EGL14.eglCreateWindowSurface(display, config, s, intArrayOf(EGL14.EGL_NONE), 0)?.takeIf { it != EGL14.EGL_NO_SURFACE }; if (monitor == null) EGL14.eglGetError()
        // Non deve mai far aspettare la penna.
        onMonitor(false) { EGL14.eglSwapInterval(display, 0) } }
    fun detachMonitor() { monitor?.let { EGL14.eglDestroySurface(display, it) }; monitor = null }
    /** Esegue [f] disegnando sul secondo schermo, poi torna al primo. */
    fun onMonitor(show: Boolean = true, f: () -> Unit) { val m = monitor ?: return; if (!EGL14.eglMakeCurrent(display, m, m, context)) { EGL14.eglGetError(); return }
        try { f(); if (show) EGL14.eglSwapBuffers(display, m) } finally { val w = window ?: pbuffer; EGL14.eglMakeCurrent(display, w, w, context) } }

    /** Falso se il sistema ha tolto il contesto e bisogna ricrearlo. */
    fun swap(): Boolean {
        val w = window ?: return true
        if (EGL14.eglSwapBuffers(display, w)) return true
        return EGL14.eglGetError() != EGL14.EGL_CONTEXT_LOST
    }

    fun release() {
        EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
        window?.let { EGL14.eglDestroySurface(display, it) }; detachMonitor()
        EGL14.eglDestroySurface(display, pbuffer)
        EGL14.eglDestroyContext(display, context)
    }

    private companion object { const val EGL_GL_COLORSPACE = 0x309D; const val DISPLAY_P3_PASSTHROUGH = 0x3490 }
}

/** Tabella colore tridimensionale (RGBA, lato [n]). */
class Lut3(data: ByteArray, n: Int) {
    val id: Int
    init {
        val a = IntArray(1); glGenTextures(1, a, 0); id = a[0]; glBindTexture(GL_TEXTURE_3D, id)
        for (p in intArrayOf(GL_TEXTURE_MIN_FILTER, GL_TEXTURE_MAG_FILTER)) glTexParameteri(GL_TEXTURE_3D, p, GL_LINEAR)
        for (p in intArrayOf(GL_TEXTURE_WRAP_S, GL_TEXTURE_WRAP_T, GL_TEXTURE_WRAP_R)) glTexParameteri(GL_TEXTURE_3D, p, GL_CLAMP_TO_EDGE)
        val bb = ByteBuffer.allocateDirect(data.size); bb.put(data); bb.flip(); glPixelStorei(GL_UNPACK_ALIGNMENT, 1)
        glTexImage3D(GL_TEXTURE_3D, 0, GL_RGBA8, n, n, n, 0, GL_RGBA, GL_UNSIGNED_BYTE, bb)
    }
    fun bind(p: Program, name: String, unit: Int) { glActiveTexture(GL_TEXTURE0 + unit); glBindTexture(GL_TEXTURE_3D, id); p.i(name, unit); glActiveTexture(GL_TEXTURE0) }
    fun release() = glDeleteTextures(1, intArrayOf(id), 0)
}
