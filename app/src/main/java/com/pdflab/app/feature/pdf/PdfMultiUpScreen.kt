package com.pdflab.app.feature.pdf

import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.pdflab.app.R
import com.pdflab.app.core.AppContainer
import com.pdflab.app.core.FileExportHelper
import com.pdflab.app.core.LongJobResult
import com.pdflab.app.engine.pdf.MultiUpGrid
import com.pdflab.app.engine.pdf.MultiUpOptions
import com.pdflab.app.engine.pdf.MultiUpSource
import com.pdflab.app.engine.pdf.PdfMultiUpEngine
import com.pdflab.app.engine.pdf.PdfPageSize
import com.pdflab.app.feature.catalog.ToolDefinition
import com.pdflab.app.ui.components.CalmCard
import com.pdflab.app.ui.components.PickedFile
import com.pdflab.app.ui.components.ToolFlowScaffold
import com.pdflab.app.ui.components.ToolFlowViewModel
import com.pdflab.app.ui.components.ToolOutput
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PdfMultiUpScreen(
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

    var pageSize by remember { mutableStateOf(PdfPageSize.A4) }
    var grid by remember { mutableStateOf(MultiUpGrid.G2X2) }
    var autoTrimMargins by remember { mutableStateOf(false) }
    var drawCutLines by remember { mutableStateOf(true) }
    var drawCellBorders by remember { mutableStateOf(false) }

    var previewBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var previewLoading by remember { mutableStateOf(false) }
    var pendingSaveOutput by remember { mutableStateOf<ToolOutput?>(null) }
    var appendNextPick by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        onDispose {
            previewBitmap?.recycle()
            previewBitmap = null
        }
    }

    val openDocs = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) vm.setPickedUris(context, uris, append = appendNextPick)
    }

    val pickPhotos = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(maxItems = 50)
    ) { uris ->
        if (uris.isNotEmpty()) vm.setPickedUris(context, uris, append = appendNextPick)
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

    // Render live Sheet 1 preview whenever inputs or imposition options change
    LaunchedEffect(pickedFiles, pageSize, grid, autoTrimMargins, drawCutLines, drawCellBorders) {
        if (pickedFiles.isEmpty()) {
            previewBitmap?.recycle()
            previewBitmap = null
            return@LaunchedEffect
        }
        previewLoading = true
        val rendered = withContext(Dispatchers.IO) {
            val tmpDir = container.workspace.createJobDir("multiup_preview")
            try {
                val sources = stageSources(
                    context = context,
                    container = container,
                    picked = pickedFiles.take(grid.pagesPerSheet),
                    targetDir = tmpDir
                )
                PdfMultiUpEngine.renderSheetOnePreview(
                    sources = sources,
                    options = MultiUpOptions(
                        pageSize = pageSize,
                        grid = grid,
                        autoTrimWhiteMargins = autoTrimMargins,
                        drawCutLines = drawCutLines,
                        drawCellBorders = drawCellBorders
                    ),
                    previewWidthPx = 680
                )
            } catch (_: Throwable) {
                null
            } finally {
                container.workspace.cleanupJobDir(tmpDir)
            }
        }
        previewBitmap?.recycle()
        previewBitmap = rendered
        previewLoading = false
    }

    fun runImposition() {
        val selected = pickedFiles
        if (selected.isEmpty()) return
        val options = MultiUpOptions(
            pageSize = pageSize,
            grid = grid,
            autoTrimWhiteMargins = autoTrimMargins,
            drawCutLines = drawCutLines,
            drawCellBorders = drawCellBorders
        )
        vm.runWithWorkManager(jobPrefix = tool.id) { jobDir, onProgress ->
            onProgress(0.08f, context.getString(R.string.multiup_status_staging))
            val sources = stageSources(context, container, selected, jobDir)
            val outFile = File(jobDir, "multi_up_${grid.cols}x${grid.rows}.pdf")
            val result = PdfMultiUpEngine.composeMultiUpPdf(
                sources = sources,
                options = options,
                outputPdf = outFile
            ) { p ->
                onProgress(0.1f + p * 0.9f, context.getString(R.string.multiup_status_composing))
            }
            LongJobResult(
                outputPath = outFile.absolutePath,
                displayName = outFile.name,
                mimeType = "application/pdf",
                summary = context.getString(
                    R.string.multiup_summary,
                    result.sourcePageCount,
                    result.outputSheetCount,
                    grid.label
                )
            )
        }
    }

    ToolFlowScaffold(
        title = stringResource(tool.titleRes),
        state = flowState,
        isFavorite = isFavorite,
        onToggleFavorite = onToggleFavorite,
        onBack = onBack,
        onCancelRun = vm::cancelRunning,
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
        onRunAgain = {
            previewBitmap?.recycle()
            previewBitmap = null
            vm.reset()
        },
        snackbarHostState = snackbarHostState,
        pickContent = {
            CalmCard {
                Text(stringResource(tool.descriptionRes), style = MaterialTheme.typography.bodyLarge)
                Spacer(modifier = Modifier.height(20.dp))
                Button(
                    onClick = {
                        appendNextPick = false
                        openDocs.launch(arrayOf("application/pdf", "image/*"))
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Rounded.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.multiup_pick_pdfs_or_images))
                }
                Spacer(modifier = Modifier.height(10.dp))
                OutlinedButton(
                    onClick = {
                        appendNextPick = false
                        pickPhotos.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Rounded.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.multiup_pick_photos))
                }
            }
        },
        optionsContent = {
            SelectedFilesCard(
                files = pickedFiles,
                allowMultiple = true,
                onAddMore = {
                    appendNextPick = true
                    openDocs.launch(arrayOf("application/pdf", "image/*"))
                },
                onMoveUp = { idx -> vm.movePickedFile(idx, idx - 1) },
                onMoveDown = { idx -> vm.movePickedFile(idx, idx + 1) },
                onRemove = vm::removePickedFile
            )

            // Live Sheet 1 Preview
            CalmCard {
                Text(
                    text = stringResource(R.string.multiup_sheet_preview),
                    style = MaterialTheme.typography.labelLarge
                )
                Spacer(modifier = Modifier.height(10.dp))
                val aspect = if (pageSize == PdfPageSize.LETTER) 612f / 792f else 595f / 842f
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier
                        .fillMaxWidth(0.76f)
                        .align(Alignment.CenterHorizontally)
                        .aspectRatio(aspect)
                ) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        val bmp = previewBitmap
                        if (bmp != null) {
                            Image(
                                bitmap = bmp.asImageBitmap(),
                                contentDescription = stringResource(R.string.multiup_sheet_preview),
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.fillMaxSize().padding(4.dp)
                            )
                        }
                        if (previewLoading) {
                            CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 2.5.dp)
                        }
                    }
                }
            }

            // Grid & Paper Size
            CalmCard {
                Text(stringResource(R.string.multiup_grid_label), style = MaterialTheme.typography.labelLarge)
                Spacer(modifier = Modifier.height(6.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MultiUpGrid.entries.forEach { g ->
                        FilterChip(
                            selected = grid == g,
                            onClick = { grid = g },
                            label = { Text(g.label) }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
                Text(stringResource(R.string.pdf_page_size_label), style = MaterialTheme.typography.labelLarge)
                Spacer(modifier = Modifier.height(6.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        PdfPageSize.A4 to R.string.pdf_page_size_a4,
                        PdfPageSize.LETTER to R.string.pdf_page_size_letter
                    ).forEach { (sz, resId) ->
                        FilterChip(
                            selected = pageSize == sz,
                            onClick = { pageSize = sz },
                            label = { Text(stringResource(resId)) }
                        )
                    }
                }
            }

            // Imposition toggles
            CalmCard {
                MultiUpToggleRow(
                    title = stringResource(R.string.multiup_auto_trim),
                    checked = autoTrimMargins,
                    onCheckedChange = { autoTrimMargins = it }
                )
                Spacer(modifier = Modifier.height(8.dp))
                MultiUpToggleRow(
                    title = stringResource(R.string.multiup_cut_lines),
                    checked = drawCutLines,
                    onCheckedChange = { drawCutLines = it }
                )
                Spacer(modifier = Modifier.height(8.dp))
                MultiUpToggleRow(
                    title = stringResource(R.string.multiup_cell_borders),
                    checked = drawCellBorders,
                    onCheckedChange = { drawCellBorders = it }
                )
            }

            Button(
                onClick = ::runImposition,
                enabled = pickedFiles.isNotEmpty(),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(stringResource(R.string.action_run))
            }
        }
    )
}

@Composable
private fun MultiUpToggleRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f).padding(end = 12.dp)
        )
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

private suspend fun stageSources(
    context: android.content.Context,
    container: AppContainer,
    picked: List<PickedFile>,
    targetDir: File
): List<MultiUpSource> {
    val resolver = context.contentResolver
    return picked.mapIndexed { idx, file ->
        val mime = resolver.getType(file.uri)?.lowercase(Locale.US).orEmpty()
        val ext = file.displayName.substringAfterLast('.', "").lowercase(Locale.US)
        val isImage = mime.startsWith("image/") || ext in setOf("jpg", "jpeg", "png", "webp", "heic", "heif", "bmp")
        val safeName = if (isImage) {
            "src_${idx}.${ext.ifBlank { "jpg" }}"
        } else {
            "src_${idx}.pdf"
        }
        val staged = container.workspace.stageUriToFile(resolver, file.uri, targetDir, safeName)
        MultiUpSource(file = staged, isImage = isImage)
    }
}
