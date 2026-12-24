package com.pdflab.app.engine.image

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Build
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.exifinterface.media.ExifInterface
import com.pdflab.app.engine.pdf.PdfCoreEngine
import com.pdflab.app.engine.pdf.WatermarkPosition
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

enum class OutputImageFormat(val extension: String, val mimeType: String) {
    JPEG("jpg", "image/jpeg"),
    PNG("png", "image/png"),
    WEBP("webp", "image/webp")
}

enum class ResizeMode {
    PERCENT,
    EXACT,
    MAX_EDGE
}

data class ResizeOptions(
    val mode: ResizeMode = ResizeMode.PERCENT,
    val percent: Int = 50,
    val targetWidth: Int = 1080,
    val targetHeight: Int = 1080,
    val keepAspect: Boolean = true,
    val maxEdge: Int = 1600,
    val format: OutputImageFormat = OutputImageFormat.JPEG,
    val quality: Int = 90
)

data class NormalizedCropRect(
    val left: Float = 0.1f,
    val top: Float = 0.1f,
    val right: Float = 0.9f,
    val bottom: Float = 0.9f
)

data class BatchImageOptions(
    val format: OutputImageFormat = OutputImageFormat.JPEG,
    val quality: Int = 82,
    val maxEdge: Int? = null,
    val stripExif: Boolean = true
)

data class ImageWatermarkOptions(
    val text: String = "",
    val overlayImage: File? = null,
    val opacity: Float = 0.35f,
    val rotationDegrees: Float = -25f,
    val position: WatermarkPosition = WatermarkPosition.BOTTOM_END,
    val format: OutputImageFormat = OutputImageFormat.JPEG,
    val quality: Int = 90
)

enum class CollageAspect(val ratioW: Int, val ratioH: Int, val label: String) {
    SQUARE(1, 1, "1:1"),
    PORTRAIT(4, 5, "4:5"),
    LANDSCAPE(16, 9, "16:9")
}

data class CollageOptions(
    val spacingPx: Int = 16,
    val backgroundColor: Int = Color.WHITE,
    val aspect: CollageAspect = CollageAspect.SQUARE,
    val outputWidth: Int = 1800,
    val format: OutputImageFormat = OutputImageFormat.JPEG,
    val quality: Int = 90
)

data class ImageSizeSummary(
    val originalBytes: Long,
    val outputBytes: Long,
    val width: Int,
    val height: Int
)

object ImageEngine {

    /**
     * Decodes JPG/PNG/WEBP (and HEIC natively on API 28+) with EXIF orientation applied
     * and safe downsampling so large photos never OOM.
     */
    fun decodeImage(file: File, maxDimension: Int = 4096): Bitmap {
        val ext = file.extension.lowercase()
        if ((ext == "heic" || ext == "heif") && Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
            throw UnsupportedOperationException(
                "HEIC decoding requires Android 9 (API 28) or newer."
            )
        }

        if ((ext == "heic" || ext == "heif") && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val source = ImageDecoder.createSource(file)
            return ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val longest = max(info.size.width, info.size.height).coerceAtLeast(1)
                if (longest > maxDimension) {
                    val scale = maxDimension.toFloat() / longest.toFloat()
                    decoder.setTargetSize(
                        (info.size.width * scale).roundToInt().coerceAtLeast(1),
                        (info.size.height * scale).roundToInt().coerceAtLeast(1)
                    )
                }
            }
        }

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        val longest = max(bounds.outWidth, bounds.outHeight).coerceAtLeast(1)
        var sample = 1
        while (longest / (sample * 2) >= maxDimension) {
            sample *= 2
        }
        val decoded = BitmapFactory.decodeFile(
            file.absolutePath,
            BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
        ) ?: error("Unable to decode image: ${file.name}")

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
        val oriented = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
        if (oriented !== decoded) decoded.recycle()
        return oriented
    }

    fun encodeBitmap(
        bitmap: Bitmap,
        format: OutputImageFormat,
        quality: Int,
        output: File
    ) {
        val toEncode = if (format == OutputImageFormat.JPEG && bitmap.hasAlpha()) {
            flattenOnWhite(bitmap)
        } else {
            bitmap
        }
        try {
            output.outputStream().use { out ->
                toEncode.compress(compressFormatFor(format), quality.coerceIn(1, 100), out)
            }
        } finally {
            if (toEncode !== bitmap) toEncode.recycle()
        }
    }

    suspend fun convert(
        input: File,
        format: OutputImageFormat,
        quality: Int,
        output: File,
        onProgress: (Float) -> Unit = {}
    ): ImageSizeSummary {
        currentCoroutineContext().ensureActive()
        onProgress(0.25f)
        val bmp = decodeImage(input)
        try {
            currentCoroutineContext().ensureActive()
            onProgress(0.65f)
            encodeBitmap(bmp, format, quality, output)
            onProgress(1f)
            return ImageSizeSummary(input.length(), output.length(), bmp.width, bmp.height)
        } finally {
            bmp.recycle()
        }
    }

    suspend fun compress(
        input: File,
        format: OutputImageFormat,
        quality: Int,
        maxEdge: Int?,
        output: File,
        onProgress: (Float) -> Unit = {}
    ): ImageSizeSummary {
        currentCoroutineContext().ensureActive()
        onProgress(0.25f)
        val decoded = decodeImage(input, maxDimension = maxEdge ?: 4096)
        val finalBmp = if (maxEdge != null && max(decoded.width, decoded.height) > maxEdge) {
            scaleToMaxEdge(decoded, maxEdge).also { if (it !== decoded) decoded.recycle() }
        } else {
            decoded
        }
        try {
            currentCoroutineContext().ensureActive()
            onProgress(0.7f)
            encodeBitmap(finalBmp, format, quality, output)
            onProgress(1f)
            return ImageSizeSummary(input.length(), output.length(), finalBmp.width, finalBmp.height)
        } finally {
            finalBmp.recycle()
        }
    }

    suspend fun resize(
        input: File,
        options: ResizeOptions,
        output: File,
        onProgress: (Float) -> Unit = {}
    ): ImageSizeSummary {
        currentCoroutineContext().ensureActive()
        onProgress(0.2f)
        val src = decodeImage(input)
        val (dstW, dstH) = computeTargetSize(src.width, src.height, options)
        val scaled = Bitmap.createScaledBitmap(src, dstW, dstH, true)
        if (scaled !== src) src.recycle()
        try {
            currentCoroutineContext().ensureActive()
            onProgress(0.7f)
            encodeBitmap(scaled, options.format, options.quality, output)
            onProgress(1f)
            return ImageSizeSummary(input.length(), output.length(), scaled.width, scaled.height)
        } finally {
            scaled.recycle()
        }
    }

    suspend fun crop(
        input: File,
        rect: NormalizedCropRect,
        format: OutputImageFormat,
        quality: Int,
        output: File,
        onProgress: (Float) -> Unit = {}
    ): ImageSizeSummary {
        currentCoroutineContext().ensureActive()
        onProgress(0.25f)
        val src = decodeImage(input)
        val x = (rect.left.coerceIn(0f, 0.98f) * src.width).roundToInt()
        val y = (rect.top.coerceIn(0f, 0.98f) * src.height).roundToInt()
        val right = (rect.right.coerceIn(rect.left + 0.02f, 1f) * src.width).roundToInt()
        val bottom = (rect.bottom.coerceIn(rect.top + 0.02f, 1f) * src.height).roundToInt()
        val w = (right - x).coerceIn(1, src.width - x)
        val h = (bottom - y).coerceIn(1, src.height - y)
        val cropped = Bitmap.createBitmap(src, x, y, w, h)
        src.recycle()
        try {
            currentCoroutineContext().ensureActive()
            onProgress(0.75f)
            encodeBitmap(cropped, format, quality, output)
            onProgress(1f)
            return ImageSizeSummary(input.length(), output.length(), cropped.width, cropped.height)
        } finally {
            cropped.recycle()
        }
    }

    suspend fun rotateFlip(
        input: File,
        rotationDegrees: Int,
        flipHorizontal: Boolean,
        flipVertical: Boolean,
        format: OutputImageFormat,
        quality: Int,
        output: File,
        onProgress: (Float) -> Unit = {}
    ): ImageSizeSummary {
        currentCoroutineContext().ensureActive()
        onProgress(0.25f)
        val src = decodeImage(input)
        val matrix = Matrix().apply {
            if (rotationDegrees % 360 != 0) postRotate(rotationDegrees.toFloat())
            val sx = if (flipHorizontal) -1f else 1f
            val sy = if (flipVertical) -1f else 1f
            if (sx != 1f || sy != 1f) postScale(sx, sy)
        }
        val transformed = Bitmap.createBitmap(src, 0, 0, src.width, src.height, matrix, true)
        if (transformed !== src) src.recycle()
        try {
            currentCoroutineContext().ensureActive()
            onProgress(0.75f)
            encodeBitmap(transformed, format, quality, output)
            onProgress(1f)
            return ImageSizeSummary(input.length(), output.length(), transformed.width, transformed.height)
        } finally {
            transformed.recycle()
        }
    }

    suspend fun batchProcess(
        inputs: List<File>,
        options: BatchImageOptions,
        workDir: File,
        outputZip: File,
        onProgress: (Float) -> Unit = {}
    ): Int {
        require(inputs.isNotEmpty()) { "Select at least one image" }
        val outDir = File(workDir, "batch_images").apply { mkdirs() }
        val outputs = mutableListOf<File>()
        inputs.forEachIndexed { idx, file ->
            currentCoroutineContext().ensureActive()
            val baseName = file.nameWithoutExtension.ifBlank { "image_${idx + 1}" }
            val outFile = File(outDir, "${baseName}_${idx + 1}.${options.format.extension}")
            val decoded = decodeImage(file, maxDimension = options.maxEdge ?: 4096)
            val resized = if (options.maxEdge != null && max(decoded.width, decoded.height) > options.maxEdge) {
                scaleToMaxEdge(decoded, options.maxEdge).also { if (it !== decoded) decoded.recycle() }
            } else {
                decoded
            }
            try {
                // Pixel re-encoding also cleanly omits all EXIF metadata
                encodeBitmap(resized, options.format, options.quality, outFile)
                outputs += outFile
            } finally {
                resized.recycle()
            }
            onProgress(((idx + 1).toFloat() / inputs.size.toFloat()) * 0.85f)
        }
        PdfCoreEngine.zipFiles(outputs, outputZip)
        onProgress(1f)
        return outputs.size
    }

    fun inspectExif(file: File): Map<String, String> {
        val result = linkedMapOf<String, String>()
        runCatching {
            val exif = ExifInterface(file.absolutePath)
            val interesting = listOf(
                ExifInterface.TAG_MAKE to "Camera make",
                ExifInterface.TAG_MODEL to "Camera model",
                ExifInterface.TAG_DATETIME_ORIGINAL to "Date taken",
                ExifInterface.TAG_GPS_LATITUDE to "GPS latitude",
                ExifInterface.TAG_GPS_LONGITUDE to "GPS longitude",
                ExifInterface.TAG_SOFTWARE to "Software",
                ExifInterface.TAG_ARTIST to "Author"
            )
            for ((tag, label) in interesting) {
                val value = exif.getAttribute(tag)
                if (!value.isNullOrBlank()) {
                    result[label] = value
                }
            }
        }
        return result
    }

    /**
     * Re-encodes pixels cleanly (preserving visual orientation) so zero EXIF/GPS/XMP tags survive.
     */
    suspend fun stripExif(
        input: File,
        output: File,
        format: OutputImageFormat = OutputImageFormat.JPEG,
        quality: Int = 95,
        onProgress: (Float) -> Unit = {}
    ): ImageSizeSummary {
        currentCoroutineContext().ensureActive()
        onProgress(0.3f)
        val bmp = decodeImage(input)
        try {
            currentCoroutineContext().ensureActive()
            onProgress(0.75f)
            encodeBitmap(bmp, format, quality, output)
            onProgress(1f)
            return ImageSizeSummary(input.length(), output.length(), bmp.width, bmp.height)
        } finally {
            bmp.recycle()
        }
    }

    suspend fun watermark(
        input: File,
        options: ImageWatermarkOptions,
        typeface: Typeface? = null,
        output: File,
        onProgress: (Float) -> Unit = {}
    ): ImageSizeSummary {
        require(options.text.isNotBlank() || options.overlayImage != null) {
            "Enter watermark text or select an image"
        }
        currentCoroutineContext().ensureActive()
        onProgress(0.2f)
        val base = decodeImage(input)
        val mutable = base.copy(Bitmap.Config.ARGB_8888, true)
        base.recycle()

        val stamp = if (options.overlayImage != null) {
            decodeImage(options.overlayImage, maxDimension = 1000)
        } else {
            renderWatermarkText(
                text = options.text,
                fontSizePx = (min(mutable.width, mutable.height) * 0.08f).coerceIn(28f, 160f),
                typeface = typeface
            )
        }

        try {
            val canvas = Canvas(mutable)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                alpha = (options.opacity.coerceIn(0.05f, 1f) * 255).roundToInt()
            }
            val targetW = mutable.width * if (options.position == WatermarkPosition.TILED) 0.30f else 0.45f
            val scale = targetW / stamp.width.coerceAtLeast(1).toFloat()
            val drawW = stamp.width * scale
            val drawH = stamp.height * scale

            fun drawAt(cx: Float, cy: Float, angle: Float, w: Float, h: Float) {
                canvas.save()
                canvas.translate(cx, cy)
                canvas.rotate(angle)
                val dst = RectF(-w / 2f, -h / 2f, w / 2f, h / 2f)
                canvas.drawBitmap(stamp, null, dst, paint)
                canvas.restore()
            }

            when (options.position) {
                WatermarkPosition.CENTER -> {
                    drawAt(mutable.width / 2f, mutable.height / 2f, options.rotationDegrees, drawW, drawH)
                }

                WatermarkPosition.BOTTOM_END -> {
                    val margin = min(mutable.width, mutable.height) * 0.04f
                    val smallW = drawW * 0.72f
                    val smallH = drawH * 0.72f
                    drawAt(
                        mutable.width - smallW / 2f - margin,
                        mutable.height - smallH / 2f - margin,
                        0f,
                        smallW,
                        smallH
                    )
                }

                WatermarkPosition.TILED -> {
                    val cols = 2
                    val rows = 3
                    for (r in 0 until rows) {
                        for (c in 0 until cols) {
                            drawAt(
                                mutable.width * ((c + 0.5f) / cols),
                                mutable.height * ((r + 0.5f) / rows),
                                options.rotationDegrees,
                                drawW,
                                drawH
                            )
                        }
                    }
                }
            }

            currentCoroutineContext().ensureActive()
            onProgress(0.75f)
            encodeBitmap(mutable, options.format, options.quality, output)
            onProgress(1f)
            return ImageSizeSummary(input.length(), output.length(), mutable.width, mutable.height)
        } finally {
            stamp.recycle()
            mutable.recycle()
        }
    }

    suspend fun collage(
        inputs: List<File>,
        options: CollageOptions,
        output: File,
        onProgress: (Float) -> Unit = {}
    ): ImageSizeSummary {
        require(inputs.size in 2..9) { "Select between 2 and 9 images for a collage" }
        val count = inputs.size
        val cols = ceil(sqrt(count.toDouble())).toInt()
        val rows = ceil(count.toDouble() / cols.toDouble()).toInt()
        val outW = options.outputWidth.coerceIn(600, 3200)
        val outH = (outW * options.aspect.ratioH.toFloat() / options.aspect.ratioW.toFloat()).roundToInt()
        val gap = options.spacingPx.coerceIn(0, 80)

        val cellW = ((outW - gap * (cols + 1)) / cols).coerceAtLeast(32)
        val cellH = ((outH - gap * (rows + 1)) / rows).coerceAtLeast(32)

        val canvasBmp = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(canvasBmp)
        canvas.drawColor(options.backgroundColor)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

        try {
            inputs.forEachIndexed { idx, file ->
                currentCoroutineContext().ensureActive()
                val bmp = decodeImage(file, maxDimension = max(cellW, cellH) * 2)
                try {
                    val r = idx / cols
                    val c = idx % cols
                    val left = gap + c * (cellW + gap)
                    val top = gap + r * (cellH + gap)
                    val dst = Rect(left, top, left + cellW, top + cellH)
                    val srcRect = centerCropRect(bmp.width, bmp.height, cellW, cellH)
                    canvas.drawBitmap(bmp, srcRect, dst, paint)
                } finally {
                    bmp.recycle()
                }
                onProgress(((idx + 1).toFloat() / count.toFloat()) * 0.85f)
            }
            encodeBitmap(canvasBmp, options.format, options.quality, output)
            onProgress(1f)
            return ImageSizeSummary(
                originalBytes = inputs.sumOf { it.length() },
                outputBytes = output.length(),
                width = outW,
                height = outH
            )
        } finally {
            canvasBmp.recycle()
        }
    }

    private fun computeTargetSize(srcW: Int, srcH: Int, options: ResizeOptions): Pair<Int, Int> {
        return when (options.mode) {
            ResizeMode.PERCENT -> {
                val scale = options.percent.coerceIn(5, 300) / 100f
                (srcW * scale).roundToInt().coerceAtLeast(1) to (srcH * scale).roundToInt().coerceAtLeast(1)
            }

            ResizeMode.MAX_EDGE -> {
                val longest = max(srcW, srcH).coerceAtLeast(1)
                val limit = options.maxEdge.coerceIn(64, 8000)
                if (longest <= limit) srcW to srcH
                else {
                    val scale = limit.toFloat() / longest.toFloat()
                    (srcW * scale).roundToInt().coerceAtLeast(1) to (srcH * scale).roundToInt().coerceAtLeast(1)
                }
            }

            ResizeMode.EXACT -> {
                val w = options.targetWidth.coerceIn(1, 8000)
                val h = if (options.keepAspect) {
                    (w.toFloat() * srcH.toFloat() / srcW.coerceAtLeast(1).toFloat()).roundToInt().coerceAtLeast(1)
                } else {
                    options.targetHeight.coerceIn(1, 8000)
                }
                w to h
            }
        }
    }

    private fun scaleToMaxEdge(src: Bitmap, maxEdge: Int): Bitmap {
        val longest = max(src.width, src.height)
        if (longest <= maxEdge) return src
        val scale = maxEdge.toFloat() / longest.toFloat()
        return Bitmap.createScaledBitmap(
            src,
            (src.width * scale).roundToInt().coerceAtLeast(1),
            (src.height * scale).roundToInt().coerceAtLeast(1),
            true
        )
    }

    private fun centerCropRect(srcW: Int, srcH: Int, dstW: Int, dstH: Int): Rect {
        val srcRatio = srcW.toFloat() / srcH.coerceAtLeast(1).toFloat()
        val dstRatio = dstW.toFloat() / dstH.coerceAtLeast(1).toFloat()
        return if (srcRatio > dstRatio) {
            val cropW = (srcH * dstRatio).roundToInt().coerceIn(1, srcW)
            val left = (srcW - cropW) / 2
            Rect(left, 0, left + cropW, srcH)
        } else {
            val cropH = (srcW / dstRatio).roundToInt().coerceIn(1, srcH)
            val top = (srcH - cropH) / 2
            Rect(0, top, srcW, top + cropH)
        }
    }

    private fun renderWatermarkText(text: String, fontSizePx: Float, typeface: Typeface?): Bitmap {
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            setShadowLayer(4f, 2f, 2f, Color.argb(140, 0, 0, 0))
            textSize = fontSizePx
            if (typeface != null) this.typeface = typeface
        }
        val maxLineW = text.lines().maxOfOrNull { paint.measureText(it) }?.coerceAtLeast(64f) ?: 200f
        val pad = 28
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

    private fun flattenOnWhite(src: Bitmap): Bitmap {
        val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(Color.WHITE)
        canvas.drawBitmap(src, 0f, 0f, null)
        return out
    }

    @Suppress("DEPRECATION")
    private fun compressFormatFor(format: OutputImageFormat): Bitmap.CompressFormat {
        return when (format) {
            OutputImageFormat.PNG -> Bitmap.CompressFormat.PNG
            OutputImageFormat.JPEG -> Bitmap.CompressFormat.JPEG
            OutputImageFormat.WEBP -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                Bitmap.CompressFormat.WEBP_LOSSY
            } else {
                Bitmap.CompressFormat.WEBP
            }
        }
    }
}
