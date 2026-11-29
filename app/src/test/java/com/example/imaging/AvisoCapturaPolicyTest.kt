package com.example.imaging

import android.graphics.PointF
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Reglas de los avisos de captura. Lo que se comprueba aquí son las dos decisiones que el usuario
 * ve en pantalla: cuándo decir que la hoja no cabe y cuándo decir que salió movida.
 */
@RunWith(RobolectricTestRunner::class)
// Robolectric no trae el SDK 36 con el que compila la app; la politica no depende de la version.
@Config(sdk = [34])
class AvisoCapturaPolicyTest {

    private fun cuadro(l: Float, t: Float, r: Float, b: Float) = QuadCorners(
        topLeft = PointF(l, t),
        topRight = PointF(r, t),
        bottomRight = PointF(r, b),
        bottomLeft = PointF(l, b)
    )

    @Test
    fun `un marco propuesto pegado al borde no avisa`() {
        // El marco propuesto ocupa casi todo el encuadre por diseño; avisar sería un falso positivo.
        val marco = cuadro(0.01f, 0.01f, 0.99f, 0.99f)
        assertFalse(AvisoCapturaPolicy.noCabe(OrigenDeteccion.PROPUESTA, marco))
    }

    @Test
    fun `una deteccion que toca el borde avisa que no cabe`() {
        val hoja = cuadro(0.005f, 0.10f, 0.95f, 0.90f)
        assertTrue(AvisoCapturaPolicy.noCabe(OrigenDeteccion.DETECTADO, hoja))
    }

    @Test
    fun `una hoja entera dentro del encuadre no avisa`() {
        val hoja = cuadro(0.12f, 0.08f, 0.88f, 0.92f)
        assertFalse(AvisoCapturaPolicy.noCabe(OrigenDeteccion.DETECTADO, hoja))
    }

    @Test
    fun `una hoja que se sale por abajo avisa`() {
        val hoja = cuadro(0.12f, 0.05f, 0.88f, 0.995f)
        assertTrue(AvisoCapturaPolicy.noCabe(OrigenDeteccion.DETECTADO, hoja))
    }

    @Test
    fun `la nitidez estable no se considera movimiento`() {
        assertFalse(AvisoCapturaPolicy.esBorroso(nitidez = 180f, referencia = 200f))
    }

    @Test
    fun `la nitidez que se hunde se considera movimiento`() {
        assertTrue(AvisoCapturaPolicy.esBorroso(nitidez = 50f, referencia = 200f))
    }

    @Test
    fun `una escena lisa no se juzga`() {
        // Una pared o un papel en blanco dan nitidez baja de por sí; avisar sería molesto.
        // La referencia de una foto real de documento ronda 30 (ver NitidezTest).
        assertFalse(AvisoCapturaPolicy.esBorroso(nitidez = 8f, referencia = 12f))
    }

    @Test
    fun `la mediana resiste un cuadro malo`() {
        // Ordenada: 10, 190, 195, 198, 200, 205 -> el valor central es 198.
        val muestra = listOf(190f, 200f, 10f, 195f, 205f, 198f)
        assertEquals(198f, AvisoCapturaPolicy.mediana(muestra), 0.01f)
    }
}
