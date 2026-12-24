package com.pdflab.app.core

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

data class LongJobResult(
    val outputPath: String,
    val displayName: String,
    val mimeType: String,
    val summary: String? = null,
    val textPreview: String? = null
)

internal data class RegisteredLongJob(
    val task: suspend ((Float, String) -> Unit) -> LongJobResult,
    val jobDir: File? = null,
    val workspace: WorkWorkspace? = null
) {
    fun cleanupJobDir() {
        val dir = jobDir ?: return
        if (workspace != null) {
            workspace.cleanupJobDir(dir)
        } else {
            runCatching { dir.deleteRecursively() }
        }
    }
}

/**
 * Lightweight WorkManager-backed runner for long-running offline file jobs
 * (large PDF merges/compressions, batch image processing, media conversion).
 * Supports progress reporting, cooperative cancellation, and immediate workspace cleanup.
 */
object LongJobRegistry {
    private val tasks = ConcurrentHashMap<String, RegisteredLongJob>()
    private val activeJobDirs = ConcurrentHashMap<String, Pair<File, WorkWorkspace?>>()

    fun register(
        task: suspend ((Float, String) -> Unit) -> LongJobResult,
        jobDir: File? = null,
        workspace: WorkWorkspace? = null
    ): String {
        val token = UUID.randomUUID().toString()
        tasks[token] = RegisteredLongJob(task, jobDir, workspace)
        if (jobDir != null) {
            activeJobDirs[token] = jobDir to workspace
        }
        return token
    }

    internal fun take(token: String): RegisteredLongJob? = tasks.remove(token)

    internal fun markFinished(token: String) {
        tasks.remove(token)
        activeJobDirs.remove(token)
    }

    /**
     * Cancels a registered or active job token and immediately deletes its working directory
     * so cancelled WorkManager jobs never orphan temporary files.
     */
    fun cancelAndCleanup(token: String) {
        val pending = tasks.remove(token)
        val tracked = activeJobDirs.remove(token)
        pending?.cleanupJobDir()
        if (tracked != null) {
            val (dir, ws) = tracked
            if (ws != null) ws.cleanupJobDir(dir) else runCatching { dir.deleteRecursively() }
        }
    }

    fun remove(token: String) {
        cancelAndCleanup(token)
    }
}

sealed interface LongJobEvent {
    data class Progress(val fraction: Float, val message: String) : LongJobEvent
    data class Succeeded(val result: LongJobResult) : LongJobEvent
    data class Failed(val error: String) : LongJobEvent
    data object Cancelled : LongJobEvent
}

class LongJobWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val token = inputData.getString(KEY_TOKEN) ?: return Result.failure(
            workDataOf(KEY_ERROR to "Missing job token")
        )
        val registered = LongJobRegistry.take(token) ?: return Result.failure(
            workDataOf(KEY_ERROR to "Job expired before execution")
        )
        return try {
            val result = registered.task { fraction, message ->
                setProgressAsync(
                    workDataOf(
                        KEY_PROGRESS to fraction.coerceIn(0f, 1f),
                        KEY_MESSAGE to message
                    )
                )
            }
            LongJobRegistry.markFinished(token)
            Result.success(
                workDataOf(
                    KEY_OUT_PATH to result.outputPath,
                    KEY_OUT_NAME to result.displayName,
                    KEY_OUT_MIME to result.mimeType,
                    KEY_OUT_SUMMARY to result.summary,
                    KEY_OUT_PREVIEW to result.textPreview?.take(1500)
                )
            )
        } catch (e: CancellationException) {
            withContext(NonCancellable) {
                LongJobRegistry.cancelAndCleanup(token)
                registered.cleanupJobDir()
            }
            throw e
        } catch (t: Throwable) {
            withContext(NonCancellable) {
                LongJobRegistry.cancelAndCleanup(token)
                registered.cleanupJobDir()
            }
            Result.failure(workDataOf(KEY_ERROR to (t.message ?: "Operation failed")))
        }
    }

    companion object {
        const val KEY_TOKEN = "job_token"
        const val KEY_PROGRESS = "progress"
        const val KEY_MESSAGE = "message"
        const val KEY_ERROR = "error"
        const val KEY_OUT_PATH = "out_path"
        const val KEY_OUT_NAME = "out_name"
        const val KEY_OUT_MIME = "out_mime"
        const val KEY_OUT_SUMMARY = "out_summary"
        const val KEY_OUT_PREVIEW = "out_preview"

        fun enqueue(
            context: Context,
            jobDir: File? = null,
            workspace: WorkWorkspace? = null,
            task: suspend ((Float, String) -> Unit) -> LongJobResult
        ): Pair<UUID, Flow<LongJobEvent>> {
            val token = LongJobRegistry.register(task, jobDir, workspace)
            val request = OneTimeWorkRequestBuilder<LongJobWorker>()
                .setInputData(Data.Builder().putString(KEY_TOKEN, token).build())
                .build()
            val workManager = WorkManager.getInstance(context)
            workManager.enqueue(request)

            val flow = workManager.getWorkInfoByIdFlow(request.id).map { info ->
                when (info?.state) {
                    WorkInfo.State.SUCCEEDED -> LongJobEvent.Succeeded(
                        LongJobResult(
                            outputPath = info.outputData.getString(KEY_OUT_PATH).orEmpty(),
                            displayName = info.outputData.getString(KEY_OUT_NAME).orEmpty(),
                            mimeType = info.outputData.getString(KEY_OUT_MIME).orEmpty(),
                            summary = info.outputData.getString(KEY_OUT_SUMMARY),
                            textPreview = info.outputData.getString(KEY_OUT_PREVIEW)
                        )
                    )

                    WorkInfo.State.FAILED -> {
                        LongJobRegistry.cancelAndCleanup(token)
                        LongJobEvent.Failed(
                            info.outputData.getString(KEY_ERROR) ?: "Operation failed"
                        )
                    }

                    WorkInfo.State.CANCELLED -> {
                        LongJobRegistry.cancelAndCleanup(token)
                        LongJobEvent.Cancelled
                    }

                    else -> LongJobEvent.Progress(
                        fraction = info?.progress?.getFloat(KEY_PROGRESS, 0f) ?: 0f,
                        message = info?.progress?.getString(KEY_MESSAGE).orEmpty()
                    )
                }
            }
            return request.id to flow
        }

        fun cancel(context: Context, id: UUID) {
            WorkManager.getInstance(context).cancelWorkById(id)
        }
    }
}
