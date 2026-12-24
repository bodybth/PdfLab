package com.pdflab.app.engine.pdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import com.pdflab.app.engine.image.OcrBackend
import com.pdflab.app.engine.image.OcrEngine
import com.pdflab.app.engine.image.OcrLanguage
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDFont
import com.tom_roush.pdfbox.pdmodel.font.PDType0Font
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import com.tom_roush.pdfbox.pdmodel.graphics.state.RenderingMode
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.io.InputStream
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class NormPoint(val x: Float, val y: Float)

data class DocumentQuad(
    val topLeft: NormPoint = NormPoint(0.08f, 0.08f),
    val topRight: NormPoint = NormPoint(0.92f, 0.08f),
    val bottomRight: NormPoint = NormPoint(0.92f, 0.92f),
    val bottomLeft: NormPoint = NormPoint(0.08f, 0.92f)
) {
    fun maxCornerDistance(other: DocumentQuad): Float = maxOf(
        hypot(topLeft.x - other.topLeft.x, topLeft.y - other.topLeft.y),
        hypot(topRight.x - other.topRight.x, topRight.y - other.topRight.y),
        hypot(bottomRight.x - other.bottomRight.x, bottomRight.y - other.bottomRight.y),
        hypot(bottomLeft.x - other.bottomLeft.x, bottomLeft.y - other.bottomLeft.y)
    )

    fun lerp(target: DocumentQuad, alpha: Float): DocumentQuad {
        val t = alpha.coerceIn(0f, 1f)
        fun mix(a: NormPoint, b: NormPoint) = NormPoint(
            x = a.x + (b.x - a.x) * t,
            y = a.y + (b.y - a.y) * t
        )
        return DocumentQuad(
            topLeft = mix(topLeft, target.topLeft),
            topRight = mix(topRight, target.topRight),
            bottomRight = mix(bottomRight, target.bottomRight),
            bottomLeft = mix(bottomLeft, target.bottomLeft)
        )
    }

    fun areaFraction(): Float {
        val pts = arrayOf(topLeft, topRight, bottomRight, bottomLeft)
        var sum = 0f
        for (i in 0 until 4) {
            val a = pts[i]
            val b = pts[(i + 1) % 4]
            sum += a.x * b.y - b.x * a.y
        }
        return abs(sum) * 0.5f
    }

    fun isConvex(): Boolean {
        val pts = arrayOf(topLeft, topRight, bottomRight, bottomLeft)
        var sign = 0
        for (i in 0 until 4) {
            val a = pts[i]
            val b = pts[(i + 1) % 4]
            val c = pts[(i + 2) % 4]
            val cross = (b.x - a.x) * (c.y - b.y) - (b.y - a.y) * (c.x - b.x)
            if (abs(cross) < 1e-5f) return false
            val s = if (cross > 0f) 1 else -1
            if (sign == 0) sign = s else if (sign != s) return false
        }
        return true
    }
}

data class QuadDetectionResult(
    val quad: DocumentQuad,
    val confidence: Float,
    val isDetected: Boolean
)

enum class ScanFilter {
    ORIGINAL,
    MAGIC_COLOR,
    GRAYSCALE,
    BLACK_AND_WHITE
}

enum class ScanQualityPreset(val jpegQuality: Float, val maxEdgePx: Int) {
    COMPACT(jpegQuality = 0.65f, maxEdgePx = 1500),
    BALANCED(jpegQuality = 0.80f, maxEdgePx = 2000),
    HIGH(jpegQuality = 0.90f, maxEdgePx = 2480)
}

data class ScannedPdfOptions(
    val pageSize: PdfPageSize = PdfPageSize.A4,
    val quality: ScanQualityPreset = ScanQualityPreset.BALANCED,
    val searchableOcr: Boolean = false,
    val ocrLanguage: OcrLanguage = OcrLanguage.ENGLISH_AND_ARABIC
)

data class ScannedPdfResult(
    val pageCount: Int,
    val extractedText: String
)

/**
 * 100% offline pure-Kotlin/Android smart document scanner engine (zero GMS/ML Kit dependencies).
 * Provides live luminance-based quadrilateral edge detection (Bitmap & CameraX YUV frames),
 * Matrix.setPolyToPoly perspective warp, deterministic enhancement filters (Magic Color,
 * Grayscale, Adaptive B&W Document), and Searchable PDF export using offline Tesseract OCR.
 */
object DocumentScanEngine {

    /**
     * Convenience wrapper returning the detected quad or a clean default inset quad.
     */
    fun suggestDocumentQuad(source: Bitmap): DocumentQuad =
        detectDocumentQuad(source).quad

    /**
     * Detects a quadrilateral document boundary from an Android Bitmap using
     * luminance gradient & directional extreme-corner analysis.
     */
    fun detectDocumentQuad(source: Bitmap): QuadDetectionResult {
        val sampleW = 160
        val ratio = sampleW.toFloat() / source.width.coerceAtLeast(1).toFloat()
        val sampleH = (source.height * ratio).roundToInt().coerceIn(60, 240)
        val small = Bitmap.createScaledBitmap(source, sampleW, sampleH, true)
        try {
            val pixels = IntArray(sampleW * sampleH)
            small.getPixels(pixels, 0, sampleW, 0, 0, sampleW, sampleH)
            val luma = IntArray(pixels.size) { i ->
                val c = pixels[i]
                (Color.red(c) * 30 + Color.green(c) * 59 + Color.blue(c) * 11) / 100
            }
            return detectQuadFromLumaGrid(luma, sampleW, sampleH)
        } finally {
            if (small !== source) small.recycle()
        }
    }

    /**
     * Fast live quadrilateral edge detection directly on a CameraX YUV_420_888 Y-plane buffer,
     * rotating normalized output coordinates into upright display space using [rotationDegrees].
     */
    fun detectDocumentQuadFromYuv(
        yPlaneBytes: ByteArray,
        width: Int,
        height: Int,
        rowStride: Int,
        rotationDegrees: Int = 0
    ): QuadDetectionResult {
        if (width < 32 || height < 32 || rowStride < width) {
            return QuadDetectionResult(DocumentQuad(), 0f, false)
        }
        if (yPlaneBytes.size < rowStride * (height - 1) + width) {
            return QuadDetectionResult(DocumentQuad(), 0f, false)
        }

        val targetW = 160
        val targetH = ((height.toFloat() / width.toFloat()) * targetW).roundToInt().coerceIn(60, 240)
        val luma = IntArray(targetW * targetH)
        for (ty in 0 until targetH) {
            val sy = (ty * height) / targetH
            val rowOffset = sy * rowStride
            val dstOffset = ty * targetW
            for (tx in 0 until targetW) {
                val sx = (tx * width) / targetW
                luma[dstOffset + tx] = yPlaneBytes[rowOffset + sx].toInt() and 0xFF
            }
        }

        val raw = detectQuadFromLumaGrid(luma, targetW, targetH)
        if (!raw.isDetected) return raw

        val rotated = rotateQuadNormalized(raw.quad, rotationDegrees)
        return raw.copy(quad = rotated)
    }

    private fun detectQuadFromLumaGrid(
        rawLuma: IntArray,
        w: Int,
        h: Int
    ): QuadDetectionResult {
        // 3x3 box blur to suppress sensor noise before Sobel gradient
        val smooth = IntArray(w * h)
        for (y in 1 until h - 1) {
            val row = y * w
            for (x in 1 until w - 1) {
                val sum =
                    rawLuma[row - w + x - 1] + rawLuma[row - w + x] + rawLuma[row - w + x + 1] +
                        rawLuma[row + x - 1] + rawLuma[row + x] + rawLuma[row + x + 1] +
                        rawLuma[row + w + x - 1] + rawLuma[row + w + x] + rawLuma[row + w + x + 1]
                smooth[row + x] = sum / 9
            }
        }

        val grad = IntArray(w * h)
        var gradSum = 0L
        var gradCount = 0
        for (y in 2 until h - 2) {
            val row = y * w
            for (x in 2 until w - 2) {
                val gx = -smooth[row - w + x - 1] + smooth[row - w + x + 1] -
                    2 * smooth[row + x - 1] + 2 * smooth[row + x + 1] -
                    smooth[row + w + x - 1] + smooth[row + w + x + 1]
                val gy = -smooth[row - w + x - 1] - 2 * smooth[row - w + x] - smooth[row - w + x + 1] +
                    smooth[row + w + x - 1] + 2 * smooth[row + w + x] + smooth[row + w + x + 1]
                val mag = abs(gx) + abs(gy)
                grad[row + x] = mag
                gradSum += mag
                gradCount++
            }
        }

        val meanGrad = (gradSum / gradCount.coerceAtLeast(1)).toInt()
        val threshold = max(68, (meanGrad * 2.5f).roundToInt()).coerceAtMost(320)

        // Collect strong edge coordinates
        val edgeXs = IntArray(w * h / 2)
        val edgeYs = IntArray(w * h / 2)
        var edgeCount = 0
        for (y in 2 until h - 2) {
            val row = y * w
            for (x in 2 until w - 2) {
                if (grad[row + x] >= threshold) {
                    if (edgeCount < edgeXs.size) {
                        edgeXs[edgeCount] = x
                        edgeYs[edgeCount] = y
                        edgeCount++
                    }
                }
            }
        }

        if (edgeCount < 40) {
            return QuadDetectionResult(DocumentQuad(), 0f, false)
        }

        // Robust extreme corner estimation: average the top K extreme edge points along each diagonal
        // so stray single-pixel noise doesn't pull corners out of shape.
        val k = (edgeCount / 40).coerceIn(3, 14)

        fun extremeCorner(scoreFn: (Int, Int) -> Int): NormPoint {
            val bestScores = IntArray(k) { Int.MIN_VALUE }
            val bestX = IntArray(k)
            val bestY = IntArray(k)
            for (i in 0 until edgeCount) {
                val x = edgeXs[i]
                val y = edgeYs[i]
                val s = scoreFn(x, y)
                if (s > bestScores[k - 1]) {
                    var pos = k - 1
                    while (pos > 0 && s > bestScores[pos - 1]) {
                        bestScores[pos] = bestScores[pos - 1]
                        bestX[pos] = bestX[pos - 1]
                        bestY[pos] = bestY[pos - 1]
                        pos--
                    }
                    bestScores[pos] = s
                    bestX[pos] = x
                    bestY[pos] = y
                }
            }
            var sumX = 0f
            var sumY = 0f
            for (i in 0 until k) {
                sumX += bestX[i]
                sumY += bestY[i]
            }
            return NormPoint(
                x = (sumX / k / w.toFloat()).coerceIn(0.02f, 0.98f),
                y = (sumY / k / h.toFloat()).coerceIn(0.02f, 0.98f)
            )
        }

        val tl = extremeCorner { x, y -> -(x + y) }
        val tr = extremeCorner { x, y -> x - y }
        val br = extremeCorner { x, y -> x + y }
        val bl = extremeCorner { x, y -> y - x }

        val candidate = DocumentQuad(topLeft = tl, topRight = tr, bottomRight = br, bottomLeft = bl)
        val area = candidate.areaFraction()
        val topW = hypot(tr.x - tl.x, tr.y - tl.y)
        val bottomW = hypot(br.x - bl.x, br.y - bl.y)
        val leftH = hypot(bl.x - tl.x, bl.y - tl.y)
        val rightH = hypot(br.x - tr.x, br.y - tr.y)
        val minEdge = minOf(topW, bottomW, leftH, rightH)

        val valid = candidate.isConvex() && area in 0.14f..0.94f && minEdge >= 0.18f
        if (!valid) {
            return QuadDetectionResult(DocumentQuad(), 0f, false)
        }

        val confidence = ((area.coerceIn(0.14f, 0.75f) / 0.75f) * 0.6f +
            (min(edgeCount, 600) / 600f) * 0.4f).coerceIn(0f, 1f)
        return QuadDetectionResult(candidate, confidence, true)
    }

    private fun rotateQuadNormalized(quad: DocumentQuad, rotationDegrees: Int): DocumentQuad {
        val norm = ((rotationDegrees % 360) + 360) % 360
        if (norm == 0) return quad
        fun rot(p: NormPoint): NormPoint = when (norm) {
            90 -> NormPoint(1f - p.y, p.x)
            180 -> NormPoint(1f - p.x, 1f - p.y)
            270 -> NormPoint(p.y, 1f - p.x)
            else -> p
        }
        val pts = listOf(rot(quad.topLeft), rot(quad.topRight), rot(quad.bottomRight), rot(quad.bottomLeft))
        val tl = pts.minBy { it.x + it.y }
        val br = pts.maxBy { it.x + it.y }
        val tr = pts.maxBy { it.x - it.y }
        val bl = pts.minBy { it.x - it.y }
        return DocumentQuad(topLeft = tl, topRight = tr, bottomRight = br, bottomLeft = bl)
    }

    /**
     * Warps the selected quadrilateral region into a clean rectangular bitmap using
     * [Matrix.setPolyToPoly], optionally applying an extra 90° multiple rotation.
     */
    fun perspectiveWarp(
        source: Bitmap,
        quad: DocumentQuad,
        maxOutputEdge: Int = 2200,
        rotationDegrees: Int = 0
    ): Bitmap {
        val sw = source.width.toFloat()
        val sh = source.height.toFloat()
        val tlX = quad.topLeft.x * sw
        val tlY = quad.topLeft.y * sh
        val trX = quad.topRight.x * sw
        val trY = quad.topRight.y * sh
        val brX = quad.bottomRight.x * sw
        val brY = quad.bottomRight.y * sh
        val blX = quad.bottomLeft.x * sw
        val blY = quad.bottomLeft.y * sh

        val topW = hypot(trX - tlX, trY - tlY)
        val bottomW = hypot(brX - blX, brY - blY)
        val leftH = hypot(blX - tlX, blY - tlY)
        val rightH = hypot(brX - trX, brY - trY)

        val rawW = max(topW, bottomW).coerceAtLeast(64f)
        val rawH = max(leftH, rightH).coerceAtLeast(64f)
        val scale = min(1f, maxOutputEdge.toFloat() / max(rawW, rawH))
        val outW = (rawW * scale).roundToInt().coerceAtLeast(64)
        val outH = (rawH * scale).roundToInt().coerceAtLeast(64)

        val srcPoly = floatArrayOf(tlX, tlY, trX, trY, brX, brY, blX, blY)
        val dstPoly = floatArrayOf(
            0f, 0f,
            outW.toFloat(), 0f,
            outW.toFloat(), outH.toFloat(),
            0f, outH.toFloat()
        )

        val matrix = Matrix()
        val ok = matrix.setPolyToPoly(srcPoly, 0, dstPoly, 0, 4)

        val warped = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(warped)
        canvas.drawColor(Color.WHITE)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        if (ok) {
            canvas.drawBitmap(source, matrix, paint)
        } else {
            canvas.drawBitmap(
                source,
                null,
                android.graphics.Rect(0, 0, outW, outH),
                paint
            )
        }

        val normRot = ((rotationDegrees % 360) + 360) % 360
        if (normRot == 0) return warped

        val rotMatrix = Matrix().apply { postRotate(normRot.toFloat()) }
        val rotated = Bitmap.createBitmap(warped, 0, 0, warped.width, warped.height, rotMatrix, true)
        if (rotated !== warped) warped.recycle()
        return rotated
    }

    /**
     * Applies fast, deterministic document enhancement filters:
     * - [ScanFilter.ORIGINAL]: unmodified copy
     * - [ScanFilter.MAGIC_COLOR]: background illumination normalization + contrast & text sharpness boost
     * - [ScanFilter.GRAYSCALE]: clean contrast-balanced grayscale
     * - [ScanFilter.BLACK_AND_WHITE]: adaptive local thresholding via 2D integral image (shadow-free)
     */
    fun applyFilter(source: Bitmap, filter: ScanFilter): Bitmap {
        if (filter == ScanFilter.ORIGINAL) {
            return source.copy(Bitmap.Config.ARGB_8888, false)
        }
        return when (filter) {
            ScanFilter.ORIGINAL -> source.copy(Bitmap.Config.ARGB_8888, false)
            ScanFilter.GRAYSCALE -> applyGrayscale(source)
            ScanFilter.MAGIC_COLOR -> applyMagicColor(source)
            ScanFilter.BLACK_AND_WHITE -> applyAdaptiveBw(source)
        }
    }

    private fun applyGrayscale(source: Bitmap): Bitmap {
        val out = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
        val gray = ColorMatrix().apply { setSaturation(0f) }
        val contrast = 1.12f
        val translate = (-0.5f * contrast + 0.5f) * 255f + 6f
        val boost = ColorMatrix(
            floatArrayOf(
                contrast, 0f, 0f, 0f, translate,
                0f, contrast, 0f, 0f, translate,
                0f, 0f, contrast, 0f, translate,
                0f, 0f, 0f, 1f, 0f
            )
        )
        gray.postConcat(boost)
        val paint = Paint().apply { colorFilter = ColorMatrixColorFilter(gray) }
        Canvas(out).drawBitmap(source, 0f, 0f, paint)
        return out
    }

    /**
     * Magic Color:
     * 1. Estimates smooth local paper illumination via coarse downscale/upscale.
     * 2. Normalizes each RGB channel against local paper brightness (removes uneven lighting/shadows).
     * 3. Applies gentle contrast stretch and a fast 3x3 unsharp mask for crisp text edges.
     */
    private fun applyMagicColor(source: Bitmap): Bitmap {
        val w = source.width
        val h = source.height
        val bgW = (w / 24).coerceIn(12, 48)
        val bgH = (h / 24).coerceIn(12, 48)
        val tiny = Bitmap.createScaledBitmap(source, bgW, bgH, true)
        val bgMap = Bitmap.createScaledBitmap(tiny, w, h, true)
        if (tiny !== source) tiny.recycle()

        val srcPixels = IntArray(w * h)
        val bgPixels = IntArray(w * h)
        source.getPixels(srcPixels, 0, w, 0, 0, w, h)
        bgMap.getPixels(bgPixels, 0, w, 0, 0, w, h)
        if (bgMap !== source) bgMap.recycle()

        val normPixels = IntArray(w * h)
        for (i in srcPixels.indices) {
            val sc = srcPixels[i]
            val bc = bgPixels[i]

            val sr = Color.red(sc)
            val sg = Color.green(sc)
            val sb = Color.blue(sc)

            // Lift illumination reference slightly so dark ink regions don't blow out background estimate
            val br = max(Color.red(bc), 110)
            val bg = max(Color.green(bc), 110)
            val bb = max(Color.blue(bc), 110)

            var nr = (sr * 248) / br
            var ng = (sg * 248) / bg
            var nb = (sb * 248) / bb

            // Contrast stretch around midpoint to deepen ink while keeping paper crisp white
            nr = (((nr - 128) * 1.24f) + 136f).roundToInt().coerceIn(0, 255)
            ng = (((ng - 128) * 1.24f) + 136f).roundToInt().coerceIn(0, 255)
            nb = (((nb - 128) * 1.24f) + 136f).roundToInt().coerceIn(0, 255)

            normPixels[i] = Color.rgb(nr, ng, nb)
        }

        // Fast 3x3 text sharpness boost (unsharp mask)
        val outPixels = normPixels.copyOf()
        for (y in 1 until h - 1) {
            val row = y * w
            for (x in 1 until w - 1) {
                val idx = row + x
                val c = normPixels[idx]
                val u = normPixels[idx - w]
                val d = normPixels[idx + w]
                val l = normPixels[idx - 1]
                val r = normPixels[idx + 1]

                val avgR = (Color.red(u) + Color.red(d) + Color.red(l) + Color.red(r)) shr 2
                val avgG = (Color.green(u) + Color.green(d) + Color.green(l) + Color.green(r)) shr 2
                val avgB = (Color.blue(u) + Color.blue(d) + Color.blue(l) + Color.blue(r)) shr 2

                val cr = Color.red(c)
                val cg = Color.green(c)
                val cb = Color.blue(c)

                val sr = (cr + ((cr - avgR) * 2) / 5).coerceIn(0, 255)
                val sg = (cg + ((cg - avgG) * 2) / 5).coerceIn(0, 255)
                val sb = (cb + ((cb - avgB) * 2) / 5).coerceIn(0, 255)
                outPixels[idx] = Color.rgb(sr, sg, sb)
            }
        }

        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.setPixels(outPixels, 0, w, 0, 0, w, h)
        return out
    }

    /**
     * Adaptive local thresholding (Bradley-Roth style using a 2D integral image).
     * Runs in O(W*H) independent of window radius and cleanly removes shadows across the page.
     */
    private fun applyAdaptiveBw(source: Bitmap): Bitmap {
        val w = source.width
        val h = source.height
        val pixels = IntArray(w * h)
        source.getPixels(pixels, 0, w, 0, 0, w, h)

        val luma = IntArray(w * h)
        val integral = LongArray((w + 1) * (h + 1))
        val stride = w + 1

        for (y in 0 until h) {
            var rowSum = 0L
            val pRow = y * w
            val iRow = (y + 1) * stride
            val prevRow = y * stride
            for (x in 0 until w) {
                val c = pixels[pRow + x]
                val v = (Color.red(c) * 30 + Color.green(c) * 59 + Color.blue(c) * 11) / 100
                luma[pRow + x] = v
                rowSum += v
                integral[iRow + x + 1] = integral[prevRow + x + 1] + rowSum
            }
        }

        val radius = (min(w, h) / 26).coerceIn(10, 40)
        val inkColor = Color.rgb(20, 22, 21)

        for (y in 0 until h) {
            val y1 = max(0, y - radius)
            val y2 = min(h - 1, y + radius)
            val pRow = y * w
            val topOff = y1 * stride
            val botOff = (y2 + 1) * stride
            for (x in 0 until w) {
                val x1 = max(0, x - radius)
                val x2 = min(w - 1, x + radius)
                val area = (x2 - x1 + 1).toLong() * (y2 - y1 + 1).toLong()
                val sum = integral[botOff + x2 + 1] - integral[topOff + x2 + 1] -
                    integral[botOff + x1] + integral[topOff + x1]
                val localMean = (sum / area).toInt()
                val v = luma[pRow + x]
                // Require both local darkness drop and below near-white paper floor
                pixels[pRow + x] = if (v < localMean - 14 && v < 218) inkColor else Color.WHITE
            }
        }

        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.setPixels(pixels, 0, w, 0, 0, w, h)
        return out
    }

    /**
     * Exports scanned page images to a standard or Searchable PDF (embedding an invisible
     * selectable OCR text layer beneath each page image using RenderingMode.NEITHER).
     */
    suspend fun exportScannedPdf(
        context: Context,
        pageFiles: List<File>,
        options: ScannedPdfOptions,
        output: File,
        fontStreamProvider: (() -> InputStream)? = null,
        ocrBackend: OcrBackend? = null,
        onProgress: (Float, String) -> Unit = { _, _ -> }
    ): ScannedPdfResult {
        require(pageFiles.isNotEmpty()) { "Add at least one scanned page" }

        val dataDir = if (options.searchableOcr) {
            OcrEngine.ensureTrainedDataExtracted(context, options.ocrLanguage)
        } else {
            null
        }
        val allTextBuilder = StringBuilder()

        PDDocument(MemoryUsageSetting.setupTempFileOnly()).use { doc ->
            val ocrFont: PDFont? = if (options.searchableOcr) {
                fontStreamProvider?.let { provider ->
                    runCatching {
                        provider().use { stream -> PDType0Font.load(doc, stream) }
                    }.getOrNull()
                } ?: PDType1Font.HELVETICA
            } else {
                null
            }

            pageFiles.forEachIndexed { idx, imgFile ->
                currentCoroutineContext().ensureActive()
                val pageNum = idx + 1
                val baseFraction = idx.toFloat() / pageFiles.size.toFloat()
                onProgress(
                    baseFraction + 0.05f / pageFiles.size,
                    if (options.searchableOcr) {
                        "Running offline OCR on page $pageNum/${pageFiles.size}…"
                    } else {
                        "Building page $pageNum/${pageFiles.size}…"
                    }
                )

                val decoded = PdfVisualEngine.decodeExifBitmap(
                    file = imgFile,
                    maxDimension = options.quality.maxEdgePx
                )
                val opaque = if (decoded.hasAlpha()) {
                    flattenOnWhite(decoded).also { decoded.recycle() }
                } else {
                    decoded
                }

                try {
                    val pageText = if (options.searchableOcr && dataDir != null) {
                        val recognized = if (ocrBackend != null) {
                            ocrBackend.recognize(dataDir.absolutePath, options.ocrLanguage.tessCode, opaque)
                        } else {
                            OcrEngine.recognizeBitmap(
                                context = context,
                                bitmap = opaque,
                                language = options.ocrLanguage,
                                preprocess = false
                            )
                        }.trim()
                        if (recognized.isNotEmpty()) {
                            if (pageFiles.size > 1) {
                                allTextBuilder.append("--- Page $pageNum ---\n")
                            }
                            allTextBuilder.append(recognized).append("\n\n")
                        }
                        recognized
                    } else {
                        ""
                    }

                    currentCoroutineContext().ensureActive()
                    val pageRect = when (options.pageSize) {
                        PdfPageSize.A4 -> PDRectangle.A4
                        PdfPageSize.LETTER -> PDRectangle.LETTER
                        PdfPageSize.FIT_IMAGE -> PDRectangle(opaque.width.toFloat(), opaque.height.toFloat())
                    }
                    val page = PDPage(pageRect)
                    doc.addPage(page)

                    val xObj = JPEGFactory.createFromImage(doc, opaque, options.quality.jpegQuality)
                    val margin = if (options.pageSize == PdfPageSize.FIT_IMAGE) 0f else 18f
                    val availW = (pageRect.width - 2f * margin).coerceAtLeast(1f)
                    val availH = (pageRect.height - 2f * margin).coerceAtLeast(1f)
                    val scale = min(availW / opaque.width.toFloat(), availH / opaque.height.toFloat())
                    val drawW = opaque.width * scale
                    val drawH = opaque.height * scale
                    val x = (pageRect.width - drawW) / 2f
                    val y = (pageRect.height - drawH) / 2f

                    PDPageContentStream(doc, page).use { cs ->
                        // 1. Embed invisible selectable OCR text layer beneath the scanned image
                        if (pageText.isNotEmpty() && ocrFont != null) {
                            writeInvisibleSearchableText(
                                cs = cs,
                                font = ocrFont,
                                text = pageText,
                                left = x + 6f,
                                top = y + drawH - 14f,
                                maxWidth = (drawW - 12f).coerceAtLeast(24f),
                                maxHeight = (drawH - 24f).coerceAtLeast(24f)
                            )
                        }
                        // 2. Draw visible scanned page image on top
                        cs.drawImage(xObj, x, y, drawW, drawH)
                    }
                } finally {
                    opaque.recycle()
                }

                onProgress((idx + 1).toFloat() / pageFiles.size.toFloat() * 0.95f, "Page $pageNum ready")
            }

            currentCoroutineContext().ensureActive()
            doc.save(output)
        }
        onProgress(1f, "Done")
        return ScannedPdfResult(
            pageCount = pageFiles.size,
            extractedText = allTextBuilder.toString().trim()
        )
    }

    private fun writeInvisibleSearchableText(
        cs: PDPageContentStream,
        font: PDFont,
        text: String,
        left: Float,
        top: Float,
        maxWidth: Float,
        maxHeight: Float
    ) {
        val rawLines = text.replace("\r\n", "\n")
            .split('\n')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        if (rawLines.isEmpty()) return

        val fontSize = (maxHeight / (rawLines.size.coerceAtLeast(1) * 1.35f)).coerceIn(6f, 12f)
        val lineStep = fontSize * 1.3f

        cs.saveGraphicsState()
        cs.beginText()
        cs.setRenderingMode(RenderingMode.NEITHER)
        cs.setFont(font, fontSize)
        var cursorY = top
        for (line in rawLines) {
            val safe = sanitizeForFont(font, line)
            if (safe.isEmpty()) continue
            if (cursorY < top - maxHeight) break
            // Scale horizontally if line exceeds page width so text stays inside page bounds
            val widthPt = runCatching { font.getStringWidth(safe) / 1000f * fontSize }.getOrDefault(0f)
            if (widthPt > maxWidth && widthPt > 1f) {
                val hScale = ((maxWidth / widthPt) * 100f).coerceIn(25f, 100f)
                cs.setHorizontalScaling(hScale)
            } else {
                cs.setHorizontalScaling(100f)
            }
            cs.newLineAtOffset(left, cursorY)
            runCatching { cs.showText(safe) }
            // Reset offset back to origin before next line
            cs.newLineAtOffset(-left, -cursorY)
            cursorY -= lineStep
        }
        cs.endText()
        cs.restoreGraphicsState()
    }

    private fun sanitizeForFont(font: PDFont, text: String): String {
        val sb = StringBuilder(text.length)
        for (ch in text) {
            if (ch < ' ') continue
            val canEncode = runCatching {
                font.encode(ch.toString())
                true
            }.getOrDefault(false)
            if (canEncode) sb.append(ch)
        }
        return sb.toString()
    }

    private fun flattenOnWhite(src: Bitmap): Bitmap {
        val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(Color.WHITE)
        canvas.drawBitmap(src, 0f, 0f, null)
        return out
    }
}
