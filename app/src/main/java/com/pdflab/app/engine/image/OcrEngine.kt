package com.pdflab.app.engine.image

import android.content.Context
import android.graphics.Bitmap
import com.googlecode.tesseract.android.TessBaseAPI
import com.pdflab.app.engine.pdf.DocumentScanEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import kotlin.math.max
import kotlin.math.roundToInt

enum class OcrLanguage(val tessCode: String, val requiredModels: List<String>) {
    ENGLISH("eng", listOf("eng.traineddata")),
    ARABIC("ara", listOf("ara.traineddata")),
    ENGLISH_AND_ARABIC("eng+ara", listOf("eng.traineddata", "ara.traineddata"))
}

fun interface OcrBackend {
    fun recognize(dataPath: String, languageCode: String, bitmap: Bitmap): String
}

/**
 * 100% offline OCR engine backed by Tesseract4Android (Apache-2.0) and bundled
 * tessdata_fast models (eng.traineddata & ara.traineddata, Apache-2.0).
 */
object OcrEngine {

    private const val MIN_OCR_WIDTH_PX = 1500
    private const val TARGET_UPSCALE_WIDTH_PX = 1800
    private const val MAX_OCR_EDGE_PX = 3200

    private val defaultBackend = OcrBackend { dataPath, languageCode, bitmap ->
        val tess = TessBaseAPI()
        try {
            val ok = tess.init(dataPath, languageCode)
            check(ok) { "Failed to initialize offline Tesseract model ($languageCode)" }
            // PSM_AUTO (3) handles multi-column layouts and mixed Arabic/English text accurately
            tess.pageSegMode = TessBaseAPI.PageSegMode.PSM_AUTO
            tess.setVariable("user_defined_dpi", "300")
            tess.setVariable("preserve_interword_spaces", "1")
            tess.setImage(bitmap)
            tess.utF8Text.orEmpty().trim()
        } finally {
            tess.recycle()
        }
    }

    /**
     * Copies bundled tessdata_fast models from APK assets into local storage once.
     */
    fun ensureTrainedDataExtracted(context: Context, language: OcrLanguage): File {
        val baseDir = File(context.filesDir, "tesseract")
        val tessDir = File(baseDir, "tessdata").apply { mkdirs() }
        for (modelName in language.requiredModels) {
            val dest = File(tessDir, modelName)
            if (!dest.exists() || dest.length() < 10_000L) {
                context.assets.open("tessdata/$modelName").use { input ->
                    dest.outputStream().use { output -> input.copyTo(output) }
                }
            }
        }
        return baseDir
    }

    /**
     * Prepares a full-resolution bitmap for Tesseract OCR:
     * 1. Upscales images narrower than 1500px so small text meets ~300 DPI glyph height.
     * 2. Converts to clean illumination-normalized soft-contrast grayscale (never harsh noisy B&W).
     */
    fun preprocessForOcr(source: Bitmap): Bitmap {
        val upscaled = ensureOcrResolution(source)
        return try {
            DocumentScanEngine.normalizeForOcr(upscaled)
        } finally {
            if (upscaled !== source && !upscaled.isRecycled) {
                upscaled.recycle()
            }
        }
    }

    internal fun ensureOcrResolution(source: Bitmap): Bitmap {
        val w = source.width.coerceAtLeast(1)
        val h = source.height.coerceAtLeast(1)
        if (w >= MIN_OCR_WIDTH_PX) return source

        val desiredScale = TARGET_UPSCALE_WIDTH_PX.toFloat() / w.toFloat()
        val maxAllowedScale = MAX_OCR_EDGE_PX.toFloat() / max(w, h).toFloat()
        val scale = desiredScale.coerceAtMost(maxAllowedScale)
        if (scale <= 1.02f) return source

        val outW = (w * scale).roundToInt().coerceAtLeast(1)
        val outH = (h * scale).roundToInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(source, outW, outH, true)
    }

    suspend fun recognizeBitmap(
        context: Context,
        bitmap: Bitmap,
        language: OcrLanguage,
        preprocess: Boolean = true,
        backend: OcrBackend = defaultBackend
    ): String {
        currentCoroutineContext().ensureActive()
        val dataDir = ensureTrainedDataExtracted(context, language)
        val target = if (preprocess) preprocessForOcr(bitmap) else ensureOcrResolution(bitmap)
        return try {
            currentCoroutineContext().ensureActive()
            backend.recognize(dataDir.absolutePath, language.tessCode, target).trim()
        } catch (e: CancellationException) {
            throw e
        } finally {
            if (target !== bitmap && !target.isRecycled) {
                target.recycle()
            }
        }
    }

    suspend fun recognizeFile(
        context: Context,
        inputImage: File,
        language: OcrLanguage,
        preprocess: Boolean,
        outputTxt: File,
        backend: OcrBackend = defaultBackend,
        onProgress: (Float) -> Unit = {}
    ): String {
        currentCoroutineContext().ensureActive()
        onProgress(0.15f)
        val dataDir = ensureTrainedDataExtracted(context, language)

        currentCoroutineContext().ensureActive()
        onProgress(0.35f)
        val decoded = ImageEngine.decodeImage(inputImage, maxDimension = 2800)
        val target = if (preprocess) {
            preprocessForOcr(decoded).also { if (it !== decoded) decoded.recycle() }
        } else {
            ensureOcrResolution(decoded).also { if (it !== decoded) decoded.recycle() }
        }

        return try {
            currentCoroutineContext().ensureActive()
            onProgress(0.6f)
            val text = backend.recognize(dataDir.absolutePath, language.tessCode, target).trim()
            currentCoroutineContext().ensureActive()
            outputTxt.writeText(text, Charsets.UTF_8)
            onProgress(1f)
            text
        } catch (e: CancellationException) {
            throw e
        } finally {
            if (!target.isRecycled) target.recycle()
        }
    }
}
