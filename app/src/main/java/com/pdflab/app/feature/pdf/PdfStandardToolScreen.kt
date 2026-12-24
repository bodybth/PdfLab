package com.pdflab.app.feature.pdf

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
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
import com.pdflab.app.engine.pdf.ImagesToPdfOptions
import com.pdflab.app.engine.pdf.PageNumberFormat
import com.pdflab.app.engine.pdf.PageNumberOptions
import com.pdflab.app.engine.pdf.PageNumberPosition
import com.pdflab.app.engine.pdf.PdfCompressionPreset
import com.pdflab.app.engine.pdf.PdfCoreEngine
import com.pdflab.app.engine.pdf.PdfImageFormat
import com.pdflab.app.engine.pdf.PdfPageSize
import com.pdflab.app.engine.pdf.PdfToImagesOptions
import com.pdflab.app.engine.pdf.PdfVisualEngine
import com.pdflab.app.engine.pdf.WatermarkOptions
import com.pdflab.app.engine.pdf.WatermarkPosition
import com.pdflab.app.feature.catalog.ToolDefinition
import com.pdflab.app.feature.catalog.ToolIds
import com.pdflab.app.ui.components.CalmCard
import com.pdflab.app.ui.components.PickedFile
import com.pdflab.app.ui.components.ToolFlowScaffold
import com.pdflab.app.ui.components.ToolFlowViewModel
import com.pdflab.app.ui.components.ToolOutput
import kotlinx.coroutines.launch
import java.io.File
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PdfStandardToolScreen(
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

    // Tool-specific option state
    var splitEveryNMode by remember { mutableStateOf(false) }
    var splitRangeText by remember { mutableStateOf("1-2") }
    var splitChunkSize by remember { mutableIntStateOf(2) }
    var compressPreset by remember { mutableStateOf(PdfCompressionPreset.BALANCED) }
    var password by remember { mutableStateOf("") }
    var ownerPassword by remember { mutableStateOf("") }
    var watermarkImageMode by remember { mutableStateOf(false) }
    var watermarkText by remember { mutableStateOf("CONFIDENTIAL") }
    var watermarkImageUri by remember { mutableStateOf<Uri?>(null) }
    var watermarkOpacity by remember { mutableFloatStateOf(0.28f) }
    var watermarkRotation by remember { mutableFloatStateOf(-35f) }
    var watermarkPosition by remember { mutableStateOf(WatermarkPosition.CENTER) }
    var pageNumPos by remember { mutableStateOf(PageNumberPosition.BOTTOM_CENTER) }
    var pageNumFormat by remember { mutableStateOf(PageNumberFormat.NUMBER_OF_TOTAL) }
    var pageNumStart by remember { mutableStateOf("1") }
    var imagesPageSize by remember { mutableStateOf(PdfPageSize.A4) }
    var pdfToImgFormat by remember { mutableStateOf(PdfImageFormat.PNG) }
    var pdfToImgDpi by remember { mutableIntStateOf(150) }
    var pdfToImgRange by remember { mutableStateOf("") }

    var pendingSaveOutput by remember { mutableStateOf<ToolOutput?>(null) }
    var appendNextPick by remember { mutableStateOf(false) }

    val openSinglePdf = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) vm.setPickedUris(context, listOf(uri), append = false)
    }

    val openMultiplePdfs = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) vm.setPickedUris(context, uris, append = appendNextPick)
    }

    val pickMultipleImages = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(maxItems = 50)
    ) { uris ->
        if (uris.isNotEmpty()) vm.setPickedUris(context, uris, append = appendNextPick)
    }

    val pickWatermarkImage = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) watermarkImageUri = uri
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

    fun launchPicker(append: Boolean) {
        appendNextPick = append
        when {
            tool.id == ToolIds.PDF_FROM_IMAGES -> {
                pickMultipleImages.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                )
            }

            tool.supportsMultipleInputs -> {
                openMultiplePdfs.launch(arrayOf("application/pdf"))
            }

            else -> {
                openSinglePdf.launch(arrayOf("application/pdf"))
            }
        }
    }

    fun runTool() {
        val selected = pickedFiles
        if (selected.isEmpty()) return
        val resolver = context.contentResolver
        val workspace = container.workspace

        vm.runWithWorkManager(jobPrefix = tool.id) { jobDir, onProgress ->
            when (tool.id) {
                ToolIds.PDF_MERGE -> {
                    val staged = selected.mapIndexed { idx, f ->
                        onProgress(idx * 0.25f / selected.size, "Reading ${f.displayName}…")
                        workspace.stageUriToFile(resolver, f.uri, jobDir, "input_$idx.pdf")
                    }
                    val out = File(jobDir, "merged.pdf")
                    val totalPages = PdfCoreEngine.merge(staged, out) { p ->
                        onProgress(0.25f + p * 0.75f, "Merging PDFs…")
                    }
                    LongJobResult(
                        outputPath = out.absolutePath,
                        displayName = "merged.pdf",
                        mimeType = "application/pdf",
                        summary = "${selected.size} files → $totalPages pages"
                    )
                }

                ToolIds.PDF_SPLIT -> {
                    val src = workspace.stageUriToFile(resolver, selected.first().uri, jobDir, "input.pdf")
                    if (splitEveryNMode) {
                        val outZip = File(jobDir, "split_parts.zip")
                        val count = PdfCoreEngine.splitEveryNPages(src, splitChunkSize, jobDir, outZip) { p ->
                            onProgress(p, "Splitting PDF…")
                        }
                        LongJobResult(
                            outputPath = outZip.absolutePath,
                            displayName = "split_parts.zip",
                            mimeType = "application/zip",
                            summary = "Created $count PDF files in archive"
                        )
                    } else {
                        val out = File(jobDir, "split.pdf")
                        val count = PdfCoreEngine.splitByRanges(src, splitRangeText, out) { p ->
                            onProgress(p, "Extracting pages…")
                        }
                        LongJobResult(
                            outputPath = out.absolutePath,
                            displayName = "split.pdf",
                            mimeType = "application/pdf",
                            summary = "Extracted $count pages"
                        )
                    }
                }

                ToolIds.PDF_COMPRESS -> {
                    val src = workspace.stageUriToFile(resolver, selected.first().uri, jobDir, "input.pdf")
                    val out = File(jobDir, "compressed.pdf")
                    val res = PdfVisualEngine.compress(src, compressPreset, out) { p ->
                        onProgress(p, "Optimizing PDF…")
                    }
                    val savedPct = if (res.originalBytes > 0) {
                        ((1.0 - res.compressedBytes.toDouble() / res.originalBytes.toDouble()) * 100.0)
                            .roundToInt()
                    } else 0
                    LongJobResult(
                        outputPath = out.absolutePath,
                        displayName = "compressed.pdf",
                        mimeType = "application/pdf",
                        summary = "${WorkWorkspace.formatBytes(res.originalBytes)} → ${
                            WorkWorkspace.formatBytes(res.compressedBytes)
                        } (${if (savedPct >= 0) "-$savedPct%" else "+${-savedPct}%"}, ${res.reencodedImages} images)"
                    )
                }

                ToolIds.PDF_PROTECT -> {
                    val src = workspace.stageUriToFile(resolver, selected.first().uri, jobDir, "input.pdf")
                    val out = File(jobDir, "protected.pdf")
                    PdfCoreEngine.protect(src, password, ownerPassword, out) { p ->
                        onProgress(p, "Encrypting PDF (AES-256)…")
                    }
                    LongJobResult(
                        outputPath = out.absolutePath,
                        displayName = "protected.pdf",
                        mimeType = "application/pdf",
                        summary = "Encrypted with AES-256 password"
                    )
                }

                ToolIds.PDF_UNLOCK -> {
                    val src = workspace.stageUriToFile(resolver, selected.first().uri, jobDir, "input.pdf")
                    val out = File(jobDir, "unlocked.pdf")
                    PdfCoreEngine.unlock(src, password, out) { p ->
                        onProgress(p, "Unlocking PDF…")
                    }
                    LongJobResult(
                        outputPath = out.absolutePath,
                        displayName = "unlocked.pdf",
                        mimeType = "application/pdf",
                        summary = "Password protection removed"
                    )
                }

                ToolIds.PDF_WATERMARK -> {
                    val src = workspace.stageUriToFile(resolver, selected.first().uri, jobDir, "input.pdf")
                    val wmImg = if (watermarkImageMode && watermarkImageUri != null) {
                        workspace.stageUriToFile(resolver, watermarkImageUri!!, jobDir, "wm.png")
                    } else null
                    val out = File(jobDir, "watermarked.pdf")
                    val typeface = runCatching {
                        ResourcesCompat.getFont(context, R.font.ibm_plex_sans_arabic_semibold)
                    }.getOrNull()
                    val pages = PdfVisualEngine.watermark(
                        input = src,
                        options = WatermarkOptions(
                            text = if (watermarkImageMode) "" else watermarkText,
                            imageFile = wmImg,
                            opacity = watermarkOpacity,
                            rotationDegrees = watermarkRotation,
                            position = watermarkPosition
                        ),
                        typeface = typeface,
                        output = out
                    ) { p -> onProgress(p, "Applying watermark…") }
                    LongJobResult(
                        outputPath = out.absolutePath,
                        displayName = "watermarked.pdf",
                        mimeType = "application/pdf",
                        summary = "Watermarked $pages pages"
                    )
                }

                ToolIds.PDF_PAGE_NUMBERS -> {
                    val src = workspace.stageUriToFile(resolver, selected.first().uri, jobDir, "input.pdf")
                    val out = File(jobDir, "numbered.pdf")
                    val startNum = pageNumStart.toIntOrNull()?.coerceAtLeast(1) ?: 1
                    val pages = PdfCoreEngine.addPageNumbers(
                        input = src,
                        options = PageNumberOptions(
                            position = pageNumPos,
                            format = pageNumFormat,
                            startNumber = startNum
                        ),
                        output = out,
                        fontStreamProvider = { context.resources.openRawResource(R.font.ibm_plex_sans_arabic_regular) }
                    ) { p -> onProgress(p, "Numbering pages…") }
                    LongJobResult(
                        outputPath = out.absolutePath,
                        displayName = "numbered.pdf",
                        mimeType = "application/pdf",
                        summary = "Numbered $pages pages"
                    )
                }

                ToolIds.PDF_FROM_IMAGES -> {
                    val staged = selected.mapIndexed { idx, f ->
                        onProgress(idx * 0.25f / selected.size, "Loading ${f.displayName}…")
                        workspace.stageUriToFile(resolver, f.uri, jobDir, "img_$idx.jpg")
                    }
                    val out = File(jobDir, "images.pdf")
                    val pages = PdfVisualEngine.imagesToPdf(
                        images = staged,
                        options = ImagesToPdfOptions(pageSize = imagesPageSize),
                        output = out
                    ) { p -> onProgress(0.25f + p * 0.75f, "Building PDF…") }
                    LongJobResult(
                        outputPath = out.absolutePath,
                        displayName = "images.pdf",
                        mimeType = "application/pdf",
                        summary = "Created $pages-page PDF"
                    )
                }

                ToolIds.PDF_TO_IMAGES -> {
                    val src = workspace.stageUriToFile(resolver, selected.first().uri, jobDir, "input.pdf")
                    val outZip = File(jobDir, "pdf_images.zip")
                    val res = PdfVisualEngine.pdfToImages(
                        input = src,
                        options = PdfToImagesOptions(
                            format = pdfToImgFormat,
                            dpi = pdfToImgDpi,
                            pageRangeSpec = pdfToImgRange
                        ),
                        workDir = jobDir,
                        outputZip = outZip
                    ) { p -> onProgress(p, "Rendering pages…") }
                    LongJobResult(
                        outputPath = res.outputFile.absolutePath,
                        displayName = res.outputFile.name,
                        mimeType = res.mimeType,
                        summary = "Rendered ${res.renderedCount} page(s) at $pdfToImgDpi DPI"
                    )
                }

                ToolIds.PDF_EXTRACT_TEXT -> {
                    val src = workspace.stageUriToFile(resolver, selected.first().uri, jobDir, "input.pdf")
                    val outTxt = File(jobDir, "extracted_text.txt")
                    val text = PdfCoreEngine.extractText(src, outTxt) { p ->
                        onProgress(p, "Extracting text…")
                    }
                    val summary = if (text.isBlank()) {
                        context.getString(R.string.pdf_extract_text_empty)
                    } else {
                        "${text.length} characters extracted"
                    }
                    LongJobResult(
                        outputPath = outTxt.absolutePath,
                        displayName = "extracted_text.txt",
                        mimeType = "text/plain",
                        summary = summary,
                        textPreview = text.ifBlank { null }
                    )
                }

                ToolIds.PDF_EXTRACT_IMAGES -> {
                    val src = workspace.stageUriToFile(resolver, selected.first().uri, jobDir, "input.pdf")
                    val outZip = File(jobDir, "extracted_images.zip")
                    val res = PdfCoreEngine.extractEmbeddedImages(src, jobDir, outZip) { p ->
                        onProgress(p, "Extracting embedded images…")
                    }
                    if (res.imageCount == 0) {
                        error(context.getString(R.string.pdf_extract_images_none))
                    }
                    LongJobResult(
                        outputPath = res.outputFile.absolutePath,
                        displayName = res.outputFile.name,
                        mimeType = res.mimeType,
                        summary = "Extracted ${res.imageCount} embedded image(s)"
                    )
                }

                else -> error("Unsupported tool ${tool.id}")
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
        onShareResult = { output ->
            FileExportHelper.shareFile(context, output.file, output.mimeType)
        },
        onSaveResult = { output ->
            pendingSaveOutput = output
            createDocument.launch(output.displayName)
        },
        onRunAgain = vm::reset,
        snackbarHostState = snackbarHostState,
        pickContent = {
            CalmCard {
                Text(
                    text = stringResource(tool.descriptionRes),
                    style = MaterialTheme.typography.bodyLarge
                )
                Spacer(modifier = Modifier.height(20.dp))
                Button(
                    onClick = { launchPicker(append = false) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Rounded.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        stringResource(
                            when {
                                tool.id == ToolIds.PDF_FROM_IMAGES -> R.string.action_pick_images
                                tool.supportsMultipleInputs -> R.string.action_pick_files
                                else -> R.string.action_pick_file
                            }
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
                ToolIds.PDF_MERGE -> {
                    Text(
                        text = stringResource(R.string.pdf_merge_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                ToolIds.PDF_SPLIT -> {
                    CalmCard {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = !splitEveryNMode,
                                onClick = { splitEveryNMode = false },
                                label = { Text(stringResource(R.string.pdf_split_mode_range)) }
                            )
                            FilterChip(
                                selected = splitEveryNMode,
                                onClick = { splitEveryNMode = true },
                                label = { Text(stringResource(R.string.pdf_split_mode_every)) }
                            )
                        }
                        Spacer(modifier = Modifier.height(12.dp))
                        if (!splitEveryNMode) {
                            OutlinedTextField(
                                value = splitRangeText,
                                onValueChange = { splitRangeText = it },
                                label = { Text(stringResource(R.string.pdf_range_label)) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                        } else {
                            Text(
                                text = "${stringResource(R.string.pdf_pages_per_split)}: $splitChunkSize",
                                style = MaterialTheme.typography.bodyMedium
                            )
                            Slider(
                                value = splitChunkSize.toFloat(),
                                onValueChange = { splitChunkSize = it.roundToInt().coerceAtLeast(1) },
                                valueRange = 1f..20f
                            )
                        }
                    }
                }

                ToolIds.PDF_COMPRESS -> {
                    CalmCard {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(
                                PdfCompressionPreset.HIGH_COMPRESSION to R.string.pdf_compress_high,
                                PdfCompressionPreset.BALANCED to R.string.pdf_compress_balanced,
                                PdfCompressionPreset.LIGHT to R.string.pdf_compress_light
                            ).forEach { (preset, labelRes) ->
                                FilterChip(
                                    selected = compressPreset == preset,
                                    onClick = { compressPreset = preset },
                                    label = { Text(stringResource(labelRes)) }
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = stringResource(R.string.pdf_compress_note),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                ToolIds.PDF_PROTECT, ToolIds.PDF_UNLOCK -> {
                    CalmCard {
                        OutlinedTextField(
                            value = password,
                            onValueChange = { password = it },
                            label = { Text(stringResource(R.string.pdf_password_label)) },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        if (tool.id == ToolIds.PDF_PROTECT) {
                            Spacer(modifier = Modifier.height(12.dp))
                            OutlinedTextField(
                                value = ownerPassword,
                                onValueChange = { ownerPassword = it },
                                label = { Text(stringResource(R.string.pdf_owner_password_label)) },
                                visualTransformation = PasswordVisualTransformation(),
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }

                ToolIds.PDF_WATERMARK -> {
                    CalmCard {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = !watermarkImageMode,
                                onClick = { watermarkImageMode = false },
                                label = { Text(stringResource(R.string.pdf_watermark_text_mode)) }
                            )
                            FilterChip(
                                selected = watermarkImageMode,
                                onClick = { watermarkImageMode = true },
                                label = { Text(stringResource(R.string.pdf_watermark_image_mode)) }
                            )
                        }
                        Spacer(modifier = Modifier.height(12.dp))
                        if (!watermarkImageMode) {
                            OutlinedTextField(
                                value = watermarkText,
                                onValueChange = { watermarkText = it },
                                label = { Text(stringResource(R.string.pdf_watermark_text_label)) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                        } else {
                            OutlinedButton(
                                onClick = {
                                    pickWatermarkImage.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                    )
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    watermarkImageUri?.let {
                                        WorkWorkspace.queryDisplayName(context.contentResolver, it)
                                    } ?: stringResource(R.string.pdf_watermark_pick_image)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(14.dp))
                        Text(
                            text = stringResource(R.string.pdf_opacity_label, (watermarkOpacity * 100).roundToInt()),
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Slider(
                            value = watermarkOpacity,
                            onValueChange = { watermarkOpacity = it },
                            valueRange = 0.08f..0.9f
                        )
                        Text(
                            text = stringResource(R.string.pdf_rotation_label, watermarkRotation.roundToInt()),
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Slider(
                            value = watermarkRotation,
                            onValueChange = { watermarkRotation = it },
                            valueRange = -90f..90f
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(
                                WatermarkPosition.CENTER to R.string.pdf_pos_center,
                                WatermarkPosition.TILED to R.string.pdf_pos_tiled,
                                WatermarkPosition.BOTTOM_END to R.string.pdf_pos_bottom_end
                            ).forEach { (pos, labelRes) ->
                                FilterChip(
                                    selected = watermarkPosition == pos,
                                    onClick = { watermarkPosition = pos },
                                    label = { Text(stringResource(labelRes)) }
                                )
                            }
                        }
                    }
                }

                ToolIds.PDF_PAGE_NUMBERS -> {
                    CalmCard {
                        Text(stringResource(R.string.pdf_page_num_pos_label), style = MaterialTheme.typography.labelLarge)
                        Spacer(modifier = Modifier.height(6.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(
                                PageNumberPosition.BOTTOM_CENTER to R.string.pdf_pos_bottom_center,
                                PageNumberPosition.BOTTOM_END to R.string.pdf_pos_bottom_end,
                                PageNumberPosition.BOTTOM_START to R.string.pdf_pos_bottom_start,
                                PageNumberPosition.TOP_CENTER to R.string.pdf_pos_top_center,
                                PageNumberPosition.TOP_END to R.string.pdf_pos_top_end,
                                PageNumberPosition.TOP_START to R.string.pdf_pos_top_start
                            ).forEach { (pos, labelRes) ->
                                FilterChip(
                                    selected = pageNumPos == pos,
                                    onClick = { pageNumPos = pos },
                                    label = { Text(stringResource(labelRes)) }
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(stringResource(R.string.pdf_page_num_format_label), style = MaterialTheme.typography.labelLarge)
                        Spacer(modifier = Modifier.height(6.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(
                                PageNumberFormat.NUMBER_ONLY to "1",
                                PageNumberFormat.NUMBER_OF_TOTAL to "1 / N",
                                PageNumberFormat.PAGE_X_OF_Y to "Page 1 of N"
                            ).forEach { (fmt, label) ->
                                FilterChip(
                                    selected = pageNumFormat == fmt,
                                    onClick = { pageNumFormat = fmt },
                                    label = { Text(label) }
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(12.dp))
                        OutlinedTextField(
                            value = pageNumStart,
                            onValueChange = { pageNumStart = it.filter(Char::isDigit).take(4) },
                            label = { Text(stringResource(R.string.pdf_page_num_start_label)) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                ToolIds.PDF_FROM_IMAGES -> {
                    CalmCard {
                        Text(stringResource(R.string.pdf_page_size_label), style = MaterialTheme.typography.labelLarge)
                        Spacer(modifier = Modifier.height(6.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(
                                PdfPageSize.A4 to R.string.pdf_page_size_a4,
                                PdfPageSize.LETTER to R.string.pdf_page_size_letter,
                                PdfPageSize.FIT_IMAGE to R.string.pdf_page_size_fit
                            ).forEach { (sz, labelRes) ->
                                FilterChip(
                                    selected = imagesPageSize == sz,
                                    onClick = { imagesPageSize = sz },
                                    label = { Text(stringResource(labelRes)) }
                                )
                            }
                        }
                    }
                }

                ToolIds.PDF_TO_IMAGES -> {
                    CalmCard {
                        Text(stringResource(R.string.pdf_image_format_label), style = MaterialTheme.typography.labelLarge)
                        Spacer(modifier = Modifier.height(6.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            PdfImageFormat.entries.forEach { fmt ->
                                FilterChip(
                                    selected = pdfToImgFormat == fmt,
                                    onClick = { pdfToImgFormat = fmt },
                                    label = { Text(fmt.name) }
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = stringResource(R.string.pdf_dpi_label, pdfToImgDpi),
                            style = MaterialTheme.typography.bodyMedium
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(150, 200, 300).forEach { dpi ->
                                FilterChip(
                                    selected = pdfToImgDpi == dpi,
                                    onClick = { pdfToImgDpi = dpi },
                                    label = { Text("$dpi DPI") }
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(12.dp))
                        OutlinedTextField(
                            value = pdfToImgRange,
                            onValueChange = { pdfToImgRange = it },
                            label = { Text(stringResource(R.string.pdf_range_label)) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                else -> Unit
            }

            val canRun = when (tool.id) {
                ToolIds.PDF_MERGE -> pickedFiles.size >= 2
                ToolIds.PDF_PROTECT, ToolIds.PDF_UNLOCK -> password.isNotBlank()
                ToolIds.PDF_WATERMARK -> if (watermarkImageMode) watermarkImageUri != null else watermarkText.isNotBlank()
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

@Composable
internal fun SelectedFilesCard(
    files: List<PickedFile>,
    allowMultiple: Boolean,
    onAddMore: () -> Unit,
    onMoveUp: (Int) -> Unit,
    onMoveDown: (Int) -> Unit,
    onRemove: (Int) -> Unit
) {
    CalmCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(R.string.pdf_selected_files, files.size),
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f)
            )
            if (allowMultiple) {
                OutlinedButton(onClick = onAddMore) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(stringResource(R.string.action_add_more))
                }
            }
        }
        Spacer(modifier = Modifier.height(10.dp))
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            files.forEachIndexed { idx, file ->
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = file.displayName,
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (file.sizeBytes >= 0) {
                                Text(
                                    text = WorkWorkspace.formatBytes(file.sizeBytes),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        if (allowMultiple && files.size > 1) {
                            IconButton(
                                onClick = { onMoveUp(idx) },
                                enabled = idx > 0,
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(
                                    Icons.Rounded.ArrowUpward,
                                    contentDescription = stringResource(R.string.action_move_up),
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            IconButton(
                                onClick = { onMoveDown(idx) },
                                enabled = idx < files.lastIndex,
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(
                                    Icons.Rounded.ArrowDownward,
                                    contentDescription = stringResource(R.string.action_move_down),
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                        IconButton(
                            onClick = { onRemove(idx) },
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(
                                Icons.Rounded.Close,
                                contentDescription = stringResource(R.string.action_remove),
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}
