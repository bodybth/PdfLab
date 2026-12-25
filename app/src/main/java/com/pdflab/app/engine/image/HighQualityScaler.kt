package com.pdflab.app.engine.image

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Pure Kotlin high-quality bitmap scaler.
 *
 * Replaces Android's 2×2 bilinear [Bitmap.createScaledBitmap] / [Canvas.drawBitmap] downscaling
 * with exact two-pass separable area-averaging (box integration) in premultiplied `ARGB_8888`.
 * Eliminates aliasing and detail loss on large downscale ratios (e.g. 4000 px → 256 px or 16 px)
 * while bypassing resampling completely on 1:1 dimensions.
 */
object HighQualityScaler {

    /**
     * Scales [source] to [dstWidth] × [dstHeight] in `ARGB_8888`.
     *
     * - Returns [source] untouched (zero resampling) when dimensions already match and
     *   [sharpenSmallTarget] does not apply. Callers should check `if (result !== source)` before
     *   recycling.
     * - Uses exact premultiplied area-average downsampling for shrinking axes, and clean bilinear
     *   interpolation when upscaling.
     * - Applies a subtle unsharp pass when [sharpenSmallTarget] is true and the target is `<= 128 px`
     *   so small icon edges and fine lines stay crisp.
     */
    fun scale(
        source: Bitmap,
        dstWidth: Int,
        dstHeight: Int,
        sharpenSmallTarget: Boolean = false
    ): Bitmap {
        val targetW = dstWidth.coerceAtLeast(1)
        val targetH = dstHeight.coerceAtLeast(1)
        val srcW = source.width
        val srcH = source.height

        val needsSharpen = sharpenSmallTarget && min(targetW, targetH) <= 128

        // Exact 1:1 bypass — zero resampling blur
        if (srcW == targetW && srcH == targetH) {
            return if (needsSharpen) {
                val argb = ensureArgb8888(source)
                val out = applyLightUnsharpMask(argb)
                if (argb !== source) argb.recycle()
                out
            } else {
                source
            }
        }

        // Pure upscale on both axes: high-quality filtered Canvas draw in ARGB_8888
        if (targetW >= srcW && targetH >= srcH) {
            val out = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
            canvas.drawBitmap(source, null, Rect(0, 0, targetW, targetH), paint)
            return if (needsSharpen) {
                val sharpened = applyLightUnsharpMask(out)
                out.recycle()
                sharpened
            } else {
                out
            }
        }

        val srcArgb = ensureArgb8888(source)
        val srcPixels = IntArray(srcW * srcH)
        srcArgb.getPixels(srcPixels, 0, srcW, 0, 0, srcW, srcH)
        if (srcArgb !== source) srcArgb.recycle()

        // Pass 1: Horizontal resample (srcW × srcH -> targetW × srcH)
        val horizPixels = if (targetW == srcW) {
            srcPixels
        } else if (targetW < srcW) {
            areaAverageHorizontal(srcPixels, srcW, srcH, targetW)
        } else {
            bilinearHorizontal(srcPixels, srcW, srcH, targetW)
        }

        // Pass 2: Vertical resample (targetW × srcH -> targetW × targetH)
        val finalPixels = if (targetH == srcH) {
            horizPixels
        } else if (targetH < srcH) {
            areaAverageVertical(horizPixels, targetW, srcH, targetH)
        } else {
            bilinearVertical(horizPixels, targetW, srcH, targetH)
        }

        val out = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
        out.setPixels(finalPixels, 0, targetW, 0, 0, targetW, targetH)

        return if (needsSharpen) {
            val sharpened = applyLightUnsharpMask(out)
            out.recycle()
            sharpened
        } else {
            out
        }
    }

    /**
     * Exact fractional box/area average along the horizontal axis using premultiplied alpha so
     * transparent PNG borders never bleed dark fringes.
     */
    private fun areaAverageHorizontal(
        src: IntArray,
        srcW: Int,
        srcH: Int,
        dstW: Int
    ): IntArray {
        val dst = IntArray(dstW * srcH)
        val scale = srcW.toDouble() / dstW.toDouble()

        val startIdx = IntArray(dstW)
        val endIdx = IntArray(dstW)
        val startWeight = FloatArray(dstW)
        val endWeight = FloatArray(dstW)

        for (dx in 0 until dstW) {
            val left = dx * scale
            val right = (dx + 1) * scale
            val sx0 = floor(left).toInt().coerceIn(0, srcW - 1)
            val sx1 = (ceil(right).toInt() - 1).coerceIn(sx0, srcW - 1)
            startIdx[dx] = sx0
            endIdx[dx] = sx1
            if (sx0 == sx1) {
                startWeight[dx] = (right - left).toFloat()
                endWeight[dx] = 0f
            } else {
                startWeight[dx] = ((sx0 + 1) - left).toFloat().coerceIn(0f, 1f)
                endWeight[dx] = (right - sx1).toFloat().coerceIn(0f, 1f)
            }
        }

        for (y in 0 until srcH) {
            val srcRow = y * srcW
            val dstRow = y * dstW
            for (dx in 0 until dstW) {
                val sx0 = startIdx[dx]
                val sx1 = endIdx[dx]
                var sumA = 0f
                var sumR = 0f
                var sumG = 0f
                var sumB = 0f
                var totalW = 0f

                for (sx in sx0..sx1) {
                    val w = when (sx) {
                        sx0 -> startWeight[dx]
                        sx1 -> endWeight[dx]
                        else -> 1f
                    }
                    if (w <= 0f) continue
                    val px = src[srcRow + sx]
                    val a = ((px ushr 24) and 0xFF) / 255f
                    val wa = w * a
                    sumA += wa
                    sumR += ((px ushr 16) and 0xFF) * wa
                    sumG += ((px ushr 8) and 0xFF) * wa
                    sumB += (px and 0xFF) * wa
                    totalW += w
                }

                dst[dstRow + dx] = packPremultiplied(sumA, sumR, sumG, sumB, totalW)
            }
        }
        return dst
    }

    /**
     * Exact fractional box/area average along the vertical axis using premultiplied alpha.
     */
    private fun areaAverageVertical(
        src: IntArray,
        w: Int,
        srcH: Int,
        dstH: Int
    ): IntArray {
        val dst = IntArray(w * dstH)
        val scale = srcH.toDouble() / dstH.toDouble()

        val sumA = FloatArray(w)
        val sumR = FloatArray(w)
        val sumG = FloatArray(w)
        val sumB = FloatArray(w)

        for (dy in 0 until dstH) {
            val top = dy * scale
            val bottom = (dy + 1) * scale
            val sy0 = floor(top).toInt().coerceIn(0, srcH - 1)
            val sy1 = (ceil(bottom).toInt() - 1).coerceIn(sy0, srcH - 1)

            sumA.fill(0f)
            sumR.fill(0f)
            sumG.fill(0f)
            sumB.fill(0f)
            var totalW = 0f

            for (sy in sy0..sy1) {
                val weight = when {
                    sy0 == sy1 -> (bottom - top).toFloat()
                    sy == sy0 -> ((sy0 + 1) - top).toFloat().coerceIn(0f, 1f)
                    sy == sy1 -> (bottom - sy1).toFloat().coerceIn(0f, 1f)
                    else -> 1f
                }
                if (weight <= 0f) continue
                totalW += weight
                val rowOff = sy * w
                for (x in 0 until w) {
                    val px = src[rowOff + x]
                    val a = ((px ushr 24) and 0xFF) / 255f
                    val wa = weight * a
                    sumA[x] += wa
                    sumR[x] += ((px ushr 16) and 0xFF) * wa
                    sumG[x] += ((px ushr 8) and 0xFF) * wa
                    sumB[x] += (px and 0xFF) * wa
                }
            }

            val dstRow = dy * w
            for (x in 0 until w) {
                dst[dstRow + x] = packPremultiplied(sumA[x], sumR[x], sumG[x], sumB[x], totalW)
            }
        }
        return dst
    }

    private fun bilinearHorizontal(src: IntArray, srcW: Int, srcH: Int, dstW: Int): IntArray {
        val dst = IntArray(dstW * srcH)
        val ratio = srcW.toFloat() / dstW.toFloat()
        for (y in 0 until srcH) {
            val srcRow = y * srcW
            val dstRow = y * dstW
            for (dx in 0 until dstW) {
                val sx = ((dx + 0.5f) * ratio - 0.5f).coerceIn(0f, (srcW - 1).toFloat())
                val x0 = floor(sx).toInt()
                val x1 = min(x0 + 1, srcW - 1)
                val f = sx - x0
                dst[dstRow + dx] = lerpPremultiplied(src[srcRow + x0], src[srcRow + x1], f)
            }
        }
        return dst
    }

    private fun bilinearVertical(src: IntArray, w: Int, srcH: Int, dstH: Int): IntArray {
        val dst = IntArray(w * dstH)
        val ratio = srcH.toFloat() / dstH.toFloat()
        for (dy in 0 until dstH) {
            val sy = ((dy + 0.5f) * ratio - 0.5f).coerceIn(0f, (srcH - 1).toFloat())
            val y0 = floor(sy).toInt()
            val y1 = min(y0 + 1, srcH - 1)
            val f = sy - y0
            val r0 = y0 * w
            val r1 = y1 * w
            val dstRow = dy * w
            for (x in 0 until w) {
                dst[dstRow + x] = lerpPremultiplied(src[r0 + x], src[r1 + x], f)
            }
        }
        return dst
    }

    private fun packPremultiplied(
        sumA: Float,
        sumR: Float,
        sumG: Float,
        sumB: Float,
        totalW: Float
    ): Int {
        if (totalW <= 0f || sumA <= 1e-5f) return Color.TRANSPARENT
        val outA = ((sumA / totalW) * 255f).roundToInt().coerceIn(0, 255)
        if (outA == 0) return Color.TRANSPARENT
        val invA = 1f / sumA
        val outR = (sumR * invA).roundToInt().coerceIn(0, 255)
        val outG = (sumG * invA).roundToInt().coerceIn(0, 255)
        val outB = (sumB * invA).roundToInt().coerceIn(0, 255)
        return Color.argb(outA, outR, outG, outB)
    }

    private fun lerpPremultiplied(p0: Int, p1: Int, t: Float): Int {
        val w0 = 1f - t
        val a0 = ((p0 ushr 24) and 0xFF) / 255f
        val a1 = ((p1 ushr 24) and 0xFF) / 255f
        val wa0 = w0 * a0
        val wa1 = t * a1
        val sumA = wa0 + wa1
        if (sumA <= 1e-5f) return Color.TRANSPARENT
        val outA = (sumA * 255f).roundToInt().coerceIn(0, 255)
        val invA = 1f / sumA
        val r = (((p0 ushr 16) and 0xFF) * wa0 + ((p1 ushr 16) and 0xFF) * wa1) * invA
        val g = (((p0 ushr 8) and 0xFF) * wa0 + ((p1 ushr 8) and 0xFF) * wa1) * invA
        val b = ((p0 and 0xFF) * wa0 + (p1 and 0xFF) * wa1) * invA
        return Color.argb(
            outA,
            r.roundToInt().coerceIn(0, 255),
            g.roundToInt().coerceIn(0, 255),
            b.roundToInt().coerceIn(0, 255)
        )
    }

    /**
     * Gentle 3×3 unsharp mask (`amount = 0.35f`) for small icon targets (`<= 128 px`) so edges and
     * thin lines remain sharp without introducing harsh halo artifacts.
     */
    private fun applyLightUnsharpMask(src: Bitmap, amount: Float = 0.35f): Bitmap {
        val w = src.width
        val h = src.height
        if (w < 3 || h < 3) return src.copy(Bitmap.Config.ARGB_8888, false)

        val pixels = IntArray(w * h)
        src.getPixels(pixels, 0, w, 0, 0, w, h)
        val out = pixels.copyOf()

        for (y in 1 until h - 1) {
            val row = y * w
            val prev = (y - 1) * w
            val next = (y + 1) * w
            for (x in 1 until w - 1) {
                val center = pixels[row + x]
                val a = (center ushr 24) and 0xFF
                if (a < 16) continue

                val cR = (center ushr 16) and 0xFF
                val cG = (center ushr 8) and 0xFF
                val cB = center and 0xFF

                // 4-neighbor average blur (clean, fast, zero diagonal ringing)
                val n1 = pixels[prev + x]
                val n2 = pixels[next + x]
                val n3 = pixels[row + x - 1]
                val n4 = pixels[row + x + 1]

                // Skip sharpening across alpha transparency cliffs to avoid dark/white fringe halos
                val minNeighborA = min(
                    min((n1 ushr 24) and 0xFF, (n2 ushr 24) and 0xFF),
                    min((n3 ushr 24) and 0xFF, (n4 ushr 24) and 0xFF)
                )
                if (minNeighborA < 180) continue

                val avgR = (((n1 ushr 16) and 0xFF) + ((n2 ushr 16) and 0xFF) + ((n3 ushr 16) and 0xFF) + ((n4 ushr 16) and 0xFF)) * 0.25f
                val avgG = (((n1 ushr 8) and 0xFF) + ((n2 ushr 8) and 0xFF) + ((n3 ushr 8) and 0xFF) + ((n4 ushr 8) and 0xFF)) * 0.25f
                val avgB = ((n1 and 0xFF) + (n2 and 0xFF) + (n3 and 0xFF) + (n4 and 0xFF)) * 0.25f

                val sR = (cR + (cR - avgR) * amount).roundToInt().coerceIn(0, 255)
                val sG = (cG + (cG - avgG) * amount).roundToInt().coerceIn(0, 255)
                val sB = (cB + (cB - avgB) * amount).roundToInt().coerceIn(0, 255)
                out[row + x] = Color.argb(a, sR, sG, sB)
            }
        }

        return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply {
            setPixels(out, 0, w, 0, 0, w, h)
        }
    }

    private fun ensureArgb8888(source: Bitmap): Bitmap {
        return if (source.config == Bitmap.Config.ARGB_8888) {
            source
        } else {
            source.copy(Bitmap.Config.ARGB_8888, false)
        }
    }
}
