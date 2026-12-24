package com.pdflab.app.feature.pdf

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.core.UseCaseGroup
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Crop
import androidx.compose.material.icons.rounded.CropFree
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DocumentScanner
import androidx.compose.material.icons.rounded.FlashAuto
import androidx.compose.material.icons.rounded.FlashOff
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Rotate90DegreesCw
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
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
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult
import com.pdflab.app.MainActivity
import com.pdflab.app.R
import com.pdflab.app.core.AppContainer
import com.pdflab.app.core.FileExportHelper
import com.pdflab.app.core.LongJobResult
import com.pdflab.app.core.ScanExportPreferences
import com.pdflab.app.engine.image.OcrEngine
import com.pdflab.app.engine.image.OcrLanguage
import com.pdflab.app.engine.pdf.DocumentQuad
import com.pdflab.app.engine.pdf.DocumentScanEngine
import com.pdflab.app.engine.pdf.NormPoint
import com.pdflab.app.engine.pdf.PdfPageSize
import com.pdflab.app.engine.pdf.PdfVisualEngine
import com.pdflab.app.engine.pdf.ScanFilter
import com.pdflab.app.engine.pdf.ScanLayoutMode
import com.pdflab.app.engine.pdf.ScanQualityPreset
import com.pdflab.app.engine.pdf.ScannedPdfOptions
import com.pdflab.app.feature.catalog.ToolDefinition
import com.pdflab.app.ui.components.CalmCard
import com.pdflab.app.ui.components.CameraTorchLifecycleGuard
import com.pdflab.app.ui.components.ProCameraInteractiveOverlay
import com.pdflab.app.ui.components.ToolFlowScaffold
import com.pdflab.app.ui.components.ToolFlowState
import com.pdflab.app.ui.components.ToolFlowViewModel
import com.pdflab.app.ui.components.ToolOutput
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt

private val ScannerDarkBg = Color(0xFF0F1311)
private val ScannerSurfaceDark = Color(0xFF1A201D)
private val ScannerAccentGreen = Color(0xFF3E9C6F)
private val ScannerBadgeRed = Color(0xFFD94A4A)

private enum class ScannerUiMode {
    LAUNCHER,
    FINISH_EXPORT,
    FALLBACK_CAMERA,
    FALLBACK_CROP
}

private enum class ScannerFlashMode {
    OFF,
    AUTO,
    ON
}

private data class ScannedPageEntry(
    val id: String = UUID.randomUUID().toString().take(8),
    val rawFile: File,
    val ocrSourceFile: File,
    val displayFile: File,
    val quad: DocumentQuad = DocumentQuad.FULL,
    val filter: ScanFilter = ScanFilter.ORIGINAL,
    val rotationDegrees: Int = 0,
    val fromMlKit: Boolean = true,
    val thumbnail: Bitmap
)

private fun Context.findActivity(): Activity? {
    var ctx: Context = this
    while (ctx is ContextWrapper) {
        if (ctx is Activity) return ctx
        ctx = ctx.baseContext
    }
    return null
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
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val vm: ToolFlowViewModel = viewModel(
        key = "vm_${tool.id}",
        factory = ToolFlowViewModel.factory(container, tool.id)
    )
    val flowState by vm.flowState.collectAsStateWithLifecycle()
    val pickedFiles by vm.pickedFiles.collectAsStateWithLifecycle()

    val scanSessionDir = remember { container.workspace.createJobDir("scan_session") }
    val scannedPages = remember { mutableStateListOf<ScannedPageEntry>() }

    // ML Kit native PDF (preserved for instant zero-reencode export when unmodified)
    var mlKitNativePdfFile by remember { mutableStateOf<File?>(null) }
    var mlKitUnavailableNotice by remember { mutableStateOf<String?>(null) }
    var mlKitLaunching by remember { mutableStateOf(false) }
    var hasAutoLaunchedMlKit by remember { mutableStateOf(false) }
    var mode by remember { mutableStateOf(ScannerUiMode.LAUNCHER) }

    // Fallback manual camera & crop state
    var flashMode by remember { mutableStateOf(ScannerFlashMode.OFF) }
    var pendingCaptureCount by remember { mutableIntStateOf(0) }
    var cropTargetPageId by remember { mutableStateOf<String?>(null) }

    // Finish & Export options (hydrated from persisted PreferencesStore)
    var documentTitle by remember {
        mutableStateOf("Scan_" + SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date()))
    }
    var searchableOcr by remember { mutableStateOf(false) }
    var ocrLanguage by remember { mutableStateOf(OcrLanguage.ENGLISH_AND_ARABIC) }
    var pageSize by remember { mutableStateOf(PdfPageSize.FIT_IMAGE) }
    var qualityPreset by remember { mutableStateOf(ScanQualityPreset.HIGH) }
    var layoutMode by remember { mutableStateOf(ScanLayoutMode.SINGLE_PAGE) }
    var handwritingBoostEnabled by remember { mutableStateOf(false) }
    var applyingHandwritingBoost by remember { mutableStateOf(false) }
    var quickOcrRunning by remember { mutableStateOf(false) }
    var quickOcrText by remember { mutableStateOf("") }
    var pendingSaveOutput by remember { mutableStateOf<ToolOutput?>(null) }

    LaunchedEffect(Unit) {
        val saved = container.preferences.scanExportPreferences.first()
        pageSize = saved.pageSize
        qualityPreset = saved.quality
        layoutMode = saved.layoutMode
        searchableOcr = saved.searchableOcr
    }

    fun persistExportPrefs(
        nextPageSize: PdfPageSize = pageSize,
        nextQuality: ScanQualityPreset = qualityPreset,
        nextLayout: ScanLayoutMode = layoutMode,
        nextSearchable: Boolean = searchableOcr
    ) {
        scope.launch {
            container.preferences.saveScanExportPreferences(
                ScanExportPreferences(
                    pageSize = nextPageSize,
                    quality = nextQuality,
                    layoutMode = nextLayout,
                    searchableOcr = nextSearchable
                )
            )
        }
    }

    // Configure Google ML Kit Document Scanner: full AI mode, gallery import, 50-page batch, JPEG + PDF
    val mlKitScanner = remember {
        val options = GmsDocumentScannerOptions.Builder()
            .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL)
            .setGalleryImportAllowed(true)
            .setPageLimit(50)
            .setResultFormats(
                GmsDocumentScannerOptions.RESULT_FORMAT_JPEG,
                GmsDocumentScannerOptions.RESULT_FORMAT_PDF
            )
            .build()
        GmsDocumentScanning.getClient(options)
    }

    suspend fun createPageThumbnail(file: File): Bitmap = withContext(Dispatchers.IO) {
        val bmp = PdfVisualEngine.decodeExifBitmap(file, maxDimension = 320, preferRgb565 = true)
        val scale = 240f / bmp.width.coerceAtLeast(1).toFloat()
        val targetW = 240
        val targetH = (bmp.height * scale).roundToInt().coerceAtLeast(1)
        if (bmp.width <= targetW) {
            bmp
        } else {
            Bitmap.createScaledBitmap(bmp, targetW, targetH, true).also {
                if (it !== bmp) bmp.recycle()
            }
        }
    }

    suspend fun processFallbackPage(
        rawFile: File,
        quad: DocumentQuad,
        filter: ScanFilter,
        rotationDegrees: Int,
        pageId: String
    ): ScannedPageEntry = withContext(Dispatchers.IO) {
        val rawBmp = PdfVisualEngine.decodeExifBitmap(rawFile, maxDimension = 2400)
        val warped = DocumentScanEngine.perspectiveWarp(
            source = rawBmp,
            quad = quad,
            maxOutputEdge = 2400,
            rotationDegrees = rotationDegrees
        )
        rawBmp.recycle()

        val stamp = System.currentTimeMillis()
        val ocrFile = File(scanSessionDir, "orig_${pageId}_$stamp.jpg")
        ocrFile.outputStream().use { warped.compress(Bitmap.CompressFormat.JPEG, 95, it) }

        val filtered = DocumentScanEngine.applyFilter(warped, filter)
        warped.recycle()

        val displayFile = File(scanSessionDir, "proc_${pageId}_$stamp.jpg")
        displayFile.outputStream().use { filtered.compress(Bitmap.CompressFormat.JPEG, 90, it) }

        val scale = 240f / filtered.width.coerceAtLeast(1).toFloat()
        val thumb = Bitmap.createScaledBitmap(
            filtered,
            240,
            (filtered.height * scale).roundToInt().coerceAtLeast(1),
            true
        )
        if (thumb !== filtered) filtered.recycle()

        ScannedPageEntry(
            id = pageId,
            rawFile = rawFile,
            ocrSourceFile = ocrFile,
            displayFile = displayFile,
            quad = quad,
            filter = filter,
            rotationDegrees = rotationDegrees,
            fromMlKit = false,
            thumbnail = thumb
        )
    }

    val mlKitLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { activityResult ->
        mlKitLaunching = false
        if (activityResult.resultCode == Activity.RESULT_OK) {
            val scanResult = GmsDocumentScanningResult.fromActivityResultIntent(activityResult.data)
            val pages = scanResult?.pages.orEmpty()
            if (pages.isNotEmpty()) {
                scope.launch {
                    val hadExisting = scannedPages.isNotEmpty()
                    val stagedEntries = withContext(Dispatchers.IO) {
                        pages.mapIndexed { idx, page ->
                            val id = UUID.randomUUID().toString().take(8)
                            val jpegFile = container.workspace.stageUriToFile(
                                context.contentResolver,
                                page.imageUri,
                                scanSessionDir,
                                "mlkit_${System.currentTimeMillis()}_$idx.jpg"
                            )
                            val thumb = createPageThumbnail(jpegFile)
                            ScannedPageEntry(
                                id = id,
                                rawFile = jpegFile,
                                ocrSourceFile = jpegFile,
                                displayFile = jpegFile,
                                quad = DocumentQuad.FULL,
                                filter = ScanFilter.ORIGINAL,
                                rotationDegrees = 0,
                                fromMlKit = true,
                                thumbnail = thumb
                            )
                        }
                    }

                    // Preserve ML Kit's crisp native PDF when this is a single clean ML Kit session
                    val nativePdfUri = scanResult?.pdf?.uri
                    if (!hadExisting && nativePdfUri != null) {
                        mlKitNativePdfFile = runCatching {
                            withContext(Dispatchers.IO) {
                                container.workspace.stageUriToFile(
                                    context.contentResolver,
                                    nativePdfUri,
                                    scanSessionDir,
                                    "mlkit_native_${System.currentTimeMillis()}.pdf"
                                )
                            }
                        }.getOrNull()
                    } else {
                        mlKitNativePdfFile = null
                    }

                    scannedPages.addAll(stagedEntries)
                    mlKitUnavailableNotice = null
                    quickOcrText = ""
                    mode = ScannerUiMode.FINISH_EXPORT
                }
            } else if (scannedPages.isNotEmpty()) {
                mode = ScannerUiMode.FINISH_EXPORT
            } else {
                mode = ScannerUiMode.LAUNCHER
            }
        } else {
            mode = if (scannedPages.isNotEmpty()) ScannerUiMode.FINISH_EXPORT else ScannerUiMode.LAUNCHER
        }
    }

    fun launchMlKitScanner() {
        val activity = context.findActivity()
        if (activity == null) {
            mlKitUnavailableNotice = context.getString(R.string.pdf_scan_mlkit_unavailable_notice)
            mode = ScannerUiMode.FALLBACK_CAMERA
            return
        }
        mlKitLaunching = true
        runCatching {
            mlKitScanner.getStartScanIntent(activity)
                .addOnSuccessListener { intentSender ->
                    runCatching {
                        mlKitLauncher.launch(IntentSenderRequest.Builder(intentSender).build())
                    }.onFailure {
                        mlKitLaunching = false
                        mlKitUnavailableNotice = context.getString(R.string.pdf_scan_mlkit_unavailable_notice)
                        mode = ScannerUiMode.FALLBACK_CAMERA
                    }
                }
                .addOnFailureListener {
                    mlKitLaunching = false
                    mlKitUnavailableNotice = context.getString(R.string.pdf_scan_mlkit_unavailable_notice)
                    scope.launch {
                        snackbarHostState.showSnackbar(
                            context.getString(R.string.pdf_scan_mlkit_unavailable_notice)
                        )
                    }
                    mode = ScannerUiMode.FALLBACK_CAMERA
                }
        }.onFailure {
            mlKitLaunching = false
            mlKitUnavailableNotice = context.getString(R.string.pdf_scan_mlkit_unavailable_notice)
            mode = ScannerUiMode.FALLBACK_CAMERA
        }
    }

    // Auto-launch Google ML Kit Document Scanner immediately on screen open (unless handling a shared file)
    LaunchedEffect(Unit) {
        if (!hasAutoLaunchedMlKit && pickedFiles.isEmpty() && scannedPages.isEmpty()) {
            hasAutoLaunchedMlKit = true
            launchMlKitScanner()
        }
    }

    // Handle incoming shared image from Share-sheet / Open-with directly
    LaunchedEffect(pickedFiles) {
        val shared = pickedFiles.firstOrNull() ?: return@LaunchedEffect
        hasAutoLaunchedMlKit = true
        val entry = withContext(Dispatchers.IO) {
            val raw = container.workspace.stageUriToFile(
                context.contentResolver,
                shared.uri,
                scanSessionDir,
                "shared_${System.currentTimeMillis()}.jpg"
            )
            processFallbackPage(
                rawFile = raw,
                quad = DocumentQuad.FULL,
                filter = ScanFilter.MAGIC_COLOR,
                rotationDegrees = 0,
                pageId = UUID.randomUUID().toString().take(8)
            )
        }
        mlKitNativePdfFile = null
        scannedPages += entry
        mode = ScannerUiMode.FINISH_EXPORT
    }

    DisposableEffect(Unit) {
        onDispose {
            scannedPages.clear()
            container.workspace.cleanupJobDir(scanSessionDir)
        }
    }

    val pickGalleryPhotos = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(20)
    ) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        scope.launch {
            pendingCaptureCount += uris.size
            try {
                val imported = withContext(Dispatchers.IO) {
                    uris.mapIndexed { idx, uri ->
                        val raw = container.workspace.stageUriToFile(
                            context.contentResolver,
                            uri,
                            scanSessionDir,
                            "gallery_${System.currentTimeMillis()}_$idx.jpg"
                        )
                        processFallbackPage(
                            rawFile = raw,
                            quad = DocumentQuad.FULL,
                            filter = ScanFilter.ORIGINAL,
                            rotationDegrees = 0,
                            pageId = UUID.randomUUID().toString().take(8)
                        )
                    }
                }
                mlKitNativePdfFile = null
                scannedPages.addAll(imported)
                if (scannedPages.isNotEmpty()) {
                    mode = ScannerUiMode.FINISH_EXPORT
                }
            } catch (t: Throwable) {
                snackbarHostState.showSnackbar(t.message ?: context.getString(R.string.error_generic))
            } finally {
                pendingCaptureCount = (pendingCaptureCount - uris.size).coerceAtLeast(0)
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

    // Running / Result / Error use the standard ToolFlowScaffold (Open in Built-in PDF Viewer, Share, Save, Copy OCR text)
    if (flowState is ToolFlowState.Running || flowState is ToolFlowState.Result || flowState is ToolFlowState.Error) {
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
                scannedPages.clear()
                mlKitNativePdfFile = null
                quickOcrText = ""
                handwritingBoostEnabled = false
                mode = ScannerUiMode.LAUNCHER
                vm.reset()
                launchMlKitScanner()
            },
            snackbarHostState = snackbarHostState,
            pickContent = {},
            optionsContent = {}
        )
        return
    }

    // Full-screen Offline Manual CameraX Fallback (with strict torch-off + unbind lifecycle & manual shutter only)
    if (mode == ScannerUiMode.FALLBACK_CAMERA) {
        Box(modifier = Modifier.fillMaxSize().background(ScannerDarkBg)) {
            OfflineManualCameraStage(
                scanSessionDir = scanSessionDir,
                capturedPages = scannedPages,
                pendingCaptureCount = pendingCaptureCount,
                flashMode = flashMode,
                unavailableNotice = mlKitUnavailableNotice,
                onCycleFlash = {
                    flashMode = when (flashMode) {
                        ScannerFlashMode.OFF -> ScannerFlashMode.AUTO
                        ScannerFlashMode.AUTO -> ScannerFlashMode.ON
                        ScannerFlashMode.ON -> ScannerFlashMode.OFF
                    }
                },
                onResetFlashOff = { flashMode = ScannerFlashMode.OFF },
                onClose = {
                    flashMode = ScannerFlashMode.OFF
                    if (scannedPages.isNotEmpty()) {
                        mode = ScannerUiMode.FINISH_EXPORT
                    } else {
                        mode = ScannerUiMode.LAUNCHER
                    }
                },
                onOpenGallery = {
                    flashMode = ScannerFlashMode.OFF
                    pickGalleryPhotos.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                    )
                },
                onPhotoCaptured = { rawFile ->
                    pendingCaptureCount++
                    scope.launch {
                        try {
                            val entry = processFallbackPage(
                                rawFile = rawFile,
                                quad = DocumentQuad.FULL,
                                filter = ScanFilter.MAGIC_COLOR,
                                rotationDegrees = 0,
                                pageId = UUID.randomUUID().toString().take(8)
                            )
                            mlKitNativePdfFile = null
                            scannedPages += entry
                        } catch (t: Throwable) {
                            snackbarHostState.showSnackbar(
                                t.message ?: context.getString(R.string.error_generic)
                            )
                        } finally {
                            pendingCaptureCount = (pendingCaptureCount - 1).coerceAtLeast(0)
                        }
                    }
                },
                onOpenFinishExport = {
                    flashMode = ScannerFlashMode.OFF
                    if (scannedPages.isNotEmpty()) {
                        mode = ScannerUiMode.FINISH_EXPORT
                    }
                }
            )
            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .systemBarsPadding()
                    .padding(bottom = 16.dp)
            )
        }
        return
    }

    // Full-screen Non-Scrollable Crop & Filter Editor for Manual Fallback Pages
    if (mode == ScannerUiMode.FALLBACK_CROP) {
        val targetPage = scannedPages.firstOrNull { it.id == cropTargetPageId }
        if (targetPage == null) {
            mode = ScannerUiMode.FINISH_EXPORT
        } else {
            OfflineFullScreenCropStage(
                page = targetPage,
                onCancel = { mode = ScannerUiMode.FINISH_EXPORT },
                onApply = { newQuad, newFilter, newRotation ->
                    scope.launch {
                        val updated = processFallbackPage(
                            rawFile = targetPage.rawFile,
                            quad = newQuad,
                            filter = newFilter,
                            rotationDegrees = newRotation,
                            pageId = targetPage.id
                        )
                        val idx = scannedPages.indexOfFirst { it.id == targetPage.id }
                        if (idx >= 0) scannedPages[idx] = updated
                        mlKitNativePdfFile = null
                        mode = ScannerUiMode.FINISH_EXPORT
                    }
                }
            )
            return
        }
    }

    // PdfLab Calm Scaffold for Launcher & Seamless Post-Scan Finish & Export
    ToolFlowScaffold(
        title = stringResource(tool.titleRes),
        state = if (scannedPages.isEmpty()) ToolFlowState.Pick else ToolFlowState.Options,
        isFavorite = isFavorite,
        onToggleFavorite = onToggleFavorite,
        onBack = onBack,
        onCancelRun = vm::cancelRunning,
        onOpenResult = {},
        onShareResult = {},
        onSaveResult = {},
        onRunAgain = {},
        snackbarHostState = snackbarHostState,
        pickContent = {
            CalmCard {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.DocumentScanner,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(28.dp)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.pdf_scan_smart_title),
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                text = stringResource(R.string.pdf_scan_smart_subtitle),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    if (mlKitUnavailableNotice != null) {
                        Surface(
                            shape = MaterialTheme.shapes.small,
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Info,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = mlKitUnavailableNotice.orEmpty(),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer
                                )
                            }
                        }
                    }

                    Button(
                        onClick = { launchMlKitScanner() },
                        enabled = !mlKitLaunching,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (mlKitLaunching) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                        } else {
                            Icon(Icons.Rounded.DocumentScanner, contentDescription = null, modifier = Modifier.size(18.dp))
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(R.string.pdf_scan_launch_smart))
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                pickGalleryPhotos.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.pdf_scan_add_photos))
                        }

                        OutlinedButton(
                            onClick = {
                                flashMode = ScannerFlashMode.OFF
                                mode = ScannerUiMode.FALLBACK_CAMERA
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.CameraAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.pdf_scan_offline_camera))
                        }
                    }
                }
            }
        },
        optionsContent = {
            // 1. Scanned Pages Summary & Thumbnail Strip
            CalmCard {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.pdf_scan_pages_ready, scannedPages.size),
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedButton(
                            onClick = {
                                if (mlKitUnavailableNotice == null) {
                                    launchMlKitScanner()
                                } else {
                                    flashMode = ScannerFlashMode.OFF
                                    mode = ScannerUiMode.FALLBACK_CAMERA
                                }
                            },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(stringResource(R.string.pdf_scan_scan_more))
                        }
                    }

                    if (mlKitUnavailableNotice != null) {
                        Surface(
                            shape = MaterialTheme.shapes.small,
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = mlKitUnavailableNotice.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }

                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        contentPadding = PaddingValues(vertical = 2.dp)
                    ) {
                        itemsIndexed(scannedPages, key = { _, item -> item.id }) { idx, page ->
                            Surface(
                                shape = MaterialTheme.shapes.medium,
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                modifier = Modifier.width(128.dp)
                            ) {
                                Column(modifier = Modifier.padding(6.dp)) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(148.dp)
                                            .clip(MaterialTheme.shapes.small)
                                            .background(Color.White)
                                    ) {
                                        if (!page.thumbnail.isRecycled) {
                                            Image(
                                                bitmap = remember(page.thumbnail) { page.thumbnail.asImageBitmap() },
                                                contentDescription = stringResource(R.string.pdf_organize_page_label, idx + 1),
                                                contentScale = ContentScale.Fit,
                                                modifier = Modifier.fillMaxSize()
                                            )
                                        }
                                        Surface(
                                            shape = RoundedCornerShape(8.dp),
                                            color = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier
                                                .align(Alignment.TopStart)
                                                .padding(4.dp)
                                        ) {
                                            Text(
                                                text = "${idx + 1}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onPrimary,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                            )
                                        }
                                    }

                                    Spacer(modifier = Modifier.height(4.dp))
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        IconButton(
                                            onClick = {
                                                if (idx > 0) {
                                                    val moved = scannedPages.removeAt(idx)
                                                    scannedPages.add(idx - 1, moved)
                                                    mlKitNativePdfFile = null
                                                }
                                            },
                                            enabled = idx > 0,
                                            modifier = Modifier.size(28.dp)
                                        ) {
                                            Icon(
                                                Icons.AutoMirrored.Rounded.ArrowBack,
                                                contentDescription = stringResource(R.string.action_move_up),
                                                modifier = Modifier.size(15.dp)
                                            )
                                        }
                                        IconButton(
                                            onClick = {
                                                scope.launch {
                                                    val nextRot = (page.rotationDegrees + 90) % 360
                                                    val updated = processFallbackPage(
                                                        rawFile = page.rawFile,
                                                        quad = page.quad,
                                                        filter = page.filter,
                                                        rotationDegrees = nextRot,
                                                        pageId = page.id
                                                    )
                                                    val cur = scannedPages.indexOfFirst { it.id == page.id }
                                                    if (cur >= 0) scannedPages[cur] = updated
                                                    mlKitNativePdfFile = null
                                                }
                                            },
                                            modifier = Modifier.size(28.dp)
                                        ) {
                                            Icon(
                                                Icons.Rounded.Rotate90DegreesCw,
                                                contentDescription = stringResource(R.string.action_rotate),
                                                modifier = Modifier.size(15.dp)
                                            )
                                        }
                                        IconButton(
                                            onClick = {
                                                cropTargetPageId = page.id
                                                mode = ScannerUiMode.FALLBACK_CROP
                                            },
                                            modifier = Modifier.size(28.dp)
                                        ) {
                                            Icon(
                                                Icons.Rounded.Crop,
                                                contentDescription = stringResource(R.string.pdf_scan_crop),
                                                modifier = Modifier.size(15.dp)
                                            )
                                        }
                                        IconButton(
                                            onClick = {
                                                scannedPages.removeAt(idx)
                                                mlKitNativePdfFile = null
                                                if (scannedPages.isEmpty()) {
                                                    mode = ScannerUiMode.LAUNCHER
                                                }
                                            },
                                            modifier = Modifier.size(28.dp)
                                        ) {
                                            Icon(
                                                Icons.Rounded.DeleteOutline,
                                                contentDescription = stringResource(R.string.action_remove),
                                                tint = MaterialTheme.colorScheme.error,
                                                modifier = Modifier.size(15.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                pickGalleryPhotos.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.PhotoLibrary, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.pdf_scan_add_photos))
                        }
                        OutlinedButton(
                            onClick = {
                                flashMode = ScannerFlashMode.OFF
                                mode = ScannerUiMode.FALLBACK_CAMERA
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.CameraAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.pdf_scan_offline_camera))
                        }
                    }
                }
            }

            // 2. Editable Document Name & Export Settings
            CalmCard {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(
                        value = documentTitle,
                        onValueChange = { documentTitle = it },
                        label = { Text(stringResource(R.string.pdf_scan_doc_name_label)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    // Handwriting Boost toggle for faint pencil & ink notes
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.pdf_scan_filter_handwriting),
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                text = stringResource(R.string.pdf_scan_handwriting_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        if (applyingHandwritingBoost) {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        } else {
                            Switch(
                                checked = handwritingBoostEnabled,
                                onCheckedChange = { enabled ->
                                    handwritingBoostEnabled = enabled
                                    applyingHandwritingBoost = true
                                    scope.launch {
                                        try {
                                            val snap = scannedPages.toList()
                                            val targetFilter = if (enabled) {
                                                ScanFilter.HANDWRITING_BOOST
                                            } else {
                                                ScanFilter.ORIGINAL
                                            }
                                            val updatedList = snap.map { p ->
                                                processFallbackPage(
                                                    rawFile = p.rawFile,
                                                    quad = p.quad,
                                                    filter = targetFilter,
                                                    rotationDegrees = p.rotationDegrees,
                                                    pageId = p.id
                                                )
                                            }
                                            scannedPages.clear()
                                            scannedPages.addAll(updatedList)
                                            mlKitNativePdfFile = null
                                        } finally {
                                            applyingHandwritingBoost = false
                                        }
                                    }
                                }
                            )
                        }
                    }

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
                            onCheckedChange = { enabled ->
                                searchableOcr = enabled
                                persistExportPrefs(nextSearchable = enabled)
                            }
                        )
                    }

                    if (searchableOcr) {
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

                        // Quick preview / copy extracted text directly before or without leaving screen
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedButton(
                                onClick = {
                                    quickOcrRunning = true
                                    scope.launch {
                                        val pagesSnap = scannedPages.toList()
                                        val recognized = runCatching {
                                            withContext(Dispatchers.IO) {
                                                buildString {
                                                    pagesSnap.forEachIndexed { idx, p ->
                                                        val bmp = PdfVisualEngine.decodeExifBitmap(p.ocrSourceFile, 2600)
                                                        val txt = try {
                                                            OcrEngine.recognizeBitmap(
                                                                context = container.appContext,
                                                                bitmap = bmp,
                                                                language = ocrLanguage,
                                                                preprocess = true
                                                            )
                                                        } finally {
                                                            bmp.recycle()
                                                        }
                                                        if (txt.isNotBlank()) {
                                                            if (pagesSnap.size > 1) append("--- Page ${idx + 1} ---\n")
                                                            append(txt).append("\n\n")
                                                        }
                                                    }
                                                }.trim()
                                            }
                                        }.getOrDefault("")
                                        quickOcrText = recognized
                                        quickOcrRunning = false
                                        if (recognized.isBlank()) {
                                            snackbarHostState.showSnackbar(
                                                context.getString(R.string.img_ocr_empty)
                                            )
                                        }
                                    }
                                },
                                enabled = !quickOcrRunning && scannedPages.isNotEmpty(),
                                modifier = Modifier.weight(1f)
                            ) {
                                if (quickOcrRunning) {
                                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                    Spacer(modifier = Modifier.width(6.dp))
                                }
                                Text(stringResource(R.string.pdf_scan_extract_text))
                            }

                            if (quickOcrText.isNotBlank()) {
                                OutlinedButton(
                                    onClick = {
                                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                        cm?.setPrimaryClip(ClipData.newPlainText("PdfLab OCR", quickOcrText))
                                        scope.launch {
                                            snackbarHostState.showSnackbar(context.getString(R.string.status_copied))
                                        }
                                    }
                                ) {
                                    Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(stringResource(R.string.action_copy_text))
                                }
                            }
                        }

                        if (quickOcrText.isNotBlank()) {
                            Surface(
                                shape = MaterialTheme.shapes.small,
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = quickOcrText.take(1200),
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 8,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(10.dp)
                                )
                            }
                        }
                    }

                    // Page Layout Mode (Single page vs 2-in-1 / ID Card A4)
                    Text(stringResource(R.string.pdf_scan_layout_label), style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(
                            ScanLayoutMode.SINGLE_PAGE to R.string.pdf_scan_layout_single,
                            ScanLayoutMode.TWO_IN_ONE to R.string.pdf_scan_layout_two_in_one
                        ).forEach { (candidate, labelRes) ->
                            FilterChip(
                                selected = layoutMode == candidate,
                                onClick = {
                                    layoutMode = candidate
                                    persistExportPrefs(nextLayout = candidate)
                                },
                                label = { Text(stringResource(labelRes)) }
                            )
                        }
                    }

                    if (layoutMode == ScanLayoutMode.TWO_IN_ONE) {
                        Text(
                            text = stringResource(R.string.pdf_scan_layout_two_in_one_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        Text(stringResource(R.string.pdf_page_size_label), style = MaterialTheme.typography.labelLarge)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(
                                PdfPageSize.FIT_IMAGE to R.string.pdf_scan_size_autofit,
                                PdfPageSize.A4 to R.string.pdf_page_size_a4,
                                PdfPageSize.LETTER to R.string.pdf_page_size_letter
                            ).forEach { (sz, labelRes) ->
                                FilterChip(
                                    selected = pageSize == sz,
                                    onClick = {
                                        pageSize = sz
                                        persistExportPrefs(nextPageSize = sz)
                                    },
                                    label = { Text(stringResource(labelRes)) }
                                )
                            }
                        }
                    }

                    Text(stringResource(R.string.pdf_scan_quality_label), style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(
                            ScanQualityPreset.COMPACT to R.string.pdf_compress_high,
                            ScanQualityPreset.BALANCED to R.string.pdf_compress_balanced,
                            ScanQualityPreset.HIGH to R.string.pdf_compress_light
                        ).forEach { (preset, labelRes) ->
                            FilterChip(
                                selected = qualityPreset == preset,
                                onClick = {
                                    qualityPreset = preset
                                    persistExportPrefs(nextQuality = preset)
                                },
                                label = { Text(stringResource(labelRes)) }
                            )
                        }
                    }
                }
            }

            // 3. Export CTA
            val exportSheetCount = if (layoutMode == ScanLayoutMode.TWO_IN_ONE) {
                (scannedPages.size + 1) / 2
            } else {
                scannedPages.size
            }
            Button(
                onClick = {
                    val displayFiles = scannedPages.map { it.displayFile }
                    val ocrFiles = scannedPages.map { it.ocrSourceFile }
                    val nativePdf = mlKitNativePdfFile
                    val opts = ScannedPdfOptions(
                        pageSize = pageSize,
                        quality = qualityPreset,
                        layoutMode = layoutMode,
                        searchableOcr = searchableOcr,
                        ocrLanguage = ocrLanguage
                    )
                    persistExportPrefs()
                    val safeBase = documentTitle
                        .replace(Regex("""[/\\:*?"<>|]+"""), "_")
                        .trim()
                        .ifBlank { "scanned" }
                    val outName = if (safeBase.endsWith(".pdf", true)) safeBase else "$safeBase.pdf"
                    val appCtx = container.appContext
                    vm.runWithWorkManager("pdf_scan") { jobDir, onProgress ->
                        val out = File(jobDir, outName)
                        val res = DocumentScanEngine.exportScannedPdf(
                            context = appCtx,
                            pageFiles = displayFiles,
                            options = opts,
                            output = out,
                            ocrSourceFiles = ocrFiles,
                            directMlKitPdf = nativePdf,
                            fontStreamProvider = {
                                appCtx.resources.openRawResource(R.font.ibm_plex_sans_arabic_regular)
                            },
                            onProgress = onProgress
                        )
                        val summary = when {
                            opts.searchableOcr -> "Searchable PDF • ${res.pageCount} page(s)"
                            opts.layoutMode == ScanLayoutMode.TWO_IN_ONE -> "2-in-1 A4 • ${res.pageCount} sheet(s)"
                            else -> "Scanned ${res.pageCount} page(s)"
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
                enabled = scannedPages.isNotEmpty() && !applyingHandwritingBoost,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(stringResource(R.string.pdf_scan_export_sheet_title, exportSheetCount))
            }
        }
    )
}

// region Offline Manual CameraX Fallback (Safe Torch Lifecycle + Manual Shutter Only)

@Composable
private fun OfflineManualCameraStage(
    scanSessionDir: File,
    capturedPages: List<ScannedPageEntry>,
    pendingCaptureCount: Int,
    flashMode: ScannerFlashMode,
    unavailableNotice: String?,
    onCycleFlash: () -> Unit,
    onResetFlashOff: () -> Unit,
    onClose: () -> Unit,
    onOpenGallery: () -> Unit,
    onPhotoCaptured: (rawFile: File) -> Unit,
    onOpenFinishExport: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    val requestCameraPerm = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted -> hasCameraPermission = granted }

    LaunchedEffect(Unit) {
        if (!hasCameraPermission) {
            requestCameraPerm.launch(Manifest.permission.CAMERA)
        }
    }

    var cameraProviderRef by remember { mutableStateOf<ProcessCameraProvider?>(null) }
    var boundCamera by remember { mutableStateOf<Camera?>(null) }
    var previewViewRef by remember { mutableStateOf<PreviewView?>(null) }
    var imageCapture by remember { mutableStateOf<ImageCapture?>(null) }
    var showShutterFlash by remember { mutableStateOf(false) }

    val isCapturing = remember { AtomicBoolean(false) }
    val latestOnCaptured by rememberUpdatedState(onPhotoCaptured)
    val cameraFocusRequester = remember { FocusRequester() }

    fun releaseCameraAndTorch() {
        runCatching { boundCamera?.cameraControl?.enableTorch(false) }
        runCatching { cameraProviderRef?.unbindAll() }
        boundCamera = null
        previewViewRef = null
        imageCapture = null
        onResetFlashOff()
    }

    // Strict torch cleanup on ON_PAUSE, ON_STOP, and dispose so flashlight NEVER stays stuck on
    CameraTorchLifecycleGuard(
        camera = boundCamera,
        onForceTorchOff = onResetFlashOff
    )

    DisposableEffect(Unit) {
        onDispose {
            releaseCameraAndTorch()
        }
    }

    LaunchedEffect(flashMode, boundCamera, imageCapture) {
        imageCapture?.flashMode = when (flashMode) {
            ScannerFlashMode.OFF -> ImageCapture.FLASH_MODE_OFF
            ScannerFlashMode.AUTO -> ImageCapture.FLASH_MODE_AUTO
            ScannerFlashMode.ON -> ImageCapture.FLASH_MODE_ON
        }
        runCatching { boundCamera?.cameraControl?.enableTorch(flashMode == ScannerFlashMode.ON) }
    }

    fun snapManualShutter() {
        val capture = imageCapture ?: return
        if (!isCapturing.compareAndSet(false, true)) return
        val photoFile = File(scanSessionDir, "cap_${System.currentTimeMillis()}.jpg")
        val outputOptions = ImageCapture.OutputFileOptions.Builder(photoFile).build()
        scope.launch {
            showShutterFlash = true
            delay(110)
            showShutterFlash = false
        }
        capture.takePicture(
            outputOptions,
            ContextCompat.getMainExecutor(context),
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                    isCapturing.set(false)
                    latestOnCaptured(photoFile)
                }

                override fun onError(exception: ImageCaptureException) {
                    isCapturing.set(false)
                }
            }
        )
    }

    // Hardware Volume-Down shutter while camera screen is active (consumes key event so volume does not change)
    val mainActivity = remember(context) { context.findActivity() as? MainActivity }
    val latestHasPermission by rememberUpdatedState(hasCameraPermission)
    DisposableEffect(mainActivity, lifecycleOwner) {
        if (mainActivity != null) {
            mainActivity.volumeDownShutterHandler = {
                if (latestHasPermission && lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                    snapManualShutter()
                    true
                } else {
                    false
                }
            }
        }
        onDispose {
            if (mainActivity != null) {
                mainActivity.volumeDownShutterHandler = null
            }
        }
    }

    LaunchedEffect(hasCameraPermission) {
        if (hasCameraPermission) {
            runCatching { cameraFocusRequester.requestFocus() }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ScannerDarkBg)
            .focusRequester(cameraFocusRequester)
            .focusable()
            .onPreviewKeyEvent { keyEvent ->
                if (keyEvent.key == Key.VolumeDown && hasCameraPermission) {
                    if (keyEvent.type == KeyEventType.KeyDown) {
                        snapManualShutter()
                    }
                    true
                } else {
                    false
                }
            }
    ) {
        // Top bar: Close, Manual badge, Flash toggle (padded cleanly below status bar)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            IconButton(
                onClick = {
                    releaseCameraAndTorch()
                    onClose()
                }
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = stringResource(R.string.action_cancel),
                    tint = Color.White
                )
            }

            Surface(
                shape = RoundedCornerShape(16.dp),
                color = Color.White.copy(alpha = 0.14f)
            ) {
                Text(
                    text = stringResource(R.string.pdf_scan_manual_offline_badge),
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }

            IconButton(onClick = onCycleFlash) {
                Icon(
                    imageVector = when (flashMode) {
                        ScannerFlashMode.OFF -> Icons.Rounded.FlashOff
                        ScannerFlashMode.AUTO -> Icons.Rounded.FlashAuto
                        ScannerFlashMode.ON -> Icons.Rounded.FlashOn
                    },
                    contentDescription = stringResource(R.string.pdf_scan_flash_cd),
                    tint = if (flashMode == ScannerFlashMode.ON) Color(0xFFF3D06B) else Color.White
                )
            }
        }

        if (unavailableNotice != null) {
            Surface(
                color = ScannerSurfaceDark,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = unavailableNotice,
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.85f),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                )
            }
        }

        // CameraX Preview with shared ViewPort + Pro Camera Controls (Tap-to-Focus, Exposure, Pinch-to-Zoom)
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .background(Color.Black),
            contentAlignment = Alignment.Center
        ) {
            if (hasCameraPermission) {
                AndroidView(
                    factory = { ctx ->
                        val previewView = PreviewView(ctx).apply {
                            scaleType = PreviewView.ScaleType.FILL_CENTER
                        }
                        previewViewRef = previewView
                        val boundFlag = AtomicBoolean(false)

                        fun bindCamera() {
                            if (!boundFlag.compareAndSet(false, true)) return
                            val future = ProcessCameraProvider.getInstance(ctx)
                            future.addListener({
                                val provider = future.get()
                                cameraProviderRef = provider
                                val preview = Preview.Builder().build().also {
                                    it.surfaceProvider = previewView.surfaceProvider
                                }
                                val capture = ImageCapture.Builder()
                                    .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
                                    .build()
                                imageCapture = capture

                                val groupBuilder = UseCaseGroup.Builder()
                                    .addUseCase(preview)
                                    .addUseCase(capture)
                                previewView.viewPort?.let { groupBuilder.setViewPort(it) }

                                runCatching {
                                    provider.unbindAll()
                                    boundCamera = provider.bindToLifecycle(
                                        lifecycleOwner,
                                        CameraSelector.DEFAULT_BACK_CAMERA,
                                        groupBuilder.build()
                                    )
                                }
                            }, ContextCompat.getMainExecutor(ctx))
                        }

                        previewView.addOnLayoutChangeListener { _, l, t, r, b, _, _, _, _ ->
                            if (r - l > 0 && b - t > 0 && !boundFlag.get()) {
                                bindCamera()
                            }
                        }
                        previewView.post {
                            if (previewView.width > 0 && previewView.height > 0) bindCamera()
                        }
                        previewView
                    },
                    modifier = Modifier.fillMaxSize()
                )

                ProCameraInteractiveOverlay(
                    camera = boundCamera,
                    previewView = previewViewRef,
                    modifier = Modifier.fillMaxSize()
                )

                androidx.compose.animation.AnimatedVisibility(
                    visible = showShutterFlash,
                    enter = fadeIn(),
                    exit = fadeOut(),
                    modifier = Modifier.fillMaxSize()
                ) {
                    Box(modifier = Modifier.fillMaxSize().background(Color.White.copy(alpha = 0.45f)))
                }
            } else {
                Column(
                    modifier = Modifier.padding(28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Text(
                        text = stringResource(R.string.pdf_scan_camera_permission),
                        style = MaterialTheme.typography.bodyLarge,
                        color = Color.White
                    )
                    Button(
                        onClick = { requestCameraPerm.launch(Manifest.permission.CAMERA) },
                        colors = ButtonDefaults.buttonColors(containerColor = ScannerAccentGreen)
                    ) {
                        Text(stringResource(R.string.pdf_scan_grant_camera), color = Color.White)
                    }
                    OutlinedButton(
                        onClick = {
                            releaseCameraAndTorch()
                            onOpenGallery()
                        }
                    ) {
                        Text(stringResource(R.string.pdf_scan_from_gallery), color = Color.White)
                    }
                }
            }
        }

        // Bottom Camera Bar: Gallery | Manual Shutter | Stack Thumbnail + Count (padded above system nav bar)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(ScannerSurfaceDark)
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .clickable {
                        releaseCameraAndTorch()
                        onOpenGallery()
                    }
                    .padding(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.PhotoLibrary,
                    contentDescription = stringResource(R.string.pdf_scan_from_gallery),
                    tint = Color.White,
                    modifier = Modifier.size(28.dp)
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = stringResource(R.string.pdf_scan_add_photos),
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.85f)
                )
            }

            Box(
                modifier = Modifier
                    .size(74.dp)
                    .clip(CircleShape)
                    .border(4.dp, Color.White, CircleShape)
                    .padding(6.dp)
                    .clip(CircleShape)
                    .background(if (hasCameraPermission) ScannerAccentGreen else Color.Gray)
                    .clickable(enabled = hasCameraPermission) { snapManualShutter() },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.CameraAlt,
                    contentDescription = stringResource(R.string.pdf_scan_snap),
                    tint = Color.White,
                    modifier = Modifier.size(28.dp)
                )
            }

            val totalCount = capturedPages.size
            val lastThumb = capturedPages.lastOrNull()?.thumbnail
            Box(
                modifier = Modifier.width(68.dp).height(64.dp),
                contentAlignment = Alignment.Center
            ) {
                if (totalCount > 0 || pendingCaptureCount > 0) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable(enabled = totalCount > 0) {
                                releaseCameraAndTorch()
                                onOpenFinishExport()
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        if (lastThumb != null && !lastThumb.isRecycled) {
                            Image(
                                bitmap = remember(lastThumb) { lastThumb.asImageBitmap() },
                                contentDescription = stringResource(R.string.pdf_scan_review_count, totalCount),
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(width = 48.dp, height = 58.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .border(1.5.dp, Color.White, RoundedCornerShape(8.dp))
                            )
                        } else {
                            CircularProgressIndicator(
                                color = Color.White,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(24.dp)
                            )
                        }

                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = ScannerBadgeRed,
                            modifier = Modifier.align(Alignment.TopEnd)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "${totalCount + pendingCaptureCount}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White
                                )
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(13.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

// endregion

// region Full-Screen Isolated Crop & Filter Editor (Zero Vertical Scroll)

@Composable
private fun OfflineFullScreenCropStage(
    page: ScannedPageEntry,
    onCancel: () -> Unit,
    onApply: (DocumentQuad, ScanFilter, Int) -> Unit
) {
    val scope = rememberCoroutineScope()
    var quad by remember(page.id) { mutableStateOf(page.quad) }
    var filter by remember(page.id) { mutableStateOf(page.filter) }
    var rotation by remember(page.id) { mutableIntStateOf(page.rotationDegrees) }

    val rawBitmap by produceState<Bitmap?>(initialValue = null, key1 = page.rawFile.absolutePath) {
        value = withContext(Dispatchers.IO) {
            PdfVisualEngine.decodeExifBitmap(page.rawFile, maxDimension = 1800)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ScannerDarkBg)
    ) {
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            contentAlignment = Alignment.Center
        ) {
            val bmp = rawBitmap
            if (bmp != null && !bmp.isRecycled) {
                IsolatedEightHandleCropCanvas(
                    bitmap = bmp,
                    quad = quad,
                    onQuadChange = { quad = it },
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp)
            }
        }

        // Compact Filter Strip
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
            modifier = Modifier.fillMaxWidth().background(ScannerSurfaceDark)
        ) {
            itemsIndexed(ScanFilter.entries) { _, candidate ->
                val selected = candidate == filter
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = if (selected) ScannerAccentGreen else Color.White.copy(alpha = 0.12f),
                    modifier = Modifier.clickable { filter = candidate }
                ) {
                    Text(
                        text = stringResource(filterLabelRes(candidate)),
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
            }
        }

        // Fixed Bottom Action Bar (padded above system nav bar)
        Surface(
            color = ScannerSurfaceDark,
            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.08f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 8.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceAround
            ) {
                CompactDarkAction(
                    icon = Icons.Rounded.Close,
                    label = stringResource(R.string.action_cancel),
                    onClick = onCancel
                )
                CompactDarkAction(
                    icon = Icons.Rounded.AutoAwesome,
                    label = stringResource(R.string.pdf_scan_auto_detect),
                    onClick = {
                        val bmp = rawBitmap ?: return@CompactDarkAction
                        scope.launch {
                            quad = withContext(Dispatchers.Default) {
                                DocumentScanEngine.suggestDocumentQuad(bmp)
                            }
                        }
                    }
                )
                CompactDarkAction(
                    icon = Icons.Rounded.CropFree,
                    label = stringResource(R.string.pdf_scan_full_all),
                    onClick = { quad = DocumentQuad.FULL }
                )
                CompactDarkAction(
                    icon = Icons.Rounded.Rotate90DegreesCw,
                    label = if (rotation == 0) stringResource(R.string.pdf_scan_rotate_short) else "${rotation}°",
                    onClick = { rotation = (rotation + 90) % 360 }
                )
                Surface(
                    shape = CircleShape,
                    color = ScannerAccentGreen,
                    modifier = Modifier
                        .size(48.dp)
                        .clickable { onApply(quad, filter, rotation) }
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = stringResource(R.string.pdf_scan_apply),
                            tint = Color.White,
                            modifier = Modifier.size(26.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CompactDarkAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 4.dp)
    ) {
        Icon(imageVector = icon, contentDescription = label, tint = Color.White, modifier = Modifier.size(22.dp))
        Spacer(modifier = Modifier.height(3.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = Color.White.copy(alpha = 0.85f),
            maxLines = 1
        )
    }
}

@Composable
private fun IsolatedEightHandleCropCanvas(
    bitmap: Bitmap,
    quad: DocumentQuad,
    onQuadChange: (DocumentQuad) -> Unit,
    modifier: Modifier = Modifier
) {
    var draggedHandle by remember { mutableIntStateOf(-1) }
    val latestQuad by rememberUpdatedState(quad)
    val latestOnQuadChange by rememberUpdatedState(onQuadChange)
    val imageBitmap = remember(bitmap) { bitmap.asImageBitmap() }

    Box(modifier = modifier) {
        Image(
            bitmap = imageBitmap,
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize()
        )

        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(bitmap.width, bitmap.height) {
                    val canvasW = size.width.toFloat().coerceAtLeast(1f)
                    val canvasH = size.height.toFloat().coerceAtLeast(1f)
                    val bmpW = bitmap.width.toFloat().coerceAtLeast(1f)
                    val bmpH = bitmap.height.toFloat().coerceAtLeast(1f)
                    val fitScale = min(canvasW / bmpW, canvasH / bmpH)
                    val imgW = bmpW * fitScale
                    val imgH = bmpH * fitScale
                    val imgLeft = (canvasW - imgW) * 0.5f
                    val imgTop = (canvasH - imgH) * 0.5f

                    fun toPx(p: NormPoint) = Offset(imgLeft + p.x * imgW, imgTop + p.y * imgH)

                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        down.consume()

                        val current = latestQuad
                        val handlePoints = buildList {
                            current.corners().forEach { add(toPx(it)) }
                            for (edge in 0 until 4) add(toPx(current.edgeMidpoint(edge)))
                        }
                        var bestIdx = -1
                        var bestDist = Float.MAX_VALUE
                        handlePoints.forEachIndexed { idx, pt ->
                            val d = hypot(down.position.x - pt.x, down.position.y - pt.y)
                            if (d < bestDist) {
                                bestDist = d
                                bestIdx = idx
                            }
                        }
                        draggedHandle = if (bestDist <= 120f) bestIdx else -1

                        var lastPos = down.position
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            change.consume()
                            if (!change.pressed) break

                            val delta = change.position - lastPos
                            lastPos = change.position
                            val active = draggedHandle
                            if (active >= 0) {
                                val updated = if (active < 4) {
                                    val nx = ((change.position.x - imgLeft) / imgW).coerceIn(0f, 1f)
                                    val ny = ((change.position.y - imgTop) / imgH).coerceIn(0f, 1f)
                                    latestQuad.withClampedCorner(active, NormPoint(nx, ny))
                                } else {
                                    latestQuad.withDraggedEdgeMidpoint(
                                        edgeIndex = active - 4,
                                        deltaX = delta.x / imgW,
                                        deltaY = delta.y / imgH
                                    )
                                }
                                latestOnQuadChange(updated)
                            }
                        }
                        draggedHandle = -1
                    }
                }
        ) {
            val bmpW = bitmap.width.toFloat().coerceAtLeast(1f)
            val bmpH = bitmap.height.toFloat().coerceAtLeast(1f)
            val fitScale = min(size.width / bmpW, size.height / bmpH)
            val imgW = bmpW * fitScale
            val imgH = bmpH * fitScale
            val imgLeft = (size.width - imgW) * 0.5f
            val imgTop = (size.height - imgH) * 0.5f

            fun toPx(p: NormPoint) = Offset(imgLeft + p.x * imgW, imgTop + p.y * imgH)

            val tl = toPx(quad.topLeft)
            val tr = toPx(quad.topRight)
            val br = toPx(quad.bottomRight)
            val bl = toPx(quad.bottomLeft)

            val path = Path().apply {
                moveTo(tl.x, tl.y)
                lineTo(tr.x, tr.y)
                lineTo(br.x, br.y)
                lineTo(bl.x, bl.y)
                close()
            }
            val accent = Color(0xFF52C488)
            drawPath(path, color = accent.copy(alpha = 0.16f))
            drawPath(path, color = accent, style = Stroke(width = 4.5f))

            val cornersPx = listOf(tl, tr, br, bl)
            for (edge in 0 until 4) {
                val a = cornersPx[edge]
                val b = cornersPx[(edge + 1) % 4]
                val mid = Offset((a.x + b.x) * 0.5f, (a.y + b.y) * 0.5f)
                val angleDeg = Math.toDegrees(atan2((b.y - a.y).toDouble(), (b.x - a.x).toDouble())).toFloat()
                val isActive = draggedHandle == edge + 4
                val pillW = if (isActive) 44f else 36f
                val pillH = if (isActive) 15f else 11f
                rotate(degrees = angleDeg, pivot = mid) {
                    drawRoundRect(
                        color = if (isActive) accent else Color.White,
                        topLeft = Offset(mid.x - pillW * 0.5f, mid.y - pillH * 0.5f),
                        size = Size(pillW, pillH),
                        cornerRadius = CornerRadius(pillH * 0.5f, pillH * 0.5f)
                    )
                    drawRoundRect(
                        color = accent,
                        topLeft = Offset(mid.x - pillW * 0.5f, mid.y - pillH * 0.5f),
                        size = Size(pillW, pillH),
                        cornerRadius = CornerRadius(pillH * 0.5f, pillH * 0.5f),
                        style = Stroke(width = 2.5f)
                    )
                }
            }

            cornersPx.forEachIndexed { idx, pt ->
                val isActive = draggedHandle == idx
                drawCircle(color = Color.White, radius = if (isActive) 22f else 17f, center = pt)
                drawCircle(color = accent, radius = if (isActive) 15f else 11f, center = pt)
            }

            if (draggedHandle >= 0) {
                val focusNorm = if (draggedHandle < 4) {
                    quad.corners()[draggedHandle]
                } else {
                    quad.edgeMidpoint(draggedHandle - 4)
                }
                val loupeSize = (size.minDimension * 0.30f).roundToInt().coerceIn(130, 210)
                val placeRight = focusNorm.x < 0.5f
                val dstLeft = if (placeRight) (size.width - loupeSize - 16f).roundToInt() else 16
                val dstTop = 16
                val cropHalf = (min(bitmap.width, bitmap.height) * 0.08f).roundToInt().coerceAtLeast(24)
                val srcCx = (focusNorm.x * bitmap.width).roundToInt()
                val srcCy = (focusNorm.y * bitmap.height).roundToInt()
                val srcLeft = (srcCx - cropHalf).coerceIn(0, (bitmap.width - cropHalf * 2).coerceAtLeast(0))
                val srcTop = (srcCy - cropHalf).coerceIn(0, (bitmap.height - cropHalf * 2).coerceAtLeast(0))
                val srcW = (cropHalf * 2).coerceAtMost(bitmap.width - srcLeft).coerceAtLeast(1)
                val srcH = (cropHalf * 2).coerceAtMost(bitmap.height - srcTop).coerceAtLeast(1)

                val loupeCenter = Offset(dstLeft + loupeSize * 0.5f, dstTop + loupeSize * 0.5f)
                val loupeRadius = loupeSize * 0.5f
                drawCircle(color = Color.Black.copy(alpha = 0.72f), radius = loupeRadius + 5f, center = loupeCenter)
                drawImage(
                    image = imageBitmap,
                    srcOffset = IntOffset(srcLeft, srcTop),
                    srcSize = IntSize(srcW, srcH),
                    dstOffset = IntOffset(dstLeft, dstTop),
                    dstSize = IntSize(loupeSize, loupeSize)
                )
                drawCircle(color = Color.White, radius = loupeRadius, center = loupeCenter, style = Stroke(width = 4.5f))
                drawCircle(color = accent, radius = loupeRadius - 3f, center = loupeCenter, style = Stroke(width = 2f))
                drawLine(
                    color = accent,
                    start = Offset(loupeCenter.x - 16f, loupeCenter.y),
                    end = Offset(loupeCenter.x + 16f, loupeCenter.y),
                    strokeWidth = 2.5f
                )
                drawLine(
                    color = accent,
                    start = Offset(loupeCenter.x, loupeCenter.y - 16f),
                    end = Offset(loupeCenter.x, loupeCenter.y + 16f),
                    strokeWidth = 2.5f
                )
            }
        }
    }
}

private fun filterLabelRes(filter: ScanFilter): Int = when (filter) {
    ScanFilter.ORIGINAL -> R.string.pdf_scan_filter_original
    ScanFilter.LIGHTEN -> R.string.pdf_scan_filter_lighten
    ScanFilter.MAGIC_COLOR -> R.string.pdf_scan_filter_magic
    ScanFilter.HANDWRITING_BOOST -> R.string.pdf_scan_filter_handwriting
    ScanFilter.GRAYSCALE -> R.string.pdf_scan_filter_gray
    ScanFilter.BLACK_AND_WHITE -> R.string.pdf_scan_filter_bw
}

// endregion
