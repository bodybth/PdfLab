package com.pdflab.app.feature.pdf

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Color as AndroidColor
import android.graphics.Paint as AndroidPaint
import android.graphics.Path as AndroidPath
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckBoxOutlineBlank
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Rotate90DegreesCcw
import androidx.compose.material.icons.rounded.Rotate90DegreesCw
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.pdflab.app.R
import com.pdflab.app.core.WorkWorkspace
import com.pdflab.app.engine.pdf.BilingualStampPreset
import com.pdflab.app.engine.pdf.EditCompressionLevel
import com.pdflab.app.engine.pdf.EditExportOptions
import com.pdflab.app.engine.pdf.EditMetadataConfig
import com.pdflab.app.engine.pdf.EditPageItem
import com.pdflab.app.engine.pdf.EditPageNumberConfig
import com.pdflab.app.engine.pdf.EditPageSourceKind
import com.pdflab.app.engine.pdf.EditWatermarkConfig
import com.pdflab.app.engine.pdf.PageNumberFormat
import com.pdflab.app.engine.pdf.PageNumberPosition
import com.pdflab.app.engine.pdf.PdfEditSessionState
import com.pdflab.app.engine.pdf.PdfThumbnailCache
import com.pdflab.app.engine.pdf.WatermarkPosition
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import java.io.File
import kotlin.math.roundToInt

private const val STUDIO_PAGE_THUMB_WIDTH = 280

internal val EditInkColors = listOf(
    0xFF1A2433.toInt(),
    0xFFB44C43.toInt(),
    0xFF2B6CB0.toInt(),
    0xFF2E6B4E.toInt(),
    0xFF6B46C1.toInt(),
    0xFFD97706.toInt()
)

internal val EditHighlightColors = listOf(
    0xFFF7D547.toInt(), // Yellow
    0xFF7BE082.toInt(), // Green
    0xFF6CD4F0.toInt(), // Cyan
    0xFFF68BB4.toInt()  // Pink
)

@Stable
private class EditGridDragState {
    var draggingId by mutableStateOf<String?>(null)
    val dragOffsetX = mutableFloatStateOf(0f)
    val dragOffsetY = mutableFloatStateOf(0f)
    val pointerX = mutableFloatStateOf(0f)
    val pointerY = mutableFloatStateOf(0f)

    fun start(id: String, startOffset: Offset) {
        draggingId = id
        dragOffsetX.floatValue = 0f
        dragOffsetY.floatValue = 0f
        pointerX.floatValue = startOffset.x
        pointerY.floatValue = startOffset.y
    }

    fun reset() {
        draggingId = null
        dragOffsetX.floatValue = 0f
        dragOffsetY.floatValue = 0f
    }
}

// region 1. Visual Pages Organizer Sheet (RGB_565 + Smooth Drag + Progressive Auto-Scroll)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun EditPagesOrganizerSheet(
    pages: List<EditPageItem>,
    currentPageIndex: Int,
    cache: PdfThumbnailCache,
    onDismiss: () -> Unit,
    onJumpToPage: (Int) -> Unit,
    onCommitReorder: (List<EditPageItem>) -> Unit,
    onMovePage: (Int, Int) -> Unit,
    onRotatePage: (String, Int) -> Unit,
    onRotateSelected: (Set<String>, Int) -> Unit,
    onDuplicateSelected: (Set<String>) -> Unit,
    onDeletePages: (Set<String>) -> Unit,
    onInsertPdf: (Int) -> Unit,
    onInsertImages: (Int) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current

    val localPages = remember { mutableStateListOf<EditPageItem>() }
    val dragState = remember { EditGridDragState() }
    val gridState = rememberLazyGridState()
    val dragShadowPx = with(density) { 10.dp.toPx() }

    LaunchedEffect(pages) {
        if (dragState.draggingId == null) {
            localPages.clear()
            localPages.addAll(pages)
        }
    }

    var selectedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var multiSelect by remember { mutableStateOf(false) }
    var showInsertDialog by remember { mutableStateOf(false) }

    fun trySwapUnderPointer(): Boolean {
        val activeId = dragState.draggingId ?: return false
        val currentIdx = localPages.indexOfFirst { it.id == activeId }
        if (currentIdx < 0) return false
        val visible = gridState.layoutInfo.visibleItemsInfo
        if (visible.isEmpty()) return false
        val px = dragState.pointerX.floatValue
        val py = dragState.pointerY.floatValue
        val currentInfo = visible.firstOrNull { it.index == currentIdx }
        val targetInfo = visible.firstOrNull { info ->
            info.index != currentIdx &&
                info.index in localPages.indices &&
                px >= info.offset.x && px <= info.offset.x + info.size.width &&
                py >= info.offset.y && py <= info.offset.y + info.size.height
        } ?: return false
        val moved = localPages.removeAt(currentIdx)
        localPages.add(targetInfo.index, moved)
        if (currentInfo != null) {
            dragState.dragOffsetX.floatValue -= (targetInfo.offset.x - currentInfo.offset.x).toFloat()
            dragState.dragOffsetY.floatValue -= (targetInfo.offset.y - currentInfo.offset.y).toFloat()
        } else {
            dragState.dragOffsetX.floatValue = px - (targetInfo.offset.x + targetInfo.size.width * 0.5f)
            dragState.dragOffsetY.floatValue = py - (targetInfo.offset.y + targetInfo.size.height * 0.5f)
        }
        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        return true
    }

    // Frame-synced progressive quadratic edge auto-scroll (500..2800 px/s)
    LaunchedEffect(dragState.draggingId) {
        if (dragState.draggingId == null) return@LaunchedEffect
        var lastMs = withFrameMillis { it }
        while (isActive && dragState.draggingId != null) {
            val nowMs = withFrameMillis { it }
            val dtSec = ((nowMs - lastMs).coerceIn(1L, 50L)) / 1000f
            lastMs = nowMs
            val viewportH = gridState.layoutInfo.viewportSize.height.toFloat()
            if (viewportH <= 1f) continue
            val edgeZone = viewportH * 0.18f
            val py = dragState.pointerY.floatValue
            val velocity = when {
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
            if (velocity != 0f) {
                val consumed = gridState.scrollBy(velocity * dtSec)
                if (consumed != 0f) {
                    dragState.dragOffsetY.floatValue += consumed
                    trySwapUnderPointer()
                }
            }
        }
    }

    // Gentle serialized prefetch paused during active drag
    LaunchedEffect(gridState, localPages.size) {
        if (localPages.isEmpty()) return@LaunchedEffect
        snapshotFlow {
            val dragging = dragState.draggingId != null
            dragging to if (dragging) emptyList() else gridState.layoutInfo.visibleItemsInfo.map { it.index }
        }
            .distinctUntilChanged()
            .collectLatest { (dragging, indices) ->
                if (dragging || indices.isEmpty()) return@collectLatest
                for (i in indices) {
                    if (dragState.draggingId != null) return@collectLatest
                    val item = localPages.getOrNull(i) ?: continue
                    if (cache.getCached(item.sourceFile, item.sourcePageIndex, STUDIO_PAGE_THUMB_WIDTH) == null) {
                        cache.loadThumbnail(
                            file = item.sourceFile,
                            pageIndex = item.sourcePageIndex,
                            isImage = item.isImage,
                            targetWidth = STUDIO_PAGE_THUMB_WIDTH,
                            preferRgb565 = true,
                            throttled = true
                        )
                        yield()
                    }
                }
            }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.background
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.86f)
                .navigationBarsPadding()
                .padding(horizontal = 16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (multiSelect) {
                        stringResource(R.string.pdf_organize_selected_count, selectedIds.size, localPages.size)
                    } else {
                        stringResource(R.string.pdf_edit_tab_pages) + " (${localPages.size})"
                    },
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f)
                )
                TextButton(
                    onClick = {
                        multiSelect = !multiSelect
                        if (!multiSelect) selectedIds = emptySet()
                    }
                ) {
                    Text(
                        stringResource(
                            if (multiSelect) R.string.pdf_organize_done_select else R.string.pdf_organize_select_mode
                        )
                    )
                }
                TextButton(onClick = { showInsertDialog = true }) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(stringResource(R.string.pdf_organize_insert))
                }
            }

            if (multiSelect) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(bottom = 8.dp)
                ) {
                    FilterChip(
                        selected = false,
                        enabled = selectedIds.isNotEmpty(),
                        onClick = { onRotateSelected(selectedIds, 90) },
                        leadingIcon = { Icon(Icons.Rounded.Rotate90DegreesCw, null, Modifier.size(16.dp)) },
                        label = { Text(stringResource(R.string.pdf_organize_rotate_selected)) }
                    )
                    FilterChip(
                        selected = false,
                        enabled = selectedIds.isNotEmpty(),
                        onClick = { onDuplicateSelected(selectedIds) },
                        leadingIcon = { Icon(Icons.Rounded.ContentCopy, null, Modifier.size(16.dp)) },
                        label = { Text(stringResource(R.string.pdf_organize_duplicate)) }
                    )
                    FilterChip(
                        selected = false,
                        enabled = selectedIds.isNotEmpty(),
                        onClick = {
                            onDeletePages(selectedIds)
                            selectedIds = emptySet()
                            multiSelect = false
                        },
                        leadingIcon = {
                            Icon(
                                Icons.Rounded.DeleteOutline,
                                null,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        label = { Text(stringResource(R.string.pdf_organize_delete_selected)) }
                    )
                }
            } else {
                Text(
                    text = stringResource(R.string.pdf_edit_pages_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 8.dp)
                )
            }

            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 144.dp),
                state = gridState,
                contentPadding = PaddingValues(bottom = 16.dp),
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
                                if (hit != null && hit.index in localPages.indices) {
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    dragState.start(localPages[hit.index].id, startOffset)
                                }
                            },
                            onDrag = { change, dragAmount ->
                                if (dragState.draggingId == null) return@detectDragGesturesAfterLongPress
                                change.consume()
                                dragState.dragOffsetX.floatValue += dragAmount.x
                                dragState.dragOffsetY.floatValue += dragAmount.y
                                dragState.pointerX.floatValue = change.position.x
                                dragState.pointerY.floatValue = change.position.y
                                trySwapUnderPointer()
                            },
                            onDragEnd = {
                                dragState.reset()
                                onCommitReorder(localPages.toList())
                            },
                            onDragCancel = {
                                dragState.reset()
                                onCommitReorder(localPages.toList())
                            }
                        )
                    }
            ) {
                itemsIndexed(localPages, key = { _, item -> item.id }) { idx, item ->
                    val isDragging = item.id == dragState.draggingId
                    val isSelected = item.id in selectedIds
                    val isCurrent = idx == currentPageIndex

                    EditPageGridCard(
                        item = item,
                        position = idx + 1,
                        totalPages = localPages.size,
                        cache = cache,
                        isCurrent = isCurrent,
                        isSelected = isSelected,
                        isDragging = isDragging,
                        dragState = dragState,
                        dragShadowPx = dragShadowPx,
                        modifier = if (isDragging) Modifier else Modifier.animateItem(),
                        onTap = {
                            if (multiSelect) {
                                selectedIds = if (isSelected) selectedIds - item.id else selectedIds + item.id
                            } else {
                                onJumpToPage(idx)
                                onDismiss()
                            }
                        },
                        onToggleSelect = {
                            if (!multiSelect) multiSelect = true
                            selectedIds = if (isSelected) selectedIds - item.id else selectedIds + item.id
                        },
                        onMoveBack = { if (idx > 0) onMovePage(idx, idx - 1) },
                        onMoveNext = { if (idx < localPages.lastIndex) onMovePage(idx, idx + 1) },
                        onRotateCcw = { onRotatePage(item.id, 270) },
                        onRotateCw = { onRotatePage(item.id, 90) },
                        onDelete = { onDeletePages(setOf(item.id)) }
                    )
                }
            }
        }
    }

    if (showInsertDialog) {
        val insertIdx = (currentPageIndex + 1).coerceIn(0, localPages.size)
        AlertDialog(
            onDismissRequest = { showInsertDialog = false },
            title = { Text(stringResource(R.string.pdf_organize_insert_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = {
                            showInsertDialog = false
                            onInsertPdf(insertIdx)
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.PictureAsPdf, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.pdf_organize_insert_pdf))
                    }
                    OutlinedButton(
                        onClick = {
                            showInsertDialog = false
                            onInsertImages(insertIdx)
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.PhotoLibrary, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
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
private fun EditPageGridCard(
    item: EditPageItem,
    position: Int,
    totalPages: Int,
    cache: PdfThumbnailCache,
    isCurrent: Boolean,
    isSelected: Boolean,
    isDragging: Boolean,
    dragState: EditGridDragState,
    dragShadowPx: Float,
    modifier: Modifier = Modifier,
    onTap: () -> Unit,
    onToggleSelect: () -> Unit,
    onMoveBack: () -> Unit,
    onMoveNext: () -> Unit,
    onRotateCcw: () -> Unit,
    onRotateCw: () -> Unit,
    onDelete: () -> Unit
) {
    val animatedRot by animateFloatAsState(
        targetValue = item.rotationDegrees.toFloat(),
        animationSpec = tween(180),
        label = "edit_grid_rot"
    )

    val bitmap by produceState<Bitmap?>(
        initialValue = cache.getCached(item.sourceFile, item.sourcePageIndex, STUDIO_PAGE_THUMB_WIDTH),
        key1 = item.sourceFilePath,
        key2 = item.sourcePageIndex
    ) {
        if (value == null) {
            if (dragState.draggingId != null) {
                snapshotFlow { dragState.draggingId == null }.first { it }
            }
            value = cache.getCached(item.sourceFile, item.sourcePageIndex, STUDIO_PAGE_THUMB_WIDTH)
                ?: cache.loadThumbnail(
                    file = item.sourceFile,
                    pageIndex = item.sourcePageIndex,
                    isImage = item.isImage,
                    targetWidth = STUDIO_PAGE_THUMB_WIDTH,
                    preferRgb565 = true,
                    throttled = true
                )
        }
    }

    val borderColor = when {
        isDragging || isSelected || isCurrent -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.outlineVariant
    }

    Surface(
        shape = MaterialTheme.shapes.large,
        color = if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.28f) else MaterialTheme.colorScheme.surface,
        border = BorderStroke(if (isDragging || isSelected || isCurrent) 2.dp else 1.dp, borderColor),
        modifier = modifier
            .fillMaxWidth()
            .zIndex(if (isDragging) 2f else 0f)
            .graphicsLayer {
                if (isDragging) {
                    translationX = dragState.dragOffsetX.floatValue
                    translationY = dragState.dragOffsetY.floatValue
                    scaleX = 1.04f
                    scaleY = 1.04f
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
                    .clickable(onClick = onTap),
                contentAlignment = Alignment.Center
            ) {
                val bmp = bitmap
                if (bmp != null && !bmp.isRecycled) {
                    Image(
                        bitmap = remember(bmp) { bmp.asImageBitmap() },
                        contentDescription = stringResource(R.string.pdf_organize_page_label, position),
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(4.dp)
                            .graphicsLayer { rotationZ = animatedRot }
                    )
                } else {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                }

                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.align(Alignment.TopStart).padding(5.dp)
                ) {
                    Text(
                        text = "#$position",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }

                Surface(
                    shape = CircleShape,
                    color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(4.dp)
                        .size(26.dp)
                        .clickable(onClick = onToggleSelect)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (isSelected) Icons.Rounded.CheckCircle else Icons.Rounded.CheckBoxOutlineBlank,
                            contentDescription = stringResource(R.string.pdf_organize_select_page_cd),
                            tint = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }

                if (item.sourceKind != EditPageSourceKind.ORIGINAL_PDF) {
                    val badge = if (item.isImage) {
                        stringResource(R.string.pdf_organize_img_badge)
                    } else {
                        stringResource(R.string.pdf_organize_ext_badge, item.sourcePageIndex + 1)
                    }
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.9f),
                        modifier = Modifier.align(Alignment.BottomStart).padding(5.dp)
                    ) {
                        Text(
                            text = badge,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                        )
                    }
                }
            }

            Spacer(Modifier.height(4.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onMoveBack, enabled = position > 1, modifier = Modifier.size(28.dp)) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.action_move_up), Modifier.size(15.dp))
                }
                IconButton(onClick = onMoveNext, enabled = position < totalPages, modifier = Modifier.size(28.dp)) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowForward, stringResource(R.string.action_move_down), Modifier.size(15.dp))
                }
                IconButton(onClick = onRotateCcw, modifier = Modifier.size(28.dp)) {
                    Icon(Icons.Rounded.Rotate90DegreesCcw, stringResource(R.string.pdf_organize_rotate_ccw_cd), Modifier.size(15.dp))
                }
                IconButton(onClick = onRotateCw, modifier = Modifier.size(28.dp)) {
                    Icon(Icons.Rounded.Rotate90DegreesCw, stringResource(R.string.action_rotate), Modifier.size(15.dp))
                }
                IconButton(onClick = onDelete, modifier = Modifier.size(28.dp)) {
                    Icon(
                        Icons.Rounded.DeleteOutline,
                        stringResource(R.string.action_remove),
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(15.dp)
                    )
                }
            }
        }
    }
}

// endregion

// region 2. Bilingual Text Box Dialog

@Composable
internal fun EditTextBoxDialog(
    initialText: String,
    initialColorArgb: Int,
    initialFontSizeSp: Float,
    onDismiss: () -> Unit,
    onConfirm: (text: String, colorArgb: Int, fontSizeSp: Float) -> Unit
) {
    var text by remember { mutableStateOf(initialText) }
    var colorArgb by remember { mutableIntStateOf(initialColorArgb) }
    var fontSizeSp by remember { mutableFloatStateOf(initialFontSizeSp) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.pdf_edit_text_dialog_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text(stringResource(R.string.pdf_edit_text_placeholder)) },
                    minLines = 2,
                    maxLines = 5,
                    modifier = Modifier.fillMaxWidth()
                )

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    EditInkColors.forEach { argb ->
                        ColorDot(
                            colorArgb = argb,
                            selected = colorArgb == argb,
                            onClick = { colorArgb = argb }
                        )
                    }
                }

                Column {
                    Text(
                        text = stringResource(R.string.pdf_edit_font_size_value, fontSizeSp.roundToInt()),
                        style = MaterialTheme.typography.labelMedium
                    )
                    Slider(
                        value = fontSizeSp,
                        onValueChange = { fontSizeSp = it },
                        valueRange = 10f..36f
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(text, colorArgb, fontSizeSp) },
                enabled = text.isNotBlank()
            ) {
                Text(stringResource(R.string.pdf_scan_apply))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}

// endregion

// region 3. Signature & Bilingual Stamps Sheet

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun EditSignAndStampSheet(
    savedSignatures: List<File>,
    onDismiss: () -> Unit,
    onAddDrawnSignature: (Bitmap) -> Unit,
    onPickSignatureImage: () -> Unit,
    onSelectSavedSignature: (File) -> Unit,
    onDeleteSavedSignature: (File) -> Unit,
    onSelectStamp: (BilingualStampPreset) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var selectedTab by remember { mutableIntStateOf(0) }

    val strokes = remember { mutableStateListOf<List<Offset>>() }
    var activeStroke by remember { mutableStateOf<List<Offset>>(emptyList()) }
    var padSize by remember { mutableStateOf(IntSize(1, 1)) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.background
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            TabRow(selectedTabIndex = selectedTab) {
                Tab(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    text = { Text(stringResource(R.string.pdf_edit_tab_signature)) }
                )
                Tab(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    text = { Text(stringResource(R.string.pdf_edit_tab_stamps)) }
                )
            }

            if (selectedTab == 0) {
                if (savedSignatures.isNotEmpty()) {
                    Text(
                        text = stringResource(R.string.pdf_edit_saved_signatures),
                        style = MaterialTheme.typography.labelLarge
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(savedSignatures, key = { it.absolutePath }) { sigFile ->
                            val bmp by produceState<Bitmap?>(null, sigFile.absolutePath) {
                                value = withContext(Dispatchers.IO) {
                                    runCatching { BitmapFactory.decodeFile(sigFile.absolutePath) }.getOrNull()
                                }
                            }
                            Surface(
                                shape = MaterialTheme.shapes.medium,
                                color = Color.White,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                modifier = Modifier
                                    .width(120.dp)
                                    .height(62.dp)
                                    .clickable {
                                        onSelectSavedSignature(sigFile)
                                        onDismiss()
                                    }
                            ) {
                                Box(Modifier.fillMaxSize()) {
                                    bmp?.takeIf { !it.isRecycled }?.let { b ->
                                        Image(
                                            bitmap = remember(b) { b.asImageBitmap() },
                                            contentDescription = null,
                                            contentScale = ContentScale.Fit,
                                            modifier = Modifier.fillMaxSize().padding(6.dp)
                                        )
                                    }
                                    IconButton(
                                        onClick = { onDeleteSavedSignature(sigFile) },
                                        modifier = Modifier.align(Alignment.TopEnd).size(24.dp)
                                    ) {
                                        Icon(
                                            Icons.Rounded.Close,
                                            contentDescription = stringResource(R.string.action_remove),
                                            tint = MaterialTheme.colorScheme.error,
                                            modifier = Modifier.size(14.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.pdf_sign_draw_label),
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(
                        onClick = {
                            strokes.clear()
                            activeStroke = emptyList()
                        }
                    ) {
                        Text(stringResource(R.string.action_clear))
                    }
                }

                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = Color.White,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(150.dp)
                ) {
                    Canvas(
                        modifier = Modifier
                            .fillMaxSize()
                            .onSizeChanged { padSize = it }
                            .pointerInput(Unit) {
                                detectDragGestures(
                                    onDragStart = { offset -> activeStroke = listOf(offset) },
                                    onDrag = { change, _ ->
                                        change.consume()
                                        activeStroke = activeStroke + change.position
                                    },
                                    onDragEnd = {
                                        if (activeStroke.size >= 2) strokes += activeStroke
                                        activeStroke = emptyList()
                                    },
                                    onDragCancel = { activeStroke = emptyList() }
                                )
                            }
                    ) {
                        (strokes + listOf(activeStroke)).forEach { pts ->
                            if (pts.size >= 2) {
                                val path = Path().apply {
                                    moveTo(pts.first().x, pts.first().y)
                                    for (i in 1 until pts.size) lineTo(pts[i].x, pts[i].y)
                                }
                                drawPath(
                                    path = path,
                                    color = Color(0xFF1A2433),
                                    style = Stroke(width = 6f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                                )
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            onDismiss()
                            onPickSignatureImage()
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(stringResource(R.string.pdf_sign_pick_image), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Button(
                        onClick = {
                            val bmp = renderEditSignatureStrokes(strokes.toList(), padSize)
                            onAddDrawnSignature(bmp)
                            onDismiss()
                        },
                        enabled = strokes.isNotEmpty(),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(stringResource(R.string.pdf_edit_place_signature))
                    }
                }
            } else {
                // Quick Bilingual Stamps
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    BilingualStampPreset.entries.forEach { preset ->
                        val tint = Color(preset.defaultColorArgb)
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = tint.copy(alpha = 0.08f),
                            border = BorderStroke(1.5.dp, tint),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onSelectStamp(preset)
                                    onDismiss()
                                }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = preset.labelEn,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = tint
                                )
                                Text(
                                    text = preset.labelAr,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = tint,
                                    textAlign = TextAlign.End
                                )
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
        }
    }
}

private fun renderEditSignatureStrokes(strokes: List<List<Offset>>, padSize: IntSize): Bitmap {
    val w = padSize.width.coerceAtLeast(600)
    val h = padSize.height.coerceAtLeast(240)
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val canvas = AndroidCanvas(bmp)
    canvas.drawColor(AndroidColor.TRANSPARENT)
    val paint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
        color = AndroidColor.rgb(26, 36, 51)
        style = AndroidPaint.Style.STROKE
        strokeWidth = (w / 95f).coerceIn(5f, 12f)
        strokeCap = AndroidPaint.Cap.ROUND
        strokeJoin = AndroidPaint.Join.ROUND
    }
    strokes.forEach { pts ->
        if (pts.size >= 2) {
            val path = AndroidPath().apply {
                moveTo(pts.first().x, pts.first().y)
                for (i in 1 until pts.size) lineTo(pts[i].x, pts[i].y)
            }
            canvas.drawPath(path, paint)
        }
    }
    return bmp
}

// endregion

// region 4. Layout Sheet (Watermark, Page Numbers, Metadata)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun EditLayoutSheet(
    watermark: EditWatermarkConfig,
    pageNumbers: EditPageNumberConfig,
    metadata: EditMetadataConfig,
    pageCount: Int = 1,
    onDismiss: () -> Unit,
    onApplyWatermark: (EditWatermarkConfig) -> Unit,
    onApplyPageNumbers: (EditPageNumberConfig) -> Unit,
    onApplyMetadata: (EditMetadataConfig) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var tabIndex by remember { mutableIntStateOf(0) }

    var wmEnabled by remember(watermark) { mutableStateOf(watermark.enabled) }
    var wmText by remember(watermark) { mutableStateOf(watermark.text) }
    var wmOpacity by remember(watermark) { mutableFloatStateOf(watermark.opacity) }
    var wmAngle by remember(watermark) { mutableFloatStateOf(watermark.rotationDegrees) }
    var wmFontSize by remember(watermark) { mutableFloatStateOf(watermark.fontSizeSp) }
    var wmColor by remember(watermark) { mutableIntStateOf(watermark.colorArgb) }
    var wmPosition by remember(watermark) { mutableStateOf(watermark.position) }

    var pnEnabled by remember(pageNumbers) { mutableStateOf(pageNumbers.enabled) }
    var pnPosition by remember(pageNumbers) { mutableStateOf(pageNumbers.position) }
    var pnFormat by remember(pageNumbers) { mutableStateOf(pageNumbers.format) }
    var pnStartFromPageText by remember(pageNumbers) { mutableStateOf(pageNumbers.startFromPage.toString()) }
    var pnStartText by remember(pageNumbers) { mutableStateOf(pageNumbers.startNumber.toString()) }
    var pnFontSize by remember(pageNumbers) { mutableFloatStateOf(pageNumbers.fontSize) }

    var metaTitle by remember(metadata) { mutableStateOf(metadata.title) }
    var metaAuthor by remember(metadata) { mutableStateOf(metadata.author) }
    var metaSubject by remember(metadata) { mutableStateOf(metadata.subject) }
    var metaKeywords by remember(metadata) { mutableStateOf(metadata.keywords) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.background
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 16.dp)
        ) {
            TabRow(selectedTabIndex = tabIndex) {
                Tab(
                    selected = tabIndex == 0,
                    onClick = { tabIndex = 0 },
                    text = { Text(stringResource(R.string.pdf_edit_layout_watermark), maxLines = 1, overflow = TextOverflow.Ellipsis) }
                )
                Tab(
                    selected = tabIndex == 1,
                    onClick = { tabIndex = 1 },
                    text = { Text(stringResource(R.string.pdf_edit_layout_numbers), maxLines = 1, overflow = TextOverflow.Ellipsis) }
                )
                Tab(
                    selected = tabIndex == 2,
                    onClick = { tabIndex = 2 },
                    text = { Text(stringResource(R.string.pdf_edit_layout_metadata), maxLines = 1, overflow = TextOverflow.Ellipsis) }
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                when (tabIndex) {
                    0 -> {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = stringResource(R.string.pdf_edit_watermark_enable),
                                style = MaterialTheme.typography.titleSmall,
                                modifier = Modifier.weight(1f)
                            )
                            Switch(checked = wmEnabled, onCheckedChange = { wmEnabled = it })
                        }
                        if (wmEnabled) {
                            OutlinedTextField(
                                value = wmText,
                                onValueChange = { wmText = it },
                                label = { Text(stringResource(R.string.pdf_watermark_text_label)) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                EditInkColors.forEach { argb ->
                                    ColorDot(colorArgb = argb, selected = wmColor == argb, onClick = { wmColor = argb })
                                }
                            }
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf(
                                    WatermarkPosition.CENTER to R.string.pdf_watermark_pos_center,
                                    WatermarkPosition.TILED to R.string.pdf_watermark_pos_tiled,
                                    WatermarkPosition.BOTTOM_END to R.string.pdf_watermark_pos_corner
                                ).forEach { (pos, labelRes) ->
                                    FilterChip(
                                        selected = wmPosition == pos,
                                        onClick = { wmPosition = pos },
                                        label = { Text(stringResource(labelRes)) }
                                    )
                                }
                            }
                            Text(stringResource(R.string.pdf_watermark_opacity, (wmOpacity * 100).roundToInt()), style = MaterialTheme.typography.labelMedium)
                            Slider(value = wmOpacity, onValueChange = { wmOpacity = it }, valueRange = 0.08f..0.75f)
                            Text(stringResource(R.string.pdf_edit_watermark_angle, wmAngle.roundToInt()), style = MaterialTheme.typography.labelMedium)
                            Slider(value = wmAngle, onValueChange = { wmAngle = it }, valueRange = -60f..60f)
                            Text(stringResource(R.string.pdf_edit_font_size_value, wmFontSize.roundToInt()), style = MaterialTheme.typography.labelMedium)
                            Slider(value = wmFontSize, onValueChange = { wmFontSize = it }, valueRange = 20f..80f)
                        }
                        Button(
                            onClick = {
                                onApplyWatermark(
                                    EditWatermarkConfig(
                                        enabled = wmEnabled,
                                        text = wmText.trim(),
                                        opacity = wmOpacity,
                                        rotationDegrees = wmAngle,
                                        fontSizeSp = wmFontSize,
                                        colorArgb = wmColor,
                                        position = wmPosition
                                    )
                                )
                                onDismiss()
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(stringResource(R.string.pdf_scan_apply))
                        }
                    }

                    1 -> {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = stringResource(R.string.pdf_edit_numbers_enable),
                                style = MaterialTheme.typography.titleSmall,
                                modifier = Modifier.weight(1f)
                            )
                            Switch(checked = pnEnabled, onCheckedChange = { pnEnabled = it })
                        }
                        if (pnEnabled) {
                            Text(stringResource(R.string.pdf_numbers_position), style = MaterialTheme.typography.labelMedium)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf(
                                    PageNumberPosition.BOTTOM_CENTER to R.string.pdf_numbers_bottom_center,
                                    PageNumberPosition.BOTTOM_END to R.string.pdf_numbers_bottom_end,
                                    PageNumberPosition.TOP_END to R.string.pdf_numbers_top_end
                                ).forEach { (pos, labelRes) ->
                                    FilterChip(
                                        selected = pnPosition == pos,
                                        onClick = { pnPosition = pos },
                                        label = { Text(stringResource(labelRes)) }
                                    )
                                }
                            }
                            Text(stringResource(R.string.pdf_numbers_format), style = MaterialTheme.typography.labelMedium)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf(
                                    PageNumberFormat.NUMBER_ONLY to "1",
                                    PageNumberFormat.NUMBER_OF_TOTAL to "1 / N",
                                    PageNumberFormat.PAGE_X_OF_Y to "Page 1 of N"
                                ).forEach { (fmt, label) ->
                                    FilterChip(
                                        selected = pnFormat == fmt,
                                        onClick = { pnFormat = fmt },
                                        label = { Text(label) }
                                    )
                                }
                            }
                            val maxStartPage = pageCount.coerceAtLeast(1)
                            OutlinedTextField(
                                value = pnStartFromPageText,
                                onValueChange = { pnStartFromPageText = it.filter(Char::isDigit).take(4) },
                                label = { Text(stringResource(R.string.pdf_numbers_start_from_page, maxStartPage)) },
                                supportingText = { Text(stringResource(R.string.pdf_numbers_start_from_page_hint)) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = pnStartText,
                                onValueChange = { pnStartText = it.filter(Char::isDigit).take(4) },
                                label = { Text(stringResource(R.string.pdf_numbers_start)) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Text(stringResource(R.string.pdf_edit_font_size_value, pnFontSize.roundToInt()), style = MaterialTheme.typography.labelMedium)
                            Slider(value = pnFontSize, onValueChange = { pnFontSize = it }, valueRange = 8f..20f)
                        }
                        Button(
                            onClick = {
                                val maxStartPage = pageCount.coerceAtLeast(1)
                                val parsedStartFrom = pnStartFromPageText.toIntOrNull()?.coerceIn(1, maxStartPage) ?: 1
                                onApplyPageNumbers(
                                    EditPageNumberConfig(
                                        enabled = pnEnabled,
                                        position = pnPosition,
                                        format = pnFormat,
                                        startFromPage = parsedStartFrom,
                                        startNumber = pnStartText.toIntOrNull()?.coerceAtLeast(1) ?: 1,
                                        fontSize = pnFontSize
                                    )
                                )
                                onDismiss()
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(stringResource(R.string.pdf_scan_apply))
                        }
                    }

                    else -> {
                        OutlinedTextField(
                            value = metaTitle,
                            onValueChange = { metaTitle = it },
                            label = { Text(stringResource(R.string.pdf_edit_meta_title)) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = metaAuthor,
                            onValueChange = { metaAuthor = it },
                            label = { Text(stringResource(R.string.pdf_edit_meta_author)) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = metaSubject,
                            onValueChange = { metaSubject = it },
                            label = { Text(stringResource(R.string.pdf_edit_meta_subject)) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = metaKeywords,
                            onValueChange = { metaKeywords = it },
                            label = { Text(stringResource(R.string.pdf_edit_meta_keywords)) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Button(
                            onClick = {
                                onApplyMetadata(
                                    EditMetadataConfig(
                                        title = metaTitle.trim(),
                                        author = metaAuthor.trim(),
                                        subject = metaSubject.trim(),
                                        keywords = metaKeywords.trim()
                                    )
                                )
                                onDismiss()
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(stringResource(R.string.pdf_scan_apply))
                        }
                    }
                }
            }
        }
    }
}

// endregion

// region 5. Summary & Save Sheet

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun EditSaveSummarySheet(
    session: PdfEditSessionState,
    sourceSizeBytes: Long,
    exportOptions: EditExportOptions,
    onUpdateOptions: ((EditExportOptions) -> EditExportOptions) -> Unit,
    onDismiss: () -> Unit,
    onSave: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val summary = remember(session) { session.changeSummary() }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.background
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = stringResource(R.string.pdf_edit_save_sheet_title),
                style = MaterialTheme.typography.titleLarge
            )

            // Active Changes Summary Card
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = stringResource(R.string.pdf_edit_summary_pages, summary.pageCount),
                        style = MaterialTheme.typography.bodyMedium
                    )
                    if (summary.totalAnnotations > 0) {
                        Text(
                            text = stringResource(R.string.pdf_edit_summary_annotations, summary.totalAnnotations),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (summary.rotatedPageCount > 0) {
                        Text(
                            text = stringResource(R.string.pdf_edit_summary_rotated, summary.rotatedPageCount),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    val extras = buildList {
                        if (summary.watermarkActive) add(stringResource(R.string.pdf_edit_layout_watermark))
                        if (summary.pageNumbersActive) add(stringResource(R.string.pdf_edit_layout_numbers))
                        if (summary.metadataModified) add(stringResource(R.string.pdf_edit_layout_metadata))
                    }
                    if (extras.isNotEmpty()) {
                        Text(
                            text = extras.joinToString(" • "),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    if (sourceSizeBytes > 0L) {
                        Text(
                            text = stringResource(R.string.pdf_edit_source_size, WorkWorkspace.formatBytes(sourceSizeBytes)),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            OutlinedTextField(
                value = exportOptions.outputFileName,
                onValueChange = { next -> onUpdateOptions { it.copy(outputFileName = next) } },
                label = { Text(stringResource(R.string.pdf_edit_output_filename)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Text(
                text = stringResource(R.string.pdf_edit_compression_label),
                style = MaterialTheme.typography.labelLarge
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(
                    EditCompressionLevel.NONE to R.string.pdf_edit_comp_none,
                    EditCompressionLevel.LIGHT to R.string.pdf_compress_light,
                    EditCompressionLevel.MEDIUM to R.string.pdf_compress_balanced,
                    EditCompressionLevel.STRONG to R.string.pdf_compress_high
                ).forEach { (level, labelRes) ->
                    FilterChip(
                        selected = exportOptions.compression == level,
                        onClick = { onUpdateOptions { it.copy(compression = level) } },
                        label = { Text(stringResource(labelRes)) }
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.pdf_edit_protect_toggle),
                        style = MaterialTheme.typography.titleSmall
                    )
                    Text(
                        text = stringResource(R.string.pdf_edit_protect_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = exportOptions.protectWithPassword,
                    onCheckedChange = { enabled ->
                        onUpdateOptions { it.copy(protectWithPassword = enabled) }
                    }
                )
            }

            if (exportOptions.protectWithPassword) {
                OutlinedTextField(
                    value = exportOptions.userPassword,
                    onValueChange = { pwd -> onUpdateOptions { it.copy(userPassword = pwd) } },
                    label = { Text(stringResource(R.string.pdf_password_label)) },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth()
                )
            }

            Button(
                onClick = {
                    onDismiss()
                    onSave()
                },
                enabled = !exportOptions.protectWithPassword || exportOptions.userPassword.isNotBlank(),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Rounded.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.pdf_edit_save_pdf_cta))
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

// endregion

@Composable
internal fun ColorDot(
    colorArgb: Int,
    selected: Boolean,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(28.dp)
            .clip(CircleShape)
            .background(Color(colorArgb))
            .border(
                width = if (selected) 2.5.dp else 1.dp,
                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                shape = CircleShape
            )
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        if (selected) {
            Icon(
                imageVector = Icons.Rounded.Check,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}
