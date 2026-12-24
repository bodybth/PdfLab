package com.pdflab.app.engine.image

import android.content.Context
import android.graphics.Bitmap
import com.googlecode.tesseract.android.TessBaseAPI
import com.pdflab.app.engine.pdf.DocumentScanEngine
import com.pdflab.app.engine.pdf.ScanFilter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File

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

    private val defaultBackend = OcrBackend { dataPath, languageCode, bitmap ->
        val tess = TessBaseAPI()
        try {
            val ok = tess.init(dataPath, languageCode)
            check(ok) { "Failed to initialize offline Tesseract model ($languageCode)" }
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

    fun preprocessForOcr(source: Bitmap): Bitmap {
        val enhanced = DocumentScanEngine.applyFilter(source, ScanFilter.MAGIC_COLOR)
        val gray = DocumentScanEngine.applyFilter(enhanced, ScanFilter.GRAYSCALE)
        enhanced.recycle()
        return gray
    }

    suspend fun recognizeBitmap(
        context: Context,
        bitmap: Bitmap,
        language: OcrLanguage,
        preprocess: Boolean = false,
        backend: OcrBackend = defaultBackend
    ): String {
        currentCoroutineContext().ensureActive()
        val dataDir = ensureTrainedDataExtracted(context, language)
        val target = if (preprocess) preprocessForOcr(bitmap) else bitmap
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
        val decoded = ImageEngine.decodeImage(inputImage, maxDimension = 2600)
        val target = if (preprocess) {
            preprocessForOcr(decoded).also { decoded.recycle() }
        } else {
            decoded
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
            target.recycle()
        }
    }
}
