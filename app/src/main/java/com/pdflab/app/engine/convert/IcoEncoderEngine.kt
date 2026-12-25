package com.pdflab.app.engine.convert

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import com.pdflab.app.engine.image.HighQualityScaler
import com.pdflab.app.engine.image.ImageEngine
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.min
import kotlin.math.roundToInt

enum class IcoScaleMode {
    CENTER_FIT_PAD,
    CENTER_CROP
}

enum class IcoSizePreset(val sizes: List<Int>, val label: String) {
    MULTI_BUNDLE(listOf(256, 128, 64, 48, 32, 16), "Multi (256 → 16 px)"),
    SIZE_256(listOf(256), "256×256"),
    SIZE_128(listOf(128), "128×128"),
    SIZE_64(listOf(64), "64×64"),
    SIZE_32(listOf(32), "32×32")
}

data class IcoEncodeOptions(
    val preset: IcoSizePreset = IcoSizePreset.MULTI_BUNDLE,
    val scaleMode: IcoScaleMode = IcoScaleMode.CENTER_FIT_PAD
)

data class IcoEncodeResult(
    val sizes: List<Int>,
    val outputBytes: Long
)

/**
 * Pure Kotlin Windows ICO binary encoder.
 * Writes a spec-compliant little-endian ICONDIR (6 bytes) + N ICONDIRENTRY records (16 bytes each)
 * sorted descending by size so 256×256 is always Entry #0 for crisp gallery/viewer previews,
 * referencing lossless PNG-encoded 32-bit RGBA icon frames downscaled via [HighQualityScaler].
 */
object IcoEncoderEngine {

    suspend fun convertToIco(
        inputImage: File,
        options: IcoEncodeOptions,
        outputIco: File,
        onProgress: (Float) -> Unit = {}
    ): IcoEncodeResult {
        currentCoroutineContext().ensureActive()
        onProgress(0.12f)
        // Decode at full native resolution (respecting EXIF orientation) without aggressive shrinking
        val src = ImageEngine.decodeImage(inputImage, maxDimension = 8192)
        try {
            // Always emit frames largest-first (e.g. 256 -> 16) so viewers preview the sharpest frame
            val orderedSizes = options.preset.sizes.distinct().sortedDescending()
            val frames = mutableListOf<Pair<Int, ByteArray>>()
            orderedSizes.forEachIndexed { idx, size ->
                currentCoroutineContext().ensureActive()
                val square = renderSquareIcon(src, size, options.scaleMode)
                try {
                    val baos = ByteArrayOutputStream()
                    square.compress(Bitmap.CompressFormat.PNG, 100, baos)
                    frames += size to baos.toByteArray()
                } finally {
                    square.recycle()
                }
                onProgress(0.12f + ((idx + 1).toFloat() / orderedSizes.size.toFloat()) * 0.78f)
            }

            currentCoroutineContext().ensureActive()
            val icoBytes = buildIcoBinary(frames)
            outputIco.writeBytes(icoBytes)
            onProgress(1f)
            return IcoEncodeResult(sizes = orderedSizes, outputBytes = outputIco.length())
        } finally {
            src.recycle()
        }
    }

    /**
     * Renders [src] into a transparent [size]×[size] `ARGB_8888` square bitmap using
     * [HighQualityScaler] area-average downsampling (plus light sharpening for targets `<= 128 px`)
     * without stretching or bilinear blur.
     */
    fun renderSquareIcon(src: Bitmap, size: Int, scaleMode: IcoScaleMode): Bitmap {
        val target = size.coerceIn(16, 256)
        val sw = src.width.coerceAtLeast(1)
        val sh = src.height.coerceAtLeast(1)
        val sharpenSmall = target <= 128

        return when (scaleMode) {
            IcoScaleMode.CENTER_CROP -> {
                val side = min(sw, sh)
                val x = (sw - side) / 2
                val y = (sh - side) / 2
                val cropped = if (sw == side && sh == side) {
                    src
                } else {
                    Bitmap.createBitmap(src, x, y, side, side)
                }
                try {
                    val scaled = HighQualityScaler.scale(
                        source = cropped,
                        dstWidth = target,
                        dstHeight = target,
                        sharpenSmallTarget = sharpenSmall
                    )
                    if (scaled === src) {
                        src.copy(Bitmap.Config.ARGB_8888, false)
                    } else if (scaled === cropped) {
                        // Detach copy so finally block can safely recycle cropped
                        scaled.copy(Bitmap.Config.ARGB_8888, false)
                    } else {
                        scaled
                    }
                } finally {
                    if (cropped !== src) cropped.recycle()
                }
            }

            IcoScaleMode.CENTER_FIT_PAD -> {
                val scale = min(target.toFloat() / sw.toFloat(), target.toFloat() / sh.toFloat())
                val drawW = (sw * scale).roundToInt().coerceIn(1, target)
                val drawH = (sh * scale).roundToInt().coerceIn(1, target)
                val scaled = HighQualityScaler.scale(
                    source = src,
                    dstWidth = drawW,
                    dstHeight = drawH,
                    sharpenSmallTarget = sharpenSmall
                )
                try {
                    val out = Bitmap.createBitmap(target, target, Bitmap.Config.ARGB_8888)
                    out.eraseColor(Color.TRANSPARENT)
                    val left = (target - scaled.width) / 2f
                    val top = (target - scaled.height) / 2f
                    Canvas(out).drawBitmap(scaled, left, top, null)
                    out
                } finally {
                    if (scaled !== src) scaled.recycle()
                }
            }
        }
    }

    /**
     * Encodes `(sizePx, pngBytes)` frames into a valid Windows ICO binary blob, strictly ordered
     * descending by icon size so the largest (e.g. 256×256) frame is always Entry #0.
     */
    fun buildIcoBinary(frames: List<Pair<Int, ByteArray>>): ByteArray {
        require(frames.isNotEmpty()) { "ICO requires at least one frame" }
        val sortedFrames = frames.sortedByDescending { it.first }
        val headerSize = 6
        val dirEntrySize = 16
        val totalHeader = headerSize + sortedFrames.size * dirEntrySize
        val totalPayload = sortedFrames.sumOf { it.second.size }
        val buf = ByteBuffer.allocate(totalHeader + totalPayload).order(ByteOrder.LITTLE_ENDIAN)

        // ICONDIR
        buf.putShort(0) // Reserved (must be 0)
        buf.putShort(1) // Image type: 1 = ICO
        buf.putShort(sortedFrames.size.toShort())

        // ICONDIRENTRY list (largest frame first)
        var offset = totalHeader
        for ((size, pngBytes) in sortedFrames) {
            val dimByte: Byte = if (size >= 256) 0 else size.toByte()
            buf.put(dimByte) // Width (0 encodes 256)
            buf.put(dimByte) // Height (0 encodes 256)
            buf.put(0) // Color palette count (0 for PNG/truecolor)
            buf.put(0) // Reserved
            buf.putShort(1) // Color planes
            buf.putShort(32) // Bits per pixel (32-bit RGBA)
            buf.putInt(pngBytes.size) // Size of PNG payload in bytes
            buf.putInt(offset) // Offset from start of file
            offset += pngBytes.size
        }

        // Frame payloads
        for ((_, pngBytes) in sortedFrames) {
            buf.put(pngBytes)
        }

        return buf.array()
    }
}
