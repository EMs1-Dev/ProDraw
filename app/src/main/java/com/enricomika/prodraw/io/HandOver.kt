package com.enricomika.prodraw.io

import com.enricomika.prodraw.tr
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import java.io.File
import java.io.FileNotFoundException
import java.util.concurrent.atomic.AtomicInteger

/** I file trascinati in un'altra app: si preparano solo quando l'altra app li legge davvero, non quando il dito li solleva. */
class HandOver : ContentProvider() {
    private class Offer(val name: String, val mime: String, make: () -> File) { val file by lazy(make) }

    override fun onCreate() = true
    private fun find(u: Uri) = u.pathSegments.firstOrNull()?.toIntOrNull()?.let { synchronized(offers) { offers[it] } }
    override fun getType(u: Uri) = find(u)?.mime
    override fun query(u: Uri, p: Array<out String>?, s: String?, a: Array<out String>?, o: String?) = find(u)?.let { f -> val cols = (p ?: arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)); MatrixCursor(cols).apply { addRow(cols.map { if (it == OpenableColumns.DISPLAY_NAME) f.name else null }) } }
    override fun openFile(u: Uri, mode: String): ParcelFileDescriptor { if (mode != "r") throw SecurityException(tr("Sola lettura")); val f = find(u) ?: throw FileNotFoundException(); return try { ParcelFileDescriptor.open(f.file, ParcelFileDescriptor.MODE_READ_ONLY) } catch (e: Exception) { throw FileNotFoundException(e.message) } }
    override fun insert(u: Uri, v: ContentValues?) = null
    override fun delete(u: Uri, s: String?, a: Array<out String>?) = 0
    override fun update(u: Uri, v: ContentValues?, s: String?, a: Array<out String>?) = 0

    companion object { private val offers = LinkedHashMap<Int, Offer>(); private val next = AtomicInteger(1)
        /** [make] parte alla prima lettura, su un thread qualsiasi. Restano validi gli ultimi otto. */
        fun offer(c: Context, name: String, mime: String, make: () -> File): Uri { val n = next.getAndIncrement(); synchronized(offers) { offers[n] = Offer(name, mime, make); while (offers.size > 8) offers.remove(offers.keys.first()) }
            return Uri.Builder().scheme("content").authority("${c.packageName}.drag").appendPath("$n").appendPath(name).build() } }
}
