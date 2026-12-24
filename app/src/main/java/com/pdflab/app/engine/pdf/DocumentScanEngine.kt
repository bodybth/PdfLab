package com.pdflab.app.engine.pdf

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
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
)

enum class ScanFilter {
    ORIGINAL,
    ENHANCED,
    GRAYSCALE,
    BLACK_AND_WHITE
}

/**
 * Pure-Kotlin offline document scanner engine (zero native binary bloat).
 * Provides lightweight edge-based quad suggestion, Matrix.setPolyToPoly perspective warp,
 * and document enhancement filters.
 */
object DocumentScanEngine {

    /**
     * Estimates document bounds from luminance gradients on a downsampled copy.
     * Falls back to a clean inset quad when contrast is uniform.
     */
    fun suggestDocumentQuad(source: Bitmap): DocumentQuad {
        val sampleW = 160
        val ratio = sampleW.toFloat() / source.width.coerceAtLeast(1).toFloat()
        val sampleH = (source.height * ratio).roundToInt().coerceIn(40, 240)
        val small = Bitmap.createScaledBitmap(source, sampleW, sampleH, true)
        try {
            val pixels = IntArray(sampleW * sampleH)
            small.getPixels(pixels, 0, sampleW, 0, 0, sampleW, sampleH)
            val luma = IntArray(pixels.size) { i ->
                val c = pixels[i]
                (Color.red(c) * 30 + Color.green(c) * 59 + Color.blue(c) * 11) / 100
            }

            var minX = sampleW
            var minY = sampleH
            var maxX = 0
            var maxY = 0
            var edgeCount = 0

            for (y in 2 until sampleH - 2) {
                for (x in 2 until sampleW - 2) {
                    val idx = y * sampleW + x
                    val gx = kotlin.math.abs(luma[idx + 1] - luma[idx - 1])
                    val gy = kotlin.math.abs(luma[idx + sampleW] - luma[idx - sampleW])
                    if (gx + gy > 48) {
                        edgeCount++
                        if (x < minX) minX = x
                        if (x > maxX) maxX = x
                        if (y < minY) minY = y
                        if (y > maxY) maxY = y
                    }
                }
            }

            val boxW = maxX - minX
            val boxH = maxY - minY
            if (edgeCount < 30 || boxW < sampleW * 0.25f || boxH < sampleH * 0.25f) {
                return DocumentQuad()
            }

            val left = (minX.toFloat() / sampleW).coerceIn(0.02f, 0.35f)
            val right = (maxX.toFloat() / sampleW).coerceIn(0.65f, 0.98f)
            val top = (minY.toFloat() / sampleH).coerceIn(0.02f, 0.35f)
            val bottom = (maxY.toFloat() / sampleH).coerceIn(0.65f, 0.98f)

            return DocumentQuad(
                topLeft = NormPoint(left, top),
                topRight = NormPoint(right, top),
                bottomRight = NormPoint(right, bottom),
                bottomLeft = NormPoint(left, bottom)
            )
        } finally {
            if (small !== source) small.recycle()
        }
    }

    fun perspectiveWarp(
        source: Bitmap,
        quad: DocumentQuad,
        maxOutputEdge: Int = 2200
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
        matrix.setPolyToPoly(srcPoly, 0, dstPoly, 0, 4)

        val output = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        canvas.drawColor(Color.WHITE)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(source, matrix, paint)
        return output
    }

    fun applyFilter(source: Bitmap, filter: ScanFilter): Bitmap {
        if (filter == ScanFilter.ORIGINAL) {
            return source.copy(Bitmap.Config.ARGB_8888, false)
        }
        val out = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
        when (filter) {
            ScanFilter.GRAYSCALE -> {
                val cm = ColorMatrix().apply { setSaturation(0f) }
                val paint = Paint().apply { colorFilter = ColorMatrixColorFilter(cm) }
                Canvas(out).drawBitmap(source, 0f, 0f, paint)
            }

            ScanFilter.ENHANCED -> {
                // Boost contrast and lift paper background brightness cleanly
                val contrast = 1.32f
                val translate = (-0.5f * contrast + 0.5f) * 255f + 16f
                val cm = ColorMatrix(
                    floatArrayOf(
                        contrast, 0f, 0f, 0f, translate,
                        0f, contrast, 0f, 0f, translate,
                        0f, 0f, contrast, 0f, translate,
                        0f, 0f, 0f, 1f, 0f
                    )
                )
                val paint = Paint().apply { colorFilter = ColorMatrixColorFilter(cm) }
                Canvas(out).drawBitmap(source, 0f, 0f, paint)
            }

            ScanFilter.BLACK_AND_WHITE -> {
                val w = source.width
                val h = source.height
                val row = IntArray(w)
                // Compute global mean luminance for simple crisp thresholding
                var sum = 0L
                val step = max(1, h / 120)
                var count = 0L
                var y = 0
                while (y < h) {
                    source.getPixels(row, 0, w, 0, y, w, 1)
                    for (x in 0 until w step max(1, w / 120)) {
                        val c = row[x]
                        sum += (Color.red(c) * 30 + Color.green(c) * 59 + Color.blue(c) * 11) / 100
                        count++
                    }
                    y += step
                }
                val threshold = ((sum / count.coerceAtLeast(1L)).toInt() - 18).coerceIn(70, 200)
                for (rowY in 0 until h) {
                    source.getPixels(row, 0, w, 0, rowY, w, 1)
                    for (x in 0 until w) {
                        val c = row[x]
                        val luma = (Color.red(c) * 30 + Color.green(c) * 59 + Color.blue(c) * 11) / 100
                        row[x] = if (luma >= threshold) Color.WHITE else Color.rgb(22, 24, 23)
                    }
                    out.setPixels(row, 0, w, 0, rowY, w, 1)
                }
            }

            ScanFilter.ORIGINAL -> Unit
        }
        return out
    }
}
