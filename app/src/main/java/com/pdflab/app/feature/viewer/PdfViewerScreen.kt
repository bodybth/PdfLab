package com.pdflab.app.feature.viewer

import android.graphics.Bitmap
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.CallSplit
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Compress
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Draw
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FitScreen
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Reorder
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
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
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.pdflab.app.R
import com.pdflab.app.core.AppContainer
import com.pdflab.app.core.FileExportHelper
import com.pdflab.app.core.PdfViewerTarget
import com.pdflab.app.engine.pdf.PdfErrorKind
import com.pdflab.app.engine.pdf.PdfThumbnailCache
import com.pdflab.app.feature.catalog.ToolIds
import com.pdflab.app.ui.components.CalmCard
import com.pdflab.app.ui.theme.PdfLabSpacing
import kotlinx.coroutines.launch
import java.io.File
import kotlin.math.roundToInt

private data class QuickHandoffAction(
    val toolId: String,
    val labelRes: Int,
    val icon: ImageVector
)

private val QuickHandoffTools = listOf(
    QuickHandoffAction(ToolIds.PDF_EDIT, R.string.viewer_handoff_edit, Icons.Rounded.EditNote),
    QuickHandoffAction(ToolIds.PDF_ORGANIZE, R.string.viewer_handoff_organize, Icons.Rounded.Reorder),
    QuickHandoffAction(ToolIds.PDF_COMPRESS, R.string.viewer_handoff_compress, Icons.Rounded.Compress),
    QuickHandoffAction(ToolIds.PDF_SIGN, R.string.viewer_handoff_sign, Icons.Rounded.Draw),
    QuickHandoffAction(ToolIds.PDF_SPLIT, R.string.viewer_handoff_split, Icons.AutoMirrored.Rounded.CallSplit),
    QuickHandoffAction(ToolIds.PDF_EXTRACT_TEXT, R.string.viewer_handoff_extract_text, Icons.Rounded.TextFields)
)

/**
 * Calm soft-dark inverted color filter for Night Reading Mode
 * (maps white paper to soft charcoal #181D1B and dark ink to warm off-white #E6EAE7).
 */
private val NightReadingColorFilter = ColorFilter.colorMatrix(
    ColorMatrix(
        floatArrayOf(
            -0.84f, 0f, 0f, 0f, 236f,
            0f, -0.84f, 0f, 0f, 240f,
            0f, 0f, -0.84f, 0f, 237f,
            0f, 0f, 0f, 1f, 0f
        )
    )
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PdfViewerScreen(
    target: PdfViewerTarget,
    container: AppContainer,
    onBack: () -> Unit,
    onHandoffToTool: (toolId: String) -> Unit
) {
    val context = LocalContext.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val vm: PdfViewerViewModel = viewModel(
        key = "pdf_viewer_${target.requestId}",
        factory = PdfViewerViewModel.factory(container, target)
    )
    val state by vm.uiState.collectAsStateWithLifecycle()

    // Keep Screen On toggle bound safely to the active View lifecycle
    DisposableEffect(state.keepScreenOn) {
        view.keepScreenOn = state.keepScreenOn
        onDispose {
            view.keepScreenOn = false
        }
    }

    val listState = rememberLazyListState()
    var zoomScale by remember { mutableFloatStateOf(1f) }
    var panOffset by remember { mutableStateOf(Offset.Zero) }

    // Restore last-read page once document loads
    LaunchedEffect(state.initialRestorePage) {
        val restore = state.initialRestorePage ?: return@LaunchedEffect
        if (restore > 0 && restore < state.pageCount) {
            listState.scrollToItem(restore)
        }
        vm.onInitialRestoreConsumed()
    }

    // Respond to scrubber / search jumps
    LaunchedEffect(state.jumpRequestId) {
        if (state.jumpRequestId > 0L && state.jumpTargetPage in 0 until state.pageCount) {
            listState.scrollToItem(state.jumpTargetPage)
        }
    }

    // Track currently visible page and persist last-read position
    val visiblePage by remember {
        derivedStateOf { listState.firstVisibleItemIndex }
    }
    LaunchedEffect(visiblePage, state.pageCount) {
        if (state.pageCount > 0) {
            vm.onVisiblePageChanged(visiblePage)
        }
    }

    val matchedPageSet = remember(state.searchMatches) {
        state.searchMatches.map { it.pageIndex }.toSet()
    }

    Scaffold(
        containerColor = if (state.nightMode) Color(0xFF111514) else MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            Column {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background
                    ),
                    title = {
                        Text(
                            text = state.displayName.ifBlank { stringResource(R.string.viewer_title_fallback) },
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = stringResource(R.string.back_cd)
                            )
                        }
                    },
                    actions = {
                        if (state.localFile != null && state.errorMessage == null) {
                            IconButton(onClick = vm::toggleSearchBar) {
                                Icon(
                                    imageVector = Icons.Rounded.Search,
                                    contentDescription = stringResource(R.string.viewer_search_cd),
                                    tint = if (state.searchOpen) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                )
                            }
                            IconButton(onClick = vm::toggleNightMode) {
                                Icon(
                                    imageVector = if (state.nightMode) Icons.Rounded.LightMode else Icons.Rounded.DarkMode,
                                    contentDescription = stringResource(R.string.viewer_night_mode_cd),
                                    tint = if (state.nightMode) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                )
                            }
                            IconButton(onClick = vm::toggleKeepScreenOn) {
                                Icon(
                                    imageVector = Icons.Rounded.WbSunny,
                                    contentDescription = stringResource(R.string.viewer_keep_screen_on_cd),
                                    tint = if (state.keepScreenOn) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                )
                            }
                            IconButton(
                                onClick = {
                                    state.localFile?.let { file ->
                                        if (!FileExportHelper.openFile(context, file, "application/pdf")) {
                                            scope.launch {
                                                snackbarHostState.showSnackbar(
                                                    context.getString(R.string.status_no_app_to_open)
                                                )
                                            }
                                        }
                                    }
                                }
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                                    contentDescription = stringResource(R.string.action_open_external),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(
                                onClick = {
                                    state.localFile?.let { file ->
                                        FileExportHelper.shareFile(context, file, "application/pdf")
                                    }
                                }
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Share,
                                    contentDescription = stringResource(R.string.action_share),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                )

                // Offline EN + AR Search bar
                AnimatedVisibility(visible = state.searchOpen) {
                    ViewerSearchBar(
                        query = state.searchQuery,
                        isIndexing = state.isIndexingText,
                        matchPagesCount = state.searchMatches.size,
                        totalOccurrences = state.totalOccurrences,
                        activeIndex = state.activeMatchIndex,
                        activeSnippet = state.activeMatch?.snippet,
                        onQueryChange = vm::onSearchQueryChange,
                        onPrevious = vm::previousSearchMatch,
                        onNext = vm::nextSearchMatch,
                        onClose = vm::toggleSearchBar
                    )
                }
            }
        },
        bottomBar = {
            if (!state.isLoading && state.errorMessage == null && state.pageCount > 0) {
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        // Fast page-jump scrubber + current / total indicator + Fit-to-Width zoom reset
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = stringResource(
                                    R.string.viewer_page_counter,
                                    state.currentPage + 1,
                                    state.pageCount
                                ),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            if (state.pageCount > 1) {
                                Spacer(modifier = Modifier.width(12.dp))
                                Slider(
                                    value = state.currentPage.toFloat(),
                                    onValueChange = { vm.jumpToPage(it.roundToInt()) },
                                    valueRange = 0f..(state.pageCount - 1).toFloat(),
                                    modifier = Modifier.weight(1f)
                                )
                            } else {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                            if (zoomScale > 1.02f) {
                                Spacer(modifier = Modifier.width(6.dp))
                                IconButton(
                                    onClick = {
                                        zoomScale = 1f
                                        panOffset = Offset.Zero
                                    },
                                    modifier = Modifier.size(34.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.FitScreen,
                                        contentDescription = stringResource(R.string.viewer_fit_to_width),
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }

                        // Quick Tool Handoff Bar
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(QuickHandoffTools, key = { it.toolId }) { action ->
                                AssistChip(
                                    onClick = {
                                        val uri = vm.handoffUri(context)
                                        if (uri != null) {
                                            container.stagePendingToolInput(action.toolId, listOf(uri))
                                            onHandoffToTool(action.toolId)
                                        }
                                    },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = action.icon,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    },
                                    label = { Text(stringResource(action.labelRes)) }
                                )
                            }
                        }
                    }
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            when {
                state.isLoading -> {
                    Column(
                        modifier = Modifier.align(Alignment.Center),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        CircularProgressIndicator()
                        Text(
                            text = stringResource(R.string.viewer_loading),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                state.errorMessage != null -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(PdfLabSpacing.ScreenHorizontal),
                        contentAlignment = Alignment.Center
                    ) {
                        CalmCard {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Rounded.ErrorOutline,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(26.dp)
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Text(
                                    text = state.errorMessage!!,
                                    style = MaterialTheme.typography.bodyLarge
                                )
                            }
                            if (state.errorKind == PdfErrorKind.ENCRYPTED) {
                                Spacer(modifier = Modifier.height(16.dp))
                                Button(
                                    onClick = {
                                        val uri = vm.handoffUri(context)
                                        if (uri != null) {
                                            container.stagePendingToolInput(ToolIds.PDF_UNLOCK, listOf(uri))
                                            onHandoffToTool(ToolIds.PDF_UNLOCK)
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Icon(Icons.Rounded.LockOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(stringResource(R.string.viewer_unlock_shortcut))
                                }
                            }
                        }
                    }
                }

                state.localFile != null && state.pageCount > 0 -> {
                    val pdfFile = state.localFile!!
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            // Double-tap zoom (1x <-> 2.25x)
                            .pointerInput(Unit) {
                                detectTapGestures(
                                    onDoubleTap = {
                                        if (zoomScale > 1.15f) {
                                            zoomScale = 1f
                                            panOffset = Offset.Zero
                                        } else {
                                            zoomScale = 2.25f
                                        }
                                    }
                                )
                            }
                            // Pinch-to-zoom (multi-touch) + horizontal/vertical pan when zoomed without blocking 1x vertical scroll
                            .pointerInput(Unit) {
                                awaitEachGesture {
                                    awaitFirstDown(requireUnconsumed = false)
                                    do {
                                        val event = awaitPointerEvent()
                                        val pressedCount = event.changes.count { it.pressed }
                                        if (pressedCount >= 2) {
                                            val z = event.calculateZoom()
                                            val p = event.calculatePan()
                                            val nextScale = (zoomScale * z).coerceIn(1f, 3.5f)
                                            zoomScale = nextScale
                                            panOffset = if (nextScale <= 1.02f) {
                                                Offset.Zero
                                            } else {
                                                val maxPanX = size.width * (nextScale - 1f) / 2f
                                                val maxPanY = size.height * (nextScale - 1f) / 2f
                                                Offset(
                                                    x = (panOffset.x + p.x).coerceIn(-maxPanX, maxPanX),
                                                    y = (panOffset.y + p.y).coerceIn(-maxPanY, maxPanY)
                                                )
                                            }
                                            event.changes.forEach { it.consume() }
                                        } else if (zoomScale > 1.05f && pressedCount == 1) {
                                            val p = event.calculatePan()
                                            val maxPanX = size.width * (zoomScale - 1f) / 2f
                                            val maxPanY = size.height * (zoomScale - 1f) / 2f
                                            panOffset = Offset(
                                                x = (panOffset.x + p.x).coerceIn(-maxPanX, maxPanX),
                                                y = (panOffset.y + p.y).coerceIn(-maxPanY, maxPanY)
                                            )
                                        }
                                    } while (event.changes.any { it.pressed })
                                }
                            }
                    ) {
                        LazyColumn(
                            state = listState,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 14.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    scaleX = zoomScale
                                    scaleY = zoomScale
                                    translationX = panOffset.x
                                    translationY = panOffset.y
                                }
                        ) {
                            items(state.pageCount, key = { it }) { pageIdx ->
                                ViewerPdfPageItem(
                                    file = pdfFile,
                                    pageIndex = pageIdx,
                                    totalPages = state.pageCount,
                                    cache = vm.pageCache,
                                    nightMode = state.nightMode,
                                    hasSearchMatch = pageIdx in matchedPageSet,
                                    isActiveMatchPage = state.activeMatch?.pageIndex == pageIdx
                                )
                            }
                        }

                        // One-tap Fit-to-Width / Reset Zoom pill when zoomed in
                        if (zoomScale > 1.05f) {
                            Surface(
                                shape = MaterialTheme.shapes.medium,
                                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(12.dp)
                            ) {
                                TextButton(
                                    onClick = {
                                        zoomScale = 1f
                                        panOffset = Offset.Zero
                                    },
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.FitScreen,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = "${String.format(java.util.Locale.US, "%.1f", zoomScale)}× • ${stringResource(R.string.viewer_fit_to_width)}",
                                        style = MaterialTheme.typography.labelMedium
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ViewerPdfPageItem(
    file: File,
    pageIndex: Int,
    totalPages: Int,
    cache: PdfThumbnailCache,
    nightMode: Boolean,
    hasSearchMatch: Boolean,
    isActiveMatchPage: Boolean
) {
    val bitmap by produceState<Bitmap?>(
        initialValue = cache.getCached(file, pageIndex, targetWidth = 1080),
        key1 = file.absolutePath,
        key2 = pageIndex
    ) {
        if (value == null) {
            value = cache.loadThumbnail(
                file = file,
                pageIndex = pageIndex,
                isImage = false,
                targetWidth = 1080
            )
        }
    }

    val borderColor = when {
        isActiveMatchPage -> MaterialTheme.colorScheme.primary
        hasSearchMatch -> MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
        else -> MaterialTheme.colorScheme.outlineVariant
    }

    Surface(
        shape = MaterialTheme.shapes.medium,
        color = if (nightMode) Color(0xFF181D1B) else Color.White,
        border = BorderStroke(if (isActiveMatchPage) 2.dp else 1.dp, borderColor),
        modifier = Modifier.fillMaxWidth()
    ) {
        Box(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.Center
        ) {
            val bmp = bitmap
            if (bmp != null && !bmp.isRecycled) {
                val aspect = bmp.width.toFloat() / bmp.height.coerceAtLeast(1).toFloat()
                Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = stringResource(R.string.viewer_page_counter, pageIndex + 1, totalPages),
                    contentScale = ContentScale.FillWidth,
                    colorFilter = if (nightMode) NightReadingColorFilter else null,
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(aspect.coerceIn(0.45f, 2.2f))
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(0.707f),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(26.dp), strokeWidth = 2.dp)
                }
            }

            Surface(
                shape = MaterialTheme.shapes.small,
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.86f),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(8.dp)
            ) {
                Text(
                    text = "${pageIndex + 1} / $totalPages",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                )
            }
        }
    }
}

@Composable
private fun ViewerSearchBar(
    query: String,
    isIndexing: Boolean,
    matchPagesCount: Int,
    totalOccurrences: Int,
    activeIndex: Int,
    activeSnippet: String?,
    onQueryChange: (String) -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onClose: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .clip(MaterialTheme.shapes.medium)
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Rounded.Search,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Box(
                    modifier = Modifier.weight(1f),
                    contentAlignment = Alignment.CenterStart
                ) {
                    if (query.isEmpty()) {
                        Text(
                            text = stringResource(R.string.viewer_search_hint),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    BasicTextField(
                        value = query,
                        onValueChange = onQueryChange,
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(
                            color = MaterialTheme.colorScheme.onSurface
                        ),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                if (isIndexing) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(modifier = Modifier.width(8.dp))
                } else if (query.isNotBlank()) {
                    Text(
                        text = if (matchPagesCount > 0) {
                            "${activeIndex + 1}/$matchPagesCount ($totalOccurrences)"
                        } else {
                            stringResource(R.string.viewer_search_no_matches)
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                IconButton(
                    onClick = onPrevious,
                    enabled = matchPagesCount > 0,
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.KeyboardArrowUp,
                        contentDescription = stringResource(R.string.viewer_search_prev_cd),
                        modifier = Modifier.size(18.dp)
                    )
                }
                IconButton(
                    onClick = onNext,
                    enabled = matchPagesCount > 0,
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.KeyboardArrowDown,
                        contentDescription = stringResource(R.string.viewer_search_next_cd),
                        modifier = Modifier.size(18.dp)
                    )
                }
                IconButton(
                    onClick = onClose,
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.clear_search_cd),
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            if (!activeSnippet.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "…$activeSnippet…",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
