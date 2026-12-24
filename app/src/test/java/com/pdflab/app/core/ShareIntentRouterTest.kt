package com.pdflab.app.core

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.pdflab.app.feature.catalog.ToolIds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ShareIntentRouterTest {

    private val resolver get() = ApplicationProvider.getApplicationContext<Context>().contentResolver

    @Test
    fun parseActionViewPdfMatchesPdfToolsFirst() {
        val uri = Uri.parse("content://example.provider/docs/contract.pdf")
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/pdf")
        }
        val share = ShareIntentRouter.parseIntent(intent, resolver)
        assertNotNull(share)
        assertEquals(1, share!!.uris.size)
        assertEquals("application/pdf", share.mimeType)

        val tools = ShareIntentRouter.matchingTools(share).map { it.id }
        assertTrue(ToolIds.PDF_MERGE in tools)
        assertTrue(ToolIds.PDF_SPLIT in tools)
        assertTrue(ToolIds.PDF_SIGN in tools)
        assertTrue(ToolIds.CONV_ZIP_CREATE in tools)
        assertFalse(ToolIds.IMG_OCR in tools)
        assertFalse(ToolIds.QR_GENERATE in tools)
        // Specific PDF tools appear before generic Create ZIP
        assertTrue(tools.indexOf(ToolIds.PDF_SPLIT) < tools.indexOf(ToolIds.CONV_ZIP_CREATE))
    }

    @Test
    fun parseActionSendMultiplePdfsMatchesMultiInputPdfToolsOnly() {
        val uris = arrayListOf(
            Uri.parse("content://example.provider/docs/a.pdf"),
            Uri.parse("content://example.provider/docs/b.pdf")
        )
        val intent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = "application/pdf"
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
        }
        val share = ShareIntentRouter.parseIntent(intent, resolver)
        assertNotNull(share)
        assertEquals(2, share!!.uris.size)

        val tools = ShareIntentRouter.matchingTools(share).map { it.id }
        assertTrue(ToolIds.PDF_MERGE in tools)
        assertTrue(ToolIds.CONV_ZIP_CREATE in tools)
        assertFalse(ToolIds.PDF_SPLIT in tools)
        assertFalse(ToolIds.PDF_SIGN in tools)
    }

    @Test
    fun parseActionSendSingleImageIncludesImageToolsAndQrScan() {
        val uri = Uri.parse("content://example.provider/images/receipt.png")
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
        }
        val share = ShareIntentRouter.parseIntent(intent, resolver)
        assertNotNull(share)

        val tools = ShareIntentRouter.matchingTools(share!!).map { it.id }
        assertTrue(ToolIds.IMG_CONVERT in tools)
        assertTrue(ToolIds.IMG_OCR in tools)
        assertTrue(ToolIds.QR_SCAN in tools)
        assertTrue(ToolIds.PDF_FROM_IMAGES in tools)
        assertFalse(ToolIds.QR_GENERATE in tools)
        assertFalse(ToolIds.PDF_MERGE in tools)
    }

    @Test
    fun parseActionSendMultipleImagesMatchesMultiImageTools() {
        val uris = arrayListOf(
            Uri.parse("content://example.provider/images/1.jpg"),
            Uri.parse("content://example.provider/images/2.jpg")
        )
        val intent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = "image/*"
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
        }
        val share = ShareIntentRouter.parseIntent(intent, resolver)
        assertNotNull(share)

        val tools = ShareIntentRouter.matchingTools(share!!).map { it.id }
        assertTrue(ToolIds.PDF_FROM_IMAGES in tools)
        assertTrue(ToolIds.IMG_BATCH in tools)
        assertTrue(ToolIds.IMG_COLLAGE in tools)
        assertTrue(ToolIds.CONV_ZIP_CREATE in tools)
        assertFalse(ToolIds.IMG_CROP in tools)
        assertFalse(ToolIds.QR_SCAN in tools)
    }

    @Test
    fun parseActionSendCsvAndZipResolveByExtensionAndMime() {
        val csvIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_STREAM, Uri.parse("content://example.provider/files/sales.csv"))
        }
        val csvShare = ShareIntentRouter.parseIntent(csvIntent, resolver)!!
        assertEquals("text/csv", csvShare.mimeType)
        assertTrue(ToolIds.CONV_TABLE in ShareIntentRouter.matchingTools(csvShare).map { it.id })

        val zipIntent = Intent(Intent.ACTION_SEND).apply {
            type = "application/zip"
            putExtra(Intent.EXTRA_STREAM, Uri.parse("content://example.provider/files/bundle.zip"))
        }
        val zipShare = ShareIntentRouter.parseIntent(zipIntent, resolver)!!
        assertTrue(ToolIds.CONV_ZIP_EXTRACT in ShareIntentRouter.matchingTools(zipShare).map { it.id })
    }
}
