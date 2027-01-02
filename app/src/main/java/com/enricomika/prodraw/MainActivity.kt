package com.enricomika.prodraw

import android.content.ContentValues
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.content.ClipDescription
import android.view.DragEvent
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.KeyboardShortcutGroup
import android.view.KeyboardShortcutInfo
import android.view.Menu
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.widget.FrameLayout
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.IntentCompat
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.enricomika.prodraw.engine.V
import com.enricomika.prodraw.input.TouchController
import com.enricomika.prodraw.io.Format
import com.enricomika.prodraw.ui.EditorScreen
import com.enricomika.prodraw.ui.GalleryScreen
import com.enricomika.prodraw.ui.ProTheme
import com.enricomika.prodraw.ui.eatTouches
import com.enricomika.prodraw.ui.pillSurface
import java.io.File

/**
 * La tela è una SurfaceView sotto l'interfaccia Compose: i tocchi che non colpiscono una pillola
 * arrivano alla tela come MotionEvent originali, con storico, pressione e inclinazione intatti.
 */
class MainActivity : ComponentActivity() {
    private val ed: Editor by viewModels()
    private lateinit var touch: TouchController
    /** L'interfaccia sopra la tela, e la tela. */
    private lateinit var panes: View
    private lateinit var sheet: View

    // Registrati qui e non in un pannello: la risposta arriva anche se intanto l'attività è stata ricreata.
    private val shoot = registerForActivityResult(ActivityResultContracts.TakePicture()) { ok -> ed.photoTaken(ok) }
    private val mayShoot = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> if (ok) takePhoto() else ed.message = tr("Senza il permesso di usare la fotocamera non si può scattare") }
    /** Il manifesto chiede la fotocamera per la realtà aumentata: per questo serve il permesso anche per farla aprire a un'altra app. */
    private fun takePhoto() { if (checkSelfPermission(android.Manifest.permission.CAMERA) != android.content.pm.PackageManager.PERMISSION_GRANTED) { mayShoot.launch(android.Manifest.permission.CAMERA); return }
        runCatching { shoot.launch(FileProvider.getUriForFile(this, "$packageName.files", ed.photoFile())) }.onFailure { ed.message = tr("Nessuna app per scattare foto") } }

    /** File arrivati da "Apri con" o "Condividi". */
    private fun incoming(i: Intent?) { if (i == null || i.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        if (i.action == LastWidget.OPEN) { i.getStringExtra(LastWidget.ID)?.let(ed::reopen); return }
        val l = when (i.action) { Intent.ACTION_VIEW -> listOfNotNull(i.data); Intent.ACTION_SEND -> listOfNotNull(IntentCompat.getParcelableExtra(i, Intent.EXTRA_STREAM, Uri::class.java)); Intent.ACTION_SEND_MULTIPLE -> IntentCompat.getParcelableArrayListExtra(i, Intent.EXTRA_STREAM, Uri::class.java).orEmpty(); else -> return }
        ed.arrive(l.filter { it.scheme == "content" }) }
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); setIntent(intent); incoming(intent) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) incoming(intent)
        enableEdgeToEdge()
        WindowCompat.getInsetsController(window, window.decorView).apply { systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE; hide(WindowInsetsCompat.Type.systemBars()) }
        val canvas = SurfaceView(this); touch = TouchController(canvas, ed)
        sheet = canvas; canvas.isFocusable = true; canvas.isFocusableInTouchMode = true; canvas.defaultFocusHighlightEnabled = false
        canvas.setOnTouchListener { _, e -> if (e.actionMasked == MotionEvent.ACTION_DOWN) canvas.requestFocus(); touch.onTouch(e) }
        canvas.holder.addCallback(object : SurfaceHolder.Callback {
            override fun surfaceCreated(h: SurfaceHolder) {}
            override fun surfaceChanged(h: SurfaceHolder, f: Int, w: Int, hh: Int) {
                val d = resources.displayMetrics.density; val wide = w / d >= 620
                ed.resized(w, hh, if (wide) 78 * d else 14 * d, if (wide) 76 * d else 84 * d); ed.engine.attachSurface(h.surface, w, hh) }
            override fun surfaceDestroyed(h: SurfaceHolder) = ed.engine.detachSurface()
        })
        ed.openCamera = ::takePhoto
        ed.openAr = { startActivity(Intent(this, ArActivity::class.java)) }
        ed.haptic = { canvas.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS); if (ed.prefs.sounds) sounds.play(Cue.TICK) }; ed.sound = sounds::play
        // A chi usa la lettura dello schermo la tela la presenta l'interfaccia, che le sta sopra.
        canvas.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        val ui = ComposeView(this).also { panes = it }.apply { setContent {
            ProTheme(ed.prefs.light, ed.prefs.contrast || com.enricomika.prodraw.ui.systemContrast()) {
                LaunchedEffect(ed.openId) { canvas.visibility = if (ed.openId == null) View.INVISIBLE else View.VISIBLE }
                LaunchedEffect(ed.openId, ed.prefs.project) { project() }
                LaunchedEffect(ed.space.p3) { window.colorMode = if (ed.space.p3) android.content.pm.ActivityInfo.COLOR_MODE_WIDE_COLOR_GAMUT else android.content.pm.ActivityInfo.COLOR_MODE_DEFAULT }
                if (ed.openId == null) GalleryScreen(ed, ::exportMany) else EditorScreen(ed, ::export, ::share) { ed.exportLapse(it.first, deliver(it.second)) }
                ed.ask?.let { com.enricomika.prodraw.ui.VariantsDialog(it) }
                ed.arrived?.let { com.enricomika.prodraw.ui.ArrivedDialog(ed, it) }
                ed.video?.let { com.enricomika.prodraw.ui.VideoDialog(ed, it) }
                if (ed.dropping) com.enricomika.prodraw.ui.DropHere(ed)
                ed.busy?.let { androidx.activity.compose.BackHandler { if (ed.canQuit) ed.quitWork() }; Box(Modifier.fillMaxSize().background(Color(0x66000000)).eatTouches(), Alignment.Center) { Box(Modifier.pillSurface().padding(horizontal = 24.dp, vertical = 16.dp)) { androidx.compose.foundation.layout.Column(horizontalAlignment = Alignment.CenterHorizontally) { Text(it); if (ed.canQuit) androidx.compose.material3.TextButton(ed::quitWork) { Text(trc("finestra", "Annulla")) } } } } }
            }
        } }
        setContentView(FrameLayout(this).apply { setOnDragListener { _, e -> drop(e) }; addView(canvas, FrameLayout.LayoutParams(-1, -1)); addView(com.enricomika.prodraw.ui.CalmLayout(this@MainActivity) { ed.prefs.calmTouch }.apply { addView(ui, FrameLayout.LayoutParams(-1, -1)) }, FrameLayout.LayoutParams(-1, -1)) })
    }

    /** File lasciati da un'altra app. I nostri, che hanno un segno, non rientrano. */
    private fun drop(e: DragEvent): Boolean { when (e.action) {
        DragEvent.ACTION_DRAG_STARTED -> return e.localState == null && e.clipDescription?.let { d -> (0 until d.mimeTypeCount).any { !d.getMimeType(it).startsWith("text/") || d.getMimeType(it) == ClipDescription.MIMETYPE_TEXT_URILIST } } == true
        DragEvent.ACTION_DRAG_ENTERED -> ed.dropping = true
        DragEvent.ACTION_DRAG_EXITED, DragEvent.ACTION_DRAG_ENDED -> ed.dropping = false
        // Il permesso di leggere i file dura finché vive l'attività.
        DragEvent.ACTION_DROP -> { ed.dropping = false; val l = e.clipData?.let { c -> (0 until c.itemCount).mapNotNull { c.getItemAt(it).uri } }.orEmpty().filter { it.scheme == "content" }; if (l.isEmpty()) return false; requestDragAndDropPermissions(e); ed.received(l) } }
        return true }

    override fun dispatchGenericMotionEvent(e: MotionEvent): Boolean {
        if (ed.openId != null) when (e.actionMasked) { MotionEvent.ACTION_HOVER_ENTER, MotionEvent.ACTION_HOVER_MOVE, MotionEvent.ACTION_HOVER_EXIT -> touch.onHover(e) }
        return super.dispatchGenericMotionEvent(e)
    }

    private val sounds = com.enricomika.prodraw.ui.Sounds()
    override fun onDestroy() { sounds.release(); super.onDestroy() }

    /** I tasti arrivano qui solo se nessun campo di testo li ha usati. */
    override fun onKeyDown(code: Int, e: KeyEvent): Boolean {
        // Dalla tela ai pulsanti e ritorno: lì Tab e le frecce scorrono i comandi, qui sono scorciatoie.
        if (code == KeyEvent.KEYCODE_F6 && e.repeatCount == 0) { if (panes.hasFocus()) sheet.requestFocus() else panes.requestFocus(View.FOCUS_FORWARD); return true }
        // Componendo le pillole la tela è ferma: i tasti servono a passare da un comando all'altro.
        if (ed.composing != null) { if (code == KeyEvent.KEYCODE_ESCAPE) { ed.composed(false); return true } } else if (ed.openId != null && ed.busy == null) {
            if (code == KeyEvent.KEYCODE_SPACE) { ed.panning = true; return true }
            val v = when (code) { KeyEvent.KEYCODE_VOLUME_UP -> Gesture.VOL_UP; KeyEvent.KEYCODE_VOLUME_DOWN -> Gesture.VOL_DOWN; else -> null }?.let { ed.gestures[it] }
            if (v != null && v != Act.NONE) { if (e.repeatCount == 0 || v == Act.UNDO || v == Act.REDO) ed.run(v); return true }
            if (Key.press(ed, e)) return true
        }
        return super.onKeyDown(code, e)
    }

    override fun onKeyUp(code: Int, e: KeyEvent): Boolean {
        if (code == KeyEvent.KEYCODE_SPACE && ed.panning) { ed.panning = false; return true }
        val v = if (code == KeyEvent.KEYCODE_VOLUME_UP) Gesture.VOL_UP else if (code == KeyEvent.KEYCODE_VOLUME_DOWN) Gesture.VOL_DOWN else null
        return ed.openId != null && v != null && ed.gestures[v] != Act.NONE || super.onKeyUp(code, e)
    }

    override fun onGenericMotionEvent(e: MotionEvent): Boolean {
        if (ed.openId != null && e.actionMasked == MotionEvent.ACTION_SCROLL) { val s = e.getAxisValue(MotionEvent.AXIS_VSCROLL); if (s != 0f) { ed.zoom(Math.pow(1.15, s.toDouble()).toFloat(), V(e.x, e.y)); return true } }
        return super.onGenericMotionEvent(e)
    }

    override fun onProvideKeyboardShortcuts(data: MutableList<KeyboardShortcutGroup>, menu: Menu?, deviceId: Int) {
        super.onProvideKeyboardShortcuts(data, menu, deviceId)
        for ((g, l) in Key.all.groupBy { it.group }) data += KeyboardShortcutGroup(g, l.map { KeyboardShortcutInfo(it.label, it.code, (if (it.ctrl) KeyEvent.META_CTRL_ON else 0) or (if (it.shift) KeyEvent.META_SHIFT_ON else 0)) })
    }

    override fun onStart() { super.onStart(); displays.registerDisplayListener(watch, null); project() }
    override fun onStop() { super.onStop(); displays.unregisterDisplayListener(watch); projector?.dismiss(); projector = null; ed.leaving() }

    // ---- monitor esterno ----
    private val displays by lazy { getSystemService(android.hardware.display.DisplayManager::class.java) }
    private var projector: Projector? = null
    private val watch = object : android.hardware.display.DisplayManager.DisplayListener {
        override fun onDisplayAdded(id: Int) { if (!ed.prefs.project && displays.getDisplays(PRESENTATION).any { it.displayId == id }) ed.message = tr("Schermo collegato: per vederci la tela intera c'è “Tela sullo schermo esterno” nelle preferenze"); project() }
        override fun onDisplayRemoved(id: Int) = project()
        override fun onDisplayChanged(id: Int) {} }
    /** Accende o spegne la tela sul monitor, secondo le preferenze e se c'è un disegno aperto. */
    private fun project() { val d = if (ed.prefs.project && ed.openId != null && lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.CREATED)) displays.getDisplays(PRESENTATION).firstOrNull() else null
        if (projector?.display?.displayId == d?.displayId && (d == null) == (projector == null)) return
        projector?.dismiss(); projector = null
        // Lo schermo può sparire proprio adesso.
        if (d != null) projector = runCatching { Projector(this, d, ed.engine).apply { show() } }.getOrNull() }

    private fun export(f: Format, share: Boolean) = ed.export(f, deliver(share))

    private fun deliver(share: Boolean) = { file: File, fmt: Format ->
        if (share) share(file, fmt.mime) else ed.message = runCatching { tr("Salvato in ") + saveToDevice(file, fmt) }.getOrElse { tr("Salvataggio non riuscito: %1", it.message) }
    }

    /** Più disegni della galleria insieme. */
    private fun exportMany(l: List<com.enricomika.prodraw.io.Artwork>, f: Format, joined: Boolean, share: Boolean) = ed.exportMany(l, f, joined, if (share) null else ::saveToDevice) { all ->
        if (all.size == 1) share(all[0].first, all[0].second.mime) else { val mime = all.map { it.second.mime }.distinct().singleOrNull() ?: "*/*"
            startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND_MULTIPLE).setType(mime).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(all.map { FileProvider.getUriForFile(this, "$packageName.files", it.first) })).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null)) } }

    private fun share(file: File, mime: String) {
            val uri = FileProvider.getUriForFile(this, "$packageName.files", file)
            startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null))
    }

    private fun saveToDevice(file: File, f: Format): String {
        val image = f.mime == "image/png" || f == Format.JPEG || f == Format.GIF; val film = f == Format.MP4 || f == Format.WEBM; val dir = if (image) "Pictures/ProDraw" else if (film) "Movies/ProDraw" else "Download/ProDraw"
        val v = ContentValues().apply { put(MediaStore.MediaColumns.DISPLAY_NAME, file.name); put(MediaStore.MediaColumns.MIME_TYPE, f.mime); put(MediaStore.MediaColumns.RELATIVE_PATH, dir); put(MediaStore.MediaColumns.IS_PENDING, 1) }
        val uri = contentResolver.insert(if (image) MediaStore.Images.Media.EXTERNAL_CONTENT_URI else if (film) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Downloads.EXTERNAL_CONTENT_URI, v) ?: error(tr("memoria non disponibile"))
        contentResolver.openOutputStream(uri)!!.use { o -> file.inputStream().use { it.copyTo(o) } }
        contentResolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        return dir
    }
    private companion object { const val PRESENTATION = android.hardware.display.DisplayManager.DISPLAY_CATEGORY_PRESENTATION }
}
