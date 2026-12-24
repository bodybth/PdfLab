package com.pdflab.app.feature.pdf

import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.RestoreFromTrash
import androidx.compose.material.icons.rounded.Rotate90DegreesCw
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.rotate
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
import com.pdflab.app.engine.pdf.PageEditSpec
import com.pdflab.app.engine.pdf.PdfCoreEngine
import com.pdflab.app.engine.pdf.PdfVisualEngine
import com.pdflab.app.feature.catalog.ToolDefinition
import com.pdflab.app.ui.components.CalmCard
import com.pdflab.app.ui.components.ToolFlowScaffold
import com.pdflab.app.ui.components.ToolFlowViewModel
import com.pdflab.app.ui.components.ToolOutput
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private data class PageCardState(
    val originalIndex: Int,
    val thumbnail: Bitmap,
    val rotation: Int = 0,
    val deleted: Boolean = false
)

@Composable
fun PdfOrganizeScreen(
    tool: ToolDefinition,
    container: AppContainer,
    isFavorite: Boolean,
    onToggleFavorite: () -> Unit,
    onBack: () -> Unit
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

    val pages = remember { mutableStateListOf<PageCardState>() }
    var loadingThumbs by remember { mutableStateOf(false) }
    var stagedInput by remember { mutableStateOf<File?>(null) }
    var previewJobDir by remember { mutableStateOf<File?>(null) }
    var pendingSaveOutput by remember { mutableStateOf<ToolOutput?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            pages.forEach { if (!it.thumbnail.isRecycled) it.thumbnail.recycle() }
            pages.clear()
            container.workspace.cleanupJobDir(previewJobDir)
        }
    }

    val openPdf = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) vm.setPickedUris(context, listOf(uri))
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
        loadingThumbs = true
        pages.forEach { if (!it.thumbnail.isRecycled) it.thumbnail.recycle() }
        pages.clear()
        container.workspace.cleanupJobDir(previewJobDir)

        runCatching {
            withContext(Dispatchers.IO) {
                val dir = container.workspace.createJobDir("org_preview")
                previewJobDir = dir
                val file = container.workspace.stageUriToFile(context.contentResolver, picked.uri, dir, "input.pdf")
                stagedInput = file
                PdfVisualEngine.renderThumbnails(file, maxThumbWidth = 180)
            }
        }.onSuccess { thumbs ->
            thumbs.forEachIndexed { idx, bmp ->
                pages += PageCardState(originalIndex = idx, thumbnail = bmp)
            }
        }.onFailure { err ->
            vm.setError(err.message ?: context.getString(R.string.error_generic))
        }
        loadingThumbs = false
    }

    ToolFlowScaffold(
        title = stringResource(tool.titleRes),
        state = flowState,
        isFavorite = isFavorite,
        onToggleFavorite = onToggleFavorite,
        onBack = onBack,
        onCancelRun = vm::cancelRunning,
        onOpenResult = { output ->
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
            pages.forEach { if (!it.thumbnail.isRecycled) it.thumbnail.recycle() }
            pages.clear()
            vm.reset()
        },
        snackbarHostState = snackbarHostState,
        pickContent = {
            CalmCard {
                Text(stringResource(tool.descriptionRes), style = MaterialTheme.typography.bodyLarge)
                Spacer(modifier = Modifier.height(20.dp))
                Button(
                    onClick = { openPdf.launch(arrayOf("application/pdf")) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Rounded.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.action_pick_file))
                }
            }
        },
        optionsContent = {
            if (loadingThumbs) {
                CalmCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(stringResource(R.string.pdf_organize_loading))
                    }
                }
            } else {
                val keptCount = pages.count { !it.deleted }
                Text(
                    text = stringResource(R.string.pdf_organize_kept_summary, keptCount, pages.size),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                pages.forEachIndexed { idx, item ->
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier
                            .fillMaxWidth()
                            .alpha(if (item.deleted) 0.45f else 1f)
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Image(
                                bitmap = item.thumbnail.asImageBitmap(),
                                contentDescription = null,
                                contentScale = ContentScale.Fit,
                                modifier = Modifier
                                    .size(width = 56.dp, height = 74.dp)
                                    .rotate(item.rotation.toFloat())
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.pdf_organize_page_label, item.originalIndex + 1),
                                    style = MaterialTheme.typography.titleSmall
                                )
                                if (item.rotation != 0) {
                                    Text(
                                        text = "${item.rotation}°",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                            IconButton(
                                onClick = {
                                    if (idx > 0) {
                                        val moved = pages.removeAt(idx)
                                        pages.add(idx - 1, moved)
                                    }
                                },
                                enabled = idx > 0
                            ) {
                                Icon(Icons.Rounded.ArrowUpward, contentDescription = stringResource(R.string.action_move_up))
                            }
                            IconButton(
                                onClick = {
                                    if (idx < pages.lastIndex) {
                                        val moved = pages.removeAt(idx)
                                        pages.add(idx + 1, moved)
                                    }
                                },
                                enabled = idx < pages.lastIndex
                            ) {
                                Icon(Icons.Rounded.ArrowDownward, contentDescription = stringResource(R.string.action_move_down))
                            }
                            IconButton(
                                onClick = {
                                    pages[idx] = item.copy(rotation = (item.rotation + 90) % 360)
                                }
                            ) {
                                Icon(Icons.Rounded.Rotate90DegreesCw, contentDescription = stringResource(R.string.action_rotate))
                            }
                            IconButton(
                                onClick = {
                                    pages[idx] = item.copy(deleted = !item.deleted)
                                }
                            ) {
                                Icon(
                                    imageVector = if (item.deleted) Icons.Rounded.RestoreFromTrash else Icons.Rounded.DeleteOutline,
                                    contentDescription = stringResource(
                                        if (item.deleted) R.string.action_restore else R.string.action_remove
                                    ),
                                    tint = if (item.deleted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(6.dp))
                Button(
                    onClick = {
                        val srcFile = stagedInput ?: return@Button
                        val specs = pages
                            .filter { !it.deleted }
                            .map { PageEditSpec(it.originalIndex, it.rotation) }
                        vm.runWithWorkManager("pdf_organize") { jobDir, onProgress ->
                            val out = File(jobDir, "organized.pdf")
                            val savedPages = PdfCoreEngine.organizePages(srcFile, specs, out) { p ->
                                onProgress(p, "Saving organized PDF…")
                            }
                            LongJobResult(
                                outputPath = out.absolutePath,
                                displayName = "organized.pdf",
                                mimeType = "application/pdf",
                                summary = "Saved $savedPages pages"
                            )
                        }
                    },
                    enabled = keptCount > 0 && stagedInput != null,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(stringResource(R.string.action_run))
                }
            }
        }
    )
}
