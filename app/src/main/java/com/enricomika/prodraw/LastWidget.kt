package com.enricomika.prodraw

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.view.View
import android.widget.RemoteViews
import com.enricomika.prodraw.io.Artwork
import java.io.File
import kotlin.concurrent.thread

/** Il widget con l'ultimo disegno: toccandolo lo si riapre. */
class LastWidget : AppWidgetProvider() {
    override fun onUpdate(c: Context, m: AppWidgetManager, ids: IntArray) { val wait = goAsync(); thread { try { show(c.applicationContext) { (c.applicationContext as App).store.list().firstOrNull() } } finally { wait.finish() } } }

    companion object {
        const val OPEN = "com.enricomika.prodraw.OPEN"; const val ID = "id"
        /** Aggiorna i widget in uso; [pick] dà il disegno toccato per ultimo. Legge dal disco: non dal thread principale. */
        fun show(c: Context, pick: () -> Artwork?) = runCatching { val m = AppWidgetManager.getInstance(c) ?: return@runCatching; val me = ComponentName(c, LastWidget::class.java); if (m.getAppWidgetIds(me).isEmpty()) return@runCatching
            m.updateAppWidget(me, views(c, pick())) }

        internal fun views(c: Context, a: Artwork?): RemoteViews { val v = RemoteViews(c.packageName, R.layout.widget_last); val pic = a?.let { picture(it.thumb) }
            if (pic != null) v.setImageViewBitmap(R.id.widget_picture, pic) else v.setImageViewResource(R.id.widget_picture, R.drawable.app_icon)
            v.setTextViewText(R.id.widget_name, a?.name ?: tr("Nessun disegno")); v.setTextViewText(R.id.widget_hint, if (a == null) tr("Tocca per cominciare") else tr("Tocca per continuare"))
            v.setContentDescription(R.id.widget_picture, a?.name ?: "ProDraw"); v.setViewVisibility(R.id.widget_hint, View.VISIBLE)
            val i = Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); if (a != null) i.setAction(OPEN).putExtra(ID, a.id) else i.setAction(Intent.ACTION_MAIN)
            v.setOnClickPendingIntent(R.id.widget, PendingIntent.getActivity(c, 0, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)); return v }

        /** Riscrive i widget, per esempio in un'altra lingua. */
        fun refresh(c: Context) { thread { show(c.applicationContext) { (c.applicationContext as App).store.list().firstOrNull() } } }

        /** La miniatura, con gli angoli tondi. */
        private fun picture(f: File): Bitmap? { val b = BitmapFactory.decodeFile(f.path) ?: return null; val r = 26f; return Bitmap.createBitmap(b.width, b.height, Bitmap.Config.ARGB_8888).also { o -> Canvas(o).drawRoundRect(RectF(0f, 0f, b.width.toFloat(), b.height.toFloat()), r, r, Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP) }) } }
    }
}
