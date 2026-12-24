package com.pdflab.app.feature.pdf

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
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
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Crop
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FlashAuto
import androidx.compose.material.icons.rounded.FlashOff
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Rotate90DegreesCw
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.pdflab.app.R
import com.pdflab.app.core.AppContainer
import com.pdflab.app.core.FileExportHelper
import com.pdflab.app.core.LongJobResult
import com.pdflab.app.engine.image.OcrLanguage
import com.pdflab.app.engine.pdf.DocumentQuad
import com.pdflab.app.engine.pdf.DocumentScanEngine
import com.pdflab.app.engine.pdf.NormPoint
import com.pdflab.app.engine.pdf.PdfPageSize
import com.pdflab.app.engine.pdf.PdfVisualEngine
import com.pdflab.app.engine.pdf.ScanFilter
import com.pdflab.app.engine.pdf.ScanQualityPreset
import com.pdflab.app.engine.pdf.ScannedPdfOptions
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
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.hypot
import kotlin.math.roundToInt

private data class ScannedPageItem(
    val id: String = UUID.randomUUID().toString().take(8),
    val rawFile: File,
    val processedFile: File,
    val quad: DocumentQuad,
    val filter: ScanFilter,
    val rotationDegrees: Int = 0,
    val thumbnail: Bitmap
)

private enum class ScannerFlashMode {
    OFF,
    AUTO,
    ON
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PdfScanScreen(
    tool: ToolDefinition,
    container: AppContainer,
    isFavorite: Boolean,
    onToggleFavorite: () -> Unit,
    onBack: () -> Unit,
    onOpenPdfInViewer: ((File, String) -> Unit)? = null
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val vm: ToolFlowViewModel = viewModel(
        key = "vm_${tool.id}",
        factory = ToolFlowViewModel.factory(container, tool.id)
    )
    val flowState by vm.flowState.collectAsStateWithLifecycle()
    val pickedFiles by vm.pickedFiles.collectAsStateWithLifecycle()

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var showCamera by remember { mutableStateOf(false) }
    var autoCaptureEnabled by remember { mutableStateOf(true) }
    var flashMode by remember { mutableStateOf(ScannerFlashMode.AUTO) }
    var boundCamera by remember { mutableStateOf<Camera?>(null) }
    var imageCapture by remember { mutableStateOf<ImageCapture?>(null) }

    // Live camera document edge overlay state
    var liveQuad by remember { mutableStateOf<DocumentQuad?>(null) }
    var liveStabilityFraction by remember { mutableStateOf(0f) }

    val analysisExecutor = remember { Executors.newSingleThreadExecutor() }
    val isCapturing = remember { AtomicBoolean(false) }
    val stableFrameCount = remember { AtomicInteger(0) }
    val lastAutoCaptureMs = remember { AtomicLong(0L) }
    val lastDetectedQuadRef = remember { mutableStateOf<DocumentQuad?>(null) }

    val scanSessionDir = remember { container.workspace.createJobDir("scan_session") }

    // Page currently open in interactive perspective & filter editor
    var editingExistingPageId by remember { mutableStateOf<String?>(null) }
    var editingRawFile by remember { mutableStateOf<File?>(null) }
    var editingBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var editingQuad by remember { mutableStateOf(DocumentQuad()) }
    var editingFilter by remember { mutableStateOf(ScanFilter.MAGIC_COLOR) }
    var editingRotation by remember { mutableIntStateOf(0) }
    var filterPreviewBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var showFilteredPreview by remember { mutableStateOf(false) }

    // Multi-page session tray
    val scannedPages = remember { mutableStateListOf<ScannedPageItem>() }

    // Export options
    var searchableOcr by remember { mutableStateOf(false) }
    var ocrLanguage by remember { mutableStateOf(OcrLanguage.ENGLISH_AND_ARABIC) }
    var pageSize by remember { mutableStateOf(PdfPageSize.A4) }
    var qualityPreset by remember { mutableStateOf(ScanQualityPreset.BALANCED) }

    var pendingSaveOutput by remember { mutableStateOf<ToolOutput?>(null) }

    fun recycleEditorBitmaps() {
        editingBitmap = null
        filterPreviewBitmap = null
        editingRawFile = null
        editingExistingPageId = null
        showFilteredPreview = false
    }

    suspend fun renderProcessedPage(
        rawFile: File,
        quad: DocumentQuad,
        filter: ScanFilter,
        rotationDegrees: Int,
        pageId: String
    ): Pair<File, Bitmap> = withContext(Dispatchers.IO) {
        val rawBmp = PdfVisualEngine.decodeExifBitmap(rawFile, maxDimension = 2200)
        val warped = DocumentScanEngine.perspectiveWarp(
            source = rawBmp,
            quad = quad,
            maxOutputEdge = 2200,
            rotationDegrees = rotationDegrees
        )
        rawBmp.recycle()
        val filtered = DocumentScanEngine.applyFilter(warped, filter)
        warped.recycle()

        val outFile = File(scanSessionDir, "scan_${pageId}_${System.currentTimeMillis()}.jpg")
        outFile.outputStream().use { out ->
            filtered.compress(Bitmap.CompressFormat.JPEG, 90, out)
        }
        val thumbScale = 280f / filtered.width.coerceAtLeast(1).toFloat()
        val thumb = Bitmap.createScaledBitmap(
            filtered,
            280,
            (filtered.height * thumbScale).roundToInt().coerceAtLeast(1),
            true
        )
        if (thumb !== filtered) filtered.recycle()
        outFile to thumb
    }

    fun openRawPhotoInEditor(rawFile: File, initialQuad: DocumentQuad? = null, existing: ScannedPageItem? = null) {
        scope.launch {
            val (bmp, quad) = withContext(Dispatchers.IO) {
                val decoded = PdfVisualEngine.decodeExifBitmap(rawFile, maxDimension = 1800)
                val q = initialQuad ?: DocumentScanEngine.suggestDocumentQuad(decoded)
                decoded to q
            }
            editingBitmap = bmp
            editingRawFile = rawFile
            editingQuad = quad
            editingFilter = existing?.filter ?: ScanFilter.MAGIC_COLOR
            editingRotation = existing?.rotationDegrees ?: 0
            editingExistingPageId = existing?.id
            showFilteredPreview = false
            filterPreviewBitmap = null
            showCamera = false
            vm.goToOptions()
        }
    }

    fun triggerShutterCapture() {
        val capture = imageCapture ?: return
        if (!isCapturing.compareAndSet(false, true)) return
        val photoFile = File(scanSessionDir, "cap_${System.currentTimeMillis()}.jpg")
        val outputOptions = ImageCapture.OutputFileOptions.Builder(photoFile).build()
        val capturedQuadHint = liveQuad
        capture.takePicture(
            outputOptions,
            ContextCompat.getMainExecutor(context),
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                    isCapturing.set(false)
                    stableFrameCount.set(0)
                    liveStabilityFraction = 0f
                    openRawPhotoInEditor(photoFile, initialQuad = capturedQuadHint)
                }

                override fun onError(exception: ImageCaptureException) {
                    isCapturing.set(false)
                    scope.launch {
                        snackbarHostState.showSnackbar(
                            exception.message ?: context.getString(R.string.error_generic)
                        )
                    }
                }
            }
        )
    }

    // Update flash/torch whenever mode or camera changes
    LaunchedEffect(flashMode, boundCamera, imageCapture) {
        val cap = imageCapture
        if (cap != null) {
            cap.flashMode = when (flashMode) {
                ScannerFlashMode.OFF -> ImageCapture.FLASH_MODE_OFF
                ScannerFlashMode.AUTO -> ImageCapture.FLASH_MODE_AUTO
                ScannerFlashMode.ON -> ImageCapture.FLASH_MODE_ON
            }
        }
        boundCamera?.cameraControl?.enableTorch(flashMode == ScannerFlashMode.ON)
    }

    // Regenerate live filtered preview when toggle is active in editor
    LaunchedEffect(showFilteredPreview, editingBitmap, editingQuad, editingFilter, editingRotation) {
        val bmp = editingBitmap
        if (!showFilteredPreview || bmp == null) {
            filterPreviewBitmap = null
            return@LaunchedEffect
        }
        filterPreviewBitmap = withContext(Dispatchers.Default) {
            val warped = DocumentScanEngine.perspectiveWarp(
                source = bmp,
                quad = editingQuad,
                maxOutputEdge = 900,
                rotationDegrees = editingRotation
            )
            val filtered = DocumentScanEngine.applyFilter(warped, editingFilter)
            warped.recycle()
            filtered
        }
    }

    // Support incoming shared photo via Share-sheet / Open-with
    LaunchedEffect(pickedFiles) {
        val shared = pickedFiles.firstOrNull() ?: return@LaunchedEffect
        val staged = withContext(Dispatchers.IO) {
            container.workspace.stageUriToFile(
                context.contentResolver,
                shared.uri,
                scanSessionDir,
                "shared_${System.currentTimeMillis()}.jpg"
            )
        }
        openRawPhotoInEditor(staged)
    }

    DisposableEffect(Unit) {
        onDispose {
            analysisExecutor.shutdownNow()
            recycleEditorBitmaps()
            scannedPages.clear()
            container.workspace.cleanupJobDir(scanSessionDir)
        }
    }

    val requestCameraPerm = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
        if (granted) showCamera = true
    }

    val pickMultiplePhotos = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(20)
    ) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        if (uris.size == 1) {
            scope.launch {
                val staged = withContext(Dispatchers.IO) {
                    container.workspace.stageUriToFile(
                        context.contentResolver,
                        uris.first(),
                        scanSessionDir,
                        "gallery_${System.currentTimeMillis()}.jpg"
                    )
                }
                openRawPhotoInEditor(staged)
            }
        } else {
            // Multi-image gallery import: auto-detect, warp, apply Magic Color, and add all to session tray
            scope.launch {
                showCamera = false
                vm.goToOptions()
                val imported = withContext(Dispatchers.IO) {
                    uris.mapIndexed { idx, uri ->
                        val rawFile = container.workspace.stageUriToFile(
                            context.contentResolver,
                            uri,
                            scanSessionDir,
                            "batch_${System.currentTimeMillis()}_$idx.jpg"
                        )
                        val decoded = PdfVisualEngine.decodeExifBitmap(rawFile, maxDimension = 1800)
                        val quad = DocumentScanEngine.suggestDocumentQuad(decoded)
                        decoded.recycle()
                        val id = UUID.randomUUID().toString().take(8)
                        val (procFile, thumb) = renderProcessedPage(
                            rawFile = rawFile,
                            quad = quad,
                            filter = ScanFilter.MAGIC_COLOR,
                            rotationDegrees = 0,
                            pageId = id
                        )
                        ScannedPageItem(
                            id = id,
                            rawFile = rawFile,
                            processedFile = procFile,
                            quad = quad,
                            filter = ScanFilter.MAGIC_COLOR,
                            rotationDegrees = 0,
                            thumbnail = thumb
                        )
                    }
                }
                scannedPages.addAll(imported)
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
            recycleEditorBitmaps()
            scannedPages.clear()
            showCamera = false
            vm.reset()
        },
        snackbarHostState = snackbarHostState,
        pickContent = {
            if (showCamera && hasCameraPermission) {
                CalmCard {
                    // Top camera control bar: Auto-capture toggle + Flash toggle
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        FilterChip(
                            selected = autoCaptureEnabled,
                            onClick = {
                                autoCaptureEnabled = !autoCaptureEnabled
                                stableFrameCount.set(0)
                                liveStabilityFraction = 0f
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Rounded.AutoAwesome,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            },
                            label = {
                                Text(
                                    stringResource(
                                        if (autoCaptureEnabled) R.string.pdf_scan_auto_on else R.string.pdf_scan_auto_off
                                    )
                                )
                            }
                        )

                        IconButton(
                            onClick = {
                                flashMode = when (flashMode) {
                                    ScannerFlashMode.OFF -> ScannerFlashMode.AUTO
                                    ScannerFlashMode.AUTO -> ScannerFlashMode.ON
                                    ScannerFlashMode.ON -> ScannerFlashMode.OFF
                                }
                            }
                        ) {
                            Icon(
                                imageVector = when (flashMode) {
                                    ScannerFlashMode.OFF -> Icons.Rounded.FlashOff
                                    ScannerFlashMode.AUTO -> Icons.Rounded.FlashAuto
                                    ScannerFlashMode.ON -> Icons.Rounded.FlashOn
                                },
                                contentDescription = stringResource(R.string.pdf_scan_flash_cd)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    // Live CameraX preview + real-time quadrilateral edge overlay
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(0.75f)
                            .clip(MaterialTheme.shapes.medium)
                            .background(Color.Black)
                    ) {
                        AndroidView(
                            factory = { ctx ->
                                val previewView = PreviewView(ctx)
                                val cameraProviderFuture = ProcessCameraProvider.getInstance(ctx)
                                cameraProviderFuture.addListener({
                                    val provider = cameraProviderFuture.get()
                                    val preview = Preview.Builder().build().also {
                                        it.surfaceProvider = previewView.surfaceProvider
                                    }
                                    val capture = ImageCapture.Builder()
                                        .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
                                        .build()
                                    imageCapture = capture

                                    val analysis = ImageAnalysis.Builder()
                                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                                        .build()
                                    analysis.setAnalyzer(analysisExecutor) { imageProxy ->
                                        try {
                                            if (!isCapturing.get()) {
                                                val yPlane = imageProxy.planes[0]
                                                val buf = yPlane.buffer
                                                val bytes = ByteArray(buf.remaining())
                                                buf.get(bytes)
                                                val res = DocumentScanEngine.detectDocumentQuadFromYuv(
                                                    yPlaneBytes = bytes,
                                                    width = imageProxy.width,
                                                    height = imageProxy.height,
                                                    rowStride = yPlane.rowStride,
                                                    rotationDegrees = imageProxy.imageInfo.rotationDegrees
                                                )
                                                ContextCompat.getMainExecutor(ctx).execute {
                                                    if (res.isDetected) {
                                                        val prev = lastDetectedQuadRef.value
                                                        val smoothed = prev?.lerp(res.quad, 0.35f) ?: res.quad
                                                        lastDetectedQuadRef.value = smoothed
                                                        liveQuad = smoothed

                                                        if (autoCaptureEnabled && prev != null &&
                                                            prev.maxCornerDistance(res.quad) < 0.032f
                                                        ) {
                                                            val count = stableFrameCount.incrementAndGet()
                                                            liveStabilityFraction = (count / 6f).coerceIn(0f, 1f)
                                                            val now = System.currentTimeMillis()
                                                            if (count >= 6 && now - lastAutoCaptureMs.get() > 2500L) {
                                                                lastAutoCaptureMs.set(now)
                                                                triggerShutterCapture()
                                                            }
                                                        } else {
                                                            stableFrameCount.set(0)
                                                            liveStabilityFraction = 0f
                                                        }
                                                    } else {
                                                        liveQuad = null
                                                        lastDetectedQuadRef.value = null
                                                        stableFrameCount.set(0)
                                                        liveStabilityFraction = 0f
                                                    }
                                                }
                                            }
                                        } finally {
                                            imageProxy.close()
                                        }
                                    }

                                    runCatching {
                                        provider.unbindAll()
                                        boundCamera = provider.bindToLifecycle(
                                            lifecycleOwner,
                                            CameraSelector.DEFAULT_BACK_CAMERA,
                                            preview,
                                            capture,
                                            analysis
                                        )
                                    }
                                }, ContextCompat.getMainExecutor(ctx))
                                previewView
                            },
                            modifier = Modifier.fillMaxSize()
                        )

                        // Live detected quadrilateral overlay
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val q = liveQuad ?: return@Canvas
                            val tl = Offset(q.topLeft.x * size.width, q.topLeft.y * size.height)
                            val tr = Offset(q.topRight.x * size.width, q.topRight.y * size.height)
                            val br = Offset(q.bottomRight.x * size.width, q.bottomRight.y * size.height)
                            val bl = Offset(q.bottomLeft.x * size.width, q.bottomLeft.y * size.height)
                            val path = Path().apply {
                                moveTo(tl.x, tl.y)
                                lineTo(tr.x, tr.y)
                                lineTo(br.x, br.y)
                                lineTo(bl.x, bl.y)
                                close()
                            }
                            val accent = if (liveStabilityFraction >= 0.6f) {
                                Color(0xFF72B08A)
                            } else {
                                Color(0xFF8EB39F)
                            }
                            drawPath(path, color = accent.copy(alpha = 0.22f))
                            drawPath(path, color = accent, style = Stroke(width = 5f))
                            listOf(tl, tr, br, bl).forEach { pt ->
                                drawCircle(color = Color.White, radius = 9f, center = pt)
                                drawCircle(color = accent, radius = 6f, center = pt)
                            }
                        }

                        // Subtle status pill inside viewfinder
                        Surface(
                            shape = MaterialTheme.shapes.small,
                            color = Color.Black.copy(alpha = 0.58f),
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(12.dp)
                        ) {
                            Text(
                                text = when {
                                    liveQuad != null && autoCaptureEnabled && liveStabilityFraction > 0.2f ->
                                        stringResource(R.string.pdf_scan_hold_steady)
                                    liveQuad != null ->
                                        stringResource(R.string.pdf_scan_doc_detected)
                                    else ->
                                        stringResource(R.string.pdf_scan_align_hint)
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = Color.White,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(14.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Button(
                            onClick = { triggerShutterCapture() },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.CameraAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(stringResource(R.string.pdf_scan_snap))
                        }

                        if (scannedPages.isNotEmpty()) {
                            OutlinedButton(
                                onClick = {
                                    showCamera = false
                                    vm.goToOptions()
                                }
                            ) {
                                Text(stringResource(R.string.pdf_scan_review_count, scannedPages.size))
                            }
                        }
                    }
                }
            } else {
                CalmCard {
                    Text(stringResource(tool.descriptionRes), style = MaterialTheme.typography.bodyLarge)
                    Spacer(modifier = Modifier.height(20.dp))
                    Button(
                        onClick = {
                            if (hasCameraPermission) {
                                showCamera = true
                            } else {
                                requestCameraPerm.launch(Manifest.permission.CAMERA)
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.CameraAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(R.string.pdf_scan_capture))
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    OutlinedButton(
                        onClick = {
                            pickMultiplePhotos.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(R.string.pdf_scan_from_gallery))
                    }
                }
            }
        },
        optionsContent = {
            // 1. Interactive perspective crop + zoomed loupe + filter editor
            editingBitmap?.let { bmp ->
                CalmCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.pdf_scan_crop_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = { editingRotation = (editingRotation + 90) % 360 }
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Rotate90DegreesCw,
                                contentDescription = stringResource(R.string.action_rotate)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))

                    if (showFilteredPreview && filterPreviewBitmap != null) {
                        val preview = filterPreviewBitmap!!
                        val ratio = preview.width.toFloat() / preview.height.coerceAtLeast(1).toFloat()
                        Image(
                            bitmap = preview.asImageBitmap(),
                            contentDescription = null,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(ratio.coerceIn(0.55f, 1.6f))
                                .clip(MaterialTheme.shapes.small)
                                .background(Color.White)
                        )
                    } else {
                        QuadCropCanvasWithLoupe(
                            bitmap = bmp,
                            quad = editingQuad,
                            onQuadChange = { editingQuad = it }
                        )
                    }

                    Spacer(modifier = Modifier.height(12.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(
                            ScanFilter.ORIGINAL to R.string.pdf_scan_filter_original,
                            ScanFilter.MAGIC_COLOR to R.string.pdf_scan_filter_magic,
                            ScanFilter.GRAYSCALE to R.string.pdf_scan_filter_gray,
                            ScanFilter.BLACK_AND_WHITE to R.string.pdf_scan_filter_bw
                        ).forEach { (filter, labelRes) ->
                            FilterChip(
                                selected = editingFilter == filter,
                                onClick = {
                                    editingFilter = filter
                                    showFilteredPreview = true
                                },
                                label = { Text(stringResource(labelRes)) }
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { showFilteredPreview = !showFilteredPreview },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(
                                stringResource(
                                    if (showFilteredPreview) R.string.pdf_scan_adjust_corners else R.string.pdf_scan_preview_filter
                                )
                            )
                        }
                        Button(
                            onClick = {
                                val rawFile = editingRawFile ?: return@Button
                                val existingId = editingExistingPageId
                                val quadSnap = editingQuad
                                val filterSnap = editingFilter
                                val rotSnap = editingRotation
                                scope.launch {
                                    val pageId = existingId ?: UUID.randomUUID().toString().take(8)
                                    val (procFile, thumb) = renderProcessedPage(
                                        rawFile = rawFile,
                                        quad = quadSnap,
                                        filter = filterSnap,
                                        rotationDegrees = rotSnap,
                                        pageId = pageId
                                    )
                                    val updatedItem = ScannedPageItem(
                                        id = pageId,
                                        rawFile = rawFile,
                                        processedFile = procFile,
                                        quad = quadSnap,
                                        filter = filterSnap,
                                        rotationDegrees = rotSnap,
                                        thumbnail = thumb
                                    )
                                    val existingIdx = scannedPages.indexOfFirst { it.id == existingId }
                                    if (existingIdx >= 0) {
                                        scannedPages[existingIdx] = updatedItem
                                    } else {
                                        scannedPages += updatedItem
                                    }
                                    recycleEditorBitmaps()
                                }
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(
                                stringResource(
                                    if (editingExistingPageId != null) R.string.pdf_scan_save_page else R.string.pdf_scan_add_page
                                )
                            )
                        }
                    }
                }
            }

            // 2. Multi-page session tray
            if (scannedPages.isNotEmpty()) {
                CalmCard {
                    Text(
                        text = stringResource(R.string.pdf_scan_pages_ready, scannedPages.size),
                        style = MaterialTheme.typography.titleSmall
                    )
                    Spacer(modifier = Modifier.height(10.dp))

                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        scannedPages.forEachIndexed { idx, item ->
                            Surface(
                                shape = MaterialTheme.shapes.medium,
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Image(
                                        bitmap = item.thumbnail.asImageBitmap(),
                                        contentDescription = null,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .size(width = 48.dp, height = 64.dp)
                                            .clip(MaterialTheme.shapes.small)
                                            .background(Color.White)
                                    )
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = stringResource(R.string.pdf_organize_page_label, idx + 1),
                                            style = MaterialTheme.typography.titleSmall
                                        )
                                        Text(
                                            text = stringResource(filterLabelRes(item.filter)),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    IconButton(
                                        onClick = {
                                            if (idx > 0) {
                                                val moved = scannedPages.removeAt(idx)
                                                scannedPages.add(idx - 1, moved)
                                            }
                                        },
                                        enabled = idx > 0,
                                        modifier = Modifier.size(34.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                            contentDescription = stringResource(R.string.action_move_up),
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                    IconButton(
                                        onClick = {
                                            if (idx < scannedPages.lastIndex) {
                                                val moved = scannedPages.removeAt(idx)
                                                scannedPages.add(idx + 1, moved)
                                            }
                                        },
                                        enabled = idx < scannedPages.lastIndex,
                                        modifier = Modifier.size(34.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                                            contentDescription = stringResource(R.string.action_move_down),
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                    IconButton(
                                        onClick = {
                                            scope.launch {
                                                val nextRot = (item.rotationDegrees + 90) % 360
                                                val (procFile, thumb) = renderProcessedPage(
                                                    rawFile = item.rawFile,
                                                    quad = item.quad,
                                                    filter = item.filter,
                                                    rotationDegrees = nextRot,
                                                    pageId = item.id
                                                )
                                                val curIdx = scannedPages.indexOfFirst { it.id == item.id }
                                                if (curIdx >= 0) {
                                                    scannedPages[curIdx] = item.copy(
                                                        processedFile = procFile,
                                                        rotationDegrees = nextRot,
                                                        thumbnail = thumb
                                                    )
                                                }
                                            }
                                        },
                                        modifier = Modifier.size(34.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Rotate90DegreesCw,
                                            contentDescription = stringResource(R.string.action_rotate),
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                    IconButton(
                                        onClick = {
                                            openRawPhotoInEditor(
                                                rawFile = item.rawFile,
                                                initialQuad = item.quad,
                                                existing = item
                                            )
                                        },
                                        modifier = Modifier.size(34.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Crop,
                                            contentDescription = stringResource(R.string.pdf_scan_recrop_cd),
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                    IconButton(
                                        onClick = { scannedPages.removeAt(idx) },
                                        modifier = Modifier.size(34.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.DeleteOutline,
                                            contentDescription = stringResource(R.string.action_remove),
                                            tint = MaterialTheme.colorScheme.error,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                if (hasCameraPermission) {
                                    recycleEditorBitmaps()
                                    showCamera = true
                                    vm.reset()
                                } else {
                                    requestCameraPerm.launch(Manifest.permission.CAMERA)
                                }
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.CameraAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.pdf_scan_add_camera))
                        }
                        OutlinedButton(
                            onClick = {
                                pickMultiplePhotos.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.PhotoLibrary, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.pdf_scan_add_photos))
                        }
                    }
                }

                // 3. Export & Searchable OCR PDF options
                CalmCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.pdf_scan_searchable_pdf),
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                text = stringResource(R.string.pdf_scan_searchable_pdf_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Switch(
                            checked = searchableOcr,
                            onCheckedChange = { searchableOcr = it }
                        )
                    }

                    if (searchableOcr) {
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = stringResource(R.string.img_ocr_lang_label),
                            style = MaterialTheme.typography.labelLarge
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(
                                OcrLanguage.ENGLISH to R.string.img_ocr_lang_en,
                                OcrLanguage.ARABIC to R.string.img_ocr_lang_ar,
                                OcrLanguage.ENGLISH_AND_ARABIC to R.string.img_ocr_lang_both
                            ).forEach { (lang, labelRes) ->
                                FilterChip(
                                    selected = ocrLanguage == lang,
                                    onClick = { ocrLanguage = lang },
                                    label = { Text(stringResource(labelRes)) }
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(14.dp))
                    Text(
                        text = stringResource(R.string.pdf_page_size_label),
                        style = MaterialTheme.typography.labelLarge
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(
                            PdfPageSize.FIT_IMAGE to R.string.pdf_scan_size_autofit,
                            PdfPageSize.A4 to R.string.pdf_page_size_a4,
                            PdfPageSize.LETTER to R.string.pdf_page_size_letter
                        ).forEach { (sz, labelRes) ->
                            FilterChip(
                                selected = pageSize == sz,
                                onClick = { pageSize = sz },
                                label = { Text(stringResource(labelRes)) }
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(14.dp))
                    Text(
                        text = stringResource(R.string.pdf_scan_quality_label),
                        style = MaterialTheme.typography.labelLarge
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(
                            ScanQualityPreset.COMPACT to R.string.pdf_compress_high,
                            ScanQualityPreset.BALANCED to R.string.pdf_compress_balanced,
                            ScanQualityPreset.HIGH to R.string.pdf_compress_light
                        ).forEach { (preset, labelRes) ->
                            FilterChip(
                                selected = qualityPreset == preset,
                                onClick = { qualityPreset = preset },
                                label = { Text(stringResource(labelRes)) }
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(18.dp))
                    Button(
                        onClick = {
                            val pagesSnapshot = scannedPages.map { it.processedFile }
                            val opts = ScannedPdfOptions(
                                pageSize = pageSize,
                                quality = qualityPreset,
                                searchableOcr = searchableOcr,
                                ocrLanguage = ocrLanguage
                            )
                            val appCtx = container.appContext
                            vm.runWithWorkManager("pdf_scan") { jobDir, onProgress ->
                                val outName = if (opts.searchableOcr) "scanned_searchable.pdf" else "scanned.pdf"
                                val out = File(jobDir, outName)
                                val res = DocumentScanEngine.exportScannedPdf(
                                    context = appCtx,
                                    pageFiles = pagesSnapshot,
                                    options = opts,
                                    output = out,
                                    fontStreamProvider = {
                                        appCtx.resources.openRawResource(R.font.ibm_plex_sans_arabic_regular)
                                    },
                                    onProgress = onProgress
                                )
                                val summary = if (opts.searchableOcr) {
                                    "Searchable PDF • ${res.pageCount} page(s)"
                                } else {
                                    "Scanned ${res.pageCount} page(s)"
                                }
                                LongJobResult(
                                    outputPath = out.absolutePath,
                                    displayName = outName,
                                    mimeType = "application/pdf",
                                    summary = summary,
                                    textPreview = res.extractedText.takeIf { it.isNotBlank() }
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(stringResource(R.string.pdf_scan_export))
                    }
                }
            }
        }
    )
}

private fun filterLabelRes(filter: ScanFilter): Int = when (filter) {
    ScanFilter.ORIGINAL -> R.string.pdf_scan_filter_original
    ScanFilter.MAGIC_COLOR -> R.string.pdf_scan_filter_magic
    ScanFilter.GRAYSCALE -> R.string.pdf_scan_filter_gray
    ScanFilter.BLACK_AND_WHITE -> R.string.pdf_scan_filter_bw
}

@Composable
private fun QuadCropCanvasWithLoupe(
    bitmap: Bitmap,
    quad: DocumentQuad,
    onQuadChange: (DocumentQuad) -> Unit
) {
    val ratio = bitmap.width.toFloat() / bitmap.height.coerceAtLeast(1).toFloat()
    var draggedHandle by remember { mutableIntStateOf(-1) }

    val activePoint: NormPoint? = when (draggedHandle) {
        0 -> quad.topLeft
        1 -> quad.topRight
        2 -> quad.bottomRight
        3 -> quad.bottomLeft
        else -> null
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(ratio.coerceIn(0.55f, 1.7f))
            .clip(MaterialTheme.shapes.small)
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
                .pointerInput(quad) {
                    detectDragGestures(
                        onDragStart = { start ->
                            val pts = listOf(quad.topLeft, quad.topRight, quad.bottomRight, quad.bottomLeft)
                                .map { Offset(it.x * size.width, it.y * size.height) }
                            var bestIdx = -1
                            var bestDist = 112f
                            pts.forEachIndexed { idx, pt ->
                                val d = hypot(pt.x - start.x, pt.y - start.y)
                                if (d < bestDist) {
                                    bestDist = d
                                    bestIdx = idx
                                }
                            }
                            draggedHandle = bestIdx
                        },
                        onDrag = { change, _ ->
                            if (draggedHandle < 0) return@detectDragGestures
                            change.consume()
                            val nx = (change.position.x / size.width.coerceAtLeast(1)).coerceIn(0.01f, 0.99f)
                            val ny = (change.position.y / size.height.coerceAtLeast(1)).coerceIn(0.01f, 0.99f)
                            val np = NormPoint(nx, ny)
                            onQuadChange(
                                when (draggedHandle) {
                                    0 -> quad.copy(topLeft = np)
                                    1 -> quad.copy(topRight = np)
                                    2 -> quad.copy(bottomRight = np)
                                    else -> quad.copy(bottomLeft = np)
                                }
                            )
                        },
                        onDragEnd = { draggedHandle = -1 },
                        onDragCancel = { draggedHandle = -1 }
                    )
                }
        ) {
            val tl = Offset(quad.topLeft.x * size.width, quad.topLeft.y * size.height)
            val tr = Offset(quad.topRight.x * size.width, quad.topRight.y * size.height)
            val br = Offset(quad.bottomRight.x * size.width, quad.bottomRight.y * size.height)
            val bl = Offset(quad.bottomLeft.x * size.width, quad.bottomLeft.y * size.height)
            val path = Path().apply {
                moveTo(tl.x, tl.y)
                lineTo(tr.x, tr.y)
                lineTo(br.x, br.y)
                lineTo(bl.x, bl.y)
                close()
            }
            drawPath(path, color = Color(0x2A4E6B5C))
            drawPath(path, color = Color(0xFF4E6B5C), style = Stroke(width = 4.5f))
            listOf(tl, tr, br, bl).forEachIndexed { idx, pt ->
                val isActive = idx == draggedHandle
                drawCircle(color = Color.White, radius = if (isActive) 20f else 16f, center = pt)
                drawCircle(color = Color(0xFF4E6B5C), radius = if (isActive) 14f else 11f, center = pt)
            }
        }

        // Zoomed loupe preview positioned on opposite upper corner from dragged handle
        if (activePoint != null) {
            val loupeAlign = if (activePoint.x < 0.5f) Alignment.TopEnd else Alignment.TopStart
            Surface(
                shape = CircleShape,
                border = BorderStroke(2.dp, Color(0xFF4E6B5C)),
                color = Color.White,
                shadowElevation = 4.dp,
                modifier = Modifier
                    .align(loupeAlign)
                    .padding(10.dp)
                    .size(104.dp)
            ) {
                val imgBmp = remember(bitmap) { bitmap.asImageBitmap() }
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val cx = (activePoint.x * bitmap.width).roundToInt()
                    val cy = (activePoint.y * bitmap.height).roundToInt()
                    val cropHalf = (minOf(bitmap.width, bitmap.height) * 0.11f).roundToInt().coerceAtLeast(32)
                    val srcLeft = (cx - cropHalf).coerceIn(0, (bitmap.width - 1).coerceAtLeast(0))
                    val srcTop = (cy - cropHalf).coerceIn(0, (bitmap.height - 1).coerceAtLeast(0))
                    val srcRight = (cx + cropHalf).coerceIn(srcLeft + 1, bitmap.width)
                    val srcBottom = (cy + cropHalf).coerceIn(srcTop + 1, bitmap.height)

                    drawImage(
                        image = imgBmp,
                        srcOffset = IntOffset(srcLeft, srcTop),
                        srcSize = IntSize(srcRight - srcLeft, srcBottom - srcTop),
                        dstOffset = IntOffset.Zero,
                        dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt())
                    )
                    // Centered precision crosshair
                    val midX = size.width / 2f
                    val midY = size.height / 2f
                    val arm = 16f
                    drawLine(Color(0xFF4E6B5C), Offset(midX - arm, midY), Offset(midX + arm, midY), strokeWidth = 3f)
                    drawLine(Color(0xFF4E6B5C), Offset(midX, midY - arm), Offset(midX, midY + arm), strokeWidth = 3f)
                    drawCircle(Color(0xFF4E6B5C), radius = 5f, center = Offset(midX, midY), style = Stroke(2f))
                }
            }
        }
    }
}
