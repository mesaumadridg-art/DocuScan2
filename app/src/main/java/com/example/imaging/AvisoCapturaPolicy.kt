package com.example.imaging

/**
 * Reglas de los avisos de captura, separadas del analizador para poder probarlas sin cámara
 * ni emulador.
 *
 * Son dos comprobaciones independientes del contenido: que la hoja no se salga del encuadre
 * (no se puede arreglar después) y que la foto no salga movida (se detecta comparando la nitidez
 * con la que venía teniendo la misma escena).
 */
object AvisoCapturaPolicy {

    /** Margen normalizado por debajo del cual se considera que el papel toca el borde. */
    const val BORDE = 0.02f

    /** Caída de nitidez respecto a la referencia que se interpreta como movimiento. */
    const val CAIDA = 0.45f

    /**
     * Por debajo de esta nitidez no se juzga: la escena es lisa y cualquier cosa parece borrosa.
     * El valor sale de medir una foto real de documento (30 de nitidez, ver `NitidezTest`): un
     * umbral más alto —40, puesto a ojo al principio— dejaba el aviso sin dispararse nunca.
     */
    const val NITIDEZ_MINIMA = 10f

    /**
     * ¿La hoja se sale del encuadre? Solo se juzga cuando las esquinas vienen de una detección
     * real; el marco propuesto siempre está dentro y daría un aviso falso.
     */
    fun noCabe(origen: OrigenDeteccion, c: QuadCorners): Boolean {
        if (origen != OrigenDeteccion.DETECTADO) return false
        val pts = listOf(c.topLeft, c.topRight, c.bottomRight, c.bottomLeft)
        return pts.any { it.x < BORDE || it.x > 1f - BORDE || it.y < BORDE || it.y > 1f - BORDE }
    }

    /**
     * ¿La nitidez cayó respecto a la referencia de la escena? La referencia es la mediana de los
     * últimos cuadros: así el umbral se adapta al papel, a la luz y a la distancia.
     */
    fun esBorroso(nitidez: Float, referencia: Float): Boolean =
        referencia > NITIDEZ_MINIMA && nitidez < referencia * CAIDA

    /** Mediana de una muestra; se usa para la referencia de nitidez. */
    fun mediana(valores: List<Float>): Float {
        if (valores.isEmpty()) return 0f
        return valores.sorted()[valores.size / 2]
    }
}
