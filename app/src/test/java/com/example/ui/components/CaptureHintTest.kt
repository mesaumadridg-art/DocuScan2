package com.example.ui.components

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.example.imaging.AvisoCaptura
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** El cartel de aviso: que aparezca con el texto correcto y que no ocupe sitio cuando no hay nada. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xhdpi")
class CaptureHintTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `avisa cuando la hoja no cabe`() {
        compose.setContent { CaptureHint(AvisoCaptura.NO_CABE) }
        compose.onNodeWithText(AvisoCaptura.NO_CABE.texto).assertIsDisplayed()
    }

    @Test
    fun `avisa cuando la foto salio movida`() {
        compose.setContent { CaptureHint(AvisoCaptura.MOVIDA) }
        compose.onNodeWithText(AvisoCaptura.MOVIDA.texto).assertIsDisplayed()
    }

    @Test
    fun `sin aviso no dibuja nada`() {
        compose.setContent { CaptureHint(AvisoCaptura.NINGUNO) }
        compose.onNodeWithText(AvisoCaptura.NO_CABE.texto).assertDoesNotExist()
        compose.onNodeWithText(AvisoCaptura.MOVIDA.texto).assertDoesNotExist()
    }
}
