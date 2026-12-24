package com.pdflab.app.engine.pdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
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
import kotlin.math.acos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class NormPoint(val x: Float, val y: Float)

data class DocumentQuad(
    val topLeft: NormPoint = NormPoint(0f, 0f),
    val topRight: NormPoint = NormPoint(1f, 0f),
    val bottomRight: NormPoint = NormPoint(1f, 1f),
    val bottomLeft: NormPoint = NormPoint(0f, 1f)
) {
    fun corners(): List<NormPoint> = listOf(topLeft, topRight, bottomRight, bottomLeft)

    fun isFullFrame(tolerance: Float = 0.002f): Boolean =
        abs(topLeft.x) <= tolerance &&
            abs(topLeft.y) <= tolerance &&
            abs(topRight.x - 1f) <= tolerance &&
            abs(topRight.y) <= tolerance &&
            abs(bottomRight.x - 1f) <= tolerance &&
            abs(bottomRight.y - 1f) <= tolerance &&
            abs(bottomLeft.x) <= tolerance &&
            abs(bottomLeft.y - 1f) <= tolerance

    /**
     * Midpoint of edge [edgeIndex]: 0 = top, 1 = right, 2 = bottom, 3 = left.
     */
    fun edgeMidpoint(edgeIndex: Int): NormPoint {
        val (a, b) = edgeEndpoints(edgeIndex)
        return NormPoint((a.x + b.x) * 0.5f, (a.y + b.y) * 0.5f)
    }

    private fun edgeEndpoints(edgeIndex: Int): Pair<NormPoint, NormPoint> = when (edgeIndex) {
        0 -> topLeft to topRight
        1 -> topRight to bottomRight
        2 -> bottomRight to bottomLeft
        else -> bottomLeft to topLeft
    }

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

    fun minEdgeLength(): Float = minOf(
        hypot(topRight.x - topLeft.x, topRight.y - topLeft.y),
        hypot(bottomRight.x - topRight.x, bottomRight.y - topRight.y),
        hypot(bottomLeft.x - bottomRight.x, bottomLeft.y - bottomRight.y),
        hypot(topLeft.x - bottomLeft.x, topLeft.y - bottomLeft.y)
    )

    fun isConvex(): Boolean {
        val pts = arrayOf(topLeft, topRight, bottomRight, bottomLeft)
        var sign = 0
        for (i in 0 until 4) {
            val a = pts[i]
            val b = pts[(i + 1) % 4]
            val c = pts[(i + 2) % 4]
            val cross = (b.x - a.x) * (c.y - b.y) - (b.y - a.y) * (c.x - b.x)
            if (abs(cross) < 1e-4f) return false
            val s = if (cross > 0f) 1 else -1
            if (sign == 0) sign = s else if (sign != s) return false
        }
        return true
    }

    fun withClampedCorner(cornerIndex: Int, candidate: NormPoint): DocumentQuad {
        val snapped = snapAndClamp(candidate)
        val proposed = when (cornerIndex) {
            0 -> copy(topLeft = snapped)
            1 -> copy(topRight = snapped)
            2 -> copy(bottomRight = snapped)
            else -> copy(bottomLeft = snapped)
        }
        return if (proposed.isValidInteractiveQuad()) proposed else this
    }

    fun withDraggedEdgeMidpoint(edgeIndex: Int, deltaX: Float, deltaY: Float): DocumentQuad {
        val (a, b) = edgeEndpoints(edgeIndex)
        val ex = b.x - a.x
        val ey = b.y - a.y
        val len = hypot(ex, ey)
        if (len < 1e-4f) return this

        val nx = -ey / len
        val ny = ex / len
        val proj = deltaX * nx + deltaY * ny
        val shiftX = nx * proj
        val shiftY = ny * proj

        val na = snapAndClamp(NormPoint(a.x + shiftX, a.y + shiftY))
        val nb = snapAndClamp(NormPoint(b.x + shiftX, b.y + shiftY))
        val proposed = when (edgeIndex) {
            0 -> copy(topLeft = na, topRight = nb)
            1 -> copy(topRight = na, bottomRight = nb)
            2 -> copy(bottomRight = na, bottomLeft = nb)
            else -> copy(bottomLeft = na, topLeft = nb)
        }
        return if (proposed.isValidInteractiveQuad()) proposed else this
    }

    private fun isValidInteractiveQuad(): Boolean =
        isConvex() && areaFraction() >= MIN_INTERACTIVE_AREA && minEdgeLength() >= MIN_INTERACTIVE_EDGE

    companion object {
        private const val EDGE_SNAP_THRESHOLD = 0.015f
        private const val MIN_INTERACTIVE_AREA = 0.03f
        private const val MIN_INTERACTIVE_EDGE = 0.06f

        val FULL = DocumentQuad(
            topLeft = NormPoint(0f, 0f),
            topRight = NormPoint(1f, 0f),
            bottomRight = NormPoint(1f, 1f),
            bottomLeft = NormPoint(0f, 1f)
        )

        private fun snapAndClamp(p: NormPoint): NormPoint {
            fun snapAxis(v: Float): Float {
                val c = v.coerceIn(0f, 1f)
                return when {
                    c <= EDGE_SNAP_THRESHOLD -> 0f
                    c >= 1f - EDGE_SNAP_THRESHOLD -> 1f
                    else -> c
                }
            }
            return NormPoint(snapAxis(p.x), snapAxis(p.y))
        }
    }
}

data class QuadDetectionResult(
    val quad: DocumentQuad = DocumentQuad.FULL,
    val confidence: Float = 0f,
    val isDetected: Boolean = false
) {
    val detectedQuad: DocumentQuad?
        get() = if (isDetected) quad else null
}

enum class ScanFilter {
    ORIGINAL,
    LIGHTEN,
    MAGIC_COLOR,
    HANDWRITING_BOOST,
    GRAYSCALE,
    BLACK_AND_WHITE
}

enum class ScanLayoutMode {
    SINGLE_PAGE,
    TWO_IN_ONE
}

data class PdfPlacementBox(
    val left: Float,
    val bottom: Float,
    val width: Float,
    val height: Float
)

data class ScanAdjustment(
    val brightness: Float = 0f,
    val contrast: Float = 1f
)

enum class ScanQualityPreset(val jpegQuality: Float, val maxEdgePx: Int) {
    COMPACT(jpegQuality = 0.65f, maxEdgePx = 1500),
    BALANCED(jpegQuality = 0.80f, maxEdgePx = 2000),
    HIGH(jpegQuality = 0.90f, maxEdgePx = 2480)
}

data class ScannedPdfOptions(
    val pageSize: PdfPageSize = PdfPageSize.A4,
    val quality: ScanQualityPreset = ScanQualityPreset.BALANCED,
    val layoutMode: ScanLayoutMode = ScanLayoutMode.SINGLE_PAGE,
    val searchableOcr: Boolean = false,
    val ocrLanguage: OcrLanguage = OcrLanguage.ENGLISH_AND_ARABIC
)

data class ScannedPdfResult(
    val pageCount: Int,
    val extractedText: String
)

/**
 * Lean, zero-OpenCV document scanning & export engine used alongside Google ML Kit Document Scanner
 * (and as the standalone engine for PdfLab's offline manual CameraX fallback):
 * - Perspective warp (`Matrix.setPolyToPoly`) & deterministic filters (Original, Lighten, Magic Color,
 *   Grayscale, clean Adaptive B&W).
 * - Illumination-normalized grayscale OCR preparation ([normalizeForOcr]).
 * - Fast Standard PDF export (preserving ML Kit's native scanned PDF when unmodified) and offline
 *   Searchable PDF export using bundled Tesseract EN + AR models ([exportScannedPdf]).
 */
object DocumentScanEngine {

    private const val MIN_AREA_RATIO = 0.15
    private const val MAX_AREA_RATIO = 0.98
    private const val MIN_CORNER_ANGLE_DEG = 55.0
    private const val MAX_CORNER_ANGLE_DEG = 125.0
    private const val MIN_CONFIDENCE_THRESHOLD = 0.50

    fun orderQuadPoints(points: List<NormPoint>): DocumentQuad {
        require(points.size == 4) { "Expected exactly 4 quad points, got ${points.size}" }
        val tl = points.minBy { it.x + it.y }
        val br = points.maxBy { it.x + it.y }
        val tr = points.maxBy { it.x - it.y }
        val bl = points.minBy { it.x - it.y }

        if (setOf(tl, tr, br, bl).size == 4) {
            return DocumentQuad(topLeft = tl, topRight = tr, bottomRight = br, bottomLeft = bl)
        }
        val byY = points.sortedBy { it.y }
        val topTwo = byY.take(2).sortedBy { it.x }
        val botTwo = byY.drop(2).sortedBy { it.x }
        return DocumentQuad(
            topLeft = topTwo[0],
            topRight = topTwo[1],
            bottomRight = botTwo[1],
            bottomLeft = botTwo[0]
        )
    }

    fun computePerspectiveSize(
        sourceWidth: Int,
        sourceHeight: Int,
        quad: DocumentQuad,
        maxOutputEdge: Int = 2200
    ): Pair<Int, Int> {
        val sw = sourceWidth.coerceAtLeast(1).toFloat()
        val sh = sourceHeight.coerceAtLeast(1).toFloat()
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
        return outW to outH
    }

    /**
     * Suggests a crop quadrilateral for offline manual fallback photos: returns the detected
     * document quad only when detection clears strict validation, otherwise [DocumentQuad.FULL]
     * (never silently crops an 8% inset margin).
     */
    fun suggestDocumentQuad(source: Bitmap): DocumentQuad =
        detectDocumentQuadOrNull(source) ?: DocumentQuad.FULL

    fun detectDocumentQuadOrNull(source: Bitmap): DocumentQuad? =
        detectDocumentQuad(source).detectedQuad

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

    fun detectDocumentQuadFromYuv(
        yPlaneBytes: ByteArray,
        width: Int,
        height: Int,
        rowStride: Int,
        rotationDegrees: Int = 0
    ): QuadDetectionResult {
        if (width < 32 || height < 32 || rowStride < width) {
            return QuadDetectionResult(DocumentQuad.FULL, 0f, false)
        }
        if (yPlaneBytes.size < rowStride * (height - 1) + width) {
            return QuadDetectionResult(DocumentQuad.FULL, 0f, false)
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
        if (!raw.isDetected) return QuadDetectionResult(DocumentQuad.FULL, 0f, false)
        return raw.copy(quad = rotateQuadNormalized(raw.quad, rotationDegrees))
    }

    private fun detectQuadFromLumaGrid(
        rawLuma: IntArray,
        w: Int,
        h: Int
    ): QuadDetectionResult {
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

        val edgeXs = IntArray(w * h / 2)
        val edgeYs = IntArray(w * h / 2)
        var edgeCount = 0
        for (y in 2 until h - 2) {
            val row = y * w
            for (x in 2 until w - 2) {
                if (grad[row + x] >= threshold && edgeCount < edgeXs.size) {
                    edgeXs[edgeCount] = x
                    edgeYs[edgeCount] = y
                    edgeCount++
                }
            }
        }

        if (edgeCount < 40) return QuadDetectionResult(DocumentQuad.FULL, 0f, false)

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
                x = (sumX / k / w.toFloat()).coerceIn(0f, 1f),
                y = (sumY / k / h.toFloat()).coerceIn(0f, 1f)
            )
        }

        val candidate = orderQuadPoints(
            listOf(
                extremeCorner { x, y -> -(x + y) },
                extremeCorner { x, y -> x - y },
                extremeCorner { x, y -> x + y },
                extremeCorner { x, y -> y - x }
            )
        )
        val area = candidate.areaFraction().toDouble()
        val angleScore = computeStrictAngleScore(candidate)
        val valid = candidate.isConvex() &&
            area in MIN_AREA_RATIO..MAX_AREA_RATIO &&
            candidate.minEdgeLength() >= 0.18f &&
            angleScore != null
        if (!valid) return QuadDetectionResult(DocumentQuad.FULL, 0f, false)

        val confidence = ((area.coerceIn(MIN_AREA_RATIO, 0.80) / 0.80) * 0.45 +
            angleScore * 0.35 +
            (min(edgeCount, 600) / 600.0) * 0.20).toFloat().coerceIn(0f, 1f)
        if (confidence < MIN_CONFIDENCE_THRESHOLD) {
            return QuadDetectionResult(DocumentQuad.FULL, 0f, false)
        }
        return QuadDetectionResult(candidate, confidence, true)
    }

    private fun computeStrictAngleScore(quad: DocumentQuad): Double? {
        val pts = quad.corners()
        var maxDeviation = 0.0
        for (i in 0 until 4) {
            val prev = pts[(i + 3) % 4]
            val curr = pts[i]
            val next = pts[(i + 1) % 4]
            val ux = (prev.x - curr.x).toDouble()
            val uy = (prev.y - curr.y).toDouble()
            val vx = (next.x - curr.x).toDouble()
            val vy = (next.y - curr.y).toDouble()
            val mag = hypot(ux, uy) * hypot(vx, vy)
            if (mag < 1e-6) return null
            val cosAngle = ((ux * vx + uy * vy) / mag).coerceIn(-1.0, 1.0)
            val angleDeg = Math.toDegrees(acos(cosAngle))
            if (angleDeg < MIN_CORNER_ANGLE_DEG || angleDeg > MAX_CORNER_ANGLE_DEG) return null
            val dev = abs(90.0 - angleDeg)
            if (dev > maxDeviation) maxDeviation = dev
        }
        return (1.0 - (maxDeviation / 35.0)).coerceIn(0.0, 1.0)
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
        return orderQuadPoints(quad.corners().map(::rot))
    }

    // region Perspective Warp

    fun perspectiveWarp(
        source: Bitmap,
        quad: DocumentQuad,
        maxOutputEdge: Int = 2200,
        rotationDegrees: Int = 0
    ): Bitmap {
        val (outW, outH) = computePerspectiveSize(source.width, source.height, quad, maxOutputEdge)

        val warped = if (quad.isFullFrame()) {
            if (source.width == outW && source.height == outH) {
                source.copy(Bitmap.Config.ARGB_8888, false)
            } else {
                Bitmap.createScaledBitmap(source, outW, outH, true)
            }
        } else {
            val sw = source.width.toFloat()
            val sh = source.height.toFloat()
            val srcPoly = floatArrayOf(
                quad.topLeft.x * sw, quad.topLeft.y * sh,
                quad.topRight.x * sw, quad.topRight.y * sh,
                quad.bottomRight.x * sw, quad.bottomRight.y * sh,
                quad.bottomLeft.x * sw, quad.bottomLeft.y * sh
            )
            val dstPoly = floatArrayOf(
                0f, 0f,
                outW.toFloat(), 0f,
                outW.toFloat(), outH.toFloat(),
                0f, outH.toFloat()
            )
            val matrix = Matrix()
            val ok = matrix.setPolyToPoly(srcPoly, 0, dstPoly, 0, 4)

            val out = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)
            canvas.drawColor(Color.WHITE)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            if (ok) {
                canvas.drawBitmap(source, matrix, paint)
            } else {
                canvas.drawBitmap(source, null, Rect(0, 0, outW, outH), paint)
            }
            out
        }

        val normRot = ((rotationDegrees % 360) + 360) % 360
        if (normRot == 0) return warped

        val rotMatrix = Matrix().apply { postRotate(normRot.toFloat()) }
        val rotated = Bitmap.createBitmap(warped, 0, 0, warped.width, warped.height, rotMatrix, true)
        if (rotated !== warped) warped.recycle()
        return rotated
    }

    // endregion

    // region Document Filters & OCR Normalization

    /**
     * Produces a clean, illumination-normalized soft-contrast grayscale image ideal for
     * Tesseract OCR (removes shadows without harsh binary B&W noise).
     */
    fun normalizeForOcr(source: Bitmap): Bitmap {
        val w = source.width
        val h = source.height
        val bgW = (w / 24).coerceIn(12, 48)
        val bgH = (h / 24).coerceIn(12, 48)
        val tiny = Bitmap.createScaledBitmap(source, bgW, bgH, true)
        val bgMap = Bitmap.createScaledBitmap(tiny, w, h, true)
        if (tiny !== source) tiny.recycle()

        val srcPx = IntArray(w * h)
        val bgPx = IntArray(w * h)
        source.getPixels(srcPx, 0, w, 0, 0, w, h)
        bgMap.getPixels(bgPx, 0, w, 0, 0, w, h)
        if (bgMap !== source) bgMap.recycle()

        val outPx = IntArray(w * h)
        for (i in srcPx.indices) {
            val sc = srcPx[i]
            val bc = bgPx[i]
            val sLuma = (Color.red(sc) * 30 + Color.green(sc) * 59 + Color.blue(sc) * 11) / 100
            val bLuma = max((Color.red(bc) * 30 + Color.green(bc) * 59 + Color.blue(bc) * 11) / 100, 96)
            val norm = ((sLuma * 250) / bLuma).coerceIn(0, 255)
            val softContrast = (((norm - 128) * 1.15f) + 132f).roundToInt().coerceIn(0, 255)
            outPx[i] = Color.rgb(softContrast, softContrast, softContrast)
        }
        return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply {
            setPixels(outPx, 0, w, 0, 0, w, h)
        }
    }

    fun applyFilter(
        source: Bitmap,
        filter: ScanFilter,
        adjustment: ScanAdjustment = ScanAdjustment()
    ): Bitmap {
        val hasAdjustment = abs(adjustment.brightness) > 0.5f || abs(adjustment.contrast - 1f) > 0.01f
        val base = when (filter) {
            ScanFilter.ORIGINAL -> source.copy(Bitmap.Config.ARGB_8888, false)
            ScanFilter.LIGHTEN -> applyLighten(source)
            ScanFilter.GRAYSCALE -> applyGrayscale(source)
            ScanFilter.MAGIC_COLOR -> applyMagicColor(source)
            ScanFilter.HANDWRITING_BOOST -> applyHandwritingBoost(source)
            ScanFilter.BLACK_AND_WHITE -> applyAdaptiveBw(source)
        }
        if (!hasAdjustment) return base

        val c = adjustment.contrast.coerceIn(0.6f, 1.6f)
        val b = adjustment.brightness.coerceIn(-60f, 60f)
        val w = base.width
        val h = base.height
        val pixels = IntArray(w * h)
        base.getPixels(pixels, 0, w, 0, 0, w, h)
        for (i in pixels.indices) {
            val px = pixels[i]
            val r = (((Color.red(px) - 128) * c) + 128f + b).roundToInt().coerceIn(0, 255)
            val g = (((Color.green(px) - 128) * c) + 128f + b).roundToInt().coerceIn(0, 255)
            val bl = (((Color.blue(px) - 128) * c) + 128f + b).roundToInt().coerceIn(0, 255)
            pixels[i] = Color.argb(Color.alpha(px), r, g, bl)
        }
        val adjusted = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        adjusted.setPixels(pixels, 0, w, 0, 0, w, h)
        base.recycle()
        return adjusted
    }

    private fun applyLighten(source: Bitmap): Bitmap {
        val w = source.width
        val h = source.height
        val pixels = IntArray(w * h)
        source.getPixels(pixels, 0, w, 0, 0, w, h)
        for (i in pixels.indices) {
            val px = pixels[i]
            val r = (Color.red(px) * 1.08f + 22f).roundToInt().coerceIn(0, 255)
            val g = (Color.green(px) * 1.08f + 22f).roundToInt().coerceIn(0, 255)
            val b = (Color.blue(px) * 1.08f + 22f).roundToInt().coerceIn(0, 255)
            pixels[i] = Color.argb(Color.alpha(px), r, g, b)
        }
        return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply {
            setPixels(pixels, 0, w, 0, 0, w, h)
        }
    }

    private fun applyGrayscale(source: Bitmap): Bitmap {
        val out = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
        val gray = ColorMatrix().apply { setSaturation(0f) }
        val contrast = 1.12f
        val translate = (-0.5f * contrast + 0.5f) * 255f + 6f
        gray.postConcat(
            ColorMatrix(
                floatArrayOf(
                    contrast, 0f, 0f, 0f, translate,
                    0f, contrast, 0f, 0f, translate,
                    0f, 0f, contrast, 0f, translate,
                    0f, 0f, 0f, 1f, 0f
                )
            )
        )
        Canvas(out).drawBitmap(source, 0f, 0f, Paint().apply { colorFilter = ColorMatrixColorFilter(gray) })
        return out
    }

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
            val br = max(Color.red(bc), 110)
            val bg = max(Color.green(bc), 110)
            val bb = max(Color.blue(bc), 110)
            var nr = (Color.red(sc) * 252) / br
            var ng = (Color.green(sc) * 252) / bg
            var nb = (Color.blue(sc) * 252) / bb
            nr = (((nr - 128) * 1.16f) + 134f).roundToInt().coerceIn(0, 255)
            ng = (((ng - 128) * 1.16f) + 134f).roundToInt().coerceIn(0, 255)
            nb = (((nb - 128) * 1.16f) + 134f).roundToInt().coerceIn(0, 255)
            normPixels[i] = Color.rgb(nr, ng, nb)
        }
        return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply {
            setPixels(normPixels, 0, w, 0, 0, w, h)
        }
    }

    /**
     * Tailored enhancement for light pencil and faint ink handwritten notes:
     * 1. Estimates a stroke-free paper illumination envelope by taking the bright (near-max)
     *    paper color per coarse grid cell so pencil/ink strokes are never sampled into the
     *    background map, then smoothly upscales it to normalize uneven lighting and shadows.
     * 2. Uses a local neighborhood reference (integral image) to detect subtle strokes darker
     *    than the surrounding paper and deepens them smoothly (preserving ink hue & anti-aliasing).
     * 3. Keeps the paper background bright and clean without speckled binary B&W noise.
     */
    private fun applyHandwritingBoost(source: Bitmap): Bitmap {
        val w = source.width
        val h = source.height
        val srcPixels = IntArray(w * h)
        source.getPixels(srcPixels, 0, w, 0, 0, w, h)

        // 1. Stroke-free bright-envelope paper illumination grid (block 90th-percentile / max bright pixel)
        val gridW = (w / 24).coerceIn(10, 40)
        val gridH = (h / 24).coerceIn(10, 40)
        val bgCellPixels = IntArray(gridW * gridH)
        for (gy in 0 until gridH) {
            val yStart = (gy * h) / gridH
            val yEnd = (((gy + 1) * h) / gridH).coerceAtLeast(yStart + 1)
            val yStep = ((yEnd - yStart) / 6).coerceAtLeast(1)
            for (gx in 0 until gridW) {
                val xStart = (gx * w) / gridW
                val xEnd = (((gx + 1) * w) / gridW).coerceAtLeast(xStart + 1)
                val xStep = ((xEnd - xStart) / 6).coerceAtLeast(1)
                var bestLuma = -1
                var bestColor = Color.rgb(220, 220, 220)
                var y = yStart
                while (y < yEnd) {
                    val row = y * w
                    var x = xStart
                    while (x < xEnd) {
                        val c = srcPixels[row + x]
                        val l = (Color.red(c) * 30 + Color.green(c) * 59 + Color.blue(c) * 11) / 100
                        if (l > bestLuma) {
                            bestLuma = l
                            bestColor = c
                        }
                        x += xStep
                    }
                    y += yStep
                }
                bgCellPixels[gy * gridW + gx] = bestColor
            }
        }
        val coarseBg = Bitmap.createBitmap(gridW, gridH, Bitmap.Config.ARGB_8888).apply {
            setPixels(bgCellPixels, 0, gridW, 0, 0, gridW, gridH)
        }
        val bgMap = Bitmap.createScaledBitmap(coarseBg, w, h, true)
        coarseBg.recycle()

        val bgPixels = IntArray(w * h)
        bgMap.getPixels(bgPixels, 0, w, 0, 0, w, h)
        bgMap.recycle()

        val normR = IntArray(w * h)
        val normG = IntArray(w * h)
        val normB = IntArray(w * h)
        val normLuma = IntArray(w * h)
        for (i in srcPixels.indices) {
            val sc = srcPixels[i]
            val bc = bgPixels[i]
            val br = max(Color.red(bc), 96)
            val bg = max(Color.green(bc), 96)
            val bb = max(Color.blue(bc), 96)
            val r = ((Color.red(sc) * 252) / br).coerceIn(0, 255)
            val g = ((Color.green(sc) * 252) / bg).coerceIn(0, 255)
            val b = ((Color.blue(sc) * 252) / bb).coerceIn(0, 255)
            normR[i] = r
            normG[i] = g
            normB[i] = b
            normLuma[i] = (r * 30 + g * 59 + b * 11) / 100
        }

        // 2. Integral image over normalized luminance for fast O(1) local neighborhood estimate
        val stride = w + 1
        val integral = LongArray((w + 1) * (h + 1))
        for (y in 0 until h) {
            var rowSum = 0L
            val pRow = y * w
            val iRow = (y + 1) * stride
            val prevRow = y * stride
            for (x in 0 until w) {
                rowSum += normLuma[pRow + x]
                integral[iRow + x + 1] = integral[prevRow + x + 1] + rowSum
            }
        }

        val radius = (min(w, h) / 32).coerceIn(10, 20)
        val outPixels = IntArray(w * h)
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
                val localMean = (sum / area).toFloat()
                val paperRef = max(localMean, 240f)

                val idx = pRow + x
                val luma = normLuma[idx].toFloat()
                val strokeDiff = paperRef - luma

                val r0 = normR[idx]
                val g0 = normG[idx]
                val b0 = normB[idx]

                if (strokeDiff > 10f) {
                    // Smoothly deepen faint pencil & ink strokes while preserving ink color & anti-aliasing
                    val drop = (strokeDiff - 10f) * 2.4f
                    val targetLuma = (luma - drop).coerceIn(18f, luma)
                    val scale = targetLuma / luma.coerceAtLeast(1f)
                    val nr = (r0 * scale).roundToInt().coerceIn(0, 255)
                    val ng = (g0 * scale).roundToInt().coerceIn(0, 255)
                    val nb = (b0 * scale).roundToInt().coerceIn(0, 255)
                    outPixels[idx] = Color.rgb(nr, ng, nb)
                } else if (luma >= 225f) {
                    // Gently lift clean paper pixels toward crisp white without speckled noise
                    val lift = ((luma - 225f) / 30f).coerceIn(0f, 1f)
                    val blend = 0.50f + 0.42f * lift
                    val nr = (r0 + (255 - r0) * blend).roundToInt().coerceIn(0, 255)
                    val ng = (g0 + (255 - g0) * blend).roundToInt().coerceIn(0, 255)
                    val nb = (b0 + (255 - b0) * blend).roundToInt().coerceIn(0, 255)
                    outPixels[idx] = Color.rgb(nr, ng, nb)
                } else {
                    outPixels[idx] = Color.rgb(r0, g0, b0)
                }
            }
        }

        return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply {
            setPixels(outPixels, 0, w, 0, 0, w, h)
        }
    }

    private fun applyAdaptiveBw(source: Bitmap): Bitmap {
        val w = source.width
        val h = source.height
        val bgW = (w / 20).coerceIn(12, 48)
        val bgH = (h / 20).coerceIn(12, 48)
        val tiny = Bitmap.createScaledBitmap(source, bgW, bgH, true)
        val bgMap = Bitmap.createScaledBitmap(tiny, w, h, true)
        if (tiny !== source) tiny.recycle()

        val pixels = IntArray(w * h)
        val bgPixels = IntArray(w * h)
        source.getPixels(pixels, 0, w, 0, 0, w, h)
        bgMap.getPixels(bgPixels, 0, w, 0, 0, w, h)
        if (bgMap !== source) bgMap.recycle()

        // 1. Illumination-normalized luma
        val rawLuma = IntArray(w * h)
        for (i in pixels.indices) {
            val c = pixels[i]
            val b = bgPixels[i]
            val sl = (Color.red(c) * 30 + Color.green(c) * 59 + Color.blue(c) * 11) / 100
            val bl = max((Color.red(b) * 30 + Color.green(b) * 59 + Color.blue(b) * 11) / 100, 96)
            rawLuma[i] = ((sl * 255) / bl).coerceIn(0, 255)
        }

        // 2. Mild 3x3 Gaussian denoise suppresses paper grain & faint stripes
        val luma = rawLuma.copyOf()
        for (y in 1 until h - 1) {
            val row = y * w
            for (x in 1 until w - 1) {
                luma[row + x] = (
                    rawLuma[row - w + x - 1] + 2 * rawLuma[row - w + x] + rawLuma[row - w + x + 1] +
                        2 * rawLuma[row + x - 1] + 4 * rawLuma[row + x] + 2 * rawLuma[row + x + 1] +
                        rawLuma[row + w + x - 1] + 2 * rawLuma[row + w + x] + rawLuma[row + w + x + 1]
                    ) shr 4
            }
        }

        // 3. Adaptive large-window thresholding (radius 15..25 -> block 31..51, C = 14)
        val integral = LongArray((w + 1) * (h + 1))
        val stride = w + 1
        for (y in 0 until h) {
            var rowSum = 0L
            val pRow = y * w
            val iRow = (y + 1) * stride
            val prevRow = y * stride
            for (x in 0 until w) {
                rowSum += luma[pRow + x]
                integral[iRow + x + 1] = integral[prevRow + x + 1] + rowSum
            }
        }

        val radius = (min(w, h) / 28).coerceIn(15, 25)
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
                pixels[pRow + x] = if (v < localMean - 14 && v < 215) inkColor else Color.WHITE
            }
        }

        return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply {
            setPixels(pixels, 0, w, 0, 0, w, h)
        }
    }

    // endregion

    // region Standard & Searchable OCR PDF Export

    /**
     * Computes balanced top and bottom placement containers on an A4 (or custom) page for
     * 2-in-1 / ID Card mode. Note: PDF Y-coordinates grow upward from the bottom edge, so
     * [Pair.first] is the upper half slot and [Pair.second] is the lower half slot.
     */
    fun computeTwoInOneSlots(
        pageRect: PDRectangle = PDRectangle.A4,
        marginPt: Float = 28f,
        gapPt: Float = 22f
    ): Pair<PdfPlacementBox, PdfPlacementBox> {
        val slotW = (pageRect.width - 2f * marginPt).coerceAtLeast(1f)
        val slotH = ((pageRect.height - 2f * marginPt - gapPt) / 2f).coerceAtLeast(1f)
        val topSlot = PdfPlacementBox(
            left = marginPt,
            bottom = marginPt + slotH + gapPt,
            width = slotW,
            height = slotH
        )
        val bottomSlot = PdfPlacementBox(
            left = marginPt,
            bottom = marginPt,
            width = slotW,
            height = slotH
        )
        return topSlot to bottomSlot
    }

    /**
     * Fits an image of [imageWidth]×[imageHeight] proportionally and centered inside [container].
     */
    fun computeCenteredFitBox(
        imageWidth: Int,
        imageHeight: Int,
        container: PdfPlacementBox
    ): PdfPlacementBox {
        val w = imageWidth.coerceAtLeast(1).toFloat()
        val h = imageHeight.coerceAtLeast(1).toFloat()
        val scale = min(container.width / w, container.height / h)
        val drawW = w * scale
        val drawH = h * scale
        val left = container.left + (container.width - drawW) * 0.5f
        val bottom = container.bottom + (container.height - drawH) * 0.5f
        return PdfPlacementBox(left = left, bottom = bottom, width = drawW, height = drawH)
    }

    /**
     * Exports scanned pages into a standard or searchable PDF.
     *
     * Fast path: when [directMlKitPdf] is provided, [options.searchableOcr] is false,
     * [options.layoutMode] is [ScanLayoutMode.SINGLE_PAGE], and the user chooses
     * [PdfPageSize.FIT_IMAGE] + [ScanQualityPreset.HIGH], copies ML Kit's crisp native
     * scanned PDF directly without re-encoding.
     *
     * 2-in-1 / ID Card mode ([ScanLayoutMode.TWO_IN_ONE]): stacks pairs of scanned images
     * cleanly centered onto single A4 sheets with balanced margins.
     *
     * Searchable OCR path: runs bundled offline [OcrEngine] on [ocrSourceFiles] (or [pageFiles])
     * with full-res upscaling + illumination-normalized grayscale preprocessing and embeds an
     * invisible selectable text layer underneath each scanned image.
     */
    suspend fun exportScannedPdf(
        context: Context,
        pageFiles: List<File>,
        options: ScannedPdfOptions,
        output: File,
        ocrSourceFiles: List<File>? = null,
        directMlKitPdf: File? = null,
        fontStreamProvider: (() -> InputStream)? = null,
        ocrBackend: OcrBackend? = null,
        onProgress: (Float, String) -> Unit = { _, _ -> }
    ): ScannedPdfResult {
        require(pageFiles.isNotEmpty()) { "Add at least one scanned page" }

        // Fast zero-reencode path for unmodified ML Kit scanned PDF (single-page mode only)
        if (!options.searchableOcr &&
            options.layoutMode == ScanLayoutMode.SINGLE_PAGE &&
            directMlKitPdf != null &&
            directMlKitPdf.isFile &&
            directMlKitPdf.length() > 0L &&
            options.pageSize == PdfPageSize.FIT_IMAGE &&
            options.quality == ScanQualityPreset.HIGH
        ) {
            currentCoroutineContext().ensureActive()
            onProgress(0.4f, "Saving scanned PDF…")
            directMlKitPdf.inputStream().use { input ->
                output.outputStream().use { out -> input.copyTo(out) }
            }
            val count = runCatching { PdfCoreEngine.getPageCount(output) }.getOrDefault(pageFiles.size)
            onProgress(1f, "Done")
            return ScannedPdfResult(pageCount = count, extractedText = "")
        }

        val dataDir = if (options.searchableOcr) {
            OcrEngine.ensureTrainedDataExtracted(context, options.ocrLanguage)
        } else {
            null
        }
        val allTextBuilder = StringBuilder()

        fun decodeOpaque(imgFile: File): Bitmap {
            val decoded = PdfVisualEngine.decodeExifBitmap(
                file = imgFile,
                maxDimension = options.quality.maxEdgePx
            )
            return if (decoded.hasAlpha()) {
                flattenOnWhite(decoded).also { decoded.recycle() }
            } else {
                decoded
            }
        }

        suspend fun runOcrForPage(idx: Int, imgFile: File, opaque: Bitmap): String {
            if (!options.searchableOcr || dataDir == null) return ""
            val ocrFile = ocrSourceFiles?.getOrNull(idx)?.takeIf { it.isFile }
            val ocrBitmap = if (ocrFile != null && ocrFile.absolutePath != imgFile.absolutePath) {
                PdfVisualEngine.decodeExifBitmap(ocrFile, maxDimension = 2600)
            } else {
                opaque
            }
            return try {
                val recognized = if (ocrBackend != null) {
                    val prepared = OcrEngine.preprocessForOcr(ocrBitmap)
                    try {
                        ocrBackend.recognize(dataDir.absolutePath, options.ocrLanguage.tessCode, prepared)
                    } finally {
                        if (prepared !== ocrBitmap && !prepared.isRecycled) prepared.recycle()
                    }
                } else {
                    OcrEngine.recognizeBitmap(
                        context = context,
                        bitmap = ocrBitmap,
                        language = options.ocrLanguage,
                        preprocess = true
                    )
                }.trim()
                if (recognized.isNotEmpty()) {
                    if (pageFiles.size > 1) {
                        allTextBuilder.append("--- Page ${idx + 1} ---\n")
                    }
                    allTextBuilder.append(recognized).append("\n\n")
                }
                recognized
            } finally {
                if (ocrBitmap !== opaque && !ocrBitmap.isRecycled) ocrBitmap.recycle()
            }
        }

        var outputPageCount = 0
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

            if (options.layoutMode == ScanLayoutMode.TWO_IN_ONE) {
                val pairs = pageFiles.indices.chunked(2)
                outputPageCount = pairs.size
                val sheetRect = PDRectangle.A4
                val (topSlot, bottomSlot) = computeTwoInOneSlots(sheetRect)
                val slots = listOf(topSlot, bottomSlot)

                pairs.forEachIndexed { sheetIdx, itemIndices ->
                    currentCoroutineContext().ensureActive()
                    val sheetNum = sheetIdx + 1
                    onProgress(
                        sheetIdx.toFloat() / pairs.size.toFloat() * 0.9f,
                        if (options.searchableOcr) {
                            "Running offline OCR on sheet $sheetNum/${pairs.size}…"
                        } else {
                            "Composing 2-in-1 sheet $sheetNum/${pairs.size}…"
                        }
                    )

                    val page = PDPage(sheetRect)
                    doc.addPage(page)

                    val preparedItems = mutableListOf<Triple<com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject, PdfPlacementBox, String>>()
                    itemIndices.forEachIndexed { slotPos, pageIdx ->
                        currentCoroutineContext().ensureActive()
                        val imgFile = pageFiles[pageIdx]
                        val opaque = decodeOpaque(imgFile)
                        try {
                            val pageText = runOcrForPage(pageIdx, imgFile, opaque)
                            val xObj = JPEGFactory.createFromImage(doc, opaque, options.quality.jpegQuality)
                            val fitBox = computeCenteredFitBox(opaque.width, opaque.height, slots[slotPos])
                            preparedItems += Triple(xObj, fitBox, pageText)
                        } finally {
                            opaque.recycle()
                        }
                    }

                    PDPageContentStream(doc, page).use { cs ->
                        preparedItems.forEach { (xObj, box, pageText) ->
                            if (pageText.isNotEmpty() && ocrFont != null) {
                                writeInvisibleSearchableText(
                                    cs = cs,
                                    font = ocrFont,
                                    text = pageText,
                                    left = box.left + 6f,
                                    top = box.bottom + box.height - 14f,
                                    maxWidth = (box.width - 12f).coerceAtLeast(24f),
                                    maxHeight = (box.height - 24f).coerceAtLeast(24f)
                                )
                            }
                            cs.drawImage(xObj, box.left, box.bottom, box.width, box.height)
                        }
                    }
                    onProgress((sheetIdx + 1).toFloat() / pairs.size.toFloat() * 0.95f, "Sheet $sheetNum ready")
                }
            } else {
                outputPageCount = pageFiles.size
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

                    val opaque = decodeOpaque(imgFile)
                    try {
                        val pageText = runOcrForPage(idx, imgFile, opaque)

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
                        val containerBox = PdfPlacementBox(
                            left = margin,
                            bottom = margin,
                            width = (pageRect.width - 2f * margin).coerceAtLeast(1f),
                            height = (pageRect.height - 2f * margin).coerceAtLeast(1f)
                        )
                        val fitBox = computeCenteredFitBox(opaque.width, opaque.height, containerBox)

                        PDPageContentStream(doc, page).use { cs ->
                            if (pageText.isNotEmpty() && ocrFont != null) {
                                writeInvisibleSearchableText(
                                    cs = cs,
                                    font = ocrFont,
                                    text = pageText,
                                    left = fitBox.left + 6f,
                                    top = fitBox.bottom + fitBox.height - 14f,
                                    maxWidth = (fitBox.width - 12f).coerceAtLeast(24f),
                                    maxHeight = (fitBox.height - 24f).coerceAtLeast(24f)
                                )
                            }
                            cs.drawImage(xObj, fitBox.left, fitBox.bottom, fitBox.width, fitBox.height)
                        }
                    } finally {
                        opaque.recycle()
                    }

                    onProgress((idx + 1).toFloat() / pageFiles.size.toFloat() * 0.95f, "Page $pageNum ready")
                }
            }

            currentCoroutineContext().ensureActive()
            doc.save(output)
        }
        onProgress(1f, "Done")
        return ScannedPdfResult(
            pageCount = outputPageCount,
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
            val widthPt = runCatching { font.getStringWidth(safe) / 1000f * fontSize }.getOrDefault(0f)
            if (widthPt > maxWidth && widthPt > 1f) {
                val hScale = ((maxWidth / widthPt) * 100f).coerceIn(25f, 100f)
                cs.setHorizontalScaling(hScale)
            } else {
                cs.setHorizontalScaling(100f)
            }
            cs.newLineAtOffset(left, cursorY)
            runCatching { cs.showText(safe) }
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

    // endregion
}
