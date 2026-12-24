package com.pdflab.app.feature.viewer

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.pdflab.app.core.AppContainer
import com.pdflab.app.core.FileExportHelper
import com.pdflab.app.core.PdfViewerTarget
import com.pdflab.app.core.PreferencesStore
import com.pdflab.app.engine.pdf.PdfCoreEngine
import com.pdflab.app.engine.pdf.PdfDocumentError
import com.pdflab.app.engine.pdf.PdfErrorKind
import com.pdflab.app.engine.pdf.PdfSearchMatch
import com.pdflab.app.engine.pdf.PdfThumbnailCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

data class PdfViewerUiState(
    val displayName: String = "",
    val isLoading: Boolean = true,
    val errorKind: PdfErrorKind? = null,
    val errorMessage: String? = null,
    val localFile: File? = null,
    val pageCount: Int = 0,
    val currentPage: Int = 0,
    val initialRestorePage: Int? = null,
    val nightMode: Boolean = false,
    val keepScreenOn: Boolean = false,
    val searchOpen: Boolean = false,
    val searchQuery: String = "",
    val isIndexingText: Boolean = false,
    val searchMatches: List<PdfSearchMatch> = emptyList(),
    val activeMatchIndex: Int = -1,
    val jumpRequestId: Long = 0L,
    val jumpTargetPage: Int = 0
) {
    val totalOccurrences: Int get() = searchMatches.sumOf { it.matchCount }
    val activeMatch: PdfSearchMatch? get() = searchMatches.getOrNull(activeMatchIndex)
}

class PdfViewerViewModel(
    private val container: AppContainer,
    private val target: PdfViewerTarget
) : ViewModel() {

    private val _uiState = MutableStateFlow(PdfViewerUiState(displayName = target.displayName))
    val uiState: StateFlow<PdfViewerUiState> = _uiState.asStateFlow()

    val pageCache: PdfThumbnailCache = PdfThumbnailCache()

    private var stagedViewerDir: File? = null
    private var docKey: String = ""
    private var cachedPagesText: List<String>? = null
    private var textExtractJob: Job? = null
    private var savePageJob: Job? = null

    init {
        observePreferences()
        loadDocument()
    }

    private fun observePreferences() {
        viewModelScope.launch {
            container.preferences.viewerNightMode.collect { night ->
                _uiState.update { it.copy(nightMode = night) }
            }
        }
        viewModelScope.launch {
            container.preferences.viewerKeepScreenOn.collect { keepOn ->
                _uiState.update { it.copy(keepScreenOn = keepOn) }
            }
        }
    }

    private fun loadDocument() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorKind = null, errorMessage = null) }
            val identifier = target.uri?.toString()
                ?: target.filePath
                ?: target.displayName
            docKey = PreferencesStore.documentKeyFor(identifier)

            val result = runCatching {
                withContext(Dispatchers.IO) {
                    val file = resolveLocalFile()
                    val count = PdfCoreEngine.inspectPdf(file)
                    val savedPage = container.preferences.getLastReadPage(docKey)
                        .coerceIn(0, (count - 1).coerceAtLeast(0))
                    Triple(file, count, savedPage)
                }
            }

            result.onSuccess { (file, count, savedPage) ->
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        localFile = file,
                        pageCount = count,
                        currentPage = savedPage,
                        initialRestorePage = savedPage
                    )
                }
            }.onFailure { err ->
                val pdfErr = (err as? PdfDocumentError) ?: (err.cause as? PdfDocumentError)
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        errorKind = pdfErr?.kind,
                        errorMessage = PdfCoreEngine.friendlyErrorMessage(container.appContext, err)
                    )
                }
            }
        }
    }

    private suspend fun resolveLocalFile(): File {
        target.filePath?.let { path ->
            val existing = File(path)
            if (existing.isFile) return existing
        }
        val uri = target.uri ?: throw PdfDocumentError(PdfErrorKind.CORRUPTED, "Missing PDF source")
        val dir = container.workspace.createJobDir("pdf_viewer")
        stagedViewerDir = dir
        return container.workspace.stageUriToFile(
            resolver = container.appContext.contentResolver,
            uri = uri,
            jobDir = dir,
            fallbackName = target.displayName.ifBlank { "document.pdf" }
        )
    }

    fun onInitialRestoreConsumed() {
        _uiState.update { it.copy(initialRestorePage = null) }
    }

    fun onVisiblePageChanged(pageIndex: Int) {
        val count = _uiState.value.pageCount
        if (count <= 0) return
        val clamped = pageIndex.coerceIn(0, count - 1)
        if (_uiState.value.currentPage == clamped) return
        _uiState.update { it.copy(currentPage = clamped) }
        savePageJob?.cancel()
        savePageJob = viewModelScope.launch {
            container.preferences.saveLastReadPage(docKey, clamped)
        }
    }

    fun jumpToPage(pageIndex: Int) {
        val count = _uiState.value.pageCount
        if (count <= 0) return
        val clamped = pageIndex.coerceIn(0, count - 1)
        _uiState.update {
            it.copy(
                currentPage = clamped,
                jumpTargetPage = clamped,
                jumpRequestId = it.jumpRequestId + 1L
            )
        }
        savePageJob?.cancel()
        savePageJob = viewModelScope.launch {
            container.preferences.saveLastReadPage(docKey, clamped)
        }
    }

    fun toggleNightMode() {
        val next = !_uiState.value.nightMode
        viewModelScope.launch {
            container.preferences.setViewerNightMode(next)
        }
    }

    fun toggleKeepScreenOn() {
        val next = !_uiState.value.keepScreenOn
        viewModelScope.launch {
            container.preferences.setViewerKeepScreenOn(next)
        }
    }

    fun toggleSearchBar() {
        val opening = !_uiState.value.searchOpen
        _uiState.update {
            if (opening) {
                it.copy(searchOpen = true)
            } else {
                it.copy(
                    searchOpen = false,
                    searchQuery = "",
                    searchMatches = emptyList(),
                    activeMatchIndex = -1
                )
            }
        }
        if (opening) {
            ensureTextIndexed()
        }
    }

    fun onSearchQueryChange(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
        val pagesText = cachedPagesText
        if (pagesText != null) {
            applySearch(pagesText, query)
        } else {
            ensureTextIndexed()
        }
    }

    private fun ensureTextIndexed() {
        if (cachedPagesText != null || textExtractJob?.isActive == true) return
        val file = _uiState.value.localFile ?: return
        textExtractJob = viewModelScope.launch {
            _uiState.update { it.copy(isIndexingText = true) }
            val extracted = runCatching {
                withContext(Dispatchers.IO) {
                    PdfCoreEngine.extractPagesText(file)
                }
            }.getOrNull()
            cachedPagesText = extracted ?: emptyList()
            _uiState.update { it.copy(isIndexingText = false) }
            val currentQuery = _uiState.value.searchQuery
            if (currentQuery.isNotBlank()) {
                applySearch(cachedPagesText.orEmpty(), currentQuery)
            }
        }
    }

    private fun applySearch(pagesText: List<String>, query: String) {
        val matches = PdfCoreEngine.searchPagesText(pagesText, query)
        val nextActive = if (matches.isNotEmpty()) 0 else -1
        _uiState.update {
            it.copy(
                searchMatches = matches,
                activeMatchIndex = nextActive
            )
        }
        if (matches.isNotEmpty()) {
            jumpToPage(matches[0].pageIndex)
        }
    }

    fun nextSearchMatch() {
        val matches = _uiState.value.searchMatches
        if (matches.isEmpty()) return
        val next = (_uiState.value.activeMatchIndex + 1) % matches.size
        _uiState.update { it.copy(activeMatchIndex = next) }
        jumpToPage(matches[next].pageIndex)
    }

    fun previousSearchMatch() {
        val matches = _uiState.value.searchMatches
        if (matches.isEmpty()) return
        val prev = if (_uiState.value.activeMatchIndex <= 0) matches.lastIndex else _uiState.value.activeMatchIndex - 1
        _uiState.update { it.copy(activeMatchIndex = prev) }
        jumpToPage(matches[prev].pageIndex)
    }

    /**
     * Returns a stable readable URI for handing off this PDF to an editing tool.
     */
    fun handoffUri(context: Context): Uri? {
        target.uri?.let { return it }
        val file = _uiState.value.localFile ?: return null
        return runCatching { FileExportHelper.uriForFile(context, file) }.getOrNull()
    }

    override fun onCleared() {
        textExtractJob?.cancel()
        savePageJob?.cancel()
        pageCache.close()
        container.workspace.cleanupJobDir(stagedViewerDir)
        super.onCleared()
    }

    companion object {
        fun factory(
            container: AppContainer,
            target: PdfViewerTarget
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return PdfViewerViewModel(container, target) as T
            }
        }
    }
}
