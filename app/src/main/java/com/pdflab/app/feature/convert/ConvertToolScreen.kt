package com.pdflab.app.feature.convert

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.res.ResourcesCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.pdflab.app.R
import com.pdflab.app.core.AppContainer
import com.pdflab.app.core.FileExportHelper
import com.pdflab.app.core.LongJobResult
import com.pdflab.app.core.WorkWorkspace
import com.pdflab.app.engine.convert.DocumentPdfOptions
import com.pdflab.app.engine.convert.DocumentToPdfEngine
import com.pdflab.app.engine.convert.MediaConvertEngine
import com.pdflab.app.engine.convert.TableFormat
import com.pdflab.app.engine.convert.TabularConvertEngine
import com.pdflab.app.engine.convert.ZipCompressionLevel
import com.pdflab.app.engine.convert.ZipEngine
import com.pdflab.app.engine.convert.ZipEntryInfo
import com.pdflab.app.engine.pdf.PdfPageSize
import com.pdflab.app.feature.catalog.ToolDefinition
import com.pdflab.app.feature.catalog.ToolIds
import com.pdflab.app.feature.pdf.SelectedFilesCard
import com.pdflab.app.ui.components.CalmCard
import com.pdflab.app.ui.components.ToolFlowScaffold
import com.pdflab.app.ui.components.ToolFlowViewModel
import com.pdflab.app.ui.components.ToolOutput
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ConvertToolScreen(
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

    // Document -> PDF options
    var docPageSize by remember { mutableStateOf(PdfPageSize.A4) }
    var docFontSize by remember { mutableIntStateOf(12) }

    // Tabular options
    var targetTableFormat by remember { mutableStateOf(TableFormat.JSON) }
    var csvDelimiter by remember { mutableStateOf(',') }

    // Media3 options (strictly device-supported encoders only)
    val audioOnly = tool.id == ToolIds.CONV_EXTRACT_AUDIO
    val supportedMediaPresets = remember(tool.id) {
        if (tool.id == ToolIds.CONV_MEDIA || tool.id == ToolIds.CONV_EXTRACT_AUDIO) {
            MediaConvertEngine.supportedPresets(audioOnly = audioOnly)
        } else {
            emptyList()
        }
    }
    var selectedMediaPreset by remember(supportedMediaPresets) {
        mutableStateOf(supportedMediaPresets.firstOrNull())
    }

    // ZIP options
    var zipLevel by remember { mutableStateOf(ZipCompressionLevel.BALANCED) }
    var zipEntries by remember { mutableStateOf<List<ZipEntryInfo>>(emptyList()) }
    var extractedFiles by remember { mutableStateOf<List<File>>(emptyList()) }

    var pendingSaveOutput by remember { mutableStateOf<ToolOutput?>(null) }
    var appendNextPick by remember { mutableStateOf(false) }

    val openSingleDoc = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) vm.setPickedUris(context, listOf(uri), append = false)
    }

    val openMultiDocs = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) vm.setPickedUris(context, uris, append = appendNextPick)
    }

    val createDocument = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("*/*")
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

    // Auto-select sensible default target for CSV/JSON/XLSX and inspect ZIP entries
    LaunchedEffect(pickedFiles, tool.id) {
        val first = pickedFiles.firstOrNull() ?: return@LaunchedEffect
        if (tool.id == ToolIds.CONV_TABLE) {
            val srcFmt = TabularConvertEngine.detectFormat(first.displayName)
            if (targetTableFormat == srcFmt) {
                targetTableFormat = TableFormat.entries.first { it != srcFmt }
            }
        } else if (tool.id == ToolIds.CONV_ZIP_EXTRACT) {
            runCatching {
                withContext(Dispatchers.IO) {
                    val tmpDir = container.workspace.createJobDir("zip_peek")
                    try {
                        val f = container.workspace.stageUriToFile(context.contentResolver, first.uri, tmpDir, "arch.zip")
                        ZipEngine.inspectZip(f)
                    } finally {
                        container.workspace.cleanupJobDir(tmpDir)
                    }
                }
            }.onSuccess { zipEntries = it }
        }
    }

    fun launchPicker(append: Boolean) {
        appendNextPick = append
        val mimes = tool.acceptedMimeTypes.toTypedArray()
        if (tool.supportsMultipleInputs) {
            openMultiDocs.launch(mimes)
        } else {
            openSingleDoc.launch(mimes)
        }
    }

    fun runTool() {
        val selected = pickedFiles
        if (selected.isEmpty()) return
        val resolver = context.contentResolver
        val workspace = container.workspace

        if (tool.id == ToolIds.CONV_MEDIA || tool.id == ToolIds.CONV_EXTRACT_AUDIO) {
            val preset = selectedMediaPreset ?: return
            vm.runDirect(jobPrefix = tool.id) { jobDir, onProgress ->
                val outName = "converted.${preset.extension}"
                val outFile = File(jobDir, outName)
                MediaConvertEngine.transcode(
                    context = context,
                    inputUri = selected.first().uri,
                    preset = preset,
                    removeVideo = audioOnly,
                    outputFile = outFile
                ) { p -> onProgress(p, "Converting media (${preset.label})…") }
                ToolOutput(
                    file = outFile,
                    displayName = outName,
                    mimeType = preset.outputMimeType,
                    summary = "${preset.label} • ${WorkWorkspace.formatBytes(outFile.length())}"
                )
            }
            return
        }

        if (tool.id == ToolIds.CONV_ZIP_EXTRACT) {
            vm.runDirect(jobPrefix = tool.id) { jobDir, onProgress ->
                val src = workspace.stageUriToFile(resolver, selected.first().uri, jobDir, "archive.zip")
                val extractDir = File(jobDir, "extracted")
                val files = ZipEngine.extractZip(src, extractDir) { p ->
                    onProgress(p, "Extracting archive…")
                }
                extractedFiles = files
                val primary = files.firstOrNull() ?: error("Archive contains no files")
                val listing = files.joinToString("\n") {
                    "${it.name} (${WorkWorkspace.formatBytes(it.length())})"
                }
                ToolOutput(
                    file = primary,
                    displayName = primary.name,
                    mimeType = "*/*",
                    summary = "Extracted ${files.size} file(s)",
                    textPreview = listing
                )
            }
            return
        }

        vm.runWithWorkManager(jobPrefix = tool.id) { jobDir, onProgress ->
            val typeface = runCatching {
                ResourcesCompat.getFont(context, R.font.ibm_plex_sans_arabic_regular)
            }.getOrNull()

            when (tool.id) {
                ToolIds.CONV_TXT_PDF -> {
                    val src = workspace.stageUriToFile(resolver, selected.first().uri, jobDir, "input.txt")
                    val out = File(jobDir, "document.pdf")
                    val pages = DocumentToPdfEngine.txtToPdf(
                        inputTxt = src,
                        options = DocumentPdfOptions(pageSize = docPageSize, fontSizePt = docFontSize),
                        typeface = typeface,
                        outputPdf = out
                    ) { p -> onProgress(p, "Creating PDF…") }
                    LongJobResult(out.absolutePath, "document.pdf", "application/pdf", "$pages page(s)")
                }

                ToolIds.CONV_MD_PDF -> {
                    val src = workspace.stageUriToFile(resolver, selected.first().uri, jobDir, "input.md")
                    val out = File(jobDir, "markdown.pdf")
                    val pages = DocumentToPdfEngine.markdownToPdf(
                        inputMd = src,
                        options = DocumentPdfOptions(pageSize = docPageSize, fontSizePt = docFontSize),
                        typeface = typeface,
                        outputPdf = out
                    ) { p -> onProgress(p, "Rendering Markdown…") }
                    LongJobResult(out.absolutePath, "markdown.pdf", "application/pdf", "$pages page(s)")
                }

                ToolIds.CONV_HTML_PDF -> {
                    val src = workspace.stageUriToFile(resolver, selected.first().uri, jobDir, "input.html")
                    val out = File(jobDir, "webpage.pdf")
                    val pages = DocumentToPdfEngine.htmlToPdf(
                        inputHtml = src,
                        options = DocumentPdfOptions(pageSize = docPageSize, fontSizePt = docFontSize),
                        typeface = typeface,
                        outputPdf = out
                    ) { p -> onProgress(p, "Rendering HTML offline…") }
                    LongJobResult(out.absolutePath, "webpage.pdf", "application/pdf", "$pages page(s)")
                }

                ToolIds.CONV_TABLE -> {
                    val picked = selected.first()
                    val srcFmt = TabularConvertEngine.detectFormat(picked.displayName)
                    val src = workspace.stageUriToFile(resolver, picked.uri, jobDir, picked.displayName)
                    val base = picked.displayName.substringBeforeLast('.').ifBlank { "table" }
                    val outName = "$base.${targetTableFormat.extension}"
                    val out = File(jobDir, outName)
                    val res = TabularConvertEngine.convert(
                        input = src,
                        sourceFormat = srcFmt,
                        targetFormat = targetTableFormat,
                        csvDelimiter = csvDelimiter,
                        output = out
                    ) { p -> onProgress(p, "Converting ${srcFmt.name} → ${targetTableFormat.name}…") }
                    LongJobResult(
                        outputPath = out.absolutePath,
                        displayName = outName,
                        mimeType = targetTableFormat.mimeType,
                        summary = "${res.rowCount} rows × ${res.columnCount} columns"
                    )
                }

                ToolIds.CONV_ZIP_CREATE -> {
                    val staged = selected.mapIndexed { idx, f ->
                        onProgress(idx * 0.25f / selected.size, "Reading ${f.displayName}…")
                        f.displayName to workspace.stageUriToFile(resolver, f.uri, jobDir, f.displayName)
                    }
                    val out = File(jobDir, "archive.zip")
                    val count = ZipEngine.createZip(staged, zipLevel, out) { p ->
                        onProgress(0.25f + p * 0.75f, "Creating ZIP archive…")
                    }
                    LongJobResult(
                        outputPath = out.absolutePath,
                        displayName = "archive.zip",
                        mimeType = "application/zip",
                        summary = "Archived $count file(s)"
                    )
                }

                else -> error("Unsupported conversion tool: ${tool.id}")
            }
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
            zipEntries = emptyList()
            extractedFiles = emptyList()
            vm.reset()
        },
        snackbarHostState = snackbarHostState,
        pickContent = {
            CalmCard {
                Text(stringResource(tool.descriptionRes), style = MaterialTheme.typography.bodyLarge)
                if (tool.id == ToolIds.CONV_HTML_PDF) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = stringResource(R.string.conv_html_offline_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(modifier = Modifier.height(20.dp))
                Button(
                    onClick = { launchPicker(append = false) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Rounded.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        stringResource(
                            if (tool.supportsMultipleInputs) R.string.action_pick_files else R.string.action_pick_file
                        )
                    )
                }
            }
        },
        optionsContent = {
            SelectedFilesCard(
                files = pickedFiles,
                allowMultiple = tool.supportsMultipleInputs,
                onAddMore = { launchPicker(append = true) },
                onMoveUp = { idx -> vm.movePickedFile(idx, idx - 1) },
                onMoveDown = { idx -> vm.movePickedFile(idx, idx + 1) },
                onRemove = vm::removePickedFile
            )

            when (tool.id) {
                ToolIds.CONV_TXT_PDF, ToolIds.CONV_MD_PDF, ToolIds.CONV_HTML_PDF -> {
                    CalmCard {
                        Text(stringResource(R.string.pdf_page_size_label), style = MaterialTheme.typography.labelLarge)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(
                                PdfPageSize.A4 to R.string.pdf_page_size_a4,
                                PdfPageSize.LETTER to R.string.pdf_page_size_letter
                            ).forEach { (sz, labelRes) ->
                                FilterChip(
                                    selected = docPageSize == sz,
                                    onClick = { docPageSize = sz },
                                    label = { Text(stringResource(labelRes)) }
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(stringResource(R.string.conv_font_size_label, docFontSize))
                        Slider(
                            value = docFontSize.toFloat(),
                            onValueChange = { docFontSize = it.roundToInt() },
                            valueRange = 9f..20f
                        )
                    }
                }

                ToolIds.CONV_TABLE -> {
                    CalmCard {
                        Text(stringResource(R.string.conv_target_format), style = MaterialTheme.typography.labelLarge)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TableFormat.entries.forEach { fmt ->
                                FilterChip(
                                    selected = targetTableFormat == fmt,
                                    onClick = { targetTableFormat = fmt },
                                    label = { Text(fmt.name) }
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(stringResource(R.string.conv_csv_delimiter), style = MaterialTheme.typography.labelLarge)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(',' to "Comma (,)", ';' to "Semicolon (;)", '\t' to "Tab").forEach { (ch, label) ->
                                FilterChip(
                                    selected = csvDelimiter == ch,
                                    onClick = { csvDelimiter = ch },
                                    label = { Text(label) }
                                )
                            }
                        }
                    }
                }

                ToolIds.CONV_MEDIA, ToolIds.CONV_EXTRACT_AUDIO -> {
                    CalmCard {
                        Text(
                            text = stringResource(R.string.conv_media_supported_formats),
                            style = MaterialTheme.typography.labelLarge
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        if (supportedMediaPresets.isEmpty()) {
                            Text(
                                text = stringResource(R.string.conv_media_no_codecs),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        } else {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                supportedMediaPresets.forEach { preset ->
                                    FilterChip(
                                        selected = selectedMediaPreset?.id == preset.id,
                                        onClick = { selectedMediaPreset = preset },
                                        label = { Text(preset.label) }
                                    )
                                }
                            }
                        }
                    }
                }

                ToolIds.CONV_ZIP_CREATE -> {
                    CalmCard {
                        Text(stringResource(R.string.conv_zip_level), style = MaterialTheme.typography.labelLarge)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(
                                ZipCompressionLevel.STORE to R.string.conv_zip_store,
                                ZipCompressionLevel.BALANCED to R.string.conv_zip_balanced,
                                ZipCompressionLevel.MAX to R.string.conv_zip_max
                            ).forEach { (lvl, labelRes) ->
                                FilterChip(
                                    selected = zipLevel == lvl,
                                    onClick = { zipLevel = lvl },
                                    label = { Text(stringResource(labelRes)) }
                                )
                            }
                        }
                    }
                }

                ToolIds.CONV_ZIP_EXTRACT -> {
                    if (zipEntries.isNotEmpty()) {
                        CalmCard {
                            Text(
                                text = stringResource(R.string.conv_zip_entries_summary, zipEntries.size),
                                style = MaterialTheme.typography.titleSmall
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            zipEntries.take(15).forEach { e ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = e.name,
                                        style = MaterialTheme.typography.bodySmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    if (e.sizeBytes > 0) {
                                        Text(
                                            text = WorkWorkspace.formatBytes(e.sizeBytes),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (extractedFiles.size > 1) {
                CalmCard {
                    extractedFiles.forEach { f ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = f.name,
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(
                                onClick = {
                                    pendingSaveOutput = ToolOutput(f, f.name, "*/*")
                                    createDocument.launch(f.name)
                                }
                            ) {
                                Text(stringResource(R.string.conv_zip_save_entry))
                            }
                        }
                    }
                }
            }

            val canRun = when (tool.id) {
                ToolIds.CONV_MEDIA, ToolIds.CONV_EXTRACT_AUDIO ->
                    pickedFiles.isNotEmpty() && selectedMediaPreset != null

                else -> pickedFiles.isNotEmpty()
            }

            Button(
                onClick = ::runTool,
                enabled = canRun,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(stringResource(R.string.action_run))
            }
        }
    )
}
