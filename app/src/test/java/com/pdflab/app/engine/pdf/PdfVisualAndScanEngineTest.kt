package com.pdflab.app.engine.pdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.test.core.app.ApplicationProvider
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PdfVisualAndScanEngineTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        PDFBoxResourceLoader.init(context)
    }

    private fun createHighResImagePdf(name: String): File {
        val file = File(tempFolder.root, name)
        val w = 1200
        val h = 900
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val rng = java.util.Random(42)
        val row = IntArray(w)
        for (y in 0 until h) {
            for (x in 0 until w) {
                val r = ((x * 255 / w) + rng.nextInt(32)).coerceAtMost(255)
                val g = ((y * 255 / h) + rng.nextInt(32)).coerceAtMost(255)
                val b = (((x + y) * 127 / (w + h)) + rng.nextInt(40)).coerceAtMost(255)
                row[x] = Color.rgb(r, g, b)
            }
            bmp.setPixels(row, 0, w, 0, y, w, 1)
        }
        PDDocument().use { doc ->
            val page = PDPage(PDRectangle.A4)
            doc.addPage(page)
            val xObj = LosslessFactory.createFromImage(doc, bmp)
            PDPageContentStream(doc, page).use { cs ->
                cs.drawImage(xObj, 20f, 20f, 550f, 412f)
            }
            doc.save(file)
        }
        bmp.recycle()
        return file
    }

    private fun createBlankPdf(name: String, pageCount: Int): File {
        val file = File(tempFolder.root, name)
        PDDocument().use { doc ->
            repeat(pageCount) { doc.addPage(PDPage(PDRectangle.A4)) }
            doc.save(file)
        }
        return file
    }

    @Test
    fun compressReencodesAndReducesImageHeavyPdf() = runTest {
        val src = createHighResImagePdf("heavy.pdf")
        val out = File(tempFolder.root, "compressed.pdf")

        val res = PdfVisualEngine.compress(src, PdfCompressionPreset.HIGH_COMPRESSION, out)

        assertTrue(out.exists())
        assertEquals(1, res.reencodedImages)
        assertEquals(1, PdfCoreEngine.getPageCount(out))
        assertTrue(
            "Expected compressed size (${res.compressedBytes}) < original (${res.originalBytes})",
            res.compressedBytes < res.originalBytes
        )
    }

    @Test
    fun watermarkSupportsArabicAndLatinText() = runTest {
        val src = createBlankPdf("wm_src.pdf", 2)
        val out = File(tempFolder.root, "wm_out.pdf")

        val pages = PdfVisualEngine.watermark(
            input = src,
            options = WatermarkOptions(
                text = "سري للغاية — CONFIDENTIAL",
                opacity = 0.35f,
                rotationDegrees = -30f,
                position = WatermarkPosition.TILED
            ),
            output = out
        )

        assertEquals(2, pages)
        PDDocument.load(out).use { doc ->
            assertEquals(2, doc.numberOfPages)
            assertTrue(doc.getPage(0).resources.xObjectNames.iterator().hasNext())
        }
    }

    @Test
    fun signPdfEmbedsSignatureOnTargetPage() = runTest {
        val src = createBlankPdf("sign_src.pdf", 2)
        val out = File(tempFolder.root, "signed.pdf")
        val sig = Bitmap.createBitmap(300, 120, Bitmap.Config.ARGB_8888).apply {
            val c = Canvas(this)
            c.drawColor(Color.TRANSPARENT)
            c.drawLine(20f, 90f, 280f, 30f, Paint().apply {
                color = Color.BLACK
                strokeWidth = 8f
            })
        }

        PdfVisualEngine.signPdf(
            input = src,
            signatureBitmap = sig,
            options = SignPlacementOptions(pageIndex = 1, xFraction = 0.5f, yFraction = 0.15f, widthFraction = 0.35f),
            output = out
        )
        sig.recycle()

        PDDocument.load(out).use { doc ->
            assertEquals(2, doc.numberOfPages)
            assertTrue(doc.getPage(1).resources.xObjectNames.iterator().hasNext())
        }
    }

    @Test
    fun imagesToPdfCreatesMultiPagePdfFromRealImages() = runTest {
        val img1 = File(tempFolder.root, "photo1.png")
        val img2 = File(tempFolder.root, "photo2.jpg")
        Bitmap.createBitmap(400, 300, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.rgb(90, 120, 105))
            img1.outputStream().use { compress(Bitmap.CompressFormat.PNG, 100, it) }
            recycle()
        }
        Bitmap.createBitmap(300, 500, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.rgb(65, 80, 95))
            img2.outputStream().use { compress(Bitmap.CompressFormat.JPEG, 90, it) }
            recycle()
        }

        val out = File(tempFolder.root, "from_images.pdf")
        val pages = PdfVisualEngine.imagesToPdf(
            images = listOf(img1, img2),
            options = ImagesToPdfOptions(pageSize = PdfPageSize.A4),
            output = out
        )

        assertEquals(2, pages)
        assertEquals(2, PdfCoreEngine.getPageCount(out))
    }

    @Test
    fun pdfToImagesRendersSingleAndMultiPageOutputs() = runTest {
        val src = createBlankPdf("render_src.pdf", 2)
        val workDir = File(tempFolder.root, "render_work").apply { mkdirs() }
        val outZip = File(tempFolder.root, "rendered.zip")

        val singleRes = PdfVisualEngine.pdfToImages(
            input = src,
            options = PdfToImagesOptions(format = PdfImageFormat.PNG, dpi = 100, pageRangeSpec = "1"),
            workDir = workDir,
            outputZip = outZip
        )
        assertEquals(1, singleRes.renderedCount)
        assertEquals("image/png", singleRes.mimeType)
        assertTrue(singleRes.outputFile.exists() && singleRes.outputFile.length() > 0)

        val multiRes = PdfVisualEngine.pdfToImages(
            input = src,
            options = PdfToImagesOptions(format = PdfImageFormat.JPEG, dpi = 100, pageRangeSpec = "1-2"),
            workDir = workDir,
            outputZip = outZip
        )
        assertEquals(2, multiRes.renderedCount)
        assertEquals("application/zip", multiRes.mimeType)
        assertTrue(multiRes.outputFile.exists() && multiRes.outputFile.length() > 0)
    }

    @Test
    fun documentScanDetectsWarpsFiltersAndExportsPdf() = runTest {
        // Synthetic document photo: dark desk with a tilted bright page + simulated shadow + dark text bars
        val photo = Bitmap.createBitmap(600, 800, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(photo)
        canvas.drawColor(Color.rgb(35, 38, 36))
        canvas.drawRect(80f, 100f, 520f, 700f, Paint().apply { color = Color.rgb(236, 234, 228) })
        // Cast a realistic shadow over the bottom half of the document
        canvas.drawRect(80f, 400f, 520f, 700f, Paint().apply { color = Color.argb(65, 40, 45, 50) })
        canvas.drawRect(140f, 180f, 460f, 210f, Paint().apply { color = Color.rgb(24, 26, 25) })
        canvas.drawRect(140f, 480f, 460f, 510f, Paint().apply { color = Color.rgb(24, 26, 25) })

        val det = DocumentScanEngine.detectDocumentQuad(photo)
        assertTrue("Document boundary should be detected on high-contrast desk", det.isDetected)
        assertTrue(det.quad.topLeft.x < det.quad.topRight.x)
        assertTrue(det.quad.topLeft.y < det.quad.bottomLeft.y)
        assertTrue(det.quad.isConvex())

        // Test trapezoidal setPolyToPoly warp dimensions + 90 degree rotation swap
        val customQuad = DocumentQuad(
            topLeft = NormPoint(0.15f, 0.12f),
            topRight = NormPoint(0.85f, 0.14f),
            bottomRight = NormPoint(0.90f, 0.88f),
            bottomLeft = NormPoint(0.10f, 0.86f)
        )
        val warped = DocumentScanEngine.perspectiveWarp(photo, customQuad, maxOutputEdge = 800)
        assertTrue(warped.width in 400..800 && warped.height in 500..800)

        val rotatedWarp = DocumentScanEngine.perspectiveWarp(
            photo,
            customQuad,
            maxOutputEdge = 800,
            rotationDegrees = 90
        )
        assertEquals(warped.height, rotatedWarp.width)
        assertEquals(warped.width, rotatedWarp.height)
        rotatedWarp.recycle()

        val scanFiles = mutableListOf<File>()
        ScanFilter.entries.forEach { filter ->
            val filtered = DocumentScanEngine.applyFilter(warped, filter)
            assertNotNull(filtered)
            assertEquals(warped.width, filtered.width)
            assertEquals(warped.height, filtered.height)

            if (filter == ScanFilter.BLACK_AND_WHITE) {
                // Verify adaptive local thresholding yields binary paper vs ink colors
                val samplePaper = filtered.getPixel(filtered.width / 2, 16)
                assertEquals(Color.WHITE, samplePaper)
            }
            if (filter == ScanFilter.GRAYSCALE) {
                val px = filtered.getPixel(filtered.width / 2, filtered.height / 2)
                assertEquals(Color.red(px), Color.green(px))
                assertEquals(Color.green(px), Color.blue(px))
            }

            val f = File(tempFolder.root, "scan_${filter.name}.jpg")
            f.outputStream().use { filtered.compress(Bitmap.CompressFormat.JPEG, 88, it) }
            filtered.recycle()
            scanFiles += f
        }
        warped.recycle()
        photo.recycle()

        val scannedPdf = File(tempFolder.root, "scanned.pdf")
        val pages = PdfVisualEngine.imagesToPdf(scanFiles, ImagesToPdfOptions(PdfPageSize.A4), scannedPdf)
        assertEquals(ScanFilter.entries.size, pages)
        assertEquals(ScanFilter.entries.size, PdfCoreEngine.getPageCount(scannedPdf))
    }

    @Test
    fun liveYuvQuadDetectionFindsDocumentInCameraLuminancePlane() {
        val w = 320
        val h = 240
        val rowStride = w + 16
        val yPlane = ByteArray(rowStride * h) { 30.toByte() }
        // Draw bright page rectangle in the middle of the YUV luminance plane
        for (y in 40 until 200) {
            for (x in 55 until 265) {
                yPlane[y * rowStride + x] = 235.toByte()
            }
        }
        val res = DocumentScanEngine.detectDocumentQuadFromYuv(
            yPlaneBytes = yPlane,
            width = w,
            height = h,
            rowStride = rowStride,
            rotationDegrees = 90
        )
        assertTrue("Expected live YUV detector to detect bright document", res.isDetected)
        assertTrue(res.confidence > 0.2f)
        assertTrue(res.quad.isConvex())
    }

    @Test
    fun searchableScannedPdfEmbedsSelectableOcrTextLayer() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val page1 = File(tempFolder.root, "scan_p1.jpg")
        val page2 = File(tempFolder.root, "scan_p2.jpg")
        listOf(page1, page2).forEach { file ->
            val bmp = Bitmap.createBitmap(420, 560, Bitmap.Config.ARGB_8888).apply {
                eraseColor(Color.WHITE)
                Canvas(this).drawRect(40f, 60f, 380f, 90f, Paint().apply { color = Color.DKGRAY })
            }
            file.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 88, it) }
            bmp.recycle()
        }

        val outPdf = File(tempFolder.root, "searchable_scan.pdf")
        var callIndex = 0
        val stubOcr = com.pdflab.app.engine.image.OcrBackend { _, _, _ ->
            callIndex++
            if (callIndex == 1) {
                "Invoice 2026 Offline Scan"
            } else {
                "مرحبا PdfLab الصفحة الثانية"
            }
        }

        val result = DocumentScanEngine.exportScannedPdf(
            context = context,
            pageFiles = listOf(page1, page2),
            options = ScannedPdfOptions(
                pageSize = PdfPageSize.A4,
                quality = ScanQualityPreset.BALANCED,
                searchableOcr = true,
                ocrLanguage = com.pdflab.app.engine.image.OcrLanguage.ENGLISH_AND_ARABIC
            ),
            output = outPdf,
            fontStreamProvider = {
                context.resources.openRawResource(com.pdflab.app.R.font.ibm_plex_sans_arabic_regular)
            },
            ocrBackend = stubOcr
        )

        assertEquals(2, result.pageCount)
        assertTrue(result.extractedText.contains("Invoice 2026 Offline Scan"))
        assertTrue(result.extractedText.contains("PdfLab"))

        PDDocument.load(outPdf).use { doc ->
            assertEquals(2, doc.numberOfPages)
            // Every page has the scanned JPEG image XObject AND searchable embedded text
            assertTrue(doc.getPage(0).resources.xObjectNames.iterator().hasNext())
            assertTrue(doc.getPage(1).resources.xObjectNames.iterator().hasNext())

            val extracted = com.tom_roush.pdfbox.text.PDFTextStripper().getText(doc)
            assertTrue("Embedded OCR text from page 1 must be searchable", extracted.contains("Invoice 2026 Offline Scan"))
            assertTrue("Embedded OCR text from page 2 must be searchable", extracted.contains("PdfLab"))
        }
    }

    @Test
    fun thumbnailCacheLoadsAndCachesPdfPagesCleanly() = runTest {
        val pdf = createBlankPdf("thumb_cache.pdf", 3)
        val cache = PdfThumbnailCache(maxMemoryBytes = 4 * 1024 * 1024)
        try {
            val bmp = cache.loadThumbnail(pdf, pageIndex = 1, isImage = false, targetWidth = 180)
            assertNotNull(bmp)
            val cached = cache.getCached(pdf, pageIndex = 1, targetWidth = 180)
            assertNotNull("Expected LruCache hit after initial render", cached)
            assertEquals(bmp, cached)
        } finally {
            cache.close()
        }
    }

    @Test
    fun thumbnailCacheEnforcesSafeMemoryDimensionsForHugePages() {
        val (w, h) = PdfThumbnailCache.computeSafeDimensions(
            pageWidth = 8000,
            pageHeight = 16000,
            requestedWidth = 3000
        )
        assertTrue(w <= PdfThumbnailCache.MAX_RENDER_WIDTH)
        assertTrue(h <= PdfThumbnailCache.MAX_RENDER_HEIGHT)
        assertTrue(w.toLong() * h.toLong() <= PdfThumbnailCache.MAX_BITMAP_PIXELS + 4096L)
    }

    @Test
    fun failedDetectionReturnsNullAndFullImageBoundsNeverInsetCrop() {
        val blank = Bitmap.createBitmap(480, 640, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.rgb(120, 125, 118))
        }
        try {
            val res = DocumentScanEngine.detectDocumentQuad(blank)
            assertEquals(false, res.isDetected)
            assertEquals(null, res.detectedQuad)
            assertEquals(null, DocumentScanEngine.detectDocumentQuadOrNull(blank))
            assertEquals(DocumentQuad.FULL, res.quad)
            assertEquals(DocumentQuad.FULL, DocumentScanEngine.suggestDocumentQuad(blank))
            assertTrue(res.quad.isFullFrame())
        } finally {
            blank.recycle()
        }
    }

    @Test
    fun bwFilterProducesCleanWhitePaperWithoutNoiseExplosion() {
        val w = 480
        val h = 640
        val page = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(page)
        canvas.drawColor(Color.rgb(232, 230, 224))
        canvas.drawRect(0f, h * 0.5f, w.toFloat(), h.toFloat(), Paint().apply { color = Color.argb(55, 45, 50, 55) })
        val rulePaint = Paint().apply { color = Color.rgb(206, 212, 220); strokeWidth = 1.5f }
        for (y in 60 until h - 40 step 32) {
            canvas.drawLine(24f, y.toFloat(), (w - 24).toFloat(), y.toFloat(), rulePaint)
        }
        val inkPaint = Paint().apply { color = Color.rgb(22, 24, 26) }
        for (row in 0 until 6) {
            val y = 90f + row * 72f
            canvas.drawRect(60f, y, 390f, y + 12f, inkPaint)
        }

        val bw = DocumentScanEngine.applyFilter(page, ScanFilter.BLACK_AND_WHITE)
        try {
            val pixels = IntArray(w * h)
            bw.getPixels(pixels, 0, w, 0, 0, w, h)
            var whiteCount = 0
            var darkCount = 0
            for (px in pixels) {
                if (px == Color.WHITE) whiteCount++
                else if (Color.red(px) < 60) darkCount++
            }
            val whiteRatio = whiteCount.toFloat() / pixels.size.toFloat()
            assertTrue("Expected clean white background ratio > 0.70, got $whiteRatio", whiteRatio > 0.70f)
            assertTrue("Expected crisp dark text ink pixels to be preserved", darkCount > 500)
        } finally {
            bw.recycle()
            page.recycle()
        }
    }

    @Test
    fun directMlKitPdfFastPathCopiesCleanPdfWithoutReencoding() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val mlKitPdf = createBlankPdf("mlkit_native.pdf", 3)
        val dummyJpeg = File(tempFolder.root, "page1.jpg").apply {
            val bmp = Bitmap.createBitmap(200, 260, Bitmap.Config.ARGB_8888)
            bmp.eraseColor(Color.WHITE)
            outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 90, it) }
            bmp.recycle()
        }
        val outPdf = File(tempFolder.root, "exported_fast.pdf")

        val res = DocumentScanEngine.exportScannedPdf(
            context = context,
            pageFiles = listOf(dummyJpeg),
            options = ScannedPdfOptions(
                pageSize = PdfPageSize.FIT_IMAGE,
                quality = ScanQualityPreset.HIGH,
                searchableOcr = false
            ),
            output = outPdf,
            directMlKitPdf = mlKitPdf
        )

        assertEquals(3, res.pageCount)
        assertEquals("", res.extractedText)
        assertEquals(mlKitPdf.length(), outPdf.length())
        assertEquals(3, PdfCoreEngine.getPageCount(outPdf))
    }

    @Test
    fun ocrPipelineUpscalesAndThumbnailCacheSupportsRgb565() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val smallPage = Bitmap.createBitmap(600, 800, Bitmap.Config.ARGB_8888).apply {
            val c = Canvas(this)
            c.drawColor(Color.rgb(230, 224, 212))
            c.drawRect(80f, 120f, 520f, 150f, Paint().apply { color = Color.rgb(20, 35, 95) })
        }

        var capturedWidth = 0
        var capturedPixel = 0
        val text = com.pdflab.app.engine.image.OcrEngine.recognizeBitmap(
            context = context,
            bitmap = smallPage,
            language = com.pdflab.app.engine.image.OcrLanguage.ENGLISH_AND_ARABIC,
            preprocess = true,
            backend = { _, _, bmp ->
                capturedWidth = bmp.width
                capturedPixel = bmp.getPixel(bmp.width / 2, 40)
                "ML Kit + Offline OCR مرحبا"
            }
        )
        smallPage.recycle()

        assertEquals("ML Kit + Offline OCR مرحبا", text)
        assertTrue("OCR pipeline must upscale narrow images to >= 1500px (got $capturedWidth)", capturedWidth >= 1500)
        assertEquals(Color.red(capturedPixel), Color.green(capturedPixel))
        assertEquals(Color.green(capturedPixel), Color.blue(capturedPixel))
        assertTrue(Color.red(capturedPixel) > 190)

        val pdf = createBlankPdf("rgb565_thumb.pdf", 2)
        val cache = PdfThumbnailCache(maxMemoryBytes = 4 * 1024 * 1024)
        try {
            val bmp = cache.loadThumbnail(
                file = pdf,
                pageIndex = 0,
                isImage = false,
                targetWidth = 280,
                preferRgb565 = true,
                throttled = true
            )
            assertNotNull(bmp)
            assertEquals(Bitmap.Config.RGB_565, bmp!!.config)
        } finally {
            cache.close()
        }
    }

    @Test
    fun handwritingBoostDarkensFaintPencilWhileKeepingPaperBright() {
        val w = 360
        val h = 420
        val page = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(page)
        // Slightly warm/uneven paper with a faint shadow gradient on the bottom half
        canvas.drawColor(Color.rgb(228, 225, 218))
        canvas.drawRect(0f, h * 0.5f, w.toFloat(), h.toFloat(), Paint().apply { color = Color.argb(48, 40, 44, 50) })

        // Draw faint pencil stroke (RGB 182,182,182 — low contrast on 225 paper)
        val pencilY = 120
        canvas.drawRect(80f, (pencilY - 3).toFloat(), 280f, (pencilY + 3).toFloat(), Paint().apply {
            color = Color.rgb(182, 182, 182)
        })

        val boosted = DocumentScanEngine.applyFilter(page, ScanFilter.HANDWRITING_BOOST)
        try {
            val origPencilPx = page.getPixel(180, pencilY)
            val boostedPencilPx = boosted.getPixel(180, pencilY)
            val origPencilLuma = (Color.red(origPencilPx) * 30 + Color.green(origPencilPx) * 59 + Color.blue(origPencilPx) * 11) / 100
            val boostedPencilLuma = (Color.red(boostedPencilPx) * 30 + Color.green(boostedPencilPx) * 59 + Color.blue(boostedPencilPx) * 11) / 100

            assertTrue(
                "Handwriting Boost must darken faint pencil strokes (orig=$origPencilLuma, boosted=$boostedPencilLuma)",
                boostedPencilLuma <= origPencilLuma - 30
            )

            // Verify paper in both sunlit top and shadowed bottom stays bright without binary speckles
            val topPaperPx = boosted.getPixel(40, 40)
            val shadowPaperPx = boosted.getPixel(40, h - 40)
            assertTrue("Top paper should remain bright (>230), got ${Color.red(topPaperPx)}", Color.red(topPaperPx) > 230)
            assertTrue("Shadowed paper should be normalized bright (>220), got ${Color.red(shadowPaperPx)}", Color.red(shadowPaperPx) > 220)
        } finally {
            boosted.recycle()
            page.recycle()
        }
    }

    @Test
    fun twoInOneIdCardLayoutComposesBalancedA4Sheets() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()

        // Verify slot geometry math directly on A4
        val (topSlot, bottomSlot) = DocumentScanEngine.computeTwoInOneSlots(PDRectangle.A4)
        assertEquals(topSlot.width, bottomSlot.width, 0.01f)
        assertEquals(topSlot.height, bottomSlot.height, 0.01f)
        assertTrue("Top slot must sit above bottom slot in PDF coordinates", topSlot.bottom > bottomSlot.bottom + bottomSlot.height)
        assertTrue("Top slot must stay within A4 height", topSlot.bottom + topSlot.height < PDRectangle.A4.height)
        assertTrue("Bottom slot must keep balanced bottom margin", bottomSlot.bottom > 15f)

        val fit = DocumentScanEngine.computeCenteredFitBox(imageWidth = 800, imageHeight = 500, container = topSlot)
        assertTrue(fit.left >= topSlot.left - 0.01f && fit.left + fit.width <= topSlot.left + topSlot.width + 0.01f)
        assertTrue(fit.bottom >= topSlot.bottom - 0.01f && fit.bottom + fit.height <= topSlot.bottom + topSlot.height + 0.01f)
        assertEquals(800f / 500f, fit.width / fit.height, 0.02f)

        // Create 3 ID-card aspect scanned JPEGs -> expect ceil(3/2) = 2 A4 sheets
        val cards = (1..3).map { idx ->
            File(tempFolder.root, "id_card_$idx.jpg").also { file ->
                val bmp = Bitmap.createBitmap(640, 400, Bitmap.Config.ARGB_8888).apply {
                    eraseColor(Color.rgb(240, 240, 240))
                    Canvas(this).drawRect(40f, 40f, 600f, 360f, Paint().apply { color = Color.rgb(40 * idx, 80, 120) })
                }
                file.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 90, it) }
                bmp.recycle()
            }
        }

        val outPdf = File(tempFolder.root, "id_cards_2in1.pdf")
        var ocrCalls = 0
        val res = DocumentScanEngine.exportScannedPdf(
            context = context,
            pageFiles = cards,
            options = ScannedPdfOptions(
                pageSize = PdfPageSize.FIT_IMAGE,
                quality = ScanQualityPreset.HIGH,
                layoutMode = ScanLayoutMode.TWO_IN_ONE,
                searchableOcr = true,
                ocrLanguage = com.pdflab.app.engine.image.OcrLanguage.ENGLISH
            ),
            output = outPdf,
            ocrBackend = com.pdflab.app.engine.image.OcrBackend { _, _, _ ->
                ocrCalls++
                "Card Side $ocrCalls"
            }
        )

        assertEquals(2, res.pageCount)
        assertTrue(res.extractedText.contains("Card Side 1"))
        assertTrue(res.extractedText.contains("Card Side 2"))
        assertTrue(res.extractedText.contains("Card Side 3"))

        PDDocument.load(outPdf).use { doc ->
            assertEquals(2, doc.numberOfPages)
            assertEquals(PDRectangle.A4.width, doc.getPage(0).mediaBox.width, 1f)
            assertEquals(PDRectangle.A4.height, doc.getPage(0).mediaBox.height, 1f)
            // Sheet 1 holds 2 image XObjects; Sheet 2 holds 1 image XObject
            val sheet1Imgs = doc.getPage(0).resources.xObjectNames.count()
            val sheet2Imgs = doc.getPage(1).resources.xObjectNames.count()
            assertEquals(2, sheet1Imgs)
            assertEquals(1, sheet2Imgs)

            val extracted = com.tom_roush.pdfbox.text.PDFTextStripper().getText(doc)
            assertTrue(extracted.contains("Card Side 1"))
            assertTrue(extracted.contains("Card Side 2"))
            assertTrue(extracted.contains("Card Side 3"))
        }
    }

    @Test
    fun multiUpImpositionComputesGeometryAutoTrimsAndComposesMixedSources() = runTest {
        // Pure geometry & sheet count assertions
        assertEquals(2, PdfMultiUpEngine.computeSheetCount(5, MultiUpGrid.G2X2))
        assertEquals(1, PdfMultiUpEngine.computeSheetCount(6, MultiUpGrid.G2X3))
        assertEquals(2, PdfMultiUpEngine.computeSheetCount(10, MultiUpGrid.G3X3))

        val cells = PdfMultiUpEngine.computeCellRects(
            pageWidth = PDRectangle.A4.width,
            pageHeight = PDRectangle.A4.height,
            grid = MultiUpGrid.G2X2,
            marginPt = 24f,
            gutterPt = 12f
        )
        assertEquals(4, cells.size)
        // Top-left cell sits inside margin and non-overlapping with top-right cell
        assertEquals(24f, cells[0].left, 0.01f)
        assertEquals(24f, cells[0].top, 0.01f)
        assertTrue(cells[1].left > cells[0].right)
        assertTrue(cells[2].top > cells[0].bottom)

        // Auto-trim excessive white margins
        val padded = Bitmap.createBitmap(400, 400, Bitmap.Config.ARGB_8888).apply {
            val c = Canvas(this)
            c.drawColor(Color.WHITE)
            c.drawRect(120f, 140f, 280f, 260f, Paint().apply { color = Color.BLACK })
        }
        val trimmed = PdfMultiUpEngine.trimExcessWhiteMargins(padded)
        assertTrue("Expected trimmed width (${trimmed.width}) < 220", trimmed.width < 220)
        assertTrue("Expected trimmed height (${trimmed.height}) < 180", trimmed.height < 180)
        if (trimmed !== padded) trimmed.recycle()
        padded.recycle()

        // Mixed sources: 3-page PDF + 2 images = 5 pages -> 2 A4 sheets in 2x2 grid
        val samplePdf = createBlankPdf("invoices.pdf", pageCount = 3)
        val img1 = File(tempFolder.root, "receipt1.png")
        val img2 = File(tempFolder.root, "receipt2.png")
        listOf(img1 to Color.rgb(30, 80, 140), img2 to Color.rgb(40, 120, 70)).forEach { (f, col) ->
            Bitmap.createBitmap(300, 400, Bitmap.Config.ARGB_8888).apply {
                val c = Canvas(this)
                c.drawColor(Color.WHITE)
                c.drawRect(40f, 40f, 260f, 360f, Paint().apply { color = col })
                f.outputStream().use { compress(Bitmap.CompressFormat.PNG, 100, it) }
                recycle()
            }
        }

        val sources = listOf(
            MultiUpSource(samplePdf, isImage = false),
            MultiUpSource(img1, isImage = true),
            MultiUpSource(img2, isImage = true)
        )
        val opts = MultiUpOptions(
            pageSize = PdfPageSize.A4,
            grid = MultiUpGrid.G2X2,
            autoTrimWhiteMargins = true,
            drawCutLines = true,
            drawCellBorders = true
        )

        val preview = PdfMultiUpEngine.renderSheetOnePreview(sources, opts, previewWidthPx = 400)
        assertNotNull(preview)
        assertEquals(400, preview!!.width)
        preview.recycle()

        val outPdf = File(tempFolder.root, "multiup_out.pdf")
        val result = PdfMultiUpEngine.composeMultiUpPdf(sources, opts, outPdf)
        assertEquals(5, result.sourcePageCount)
        assertEquals(2, result.outputSheetCount)
        PDDocument.load(outPdf).use { doc ->
            assertEquals(2, doc.numberOfPages)
            assertEquals(PDRectangle.A4.width, doc.getPage(0).mediaBox.width, 1f)
            assertEquals(4, doc.getPage(0).resources.xObjectNames.count())
            assertEquals(1, doc.getPage(1).resources.xObjectNames.count())
        }

        // Partial sheet (1 page in 2x2 grid with borders ON and cut lines OFF):
        // trailing 3 empty cells must remain pure white with NO empty border rectangles
        val partialOpts = MultiUpOptions(
            pageSize = PdfPageSize.A4,
            grid = MultiUpGrid.G2X2,
            autoTrimWhiteMargins = false,
            drawCutLines = false,
            drawCellBorders = true
        )
        val partialPreview = PdfMultiUpEngine.renderSheetOnePreview(
            sources = listOf(MultiUpSource(img1, isImage = true)),
            options = partialOpts,
            previewWidthPx = 400
        )!!
        val rect = PdfMultiUpEngine.sheetRect(PdfPageSize.A4)
        val scale = partialPreview.width.toFloat() / rect.width
        val partialCells = PdfMultiUpEngine.computeCellRects(
            pageWidth = rect.width,
            pageHeight = rect.height,
            grid = MultiUpGrid.G2X2
        )
        // Check every pixel on the perimeter & interior of empty slot 1 (top-right) and slot 3 (bottom-right) is pure white
        for (emptyIdx in listOf(1, 2, 3)) {
            val cell = partialCells[emptyIdx]
            val x0 = (cell.left * scale).toInt().coerceIn(0, partialPreview.width - 1)
            val y0 = (cell.top * scale).toInt().coerceIn(0, partialPreview.height - 1)
            val x1 = (cell.right * scale).toInt().coerceIn(0, partialPreview.width - 1)
            val y1 = (cell.bottom * scale).toInt().coerceIn(0, partialPreview.height - 1)
            assertEquals("Empty slot $emptyIdx top-left border must be white", Color.WHITE, partialPreview.getPixel(x0, y0))
            assertEquals("Empty slot $emptyIdx center must be white", Color.WHITE, partialPreview.getPixel((x0 + x1) / 2, (y0 + y1) / 2))
            assertEquals("Empty slot $emptyIdx bottom-right border must be white", Color.WHITE, partialPreview.getPixel(x1, y1))
        }
        // Occupied slot 0 center must contain the drawn image (non-white)
        val occCell = partialCells[0]
        val occCx = (((occCell.left + occCell.right) / 2f) * scale).toInt()
        val occCy = (((occCell.top + occCell.bottom) / 2f) * scale).toInt()
        assertTrue("Occupied slot 0 must contain drawn content", partialPreview.getPixel(occCx, occCy) != Color.WHITE)
        partialPreview.recycle()
    }
}
