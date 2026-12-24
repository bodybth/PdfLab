package com.pdflab.app.engine.pdf

import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.multipdf.PDFMergerUtility
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.encryption.AccessPermission
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import com.tom_roush.pdfbox.pdmodel.encryption.StandardProtectionPolicy
import com.tom_roush.pdfbox.pdmodel.font.PDFont
import com.tom_roush.pdfbox.pdmodel.font.PDType0Font
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

enum class PdfErrorKind {
    ENCRYPTED,
    CORRUPTED,
    EMPTY
}

class PdfDocumentError(
    val kind: PdfErrorKind,
    message: String,
    cause: Throwable? = null
) : IllegalArgumentException(message, cause)

data class PdfSearchMatch(
    val pageIndex: Int,
    val matchCount: Int,
    val snippet: String
)

data class PageEditSpec(
    val originalIndex: Int,
    val extraRotationDegrees: Int = 0
)

/**
 * Describes a single page in the visual organizer output — may come from the original PDF,
 * a duplicated page, an externally inserted PDF, or an inserted image file.
 */
data class OrganizedPageSource(
    val sourceFile: File,
    val pageIndex: Int = 0,
    val rotationDegrees: Int = 0,
    val isImage: Boolean = false
)

enum class PageNumberPosition {
    BOTTOM_CENTER,
    BOTTOM_END,
    BOTTOM_START,
    TOP_CENTER,
    TOP_END,
    TOP_START
}

enum class PageNumberFormat {
    NUMBER_ONLY,
    NUMBER_OF_TOTAL,
    PAGE_X_OF_Y
}

data class PageNumberOptions(
    val position: PageNumberPosition = PageNumberPosition.BOTTOM_CENTER,
    val format: PageNumberFormat = PageNumberFormat.NUMBER_OF_TOTAL,
    val startNumber: Int = 1,
    val fontSize: Float = 11f,
    val marginPt: Float = 28f
)

data class ExtractImagesResult(
    val imageCount: Int,
    val outputFile: File,
    val mimeType: String
)

object PdfCoreEngine {

    private fun tempMemory(): MemoryUsageSetting = MemoryUsageSetting.setupTempFileOnly()

    /**
     * Safely validates a PDF file and returns its page count, classifying encrypted,
     * zero-page, and corrupted/unreadable documents with [PdfDocumentError].
     */
    fun inspectPdf(pdfFile: File, password: String = ""): Int {
        if (!pdfFile.isFile || pdfFile.length() == 0L) {
            throw PdfDocumentError(PdfErrorKind.CORRUPTED, "File is empty or unreadable")
        }
        return try {
            PDDocument.load(pdfFile, password, tempMemory()).use { doc ->
                val count = doc.numberOfPages
                if (count <= 0) {
                    throw PdfDocumentError(PdfErrorKind.EMPTY, "PDF contains no pages")
                }
                count
            }
        } catch (e: PdfDocumentError) {
            throw e
        } catch (e: InvalidPasswordException) {
            throw PdfDocumentError(PdfErrorKind.ENCRYPTED, "PDF is password-protected", e)
        } catch (t: Throwable) {
            throw PdfDocumentError(PdfErrorKind.CORRUPTED, "PDF is corrupted or unsupported", t)
        }
    }

    fun getPageCount(pdfFile: File, password: String = ""): Int =
        inspectPdf(pdfFile, password)

    /**
     * Parses human-friendly 1-based range strings like "1-3, 5, 8-10" into 0-based page indices.
     */
    fun parsePageRanges(spec: String, totalPages: Int): List<Int> {
        require(totalPages > 0) { "PDF has no pages" }
        val trimmed = spec.trim()
        if (trimmed.isEmpty()) return (0 until totalPages).toList()
        val result = mutableListOf<Int>()
        for (part in trimmed.split(",")) {
            val token = part.trim()
            if (token.isEmpty()) continue
            if ("-" in token) {
                val bounds = token.split("-")
                require(bounds.size == 2) { "Invalid range: $token" }
                val start = bounds[0].trim().toIntOrNull()
                    ?: throw IllegalArgumentException("Invalid page number in $token")
                val end = bounds[1].trim().toIntOrNull()
                    ?: throw IllegalArgumentException("Invalid page number in $token")
                require(start in 1..totalPages && end in 1..totalPages && start <= end) {
                    "Range $token out of bounds (1-$totalPages)"
                }
                for (p in start..end) result.add(p - 1)
            } else {
                val page = token.toIntOrNull()
                    ?: throw IllegalArgumentException("Invalid page number: $token")
                require(page in 1..totalPages) {
                    "Page $page out of bounds (1-$totalPages)"
                }
                result.add(page - 1)
            }
        }
        require(result.isNotEmpty()) { "No valid pages selected" }
        return result
    }

    suspend fun merge(
        inputs: List<File>,
        output: File,
        onProgress: (Float) -> Unit = {}
    ): Int {
        require(inputs.size >= 2) { "Select at least two PDF files to merge" }
        val merger = PDFMergerUtility()
        merger.destinationFileName = output.absolutePath
        var totalPages = 0
        inputs.forEachIndexed { idx, file ->
            currentCoroutineContext().ensureActive()
            PDDocument.load(file, tempMemory()).use { doc ->
                totalPages += doc.numberOfPages
            }
            merger.addSource(file)
            onProgress(((idx + 1).toFloat() / (inputs.size + 1).toFloat()) * 0.7f)
        }
        currentCoroutineContext().ensureActive()
        merger.mergeDocuments(tempMemory())
        onProgress(1f)
        return totalPages
    }

    suspend fun splitByRanges(
        input: File,
        rangeSpec: String,
        output: File,
        onProgress: (Float) -> Unit = {}
    ): Int {
        PDDocument.load(input, tempMemory()).use { src ->
            val indices = parsePageRanges(rangeSpec, src.numberOfPages)
            PDDocument(tempMemory()).use { out ->
                indices.forEachIndexed { i, pageIndex ->
                    currentCoroutineContext().ensureActive()
                    out.importPage(src.getPage(pageIndex))
                    onProgress((i + 1).toFloat() / indices.size.toFloat())
                }
                out.save(output)
            }
            return indices.size
        }
    }

    suspend fun splitEveryNPages(
        input: File,
        pagesPerChunk: Int,
        workDir: File,
        outputZip: File,
        onProgress: (Float) -> Unit = {}
    ): Int {
        require(pagesPerChunk >= 1) { "Pages per split must be at least 1" }
        val chunksDir = File(workDir, "split_chunks").apply { mkdirs() }
        val chunkFiles = mutableListOf<File>()
        PDDocument.load(input, tempMemory()).use { src ->
            val total = src.numberOfPages
            require(total > 0) { "PDF has no pages" }
            val numChunks = (total + pagesPerChunk - 1) / pagesPerChunk
            for (chunkIndex in 0 until numChunks) {
                currentCoroutineContext().ensureActive()
                val start = chunkIndex * pagesPerChunk
                val end = minOf(start + pagesPerChunk, total)
                val chunkFile = File(chunksDir, "part_${chunkIndex + 1}_p${start + 1}-${end}.pdf")
                PDDocument(tempMemory()).use { chunkDoc ->
                    for (p in start until end) {
                        chunkDoc.importPage(src.getPage(p))
                    }
                    chunkDoc.save(chunkFile)
                }
                chunkFiles += chunkFile
                onProgress(((chunkIndex + 1).toFloat() / numChunks.toFloat()) * 0.85f)
            }
        }
        zipFiles(chunkFiles, outputZip)
        onProgress(1f)
        return chunkFiles.size
    }

    suspend fun organizePages(
        input: File,
        specs: List<PageEditSpec>,
        output: File,
        onProgress: (Float) -> Unit = {}
    ): Int {
        return organizeMultiSourcePages(
            specs = specs.map {
                OrganizedPageSource(
                    sourceFile = input,
                    pageIndex = it.originalIndex,
                    rotationDegrees = it.extraRotationDegrees,
                    isImage = false
                )
            },
            output = output,
            onProgress = onProgress
        )
    }

    /**
     * Builds a single clean output PDF from an arbitrary ordered list of PDF pages (from one or
     * multiple source PDFs, including duplicated pages with independent rotations) and/or images.
     */
    suspend fun organizeMultiSourcePages(
        specs: List<OrganizedPageSource>,
        output: File,
        onProgress: (Float) -> Unit = {}
    ): Int {
        require(specs.isNotEmpty()) { "Keep at least one page in the document" }
        val openDocs = LinkedHashMap<String, PDDocument>()
        try {
            PDDocument(tempMemory()).use { out ->
                specs.forEachIndexed { idx, spec ->
                    currentCoroutineContext().ensureActive()
                    if (spec.isImage) {
                        val raw = PdfVisualEngine.decodeExifBitmap(spec.sourceFile, maxDimension = 2480)
                        val opaque = if (raw.hasAlpha()) {
                            android.graphics.Bitmap.createBitmap(
                                raw.width,
                                raw.height,
                                android.graphics.Bitmap.Config.ARGB_8888
                            ).also { bmp ->
                                val c = android.graphics.Canvas(bmp)
                                c.drawColor(android.graphics.Color.WHITE)
                                c.drawBitmap(raw, 0f, 0f, null)
                                raw.recycle()
                            }
                        } else {
                            raw
                        }
                        try {
                            val pageRect = com.tom_roush.pdfbox.pdmodel.common.PDRectangle.A4
                            val page = com.tom_roush.pdfbox.pdmodel.PDPage(pageRect)
                            out.addPage(page)
                            val xObj = com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
                                .createFromImage(out, opaque, 0.88f)
                            val margin = 18f
                            val availW = (pageRect.width - 2f * margin).coerceAtLeast(1f)
                            val availH = (pageRect.height - 2f * margin).coerceAtLeast(1f)
                            val scale = minOf(
                                availW / opaque.width.toFloat(),
                                availH / opaque.height.toFloat()
                            )
                            val drawW = opaque.width * scale
                            val drawH = opaque.height * scale
                            val x = (pageRect.width - drawW) / 2f
                            val y = (pageRect.height - drawH) / 2f
                            PDPageContentStream(out, page).use { cs ->
                                cs.drawImage(xObj, x, y, drawW, drawH)
                            }
                            page.rotation = ((spec.rotationDegrees % 360) + 360) % 360
                        } finally {
                            opaque.recycle()
                        }
                    } else {
                        val key = spec.sourceFile.absolutePath
                        val srcDoc = openDocs.getOrPut(key) {
                            PDDocument.load(spec.sourceFile, tempMemory())
                        }
                        require(spec.pageIndex in 0 until srcDoc.numberOfPages) {
                            "Invalid page index ${spec.pageIndex} for ${spec.sourceFile.name}"
                        }
                        val imported = out.importPage(srcDoc.getPage(spec.pageIndex))
                        val normalizedRotation = ((imported.rotation + spec.rotationDegrees) % 360 + 360) % 360
                        imported.rotation = normalizedRotation
                    }
                    onProgress(((idx + 1).toFloat() / specs.size.toFloat()) * 0.92f)
                }
                currentCoroutineContext().ensureActive()
                out.save(output)
            }
        } finally {
            openDocs.values.forEach { doc ->
                runCatching { doc.close() }
            }
        }
        onProgress(1f)
        return specs.size
    }

    suspend fun protect(
        input: File,
        userPassword: String,
        ownerPassword: String,
        output: File,
        onProgress: (Float) -> Unit = {}
    ) {
        require(userPassword.isNotBlank()) { "Password cannot be empty" }
        currentCoroutineContext().ensureActive()
        onProgress(0.2f)
        PDDocument.load(input, tempMemory()).use { doc ->
            val effectiveOwner = ownerPassword.ifBlank { userPassword }
            val accessPermission = AccessPermission()
            val policy = StandardProtectionPolicy(effectiveOwner, userPassword, accessPermission).apply {
                encryptionKeyLength = 256
                permissions = accessPermission
            }
            currentCoroutineContext().ensureActive()
            onProgress(0.6f)
            doc.protect(policy)
            doc.save(output)
        }
        onProgress(1f)
    }

    suspend fun unlock(
        input: File,
        password: String,
        output: File,
        onProgress: (Float) -> Unit = {}
    ) {
        currentCoroutineContext().ensureActive()
        onProgress(0.3f)
        PDDocument.load(input, password, tempMemory()).use { doc ->
            doc.isAllSecurityToBeRemoved = true
            currentCoroutineContext().ensureActive()
            onProgress(0.75f)
            doc.save(output)
        }
        onProgress(1f)
    }

    suspend fun addPageNumbers(
        input: File,
        options: PageNumberOptions,
        output: File,
        fontStreamProvider: (() -> InputStream)? = null,
        onProgress: (Float) -> Unit = {}
    ): Int {
        PDDocument.load(input, tempMemory()).use { doc ->
            val total = doc.numberOfPages
            val font: PDFont = fontStreamProvider?.let { provider ->
                runCatching {
                    provider().use { stream -> PDType0Font.load(doc, stream) }
                }.getOrNull()
            } ?: PDType1Font.HELVETICA

            for (i in 0 until total) {
                currentCoroutineContext().ensureActive()
                val page = doc.getPage(i)
                val box = page.cropBox ?: page.mediaBox
                val pageNum = options.startNumber + i
                val totalNum = options.startNumber + total - 1
                val label = when (options.format) {
                    PageNumberFormat.NUMBER_ONLY -> "$pageNum"
                    PageNumberFormat.NUMBER_OF_TOTAL -> "$pageNum / $totalNum"
                    PageNumberFormat.PAGE_X_OF_Y -> "Page $pageNum of $totalNum"
                }
                val textWidth = font.getStringWidth(label) / 1000f * options.fontSize
                val x = when (options.position) {
                    PageNumberPosition.BOTTOM_START, PageNumberPosition.TOP_START ->
                        box.lowerLeftX + options.marginPt
                    PageNumberPosition.BOTTOM_END, PageNumberPosition.TOP_END ->
                        box.upperRightX - options.marginPt - textWidth
                    PageNumberPosition.BOTTOM_CENTER, PageNumberPosition.TOP_CENTER ->
                        box.lowerLeftX + (box.width - textWidth) / 2f
                }
                val y = when (options.position) {
                    PageNumberPosition.TOP_START, PageNumberPosition.TOP_CENTER, PageNumberPosition.TOP_END ->
                        box.upperRightY - options.marginPt
                    PageNumberPosition.BOTTOM_START, PageNumberPosition.BOTTOM_CENTER, PageNumberPosition.BOTTOM_END ->
                        box.lowerLeftY + options.marginPt
                }

                PDPageContentStream(
                    doc,
                    page,
                    PDPageContentStream.AppendMode.APPEND,
                    true,
                    true
                ).use { cs ->
                    cs.beginText()
                    cs.setFont(font, options.fontSize)
                    cs.setNonStrokingColor(60f / 255f, 68f / 255f, 64f / 255f)
                    cs.newLineAtOffset(x, y)
                    cs.showText(label)
                    cs.endText()
                }
                onProgress((i + 1).toFloat() / total.toFloat())
            }
            doc.save(output)
            return total
        }
    }

    suspend fun extractText(
        input: File,
        outputTxt: File,
        onProgress: (Float) -> Unit = {}
    ): String {
        val builder = StringBuilder()
        PDDocument.load(input, tempMemory()).use { doc ->
            val total = doc.numberOfPages
            val stripper = PDFTextStripper()
            for (pageNum in 1..total) {
                currentCoroutineContext().ensureActive()
                stripper.startPage = pageNum
                stripper.endPage = pageNum
                val text = stripper.getText(doc).trim()
                if (total > 1) {
                    builder.append("--- Page $pageNum ---\n")
                }
                builder.append(text).append("\n\n")
                onProgress(pageNum.toFloat() / total.coerceAtLeast(1).toFloat())
            }
        }
        val finalText = builder.toString().trim()
        outputTxt.writeText(finalText, Charsets.UTF_8)
        return finalText
    }

    suspend fun extractEmbeddedImages(
        input: File,
        workDir: File,
        outputZip: File,
        onProgress: (Float) -> Unit = {}
    ): ExtractImagesResult {
        val imgDir = File(workDir, "extracted_images").apply { mkdirs() }
        val extracted = mutableListOf<File>()
        PDDocument.load(input, tempMemory()).use { doc ->
            val total = doc.numberOfPages.coerceAtLeast(1)
            var counter = 0
            for (pageIdx in 0 until doc.numberOfPages) {
                currentCoroutineContext().ensureActive()
                val resources = doc.getPage(pageIdx).resources ?: continue
                for (name: COSName in resources.xObjectNames) {
                    currentCoroutineContext().ensureActive()
                    val xObj = runCatching { resources.getXObject(name) }.getOrNull()
                    if (xObj is PDImageXObject) {
                        counter++
                        val suffix = xObj.suffix?.lowercase().orEmpty()
                        if (suffix == "jpg" || suffix == "jpeg") {
                            val outFile = File(imgDir, "image_${counter}_p${pageIdx + 1}.jpg")
                            xObj.createInputStream().use { stream ->
                                outFile.outputStream().use { out -> stream.copyTo(out) }
                            }
                            extracted += outFile
                        } else {
                            val bitmap = runCatching { xObj.image }.getOrNull()
                            if (bitmap != null) {
                                val outFile = File(imgDir, "image_${counter}_p${pageIdx + 1}.png")
                                outFile.outputStream().use { out ->
                                    bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out)
                                }
                                bitmap.recycle()
                                extracted += outFile
                            }
                        }
                    }
                }
                onProgress(((pageIdx + 1).toFloat() / total.toFloat()) * 0.85f)
            }
        }

        if (extracted.isEmpty()) {
            onProgress(1f)
            return ExtractImagesResult(0, outputZip, "application/zip")
        }
        if (extracted.size == 1) {
            val single = extracted.first()
            val mime = if (single.extension.equals("jpg", true)) "image/jpeg" else "image/png"
            onProgress(1f)
            return ExtractImagesResult(1, single, mime)
        }
        zipFiles(extracted, outputZip)
        onProgress(1f)
        return ExtractImagesResult(extracted.size, outputZip, "application/zip")
    }

    /**
     * Extracts text page-by-page for offline in-app PDF Reader search.
     * Supports cooperative cancellation and classifies encrypted/corrupted/empty PDFs.
     */
    suspend fun extractPagesText(
        input: File,
        password: String = "",
        onProgress: (Float) -> Unit = {}
    ): List<String> {
        if (!input.isFile || input.length() == 0L) {
            throw PdfDocumentError(PdfErrorKind.CORRUPTED, "File is empty or unreadable")
        }
        return try {
            PDDocument.load(input, password, tempMemory()).use { doc ->
                val total = doc.numberOfPages
                if (total <= 0) {
                    throw PdfDocumentError(PdfErrorKind.EMPTY, "PDF contains no pages")
                }
                val stripper = PDFTextStripper()
                val result = ArrayList<String>(total)
                for (pageNum in 1..total) {
                    currentCoroutineContext().ensureActive()
                    stripper.startPage = pageNum
                    stripper.endPage = pageNum
                    val text = runCatching { stripper.getText(doc) }.getOrDefault("")
                    result += text
                    onProgress(pageNum.toFloat() / total.toFloat())
                }
                result
            }
        } catch (e: PdfDocumentError) {
            throw e
        } catch (e: InvalidPasswordException) {
            throw PdfDocumentError(PdfErrorKind.ENCRYPTED, "PDF is password-protected", e)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (t: Throwable) {
            throw PdfDocumentError(PdfErrorKind.CORRUPTED, "PDF is corrupted or unsupported", t)
        }
    }

    /**
     * Normalizes English (case-insensitive) and Arabic text (strips optional Tashkeel diacritics
     * and normalizes Alef / Alef Maksura / Teh Marbuta forms) for natural offline search.
     */
    fun normalizeForSearch(input: String): String {
        val sb = StringBuilder(input.length)
        for (ch in input) {
            when (ch) {
                in '\u064B'..'\u065F', '\u0670', '\u0640' -> continue // Tashkeel & Tatweel
                '\u0622', '\u0623', '\u0625' -> sb.append('\u0627') // آ أ إ -> ا
                '\u0649' -> sb.append('\u064A') // ى -> ي
                '\u0629' -> sb.append('\u0647') // ة -> ه
                else -> sb.append(ch.lowercaseChar())
            }
        }
        return sb.toString().lowercase(Locale.ROOT)
    }

    fun searchPagesText(pagesText: List<String>, query: String): List<PdfSearchMatch> {
        val needle = normalizeForSearch(query.trim())
        if (needle.isEmpty()) return emptyList()

        val matches = mutableListOf<PdfSearchMatch>()
        pagesText.forEachIndexed { pageIdx, rawText ->
            if (rawText.isBlank()) return@forEachIndexed
            val normalized = normalizeForSearch(rawText)
            var count = 0
            var searchFrom = 0
            var firstHit = -1
            while (true) {
                val found = normalized.indexOf(needle, startIndex = searchFrom)
                if (found < 0) break
                if (firstHit < 0) firstHit = found
                count++
                searchFrom = found + needle.length
            }
            if (count > 0) {
                val compact = rawText.replace(Regex("\\s+"), " ").trim()
                val snippetStart = (firstHit - 24).coerceIn(0, compact.length)
                val snippetEnd = (firstHit + needle.length + 48).coerceIn(snippetStart, compact.length)
                val snippet = compact.substring(snippetStart, snippetEnd).trim()
                matches += PdfSearchMatch(
                    pageIndex = pageIdx,
                    matchCount = count,
                    snippet = snippet
                )
            }
        }
        return matches
    }

    fun friendlyErrorMessage(context: android.content.Context, throwable: Throwable): String {
        val err = (throwable as? PdfDocumentError)
            ?: (throwable.cause as? PdfDocumentError)
        return when {
            err?.kind == PdfErrorKind.ENCRYPTED || throwable is InvalidPasswordException ->
                context.getString(com.pdflab.app.R.string.pdf_error_encrypted)

            err?.kind == PdfErrorKind.EMPTY ->
                context.getString(com.pdflab.app.R.string.pdf_error_empty)

            err?.kind == PdfErrorKind.CORRUPTED ->
                context.getString(com.pdflab.app.R.string.pdf_error_corrupted)

            else -> throwable.message?.takeIf { it.isNotBlank() }
                ?: context.getString(com.pdflab.app.R.string.error_generic)
        }
    }

    internal suspend fun zipFiles(files: List<File>, outputZip: File) {
        ZipOutputStream(BufferedOutputStream(FileOutputStream(outputZip))).use { zos ->
            val buffer = ByteArray(64 * 1024)
            for (file in files) {
                currentCoroutineContext().ensureActive()
                zos.putNextEntry(ZipEntry(file.name))
                file.inputStream().use { input ->
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        zos.write(buffer, 0, read)
                    }
                }
                zos.closeEntry()
            }
        }
    }
}
