package com.example.imaging

import android.graphics.PointF
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class EsquinasTest {

    private val hoja = QuadCorners(
        topLeft = PointF(0.1f, 0.2f),
        topRight = PointF(0.9f, 0.2f),
        bottomRight = PointF(0.9f, 0.8f),
        bottomLeft = PointF(0.1f, 0.8f)
    )

    private fun assertCerca(esperado: PointF, real: PointF) {
        assertEquals(esperado.x, real.x, 0.0001f)
        assertEquals(esperado.y, real.y, 0.0001f)
    }

    /** Al girar 90° a la derecha, el rectángulo se acuesta: ancho y alto se intercambian. */
    @Test
    fun girar90_intercambiaAnchoYAlto() {
        val g = girarEsquinas(hoja, 90)
        assertCerca(PointF(0.2f, 0.1f), g.topLeft)
        assertCerca(PointF(0.8f, 0.1f), g.topRight)
        assertCerca(PointF(0.8f, 0.9f), g.bottomRight)
        assertCerca(PointF(0.2f, 0.9f), g.bottomLeft)

        // Antes medía 0,8 de ancho y 0,6 de alto; ahora al revés.
        assertEquals(0.6f, g.topRight.x - g.topLeft.x, 0.0001f)
        assertEquals(0.8f, g.bottomLeft.y - g.topLeft.y, 0.0001f)
    }

    @Test
    fun cuatroGiros_vuelveAlaOriginal() {
        var c = hoja
        repeat(4) { c = girarEsquinas(c, 90) }
        assertCerca(hoja.topLeft, c.topLeft)
        assertCerca(hoja.topRight, c.topRight)
        assertCerca(hoja.bottomRight, c.bottomRight)
        assertCerca(hoja.bottomLeft, c.bottomLeft)
    }

    @Test
    fun giroYVuelta_dejaTodoIgual() {
        val vuelta = girarEsquinas(girarEsquinas(hoja, 90), -90)
        assertCerca(hoja.topLeft, vuelta.topLeft)
        assertCerca(hoja.bottomRight, vuelta.bottomRight)
    }

    @Test
    fun sinGiro_oVueltaCompleta_noTocaNada() {
        assertEquals(hoja, girarEsquinas(hoja, 0))
        assertEquals(hoja, girarEsquinas(hoja, 360))
        assertEquals(hoja, girarEsquinas(hoja, -360))
    }

    /** El marco de toda la foto sigue siendo el marco de toda la foto, se gire como se gire. */
    @Test
    fun marcoCompleto_sigueCompleto() {
        val completo = QuadCorners()
        for (g in listOf(90, 180, 270)) {
            val r = girarEsquinas(completo, g)
            assertCerca(PointF(0f, 0f), r.topLeft)
            assertCerca(PointF(1f, 0f), r.topRight)
            assertCerca(PointF(1f, 1f), r.bottomRight)
            assertCerca(PointF(0f, 1f), r.bottomLeft)
        }
    }
}
