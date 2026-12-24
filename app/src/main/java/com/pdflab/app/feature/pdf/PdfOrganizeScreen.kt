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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckBox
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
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
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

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

private data class OrganizePageItem(
    val uid: String = UUID.randomUUID().toString().take(10),
    val sourceFile: File,
    val pageIndex: Int,
    val rotationDegrees: Int = 0,
    val sourceKind: PageSourceKind = PageSourceKind.ORIGINAL_PDF
) {
    val isImage: Boolean get() = sourceKind == PageSourceKind.INSERTED_IMAGE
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

    var loadingDoc by remember { mutableStateOf(false) }
    var previewJobDir by remember { mutableStateOf<File?>(null) }
    val thumbnailCache = remember { PdfThumbnailCache() }

    var zoomedPage by remember { mutableStateOf<OrganizePageItem?>(null) }
    var showInsertDialog by remember { mutableStateOf(false) }
    var insertPosition by remember { mutableStateOf(InsertPosition.END) }
    var pendingSaveOutput by remember { mutableStateOf<ToolOutput?>(null) }

    // Drag-and-drop state for LazyVerticalGrid
    val gridState = rememberLazyGridState()
    var draggingUid by remember { mutableStateOf<String?>(null) }
    var dragOffset by remember { mutableStateOf(Offset.Zero) }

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
        val snapshot = pages.mapIndexedNotNull { idx, item ->
            if (item.uid in toDeleteUids) idx to item else null
        }
        pages.removeAll { it.uid in toDeleteUids }
        selectedIds = selectedIds - toDeleteUids
        if (selectedIds.isEmpty()) multiSelectMode = false

        scope.launch {
            val result = snackbarHostState.showSnackbar(
                message = context.getString(R.string.pdf_organize_deleted_count, snapshot.size),
                actionLabel = context.getString(R.string.action_undo),
                duration = SnackbarDuration.Short
            )
            if (result == SnackbarResult.ActionPerformed) {
                snapshot.sortedBy { it.first }.forEach { (idx, item) ->
                    pages.add(idx.coerceIn(0, pages.size), item)
                }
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
                val targetIdx = computeInsertIndex().coerceIn(0, pages.size)
                pages.addAll(targetIdx, newItems)
                snackbarHostState.showSnackbar(
                    context.getString(R.string.pdf_organize_inserted_count, newItems.size)
                )
            }.onFailure { err ->
                snackbarHostState.showSnackbar(err.message ?: context.getString(R.string.error_generic))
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
                val targetIdx = computeInsertIndex().coerceIn(0, pages.size)
                pages.addAll(targetIdx, newItems)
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

    // Load PDF metadata quickly (lazy thumbnail rendering happens per visible grid cell)
    LaunchedEffect(pickedFiles) {
        val picked = pickedFiles.firstOrNull() ?: return@LaunchedEffect
        loadingDoc = true
        pages.clear()
        selectedIds = emptySet()
        multiSelectMode = false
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
            selectedIds = emptySet()
            multiSelectMode = false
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
                // Top action toolbar: summary + Multi-select toggle + Insert Pages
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

                            TextButton(
                                onClick = {
                                    multiSelectMode = !multiSelectMode
                                    if (!multiSelectMode) selectedIds = emptySet()
                                }
                            ) {
                                Icon(
                                    imageVector = if (multiSelectMode) Icons.Rounded.Close else Icons.Rounded.CheckBoxOutlineBlank,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    stringResource(
                                        if (multiSelectMode) R.string.pdf_organize_done_select else R.string.pdf_organize_select_mode
                                    )
                                )
                            }

                            TextButton(onClick = { showInsertDialog = true }) {
                                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(stringResource(R.string.pdf_organize_insert))
                            }
                        }

                        // Contextual multi-select bulk actions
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
                                        for (i in pages.indices) {
                                            val item = pages[i]
                                            if (item.uid in selectedIds) {
                                                pages[i] = item.copy(rotationDegrees = (item.rotationDegrees + 90) % 360)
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
                                                copyList += idx to item.copy(uid = UUID.randomUUID().toString().take(10))
                                            }
                                        }
                                        // Insert in reverse order so each duplicate lands immediately after its source
                                        copyList.asReversed().forEach { (idx, copy) ->
                                            pages.add(idx + 1, copy)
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

                // Interactive Visual Thumbnail Grid with long-press drag-and-drop
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 148.dp),
                    state = gridState,
                    contentPadding = PaddingValues(vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .pointerInput(pages.size) {
                            detectDragGesturesAfterLongPress(
                                onDragStart = { startOffset ->
                                    val hit = gridState.layoutInfo.visibleItemsInfo.firstOrNull { info ->
                                        startOffset.x.toInt() in info.offset.x..(info.offset.x + info.size.width) &&
                                            startOffset.y.toInt() in info.offset.y..(info.offset.y + info.size.height)
                                    }
                                    if (hit != null && hit.index in pages.indices) {
                                        draggingUid = pages[hit.index].uid
                                        dragOffset = Offset.Zero
                                    }
                                },
                                onDrag = { change, dragAmount ->
                                    val activeUid = draggingUid ?: return@detectDragGesturesAfterLongPress
                                    change.consume()
                                    dragOffset += dragAmount

                                    val currentIdx = pages.indexOfFirst { it.uid == activeUid }
                                    if (currentIdx < 0) return@detectDragGesturesAfterLongPress

                                    val currentInfo = gridState.layoutInfo.visibleItemsInfo
                                        .firstOrNull { it.index == currentIdx }
                                        ?: return@detectDragGesturesAfterLongPress

                                    val centerX = currentInfo.offset.x + currentInfo.size.width / 2f + dragOffset.x
                                    val centerY = currentInfo.offset.y + currentInfo.size.height / 2f + dragOffset.y

                                    val targetInfo = gridState.layoutInfo.visibleItemsInfo.firstOrNull { other ->
                                        other.index != currentIdx &&
                                            other.index in pages.indices &&
                                            centerX >= other.offset.x &&
                                            centerX <= other.offset.x + other.size.width &&
                                            centerY >= other.offset.y &&
                                            centerY <= other.offset.y + other.size.height
                                    }

                                    if (targetInfo != null) {
                                        val moved = pages.removeAt(currentIdx)
                                        pages.add(targetInfo.index, moved)
                                        // Compensate drag offset by the grid jump so the card stays under the finger
                                        dragOffset -= Offset(
                                            x = (targetInfo.offset.x - currentInfo.offset.x).toFloat(),
                                            y = (targetInfo.offset.y - currentInfo.offset.y).toFloat()
                                        )
                                    }

                                    // Gentle edge auto-scroll during long-press drag
                                    val viewportH = gridState.layoutInfo.viewportSize.height
                                    if (centerY < 84f) {
                                        scope.launch { gridState.scrollBy(-18f) }
                                    } else if (centerY > viewportH - 84f) {
                                        scope.launch { gridState.scrollBy(18f) }
                                    }
                                },
                                onDragEnd = {
                                    draggingUid = null
                                    dragOffset = Offset.Zero
                                },
                                onDragCancel = {
                                    draggingUid = null
                                    dragOffset = Offset.Zero
                                }
                            )
                        }
                ) {
                    itemsIndexed(pages, key = { _, item -> item.uid }) { idx, item ->
                        val isDragging = item.uid == draggingUid
                        val isSelected = item.uid in selectedIds

                        ThumbnailPageCard(
                            item = item,
                            newPosition = idx + 1,
                            totalPages = pages.size,
                            cache = thumbnailCache,
                            isSelected = isSelected,
                            multiSelectMode = multiSelectMode,
                            isDragging = isDragging,
                            dragOffset = if (isDragging) dragOffset else Offset.Zero,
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
                                pages[idx] = item.copy(rotationDegrees = (item.rotationDegrees + 270) % 360)
                            },
                            onRotateCw = {
                                pages[idx] = item.copy(rotationDegrees = (item.rotationDegrees + 90) % 360)
                            },
                            onMoveBackward = {
                                if (idx > 0) {
                                    val moved = pages.removeAt(idx)
                                    pages.add(idx - 1, moved)
                                }
                            },
                            onMoveForward = {
                                if (idx < pages.lastIndex) {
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

    // Full-page Zoom Inspection Dialog
    zoomedPage?.let { currentZoomItem ->
        val currentIdx = pages.indexOfFirst { it.uid == currentZoomItem.uid }
        val liveItem = if (currentIdx >= 0) pages[currentIdx] else currentZoomItem
        PageZoomDialog(
            item = liveItem,
            positionIndex = if (currentIdx >= 0) currentIdx + 1 else 1,
            cache = thumbnailCache,
            onRotateCcw = {
                if (currentIdx >= 0) {
                    val updated = liveItem.copy(rotationDegrees = (liveItem.rotationDegrees + 270) % 360)
                    pages[currentIdx] = updated
                    zoomedPage = updated
                }
            },
            onRotateCw = {
                if (currentIdx >= 0) {
                    val updated = liveItem.copy(rotationDegrees = (liveItem.rotationDegrees + 90) % 360)
                    pages[currentIdx] = updated
                    zoomedPage = updated
                }
            },
            onDismiss = { zoomedPage = null }
        )
    }

    // Insert Pages Dialog (PDF or Images at Start / End / After selected)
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
    dragOffset: Offset,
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

    val bitmap by produceState<Bitmap?>(
        initialValue = cache.getCached(item.sourceFile, item.pageIndex, targetWidth = 260),
        key1 = item.sourceFile.absolutePath,
        key2 = item.pageIndex
    ) {
        if (value == null) {
            value = cache.loadThumbnail(
                file = item.sourceFile,
                pageIndex = item.pageIndex,
                isImage = item.isImage,
                targetWidth = 260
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
        shadowElevation = if (isDragging) 8.dp else 0.dp,
        modifier = Modifier
            .fillMaxWidth()
            .zIndex(if (isDragging) 1f else 0f)
            .graphicsLayer {
                translationX = dragOffset.x
                translationY = dragOffset.y
                scaleX = if (isDragging) 1.04f else 1f
                scaleY = if (isDragging) 1.04f else 1f
            }
    ) {
        Column(modifier = Modifier.padding(8.dp)) {
            // Thumbnail viewport + page number badges + selection indicator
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
                    Image(
                        bitmap = bmp.asImageBitmap(),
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

                // New position badge (TopStart)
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

                // Selection checkbox / indicator (TopEnd)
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

                // Original source badge + rotation badge (BottomStart / BottomEnd)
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

            // Quick per-card action bar: move backward/forward, rotate CCW/CW, delete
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
            ?: cache.getCached(item.sourceFile, item.pageIndex, targetWidth = 260),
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
                        Image(
                            bitmap = bmp.asImageBitmap(),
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
