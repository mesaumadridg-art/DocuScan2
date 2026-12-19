package com.example.imaging

import android.graphics.PointF

/**
 * Gira las esquinas igual que se gira la foto, para que el recorte siga señalando el mismo trozo
 * de papel.
 *
 * Las esquinas están normalizadas (0-1) sobre la foto **tal como se ve en pantalla**. Cuando el
 * usuario pulsa «Rotar», la foto gira 90° a la derecha y sus esquinas tienen que girar con ella: si
 * se quedan quietas, el recorte pasa a apuntar a otra parte de la hoja (y en una foto apaisada acaba
 * cortando una banda).
 *
 * La rotación se aplica por pasos de 90°: un punto (x, y) de la foto original acaba en (1 - y, x) en
 * la foto girada 90° a la derecha, y las cuatro esquinas cambian de nombre en consecuencia (la que
 * era abajo a la izquierda pasa a ser arriba a la izquierda).
 *
 * Acepta grados negativos o mayores de 360 (se reduce al equivalente entre 0 y 270).
 */
fun girarEsquinas(corners: QuadCorners, grados: Int): QuadCorners {
    var c = corners
    val pasos = (((grados / 90) % 4) + 4) % 4
    repeat(pasos) {
        c = QuadCorners(
            topLeft = PointF(1f - c.bottomLeft.y, c.bottomLeft.x),
            topRight = PointF(1f - c.topLeft.y, c.topLeft.x),
            bottomRight = PointF(1f - c.topRight.y, c.topRight.x),
            bottomLeft = PointF(1f - c.bottomRight.y, c.bottomRight.x)
        )
    }
    return c
}
