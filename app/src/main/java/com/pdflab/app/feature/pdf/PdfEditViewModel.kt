package com.pdflab.app.feature.pdf

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.core.content.res.ResourcesCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.pdflab.app.R
import com.pdflab.app.core.AppContainer
import com.pdflab.app.core.LongJobEvent
import com.pdflab.app.core.LongJobResult
import com.pdflab.app.core.LongJobWorker
import com.pdflab.app.core.WorkWorkspace
import com.pdflab.app.engine.pdf.BilingualStampPreset
import com.pdflab.app.engine.pdf.EditCompressionLevel
import com.pdflab.app.engine.pdf.EditExportOptions
import com.pdflab.app.engine.pdf.EditMetadataConfig
import com.pdflab.app.engine.pdf.EditPageItem
import com.pdflab.app.engine.pdf.EditPageNumberConfig
import com.pdflab.app.engine.pdf.EditPageSourceKind
import com.pdflab.app.engine.pdf.EditPoint
import com.pdflab.app.engine.pdf.EditWatermarkConfig
import com.pdflab.app.engine.pdf.ImageOverlayAnnotation
import com.pdflab.app.engine.pdf.PageAnnotation
import com.pdflab.app.engine.pdf.PdfCoreEngine
import com.pdflab.app.engine.pdf.PdfEditEngine
import com.pdflab.app.engine.pdf.PdfEditSessionController
import com.pdflab.app.engine.pdf.PdfEditSessionState
import com.pdflab.app.engine.pdf.PdfThumbnailCache
import com.pdflab.app.engine.pdf.RedactAnnotation
import com.pdflab.app.engine.pdf.StampAnnotation
import com.pdflab.app.engine.pdf.StrokeAnnotation
import com.pdflab.app.engine.pdf.TextAnnotation
import com.pdflab.app.feature.catalog.ToolIds
import com.pdflab.app.ui.components.ToolOutput
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

enum class EditStudioPhase {
    PICK,
    LOADING,
    EDITING,
    EXPORTING,
    RESULT,
    ERROR
}

enum class EditStudioTab {
    PAGES,
    ANNOTATE,
    LAYOUT,
    SAVE
}

enum class EditToolMode {
    SELECT,
    PEN,
    HIGHLIGHT,
    TEXT,
    SIGN_STAMP,
    REDACT,
    ERASER
}

data class PdfEditUiState(
    val phase: EditStudioPhase = EditStudioPhase.PICK,
    val sourceDisplayName: String = "",
    val sourceSizeBytes: Long = 0L,
    val session: PdfEditSessionState = PdfEditSessionState(),
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val currentPageIndex: Int = 0,
    val activeTab: EditStudioTab = EditStudioTab.ANNOTATE,
    val activeTool: EditToolMode = EditToolMode.SELECT,
    val selectedAnnotationId: String? = null,
    val penColorArgb: Int = 0xFF1A2433.toInt(),
    val penWidthFraction: Float = 0.0055f,
    val highlightColorArgb: Int = 0xFFF7D547.toInt(),
    val highlightWidthFraction: Float = 0.032f,
    val textColorArgb: Int = 0xFF1E2421.toInt(),
    val textFontSizeSp: Float = 16f,
    val savedSignatures: List<File> = emptyList(),
    val exportOptions: EditExportOptions = EditExportOptions(),
    val exportProgress: Float = 0f,
    val exportStatus: String = "",
    val exportedOutput: ToolOutput? = null,
    val pendingAutoOpenViewer: Boolean = false,
    val errorMessage: String? = null
) {
    val currentPage: EditPageItem?
        get() = session.pages.getOrNull(currentPageIndex)
}

class PdfEditViewModel(
    private val container: AppContainer
) : ViewModel() {

    private val controller = PdfEditSessionController()
    val thumbnailCache: PdfThumbnailCache = PdfThumbnailCache()

    private val _uiState = MutableStateFlow(PdfEditUiState())
    val uiState: StateFlow<PdfEditUiState> = _uiState.asStateFlow()

    private var sessionWorkDir: File? = null
    private var activeExportWorkId: UUID? = null
    private var activeExportJob: Job? = null
    private var activeExportDir: File? = null

    private val signaturesDir: File
        get() = File(container.appContext.filesDir, "saved_signatures").apply { mkdirs() }

    init {
        refreshSavedSignatures()
        val pendingUris = container.consumePendingToolInput(ToolIds.PDF_EDIT)
        if (pendingUris.isNotEmpty()) {
            loadPdfFromUri(container.appContext, pendingUris.first())
        }
    }

    private fun refreshSavedSignatures() {
        val list = signaturesDir.listFiles()
            ?.filter { it.isFile && it.extension.equals("png", ignoreCase = true) }
            ?.sortedByDescending { it.lastModified() }
            ?.take(8)
            .orEmpty()
        _uiState.update { it.copy(savedSignatures = list) }
    }

    private fun syncControllerState(preferredPageIndex: Int? = null, clearSelection: Boolean = false) {
        val st = controller.state
        _uiState.update { cur ->
            val maxIdx = (st.pages.size - 1).coerceAtLeast(0)
            val nextPageIdx = (preferredPageIndex ?: cur.currentPageIndex).coerceIn(0, maxIdx)
            val nextPageId = st.pages.getOrNull(nextPageIdx)?.id
            val nextSel = if (clearSelection || nextPageId == null) {
                null
            } else {
                cur.selectedAnnotationId?.takeIf { selId ->
                    st.annotationsForPage(nextPageId).any { it.id == selId }
                }
            }
            cur.copy(
                session = st,
                canUndo = controller.canUndo,
                canRedo = controller.canRedo,
                currentPageIndex = nextPageIdx,
                selectedAnnotationId = nextSel
            )
        }
    }

    fun loadPdfFromUri(context: Context, uri: Uri) {
        cancelExport()
        val resolver = context.contentResolver
        val displayName = WorkWorkspace.queryDisplayName(resolver, uri) ?: "document.pdf"
        val sizeBytes = WorkWorkspace.queryFileSize(resolver, uri)

        _uiState.update {
            it.copy(
                phase = EditStudioPhase.LOADING,
                sourceDisplayName = displayName,
                sourceSizeBytes = sizeBytes,
                errorMessage = null,
                exportedOutput = null,
                pendingAutoOpenViewer = false
            )
        }

        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    container.workspace.cleanupJobDir(sessionWorkDir)
                    val dir = container.workspace.createJobDir("pdf_edit_session")
                    sessionWorkDir = dir
                    val staged = container.workspace.stageUriToFile(resolver, uri, dir, "source.pdf")
                    val count = PdfCoreEngine.inspectPdf(staged)
                    val metadata = PdfEditEngine.readMetadata(staged)
                    Triple(staged, count, metadata)
                }
            }.onSuccess { (staged, count, metadata) ->
                val initial = PdfEditSessionState.fromSourcePdf(
                    sourceFile = staged,
                    pageCount = count,
                    metadata = metadata
                )
                controller.reset(initial)
                val baseName = displayName.substringBeforeLast('.').ifBlank { "document" }
                _uiState.update {
                    it.copy(
                        phase = EditStudioPhase.EDITING,
                        sourceSizeBytes = if (sizeBytes > 0L) sizeBytes else staged.length(),
                        session = controller.state,
                        canUndo = false,
                        canRedo = false,
                        currentPageIndex = 0,
                        activeTab = EditStudioTab.ANNOTATE,
                        activeTool = EditToolMode.SELECT,
                        selectedAnnotationId = null,
                        exportOptions = EditExportOptions(outputFileName = "${baseName}_edited.pdf")
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        phase = EditStudioPhase.ERROR,
                        errorMessage = PdfCoreEngine.friendlyErrorMessage(context, err)
                    )
                }
            }
        }
    }

    // region Navigation & Tool State

    fun selectTab(tab: EditStudioTab) {
        _uiState.update { it.copy(activeTab = tab) }
    }

    fun selectTool(tool: EditToolMode) {
        _uiState.update {
            it.copy(
                activeTool = tool,
                selectedAnnotationId = if (tool == EditToolMode.SELECT) it.selectedAnnotationId else null
            )
        }
    }

    fun selectAnnotation(annotationId: String?) {
        _uiState.update { it.copy(selectedAnnotationId = annotationId) }
    }

    fun goToPage(index: Int) {
        val count = controller.state.pages.size
        if (count <= 0) return
        _uiState.update {
            it.copy(
                currentPageIndex = index.coerceIn(0, count - 1),
                selectedAnnotationId = null
            )
        }
    }

    fun setPenColor(colorArgb: Int) = _uiState.update { it.copy(penColorArgb = colorArgb) }
    fun setPenWidth(widthFraction: Float) = _uiState.update { it.copy(penWidthFraction = widthFraction) }
    fun setHighlightColor(colorArgb: Int) = _uiState.update { it.copy(highlightColorArgb = colorArgb) }
    fun setHighlightWidth(widthFraction: Float) = _uiState.update { it.copy(highlightWidthFraction = widthFraction) }
    fun setTextColor(colorArgb: Int) = _uiState.update { it.copy(textColorArgb = colorArgb) }
    fun setTextFontSize(fontSizeSp: Float) = _uiState.update { it.copy(textFontSizeSp = fontSizeSp) }

    // endregion

    // region Undo / Redo

    fun undo() {
        if (controller.undo()) {
            syncControllerState()
        }
    }

    fun redo() {
        if (controller.redo()) {
            syncControllerState()
        }
    }

    // endregion

    // region Page Operations

    fun commitReorderedPages(reordered: List<EditPageItem>) {
        val activeId = _uiState.value.currentPage?.id
        if (controller.commitReorderedPages(reordered)) {
            val newIdx = activeId?.let { id -> controller.state.pages.indexOfFirst { it.id == id } }
                ?.takeIf { it >= 0 }
            syncControllerState(preferredPageIndex = newIdx)
        }
    }

    fun movePage(fromIndex: Int, toIndex: Int) {
        if (controller.reorderPage(fromIndex, toIndex)) {
            syncControllerState(preferredPageIndex = toIndex)
        }
    }

    fun rotatePage(pageId: String, deltaDegrees: Int) {
        if (controller.rotatePage(pageId, deltaDegrees)) {
            syncControllerState()
        }
    }

    fun rotatePages(pageIds: Set<String>, deltaDegrees: Int) {
        if (controller.rotatePages(pageIds, deltaDegrees)) {
            syncControllerState()
        }
    }

    fun deletePages(pageIds: Set<String>): Boolean {
        val ok = controller.deletePages(pageIds)
        if (ok) syncControllerState(clearSelection = true)
        return ok
    }

    fun duplicatePages(pageIds: Set<String>) {
        if (controller.duplicatePages(pageIds)) {
            syncControllerState()
        }
    }

    fun insertExternalPdf(
        context: Context,
        uri: Uri,
        insertIndex: Int,
        onComplete: (insertedCount: Int, error: String?) -> Unit
    ) {
        val dir = sessionWorkDir ?: return
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    val staged = container.workspace.stageUriToFile(
                        context.contentResolver,
                        uri,
                        dir,
                        "insert_${System.currentTimeMillis()}.pdf"
                    )
                    val count = PdfCoreEngine.inspectPdf(staged)
                    (0 until count).map { idx ->
                        EditPageItem(
                            sourceFilePath = staged.absolutePath,
                            sourcePageIndex = idx,
                            sourceKind = EditPageSourceKind.INSERTED_PDF
                        )
                    }
                }
            }.onSuccess { newPages ->
                if (controller.insertPages(insertIndex, newPages)) {
                    syncControllerState()
                }
                onComplete(newPages.size, null)
            }.onFailure { err ->
                onComplete(0, PdfCoreEngine.friendlyErrorMessage(context, err))
            }
        }
    }

    fun insertImages(
        context: Context,
        uris: List<Uri>,
        insertIndex: Int,
        onComplete: (insertedCount: Int, error: String?) -> Unit
    ) {
        val dir = sessionWorkDir ?: return
        if (uris.isEmpty()) return
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    uris.mapIndexed { idx, uri ->
                        val staged = container.workspace.stageUriToFile(
                            context.contentResolver,
                            uri,
                            dir,
                            "img_${System.currentTimeMillis()}_$idx.jpg"
                        )
                        EditPageItem(
                            sourceFilePath = staged.absolutePath,
                            sourcePageIndex = 0,
                            sourceKind = EditPageSourceKind.INSERTED_IMAGE
                        )
                    }
                }
            }.onSuccess { newPages ->
                if (controller.insertPages(insertIndex, newPages)) {
                    syncControllerState()
                }
                onComplete(newPages.size, null)
            }.onFailure { err ->
                onComplete(0, err.message ?: context.getString(R.string.error_generic))
            }
        }
    }

    // endregion

    // region Per-Page Annotations

    fun addStroke(pageId: String, points: List<EditPoint>, isHighlighter: Boolean) {
        if (points.isEmpty()) return
        val cur = _uiState.value
        val ann = StrokeAnnotation(
            points = points,
            colorArgb = if (isHighlighter) cur.highlightColorArgb else cur.penColorArgb,
            widthFraction = if (isHighlighter) cur.highlightWidthFraction else cur.penWidthFraction,
            isHighlighter = isHighlighter,
            alpha = if (isHighlighter) 0.36f else 1f
        )
        if (controller.addAnnotation(pageId, ann)) {
            syncControllerState()
        }
    }

    fun addRedactBox(pageId: String, x: Float, y: Float, width: Float, height: Float) {
        val w = width.coerceIn(0.03f, 1f)
        val h = height.coerceIn(0.02f, 1f)
        val clampedX = x.coerceIn(0f, (1f - w).coerceAtLeast(0f))
        val clampedY = y.coerceIn(0f, (1f - h).coerceAtLeast(0f))
        val ann = RedactAnnotation(x = clampedX, y = clampedY, width = w, height = h)
        if (controller.addAnnotation(pageId, ann)) {
            syncControllerState()
            _uiState.update { it.copy(selectedAnnotationId = ann.id) }
        }
    }

    fun addOrUpdateTextBox(
        pageId: String,
        existingId: String?,
        text: String,
        x: Float,
        y: Float,
        colorArgb: Int,
        fontSizeSp: Float
    ) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return
        val existing = existingId?.let { id ->
            controller.state.annotationsForPage(pageId).firstOrNull { it.id == id } as? TextAnnotation
        }
        if (existing != null) {
            val updated = existing.copy(
                text = trimmed,
                colorArgb = colorArgb,
                fontSizeSp = fontSizeSp
            )
            if (controller.updateAnnotation(pageId, updated)) {
                syncControllerState()
                _uiState.update { it.copy(selectedAnnotationId = updated.id, activeTool = EditToolMode.SELECT) }
            }
        } else {
            val w = 0.48f
            val h = 0.13f
            val ann = TextAnnotation(
                text = trimmed,
                x = (x - w * 0.5f).coerceIn(0.02f, 1f - w - 0.02f),
                y = (y - h * 0.5f).coerceIn(0.02f, 1f - h - 0.02f),
                width = w,
                height = h,
                colorArgb = colorArgb,
                fontSizeSp = fontSizeSp
            )
            if (controller.addAnnotation(pageId, ann)) {
                syncControllerState()
                _uiState.update { it.copy(selectedAnnotationId = ann.id, activeTool = EditToolMode.SELECT) }
            }
        }
    }

    fun addStamp(pageId: String, preset: BilingualStampPreset) {
        val ann = StampAnnotation(
            preset = preset,
            x = 0.33f,
            y = 0.42f,
            width = 0.34f,
            height = 0.13f,
            colorArgb = preset.defaultColorArgb
        )
        if (controller.addAnnotation(pageId, ann)) {
            syncControllerState()
            _uiState.update { it.copy(selectedAnnotationId = ann.id, activeTool = EditToolMode.SELECT) }
        }
    }

    fun addSignatureBitmap(pageId: String, bitmap: Bitmap, saveForReuse: Boolean = true) {
        viewModelScope.launch {
            val savedFile = withContext(Dispatchers.IO) {
                val targetDir = if (saveForReuse) signaturesDir else (sessionWorkDir ?: signaturesDir)
                targetDir.mkdirs()
                val file = File(targetDir, "sig_${System.currentTimeMillis()}.png")
                file.outputStream().use { out ->
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                }
                file
            }
            if (saveForReuse) refreshSavedSignatures()
            addSignatureFile(pageId, savedFile)
        }
    }

    fun addSignatureFromUri(context: Context, pageId: String, uri: Uri) {
        viewModelScope.launch {
            val savedFile = runCatching {
                withContext(Dispatchers.IO) {
                    val tempDir = sessionWorkDir ?: signaturesDir
                    val raw = container.workspace.stageUriToFile(
                        context.contentResolver,
                        uri,
                        tempDir,
                        "sig_import_${System.currentTimeMillis()}.img"
                    )
                    val bmp = com.pdflab.app.engine.pdf.PdfVisualEngine.decodeExifBitmap(raw, maxDimension = 1000)
                    val out = File(signaturesDir, "sig_${System.currentTimeMillis()}.png")
                    try {
                        out.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
                    } finally {
                        bmp.recycle()
                    }
                    out
                }
            }.getOrNull() ?: return@launch
            refreshSavedSignatures()
            addSignatureFile(pageId, savedFile)
        }
    }

    fun addSignatureFile(pageId: String, file: File) {
        if (!file.isFile) return
        val ann = ImageOverlayAnnotation(
            imageFilePath = file.absolutePath,
            x = 0.52f,
            y = 0.72f,
            width = 0.36f,
            height = 0.14f,
            label = file.name
        )
        if (controller.addAnnotation(pageId, ann)) {
            syncControllerState()
            _uiState.update { it.copy(selectedAnnotationId = ann.id, activeTool = EditToolMode.SELECT) }
        }
    }

    fun deleteSavedSignature(file: File) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { file.delete() }
            refreshSavedSignatures()
        }
    }

    fun updateAnnotationTransform(pageId: String, updated: PageAnnotation) {
        if (controller.updateAnnotation(pageId, updated)) {
            syncControllerState()
        }
    }

    fun deleteAnnotation(pageId: String, annotationId: String) {
        if (controller.deleteAnnotation(pageId, annotationId)) {
            syncControllerState(clearSelection = true)
        }
    }

    fun hitTest(pageId: String, nx: Float, ny: Float): PageAnnotation? =
        controller.hitTestAnnotation(pageId, nx, ny)

    fun eraseAt(pageId: String, nx: Float, ny: Float): Boolean {
        val hit = controller.hitTestAnnotation(pageId, nx, ny) ?: return false
        return if (controller.deleteAnnotation(pageId, hit.id)) {
            syncControllerState(clearSelection = true)
            true
        } else {
            false
        }
    }

    // endregion

    // region Layout & Metadata

    fun updateWatermark(config: EditWatermarkConfig) {
        if (controller.updateWatermark(config)) syncControllerState()
    }

    fun updatePageNumbers(config: EditPageNumberConfig) {
        if (controller.updatePageNumbers(config)) syncControllerState()
    }

    fun updateMetadata(config: EditMetadataConfig) {
        if (controller.updateMetadata(config)) syncControllerState()
    }

    fun updateExportOptions(transform: (EditExportOptions) -> EditExportOptions) {
        _uiState.update { it.copy(exportOptions = transform(it.exportOptions)) }
    }

    // endregion

    // region Atomic Single-Pass Export

    fun exportEditedPdf(onError: (String) -> Unit) {
        val cur = _uiState.value
        val options = cur.exportOptions
        if (options.protectWithPassword && options.userPassword.isBlank()) {
            onError(container.appContext.getString(R.string.pdf_protect_empty_password))
            return
        }

        cancelExport()
        val exportJobDir = container.workspace.createJobDir("pdf_edit_export")
        activeExportDir = exportJobDir

        val safeBase = options.outputFileName
            .replace(Regex("""[/\\:*?"<>|]+"""), "_")
            .trim()
            .ifBlank { "edited" }
        val finalName = if (safeBase.endsWith(".pdf", ignoreCase = true)) safeBase else "$safeBase.pdf"

        val sessionSnapshot = controller.state
        val appCtx = container.appContext
        val typeface = runCatching {
            ResourcesCompat.getFont(appCtx, R.font.ibm_plex_sans_arabic_regular)
        }.getOrNull()

        _uiState.update {
            it.copy(
                phase = EditStudioPhase.EXPORTING,
                exportProgress = 0f,
                exportStatus = "",
                errorMessage = null
            )
        }

        val (workId, events) = LongJobWorker.enqueue(
            context = appCtx,
            jobDir = exportJobDir,
            workspace = container.workspace
        ) { onProgress ->
            val outFile = File(exportJobDir, finalName)
            val result = PdfEditEngine.exportEditedPdf(
                session = sessionSnapshot,
                exportOptions = options,
                workDir = exportJobDir,
                output = outFile,
                typeface = typeface,
                fontStreamProvider = {
                    appCtx.resources.openRawResource(R.font.ibm_plex_sans_arabic_regular)
                },
                onProgress = onProgress
            )
            val summaryParts = buildList {
                add("${result.pageCount} page(s)")
                if (options.compression != EditCompressionLevel.NONE && cur.sourceSizeBytes > 0L) {
                    add(
                        "${WorkWorkspace.formatBytes(cur.sourceSizeBytes)} → " +
                            WorkWorkspace.formatBytes(result.outputBytes)
                    )
                }
                if (result.encrypted) add("Encrypted")
            }
            LongJobResult(
                outputPath = outFile.absolutePath,
                displayName = finalName,
                mimeType = "application/pdf",
                summary = summaryParts.joinToString(" • ")
            )
        }
        activeExportWorkId = workId

        activeExportJob = viewModelScope.launch {
            events.collect { event ->
                when (event) {
                    is LongJobEvent.Progress -> {
                        _uiState.update {
                            it.copy(
                                exportProgress = event.fraction ?: it.exportProgress,
                                exportStatus = event.message
                            )
                        }
                    }

                    is LongJobEvent.Succeeded -> {
                        activeExportWorkId = null
                        val tempOut = File(event.result.outputPath)
                        val persisted = container.recents.recordOutput(
                            toolId = ToolIds.PDF_EDIT,
                            sourceFile = tempOut,
                            displayName = event.result.displayName,
                            mimeType = "application/pdf"
                        )
                        // Immediately clean up temporary export workspace once registered in RecentsStore
                        container.workspace.cleanupJobDir(exportJobDir)
                        activeExportDir = null

                        val finalFile = persisted?.let { File(it.filePath) } ?: tempOut
                        val output = ToolOutput(
                            file = finalFile,
                            displayName = event.result.displayName,
                            mimeType = "application/pdf",
                            summary = event.result.summary
                        )
                        _uiState.update {
                            it.copy(
                                phase = EditStudioPhase.RESULT,
                                exportedOutput = output,
                                pendingAutoOpenViewer = true
                            )
                        }
                    }

                    is LongJobEvent.Failed -> {
                        activeExportWorkId = null
                        container.workspace.cleanupJobDir(exportJobDir)
                        activeExportDir = null
                        _uiState.update { it.copy(phase = EditStudioPhase.EDITING) }
                        onError(event.error)
                    }

                    LongJobEvent.Cancelled -> {
                        activeExportWorkId = null
                        container.workspace.cleanupJobDir(exportJobDir)
                        activeExportDir = null
                        _uiState.update { it.copy(phase = EditStudioPhase.EDITING) }
                    }
                }
            }
        }
    }

    fun consumeAutoOpenViewer() {
        _uiState.update { it.copy(pendingAutoOpenViewer = false) }
    }

    fun cancelExport() {
        activeExportWorkId?.let { id ->
            LongJobWorker.cancel(container.appContext, id)
        }
        activeExportWorkId = null
        activeExportJob?.cancel()
        activeExportJob = null
        container.workspace.cleanupJobDir(activeExportDir)
        activeExportDir = null
    }

    fun saveOutputToUri(
        context: Context,
        output: ToolOutput,
        destinationUri: Uri,
        onComplete: (Boolean) -> Unit
    ) {
        viewModelScope.launch {
            val ok = runCatching {
                withContext(Dispatchers.IO) {
                    container.workspace.exportFileToUri(
                        resolver = context.contentResolver,
                        sourceFile = output.file,
                        destinationUri = destinationUri
                    )
                }
            }.isSuccess
            onComplete(ok)
        }
    }

    fun resetToPick() {
        cancelExport()
        container.workspace.cleanupJobDir(sessionWorkDir)
        sessionWorkDir = null
        controller.reset(PdfEditSessionState())
        _uiState.value = PdfEditUiState(savedSignatures = _uiState.value.savedSignatures)
    }

    override fun onCleared() {
        cancelExport()
        thumbnailCache.close()
        container.workspace.cleanupJobDir(sessionWorkDir)
        sessionWorkDir = null
        super.onCleared()
    }

    // endregion

    companion object {
        fun factory(container: AppContainer): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return PdfEditViewModel(container) as T
                }
            }
    }
}
