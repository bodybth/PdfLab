package com.pdflab.app.engine.pdf

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDDocumentInformation
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.encryption.AccessPermission
import com.tom_roush.pdfbox.pdmodel.encryption.StandardProtectionPolicy
import com.tom_roush.pdfbox.pdmodel.font.PDFont
import com.tom_roush.pdfbox.pdmodel.font.PDType0Font
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.graphics.blend.BlendMode
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import com.tom_roush.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState
import com.tom_roush.pdfbox.util.Matrix
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.io.InputStream
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class PdfEditExportResult(
    val pageCount: Int,
    val outputBytes: Long,
    val reencodedImages: Int,
    val encrypted: Boolean
)

/**
 * Single-pass atomic PDF export engine for Phase 7 Unified "Edit PDF" Studio.
 *
 * Applies page reordering/rotation/insertion, per-page annotations (pen, highlighter,
 * Arabic/English BiDi text boxes, signatures, bilingual stamps, opaque redactions),
 * document watermark, page numbers, PDF metadata, optional image compression, and
 * optional AES-256 password protection in one clean pipeline with guaranteed temporary
 * cleanup on completion, failure, or cancellation.
 */
object PdfEditEngine {

    private fun tempMemory(): MemoryUsageSetting = MemoryUsageSetting.setupTempFileOnly()

    /**
     * Reads existing document metadata (`Title`, `Author`, `Subject`, `Keywords`) from a PDF.
     */
    fun readMetadata(pdfFile: File, password: String = ""): EditMetadataConfig {
        if (!pdfFile.isFile || pdfFile.length() == 0L) return EditMetadataConfig()
        return runCatching {
            PDDocument.load(pdfFile, password, tempMemory()).use { doc ->
                val info = doc.documentInformation
                EditMetadataConfig(
                    title = info?.title.orEmpty(),
                    author = info?.author.orEmpty(),
                    subject = info?.subject.orEmpty(),
                    keywords = info?.keywords.orEmpty()
                )
            }
        }.getOrDefault(EditMetadataConfig())
    }

    /**
     * Executes all accumulated session edits atomically into [output].
     * Any temporary files inside [workDir] are cleaned up in a `finally` block (including on cancel).
     */
    suspend fun exportEditedPdf(
        session: PdfEditSessionState,
        exportOptions: EditExportOptions,
        workDir: File,
        output: File,
        typeface: Typeface? = null,
        fontStreamProvider: (() -> InputStream)? = null,
        onProgress: (Float, String) -> Unit = { _, _ -> }
    ): PdfEditExportResult {
        require(session.pages.isNotEmpty()) { "Keep at least one page in the document" }
        if (exportOptions.protectWithPassword) {
            require(exportOptions.userPassword.isNotBlank()) { "Enter a password to protect the PDF" }
        }

        val scratchDir = File(workDir, "edit_export_scratch").apply { mkdirs() }
        val openSourceDocs = LinkedHashMap<String, PDDocument>()
        val overlayBitmapsToRecycle = mutableListOf<Bitmap>()
        var reencodedImages = 0

        try {
            PDDocument(tempMemory()).use { outDoc ->
                val totalPages = session.pages.size
                val originalImageNamesPerPage = ArrayList<Set<COSName>>(totalPages)

                // 1. Build final page sequence (reorder, rotate, duplicate, insert PDF / image)
                onProgress(0.04f, "Building page structure…")
                session.pages.forEachIndexed { idx, pageItem ->
                    currentCoroutineContext().ensureActive()
                    val page = if (pageItem.isImage) {
                        appendImagePage(outDoc, pageItem.sourceFile, pageItem.rotationDegrees)
                    } else {
                        val key = pageItem.sourceFilePath
                        val srcDoc = openSourceDocs.getOrPut(key) {
                            PDDocument.load(pageItem.sourceFile, tempMemory())
                        }
                        require(pageItem.sourcePageIndex in 0 until srcDoc.numberOfPages) {
                            "Invalid page index ${pageItem.sourcePageIndex}"
                        }
                        val imported = outDoc.importPage(srcDoc.getPage(pageItem.sourcePageIndex))
                        val nextRot = ((imported.rotation + pageItem.rotationDegrees) % 360 + 360) % 360
                        imported.rotation = nextRot
                        imported
                    }
                    // Snapshot pre-existing image XObject names so optional compression only targets
                    // source photos and leaves crisp lossless text/signature/stamp overlays untouched.
                    val existingNames = page.resources?.xObjectNames?.toSet().orEmpty()
                    originalImageNamesPerPage += existingNames
                    onProgress(0.04f + ((idx + 1).toFloat() / totalPages.toFloat()) * 0.26f, "Preparing page ${idx + 1}/$totalPages…")
                }

                // 2. Prepare shared watermark XObject & page-number font once
                val watermarkXObj: PDImageXObject? =
                    if (session.watermark.enabled && session.watermark.text.isNotBlank()) {
                        val wmBmp = renderUnicodeTextBitmap(
                            text = session.watermark.text,
                            fontSizePx = (session.watermark.fontSizeSp * 2.4f).coerceIn(32f, 200f),
                            colorArgb = session.watermark.colorArgb,
                            typeface = typeface,
                            alignCenter = true,
                            maxWidthPx = 1800
                        )
                        overlayBitmapsToRecycle += wmBmp
                        LosslessFactory.createFromImage(outDoc, wmBmp)
                    } else {
                        null
                    }

                val pageNumFont: PDFont? = if (session.pageNumbers.enabled) {
                    fontStreamProvider?.let { provider ->
                        runCatching {
                            provider().use { stream -> PDType0Font.load(outDoc, stream) }
                        }.getOrNull()
                    } ?: PDType1Font.HELVETICA
                } else {
                    null
                }

                // Cache loaded signature XObjects by file path to avoid re-embedding duplicates
                val signatureXObjCache = HashMap<String, PDImageXObject>()
                // Cache stamp XObjects by (preset, color)
                val stampXObjCache = HashMap<Pair<BilingualStampPreset, Int>, PDImageXObject>()

                // 3. Burn per-page annotations, watermark, and page numbers in visual page space
                session.pages.forEachIndexed { idx, pageItem ->
                    currentCoroutineContext().ensureActive()
                    val page = outDoc.getPage(idx)
                    val anns = session.annotationsForPage(pageItem.id)
                    val hasWm = watermarkXObj != null
                    val hasNum = session.pageNumbers.enabled && pageNumFont != null

                    if (anns.isNotEmpty() || hasWm || hasNum) {
                        val box = page.cropBox ?: page.mediaBox
                        val rot = ((page.rotation % 360) + 360) % 360
                        val visualInfo = computeVisualTransform(box, rot)
                        val visW = visualInfo.visualWidth
                        val visH = visualInfo.visualHeight

                        // Prepare XObjects for this page's annotations before opening ContentStream
                        val preparedAnns = anns.mapNotNull { ann ->
                            when (ann) {
                                is StrokeAnnotation, is RedactAnnotation -> ann to null
                                is TextAnnotation -> {
                                    if (ann.text.isBlank()) {
                                        null
                                    } else {
                                        val bmp = renderTextAnnotationBitmap(
                                            annotation = ann,
                                            pageVisualWidthPt = visW,
                                            typeface = typeface
                                        )
                                        overlayBitmapsToRecycle += bmp
                                        ann to LosslessFactory.createFromImage(outDoc, bmp)
                                    }
                                }

                                is ImageOverlayAnnotation -> {
                                    val imgFile = File(ann.imageFilePath)
                                    if (!imgFile.isFile) {
                                        null
                                    } else {
                                        val xObj = signatureXObjCache.getOrPut(ann.imageFilePath) {
                                            val bmp = PdfVisualEngine.decodeExifBitmap(imgFile, maxDimension = 1200)
                                            overlayBitmapsToRecycle += bmp
                                            LosslessFactory.createFromImage(outDoc, bmp)
                                        }
                                        ann to xObj
                                    }
                                }

                                is StampAnnotation -> {
                                    val cacheKey = ann.preset to ann.colorArgb
                                    val xObj = stampXObjCache.getOrPut(cacheKey) {
                                        val bmp = renderStampBitmap(
                                            preset = ann.preset,
                                            colorArgb = ann.colorArgb,
                                            typeface = typeface
                                        )
                                        overlayBitmapsToRecycle += bmp
                                        LosslessFactory.createFromImage(outDoc, bmp)
                                    }
                                    ann to xObj
                                }
                            }
                        }

                        PDPageContentStream(
                            outDoc,
                            page,
                            PDPageContentStream.AppendMode.APPEND,
                            true,
                            true
                        ).use { cs ->
                            cs.saveGraphicsState()
                            cs.transform(visualInfo.matrix)

                            // 3a. Per-page annotations in exact Z-order
                            for ((ann, xObj) in preparedAnns) {
                                when (ann) {
                                    is StrokeAnnotation -> drawStrokeAnnotation(cs, ann, visW, visH)
                                    is RedactAnnotation -> drawRedactAnnotation(cs, ann, visW, visH)
                                    is TextAnnotation -> if (xObj != null) {
                                        drawNormalizedImage(cs, xObj, ann.x, ann.y, ann.width, ann.height, visW, visH)
                                    }
                                    is ImageOverlayAnnotation -> if (xObj != null) {
                                        drawNormalizedImage(cs, xObj, ann.x, ann.y, ann.width, ann.height, visW, visH)
                                    }
                                    is StampAnnotation -> if (xObj != null) {
                                        drawNormalizedImage(cs, xObj, ann.x, ann.y, ann.width, ann.height, visW, visH)
                                    }
                                }
                            }

                            // 3b. Watermark
                            if (watermarkXObj != null) {
                                drawWatermarkOnVisualPage(
                                    cs = cs,
                                    xObj = watermarkXObj,
                                    config = session.watermark,
                                    visW = visW,
                                    visH = visH
                                )
                            }

                            // 3c. Page numbers
                            if (hasNum && pageNumFont != null) {
                                drawPageNumberOnVisualPage(
                                    cs = cs,
                                    font = pageNumFont,
                                    config = session.pageNumbers,
                                    pageIndex = idx,
                                    totalPages = totalPages,
                                    visW = visW,
                                    visH = visH
                                )
                            }

                            cs.restoreGraphicsState()
                        }
                    }

                    onProgress(
                        0.30f + ((idx + 1).toFloat() / totalPages.toFloat()) * 0.45f,
                        "Applying edits to page ${idx + 1}/$totalPages…"
                    )
                }

                // 4. Optional Compression (re-encodes original photo XObjects inside the same pass)
                val compressionPreset = exportOptions.compression.preset
                if (compressionPreset != null) {
                    onProgress(0.78f, "Optimizing images…")
                    reencodedImages = compressOriginalImagesInPlace(
                        doc = outDoc,
                        originalImageNamesPerPage = originalImageNamesPerPage,
                        preset = compressionPreset
                    ) { frac ->
                        onProgress(0.78f + frac * 0.12f, "Optimizing images…")
                    }
                }

                // 5. Write PDF Metadata
                currentCoroutineContext().ensureActive()
                onProgress(0.91f, "Writing PDF metadata…")
                applyMetadata(outDoc, session.metadata)

                // 6. Optional Password Protection (AES-256)
                val encrypted = exportOptions.protectWithPassword && exportOptions.userPassword.isNotBlank()
                if (encrypted) {
                    currentCoroutineContext().ensureActive()
                    onProgress(0.94f, "Encrypting PDF…")
                    val accessPermission = AccessPermission()
                    val policy = StandardProtectionPolicy(
                        exportOptions.userPassword,
                        exportOptions.userPassword,
                        accessPermission
                    ).apply {
                        encryptionKeyLength = 256
                        permissions = accessPermission
                    }
                    outDoc.protect(policy)
                }

                // 7. Save single final atomic output
                currentCoroutineContext().ensureActive()
                onProgress(0.97f, "Saving final PDF…")
                output.parentFile?.mkdirs()
                outDoc.save(output)
            }

            onProgress(1f, "Done")
            return PdfEditExportResult(
                pageCount = session.pages.size,
                outputBytes = output.length(),
                reencodedImages = reencodedImages,
                encrypted = exportOptions.protectWithPassword && exportOptions.userPassword.isNotBlank()
            )
        } catch (t: Throwable) {
            runCatching { output.delete() }
            throw t
        } finally {
            overlayBitmapsToRecycle.forEach { bmp ->
                if (!bmp.isRecycled) bmp.recycle()
            }
            openSourceDocs.values.forEach { doc ->
                runCatching { doc.close() }
            }
            runCatching { scratchDir.deleteRecursively() }
        }
    }

    // region Visual Coordinate Space & Drawing Helpers

    private data class VisualTransformInfo(
        val matrix: Matrix,
        val visualWidth: Float,
        val visualHeight: Float
    )

    private fun computeVisualTransform(box: PDRectangle, rotationDegrees: Int): VisualTransformInfo {
        val rot = ((rotationDegrees % 360) + 360) % 360
        return when (rot) {
            90 -> {
                val m = Matrix.getTranslateInstance(box.lowerLeftX, box.upperRightY)
                m.concatenate(Matrix.getRotateInstance(Math.toRadians(-90.0), 0f, 0f))
                VisualTransformInfo(m, visualWidth = box.height, visualHeight = box.width)
            }

            180 -> {
                val m = Matrix.getTranslateInstance(box.upperRightX, box.upperRightY)
                m.concatenate(Matrix.getRotateInstance(Math.toRadians(180.0), 0f, 0f))
                VisualTransformInfo(m, visualWidth = box.width, visualHeight = box.height)
            }

            270 -> {
                val m = Matrix.getTranslateInstance(box.upperRightX, box.lowerLeftY)
                m.concatenate(Matrix.getRotateInstance(Math.toRadians(90.0), 0f, 0f))
                VisualTransformInfo(m, visualWidth = box.height, visualHeight = box.width)
            }

            else -> {
                val m = Matrix.getTranslateInstance(box.lowerLeftX, box.lowerLeftY)
                VisualTransformInfo(m, visualWidth = box.width, visualHeight = box.height)
            }
        }
    }

    private fun drawStrokeAnnotation(
        cs: PDPageContentStream,
        stroke: StrokeAnnotation,
        visW: Float,
        visH: Float
    ) {
        if (stroke.points.isEmpty()) return
        val r = Color.red(stroke.colorArgb) / 255f
        val g = Color.green(stroke.colorArgb) / 255f
        val b = Color.blue(stroke.colorArgb) / 255f
        val lineWidthPt = (stroke.widthFraction * visW).coerceIn(1f, visW * 0.15f)

        cs.saveGraphicsState()
        val gs = PDExtendedGraphicsState().apply {
            strokingAlphaConstant = stroke.alpha.coerceIn(0.08f, 1f)
            if (stroke.isHighlighter) {
                blendMode = BlendMode.MULTIPLY
            }
        }
        cs.setGraphicsStateParameters(gs)
        cs.setStrokingColor(r, g, b)
        cs.setLineWidth(lineWidthPt)
        cs.setLineCapStyle(1) // Round cap
        cs.setLineJoinStyle(1) // Round join

        val first = stroke.points.first()
        val x0 = first.x.coerceIn(0f, 1f) * visW
        val y0 = (1f - first.y.coerceIn(0f, 1f)) * visH
        cs.moveTo(x0, y0)
        if (stroke.points.size == 1) {
            cs.lineTo(x0 + 0.4f, y0)
        } else {
            for (i in 1 until stroke.points.size) {
                val pt = stroke.points[i]
                cs.lineTo(pt.x.coerceIn(0f, 1f) * visW, (1f - pt.y.coerceIn(0f, 1f)) * visH)
            }
        }
        cs.stroke()
        cs.restoreGraphicsState()
    }

    private fun drawRedactAnnotation(
        cs: PDPageContentStream,
        redact: RedactAnnotation,
        visW: Float,
        visH: Float
    ) {
        val left = redact.x.coerceIn(0f, 1f) * visW
        val w = (redact.width.coerceIn(0.01f, 1f) * visW).coerceAtMost(visW - left)
        val top = (1f - redact.y.coerceIn(0f, 1f)) * visH
        val h = (redact.height.coerceIn(0.01f, 1f) * visH).coerceAtMost(top)
        val bottom = top - h
        if (w <= 0.5f || h <= 0.5f) return

        cs.saveGraphicsState()
        cs.setNonStrokingColor(0f, 0f, 0f)
        cs.addRect(left, bottom, w, h)
        cs.fill()
        cs.restoreGraphicsState()
    }

    private fun drawNormalizedImage(
        cs: PDPageContentStream,
        xObj: PDImageXObject,
        nx: Float,
        ny: Float,
        nw: Float,
        nh: Float,
        visW: Float,
        visH: Float
    ) {
        val left = nx.coerceIn(0f, 0.99f) * visW
        val targetW = (nw.coerceIn(0.04f, 1f) * visW).coerceAtMost(visW - left)
        val top = (1f - ny.coerceIn(0f, 0.99f)) * visH
        val targetH = (nh.coerceIn(0.03f, 1f) * visH).coerceAtMost(top)
        if (targetW <= 1f || targetH <= 1f) return

        // Fit proportionally inside the normalized box so signatures/text/stamps never distort
        val imgW = xObj.width.coerceAtLeast(1).toFloat()
        val imgH = xObj.height.coerceAtLeast(1).toFloat()
        val scale = min(targetW / imgW, targetH / imgH)
        val drawW = imgW * scale
        val drawH = imgH * scale
        val drawX = left + (targetW - drawW) * 0.5f
        val drawY = (top - targetH) + (targetH - drawH) * 0.5f
        cs.drawImage(xObj, drawX, drawY, drawW, drawH)
    }

    private fun drawWatermarkOnVisualPage(
        cs: PDPageContentStream,
        xObj: PDImageXObject,
        config: EditWatermarkConfig,
        visW: Float,
        visH: Float
    ) {
        val gs = PDExtendedGraphicsState().apply {
            nonStrokingAlphaConstant = config.opacity.coerceIn(0.05f, 1f)
        }
        val targetW = visW * if (config.position == WatermarkPosition.TILED) 0.34f else 0.56f
        val aspect = xObj.height.toFloat() / xObj.width.coerceAtLeast(1).toFloat()
        val targetH = targetW * aspect

        cs.saveGraphicsState()
        cs.setGraphicsStateParameters(gs)
        when (config.position) {
            WatermarkPosition.CENTER -> {
                drawRotatedXObject(cs, xObj, visW / 2f, visH / 2f, targetW, targetH, config.rotationDegrees)
            }

            WatermarkPosition.BOTTOM_END -> {
                val w = targetW * 0.65f
                val h = targetH * 0.65f
                drawRotatedXObject(cs, xObj, visW - w * 0.55f - 20f, h * 0.55f + 20f, w, h, 0f)
            }

            WatermarkPosition.TILED -> {
                val cols = 2
                val rows = 3
                for (r in 0 until rows) {
                    for (c in 0 until cols) {
                        val cx = visW * ((c + 0.5f) / cols)
                        val cy = visH * ((r + 0.5f) / rows)
                        drawRotatedXObject(cs, xObj, cx, cy, targetW, targetH, config.rotationDegrees)
                    }
                }
            }
        }
        cs.restoreGraphicsState()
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
        val m = Matrix.getTranslateInstance(centerX, centerY)
        m.concatenate(Matrix.getRotateInstance(rad, 0f, 0f))
        m.concatenate(Matrix.getTranslateInstance(-width / 2f, -height / 2f))
        cs.saveGraphicsState()
        cs.transform(m)
        cs.drawImage(xObj, 0f, 0f, width, height)
        cs.restoreGraphicsState()
    }

    private fun drawPageNumberOnVisualPage(
        cs: PDPageContentStream,
        font: PDFont,
        config: EditPageNumberConfig,
        pageIndex: Int,
        totalPages: Int,
        visW: Float,
        visH: Float
    ) {
        val pageNum = config.startNumber + pageIndex
        val totalNum = config.startNumber + totalPages - 1
        val label = when (config.format) {
            PageNumberFormat.NUMBER_ONLY -> "$pageNum"
            PageNumberFormat.NUMBER_OF_TOTAL -> "$pageNum / $totalNum"
            PageNumberFormat.PAGE_X_OF_Y -> "Page $pageNum of $totalNum"
        }
        val marginPt = 26f
        val fontSize = config.fontSize.coerceIn(8f, 24f)
        val textWidth = runCatching { font.getStringWidth(label) / 1000f * fontSize }.getOrDefault(label.length * fontSize * 0.5f)
        val x = when (config.position) {
            PageNumberPosition.BOTTOM_START, PageNumberPosition.TOP_START -> marginPt
            PageNumberPosition.BOTTOM_END, PageNumberPosition.TOP_END -> (visW - marginPt - textWidth).coerceAtLeast(marginPt)
            PageNumberPosition.BOTTOM_CENTER, PageNumberPosition.TOP_CENTER -> ((visW - textWidth) / 2f).coerceAtLeast(marginPt)
        }
        val y = when (config.position) {
            PageNumberPosition.TOP_START, PageNumberPosition.TOP_CENTER, PageNumberPosition.TOP_END ->
                (visH - marginPt).coerceAtLeast(marginPt)
            PageNumberPosition.BOTTOM_START, PageNumberPosition.BOTTOM_CENTER, PageNumberPosition.BOTTOM_END ->
                marginPt
        }
        cs.saveGraphicsState()
        cs.beginText()
        cs.setFont(font, fontSize)
        cs.setNonStrokingColor(60f / 255f, 68f / 255f, 64f / 255f)
        cs.newLineAtOffset(x, y)
        cs.showText(label)
        cs.endText()
        cs.restoreGraphicsState()
    }

    // endregion

    // region Arabic & BiDi High-DPI Bitmap Renderers

    /**
     * Renders a bilingual English / Arabic [TextAnnotation] using Android's [StaticLayout] +
     * bundled `IBM Plex Sans Arabic` [Typeface] so Arabic ligatures, joining, and BiDi order
     * are preserved 100% faithfully in the exported PDF.
     */
    fun renderTextAnnotationBitmap(
        annotation: TextAnnotation,
        pageVisualWidthPt: Float = 595f,
        typeface: Typeface? = null
    ): Bitmap {
        val boxWidthPt = (annotation.width * pageVisualWidthPt).coerceIn(80f, 1200f)
        val scale = 3.0f // ~216 DPI crisp vector-like text rendering
        val targetW = (boxWidthPt * scale).roundToInt().coerceIn(180, 1800)
        val pad = (12f * scale).roundToInt()
        val textSizePx = (annotation.fontSizeSp * scale * 1.1f).coerceIn(24f, 200f)

        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = annotation.colorArgb
            textSize = textSizePx
            if (typeface != null) this.typeface = typeface
        }
        val contentW = (targetW - pad * 2).coerceAtLeast(64)
        val layout = StaticLayout.Builder
            .obtain(annotation.text, 0, annotation.text.length, paint, contentW)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setTextDirection(TextDirectionHeuristics.FIRSTSTRONG_LTR)
            .setIncludePad(true)
            .build()

        val targetH = (layout.height + pad * 2).coerceIn(64, 1600)
        val bmp = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        annotation.backgroundArgb?.let { bg ->
            val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = bg }
            canvas.drawRoundRect(RectF(0f, 0f, targetW.toFloat(), targetH.toFloat()), 18f, 18f, bgPaint)
        }
        canvas.translate(pad.toFloat(), pad.toFloat())
        layout.draw(canvas)
        return bmp
    }

    /**
     * Renders a crisp bilingual stamp badge (`APPROVED / معتمد`, `CONFIDENTIAL / سري`, etc.)
     * using [StaticLayout] + [Typeface] with rounded outline and translucent tinted background.
     */
    fun renderStampBitmap(
        preset: BilingualStampPreset,
        colorArgb: Int = preset.defaultColorArgb,
        typeface: Typeface? = null
    ): Bitmap {
        val text = preset.bilingualText()
        val width = 760
        val padX = 40
        val padY = 26
        val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = colorArgb
            textSize = 54f
            isFakeBoldText = true
            if (typeface != null) this.typeface = typeface
        }
        val layout = StaticLayout.Builder
            .obtain(text, 0, text.length, textPaint, width - padX * 2)
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setTextDirection(TextDirectionHeuristics.FIRSTSTRONG_LTR)
            .setLineSpacing(6f, 1.0f)
            .setIncludePad(true)
            .build()

        val height = (layout.height + padY * 2).coerceIn(140, 420)
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)

        val rect = RectF(10f, 10f, width - 10f, height - 10f)
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(26, Color.red(colorArgb), Color.green(colorArgb), Color.blue(colorArgb))
            style = Paint.Style.FILL
        }
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = colorArgb
            style = Paint.Style.STROKE
            strokeWidth = 10f
        }
        canvas.drawRoundRect(rect, 26f, 26f, fillPaint)
        canvas.drawRoundRect(rect, 26f, 26f, borderPaint)

        canvas.save()
        canvas.translate(padX.toFloat(), ((height - layout.height) * 0.5f))
        layout.draw(canvas)
        canvas.restore()
        return bmp
    }

    private fun renderUnicodeTextBitmap(
        text: String,
        fontSizePx: Float,
        colorArgb: Int,
        typeface: Typeface?,
        alignCenter: Boolean,
        maxWidthPx: Int
    ): Bitmap {
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = colorArgb
            textSize = fontSizePx.coerceIn(28f, 200f)
            if (typeface != null) this.typeface = typeface
        }
        val maxLineW = text.lines().maxOfOrNull { paint.measureText(it) }?.coerceAtLeast(64f) ?: 200f
        val pad = 32
        val targetW = (maxLineW.roundToInt() + pad * 2).coerceIn(128, maxWidthPx)
        val layout = StaticLayout.Builder
            .obtain(text, 0, text.length, paint, targetW - pad * 2)
            .setAlignment(if (alignCenter) Layout.Alignment.ALIGN_CENTER else Layout.Alignment.ALIGN_NORMAL)
            .setTextDirection(TextDirectionHeuristics.FIRSTSTRONG_LTR)
            .setIncludePad(true)
            .build()
        val targetH = (layout.height + pad * 2).coerceIn(64, 1400)
        val bmp = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.translate(pad.toFloat(), pad.toFloat())
        layout.draw(canvas)
        return bmp
    }

    // endregion

    // region Page Building, Compression & Metadata

    private fun appendImagePage(doc: PDDocument, imageFile: File, rotationDegrees: Int): PDPage {
        val raw = PdfVisualEngine.decodeExifBitmap(imageFile, maxDimension = 2480)
        val opaque = if (raw.hasAlpha()) {
            Bitmap.createBitmap(raw.width, raw.height, Bitmap.Config.ARGB_8888).also { bmp ->
                val c = Canvas(bmp)
                c.drawColor(Color.WHITE)
                c.drawBitmap(raw, 0f, 0f, null)
                raw.recycle()
            }
        } else {
            raw
        }
        return try {
            val pageRect = PDRectangle.A4
            val page = PDPage(pageRect)
            doc.addPage(page)
            val xObj = JPEGFactory.createFromImage(doc, opaque, 0.88f)
            val margin = 18f
            val availW = (pageRect.width - 2f * margin).coerceAtLeast(1f)
            val availH = (pageRect.height - 2f * margin).coerceAtLeast(1f)
            val scale = min(availW / opaque.width.toFloat(), availH / opaque.height.toFloat())
            val drawW = opaque.width * scale
            val drawH = opaque.height * scale
            val x = (pageRect.width - drawW) / 2f
            val y = (pageRect.height - drawH) / 2f
            PDPageContentStream(doc, page).use { cs ->
                cs.drawImage(xObj, x, y, drawW, drawH)
            }
            page.rotation = ((rotationDegrees % 360) + 360) % 360
            page
        } finally {
            opaque.recycle()
        }
    }

    private suspend fun compressOriginalImagesInPlace(
        doc: PDDocument,
        originalImageNamesPerPage: List<Set<COSName>>,
        preset: PdfCompressionPreset,
        onProgress: (Float) -> Unit
    ): Int {
        var reencoded = 0
        val total = doc.numberOfPages.coerceAtLeast(1)
        for (pageIndex in 0 until doc.numberOfPages) {
            currentCoroutineContext().ensureActive()
            val resources = doc.getPage(pageIndex).resources ?: continue
            val eligibleNames = originalImageNamesPerPage.getOrNull(pageIndex).orEmpty()
            for (name in eligibleNames) {
                currentCoroutineContext().ensureActive()
                val xObj = runCatching { resources.getXObject(name) }.getOrNull()
                if (xObj is PDImageXObject && !xObj.isStencil) {
                    val decoded = runCatching { xObj.image }.getOrNull() ?: continue
                    val longest = max(decoded.width, decoded.height)
                    val scaled = if (longest > preset.maxImageDimension) {
                        val s = preset.maxImageDimension.toFloat() / longest.toFloat()
                        val w = (decoded.width * s).roundToInt().coerceAtLeast(1)
                        val h = (decoded.height * s).roundToInt().coerceAtLeast(1)
                        Bitmap.createScaledBitmap(decoded, w, h, true).also {
                            if (it !== decoded) decoded.recycle()
                        }
                    } else {
                        decoded
                    }
                    val opaque = if (scaled.hasAlpha()) {
                        Bitmap.createBitmap(scaled.width, scaled.height, Bitmap.Config.ARGB_8888).also { bmp ->
                            val c = Canvas(bmp)
                            c.drawColor(Color.WHITE)
                            c.drawBitmap(scaled, 0f, 0f, null)
                            scaled.recycle()
                        }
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
            onProgress((pageIndex + 1).toFloat() / total.toFloat())
        }
        return reencoded
    }

    private fun applyMetadata(doc: PDDocument, metadata: EditMetadataConfig) {
        val info: PDDocumentInformation = doc.documentInformation ?: PDDocumentInformation()
        info.title = metadata.title.ifBlank { null }
        info.author = metadata.author.ifBlank { null }
        info.subject = metadata.subject.ifBlank { null }
        info.keywords = metadata.keywords.ifBlank { null }
        doc.documentInformation = info
    }

    // endregion
}
