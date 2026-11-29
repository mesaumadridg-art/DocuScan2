package com.example.imaging

import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import kotlinx.coroutines.runBlocking
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Analiza cuadros de la cámara para dibujar el marco del documento en vivo, avisar cuando el
 * cuadrilátero se mantiene quieto y **advertir de los dos fallos que arruinan una captura**:
 * que la foto salga movida y que la hoja no quepa en el encuadre.
 *
 * Corre a ~5 fps con detección a 480 px: el detector cuesta ~90 ms a 720 px, así que 30 fps es
 * imposible y tampoco hace falta — para saber si el cuadro está firme alcanza con leerlo cuatro
 * veces por segundo.
 *
 * La nitidez no se juzga contra un número fijo (depende del papel, de la luz y del contenido): se
 * compara con la mediana de los últimos cuadros de la propia sesión. Un documento quieto da una
 * nitidez estable; cuando el pulso tiembla, cae de golpe.
 */
class LiveEdgeAnalyzer(
    private val hayCapturaEnCurso: () -> Boolean,
    private val onDeteccion: (DetectionResult) -> Unit,
    private val onCuadroEstable: () -> Unit,
) : ImageAnalysis.Analyzer {

    companion object {
        private const val TAG = "LiveEdge"
        private const val INTERVALO_MS = 200L        // ~5 fps
        private const val DIM_LIVE = 480              // el detector trabaja a esta escala
        private const val CUADROS_ESTABLES = 3
        private const val TOLERANCIA = 0.05f          // en coordenadas normalizadas
        private const val AREA_MIN = 0.10f
        private const val AREA_MAX = 0.95f
        private const val ENFRIAMIENTO_MS = 1500L

        /** Cuántos cuadros seguidos con la nitidez caída hacen falta para avisar. */
        private const val CUADROS_BORROSOS = 2

        /** Un aviso dura al menos esto: si no, parpadea y no se alcanza a leer. */
        private const val DURACION_AVISO_MS = 1200L
    }

    private val main = Handler(Looper.getMainLooper())
    private var ultimaCorrida = 0L
    private var anterior: QuadCorners? = null
    private var estables = 0
    private var ultimoDisparo = 0L

    /** Nitidez de los últimos cuadros, para tener una referencia de la propia escena. */
    private val historial = ArrayDeque<Float>()
    private var cuadrosBorrosos = 0
    private var avisoActual = AvisoCaptura.NINGUNO
    private var avisoHasta = 0L
    private var cuadros = 0

    @Volatile var activo: Boolean = true

    fun reiniciar() {
        anterior = null
        estables = 0
        historial.clear()
        cuadrosBorrosos = 0
        avisoActual = AvisoCaptura.NINGUNO
        avisoHasta = 0L
    }

    override fun analyze(image: ImageProxy) {
        try {
            val ahora = SystemClock.elapsedRealtime()
            if (!activo || hayCapturaEnCurso() || ahora - ultimaCorrida < INTERVALO_MS) return
            ultimaCorrida = ahora

            val bmp = image.toBitmap()
            val nitidez = Nitidez.medir(bmp)
            val resultado = runBlocking { EdgeDetector.detectPaperEdges(bmp, maxDim = DIM_LIVE) }
            val area = areaNormalizada(resultado.corners)

            if (resultado.isDocumentDetected && area in AREA_MIN..AREA_MAX && parecido(resultado.corners, anterior)) {
                estables++
            } else {
                estables = 0
            }
            anterior = resultado.corners

            val aviso = decidirAviso(resultado, nitidez, ahora)
            // Una linea cada ~3 s: sirve para comprobar en el emulador que el analisis corre y
            // que la nitidez se mueve en la escala esperada (un documento ronda 30).
            if (++cuadros % 15 == 0) {
                Log.d(TAG, "nitidez=$nitidez referencia=${AvisoCapturaPolicy.mediana(historial.toList())} aviso=$aviso origen=${resultado.origen}")
            }
            main.post { onDeteccion(resultado.copy(aviso = aviso)) }

            // Con la hoja fuera del encuadre no se dispara solo: la foto saldría incompleta y no
            // hay recorte que lo arregle. El movimiento, en cambio, es pasajero y no bloquea.
            val puedeDisparar = aviso != AvisoCaptura.NO_CABE
            if (puedeDisparar && estables >= CUADROS_ESTABLES && ahora - ultimoDisparo > ENFRIAMIENTO_MS) {
                estables = 0
                ultimoDisparo = ahora
                main.post { onCuadroEstable() }
            }
        } catch (t: Throwable) {
            // Un cuadro raro no puede tumbar la cámara.
            Log.w(TAG, "cuadro descartado: ${t.message}")
        } finally {
            image.close()
        }
    }

    /**
     * Decide qué advertir. Primero lo que ya no tiene arreglo después —que la hoja no quepa—,
     * y solo si eso está bien, la nitidez.
     */
    private fun decidirAviso(resultado: DetectionResult, nitidez: Float, ahora: Long): AvisoCaptura {
        val nuevo = when {
            noCabe(resultado) -> AvisoCaptura.NO_CABE
            movida(nitidez) -> AvisoCaptura.MOVIDA
            else -> AvisoCaptura.NINGUNO
        }
        if (nuevo != AvisoCaptura.NINGUNO) {
            if (nuevo != avisoActual) Log.i(TAG, "aviso=${nuevo.name} nitidez=$nitidez origen=${resultado.origen}")
            avisoActual = nuevo
            avisoHasta = ahora + DURACION_AVISO_MS
            return nuevo
        }
        // Al desaparecer se sostiene un momento, para que se pueda leer.
        return if (ahora < avisoHasta) avisoActual else AvisoCaptura.NINGUNO
    }

    /**
     * La hoja no cabe si alguna esquina del documento detectado está pegada al borde del encuadre.
     * Solo vale cuando las esquinas vienen de una detección real: el marco propuesto siempre está
     * dentro y daría un aviso falso.
     */
    private fun noCabe(resultado: DetectionResult): Boolean =
        AvisoCapturaPolicy.noCabe(resultado.origen, resultado.corners)

    /** Movimiento: la nitidez cae muy por debajo de la que venía teniendo esta misma escena. */
    private fun movida(nitidez: Float): Boolean {
        historial.addLast(nitidez)
        while (historial.size > 9) historial.removeFirst()
        val referencia = AvisoCapturaPolicy.mediana(historial.toList())

        val borroso = AvisoCapturaPolicy.esBorroso(nitidez, referencia)
        cuadrosBorrosos = if (borroso) cuadrosBorrosos + 1 else 0
        return cuadrosBorrosos >= CUADROS_BORROSOS
    }

    /** Área del cuadrilátero en coordenadas normalizadas (0..1). */
    private fun areaNormalizada(q: QuadCorners): Float {
        val pts = listOf(
            q.topLeft, q.topRight, q.bottomRight, q.bottomLeft, q.topLeft
        )
        var suma = 0f
        for (i in 0 until pts.size - 1) {
            suma += pts[i].x * pts[i + 1].y - pts[i + 1].x * pts[i].y
        }
        return abs(suma) / 2f
    }

    private fun parecido(actual: QuadCorners, previo: QuadCorners?): Boolean {
        previo ?: return false
        val pares = listOf(
            actual.topLeft to previo.topLeft,
            actual.topRight to previo.topRight,
            actual.bottomRight to previo.bottomRight,
            actual.bottomLeft to previo.bottomLeft
        )
        return pares.all { (a, b) -> abs(a.x - b.x) < TOLERANCIA && abs(a.y - b.y) < TOLERANCIA }
    }
}
