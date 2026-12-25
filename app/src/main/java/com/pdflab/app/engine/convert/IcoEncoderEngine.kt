package com.pdflab.app.engine.convert

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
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
    SIZE_32(listOf(32), "32×32"),
    SIZE_64(listOf(64), "64×64"),
    SIZE_128(listOf(128), "128×128"),
    SIZE_256(listOf(256), "256×256"),
    MULTI_BUNDLE(listOf(16, 32, 48, 64, 128, 256), "Multi (16–256 px)")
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
 * referencing embedded PNG-encoded 32-bit RGBA icon frames.
 */
object IcoEncoderEngine {

    suspend fun convertToIco(
        inputImage: File,
        options: IcoEncodeOptions,
        outputIco: File,
        onProgress: (Float) -> Unit = {}
    ): IcoEncodeResult {
        currentCoroutineContext().ensureActive()
        onProgress(0.15f)
        val src = ImageEngine.decodeImage(inputImage, maxDimension = 2048)
        try {
            val frames = mutableListOf<Pair<Int, ByteArray>>()
            val sizes = options.preset.sizes
            sizes.forEachIndexed { idx, size ->
                currentCoroutineContext().ensureActive()
                val square = renderSquareIcon(src, size, options.scaleMode)
                try {
                    val baos = ByteArrayOutputStream()
                    square.compress(Bitmap.CompressFormat.PNG, 100, baos)
                    frames += size to baos.toByteArray()
                } finally {
                    square.recycle()
                }
                onProgress(0.15f + ((idx + 1).toFloat() / sizes.size.toFloat()) * 0.7f)
            }

            currentCoroutineContext().ensureActive()
            val icoBytes = buildIcoBinary(frames)
            outputIco.writeBytes(icoBytes)
            onProgress(1f)
            return IcoEncodeResult(sizes = sizes, outputBytes = outputIco.length())
        } finally {
            src.recycle()
        }
    }

    /**
     * Renders [src] into a transparent [size]×[size] ARGB_8888 square bitmap without stretching.
     */
    fun renderSquareIcon(src: Bitmap, size: Int, scaleMode: IcoScaleMode): Bitmap {
        val target = size.coerceIn(16, 256)
        val out = Bitmap.createBitmap(target, target, Bitmap.Config.ARGB_8888)
        out.eraseColor(Color.TRANSPARENT)
        val canvas = Canvas(out)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

        val sw = src.width.coerceAtLeast(1)
        val sh = src.height.coerceAtLeast(1)

        when (scaleMode) {
            IcoScaleMode.CENTER_FIT_PAD -> {
                val scale = min(target.toFloat() / sw.toFloat(), target.toFloat() / sh.toFloat())
                val drawW = sw * scale
                val drawH = sh * scale
                val left = (target - drawW) / 2f
                val top = (target - drawH) / 2f
                canvas.drawBitmap(src, null, RectF(left, top, left + drawW, top + drawH), paint)
            }

            IcoScaleMode.CENTER_CROP -> {
                val side = min(sw, sh)
                val x = (sw - side) / 2
                val y = (sh - side) / 2
                val srcRect = Rect(x, y, x + side, y + side)
                canvas.drawBitmap(src, srcRect, RectF(0f, 0f, target.toFloat(), target.toFloat()), paint)
            }
        }
        return out
    }

    /**
     * Encodes (sizePx, pngBytes) frames into a valid Windows ICO binary blob.
     */
    fun buildIcoBinary(frames: List<Pair<Int, ByteArray>>): ByteArray {
        require(frames.isNotEmpty()) { "ICO requires at least one frame" }
        val headerSize = 6
        val dirEntrySize = 16
        val totalHeader = headerSize + frames.size * dirEntrySize
        val totalPayload = frames.sumOf { it.second.size }
        val buf = ByteBuffer.allocate(totalHeader + totalPayload).order(ByteOrder.LITTLE_ENDIAN)

        // ICONDIR
        buf.putShort(0) // Reserved (must be 0)
        buf.putShort(1) // Image type: 1 = ICO
        buf.putShort(frames.size.toShort())

        // ICONDIRENTRY list
        var offset = totalHeader
        for ((size, pngBytes) in frames) {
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
        for ((_, pngBytes) in frames) {
            buf.put(pngBytes)
        }

        return buf.array()
    }
}
