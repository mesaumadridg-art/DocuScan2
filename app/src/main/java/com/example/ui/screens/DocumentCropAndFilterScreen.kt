package com.example.ui.screens

import android.graphics.Bitmap
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.ui.platform.LocalContext
import com.example.data.PdfPageSize
import kotlinx.coroutines.launch
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.AddAPhoto
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.CropFree
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Filter
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.RotateRight
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.imaging.DocumentFilter
import com.example.ui.components.InteractiveCropCanvas
import com.example.ui.theme.brandAction
import com.example.ui.theme.brandActionContent
import com.example.ui.viewmodels.EditorViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class EditModeTab(val title: String) {
    CROP("Recorte"),
    FILTERS("Filtros"),
    ADJUSTMENTS("Ajustes")
}

@Composable
fun DocumentCropAndFilterScreen(
    editorViewModel: EditorViewModel,
    onNavigateBack: () -> Unit,
    onSaveSuccess: (Long) -> Unit,
    onNavigateToScanner: () -> Unit = {}
) {
    BackHandler {
        onNavigateBack()
    }

    val pages by editorViewModel.pages.collectAsState()
    val currentIndex by editorViewModel.currentPageIndex.collectAsState()
    val isSaving by editorViewModel.isSaving.collectAsState()
    val currentPreview by editorViewModel.currentPreview.collectAsState()
    val currentWork by editorViewModel.currentWork.collectAsState()

    val context = LocalContext.current
    var activeTab by remember { mutableStateOf(EditModeTab.CROP) }
    var showSaveDialog by remember { mutableStateOf(false) }
    var showAddPageDialog by remember { mutableStateOf(false) }
    var savingLayout by remember { mutableStateOf(com.example.data.PageLayout.COMPLETA) }

    // Añadir páginas desde la galería sin salir del editor.
    val addFromGalleryLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetMultipleContents()
    ) { uris ->
        if (uris.isNotEmpty()) {
            editorViewModel.addPagesFromUris(uris) { added ->
                if (added > 0) {
                    android.widget.Toast.makeText(
                        context,
                        if (added == 1) "Página agregada" else "$added páginas agregadas",
                        android.widget.Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }
    }
    // Por defecto, la hoja toma la forma del recorte: con Carta, un documento que no es carta
    // sale con bandas blancas alrededor y parece un marco que sobra.
    var selectedPageSize by remember { mutableStateOf(PdfPageSize.FIT_PAGE) }
    var documentTitleInput by remember {
        mutableStateOf("DocuScan_${SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())}")
    }

    if (pages.isEmpty()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("No hay páginas seleccionadas", color = MaterialTheme.colorScheme.onBackground)
                Spacer(modifier = Modifier.height(16.dp))
                Button(onClick = onNavigateBack) {
                    Text("Regresar al escáner")
                }
            }
        }
        return
    }

    val currentPage = pages.getOrNull(currentIndex) ?: pages.first()

    var selectedFormat by remember { mutableStateOf(com.example.data.ExportFormat.PDF) }
    val coroutineScope = androidx.compose.runtime.rememberCoroutineScope()

    // Save Confirmation Dialog with format options
    if (showAddPageDialog) {
        AlertDialog(
            onDismissRequest = { showAddPageDialog = false },
            title = { Text("Agregar páginas") },
            text = {
                Column {
                    Text(
                        "Las páginas nuevas se agregan al final de este documento.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    AddPageOption(
                        icon = Icons.Default.AddAPhoto,
                        title = "Tomar otra foto",
                        subtitle = "Abre el escáner y vuelve aquí con la página nueva"
                    ) {
                        showAddPageDialog = false
                        onNavigateToScanner()
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    AddPageOption(
                        icon = Icons.Default.PhotoLibrary,
                        title = "Elegir de la galería",
                        subtitle = "Importa una o varias imágenes de una vez"
                    ) {
                        showAddPageDialog = false
                        addFromGalleryLauncher.launch("image/*")
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showAddPageDialog = false }) { Text("Cancelar") }
            }
        )
    }

    if (showSaveDialog) {
        AlertDialog(
            onDismissRequest = { if (!isSaving) showSaveDialog = false },
            title = {
                Text(
                    text = "Guardar documento",
                    fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.titleLarge
                )
            },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        "Introduce el nombre para tu documento (${pages.size} ${if (pages.size == 1) "página" else "páginas"}):",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    OutlinedTextField(
                        value = documentTitleInput,
                        onValueChange = { documentTitleInput = it },
                        label = { Text("Nombre del documento") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("save_doc_title_input")
                    )

                    Spacer(modifier = Modifier.height(14.dp))
                    Text(
                        text = "Formato principal de guardado:",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(modifier = Modifier.height(6.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(
                            com.example.data.ExportFormat.PDF,
                            com.example.data.ExportFormat.JPG,
                            com.example.data.ExportFormat.PNG
                        ).forEach { fmt ->
                            val isSelected = selectedFormat == fmt
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = if (isSelected) brandAction() else MaterialTheme.colorScheme.surfaceVariant,
                                modifier = Modifier
                                    .weight(1f)
                                    .clickable { selectedFormat = fmt }
                            ) {
                                Column(
                                    modifier = Modifier.padding(vertical = 8.dp, horizontal = 4.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Text(
                                        text = fmt.iconLabel,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 13.sp,
                                        color = if (isSelected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        text = when (fmt) {
                                            com.example.data.ExportFormat.PDF -> "Documento"
                                            com.example.data.ExportFormat.JPG -> "Comprimido"
                                            com.example.data.ExportFormat.PNG -> "Sin pérdida"
                                            else -> ""
                                        },
                                        fontSize = 10.sp,
                                        color = if (isSelected) Color(0xFF80DEEA) else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                                    )
                                }
                            }
                        }
                    }

                    if (selectedFormat == com.example.data.ExportFormat.PDF) {
                        Spacer(modifier = Modifier.height(14.dp))
                        Text(
                            text = "Tamaño de página:",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            items(PdfPageSize.entries.size) { idx ->
                                val size = PdfPageSize.entries[idx]
                                FilterChip(
                                    selected = selectedPageSize == size,
                                    onClick = { selectedPageSize = size },
                                    label = { Text(size.displayName, fontSize = 12.sp) }
                                )
                            }
                        }
                    } else {
                        Spacer(modifier = Modifier.height(10.dp))
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = Color(0xFF009688).copy(alpha = 0.12f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "El documento se guardará en DocuScan y las páginas se exportarán directamente a tu Galería/Fotos como imágenes ${selectedFormat.iconLabel}.",
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(8.dp)
                            )
                        }
                    }

                    // Plantilla de la hoja: una imagen por página, o carnet (frente y reverso juntos).
                    if (pages.size >= 2) {
                        Spacer(modifier = Modifier.height(14.dp))
                        Text(
                            text = "Diseño de la hoja:",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            listOf(com.example.data.PageLayout.COMPLETA, com.example.data.PageLayout.CARNET).forEach { lay ->
                                val isSel = savingLayout == lay
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = if (isSel) brandAction() else MaterialTheme.colorScheme.surfaceVariant,
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("layout_${lay.name}")
                                        .clickable { savingLayout = lay }
                                ) {
                                    Column(
                                        modifier = Modifier.padding(vertical = 8.dp, horizontal = 8.dp)
                                    ) {
                                        Text(
                                            text = lay.displayName,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 12.sp,
                                            color = if (isSel) brandActionContent() else MaterialTheme.colorScheme.onSurface
                                        )
                                        Text(
                                            text = lay.subtitle,
                                            fontSize = 10.sp,
                                            color = if (isSel) brandActionContent() else MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                        if (savingLayout == com.example.data.PageLayout.CARNET) {
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "Se juntan de dos en dos: la primera imagen va como frente y la segunda como reverso, en la misma hoja.",
                                fontSize = 10.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        editorViewModel.saveDocument(
                            title = documentTitleInput,
                            pageSize = selectedPageSize,
                            layout = savingLayout,
                            onSuccess = { docId ->
                                coroutineScope.launch {
                                    if (selectedFormat == com.example.data.ExportFormat.JPG || selectedFormat == com.example.data.ExportFormat.PNG) {
                                        val isPng = selectedFormat == com.example.data.ExportFormat.PNG
                                        val pList = editorViewModel.repository.getPagesList(docId)
                                        editorViewModel.repository.exportAllPagesAsImages(pList, documentTitleInput, isPng)
                                        Toast.makeText(
                                            context,
                                            "Documento guardado e imágenes exportadas a Galería (${selectedFormat.iconLabel})",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                    if (selectedFormat == com.example.data.ExportFormat.PDF) {
                                        Toast.makeText(
                                            context,
                                            "Documento guardado en DocuScan",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                    showSaveDialog = false
                                    onSaveSuccess(docId)
                                }
                            },
                            onError = { err ->
                                Toast.makeText(context, "Error: $err", Toast.LENGTH_LONG).show()
                            }
                        )
                    },
                    enabled = !isSaving,
                    colors = ButtonDefaults.buttonColors(containerColor = brandAction(), contentColor = brandActionContent()),
                    modifier = Modifier.testTag("confirm_save_button")
                ) {
                    if (isSaving) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), color = Color.White, strokeWidth = 2.dp)
                    } else {
                        Text(
                            text = when (selectedFormat) {
                                com.example.data.ExportFormat.PDF -> "Guardar PDF"
                                com.example.data.ExportFormat.JPG -> "Guardar JPG"
                                com.example.data.ExportFormat.PNG -> "Guardar PNG"
                                else -> "Guardar documento"
                            }
                        )
                    }
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showSaveDialog = false },
                    enabled = !isSaving
                ) {
                    Text("Cancelar")
                }
            }
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0B1419))
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        // Top Toolbar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onNavigateBack,
                modifier = Modifier
                    .background(Color(0x55FFFFFF), CircleShape)
                    .size(40.dp)
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Atrás",
                    tint = Color.White
                )
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "Editar página ${currentIndex + 1} de ${pages.size}",
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center
                )
                if (currentPage.detectionMessage.isNotBlank()) {
                    Text(
                        text = currentPage.detectionMessage,
                        color = Color(0xFF64DFDF),
                        fontSize = 10.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center
                    )
                }
            }

            IconButton(
                onClick = {
                    val eraLaUltima = pages.size <= 1
                    editorViewModel.deleteCurrentPage()
                    if (eraLaUltima) {
                        Toast.makeText(context, "No quedan páginas: vuelve a capturar o importar", Toast.LENGTH_SHORT).show()
                        onNavigateBack()
                    } else {
                        Toast.makeText(context, "Página eliminada", Toast.LENGTH_SHORT).show()
                    }
                },
                modifier = Modifier
                    .padding(end = 8.dp)
                    .size(40.dp)
                    .background(Color(0x33FF5252), CircleShape)
                    .testTag("delete_current_page_button")
            ) {
                Icon(
                    imageVector = Icons.Default.Delete,
                    contentDescription = "Eliminar esta página",
                    tint = Color(0xFFFF5252),
                    modifier = Modifier.size(20.dp)
                )
            }

            Button(
                onClick = { showSaveDialog = true },
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00796B), contentColor = Color.White),
                shape = RoundedCornerShape(20.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                modifier = Modifier.testTag("save_document_toolbar_button")
            ) {
                Icon(Icons.Default.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = "Guardar",
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }

        // View Mode Tabs
        TabRow(
            selectedTabIndex = activeTab.ordinal,
            containerColor = Color(0xFF131F27),
            contentColor = Color(0xFF64DFDF),
            indicator = { tabPositions ->
                TabRowDefaults.SecondaryIndicator(
                    modifier = Modifier.tabIndicatorOffset(tabPositions[activeTab.ordinal]),
                    color = Color(0xFF00B4D8)
                )
            }
        ) {
            EditModeTab.entries.forEach { tab ->
                Tab(
                    selected = activeTab == tab,
                    onClick = { activeTab = tab },
                    text = {
                        Text(
                            text = tab.title,
                            color = if (activeTab == tab) Color(0xFF64DFDF) else Color(0xFF8E9EA7),
                            fontWeight = if (activeTab == tab) FontWeight.Bold else FontWeight.Normal
                        )
                    }
                )
            }
        }

        // Main Workspace Area
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(8.dp),
            contentAlignment = Alignment.Center
        ) {
            when (activeTab) {
                EditModeTab.CROP -> {
                    InteractiveCropCanvas(
                        // La foto girada, no la original: si se pulsa «Rotar» tiene que verse.
                        bitmap = currentWork?.takeIf { it.indice == currentIndex }?.bitmap
                            ?: currentPage.rawBitmap,
                        corners = currentPage.corners,
                        // Mientras el dedo arrastra solo se mueven las esquinas: recalcular el
                        // recorte completo en cada evento es lo que hacía que el punto fuera a
                        // tirones y que la lupa no siguiera al dedo.
                        onCornersChanged = { updatedCorners ->
                            editorViewModel.updateCurrentCorners(updatedCorners, refreshPreview = false)
                        },
                        onDragFinished = { editorViewModel.refreshCurrentPreview() }
                    )
                }

                EditModeTab.FILTERS, EditModeTab.ADJUSTMENTS -> {
                    currentPreview?.let { previewBmp ->
                        Image(
                            bitmap = previewBmp.asImageBitmap(),
                            contentDescription = "Vista previa",
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(RoundedCornerShape(8.dp)),
                            contentScale = ContentScale.Fit
                        )
                    } ?: CircularProgressIndicator(color = Color(0xFF00B4D8))
                }
            }
        }

        // Bottom Contextual Control Bar
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = Color(0xFF14222B),
            shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp)
            ) {
                when (activeTab) {
                    EditModeTab.CROP -> {
                        // Herramientas compactas: icono arriba, etiqueta corta abajo. Antes eran
                        // TextButton con icono+texto que no cabían en una línea y estiraban el panel.
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CropToolButton(
                                icon = Icons.Default.AutoAwesome,
                                label = "Auto",
                                tag = "auto_detect_edges_button",
                                tint = Color(0xFF64DFDF),
                                modifier = Modifier.weight(1f),
                                onClick = { editorViewModel.autoDetectCurrentEdges() }
                            )
                            CropToolButton(
                                icon = Icons.Default.Fullscreen,
                                label = "Completa",
                                tag = "full_page_crop_button",
                                tint = Color.White,
                                modifier = Modifier.weight(1f),
                                onClick = { editorViewModel.resetCornersToFull() }
                            )
                            CropToolButton(
                                icon = Icons.Default.RotateRight,
                                label = "Rotar",
                                tag = "rotate_page_button",
                                tint = Color.White,
                                modifier = Modifier.weight(1f),
                                onClick = { editorViewModel.rotateCurrentPage() }
                            )
                            CropToolButton(
                                icon = Icons.Default.Add,
                                label = "Añadir",
                                tag = "add_page_button",
                                tint = Color(0xFF64DFDF),
                                modifier = Modifier.weight(1f),
                                onClick = { showAddPageDialog = true }
                            )
                        }
                        // Escape cuando "Auto" devuelve un marco que corta el papel: recupera el
                        // marco razonable en vez de arrastrar cuatro esquinas desde uno malo.
                        TextButton(
                            onClick = { editorViewModel.proposeInitialCorners() },
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 2.dp)
                                .testTag("propose_frame_button")
                        ) {
                            Icon(
                                Icons.Default.CropFree,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                                tint = Color(0xFFB0C4CE)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text("Volver al marco propuesto", fontSize = 12.sp, color = Color(0xFFB0C4CE))
                        }
                        if (editorViewModel.pages.value.size > 1) {
                            // Un solo ajuste para todas: sin esto, veinte hojas son veinte encuadres.
                            TextButton(
                                onClick = { editorViewModel.applyCornersToAllPages() },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 4.dp)
                                    .testTag("apply_corners_all_button")
                            ) {
                                Icon(
                                    Icons.Default.ContentCopy,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                    tint = Color(0xFF64DFDF)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    "Usar este encuadre en las ${editorViewModel.pages.value.size} páginas",
                                    fontSize = 12.sp,
                                    color = Color(0xFF64DFDF)
                                )
                            }
                        }
                    }

                    EditModeTab.FILTERS -> {
                        // Horizontal filters list
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            items(DocumentFilter.entries.size) { idx ->
                                val filter = DocumentFilter.entries[idx]
                                val isSelected = currentPage.filter == filter
                                FilterChip(
                                    selected = isSelected,
                                    onClick = { editorViewModel.setCurrentFilter(filter) },
                                    label = { Text(filter.displayName, fontSize = 12.sp) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = Color(0xFF009688),
                                        selectedLabelColor = Color.White,
                                        containerColor = Color(0xFF1E2E38),
                                        labelColor = Color(0xFFB0C4CE)
                                    ),
                                    border = null
                                )
                            }
                        }
                    }

                    EditModeTab.ADJUSTMENTS -> {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            // Brightness slider
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Brillo", color = Color(0xFFB0C4CE), fontSize = 12.sp, modifier = Modifier.width(70.dp))
                                Slider(
                                    value = currentPage.brightness,
                                    onValueChange = { editorViewModel.setCurrentBrightness(it) },
                                    valueRange = -50f..50f,
                                    colors = SliderDefaults.colors(
                                        thumbColor = Color(0xFF64DFDF),
                                        activeTrackColor = Color(0xFF009688),
                                        inactiveTrackColor = Color(0xFF2C3E4B)
                                    ),
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            // Contrast slider
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Contraste", color = Color(0xFFB0C4CE), fontSize = 12.sp, modifier = Modifier.width(70.dp))
                                Slider(
                                    value = currentPage.contrast,
                                    onValueChange = { editorViewModel.setCurrentContrast(it) },
                                    valueRange = 0.5f..2.0f,
                                    colors = SliderDefaults.colors(
                                        thumbColor = Color(0xFF64DFDF),
                                        activeTrackColor = Color(0xFF009688),
                                        inactiveTrackColor = Color(0xFF2C3E4B)
                                    ),
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }

                // La tira de miniaturas solo aporta con varias páginas; con una sola se comía
                // ~74 dp de alto que necesita la previsualización.
                if (pages.size > 1) {
                Spacer(modifier = Modifier.height(8.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    LazyRow(
                        modifier = Modifier.weight(1f),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        contentPadding = PaddingValues(horizontal = 4.dp)
                    ) {
                        itemsIndexed(pages) { index, draft ->
                            val isSelected = index == currentIndex
                            Box(
                                modifier = Modifier
                                    .size(54.dp, 64.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .border(
                                        width = if (isSelected) 2.5.dp else 1.dp,
                                        color = if (isSelected) Color(0xFF64DFDF) else Color(0xFF334B58),
                                        shape = RoundedCornerShape(8.dp)
                                    )
                                    .background(Color.DarkGray)
                                    .clickable { editorViewModel.selectPage(index) }
                            ) {
                                // Miniatura reducida a 108x128 px: subir el bitmap completo de cada
                                // página a la GPU multiplicaba la memoria por seis sin verse mejor.
                                val thumb = remember(draft.id, draft.rotation) {
                                    val src = draft.rawBitmap
                                    val target = 128
                                    val longest = maxOf(src.width, src.height)
                                    val scale = if (longest > target) target.toFloat() / longest else 1f
                                    android.graphics.Bitmap.createScaledBitmap(
                                        src,
                                        (src.width * scale).toInt().coerceAtLeast(1),
                                        (src.height * scale).toInt().coerceAtLeast(1),
                                        true
                                    ).asImageBitmap()
                                }
                                Image(
                                    bitmap = thumb,
                                    contentDescription = "Página ${index + 1}",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                                Text(
                                    text = "${index + 1}",
                                    color = Color.White,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier
                                        .align(Alignment.BottomEnd)
                                        .background(Color(0xAA000000), RoundedCornerShape(topStart = 4.dp))
                                        .padding(horizontal = 4.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }

                    // Delete current page button (if more than 1 page)
                    if (pages.size > 1) {
                        IconButton(
                            onClick = { editorViewModel.deleteCurrentPage() },
                            modifier = Modifier
                                .padding(start = 8.dp)
                                .size(40.dp)
                                .background(Color(0x33FF5252), CircleShape)
                        ) {
                            Icon(Icons.Default.Delete, contentDescription = "Eliminar página", tint = Color(0xFFFF5252), modifier = Modifier.size(20.dp))
                        }
                    }
                }
                }

                Spacer(modifier = Modifier.height(10.dp))

                // Big Prominent Primary Save Button
                Button(
                    onClick = { showSaveDialog = true },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("save_document_prominent_button"),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00796B), contentColor = Color.White),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Check,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Guardar documento",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

/**
 * Botón compacto de herramienta: icono arriba, etiqueta corta abajo.
 * Se usa con `Modifier.weight(1f)` para que los tres quepan siempre en una línea.
 */
@Composable
private fun CropToolButton(
    icon: ImageVector,
    label: String,
    tag: String,
    tint: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .testTag(tag)
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = tint,
            modifier = Modifier.size(20.dp)
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = label,
            color = tint,
            fontSize = 10.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/** Fila de opción del diálogo "Agregar páginas". */
@Composable
private fun AddPageOption(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp, horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = Color(0xFF009688), modifier = Modifier.size(26.dp))
        Spacer(modifier = Modifier.width(12.dp))
        Column {
            Text(title, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2
            )
        }
    }
}
