package com.example.imaging

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Comprueba que la medida de nitidez sirve para lo que se usa: distinguir una foto de documento
 * enfocada de una que salió movida.
 *
 * La imagen de prueba es una foto real de la hoja sobre el teclado del portátil, reducida a 640 px.
 * El «movimiento» se simula bajando la resolución y volviéndola a subir, que es exactamente lo que
 * pierde una foto movida: el detalle fino de los bordes de las letras.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class NitidezTest {

    private fun cargar(): Bitmap {
        val flujo = javaClass.classLoader!!.getResourceAsStream("hoja_nitida.jpg")
            ?: error("Falta hoja_nitida.jpg en test/resources")
        return flujo.use { BitmapFactory.decodeStream(it) }
    }

    /** Simula el movimiento: se pierde el detalle y se recupera el tamaño. */
    private fun movida(original: Bitmap): Bitmap {
        val pequena = Bitmap.createScaledBitmap(
            original,
            (original.width / 8).coerceAtLeast(2),
            (original.height / 8).coerceAtLeast(2),
            true
        )
        return Bitmap.createScaledBitmap(pequena, original.width, original.height, true)
    }

    @Test
    fun `una foto movida mide menos nitidez que la misma enfocada`() {
        val nitida = cargar()
        val borrosa = movida(nitida)

        val nNitida = Nitidez.medir(nitida)
        val nBorrosa = Nitidez.medir(borrosa)
        println("nitidez: enfocada=$nNitida movida=$nBorrosa")

        assertTrue("la foto movida debería medir bastante menos", nBorrosa < nNitida * 0.75f)
    }

    @Test
    fun `la caida de nitidez dispara el aviso de foto movida`() {
        val nitida = cargar()
        val nNitida = Nitidez.medir(nitida)
        val nBorrosa = Nitidez.medir(movida(nitida))

        assertTrue(
            "con la referencia de la escena, la foto movida debe avisar",
            AvisoCapturaPolicy.esBorroso(nBorrosa, referencia = nNitida)
        )
        assertTrue(
            "y la enfocada no debe avisar",
            !AvisoCapturaPolicy.esBorroso(nNitida, referencia = nNitida)
        )
    }
}
