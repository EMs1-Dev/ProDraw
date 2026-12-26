package com.enricomika.prodraw.engine

import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Numeri a mezza precisione tra 0 e 1: il formato dei livelli a 16 bit per canale, byte meno significativo per primo. */
object Half {
    const val ONE = 0x3C00
    private val table by lazy { FloatArray(ONE + 1) { h -> val e = h ushr 10; val m = h and 1023; if (e == 0) m / 16777216f else (1f + m / 1024f) * Math.scalb(1f, e - 15) } }

    fun float(h: Int): Float = if (h >= 0x8000) 0f else table[minOf(h, ONE)]

    fun of(f: Float): Int {
        if (!(f > 0f)) return 0; if (f >= 1f) return ONE
        val b = f.toRawBits(); val e = (b ushr 23) - 127
        if (e >= -14) return ((e + 15) shl 10) + (((b and 0x7FFFFF) + 0x1000) ushr 13)
        val s = -1 - e; return if (s > 24) 0 else (((b and 0x7FFFFF) or 0x800000) + (1 shl (s - 1))) ushr s
    }

    fun get(b: ByteArray, i: Int) = float((b[i].toInt() and 255) or ((b[i + 1].toInt() and 255) shl 8))
    fun put(b: ByteArray, i: Int, f: Float) { val h = of(f); b[i] = h.toByte(); b[i + 1] = (h ushr 8).toByte() }

    /** Da numeri a 32 bit (come li legge la GPU) a mezza precisione. */
    fun pack(src: ByteBuffer, n: Int): ByteArray { val f = src.order(ByteOrder.nativeOrder()).asFloatBuffer(); return ByteArray(n * 2).also { o -> for (i in 0 until n) put(o, i * 2, f.get(i)) } }
}
