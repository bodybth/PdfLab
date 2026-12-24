package com.pdflab.app.feature.pdf

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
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
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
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
import com.pdflab.app.engine.pdf.DocumentQuad
import com.pdflab.app.engine.pdf.DocumentScanEngine
import com.pdflab.app.engine.pdf.ImagesToPdfOptions
import com.pdflab.app.engine.pdf.NormPoint
import com.pdflab.app.engine.pdf.PdfPageSize
import com.pdflab.app.engine.pdf.PdfVisualEngine
import com.pdflab.app.engine.pdf.ScanFilter
import com.pdflab.app.feature.catalog.ToolDefinition
import com.pdflab.app.ui.components.CalmCard
import com.pdflab.app.ui.components.ToolFlowScaffold
import com.pdflab.app.ui.components.ToolFlowViewModel
import com.pdflab.app.ui.components.ToolOutput
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.hypot

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PdfScanScreen(
    tool: ToolDefinition,
    container: AppContainer,
    isFavorite: Boolean,
    onToggleFavorite: () -> Unit,
    onBack: () -> Unit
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
    var imageCapture by remember { mutableStateOf<ImageCapture?>(null) }

    val scanSessionDir = remember { container.workspace.createJobDir("scan_session") }
    var editingBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var editingQuad by remember { mutableStateOf(DocumentQuad()) }
    var selectedFilter by remember { mutableStateOf(ScanFilter.ENHANCED) }
    val scannedPageFiles = remember { mutableStateListOf<File>() }
    var pendingSaveOutput by remember { mutableStateOf<ToolOutput?>(null) }

    androidx.compose.runtime.LaunchedEffect(pickedFiles) {
        val shared = pickedFiles.firstOrNull() ?: return@LaunchedEffect
        val (bmp, quad) = withContext(Dispatchers.IO) {
            val file = container.workspace.stageUriToFile(context.contentResolver, shared.uri, scanSessionDir, "shared_photo.jpg")
            val decoded = PdfVisualEngine.decodeExifBitmap(file, maxDimension = 2000)
            decoded to DocumentScanEngine.suggestDocumentQuad(decoded)
        }
        editingBitmap?.recycle()
        editingBitmap = bmp
        editingQuad = quad
        showCamera = false
    }

    DisposableEffect(Unit) {
        onDispose {
            editingBitmap?.recycle()
            container.workspace.cleanupJobDir(scanSessionDir)
        }
    }

    val requestCameraPerm = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
        if (granted) showCamera = true
    }

    val pickPhoto = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val (bmp, quad) = withContext(Dispatchers.IO) {
                    val file = container.workspace.stageUriToFile(context.contentResolver, uri, scanSessionDir, "photo.jpg")
                    val decoded = PdfVisualEngine.decodeExifBitmap(file, maxDimension = 2000)
                    decoded to DocumentScanEngine.suggestDocumentQuad(decoded)
                }
                editingBitmap?.recycle()
                editingBitmap = bmp
                editingQuad = quad
                showCamera = false
                vm.goToOptions()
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
            editingBitmap?.recycle()
            editingBitmap = null
            scannedPageFiles.clear()
            showCamera = false
            vm.reset()
        },
        snackbarHostState = snackbarHostState,
        pickContent = {
            if (showCamera && hasCameraPermission) {
                CalmCard {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(0.75f)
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
                                    runCatching {
                                        provider.unbindAll()
                                        provider.bindToLifecycle(
                                            lifecycleOwner,
                                            CameraSelector.DEFAULT_BACK_CAMERA,
                                            preview,
                                            capture
                                        )
                                    }
                                }, ContextCompat.getMainExecutor(ctx))
                                previewView
                            },
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                    Spacer(modifier = Modifier.height(14.dp))
                    Button(
                        onClick = {
                            val capture = imageCapture ?: return@Button
                            val photoFile = File(scanSessionDir, "cap_${System.currentTimeMillis()}.jpg")
                            val outputOptions = ImageCapture.OutputFileOptions.Builder(photoFile).build()
                            capture.takePicture(
                                outputOptions,
                                ContextCompat.getMainExecutor(context),
                                object : ImageCapture.OnImageSavedCallback {
                                    override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                                        scope.launch {
                                            val (bmp, quad) = withContext(Dispatchers.IO) {
                                                val decoded = PdfVisualEngine.decodeExifBitmap(photoFile, 2000)
                                                decoded to DocumentScanEngine.suggestDocumentQuad(decoded)
                                            }
                                            editingBitmap?.recycle()
                                            editingBitmap = bmp
                                            editingQuad = quad
                                            showCamera = false
                                            vm.goToOptions()
                                        }
                                    }

                                    override fun onError(exception: ImageCaptureException) {
                                        scope.launch {
                                            snackbarHostState.showSnackbar(
                                                exception.message ?: context.getString(R.string.error_generic)
                                            )
                                        }
                                    }
                                }
                            )
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.CameraAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(R.string.pdf_scan_snap))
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
                            pickPhoto.launch(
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
            editingBitmap?.let { bmp ->
                CalmCard {
                    Text(
                        text = stringResource(R.string.pdf_scan_crop_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    QuadCropCanvas(
                        bitmap = bmp,
                        quad = editingQuad,
                        onQuadChange = { editingQuad = it }
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(
                            ScanFilter.ORIGINAL to R.string.pdf_scan_filter_original,
                            ScanFilter.ENHANCED to R.string.pdf_scan_filter_enhanced,
                            ScanFilter.GRAYSCALE to R.string.pdf_scan_filter_gray,
                            ScanFilter.BLACK_AND_WHITE to R.string.pdf_scan_filter_bw
                        ).forEach { (filter, labelRes) ->
                            FilterChip(
                                selected = selectedFilter == filter,
                                onClick = { selectedFilter = filter },
                                label = { Text(stringResource(labelRes)) }
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                    Button(
                        onClick = {
                            scope.launch {
                                val savedFile = withContext(Dispatchers.IO) {
                                    val warped = DocumentScanEngine.perspectiveWarp(bmp, editingQuad)
                                    val filtered = DocumentScanEngine.applyFilter(warped, selectedFilter)
                                    warped.recycle()
                                    val pageFile = File(scanSessionDir, "scan_page_${scannedPageFiles.size + 1}.jpg")
                                    pageFile.outputStream().use { out ->
                                        filtered.compress(Bitmap.CompressFormat.JPEG, 90, out)
                                    }
                                    filtered.recycle()
                                    pageFile
                                }
                                scannedPageFiles += savedFile
                                editingBitmap?.recycle()
                                editingBitmap = null
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(stringResource(R.string.pdf_scan_add_page))
                    }
                }
            }

            if (scannedPageFiles.isNotEmpty()) {
                CalmCard {
                    Text(
                        text = stringResource(R.string.pdf_scan_pages_ready, scannedPageFiles.size),
                        style = MaterialTheme.typography.titleSmall
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    scannedPageFiles.forEachIndexed { idx, file ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = stringResource(R.string.pdf_organize_page_label, idx + 1),
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(
                                onClick = { scannedPageFiles.removeAt(idx) },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.action_remove))
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                if (hasCameraPermission) {
                                    showCamera = true
                                    vm.reset()
                                } else {
                                    pickPhoto.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                    )
                                }
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(stringResource(R.string.action_add_more))
                        }
                        Button(
                            onClick = {
                                val pagesSnapshot = scannedPageFiles.toList()
                                vm.runWithWorkManager("pdf_scan") { jobDir, onProgress ->
                                    val out = File(jobDir, "scanned.pdf")
                                    val count = PdfVisualEngine.imagesToPdf(
                                        images = pagesSnapshot,
                                        options = ImagesToPdfOptions(pageSize = PdfPageSize.A4, marginPt = 16f),
                                        output = out
                                    ) { p -> onProgress(p, "Building scanned PDF…") }
                                    LongJobResult(
                                        outputPath = out.absolutePath,
                                        displayName = "scanned.pdf",
                                        mimeType = "application/pdf",
                                        summary = "Scanned $count page(s)"
                                    )
                                }
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(stringResource(R.string.pdf_scan_export))
                        }
                    }
                }
            }
        }
    )
}

@Composable
private fun QuadCropCanvas(
    bitmap: Bitmap,
    quad: DocumentQuad,
    onQuadChange: (DocumentQuad) -> Unit
) {
    val ratio = bitmap.width.toFloat() / bitmap.height.coerceAtLeast(1).toFloat()
    var draggedHandle by remember { mutableIntStateOf(-1) }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(ratio.coerceIn(0.5f, 1.8f))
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
                            var bestDist = 96f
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
            drawPath(path, color = Color(0x284E6B5C))
            drawPath(path, color = Color(0xFF4E6B5C), style = Stroke(width = 4f))
            listOf(tl, tr, br, bl).forEach { pt ->
                drawCircle(color = Color.White, radius = 16f, center = pt)
                drawCircle(color = Color(0xFF4E6B5C), radius = 12f, center = pt)
            }
        }
    }
}
