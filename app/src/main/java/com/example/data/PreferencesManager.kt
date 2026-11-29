package com.example.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

val Context.dataStore by preferencesDataStore(name = "docuscan_settings")

enum class ThemeMode {
    SYSTEM, LIGHT, DARK
}

enum class PdfPageSize(
    val displayName: String,
    val subtitle: String,
    /** Tamaño de la hoja en puntos PDF (1/72 in). 0 = la hoja toma la forma de la foto. */
    val widthPt: Float = 0f,
    val heightPt: Float = 0f
) {
    LETTER("Carta", "8.5 × 11 in (216 × 279 mm)", 612f, 792f),
    OFICIO("Oficio", "8.5 × 13 in (216 × 330 mm)", 612f, 936f),
    LEGAL("Legal", "8.5 × 14 in (216 × 356 mm)", 612f, 1008f),
    FIT_PAGE("Ajustar a foto", "Sin márgenes blancos"),
    A4("A4", "210 × 297 mm", 595f, 842f)
}

enum class PdfQuality(
    val dpi: Int,
    val jpegQuality: Int,
    /** Blanco y negro de 1 bit comprimido con Deflate: ~10 veces menos peso, sin color. */
    val monochrome: Boolean = false
) {
    /** ~220 dpi, buena para leer e imprimir sin que el archivo se dispare. */
    HIGH(220, 88),
    MEDIUM(170, 80),
    LOW(130, 70),

    /**
     * Texto en blanco y negro puro. Una página que pesa ~520 KB en color baja a ~25-40 KB, así que
     * cincuenta hojas pasan de 26 MB a poco más de 1 MB.
     *
     * Tiene un límite medido: al binarizar no hay grises que suavicen, así que necesita ~200 dpi
     * reales sobre la hoja. Con fotos donde la hoja ocupa un cuarto del encuadre, el recorte queda
     * en ~148 dpi y el texto pequeño se rompe. Sirve para escanear de cerca, no para fotos lejanas.
     */
    MONO(220, 0, monochrome = true);

    val displayName: String
        get() = when (this) {
            HIGH -> "Alta"
            MEDIUM -> "Media"
            LOW -> "Ligera"
            MONO -> "B/N mínimo"
        }
}

/**
 * Cómo se reparten las páginas en el PDF.
 *  - COMPLETA: una hoja por imagen (lo de siempre).
 *  - CARNET:   dos imágenes por hoja, frente arriba y reverso abajo; para documentos
 *              de identidad que se archivan juntos.
 */
enum class PageLayout(val displayName: String, val subtitle: String) {
    COMPLETA("Una por hoja", "Cada imagen ocupa su propia página"),
    CARNET("Carnet", "Frente y reverso en la misma hoja")
}

data class UserPreferences(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    // Por defecto la hoja toma la forma del recorte: cualquier banda blanca alrededor de un
    // documento que no es exactamente carta se ve como un marco que sobra.
    val defaultPageSize: PdfPageSize = PdfPageSize.FIT_PAGE,
    val defaultQuality: PdfQuality = PdfQuality.HIGH,
    val autoCaptureEnabled: Boolean = false,
    val fileNamePrefix: String = "DocuScan_"
)

class PreferencesManager(private val context: Context) {

    private object PreferencesKeys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val PAGE_SIZE = stringPreferencesKey("page_size")
        val QUALITY = stringPreferencesKey("quality")
        val AUTO_CAPTURE = booleanPreferencesKey("auto_capture")
        val FILE_PREFIX = stringPreferencesKey("file_prefix")
    }

    val preferencesFlow: Flow<UserPreferences> = context.dataStore.data.map { preferences ->
        val themeModeStr = preferences[PreferencesKeys.THEME_MODE] ?: ThemeMode.SYSTEM.name
        val pageSizeStr = preferences[PreferencesKeys.PAGE_SIZE] ?: PdfPageSize.FIT_PAGE.name
        val qualityStr = preferences[PreferencesKeys.QUALITY] ?: PdfQuality.HIGH.name
        val autoCapture = preferences[PreferencesKeys.AUTO_CAPTURE] ?: false
        val prefix = preferences[PreferencesKeys.FILE_PREFIX] ?: "DocuScan_"

        UserPreferences(
            themeMode = try { ThemeMode.valueOf(themeModeStr) } catch (e: Exception) { ThemeMode.SYSTEM },
            defaultPageSize = try { PdfPageSize.valueOf(pageSizeStr) } catch (e: Exception) { PdfPageSize.FIT_PAGE },
            defaultQuality = try { PdfQuality.valueOf(qualityStr) } catch (e: Exception) { PdfQuality.HIGH },
            autoCaptureEnabled = autoCapture,
            fileNamePrefix = prefix
        )
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.THEME_MODE] = mode.name
        }
    }

    suspend fun setPageSize(size: PdfPageSize) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.PAGE_SIZE] = size.name
        }
    }

    suspend fun setQuality(quality: PdfQuality) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.QUALITY] = quality.name
        }
    }

    suspend fun setAutoCaptureEnabled(enabled: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.AUTO_CAPTURE] = enabled
        }
    }

    suspend fun setFileNamePrefix(prefix: String) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.FILE_PREFIX] = prefix
        }
    }
}
