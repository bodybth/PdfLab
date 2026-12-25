package com.pdflab.app.feature.image

import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PrivacyTip
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.pdflab.app.R
import com.pdflab.app.core.AppContainer
import com.pdflab.app.core.FileExportHelper
import com.pdflab.app.core.LongJobResult
import com.pdflab.app.core.WorkWorkspace
import com.pdflab.app.engine.image.BgOutputMode
import com.pdflab.app.engine.image.BgRemoveOptions
import com.pdflab.app.engine.image.CircleCropOptions
import com.pdflab.app.engine.image.GridSplitOptions
import com.pdflab.app.engine.image.IdCropRatio
import com.pdflab.app.engine.image.ImageBgRemoveEngine
import com.pdflab.app.engine.image.ImageCircleCropEngine
import com.pdflab.app.engine.image.ImageEngine
import com.pdflab.app.engine.image.ImageGridSplitEngine
import com.pdflab.app.engine.image.ImageMetadataEngine
import com.pdflab.app.engine.image.ImageMetadataReport
import com.pdflab.app.engine.image.ImageStitchEngine
import com.pdflab.app.engine.image.MlKitModuleProvisionState
import com.pdflab.app.engine.image.OutputImageFormat
import com.pdflab.app.engine.image.SplitMode
import com.pdflab.app.engine.image.StitchDirection
import com.pdflab.app.engine.image.StitchOptions
import com.pdflab.app.engine.image.SubjectSegmentationUnavailableException
import com.pdflab.app.feature.catalog.ToolDefinition
import com.pdflab.app.feature.pdf.SelectedFilesCard
import com.pdflab.app.ui.components.CalmCard
import com.pdflab.app.ui.components.ToolFlowScaffold
import com.pdflab.app.ui.components.ToolFlowViewModel
import com.pdflab.app.ui.components.ToolOutput
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.min
import kotlin.math.roundToInt

// ─────────────────────────────────────────────────────────────────────────────
// 1. Background Remover & ID Photo Maker (`image_bg_remove`)
// ─────────────────────────────────────────────────────────────────────────────

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ImageBgRemoveScreen(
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

    var mode by remember { mutableStateOf(BgOutputMode.TRANSPARENT_PNG) }
    var bgColor by remember { mutableIntStateOf(AndroidColor.WHITE) }
    var customHex by remember { mutableStateOf("#FFFFFF") }
    var cropRatio by remember { mutableStateOf(IdCropRatio.ORIGINAL) }
    var outputFormat by remember { mutableStateOf(OutputImageFormat.PNG) }
    var showOriginal by remember { mutableStateOf(false) }

    var sourcePreview by remember { mutableStateOf<Bitmap?>(null) }
    var cachedMask by remember { mutableStateOf<FloatArray?>(null) }
    var processedPreview by remember { mutableStateOf<Bitmap?>(null) }
    var isSegmenting by remember { mutableStateOf(false) }
    var moduleState by remember { mutableStateOf(MlKitModuleProvisionState.IDLE) }
    var unavailableNotice by remember { mutableStateOf<String?>(null) }
    var retryCounter by remember { mutableIntStateOf(0) }
    var pendingSaveOutput by remember { mutableStateOf<ToolOutput?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            sourcePreview?.recycle()
            processedPreview?.recycle()
        }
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
        ActivityResultContracts.CreateDocument("image/*")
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

    // Load preview bitmap, ensure ML Kit model is provisioned cleanly via ModuleInstall, then segment
    LaunchedEffect(pickedFiles, retryCounter) {
        val first = pickedFiles.firstOrNull()
        if (first == null) {
            sourcePreview?.recycle()
            sourcePreview = null
            processedPreview?.recycle()
            processedPreview = null
            cachedMask = null
            unavailableNotice = null
            moduleState = MlKitModuleProvisionState.IDLE
            return@LaunchedEffect
        }
        isSegmenting = true
        unavailableNotice = null
        cachedMask = null

        val decoded = withContext(Dispatchers.IO) {
            val tmpDir = container.workspace.createJobDir("bg_preview")
            try {
                val staged = container.workspace.stageUriToFile(
                    context.contentResolver,
                    first.uri,
                    tmpDir,
                    first.displayName.ifBlank { "input.jpg" }
                )
                ImageEngine.decodeImage(staged, maxDimension = 900)
            } catch (_: Throwable) {
                null
            } finally {
                container.workspace.cleanupJobDir(tmpDir)
            }
        }

        sourcePreview?.recycle()
        sourcePreview = decoded
        if (decoded == null) {
            unavailableNotice = context.getString(R.string.error_generic)
            moduleState = MlKitModuleProvisionState.UNAVAILABLE
            isSegmenting = false
            return@LaunchedEffect
        }

        // Provision on-device ML Kit module cleanly; show calm progress while downloading
        val ready = withContext(Dispatchers.IO) {
            ImageBgRemoveEngine.ensureSubjectSegmentationModule(context) { nextState ->
                moduleState = nextState
            }
        }
        if (!ready) {
            moduleState = MlKitModuleProvisionState.UNAVAILABLE
            unavailableNotice = context.getString(R.string.bg_remove_unavailable_notice)
            isSegmenting = false
            return@LaunchedEffect
        }

        val (mask, errMsg) = withContext(Dispatchers.IO) {
            try {
                ImageBgRemoveEngine.extractForegroundMaskMlKit(decoded) to null
            } catch (_: SubjectSegmentationUnavailableException) {
                null to context.getString(R.string.bg_remove_unavailable_notice)
            } catch (t: Throwable) {
                null to (t.message ?: context.getString(R.string.error_generic))
            }
        }
        cachedMask = mask
        unavailableNotice = errMsg
        if (errMsg != null) {
            moduleState = MlKitModuleProvisionState.UNAVAILABLE
        }
        isSegmenting = false
    }

    // Re-composite live preview instantly whenever mode/color/crop changes
    LaunchedEffect(sourcePreview, cachedMask, mode, bgColor, cropRatio) {
        val src = sourcePreview
        val mask = cachedMask
        if (src == null || mask == null) {
            processedPreview?.recycle()
            processedPreview = null
            return@LaunchedEffect
        }
        val composed = withContext(Dispatchers.Default) {
            ImageBgRemoveEngine.composeWithMask(
                source = src,
                confidenceMask = mask,
                options = BgRemoveOptions(
                    mode = mode,
                    backgroundColorArgb = bgColor,
                    cropRatio = cropRatio
                )
            )
        }
        processedPreview?.recycle()
        processedPreview = composed
    }

    val colorPresets = remember {
        listOf(
            AndroidColor.WHITE to R.string.bg_color_white,
            AndroidColor.rgb(43, 108, 176) to R.string.bg_color_passport_blue,
            AndroidColor.rgb(226, 232, 240) to R.string.bg_color_light_gray,
            AndroidColor.rgb(197, 48, 48) to R.string.bg_color_red
        )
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
            if (moduleState == MlKitModuleProvisionState.INSTALLING) {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(22.dp),
                            strokeWidth = 2.5.dp
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = stringResource(R.string.bg_remove_preparing_model_title),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = stringResource(R.string.bg_remove_preparing_model_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else if (unavailableNotice != null) {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(
                                Icons.Rounded.WarningAmber,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onErrorContainer
                            )
                            Text(
                                text = unavailableNotice.orEmpty(),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                        TextButton(onClick = { retryCounter++ }) {
                            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.action_retry))
                        }
                    }
                }
            }

            // Live Before / After preview
            CalmCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = stringResource(
                            if (showOriginal) R.string.bg_preview_before else R.string.bg_preview_after
                        ),
                        style = MaterialTheme.typography.labelLarge
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = stringResource(R.string.scan_compare),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Switch(
                            checked = showOriginal,
                            onCheckedChange = { showOriginal = it },
                            enabled = processedPreview != null
                        )
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(260.dp)
                        .clip(MaterialTheme.shapes.medium),
                    contentAlignment = Alignment.Center
                ) {
                    CheckerboardCanvas(modifier = Modifier.fillMaxSize())
                    val shown = if (showOriginal) sourcePreview else (processedPreview ?: sourcePreview)
                    if (shown != null) {
                        Image(
                            bitmap = shown.asImageBitmap(),
                            contentDescription = null,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                    if (isSegmenting) {
                        Surface(
                            shape = MaterialTheme.shapes.small,
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                Text(
                                    text = stringResource(R.string.bg_remove_analyzing),
                                    style = MaterialTheme.typography.labelMedium
                                )
                            }
                        }
                    }
                }
            }

            // Output mode & ID Photo options
            CalmCard {
                Text(stringResource(R.string.bg_output_mode_label), style = MaterialTheme.typography.labelLarge)
                Spacer(modifier = Modifier.height(6.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = mode == BgOutputMode.TRANSPARENT_PNG,
                        onClick = { mode = BgOutputMode.TRANSPARENT_PNG },
                        label = { Text(stringResource(R.string.bg_mode_transparent)) }
                    )
                    FilterChip(
                        selected = mode == BgOutputMode.SOLID_BACKGROUND,
                        onClick = { mode = BgOutputMode.SOLID_BACKGROUND },
                        label = { Text(stringResource(R.string.bg_mode_id_photo)) }
                    )
                }

                if (mode == BgOutputMode.SOLID_BACKGROUND) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(stringResource(R.string.bg_color_label), style = MaterialTheme.typography.labelLarge)
                    Spacer(modifier = Modifier.height(8.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        colorPresets.forEach { (argb, labelRes) ->
                            FilterChip(
                                selected = bgColor == argb,
                                onClick = {
                                    bgColor = argb
                                    customHex = String.format("#%06X", 0xFFFFFF and argb)
                                },
                                leadingIcon = {
                                    Box(
                                        modifier = Modifier
                                            .size(14.dp)
                                            .clip(CircleShape)
                                            .background(Color(argb))
                                            .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape)
                                    )
                                },
                                label = { Text(stringResource(labelRes)) }
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedTextField(
                        value = customHex,
                        onValueChange = { input ->
                            customHex = input.take(7)
                            runCatching {
                                if (customHex.startsWith("#") && customHex.length == 7) {
                                    bgColor = AndroidColor.parseColor(customHex)
                                }
                            }
                        },
                        label = { Text(stringResource(R.string.bg_custom_hex_label)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Spacer(modifier = Modifier.height(12.dp))
                    Text(stringResource(R.string.bg_id_crop_label), style = MaterialTheme.typography.labelLarge)
                    Spacer(modifier = Modifier.height(6.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(
                            IdCropRatio.ORIGINAL to R.string.bg_ratio_original,
                            IdCropRatio.MM_35X45 to R.string.bg_ratio_35x45,
                            IdCropRatio.CM_4X6 to R.string.bg_ratio_4x6,
                            IdCropRatio.SQUARE_1X1 to R.string.bg_ratio_1x1
                        ).forEach { (ratio, resId) ->
                            FilterChip(
                                selected = cropRatio == ratio,
                                onClick = { cropRatio = ratio },
                                label = { Text(stringResource(resId)) }
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))
                    Text(stringResource(R.string.img_format_label), style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(OutputImageFormat.PNG, OutputImageFormat.JPEG).forEach { fmt ->
                            FilterChip(
                                selected = outputFormat == fmt,
                                onClick = { outputFormat = fmt },
                                label = { Text(fmt.name) }
                            )
                        }
                    }
                }
            }

            Button(
                onClick = {
                    val picked = pickedFiles.firstOrNull() ?: return@Button
                    val effectiveFormat = if (mode == BgOutputMode.TRANSPARENT_PNG) {
                        OutputImageFormat.PNG
                    } else {
                        outputFormat
                    }
                    val opts = BgRemoveOptions(
                        mode = mode,
                        backgroundColorArgb = bgColor,
                        cropRatio = if (mode == BgOutputMode.SOLID_BACKGROUND) cropRatio else IdCropRatio.ORIGINAL,
                        format = effectiveFormat,
                        quality = 95
                    )
                    vm.runDirect(jobPrefix = tool.id) { jobDir, onProgress ->
                        val staged = container.workspace.stageUriToFile(
                            context.contentResolver,
                            picked.uri,
                            jobDir,
                            picked.displayName.ifBlank { "input.jpg" }
                        )
                        val outName = if (mode == BgOutputMode.TRANSPARENT_PNG) {
                            "cutout.png"
                        } else {
                            "id_photo.${effectiveFormat.extension}"
                        }
                        val outFile = File(jobDir, outName)
                        val summary = ImageBgRemoveEngine.process(
                            input = staged,
                            options = opts,
                            output = outFile
                        ) { p -> onProgress(p, context.getString(R.string.bg_remove_processing)) }
                        ToolOutput(
                            file = outFile,
                            displayName = outName,
                            mimeType = effectiveFormat.mimeType,
                            summary = "${summary.width} × ${summary.height} px • ${WorkWorkspace.formatBytes(summary.outputBytes)}"
                        )
                    }
                },
                enabled = pickedFiles.isNotEmpty() && !isSegmenting && unavailableNotice == null,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(stringResource(R.string.action_run))
            }
        }
    )
}

// ─────────────────────────────────────────────────────────────────────────────
// 2. Image Stitcher (`image_stitch`)
// ─────────────────────────────────────────────────────────────────────────────

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ImageStitchScreen(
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

    var direction by remember { mutableStateOf(StitchDirection.VERTICAL) }
    var spacingPx by remember { mutableIntStateOf(8) }
    var bgColor by remember { mutableIntStateOf(AndroidColor.WHITE) }
    var format by remember { mutableStateOf(OutputImageFormat.PNG) }
    var appendNext by remember { mutableStateOf(false) }
    var pendingSaveOutput by remember { mutableStateOf<ToolOutput?>(null) }
    var estimatedDims by remember { mutableStateOf<com.pdflab.app.engine.image.StitchDimensionsEstimate?>(null) }

    LaunchedEffect(pickedFiles, direction, spacingPx) {
        if (pickedFiles.size < 2) {
            estimatedDims = null
            return@LaunchedEffect
        }
        estimatedDims = withContext(Dispatchers.IO) {
            val tmpDir = container.workspace.createJobDir("stitch_est")
            try {
                val staged = pickedFiles.mapIndexed { idx, pf ->
                    container.workspace.stageUriToFile(
                        context.contentResolver,
                        pf.uri,
                        tmpDir,
                        "est_$idx.${pf.displayName.substringAfterLast('.', "jpg")}"
                    )
                }
                ImageStitchEngine.estimateOutputDimensions(
                    inputs = staged,
                    options = StitchOptions(direction = direction, spacingPx = spacingPx)
                )
            } catch (_: Throwable) {
                null
            } finally {
                container.workspace.cleanupJobDir(tmpDir)
            }
        }
    }

    val pickPhotos = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(maxItems = 25)
    ) { uris ->
        if (uris.isNotEmpty()) vm.setPickedUris(context, uris, append = appendNext)
    }

    val createDoc = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("image/*")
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
                    onClick = {
                        appendNext = false
                        pickPhotos.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Rounded.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.action_pick_files))
                }
            }
        },
        optionsContent = {
            SelectedFilesCard(
                files = pickedFiles,
                allowMultiple = true,
                onAddMore = {
                    appendNext = true
                    pickPhotos.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                },
                onMoveUp = { idx -> vm.movePickedFile(idx, idx - 1) },
                onMoveDown = { idx -> vm.movePickedFile(idx, idx + 1) },
                onRemove = vm::removePickedFile
            )

            estimatedDims?.let { est ->
                CalmCard {
                    Text(
                        text = stringResource(R.string.stitch_resolution_label),
                        style = MaterialTheme.typography.labelLarge
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = if (est.isPixelExactOneToOne) {
                            stringResource(R.string.stitch_resolution_value_exact, est.width, est.height)
                        } else {
                            stringResource(R.string.stitch_resolution_value, est.width, est.height)
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }

            CalmCard {
                Text(stringResource(R.string.stitch_direction_label), style = MaterialTheme.typography.labelLarge)
                Spacer(modifier = Modifier.height(6.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = direction == StitchDirection.VERTICAL,
                        onClick = { direction = StitchDirection.VERTICAL },
                        label = { Text(stringResource(R.string.stitch_vertical)) }
                    )
                    FilterChip(
                        selected = direction == StitchDirection.HORIZONTAL,
                        onClick = { direction = StitchDirection.HORIZONTAL },
                        label = { Text(stringResource(R.string.stitch_horizontal)) }
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))
                Text(stringResource(R.string.img_collage_spacing, spacingPx))
                Slider(
                    value = spacingPx.toFloat(),
                    onValueChange = { spacingPx = it.roundToInt() },
                    valueRange = 0f..32f
                )

                Spacer(modifier = Modifier.height(8.dp))
                Text(stringResource(R.string.bg_color_label), style = MaterialTheme.typography.labelLarge)
                Spacer(modifier = Modifier.height(6.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        AndroidColor.WHITE to R.string.bg_color_white,
                        AndroidColor.rgb(226, 232, 240) to R.string.bg_color_light_gray,
                        AndroidColor.BLACK to R.string.bg_color_black
                    ).forEach { (argb, resId) ->
                        FilterChip(
                            selected = bgColor == argb,
                            onClick = { bgColor = argb },
                            leadingIcon = {
                                Box(
                                    modifier = Modifier
                                        .size(14.dp)
                                        .clip(CircleShape)
                                        .background(Color(argb))
                                        .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape)
                                )
                            },
                            label = { Text(stringResource(resId)) }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                Text(stringResource(R.string.img_format_label), style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = format == OutputImageFormat.PNG,
                        onClick = { format = OutputImageFormat.PNG },
                        label = { Text(stringResource(R.string.stitch_format_png_lossless)) }
                    )
                    FilterChip(
                        selected = format == OutputImageFormat.JPEG,
                        onClick = { format = OutputImageFormat.JPEG },
                        label = { Text(stringResource(R.string.stitch_format_jpg_high)) }
                    )
                }
            }

            Button(
                onClick = {
                    val selected = pickedFiles
                    if (selected.size < 2) return@Button
                    val opts = StitchOptions(
                        direction = direction,
                        spacingPx = spacingPx,
                        backgroundColorArgb = bgColor,
                        format = format,
                        quality = 98
                    )
                    vm.runWithWorkManager(jobPrefix = tool.id) { jobDir, onProgress ->
                        val staged = selected.mapIndexed { idx, pf ->
                            container.workspace.stageUriToFile(
                                context.contentResolver,
                                pf.uri,
                                jobDir,
                                "stitch_$idx.${pf.displayName.substringAfterLast('.', "jpg")}"
                            )
                        }
                        val outName = "stitched.${format.extension}"
                        val outFile = File(jobDir, outName)
                        val res = ImageStitchEngine.stitch(staged, opts, outFile) { p ->
                            onProgress(p, context.getString(R.string.stitch_processing))
                        }
                        LongJobResult(
                            outputPath = outFile.absolutePath,
                            displayName = outName,
                            mimeType = format.mimeType,
                            summary = context.getString(
                                R.string.stitch_result_summary,
                                res.width,
                                res.height,
                                format.name,
                                WorkWorkspace.formatBytes(res.outputBytes)
                            )
                        )
                    }
                },
                enabled = pickedFiles.size >= 2,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(stringResource(R.string.action_run))
            }
        }
    )
}

// ─────────────────────────────────────────────────────────────────────────────
// 3. Image Grid & Carousel Splitter (`image_grid_split`)
// ─────────────────────────────────────────────────────────────────────────────

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ImageGridSplitScreen(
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

    var mode by remember { mutableStateOf(SplitMode.GRID) }
    var rows by remember { mutableIntStateOf(3) }
    var cols by remember { mutableIntStateOf(3) }
    var carouselSlides by remember { mutableIntStateOf(3) }
    var format by remember { mutableStateOf(OutputImageFormat.PNG) }
    var previewBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var generatedSlices by remember { mutableStateOf<List<File>>(emptyList()) }
    var pendingSaveOutput by remember { mutableStateOf<ToolOutput?>(null) }

    DisposableEffect(Unit) {
        onDispose { previewBitmap?.recycle() }
    }

    val pickPhoto = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            generatedSlices = emptyList()
            vm.setPickedUris(context, listOf(uri), append = false)
        }
    }

    val createDoc = rememberLauncherForActivityResult(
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

    LaunchedEffect(pickedFiles) {
        val first = pickedFiles.firstOrNull()
        if (first == null) {
            previewBitmap?.recycle()
            previewBitmap = null
            return@LaunchedEffect
        }
        val bmp = withContext(Dispatchers.IO) {
            val tmpDir = container.workspace.createJobDir("grid_preview")
            try {
                val staged = container.workspace.stageUriToFile(
                    context.contentResolver,
                    first.uri,
                    tmpDir,
                    first.displayName.ifBlank { "img.jpg" }
                )
                ImageEngine.decodeImage(staged, maxDimension = 1000)
            } catch (_: Throwable) {
                null
            } finally {
                container.workspace.cleanupJobDir(tmpDir)
            }
        }
        previewBitmap?.recycle()
        previewBitmap = bmp
    }

    val effectiveRows = if (mode == SplitMode.CAROUSEL) 1 else rows
    val effectiveCols = if (mode == SplitMode.CAROUSEL) carouselSlides else cols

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
        onRunAgain = {
            generatedSlices = emptyList()
            vm.reset()
        },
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
            }
        },
        optionsContent = {
            // Live image preview with crisp cut-line overlay
            previewBitmap?.let { bmp ->
                val aspect = (bmp.width.toFloat() / bmp.height.coerceAtLeast(1).toFloat()).coerceIn(0.45f, 2.2f)
                CalmCard {
                    Text(
                        text = stringResource(R.string.grid_split_preview_title, effectiveRows * effectiveCols),
                        style = MaterialTheme.typography.labelLarge
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(aspect)
                            .clip(MaterialTheme.shapes.medium)
                    ) {
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = null,
                            contentScale = ContentScale.FillBounds,
                            modifier = Modifier.fillMaxSize()
                        )
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val strokeW = 2.5.dp.toPx()
                            for (c in 1 until effectiveCols) {
                                val x = size.width * (c.toFloat() / effectiveCols.toFloat())
                                drawLine(Color.Black.copy(alpha = 0.55f), Offset(x, 0f), Offset(x, size.height), strokeW + 2f)
                                drawLine(Color.White, Offset(x, 0f), Offset(x, size.height), strokeW)
                            }
                            for (r in 1 until effectiveRows) {
                                val y = size.height * (r.toFloat() / effectiveRows.toFloat())
                                drawLine(Color.Black.copy(alpha = 0.55f), Offset(0f, y), Offset(size.width, y), strokeW + 2f)
                                drawLine(Color.White, Offset(0f, y), Offset(size.width, y), strokeW)
                            }
                            drawRect(
                                color = Color.White.copy(alpha = 0.85f),
                                topLeft = Offset.Zero,
                                size = size,
                                style = Stroke(width = 2.dp.toPx())
                            )
                        }
                    }
                }
            }

            CalmCard {
                Text(stringResource(R.string.grid_split_mode_label), style = MaterialTheme.typography.labelLarge)
                Spacer(modifier = Modifier.height(6.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = mode == SplitMode.GRID,
                        onClick = { mode = SplitMode.GRID },
                        label = { Text(stringResource(R.string.grid_split_mode_grid)) }
                    )
                    FilterChip(
                        selected = mode == SplitMode.CAROUSEL,
                        onClick = { mode = SplitMode.CAROUSEL },
                        label = { Text(stringResource(R.string.grid_split_mode_carousel)) }
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))
                if (mode == SplitMode.GRID) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = rows == 2 && cols == 2,
                            onClick = { rows = 2; cols = 2 },
                            label = { Text("2×2") }
                        )
                        FilterChip(
                            selected = rows == 3 && cols == 3,
                            onClick = { rows = 3; cols = 3 },
                            label = { Text("3×3") }
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(stringResource(R.string.grid_split_rows_label, rows))
                    Slider(
                        value = rows.toFloat(),
                        onValueChange = { rows = it.roundToInt() },
                        valueRange = 1f..5f,
                        steps = 3
                    )
                    Text(stringResource(R.string.grid_split_cols_label, cols))
                    Slider(
                        value = cols.toFloat(),
                        onValueChange = { cols = it.roundToInt() },
                        valueRange = 1f..5f,
                        steps = 3
                    )
                } else {
                    Text(stringResource(R.string.grid_split_slides_label), style = MaterialTheme.typography.labelLarge)
                    Spacer(modifier = Modifier.height(6.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(2, 3, 4, 5).forEach { count ->
                            FilterChip(
                                selected = carouselSlides == count,
                                onClick = { carouselSlides = count },
                                label = { Text(stringResource(R.string.grid_split_slide_count, count)) }
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                Text(stringResource(R.string.img_format_label), style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(OutputImageFormat.PNG, OutputImageFormat.JPEG).forEach { fmt ->
                        FilterChip(
                            selected = format == fmt,
                            onClick = { format = fmt },
                            label = { Text(fmt.name) }
                        )
                    }
                }
            }

            if (generatedSlices.isNotEmpty()) {
                CalmCard {
                    Text(
                        text = stringResource(R.string.grid_split_save_individual),
                        style = MaterialTheme.typography.labelLarge
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    generatedSlices.forEach { slice ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = slice.name,
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(
                                onClick = {
                                    pendingSaveOutput = ToolOutput(slice, slice.name, format.mimeType)
                                    createDoc.launch(slice.name)
                                }
                            ) {
                                Text(stringResource(R.string.action_save))
                            }
                        }
                    }
                }
            }

            Button(
                onClick = {
                    val picked = pickedFiles.firstOrNull() ?: return@Button
                    val opts = GridSplitOptions(
                        mode = mode,
                        rows = rows,
                        cols = cols,
                        carouselSlides = carouselSlides,
                        format = format,
                        quality = 94
                    )
                    vm.runDirect(jobPrefix = tool.id) { jobDir, onProgress ->
                        val staged = container.workspace.stageUriToFile(
                            context.contentResolver,
                            picked.uri,
                            jobDir,
                            picked.displayName.ifBlank { "input.jpg" }
                        )
                        val outZip = File(jobDir, "slices_${effectiveRows}x${effectiveCols}.zip")
                        val res = ImageGridSplitEngine.split(staged, opts, jobDir, outZip) { p ->
                            onProgress(p, context.getString(R.string.grid_split_processing))
                        }
                        generatedSlices = res.sliceFiles
                        ToolOutput(
                            file = res.zipFile,
                            displayName = res.zipFile.name,
                            mimeType = "application/zip",
                            summary = context.getString(
                                R.string.grid_split_summary,
                                res.sliceFiles.size,
                                WorkWorkspace.formatBytes(res.zipFile.length())
                            ),
                            textPreview = res.sliceFiles.joinToString("\n") { it.name }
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
// 4. Profile Picture Circle Crop (`image_circle_crop`)
// ─────────────────────────────────────────────────────────────────────────────

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ImageCircleCropScreen(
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

    var previewBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var zoomScale by remember { mutableFloatStateOf(1f) }
    var centerXFraction by remember { mutableFloatStateOf(0.5f) }
    var centerYFraction by remember { mutableFloatStateOf(0.5f) }
    var showBorder by remember { mutableStateOf(false) }
    var borderThickness by remember { mutableFloatStateOf(0.03f) }
    var borderColor by remember { mutableIntStateOf(AndroidColor.WHITE) }
    var outputSize by remember { mutableIntStateOf(512) }
    var viewportSize by remember { mutableStateOf(IntSize.Zero) }
    var pendingSaveOutput by remember { mutableStateOf<ToolOutput?>(null) }

    DisposableEffect(Unit) {
        onDispose { previewBitmap?.recycle() }
    }

    val pickPhoto = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            zoomScale = 1f
            centerXFraction = 0.5f
            centerYFraction = 0.5f
            vm.setPickedUris(context, listOf(uri), append = false)
        }
    }

    val createDoc = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("image/png")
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
        val first = pickedFiles.firstOrNull()
        if (first == null) {
            previewBitmap?.recycle()
            previewBitmap = null
            return@LaunchedEffect
        }
        val bmp = withContext(Dispatchers.IO) {
            val tmpDir = container.workspace.createJobDir("circle_preview")
            try {
                val staged = container.workspace.stageUriToFile(
                    context.contentResolver,
                    first.uri,
                    tmpDir,
                    first.displayName.ifBlank { "avatar.jpg" }
                )
                ImageEngine.decodeImage(staged, maxDimension = 1200)
            } catch (_: Throwable) {
                null
            } finally {
                container.workspace.cleanupJobDir(tmpDir)
            }
        }
        previewBitmap?.recycle()
        previewBitmap = bmp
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
            }
        },
        optionsContent = {
            // Interactive gesture-isolated circular crop stage
            previewBitmap?.let { bmp ->
                CalmCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = stringResource(R.string.circle_crop_hint),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(
                            onClick = {
                                zoomScale = 1f
                                centerXFraction = 0.5f
                                centerYFraction = 0.5f
                            }
                        ) {
                            Text(stringResource(R.string.circle_crop_reset))
                        }
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(1f)
                            .clip(MaterialTheme.shapes.medium)
                            .background(Color(0xFF15181C))
                            .onSizeChanged { viewportSize = it }
                            .pointerInput(bmp) {
                                awaitEachGesture {
                                    awaitFirstDown(requireUnconsumed = false)
                                    do {
                                        val event = awaitPointerEvent()
                                        val zoomDelta = event.calculateZoom()
                                        val panDelta = event.calculatePan()
                                        event.changes.forEach { change ->
                                            if (change.pressed) change.consume()
                                        }
                                        val newZoom = (zoomScale * zoomDelta).coerceIn(1f, 5f)
                                        zoomScale = newZoom

                                        val minBmpDim = min(bmp.width, bmp.height).toFloat()
                                        val viewSide = min(viewportSize.width, viewportSize.height)
                                            .coerceAtLeast(1)
                                            .toFloat()
                                        val cropSide = minBmpDim / newZoom
                                        val pxPerViewPx = cropSide / viewSide

                                        val halfX = (cropSide / 2f) / bmp.width.coerceAtLeast(1).toFloat()
                                        val halfY = (cropSide / 2f) / bmp.height.coerceAtLeast(1).toFloat()

                                        val dxFrac = -(panDelta.x * pxPerViewPx) / bmp.width.coerceAtLeast(1).toFloat()
                                        val dyFrac = -(panDelta.y * pxPerViewPx) / bmp.height.coerceAtLeast(1).toFloat()

                                        centerXFraction = (centerXFraction + dxFrac)
                                            .coerceIn(halfX.coerceAtMost(0.5f), (1f - halfX).coerceAtLeast(0.5f))
                                        centerYFraction = (centerYFraction + dyFrac)
                                            .coerceIn(halfY.coerceAtMost(0.5f), (1f - halfY).coerceAtLeast(0.5f))
                                    } while (event.changes.any { it.pressed })
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        // Compute visual transform matching CircleCropEngine crop region exactly
                        val minBmpDim = min(bmp.width, bmp.height).toFloat()
                        val cropSide = minBmpDim / zoomScale
                        val viewSide = min(viewportSize.width, viewportSize.height).toFloat()
                        val displayScale = if (viewSide > 0f) {
                            (bmp.width.toFloat() / cropSide) * (viewSide / maxOf(viewportSize.width, 1).toFloat())
                        } else {
                            1f
                        }
                        val bmpAspect = bmp.width.toFloat() / bmp.height.coerceAtLeast(1).toFloat()
                        val baseW = if (bmpAspect >= 1f) viewSide * bmpAspect else viewSide
                        val baseH = if (bmpAspect >= 1f) viewSide else viewSide / bmpAspect
                        val scaledW = baseW * zoomScale
                        val scaledH = baseH * zoomScale
                        val tx = (0.5f - centerXFraction) * scaledW
                        val ty = (0.5f - centerYFraction) * scaledH

                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    scaleX = zoomScale * if (bmpAspect > 1f) 1f else 1f
                                    scaleY = zoomScale
                                    translationX = tx
                                    translationY = ty
                                }
                        )

                        // Dark scrim with crisp circular cutout + optional border ring
                        Canvas(
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                        ) {
                            drawRect(Color.Black.copy(alpha = 0.6f))
                            val radius = min(size.width, size.height) / 2f
                            drawCircle(
                                color = Color.Transparent,
                                radius = radius,
                                center = Offset(size.width / 2f, size.height / 2f),
                                blendMode = BlendMode.Clear
                            )
                            if (showBorder) {
                                val sw = (min(size.width, size.height) * borderThickness).coerceAtLeast(2f)
                                drawCircle(
                                    color = Color(borderColor),
                                    radius = radius - sw / 2f,
                                    center = Offset(size.width / 2f, size.height / 2f),
                                    style = Stroke(width = sw)
                                )
                            } else {
                                drawCircle(
                                    color = Color.White.copy(alpha = 0.85f),
                                    radius = radius - 1.dp.toPx(),
                                    center = Offset(size.width / 2f, size.height / 2f),
                                    style = Stroke(width = 1.5.dp.toPx())
                                )
                            }
                        }
                    }
                }
            }

            // Border & Resolution options
            CalmCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(stringResource(R.string.circle_crop_border_toggle), style = MaterialTheme.typography.labelLarge)
                    Switch(checked = showBorder, onCheckedChange = { showBorder = it })
                }

                if (showBorder) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(stringResource(R.string.circle_crop_border_thickness, (borderThickness * 100).roundToInt()))
                    Slider(
                        value = borderThickness,
                        onValueChange = { borderThickness = it },
                        valueRange = 0.01f..0.08f
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(
                            AndroidColor.WHITE to R.string.bg_color_white,
                            AndroidColor.rgb(45, 106, 79) to R.string.circle_border_sage,
                            AndroidColor.rgb(43, 108, 176) to R.string.bg_color_passport_blue,
                            AndroidColor.rgb(217, 119, 6) to R.string.circle_border_gold,
                            AndroidColor.BLACK to R.string.bg_color_black
                        ).forEach { (argb, resId) ->
                            FilterChip(
                                selected = borderColor == argb,
                                onClick = { borderColor = argb },
                                leadingIcon = {
                                    Box(
                                        modifier = Modifier
                                            .size(14.dp)
                                            .clip(CircleShape)
                                            .background(Color(argb))
                                            .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape)
                                    )
                                },
                                label = { Text(stringResource(resId)) }
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
                Text(stringResource(R.string.circle_crop_resolution_label), style = MaterialTheme.typography.labelLarge)
                Spacer(modifier = Modifier.height(6.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(512, 1024).forEach { sz ->
                        FilterChip(
                            selected = outputSize == sz,
                            onClick = { outputSize = sz },
                            label = { Text("${sz}×${sz} px") }
                        )
                    }
                }
            }

            Button(
                onClick = {
                    val picked = pickedFiles.firstOrNull() ?: return@Button
                    val opts = CircleCropOptions(
                        centerXFraction = centerXFraction,
                        centerYFraction = centerYFraction,
                        zoomScale = zoomScale,
                        outputSizePx = outputSize,
                        showBorder = showBorder,
                        borderThicknessFraction = borderThickness,
                        borderColorArgb = borderColor
                    )
                    vm.runWithWorkManager(jobPrefix = tool.id) { jobDir, onProgress ->
                        val staged = container.workspace.stageUriToFile(
                            context.contentResolver,
                            picked.uri,
                            jobDir,
                            picked.displayName.ifBlank { "avatar.jpg" }
                        )
                        val outName = "profile_avatar_${outputSize}.png"
                        val outFile = File(jobDir, outName)
                        val res = ImageCircleCropEngine.cropCircle(staged, opts, outFile) { p ->
                            onProgress(p, context.getString(R.string.circle_crop_processing))
                        }
                        LongJobResult(
                            outputPath = outFile.absolutePath,
                            displayName = outName,
                            mimeType = "image/png",
                            summary = "${res.width} × ${res.height} px PNG • ${WorkWorkspace.formatBytes(res.outputBytes)}"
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
// 5. EXIF & Metadata Viewer / Stripper (`image_metadata`)
// ─────────────────────────────────────────────────────────────────────────────

@Composable
fun ImageMetadataScreen(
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

    var report by remember { mutableStateOf<ImageMetadataReport?>(null) }
    var loadingReport by remember { mutableStateOf(false) }
    var pendingSaveOutput by remember { mutableStateOf<ToolOutput?>(null) }

    val openDoc = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) vm.setPickedUris(context, listOf(uri), append = false)
    }

    val pickPhoto = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) vm.setPickedUris(context, listOf(uri), append = false)
    }

    val createDoc = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("image/*")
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
        val first = pickedFiles.firstOrNull()
        if (first == null) {
            report = null
            return@LaunchedEffect
        }
        loadingReport = true
        report = withContext(Dispatchers.IO) {
            val tmpDir = container.workspace.createJobDir("exif_inspect")
            try {
                val staged = container.workspace.stageUriToFile(
                    context.contentResolver,
                    first.uri,
                    tmpDir,
                    first.displayName.ifBlank { "photo.jpg" }
                )
                ImageMetadataEngine.inspect(staged)
            } catch (_: Throwable) {
                null
            } finally {
                container.workspace.cleanupJobDir(tmpDir)
            }
        }
        loadingReport = false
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
        onRunAgain = {
            report = null
            vm.reset()
        },
        snackbarHostState = snackbarHostState,
        pickContent = {
            CalmCard {
                Text(stringResource(tool.descriptionRes), style = MaterialTheme.typography.bodyLarge)
                Spacer(modifier = Modifier.height(20.dp))
                Button(
                    onClick = { openDoc.launch(arrayOf("image/*")) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Rounded.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.img_pick_from_files))
                }
                Spacer(modifier = Modifier.height(10.dp))
                OutlinedButton(
                    onClick = { pickPhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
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
                allowMultiple = false,
                onAddMore = {},
                onMoveUp = {},
                onMoveDown = {},
                onRemove = vm::removePickedFile
            )

            if (loadingReport) {
                Box(modifier = Modifier.fillMaxWidth().padding(20.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(modifier = Modifier.size(28.dp))
                }
            }

            report?.let { r ->
                // Highlighted Privacy Warning if GPS location tags exist
                if (r.hasGpsWarning) {
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.errorContainer,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.4f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.WarningAmber,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    text = stringResource(R.string.exif_gps_warning_title),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onErrorContainer
                                )
                                Text(
                                    text = stringResource(
                                        R.string.exif_gps_warning_desc,
                                        r.gpsCoordinates.orEmpty()
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer
                                )
                            }
                        }
                    }
                }

                MetadataSectionCard(
                    title = stringResource(R.string.exif_section_dimensions),
                    entries = r.dimensionsAndFormat
                )
                if (r.cameraAndLens.isNotEmpty()) {
                    MetadataSectionCard(
                        title = stringResource(R.string.exif_section_camera),
                        entries = r.cameraAndLens
                    )
                }
                if (r.dateTime.isNotEmpty()) {
                    MetadataSectionCard(
                        title = stringResource(R.string.exif_section_datetime),
                        entries = r.dateTime
                    )
                }
                if (r.exposureAndIso.isNotEmpty()) {
                    MetadataSectionCard(
                        title = stringResource(R.string.exif_section_exposure),
                        entries = r.exposureAndIso
                    )
                }
                if (r.totalExifTags == 0) {
                    CalmCard {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                Icons.Rounded.PrivacyTip,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = stringResource(R.string.exif_no_tags_clean),
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }
                }
            }

            Button(
                onClick = {
                    val picked = pickedFiles.firstOrNull() ?: return@Button
                    vm.runWithWorkManager(jobPrefix = tool.id) { jobDir, onProgress ->
                        val staged = container.workspace.stageUriToFile(
                            context.contentResolver,
                            picked.uri,
                            jobDir,
                            picked.displayName.ifBlank { "photo.jpg" }
                        )
                        val ext = staged.extension.lowercase()
                        val targetFormat = when (ext) {
                            "png" -> OutputImageFormat.PNG
                            "webp" -> OutputImageFormat.WEBP
                            else -> OutputImageFormat.JPEG
                        }
                        val base = picked.displayName.substringBeforeLast('.').ifBlank { "photo" }
                        val outName = "${base}_clean.${targetFormat.extension}"
                        val outFile = File(jobDir, outName)
                        val res = ImageMetadataEngine.stripAllMetadata(
                            input = staged,
                            output = outFile,
                            format = targetFormat,
                            quality = 95
                        ) { p -> onProgress(p, context.getString(R.string.exif_stripping_status)) }
                        LongJobResult(
                            outputPath = outFile.absolutePath,
                            displayName = outName,
                            mimeType = targetFormat.mimeType,
                            summary = context.getString(
                                R.string.exif_stripped_summary,
                                res.width,
                                res.height,
                                WorkWorkspace.formatBytes(res.outputBytes)
                            )
                        )
                    }
                },
                enabled = pickedFiles.isNotEmpty(),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Rounded.PrivacyTip, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(stringResource(R.string.exif_strip_all_action))
            }
        }
    )
}

@Composable
private fun MetadataSectionCard(
    title: String,
    entries: List<Pair<String, String>>
) {
    CalmCard {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary
        )
        Spacer(modifier = Modifier.height(8.dp))
        entries.forEachIndexed { idx, (k, v) ->
            if (idx > 0) {
                HorizontalDivider(
                    modifier = Modifier.padding(vertical = 6.dp),
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = k,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(end = 12.dp)
                )
                Text(
                    text = v,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
internal fun CheckerboardCanvas(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val tile = 10.dp.toPx()
        val light = Color(0xFFF1F5F4)
        val dark = Color(0xFFDDE4E2)
        val cols = (size.width / tile).toInt() + 1
        val rows = (size.height / tile).toInt() + 1
        for (r in 0 until rows) {
            for (c in 0 until cols) {
                drawRect(
                    color = if ((r + c) % 2 == 0) light else dark,
                    topLeft = Offset(c * tile, r * tile),
                    size = Size(tile, tile)
                )
            }
        }
    }
}
