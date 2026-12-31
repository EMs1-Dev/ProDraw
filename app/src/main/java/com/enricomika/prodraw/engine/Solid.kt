package com.enricomika.prodraw.engine

import android.graphics.Bitmap
import android.opengl.GLES30.*
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.BitSet
import kotlin.math.max
import kotlin.math.min

/** Le mappe di rilievo e di ombra di una parte in una texture sola: x e y della normale, ombra nel blu. */
internal fun reliefOf(p: Piece, max: Int = 4096): Tex? { if (p.relief == null && p.shade == null) return null
    fun open(b: ByteArray?): Bitmap? { if (b == null) return null; val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }; android.graphics.BitmapFactory.decodeByteArray(b, 0, b.size, o); var k = 1; while (max(o.outWidth, o.outHeight) / k > max) k *= 2; return android.graphics.BitmapFactory.decodeByteArray(b, 0, b.size, android.graphics.BitmapFactory.Options().apply { inSampleSize = k; inPremultiplied = false }) }
    val n = open(p.relief); val s = open(p.shade); val one = n ?: s ?: return null; val w = one.width; val h = one.height; val o = IntArray(w * h); if (n != null) n.getPixels(o, 0, w, 0, 0, w, h) else o.fill(0x7F7F00)
    val sh = s?.let { val t = if (it.width == w && it.height == h) it else Bitmap.createScaledBitmap(it, w, h, true); IntArray(w * h).also { q -> t.getPixels(q, 0, w, 0, 0, w, h) } }
    val bb = ByteBuffer.allocateDirect(w * h * 4); for (i in o.indices) { bb.put((o[i] shr 16).toByte()); bb.put((o[i] shr 8).toByte()); bb.put((sh?.get(i)?.shr(16) ?: 255).toByte()); bb.put(-1) }; bb.flip(); return Tex(w, h, Fmt.RGBA8, mips = true).apply { upload(0, 0, w, h, bb); genMips() } }

/**
 * Il modello sulla GPU. Ogni parte ha la sua texture; si dipinge su una, [part], ma si vedono tutte. Per dipingere si lavora nello spazio dello schermo: i timbri finiscono in [ink], grande come la finestra,
 * e da lì vengono proiettati sui punti visibili della superficie, cioè sui pixel della texture.
 * Tutto gira sul thread del motore.
 */
internal class Solid(mesh: Mesh, private val e: Engine) {
    var mesh = mesh; private set
    private val ids = IntArray(4) // vertici, triangoli, triangoli toccati, bordi
    private var ready = false
    private var borders = 0
    /** La parte che si dipinge. */
    var part = 0; set(v) { if (field == v) return; field = v; if (ready) edges(); chosen?.release(); chosen = null }
    /** Parti nascoste: non si vedono e non coprono le altre. */
    var hidden: Set<Int> = emptySet(); set(v) { field = v }
    var scene = Scene()
    /** Ciò che veste una parte: colori e materiali con i bordi delle isole allargati, il rilievo del file, e metallo e ruvidità dove nessun livello di materiale dice altro. */
    private class Dress { var pad: Tex? = null; var shine: Tex? = null; var relief: Tex? = null; var asked = false; var finish = 0f to .6f; fun release() { listOf(pad, shine, relief).forEach { it?.release() } } }
    private var dress = Array(mesh.pieces.size) { Dress() }
    /** I colori della parte [k] come si vedono. */
    fun pad(k: Int) = dress.getOrNull(k)?.pad
    fun finish(k: Int, metal: Float, rough: Float) { dress[k].finish = metal to rough }
    private fun range(k: Int) = mesh.pieces[k]
    /** Vero mentre qualcosa va appoggiato su ciò che si vede, anche dipingendo attraverso. */
    var solid = false
    /** Dipingendo attraverso, le altre parti non coprono quella attiva. */
    private val through get() = e.through && !solid && part !in hidden && mesh.pieces.size > 1
    private val shown get() = mesh.pieces.indices.filter { it !in hidden }
    private var chosen: Tex? = null
    private class Fill(val part: Int, val t: Tex)
    private val fills = ArrayList<Fill>()
    private var depth: Depth? = null; private var stage: Stage? = null
    var ink: Tex? = null; private set
    var ink2: Tex? = null; private set
    /** Il livello visto dalla finestra, per i pennelli bagnati e lo sfumino, e com'era prima del tratto. */
    var view: Tex? = null; private set
    var under: Tex? = null; private set
    private var base: Tex? = null
    /** Dove cade sulla texture ogni punto dello schermo: per le grane stese sulla superficie. */
    var spots: Tex? = null; private set
    var sw = 1; private set
    var sh = 1; private set
    private var cam = Cam()
    private var points: FloatArray? = null

    /** Profondità come texture, per sapere cosa è nascosto. */
    private class Depth(val w: Int, val h: Int) { val tex: Int; val fbo: Int
        init { val a = IntArray(1); glGenTextures(1, a, 0); tex = a[0]; glBindTexture(GL_TEXTURE_2D, tex); glTexStorage2D(GL_TEXTURE_2D, 1, GL_DEPTH_COMPONENT24, w, h); for (p in intArrayOf(GL_TEXTURE_MIN_FILTER, GL_TEXTURE_MAG_FILTER)) glTexParameteri(GL_TEXTURE_2D, p, GL_NEAREST)
            for (p in intArrayOf(GL_TEXTURE_WRAP_S, GL_TEXTURE_WRAP_T)) glTexParameteri(GL_TEXTURE_2D, p, GL_CLAMP_TO_EDGE); glGenFramebuffers(1, a, 0); fbo = a[0]; glBindFramebuffer(GL_FRAMEBUFFER, fbo); glFramebufferTexture2D(GL_FRAMEBUFFER, GL_DEPTH_ATTACHMENT, GL_TEXTURE_2D, tex, 0); glDrawBuffers(1, intArrayOf(GL_NONE), 0) }
        fun release() { glDeleteFramebuffers(1, intArrayOf(fbo), 0); glDeleteTextures(1, intArrayOf(tex), 0) } }

    /** Tela con profondità e bordi lisci; il risultato finisce in [out]. */
    private class Stage(val w: Int, val h: Int, fmt: Fmt = Fmt.RGBA8, samples: Int = 4) { val out = Tex(w, h, fmt); private val rb = IntArray(2); private val fb = IntArray(1)
        init { glGenRenderbuffers(2, rb, 0); glGenFramebuffers(1, fb, 0); glBindFramebuffer(GL_FRAMEBUFFER, fb[0])
            for ((i, f) in intArrayOf(fmt.internal, GL_DEPTH_COMPONENT24).withIndex()) { glBindRenderbuffer(GL_RENDERBUFFER, rb[i]); glRenderbufferStorageMultisample(GL_RENDERBUFFER, samples, f, w, h); glFramebufferRenderbuffer(GL_FRAMEBUFFER, if (i == 0) GL_COLOR_ATTACHMENT0 else GL_DEPTH_ATTACHMENT, GL_RENDERBUFFER, rb[i]) } }
        fun begin(r: Float, g: Float, b: Float, a: Float) { glBindFramebuffer(GL_FRAMEBUFFER, fb[0]); glViewport(0, 0, w, h); glDisable(GL_SCISSOR_TEST); glDisable(GL_BLEND); glEnable(GL_DEPTH_TEST); glDepthFunc(GL_LESS); glDepthMask(true); glClearColor(r, g, b, a); glClearDepthf(1f); glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT) }
        fun end() { glDisable(GL_DEPTH_TEST); val o = out.fbo; glBindFramebuffer(GL_READ_FRAMEBUFFER, fb[0]); glBindFramebuffer(GL_DRAW_FRAMEBUFFER, o); glBlitFramebuffer(0, 0, w, h, 0, 0, w, h, GL_COLOR_BUFFER_BIT, GL_NEAREST) }
        fun release() { glDeleteFramebuffers(1, fb, 0); glDeleteRenderbuffers(2, rb, 0); out.release() } }

    private fun buffers() { if (ready) return; ready = true; glGenBuffers(4, ids, 0)
        val v = ByteBuffer.allocateDirect(mesh.data.size * 4).order(ByteOrder.nativeOrder()); v.asFloatBuffer().put(mesh.data); glBindBuffer(GL_ARRAY_BUFFER, ids[0]); glBufferData(GL_ARRAY_BUFFER, v.capacity(), v, GL_STATIC_DRAW); glBindBuffer(GL_ARRAY_BUFFER, 0)
        indices(ids[1], mesh.idx, mesh.idx.size, GL_STATIC_DRAW); edges() }
    private fun edges() { val b = mesh.borders(part); borders = b.size; indices(ids[3], b, b.size, GL_STATIC_DRAW) }
    /** Lo stesso modello in un'altra posa. */
    fun reshape(m: Mesh) { if (m === mesh) return; mesh = m; points = null; if (!ready) return; val v = ByteBuffer.allocateDirect(m.data.size * 4).order(ByteOrder.nativeOrder()); v.asFloatBuffer().put(m.data); glBindBuffer(GL_ARRAY_BUFFER, ids[0]); glBufferData(GL_ARRAY_BUFFER, v.capacity(), v, GL_DYNAMIC_DRAW); glBindBuffer(GL_ARRAY_BUFFER, 0) }
    private fun indices(id: Int, a: IntArray, n: Int, use: Int) { val b = ByteBuffer.allocateDirect(max(1, n) * 4).order(ByteOrder.nativeOrder()); b.asIntBuffer().put(a, 0, n); glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, id); glBufferData(GL_ELEMENT_ARRAY_BUFFER, n * 4, b, use); glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, 0) }

    private fun piece(k: Int) = range(k).let { draw(1, it.to - it.from, from = it.from) }
    private fun draw(ib: Int, n: Int, mode: Int = GL_TRIANGLES, from: Int = 0) { if (n == 0) return; buffers(); glBindBuffer(GL_ARRAY_BUFFER, ids[0]); for ((i, s) in intArrayOf(3, 3, 2).withIndex()) { glEnableVertexAttribArray(i); glVertexAttribPointer(i, s, GL_FLOAT, false, 32, i * 12) }
        glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, ids[ib]); glDrawElements(mode, n, GL_UNSIGNED_INT, from * 4); glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, 0); for (i in 0..2) glDisableVertexAttribArray(i); glBindBuffer(GL_ARRAY_BUFFER, 0) }
    private fun Program.cam(c: Cam, w: Int, h: Int) = apply { val r = c.rot(); m3("uRot", floatArrayOf(r[0], r[3], r[6], r[1], r[4], r[7], r[2], r[5], r[8])); f("uC", c.cx(w, h), c.cy(w, h)); f("uS", c.scale(w, h)); f("uScreen", w.toFloat(), h.toFloat()) }

    /** Fuori dalle isole ogni pixel copia il più vicino dentro: così sulle cuciture non si vedono righe. */
    private fun padding(k: Int, w: Int, h: Int): Tex { fills.firstOrNull { it.part == k && it.t.w == w && it.t.h == h }?.let { return it.t }; if (fills.size > 3) fills.removeAt(0).t.release()
        val t = Tex(w, h, Fmt.R8).apply { clear() }; t.bindFbo(); glDisable(GL_BLEND); e.prog(Shaders.COVER_FS, Shaders.UNFOLD_VS).i("uFlat", true); piece(k)
        val cov = e.readPixels(t, IRect(0, 0, w, h)); t.release(); val o = ByteArray(w * h * 4) { -128 }; var edge = IntArray(1024); var n = 0
        fun push(a: IntArray, k: Int, v: Int): IntArray { val b = if (k == a.size) a.copyOf(k * 2) else a; b[k] = v; return b }
        for (y in 0 until h) for (x in 0 until w) { val i = y * w + x; if (cov[i].toInt() != 0 && (x > 0 && cov[i - 1].toInt() == 0 || x < w - 1 && cov[i + 1].toInt() == 0 || y > 0 && cov[i - w].toInt() == 0 || y < h - 1 && cov[i + w].toInt() == 0)) edge = push(edge, n++, i) }
        repeat(12) { var next = IntArray(max(16, n)); var m = 0
            for (q in 0 until n) { val i = edge[q]; val x = i % w; val y = i / w; for (d in 0..3) { val nx = x + intArrayOf(1, -1, 0, 0)[d]; val ny = y + intArrayOf(0, 0, 1, -1)[d]; if (nx !in 0 until w || ny !in 0 until h) continue; val j = ny * w + nx; if (cov[j].toInt() != 0) continue; cov[j] = 1
                o[j * 4] = (o[i * 4] + x - nx).toByte(); o[j * 4 + 1] = (o[i * 4 + 1] + y - ny).toByte(); next = push(next, m++, j) } }
            edge = next; n = m }
        val f = Tex(w, h, Fmt.RGBA8, linear = false); val bb = ByteBuffer.allocateDirect(o.size); bb.put(o); bb.flip(); f.upload(0, 0, w, h, bb); fills += Fill(k, f); return f }

    private fun padded(src: Tex, r: IRect, old: Tex?, k: Int = part): Tex { val f = padding(k, src.w, src.h); val t = old?.takeIf { it.w == src.w && it.h == src.h && it.fmt == src.fmt } ?: Tex(src.w, src.h, src.fmt, mips = true).also { old?.release() }
        val a = (if (t === old) r.grow(13) else IRect(0, 0, src.w, src.h)).clip(src.w, src.h); if (a.isEmpty) return t; t.bindFbo(); glDisable(GL_BLEND); e.rect(e.prog(Shaders.PAD_FS).tex("uTex", 0, src).tex("uFill", 1, f), a, t.w, t.h); t.genMips(); return t }

    /** L'immagine composta è cambiata in [r]; [mat] sono i materiali, se ce ne sono. */
    fun changed(comp: Tex, mat: Tex?, r: IRect, k: Int = part) { val d = dress[k]; d.pad = padded(comp, r, d.pad, k); if (mat != null) d.shine = padded(mat, r, d.shine, k) else { d.shine?.release(); d.shine = null } }
    /** La selezione, da mostrare sul modello. */
    var veil = .5f
    fun select(s: Tex?) { if (s != null) chosen = padded(s, IRect(0, 0, s.w, s.h), chosen) else { chosen?.release(); chosen = null } }

    fun look(c: Cam, w: Int, h: Int) { if (c != cam || w != sw || h != sh) { points = null }; if (w != sw || h != sh) { sw = w; sh = h; inks().forEach { it.release() }; ink = null; ink2 = null; view = null; under = null; spots = null; depth?.release(); depth = null; stage?.release(); stage = null }; cam = c }
    private fun inks() = listOfNotNull(ink, ink2, view, under, spots)

    private fun shade(p: Program, t: Tex, k: Int, c: Cam, w: Int, h: Int, raw: Boolean = false): Program { val d = dress[k]; if (!d.asked && !raw) { d.asked = true; d.relief = runCatching { reliefOf(range(k), min(4096, e.maxTexture)) }.getOrNull() }
        return scene.apply(p.cam(c, w, h), c.rot()).tex("uTex", 0, t).i("uFade", raw).i("uLit", c.light != 0).tex("uMat", 1, d.shine).i("uHasMat", d.shine != null).f("uFinish", d.finish.first, d.finish.second).tex("uSel", 2, null).i("uHasSel", false).tex("uRelief", 3, d.relief).i("uHasRelief", d.relief != null) }
    /** Tutte le parti in vista, con le texture di [own] al posto delle loro. Con [bg] nullo dietro resta trasparente. */
    private fun all(s: Stage, c: Cam, bg: FloatArray?, own: Map<Int, Tex>, sel: Boolean) { if (bg != null) s.begin(bg[0], bg[1], bg[2], 1f) else s.begin(0f, 0f, 0f, 0f)
        if (bg != null && scene.backdrop && c.light != 0) { glDisable(GL_DEPTH_TEST); e.rect(scene.apply(e.prog(Shaders.BACKDROP_FS), c.rot()).f("uScreen", s.w.toFloat(), s.h.toFloat()), IRect(0, 0, s.w, s.h), s.w, s.h); glEnable(GL_DEPTH_TEST) }
        for (k in shown) { val t = own[k] ?: dress[k].pad ?: continue; val p = shade(e.prog(Shaders.MODEL_FS, Shaders.MODEL_VS), t, k, c, s.w, s.h); if (sel && k == part) p.tex("uSel", 2, chosen).i("uHasSel", chosen != null).f("uVeil", veil); piece(k) }
        // La parte attiva traspare sotto quelle che la coprono: prima si trova la sua faccia più vicina, poi la si stende velata.
        if (sel && through) (own[part] ?: dress[part].pad)?.let { t -> glClear(GL_DEPTH_BUFFER_BIT); val p = shade(e.prog(Shaders.MODEL_FS, Shaders.MODEL_VS), t, part, c, s.w, s.h).tex("uSel", 2, chosen).i("uHasSel", chosen != null).f("uVeil", veil)
            glColorMask(false, false, false, false); piece(part); glColorMask(true, true, true, true); glDepthFunc(GL_LEQUAL); glEnable(GL_BLEND); glBlendEquation(GL_FUNC_ADD); glBlendColor(0f, 0f, 0f, .4f); glBlendFunc(GL_CONSTANT_ALPHA, GL_ONE_MINUS_CONSTANT_ALPHA); p.i("uHasSel", chosen != null); piece(part); glDisable(GL_BLEND); glDepthFunc(GL_LESS) }
        s.end() }
    /** Il modello con le texture attuali, in una tela grande come la finestra. */
    fun render(bg: FloatArray, sel: Boolean): Tex { val s = stage ?: Stage(sw, sh).also { stage = it }; all(s, cam, bg, emptyMap(), sel); return s.out }
    /** Un'immagine del modello di misura qualsiasi, con lo sfondo trasparente. [src]: le texture diverse da quelle che si vedono. */
    fun picture(src: Map<Int, Tex>, w: Int, h: Int, c: Cam, read: (Tex) -> Bitmap): Bitmap = film(src, w, h, c, null, read).also { cut() }

    private val reel = HashMap<Int, Tex>(); private var set: Stage? = null
    /** Come [picture], ma tiene pronte le tele per l'immagine dopo: alla fine serve [cut]. */
    fun film(src: Map<Int, Tex>, w: Int, h: Int, c: Cam, bg: FloatArray?, read: (Tex) -> Bitmap): Bitmap { for ((k, t) in src) if (k in dress.indices) reel[k] = padded(t, IRect(0, 0, t.w, t.h), reel[k], k); val s = set?.takeIf { it.w == w && it.h == h } ?: Stage(w, h).also { set?.release(); set = it }
        all(s, c, bg, src.keys.mapNotNull { k -> reel[k]?.let { k to it } }.toMap(), false); return read(s.out) }
    fun cut() { reel.values.forEach { it.release() }; reel.clear(); set?.release(); set = null }

    /** Prima di un tratto: chi si vede, e tele pulite. Con [layer] anche il livello com'è visto da qui. */
    fun begin(fmt: Fmt, two: Boolean, layer: Tex?, laid: Boolean = false) { aim()
        if (laid) { val t = spots ?: Tex(sw, sh, Fmt.RG32UI, linear = false).also { spots = it }; t.bindFbo(); glDisable(GL_SCISSOR_TEST); glDisable(GL_BLEND); glDisable(GL_DEPTH_TEST); glClearBufferuiv(GL_COLOR, 0, intArrayOf(0, 0, 0, 0), 0)
            val g = e.prog(Shaders.SPOTS_FS, Shaders.MODEL_VS).cam(cam, sw, sh); glActiveTexture(GL_TEXTURE1); glBindTexture(GL_TEXTURE_2D, depth!!.tex); g.i("uDepth", 1); glActiveTexture(GL_TEXTURE0); if (part !in hidden) piece(part) }
        ink = (ink ?: Tex(sw, sh, fmt)).also { it.clear() }; if (two) ink2 = (ink2 ?: Tex(sw, sh, fmt)).also { it.clear() }
        if (layer != null) { val b = base?.takeIf { it.w == layer.w && it.h == layer.h && it.fmt == layer.fmt } ?: Tex(layer.w, layer.h, layer.fmt).also { base?.release(); base = it }; b.copyFrom(layer)
            view?.release(); view = shot(layer, 1f, false); if (under?.fmt != layer.fmt) { under?.release(); under = Tex(sw, sh, layer.fmt) } }
    }

    /** Chi si vede da qui: serve prima di portare qualunque cosa dallo schermo alla texture. */
    fun aim() {
        val d = depth ?: Depth(sw, sh).also { depth = it }; glBindFramebuffer(GL_FRAMEBUFFER, d.fbo); glViewport(0, 0, sw, sh); glDisable(GL_BLEND); glDisable(GL_SCISSOR_TEST); glEnable(GL_DEPTH_TEST); glDepthFunc(GL_LESS); glDepthMask(true); glClearDepthf(1f); glClear(GL_DEPTH_BUFFER_BIT)
        glEnable(GL_POLYGON_OFFSET_FILL); glPolygonOffset(2f, 8f); e.prog(Shaders.NONE_FS, Shaders.MODEL_VS).cam(cam, sw, sh); for (k in if (through) listOf(part) else shown) piece(k); glDisable(GL_POLYGON_OFFSET_FILL); glDisable(GL_DEPTH_TEST)
    }

    /** [layer] visto da qui, senza luci, [k] volte più grande dello schermo. Chi lo chiede poi lo libera. */
    fun shot(layer: Tex, k: Float, mips: Boolean): Tex { val w = (sw * k).toInt(); val h = (sh * k).toInt(); val t = padded(layer, IRect(0, 0, layer.w, layer.h), null); val s = Stage(w, h, layer.fmt, if (k < 1.5f && layer.fmt == Fmt.RGBA8) 4 else 0); s.begin(0f, 0f, 0f, 0f)
        glColorMask(false, false, false, false); e.prog(Shaders.NONE_FS, Shaders.MODEL_VS).cam(cam, w, h); if (!through) for (o in shown) if (o != part) piece(o); glColorMask(true, true, true, true) // le altre parti coprono, ma non si vedono
        shade(e.prog(Shaders.MODEL_FS, Shaders.MODEL_VS), t, part, cam, w, h, true); piece(part); s.end(); t.release()
        return Tex(w, h, layer.fmt, mips = mips).also { it.copyFrom(s.out); if (mips) it.genMips(); s.release() } }

    /** Disegna su tutta la texture [dst], ma solo nei punti che da qui si vedono. */
    fun cast(fs: String, dst: Tex, over: Boolean, setup: (Program) -> Unit) { dst.bindFbo(); glDisable(GL_SCISSOR_TEST); if (over) { glEnable(GL_BLEND); glBlendEquation(GL_FUNC_ADD); glBlendFunc(GL_ONE, GL_ONE_MINUS_SRC_ALPHA) } else glDisable(GL_BLEND)
        val g = e.prog(fs, Shaders.UNFOLD_VS).cam(cam, sw, sh).i("uFlat", false); glActiveTexture(GL_TEXTURE1); glBindTexture(GL_TEXTURE_2D, depth!!.tex); g.i("uDepth", 1); glActiveTexture(GL_TEXTURE0); setup(g); if (part !in hidden) piece(part); glDisable(GL_BLEND) }
    fun wipe() { ink?.clear(); ink2?.clear() }

    /** Porta sulla texture ciò che è stato dipinto in [area] dello schermo. Segna i riquadri toccati e restituisce la zona cambiata. */
    fun project(area: IRect, w: Int, h: Int, cols: Int, touched: BitSet, targets: List<Pair<Tex, Tex>>, wet: Boolean, sel: Tex?, from: V? = null): IRect {
        val p = points ?: cam.project(mesh, sw, sh).also { points = it }; val ix = mesh.idx; val d = mesh.data; var list = IntArray(3072); var n = 0; var l = w; var t = h; var r = 0; var b = 0
        if (part !in hidden) for (k in range(part).from until range(part).to step 3) { val a = ix[k]; val c = ix[k + 1]; val f = ix[k + 2]; val x0 = p[a * 3]; val x1 = p[c * 3]; val x2 = p[f * 3]; if (max(x0, max(x1, x2)) < area.l || min(x0, min(x1, x2)) > area.r) continue; val y0 = p[a * 3 + 1]; val y1 = p[c * 3 + 1]; val y2 = p[f * 3 + 1]; if (max(y0, max(y1, y2)) < area.t || min(y0, min(y1, y2)) > area.b) continue
            if (n + 3 > list.size) list = list.copyOf(n * 2); list[n++] = a; list[n++] = c; list[n++] = f
            val u0 = d[a * 8 + 6]; val u1 = d[c * 8 + 6]; val u2 = d[f * 8 + 6]; val v0 = d[a * 8 + 7]; val v1 = d[c * 8 + 7]; val v2 = d[f * 8 + 7]
            val il = (min(u0, min(u1, u2)) * w).toInt().coerceIn(0, w - 1); val ir = (max(u0, max(u1, u2)) * w).toInt().coerceIn(0, w - 1); val it = (min(v0, min(v1, v2)) * h).toInt().coerceIn(0, h - 1); val ib = (max(v0, max(v1, v2)) * h).toInt().coerceIn(0, h - 1)
            for (ty in it / TILE..ib / TILE) touched.set(ty * cols + il / TILE, ty * cols + ir / TILE + 1); l = min(l, il); r = max(r, ir + 1); t = min(t, it); b = max(b, ib + 1) }
        if (n == 0) return IRect.EMPTY; buffers(); indices(ids[2], list, n, GL_STREAM_DRAW)
        for ((i, q) in targets.withIndex()) { val (src, dst) = q; dst.bindFbo(); glDisable(GL_BLEND); glDisable(GL_SCISSOR_TEST); val g = e.prog(Shaders.PROJECT_FS, Shaders.UNFOLD_VS).cam(cam, sw, sh).tex("uInk", 0, src); glActiveTexture(GL_TEXTURE1); glBindTexture(GL_TEXTURE_2D, depth!!.tex); g.i("uDepth", 1); glActiveTexture(GL_TEXTURE0)
            g.i("uFlat", false).i("uWet", wet && i == 0).i("uCopy", from != null && i == 0).f("uShift", from?.x ?: 0f, from?.y ?: 0f).tex("uView", 2, if (wet || from != null) view else null).tex("uBase", 3, if (wet) base else null).tex("uSel", 4, sel).i("uHasSel", sel != null); draw(2, n) }
        return IRect(l, t, r, b)
    }

    /** I bordi delle isole sopra la texture vista in piano. [inv]: da schermo a tela. */
    fun outline(inv: FloatArray, w: Int, h: Int, sw: Int, sh: Int) { buffers(); if (borders == 0) return; val det = inv[0] * inv[4] - inv[1] * inv[3]; glEnable(GL_BLEND); glBlendEquation(GL_FUNC_ADD); glBlendFunc(GL_ONE, GL_ONE_MINUS_SRC_ALPHA)
        e.prog(Shaders.LINE_FS, Shaders.LINE_VS).f("uCanvas", w.toFloat(), h.toFloat()).f("uScreen", sw.toFloat(), sh.toFloat()).f("uT", inv[6], inv[7]).f("uM", inv[4] / det, -inv[1] / det, -inv[3] / det, inv[0] / det); draw(3, borders, GL_LINES); glDisable(GL_BLEND) }

    /** Il contesto non c'è più: tutto si ricrea alla prossima occasione. */
    fun lost() { ready = false; dress = Array(mesh.pieces.size) { Dress() }; chosen = null; reel.clear(); set = null; fills.clear(); depth = null; stage = null; ink = null; ink2 = null; view = null; under = null; spots = null; base = null }
    fun release() { inks().forEach { it.release() }; cut(); dress.forEach { it.release() }; chosen?.release(); fills.forEach { it.t.release() }; base?.release(); depth?.release(); stage?.release(); if (ready) glDeleteBuffers(4, ids, 0); lost() }
}
