package com.example.imaging

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PointF
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

data class QuadCorners(
    // Por defecto, la imagen completa: si el detector no está seguro, no recorta nada.
    val topLeft: PointF = PointF(0f, 0f),
    val topRight: PointF = PointF(1f, 0f),
    val bottomRight: PointF = PointF(1f, 1f),
    val bottomLeft: PointF = PointF(0f, 1f)
) {
    fun toNormalizedFloatArray(): FloatArray = floatArrayOf(
        topLeft.x, topLeft.y,
        topRight.x, topRight.y,
        bottomRight.x, bottomRight.y,
        bottomLeft.x, bottomLeft.y
    )

    fun toJson(): String {
        return "${topLeft.x},${topLeft.y},${topRight.x},${topRight.y},${bottomRight.x},${bottomRight.y},${bottomLeft.x},${bottomLeft.y}"
    }

    companion object {
        fun fromJson(json: String?): QuadCorners {
            if (json.isNullOrBlank()) return QuadCorners()
            return try {
                val parts = json.split(",").map { it.trim().toFloat() }
                if (parts.size >= 8) {
                    QuadCorners(
                        topLeft = PointF(parts[0], parts[1]),
                        topRight = PointF(parts[2], parts[3]),
                        bottomRight = PointF(parts[4], parts[5]),
                        bottomLeft = PointF(parts[6], parts[7])
                    )
                } else {
                    QuadCorners()
                }
            } catch (e: Exception) {
                QuadCorners()
            }
        }
    }
}

enum class DocumentFilter(val displayName: String, val shortLabel: String) {
    ORIGINAL("Original", "Sin filtro"),
    AUTOMATIC("Automático", "Niveles"),
    DOC_ENHANCE("Doc Mejorado", "Documento"),
    HIGH_CONTRAST("Alto contraste", "Contraste"),
    GRAYSCALE("Escala de grises", "Grises"),
    BLACK_WHITE("Blanco y negro", "B/N"),
    RECEIPT("Factura / ticket", "Ticket"),
    LIGHTEN("Aclarar", "Aclarar"),
    COLOR_ENHANCE("Color vivo", "Vivo"),
    SEPIA("Sepia", "Sepia")
}

object ImageProcessingUtils {

    suspend fun rotateBitmap(bitmap: Bitmap, degrees: Int): Bitmap = withContext(Dispatchers.Default) {
        if (degrees % 360 == 0) return@withContext bitmap
        val matrix = Matrix().apply { postRotate(degrees.toFloat()) }
        Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }

    /**
     * Recorta el cuadrilátero y lo endereza.
     *
     * [targetAspect] es la proporción de la hoja de salida (ancho/alto, por ejemplo 0,773 para
     * carta vertical). Si el marco es casi una hoja, se estira hasta llenarla: sin esto el PDF
     * conserva la proporción del marco que arrastró el usuario y deja franjas blancas arriba y
     * abajo. El estirón se limita a ±20% para no deformar un recibo o una tarjeta.
     */
    suspend fun warpPerspective(
        source: Bitmap,
        corners: QuadCorners,
        targetAspect: Float? = null
    ): Bitmap = withContext(Dispatchers.Default) {
        val w = source.width.toFloat()
        val h = source.height.toFloat()

        // Pixel coordinates from normalized coordinates
        val pTL = PointF(corners.topLeft.x * w, corners.topLeft.y * h)
        val pTR = PointF(corners.topRight.x * w, corners.topRight.y * h)
        val pBR = PointF(corners.bottomRight.x * w, corners.bottomRight.y * h)
        val pBL = PointF(corners.bottomLeft.x * w, corners.bottomLeft.y * h)

        // Calculate expected target rectangle dimensions
        val topWidth = hypot((pTR.x - pTL.x).toDouble(), (pTR.y - pTL.y).toDouble())
        val bottomWidth = hypot((pBR.x - pBL.x).toDouble(), (pBR.y - pBL.y).toDouble())
        val targetWidth = max(topWidth, bottomWidth).toInt().coerceAtLeast(100)

        val leftHeight = hypot((pBL.x - pTL.x).toDouble(), (pBL.y - pTL.y).toDouble())
        val rightHeight = hypot((pBR.x - pTR.x).toDouble(), (pBR.y - pTR.y).toDouble())
        var targetHeight = max(leftHeight, rightHeight).toInt().coerceAtLeast(100)

        // Ajuste a la hoja: solo si el marco está en vertical (la hoja de salida también) y su
        // proporción no se aleja más de un 20% de la del papel.
        if (targetAspect != null && targetAspect > 0f && targetHeight > targetWidth * 1.05f) {
            val actual = targetWidth.toFloat() / targetHeight
            val factor = actual / targetAspect
            if (factor in 0.80f..1.25f) {
                targetHeight = (targetWidth / targetAspect).toInt().coerceAtLeast(100)
            }
        }

        val srcPoints = floatArrayOf(
            pTL.x, pTL.y,
            pTR.x, pTR.y,
            pBR.x, pBR.y,
            pBL.x, pBL.y
        )

        val dstPoints = floatArrayOf(
            0f, 0f,
            targetWidth.toFloat(), 0f,
            targetWidth.toFloat(), targetHeight.toFloat(),
            0f, targetHeight.toFloat()
        )

        val matrix = Matrix()
        val polySuccess = matrix.setPolyToPoly(srcPoints, 0, dstPoints, 0, 4)

        if (!polySuccess) {
            return@withContext source
        }

        val result = Bitmap.createBitmap(targetWidth, targetHeight, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(result)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)
        canvas.drawBitmap(source, matrix, paint)
        recortarFranjasOscuras(result)
    }

    /**
     * Quita las franjas oscuras que quedan alrededor cuando la hoja estaba sobre algo oscuro —el
     * teclado de un portátil, por ejemplo—. El detector deja un margen a propósito para no cortar
     * una línea; en una foto con fondo oscuro ese margen se ve como un marco negro.
     *
     * Se recorta solo si la línea del borde es claramente más oscura que el centro del recorte, y
     * nunca más del 2,5 % por lado: un documento con una banda impresa a sangre se queda como está.
     */
    private fun recortarFranjasOscuras(src: Bitmap): Bitmap {
        val w = src.width
        val h = src.height
        if (w < 40 || h < 40) return src
        val px = IntArray(w * h)
        src.getPixels(px, 0, w, 0, 0, w, h)

        fun luz(x: Int, y: Int): Int {
            val c = px[y * w + x]
            return (((c shr 16) and 0xFF) * 299 + ((c shr 8) and 0xFF) * 587 + (c and 0xFF) * 114) / 1000
        }

        fun luzFila(y: Int) = (0 until w step 3).sumOf { luz(it, y) } / ((w + 2) / 3)
        fun luzColumna(x: Int) = (0 until h step 3).sumOf { luz(x, it) } / ((h + 2) / 3)

        // Referencia: el centro del recorte, que es la hoja.
        val centro = (h / 4 until 3 * h / 4 step 5).sumOf { y ->
            (w / 4 until 3 * w / 4 step 5).sumOf { x -> luz(x, y) }
        } / (((h / 2) / 5) * ((w / 2) / 5)).coerceAtLeast(1)
        if (centro < 110) return src // hoja oscura: no se toca

        val topeX = (w * 0.025f).toInt().coerceAtLeast(1)
        val topeY = (h * 0.025f).toInt().coerceAtLeast(1)

        var arriba = 0
        while (arriba < topeY && luzFila(arriba) < centro * 0.55f) arriba++
        var abajo = 0
        while (abajo < topeY && luzFila(h - 1 - abajo) < centro * 0.55f) abajo++
        var izq = 0
        while (izq < topeX && luzColumna(izq) < centro * 0.55f) izq++
        var der = 0
        while (der < topeX && luzColumna(w - 1 - der) < centro * 0.55f) der++

        if (arriba + abajo + izq + der == 0) return src
        val nuevoW = w - izq - der
        val nuevoH = h - arriba - abajo
        if (nuevoW < w * 0.9f || nuevoH < h * 0.9f) return src
        return Bitmap.createBitmap(src, izq, arriba, nuevoW, nuevoH)
    }

    suspend fun applyAdjustmentsAndFilter(
        source: Bitmap,
        filter: DocumentFilter,
        brightness: Float, // -100 to 100
        contrast: Float     // 0.5 to 2.0 (1.0 = normal)
    ): Bitmap = withContext(Dispatchers.Default) {
        val width = source.width
        val height = source.height
        val output = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)

        when (filter) {
            DocumentFilter.ORIGINAL -> {
                val cm = ColorMatrix()
                applyBrightnessContrast(cm, brightness, contrast)
                paint.colorFilter = ColorMatrixColorFilter(cm)
                canvas.drawBitmap(source, 0f, 0f, paint)
            }

            DocumentFilter.AUTOMATIC -> {
                // Auto-niveles: estira el histograma de ESTA foto (percentiles 2 % y 98 %).
                // Es lo que hace el "auto" de un escáner: fondo limpio sin quemar el texto.
                val pixels = IntArray(width * height)
                source.getPixels(pixels, 0, width, 0, 0, width, height)
                autoLevels(pixels)
                output.setPixels(pixels, 0, width, 0, 0, width, height)
            }

            DocumentFilter.COLOR_ENHANCE -> {
                val cm = ColorMatrix()
                cm.setSaturation(1.45f)
                val adjustCm = ColorMatrix()
                applyBrightnessContrast(adjustCm, brightness + 6f, contrast * 1.10f)
                cm.postConcat(adjustCm)
                paint.colorFilter = ColorMatrixColorFilter(cm)
                canvas.drawBitmap(source, 0f, 0f, paint)
            }

            DocumentFilter.GRAYSCALE -> {
                val cm = ColorMatrix()
                cm.setSaturation(0f)
                val adjustCm = ColorMatrix()
                applyBrightnessContrast(adjustCm, brightness + 12f, contrast * 1.15f)
                cm.postConcat(adjustCm)
                paint.colorFilter = ColorMatrixColorFilter(cm)
                canvas.drawBitmap(source, 0f, 0f, paint)
            }

            DocumentFilter.HIGH_CONTRAST -> {
                // Gris con curva en S: el papel queda blanco y la tinta negra, sin binarizar.
                val cm = ColorMatrix()
                cm.setSaturation(0f)
                val sCurve = ColorMatrix()
                applyBrightnessContrast(sCurve, brightness + 18f, contrast * 1.45f)
                cm.postConcat(sCurve)
                paint.colorFilter = ColorMatrixColorFilter(cm)
                canvas.drawBitmap(source, 0f, 0f, paint)
            }

            DocumentFilter.BLACK_WHITE -> {
                val pixels = IntArray(width * height)
                source.getPixels(pixels, 0, width, 0, 0, width, height)
                val threshold = percentileThreshold(pixels, 0.62f, brightness)
                for (i in pixels.indices) {
                    val p = pixels[i]
                    val lum = (0.299f * ((p shr 16) and 0xFF) + 0.587f * ((p shr 8) and 0xFF) + 0.114f * (p and 0xFF)).toInt()
                    pixels[i] = if (lum > threshold) 0xFFFFFFFF.toInt() else 0xFF000000.toInt()
                }
                output.setPixels(pixels, 0, width, 0, 0, width, height)
            }

            DocumentFilter.RECEIPT -> {
                // Tickets y facturas: papel térmico grisáceo, texto fino. Se estira el
                // contraste y se empuja el fondo a blanco sin llegar a binarizar.
                val pixels = IntArray(width * height)
                source.getPixels(pixels, 0, width, 0, 0, width, height)
                autoLevels(pixels, lowPct = 0.02f, highPct = 0.62f)
                val white = percentileThreshold(pixels, 0.70f, 0f)
                val gain = 1.35f
                for (i in pixels.indices) {
                    val p = pixels[i]
                    val r = (p shr 16) and 0xFF
                    val g = (p shr 8) and 0xFF
                    val b = p and 0xFF
                    var lum = 0.299f * r + 0.587f * g + 0.114f * b
                    lum = ((lum - white) * gain + white).coerceIn(0f, 255f)
                    val v = lum.toInt().coerceIn(0, 255)
                    pixels[i] = (0xFF shl 24) or (v shl 16) or (v shl 8) or v
                }
                output.setPixels(pixels, 0, width, 0, 0, width, height)
            }

            DocumentFilter.LIGHTEN -> {
                // Aclara sombras (gamma) manteniendo el texto oscuro.
                val pixels = IntArray(width * height)
                source.getPixels(pixels, 0, width, 0, 0, width, height)
                val lut = IntArray(256) { v ->
                    val x = (v / 255f)
                    val y = Math.pow(x.toDouble(), 0.72).toFloat()
                    (y * 255f).toInt().coerceIn(0, 255)
                }
                for (i in pixels.indices) {
                    val p = pixels[i]
                    val r = lut[(p shr 16) and 0xFF]
                    val g = lut[(p shr 8) and 0xFF]
                    val b = lut[p and 0xFF]
                    pixels[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                }
                output.setPixels(pixels, 0, width, 0, 0, width, height)
            }

            DocumentFilter.SEPIA -> {
                val cm = ColorMatrix()
                cm.setSaturation(0.25f)
                val sepia = ColorMatrix(floatArrayOf(
                    0.393f, 0.769f, 0.189f, 0f, 0f,
                    0.349f, 0.686f, 0.168f, 0f, 0f,
                    0.272f, 0.534f, 0.131f, 0f, 0f,
                    0f, 0f, 0f, 1f, 0f
                ))
                cm.postConcat(sepia)
                val adjustCm = ColorMatrix()
                applyBrightnessContrast(adjustCm, brightness, contrast)
                cm.postConcat(adjustCm)
                paint.colorFilter = ColorMatrixColorFilter(cm)
                canvas.drawBitmap(source, 0f, 0f, paint)
            }

            DocumentFilter.DOC_ENHANCE -> {
                // Papel a blanco manteniendo la tinta: escala de luminancia con ganancia.
                val cm = ColorMatrix()
                val scale = contrast * 1.30f
                val translate = brightness + 28f
                cm.set(floatArrayOf(
                    scale, 0f, 0f, 0f, translate,
                    0f, scale, 0f, 0f, translate,
                    0f, 0f, scale, 0f, translate,
                    0f, 0f, 0f, 1f, 0f
                ))
                paint.colorFilter = ColorMatrixColorFilter(cm)
                canvas.drawBitmap(source, 0f, 0f, paint)
            }
        }

        output
    }

    private fun applyBrightnessContrast(cm: ColorMatrix, brightness: Float, contrast: Float) {
        val scale = contrast
        val translate = (1f - scale) * 128f + brightness
        cm.set(floatArrayOf(
            scale, 0f, 0f, 0f, translate,
            0f, scale, 0f, 0f, translate,
            0f, 0f, scale, 0f, translate,
            0f, 0f, 0f, 1f, 0f
        ))
    }

    /** Estira el histograma entre dos percentiles: el "auto" de un escáner. */
    private fun autoLevels(pixels: IntArray, lowPct: Float = 0.02f, highPct: Float = 0.98f) {
        val hist = IntArray(256)
        for (p in pixels) {
            val r = (p shr 16) and 0xFF
            val g = (p shr 8) and 0xFF
            val b = p and 0xFF
            hist[((0.299f * r + 0.587f * g + 0.114f * b).toInt()).coerceIn(0, 255)]++
        }
        val total = pixels.size
        var acc = 0
        var lo = 0
        var hi = 255
        for (v in 0..255) {
            acc += hist[v]
            if (acc >= total * lowPct) { lo = v; break }
        }
        acc = 0
        for (v in 255 downTo 0) {
            acc += hist[v]
            if (acc >= total * (1f - highPct)) { hi = v; break }
        }
        if (hi - lo < 8) return
        val lut = IntArray(256) { v ->
            (((v - lo).toFloat() / (hi - lo)) * 255f).toInt().coerceIn(0, 255)
        }
        for (i in pixels.indices) {
            val p = pixels[i]
            val r = lut[(p shr 16) and 0xFF]
            val g = lut[(p shr 8) and 0xFF]
            val b = lut[p and 0xFF]
            pixels[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }
    }

    /** Luminancia por debajo de la cual está el [pct] de los píxeles. */
    private fun percentileThreshold(pixels: IntArray, pct: Float, shift: Float): Int {
        val hist = IntArray(256)
        for (p in pixels) {
            val r = (p shr 16) and 0xFF
            val g = (p shr 8) and 0xFF
            val b = p and 0xFF
            hist[((0.299f * r + 0.587f * g + 0.114f * b).toInt()).coerceIn(0, 255)]++
        }
        val target = pixels.size * pct
        var acc = 0
        for (v in 0..255) {
            acc += hist[v]
            if (acc >= target) return (v + shift).toInt().coerceIn(24, 232)
        }
        return 128
    }

    /** Lado mayor máximo del bitmap de trabajo (cámara/galería). Suficiente para 200+ dpi. */
    const val MAX_WORK_DIM = 2200

    /**
     * Decodifica un JPEG reduciendo de una vez (inSampleSize), en lugar de cargar 12 MP en RAM
     * y reescalar después. Con seis páginas eso es la diferencia entre 290 MB y 70 MB de heap.
     */
    fun decodeForWork(bytes: ByteArray, maxDim: Int = MAX_WORK_DIM): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        var sample = 1
        while (
            bounds.outWidth / (sample * 2) >= maxDim / 2 &&
            bounds.outHeight / (sample * 2) >= maxDim / 2
        ) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: return null
        return fitToMax(decoded, maxDim)
    }

    /** Escala para que el lado mayor no pase de [maxDim]; no amplía y recicla el original si sobra. */
    fun fitToMax(source: Bitmap, maxDim: Int = MAX_WORK_DIM): Bitmap {
        val longest = maxOf(source.width, source.height)
        if (longest <= maxDim) return source
        val scale = maxDim.toFloat() / longest
        val w = (source.width * scale).toInt().coerceAtLeast(1)
        val h = (source.height * scale).toInt().coerceAtLeast(1)
        val scaled = Bitmap.createScaledBitmap(source, w, h, true)
        if (scaled !== source) source.recycle()
        return scaled
    }

    /**
     * Arma una hoja con dos imágenes apiladas (frente y reverso de un carnet) sobre fondo
     * blanco, con la proporción de la hoja indicada. Cada imagen se escala completa, sin
     * deformarse ni recortarse.
     */
    fun composeCardSheet(
        front: Bitmap,
        back: Bitmap?,
        sheetWidth: Int = 1240,
        sheetHeight: Int = 1604,
        withLabels: Boolean = true
    ): Bitmap {
        val sheet = Bitmap.createBitmap(sheetWidth, sheetHeight, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(sheet)
        canvas.drawColor(Color.WHITE)

        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(96, 96, 96)
            textSize = sheetHeight * 0.020f
            isFakeBoldText = true
            letterSpacing = 0.12f
        }
        // Línea tenue entre las dos caras, para que no se confundan al imprimir.
        val divider = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(214, 214, 214)
            strokeWidth = sheetHeight * 0.0015f
        }

        val marginX = sheetWidth * 0.07f
        val slotH = sheetHeight * 0.395f
        val topStart = sheetHeight * 0.105f
        val bottomStart = sheetHeight * 0.545f
        val usableW = sheetWidth - 2 * marginX

        fun drawSlot(img: Bitmap, top: Float, label: String) {
            val scale = minOf(usableW / img.width.toFloat(), slotH / img.height.toFloat())
            val w = img.width * scale
            val h = img.height * scale
            val left = (sheetWidth - w) / 2f
            val t = top + (slotH - h) / 2f
            if (withLabels) {
                canvas.drawText(label, left, top - sheetHeight * 0.014f, labelPaint)
            }
            canvas.drawBitmap(img, null, android.graphics.RectF(left, t, left + w, t + h), paint)
        }

        drawSlot(front, topStart, "FRENTE")
        if (back != null) {
            val midY = sheetHeight * 0.515f
            canvas.drawLine(marginX, midY, sheetWidth - marginX, midY, divider)
            drawSlot(back, bottomStart, "REVERSO")
        }
        return sheet
    }
}
