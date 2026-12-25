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
        assertTrue(ToolIds.PDF_EDIT in tools)
        assertTrue(ToolIds.PDF_MERGE in tools)
        assertTrue(ToolIds.PDF_SPLIT in tools)
        assertTrue(ToolIds.PDF_SIGN in tools)
        assertTrue(ToolIds.CONV_ZIP_CREATE in tools)
        assertFalse(ToolIds.IMG_OCR in tools)
        assertFalse(ToolIds.QR_GENERATE in tools)
        // Specific PDF tools appear before generic Create ZIP
        assertTrue(tools.indexOf(ToolIds.PDF_EDIT) < tools.indexOf(ToolIds.CONV_ZIP_CREATE))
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

    @Test
    fun actionViewSinglePdfOpensDirectlyInBuiltInViewerWhileActionSendShowsTools() {
        val uri = Uri.parse("content://example.provider/docs/manual.pdf")
        val viewIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/pdf")
        }
        val viewShare = ShareIntentRouter.parseIntent(viewIntent, resolver)!!
        assertTrue(viewShare.isActionView)
        assertTrue(ShareIntentRouter.shouldOpenDirectlyInPdfViewer(viewShare))

        // ACTION_SEND for a single PDF should still show the tool picker sheet
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "application/pdf"
            putExtra(Intent.EXTRA_STREAM, uri)
        }
        val sendShare = ShareIntentRouter.parseIntent(sendIntent, resolver)!!
        assertFalse(sendShare.isActionView)
        assertFalse(ShareIntentRouter.shouldOpenDirectlyInPdfViewer(sendShare))

        // ACTION_VIEW for an image should NOT jump to PDF viewer
        val imgViewIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(Uri.parse("content://example.provider/img/photo.jpg"), "image/jpeg")
        }
        val imgShare = ShareIntentRouter.parseIntent(imgViewIntent, resolver)!!
        assertFalse(ShareIntentRouter.shouldOpenDirectlyInPdfViewer(imgShare))
    }

    @Test
    fun phase8ToolsMatchIntendedMimeTypesAndAudioVideoHaveNoSpecificMatches() {
        // Multi-PDF & Multi-Image include Multi-Up and Image Stitcher
        val multiImgIntent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = "image/*"
            putParcelableArrayListExtra(
                Intent.EXTRA_STREAM,
                arrayListOf(
                    Uri.parse("content://example.provider/img/1.png"),
                    Uri.parse("content://example.provider/img/2.png")
                )
            )
        }
        val multiImgTools = ShareIntentRouter.matchingTools(
            ShareIntentRouter.parseIntent(multiImgIntent, resolver)!!
        ).map { it.id }
        assertTrue(ToolIds.PDF_MULTI_UP in multiImgTools)
        assertTrue(ToolIds.IMAGE_STITCH in multiImgTools)

        // DOCX resolves cleanly and matches Word & Character Counter
        val docxIntent = Intent(Intent.ACTION_SEND).apply {
            type = "*/*"
            putExtra(Intent.EXTRA_STREAM, Uri.parse("content://example.provider/docs/essay.docx"))
        }
        val docxShare = ShareIntentRouter.parseIntent(docxIntent, resolver)!!
        assertEquals(
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
            docxShare.mimeType
        )
        assertTrue(ToolIds.TEXT_COUNTER in ShareIntentRouter.matchingTools(docxShare).map { it.id })

        // Audio / Video shares have ZERO specific media tools (only generic Create ZIP fallback)
        val videoIntent = Intent(Intent.ACTION_SEND).apply {
            type = "video/mp4"
            putExtra(Intent.EXTRA_STREAM, Uri.parse("content://example.provider/media/clip.mp4"))
        }
        val videoTools = ShareIntentRouter.matchingTools(
            ShareIntentRouter.parseIntent(videoIntent, resolver)!!
        ).map { it.id }
        assertEquals(listOf(ToolIds.CONV_ZIP_CREATE), videoTools)

        val audioIntent = Intent(Intent.ACTION_SEND).apply {
            type = "audio/mpeg"
            putExtra(Intent.EXTRA_STREAM, Uri.parse("content://example.provider/media/song.mp3"))
        }
        val audioTools = ShareIntentRouter.matchingTools(
            ShareIntentRouter.parseIntent(audioIntent, resolver)!!
        ).map { it.id }
        assertEquals(listOf(ToolIds.CONV_ZIP_CREATE), audioTools)
    }
}
