package com.example.imaging

import android.graphics.Bitmap
import android.graphics.PointF
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Detector de hoja por «papelidad».
 *
 * La idea viene de estudiar cómo lo resuelve CamScanner: en vez de buscar bordes sueltos y quedarse
 * con el contorno más grande (que en una foto de escritorio es el teclado o la mesa), se busca **la
 * región que parece papel**: grande, clara y lisa. Después se ajusta su cuadrilátero a los bordes
 * reales midiendo el gradiente, porque el umbral de brillo siempre deja el marco unos píxeles por
 * dentro cuando el papel tiene sombra en el borde.
 *
 * Se probó con las seis fotos reales del usuario (hoja sobre el teclado de un portátil) y con las
 * cuatro del banco: el geométrico anterior cortaba el texto en 4 de 6; este deja la hoja completa en
 * las seis, con un 2 % de margen para no cortar una línea por unos píxeles.
 *
 * Todo en Kotlin puro: sin OpenCV, para no sumar 20 MB de APK. Trabaja sobre una copia reducida a
 * 900 px de lado mayor, que es de sobra para localizar bordes y cuesta una décima parte.
 */
object PaperDetector {

    /** Lado mayor de trabajo. Suficiente para el borde, barato en CPU. */
    private const val WORK = 900

    /** Márgenes de umbral que se prueban; el papel puede venir más o menos iluminado. */
    private val UMBRALES = intArrayOf(140, 155, 170, 185, 200)

    /** Área mínima y máxima que puede ocupar una hoja en el encuadre. */
    private const val AREA_MIN = 0.06f
    private const val AREA_MAX = 0.75f

    /** Radio y muestras del ajuste fino a los bordes reales. */
    private const val RADIO = 16
    private const val MUESTRAS = 28

    /** Cuánto se agranda el marco al final: mejor sobrar fondo que cortar una línea. */
    private const val MARGEN = 0.02f

    fun detect(bitmap: Bitmap): QuadCorners? {
        val escala = WORK.toFloat() / max(bitmap.width, bitmap.height)
        val w = (bitmap.width * escala).roundToInt().coerceAtLeast(16)
        val h = (bitmap.height * escala).roundToInt().coerceAtLeast(16)
        val reducido = Bitmap.createScaledBitmap(bitmap, w, h, true)
        val pixeles = IntArray(w * h)
        reducido.getPixels(pixeles, 0, w, 0, 0, w, h)
        if (reducido !== bitmap) reducido.recycle()

        // 1. Gris y suavizado: el ruido del sensor rompe la segmentación si no se filtra.
        val gris = FloatArray(w * h)
        for (i in pixeles.indices) {
            val c = pixeles[i]
            gris[i] = (((c shr 16) and 0xFF) * 0.299f + ((c shr 8) and 0xFF) * 0.587f + (c and 0xFF) * 0.114f)
        }
        val suave = boxBlur(gris, w, h, 2)

        // 2. Se prueban varios umbrales y gana la region con mejor puntuacion de «papelidad».
        val eleccion = elegirRegion(gris, suave, w, h) ?: return null
        val region = eleccion.mascara
        val esquinas = esquinasDeRegion(region, w, h) ?: return null

        val enImagen = esquinas.map { PointF(it.x / escala, it.y / escala) }
        val refinado = refinar(bitmap, ordenar(enImagen))
        val cuadro = dilatado(refinado, bitmap.width, bitmap.height)
        // El resto del editor trabaja con coordenadas normalizadas (0-1).
        return QuadCorners(
            topLeft = PointF(cuadro.topLeft.x / bitmap.width, cuadro.topLeft.y / bitmap.height),
            topRight = PointF(cuadro.topRight.x / bitmap.width, cuadro.topRight.y / bitmap.height),
            bottomRight = PointF(cuadro.bottomRight.x / bitmap.width, cuadro.bottomRight.y / bitmap.height),
            bottomLeft = PointF(cuadro.bottomLeft.x / bitmap.width, cuadro.bottomLeft.y / bitmap.height)
        )
    }

    /**
     * Lo que eligió el detector, con sus números. Se expone para poder comparar el port con el
     * prototipo en Python foto por foto: cuando algo falla, lo que importa es **qué región eligió**,
     * no cómo quedó el recorte.
     */
    data class Eleccion(
        val mascara: BooleanArray,
        val etiqueta: Int,
        val w: Int,
        val h: Int,
        val umbral: Int,
        val punt: Float,
        val area: Float,
        val brillo: Float,
        val lisura: Float,
        val relleno: Float,
        val aspecto: Float,
        val toca: Int,
        val caja: IntArray
    )

    /** Región elegida y esquinas que salen de ella, para comparar con el prototipo. */
    data class Depuracion(val eleccion: Eleccion, val esquinas: List<PointF>?)

    /** Prepara la imagen igual que [detect] y devuelve la región elegida y sus esquinas. */
    fun depurar(bitmap: Bitmap): Depuracion? {
        val escala = WORK.toFloat() / max(bitmap.width, bitmap.height)
        val w = (bitmap.width * escala).roundToInt().coerceAtLeast(16)
        val h = (bitmap.height * escala).roundToInt().coerceAtLeast(16)
        val reducido = Bitmap.createScaledBitmap(bitmap, w, h, true)
        val pixeles = IntArray(w * h)
        reducido.getPixels(pixeles, 0, w, 0, 0, w, h)
        if (reducido !== bitmap) reducido.recycle()
        val gris = FloatArray(w * h)
        for (i in pixeles.indices) {
            val c = pixeles[i]
            gris[i] = (((c shr 16) and 0xFF) * 0.299f + ((c shr 8) and 0xFF) * 0.587f + (c and 0xFF) * 0.114f)
        }
        val suave = boxBlur(gris, w, h, 2)
        val eleccion = elegirRegion(gris, suave, w, h) ?: return null
        val esquinas = esquinasDeRegion(eleccion.mascara, w, h)
            ?.map { PointF(it.x / escala, it.y / escala) }
        return Depuracion(eleccion, esquinas)
    }

    /** Elige la región que parece papel: grande, clara y lisa. Devuelve también por qué. */
    private fun elegirRegion(gris: FloatArray, suave: FloatArray, w: Int, h: Int): Eleccion? {
        var mejorPunt = -1f
        var mejorRegion: IntArray? = null
        var mejorEtiqueta = 0
        var mejorUmbral = 0
        var mejorDatos: Eleccion? = null

        for (umbral in UMBRALES) {
            val binaria = BooleanArray(w * h) { suave[it] > umbral }
            val limpia = abrir(cerrar(binaria, w, h, 4), w, h, 4)

            val etiquetas = IntArray(w * h) { -1 }
            var total = 0
            for (i in 0 until w * h) {
                if (!limpia[i] || etiquetas[i] >= 0) continue
                total++
                flood(limpia, etiquetas, w, h, i, total)
            }
            if (total == 0) continue

            // Estadisticas en una sola pasada: area, caja, brillo y varianza por etiqueta.
            val area = IntArray(total + 1)
            val minX = IntArray(total + 1) { w }
            val maxX = IntArray(total + 1) { -1 }
            val minY = IntArray(total + 1) { h }
            val maxY = IntArray(total + 1) { -1 }
            val suma = DoubleArray(total + 1)
            val sumaCuad = DoubleArray(total + 1)
            for (i in 0 until w * h) {
                val e = etiquetas[i]
                if (e <= 0) continue
                val x = i % w
                val y = i / w
                area[e]++
                if (x < minX[e]) minX[e] = x
                if (x > maxX[e]) maxX[e] = x
                if (y < minY[e]) minY[e] = y
                if (y > maxY[e]) maxY[e] = y
                val v = gris[i].toDouble()
                suma[e] += v
                sumaCuad[e] += v * v
            }

            for (e in 1..total) {
                val frac = area[e].toFloat() / (w * h)
                if (frac < AREA_MIN || frac > AREA_MAX) continue

                val brillo = (suma[e] / area[e]).toFloat()
                val varianza = (sumaCuad[e] / area[e] - brillo.toDouble() * brillo).coerceAtLeast(0.0)
                val lisura = 1f - min(1f, kotlin.math.sqrt(varianza).toFloat() / 60f)

                val cw = (maxX[e] - minX[e] + 1).coerceAtLeast(1)
                val ch = (maxY[e] - minY[e] + 1).coerceAtLeast(1)
                val relleno = area[e].toFloat() / (cw * ch)
                val aspecto = max(cw, ch).toFloat() / min(cw, ch)
                val penal = if (aspecto in 1.1f..1.9f) 0f else 0.4f
                val toca = listOf(minX[e] <= 2, minY[e] <= 2, maxX[e] >= w - 3, maxY[e] >= h - 3).count { it }
                val punt = frac * 2f + brillo / 255f + lisura * 0.8f + relleno * 0.6f - penal - toca * 0.15f

                if (punt > mejorPunt) {
                    mejorPunt = punt
                    mejorRegion = etiquetas.copyOf()
                    mejorEtiqueta = e
                    mejorUmbral = umbral
                    mejorDatos = Eleccion(
                        mascara = BooleanArray(0), etiqueta = e, w = w, h = h, umbral = umbral,
                        punt = punt, area = frac, brillo = brillo, lisura = lisura,
                        relleno = relleno, aspecto = aspecto, toca = toca,
                        caja = intArrayOf(minX[e], minY[e], cw, ch)
                    )
                }
            }
        }

        val region = mejorRegion ?: return null
        val datos = mejorDatos ?: return null
        return datos.copy(
            mascara = BooleanArray(w * h) { region[it] == mejorEtiqueta },
            umbral = mejorUmbral
        )
    }

    // ------------------------------------------------------------------ morfología y etiquetado

    /** Dilatación con kernel cuadrado, separable (horizontal y luego vertical). */
    private fun dilatar(m: BooleanArray, w: Int, h: Int, r: Int): BooleanArray {
        val tmp = BooleanArray(w * h)
        for (y in 0 until h) {
            for (x in 0 until w) {
                var v = false
                var d = -r
                while (d <= r && !v) {
                    val nx = x + d
                    if (nx in 0 until w && m[y * w + nx]) v = true
                    d++
                }
                tmp[y * w + x] = v
            }
        }
        val out = BooleanArray(w * h)
        for (x in 0 until w) {
            for (y in 0 until h) {
                var v = false
                var d = -r
                while (d <= r && !v) {
                    val ny = y + d
                    if (ny in 0 until h && tmp[ny * w + x]) v = true
                    d++
                }
                out[y * w + x] = v
            }
        }
        return out
    }

    /** Erosión con kernel cuadrado, separable. */
    private fun erosionar(m: BooleanArray, w: Int, h: Int, r: Int): BooleanArray {
        val tmp = BooleanArray(w * h)
        for (y in 0 until h) {
            for (x in 0 until w) {
                var v = true
                var d = -r
                while (d <= r && v) {
                    val nx = x + d
                    if (nx !in 0 until w || !m[y * w + nx]) v = false
                    d++
                }
                tmp[y * w + x] = v
            }
        }
        val out = BooleanArray(w * h)
        for (x in 0 until w) {
            for (y in 0 until h) {
                var v = true
                var d = -r
                while (d <= r && v) {
                    val ny = y + d
                    if (ny !in 0 until h || !tmp[ny * w + x]) v = false
                    d++
                }
                out[y * w + x] = v
            }
        }
        return out
    }

    /** Cierre: rellena huecos oscuros dentro del papel. */
    private fun cerrar(m: BooleanArray, w: Int, h: Int, r: Int) = erosionar(dilatar(m, w, h, r), w, h, r)

    /** Apertura: borra motas claras sueltas. */
    private fun abrir(m: BooleanArray, w: Int, h: Int, r: Int) = dilatar(erosionar(m, w, h, r), w, h, r)

    /** Etiquetado por inundación (8 vecinos). Devuelve el número de píxeles de la región. */
    private fun flood(mascara: BooleanArray, etiquetas: IntArray, w: Int, h: Int, inicio: Int, etiqueta: Int): Int {
        val pila = IntArray(w * h)
        var tope = 0
        pila[tope++] = inicio
        etiquetas[inicio] = etiqueta
        var cuenta = 0
        while (tope > 0) {
            val i = pila[--tope]
            cuenta++
            val x = i % w
            val y = i / w
            for (dy in -1..1) {
                val ny = y + dy
                if (ny < 0 || ny >= h) continue
                for (dx in -1..1) {
                    if (dx == 0 && dy == 0) continue
                    val nx = x + dx
                    if (nx < 0 || nx >= w) continue
                    val n = ny * w + nx
                    if (mascara[n] && etiquetas[n] < 0) {
                        etiquetas[n] = etiqueta
                        pila[tope++] = n
                    }
                }
            }
        }
        return cuenta
    }

    private fun boxBlur(origen: FloatArray, w: Int, h: Int, radio: Int): FloatArray {
        val tmp = FloatArray(w * h)
        val salida = FloatArray(w * h)
        for (y in 0 until h) {
            for (x in 0 until w) {
                var s = 0f; var n = 0
                for (dx in -radio..radio) {
                    val nx = x + dx
                    if (nx in 0 until w) { s += origen[y * w + nx]; n++ }
                }
                tmp[y * w + x] = s / n
            }
        }
        for (x in 0 until w) {
            for (y in 0 until h) {
                var s = 0f; var n = 0
                for (dy in -radio..radio) {
                    val ny = y + dy
                    if (ny in 0 until h) { s += tmp[ny * w + x]; n++ }
                }
                salida[y * w + x] = s / n
            }
        }
        return salida
    }

    /** Del borde de la región a cuatro esquinas. Null si no consigue un cuadrilátero. */
    private fun esquinasDeRegion(region: BooleanArray, w: Int, h: Int): List<P>? {
        val puntos = ArrayList<Int>(2048)
        for (i in 0 until w * h) {
            if (!region[i]) continue
            val x = i % w
            val y = i / w
            // Solo el borde de la región: los de dentro no aportan al casco y son miles.
            if (x == 0 || y == 0 || x == w - 1 || y == h - 1 ||
                !region[i - 1] || !region[i + 1] || !region[i - w] || !region[i + w]
            ) {
                puntos.add(i)
            }
        }
        if (puntos.size < 8) return null
        val esquinas = cuadrilatero(puntos, w)
        return if (esquinas.size == 4) esquinas else null
    }

    // ------------------------------------------------------------------ geometría

    private data class P(val x: Float, val y: Float)

    /** Casco convexo (monotone chain) y simplificación hasta cuatro vértices. */
    private fun cuadrilatero(pixeles: ArrayList<Int>, w: Int): List<P> {
        val pts = pixeles.map { P((it % w).toFloat(), (it / w).toFloat()) }.distinct()
        if (pts.size < 4) return emptyList()
        val ordenados = pts.sortedWith(compareBy({ it.x }, { it.y }))

        fun cruz(o: P, a: P, b: P) = (a.x - o.x) * (b.y - o.y) - (a.y - o.y) * (b.x - o.x)

        val inferior = ArrayList<P>()
        for (p in ordenados) {
            while (inferior.size >= 2 && cruz(inferior[inferior.size - 2], inferior[inferior.size - 1], p) <= 0) {
                inferior.removeAt(inferior.size - 1)
            }
            inferior.add(p)
        }
        val superior = ArrayList<P>()
        for (p in ordenados.asReversed()) {
            while (superior.size >= 2 && cruz(superior[superior.size - 2], superior[superior.size - 1], p) <= 0) {
                superior.removeAt(superior.size - 1)
            }
            superior.add(p)
        }
        val casco = (inferior.dropLast(1) + superior.dropLast(1))
        if (casco.size < 4) return emptyList()

        val perimetro = casco.indices.sumOf { i ->
            val a = casco[i]; val b = casco[(i + 1) % casco.size]
            kotlin.math.hypot((b.x - a.x).toDouble(), (b.y - a.y).toDouble())
        }.toFloat()

        // El contorno es un polígono cerrado: simplificarlo como una línea abierta (del primer
        // punto al último) deja fuera el lado que los une y devuelve puntos que no son esquinas.
        // Fue el fallo que hacía recortes del 25 % con el resto de la segmentación correcta.
        if (casco.size == 4) return casco
        var epsilon = 0.02f * perimetro
        while (epsilon < 0.30f * perimetro) {
            val simplificado = simplificarCiclo(casco, epsilon)
            if (simplificado.size == 4) return simplificado
            if (simplificado.size < 4) break
            epsilon *= 1.15f
        }
        // Sin cuatro vértices: se usa el rectángulo mínimo, que siempre existe.
        return rectanguloMinimo(casco)
    }

    /** Douglas-Peucker sobre un polígono cerrado: se parte por los dos puntos más alejados. */
    private fun simplificarCiclo(p: List<P>, epsilon: Float): List<P> {
        if (p.size < 4) return p
        val cx = p.map { it.x }.average().toFloat()
        val cy = p.map { it.y }.average().toFloat()

        fun dist(a: P, b: P) = kotlin.math.hypot((a.x - b.x).toDouble(), (a.y - b.y).toDouble()).toFloat()

        val a = p.indices.maxByOrNull { dist(p[it], P(cx, cy)) } ?: return p
        val b = p.indices.maxByOrNull { dist(p[it], p[a]) } ?: return p
        if (a == b) return p

        fun cadena(desde: Int, hasta: Int): List<P> {
            val out = ArrayList<P>()
            var i = desde
            while (true) {
                out.add(p[i])
                if (i == hasta) break
                i = (i + 1) % p.size
            }
            return out
        }

        val uno = simplificar(cadena(a, b), epsilon)
        val dos = simplificar(cadena(b, a), epsilon)
        return (uno.dropLast(1) + dos.dropLast(1)).distinct()
    }

    private fun simplificar(pts: List<P>, epsilon: Float): List<P> {
        if (pts.size < 3) return pts
        var maxDist = 0f
        var indice = 0
        val a = pts.first(); val b = pts.last()
        for (i in 1 until pts.size - 1) {
            val d = distanciaAPunto(pts[i], a, b)
            if (d > maxDist) { maxDist = d; indice = i }
        }
        return if (maxDist > epsilon) {
            val izq = simplificar(pts.subList(0, indice + 1), epsilon)
            val der = simplificar(pts.subList(indice, pts.size), epsilon)
            izq.dropLast(1) + der
        } else {
            listOf(a, b)
        }
    }

    private fun distanciaAPunto(p: P, a: P, b: P): Float {
        val dx = b.x - a.x; val dy = b.y - a.y
        val norma = kotlin.math.hypot(dx.toDouble(), dy.toDouble()).toFloat()
        if (norma < 1e-4f) return kotlin.math.hypot((p.x - a.x).toDouble(), (p.y - a.y).toDouble()).toFloat()
        return abs(dy * p.x - dx * p.y + b.x * a.y - b.y * a.x) / norma
    }

    private fun rectanguloMinimo(pts: List<P>): List<P> {
        var mejorArea = Float.MAX_VALUE
        var mejor: List<P> = emptyList()
        for (k in 0 until 90) {
            val ang = Math.toRadians(k.toDouble())
            val cos = kotlin.math.cos(ang).toFloat()
            val sin = kotlin.math.sin(ang).toFloat()
            val rot = pts.map { P(it.x * cos + it.y * sin, -it.x * sin + it.y * cos) }
            val minX = rot.minOf { it.x }; val maxX = rot.maxOf { it.x }
            val minY = rot.minOf { it.y }; val maxY = rot.maxOf { it.y }
            val area = (maxX - minX) * (maxY - minY)
            if (area < mejorArea) {
                mejorArea = area
                val esquinas = listOf(P(minX, minY), P(maxX, minY), P(maxX, maxY), P(minX, maxY))
                mejor = esquinas.map { P(it.x * cos - it.y * sin, it.x * sin + it.y * cos) }
            }
        }
        return mejor
    }

    private fun ordenar(pts: List<PointF>): List<PointF> {
        val cx = pts.map { it.x }.average().toFloat()
        val cy = pts.map { it.y }.average().toFloat()
        val orden = pts.sortedBy { atan2((it.y - cy).toDouble(), (it.x - cx).toDouble()) }
        val inicio = orden.indices.minByOrNull { orden[it].x + orden[it].y } ?: 0
        return orden.drop(inicio) + orden.take(inicio)
    }

    /**
     * Ajusta cada lado al borde real. El umbral deja el marco por dentro cuando hay sombra; aquí se
     * busca el máximo gradiente a lo largo de la normal del lado, se ajusta una recta por mínimos
     * cuadrados con esos puntos y las cuatro intersecciones dan las esquinas definitivas.
     */
    private fun refinar(bitmap: Bitmap, esquinas: List<PointF>): List<PointF> {
        if (esquinas.size != 4) return esquinas
        val w = bitmap.width
        val h = bitmap.height
        val gris = IntArray(w * h)
        val pix = IntArray(w * h)
        bitmap.getPixels(pix, 0, w, 0, 0, w, h)
        for (i in pix.indices) {
            val c = pix[i]
            gris[i] = (((c shr 16) and 0xFF) * 299 + ((c shr 8) and 0xFF) * 587 + (c and 0xFF) * 114) / 1000
        }
        fun g(x: Int, y: Int): Float = if (x in 0 until w && y in 0 until h) gris[y * w + x].toFloat() else 0f

        val rectas = ArrayList<FloatArray>(4)
        for (k in 0 until 4) {
            val a = esquinas[k]
            val b = esquinas[(k + 1) % 4]
            val dx = b.x - a.x
            val dy = b.y - a.y
            val largo = kotlin.math.hypot(dx.toDouble(), dy.toDouble()).toFloat()
            if (largo < 10f) return esquinas
            val ux = dx / largo
            val uy = dy / largo
            val nx = -uy
            val ny = ux
            var sx = 0.0; var sy = 0.0; var sxx = 0.0; var sxy = 0.0; var syy = 0.0
            var cuenta = 0
            for (m in 0 until MUESTRAS) {
                val t = 0.15f + (0.70f * m / (MUESTRAS - 1))
                val bx = a.x + ux * (t * largo)
                val by = a.y + uy * (t * largo)
                var mejorV = 0f
                var px = 0f
                var py = 0f
                for (s in -RADIO..RADIO) {
                    val x = bx + nx * s
                    val y = by + ny * s
                    val xi = x.roundToInt(); val yi = y.roundToInt()
                    if (xi < 1 || yi < 1 || xi >= w - 1 || yi >= h - 1) continue
                    val gxv = (g(xi + 1, yi) - g(xi - 1, yi)) * 0.5f
                    val gyv = (g(xi, yi + 1) - g(xi, yi - 1)) * 0.5f
                    val v = abs(gxv * nx + gyv * ny)
                    if (v > mejorV) { mejorV = v; px = x; py = y }
                }
                if (mejorV > 45f) {
                    sx += px; sy += py; sxx += px * px; sxy += px * py; syy += py * py; cuenta++
                }
            }
            if (cuenta < 8) return esquinas
            // dirección principal por covarianza (equivale a fitLine)
            val mx = sx / cuenta; val my = sy / cuenta
            val cxx = sxx / cuenta - mx * mx
            val cxy = sxy / cuenta - mx * my
            val cyy = syy / cuenta - my * my
            val ang = 0.5 * atan2(2 * cxy, cxx - cyy)
            rectas.add(floatArrayOf(kotlin.math.cos(ang).toFloat(), kotlin.math.sin(ang).toFloat(), mx.toFloat(), my.toFloat()))
        }

        fun cruce(r1: FloatArray, r2: FloatArray): PointF? {
            val det = r1[0] * (-r2[1]) - r1[1] * (-r2[0])
            if (abs(det) < 1e-6f) return null
            val t = ((r2[2] - r1[2]) * (-r2[1]) - (r2[3] - r1[3]) * (-r2[0])) / det
            return PointF(r1[2] + t * r1[0], r1[3] + t * r1[1])
        }

        val nuevas = listOf(
            cruce(rectas[3], rectas[0]),
            cruce(rectas[0], rectas[1]),
            cruce(rectas[1], rectas[2]),
            cruce(rectas[2], rectas[3])
        )
        if (nuevas.any { it == null }) return esquinas
        val salida = nuevas.map { it!! }
        val tope = 0.10f * max(w, h)
        for (i in 0 until 4) {
            if (salida[i].x < 0f || salida[i].x > w - 1f || salida[i].y < 0f || salida[i].y > h - 1f) return esquinas
            if (abs(salida[i].x - esquinas[i].x) > tope || abs(salida[i].y - esquinas[i].y) > tope) return esquinas
        }
        return salida
    }

    private fun dilatado(pts: List<PointF>, w: Int, h: Int): QuadCorners {
        val cx = pts.map { it.x }.average().toFloat()
        val cy = pts.map { it.y }.average().toFloat()
        val f = 1f + MARGEN
        val out = pts.map {
            PointF(
                (cx + (it.x - cx) * f).coerceIn(0f, w - 1f),
                (cy + (it.y - cy) * f).coerceIn(0f, h - 1f)
            )
        }
        return QuadCorners(topLeft = out[0], topRight = out[1], bottomRight = out[2], bottomLeft = out[3])
    }
}
