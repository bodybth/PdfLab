package com.pdflab.app.engine.pdf

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfRenderer
import android.os.Build
import android.os.ParcelFileDescriptor
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.exifinterface.media.ExifInterface
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import com.tom_roush.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class PdfCompressionPreset(
    val maxImageDimension: Int,
    val jpegQuality: Float
) {
    HIGH_COMPRESSION(maxImageDimension = 1000, jpegQuality = 0.55f),
    BALANCED(maxImageDimension = 1500, jpegQuality = 0.72f),
    LIGHT(maxImageDimension = 2200, jpegQuality = 0.85f)
}

data class PdfCompressionResult(
    val originalBytes: Long,
    val compressedBytes: Long,
    val reencodedImages: Int
)

enum class WatermarkPosition {
    CENTER,
    TILED,
    BOTTOM_END
}

data class WatermarkOptions(
    val text: String = "",
    val imageFile: File? = null,
    val opacity: Float = 0.28f,
    val rotationDegrees: Float = -35f,
    val fontSizeSp: Float = 44f,
    val position: WatermarkPosition = WatermarkPosition.CENTER
)

data class SignPlacementOptions(
    val pageIndex: Int = 0,
    val xFraction: Float = 0.55f,
    val yFraction: Float = 0.14f,
    val widthFraction: Float = 0.32f
)

enum class PdfPageSize {
    A4,
    LETTER,
    FIT_IMAGE
}

data class ImagesToPdfOptions(
    val pageSize: PdfPageSize = PdfPageSize.A4,
    val marginPt: Float = 24f,
    val jpegQuality: Float = 0.88f
)

enum class PdfImageFormat(val extension: String, val mimeType: String) {
    PNG("png", "image/png"),
    JPEG("jpg", "image/jpeg"),
    WEBP("webp", "image/webp")
}

data class PdfToImagesOptions(
    val format: PdfImageFormat = PdfImageFormat.PNG,
    val dpi: Int = 150,
    val pageRangeSpec: String = "",
    val quality: Int = 90
)

data class PdfToImagesResult(
    val renderedCount: Int,
    val outputFile: File,
    val mimeType: String
)

object PdfVisualEngine {

    private fun tempMemory(): MemoryUsageSetting = MemoryUsageSetting.setupTempFileOnly()

    suspend fun compress(
        input: File,
        preset: PdfCompressionPreset,
        output: File,
        onProgress: (Float) -> Unit = {}
    ): PdfCompressionResult {
        val originalBytes = input.length()
        var reencoded = 0

        PDDocument.load(input, tempMemory()).use { doc ->
            // Strip bulky optional metadata
            doc.documentCatalog.metadata = null
            val totalPages = doc.numberOfPages.coerceAtLeast(1)

            for (pageIndex in 0 until doc.numberOfPages) {
                currentCoroutineContext().ensureActive()
                val resources = doc.getPage(pageIndex).resources ?: continue
                val names = resources.xObjectNames.toList()
                for (name: COSName in names) {
                    currentCoroutineContext().ensureActive()
                    val xObj = runCatching { resources.getXObject(name) }.getOrNull()
                    if (xObj is PDImageXObject && !xObj.isStencil) {
                        val decoded = runCatching { xObj.image }.getOrNull() ?: continue
                        val scaled = downscaleIfNeeded(decoded, preset.maxImageDimension)
                        if (scaled !== decoded) decoded.recycle()

                        // Flatten alpha over white before JPEG encoding
                        val opaque = if (scaled.hasAlpha()) {
                            flattenOnWhite(scaled).also { scaled.recycle() }
                        } else {
                            scaled
                        }

                        val replacement = JPEGFactory.createFromImage(doc, opaque, preset.jpegQuality)
                        opaque.recycle()
                        val oldLen = xObj.cosObject.length
                        val newLen = replacement.cosObject.length
                        if (oldLen <= 0L || newLen < oldLen) {
                            resources.put(name, replacement)
                            reencoded++
                        }
                    }
                }
                onProgress(((pageIndex + 1).toFloat() / totalPages.toFloat()) * 0.9f)
            }
            doc.save(output)
        }
        onProgress(1f)
        return PdfCompressionResult(
            originalBytes = originalBytes,
            compressedBytes = output.length(),
            reencodedImages = reencoded
        )
    }

    suspend fun watermark(
        input: File,
        options: WatermarkOptions,
        typeface: Typeface? = null,
        output: File,
        onProgress: (Float) -> Unit = {}
    ): Int {
        require(options.text.isNotBlank() || options.imageFile != null) {
            "Enter watermark text or select an image"
        }

        val stampBitmap = if (options.imageFile != null) {
            decodeExifBitmap(options.imageFile, maxDimension = 1200)
        } else {
            renderUnicodeTextBitmap(
                text = options.text,
                fontSizePx = options.fontSizeSp * 2.2f,
                typeface = typeface
            )
        }

        try {
            PDDocument.load(input, tempMemory()).use { doc ->
                val xObject = LosslessFactory.createFromImage(doc, stampBitmap)
                val total = doc.numberOfPages.coerceAtLeast(1)
                val gs = PDExtendedGraphicsState().apply {
                    nonStrokingAlphaConstant = options.opacity.coerceIn(0.05f, 1f)
                }

                for (i in 0 until doc.numberOfPages) {
                    currentCoroutineContext().ensureActive()
                    val page = doc.getPage(i)
                    val box = page.cropBox ?: page.mediaBox
                    val targetW = box.width * if (options.position == WatermarkPosition.TILED) 0.34f else 0.55f
                    val aspect = stampBitmap.height.toFloat() / stampBitmap.width.coerceAtLeast(1).toFloat()
                    val targetH = targetW * aspect

                    PDPageContentStream(
                        doc,
                        page,
                        PDPageContentStream.AppendMode.APPEND,
                        true,
                        true
                    ).use { cs ->
                        cs.saveGraphicsState()
                        cs.setGraphicsStateParameters(gs)
                        when (options.position) {
                            WatermarkPosition.CENTER -> {
                                drawRotatedXObject(
                                    cs, xObject,
                                    centerX = box.lowerLeftX + box.width / 2f,
                                    centerY = box.lowerLeftY + box.height / 2f,
                                    width = targetW,
                                    height = targetH,
                                    angleDegrees = options.rotationDegrees
                                )
                            }

                            WatermarkPosition.BOTTOM_END -> {
                                drawRotatedXObject(
                                    cs, xObject,
                                    centerX = box.upperRightX - targetW * 0.55f - 20f,
                                    centerY = box.lowerLeftY + targetH * 0.55f + 20f,
                                    width = targetW * 0.7f,
                                    height = targetH * 0.7f,
                                    angleDegrees = 0f
                                )
                            }

                            WatermarkPosition.TILED -> {
                                val cols = 2
                                val rows = 3
                                for (r in 0 until rows) {
                                    for (c in 0 until cols) {
                                        val cx = box.lowerLeftX + box.width * ((c + 0.5f) / cols)
                                        val cy = box.lowerLeftY + box.height * ((r + 0.5f) / rows)
                                        drawRotatedXObject(
                                            cs, xObject, cx, cy, targetW, targetH, options.rotationDegrees
                                        )
                                    }
                                }
                            }
                        }
                        cs.restoreGraphicsState()
                    }
                    onProgress((i + 1).toFloat() / total.toFloat())
                }
                doc.save(output)
                return doc.numberOfPages
            }
        } finally {
            stampBitmap.recycle()
        }
    }

    suspend fun signPdf(
        input: File,
        signatureBitmap: Bitmap,
        options: SignPlacementOptions,
        output: File,
        onProgress: (Float) -> Unit = {}
    ) {
        currentCoroutineContext().ensureActive()
        onProgress(0.2f)
        PDDocument.load(input, tempMemory()).use { doc ->
            require(options.pageIndex in 0 until doc.numberOfPages) {
                "Selected page is out of range"
            }
            val page = doc.getPage(options.pageIndex)
            val box = page.cropBox ?: page.mediaBox
            val xObj = LosslessFactory.createFromImage(doc, signatureBitmap)
            val drawW = box.width * options.widthFraction.coerceIn(0.1f, 0.85f)
            val aspect = signatureBitmap.height.toFloat() / signatureBitmap.width.coerceAtLeast(1).toFloat()
            val drawH = drawW * aspect
            val x = (box.lowerLeftX + box.width * options.xFraction)
                .coerceIn(box.lowerLeftX, (box.upperRightX - drawW).coerceAtLeast(box.lowerLeftX))
            val y = (box.lowerLeftY + box.height * options.yFraction)
                .coerceIn(box.lowerLeftY, (box.upperRightY - drawH).coerceAtLeast(box.lowerLeftY))

            currentCoroutineContext().ensureActive()
            onProgress(0.6f)
            PDPageContentStream(
                doc,
                page,
                PDPageContentStream.AppendMode.APPEND,
                true,
                true
            ).use { cs ->
                cs.drawImage(xObj, x, y, drawW, drawH)
            }
            doc.save(output)
        }
        onProgress(1f)
    }

    suspend fun imagesToPdf(
        images: List<File>,
        options: ImagesToPdfOptions,
        output: File,
        onProgress: (Float) -> Unit = {}
    ): Int {
        require(images.isNotEmpty()) { "Select at least one image" }
        PDDocument(tempMemory()).use { doc ->
            images.forEachIndexed { idx, imgFile ->
                currentCoroutineContext().ensureActive()
                val raw = decodeExifBitmap(imgFile, maxDimension = 2480)
                val bitmap = if (raw.hasAlpha()) flattenOnWhite(raw).also { raw.recycle() } else raw

                try {
                    val pageRect = when (options.pageSize) {
                        PdfPageSize.A4 -> PDRectangle.A4
                        PdfPageSize.LETTER -> PDRectangle.LETTER
                        PdfPageSize.FIT_IMAGE -> PDRectangle(bitmap.width.toFloat(), bitmap.height.toFloat())
                    }
                    val page = PDPage(pageRect)
                    doc.addPage(page)

                    val xObj = JPEGFactory.createFromImage(doc, bitmap, options.jpegQuality)
                    val margin = if (options.pageSize == PdfPageSize.FIT_IMAGE) 0f else options.marginPt
                    val availW = (pageRect.width - 2f * margin).coerceAtLeast(1f)
                    val availH = (pageRect.height - 2f * margin).coerceAtLeast(1f)
                    val scale = min(availW / bitmap.width.toFloat(), availH / bitmap.height.toFloat())
                    val drawW = bitmap.width * scale
                    val drawH = bitmap.height * scale
                    val x = (pageRect.width - drawW) / 2f
                    val y = (pageRect.height - drawH) / 2f

                    PDPageContentStream(doc, page).use { cs ->
                        cs.drawImage(xObj, x, y, drawW, drawH)
                    }
                } finally {
                    bitmap.recycle()
                }
                onProgress((idx + 1).toFloat() / images.size.toFloat())
            }
            doc.save(output)
        }
        return images.size
    }

    suspend fun pdfToImages(
        input: File,
        options: PdfToImagesOptions,
        workDir: File,
        outputZip: File,
        onProgress: (Float) -> Unit = {}
    ): PdfToImagesResult {
        val outDir = File(workDir, "pdf_pages").apply { mkdirs() }
        val renderedFiles = mutableListOf<File>()
        val dpiClamped = options.dpi.coerceIn(72, 300)

        var usedPlatformRenderer = false
        runCatching {
            ParcelFileDescriptor.open(input, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    val total = renderer.pageCount
                    if (total > 0) {
                        usedPlatformRenderer = true
                        val pageIndices = PdfCoreEngine.parsePageRanges(options.pageRangeSpec, total)
                        val scale = dpiClamped / 72f

                        pageIndices.forEachIndexed { idx, pageIdx ->
                            currentCoroutineContext().ensureActive()
                            renderer.openPage(pageIdx).use { page ->
                                val width = (page.width * scale).roundToInt().coerceIn(1, 4096)
                                val height = (page.height * scale).roundToInt().coerceIn(1, 4096)
                                val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                                try {
                                    bitmap.eraseColor(Color.WHITE)
                                    page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                    val file = File(outDir, "page_${pageIdx + 1}.${options.format.extension}")
                                    file.outputStream().use { out ->
                                        bitmap.compress(compressFormatFor(options.format), options.quality, out)
                                    }
                                    renderedFiles += file
                                } finally {
                                    bitmap.recycle()
                                }
                            }
                            onProgress(((idx + 1).toFloat() / pageIndices.size.toFloat()) * 0.85f)
                        }
                    }
                }
            }
        }

        if (!usedPlatformRenderer) {
            PDDocument.load(input, tempMemory()).use { doc ->
                val pageIndices = PdfCoreEngine.parsePageRanges(options.pageRangeSpec, doc.numberOfPages)
                val pdfBoxRenderer = com.tom_roush.pdfbox.rendering.PDFRenderer(doc)
                pageIndices.forEachIndexed { idx, pageIdx ->
                    currentCoroutineContext().ensureActive()
                    val bitmap = pdfBoxRenderer.renderImageWithDPI(pageIdx, dpiClamped.toFloat())
                    try {
                        val file = File(outDir, "page_${pageIdx + 1}.${options.format.extension}")
                        file.outputStream().use { out ->
                            bitmap.compress(compressFormatFor(options.format), options.quality, out)
                        }
                        renderedFiles += file
                    } finally {
                        bitmap.recycle()
                    }
                    onProgress(((idx + 1).toFloat() / pageIndices.size.toFloat()) * 0.85f)
                }
            }
        }

        if (renderedFiles.size == 1) {
            onProgress(1f)
            return PdfToImagesResult(1, renderedFiles.first(), options.format.mimeType)
        }
        PdfCoreEngine.zipFiles(renderedFiles, outputZip)
        onProgress(1f)
        return PdfToImagesResult(renderedFiles.size, outputZip, "application/zip")
    }

    fun renderThumbnails(input: File, maxThumbWidth: Int = 220, maxPages: Int = 60): List<Bitmap> {
        val thumbs = mutableListOf<Bitmap>()
        ParcelFileDescriptor.open(input, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
            PdfRenderer(pfd).use { renderer ->
                val limit = min(renderer.pageCount, maxPages)
                for (i in 0 until limit) {
                    renderer.openPage(i).use { page ->
                        val ratio = maxThumbWidth.toFloat() / page.width.coerceAtLeast(1).toFloat()
                        val w = maxThumbWidth
                        val h = (page.height * ratio).roundToInt().coerceAtLeast(1)
                        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                        bmp.eraseColor(Color.WHITE)
                        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        thumbs += bmp
                    }
                }
            }
        }
        return thumbs
    }

    fun renderSinglePage(input: File, pageIndex: Int, maxWidth: Int = 720): Bitmap {
        ParcelFileDescriptor.open(input, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
            PdfRenderer(pfd).use { renderer ->
                val clamped = pageIndex.coerceIn(0, (renderer.pageCount - 1).coerceAtLeast(0))
                renderer.openPage(clamped).use { page ->
                    val ratio = maxWidth.toFloat() / page.width.coerceAtLeast(1).toFloat()
                    val w = maxWidth
                    val h = (page.height * ratio).roundToInt().coerceAtLeast(1)
                    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                    bmp.eraseColor(Color.WHITE)
                    page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    return bmp
                }
            }
        }
    }

    fun decodeExifBitmap(
        file: File,
        maxDimension: Int = 2480,
        preferRgb565: Boolean = false
    ): Bitmap {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        val longest = max(bounds.outWidth, bounds.outHeight).coerceAtLeast(1)
        var sample = 1
        while (longest / (sample * 2) >= maxDimension) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = if (preferRgb565) Bitmap.Config.RGB_565 else Bitmap.Config.ARGB_8888
        }
        val decoded = BitmapFactory.decodeFile(file.absolutePath, opts)
            ?: error("Unable to decode image: ${file.name}")

        val orientation = runCatching {
            ExifInterface(file.absolutePath).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            else -> return decoded
        }
        val rotated = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
        if (rotated !== decoded) decoded.recycle()
        return rotated
    }

    private fun drawRotatedXObject(
        cs: PDPageContentStream,
        xObj: PDImageXObject,
        centerX: Float,
        centerY: Float,
        width: Float,
        height: Float,
        angleDegrees: Float
    ) {
        val rad = Math.toRadians(angleDegrees.toDouble())
        val m = com.tom_roush.pdfbox.util.Matrix.getTranslateInstance(centerX, centerY)
        m.concatenate(com.tom_roush.pdfbox.util.Matrix.getRotateInstance(rad, 0f, 0f))
        m.concatenate(com.tom_roush.pdfbox.util.Matrix.getTranslateInstance(-width / 2f, -height / 2f))
        cs.saveGraphicsState()
        cs.transform(m)
        cs.drawImage(xObj, 0f, 0f, width, height)
        cs.restoreGraphicsState()
    }

    private fun renderUnicodeTextBitmap(
        text: String,
        fontSizePx: Float,
        typeface: Typeface?
    ): Bitmap {
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(60, 74, 67)
            textSize = fontSizePx.coerceIn(28f, 180f)
            if (typeface != null) this.typeface = typeface
        }
        val maxLineW = text.lines().maxOfOrNull { paint.measureText(it) }?.coerceAtLeast(64f) ?: 200f
        val pad = 32
        val targetW = (maxLineW.roundToInt() + pad * 2).coerceIn(128, 2000)
        val layout = StaticLayout.Builder
            .obtain(text, 0, text.length, paint, targetW - pad * 2)
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setIncludePad(true)
            .build()
        val targetH = (layout.height + pad * 2).coerceIn(64, 1400)
        val bmp = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.translate(pad.toFloat(), pad.toFloat())
        layout.draw(canvas)
        return bmp
    }

    private fun downscaleIfNeeded(bitmap: Bitmap, maxDim: Int): Bitmap {
        val longest = max(bitmap.width, bitmap.height)
        if (longest <= maxDim) return bitmap
        val scale = maxDim.toFloat() / longest.toFloat()
        val w = (bitmap.width * scale).roundToInt().coerceAtLeast(1)
        val h = (bitmap.height * scale).roundToInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bitmap, w, h, true)
    }

    private fun flattenOnWhite(src: Bitmap): Bitmap {
        val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(Color.WHITE)
        canvas.drawBitmap(src, 0f, 0f, null)
        return out
    }

    @Suppress("DEPRECATION")
    private fun compressFormatFor(format: PdfImageFormat): Bitmap.CompressFormat {
        return when (format) {
            PdfImageFormat.PNG -> Bitmap.CompressFormat.PNG
            PdfImageFormat.JPEG -> Bitmap.CompressFormat.JPEG
            PdfImageFormat.WEBP -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                Bitmap.CompressFormat.WEBP_LOSSY
            } else {
                Bitmap.CompressFormat.WEBP
            }
        }
    }
}

/**
 * Bounded LruCache + reusable PdfRenderer session pool for smooth async thumbnail and reader
 * page rendering across 50+ page PDFs and inserted images without OOM on 4GB RAM devices.
 */
class PdfThumbnailCache(
    maxMemoryBytes: Int = ((Runtime.getRuntime().maxMemory() / 10L)
        .coerceIn(6L * 1024 * 1024, 20L * 1024 * 1024)).toInt()
) : AutoCloseable {

    private class RendererSession(
        val pfd: ParcelFileDescriptor,
        val renderer: PdfRenderer
    ) : AutoCloseable {
        override fun close() {
            runCatching { renderer.close() }
            runCatching { pfd.close() }
        }
    }

    private val mutex = kotlinx.coroutines.sync.Mutex()
    private val sessions = LinkedHashMap<String, RendererSession>()
    private var scratchArgbBitmap: Bitmap? = null

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private val serialDecodeDispatcher = kotlinx.coroutines.Dispatchers.IO.limitedParallelism(1)

    @Volatile
    private var closed = false

    private val cache = object : android.util.LruCache<String, Bitmap>(maxMemoryBytes / 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int {
            return (value.allocationByteCount / 1024).coerceAtLeast(1)
        }
    }

    private fun normalizeRotation(degrees: Int): Int = ((degrees % 360) + 360) % 360

    fun cacheKey(
        file: File,
        pageIndex: Int,
        targetWidth: Int,
        rotationDegrees: Int = 0
    ): String = "${file.absolutePath}#$pageIndex@$targetWidth#r${normalizeRotation(rotationDegrees)}"

    fun getCached(
        file: File,
        pageIndex: Int,
        targetWidth: Int = 280,
        rotationDegrees: Int = 0
    ): Bitmap? {
        if (closed) return null
        val bmp = cache.get(cacheKey(file, pageIndex, targetWidth, rotationDegrees))
        return if (bmp != null && !bmp.isRecycled) bmp else null
    }

    suspend fun loadThumbnail(
        file: File,
        pageIndex: Int,
        isImage: Boolean,
        targetWidth: Int = 280,
        preferRgb565: Boolean = false,
        throttled: Boolean = false,
        rotationDegrees: Int = 0
    ): Bitmap? {
        if (closed || !file.isFile) return null
        val clampedWidth = targetWidth.coerceIn(64, MAX_RENDER_WIDTH)
        val normRot = normalizeRotation(rotationDegrees)
        val key = cacheKey(file, pageIndex, clampedWidth, normRot)
        getCached(file, pageIndex, clampedWidth, normRot)?.let { return it }

        val dispatcher = if (throttled) serialDecodeDispatcher else kotlinx.coroutines.Dispatchers.IO
        return kotlinx.coroutines.withContext(dispatcher) {
            currentCoroutineContext().ensureActive()
            getCached(file, pageIndex, clampedWidth, normRot)?.let { return@withContext it }

            val baseKey = cacheKey(file, pageIndex, clampedWidth, 0)
            val baseBitmap: Bitmap? = getCached(file, pageIndex, clampedWidth, 0) ?: run {
                val rendered: Bitmap? = if (isImage) {
                    runCatching {
                        PdfVisualEngine.decodeExifBitmap(
                            file = file,
                            maxDimension = (clampedWidth * 2).coerceAtMost(MAX_RENDER_HEIGHT),
                            preferRgb565 = preferRgb565
                        )
                    }.getOrNull()
                } else {
                    renderPdfPageLocked(file, pageIndex, clampedWidth, preferRgb565)
                }
                if (rendered != null && !closed) {
                    cache.put(baseKey, rendered)
                }
                rendered
            }

            if (throttled) {
                kotlinx.coroutines.yield()
            }
            currentCoroutineContext().ensureActive()
            if (baseBitmap == null || baseBitmap.isRecycled || closed) {
                return@withContext null
            }

            if (normRot == 0) {
                return@withContext baseBitmap
            }

            val rotated = runCatching {
                val matrix = Matrix().apply { postRotate(normRot.toFloat()) }
                Bitmap.createBitmap(baseBitmap, 0, 0, baseBitmap.width, baseBitmap.height, matrix, true)
            }.getOrNull()
            if (rotated != null && !closed) {
                cache.put(key, rotated)
                rotated
            } else {
                null
            }
        }
    }

    private suspend fun renderPdfPageLocked(
        file: File,
        pageIndex: Int,
        targetWidth: Int,
        preferRgb565: Boolean
    ): Bitmap? {
        mutex.lock()
        try {
            if (closed) return null
            currentCoroutineContext().ensureActive()
            val path = file.absolutePath
            val session = sessions.getOrPut(path) {
                val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
                try {
                    RendererSession(pfd, PdfRenderer(pfd))
                } catch (t: Throwable) {
                    runCatching { pfd.close() }
                    throw t
                }
            }
            val count = session.renderer.pageCount
            if (count > 0 && pageIndex in 0 until count) {
                session.renderer.openPage(pageIndex).use { page ->
                    val (w, h) = computeSafeDimensions(
                        pageWidth = page.width,
                        pageHeight = page.height,
                        requestedWidth = targetWidth
                    )
                    if (preferRgb565) {
                        // Android PdfRenderer requires ARGB_8888; render into a single pooled scratch
                        // buffer and copy out a compact RGB_565 bitmap (half RAM, zero GC spikes).
                        val scratch = obtainScratchArgb(w, h)
                        scratch.eraseColor(Color.WHITE)
                        page.render(scratch, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        return scratch.copy(Bitmap.Config.RGB_565, false)
                    } else {
                        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                        bmp.eraseColor(Color.WHITE)
                        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        return bmp
                    }
                }
            }
        } catch (_: Throwable) {
            // Fall through to PDFBox fallback below (e.g. under Robolectric)
        } finally {
            mutex.unlock()
        }

        // PDFBox fallback when platform PdfRenderer is unavailable
        return runCatching {
            PDDocument.load(file, MemoryUsageSetting.setupTempFileOnly()).use { doc ->
                if (pageIndex !in 0 until doc.numberOfPages) return@use null
                val box = doc.getPage(pageIndex).cropBox ?: doc.getPage(pageIndex).mediaBox
                val (w, _) = computeSafeDimensions(
                    pageWidth = box.width.roundToInt().coerceAtLeast(1),
                    pageHeight = box.height.roundToInt().coerceAtLeast(1),
                    requestedWidth = targetWidth
                )
                val dpi = ((w.toFloat() / box.width.coerceAtLeast(1f)) * 72f).coerceIn(36f, 160f)
                val rendered = com.tom_roush.pdfbox.rendering.PDFRenderer(doc).renderImageWithDPI(pageIndex, dpi)
                if (preferRgb565 && rendered.config != Bitmap.Config.RGB_565) {
                    val compact = rendered.copy(Bitmap.Config.RGB_565, false)
                    if (compact != null) {
                        rendered.recycle()
                        compact
                    } else {
                        rendered
                    }
                } else {
                    rendered
                }
            }
        }.getOrNull()
    }

    private fun obtainScratchArgb(w: Int, h: Int): Bitmap {
        val current = scratchArgbBitmap
        if (current != null && !current.isRecycled && current.width == w && current.height == h) {
            return current
        }
        current?.recycle()
        return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also {
            scratchArgbBitmap = it
        }
    }

    override fun close() {
        closed = true
        cache.evictAll()
        scratchArgbBitmap?.recycle()
        scratchArgbBitmap = null
        sessions.values.forEach { it.close() }
        sessions.clear()
    }

    companion object {
        const val MAX_RENDER_WIDTH = 1440
        const val MAX_RENDER_HEIGHT = 2160
        const val MAX_BITMAP_PIXELS = 2_600_000L

        /**
         * Computes OOM-safe bitmap dimensions preserving page aspect ratio while enforcing
         * both max dimension limits and a strict total-pixel cap (~10 MB ARGB_8888 max).
         */
        fun computeSafeDimensions(
            pageWidth: Int,
            pageHeight: Int,
            requestedWidth: Int
        ): Pair<Int, Int> {
            val pw = pageWidth.coerceAtLeast(1).toFloat()
            val ph = pageHeight.coerceAtLeast(1).toFloat()
            val ratio = ph / pw
            var w = requestedWidth.coerceIn(64, MAX_RENDER_WIDTH).toFloat()
            var h = w * ratio
            if (h > MAX_RENDER_HEIGHT) {
                val s = MAX_RENDER_HEIGHT / h
                w *= s
                h *= s
            }
            val pixels = w * h
            if (pixels > MAX_BITMAP_PIXELS) {
                val s = kotlin.math.sqrt(MAX_BITMAP_PIXELS.toFloat() / pixels)
                w *= s
                h *= s
            }
            return w.roundToInt().coerceAtLeast(64) to h.roundToInt().coerceAtLeast(64)
        }
    }
}
