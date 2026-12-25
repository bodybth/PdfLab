package com.pdflab.app.engine.convert

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TextToolsEngineTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Before
    fun setUp() {
        PDFBoxResourceLoader.init(ApplicationProvider.getApplicationContext<Context>())
    }

    @Test
    fun textDiffAccuratelyDetectsAdditionsRemovalsAndOptionsForEnglishAndArabic() {
        val original = """
            Invoice #100
            مرحبا بكم في مختبر الملفات
            Total: 500 USD
            Thank you
        """.trimIndent()
        val modified = """
            Invoice #100
            مرحبا بكم في مختبر الملفات المحدث
            Total: 500 USD
            Discount: 50 USD
            Thank you
        """.trimIndent()

        val result = TextDiffEngine.diff(original, modified)
        assertEquals(2, result.addedCount)
        assertEquals(1, result.removedCount)
        assertEquals(3, result.unchangedCount)

        val unified = result.toUnifiedText()
        assertTrue(unified.contains("- مرحبا بكم في مختبر الملفات"))
        assertTrue(unified.contains("+ مرحبا بكم في مختبر الملفات المحدث"))
        assertTrue(unified.contains("+ Discount: 50 USD"))

        // Ignore whitespace & case-insensitive options
        val wsDiff = TextDiffEngine.diff(
            original = "Hello   World\nLine Two",
            modified = "  hello world \nLINE TWO",
            options = DiffOptions(ignoreWhitespace = true, caseInsensitive = true)
        )
        assertEquals(0, wsDiff.addedCount)
        assertEquals(0, wsDiff.removedCount)
        assertEquals(2, wsDiff.unchangedCount)
    }

    @Test
    fun wordAndCharacterCounterHandlesEnglishAndArabicAccurately() {
        val sample = """
            PdfLab works offline. It respects your privacy!

            تطبيق PdfLab يعمل بدون إنترنت؟ نعم يعمل بسرعة.
        """.trimIndent()

        val stats = TextCounterEngine.analyze(sample)
        assertEquals(15, stats.words)
        assertEquals(sample.length, stats.charsWithSpaces)
        assertEquals(sample.count { !it.isWhitespace() }, stats.charsNoSpaces)
        assertEquals(4, stats.sentences)
        assertEquals(2, stats.paragraphs)
        assertEquals(3, stats.lines)
        assertTrue(stats.readingTimeSeconds > 0)
        assertTrue(stats.speakingTimeSeconds >= stats.readingTimeSeconds)
        // "pdflab" and "يعمل" both appear twice
        val topMap = stats.topWords.toMap()
        assertEquals(2, topMap["pdflab"])
        assertEquals(2, topMap["يعمل"])
    }

    @Test
    fun extractTextSupportsDocxAndPdfOffline() = runTest {
        // Minimal valid OOXML .docx
        val docxFile = File(tempFolder.root, "notes.docx")
        val docXml = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
              <w:body>
                <w:p><w:r><w:t>Hello from DOCX</w:t></w:r></w:p>
                <w:p><w:r><w:t>فقرة عربية داخل المستند</w:t></w:r></w:p>
              </w:body>
            </w:document>
        """.trimIndent()
        ZipOutputStream(FileOutputStream(docxFile)).use { zos ->
            zos.putNextEntry(ZipEntry("word/document.xml"))
            zos.write(docXml.toByteArray(Charsets.UTF_8))
            zos.closeEntry()
        }

        val extractedDocx = TextCounterEngine.extractTextFromFile(docxFile, "notes.docx")
        assertTrue(extractedDocx.contains("Hello from DOCX"))
        assertTrue(extractedDocx.contains("فقرة عربية داخل المستند"))

        // Simple PDF text extraction
        val pdfFile = File(tempFolder.root, "sample.pdf")
        PDDocument().use { doc ->
            val page = PDPage()
            doc.addPage(page)
            PDPageContentStream(doc, page).use { cs ->
                cs.beginText()
                cs.setFont(PDType1Font.HELVETICA, 14f)
                cs.newLineAtOffset(50f, 700f)
                cs.showText("Offline PDF text sample")
                cs.endText()
            }
            doc.save(pdfFile)
        }
        val extractedPdf = TextCounterEngine.extractTextFromFile(pdfFile, "sample.pdf")
        assertTrue(extractedPdf.contains("Offline PDF text sample"))
    }
}
