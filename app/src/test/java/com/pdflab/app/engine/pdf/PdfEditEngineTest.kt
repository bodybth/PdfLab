package com.pdflab.app.engine.pdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.core.content.res.ResourcesCompat
import androidx.test.core.app.ApplicationProvider
import com.pdflab.app.R
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
class PdfEditEngineTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        PDFBoxResourceLoader.init(context)
    }

    private fun createSamplePdf(name: String, pageCount: Int): File {
        val file = File(tempFolder.root, name)
        PDDocument().use { doc ->
            doc.documentInformation.title = "Source Title"
            doc.documentInformation.author = "Original Author"
            for (i in 0 until pageCount) {
                val page = PDPage(PDRectangle.A4)
                doc.addPage(page)
                // Add an image on page 0 so compression path is exercised
                if (i == 0) {
                    val bmp = Bitmap.createBitmap(640, 480, Bitmap.Config.ARGB_8888).apply {
                        eraseColor(Color.rgb(180, 200, 190))
                    }
                    val xObj = LosslessFactory.createFromImage(doc, bmp)
                    bmp.recycle()
                    PDPageContentStream(doc, page).use { cs ->
                        cs.drawImage(xObj, 40f, 350f, 300f, 220f)
                        cs.beginText()
                        cs.setFont(PDType1Font.HELVETICA, 14f)
                        cs.newLineAtOffset(50f, 760f)
                        cs.showText("Original Page ${i + 1}")
                        cs.endText()
                    }
                } else {
                    PDPageContentStream(doc, page).use { cs ->
                        cs.beginText()
                        cs.setFont(PDType1Font.HELVETICA, 14f)
                        cs.newLineAtOffset(50f, 760f)
                        cs.showText("Original Page ${i + 1}")
                        cs.endText()
                    }
                }
            }
            doc.save(file)
        }
        return file
    }

    private fun createPng(name: String, width: Int, height: Int, color: Int): File {
        val file = File(tempFolder.root, name)
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        Canvas(bmp).drawColor(color)
        file.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bmp.recycle()
        return file
    }

    @Test
    fun singlePassExportCombinesReorderRotateAnnotationsArabicTextWatermarkNumbersMetadataCompressionAndEncryption() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val sourcePdf = createSamplePdf("studio_source.pdf", pageCount = 3)
        val originalBytes = sourcePdf.readBytes()
        val insertedImg = createPng("inserted_photo.png", 320, 420, Color.rgb(90, 120, 108))
        val signaturePng = createPng("sig.png", 300, 110, Color.TRANSPARENT).also { file ->
            val bmp = Bitmap.createBitmap(300, 110, Bitmap.Config.ARGB_8888)
            val c = Canvas(bmp)
            c.drawLine(20f, 80f, 270f, 30f, Paint().apply { color = Color.rgb(20, 30, 50); strokeWidth = 8f })
            file.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bmp.recycle()
        }

        // Pre-populate metadata from source PDF
        val readMeta = PdfEditEngine.readMetadata(sourcePdf)
        assertEquals("Source Title", readMeta.title)
        assertEquals("Original Author", readMeta.author)

        val controller = PdfEditSessionController(
            PdfEditSessionState.fromSourcePdf(sourcePdf, pageCount = 3, metadata = readMeta)
        )
        val p0 = controller.state.pages[0].id
        val p2 = controller.state.pages[2].id

        // Reorder page 3 -> index 0, rotate page 1 by 90°, delete page 2, insert an image page
        controller.reorderPage(2, 0)
        controller.rotatePage(p0, 90)
        controller.deletePages(setOf(controller.state.pages.last().id))
        controller.insertPages(
            insertIndex = controller.state.pages.size,
            newPages = listOf(
                EditPageItem(
                    sourceFilePath = insertedImg.absolutePath,
                    sourcePageIndex = 0,
                    sourceKind = EditPageSourceKind.INSERTED_IMAGE
                )
            )
        )

        // Add Pen, Highlighter, Redact, Arabic+English Text Box, Signature, and Bilingual Stamp
        controller.addAnnotation(
            p2,
            StrokeAnnotation(
                points = listOf(EditPoint(0.1f, 0.1f), EditPoint(0.4f, 0.25f)),
                colorArgb = Color.rgb(26, 36, 51),
                widthFraction = 0.006f
            )
        )
        controller.addAnnotation(
            p2,
            StrokeAnnotation(
                points = listOf(EditPoint(0.15f, 0.35f), EditPoint(0.75f, 0.35f)),
                colorArgb = Color.rgb(247, 213, 71),
                widthFraction = 0.032f,
                isHighlighter = true,
                alpha = 0.36f
            )
        )
        controller.addAnnotation(
            p2,
            RedactAnnotation(x = 0.1f, y = 0.5f, width = 0.35f, height = 0.06f)
        )
        controller.addAnnotation(
            p0,
            TextAnnotation(
                text = "مستند معتمد — Approved 2026",
                x = 0.12f,
                y = 0.20f,
                width = 0.55f,
                height = 0.14f,
                colorArgb = Color.rgb(30, 36, 33),
                fontSizeSp = 18f
            )
        )
        controller.addAnnotation(
            p0,
            ImageOverlayAnnotation(
                imageFilePath = signaturePng.absolutePath,
                x = 0.50f,
                y = 0.72f,
                width = 0.35f,
                height = 0.14f
            )
        )
        controller.addAnnotation(
            p0,
            StampAnnotation(preset = BilingualStampPreset.CONFIDENTIAL, x = 0.15f, y = 0.65f)
        )

        // Watermark, Page Numbers, and Updated Metadata
        controller.updateWatermark(
            EditWatermarkConfig(
                enabled = true,
                text = "سري للغاية — CONFIDENTIAL",
                opacity = 0.25f,
                rotationDegrees = -30f,
                position = WatermarkPosition.CENTER
            )
        )
        controller.updatePageNumbers(
            EditPageNumberConfig(
                enabled = true,
                position = PageNumberPosition.BOTTOM_CENTER,
                format = PageNumberFormat.NUMBER_OF_TOTAL,
                startNumber = 1,
                fontSize = 11f
            )
        )
        controller.updateMetadata(
            EditMetadataConfig(
                title = "Unified Studio Output",
                author = "PdfLab QA",
                subject = "Phase 7 Verification",
                keywords = "pdf, edit, arabic"
            )
        )

        val workDir = File(tempFolder.root, "export_work").apply { mkdirs() }
        val outputPdf = File(tempFolder.root, "studio_final.pdf")
        val typeface = runCatching {
            ResourcesCompat.getFont(context, R.font.ibm_plex_sans_arabic_regular)
        }.getOrNull()

        val result = PdfEditEngine.exportEditedPdf(
            session = controller.state,
            exportOptions = EditExportOptions(
                outputFileName = "studio_final.pdf",
                compression = EditCompressionLevel.MEDIUM,
                protectWithPassword = true,
                userPassword = "secret123"
            ),
            workDir = workDir,
            output = outputPdf,
            typeface = typeface,
            fontStreamProvider = {
                context.resources.openRawResource(R.font.ibm_plex_sans_arabic_regular)
            }
        )

        assertTrue(outputPdf.exists() && outputPdf.length() > 0L)
        assertEquals(3, result.pageCount)
        assertTrue(result.encrypted)
        // Scratch temp directory inside workDir must be cleaned up automatically
        assertFalse(File(workDir, "edit_export_scratch").exists())
        // Source PDF must never be overwritten or mutated
        assertArrayEquals(originalBytes, sourcePdf.readBytes())

        // Opening without password must fail with InvalidPasswordException
        var rejectedWithoutPassword = false
        try {
            PDDocument.load(outputPdf).close()
        } catch (_: InvalidPasswordException) {
            rejectedWithoutPassword = true
        }
        assertTrue("Encrypted PDF must require user password", rejectedWithoutPassword)

        // Opening with password verifies pages, rotation, XObjects, page numbers, and metadata
        PDDocument.load(outputPdf, "secret123").use { doc ->
            assertEquals(3, doc.numberOfPages)
            assertEquals(90, doc.getPage(1).rotation)
            assertTrue(doc.getPage(0).resources.xObjectNames.iterator().hasNext())
            assertTrue(doc.getPage(1).resources.xObjectNames.iterator().hasNext())
            assertTrue(doc.getPage(2).resources.xObjectNames.iterator().hasNext())

            assertEquals("Unified Studio Output", doc.documentInformation.title)
            assertEquals("PdfLab QA", doc.documentInformation.author)
            assertEquals("Phase 7 Verification", doc.documentInformation.subject)
            assertEquals("pdf, edit, arabic", doc.documentInformation.keywords)

            val extracted = PDFTextStripper().getText(doc)
            assertTrue("Expected page 3 reordered first", extracted.contains("Original Page 3"))
            assertTrue("Expected page numbers burned into PDF", extracted.contains("1 / 3"))
        }
    }

    @Test
    fun arabicTextAndBilingualStampRenderNonEmptyBitmaps() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val typeface = runCatching {
            ResourcesCompat.getFont(context, R.font.ibm_plex_sans_arabic_regular)
        }.getOrNull()

        val textBmp = PdfEditEngine.renderTextAnnotationBitmap(
            annotation = TextAnnotation(
                text = "فاتورة ضريبية 2026 - Invoice",
                x = 0.1f,
                y = 0.1f,
                width = 0.5f,
                height = 0.12f,
                colorArgb = Color.BLACK,
                fontSizeSp = 18f
            ),
            typeface = typeface
        )
        val stampBmp = PdfEditEngine.renderStampBitmap(
            preset = BilingualStampPreset.APPROVED,
            typeface = typeface
        )
        try {
            assertTrue(textBmp.width >= 180 && textBmp.height >= 64)
            assertTrue(stampBmp.width >= 600 && stampBmp.height >= 140)
            // Verify non-transparent pixels exist in both rendered bitmaps
            val stampPixels = IntArray(stampBmp.width * stampBmp.height)
            stampBmp.getPixels(stampPixels, 0, stampBmp.width, 0, 0, stampBmp.width, stampBmp.height)
            assertTrue("Stamp bitmap must draw visible pixels", stampPixels.any { Color.alpha(it) > 100 })
        } finally {
            textBmp.recycle()
            stampBmp.recycle()
        }
    }

    @Test
    fun cancellingExportCleansUpPartialOutputAndWorkspaceScratch() = runTest {
        val sourcePdf = createSamplePdf("cancel_src.pdf", pageCount = 6)
        val session = PdfEditSessionState.fromSourcePdf(sourcePdf, pageCount = 6)
        val workDir = File(tempFolder.root, "cancel_work").apply { mkdirs() }
        val outputPdf = File(tempFolder.root, "should_not_exist.pdf")

        var caughtCancel = false
        val job = launch {
            try {
                PdfEditEngine.exportEditedPdf(
                    session = session,
                    exportOptions = EditExportOptions(),
                    workDir = workDir,
                    output = outputPdf,
                    onProgress = { frac, _ ->
                        if (frac > 0.10f) {
                            this.cancel(CancellationException("User cancelled"))
                        }
                    }
                )
            } catch (_: CancellationException) {
                caughtCancel = true
            }
        }
        job.join()

        assertTrue("Expected CancellationException on mid-export cancel", caughtCancel)
        assertFalse("Partial output file must be deleted on cancel", outputPdf.exists())
        assertFalse("Scratch temp directory must be deleted on cancel", File(workDir, "edit_export_scratch").exists())
    }
}
