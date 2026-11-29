package com.example.imaging

import android.graphics.Bitmap
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Medida de nitidez de un cuadro.
 *
 * Se usa la desviación del Laplaciano y no su media porque la media se cancela entre bordes
 * claros y oscuros: un texto nítido da valores altos y bajos que se anulan al promediar. La
 * desviación mide cuánto hay de cada uno, que es lo que distingue una letra enfocada de una
 * mancha.
 *
 * Se mide solo el 70 % central, que es donde está el documento, y se muestrea de dos en dos
 * para que quepa en el presupuesto de un cuadro cada 200 ms.
 */
object Nitidez {

    fun medir(b: Bitmap): Float {
        val w = b.width
        val h = b.height
        if (w < 8 || h < 8) return 0f
        val px = IntArray(w * h)
        b.getPixels(px, 0, w, 0, 0, w, h)

        fun luz(i: Int): Float {
            val c = px[i]
            return (((c shr 16) and 0xFF) * 299 + ((c shr 8) and 0xFF) * 587 + (c and 0xFF) * 114) / 1000f
        }

        val x0 = max(2, (w * 0.15f).toInt())
        val x1 = min(w - 2, (w * 0.85f).toInt())
        val y0 = max(2, (h * 0.15f).toInt())
        val y1 = min(h - 2, (h * 0.85f).toInt())
        if (x1 - x0 < 4 || y1 - y0 < 4) return 0f

        var suma = 0.0
        var sumaCuad = 0.0
        var n = 0
        var y = y0
        while (y < y1) {
            var x = x0
            while (x < x1) {
                val i = y * w + x
                val lap = 4f * luz(i) - luz(i - 1) - luz(i + 1) - luz(i - w) - luz(i + w)
                suma += lap
                sumaCuad += lap.toDouble() * lap
                n++
                x += 2
            }
            y += 2
        }
        if (n == 0) return 0f
        val media = suma / n
        return sqrt((sumaCuad / n - media * media).coerceAtLeast(0.0)).toFloat()
    }
}
