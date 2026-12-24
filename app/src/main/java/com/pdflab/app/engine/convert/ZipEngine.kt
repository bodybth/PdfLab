package com.pdflab.app.engine.convert

import com.pdflab.app.core.WorkWorkspace
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

enum class ZipCompressionLevel(val deflateLevel: Int) {
    STORE(Deflater.NO_COMPRESSION),
    BALANCED(Deflater.DEFAULT_COMPRESSION),
    MAX(Deflater.BEST_COMPRESSION)
}

data class ZipEntryInfo(
    val name: String,
    val sizeBytes: Long,
    val isDirectory: Boolean
)

/**
 * Streaming ZIP create & extract engine with zip-slip and zip-bomb protections.
 */
object ZipEngine {

    private const val BUFFER_SIZE = 64 * 1024
    const val DEFAULT_MAX_EXTRACT_BYTES = 512L * 1024L * 1024L

    suspend fun createZip(
        inputs: List<Pair<String, File>>,
        level: ZipCompressionLevel = ZipCompressionLevel.BALANCED,
        outputZip: File,
        onProgress: (Float) -> Unit = {}
    ): Int {
        require(inputs.isNotEmpty()) { "Select at least one file to archive" }
        val totalBytes = inputs.sumOf { it.second.length() }.coerceAtLeast(1L)
        var writtenBytes = 0L
        val usedNames = HashSet<String>()
        val buffer = ByteArray(BUFFER_SIZE)

        ZipOutputStream(BufferedOutputStream(FileOutputStream(outputZip))).use { zos ->
            zos.setLevel(level.deflateLevel)
            for ((desiredName, file) in inputs) {
                currentCoroutineContext().ensureActive()
                val safeName = deduplicateName(WorkWorkspace.sanitizeFileName(desiredName), usedNames)
                zos.putNextEntry(ZipEntry(safeName))
                FileInputStream(file).use { fis ->
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = fis.read(buffer)
                        if (read < 0) break
                        zos.write(buffer, 0, read)
                        writtenBytes += read
                        onProgress((writtenBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 0.99f))
                    }
                }
                zos.closeEntry()
            }
        }
        onProgress(1f)
        return inputs.size
    }

    fun inspectZip(zipFile: File): List<ZipEntryInfo> {
        val entries = mutableListOf<ZipEntryInfo>()
        ZipInputStream(BufferedInputStream(FileInputStream(zipFile))).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                if (!entry.isDirectory) {
                    entries += ZipEntryInfo(
                        name = entry.name,
                        sizeBytes = entry.size.coerceAtLeast(0L),
                        isDirectory = false
                    )
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
        return entries
    }

    suspend fun extractZip(
        zipFile: File,
        destinationDir: File,
        maxTotalBytes: Long = DEFAULT_MAX_EXTRACT_BYTES,
        onProgress: (Float) -> Unit = {}
    ): List<File> {
        destinationDir.mkdirs()
        val destCanonical = destinationDir.canonicalPath + File.separator
        val extracted = mutableListOf<File>()
        val buffer = ByteArray(BUFFER_SIZE)
        var totalExtractedBytes = 0L
        val zipSize = zipFile.length().coerceAtLeast(1L)

        ZipInputStream(BufferedInputStream(FileInputStream(zipFile))).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                currentCoroutineContext().ensureActive()
                val targetFile = File(destinationDir, entry.name)
                val targetCanonical = targetFile.canonicalPath
                if (!targetCanonical.startsWith(destCanonical)) {
                    throw SecurityException("Blocked unsafe ZIP entry path: ${entry.name}")
                }

                if (entry.isDirectory) {
                    targetFile.mkdirs()
                } else {
                    targetFile.parentFile?.mkdirs()
                    BufferedOutputStream(FileOutputStream(targetFile)).use { bos ->
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val read = zis.read(buffer)
                            if (read < 0) break
                            totalExtractedBytes += read
                            if (totalExtractedBytes > maxTotalBytes) {
                                throw IllegalStateException(
                                    "Archive exceeds safe extraction limit (${WorkWorkspace.formatBytes(maxTotalBytes)})"
                                )
                            }
                            bos.write(buffer, 0, read)
                        }
                    }
                    extracted += targetFile
                }
                zis.closeEntry()
                onProgress((totalExtractedBytes.toFloat() / (zipSize * 2f)).coerceIn(0f, 0.95f))
                entry = zis.nextEntry
            }
        }
        onProgress(1f)
        return extracted
    }

    private fun deduplicateName(name: String, used: MutableSet<String>): String {
        if (used.add(name)) return name
        val dot = name.lastIndexOf('.')
        val base = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else ""
        var i = 1
        while (true) {
            val candidate = "${base}_$i$ext"
            if (used.add(candidate)) return candidate
            i++
        }
    }
}
