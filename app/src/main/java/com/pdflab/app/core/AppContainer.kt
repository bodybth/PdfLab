package com.pdflab.app.core

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

data class PdfViewerTarget(
    val uri: Uri? = null,
    val filePath: String? = null,
    val displayName: String = "document.pdf",
    val requestId: Long = System.nanoTime()
)

/**
 * Simple manual dependency container to avoid unnecessary DI framework boilerplate.
 */
class AppContainer(context: Context) {
    val appContext: Context = context.applicationContext
    val preferences: PreferencesStore = PreferencesStore(appContext)
    val recents: RecentsStore = RecentsStore(appContext)
    val workspace: WorkWorkspace = WorkWorkspace(File(appContext.cacheDir, "work"))

    private val _incomingShare = MutableStateFlow<IncomingShare?>(null)
    val incomingShare: StateFlow<IncomingShare?> = _incomingShare.asStateFlow()

    private val _viewerTarget = MutableStateFlow<PdfViewerTarget?>(null)
    val viewerTarget: StateFlow<PdfViewerTarget?> = _viewerTarget.asStateFlow()

    @Volatile
    private var pendingToolInput: Pair<String, List<Uri>>? = null

    fun setIncomingShare(share: IncomingShare) {
        _incomingShare.value = share
    }

    fun clearIncomingShare() {
        _incomingShare.value = null
    }

    fun openInPdfViewer(target: PdfViewerTarget) {
        _viewerTarget.value = target
    }

    fun stagePendingToolInput(toolId: String, uris: List<Uri>) {
        pendingToolInput = toolId to uris
    }

    fun consumePendingToolInput(toolId: String): List<Uri> {
        val current = pendingToolInput ?: return emptyList()
        if (current.first != toolId) return emptyList()
        pendingToolInput = null
        return current.second
    }
}
