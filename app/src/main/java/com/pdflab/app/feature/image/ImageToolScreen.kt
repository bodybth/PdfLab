package com.pdflab.app.feature.image

import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.res.ResourcesCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.pdflab.app.R
import com.pdflab.app.core.AppContainer
import com.pdflab.app.core.FileExportHelper
import com.pdflab.app.core.LongJobResult
import com.pdflab.app.core.WorkWorkspace
import com.pdflab.app.engine.image.BatchImageOptions
import com.pdflab.app.engine.image.CollageAspect
import com.pdflab.app.engine.image.CollageOptions
import com.pdflab.app.engine.image.ImageEngine
import com.pdflab.app.engine.image.ImageWatermarkOptions
import com.pdflab.app.engine.image.NormalizedCropRect
import com.pdflab.app.engine.image.OcrEngine
import com.pdflab.app.engine.image.OcrLanguage
import com.pdflab.app.engine.image.OutputImageFormat
import com.pdflab.app.engine.image.ResizeMode
import com.pdflab.app.engine.image.ResizeOptions
import com.pdflab.app.engine.pdf.WatermarkPosition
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
import kotlin.math.hypot
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ImageToolScreen(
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

    // Shared / per-tool option state
    var format by remember { mutableStateOf(OutputImageFormat.JPEG) }
    var quality by remember { mutableIntStateOf(85) }
    var compressLimitEdge by remember { mutableStateOf(false) }
    var compressMaxEdge by remember { mutableIntStateOf(1920) }

    var resizeMode by remember { mutableStateOf(ResizeMode.PERCENT) }
    var resizePercent by remember { mutableIntStateOf(50) }
    var resizeWidth by remember { mutableStateOf("1080") }
    var resizeHeight by remember { mutableStateOf("1080") }
    var keepAspect by remember { mutableStateOf(true) }
    var resizeMaxEdge by remember { mutableIntStateOf(1600) }

    var cropRect by remember { mutableStateOf(NormalizedCropRect(0.1f, 0.1f, 0.9f, 0.9f)) }
    var rotationDeg by remember { mutableIntStateOf(0) }
    var flipH by remember { mutableStateOf(false) }
    var flipV by remember { mutableStateOf(false) }

    var batchStripExif by remember { mutableStateOf(true) }
    var batchLimitEdge by remember { mutableStateOf(false) }
    var batchMaxEdge by remember { mutableIntStateOf(1920) }

    var exifTags by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var previewBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var previewDir by remember { mutableStateOf<File?>(null) }

    var wmImageMode by remember { mutableStateOf(false) }
    var wmText by remember { mutableStateOf("PdfLab") }
    var wmImageUri by remember { mutableStateOf<Uri?>(null) }
    var wmOpacity by remember { mutableFloatStateOf(0.4f) }
    var wmAngle by remember { mutableFloatStateOf(-20f) }
    var wmPos by remember { mutableStateOf(WatermarkPosition.BOTTOM_END) }

    var collageSpacing by remember { mutableIntStateOf(16) }
    var collageAspect by remember { mutableStateOf(CollageAspect.SQUARE) }
    var collageBgColor by remember { mutableIntStateOf(AndroidColor.WHITE) }

    var ocrLang by remember { mutableStateOf(OcrLanguage.ENGLISH_AND_ARABIC) }
    var ocrPreprocess by remember { mutableStateOf(true) }

    var pendingSaveOutput by remember { mutableStateOf<ToolOutput?>(null) }
    var appendNextPick by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        onDispose {
            previewBitmap?.recycle()
            container.workspace.cleanupJobDir(previewDir)
        }
    }

    val pickSingleImage = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) vm.setPickedUris(context, listOf(uri), append = false)
    }

    val pickMultipleImages = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(
            maxItems = if (tool.id == ToolIds.IMG_COLLAGE) 9 else 50
        )
    ) { uris ->
        if (uris.isNotEmpty()) vm.setPickedUris(context, uris, append = appendNextPick)
    }

    val pickWatermarkOverlay = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) wmImageUri = uri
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

    // Load preview or EXIF summary for interactive single-image tools
    LaunchedEffect(pickedFiles, tool.id) {
        val picked = pickedFiles.firstOrNull() ?: return@LaunchedEffect
        val needsPreview = tool.id in setOf(ToolIds.IMG_CROP, ToolIds.IMG_ROTATE)
        val needsExif = tool.id == ToolIds.IMG_STRIP_EXIF
        if (!needsPreview && !needsExif) return@LaunchedEffect

        runCatching {
            withContext(Dispatchers.IO) {
                container.workspace.cleanupJobDir(previewDir)
                val dir = container.workspace.createJobDir("img_preview")
                previewDir = dir
                val f = container.workspace.stageUriToFile(context.contentResolver, picked.uri, dir, "preview.jpg")
                val tags = if (needsExif) ImageEngine.inspectExif(f) else emptyMap()
                val bmp = if (needsPreview) ImageEngine.decodeImage(f, maxDimension = 1000) else null
                tags to bmp
            }
        }.onSuccess { (tags, bmp) ->
            exifTags = tags
            previewBitmap?.recycle()
            previewBitmap = bmp
        }
    }

    fun launchPicker(append: Boolean) {
        appendNextPick = append
        val req = PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
        if (tool.supportsMultipleInputs) {
            pickMultipleImages.launch(req)
        } else {
            pickSingleImage.launch(req)
        }
    }

    fun runTool() {
        val selected = pickedFiles
        if (selected.isEmpty()) return
        val resolver = context.contentResolver
        val workspace = container.workspace

        vm.runWithWorkManager(jobPrefix = tool.id) { jobDir, onProgress ->
            when (tool.id) {
                ToolIds.IMG_CONVERT -> {
                    val src = workspace.stageUriToFile(resolver, selected.first().uri, jobDir, "input.img")
                    val outName = "converted.${format.extension}"
                    val out = File(jobDir, outName)
                    val res = ImageEngine.convert(src, format, quality, out) { p ->
                        onProgress(p, "Converting to ${format.name}…")
                    }
                    LongJobResult(
                        outputPath = out.absolutePath,
                        displayName = outName,
                        mimeType = format.mimeType,
                        summary = "${res.width}×${res.height} • ${WorkWorkspace.formatBytes(res.originalBytes)} → ${
                            WorkWorkspace.formatBytes(res.outputBytes)
                        }"
                    )
                }

                ToolIds.IMG_COMPRESS -> {
                    val src = workspace.stageUriToFile(resolver, selected.first().uri, jobDir, "input.img")
                    val outName = "compressed.${format.extension}"
                    val out = File(jobDir, outName)
                    val res = ImageEngine.compress(
                        input = src,
                        format = format,
                        quality = quality,
                        maxEdge = if (compressLimitEdge) compressMaxEdge else null,
                        output = out
                    ) { p -> onProgress(p, "Compressing image…") }
                    val savedPct = if (res.originalBytes > 0) {
                        ((1.0 - res.outputBytes.toDouble() / res.originalBytes.toDouble()) * 100.0).roundToInt()
                    } else 0
                    LongJobResult(
                        outputPath = out.absolutePath,
                        displayName = outName,
                        mimeType = format.mimeType,
                        summary = "${WorkWorkspace.formatBytes(res.originalBytes)} → ${
                            WorkWorkspace.formatBytes(res.outputBytes)
                        } (${if (savedPct >= 0) "-$savedPct%" else "+${-savedPct}%"} • ${res.width}×${res.height})"
                    )
                }

                ToolIds.IMG_RESIZE -> {
                    val src = workspace.stageUriToFile(resolver, selected.first().uri, jobDir, "input.img")
                    val outName = "resized.${format.extension}"
                    val out = File(jobDir, outName)
                    val res = ImageEngine.resize(
                        input = src,
                        options = ResizeOptions(
                            mode = resizeMode,
                            percent = resizePercent,
                            targetWidth = resizeWidth.toIntOrNull() ?: 1080,
                            targetHeight = resizeHeight.toIntOrNull() ?: 1080,
                            keepAspect = keepAspect,
                            maxEdge = resizeMaxEdge,
                            format = format,
                            quality = quality
                        ),
                        output = out
                    ) { p -> onProgress(p, "Resizing image…") }
                    LongJobResult(
                        outputPath = out.absolutePath,
                        displayName = outName,
                        mimeType = format.mimeType,
                        summary = "Resized to ${res.width}×${res.height} px"
                    )
                }

                ToolIds.IMG_CROP -> {
                    val src = workspace.stageUriToFile(resolver, selected.first().uri, jobDir, "input.img")
                    val outName = "cropped.${format.extension}"
                    val out = File(jobDir, outName)
                    val res = ImageEngine.crop(src, cropRect, format, quality, out) { p ->
                        onProgress(p, "Cropping image…")
                    }
                    LongJobResult(
                        outputPath = out.absolutePath,
                        displayName = outName,
                        mimeType = format.mimeType,
                        summary = "Cropped to ${res.width}×${res.height} px"
                    )
                }

                ToolIds.IMG_ROTATE -> {
                    val src = workspace.stageUriToFile(resolver, selected.first().uri, jobDir, "input.img")
                    val outName = "rotated.${format.extension}"
                    val out = File(jobDir, outName)
                    val res = ImageEngine.rotateFlip(src, rotationDeg, flipH, flipV, format, quality, out) { p ->
                        onProgress(p, "Applying transform…")
                    }
                    LongJobResult(
                        outputPath = out.absolutePath,
                        displayName = outName,
                        mimeType = format.mimeType,
                        summary = "Saved ${res.width}×${res.height} px"
                    )
                }

                ToolIds.IMG_BATCH -> {
                    val staged = selected.mapIndexed { idx, f ->
                        onProgress(idx * 0.25f / selected.size, "Loading ${f.displayName}…")
                        workspace.stageUriToFile(resolver, f.uri, jobDir, "batch_$idx.img")
                    }
                    val outZip = File(jobDir, "batch_images.zip")
                    val count = ImageEngine.batchProcess(
                        inputs = staged,
                        options = BatchImageOptions(
                            format = format,
                            quality = quality,
                            maxEdge = if (batchLimitEdge) batchMaxEdge else null,
                            stripExif = batchStripExif
                        ),
                        workDir = jobDir,
                        outputZip = outZip
                    ) { p -> onProgress(0.25f + p * 0.75f, "Processing images…") }
                    LongJobResult(
                        outputPath = outZip.absolutePath,
                        displayName = "batch_images.zip",
                        mimeType = "application/zip",
                        summary = "Processed $count image(s) to ${format.name}"
                    )
                }

                ToolIds.IMG_STRIP_EXIF -> {
                    val src = workspace.stageUriToFile(resolver, selected.first().uri, jobDir, "input.img")
                    val outName = "clean.${format.extension}"
                    val out = File(jobDir, outName)
                    val res = ImageEngine.stripExif(src, out, format, quality = 95) { p ->
                        onProgress(p, "Removing metadata…")
                    }
                    LongJobResult(
                        outputPath = out.absolutePath,
                        displayName = outName,
                        mimeType = format.mimeType,
                        summary = "EXIF & GPS metadata removed (${res.width}×${res.height})"
                    )
                }

                ToolIds.IMG_WATERMARK -> {
                    val src = workspace.stageUriToFile(resolver, selected.first().uri, jobDir, "input.img")
                    val overlay = if (wmImageMode && wmImageUri != null) {
                        workspace.stageUriToFile(resolver, wmImageUri!!, jobDir, "wm.png")
                    } else null
                    val outName = "watermarked.${format.extension}"
                    val out = File(jobDir, outName)
                    val typeface = runCatching {
                        ResourcesCompat.getFont(context, R.font.ibm_plex_sans_arabic_semibold)
                    }.getOrNull()
                    val res = ImageEngine.watermark(
                        input = src,
                        options = ImageWatermarkOptions(
                            text = if (wmImageMode) "" else wmText,
                            overlayImage = overlay,
                            opacity = wmOpacity,
                            rotationDegrees = wmAngle,
                            position = wmPos,
                            format = format,
                            quality = quality
                        ),
                        typeface = typeface,
                        output = out
                    ) { p -> onProgress(p, "Applying watermark…") }
                    LongJobResult(
                        outputPath = out.absolutePath,
                        displayName = outName,
                        mimeType = format.mimeType,
                        summary = "Watermarked (${res.width}×${res.height})"
                    )
                }

                ToolIds.IMG_COLLAGE -> {
                    val staged = selected.take(9).mapIndexed { idx, f ->
                        onProgress(idx * 0.25f / selected.size, "Loading ${f.displayName}…")
                        workspace.stageUriToFile(resolver, f.uri, jobDir, "col_$idx.img")
                    }
                    val outName = "collage.${format.extension}"
                    val out = File(jobDir, outName)
                    val res = ImageEngine.collage(
                        inputs = staged,
                        options = CollageOptions(
                            spacingPx = collageSpacing,
                            backgroundColor = collageBgColor,
                            aspect = collageAspect,
                            format = format,
                            quality = quality
                        ),
                        output = out
                    ) { p -> onProgress(0.25f + p * 0.75f, "Building collage…") }
                    LongJobResult(
                        outputPath = out.absolutePath,
                        displayName = outName,
                        mimeType = format.mimeType,
                        summary = "${staged.size} photos → ${res.width}×${res.height} px"
                    )
                }

                ToolIds.IMG_OCR -> {
                    val src = workspace.stageUriToFile(resolver, selected.first().uri, jobDir, "ocr.img")
                    val outTxt = File(jobDir, "ocr_text.txt")
                    val text = OcrEngine.recognizeFile(
                        context = context,
                        inputImage = src,
                        language = ocrLang,
                        preprocess = ocrPreprocess,
                        outputTxt = outTxt
                    ) { p -> onProgress(p, "Running offline OCR (${ocrLang.tessCode})…") }
                    LongJobResult(
                        outputPath = outTxt.absolutePath,
                        displayName = "ocr_text.txt",
                        mimeType = "text/plain",
                        summary = if (text.isBlank()) {
                            context.getString(R.string.img_ocr_empty)
                        } else {
                            "${text.length} characters recognized (${ocrLang.tessCode})"
                        },
                        textPreview = text.ifBlank { null }
                    )
                }

                else -> error("Unsupported image tool: ${tool.id}")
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
            rotationDeg = 0
            flipH = false
            flipV = false
            cropRect = NormalizedCropRect(0.1f, 0.1f, 0.9f, 0.9f)
            vm.reset()
        },
        snackbarHostState = snackbarHostState,
        pickContent = {
            CalmCard {
                Text(stringResource(tool.descriptionRes), style = MaterialTheme.typography.bodyLarge)
                if (tool.id == ToolIds.IMG_CONVERT) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = stringResource(R.string.img_heic_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(modifier = Modifier.height(20.dp))
                Button(
                    onClick = { launchPicker(append = false) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Rounded.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        stringResource(
                            if (tool.supportsMultipleInputs) R.string.action_pick_images else R.string.action_pick_file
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
                ToolIds.IMG_CONVERT -> {
                    FormatAndQualityCard(format, quality, { format = it }, { quality = it })
                }

                ToolIds.IMG_COMPRESS -> {
                    CalmCard {
                        FormatAndQualityContent(format, quality, { format = it }, { quality = it })
                        Spacer(modifier = Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = stringResource(R.string.img_batch_resize_toggle),
                                modifier = Modifier.weight(1f)
                            )
                            Switch(checked = compressLimitEdge, onCheckedChange = { compressLimitEdge = it })
                        }
                        if (compressLimitEdge) {
                            Text(stringResource(R.string.img_max_edge_label, compressMaxEdge))
                            Slider(
                                value = compressMaxEdge.toFloat(),
                                onValueChange = { compressMaxEdge = it.roundToInt() },
                                valueRange = 640f..3840f
                            )
                        }
                    }
                }

                ToolIds.IMG_RESIZE -> {
                    CalmCard {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(
                                ResizeMode.PERCENT to R.string.img_resize_mode_percent,
                                ResizeMode.EXACT to R.string.img_resize_mode_exact,
                                ResizeMode.MAX_EDGE to R.string.img_resize_mode_max
                            ).forEach { (m, labelRes) ->
                                FilterChip(
                                    selected = resizeMode == m,
                                    onClick = { resizeMode = m },
                                    label = { Text(stringResource(labelRes)) }
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(12.dp))
                        when (resizeMode) {
                            ResizeMode.PERCENT -> {
                                Text(stringResource(R.string.img_percent_label, resizePercent))
                                Slider(
                                    value = resizePercent.toFloat(),
                                    onValueChange = { resizePercent = it.roundToInt() },
                                    valueRange = 10f..200f
                                )
                            }

                            ResizeMode.EXACT -> {
                                OutlinedTextField(
                                    value = resizeWidth,
                                    onValueChange = { resizeWidth = it.filter(Char::isDigit).take(4) },
                                    label = { Text(stringResource(R.string.img_width_label)) },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(stringResource(R.string.img_keep_aspect), modifier = Modifier.weight(1f))
                                    Switch(checked = keepAspect, onCheckedChange = { keepAspect = it })
                                }
                                if (!keepAspect) {
                                    OutlinedTextField(
                                        value = resizeHeight,
                                        onValueChange = { resizeHeight = it.filter(Char::isDigit).take(4) },
                                        label = { Text(stringResource(R.string.img_height_label)) },
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            }

                            ResizeMode.MAX_EDGE -> {
                                Text(stringResource(R.string.img_max_edge_label, resizeMaxEdge))
                                Slider(
                                    value = resizeMaxEdge.toFloat(),
                                    onValueChange = { resizeMaxEdge = it.roundToInt() },
                                    valueRange = 320f..3840f
                                )
                            }
                        }
                    }
                    FormatAndQualityCard(format, quality, { format = it }, { quality = it })
                }

                ToolIds.IMG_CROP -> {
                    CalmCard {
                        previewBitmap?.let { bmp ->
                            CropOverlayBox(
                                bitmap = bmp,
                                rect = cropRect,
                                onRectChange = { cropRect = it }
                            )
                            Spacer(modifier = Modifier.height(12.dp))
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = false,
                                onClick = { cropRect = NormalizedCropRect(0.05f, 0.05f, 0.95f, 0.95f) },
                                label = { Text(stringResource(R.string.img_crop_free)) }
                            )
                            listOf("1:1" to 1f, "4:3" to (4f / 3f), "16:9" to (16f / 9f), "3:4" to (3f / 4f))
                                .forEach { (label, ratio) ->
                                    FilterChip(
                                        selected = false,
                                        onClick = {
                                            val bmp = previewBitmap
                                            if (bmp != null) {
                                                val imgRatio = bmp.width.toFloat() / bmp.height.coerceAtLeast(1).toFloat()
                                                val rel = ratio / imgRatio
                                                val w = if (rel > 1f) 0.86f else (0.86f * rel).coerceIn(0.2f, 0.9f)
                                                val h = if (rel > 1f) (0.86f / rel).coerceIn(0.2f, 0.9f) else 0.86f
                                                cropRect = NormalizedCropRect(
                                                    left = (1f - w) / 2f,
                                                    top = (1f - h) / 2f,
                                                    right = (1f + w) / 2f,
                                                    bottom = (1f + h) / 2f
                                                )
                                            }
                                        },
                                        label = { Text(label) }
                                    )
                                }
                        }
                    }
                    FormatAndQualityCard(format, quality, { format = it }, { quality = it })
                }

                ToolIds.IMG_ROTATE -> {
                    CalmCard {
                        previewBitmap?.let { bmp ->
                            val ratio = bmp.width.toFloat() / bmp.height.coerceAtLeast(1).toFloat()
                            Image(
                                bitmap = bmp.asImageBitmap(),
                                contentDescription = null,
                                contentScale = ContentScale.Fit,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(ratio.coerceIn(0.6f, 1.8f))
                                    .graphicsLayer(
                                        rotationZ = rotationDeg.toFloat(),
                                        scaleX = if (flipH) -1f else 1f,
                                        scaleY = if (flipV) -1f else 1f
                                    )
                            )
                            Spacer(modifier = Modifier.height(12.dp))
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { rotationDeg = (rotationDeg + 270) % 360 }) {
                                Text(stringResource(R.string.img_rotate_left))
                            }
                            OutlinedButton(onClick = { rotationDeg = (rotationDeg + 90) % 360 }) {
                                Text(stringResource(R.string.img_rotate_right))
                            }
                            FilterChip(
                                selected = flipH,
                                onClick = { flipH = !flipH },
                                label = { Text(stringResource(R.string.img_flip_h)) }
                            )
                            FilterChip(
                                selected = flipV,
                                onClick = { flipV = !flipV },
                                label = { Text(stringResource(R.string.img_flip_v)) }
                            )
                        }
                    }
                    FormatAndQualityCard(format, quality, { format = it }, { quality = it })
                }

                ToolIds.IMG_BATCH -> {
                    CalmCard {
                        FormatAndQualityContent(format, quality, { format = it }, { quality = it })
                        Spacer(modifier = Modifier.height(10.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(stringResource(R.string.img_batch_strip_exif), modifier = Modifier.weight(1f))
                            Switch(checked = batchStripExif, onCheckedChange = { batchStripExif = it })
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(stringResource(R.string.img_batch_resize_toggle), modifier = Modifier.weight(1f))
                            Switch(checked = batchLimitEdge, onCheckedChange = { batchLimitEdge = it })
                        }
                        if (batchLimitEdge) {
                            Text(stringResource(R.string.img_max_edge_label, batchMaxEdge))
                            Slider(
                                value = batchMaxEdge.toFloat(),
                                onValueChange = { batchMaxEdge = it.roundToInt() },
                                valueRange = 640f..3840f
                            )
                        }
                    }
                }

                ToolIds.IMG_STRIP_EXIF -> {
                    CalmCard {
                        Text(stringResource(R.string.img_exif_detected), style = MaterialTheme.typography.titleSmall)
                        Spacer(modifier = Modifier.height(8.dp))
                        if (exifTags.isEmpty()) {
                            Text(
                                text = stringResource(R.string.img_exif_none),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            exifTags.forEach { (k, v) ->
                                Text(
                                    text = "$k: $v",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }

                ToolIds.IMG_WATERMARK -> {
                    CalmCard {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = !wmImageMode,
                                onClick = { wmImageMode = false },
                                label = { Text(stringResource(R.string.pdf_watermark_text_mode)) }
                            )
                            FilterChip(
                                selected = wmImageMode,
                                onClick = { wmImageMode = true },
                                label = { Text(stringResource(R.string.pdf_watermark_image_mode)) }
                            )
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        if (!wmImageMode) {
                            OutlinedTextField(
                                value = wmText,
                                onValueChange = { wmText = it },
                                label = { Text(stringResource(R.string.pdf_watermark_text_label)) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                        } else {
                            OutlinedButton(
                                onClick = {
                                    pickWatermarkOverlay.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                    )
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    wmImageUri?.let {
                                        WorkWorkspace.queryDisplayName(context.contentResolver, it)
                                    } ?: stringResource(R.string.pdf_watermark_pick_image)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(stringResource(R.string.pdf_opacity_label, (wmOpacity * 100).roundToInt()))
                        Slider(value = wmOpacity, onValueChange = { wmOpacity = it }, valueRange = 0.1f..0.95f)
                        Text(stringResource(R.string.pdf_rotation_label, wmAngle.roundToInt()))
                        Slider(value = wmAngle, onValueChange = { wmAngle = it }, valueRange = -90f..90f)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(
                                WatermarkPosition.BOTTOM_END to R.string.pdf_pos_bottom_end,
                                WatermarkPosition.CENTER to R.string.pdf_pos_center,
                                WatermarkPosition.TILED to R.string.pdf_pos_tiled
                            ).forEach { (p, labelRes) ->
                                FilterChip(
                                    selected = wmPos == p,
                                    onClick = { wmPos = p },
                                    label = { Text(stringResource(labelRes)) }
                                )
                            }
                        }
                    }
                }

                ToolIds.IMG_COLLAGE -> {
                    CalmCard {
                        Text(
                            text = stringResource(R.string.img_collage_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(stringResource(R.string.img_collage_aspect), style = MaterialTheme.typography.labelLarge)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            CollageAspect.entries.forEach { a ->
                                FilterChip(
                                    selected = collageAspect == a,
                                    onClick = { collageAspect = a },
                                    label = { Text(a.label) }
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(stringResource(R.string.img_collage_spacing, collageSpacing))
                        Slider(
                            value = collageSpacing.toFloat(),
                            onValueChange = { collageSpacing = it.roundToInt() },
                            valueRange = 0f..48f
                        )
                        Text(stringResource(R.string.img_collage_bg), style = MaterialTheme.typography.labelLarge)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(
                                AndroidColor.WHITE to "White",
                                AndroidColor.rgb(246, 247, 245) to "Stone",
                                AndroidColor.rgb(213, 228, 220) to "Sage",
                                AndroidColor.rgb(26, 32, 30) to "Charcoal"
                            ).forEach { (c, label) ->
                                FilterChip(
                                    selected = collageBgColor == c,
                                    onClick = { collageBgColor = c },
                                    label = { Text(label) }
                                )
                            }
                        }
                    }
                }

                ToolIds.IMG_OCR -> {
                    CalmCard {
                        Text(stringResource(R.string.img_ocr_lang_label), style = MaterialTheme.typography.labelLarge)
                        Spacer(modifier = Modifier.height(6.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(
                                OcrLanguage.ENGLISH_AND_ARABIC to R.string.img_ocr_lang_both,
                                OcrLanguage.ENGLISH to R.string.img_ocr_lang_en,
                                OcrLanguage.ARABIC to R.string.img_ocr_lang_ar
                            ).forEach { (lang, labelRes) ->
                                FilterChip(
                                    selected = ocrLang == lang,
                                    onClick = { ocrLang = lang },
                                    label = { Text(stringResource(labelRes)) }
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(stringResource(R.string.img_ocr_preprocess), modifier = Modifier.weight(1f))
                            Switch(checked = ocrPreprocess, onCheckedChange = { ocrPreprocess = it })
                        }
                    }
                }
            }

            val canRun = when (tool.id) {
                ToolIds.IMG_COLLAGE -> pickedFiles.size in 2..9
                ToolIds.IMG_WATERMARK -> if (wmImageMode) wmImageUri != null else wmText.isNotBlank()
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
private fun FormatAndQualityCard(
    format: OutputImageFormat,
    quality: Int,
    onFormatChange: (OutputImageFormat) -> Unit,
    onQualityChange: (Int) -> Unit
) {
    CalmCard {
        FormatAndQualityContent(format, quality, onFormatChange, onQualityChange)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FormatAndQualityContent(
    format: OutputImageFormat,
    quality: Int,
    onFormatChange: (OutputImageFormat) -> Unit,
    onQualityChange: (Int) -> Unit
) {
    Text(stringResource(R.string.pdf_image_format_label), style = MaterialTheme.typography.labelLarge)
    Spacer(modifier = Modifier.height(6.dp))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutputImageFormat.entries.forEach { fmt ->
            FilterChip(
                selected = format == fmt,
                onClick = { onFormatChange(fmt) },
                label = { Text(fmt.name) }
            )
        }
    }
    if (format != OutputImageFormat.PNG) {
        Spacer(modifier = Modifier.height(10.dp))
        Text(stringResource(R.string.img_quality_label, quality))
        Slider(
            value = quality.toFloat(),
            onValueChange = { onQualityChange(it.roundToInt()) },
            valueRange = 20f..100f
        )
    }
}

@Composable
private fun CropOverlayBox(
    bitmap: Bitmap,
    rect: NormalizedCropRect,
    onRectChange: (NormalizedCropRect) -> Unit
) {
    val ratio = bitmap.width.toFloat() / bitmap.height.coerceAtLeast(1).toFloat()
    var activeCorner by remember { mutableIntStateOf(-1) }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(ratio.coerceIn(0.55f, 1.8f))
    ) {
        Image(
            bitmap = bitmap.asImageBitmap(),
            contentDescription = null,
            contentScale = ContentScale.FillBounds,
            modifier = Modifier.fillMaxSize()
        )
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(rect) {
                    detectDragGestures(
                        onDragStart = { pos ->
                            val corners = listOf(
                                Offset(rect.left * size.width, rect.top * size.height),
                                Offset(rect.right * size.width, rect.top * size.height),
                                Offset(rect.right * size.width, rect.bottom * size.height),
                                Offset(rect.left * size.width, rect.bottom * size.height)
                            )
                            var best = -1
                            var minDist = 90f
                            corners.forEachIndexed { idx, c ->
                                val d = hypot(c.x - pos.x, c.y - pos.y)
                                if (d < minDist) {
                                    minDist = d
                                    best = idx
                                }
                            }
                            activeCorner = best
                        },
                        onDrag = { change, _ ->
                            if (activeCorner < 0) return@detectDragGestures
                            change.consume()
                            val nx = (change.position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                            val ny = (change.position.y / size.height.coerceAtLeast(1)).coerceIn(0f, 1f)
                            val minSpan = 0.08f
                            onRectChange(
                                when (activeCorner) {
                                    0 -> rect.copy(
                                        left = nx.coerceAtMost(rect.right - minSpan),
                                        top = ny.coerceAtMost(rect.bottom - minSpan)
                                    )

                                    1 -> rect.copy(
                                        right = nx.coerceAtLeast(rect.left + minSpan),
                                        top = ny.coerceAtMost(rect.bottom - minSpan)
                                    )

                                    2 -> rect.copy(
                                        right = nx.coerceAtLeast(rect.left + minSpan),
                                        bottom = ny.coerceAtLeast(rect.top + minSpan)
                                    )

                                    else -> rect.copy(
                                        left = nx.coerceAtMost(rect.right - minSpan),
                                        bottom = ny.coerceAtLeast(rect.top + minSpan)
                                    )
                                }
                            )
                        },
                        onDragEnd = { activeCorner = -1 },
                        onDragCancel = { activeCorner = -1 }
                    )
                }
        ) {
            val left = rect.left * size.width
            val top = rect.top * size.height
            val w = (rect.right - rect.left) * size.width
            val h = (rect.bottom - rect.top) * size.height
            drawRect(
                color = Color(0x334E6B5C),
                topLeft = Offset(left, top),
                size = Size(w, h)
            )
            drawRect(
                color = Color(0xFF4E6B5C),
                topLeft = Offset(left, top),
                size = Size(w, h),
                style = Stroke(width = 4f)
            )
            listOf(
                Offset(left, top),
                Offset(left + w, top),
                Offset(left + w, top + h),
                Offset(left, top + h)
            ).forEach { corner ->
                drawCircle(color = Color.White, radius = 15f, center = corner)
                drawCircle(color = Color(0xFF4E6B5C), radius = 11f, center = corner)
            }
        }
    }
}
