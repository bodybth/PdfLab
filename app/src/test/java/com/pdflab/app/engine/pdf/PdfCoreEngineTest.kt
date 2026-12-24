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
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory
import com.tom_roush.pdfbox.text.PDFTextStripper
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
import java.io.File
import java.util.zip.ZipFile

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PdfCoreEngineTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        PDFBoxResourceLoader.init(context)
    }

    private fun createSampleTextPdf(name: String, pages: List<String>): File {
        val file = File(tempFolder.root, name)
        PDDocument().use { doc ->
            pages.forEach { body ->
                val page = PDPage(PDRectangle.A4)
                doc.addPage(page)
                PDPageContentStream(doc, page).use { cs ->
                    cs.beginText()
                    cs.setFont(PDType1Font.HELVETICA, 14f)
                    cs.newLineAtOffset(60f, 740f)
                    cs.showText(body)
                    cs.endText()
                }
            }
            doc.save(file)
        }
        return file
    }

    @Test
    fun mergeRealPdfsPreservesPagesAndOriginals() = runTest {
        val first = createSampleTextPdf("a.pdf", listOf("Alpha Page 1", "Alpha Page 2"))
        val second = createSampleTextPdf("b.pdf", listOf("Beta Page 1"))
        val firstBytes = first.readBytes()
        val secondBytes = second.readBytes()
        val merged = File(tempFolder.root, "merged.pdf")

        val count = PdfCoreEngine.merge(listOf(first, second), merged)

        assertEquals(3, count)
        assertEquals(3, PdfCoreEngine.getPageCount(merged))
        PDDocument.load(merged).use { doc ->
            val text = PDFTextStripper().getText(doc)
            assertTrue(text.contains("Alpha Page 1"))
            assertTrue(text.contains("Beta Page 1"))
        }
        assertArrayEquals(firstBytes, first.readBytes())
        assertArrayEquals(secondBytes, second.readBytes())
    }

    @Test
    fun splitByRangeAndEveryNPages() = runTest {
        val src = createSampleTextPdf(
            "five.pdf",
            listOf("P1", "P2", "P3", "P4", "P5")
        )
        val rangeOut = File(tempFolder.root, "range.pdf")
        val extracted = PdfCoreEngine.splitByRanges(src, "1-2, 4", rangeOut)
        assertEquals(3, extracted)
        PDDocument.load(rangeOut).use { doc ->
            assertEquals(3, doc.numberOfPages)
            val text = PDFTextStripper().getText(doc)
            assertTrue(text.contains("P1"))
            assertTrue(text.contains("P2"))
            assertTrue(text.contains("P4"))
            assertFalse(text.contains("P3"))
        }

        val workDir = File(tempFolder.root, "split_work").apply { mkdirs() }
        val zipOut = File(tempFolder.root, "chunks.zip")
        val chunkCount = PdfCoreEngine.splitEveryNPages(src, 2, workDir, zipOut)
        assertEquals(3, chunkCount)
        ZipFile(zipOut).use { zip ->
            assertEquals(3, zip.size())
        }
    }

    @Test
    fun organizeReordersRotatesAndDeletesPages() = runTest {
        val src = createSampleTextPdf("org.pdf", listOf("First", "Second", "Third"))
        val out = File(tempFolder.root, "organized.pdf")

        val kept = PdfCoreEngine.organizePages(
            input = src,
            specs = listOf(
                PageEditSpec(originalIndex = 2, extraRotationDegrees = 90),
                PageEditSpec(originalIndex = 0, extraRotationDegrees = 180)
            ),
            output = out
        )

        assertEquals(2, kept)
        PDDocument.load(out).use { doc ->
            assertEquals(2, doc.numberOfPages)
            assertEquals(90, doc.getPage(0).rotation)
            assertEquals(180, doc.getPage(1).rotation)
            // Normalize rotation in-memory before extracting linear text order
            doc.getPage(0).rotation = 0
            doc.getPage(1).rotation = 0
            val stripper = PDFTextStripper().apply { startPage = 1; endPage = 1 }
            assertTrue(stripper.getText(doc).contains("Third"))
            stripper.startPage = 2
            stripper.endPage = 2
            assertTrue(stripper.getText(doc).contains("First"))
        }
    }

    @Test
    fun organizeMultiSourceSupportsReorderDuplicateRotateDeleteAndInsert() = runTest {
        val mainPdf = createSampleTextPdf("main.pdf", listOf("Main-1", "Main-2", "Main-3"))
        val extraPdf = createSampleTextPdf("extra.pdf", listOf("Extra-A", "Extra-B"))
        val mainBytes = mainPdf.readBytes()
        val extraBytes = extraPdf.readBytes()

        val insertedImg = File(tempFolder.root, "inserted_photo.png")
        Bitmap.createBitmap(320, 240, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.rgb(78, 107, 92))
            insertedImg.outputStream().use { compress(Bitmap.CompressFormat.PNG, 100, it) }
            recycle()
        }

        // Delete Main-2, reorder Main-3 first (270°), insert Extra-B (90°), duplicate Main-1 twice
        // with independent rotations (0° and 180°), and insert an image page (90°).
        val specs = listOf(
            OrganizedPageSource(sourceFile = mainPdf, pageIndex = 2, rotationDegrees = 270),
            OrganizedPageSource(sourceFile = extraPdf, pageIndex = 1, rotationDegrees = 90),
            OrganizedPageSource(sourceFile = mainPdf, pageIndex = 0, rotationDegrees = 0),
            OrganizedPageSource(sourceFile = mainPdf, pageIndex = 0, rotationDegrees = 180),
            OrganizedPageSource(sourceFile = insertedImg, pageIndex = 0, rotationDegrees = 90, isImage = true)
        )

        val out = File(tempFolder.root, "visual_organized.pdf")
        val count = PdfCoreEngine.organizeMultiSourcePages(specs, out)
        assertEquals(5, count)

        PDDocument.load(out).use { doc ->
            assertEquals(5, doc.numberOfPages)
            assertEquals(270, doc.getPage(0).rotation)
            assertEquals(90, doc.getPage(1).rotation)
            assertEquals(0, doc.getPage(2).rotation)
            assertEquals(180, doc.getPage(3).rotation)
            assertEquals(90, doc.getPage(4).rotation)

            // Verify inserted image page has an embedded XObject
            assertTrue(doc.getPage(4).resources.xObjectNames.iterator().hasNext())

            // Normalize rotations in-memory to verify linear text content order
            for (i in 0 until 4) doc.getPage(i).rotation = 0
            val stripper = PDFTextStripper()
            fun pageText(p: Int): String {
                stripper.startPage = p
                stripper.endPage = p
                return stripper.getText(doc)
            }
            assertTrue(pageText(1).contains("Main-3"))
            assertTrue(pageText(2).contains("Extra-B"))
            assertTrue(pageText(3).contains("Main-1"))
            assertTrue(pageText(4).contains("Main-1"))
            assertFalse(PDFTextStripper().getText(doc).contains("Main-2"))
        }

        // Originals must never be mutated
        assertArrayEquals(mainBytes, mainPdf.readBytes())
        assertArrayEquals(extraBytes, extraPdf.readBytes())
    }

    @Test
    fun protectAndUnlockRoundTripWithAes256() = runTest {
        val src = createSampleTextPdf("plain.pdf", listOf("Secret Document"))
        val locked = File(tempFolder.root, "locked.pdf")
        val unlocked = File(tempFolder.root, "unlocked.pdf")

        PdfCoreEngine.protect(src, "pass1234", "owner5678", locked)
        assertTrue(locked.length() > 0)

        var threwOnMissingPassword = false
        try {
            PDDocument.load(locked).close()
        } catch (_: InvalidPasswordException) {
            threwOnMissingPassword = true
        }
        assertTrue("Protected PDF should reject empty password", threwOnMissingPassword)

        PdfCoreEngine.unlock(locked, "pass1234", unlocked)
        PDDocument.load(unlocked).use { doc ->
            assertFalse(doc.isEncrypted)
            assertTrue(PDFTextStripper().getText(doc).contains("Secret Document"))
        }
    }

    @Test
    fun addPageNumbersWritesLabelsToEveryPage() = runTest {
        val src = createSampleTextPdf("num.pdf", listOf("One", "Two", "Three"))
        val out = File(tempFolder.root, "numbered.pdf")

        val pages = PdfCoreEngine.addPageNumbers(
            input = src,
            options = PageNumberOptions(
                position = PageNumberPosition.BOTTOM_CENTER,
                format = PageNumberFormat.NUMBER_OF_TOTAL,
                startNumber = 1
            ),
            output = out
        )

        assertEquals(3, pages)
        PDDocument.load(out).use { doc ->
            val text = PDFTextStripper().getText(doc)
            assertTrue(text.contains("1 / 3"))
            assertTrue(text.contains("2 / 3"))
            assertTrue(text.contains("3 / 3"))
        }
    }

    @Test
    fun extractTextOutputsUtf8File() = runTest {
        val src = createSampleTextPdf("extract.pdf", listOf("Hello PdfLab", "Second Page Content"))
        val outTxt = File(tempFolder.root, "out.txt")

        val text = PdfCoreEngine.extractText(src, outTxt)

        assertTrue(outTxt.exists())
        assertTrue(text.contains("Hello PdfLab"))
        assertTrue(text.contains("Second Page Content"))
        assertEquals(text, outTxt.readText(Charsets.UTF_8))
    }

    @Test
    fun extractEmbeddedImagesFindsJpegAndPngXObjects() = runTest {
        val pdfWithImages = File(tempFolder.root, "with_images.pdf")
        val bmp1 = Bitmap.createBitmap(120, 80, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.rgb(78, 107, 92))
        }
        val bmp2 = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888).apply {
            val c = Canvas(this)
            c.drawColor(Color.WHITE)
            c.drawCircle(50f, 50f, 35f, Paint().apply { color = Color.DKGRAY })
        }
        PDDocument().use { doc ->
            val p1 = PDPage(PDRectangle.A4)
            doc.addPage(p1)
            val x1 = JPEGFactory.createFromImage(doc, bmp1)
            val x2 = LosslessFactory.createFromImage(doc, bmp2)
            PDPageContentStream(doc, p1).use { cs ->
                cs.drawImage(x1, 50f, 500f, 120f, 80f)
                cs.drawImage(x2, 50f, 300f, 100f, 100f)
            }
            doc.save(pdfWithImages)
        }
        bmp1.recycle()
        bmp2.recycle()

        val workDir = File(tempFolder.root, "img_extract_work").apply { mkdirs() }
        val outZip = File(tempFolder.root, "images.zip")
        val result = PdfCoreEngine.extractEmbeddedImages(pdfWithImages, workDir, outZip)

        assertEquals(2, result.imageCount)
        assertEquals("application/zip", result.mimeType)
        ZipFile(result.outputFile).use { zip ->
            assertEquals(2, zip.size())
        }
    }

    @Test
    fun viewerSearchSupportsEnglishCaseInsensitiveAndArabicNormalization() = runTest {
        val pdf = createSampleTextPdf(
            "searchable_en.pdf",
            listOf(
                "Introduction to Offline PDF Lab",
                "Offline tools keep your offline files private",
                "Final Summary Page"
            )
        )
        val extractedPages = PdfCoreEngine.extractPagesText(pdf)
        assertEquals(3, extractedPages.size)

        val enMatches = PdfCoreEngine.searchPagesText(extractedPages, "OFFLINE")
        assertEquals(2, enMatches.size)
        assertEquals(0, enMatches[0].pageIndex)
        assertEquals(1, enMatches[0].matchCount)
        assertEquals(1, enMatches[1].pageIndex)
        assertEquals(2, enMatches[1].matchCount)

        // Arabic normalization: searching without Hamza/Tashkeel/Teh Marbuta still matches cleanly
        val arabicPages = listOf(
            "مقدمة في إِدَارَة المستندات الرقمية",
            "صفحة أخرى بدون كلمة مطابقة",
            "نموذج لإدارة الملفات بخصوصية كاملة"
        )
        val arMatches = PdfCoreEngine.searchPagesText(arabicPages, "اداره")
        assertEquals(2, arMatches.size)
        assertEquals(0, arMatches[0].pageIndex)
        assertEquals(2, arMatches[1].pageIndex)
    }

    @Test
    fun inspectPdfClassifiesEncryptedCorruptedAndZeroPagePdfs() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()

        // 1. Encrypted PDF -> PdfErrorKind.ENCRYPTED
        val plain = createSampleTextPdf("secret_src.pdf", listOf("Protected"))
        val encrypted = File(tempFolder.root, "encrypted.pdf")
        PdfCoreEngine.protect(plain, "user123", "owner123", encrypted)
        val encError = runCatching { PdfCoreEngine.inspectPdf(encrypted) }.exceptionOrNull()
        assertTrue(encError is PdfDocumentError)
        assertEquals(PdfErrorKind.ENCRYPTED, (encError as PdfDocumentError).kind)
        assertTrue(PdfCoreEngine.friendlyErrorMessage(context, encError).isNotBlank())

        // 2. Corrupted PDF -> PdfErrorKind.CORRUPTED
        val corrupted = File(tempFolder.root, "corrupted.pdf").apply {
            writeText("NOT-A-VALID-PDF-HEADER-0000")
        }
        val corrError = runCatching { PdfCoreEngine.inspectPdf(corrupted) }.exceptionOrNull()
        assertTrue(corrError is PdfDocumentError)
        assertEquals(PdfErrorKind.CORRUPTED, (corrError as PdfDocumentError).kind)
        assertTrue(PdfCoreEngine.friendlyErrorMessage(context, corrError).isNotBlank())

        // 3. Zero-page PDF -> PdfErrorKind.EMPTY
        val zeroPage = File(tempFolder.root, "zero_pages.pdf")
        PDDocument().use { doc -> doc.save(zeroPage) }
        val emptyError = runCatching { PdfCoreEngine.inspectPdf(zeroPage) }.exceptionOrNull()
        assertTrue(emptyError is PdfDocumentError)
        assertEquals(PdfErrorKind.EMPTY, (emptyError as PdfDocumentError).kind)
        assertTrue(PdfCoreEngine.friendlyErrorMessage(context, emptyError).isNotBlank())
    }
}
