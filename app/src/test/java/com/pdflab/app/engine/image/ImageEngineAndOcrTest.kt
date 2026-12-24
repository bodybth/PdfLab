package com.pdflab.app.engine.image

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.exifinterface.media.ExifInterface
import androidx.test.core.app.ApplicationProvider
import com.pdflab.app.engine.pdf.WatermarkPosition
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.Random
import java.util.zip.ZipFile

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ImageEngineAndOcrTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun createSamplePhoto(name: String, w: Int = 600, h: Int = 400, isPng: Boolean = false): File {
        val file = File(tempFolder.root, name)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val rng = Random(7)
        val row = IntArray(w)
        for (y in 0 until h) {
            for (x in 0 until w) {
                row[x] = Color.rgb(
                    ((x * 200 / w) + rng.nextInt(40)).coerceAtMost(255),
                    ((y * 200 / h) + rng.nextInt(40)).coerceAtMost(255),
                    110
                )
            }
            bmp.setPixels(row, 0, w, 0, y, w, 1)
        }
        file.outputStream().use { out ->
            bmp.compress(
                if (isPng) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG,
                95,
                out
            )
        }
        bmp.recycle()
        return file
    }

    @Test
    fun convertBetweenPngJpegAndWebpPreservesOriginal() = runTest {
        val src = createSamplePhoto("sample.png", 400, 300, isPng = true)
        val origBytes = src.readBytes()

        val jpgOut = File(tempFolder.root, "out.jpg")
        val webpOut = File(tempFolder.root, "out.webp")

        val r1 = ImageEngine.convert(src, OutputImageFormat.JPEG, 85, jpgOut)
        val r2 = ImageEngine.convert(src, OutputImageFormat.WEBP, 85, webpOut)

        assertEquals(400, r1.width)
        assertEquals(300, r1.height)
        assertTrue(jpgOut.exists() && jpgOut.length() > 0)
        assertTrue(webpOut.exists() && webpOut.length() > 0)
        assertEquals(400, r2.width)
        assertArrayEquals(origBytes, src.readBytes())
    }

    @Test
    fun compressReducesFileSize() = runTest {
        val src = createSamplePhoto("large.png", 900, 600, isPng = true)
        val out = File(tempFolder.root, "compressed.jpg")

        val res = ImageEngine.compress(src, OutputImageFormat.JPEG, quality = 60, maxEdge = 600, output = out)

        assertEquals(600, res.width)
        assertEquals(400, res.height)
        assertTrue(res.outputBytes < res.originalBytes)
    }

    @Test
    fun resizeSupportsPercentExactAndMaxEdge() = runTest {
        val src = createSamplePhoto("src.jpg", 800, 400)
        val pOut = File(tempFolder.root, "p.jpg")
        val eOut = File(tempFolder.root, "e.jpg")
        val mOut = File(tempFolder.root, "m.jpg")

        val rPct = ImageEngine.resize(src, ResizeOptions(mode = ResizeMode.PERCENT, percent = 50), pOut)
        assertEquals(400, rPct.width)
        assertEquals(200, rPct.height)

        val rExact = ImageEngine.resize(
            src,
            ResizeOptions(mode = ResizeMode.EXACT, targetWidth = 300, targetHeight = 300, keepAspect = false),
            eOut
        )
        assertEquals(300, rExact.width)
        assertEquals(300, rExact.height)

        val rMax = ImageEngine.resize(src, ResizeOptions(mode = ResizeMode.MAX_EDGE, maxEdge = 200), mOut)
        assertEquals(200, rMax.width)
        assertEquals(100, rMax.height)
    }

    @Test
    fun cropProducesExactSubregionDimensions() = runTest {
        val src = createSamplePhoto("crop_src.png", 400, 200, isPng = true)
        val out = File(tempFolder.root, "cropped.png")

        val res = ImageEngine.crop(
            input = src,
            rect = NormalizedCropRect(0.25f, 0.25f, 0.75f, 0.75f),
            format = OutputImageFormat.PNG,
            quality = 100,
            output = out
        )

        assertEquals(200, res.width)
        assertEquals(100, res.height)
        val decoded = BitmapFactory.decodeFile(out.absolutePath)
        assertEquals(200, decoded.width)
        assertEquals(100, decoded.height)
        decoded.recycle()
    }

    @Test
    fun rotateAndFlipSwapsDimensionsOn90Degrees() = runTest {
        val src = createSamplePhoto("rot_src.png", 500, 300, isPng = true)
        val out = File(tempFolder.root, "rot.png")

        val res = ImageEngine.rotateFlip(
            input = src,
            rotationDegrees = 90,
            flipHorizontal = true,
            flipVertical = false,
            format = OutputImageFormat.PNG,
            quality = 100,
            output = out
        )

        assertEquals(300, res.width)
        assertEquals(500, res.height)
    }

    @Test
    fun batchProcessOutputsZipWithAllProcessedImages() = runTest {
        val inputs = listOf(
            createSamplePhoto("b1.png", 400, 300, isPng = true),
            createSamplePhoto("b2.png", 300, 400, isPng = true),
            createSamplePhoto("b3.jpg", 500, 500)
        )
        val workDir = File(tempFolder.root, "batch_work").apply { mkdirs() }
        val outZip = File(tempFolder.root, "batch.zip")

        val count = ImageEngine.batchProcess(
            inputs = inputs,
            options = BatchImageOptions(format = OutputImageFormat.JPEG, quality = 75, maxEdge = 320),
            workDir = workDir,
            outputZip = outZip
        )

        assertEquals(3, count)
        ZipFile(outZip).use { zip ->
            assertEquals(3, zip.size())
        }
    }

    @Test
    fun stripExifRemovesCameraAndGpsMetadata() = runTest {
        val src = createSamplePhoto("with_exif.jpg", 320, 240)
        val exif = ExifInterface(src.absolutePath)
        exif.setAttribute(ExifInterface.TAG_MAKE, "TestCam")
        exif.setAttribute(ExifInterface.TAG_MODEL, "Model-X")
        exif.setAttribute(ExifInterface.TAG_ARTIST, "Alice")
        exif.saveAttributes()

        val detected = ImageEngine.inspectExif(src)
        assertEquals("TestCam", detected["Camera make"])
        assertEquals("Model-X", detected["Camera model"])

        val cleaned = File(tempFolder.root, "cleaned.jpg")
        ImageEngine.stripExif(src, cleaned)

        val after = ExifInterface(cleaned.absolutePath)
        assertNull(after.getAttribute(ExifInterface.TAG_MAKE))
        assertNull(after.getAttribute(ExifInterface.TAG_MODEL))
        assertNull(after.getAttribute(ExifInterface.TAG_ARTIST))
    }

    @Test
    fun watermarkSupportsArabicAndLatinText() = runTest {
        val src = createSamplePhoto("wm_photo.png", 500, 400, isPng = true)
        val out = File(tempFolder.root, "wm_photo_out.png")

        val res = ImageEngine.watermark(
            input = src,
            options = ImageWatermarkOptions(
                text = "نسخة أصلية — PdfLab",
                opacity = 0.5f,
                rotationDegrees = -20f,
                position = WatermarkPosition.CENTER,
                format = OutputImageFormat.PNG
            ),
            output = out
        )

        assertEquals(500, res.width)
        assertEquals(400, res.height)
        assertTrue(out.exists() && out.length() > 0)
    }

    @Test
    fun collageCombinesMultipleRealPhotosWithAspectRatio() = runTest {
        val photos = (1..4).map { i -> createSamplePhoto("c$i.jpg", 300, 200) }
        val out = File(tempFolder.root, "collage.jpg")

        val res = ImageEngine.collage(
            inputs = photos,
            options = CollageOptions(
                spacingPx = 12,
                aspect = CollageAspect.SQUARE,
                outputWidth = 900,
                format = OutputImageFormat.JPEG
            ),
            output = out
        )

        assertEquals(900, res.width)
        assertEquals(900, res.height)
        assertTrue(out.exists() && out.length() > 0)
    }

    @Test
    fun ocrExtractsBundledEnglishAndArabicModelsAndPreprocessesRealImage() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val img = File(tempFolder.root, "ocr_sample.png")
        Bitmap.createBitmap(400, 140, Bitmap.Config.ARGB_8888).apply {
            val c = Canvas(this)
            c.drawColor(Color.WHITE)
            c.drawText("PdfLab مرحبا", 24f, 80f, Paint().apply {
                color = Color.BLACK
                textSize = 36f
            })
            img.outputStream().use { compress(Bitmap.CompressFormat.PNG, 100, it) }
            recycle()
        }

        val outTxt = File(tempFolder.root, "ocr.txt")
        var receivedDataPath = ""
        var receivedLang = ""
        var receivedWidth = 0

        val text = OcrEngine.recognizeFile(
            context = context,
            inputImage = img,
            language = OcrLanguage.ENGLISH_AND_ARABIC,
            preprocess = true,
            outputTxt = outTxt,
            backend = { dataPath, langCode, bmp ->
                receivedDataPath = dataPath
                receivedLang = langCode
                receivedWidth = bmp.width
                "PdfLab مرحبا"
            }
        )

        assertEquals("eng+ara", receivedLang)
        assertTrue("Expected OCR preprocessing to upscale narrow image to >= 1500px (got $receivedWidth)", receivedWidth >= 1500)
        assertEquals("PdfLab مرحبا", text)
        assertEquals("PdfLab مرحبا", outTxt.readText(Charsets.UTF_8))

        val engModel = File(receivedDataPath, "tessdata/eng.traineddata")
        val araModel = File(receivedDataPath, "tessdata/ara.traineddata")
        assertTrue("Bundled eng.traineddata must be extracted", engModel.exists() && engModel.length() > 1_000_000L)
        assertTrue("Bundled ara.traineddata must be extracted", araModel.exists() && araModel.length() > 500_000L)
    }
}
