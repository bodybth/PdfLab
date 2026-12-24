package com.pdflab.app.ui.components

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.pdflab.app.core.AppContainer
import com.pdflab.app.core.LongJobEvent
import com.pdflab.app.core.LongJobResult
import com.pdflab.app.core.LongJobWorker
import com.pdflab.app.core.WorkWorkspace
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

data class PickedFile(
    val uri: Uri,
    val displayName: String,
    val sizeBytes: Long
)

/**
 * Shared ViewModel managing the 4-step Pick -> Options -> Run -> Result lifecycle,
 * WorkManager execution with cancellation, and SAF export without overwriting originals.
 */
class ToolFlowViewModel(
    private val container: AppContainer,
    private val toolId: String = ""
) : ViewModel() {

    private val _flowState = MutableStateFlow<ToolFlowState>(ToolFlowState.Pick)
    val flowState: StateFlow<ToolFlowState> = _flowState.asStateFlow()

    private val _pickedFiles = MutableStateFlow<List<PickedFile>>(emptyList())
    val pickedFiles: StateFlow<List<PickedFile>> = _pickedFiles.asStateFlow()

    private var activeWorkId: UUID? = null
    private var activeJob: Job? = null
    private var currentJobDir: File? = null

    init {
        if (toolId.isNotBlank()) {
            val pendingUris = container.consumePendingToolInput(toolId)
            if (pendingUris.isNotEmpty()) {
                setPickedUris(container.appContext, pendingUris, append = false)
            }
        }
    }

    fun setPickedUris(context: Context, uris: List<Uri>, append: Boolean = false) {
        if (uris.isEmpty()) return
        val resolver = context.contentResolver
        val mapped = uris.map { uri ->
            PickedFile(
                uri = uri,
                displayName = WorkWorkspace.queryDisplayName(resolver, uri) ?: "document",
                sizeBytes = WorkWorkspace.queryFileSize(resolver, uri)
            )
        }
        val combined = if (append) _pickedFiles.value + mapped else mapped
        _pickedFiles.value = combined
        if (combined.isNotEmpty()) {
            _flowState.value = ToolFlowState.Options
        }
    }

    fun movePickedFile(fromIndex: Int, toIndex: Int) {
        val list = _pickedFiles.value.toMutableList()
        if (fromIndex !in list.indices || toIndex !in list.indices) return
        val item = list.removeAt(fromIndex)
        list.add(toIndex, item)
        _pickedFiles.value = list
    }

    fun removePickedFile(index: Int) {
        val list = _pickedFiles.value.toMutableList()
        if (index !in list.indices) return
        list.removeAt(index)
        _pickedFiles.value = list
        if (list.isEmpty()) {
            _flowState.value = ToolFlowState.Pick
        }
    }

    fun goToOptions() {
        _flowState.value = ToolFlowState.Options
    }

    fun setRunning(progress: Float?, message: String = "") {
        _flowState.value = ToolFlowState.Running(progress, message)
    }

    fun setError(message: String) {
        _flowState.value = ToolFlowState.Error(message)
    }

    fun runWithWorkManager(
        jobPrefix: String,
        task: suspend (jobDir: File, onProgress: (Float, String) -> Unit) -> LongJobResult
    ) {
        cancelRunning()
        val jobDir = container.workspace.createJobDir(jobPrefix)
        currentJobDir = jobDir
        _flowState.value = ToolFlowState.Running(0f, "")

        val (workId, events) = LongJobWorker.enqueue(
            context = container.appContext,
            jobDir = jobDir,
            workspace = container.workspace
        ) { onProgress ->
            task(jobDir, onProgress)
        }
        activeWorkId = workId

        activeJob = viewModelScope.launch {
            events.collect { event ->
                when (event) {
                    is LongJobEvent.Progress -> {
                        _flowState.value = ToolFlowState.Running(
                            progress = event.fraction,
                            statusMessage = event.message
                        )
                    }

                    is LongJobEvent.Succeeded -> {
                        activeWorkId = null
                        val file = File(event.result.outputPath)
                        val output = ToolOutput(
                            file = file,
                            displayName = event.result.displayName,
                            mimeType = event.result.mimeType,
                            summary = event.result.summary,
                            textPreview = event.result.textPreview
                        )
                        recordRecent(jobPrefix, output)
                        _flowState.value = ToolFlowState.Result(output)
                    }

                    is LongJobEvent.Failed -> {
                        activeWorkId = null
                        container.workspace.cleanupJobDir(jobDir)
                        _flowState.value = ToolFlowState.Error(event.error)
                    }

                    LongJobEvent.Cancelled -> {
                        activeWorkId = null
                        container.workspace.cleanupJobDir(jobDir)
                        _flowState.value = if (_pickedFiles.value.isNotEmpty()) {
                            ToolFlowState.Options
                        } else {
                            ToolFlowState.Pick
                        }
                    }
                }
            }
        }
    }

    fun runDirect(
        jobPrefix: String,
        task: suspend (jobDir: File, onProgress: (Float, String) -> Unit) -> ToolOutput
    ) {
        cancelRunning()
        val jobDir = container.workspace.createJobDir(jobPrefix)
        currentJobDir = jobDir
        _flowState.value = ToolFlowState.Running(0f, "")

        activeJob = viewModelScope.launch {
            try {
                val output = withContext(Dispatchers.IO) {
                    task(jobDir) { p, msg ->
                        _flowState.value = ToolFlowState.Running(p, msg)
                    }
                }
                recordRecent(jobPrefix, output)
                _flowState.value = ToolFlowState.Result(output)
            } catch (_: CancellationException) {
                container.workspace.cleanupJobDir(jobDir)
                _flowState.value = if (_pickedFiles.value.isNotEmpty()) {
                    ToolFlowState.Options
                } else {
                    ToolFlowState.Pick
                }
            } catch (t: Throwable) {
                container.workspace.cleanupJobDir(jobDir)
                _flowState.value = ToolFlowState.Error(t.message ?: "Operation failed")
            }
        }
    }

    private suspend fun recordRecent(jobPrefix: String, output: ToolOutput) {
        runCatching {
            container.recents.recordOutput(
                toolId = toolId.ifBlank { jobPrefix },
                sourceFile = output.file,
                displayName = output.displayName,
                mimeType = output.mimeType
            )
        }
    }

    fun cancelRunning() {
        activeWorkId?.let { id ->
            LongJobWorker.cancel(container.appContext, id)
        }
        activeWorkId = null
        activeJob?.cancel()
        activeJob = null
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

    fun reset() {
        cancelRunning()
        container.workspace.cleanupJobDir(currentJobDir)
        currentJobDir = null
        _pickedFiles.value = emptyList()
        _flowState.value = ToolFlowState.Pick
    }

    override fun onCleared() {
        cancelRunning()
        container.workspace.cleanupJobDir(currentJobDir)
        super.onCleared()
    }

    companion object {
        fun factory(container: AppContainer, toolId: String = ""): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return ToolFlowViewModel(container, toolId) as T
                }
            }
    }
}
