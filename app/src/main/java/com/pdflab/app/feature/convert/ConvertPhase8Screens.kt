package com.pdflab.app.feature.convert

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.pdflab.app.R
import com.pdflab.app.core.AppContainer
import com.pdflab.app.core.FileExportHelper
import com.pdflab.app.core.LongJobResult
import com.pdflab.app.core.WorkWorkspace
import com.pdflab.app.engine.convert.DiffLineType
import com.pdflab.app.engine.convert.DiffOptions
import com.pdflab.app.engine.convert.IcoEncodeOptions
import com.pdflab.app.engine.convert.IcoEncoderEngine
import com.pdflab.app.engine.convert.IcoScaleMode
import com.pdflab.app.engine.convert.IcoSizePreset
import com.pdflab.app.engine.convert.TextCounterEngine
import com.pdflab.app.engine.convert.TextDiffEngine
import com.pdflab.app.engine.image.ImageEngine
import com.pdflab.app.feature.catalog.ToolDefinition
import com.pdflab.app.feature.image.CheckerboardCanvas
import com.pdflab.app.ui.components.CalmCard
import com.pdflab.app.ui.components.ToolFlowScaffold
import com.pdflab.app.ui.components.ToolFlowViewModel
import com.pdflab.app.ui.components.ToolOutput
import com.pdflab.app.ui.theme.PdfLabSpacing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

// ─────────────────────────────────────────────────────────────────────────────
// 1. Image to .ico Converter (`convert_image_to_ico`)
// ─────────────────────────────────────────────────────────────────────────────

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ImageToIcoScreen(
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

    var preset by remember { mutableStateOf(IcoSizePreset.MULTI_BUNDLE) }
    var scaleMode by remember { mutableStateOf(IcoScaleMode.CENTER_FIT_PAD) }
    var previewBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var pendingSaveOutput by remember { mutableStateOf<ToolOutput?>(null) }

    DisposableEffect(Unit) {
        onDispose { previewBitmap?.recycle() }
    }

    val pickPhoto = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) vm.setPickedUris(context, listOf(uri), append = false)
    }

    val openDoc = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) vm.setPickedUris(context, listOf(uri), append = false)
    }

    val createDoc = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("image/x-icon")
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

    LaunchedEffect(pickedFiles, scaleMode) {
        val first = pickedFiles.firstOrNull()
        if (first == null) {
            previewBitmap?.recycle()
            previewBitmap = null
            return@LaunchedEffect
        }
        val rendered = withContext(Dispatchers.IO) {
            val tmpDir = container.workspace.createJobDir("ico_preview")
            try {
                val staged = container.workspace.stageUriToFile(
                    context.contentResolver,
                    first.uri,
                    tmpDir,
                    first.displayName.ifBlank { "icon.png" }
                )
                val decoded = ImageEngine.decodeImage(staged, maxDimension = 4096)
                try {
                    IcoEncoderEngine.renderSquareIcon(decoded, 256, scaleMode)
                } finally {
                    decoded.recycle()
                }
            } catch (_: Throwable) {
                null
            } finally {
                container.workspace.cleanupJobDir(tmpDir)
            }
        }
        previewBitmap?.recycle()
        previewBitmap = rendered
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
                scope.launch { snackbarHostState.showSnackbar(context.getString(R.string.status_no_app_to_open)) }
            }
        },
        onShareResult = { output -> FileExportHelper.shareFile(context, output.file, output.mimeType) },
        onSaveResult = { output ->
            pendingSaveOutput = output
            createDoc.launch(output.displayName)
        },
        onRunAgain = { vm.reset() },
        snackbarHostState = snackbarHostState,
        pickContent = {
            CalmCard {
                Text(stringResource(tool.descriptionRes), style = MaterialTheme.typography.bodyLarge)
                Spacer(modifier = Modifier.height(20.dp))
                Button(
                    onClick = { pickPhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Rounded.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.action_pick_file))
                }
                Spacer(modifier = Modifier.height(10.dp))
                OutlinedButton(
                    onClick = { openDoc.launch(arrayOf("image/*")) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Rounded.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.img_pick_from_files))
                }
            }
        },
        optionsContent = {
            previewBitmap?.let { bmp ->
                CalmCard {
                    Text(stringResource(R.string.ico_preview_title), style = MaterialTheme.typography.labelLarge)
                    Spacer(modifier = Modifier.height(10.dp))
                    Box(
                        modifier = Modifier
                            .size(160.dp)
                            .align(Alignment.CenterHorizontally)
                            .clip(MaterialTheme.shapes.medium),
                        contentAlignment = Alignment.Center
                    ) {
                        CheckerboardCanvas(modifier = Modifier.fillMaxSize())
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = null,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize().padding(8.dp)
                        )
                    }
                }
            }

            CalmCard {
                Text(stringResource(R.string.ico_scale_mode_label), style = MaterialTheme.typography.labelLarge)
                Spacer(modifier = Modifier.height(6.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = scaleMode == IcoScaleMode.CENTER_FIT_PAD,
                        onClick = { scaleMode = IcoScaleMode.CENTER_FIT_PAD },
                        label = { Text(stringResource(R.string.ico_scale_fit)) }
                    )
                    FilterChip(
                        selected = scaleMode == IcoScaleMode.CENTER_CROP,
                        onClick = { scaleMode = IcoScaleMode.CENTER_CROP },
                        label = { Text(stringResource(R.string.ico_scale_crop)) }
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))
                Text(stringResource(R.string.ico_sizes_label), style = MaterialTheme.typography.labelLarge)
                Spacer(modifier = Modifier.height(6.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    IcoSizePreset.entries.forEach { p ->
                        FilterChip(
                            selected = preset == p,
                            onClick = { preset = p },
                            label = {
                                Text(
                                    if (p == IcoSizePreset.MULTI_BUNDLE) {
                                        stringResource(R.string.ico_size_multi_bundle)
                                    } else {
                                        p.label
                                    }
                                )
                            }
                        )
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.ico_spec_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Button(
                onClick = {
                    val picked = pickedFiles.firstOrNull() ?: return@Button
                    val opts = IcoEncodeOptions(preset = preset, scaleMode = scaleMode)
                    vm.runWithWorkManager(jobPrefix = tool.id) { jobDir, onProgress ->
                        val staged = container.workspace.stageUriToFile(
                            context.contentResolver,
                            picked.uri,
                            jobDir,
                            picked.displayName.ifBlank { "icon.png" }
                        )
                        val base = picked.displayName.substringBeforeLast('.').ifBlank { "favicon" }
                        val outName = "$base.ico"
                        val outFile = File(jobDir, outName)
                        val res = IcoEncoderEngine.convertToIco(staged, opts, outFile) { p ->
                            onProgress(p, context.getString(R.string.ico_encoding_status))
                        }
                        LongJobResult(
                            outputPath = outFile.absolutePath,
                            displayName = outName,
                            mimeType = "image/x-icon",
                            summary = context.getString(
                                R.string.ico_summary,
                                res.sizes.joinToString(", "),
                                WorkWorkspace.formatBytes(res.outputBytes)
                            )
                        )
                    }
                },
                enabled = pickedFiles.isNotEmpty(),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(stringResource(R.string.action_run))
            }
        }
    )
}

// ─────────────────────────────────────────────────────────────────────────────
// 2. Text Diff Checker (`text_diff`)
// ─────────────────────────────────────────────────────────────────────────────

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TextDiffScreen(
    tool: ToolDefinition,
    container: AppContainer,
    isFavorite: Boolean,
    onToggleFavorite: () -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    var originalText by remember { mutableStateOf("") }
    var modifiedText by remember { mutableStateOf("") }
    var ignoreWhitespace by remember { mutableStateOf(false) }
    var caseInsensitive by remember { mutableStateOf(false) }
    var importingOriginal by remember { mutableStateOf(true) }

    val diffResult = remember(originalText, modifiedText, ignoreWhitespace, caseInsensitive) {
        if (originalText.isEmpty() && modifiedText.isEmpty()) {
            null
        } else {
            TextDiffEngine.diff(
                original = originalText,
                modified = modifiedText,
                options = DiffOptions(
                    ignoreWhitespace = ignoreWhitespace,
                    caseInsensitive = caseInsensitive
                )
            )
        }
    }

    val importFileLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val extracted = withContext(Dispatchers.IO) {
                val tmpDir = container.workspace.createJobDir("diff_import")
                try {
                    val name = WorkWorkspace.queryDisplayName(context.contentResolver, uri) ?: "document.txt"
                    val staged = container.workspace.stageUriToFile(context.contentResolver, uri, tmpDir, name)
                    TextCounterEngine.extractTextFromFile(staged, name)
                } catch (_: Throwable) {
                    null
                } finally {
                    container.workspace.cleanupJobDir(tmpDir)
                }
            }
            if (extracted != null) {
                if (importingOriginal) originalText = extracted else modifiedText = extracted
            } else {
                snackbarHostState.showSnackbar(context.getString(R.string.error_generic))
            }
        }
    }

    val exportDiffLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        val res = diffResult ?: return@rememberLauncherForActivityResult
        if (uri != null) {
            scope.launch {
                val ok = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openOutputStream(uri)?.use { out ->
                            out.write(res.toUnifiedText().toByteArray(Charsets.UTF_8))
                        }
                        true
                    }.getOrDefault(false)
                }
                snackbarHostState.showSnackbar(
                    context.getString(if (ok) R.string.status_saved else R.string.error_generic)
                )
            }
        }
    }

    // Also consume any pre-populated share intent file into Original text
    LaunchedEffect(Unit) {
        val pending = container.consumePendingToolInput(tool.id)
        val firstUri = pending.firstOrNull() ?: return@LaunchedEffect
        val extracted = withContext(Dispatchers.IO) {
            val tmpDir = container.workspace.createJobDir("diff_share")
            try {
                val name = WorkWorkspace.queryDisplayName(context.contentResolver, firstUri) ?: "document.txt"
                val staged = container.workspace.stageUriToFile(context.contentResolver, firstUri, tmpDir, name)
                TextCounterEngine.extractTextFromFile(staged, name)
            } catch (_: Throwable) {
                null
            } finally {
                container.workspace.cleanupJobDir(tmpDir)
            }
        }
        if (extracted != null) originalText = extracted
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                title = {
                    Text(
                        text = stringResource(tool.titleRes),
                        style = MaterialTheme.typography.titleLarge,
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
                    IconButton(onClick = onToggleFavorite) {
                        Icon(
                            imageVector = if (isFavorite) Icons.Rounded.Star else Icons.Rounded.StarOutline,
                            contentDescription = stringResource(
                                if (isFavorite) R.string.favorite_remove_cd else R.string.favorite_add_cd
                            ),
                            tint = if (isFavorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .navigationBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = PdfLabSpacing.ScreenHorizontal, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Original text panel
            TextInputPanel(
                title = stringResource(R.string.diff_original_label),
                value = originalText,
                onValueChange = { originalText = it },
                placeholder = stringResource(R.string.diff_original_hint),
                onPaste = { readClipboardText(context)?.let { originalText = it } },
                onImport = {
                    importingOriginal = true
                    importFileLauncher.launch(arrayOf("text/*", "application/json", "application/pdf", "*/*"))
                },
                onClear = { originalText = "" }
            )

            // Options + Swap
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    FilterChip(
                        selected = ignoreWhitespace,
                        onClick = { ignoreWhitespace = !ignoreWhitespace },
                        label = { Text(stringResource(R.string.diff_ignore_whitespace)) }
                    )
                    FilterChip(
                        selected = caseInsensitive,
                        onClick = { caseInsensitive = !caseInsensitive },
                        label = { Text(stringResource(R.string.diff_case_insensitive)) }
                    )
                }
                IconButton(
                    onClick = {
                        val tmp = originalText
                        originalText = modifiedText
                        modifiedText = tmp
                    }
                ) {
                    Icon(Icons.Rounded.SwapVert, contentDescription = stringResource(R.string.diff_swap_cd))
                }
            }

            // Modified text panel
            TextInputPanel(
                title = stringResource(R.string.diff_modified_label),
                value = modifiedText,
                onValueChange = { modifiedText = it },
                placeholder = stringResource(R.string.diff_modified_hint),
                onPaste = { readClipboardText(context)?.let { modifiedText = it } },
                onImport = {
                    importingOriginal = false
                    importFileLauncher.launch(arrayOf("text/*", "application/json", "application/pdf", "*/*"))
                },
                onClear = { modifiedText = "" }
            )

            // Diff Result
            diffResult?.let { res ->
                CalmCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = stringResource(R.string.diff_result_title),
                            style = MaterialTheme.typography.titleSmall
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            DiffBadge(text = "+${res.addedCount}", bg = Color(0xFFDCFCE7), fg = Color(0xFF166534))
                            DiffBadge(text = "-${res.removedCount}", bg = Color(0xFFFEE2E2), fg = Color(0xFF991B1B))
                            DiffBadge(
                                text = "=${res.unchangedCount}",
                                bg = MaterialTheme.colorScheme.surfaceVariant,
                                fg = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(
                            onClick = {
                                copyTextToClipboard(context, "PdfLab Diff", res.toUnifiedText())
                                scope.launch { snackbarHostState.showSnackbar(context.getString(R.string.status_copied)) }
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.diff_copy_action))
                        }
                        OutlinedButton(
                            onClick = { exportDiffLauncher.launch("diff_result.txt") },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.diff_export_txt))
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        color = MaterialTheme.colorScheme.surface
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            res.lines.take(400).forEach { line ->
                                val rowBg = when (line.type) {
                                    DiffLineType.ADDED -> Color(0xFF22C55E).copy(alpha = 0.16f)
                                    DiffLineType.REMOVED -> Color(0xFFEF4444).copy(alpha = 0.16f)
                                    DiffLineType.UNCHANGED -> Color.Transparent
                                }
                                val symbol = when (line.type) {
                                    DiffLineType.ADDED -> "+"
                                    DiffLineType.REMOVED -> "-"
                                    DiffLineType.UNCHANGED -> " "
                                }
                                val symbolColor = when (line.type) {
                                    DiffLineType.ADDED -> Color(0xFF15803D)
                                    DiffLineType.REMOVED -> Color(0xFFB91C1C)
                                    DiffLineType.UNCHANGED -> MaterialTheme.colorScheme.onSurfaceVariant
                                }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(rowBg)
                                        .padding(horizontal = 8.dp, vertical = 3.dp),
                                    verticalAlignment = Alignment.Top
                                ) {
                                    Text(
                                        text = symbol,
                                        style = MaterialTheme.typography.bodySmall.copy(
                                            fontFamily = FontFamily.Monospace,
                                            fontWeight = FontWeight.Bold
                                        ),
                                        color = symbolColor,
                                        modifier = Modifier.width(16.dp)
                                    )
                                    Text(
                                        text = line.text.ifEmpty { " " },
                                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                        modifier = Modifier.weight(1f)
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

// ─────────────────────────────────────────────────────────────────────────────
// 3. Word & Character Counter (`text_counter`)
// ─────────────────────────────────────────────────────────────────────────────

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TextCounterScreen(
    tool: ToolDefinition,
    container: AppContainer,
    isFavorite: Boolean,
    onToggleFavorite: () -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    var inputText by remember { mutableStateOf("") }
    var importedFileName by remember { mutableStateOf<String?>(null) }

    val stats = remember(inputText) { TextCounterEngine.analyze(inputText) }

    val importFileLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                val tmpDir = container.workspace.createJobDir("counter_import")
                try {
                    val name = WorkWorkspace.queryDisplayName(context.contentResolver, uri) ?: "document.txt"
                    val staged = container.workspace.stageUriToFile(context.contentResolver, uri, tmpDir, name)
                    name to TextCounterEngine.extractTextFromFile(staged, name)
                } catch (_: Throwable) {
                    null
                } finally {
                    container.workspace.cleanupJobDir(tmpDir)
                }
            }
            if (result != null) {
                importedFileName = result.first
                inputText = result.second
            } else {
                snackbarHostState.showSnackbar(context.getString(R.string.error_generic))
            }
        }
    }

    LaunchedEffect(Unit) {
        val pending = container.consumePendingToolInput(tool.id)
        val firstUri = pending.firstOrNull() ?: return@LaunchedEffect
        val result = withContext(Dispatchers.IO) {
            val tmpDir = container.workspace.createJobDir("counter_share")
            try {
                val name = WorkWorkspace.queryDisplayName(context.contentResolver, firstUri) ?: "document.txt"
                val staged = container.workspace.stageUriToFile(context.contentResolver, firstUri, tmpDir, name)
                name to TextCounterEngine.extractTextFromFile(staged, name)
            } catch (_: Throwable) {
                null
            } finally {
                container.workspace.cleanupJobDir(tmpDir)
            }
        }
        if (result != null) {
            importedFileName = result.first
            inputText = result.second
        }
    }

    fun formatDuration(seconds: Int): String = when {
        seconds <= 0 -> "0s"
        seconds < 60 -> "${seconds}s"
        else -> {
            val mins = seconds / 60
            val rem = seconds % 60
            if (rem == 0) "${mins}m" else "${mins}m ${rem}s"
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                title = {
                    Text(
                        text = stringResource(tool.titleRes),
                        style = MaterialTheme.typography.titleLarge,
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
                    IconButton(onClick = onToggleFavorite) {
                        Icon(
                            imageVector = if (isFavorite) Icons.Rounded.Star else Icons.Rounded.StarOutline,
                            contentDescription = stringResource(
                                if (isFavorite) R.string.favorite_remove_cd else R.string.favorite_add_cd
                            ),
                            tint = if (isFavorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .navigationBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = PdfLabSpacing.ScreenHorizontal, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            TextInputPanel(
                title = importedFileName ?: stringResource(R.string.counter_input_label),
                value = inputText,
                onValueChange = { inputText = it },
                placeholder = stringResource(R.string.counter_input_hint),
                onPaste = { readClipboardText(context)?.let { inputText = it } },
                onImport = {
                    importFileLauncher.launch(
                        arrayOf(
                            "text/*",
                            "application/pdf",
                            "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                            "*/*"
                        )
                    )
                },
                onClear = {
                    inputText = ""
                    importedFileName = null
                },
                minLines = 5
            )

            // Stat cards grid (2 per row)
            val statItems = listOf(
                stringResource(R.string.counter_words) to stats.words.toString(),
                stringResource(R.string.counter_chars_spaces) to stats.charsWithSpaces.toString(),
                stringResource(R.string.counter_chars_no_spaces) to stats.charsNoSpaces.toString(),
                stringResource(R.string.counter_sentences) to stats.sentences.toString(),
                stringResource(R.string.counter_paragraphs) to stats.paragraphs.toString(),
                stringResource(R.string.counter_lines) to stats.lines.toString(),
                stringResource(R.string.counter_reading_time) to formatDuration(stats.readingTimeSeconds),
                stringResource(R.string.counter_speaking_time) to formatDuration(stats.speakingTimeSeconds)
            )

            statItems.chunked(2).forEach { pair ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    pair.forEach { (label, value) ->
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier.weight(1f)
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = value,
                                    style = MaterialTheme.typography.headlineSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }

            if (stats.topWords.isNotEmpty()) {
                CalmCard {
                    Text(
                        text = stringResource(R.string.counter_top_words),
                        style = MaterialTheme.typography.titleSmall
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        stats.topWords.forEach { (word, count) ->
                            Surface(
                                shape = MaterialTheme.shapes.small,
                                color = MaterialTheme.colorScheme.secondaryContainer
                            ) {
                                Text(
                                    text = "$word · $count",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }
                }
            }

            Button(
                onClick = {
                    val summary = buildString {
                        statItems.forEach { (label, value) -> append("$label: $value\n") }
                        if (stats.topWords.isNotEmpty()) {
                            append("\n${context.getString(R.string.counter_top_words)}:\n")
                            stats.topWords.forEach { (w, c) -> append("$w ($c)\n") }
                        }
                    }.trim()
                    copyTextToClipboard(context, "PdfLab Text Stats", summary)
                    scope.launch { snackbarHostState.showSnackbar(context.getString(R.string.status_copied)) }
                },
                enabled = inputText.isNotEmpty(),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(stringResource(R.string.counter_copy_stats))
            }
        }
    }
}

@Composable
private fun TextInputPanel(
    title: String,
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    onPaste: () -> Unit,
    onImport: () -> Unit,
    onClear: () -> Unit,
    minLines: Int = 4
) {
    CalmCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onPaste, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Rounded.ContentPaste, contentDescription = stringResource(R.string.action_paste), modifier = Modifier.size(18.dp))
                }
                TextButton(onClick = onImport) {
                    Icon(Icons.Rounded.UploadFile, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(stringResource(R.string.action_import))
                }
                if (value.isNotEmpty()) {
                    IconButton(onClick = onClear, modifier = Modifier.size(36.dp)) {
                        Icon(Icons.Rounded.Clear, contentDescription = stringResource(R.string.action_clear), modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            placeholder = { Text(placeholder) },
            minLines = minLines,
            maxLines = 10,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun DiffBadge(text: String, bg: Color, fg: Color) {
    Surface(shape = MaterialTheme.shapes.small, color = bg) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = fg,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
        )
    }
}

private fun readClipboardText(context: Context): String? {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return null
    return cm.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()
}

private fun copyTextToClipboard(context: Context, label: String, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    cm.setPrimaryClip(ClipData.newPlainText(label, text))
}
