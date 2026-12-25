package com.pdflab.app.feature.pdf

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.AutoFixOff
import androidx.compose.material.icons.rounded.BorderColor
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Draw
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FitScreen
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Highlight
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.OpenWith
import androidx.compose.material.icons.rounded.Rectangle
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.pdflab.app.R
import com.pdflab.app.core.AppContainer
import com.pdflab.app.core.FileExportHelper
import com.pdflab.app.engine.pdf.EditPageItem
import com.pdflab.app.engine.pdf.EditPageNumberConfig
import com.pdflab.app.engine.pdf.EditPoint
import com.pdflab.app.engine.pdf.EditWatermarkConfig
import com.pdflab.app.engine.pdf.ImageOverlayAnnotation
import com.pdflab.app.engine.pdf.PageAnnotation
import com.pdflab.app.engine.pdf.PageNumberFormat
import com.pdflab.app.engine.pdf.PageNumberPosition
import com.pdflab.app.engine.pdf.PdfThumbnailCache
import com.pdflab.app.engine.pdf.RedactAnnotation
import com.pdflab.app.engine.pdf.StampAnnotation
import com.pdflab.app.engine.pdf.StrokeAnnotation
import com.pdflab.app.engine.pdf.TextAnnotation
import com.pdflab.app.engine.pdf.WatermarkPosition
import com.pdflab.app.feature.catalog.ToolDefinition
import com.pdflab.app.ui.components.CalmCard
import com.pdflab.app.ui.components.ToolFlowScaffold
import com.pdflab.app.ui.components.ToolFlowState
import com.pdflab.app.ui.components.ToolOutput
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt

private data class PendingTextEditor(
    val existingId: String?,
    val x: Float,
    val y: Float,
    val initialText: String,
    val initialColorArgb: Int,
    val initialFontSizeSp: Float
)

@Composable
fun PdfEditScreen(
    tool: ToolDefinition,
    container: AppContainer,
    isFavorite: Boolean,
    onToggleFavorite: () -> Unit,
    onBack: () -> Unit,
    onOpenPdfInViewer: ((File, String) -> Unit)? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val vm: PdfEditViewModel = viewModel(
        key = "vm_${tool.id}",
        factory = PdfEditViewModel.factory(container)
    )
    val state by vm.uiState.collectAsStateWithLifecycle()

    var showDiscardDialog by remember { mutableStateOf(false) }
    var showPagesSheet by remember { mutableStateOf(false) }
    var showSignStampSheet by remember { mutableStateOf(false) }
    var showLayoutSheet by remember { mutableStateOf(false) }
    var showSaveSheet by remember { mutableStateOf(false) }
    var pendingTextEditor by remember { mutableStateOf<PendingTextEditor?>(null) }
    var pendingInsertIndex by remember { mutableIntStateOf(0) }
    var pendingSaveOutput by remember { mutableStateOf<ToolOutput?>(null) }

    // Auto-open exported PDF in built-in PdfViewerScreen while leaving Result screen one Back tap away
    LaunchedEffect(state.pendingAutoOpenViewer, state.exportedOutput) {
        val output = state.exportedOutput
        if (state.pendingAutoOpenViewer && output != null) {
            vm.consumeAutoOpenViewer()
            onOpenPdfInViewer?.invoke(output.file, output.displayName)
        }
    }

    val openMainPdf = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) vm.loadPdfFromUri(context, uri)
    }

    val insertPdfLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            vm.insertExternalPdf(context, uri, pendingInsertIndex) { count, err ->
                scope.launch {
                    snackbarHostState.showSnackbar(
                        err ?: context.getString(R.string.pdf_organize_inserted_count, count)
                    )
                }
            }
        }
    }

    val insertImagesLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(20)
    ) { uris ->
        if (uris.isNotEmpty()) {
            vm.insertImages(context, uris, pendingInsertIndex) { count, err ->
                scope.launch {
                    snackbarHostState.showSnackbar(
                        err ?: context.getString(R.string.pdf_organize_inserted_count, count)
                    )
                }
            }
        }
    }

    val pickSignatureImage = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        val pageId = state.currentPage?.id ?: return@rememberLauncherForActivityResult
        if (uri != null) {
            vm.addSignatureFromUri(context, pageId, uri)
        }
    }

    val createDocument = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/pdf")
    ) { uri ->
        val out = pendingSaveOutput ?: return@rememberLauncherForActivityResult
        if (uri != null) {
            vm.saveOutputToUri(context, out, uri) { ok ->
                scope.launch {
                    snackbarHostState.showSnackbar(
                        context.getString(if (ok) R.string.status_saved else R.string.error_generic)
                    )
                }
            }
        }
    }

    // Non-editing phases use PdfLab's standard calm ToolFlowScaffold
    if (state.phase != EditStudioPhase.EDITING) {
        val scaffoldState = when (state.phase) {
            EditStudioPhase.PICK -> ToolFlowState.Pick
            EditStudioPhase.LOADING -> ToolFlowState.Running(
                progress = null,
                statusMessage = stringResource(R.string.viewer_loading)
            )
            EditStudioPhase.EXPORTING -> ToolFlowState.Running(
                progress = state.exportProgress.takeIf { it > 0f },
                statusMessage = state.exportStatus.ifBlank { stringResource(R.string.status_processing) }
            )
            EditStudioPhase.RESULT -> state.exportedOutput?.let { ToolFlowState.Result(it) } ?: ToolFlowState.Pick
            EditStudioPhase.ERROR -> ToolFlowState.Error(
                state.errorMessage ?: stringResource(R.string.error_generic)
            )
            EditStudioPhase.EDITING -> ToolFlowState.Options
        }

        ToolFlowScaffold(
            title = stringResource(tool.titleRes),
            state = scaffoldState,
            isFavorite = isFavorite,
            onToggleFavorite = onToggleFavorite,
            onBack = {
                if (state.phase == EditStudioPhase.EXPORTING) vm.cancelExport()
                onBack()
            },
            onCancelRun = { vm.cancelExport() },
            onOpenResult = { output ->
                if (onOpenPdfInViewer != null) {
                    onOpenPdfInViewer(output.file, output.displayName)
                } else if (!FileExportHelper.openFile(context, output.file, output.mimeType)) {
                    scope.launch {
                        snackbarHostState.showSnackbar(context.getString(R.string.status_no_app_to_open))
                    }
                }
            },
            onOpenExternal = { output ->
                if (!FileExportHelper.openFile(context, output.file, output.mimeType)) {
                    scope.launch {
                        snackbarHostState.showSnackbar(context.getString(R.string.status_no_app_to_open))
                    }
                }
            },
            onShareResult = { output -> FileExportHelper.shareFile(context, output.file, output.mimeType) },
            onSaveResult = { output ->
                pendingSaveOutput = output
                createDocument.launch(output.displayName)
            },
            onRunAgain = { vm.resetToPick() },
            snackbarHostState = snackbarHostState,
            pickContent = {
                CalmCard {
                    Text(stringResource(tool.descriptionRes), style = MaterialTheme.typography.bodyLarge)
                    Spacer(modifier = Modifier.height(20.dp))
                    Button(
                        onClick = { openMainPdf.launch(arrayOf("application/pdf")) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(R.string.action_pick_file))
                    }
                }
            },
            optionsContent = {}
        )
        return
    }

    // Active Distraction-Free Full-Screen Studio
    fun requestClose() {
        if (state.session.hasUnsavedChanges) {
            showDiscardDialog = true
        } else {
            onBack()
        }
    }

    BackHandler(enabled = true) {
        requestClose()
    }

    val currentPage = state.currentPage
    val totalPages = state.session.pages.size

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // 1. Top Studio Bar (padded cleanly below status bar)
            Surface(
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = ::requestClose) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.action_cancel)
                        )
                    }

                    IconButton(
                        onClick = vm::undo,
                        enabled = state.canUndo,
                        modifier = Modifier.size(38.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.Undo,
                            contentDescription = stringResource(R.string.action_undo),
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    IconButton(
                        onClick = vm::redo,
                        enabled = state.canRedo,
                        modifier = Modifier.size(38.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.Redo,
                            contentDescription = stringResource(R.string.action_redo),
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    Spacer(modifier = Modifier.weight(1f))

                    // Compact Page Stepper
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = { vm.goToPage(state.currentPageIndex - 1) },
                            enabled = state.currentPageIndex > 0,
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(
                                Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                                contentDescription = stringResource(R.string.pdf_edit_prev_page_cd),
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Text(
                            text = stringResource(
                                R.string.viewer_page_counter,
                                (state.currentPageIndex + 1).coerceAtMost(totalPages.coerceAtLeast(1)),
                                totalPages
                            ),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        IconButton(
                            onClick = { vm.goToPage(state.currentPageIndex + 1) },
                            enabled = state.currentPageIndex < totalPages - 1,
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(
                                Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                contentDescription = stringResource(R.string.pdf_edit_next_page_cd),
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.width(4.dp))

                    Button(
                        onClick = { showSaveSheet = true },
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                        modifier = Modifier.height(36.dp)
                    ) {
                        Text(stringResource(R.string.action_save), style = MaterialTheme.typography.labelLarge)
                    }
                }
            }

            // 2. Center Interactive Page Canvas
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)),
                contentAlignment = Alignment.Center
            ) {
                if (currentPage != null) {
                    PdfEditPageCanvas(
                        page = currentPage,
                        pageIndex = state.currentPageIndex,
                        totalPages = totalPages,
                        cache = vm.thumbnailCache,
                        annotations = state.session.annotationsForPage(currentPage.id),
                        watermark = state.session.watermark,
                        pageNumbers = state.session.pageNumbers,
                        activeTool = state.activeTool,
                        selectedAnnotationId = state.selectedAnnotationId,
                        penColorArgb = state.penColorArgb,
                        penWidthFraction = state.penWidthFraction,
                        highlightColorArgb = state.highlightColorArgb,
                        highlightWidthFraction = state.highlightWidthFraction,
                        onSelectAnnotation = vm::selectAnnotation,
                        onAddStroke = { pts, isHl -> vm.addStroke(currentPage.id, pts, isHl) },
                        onAddRedact = { x, y, w, h -> vm.addRedactBox(currentPage.id, x, y, w, h) },
                        onRequestTextAt = { existing, nx, ny ->
                            pendingTextEditor = PendingTextEditor(
                                existingId = existing?.id,
                                x = existing?.x ?: nx,
                                y = existing?.y ?: ny,
                                initialText = existing?.text.orEmpty(),
                                initialColorArgb = existing?.colorArgb ?: state.textColorArgb,
                                initialFontSizeSp = existing?.fontSizeSp ?: state.textFontSizeSp
                            )
                        },
                        onUpdateAnnotation = { updated ->
                            vm.updateAnnotationTransform(currentPage.id, updated)
                        },
                        onDeleteAnnotation = { annId ->
                            vm.deleteAnnotation(currentPage.id, annId)
                        },
                        onEraseAt = { nx, ny ->
                            vm.eraseAt(currentPage.id, nx, ny)
                        },
                        hitTest = { nx, ny -> vm.hitTest(currentPage.id, nx, ny) }
                    )
                }
            }

            // 3. Contextual Annotate Tool Strip + Bottom 4-Tab Studio Bar (strict navigationBarsPadding)
            Surface(
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                ) {
                    if (state.activeTab == EditStudioTab.ANNOTATE) {
                        // Inline color & stroke size controls for Pen / Highlight
                        if (state.activeTool == EditToolMode.PEN || state.activeTool == EditToolMode.HIGHLIGHT) {
                            val isHl = state.activeTool == EditToolMode.HIGHLIGHT
                            val palette = if (isHl) EditHighlightColors else EditInkColors
                            val activeColor = if (isHl) state.highlightColorArgb else state.penColorArgb
                            val activeWidth = if (isHl) state.highlightWidthFraction else state.penWidthFraction
                            val sizePresets = if (isHl) {
                                listOf(0.022f to "S", 0.032f to "M", 0.046f to "L")
                            } else {
                                listOf(0.0032f to "S", 0.0055f to "M", 0.010f to "L")
                            }

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    palette.forEach { argb ->
                                        ColorDot(
                                            colorArgb = argb,
                                            selected = activeColor == argb,
                                            onClick = {
                                                if (isHl) vm.setHighlightColor(argb) else vm.setPenColor(argb)
                                            }
                                        )
                                    }
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    sizePresets.forEach { (frac, label) ->
                                        val selected = abs(activeWidth - frac) < 0.001f
                                        Surface(
                                            shape = RoundedCornerShape(10.dp),
                                            color = if (selected) {
                                                MaterialTheme.colorScheme.primaryContainer
                                            } else {
                                                MaterialTheme.colorScheme.surfaceVariant
                                            },
                                            modifier = Modifier.clickable {
                                                if (isHl) vm.setHighlightWidth(frac) else vm.setPenWidth(frac)
                                            }
                                        ) {
                                            Text(
                                                text = label,
                                                style = MaterialTheme.typography.labelMedium,
                                                color = if (selected) {
                                                    MaterialTheme.colorScheme.onPrimaryContainer
                                                } else {
                                                    MaterialTheme.colorScheme.onSurfaceVariant
                                                },
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                            )
                                        }
                                    }
                                }
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                        }

                        // Compact Annotation Tool Strip
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            val toolItems = listOf(
                                Triple(EditToolMode.SELECT, R.string.pdf_edit_tool_select, Icons.Rounded.TouchApp),
                                Triple(EditToolMode.PEN, R.string.pdf_edit_tool_pen, Icons.Rounded.Draw),
                                Triple(EditToolMode.HIGHLIGHT, R.string.pdf_edit_tool_highlight, Icons.Rounded.Highlight),
                                Triple(EditToolMode.TEXT, R.string.pdf_edit_tool_text, Icons.Rounded.TextFields),
                                Triple(EditToolMode.SIGN_STAMP, R.string.pdf_edit_tool_sign_stamp, Icons.Rounded.BorderColor),
                                Triple(EditToolMode.REDACT, R.string.pdf_edit_tool_redact, Icons.Rounded.Rectangle),
                                Triple(EditToolMode.ERASER, R.string.pdf_edit_tool_eraser, Icons.Rounded.AutoFixOff)
                            )
                            items(toolItems, key = { it.first.name }) { (toolMode, labelRes, icon) ->
                                val selected = state.activeTool == toolMode
                                FilterChip(
                                    selected = selected,
                                    onClick = {
                                        if (toolMode == EditToolMode.SIGN_STAMP) {
                                            showSignStampSheet = true
                                        } else {
                                            vm.selectTool(toolMode)
                                        }
                                    },
                                    leadingIcon = {
                                        Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp))
                                    },
                                    label = { Text(stringResource(labelRes)) }
                                )
                            }
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                    }

                    // 4-Tab Studio Bar: Pages | Annotate | Layout | Save
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceAround,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        StudioBottomTab(
                            icon = Icons.Rounded.GridView,
                            label = stringResource(R.string.pdf_edit_tab_pages),
                            selected = showPagesSheet,
                            onClick = {
                                vm.selectTab(EditStudioTab.PAGES)
                                showPagesSheet = true
                            }
                        )
                        StudioBottomTab(
                            icon = Icons.Rounded.Draw,
                            label = stringResource(R.string.pdf_edit_tab_annotate),
                            selected = state.activeTab == EditStudioTab.ANNOTATE && !showPagesSheet && !showLayoutSheet && !showSaveSheet,
                            onClick = { vm.selectTab(EditStudioTab.ANNOTATE) }
                        )
                        StudioBottomTab(
                            icon = Icons.Rounded.Layers,
                            label = stringResource(R.string.pdf_edit_tab_layout),
                            selected = showLayoutSheet,
                            onClick = {
                                vm.selectTab(EditStudioTab.LAYOUT)
                                showLayoutSheet = true
                            }
                        )
                        StudioBottomTab(
                            icon = Icons.Rounded.Save,
                            label = stringResource(R.string.pdf_edit_tab_save),
                            selected = showSaveSheet,
                            onClick = {
                                vm.selectTab(EditStudioTab.SAVE)
                                showSaveSheet = true
                            }
                        )
                    }
                }
            }
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 76.dp)
        )
    }

    // Modals & Sheets
    if (showDiscardDialog) {
        AlertDialog(
            onDismissRequest = { showDiscardDialog = false },
            title = { Text(stringResource(R.string.pdf_edit_discard_title)) },
            text = { Text(stringResource(R.string.pdf_edit_discard_message)) },
            confirmButton = {
                Button(
                    onClick = {
                        showDiscardDialog = false
                        onBack()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text(stringResource(R.string.pdf_edit_discard_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { showDiscardDialog = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    if (showPagesSheet) {
        EditPagesOrganizerSheet(
            pages = state.session.pages,
            currentPageIndex = state.currentPageIndex,
            cache = vm.thumbnailCache,
            onDismiss = {
                showPagesSheet = false
                vm.selectTab(EditStudioTab.ANNOTATE)
            },
            onJumpToPage = vm::goToPage,
            onCommitReorder = vm::commitReorderedPages,
            onMovePage = vm::movePage,
            onRotatePage = vm::rotatePage,
            onRotateSelected = vm::rotatePages,
            onDuplicateSelected = vm::duplicatePages,
            onDeletePages = { ids ->
                if (!vm.deletePages(ids)) {
                    scope.launch {
                        snackbarHostState.showSnackbar(
                            context.getString(R.string.pdf_organize_cannot_delete_last)
                        )
                    }
                }
            },
            onInsertPdf = { idx ->
                pendingInsertIndex = idx
                insertPdfLauncher.launch(arrayOf("application/pdf"))
            },
            onInsertImages = { idx ->
                pendingInsertIndex = idx
                insertImagesLauncher.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                )
            }
        )
    }

    pendingTextEditor?.let { req ->
        val pageId = currentPage?.id
        EditTextBoxDialog(
            initialText = req.initialText,
            initialColorArgb = req.initialColorArgb,
            initialFontSizeSp = req.initialFontSizeSp,
            onDismiss = { pendingTextEditor = null },
            onConfirm = { txt, color, fontSp ->
                pendingTextEditor = null
                if (pageId != null) {
                    vm.setTextColor(color)
                    vm.setTextFontSize(fontSp)
                    vm.addOrUpdateTextBox(
                        pageId = pageId,
                        existingId = req.existingId,
                        text = txt,
                        x = req.x,
                        y = req.y,
                        colorArgb = color,
                        fontSizeSp = fontSp
                    )
                }
            }
        )
    }

    if (showSignStampSheet && currentPage != null) {
        EditSignAndStampSheet(
            savedSignatures = state.savedSignatures,
            onDismiss = { showSignStampSheet = false },
            onAddDrawnSignature = { bmp ->
                vm.addSignatureBitmap(currentPage.id, bmp, saveForReuse = true)
            },
            onPickSignatureImage = {
                pickSignatureImage.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                )
            },
            onSelectSavedSignature = { file -> vm.addSignatureFile(currentPage.id, file) },
            onDeleteSavedSignature = vm::deleteSavedSignature,
            onSelectStamp = { preset -> vm.addStamp(currentPage.id, preset) }
        )
    }

    if (showLayoutSheet) {
        EditLayoutSheet(
            watermark = state.session.watermark,
            pageNumbers = state.session.pageNumbers,
            metadata = state.session.metadata,
            onDismiss = {
                showLayoutSheet = false
                vm.selectTab(EditStudioTab.ANNOTATE)
            },
            onApplyWatermark = vm::updateWatermark,
            onApplyPageNumbers = vm::updatePageNumbers,
            onApplyMetadata = vm::updateMetadata
        )
    }

    if (showSaveSheet) {
        EditSaveSummarySheet(
            session = state.session,
            sourceSizeBytes = state.sourceSizeBytes,
            exportOptions = state.exportOptions,
            onUpdateOptions = vm::updateExportOptions,
            onDismiss = {
                showSaveSheet = false
                vm.selectTab(EditStudioTab.ANNOTATE)
            },
            onSave = {
                vm.exportEditedPdf { err ->
                    scope.launch { snackbarHostState.showSnackbar(err) }
                }
            }
        )
    }
}

@Composable
private fun StudioBottomTab(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 6.dp)
    ) {
        Icon(imageVector = icon, contentDescription = label, tint = tint, modifier = Modifier.size(22.dp))
        Spacer(Modifier.height(2.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = tint,
            maxLines = 1
        )
    }
}

// region Interactive Page Canvas (Strict Gesture Isolation + Live Preview)

@Composable
private fun PdfEditPageCanvas(
    page: EditPageItem,
    pageIndex: Int,
    totalPages: Int,
    cache: PdfThumbnailCache,
    annotations: List<PageAnnotation>,
    watermark: EditWatermarkConfig,
    pageNumbers: EditPageNumberConfig,
    activeTool: EditToolMode,
    selectedAnnotationId: String?,
    penColorArgb: Int,
    penWidthFraction: Float,
    highlightColorArgb: Int,
    highlightWidthFraction: Float,
    onSelectAnnotation: (String?) -> Unit,
    onAddStroke: (List<EditPoint>, Boolean) -> Unit,
    onAddRedact: (Float, Float, Float, Float) -> Unit,
    onRequestTextAt: (TextAnnotation?, Float, Float) -> Unit,
    onUpdateAnnotation: (PageAnnotation) -> Unit,
    onDeleteAnnotation: (String) -> Unit,
    onEraseAt: (Float, Float) -> Boolean,
    hitTest: (Float, Float) -> PageAnnotation?
) {
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current

    var zoomScale by remember(page.id) { mutableFloatStateOf(1f) }
    var panOffset by remember(page.id) { mutableStateOf(Offset.Zero) }

    // Live in-progress drawing state (does not pollute Undo stack until gesture finishes)
    var activeStrokePoints by remember(page.id) { mutableStateOf<List<EditPoint>>(emptyList()) }
    var activeRedactStart by remember(page.id) { mutableStateOf<EditPoint?>(null) }
    var activeRedactEnd by remember(page.id) { mutableStateOf<EditPoint?>(null) }
    var liveDraggingAnnotation by remember(page.id) { mutableStateOf<PageAnnotation?>(null) }

    val rawBitmap by produceState<Bitmap?>(
        initialValue = cache.getCached(page.sourceFile, page.sourcePageIndex, targetWidth = 1080),
        key1 = page.sourceFilePath,
        key2 = page.sourcePageIndex
    ) {
        if (value == null) {
            value = cache.loadThumbnail(
                file = page.sourceFile,
                pageIndex = page.sourcePageIndex,
                isImage = page.isImage,
                targetWidth = 1080
            )
        }
    }

    // Pre-rotate display bitmap when page has a non-zero rotation so visual coordinates stay 1:1
    val displayBitmap by produceState<Bitmap?>(
        initialValue = if (page.rotationDegrees % 360 == 0) rawBitmap else null,
        key1 = rawBitmap,
        key2 = page.rotationDegrees
    ) {
        val src = rawBitmap
        val rot = ((page.rotationDegrees % 360) + 360) % 360
        if (src == null || src.isRecycled) {
            value = null
        } else if (rot == 0) {
            value = src
        } else {
            value = withContext(Dispatchers.Default) {
                val m = Matrix().apply { postRotate(rot.toFloat()) }
                Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true)
            }
        }
    }

    val latestTool by rememberUpdatedState(activeTool)
    val latestSelectedId by rememberUpdatedState(selectedAnnotationId)
    val latestAnnotations by rememberUpdatedState(annotations)
    val latestOnAddStroke by rememberUpdatedState(onAddStroke)
    val latestOnAddRedact by rememberUpdatedState(onAddRedact)
    val latestOnRequestTextAt by rememberUpdatedState(onRequestTextAt)
    val latestOnUpdateAnn by rememberUpdatedState(onUpdateAnnotation)
    val latestOnEraseAt by rememberUpdatedState(onEraseAt)
    val latestHitTest by rememberUpdatedState(hitTest)
    val latestOnSelect by rememberUpdatedState(onSelectAnnotation)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(12.dp),
        contentAlignment = Alignment.Center
    ) {
        val bmp = displayBitmap
        if (bmp == null || bmp.isRecycled) {
            CircularProgressIndicator()
        } else {
            val aspect = (bmp.width.toFloat() / bmp.height.coerceAtLeast(1).toFloat()).coerceIn(0.45f, 2.2f)
            val displayImage = remember(bmp) { bmp.asImageBitmap() }

            Surface(
                color = Color.White,
                shadowElevation = 4.dp,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier
                    .graphicsLayer {
                        scaleX = zoomScale
                        scaleY = zoomScale
                        translationX = panOffset.x
                        translationY = panOffset.y
                    }
                    .aspectRatio(aspect)
            ) {
                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(page.id) {
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                val pageW = size.width.toFloat().coerceAtLeast(1f)
                                val pageH = size.height.toFloat().coerceAtLeast(1f)
                                val tool = latestTool

                                fun toNorm(o: Offset) = EditPoint(
                                    x = (o.x / pageW).coerceIn(0f, 1f),
                                    y = (o.y / pageH).coerceIn(0f, 1f)
                                )

                                when (tool) {
                                    EditToolMode.PEN, EditToolMode.HIGHLIGHT -> {
                                        down.consume()
                                        val pts = mutableListOf(toNorm(down.position))
                                        activeStrokePoints = pts.toList()
                                        while (true) {
                                            val event = awaitPointerEvent()
                                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                            change.consume()
                                            if (!change.pressed) break
                                            val next = toNorm(change.position)
                                            val prev = pts.last()
                                            if (hypot(next.x - prev.x, next.y - prev.y) >= 0.004f) {
                                                pts += next
                                                activeStrokePoints = pts.toList()
                                            }
                                        }
                                        if (pts.isNotEmpty()) {
                                            latestOnAddStroke(pts.toList(), tool == EditToolMode.HIGHLIGHT)
                                        }
                                        activeStrokePoints = emptyList()
                                    }

                                    EditToolMode.REDACT -> {
                                        down.consume()
                                        val start = toNorm(down.position)
                                        activeRedactStart = start
                                        activeRedactEnd = start
                                        var end = start
                                        while (true) {
                                            val event = awaitPointerEvent()
                                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                            change.consume()
                                            if (!change.pressed) break
                                            end = toNorm(change.position)
                                            activeRedactEnd = end
                                        }
                                        val rx = minOf(start.x, end.x)
                                        val ry = minOf(start.y, end.y)
                                        val rw = abs(end.x - start.x)
                                        val rh = abs(end.y - start.y)
                                        activeRedactStart = null
                                        activeRedactEnd = null
                                        if (rw >= 0.025f && rh >= 0.015f) {
                                            latestOnAddRedact(rx, ry, rw, rh)
                                        }
                                    }

                                    EditToolMode.TEXT -> {
                                        down.consume()
                                        val tapNorm = toNorm(down.position)
                                        while (true) {
                                            val event = awaitPointerEvent()
                                            event.changes.forEach { it.consume() }
                                            if (event.changes.none { it.pressed }) break
                                        }
                                        val hit = latestHitTest(tapNorm.x, tapNorm.y) as? TextAnnotation
                                        latestOnRequestTextAt(hit, tapNorm.x, tapNorm.y)
                                    }

                                    EditToolMode.ERASER -> {
                                        down.consume()
                                        val tapNorm = toNorm(down.position)
                                        while (true) {
                                            val event = awaitPointerEvent()
                                            event.changes.forEach { it.consume() }
                                            if (event.changes.none { it.pressed }) break
                                        }
                                        if (latestOnEraseAt(tapNorm.x, tapNorm.y)) {
                                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        }
                                    }

                                    EditToolMode.SELECT, EditToolMode.SIGN_STAMP -> {
                                        val startNorm = toNorm(down.position)
                                        val currentSelected = latestSelectedId?.let { selId ->
                                            latestAnnotations.firstOrNull { it.id == selId }
                                        }
                                        val resizeHit = currentSelected?.let { sel ->
                                            isNearResizeHandle(sel, startNorm.x, startNorm.y)
                                        } == true
                                        val moveHit = !resizeHit && currentSelected != null &&
                                            isBoxAnnotation(currentSelected) &&
                                            com.pdflab.app.engine.pdf.PdfEditSessionController.isPointInsideAnnotation(
                                                currentSelected, startNorm.x, startNorm.y, tolerance = 0.02f
                                            )

                                        var lastPos = down.position
                                        var workingBox: PageAnnotation? = if (resizeHit || moveHit) currentSelected else null
                                        var movedEnough = false
                                        var hadMultiTouch = false

                                        while (true) {
                                            val event = awaitPointerEvent()
                                            val pressed = event.changes.filter { it.pressed }
                                            if (pressed.size >= 2) {
                                                hadMultiTouch = true
                                                workingBox = null
                                                liveDraggingAnnotation = null
                                                val z = event.calculateZoom()
                                                val p = event.calculatePan()
                                                val nextScale = (zoomScale * z).coerceIn(1f, 3.5f)
                                                zoomScale = nextScale
                                                panOffset = if (nextScale <= 1.02f) {
                                                    Offset.Zero
                                                } else {
                                                    val maxX = pageW * (nextScale - 1f) * 0.5f
                                                    val maxY = pageH * (nextScale - 1f) * 0.5f
                                                    Offset(
                                                        x = (panOffset.x + p.x).coerceIn(-maxX, maxX),
                                                        y = (panOffset.y + p.y).coerceIn(-maxY, maxY)
                                                    )
                                                }
                                                event.changes.forEach { it.consume() }
                                            } else if (pressed.size == 1) {
                                                val ch = pressed.first()
                                                val delta = ch.position - lastPos
                                                lastPos = ch.position
                                                if (hypot(ch.position.x - down.position.x, ch.position.y - down.position.y) > 10f) {
                                                    movedEnough = true
                                                }

                                                val curBox = workingBox
                                                if (curBox != null && !hadMultiTouch) {
                                                    ch.consume()
                                                    val dx = delta.x / pageW
                                                    val dy = delta.y / pageH
                                                    val updated = if (resizeHit) {
                                                        resizeBoxAnnotation(curBox, dx, dy)
                                                    } else {
                                                        moveBoxAnnotation(curBox, dx, dy)
                                                    }
                                                    workingBox = updated
                                                    liveDraggingAnnotation = updated
                                                } else if (zoomScale > 1.05f && !hadMultiTouch) {
                                                    ch.consume()
                                                    val maxX = pageW * (zoomScale - 1f) * 0.5f
                                                    val maxY = pageH * (zoomScale - 1f) * 0.5f
                                                    panOffset = Offset(
                                                        x = (panOffset.x + delta.x).coerceIn(-maxX, maxX),
                                                        y = (panOffset.y + delta.y).coerceIn(-maxY, maxY)
                                                    )
                                                }
                                            }
                                            if (event.changes.none { it.pressed }) break
                                        }

                                        val finalBox = workingBox
                                        liveDraggingAnnotation = null
                                        if (finalBox != null && movedEnough && finalBox != currentSelected) {
                                            latestOnUpdateAnn(finalBox)
                                        } else if (!hadMultiTouch && !movedEnough) {
                                            val hit = latestHitTest(startNorm.x, startNorm.y)
                                            latestOnSelect(hit?.id)
                                        }
                                    }
                                }
                            }
                        }
                ) {
                    val pageWidthPx = with(density) { maxWidth.toPx() }
                    val pageHeightPx = with(density) { maxHeight.toPx() }

                    // 1. Base Page Bitmap
                    Image(
                        bitmap = displayImage,
                        contentDescription = stringResource(R.string.viewer_page_counter, pageIndex + 1, totalPages),
                        contentScale = ContentScale.FillBounds,
                        modifier = Modifier.fillMaxSize()
                    )

                    // 2. Vector Annotations Canvas (Strokes, Highlighters, Redactions, In-progress)
                    val renderedAnnotations = remember(annotations, liveDraggingAnnotation) {
                        val live = liveDraggingAnnotation
                        if (live == null) annotations else annotations.map { if (it.id == live.id) live else it }
                    }

                    Canvas(modifier = Modifier.fillMaxSize()) {
                        for (ann in renderedAnnotations) {
                            when (ann) {
                                is StrokeAnnotation -> drawComposeStroke(ann)
                                is RedactAnnotation -> {
                                    drawRect(
                                        color = Color.Black,
                                        topLeft = Offset(ann.x * size.width, ann.y * size.height),
                                        size = Size(ann.width * size.width, ann.height * size.height)
                                    )
                                }
                                else -> Unit
                            }
                        }

                        // Active in-progress pen/highlighter stroke
                        if (activeStrokePoints.isNotEmpty()) {
                            val isHl = activeTool == EditToolMode.HIGHLIGHT
                            drawComposeStroke(
                                StrokeAnnotation(
                                    points = activeStrokePoints,
                                    colorArgb = if (isHl) highlightColorArgb else penColorArgb,
                                    widthFraction = if (isHl) highlightWidthFraction else penWidthFraction,
                                    isHighlighter = isHl,
                                    alpha = if (isHl) 0.36f else 1f
                                )
                            )
                        }

                        // Active in-progress redaction rectangle
                        val rs = activeRedactStart
                        val re = activeRedactEnd
                        if (rs != null && re != null) {
                            val left = minOf(rs.x, re.x) * size.width
                            val top = minOf(rs.y, re.y) * size.height
                            val w = abs(re.x - rs.x) * size.width
                            val h = abs(re.y - rs.y) * size.height
                            drawRect(color = Color.Black.copy(alpha = 0.85f), topLeft = Offset(left, top), size = Size(w, h))
                        }
                    }

                    // 3. Box Annotations (Text, Signature Images, Bilingual Stamps, Selection Chrome)
                    for (ann in renderedAnnotations) {
                        val isSelected = ann.id == selectedAnnotationId && activeTool == EditToolMode.SELECT
                        when (ann) {
                            is TextAnnotation -> {
                                BoxOverlayContainer(
                                    x = ann.x, y = ann.y, w = ann.width, h = ann.height,
                                    pageW = pageWidthPx, pageH = pageHeightPx,
                                    isSelected = isSelected
                                ) {
                                    Text(
                                        text = ann.text,
                                        color = Color(ann.colorArgb),
                                        fontSize = (ann.fontSizeSp * (pageWidthPx / 950f).coerceIn(0.65f, 1.35f)).sp,
                                        lineHeight = (ann.fontSizeSp * 1.25f * (pageWidthPx / 950f).coerceIn(0.65f, 1.35f)).sp,
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .padding(4.dp)
                                    )
                                }
                            }

                            is ImageOverlayAnnotation -> {
                                val sigBmp by produceState<Bitmap?>(null, ann.imageFilePath) {
                                    value = withContext(Dispatchers.IO) {
                                        runCatching { BitmapFactory.decodeFile(ann.imageFilePath) }.getOrNull()
                                    }
                                }
                                BoxOverlayContainer(
                                    x = ann.x, y = ann.y, w = ann.width, h = ann.height,
                                    pageW = pageWidthPx, pageH = pageHeightPx,
                                    isSelected = isSelected
                                ) {
                                    sigBmp?.takeIf { !it.isRecycled }?.let { b ->
                                        Image(
                                            bitmap = remember(b) { b.asImageBitmap() },
                                            contentDescription = null,
                                            contentScale = ContentScale.Fit,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    }
                                }
                            }

                            is StampAnnotation -> {
                                val tint = Color(ann.colorArgb)
                                BoxOverlayContainer(
                                    x = ann.x, y = ann.y, w = ann.width, h = ann.height,
                                    pageW = pageWidthPx, pageH = pageHeightPx,
                                    isSelected = isSelected
                                ) {
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = tint.copy(alpha = 0.10f),
                                        border = BorderStroke(2.dp, tint),
                                        modifier = Modifier.fillMaxSize()
                                    ) {
                                        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(4.dp)) {
                                            Text(
                                                text = ann.preset.bilingualText(),
                                                color = tint,
                                                fontWeight = FontWeight.Bold,
                                                textAlign = TextAlign.Center,
                                                fontSize = ((ann.height * pageHeightPx) * 0.22f / density.density)
                                                    .coerceIn(8f, 18f).sp,
                                                lineHeight = ((ann.height * pageHeightPx) * 0.28f / density.density)
                                                    .coerceIn(10f, 22f).sp
                                            )
                                        }
                                    }
                                }
                            }

                            is RedactAnnotation -> {
                                if (isSelected) {
                                    BoxOverlayContainer(
                                        x = ann.x, y = ann.y, w = ann.width, h = ann.height,
                                        pageW = pageWidthPx, pageH = pageHeightPx,
                                        isSelected = true
                                    ) {}
                                }
                            }

                            is StrokeAnnotation -> Unit
                        }
                    }

                    // 4. Live Watermark Preview
                    if (watermark.enabled && watermark.text.isNotBlank()) {
                        val wmColor = Color(watermark.colorArgb).copy(alpha = watermark.opacity.coerceIn(0.08f, 0.8f))
                        val wmFont = (watermark.fontSizeSp * (pageWidthPx / 1200f).coerceIn(0.45f, 1.0f)).sp
                        when (watermark.position) {
                            WatermarkPosition.CENTER -> {
                                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                    Text(
                                        text = watermark.text,
                                        color = wmColor,
                                        fontSize = wmFont,
                                        fontWeight = FontWeight.SemiBold,
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier.rotate(watermark.rotationDegrees)
                                    )
                                }
                            }

                            WatermarkPosition.BOTTOM_END -> {
                                Box(
                                    Modifier.fillMaxSize().padding(14.dp),
                                    contentAlignment = Alignment.BottomEnd
                                ) {
                                    Text(
                                        text = watermark.text,
                                        color = wmColor,
                                        fontSize = (wmFont.value * 0.65f).sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }

                            WatermarkPosition.TILED -> {
                                Column(
                                    modifier = Modifier.fillMaxSize(),
                                    verticalArrangement = Arrangement.SpaceEvenly
                                ) {
                                    repeat(3) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceEvenly
                                        ) {
                                            repeat(2) {
                                                Text(
                                                    text = watermark.text,
                                                    color = wmColor,
                                                    fontSize = (wmFont.value * 0.6f).sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    modifier = Modifier.rotate(watermark.rotationDegrees)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // 5. Live Page Number Preview
                    if (pageNumbers.enabled) {
                        val num = pageNumbers.startNumber + pageIndex
                        val tot = pageNumbers.startNumber + totalPages - 1
                        val label = when (pageNumbers.format) {
                            PageNumberFormat.NUMBER_ONLY -> "$num"
                            PageNumberFormat.NUMBER_OF_TOTAL -> "$num / $tot"
                            PageNumberFormat.PAGE_X_OF_Y -> "Page $num of $tot"
                        }
                        val align = when (pageNumbers.position) {
                            PageNumberPosition.BOTTOM_START -> Alignment.BottomStart
                            PageNumberPosition.BOTTOM_CENTER -> Alignment.BottomCenter
                            PageNumberPosition.BOTTOM_END -> Alignment.BottomEnd
                            PageNumberPosition.TOP_START -> Alignment.TopStart
                            PageNumberPosition.TOP_CENTER -> Alignment.TopCenter
                            PageNumberPosition.TOP_END -> Alignment.TopEnd
                        }
                        Box(
                            modifier = Modifier.fillMaxSize().padding(10.dp),
                            contentAlignment = align
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelSmall,
                                color = Color(0xFF3C4440)
                            )
                        }
                    }
                }
            }
        }

        // Floating Quick Action Pill for Selected Annotation (Edit Text / Delete)
        val selectedAnn = selectedAnnotationId?.let { selId -> annotations.firstOrNull { it.id == selId } }
        if (selectedAnn != null && activeTool == EditToolMode.SELECT) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                shadowElevation = 3.dp,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 8.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (selectedAnn is TextAnnotation) {
                        TextButton(
                            onClick = { onRequestTextAt(selectedAnn, selectedAnn.x, selectedAnn.y) },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(stringResource(R.string.pdf_edit_action_edit_text))
                        }
                    }
                    TextButton(
                        onClick = { onDeleteAnnotation(selectedAnn.id) },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Icon(
                            Icons.Rounded.DeleteOutline,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            stringResource(R.string.action_remove),
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
        }

        // One-tap Fit-to-Width Reset Zoom chip when zoomed in
        if (zoomScale > 1.05f) {
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp)
            ) {
                TextButton(
                    onClick = {
                        zoomScale = 1f
                        panOffset = Offset.Zero
                    },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Icon(Icons.Rounded.FitScreen, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = "${String.format(Locale.US, "%.1f", zoomScale)}× • ${stringResource(R.string.viewer_fit_to_width)}",
                        style = MaterialTheme.typography.labelMedium
                    )
                }
            }
        }
    }
}

@Composable
private fun BoxOverlayContainer(
    x: Float,
    y: Float,
    w: Float,
    h: Float,
    pageW: Float,
    pageH: Float,
    isSelected: Boolean,
    content: @Composable () -> Unit
) {
    val density = LocalDensity.current
    val widthDp = with(density) { (w * pageW).coerceAtLeast(24f).toDp() }
    val heightDp = with(density) { (h * pageH).coerceAtLeast(20f).toDp() }
    val primaryColor = MaterialTheme.colorScheme.primary

    Box(
        modifier = Modifier
            .offset { IntOffset((x * pageW).roundToInt(), (y * pageH).roundToInt()) }
            .size(width = widthDp, height = heightDp)
    ) {
        content()
        if (isSelected) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                drawRect(
                    color = primaryColor,
                    style = Stroke(
                        width = 2.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f))
                    )
                )
            }
            // Bottom-end corner resize handle
            Surface(
                shape = CircleShape,
                color = primaryColor,
                border = BorderStroke(1.5.dp, Color.White),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .offset(x = 7.dp, y = 7.dp)
                    .size(18.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.OpenWith,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(11.dp)
                    )
                }
            }
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawComposeStroke(stroke: StrokeAnnotation) {
    if (stroke.points.isEmpty()) return
    val color = Color(stroke.colorArgb).copy(alpha = stroke.alpha.coerceIn(0.08f, 1f))
    val strokePx = (stroke.widthFraction * size.width).coerceIn(2f, size.width * 0.14f)
    val path = Path().apply {
        val p0 = stroke.points.first()
        moveTo(p0.x * size.width, p0.y * size.height)
        if (stroke.points.size == 1) {
            lineTo(p0.x * size.width + 0.5f, p0.y * size.height)
        } else {
            for (i in 1 until stroke.points.size) {
                val p = stroke.points[i]
                lineTo(p.x * size.width, p.y * size.height)
            }
        }
    }
    drawPath(
        path = path,
        color = color,
        style = Stroke(width = strokePx, cap = StrokeCap.Round, join = StrokeJoin.Round),
        blendMode = if (stroke.isHighlighter) BlendMode.Multiply else BlendMode.SrcOver
    )
}

private fun isBoxAnnotation(ann: PageAnnotation): Boolean =
    ann is TextAnnotation || ann is ImageOverlayAnnotation || ann is StampAnnotation || ann is RedactAnnotation

private fun isNearResizeHandle(ann: PageAnnotation, nx: Float, ny: Float): Boolean {
    val (rx, ry) = when (ann) {
        is TextAnnotation -> (ann.x + ann.width) to (ann.y + ann.height)
        is ImageOverlayAnnotation -> (ann.x + ann.width) to (ann.y + ann.height)
        is StampAnnotation -> (ann.x + ann.width) to (ann.y + ann.height)
        is RedactAnnotation -> (ann.x + ann.width) to (ann.y + ann.height)
        is StrokeAnnotation -> return false
    }
    return hypot(nx - rx, ny - ry) <= 0.055f
}

private fun moveBoxAnnotation(ann: PageAnnotation, dx: Float, dy: Float): PageAnnotation {
    return when (ann) {
        is TextAnnotation -> ann.copy(
            x = (ann.x + dx).coerceIn(0f, (1f - ann.width).coerceAtLeast(0f)),
            y = (ann.y + dy).coerceIn(0f, (1f - ann.height).coerceAtLeast(0f))
        )
        is ImageOverlayAnnotation -> ann.copy(
            x = (ann.x + dx).coerceIn(0f, (1f - ann.width).coerceAtLeast(0f)),
            y = (ann.y + dy).coerceIn(0f, (1f - ann.height).coerceAtLeast(0f))
        )
        is StampAnnotation -> ann.copy(
            x = (ann.x + dx).coerceIn(0f, (1f - ann.width).coerceAtLeast(0f)),
            y = (ann.y + dy).coerceIn(0f, (1f - ann.height).coerceAtLeast(0f))
        )
        is RedactAnnotation -> ann.copy(
            x = (ann.x + dx).coerceIn(0f, (1f - ann.width).coerceAtLeast(0f)),
            y = (ann.y + dy).coerceIn(0f, (1f - ann.height).coerceAtLeast(0f))
        )
        is StrokeAnnotation -> ann
    }
}

private fun resizeBoxAnnotation(ann: PageAnnotation, dx: Float, dy: Float): PageAnnotation {
    return when (ann) {
        is TextAnnotation -> ann.copy(
            width = (ann.width + dx).coerceIn(0.14f, (1f - ann.x).coerceAtLeast(0.14f)),
            height = (ann.height + dy).coerceIn(0.05f, (1f - ann.y).coerceAtLeast(0.05f))
        )
        is ImageOverlayAnnotation -> ann.copy(
            width = (ann.width + dx).coerceIn(0.10f, (1f - ann.x).coerceAtLeast(0.10f)),
            height = (ann.height + dy).coerceIn(0.05f, (1f - ann.y).coerceAtLeast(0.05f))
        )
        is StampAnnotation -> ann.copy(
            width = (ann.width + dx).coerceIn(0.14f, (1f - ann.x).coerceAtLeast(0.14f)),
            height = (ann.height + dy).coerceIn(0.06f, (1f - ann.y).coerceAtLeast(0.06f))
        )
        is RedactAnnotation -> ann.copy(
            width = (ann.width + dx).coerceIn(0.04f, (1f - ann.x).coerceAtLeast(0.04f)),
            height = (ann.height + dy).coerceIn(0.02f, (1f - ann.y).coerceAtLeast(0.02f))
        )
        is StrokeAnnotation -> ann
    }
}

// endregion
