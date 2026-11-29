package com.example.diag

import android.graphics.Bitmap
import com.example.imaging.EdgeDetector
import com.example.imaging.ExifRotation
import com.example.imaging.ImageProcessingUtils
import com.example.imaging.PaperDetector
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Diagnóstico temporal (no se versiona): corre el detector real sobre las fotos del usuario y
 * cuenta qué devuelve, para separar «el detector falla» de «la imagen que llega es otra».
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DiagnosticoFotosTest {

    private fun area(q: com.example.imaging.QuadCorners): Float {
        val xs = floatArrayOf(q.topLeft.x, q.topRight.x, q.bottomRight.x, q.bottomLeft.x)
        val ys = floatArrayOf(q.topLeft.y, q.topRight.y, q.bottomRight.y, q.bottomLeft.y)
        var s = 0f
        for (i in 0 until 4) {
            val j = (i + 1) % 4
            s += xs[i] * ys[j] - xs[j] * ys[i]
        }
        return kotlin.math.abs(s) / 2f
    }

    @Test
    fun `detector sobre las fotos del 28 de noviembre`() {
        // Banco de pruebas: se corre solo cuando las fotos están en su sitio.
        val carpeta = File(System.getProperty("fotos.prueba") ?: "C:/Users/mesau/Downloads")
        org.junit.Assume.assumeTrue(carpeta.isDirectory)
        val fotos = listOf(
            "20261128_205829.jpg.jpeg",
            "20261128_205838.jpg.jpeg",
            "20261128_205846.jpg.jpeg",
            "20261128_205903.jpg.jpeg"
        )
        for (nombre in fotos) {
            val f = File(carpeta, nombre)
            if (!f.exists()) {
                println("FALTA $nombre")
                continue
            }
            val bytes = f.readBytes()
            val exif = ExifRotation.degreesFromJpeg(bytes)
            val decodificado = ImageProcessingUtils.decodeForWork(bytes) ?: continue
            val bitmap = if (exif != 0) runBlocking { ImageProcessingUtils.rotateBitmap(decodificado, exif) }
            else decodificado

            // Los dos caminos: como decodifica la app y con la rotación aplicada.
            val sinRotar = runBlocking { EdgeDetector.detectPaperEdges(decodificado) }
            val conRotar = runBlocking { EdgeDetector.detectPaperEdges(bitmap) }
            println(
                "DIAG $nombre exif=$exif decod=${decodificado.width}x${decodificado.height} " +
                    "final=${bitmap.width}x${bitmap.height} | " +
                    "SIN-ROTAR det=${sinRotar.isDocumentDetected} area=${"%.3f".format(area(sinRotar.corners))} | " +
                    "CON-ROTAR det=${conRotar.isDocumentDetected} area=${"%.3f".format(area(conRotar.corners))} msg=${conRotar.message}"
            )

            // Comparación con el prototipo: qué región elige el port y con qué números.
            val dep = PaperDetector.depurar(bitmap)
            val el = dep?.eleccion
            if (el == null) {
                println("PAPEL $nombre -> SIN REGION")
            } else {
                println("ESQ $nombre -> " + (dep.esquinas?.joinToString(" ") { "(%.0f,%.0f)".format(it.x, it.y) } ?: "null"))
                println(
                    "PAPEL $nombre umbral=${el.umbral} punt=${"%.3f".format(el.punt)} " +
                        "area=${"%.3f".format(el.area)} brillo=${"%.0f".format(el.brillo)} " +
                        "lisura=${"%.2f".format(el.lisura)} relleno=${"%.2f".format(el.relleno)} " +
                        "aspecto=${"%.2f".format(el.aspecto)} toca=${el.toca} caja=${el.caja.joinToString("x")}"
                )
                // Máscara a PNG para comparar con la referencia de Python.
                val salida = File("build/test-pdf/mask_kt_${nombre.substring(0, 15)}.png")
                salida.parentFile?.mkdirs()
                val pix = IntArray(el.w * el.h) { if (el.mascara[it]) 0xFFFFFFFF.toInt() else 0xFF000000.toInt() }
                Bitmap.createBitmap(pix, el.w, el.h, Bitmap.Config.ARGB_8888)
                    .compress(Bitmap.CompressFormat.PNG, 100, salida.outputStream())
            }
        }
    }
}
