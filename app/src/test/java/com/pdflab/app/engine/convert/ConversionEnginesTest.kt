package com.pdflab.app.engine.convert

import android.content.Context
import androidx.media3.common.MimeTypes
import androidx.test.core.app.ApplicationProvider
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import kotlinx.coroutines.test.runTest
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
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ConversionEnginesTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Before
    fun setUp() {
        PDFBoxResourceLoader.init(ApplicationProvider.getApplicationContext<Context>())
    }

    @Test
    fun txtMarkdownAndHtmlConvertToValidPdfsOffline() = runTest {
        val txt = File(tempFolder.root, "notes.txt").apply {
            writeText("Hello PdfLab\nمرحبا بكم في التطبيق\n" + "Line of sample text.\n".repeat(80))
        }
        val txtPdf = File(tempFolder.root, "notes.pdf")
        val txtPages = DocumentToPdfEngine.txtToPdf(txt, outputPdf = txtPdf)
        assertTrue(txtPages >= 1)
        assertTrue(txtPdf.exists() && txtPdf.length() > 0)
        PDDocument.load(txtPdf).use { doc -> assertEquals(txtPages, doc.numberOfPages) }

        val md = File(tempFolder.root, "doc.md").apply {
            writeText(
                """
                # Quarterly Summary
                
                - Offline processing
                - **Zero network permissions**
                
                | Item | Count |
                | --- | --- |
                | PDFs | 14 |
                | Images | 10 |
                """.trimIndent()
            )
        }
        val renderedHtml = DocumentToPdfEngine.markdownToHtml(md.readText())
        assertTrue(renderedHtml.contains("<h1>Quarterly Summary</h1>"))
        assertTrue(renderedHtml.contains("<table>"))
        val mdPdf = File(tempFolder.root, "doc.pdf")
        val mdPages = DocumentToPdfEngine.markdownToPdf(md, outputPdf = mdPdf)
        assertTrue(mdPages >= 1)
        PDDocument.load(mdPdf).use { doc -> assertEquals(mdPages, doc.numberOfPages) }

        val html = File(tempFolder.root, "page.html").apply {
            writeText(
                """
                <html><head><script>alert(1)</script></head>
                <body><h2>Offline Report</h2><p>مرحبا بالعالم</p>
                <img src="https://example.com/blocked.png" /></body></html>
                """.trimIndent()
            )
        }
        val htmlPdf = File(tempFolder.root, "page.pdf")
        val htmlPages = DocumentToPdfEngine.htmlToPdf(html, outputPdf = htmlPdf)
        assertTrue(htmlPages >= 1)
        PDDocument.load(htmlPdf).use { doc -> assertEquals(htmlPages, doc.numberOfPages) }
    }

    @Test
    fun csvJsonXlsxFullRoundTripPreservesUnicodeAndNumbers() = runTest {
        val csvFile = File(tempFolder.root, "data.csv").apply {
            writeText("name,city,score\nAlice,Cairo,98\n\"عمر\",Alexandria,91.5\n", Charsets.UTF_8)
        }
        val xlsxFile = File(tempFolder.root, "data.xlsx")
        val jsonFile = File(tempFolder.root, "data.json")
        val roundTripCsv = File(tempFolder.root, "roundtrip.csv")

        val r1 = TabularConvertEngine.convert(csvFile, TableFormat.CSV, TableFormat.XLSX, output = xlsxFile)
        assertEquals(2, r1.rowCount)
        assertEquals(3, r1.columnCount)
        assertTrue(xlsxFile.exists() && xlsxFile.length() > 0)

        val r2 = TabularConvertEngine.convert(xlsxFile, TableFormat.XLSX, TableFormat.JSON, output = jsonFile)
        assertEquals(2, r2.rowCount)
        val jsonText = jsonFile.readText(Charsets.UTF_8)
        assertTrue(jsonText.contains("Alice"))
        assertTrue(jsonText.contains("عمر"))
        assertTrue(jsonText.contains("98"))

        val r3 = TabularConvertEngine.convert(jsonFile, TableFormat.JSON, TableFormat.CSV, output = roundTripCsv)
        assertEquals(2, r3.rowCount)
        val finalTable = TabularConvertEngine.readCsv(roundTripCsv)
        assertEquals(listOf("name", "city", "score"), finalTable.headers)
        assertEquals("عمر", finalTable.rows[1][0])
        assertEquals("91.5", finalTable.rows[1][2])
    }

    @Test
    fun mediaPresetsFilterStrictlyToDeviceSupportedEncoders() {
        val encoders = setOf(MimeTypes.VIDEO_H264, MimeTypes.AUDIO_AAC)
        val allSupported = MediaConvertEngine.supportedPresets(audioOnly = false, availableEncoderMimes = encoders)
        val audioOnly = MediaConvertEngine.supportedPresets(audioOnly = true, availableEncoderMimes = encoders)

        assertTrue(allSupported.any { it.id == "mp4_h264" })
        assertTrue(allSupported.any { it.id == "m4a_aac" })
        assertFalse(allSupported.any { it.id == "mp4_hevc" })
        assertFalse(allSupported.any { it.id == "m4a_opus" })
        assertEquals(listOf("m4a_aac"), audioOnly.map { it.id })
    }

    @Test
    fun zipCreateInspectExtractAndBlockZipSlip() = runTest {
        val f1 = File(tempFolder.root, "hello.txt").apply { writeText("Hello ZIP") }
        val f2 = File(tempFolder.root, "arabic.txt").apply { writeText("أرشيف محلي") }
        val zipFile = File(tempFolder.root, "bundle.zip")

        val archived = ZipEngine.createZip(
            inputs = listOf("hello.txt" to f1, "arabic.txt" to f2),
            level = ZipCompressionLevel.MAX,
            outputZip = zipFile
        )
        assertEquals(2, archived)

        val entries = ZipEngine.inspectZip(zipFile)
        assertEquals(2, entries.size)

        val extractDir = File(tempFolder.root, "unzipped")
        val extracted = ZipEngine.extractZip(zipFile, extractDir)
        assertEquals(2, extracted.size)
        assertEquals("Hello ZIP", File(extractDir, "hello.txt").readText())
        assertEquals("أرشيف محلي", File(extractDir, "arabic.txt").readText())

        // Zip-slip traversal guard test
        val maliciousZip = File(tempFolder.root, "evil.zip")
        ZipOutputStream(FileOutputStream(maliciousZip)).use { zos ->
            zos.putNextEntry(ZipEntry("../../escaped.txt"))
            zos.write("bad".toByteArray())
            zos.closeEntry()
        }
        var blocked = false
        try {
            ZipEngine.extractZip(maliciousZip, File(tempFolder.root, "safe_out"))
        } catch (_: SecurityException) {
            blocked = true
        }
        assertTrue("Zip-slip entry must be blocked", blocked)
    }
}
