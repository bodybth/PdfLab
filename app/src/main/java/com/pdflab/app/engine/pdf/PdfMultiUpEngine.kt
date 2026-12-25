package com.pdflab.app.engine.pdf

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import com.pdflab.app.engine.image.ImageEngine
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import com.tom_roush.pdfbox.rendering.PDFRenderer
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class MultiUpGrid(val cols: Int, val rows: Int, val label: String) {
    G1X2(cols = 1, rows = 2, label = "1×2"),
    G2X1(cols = 2, rows = 1, label = "2×1"),
    G2X2(cols = 2, rows = 2, label = "2×2"),
    G2X3(cols = 2, rows = 3, label = "2×3"),
    G3X3(cols = 3, rows = 3, label = "3×3");

    val pagesPerSheet: Int get() = cols * rows
}

data class MultiUpOptions(
    val pageSize: PdfPageSize = PdfPageSize.A4,
    val grid: MultiUpGrid = MultiUpGrid.G2X2,
    val autoTrimWhiteMargins: Boolean = false,
    val drawCutLines: Boolean = true,
    val drawCellBorders: Boolean = false,
    val marginPt: Float = 24f,
    val gutterPt: Float = 12f,
    val jpegQuality: Float = 0.88f
)

data class MultiUpSource(
    val file: File,
    val isImage: Boolean
)

/**
 * Top-down cell rectangle in sheet points (origin top-left).
 */
data class MultiUpCellRect(
    val left: Float,
    val top: Float,
    val width: Float,
    val height: Float
) {
    val right: Float get() = left + width
    val bottom: Float get() = top + height
}

data class MultiUpResult(
    val sourcePageCount: Int,
    val outputSheetCount: Int
)

/**
 * Offline Multi-Up / Invoice Imposition engine.
 * Composes multiple PDF pages and/or images onto A4 or Letter sheets in configurable N-up grids
 * with optional white-margin auto-trim, dashed/cross cut lines, and subtle cell borders.
 */
object PdfMultiUpEngine {

    private fun tempMemory(): MemoryUsageSetting = MemoryUsageSetting.setupTempFileOnly()

    fun sheetRect(pageSize: PdfPageSize): PDRectangle = when (pageSize) {
        PdfPageSize.LETTER -> PDRectangle.LETTER
        else -> PDRectangle.A4
    }

    fun computeSheetCount(totalSourcePages: Int, grid: MultiUpGrid): Int {
        if (totalSourcePages <= 0) return 0
        return ceil(totalSourcePages.toDouble() / grid.pagesPerSheet.toDouble()).toInt()
    }

    /**
     * Computes deterministic top-down cell rectangles for a sheet in PDF points.
     */
    fun computeCellRects(
        pageWidth: Float,
        pageHeight: Float,
        grid: MultiUpGrid,
        marginPt: Float = 24f,
        gutterPt: Float = 12f
    ): List<MultiUpCellRect> {
        val usableW = (pageWidth - 2f * marginPt - gutterPt * (grid.cols - 1)).coerceAtLeast(1f)
        val usableH = (pageHeight - 2f * marginPt - gutterPt * (grid.rows - 1)).coerceAtLeast(1f)
        val cellW = usableW / grid.cols.toFloat()
        val cellH = usableH / grid.rows.toFloat()

        val rects = ArrayList<MultiUpCellRect>(grid.pagesPerSheet)
        for (r in 0 until grid.rows) {
            for (c in 0 until grid.cols) {
                val left = marginPt + c * (cellW + gutterPt)
                val top = marginPt + r * (cellH + gutterPt)
                rects += MultiUpCellRect(left = left, top = top, width = cellW, height = cellH)
            }
        }
        return rects
    }

    /**
     * Auto-trims excessive near-white outer margins around a document/invoice page bitmap.
     * Leaves a small breathing padding and never trims an all-white page below a safe size.
     */
    fun trimExcessWhiteMargins(
        source: Bitmap,
        whiteThreshold: Int = 242,
        paddingPx: Int = 6
    ): Bitmap {
        val w = source.width
        val h = source.height
        if (w <= 16 || h <= 16) return source

        val pixels = IntArray(w * h)
        source.getPixels(pixels, 0, w, 0, 0, w, h)

        var minX = w
        var minY = h
        var maxX = -1
        var maxY = -1

        // Stride by 2 on large bitmaps for speed while keeping accurate bounds
        val step = if (max(w, h) > 900) 2 else 1
        var y = 0
        while (y < h) {
            val rowOffset = y * w
            var x = 0
            while (x < w) {
                val px = pixels[rowOffset + x]
                val a = (px ushr 24) and 0xFF
                val r = (px ushr 16) and 0xFF
                val g = (px ushr 8) and 0xFF
                val b = px and 0xFF
                val isContent = a > 16 && (r < whiteThreshold || g < whiteThreshold || b < whiteThreshold)
                if (isContent) {
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                    if (y < minY) minY = y
                    if (y > maxY) maxY = y
                }
                x += step
            }
            y += step
        }

        if (maxX <= minX || maxY <= minY) return source

        val cropLeft = (minX - paddingPx).coerceAtLeast(0)
        val cropTop = (minY - paddingPx).coerceAtLeast(0)
        val cropRight = (maxX + paddingPx + 1).coerceAtMost(w)
        val cropBottom = (maxY + paddingPx + 1).coerceAtMost(h)
        val cropW = cropRight - cropLeft
        val cropH = cropBottom - cropTop

        // Skip negligible trims (<2%) to avoid extra copies
        if (cropW >= (w * 0.98f) && cropH >= (h * 0.98f)) return source
        if (cropW < 16 || cropH < 16) return source

        return Bitmap.createBitmap(source, cropLeft, cropTop, cropW, cropH)
    }

    /**
     * Renders a fast live preview bitmap of Sheet 1 for the Multi-Up UI.
     */
    suspend fun renderSheetOnePreview(
        sources: List<MultiUpSource>,
        options: MultiUpOptions,
        previewWidthPx: Int = 720
    ): Bitmap? {
        if (sources.isEmpty()) return null
        currentCoroutineContext().ensureActive()

        val rect = sheetRect(options.pageSize)
        val scale = previewWidthPx.toFloat() / rect.width
        val outW = previewWidthPx.coerceAtLeast(120)
        val outH = (rect.height * scale).roundToInt().coerceAtLeast(120)

        val cells = computeCellRects(rect.width, rect.height, options.grid, options.marginPt, options.gutterPt)
        val neededCount = options.grid.pagesPerSheet
        val pageBitmaps = collectPages(
            sources = sources,
            maxPages = neededCount,
            renderMaxEdge = max(480, (previewWidthPx / options.grid.cols) * 2),
            autoTrim = options.autoTrimWhiteMargins
        )

        val sheet = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(sheet)
        canvas.drawColor(Color.WHITE)

        val imgPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = Color.rgb(190, 198, 204)
            strokeWidth = max(1f, 0.7f * scale)
        }
        val cutPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = Color.rgb(120, 130, 138)
            strokeWidth = max(1.2f, 0.8f * scale)
            pathEffect = DashPathEffect(floatArrayOf(6f * scale, 4f * scale), 0f)
        }
        val crossPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = Color.rgb(90, 98, 106)
            strokeWidth = max(1.4f, 0.9f * scale)
        }

        try {
            cells.forEachIndexed { idx, cell ->
                val cellRectPx = RectF(
                    cell.left * scale,
                    cell.top * scale,
                    cell.right * scale,
                    cell.bottom * scale
                )
                val pageBmp = pageBitmaps.getOrNull(idx)
                if (pageBmp != null) {
                    val dst = fitInsideRect(pageBmp.width.toFloat(), pageBmp.height.toFloat(), cellRectPx)
                    canvas.drawBitmap(pageBmp, null, dst, imgPaint)
                    if (options.drawCellBorders) {
                        canvas.drawRect(cellRectPx, borderPaint)
                    }
                }
            }

            if (options.drawCutLines) {
                val colDividers = buildColumnDividers(rect.width, options.grid, options.marginPt, options.gutterPt)
                val rowDividers = buildRowDividers(rect.height, options.grid, options.marginPt, options.gutterPt)

                val topY = options.marginPt * scale
                val bottomY = (rect.height - options.marginPt) * scale
                val leftX = options.marginPt * scale
                val rightX = (rect.width - options.marginPt) * scale

                for (xPt in colDividers) {
                    val x = xPt * scale
                    canvas.drawLine(x, topY, x, bottomY, cutPaint)
                }
                for (yPt in rowDividers) {
                    val y = yPt * scale
                    canvas.drawLine(leftX, y, rightX, y, cutPaint)
                }
                val crossHalf = 5f * scale
                for (xPt in colDividers) {
                    for (yPt in rowDividers) {
                        val cx = xPt * scale
                        val cy = yPt * scale
                        canvas.drawLine(cx - crossHalf, cy, cx + crossHalf, cy, crossPaint)
                        canvas.drawLine(cx, cy - crossHalf, cx, cy + crossHalf, crossPaint)
                    }
                }
            }
        } finally {
            pageBitmaps.forEach { it.recycle() }
        }
        return sheet
    }

    /**
     * Composes all pages from mixed PDF and image sources onto Multi-Up PDF sheets.
     * Flattens inputs sequentially into uniform grid cells (`rows × cols`) so trailing unused
     * slots on the final partial sheet stay cleanly blank with zero empty borders.
     */
    suspend fun composeMultiUpPdf(
        sources: List<MultiUpSource>,
        options: MultiUpOptions,
        outputPdf: File,
        onProgress: (Float) -> Unit = {}
    ): MultiUpResult {
        require(sources.isNotEmpty()) { "Select at least one PDF or image" }
        val pageEntries = enumerateEntries(sources)
        require(pageEntries.isNotEmpty()) { "No pages found in the selected files" }

        val sheetRect = sheetRect(options.pageSize)
        val cells = computeCellRects(
            pageWidth = sheetRect.width,
            pageHeight = sheetRect.height,
            grid = options.grid,
            marginPt = options.marginPt,
            gutterPt = options.gutterPt
        )
        val colDividers = buildColumnDividers(sheetRect.width, options.grid, options.marginPt, options.gutterPt)
        val rowDividers = buildRowDividers(sheetRect.height, options.grid, options.marginPt, options.gutterPt)

        val pagesPerSheet = options.grid.pagesPerSheet
        val totalSheets = computeSheetCount(pageEntries.size, options.grid)
        // Render resolution adapts to grid density for sharp print output without OOM
        val cellRenderMaxEdge = when (options.grid) {
            MultiUpGrid.G1X2, MultiUpGrid.G2X1 -> 1500
            MultiUpGrid.G2X2 -> 1250
            MultiUpGrid.G2X3, MultiUpGrid.G3X3 -> 950
        }

        PDDocument(tempMemory()).use { outDoc ->
            var processedPages = 0
            for (sheetIdx in 0 until totalSheets) {
                currentCoroutineContext().ensureActive()
                val outPage = PDPage(sheetRect)
                outDoc.addPage(outPage)

                val sliceStart = sheetIdx * pagesPerSheet
                val sliceEnd = min(sliceStart + pagesPerSheet, pageEntries.size)

                PDPageContentStream(outDoc, outPage).use { cs ->
                    for (slotIdx in 0 until (sliceEnd - sliceStart)) {
                        currentCoroutineContext().ensureActive()
                        val entry = pageEntries[sliceStart + slotIdx]
                        val cell = cells[slotIdx]
                        val rawBmp = renderEntryBitmap(entry, cellRenderMaxEdge)
                        val trimmed = if (options.autoTrimWhiteMargins) {
                            trimExcessWhiteMargins(rawBmp).also { if (it !== rawBmp) rawBmp.recycle() }
                        } else {
                            rawBmp
                        }
                        try {
                            val drawDst = fitInsideRect(
                                srcW = trimmed.width.toFloat(),
                                srcH = trimmed.height.toFloat(),
                                bounds = RectF(cell.left, cell.top, cell.right, cell.bottom)
                            )
                            val pdfX = drawDst.left
                            val pdfY = sheetRect.height - drawDst.bottom
                            val pdfImg = JPEGFactory.createFromImage(outDoc, flattenWhiteIfAlpha(trimmed), options.jpegQuality)
                            cs.drawImage(pdfImg, pdfX, pdfY, drawDst.width(), drawDst.height())
                        } finally {
                            trimmed.recycle()
                        }

                        // Cell border is drawn strictly around occupied slots (never blank trailing slots)
                        if (options.drawCellBorders) {
                            cs.saveGraphicsState()
                            cs.setStrokingColor(190f / 255f, 198f / 255f, 204f / 255f)
                            cs.setLineWidth(0.6f)
                            cs.addRect(
                                cell.left,
                                sheetRect.height - cell.bottom,
                                cell.width,
                                cell.height
                            )
                            cs.stroke()
                            cs.restoreGraphicsState()
                        }

                        processedPages++
                        onProgress((processedPages.toFloat() / pageEntries.size.toFloat()) * 0.92f)
                    }

                    if (options.drawCutLines) {
                        cs.saveGraphicsState()
                        cs.setStrokingColor(125f / 255f, 134f / 255f, 142f / 255f)
                        cs.setLineWidth(0.65f)
                        cs.setLineDashPattern(floatArrayOf(5f, 4f), 0f)
                        val minY = options.marginPt
                        val maxY = sheetRect.height - options.marginPt
                        val minX = options.marginPt
                        val maxX = sheetRect.width - options.marginPt

                        for (x in colDividers) {
                            cs.moveTo(x, minY)
                            cs.lineTo(x, maxY)
                            cs.stroke()
                        }
                        for (yTopDown in rowDividers) {
                            val yPdf = sheetRect.height - yTopDown
                            cs.moveTo(minX, yPdf)
                            cs.lineTo(maxX, yPdf)
                            cs.stroke()
                        }

                        // Solid cross marks at grid intersections
                        cs.setLineDashPattern(floatArrayOf(), 0f)
                        cs.setStrokingColor(85f / 255f, 93f / 255f, 100f / 255f)
                        cs.setLineWidth(0.85f)
                        val arm = 5.5f
                        for (x in colDividers) {
                            for (yTopDown in rowDividers) {
                                val yPdf = sheetRect.height - yTopDown
                                cs.moveTo(x - arm, yPdf)
                                cs.lineTo(x + arm, yPdf)
                                cs.stroke()
                                cs.moveTo(x, yPdf - arm)
                                cs.lineTo(x, yPdf + arm)
                                cs.stroke()
                            }
                        }
                        cs.restoreGraphicsState()
                    }
                }
            }

            currentCoroutineContext().ensureActive()
            outDoc.save(outputPdf)
        }
        onProgress(1f)
        return MultiUpResult(sourcePageCount = pageEntries.size, outputSheetCount = totalSheets)
    }

    private data class PageEntry(
        val file: File,
        val isImage: Boolean,
        val pageIndex: Int
    )

    private suspend fun enumerateEntries(sources: List<MultiUpSource>): List<PageEntry> {
        val entries = mutableListOf<PageEntry>()
        for (src in sources) {
            currentCoroutineContext().ensureActive()
            if (src.isImage) {
                entries += PageEntry(src.file, isImage = true, pageIndex = 0)
            } else {
                val count = PDDocument.load(src.file, tempMemory()).use { it.numberOfPages }
                for (i in 0 until count) {
                    entries += PageEntry(src.file, isImage = false, pageIndex = i)
                }
            }
        }
        return entries
    }

    private suspend fun collectPages(
        sources: List<MultiUpSource>,
        maxPages: Int,
        renderMaxEdge: Int,
        autoTrim: Boolean
    ): List<Bitmap> {
        val out = mutableListOf<Bitmap>()
        val entries = enumerateEntries(sources).take(maxPages)
        for (entry in entries) {
            currentCoroutineContext().ensureActive()
            val bmp = renderEntryBitmap(entry, renderMaxEdge)
            val finalBmp = if (autoTrim) {
                trimExcessWhiteMargins(bmp).also { if (it !== bmp) bmp.recycle() }
            } else {
                bmp
            }
            out += finalBmp
        }
        return out
    }

    private fun renderEntryBitmap(entry: PageEntry, maxEdge: Int): Bitmap {
        if (entry.isImage) {
            return ImageEngine.decodeImage(entry.file, maxDimension = maxEdge)
        }
        // Prefer Android's fast native PdfRenderer on device; fall back cleanly to PDFBox in JVM tests
        val nativeBmp = runCatching {
            ParcelFileDescriptor.open(entry.file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    renderer.openPage(entry.pageIndex).use { page ->
                        val longest = max(page.width, page.height).coerceAtLeast(1)
                        val scale = maxEdge.toFloat() / longest.toFloat()
                        val w = (page.width * scale).roundToInt().coerceIn(64, maxEdge)
                        val h = (page.height * scale).roundToInt().coerceIn(64, maxEdge)
                        Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { bmp ->
                            Canvas(bmp).drawColor(Color.WHITE)
                            page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                        }
                    }
                }
            }
        }.getOrNull()
        if (nativeBmp != null) return nativeBmp

        return PDDocument.load(entry.file, tempMemory()).use { doc ->
            val media = doc.getPage(entry.pageIndex).mediaBox
            val longestPt = max(media.width, media.height).coerceAtLeast(72f)
            val dpi = ((maxEdge.toFloat() / longestPt) * 72f).coerceIn(72f, 220f)
            val rendered = PDFRenderer(doc).renderImageWithDPI(entry.pageIndex, dpi)
            val clean = Bitmap.createBitmap(rendered.width, rendered.height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(clean)
            canvas.drawColor(Color.WHITE)
            canvas.drawBitmap(rendered, 0f, 0f, null)
            rendered.recycle()
            clean
        }
    }

    private fun buildColumnDividers(
        pageWidth: Float,
        grid: MultiUpGrid,
        marginPt: Float,
        gutterPt: Float
    ): List<Float> {
        if (grid.cols <= 1) return emptyList()
        val usableW = (pageWidth - 2f * marginPt - gutterPt * (grid.cols - 1)).coerceAtLeast(1f)
        val cellW = usableW / grid.cols.toFloat()
        return (1 until grid.cols).map { c ->
            marginPt + c * cellW + (c - 1) * gutterPt + gutterPt / 2f
        }
    }

    private fun buildRowDividers(
        pageHeight: Float,
        grid: MultiUpGrid,
        marginPt: Float,
        gutterPt: Float
    ): List<Float> {
        if (grid.rows <= 1) return emptyList()
        val usableH = (pageHeight - 2f * marginPt - gutterPt * (grid.rows - 1)).coerceAtLeast(1f)
        val cellH = usableH / grid.rows.toFloat()
        return (1 until grid.rows).map { r ->
            marginPt + r * cellH + (r - 1) * gutterPt + gutterPt / 2f
        }
    }

    private fun fitInsideRect(srcW: Float, srcH: Float, bounds: RectF): RectF {
        val safeW = srcW.coerceAtLeast(1f)
        val safeH = srcH.coerceAtLeast(1f)
        val scale = min(bounds.width() / safeW, bounds.height() / safeH)
        val drawW = safeW * scale
        val drawH = safeH * scale
        val left = bounds.left + (bounds.width() - drawW) / 2f
        val top = bounds.top + (bounds.height() - drawH) / 2f
        return RectF(left, top, left + drawW, top + drawH)
    }

    private fun flattenWhiteIfAlpha(bmp: Bitmap): Bitmap {
        if (!bmp.hasAlpha()) return bmp
        val out = Bitmap.createBitmap(bmp.width, bmp.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(Color.WHITE)
        canvas.drawBitmap(bmp, 0f, 0f, null)
        return out
    }
}
