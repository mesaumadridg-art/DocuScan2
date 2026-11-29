package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.imaging.AvisoCaptura

/**
 * Cartel con el aviso de captura, pegado al borde inferior del encuadre.
 *
 * Va sobre fondo oscuro porque tiene que leerse tanto sobre un papel blanco como sobre una mesa
 * oscura; el ámbar distingue lo que impide una buena foto (la hoja fuera) del amarillo de lo que
 * solo aconseja repetir (movida).
 */
@Composable
fun CaptureHint(aviso: AvisoCaptura, modifier: Modifier = Modifier) {
    if (aviso == AvisoCaptura.NINGUNO) return
    Box(
        modifier = modifier
            .background(Color(0xE6000000), RoundedCornerShape(10.dp))
            .padding(horizontal = 14.dp, vertical = 8.dp)
    ) {
        Text(
            text = aviso.texto,
            color = if (aviso == AvisoCaptura.NO_CABE) Color(0xFFFFB74D) else Color(0xFFFFF176),
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.Center
        )
    }
}
