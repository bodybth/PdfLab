package com.pdflab.app.feature.qr

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.FlashOff
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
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
import com.pdflab.app.engine.qr.QrEngine
import com.pdflab.app.engine.qr.QrErrorCorrection
import com.pdflab.app.engine.qr.QrOutputFormat
import com.pdflab.app.feature.catalog.ToolDefinition
import com.pdflab.app.feature.catalog.ToolIds
import com.pdflab.app.ui.components.CalmCard
import com.pdflab.app.ui.components.CameraTorchLifecycleGuard
import com.pdflab.app.ui.components.ProCameraInteractiveOverlay
import com.pdflab.app.ui.components.ToolFlowScaffold
import com.pdflab.app.ui.components.ToolFlowViewModel
import com.pdflab.app.ui.components.ToolOutput
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

private enum class QrInputMode { TEXT, WIFI }

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun QrToolScreen(
    tool: ToolDefinition,
    container: AppContainer,
    isFavorite: Boolean,
    onToggleFavorite: () -> Unit,
    onBack: () -> Unit
) {
    if (tool.id == ToolIds.QR_GENERATE) {
        QrGenerateScreen(tool, container, isFavorite, onToggleFavorite, onBack)
    } else {
        QrScanScreen(tool, container, isFavorite, onToggleFavorite, onBack)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QrGenerateScreen(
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

    var inputMode by remember { mutableStateOf(QrInputMode.TEXT) }
    var textContent by remember { mutableStateOf("") }
    var wifiSsid by remember { mutableStateOf("") }
    var wifiPassword by remember { mutableStateOf("") }
    var wifiSecurity by remember { mutableStateOf("WPA") }
    var wifiHidden by remember { mutableStateOf(false) }

    var outputFormat by remember { mutableStateOf(QrOutputFormat.PNG) }
    var sizePx by remember { mutableIntStateOf(1024) }
    var errorCorrection by remember { mutableStateOf(QrErrorCorrection.M) }

    var previewBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var pendingSaveOutput by remember { mutableStateOf<ToolOutput?>(null) }

    val effectivePayload = remember(inputMode, textContent, wifiSsid, wifiPassword, wifiSecurity, wifiHidden) {
        when (inputMode) {
            QrInputMode.TEXT -> textContent.trim()
            QrInputMode.WIFI -> if (wifiSsid.isBlank()) {
                ""
            } else {
                QrEngine.buildWifiPayload(wifiSsid, wifiPassword, wifiSecurity, wifiHidden)
            }
        }
    }

    LaunchedEffect(effectivePayload, errorCorrection) {
        val prev = previewBitmap
        if (effectivePayload.isBlank()) {
            previewBitmap = null
            prev?.recycle()
            return@LaunchedEffect
        }
        val bmp = withContext(Dispatchers.Default) {
            runCatching {
                QrEngine.generateQrBitmap(
                    content = effectivePayload,
                    sizePx = 512,
                    errorCorrection = errorCorrection
                )
            }.getOrNull()
        }
        previewBitmap = bmp
        prev?.recycle()
    }

    DisposableEffect(Unit) {
        onDispose {
            previewBitmap?.recycle()
            previewBitmap = null
        }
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
        onRunAgain = vm::reset,
        snackbarHostState = snackbarHostState,
        pickContent = {
            CalmCard {
                Text(stringResource(tool.descriptionRes), style = MaterialTheme.typography.bodyLarge)
                Spacer(modifier = Modifier.height(14.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = inputMode == QrInputMode.TEXT,
                        onClick = { inputMode = QrInputMode.TEXT },
                        label = { Text(stringResource(R.string.qr_mode_text)) }
                    )
                    FilterChip(
                        selected = inputMode == QrInputMode.WIFI,
                        onClick = { inputMode = QrInputMode.WIFI },
                        label = { Text(stringResource(R.string.qr_mode_wifi)) }
                    )
                }
                Spacer(modifier = Modifier.height(14.dp))

                if (inputMode == QrInputMode.TEXT) {
                    OutlinedTextField(
                        value = textContent,
                        onValueChange = { textContent = it },
                        label = { Text(stringResource(R.string.qr_content_label)) },
                        minLines = 3,
                        maxLines = 6,
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    OutlinedTextField(
                        value = wifiSsid,
                        onValueChange = { wifiSsid = it },
                        label = { Text(stringResource(R.string.qr_wifi_ssid_label)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = stringResource(R.string.qr_wifi_security_label),
                        style = MaterialTheme.typography.labelLarge
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("WPA" to "WPA/WPA2", "WEP" to "WEP", "nopass" to stringResource(R.string.qr_wifi_open))
                            .forEach { (key, label) ->
                                FilterChip(
                                    selected = wifiSecurity == key,
                                    onClick = { wifiSecurity = key },
                                    label = { Text(label) }
                                )
                            }
                    }
                    if (wifiSecurity != "nopass") {
                        Spacer(modifier = Modifier.height(10.dp))
                        OutlinedTextField(
                            value = wifiPassword,
                            onValueChange = { wifiPassword = it },
                            label = { Text(stringResource(R.string.qr_wifi_password_label)) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.qr_wifi_hidden),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f)
                        )
                        Switch(checked = wifiHidden, onCheckedChange = { wifiHidden = it })
                    }
                }

                Spacer(modifier = Modifier.height(18.dp))
                Button(
                    onClick = { vm.goToOptions() },
                    enabled = effectivePayload.isNotBlank(),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Rounded.QrCode2, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.qr_continue_options))
                }
            }
        },
        optionsContent = {
            previewBitmap?.let { bmp ->
                CalmCard {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = Color.White,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                        ) {
                            Image(
                                bitmap = bmp.asImageBitmap(),
                                contentDescription = null,
                                contentScale = ContentScale.Fit,
                                modifier = Modifier
                                    .size(210.dp)
                                    .padding(12.dp)
                            )
                        }
                    }
                }
            }

            CalmCard {
                Text(stringResource(R.string.qr_output_format), style = MaterialTheme.typography.labelLarge)
                Spacer(modifier = Modifier.height(8.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    QrOutputFormat.entries.forEach { fmt ->
                        FilterChip(
                            selected = outputFormat == fmt,
                            onClick = { outputFormat = fmt },
                            label = { Text(fmt.label) }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))
                Text(stringResource(R.string.qr_size_label), style = MaterialTheme.typography.labelLarge)
                Spacer(modifier = Modifier.height(8.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(512, 1024, 2048).forEach { px ->
                        FilterChip(
                            selected = sizePx == px,
                            onClick = { sizePx = px },
                            label = { Text("${px} px") }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))
                Text(stringResource(R.string.qr_ecc_label), style = MaterialTheme.typography.labelLarge)
                Spacer(modifier = Modifier.height(8.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    QrErrorCorrection.entries.forEach { ecc ->
                        FilterChip(
                            selected = errorCorrection == ecc,
                            onClick = { errorCorrection = ecc },
                            label = { Text(ecc.label) }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(18.dp))
                Button(
                    onClick = {
                        val payload = effectivePayload
                        val fmt = outputFormat
                        val size = sizePx
                        val ecc = errorCorrection
                        vm.runDirect(ToolIds.QR_GENERATE) { jobDir, onProgress ->
                            onProgress(0.3f, "Encoding QR code…")
                            val fileName = "qrcode_${size}.${fmt.extension}"
                            val outFile = File(jobDir, fileName)
                            when (fmt) {
                                QrOutputFormat.PNG -> QrEngine.generateQrPng(payload, outFile, size, ecc)
                                QrOutputFormat.SVG -> QrEngine.generateQrSvg(payload, outFile, size, errorCorrection = ecc)
                            }
                            onProgress(1f, "Done")
                            ToolOutput(
                                file = outFile,
                                displayName = fileName,
                                mimeType = fmt.mimeType,
                                summary = "${fmt.label} • ${size}×${size} px"
                            )
                        }
                    },
                    enabled = effectivePayload.isNotBlank(),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(stringResource(R.string.qr_generate_action))
                }
            }
        }
    )
}

@Composable
private fun QrScanScreen(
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
    var pendingSaveOutput by remember { mutableStateOf<ToolOutput?>(null) }

    val analysisExecutor = remember { Executors.newSingleThreadExecutor() }
    val scanDetectedFlag = remember { AtomicBoolean(false) }

    DisposableEffect(Unit) {
        onDispose {
            analysisExecutor.shutdownNow()
        }
    }

    fun emitDecodedResult(decodedText: String) {
        showCamera = false
        val summaryText = context.getString(R.string.qr_scan_decoded_summary, decodedText.length)
        vm.runDirect(ToolIds.QR_SCAN) { jobDir, onProgress ->
            onProgress(0.6f, "Saving decoded QR text…")
            val outFile = File(jobDir, "qr_decoded.txt")
            outFile.writeText(decodedText, Charsets.UTF_8)
            ToolOutput(
                file = outFile,
                displayName = "qr_decoded.txt",
                mimeType = "text/plain",
                summary = summaryText,
                textPreview = decodedText
            )
        }
    }

    fun decodeImageUri(uri: android.net.Uri) {
        val notFoundMsg = context.getString(R.string.qr_scan_not_found)
        vm.runDirect(ToolIds.QR_SCAN) { jobDir, onProgress ->
            onProgress(0.3f, "Scanning image for QR code…")
            val staged = container.workspace.stageUriToFile(context.contentResolver, uri, jobDir, "qr_input.img")
            val decoded = BitmapFactory.decodeFile(staged.absolutePath)?.let { bmp ->
                try {
                    QrEngine.decodeQrFromBitmap(bmp)
                } finally {
                    bmp.recycle()
                }
            }
            if (decoded.isNullOrEmpty()) {
                throw IllegalArgumentException(notFoundMsg)
            }
            val outFile = File(jobDir, "qr_decoded.txt")
            outFile.writeText(decoded, Charsets.UTF_8)
            ToolOutput(
                file = outFile,
                displayName = "qr_decoded.txt",
                mimeType = "text/plain",
                summary = context.getString(R.string.qr_scan_decoded_summary, decoded.length),
                textPreview = decoded
            )
        }
    }

    // Automatically decode if an image was shared to Scan QR via Share-sheet / Open-with
    LaunchedEffect(pickedFiles) {
        val first = pickedFiles.firstOrNull() ?: return@LaunchedEffect
        decodeImageUri(first.uri)
    }

    val requestCameraPerm = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
        if (granted) {
            scanDetectedFlag.set(false)
            showCamera = true
        }
    }

    val pickPhoto = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            decodeImageUri(uri)
        }
    }

    val createDocument = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain")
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
            scanDetectedFlag.set(false)
            showCamera = false
            vm.reset()
        },
        snackbarHostState = snackbarHostState,
        pickContent = {
            if (showCamera && hasCameraPermission) {
                var boundCamera by remember { mutableStateOf<Camera?>(null) }
                var previewViewRef by remember { mutableStateOf<PreviewView?>(null) }
                var cameraProviderRef by remember { mutableStateOf<ProcessCameraProvider?>(null) }
                var torchEnabled by remember { mutableStateOf(false) }

                fun releaseQrCameraAndTorch() {
                    runCatching { boundCamera?.cameraControl?.enableTorch(false) }
                    runCatching { cameraProviderRef?.unbindAll() }
                    torchEnabled = false
                    boundCamera = null
                    previewViewRef = null
                }

                CameraTorchLifecycleGuard(
                    camera = boundCamera,
                    onForceTorchOff = { torchEnabled = false }
                )

                DisposableEffect(Unit) {
                    onDispose {
                        releaseQrCameraAndTorch()
                    }
                }

                LaunchedEffect(torchEnabled, boundCamera) {
                    runCatching { boundCamera?.cameraControl?.enableTorch(torchEnabled) }
                }

                CalmCard {
                    Text(
                        text = stringResource(R.string.qr_scan_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(0.85f)
                            .background(Color.Black),
                        contentAlignment = Alignment.Center
                    ) {
                        AndroidView(
                            factory = { ctx ->
                                val previewView = PreviewView(ctx).apply {
                                    scaleType = PreviewView.ScaleType.FILL_CENTER
                                }
                                previewViewRef = previewView
                                val cameraProviderFuture = ProcessCameraProvider.getInstance(ctx)
                                cameraProviderFuture.addListener({
                                    val provider = cameraProviderFuture.get()
                                    cameraProviderRef = provider
                                    val preview = Preview.Builder().build().also {
                                        it.surfaceProvider = previewView.surfaceProvider
                                    }
                                    val analysis = ImageAnalysis.Builder()
                                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                                        .build()
                                    analysis.setAnalyzer(analysisExecutor) { imageProxy ->
                                        try {
                                            if (!scanDetectedFlag.get()) {
                                                val yPlane = imageProxy.planes[0]
                                                val buffer = yPlane.buffer
                                                val bytes = ByteArray(buffer.remaining())
                                                buffer.get(bytes)
                                                val decoded = QrEngine.decodeQrFromYuv(
                                                    yPlaneBytes = bytes,
                                                    width = imageProxy.width,
                                                    height = imageProxy.height,
                                                    rowStride = yPlane.rowStride
                                                )
                                                if (!decoded.isNullOrEmpty() && scanDetectedFlag.compareAndSet(false, true)) {
                                                    ContextCompat.getMainExecutor(ctx).execute {
                                                        releaseQrCameraAndTorch()
                                                        emitDecodedResult(decoded)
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
                                            analysis
                                        )
                                    }
                                }, ContextCompat.getMainExecutor(ctx))
                                previewView
                            },
                            modifier = Modifier.fillMaxSize()
                        )

                        ProCameraInteractiveOverlay(
                            camera = boundCamera,
                            previewView = previewViewRef,
                            modifier = Modifier.fillMaxSize()
                        )

                        Surface(
                            shape = CircleShape,
                            color = Color.Black.copy(alpha = 0.52f),
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(10.dp)
                        ) {
                            IconButton(
                                onClick = { torchEnabled = !torchEnabled },
                                modifier = Modifier.size(40.dp)
                            ) {
                                Icon(
                                    imageVector = if (torchEnabled) Icons.Rounded.FlashOn else Icons.Rounded.FlashOff,
                                    contentDescription = stringResource(R.string.pdf_scan_flash_cd),
                                    tint = if (torchEnabled) Color(0xFFF3D06B) else Color.White,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                    OutlinedButton(
                        onClick = {
                            releaseQrCameraAndTorch()
                            showCamera = false
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(stringResource(R.string.action_cancel))
                    }
                }
            } else {
                CalmCard {
                    Text(stringResource(tool.descriptionRes), style = MaterialTheme.typography.bodyLarge)
                    Spacer(modifier = Modifier.height(20.dp))
                    Button(
                        onClick = {
                            if (hasCameraPermission) {
                                scanDetectedFlag.set(false)
                                showCamera = true
                            } else {
                                requestCameraPerm.launch(Manifest.permission.CAMERA)
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.CameraAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(R.string.qr_scan_camera))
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
                        Text(stringResource(R.string.qr_scan_from_image))
                    }
                }
            }
        },
        optionsContent = {
            // Shared image URIs automatically jump into decodeImageUri via LaunchedEffect(pickedFiles)
            CalmCard {
                Text(
                    text = stringResource(R.string.status_processing),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    )
}
