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
import com.pdflab.app.engine.convert.IcoEncodeOptions
import com.pdflab.app.engine.convert.IcoEncoderEngine
import com.pdflab.app.engine.convert.IcoScaleMode
import com.pdflab.app.engine.convert.IcoSizePreset
import org.junit.Assert.assertFalse
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Random
import java.util.zip.ZipFile

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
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

    @Test
    fun bgRemoverProducesTransparentCutoutAndIdPassportBackgroundWithCrop() = runTest {
        val src = createSamplePhoto("portrait.png", 400, 400, isPng = true)
        // Synthetic circular foreground mask centered in the image
        val maskProvider: suspend (Bitmap) -> FloatArray = { bmp ->
            val w = bmp.width
            val h = bmp.height
            val mask = FloatArray(w * h)
            val cx = w / 2f
            val cy = h / 2f
            val r = w * 0.28f
            for (y in 0 until h) {
                for (x in 0 until w) {
                    val dx = x - cx
                    val dy = y - cy
                    mask[y * w + x] = if (dx * dx + dy * dy <= r * r) 1f else 0f
                }
            }
            mask
        }

        // Transparent cutout PNG
        val cutoutOut = File(tempFolder.root, "cutout.png")
        ImageBgRemoveEngine.process(
            input = src,
            options = BgRemoveOptions(mode = BgOutputMode.TRANSPARENT_PNG),
            output = cutoutOut,
            maskProvider = maskProvider
        )
        val cutoutBmp = BitmapFactory.decodeFile(cutoutOut.absolutePath)
        assertEquals(0, Color.alpha(cutoutBmp.getPixel(5, 5)))
        assertEquals(255, Color.alpha(cutoutBmp.getPixel(200, 200)))
        cutoutBmp.recycle()

        // Solid Passport Blue background + 35x45 mm ID crop
        val idBlue = Color.rgb(43, 108, 176)
        val idOut = File(tempFolder.root, "id_photo.png")
        val idRes = ImageBgRemoveEngine.process(
            input = src,
            options = BgRemoveOptions(
                mode = BgOutputMode.SOLID_BACKGROUND,
                backgroundColorArgb = idBlue,
                cropRatio = IdCropRatio.MM_35X45
            ),
            output = idOut,
            maskProvider = maskProvider
        )
        val expectedAspect = 35f / 45f
        val actualAspect = idRes.width.toFloat() / idRes.height.toFloat()
        assertEquals(expectedAspect, actualAspect, 0.02f)

        val idBmp = BitmapFactory.decodeFile(idOut.absolutePath)
        val cornerPx = idBmp.getPixel(4, 4)
        assertEquals(255, Color.alpha(cornerPx))
        assertEquals(43, Color.red(cornerPx))
        assertEquals(108, Color.green(cornerPx))
        assertEquals(176, Color.blue(cornerPx))
        idBmp.recycle()
    }

    @Test
    fun imageStitcherNormalizesDimensionsVerticallyAndHorizontally() = runTest {
        val img1 = createSamplePhoto("st1.png", 400, 200, isPng = true)
        val img2 = createSamplePhoto("st2.png", 200, 200, isPng = true)

        // Vertical: normalizes width to 400 -> img1(400x200) + 10px + img2(400x400) = 400x610
        val vertOut = File(tempFolder.root, "stitched_v.png")
        val vertRes = ImageStitchEngine.stitch(
            inputs = listOf(img1, img2),
            options = StitchOptions(direction = StitchDirection.VERTICAL, spacingPx = 10),
            output = vertOut
        )
        assertEquals(400, vertRes.width)
        assertEquals(610, vertRes.height)

        // Horizontal: normalizes height to 200 -> img1(400x200) + 16px + img2(200x200) = 616x200
        val horizOut = File(tempFolder.root, "stitched_h.png")
        val horizRes = ImageStitchEngine.stitch(
            inputs = listOf(img1, img2),
            options = StitchOptions(direction = StitchDirection.HORIZONTAL, spacingPx = 16),
            output = horizOut
        )
        assertEquals(616, horizRes.width)
        assertEquals(200, horizRes.height)

        // High-res tall screenshots (1080x1800 x 3) must keep full 1080px width and full 5420px height
        val tall1 = createSamplePhoto("tall1.png", 1080, 1800, isPng = true)
        val tall2 = createSamplePhoto("tall2.png", 1080, 1800, isPng = true)
        val tall3 = createSamplePhoto("tall3.png", 1080, 1800, isPng = true)
        val tallOut = File(tempFolder.root, "stitched_tall.jpg")
        val tallRes = ImageStitchEngine.stitch(
            inputs = listOf(tall1, tall2, tall3),
            options = StitchOptions(
                direction = StitchDirection.VERTICAL,
                spacingPx = 10,
                format = OutputImageFormat.JPEG
            ),
            output = tallOut
        )
        assertEquals("Full 1080px width must be preserved without inSampleSize blur", 1080, tallRes.width)
        assertEquals("Full 5420px stitched height must be preserved", 5420, tallRes.height)
    }

    @Test
    fun gridAndCarouselSplitterProducesExactSliceCountAndValidZip() = runTest {
        val src = createSamplePhoto("split_src.png", 600, 450, isPng = true)

        // 3x3 Grid -> 9 slices
        val gridWork = File(tempFolder.root, "grid_work").apply { mkdirs() }
        val gridZip = File(tempFolder.root, "grid_3x3.zip")
        val gridRes = ImageGridSplitEngine.split(
            input = src,
            options = GridSplitOptions(mode = SplitMode.GRID, rows = 3, cols = 3),
            workDir = gridWork,
            outputZip = gridZip
        )
        assertEquals(9, gridRes.sliceFiles.size)
        ZipFile(gridZip).use { z -> assertEquals(9, z.size()) }

        // 4-slide Carousel -> 4 slices
        val carWork = File(tempFolder.root, "car_work").apply { mkdirs() }
        val carZip = File(tempFolder.root, "carousel_4.zip")
        val carRes = ImageGridSplitEngine.split(
            input = src,
            options = GridSplitOptions(mode = SplitMode.CAROUSEL, carouselSlides = 4),
            workDir = carWork,
            outputZip = carZip
        )
        assertEquals(4, carRes.sliceFiles.size)
        assertTrue(carRes.sliceFiles.first().name.startsWith("slide_01"))
        ZipFile(carZip).use { z -> assertEquals(4, z.size()) }
    }

    @Test
    fun circleCropProducesTransparentCornersAndOpaqueCenterWithOptionalBorder() = runTest {
        val src = createSamplePhoto("avatar_src.png", 500, 400, isPng = true)
        val out = File(tempFolder.root, "avatar_circle.png")

        val res = ImageCircleCropEngine.cropCircle(
            input = src,
            options = CircleCropOptions(
                outputSizePx = 512,
                showBorder = true,
                borderThicknessFraction = 0.04f,
                borderColorArgb = Color.WHITE
            ),
            output = out
        )
        assertEquals(512, res.width)
        assertEquals(512, res.height)

        val decoded = BitmapFactory.decodeFile(out.absolutePath)
        assertEquals(0, Color.alpha(decoded.getPixel(2, 2)))
        assertEquals(0, Color.alpha(decoded.getPixel(509, 2)))
        assertEquals(0, Color.alpha(decoded.getPixel(2, 509)))
        assertEquals(0, Color.alpha(decoded.getPixel(509, 509)))
        assertEquals(255, Color.alpha(decoded.getPixel(256, 256)))
        decoded.recycle()
    }

    @Test
    fun imageMetadataInspectsGpsWarningAndStripsAllExifCleanly() = runTest {
        val src = createSamplePhoto("gps_photo.jpg", 320, 240)
        val exif = ExifInterface(src.absolutePath)
        exif.setAttribute(ExifInterface.TAG_MAKE, "Canon")
        exif.setAttribute(ExifInterface.TAG_MODEL, "EOS R6")
        exif.setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, "2026:12:25 10:30:00")
        exif.setAttribute(ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY, "400")
        exif.setLatLong(30.0444, 31.2357)
        exif.saveAttributes()

        val origBytes = src.readBytes()
        val report = ImageMetadataEngine.inspect(src)
        assertTrue("GPS privacy warning must trigger", report.hasGpsWarning)
        assertTrue(report.cameraAndLens.any { it.second == "Canon" })
        assertTrue(report.dateTime.isNotEmpty())
        assertTrue(report.exposureAndIso.any { it.second.contains("400") })

        val cleanOut = File(tempFolder.root, "gps_photo_clean.jpg")
        ImageMetadataEngine.stripAllMetadata(src, cleanOut)

        val cleanReport = ImageMetadataEngine.inspect(cleanOut)
        assertFalse("GPS warning must be gone after stripping", cleanReport.hasGpsWarning)
        assertEquals(0, cleanReport.totalExifTags)
        // Original file must never be mutated
        assertArrayEquals(origBytes, src.readBytes())
    }

    @Test
    fun icoEncoderWritesValidWindowsIcoHeaderAndMultiSizePngEntries() = runTest {
        val src = createSamplePhoto("app_logo.png", 512, 320, isPng = true)
        val outIco = File(tempFolder.root, "favicon.ico")

        val res = IcoEncoderEngine.convertToIco(
            inputImage = src,
            options = IcoEncodeOptions(
                preset = IcoSizePreset.MULTI_BUNDLE,
                scaleMode = IcoScaleMode.CENTER_FIT_PAD
            ),
            outputIco = outIco
        )
        // Largest frame (256x256) MUST be written first so viewers preview the crisp 256px frame
        assertEquals(listOf(256, 128, 64, 48, 32, 16), res.sizes)

        val bytes = outIco.readBytes()
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(0, buf.short.toInt()) // reserved
        assertEquals(1, buf.short.toInt()) // type = ICO
        val count = buf.short.toInt()
        assertEquals(6, count)

        val expectedDimBytes = listOf(0, 128, 64, 48, 32, 16) // Entry #0 is 256 (encoded as 0 per ICO spec)
        for (i in 0 until count) {
            val w = buf.get().toInt() and 0xFF
            val h = buf.get().toInt() and 0xFF
            val colorCount = buf.get().toInt() and 0xFF
            val reserved = buf.get().toInt() and 0xFF
            val planes = buf.short.toInt()
            val bpp = buf.short.toInt()
            val pngSize = buf.int
            val offset = buf.int

            assertEquals("ICO entry #$i width mismatch", expectedDimBytes[i], w)
            assertEquals("ICO entry #$i height mismatch", expectedDimBytes[i], h)
            assertEquals(0, colorCount)
            assertEquals(0, reserved)
            assertEquals(1, planes)
            assertEquals(32, bpp)
            assertTrue("PNG payload must be non-empty", pngSize > 24)
            assertTrue("Offset + size within file", offset + pngSize <= bytes.size)

            // Verify valid PNG signature at entry offset (89 50 4E 47)
            assertEquals(0x89, bytes[offset].toInt() and 0xFF)
            assertEquals(0x50, bytes[offset + 1].toInt() and 0xFF)
            assertEquals(0x4E, bytes[offset + 2].toInt() and 0xFF)
            assertEquals(0x47, bytes[offset + 3].toInt() and 0xFF)
        }
    }

    @Test
    fun highQualityScalerBypassesOneToOneAndDownscalesSharplyInArgb8888() {
        val src = Bitmap.createBitmap(1024, 512, Bitmap.Config.ARGB_8888)
        val c = Canvas(src)
        c.drawColor(Color.TRANSPARENT)
        // Left half opaque crimson, right half opaque navy with crisp vertical boundary
        c.drawRect(0f, 0f, 512f, 512f, Paint().apply { color = Color.rgb(200, 30, 40) })
        c.drawRect(512f, 0f, 1024f, 512f, Paint().apply { color = Color.rgb(20, 60, 180) })

        // 1:1 bypass must return the exact same Bitmap reference with zero resampling
        val bypassed = HighQualityScaler.scale(src, 1024, 512, sharpenSmallTarget = false)
        assertTrue("1:1 scale must return source untouched", bypassed === src)

        // Large area-average downscale (8x shrink: 1024x512 -> 128x64) with light sharpening
        val down = HighQualityScaler.scale(src, 128, 64, sharpenSmallTarget = true)
        assertEquals(128, down.width)
        assertEquals(64, down.height)
        assertEquals(Bitmap.Config.ARGB_8888, down.config)

        val leftPx = down.getPixel(32, 32)
        val rightPx = down.getPixel(96, 32)
        assertEquals(255, Color.alpha(leftPx))
        assertEquals(200, Color.red(leftPx))
        assertEquals(255, Color.alpha(rightPx))
        assertEquals(180, Color.blue(rightPx))

        down.recycle()
        src.recycle()
    }

    @Test
    fun imageStitcherPreservesExactOneToOnePixelsForSameWidthInputs() = runTest {
        val f1 = File(tempFolder.root, "exact1.png")
        val f2 = File(tempFolder.root, "exact2.png")
        val marker1 = Color.rgb(17, 133, 211)
        val marker2 = Color.rgb(219, 84, 41)

        Bitmap.createBitmap(640, 320, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.WHITE)
            setPixel(123, 77, marker1)
            f1.outputStream().use { compress(Bitmap.CompressFormat.PNG, 100, it) }
            recycle()
        }
        Bitmap.createBitmap(640, 480, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.WHITE)
            setPixel(401, 210, marker2)
            f2.outputStream().use { compress(Bitmap.CompressFormat.PNG, 100, it) }
            recycle()
        }

        val opts = StitchOptions(
            direction = StitchDirection.VERTICAL,
            spacingPx = 12,
            format = OutputImageFormat.PNG
        )
        val estimate = ImageStitchEngine.estimateOutputDimensions(listOf(f1, f2), opts)!!
        assertEquals(640, estimate.width)
        assertEquals(320 + 12 + 480, estimate.height)
        assertTrue("Same-width inputs must use 1:1 pixel-exact copy", estimate.isPixelExactOneToOne)

        val outFile = File(tempFolder.root, "exact_stitched.png")
        val res = ImageStitchEngine.stitch(listOf(f1, f2), opts, outFile)
        assertEquals(640, res.width)
        assertEquals(812, res.height)

        val decoded = BitmapFactory.decodeFile(outFile.absolutePath)
        // Single-pixel markers must survive 1:1 untouched without any resampling blur
        assertEquals(marker1, decoded.getPixel(123, 77))
        assertEquals(marker2, decoded.getPixel(401, 320 + 12 + 210))
        decoded.recycle()
    }
}
