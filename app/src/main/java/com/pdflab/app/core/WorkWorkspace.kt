package com.pdflab.app.core

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID

/**
 * Isolated per-job temp storage inside cacheDir/work/.
 * Guarantees originals are never modified and streams large files in fixed chunks.
 */
class WorkWorkspace(private val rootDir: File) {

    init {
        rootDir.mkdirs()
    }

    fun createJobDir(prefix: String = "job"): File {
        val safePrefix = prefix.replace(Regex("[^a-zA-Z0-9_-]"), "_")
        val dir = File(rootDir, "${safePrefix}_${UUID.randomUUID().toString().take(8)}")
        dir.mkdirs()
        return dir
    }

    fun cleanupJobDir(jobDir: File?) {
        if (jobDir == null) return
        runCatching {
            if (jobDir.canonicalPath.startsWith(rootDir.canonicalPath)) {
                jobDir.deleteRecursively()
            }
        }
    }

    fun cleanupStaleJobs(maxAgeMs: Long = 24L * 60L * 60L * 1000L, nowMs: Long = System.currentTimeMillis()) {
        val children = rootDir.listFiles() ?: return
        for (child in children) {
            if (nowMs - child.lastModified() > maxAgeMs) {
                child.deleteRecursively()
            }
        }
    }

    suspend fun copyStreamCancellable(
        input: InputStream,
        output: OutputStream,
        totalBytes: Long = -1L,
        onProgress: (Float) -> Unit = {}
    ): Long {
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        var copied = 0L
        try {
            while (true) {
                currentCoroutineContext().ensureActive()
                val read = input.read(buffer)
                if (read < 0) break
                output.write(buffer, 0, read)
                copied += read
                if (totalBytes > 0) {
                    onProgress((copied.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f))
                }
            }
            output.flush()
            return copied
        } catch (e: CancellationException) {
            throw e
        }
    }

    suspend fun stageUriToFile(
        resolver: ContentResolver,
        uri: Uri,
        jobDir: File,
        fallbackName: String = "input.bin",
        onProgress: (Float) -> Unit = {}
    ): File {
        val displayName = sanitizeFileName(queryDisplayName(resolver, uri) ?: fallbackName)
        val target = uniqueFile(jobDir, displayName)
        val expectedSize = queryFileSize(resolver, uri)
        try {
            resolver.openInputStream(uri)?.use { input ->
                target.outputStream().use { output ->
                    copyStreamCancellable(input, output, expectedSize, onProgress)
                }
            } ?: error("Unable to open selected file")
            return target
        } catch (t: Throwable) {
            runCatching { target.delete() }
            throw t
        }
    }

    suspend fun exportFileToUri(
        resolver: ContentResolver,
        sourceFile: File,
        destinationUri: Uri,
        onProgress: (Float) -> Unit = {}
    ): Long {
        val total = sourceFile.length()
        sourceFile.inputStream().use { input ->
            resolver.openOutputStream(destinationUri, "w")?.use { output ->
                return copyStreamCancellable(input, output, total, onProgress)
            } ?: error("Unable to open destination file for writing")
        }
    }

    fun uniqueFile(dir: File, desiredName: String): File {
        val clean = sanitizeFileName(desiredName)
        var candidate = File(dir, clean)
        if (!candidate.exists()) return candidate
        val dot = clean.lastIndexOf('.')
        val base = if (dot > 0) clean.substring(0, dot) else clean
        val ext = if (dot > 0) clean.substring(dot) else ""
        var index = 1
        while (candidate.exists()) {
            candidate = File(dir, "${base}_$index$ext")
            index++
        }
        return candidate
    }

    companion object {
        private const val DEFAULT_BUFFER_SIZE = 64 * 1024

        fun sanitizeFileName(name: String): String {
            val base = name.substringAfterLast('/').substringAfterLast('\\').trim()
            val cleaned = base.replace(Regex("[^a-zA-Z0-9._\\-\\u0600-\\u06FF ]"), "_")
            return cleaned.ifBlank { "file" }.take(120)
        }

        fun queryDisplayName(resolver: ContentResolver, uri: Uri): String? {
            return runCatching {
                resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                    ?.use { cursor ->
                        if (cursor.moveToFirst()) cursor.getString(0) else null
                    }
            }.getOrNull()
        }

        fun queryFileSize(resolver: ContentResolver, uri: Uri): Long {
            return runCatching {
                resolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)
                    ?.use { cursor ->
                        if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getLong(0) else -1L
                    } ?: -1L
            }.getOrDefault(-1L)
        }

        fun formatBytes(bytes: Long): String {
            if (bytes < 1024L) return "$bytes B"
            val kb = bytes / 1024.0
            if (kb < 1024.0) return String.format("%.1f KB", kb)
            val mb = kb / 1024.0
            if (mb < 1024.0) return String.format("%.2f MB", mb)
            return String.format("%.2f GB", mb / 1024.0)
        }
    }
}
