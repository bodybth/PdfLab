package com.pdflab.app.engine.image

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.os.Build
import androidx.exifinterface.media.ExifInterface
import com.google.android.gms.common.moduleinstall.InstallStatusListener
import com.google.android.gms.common.moduleinstall.ModuleInstall
import com.google.android.gms.common.moduleinstall.ModuleInstallRequest
import com.google.android.gms.common.moduleinstall.ModuleInstallStatusUpdate
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.segmentation.subject.SubjectSegmentation
import com.google.mlkit.vision.segmentation.subject.SubjectSegmenterOptions
import com.pdflab.app.engine.convert.ZipCompressionLevel
import com.pdflab.app.engine.convert.ZipEngine
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.File
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

// ─────────────────────────────────────────────────────────────────────────────
// 1. Background Remover & ID Photo Maker (ML Kit Subject Segmentation)
// ─────────────────────────────────────────────────────────────────────────────

enum class BgOutputMode {
    TRANSPARENT_PNG,
    SOLID_BACKGROUND
}

enum class IdCropRatio(val ratioW: Float, val ratioH: Float) {
    ORIGINAL(0f, 0f),
    MM_35X45(35f, 45f),
    CM_4X6(4f, 6f),
    SQUARE_1X1(1f, 1f)
}

data class BgRemoveOptions(
    val mode: BgOutputMode = BgOutputMode.TRANSPARENT_PNG,
    val backgroundColorArgb: Int = Color.WHITE,
    val cropRatio: IdCropRatio = IdCropRatio.ORIGINAL,
    val featherRadius: Float = 0.08f,
    val format: OutputImageFormat = OutputImageFormat.PNG,
    val quality: Int = 95
)

enum class MlKitModuleProvisionState {
    IDLE,
    INSTALLING,
    READY,
    UNAVAILABLE
}

class SubjectSegmentationUnavailableException(
    message: String,
    cause: Throwable? = null
) : IllegalStateException(message, cause)

object ImageBgRemoveEngine {

    /**
     * Checks availability of the on-device ML Kit Subject Segmentation module via Google Play
     * Services [ModuleInstall] and triggers one-time provisioning cleanly if needed.
     * Invokes [onStateChange] with [MlKitModuleProvisionState.INSTALLING] while downloading so the
     * UI shows a calm progress notice instead of an error card, and resolves `true` once ready.
     */
    suspend fun ensureSubjectSegmentationModule(
        context: Context,
        onStateChange: (MlKitModuleProvisionState) -> Unit = {}
    ): Boolean {
        currentCoroutineContext().ensureActive()
        val segmenter = try {
            val opts = SubjectSegmenterOptions.Builder()
                .enableForegroundConfidenceMask()
                .build()
            SubjectSegmentation.getClient(opts)
        } catch (_: Throwable) {
            onStateChange(MlKitModuleProvisionState.UNAVAILABLE)
            return false
        }

        val moduleInstallClient = try {
            ModuleInstall.getClient(context.applicationContext)
        } catch (_: Throwable) {
            runCatching { segmenter.close() }
            onStateChange(MlKitModuleProvisionState.UNAVAILABLE)
            return false
        }

        try {
            val alreadyAvailable = runCatching {
                suspendCancellableCoroutine<Boolean> { cont ->
                    moduleInstallClient.areModulesAvailable(segmenter)
                        .addOnSuccessListener { resp ->
                            if (cont.isActive) cont.resume(resp.areModulesAvailable())
                        }
                        .addOnFailureListener {
                            if (cont.isActive) cont.resume(false)
                        }
                }
            }.getOrDefault(false)

            if (alreadyAvailable) {
                onStateChange(MlKitModuleProvisionState.READY)
                return true
            }

            currentCoroutineContext().ensureActive()
            onStateChange(MlKitModuleProvisionState.INSTALLING)

            val installed = runCatching {
                suspendCancellableCoroutine<Boolean> { cont ->
                    var registeredListener: InstallStatusListener? = null
                    fun finish(success: Boolean) {
                        registeredListener?.let { l ->
                            runCatching { moduleInstallClient.unregisterListener(l) }
                            registeredListener = null
                        }
                        if (cont.isActive) cont.resume(success)
                    }

                    val listener = InstallStatusListener { update ->
                        when (update.installState) {
                            ModuleInstallStatusUpdate.InstallState.STATE_COMPLETED -> finish(true)
                            ModuleInstallStatusUpdate.InstallState.STATE_FAILED,
                            ModuleInstallStatusUpdate.InstallState.STATE_CANCELED -> finish(false)
                            else -> Unit
                        }
                    }
                    registeredListener = listener
                    cont.invokeOnCancellation {
                        registeredListener?.let { l ->
                            runCatching { moduleInstallClient.unregisterListener(l) }
                            registeredListener = null
                        }
                    }

                    val request = ModuleInstallRequest.newBuilder()
                        .addApi(segmenter)
                        .setListener(listener)
                        .build()

                    moduleInstallClient.installModules(request)
                        .addOnSuccessListener { resp ->
                            if (resp.areModulesAlreadyInstalled()) {
                                finish(true)
                            }
                        }
                        .addOnFailureListener {
                            finish(false)
                        }
                }
            }.getOrDefault(false)

            onStateChange(
                if (installed) MlKitModuleProvisionState.READY else MlKitModuleProvisionState.UNAVAILABLE
            )
            return installed
        } finally {
            runCatching { segmenter.close() }
        }
    }

    /**
     * Runs on-device ML Kit Subject Segmentation and returns a width * height foreground
     * confidence mask in [0f..1f]. Throws [SubjectSegmentationUnavailableException] if Play
     * Services or the on-device segmentation module is unavailable offline on first run.
     */
    suspend fun extractForegroundMaskMlKit(bitmap: Bitmap): FloatArray {
        currentCoroutineContext().ensureActive()
        val client = try {
            val opts = SubjectSegmenterOptions.Builder()
                .enableForegroundConfidenceMask()
                .build()
            SubjectSegmentation.getClient(opts)
        } catch (t: Throwable) {
            throw SubjectSegmentationUnavailableException(
                "On-device subject segmentation is unavailable on this device.",
                t
            )
        }

        return try {
            val input = InputImage.fromBitmap(bitmap, 0)
            suspendCancellableCoroutine { cont ->
                client.process(input)
                    .addOnSuccessListener { result ->
                        val buf = result.foregroundConfidenceMask
                        if (buf == null) {
                            cont.resumeWithException(
                                SubjectSegmentationUnavailableException("Empty segmentation mask")
                            )
                        } else {
                            val expected = bitmap.width * bitmap.height
                            val arr = FloatArray(expected)
                            buf.rewind()
                            val count = min(expected, buf.remaining())
                            buf.get(arr, 0, count)
                            cont.resume(arr)
                        }
                    }
                    .addOnFailureListener { ex ->
                        cont.resumeWithException(
                            SubjectSegmentationUnavailableException(
                                ex.message ?: "Subject segmentation module unavailable",
                                ex
                            )
                        )
                    }
            }
        } finally {
            runCatching { client.close() }
        }
    }

    /**
     * Pure deterministic compositor: applies soft edge feathering to the foreground confidence
     * mask, composites onto either a transparent PNG or a solid ID photo background color, and
     * applies optional standard ID photo aspect cropping.
     */
    fun composeWithMask(
        source: Bitmap,
        confidenceMask: FloatArray,
        options: BgRemoveOptions
    ): Bitmap {
        val w = source.width
        val h = source.height
        require(confidenceMask.size >= w * h) { "Confidence mask dimensions do not match image" }

        val srcPixels = IntArray(w * h)
        source.getPixels(srcPixels, 0, w, 0, 0, w, h)
        val outPixels = IntArray(w * h)

        val feather = options.featherRadius.coerceIn(0.01f, 0.35f)
        val low = (0.5f - feather).coerceAtLeast(0f)
        val high = (0.5f + feather).coerceAtMost(1f)
        val span = (high - low).coerceAtLeast(0.001f)

        val bgR = Color.red(options.backgroundColorArgb)
        val bgG = Color.green(options.backgroundColorArgb)
        val bgB = Color.blue(options.backgroundColorArgb)

        for (i in srcPixels.indices) {
            val conf = confidenceMask[i].coerceIn(0f, 1f)
            val t = ((conf - low) / span).coerceIn(0f, 1f)
            // Smoothstep for soft anti-aliased edge feathering
            val alphaF = t * t * (3f - 2f * t)

            val px = srcPixels[i]
            val r = (px ushr 16) and 0xFF
            val g = (px ushr 8) and 0xFF
            val b = px and 0xFF

            if (options.mode == BgOutputMode.TRANSPARENT_PNG) {
                val outA = (alphaF * 255f).roundToInt().coerceIn(0, 255)
                outPixels[i] = Color.argb(outA, r, g, b)
            } else {
                val inv = 1f - alphaF
                val outR = (r * alphaF + bgR * inv).roundToInt().coerceIn(0, 255)
                val outG = (g * alphaF + bgG * inv).roundToInt().coerceIn(0, 255)
                val outB = (b * alphaF + bgB * inv).roundToInt().coerceIn(0, 255)
                outPixels[i] = Color.argb(255, outR, outG, outB)
            }
        }

        val composed = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        composed.setPixels(outPixels, 0, w, 0, 0, w, h)

        if (options.cropRatio == IdCropRatio.ORIGINAL) {
            return composed
        }
        val cropped = cropToAspect(composed, options.cropRatio.ratioW / options.cropRatio.ratioH)
        if (cropped !== composed) composed.recycle()
        return cropped
    }

    fun cropToAspect(source: Bitmap, targetAspect: Float): Bitmap {
        if (targetAspect <= 0f) return source
        val w = source.width
        val h = source.height
        val srcAspect = w.toFloat() / h.coerceAtLeast(1).toFloat()
        val cropW: Int
        val cropH: Int
        if (srcAspect > targetAspect) {
            cropH = h
            cropW = (h * targetAspect).roundToInt().coerceIn(1, w)
        } else {
            cropW = w
            cropH = (w / targetAspect).roundToInt().coerceAtLeast(1).coerceAtMost(h)
        }
        val x = ((w - cropW) / 2f).roundToInt().coerceIn(0, w - cropW)
        // Slightly top-weighted framing (35%) keeps head/shoulders well centered for ID photos
        val y = ((h - cropH) * 0.35f).roundToInt().coerceIn(0, h - cropH)
        return Bitmap.createBitmap(source, x, y, cropW, cropH)
    }

    suspend fun process(
        input: File,
        options: BgRemoveOptions,
        output: File,
        maskProvider: suspend (Bitmap) -> FloatArray = ::extractForegroundMaskMlKit,
        onProgress: (Float) -> Unit = {}
    ): ImageSizeSummary {
        currentCoroutineContext().ensureActive()
        onProgress(0.15f)
        val decoded = ImageEngine.decodeImage(input, maxDimension = 2048)
        try {
            currentCoroutineContext().ensureActive()
            onProgress(0.45f)
            val mask = maskProvider(decoded)
            currentCoroutineContext().ensureActive()
            onProgress(0.75f)
            val resultBmp = composeWithMask(decoded, mask, options)
            try {
                val outFormat = if (options.mode == BgOutputMode.TRANSPARENT_PNG) {
                    OutputImageFormat.PNG
                } else {
                    options.format
                }
                ImageEngine.encodeBitmap(resultBmp, outFormat, options.quality, output)
                onProgress(1f)
                return ImageSizeSummary(input.length(), output.length(), resultBmp.width, resultBmp.height)
            } finally {
                resultBmp.recycle()
            }
        } finally {
            decoded.recycle()
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// 2. Image Stitcher (High-Resolution Vertical / Horizontal Collage)
// ─────────────────────────────────────────────────────────────────────────────

enum class StitchDirection {
    VERTICAL,
    HORIZONTAL
}

data class StitchOptions(
    val direction: StitchDirection = StitchDirection.VERTICAL,
    val spacingPx: Int = 8,
    val backgroundColorArgb: Int = Color.WHITE,
    val format: OutputImageFormat = OutputImageFormat.PNG,
    val quality: Int = 98,
    val maxCrossAxisPx: Int = 3200,
    val maxTotalPixels: Long = 64_000_000L
)

data class StitchDimensionsEstimate(
    val width: Int,
    val height: Int,
    val isPixelExactOneToOne: Boolean
)

object ImageStitchEngine {

    private data class OrientedDims(
        val width: Int,
        val height: Int,
        val orientation: Int
    )

    private data class StitchLayoutPlan(
        val dimsList: List<OrientedDims>,
        val finalSizes: List<Pair<Int, Int>>,
        val finalSpacing: Int,
        val outWidth: Int,
        val outHeight: Int,
        val isPixelExactOneToOne: Boolean
    )

    /**
     * Reads EXIF-oriented dimensions without allocating pixel memory.
     */
    private fun readOrientedDimensions(file: File): OrientedDims {
        val orientation = runCatching {
            ExifInterface(file.absolutePath).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        var w = bounds.outWidth
        var h = bounds.outHeight

        if (w <= 0 || h <= 0) {
            val fallback = ImageEngine.decodeImage(file, maxDimension = 8192)
            w = fallback.width
            h = fallback.height
            fallback.recycle()
            return OrientedDims(w.coerceAtLeast(1), h.coerceAtLeast(1), ExifInterface.ORIENTATION_NORMAL)
        }

        val swapped = orientation == ExifInterface.ORIENTATION_ROTATE_90 ||
            orientation == ExifInterface.ORIENTATION_ROTATE_270 ||
            orientation == ExifInterface.ORIENTATION_TRANSPOSE ||
            orientation == ExifInterface.ORIENTATION_TRANSVERSE
        return if (swapped) {
            OrientedDims(h.coerceAtLeast(1), w.coerceAtLeast(1), orientation)
        } else {
            OrientedDims(w.coerceAtLeast(1), h.coerceAtLeast(1), orientation)
        }
    }

    /**
     * Decodes [file] at full native `ARGB_8888` resolution respecting EXIF orientation with
     * zero hidden `inSampleSize` downsampling (only guarding against individual >64 MP images).
     */
    private fun decodeFullResolutionExif(
        file: File,
        dims: OrientedDims
    ): Bitmap {
        val ext = file.extension.lowercase(Locale.US)
        if ((ext == "heic" || ext == "heif") && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val source = ImageDecoder.createSource(file)
            return ImageDecoder.decodeBitmap(source) { decoder, _, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
        }

        // Keep inSampleSize = 1 for full native sharpness; only step up on extreme >64 MP photos
        var sample = 1
        while ((dims.width.toLong() / sample) * (dims.height.toLong() / sample) > 64_000_000L) {
            sample *= 2
        }

        val decoded = BitmapFactory.decodeFile(
            file.absolutePath,
            BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
                inScaled = false
            }
        ) ?: error("Unable to decode image: ${file.name}")

        val matrix = Matrix()
        when (dims.orientation) {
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

    private fun computePlan(
        dimsList: List<OrientedDims>,
        options: StitchOptions
    ): StitchLayoutPlan {
        val spacing = options.spacingPx.coerceIn(0, 64)
        val crossCeiling = options.maxCrossAxisPx.coerceAtLeast(256)

        val allSameCross = when (options.direction) {
            StitchDirection.VERTICAL -> dimsList.all { it.width == dimsList.first().width }
            StitchDirection.HORIZONTAL -> dimsList.all { it.height == dimsList.first().height }
        }

        // Preserve exact native cross-axis dimension when all inputs already share it (e.g. screenshots);
        // otherwise normalize to the largest input cross-axis dimension up to 3200px.
        val crossTarget = when (options.direction) {
            StitchDirection.VERTICAL -> {
                if (allSameCross) dimsList.first().width else dimsList.maxOf { it.width }.coerceAtMost(crossCeiling)
            }

            StitchDirection.HORIZONTAL -> {
                if (allSameCross) dimsList.first().height else dimsList.maxOf { it.height }.coerceAtMost(crossCeiling)
            }
        }.coerceAtLeast(1)

        val rawSizes = dimsList.map { d ->
            if (options.direction == StitchDirection.VERTICAL) {
                if (d.width == crossTarget) {
                    d.width to d.height
                } else {
                    val scale = crossTarget.toFloat() / d.width.toFloat()
                    crossTarget to (d.height * scale).roundToInt().coerceAtLeast(1)
                }
            } else {
                if (d.height == crossTarget) {
                    d.width to d.height
                } else {
                    val scale = crossTarget.toFloat() / d.height.toFloat()
                    (d.width * scale).roundToInt().coerceAtLeast(1) to crossTarget
                }
            }
        }

        val rawOutW: Long
        val rawOutH: Long
        if (options.direction == StitchDirection.VERTICAL) {
            rawOutW = crossTarget.toLong()
            rawOutH = rawSizes.sumOf { it.second.toLong() } + spacing.toLong() * (rawSizes.size - 1)
        } else {
            rawOutW = rawSizes.sumOf { it.first.toLong() } + spacing.toLong() * (rawSizes.size - 1)
            rawOutH = crossTarget.toLong()
        }

        // Apply proportional safety scale ONLY if total canvas pixels exceed the ~64 MP memory ceiling
        val totalPixels = rawOutW * rawOutH
        val pixelCeiling = options.maxTotalPixels.coerceAtLeast(1_000_000L)
        val globalScale = if (totalPixels > pixelCeiling) {
            sqrt(pixelCeiling.toDouble() / totalPixels.toDouble()).toFloat()
        } else {
            1f
        }

        val finalSpacing = if (globalScale == 1f) spacing else (spacing * globalScale).roundToInt()
        val finalSizes = if (globalScale == 1f) {
            rawSizes
        } else {
            rawSizes.map { (w, h) ->
                (w * globalScale).roundToInt().coerceAtLeast(1) to
                    (h * globalScale).roundToInt().coerceAtLeast(1)
            }
        }

        val outW: Int
        val outH: Int
        if (options.direction == StitchDirection.VERTICAL) {
            outW = finalSizes.first().first
            outH = finalSizes.sumOf { it.second } + finalSpacing * (finalSizes.size - 1)
        } else {
            outW = finalSizes.sumOf { it.first } + finalSpacing * (finalSizes.size - 1)
            outH = finalSizes.first().second
        }

        val pixelExact = globalScale == 1f && dimsList.indices.all { idx ->
            finalSizes[idx].first == dimsList[idx].width && finalSizes[idx].second == dimsList[idx].height
        }

        return StitchLayoutPlan(
            dimsList = dimsList,
            finalSizes = finalSizes,
            finalSpacing = finalSpacing,
            outWidth = outW.coerceAtLeast(1),
            outHeight = outH.coerceAtLeast(1),
            isPixelExactOneToOne = pixelExact
        )
    }

    /**
     * Quickly estimates the final output dimensions by reading image headers only (zero pixel RAM).
     */
    fun estimateOutputDimensions(
        inputs: List<File>,
        options: StitchOptions
    ): StitchDimensionsEstimate? {
        if (inputs.size < 2) return null
        val dims = inputs.map { readOrientedDimensions(it) }
        val plan = computePlan(dims, options)
        return StitchDimensionsEstimate(
            width = plan.outWidth,
            height = plan.outHeight,
            isPixelExactOneToOne = plan.isPixelExactOneToOne
        )
    }

    suspend fun stitch(
        inputs: List<File>,
        options: StitchOptions,
        output: File,
        onProgress: (Float) -> Unit = {}
    ): ImageSizeSummary {
        require(inputs.size >= 2) { "Select at least 2 images to stitch" }

        // Pass 1: inspect exact EXIF-oriented dimensions without loading pixel buffers into RAM
        var totalInputBytes = 0L
        val dimsList = inputs.mapIndexed { idx, file ->
            currentCoroutineContext().ensureActive()
            totalInputBytes += file.length()
            onProgress(((idx + 1).toFloat() / inputs.size.toFloat()) * 0.15f)
            readOrientedDimensions(file)
        }

        val plan = computePlan(dimsList, options)

        currentCoroutineContext().ensureActive()
        val stitched = Bitmap.createBitmap(plan.outWidth, plan.outHeight, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(stitched)
            canvas.drawColor(options.backgroundColorArgb)

            // Pass 2: decode each image at full resolution, copy 1:1 (or area-average scale via
            // HighQualityScaler only if dimensions differ), and recycle immediately to stay lean.
            var cursor = 0
            inputs.forEachIndexed { idx, file ->
                currentCoroutineContext().ensureActive()
                val (tw, th) = plan.finalSizes[idx]
                val decoded = decodeFullResolutionExif(file, plan.dimsList[idx])
                val ready = if (decoded.width == tw && decoded.height == th) {
                    decoded
                } else {
                    HighQualityScaler.scale(decoded, tw, th).also { scaled ->
                        if (scaled !== decoded) decoded.recycle()
                    }
                }
                try {
                    if (options.direction == StitchDirection.VERTICAL) {
                        canvas.drawBitmap(ready, 0f, cursor.toFloat(), null)
                        cursor += ready.height + plan.finalSpacing
                    } else {
                        canvas.drawBitmap(ready, cursor.toFloat(), 0f, null)
                        cursor += ready.width + plan.finalSpacing
                    }
                } finally {
                    ready.recycle()
                }
                onProgress(0.15f + ((idx + 1).toFloat() / inputs.size.toFloat()) * 0.65f)
            }

            currentCoroutineContext().ensureActive()
            ImageEngine.encodeBitmap(stitched, options.format, options.quality, output)
            onProgress(1f)
            return ImageSizeSummary(totalInputBytes, output.length(), stitched.width, stitched.height)
        } finally {
            stitched.recycle()
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// 3. Image Grid & Carousel Splitter
// ─────────────────────────────────────────────────────────────────────────────

enum class SplitMode {
    GRID,
    CAROUSEL
}

data class GridSplitOptions(
    val mode: SplitMode = SplitMode.GRID,
    val rows: Int = 3,
    val cols: Int = 3,
    val carouselSlides: Int = 3,
    val format: OutputImageFormat = OutputImageFormat.PNG,
    val quality: Int = 94
)

data class GridSplitResult(
    val sliceFiles: List<File>,
    val zipFile: File,
    val rows: Int,
    val cols: Int
)

object ImageGridSplitEngine {

    suspend fun split(
        input: File,
        options: GridSplitOptions,
        workDir: File,
        outputZip: File,
        onProgress: (Float) -> Unit = {}
    ): GridSplitResult {
        currentCoroutineContext().ensureActive()
        val rows = if (options.mode == SplitMode.CAROUSEL) 1 else options.rows.coerceIn(1, 5)
        val cols = if (options.mode == SplitMode.CAROUSEL) {
            options.carouselSlides.coerceIn(2, 5)
        } else {
            options.cols.coerceIn(1, 5)
        }

        val src = ImageEngine.decodeImage(input, maxDimension = 4096)
        val sliceDir = File(workDir, "grid_slices").apply { mkdirs() }
        val slices = mutableListOf<File>()
        val zipEntries = mutableListOf<Pair<String, File>>()
        val total = rows * cols

        try {
            var count = 0
            for (r in 0 until rows) {
                val y0 = (r * src.height) / rows
                val y1 = ((r + 1) * src.height) / rows
                val tileH = (y1 - y0).coerceAtLeast(1)
                for (c in 0 until cols) {
                    currentCoroutineContext().ensureActive()
                    val x0 = (c * src.width) / cols
                    val x1 = ((c + 1) * src.width) / cols
                    val tileW = (x1 - x0).coerceAtLeast(1)

                    val name = if (options.mode == SplitMode.CAROUSEL) {
                        String.format(Locale.US, "slide_%02d.%s", c + 1, options.format.extension)
                    } else {
                        String.format(Locale.US, "grid_r%d_c%d.%s", r + 1, c + 1, options.format.extension)
                    }
                    val tileFile = File(sliceDir, name)
                    val tile = Bitmap.createBitmap(src, x0, y0, tileW, tileH)
                    try {
                        ImageEngine.encodeBitmap(tile, options.format, options.quality, tileFile)
                    } finally {
                        tile.recycle()
                    }
                    slices += tileFile
                    zipEntries += name to tileFile
                    count++
                    onProgress((count.toFloat() / total.toFloat()) * 0.8f)
                }
            }
        } finally {
            src.recycle()
        }

        ZipEngine.createZip(
            inputs = zipEntries,
            level = ZipCompressionLevel.BALANCED,
            outputZip = outputZip
        ) { zp -> onProgress(0.8f + zp * 0.2f) }

        onProgress(1f)
        return GridSplitResult(sliceFiles = slices, zipFile = outputZip, rows = rows, cols = cols)
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// 4. Profile Picture Circle Crop (Transparent Circular PNG)
// ─────────────────────────────────────────────────────────────────────────────

data class CircleCropOptions(
    val centerXFraction: Float = 0.5f,
    val centerYFraction: Float = 0.5f,
    val zoomScale: Float = 1f,
    val outputSizePx: Int = 512,
    val showBorder: Boolean = false,
    val borderThicknessFraction: Float = 0.03f,
    val borderColorArgb: Int = Color.WHITE
)

object ImageCircleCropEngine {

    suspend fun cropCircle(
        input: File,
        options: CircleCropOptions,
        output: File,
        onProgress: (Float) -> Unit = {}
    ): ImageSizeSummary {
        currentCoroutineContext().ensureActive()
        onProgress(0.2f)
        val src = ImageEngine.decodeImage(input, maxDimension = 3072)
        try {
            currentCoroutineContext().ensureActive()
            val result = renderCircleBitmap(src, options)
            try {
                onProgress(0.75f)
                ImageEngine.encodeBitmap(result, OutputImageFormat.PNG, 100, output)
                onProgress(1f)
                return ImageSizeSummary(input.length(), output.length(), result.width, result.height)
            } finally {
                result.recycle()
            }
        } finally {
            src.recycle()
        }
    }

    fun renderCircleBitmap(src: Bitmap, options: CircleCropOptions): Bitmap {
        val outSize = options.outputSizePx.coerceIn(128, 2048)
        val zoom = options.zoomScale.coerceIn(1f, 6f)
        val minDim = min(src.width, src.height).toFloat()
        val cropSide = (minDim / zoom).coerceAtLeast(1f)
        val halfSide = cropSide / 2f

        val cx = (options.centerXFraction.coerceIn(0f, 1f) * src.width)
            .coerceIn(halfSide, (src.width - halfSide).coerceAtLeast(halfSide))
        val cy = (options.centerYFraction.coerceIn(0f, 1f) * src.height)
            .coerceIn(halfSide, (src.height - halfSide).coerceAtLeast(halfSide))

        val srcRect = Rect(
            (cx - halfSide).roundToInt().coerceIn(0, src.width - 1),
            (cy - halfSide).roundToInt().coerceIn(0, src.height - 1),
            (cx + halfSide).roundToInt().coerceIn(1, src.width),
            (cy + halfSide).roundToInt().coerceIn(1, src.height)
        )

        val out = Bitmap.createBitmap(outSize, outSize, Bitmap.Config.ARGB_8888)
        out.eraseColor(Color.TRANSPARENT)
        val canvas = Canvas(out)

        val radius = outSize / 2f
        val maskPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.FILL
        }

        val layerId = canvas.saveLayer(0f, 0f, outSize.toFloat(), outSize.toFloat(), null)
        canvas.drawCircle(radius, radius, radius - 0.5f, maskPaint)

        val bmpPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
        }
        canvas.drawBitmap(src, srcRect, RectF(0f, 0f, outSize.toFloat(), outSize.toFloat()), bmpPaint)
        canvas.restoreToCount(layerId)

        if (options.showBorder) {
            val strokeWidth = (outSize * options.borderThicknessFraction.coerceIn(0.005f, 0.12f))
                .coerceAtLeast(2f)
            val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                color = options.borderColorArgb
                this.strokeWidth = strokeWidth
            }
            canvas.drawCircle(radius, radius, radius - strokeWidth / 2f, borderPaint)
        }

        return out
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// 5. EXIF & Metadata Viewer / Stripper
// ─────────────────────────────────────────────────────────────────────────────

data class ImageMetadataReport(
    val dimensionsAndFormat: List<Pair<String, String>>,
    val cameraAndLens: List<Pair<String, String>>,
    val dateTime: List<Pair<String, String>>,
    val exposureAndIso: List<Pair<String, String>>,
    val hasGpsWarning: Boolean,
    val gpsCoordinates: String?,
    val totalExifTags: Int
)

object ImageMetadataEngine {

    fun inspect(file: File): ImageMetadataReport {
        val dims = mutableListOf<Pair<String, String>>()
        val camera = mutableListOf<Pair<String, String>>()
        val dates = mutableListOf<Pair<String, String>>()
        val exposure = mutableListOf<Pair<String, String>>()
        var hasGps = false
        var gpsText: String? = null
        var tagCount = 0

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth > 0 && bounds.outHeight > 0) {
            dims += "Dimensions" to "${bounds.outWidth} × ${bounds.outHeight} px"
            val mp = (bounds.outWidth.toLong() * bounds.outHeight.toLong()) / 1_000_000.0
            if (mp >= 0.1) {
                dims += "Megapixels" to String.format(Locale.US, "%.2f MP", mp)
            }
        }
        val formatLabel = bounds.outMimeType
            ?.substringAfter('/')
            ?.uppercase(Locale.US)
            ?: file.extension.uppercase(Locale.US).ifBlank { "IMAGE" }
        dims += "Format" to formatLabel
        dims += "File size" to formatBytes(file.length())

        runCatching {
            val exif = ExifInterface(file.absolutePath)

            fun addTag(target: MutableList<Pair<String, String>>, tag: String, label: String, formatter: (String) -> String = { it }) {
                val raw = exif.getAttribute(tag)?.trim()
                if (!raw.isNullOrEmpty()) {
                    target += label to formatter(raw)
                    tagCount++
                }
            }

            addTag(camera, ExifInterface.TAG_MAKE, "Camera Make")
            addTag(camera, ExifInterface.TAG_MODEL, "Camera Model")
            addTag(camera, ExifInterface.TAG_LENS_MODEL, "Lens")
            addTag(camera, ExifInterface.TAG_FOCAL_LENGTH, "Focal Length") { formatRationalMm(it) }
            addTag(camera, ExifInterface.TAG_SOFTWARE, "Software")
            addTag(camera, ExifInterface.TAG_ARTIST, "Author")

            addTag(dates, ExifInterface.TAG_DATETIME_ORIGINAL, "Date Taken")
            addTag(dates, ExifInterface.TAG_DATETIME_DIGITIZED, "Date Digitized")
            addTag(dates, ExifInterface.TAG_DATETIME, "Modified")

            addTag(exposure, ExifInterface.TAG_EXPOSURE_TIME, "Shutter Speed") { formatShutter(it) }
            addTag(exposure, ExifInterface.TAG_F_NUMBER, "Aperture") { "f/$it" }
            addTag(exposure, ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY, "ISO") { "ISO $it" }
            val flashVal = exif.getAttributeInt(ExifInterface.TAG_FLASH, -1)
            if (flashVal >= 0) {
                exposure += "Flash" to if ((flashVal and 1) != 0) "Fired" else "Did not fire"
                tagCount++
            }
            val wb = exif.getAttributeInt(ExifInterface.TAG_WHITE_BALANCE, -1)
            if (wb >= 0) {
                exposure += "White Balance" to if (wb == ExifInterface.WHITE_BALANCE_AUTO.toInt()) "Auto" else "Manual"
                tagCount++
            }

            val latLong = exif.latLong
            val rawLat = exif.getAttribute(ExifInterface.TAG_GPS_LATITUDE)
            val rawLon = exif.getAttribute(ExifInterface.TAG_GPS_LONGITUDE)
            if (latLong != null) {
                hasGps = true
                gpsText = String.format(Locale.US, "%.5f, %.5f", latLong[0], latLong[1])
                tagCount += 2
            } else if (!rawLat.isNullOrBlank() || !rawLon.isNullOrBlank()) {
                hasGps = true
                gpsText = listOfNotNull(rawLat, rawLon).joinToString(", ")
                tagCount += 2
            }
        }

        return ImageMetadataReport(
            dimensionsAndFormat = dims,
            cameraAndLens = camera,
            dateTime = dates,
            exposureAndIso = exposure,
            hasGpsWarning = hasGps,
            gpsCoordinates = gpsText,
            totalExifTags = tagCount
        )
    }

    /**
     * Writes a brand-new clean copy of the image with all EXIF/GPS/camera/software metadata
     * stripped while preserving visual orientation and quality (never mutating [input]).
     */
    suspend fun stripAllMetadata(
        input: File,
        output: File,
        format: OutputImageFormat? = null,
        quality: Int = 95,
        onProgress: (Float) -> Unit = {}
    ): ImageSizeSummary {
        val targetFormat = format ?: when (input.extension.lowercase(Locale.US)) {
            "png" -> OutputImageFormat.PNG
            "webp" -> OutputImageFormat.WEBP
            else -> OutputImageFormat.JPEG
        }
        return ImageEngine.stripExif(
            input = input,
            output = output,
            format = targetFormat,
            quality = quality,
            onProgress = onProgress
        )
    }

    private fun formatShutter(raw: String): String {
        val seconds = raw.toDoubleOrNull() ?: return raw
        if (seconds <= 0.0) return raw
        return if (seconds < 1.0) {
            "1/${(1.0 / seconds).roundToInt()} s"
        } else {
            String.format(Locale.US, "%.2f s", seconds)
        }
    }

    private fun formatRationalMm(raw: String): String {
        val parts = raw.split('/')
        if (parts.size == 2) {
            val num = parts[0].toDoubleOrNull()
            val den = parts[1].toDoubleOrNull()
            if (num != null && den != null && den != 0.0) {
                return String.format(Locale.US, "%.1f mm", num / den)
            }
        }
        return "$raw mm"
    }

    private fun formatBytes(bytes: Long): String = when {
        bytes < 1024L -> "$bytes B"
        bytes < 1024L * 1024L -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
        else -> String.format(Locale.US, "%.2f MB", bytes / (1024.0 * 1024.0))
    }
}
