package com.pdflab.app.feature.pdf

import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckBoxOutlineBlank
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Flip
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Rotate90DegreesCcw
import androidx.compose.material.icons.rounded.Rotate90DegreesCw
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material.icons.rounded.ZoomIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.pdflab.app.R
import com.pdflab.app.core.AppContainer
import com.pdflab.app.core.FileExportHelper
import com.pdflab.app.core.LongJobResult
import com.pdflab.app.engine.pdf.OrganizedPageSource
import com.pdflab.app.engine.pdf.PdfCoreEngine
import com.pdflab.app.engine.pdf.PdfThumbnailCache
import com.pdflab.app.feature.catalog.ToolDefinition
import com.pdflab.app.ui.components.CalmCard
import com.pdflab.app.ui.components.ToolFlowScaffold
import com.pdflab.app.ui.components.ToolFlowViewModel
import com.pdflab.app.ui.components.ToolOutput
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import java.io.File
import java.util.UUID

private const val ORGANIZE_THUMB_WIDTH = 280

private enum class PageSourceKind {
    ORIGINAL_PDF,
    INSERTED_PDF,
    INSERTED_IMAGE
}

private enum class InsertPosition {
    START,
    END,
    AFTER_SELECTED
}

@Immutable
private data class OrganizePageItem(
    val uid: String = UUID.randomUUID().toString(),
    val sourceFile: File,
    val pageIndex: Int,
    val rotationDegrees: Int = 0,
    val sourceKind: PageSourceKind = PageSourceKind.ORIGINAL_PDF
) {
    val isImage: Boolean get() = sourceKind == PageSourceKind.INSERTED_IMAGE
}

/**
 * Draw-phase-only drag state holder so per-pixel finger translation reads inside graphicsLayer
 * without recomposing thumbnails or triggering layout passes during 60-120fps drag.
 */
@Stable
private class GridDragState {
    var draggingUid by mutableStateOf<String?>(null)
    val dragOffsetX = mutableFloatStateOf(0f)
    val dragOffsetY = mutableFloatStateOf(0f)
    val pointerX = mutableFloatStateOf(0f)
    val pointerY = mutableFloatStateOf(0f)

    fun start(uid: String, startOffset: Offset) {
        draggingUid = uid
        dragOffsetX.floatValue = 0f
        dragOffsetY.floatValue = 0f
        pointerX.floatValue = startOffset.x
        pointerY.floatValue = startOffset.y
    }

    fun reset() {
        draggingUid = null
        dragOffsetX.floatValue = 0f
        dragOffsetY.floatValue = 0f
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PdfOrganizeScreen(
    tool: ToolDefinition,
    container: AppContainer,
    isFavorite: Boolean,
    onToggleFavorite: () -> Unit,
    onBack: () -> Unit,
    onOpenPdfInViewer: ((File, String) -> Unit)? = null
) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val vm: ToolFlowViewModel = viewModel(
        key = "vm_${tool.id}",
        factory = ToolFlowViewModel.factory(container, tool.id)
    )
    val flowState by vm.flowState.collectAsStateWithLifecycle()
    val pickedFiles by vm.pickedFiles.collectAsStateWithLifecycle()

    val pages = remember { mutableStateListOf<OrganizePageItem>() }
    var selectedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var multiSelectMode by remember { mutableStateOf(false) }

    // Immutable Undo/Redo history stack (capped at 30 states)
    val history = remember { OrganizerHistory<OrganizePageItem>(maxDepth = OrganizerHistory.DEFAULT_MAX_DEPTH) }
    var historyVersion by remember { mutableIntStateOf(0) }
    var dragStartSnapshot by remember { mutableStateOf<List<OrganizePageItem>?>(null) }

    var loadingDoc by remember { mutableStateOf(false) }
    var previewJobDir by remember { mutableStateOf<File?>(null) }
    val thumbnailCache = remember { PdfThumbnailCache() }

    var zoomedPage by remember { mutableStateOf<OrganizePageItem?>(null) }
    var showInsertDialog by remember { mutableStateOf(false) }
    var insertPosition by remember { mutableStateOf(InsertPosition.END) }
    var pendingSaveOutput by remember { mutableStateOf<ToolOutput?>(null) }

    fun recordHistoryBefore(previousSnapshot: List<OrganizePageItem>) {
        history.recordBeforeChange(previousSnapshot)
        historyVersion++
    }

    fun applyHistorySnapshot(restored: List<OrganizePageItem>) {
        pages.clear()
        pages.addAll(restored)
        val validUids = restored.map { it.uid }.toSet()
        selectedIds = selectedIds.intersect(validUids)
        if (selectedIds.isEmpty()) multiSelectMode = false
        zoomedPage?.let { cur ->
            zoomedPage = restored.firstOrNull { it.uid == cur.uid }
        }
        historyVersion++
    }

    fun performUndo() {
        val restored = history.undo(pages.toList()) ?: return
        applyHistorySnapshot(restored)
    }

    fun performRedo() {
        val restored = history.redo(pages.toList()) ?: return
        applyHistorySnapshot(restored)
    }

    // High-performance drag-and-drop state
    val gridState = rememberLazyGridState()
    val dragState = remember { GridDragState() }
    val dragShadowPx = with(density) { 12.dp.toPx() }

    fun trySwapUnderPointer(): Boolean {
        val activeUid = dragState.draggingUid ?: return false
        val currentIdx = pages.indexOfFirst { it.uid == activeUid }
        if (currentIdx < 0) return false

        val visibleItems = gridState.layoutInfo.visibleItemsInfo
        if (visibleItems.isEmpty()) return false

        val px = dragState.pointerX.floatValue
        val py = dragState.pointerY.floatValue

        val currentInfo = visibleItems.firstOrNull { it.index == currentIdx }
        val targetInfo = visibleItems.firstOrNull { item ->
            item.index != currentIdx &&
                item.index in pages.indices &&
                px >= item.offset.x &&
                px <= item.offset.x + item.size.width &&
                py >= item.offset.y &&
                py <= item.offset.y + item.size.height
        } ?: return false

        val moved = pages.removeAt(currentIdx)
        pages.add(targetInfo.index, moved)

        if (currentInfo != null) {
            dragState.dragOffsetX.floatValue -= (targetInfo.offset.x - currentInfo.offset.x).toFloat()
            dragState.dragOffsetY.floatValue -= (targetInfo.offset.y - currentInfo.offset.y).toFloat()
        } else {
            // Dragged item was briefly off-screen during ultra-fast auto-scroll; re-anchor under finger
            dragState.dragOffsetX.floatValue = px - (targetInfo.offset.x + targetInfo.size.width * 0.5f)
            dragState.dragOffsetY.floatValue = py - (targetInfo.offset.y + targetInfo.size.height * 0.5f)
        }
        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        return true
    }

    // Frame-synced progressive quadratic edge auto-scroll loop (500 px/s -> 2800 px/s in top/bottom 18% zones)
    LaunchedEffect(dragState.draggingUid) {
        if (dragState.draggingUid == null) return@LaunchedEffect
        var lastFrameMs = withFrameMillis { it }
        while (isActive && dragState.draggingUid != null) {
            val nowMs = withFrameMillis { it }
            val dtSec = ((nowMs - lastFrameMs).coerceIn(1L, 50L)) / 1000f
            lastFrameMs = nowMs

            val viewportH = gridState.layoutInfo.viewportSize.height.toFloat()
            if (viewportH <= 1f) continue

            val edgeZone = viewportH * 0.18f
            val py = dragState.pointerY.floatValue

            val velocityPxPerSec = when {
                py < edgeZone -> {
                    val t = ((edgeZone - py) / edgeZone).coerceIn(0f, 1f)
                    -(500f + (2800f - 500f) * (t * t))
                }

                py > viewportH - edgeZone -> {
                    val t = ((py - (viewportH - edgeZone)) / edgeZone).coerceIn(0f, 1f)
                    500f + (2800f - 500f) * (t * t)
                }

                else -> 0f
            }

            if (velocityPxPerSec != 0f) {
                val stepPx = velocityPxPerSec * dtSec
                val consumed = gridState.scrollBy(stepPx)
                if (consumed != 0f) {
                    // Keep the dragged card pinned to the finger as the grid scrolls underneath
                    dragState.dragOffsetY.floatValue += consumed
                    trySwapUnderPointer()
                }
            }
        }
    }

    // Gentle visible-first thumbnail prefetch: single serialized background lane with yield()
    // between pages, immediately paused whenever the user is dragging so UI frames get 100% priority.
    LaunchedEffect(gridState, pages.size) {
        if (pages.isEmpty()) return@LaunchedEffect
        snapshotFlow {
            val dragging = dragState.draggingUid != null
            val visibleIndices = if (dragging) {
                emptyList()
            } else {
                gridState.layoutInfo.visibleItemsInfo.map { it.index }
            }
            dragging to visibleIndices
        }
            .distinctUntilChanged()
            .collectLatest { (dragging, visibleIndices) ->
                if (dragging || visibleIndices.isEmpty()) return@collectLatest
                for (index in visibleIndices) {
                    if (dragState.draggingUid != null) return@collectLatest
                    val item = pages.getOrNull(index) ?: continue
                    if (thumbnailCache.getCached(item.sourceFile, item.pageIndex, targetWidth = ORGANIZE_THUMB_WIDTH) == null) {
                        thumbnailCache.loadThumbnail(
                            file = item.sourceFile,
                            pageIndex = item.pageIndex,
                            isImage = item.isImage,
                            targetWidth = ORGANIZE_THUMB_WIDTH,
                            preferRgb565 = true,
                            throttled = true
                        )
                        yield()
                    }
                }
            }
    }

    DisposableEffect(Unit) {
        onDispose {
            thumbnailCache.close()
            pages.clear()
            container.workspace.cleanupJobDir(previewJobDir)
        }
    }

    fun computeInsertIndex(): Int {
        return when (insertPosition) {
            InsertPosition.START -> 0
            InsertPosition.END -> pages.size
            InsertPosition.AFTER_SELECTED -> {
                val lastSelectedIdx = pages.indexOfLast { it.uid in selectedIds }
                if (lastSelectedIdx >= 0) lastSelectedIdx + 1 else pages.size
            }
        }
    }

    fun deletePagesWithUndo(toDeleteUids: Set<String>) {
        if (toDeleteUids.isEmpty()) return
        if (pages.size - toDeleteUids.size < 1) {
            scope.launch {
                snackbarHostState.showSnackbar(context.getString(R.string.pdf_organize_cannot_delete_last))
            }
            return
        }
        val deletedCount = pages.count { it.uid in toDeleteUids }
        if (deletedCount == 0) return
        recordHistoryBefore(pages.toList())
        val versionAfterDelete = historyVersion
        pages.removeAll { it.uid in toDeleteUids }
        selectedIds = selectedIds - toDeleteUids
        if (selectedIds.isEmpty()) multiSelectMode = false

        scope.launch {
            val result = snackbarHostState.showSnackbar(
                message = context.getString(R.string.pdf_organize_deleted_count, deletedCount),
                actionLabel = context.getString(R.string.action_undo),
                duration = SnackbarDuration.Short
            )
            if (result == SnackbarResult.ActionPerformed && historyVersion == versionAfterDelete) {
                performUndo()
            }
        }
    }

    val openMainPdf = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) vm.setPickedUris(context, listOf(uri))
    }

    val insertExternalPdf = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        val dir = previewJobDir ?: return@rememberLauncherForActivityResult
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    val staged = container.workspace.stageUriToFile(
                        context.contentResolver,
                        uri,
                        dir,
                        "insert_${System.currentTimeMillis()}.pdf"
                    )
                    val count = PdfCoreEngine.getPageCount(staged)
                    staged to count
                }
            }.onSuccess { (file, count) ->
                val newItems = (0 until count).map { idx ->
                    OrganizePageItem(
                        sourceFile = file,
                        pageIndex = idx,
                        sourceKind = PageSourceKind.INSERTED_PDF
                    )
                }
                if (newItems.isNotEmpty()) {
                    recordHistoryBefore(pages.toList())
                    val targetIdx = computeInsertIndex().coerceIn(0, pages.size)
                    pages.addAll(targetIdx, newItems)
                }
                snackbarHostState.showSnackbar(
                    context.getString(R.string.pdf_organize_inserted_count, newItems.size)
                )
            }.onFailure { err ->
                snackbarHostState.showSnackbar(PdfCoreEngine.friendlyErrorMessage(context, err))
            }
        }
    }

    val insertImages = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(20)
    ) { uris ->
        val dir = previewJobDir ?: return@rememberLauncherForActivityResult
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        scope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    uris.mapIndexed { idx, uri ->
                        val staged = container.workspace.stageUriToFile(
                            context.contentResolver,
                            uri,
                            dir,
                            "img_${System.currentTimeMillis()}_$idx.jpg"
                        )
                        OrganizePageItem(
                            sourceFile = staged,
                            pageIndex = 0,
                            sourceKind = PageSourceKind.INSERTED_IMAGE
                        )
                    }
                }
            }.onSuccess { newItems ->
                if (newItems.isNotEmpty()) {
                    recordHistoryBefore(pages.toList())
                    val targetIdx = computeInsertIndex().coerceIn(0, pages.size)
                    pages.addAll(targetIdx, newItems)
                }
                snackbarHostState.showSnackbar(
                    context.getString(R.string.pdf_organize_inserted_count, newItems.size)
                )
            }.onFailure { err ->
                snackbarHostState.showSnackbar(err.message ?: context.getString(R.string.error_generic))
            }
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

    LaunchedEffect(pickedFiles) {
        val picked = pickedFiles.firstOrNull() ?: return@LaunchedEffect
        loadingDoc = true
        pages.clear()
        history.clear()
        historyVersion++
        selectedIds = emptySet()
        multiSelectMode = false
        dragState.reset()
        dragStartSnapshot = null
        container.workspace.cleanupJobDir(previewJobDir)

        runCatching {
            withContext(Dispatchers.IO) {
                val dir = container.workspace.createJobDir("org_visual")
                previewJobDir = dir
                val file = container.workspace.stageUriToFile(context.contentResolver, picked.uri, dir, "input.pdf")
                val count = PdfCoreEngine.getPageCount(file)
                file to count
            }
        }.onSuccess { (file, count) ->
            for (i in 0 until count) {
                pages += OrganizePageItem(
                    sourceFile = file,
                    pageIndex = i,
                    sourceKind = PageSourceKind.ORIGINAL_PDF
                )
            }
        }.onFailure { err ->
            vm.setError(PdfCoreEngine.friendlyErrorMessage(context, err))
        }
        loadingDoc = false
    }

    ToolFlowScaffold(
        title = stringResource(tool.titleRes),
        state = flowState,
        isFavorite = isFavorite,
        onToggleFavorite = onToggleFavorite,
        onBack = onBack,
        onCancelRun = vm::cancelRunning,
        onOpenResult = { output ->
            if (output.mimeType.equals("application/pdf", ignoreCase = true) && onOpenPdfInViewer != null) {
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
        onRunAgain = {
            pages.clear()
            history.clear()
            historyVersion++
            selectedIds = emptySet()
            multiSelectMode = false
            dragState.reset()
            dragStartSnapshot = null
            vm.reset()
        },
        snackbarHostState = snackbarHostState,
        scrollableOptions = false,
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
        optionsContent = {
            if (loadingDoc) {
                CalmCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(stringResource(R.string.pdf_organize_loading))
                    }
                }
            } else {
                // Top action toolbar: summary + Undo/Redo + Multi-select toggle + Insert Pages
                val canUndo = remember(historyVersion) { history.canUndo }
                val canRedo = remember(historyVersion) { history.canRedo }
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (multiSelectMode) {
                                    stringResource(R.string.pdf_organize_selected_count, selectedIds.size, pages.size)
                                } else {
                                    stringResource(R.string.pdf_organize_total_pages, pages.size)
                                },
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )

                            IconButton(
                                onClick = { performUndo() },
                                enabled = canUndo,
                                modifier = Modifier.size(34.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.Undo,
                                    contentDescription = stringResource(R.string.action_undo),
                                    modifier = Modifier.size(18.dp)
                                )
                            }

                            IconButton(
                                onClick = { performRedo() },
                                enabled = canRedo,
                                modifier = Modifier.size(34.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.Redo,
                                    contentDescription = stringResource(R.string.action_redo),
                                    modifier = Modifier.size(18.dp)
                                )
                            }

                            TextButton(
                                onClick = {
                                    multiSelectMode = !multiSelectMode
                                    if (!multiSelectMode) selectedIds = emptySet()
                                },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                            ) {
                                Icon(
                                    imageVector = if (multiSelectMode) Icons.Rounded.Close else Icons.Rounded.CheckBoxOutlineBlank,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(3.dp))
                                Text(
                                    stringResource(
                                        if (multiSelectMode) R.string.pdf_organize_done_select else R.string.pdf_organize_select_mode
                                    )
                                )
                            }

                            TextButton(
                                onClick = { showInsertDialog = true },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                            ) {
                                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(3.dp))
                                Text(stringResource(R.string.pdf_organize_insert))
                            }
                        }

                        if (multiSelectMode) {
                            Spacer(modifier = Modifier.height(6.dp))
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                FilterChip(
                                    selected = selectedIds.size == pages.size && pages.isNotEmpty(),
                                    onClick = {
                                        selectedIds = if (selectedIds.size == pages.size) {
                                            emptySet()
                                        } else {
                                            pages.map { it.uid }.toSet()
                                        }
                                    },
                                    leadingIcon = {
                                        Icon(Icons.Rounded.SelectAll, contentDescription = null, modifier = Modifier.size(16.dp))
                                    },
                                    label = { Text(stringResource(R.string.pdf_organize_select_all)) }
                                )
                                FilterChip(
                                    selected = false,
                                    onClick = {
                                        val all = pages.map { it.uid }.toSet()
                                        selectedIds = all - selectedIds
                                    },
                                    leadingIcon = {
                                        Icon(Icons.Rounded.Flip, contentDescription = null, modifier = Modifier.size(16.dp))
                                    },
                                    label = { Text(stringResource(R.string.pdf_organize_invert)) }
                                )
                                FilterChip(
                                    selected = false,
                                    enabled = selectedIds.isNotEmpty(),
                                    onClick = {
                                        if (pages.any { it.uid in selectedIds }) {
                                            recordHistoryBefore(pages.toList())
                                            for (i in pages.indices) {
                                                val item = pages[i]
                                                if (item.uid in selectedIds) {
                                                    pages[i] = item.copy(rotationDegrees = (item.rotationDegrees + 90) % 360)
                                                }
                                            }
                                        }
                                    },
                                    leadingIcon = {
                                        Icon(Icons.Rounded.Rotate90DegreesCw, contentDescription = null, modifier = Modifier.size(16.dp))
                                    },
                                    label = { Text(stringResource(R.string.pdf_organize_rotate_selected)) }
                                )
                                FilterChip(
                                    selected = false,
                                    enabled = selectedIds.isNotEmpty(),
                                    onClick = {
                                        val copyList = mutableListOf<Pair<Int, OrganizePageItem>>()
                                        pages.forEachIndexed { idx, item ->
                                            if (item.uid in selectedIds) {
                                                copyList += idx to item.copy(uid = UUID.randomUUID().toString())
                                            }
                                        }
                                        if (copyList.isNotEmpty()) {
                                            recordHistoryBefore(pages.toList())
                                            copyList.asReversed().forEach { (idx, copy) ->
                                                pages.add(idx + 1, copy)
                                            }
                                        }
                                    },
                                    leadingIcon = {
                                        Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                    },
                                    label = { Text(stringResource(R.string.pdf_organize_duplicate)) }
                                )
                                FilterChip(
                                    selected = false,
                                    enabled = selectedIds.isNotEmpty(),
                                    onClick = { deletePagesWithUndo(selectedIds) },
                                    leadingIcon = {
                                        Icon(
                                            Icons.Rounded.DeleteOutline,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.error,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    },
                                    label = { Text(stringResource(R.string.pdf_organize_delete_selected)) }
                                )
                            }
                        } else {
                            Text(
                                text = stringResource(R.string.pdf_organize_drag_hint),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                // Zero-jank Visual Thumbnail Grid with draw-phase graphicsLayer drag & progressive auto-scroll
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 148.dp),
                    state = gridState,
                    contentPadding = PaddingValues(vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .pointerInput(Unit) {
                            detectDragGesturesAfterLongPress(
                                onDragStart = { startOffset ->
                                    val hit = gridState.layoutInfo.visibleItemsInfo.firstOrNull { info ->
                                        startOffset.x.toInt() in info.offset.x..(info.offset.x + info.size.width) &&
                                            startOffset.y.toInt() in info.offset.y..(info.offset.y + info.size.height)
                                    }
                                    if (hit != null && hit.index in pages.indices) {
                                        dragStartSnapshot = pages.toList()
                                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                        dragState.start(pages[hit.index].uid, startOffset)
                                    }
                                },
                                onDrag = { change, dragAmount ->
                                    if (dragState.draggingUid == null) return@detectDragGesturesAfterLongPress
                                    change.consume()
                                    dragState.dragOffsetX.floatValue += dragAmount.x
                                    dragState.dragOffsetY.floatValue += dragAmount.y
                                    dragState.pointerX.floatValue = change.position.x
                                    dragState.pointerY.floatValue = change.position.y
                                    trySwapUnderPointer()
                                },
                                onDragEnd = {
                                    val before = dragStartSnapshot
                                    if (before != null && before != pages.toList()) {
                                        recordHistoryBefore(before)
                                    }
                                    dragStartSnapshot = null
                                    dragState.reset()
                                },
                                onDragCancel = {
                                    val before = dragStartSnapshot
                                    if (before != null && before != pages.toList()) {
                                        recordHistoryBefore(before)
                                    }
                                    dragStartSnapshot = null
                                    dragState.reset()
                                }
                            )
                        }
                ) {
                    itemsIndexed(pages, key = { _, item -> item.uid }) { idx, item ->
                        val isDragging = item.uid == dragState.draggingUid
                        val isSelected = item.uid in selectedIds

                        ThumbnailPageCard(
                            item = item,
                            newPosition = idx + 1,
                            totalPages = pages.size,
                            cache = thumbnailCache,
                            isSelected = isSelected,
                            multiSelectMode = multiSelectMode,
                            isDragging = isDragging,
                            dragState = dragState,
                            dragShadowPx = dragShadowPx,
                            modifier = if (isDragging) Modifier else Modifier.animateItem(),
                            onCardTap = {
                                if (multiSelectMode) {
                                    selectedIds = if (isSelected) selectedIds - item.uid else selectedIds + item.uid
                                } else {
                                    zoomedPage = item
                                }
                            },
                            onToggleSelect = {
                                if (!multiSelectMode) multiSelectMode = true
                                selectedIds = if (isSelected) selectedIds - item.uid else selectedIds + item.uid
                            },
                            onRotateCcw = {
                                recordHistoryBefore(pages.toList())
                                pages[idx] = item.copy(rotationDegrees = (item.rotationDegrees + 270) % 360)
                            },
                            onRotateCw = {
                                recordHistoryBefore(pages.toList())
                                pages[idx] = item.copy(rotationDegrees = (item.rotationDegrees + 90) % 360)
                            },
                            onMoveBackward = {
                                if (idx > 0) {
                                    recordHistoryBefore(pages.toList())
                                    val moved = pages.removeAt(idx)
                                    pages.add(idx - 1, moved)
                                }
                            },
                            onMoveForward = {
                                if (idx < pages.lastIndex) {
                                    recordHistoryBefore(pages.toList())
                                    val moved = pages.removeAt(idx)
                                    pages.add(idx + 1, moved)
                                }
                            },
                            onDelete = { deletePagesWithUndo(setOf(item.uid)) }
                        )
                    }
                }

                // Sticky Export CTA
                Button(
                    onClick = {
                        val specs = pages.map {
                            OrganizedPageSource(
                                sourceFile = it.sourceFile,
                                pageIndex = it.pageIndex,
                                rotationDegrees = it.rotationDegrees,
                                isImage = it.isImage
                            )
                        }
                        vm.runWithWorkManager("pdf_organize") { jobDir, onProgress ->
                            val out = File(jobDir, "organized.pdf")
                            val savedPages = PdfCoreEngine.organizeMultiSourcePages(specs, out) { p ->
                                onProgress(p, "Building organized PDF…")
                            }
                            LongJobResult(
                                outputPath = out.absolutePath,
                                displayName = "organized.pdf",
                                mimeType = "application/pdf",
                                summary = "Saved $savedPages page(s)"
                            )
                        }
                    },
                    enabled = pages.isNotEmpty(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 12.dp)
                ) {
                    Text(stringResource(R.string.pdf_organize_export, pages.size))
                }
            }
        }
    )

    zoomedPage?.let { currentZoomItem ->
        val currentIdx = pages.indexOfFirst { it.uid == currentZoomItem.uid }
        val liveItem = if (currentIdx >= 0) pages[currentIdx] else currentZoomItem
        PageZoomDialog(
            item = liveItem,
            positionIndex = if (currentIdx >= 0) currentIdx + 1 else 1,
            cache = thumbnailCache,
            onRotateCcw = {
                if (currentIdx >= 0) {
                    recordHistoryBefore(pages.toList())
                    val updated = liveItem.copy(rotationDegrees = (liveItem.rotationDegrees + 270) % 360)
                    pages[currentIdx] = updated
                    zoomedPage = updated
                }
            },
            onRotateCw = {
                if (currentIdx >= 0) {
                    recordHistoryBefore(pages.toList())
                    val updated = liveItem.copy(rotationDegrees = (liveItem.rotationDegrees + 90) % 360)
                    pages[currentIdx] = updated
                    zoomedPage = updated
                }
            },
            onDismiss = { zoomedPage = null }
        )
    }

    if (showInsertDialog) {
        AlertDialog(
            onDismissRequest = { showInsertDialog = false },
            title = { Text(stringResource(R.string.pdf_organize_insert_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = stringResource(R.string.pdf_organize_insert_where),
                        style = MaterialTheme.typography.labelLarge
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = insertPosition == InsertPosition.START,
                            onClick = { insertPosition = InsertPosition.START },
                            label = { Text(stringResource(R.string.pdf_organize_insert_start)) }
                        )
                        FilterChip(
                            selected = insertPosition == InsertPosition.END,
                            onClick = { insertPosition = InsertPosition.END },
                            label = { Text(stringResource(R.string.pdf_organize_insert_end)) }
                        )
                        if (selectedIds.isNotEmpty()) {
                            FilterChip(
                                selected = insertPosition == InsertPosition.AFTER_SELECTED,
                                onClick = { insertPosition = InsertPosition.AFTER_SELECTED },
                                label = { Text(stringResource(R.string.pdf_organize_insert_after_selected)) }
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(4.dp))
                    Button(
                        onClick = {
                            showInsertDialog = false
                            insertExternalPdf.launch(arrayOf("application/pdf"))
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.PictureAsPdf, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(R.string.pdf_organize_insert_pdf))
                    }
                    OutlinedButton(
                        onClick = {
                            showInsertDialog = false
                            insertImages.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(R.string.pdf_organize_insert_images))
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showInsertDialog = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }
}

@Composable
private fun ThumbnailPageCard(
    item: OrganizePageItem,
    newPosition: Int,
    totalPages: Int,
    cache: PdfThumbnailCache,
    isSelected: Boolean,
    multiSelectMode: Boolean,
    isDragging: Boolean,
    dragState: GridDragState,
    dragShadowPx: Float,
    modifier: Modifier = Modifier,
    onCardTap: () -> Unit,
    onToggleSelect: () -> Unit,
    onRotateCcw: () -> Unit,
    onRotateCw: () -> Unit,
    onMoveBackward: () -> Unit,
    onMoveForward: () -> Unit,
    onDelete: () -> Unit
) {
    val animatedRotation by animateFloatAsState(
        targetValue = item.rotationDegrees.toFloat(),
        animationSpec = tween(durationMillis = 180),
        label = "page_rotation"
    )

    // Keyed strictly by immutable (file path, source pageIndex) — never reloads during drag swaps,
    // and suspends starting any new decode while a drag is in progress so UI frames stay 100% fluid.
    val bitmap by produceState<Bitmap?>(
        initialValue = cache.getCached(item.sourceFile, item.pageIndex, targetWidth = ORGANIZE_THUMB_WIDTH),
        key1 = item.sourceFile.absolutePath,
        key2 = item.pageIndex
    ) {
        if (value == null) {
            if (dragState.draggingUid != null) {
                snapshotFlow { dragState.draggingUid == null }.first { it }
            }
            value = cache.getCached(item.sourceFile, item.pageIndex, targetWidth = ORGANIZE_THUMB_WIDTH)
                ?: cache.loadThumbnail(
                    file = item.sourceFile,
                    pageIndex = item.pageIndex,
                    isImage = item.isImage,
                    targetWidth = ORGANIZE_THUMB_WIDTH,
                    preferRgb565 = true,
                    throttled = true
                )
        }
    }

    val borderColor = when {
        isDragging || isSelected -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.outlineVariant
    }

    Surface(
        shape = MaterialTheme.shapes.large,
        color = if (isSelected) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.28f)
        } else {
            MaterialTheme.colorScheme.surface
        },
        border = BorderStroke(if (isDragging || isSelected) 2.dp else 1.dp, borderColor),
        modifier = modifier
            .fillMaxWidth()
            .zIndex(if (isDragging) 2f else 0f)
            .graphicsLayer {
                if (isDragging) {
                    translationX = dragState.dragOffsetX.floatValue
                    translationY = dragState.dragOffsetY.floatValue
                    scaleX = 1.05f
                    scaleY = 1.05f
                    shadowElevation = dragShadowPx
                } else {
                    translationX = 0f
                    translationY = 0f
                    scaleX = 1f
                    scaleY = 1f
                    shadowElevation = 0f
                }
            }
    ) {
        Column(modifier = Modifier.padding(8.dp)) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(0.75f)
                    .clip(MaterialTheme.shapes.small)
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .clickable(onClick = onCardTap),
                contentAlignment = Alignment.Center
            ) {
                val bmp = bitmap
                if (bmp != null && !bmp.isRecycled) {
                    val imgBitmap = remember(bmp) { bmp.asImageBitmap() }
                    Image(
                        bitmap = imgBitmap,
                        contentDescription = stringResource(R.string.pdf_organize_page_label, newPosition),
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(4.dp)
                            .graphicsLayer { rotationZ = animatedRotation }
                    )
                } else {
                    CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                }

                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(6.dp)
                ) {
                    Text(
                        text = "#$newPosition",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }

                Surface(
                    shape = CircleShape,
                    color = if (isSelected) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.surface.copy(alpha = 0.85f)
                    },
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(4.dp)
                        .size(28.dp)
                        .clickable(onClick = onToggleSelect)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (isSelected) Icons.Rounded.CheckCircle else Icons.Rounded.CheckBoxOutlineBlank,
                            contentDescription = stringResource(R.string.pdf_organize_select_page_cd),
                            tint = if (isSelected) {
                                MaterialTheme.colorScheme.onPrimary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                val origText = when (item.sourceKind) {
                    PageSourceKind.ORIGINAL_PDF -> stringResource(R.string.pdf_organize_orig_badge, item.pageIndex + 1)
                    PageSourceKind.INSERTED_PDF -> stringResource(R.string.pdf_organize_ext_badge, item.pageIndex + 1)
                    PageSourceKind.INSERTED_IMAGE -> stringResource(R.string.pdf_organize_img_badge)
                }
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.9f),
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(6.dp)
                ) {
                    Text(
                        text = origText,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }

                if (item.rotationDegrees != 0) {
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(6.dp)
                    ) {
                        Text(
                            text = "${item.rotationDegrees}°",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                        )
                    }
                } else if (!multiSelectMode) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.8f),
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(6.dp)
                            .size(22.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.ZoomIn,
                                contentDescription = stringResource(R.string.pdf_organize_zoom_cd),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onMoveBackward,
                    enabled = newPosition > 1,
                    modifier = Modifier.size(30.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = stringResource(R.string.action_move_up),
                        modifier = Modifier.size(16.dp)
                    )
                }
                IconButton(
                    onClick = onMoveForward,
                    enabled = newPosition < totalPages,
                    modifier = Modifier.size(30.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                        contentDescription = stringResource(R.string.action_move_down),
                        modifier = Modifier.size(16.dp)
                    )
                }
                IconButton(
                    onClick = onRotateCcw,
                    modifier = Modifier.size(30.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Rotate90DegreesCcw,
                        contentDescription = stringResource(R.string.pdf_organize_rotate_ccw_cd),
                        modifier = Modifier.size(16.dp)
                    )
                }
                IconButton(
                    onClick = onRotateCw,
                    modifier = Modifier.size(30.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Rotate90DegreesCw,
                        contentDescription = stringResource(R.string.action_rotate),
                        modifier = Modifier.size(16.dp)
                    )
                }
                IconButton(
                    onClick = onDelete,
                    modifier = Modifier.size(30.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = stringResource(R.string.action_remove),
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun PageZoomDialog(
    item: OrganizePageItem,
    positionIndex: Int,
    cache: PdfThumbnailCache,
    onRotateCcw: () -> Unit,
    onRotateCw: () -> Unit,
    onDismiss: () -> Unit
) {
    var scale by remember(item.uid) { mutableFloatStateOf(1f) }
    var pan by remember(item.uid) { mutableStateOf(Offset.Zero) }
    val animatedRotation by animateFloatAsState(
        targetValue = item.rotationDegrees.toFloat(),
        animationSpec = tween(durationMillis = 180),
        label = "zoom_rotation"
    )

    val highResBitmap by produceState<Bitmap?>(
        initialValue = cache.getCached(item.sourceFile, item.pageIndex, targetWidth = 1080)
            ?: cache.getCached(item.sourceFile, item.pageIndex, targetWidth = ORGANIZE_THUMB_WIDTH),
        key1 = item.sourceFile.absolutePath,
        key2 = item.pageIndex
    ) {
        value = cache.loadThumbnail(
            file = item.sourceFile,
            pageIndex = item.pageIndex,
            isImage = item.isImage,
            targetWidth = 1080
        )
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.background,
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .systemBarsPadding()
                .padding(vertical = 24.dp)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.pdf_organize_page_label, positionIndex),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = onRotateCcw) {
                        Icon(
                            Icons.Rounded.Rotate90DegreesCcw,
                            contentDescription = stringResource(R.string.pdf_organize_rotate_ccw_cd)
                        )
                    }
                    IconButton(onClick = onRotateCw) {
                        Icon(
                            Icons.Rounded.Rotate90DegreesCw,
                            contentDescription = stringResource(R.string.action_rotate)
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.action_cancel))
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(0.75f)
                        .clip(MaterialTheme.shapes.medium)
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .pointerInput(Unit) {
                            detectTransformGestures { _, panChange, zoomChange, _ ->
                                val nextScale = (scale * zoomChange).coerceIn(1f, 3.5f)
                                scale = nextScale
                                pan = if (nextScale <= 1.02f) Offset.Zero else pan + panChange
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    val bmp = highResBitmap
                    if (bmp != null && !bmp.isRecycled) {
                        val imgBitmap = remember(bmp) { bmp.asImageBitmap() }
                        Image(
                            bitmap = imgBitmap,
                            contentDescription = null,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(8.dp)
                                .graphicsLayer {
                                    scaleX = scale
                                    scaleY = scale
                                    translationX = pan.x
                                    translationY = pan.y
                                    rotationZ = animatedRotation
                                }
                        )
                    } else {
                        CircularProgressIndicator()
                    }
                }
            }
        }
    }
}
