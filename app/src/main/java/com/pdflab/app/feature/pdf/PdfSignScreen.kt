package com.pdflab.app.feature.pdf

import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Color as AndroidColor
import android.graphics.Paint as AndroidPaint
import android.graphics.Path as AndroidPath
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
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
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.pdflab.app.R
import com.pdflab.app.core.AppContainer
import com.pdflab.app.core.FileExportHelper
import com.pdflab.app.engine.pdf.PdfCoreEngine
import com.pdflab.app.engine.pdf.PdfVisualEngine
import com.pdflab.app.engine.pdf.SignPlacementOptions
import com.pdflab.app.feature.catalog.ToolDefinition
import com.pdflab.app.ui.components.CalmCard
import com.pdflab.app.ui.components.ToolFlowScaffold
import com.pdflab.app.ui.components.ToolFlowViewModel
import com.pdflab.app.ui.components.ToolOutput
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun PdfSignScreen(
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

    val strokes = remember { mutableStateListOf<List<Offset>>() }
    var activeStroke by remember { mutableStateOf<List<Offset>>(emptyList()) }
    var padSize by remember { mutableStateOf(IntSize(1, 1)) }
    var importedSigBitmap by remember { mutableStateOf<Bitmap?>(null) }

    var stagedPdf by remember { mutableStateOf<File?>(null) }
    var previewJobDir by remember { mutableStateOf<File?>(null) }
    var totalPages by remember { mutableIntStateOf(1) }
    var selectedPage by remember { mutableIntStateOf(0) }
    var pagePreview by remember { mutableStateOf<Bitmap?>(null) }
    var xFraction by remember { mutableFloatStateOf(0.55f) }
    var yFraction by remember { mutableFloatStateOf(0.14f) }
    var widthFraction by remember { mutableFloatStateOf(0.32f) }
    var pendingSaveOutput by remember { mutableStateOf<ToolOutput?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            pagePreview?.recycle()
            importedSigBitmap?.recycle()
            container.workspace.cleanupJobDir(previewJobDir)
        }
    }

    val openPdf = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.setPickedUris(context, listOf(uri))
    }

    val pickSigImage = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            scope.launch {
                val bmp = withContext(Dispatchers.IO) {
                    val dir = previewJobDir ?: container.workspace.createJobDir("sig_img").also { previewJobDir = it }
                    val f = container.workspace.stageUriToFile(context.contentResolver, uri, dir, "sig.png")
                    PdfVisualEngine.decodeExifBitmap(f, maxDimension = 1000)
                }
                importedSigBitmap?.recycle()
                importedSigBitmap = bmp
                strokes.clear()
            }
        }
    }

    val createDocument = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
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
        runCatching {
            withContext(Dispatchers.IO) {
                container.workspace.cleanupJobDir(previewJobDir)
                val dir = container.workspace.createJobDir("sign_preview")
                previewJobDir = dir
                val file = container.workspace.stageUriToFile(context.contentResolver, picked.uri, dir, "input.pdf")
                stagedPdf = file
                val count = PdfCoreEngine.getPageCount(file)
                val preview = PdfVisualEngine.renderSinglePage(file, 0, maxWidth = 640)
                count to preview
            }
        }.onSuccess { (count, preview) ->
            totalPages = count
            selectedPage = 0
            pagePreview?.recycle()
            pagePreview = preview
        }.onFailure { err ->
            vm.setError(err.message ?: context.getString(R.string.error_generic))
        }
    }

    LaunchedEffect(selectedPage, stagedPdf) {
        val pdf = stagedPdf ?: return@LaunchedEffect
        runCatching {
            withContext(Dispatchers.IO) {
                PdfVisualEngine.renderSinglePage(pdf, selectedPage, maxWidth = 640)
            }
        }.onSuccess { preview ->
            pagePreview?.recycle()
            pagePreview = preview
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
            strokes.clear()
            importedSigBitmap?.recycle()
            importedSigBitmap = null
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
            // Signature drawing pad or imported image
            CalmCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.pdf_sign_draw_label),
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(
                        onClick = {
                            strokes.clear()
                            activeStroke = emptyList()
                            importedSigBitmap?.recycle()
                            importedSigBitmap = null
                        }
                    ) {
                        Text(stringResource(R.string.action_clear))
                    }
                }
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = Color.White,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(150.dp)
                ) {
                    if (importedSigBitmap != null) {
                        Image(
                            bitmap = importedSigBitmap!!.asImageBitmap(),
                            contentDescription = null,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(12.dp)
                        )
                    } else {
                        Canvas(
                            modifier = Modifier
                                .fillMaxSize()
                                .onSizeChanged { padSize = it }
                                .pointerInput(Unit) {
                                    detectDragGestures(
                                        onDragStart = { offset ->
                                            activeStroke = listOf(offset)
                                        },
                                        onDrag = { change, _ ->
                                            change.consume()
                                            activeStroke = activeStroke + change.position
                                        },
                                        onDragEnd = {
                                            if (activeStroke.size >= 2) strokes += activeStroke
                                            activeStroke = emptyList()
                                        },
                                        onDragCancel = {
                                            activeStroke = emptyList()
                                        }
                                    )
                                }
                        ) {
                            (strokes + listOf(activeStroke)).forEach { pts ->
                                if (pts.size >= 2) {
                                    val path = Path().apply {
                                        moveTo(pts.first().x, pts.first().y)
                                        for (i in 1 until pts.size) lineTo(pts[i].x, pts[i].y)
                                    }
                                    drawPath(
                                        path = path,
                                        color = Color(0xFF1A2433),
                                        style = Stroke(width = 6f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                                    )
                                }
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(10.dp))
                OutlinedButton(
                    onClick = {
                        pickSigImage.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        )
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(stringResource(R.string.pdf_sign_pick_image))
                }
            }

            // Target page preview + placement sliders
            CalmCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    IconButton(
                        onClick = { if (selectedPage > 0) selectedPage-- },
                        enabled = selectedPage > 0
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, contentDescription = null)
                    }
                    Text(
                        text = stringResource(R.string.pdf_sign_page_label, selectedPage + 1, totalPages),
                        style = MaterialTheme.typography.titleSmall
                    )
                    IconButton(
                        onClick = { if (selectedPage < totalPages - 1) selectedPage++ },
                        enabled = selectedPage < totalPages - 1
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null)
                    }
                }

                pagePreview?.let { bmp ->
                    val ratio = bmp.width.toFloat() / bmp.height.coerceAtLeast(1).toFloat()
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(ratio.coerceIn(0.5f, 1.8f))
                            .background(Color.White)
                    ) {
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = null,
                            contentScale = ContentScale.FillBounds,
                            modifier = Modifier.fillMaxSize()
                        )
                        // Visual indicator of signature placement rectangle
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val boxW = size.width * widthFraction
                            val boxH = boxW * 0.36f
                            val left = (size.width * xFraction).coerceIn(0f, (size.width - boxW).coerceAtLeast(0f))
                            // PDF Y is bottom-up; Canvas Y is top-down
                            val top = (size.height * (1f - yFraction) - boxH)
                                .coerceIn(0f, (size.height - boxH).coerceAtLeast(0f))
                            drawRect(
                                color = Color(0x334E6B5C),
                                topLeft = Offset(left, top),
                                size = androidx.compose.ui.geometry.Size(boxW, boxH)
                            )
                            drawRect(
                                color = Color(0xFF4E6B5C),
                                topLeft = Offset(left, top),
                                size = androidx.compose.ui.geometry.Size(boxW, boxH),
                                style = Stroke(width = 3f)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
                Text(stringResource(R.string.pdf_sign_horizontal), style = MaterialTheme.typography.bodySmall)
                Slider(value = xFraction, onValueChange = { xFraction = it }, valueRange = 0f..0.85f)
                Text(stringResource(R.string.pdf_sign_vertical), style = MaterialTheme.typography.bodySmall)
                Slider(value = yFraction, onValueChange = { yFraction = it }, valueRange = 0.02f..0.88f)
                Text(stringResource(R.string.pdf_sign_size), style = MaterialTheme.typography.bodySmall)
                Slider(value = widthFraction, onValueChange = { widthFraction = it }, valueRange = 0.14f..0.65f)
            }

            val hasSignature = importedSigBitmap != null || strokes.isNotEmpty()
            Button(
                onClick = {
                    val srcFile = stagedPdf ?: return@Button
                    val sigBitmap = importedSigBitmap?.copy(Bitmap.Config.ARGB_8888, false)
                        ?: renderStrokesToBitmap(strokes.toList(), padSize)
                    vm.runDirect("pdf_sign") { jobDir, onProgress ->
                        try {
                            val out = File(jobDir, "signed.pdf")
                            PdfVisualEngine.signPdf(
                                input = srcFile,
                                signatureBitmap = sigBitmap,
                                options = SignPlacementOptions(
                                    pageIndex = selectedPage,
                                    xFraction = xFraction,
                                    yFraction = yFraction,
                                    widthFraction = widthFraction
                                ),
                                output = out
                            ) { p -> onProgress(p, "Applying signature…") }
                            ToolOutput(
                                file = out,
                                displayName = "signed.pdf",
                                mimeType = "application/pdf",
                                summary = "Signed page ${selectedPage + 1}"
                            )
                        } finally {
                            sigBitmap.recycle()
                        }
                    }
                },
                enabled = hasSignature && stagedPdf != null,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(stringResource(R.string.action_run))
            }
        }
    )
}

private fun renderStrokesToBitmap(strokes: List<List<Offset>>, padSize: IntSize): Bitmap {
    val w = padSize.width.coerceAtLeast(600)
    val h = padSize.height.coerceAtLeast(240)
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val canvas = AndroidCanvas(bmp)
    canvas.drawColor(AndroidColor.TRANSPARENT)
    val paint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
        color = AndroidColor.rgb(26, 36, 51)
        style = AndroidPaint.Style.STROKE
        strokeWidth = (w / 100f).coerceIn(5f, 12f)
        strokeCap = AndroidPaint.Cap.ROUND
        strokeJoin = AndroidPaint.Join.ROUND
    }
    strokes.forEach { pts ->
        if (pts.size >= 2) {
            val path = AndroidPath().apply {
                moveTo(pts.first().x, pts.first().y)
                for (i in 1 until pts.size) lineTo(pts[i].x, pts[i].y)
            }
            canvas.drawPath(path, paint)
        }
    }
    return bmp
}
